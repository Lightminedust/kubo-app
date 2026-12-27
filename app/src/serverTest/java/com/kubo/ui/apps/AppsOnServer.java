package com.kubo.ui.apps;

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
import static com.kubo.ui.files.ScreenDriver.staysOver;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.health.HealthService;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboCard;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * The apps screen itself, on a throwaway server whose applications PM2 and supervisor really keep running: read without
 * root then with it, started at boot, scaled, saved, lost and found again, started new, deleted, the server restarted on
 * the way, and PM2 itself installed. What the screen says is compared with what the server has.
 *
 * <p>Run with {@code gradlew appsTest}, which needs Docker and a screen, or on a virtual machine with
 * {@code -Pvm=user@host -PvmPassword=...}. Pictures and result.txt in build/reports/apps-test.
 */
public final class AppsOnServer {

    private static final String LIST = "AppsList";
    private static final String PICTURE = "AppPicture";
    private static final String CORES = "CoresMap";

    /** The server, and what only whoever has it at hand can do. */
    private interface Place {

        SshConnection open() throws Exception;

        String password();

        /** Restarts it, and comes back once it answers again. */
        void restart() throws Exception;

        void leave();
    }

    private static Place place;
    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static SshConnection connection;
    private static CommandService commands;
    private static RootSession rights;
    private static Stage stage;

