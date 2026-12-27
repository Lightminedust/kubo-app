package com.kubo.ui.logs;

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
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.SaveCard;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.scope.ServerDeck;
import com.kubo.vault.SealedFile;
import com.kubo.vault.Vault;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * The history of a throwaway server: what is done on it appears by itself, told in words; older sessions sealed on this computer are
 * found by the day, by a word and by what was touched; what is picked is written to a file; old sessions are let go of; and a year of
 * them does not slow the window down.
 *
 * <p>Run with {@code gradlew logsTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/logs-test.
 */
public final class LogsOnServer {

    private static final String IMAGE = "kubo-services-test";
    private static final String SERVER = "kubo-logs-test";
    private static final int PORT = 2371;

    private static Stage main;
    private static Stage logs;
    private static Server server;

    private LogsOnServer() {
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
            beforeItOpens();
            open();
            itIsTold();
            onePicked();
            several();
            theDaysBefore();
            everywhere();
            written();
            letGo();
            aYear();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (logs != null || main != null) {
                shot(logs != null ? logs : main, "99-broke");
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

    /** As long as the key is not read, the window says so, and goes on by itself once it is. */
    private static void beforeItOpens() throws Exception {
        LogsView early = fx(() -> {
            LogsView view = new LogsView(() -> null, () -> t("not recorded: {0}", t("no machine id")), () -> null, null);
            new Scene(view, 1365, 732);
            view.start();
            view.applyCss();
            view.layout();
            return view;
        });
        check("why nothing is kept is said where it would be", fx(() -> early.story().dids().isEmpty()
                && texts(early).contains(t("not recorded: {0}", t("no machine id")))));
        act(early::shutdown);
    }

    private static void open() throws Exception {
        SshConnection connection = reach();
        main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 767, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> { });
            window.setContent(deck);
            stage.show();
            deck.start(connection);
            return stage;
        });
        server = Servers.first();
        waitFor("the session opens", () -> button(root(main), "logs") != null && !button(root(main), "logs").isDisabled(), 30_000);
        press(root(main), "logs");
        waitFor("the window of the logs opens", () -> (logs = window()) != null, 5_000);
        act(() -> {
            logs.setMaximized(false);
            logs.setWidth(1365);
            logs.setHeight(767);
        });
        waitFor("it follows the session that runs", () -> days().contains(t("now")), 15_000);
        shot(logs, "01-opens");
    }

    private static Stage window() {
        return (Stage) Window.getWindows().stream().filter(one -> one instanceof Stage stage && stage != main && stage.isShowing()
                && find(root(stage), "LogsView") != null).findFirst().orElse(null);
    }

    private static RemoteRunner as(Origin origin) {
        return new RemoteRunner(server.connection(), server.commands(), server.root(), origin);
    }

    /** What is done on the server is there a moment later, in words; what is only read stays folded. */
    private static void itIsTold() throws Exception {
        Duration most = Duration.ofSeconds(20);
        as(Origin.FILES).run("mkdir -p -- '/tmp/shop'", most);
        as(Origin.FILES).run("ls -la /tmp", most);
        as(Origin.FILES).run("df -h", most);
        as(Origin.SERVICES).run("systemctl --no-ask-password restart cron.service", most);
        as(Origin.FILES).run("rm -rf -- '/tmp/shop'", most);
        waitFor("what was done is told in words, by itself", () -> has(story(), word("create"), "/tmp/shop", word("restart"), "cron.service",
                word("delete")), 6_000);
        waitFor("what was only read is folded in one line", () -> folded() != null, 3_000);
        check("why the one that failed did is under it", story().stream().anyMatch(one -> one.toLowerCase().contains("cron.service")
                && one.length() > 20) || story().stream().anyMatch(one -> one.contains("authentication")));
        check("it is first in what there is to know", fx(() -> drawn(root(logs), "LogsSide")).contains(Words.context("logs", "failed")));
        List<String> all = story();
        check("the latest is on top", all.indexOf(word("delete")) < all.indexOf(word("create")));
        shot(logs, "02-told");
        double at = scrolled();
        act(() -> view().story().scrollForPreview(120));
        double down = scrolled();
        as(Origin.FILES).run("mkdir -p -- '/tmp/shop-2'", most);
        if (down > at) {
            waitFor("what one reads stays in place when more comes", () -> scrolled() > down, 6_000);
        }
        act(() -> view().story().scrollForPreview(0));
        waitFor("and the new one is on top of it", () -> story().contains("/tmp/shop-2"), 6_000);
    }

    /** A line of folded readings: two were asked for, and one of the window behind may fall between them. */
    private static String folded() {
        return story().stream().filter(one -> one.equals(LogsWords.readings(2)) || one.equals(LogsWords.readings(3))
                || one.equals(LogsWords.readings(4))).findFirst().orElse(null);
    }

    /** Everything about one of them, in place, and a way back. */
    private static void onePicked() throws Exception {
        pressDrawn(root(logs), "LogsStory", "cron.service");
        waitFor("the one picked is told whole", () -> has(side(), t("the command"), t("copy"))
                && String.join("", side()).replace(" ", "").contains("systemctl--no-ask-passwordrestartcron.service"), 3_000);
        check("with how it ended", has(side(), Words.context("logs", "ended")));
        shot(logs, "03-one");
        press(root(logs), "\u2039 " + t("back"));
        waitFor("the way back leads to the whole", () -> side().contains(t("asked by")) && !side().contains(t("the command")), 3_000);
        pressDrawn(root(logs), "LogsStory", folded());
        waitFor("the readings unfold", () -> story().stream().anyMatch(one -> one.matches("\u00d7\\d+")), 3_000);
        pressDrawn(root(logs), "LogsSide", ScreenDriver.fx(() -> LogsWords.name("SERVICES")));
        waitFor("a screen alone", () -> story().contains("cron.service") && !story().contains("/tmp/shop"), 3_000);
        pressDrawn(root(logs), "LogsSide", t("everything"));
        waitFor("then all of them again", () -> story().contains("/tmp/shop"), 3_000);
        String failures = story().stream().filter(one -> one.equals(LogsWords.failures(1)) || one.equals(LogsWords.failures(2))).findFirst()
                .orElseThrow();
        pressDrawn(root(logs), "LogsStory", failures);
        waitFor("only what failed", () -> story().contains("cron.service") && !story().contains("/tmp/shop-2"), 3_000);
        pressDrawn(root(logs), "LogsStory", failures);
        waitFor("and the rest again", () -> story().contains("/tmp/shop-2"), 3_000);
        press(root(logs), t("each once"));
        waitFor("each command once, by screen", () -> story().stream()
                .anyMatch(one -> one.contains(t("{0} in all, {1} different", 3, 3).substring(1, 6))), 3_000);
        shot(logs, "04-each-once");
        press(root(logs), t("in order"));
        waitFor("in order again", () -> folded() != null || story().stream().anyMatch(one -> one.matches("\u00d7\\d+")), 3_000);
    }

    private static void several() throws Exception {
        act(() -> view().tickForPreview(0, 3));
        waitFor("several are taken together", () -> has(side(), t("copy the commands"), t("copy what was done"), t("export")), 3_000);
        shot(logs, "05-several");
        pressDrawn(root(logs), "LogsSide", t("let go"));
        waitFor("and let go", () -> !side().contains(t("copy the commands")), 3_000);
    }

    /** Older sessions, sealed the way Kubo seals them. */
    private static void theDaysBefore() throws Exception {
        Instant now = Instant.now();
        seal(now.minus(3, ChronoUnit.DAYS), 40, "systemctl reload nginx.service", "docker restart shop-api");
        seal(now.minus(40, ChronoUnit.DAYS), 12, "systemctl restart nginx.service", "apt-get install -y -- redis-tools");
        press(root(logs), t("read again"));
        waitFor("the sessions of other days are there", () -> texts(root(logs)).contains(t("{0} sessions", 3)), 5_000);
        press(root(logs), "\u2039 " + t("day before"));
        waitFor("one goes to the day before that has something", () -> has(story(), "nginx.service", "shop-api") && !story().contains("/tmp/shop"),
                5_000);
        shot(logs, "06-a-day-before");
        press(root(logs), "\u2039 " + t("day before"));
        waitFor("then to the one of last month", () -> has(story(), "nginx.service", "redis-tools"), 5_000);
        check("the month turned with it", days().contains(LogsWords.month(java.time.YearMonth.from(com.kubo.logs.LogBook.day(now.minus(40,
                ChronoUnit.DAYS))))));
        press(root(logs), t("today"));
        waitFor("and back to today", () -> story().contains("/tmp/shop-2"), 5_000);
    }

    /** A word, then a thing, through every session. */
    private static void everywhere() throws Exception {
        TextField search = fx(() -> (TextField) fieldOf(view(), "search"));
        act(() -> search.setText("nginx"));
        waitFor("a word is looked for in every session", () -> title(t("in {0} sessions", 2)) || title(t("in {0} sessions", 3)), 5_000);
        check("what was asked by hand or done, never a guess", fx(() -> view().story().dids().size()) == 2);
        shot(logs, "07-found");
        pressDrawn(root(logs), "LogsStory", "nginx.service");
        waitFor("one of them has the other time beside it", () -> has(side(), t("the other times")), 3_000);
        String back = "\u2039 " + t("back");
        act(() -> button(root(logs), back).fire());
        waitFor("back to the day that was open", () -> story().contains("/tmp/shop-2") && search.getText().isEmpty(), 5_000);
        act(() -> search.setText("nothing-like-this"));
        waitFor("found nowhere is said", () -> story().contains(t("found nowhere")), 5_000);
        act(() -> button(root(logs), back).fire());
        waitFor("and left again", () -> story().contains("/tmp/shop-2"), 5_000);
        act(() -> view().story().scrollForPreview(0));
    }

    /** Written to be read and to be run again, and what is written is what was done. */
    private static void written() throws Exception {
        press(root(logs), t("export"));
        waitFor("the export asks what and how", () -> find(root(logs), "ExportSheet") != null, 3_000);
        shot(logs, "08-export");
        ExportSheet sheet = (ExportSheet) find(root(logs), "ExportSheet");
        String page = fx(() -> sheet.madeForTest("md"));
        String script = fx(() -> sheet.madeForTest("sh"));
        check("the report has the deeds and their commands", page.contains("cron.service") && page.contains("`rm -rf -- '/tmp/shop'`"));
        check("the script keeps the order", script.indexOf("mkdir -p -- '/tmp/shop'") >= 0
                && script.indexOf("mkdir -p -- '/tmp/shop'") < script.indexOf("rm -rf -- '/tmp/shop'"));
        check("what failed does nothing in it", script.lines().anyMatch(one -> one.startsWith("# systemctl --no-ask-password restart cron.service")));
        SshConnection admin = reach();
        String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        String ran = admin.exec("echo " + encoded
                + " | base64 -d > /tmp/again.sh; rm -rf /tmp/shop-2; sh -n /tmp/again.sh && sh /tmp/again.sh; echo exit $?; ls -d /tmp/shop*",
                null, Duration.ofSeconds(30)).output();
        check("it runs again on the server: " + ran.strip().replace('\n', ' '), ran.contains("exit 0") && ran.contains("/tmp/shop-2"));
        admin.close();
        Path file = Path.of(System.getProperty("user.home"), "logs.md");
        act(() -> view().showOverlay(new SaveCard(t("the logs"), file, to -> Files.writeString(to, page), Executors.newSingleThreadExecutor(),
                () -> view().hideOverlay())));
        waitFor("the file is written and said to be", () -> texts(root(logs)).contains(t("written, {0}", "").strip().split(",")[0])
                && Files.exists(file), 5_000);
        shot(logs, "09-written");
        press(root(logs), t("close"));
    }

    private static void letGo() throws Exception {
        pressDrawn(root(logs), "LogsDays", t("sort out"));
        waitFor("which ones are let go of is asked", () -> find(root(logs), "TidySheet") != null, 3_000);
        press(root(logs), t("older than a month"));
        shot(logs, "10-tidy");
        press(root(logs), t("delete 1 session"));
        waitFor("the old one is gone", () -> texts(root(logs)).contains(t("{0} sessions", 2)) && find(root(logs), "TidySheet") == null, 5_000);
        check("its file too", sealed() == 2);
        pressDrawn(root(logs), "LogsDays", t("sort out"));
        waitFor("asked again", () -> find(root(logs), "TidySheet") != null, 3_000);
        press(root(logs), Words.context("session", "all of them"));
        press(root(logs), t("delete 1 session"));
        waitFor("the one that runs always stays", () -> texts(root(logs)).contains(t("1 session")) && find(root(logs), "TidySheet") == null, 5_000);
        check("with its file", sealed() == 1);
        as(Origin.FILES).run("mkdir -p -- '/tmp/shop-3'", Duration.ofSeconds(20));
        waitFor("and goes on", () -> story().contains("/tmp/shop-3"), 6_000);
    }

    /** A year of sessions, one of them of twenty thousand commands: the window never holds still for long. */
    private static void aYear() throws Exception {
        Instant now = Instant.now();
        for (int i = 1; i <= 240; i++) {
            seal(now.minus(i * 36L, ChronoUnit.HOURS), 250, "systemctl reload nginx.service", "docker restart shop-" + i % 7);
        }
        seal(now.minus(26, ChronoUnit.HOURS), 20_000, "systemctl reload nginx.service", "docker restart shop-api");
        long[] worst = {0};
        long[] last = {System.nanoTime()};
        javafx.animation.AnimationTimer beat = new javafx.animation.AnimationTimer() {
            @Override
            public void handle(long moment) {
                worst[0] = Math.max(worst[0], (moment - last[0]) / 1_000_000);
                last[0] = moment;
            }
        };
        act(() -> {
            last[0] = System.nanoTime();
            beat.start();
        });
        long from = System.currentTimeMillis();
        press(root(logs), t("read again"));
        waitFor("two hundred and forty-two sessions are listed", () -> texts(root(logs)).contains(t("{0} sessions", 242)), 10_000);
        note("listed after " + (System.currentTimeMillis() - from) + " ms");
        waitFor("then read behind the window", () -> days().stream().anyMatch(one -> one.contains(t("{0} kept", "").strip())), 60_000);
        note("read after " + (System.currentTimeMillis() - from) + " ms, longest stop " + worst[0] + " ms");
        shot(logs, "11-a-year");
        worst[0] = 0;
        from = System.currentTimeMillis();
        press(root(logs), "\u2039 " + t("day before"));
        waitFor("the day of twenty thousand commands opens", () -> title(LogsWords.day(com.kubo.logs.LogBook.day(now.minus(26, ChronoUnit.HOURS)))),
                10_000);
        note("opened after " + (System.currentTimeMillis() - from) + " ms, longest stop " + worst[0] + " ms");
        shot(logs, "12-twenty-thousand");
        worst[0] = 0;
        from = System.currentTimeMillis();
        TextField search = fx(() -> (TextField) fieldOf(view(), "search"));
        act(() -> search.setText("shop-3"));
        waitFor("a word through all of it", () -> fx2(() -> view().story().dids().size()) > 20 && title("shop-3"), 10_000);
        note("found after " + (System.currentTimeMillis() - from) + " ms, longest stop " + worst[0] + " ms");
        check("the window never held still for half a second", worst[0] < 500);
        shot(logs, "13-found-in-a-year");
        act(beat::stop);
    }

    // What the window holds

    private static LogsView view() {
        return (LogsView) find(root(logs), "LogsView");
    }

    private static List<String> story() {
        return words("LogsStory");
    }

    private static List<String> side() {
        return words("LogsSide");
    }

    private static List<String> days() {
        return words("LogsDays");
    }

    private static List<String> words(String drawing) {
        return fx2(() -> logs == null ? List.<String>of() : drawn(root(logs), drawing));
    }

    private static <T> T fx2(java.util.concurrent.Callable<T> call) {
        try {
            return Platform.isFxApplicationThread() ? call.call() : fx(call);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean has(List<String> words, String... wanted) {
        return words.containsAll(List.of(wanted));
    }

    private static String word(String verb) {
        return Words.context("deed", verb);
    }

    /** Whether the edge of the tiles says it. */
    private static boolean title(String words) {
        return fx2(() -> texts(root(logs)).contains(words));
    }

    private static double scrolled() {
        return fx2(() -> view().story().scrolled());
    }

    @SuppressWarnings("unchecked")
    private static Vault vault() throws Exception {
        return ((Supplier<Vault>) fieldOf(view(), "vault")).get();
    }

    private static long sealed() throws Exception {
        try (java.util.stream.Stream<Path> files = Files.list(vault().directory())) {
            return files.filter(one -> one.toString().endsWith(".klog")).count();
        }
    }

    /** One session of that day: the two deeds, and between them as many readings as asked. */
    private static void seal(Instant start, int commands, String first, String second) throws Exception {
        Vault vault = vault();
        Path file = vault.directory().resolve(java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 16) + ".klog");
        try (SealedFile.Writer writer = SealedFile.Writer.create(file, vault)) {
            writer.append(("{\"target\":\"deploy@127.0.0.1:" + PORT + "\",\"startedAt\":\"" + start + "\"}").getBytes(StandardCharsets.UTF_8));
            for (int i = 0; i < commands; i++) {
                String command = i == 3 ? first : i == commands / 2 ? second : i % 90 == 89 ? "mkdir -p -- '/srv/shop/" + i + "'"
                        : "cat /proc/loadavg";
                boolean asks = command.startsWith("cat");
                writer.append(("{\"at\":\"" + start.plusMillis(i * 900L) + "\",\"origin\":\""
                        + (asks ? "MONITOR" : command.startsWith("docker") ? "DOCKER"
                        : command.startsWith("mkdir") ? "FILES" : "SERVICES") + "\",\"typed\":false,\"command\":\"" + command + "\",\"asRoot\":"
                        + (i == 3)
                        + ",\"exitCode\":0,\"durationMs\":" + (20 + i % 60) + ",\"outputBytes\":30,\"errorBytes\":0}")
                        .getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static SshConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget("deploy", "127.0.0.1", PORT),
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
