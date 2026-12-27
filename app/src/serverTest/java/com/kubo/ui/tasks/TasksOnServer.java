package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.field;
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

import com.kubo.KuboApp;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * The tasks screen itself, on a throwaway server where cron and systemd really run them: read without root then with
 * it, set right, run now, stopped, added, held back, given other hours, deleted, with cron itself stopped and with a
 * journal that takes nothing. What the screen says is compared with what the server has.
 *
 * <p>Run with {@code gradlew tasksTest}, which needs Docker and a screen. Pictures and result.txt in
 * build/reports/tasks-test.
 */
public final class TasksOnServer {

    private static final String LIST = "Agenda";
    private static final String PICTURE = "TaskPicture";
    private static final String RUNS = "RunsStrip";
    private static final String HOURS = "WhenMap";
    private static final String COMMAND = "/opt/shop/backup.sh";
    private static final String PATH = "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";

    private static final String IMAGE = "kubo-tasks-test";
    private static final int PORT = 2326;

    /** What is tried apart from the rest, on a server of its own, so that all of it is over sooner. */
    private enum Part {
        LINES, RUNS, CRON;

        String server() {
            return "kubo-tasks-" + name().toLowerCase(Locale.ROOT);
        }

        int port() {
            return PORT + ordinal();
        }
    }

    private static Part part;

    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static SshConnection connection;
    private static CommandService commands;
    private static RootSession rights;
    private static Stage stage;

