package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.NetworkMap;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The network screen on a server behind a router: a throwaway virtual machine is one, its host translating for it.
 * WireGuard is real; the tunnels are stand-ins that print and keep what cloudflared does, so nothing of this computer
 * is ever published.
 *
 * <p>Arguments: the report folder, user@host, the password, the script that prepares the machine.
 */
public final class EdgeOnVm {

    private static SshConnection admin;
    private static String password;

    private EdgeOnVm() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        com.kubo.i18n.Words.use(System.getProperty("kubo.language", "fr").equals("en")
                ? com.kubo.i18n.Words.Language.ENGLISH : com.kubo.i18n.Words.Language.FRENCH);
        password = args[2];
        try {
            admin = open(args[1]);
            note(sudo(Files.readString(Path.of(args[3]))).strip().replace("\n", "\n  "));
            run(args[1]);
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        }
        System.out.println(ScreenDriver.failures() == 0 ? "ALL GOOD: " + ScreenDriver.passed() + " checks"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run(String userAtHost) throws Exception {
        SshConnection session = open(userAtHost);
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
        Server server = fx(Servers::first);
        waitFor("signed in", () -> button(root(main), t("network")) != null && server.root() != null, 40_000);

        // As the plain account: the router and the private network, the tunnels only said to run.
        press(root(main), t("network"));
        Parent[] scope = new Parent[1];
        waitFor("the network was read", () -> {
            scope[0] = scopeOf();
            return scope[0] != null && mapOf(scope[0]) != null && !mapOf(scope[0]).endpoints().isEmpty();
        }, 60_000);
        Edge edge = fx(() -> mapOf(scope[0])).edge();
        note("edge " + edge);
        check("the server knows it is behind a router", edge.behind() && !edge.lan().isEmpty()
                && !edge.router().isEmpty());
        check("the local network is the one of its way out", userAtHost.contains(edge.lan().replaceAll("\\.\\d+/.*", ".")
                .replaceAll("^(\\d+\\.\\d+)\\..*", "$1")));
        check("wireguard found with its address", edge.privates().stream().anyMatch(one ->
                one.maker() == Edge.Maker.WIREGUARD && one.link().equals("wg-lab") && one.address().equals("10.77.0.1")));
        check("a tunnel runs", edge.tunnels().stream().anyMatch(one -> one.by().equals("cloudflare")));
        Thread.sleep(3000);
        shot(window(scope[0]), "01-account");

        // With root: the names it publishes.
        server.root().privilege().setPassword(password.toCharArray());
        act(server.root()::refresh);
        waitFor("the names of the tunnels, from the file and from the container's log", () -> mapOf(scope[0]).edge()
                .tunnels().stream().flatMap(one -> one.passages().stream()).map(Edge.Passage::host).toList()
                .containsAll(List.of("films.example.com", "photos.example.com")), 60_000);
        NetworkMap map = fx(() -> mapOf(scope[0]));
        map.edge().tunnels().forEach(one -> note("tunnel " + one));
        note("ports " + map.listening().stream().map(one -> one.port() + " " + one.reach() + " "
                + one.owner().label()).toList());
        check("ssh is open to the local network, not to the internet", map.endpoints().stream()
                .filter(one -> one.port() == 22).allMatch(one -> one.reach() == Endpoint.Reach.LAN));
        check("nothing is said to be open to the internet", map.openToTheWorld() == 0);
        check("no secret came out of the server", !String.valueOf(map.edge()).contains("c2VjcmV0"));
        Thread.sleep(2500);
        shot(window(scope[0]), "02-root");
        Edge.Passage films = map.edge().tunnels().stream().flatMap(one -> one.passages().stream())
                .filter(one -> one.host().equals("films.example.com")).findFirst().orElseThrow();
        act(() -> {
            try {
                var show = scope[0].getClass().getDeclaredMethod("showWay", Object.class);
                show.setAccessible(true);
                show.invoke(scope[0], films);
            } catch (ReflectiveOperationException changed) {
                throw new IllegalStateException(changed);
            }
        });
        Thread.sleep(500);
        check("a name leads to its site", button(root(window(scope[0])), t("open the site")) != null);
        shot(window(scope[0]), "03-site");
    }

    private static Parent scopeOf() {
        return javafx.stage.Window.getWindows().stream().filter(one -> one.getScene() != null)
                .map(one -> (Parent) find(one.getScene().getRoot(), "NetworkScope")).filter(java.util.Objects::nonNull)
                .findFirst().orElse(null);
    }

    private static Stage window(Parent node) throws Exception {
        return fx(() -> (Stage) node.getScene().getWindow());
    }

    private static NetworkMap mapOf(Parent scope) {
        try {
            return (NetworkMap) fieldOf(scope, "map");
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static SshConnection open(String userAtHost) throws Exception {
        String[] parts = userAtHost.split("@", 2);
        return SshConnection.open(new SshTarget(parts[0], parts[1], 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + password
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, java.time.Duration.ofMinutes(2)).output();
    }
}
