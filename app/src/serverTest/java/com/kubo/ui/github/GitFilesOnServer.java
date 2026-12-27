package com.kubo.ui.github;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.github.file.KnownAction;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.docker.Typed;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.FilesWindow;
import com.kubo.ui.files.ScreenDriver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;

/**
 * The files of git and GitHub in Kubo's editor, reached from the side of a repository: what they do is drawn, changed there or in their
 * text, and saved with nothing else touched. What the page says is compared with what git answers.
 *
 * <p>Run with {@code gradlew gitFilesTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/git-files-test.
 */
public final class GitFilesOnServer {

    private static final String IMAGE = "kubo-github-test";
    private static final boolean FRENCH = "fr".equals(System.getProperty("kubo.language"));
    private static final String SERVER = "kubo-gitfiles-look-" + (FRENCH ? "fr" : "en");
    private static final int PORT = FRENCH ? 2416 : 2415;
    private static final String SHOP = "/srv/shop-cart";
    private static final String FLOW = SHOP + "/.github/workflows/deploy.yml";

    private static final String MADE = """
            set -e
            export HOME=/root GIT_CONFIG_GLOBAL=/tmp/setup.gitconfig
            git init -q --bare /srv/hub/acme/shop-cart.git
            git clone -q https://github.com/acme/shop-cart.git /srv/shop-cart 2>/dev/null
            cd /srv/shop-cart
            git checkout -q -B main
            mkdir -p src .github/workflows worker web node_modules/left
            echo "start()" > src/server.js
            echo '{}' > package.json
            echo 'FROM node:24' > worker/Dockerfile
            echo "GET /" > api.log
            printf 'node_modules/\\n# what is written down\\n*.log\\ndist/\\n' > .gitignore
            cat > .github/workflows/deploy.yml <<'END'
            # deploys the shop
            name: deploy
            on:
              push:
                branches: [main]

            permissions:
              contents: read

            jobs:
              test:
                runs-on: ubuntu-20.04
                steps:
                  - uses: actions/checkout@v7
                  # all of them
                  - name: tests
                    run: |
                      npm ci
                      npm test
              ship:
                needs: test
                runs-on: ubuntu-latest
                steps:
                  - run: ./ship.sh
                    env:
                      KEY: ${{ secrets.SHIP_KEY }}
            END
            git add -f api.log
            git add -A
            git commit -q -m "The cart"
            git push -q -u origin main 2>/dev/null
            echo "x" > node_modules/left/index.js
            echo "SECRET=not-a-real-one" > .env
            echo "y" > debug.log
            printf '[user]\\n\\tname = Deploy\\n[credential]\\n\\thelper = store\\n' > /home/deploy/.gitconfig
            chown -R deploy:deploy /srv/shop-cart /srv/hub /home/deploy/.gitconfig
            """;

    private static SshConnection line;
    private static CommandService sent;
    private static RootSession rights;
    private static Stage desk;

    private GitFilesOnServer() {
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
            DataLab.run(60, "docker", "rm", "-f", "-v", SERVER);
            DataLab.must(60, "docker", "run", "-d", "--name", SERVER, "--hostname", "shop-1", "-p", "127.0.0.1:" + PORT + ":22", IMAGE);
            line = reach();
            note(sudo(Files.readString(folder.resolve("github.sh"))).strip());
            note(sudo(MADE).strip());
            open();
            whatGitDoesNotSee();
            aWorkflow();
            settings();
            whatIsLookedAfter();
            others();
            nothingYet();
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
        sent = new CommandService();
        rights = new RootSession(RootAccess.parse(line.exec(RootAccess.DETECT).output()));
        act(() -> GitHubWindow.openPath(line, sent, rights, SHOP, null));
        desk = Typed.window("RepoMap");
        waitFor("the repository names its files of git", () -> words(desk).containsAll(List.of(".gitignore", t("git settings"), "deploy.yml")),
                30_000);
        check("and those it has not", words(desk).contains("+ dependabot") && words(desk).contains("+ " + t("workflow"))
                && !words(desk).contains("+ .gitignore"));
        Thread.sleep(2_500);
        shot(desk, "01-repository");
    }

    // What is tried

