package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;
import static com.kubo.ui.files.TwoServers.PASSWORD;
import static com.kubo.ui.files.TwoServers.WEB;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.conf.ConfApply;
import com.kubo.conf.ConfCheck;
import com.kubo.conf.ConfKind;
import com.kubo.conf.ConfReading;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.files.FileBrowser;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Configuration files on a real Debian server, nginx and sshd installed and running: read and checked by the
 * programs that load them, without changing anything; a site enabled and its missing folder made; a change refused by
 * nginx -t and the previous version put back while nginx keeps serving; a change accepted and nginx's workers
 * replaced; an sshd change that would shut Kubo out told before it is applied, behind Docker's port mapping; a
 * harmless one applied and Kubo still let in. Then the same through the editor's workbench.
 *
 * <p>Run with {@code gradlew confTest}. Needs Docker and a screen. The pictures and result.txt land in
 * build/reports/conf-test.
 */
public final class ConfsOnServer {

    private static final String SITE = "/etc/nginx/sites-available/shop.test";
    private static final String SSHD = "/etc/ssh/sshd_config";
    private static final String ENV = "/srv/shop/.env";
    private static TwoServers servers;

    private static final String SITE_TEXT = """
            server {
                listen 80;
                server_name shop.test;
                root /var/www/shop;

                location /api/ {
                    proxy_pass http://127.0.0.1:3000;
                }

                location /old/ {
                    proxy_pass http://127.0.0.1:3999;
                }

                access_log /var/log/nginx/shop.access.log;
            }
            """;

    /** What the site forwards to: an app on 127.0.0.1:3000, played by nginx itself. */
    private static final String APP_TEXT = """
            server {
                listen 127.0.0.1:3000;
                return 200 "app\\n";
            }
            """;

    /** Made up, and put together here so no scanner takes the file for a leak. */
    private static final String FAKE_PASSWORD = "Fake" + "Pw" + "9x2";

    private static final String ENV_TEXT = String.join("\n",
            "APP_ENV=production",
            "DATABASE_URL=postgres://shop:" + FAKE_PASSWORD + "@127.0.0.1:5432/shop",
            "UPLOAD_DIR=/srv/shop/uploads",
            "");

