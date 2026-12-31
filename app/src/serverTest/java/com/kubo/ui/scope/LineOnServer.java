package com.kubo.ui.scope;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ssh.BadLine;
import com.kubo.connection.ssh.LineState.Stage;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.connection.ssh.Tunnel;
import com.kubo.health.Finding;
import com.kubo.i18n.Words;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.shell.StreamCall;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.LogLines;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.FilesDriver;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.server.ServerPage;
import com.kubo.ui.logs.StreamWindow;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.shell.TopWindow;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Kubo's own windows while the line to their server goes silent, breaks, is opened again and is given up: what each of
 * them says meanwhile, what goes on by itself once it is back, and what is refused when another server answers in its
 * place. A real SSH server in a container, and between the two a road that can be closed.
 *
 * <p>Run with {@code gradlew lineTest}, which needs Docker and a screen, two parts at once. With {@code -Pvm=user@host
 * -PvmPassword=...} a virtual machine takes its place, with more to show on it, and is started again. Pictures and
 * result.txt in build/reports/line-test.
 */
public final class LineOnServer {

    private static final String IMAGE = "kubo-tasks-test";
    private static final int PORT = 2341;

    /** What is tried apart from the rest, on a server of its own, so that all of it is over sooner. */
    private enum Part {
        BREAKS, WINDOWS;

        String server() {
            return "kubo-line-" + name().toLowerCase(Locale.ROOT);
        }

        int port() {
            return PORT + ordinal();
        }
    }

    /** Null on a virtual machine. */
    private static Part part;
    private static BadLine between;
    private static SshConnection connection;
    private static Server server;
    private static javafx.stage.Stage main;
    private static javafx.stage.Stage tasks;
    private static final AtomicBoolean ENDED = new AtomicBoolean();

    private LineOnServer() {
    }

