package com.kubo.ui.databases;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

/**
 * The databases screen on a throwaway server that has a Redis and a MariaDB of its own, others in its containers, the programs that call
 * them, and one of them that calls a Redis that is elsewhere. What the screen says is compared with what the server says, and what is
 * changed from it is checked there.
 *
 * <p>Several parts at once, each on its own server. Run with {@code gradlew databasesTest}, which needs Docker and a screen. Pictures and
 * result.txt of each in build/reports/databases-test.
 */
public final class DatabasesOnServer {

    /**
     * MAP: what is found, without and with root, and where it leads. REDIS: a Redis read and changed. ROADS: the same on a server that lets
     * no port through. AWAY: those that are on no server of Kubo. SQL: a PostgreSQL and a MariaDB read, changed, copied. MAKE: new ones.
     * MONGO: a set of three that is elsewhere, and one of the server.
     */
    private enum Part { MAP, REDIS, ROADS, AWAY, SQL, MAKE, MONGO }

    private static final String IMAGE = "kubo-databases-test";
    private static final String NETWORK = "kubo-databases-net";

    static String server;
    static int port;
    private static SshConnection admin;
    static Stage window;
    static CommandService sent;
    static RootSession rights;
    /** The screen is not open as it has to be yet. */
    private static boolean opening;

