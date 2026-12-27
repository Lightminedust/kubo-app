package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.containers.ContainersWindow;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The containers window itself on the lab's two servers: one with docker and a cluster behind it, one with virtual
 * machines. What a server does not have has no door; what fails is told with its last words; copies, a machine
 * emptied, a pause and a state kept are done from the window, by pressing what it shows.
 *
 * <p>Run with {@code gradlew containersWindowTest}, which needs Docker and a screen. Pictures and result.txt in
 * build/reports/containers-window-test.
 */
public final class ContainersOnScreen {

    private ContainersOnScreen() {
    }

    private interface Part {
        void run(SshConnection connection, CommandService commands, RootSession root) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        DataLab data = new DataLab(Path.of(args[1]));
        VmLab machines = new VmLab(Path.of(args[2]));
        try {
            data.cluster();
            machines.up();
            on(DataLab.PORT, ContainersOnScreen::cluster);
            if (!Boolean.getBoolean("kubo.clusterOnly")) {
                on(VmLab.PORT, ContainersOnScreen::machines);
            }
        } catch (Throwable why) {
            broke(why);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                data.down();
                machines.down();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.exit(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void on(int port, Part part) {
        try (SshConnection connection = SshConnection.open(new SshTarget("deploy", "127.0.0.1", port),
                new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), hostKey -> true)) {
            RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
            part.run(connection, new CommandService(), root);
        } catch (Throwable why) {
            broke(why);
        }
    }

    private static Stage open(SshConnection connection, CommandService commands, RootSession root, String wanted)
            throws Exception {
        Server server = fx(() -> Servers.direct(connection));
        act(() -> ContainersWindow.open(connection, commands, root, wanted));
        waitFor("window open", () -> Servers.window(server, "containers") != null, 10_000);
        Stage stage = Servers.window(server, "containers");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
        });
        return stage;
    }

    private static void cluster(SshConnection connection, CommandService commands, RootSession root) throws Exception {
        Stage stage = open(connection, commands, root, "");
        waitFor("docker and kubernetes, no machines", () -> doors(stage).equals(List.of("docker", "kubernetes")), 20_000);
        press(root(stage), "kubernetes");
        waitFor("without root the cluster asks for it", () -> texts(root(stage)).contains(t("{0} needs root",
                "kubernetes")), 20_000);
        shot(stage, "kubernetes-locked");
        root.privilege().setPassword(DataLab.PASSWORD.toCharArray());
        act(root::refresh);
        waitFor("the cluster is drawn", () -> find(root(stage), "ClusterLoom") != null, 20_000);
        Thread.sleep(1_500);
        shot(stage, "kubernetes");
        click(stage, "ClusterLoom", "worker", () -> says(stage, "worker") && says(stage, t("why")));
        waitFor("its last words", () -> texts(root(stage)).contains("SMTP_HOST"), 15_000);
        shot(stage, "worker");
        click(stage, "ClusterLoom", "reports", () -> says(stage, "reports") && says(stage, t("change its memory")));
        press(root(stage), t("change its memory"));
        Thread.sleep(700);
        shot(stage, "memory-card");
        press(root(stage), t("cancel"));
        click(stage, "ClusterLoom", "shop-web", () -> says(stage, "shop-web") && stands(stage, t("{0} of {1} ready", 2, 2)));
        press(root(stage), "+");
        press(root(stage), Words.context("memory", "set it"));
        waitFor("three copies, asked from the window", () -> stands(stage, t("{0} of {1} ready", 3, 3)), 40_000);
        press(root(stage), "−");
        press(root(stage), Words.context("memory", "set it"));
        waitFor("two again", () -> stands(stage, t("{0} of {1} ready", 2, 2)), 40_000);
        press(root(stage), t("logs"));
        Thread.sleep(3_000);
        shot(stage, "logs");
        act(() -> tab(stage, t("warnings")).fire());
        Thread.sleep(800);
        shot(stage, "warnings");
        act(() -> tab(stage, t("cluster")).fire());
        Thread.sleep(500);
        click(stage, "ClusterLoom", "node-b", () -> says(stage, "node-b") && says(stage, t("empty it")));
        press(root(stage), t("empty it"));
        Thread.sleep(500);
        shot(stage, "empty-node-b");
        act(() -> last(stage, t("empty it")).fire());
        waitFor("node-b is closed", () -> says(stage, t("open it")), 90_000);
        Thread.sleep(1_000);
        shot(stage, "node-b-closed");
        press(root(stage), t("open it"));
        waitFor("and open again", () -> says(stage, t("close it")), 30_000);
        press(root(stage), "docker");
        waitFor("docker in its place", () -> find(root(stage), "ClusterLoom") == null
                && opened(stage).equals("docker") && says(stage, t("images")), 30_000);
        Thread.sleep(2_000);
        shot(stage, "docker");
        act(() -> ContainersWindow.open(connection, commands, root, "kubernetes"));
        waitFor("opened again for the cluster, it goes there", () -> opened(stage).equals("kubernetes"), 5_000);
        act(stage::close);
        check("closing the window leaves root on", root.isElevated());
    }

