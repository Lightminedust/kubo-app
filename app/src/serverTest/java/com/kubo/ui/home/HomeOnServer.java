package com.kubo.ui.home;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.health.Gauge.Tone;
import com.kubo.i18n.Words;
import com.kubo.monitor.Pulse;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Attentive;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.look.Look;
import com.kubo.ui.look.LookTray;
import com.kubo.ui.look.Looks;
import com.kubo.ui.look.Saying;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.ScopeView;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Slider;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import javax.imageio.ImageIO;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The home of a server in the main window, on throwaway servers: what it tells of each screen against what the server says, the note that comes
 * beside what is pointed at, every sign opens its screen, the time, the load and what there is to do at its side, the accounts, the dock, the
 * page of the server and the way back, the shell, what is changed elsewhere, and the keys.
 *
 * <p>Run with {@code gradlew homeTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/home-test.
 */
public final class HomeOnServer {

    /** WHOLE: a server that has containers, a firewall, a clone and a key. PLAIN: one that has services and nothing else. WEARS: the first one, whose
     * windows are looked at in every look. */
    private enum Part {
        WHOLE("kubo-docker-test", "docker-docker"), PLAIN("kubo-services-test", "docker-services"), WEARS("kubo-docker-test", "docker-docker");

        private final String image;
        private final String folder;

        Part(String image, String folder) {
            this.image = image;
            this.folder = folder;
        }
    }

    /** Where the look is chosen, as the dock names it. */
    private static final String LOOK = Words.context("dock", "look");
    private static final List<String> DOCK = List.of(t("desktop"), t("server"), t("packages"), "shell", t("local shell"), "logs", LOOK);
    private static Part part;
    private static String name;
    private static int port;
    /** What is asked beside the window, to know what is true. */
    private static ServerConnection admin;
    private static Stage main;
    private static Server server;
    private static final AtomicBoolean ENDED = new AtomicBoolean();

    private HomeOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folders = Path.of(args[1]);
        if (args.length < 3) {
            for (Part one : Part.values()) {
                if (DataLab.run(30, "docker", "images", "-q", one.image).isBlank()) {
                    DataLab.must(900, "docker", "build", "-q", "-t", one.image, folders.resolve(one.folder).toString());
                }
            }
            System.exit(ScreenDriver.together(HomeOnServer.class, Part.values(), args));
        }
        part = Part.valueOf(args[2]);
        name = "kubo-home-" + part.name().toLowerCase();
        port = 2471 + part.ordinal();
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            DataLab.run(60, "docker", "rm", "-f", "-v", name);
            DataLab.must(60, "docker", "run", "-d", "--name", name, "--hostname", "shop-1", "--privileged", "--cgroupns=private", "--tmpfs", "/run",
                    "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + port + ":22", part.image);
            admin = reach();
            if (part != Part.PLAIN) {
                sudo("sh /usr/local/lib/yard/yard.sh");
                sudo("git init -q -b main /srv/shop && cd /srv/shop && echo shop > README.md && git add README.md\n"
                        + "git -c user.name=nadia -c user.email=nadia@example.com commit -q -m 'The shop opens' && cd /\n"
                        + "install -d -m 700 -o deploy -g deploy /home/deploy/.ssh\n"
                        + "ssh-keygen -q -t ed25519 -N '' -f /home/deploy/.ssh/id_shop && chown deploy: /home/deploy/.ssh/id_shop*\n"
                        + "chmod 644 /home/deploy/.ssh/id_shop\n"
                        + "systemd-run -q --unit=shop-backup --on-calendar='*-*-* 03:30' true");
            } else {
                sudo("useradd -m nell && echo 'nell:kubo-test-pass' | chpasswd");
            }
            open();
            if (part == Part.WEARS) {
                asRoot();
                whatTheyWear();
            } else {
                whole();
            }
            itIsLeft();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (main != null) {
                shot(main, "99-broke");
                note("home: " + (there("HomeMap") ? told() : "not shown"));
            }
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", name);
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void whole() throws Exception {
        theDock();
        asASimpleAccount();
        whatIsPointedAtTellsMore();
        everySignOpensItsScreen();
        asRoot();
        whatTimeItIs();
        howItIsLoaded();
        whatThereIsToDo();
        theAccounts();
        thePageBehind();
        whatIsDoneElsewhere();
        whatThePictureSays();
        theKeys();
        theLook();
    }

    /** Every window of the server, and the pages of the main one, in each look. */
    private static void whatTheyWear() throws Exception {
        whatTheNetworkWears();
        whatItWears(Place.DOCKER, "containers", "docker", "DockerMap");
        whatItWears(Place.DATABASES, "databases", "databases", "DataMap");
        whatItWears(Place.GITHUB, "github", "github", "RepoMap", "shop");
        whatItWears(Place.FILES, "files", "files", "BranchCanvas");
        whatItWears(Place.KEYS, "keys", "keys", "KeysMap", "id_shop");
        whatItWears(Place.SERVICES, "services", "services", "ServicesList", "ssh|docker");
        whatItWears(Place.TASKS, "tasks", "tasks", "Agenda", "shop-backup.*");
        whatItWears(Place.USERS, "users", "users", "PeopleMap", "deploy");
        // Once its figures are read: until then it is another picture.
        whatItWears(Place.SERVERS, "servers", "servers", "FleetMap", "\\d+ %");
        press(root(main), t("server"));
        whatAPageWears("server", "UsePicture", "docker.*");
        press(root(main), t("packages"));
        whatAPageWears("packages", "PackagesList", "[a-z].*");
        press(root(main), t("desktop"));
        waitFor("the desktop is back", () -> there("HomeMap"), 5_000);
    }

    /** A page of the main window: it stands in the look of the home, whichever it is, and so does what is around it. */
    private static void whatAPageWears(String page, String map, String read) throws Exception {
        waitFor("the page of the " + page + " is read", () -> drawn(root(main), map).stream().anyMatch(one -> one.matches(read)), 60_000);
        Thread.sleep(600);
        List<String> names = fx(() -> drawn(root(main), map));
        WritableImage first = seen(main);
        shot(main, "19-" + page);
        for (String one : List.of("cat", "night", "snow", "ascii", "fuji", "planet", "city", "macos", "gemmie", "creepy", "shell")) {
            act(() -> Looks.shared().show(new Look(one, "", "", true, false, "", 0, 0)));
            waitFor("the " + page + " is in " + one, () -> Worn.in(find(root(main), map)).equals(Looks.shared().style())
                    && !main.getScene().getStylesheets().contains(KuboApp.STYLESHEET), 3_000);
            Thread.sleep(300);
            List<String> now = fx(() -> drawn(root(main), map));
            List<String> gone = names.stream().filter(name -> name.matches("[a-z][a-z-]{2,}") && !String.join(" ", now).contains(name)).toList();
            check("with every name still there" + (gone.isEmpty() ? "" : ", but " + gone), gone.isEmpty());
            shot(main, "19-" + page + "-" + one);
        }
        act(() -> Looks.shared().show(new Look("kubo", "", "", true, false, "", 0, 0)));
        waitFor("and back in the first one", () -> Worn.in(main.getScene()).equals(Style.KUBO), 3_000);
        Thread.sleep(600);
        double left = apart(first, seen(main));
        check("with nothing left of the others: " + left, left < 0.03);
    }

    private static void open() throws Exception {
        ServerConnection connection = reach();
        main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 767, Color.web("#0a0a0f"));
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> ENDED.set(true));
            window.setContent(Scenery.behind(deck));
            // As the application does: back in front, the screen reads what it missed.
            Attentive.bind(stage, ScopeView.ATTENTION, deck::resume);
            ScreenDriver.deafToTheMouse(stage);
            stage.show();
            deck.start(connection);
            return stage;
        });
        server = Servers.first();
        waitFor("the session opens on its desktop", () -> there("HomeMap"), 30_000);
        check("and not on the page behind them", fx(() -> !there("ServerPage")));
        check("every screen has its place at once", fx(() -> java.util.Arrays.stream(Place.values()).allMatch(one -> HomeTiles.words(map(), one).contains(called(one)))));
        shot(main, "01-opens");
        tooEarly();
    }

    /** What is clicked before the rights of the session are known says so at once, and opens as soon as they are. */
    private static void tooEarly() throws Exception {
        boolean early = fx(() -> {
            if (of("HomePage", "server") != null) {
                return false;
            }
            Point2D at = HomeTiles.title(map(), "network");
            javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), at.getX(), at.getY()));
            button(root(main), t("packages")).fire();
            return true;
        });
        if (!early) {
            note("the rights were known before anything could be clicked");
            return;
        }
        check("what was clicked says that it opens", fx(() -> ((java.util.Set<?>) of("HomeMap", "opening")).contains(Place.NETWORK)
                || Servers.window(server, "network") != null));
        check("and so does the dock", fx(() -> of("Dock", "coming") == button(root(main), t("packages")) || !there("HomeMap")));
        Thread.sleep(150);
        shot(main, "01b-opening");
        waitFor("the window opens by itself", () -> Servers.window(server, "network") != null, 40_000);
        waitFor("the page too", () -> !there("HomeMap") && of("Dock", "coming") == null, 20_000);
        shut("network");
        press(root(main), t("desktop"));
        waitFor("the desktop is back, nothing on it waits", () -> there("HomeMap") && ((java.util.Set<?>) of("HomeMap", "opening")).isEmpty(), 5_000);
    }

    /** The pages and the shells, each with its name; under the pointer a sign grows, and none leaves its place. */
    private static void theDock() throws Exception {
        check("the pages and the shells are in the dock with their names", fx(() -> DOCK.stream().allMatch(one -> {
            Button way = button(dock(), one);
            return way != null && way.getWidth() >= Math.floor(way.prefWidth(-1));
        })));
        List<String> gone = List.of("map", "carte", t("files"), "services", t("tasks"), t("users"), t("network"), "docker", "github");
        check("the other screens are not: they have their signs", fx(() -> gone.stream().allMatch(one -> button(root(main), one) == null)));
        dockIsSeen("as it opens");
        double[] before = places(DOCK);
        for (String one : DOCK) {
            act(() -> {
                Button way = button(dock(), one);
                Node bar = way.getParent();
                Point2D at = bar.sceneToLocal(way.localToScene(way.getWidth() / 2, 10));
                point(bar, at.getX(), at.getY());
            });
            Thread.sleep(260);
            check(one + " grows under the pointer", fx(() -> sign(one).getScaleX()) > 0.6);
        }
        check("and nothing leaves its place", Arrays.equals(before, places(DOCK)));
        act(() -> javafx.event.Event.fireEvent(button(root(main), "logs").getParent(), pointer(MouseEvent.MOUSE_EXITED, 0, 0)));
        waitFor("away from it they are as before", () -> DOCK.stream().allMatch(one -> Math.abs(sign(one).getScaleX() - 0.5) < 0.01), 3_000);
        check("the desktop is the page that is lit", fx(() -> lit().equals(List.of(t("desktop")))));
    }

    private static Node sign(String one) {
        return ((Parent) button(dock(), one).getGraphic()).getChildrenUnmodifiable().get(0);
    }

    private static double[] places(List<String> names) throws Exception {
        return fx(() -> names.stream().mapToDouble(one -> button(dock(), one).localToScene(0, 0).getX()).toArray());
    }

    /** What the dock shows as open. */
    private static List<String> lit() {
        return ScreenDriver.all(root(main)).stream().filter(one -> one instanceof Button way && way.getStyleClass().contains("dock-item-on"))
                .map(one -> ((Button) one).getText()).toList();
    }

    private static void asASimpleAccount() throws Exception {
        waitFor("every screen has answered", () -> sights().size() == 11 && sights().values().stream().noneMatch(one -> one.state() == Sight.State.READING), 90_000);
        waitFor("the checks are over", () -> !health().checking(), 60_000);
        Thread.sleep(800);
        shot(main, "02-simple-account");
        note("home: " + told());
        for (Place place : Place.values()) {
            String its = fx(() -> HomeTiles.words(map(), place));
            if (!its.contains(called(place)) || its.contains("\u2026")) {
                check("its name is whole beside the sign of " + place.screen() + ": " + its, false);
            }
        }
        List<String> accounts = sudo("awk -F: '($3==0 || $3>=1000) && $3<60000 && $7 !~ /(nologin|false)$/ {print $1}' /etc/passwd").strip().lines().toList();
        check("the accounts are the ones of the server " + accounts, new TreeSet<>(named(Place.USERS)).equals(new TreeSet<>(accounts)));
        Sight wall = sight(Place.NETWORK);
        int ports = wall.items().size();
        if (sudo("for one in ufw nft iptables firewall-cmd; do command -v $one; done; true").isBlank()) {
            check("no firewall there, so what listens is open: " + wall.count(), Boolean.FALSE.equals(wall.holds()) && ports > 0
                    && wall.count().equals(String.valueOf(ports)));
        } else {
            check("this account cannot read the firewall, so no port is said to be open: " + wall.count(), wall.holds() == null && ports > 0
                    && wall.count().equals(String.valueOf(ports)) && wall.items().stream().noneMatch(one -> one.tone() == Tone.GOOD));
        }
        if (part == Part.WHOLE) {
            check("docker refuses this account, and it is said", sight(Place.DOCKER).trouble().words().equals(t("needs root")));
            check("the clone is there", named(Place.GITHUB).equals(List.of("shop")));
            check("the key everybody can read is told", sight(Place.KEYS).tone() == Tone.BAD && sight(Place.KEYS).items().get(0).name().endsWith("id_shop"));
        } else {
            check("docker is not installed, nor anything of it", sight(Place.DOCKER).state() == Sight.State.ABSENT
                    && sight(Place.DOCKER).count().equals(t("not installed")));
            check("no clone, no app", sight(Place.GITHUB).state() == Sight.State.ABSENT && sight(Place.APPS).state() == Sight.State.ABSENT);
        }
        check("no link to another server", sight(Place.SERVERS).state() == Sight.State.ABSENT);
        check("the hour is the one of the server", Math.abs(sight(Place.TASKS).hour() - hour()) < 0.2);
        check("the disks are its own", sight(Place.FILES).items().stream().map(Item::name).toList().contains("/")
                && Math.abs(sight(Place.FILES).items().stream().filter(one -> one.name().equals("/")).findFirst().orElseThrow().share() - full("/")) < 0.03);
        Machine its = machine();
        check("the machine goes by its name, with its processor, its memory and its disk: " + its.gauges(), its.name().equals("shop-1") && its.gauges().size() == 3);
        long whole = Long.parseLong(sudo("awk '/^MemTotal/ { print $2 }' /proc/meminfo").strip()) * 1024;
        check("the memory is the one of the machine", its.gauges().get(1).said().endsWith(Sights.held(0, whole).replaceFirst("^.* / ", "")));
        waitFor("what takes the most of it is told", () -> !machine().takers().isEmpty() && !machine().takers().get(0).cpu().isEmpty(), 30_000);
        check("what only root sees is told so in its health", health().lines().stream().anyMatch(one -> one.finding() == null && one.words().startsWith(t("needs root"))));
        check("so it is not said to be fine", !health().fine());
    }

    /** Nothing opens by itself: what a screen has to tell comes on a note beside it once it is pointed at, and goes with the pointer. */
    private static void whatIsPointedAtTellsMore() throws Exception {
        act(main::requestFocus);
        away();
        boolean still = true;
        for (int i = 0; i < 25; i++) {
            still &= fx(() -> HomeTiles.note(map()) == null);
            Thread.sleep(160);
        }
        check("nothing opens by itself", still);
        double height = fx(() -> HomeTiles.canvas(map()).getHeight());
        HomePlan plan = fx(() -> HomeTiles.plan(map()));
        for (Place place : HomePlan.ICONS) {
            hover(place);
            waitFor(place + " tells more beside it", () -> noted() == place && HomeTiles.note(map()) != null, 2_000);
            Thread.sleep(450);
            HomePlan.Area at = fx(() -> HomeTiles.note(map()));
            check("which holds beside the signs, over the dock: " + at, at.right() <= plan.accounts().x() && at.y() >= 8 && at.bottom() <= height - com.kubo.ui.Dock.TALL
                    && plan.boxes().get(place).middle() >= at.y() && plan.boxes().get(place).middle() <= at.bottom());
            Sight sight = sight(place);
            // Both in one go: what goes through the network is another figure a moment later.
            List<List<String>> both = fx(() -> List.of(HomeTiles.noted(map()), Infos.of(place, sight, machine()).stream().map(one -> (one.figure() + " " + one.words()).strip()).toList()));
            String told = String.join(" ", both.get(0));
            List<String> all = both.get(1);
            check("with its name, and all there is to say of it: " + told, told.startsWith(called(place))
                    && (sight.known() ? all.stream().allMatch(told::contains) : told.contains(sight.count())) && !told.contains("\u2026"));
        }
        shot(main, "02b-a-note");
        act(() -> point(map(), 6, 6));
        waitFor("away from it there is none any more", () -> HomeTiles.note(map()) == null, 2_000);
        away();
    }

    /** Each one in its own window, marked under its sign while it is open. */
    private static void everySignOpensItsScreen() throws Exception {
        Map<String, java.lang.ref.WeakReference<javafx.scene.Scene>> shown = new java.util.LinkedHashMap<>();
        for (Place place : Place.values()) {
            String screen = place == Place.DOCKER ? "containers" : place.screen();
            tile(place);
            waitFor(place.screen() + " opens in its window", () -> Servers.window(server, screen) != null && Servers.window(server, screen).isShowing(), 15_000);
            waitFor("and is marked open", () -> opened().equals(java.util.Set.of(place)), 5_000);
            check("the desktop stays where it was", fx(() -> there("HomeMap")));
            shown.put(screen, new java.lang.ref.WeakReference<>(fx(() -> Servers.window(server, screen).getScene())));
            act(() -> Servers.window(server, screen).close());
            waitFor("no longer once it is closed", () -> opened().isEmpty(), 5_000);
        }
        // A window that something still holds keeps its share of the graphics memory: enough of them, and the next one is black.
        // Closed while the server is still being asked, none makes its screen after all.
        for (String screen : List.of("network", "apps", "tasks", "users")) {
            fx(() -> {
                server.openScreen(screen);
                Stage its = Servers.window(server, screen);
                shown.put(screen + " closed at once", new java.lang.ref.WeakReference<>(its.getScene()));
                its.close();
                return null;
            });
        }
        act(() -> server.openScreen("logs"));
        waitFor("the logs open in theirs", () -> Servers.window(server, "logs") != null && Servers.window(server, "logs").isShowing(), 15_000);
        Thread.sleep(500);
        shown.put("logs", new java.lang.ref.WeakReference<>(fx(() -> Servers.window(server, "logs").getScene())));
        act(() -> Servers.window(server, "logs").close());
        List<String> held = List.of();
        for (int i = 0; i < 20; i++) {
            System.gc();
            Thread.sleep(300);
            held = shown.entrySet().stream().filter(one -> one.getValue().get() != null).map(java.util.Map.Entry::getKey).toList();
            if (held.isEmpty()) {
                break;
            }
        }
        check("nothing holds them once they are closed" + (held.isEmpty() ? "" : ": " + held), held.isEmpty());
    }

    private static void asRoot() throws Exception {
        press(root(main), t("become root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(main)) != null, 5_000);
        check("over the desktop", fx(() -> there("HomeMap")));
        act(() -> ScreenDriver.password(root(main)).setText(DataLab.PASSWORD));
        press(root(main), t("go ahead as root"));
        waitFor("root is on", () -> server.root().isElevated(), 15_000);
        if (part != Part.PLAIN) {
            List<String> running = sudo("docker ps --format '{{.Names}}'").strip().lines().toList();
            waitFor("docker answers now, with the " + running.size() + " that run", () -> new TreeSet<>(sight(Place.DOCKER).items().stream()
                    .map(one -> one.opens().substring("docker:".length())).toList()).equals(new TreeSet<>(running)), 60_000);
            waitFor("its databases are among them", () -> sight(Place.DATABASES).items().size() >= 2, 30_000);
            check("and those of a project stand under it", sight(Place.DOCKER).items().stream().filter(one -> one.of().equals("shop")).count() >= 4);
        }
        waitFor("the firewall was read", () -> sight(Place.NETWORK).holds() != null, 60_000);
        boolean holds = sudo("ufw status 2>/dev/null").contains("Status: active");
        check("the wall is as ufw says: " + holds, fx(() -> sight(Place.NETWORK).holds()) == holds);
        waitFor("nothing is left that needs root", () -> !health().checking()
                && health().lines().stream().noneMatch(one -> one.words().startsWith(t("needs root"))), 60_000);
        Thread.sleep(1_200);
        shot(main, "03-as-root");
        note("home: " + told());
        act(() -> {
            main.setWidth(1100);
            main.setHeight(680);
        });
        Thread.sleep(700);
        shot(main, "04-smallest-window");
        dockIsSeen("in the smallest window");
        List<String> cut = fx(() -> drawn(root(main), "HomeMap").stream().filter(one -> one.endsWith("\u2026") && !one.equals(t("reading\u2026"))
                && !one.equals(t("checking\u2026"))).distinct().toList());
        check("nothing is cut in the smallest window" + (cut.isEmpty() ? "" : ", but " + cut), cut.isEmpty());
        for (Place place : Place.values()) {
            String its = fx(() -> HomeTiles.words(map(), place));
            if (!its.contains(called(place))) {
                check("the name of " + place.screen() + " is there: " + its, false);
            }
        }
        check("the dock too, with every name", fx(() -> DOCK.stream()
                .allMatch(one -> button(dock(), one).getWidth() >= Math.floor(button(dock(), one).prefWidth(-1)))));
        act(() -> {
            main.setWidth(1365);
            main.setHeight(767);
        });
        Thread.sleep(400);
        dockIsSeen("as large as before again");
    }

    /** Every name of the dock is seen, not only there: nothing stands before it, and its glass is where it is. */
    private static void dockIsSeen(String when) throws Exception {
        List<String> hidden = fx(() -> {
            javafx.scene.image.PixelReader dots = main.getScene().snapshot(null).getPixelReader();
            return DOCK.stream().filter(one -> {
                Button way = button(dock(), one);
                Bounds its = way.localToScene(way.getLayoutBounds());
                double most = 0;
                for (int y = (int) its.getMinY() + 1; y < its.getMaxY() - 1; y++) {
                    for (int x = (int) its.getMinX() + 1; x < its.getMaxX() - 1; x++) {
                        most = Math.max(most, dots.getColor(x, y).getBrightness());
                    }
                }
                return most < 0.6;
            }).toList();
        });
        check("the dock is seen " + when + ", all of it" + (hidden.isEmpty() ? "" : " but " + hidden), hidden.isEmpty());
        check("on its glass", fx(() -> {
            Node bar = button(dock(), LOOK).getParent();
            Bounds its = find(root(main), "Wallpaper").sceneToLocal(bar.localToScene(bar.getLayoutBounds()));
            return ((List<?>) of("Wallpaper", "glazed")).stream().map(com.kubo.ui.look.Wallpaper.Pane.class::cast)
                    .anyMatch(one -> Math.abs(one.x() - its.getMinX()) < 1 && Math.abs(one.wide() - its.getWidth()) < 1 && Math.abs(one.y() - its.getMinY()) < 1);
        }));
    }

    private static Parent dock() {
        return (Parent) find(root(main), "Dock");
    }

    private static void whatTimeItIs() throws Exception {
        java.time.format.DateTimeFormatter clock = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
        waitFor("the clock is on time", () -> HomeTiles.words(map(), HomeTiles.plan(map()).clock()).contains(java.time.LocalTime.now().format(clock)), 5_000);
        List<String> said = fx(() -> HomeTiles.words(map(), HomeTiles.plan(map()).clock()));
        check("with the day: " + said, said.stream().anyMatch(one -> one.contains(" " + java.time.LocalDate.now().getDayOfMonth())));
        int later = HomeMap.apart(hour(), java.time.LocalDateTime.now());
        String there = t("{0} on the server", "");
        note("it is " + later + " minutes later on the server");
        waitFor("and the time of the server, only when it is another one", () -> {
            List<String> now = HomeTiles.words(map(), HomeTiles.plan(map()).clock());
            return later == 0 ? now.stream().noneMatch(one -> one.endsWith(there))
                    : now.contains(t("{0} on the server", java.time.LocalTime.now().plusMinutes(later).format(clock)));
        }, 5_000);
    }

    /** The processor, the memory and the disk are always seen; who takes them comes beside, and each opens its own. */
    private static void howItIsLoaded() throws Exception {
        List<String> seen = fx(() -> HomeTiles.words(map(), HomeTiles.plan(map()).machine()));
        check("the machine by its name, with its processor, its memory and its disk: " + seen, seen.contains("shop-1") && machine().gauges().stream()
                .allMatch(one -> seen.contains(one.name()) && seen.contains(String.valueOf(Math.round(one.share() * 100)))));
        hover("machine");
        waitFor("who takes the most comes beside it", () -> noted() == HomeMap.Pane.MACHINE && HomeTiles.noted(map()).contains(machine().takers().get(0).name()), 3_000);
        Thread.sleep(450);
        shot(main, "05-the-load");
        HomePlan.Area at = fx(() -> HomeTiles.note(map()));
        check("at its right, without covering anything: " + at, at.x() >= fx(() -> HomeTiles.plan(map()).machine().right()));
        List<String> told = fx(() -> HomeTiles.noted(map()));
        check("with how much of each there is: " + told, machine().gauges().stream().allMatch(one -> told.contains(one.said())));
        act(() -> point(map(), HomeTiles.plan(map()).machine().right() + 5, at.middle()));
        Thread.sleep(200);
        act(() -> point(map(), at.centre(), at.middle()));
        Thread.sleep(700);
        check("the pointer may go over to it", fx(() -> HomeTiles.note(map()) != null && noted() == HomeMap.Pane.MACHINE));
        Machine.Taker first = fx(() -> machine().takers().stream().filter(one -> !one.opens().isEmpty()).findFirst().orElse(null));
        if (first != null) {
            String screen = first.opens().startsWith("docker:") ? "containers" : first.opens().replaceFirst(":.*$", "");
            act(() -> {
                com.kubo.demo.Drawn.Word its = HomeTiles.within(map(), HomeTiles.note(map())).stream().filter(one -> one.text().equals(first.name())).findFirst().orElseThrow();
                javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), its.x() + 4, its.y()));
            });
            waitFor("a click on " + first.name() + " opens " + screen, () -> Servers.window(server, screen) != null, 15_000);
            shut(screen);
        }
        away();
        waitFor("it is gone with the pointer", () -> HomeTiles.note(map()) == null, 3_000);
    }

    /** What is wrong is always seen, the worst first; the rest comes beside, and it can be looked at again. */
    private static void whatThereIsToDo() throws Exception {
        // What was opened just before may still be read again.
        waitFor("nothing is being checked any more", () -> !health().checking(), 60_000);
        Health its = health();
        HomePlan.Area pane = fx(() -> HomeTiles.plan(map()).todo());
        int held = fx(() -> Cards.held(pane, its, (Style) of("HomeMap", "style")));
        String seen = String.join(" ", fx(() -> HomeTiles.within(map(), pane).stream().map(com.kubo.demo.Drawn.Word::text).toList()));
        check("its " + held + " worst things are there, whole: " + seen, held >= Math.min(2, its.lines().size())
                && its.lines().stream().limit(held).allMatch(one -> seen.contains(one.words())));
        int many = its.fix() + its.look();
        check("with how many there are to do", many == 0 || seen.contains(t("to do")) && seen.contains(" " + many + " "));
        int more = its.lines().size() - held;
        check("and how many more there are to read: " + more, more <= 0 || seen.contains(t("and {0} more", more)));
        hover("health");
        if (more > 0) {
            waitFor("they come beside it", () -> {
                String words = String.join(" ", HomeTiles.within(map(), java.util.Objects.requireNonNullElse(HomeTiles.note(map()), new HomePlan.Area(0, 0, 0, 0)))
                        .stream().map(com.kubo.demo.Drawn.Word::text).toList());
                return noted() == HomeMap.Pane.TODO && its.lines().stream().skip(held).limit(8).allMatch(one -> words.contains(one.words()));
            }, 3_000);
        }
        Thread.sleep(450);
        shot(main, "05b-what-there-is-to-do");
        act(() -> point(map(), pane.right() - 30, pane.bottom() - 15));
        waitFor("it can be checked again", () -> HomeTiles.words(map(), pane).contains(t("check again")), 2_000);
        act(() -> javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), pane.right() - 30, pane.bottom() - 15)));
        waitFor("and is", () -> health().checking() || !health().when().equals(its.when()), 5_000);
        waitFor("to its end", () -> !health().checking(), 60_000);
        check("without leaving the desktop", fx(() -> there("HomeMap")));
        away();
    }

    /** The accounts of the server and the clones on one pane: each opens its screen, and a face its account. */
    private static void theAccounts() throws Exception {
        List<String> all = named(Place.USERS);
        HomePlan.Box users = fx(() -> HomeTiles.plan(map()).boxes().get(Place.USERS));
        String said = fx(() -> HomeTiles.words(map(), Place.USERS));
        check("how many accounts there are, or what is wrong with them: " + said, said.contains(sight(Place.USERS).trouble() != null
                ? sight(Place.USERS).trouble().words() : String.valueOf(all.size())));
        hover(Place.USERS);
        waitFor("their names come beside", () -> noted() == Place.USERS && HomeTiles.noted(map()).containsAll(all.subList(0, Math.min(7, all.size()))), 3_000);
        Thread.sleep(450);
        shot(main, "05c-the-accounts");
        String last = all.get(Math.min(7, all.size()) - 1);
        com.kubo.demo.Drawn.Word its = fx(() -> HomeTiles.within(map(), HomeTiles.note(map())).stream().filter(one -> one.text().equals(last)).findFirst().orElseThrow());
        act(() -> point(map(), users.x() - 5, users.middle()));
        Thread.sleep(150);
        act(() -> point(map(), its.x(), its.y()));
        Thread.sleep(500);
        act(() -> javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), its.x(), its.y())));
        waitFor("a click on " + last + " opens that account", () -> String.valueOf(inWindow("users", "PeopleMap", "chosen")).contains(last), 30_000);
        shut("users");
        away();
        // The last of the faces stands before how many more there are.
        double edge = fx(() -> HomeTiles.within(map(), new HomePlan.Area(users.x(), users.y(), users.wide(), users.tall())).stream()
                .filter(one -> one.text().startsWith("+")).mapToDouble(one -> one.x() - one.width() / 2 - 6).findFirst().orElse(users.right() - 14));
        String third = all.get(Math.min(3, all.size()) - 1);
        // They stand in the middle, or a little higher when what is said under them needs two lines.
        act(() -> javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), edge - 8, users.middle() - 6)));
        waitFor("a click on the face of " + third + " as well", () -> String.valueOf(inWindow("users", "PeopleMap", "chosen")).contains(third), 30_000);
        shut("users");
        if (part == Part.WHOLE) {
            hover(Place.GITHUB);
            waitFor("the clones come beside too", () -> noted() == Place.GITHUB && HomeTiles.noted(map()).contains("shop"), 3_000);
            Thread.sleep(300);
        }
        away();
    }

    /** The dock and what stands at the left open the page of the server in the same place, with the way back. */
    private static void thePageBehind() throws Exception {
        click("machine");
        waitFor("the page of the server comes in the place of the desktop", () -> there("ServerPage") && !there("HomeMap"), 5_000);
        check("and is lit in the dock", fx(() -> lit().contains(t("server")) && !lit().contains(t("desktop"))));
        Thread.sleep(500);
        shot(main, "06-the-page");
        check("it ends over the dock", fx(() -> {
            Node page = find(root(main), "ServerPage");
            return page.localToScene(page.getLayoutBounds()).getMaxY() <= button(root(main), t("server")).localToScene(0, 0).getY();
        }));
        press(root(main), "‹ " + t("back"));
        waitFor("back on the desktop", () -> there("HomeMap") && !there("ServerPage"), 5_000);
        press(root(main), t("server"));
        waitFor("the dock opens it too", () -> there("ServerPage") && !there("HomeMap"), 5_000);
        press(root(main), t("desktop"));
        waitFor("and brings the desktop back", () -> there("HomeMap") && !there("ServerPage") && lit().equals(List.of(t("desktop"))), 5_000);

        Health.Line worst = health().lines().stream().filter(one -> one.finding() != null).findFirst().orElseThrow();
        act(() -> {
            String first = worst.words().split(" ")[0];
            com.kubo.demo.Drawn.Word at = HomeTiles.within(map(), HomeTiles.plan(map()).todo()).stream().filter(one -> one.text().startsWith(first)).findFirst().orElseThrow();
            javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), at.x() + 4, at.y()));
        });
        waitFor("a click on what is wrong first shows what repairs it", () -> there("FindingPicture") && worst.finding().equals(of("ServerPage", "picked")), 5_000);
        shot(main, "07-what-repairs-it");
        press(root(main), t("desktop"));
        waitFor("back on the desktop again", () -> there("HomeMap") && !there("ServerPage"), 5_000);

        double[] before = places(DOCK);
        press(root(main), "shell");
        waitFor("a shell opens beside the picture of the server", () -> there("ServerPage") && button(root(main), t("close shell")) != null, 15_000);
        Thread.sleep(1_200);
        check("its way out is on it, and nothing moved in the dock", Arrays.equals(before, places(DOCK)) && fx(() -> lit().contains("shell")));
        shot(main, "08-shell");
        press(root(main), "‹ " + t("back"));
        waitFor("it waits behind the desktop", () -> there("HomeMap") && button(root(main), "shell") != null, 5_000);
        press(root(main), "shell");
        waitFor("and comes back as it was left", () -> there("ServerPage") && button(root(main), t("close shell")) != null, 5_000);
        press(root(main), t("close shell"));
        waitFor("closed, the desktop is there again", () -> there("HomeMap") && button(root(main), "shell") != null, 5_000);
    }

    /** Something breaks while its screen is open: back in front, its sign says it. */
    private static void whatIsDoneElsewhere() throws Exception {
        tile(Place.SERVICES);
        waitFor("the services are open", () -> Servers.window(server, "services") != null && Servers.window(server, "services").isFocused(), 15_000);
        sudo("printf '[Service]\\nType=oneshot\\nExecStart=/bin/false\\n' > /etc/systemd/system/shop-broken.service; systemctl daemon-reload;"
                + " systemctl start shop-broken || true");
        check("nothing knows it yet here", fx(() -> !named(Place.SERVICES).contains("shop-broken")));
        Stage its = fx(() -> Servers.window(server, "services"));
        // A screen is not read again when it was a moment ago.
        Thread.sleep(21_000);
        act(its::close);
        act(main::requestFocus);
        waitFor("it says what broke once it is in front again, first of all", () -> sight(Place.SERVICES).items().get(0).name().equals("shop-broken")
                && sight(Place.SERVICES).tone() == Tone.BAD, 30_000);
        long failed = sudo("systemctl list-units --type=service --state=failed --plain --no-legend").strip().lines().count();
        String told = failed == 1 ? t("1 service failed") : t("{0} services failed", failed);
        waitFor("and so does the health: " + told, () -> health().fix() > 0 && health().lines().stream().anyMatch(one -> one.words().equals(told)), 10_000);
        hover(Place.SERVICES);
        waitFor("its note tells it first", () -> {
            Info first = Infos.of(Place.SERVICES, sight(Place.SERVICES), machine()).get(0);
            return noted() == Place.SERVICES && first.tone() == Tone.BAD && String.join(" ", HomeTiles.noted(map()))
                    .startsWith(called(Place.SERVICES) + " " + (first.figure() + " " + first.words()).strip());
        }, 8_000);
        Thread.sleep(400);
        shot(main, "09-something-broke");
        tile(Place.SERVICES);
        String focus = fx(() -> sight(Place.SERVICES).trouble().opens()).replaceFirst("^services:?", "");
        waitFor("a click then opens it on what is wrong: " + focus, () -> focus.isEmpty() ? Servers.window(server, "services") != null
                : String.valueOf(inWindow("services", "ServicesScope", "chosen")).startsWith(focus), 30_000);
        shut("services");
        away();
    }

    /** What happens to the server is said on the picture itself, once, and a click there goes to it. Hidden, nothing is asked for it any more. */
    private static void whatThePictureSays() throws Exception {
        act(main::requestFocus);
        waitFor("the picture has something to say", () -> !said().isBlank(), 40_000);
        waitFor("what may change was read", () -> of("HomePage", "pulse") != null, 30_000);
        Pulse read = soon();
        check("the services that failed are those of the server: " + read.failed(), new TreeSet<>(read.failed()).equals(new TreeSet<>(sudo(
                "systemctl list-units --failed --plain --no-legend | cut -d' ' -f1").strip().lines().filter(one -> !one.isBlank()).toList())));
        check("this session is known among those who are in: " + read.in(), read.in().stream().filter(Pulse.Entry::mine).map(Pulse.Entry::user).toList().equals(List.of("deploy")));
        check("with where it comes from: " + read.here(), read.here().matches("[0-9.]+") && read.lines().stream().anyMatch(one -> one.startsWith(read.here() + ":")));
        if (part == Part.WHOLE) {
            check("and every container, stopped or not", read.boxes().keySet().equals(new TreeSet<>(sudo("docker ps -a --format '{{.Names}}'").strip().lines().toList())));
        }

        // A service fails while the home is looked at.
        sudo("printf '[Service]\\nExecStart=/bin/false\\n' > /etc/systemd/system/shop-gone.service; systemctl daemon-reload; systemctl start shop-gone; sleep 0.5");
        soon();
        says(t("{0} failed", "shop-gone"), "09b-it-says-what-failed");
        waitFor("its sign knows it as well, without anybody asking", () -> named(Place.SERVICES).contains("shop-gone"), 30_000);
        clickOnWhatIsSaid();
        waitFor("a click on the words opens it", () -> "shop-gone.service".equals(String.valueOf(inWindow("services", "ServicesScope", "chosen")))
                || String.valueOf(inWindow("services", "ServicesScope", "chosen")).startsWith("shop-gone"), 30_000);
        shut("services");
        sudo("systemctl reset-failed shop-gone; rm -f /etc/systemd/system/shop-gone.service; systemctl daemon-reload");
        soon();
        says(t("{0} is no longer failed", "shop-gone"), null);

        if (part == Part.WHOLE) {
            // A container stopped by somebody else, then one stopped from here. One that ends as it was asked to is news once it had settled.
            waitFor("portainer has been running for a while", () -> ((Pulse) of("HomePage", "pulse")).boxes().get("portainer").settled(), 150_000);
            sudo("docker stop -t 1 portainer >/dev/null");
            soon();
            says(t("{0} stopped", "portainer"), "09c-it-says-what-stopped");
            clickOnWhatIsSaid();
            waitFor("a click opens the containers", () -> Servers.window(server, "containers") != null, 15_000);
            shut("containers");

            act(() -> ((HomePage) find(root(main), "HomePage")).did(new CommandService.Logged(new CommandEntry(java.time.Instant.now(), "docker stop shop-web-1", true, 0, "",
                    "", Duration.ofSeconds(1)), CommandService.Origin.DOCKER, false)));
            sudo("docker stop -t 1 shop-web-1 >/dev/null");
            Pulse after = soon();
            check("one stopped from here is seen, and is no news: " + after.boxes().get("shop-web-1"), !after.boxes().get("shop-web-1").up()
                    && waiting().stream().noneMatch(one -> one.contains("shop-web-1")) && !said().contains("shop-web-1"));
            sudo("docker start shop-web-1 portainer >/dev/null");
            List<String> wrong = fx(HomeOnServer::wrong);
            check("the container that falls each time and the one that does not answer are among what is wrong: " + wrong, wrong.stream().anyMatch(one ->
                    one.contains("worker")) && wrong.stream().anyMatch(one -> one.contains("ghost") || one.contains("blog")));
        } else {
            ServerConnection other = SshConnection.open(new SshTarget("nell", "127.0.0.1", port), new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
            other.keepOpen();
            other.exec("true");
            Pulse now = soon();
            check("somebody else is in: " + now.in(), now.in().stream().anyMatch(one -> one.user().equals("nell") && !one.mine()));
            says(t("{0} signed in", "nell"), "09c-it-says-who-came");
            check("with where from", fx(() -> now().more()).contains(read.here()));
            other.close();
        }

        // Where there is nothing, a click goes on to the next thing.
        act(() -> ((com.kubo.ui.look.Wallpaper) find(root(main), "Wallpaper")).next());
        String before = fx(HomeOnServer::said);
        act(() -> {
            Bounds free = HomeTiles.canvas(map()).getLayoutBounds();
            javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), free.getWidth() / 2, free.getHeight() * 0.36));
        });
        waitFor("a click on the picture goes on to the next thing", () -> !said().isEmpty() && !said().equals(before), 8_000);

        press(root(main), LOOK);
        waitFor("the messages can be hidden", () -> there("LookTray"), 5_000);
        press(tray(), Words.context("messages", "hidden"));
        waitFor("nothing is said any more", () -> ((com.kubo.ui.look.Wallpaper) find(root(main), "Wallpaper")).spoken() == null, 3_000);
        waitFor("which is kept", () -> Looks.shared().now().quiet(), 3_000);
        shot(main, "09d-the-messages-are-hidden");
        Object last = of("HomePage", "pulse");
        hurry();
        Thread.sleep(8_000);
        check("and nothing is asked of the server for it", of("HomePage", "pulse") == last);
        press(tray(), Words.context("messages", "shown"));
        waitFor("they come back", () -> of("HomePage", "pulse") != last, 20_000);
        press(tray(), t("close"));
        waitFor("closed", () -> !there("LookTray"), 3_000);
        Files.deleteIfExists(Path.of(System.getProperty("user.home"), ".kubo", "look.json"));
    }

    /** What the picture says now, or said last. */
    private static Saying now() {
        try {
            return (Saying) fieldOf(of("Wallpaper", "speech"), "now");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String said() {
        Saying its = now();
        return its == null ? "" : its.words() + "  /  " + its.more();
    }

    /** What it has to tell next, and what is wrong for as long as it is. */
    private static List<String> waiting() throws Exception {
        return fx(() -> ((java.util.Collection<?>) fieldOf(of("Wallpaper", "speech"), "news")).stream().map(one -> ((Saying) one).words()).toList());
    }

    private static List<String> wrong() throws ReflectiveOperationException {
        return ((List<?>) fieldOf(of("Wallpaper", "speech"), "wrong")).stream().map(one -> ((Saying) one).words()).toList();
    }

    private static void says(String words, String picture) throws Exception {
        waitFor("it is said: " + words, () -> now() != null && now().words().equals(words), 40_000);
        waitFor("to its last letter", () -> ((com.kubo.ui.look.Wallpaper) find(root(main), "Wallpaper")).spoken() != null, 3_000);
        if (picture != null) {
            Thread.sleep(1_600);
            shot(main, picture);
        }
    }

    private static void clickOnWhatIsSaid() throws Exception {
        act(() -> {
            javafx.geometry.Rectangle2D where = ((com.kubo.ui.look.Wallpaper) find(root(main), "Wallpaper")).spoken().where();
            javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), where.getMinX() + where.getWidth() / 2, where.getMinY() + where.getHeight() / 2));
        });
    }

    /** The next reading does not wait for its turn. */
    private static void hurry() throws Exception {
        act(() -> {
            try {
                java.lang.reflect.Field at = com.kubo.ui.server.ServerPage.class.getDeclaredField("pulseAt");
                at.setAccessible(true);
                at.setLong(fieldOf(find(root(main), "HomePage"), "page"), 0);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** What the server answers from now on, without waiting for its turn. */
    private static Pulse soon() throws Exception {
        Object last = fx(() -> of("HomePage", "pulse"));
        hurry();
        waitFor("it is read again", () -> of("HomePage", "pulse") != last, 25_000);
        return (Pulse) fx(() -> of("HomePage", "pulse"));
    }

    private static void theKeys() throws Exception {
        act(() -> map().requestFocus());
        key(KeyCode.DOWN);
        check("the keys begin on the first screen", pointed() == Place.FILES);
        key(KeyCode.DOWN);
        key(KeyCode.RIGHT);
        key(KeyCode.RIGHT);
        key(KeyCode.UP);
        waitFor("the arrows go from one to the next", () -> pointed() == Place.DOCKER, 3_000);
        waitFor("and what is reached tells more, as under the pointer", () -> noted() == Place.DOCKER && HomeTiles.note(map()) != null, 3_000);
        Thread.sleep(400);
        shot(main, "10-with-the-keys");
        key(KeyCode.ENTER);
        waitFor("enter opens it", () -> Servers.window(server, "containers") != null, 15_000);
        shut("containers");
        key(KeyCode.ESCAPE);
        // The mouse of this computer may lie on the window: it points then, and the keys no longer do.
        waitFor("escape lets go of it", () -> of("HomeMap", "keyed") == null && pointed() != Place.DOCKER, 3_000);
        act(() -> server.openScreen("health"));
        waitFor("any window leads to the health", () -> there("ServerPage"), 5_000);
        press(root(main), t("packages"));
        waitFor("the packages replace it", () -> !there("ServerPage") && !there("HomeMap"), 15_000);
        shot(main, "11-packages");
        press(root(main), t("desktop"));
        waitFor("and the desktop is there again", () -> there("HomeMap"), 5_000);
        Thread.sleep(300);
        dockIsSeen("back from the packages");
    }

    /** The picture behind it all, the colour and the signs are chosen in place, seen there at once, and kept on this computer. */
    private static void theLook() throws Exception {
        Path folder = Path.of(System.getProperty("user.home"), ".kubo");
        Path kept = folder.resolve("look.json");
        check("nothing is kept before something is chosen", !Files.exists(kept));
        press(root(main), LOOK);
        waitFor("where the look is chosen opens over the desktop", () -> there("LookTray") && there("HomeMap") && lit().contains(LOOK), 5_000);
        Thread.sleep(500);
        check("it holds at the left, over the dock, and leaves the signs and the accounts seen", fx(HomeOnServer::trayHolds));
        check("in the place of what stood there", fx(() -> HomeTiles.words(map(), HomeTiles.plan(map()).machine()).isEmpty()
                && HomeTiles.words(map(), HomeTiles.plan(map()).todo()).isEmpty()));
        check("on its glass", fx(() -> {
            Bounds its = find(root(main), "Wallpaper").sceneToLocal(tray().localToScene(tray().getLayoutBounds()));
            List<com.kubo.ui.look.Wallpaper.Pane> glazed = ((List<?>) of("Wallpaper", "glazed")).stream().map(com.kubo.ui.look.Wallpaper.Pane.class::cast).toList();
            return glazed.size() == 3 && glazed.stream().anyMatch(one -> Math.abs(one.x() - its.getMinX()) < 1 && Math.abs(one.y() - its.getMinY()) < 1
                    && Math.abs(one.wide() - its.getWidth()) < 1 && Math.abs(one.tall() - its.getHeight()) < 1);
        }));
        shot(main, "12-the-look");
        check("the first one is the one of all windows, each sign in its colour", fx(() -> chosen(Words.context("backdrop", "kubo")) && ((Style) of("HomeMap", "style")).coloured()));
        for (String one : List.of("cat", "night", "penguin", "ascii", "Fuji", "planet", "city", "macOS", "Gemmie", "creepy", "plain", "shell")) {
            Color before = Looks.shared().ink();
            press(tray(), Words.context("backdrop", one));
            waitFor(one + " is chosen, and kept", () -> chosen(Words.context("backdrop", one)) && read(kept).contains(Looks.shared().now().backdrop()), 3_000);
            check("its colour comes with it", fx(() -> ((Style) of("HomeMap", "style")).ink().equals(Looks.shared().ink())) && !before.equals(Looks.shared().ink()));
            // The one before it goes softly.
            Thread.sleep(700);
            shot(main, "12-the-look-" + one.toLowerCase(java.util.Locale.ROOT));
        }
        List<String> typed = fx(() -> {
            com.kubo.ui.look.Wallpaper wall = (com.kubo.ui.look.Wallpaper) find(root(main), "Wallpaper");
            // Once everything was typed.
            wall.drawnAt(21);
            return ScreenDriver.all(wall).stream().filter(Canvas.class::isInstance).map(Canvas.class::cast)
                    .flatMap(canvas -> com.kubo.demo.Drawn.words(canvas).stream()).map(com.kubo.demo.Drawn.Word::text).toList();
        });
        check("the shell tells what was read of this server: " + typed, typed.contains("shop-1") && typed.contains(machine().takers().get(0).name()));
        dockIsSeen("while the look is chosen");

        act(() -> ScreenDriver.all(tray()).stream().filter(node -> node instanceof Button way && "#46d08c".equals(way.getAccessibleText()))
                .forEach(way -> ((Button) way).fire()));
        waitFor("a colour is picked for all of it", () -> Looks.shared().ink().equals(Color.web("#46d08c")), 3_000);
        Object drop = of("Wallpaper", "drop");
        press(tray(), Words.context("signs", "coloured"));
        waitFor("each sign has its own colour", () -> ((Style) of("HomeMap", "style")).coloured(), 3_000);
        check("and the picture went on as it was", of("Wallpaper", "drop") == drop);
        press(tray(), Words.context("backdrop", "still"));
        double stood = moment();
        Thread.sleep(700);
        check("nothing moves in it any more", moment() == stood);
        press(tray(), Words.context("backdrop", "moving"));
        waitFor("it moves again", () -> (double) of("Wallpaper", "time") != stood, 3_000);

        Path away = Files.createTempDirectory("kubo-look");
        Path photo = away.resolve("Holidays 2026.PNG");
        picture(photo);
        act(() -> tray().take(photo));
        waitFor("a file of the user is behind it all", () -> Looks.shared().now().backdrop().equals("image") && chosen(Words.context("backdrop", "my image")), 10_000);
        Files.delete(photo);
        check("a copy of it is kept", Files.exists(folder.resolve("wallpaper.png")) && read(kept).contains("wallpaper.png"));
        Thread.sleep(700);
        shot(main, "13-my-image");
        List<Slider> slides = fx(() -> ScreenDriver.all(tray()).stream().filter(Slider.class::isInstance).map(Slider.class::cast).filter(ScreenDriver::shown).toList());
        check("it can be blurred and made darker", slides.size() == 2);
        act(() -> {
            slides.get(0).setValue(0.4);
            slides.get(1).setValue(0.55);
        });
        check("which is kept", Looks.shared().now().toString().contains("blur=0.4, dark=0.55") && read(kept).contains("0.55"));
        Thread.sleep(500);
        shot(main, "13-my-image-blurred");
        Path words = Files.writeString(away.resolve("notes.png"), "only words");
        act(() -> tray().take(words));
        waitFor("a file that is none is told by its name", () -> ScreenDriver.texts(tray()).contains(t("{0} is not an image that can be read", "notes.png")), 5_000);
        check("and changes nothing", Looks.shared().now().backdrop().equals("image") && Files.exists(folder.resolve("wallpaper.png")));
        act(() -> {
            main.setWidth(1100);
            main.setHeight(680);
        });
        Thread.sleep(600);
        check("all of it holds in the smallest window", fx(() -> {
            Bounds its = tray().localToScene(tray().getLayoutBounds());
            return trayHolds() && ScreenDriver.all(tray()).stream()
                    .filter(node -> node instanceof Button && ScreenDriver.shown(node)).allMatch(node -> node.localToScene(node.getLayoutBounds()).getMaxX() <= its.getMaxX()
                            && ((Button) node).getWidth() >= Math.floor(node.prefWidth(-1)));
        }));
        shot(main, "13-the-look-in-the-smallest-window");
        act(() -> {
            main.setWidth(1365);
            main.setHeight(767);
        });
        act(() -> javafx.event.Event.fireEvent(main.getScene().getFocusOwner(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false)));
        waitFor("escape closes it, and only it", () -> !there("LookTray") && there("HomeMap") && !lit().contains(LOOK), 3_000);
        waitFor("what stood in its place is there again", () -> HomeTiles.words(map(), HomeTiles.plan(map()).machine()).contains("shop-1"), 3_000);
        Thread.sleep(400);
        dockIsSeen("on a picture of the user");
        shot(main, "14-chosen");
        press(root(main), LOOK);
        waitFor("it opens again", () -> there("LookTray"), 3_000);
        press(root(main), t("server"));
        waitFor("another page closes it", () -> there("ServerPage") && !lit().contains(LOOK), 5_000);
        press(root(main), LOOK);
        waitFor("from there it brings the desktop first", () -> there("LookTray") && there("HomeMap"), 5_000);
        press(tray(), Words.context("backdrop", "kubo"));
        press(tray(), Words.context("colour", "auto"));
        press(tray(), Words.context("signs", "white"));
        waitFor("its signs can be white too", () -> !((Style) of("HomeMap", "style")).coloured(), 3_000);
        press(tray(), Words.context("signs", "coloured"));
        press(tray(), t("close"));
        waitFor("its own way out closes it", () -> !there("LookTray"), 3_000);
        check("and it is as it was at first", Looks.shared().ink().equals(Color.web("#a736ff")) && fx(() -> ((Style) of("HomeMap", "style")).coloured()));
        Files.delete(words);
        Files.delete(away);
    }

    /** The window of the network wears what the user chose: the look it opens in, and at once each one that is chosen while it is open. */
    private static void whatTheNetworkWears() throws Exception {
        List<String> names = openTheNetwork();
        Stage its = fx(() -> Servers.window(server, "network"));
        check("the network is in the look of all windows first", fx(() -> Worn.in(its.getScene()).equals(Style.KUBO)
                && its.getScene().getStylesheets().contains(KuboApp.STYLESHEET)));
        shot(its, "15-network");
        WritableImage first = seen(its);
        press(root(main), LOOK);
        waitFor("the look is chosen while its window is open", () -> there("LookTray"), 5_000);
        for (String one : List.of("cat", "night", "penguin", "ascii", "Fuji", "macOS", "Gemmie", "creepy", "shell")) {
            press(tray(), Words.context("backdrop", one));
            waitFor("the network is in " + one + " at once", () -> Looks.shared().now().backdrop().equals(drop(one)) && Worn.in(its.getScene()).equals(Looks.shared().style())
                    && !its.getScene().getStylesheets().contains(KuboApp.STYLESHEET), 3_000);
            Thread.sleep(300);
            // The lines of one look are written with characters: there is more to read, never less.
            check("with every name still on its map", fx(() -> onTheMap(its)).containsAll(names));
            signsAreSeen(its, one);
            shot(its, "15-network-" + one.toLowerCase(java.util.Locale.ROOT));
        }
        WritableImage turned = seen(its);
        String port = names.stream().filter(one -> one.matches("\\d{2,5}")).findFirst().orElseThrow();
        ScreenDriver.pressDrawn(root(its), "NetworkTree", port);
        Thread.sleep(900);
        shot(its, "15-network-shell-port");
        press(root(its), t("firewall"));
        Thread.sleep(1_500);
        shot(its, "15-network-shell-firewall");
        signsAreSeen(its, "the firewall");
        act(its::close);
        waitFor("it is closed", () -> Servers.window(server, "network") == null, 5_000);

        openTheNetwork();
        Stage again = fx(() -> Servers.window(server, "network"));
        check("it opens in the look that is chosen", fx(() -> Worn.in(again.getScene()).equals(Looks.shared().style())));
        Thread.sleep(600);
        double other = apart(turned, seen(again));
        check("as the one that was open when it was chosen: " + other, other < 0.02);
        press(tray(), Words.context("backdrop", "kubo"));
        waitFor("and back in the first one", () -> Worn.in(again.getScene()).equals(Style.KUBO) && again.getScene().getStylesheets().contains(KuboApp.STYLESHEET), 3_000);
        Thread.sleep(600);
        double left = apart(first, seen(again));
        shot(again, "16-network-as-before");
        check("with nothing left of the others: " + left, left < 0.02);
        shut("network");
        press(tray(), t("close"));
        waitFor("the tray is closed", () -> !there("LookTray"), 3_000);
    }

    /** The same for a screen that has one map: every look keeps what is told on it. */
    private static void whatItWears(Place place, String key, String said, String map) throws Exception {
        whatItWears(place, key, said, map, "\\d{2,5}");
    }

    /** @param read what is on its map once the server was read */
    private static void whatItWears(Place place, String key, String said, String map, String read) throws Exception {
        tile(place);
        waitFor("the map of " + said + " is there", () -> Servers.window(server, key) != null
                && drawn(root(Servers.window(server, key)), map).stream().anyMatch(one -> one.matches(read)), 60_000);
        Stage its = fx(() -> Servers.window(server, key));
        waitFor("and nothing over it any more", () -> ScreenDriver.all(root(its)).stream().noneMatch(node -> node instanceof com.kubo.ui.Journal over && over.isVisible()), 20_000);
        Thread.sleep(500);
        List<String> names = fx(() -> drawn(root(its), map));
        check(said + " is in the look of all windows first", fx(() -> Worn.in(its.getScene()).equals(Style.KUBO)
                && its.getScene().getStylesheets().contains(KuboApp.STYLESHEET)));
        shot(its, "17-" + said);
        WritableImage first = seen(its);
        press(root(main), LOOK);
        waitFor("the look is chosen while its window is open", () -> there("LookTray"), 5_000);
        for (String one : List.of("cat", "night", "penguin", "ascii", "Fuji", "planet", "macOS", "Gemmie", "creepy", "shell")) {
            press(tray(), Words.context("backdrop", one));
            waitFor(said + " is in " + one + " at once", () -> Looks.shared().now().backdrop().equals(drop(one)) && Worn.in(its.getScene()).equals(Looks.shared().style())
                    && !its.getScene().getStylesheets().contains(KuboApp.STYLESHEET), 3_000);
            Thread.sleep(300);
            // What does not fit in the letters of a look is told on fewer lines, but it is told.
            List<String> now = fx(() -> drawn(root(its), map));
            List<String> gone = names.stream().filter(name -> name.matches("[a-z][a-z-]{2,}") && !String.join(" ", now).contains(name)).toList();
            check("with every name still on its map" + (gone.isEmpty() ? "" : ", but " + gone), gone.isEmpty());
            signsAreSeen(its, one);
            shot(its, "17-" + said + "-" + one.toLowerCase(java.util.Locale.ROOT));
        }
        press(tray(), Words.context("backdrop", "kubo"));
        waitFor("and back in the first one", () -> Worn.in(its.getScene()).equals(Style.KUBO) && its.getScene().getStylesheets().contains(KuboApp.STYLESHEET), 3_000);
        Thread.sleep(600);
        double left = apart(first, seen(its));
        shot(its, "18-" + said + "-as-before");
        // The server goes on living meanwhile: a container that starts over changes a line of the map on its own.
        check("with nothing left of the others: " + left, left < 0.035);
        shut(key);
        press(tray(), t("close"));
        waitFor("the tray is closed", () -> !there("LookTray"), 3_000);
    }

    /** The small sign beside the words of a button stands out from it, a dark one on a red button too. */
    private static void signsAreSeen(Stage its, String where) throws Exception {
        WritableImage picture = seen(its);
        PixelReader dots = picture.getPixelReader();
        List<Button> ways = fx(() -> ScreenDriver.all(root(its)).stream().filter(node -> node instanceof Button way && ScreenDriver.shown(way) && way.getGraphic() instanceof Canvas)
                .map(Button.class::cast).filter(way -> {
                    Bounds at = way.getGraphic().localToScene(way.getGraphic().getLayoutBounds());
                    return at.getMinX() >= 0 && at.getMinY() >= 0 && at.getMaxX() < picture.getWidth() && at.getMaxY() < picture.getHeight();
                }).toList());
        List<String> lost = fx(() -> ways.stream().filter(way -> {
            Bounds at = way.getGraphic().localToScene(way.getGraphic().getLayoutBounds());
            double least = 1;
            double most = 0;
            for (int y = (int) at.getMinY(); y < at.getMaxY(); y++) {
                for (int x = (int) at.getMinX(); x < at.getMaxX(); x++) {
                    double light = dots.getColor(x, y).grayscale().getRed();
                    least = Math.min(least, light);
                    most = Math.max(most, light);
                }
            }
            return most - least < 0.1;
        }).map(way -> way.getText().isEmpty() ? way.getStyleClass().toString() : way.getText()).toList());
        check("each sign on its " + ways.size() + " buttons is seen in " + where + (lost.isEmpty() ? "" : ", but " + lost), !ways.isEmpty() && lost.isEmpty());
    }

    /** @return what is written on its map once the server was read */
    private static List<String> openTheNetwork() throws Exception {
        tile(Place.NETWORK);
        waitFor("the map of the network is there", () -> Servers.window(server, "network") != null
                && onTheMap(Servers.window(server, "network")).stream().anyMatch(one -> one.matches("\\d{2,5}")), 60_000);
        Thread.sleep(1_500);
        return fx(() -> onTheMap(Servers.window(server, "network")));
    }

    private static List<String> onTheMap(Stage its) {
        return drawn(root(its), "NetworkTree");
    }

    private static String drop(String name) {
        return name.equals("penguin") ? "snow" : name.toLowerCase(java.util.Locale.ROOT);
    }

    private static WritableImage seen(Stage its) throws Exception {
        return fx(() -> {
            its.getScene().getRoot().applyCss();
            its.getScene().getRoot().layout();
            return its.getScene().snapshot(null);
        });
    }

    /** How much of a picture is not as in the other one, as a part of one. */
    private static double apart(WritableImage one, WritableImage other) {
        PixelReader its = one.getPixelReader();
        PixelReader others = other.getPixelReader();
        int w = (int) Math.min(one.getWidth(), other.getWidth());
        int h = (int) Math.min(one.getHeight(), other.getHeight());
        int count = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int a = its.getArgb(x, y);
                int b = others.getArgb(x, y);
                if (Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) > 40) {
                    count++;
                }
            }
        }
        return Math.round(count * 10_000.0 / (w * h)) / 10_000.0;
    }

    /** Where the look is chosen is between the bar and the dock, at the left of the signs. */
    private static boolean trayHolds() {
        Bounds its = tray().localToScene(tray().getLayoutBounds());
        double right = map().localToScene(HomeTiles.plan(map()).accounts().x(), 0).getX();
        return its.getMinX() >= 0 && its.getMaxX() < right && its.getMinY() >= map().localToScene(0, 0).getY() && its.getMaxY() <= button(root(main), LOOK).localToScene(0, 0).getY();
    }

    private static LookTray tray() {
        return (LookTray) find(root(main), "LookTray");
    }

    /** Whether this one is marked as the one that is used. */
    private static boolean chosen(String words) {
        return button(tray(), words) != null && button(tray(), words).getStyleClass().contains("look-on");
    }

    /** Where the picture that moves is. */
    private static double moment() throws Exception {
        return fx(() -> (double) of("Wallpaper", "time"));
    }

    private static String read(Path file) {
        try {
            return Files.exists(file) ? Files.readString(file) : "";
        } catch (java.io.IOException e) {
            return "";
        }
    }

    /** A photograph as large as those of a phone: a sky over the sea. */
    private static void picture(Path file) throws Exception {
        BufferedImage all = new BufferedImage(4000, 3000, BufferedImage.TYPE_INT_RGB);
        Graphics2D draw = all.createGraphics();
        draw.setPaint(new GradientPaint(0, 0, new java.awt.Color(0x1d3b6f), 0, 1900, new java.awt.Color(0xffb98a)));
        draw.fillRect(0, 0, 4000, 1900);
        draw.setPaint(new GradientPaint(0, 1900, new java.awt.Color(0x3f6c86), 0, 3000, new java.awt.Color(0x0d2233)));
        draw.fillRect(0, 1900, 4000, 1100);
        draw.setColor(new java.awt.Color(0xfff2d8));
        draw.fillOval(1750, 1300, 500, 500);
        draw.dispose();
        ImageIO.write(all, "png", file.toFile());
    }

    private static void itIsLeft() throws Exception {
        press(root(main), t("disconnect"));
        waitFor("the session is over", ENDED::get, 10_000);
        waitFor("no window of it is left", () -> Window.getWindows().stream().noneMatch(one -> one instanceof Stage stage && stage != main
                && stage.isShowing()), 5_000);
    }

    // What the home holds

    private static boolean there(String page) {
        return find(root(main), page) != null;
    }

    private static Node map() {
        return find(root(main), "HomeMap");
    }

    private static void tile(Place place) throws Exception {
        click(place.screen());
    }

    /** Clicks on the sign of a screen, or on what stands at the left: "machine", "health". */
    private static void click(String what) throws Exception {
        act(() -> {
            Point2D at = HomeTiles.title(map(), what);
            javafx.event.Event.fireEvent(map(), ScreenDriver.clickOn(HomeTiles.canvas(map()), at.getX(), at.getY()));
        });
    }

    private static void hover(Place place) throws Exception {
        hover(place.screen());
    }

    private static void hover(String what) throws Exception {
        act(() -> {
            Point2D at = HomeTiles.title(map(), what);
            point(map(), at.getX(), at.getY());
        });
    }

    private static void away() throws Exception {
        act(() -> javafx.event.Event.fireEvent(map(), pointer(MouseEvent.MOUSE_EXITED, -5, -5)));
        Thread.sleep(300);
    }

    private static void point(Node node, double x, double y) {
        Point2D at = node.localToScene(x, y);
        javafx.event.Event.fireEvent(node, pointer(MouseEvent.MOUSE_MOVED, at.getX(), at.getY()));
    }

    private static MouseEvent pointer(javafx.event.EventType<MouseEvent> what, double x, double y) {
        return new MouseEvent(what, x, y, x, y, MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, true, null);
    }

    /** What the note is about: a screen, or one of what stands at the left. Null while there is none. */
    private static Object noted() {
        return (double) field(of("HomeMap", "note"), "to") > 0 ? of("HomeMap", "noted") : null;
    }

    private static void shut(String screen) throws Exception {
        Stage its = fx(() -> Servers.window(server, screen));
        if (its != null) {
            act(its::close);
        }
        waitFor(screen + " is closed", () -> opened().isEmpty(), 5_000);
    }

    private static void key(KeyCode code) throws Exception {
        act(() -> javafx.event.Event.fireEvent(map(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
        Thread.sleep(150);
    }

    private static String called(Place place) {
        return ScreenSigns.of(place.screen()).words();
    }

    /** Every word on the desktop. */
    private static String told() {
        try {
            return String.join(" | ", Platform.isFxApplicationThread() ? drawn(root(main), "HomeMap") : fx(() -> drawn(root(main), "HomeMap")));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Place, Sight> sights() {
        return (Map<Place, Sight>) of("HomeMap", "sights");
    }

    private static Sight sight(Place place) {
        return sights().getOrDefault(place, Sight.READING);
    }

    private static List<String> named(Place place) {
        return sight(place).items().stream().map(Item::name).toList();
    }

    private static Machine machine() {
        return (Machine) of("HomeMap", "machine");
    }

    private static Health health() {
        return (Health) of("HomeMap", "health");
    }

    @SuppressWarnings("unchecked")
    private static java.util.Set<Place> opened() {
        return (java.util.Set<Place>) of("HomeMap", "open");
    }

    private static Object pointed() {
        return of("HomeMap", "pointed");
    }

    private static Object of(String page, String field) {
        return field(find(root(main), page), field);
    }

    /** A field of what this screen shows in its own window, null while it is not there. */
    private static Object inWindow(String screen, String page, String field) {
        Stage its = Servers.window(server, screen);
        Node there = its == null ? null : find(root(its), page);
        return there == null ? null : field(there, field);
    }

    private static Object field(Object owner, String field) {
        try {
            return fieldOf(owner, field);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double hour() {
        String[] now = sudo("date +%H:%M").strip().split(":");
        return Integer.parseInt(now[0]) + Integer.parseInt(now[1]) / 60.0;
    }

    /** How full the server says it is, as a part of one. */
    private static double full(String folder) {
        return Integer.parseInt(sudo("df --output=pcent " + folder + " | tail -1").replaceAll("\\D", "")) / 100.0;
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(2)).output();
    }

    /** Signs in as soon as the server answers. */
    private static ServerConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                ServerConnection reached = SshConnection.open(new SshTarget("deploy", "127.0.0.1", port),
                        new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
                reached.keepOpen();
                return reached;
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
                Thread.sleep(500);
            }
        }
    }
}
