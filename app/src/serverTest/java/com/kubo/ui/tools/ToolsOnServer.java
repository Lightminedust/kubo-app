package com.kubo.ui.tools;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.model.tools.Helper;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The programs Kubo works with, on a throwaway server that lacks nearly all of them: which would be of use there and why, what each one
 * takes before it is installed, one and several installed on a click, and what is said when apt refuses or ends badly. Its packages come
 * from a folder of the server: nothing is fetched.
 *
 * <p>Run with {@code gradlew toolsTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/tools-test.
 */
public final class ToolsOnServer {

    private static final String IMAGE = "kubo-packages-ubuntu";
    private static final String SERVER = "kubo-tools-test";
    private static final int PORT = 2372;

    private static Stage main;
    private static Server server;

    private ToolsOnServer() {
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
                DataLab.must(1800, "docker", "build", "-q", "-t", IMAGE, folder.toString());
            }
            DataLab.run(60, "docker", "rm", "-f", "-v", SERVER);
            DataLab.must(60, "docker", "run", "-d", "--name", SERVER, "--hostname", "shop-1", "--privileged", "--cgroupns=private",
                    "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + PORT + ":22", IMAGE);
            Path script = Files.createTempFile("kubo-tools", ".sh");
            Files.writeString(script, Files.readString(folder.resolve("make-tools.sh")).replace("\r", ""));
            DataLab.must(30, "docker", "cp", script.toString(), SERVER + ":/opt/make-tools.sh");
            Files.delete(script);
            open();
            DataLab.must(120, "docker", "exec", SERVER, "sh", "/opt/make-tools.sh");
            whatIsOfUse();
            onePicked();
            installed();
            several();
            badly();
            wayOut();
            elsewhere();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (main != null) {
                shot(main, "99-broke");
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
        waitFor("the session opens", () -> button(root(main), t("tools")) != null && !button(root(main), t("tools")).isDisabled(), 30_000);
    }

    /** A drawing is read where it is drawn, or half of it could be. */
    private static <T> T seen(java.util.concurrent.Callable<T> what) {
        try {
            return Platform.isFxApplicationThread() ? what.call() : fx(what);
        } catch (Exception why) {
            throw new IllegalStateException(why);
        }
    }

    private static Parent board() {
        return (Parent) find(root(main), "ToolBoard");
    }

    /** What stands beside the map, the lines that wrap put together again. */
    private static List<String> side() {
        return seen(() -> board() == null ? List.of() : drawn(board(), "ToolSide"));
    }

    private static String told() {
        return String.join(" ", side());
    }

    private static List<String> map() {
        return seen(() -> board() == null ? List.of() : drawn(board(), "ToolMap"));
    }

    private static String foot() {
        return seen(() -> board() == null ? "" : texts(board()).replace('\u00a0', ' '));
    }

    private static boolean has(List<String> words, String... all) {
        return words.containsAll(List.of(all));
    }

    /** Without root, only what the account may see is told; the rest is no reason. */
    private static void whatIsOfUse() throws Exception {
        long asked = System.currentTimeMillis();
        press(root(main), t("tools"));
        waitFor("the board is there at once, and says that it reads", () -> board() != null && find(board(), "Waiting").isVisible(), 1_000);
        waitFor("what would be of use is told", () -> side().contains(t("useful here")), 15_000);
        note("read in " + (System.currentTimeMillis() - asked) + " ms");
        shot(main, "01-opens");
        check("the server says what it is, and what installs", has(side(), "apt-get") && told().contains("Ubuntu 24.04"));
        check("nginx is here, with its version", has(map(), "nginx", "1.24.0"));
        check("every reason was found on the server", has(side(), "git", t("1 clone here"), "zstd", t("{0} {1} files", 3, ".zst"), "sqlite3",
                t("1 sqlite database"), "shellcheck", "node.js", t("1 javascript project")));
        check("what only root is told is no reason: no rule was read", !side().contains("ufw") && !side().contains("fail2ban"));
        check("no root, no word of it", !told().contains(t("not read")));
        for (String screen : Helper.SCREENS) {
            check("the screen is on the map: " + screen, map().contains(com.kubo.ui.ScreenSigns.of(screen).words()));
        }
    }

    /** One is picked: why, what for, what is run; apt does not know it, and there is a way out of that. */
    private static void onePicked() throws Exception {
        pressDrawn(board(), "ToolSide", "shellcheck");
        waitFor("why it is of use here, and where", () -> has(side(), t("found here"), t("{0} {1} files", 3, ".sh"))
                && told().contains("/usr/local/bin/"), 5_000);
        check("what for, and the command as one would type it", has(side(), t("mistakes of a script"), "apt-get install shellcheck"));
        waitFor("apt does not know it: in its own words", () -> foot().contains("Unable to locate package shellcheck"), 20_000);
        check("so there is nothing to install yet", button(board(), t("install {0}", "shellcheck")) == null);
        shot(main, "02-apt-refuses");
        press(board(), t("read its lists again"));
        waitFor("root is asked for, over the board", () -> password(board()) != null, 5_000);
        act(() -> password(board()).setText("not-the-password"));
        press(board(), t("go ahead as root"));
        waitFor("a wrong one is refused", () -> password(board()) != null && !password(board()).isDisabled()
                && !foot().contains("not-the-password") && find(board(), "SudoPrompt") != null, 10_000);
        Thread.sleep(500);
        act(() -> password(board()).setText(DataLab.PASSWORD));
        press(board(), t("go ahead as root"));
        waitFor("its lists are read, and what it takes is told", () -> foot().contains(t("1 package")) && foot().contains(t("before installing")),
                40_000);
        note(foot());
        check("what it weighs on the disk too", foot().contains(t("{0} on the disk", com.kubo.ui.scope.Format.bytes(1_229_000))));
        shot(main, "03-what-it-takes");
    }

    private static boolean on(String binary) {
        return !DataLab.run(20, "docker", "exec", SERVER, "sh", "-c", "command -v " + binary + " || true").isBlank();
    }

    private static void installed() throws Exception {
        check("nothing was installed by looking", !on("shellcheck"));
        press(board(), t("install {0}", "shellcheck"));
        waitFor("it is here, seen on the server itself", () -> on("shellcheck"), 40_000);
        waitFor("and on the board, with its version", () -> has(side(), t("here"), "0.10.0", "/usr/bin/shellcheck"), 20_000);
        shot(main, "04-installed");
        check("one way back, where it changed", button(board(), "\u2039 " + t("back")) != null);
        press(board(), "\u2039 " + t("back"));
        waitFor("what came is told, with what it opened", () -> has(side(), t("just installed"), "shellcheck",
                t("open {0}", com.kubo.ui.ScreenSigns.of("files").words())), 5_000);
        check("it is no longer proposed", !side().contains(t("{0} {1} files", 3, ".sh")));
        waitFor("root is on: open ports and refused passwords are told", () -> has(side(), "ufw", "fail2ban",
                t("{0} passwords refused in a day", 25)), 5_000);
        check("the password is in no command that is kept", server.commands().getHistory().stream().noneMatch(entry ->
                entry.command().contains(DataLab.PASSWORD) || entry.output().contains(DataLab.PASSWORD)));
        shot(main, "05-what-came");
    }

    /** Clicks on the box of one, on the map. */
    private static void tick(Helper helper) throws Exception {
        act(() -> {
            ToolMap map = (ToolMap) find(board(), "ToolMap");
            for (int i = 0; i < 40 && drawn(board(), "ToolMap").stream().noneMatch(helper.title()::equals); i++) {
                Event.fireEvent(map, new javafx.scene.input.ScrollEvent(javafx.scene.input.ScrollEvent.SCROLL, 9, 9, 9, 9, false, false, false,
                        false, false, false, 0, -40, 0, -40, javafx.scene.input.ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                        javafx.scene.input.ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            }
        });
        double wide = fx(() -> ((ToolMap) find(board(), "ToolMap")).wide(helper));
        ScreenDriver.pressNear(board(), "ToolMap", helper.title(), wide - 32 - 14, 7);
    }

    /** Several are ticked and go in one install; what comes along is told before. */
    private static void several() throws Exception {
        tick(Helper.GIT);
        tick(Helper.SQLITE);
        tick(Helper.ZIP);
        waitFor("the three are to be installed", () -> has(side(), t("to install"), "git", "sqlite3", "zip")
                && button(board(), t("install all {0}", 3)) != null,
                5_000);
        waitFor("what none of them is but comes along", () -> has(side(), t("comes along"), "shop-sql") && foot().contains(t("{0} packages", 4)),
                15_000);
        shot(main, "06-several");
        tick(Helper.ZIP);
        waitFor("one is let go of", () -> button(board(), t("install all {0}", 2)) != null && !side().contains("zip"), 5_000);
        press(board(), t("install all {0}", 2));
        waitFor("both came in one install", () -> has(side(), t("just installed"), "git", "sqlite3"), 60_000);
        check("and are on the server", on("git") && on("sqlite3") && !on("zip"));
        check("git is here: its clones come from github, and gh would read them", has(side(), "gh", t("1 clone from github")));
        shot(main, "07-both-came");
    }

    /** What apt cannot do is told in its words, and what it did badly is not called done. */
    private static void badly() throws Exception {
        pressDrawn(board(), "ToolMap", "mtr");
        waitFor("one needs something nobody offers", () -> foot().contains(t("apt refuses")) && foot().contains("nobody-has-it"), 20_000);
        check("no button to press for nothing", button(board(), t("install {0}", "mtr")) == null);
        shot(main, "08-nobody-has-it");
        pressDrawn(board(), "ToolMap", "whois");
        waitFor("another can be asked for", () -> button(board(), t("install {0}", "whois")) != null && foot().contains(t("1 package")), 20_000);
        press(board(), t("install {0}", "whois"));
        waitFor("it ends badly, and that is said", () -> foot().contains(t("here, and it ended badly")) || foot().contains(t("not installed")),
                60_000);
        note(foot());
        check("with the reason", foot().contains("whois") && foot().contains("error"));
        check("and a way to try again", button(board(), t("try again")) != null);
        shot(main, "09-ended-badly");
        DataLab.run(30, "docker", "exec", SERVER, "dpkg", "--remove", "--force-all", "whois");
    }

    private static void key(KeyCode code) throws Exception {
        act(() -> Event.fireEvent(board(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    private static void wayOut() throws Exception {
        key(KeyCode.ESCAPE);
        waitFor("Escape lets go of the one that is picked", () -> side().contains(t("useful here")), 5_000);
        pressDrawn(board(), "ToolSide", t("tick them all"));
        waitFor("all that is of use, ticked at once", () -> has(side(), t("to install"), "gh", "ufw", "fail2ban", "zstd", "node.js"), 5_000);
        check("what starts by itself is told, and what does not", has(side(), t("what changes"))
                && told().contains(t("starts now and with the server")));
        shot(main, "10-all-of-them");
        key(KeyCode.ESCAPE);
        waitFor("Escape lets go of them too", () -> side().contains(t("useful here")), 5_000);
        key(KeyCode.ESCAPE);
        waitFor("then it closes", () -> board() == null, 5_000);
        shot(main, "11-closed");
    }

    private static Stage window(String view) {
        return (Stage) Window.getWindows().stream().filter(one -> one instanceof Stage stage && stage != main && stage.isShowing()
                && find(root(stage), view) != null).findFirst().orElse(null);
    }

    /** From another screen, its own programs come first. */
    private static void elsewhere() throws Exception {
        act(() -> server.openScreen("network"));
        waitFor("the network opens", () -> window("NetworkScope") != null, 20_000);
        Stage network = window("NetworkScope");
        waitFor("with its button", () -> button(root(network), "tools") != null, 20_000);
        press(root(network), "tools");
        waitFor("the same board, its own programs first", () -> {
            Node board = find(root(network), "ToolBoard");
            List<String> words = board == null ? List.of() : drawn((Parent) board, "ToolMap");
            return words.contains("nginx") && words.contains("git") && words.indexOf("nginx") < words.indexOf("shellcheck");
        }, 20_000);
        shot(network, "12-from-the-network");
        Parent board = (Parent) find(root(network), "ToolBoard");
        check("nothing is cut in French either", !Words.french() || seen(() -> drawn(board, "ToolMap")).stream()
                .noneMatch(one -> one.contains("\u2026")));
        press(board, "\u00d7");
        waitFor("closed by its cross", () -> find(root(network), "ToolBoard") == null, 5_000);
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
