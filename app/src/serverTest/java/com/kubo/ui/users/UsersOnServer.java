package com.kubo.ui.users;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.pressDrawnOn;
import static com.kubo.ui.files.ScreenDriver.pressTile;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.demo.Drawn;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The users screen on a throwaway server with people on it: who can do what, who is there, what was asked of root, and all
 * that is changed from there, checked on the server itself: a key held to files really opens nothing else, somebody invited
 * really gets in, a session that is ended is gone. And what somebody else changes is told, not what was changed from here.
 *
 * <p>Four parts at once, each on its own server. Run with {@code gradlew usersTest}, which needs Docker and a screen. Pictures
 * and result.txt of each in build/reports/users-test.
 */
public final class UsersOnServer {

    /**
     * KEYS: what is read, the keys and the ssh door. PEOPLE: from an invitation to deleting it. GROUPS: groups, and what changed.
     * SETTINGS: all that an account is set to, and one that nothing opens.
     */
    private enum Part { KEYS, PEOPLE, GROUPS, SETTINGS }

    private static final String IMAGE = "kubo-services-test";

    private static String server;
    private static int port;
    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static Stage window;

    private UsersOnServer() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, Path.of(args[1]).resolveSibling("docker-services").toString());
            }
            System.exit(ScreenDriver.together(UsersOnServer.class, Part.values(), args));
        }
        Part part = Part.valueOf(args[2]);
        server = "kubo-users-" + part.name().toLowerCase();
        port = 2381 + part.ordinal();
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            DataLab.run(60, "docker", "rm", "-f", "-v", server);
            DataLab.must(60, "docker", "run", "-d", "--name", server, "--hostname", "shop-1", "--privileged", "--cgroupns=private",
                    "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + port + ":22", IMAGE);
            admin = reach();
            note(sudo(Files.readString(Path.of(args[1]).resolve("users.sh"))).strip());
            open();
            switch (part) {
                case KEYS -> {
                    asASimpleAccount();
                    becomeRoot();
                    whatIsRead();
                    aKeyHeldToFiles();
                    aSessionIsEnded();
                    aKeyHeldToAPort();
                    aKeyRemovedEverywhere();
                    theDoor();
                }
                case PEOPLE -> {
                    becomeRoot();
                    somebodyIsInvited();
                    itsSettings();
                    itIsDeleted();
                    aPassword();
                    suspendedAndBack();
                    someCommandsAsRoot();
                    theMenu();
                }
                case GROUPS -> {
                    becomeRoot();
                    aGroupIsGiven();
                    aGroupIsMade();
                    aFolderIsShared();
                    whatSomebodyElseChanged();
                    aShellUnderTheMap();
                    theMapOverAnotherScreen();
                }
                case SETTINGS -> {
                    becomeRoot();
                    allInOneGo();
                    whatComesBackToThem();
                    theOneKuboIsSignedInAs();
                    everythingAndSomeWithoutAPassword();
                    anAccountThatNothingOpens();
                }
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (window != null) {
                shot(window, "99-broke");
            }
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", server);
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void open() throws Exception {
        SshConnection connection = reach();
        CommandService commands = new CommandService();
        RootSession rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        window = fx(() -> {
            UsersWindow.open(connection, commands, rights, null, false);
            Stage stage = (Stage) Window.getWindows().stream().filter(one -> one instanceof Stage).findFirst().orElseThrow();
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
            return stage;
        });
        waitFor("the accounts are there", () -> people().contains("deploy"), 30_000);
    }

    // What is read

    private static void asASimpleAccount() throws Exception {
        Thread.sleep(600);
        shot(window, "01-simple-account");
        check("what is left to read as root is said, not guessed", people().contains(t("to read as root")));
        check("who is there is seen all the same", people().stream().anyMatch(word -> word.startsWith(start(context("person", "there {0}")))));
        open("alex");
        check("its keys are not read, and it says so", person().contains(t("become root")));
        check("nothing is offered on what was not read", person().stream().noneMatch(List.of(t("limit"), t("change"), t("lock"), t("give one"))
                ::contains));
        shot(window, "02-alex-unread");
        back();
    }

    private static void becomeRoot() throws Exception {
        open("alex");
        pressDrawn(root(window), "PersonRoute", t("become root"));
        waitFor("the password is asked for", () -> password(root(window)) != null, 5_000);
        act(() -> password(root(window)).setText(DataLab.PASSWORD));
        press(root(window), t("go ahead as root"));
        waitFor("read again as root", () -> person().contains("alex@laptop") && !person().contains(t("become root")), 30_000);
    }

    private static void whatIsRead() throws Exception {
        check("every key it has", person().containsAll(List.of("alex@laptop", "alex@phone", "old-tablet", t("password"))));
        check("what it can do, and through what", person().containsAll(List.of(t("everything, as root"), "root", "docker")));
        check("what it asked of root", person().stream().anyMatch(word -> word.contains("systemctl reload ssh")));
        shot(window, "03-alex");
        pressDrawn(root(window), "PersonRoute", t("everything"));
        waitFor("all it did, with the refusal", () -> lines().stream().anyMatch(word -> word.contains("systemctl reload ssh")) && lines()
                .contains(t("wrong password")), 5_000);
        shot(window, "04-days");
        press(root(window), t("programs"));
        waitFor("what runs as it, measured", () -> lines().stream().anyMatch(word -> word.startsWith("sshd")) && lines().contains("top"), 15_000);
        shot(window, "05-programs");
        closeSheet();
        open("nell");
        check("nell is root and asked nothing", person().containsAll(List.of("root", t("no password"))));
        check("a secret in a command is never shown", person().stream().anyMatch(word -> word.contains("ls /root"))
                && person().stream().noneMatch(word -> word.contains("not-to-be-read")));
        shot(window, "06-nell");
        back();
        check("everybody, with what each can do", people().containsAll(List.of("alex", "nell", "ci", "lea", "old", "deploy", context("people",
                "everything, as root"), context("people", "some commands as root"), context("people", "their own folder"), t("suspended"))));
        check("what is there: the program in front of a session", now().contains("top"));
        shot(window, "07-everybody");
    }

    // Keys

    private static void aKeyHeldToFiles() throws Exception {
        check("alex@phone opens a session", as("alex@phone", "alex", "id -un").equals("alex"));
        open("alex");
        pressDrawnOn(root(window), "PersonRoute", "alex@phone", t("limit"));
        waitFor("what it may be held to", () -> button(root(window), t("one port")) != null, 5_000);
        press(root(window), t("files"));
        press(root(window), t("1 week"));
        shot(window, "08-limit");
        press(root(window), t("apply"));
        waitFor("it is said on the key", () -> person().stream().anyMatch(word -> word.contains(t("files only"))), 30_000);
        String line = sudo("grep alex@phone /home/alex/.ssh/authorized_keys");
        check("written as sshd reads it: " + line.replaceAll("ssh-ed25519.*", "").strip(), line.contains("command=\"internal-sftp\"")
                && line.contains("expiry-time=\""));
        check("it no longer opens a session", !as("alex@phone", "alex", "id -un").contains("alex"));
        check("and it still moves files", sudo("echo 'ls /' | sftp -q -b - -i /root/keys/alex@phone -o StrictHostKeyChecking=no"
                + " -o UserKnownHostsFile=/dev/null alex@127.0.0.1").contains("etc"));
        shot(window, "09-limited");
    }

    private static void aSessionIsEnded() throws Exception {
        check("top runs in alex's session", !sudo("pgrep -u alex top").isBlank());
        back();
        pressDrawnBy(root(window), "NowPanel", context("session", "disconnect"), "top");
        waitFor("it asks", () -> texts().contains(t("disconnect {0}?", "alex")), 5_000);
        shot(window, "10-disconnect");
        press(root(window), context("session", "disconnect"));
        waitFor("it is gone from the screen", () -> !now().contains("top"), 30_000);
        check("and from the server", sudo("pgrep -u alex top").isBlank());
        check("and the bar says it", texts().contains(t("{0} is disconnected", "alex")));
    }

    private static void aKeyHeldToAPort() throws Exception {
        open("alex");
        pressDrawn(root(window), "PersonRoute", "alex@phone");
        waitFor("it says what it is held to already", () -> button(root(window), t("one port")) != null, 5_000);
        press(root(window), t("one port"));
        act(() -> field(root(window), "localhost:5432").setText("localhost:22"));
        press(root(window), t("apply"));
        waitFor("the port is said on the key", () -> person().stream().anyMatch(word -> word.contains(t("port {0} only", "22"))),
                30_000);
        check("it opens no session", !as("alex@phone", "alex", "id -un").contains("alex"));
        // The same sshd by the server's name: something answers there, and this key was not given it.
        String through = sudo("timeout 12 ssh -q -i /root/keys/alex@phone -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null"
                + " -N -L 2299:localhost:22 -L 2298:shop-1:22 alex@127.0.0.1 </dev/null >/dev/null 2>&1 & p=$!; sleep 2\n"
                + "for one in 2299 2298; do echo \"$one $(timeout 3 bash -c \"exec 3<>/dev/tcp/127.0.0.1/$one; head -c 4 <&3\""
                + " 2>/dev/null)\"; done; kill $p").strip();
        check("this port answers through it, no other place does: " + through.replace("\n", ", "), through.contains("2299 SSH-")
                && !through.contains("2298 SSH-"));
    }

    private static void aKeyRemovedEverywhere() throws Exception {
        open("nell");
        pressDrawnOn(root(window), "PersonRoute", "nell@laptop", t("remove"));
        waitFor("it says what else it opens", () -> texts().contains(t("it also opens")), 5_000);
        check("and that nothing else lets nell in", texts().contains(t("nothing else lets {0} in", "nell")));
        pressTile(root(window), "root");
        act(() -> field(root(window), "nell").setText("nell"));
        shot(window, "11-remove-everywhere");
        press(root(window), t("remove it"));
        waitFor("it is gone from the screen", () -> !person().contains("nell@laptop"), 30_000);
        check("from both accounts", !sudo("cat /root/.ssh/authorized_keys /home/nell/.ssh/authorized_keys").contains("nell@laptop"));
    }

    // The ssh door

    /** Who tried, what would shut out the one who is looking, and how root comes in. */
    private static void theDoor() throws Exception {
        // What the system says of itself, and the one file Kubo wrote up to 2.0.0.
        sudo("printf 'PermitRootLogin yes\\nPasswordAuthentication yes\\n' > /etc/ssh/sshd_config.d/50-cloud-init.conf; "
                + "printf '# Written by Kubo.\\nKbdInteractiveAuthentication no\\nPermitRootLogin yes\\n' > /etc/ssh/sshd_config.d/00-kubo.conf; systemctl reload ssh");
        press(root(window), t("re-read"));
        waitFor("read with them", () -> button(root(window), t("re-read")) != null && people().stream().anyMatch(word -> word.contains(t(
                "root: with a password too"))) || people().stream().anyMatch(word -> word.contains("root")), 30_000);
        Thread.sleep(2500);
        back();
        pressDrawn(root(window), "PeopleMap", t("change"));
        waitFor("how it lets in", () -> texts().contains(t("root comes in")), 5_000);
        press(root(window), t("a key"));
        shot(window, "12-door");
        check("signed in with a password, passwords stay", button(root(window), t("apply")) == null);
        press(root(window), t("see"));
        waitFor("who tried, with the names", () -> texts().contains("127.0.0.1") && texts().contains("admin") && texts().contains("oracle"),
                5_000);
        shot(window, "13-refused");
        press(root(window), t("back"));
        press(root(window), t("never"));
        check("the file it writes is named", texts().contains("00-kubo-PermitRootLogin.conf") && !texts().contains(
                "00-kubo-PasswordAuthentication.conf"));
        shot(window, "13b-written-in");
        String before = files();
        sudo("echo 'Prot 22' > /etc/ssh/sshd_config.d/60-wrong.conf");
        press(root(window), t("apply"));
        waitFor("a configuration sshd refuses is told", () -> texts().contains("60-wrong.conf"), 30_000);
        sudo("rm /etc/ssh/sshd_config.d/60-wrong.conf");
        check("and every file is as it was", files().equals(before));
        press(root(window), t("apply"));
        waitFor("root is shut out", () -> people().stream().anyMatch(word -> word.contains(t("root: never"))), 30_000);
        check("says sshd", sudo("sshd -T | grep -i '^permitrootlogin'").strip().equals("permitrootlogin no"));
        check("passwords as they were", sudo("sshd -T | grep -i '^passwordauthentication'").contains("yes"));
        check("a file for each setting, and the one of before is gone: " + sudo("ls /etc/ssh/sshd_config.d").replaceAll("\\s+", " "),
                sudo("cd /etc/ssh/sshd_config.d && ls 00-*").strip()
                .equals("00-kubo-KbdInteractiveAuthentication.conf\n00-kubo-PermitRootLogin.conf"));
        check("read by all, as those of sshd", sudo("stat -c '%a %U' /etc/ssh/sshd_config.d/00-*").strip().equals("644 root\n644 root"));
        check("that of the system is not touched", sudo("cat /etc/ssh/sshd_config.d/50-cloud-init.conf").strip().equals(
                "PermitRootLogin yes\nPasswordAuthentication yes"));
        waitFor("read again", () -> button(root(window), t("re-read")) != null, 30_000);
        pressDrawn(root(window), "PeopleMap", t("change"));
        waitFor("the door again", () -> texts().contains(t("root comes in")), 5_000);
        press(root(window), t("with a key"));
        press(root(window), t("apply"));
        waitFor("root comes back with a key, and that is not told as refused", () -> people().stream().anyMatch(word -> word.contains(t(
                "root: with a key"))), 30_000);
        check("says sshd again", sudo("sshd -T | grep -i '^permitrootlogin'").contains("-password"));
    }

    private static String files() throws Exception {
        return sudo("cd /etc/ssh/sshd_config.d && for f in *; do echo \"== $f\"; stat -c '%a %U' $f; cat $f; done");
    }

    // People

    private static void somebodyIsInvited() throws Exception {
        String line = sudo("ssh-keygen -q -t ed25519 -N '' -C zoe -f /root/keys/zoe; cat /root/keys/zoe.pub").strip();
        String theirs = line.substring(0, line.lastIndexOf(' ')) + " Zoe-Dev@github";
        act(() -> scope().setGitHub(name -> name.equals("Zoe-Dev") ? List.of(theirs) : List.of()));
        back();
        press(root(window), t("invite someone"));
        waitFor("a name is asked for", () -> field(root(window), t("their name on github")) != null, 5_000);
        check("nothing can be made before a key is found", button(root(window), t("make the account")) == null);
        act(() -> field(root(window), t("their name on github")).setText("Zoe-Dev"));
        waitFor("the key is found by itself", () -> button(root(window), t("make the account")) != null, 10_000);
        press(root(window), t("1 week"));
        shot(window, "14-invite");
        press(root(window), t("make the account"));
        waitFor("it is made, with what to send", () -> letter() != null, 40_000);
        String words = fx(() -> letter().getText());
        shot(window, "15-letter");
        check("and nothing goes on any more", !texts().contains(t("creating {0}", "zoe-dev")));
        check("how to come in, with the port", words.contains("ssh -p " + port + " zoe-dev@127.0.0.1"));
        String print = sudo("ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub").split("\\s+")[1];
        check("and the key the server has: " + print, words.contains(print));
        press(root(window), t("close"));
        check("zoe really gets in", as("zoe", "zoe-dev", "id -un").equals("zoe-dev"));
        long day = Long.parseLong(sudo("getent shadow zoe-dev | cut -d: -f8").strip());
        check("for a week, today not counted", day == Long.parseLong(sudo("echo $(( $(date +%s) / 86400 ))").strip()) + 8);
        waitFor("its way is on the screen", () -> person().contains("zoe-dev") && person().contains("Zoe-Dev@github"), 20_000);
        shot(window, "16-invited");
        back();
        check("made from here, it is no news", !news());
    }

    private static void itsSettings() throws Exception {
        open("zoe-dev");
        rightClick("zoe-dev");
        waitFor("what may be done with zoe-dev", () -> menu().contains(t("rename…")), 5_000);
        act(() -> items().stream().filter(item -> t("rename…").equals(item.getText())).findFirst().orElseThrow().fire());
        waitFor("its new name is asked for", () -> field(root(window), "") != null, 5_000);
        act(() -> field(root(window), "").setText("zoe"));
        press(root(window), t("rename"));
        waitFor("its way has the new name", () -> person().contains("zoe") && person().contains("/home/zoe"), 30_000);
        check("so has the server, its folder too", sudo("id -un zoe; ls -d /home/zoe").strip().equals("zoe\n/home/zoe"));
        pressDrawn(root(window), "PersonRoute", "bash");
        waitFor("what it may open with", () -> button(root(window), "sh") != null, 5_000);
        press(root(window), "sh");
        shot(window, "17-shell");
        press(root(window), t("apply"));
        waitFor("sh from now on", () -> person().contains("sh"), 30_000);
        check("says the server", sudo("getent passwd zoe | cut -d: -f7").strip().endsWith("/sh"));
        String until = person().stream().filter(word -> word.startsWith(start(t("stops on {0}", "")))).findFirst().orElse("until?");
        pressDrawn(root(window), "PersonRoute", until);
        waitFor("until when", () -> button(root(window), t("3 months")) != null, 5_000);
        press(root(window), t("always"));
        press(root(window), t("apply"));
        waitFor("no end any more", () -> person().contains(t("no end date")), 30_000);
        check("says the server too", sudo("getent shadow zoe | cut -d: -f8").isBlank());
    }

    private static void itIsDeleted() throws Exception {
        pressDrawn(root(window), "PersonRoute", t("delete"));
        waitFor("it asks, and what becomes of its folder", () -> texts().contains(t("its folder")), 5_000);
        act(() -> field(root(window), "zoe").setText("zoe"));
        shot(window, "18-delete");
        press(root(window), t("delete"));
        waitFor("what goes on is on the screen again, without zoe", () -> onScreen("NowPanel") && !people().contains("zoe"), 40_000);
        check("gone from the server", sudo("id zoe").contains("no such user"));
        check("its folder is kept away", sudo("ls /var/backups/kubo").contains("zoe"));
    }

    private static void aPassword() throws Exception {
        open("ci");
        pressDrawnOn(root(window), "PersonRoute", t("password"), t("give one"));
        waitFor("a password is asked for twice", () -> passwords().size() == 2, 5_000);
        check("not before both are there", button(root(window), t("set it")) == null);
        act(() -> passwords().forEach(field -> field.setText("a-long-one-for-ci")));
        shot(window, "19-password");
        press(root(window), t("set it"));
        waitFor("ci has one", () -> sudo("passwd -S ci").contains("ci P "), 20_000);
        waitFor("and the screen says so", () -> !person().contains(t("none that works")), 20_000);
    }

    private static void suspendedAndBack() throws Exception {
        open("sam");
        pressDrawn(root(window), "PersonRoute", t("suspend"));
        waitFor("it asks, with sam as it would be", () -> field(root(window), "sam") != null, 5_000);
        act(() -> field(root(window), "sam").setText("sam"));
        shot(window, "20-suspend");
        press(root(window), t("suspend it"));
        waitFor("nobody gets in as sam", () -> person().contains(t("let in again")), 30_000);
        check("says the server", sudo("getent shadow sam | cut -d: -f8").strip().equals("1"));
        shot(window, "21-suspended");
        pressDrawn(root(window), "PersonRoute", t("let in again"));
        waitFor("it asks", () -> button(root(window), t("let in")) != null, 5_000);
        press(root(window), t("let in"));
        waitFor("sam is back", () -> person().contains(t("suspend")), 30_000);
        check("without an end", sudo("getent shadow sam | cut -d: -f8").isBlank());
    }

    private static void someCommandsAsRoot() throws Exception {
        open("sam");
        pressDrawn(root(window), "PersonRoute", t("give more"));
        waitFor("what may be given is offered", () -> texts().contains(t("everything, or some commands")), 5_000);
        shot(window, "22-give");
        pressTile(root(window), "root");
        waitFor("nothing, some commands or everything", () -> button(root(window), t("some commands")) != null, 5_000);
        press(root(window), t("some commands"));
        service("cron");
        shot(window, "23-sudo");
        press(root(window), t("apply"));
        waitFor("sam may restart it", () -> person().contains("cron") && person().stream().anyMatch(word -> word.contains(t("restart"))), 30_000);
        check("says sudo", sudo("sudo -l -U sam").contains("systemctl restart cron"));
        check("and nothing else", !sudo("sudo -l -U sam").contains("(ALL"));
        back();
        check("still no news of what was done from here", !news());
        shot(window, "24-end");
    }

    /** The right button on the map, for whoever does not look for the words. */
    private static void theMenu() throws Exception {
        rightClick("sam");
        waitFor("what may be done with sam", () -> menu().containsAll(List.of(t("settings…"), t("add a key…"), t("rename…"), t("its sign ins…"),
                t("delete…"))), 5_000);
        act(() -> Window.getWindows().stream().filter(ContextMenu.class::isInstance).toList().forEach(Window::hide));
        check("the click opened nothing else", onScreen("NowPanel"));
    }

    private static void rightClick(String name) throws Exception {
        act(() -> {
            Node map = find(root(window), "PeopleMap");
            Canvas canvas = (Canvas) ScreenDriver.all((Parent) map).stream().filter(Canvas.class::isInstance).findFirst().orElseThrow();
            Drawn.Word word = Drawn.words(canvas).stream().filter(one -> one.text().equals(name)).findFirst().orElseThrow();
            Point2D at = canvas.localToScene(word.x(), word.y());
            Point2D there = canvas.localToScreen(word.x(), word.y());
            Event.fireEvent(map, new MouseEvent(MouseEvent.MOUSE_CLICKED, at.getX(), at.getY(), there.getX(), there.getY(), MouseButton.SECONDARY, 1,
                    false, false, false, false, false, false, true, false, false, true, null));
        });
    }

    private static List<MenuItem> items() {
        return Window.getWindows().stream().filter(one -> one instanceof ContextMenu && one.isShowing()).flatMap(one -> ((ContextMenu) one)
                .getItems().stream()).toList();
    }

    private static List<String> menu() {
        return fx2(() -> items().stream().map(item -> item.getText() == null ? "" : item.getText()).toList());
    }

    // Settings

    private static void settings(String name) throws Exception {
        open(name);
        pressDrawn(root(window), "PersonRoute", t("settings"));
        // Its lines are drawn one moment after its title: on a busy computer that moment is long
        waitFor("the settings of " + name, () -> texts().contains(t("settings of {0}", name)) && button(root(window), t("no session")) != null,
                10_000);
    }

    /** Its shell, its end and its name at once. Its name cannot change while it is signed in: the others took, and it says so. */
    private static void allInOneGo() throws Exception {
        settings("lea");
        check("all that it is set to, in one window", List.of(t("name"), t("password"), context("account", "opens"), context("account", "gets in"),
                t("as root"), t("groups"), t("folder"), "adm  ×").stream().allMatch(texts()::contains));
        check("and nothing to apply yet", button(root(window), t("apply")) == null);
        act(() -> field(root(window), "").setText("root"));
        check("not a name that is taken", texts().contains(t("{0} is taken", "root")) && button(root(window), t("apply")) == null);
        act(() -> field(root(window), "").setText("leah"));
        press(root(window), "sh");
        press(root(window), t("3 months"));
        shot(window, "33-settings");
        press(root(window), t("apply"));
        waitFor("signed in, lea keeps its name for now", () -> texts().contains("currently used by process"), 30_000);
        check("its shell took", sudo("getent passwd lea | cut -d: -f7").strip().endsWith("/sh"));
        check("its end too", Long.parseLong(sudo("getent shadow lea | cut -d: -f8").strip()) == Long.parseLong(sudo(
                "echo $(( $(date +%s) / 86400 ))").strip()) + 90);
        waitFor("only the name is left to apply", () -> button(root(window), t("apply")) != null, 30_000);
        check("and still told why it did not", texts().contains("currently used by process") && fx(() -> field(root(window), "").getText()).equals(
                "leah"));
        shot(window, "34-name-left");
        sudo("pkill -KILL -u lea; sleep 1");
        press(root(window), t("apply"));
        waitFor("lea is leah", () -> person().contains("leah") && person().contains("/home/leah"), 30_000);
        check("says the server, its folder too", sudo("id -un leah; ls -d /home/leah").strip().equals("leah\n/home/leah"));
        check("made from here, it is no news", !news());
    }

    /** A password, a group and sudo each have a window of their own: the settings come back, with what is so now. */
    private static void whatComesBackToThem() throws Exception {
        settings("leah");
        press(root(window), t("give one"));
        waitFor("a password is asked for twice", () -> passwords().size() == 2, 5_000);
        act(() -> passwords().forEach(field -> field.setText("a-long-one-for-leah")));
        press(root(window), t("set it"));
        waitFor("back to its settings, with a password", () -> texts().contains(t("settings of {0}", "leah")) && button(root(window), t("lock"))
                != null, 30_000);
        check("says the server", sudo("passwd -S leah").contains("leah P "));
        press(root(window), t("lock"));
        waitFor("it asks", () -> field(root(window), "leah") != null, 5_000);
        act(() -> field(root(window), "leah").setText("leah"));
        press(root(window), t("lock it"));
        waitFor("back again, and it no longer works", () -> texts().contains(t("settings of {0}", "leah")) && button(root(window), t("unlock"))
                != null, 30_000);
        check("says the server again", sudo("passwd -S leah").contains("leah L "));
        press(root(window), "adm  ×");
        waitFor("it asks to take it out", () -> texts().contains(t("take {0} out of {1}?", "leah", "adm")), 5_000);
        press(root(window), t("take out"));
        waitFor("adm is gone from its settings", () -> texts().contains(t("settings of {0}", "leah")) && !texts().contains("adm  ×")
                && button(root(window), t("add")) != null, 30_000);
        press(root(window), t("add"));
        waitFor("what may be given is offered", () -> texts().contains(t("everything, or some commands")), 5_000);
        pressTile(root(window), "docker");
        waitFor("as strong as root, its name is asked for", () -> field(root(window), "leah") != null, 5_000);
        act(() -> field(root(window), "leah").setText("leah"));
        press(root(window), t("put it in"));
        waitFor("docker is in its settings", () -> button(root(window), "docker  ×") != null, 30_000);
        check("says the server of both", sudo("id -nG leah").contains("docker") && !sudo("id -nG leah").contains("adm"));
        press(root(window), t("change"));
        waitFor("nothing, some commands or everything", () -> button(root(window), t("some commands")) != null, 5_000);
        press(root(window), t("some commands"));
        service("cron");
        press(root(window), t("apply"));
        waitFor("one command in its settings", () -> texts().contains(t("settings of {0}", "leah")) && texts().contains(t("1 command")), 30_000);
        check("says sudo", sudo("sudo -l -U leah").contains("systemctl restart cron"));
        shot(window, "35-settings-after");
        closeSheet();
        check("closed, they are gone", !texts().contains(t("settings of {0}", "leah")));
    }

    /** What would shut the one who is looking out of the server is in sight, refused with the reason. */
    private static void theOneKuboIsSignedInAs() throws Exception {
        settings("deploy");
        check("its name stays, with the reason", texts().contains(t("Kubo is signed in as this account.")) && field(root(window), "") == null);
        press(root(window), t("no session"));
        press(root(window), t("suspend"));
        check("nothing of it is asked", texts().contains(t("settings of {0}", "deploy")) && button(root(window), t("apply")) == null);
        shot(window, "36-own");
        closeSheet();
        pressDrawn(root(window), "PersonRoute", t("delete"));
        waitFor("it is not deleted, and says why", () -> texts().contains(t("keep {0}", "deploy")) && texts().contains(t(
                "Kubo is signed in as this account.")), 5_000);
        closeSheet();
        open("root");
        check("root has settings too", person().contains(t("settings")));
    }

    private static void everythingAndSomeWithoutAPassword() throws Exception {
        open("alex");
        pressDrawn(root(window), "PersonRoute", t("sudo, password"));
        waitFor("what it may run", () -> button(root(window), t("some commands without a password")) != null, 5_000);
        press(root(window), t("some commands without a password"));
        service("cron");
        shot(window, "37-everything-and");
        press(root(window), t("apply"));
        waitFor("the window goes", () -> button(root(window), t("everything")) == null, 30_000);
        String may = sudo("sudo -l -U alex");
        check("everything still, and this one without a password", may.contains("NOPASSWD") && may.contains("systemctl restart cron") && may
                .contains("(ALL"));
    }

    private static void anAccountThatNothingOpens() throws Exception {
        back();
        press(root(window), t("invite someone"));
        waitFor("a name is asked for", () -> button(root(window), t("no GitHub")) != null, 5_000);
        press(root(window), t("no GitHub"));
        act(() -> field(root(window), "alex").setText("shop-worker"));
        check("not before it is said how it comes in", button(root(window), t("make the account")) == null);
        press(root(window), t("nothing yet"));
        press(root(window), "sh");
        shot(window, "38-nothing-yet");
        press(root(window), t("make the account"));
        waitFor("it is there, and nothing opens it", () -> person().contains("shop-worker") && person().contains(t("none that works")), 40_000);
        check("there is nothing to send to anybody", letter() == null);
        check("the shell that was chosen", sudo("getent passwd shop-worker | cut -d: -f7").strip().endsWith("/sh"));
        check("no password, no key", sudo("passwd -S shop-worker").contains("shop-worker L ") && sudo(
                "ls /home/shop-worker/.ssh/authorized_keys").contains("No such file"));
        shot(window, "39-worker");
    }

    /** A service that may be started again, typed where the commands are. */
    private static void service(String name) throws Exception {
        act(() -> {
            TextInputControl added = field(root(window), t("a service, or the path of a program"));
            added.setText(name);
            added.fireEvent(key(KeyCode.ENTER));
        });
    }

    // Groups

    private static void aGroupIsGiven() throws Exception {
        open("lea");
        pressDrawn(root(window), "PersonRoute", t("give more"));
        waitFor("what may be given is offered", () -> texts().contains(t("everything, or some commands")), 5_000);
        pressTile(root(window), "docker");
        waitFor("as strong as root, its name is asked for", () -> field(root(window), "lea") != null, 5_000);
        act(() -> field(root(window), "lea").setText("lea"));
        shot(window, "25-docker");
        press(root(window), t("put it in"));
        waitFor("lea has docker", () -> person().contains("docker"), 30_000);
        check("says the server", sudo("id -nG lea").contains("docker"));
        back();
        press(root(window), t("groups"));
        waitFor("the groups, with what each gives", () -> groups().containsAll(List.of("docker", "sudo", "adm")), 5_000);
        Thread.sleep(300);
        shot(window, "26-groups");
        pressDrawn(root(window), "GroupsMap", "docker");
        waitFor("who is in it", () -> texts().contains("lea") && texts().contains("alex"), 5_000);
        check("with its number", texts().contains("gid " + sudo("getent group docker | cut -d: -f3").strip()));
        shot(window, "27-group");
        pressBeside("lea", t("take out"));
        waitFor("it asks", () -> texts().contains(t("take {0} out of {1}?", "lea", "docker")), 5_000);
        act(() -> lastButton(t("take out")).fire());
        waitFor("lea is out of it", () -> !sudo("id -nG lea").contains("docker"), 20_000);
        waitFor("and out of the window, which stays", () -> texts().contains(t("add somebody")) && !texts().contains(t("take {0} out of {1}?",
                "lea", "docker")) && beside("lea", t("take out")) == null, 30_000);
        closeSheet();
    }

    private static void aGroupIsMade() throws Exception {
        pressDrawn(root(window), "GroupsMap", t("new group"));
        waitFor("its name is asked for", () -> field(root(window), "") != null, 5_000);
        act(() -> field(root(window), "").setText("shop-devs"));
        press(root(window), t("make it"));
        waitFor("then who is in it", () -> texts().contains(t("add to {0}", "shop-devs")), 30_000);
        shot(window, "28-add");
        pressTile(root(window), "lea");
        waitFor("lea is", () -> beside("lea", t("take out")) != null, 30_000);
        check("says the server", sudo("id -nG lea").contains("shop-devs"));
    }

    private static void aFolderIsShared() throws Exception {
        sudo("mkdir -p /srv/shop/web; echo hello > /srv/shop/web/index.html; chown -R root:root /srv/shop; chmod -R go-w /srv/shop");
        press(root(window), t("share a folder"));
        waitFor("which one", () -> field(root(window), "/srv/…") != null, 5_000);
        act(() -> {
            field(root(window), "/srv/…").setText("/srv/shop");
            field(root(window), "/srv/…").fireEvent(key(KeyCode.ENTER));
        });
        waitFor("what it is now", () -> texts().contains("r-x") || texts().contains("root  rwx"), 20_000);
        shot(window, "29-share");
        press(root(window), t("give it to {0}", "shop-devs"));
        waitFor("it is said", () -> texts().contains(t("{0} belongs to {1}", "/srv/shop", "shop-devs")), 30_000);
        check("says the server", sudo("stat -c '%G %A' /srv/shop/web").strip().startsWith("shop-devs drwxrws"));
        check("lea can write there", sudo("su - lea -c 'touch /srv/shop/web/new && stat -c %G /srv/shop/web/new'").strip().equals("shop-devs"));
        closeSheet();
        back();
        check("still no news of what was done from here", !news());
    }

    private static void whatSomebodyElseChanged() throws Exception {
        sudo("cat /root/keys/ci-runner.pub >> /home/lea/.ssh/authorized_keys; useradd -m -s /bin/bash guest; usermod -aG sudo guest");
        readAgain();
        waitFor("what somebody else did is told", UsersOnServer::news, 30_000);
        check("the key, and the account", now().contains(t("key added: {0}", "ci-runner")) && now().contains("guest"));
        shot(window, "30-news");
        pressDrawn(root(window), "NowPanel", t("all is well"));
        waitFor("it is put away", () -> !news(), 5_000);
        readAgain();
        Thread.sleep(2_500);
        check("and stays away", !news());
    }

    /** The shell of the server under the map, and the key that belongs to it. */
    private static void aShellUnderTheMap() throws Exception {
        open("lea");
        pressTool(t("shell"));
        waitFor("a shell is under the map", () -> onScreen("ServerConsole"), 5_000);
        Thread.sleep(400);
        shot(window, "31-shell");
        act(() -> Event.fireEvent(find(root(window), "ServerConsole"), key(KeyCode.ESCAPE)));
        check("Escape typed there is the shell's", onScreen("PersonRoute"));
        press(root(window), t("close"));
        waitFor("its own word closes it", () -> !onScreen("ServerConsole"), 5_000);
        pressTool(t("shell"));
        waitFor("a shell is under the map", () -> onScreen("ServerConsole"), 5_000);
        pressTool(t("shell"));
        check("the same word puts it away", !onScreen("ServerConsole"));
        back();
        check("Escape typed on the map lets go of lea", onScreen("NowPanel") && !onScreen("PersonRoute"));
        open("lea");
        press(root(window), "\u2039 " + t("back"));
        waitFor("so does the word on the edge of the panel", () -> onScreen("NowPanel") && !onScreen("PersonRoute"), 5_000);
        check("which is gone with it", button(root(window), "\u2039 " + t("back")) == null);
        open("lea");
        ScreenDriver.pressBeside(root(window), "PeopleMap");
        waitFor("and a click where nobody is drawn", () -> onScreen("NowPanel") && !onScreen("PersonRoute"), 5_000);
        press(root(window), t("groups"));
        waitFor("the groups", () -> onScreen("GroupsMap"), 5_000);
        ScreenDriver.pressBack(root(window), "GroupsMap");
        waitFor("the mouse goes back to the map", () -> onScreen("PeopleMap") && !onScreen("GroupsMap"), 5_000);
    }

    /** The small one, as the network screen opens it: a click on somebody opens this screen on them. */
    private static void theMapOverAnotherScreen() throws Exception {
        SshConnection connection = reach();
        RootSession rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        List<Window> before = fx(() -> List.copyOf(Window.getWindows()));
        window = fx(() -> {
            Stage stage = new Stage();
            Scene scene = new Scene(Scenery.behind(new StackPane(UsersMini.open(connection, new CommandService(), rights, stage::hide))), 1365, 732, Color.web(
                    "#050508"));
            stage.setScene(scene);
            stage.show();
            return stage;
        });
        waitFor("everybody is on the small map", () -> people().containsAll(List.of("alex", "lea", "sam")), 30_000);
        Thread.sleep(400);
        shot(window, "32-mini");
        PeopleMap small = (PeopleMap) find(root(window), "PeopleMap");
        check("and nobody is cut", fx(() -> small.content(small.getWidth()) <= small.getHeight() + 1));
        pressDrawn(root(window), "PeopleMap", "alex");
        waitFor("the whole screen opens", () -> fx2(() -> Window.getWindows().stream().anyMatch(one -> one instanceof Stage && !before.contains(
                one) && one != window)), 10_000);
        window = fx(() -> (Stage) Window.getWindows().stream().filter(one -> one instanceof Stage && !before.contains(one) && one != window)
                .findFirst().orElseThrow());
        waitFor("on alex", () -> person().contains("alex"), 30_000);
    }

    /** The screen reads by itself too, and its button is away while it does. */
    private static void readAgain() throws Exception {
        long until = System.currentTimeMillis() + 15_000;
        while (button(root(window), t("re-read")) == null && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        press(root(window), t("re-read"));
    }

    // What the screen holds

    private static UsersScope scope() {
        return (UsersScope) find(root(window), "UsersScope");
    }

    /** Shows the way of somebody, from wherever the screen is. */
    private static void open(String name) throws Exception {
        if (onScreen("GroupsMap")) {
            press(root(window), t("groups"));
        }
        if (!person().contains(name)) {
            pressDrawn(root(window), "PeopleMap", name);
            waitFor("the way of " + name, () -> person().contains(name), 5_000);
        }
        Thread.sleep(200);
    }

    /** Nobody's way, and the map. */
    private static void back() throws Exception {
        if (onScreen("PersonRoute")) {
            act(() -> Event.fireEvent(find(root(window), onScreen("GroupsMap") ? "GroupsMap" : "PeopleMap"), key(KeyCode.ESCAPE)));
        }
        if (onScreen("GroupsMap")) {
            press(root(window), t("groups"));
        }
        Thread.sleep(200);
    }

    private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }

    /** What a sentence says before what it is about. */
    private static String start(String sentence) {
        return sentence.replaceAll("\\{0}.*", "").strip() + " ";
    }

    private static boolean onScreen(String page) {
        return fx2(() -> find(root(window), page) != null);
    }

    private static boolean news() {
        return now().contains(t("all is well"));
    }

    /** The button with these words on the line that has these others. */
    private static Button beside(String others, String words) {
        return ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Label label && shown(label) && others.equals(label
                .getText())).map(node -> {
                    for (Node up = node.getParent(); up != null; up = up.getParent()) {
                        if (up instanceof HBox line) {
                            for (Node one : line.getChildren()) {
                                if (one instanceof Button button && shown(button) && words.equals(button.getText())) {
                                    return button;
                                }
                            }
                        }
                    }
                    return null;
                }).filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    private static void pressBeside(String others, String words) throws Exception {
        act(() -> beside(others, words).fire());
    }

    /** A word of the bar over the map: the console has a tab with the same one. */
    private static void pressTool(String words) throws Exception {
        press((Parent) fx(() -> ScreenDriver.all(root(window)).stream().filter(node -> node.getStyleClass().contains("redis-actions")).findFirst()
                .orElseThrow()), words);
    }

    /** The one that is over the others. */
    private static Button lastButton(String words) {
        List<Button> all = ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Button button && shown(button)
                && words.equals(button.getText())).map(node -> (Button) node).toList();
        return all.get(all.size() - 1);
    }

    private static void closeSheet() throws Exception {
        act(() -> ScreenDriver.all(root(window)).stream().filter(node -> node.getStyleClass().contains("kcard-close") && shown(node))
                .findFirst().ifPresent(node -> ((Button) node).fire()));
    }

    private static TextArea letter() {
        return (TextArea) ScreenDriver.all(root(window)).stream().filter(node -> node instanceof TextArea area && shown(area)
                && area.getText() != null && area.getText().contains("ssh ")).findFirst().orElse(null);
    }

    private static List<PasswordField> passwords() {
        return ScreenDriver.all(root(window)).stream().filter(node -> node instanceof PasswordField && shown(node)).map(node ->
                (PasswordField) node).toList();
    }

    /** All that is written on the window, the drawings apart; a space that ties two words is a space. */
    private static String texts() {
        return fx2(() -> ScreenDriver.texts(root(window))).replace('\u00a0', ' ');
    }

    /** The same from the thread of the window, or from any other. */
    private static <T> T fx2(java.util.concurrent.Callable<T> what) {
        try {
            return Platform.isFxApplicationThread() ? what.call() : fx(what);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The words of a drawing, read where it is drawn. */
    private static List<String> words(String drawing) {
        return fx2(() -> drawn(root(window), drawing));
    }

    private static List<String> people() {
        return words("PeopleMap");
    }

    private static List<String> person() {
        return words("PersonRoute");
    }

    private static List<String> now() {
        return words("NowPanel");
    }

    private static List<String> groups() {
        return words("GroupsMap");
    }

    /** What the window of what somebody did tells. */
    private static List<String> lines() {
        return words("Lines");
    }

    // The server

    /** What this gives for somebody who signs in with a key of the lab. */
    private static String as(String key, String account, String command) {
        return sudo("timeout 10 ssh -q -i '/root/keys/" + key + "' -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null"
                + " -o BatchMode=yes " + account + "@127.0.0.1 " + command + " </dev/null").strip();
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(1)).output();
    }

    /** Signs in as soon as the server answers. */
    private static SshConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget("deploy", "127.0.0.1", port),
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