    private static void whatGitDoesNotSee() throws Exception {
        String path = SHOP + "/.gitignore";
        on("cp " + path + " /tmp/before");
        press(root(desk), ".gitignore");
        Stage editor = page("LineMap", "node_modules/");
        waitFor("what git answers is on the lines", () -> drawn(editor, "LineMap").containsAll(List.of("node_modules", "debug.log", ".env")), 15_000);
        shot(editor, "02-ignore");
        check("what git follows in spite of a line", drawn(editor, "LineMap").contains("api.log") && at("ls-files").contains("api.log"));
        pressDrawn(root(editor), "LineMap", "*.log");
        waitFor("one line", () -> Typed.has(editor, t("pattern")) && button(editor, Typed.back()), 5_000);
        shot(editor, "03-ignore-line");
        press(root(editor), Typed.back());
        waitFor("the whole file again", () -> !button(editor, Typed.back()) && Typed.has(editor, t("a line")), 5_000);

        pressDrawnBy(root(editor), "LineMap", t("hold it back"), ".env");
        waitFor("it is held back", () -> !drawn(editor, "LineMap").contains(t("nothing holds it back")), 5_000);
        Typed.part(editor, t("a line"));
        Typed.into(editor, "rule.new", "coverage/");
        press(root(editor), t("add it"));
        waitFor("one more line", () -> drawn(editor, "LineMap").contains("coverage/"), 5_000);
        save(editor, path, "coverage/");
        check("two lines more and nothing else: " + differs(path), differs(path).equals(List.of("> .env", "> coverage/")));
        check("git says the same", at("check-ignore .env").strip().equals(".env"));

        Typed.part(editor, t("to fix"));
        press(root(editor), t("stop following"));
        waitFor("it is asked first", () -> ScreenDriver.find(root(editor), "ForgetCard") != null, 5_000);
        shot(editor, "04-ignore-forget");
        check("it says what becomes of it", quiet(() -> ScreenDriver.texts(root(editor))).contains(t("they stay where they are")));
        check("nothing was done yet", at("ls-files").contains("api.log"));
        List<Button> both = buttons(editor, t("stop following"));
        act(() -> both.get(both.size() - 1).fire());
        waitFor("git goes on without it", () -> !at("ls-files").contains("api.log"), 15_000);
        waitFor("the page says so", () -> drawn(editor, "LineMap").contains(t("nothing")) || !Typed.has(editor, t("to fix")), 15_000);
        check("the file is still there", on("cat " + SHOP + "/api.log").contains("GET"));
        check("the repository still is of who owned it", on("stat -c %U " + SHOP + "/.git/index").strip().equals("deploy"));
        shot(editor, "05-ignore-done");
        act(editor::close);
    }

    private static void aWorkflow() throws Exception {
        on("cp " + FLOW + " /tmp/before");
        press(root(desk), "deploy.yml");
        Stage editor = page("FlowMap", "ship");
        List<String> all = drawn(editor, "FlowMap");
        note("workflow: " + String.join(" | ", all));
        check("what starts it, its jobs and its secret", all.contains(context("git", "a push")) && all.contains("test") && all.contains("SHIP_KEY"));
        shot(editor, "10-workflow");
        check("the machine that is no longer lent is told", Typed.has(editor, t("to fix")));
        Typed.part(editor, t("to fix"));
        press(root(editor), "ubuntu-latest");
        waitFor("it is put right", () -> !Typed.has(editor, t("to fix")), 5_000);
        pressDrawn(root(editor), "FlowMap", "test");
        waitFor("one job", () -> Typed.has(editor, t("steps")), 5_000);
        shot(editor, "11-workflow-job");
        Typed.part(editor, t("stopped after"));
        Typed.into(editor, "minutes", "15");
        waitFor("it is drawn", () -> drawn(editor, "FlowMap").stream().anyMatch(one -> one.contains(t("{0} min", 15))), 5_000);
        Typed.part(editor, t("steps"));
        press(root(editor), "+  " + KnownAction.find("actions/setup-node").said());
        waitFor("one more step", () -> drawn(editor, "FlowMap").contains("setup-node"), 5_000);
        shot(editor, "12-workflow-step");
        while (button(editor, Typed.back())) {
            press(root(editor), Typed.back());
            Thread.sleep(300);
        }
        save(editor, FLOW, "setup-node");
        List<String> changed = differs(FLOW);
        check("only what was asked: " + changed, changed.contains("<     runs-on: ubuntu-20.04") && changed.contains(">     timeout-minutes: 15")
                && changed.stream().filter(one -> one.startsWith("<")).count() == 1);
        String now = on("cat " + FLOW);
        check("on is not quoted, remarks and commands are as they were", now.contains("\non:\n") && now.startsWith("# deploys the shop")
                && now.contains("      # all of them\n") && now.contains("        run: |\n          npm ci\n          npm test\n"));

        mode(editor, t("text"));
        waitFor("its text", () -> area(editor) != null && quiet(() -> area(editor).getText()).contains("setup-node"), 5_000);
        act(() -> {
            TextArea its = area(editor);
            its.requestFocus();
            its.positionCaret(its.getText().indexOf("      - run: ./ship.sh"));
        });
        Typed.keys(editor, "      - uses: docker/lo");
        waitFor("the dictionary knows it", () -> Typed.proposed(editor).stream().anyMatch(one -> one.startsWith("docker/login-action")), 5_000);
        shot(editor, "13-workflow-text");
        discard(editor);
    }

