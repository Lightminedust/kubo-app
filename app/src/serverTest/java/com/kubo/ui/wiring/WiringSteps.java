package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.waitFor;
import static com.kubo.wiring.WiringOnServer.members;
import static com.kubo.wiring.WiringOnServer.on;
import static com.kubo.wiring.WiringOnServer.reaches;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.demo.Drawn;
import com.kubo.model.wiring.Wiring;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.network.NetworkWindow;
import com.kubo.wiring.WiringOnServer;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Point2D;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;

/**
 * The editor of the networks in its window, by hand: things are taken and let go where they are drawn, the new map is looked at, the name
 * of the account is typed, and what the server became is asked beside it.
 */
public final class WiringSteps {

    private static Stage window;

    private WiringSteps() {
    }

    private interface Step {
        void go() throws Exception;
    }

    public static void all(Consumer<Throwable> broken) {
        for (Step step : List.<Step>of(WiringSteps::opened, WiringSteps::aNetworkIsDrawn, WiringSteps::tiesAreChanged, WiringSteps::portsAreChanged,
                WiringSteps::theNewMap, WiringSteps::itsDone, WiringSteps::theMapHasIt, WiringSteps::itsPutBack)) {
            try {
                step.go();
            } catch (Exception | AssertionError why) {
                broken.accept(why);
                try {
                    if (window != null) {
                        shot(window, "99-broke");
                    }
                } catch (Exception none) {
                    // The first trouble is the one that counts.
                }
                return;
            }
        }
    }

    // The hand

    private static WiringMap map() {
        return (WiringMap) find(root(window), "WiringMap");
    }

    private static List<String> words() {
        return drawn(root(window), "WiringMap");
    }

    private static WiringWork work() {
        return (WiringWork) find(root(window), "WiringWork");
    }

    private static Wiring now() {
        return work().draft().now();
    }

    private static String side() {
        return ScreenDriver.texts((Parent) find(root(window), "WiringSide"));
    }

    /** Where this is written on the map, the nearest to where somebody stands on one of the networks: null for the first of these words. */
    private static double[] where(String words, String node, String net) {
        WiringMap map = map();
        double[] by = node == null ? new double[]{0, 0} : map.spotForPreview(node, net);
        return Drawn.words(ScreenDriver.all(map).stream().filter(javafx.scene.canvas.Canvas.class::isInstance)
                .map(javafx.scene.canvas.Canvas.class::cast)
                        .findFirst().orElseThrow()).stream().filter(word -> word.text().equals(words))
                .min(java.util.Comparator.comparingDouble(word -> Math.hypot(word.x() - by[0], word.y() - by[1])))
                .map(word -> new double[]{word.x(), word.y()}).orElseThrow(() -> new IllegalStateException("no \"" + words + "\" on the map: "
                        + words()));
    }

    private static void mouse(EventType<MouseEvent> what, double[] at) {
        WiringMap map = map();
        Point2D there = map.localToScene(at[0], at[1]);
        boolean down = what != MouseEvent.MOUSE_MOVED && what != MouseEvent.MOUSE_RELEASED;
        Event.fireEvent(map, new MouseEvent(what, there.getX(), there.getY(), there.getX(), there.getY(),
                what == MouseEvent.MOUSE_MOVED ? MouseButton.NONE
                : MouseButton.PRIMARY, 1, false, false, false, false, down, false, false, false, false, true, null));
    }

    /** Takes what is there, and lets it go where the second place is once it is held: some places only show then. */
    private static void drag(Supplier<double[]> from, Supplier<double[]> to, String picture) throws Exception {
        act(() -> {
            double[] at = from.get();
            mouse(MouseEvent.MOUSE_MOVED, at);
            mouse(MouseEvent.MOUSE_PRESSED, at);
            mouse(MouseEvent.MOUSE_DRAGGED, new double[]{at[0] + 20, at[1] + 12});
        });
        Thread.sleep(150);
        act(() -> mouse(MouseEvent.MOUSE_DRAGGED, to.get()));
        Thread.sleep(150);
        if (picture != null) {
            shot(window, picture);
        }
        act(() -> mouse(MouseEvent.MOUSE_RELEASED, to.get()));
        Thread.sleep(500);
    }

