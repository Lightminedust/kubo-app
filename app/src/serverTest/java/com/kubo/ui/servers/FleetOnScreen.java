package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.connection.ServerConnection;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.monitor.Vitals;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.connection.Reaching;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.files.VmLab;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Several servers at once, in Kubo's own main window: one connected to, the others saved on this computer. They are
 * looked at together, the ones that ask are answered, two are opened beside the first, and the session goes on when the
 * first is left. Three real SSH servers in containers, and an address where nothing answers.
 *
 * <p>Run with {@code gradlew fleetTest}, which needs Docker and a screen. Pictures and result.txt in
 * build/reports/fleet-test.
 */
public final class FleetOnScreen {

    private static final String THIRD = "kubo-third";
    private static final int THIRD_PORT = 2324;
    private static final int NOBODY = 2399;

    private FleetOnScreen() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        VmLab machines = new VmLab(Path.of(args[2]));
        try {
            if (DataLab.run(30, "docker", "images", "-q", "kubo-data-test").isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", "kubo-data-test", args[1]);
            }
            DataLab.run(30, "docker", "network", "create", DataLab.NETWORK);
            if (DataLab.run(30, "docker", "ps", "-q", "-f", "name=^" + DataLab.SERVER + "$").isBlank()) {
                // As in the data lab: root there can name the program behind each port.
                DataLab.container(DataLab.SERVER, "--hostname", "data-01", "--cap-add", "SYS_PTRACE", "-p",
                        "127.0.0.1:" + DataLab.PORT + ":22", "kubo-data-test");
            }
            DataLab.container(THIRD, "--hostname", "third-01", "-p", "127.0.0.1:" + THIRD_PORT + ":22",
                    "kubo-data-test");
            if (DataLab.run(30, "docker", "ps", "-q", "-f", "name=^" + VmLab.SERVER + "$").isBlank()) {
                machines.up();
            }
            fleet();
        } catch (Throwable why) {
            broke(why);
        } finally {
            DataLab.run(60, "docker", "rm", "-f", "-v", THIRD);
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", DataLab.SERVER);
                machines.down();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.exit(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static SshTarget at(int port) {
        return new SshTarget("deploy", "127.0.0.1", port);
    }

    private static SavedSession kept(SessionStore store, int port) {
        return store.list().stream().filter(one -> one.port() == port).findFirst().orElseThrow();
    }

    private static Server server(int port) {
        return java.util.stream.Stream.concat(Servers.all().stream(), Servers.saved().stream())
                .filter(one -> one.saved() != null && one.saved().port() == port).findFirst().orElse(null);
    }

    private static void fleet() throws Exception {
        SessionStore store = SessionStore.standard();
        CompletableFuture<Void> ready = new CompletableFuture<>();
        store.whenReady(() -> ready.complete(null));
        ready.get();
        boolean keeps = store.canRememberSecrets();
        note("this computer keeps secrets: " + keeps);
        store.remember(at(NOBODY), SavedSession.Auth.PASSWORD, null, true, "nobody".toCharArray());
        store.remember(at(THIRD_PORT), SavedSession.Auth.PASSWORD, null, false, null);
        store.remember(at(VmLab.PORT), SavedSession.Auth.PASSWORD, null, true, DataLab.PASSWORD.toCharArray());
        store.remember(at(DataLab.PORT), SavedSession.Auth.PASSWORD, null, true, DataLab.PASSWORD.toCharArray());

        ServerConnection first = SshConnection.open(at(DataLab.PORT),
                new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), hostKey -> true);
        AtomicBoolean ended = new AtomicBoolean();
        Stage main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new javafx.scene.layout.StackPane());
            Scene scene = new Scene(window, 1365, 767, Color.web("#0a0a0f"));
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> ended.set(true));
            window.setContent(Scenery.behind(deck));
            stage.show();
            deck.start(first);
            return stage;
        });
        waitFor("the saved servers are known, the open one not twice", () -> Servers.saved().size() == 3
                && Servers.all().size() == 1, 15_000);
        Server data = Servers.first();
        waitFor("the first goes by its own name", () -> data.name().equals("data-01"), 20_000);
        waitFor("its screens can be opened", () -> data.root() != null, 20_000);
        act(() -> data.openScreen("servers"));
        waitFor("the servers screen", () -> Servers.window(data, "servers") != null, 15_000);
        Stage stage = Servers.window(data, "servers");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        waitFor("the drawing", () -> find(root(stage), "FleetMap") != null, 10_000);
        ServersScope scope = (ServersScope) find(root(stage), "ServersScope");
        Lookout lookout = scope.lookoutForPreview();
        waitFor("the first server is read", () -> lookout.vitals(data) != null, 15_000);
        Vitals own = fx(() -> lookout.vitals(data));
        note("read: " + own);
        check("its figures", own.cpu() >= 0 && own.memory() > 0 && own.disk() != null && own.uptime() > 0
                && own.hostname().equals("data-01"));
        check("services without systemd are not said to be fine", own.failed() == null);
        shot(stage, "one-server");

        Server kvm = server(VmLab.PORT);
        Server third = server(THIRD_PORT);
        Server nobody = server(NOBODY);
        waitFor("every server is on the drawing", () -> java.util.stream.Stream.of(data, kvm, third, nobody)
                .allMatch(one -> drawn(stage, one) != null), 10_000);
        press(root(stage), t("look at them all"));
        waitFor("each says why it does not open", () -> lookout.failure(kvm) != null && lookout.failure(third) != null
                && lookout.failure(nobody) != null, 20_000);
        note(fx(() -> "kvm " + lookout.failure(kvm) + "  third " + lookout.failure(third) + "  nobody "
                + lookout.failure(nobody)));
        check("a host key never seen is not trusted by itself", lookout.failure(kvm).why() == Reaching.Why.UNKNOWN_HOST);
        check("a password not kept is asked for", lookout.failure(third).why() == Reaching.Why.PASSWORD);
        check("nobody answers there", lookout.failure(nobody).why() == Reaching.Why.NO_ANSWER);
        Thread.sleep(400);
        shot(stage, "all-asked");

        // The first asks about its host key only.
        act(() -> lookout.look(kvm, place(scope)));
        waitFor("its host key is shown", () -> texts(root(stage)).contains("SHA256:"), 15_000);
        shot(stage, "host-key");
        press(root(stage), t("trust"));
        waitFor("it is looked at", () -> lookout.vitals(kvm) != null, 20_000);
        check("without being part of the session", !Servers.all().contains(kvm) && lookout.watched(kvm));
        check("by its own name", kvm.name().equals("kvm-01"));

        // The second wants a password: a wrong one is refused, the right one is remembered.
        act(() -> lookout.look(third, place(scope)));
        waitFor("a password is asked", () -> ScreenDriver.password(root(stage)) != null, 10_000);
        shot(stage, "password");
        act(() -> ScreenDriver.password(root(stage)).setText("wrong"));
        last(stage, t("open"));
        waitFor("its host key first", () -> texts(root(stage)).contains("SHA256:"), 15_000);
        press(root(stage), t("trust"));
        waitFor("the wrong password is refused", () -> texts(root(stage)).contains(t("sign-in refused")), 20_000);
        shot(stage, "password-refused");
        act(() -> ScreenDriver.password(root(stage)).setText(DataLab.PASSWORD));
        last(stage, t("open"));
        waitFor("the right one opens it", () -> lookout.vitals(third) != null, 20_000);
        waitFor("everything drawn", () -> third.name().equals("third-01"), 5_000);
        Thread.sleep(11_000);
        shot(stage, "looked-at");
        waitFor("its name is kept for next time", () -> kept(store, THIRD_PORT).name().equals("third-01"), 5_000);

        // Opened: the connection it was looked at with is the one it goes on with.
        ServerConnection lent = kvm.lent();
        act(() -> Servers.show(kvm));
        waitFor("one is opened beside the first", () -> kvm.open() && Servers.shown() == kvm, 20_000);
        check("with the connection already there", kvm.connection() == lent);
        check("both are open", data.open() && Servers.open().size() == 2);
        waitFor("its screen shows it", () -> texts(root(main)).contains("kvm-01"), 20_000);
        Thread.sleep(3_000);
        shot(main, "main-two-servers");
        shot(stage, "two-open");
        act(() -> kvm.openScreen("files"));
        waitFor("its files", () -> Servers.window(kvm, "files") != null, 15_000);
        Stage files = Servers.window(kvm, "files");
        waitFor("the other server is beside them", () -> texts(root(files)).contains("data-01"), 15_000);
        Thread.sleep(1_500);
        shot(files, "files");
        act(files::close);

        // The first is left: the session goes on with the others.
        act(() -> Servers.close(data));
        waitFor("the first is left", () -> !data.open(), 10_000);
        check("the session goes on", !ended.get() && kvm.open() && Servers.shown() == kvm);
        check("it waits with the saved ones", Servers.saved().contains(data) && !Servers.all().contains(data));
        Thread.sleep(1_000);
        shot(main, "main-first-left");
        act(() -> Servers.show(data));
        waitFor("opened again with its password", () -> data.open() && Servers.shown() == data, 25_000);

        if (DataLab.run(20, "docker", "exec", DataLab.SERVER, "ss", "-ltn").contains(":5432")) {
            elsewhere(data);
        } else {
            note("no database on the first server: the way to it was not tried");
        }

        act(() -> Servers.show(nobody));
        waitFor("one that does not answer says so", () -> nobody.state() == Server.State.FAILED, 20_000);
        check("in words", nobody.problem().equals(t("connection refused")) || nobody.problem().equals(t("no answer")));
        Thread.sleep(500);
        shot(main, "main-one-failed");

        act(() -> Servers.close(data));
        act(() -> Servers.close(kvm));
        waitFor("the last one left ends the session", ended::get, 10_000);
        check("nothing is left behind", Servers.all().isEmpty() && Servers.saved().isEmpty());
    }

    /** From the port of a database on the network screen, and from its service, to the databases. */
    private static void elsewhere(Server data) throws Exception {
        waitFor("root can be asked for", () -> data.root() != null, 20_000);
        data.root().privilege().setPassword(DataLab.PASSWORD.toCharArray());
        act(data.root()::refresh);
        waitFor("root", () -> data.root().isElevated(), 10_000);
        act(() -> data.openScreen("network"));
        waitFor("the network screen", () -> Servers.window(data, "network") != null, 15_000);
        Stage network = Servers.window(data, "network");
        waitFor("its drawing", () -> find(root(network), "NetworkScope") != null, 15_000);
        Object scope = fx(() -> find(root(network), "NetworkScope"));
        String verb = t("open {0}", t("databases"));
        for (int port : new int[] {3306, 5432}) {
            waitFor("the port " + port + " leads to its database", () -> {
                try {
                    if (fieldOf(scope, "map") == null) {
                        return false;
                    }
                    java.lang.reflect.Method show = scope.getClass().getDeclaredMethod("showPortOnMap", int.class);
                    show.setAccessible(true);
                    show.invoke(scope, port);
                    return ScreenDriver.button(root(network), verb) != null;
                } catch (ReflectiveOperationException gone) {
                    throw new IllegalStateException(gone);
                }
            }, 25_000);
            Thread.sleep(600);
            shot(network, "port-" + port);
            press(root(network), verb);
            waitFor("the databases", () -> Servers.window(data, "databases") != null, 20_000);
            Stage databases = Servers.window(data, "databases");
            String engine = port == 3306 ? "mysql" : "postgres";
            waitFor("on " + engine + ", the server's own", () -> {
                try {
                    Object view = find(root(databases), "DatabasesView");
                    return ((com.kubo.ui.Doors) fieldOf(view, "doors")).open().equals(engine);
                } catch (ReflectiveOperationException gone) {
                    throw new IllegalStateException(gone);
                }
            }, 40_000);
        }
        act(() -> {
            Servers.window(data, "databases").close();
            network.close();
        });
    }

    /** The questions' place of the screen itself. */
    private static Reaching.Place place(ServersScope scope) {
        try {
            return (Reaching.Place) fieldOf(scope, "questions");
        } catch (ReflectiveOperationException gone) {
            throw new IllegalStateException(gone);
        }
    }

    /** Where a server stands on the drawing, or null while it is not on it. */
    private static FleetPlan.Box drawn(Stage stage, Server server) {
        try {
            FleetMap map = (FleetMap) find(root(stage), "FleetMap");
            Network network = (Network) fieldOf(map, "network");
            return map.box(network.idOf(server));
        } catch (ReflectiveOperationException gone) {
            throw new IllegalStateException(gone);
        }
    }

    /** Presses the last button that says this: the one of the card, over the page. */
    private static void last(Stage stage, String words) throws Exception {
        act(() -> {
            java.util.List<javafx.scene.control.Button> found = all((Parent) root(stage)).stream()
                    .filter(node -> node instanceof javafx.scene.control.Button button && ScreenDriver.shown(button)
                            && words.equals(button.getText()) && !button.isDisabled())
                    .map(javafx.scene.control.Button.class::cast).toList();
            found.get(found.size() - 1).fire();
        });
    }
}