    private DatabasesOnServer() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, args[1]);
            }
            if (DataLab.run(30, "docker", "network", "ls", "-q", "-f", "name=" + NETWORK).isBlank()) {
                DataLab.must(30, "docker", "network", "create", NETWORK);
            }
            System.exit(ScreenDriver.together(DatabasesOnServer.class, Part.values(), args));
        }
        Part part = Part.valueOf(args[2]);
        server = "kubo-databases-" + part.name().toLowerCase();
        port = 2417 + part.ordinal();
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        boolean kept = Boolean.getBoolean("kubo.keepServers");
        try {
            if (!kept || DataLab.run(20, "docker", "ps", "-q", "-f", "name=^" + server + "$").isBlank()) {
                build();
            }
            admin = reach("root");
            switch (part) {
                case MAP -> go(MapSteps::withoutRoot, MapSteps::refusedThenRoot, MapSteps::theMap, MapSteps::whereItLeads, MapSteps::anSqlOne);
                case REDIS -> go(DatabasesOnServer::asRoot, RedisSteps::itsMemory, RedisSteps::aKeyIsChanged, RedisSteps::itsCommands,
                        RedisSteps::itsTraffic, RedisSteps::itsSettings, RedisSteps::oneThatWantsAPassword, RedisSteps::theServersOwn);
                case ROADS -> go(AwaySteps::noPortGoesThrough);
                case AWAY -> go(DatabasesOnServer::asRoot, AwaySteps::oneAProgramCalls, AwaySteps::anEncryptedOne, AwaySteps::fromThisComputer,
                        AwaySteps::itIsForgotten, AwaySteps::aMariaElsewhere, AwaySteps::aPostgresByTheClientOfAContainer);
                case SQL -> go(DatabasesOnServer::asRoot, SqlSteps::itsTables, SqlSteps::itsRows, SqlSteps::itsEditor, SqlSteps::itsFiles,
                        SqlSteps::itsLive,
                        SqlSteps::itsPeople, SqlSteps::theServersOwn, SqlSteps::nothingStays);
                case MAKE -> go(MakeSteps::images, DatabasesOnServer::asRoot, MakeSteps::aPostgres, MakeSteps::aMariaForTheShop, MakeSteps::aMongo,
                        MakeSteps::aRedis,
                        MakeSteps::oneThatDoesNotHold, MakeSteps::fromAFile, MakeSteps::aFileThatIsRefused);
                case MONGO -> go(MongoSteps::servers, DatabasesOnServer::asRoot, MongoSteps::aClickIsSeen, MongoSteps::aSetElsewhere,
                        MongoSteps::itsCollections, MongoSteps::itsDocuments, MongoSteps::whatHelps, MongoSteps::itsFiles, MongoSteps::itsCommands,
                        MongoSteps::itsLive, MongoSteps::itsPeople);
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (window != null) {
                shot(window, "99-broke");
            }
        } finally {
            if (!kept) {
                DataLab.run(60, "docker", "rm", "-f", "-v", server, server + "-far");
                if (part == Part.MONGO) {
                    MongoSteps.away();
                }
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void build() throws Exception {
        DataLab.run(60, "docker", "rm", "-f", "-v", server, server + "-far");
        DataLab.must(60, "docker", "run", "-d", "--name", server + "-far", "--network", NETWORK, "-p", "127.0.0.1:" + (port + 60) + ":6390",
                "--entrypoint", "/usr/local/lib/stores/far.sh", IMAGE);
        DataLab.must(60, "docker", "run", "-d", "--name", server, "--hostname", "shop-1", "--network", NETWORK, "--privileged",
                "--cgroupns=private", "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + port + ":22", IMAGE);
        String far = DataLab.run(20, "docker", "inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", server + "-far").strip();
        admin = reach("root");
        on("until docker info >/dev/null 2>&1; do sleep 0.3; done");
        List<Process> given = ProcessBuilder.startPipeline(List.of(new ProcessBuilder("docker", "save", "redis:7-alpine", "postgres:17-alpine"),
                new ProcessBuilder("docker", "exec", "-i", server, "docker", "load").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)));
        if (!given.get(1).waitFor(120, TimeUnit.SECONDS)) {
            throw new IllegalStateException("the images were not given");
        }
        note(on("sh /usr/local/lib/stores/stores.sh " + far).strip().replace("\n", ", "));
    }

    interface Step {
        void go() throws Exception;
    }

    /** One after the other; what comes after one that went wrong is tried all the same, from the map. */
    private static void go(Step... steps) throws Exception {
        opening = true;
        for (Step one : steps) {
            try {
                one.go();
                opening = window == null || !map().contains("db") && opening;
            } catch (Exception | AssertionError why) {
                broke(why);
                why.printStackTrace(System.out);
                asked();
                if (opening) {
                    // What follows needs what this one was to make.
                    shot(window, "broke-first");
                    return;
                }
                List<Stage> others = fx(() -> javafx.stage.Window.getWindows().stream().filter(other -> other instanceof Stage && other.isShowing())
                        .map(Stage.class::cast).toList());
                for (Stage other : others) {
                    shot(other, "broke-" + ScreenDriver.failures() + "-" + others.indexOf(other));
                    if (other != window) {
                        act(other::close);
                    }
                }
                if (window == null || !fx(window::isShowing)) {
                    continue;
                }
                closeSheet();
                toTheMap();
            }
        }
    }

    // The screen

    static SshConnection open(String account) throws Exception {
        SshConnection connection = reach(account);
        sent = new CommandService();
        CommandService commands = sent;
        rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        Server there = fx(() -> Servers.direct(connection));
        act(() -> DatabasesWindow.open(connection, commands, rights));
        window = its(there, "databases");
        return connection;
    }

    /** The window of a screen of this server, once it is there. */
    static Stage its(Server there, String key) throws Exception {
        waitFor("the window of " + key + " is open", () -> at(() -> Servers.window(there, key)) != null, 10_000);
        Stage its = fx(() -> Servers.window(there, key));
        act(() -> {
            its.setMaximized(false);
            its.setWidth(1365);
            its.setHeight(767);
        });
        return its;
    }

    static SshConnection line;

    static void asRoot() throws Exception {
        line = open("deploy");
        becomeRoot();
    }

    static boolean refused() {
        return map().stream().anyMatch(word -> word.contains(t("docker answers only root")));
    }

    static void becomeRoot() throws Exception {
        waitFor("docker refuses the account, and it is said", DatabasesOnServer::refused, 30_000);
        act(() -> ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Button button && shown(button) && button.getText() != null
                && button.getText().contains(t("become root"))).map(Button.class::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException(texts())).fire());
        waitFor("the password is asked for", () -> at(() -> password(root(window))) != null, 5_000);
        act(() -> password(root(window)).setText(DataLab.PASSWORD));
        press(root(window), t("go ahead as root"));
        waitFor("all of them are there", () -> map().containsAll(List.of("cache", "db", "mongo", "mariadb", "redis")), 30_000);
        waitFor("with what they hold", () -> map().stream().filter(word -> word.matches(".*\\d.*" + context("redis", "keys") + "|.*"
                + t("keys") + ".*")).count() >= 2, 20_000);
    }

    /** Back on the map, whatever is open. */
    static void toTheMap() throws Exception {
        for (int i = 0; i < 6 && map().isEmpty(); i++) {
            act(() -> {
                Node page = ScreenDriver.find(root(window), "RedisPage");
                page = page == null ? ScreenDriver.find(root(window), "SqlPage") : page;
                page = page == null ? ScreenDriver.find(root(window), "MakePage") : page;
                page = page == null ? ScreenDriver.find(root(window), "MongoPage") : page;
                Event.fireEvent(page == null ? root(window) : page, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false,
                        false));
            });
            Thread.sleep(400);
        }
        waitFor("back on the map", () -> !map().isEmpty(), 5_000);
    }

    static void closeSheet() throws Exception {
        act(() -> {
            List<Node> all = ScreenDriver.all(root(window)).stream().filter(node -> node.getStyleClass().contains("kcard-close") && shown(node))
                    .toList();
            if (!all.isEmpty()) {
                ((Button) all.get(all.size() - 1)).fire();
            }
        });
    }

    /** Opens a database of the map by the line under its name. */
    static void choose(String name, String by) throws Exception {
        if (by == null) {
            pressDrawn(root(window), "DataMap", name);
        } else {
            pressDrawnBy(root(window), "DataMap", name, by);
        }
    }

    static void waitFor(String what, BooleanSupplier condition, long millis) throws Exception {
        ScreenDriver.waitFor(what, condition, millis);
    }

    static <T> T at(Callable<T> what) {
        try {
            return Platform.isFxApplicationThread() ? what.call() : fx(what);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String texts() {
        return at(() -> ScreenDriver.texts(root(window))).replace('\u00a0', ' ');
    }

    static List<String> words(String drawing) {
        return at(() -> drawn(root(window), drawing));
    }

    static List<String> map() {
        return words("DataMap");
    }

    static String said(String drawing) {
        return String.join(" | ", words(drawing));
    }

    /** What the window asked last, for a step that broke. */
    private static void asked() {
        List<CommandEntry> all = sent == null ? List.of() : sent.getHistory();
        for (CommandEntry one : all.subList(Math.max(0, all.size() - 8), all.size())) {
            String its = one.command().replaceAll("\\s+", " ");
            note(one.executedAt().toString().substring(11, 19) + " " + one.duration().toMillis() + " ms, code " + one.exitCode() + ": "
                    + its.substring(0, Math.min(110, its.length())));
        }
    }

    // The server

    /** What the server says, asked beside the screen. */
    static String on(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d | bash 2>&1", null, Duration.ofMinutes(2)).output();
    }

    /** What the shop's Redis answers. */
    static String redis(String command) {
        return on("docker exec shop-cache-1 redis-cli " + command).strip();
    }

    static SshConnection reach(String account) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget(account, "127.0.0.1", port),
                        new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
                if (reached.exec("true").exitCode() == 0) {
                    return reached;
                }
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
            }
            Thread.sleep(500);
        }
    }

    static void typed(String prompt, String words) throws Exception {
        act(() -> field(root(window), prompt).setText(words));
    }

    static void is(String what, String got, String wanted) {
        check(what + (got.equals(wanted) ? "" : ": <" + got + "> and not <" + wanted + ">"), got.equals(wanted));
    }
}
