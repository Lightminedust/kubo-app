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

import com.kubo.connection.SavedSession;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Another server asked for in the middle of a session, in the real main window, on throwaway servers: one nothing joins to the first, one its link
 * leads to, one a bridge names, one that is saved, a second account of one that is open, and the way back at each step.
 *
 * <p>Run with {@code gradlew besideTest}, which needs Docker and a screen. Pictures and result.txt in build/reports/beside-test.
 */
public final class BesideOnServer {

    private static final String IMAGE = "kubo-way-test";
    private static final String NETWORK = "kubo-beside-net";
    private static final String FRONT = "kubo-beside-front";
    private static final String OTHER = "kubo-beside-other";
    private static final String BEHIND = "kubo-beside-behind";
    private static final int PORT = 2452;

    private static Stage main;
    private static ServerDeck deck;
    private static Server front;
    private static final AtomicBoolean ENDED = new AtomicBoolean();

    private BesideOnServer() {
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
            servers();
            session();
            theWayBack();
            nothingBetweenThem();
            backToOneThatIsOpen();
            theOneOfALink();
            theOneOfABridge();
            givenUp();
            savedAndClosed();
            anotherAccount();
            aLinkAllTheSame();
            itIsLeft();
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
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
        DataLab.run(60, "docker", "rm", "-f", "-v", FRONT, OTHER, BEHIND);
        DataLab.run(60, "docker", "network", "rm", NETWORK);
    }

    private static String on(String server, String script) {
        return DataLab.run(40, "docker", "exec", server, "sh", "-c", script);
    }

    private static void servers() throws Exception {
        DataLab.must(60, "docker", "network", "create", NETWORK);
        DataLab.must(60, "docker", "run", "-d", "--name", FRONT, "--hostname", "shop-front", "--network", NETWORK, "-p", "127.0.0.1:" + PORT + ":22",
                IMAGE);
        DataLab.must(60, "docker", "run", "-d", "--name", OTHER, "--hostname", "acme-web", "-p", "127.0.0.1:" + (PORT + 1) + ":22", IMAGE);
        DataLab.must(60, "docker", "run", "-d", "--name", BEHIND, "--hostname", "shop-db", "--network", NETWORK, "--network-alias", "shop-db", IMAGE);
        Thread.sleep(1500);
        // A link as Kubo leaves one, and the file of a bridge that is down.
        String at = "/home/deploy/.kubo/links/shop-db";
        on(FRONT, "mkdir -p " + at + " && ssh-keygen -q -t ed25519 -N '' -f " + at + "/key && ssh-keyscan -t ed25519 shop-db > " + at
                + "/known_hosts 2>/dev/null && printf 'name=shop-db\\nhost=shop-db\\nport=22\\naccount=kubo-shop-front\\naccess=read\\n"
                + "made=2026-12-08T09:14:00Z\\n' > " + at + "/link && chmod -R go= /home/deploy/.kubo && chown -R deploy:deploy /home/deploy/.kubo");
        String key = on(FRONT, "cat " + at + "/key.pub").strip();
        on(BEHIND, "useradd -m -s /bin/bash -c 'kubo link from shop-front' kubo-shop-front && mkdir -p /home/kubo-shop-front/.ssh && echo '" + key
                + "' > /home/kubo-shop-front/.ssh/authorized_keys && chown -R kubo-shop-front: /home/kubo-shop-front/.ssh");
        on(FRONT, "mkdir -p /etc/wireguard && printf '# kubo peer=acme-mail\\n# kubo peer-tunnel=10.200.0.2\\nEndpoint = 198.51.100.90:51820\\n' "
                + "> /etc/wireguard/wg-kubo0.conf");
        on(OTHER, "useradd -m -s /bin/bash nell && echo 'nell:" + DataLab.PASSWORD + "' | chpasswd");
    }

