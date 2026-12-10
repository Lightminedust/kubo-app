package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;
import static com.kubo.ui.files.TwoServers.PASSWORD;
import static com.kubo.ui.files.TwoServers.WEB;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.files.FileBrowser;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.shell.ScriptCheck;
import com.kubo.shell.ScriptReading;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Shell scripts on a real Debian server: read and checked by the shell that runs them, without running them and
 * without leaving anything behind; a syntax error found with its line, in bash and in dash; the programs and paths
 * the script names looked up; shellcheck installed the way the click does it, then its findings; a fix applied;
 * the script made executable; a cron line added, paused, resumed and removed, its log read; the script run with an
 * answer typed in, stopped halfway, then run again with sudo and the password asked in place.
 *
 * <p>Run with {@code gradlew scriptTest}. Needs Docker and a screen. The pictures and result.txt land in
 * build/reports/script-test.
 */
public final class ScriptsOnServer {

    private static final String HOME = "/home/deploy";
    private static final String JOBS = HOME + "/jobs";
    private static final String BACKUP = JOBS + "/backup.sh";
    private static TwoServers servers;

    private static final String BACKUP_TEXT = """
            #!/bin/bash
            # Saves the site into /srv/backups.
            set -euo pipefail
            SRC=/srv/www
            DEST=/srv/backups
            stamp=$(date +%F)
            tar -czf "$DEST/site-$stamp.tar.gz" -C "$SRC" .
            if command -v rsync >/dev/null; then
              rsync -a "$DEST/" /nowhere/
            fi
            rm -f $DEST/old/*
            files=$(find "$SRC" -type f | wc -l)
            echo "saved site-$stamp" $files files
            """;

    private static final String BROKEN_TEXT = """
            #!/bin/bash
            if [ -d /srv ]; then
              echo yes
            """;

    private static final String DASH_TEXT = """
            #!/bin/sh
            list=(a b)
            echo ok
            """;

    private static final String ASK_TEXT = """
            #!/bin/bash
            echo "start $1"
            read -r -p "name? " who
            echo "hello $who"
            exit 3
            """;

    /** Made up, and put together here so no scanner takes the file for a leak. */
    private static final String FAKE_TOKEN = "gh" + "p_" + "Fake0123456789abcdefFAKE0123456789ab";
    private static final String DEPLOY = JOBS + "/dep.bash";

    /** A deploy script as people write them: a blank first line, a token in it, an if for a first time. */
    private static final String DEPLOY_TEXT = String.join("\n",
            "",
            "#!/bin/bash",
            "# deploy the site",
            "TOKEN=" + FAKE_TOKEN,
            "SITE=/home/deploy/site",
            "",
            "# init",
            "mkdir -p \"$SITE\"",
            "cd \"$SITE\" || exit 1",
            "",
            "if [ -d .git ]; then",
            "  # update existing",
            "  echo updating",
            "else",
            "  # fresh clone",
            "  echo \"cloning with $TOKEN\"",
            "  sleep 4",
            "  mkdir .git",
            "fi",
            "echo done",
            "");

    private static final String LONG_TEXT = """
            #!/bin/bash
            for i in $(seq 1 60); do echo "tick $i"; sleep 1; done
            """;

    private ScriptsOnServer() {
    }

