package com.kubo.ui.server;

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
import static com.kubo.ui.files.ScreenDriver.over;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.health.Finding;
import com.kubo.health.Finding.Fix;
import com.kubo.monitor.Usage.Share;
import com.kubo.monitor.Usage.What;
import com.kubo.monitor.UseWatch;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The page the main window opens on, on a throwaway server where systemd really runs services: who uses the processor and
 * the memory, what is wrong with the server and what repairs it from there, what is new since the last visit, what a disk could
 * be rid of, and the shell in the place of the programs.
 *
 * <p>Run with {@code gradlew serverPageTest}, which needs Docker and a screen. Pictures and result.txt in
 * build/reports/server-page-test.
 */
public final class ServerOnServer {

    private static final String IMAGE = "kubo-services-test";
    private static final String SERVER = "kubo-server-page";
    private static final int PORT = 2361;
    /** What the packages kept for nothing weigh, in megabytes. */
    private static final int KEPT = 48;

    /** What is asked beside the page, to know what is true. */
    private static ServerConnection admin;
    private static Stage main;
    private static Server server;
    /** Told by the servers of the session once the last one is left. */
    private static final AtomicBoolean ENDED = new AtomicBoolean();

    private ServerOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[1]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
            }
            DataLab.run(60, "docker", "rm", "-f", "-v", SERVER);
            DataLab.must(60, "docker", "run", "-d", "--name", SERVER, "--hostname", "shop-1", "--privileged", "--cgroupns=private",
                    "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + PORT + ":22", IMAGE);
            admin = reach();
            note(sudo(Files.readString(folder.resolve("services.sh"))).strip());
            sudo("systemd-run -q --unit=shop-video -p CPUQuota=50% sh -c 'while :; do :; done'\n"
                    + "head -c " + KEPT + "M /dev/urandom > /var/cache/apt/archives/old_1_all.deb");
            // As if it had been looked at long ago: the packages of its image were put on it since.
            Path visits = Path.of(System.getProperty("user.home"), ".kubo", "visits.json");
            Files.createDirectories(visits.getParent());
            Files.writeString(visits, "{\"servers\":{\"127.0.0.1:" + PORT + "\":{\"last\":{\"at\":" + (System.currentTimeMillis()
                    - Duration.ofDays(300).toMillis()) + ",\"disks\":{}},\"before\":null}}}");
            open();
            whoUsesWhat();
            withoutRoot();
            rooted();
            itsCure();
            whatCanBeFreed();
            itsShell();
            aProgramOpensItsScreen();
            itIsLeft();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (main != null) {
                shot(main, "99-broke");
            }
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", SERVER);
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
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
            stage.show();
            deck.start(connection);
            return stage;
        });
        server = Servers.first();
        waitFor("the session opens on its tiles", () -> find(root(main), "HomeMap") != null, 30_000);
        act(() -> server.openScreen("health"));
        waitFor("the page of the server is behind them", () -> page() != null && shown(page()), 5_000);
        shot(main, "01-opens");
    }

    private static void whoUsesWhat() throws Exception {
        waitFor("the programs are told by their names", () -> share("shop-api") != null && share("shop-video") != null, 25_000);
        check("a service is one, with its key", share("shop-api").what() == What.SERVICE && share("shop-api").key().equals("shop-api"));
        double half = 0.5 / Integer.parseInt(sudo("nproc").strip());
        waitFor("one held at half a core has that part of them all", () -> Math.abs(share("shop-video").cpu() - half) < half / 5, 25_000);
        long told = share("shop-api").bytes();
        long counted = Long.parseLong(sudo("awk '$1 ~ /^(anon|shmem|kernel)$/ { n += $2 } END { printf \"%d\", n }'"
                + " /sys/fs/cgroup/system.slice/shop-api.service/memory.stat").strip());
        check("its memory is what the system counts: " + told + ", " + counted, Math.abs(told - counted) < 4 << 20);
        waitFor("they stand by what they are for, the api and the way in with their ports", () -> use().containsAll(List.of("shop-video",
                "shop-api", "3000", "ssh", "22", t("apps"), t("system"), t("network"))), 25_000);
    }

    /** What a simple account may read, and nothing said of the rest. */
    private static void withoutRoot() throws Exception {
        waitFor("every check has answered", () -> !reading() && found().size() >= 8, 60_000);
        shot(main, "02-simple-account");
        check("what is wrong comes first", state().contains(t("to fix")) && state().indexOf(t("to fix"))
                < state().indexOf(t("to look at")) && state().indexOf(t("to look at")) < state().indexOf(t("needs root")));
        String since = String.join(" ", state());
        check("what is new since the last visit, without who looks", since.contains(t("since the last visit"))
                && since.contains(t("{0} packages installed", "").strip()) && !since.contains(t("{0} signed in", "deploy")));
        check("this visit is noted, with where it comes from", Files.readString(Path.of(System.getProperty("user.home"), ".kubo",
                "visits.json")).contains("\"from\":[\""));
    }

    private static void rooted() throws Exception {
        pressDrawn(root(main), "StateList", t("become root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(main)) != null, 5_000);
        act(() -> ScreenDriver.password(root(main)).setText(DataLab.PASSWORD));
        press(root(main), t("go ahead as root"));
        waitFor("root is on", () -> server.root().isElevated(), 15_000);
        Thread.sleep(500);
        waitFor("read again as root, nothing left that needs it", () -> !reading() && !state().contains(t("needs root")), 60_000);
        shot(main, "03-as-root");
    }

    /** A click on what is wrong shows what it is about and what repairs it. */
    private static void itsCure() throws Exception {
        Finding lost = found().get("services").stream().filter(one -> one.fix() == Fix.SERVICES_AT_BOOT).findFirst().orElseThrow();
        check("shop-chat is one of them", lost.items().stream().anyMatch(one -> one.name().equals("shop-chat")));
        pressDrawn(root(main), "StateList", lost.title());
        String verb = lost.items().size() == 1 ? com.kubo.i18n.Words.context("service", "start it at boot") : t("start them at boot");
        waitFor("with its cure", () -> button(root(main), verb) != null, 5_000);
        check("with the programs still under it", shown(find(root(main), "UsePicture")));
        shot(main, "04-not-started-at-boot");
        check("what it does is shown", !over(root(main), verb, "05-at-boot").isEmpty());
        press(root(main), verb);
        waitFor("nothing left to repair", () -> found().get("services").stream().noneMatch(one -> one.fix() == Fix.SERVICES_AT_BOOT),
                30_000);
        for (Finding.Item one : lost.items()) {
            check(one.name() + " starts at boot, says the server", sudo("systemctl is-enabled " + one.name()).strip().equals("enabled"));
        }
        shot(main, "06-repaired");
    }

    private static void whatCanBeFreed() throws Exception {
        List<Finding> disks = found().get("disk");
        check("the disks were read", disks != null && !disks.isEmpty());
        pressDrawn(root(main), "StateList", disks.get(0).title());
        waitFor("what can be freed is looked for, then told", () -> low().contains(t("remove")), 60_000);
        shot(main, "07-a-disk");
        pressDrawn(root(main), "FindingPicture", t("remove"));
        String verb = fx(() -> ScreenDriver.all(root(main)).stream().filter(node -> node instanceof javafx.scene.control.Button one
                && shown(one) && one.getText().startsWith(t("remove {0}", "").strip())).map(node -> ((javafx.scene.control.Button) node)
                .getText()).findFirst().orElse(""));
        check("it asks once, with the size: " + verb, !verb.isEmpty() && !sudo("ls /var/cache/apt/archives").isBlank());
        shot(main, "08-asks");
        press(root(main), verb);
        waitFor("the old packages are gone", () -> !sudo("ls /var/cache/apt/archives").contains("old_1_all.deb"), 30_000);
        waitFor("and no longer offered", () -> low().contains(t("nothing to free here")), 60_000);
        shot(main, "09-freed");
        press(root(main), t("close"));
    }

    private static void itsShell() throws Exception {
        act(() -> ((javafx.scene.control.Button) of(find(root(main), "ScopeView"), "terminalButton")).fire());
        waitFor("the shell takes the place of the programs", () -> of(find(root(main), "ScopeView"), "shellTile") != null
                && shown((javafx.scene.Node) of(find(root(main), "ScopeView"), "shellTile")), 15_000);
        Thread.sleep(1500);
        shot(main, "10-shell");
        act(() -> ((javafx.scene.control.Button) of(find(root(main), "ScopeView"), "terminalButton")).fire());
        waitFor("the programs are back once it is closed", () -> shown(find(root(main), "UsePicture")), 10_000);
    }

    private static void aProgramOpensItsScreen() throws Exception {
        pressDrawn(root(main), "UsePicture", "shop-api");
        waitFor("its screen, with it picked", () -> javafx.stage.Window.getWindows().stream().anyMatch(one -> one instanceof Stage stage
                && stage != main && stage.isShowing() && texts(root(stage)).contains("shop-api")), 25_000);
    }

    /** Disconnected by its button: every window of the server goes, and the line with them. */
    private static void itIsLeft() throws Exception {
        ServerConnection line = server.connection();
        long before = System.currentTimeMillis();
        check("the line holds until then", line.isConnected());
        press(root(main), t("disconnect"));
        waitFor("the session is over", ENDED::get, 5_000);
        waitFor("its windows are closed", () -> javafx.stage.Window.getWindows().stream().noneMatch(one -> one instanceof Stage stage
                && stage != main && stage.isShowing()), 5_000);
        waitFor("its line is closed", () -> !line.isConnected(), 10_000);
        check("no server is open any more", fx(() -> Servers.all().stream().noneMatch(Server::open)));
        String kept = Files.readString(Path.of(System.getProperty("user.home"), ".kubo", "visits.json"));
        check("the visit is kept with when it ended", java.util.regex.Pattern.compile("\"at\":(\\d+)").matcher(kept).results()
                .anyMatch(one -> Long.parseLong(one.group(1)) >= before));
    }

    // What the page holds

    private static ServerPage page() {
        return main == null ? null : (ServerPage) find(root(main), "ServerPage");
    }

    private static Object of(String field) {
        return of(page(), field);
    }

    private static Object of(Object owner, String field) {
        try {
            return fieldOf(owner, field);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Share share(String name) {
        return ((UseWatch) of("watch")).shares().stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<Finding>> found() {
        return Map.copyOf((Map<String, List<Finding>>) of("found"));
    }

    @SuppressWarnings("unchecked")
    private static boolean reading() {
        return (boolean) of("running") || ((Map<String, Boolean>) of("reading")).containsValue(true);
    }

    /** The words of a drawing, read where it is drawn. */
    private static List<String> words(String drawing) {
        try {
            return Platform.isFxApplicationThread() ? drawn(root(main), drawing) : fx(() -> drawn(root(main), drawing));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> state() {
        return words("StateList");
    }

    private static List<String> use() {
        return words("UsePicture");
    }

    private static List<String> low() {
        return words("FindingPicture");
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(1)).output();
    }

    /** Signs in as soon as the server answers. */
    private static ServerConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                ServerConnection reached = SshConnection.open(new SshTarget("deploy", "127.0.0.1", PORT),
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