    private static void settings() throws Exception {
        String path = SHOP + "/.git/config";
        on("cp " + path + " /tmp/before");
        press(root(desk), t("git settings"));
        Stage editor = page("LineMap", "origin");
        check("where it is kept and the branch that follows it", drawn(editor, "LineMap").containsAll(List.of("github.com", "main")));
        check("what git keeps for itself is no new file", quiet(() -> ScreenDriver.texts(root(editor))).lines().noneMatch(one ->
                one.contains("git  " + t("new"))));
        Typed.part(editor, t("commits by"));
        Typed.into(editor, "user..name", "Nell Roy");
        Typed.into(editor, "user..email", "nell@example.com");
        Typed.part(editor, t("pulls"));
        press(root(editor), t("yours after theirs"));
        shot(editor, "20-settings");
        save(editor, path, "Nell Roy");
        check("git reads them", at("config user.name").strip().equals("Nell Roy") && at("config user.email").strip().equals("nell@example.com")
                && at("config pull.rebase").strip().equals("true"));
        check("nothing was taken out: " + differs(path), differs(path).stream().noneMatch(one -> one.startsWith("<")));
        pressDrawn(root(editor), "LineMap", "origin");
        waitFor("one place", () -> Typed.has(editor, t("called")), 5_000);
        press(root(editor), t("with a key"));
        waitFor("its address is the other one", () -> Typed.value(editor, "url").startsWith("git@github.com:acme/shop-cart"), 5_000);
        shot(editor, "21-settings-origin");
        discard(editor);
        check("nothing was saved by itself", at("config remote.origin.url").strip().startsWith("https://"));

        act(() -> FilesWindow.edit(line, sent, rights, "/home/deploy/.gitconfig", null));
        Stage account = page("LineMap", "credential");
        shot(account, "22-settings-account");
        Typed.part(account, t("to fix"));
        press(root(account), t("in memory only"));
        save(account, "/home/deploy/.gitconfig", "cache");
        check("git reads it", on("git config --global credential.helper").strip().equals("cache --timeout=3600"));
        act(account::close);
    }

    private static void whatIsLookedAfter() throws Exception {
        String path = SHOP + "/.github/dependabot.yml";
        press(root(desk), "+ dependabot");
        Stage editor = page("LineMap", "npm");
        check("what is there and nobody looks after", drawn(editor, "LineMap").containsAll(List.of("npm", "docker", "github-actions", "/worker")));
        check("nothing is written yet", on("ls " + SHOP + "/.github").strip().equals("workflows"));
        shot(editor, "30-dependabot");
        pressDrawnBy(root(editor), "LineMap", t("look after it"), "npm");
        waitFor("it is looked after", () -> drawn(editor, "LineMap").contains(t("every week")), 5_000);
        pressDrawnBy(root(editor), "LineMap", t("look after it"), "docker");
        waitFor("two of them", () -> drawn(editor, "LineMap").contains(t("{0} kinds of packages", 2)), 5_000);
        pressDrawn(root(editor), "LineMap", "npm");
        waitFor("one of them", () -> Typed.has(editor, t("how often")), 5_000);
        Typed.part(editor, t("how often"));
        press(root(editor), t("every month"));
        shot(editor, "31-dependabot-npm");
        save(editor, path, "monthly");
        String now = on("cat " + path);
        check("as github wants it:\n" + now, now.startsWith("version: 2\nupdates:\n") && now.contains("directory: /worker")
                && now.contains("interval: monthly") && now.contains("interval: weekly"));
        act(editor::close);
        waitFor("the repository names it from now on", () -> words(desk).contains("dependabot.yml") && !words(desk).contains("+ dependabot"), 20_000);
    }

