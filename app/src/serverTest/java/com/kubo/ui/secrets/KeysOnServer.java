package com.kubo.ui.secrets;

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
import com.kubo.model.secrets.Secrets;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.PasswordField;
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
 * The keys screen itself, on a throwaway server that keeps keys and tokens in every way: read as a simple account and as root, each
 * cure and what the server says of it afterwards, a key that is tried, made, locked, and a token taken out of an address.
 *
 * <p>Run with {@code gradlew keysTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/keys-test.
 */
public final class KeysOnServer {

    private static final String MAP = "KeysMap";
    private static final String SIDE = "KeysSide";
    private static final String IMAGE = "kubo-keys-test";
    private static final String SERVER = "kubo-keys";
    private static final int PORT = 2461;

    private static SshConnection admin;
    private static CommandService commands;
    private static Stage stage;
    private static String token;

    private KeysOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[1]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        String server = SERVER + "-" + Words.language().name().toLowerCase(java.util.Locale.ROOT);
        try {
            start(folder, server);
            admin = reach("deploy");
            note(sudo(Files.readString(folder.resolve("keys.sh"))).strip());
            token = sudo("cat /root/token").strip();
            open();
            asDeploy();
            rights();
            aKeyIsTried();
            aTokenIsMoved();
            aKeyIsLocked();
            aNewKey();
            asRoot();
            nothingSecretWasSeen();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", server);
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    // What is tried

    private static void open() throws Exception {
        SshConnection connection = reach("deploy");
        commands = new CommandService();
        RootSession rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        act(() -> {
            KeysWindow.open(connection, commands, rights);
            stage = (Stage) Window.getWindows().stream().filter(one -> one instanceof Stage shown && shown.isShowing()
                    && find(root(shown), "KeysScope") != null).findFirst().orElseThrow();
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        waitFor("the keys are read", () -> read() != null, 30_000);
    }

    private static void asDeploy() throws Exception {
        shot(stage, "01-as-deploy");
        List<String> map = onScreen(MAP);
        check("each is on its wire", map.contains("id_ed25519") && map.contains("backup_ed25519") && map.contains("GITHUB_TOKEN"));
        check("the home of somebody else is said not read, and not empty",
                read().closed().contains("/home/lea") && !named("id_ed25519").owner().equals("lea"));
        check("a key the others can read is at risk", named("id_ed25519").tone() == Secrets.Tone.BAD);
        check("a key with a passphrase is well kept", named("locked_ed25519").tone() == Secrets.Tone.OK);
        check("a file its group alone reads says who that is", secret("/srv/shop-api/.env").lying().with().equals(List.of("deploy")));
        check("a group that holds nobody else shares nothing", secret("/srv/blog/.env").tone() == Secrets.Tone.OK);
        check("a token alone in an address is found too", secret("/srv/shop-web") != null
                && "github classic token".equals(secret("/srv/shop-web").facts().get("token")));
        check("and never told as a name", !read().toString().contains(token.substring(0, 12)));
        check("a key goes where the ssh config sends it", named("backup_ed25519").opens().equals("127.0.0.1"));

        act(() -> field(root(stage), t("find")).setText("locked"));
        check("found by a word", onScreen(MAP).contains("locked_ed25519") && !onScreen(MAP).contains("backup_ed25519"));
        act(() -> field(root(stage), t("find")).clear());
        pressDrawn(root(stage), MAP, t("at risk"));
        check("only those at risk", onScreen(MAP).contains("id_ed25519") && !onScreen(MAP).contains("locked_ed25519"));
        shot(stage, "02-at-risk");
        pressDrawn(root(stage), MAP, "\u2039 " + t("all of them"));
        check("and all of them again", onScreen(MAP).contains("backup_ed25519"));
    }

    /** What others can read is taken back, put back as it was, and taken again. */
    private static void rights() throws Exception {
        pick("id_ed25519");
        waitFor("what is wrong with it, beside it", () -> side().contains(t("everyone can read it")), 5_000);
        shot(stage, "03-one-key");
        pressDrawn(root(stage), SIDE, t("keep to its owner"));
        waitFor("only its owner reads it", () -> !named("id_ed25519").tooOpen(), 20_000);
        check("the server says so too", mode("/home/deploy/.ssh/id_ed25519").equals("600"));
        press(root(stage), "\u2039 " + t("back"));
        waitFor("what was done can be put back", () -> onScreen(SIDE).contains(t("put back")), 5_000);
        shot(stage, "04-put-back");
        pressDrawn(root(stage), SIDE, t("put back"));
        waitFor("it is as it was", () -> named("id_ed25519").tooOpen(), 20_000);
        check("with the rights it had", mode("/home/deploy/.ssh/id_ed25519").equals("644"));
        waitFor("those that only their owner uses are kept in one go", () -> onScreen(SIDE).contains(t("keep {0} to their owner", 2)), 5_000);
        pressDrawn(root(stage), SIDE, t("keep {0} to their owner", 2));
        waitFor("both are", () -> !named("id_ed25519").tooOpen() && !named("GITHUB_TOKEN").tooOpen(), 20_000);
        check("and the server says so", mode("/home/deploy/.ssh/id_ed25519").equals("600") && mode("/home/deploy/.bashrc").equals("600"));
        check("the file an application reads through its group was left alone", mode("/srv/shop-api/.env").equals("640"));
    }

    private static void aKeyIsTried() throws Exception {
        pick("backup_ed25519");
        pressDrawn(root(stage), SIDE, t("try it"));
        waitFor("the place it goes to says it opens", () -> onScreen(SIDE).contains(t("it opens")), 30_000);
        shot(stage, "05-tried");
        String half = new com.kubo.secrets.SecretsService(new com.kubo.command.RemoteRunner(admin, commands, null, CommandService.Origin.KEYS))
                .publicHalf(named("backup_ed25519"));
        check("its public half is the one of its file", half.equals(sudo("cat /home/deploy/.ssh/backup_ed25519.pub").strip()));
        pick("locked_ed25519");
        check("a locked key is not tried: its passphrase would be asked", !onScreen(SIDE).contains(t("try it")));
    }

    private static void aTokenIsMoved() throws Exception {
        check("the repository answers", answers("/srv/shop-api"));
        pick("shop-api");
        shot(stage, "06-token");
        pressDrawn(root(stage), SIDE, t("move it out"));
        waitFor("no address of it holds a token", () -> secret("/srv/shop-api") == null, 40_000);
        check("the server says so too", !sudo("cat /srv/shop-api/.git/config").contains(token));
        check("git finds it in a file its owner alone reads", mode("/home/deploy/.git-credentials").equals("600")
                && sudo("cat /home/deploy/.git-credentials").contains(token));
        check("and the repository still answers", answers("/srv/shop-api"));

        String before = sudo("cat /home/deploy/.git-credentials");
        String config = sudo("cat /srv/blog/.git/config");
        pick("blog");
        pressDrawn(root(stage), SIDE, t("move it out"));
        waitFor("one that would no longer answer is put back", () -> texts(root(stage)).contains(t(
                "the repository did not answer that way: everything was put back")), 60_000);
        check("just as it was", sudo("cat /srv/blog/.git/config").equals(config) && sudo("cat /home/deploy/.git-credentials").equals(before));
        check("and it answers", answers("/srv/blog"));

        pick("shop-web");
        pressDrawn(root(stage), SIDE, t("move it out"));
        waitFor("a token without a name moves too", () -> secret("/srv/shop-web") == null, 40_000);
        check("and that repository answers", answers("/srv/shop-web"));
    }

    private static void aKeyIsLocked() throws Exception {
        pick("backup_ed25519");
        pressDrawn(root(stage), SIDE, t("lock it"));
        waitFor("the passphrase is asked for", () -> find(root(stage), "LockSheet") != null, 5_000);
        type("LockSheet", "one two three", "one two");
        check("nothing is sent as long as both are not the same", button(card("LockSheet"), t("lock it")) == null);
        type("LockSheet", "one two three", "one two three");
        shot(stage, "07-lock");
        press(card("LockSheet"), t("lock it"));
        waitFor("it asks for its passphrase now", () -> "yes".equals(named("backup_ed25519").facts().get("passphrase")), 30_000);
        String file = "/home/deploy/.ssh/backup_ed25519";
        check("it no longer opens without it", sudo("ssh-keygen -y -P '' -f " + file + " >/dev/null 2>&1 && echo open || echo shut").strip()
                .equals("shut"));
        check("and opens with it", sudo("ssh-keygen -y -P 'one two three' -f " + file + " >/dev/null 2>&1 && echo open || echo shut").strip()
                .equals("open"));
        check("its file is still its owner's", sudo("stat -c %U:%a " + file).strip().equals("deploy:600"));
        check("nothing of the passphrase stays behind", sudo("ls -A /home/deploy/.ssh").lines().noneMatch(name -> name.startsWith(".kubo")));
    }

    private static void aNewKey() throws Exception {
        press(root(stage), t("new key"));
        waitFor("where it goes is asked for", () -> field(root(stage), "github.com") != null, 5_000);
        check("with a name nobody has yet", field(root(stage), "id_ed25519").getText().equals("id_ed25519_2"));
        act(() -> field(root(stage), "github.com").setText("github.com"));
        check("the name follows", field(root(stage), "id_ed25519").getText().equals("github_ed25519"));
        shot(stage, "08-new-key");
        press(root(stage), t("make the key"));
        waitFor("the half to give is there", () -> texts(card("NewKeySheet")).contains("ssh-ed25519 "), 30_000);
        shot(stage, "09-made");
        String half = sudo("cat /home/deploy/.ssh/github_ed25519.pub").strip();
        check("the one of its file", texts(card("NewKeySheet")).replaceAll("\\s+", " ").contains(half));
        check("ssh sends it there", sudo("cat /home/deploy/.ssh/config")
                .contains("Host github.com\n    User git\n    IdentityFile ~/.ssh/github_ed25519"));
        check("and knows the host it goes to", sudo("cat /home/deploy/.ssh/known_hosts").contains("github.com ssh-ed25519"));
        check("its file is its owner's alone", mode("/home/deploy/.ssh/github_ed25519").equals("600") && mode("/home/deploy/.ssh").equals("700"));
        press(card("NewKeySheet"), t("close"));
        waitFor("the map has it, and where it goes", () -> named("github_ed25519") != null && named("github_ed25519").opens().equals("github.com"),
                20_000);

        press(root(stage), t("new key"));
        waitFor("another", () -> field(root(stage), "github.com") != null, 5_000);
        act(() -> field(root(stage), "github.com").setText("lea@backup:22"));
        press(root(stage), t("a passphrase"));
        type("NewKeySheet", "four five six", "four five six");
        press(root(stage), t("make the key"));
        waitFor("a place the ssh config has already is left as it is", () -> texts(card("NewKeySheet")).contains(t(
                "{0} was in the ssh config already, it was left as it is", "backup")), 30_000);
        check("really", sudo("grep -c '^Host backup' /home/deploy/.ssh/config").strip().equals("1"));
        press(card("NewKeySheet"), t("close"));
        waitFor("it is locked from the start", () -> named("backup_ed25519_2") != null
                && "yes".equals(named("backup_ed25519_2").facts().get("passphrase")), 20_000);
    }

    private static void asRoot() throws Exception {
        pressDrawn(root(stage), MAP, t("read as root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        act(() -> ScreenDriver.password(root(stage)).setText(DataLab.PASSWORD));
        press(root(stage), t("go ahead as root"));
        waitFor("every home is read", () -> read().me().equals("root") && read().closed().isEmpty(), 40_000);
        shot(stage, "10-as-root");
        check("a key that opens this same server says so", named("backup_ed25519").places().contains("ssh as lea"));
        check("the one that was picked still is, read again", side().contains("backup_ed25519") && scopeMapPicked().equals("backup_ed25519"));
        press(root(stage), "\u2039 " + t("back"));
        act(() -> scope().board().map().scrollForPreview(10_000));
        check("what proves the server is under its own name", onScreen(MAP).contains(t("the server itself")));
        press(root(stage), t("new key"));
        waitFor("for whom is asked for", () -> button(root(stage), "lea") != null, 5_000);
        press(root(stage), "lea");
        shot(stage, "11-for-somebody");
        press(root(stage), t("make the key"));
        waitFor("made", () -> texts(card("NewKeySheet")).contains("ssh-ed25519 "), 30_000);
        press(card("NewKeySheet"), t("close"));
        String its = sudo("stat -c %U:%a /home/lea/.ssh/id_ed25519_2").strip();
        check("it is theirs", its.equals("lea:600"));
        act(() -> {
            stage.setWidth(1100);
            stage.setHeight(660);
        });
        pick("backup_ed25519");
        shot(stage, "12-small");
    }

    /** Nothing of a token or a passphrase was drawn, written in the journal, or left in what was read. */
    private static void nothingSecretWasSeen() throws Exception {
        String journal = commands.getHistory().stream().map(entry -> entry.command() + " " + entry.output() + " " + entry.error())
                .reduce("", (a, b) -> a + "\n" + b);
        check("no token in the journal", !journal.contains(token) && !journal.isBlank());
        check("no passphrase either", !journal.contains("one two three") && !journal.contains("four five six")
                && !journal.contains(DataLab.PASSWORD));
        check("nor on the screen", !String.join(" ", onScreen(MAP)).contains(token) && !texts(root(stage)).contains(token));
    }

    // The screen

    private static KeysScope scope() {
        return stage == null ? null : (KeysScope) find(root(stage), "KeysScope");
    }

    private static Secrets read() {
        try {
            return scope() == null ? null : (Secrets) fieldOf(scope(), "read");
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static Secrets.Secret named(String name) {
        return read().secrets().stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    private static Secrets.Secret secret(String path) {
        return read().secrets().stream().filter(one -> one.path().equals(path)).findFirst().orElse(null);
    }

    private static void pick(String name) throws Exception {
        waitFor("nothing under way", () -> !busy(), 40_000);
        act(() -> scope().board().pick(name));
    }

    private static String scopeMapPicked() throws Exception {
        Secrets.Secret picked = (Secrets.Secret) fieldOf(scope().board().map(), "picked");
        return picked != null && read().secrets().contains(picked) ? picked.name() : "";
    }

    private static boolean busy() {
        try {
            return (boolean) fieldOf(scope(), "reading") || ((com.kubo.ui.Waiting) fieldOf(scope().board(), "waiting")).on();
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static void type(String card, String first, String second) throws Exception {
        act(() -> {
            List<PasswordField> fields = all(card(card)).stream().filter(node -> node instanceof PasswordField one && shown(one))
                    .map(PasswordField.class::cast).toList();
            fields.get(0).setText(first);
            fields.get(1).setText(second);
        });
    }

    private static javafx.scene.Parent card(String name) {
        return (javafx.scene.Parent) find(root(stage), name);
    }

    private static String side() {
        return String.join(" ", onScreen(SIDE));
    }

    private static List<String> onScreen(String drawing) {
        try {
            return fx(() -> drawn(root(stage), drawing));
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    // What the server says

    private static String mode(String file) {
        return sudo("stat -c %a " + file).strip();
    }

    private static boolean answers(String repository) {
        return sudo("su - deploy -c 'cd " + repository
                + " && GIT_TERMINAL_PROMPT=0 git ls-remote -q origin HEAD >/dev/null 2>&1 && echo yes || echo no'")
                .strip().endsWith("yes");
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(1)).output();
    }

    private static void start(Path folder, String server) throws Exception {
        if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
        DataLab.run(60, "docker", "rm", "-f", "-v", server);
        DataLab.must(60, "docker", "run", "-d", "--name", server, "--hostname", "shop-1", "-p", "127.0.0.1:" + port() + ":22", IMAGE);
    }

    private static int port() {
        return PORT + Words.language().ordinal();
    }

    /** Signs in as soon as the server answers. */
    private static SshConnection reach(String account) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget(account, "127.0.0.1", port()),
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