    private AppsOnServer() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        Path folder = Path.of(args[1]);
        boolean machine = args.length > 3 && !args[2].isBlank();
        try {
            place = machine ? new Machine(args[2], args[3]) : new Container(folder);
            admin = place.open();
            note(sudo(Files.readString(folder.resolve("apps.sh"))).strip());
            open();
            withoutRoot();
            roads();
            startsAtBoot();
            processes();
            saves();
            restarts(machine);
            findsAgain();
            fallsAgain();
            startsNew();
            startsFromNpm();
            supervisor();
            small();
            staysDown();
            installs();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (place != null && !Boolean.getBoolean("kubo.keepServers")) {
                place.leave();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    // What is tried

    private static void open() throws Exception {
        connection = place.open();
        commands = new CommandService();
        rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        Server server = fx(() -> Servers.direct(connection));
        act(() -> AppsWindow.open(connection, commands, rights, null));
        waitFor("the window", () -> Servers.window(server, "apps") != null, 10_000);
        stage = Servers.window(server, "apps");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        waitFor("the applications are read", () -> scope() != null && !report().apps().isEmpty(), 25_000);
        waitFor("and what happened to them", () -> screen("lives") != Lives.NONE, 15_000);
    }

    /** What a simple account sees: its PM2, and that supervisor wants root. */
    private static void withoutRoot() throws Exception {
        List<String> list = list();
        check("the one that crashed comes first", list.contains("shop-worker") && list.indexOf("shop-worker")
                < list.indexOf("shop-api"));
        check("with what it ended on", list.stream().anyMatch(words -> words.contains(t("exit code {0}", 1))));
        check("the one that is stopped comes last", list.indexOf("shop-old") > list.indexOf("shop-mailer"));
        check("the bottom line names the one that crashed", texts(root(stage)).contains(" shop-worker |"));
        check("the clock of the server is said when it is not the one here", texts(root(stage)).contains(t("server clock {0}",
                "")) != account("date +%z").strip().equals(DateTimeFormatter.ofPattern("xx").format(OffsetDateTime.now())));
        check("pm2 gave up on it", picture().contains(t("{0} gave up", "pm2")));
        waitFor("what it wrote is shown", () -> log().contains("Cannot find module"), 10_000);
        check("supervisor is not said to run nothing", list.contains(t("needs root")) && app("shop-queue") == null);
        pressDrawn(root(stage), LIST, "shop-api");
        // A recent ss says which service holds a port to any account; an older one only says it to root.
        boolean said = account("ss -tlneH").contains("cgroup:");
        waitFor("what it calls has a name without root only when the server gives it to anybody", () -> picture().contains("6379")
                && picture().contains(said ? "redis-server" : t("needs root")), 20_000);
        Thread.sleep(1_500);
        shot(stage, "01-simple-account");

        pressDrawn(root(stage), LIST, t("read as root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        act(() -> ScreenDriver.password(root(stage)).setText(place.password()));
        press(root(stage), t("go ahead as root"));
        waitFor("supervisor's programs are read", () -> app("shop-queue") != null, 20_000);
        check("each as it is", app("shop-queue").state() == App.State.UP && app("shop-report").state() == App.State.FAILED
                && app("shop-seasonal").state() == App.State.STOPPED);
    }

    /** Who comes to an application, what it calls, and the log of each of its processes. */
    private static void roads() throws Exception {
        pressDrawn(root(stage), LIST, "shop-api");
        waitFor("who comes to it", () -> picture().contains("nginx"), 30_000);
        check("by the name people type", picture().contains("shop.example.com"));
        check("on its port", picture().contains("3000"));
        waitFor("what it calls", () -> picture().contains("redis-server"), 5_000);
        check("each of its processes", picture().containsAll(List.of("#0", "#1", "#2")));
        shot(stage, "02-cluster");
        check("a restart says it cuts", over(root(stage), t("restart"), "02a-restart").contains(
                t("no answer on {0} while it restarts", ":3000")));
        check("a reload that it goes on answering", over(root(stage), t("reload"), "02b-reload").contains(
                t("answers throughout, a call under way may be cut")));
        check("a stop, that it would not even come back with the server", over(root(stage), t("stop"), "02c-stop").contains(
                t("no answer on {0}, even after the server restarts", ":3000")));
        check("what a button says stays while the screen is read again", staysOver(root(stage), t("restart"), () -> {
            again();
            return null;
        }));
        pressDrawn(root(stage), PICTURE, "#1");
        waitFor("the log of one of them", () -> log().contains("process 1 listening"), 10_000);
        check("and of no other", !log().contains("process 0 listening"));

        pressDrawn(root(stage), LIST, "shop-admin");
        // A container is behind the computer it runs on, as a server at home is behind its router.
        waitFor("the one anybody reaches", () -> picture().contains("3080") && (picture().contains(t("internet"))
                || picture().contains(t("local network"))), 5_000);
        check("it fell once", picture().contains(com.kubo.i18n.Words.context("app", "fell")));
        check("and would not come back", picture().contains(t("does not come back")));
        shot(stage, "03-open-to-everybody");
    }

    /** PM2 is made to start with the server, from the application that would not come back. */
    private static void startsAtBoot() throws Exception {
        check("pm2 is not at boot", report().stopsAtBoot() && list().contains(t("not at boot")));
        pressDrawn(root(stage), PICTURE, t("start pm2 at boot"));
        waitFor("pm2 is at boot", () -> report().startsAtBoot(), 60_000);
        check("on the server too", account("systemctl is-enabled pm2-" + user()).strip().equals("enabled"));
        waitFor("the application comes back", () -> picture().contains(com.kubo.i18n.Words.context("app", "comes back")), 10_000);
        check("because the list was saved with it", saved("shop-admin") == 1 && report().listed());
        check("and it can be turned off again", list().contains(t("at boot")) && list().contains(t("turn off")));
        quiet();
    }

    private static void processes() throws Exception {
        int many = many();
        scale(many, "04-more-processes");
        check("as many on the server", running("shop-api") == many);
        check("as many saved, nothing else was waiting", saved("shop-api") == many);
        shot(stage, "05-applied");

        // Something else is waiting to be saved: the list is left as it is.
        account("cd /srv/shop && pm2 start queue.js --name shop-extra");
        again();
        waitFor("one started elsewhere is found", () -> app("shop-extra") != null, 15_000);
        scale(2, "06-fewer-processes");
        check("two on the server, the newest", running("shop-api") == 2);
        check("the saved list was not touched", saved("shop-api") == many && saved("shop-extra") == 0);
        Silence restarted = during(t("restart"));
        Silence reloaded = during(t("reload"));
        check("nobody is answered while it restarts, as its button says", restarted.longest() > 200);
        check("a reload answers throughout, but for the call under way with each process, as its button says",
                reloaded.longest() < 200 && reloaded.lost() <= 2);
        check("a stop says it is back with the server", over(root(stage), t("stop"), "06a-stop").contains(
                t("no answer on {0} until the server restarts", ":3000")));
    }

    /** How many calls had no answer, and for how many milliseconds nobody had one. */
    private record Silence(int lost, int longest) {
    }

    /**
     * What the application leaves without an answer while a button does what it does. The calls do not wait for each other:
     * one left hanging would hide those that come after it.
     */
    private static Silence during(String button) throws Exception {
        CompletableFuture<String> calls = CompletableFuture.supplyAsync(() -> account("node /srv/shop/calls.js"));
        Thread.sleep(700);
        press(root(stage), button);
        String[] said = calls.get().strip().split(" ");
        Silence silence = new Silence(Integer.parseInt(said[0]), Integer.parseInt(said[1]));
        note(button + ": " + silence.lost() + " calls of 400 lost, nobody answered for " + silence.longest() + " ms");
        quiet();
        return silence;
    }

    /** How many the application is given: five, or four on two cores, where the card goes no further. */
    private static int many() {
        return Math.min(5, Math.max(4, 2 * report().cores()));
    }

    private static void saves() throws Exception {
        waitFor("as many as were saved would come back", () -> picture().contains(t("comes back with {0}",
                AppWords.processes(many()))), 10_000);
        shot(stage, "07-not-saved");
        pressDrawn(root(stage), PICTURE, t("save the list"));
        waitFor("the list is saved", () -> report().listed(), 20_000);
        check("as it is", saved("shop-api") == 2 && saved("shop-extra") == 1);
        check("nothing more to save", button(root(stage), t("save the list")) == null);
        quiet();
    }

    /** The server is restarted, and what was saved is found again. */
    private static void restarts(boolean machine) throws Exception {
        SshConnection before = connection;
        act(() -> AppsWindow.closeShared(before));
        close(before);
        close(admin);
        place.restart();
        admin = place.open();
        long until = System.currentTimeMillis() + 60_000;
        while (running("shop-api") < 2 && System.currentTimeMillis() < until) {
            Thread.sleep(700);
        }
        open();
        rights.privilege().setPassword(place.password().toCharArray());
        act(rights::refresh);
        waitFor("supervisor's programs too", () -> app("shop-queue") != null, 20_000);
        check("the same applications", report().apps().size() == 9 && report().dropped().isEmpty());
        check("as many processes", app("shop-api").processes().size() == 2 && app("shop-api").online() == 2);
        check("the stopped one stays stopped", app("shop-old").state() == App.State.STOPPED);
        pressDrawn(root(stage), LIST, "shop-api");
        // A container is told when the computer under it started, not itself.
        String word = machine ? t("server restarted") : t("{0} restarted", "pm2");
        waitFor("its life says why it started again", () -> picture().contains(word), 10_000);
        waitFor("who comes to it", () -> picture().contains("nginx"), 30_000);
        shot(stage, "08-server-restarted");
    }

    /** Saved and not running: started again, or taken out of the list. */
    private static void findsAgain() throws Exception {
        String delete = "pm2 delete shop-mailer shop-extra";
        account(delete);
        again();
        waitFor("what is saved and does not run is named", () -> list().contains(t("saved, not running"))
                && list().contains("shop-mailer") && list().contains("shop-extra"), 15_000);
        shot(stage, "09-saved-not-running");
        pressDrawn(root(stage), LIST, t("start"));
        waitFor("started again", () -> app("shop-mailer") != null && app("shop-extra") != null, 30_000);
        check("on the server too", running("shop-mailer") == 1 && running("shop-extra") == 1);
        quiet();
        account(delete);
        again();
        waitFor("lost again", () -> list().contains(t("saved, not running")), 15_000);
        pressDrawn(root(stage), LIST, t("forget"));
        waitFor("it asks first", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        shot(stage, "10-forget");
        press(root(stage), t("forget"));
        waitFor("forgotten", () -> !list().contains(t("saved, not running")), 20_000);
        check("the list has the others", saved("shop-mailer") == 0 && saved("shop-extra") == 0 && saved("shop-api") == 2);
        quiet();
    }

    /** It holds two seconds each time: PM2 starts it again for ever, and says it runs. */
    private static void fallsAgain() throws Exception {
        account("echo 'setTimeout(() => { console.error(\"no database\"); process.exit(1); }, 2000);' > /srv/shop/loop.js; "
                + "pm2 start /srv/shop/loop.js --name shop-loop");
        waitFor("one that never holds is said to fall again and again", () -> list().contains(t("falls again and again")), 60_000);
        check("before those that run", list().indexOf("shop-loop") < list().indexOf("shop-api"));
        pressDrawn(root(stage), LIST, "shop-loop");
        waitFor("with what it writes as it falls", () -> log().contains("no database"), 10_000);
        shot(stage, "10a-falls-again");
        check("the health of the server says so too", new HealthService(connection, commands, rights).run("apps").stream()
                .anyMatch(one -> one.title().equals(t("1 app falls again and again")) && one.detail().equals("shop-loop")));
        account("pm2 delete shop-loop");
        waitFor("and not once it is gone", () -> app("shop-loop") == null && !list().contains(t("falls again and again")), 20_000);
        quiet();
    }

    private static void startsNew() throws Exception {
        press(root(stage), t("new app"));
        waitFor("the card", () -> field(root(stage), "/srv/api/server.js") != null, 5_000);
        pressDrawn(root(stage), CORES, t("one more"));
        check("the cores are chosen before anything is typed", cores().contains(AppWords.processes(2)));
        act(() -> field(root(stage), "/srv/api/server.js").setText("/srv/shop/apy.js"));
        waitFor("a script that is not there is said", () -> texts(root(stage)).contains(t("not found on the server")), 10_000);
        shot(stage, "11a-not-there");
        last(t("start"));
        waitFor("and is not started", () -> ScreenDriver.saidProblem(root(stage)), 15_000);
        check("nothing was sent", app("apy") == null && running("apy") == 0);
        act(() -> {
            field(root(stage), "/srv/api/server.js").setText("/srv/shop/api.js");
            field(root(stage), "api").setText("shop-new");
            field(root(stage), "3000").setText("3000");
        });
        check("the port is taken, and by whom", texts(root(stage)).contains(t("{0} is on it already", "shop-api")));
        act(() -> field(root(stage), "3000").setText("3100"));
        check("as many as were chosen, whatever was typed since", cores().contains(AppWords.processes(2)));
        waitFor("it is there", () -> !texts(root(stage)).contains(t("not found on the server")), 10_000);
        shot(stage, "11-new-app");
        last(t("start"));
        waitFor("it runs", () -> app("shop-new") != null && app("shop-new").online() == 2, 40_000);
        check("on the server too, and saved", running("shop-new") == 2 && saved("shop-new") == 2);
        check("on its port", account("curl -s http://127.0.0.1:3100/").strip().equals("api"));
        pressDrawn(root(stage), LIST, "shop-new");
        waitFor("nobody is said to come to it", () -> picture().contains("3100"), 30_000);
        quiet();
        shot(stage, "12-started");
        press(root(stage), t("delete"));
        waitFor("it asks first", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        last(t("delete"));
        waitFor("gone", () -> app("shop-new") == null, 30_000);
        check("from the server too", running("shop-new") == 0);
        quiet();
        // It is still in the saved list, which is said rather than hidden.
        waitFor("still saved", () -> list().contains(t("saved, not running")), 10_000);
        account("pm2 save --force");
        again();
        waitFor("not any more", () -> !list().contains(t("saved, not running")), 15_000);
    }

    /** What npm start runs is started on several cores when it is only node, and by npm when it is more. */
    private static void startsFromNpm() throws Exception {
        press(root(stage), t("new app"));
        waitFor("the card", () -> field(root(stage), "3000") != null, 5_000);
        npm(true, "/srv/shop/front");
        waitFor("what npm start runs is said", () -> texts(root(stage)).contains(t("runs {0}", "sh run.sh")), 10_000);
        check("one process only, and why", cores().contains(com.kubo.apps.AppCommands.npmAlone())
                && cores().contains(AppWords.processes(1)));
        shot(stage, "12a-npm-one");
        npm(true, "/srv/shop/site");
        waitFor("this one only runs node", () -> texts(root(stage)).contains("node dist/main"), 10_000);
        pressDrawn(root(stage), CORES, t("one more"));
        act(() -> {
            field(root(stage), "api").setText("shop-site");
            field(root(stage), "3000").setText("3200");
        });
        shot(stage, "12b-npm-several");
        last(t("start"));
        waitFor("both of its processes run", () -> app("shop-site") != null && app("shop-site").online() == 2, 40_000);
        check("they share the port, from its folder, with its variables", account("curl -s http://127.0.0.1:3200/").strip()
                .equals("production /srv/shop/site"));
        check("the card is put away", find(root(stage), "NewAppCard") == null);
        quiet();

        press(root(stage), t("new app"));
        waitFor("the card again", () -> field(root(stage), "3000") != null, 5_000);
        npm(false, "/srv/shop/site/dist/main.js");
        act(() -> field(root(stage), "api").setText("shop-site"));
        waitFor("run from the folder of its project", () -> command().contains("cd '/srv/shop/site' &&"), 10_000);
        check("a name that is taken is said", texts(root(stage)).contains(t("already in use")));
        last(t("start"));
        waitFor("what pm2 refuses is said on the card", () -> ScreenDriver.saidProblem(root(stage)), 30_000);
        shot(stage, "12c-refused");
        check("the card stays, with what was typed", field(root(stage), "/srv/api/server.js").getText()
                .equals("/srv/shop/site/dist/main.js"));

        npm(false, "/srv/shop/clean.py");
        act(() -> {
            field(root(stage), "api").setText("shop-clean");
            field(root(stage), "3000").setText("3300");
        });
        waitFor("one process for a port, in another language", () -> cores().contains(com.kubo.apps.AppCommands.alone(3300)),
                10_000);
        act(() -> field(root(stage), "3000").setText(""));
        pressDrawn(root(stage), CORES, t("one more"));
        last(t("start"));
        waitFor("several without one", () -> app("shop-clean") != null && app("shop-clean").online() == 2, 40_000);
        quiet();
        account("pm2 delete shop-site shop-clean; pm2 save --force");
        again();
        waitFor("both gone", () -> app("shop-site") == null && app("shop-clean") == null, 20_000);
        waitFor("and from the list", () -> !list().contains(t("saved, not running")), 15_000);
        quiet();
    }

    /** Fills the card with what it runs. */
    private static void npm(boolean start, String where) throws Exception {
        act(() -> {
            KuboCard.Choice<Boolean> kinds = (KuboCard.Choice<Boolean>) card("kinds");
            if (kinds.chosen() != start) {
                kinds.pick(start, true);
            }
            ((KuboCard.Field) card("path")).input().setText(where);
        });
    }

    private static Object card(String field) {
        try {
            return fieldOf(find(root(stage), "NewAppCard"), field);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The command the card would send. */
    private static String command() {
        return ((javafx.scene.control.Label) card("command")).getText();
    }

    /** The words of the drawing of the cores. */
    private static List<String> cores() {
        return onScreen(CORES);
    }

    private static void supervisor() throws Exception {
        pressDrawn(root(stage), LIST, "shop-seasonal");
        waitFor("one supervisor does not start by itself", () -> picture().contains(t("stays stopped")), 5_000);
        press(root(stage), t("start"));
        waitFor("started", () -> app("shop-seasonal").state() == App.State.UP, 20_000);
        check("on the server too", sudo("supervisorctl status shop-seasonal || true").contains("RUNNING"));
        check("and stopped again after a restart", picture().contains(t("comes back stopped")));
        quiet();
        shot(stage, "13-supervisor");
        press(root(stage), t("stop"));
        waitFor("stopped", () -> app("shop-seasonal").state() == App.State.STOPPED, 20_000);
        quiet();
    }

    /** The small card over another screen reads and acts as the screen does. */
    private static void small() throws Exception {
        Stage small = fx(() -> {
            Stage made = new Stage();
            StackPane around = new StackPane();
            around.getStyleClass().add("scope-view");
            around.getChildren().add(AppsMini.open(connection, commands, rights, "shop-api", null, made::close));
            Scene scene = new Scene(around, 1200, 720, Color.web("#050508"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            made.setScene(scene);
            made.show();
            return made;
        });
        waitFor("the small card, on the one asked for", () -> drawn(root(small), PICTURE).contains("shop-api"), 20_000);
        waitFor("who comes to it", () -> drawn(root(small), PICTURE).contains("nginx"), 30_000);
        shot(small, "14-small-card");
        pressDrawn(root(small), LIST, "shop-old");
        press(root(small), t("start"));
        waitFor("started from there", () -> drawn(root(small), PICTURE).contains(t("online"))
                || drawn(root(small), PICTURE).contains(t("processor")), 20_000);
        check("on the server too", running("shop-old") == 1);
        press(root(small), t("output"));
        waitFor("what it wrote", () -> find(root(small), "LogList") != null, 10_000);
        Thread.sleep(800);
        shot(small, "15-small-card-log");
        act(small::close);
        account("pm2 stop shop-old");
    }

    private static void staysDown() throws Exception {
        again();
        pressDrawn(root(stage), LIST, t("turn off"));
        waitFor("it asks first", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        press(root(stage), t("turn off"));
        waitFor("pm2 is not at boot any more", () -> report().stopsAtBoot(), 60_000);
        check("on the server too", !account("systemctl is-enabled pm2-" + user() + " 2>/dev/null").strip().equals("enabled"));
        check("the applications still run", running("shop-api") == 2);
        quiet();
    }

    /** Neither PM2 nor supervisor: PM2 is a click away. */
    private static void installs() throws Exception {
        sudo("runuser -l " + user() + " -c 'pm2 kill'; npm uninstall -g pm2; systemctl stop supervisor;"
                + " mv \"$(command -v supervisorctl)\" /root/supervisorctl.off");
        check("pm2 is not there", !account("command -v pm2 || echo NONE").contains("/pm2"));
        again();
        String install = t("install {0}", "pm2");
        waitFor("the screen offers it", () -> button(root(stage), install) != null, 20_000);
        shot(stage, "16-nothing");
        press(root(stage), install);
        waitFor("it says so at once", () -> texts(root(stage)).contains(t("installing {0}", "pm2")), 2_000);
        waitFor("pm2 is there", () -> report().pm2(), 240_000);
        check("on the server too", account("command -v pm2").contains("/pm2"));
        // What was saved before is still in the account's folder.
        waitFor("and its saved list was found", () -> list().contains(t("saved, not running")), 15_000);
        shot(stage, "17-installed");
    }

    // The screen

    private static AppsScope scope() {
        return (AppsScope) find(root(stage), "AppsScope");
    }

    private static Object screen(String field) {
        try {
            return fieldOf(scope(), field);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static AppsReport report() {
        return (AppsReport) screen("report");
    }

    private static App app(String name) {
        return report().apps().stream().filter(app -> app.name().equals(name)).findFirst().orElse(null);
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

    @SuppressWarnings("unchecked")
    private static String log() {
        return ((List<JournalEntry>) screen("logEntries")).stream().map(JournalEntry::toString).collect(Collectors.joining("\n"));
    }

    private static void again() throws Exception {
        press(root(stage), t("re-read"));
    }

    /** Waits for what was asked for to be over, and for its answer to have been read. */
    private static void quiet() throws Exception {
        long until = System.currentTimeMillis() + 30_000;
        while (fx(() -> screen("doing") != null || screen("told") != null) && System.currentTimeMillis() < until) {
            Thread.sleep(200);
        }
    }

    private static void scale(int wanted, String shot) throws Exception {
        quiet();
        pressDrawn(root(stage), LIST, "shop-api");
        int now = app("shop-api").processes().size();
        pressDrawn(root(stage), PICTURE, t("change"));
        waitFor("the card of its processes", () -> find(root(stage), CORES) != null, 5_000);
        check("nothing to apply yet", button(root(stage), t("apply")) == null);
        for (int i = now; i != wanted; i += wanted > now ? 1 : -1) {
            pressDrawn(root(stage), CORES, t(wanted > now ? "one more" : "one less"));
        }
        shot(stage, shot);
        press(root(stage), t("apply"));
        waitFor(wanted + " processes", () -> app("shop-api").processes().size() == wanted && app("shop-api").online() == wanted,
                60_000);
        check("the card is put away", find(root(stage), CORES) == null);
        quiet();
    }

    /** Presses the last button that says this: the one of the card, over the page. */
    private static void last(String words) throws Exception {
        act(() -> {
            List<Button> found = all(root(stage)).stream().filter(node -> node instanceof Button button && shown(button)
                    && words.equals(button.getText()) && !button.isDisabled()).map(Button.class::cast).toList();
            found.get(found.size() - 1).fire();
        });
    }

    // What the server says

    private static String user() {
        return connection.target().username();
    }

    /** How many processes of it run. */
    private static long running(String name) {
        return account("pm2 pid " + name + " 2>/dev/null").lines().filter(line -> line.strip().matches("[1-9]\\d*")).count();
    }

    /** How many of them PM2 starts again from its saved list. */
    private static int saved(String name) {
        return Integer.parseInt(account("node -e 'console.log(JSON.parse(require(\"fs\").readFileSync(process.env.HOME"
                + " + \"/.pm2/dump.pm2\")).filter(one => one.name === \"" + name
                + "\" && one.status !== \"stopped\").length)'").strip());
    }

    private static String account(String command) {
        return admin.exec("export PATH=\"$PATH:/usr/local/bin\"; " + command, null, Duration.ofMinutes(2)).output();
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + place.password()
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(6)).output();
    }

    private static void close(SshConnection open) {
        try {
            open.close();
        } catch (Exception gone) {
            // It is going away anyway.
        }
    }

    /** Signs in as soon as the server answers. */
    private static SshConnection reach(SshTarget target, String password, int seconds) throws Exception {
        long until = System.currentTimeMillis() + seconds * 1_000L;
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

    /** A container on this computer's Docker, which starts with systemd. */
    private static final class Container implements Place {

        private static final String IMAGE = "kubo-apps-test";
        private static final String NAME = "kubo-apps";
        private static final int PORT = 2325;

        private Container(Path folder) throws Exception {
            if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
                throw new IllegalStateException("Docker is needed for this test and did not answer");
            }
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
            }
            leave();
            DataLab.must(60, "docker", "run", "-d", "--name", NAME, "--hostname", "shop-1", "--privileged",
                    "--cgroupns=private", "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + PORT + ":22", IMAGE);
        }

        @Override
        public SshConnection open() throws Exception {
            return reach(new SshTarget("deploy", "127.0.0.1", PORT), password(), 60);
        }

        @Override
        public String password() {
            return DataLab.PASSWORD;
        }

        @Override
        public void restart() throws Exception {
            DataLab.must(60, "docker", "restart", NAME);
        }

        @Override
        public void leave() {
            DataLab.run(60, "docker", "rm", "-f", "-v", NAME);
        }
    }

    /**
     * A virtual machine that is there already, whose name and password are given: its name rather than its address,
     * which is often another one once it has restarted.
     */
    private record Machine(String who, String password) implements Place {

        private static final String BOOT = "cat /proc/sys/kernel/random/boot_id";

        @Override
        public SshConnection open() throws Exception {
            return open(60);
        }

        private SshConnection open(int seconds) throws Exception {
            return reach(new SshTarget(who.substring(0, who.indexOf('@')), who.substring(who.indexOf('@') + 1), 22), password,
                    seconds);
        }

        @Override
        public void restart() throws Exception {
            String before;
            try (SshConnection last = open()) {
                before = last.exec(BOOT).output();
                last.exec("echo '" + password + "' | sudo -S -p '' systemctl reboot");
            }
            long until = System.currentTimeMillis() + 150_000;
            while (System.currentTimeMillis() < until) {
                Thread.sleep(1_000);
                try (SshConnection next = open(1)) {
                    if (!next.exec(BOOT).output().equals(before)) {
                        return;
                    }
                } catch (Exception down) {
                    // On its way.
                }
            }
            throw new IllegalStateException("the machine did not come back");
        }

        @Override
        public void leave() {
        }
    }
}
