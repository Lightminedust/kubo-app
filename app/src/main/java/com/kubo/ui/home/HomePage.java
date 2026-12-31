package com.kubo.ui.home;

import com.kubo.command.CommandService;
import com.kubo.github.Git;
import com.kubo.github.GitService;
import com.kubo.hardware.Hardware;
import com.kubo.health.Finding;
import com.kubo.logs.Deeds;
import com.kubo.model.secrets.Secrets;
import com.kubo.monitor.Pulse;
import com.kubo.monitor.PulseWatch;
import com.kubo.secrets.SecretsService;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Dock;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.look.Facts;
import com.kubo.ui.look.LookTray;
import com.kubo.ui.look.Looks;
import com.kubo.ui.look.Saying;
import com.kubo.ui.look.Wallpaper;
import com.kubo.ui.look.Worn;
import com.kubo.ui.server.ServerPage;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * The first page of a server, made like a desktop: the sign of every screen it has, on the picture the user chose. How the machine is
 * loaded and what there is to do on it stand at its side, and open the page that tells them in full, in the same place.
 *
 * <p>What stands on it is what that page read already; only the clones and the secrets are asked for them, once the checks are over.
 */
public final class HomePage extends StackPane {

    private static final System.Logger LOG = System.getLogger(HomePage.class.getName());
    /** A screen left and opened in turn is not read again each time. */
    private static final long AGAIN = 20_000_000_000L;
    /** What was done from here shows on the server a little later at most. */
    private static final long SHOWS = 15_000_000_000L;
    /** What happened since the last visit is told once it is known, at most so many things. */
    private static final int GREETED = 3;

