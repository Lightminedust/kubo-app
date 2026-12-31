package com.kubo.ui.connection;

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
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.connection.ServerConnection;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.KnownHosts;
import com.kubo.keys.KeyRing;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The first screen, in a real window, against throwaway SSH servers: a command that is pasted, a server nobody trusted yet, a wrong password,
 * one that is kept, a key made there, a server that only takes keys, one whose own key changed, those that ssh knows already, one behind
 * another, one that is silent.
 *
 * <p>Run with {@code gradlew connectionTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/connection-test.
 * The network of this computer is never searched.
 */
public final class WayOnServer {

    private static final String IMAGE = "kubo-way-test";
    private static final String NETWORK = "kubo-way-net";
    private static final String FRONT = "kubo-way-front";
    private static final String BEHIND = "kubo-way-behind";
    private static final int PORT = 2451;
    private static final String PLACE = "deploy@127.0.0.1:" + PORT;

    private static Stage main;
    private static ConnectionView view;
    private static final AtomicReference<ServerConnection> GIVEN = new AtomicReference<>();

    private WayOnServer() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, args[1]);
            }
            clean();
            DataLab.must(60, "docker", "network", "create", NETWORK);
            DataLab.must(60, "docker", "run", "-d", "--name", FRONT, "--hostname", "shop-front", "--network", NETWORK, "-p", "127.0.0.1:" + PORT
                    + ":22", IMAGE);
            DataLab.must(60, "docker", "run", "-d", "--name", BEHIND, "--hostname", "shop-db", "--network", NETWORK, IMAGE);
            nothingSavedYet();
            aCommandThatIsPasted();
            aServerNobodyTrusted();
            itIsKept();
            aKeyMadeHere();
            onlyKeys();
            itsOwnKeyChanged();
            knownToSsh();
            signedByAnAuthority();
            behindAnother();
            silence();
            removed();
            books();
            updates();
            anotherLanguage();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (main != null) {
                shot(main, "99-broke");
            }
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                clean();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void clean() {
        DataLab.run(60, "docker", "rm", "-f", "-v", FRONT, BEHIND);
        DataLab.run(60, "docker", "network", "rm", NETWORK);
    }

    // The page

    private static void open() throws Exception {
        if (main == null) {
            main = fx(() -> {
                Stage stage = new Stage();
                Scene scene = new Scene(KuboWindow.install(stage, new StackPane()), 1365, 767, Color.web("#0a0a0f"));
                stage.setScene(scene);
                stage.show();
                return stage;
            });
        }
        act(() -> {
            if (view != null) {
                view.shutdown();
            }
            GIVEN.set(null);
            view = new ConnectionView();
            view.setOnConnected(GIVEN::set);
            ((KuboWindow) main.getScene().getRoot()).setContent(com.kubo.ui.look.Scenery.behind(view));
        });
        waitFor("the saved servers are open", () -> SessionStore.standard().ready(), 20_000);
        Thread.sleep(400);
    }

    private static Parent page() {
        return root(main);
    }

    private static AccessPane form() {
        try {
            return (AccessPane) fieldOf(view, "form");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object of(String name) {
        try {
            return fieldOf(form(), name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void type(String field, String words) throws Exception {
        act(() -> {
            TextField its = (TextField) of(field);
            its.requestFocus();
            its.setText(words);
        });
    }

    private static List<String> map() {
        return words("WayMap");
    }

    /** Read on the thread that draws, never while it does. */
    private static List<String> words(String drawing) {
        try {
            return Platform.isFxApplicationThread() ? drawn(page(), drawing) : fx(() -> drawn(page(), drawing));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The connection the page gave, closed once it was seen to work. */
    private static void works(String who) throws Exception {
        waitFor("it is open", () -> GIVEN.get() != null, 20_000);
        ServerConnection open = GIVEN.getAndSet(null);
        if (open != null) {
            check("and it is " + who, open.exec("echo $(whoami)@$(hostname)").output().strip().equals(who));
            open.close();
        }
    }

    // What is tried

    private static void nothingSavedYet() throws Exception {
        open();
        check("with nothing saved, a new server is asked for", map().contains(t("new server")) && form().target().isEmpty());
        waitFor("this computer is named with the network it is on", () -> String.join(" ", map()).length() > 20, 5_000);
        check("nothing says that a server opens", drawnConnects() == 0);
        shot(main, "01-nothing-yet");
        press(page(), t("connect"));
        check("no address, no attempt", texts(page()).contains(t("address: user@host or user@host:port")));
    }

    private static long drawnConnects() {
        return map().stream().filter(t("connect")::equals).count();
    }

    private static void aCommandThatIsPasted() throws Exception {
        type("target", "ssh -o StrictHostKeyChecking=no -p " + PORT + " deploy@127.0.0.1");
        waitFor("a pasted command is taken apart", () -> form().target().equals(PLACE), 3_000);
        act(() -> ((PasswordField) of("password")).requestFocus());
        waitFor("whether it answers is said before anybody signs in", () -> texts(form()).contains("Debian 12"), 8_000);
        check("and that its key was never seen", texts(form()).contains(t("never seen")));
        check("the command it stands for", texts(form()).contains("$ ssh -p " + PORT + " deploy@127.0.0.1"));
        check("it is on the map as it is typed", map().contains(PLACE));
        shot(main, "02-pasted");
        press(page(), t("connect"));
        check("no password, no attempt", texts(form()).contains(t("type the password")));
    }

    private static void aServerNobodyTrusted() throws Exception {
        type("password", "not-the-password");
        press(page(), t("connect"));
        waitFor("its key is shown first", () -> button(page(), t("trust it")) != null && shown(button(page(), t("trust it"))), 10_000);
        String real = DataLab.run(20, "docker", "exec", FRONT, "ssh-keygen", "-lvf", "/etc/ssh/ssh_host_ed25519_key.pub");
        HostKeyPane pane = (HostKeyPane) find(page(), "HostKeyPane");
        String print = ScreenDriver.all(pane).stream().filter(one -> one instanceof TextField).map(one -> ((TextField) one).getText()).findFirst()
                .orElse("");
        check("the fingerprint is the server's own: " + print, !print.isEmpty() && real.contains("SHA256:" + print));
        check("and so is its picture", real.replace("\r", "").contains("|" + String.join("|\n|", KeyArt.lines("SHA256:" + print)) + "|"));
        shot(main, "03-unknown-key");
        press(page(), t("reject"));
        waitFor("refused, nothing goes on", () -> texts(form()).contains(t("host key rejected")), 8_000);
        check("and it is not trusted", KnownHosts.standard().of("127.0.0.1", PORT).isEmpty());

        type("password", "not-the-password");
        press(page(), t("connect"));
        waitFor("it is asked again", () -> button(page(), t("trust it")) != null && shown(button(page(), t("trust it"))), 10_000);
        press(page(), t("trust it"));
        waitFor("a wrong password is refused", () -> texts(form()).contains(t("sign-in refused")), 15_000);
        check("the server takes a password, and says so", texts(form()).contains(t("the server takes: {0}", "").strip()));
        check("the password is typed again at once", fx(() -> main.getScene().getFocusOwner() == of("password")));
        check("nothing was saved", SessionStore.standard().list().isEmpty());
        shot(main, "04-refused");
    }

    private static void itIsKept() throws Exception {
        type("password", DataLab.PASSWORD);
        act(() -> ((com.kubo.ui.Sheet.Check) of("remember")).put(true));
        press(page(), t("connect"));
        works("deploy@shop-front");
        List<SavedSession> kept = SessionStore.standard().list();
        check("it is saved with its password", kept.size() == 1 && kept.get(0).remembersSecret() && kept.get(0).target().toString().equals(PLACE));
        SessionStore.standard().called("127.0.0.1", PORT, "shop-front");
        open();
        waitFor("back on the page it is on the map", () -> map().contains("shop-front"), 5_000);
        check("and a new server is asked for all the same", form().target().isEmpty() && texts(form()).contains(t("new server")));
        check("with nothing said of what is not typed yet", !texts(form()).contains(t("host key")) || !shownText(t("host key")));
        lastUsed();
        waitFor("a click on it puts it in the form", () -> form().target().equals(PLACE), 5_000);
        waitFor("on the map with what it answers", () -> map().stream().anyMatch(one -> one.contains("Debian 12")), 8_000);
        waitFor("by the key it is known by", () -> texts(form()).contains(t("known")), 5_000);
        shot(main, "05-saved");
        pressDrawn(page(), "WayMap", t("connect"));
        works("deploy@shop-front");
    }

    private static void aKeyMadeHere() throws Exception {
        open();
        press(page(), t("my keys"));
        waitFor("the keys open", () -> find(page(), "KeysSheet") != null, 5_000);
        press(page(), t("new key"));
        shot(main, "06-new-key");
        press(page(), t("make the key"));
        waitFor("a key is made", () -> KeyRing.standard().list().size() == 1, 20_000);
        KeyRing.Entry key = KeyRing.standard().list().get(0);
        Thread.sleep(300);
        check("it opens nothing yet", words("KeysMap").contains(t("opens nothing yet")));
        DataLab.feed(key.publicLine() + "\n", "docker", "exec", "-i", FRONT, "sh", "-c",
                "mkdir -p /home/deploy/.ssh && cat > /home/deploy/.ssh/authorized_keys && chown -R deploy:deploy /home/deploy/.ssh "
                        + "&& chmod 700 /home/deploy/.ssh && chmod 600 /home/deploy/.ssh/authorized_keys");
        press(page(), t("sign in with it"));
        type("target", PLACE);
        waitFor("it is in the form", () -> form().auth() == Auth.KEY && KeysSheet.same(form().keyFile(), key.privateFile()), 5_000);
        press(page(), t("connect"));
        works("deploy@shop-front");
        check("saved with its key, beside the one with a password", SessionStore.standard().list().size() == 2);
        SessionStore.standard().called("127.0.0.1", PORT, "shop-front");
        open();
        press(page(), t("my keys"));
        waitFor("the key is drawn with the server it opens", () -> find(page(), "KeysSheet") != null
                && words("KeysMap").contains("shop-front"), 5_000);
        shot(main, "07-my-keys");
        press((Parent) find(page(), "KeysSheet"), "\u00d7");
        waitFor("and they close", () -> find(page(), "KeysSheet") == null, 5_000);
    }

    private static void onlyKeys() throws Exception {
        DataLab.must(20, "docker", "exec", FRONT, "sh", "-c", "printf 'PasswordAuthentication no\\nKbdInteractiveAuthentication no\\n' "
                + "> /etc/ssh/sshd_config.d/keys.conf && pkill -HUP -o sshd");
        Thread.sleep(700);
        open();
        SavedSession byPassword = SessionStore.standard().list().stream().filter(one -> one.auth() == Auth.PASSWORD).findFirst().orElseThrow();
        act(() -> pick(byPassword.id()));
        press(page(), t("connect"));
        waitFor("a server that only takes keys says so", () -> texts(form()).contains(t("the server takes: {0}", t("key"))), 15_000);
        shot(main, "08-only-keys");
        press(page(), t("sign in with a key"));
        check("and a word leads there", form().auth() == Auth.KEY);
        act(() -> ((TextField) of("keyFile")).setText(KeysSheet.home(KeyRing.standard().list().get(0).privateFile())));
        press(page(), t("connect"));
        works("deploy@shop-front");
        DataLab.must(20, "docker", "exec", FRONT, "sh", "-c", "rm /etc/ssh/sshd_config.d/keys.conf && pkill -HUP -o sshd");
    }

    private static void itsOwnKeyChanged() throws Exception {
        otherKeys();
        open();
        String before = known("127.0.0.1");
        lastUsed();
        press(page(), t("connect"));
        waitFor("another key than the one it is known by is refused", () -> shown(find(page(), "HostKeyPane"))
                && texts(find(page(), "HostKeyPane") instanceof Parent its ? its : page()).contains(t("the server's key changed")), 15_000);
        waitFor("both are shown", () -> texts((Parent) find(page(), "HostKeyPane")).contains(t("shown now"))
                && texts((Parent) find(page(), "HostKeyPane")).contains(t("known")), 5_000);
        shot(main, "09-changed-key");
        check("nothing was given", GIVEN.get() == null);
        press(page(), t("refuse"));
        waitFor("refused, nothing goes on", () -> shown(form()) && texts(form()).contains(t("host key changed")), 8_000);
        check("and it is known by the same key as before", known("127.0.0.1").equals(before) && GIVEN.get() == null);

        lastUsed();
        press(page(), t("connect"));
        waitFor("it is asked again", () -> asked(t("accept the new key")), 15_000);
        String real = DataLab.run(20, "docker", "exec", FRONT, "ssh-keygen", "-lf", "/etc/ssh/ssh_host_ed25519_key.pub");
        compared(before);
        check("what is not its key cannot be accepted", !asked(t("accept the new key")));
        compared(real);
        check("what the server says of it can", texts((Parent) find(page(), "HostKeyPane")).contains(t("the same key")));
        shot(main, "09b-compared");
        press(page(), t("accept the new key"));
        works("deploy@shop-front");
        check("accepted, it goes on, and it is the one known now", real.contains(known("127.0.0.1")) && !known("127.0.0.1").equals(before));
    }

    /** By another name than the one Kubo knows it by, in the file of ssh. */
    private static void knownToSsh() throws Exception {
        String name = "[localhost]:" + PORT;
        Path file = Path.of(System.getProperty("user.home"), ".ssh", "known_hosts");
        Files.createDirectories(file.getParent());
        String others = "# mine\n192.0.2.9 " + hostKey() + "\n";
        Files.writeString(file, others + name + " " + hostKey() + " shop\n");
        String text = Files.readString(file);
        byLocalhost();
        works("deploy@shop-front");
        check("a server ssh knows is not asked about, and its file is only read", Files.readString(file).equals(text));

        otherKeys();
        byLocalhost();
        waitFor("a key that is not the one ssh wrote is shown", () -> asked(t("accept the new key")), 15_000);
        check("with where that one is written", texts((Parent) find(page(), "HostKeyPane")).contains("~/.ssh/known_hosts:3"));
        shot(main, "09c-known-to-ssh");
        press(page(), t("refuse"));
        waitFor("refused", () -> shown(form()) && texts(form()).contains(t("host key changed")), 8_000);
        check("nothing was written", Files.readString(file).equals(text));

        byLocalhost();
        waitFor("asked again", () -> asked(t("accept the new key")), 15_000);
        press(page(), t("accept the new key"));
        works("deploy@shop-front");
        check("accepted, ssh knows it too, and the rest of its file is as it was", Files.readString(file).equals(others + name + " " + hostKey()
                + " shop\n"));
        check("the file of before is kept beside", Files.readString(file.resolveSibling("known_hosts.old")).equals(text));
        byLocalhost();
        works("deploy@shop-front");
    }

    /** A real certificate of OpenSSH: what its authority signed is known by it, without a line for each server. */
    private static void signedByAnAuthority() throws Exception {
        DataLab.must(30, "docker", "exec", FRONT, "sh", "-c", "ssh-keygen -q -t ed25519 -N '' -C shop-ca -f /root/ca && ssh-keygen -q "
                + "-s /root/ca -I shop-front -h -n localhost /etc/ssh/ssh_host_ed25519_key.pub && echo 'HostCertificate "
                + "/etc/ssh/ssh_host_ed25519_key-cert.pub' > /etc/ssh/sshd_config.d/cert.conf && pkill -HUP -o sshd");
        String authority = DataLab.run(20, "docker", "exec", FRONT, "cat", "/root/ca.pub").strip();
        Thread.sleep(700);
        Path file = Path.of(System.getProperty("user.home"), ".ssh", "known_hosts");
        // Neither ssh nor Kubo knows its own key by this name any more.
        Path own = Path.of(System.getProperty("user.home"), ".kubo", "known_hosts");
        Files.delete(own);
        Files.writeString(file, "@cert-authority [localhost]:* " + authority + "\n");
        byLocalhost();
        works("deploy@shop-front");
        check("signed by an authority ssh knows, it is not asked about, and nothing is written for it", !Files.exists(own));

        Files.writeString(file, "@cert-authority [localhost]:* " + hostKey() + "\n");
        byLocalhost();
        waitFor("signed by one nobody knows, it is asked about", () -> asked(t("trust it")), 15_000);
        String real = DataLab.run(20, "docker", "exec", FRONT, "ssh-keygen", "-lf", "/etc/ssh/ssh_host_ed25519_key.pub");
        compared(real);
        check("by the key of the server itself", texts((Parent) find(page(), "HostKeyPane")).contains(t("the same key")));
        press(page(), t("trust it"));
        works("deploy@shop-front");
        Files.delete(file);
        byLocalhost();
        works("deploy@shop-front");
        DataLab.must(20, "docker", "exec", FRONT, "sh", "-c", "rm /etc/ssh/sshd_config.d/cert.conf && pkill -HUP -o sshd");
        Thread.sleep(700);
        for (SavedSession one : SessionStore.standard().list()) {
            if (one.target().toString().contains("localhost")) {
                SessionStore.standard().delete(one.id());
            }
        }
        open();
        lastUsed();
        press(page(), t("connect"));
        waitFor("the same key by another name is said to be known", () -> asked(t("trust it")) && texts((Parent) find(page(), "HostKeyPane"))
                .contains("[localhost]:" + PORT), 15_000);
        press(page(), t("trust it"));
        works("deploy@shop-front");
    }

    private static void byLocalhost() throws Exception {
        open();
        press(page(), t("new connection"));
        type("target", "deploy@localhost:" + PORT);
        type("password", DataLab.PASSWORD);
        press(page(), t("connect"));
    }

    private static boolean asked(String button) {
        return button(page(), button) != null && shown(button(page(), button));
    }

    private static void compared(String words) throws Exception {
        act(() -> ((TextField) page().lookup("#compared")).setText(words.strip()));
    }

    private static String known(String host) throws Exception {
        return KnownHosts.standard().of(host, PORT).get(0).key().fingerprint();
    }

    /** The sort and the key, as they are written in a known_hosts. */
    private static String hostKey() {
        String[] words = DataLab.run(20, "docker", "exec", FRONT, "cat", "/etc/ssh/ssh_host_ed25519_key.pub").strip().split("\\s+");
        return words[0] + " " + words[1];
    }

    /** As a server that was installed again: the image makes its keys when there are none. */
    private static void otherKeys() throws Exception {
        DataLab.must(20, "docker", "exec", FRONT, "sh", "-c", "rm /etc/ssh/ssh_host_*");
        DataLab.must(30, "docker", "restart", "-t", "1", FRONT);
        // Making them takes the time it takes: it is up once it says so.
        waitFor("the server is up again", () -> {
            try (java.net.Socket line = new java.net.Socket("127.0.0.1", PORT)) {
                line.setSoTimeout(1000);
                return line.getInputStream().read() == 'S';
            } catch (java.io.IOException e) {
                return false;
            }
        }, 30_000);
    }

    private static void behindAnother() throws Exception {
        open();
        press(page(), t("new connection"));
        type("target", "deploy@" + BEHIND);
        type("jump", PLACE);
        type("password", DataLab.PASSWORD);
        press(page(), t("connect"));
        waitFor("one behind another shows its own key", () -> button(page(), t("trust it")) != null && shown(button(page(), t("trust it"))),
                15_000);
        press(page(), t("trust it"));
        works("deploy@shop-db");
        open();
        waitFor("it hangs from the one it goes through", () -> {
            WayPlan plan = plan();
            return plan != null && plan.bands().stream().flatMap(band -> band.spots().stream()).anyMatch(one -> one.from() >= 0
                    && one.way().title().equals(BEHIND));
        }, 5_000);
        shot(main, "10-behind-another");
    }

    /** As a click on it does. */
    private static void pick(String id) {
        try {
            ((WayMap.Hands) fieldOf(find(page(), "WayMap"), "hands")).pick(id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static WayPlan plan() {
        try {
            return (WayPlan) fieldOf(find(page(), "WayMap"), "plan");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void silence() throws Exception {
        press(page(), t("new connection"));
        // An address kept for examples: nobody is there.
        type("target", "deploy@192.0.2.7");
        type("password", "anything");
        press(page(), t("connect"));
        waitFor("it goes on", () -> button(page(), t("cancel")) != null && shown(button(page(), t("cancel"))), 5_000);
        Thread.sleep(600);
        shot(main, "11-reaching");
        press(page(), t("cancel"));
        check("given up on at once", button(page(), t("cancel")) == null && button(page(), t("connect")) != null);
        waitFor("nothing answers there, says the map or the form", () -> texts(form()).contains(t("no answer")), 12_000);

        DataLab.must(30, "docker", "stop", "-t", "1", FRONT);
        press(page(), t("re-read"));
        waitFor("a server that stopped is seen on the map", () -> map().stream().anyMatch(one -> one.equals(t("port {0} closed", PORT))
                || one.equals(t("no answer"))), 12_000);
        shot(main, "12-stopped");
        DataLab.must(30, "docker", "start", FRONT);
    }

    private static void removed() throws Exception {
        int before = SessionStore.standard().list().size();
        open();
        lastUsed();
        press(page(), t("remove"));
        check("said once, nothing is removed", SessionStore.standard().list().size() == before);
        press(page(), t("keep it"));
        press(page(), t("remove"));
        press(page(), t("remove it"));
        check("said twice, it is", SessionStore.standard().list().size() == before - 1);
        shot(main, "13-removed");
    }

    /** The one that was opened last, as a click on it does. */
    private static void lastUsed() throws Exception {
        String id = SessionStore.standard().list().stream().max(java.util.Comparator.comparingLong(SavedSession::lastUsedMillis)).orElseThrow().id();
        act(() -> pick(id));
    }

    private static boolean shownText(String words) {
        return page().lookupAll(".label").stream().anyMatch(one -> one instanceof javafx.scene.control.Label its && its.getText().equals(words)
                && shown(its));
    }

    // What lies over the page

    private static void books() throws Exception {
        open();
        press(page(), t("library"));
        waitFor("the library opens on its map", () -> words("BookMap").contains(t("a server")), 5_000);
        Thread.sleep(400);
        shot(main, "14-library");
        java.util.List<String> chapters = com.kubo.library.Book.load("library", com.kubo.i18n.Words.language().code()).chapters().stream()
                .map(com.kubo.library.Book.Chapter::label).toList();
        check("every chapter is on it", words("BookMap").containsAll(chapters.subList(0, 12)));
        pressDrawn(page(), "BookMap", chapters.get(8));
        waitFor("a click opens a chapter", () -> texts(page()).contains(com.kubo.library.Book.load("library", com.kubo.i18n.Words.language().code())
                .chapters().get(8).title()), 5_000);
        TextField find = (TextField) fieldOf(find(page(), "BookSheet"), "find");
        act(() -> {
            find.requestFocus();
            find.setText("wireguard");
        });
        waitFor("words are found in it", () -> words("BookHits").stream().anyMatch(one -> one.equalsIgnoreCase("WireGuard")), 5_000);
        Thread.sleep(300);
        shot(main, "15-found");
        press(page(), t("what's new"));
        waitFor("the versions are one click away", () -> words("BookMap").contains("1.7.0"), 5_000);
        Thread.sleep(400);
        shot(main, "16-news");
        press((Parent) find(page(), "BookSheet"), "\u00d7");
        waitFor("and it closes", () -> find(page(), "BookSheet") == null, 5_000);
        press(page(), t("help and support"));
        waitFor("the studio and every way to it", () -> words("GemmieMap").containsAll(List.of("GEMMIE", "r/Gemmie", t("share Kubo"))), 5_000);
        shot(main, "17-gemmie");
        pressDrawn(page(), "GemmieMap", t("the message"));
        waitFor("the message is read again from there", () -> find(page(), "ThanksSheet") != null, 5_000);
        Thread.sleep(300);
        shot(main, "18-message");
        press((Parent) find(page(), "ThanksSheet"), t("close"));
        waitFor("and closed", () -> find(page(), "ThanksSheet") == null, 5_000);
    }

    private static void updates() throws Exception {
        com.kubo.ui.UpdateSteps.Answer[] answer = {com.kubo.ui.UpdateSteps.Answer.NOTHING};
        com.kubo.ui.UpdateController updates = fx(() -> com.kubo.ui.UpdateSteps.against(main, answer));
        act(() -> {
            view.setOnCheckUpdates(updates::checkManually);
            updates.setOnFound(view::update);
        });
        pressDrawn(page(), "AboutPane", t("updates"));
        waitFor("no connection is told as such", () -> texts(page()).contains(t("no connection to {0}", "api.github.com")), 8_000);
        shot(main, "19-no-connection");
        answer[0] = com.kubo.ui.UpdateSteps.Answer.SAME;
        press(page(), t("try again"));
        waitFor("nothing newer is told", () -> texts(page()).contains(t("up to date")), 8_000);
        shot(main, "20-up-to-date");
        press((Parent) find(page(), "Sheet"), "\u00d7");
        waitFor("it closes", () -> find(page(), "UpdateWay") == null, 3_000);
        answer[0] = com.kubo.ui.UpdateSteps.Answer.NEWER;
        pressDrawn(page(), "AboutPane", t("updates"));
        waitFor("a newer one is offered", () -> button(page(), t("download")) != null && words("UpdateWay").contains("1.9.0"), 8_000);
        shot(main, "21-newer");
        press(page(), t("download"));
        waitFor("brought over and checked", () -> button(page(), t("close and install")) != null && words("UpdateWay").contains(t("verified")),
                15_000);
        shot(main, "22-ready");
        press(page(), t("later"));
        waitFor("put off", () -> find(page(), "UpdateWay") == null, 3_000);
        check("nothing was installed", com.kubo.ui.UpdateSteps.untouched());
        check("the page still says there is one", words("AboutPane").contains(t("update")) && words("AboutPane").contains("1.9"));
        shot(main, "23-found");
        fx(() -> {
            updates.close();
            return null;
        });
    }

    private static void anotherLanguage() throws Exception {
        com.kubo.i18n.Words.Language before = com.kubo.i18n.Words.language();
        com.kubo.i18n.Words.Language other = before == com.kubo.i18n.Words.Language.FRENCH ? com.kubo.i18n.Words.Language.ENGLISH
                : com.kubo.i18n.Words.Language.FRENCH;
        boolean[] asked = new boolean[1];
        act(() -> view.setOnLanguage(() -> asked[0] = true));
        press(page(), other.nativeName());
        check("the other language is one click away", asked[0] && com.kubo.i18n.Words.language() == other);
        act(() -> com.kubo.i18n.Words.choose(before));
        act(view::shutdown);
    }
}
