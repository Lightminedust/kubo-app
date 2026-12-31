package com.kubo.ui.scope;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.Troubles;
import com.kubo.command.NoAnswer;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Every screen closed again at any moment, most often in the middle of its readings: Kubo writes nothing of what it stopped itself, the line is the same
 * one, and the server is left with nothing to do.
 *
 * <p>Run with {@code gradlew closeTest}, which needs Docker and a screen. result.txt in build/reports/close-test.
 */
public final class ClosedOnServer {

    private enum Part {
        STORES("docker", "databases", "network", "files", "github", "keys", "servers"), WORK("services", "apps", "tasks", "users", "logs", "docker");

        private final List<String> screens;

        Part(String... screens) {
            this.screens = List.of(screens);
        }
    }

    private static final String IMAGE = "kubo-docker-test";
    /** How long after a screen opened it is closed, in milliseconds. */
    private static final int[] MOMENTS = {0, 120, 350, 800, 1_700};
    private static final AtomicBoolean ENDED = new AtomicBoolean();
    /** What Kubo wrote, and how many of the readings it stopped it kept to itself. */
    private static final List<LogRecord> WRITTEN = new CopyOnWriteArrayList<>();
    private static final List<LogRecord> ALL = new CopyOnWriteArrayList<>();
    private static final Map<LogRecord, String> FROM = new ConcurrentHashMap<>();
    private static ServerConnection admin;
    private static ServerConnection connection;
    private static Stage main;
    private static Server server;

    private ClosedOnServer() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, Path.of(args[1], "docker-docker").toString());
            }
            System.exit(ScreenDriver.together(ClosedOnServer.class, Part.values(), args));
        }
        Part part = Part.valueOf(args[2]);
        String name = "kubo-close-" + part.name().toLowerCase();
        int port = 2481 + part.ordinal();
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        listen();
        try {
            DataLab.run(60, "docker", "rm", "-f", "-v", name);
            DataLab.must(60, "docker", "run", "-d", "--name", name, "--hostname", "shop-1", "--privileged", "--cgroupns=private", "--tmpfs", "/run",
                    "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + port + ":22", IMAGE);
            admin = reach(port);
            sudo("sh /usr/local/lib/yard/yard.sh");
            connection = reach(port);
            open();
            Object line = field(connection, "line");
            for (String screen : part.screens) {
                closed(screen);
            }
            check("the line is the same one", field(connection, "line") == line && server.line().up());
            Object gate = field(line, "gate");
            waitFor("the server gave every place back", () -> held(gate) == 0, 20_000);
            left();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", name);
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    /** As the application does, beside something that hears all of it. */
    private static void listen() {
        Logger.getLogger("").addHandler(into(WRITTEN));
        Troubles.only();
        Logger.getLogger("").addHandler(into(ALL));
        Thread.setDefaultUncaughtExceptionHandler((thread, why) -> {
            LogRecord record = new LogRecord(Level.SEVERE, "Nobody caught it, on " + thread.getName());
            record.setThrown(why);
            WRITTEN.add(record);
        });
    }

    private static Handler into(List<LogRecord> list) {
        return new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (isLoggable(record) && record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    list.add(record);
                    if (record.getThrown() == null) {
                        FROM.put(record, places(new Throwable()));
                    }
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
    }

    private static void open() throws Exception {
        main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 767, Color.web("#0a0a0f"));
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> ENDED.set(true));
            window.setContent(Scenery.behind(deck));
            ScreenDriver.deafToTheMouse(stage);
            stage.show();
            deck.start(connection);
            return stage;
        });
        server = Servers.first();
        waitFor("the session opens on its desktop", () -> find(root(main), "HomeMap") != null, 30_000);
        press(root(main), t("become root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(main)) != null, 5_000);
        act(() -> ScreenDriver.password(root(main)).setText(DataLab.PASSWORD));
        press(root(main), t("go ahead as root"));
        waitFor("root is on", () -> server.root().isElevated(), 15_000);
    }

    private static void closed(String screen) throws Exception {
        int before = WRITTEN.size();
        int stopped = stopped();
        int seen = 0;
        for (int moment : MOMENTS) {
            Set<Window> known = Set.copyOf(fx(() -> List.copyOf(Window.getWindows())));
            act(() -> server.openScreen(screen));
            Stage opened = null;
            long until = System.currentTimeMillis() + 5_000;
            while (opened == null && System.currentTimeMillis() < until) {
                opened = fx(() -> Window.getWindows().stream().filter(one -> one instanceof Stage && one.isShowing() && !known.contains(one))
                        .map(one -> (Stage) one).findFirst().orElse(null));
                Thread.sleep(20);
            }
            if (opened == null) {
                continue;
            }
            seen++;
            Thread.sleep(moment);
            act(opened::close);
        }
        Thread.sleep(700);
        List<LogRecord> wrong = WRITTEN.subList(before, WRITTEN.size());
        check(screen + " closed " + seen + " times writes nothing, " + (stopped() - stopped) + " readings stopped", seen == MOMENTS.length && wrong.isEmpty());
        tell(wrong);
    }

    private static void tell(List<LogRecord> wrong) {
        wrong.stream().map(ClosedOnServer::said).collect(Collectors.groupingBy(one -> one, java.util.TreeMap::new, Collectors.counting()))
                .forEach((said, times) -> note(times + " x " + said));
    }

    /** What it says, and the first places of Kubo it comes from. */
    private static String said(LogRecord record) {
        Throwable why = record.getThrown();
        return record.getLoggerName() + "  " + record.getMessage() + "  " + (why == null ? FROM.getOrDefault(record, "") : why + "  " + places(why));
    }

    private static String places(Throwable where) {
        return java.util.Arrays.stream(where.getStackTrace()).filter(one -> one.getClassName().startsWith("com.kubo")
                && !one.getClassName().startsWith(ClosedOnServer.class.getName())).limit(5).map(one -> one.getFileName() + ":" + one.getLineNumber())
                .collect(Collectors.joining(" < "));
    }

    private static int stopped() {
        return (int) ALL.stream().filter(one -> one.getThrown() instanceof NoAnswer why && why.stopped()).count();
    }

    /** The whole session left while its screens still read. */
    private static void left() throws Exception {
        int before = WRITTEN.size();
        for (String screen : List.of("docker", "services", "network")) {
            act(() -> server.openScreen(screen));
        }
        Thread.sleep(900);
        press(root(main), t("disconnect"));
        waitFor("the session is over", ENDED::get, 10_000);
        waitFor("no window of it is left", () -> Window.getWindows().stream().noneMatch(one -> one instanceof Stage stage && stage != main
                && stage.isShowing()), 5_000);
        Thread.sleep(1_500);
        List<LogRecord> wrong = WRITTEN.subList(before, WRITTEN.size());
        check("leaving writes nothing", wrong.isEmpty());
        tell(wrong);
    }

    private static int held(Object gate) {
        try {
            Method inUse = gate.getClass().getDeclaredMethod("inUse");
            inUse.setAccessible(true);
            return (int) inUse.invoke(gate);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null,
                Duration.ofMinutes(2));
    }

    /** Signs in as soon as the server answers. */
    private static ServerConnection reach(int port) throws Exception {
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
