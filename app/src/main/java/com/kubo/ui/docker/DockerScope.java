package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.docker.ContainerFiles;
import com.kubo.docker.DockerCommands;
import com.kubo.docker.DockerService;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerInside;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.Health;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.Privilege;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.LogCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPeek;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.scope.Format;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The Docker screen: the containers grouped into stacks on the left, the one picked cut open on the right, and under
 * it its logs, a shell into it, its files and its variables. The images and the networks take the left tile's place,
 * each with a drawing of its own. Actions that need root go through {@link Privilege}, always after asking.
 */
public final class DockerScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "DOCKER";

    private enum View { CONTAINERS, IMAGES, NETWORKS }

    /** What the tile under the container is showing. */
    private enum Console { LOGS, SHELL, FILES, VARIABLES }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final int LOG_LINES = 200;
    /** Docker measures its whole disk before it answers: not on every poll. */
    private static final long DISK_EVERY = 60_000_000_000L;
    /** What the peek shows of a file, at most. */
    private static final int LARGEST = 65_536;

    private final DockerService docker;
    private final DockerStatus status;
    private final Privilege privilege;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-docker");
        thread.setDaemon(true);
        return thread;
    });

    private final DockerCluster cluster = new DockerCluster();
    private final ImagesMap imagesMap = new ImagesMap();
    private final NetworksMap networksMap = new NetworksMap();
    private final StackPane center = new StackPane();
    // The poll runs only while this window is the one in front. Every screen shares one connection and it
    // runs one command at a time, so a read from a window behind another one delays the click in front of it.
    // One quiet read at a time: docker stats alone takes a second or two, and on a slow server a read every three
    // seconds would queue faster than they come back.
    private final AtomicBoolean quietOut = new AtomicBoolean();
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(3), event -> tick()));

    private final Button containersTab = bar(t("containers"));
    private final Button imagesTab = bar(t("images"));
    private final Button networksTab = bar(t("networks"));
    private final Pulse working = new Pulse();
    private final Label tally = new Label();
    private Tile leftTile;
    private Tile containerTile;
    private Tile consoleTile;

    // The line at the bottom
    private final Label statusMode = new Label("docker");
    private final Label statusMessage = new Label();
    private final Label readLabel = new Label();

    // The container picked
    private final VBox facts = new VBox(6);
    private final ContainerHull hull = new ContainerHull();
    private final FlowPane actions = new FlowPane(16, 8);
    private final Label actionStatus = new Label();
    private final Label emptyPick = muted(t("no container"));
    /** What the actions were last drawn for: a button being rested on is not replaced by the same one. */
    private String actionsFor = "";
    private List<DockerContainer> listed = List.of();
    private List<DockerNetwork> networks = List.of();
    private DockerDisk disk = DockerDisk.EMPTY;
    private long diskRead;
    private ContainerDetails details;

    // The tile under it
    private final Button logsTab = bar(t("logs"));
    private final Button shellTab = bar(t("shell"));
    private final Button filesTab = bar(t("files"));
    private final Button variablesTab = bar(t("variables"));
    private final Button followButton = bar(t("follow"));
    private final Button largeButton = bar(t("enlarge"));
    private final LogList logList = new LogList(count -> notice(count == 1 ? t("1 line copied")
            : t("{0} lines copied", count), false));
    private final Label logEmpty = muted("");
    private final Pulse logPulse = new Pulse();
    private final VBox shellOut = new VBox(2);
    private final ScrollPane shellScroll = scroll(shellOut);
    private final TextField execInput = new TextField();
    private final VBox variables = new VBox(5);
    private final ScrollPane variablesScroll = scroll(variables);
    private final VBox asleep = new VBox(10);
    private HBox execRow;
    private PathPeek peek;
    private LogCard large;
    private List<JournalEntry> logEntries = List.of();
    private boolean logRead;
    private boolean logReading;
    private boolean following;
    private int wantedLines = LOG_LINES;

    /** Holds the root button once the window hands over the session shared by every screen. */
    private final HBox rootSlot = new HBox();
    private View view = View.CONTAINERS;
    private Console console = Console.LOGS;
    private DockerContainer selected;
    private final Set<String> revealed = new HashSet<>();
    private int busyCount;
    private boolean everRead;
    private boolean closed;
    /** Only for the previews: drawn as for an account that may act, with what a folder would hold. */
    private boolean forPreview;
    private DirectoryListing previewListing;
    private StackPane overlay;
    private StackPane topOverlay;
    /** Told once, when the first list of containers is on screen. */
    private Runnable onFirstRead = () -> { };
    /** A look at the folder Compose started a container from; null when the window has none. */
    private java.util.function.Consumer<String> onCode;
    /** The database screen for a container that is one: its engine word, then its name. */
    private java.util.function.BiConsumer<String, String> onDatabase;

    /**
     * Builds the screen without a live service, for previews: pass the containers straight to the cluster.
     */
    DockerScope(DockerStatus status, List<DockerContainer> containers) {
        this(null, status, null);
        forPreview = true;
        wireMaps();
        showContainers(containers);
    }

    public DockerScope(DockerService docker, DockerStatus status, Privilege privilege) {
        this.docker = docker;
        this.status = status;
        this.privilege = privilege;
        getStyleClass().add("scope-view");

        cluster.setVersion(status.version());
        cluster.setOnSelect(this::showContainer);
        cluster.setOnOpen(container -> {
            showContainer(container);
            setConsoleMode(Console.LOGS);
            enlarge();
        });
        cluster.setOnRestartStack(this::confirmRestartStack);
        wireMaps();

        center.getChildren().addAll(cluster, imagesMap, networksMap);
        imagesMap.setVisible(false);
        networksMap.setVisible(false);

        VBox top = new VBox(buildBar(), buildActions());
        VBox layout = new VBox(top, buildBody(), buildStatus());
        VBox.setVgrow(layout.getChildren().get(1), Priority.ALWAYS);
        getChildren().add(layout);

        showContainer(null);
        setConsoleMode(Console.LOGS);
        poll.setCycleCount(Timeline.INDEFINITE);
    }

    private void wireMaps() {
        boolean acts = docker != null || forPreview;
        imagesMap.setHands(new ImagesMap.Hands() {
            @Override
            public void pick(DockerContainer container) {
                showContainer(container);
            }

            @Override
            public void remove(DockerImage image) {
                confirmRemoveImage(image);
            }

            @Override
            public void removeUnused(List<DockerImage> images, long freed) {
                confirmRemoveUnused(images);
            }

            @Override
            public void removeVolume(DockerDisk.Volume volume) {
                confirmRemoveVolume(volume);
            }

            @Override
            public void emptyCache(long freed) {
                confirmEmptyCache(freed);
            }
        }, acts);
        networksMap.setHands(new NetworksMap.Hands() {
            @Override
            public void pick(DockerContainer container) {
                showContainer(container);
            }

            @Override
            public void connect(DockerNetwork network) {
                showJoin(network);
            }

            @Override
            public void disconnect(DockerNetwork network, String container) {
                confirmDisconnect(network, container);
            }

            @Override
            public void remove(DockerNetwork network) {
                confirmRemoveNetwork(network);
            }

            @Override
            public void create() {
                showNewNetwork();
            }
        }, acts);
    }

    /**
     * Gives this screen the session's root state, which puts the root button in its header.
     */
    public void setRootSession(com.kubo.privilege.RootSession session) {
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session,
                (command, done) -> worker.execute(() -> {
                    CommandEntry entry = docker.verify(command);
                    Platform.runLater(() -> done.accept(entry));
                }),
                this::showOverlay, this::hideOverlay));
    }

    /**
     * Starts polling and reads the containers once now.
     */
    public void start() {
        // Root on or off: what was read through the account is read again through root.
        com.kubo.ui.RootWatch.attach(this, () -> refresh(true));
        refresh(true);
        poll.play();
    }

    /** How a container's code and its database are looked at, from the window that has those screens. */
    public void setRecognised(java.util.function.Consumer<String> onCode,
                              java.util.function.BiConsumer<String, String> onDatabase) {
        this.onCode = onCode;
        this.onDatabase = onDatabase;
    }

    /** A card from outside the screen, such as a look at a container's code, over it. */
    public void showCard(Region card) {
        showOverlay(card);
    }

    public void hideCard() {
        hideOverlay();
    }

    /** Told once, when the first list of containers is on screen. */
    public void setOnFirstRead(Runnable onFirstRead) {
        this.onFirstRead = onFirstRead == null ? () -> { } : onFirstRead;
    }

    /**
     * Called when this window comes back to the front. Its poll was held back while it was behind, so it reads
     * once now rather than leaving the operator looking at a stale screen until the next tick.
     */
    public void resume() {
        refresh(false);
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        cluster.stop();
        if (privilege != null) {
            privilege.wipe();
        }
        worker.shutdownNow();
    }

    // Reading

    /**
     * @param manual true for a refresh somebody asked for, which shows it is reading; false for the quiet poll
     */
    private void refresh(boolean manual) {
        if (docker == null || closed) {
            return;
        }
        View asked = view;
        if (manual) {
            busy(+1, t("reading"));
            if (asked == View.CONTAINERS) {
                cluster.flash();
                cluster.setLoading(true);
            }
        }
        boolean measure = asked == View.IMAGES && (manual || System.nanoTime() - diskRead > DISK_EVERY);
        boolean never = !disk.full() && disk.images().isEmpty();
        if (measure) {
            diskRead = System.nanoTime();
            imagesMap.setMeasuring(true);
        }
        worker.execute(() -> {
            if (measure && never) {
                // The names now, what they share once Docker has measured it.
                DockerDisk quick = new DockerDisk(docker.images(), List.of(), -1, 0, false);
                Platform.runLater(() -> showDisk(quick));
            }
            List<DockerContainer> containers = docker.containers();
            List<DockerNetwork> found = asked == View.NETWORKS ? docker.networkDetails() : null;
            Platform.runLater(() -> {
                if (manual) {
                    busy(-1, null);
                }
                cluster.setLoading(false);
                if (found != null) {
                    networks = found;
                }
                showContainers(containers);
                onFirstRead.run();
                onFirstRead = () -> { };
            });
            if (measure) {
                DockerDisk measured = docker.disk();
                Platform.runLater(() -> {
                    imagesMap.setMeasuring(false);
                    showDisk(measured);
                });
            }
        });
    }

    private void tick() {
        if (com.kubo.command.Attention.holds(ATTENTION) && quietOut.compareAndSet(false, true)) {
            refresh(false);
            if (following && console == Console.LOGS) {
                readLog(true);
            }
            // The worker runs one task after the other: this one runs once the read is over, however it ended.
            worker.execute(() -> quietOut.set(false));
        }
    }

    private void showDisk(DockerDisk read) {
        disk = read;
        imagesMap.show(disk, listed);
    }

    private void showContainers(List<DockerContainer> containers) {
        listed = List.copyOf(containers);
        cluster.setContainers(containers);
        imagesMap.setContainers(containers);
        networksMap.show(networks, containers, selected == null ? "" : selected.id());
        drawTally(containers);
        if (selected != null) {
            containers.stream().filter(one -> one.id().equals(selected.id())).findFirst()
                    .ifPresentOrElse(this::updateSelected, () -> showContainer(null));
        }
        if (selected == null && !containers.isEmpty()) {
            // The one to look at first: what is broken, or else the first.
            showContainer(containers.stream().filter(DockerWords::broken).findFirst().orElse(containers.get(0)));
        }
        everRead = true;
        Parts.show(emptyPick, containers.isEmpty());
    }

    /** How many run and what is wrong, in the bar, on the tile and in the line at the bottom. */
    private void drawTally(List<DockerContainer> containers) {
        long up = containers.stream().filter(one -> one.state().isRunning()).count();
        List<DockerContainer> broken = containers.stream().filter(DockerWords::broken).toList();
        tally.setText(t("{0} of {1} up", up, containers.size()));
        statusMode.getStyleClass().setAll("label", "status-mode", broken.isEmpty() ? "status-mode-ok"
                : "status-mode-error");
        statusMode.setText(broken.isEmpty() ? t("all well") : t("trouble"));
        if (statusMessage.getUserData() == null) {
            statusMessage.setText(broken.isEmpty() ? "" : broken.stream().limit(3).map(one -> one.name() + "  "
                    + DockerWords.word(one)).reduce((a, b) -> a + "   ·   " + b).orElse("")
                    + (broken.size() > 3 ? "   +" + (broken.size() - 3) : ""));
        }
        readLabel.setText(t("read {0}", CLOCK.format(Instant.now())));
    }

    private void updateSelected(DockerContainer container) {
        boolean changed = selected == null || container.state() != selected.state()
                || container.health() != selected.health() || !container.status().equals(selected.status());
        boolean woke = selected != null && container.state().isRunning() != selected.state().isRunning();
        selected = container;
        drawPicked();
        if (changed) {
            loadDetails(container);
        }
        if (woke) {
            setConsoleMode(console);
        }
    }

    private void showContainer(DockerContainer container) {
        boolean other = container == null || selected == null || !container.id().equals(selected.id());
        selected = container;
        say("", false);
        if (container == null) {
            details = null;
            logRead = false;
            logEntries = List.of();
            logList.show("", List.of());
            shellOut.getChildren().clear();
            variables.getChildren().clear();
            drawPicked();
            setConsoleMode(console);
            return;
        }
        cluster.select(container.id());
        if (other) {
            details = null;
            revealed.clear();
            following = false;
            wantedLines = LOG_LINES;
            logEntries = List.of();
            logRead = false;
            logList.show(container.name(), List.of());
            shellOut.getChildren().clear();
            variables.getChildren().clear();
        }
        networksMap.show(networks, listed, container.id());
        drawPicked();
        loadDetails(container);
        if (other) {
            setConsoleMode(console);
        }
    }

    private void loadDetails(DockerContainer container) {
        if (docker == null) {
            return;
        }
        if (details == null) {
            cluster.setBusy(Set.of(container.id()));
        }
        worker.execute(() -> {
            ContainerDetails read = docker.inspect(container.id());
            Platform.runLater(() -> {
                cluster.setBusy(Set.of());
                if (selected != null && selected.id().equals(container.id()) && read != null) {
                    showDetails(read);
                }
            });
        });
    }

    private void showDetails(ContainerDetails read) {
        details = read;
        drawPicked();
        drawVariables();
    }

    // The container picked

    private void drawPicked() {
        facts.getChildren().clear();
        DockerContainer container = selected;
        boolean none = container == null;
        Parts.show(hull, !none);
        Parts.show(actions, !none);
        Parts.show(emptyPick, none && everRead);
        for (Button button : new Button[]{followButton, largeButton}) {
            button.setDisable(none);
        }
        if (none) {
            containerTile.setTag("");
            actionsFor = "";
            actions.getChildren().clear();
            hull.show(null, null, null);
            return;
        }
        containerTile.setTag(container.inStack() ? container.project() : "");
        HBox head = Parts.head(DockerWords.colour(container), container.name(), DockerWords.word(container));
        head.setPadding(Insets.EMPTY);
        facts.getChildren().add(head);

        ContainerInside inside = details == null ? ContainerInside.UNKNOWN : details.inside();
        List<String> under = new ArrayList<>();
        under.add(container.image());
        String since = DockerWords.since(inside.startedAt());
        if (container.state() == ContainerState.RUNNING && !since.isEmpty()) {
            under.add(t("up for {0}", since));
        }
        Label line = muted(String.join("  ·  ", under));
        line.setWrapText(false);
        line.setMinWidth(0);
        line.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        facts.getChildren().add(line);
        FlowPane known = recognised(container, inside);
        if (!known.getChildren().isEmpty()) {
            facts.getChildren().add(known);
        }
        String trouble = trouble(container, inside);
        if (!trouble.isEmpty()) {
            Label red = new Label(trouble);
            red.getStyleClass().add("kstatus-problem");
            red.setWrapText(true);
            red.setMinHeight(Region.USE_PREF_SIZE);
            facts.getChildren().add(red);
        }
        hull.show(container, details, docker == null && !forPreview ? null : new ContainerHull.Hands() {
            @Override
            public void comeBack(boolean on) {
                act(on ? t("turn on") : t("turn off"), container, () -> docker.restartPolicy(container.id(), on));
            }

            @Override
            public void open(String path) {
                setConsoleMode(Console.FILES);
                peek.show(path, true);
            }
        });
        drawActions(container);
    }

    /**
     * What the container is besides a container: the folder Compose started it from, which may hold its code, and
     * the database it serves. Each with the way to look at it.
     */
    private FlowPane recognised(DockerContainer container, ContainerInside inside) {
        FlowPane row = new FlowPane(10, 4);
        row.setAlignment(Pos.CENTER_LEFT);
        boolean acts = docker != null || forPreview;
        if (!inside.folder().isEmpty() && (onCode != null || forPreview)) {
            Label folder = muted(inside.folder());
            folder.setWrapText(false);
            Button code = bar(t("its code"));
            code.getStyleClass().add("apps-inline");
            code.setOnAction(event -> {
                if (onCode != null) {
                    onCode.accept(inside.folder());
                }
            });
            code.setDisable(!acts);
            row.getChildren().addAll(folder, code);
        }
        String engine = DockerWords.database(container.image());
        if (!engine.isEmpty() && (onDatabase != null || forPreview)) {
            Label what = muted(t("a {0} database", engine));
            what.setWrapText(false);
            Button open = bar(t("open the database"));
            open.getStyleClass().add("apps-inline");
            open.setOnAction(event -> {
                if (onDatabase != null) {
                    onDatabase.accept(engine, container.name());
                }
            });
            row.getChildren().addAll(what, open);
        }
        return row;
    }

    /** What Docker or the container's own health check says is wrong, in its own words. */
    private static String trouble(DockerContainer container, ContainerInside inside) {
        if (!inside.error().isEmpty()) {
            return inside.error().lines().findFirst().orElse("");
        }
        if (container.state().isRunning() && container.health() == Health.UNHEALTHY) {
            String last = "";
            for (String row : inside.healthOutput().split("\\R")) {
                last = row.isBlank() ? last : row.strip();
            }
            return last.length() > 160 ? last.substring(0, 159) + "…" : last;
        }
        return "";
    }

    private void drawActions(DockerContainer container) {
        String now = container.id() + container.state() + container.project();
        if (now.equals(actionsFor)) {
            return;
        }
        actionsFor = now;
        actions.getChildren().clear();
        String id = container.id();
        ContainerState state = container.state();
        if (state == ContainerState.PAUSED) {
            Button resume = bar(Words.context("container", "resume"));
            resume.setOnAction(event -> act(Words.context("container", "resume"), container, () -> docker.unpause(id)));
            actions.getChildren().add(resume);
        }
        if (state.canStart()) {
            actions.getChildren().add(previewed(t("start"), ActionPreview.Verb.START, () -> act(t("start"), container,
                    () -> docker.start(id))));
        }
        if (state.isRunning()) {
            actions.getChildren().add(previewed(t("restart"), ActionPreview.Verb.RESTART, () -> act(t("restart"),
                    container, () -> docker.restart(id))));
        }
        if (state.canStop()) {
            actions.getChildren().add(previewed(t("stop"), ActionPreview.Verb.STOP, () -> act(t("stop"), container,
                    () -> docker.stop(id))));
        }
        if (container.inStack()) {
            Button stack = bar(t("restart the stack"));
            ActionPreview.on(stack, () -> stackScene(container.project()));
            stack.setOnAction(event -> restartStack(container.project()));
            actions.getChildren().add(stack);
        }
        Button delete = previewed(t("delete"), ActionPreview.Verb.REMOVE, this::confirmDelete);
        delete.getStyleClass().add("port-danger");
        actions.getChildren().add(delete);
    }

    private Button previewed(String words, ActionPreview.Verb verb, Runnable action) {
        Button button = bar(words);
        ActionPreview.on(button, () -> scene(verb));
        button.setOnAction(event -> action.run());
        return button;
    }

    // Acting

    private void act(String verb, DockerContainer container, Supplier<CommandEntry> call) {
        if (docker == null) {
            return;
        }
        runWithRoot(() -> {
            actions.setDisable(true);
            cluster.setBusy(Set.of(container.id()));
            busy(+1, verb + "  " + container.name());
            say(verb + "…", false);
            worker.execute(() -> {
                CommandEntry result = call.get();
                Platform.runLater(() -> {
                    busy(-1, null);
                    actions.setDisable(false);
                    cluster.setBusy(Set.of());
                    if (result.success()) {
                        say("", false);
                        notice(container.name() + "  ·  " + t("{0}: done", verb), false);
                    } else {
                        say(problem(result), true);
                        notice(container.name() + "  ·  " + problem(result), true);
                    }
                    if (selected != null && selected.id().equals(container.id())) {
                        loadDetails(selected);
                        if (console == Console.LOGS) {
                            readLog(false);
                        }
                    }
                    refresh(true);
                });
            });
        }, () -> { });
    }

    /** Something a card asked for: the card hears of a refusal, the screen of the rest. */
    private void send(String what, Supplier<CommandEntry> call, Consumer<String> done, String told) {
        if (docker == null) {
            return;
        }
        runWithRoot(() -> {
            busy(+1, what);
            worker.execute(() -> {
                CommandEntry result = call.get();
                Platform.runLater(() -> {
                    busy(-1, null);
                    if (!result.success()) {
                        done.accept(problem(result));
                        notice(problem(result), true);
                    } else {
                        done.accept(null);
                        hideOverlay();
                        long freed = DockerCommands.parseReclaimed(result.output());
                        notice(freed > 0 ? told + "  ·  " + t("{0} freed", Format.bytes(freed)) : told, false);
                    }
                    diskRead = 0;
                    refresh(true);
                });
            });
        }, () -> done.accept(t("needs root")));
    }

    private void confirm(Glyph.Kind sign, String question, String typed, String go, boolean danger, Node picture,
                         Consumer<Consumer<String>> onGo) {
        ConfirmCard card = new ConfirmCard(sign, question, "", typed, go, danger, onGo, this::hideOverlay);
        if (picture != null) {
            card.picture(picture);
        }
        showOverlay(card);
    }

    private void confirmDelete() {
        DockerContainer container = selected;
        if (container == null) {
            return;
        }
        confirm(Glyph.Kind.TRASH, t("delete {0}?", container.name()), container.name(), t("delete"), true,
                ActionPreview.picture(scene(ActionPreview.Verb.REMOVE)), done -> send(t("delete"),
                        () -> docker.remove(container.id()), done, t("{0} deleted", container.name())));
    }

    private void confirmRestartStack(String project) {
        confirm(Glyph.Kind.RESTART, t("restart the stack {0}?", project), null, t("restart"), false,
                ActionPreview.picture(stackScene(project)), done -> {
                    hideOverlay();
                    restartStack(project);
                });
    }

    private void restartStack(String project) {
        if (docker == null) {
            return;
        }
        // The stack's containers are read fresh from the daemon so a just-added one is included.
        runWithRoot(() -> {
            busy(+1, t("restart the stack") + "  " + project);
            worker.execute(() -> {
                List<String> ids = docker.containers().stream().filter(one -> project.equals(one.project()))
                        .map(DockerContainer::id).toList();
                CommandEntry result = ids.isEmpty() ? null : docker.restartStack(ids);
                Platform.runLater(() -> {
                    busy(-1, null);
                    boolean good = result != null && result.success();
                    notice(good ? project + "  ·  " + t("{0}: done", t("restart")) : result == null
                            ? t("no container") : problem(result), !good);
                    refresh(true);
                });
            });
        }, () -> { });
    }

    private long onDisk() {
        return disk.imagesSize() + disk.volumesSize() + Math.max(0, disk.cache());
    }

    private DiskCut cut(List<DiskCut.Slice> taken) {
        DiskCut picture = new DiskCut();
        picture.show(onDisk(), taken);
        return picture;
    }

    private static String nameOf(DockerImage image) {
        return image.dangling() ? image.shortId() : image.reference();
    }

    private void confirmRemoveImage(DockerImage image) {
        confirm(Glyph.Kind.TRASH, t("delete the image {0}?", nameOf(image)), null, t("delete"), true,
                cut(List.of(new DiskCut.Slice(nameOf(image), image.own()))), done -> send(t("delete"),
                        () -> docker.removeImage(image.dangling() ? image.id() : image.reference()), done,
                        t("{0} deleted", nameOf(image))));
    }

    private void confirmRemoveUnused(List<DockerImage> images) {
        if (images.isEmpty()) {
            return;
        }
        confirm(Glyph.Kind.TRASH, images.size() == 1 ? t("delete 1 image nobody uses?")
                : t("delete {0} images nobody uses?", images.size()), null, t("delete"), true,
                cut(images.stream().map(image -> new DiskCut.Slice(nameOf(image), image.own())).toList()),
                done -> send(t("delete"), () -> docker.removeImages(references(images)), done, images.size() == 1
                        ? t("1 image deleted") : t("{0} images deleted", images.size())));
    }

    private static List<String> references(List<DockerImage> images) {
        return images.stream().map(image -> image.dangling() ? image.id() : image.reference()).toList();
    }

    private void confirmRemoveVolume(DockerDisk.Volume volume) {
        confirm(Glyph.Kind.TRASH, t("delete the volume {0}?", shortName(volume.name())), shortName(volume.name()),
                t("delete"), true, cut(List.of(new DiskCut.Slice(shortName(volume.name()), Math.max(0, volume.size())))),
                done -> send(t("delete"), () -> docker.removeVolume(volume.name()), done,
                        t("{0} deleted", shortName(volume.name()))));
    }

    private static String shortName(String volume) {
        return volume.matches("[0-9a-f]{64}") ? volume.substring(0, 12) : volume;
    }

    private void confirmEmptyCache(long freed) {
        confirm(Glyph.Kind.WRENCH, t("empty the build cache?"), null, Words.context("log", "empty"), true,
                cut(List.of(new DiskCut.Slice(t("build cache"), freed))), done -> send(t("build cache"),
                        docker::pruneCache, done, t("{0}: done", t("build cache"))));
    }

    /** Room on the disk: measured first, then each kind of thing nothing uses, to be taken or left. */
    private void showFree() {
        FreeCard card = new FreeCard((taken, done) -> runWithRoot(() -> {
            busy(+1, t("free space"));
            worker.execute(() -> {
                List<CommandEntry> sent = new ArrayList<>();
                if (!taken.stopped().isEmpty()) {
                    sent.add(docker.removeStopped(taken.stopped().stream().map(DockerContainer::id).toList()));
                }
                if (!taken.images().isEmpty()) {
                    sent.add(docker.removeImages(references(taken.images())));
                }
                if (taken.cache()) {
                    sent.add(docker.pruneCache());
                }
                DockerDisk after = docker.disk();
                Platform.runLater(() -> {
                    busy(-1, null);
                    CommandEntry refused = sent.stream().filter(one -> !one.success()).findFirst().orElse(null);
                    long freed = Math.max(0, onDisk() - size(after));
                    showDisk(after);
                    if (refused == null) {
                        done.accept(null);
                        hideOverlay();
                        notice(t("{0} freed", Format.bytes(freed)), false);
                    } else {
                        done.accept(problem(refused));
                        notice(problem(refused), true);
                    }
                    refresh(true);
                });
            });
        }, () -> done.accept(t("needs root"))), this::hideOverlay);
        showOverlay(card);
        if (docker == null) {
            return;
        }
        worker.execute(() -> {
            List<DockerContainer> containers = docker.containers();
            DockerDisk read = docker.disk();
            Platform.runLater(() -> {
                showDisk(read);
                card.show(read, containers);
            });
        });
    }

    private static long size(DockerDisk read) {
        return read.imagesSize() + read.volumesSize() + Math.max(0, read.cache());
    }

    private void showJoin(DockerNetwork network) {
        showOverlay(new JoinCard(network, listed, (container, done) -> send(t("add to {0}", network.name()),
                () -> docker.connect(network.name(), container.name()), done, container.name() + "  →  "
                        + network.name()), this::hideOverlay));
    }

    private void showNewNetwork() {
        showOverlay(new NetworkCard((name, internal, done) -> send(t("new network"),
                () -> docker.createNetwork(name, internal), done, t("{0} created", name)),
                networks.stream().map(DockerNetwork::name).toList(), this::hideOverlay));
    }

    private void confirmDisconnect(DockerNetwork network, String container) {
        IslandFlow picture = new IslandFlow();
        picture.show(IslandFlow.Change.LEAVE, network.name(), network.containers(), container, network.internal());
        confirm(Glyph.Kind.LINK, t("unplug {0} from {1}?", container, network.name()), null, t("unplug"), true, picture,
                done -> send(t("unplug"), () -> docker.disconnect(network.name(), container), done,
                        t("{0} unplugged", container)));
    }

    private void confirmRemoveNetwork(DockerNetwork network) {
        IslandFlow picture = new IslandFlow();
        picture.show(IslandFlow.Change.REMOVE, network.name(), network.containers(), "", network.internal());
        confirm(Glyph.Kind.TRASH, t("delete the network {0}?", network.name()), null, t("delete"), true, picture,
                done -> send(t("delete"), () -> docker.removeNetwork(network.name()), done,
                        t("{0} deleted", network.name())));
    }

    private void showRun() {
        RunDialog dialog = new RunDialog((request, done) -> runWithRoot(() -> worker.execute(() -> {
            CommandEntry result = docker.run(request.image(), request.name(), request.ports());
            Platform.runLater(() -> {
                if (result.success()) {
                    done.accept(null);
                    hideOverlay();
                    notice(t("{0} started", request.image()), false);
                    refresh(true);
                } else {
                    done.accept(problem(result));
                }
            });
        }), () -> done.accept(t("needs root"))), this::hideOverlay);
        showOverlay(dialog);
    }

    /** The pulse in the bar: on while anything is out, with what was asked last. */
    private void busy(int by, String what) {
        busyCount = Math.max(0, busyCount + by);
        if (what != null) {
            working.setText(what);
        }
        working.setRunning(busyCount > 0);
        Parts.show(working, busyCount > 0);
    }

    // The tile under the container

    private void setConsoleMode(Console mode) {
        console = mode;
        Parts.lit(logsTab, mode == Console.LOGS);
        Parts.lit(shellTab, mode == Console.SHELL);
        Parts.lit(filesTab, mode == Console.FILES);
        Parts.lit(variablesTab, mode == Console.VARIABLES);
        consoleTile.setTitle(switch (mode) {
            case LOGS -> t("logs");
            case SHELL -> t("shell");
            case FILES -> t("files");
            case VARIABLES -> t("variables");
        });
        // Docker dates what a container writes in universal time, whatever the server's own.
        consoleTile.setTag(mode == Console.LOGS ? "UTC" : mode == Console.FILES ? t("read only") : "");
        boolean awake = selected != null && selected.state() == ContainerState.RUNNING;
        boolean closedBox = selected != null && !awake && (mode == Console.SHELL || mode == Console.FILES);
        Parts.show(logList, mode == Console.LOGS);
        Parts.show(followButton, mode == Console.LOGS);
        Parts.show(largeButton, mode == Console.LOGS);
        Parts.show(shellScroll, mode == Console.SHELL && !closedBox);
        Parts.show(execRow, mode == Console.SHELL && !closedBox && selected != null);
        Parts.show(peek, mode == Console.FILES && !closedBox && selected != null);
        Parts.show(variablesScroll, mode == Console.VARIABLES);
        Parts.show(asleep, closedBox);
        Parts.show(logEmpty, false);
        if (closedBox) {
            drawAsleep(selected);
            return;
        }
        if (selected == null) {
            return;
        }
        switch (mode) {
            case LOGS -> readLog(false);
            case SHELL -> { }
            case FILES -> {
                if (docker != null || previewListing != null) {
                    peek.show("/", true);
                }
            }
            case VARIABLES -> drawVariables();
        }
    }

    /** A shell and files need it to run: what it is doing instead, and what starts it. */
    private void drawAsleep(DockerContainer container) {
        asleep.getChildren().setAll(muted(DockerWords.state(container.state())));
        if (container.state().canStart()) {
            asleep.getChildren().add(previewed(t("start"), ActionPreview.Verb.START, () -> act(t("start"), container,
                    () -> docker.start(container.id()))));
        }
    }

    private PathPeek.Source peekSource() {
        return new PathPeek.Source() {
            @Override
            public void list(String path, Consumer<DirectoryListing> done) {
                DockerContainer container = selected;
                if (docker == null || container == null) {
                    if (previewListing != null) {
                        done.accept(previewListing);
                    }
                    return;
                }
                worker.execute(() -> {
                    ContainerFiles.Listing read = docker.browse(container.id(), path);
                    Platform.runLater(() -> {
                        if (read.failed() && !path.equals("/") && !read.problem().contains("no shell")) {
                            // What is mounted may be a file rather than a folder.
                            peek.show(path, false);
                        } else {
                            done.accept(read.failed() ? DirectoryListing.failed(path, said(read.problem()))
                                    : new DirectoryListing(path, read.entries(), read.truncated(), ""));
                        }
                    });
                });
            }

            @Override
            public void read(String path, Consumer<String> done) {
                DockerContainer container = selected;
                if (docker == null || container == null) {
                    return;
                }
                worker.execute(() -> {
                    ContainerFiles.FileRead read = docker.readInContainer(container.id(), path);
                    Platform.runLater(() -> done.accept(read.failed() ? "!" + said(read.problem())
                            : read.text().indexOf('\0') >= 0 ? "@@binary" : read.text().length() > LARGEST
                                    ? read.text().substring(0, LARGEST) : read.text()));
                });
            }
        };
    }

    /** What went wrong inside a container, as a state. */
    private static String said(String problem) {
        return problem.contains("no shell") ? t("no shell in this image") : problem.contains("cannot be opened")
                || problem.contains("cannot be read") ? t("closed") : Parts.lower(problem);
    }

    private void readLog(boolean quiet) {
        DockerContainer container = selected;
        if (container == null || docker == null || logReading || closed) {
            return;
        }
        if (!quiet) {
            logPulse.setText(t("reading"));
            logPulse.setRunning(true);
            Parts.show(logPulse, true);
        }
        logReading = true;
        int count = wantedLines;
        worker.execute(() -> {
            CommandEntry entry = docker.logs(container.id(), count);
            Platform.runLater(() -> {
                logReading = false;
                logPulse.setRunning(false);
                Parts.show(logPulse, false);
                if (selected == null || !selected.id().equals(container.id())) {
                    if (selected != null && console == Console.LOGS) {
                        readLog(false);
                    }
                    return;
                }
                if (entry.success()) {
                    fillLog(container, entry.output().isBlank() ? entry.error() : entry.output());
                } else {
                    logRead = true;
                    logEntries = List.of();
                    logList.show(container.name(), logEntries);
                    logEmpty.setText(problem(entry));
                    Parts.show(logEmpty, console == Console.LOGS);
                }
                if (count != wantedLines) {
                    // Asked for more lines while these were on their way.
                    readLog(false);
                }
            });
        });
    }

    /** The newest line at the bottom, where a terminal puts it. */
    private void fillLog(DockerContainer container, String text) {
        logRead = true;
        logEntries = JournalEntry.lines(text);
        logList.show(container.name(), logEntries);
        logEmpty.setText(t("nothing written"));
        Parts.show(logEmpty, logEntries.isEmpty() && console == Console.LOGS);
        showLarge();
    }

    private void toggleFollow() {
        following = !following;
        Parts.lit(followButton, following);
        followButton.setText(following ? t("following") : t("follow"));
        if (following) {
            readLog(true);
        }
    }

    /** The log over the whole screen. */
    private void enlarge() {
        DockerContainer container = selected;
        if (container == null) {
            return;
        }
        LogCard card = new LogCard(this, t("logs"), container.name(), this::hideOverlay, new LogCard.Hands() {
            @Override
            public void follow(boolean on) {
                if (following != on) {
                    toggleFollow();
                    showLarge();
                }
            }

            @Override
            public void readAsRoot() {
                readLog(false);
            }

            @Override
            public void lines(int count) {
                wantedLines = count;
                readLog(false);
            }
        });
        showOverlay(card);
        large = card;
        if (logRead) {
            showLarge();
        } else {
            card.reading();
        }
    }

    private void showLarge() {
        if (large != null && selected != null) {
            large.show(selected.name(), logEntries, false, false, following, wantedLines);
        }
    }

    private void drawVariables() {
        variables.getChildren().clear();
        if (details == null) {
            return;
        }
        if (details.env().isEmpty()) {
            variables.getChildren().add(muted(t("no variable")));
        }
        for (EnvVar one : details.env()) {
            variables.getChildren().add(variable(one));
        }
    }

    private HBox variable(EnvVar var) {
        Label key = new Label(var.key());
        key.getStyleClass().add("env-key");
        key.setMinWidth(Region.USE_PREF_SIZE);
        Label value = new Label(shown(var));
        value.getStyleClass().add("env-value");
        value.setWrapText(true);
        value.setMinHeight(Region.USE_PREF_SIZE);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        HBox row = new HBox(8, key, value);
        row.setAlignment(Pos.TOP_LEFT);
        if (var.sensitive()) {
            Button eye = bar(revealed.contains(var.key()) ? t("hide") : t("show"));
            eye.getStyleClass().add("apps-inline");
            eye.setOnAction(event -> {
                if (!revealed.add(var.key())) {
                    revealed.remove(var.key());
                }
                value.setText(shown(var));
                eye.setText(revealed.contains(var.key()) ? t("hide") : t("show"));
            });
            row.getChildren().add(eye);
        }
        return row;
    }

    private String shown(EnvVar var) {
        return var.sensitive() && !revealed.contains(var.key()) ? var.masked() : var.value();
    }

    private void runExec() {
        String command = execInput.getText().strip();
        if (command.isEmpty() || selected == null || docker == null) {
            return;
        }
        DockerContainer container = selected;
        execInput.clear();
        shellLine(CLOCK.format(Instant.now()) + "  " + container.name() + " $ " + command, "prompt-command");
        execInput.setDisable(true);
        busy(+1, container.name() + " $ " + command);
        worker.execute(() -> {
            CommandEntry entry = docker.exec(container.id(), command);
            Platform.runLater(() -> {
                busy(-1, null);
                execInput.setDisable(false);
                if (!entry.output().isEmpty()) {
                    shellLine(entry.output().stripTrailing(), "prompt-output");
                }
                if (!entry.error().isBlank()) {
                    shellLine(entry.error().stripTrailing(), "prompt-error");
                }
                shellLine(t("code {0}", entry.exitCode()) + "  ·  " + entry.duration().toMillis() + " ms",
                        "prompt-meta");
                execInput.requestFocus();
            });
        });
    }

    private void shellLine(String line, String styleClass) {
        Label block = new Label(line);
        block.getStyleClass().add(styleClass);
        block.setWrapText(true);
        block.setMinHeight(Region.USE_PREF_SIZE);
        shellOut.getChildren().add(block);
        while (shellOut.getChildren().size() > 400) {
            shellOut.getChildren().remove(0);
        }
        Platform.runLater(() -> {
            shellScroll.layout();
            shellScroll.setVvalue(1);
        });
    }

    // Root

    private void runWithRoot(Runnable action, Runnable refused) {
        if (docker != null && docker.needsRoot() && privilege.needsPassword()) {
            showOverlayOnTop(new SudoPrompt(privilege,
                    (command, done) -> worker.execute(() -> {
                        CommandEntry entry = docker.verify(command);
                        Platform.runLater(() -> done.accept(entry));
                    }),
                    () -> {
                        hideTopOverlay();
                        action.run();
                    },
                    () -> {
                        hideTopOverlay();
                        refused.run();
                    }));
        } else if (docker != null) {
            action.run();
        }
    }

    private void showOverlay(Region card) {
        hideOverlay();
        overlay = over(card);
    }

    private void showOverlayOnTop(Region card) {
        hideTopOverlay();
        topOverlay = over(card);
    }

    private StackPane over(Region card) {
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        StackPane layer = new StackPane(scrim, card);
        layer.setMinSize(0, 0);
        StackPane.setMargin(card, new Insets(24));
        getChildren().add(layer);
        return layer;
    }

    private void hideOverlay() {
        large = null;
        hideTopOverlay();
        if (overlay != null) {
            overlay.getChildren().forEach(node -> {
                if (node instanceof RunDialog dialog) {
                    dialog.stopAnimation();
                }
            });
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    private void hideTopOverlay() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    /** The line at the bottom: what happened last, kept until the next thing does. */
    private void notice(String text, boolean error) {
        statusMessage.setText(text);
        statusMessage.setUserData(Boolean.TRUE);
        statusMode.getStyleClass().setAll("label", "status-mode", error ? "status-mode-error" : "status-mode-ok");
        statusMode.setText(error ? t("refused") : t("done"));
    }

    private void switchView(View next) {
        view = next;
        showView();
        refresh(true);
    }

    private void showView() {
        cluster.setVisible(view == View.CONTAINERS);
        imagesMap.setVisible(view == View.IMAGES);
        networksMap.setVisible(view == View.NETWORKS);
        Parts.lit(containersTab, view == View.CONTAINERS);
        Parts.lit(imagesTab, view == View.IMAGES);
        Parts.lit(networksTab, view == View.NETWORKS);
        leftTile.setTitle(switch (view) {
            case CONTAINERS -> t("containers");
            case IMAGES -> t("images");
            case NETWORKS -> t("networks");
        });
    }

    // Building

    private HBox buildBar() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label("docker");
        window.getStyleClass().add("term-window");
        Label who = new Label(status.usable() ? t("engine {0}", status.version())
                + (docker != null && docker.needsRoot() ? "  ·  " + t("through root") : "") : t("no engine"));
        who.getStyleClass().add("term-window-quiet");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, who, spacer, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");
        return bar;
    }

    private HBox buildActions() {
        Parts.lit(containersTab, true);
        containersTab.setOnAction(event -> switchView(View.CONTAINERS));
        imagesTab.setOnAction(event -> switchView(View.IMAGES));
        networksTab.setOnAction(event -> switchView(View.NETWORKS));
        Button run = bar(t("run a container"));
        run.getStyleClass().add("apps-lit");
        run.setOnAction(event -> showRun());
        Button free = bar(t("free space"));
        free.setOnAction(event -> showFree());
        Button reread = bar(t("re-read"));
        reread.setOnAction(event -> refresh(true));
        Region rule = new Region();
        rule.getStyleClass().add("rail-separator");
        rule.setMinSize(1, 16);
        rule.setMaxSize(1, 16);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        working.setRunning(false);
        Parts.show(working, false);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, containersTab, imagesTab, networksTab, rule, reread, run, free, spacer,
                working, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    private HBox buildBody() {
        leftTile = new Tile(t("containers"), center).accent("tile-cyan");
        center.setMinSize(0, 0);
        leftTile.setMinWidth(480);
        leftTile.setMinHeight(0);
        HBox.setHgrow(leftTile, Priority.ALWAYS);

        actionStatus.setWrapText(true);
        actionStatus.setMinHeight(Region.USE_PREF_SIZE);
        Parts.show(actionStatus, false);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.setPadding(new Insets(4, 0, 0, 0));
        VBox column = new VBox(8, facts, actions, actionStatus, hull, emptyPick);
        column.setMinWidth(0);
        Parts.show(emptyPick, false);
        // Short windows scroll the container rather than push its log off the screen.
        ScrollPane columnScroll = new ScrollPane(column) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth();
                return Math.ceil(column.prefHeight(inner > 0 ? inner : -1)) + 4;
            }
        };
        columnScroll.setFitToWidth(true);
        columnScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        columnScroll.getStyleClass().add("track-scroll");
        columnScroll.setMinHeight(0);
        containerTile = new Tile(t("container"), columnScroll).accent("tile-violet");
        column.heightProperty().addListener((observable, before, now) -> columnScroll.requestLayout());

        logsTab.setOnAction(event -> setConsoleMode(Console.LOGS));
        shellTab.setOnAction(event -> setConsoleMode(Console.SHELL));
        filesTab.setOnAction(event -> setConsoleMode(Console.FILES));
        variablesTab.setOnAction(event -> setConsoleMode(Console.VARIABLES));
        followButton.setOnAction(event -> toggleFollow());
        largeButton.setOnAction(event -> enlarge());
        Region tabGap = new Region();
        HBox.setHgrow(tabGap, Priority.ALWAYS);
        HBox tabs = new HBox(14, logsTab, shellTab, filesTab, variablesTab, tabGap, followButton, largeButton);
        tabs.setAlignment(Pos.CENTER_LEFT);
        peek = new PathPeek(peekSource(), null);
        logPulse.setRunning(false);
        Parts.show(logPulse, false);
        StackPane shown = new StackPane(logList, logEmpty, shellScroll, peek, variablesScroll, asleep);
        for (Node node : List.of(logEmpty, asleep)) {
            StackPane.setAlignment(node, Pos.TOP_LEFT);
        }
        shown.setMinHeight(0);
        shellScroll.setMinHeight(0);
        variablesScroll.setMinHeight(0);
        VBox.setVgrow(shown, Priority.ALWAYS);
        Label sign = new Label("$");
        sign.getStyleClass().add("prompt-sign");
        execInput.getStyleClass().add("kfind");
        execInput.setPromptText(t("command"));
        execInput.setOnAction(event -> runExec());
        HBox.setHgrow(execInput, Priority.ALWAYS);
        execRow = new HBox(10, sign, execInput);
        execRow.setAlignment(Pos.CENTER_LEFT);
        VBox consoleBox = new VBox(8, tabs, logPulse, shown, execRow);
        consoleBox.setMinHeight(0);
        consoleTile = new Tile(t("logs"), consoleBox).accent("tile-green");
        consoleTile.setMinHeight(0);
        consoleTile.setPrefHeight(120);
        VBox.setVgrow(consoleTile, Priority.ALWAYS);

        // The container takes what it needs, its log everything else, and never less than half a dozen lines.
        VBox right = new VBox(18, containerTile, consoleTile) {
            @Override
            protected void layoutChildren() {
                double room = getHeight() - getSpacing();
                double wanted = Math.min(Math.max(120, room - Math.max(150, room * 0.32)),
                        containerTile.prefHeight(getWidth()));
                containerTile.setMinHeight(wanted);
                containerTile.setMaxHeight(wanted);
                super.layoutChildren();
            }
        };
        right.setMinHeight(0);
        right.setMinWidth(430);
        right.setPrefWidth(540);
        right.setMaxWidth(620);

        HBox body = new HBox(18, leftTile, right);
        body.widthProperty().addListener((observable, before, now) ->
                right.setPrefWidth(Math.max(430, Math.min(600, now.doubleValue() * 0.41))));
        body.getStyleClass().add("tiles");
        return body;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        readLabel.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, readLabel);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("status-line");
        return line;
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        return scroll;
    }

    private static Button bar(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        return button;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }

    private void say(String line, boolean bad) {
        actionStatus.getStyleClass().setAll("label", bad ? "kstatus-problem" : "kstatus-note");
        actionStatus.setText(line);
        Parts.show(actionStatus, !line.isEmpty());
    }

    private static String problem(CommandEntry entry) {
        String error = entry.error().strip();
        if (!error.isEmpty()) {
            return Parts.lower(error.lines().findFirst().orElse(""));
        }
        return entry.ran() ? t("code {0}", entry.exitCode()) : t("could not run");
    }

    /** What an action on the picked container would do, for the preview over its button. */
    private ActionPreview.Scene scene(ActionPreview.Verb verb) {
        DockerContainer container = selected;
        if (container == null) {
            return null;
        }
        // docker rm -f takes the container and its own changes; the image and the volumes stay.
        List<String> kept = new ArrayList<>(List.of(t("image")));
        int volumes = details == null ? 0 : details.mounts().size();
        if (volumes > 0) {
            kept.add(volumes == 1 ? t("1 volume") : t("{0} volumes", volumes));
        }
        return ActionPreview.Scene.of(verb, container.name(), Glyph.Kind.BOX)
                .serving(!container.publishedPorts().isEmpty())
                .running(container.state().isRunning())
                .keeping(verb == ActionPreview.Verb.REMOVE ? kept : List.of());
    }

    /** The stack's containers restarted one after the other, as docker restart does with several. */
    private ActionPreview.Scene stackScene(String project) {
        List<DockerContainer> members = listed.stream().filter(one -> project.equals(one.project())).toList();
        return ActionPreview.Scene.of(ActionPreview.Verb.RESTART_EACH, project, Glyph.Kind.BOX)
                .units(Math.max(1, members.size()))
                .serving(members.stream().anyMatch(one -> !one.publishedPorts().isEmpty()));
    }

    // Previews reach in through these.

    DockerCluster cluster() {
        return cluster;
    }

    ContainerHull hull() {
        return hull;
    }

    ImagesMap imagesMap() {
        return imagesMap;
    }

    NetworksMap networksMap() {
        return networksMap;
    }

    /** Only for the previews: the preview of an action on the picked container, frozen at a moment. */
    ActionPreview previewForPreview(ActionPreview.Verb verb) {
        return ActionPreview.picture(scene(verb));
    }

    void selectForPreview(DockerContainer container, ContainerDetails read) {
        showContainer(container);
        showDetails(read);
    }

    /**
     * Shows a container listing without a server, for previews.
     */
    void showFilesForPreview(String path, ContainerFiles.Listing listing) {
        previewListing = new DirectoryListing(path, listing.entries(), listing.truncated(), "");
        setConsoleMode(Console.FILES);
        peek.show(path, true);
    }

    void showVariablesForPreview() {
        setConsoleMode(Console.VARIABLES);
    }

    void showLogsForPreview(String text) {
        fillLog(selected, text);
    }

    void enlargeForPreview() {
        enlarge();
    }

    void showImagesForPreview(DockerDisk read) {
        view = View.IMAGES;
        showView();
        showDisk(read);
    }

    void showNetworksForPreview(List<DockerNetwork> read) {
        view = View.NETWORKS;
        networks = read;
        showView();
        networksMap.show(networks, listed, selected == null ? "" : selected.id());
    }

    void showCardForPreview(Region card) {
        showOverlay(card);
    }

    void confirmForPreview(DockerImage image) {
        confirmRemoveImage(image);
    }

    void confirmDeleteForPreview() {
        confirmDelete();
    }

    void confirmDisconnectForPreview(DockerNetwork network, String container) {
        confirmDisconnect(network, container);
    }
}