    private static void click(Supplier<double[]> at) throws Exception {
        act(() -> {
            double[] there = at.get();
            mouse(MouseEvent.MOUSE_MOVED, there);
        });
        Thread.sleep(120);
        act(() -> {
            double[] there = at.get();
            mouse(MouseEvent.MOUSE_PRESSED, there);
            mouse(MouseEvent.MOUSE_RELEASED, there);
            Event.fireEvent(map(), ScreenDriver.clickOn(map(), there[0], there[1]));
        });
        Thread.sleep(200);
    }

    private static Button said(String words) {
        return ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Button button && shown(button) && button.getText() != null
                && button.getText().contains(words)).map(Button.class::cast).findFirst().orElse(null);
    }

    // The steps

    private static void opened() throws Exception {
        SshConnection line = WiringOnServer.reach("deploy");
        RootSession rights = new RootSession(RootAccess.parse(line.exec(RootAccess.DETECT).output()));
        CommandService commands = new CommandService();
        Server there = fx(() -> Servers.direct(line));
        act(() -> new NetworkWindow(line, commands, rights).showWiring());
        waitFor("the window is open", () -> Servers.window(there, "network") != null, 10_000);
        window = fx(() -> Servers.window(there, "network"));
        act(() -> {
            window.setMaximized(false);
            window.setWidth(1365);
            window.setHeight(767);
        });
        waitFor("what the account may not read is said to need root, not to be absent", () ->
                map() != null && words().contains(t("containers: needs root"))
                && words().contains(t("rules need root")) && !words().contains(t("no way in")) && !texts().contains(t("no docker on this server")),
                20_000);
        shot(window, "01-without-root");
        pressDrawn(root(window), "WiringMap", t("containers: needs root"));
        waitFor("the password is asked for", () -> password(root(window)) != null, 5_000);
        act(() -> password(root(window)).setText(DataLab.PASSWORD));
        press(root(window), t("go ahead as root"));
        waitFor("the networks are drawn", () -> map() != null && words().contains("shop_default") && words().contains("figures_default"), 30_000);
        Thread.sleep(500);
        shot(window, "02-networks");
        check("nothing is proposed yet", fx(() -> said(t("see the new map"))) == null);
        check("the line under the window is of now too", !fx(WiringSteps::texts).contains(t("{0} unknown: firewall needs root", 5)));
    }

    private static String texts() {
        return ScreenDriver.texts(root(window));
    }

    private static TextInputControl input(String id) {
        return ScreenDriver.all(root(window)).stream().filter(node -> node instanceof TextInputControl && id.equals(node.getId()) && shown(node))
                .map(TextInputControl.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("no field " + id + " in: " + texts()));
    }

    private static void type(String id, String words) throws Exception {
        act(() -> {
            TextInputControl field = input(id);
            field.requestFocus();
            field.setText(words);
            if (field instanceof javafx.scene.control.TextField one) {
                Event.fireEvent(one, new javafx.event.ActionEvent());
            }
        });
        Thread.sleep(150);
    }

    private static void undone(int times) throws Exception {
        for (int i = 0; i < times; i++) {
            press(root(window), t("undo"));
        }
    }

    /** The database and the cache of the shop go to a closed network with the api: drawn with the pointer alone, but for its name. */
    private static void aNetworkIsDrawn() throws Exception {
        String before = on("docker network ls --format '{{.Name}}'; docker ps -aq | sort");
        drag(() -> where("cache", "cache", "shop_default"), () -> where(t("new closed network"), null, null), "03-held");
        check("a closed network is drawn with the one that was let go there", fx(() -> now().net("cache-private") != null
                && now().net("cache-private").closed() && now().node("cache").on("cache-private")));
        type("net.name", "back");
        check("it has the name that was typed", fx(() -> now().net("back") != null && now().net("cache-private") == null));
        shot(window, "04-a-closed-network");
        drag(() -> where("shop-db", "shop-db", "shop_default"), () -> where("back", null, null), "05-to-a-network");
        drag(() -> where("api", "api", "shop_default"), () -> where("back", null, null), null);
        check("two more are plugged into it", fx(() -> now().node("shop-db").on("back") && now().node("api").on("back")));
        drag(() -> where("cache", "cache", "shop_default"), () -> where(t("off {0}", "shop_default"), null, null), "06-out-of-a-network");
        drag(() -> where("shop-db", "shop-db", "shop_default"), () -> where(t("off {0}", "shop_default"), null, null), null);
        check("both left the network of the page", fx(() -> !now().node("cache").on("shop_default") && !now().node("shop-db").on("shop_default")));
        act(() -> work().pick(null));
        Thread.sleep(600);
        shot(window, "07-what-comes-of-it");
        note(fx(WiringSteps::side));
        check("the page keeps its way to the api, the api its way to the database", fx(() -> work().falloutForPreview()).stream()
                .noneMatch(one -> one instanceof com.kubo.wiring.Fallout.Cut cut
                && (cut.call().from().equals("api") || cut.call().from().equals("shop-web"))));
        check("nothing has changed on the server", on("docker network ls --format '{{.Name}}'; docker ps -aq | sort").equals(before));
    }

    private static void tiesAreChanged() throws Exception {
        // Whoever was cut from the database is tied again from the line that says so.
        if (fx(() -> side().contains(t("tie again")))) {
            press(root(window), t("tie again"));
            check("a tie that was cut is made again from the line that says so", fx(() -> work().falloutForPreview().stream()
                    .noneMatch(com.kubo.wiring.Fallout.Cut.class::isInstance)));
        }
        int calls = fx(() -> now().calls().size());
        drag(() -> where("kuma", "kuma", "bridge"), () -> where("9090", "prometheus", "figures_default"), "08-one-to-another");
        check("one is tied to a port of another", fx(() -> now().calls().size() == calls + 1 && now().calls().stream().anyMatch(call ->
                call.from().equals("kuma") && call.to().equals("prometheus") && call.port() == 9090 && call.drawn())));
        check("and it is on a network with it", fx(() -> now().node("kuma").nets().stream().anyMatch(net -> now().node("prometheus").on(net))));
        shot(window, "09-the-tie");
        press(root(window), t("one of their own"));
        check("the kind of the tie changes: a closed network for the two of them", fx(() -> now().nets().stream().anyMatch(net -> net.closed()
                && now().on(net.name()).size() == 2 && now().node("kuma").on(net.name()) && now().node("prometheus").on(net.name()))));
        shot(window, "10-another-kind-of-tie");
        undone(2);
        check("both are taken back", fx(() -> now().calls().size() == calls && !now().node("kuma").on("figures_default")));
    }

    private static void portsAreChanged() throws Exception {
        click(() -> where("8080:2368", "blog-web", "blog_default"));
        check("a port is looked at by a click", fx(() -> side().contains("2368") && side().contains(t("this server"))));
        shot(window, "11-a-port");
        press(root(window), t("this server"));
        check("it is for the server alone", fx(() -> now().node("blog-web").door(2368, "tcp").who() == com.kubo.model.wiring.Door.Who.SERVER));
        undone(1);
        drag(() -> where("5432", "shop-db", "back"), () -> where(t("open to the internet"), null, null), null);
        check("a port of the server that would lead nowhere is said to, its network being closed", fx(() -> work().falloutForPreview().stream()
                .anyMatch(one -> one instanceof com.kubo.wiring.Fallout.Dead its && !its.led())));
        shot(window, "12-it-leads-nowhere");
        press(root(window), t("new open network"));
        check("with a network that is open, the database is said to be open to all", fx(() -> work().falloutForPreview().stream()
                .anyMatch(com.kubo.wiring.Fallout.Bared.class::isInstance)));
        act(() -> work().pick(null));
        Thread.sleep(500);
        shot(window, "12-open-to-all");
        undone(2);
        check("and no longer once it is taken back", fx(() -> work().falloutForPreview().stream()
                .noneMatch(com.kubo.wiring.Fallout.Bared.class::isInstance)));
    }

    private static List<String> rail() {
        return drawn(root(window), "WiringRail");
    }

    private static void theNewMap() throws Exception {
        act(() -> work().pick(null));
        press(root(window), t("see the new map"));
        waitFor("the new map is shown with what will be done", () -> texts().contains(t("new map")) && rail().contains(t("steps")), 15_000);
        Thread.sleep(500);
        shot(window, "13-the-new-map");
        note(fx(WiringSteps::rail).toString());
        check("it cannot be applied before the name is typed", fx(() -> applying().isDisabled()));
        type("wiring.account", "root");
        check("nor with another name", fx(() -> applying().isDisabled()));
        press(root(window), t("before"));
        Thread.sleep(600);
        shot(window, "14-before");
        check("the map as it was is there to compare", fx(() -> !words().contains("back")));
        press(root(window), t("after"));
        Thread.sleep(400);
    }

    private static Button applying() {
        return ScreenDriver.all(root(window)).stream().filter(node ->
                node instanceof Button button && t("apply to the server").equals(button.getText())
                && shown(button)).map(Button.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("nothing applies: " + texts()));
    }

    private static void apply() throws Exception {
        act(() -> input("wiring.account").setText("deploy"));
        check("it can be once the account's name is", !fx(() -> applying().isDisabled()));
        act(() -> applying().fire());
        Thread.sleep(1_200);
        shot(window, "15-at-work");
        waitFor("it is done", () -> texts().contains(t("go on")), 90_000);
        Thread.sleep(400);
        note(fx(WiringSteps::texts));
        note(fx(WiringSteps::rail).toString());
    }

    private static void itsDone() throws Exception {
        String ids = on("docker ps -aq --no-trunc | sort");
        apply();
        shot(window, "16-done");
        check("nothing went wrong", !fx(WiringSteps::texts).contains(t("nothing changed: everything was put back")));
        check("the server has the network, with who was drawn on it", members("back").contains("shop-api-1 shop-cache-1 shop-db-1"));
        check("the database left the other", !members("shop_default").contains("shop-db-1"));
        check("the api reaches it, the page does not", reaches("shop-api-1", "db", 5432) && !reaches("shop-web-1", "db", 5432));
        check("no container was made again", on("docker ps -aq --no-trunc | sort").equals(ids));
    }

    /** The map of the network has it as a place of its own, which leads back to the editor. */
    private static void theMapHasIt() throws Exception {
        press(root(window), t("go on"));
        waitFor("the editor reads the server again: nothing is only drawn any more", () -> work() != null && !work().draft().touched()
                && now().net("back") != null && !now().net("back").fresh(), 30_000);
        shot(window, "17-read-again");
        press(root(window), "‹ " + t("back"));
        waitFor("the map of the network has it apart", () -> drawn(root(window), "NetworkTree").contains("back"), 30_000);
        Thread.sleep(800);
        shot(window, "18-on-the-map");
        note(fx(() -> drawn(root(window), "NetworkTree")).toString());
        pressDrawn(root(window), "NetworkTree", "back");
        waitFor("its members are told", () -> texts().contains(t("change it")), 5_000);
        Thread.sleep(400);
        shot(window, "19-its-pane");
        press(root(window), t("change it"));
        waitFor("and it is changed from there", () -> work() != null && side().contains("back") && side().contains(t("take this network away")),
                30_000);
        shot(window, "20-from-the-map");
    }

    /** One more change, then all of it the other way round from the page that said it was done. */
    private static void itsPutBack() throws Exception {
        String before = on("for c in $(docker ps -a --format '{{.Names}}' | sort); do docker inspect -f '{{.Name}} {{range $n, $v := .NetworkSettings.Networks}}{{$n}} "
                + "{{end}}' $c; done; docker network ls --format '{{.Name}}' | sort");
        act(() -> work().pick(null));
        drag(() -> where("kuma", "kuma", "bridge"), () -> where(t("new open network"), null, null), null);
        press(root(window), t("see the new map"));
        waitFor("what will be done is there", () -> rail().contains(t("steps")), 15_000);
        apply();
        check("done", members("kuma-public").equals("kuma"));
        press(root(window), t("put it back as it was"));
        waitFor("it is shown the other way round before it is done", () -> rail().contains(t("{0} taken away", "kuma-public")), 30_000);
        Thread.sleep(400);
        shot(window, "21-the-other-way-round");
        apply();
        check("the server is as it was",
                before.equals(on("for c in $(docker ps -a --format '{{.Names}}' | sort); do docker inspect -f '{{.Name}} {{range $n, $v := "
                + ".NetworkSettings.Networks}}{{$n}} {{end}}' $c; done; docker network ls --format '{{.Name}}' | sort")));
    }
}
