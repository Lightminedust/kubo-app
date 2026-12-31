package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.Attention;
import com.kubo.command.CommandEntry;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Way;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.Privilege;
import com.kubo.ui.LogCard;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.look.Framed;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.util.Duration;

/**
 * The containers of a server on one map: where people come in, who calls whom, where the data is. Beside it is what goes on now, or the
 * container or the stack that was chosen; its log, its shell, its files and its variables open under the map.
 */
public final class DockerScope extends StackPane {

    /** The name this screen answers to in {@link Attention}. */
    public static final String ATTENTION = "DOCKER";

    private enum View { MAP, IMAGES, NETWORKS }

    private static final System.Logger LOG = System.getLogger(DockerScope.class.getName());
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss");
    /** With more containers than this, one is looked for by its name. */
    private static final int MANY = 14;
    /** With this much left under the map, the log of all of them stays there. */
    private static final double ROOMY = 200;
    /** How long what went well stays said. */
    private static final Duration SAID = Duration.seconds(12);
    /** The networks are read again after that long. */
    private static final long NETWORKS_EVERY = 60_000_000_000L;

    /** Null in the previews. */
    private final DockerService docker;
    private final DockerStatus status;
    private final Privilege privilege;
    private final YardReader reader;
    private final YardJobs jobs;
    private final StackWork stacks;
    private final LogSource source;
    private final Desk desk;
    private final Workshops workshops;
    /** Where the workshop stands, in the place of the map. */
    private final StackPane workshop = new StackPane();

    private final DockerMap map = new DockerMap();
    private final StoreMap store = new StoreMap();
    private final NetMap nets = new NetMap();
    private final YardNow now = new YardNow();
    private final BoxRoute route = new BoxRoute();
    private final BoxFoot boxFoot = new BoxFoot();
    private final StackRoute stackRoute = new StackRoute();
    private final StackFoot stackFoot = new StackFoot();
    private final YardLog log;
    private final Tiles tiles = new Tiles();
    private final Tile mapTile = new Tile(t("map"), new StackPane(map, store, nets)).accent("tile-amber");
    private final Tile logTile;
    private final Tile sideTile;
    /** The commands that were sent and a shell of the server, under the map once they are asked for; null in the previews. */
    private ServerConsole console;
    private Tile consoleTile;

    private final HBox names = new HBox();
    private final Label engine = new Label();
    private final HBox rootSlot = new HBox();
    private final Button imagesButton = action(t("images"), () -> flip(View.IMAGES));
    private final Button networksButton = action(t("networks"), () -> flip(View.NETWORKS));
    private final Button logButton = action(com.kubo.i18n.Words.context("container", "log"), this::flipLog);
    private final Button commandsButton = action(t("commands"), () -> flipConsole(false));
    private final Button shellButton = action(t("shell"), () -> flipConsole(true));
    private final TextField find = new TextField();
    private final Label tally = new Label();
    private final VBox first = new VBox(16);
    private final Label statusMode = new Label(t("docker"));
    private final Label statusMessage = new Label();
    private final Label readLabel = new Label();
    private final Pulse working = new Pulse();
    private int busyCount;
    /** How the last thing went, null once that is no longer said. */
    private String said;
    private boolean saidGood;
    private final PauseTransition saidEnough = new PauseTransition(SAID);

