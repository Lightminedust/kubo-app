package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.saidProblem;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The network of the Servers screen and a WireGuard bridge, through Kubo's real windows, on two real servers: sign in
 * to the first, open the second through the link the first holds, see both on one picture, build a bridge between
 * them from the card with the second's PostgreSQL offered, try it, see the second server's card in the files of the
 * first, and take the bridge away. Each step is checked on screen and on the servers themselves.
 *
 * <p>Arguments: the report folder, user@host of the first server, user@host of the second, the password of both.
 * The first must hold a Kubo link with root rights to the second; both accounts need sudo without a password.
 */
public final class NetworkOnVms {

    private static SshConnection first;
    private static SshConnection second;

    private NetworkOnVms() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        // Only looking leaves every bridge on the servers as it is, the user's own included, and reads in French.
        boolean look = Boolean.getBoolean("kubo.lookOnly");
        com.kubo.i18n.Words.use(look ? com.kubo.i18n.Words.Language.FRENCH : com.kubo.i18n.Words.Language.ENGLISH);
        try {
            if (look) {
                look(args[1], args[3]);
            } else {
                first = open(args[1], args[3]);
                second = open(args[2], args[3]);
                clean();
                run(args[1], args[3]);
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (!look && !Boolean.getBoolean("kubo.keepBridge")) {
                clean();
            }
        }
        System.out.println(ScreenDriver.failures() == 0
                ? "ALL GOOD: " + ScreenDriver.passed() + " checks"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    /**
     * The network as it stands, nothing built and nothing taken away: the first server, the second opened through its
     * link, and the picture with nothing picked, the second server, a port, a bridge and what is connected now.
     */
    private static void look(String userAtHost, String password) throws Exception {
        Stage main = mainWindow(userAtHost, password);
        Server one = fx(Servers::first);
        check("main window holds the first server", one != null && one.open());
        waitFor("its links read", () -> one.links() != null && !one.links().out().isEmpty(), 30_000);
        Server two = fx(() -> Servers.all().stream().filter(server -> server.via() == one).findFirst()
                .orElseThrow());
        act(() -> one.openScreen("servers"));
        waitFor("servers window open", () -> Servers.window(one, "servers") != null, 15_000);
        Stage servers = fx(() -> Servers.window(one, "servers"));
        act(() -> {
            servers.setWidth(1365);
            servers.setHeight(735);
        });
        waitFor("the screen read what it reads", () -> !busy(servers), 40_000);
        check("the network shows " + one.name(), onMap(servers).contains(one.name()));
        check("the network shows " + two.name(), onMap(servers).contains(two.name()));
        Thread.sleep(1500);
        shot(servers, "look-01-network");
        pickOnMap(servers, two.name());
        Thread.sleep(600);
        shot(servers, "look-02-second-picked");
        if (!two.open()) {
            press(root(servers), com.kubo.i18n.Words.t("open"));
            waitFor("the second server open", two::open, 60_000);
        }
        waitFor("both servers read", () -> bridgeReads(servers).size() == 2 && !busy(servers), 60_000);
        pickNothing(servers);
        Thread.sleep(1500);
        shot(servers, "look-03-both-open");
        if (pickEdge(servers, "BRIDGE")) {
            Thread.sleep(800);
            shot(servers, "look-04-bridge");
        }
        pickItem(servers, "Port", fx(() -> idOn(servers, one.name())), 22);
        Thread.sleep(800);
        shot(servers, "look-05-port-22");
        if (pickEdge(servers, "FLOW")) {
            Thread.sleep(800);
            shot(servers, "look-06-connections");
        }
        pickNothing(servers);
        act(main::close);
    }

    private static Stage mainWindow(String userAtHost, String password) throws Exception {
        String[] parts = userAtHost.split("@", 2);
        SshConnection session = SshConnection.open(new SshTarget(parts[0], parts[1], 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
        return fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 735, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> { });
            window.setContent(deck);
            stage.show();
            deck.start(session);
            return stage;
        });
    }

    private static void run(String userAtHost, String password) throws Exception {
        String[] parts = userAtHost.split("@", 2);
        SshConnection session = SshConnection.open(new SshTarget(parts[0], parts[1], 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
        Stage main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 735, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> { });
            window.setContent(deck);
            stage.show();
            deck.start(session);
            return stage;
        });
        Server one = fx(Servers::first);
        check("main window holds the first server", one != null && one.open());
        waitFor("the first server named by its host name", () -> one.name().equals("test1"), 30_000);
        waitFor("its links read", () -> one.links() != null && !one.links().out().isEmpty(), 30_000);
        Server two = fx(() -> Servers.all().stream().filter(server -> server.via() == one).findFirst()
                .orElseThrow());
        note("linked server: " + two.name());

        // 1. The network: this PC, test1, and the server its link goes to.
        act(() -> one.openScreen("servers"));
        waitFor("servers window open", () -> Servers.window(one, "servers") != null, 15_000);
        Stage servers = fx(() -> Servers.window(one, "servers"));
        act(() -> {
            servers.setWidth(1365);
            servers.setHeight(735);
        });
        waitFor("the screen read what it reads", () -> !busy(servers), 40_000);
        check("the network shows this PC", onMap(servers).contains("this PC"));
        check("the network shows test1", onMap(servers).contains("test1"));
        check("the network shows the linked server", onMap(servers).contains(two.name()));
        shot(servers, "01-network");

        // 2. The linked server opened from its place on the picture.
        pickOnMap(servers, two.name());
        waitFor("its detail says how it is reached", () -> texts(root(servers)).contains("through"), 5_000);
        shot(servers, "02-picked");
        press(root(servers), "open");
        waitFor("the linked server open", two::open, 60_000);
        String b = two.name();
        waitFor("root in force on " + b, () -> two.root() != null && two.root().isElevated(), 30_000);
        waitFor("bridges read on both", () -> bridgeReads(servers).size() == 2 && !busy(servers), 60_000);
        check("no bridge yet", fx(() -> bridgeReads(servers).values().stream()
                .allMatch(read -> read.bridges().isEmpty())));
        shot(servers, "03-both-open");

        // 3. The card: test1 to test2, test2's PostgreSQL offered.
        act(() -> {
            for (javafx.stage.Window window : javafx.stage.Window.getWindows()) {
                if (window == servers) {
                    servers.toFront();
                }
            }
        });
        press(root(servers), "new bridge");
        waitFor("both servers read in the card", () -> tile(card(servers), "5432") != null || saidProblem(card(servers)),
                60_000);
        check(b + "'s ports offered", fx(() -> texts(card(servers))).contains(b + " opens to test1"));
        click(card(servers), "5432");
        waitFor("the picture shows 5432 offered", () -> texts(card(servers)).contains("→ 5432"), 5_000);
        shot(servers, "04-bridge-card");
        press(card(servers), "build the bridge");
        waitFor("bridge built or refused", () -> button(card(servers), "show it") != null || button(card(servers),
                "close") != null && saidProblem(card(servers)), 300_000);
        shot(servers, "05-bridge-built");
        String said = fx(() -> texts(card(servers)));
        note(said);
        check("every step OK", !said.contains("[FAILED]") && said.contains("bridge made"));
        check("test1 reaches 5432 of " + b, said.contains("test1 reaches " + b + ":5432"));
        check("22 of " + b + " shut through it", said.contains(b + ":22 stays shut"));

        // 4. On the servers themselves.
        check("wg-kubo0 up on test1", exec(first, "ip -br link show wg-kubo0").contains("wg-kubo0"));
        check("wg-kubo0 up on test2", exec(second, "ip -br link show wg-kubo0").contains("wg-kubo0"));
        check("test1 pings test2 through it", exec(first, "ping -c 2 -W 2 10.200.0.2 >/dev/null && echo yes")
                .contains("yes"));
        check("test1 reaches PostgreSQL on test2 through it",
                exec(first, "timeout 4 bash -c '</dev/tcp/10.200.0.2/5432' && echo open || echo shut").contains("open"));
        check("test1 cannot reach ssh of test2 through it",
                exec(first, "timeout 4 bash -c '</dev/tcp/10.200.0.2/22' && echo open || echo shut").contains("shut"));
        check("test2 cannot reach ssh of test1 through it",
                exec(second, "timeout 4 bash -c '</dev/tcp/10.200.0.1/22' && echo open || echo shut").contains("shut"));
        check("no private key in the conf", !exec(first, "sudo cat /etc/wireguard/wg-kubo0.conf").contains("PrivateKey"));
        check("comes back at boot", exec(second, "systemctl is-enabled wg-quick@wg-kubo0").strip().equals("enabled"));

        // 5. Shown on the network, picked.
        press(card(servers), "show it");
        waitFor("the card goes", () -> card(servers) == null, 5_000);
        waitFor("the bridge read and picked", () -> texts(root(servers)).contains("wg-kubo0")
                && texts(root(servers)).contains("last answer"), 60_000);
        waitFor("it answers", () -> texts(root(servers)).contains("live"), 30_000);
        shot(servers, "06-network-bridge");

        // 6. Tried from both sides.
        press(root(servers), "try");
        waitFor("tried", () -> !busy(servers) && texts(root(servers)).contains("[  OK  ]"), 60_000);
        String tried = fx(() -> texts(root(servers)));
        check("tried without a failure", !tried.contains("[FAILED]"));
        check("each side reaches the other", tried.contains("test1 reaches " + b) && tried.contains(b + " reaches test1"));
        shot(servers, "07-tried");

        // 7. The files of test1, with test2 as a button beside this computer.
        act(() -> one.openScreen("files"));
        waitFor("files window of test1", () -> Servers.window(one, "files") != null, 15_000);
        Stage files = fx(() -> Servers.window(one, "files"));
        FilesView view = fx(() -> (FilesView) find(root(files), "FilesView"));
        waitFor(b + " has its button", () -> button(view, b) != null, 20_000);
        press(view, b);
        waitFor(b + "'s card read", () -> view.serverCard() != null && view.serverCard().ready(), 30_000);
        Thread.sleep(1200);
        shot(files, "08-files-card");
        act(files::close);

        // 8. Taken away, both sides.
        act(servers::toFront);
        press(root(servers), "remove");
        waitFor("asked first", () -> confirm(servers) != null, 5_000);
        shot(servers, "09-remove");
        press(confirm(servers), "remove the bridge");
        waitFor("removed", () -> confirm(servers) == null && !busy(servers)
                && bridgeReads(servers).values().stream().allMatch(read -> read.bridges().isEmpty()), 90_000);
        shot(servers, "10-removed");
        check("no interface left on test1", !exec(first, "ip -br link").contains("wg-kubo"));
        check("no interface left on test2", !exec(second, "ip -br link").contains("wg-kubo"));
        check("no file left", exec(first, "sudo ls /etc/wireguard").isBlank()
                && exec(second, "sudo ls /etc/wireguard").isBlank());
        check("no ufw rule left", !exec(first, "sudo ufw status").contains("kubo")
                && !exec(second, "sudo ufw status").contains("kubo"));
        check("no nft table left", !exec(first, "sudo nft list tables").contains("kubo")
                && !exec(second, "sudo nft list tables").contains("kubo"));
        act(main::close);
    }