    private ConfsOnServer() {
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
        note(ScreenDriver.failures() == 0
                ? ScreenDriver.passed() + " checks, ALL GOOD"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run() throws Exception {
        // The server: nginx installed and started by hand, as in a container nothing starts it.
        String installed = slow("apt-get update -qq > /tmp/apt.log 2>&1 && DEBIAN_FRONTEND=noninteractive "
                + "apt-get install -y -qq --no-install-recommends nginx iproute2 >> /tmp/apt.log 2>&1; echo apt $?");
        note("apt: " + installed.strip().replace('\n', '|'));
        waitFor("nginx and ss installed", () -> !docker("command -v nginx && command -v ss && dpkg -s nginx 2>/dev/null "
                + "| grep -q 'ok installed' && echo yes").isBlank() && !docker("pgrep -x 'apt-get|dpkg'").strip()
                .matches("\\d+(\\s+\\d+)*"), 300_000);
        put("/etc/nginx/conf.d/app.conf", APP_TEXT);
        put(SITE, SITE_TEXT);
        put(ENV, ENV_TEXT);
        docker("nginx -s stop 2>/dev/null; sleep 1; nginx");
        check("nginx runs", !docker("pgrep -x nginx").isBlank());

        SshConnection connection = SshConnection.open(new SshTarget("deploy", "127.0.0.1", servers.port()),
                new SshCredentials.Password(PASSWORD.toCharArray()), hostKey -> true);
        FileBrowser files = new FileBrowser(connection, new CommandService());
        RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        root.privilege().setPassword(PASSWORD.toCharArray());
        root.refresh();
        FileBrowser asRoot = new FileBrowser(connection, new CommandService());
        asRoot.setRootSession(root);
        check("root reached with sudo's password", asRoot.elevated());

        nginx(files, asRoot);
        sshd(asRoot);
        others(asRoot);
        onScreen(asRoot);
        connection.close();
    }

    // nginx, through the calls the workbench makes

    private static void nginx(FileBrowser files, FileBrowser asRoot) throws Exception {
        ConfReading reading = ConfReading.read(ConfKind.NGINX, SITE, SITE_TEXT);
        String untouched = docker("find /etc/nginx /tmp /var/tmp -xdev | sort; ls -l /etc/nginx/sites-enabled");

        ConfCheck.Result plain = files.checkConf(reading, SITE, SITE_TEXT);
        check("read without root", plain.read() && !plain.root());
        check("nginx -t not run without root, and said so", plain.engine().status() < 0
                && plain.engine().note().equals("needs root"));
        check("what listens read without root", plain.answers("tcp", "127.0.0.1", 3000));

        ConfCheck.Result first = asRoot.checkConf(reading, SITE, SITE_TEXT);
        check("read as root", first.read() && first.root());
        check("nginx there and running", first.engine().there() && first.engine().running());
        check("nginx -t passes", first.engine().status() == 0);
        note("nginx -t: " + first.engine().test());
        check("the app on 3000 answers, nginx itself", first.answers("tcp", "127.0.0.1", 3000)
                && first.listening("tcp", "127.0.0.1", 3000).get(0).process().equals("nginx"));
        check("nothing on 3999", !first.answers("tcp", "127.0.0.1", 3999));
        check("its root folder said absent", "-".equals(first.paths().get("/var/www/shop")));
        check("not in sites-enabled yet", first.engine().enabled().isEmpty());
        note("rights: " + first.mode() + " " + first.owner() + " " + first.group());
        check("its rights read", first.mode().endsWith("644") && first.owner().equals("root"));
        check("nothing changed by the checks", docker("find /etc/nginx /tmp /var/tmp -xdev | sort; "
                + "ls -l /etc/nginx/sites-enabled").equals(untouched));

        // Enabled, and its folder made, the way the buttons do it.
        CommandEntry linked = asRoot.confAction(ConfApply.enable(SITE));
        check("the site linked in sites-enabled", linked.success()
                && docker("readlink /etc/nginx/sites-enabled/shop.test").strip().equals(SITE));
        check("its folder made", asRoot.createFolder("/var/www/shop").success()
                && docker("test -d /var/www/shop && echo yes").strip().equals("yes"));
        Thread.sleep(2100);
        CommandEntry written = asRoot.write(SITE, SITE_TEXT.replace("server_name shop.test;",
                "server_name shop.test www.shop.test;"), false, Optional.empty());
        check("a change written", written.success());
        ConfCheck.Result second = asRoot.checkConf(reading, SITE, docker("cat " + SITE));
        check("loaded through the link now", second.engine().enabled().contains("/etc/nginx/sites-enabled/shop.test"));
        check("the folder there now", "d".equals(second.paths().get("/var/www/shop")));
        check("nginx.conf includes it", second.engine().includedBy().contains("/etc/nginx/nginx.conf"));
        check("changed after nginx read it", second.changedSinceLoaded());

        // Refused: nginx -t says no, nothing reloaded.
        String workers = workers();
        String broken = SITE_TEXT.replace("proxy_pass http://127.0.0.1:3999;", "proxy_pass http://127.0.0.1:3999");
        asRoot.write(SITE, broken, false, Optional.empty());
        ConfApply.Outcome refused = asRoot.applyConf(ConfKind.NGINX, SITE);
        check("the test refused it", refused.read() && refused.refused() && refused.reload() < 0);
        note("nginx -t said: " + refused.testLines());
        check("the refusal points at the file", String.join(" ", refused.testLines()).contains("shop.test"));
        check("nginx not reloaded, still serving", workers().equals(workers) && !workers.isBlank());

        // Accepted: tested, read again, new workers.
        String good = SITE_TEXT.replace("    root /var/www/shop;\n", "    root /var/www/shop;\n    add_header X-Kubo yes;\n");
        asRoot.write(SITE, good, false, Optional.empty());
        ConfApply.Outcome passed = asRoot.applyConf(ConfKind.NGINX, SITE);
        check("the test passed and nginx read it again", passed.passed() && passed.test() == 0 && passed.reload() == 0);
        check("nginx still runs", passed.running().equals("yes"));
        waitFor("nginx's workers replaced", () -> !workers().equals(workers), 10_000);
    }

    private static String workers() {
        return docker("pgrep -P $(pgrep -o -x nginx) | sort | tr '\\n' ' '").strip();
    }

    // sshd: Kubo's own door

    private static void sshd(FileBrowser asRoot) throws Exception {
        String original = docker("cat " + SSHD);
        ConfReading reading = ConfReading.read(ConfKind.SSHD, SSHD, original);
        ConfCheck.Session me = asRoot.signedIn();
        check("Kubo signs in by password, through Docker's port", !me.byKey() && me.port() == servers.port());

        ConfCheck.Result now = asRoot.checkConf(reading, SSHD, original);
        check("sshd there and running", now.engine().there() && now.engine().running());
        check("sshd -t passes", now.engine().status() == 0);
        note("Kubo's connection, as the server saw it: " + now.engine().session().get("@lport") + " from "
                + now.engine().sessionAddress());
        check("the port the server saw is 22, not Docker's", "22".equals(now.engine().session().get("@lport")));
        check("as it is, Kubo still gets in", ConfApply.lockout(now.engine().session(), me).isEmpty());

        check("passwords off: told before it is applied",
                lockout(asRoot, "PasswordAuthentication no\n" + original).contains("passwords refused"));
        check("only alice: told", lockout(asRoot, "AllowUsers alice\n" + original).contains("not in AllowUsers"));
        check("another port: told", lockout(asRoot, "Port 2222\n" + original).contains("port {0} closed"));
        check("deploy allowed: nothing told", lockout(asRoot, "AllowUsers deploy alice\n" + original).isEmpty());
        check("nothing written by the checks", docker("cat " + SSHD).equals(original));

        // A harmless change applied: sshd reads it, and Kubo gets in again.
        String changed = original + (original.endsWith("\n") ? "" : "\n") + "ClientAliveInterval 120\n";
        asRoot.write(SSHD, changed, false, Optional.empty());
        ConfApply.Outcome applied = asRoot.applyConf(ConfKind.SSHD, SSHD);
        check("sshd -t passed and sshd read it again", applied.passed() && applied.test() == 0);
        check("sshd still runs", applied.running().equals("yes"));
        waitFor("sshd uses it", () -> docker("sshd -T 2>/dev/null | grep -i '^clientaliveinterval'").contains("120"),
                10_000);
        try (SshConnection again = SshConnection.open(new SshTarget("deploy", "127.0.0.1", servers.port()),
                new SshCredentials.Password(PASSWORD.toCharArray()), hostKey -> true)) {
            check("Kubo let in again after the reload", again.exec("echo in").output().strip().equals("in"));
        }

        // Refused: a typo, the previous version put back by the caller.
        asRoot.write(SSHD, changed + "PermitRootLogn no\n", false, Optional.empty());
        ConfApply.Outcome typo = asRoot.applyConf(ConfKind.SSHD, SSHD);
        check("a typo refused by sshd -t", typo.refused());
        note("sshd -t said: " + typo.testLines());
        asRoot.write(SSHD, original, false, Optional.empty());
        ConfApply.Outcome back = asRoot.applyConf(ConfKind.SSHD, SSHD);
        check("the original back and read", back.passed());
    }

    private static List<String> lockout(FileBrowser asRoot, String text) {
        ConfReading reading = ConfReading.read(ConfKind.SSHD, SSHD, text);
        ConfCheck.Result result = asRoot.checkConf(reading, SSHD, text);
        return ConfApply.lockout(result.engine().session(), asRoot.signedIn()).stream().map(w -> w[0]).toList();
    }

    // An app's variables, WireGuard absent

    private static void others(FileBrowser asRoot) throws Exception {
        ConfReading env = ConfReading.read(ConfKind.ENV, ENV, ENV_TEXT);
        ConfCheck.Result read = asRoot.checkConf(env, ENV, ENV_TEXT);
        check("the database address read, nothing on 5432", read.read() && env.addresses().contains("127.0.0.1:5432")
                && !read.answers("tcp", "127.0.0.1", 5432));
        check("the uploads folder said absent", "-".equals(read.paths().get("/srv/shop/uploads")));
        check("a .env is only saved", ConfApply.plan(ConfKind.ENV, ENV).size() == 1);

        String wg = "[Interface]\nAddress = 10.8.0.1/24\nListenPort = 51820\n";
        ConfReading wireguard = ConfReading.read(ConfKind.WIREGUARD, "/etc/wireguard/wg0.conf", wg);
        ConfCheck.Result absent = asRoot.checkConf(wireguard, "/etc/wireguard/wg0.conf", wg);
        check("WireGuard said not installed", absent.read() && !absent.engine().there());
        check("a file not written yet said so", absent.mode().isEmpty());

        String unitText = "[Unit]\nDescription=shop\n\n[Service]\nExecStart=/usr/bin/shop\n";
        ConfReading unit = ConfReading.read(ConfKind.SYSTEMD, "/etc/systemd/system/shop.service", unitText);
        ConfCheck.Result noSystemd = asRoot.checkConf(unit, "/etc/systemd/system/shop.service", unitText);
        check("no systemd in a container, said", noSystemd.read() && !noSystemd.systemd());
        check("a program absent said so", "-".equals(noSystemd.paths().get("/usr/bin/shop"))
                || !noSystemd.programs().containsKey("/usr/bin/shop"));
    }

    // The same through the editor

    private static void onScreen(FileBrowser asRoot) throws Exception {
        asRoot.write(SITE, SITE_TEXT, false, Optional.empty());
        asRoot.applyConf(ConfKind.NGINX, SITE);
        Stage stage = open(asRoot, SITE);
        Parent screen = fx(() -> root(stage));
        FileEditor editor = fx(() -> (FileEditor) find(screen, "FileEditor"));
        ConfPanel panel = fx(editor::confPanel);
        check("the workbench shown for an nginx site", panel != null);
        waitFor("checked on the server", () -> quietly(() -> panel.lastCheck() != null), 30_000);
        check("the margin and the colours stand on the very lines of the text", fx(() -> {
            TextArea text = (TextArea) editor.area();
            var skin = (javafx.scene.control.skin.TextAreaSkin) text.getSkin();
            int last = text.getText().stripTrailing().lastIndexOf('\n') + 1;
            long lines = text.getText(0, last).chars().filter(c -> c == '\n').count();
            double apart = skin.getCharacterBounds(last).getMinY() - skin.getCharacterBounds(0).getMinY();
            return Math.abs(apart - lines * (double) fieldOf(editor, "lineHeight")) < 1;
        }));
        check("its kind and what it does", fx(() -> texts(screen).contains("FORWARDS")));
        check("nothing on 3999, said on its line", fx(() -> {
            List<?> targets = (List<?>) fieldOf(find(screen, "ConfMap"), "targets");
            List<String> lines = SITE_TEXT.lines().toList();
            return targets.stream().map(ConfMap.Target.class::cast).anyMatch(target ->
                    target.name().contains("127.0.0.1:3999") && target.note().equals("nothing listens")
                    && target.lines().stream().anyMatch(line -> lines.get(line - 1).contains(":3999;")));
        }));
        Thread.sleep(600);
        shot(stage, "c1-reading");

        act(() -> panel.showTab(1));
        Thread.sleep(300);
        String live = fx(() -> texts(screen));
        check("nginx runs, said", live.contains("nginx runs"));
        check("loaded through its link", live.contains("loaded through /etc/nginx/sites-enabled/shop.test"));
        check("nginx -t passes, said", live.contains("nginx -t passes"));
        shot(stage, "c2-live");

        // A change nginx refuses: applied, refused, the previous version back on the server, the edit kept here.
        TextArea area = fx(() -> (TextArea) editor.area());
        String before = docker("cat " + SITE);
        act(() -> {
            panel.showTab(0);
            int at = area.getText().indexOf("127.0.0.1:3999;") + "127.0.0.1:3999".length();
            area.replaceText(at, at + 1, "");
        });
        waitFor("the missing ; read", () -> said(screen).contains("without its ;"), 5_000);
        act(() -> panel.showTab(1));
        press(screen, "apply");
        waitFor("the test refused it", () -> said(screen).contains("test refused it"), 30_000);
        waitFor("the previous version back", () -> said(screen)
                .contains("previous version back on the server"), 30_000);
        check("the server has the previous text", docker("cat " + SITE).equals(before));
        check("the edit kept in the editor, unsaved", fx(() -> !area.getText().contains("127.0.0.1:3999;")
                && editor.isDirty()));
        check("nginx still runs", !docker("pgrep -x nginx").isBlank());
        Thread.sleep(400);
        shot(stage, "c3-refused");

        // Fixed from its finding, applied.
        act(() -> panel.showTab(0));
        press(screen, "add ;");
        waitFor("the ; back", () -> quietly(() -> area.getText().contains("127.0.0.1:3999;")), 5_000);
        act(() -> panel.showTab(1));
        press(screen, "apply");
        waitFor("read again by nginx", () -> said(screen).contains("read again by nginx"), 30_000);
        check("saved", fx(() -> !editor.isDirty()));
        Thread.sleep(400);
        shot(stage, "c4-applied");

        act(() -> panel.showTab(3));
        Thread.sleep(300);
        String versions = fx(() -> texts(screen));
        check("the versions of the session", versions.contains("refused") && versions.contains("applied")
                && versions.contains("opened"));
        shot(stage, "c5-versions");
        act(stage::close);

        // sshd: an edit that would shut Kubo out is told, and not applied.
        Stage sshd = open(asRoot, SSHD);
        Parent sshdScreen = fx(() -> root(sshd));
        FileEditor sshdEditor = fx(() -> (FileEditor) find(sshdScreen, "FileEditor"));
        ConfPanel sshdPanel = fx(sshdEditor::confPanel);
        waitFor("sshd_config checked", () -> quietly(() -> sshdPanel.lastCheck() != null), 30_000);
        act(() -> sshdPanel.showTab(1));
        waitFor("Kubo still gets in, said", () -> said(sshdScreen).contains("Kubo still gets in"), 10_000);
        TextArea sshdArea = fx(() -> (TextArea) sshdEditor.area());
        act(() -> sshdArea.insertText(0, "AllowUsers alice\n"));
        Thread.sleep(500);
        press(sshdScreen, "check first");
        waitFor("told Kubo would be shut out", () -> said(sshdScreen)
                .contains("Kubo would be shut out"), 30_000);
        check("no apply offered", fx(() -> ScreenDriver.button(sshdScreen, "apply") == null)
                && fx(() -> texts(sshdScreen)).contains("refused: Kubo would be shut out"));
        check("sshd_config untouched", !docker("cat " + SSHD).contains("AllowUsers alice"));
        Thread.sleep(400);
        shot(sshd, "c6-sshd-lock");
        act(sshd::close);
    }

    /** What the screen says, for a wait: nothing when it could not be read. */
    private static String said(Parent screen) {
        try {
            return fx(() -> texts(screen));
        } catch (Exception e) {
            return "";
        }
    }

    /** A question asked on the screen's thread, for a wait: false when it could not be asked. */
    private static boolean quietly(java.util.concurrent.Callable<Boolean> question) {
        try {
            return fx(question);
        } catch (Exception e) {
            return false;
        }
    }

    private static Stage open(FileBrowser browser, String path) throws Exception {
        EditorWindow window = fx(() -> {
            EditorWindow opened = new EditorWindow(browser, path, saved -> { });
            opened.show();
            return opened;
        });
        Stage stage = (Stage) fieldOf(window, "stage");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(735);
        });
        return stage;
    }

    // The server

    private static void put(String path, String text) {
        String encoded = Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
        docker("mkdir -p $(dirname " + path + ") && echo " + encoded + " | base64 -d > " + path);
    }

    private static String docker(String command) {
        return servers.exec(WEB, command);
    }

    /** A command that takes a while, as an install does. */
    private static String slow(String command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder("docker", "exec", WEB, "sh", "-c", command).redirectErrorStream(true)
                .start();
        String said = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (!process.waitFor(600, TimeUnit.SECONDS)) {
            process.destroyForcibly();
        }
        return said;
    }
}