    private final HomeMap map = new HomeMap();
    private final Looks looks = Looks.shared();
    private final Wallpaper wall = new Wallpaper(looks, this::facts);
    private final StackPane tiles = new StackPane(wall, map);
    /** Where the look is chosen: in the place of what stands at the left, while it is open. */
    private final LookTray tray = new LookTray(looks, this::facts, () -> look(false));
    private final InvalidationListener dressed = observable -> dress();
    private Consumer<Boolean> onLook = on -> { };
    private Machine machine = Machine.NONE;
    /** What else stands on the picture, at its foot. */
    private Region dock;
    private final ServerPage page;
    private final Consumer<String> onOpen;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-home");
        thread.setDaemon(true);
        return thread;
    });
    private final InvalidationListener windows = observable -> Platform.runLater(this::windows);
    private final InvalidationListener links = observable -> linksRead();

    private Server server;
    private GitService git;
    private SecretsService keys;
    private Hardware.Shape shape;
    private List<String> platforms;
    private List<Git.Summary> clones;
    private Secrets secrets;
    private final Set<Place> silent = EnumSet.noneOf(Place.class);
    /** Being read now for the desktop, and those to be read once more after that. */
    private final Set<Place> asked = EnumSet.noneOf(Place.class);
    private final Set<Place> next = EnumSet.noneOf(Place.class);
    /** Whether the clones and the secrets were asked for: not before the checks are over, there is one line to the server. */
    private boolean started;
    /** Clicked before it was known how far this session may read: their windows open once it is. */
    private final Set<Place> waiting = EnumSet.noneOf(Place.class);
    /** Opened since the window was last in front. */
    private final Set<Place> visited = EnumSet.noneOf(Place.class);
    private final Map<Place, Long> readAt = new EnumMap<>(Place.class);
    private Runnable onTurn = () -> { };
    private boolean closed;

    // What the picture says
    private final Sayings.Acts acts = new Sayings.Acts() {
        @Override
        public void open(String key) {
            HomePage.this.open(key);
        }

        @Override
        public void pick(Finding finding) {
            detail(finding);
        }
    };
    private final PulseWatch pulses = new PulseWatch();
    private final Strain strain = new Strain();
    private Pulse pulse;
    private long pulseAt;
    /** When something was last changed from here, null when nothing was. */
    private volatile Long did;
    private boolean greeted;

    /** @param onOpen opens a screen by its name, or on one thing of it: "services:nginx" */
    public HomePage(ServerPage page, Consumer<String> onOpen) {
        this.page = page;
        this.onOpen = onOpen;
        setMinSize(0, 0);
        tiles.setMinSize(0, 0);
        Worn.itself(tiles);
        wall.setPanes(this::panes);
        wall.setRoom(HomePlan::free);
        addEventFilter(InputEvent.ANY, event -> wall.touched());
        tiles.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            wall.pointed(event.getX(), event.getY());
            Wallpaper.Spoken its = wall.spoken();
            wall.pointAt(its != null && its.where().contains(event.getX(), event.getY()));
        });
        tiles.addEventHandler(MouseEvent.MOUSE_EXITED, event -> wall.pointAt(false));
        wall.setOnSaid(map::paint);
        map.setSpoken(wall::spoken);
        map.setGlass(wall::glass);
        // A click where there is nothing: it goes on to what it has to say next.
        map.setOnBlank(wall::next);
        tiles.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && looking()) {
                look(false);
                event.consume();
            }
        });
        StackPane.setAlignment(tray, Pos.CENTER_LEFT);
        InvalidationListener sized = observable -> {
            if (looking()) {
                fit();
            }
        };
        tiles.widthProperty().addListener(sized);
        tiles.heightProperty().addListener(sized);
        glassy(tray);
        looks.nowProperty().addListener(new WeakInvalidationListener(dressed));
        dress();
        getChildren().add(tiles);
        map.setNames(this::name);
        map.setOnOpen(this::open);
        map.setOnMachine(() -> detail(null));
        map.setOnHealth(() -> detail(null));
        map.setOnPick(this::detail);
        map.setOnCheck(page::recheck);
        page.setOnBack(this::tiles);
        page.setOnRead(this::refresh);
        page.setOnPulse(() -> !detailed() && !looks.now().quiet(), this::felt);
        Window.getWindows().addListener(new WeakInvalidationListener(windows));
    }

    private void dress() {
        map.setStyle(looks.style());
    }

    /** What the picture may tell of the machine. */
    private Facts facts() {
        return facts(machine);
    }

    static Facts facts(Machine machine) {
        return new Facts(machine.name(), machine.facts(), machine.gauges().stream().map(one -> new Facts.Gauge(one.name(), one.share(), one.said())).toList(),
                machine.takers().stream().map(one -> new Facts.Taker(one.name(), one.cpu(), one.memory())).toList());
    }

    /** Opens where the look is chosen, or closes it. */
    public void look(boolean on) {
        if (on == looking()) {
            return;
        }
        if (on) {
            tiles();
            tiles.getChildren().add(tray);
            fit();
            tray.begin();
        } else {
            tiles.getChildren().remove(tray);
            map.requestFocus();
        }
        map.aside(on);
        wall.requestLayout();
        onLook.accept(on);
    }

    private void fit() {
        double w = tiles.getWidth();
        double h = tiles.getHeight();
        StackPane.setMargin(tray, new Insets(0, 0, Dock.TALL, HomePlan.of(w, h).clock().x()));
        tray.fit(HomePlan.aside(w, h));
    }

    public boolean looking() {
        return tiles.getChildren().contains(tray);
    }

    /** Told each time the look can be chosen, or no longer. */
    public void setOnLook(Consumer<Boolean> onLook) {
        this.onLook = onLook;
    }

    /** The bar that stands over the foot of this page: it is of the same glass as the panes. */
    public void setDock(Region dock) {
        this.dock = dock;
        glassy(dock);
    }

    /** The glass behind it follows it when the window changes its size, or this what it holds. */
    private void glassy(Region its) {
        ChangeListener<Object> moved = (observable, before, now) -> Platform.runLater(wall::requestLayout);
        its.localToSceneTransformProperty().addListener(moved);
        its.layoutBoundsProperty().addListener(moved);
    }

    private List<Wallpaper.Pane> panes() {
        List<Wallpaper.Pane> all = new ArrayList<>();
        HomePlan.of(wall.getWidth(), wall.getHeight()).panes(looking()).forEach(one -> all.add(new Wallpaper.Pane(one.x(), one.y(), one.wide(), one.tall())));
        for (Region one : dock == null ? List.of(tray) : List.of(tray, dock)) {
            if (one.getScene() != null && one.getScene() == wall.getScene() && one.getWidth() > 0) {
                Bounds its = wall.sceneToLocal(one.localToScene(one.getLayoutBounds()));
                all.add(new Wallpaper.Pane(its.getMinX(), its.getMinY(), its.getWidth(), its.getHeight()));
            }
        }
        return all;
    }

    /** Told each time it turns from the desktop to the page of the server, or back. */
    public void setOnTurn(Runnable onTurn) {
        this.onTurn = onTurn;
    }

    /** Once it is known how far this session may read. */
    public void attach(Server server, GitService git, SecretsService keys) {
        this.server = server;
        this.git = git;
        this.keys = keys;
        waiting.clear();
        map.opening(waiting);
        server.linksProperty().addListener(new WeakInvalidationListener(links));
        windows();
        refresh();
    }

    /** What the server runs its things in: docker, kubernetes, machines. */
    public void setPlatforms(List<String> platforms) {
        this.platforms = List.copyOf(platforms);
        refresh();
    }

    /** What the machine looks like, once that was read. */
    public void setShape(Hardware.Shape shape) {
        if (shape != this.shape) {
            this.shape = shape;
            refresh();
        }
    }

    private void linksRead() {
        silent.remove(Place.SERVERS);
        refresh();
    }

    /** The links of the server had no answer. */
    public void linksUnread() {
        silent.add(Place.SERVERS);
        refresh();
    }

    // The two faces of it

    public void tiles() {
        turn(tiles);
    }

    /** The page of the server, on what repairs this finding; null for the whole of it. */
    public void detail(Finding finding) {
        page.cure(finding);
        look(false);
        turn(page);
    }

    public boolean detailed() {
        return getChildren().contains(page);
    }

    private void turn(javafx.scene.Node face) {
        if (!getChildren().contains(face)) {
            getChildren().setAll(face);
            onTurn.run();
        }
    }

    // What it reads by itself

    /** The window is in front again: what may have been changed in the screens opened from it is read again. */
    public void back() {
        windows();
        Set<Place> done = EnumSet.copyOf(opened());
        done.addAll(visited);
        visited.clear();
        long now = System.nanoTime();
        done.removeIf(place -> now - readAt.getOrDefault(place, now - 2 * AGAIN) < AGAIN);
        Set<String> areas = new HashSet<>();
        for (Place place : done) {
            readAt.put(place, now);
            switch (place) {
                case FILES -> areas.add("disk");
                case DOCKER -> areas.addAll(List.of("machine", "docker"));
                case GITHUB, KEYS -> {
                    if (started) {
                        read(place);
                    }
                }
                case SERVERS -> { }
                default -> areas.add(place.screen());
            }
        }
        page.readAgain(areas);
    }

    /** What reads as root may read more, or no longer does. */
    public void rootChanged() {
        if (started) {
            read(Place.GITHUB);
            read(Place.KEYS);
        }
    }

    public void close() {
        closed = true;
        worker.shutdownNow();
    }

    /** What a screen is called: the containers go by what the server runs them with. */
    private String name(Place place) {
        if (place != Place.DOCKER || platforms == null || platforms.isEmpty()) {
            return ScreenSigns.of(place.screen()).words();
        }
        return platforms.size() == 1 ? t(platforms.get(0)) : t("containers");
    }

    private void open(String key) {
        String screen = key.replaceFirst("[:#].*$", "");
        for (Place place : Place.values()) {
            if (place.screen().equals(screen) || place == Place.DOCKER && (screen.equals("kubernetes") || screen.equals("machines"))) {
                if (waiting.contains(place)) {
                    return;
                }
                visited.add(place);
                if (server == null) {
                    waiting.add(place);
                    map.opening(waiting);
                }
            }
        }
        // The sign of the containers opens whatever the server has; what is counted under one project, the map they are all on.
        onOpen.accept(key.equals("docker") ? "containers" : key.startsWith("docker#") ? "docker" : key);
    }

    private void refresh() {
        if (closed) {
            return;
        }
        ServerPage.Known known = page.known();
        if (!started && git != null && !known.checking()) {
            started = true;
            read(Place.GITHUB);
            read(Place.KEYS);
        }
        map.show(Sights.of(known, new Sights.More(platforms, clones, secrets, server == null ? null : server.links(), silent), Instant.now()));
        machine = Sights.machine(known, shape);
        map.show(machine);
        Health health = Sights.health(known);
        map.show(health);
        says(known, health);
    }

    // What the picture says

    private void says(ServerPage.Known known, Health health) {
        if (known.server() != null) {
            known.server().metrics().ifPresent(strain::read);
        }
        if (server == null) {
            return;
        }
        wall.know(Sayings.calm(known, machine, health, pulse, looks.now().written(), ZoneId.systemDefault(), Instant.now(), acts),
                Sayings.wrong(known, health, strain, acts));
        if (!greeted && !known.checking()) {
            greeted = true;
            page.news(GREETED).forEach(one -> wall.tell(Sayings.since(one, LocalDateTime.now(), acts)));
        }
    }

    /** Something was sent to the server, from any of its screens. On the thread that sent it. */
    public void did(CommandService.Logged logged) {
        if (Deeds.of(logged.entry().command()).acts()) {
            did = System.nanoTime();
        }
    }

    /** The server was read again: what changed meanwhile is said, and what shows it is read again. */
    private void felt(Pulse now) {
        if (closed) {
            return;
        }
        long at = System.nanoTime();
        Long last = did;
        List<PulseWatch.News> news = pulses.read(now, last != null && last - pulseAt > -SHOWS, at);
        pulse = now;
        pulseAt = at;
        LocalTime clock = LocalTime.now();
        news.forEach(one -> wall.tell(Sayings.happened(one, clock, acts)));
        Set<String> areas = Sayings.areas(news);
        if (!areas.isEmpty()) {
            page.readAgain(areas);
        }
        refresh();
    }

    private void read(Place what) {
        if (git == null || closed) {
            return;
        }
        if (!asked.add(what)) {
            next.add(what);
            return;
        }
        readAt.put(what, System.nanoTime());
        worker.execute(() -> {
            List<Git.Summary> found = null;
            Secrets held = null;
            try {
                if (what == Place.GITHUB) {
                    found = git.find();
                } else {
                    held = keys.read();
                }
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG, "Not read for the home: " + what, e);
            }
            List<Git.Summary> its = found;
            Secrets hers = held;
            Platform.runLater(() -> {
                asked.remove(what);
                if (its != null) {
                    clones = its;
                    silent.remove(what);
                } else if (hers != null) {
                    secrets = hers;
                    silent.remove(what);
                } else {
                    silent.add(what);
                }
                refresh();
                if (next.remove(what)) {
                    read(what);
                }
            });
        });
    }

    /** The places whose window is open. */
    private Set<Place> opened() {
        Set<Place> open = EnumSet.noneOf(Place.class);
        for (Window window : Window.getWindows()) {
            String screen = Servers.screenOf(window);
            if (server == null || screen == null || !window.isShowing() || !(window instanceof Stage stage) || Servers.of(stage) != server) {
                continue;
            }
            for (Place place : Place.values()) {
                if (place.screen().equals(screen) || place == Place.DOCKER && screen.equals("containers")) {
                    open.add(place);
                }
            }
        }
        return open;
    }

    private void windows() {
        if (!closed) {
            Set<Place> open = opened();
            visited.addAll(open);
            map.open(open);
        }
    }

    /** Only for the previews: a server nobody has. */
    void showForPreview(HomePreview.Its its, Saying said) {
        closed = true;
        map.show(its.sights());
        machine = its.machine();
        map.show(machine);
        map.show(its.health());
        map.showForPreview(null, HomePreview.NOW);
        if (said != null) {
            wall.saidForPreview(said);
        }
        wall.requestLayout();
    }
}