    /**
     * @param args the folder the pictures and the result go into, then the folder holding the Dockerfile
     */
    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.ENGLISH);
        try (TwoServers started = TwoServers.start(Path.of(args[1]))) {
            servers = started;
            run();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        }
        System.out.println(ScreenDriver.failures() == 0
                ? "ALL GOOD: " + ScreenDriver.passed() + " checks"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run() throws Exception {
        put("backup.sh", BACKUP_TEXT);
        put("broken.sh", BROKEN_TEXT);
        put("dash.sh", DASH_TEXT);
        put("ask.sh", ASK_TEXT);
        put("long.sh", LONG_TEXT);
        put("dep.bash", DEPLOY_TEXT);
        check("sample scripts written", docker("ls " + JOBS).contains("long.sh"));

        SshConnection connection = SshConnection.open(new SshTarget("deploy", "127.0.0.1", servers.port()),
                new SshCredentials.Password(PASSWORD.toCharArray()), hostKey -> true);
        FileBrowser files = new FileBrowser(connection, new CommandService());

        // 1. Read and checked on the server, nothing run, nothing left.
        String untouched = docker("find /tmp /var/tmp " + HOME + " -xdev | sort");
        ScriptCheck.Result backup = checked(files, BACKUP, BACKUP_TEXT);
        check("bash read it", backup.syntaxRead() && backup.syntax().isEmpty());
        check("tar and date found", backup.have().contains("tar") && backup.have().contains("date"));
        check("rsync said absent", backup.missing("rsync"));
        check("/srv/www and /srv/backups are folders", "d".equals(backup.paths().get("/srv/www"))
                && "d".equals(backup.paths().get("/srv/backups")));
        check("/nowhere said absent", "-".equals(backup.paths().get("/nowhere")));
        note("paths: " + backup.paths());
        check("shellcheck said absent", !backup.shellcheck());
        check("its rights and owner read", backup.mode().equals("644 deploy"));
        check("not executable", !backup.executable());
        check("the server's commands listed", backup.commands().contains("tar") && backup.commands().contains("ls"));
        check("nothing runs it yet", backup.cron().isEmpty() && backup.units().isEmpty());
        check("nothing written by the check", docker("find /tmp /var/tmp " + HOME + " -xdev | sort")
                .equals(untouched));
        check("nothing run by the check", docker("ls /srv/backups").isBlank());

        ScriptCheck.Result broken = checked(files, JOBS + "/broken.sh", BROKEN_TEXT);
        check("a missing fi found by bash", broken.syntaxRead() && !broken.syntax().isEmpty()
                && broken.syntax().get(0).message().contains("end of file"));
        note("bash says: line " + (broken.syntax().isEmpty() ? "?" : broken.syntax().get(0).line() + " "
                + broken.syntax().get(0).message()));
        ScriptCheck.Result dash = checked(files, JOBS + "/dash.sh", DASH_TEXT);
        check("an array found wrong by dash, line 2", dash.syntaxRead() && !dash.syntax().isEmpty()
                && dash.syntax().get(0).line() == 2);
        note("dash says: " + (dash.syntax().isEmpty() ? "?" : dash.syntax().get(0).message()));

        docker("mkdir -p /etc/systemd/system && printf '[Service]\\nExecStart=" + BACKUP
                + "\\n' > /etc/systemd/system/site-backup.service");
        ScriptCheck.Result unit = checked(files, BACKUP, BACKUP_TEXT);
        check("a unit naming it found", unit.units().stream().anyMatch(line -> line.contains("site-backup.service")));
        docker("rm -f /etc/systemd/system/site-backup.service");

        // 2. Run with an answer typed in, then stopped halfway.
        List<String> asked = new ArrayList<>();
        CommandEntry answered = connection.execInteractive("cd -- '" + JOBS + "' && bash './ask.sh' one", line -> {
            asked.add(line.text());
            if (line.waiting() && line.text().contains("name?")) {
                answerLater(line, "kubo");
            }
        }, live -> handle = live, Duration.ofSeconds(30));
        String said = String.join("\n", asked);
        check("its argument reached it", said.contains("start one"));
        check("the question seen as waiting, the answer taken", said.contains("hello kubo"));
        check("its exit code kept", answered.ran() && answered.exitCode() == 3);

        List<String> ticks = new ArrayList<>();
        long began = System.currentTimeMillis();
        CommandEntry stopped = connection.execInteractive("cd -- '" + JOBS + "' && bash './long.sh'", line -> {
            ticks.add(line.text());
            if (line.text().contains("tick 2")) {
                Thread stopper = new Thread(() -> handle.stop(), "test-stop");
                stopper.setDaemon(true);
                stopper.start();
            }
        }, live -> handle = live, Duration.ofSeconds(90));
        long took = System.currentTimeMillis() - began;
        check("stopped halfway", !stopped.success() && took < 20_000 && ticks.stream()
                .noneMatch(line -> line.contains("tick 20")));
        Thread.sleep(1500);
        check("nothing of it left running", docker("pgrep -f 'bash ./[l]ong.sh' || true").isBlank());

        // 3. Root, the way the screen gets it: deploy's sudo password.
        RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        root.privilege().setPassword(PASSWORD.toCharArray());
        root.refresh();
        FileBrowser asRoot = new FileBrowser(connection, new CommandService());
        asRoot.setRootSession(root);
        check("root reached with sudo's password", asRoot.elevated());

        rootFiles = asRoot;
        onScreen(files, asRoot);
    }

    private static FileBrowser rootFiles;

    private static volatile SshConnection.Live handle;

    private static void answerLater(SshConnection.Line line, String answer) {
        Thread thread = new Thread(() -> {
            long until = System.currentTimeMillis() + 5_000;
            while (handle == null && System.currentTimeMillis() < until) {
                Thread.onSpinWait();
            }
            handle.answer(answer.toCharArray());
        }, "test-answer");
        thread.setDaemon(true);
        thread.start();
    }

    private static void onScreen(FileBrowser files, FileBrowser asRoot) throws Exception {
        EditorWindow window = fx(() -> {
            EditorWindow opened = new EditorWindow(asRoot, BACKUP, saved -> { });
            opened.show();
            return opened;
        });
        Stage stage = (Stage) fieldOf(window, "stage");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(735);
        });
        Parent screen = fx(() -> root(stage));
        FileEditor editor = fx(() -> (FileEditor) find(screen, "FileEditor"));
        waitFor("the workbench read and checked", () -> texts(screen).contains("bash reads it"), 30_000);
        ScriptPanel panel = fx(editor::scriptPanel);
        check("the workbench shown for a .sh", panel != null);
        check("rsync said absent, with its install", texts(screen).contains("rsync"));
        check("Kubo's finding: rm on $DEST without quotes", texts(screen).contains("rm on $DEST without quotes"));
        check("shellcheck said absent", texts(screen).contains("shellcheck absent"));
        Thread.sleep(600);
        shot(stage, "s1-reading");

        // shellcheck installed from its line: the click.
        Button install = fx(() -> beside(screen, "shellcheck absent", "install"));
        check("shellcheck offers its install, root on", install != null);
        act(install::fire);
        waitFor("shellcheck installed, then its findings", () -> texts(screen).contains("SC2086"), 300_000);
        check("shellcheck on the server now", !docker("command -v shellcheck").isBlank());
        ScriptCheck.Result linted = checked(files, BACKUP, BACKUP_TEXT);
        check("its finding on line 13", linted.shellcheck() && linted.lint().stream()
                .anyMatch(problem -> problem.code().endsWith("2086") && problem.line() == 13));
        note("shellcheck: " + linted.lint());
        check("a variable set to a plain path left alone, as shellcheck does", linted.lint().stream()
                .noneMatch(problem -> problem.line() == 11));
        Thread.sleep(600);
        shot(stage, "s2-shellcheck");

        // A fix, as a click writes it.
        press(screen, "quote");
        TextArea area = fx(() -> (TextArea) editor.area());
        waitFor("the rm quoted in the text", () -> area.getText().contains("rm -f \"$DEST\"/old/*"), 5_000);
        waitFor("the finding gone once read again", () -> !texts(screen).contains("rm on $DEST without quotes"),
                5_000);

        // Made executable.
        press(screen, "make it executable");
        waitFor("executable on the server", () -> docker("stat -c %a " + BACKUP).strip().equals("755"), 15_000);
        waitFor("said executable", () -> texts(screen).contains("[ EXEC ]"), 20_000);
        check("still deploy's", docker("stat -c %U " + BACKUP).strip().equals("deploy"));

        // 4. Cron: added, paused, resumed, its log read, removed.
        act(() -> panel.showTab(1));
        waitFor("cron read", () -> texts(screen).contains("no cron line runs it"), 30_000);
        act(() -> panel.schedule().choose("daily", "02:30", ""));
        press(screen, "add to cron");
        waitFor("one cron line runs it", () -> texts(screen).contains("1 cron line runs it"), 30_000);
        String crontab = docker("crontab -l -u deploy");
        check("the line in deploy's crontab", crontab.contains("30 2 * * * cd " + JOBS + " && bash " + BACKUP
                + " >> $HOME/backup.log 2>&1"));
        note("crontab: " + crontab.strip().replace('\n', '|'));
        Thread.sleep(600);
        shot(stage, "s3-cron");

        ScriptCheck.Result own = checked(files, BACKUP, BACKUP_TEXT);
        check("the check sees it in deploy's crontab", own.cron().stream()
                .anyMatch(line -> line.startsWith("crontab:") && line.contains(BACKUP)));
        ScriptCheck.Result spool = checked(asRoot, BACKUP, BACKUP_TEXT);
        check("and as root, in the spool", spool.cron().stream()
                .anyMatch(line -> line.startsWith("crontab of deploy") && line.contains(BACKUP)));

        press(screen, "pause");
        waitFor("paused in the crontab", () -> docker("crontab -l -u deploy").contains("#kubo-off 30 2 * * *"),
                30_000);
        waitFor("said paused", () -> button(screen, "resume") != null, 30_000);
        press(screen, "resume");
        waitFor("on again", () -> docker("crontab -l -u deploy").lines()
                .anyMatch(line -> line.startsWith("30 2 * * *")), 30_000);
        waitFor("said on", () -> button(screen, "pause") != null, 30_000);

        docker("printf 'first run\\nsecond run\\n' > " + HOME + "/backup.log && chown deploy:deploy " + HOME
                + "/backup.log");
        Button log = fx(() -> startingWith(screen, "last lines of"));
        check("its log offered", log != null);
        act(log::fire);
        waitFor("its log read from deploy's home, root on", () -> texts(screen).contains("second run"), 15_000);
        Thread.sleep(400);
        shot(stage, "s4-cron-log");

        press(screen, "remove");
        waitFor("removed", () -> texts(screen).contains("no cron line runs it"), 30_000);
        check("gone from the crontab", !docker("crontab -l -u deploy 2>&1").contains(BACKUP));

        // 5. Run: saved first, refused as deploy, then with sudo and the password asked in place.
        act(() -> panel.showTab(3));
        press(screen, "save and run");
        waitFor("saved and run", () -> texts(screen).contains("[ FAIL ] exit 2"), 30_000);
        check("saved before it ran", docker("cat " + BACKUP).contains("rm -f \"$DEST\"/old/*"));
        check("saved as root, still deploy's", docker("stat -c %U " + BACKUP).strip().equals("deploy"));
        check("tar's refusal shown", output(screen).contains("Permission denied"));
        shot(stage, "s5-run-refused");

        act(() -> {
            for (Node node : all(screen)) {
                if (node instanceof CheckBox box && "with sudo".equals(box.getText())) {
                    box.setSelected(true);
                }
            }
        });
        press(screen, "run");
        waitFor("sudo asks its password in place", () -> password(screen) != null, 20_000);
        Thread.sleep(300);
        shot(stage, "s6-run-password");
        act(() -> password(screen).setText(PASSWORD));
        press(screen, "send");
        waitFor("run as root", () -> texts(screen).contains("[  OK  ] exit 0"), 30_000);
        check("it printed what it saved", output(screen).contains("saved site-"));
        check("the password never shown", !output(screen).contains(PASSWORD));
        check("the archive made", docker("ls /srv/backups").contains("site-"));
        ScriptStepsView steps = fx(panel::runSteps);
        int ifRsync = fx(() -> step(steps, 8));
        int insideIf = fx(() -> step(steps, 9));
        int saved = fx(() -> step(steps, 13));
        note("steps of backup.sh: " + fx(() -> outline(steps)));
        check("followed through sudo: the if and the last step reached", fx(() -> ifRsync >= 0
                && steps.wasReached(ifRsync) && saved >= 0 && steps.wasReached(saved)));
        check("the rsync step, rsync absent, never reached", fx(() -> insideIf >= 0 && !steps.wasReached(insideIf)));
        Thread.sleep(400);
        shot(stage, "s7-run-sudo");
        act(stage::close);

        deployScript();
    }

    /**
     * A deploy script with a token in it: hidden on the screen, its run's output masked, its rights closed to
     * others; its #! moved to line 1; its run followed step by step, the branch it took lit.
     */
    private static void deployScript() throws Exception {
        String homeMode = docker("stat -c %a " + HOME).strip();
        docker("chmod 755 " + HOME + " " + JOBS);
        EditorWindow window = fx(() -> {
            EditorWindow opened = new EditorWindow(rootFiles, DEPLOY, saved -> { });
            opened.show();
            return opened;
        });
        Stage stage = (Stage) fieldOf(window, "stage");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(735);
        });
        Parent screen = fx(() -> root(stage));
        FileEditor editor = fx(() -> (FileEditor) find(screen, "FileEditor"));
        waitFor("dep.bash read and checked", () -> texts(screen).contains("bash reads it"), 30_000);
        ScriptPanel panel = fx(editor::scriptPanel);
        TextArea area = fx(() -> (TextArea) editor.area());

        check("the token named", texts(screen).contains("GitHub token in plain text"));
        int at = fx(() -> area.getText().indexOf(FAKE_TOKEN)) + 6;
        ShellOverlay overlay = (ShellOverlay) fieldOf(editor, "overlay");
        check("the token hidden on the screen, the text itself untouched", fx(() -> overlay.hiddenAt(at)
                && !overlay.hiddenAt(at - 8) && area.getText().contains(FAKE_TOKEN)));
        check("#! on line 2 said late, not missing", texts(screen).contains("#! on line 2, only line 1 counts")
                && !texts(screen).contains("no #! line"));
        check("its folder and where it works kept above the tabs", texts(screen).contains("site"));
        waitFor("every account reads it, said", () -> texts(screen).contains("every account of the server reads it"),
                15_000);
        Thread.sleep(500);
        shot(stage, "s8-deploy-secret");

        press(screen, "close it to others");
        waitFor("closed to others on the server", () -> docker("stat -c %a " + DEPLOY).strip().equals("640"),
                20_000);
        waitFor("the risk gone once checked again", () -> !texts(screen).contains(
                "every account of the server reads it"), 20_000);
        check("still deploy's", docker("stat -c %U " + DEPLOY).strip().equals("deploy"));

        docker("chmod 644 " + DEPLOY + " && chmod 750 " + JOBS);
        press(screen, "check");
        waitFor("checked again", () -> holds(() -> panel.lastCheck() != null
                && panel.lastCheck().reach().equals("no")), 20_000);
        Thread.sleep(500);
        check("readable by others but out of their reach: no risk said", fx(() -> panel.lastCheck() != null
                && panel.lastCheck().reach().equals("no")) && !texts(screen).contains(
                "every account of the server reads it") && !texts(screen).contains(
                "its rights let every account read it"));
        docker("chmod 755 " + JOBS);

        press(screen, "move to line 1");
        waitFor("#! moved to line 1", () -> holds(() -> area.getText().startsWith("#!/bin/bash\n")), 5_000);
        waitFor("the late #! gone once read again", () -> !texts(screen).contains(
                "#! on line 2, only line 1 counts"), 5_000);

        act(() -> panel.runner().argumentsField().setText("--fresh"));
        check("cron takes the run's arguments", fx(() -> panel.schedule().argumentsField().getText())
                .equals("--fresh"));
        act(() -> panel.runner().argumentsField().setText(""));

        // The first run: no .git yet, the fresh clone.
        String temps = docker("ls -a /tmp | grep -c '^tmp\\.' || true").strip();
        act(() -> panel.showTab(3));
        press(screen, "save and run");
        // After saving, the reading of the moved text comes back: lines are one less.
        waitFor("the run followed to the sleep, line 16", () -> texts(screen).contains("line 16"), 30_000);
        check("the editor marks the line it is on", (int) fieldOf(editor, "runningLine") == 16);
        Thread.sleep(300);
        shot(stage, "s9-deploy-running");
        waitFor("the first run ended", () -> texts(screen).contains("[  OK  ] exit 0"), 30_000);
        ScriptStepsView steps = fx(panel::runSteps);
        note("steps of dep.bash: " + fx(() -> outline(steps)));
        int fresh = fx(() -> step(steps, 15));
        int update = fx(() -> step(steps, 12));
        check("the fresh clone reached, the update not", fx(() -> fresh >= 0 && update >= 0
                && steps.wasReached(fresh) && !steps.wasReached(update)));
        check("its output masked", output(screen).contains("cloning with ghp_")
                && !output(screen).contains(FAKE_TOKEN.substring(4)));
        check("the line mark gone once ended", (int) fieldOf(editor, "runningLine") == 0);
        check("the file that told the lines removed", docker("ls -a /tmp | grep -c '^tmp\\.' || true").strip()
                .equals(temps));
        Thread.sleep(300);
        shot(stage, "s10-deploy-fresh");

        // The second: .git there, the update.
        press(screen, "run");
        waitFor("the second run ended", () -> texts(screen).contains("[  OK  ] exit 0")
                && output(screen).contains("updating"), 30_000);
        check("the update reached, the fresh clone not", fx(() -> steps.wasReached(update)
                && !steps.wasReached(fresh)));
        Thread.sleep(300);
        shot(stage, "s11-deploy-update");
        act(stage::close);
        docker("chmod " + homeMode + " " + HOME);
    }

    /** A test made on the FX thread; false when it could not be made. */
    private static boolean holds(java.util.concurrent.Callable<Boolean> test) {
        try {
            return fx(test);
        } catch (Exception e) {
            return false;
        }
    }

    private static int step(ScriptStepsView steps, int line) {
        return com.kubo.shell.ScriptSteps.at(steps.steps(), line);
    }

    private static String outline(ScriptStepsView steps) {
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < steps.steps().size(); k++) {
            var step = steps.steps().get(k);
            out.append(step.from()).append('-').append(step.to()).append(' ').append(step.title())
                    .append(steps.wasReached(k) ? " *" : "").append(" | ");
        }
        return out.toString();
    }

    // Steps

    /** The check the panel makes, from the reading it makes. */
    private static ScriptCheck.Result checked(FileBrowser browser, String path, String text) {
        ScriptReading reading = ScriptReading.read(text, path.substring(path.lastIndexOf('/') + 1));
        return browser.checkScript(path, reading.interpreter(), reading.programNames(), reading.absolutePaths(),
                text);
    }

    /** A button saying {@code word} on the same line as a label saying {@code label}. */
    private static Button beside(Parent within, String label, String word) {
        for (Node node : all(within)) {
            if (node instanceof HBox line && shown(line) && line.getChildren().stream()
                    .anyMatch(child -> child instanceof Labeled labeled && label.equals(labeled.getText()))) {
                for (Node child : line.getChildren()) {
                    if (child instanceof Button button && word.equals(button.getText()) && !button.isDisabled()) {
                        return button;
                    }
                }
            }
        }
        return null;
    }

    private static Button button(Parent within, String text) {
        try {
            return fx(() -> ScreenDriver.button(within, text));
        } catch (Exception e) {
            return null;
        }
    }

    private static Button startingWith(Parent within, String start) {
        for (Node node : all(within)) {
            if (node instanceof Button button && button.getText() != null && button.getText().startsWith(start)
                    && shown(button) && !button.isDisabled()) {
                return button;
            }
        }
        return null;
    }

    private static String output(Parent within) {
        try {
            return fx(() -> {
                for (Node node : all(within)) {
                    if (node instanceof TextArea area && area.getStyleClass().contains("script-output")) {
                        return area.getText();
                    }
                }
                return "";
            });
        } catch (Exception e) {
            return "";
        }
    }

    // The server itself

    /** A script of deploy's, written as is: through base64, so no quote of it reaches docker. */
    private static void put(String name, String text) {
        String encoded = Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
        docker("mkdir -p " + JOBS + " && echo " + encoded + " | base64 -d > " + JOBS + "/" + name
                + " && chown -R deploy:deploy " + JOBS + " && chmod 644 " + JOBS + "/" + name);
    }

    private static String docker(String command) {
        return servers.exec(WEB, command);
    }
}