    private TasksOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[1]);
        if (args.length < 3) {
            image(folder);
            Runtime.getRuntime().halt(ScreenDriver.together(TasksOnServer.class, Part.values(), args[0], args[1]));
        }
        part = Part.valueOf(args[2]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            start();
            admin = reach();
            note(sudo(Files.readString(folder.resolve("tasks.sh"))).strip());
            open();
            switch (part) {
                case LINES -> {
                    withoutRoot();
                    withRoot();
                    addsOne();
                    setsRight();
                    ranByCron();
                    changes();
                }
                case RUNS -> {
                    withRoot();
                    runs();
                    timers();
                    small();
                }
                case CRON -> {
                    withRoot();
                    writtenMeanwhile();
                    cronStopped();
                    nothingKept();
                }
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
            }
        }
        note(part + ": " + ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    // What is tried

    private static void open() throws Exception {
        connection = reach();
        commands = new CommandService();
        rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        Server server = fx(() -> Servers.direct(connection));
        act(() -> TasksWindow.open(connection, commands, rights, null));
        waitFor("the window", () -> Servers.window(server, "tasks") != null, 10_000);
        stage = Servers.window(server, "tasks");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        waitFor("the tasks are read", () -> scope() != null && !report().cron().isEmpty(), 25_000);
        waitFor("and what the server says of them", () -> report().found().read(), 20_000);
    }

    /** What a simple account sees: its own crontab and the files anybody may read, not how they went. */
    private static void withoutRoot() throws Exception {
        check("how they went is not said to be known", list().contains(t("how they went: needs root")));
        check("what never runs comes first", list().indexOf("vacuum.sh") >= 0 && list().indexOf("vacuum.sh")
                < list().indexOf("stock"));
        check("a file with a dot in its name", trouble("vacuum.sh") == Trouble.Kind.FILE_NAME);
        check("a file without an end", trouble("vacuum.sh --carts") == Trouble.Kind.FILE_END);
        check("a program cron does not see, inside the script", trouble("weekly report") == Trouble.Kind.CALLS);
        check("a script written on Windows", trouble("sitemap") == Trouble.Kind.WINDOWS);
        check("a script of a folder left out", trouble("cron.daily") == Trouble.Kind.SCRIPTS);
        check("the crontab of root is not there, and nothing says it is empty", task("database backup") == null);
        check("the clock is the one of the server", report().zone().getId().equals("Asia/Tokyo"));
        pressDrawn(root(stage), LIST, "weekly report");
        waitFor("why, in the words of the line", () -> picture().contains(t("line {0}: cron does not see {1}", 3, "node")), 5_000);
        shot(stage, "01-simple-account");
    }

    private static void withRoot() throws Exception {
        pressDrawn(root(stage), LIST, t("read as root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        act(() -> ScreenDriver.password(root(stage)).setText(DataLab.PASSWORD));
        press(root(stage), t("go ahead as root"));
        waitFor("the crontab of root is read", () -> task("database backup") != null && task("mail to the shops") != null, 20_000);
        waitFor("nothing is closed any more", () -> report().found().read() && !report().found().closed(), 20_000);
        check("a task that never ran is not said to have missed anything", trouble("database backup") == null);
        pressDrawn(root(stage), LIST, "database backup");
        waitFor("where it saves", () -> picture().stream().anyMatch(words -> words.contains("shop-")), 5_000);
        shot(stage, "02-as-root");
    }

    /** A new task, tried before it is written, that cron runs for real while the rest is checked. */
    private static void addsOne() throws Exception {
        press(root(stage), t("new task"));
        waitFor("the card", () -> field(root(stage), COMMAND) != null, 5_000);
        shot(stage, "03-new-task");
        act(() -> field(root(stage), COMMAND).setText("node /srv/shop/digest.js"));
        waitFor("what cron does not see is said before it is written", () -> texts(root(stage)).contains(
                t("cron does not see {0}", "node")), 15_000);
        String whole = t("write {0}", "/usr/local/bin/node");
        check("with the way to say it", button(root(stage), whole) != null);
        press(root(stage), t("try it now"));
        waitFor("tried as cron would run it, it fails", () -> texts(root(stage)).contains(t("command not found")), 15_000);
        shot(stage, "04-not-seen");
        press(root(stage), whole);
        check("the whole path is written", field(root(stage), COMMAND).getText().equals("/usr/local/bin/node /srv/shop/digest.js"));
        waitFor("nothing against it any more", () -> !texts(root(stage)).contains(t("cron does not see {0}", "node")), 15_000);
        Thread.sleep(1_200);
        press(root(stage), t("try it now"));
        waitFor("it ends well", () -> texts(root(stage)).contains(t("ended well")), 15_000);
        check("what it wrote is on the card", tried().contains("digest sent to 48 customers"));
        act(() -> field(root(stage), "digest.js").setText("customer digest"));
        pressDrawn(root(stage), HOURS, "1 min");
        shot(stage, "05-tried");
        last(t("add"));
        waitFor("it is in the list, and picked", () -> task("customer digest") != null && drawn(root(stage), PICTURE).size() > 3
                && texts(root(stage)).contains("customer digest"), 20_000);
        check("the card is put away", find(root(stage), "TaskCard") == null);
        String line = line("customer digest");
        check("in the crontab, every minute, its results kept", line.startsWith("* * * * * systemd-cat -t cron-customer-digest "));
        check("the lines that were there are untouched", crontab().contains("*/20 * * * * /opt/shop/stock.sh >> /home/deploy/stock.log 2>&1")
                && crontab().contains("# weekly report\n0 7 * * 1 /opt/shop/report.sh\n"));
        quiet();
    }

    /** Each cure does on the server what its words say. */
    private static void setsRight() throws Exception {
        cure("vacuum.sh", Trouble.Kind.FILE_NAME, t("rename it"));
        check("renamed", sudo("ls /etc/cron.d").lines().toList().contains("vacuum"));
        cure("vacuum.sh --carts", Trouble.Kind.FILE_END, t("end its last line"));
        check("its last line has an end", sudo("tail -c 1 /etc/cron.d/carts | od -An -c").strip().equals("\\n"));
        cure("cron.daily", Trouble.Kind.SCRIPTS, t("let them run"));
        check("run-parts takes it", sudo("run-parts --test /etc/cron.daily").contains("/etc/cron.daily/clean-carts\n"));
        cure("sitemap", Trouble.Kind.WINDOWS, t("end its lines for linux"));
        check("what is left of it is said next", trouble("sitemap") == Trouble.Kind.NOT_EXECUTABLE);
        cure("sitemap", Trouble.Kind.NOT_EXECUTABLE, t("let it be run"));
        check("it runs by itself", account("/opt/shop/sitemap.sh").strip().equals("sitemap written"));

        pressDrawn(root(stage), LIST, "weekly report");
        pressDrawn(root(stage), PICTURE, t("show it the folder"));
        waitFor("it asks first, with the line", () -> find(root(stage), "ConfirmCard") != null && texts(root(stage)).contains(
                PATH), 5_000);
        shot(stage, "06-show-the-folder");
        press(root(stage), t("add the folder"));
        waitFor("cron sees it", () -> trouble("weekly report") == null, 20_000);
        check("the line is above its task", crontab().indexOf(PATH) >= 0
                && crontab().indexOf("PATH=") < crontab().indexOf("/opt/shop/report.sh"));
        quiet();
        shot(stage, "07-nothing-wrong");
        press(root(stage), t("run now"));
        waitFor("the report finds its program now", () -> lastRun("weekly report") != null
                && lastRun("weekly report").result() == Run.Result.OK, 25_000);
        waitFor("to its last line", () -> log().contains("digest sent to 48 customers"), 10_000);
        quiet();
    }

    private static void cure(String title, Trouble.Kind kind, String words) throws Exception {
        pressDrawn(root(stage), LIST, title);
        check(title + ": " + words, trouble(title) == kind);
        pressDrawn(root(stage), PICTURE, words);
        waitFor("set right", () -> task(title) != null && trouble(title) != kind, 20_000);
        quiet();
    }

    private static void runs() throws Exception {
        pressDrawn(root(stage), LIST, "database backup");
        check("run now says its hours do not change", over(root(stage), t("run now"), "08a-run-now").contains(
                t("runs once now, its schedule does not change")));
        press(root(stage), t("run now"));
        waitFor("it ran, and how it ended is known", () -> lastRun("database backup") != null
                && lastRun("database backup").result() == Run.Result.OK, 25_000);
        String saved = "/srv/backups/shop-" + account("date +%F").strip() + ".sql.gz";
        waitFor("what it wrote", () -> log().contains("saved " + saved), 10_000);
        check("the file is on the server, named after the day over there", sudo("ls -l " + saved).contains("root root"));
        waitFor("and beside its drawer", () -> picture().stream().anyMatch(words -> words.contains(TaskWords.bytes(size(saved)))),
                10_000);
        quiet();
        shot(stage, "08-ran");

        pressDrawn(root(stage), LIST, "mail to the shops");
        press(root(stage), t("run now"));
        waitFor("it failed", () -> lastRun("mail to the shops") != null && lastRun("mail to the shops").result() == Run.Result.FAILED,
                25_000);
        waitFor("why, on its line in the list", () -> list().contains("no mail server answers"), 10_000);
        check("with its code", lastRun("mail to the shops").code() == 3);
        check("it comes among what is to look at", texts(root(stage)).contains(t("to look at")));
        quiet();
        shot(stage, "09-failed");
    }

    private static void timers() throws Exception {
        pressDrawn(root(stage), LIST, "shop-index");
        press(root(stage), t("run now"));
        waitFor("it runs", () -> task("shop-index").state() == Task.State.RUNNING, 20_000);
        waitFor("what it writes comes as it does", () -> log().contains("products 3000"), 20_000);
        waitFor("and can be stopped", () -> button(root(stage), t("stop")) != null, 10_000);
        shot(stage, "10-running");
        check("a stop says so", over(root(stage), t("stop"), "10a-stop").contains(t("cut where it is, until its next hour")));
        press(root(stage), t("stop"));
        waitFor("stopped", () -> task("shop-index").state() != Task.State.RUNNING, 20_000);
        check("said so, and not that it failed or went well", lastRun("shop-index").result() == Run.Result.STOPPED);
        check("on the server too", !sudo("systemctl is-active shop-index.service || true").strip().equals("active"));
        quiet();

        press(root(stage), t("other hours"));
        waitFor("the card of its hours", () -> find(root(stage), HOURS) != null, 5_000);
        check("with nothing to write but its hours", field(root(stage), COMMAND) == null);
        pressDrawn(root(stage), HOURS, "6");
        shot(stage, "11-other-hours");
        last(t("save"));
        waitFor("read again at its new hour", () -> find(root(stage), "TaskCard") == null
                && task("shop-index").schedule().expression().equals("0 6 * * *"), 20_000);
        check("on the server too, in a file of its own", calendar().contains("*-*-* 06:00:00")
                && sudo("cat /etc/systemd/system/shop-index.timer").contains("OnCalendar=*-*-* 04:00:00"));
        quiet();
        press(root(stage), t("other hours"));
        waitFor("the way back", () -> button(root(stage), t("its own hours again")) != null, 5_000);
        press(root(stage), t("its own hours again"));
        waitFor("its own hour again", () -> find(root(stage), "TaskCard") == null
                && task("shop-index").schedule().expression().equals("0 4 * * *"), 20_000);
        check("nothing is left behind", calendar().contains("*-*-* 04:00:00") && !calendar().contains("06:00:00")
                && sudo("ls -d /etc/systemd/system/shop-index.timer.d 2>&1 || true").contains("No such file"));
        quiet();

        press(root(stage), t("pause"));
        waitFor("a timer held back", () -> task("shop-index").off(), 20_000);
        check("on the server too, now and at boot", sudo("systemctl is-active shop-index.timer; systemctl is-enabled shop-index.timer")
                .lines().toList().equals(List.of("inactive", "disabled")));
        quiet();
        press(root(stage), t("resume"));
        waitFor("and taken up again", () -> !task("shop-index").off() && task("shop-index").next() != null, 20_000);
        check("counted at its hour", sudo("systemctl is-active shop-index.timer").strip().equals("active"));
        quiet();
    }

    /** Cron itself has run the new task by now, and it kept what it wrote. */
    private static void ranByCron() throws Exception {
        pressDrawn(root(stage), LIST, "customer digest");
        waitFor("cron ran it", () -> {
            Task digest = task("customer digest");
            return digest != null && digest.last() != null && digest.last().result() == Run.Result.OK;
        }, 90_000);
        waitFor("what it wrote is read", () -> log().contains("digest sent to 48 customers"), 15_000);
        check("each run has a bar, one a minute", task("customer digest").runs().stream().filter(Run::ran).count() >= 1);
        check("cron says so too", sudo("journalctl -q --no-pager -t CRON 2>/dev/null | grep -c 'cron-customer-digest'").strip().matches("[1-9]\\d*"));
        shot(stage, "12-ran-by-cron");
    }

    private static void changes() throws Exception {
        check("a pause says which run is left out", over(root(stage), t("pause"), "13a-pause").contains(
                t("not started until it is resumed")));
        press(root(stage), t("pause"));
        waitFor("held back", () -> task("customer digest").off(), 20_000);
        check("its line is still there, and cron does not read it", line("customer digest").startsWith("#kubo-off * * * * * "));
        quiet();
        shot(stage, "13-paused");
        press(root(stage), t("resume"));
        waitFor("taken up again", () -> !task("customer digest").off(), 20_000);
        check("its line as it was", line("customer digest").startsWith("* * * * * systemd-cat "));
        quiet();

        press(root(stage), t("change"));
        waitFor("its card, as it is", () -> field(root(stage), COMMAND) != null && field(root(stage), COMMAND).getText()
                .equals("/usr/local/bin/node /srv/shop/digest.js"), 5_000);
        pressDrawn(root(stage), HOURS, Words.context("every", "day"));
        pressDrawn(root(stage), HOURS, "5");
        pressDrawn(root(stage), HOURS, TaskWords.day(1).substring(0, 3));
        click(t("never two at once"));
        press(root(stage), t("show the line"));
        shot(stage, "14-change");
        last(t("save"));
        waitFor("at its new hour", () -> find(root(stage), "TaskCard") == null
                && task("customer digest").schedule().expression().equals("0 5 * * 1"), 20_000);
        String line = line("customer digest");
        check("on the server too, one at a time", line.startsWith("0 5 * * 1 systemd-cat ") && line.contains("flock -n"));
        check("the drawing says when", picture().contains(TaskWords.when(task("customer digest").schedule())));
        quiet();
        press(root(stage), t("run now"));
        waitFor("it still runs, written that way", () -> lastRun("customer digest").result() == Run.Result.OK
                && lastRun("customer digest").at().isAfter(report().now().minusSeconds(30)), 25_000);
        quiet();

        press(root(stage), t("delete"));
        waitFor("it asks first", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        shot(stage, "15-delete");
        last(t("delete"));
        waitFor("gone", () -> task("customer digest") == null, 20_000);
        check("from the server too, with its name", !crontab().contains("digest"));
        check("and nothing else", crontab().contains("/opt/shop/report.sh") && crontab().contains("/opt/shop/stock.sh")
                && crontab().contains("/opt/shop/sitemap.sh"));
        quiet();
        stopsATrial("15a-tried-and-stopped", true);
    }

    /** Somebody changes the same crontab in a terminal: nothing of theirs is lost. */
    private static void writtenMeanwhile() throws Exception {
        pressDrawn(root(stage), LIST, "stock");
        account("(crontab -l; echo '0 1 * * * /opt/shop/stock.sh --night') | crontab -");
        press(root(stage), t("pause"));
        waitFor("it is refused, and why", () -> texts(root(stage)).contains(t("{0} has changed since it was read",
                t("the crontab of {0}", "deploy"))), 15_000);
        shot(stage, "16-changed-meanwhile");
        waitFor("what was written meanwhile is read", () -> report().cron().stream().anyMatch(job -> job.command().contains("--night")),
                20_000);
        check("nothing was lost", crontab().contains("--night") && line("stock").startsWith("*/20 * * * * "));
        press(root(stage), t("pause"));
        waitFor("the second time it is done", () -> task("stock").off(), 20_000);
        check("with both", crontab().contains("--night") && line("stock").startsWith("#kubo-off "));
        quiet();
        press(root(stage), t("resume"));
        waitFor("and undone", () -> !task("stock").off(), 20_000);
        quiet();
    }

    private static void cronStopped() throws Exception {
        sudo("systemctl stop cron");
        press(root(stage), t("re-read"));
        waitFor("cron is stopped, said once", () -> list().stream().filter(t("cron is stopped")::equals).count() == 1, 20_000);
        waitFor("and none of its lines will run", () -> task("database backup").state() == Task.State.NEVER, 5_000);
        shot(stage, "17-cron-stopped");
        pressDrawn(root(stage), LIST, t("start it"));
        waitFor("it runs", () -> report().host().daemon() == TasksReport.Daemon.RUNNING, 30_000);
        check("on the server too", sudo("systemctl is-active cron").strip().equals("active"));
        quiet();
    }

    /** The small card over another screen reads and acts as the screen does. */
    private static void small() throws Exception {
        Stage small = fx(() -> {
            Stage made = new Stage();
            StackPane around = new StackPane();
            around.getStyleClass().add("scope-view");
            around.getChildren().add(TasksMini.open(connection, commands, rights, "database backup", made::close));
            Scene scene = new Scene(around, 1200, 720, Color.web("#050508"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            made.setScene(scene);
            made.show();
            return made;
        });
        waitFor("the small card, on the one asked for", () -> drawn(root(small), LIST).contains("database backup")
                && drawn(root(small), PICTURE).contains("backup.sh"), 25_000);
        long before = Long.parseLong(sudo("journalctl -q --no-pager -o cat -t cron-database-backup 2>/dev/null | grep -c '^saved '").strip());
        waitFor("what can be done", () -> button(root(small), t("run now")) != null, 20_000);
        press(root(small), t("run now"));
        waitFor("run from there", () -> {
            try {
                return Long.parseLong(sudo("journalctl -q --no-pager -o cat -t cron-database-backup 2>/dev/null | grep -c '^saved '")
                        .strip()) > before;
            } catch (NumberFormatException notYet) {
                return false;
            }
        }, 20_000);
        Thread.sleep(1_500);
        shot(small, "18-small-card");
        act(small::close);
    }

    /** Without a journal to give it to, a task run from here is listened to. */
    private static void nothingKept() throws Exception {
        sudo("sed -i 's/\\r$//' /opt/shop/sitemap.sh; chmod 755 /opt/shop/sitemap.sh; mv /usr/bin/systemd-cat /root/");
        press(root(stage), t("re-read"));
        waitFor("nothing can be kept", () -> !report().host().keeps() && report().found().read(), 20_000);
        pressDrawn(root(stage), LIST, "sitemap");
        press(root(stage), t("run now"));
        waitFor("it is listened to", () -> log().contains("sitemap written"), 20_000);
        waitFor("to its end, a run like the others", () -> drawn(root(stage), RUNS).contains(t("ended well"))
                && task("sitemap").state() == Task.State.OK, 10_000);
        quiet();
        check("what it wrote stays there", log().equals("sitemap written"));
        shot(stage, "19-listened-to");
        quiet();
        listensToOneThatLasts();
        stopsATrial("20-tried-here", false);
        sudo("mv /root/systemd-cat /usr/bin/");
    }

    /** While it goes on the rest of the screen is in use, and it is stopped like on any other server. */
    private static void listensToOneThatLasts() throws Exception {
        account("(crontab -l; printf '# search index\\n0 2 * * * /opt/shop/index.sh\\n') | crontab -");
        press(root(stage), t("re-read"));
        waitFor("one that lasts", () -> task("search index") != null, 20_000);
        quiet();
        pressDrawn(root(stage), LIST, "search index");
        press(root(stage), t("run now"));
        waitFor("what it writes comes as it does", () -> log().contains("products 2000"), 20_000);
        check("it runs, and can be stopped", task("search index").state() == Task.State.RUNNING && button(root(stage), t("stop")) != null
                && list().contains("search index") && !drawn(root(stage), RUNS).contains(t("never said it ended")));
        pressDrawn(root(stage), LIST, "sitemap");
        waitFor("another one shows what it wrote itself", () -> log().equals("sitemap written"), 5_000);
        check("and can be run meanwhile", button(root(stage), t("run now")) != null && !button(root(stage), t("run now")).isDisabled());
        pressDrawn(root(stage), LIST, "search index");
        waitFor("nothing of the first is lost", () -> log().contains("products 2000") && log().contains("products 3000"), 20_000);
        shot(stage, "19a-goes-on");
        press(root(stage), t("stop"));
        waitFor("stopped, said so", () -> lastRun("search index").result() == Run.Result.STOPPED, 20_000);
        check("on the server too", account("pgrep -f shop/[i]ndex.sh || echo none").strip().equals("none"));
        check("with what it had written", log().contains("products 3000") && log().lines().allMatch(line -> line.startsWith("products ")));
        quiet();
        shot(stage, "19b-stopped");
    }

    /** A trial that would last is stopped from the card, and everything it started with it. */
    private static void stopsATrial(String name, boolean keeps) throws Exception {
        press(root(stage), t("new task"));
        waitFor("the card", () -> field(root(stage), COMMAND) != null, 5_000);
        check("keeping is offered only where it can be", texts(root(stage)).contains(t("keep its results")) == keeps);
        act(() -> field(root(stage), COMMAND).setText("/opt/shop/index.sh"));
        waitFor("read", () -> texts(root(stage)).contains(t("found on the server")), 15_000);
        press(root(stage), t("try it now"));
        waitFor("what it writes comes as it does", () -> tried().contains("products 2000"), 20_000);
        press(root(stage), t("stop"));
        check("asked once", button(root(stage), t("stop")) == null && texts(root(stage)).contains(t("stopping")));
        waitFor("stopped, said so", () -> texts(root(stage)).contains(Words.context("task", "stopped") + "  ·  "), 15_000);
        check("nothing around it is shown", tried().lines().allMatch(line -> line.startsWith("products ")));
        waitFor("on the server too", () -> account("pgrep -f shop/[i]ndex.sh || echo none").strip().equals("none"), 5_000);
        shot(stage, name);
        press(root(stage), t("cancel"));
    }

    // The screen

    private static TasksScope scope() {
        return stage == null ? null : (TasksScope) find(root(stage), "TasksScope");
    }

    private static Object screen(String field) {
        try {
            return fieldOf(scope(), field);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static TasksReport report() {
        return (TasksReport) screen("report");
    }

    @SuppressWarnings("unchecked")
    private static Task task(String title) {
        return ((List<Task>) screen("tasks")).stream().filter(task -> task.title().equals(title)).findFirst().orElse(null);
    }

    private static Trouble.Kind trouble(String title) {
        Task task = task(title);
        return task == null || task.trouble() == null ? null : task.trouble().kind();
    }

    private static Run lastRun(String title) {
        Task task = task(title);
        return task == null ? null : task.last();
    }

    private static List<String> list() {
        return onScreen(LIST);
    }

    private static List<String> picture() {
        return onScreen(PICTURE);
    }

    private static List<String> onScreen(String drawing) {
        try {
            return fx(() -> drawn(root(stage), drawing));
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    private static String log() {
        return said(screen("lines"));
    }

    /** What the trial of the card wrote. */
    private static String tried() {
        try {
            return said(fieldOf(fieldOf(find(root(stage), "TaskCard"), "output"), "entries"));
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    @SuppressWarnings("unchecked")
    private static String said(Object lines) {
        return ((List<JournalEntry>) lines).stream().map(JournalEntry::message).collect(Collectors.joining("\n"));
    }

    /** Waits for what was asked for to be over, and for its answer to have been read. */
    private static void quiet() throws Exception {
        long until = System.currentTimeMillis() + 30_000;
        while (fx(() -> screen("doing") != null || screen("told") != null || (boolean) screen("reading"))
                && System.currentTimeMillis() < until) {
            Thread.sleep(200);
        }
    }

    /** Presses the last button that says this: the one of the card, over the page. */
    private static void last(String words) throws Exception {
        act(() -> {
            List<Button> found = all(root(stage)).stream().filter(node -> node instanceof Button button && shown(button)
                    && words.equals(button.getText()) && !button.isDisabled()).map(Button.class::cast).toList();
            found.get(found.size() - 1).fire();
        });
    }

    /** Clicks on a tile by its words. */
    private static void click(String words) throws Exception {
        act(() -> {
            Node label = all(root(stage)).stream().filter(node -> node instanceof Label one && shown(one) && words.equals(one.getText()))
                    .findFirst().orElseThrow();
            Event.fireEvent(label, new MouseEvent(MouseEvent.MOUSE_CLICKED, 2, 2, 2, 2, MouseButton.PRIMARY, 1, false, false, false,
                    false, true, false, false, false, false, true, null));
        });
    }

    // What the server says

    private static String crontab() {
        return account("crontab -l");
    }

    /** The line under this name in the crontab of the account. */
    private static String line(String title) {
        List<String> lines = crontab().lines().toList();
        int name = lines.indexOf("# " + title);
        return name < 0 || name + 1 >= lines.size() ? "" : lines.get(name + 1);
    }

    private static String calendar() {
        return sudo("systemctl show -p TimersCalendar shop-index.timer");
    }

    private static long size(String path) {
        return Long.parseLong(sudo("stat -c %s " + path).strip());
    }

    private static String account(String command) {
        return admin.exec(command, null, Duration.ofMinutes(1)).output();
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(1)).output();
    }

    private static void image(Path folder) throws Exception {
        if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
    }

    /** A container on this computer's Docker, which starts with systemd. */
    private static void start() throws Exception {
        DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
        DataLab.must(60, "docker", "run", "-d", "--name", part.server(), "--hostname", "shop-1", "--privileged", "--cgroupns=private",
                "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + part.port() + ":22", IMAGE);
    }

    /** Signs in as soon as the server answers. */
    private static SshConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                return SshConnection.open(new SshTarget("deploy", "127.0.0.1", part.port()),
                        new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
                Thread.sleep(500);
            }
        }
    }
}
