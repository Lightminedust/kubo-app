package com.kubo.ui.github;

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
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.github.Git;
import com.kubo.i18n.Words;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The github screen itself, on a throwaway server where git is real, GitHub is a folder and gh a script: read, committed in part,
 * taken back, pushed, pulled, refused, signed in and out. What the screen says is compared with what git has.
 *
 * <p>It never presses what asks this computer's own gh, nor what opens a browser.
 *
 * <p>Run with {@code gradlew githubTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/github-test.
 */
public final class GitHubOnServer {

    private static final String MAP = "RepoMap";
    private static final String NOW = "RepoNow";
    private static final String IMAGE = "kubo-github-test";
    /** One server for each language, so that both can be tried at once. */
    private static final boolean FRENCH = "fr".equals(System.getProperty("kubo.language"));
    private static final String SERVER = "kubo-github-look-" + (FRENCH ? "fr" : "en");
    private static final String BACK = "\u2039 " + t("back");
    private static final int PORT = FRENCH ? 2412 : 2411;

    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static SshConnection connection;
    private static CommandService commands;
    private static RootSession rights;
    private static GitHubWindow window;
    private static Stage stage;
    private static GitHubScope scope;

    private GitHubOnServer() {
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
            open();
            looks();
            signsIn();
            commitsSome();
            takesBack();
            pushes();
            pulls();
            refused();
            branches();
            goesThroughTheAccount();
            asItsOwner();
            expires();
            signsOut();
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

    // What is tried

    private static void open() throws Exception {
        connection = reach();
        commands = new CommandService();
        rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        fx(() -> {
            window = GitHubWindow.open(connection, commands, rights);
            stage = (Stage) fieldOf(window, "stage");
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
            return null;
        });
        scope = (GitHubScope) fieldOf(window, "scope");
        waitFor("the repositories are found", () -> map().contains("shop-api") && map().contains("notes"), 30_000);
        waitFor("and whether anybody is signed in", () -> map().contains(t("no account here")), 20_000);
        waitFor("the journal is over", () -> !finding() && !texts(root(stage)).contains(t("git version")), 20_000);
    }

    private static void looks() throws Exception {
        List<String> map = map();
        check("what waits comes first", map.indexOf("shop-api") < map.indexOf("shop-web") && map.indexOf("shop-web") < map.indexOf("status"));
        check("how much there is to pull", map.contains(t("{0} to pull", 2)));
        check("how much there is to push", map.contains(t("1 not pushed")));
        check("the changed files", map.contains(t("{0} files changed", 4)));
        check("what is linked to nothing", map.contains(t("only here")));
        check("what waits is beside the map", now().containsAll(List.of("shop-api", "shop-web", "billing")));
        shot(stage, "01-map");
        pressDrawn(root(stage), MAP, "status");
        waitFor("one is read", () -> repo() != null && repo().path().equals("/srv/status"), 15_000);
        check("a way back is shown", button(root(stage), BACK) != null);
        press(root(stage), BACK);
        waitFor("all of them again", () -> repo() == null && !now().isEmpty(), 5_000);
    }

    private static void signsIn() throws Exception {
        pressDrawn(root(stage), MAP, Words.context("github", "sign in"));
        waitFor("the card", () -> button(root(stage), t("get a code")) != null, 5_000);
        press(root(stage), t("get a code"));
        waitFor("the code is shown", () -> code().equals("1A2B-3C4D"), 15_000);
        shot(stage, "02-code");
        check("the server waits for it", waiting());
        press(root(stage), t("cancel"));
        waitFor("cancelled, the server no longer waits", () -> !waiting(), 10_000);
        check("nobody is signed in", !signed("/home/deploy"));

        pressDrawn(root(stage), MAP, Words.context("github", "sign in"));
        waitFor("the card again", () -> button(root(stage), t("get a code")) != null, 5_000);
        press(root(stage), t("get a code"));
        waitFor("a code again", () -> code().equals("1A2B-3C4D"), 15_000);
        sudo("touch /tmp/typed; chmod 644 /tmp/typed");
        waitFor("signed in once it is typed", () -> texts(root(stage)).contains(t("signed in as @{0}", "nadia-acme")), 20_000);
        shot(stage, "03-signed-in");
        press(root(stage), t("close"));
        waitFor("the map says who", () -> map().contains("@nadia-acme"), 10_000);
        check("git goes through it", account("git config --global --get credential.https://github.com.helper").contains("gh auth git-credential"));
    }

    private static void commitsSome() throws Exception {
        pressDrawnBy(root(stage), MAP, Words.context("git", "commit"), "shop-api");
        waitFor("its changes", () -> repo() != null && repo().path().equals("/srv/shop-api") && texts(root(stage)).contains("other.txt"), 15_000);
        check("a renamed file keeps its old name", repo().changes().stream().anyMatch(change -> change.from().equals("docs/start.md")));
        check("who commits is asked, git does not know", field(root(stage), t("your address")) != null);
        check("the account gives the name", field(root(stage), t("your name")).getText().equals("nadia-acme"));
        untick("other.txt");
        waitFor("one less", () -> texts(root(stage)).contains(t("commit {0} files", 3)), 5_000);
        check("not without a message", button(root(stage), t("commit {0} files", 3)) == null);
        act(() -> field(root(stage), t("what changed, in a few words")).setText("Listen on this server only\n"));
        act(() -> field(root(stage), t("your address")).setText("nadia@example.com"));
        shot(stage, "04-commit");
        press(root(stage), t("commit {0} files", 3));
        waitFor("one file is left", () -> repo() != null && repo().changes().size() == 1 && !acting(), 20_000);
        check("the one that was left out", repo().changes().get(0).file().equals("other.txt"));
        check("git has the others", git("shop-api", "show --name-status --format=%s%n%an%n%ae HEAD").strip().equals("""
                Listen on this server only
                nadia-acme
                nadia@example.com

                R100\tdocs/start.md\tdocs/install.md
                A\tnotes on *.txt
                M\tsrc/server.js"""));
        check("the name is this repository's, not the account's", account("git config --global user.name || true").isBlank());
        shot(stage, "05-committed");
    }

    private static void takesBack() throws Exception {
        tab(t("history"));
        waitFor("it can be taken back", () -> button(root(stage), Words.context("commit", "take it back")) != null, 5_000);
        press(root(stage), Words.context("commit", "take it back"));
        waitFor("its changes are there again", () -> repo().changes().size() == 4 && !acting(), 20_000);
        check("git too", git("shop-api", "log --format=%s").strip().equals("First version of shop-api"));
        tab(t("changes"));
        act(() -> field(root(stage), t("what changed, in a few words")).setText("Everything"));
        check("who commits is known now", field(root(stage), t("your address")) == null);
        press(root(stage), t("commit {0} files", 4));
        waitFor("nothing is left", () -> repo().changes().isEmpty() && repo().ahead() == 1 && !acting(), 20_000);
    }

    private static void pushes() throws Exception {
        press(root(stage), t("push 1 commit"));
        waitFor("pushed", () -> repo().ahead() == 0 && !acting(), 20_000);
        check("github has it", hub("shop-api", "log --format=%s main").startsWith("Everything\n"));
        waitFor("the map says so", () -> need("shop-api") == RepoMap.Need.FINE, 5_000);
    }

    private static void pulls() throws Exception {
        press(root(stage), BACK);
        pressDrawnBy(root(stage), NOW, t("pull"), "shop-web");
        waitFor("pulled from the side", () -> need("shop-web") == RepoMap.Need.FINE && !acting(), 25_000);
        check("the server has it", git("shop-web", "log -1 --format=%s").strip().equals("Saved cards"));
    }

    /** GitHub has a commit this server has not: nothing is forced. */
    private static void refused() throws Exception {
        press(root(stage), BACK);
        String before = hub("billing", "rev-parse main");
        pressDrawnBy(root(stage), MAP, t("push"), "billing");
        waitFor("refused, and why", () -> texts(root(stage)).contains(t("github has commits that are not here: pull first")), 25_000);
        shot(stage, "06-refused");
        check("github is as it was", hub("billing", "rev-parse main").equals(before));
        check("the commit is still here", git("billing", "log -1 --format=%s").strip().equals("Hotfix the invoice totals"));
        press(root(stage), t("ask github"));
        waitFor("both sides are known", () -> repo().behind() == 1 && repo().ahead() == 1 && !acting(), 20_000);
        check("it comes among the conflicts", need("billing") == RepoMap.Need.CONFLICT);
        waitFor("the map says how many on each side", () -> map().contains(t("{0} here, {1} on github", 1, 1)), 5_000);
        check("only what can go well is offered", button(root(stage), t("push 1 commit")) == null
                && button(root(stage), t("pull 1 commit")) == null);
        press(root(stage), t("join both sides"));
        waitFor("joined", () -> repo().behind() == 0 && repo().ahead() == 2 && !acting(), 25_000);
        check("both commits are there as they were", git("billing", "log --format=%s").contains("Hotfix the invoice totals")
                && git("billing", "log --format=%s").contains("Invoices in two currencies"));
        check("nothing is half done", repo().changes().isEmpty() && !repo().author().merging());

        // The same line on both sides.
        sudo("set -e; export HOME=/root GIT_CONFIG_GLOBAL=/tmp/setup.gitconfig; cd /root/away/billing; echo 'by card' > docs/start.md; "
                + "git commit -q -am 'Pay by card'; git push -q origin main");
        account("cd /srv/billing && echo 'by cheque' > docs/start.md && git -c user.name=Nadia -c user.email=n@example.com commit -q -am 'Pay by cheque'");
        String mine = git("billing", "rev-parse HEAD");
        press(root(stage), t("ask github"));
        waitFor("both sides moved again", () -> repo().behind() == 1 && repo().ahead() == 3 && !acting(), 20_000);
        press(root(stage), t("join both sides"));
        waitFor("not joined, and the file is named", () -> texts(root(stage)).contains(
                t("the same lines changed on both sides, nothing was joined: {0}", "docs/start.md")), 25_000);
        shot(stage, "06b-same-lines");
        waitFor("read again", () -> !acting() && !finding(), 10_000);
        check("everything is as it was", git("billing", "rev-parse HEAD").equals(mine) && git("billing", "status --porcelain").isBlank());
    }

    private static void branches() throws Exception {
        press(root(stage), BACK);
        pressDrawn(root(stage), MAP, "status");
        waitFor("another one", () -> repo() != null && repo().path().equals("/srv/status"), 15_000);
        tab(t("branches"));
        waitFor("a name can be given", () -> field(root(stage), t("new branch, from {0}", "main")) != null, 5_000);
        act(() -> field(root(stage), t("new branch, from {0}", "main")).setText("-f"));
        check("not that one", button(root(stage), t("create")) == null);
        act(() -> field(root(stage), t("new branch, from {0}", "main")).setText("feature/uptime"));
        press(root(stage), t("create"));
        waitFor("on it", () -> repo().branch().equals("feature/uptime") && !acting(), 20_000);
        shot(stage, "07-branch");
        press(root(stage), t("push the branch"));
        waitFor("github has it and it is followed", () -> repo().upstream().equals("origin/feature/uptime") && !acting(), 20_000);
        check("really", hub("status", "branch --list").contains("feature/uptime"));
    }

    private static void goesThroughTheAccount() throws Exception {
        press(root(stage), BACK);
        pressDrawn(root(stage), MAP, "billing");
        waitFor("the one with a key", () -> repo() != null && repo().path().equals("/srv/billing"), 15_000);
        // A key github does not know: an ssh door that lets nobody in.
        sudo("git config --system url.ssh://nobody@127.0.0.1/.insteadOf git@github.com:acme/billing");
        press(root(stage), t("ask github"));
        waitFor("github does not let it in", () -> button(root(stage), t("go through @{0}", "nadia-acme")) != null, 20_000);
        press(root(stage), t("go through @{0}", "nadia-acme"));
        waitFor("by the account now", () -> repo().origin().equals("https://github.com/acme/billing.git") && !acting(), 20_000);
        check("not offered twice", button(root(stage), t("go through @{0}", "nadia-acme")) == null);
    }

    private static void asItsOwner() throws Exception {
        press(root(stage), BACK);
        act(() -> {
            rights.privilege().setPassword(DataLab.PASSWORD.toCharArray());
            rights.refresh();
        });
        press(root(stage), t("search again"));
        waitFor("read again", () -> !finding() && map().contains("site"), 25_000);
        pressDrawn(root(stage), MAP, "site");
        waitFor("one of www-data", () -> repo() != null && repo().owner().equals("www-data") && repo().changes().size() == 1, 15_000);
        act(() -> field(root(stage), t("what changed, in a few words")).setText("Opening hours"));
        act(() -> field(root(stage), t("your name")).setText("Nadia"));
        act(() -> field(root(stage), t("your address")).setText("nadia@example.com"));
        press(root(stage), t("commit 1 file"));
        waitFor("committed", () -> repo().changes().isEmpty() && !acting(), 20_000);
        check("nothing in it belongs to root", sudo("find /srv/site ! -user www-data | wc -l").strip().equals("0"));
        check("with its message", sudo("git -c safe.directory=/srv/site -C /srv/site log -1 --format=%s%an").strip().equals("Opening hoursNadia"));
    }

    private static void expires() throws Exception {
        press(root(stage), BACK);
        sudo("touch /tmp/expired; chmod 644 /tmp/expired");
        press(root(stage), t("search again"));
        waitFor("an account github no longer takes", () -> map().contains(t("no longer let in")), 25_000);
        sudo("rm -f /tmp/expired");
        press(root(stage), t("search again"));
        waitFor("taken again", () -> map().contains("@nadia-acme"), 25_000);
    }

    private static void signsOut() throws Exception {
        pressDrawn(root(stage), MAP, t("account"));
        waitFor("the account", () -> button(root(stage), t("sign out")) != null, 5_000);
        press(root(stage), t("sign out"));
        waitFor("nobody any more", () -> !signed("/home/deploy"), 15_000);
        waitFor("a code can be asked for again", () -> button(root(stage), t("get a code")) != null, 10_000);
        press(root(stage), t("close"));
        waitFor("the map too", () -> map().contains(t("no account here")), 10_000);
    }

    private static void small() throws Exception {
        act(() -> {
            stage.setWidth(1100);
            stage.setHeight(640);
        });
        Thread.sleep(400);
        check("every one still has its name", map().containsAll(List.of("shop-api", "shop-web", "billing", "status", "site", "notes")));
        shot(stage, "08-small");
    }

    // The screen

    private static List<String> map() {
        return onScreen(MAP);
    }

    private static List<String> now() {
        return onScreen(NOW);
    }

    private static List<String> onScreen(String drawing) {
        try {
            return fx(() -> drawn(root(stage), drawing));
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    private static Object screen(String field) {
        try {
            return fx(() -> fieldOf(scope, field));
        } catch (Exception changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static Git.Repository repo() {
        return (Git.Repository) screen("repo");
    }

    private static boolean acting() {
        return (boolean) screen("acting");
    }

    private static boolean finding() {
        return (int) screen("busy") > 0;
    }

    @SuppressWarnings("unchecked")
    private static RepoMap.Need need(String name) {
        return ((List<Git.Summary>) screen("found")).stream().filter(one -> one.name().equals(name)).map(RepoMap.Need::of).findFirst().orElse(null);
    }

    private static String code() {
        try {
            return fx(() -> {
                Node card = find(root(stage), "SignInCard");
                return card == null ? "" : String.valueOf(fieldOf(card, "code"));
            });
        } catch (Exception gone) {
            return "";
        }
    }

    /** A tab says how many it has after its name. */
    private static void tab(String name) throws Exception {
        act(() -> all(root(stage)).stream().filter(node -> node instanceof Button button && shown(button)
                && (button.getText().equals(name) || button.getText().startsWith(name + " "))).map(Button.class::cast).findFirst().orElseThrow()
                .fire());
    }

    /** Clicks on the small square of this file. */
    private static void untick(String file) throws Exception {
        act(() -> {
            HBox row = all(root(stage)).stream().filter(node -> node instanceof Label label && shown(label) && file.equals(label.getText()))
                    .map(node -> (HBox) node.getParent()).findFirst().orElseThrow();
            Event.fireEvent(row.getChildren().get(0), new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false,
                    false, false, false, true, false, false, false, false, true, null));
        });
    }

    // What the server says

    private static String git(String name, String what) {
        return account("git -C /srv/" + name + " " + what);
    }

    private static String hub(String name, String what) {
        return account("git -C /srv/hub/acme/" + name + ".git " + what);
    }

    private static boolean waiting() {
        return !account("pgrep -f '[g]h auth login --hostname' || true").isBlank();
    }

    private static boolean signed(String home) {
        return sudo("test -e " + home + "/.config/gh/hosts.yml && echo yes || echo no").strip().equals("yes");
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