    private View view = View.MAP;
    /** The container that is chosen, by its id and by its name: made again, it has another id. */
    private String open = "";
    private String openName = "";
    /** The stack that is chosen, empty for none. */
    private String openStack = "";
    /** The log was asked for under the map. */
    private boolean logOpen;
    /** Those something is being done to, by their names. */
    private final Set<String> making = new HashSet<>();
    private List<DockerNetwork> networks = List.of();
    private boolean networksRead;
    private long networksAt = YardReader.longAgo();
    private String wantedFolder = "";
    private final List<StackPane> layers = new ArrayList<>();
    private LogCard large;
    private Consumer<String> onCode;
    private BiConsumer<String, String> onDatabase;
    private BiConsumer<String, Runnable> editor;
    private Runnable onFirstRead = () -> { };
    private Runnable onRefused = () -> { };
    private Runnable onWiring = () -> { };
    private boolean shown = true;
    private boolean closed;
    private boolean started;
    private int ticks;
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(3), event -> tick()));

    public DockerScope(DockerService docker, DockerStatus status, Privilege privilege) {
        this.docker = docker;
        this.status = status;
        this.privilege = privilege;
        getStyleClass().add("scope-view");
        reader = new YardReader(docker, new YardReader.Screen() {
            @Override
            public void changed() {
                DockerScope.this.changed();
            }

            @Override
            public void failed(String why) {
                draw();
            }

            @Override
            public void refused(String why) {
                draw();
                onRefused.run();
            }

            @Override
            public void missed(String why) {
                say(false, Parts.lower(why));
                com.kubo.ui.Missed.in(DockerScope.this, () -> refresh(true));
            }

            @Override
            public void busy(int by, String what) {
                DockerScope.this.busy(by, what);
            }
        }, com.kubo.ui.Attentive.pace(this));
        jobs = new YardJobs(docker);
        source = new LogSource(docker, reader.opened(), reader.aside(), this::logChanged);
        log = new YardLog(docker, reader.page(), source, new LogHands());
        stacks = new StackWork(docker, reader, new StackScreen());
        desk = new Desk(docker, reader, stacks, jobs);
        workshops = new Workshops(desk, new Workshops.Place() {
            @Override
            public void show(Node page) {
                workshop.getChildren().setAll(page);
                draw();
                page.requestFocus();
            }

            @Override
            public void away() {
                workshop.getChildren().clear();
                draw();
                focus();
            }
        });
        logTile = new Tile(t("log"), log).accent("tile-green");
        VBox chosen = new VBox(new StackPane(now, route, stackRoute), boxFoot, stackFoot);
        VBox.setVgrow(chosen.getChildren().get(0), Priority.ALWAYS);
        ((Region) chosen.getChildren().get(0)).setMinHeight(0);
        sideTile = new Tile(t("right now"), chosen).accent("tile-green");

        map.setHands(desk);
        now.setHands(desk);
        route.setHands(desk);
        stackRoute.setHands(desk);
        store.setHands(new Store());
        nets.setHands(new Nets());
        map.setOnBlank(this::letGo);
        store.setOnBlank(this::letGo);
        nets.setOnBlank(this::letGo);

        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() != KeyCode.ESCAPE || !layers.isEmpty()) {
                return;
            }
            if (workshops.open() && event.getTarget() instanceof javafx.scene.control.TextInputControl) {
                // What is typed in is left first, and the workshop only then.
                workshop.getChildren().forEach(Node::requestFocus);
                event.consume();
            } else if ((workshops.open() || !typed(event)) && back()) {
                event.consume();
            }
        });
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.BACK && layers.isEmpty() && back()) {
                event.consume();
            }
        });
        saidEnough.setOnFinished(event -> unsay());

        workshop.setMinSize(0, 0);
        // As far from the edges as the map it takes the place of.
        workshop.getStyleClass().addAll("tiles", "people-tiles");
        StackPane body = new StackPane(buildBody(), workshop, onPane(first));
        body.setMinHeight(0);
        BorderPane layout = new BorderPane(body);
        layout.setTop(buildHeader());
        layout.setBottom(buildStatus());
        getChildren().add(layout);
        poll.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    // The session

    /** Gives this screen the root state of the session, which puts the root button in its header. */
    public void setRootSession(com.kubo.privilege.RootSession session) {
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session, this::verify, desk::show, desk::hide));
    }

    private void verify(Privilege.Command command, Consumer<CommandEntry> done) {
        reader.opened().execute(() -> {
            CommandEntry entry = docker.verify(command);
            Platform.runLater(() -> done.accept(entry));
        });
    }

    /** @param name what the server is known by, for what is written down of it; @param account who is at work on it */
    public void setServer(String name, String account) {
        reader.server(name, account);
    }

    /** What tells the commands that were sent, and opens a shell; put away until it is asked for. */
    public void setConsole(ServerConsole console) {
        this.console = console;
        console.setFramed();
        consoleTile = new Tile(t("commands"), console).accent("tile-green")
                .corner(Tile.way(t("close"), () -> flipConsole(console.showingShell())));
        consoleTile.setVisible(false);
        Sheet.show(commandsButton, true);
        Sheet.show(shellButton, true);
        tiles.put(consoleTile);
    }

    /** The other kinds of containers of this server, in the place of the name of this one. */
    public void setDoors(Node row) {
        names.getChildren().setAll(row);
    }

    /**
     * @param onCode     looks at a folder as code
     * @param onDatabase opens a database: its engine, and the container it is in
     */
    public void setRecognised(Consumer<String> onCode, BiConsumer<String, String> onDatabase) {
        this.onCode = onCode;
        this.onDatabase = onDatabase;
    }

    /** What edits a file of the server, and tells once it is saved. */
    public void setEditor(BiConsumer<String, Runnable> editor) {
        this.editor = editor;
    }

    public void setOnFirstRead(Runnable onFirstRead) {
        this.onFirstRead = onFirstRead;
    }

    /** Told each time Docker itself says that it gives nothing any more. */
    /** Leads to where the networks of the server are drawn again. */
    public void setOnWiring(Runnable onWiring) {
        this.onWiring = onWiring;
    }

    void setOnRefused(Runnable onRefused) {
        this.onRefused = onRefused;
    }

    public void showCard(Region card) {
        desk.show(card);
    }

    public void hideCard() {
        desk.hide();
    }

    public void shown(boolean on) {
        boolean back = on && !shown;
        shown = on;
        if (back) {
            refresh(false);
        }
    }

    public void start() {
        // Root on or off: what was read through the account is read again through root.
        com.kubo.ui.RootWatch.attach(this, () -> refresh(true));
        refresh(true);
        poll.play();
    }

    public void resume() {
        refresh(false);
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        stacks.close();
        jobs.close();
        reader.close();
        if (console != null) {
            console.shutdown();
        }
    }

    // Reading

    private void tick() {
        if (!shown || closed || !Attention.holds(ATTENTION)) {
            return;
        }
        boolean read = reader.tick();
        ticks++;
        if (read && (logTile.isVisible() || ticks % 4 == 0)) {
            source.tick();
        }
        if (view == View.NETWORKS && System.nanoTime() - networksAt > NETWORKS_EVERY) {
            readNetworks();
        }
        if (view == View.IMAGES) {
            reader.measureAgain(false);
        }
    }

    private void refresh(boolean manual) {
        if (docker == null || closed) {
            return;
        }
        reader.read(manual, wantedFolder, () -> {
            if (closed) {
                return;
            }
            if (reader.listed() || reader.lost() != null) {
                onFirstRead.run();
                onFirstRead = () -> { };
            }
            goToWanted();
            if (!started && reader.listed()) {
                // How busy each one is takes two looks: the second one soon.
                started = true;
                PauseTransition soon = new PauseTransition(Duration.seconds(1));
                soon.setOnFinished(event -> reader.read(false, "", () -> { }));
                soon.play();
            }
        });
        if (manual) {
            if (!openStack.isEmpty()) {
                stacks.read(openStack);
            }
            if (view == View.NETWORKS) {
                readNetworks();
            }
            if (view == View.IMAGES) {
                reader.measure();
            }
            source.read(true);
        }
    }

    private void readNetworks() {
        if (docker == null) {
            return;
        }
        networksAt = System.nanoTime();
        reader.opened().execute(() -> {
            try {
                List<DockerNetwork> all = docker.networkDetails();
                Platform.runLater(() -> {
                    networks = all;
                    networksRead = true;
                    draw();
                });
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the networks failed", e);
                Platform.runLater(() -> say(false, Parts.lower(YardReader.reason(e))));
            }
        });
    }

    /** Something else is known of the containers. */
    private void changed() {
        Yard yard = reader.yard();
        if (!open.isEmpty() && yard.box(open) == null) {
            Box again = yard.named(openName);
            if (again != null) {
                open = again.id();
            } else if (!making.contains(openName)) {
                open = "";
                map.choose(null);
            }
        }
        if (!openStack.isEmpty()) {
            if (yard.of(openStack).isEmpty() && reader.asleep(openStack) == null && !stacks.working(openStack) && reader.folders().isEmpty()) {
                openStack = "";
                map.chooseStack(null);
            } else {
                stacks.follow(openStack);
            }
        }
        workshops.read();
        draw();
        desk.changed();
    }

    private Box chosen() {
        return open.isEmpty() ? null : reader.yard().box(open);
    }

    // Drawing

    private void draw() {
        Yard yard = reader.yard();
        Box box = chosen();
        boolean none = !reader.listed() || yard.boxes().isEmpty() && yard.asleep().isEmpty() && view == View.MAP;
        boolean works = workshops.open();
        workshop.setVisible(works);
        tiles.setVisible(!none && !works);
        first.setVisible(none && !works);
        if (none) {
            drawFirst();
        }
        map.show(yard, reader.troubles(), reader.news().images(), reader.words(), false);
        store.show(yard, reader.news(), reader.measured(), reader.measuring());
        nets.show(yard, networks, networksRead);
        map.setVisible(view == View.MAP);
        store.setVisible(view == View.IMAGES);
        nets.setVisible(view == View.NETWORKS);
        mapTile.setTitle(switch (view) {
            case MAP -> t("map");
            case IMAGES -> t("images and volumes");
            case NETWORKS -> t("networks");
        });
        Sheet.show(fromPage, view != View.MAP);
        Sheet.show(fromChosen, !open.isEmpty() || !openStack.isEmpty());
        Sheet.show(fromLog, logOpen && !roomy());
        drawSide(yard, box);
        drawLog(yard, box);
        drawHeader(yard);
        drawStatus(yard);
        tiles.requestLayout();
    }

    /** What is said in the middle of an empty screen has a pane of its own: the picture of a look is right behind it. */
    private static Region onPane(VBox words) {
        StackPane pane = new StackPane(words);
        pane.setPadding(new Insets(20, 26, 20, 26));
        pane.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        pane.visibleProperty().bind(words.visibleProperty());
        Framed.on(pane);
        return pane;
    }

    /** Before anything is read, that it is being read or why it is not; then that there is nothing yet. */
    private void drawFirst() {
        if (reader.lost() != null) {
            Label why = Sheet.words(t("{0}: {1}", t("not read"), Parts.lower(reader.lost())));
            why.setMaxWidth(640);
            first.getChildren().setAll(why, Sheet.link(t("re-read"), () -> refresh(true)));
        } else if (!reader.listed()) {
            if (first.getChildren().size() != 1 || !(first.getChildren().get(0) instanceof Pulse)) {
                first.getChildren().setAll(Pulse.waiting(t("reading")));
            }
        } else {
            YardStrip nobody = new YardStrip();
            nobody.show(List.of(YardStrip.Stop.box(com.kubo.ui.FineSigns.DEAD, t("no container"), "", 0).gone()), List.of());
            nobody.setPrefWidth(360);
            nobody.setMaxWidth(360);
            first.getChildren().setAll(nobody, Sheet.link(t("run a container"), desk::run));
        }
    }

    private void drawSide(Yard yard, Box box) {
        boolean stack = box == null && !openStack.isEmpty();
        now.setVisible(box == null && !stack);
        route.setVisible(box != null);
        stackRoute.setVisible(stack);
        Sheet.show(boxFoot, box != null);
        Sheet.show(stackFoot, stack);
        sideTile.setTitle(box != null ? t("container") : stack ? t("stack") : t("right now"));
        sideTile.getStyleClass().removeAll("tile-green", "tile-cyan");
        sideTile.accent(box == null && !stack ? "tile-green" : "tile-cyan");
        if (box != null) {
            boolean own = source.whose() != null && source.whose().key().equals(box.id());
            route.show(new BoxRoute.Seen(yard, box, reader.troubles(box), reader.busy(box), reader.news().of(box), own ? source.digest() : null,
                    own ? source.lines() : null, reader.moments(box), logOpen || roomy()));
            boxFoot.show(box, desk, making.contains(box.name()));
        } else if (stack) {
            Stack its = stacks.stack(openStack) != null ? stacks.stack(openStack) : reader.asleep(openStack);
            boolean works = stacks.working(openStack);
            stackRoute.show(new StackRoute.Seen(openStack, its, yard, stacks.doing(openStack), reader.news(), reader.moments(openStack),
                    stacks.reading(openStack)));
            stackFoot.show(its, yard.of(openStack), desk, stacks.earlier(openStack), works, workshops.waiting(openStack));
        } else {
            now.show(yard, reader.troubles(), reader.news(), reader.moments(), reader.measured());
        }
    }

    private void drawLog(Yard yard, Box box) {
        boolean under = logOpen || roomy();
        if (box != null) {
            source.look(LogSource.Whose.of(box));
        } else if (!openStack.isEmpty() && under) {
            source.look(LogSource.Whose.of(openStack, openStack, yard.of(openStack)));
        } else if (under && openStack.isEmpty()) {
            source.look(LogSource.Whose.of("", t("all of them"), yard.boxes()));
        } else {
            source.look(null);
        }
        log.about(yard, box, box == null ? openStack : "", box == null && !openStack.isEmpty() ? stacks.stack(openStack) : null);
        titleLog();
        logTile.setTag(box != null ? BoxWords.among(yard, box) : !openStack.isEmpty() ? openStack : t("all of them"));
    }

    private void titleLog() {
        logTile.setTitle(switch (log.page()) {
            case LOG -> t("log");
            case SHELL -> t("shell");
            case FILES -> t("files");
            case VARIABLES -> t("variables");
            case COMPOSE -> "compose";
        });
    }

    private void logChanged() {
        if (closed) {
            return;
        }
        log.drawLog();
        Box box = chosen();
        if (box != null) {
            drawSide(reader.yard(), box);
        }
        if (large != null) {
            showLarge();
        }
    }

    private void drawHeader(Yard yard) {
        int many = yard.boxes().size();
        long bad = yard.boxes().stream().filter(Box::broken).count();
        tally.setText(!reader.listed() ? "" : DockerWords.containers(many)
                + (bad == 0 ? "" : "  ·  " + (bad == 1 ? com.kubo.i18n.Words.context("containers", "1 in trouble")
                : com.kubo.i18n.Words.context("containers", "{0} in trouble", bad))));
        Sheet.show(find, many > MANY);
        Parts.lit(imagesButton, view == View.IMAGES);
        Parts.lit(networksButton, view == View.NETWORKS);
        Parts.lit(logButton, logOpen);
        Sheet.show(logButton, !roomy());
    }

    /** What was just done, that nothing is read, or the worst of what is wrong: the first of them that there is. */
    private void drawStatus(Yard yard) {
        String mode = "docker";
        String message = "";
        List<Trouble> grave = reader.troubles();
        if (said != null) {
            mode = saidGood ? "done" : "refused";
            message = said;
        } else if (reader.lost() != null) {
            mode = "not read";
            message = Parts.lower(reader.lost());
        } else if (!grave.isEmpty()) {
            Trouble worst = grave.get(0);
            mode = "to fix";
            String who = worst.box() == null ? "" : BoxWords.whole(worst.box().stack(), worst.box().called()) + " ";
            message = who + BoxWords.said(worst, yard) + (grave.size() == 1 ? "" : "  ·  "
                    + (grave.size() == 2 ? t("1 other") : t("{0} others", grave.size() - 1)));
        } else if (reader.listed() && !yard.boxes().isEmpty()) {
            message = t("nothing to fix");
        }
        statusMode.setText(t(mode));
        statusMode.getStyleClass().setAll("label", "status-mode", switch (mode) {
            case "docker", "done" -> "status-mode-ok";
            default -> "status-mode-error";
        });
        statusMessage.setText(message);
        if (reader.lost() == null) {
            readLabel.setText(reader.listed() ? t("read {0}", LocalTime.now().format(CLOCK)) : "");
        }
    }

    private void say(boolean good, String text) {
        said = text == null || text.isBlank() ? null : text;
        saidGood = good;
        saidEnough.stop();
        if (good) {
            saidEnough.playFromStart();
        }
        drawStatus(reader.yard());
    }

    private void unsay() {
        saidEnough.stop();
        said = null;
        drawStatus(reader.yard());
    }

    /** The pulse at the bottom: on while anything is out, with what was asked last. */
    private void busy(int by, String what) {
        busyCount = Math.max(0, busyCount + by);
        if (what != null) {
            working.setText(what);
        }
        working.setRunning(busyCount > 0);
        Parts.show(working, busyCount > 0);
    }

    // Choosing

    private void choose(Box box) {
        boolean again = box != null && box.id().equals(open);
        open = box == null || again ? "" : box.id();
        openName = box == null || again ? "" : box.name();
        openStack = "";
        unsay();
        Box its = again ? null : box;
        map.choose(its);
        store.choose(its);
        nets.choose(its);
        draw();
        focus();
    }

    private void chooseStack(String name) {
        openStack = name.equals(openStack) ? "" : name;
        open = "";
        openName = "";
        unsay();
        map.chooseStack(openStack.isEmpty() ? null : openStack);
        store.choose(null);
        nets.choose(null);
        if (!openStack.isEmpty()) {
            stacks.read(openStack);
        }
        draw();
        focus();
    }

    /** Nothing is chosen any more: the whole map, and beside it what goes on. */
    private void letGo() {
        if (!open.isEmpty() || !openStack.isEmpty()) {
            choose(null);
            map.chooseStack(null);
        }
    }

    /** One step back: in a workshop, from what is under the map, from what is chosen, from the page in the place of the map. */
    private boolean back() {
        if (workshops.open()) {
            workshops.back();
        } else if (logOpen) {
            flipLog();
        } else if (consoleTile != null && consoleTile.isVisible()) {
            flipConsole(console.showingShell());
        } else if (!open.isEmpty() || !openStack.isEmpty()) {
            letGo();
        } else if (view != View.MAP) {
            flip(View.MAP);
        } else {
            return false;
        }
        return true;
    }

    private void focus() {
        (view == View.MAP ? map : view == View.IMAGES ? store : nets).requestFocus();
    }

    private void flip(View its) {
        leave();
        view = view == its ? View.MAP : its;
        if (view == View.NETWORKS && (!networksRead || System.nanoTime() - networksAt > NETWORKS_EVERY / 6)) {
            readNetworks();
        }
        if (view == View.IMAGES) {
            reader.measureAgain(true);
        }
        draw();
        focus();
    }

    /** The map again, in the place of the workshop. */
    private void leave() {
        if (workshops.open()) {
            workshops.out();
        }
    }

    private void flipLog() {
        leave();
        logOpen = !logOpen;
        if (logOpen && consoleTile != null && consoleTile.isVisible()) {
            flipConsole(console.showingShell());
        }
        if (logOpen && view != View.MAP) {
            view = View.MAP;
        }
        draw();
    }

    /** Opens what is under the map at one of its pages. */
    private void openLog(YardLog.Page page) {
        leave();
        if (!logOpen && !roomy()) {
            flipLog();
        } else if (view != View.MAP) {
            view = View.MAP;
        }
        draw();
        log.page(page);
        draw();
    }

    /** Shows the commands that were sent, or the shell; the same button again puts that away. */
    private void flipConsole(boolean shell) {
        leave();
        boolean away = consoleTile.isVisible() && console.showingShell() == shell;
        if (!away) {
            logOpen = false;
            if (shell) {
                console.showShell();
            } else {
                console.showLogs();
            }
            consoleTile.setTitle(shell ? t("shell") : t("commands"));
        }
        consoleTile.setVisible(!away);
        Parts.lit(commandsButton, !away && !shell);
        Parts.lit(shellButton, !away && shell);
        draw();
    }

    /** Whether a key was meant for something that is typed in. */
    private boolean typed(KeyEvent event) {
        for (Node up = event.getTarget() instanceof Node node ? node : null; up != null; up = up.getParent()) {
            if (up == consoleTile || up == find) {
                return true;
            }
        }
        return event.getTarget() instanceof Node node && log.typing(node);
    }

    /** What stands before the name of a container that is wanted rather than the stack of a folder. */
    public static final String BOX = "box:";

    /** Shows the stack of a folder, or one container: now when they are listed, or once the folders were looked at. */
    public void wantStack(String folder) {
        wantedFolder = folder == null ? "" : folder;
        if (reader.listed() && !wantedFolder.isEmpty()) {
            refresh(true);
        }
    }

    private void goToWanted() {
        if (wantedFolder.isEmpty() || !reader.listed()) {
            return;
        }
        String folder = wantedFolder;
        if (folder.startsWith(BOX)) {
            wantedFolder = "";
            reader.yard().boxes().stream().filter(one -> one.name().equals(folder.substring(BOX.length())) && !one.id().equals(open)).findFirst()
                    .ifPresent(one -> {
                leave();
                view = View.MAP;
                choose(one);
            });
            return;
        }
        String name = reader.folders().getOrDefault(folder, reader.yard().asleep().stream().filter(one -> one.folder().equals(folder))
                .map(Stack::name)
                .findFirst().orElse(""));
        wantedFolder = "";
        if (!name.isEmpty() && !name.equals(openStack)) {
            leave();
            view = View.MAP;
            chooseStack(name);
        }
    }

    // The log over the whole screen, and in a file

    private void enlarge() {
        LogSource.Whose whose = source.whose();
        if (whose == null) {
            return;
        }
        LogCard card = new LogCard(this, t("log"), whose.name(), desk::hide, new LogCard.Hands() {
            @Override
            public void follow(boolean on) {
                if (source.live() != on) {
                    source.live(on);
                }
            }

            @Override
            public void readAsRoot() {
                source.read(false);
            }

            @Override
            public void lines(int count) {
                source.more(count);
            }
        });
        desk.show(card);
        large = card;
        if (source.lines() != null || source.lost() != null) {
            showLarge();
        } else {
            card.reading();
        }
    }

    private void showLarge() {
        if (source.lost() != null) {
            large.unread(source.lost());
            return;
        }
        List<JournalEntry> lines = source.lines();
        if (lines == null || source.whose() == null) {
            large.reading();
            return;
        }
        large.show(source.whose().alone() ? source.whose().name() : "", lines, !source.refused().isEmpty() && lines.isEmpty(),
                docker != null && docker.needsRoot(), source.live(), source.wanted());
    }

    private void saveLog() {
        LogSource.Whose whose = source.whose();
        if (whose == null || docker == null) {
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("save"));
        chooser.setInitialFileName((whose.key().isEmpty() ? "docker" : whose.key()) + ".log");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(t("log"), "*.log", "*.txt"));
        File file = chooser.showSaveDialog(getScene().getWindow());
        if (file == null) {
            return;
        }
        desk.withRoot(() -> {
            busy(+1, t("saving the log"));
            Thread thread = new Thread(() -> {
                String why = null;
                try (OutputStream out = new FileOutputStream(file)) {
                    CommandEntry entry = docker.saveLog(whose.names(), out, bytes -> { }, () -> closed);
                    why = entry.success() ? null : DockerWords.problem(entry);
                } catch (IOException | RuntimeException e) {
                    why = e.getMessage();
                }
                String trouble = why;
                Platform.runLater(() -> {
                    busy(-1, null);
                    say(trouble == null, trouble == null ? t("{0} saved, {1}", file.getName(), BoxWords.size(file.length())) : trouble);
                });
            }, "kubo-docker-save");
            thread.setDaemon(true);
            thread.start();
        }, () -> say(false, t("needs root")));
    }

    // Building

    private VBox buildHeader() {
        Label window = new Label("docker");
        window.getStyleClass().add("term-window");
        names.getChildren().setAll(window);
        names.setAlignment(Pos.CENTER_LEFT);
        engine.setText(status.usable() ? status.version() + (docker != null && docker.needsRoot() ? "  ·  " + t("through root") : "") : "");
        engine.getStyleClass().add("term-window-quiet");
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("docker"), names, engine, rootSlot);

        find.getStyleClass().add("find-field");
        find.setPromptText(t("find a container"));
        find.setPrefWidth(160);
        find.textProperty().addListener((observable, before, typed) -> found(0));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                focus();
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER) {
                found(1);
                event.consume();
            }
        });
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        Sheet.show(find, false);
        Sheet.show(commandsButton, false);
        Sheet.show(shellButton, false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(18, action(t("re-read"), () -> refresh(true)), action(t("run a container"), () -> desk.run()), imagesButton,
                networksButton,
                action(t("new versions"), () -> desk.versions()), action(t("free space"), () -> desk.free()), logButton, commandsButton,
                shellButton, gap,
                find, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    /** Shows the first one whose name or image has these letters, or the one after the one that is shown. */
    private void found(int step) {
        List<Box> all = map.found(find.getText());
        if (all.isEmpty()) {
            return;
        }
        int at = -1;
        for (int i = 0; i < all.size(); i++) {
            at = all.get(i).id().equals(open) ? i : at;
        }
        Box next = all.get(at < 0 ? 0 : (at + step) % all.size());
        if (!next.id().equals(open)) {
            choose(next);
            find.requestFocus();
            find.end();
        }
    }

    private static Button action(String words, Runnable act) {
        Button button = new Button(words);
        button.getStyleClass().add("ghost-button");
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setFocusTraversable(false);
        button.setOnAction(event -> act.run());
        return button;
    }

    private Region buildBody() {
        first.setAlignment(Pos.CENTER);
        tiles.getStyleClass().addAll("tiles", "people-tiles");
        for (Tile one : List.of(mapTile, logTile, sideTile)) {
            one.getStyleClass().add("tile-drawn");
        }
        mapTile.before(fromPage).corner(whole);
        sideTile.before(fromChosen);
        logTile.corner(fromLog);
        logTile.setVisible(false);
        tiles.put(mapTile, logTile, sideTile);
        return tiles;
    }

    /** The ways back: from a page in the place of the map, from what is chosen, from the log; and the whole map when the log takes its place. */
    private final Button fromPage = Tile.back(() -> flip(View.MAP));
    private final Button fromChosen = Tile.back(this::letGo);
    private final Button fromLog = Tile.way(t("close"), this::flipLog);
    private final Button whole = Tile.way(t("the whole map"), this::flipLog);

    /** Whether the map leaves enough room under it for the log to stay there. */
    private boolean roomy() {
        return view == View.MAP && (consoleTile == null || !consoleTile.isVisible()) && tiles.roomy;
    }

    /** The map with the most of the width, what goes on beside it, and under the map the log or the commands once they are asked for. */
    private final class Tiles extends Region {

        private static final double GAP = 18;
        /** What the frame of a drawn tile takes around its drawing. */
        private static final double FRAME_WIDE = 42;
        private static final double FRAME_TALL = 32;
        private boolean roomy;

        private void put(Tile... more) {
            getChildren().addAll(more);
        }

        @Override
        protected void layoutChildren() {
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            if (w <= 0 || h <= 0) {
                return;
            }
            double beside = Math.round(Math.max(374, Math.min(430, w * 0.306)));
            double wide = w - beside - GAP;
            double inner = wide - FRAME_WIDE;
            boolean typing = consoleTile != null && consoleTile.isVisible();
            double needs = view != View.MAP ? h : map.whole(inner) + FRAME_TALL;
            boolean room = h - needs - GAP >= ROOMY;
            if (room != roomy) {
                roomy = room;
                Platform.runLater(DockerScope.this::draw);
            }
            boolean logged = view == View.MAP && !typing && (room || logOpen);
            boolean only = logged && !room;
            map.only(only);
            whole.setVisible(only);
            whole.setManaged(only);
            double tall = h;
            if (typing) {
                tall = h - GAP - Math.round(Math.max(210, (h - GAP) * 0.4));
            } else if (room && logged) {
                tall = Math.ceil(needs);
            } else if (logged) {
                tall = Math.round(Math.min(h * 0.46, Math.max(120, map.tall(inner, h * 0.46 - FRAME_TALL) + FRAME_TALL)));
            }
            mapTile.resizeRelocate(x, y, wide, tall);
            sideTile.resizeRelocate(x + wide + GAP, y, beside, h);
            logTile.setVisible(logged);
            if (logged) {
                logTile.resizeRelocate(x, y + tall + GAP, wide, h - tall - GAP);
            }
            if (typing) {
                consoleTile.resizeRelocate(x, y + tall + GAP, wide, h - tall - GAP);
            }
        }
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        readLabel.getStyleClass().add("status-fact");
        readLabel.setMinWidth(Region.USE_PREF_SIZE);
        working.setRunning(false);
        Parts.show(working, false);
        return new com.kubo.ui.FootBar(statusMode, statusMessage, working, readLabel);
    }

    // What the pieces ask for

    private final class Desk extends YardDesk {

        Desk(DockerService docker, YardReader reader, StackWork stacks, YardJobs jobs) {
            super(docker, reader, stacks, jobs);
        }

        @Override
        void withRoot(Runnable go, Runnable refused) {
            if (docker == null) {
                return;
            }
            if (!docker.needsRoot() || !privilege.needsPassword()) {
                go.run();
                return;
            }
            show(new SudoPrompt(privilege, DockerScope.this::verify, () -> {
                hide();
                go.run();
            }, () -> {
                hide();
                refused.run();
            }));
        }

        @Override
        boolean mayRoot() {
            return privilege != null && privilege.available();
        }

        @Override
        void asRoot(Runnable go) {
            if (!privilege.needsPassword()) {
                go.run();
                return;
            }
            show(new SudoPrompt(privilege, DockerScope.this::verify, () -> {
                hide();
                go.run();
            }, this::hide));
        }

        @Override
        void show(Node card) {
            Region scrim = new Region();
            scrim.getStyleClass().add("picker-scrim");
            StackPane layer = new StackPane(scrim, card);
            layer.setMinSize(0, 0);
            StackPane.setMargin(card, new Insets(24));
            layers.add(layer);
            DockerScope.this.getChildren().add(layer);
        }

        @Override
        void hide() {
            if (!layers.isEmpty()) {
                drop(layers.get(layers.size() - 1));
            }
        }

        @Override
        void hide(Node card) {
            layers.stream().filter(one -> one.getChildren().contains(card)).findFirst().ifPresent(this::drop);
        }

        private void drop(StackPane layer) {
            layers.remove(layer);
            DockerScope.this.getChildren().remove(layer);
            if (large != null && layer.getChildren().contains(large)) {
                large = null;
            }
            if (layers.isEmpty()) {
                focus();
            }
        }

        @Override
        void say(boolean good, String words) {
            DockerScope.this.say(good, words);
        }

        @Override
        void busy(int by, String what) {
            DockerScope.this.busy(by, what);
        }

        @Override
        void refresh() {
            DockerScope.this.refresh(true);
        }

        @Override
        void edit(String path, Runnable after) {
            if (editor != null && !path.isEmpty()) {
                editor.accept(path, after);
            }
        }

        @Override
        void browse(String url) {
            try {
                com.kubo.platform.Host.openLink(url);
            } catch (IOException | IllegalArgumentException e) {
                say(false, url + "  ·  " + e.getMessage());
            }
        }

        @Override
        void making(Box box, boolean on) {
            if (on) {
                making.add(box.name());
            } else {
                making.remove(box.name());
                source.forget(box.id());
            }
            draw();
        }

        @Override
        Node owner() {
            return DockerScope.this;
        }

        @Override
        public void settings(Box box) {
            Runnable instead = () -> super.settings(box);
            if (box.stack().isEmpty()) {
                workshops.alone(box, instead);
            } else {
                workshops.stack(box.stack(), box.container().service(), instead);
            }
        }

        @Override
        public void settings(Stack stack) {
            workshops.stack(stack.name(), null, () -> { });
        }

        @Override
        public void open(Box box) {
            choose(box);
        }

        @Override
        public void stack(String stack) {
            if (!stack.isEmpty()) {
                chooseStack(stack);
            }
        }

        private void at(Box box, YardLog.Page page) {
            if (!box.id().equals(open)) {
                choose(box);
            }
            openLog(page);
        }

        @Override
        public void log(Box box) {
            at(box, YardLog.Page.LOG);
        }

        @Override
        public void shell(Box box) {
            at(box, YardLog.Page.SHELL);
        }

        @Override
        public void files(Box box, String path) {
            at(box, YardLog.Page.FILES);
            log.files(path);
            draw();
        }

        @Override
        public void variables(Box box) {
            at(box, YardLog.Page.VARIABLES);
        }

        @Override
        public void file(String stack) {
            Stack its = stacks.stack(stack) != null ? stacks.stack(stack) : reader.asleep(stack);
            String path = its != null ? its.file() : reader.yard().of(stack).stream().map(one -> one.facts().place().file())
                    .filter(one -> !one.isEmpty())
                    .findFirst().orElse("");
            edit(path, () -> stacks.read(stack));
        }

        @Override
        public void files(Stack stack) {
            if (!stack.name().equals(openStack)) {
                chooseStack(stack.name());
            }
            openLog(YardLog.Page.FILES);
            log.onServer(stack.folder());
        }

        @Override
        public void log(Stack stack) {
            if (!stack.name().equals(openStack)) {
                chooseStack(stack.name());
            }
            openLog(YardLog.Page.LOG);
        }

        @Override
        public void visit(Way way) {
            browse(way.url());
        }

        @Override
        public Runnable code(Box box) {
            String folder = box.facts().place().folder();
            return onCode == null || folder.isEmpty() ? null : () -> onCode.accept(folder);
        }

        @Override
        public Runnable database(Box box) {
            String kind = DockerWords.database(box.facts().image());
            return onDatabase == null || kind.isEmpty() ? null : () -> onDatabase.accept(kind, box.name());
        }

        @Override
        public void network(String name) {
            if (view != View.NETWORKS) {
                flip(View.NETWORKS);
            }
            nets.pick(name);
        }

        @Override
        public Runnable read() {
            return docker == null || reader.yard().around().root() || !desk.mayRoot() ? null
                    : () -> desk.asRoot(() -> DockerScope.this.refresh(true));
        }
    }

    private final class LogHands implements YardLog.Hands {
        @Override
        public void busy(int by, String what) {
            DockerScope.this.busy(by, what);
        }

        @Override
        public void turned() {
            if (log != null) {
                titleLog();
            }
        }

        @Override
        public void notice(String text, boolean wrong) {
            say(!wrong, text);
        }

        @Override
        public void open(Box box) {
            choose(box);
        }

        @Override
        public void emptyLog(Box box) {
            desk.emptyLog(box);
        }

        @Override
        public void start(Box box) {
            desk.act(box, YardHands.Verb.START);
        }

        @Override
        public void edit(String path) {
            desk.edit(path);
        }

        @Override
        public void enlarge() {
            DockerScope.this.enlarge();
        }

        @Override
        public void save() {
            saveLog();
        }
    }

    private final class StackScreen implements StackWork.Screen {
        @Override
        public void withRoot(Runnable go, Runnable refused) {
            desk.withRoot(go, refused);
        }

        @Override
        public void changed(String stack) {
            if (!closed && stack.equals(openStack)) {
                draw();
            }
        }

        @Override
        public void composing(String stack, String first) {
            if (!stack.equals(openStack)) {
                chooseStack(stack);
            }
            log.composing(stack, first);
            openLog(YardLog.Page.COMPOSE);
        }

        @Override
        public void line(String line, boolean wrong) {
            log.composeLine(line, wrong);
        }

        @Override
        public void busy(int by, String what) {
            DockerScope.this.busy(by, what);
        }

        @Override
        public void say(boolean good, String words) {
            DockerScope.this.say(good, words);
        }

        @Override
        public void over(String stack) {
            reader.unmeasured();
            draw();
            refresh(true);
        }
    }

    /** The images and the volumes. */
    private final class Store implements StoreMap.Hands {
        @Override
        public void open(Box box) {
            choose(box);
        }

        @Override
        public void update(Box box) {
            desk.update(box);
        }

        private void ask(String question, String typed, DiskCut.Slice slice, String what, Supplier<CommandEntry> call, String told) {
            DiskCut cut = new DiskCut();
            cut.show(reader.yard().disk(), List.of(slice));
            desk.ask(go -> {
                YardAsk ask = new YardAsk(question, what, true, go, desk::hide).drawn(cut.settled());
                return typed == null ? ask : ask.typed(typed);
            }, what, call, told, null);
        }

        private static String name(DockerImage image) {
            return image.dangling() ? image.shortId() : BoxWords.program(image.repository()) + " " + DockerWords.tags(image);
        }

        @Override
        public void remove(DockerImage image) {
            ask(t("delete the image {0}?", name(image)), null, new DiskCut.Slice(name(image), image.own(), DiskCut.Of.IMAGES), t("delete"),
                    () -> docker.removeImages(image.names()), t("{0} deleted", name(image)));
        }

        @Override
        public void removeUnused(List<DockerImage> images) {
            long size = images.stream().mapToLong(DockerImage::own).sum();
            ask(images.size() == 1 ? t("delete 1 image nobody uses?") : t("delete {0} images nobody uses?", images.size()), null,
                    new DiskCut.Slice(t("images"), size, DiskCut.Of.IMAGES), t("delete"), () -> docker.removeImages(FreeSheet.references(images)),
                    images.size() == 1 ? t("1 image deleted") : t("{0} images deleted", images.size()));
        }

        @Override
        public void removeVolume(DockerDisk.Volume volume) {
            String name = volume.name().matches("[0-9a-f]{64}") ? volume.name().substring(0, 12) : volume.name();
            ask(t("delete the volume {0}?", name), name, new DiskCut.Slice(name, Math.max(0, volume.size()), DiskCut.Of.VOLUMES), t("delete"),
                    () -> docker.removeVolume(volume.name()), t("{0} deleted", name));
        }

        @Override
        public void emptyCache(long freed) {
            ask(t("empty the build cache?"), null, new DiskCut.Slice(t("build cache"), freed, DiskCut.Of.CACHE),
                    com.kubo.i18n.Words.context("log", "empty"),
                    () -> docker.pruneCache(), t("{0}: done", t("build cache")));
        }

        @Override
        public void free() {
            desk.free();
        }
    }

    private final class Nets implements NetMap.Hands {
        @Override
        public void open(Box box) {
            choose(box);
        }

        @Override
        public void join(DockerNetwork network) {
            desk.show(new JoinSheet(desk, network));
        }

        @Override
        public void unplug(Box box, String network) {
            networksAt = YardReader.longAgo();
            desk.unplug(box, network);
        }

        @Override
        public void remove(DockerNetwork network) {
            networksAt = YardReader.longAgo();
            List<Box> made = com.kubo.docker.Remake.madeOn(reader.yard(), network.id(), network.name());
            if (!made.isEmpty()) {
                List<String> names = made.stream().map(box -> BoxWords.among(reader.yard(), box)).toList();
                desk.show(new YardAsk(t("delete the network {0}?", network.name()), t("network editor"), false, go -> {
                    desk.hide();
                    wire();
                }, desk::hide).picture(List.of(YardStrip.Stop.of(YardStrip.Sign.HUB, com.kubo.ui.FineSigns.DEAD, network.name(), network.subnet())
                        .gone(), YardStrip.Stop.box(BoxWords.colour(made.get(0)), made.size() == 1 ? names.get(0) : t("{0} containers", made.size()),
                        made.size() == 1 ? t("starts no more without it") : t("start no more without it"), 0)), List.of(YardStrip.Tie.cut()))
                        .lose(made.size() == 1 ? "" : String.join(", ", names)));
                return;
            }
            desk.ask(go -> new YardAsk(t("delete the network {0}?", network.name()), t("delete"), true, go, desk::hide)
                    .picture(List.of(YardStrip.Stop.of(YardStrip.Sign.HUB, com.kubo.ui.FineSigns.DEAD, network.name(), network.subnet()).gone()),
                    List.of()),
                    t("delete"), () -> docker.removeNetwork(network.name()), t("{0} deleted", network.name()), null);
        }

        @Override
        public void create() {
            networksAt = YardReader.longAgo();
            desk.show(new NetSheet(desk, networks.stream().map(DockerNetwork::name).toList()));
        }

        @Override
        public void wire() {
            networksAt = YardReader.longAgo();
            onWiring.run();
        }
    }

    // Previews

    /** Everything it would have read. */
    void fill(Yard yard, List<com.kubo.model.docker.Moment> moments, News news, Map<String, String> words, List<DockerNetwork> networks) {
        this.networks = networks;
        networksRead = true;
        reader.fill(yard, moments, news, words, true);
    }

    LogSource sourceForPreview() {
        return source;
    }

    NetMap.Hands netsForPreview() {
        return new Nets();
    }

    StoreMap.Hands storeForPreview() {
        return new Store();
    }

    StackWork stacksForPreview() {
        return stacks;
    }

    YardLog logForPreview() {
        return log;
    }

    Workshops workshopsForPreview() {
        return workshops;
    }

    YardDesk deskForPreview() {
        return desk;
    }

    YardReader readerForPreview() {
        return reader;
    }

    void chooseForPreview(String name) {
        choose(reader.yard().named(name));
    }

    void stackForPreview(String name) {
        chooseStack(name);
    }

    void flipForPreview(String button) {
        switch (button) {
            case "images" -> flip(View.IMAGES);
            case "networks" -> flip(View.NETWORKS);
            case "log" -> flipLog();
            default -> throw new IllegalArgumentException(button);
        }
    }

    void enlargeForPreview() {
        enlarge();
    }

    void sayForPreview(boolean good, String words) {
        say(good, words);
    }
}