    // Looking

    /** The tile of the network, or the card's tile, whose bold name says this. */
    private static Node tile(Parent within, String name) {
        if (within == null) {
            return null;
        }
        for (Node node : all(within)) {
            if (node.getOnMouseClicked() != null && shown(node) && node instanceof Parent parent
                    && all(parent).stream().anyMatch(one -> one instanceof Label label && name.equals(label.getText()))) {
                return node;
            }
        }
        return null;
    }

    private static Node tile(Stage stage, String name) {
        return tile(root(stage), name);
    }

    private static void click(Stage stage, String name) throws Exception {
        click(root(stage), name);
    }

    private static void click(Parent within, String name) throws Exception {
        act(() -> {
            Node found = tile(within, name);
            if (found == null) {
                throw new IllegalStateException("no tile " + name + " in: " + texts(within));
            }
            found.getOnMouseClicked().handle(null);
        });
    }

    // The picture is drawn: what it shows is read from the network it draws, and a pick goes where a click would.

    private static Object scope(Stage stage) {
        return find(root(stage), "ServersScope");
    }

    private static Object call(Object owner, String method) throws ReflectiveOperationException {
        java.lang.reflect.Method found = owner.getClass().getDeclaredMethod(method);
        found.setAccessible(true);
        return found.invoke(owner);
    }