    private static void machines(SshConnection connection, CommandService commands, RootSession root) throws Exception {
        Stage stage = open(connection, commands, root, "machines");
        waitFor("libvirt asks for root", () -> texts(root(stage)).contains(t("{0} needs root", "kvm · libvirt")), 20_000);
        note("doors " + fx(() -> doors(stage)));
        shot(stage, "machines-locked");
        root.privilege().setPassword(DataLab.PASSWORD.toCharArray());
        act(root::refresh);
        waitFor("the machines are drawn", () -> find(root(stage), "MachineShelf") != null, 20_000);
        Thread.sleep(9_500);
        shot(stage, "machines");
        click(stage, "MachineShelf", "ci-runner", () -> says(stage, "ci-runner") && says(stage, t("force off")));
        waitFor("what only it is asked", () -> says(stage, t("at boot")), 10_000);
        press(root(stage), t("pause"));
        waitFor("paused", () -> says(stage, t("resume")), 20_000);
        Thread.sleep(700);
        shot(stage, "machine-paused");
        press(root(stage), t("resume"));
        waitFor("it runs again", () -> says(stage, t("shut down")), 20_000);
        waitFor("a state may be kept", () -> says(stage, t("keep this state")), 10_000);
        press(root(stage), t("keep this state"));
        Thread.sleep(700);
        shot(stage, "keep-card");
        act(() -> last(stage, t("keep it")).fire());
        waitFor("the state is kept", () -> says(stage, t("go back")), 60_000);
        Thread.sleep(500);
        shot(stage, "machine-kept");
        press(root(stage), t("delete"));
        Thread.sleep(500);
        act(() -> last(stage, t("delete")).fire());
        waitFor("and let go of", () -> !says(stage, t("go back")), 30_000);
        press(root(stage), t("force off"));
        Thread.sleep(500);
        shot(stage, "force-off");
        act(() -> ScreenDriver.field(root(stage), "ci-runner").setText("ci-runner"));
        act(() -> last(stage, t("force off")).fire());
        waitFor("off", () -> says(stage, t("start")), 30_000);
        press(root(stage), t("start"));
        waitFor("started", () -> says(stage, t("shut down")), 40_000);
        act(stage::close);
        check("closing the window leaves root on", root.isElevated());
    }

    /** Something says exactly this, a button or a label. */
    private static boolean says(Stage stage, String words) {
        return List.of(texts(root(stage)).split(" \\| ")).contains(words);
    }

    /** The state beside a name, which carries its mark in front. */
    private static boolean stands(Stage stage, String words) {
        return java.util.Arrays.stream(texts(root(stage)).split(" \\| ")).anyMatch(one -> one.endsWith(words));
    }