    public static void main(String[] args) throws Exception {
        boolean machine = args.length > 3 && !args[2].isBlank();
        if (!machine && args.length != 3) {
            image(Path.of(args[1]));
            Runtime.getRuntime().halt(ScreenDriver.together(LineOnServer.class, Part.values(), args[0], args[1]));
        }
        part = machine ? null : Part.valueOf(args[2]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            if (machine) {
                String[] at = args[2].split("@");
                between = new BadLine(InetAddress.getByName(at[1]), 22);
                open(new SshTarget(at[0], "127.0.0.1", between.port()), args[3]);
                rooted(args[3]);
                screens("services", "users", "network", "files", "containers", "databases", "keys");
                startsAgain(args[3]);
            } else {
                container();
                between = new BadLine(part.port());
                open(new SshTarget("deploy", "127.0.0.1", between.port()), DataLab.PASSWORD);
                switch (part) {
                    case BREAKS -> {
                        silent();
                        shortBreak();
                        longBreak();
                        fromTheConsole();
                        readings();
                        serverStartedAgain();
                        another();
                    }
                    case WINDOWS -> {
                        folders();
                        screens("services", "users", "network", "files");
                    }
                }
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (part != null && !Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
            }
        }
        note((part == null ? "" : part + ": ") + ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void image(Path folder) throws Exception {
        if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
    }

    private static void container() throws Exception {
        DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
        DataLab.must(60, "docker", "run", "-d", "--name", part.server(), "--hostname", "shop-1", "--privileged", "--cgroupns=private",
                "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + part.port() + ":22", IMAGE);
    }

    private static SshConnection reach(SshTarget target, String password) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                return SshConnection.open(target, new SshCredentials.Password(password.toCharArray()), key -> true);
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
                Thread.sleep(500);
            }
        }
    }

    // What is tried

    private static void open(SshTarget target, String password) throws Exception {
        connection = reach(target, password);
        main = fx(() -> {
            javafx.stage.Stage stage = new javafx.stage.Stage();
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
        waitFor("the main window is read", () -> server.root() != null && texts(root(main)).contains(t("connected")), 30_000);
        waitFor("and what the server has to say", () -> !reading() && !found().isEmpty(), 60_000);
        act(() -> server.openScreen("tasks"));
        waitFor("a second window", () -> Servers.window(server, "tasks") != null, 15_000);
        tasks = Servers.window(server, "tasks");
        act(() -> {
            tasks.setMaximized(false);
            tasks.setWidth(1365);
            tasks.setHeight(767);
        });
        check("nothing is said of a line that answers", mark(main).isEmpty() && mark(tasks).isEmpty());
    }

    /** Nothing passes any more, and nobody is told: the server may only be slow. */
    private static void silent() throws Exception {
        int before = between.taken();
        between.freeze(true);
        waitFor("a silent line is said to be silent", () -> server.line().stage() == Stage.QUIET, 20_000);
        waitFor("in every window", () -> mark(tasks).contains(words("no answer for {0}")) && mark(main).contains(words("no answer for {0}")),
                3_000);
        check("with the screens still there", !lost());
        Thread.sleep(600);
        shot(tasks, "silent-tasks");
        shot(main, "silent-main");
        between.freeze(false);
        waitFor("and is not any more once it speaks", () -> server.line().up() && mark(tasks).isEmpty() && mark(main).isEmpty(), 8_000);
        check("it is the same line", between.taken() == before);
    }

    /** Cut, with the way open: nobody has to do anything, and hardly has the time to see it. */
    private static void shortBreak() throws Exception {
        Tunnel tunnel = connection.openTunnel("127.0.0.1", 22, 0);
        check("a tunnel answers", greeting(tunnel).startsWith("SSH-2.0"));
        int before = between.taken();
        between.cut();
        waitFor("a line that breaks is opened again", () -> between.taken() > before && server.line().up(), 6_000);
        waitFor("and said to be back", () -> mark(tasks).contains(words("line back after {0}")), 2_000);
        shot(tasks, "back-tasks");
        check("no screen was lost for it", !lost());
        check("the tunnel is on the same port", greeting(tunnel).startsWith("SSH-2.0"));
        check("and the server answers", connection.exec("echo there").output().strip().equals("there"));
        waitFor("the windows say nothing more", () -> mark(tasks).isEmpty() && mark(main).isEmpty(), 9_000);
        act(() -> connection.closeTunnel(tunnel));
    }

    /** Cut, with nobody at the other end for a while. */
    private static void longBreak() throws Exception {
        between.refuse(true);
        long cut = System.nanoTime();
        between.cut();
        waitFor("a line that stays cut is said to be", () -> mark(tasks).contains(words("line cut for {0}")), 5_000);
        check("without hiding anything at first", !lost());
        long asked = System.nanoTime();
        CommandEntry change = connection.exec("touch /tmp/kubo-twice");
        note("asked meanwhile: " + change.error() + " after " + (System.nanoTime() - asked) / 1_000_000 + " ms");
        check("what is asked meanwhile is not left waiting", !change.ran() && !change.error().isBlank()
                && System.nanoTime() - asked < Duration.ofSeconds(25).toNanos());
        waitFor("then the main window says it whole", LineOnServer::lost, 20_000);
        note("shown " + (System.nanoTime() - cut) / 1_000_000 + " ms after the cut");
        check("and its bar does not say it twice", mark(main).isEmpty());
        waitFor("with the next try", () -> texts(root(main)).contains(t("try now")) && server.line().next() != null, 12_000);
        shot(main, "cut-main");
        shot(tasks, "cut-tasks");
        between.refuse(false);
        waitFor("the button waits for the next try", () -> pressable(t("try now")), 12_000);
        press(root(main), t("try now"));
        waitFor("opened again as soon as it is asked", () -> server.line().up() && !lost(), 4_000);
        waitFor("the main window reads again", () -> texts(root(main)).contains(t("connected")), 4_000);
        Thread.sleep(800);
        shot(main, "back-main");
        check("the change that never left was not done", connection.exec("test -e /tmp/kubo-twice").exitCode() == 1);
    }

    /** What the console opens in windows of their own: a log that is followed, and what is running. */
    private static void fromTheConsole() throws Exception {
        connection.exec("setsid sh -c 'i=0; while [ $i -lt 900 ]; do i=$((i+1)); echo \"$(date +%T) order $i\"; sleep 0.5; done' "
                + "> /tmp/shop.log 2>&1 < /dev/null &");
        StreamWindow log = fx(() -> new StreamWindow(connection, StreamCall.of("tail -f /tmp/shop.log").orElseThrow()));
        act(log::show);
        waitFor("the window of a log", () -> another(List.of(tasks)) != null, 5_000);
        javafx.stage.Stage logs = fx(() -> another(List.of(tasks)));
        TopWindow programs = fx(() -> new TopWindow(connection, server.commands(), server.root()));
        act(programs::show);
        waitFor("the window of what runs", () -> another(List.of(tasks, logs)) != null, 5_000);
        javafx.stage.Stage top = fx(() -> another(List.of(tasks, logs)));
        waitFor("a log is followed", () -> order(logs) > 5, 15_000);
        waitFor("what runs is read", () -> texts(root(top)).contains("systemd"), 15_000);
        // What breaks sooner than that is not followed again by itself: it may be what broke the line.
        Thread.sleep(31_000);
        between.refuse(true);
        between.cut();
        waitFor("the log says that its line is cut", () -> texts(root(logs)).contains(t("line cut")), 5_000);
        check("and not that it can be followed again", !pressable(logs, t("follow again")));
        int heard = order(logs);
        waitFor("what runs says that it was not read", () -> texts(root(top)).contains(words("not read: {0}")), 40_000);
        check("and still shows what it read", texts(root(top)).contains("systemd"));
        shot(logs, "cut-log");
        shot(top, "unread-programs");
        between.refuse(false);
        waitFor("the log goes on by itself", () -> texts(root(logs)).contains(t("following")) && order(logs) > heard + 5, 25_000);
        check("and says where nothing was heard", heard(logs).stream().anyMatch(line ->
                line.startsWith(words("line cut at {0}, followed again at {1}"))));
        waitFor("what runs is read again by itself", () -> !texts(root(top)).contains(words("not read: {0}")), 20_000);
        shot(logs, "again-log");
        shot(top, "again-programs");
        act(log::close);
        check("a closed log is not followed on the server any more", ends("tail -f /tmp/shop.log"));
        act(programs::close);
    }

    /** The lines of a followed log, on the screen or above it. */
    private static List<String> heard(javafx.stage.Stage logs) {
        return ((LogLines) find(root(logs), "LogLines")).getItems().stream().map(LogLines.Line::text).toList();
    }

    /** The last order a followed log says. */
    private static int order(javafx.stage.Stage logs) {
        return heard(logs).stream().filter(line -> line.matches(".* order \\d+"))
                .mapToInt(line -> Integer.parseInt(line.substring(line.lastIndexOf(' ') + 1))).max().orElse(0);
    }

    /** The board of the main window, read while nothing answers, then again once it does. */
    private static void readings() throws Exception {
        waitFor("the board is at rest", () -> !reading(), 60_000);
        Map<String, List<Finding>> before = fx(LineOnServer::found);
        between.refuse(true);
        between.cut();
        waitFor("cut", () -> server.line().stage() == Stage.CUT, 5_000);
        act(() -> health().check());
        waitFor("read while nothing answers", () -> !reading() && silences() > 0, 90_000);
        check("a server that does not answer is not said to be fine", fx(() -> found().values().stream().flatMap(List::stream)
                .noneMatch(one -> one.severity() == Finding.Severity.FINE)));
        shot(main, "unread-main");
        between.refuse(false);
        waitFor("back by itself", () -> server.line().up() && !lost(), 15_000);
        waitFor("what had no answer is read again by itself", () -> !reading() && silences() == 0, 60_000);
        Map<String, List<Finding>> after = fx(LineOnServer::found);
        check("and says what it said before", after.keySet().equals(before.keySet()));
        Thread.sleep(400);
        shot(main, "read-again-main");
    }

    /** What the files window has the server count: the folder somebody stays on, and nothing else. */
    private static void folders() throws Exception {
        // One folder of this server takes a minute to count.
        DataLab.must(60, "docker", "exec", part.server(), "sh", "-c", "mkdir -p /srv/archives /srv/small && head -c 5000 /dev/zero > "
                + "/srv/small/one && printf '#!/bin/sh\\ncase \"$*\" in *archives*) exec sleep 61 ;; esac\\nexec /usr/bin/du \"$@\"\\n' "
                + "> /usr/local/bin/du && chmod 755 /usr/local/bin/du");
        act(() -> server.openScreen("files"));
        waitFor("the window of the files", () -> another(List.of(tasks)) != null, 25_000);
        javafx.stage.Stage files = fx(() -> another(List.of(tasks)));
        act(() -> {
            files.setMaximized(false);
            files.setWidth(1365);
            files.setHeight(767);
        });
        waitFor("the home folder is counted", () -> FilesDriver.size(root(files)).matches("/home/deploy \\d.*"), 20_000);
        List<String> counted = counted();
        check("and it alone, of all the folders on the way", counted.size() == 1 && counted.get(0).endsWith("'/home/deploy'"));
        act(() -> FilesDriver.go(root(files), "/"));
        waitFor("a whole disk says how full it is", () -> FilesDriver.size(root(files)).startsWith("/ ")
                && FilesDriver.size(root(files)).contains(words("{0} of {1}", 1)), 8_000);
        act(() -> FilesDriver.go(root(files), "/proc"));
        waitFor("what is on no disk says so", () -> FilesDriver.size(root(files)).equals("/proc " + t("not on a disk")), 8_000);
        act(() -> FilesDriver.go(root(files), "/srv/archives"));
        waitFor("a folder too long to count is left", () -> FilesDriver.size(root(files)).equals("/srv/archives "
                + t("too long to count")), 12_000);
        check("with the way to count it", fx(() -> button(root(files), t("count it"))) != null);
        shot(files, "folder-too-long");
        check("nothing of it goes on, on the server", ends("sleep 61"));
        act(() -> FilesDriver.go(root(files), "/srv/archives"));
        waitFor("it is counted when asked again", () -> running("sleep 61"), 8_000);
        act(() -> FilesDriver.go(root(files), "/srv/small"));
        waitFor("the next folder does not wait for it", () -> FilesDriver.size(root(files)).equals("/srv/small "
                + com.kubo.ui.scope.Format.bytes(5000)), 4_000);
        check("the one left behind is not counted any more", ends("sleep 61"));
        carried(files);
        act(files::close);
    }

    /** Files on their way when the line breaks, one each way: nobody does anything, and they arrive whole. */
    private static void carried(javafx.stage.Stage files) throws Exception {
        Path here = Files.createTempDirectory("kubo-carried");
        Path film = here.resolve("film.bin");
        byte[] bytes = new byte[12 * 1024 * 1024];
        new java.util.Random(7).nextBytes(bytes);
        Files.write(film, bytes);
        between.slow(3_000);
        act(() -> FilesDriver.send(root(files), film, "/home/deploy"));
        brokenOnItsWay(files, "sent");
        waitFor("a file being sent arrives by itself", () -> FilesDriver.transfer(root(files)).startsWith("DONE"), 60_000);
        check("whole", DataLab.run(30, "docker", "exec", part.server(), "sha256sum", "/home/deploy/film.bin").startsWith(sum(bytes)));
        check("and nothing of the first try is left", DataLab.run(30, "docker", "exec", part.server(), "ls", "-A", "/home/deploy").lines()
                .noneMatch(name -> name.contains("kubo")));
        Path back = Files.createDirectory(here.resolve("back"));
        act(() -> FilesDriver.fetch(root(files), new RemoteEntry("film.bin", "/home/deploy/film.bin", RemoteEntry.Type.FILE,
                bytes.length, Instant.now(), "-rw-r--r--", "deploy", "deploy", "", RemoteEntry.UNKNOWN, true), back));
        brokenOnItsWay(files, "fetched");
        waitFor("a file being fetched arrives by itself", () -> FilesDriver.transfer(root(files)).startsWith("DONE"), 60_000);
        check("whole too", sum(Files.readAllBytes(back.resolve("film.bin"))).equals(sum(bytes)));
        try (var left = Files.list(back)) {
            check("alone in its folder", left.count() == 1);
        }
        between.slow(0);
    }

    private static void brokenOnItsWay(javafx.stage.Stage files, String way) throws Exception {
        waitFor("a file is being " + way, () -> {
            String[] said = FilesDriver.transfer(root(files)).split(" ", 3);
            return said[0].equals("SENDING") && Long.parseLong(said[1]) > 3_000_000;
        }, 20_000);
        between.refuse(true);
        between.cut();
        waitFor("it says that its line is cut", () -> FilesDriver.transfer(root(files)).contains(
                words("line cut, starts again once it is back  ·  {0}")), 15_000);
        Thread.sleep(600);
        shot(files, "cut-" + way);
        between.refuse(false);
    }

    private static String sum(byte[] bytes) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /** The folders the server was asked to count, from Kubo's own log. */
    private static List<String> counted() {
        return server.commands().getHistory().stream().map(CommandEntry::command).filter(sent -> sent.startsWith("nice -n 19 du"))
                .toList();
    }

    private static boolean running(String command) {
        try {
            return !DataLab.run(20, "docker", "exec", part.server(), "pgrep", "-xf", command).isBlank();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean ends(String command) throws Exception {
        long until = System.currentTimeMillis() + 5_000;
        while (running(command)) {
            if (System.currentTimeMillis() > until) {
                return false;
            }
            Thread.sleep(200);
        }
        return true;
    }

    private static void rooted(String password) throws Exception {
        server.root().privilege().setPassword(password.toCharArray());
        act(server.root()::refresh);
        waitFor("root is on", () -> server.root().isElevated(), 10_000);
    }

    /** Many windows, and the line cut under all of them: what was read stays, and each says why nothing newer comes. */
    private static void screens(String... names) throws Exception {
        Map<String, javafx.stage.Stage> open = new LinkedHashMap<>();
        open.put("tasks", tasks);
        for (String name : names) {
            act(() -> server.openScreen(name));
            waitFor("the window of " + name, () -> another(open.values()) != null, 25_000);
            javafx.stage.Stage stage = fx(() -> another(open.values()));
            open.put(name, stage);
            act(() -> {
                stage.setMaximized(false);
                stage.setWidth(1365);
                stage.setHeight(767);
            });
        }
        Map<String, Set<String>> before = new LinkedHashMap<>();
        for (Map.Entry<String, javafx.stage.Stage> one : open.entrySet()) {
            before.put(one.getKey(), settled(one.getValue()));
            check(one.getKey() + " has everything read", !unread(one.getValue()));
            shot(one.getValue(), "whole-" + one.getKey());
        }
        between.refuse(true);
        between.cut();
        long cut = System.nanoTime();
        for (javafx.stage.Stage stage : open.values()) {
            again(stage);
        }
        for (Map.Entry<String, javafx.stage.Stage> one : open.entrySet()) {
            waitFor(one.getKey() + " says that it was not read", () -> unread(one.getValue()), 40_000);
        }
        note("all of them after " + (System.nanoTime() - cut) / 1_000_000 + " ms");
        for (Map.Entry<String, javafx.stage.Stage> one : open.entrySet()) {
            Set<String> now = settled(one.getValue());
            List<String> gone = before.get(one.getKey()).stream().filter(word -> !now.contains(word)).toList();
            check(one.getKey() + " keeps what it showed", gone.size() * 3 <= before.get(one.getKey()).size());
            note("not there any more: " + gone);
            shot(one.getValue(), "unread-" + one.getKey());
        }
        between.refuse(false);
        waitFor("the line comes back under them", () -> server.line().up() && !lost(), 15_000);
        for (Map.Entry<String, javafx.stage.Stage> one : open.entrySet()) {
            // Nothing is clicked: looked at, a window reads what it could not.
            act(() -> com.kubo.ui.Front.give(one.getValue()));
            waitFor(one.getKey() + " is read again by itself", () -> !unread(one.getValue()), 60_000);
            settled(one.getValue());
            shot(one.getValue(), "again-" + one.getKey());
            if (one.getValue() != tasks) {
                act(one.getValue()::close);
            }
        }
    }

    /** Whether a window says that something of it was not read. The network's is in English in every language. */
    private static boolean unread(javafx.stage.Stage stage) {
        List<String> said = List.of(texts(root(stage)).split(" \\| "));
        // In French the word under what was not read is the one of the button every screen has.
        long again = said.stream().filter(t("read again")::equals).count() - (t("read again").equals(t("re-read")) ? 1 : 0);
        return said.stream().anyMatch(one -> one.contains(t("not read")) || one.contains("not read")) || again > 0
                || !FilesDriver.unread(root(stage)).isEmpty();
    }

    /** A window that is none of these. */
    private static javafx.stage.Stage another(Collection<javafx.stage.Stage> known) {
        return javafx.stage.Window.getWindows().stream().filter(one -> one instanceof javafx.stage.Stage stage && stage.isShowing()
                && stage != main && !known.contains(stage)).map(one -> (javafx.stage.Stage) one).findFirst().orElse(null);
    }

    /** Asks a screen to read its server again, with its own button when it has one. */
    private static void again(javafx.stage.Stage stage) throws Exception {
        // While a screen reads on its own the button waits: so does this.
        for (int tries = 0; tries < 40 && fx(() -> find(root(stage), "FilesView")) == null; tries++) {
            for (String word : List.of(t("re-read"), "re-read", t("read again"))) {
                if (fx(() -> button(root(stage), word)) != null) {
                    press(root(stage), word);
                    return;
                }
            }
            Thread.sleep(200);
        }
        // The files have no button for it, but a key.
        act(() -> javafx.event.Event.fireEvent(find(root(stage), "FilesView"), new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.F5, false, false, false, false)));
    }

    /** What a window says once it says nothing new: its words, without the times of the day. */
    private static Set<String> settled(javafx.stage.Stage stage) throws Exception {
        Set<String> last = Set.of();
        int same = 0;
        // A screen whose words go on changing is taken as it is after a while; one that reads is waited for longer.
        long since = System.currentTimeMillis();
        while (same < 3) {
            Set<String> now = new LinkedHashSet<>(Arrays.asList(fx(() -> texts(root(stage))).split(" \\| ")));
            now.removeIf(word -> word.isBlank() || word.matches(".*\\d\\d:\\d\\d.*"));
            boolean reads = now.contains(t("reading")) || now.contains(t("reading how they went"));
            same = now.equals(last) && now.size() > 12 && !reads ? same + 1 : 0;
            last = now;
            if (System.currentTimeMillis() - since > (reads ? 120_000 : 25_000)) {
                break;
            }
            Thread.sleep(600);
        }
        return last;
    }

    /** The server itself goes and comes back: its SSH server first refuses, then answers. */
    private static void serverStartedAgain() throws Exception {
        DataLab.must(60, "docker", "restart", "-t", "3", part.server());
        waitFor("a server started again is found again by itself", () -> server.line().up()
                && connection.isConnected() && !lost(), 60_000);
        CommandEntry there = connection.exec("cat /etc/hostname");
        check("and answers", there.output().strip().equals("shop-1"));
    }

    /** Another server answers at the same address: nothing is sent to it. */
    private static void another() throws Exception {
        DataLab.must(60, "docker", "exec", part.server(), "sh", "-c",
                "rm -f /etc/ssh/ssh_host_* && ssh-keygen -A >/dev/null && systemctl restart ssh");
        between.cut();
        waitFor("another server in its place is refused", () -> server.line().stage() == Stage.LOST, 15_000);
        waitFor("the main window says why", () -> lost() && texts(root(main)).contains(t("its host key changed")), 3_000);
        check("and so does the other", mark(tasks).contains(t("connection lost")));
        Thread.sleep(600);
        shot(main, "other-main");
        shot(tasks, "other-tasks");
        check("nothing is sent to it", !connection.exec("echo secret").ran());
        press(root(main), t("back to connection"));
        waitFor("leaving goes back to the connection page", ENDED::get, 10_000);
        waitFor("and closes what was open", () -> !tasks.isShowing(), 5_000);
    }

    /** A real machine started again: its line is cut, nobody answers for a while, then it is there, and says since when. */
    private static void startsAgain(String password) throws Exception {
        String card = connection.exec("cat /sys/class/net/$(ip route show default | awk '{print $5; exit}')/address").output()
                .strip();
        CommandEntry asked = connection.exec("echo '" + password + "' | sudo -S -p '' systemctl reboot; echo asked", null,
                Duration.ofSeconds(20));
        String checked = checked();
        note("asked to start again: " + (asked.output() + asked.error()).strip());
        waitFor("its line is cut", () -> !server.line().up() && server.line().stage() != Stage.QUIET, 60_000);
        waitFor("the main window says so", LineOnServer::lost, 30_000);
        shot(main, "machine-away");
        // This computer gives its machines another address at each start: the way there is found, Kubo's part is the rest.
        Thread.ofVirtual().start(() -> {
            while (!server.line().up()) {
                InetAddress there = whereIs(card);
                if (there != null) {
                    between.lead(there);
                }
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException ended) {
                    return;
                }
            }
        });
        waitFor("it is found again by itself", () -> server.line().up() && !lost(), 180_000);
        waitFor("with the time it started", () -> texts(root(main)).contains(words("the machine restarted at {0}")), 20_000);
        Thread.sleep(500);
        shot(main, "machine-back");
        waitFor("and its board is read", () -> !reading() && silences() == 0, 90_000);
        waitFor("again by itself, once what starts with it has started", () -> !checked().equals(checked) && !reading()
                && silences() == 0, 150_000);
        shot(main, "machine-settled");
    }

    /** The address of a machine of this computer, by its network card; null while no SSH server answers there. */
    private static InetAddress whereIs(String card) {
        try {
            for (String line : DataLab.run(10, "arp", "-a").lines().toList()) {
                String[] said = line.strip().split("\\s+");
                if (said.length < 2 || !said[1].replace('-', ':').equalsIgnoreCase(card)) {
                    continue;
                }
                try (Socket knock = new Socket()) {
                    knock.connect(new InetSocketAddress(said[0], 22), 800);
                    return InetAddress.getByName(said[0]);
                } catch (IOException nobody) {
                    // An address it had before.
                }
            }
        } catch (Exception e) {
            note("arp: " + e.getMessage());
        }
        return null;
    }

    // What is shown

    /** The words of a sentence, without what changes in it. */
    private static String words(String sentence) {
        return words(sentence, 0);
    }

    /** Those after so many of the things that change. */
    private static String words(String sentence, int after) {
        return Words.t(sentence, "|", "|").split("\\|", -1)[after].strip();
    }

    /** What the bar of a window says of the line; empty when it says nothing. */
    private static String mark(javafx.stage.Stage stage) {
        return find(root(stage), "LineMark") instanceof javafx.scene.Parent mark ? texts(mark) : "";
    }

    private static boolean lost() {
        return find(root(main), "LostView") != null;
    }

    private static boolean pressable(String text) {
        return pressable(main, text);
    }

    private static boolean pressable(javafx.stage.Stage stage, String text) {
        javafx.scene.control.Button there = button(root(stage), text);
        return there != null && !there.isDisabled() && there.isVisible();
    }

    /** The page that holds what was read of the server, whether it or the tiles are in front. */
    private static ServerPage health() {
        javafx.scene.Node view = find(root(main), "ScopeView");
        return view == null ? null : (ServerPage) of(view, "page");
    }

    @SuppressWarnings("unchecked")
    private static boolean reading() {
        ServerPage view = health();
        return view == null || (boolean) of(view, "running")
                || ((Map<String, Boolean>) of(view, "reading")).containsValue(true);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<Finding>> found() {
        ServerPage view = health();
        return view == null ? Map.of() : Map.copyOf((Map<String, List<Finding>>) of(view, "found"));
    }

    /** What the board says of when it was read. */
    private static String checked() {
        return ((javafx.scene.control.Label) of(of(health(), "stateTile"), "tag")).getText();
    }

    private static long silences() {
        return found().values().stream().flatMap(List::stream).filter(one -> one.severity() == Finding.Severity.SILENT).count();
    }

    private static Object of(Object owner, String field) {
        try {
            return fieldOf(owner, field);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The first thing the SSH server says, through a port of this computer. */
    private static String greeting(Tunnel tunnel) throws IOException {
        try (Socket here = new Socket(InetAddress.getLoopbackAddress(), tunnel.localPort())) {
            here.setSoTimeout(12_000);
            return new String(here.getInputStream().readNBytes(7), StandardCharsets.UTF_8);
        }
    }
}
