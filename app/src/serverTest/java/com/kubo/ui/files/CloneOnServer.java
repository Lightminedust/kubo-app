package com.kubo.ui.files;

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
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.model.files.RemoteEntry;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.BranchCamera;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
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
 * The files screen and the editor inside cloned repositories, on the server of the github screen's test: what changed is said in the tree,
 * committed, pushed and pulled from there, and the editor says what changed in a file, who wrote it, and gives old versions back.
 * What the screen says is compared with what git has.
 *
 * <p>Run with {@code gradlew cloneTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/clone-test.
 */
public final class CloneOnServer {

    private static final String LINE = "RepoLine";
    private static final String IMAGE = "kubo-github-test";
    private static final boolean FRENCH = "fr".equals(System.getProperty("kubo.language"));
    private static final String SERVER = "kubo-clone-look-" + (FRENCH ? "fr" : "en");
    private static final int PORT = FRENCH ? 2414 : 2413;
    private static final String BACK = "\u2039 " + t("back");
    private static final String CART = "/srv/shop-cart";
    private static final String BASKET = CART + "/src/basket.js";
    private static final String LIST = "d\u00e9but de liste.md";

    /** A repository with a history: three commits by two people, a file that changed its name, then work not committed. */
    private static final String MADE = """
            set -e
            export HOME=/root GIT_CONFIG_GLOBAL=/tmp/setup.gitconfig
            by() { export GIT_AUTHOR_NAME="$1" GIT_AUTHOR_EMAIL="$2" GIT_AUTHOR_DATE="$(date -d "$3" +%s) +0000" GIT_COMMITTER_DATE="$(date -d "$3" +%s) +0000"; }
            git init -q --bare /srv/hub/acme/shop-cart.git
            git clone -q https://github.com/acme/shop-cart.git /srv/shop-cart 2>/dev/null
            cd /srv/shop-cart
            git checkout -q -B main
            mkdir -p src docs logs
            for i in $(seq 1 40); do echo "const line$i = $i;"; done > src/cart.js
            printf '#!/bin/bash\\nset -e\\ncd /srv/shop-cart\\nnode src/basket.js\\n' > deploy.sh
            echo "logs/" > .gitignore
            echo "how to start" > docs/start.md
            by "Nadia Roy" nadia@example.com "40 days ago"
            git add -A
            git commit -q -m "First version of the cart"
            by "Sam Lee" sam@example.com "12 days ago"
            sed -i '10,12s/const/let/' src/cart.js
            git commit -q -am "Totals can change"
            by "Nadia Roy" nadia@example.com "2 days ago"
            git mv src/cart.js src/basket.js
            sed -i '30s/30;/300;/' src/basket.js
            git commit -q -am "The cart is a basket"
            git push -q -u origin main 2>/dev/null
            sed -i -e '5s/= 5;/= 55;/' -e '20,21d' src/basket.js
            printf '// one more\\n// and another\\n' >> src/basket.js
            echo "bread" > "docs/début de liste.md"
            echo "started" > logs/today.log
            echo hello > /home/deploy/note.txt
            chown -R deploy:deploy /srv/shop-cart /srv/hub /home/deploy/note.txt
            """;

    private static SshConnection admin;
    private static Stage stage;
    private static RootSession rights;

    private CloneOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[1]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            image(folder);
            start();
            admin = reach();
            note(sudo(Files.readString(folder.resolve("github.sh"))).strip());
            note(sudo(MADE).strip());
            open();
            entersAClone();
            editsAFile();
            editsOthers();
            commits();
            pulls();
            others();
            small();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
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
        CommandService commands = new CommandService();
        rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        Server server = fx(() -> Servers.direct(connection));
        act(() -> FilesWindow.open(connection, commands, () -> { }, rights).show());
        waitFor("the window", () -> Servers.window(server, "files") != null, 10_000);
        stage = Servers.window(server, "files");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        waitFor("the home folder is open", () -> canvas().currentDirectory() != null
                && canvas().currentDirectory().path().equals("/home/deploy"), 20_000);
    }

    // What is tried

    private static void entersAClone() throws Exception {
        go("/srv");
        check("nothing of git outside of a clone", !shown(LINE));
        go(CART + "/src");
        waitFor("the line says where one is", () -> line().contains("shop-cart") && line().contains(t("commit {0} files", 2)), 20_000);
        check("its branch", line().contains("main"));
        go(CART);
        waitFor("what is known of it stays while one walks in it", () -> line().contains(t("commit {0} files", 2)), 10_000);
        check("each folder says how many of its files changed", use(CART + "/src").equals(t("1 changed"))
                && use(CART + "/docs").equals(t("1 changed")));
        check("a file as it was says nothing of git", use(CART + "/deploy.sh").isEmpty() || !use(CART + "/deploy.sh").equals(t("changed")));
        go(CART + "/docs");
        check("a new file, with its accent", !use(CART + "/docs/" + LIST).isEmpty());
        go(CART + "/src");
        check("a file that changed", use(BASKET).equals(t("changed")));
        shot(stage, "01-clone");

        click(BASKET);
        waitFor("beside it too", () -> all(view().details()).stream().anyMatch(node -> node instanceof Label label && "git".equals(label.getText())),
                5_000);
        shot(stage, "02-details");
        pressRow("git");
        waitFor("a click shows what changed in it", () -> texts(root(stage)).contains("const line5 = 55;"), 15_000);
        shot(stage, "03-its-change");
        press(root(stage), BACK);
        waitFor("one step back, the file again", () -> ScreenDriver.shown(view().details()) && !shown("RepoNow") && button(root(stage), BACK) == null,
                5_000);
    }

    private static void editsAFile() throws Exception {
        act(() -> view().edit(entry(BASKET)));
        waitFor("the editor says how much changed", () -> editor() != null && git().equals("git  +3 \u22123"), 20_000);
        waitFor("it can be written in", () -> area().isEditable(), 10_000);
        fire(git(null));
        waitFor("each place that changed", () -> said().contains(t("line {0}", 5)) && said().contains("\u2212 const line5 = 5;")
                && said().contains("+ const line5 = 55;"), 5_000);
        check("its commits, also under its old name", said().contains("The cart is a basket") && said().contains("First version of the cart"));
        shot(editor(), "04-editor");

        caret(10);
        waitFor("who wrote the line one is on", () -> said().contains("Sam Lee") && said().contains("Totals can change"), 15_000);
        caret(5);
        waitFor("nobody committed this one", () -> said().contains(t("not committed")), 5_000);
        caret(10);
        act(() -> clicked((Node) quiet(screen(), "wroteLabel")));
        waitFor("a click shows its commit", () -> said().contains("+let line10 = 10;"), 15_000);
        shot(editor(), "05-who-wrote");
        press(root(editor()), BACK);

        String before = fx(() -> area().getText());
        press(root(editor()), t("put back"));
        waitFor("one place is as it was", () -> area().getText().contains("const line5 = 5;") && git().equals("git  +2 \u22122"), 5_000);
        check("the others are not touched", area().getText().contains("// one more") && !area().getText().contains("line20 "));
        check("nothing is written yet", account("sed -n 5p " + BASKET).strip().equals("const line5 = 55;"));
        act(() -> area().undo());
        waitFor("and it can be undone", () -> area().getText().equals(before), 5_000);

        openCommit("First version of the cart");
        waitFor("the first commit", () -> button(root(editor()), t("take this version")) != null, 10_000);
        press(root(editor()), t("take this version"));
        waitFor("the text is the first version", () -> area().getText().contains("const line10 = 10;") && area().getText().contains("line40"),
                15_000);
        check("the server still has the other", account("sed -n 10p " + BASKET).strip().equals("let line10 = 10;"));
        shot(editor(), "06-first-version");
        act(() -> area().undo());
        waitFor("back to what was written", () -> area().getText().equals(before), 5_000);
        press(root(editor()), BACK);

        check("who commits is asked, git does not know", field(root(editor()), t("your address")) != null);
        act(() -> area().appendText("// typed in the editor\n"));
        act(() -> field(root(editor()), t("what changed, in a few words")).setText("Two lines less"));
        check("not without a name", button(root(editor()), t("commit this file")) == null);
        act(() -> field(root(editor()), t("your name")).setText("Alex"));
        act(() -> field(root(editor()), t("your address")).setText("alex@example.com"));
        press(root(editor()), t("commit this file"));
        waitFor("committed", () -> said().contains(t("committed")) && git().equals("git"), 25_000);
        check("what was typed was written first", account("tail -1 " + BASKET).strip().equals("// typed in the editor"));
        check("git has this file and no other", at("show --name-only --format=%s%n%an HEAD").strip().equals("Two lines less\nAlex\n\nsrc/basket.js"));
        waitFor("it can be pushed from here", () -> button(root(editor()), t("push 1 commit")) != null, 15_000);
        shot(editor(), "07-committed");
        waitFor("the tree knows", () -> use(BASKET).isEmpty() && line().contains(t("commit 1 file")), 15_000);
        fire(git(null));
        check("the side is put away", !said().contains(Words.context("file", "its commits")));
        act(() -> editor().close());
    }

    private static void editsOthers() throws Exception {
        go(CART);
        act(() -> view().edit(entry(CART + "/deploy.sh")));
        waitFor("a script", () -> editor() != null && git().equals("git"), 20_000);
        waitFor("with its workbench", () -> shown("ScriptPanel", editor()), 10_000);
        fire(git(null));
        waitFor("git takes its place", () -> !shown("ScriptPanel", editor()) && shown("FileGit", editor())
                && !((ToggleButton) quiet(screen(), "panelToggle")).isSelected(), 5_000);
        shot(editor(), "08-script");
        fire(git(null));
        waitFor("and gives it back", () -> shown("ScriptPanel", editor()) && !shown("FileGit", editor()), 5_000);
        act(() -> editor().close());

        go(CART + "/logs");
        act(() -> view().edit(entry(CART + "/logs/today.log")));
        waitFor("a file git leaves alone", () -> editor() != null && area().getText().contains("started"), 20_000);
        Thread.sleep(1500);
        check("has nothing of git", !ScreenDriver.shown(git(null)));
        act(() -> editor().close());

        go("/home/deploy");
        act(() -> view().edit(entry("/home/deploy/note.txt")));
        waitFor("a file of no repository", () -> editor() != null && area().getText().contains("hello"), 20_000);
        Thread.sleep(1500);
        check("neither", !ScreenDriver.shown(git(null)));
        act(() -> editor().close());

        go(CART + "/docs");
        act(() -> view().edit(entry(CART + "/docs/" + LIST)));
        waitFor("a file never committed", () -> editor() != null && git().equals("git  " + t("new")), 20_000);
        fire(git(null));
        waitFor("says so", () -> said().contains(t("not committed yet")), 5_000);
        check("who commits is known now", field(root(editor()), t("your address")) == null);
        act(() -> editor().close());
    }

    private static void commits() throws Exception {
        account("echo '// again' >> " + BASKET);
        go(CART + "/src");
        pressDrawn(root(stage), LINE, t("commit 1 file"));
        waitFor("the desk, with its message", () -> field(root(stage), t("what changed, in a few words")) != null, 10_000);
        account("cd " + CART + " && touch other.txt");
        press(root(stage), t("re-read"));
        waitFor("what changed since is read again", () -> texts(root(stage)).contains("other.txt"), 20_000);
        untick("other.txt");
        waitFor("one is left out", () -> texts(root(stage)).contains(t("commit {0} files", 2)), 5_000);
        act(() -> field(root(stage), t("what changed, in a few words")).setText("A list"));
        shot(stage, "09-desk");
        press(root(stage), t("commit {0} files", 2));
        waitFor("committed", () -> line().contains(t("commit 1 file")) && line().contains(t("push {0} commits", 2)), 25_000);
        check("the one with an accent too", at("-c core.quotePath=false show --name-only --format= HEAD").strip()
                .equals("docs/" + LIST + "\nsrc/basket.js"));
        waitFor("no longer said in the tree", () -> use(BASKET).isEmpty(), 5_000);
        pressDrawn(root(stage), LINE, t("push {0} commits", 2));
        waitFor("pushed", () -> !line().contains(t("push {0} commits", 2)) && line().contains(t("commit 1 file")), 25_000);
        check("github has them", account("git -C /srv/hub/acme/shop-cart.git log -2 --format=%s main").strip().equals("A list\nTwo lines less"));
        shot(stage, "10-pushed");
    }

    private static void pulls() throws Exception {
        go("/srv/shop-web/docs");
        waitFor("another clone, another line", () -> line().contains("shop-web") && line().contains(t("pull {0} commits", 2)), 20_000);
        check("the desk of the other is put away", !texts(root(stage)).contains("other.txt"));
        long was = entry("/srv/shop-web/docs/start.md").sizeBytes();
        shot(stage, "11-to-pull");
        pressDrawn(root(stage), LINE, t("pull {0} commits", 2));
        waitFor("pulled", () -> !line().contains(t("pull {0} commits", 2)) && line().contains(t("ask github")), 25_000);
        check("the server has them", account("git -C /srv/shop-web log -1 --format=%s").strip().equals("Saved cards"));
        waitFor("the tree shows the files as they are now", () -> entry("/srv/shop-web/docs/start.md").sizeBytes() > was, 15_000);
    }

    private static void others() throws Exception {
        go("/srv/notes");
        waitFor("a repository of this server only", () -> line().contains("notes") && !line().contains(t("ask github")), 20_000);
        shot(stage, "12-only-here");
        go("/srv/site");
        waitFor("one of another account", () -> line().contains("site") && line().contains(t("commit 1 file")), 20_000);
        act(() -> field(root(stage), t("what changed, in a few words")).setText("Opening hours"));
        act(() -> field(root(stage), t("your name")).setText("Nadia"));
        act(() -> field(root(stage), t("your address")).setText("nadia@example.com"));
        press(root(stage), t("commit 1 file"));
        waitFor("it cannot be written, and why", () -> texts(root(stage)).contains(t("not writable: turn root on")), 20_000);
        shot(stage, "13-another-account");
        act(() -> {
            rights.privilege().setPassword(DataLab.PASSWORD.toCharArray());
            rights.refresh();
        });
        waitFor("root is there", () -> rights.isElevated() && button(root(stage), t("commit 1 file")) != null, 15_000);
        press(root(stage), t("commit 1 file"));
        waitFor("committed as its owner", () -> line().contains(t("push 1 commit")), 25_000);
        check("nothing in it belongs to root", sudo("find /srv/site ! -user www-data | wc -l").strip().equals("0"));
        act(() -> view().edit(entry("/srv/site/README.md")));
        waitFor("its editor knows too", () -> editor() != null && git().equals("git"), 20_000);
        act(() -> editor().close());
        go("/home/deploy");
        waitFor("nothing of git once out", () -> !shown(LINE), 5_000);
    }

    private static void small() throws Exception {
        account("cd " + CART + " && sed -i 5d src/basket.js");
        act(() -> {
            stage.setWidth(1100);
            stage.setHeight(640);
        });
        go(CART + "/src");
        waitFor("what is to do is still there", () -> line().contains(t("commit {0} files", 2)) || line().contains(t("commit 1 file")), 20_000);
        pressDrawn(root(stage), LINE, line().contains(t("commit {0} files", 2)) ? t("commit {0} files", 2) : t("commit 1 file"));
        waitFor("the desk", () -> field(root(stage), t("what changed, in a few words")) != null, 10_000);
        shot(stage, "14-small");
        act(() -> view().edit(entry(BASKET)));
        waitFor("the editor", () -> editor() != null && git().startsWith("git  "), 20_000);
        act(() -> {
            editor().setWidth(1000);
            editor().setHeight(600);
        });
        fire(git(null));
        Thread.sleep(500);
        shot(editor(), "15-small-editor");
        act(() -> editor().close());
    }

    // The screen

    private static FilesView view() {
        return (FilesView) find(root(stage), "FilesView");
    }

    private static BranchCanvas canvas() {
        return view().canvas();
    }

    private static List<String> line() {
        try {
            return fx(() -> shown(LINE) ? drawn(root(stage), LINE) : List.of());
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    private static boolean shown(String name) {
        return shown(name, stage);
    }

    private static boolean shown(String name, Stage window) {
        Node node = find(root(window), name);
        return node != null && ScreenDriver.shown(node);
    }

    private static Stage editor() {
        return Window.getWindows().stream().filter(window -> window instanceof Stage other && other != stage && other.isShowing())
                .map(Stage.class::cast).findFirst().orElse(null);
    }

    private static Node screen() {
        return find(root(editor()), "FileEditor");
    }

    private static TextArea area() {
        return (TextArea) quiet(screen(), "area");
    }

    private static ToggleButton git(Void nothing) {
        return (ToggleButton) quiet(screen(), "gitToggle");
    }

    /** What the button of git says, empty when there is none. */
    private static String git() {
        return ScreenDriver.shown(git(null)) ? git(null).getText() : "";
    }

    /** All the editor says beside its text. */
    private static String said() {
        return texts((Parent) screen());
    }

    private static void caret(int line) throws Exception {
        act(() -> {
            String text = area().getText();
            int at = 0;
            for (int i = 1; i < line; i++) {
                at = text.indexOf('\n', at) + 1;
            }
            area().positionCaret(at);
        });
    }

    private static void fire(ToggleButton button) throws Exception {
        act(button::fire);
    }

    private static void openCommit(String subject) throws Exception {
        act(() -> clicked(all(root(editor())).stream().filter(node -> node instanceof Label label && ScreenDriver.shown(label)
                && subject.equals(label.getText()) && label.getOnMouseClicked() != null).findFirst().orElseThrow()));
    }

    private static void clicked(Node node) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, true,
                false, false, false, false, true, null));
    }

    private static void untick(String file) throws Exception {
        act(() -> {
            HBox row = all(root(stage)).stream().filter(node -> node instanceof Label label && ScreenDriver.shown(label)
                    && file.equals(label.getText()))
                    .map(node -> (HBox) node.getParent()).findFirst().orElseThrow();
            clicked(row.getChildren().get(0));
        });
    }

    /** The row of the details that starts with this word. */
    private static void pressRow(String word) throws Exception {
        act(() -> {
            for (Node node : all(view().details())) {
                if (node instanceof Label label && word.equals(label.getText()) && ScreenDriver.shown(label)) {
                    for (Node up = label; up != null && up != view().details(); up = up.getParent()) {
                        if (up.getOnMouseClicked() != null) {
                            clicked(up);
                            return;
                        }
                    }
                }
            }
            throw new IllegalStateException("no row " + word + " in " + texts(view().details()));
        });
    }

    private static void go(String folder) throws Exception {
        act(() -> view().reveal(folder, true));
        long until = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < until && !fx(() -> {
            BranchTree tree = (BranchTree) quiet(canvas(), "tree");
            BranchTree.Column last = tree.column(tree.size() - 1);
            return last.directory != null && last.directory.path().equals(folder) && !last.loading;
        })) {
            Thread.sleep(50);
        }
        // The tree glides there: what is clicked next has to be still.
        Thread.sleep(700);
    }

    private static void click(String path) throws Exception {
        act(() -> {
            BranchTree tree = (BranchTree) quiet(canvas(), "tree");
            BranchCamera camera = (BranchCamera) quiet(canvas(), "camera");
            for (int k = tree.size() - 1; k >= 0; k--) {
                BranchTree.Column column = tree.column(k);
                for (int i = 0; i < column.visible.size(); i++) {
                    if (column.visible.get(i).path().equals(path)) {
                        javafx.geometry.Point2D at = canvas().localToScene(camera.sx(tree.columnX(k) + 24), camera.sy(tree.nodeY(column, i)));
                        Event.fireEvent(canvas(), new MouseEvent(MouseEvent.MOUSE_CLICKED, at.getX(), at.getY(), at.getX(), at.getY(),
                                MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, true, null));
                        return;
                    }
                }
            }
            throw new IllegalStateException(path + " is not in the tree");
        });
    }

    /** One of the entries the tree shows. */
    private static RemoteEntry entry(String path) {
        BranchTree tree = (BranchTree) quiet(canvas(), "tree");
        for (int k = tree.size() - 1; k >= 0; k--) {
            for (RemoteEntry one : tree.column(k).visible) {
                if (one.path().equals(path)) {
                    return one;
                }
            }
        }
        throw new IllegalStateException(path + " is not in the tree");
    }

    /** What the tree says beside an entry. */
    private static String use(String path) {
        try {
            return fx(() -> {
                PlaceWords.Use use = view().useOf(entry(path));
                return use == null ? "" : use.words();
            });
        } catch (Exception gone) {
            return "?";
        }
    }

    private static Object quiet(Object owner, String name) {
        try {
            return fieldOf(owner, name);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    // What the server says

    private static String at(String what) {
        return account("git -C " + CART + " " + what);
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

    private static void start() throws Exception {
        DataLab.run(60, "docker", "rm", "-f", "-v", SERVER);
        DataLab.must(60, "docker", "run", "-d", "--name", SERVER, "--hostname", "shop-1", "-p", "127.0.0.1:" + PORT + ":22", IMAGE);
    }

    private static SshConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                return SshConnection.open(new SshTarget("deploy", "127.0.0.1", PORT),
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
