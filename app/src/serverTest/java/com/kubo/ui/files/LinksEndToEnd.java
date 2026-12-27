package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.saidDone;
import static com.kubo.ui.files.ScreenDriver.saidProblem;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;
import static com.kubo.ui.files.TwoServers.DB;
import static com.kubo.ui.files.TwoServers.PASSWORD;
import static com.kubo.ui.files.TwoServers.WEB;

import com.kubo.KuboApp;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.links.Access;
import com.kubo.links.Link;
import com.kubo.privilege.RootAccess;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.trust.Held;
import com.kubo.trust.Power;
import com.kubo.trust.ServerTrust;
import com.kubo.trust.TrustGraph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.PathPicker;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Server links from start to end, on two real Linux servers and through Kubo's real windows: link db-01 from web-01,
 * open it through web-01, open db-01's card in the files of web-01 and send files both ways, swap the two, give the link write then root
 * rights, see who enters where across the two and close a stranger's door, and remove the link. Each step is checked on screen and on the servers themselves.
 *
 * <p>Run with {@code gradlew serverTest}. Needs Docker and a screen. The pictures and result.txt land in
 * build/reports/server-test.
 */
public final class LinksEndToEnd {

    private static TwoServers servers;

    private LinksEndToEnd() {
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
        // JavaFX keeps threads of its own: the answer is the exit code.
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run() throws Exception {
        SshConnection a = SshConnection.open(new SshTarget("deploy", "127.0.0.1", servers.port()),
                new SshCredentials.Password(PASSWORD.toCharArray()), hostKey -> true);
        Stage main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 735, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> { });
            window.setContent(deck);
            stage.show();
            deck.start(a);
            return stage;
        });
        Server web = fx(Servers::first);
        check("main window holds web-01", web != null && web.open());
        waitFor("web-01 named by its host name", () -> web.name().equals("web-01"), 30_000);
        waitFor("links of web-01 read by the main screen", () -> web.links() != null, 30_000);

        // 1. The servers screen: the journal goes once the links are read; "re-read" comes back.
        act(() -> web.openScreen("servers"));
        waitFor("servers window open", () -> Servers.window(web, "servers") != null, 15_000);
        Stage servers = fx(() -> Servers.window(web, "servers"));
        waitFor("journal over the servers screen goes away", () -> !journalShowing(servers), 20_000);
        shot(servers, "01-servers-read");
        press(root(servers), "re-read");
        waitFor("re-read ends", () -> !busy(servers), 20_000);

        // 2. Link db-01 through the card, reached from web-01.
        press(root(servers), "link a server");
        waitFor("link card open", () -> field(card(servers), "db-01.example.org:22") != null, 5_000);
        act(() -> {
            field(card(servers), "db-01.example.org:22").setText("db-01");
            field(card(servers), "root").setText("deploy");
        });
        typePassword(servers);
        press(card(servers), "reach");
        waitFor("new host key asked", () -> button(card(servers), "trust") != null, 30_000);
        shot(servers, "02-trust");
        press(card(servers), "trust");
        waitFor("rights step", () -> button(card(servers), "link") != null, 30_000);
        typePassword(servers);
        shot(servers, "03-rights");
        press(card(servers), "link");
        waitFor("linking over", () -> saidProblem(card(servers)) || button(card(servers), "open db-01") != null,
                90_000);
        shot(servers, "04-linked");
        check("every step OK", fx(() -> !texts(card(servers)).contains("[FAILED]")
                && button(card(servers), "open db-01") != null));
        check("account made on db-01", docker(DB, "getent passwd kubo-web-01").contains("kubo link from"));
        check("peer file on db-01", docker(DB, "cat /etc/kubo/peers/kubo-web-01").contains("access=read"));
        check("link written on web-01", docker(WEB, "cat /home/deploy/.kubo/links/db-01/link").contains("host=db-01"));
        check("key private on web-01", docker(WEB, "stat -c %a /home/deploy/.kubo/links/db-01/key").strip()
                .equals("600"));
        check("ssh name works on web-01", docker(WEB, "su deploy -c 'ssh -o BatchMode=yes db-01 id -un'").strip()
                .equals("kubo-web-01"));

        // 3. Open db-01 from the card: through web-01, as kubo-web-01.
        press(card(servers), "open db-01");
        waitFor("db-01 open", () -> Servers.all().stream().anyMatch(one -> one.name().equals("db-01") && one.open()),
                60_000);
        Server db = fx(() -> Servers.all().stream().filter(one -> one.name().equals("db-01")).findFirst().orElseThrow());
        check("db-01 is reached through web-01", db.via() == web);
        check("db-01 signed in as kubo-web-01", db.connection().target().username().equals("kubo-web-01"));
        waitFor("main window shows db-01", () -> Servers.shown() == db, 10_000);
        waitFor("db-01 header says read", () -> texts(root(main)).contains("[ read ]"), 20_000);
        shot(main, "05-main-db-01");
        waitFor("servers screen sees db-01 open", () -> texts(root(servers)).contains("open"), 10_000);

        // 4. Files of web-01, with db-01's card opened by its button beside "this computer".
        act(() -> web.openScreen("files"));
        waitFor("files window of web-01", () -> Servers.window(web, "files") != null, 15_000);
        Stage files = fx(() -> Servers.window(web, "files"));
        check("one files view in the window", fx(() -> views(files).size()) == 1);
        check("no split in the window's bar", fx(() -> button(root(files), "split")) == null);
        FilesView left = fx(() -> views(files).get(0));
        waitFor("web-01 home read", () -> left.canvas().menuFor("/home/deploy/report.txt").isPresent(), 20_000);
        waitFor("db-01 has its button", () -> button(left, "db-01") != null, 10_000);
        press(left, "db-01");
        // A Linux server is shown from its root, the way the user asked; home is one of its places.
        waitFor("db-01 card opens at /", () -> cardIn(left, "/"), 20_000);
        check("its home is a place of the card", fx(() -> texts(left.serverCard())).contains("home"));
        act(() -> left.serverCard().reveal("/home/kubo-web-01"));
        waitFor("db-01 card read in its home", () -> cardIn(left, "/home/kubo-web-01"), 20_000);
        check("db-01 is still in the same window", fx(() -> Servers.window(db, "files")) == null);
        Thread.sleep(1200);
        shot(files, "06-card");

        // 5. A file, a folder and a move from web-01 to db-01; a second copy asks before it overwrites.
        send(left, "/home/deploy/report.txt", false);
        waitFor("file arrived on db-01", () -> docker(DB, "cat /home/kubo-web-01/report.txt").contains("quarterly"),
                30_000);
        send(left, "/home/deploy/site", false);
        waitFor("folder arrived on db-01", () -> docker(DB, "find /home/kubo-web-01/site -type f | sort")
                .contains("/home/kubo-web-01/site/css/main.css"), 30_000);
        check("folder whole", docker(DB, "cat /home/kubo-web-01/site/index.html").contains("site home"));
        send(left, "/home/deploy/notes.txt", true);
        waitFor("moved file arrived", () -> docker(DB, "cat /home/kubo-web-01/notes.txt").contains("move me"), 30_000);
        waitFor("moved file gone from web-01", () -> gone(WEB, "/home/deploy/notes.txt"), 30_000);
        send(left, "/home/deploy/report.txt", false);
        waitFor("second copy asks", () -> button(root(files), "keep both") != null, 30_000);
        shot(files, "07-transfers");
        press(root(files), "keep both");
        waitFor("kept both", () -> docker(DB, "ls /home/kubo-web-01").contains("report (2).txt"), 30_000);

        // 6. A read link may not write in /srv/backups.
        act(() -> left.serverCard().reveal("/srv/backups"));
        waitFor("db-01 shows /srv/backups", () -> cardIn(left, "/srv/backups"), 20_000);
        check("read link refuses /srv/backups", fx(left::peerProblem) != null);
        shot(files, "08-read-only");

        // 7. Rights: write in /srv/backups, through the link's card, with the folder picker.
        openCard(servers, web, "rights");
        reachAgain(servers, "change");
        act(() -> accessChoice(servers).pick(Access.WRITE, true));
        press(card(servers), "add a folder");
        waitFor("folder picker", () -> picker(servers) != null, 10_000);
        act(() -> picker(servers).open("/srv/backups"));
        waitFor("picker in /srv/backups", () -> texts(picker(servers)).contains("/srv/backups"), 20_000);
        Thread.sleep(600);
        press(picker(servers), "choose this folder");
        waitFor("folder listed in the form", () -> texts(card(servers)).contains("/srv/backups"), 5_000);
        typePassword(servers);
        shot(servers, "09-write-rights");
        press(card(servers), "change");
        waitFor("rights changed", () -> saidDone(card(servers), "changed") || saidProblem(card(servers)), 90_000);
        check("the card says changed", fx(() -> saidDone(card(servers), "changed")));
        check("ACL gives kubo-web-01 rwx on /srv/backups",
                docker(DB, "getfacl -p /srv/backups").contains("user:kubo-web-01:rwx"));
        check("peer file says write", docker(DB, "cat /etc/kubo/peers/kubo-web-01").contains("access=write"));
        check("link file says write", docker(WEB, "cat /home/deploy/.kubo/links/db-01/link").contains("access=write"));
        press(card(servers), "close");

        // 8. The open session of db-01 learns it by itself: its header, then Files, which reads its folders again.
        waitFor("db-01 header says write", () -> texts(root(main)).contains("[ write ]"), 20_000);
        act(() -> left.serverCard().reveal("/srv/backups"));
        waitFor("/srv/backups writable now", () -> cardIn(left, "/srv/backups") && left.peerProblem() == null, 20_000);
        // As a drop of the tree's entry on the card does it.
        act(() -> left.sendToCard(new String[] {"/home/deploy/report.txt"}, left.serverCard().folderEntry()));
        waitFor("report in /srv/backups", () -> docker(DB, "cat /srv/backups/report.txt").contains("quarterly"),
                30_000);
        check("owned by kubo-web-01", docker(DB, "stat -c %U /srv/backups/report.txt").strip().equals("kubo-web-01"));
        act(() -> left.serverCard().reveal("/srv/www"));
        waitFor("db-01 shows /srv/www", () -> cardIn(left, "/srv/www"), 20_000);
        check("write link still refuses /srv/www", fx(left::peerProblem) != null);
        check("the server agrees", docker(DB, "su kubo-web-01 -s /bin/sh -c 'touch /srv/www/x' 2>/dev/null;"
                + " test -e /srv/www/x && echo wrote || echo refused").contains("refused"));
        Thread.sleep(1200);
        shot(files, "10-write-copy");

        // 9. Rights: root. The session of db-01 finds sudo by itself and acts as root.
        openCard(servers, web, "rights");
        reachAgain(servers, "change");
        act(() -> accessChoice(servers).pick(Access.ROOT, true));
        typePassword(servers);
        press(card(servers), "change");
        waitFor("root given", () -> saidDone(card(servers), "changed") || saidProblem(card(servers)), 90_000);
        check("the card says changed", fx(() -> saidDone(card(servers), "changed")));
        check("sudoers rule written", docker(DB, "cat /etc/sudoers.d/kubo-web-01").contains("kubo-web-01"));
        check("sudo works without a password", docker(DB, "su kubo-web-01 -s /bin/sh -c 'sudo -n id -u'").strip()
                .equals("0"));
        check("write ACL taken back", !docker(DB, "getfacl -p /srv/backups").contains("kubo-web-01"));
        check("peer file says root", docker(DB, "cat /etc/kubo/peers/kubo-web-01").contains("access=root"));
        shot(servers, "11-root");
        press(card(servers), "close");
        waitFor("db-01 header says root", () -> texts(root(main)).contains("[ root ]"), 20_000);
        waitFor("db-01 session found sudo", () -> db.root() != null && db.root().access() == RootAccess.SUDO_NOPASSWD
                && db.root().isElevated(), 20_000);
        act(() -> left.serverCard().reveal("/srv/www"));
        waitFor("/srv/www open to root", () -> cardIn(left, "/srv/www") && left.peerProblem() == null, 20_000);
        send(left, "/home/deploy/report.txt", false);
        waitFor("report in /srv/www", () -> docker(DB, "cat /srv/www/report.txt").contains("quarterly"), 30_000);
        check("written as root", docker(DB, "stat -c %U /srv/www/report.txt").strip().equals("root"));
        Thread.sleep(1200);
        shot(main, "12-main-root");
        shot(files, "13-files-root");

        // 10. Back the other way, db-01 to web-01, onto a folder of the same name, with the card's own button.
        act(() -> {
            left.serverCard().reveal("/home/kubo-web-01");
            left.reveal("/home/deploy", true);
        });
        waitFor("db-01 home again", () -> cardIn(left, "/home/kubo-web-01"), 20_000);
        waitFor("web-01 home again", () -> in(left, "/home/deploy"), 20_000);
        act(() -> left.serverCard().pick(java.util.Set.of("site")));
        waitFor("the card offers to copy", () -> button(left.serverCard(), "copy to deploy") != null, 10_000);
        press(left.serverCard(), "copy to deploy");
        waitFor("a site is there already: asked", () -> button(root(files), "keep both") != null, 30_000);
        shot(files, "14-conflict-back");
        press(root(files), "keep both");
        waitFor("folder back on web-01", () -> docker(WEB, "ls /home/deploy").contains("site (2)"), 30_000);
        check("the folder came back whole", docker(WEB, "cat '/home/deploy/site (2)/css/main.css'").contains("margin"));

        // The two swap: db-01 in the tree, web-01 in the card, still one window; then back.
        press(left.serverCard(), com.kubo.i18n.Words.t("swap"));
        waitFor("db-01 in the tree", () -> shownView(files) != left && shownView(files).serverCard() != null
                && shownView(files).serverCard().name().equals("web-01"), 20_000);
        FilesView swapped = fx(() -> shownView(files));
        waitFor("db-01 tree at the card's folder", () -> in(swapped, "/home/kubo-web-01"), 20_000);
        waitFor("web-01 card at the tree's folder", () -> cardIn(swapped, "/home/deploy"), 20_000);
        check("still one files window", fx(() -> Servers.window(db, "files") == files));
        Thread.sleep(1000);
        shot(files, "14b-swapped");
        press(swapped.serverCard(), com.kubo.i18n.Words.t("swap"));
        waitFor("web-01 back in the tree", () -> shownView(files) == left, 20_000);

        // 11. Who enters where: deploy@web-01's own key lets it into root on db-01, the link's key into
        // kubo-web-01, and a key nobody known holds into deploy on db-01. The stranger's door is closed from the
        // screen, and deploy's key, readable by all, is kept to its owner.
        // No double quotes: Windows passes them to docker badly.
        String pub = docker(WEB, "k=/home/deploy/.ssh/id_ed25519; mkdir -p /home/deploy/.ssh"
                + " && { test -f $k || ssh-keygen -q -t ed25519 -N '' -C deploy@web-01 -f $k; }"
                + " && chown deploy:deploy /home/deploy/.ssh $k $k.pub && chmod 644 $k && cat $k.pub").strip();
        check("deploy holds a key on web-01", pub.startsWith("ssh-ed25519 "));
        docker(DB, "mkdir -p /root/.ssh && printf '%s\\n' '" + pub + "' >> /root/.ssh/authorized_keys"
                + " && chmod 600 /root/.ssh/authorized_keys");
        docker(DB, "ssh-keygen -q -t ed25519 -N '' -C ci@runner -f /tmp/stranger && mkdir -p /home/deploy/.ssh"
                + " && { echo '# kept'; cat /tmp/stranger.pub; } > /home/deploy/.ssh/authorized_keys"
                + " && chown -R deploy:deploy /home/deploy/.ssh && chmod 700 /home/deploy/.ssh"
                + " && chmod 600 /home/deploy/.ssh/authorized_keys && rm -f /tmp/stranger /tmp/stranger.pub");
        press(root(servers), "who enters where");
        Node scope = fx(() -> find(root(servers), "ServersScope"));
        waitFor("keys and doors read", () -> placeNamed(trust(scope), "db-01") != null
                && placeNamed(trust(scope), "db-01").read() != null, 60_000);
        TrustGraph graph = fx(() -> trust(scope));
        String webId = placeNamed(graph, "web-01").id();
        String dbId = placeNamed(graph, "db-01").id();
        ServerTrust webRead = placeNamed(graph, "web-01").read();
        check("web-01 read as deploy: root's folder needs root", webRead != null && !webRead.root()
                && webRead.shut().contains("root"));
        check("db-01 read as root, through the link's sudo", placeNamed(graph, "db-01").read().root());
        TrustGraph.Way toRoot = way(graph, webId, "deploy", dbId, "root");
        check("deploy@web-01 enters root@db-01", toRoot != null && toRoot.open() && toRoot.to().power() == Power.ROOT);
        TrustGraph.Way byLink = way(graph, webId, "deploy", dbId, "kubo-web-01");
        check("the link's key opens kubo-web-01, root without a password", byLink != null
                && byLink.to().power() == Power.SUDO_FREE && byLink.keys().stream().anyMatch(Held::link));
        check("the session's own door is known", byLink != null && graph.sessionDoor(byLink.doors().get(0), dbId));
        TrustGraph.Holder stranger = graph.holders().stream().filter(holder -> holder.kind()
                == TrustGraph.Kind.STRANGER && holder.name().equals("ci@runner")).findFirst().orElse(null);
        check("a key nobody known holds opens deploy@db-01", stranger != null && graph.from(stranger).stream()
                .anyMatch(one -> one.to().account().equals("deploy") && one.to().place().equals(dbId)));
        TrustGraph.Holder deployWeb = graph.holders().stream().filter(holder -> holder.place().equals(webId)
                && holder.name().equals("deploy")).findFirst().orElse(null);
        check("deploy's key on web-01 is said exposed", deployWeb != null && deployWeb.keys().stream()
                .anyMatch(key -> key.exposed() && key.fileName().equals("id_ed25519")));
        Thread.sleep(800);
        shot(servers, "15-trust");

        clickRow(servers, "ci@runner");
        Parent detail = fx(() -> (Parent) ScreenDriver.fieldOf(scope, "trustDetail"));
        waitFor("the stranger's door can be closed", () -> button(detail, "close") != null, 5_000);
        press(detail, "close");
        waitFor("close card", () -> button(confirm(servers), "close the door") != null, 5_000);
        shot(servers, "16-trust-close");
        press(confirm(servers), "close the door");
        waitFor("door closed on db-01", () -> !docker(DB, "cat /home/deploy/.ssh/authorized_keys")
                .contains("ci@runner"), 30_000);
        check("the rest of the file kept", docker(DB, "cat /home/deploy/.ssh/authorized_keys").contains("# kept"));
        check("its owner and mode kept", docker(DB, "stat -c '%U %a' /home/deploy/.ssh/authorized_keys").strip()
                .equals("deploy 600"));
        waitFor("read again: no stranger left", () -> trust(scope) != graph && trust(scope).holders().stream()
                .noneMatch(holder -> holder.kind() == TrustGraph.Kind.STRANGER), 30_000);

        clickRow(servers, "deploy");
        waitFor("deploy's exposed key can be kept", () -> button(detail, "keep it to its owner") != null, 5_000);
        press(detail, "keep it to its owner");
        waitFor("only deploy reads its key now", () -> docker(WEB, "stat -c %a /home/deploy/.ssh/id_ed25519").strip()
                .equals("600"), 30_000);
        waitFor("read again: nothing exposed", () -> trust(scope).holders().stream()
                .noneMatch(holder -> holder.keys().stream().anyMatch(Held::exposed)), 30_000);
        Thread.sleep(800);
        shot(servers, "17-trust-after");
        press(root(servers), "servers");

        // 12. One half again, then db-01 closed: web-01 stays.
        Thread.sleep(1500);
        press(root(files), "×");
        waitFor("one half again", () -> views(files).size() == 1, 10_000);
        act(() -> Servers.close(db));
        waitFor("db-01 closed", () -> !db.open(), 15_000);
        check("web-01 still open", fx(web::open));

        // 13. Remove the link: nothing of it stays, on either server.
        openCard(servers, web, "remove");
        reachAgain(servers, null);
        waitFor("remove step", () -> field(card(servers), "db-01") != null, 60_000);
        act(() -> field(card(servers), "db-01").setText("db-01"));
        typePassword(servers);
        shot(servers, "18-remove");
        press(card(servers), "remove");
        waitFor("link removed", () -> saidDone(card(servers), "removed") || saidProblem(card(servers)), 90_000);
        check("the card says removed", fx(() -> saidDone(card(servers), "removed")));
        check("account gone", docker(DB, "getent passwd kubo-web-01").isBlank());
        check("home of the account gone", gone(DB, "/home/kubo-web-01"));
        check("peer file gone", gone(DB, "/etc/kubo/peers/kubo-web-01"));
        check("sudoers rule gone", gone(DB, "/etc/sudoers.d/kubo-web-01"));
        check("link folder gone on web-01", gone(WEB, "/home/deploy/.kubo/links/db-01"));
        check("ssh name gone on web-01", !docker(WEB, "cat /home/deploy/.ssh/config 2>/dev/null").contains("db-01"));
        press(card(servers), "close");
        waitFor("no link left", () -> web.links() != null && web.links().out().isEmpty(), 20_000);
        waitFor("db-01 left the session", () -> Servers.all().stream().noneMatch(one -> one.name().equals("db-01")),
                10_000);
        Thread.sleep(800);
        shot(servers, "19-removed");
    }

    // Steps

    private static void send(FilesView from, String path, boolean move) throws Exception {
        act(() -> {
            var request = from.canvas().menuFor(path).orElseThrow(() -> new IllegalStateException("not shown: " + path));
            from.sendToPeer(request.entry(), request.folder(), move);
        });
    }

    /** Picks the link in the map of the servers screen, then presses one of its verbs. */
    private static void openCard(Stage servers, Server web, String verb) throws Exception {
        act(() -> {
            try {
                Node scope = find(root(servers), "ServersScope");
                Link link = web.links().out("db-01");
                var made = Class.forName("com.kubo.ui.servers.ServersMap$Out").getDeclaredConstructor(Link.class);
                made.setAccessible(true);
                Object item = made.newInstance(link);
                if (!item.equals(ScreenDriver.fieldOf(scope, "picked"))) {
                    var pick = scope.getClass().getDeclaredMethod("pick",
                            Class.forName("com.kubo.ui.servers.ServersMap$Item"));
                    pick.setAccessible(true);
                    pick.invoke(scope, item);
                }
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        press(root(servers), verb);
        waitFor("card \"" + verb + "\" open", () -> card(servers) != null, 10_000);
    }

    /** Signs in over there again as deploy, trusts the host if asked, and waits for the step with {@code then}. */
    private static void reachAgain(Stage servers, String then) throws Exception {
        waitFor("card asks to reach", () -> button(card(servers), "reach") != null
                || then != null && button(card(servers), then) != null, 20_000);
        if (fx(() -> button(card(servers), "reach")) != null) {
            typePassword(servers);
            press(card(servers), "reach");
        }
        waitFor("reached", () -> button(card(servers), "trust") != null
                || then != null && button(card(servers), then) != null
                || then == null && field(card(servers), "db-01") != null
                || saidProblem(card(servers)), 60_000);
        if (fx(() -> button(card(servers), "trust")) != null) {
            press(card(servers), "trust");
        }
    }

    /** Types deploy's password in the card's password field, once the card has drawn it. */
    private static void typePassword(Stage servers) throws Exception {
        waitFor("password field shown", () -> password(card(servers)) != null, 5_000);
        act(() -> {
            PasswordField field = password(card(servers));
            field.setText(PASSWORD);
        });
    }

    // Looking

    private static TrustGraph trust(Node scope) {
        try {
            return (TrustGraph) ScreenDriver.fieldOf(scope, "graph");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static TrustGraph.Place placeNamed(TrustGraph graph, String name) {
        return graph == null ? null : graph.places().stream().filter(place -> place.name().equals(name)).findFirst()
                .orElse(null);
    }

    /** The way from an account of one place into an account of another, or null. */
    private static TrustGraph.Way way(TrustGraph graph, String from, String holder, String to, String account) {
        return graph.ways().stream().filter(one -> one.from().kind() == TrustGraph.Kind.ACCOUNT
                && one.from().place().equals(from) && one.from().name().equals(holder)
                && one.to().place().equals(to) && one.to().account().equals(account)).findFirst().orElse(null);
    }

    /** Clicks the row of the map whose name says this, the leftmost when two do: the keys before the doors. */
    private static void clickRow(Stage stage, String name) throws Exception {
        act(() -> {
            Node best = null;
            for (Node node : all(root(stage))) {
                if (node instanceof HBox row && row.getOnMouseClicked() != null && shown(row)
                        && all(row).stream().anyMatch(one -> one instanceof Label label
                        && name.equals(label.getText()))) {
                    if (best == null || row.localToScene(0, 0).getX() < best.localToScene(0, 0).getX()) {
                        best = row;
                    }
                }
            }
            if (best == null) {
                throw new IllegalStateException("no row " + name + " in: " + texts(root(stage)));
            }
            best.getOnMouseClicked().handle(null);
        });
    }

    private static Parent confirm(Stage stage) {
        return find(root(stage), "ConfirmCard") instanceof Parent card ? card : null;
    }

    private static Parent card(Stage servers) {
        return find(root(servers), "LinkCard") instanceof Parent card ? card : null;
    }

    private static PathPicker picker(Stage stage) {
        for (Node node : all(root(stage))) {
            if (node instanceof PathPicker picker && shown(picker)) {
                return picker;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static KuboCard.Choice<Access> accessChoice(Stage servers) {
        for (Node node : all(card(servers))) {
            if (node instanceof KuboCard.Choice<?> choice && choice.chosen() instanceof Access) {
                return (KuboCard.Choice<Access>) choice;
            }
        }
        throw new IllegalStateException("no access choice in " + texts(card(servers)));
    }

    private static List<FilesView> views(Stage stage) {
        List<FilesView> found = new ArrayList<>();
        for (Node node : all(root(stage))) {
            if (node instanceof FilesView view) {
                found.add(view);
            }
        }
        return found;
    }

    /** True once the other server's card over this tree shows this folder, read. */
    private static boolean cardIn(FilesView view, String path) {
        ServerCard card = view.serverCard();
        return card != null && card.ready() && path.equals(card.folder());
    }

    private static FilesView shownView(Stage files) {
        return views(files).get(0);
    }

    private static boolean in(FilesView view, String path) {
        return view.canvas().currentDirectory() != null && view.canvas().currentDirectory().path().equals(path);
    }

    private static boolean journalShowing(Stage stage) {
        return all(root(stage)).stream().anyMatch(node -> node instanceof com.kubo.ui.Journal journal
                && journal.isVisible() && journal.getOpacity() > 0.05);
    }

    private static boolean busy(Stage stage) {
        return all(root(stage)).stream().anyMatch(node -> node instanceof com.kubo.ui.ScreenFrame frame && frame.busy());
    }

    // The servers themselves

    private static String docker(String container, String command) {
        return servers.exec(container, command);
    }

    private static boolean gone(String container, String path) {
        return docker(container, "test -e '" + path + "' && echo still || echo gone").strip().equals("gone");
    }
}
