package com.kubo.ui.services;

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

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.model.services.BootState;
import com.kubo.model.services.Change;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The services screen itself, on throwaway servers where systemd really runs them: what is wrong with each and why, read
 * as a simple account, with sudo and as root; each cure, and each thing that can be done to a service, with what the
 * server says of it afterwards.
 *
 * <p>Run with {@code gradlew servicesTest}, which needs Docker and a screen. Pictures and result.txt in
 * build/reports/services-test.
 */
public final class ServicesOnServer {

    private static final String LIST = "ServicesList";
    private static final String PICTURE = "ServicePicture";
    /** The dash systemd writes in a name of its own, which a shell takes for something else. */
    private static final String OLD = "shop\\x2dold";

    private static final String IMAGE = "kubo-services-test";
    private static final int PORT = 2351;

    /** What is tried apart from the rest, on a server of its own, so that all of it is over sooner. */
    private enum Part {
        READS, CHANGES, ROOT;

        String server() {
            return "kubo-services-" + name().toLowerCase(Locale.ROOT);
        }

        int port() {
            return PORT + ordinal();
        }
    }

    private static Part part;

    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static Stage stage;

    private ServicesOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[1]);
        if (args.length < 3) {
            image(folder);
            Runtime.getRuntime().halt(ScreenDriver.together(ServicesOnServer.class, Part.values(), args[0], args[1]));
        }
        part = Part.valueOf(args[2]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            start();
            admin = reach("deploy");
            note(sudo(Files.readString(folder.resolve("services.sh"))).strip());
            open(part == Part.ROOT ? "root" : "deploy");
            switch (part) {
                case READS -> {
                    withoutRoot();
                    withRoot();
                    whatIsWrong();
                    itsJournal();
                }
                case CHANGES -> {
                    withRoot();
                    cures();
                    whatChanged();
                    itsSettings();
                    startsAndStops();
                    leftAsItIs();
                    aNewOne();
                }
                case ROOT -> asRoot();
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

    private static void open(String account) throws Exception {
        SshConnection connection = reach(account);
        CommandService commands = new CommandService();
        RootSession rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        act(() -> {
            ServicesWindow window = new ServicesWindow(connection, commands, rights);
            window.show();
            stage = (Stage) Window.getWindows().stream().filter(one -> one instanceof Stage shown && shown.isShowing()
                    && find(root(shown), "ServicesScope") != null).findFirst().orElseThrow();
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        waitFor("the services are read", () -> scope() != null && unit("shop-api") != null, 25_000);
    }

    /** What anybody may read: which ones run, which do not, and why as far as their files say it. */
    private static void withoutRoot() throws Exception {
        check("what does not run comes first", list().contains(t("to look at")) && list().indexOf("shop-mail") >= 0
                && list().indexOf("shop-mail") < list().indexOf("shop-api"));
        pick("shop-api");
        press(root(stage), t("reload"));
        waitFor("what changes it asks for the password first", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        closeCard("SudoPrompt");
        check("and nothing was done without it", screen("doing") == null && !sudo("journalctl -u shop-api -o cat")
                .contains("settings read again"));
        waitFor("a closed journal says so", () -> button(root(stage), t("read as root")) != null
                || texts(root(stage)).contains(t("needs root or the adm group")), 15_000);
        check("it runs, by its own account", unit("shop-api").running() && facts("shop-api").account().equals("shop"));
        shot(stage, "01-simple-account");
        pick("shop-mail");
        waitFor("how it ended needs nobody's leave", () -> picture().contains(t("it ended with exit code {0}", 3)), 10_000);
    }

    private static void withRoot() throws Exception {
        Button button = fx(() -> all(root(stage)).stream().filter(node -> node instanceof Button one && shown(one)
                && one.getStyleClass().contains("root-button")).map(Button.class::cast).findFirst().orElse(null));
        if (button == null) {
            press(root(stage), "○ " + t("become root"));
        } else {
            act(button::fire);
        }
        waitFor("the password is asked for", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        act(() -> ScreenDriver.password(root(stage)).setText(DataLab.PASSWORD));
        press(root(stage), t("go ahead as root"));
        waitFor("root is on", () -> ScreenDriver.password(root(stage)) == null, 15_000);
        quiet();
        pick("shop-api");
        waitFor("what can be done to it is there", () -> button(root(stage), t("restart")) != null
                && button(root(stage), t("reload")) != null && button(root(stage), t("stop")) != null, 15_000);
    }

    /** Each says what stops it, in words, with what to do about it. */
    private static void whatIsWrong() throws Exception {
        waitFor("the port it answers on", () -> picture().contains("3000"), 25_000);
        shot(stage, "02-the-api");
        said("shop-mail", t("it ended with exit code {0}", 3), null);
        said("shop-report", t("{0} is not executable", "/opt/shop/report.sh"), t("make it executable"));
        said("shop-stock", t("{0} has windows line endings", "/opt/shop/stock.sh"), t("convert its line endings"));
        said("shop-admin", t("port {0} is taken by {1}", 3000, "shop-api"), t("see {0}", "shop-api"));
        said("shop-index", t("it does not run without {0}, which is stopped", "shop-search"), t("start {0}", "shop-search"));
        pick("shop-queue");
        waitFor("one that falls and comes back is told from one that runs", () -> report().falling(unit("shop-queue"))
                && list().contains(t("falls again and again")) | picture().contains(t("falls again and again")), 40_000);
        shot(stage, "03-shop-queue");
        pick("shop-chat");
        waitFor("one that runs and would not come back", () -> picture().contains(t("does not come back")), 10_000);
        shot(stage, "03-shop-chat");
        pick(OLD);
        waitFor("a name systemd wrote itself", () -> unit(OLD) != null && unit(OLD).running() && chosen().equals(OLD + ".service"),
                10_000);
        waitFor("with its journal", () -> log().contains("the old shop"), 15_000);
        shot(stage, "03-shop-old");
        pressDrawn(root(stage), LIST, "shop-mail");
        waitFor("a click on a name picks it", () -> chosen().equals("shop-mail.service"), 5_000);
    }

    private static void said(String name, String why, String cure) throws Exception {
        pick(name);
        waitFor(name + ": " + why, () -> picture().contains(why), 25_000);
        if (cure != null) {
            check("with its cure: " + cure, onScreen(PICTURE).contains(cure));
        }
        shot(stage, "03-" + name);
    }

    private static void itsJournal() throws Exception {
        pick("shop-mail");
        waitFor("what it wrote", () -> log().contains("no mail server answers"), 15_000);
        press(root(stage), t("service file"));
        waitFor("its file, in the place of the journal", () -> texts(root(stage)).contains("ExecStart=/opt/shop/mail.sh"), 10_000);
        shot(stage, "04-its-file");
        press(root(stage), t("journal"));
        press(root(stage), t("enlarge"));
        waitFor("the journal over the screen", () -> find(root(stage), "LogCard") != null, 5_000);
        shot(stage, "05-large");
        closeCard("LogCard");
        waitFor("put away", () -> find(root(stage), "LogCard") == null, 5_000);
        act(() -> field(root(stage), t("find a service")).setText("chat"));
        check("a name that is looked for", list().contains("shop-chat") && !list().contains("shop-mail"));
        act(() -> field(root(stage), t("find a service")).clear());
    }

    /** Each cure does on the server what its words say. */
    private static void cures() throws Exception {
        pick("shop-report");
        cure(t("make it executable"));
        waitFor("it may be run", () -> sudo("stat -c %A /opt/shop/report.sh").startsWith("-rwx"), 10_000);
        starts("shop-report");
        check("it writes what it should", sudo("journalctl -u shop-report -n 5 -o cat").contains("report written"));

        pick("shop-stock");
        cure(t("convert its line endings"));
        waitFor("it asks, for the file is written again", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        shot(stage, "10-line-endings");
        press(root(stage), t("convert"));
        waitFor("done", () -> find(root(stage), "ConfirmCard") == null, 15_000);
        check("no line ends as on Windows any more", sudo("grep -c $'\\r' /opt/shop/stock.sh || true").strip().equals("0"));
        check("and it may still be run", sudo("stat -c %a /opt/shop/stock.sh").strip().equals("755"));
        starts("shop-stock");

        pick("shop-index");
        cure(t("start {0}", "shop-search"));
        waitFor("what it needs runs", () -> unit("shop-search").running(), 20_000);
        starts("shop-index");

        pick("shop-admin");
        cure(t("see {0}", "shop-api"));
        waitFor("the one that holds its port", () -> chosen().equals("shop-api.service"), 5_000);

        pick("shop-chat");
        cure(t("turn on"));
        waitFor("it will come back", () -> unit("shop-chat").boot() == BootState.ENABLED, 20_000);
        check("the server says so too", sudo("systemctl is-enabled shop-chat").strip().equals("enabled"));
        shot(stage, "11-cured");
    }

    /** What was written since a service started, and what makes it count. */
    private static void whatChanged() throws Exception {
        sudo("echo 'PORT=3000 ' > /srv/shop/shop.env; echo 'echo again' >> /opt/shop/old/run.sh");
        press(root(stage), t("re-read"));
        waitFor("both are told", () -> changes("shop-api") != null && changes(OLD) != null, 25_000);
        pick(OLD);
        waitFor("its code, by its name", () -> texts(root(stage)).contains(t("its code changed since it started")), 10_000);
        shot(stage, "12-its-code-changed");
        int before = facts(OLD).pid();
        press(root(stage), t("restart"));
        waitFor("restarted, nothing left to say", () -> facts(OLD).pid() != before && unit(OLD).running() && changes(OLD) == null,
                25_000);

        pick("shop-api");
        waitFor("its settings, by the name of the file", () -> texts(root(stage)).contains(t("{0} changed since it started",
                "shop.env")), 10_000);
        check("what is given as it starts is only taken by a restart", ((List<?>) ((javafx.scene.Parent) screen("bar"))
                .getChildrenUnmodifiable()).stream().anyMatch(node -> node instanceof Button button && t("restart").equals(button.getText())));
        shot(stage, "13-its-settings-changed");
        check("what a restart does is shown", !over(root(stage), t("restart"), "14-restart").isEmpty());
        int was = facts("shop-api").pid();
        press(root(stage), t("restart"));
        confirm(t("restart"));
        waitFor("restarted", () -> facts("shop-api").pid() != was && unit("shop-api").running() && changes("shop-api") == null, 25_000);
        press(root(stage), t("reload"));
        waitFor("reloaded, without another process", () -> log().contains("settings read again"), 20_000);
        check("the same process answers", String.valueOf(facts("shop-api").pid()).equals(show("shop-api", "MainPID")));
    }

    private static void itsSettings() throws Exception {
        pick("shop-api");
        cure(t("limits"));
        waitFor("its limits", () -> find(root(stage), "LimitCard") != null, 5_000);
        click("256 " + (Words.french() ? "Mo" : "MB"));
        click(t("half a core"));
        shot(stage, "15-limits");
        press(root(stage), t("apply"));
        waitFor("applied", () -> facts("shop-api").memoryLimit() == 256L << 20, 25_000);
        check("on the server too", show("shop-api", "MemoryMax").equals(String.valueOf(256L << 20))
                && show("shop-api", "CPUQuotaPerSecUSec").equals("500ms"));
        closeCard("LimitCard");

        pick(OLD);
        press(root(stage), t("service file"));
        press(root(stage), t("settings"));
        waitFor("its settings", () -> find(root(stage), "SettingsCard") != null, 5_000);
        click(t("always back"));
        shot(stage, "16-settings");
        press(root(stage), t("save"));
        waitFor("saved, for a name with a backslash too", () -> facts(OLD).policy().equals("always"), 25_000);
        check("beside its file, not in it", sudo("cat '/etc/systemd/system/" + OLD + ".service.d/kubo.conf'").contains("Restart=always")
                && !sudo("cat '/etc/systemd/system/" + OLD + ".service'").contains("Restart="));
        closeCard("SettingsCard");
        press(root(stage), t("journal"));
    }

    private static void startsAndStops() throws Exception {
        pick("shop-api");
        int before = facts("shop-api").pid();
        cure(t("signal"));
        waitFor("the signals", () -> menu() != null, 5_000);
        act(() -> {
            MenuItem kill = menu().getItems().stream().filter(item -> item.getText().startsWith("sigkill")).findFirst().orElseThrow();
            kill.fire();
        });
        waitFor("it asks", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        shot(stage, "17-kill");
        confirm(t("send {0}", "sigkill"));
        waitFor("systemd starts it again", () -> facts("shop-api").pid() != before && facts("shop-api").pid() > 0
                && unit("shop-api").running(), 25_000);

        press(root(stage), t("stop"));
        waitFor("a stop is asked first", () -> find(root(stage), "ConfirmCard") != null, 5_000);
        shot(stage, "18-stop");
        confirm(t("stop"));
        waitFor("stopped", () -> !unit("shop-api").active(), 25_000);
        check("nothing answers on its port", !sudo("ss -Hltn sport = :3000").contains("3000"));
        waitFor("said so", () -> picture().contains(t("down for {0}", "")) || list().stream().anyMatch(words -> words.startsWith(
                t("down for {0}", "").strip())), 10_000);
        shot(stage, "19-stopped");
        starts("shop-api");
    }

    /** Settings its program does not take: it is left as it is, and the door stays open. */
    private static void leftAsItIs() throws Exception {
        sudo("echo 'Prot 22' > /etc/ssh/sshd_config.d/wrong.conf");
        pick("ssh");
        waitFor("the one that carries the connection says so", () -> texts(root(stage)).contains(t("carries this connection")), 10_000);
        check("and cannot be stopped", button(root(stage), t("stop")) == null);
        press(root(stage), t("restart"));
        confirm(t("restart"));
        waitFor("left as it is, with the words of its program", () -> screen("refused") != null && texts(root(stage)).contains("Prot"),
                20_000);
        check("with the file it is about, to be opened", button(root(stage), t("open the file")) != null);
        shot(stage, "20-left-as-it-is");
        check("it still runs", sudo("systemctl is-active ssh").strip().equals("active"));
        try (SshConnection again = reach("deploy")) {
            check("and still lets in", again.exec("echo in").output().strip().equals("in"));
        }
        sudo(": > /etc/ssh/sshd_config.d/wrong.conf");
        press(root(stage), t("restart"));
        confirm(t("restart"));
        waitFor("once right, it restarts", () -> screen("refused") == null && screen("doing") == null && unit("ssh").running(), 25_000);
    }

    /** Made from a card, then taken away for good. */
    private static void aNewOne() throws Exception {
        press(root(stage), t("new service"));
        waitFor("the card", () -> field(root(stage), "/opt/backup/run.sh") != null, 5_000);
        act(() -> {
            field(root(stage), "/opt/backup/run.sh").setText("/opt/shop/old/run.sh");
            field(root(stage), "/opt/backup").setText("/opt/shop/old");
            field(root(stage), "backup").setText("shop-new");
        });
        shot(stage, "21-new-service");
        press(root(stage), t("create"));
        waitFor("made, started and picked", () -> unit("shop-new") != null && unit("shop-new").running()
                && chosen().equals("shop-new.service"), 25_000);
        check("it comes back with the server", unit("shop-new").boot() == BootState.ENABLED);
        waitFor("what it writes", () -> log().contains("the old shop"), 15_000);
        quiet();
        press(root(stage), t("delete"));
        waitFor("its name is asked for", () -> field(root(stage), "shop-new") != null, 5_000);
        shot(stage, "22-delete");
        act(() -> field(root(stage), "shop-new").setText("shop-new"));
        confirm(t("delete"));
        waitFor("gone from the list", () -> unit("shop-new") == null, 25_000);
        check("and from the server, what it ran stays", sudo("ls /etc/systemd/system/shop-new.service 2>&1; ls /opt/shop/old/run.sh")
                .contains("No such file") && sudo("ls /opt/shop/old/run.sh").contains("run.sh"));
        shot(stage, "23-deleted");
    }

    /** Signed in as root there is nothing to ask for. */
    private static void asRoot() throws Exception {
        pick("shop-api");
        waitFor("no password, no word of it", () -> button(root(stage), t("restart")) != null, 10_000);
        check("nothing needs root", !texts(root(stage)).contains(t("needs root")));
        waitFor("its journal is open", () -> log().contains("listening on 3000"), 15_000);
        shot(stage, "30-as-root");
        pick("shop-legacy");
        cure(t("allow it to start"));
        waitFor("allowed", () -> unit("shop-legacy").boot() != BootState.MASKED, 25_000);
        starts("shop-legacy");
        pick("shop-carts");
        press(root(stage), t("run now"));
        waitFor("one that does one thing and ends ran", () -> log().contains("old carts removed"), 20_000);
        shot(stage, "31-ran-once");
        press(root(stage), t("commands"));
        shot(stage, "32-commands");
        press(root(stage), t("commands"));
        act(() -> pressBoot());
        waitFor("how the server started", () -> find(root(stage), "KuboCard") != null, 5_000);
        waitFor("read", () -> !texts(root(stage)).contains(t("reading")), 25_000);
        shot(stage, "33-start-up");
        check("counted from its own start, not from the one of the computer it is on", report().host().up() < 600_000);
        closeCard("KuboCard");
        act(() -> {
            stage.setWidth(1100);
            stage.setHeight(660);
        });
        pick("shop-admin");
        waitFor("why, in a small window", () -> picture().contains(t("port {0} is taken by {1}", 3000, "shop-api")), 25_000);
        shot(stage, "34-small");
    }

    private static void pressBoot() {
        ((Runnable) screenOf(scope().list(), "onBoot")).run();
    }

    // The screen

    private static ServicesScope scope() {
        return stage == null ? null : (ServicesScope) find(root(stage), "ServicesScope");
    }

    private static Object screenOf(Object owner, String field) {
        try {
            return fieldOf(owner, field);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    /** What the screen holds, null for nothing. */
    private static Object screen(String field) {
        return screenOf(scope(), field);
    }

    private static ServicesReport report() {
        return (ServicesReport) screen("report");
    }

    private static ServiceUnit unit(String name) {
        return report().unit(name + ".service");
    }

    private static UnitFacts facts(String name) {
        return report().facts(name + ".service");
    }

    @SuppressWarnings("unchecked")
    private static List<Change> changes(String name) {
        List<Change> its = ((Map<String, List<Change>>) screen("changes")).get(name + ".service");
        return its == null || its.isEmpty() ? null : its;
    }

    private static String chosen() {
        return scope().chosenForPreview();
    }

    private static ContextMenu menu() {
        return (ContextMenu) screen("menu");
    }

    private static void pick(String name) throws Exception {
        act(() -> scope().prefer(name + ".service"));
        waitFor(name + " is picked", () -> chosen().equals(name + ".service") && screen("look") != null, 20_000);
    }

    /** Presses what the picture offers. */
    private static void cure(String words) throws Exception {
        quiet();
        pressDrawn(root(stage), PICTURE, words);
    }

    private static void starts(String name) throws Exception {
        pick(name);
        quiet();
        press(root(stage), t("start"));
        waitFor(name + " runs", () -> unit(name).running(), 25_000);
        check("the server says so too", sudo("systemctl is-active '" + name + "'").strip().equals("active"));
    }

    /** Goes ahead on the card that asks, when there is one. */
    private static void confirm(String words) throws Exception {
        if (fx(() -> find(root(stage), "ConfirmCard")) == null) {
            return;
        }
        act(() -> {
            List<Button> found = all(root(stage)).stream().filter(node -> node instanceof Button button && shown(button)
                    && words.equals(button.getText()) && !button.isDisabled()).map(Button.class::cast).toList();
            found.get(found.size() - 1).fire();
        });
        waitFor("the card goes once it is done", () -> find(root(stage), "ConfirmCard") == null, 40_000);
    }

    private static void closeCard(String card) throws Exception {
        press((javafx.scene.Parent) ScreenDriver.fx(() -> find(root(stage), card)), "×");
        waitFor("the card is put away", () -> find(root(stage), card) == null, 5_000);
    }

    /** Clicks on a tile by its words. */
    private static void click(String words) throws Exception {
        act(() -> {
            Node label = all(root(stage)).stream().filter(node -> node instanceof Label one && shown(one) && words.equals(one.getText()))
                    .findFirst().orElseThrow(() -> new IllegalStateException("no tile " + words + " in " + texts(root(stage))));
            Event.fireEvent(label, new MouseEvent(MouseEvent.MOUSE_CLICKED, 2, 2, 2, 2, MouseButton.PRIMARY, 1, false, false, false,
                    false, true, false, false, false, false, true, null));
        });
    }

    private static List<String> list() {
        return onScreen(LIST);
    }

    /** What the picture says, its lines one after another. */
    private static String picture() {
        return String.join(" ", onScreen(PICTURE));
    }

    /** The words of a drawing, read where it is drawn. */
    private static List<String> onScreen(String drawing) {
        try {
            return ScreenDriver.fx(() -> drawn(root(stage), drawing));
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    private static String log() {
        return String.join("\n", scope().log().written());
    }

    /** Waits for what was asked for to be over, and for its answer to have been read. */
    private static void quiet() throws Exception {
        waitFor("nothing under way", () -> screen("doing") == null && !(boolean) screen("reading"), 40_000);
    }

    // What the server says

    private static String show(String unit, String property) {
        return sudo("systemctl show -P " + property + " " + unit).strip();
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
    private static SshConnection reach(String account) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget(account, "127.0.0.1", part.port()),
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