    private static java.util.List<?> list(Object owner, String field) throws ReflectiveOperationException {
        return (java.util.List<?>) ScreenDriver.fieldOf(owner, field);
    }

    /** The names of the machines on the picture. */
    private static java.util.List<String> onMap(Stage stage) throws Exception {
        return fx(() -> {
            Object network = ScreenDriver.fieldOf(scope(stage), "network");
            java.util.List<String> names = new java.util.ArrayList<>();
            if (network != null) {
                for (Object node : list(network, "nodes")) {
                    names.add((String) call(node, "name"));
                }
            }
            return names;
        });
    }

    private static String idOn(Stage stage, String name) throws ReflectiveOperationException {
        Object network = ScreenDriver.fieldOf(scope(stage), "network");
        for (Object node : list(network, "nodes")) {
            if (name.equals(call(node, "name"))) {
                return (String) call(node, "id");
            }
        }
        throw new IllegalStateException("not on the picture: " + name);
    }

    private static void pick(Stage stage, Object item) throws Exception {
        java.lang.reflect.Method pick = scope(stage).getClass().getDeclaredMethod("pick",
                Class.forName("com.kubo.ui.servers.ServersMap$Item"));
        pick.setAccessible(true);
        pick.invoke(scope(stage), item);
    }

    private static void pickOnMap(Stage stage, String name) throws Exception {
        act(() -> {
            try {
                Object network = ScreenDriver.fieldOf(scope(stage), "network");
                for (Object node : list(network, "nodes")) {
                    if (name.equals(call(node, "name"))) {
                        pick(stage, call(node, "item"));
                        return;
                    }
                }
                throw new IllegalStateException("not on the picture: " + name);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static void pickNothing(Stage stage) throws Exception {
        act(() -> {
            try {
                pick(stage, null);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Picks the first line of this way on the picture; false when there is none. */
    private static boolean pickEdge(Stage stage, String way) throws Exception {
        return fx(() -> {
            Object network = ScreenDriver.fieldOf(scope(stage), "network");
            for (Object edge : list(network, "edges")) {
                if (way.equals(String.valueOf(call(edge, "way")))) {
                    pick(stage, call(edge, "item"));
                    return true;
                }
            }
            return false;
        });
    }

    private static void pickItem(Stage stage, String kind, String id, int port) throws Exception {
        act(() -> {
            try {
                var made = Class.forName("com.kubo.ui.servers.ServersMap$" + kind)
                        .getDeclaredConstructor(String.class, int.class);
                made.setAccessible(true);
                pick(stage, made.newInstance(id, port));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static Parent card(Stage stage) {
        return find(root(stage), "BridgeCard") instanceof Parent card ? card : null;
    }

    private static Parent confirm(Stage stage) {
        return find(root(stage), "ConfirmCard") instanceof Parent card ? card : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<Server, com.kubo.bridge.BridgeRead> bridgeReads(Stage stage) {
        try {
            return (Map<Server, com.kubo.bridge.BridgeRead>) ScreenDriver.fieldOf(find(root(stage), "ServersScope"),
                    "bridgeReads");
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean busy(Stage stage) {
        return all(root(stage)).stream().anyMatch(node -> node instanceof com.kubo.ui.ScreenFrame frame && frame.busy());
    }

    // The servers themselves

    private static SshConnection open(String userAtHost, String password) throws Exception {
        String[] parts = userAtHost.split("@", 2);
        return SshConnection.open(new SshTarget(parts[0], parts[1], 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
    }

    private static String exec(SshConnection connection, String command) {
        try {
            return connection.exec(command).output();
        } catch (Exception e) {
            return "";
        }
    }

    /** Takes away whatever bridge an earlier run left, on both servers. */
    private static void clean() {
        String script = String.join("\n",
                "for c in /etc/wireguard/wg-kubo*.conf; do",
                "  [ -f \"$c\" ] || continue",
                "  i=$(basename \"$c\" .conf)",
                "  systemctl disable --now \"wg-quick@$i\" >/dev/null 2>&1",
                "  nft delete table inet \"kubo_$(echo \"$i\" | tr - _)\" 2>/dev/null",
                "  ip link delete \"$i\" 2>/dev/null",
                "  rm -f \"/etc/wireguard/$i.conf\" \"/etc/wireguard/$i.key\"",
                "done",
                "while n=$(ufw status numbered | grep -F '# kubo wg-kubo' | head -1"
                        + " | sed -n 's/^\\[ *\\([0-9]*\\)\\].*/\\1/p'); [ -n \"$n\" ]; do",
                "  ufw --force delete \"$n\" >/dev/null || break",
                "done", "");
        String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes(
                java.nio.charset.StandardCharsets.UTF_8));
        for (SshConnection connection : new SshConnection[]{first, second}) {
            if (connection != null) {
                exec(connection, "echo " + encoded + " | base64 -d | sudo bash");
            }
        }
    }
}