    private static void others() throws Exception {
        on("printf '*.sh text eol=lf\\n*.png binary\\n' > " + SHOP + "/.gitattributes; printf '* @nell\\n/src/ alex\\n' > " + SHOP + "/CODEOWNERS");
        act(() -> FilesWindow.edit(line, sent, rights, SHOP + "/.gitattributes", null));
        Stage ways = page("LineMap", "*.sh");
        check("in plain words", drawn(ways, "LineMap").contains(t("lines end as on linux")) && drawn(ways, "LineMap").contains(t("not a text")));
        act(ways::close);
        act(() -> FilesWindow.edit(line, sent, rights, SHOP + "/CODEOWNERS", null));
        Stage owners = page("LineMap", "@nell");
        shot(owners, "40-owners");
        Typed.part(owners, t("to fix"));
        press(root(owners), "@alex");
        save(owners, SHOP + "/CODEOWNERS", "@alex");
        check("only that word", on("cat " + SHOP + "/CODEOWNERS").equals("* @nell\n/src/ @alex\n"));
        act(owners::close);
    }

    private static void nothingYet() throws Exception {
        act(() -> GitHubWindow.openPath(line, sent, rights, "/srv/shop-api", null));
        waitFor("another repository, without any", () -> words(desk).contains("+ " + t("workflow")) && !words(desk).contains("deploy.yml"), 30_000);
        Thread.sleep(1_500);
        shot(desk, "50-repository-new");
        press(root(desk), "+ " + t("workflow"));
        Stage editor = page("FlowMap", t("nothing starts it"));
        shot(editor, "51-workflow-new");
        note("new: " + String.join(" | ", drawn(editor, "FlowMap")));
        String ready = drawn(editor, "FlowMap").stream().filter(one -> one.equals(t("update a server"))).findFirst().orElseThrow();
        pressDrawn(root(editor), "FlowMap", ready);
        waitFor("a whole one", () -> drawn(editor, "FlowMap").contains(context("git", "a push")), 5_000);
        shot(editor, "52-workflow-ready");
        String path = "/srv/shop-api/.github/workflows/main.yml";
        save(editor, path, "runs-on");
        check("of who owns the repository", on("stat -c %U " + path + " /srv/shop-api").lines().distinct().count() == 1);
        act(editor::close);
        act(desk::close);
    }

    // The windows

    private static Stage page(String drawing, String word) throws Exception {
        Stage editor = Typed.editor(drawing);
        waitFor(word + " is drawn", () -> drawn(editor, drawing).contains(word), 20_000);
        Thread.sleep(500);
        return editor;
    }

    private static List<String> drawn(Stage stage, String drawing) {
        return Typed.drawn(stage, drawing);
    }

    private static List<String> words(Stage stage) {
        return quiet(() -> ScreenDriver.all(root(stage)).stream().filter(node -> node instanceof Button && shown(node)).map(node ->
                ((Button) node).getText()).toList());
    }

    private static List<Button> buttons(Stage stage, String word) {
        return quiet(() -> ScreenDriver.all(root(stage)).stream().filter(node ->
                node instanceof Button one && word.equals(one.getText()) && shown(one))
                .map(Button.class::cast).toList());
    }

    private static boolean button(Stage stage, String word) {
        return !buttons(stage, word).isEmpty();
    }

    private static TextArea area(Stage editor) {
        return quiet(() -> ScreenDriver.all(root(editor)).stream().filter(node -> node instanceof TextArea && shown(node)).map(TextArea.class::cast)
                .findFirst().orElse(null));
    }

    private static void mode(Stage editor, String word) throws Exception {
        act(() -> ScreenDriver.all(root(editor)).stream().filter(node ->
                node instanceof ToggleButton its && word.equals(its.getText()) && shown(node))
                .map(ToggleButton.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("no " + word)).fire());
        Thread.sleep(300);
    }

    private static void save(Stage editor, String path, String word) throws Exception {
        waitFor("it can be saved", () -> ScreenDriver.button(root(editor), t("save")) != null, 5_000);
        press(root(editor), t("save"));
        waitFor(path + " is written", () -> on("cat " + path).contains(word), 20_000);
        Thread.sleep(500);
    }

    /** Leaves without saving what was tried. */
    private static void discard(Stage editor) throws Exception {
        act(editor::close);
        Thread.sleep(200);
    }

    private static <T> T quiet(java.util.concurrent.Callable<T> what) {
        try {
            return Platform.isFxApplicationThread() ? what.call() : fx(what);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // What the server says

    private static String at(String what) {
        return on("git -C " + SHOP + " " + what);
    }

    private static String on(String command) {
        return line.exec(command, null, Duration.ofMinutes(1)).output();
    }

    private static List<String> differs(String path) {
        return on("diff /tmp/before '" + path + "'").lines().filter(one -> one.startsWith("<") || one.startsWith(">")).toList();
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return on("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1");
    }

    private static void image(Path folder) throws Exception {
        if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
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