    private static List<String> doors(Stage stage) {
        return all(root(stage)).stream().filter(node -> node.getStyleClass().contains("door") && shown(node))
                .map(node -> ((Button) node).getText()).toList();
    }

    private static String opened(Stage stage) {
        return all(root(stage)).stream().filter(node -> node.getStyleClass().contains("door-open") && shown(node))
                .map(node -> ((Button) node).getText()).findFirst().orElse("");
    }

    /** A button whose words start with these: a tab carries a count after its name. */
    private static Button tab(Stage stage, String words) {
        return all(root(stage)).stream().filter(node -> node instanceof Button button && shown(button)
                && button.getText() != null && button.getText().startsWith(words)).map(Button.class::cast).findFirst()
                .orElseThrow();
    }

    /** The last button saying this: the one of the card, drawn over the page. */
    private static Button last(Stage stage, String words) {
        List<Button> found = all(root(stage)).stream().filter(node -> node instanceof Button button && shown(button)
                && words.equals(button.getText()) && !button.isDisabled()).map(Button.class::cast).toList();
        if (found.isEmpty()) {
            throw new IllegalStateException("no button " + words + " in " + texts(root(stage)));
        }
        return found.get(found.size() - 1);
    }

    /**
     * Clicks in a drawing until the panel beside it shows the one wanted. What stops and starts again in a loop runs
     * well for a few seconds each time: it is asked again for a minute before it is said not to come.
     */
    private static void click(Stage stage, String drawing, String what, java.util.function.BooleanSupplier there)
            throws Exception {
        long start = System.nanoTime();
        boolean found = clicked(stage, drawing, there);
        while (!found && System.nanoTime() - start < 60_000_000_000L) {
            Thread.sleep(1_500);
            found = clicked(stage, drawing, there);
        }
        check("a click on " + what + " picks it", found);
        if (!found) {
            throw new IllegalStateException("nothing to click for " + what);
        }
        Thread.sleep(300);
    }

    /** One try, on each thing the drawing says can be clicked. */
    private static boolean clicked(Stage stage, String drawing, java.util.function.BooleanSupplier there)
            throws Exception {
        List<double[]> places = fx(() -> {
            Node map = find((Parent) root(stage), drawing);
            List<double[]> centres = new ArrayList<>();
            for (Object hit : (List<?>) hits(map)) {
                double y = (number(hit, "y0") + number(hit, "y1")) / 2;
                centres.add(new double[]{(number(hit, "x0") + number(hit, "x1")) / 2, y});
                // The middle of a row may lie under what crosses it: its left edge never does.
                centres.add(new double[]{number(hit, "x0") + 6, y});
            }
            return centres;
        });
        for (double[] at : places) {
            boolean found = fx(() -> {
                Node map = find((Parent) root(stage), drawing);
                if (map == null || at[1] < 0 || at[1] > map.getLayoutBounds().getHeight()) {
                    return false;
                }
                int before = ((List<?>) hits(map)).size();
                click(map, at);
                if (((List<?>) hits(map)).size() < before) {
                    // It folded something: put back, or everything under it has moved.
                    click(map, at);
                }
                return there.getAsBoolean();
            });
            if (found) {
                return true;
            }
        }
        return false;
    }

    private static void click(Node map, double[] at) {
        // An event with no source counts from the window's corner, not from the drawing's.
        javafx.geometry.Point2D on = map.localToScene(at[0], at[1]);
        Event.fireEvent(map, new MouseEvent(MouseEvent.MOUSE_CLICKED, on.getX(), on.getY(), on.getX(), on.getY(),
                MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, false, false, true, null));
    }

    private static Object hits(Node map) throws ReflectiveOperationException {
        java.lang.reflect.Field field = com.kubo.ui.ClickMap.class.getDeclaredField("hits");
        field.setAccessible(true);
        return field.get(map);
    }

    private static double number(Object hit, String name) throws ReflectiveOperationException {
        Method method = hit.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return (double) method.invoke(hit);
    }
}