    private static void session() throws Exception {
        SshTarget target = new SshTarget("deploy", "127.0.0.1", PORT);
        SessionStore.standard().remember(target, SavedSession.Auth.PASSWORD, null, true, DataLab.PASSWORD.toCharArray());
        ServerConnection open = SshConnection.open(target, new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
        main = fx(() -> {
            Stage stage = new Stage();
            StackPane content = new StackPane();
            Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(content)), 1365, 767, Color.web("#0a0a0f"));
            com.kubo.ui.look.Looks.shared().follow(scene);
            stage.setScene(scene);
            ScreenDriver.deafToTheMouse(stage);
            deck = new ServerDeck(stage, () -> ENDED.set(true));
            content.getChildren().add(deck);
            stage.show();
            deck.start(open);
            return stage;
        });
        front = fx(Servers::first);
        waitFor("the first server is named, its links read", () -> front.name().equals("shop-front") && front.links() != null
                && front.links().out().size() == 1, 40_000);
        waitFor("its bar offers another one", () -> shown(button(root(main), "+")), 10_000);
    }

    // The page

    private static ConnectionView page() {
        return (ConnectionView) find(root(main), "ConnectionView");
    }

    private static void ask() throws Exception {
        press(root(main), "+");
        waitFor("the page is there", () -> page() != null && map().contains("shop-front"), 8_000);
    }

    private static Object of(String name) {
        try {
            return fieldOf(fieldOf(page(), "form"), name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static AccessPane form() {
        try {
            return (AccessPane) fieldOf(page(), "form");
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
        return drawn(root(main), "WayMap");
    }

    private static Way way(String title) throws Exception {
        return fx(() -> {
            @SuppressWarnings("unchecked")
            List<Way> ways = (List<Way>) fieldOf(find(page(), "WayMap"), "ways");
            return ways.stream().filter(one -> one.title().equals(title)).findFirst().orElse(null);
        });
    }

    private static void click(String title) throws Exception {
        String id = way(title).id();
        act(() -> {
            try {
                ((WayMap.Hands) fieldOf(find(page(), "WayMap"), "hands")).connect(id);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static boolean inSight(Server server) {
        return page() == null && Servers.shown() == server && Servers.of(main) == server
                && root(main).lookupAll("*").stream().anyMatch(one -> one instanceof com.kubo.ui.scope.ScopeView its && its.isVisible()
                && its.server() == server);
    }

    private static String who(Server server) {
        return server.connection().exec("echo $(whoami)@$(hostname)").output().strip();
    }

    // What is tried

    private static void theWayBack() throws Exception {
        ServerConnection before = front.connection();
        ask();
        Thread.sleep(700);
        shot(main, "01-asked");
        check("no other window is opened", fx(() -> Servers.window(front, "servers")) == null);
        check("a new server is asked for", form().target().isEmpty());
        check("the first one is open there", way("shop-front").stand() == Way.Stand.OPEN);
        check("what its link leads to hangs from it", way("shop-db").sort() == Way.Sort.LINKED && way("shop-db").jump().contains(":" + PORT));
        check("its chip is in the bar, and nothing offers what is already done", shown(button(root(main), "shop-front"))
                && button(root(main), "+") == null);
        check("without root nothing is said of its bridges", texts(page()).contains(t("servers")) || way("acme-mail") == null);
        press(page(), "‹ shop-front");
        waitFor("one click goes back", () -> inSight(front), 5_000);
        ask();
        act(() -> page().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false)));
        waitFor("so does escape", () -> inSight(front), 5_000);
        ask();
        press(root(main), "shop-front");
        waitFor("and its chip", () -> inSight(front), 5_000);
        check("it never closed", front.connection() == before && who(front).equals("deploy@shop-front"));
    }

    private static void nothingBetweenThem() throws Exception {
        ask();
        type("target", "deploy@127.0.0.1:" + (PORT + 1));
        type("password", DataLab.PASSWORD);
        act(() -> ((com.kubo.ui.Sheet.Check) of("remember")).put(true));
        press(page(), t("connect"));
        waitFor("its key is shown", () -> button(page(), t("trust it")) != null && shown(button(page(), t("trust it"))), 15_000);
        shot(main, "02-its-key");
        press(page(), t("trust it"));
        waitFor("it is open, and in front", () -> page() == null && Servers.shown() != front && Servers.shown().open(), 20_000);
        Server other = fx(Servers::shown);
        waitFor("by its own name", () -> other.name().equals("acme-web") && inSight(other), 30_000);
        check("it is the one that was asked for", who(other).equals("deploy@acme-web"));
        check("reached from this computer, by no link", other.via() == null && other.link() == null);
        check("nothing was written on either of them", on(OTHER, "ls -A /home/deploy; getent passwd | grep -c 'kubo link' || true").strip()
                .lines().noneMatch(line -> line.contains(".kubo")) && on(FRONT, "ls /home/deploy/.kubo/links").strip().equals("shop-db"));
        check("the first one goes on", front.open() && who(front).equals("deploy@shop-front"));
        waitFor("both stand in the bar", () -> button(root(main), "shop-front") != null && shown(button(root(main), "+")), 5_000);
        shot(main, "03-beside");
    }

    private static void backToOneThatIsOpen() throws Exception {
        ServerConnection before = front.connection();
        ask();
        check("both are open on the map", way("shop-front").stand() == Way.Stand.OPEN && way("acme-web").stand() == Way.Stand.OPEN);
        Thread.sleep(400);
        shot(main, "04-two-open");
        click("shop-front");
        waitFor("a click on one goes to it", () -> inSight(front), 5_000);
        ask();
        type("target", "deploy@127.0.0.1:" + (PORT + 1));
        press(page(), t("connect"));
        waitFor("so does its address", () -> page() == null && Servers.shown().name().equals("acme-web"), 5_000);
        check("without opening it twice", fx(() -> Servers.all().stream().filter(Server::open).count()) == 2 && front.connection() == before);
    }

    private static void theOneOfALink() throws Exception {
        ask();
        click("shop-db");
        waitFor("one a link leads to opens in one click", () -> Servers.shown().name().equals("shop-db") && inSight(Servers.shown()), 30_000);
        Server db = fx(Servers::shown);
        check("through the server that holds the link", db.via() == front && who(db).equals("kubo-shop-front@shop-db"));
        DataLab.must(30, "docker", "stop", "-t", "1", BEHIND);
        act(() -> Servers.close(db));
        waitFor("closed again", () -> !db.open(), 10_000);
        ask();
        click("shop-db");
        waitFor("one that does not answer says so, and the page stays", () -> page() != null && db.state() == Server.State.FAILED
                && texts(page()).contains(db.problem()), 40_000);
        check("on the map too", way("shop-db").stand() == Way.Stand.FAILED);
        shot(main, "05-no-answer");
        DataLab.must(30, "docker", "start", BEHIND);
        press(root(main), "shop-front");
        waitFor("back on the first one", () -> inSight(front), 5_000);
    }

    private static void theOneOfABridge() throws Exception {
        press(root(main), t("become root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(main)) != null, 5_000);
        act(() -> ScreenDriver.password(root(main)).setText(DataLab.PASSWORD));
        press(root(main), t("go ahead as root"));
        waitFor("root is on", () -> front.root().isElevated(), 15_000);
        ask();
        waitFor("root reads the bridges", () -> map().contains("acme-mail"), 20_000);
        check("one that is down is told as such", way("acme-mail").ties().stream().anyMatch(one -> one.words().contains(com.kubo.i18n.Words.context(
                "state", "down"))));
        Thread.sleep(300);
        shot(main, "06-bridge");
        click("acme-mail");
        waitFor("its address is in the form, who signs in is asked for", () -> form().target().equals("@198.51.100.90"), 5_000);
        press(page(), "‹ shop-front");
        waitFor("back", () -> inSight(front), 5_000);
        check("root is still on", front.root().isElevated());
    }

    private static void givenUp() throws Exception {
        ask();
        type("target", "deploy@192.0.2.7");
        type("password", "anything");
        press(page(), t("connect"));
        waitFor("it goes on", () -> button(page(), t("cancel")) != null, 5_000);
        press(page(), "‹ shop-front");
        waitFor("left in the middle of it", () -> inSight(front), 5_000);
        Thread.sleep(1500);
        check("nothing came of it", fx(() -> Servers.all().stream().noneMatch(one -> one.name().contains("192.0.2.7"))) && fx(() -> inSight(front)));
    }

    private static void savedAndClosed() throws Exception {
        Server other = fx(() -> Servers.all().stream().filter(one -> one.name().equals("acme-web")).findFirst().orElseThrow());
        act(() -> Servers.close(other));
        waitFor("closed, it waits with the saved ones", () -> !other.open() && Servers.saved().contains(other), 10_000);
        ask();
        waitFor("it is on the map, not open", () -> map().contains("acme-web"), 5_000);
        check("as one that is saved", way("acme-web").stand() == Way.Stand.CLOSED);
        click("acme-web");
        waitFor("one click opens it with its password", () -> Servers.shown().name().equals("acme-web") && inSight(Servers.shown()), 25_000);
        check("it is one server, not two", fx(() -> Servers.all().stream().filter(one -> one.name().equals("acme-web")).count()) == 1
                && fx(() -> Servers.saved().stream().noneMatch(one -> one.name().equals("acme-web"))));
    }

    private static void anotherAccount() throws Exception {
        ask();
        type("target", "nell@127.0.0.1:" + (PORT + 1));
        type("password", DataLab.PASSWORD);
        act(() -> ((com.kubo.ui.Sheet.Check) of("save")).put(false));
        press(page(), t("connect"));
        waitFor("another account of an open server is one more", () -> page() == null && Servers.shown().open()
                && Servers.shown().connection().target().username().equals("nell"), 25_000);
        Server nell = fx(Servers::shown);
        waitFor("named the same", () -> nell.name().equals("acme-web"), 30_000);
        check("the bar tells which account is which", button(root(main), "acme-web deploy") != null);
        ask();
        check("not saved, it is on the map as long as it is open", way("acme-web") != null && fx(() -> {
            @SuppressWarnings("unchecked")
            List<Way> ways = (List<Way>) fieldOf(find(page(), "WayMap"), "ways");
            return ways.stream().filter(one -> one.title().equals("acme-web") && one.stand() == Way.Stand.OPEN).count();
        }) == 2);
        Thread.sleep(300);
        shot(main, "07-two-accounts");
        check("and nothing of it is kept", SessionStore.standard().list().stream().noneMatch(one -> one.username().equals("nell")));
        press(root(main), "shop-front");
        waitFor("back on the first one", () -> inSight(front), 5_000);
    }

    private static void aLinkAllTheSame() throws Exception {
        ask();
        check("how many there are is told", drawn(root(main), "SessionPane").contains(t("1 link")));
        pressDrawn(root(main), "SessionPane", t("link a server"));
        waitFor("a link is still one click away", () -> Servers.window(front, "servers") != null
                && find(root(Servers.window(front, "servers")), "LinkCard") != null, 20_000);
        check("and the server is back behind it", fx(() -> inSight(front)));
        shot(fx(() -> Servers.window(front, "servers")), "08-link");
        ask();
        waitFor("its bridges are read again", () -> drawn(root(main), "SessionPane").contains(t("1 bridge")), 20_000);
        pressDrawn(root(main), "SessionPane", t("new bridge"));
        waitFor("so is a bridge", () -> find(root(Servers.window(front, "servers")), "BridgeCard") != null, 20_000);
        shot(fx(() -> Servers.window(front, "servers")), "09-new-bridge");
    }

    private static void itIsLeft() throws Exception {
        ask();
        act(() -> List.copyOf(Servers.all()).stream().filter(one -> one.via() == null).forEach(Servers::close));
        waitFor("the last one closed, the session is over", ENDED::get, 10_000);
        check("and its page with it", fx(BesideOnServer::page) == null);
        act(deck::shutdown);
    }
}
