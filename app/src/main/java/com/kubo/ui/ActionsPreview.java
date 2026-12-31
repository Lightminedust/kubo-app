package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ActionPreview.Scene;
import com.kubo.ui.ActionPreview.Verb;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.control.Label;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/** Draws what every kind of button says before it is clicked, on sheets in {@code build/previews}. */
public final class ActionsPreview {

    private ActionsPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        Platform.startup(() -> { });
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        Platform.runLater(() -> {
            try {
                sheet(output, "actions-apps", apps());
                sheet(output, "actions-docker", docker());
                sheet(output, "actions-services", services());
                sheet(output, "actions-kubernetes", kubernetes());
                sheet(output, "actions-files", files());
                cards(output);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static Map<String, Supplier<Scene>> apps() {
        IntFunction<String> processes = count -> count == 1 ? t("1 process") : t("{0} processes", count);
        Glyph.Kind sign = Glyph.Kind.TERMINAL;
        Map<String, Supplier<Scene>> all = new LinkedHashMap<>();
        all.put("restart, one", () -> Scene.of(Verb.RESTART, "shop-admin", sign).ports(List.of(3080)));
        all.put("restart, no port", () -> Scene.of(Verb.RESTART, "shop-mailer", sign));
        all.put("restart, four", () -> Scene.of(Verb.RESTART, "shop-api", sign).units(4, processes).ports(List.of(3000)));
        all.put("reload, one", () -> Scene.of(Verb.ROLL, "shop-api", sign).ports(List.of(3000)).called(t("reload")));
        all.put("reload, two", () -> Scene.of(Verb.ROLL, "shop-api", sign).units(2, processes).named(List.of("#0", "#1"))
                .called(t("reload")));
        all.put("reload, sixteen", () -> Scene.of(Verb.ROLL, "shop-api", sign).units(16, processes)
                .named(List.of("#0", "#1", "#2", "#3")).pace(2).called(t("reload")));
        all.put("stop, comes back", () -> Scene.of(Verb.STOP, "shop-api", sign).ports(List.of(3000)).back(true));
        all.put("stop, stays down", () -> Scene.of(Verb.STOP, "shop-mailer", sign).back(false));
        all.put("stop, not known", () -> Scene.of(Verb.STOP, "shop-admin", sign).ports(List.of(3080, 3081)));
        all.put("start, comes back", () -> Scene.of(Verb.START, "shop-old", sign).running(false).back(true));
        all.put("start, not with the server", () -> Scene.of(Verb.START, "shop-old", sign).running(false).back(false));
        all.put("delete, still saved", () -> Scene.of(Verb.REMOVE, "shop-old", sign).running(false).back(true)
                .deleting(List.of(t("its place in pm2"))).keeping(List.of(t("files"), t("logs"))));
        return all;
    }

    private static Map<String, Supplier<Scene>> docker() {
        IntFunction<String> containers = count -> count == 1 ? t("1 container") : t("{0} containers", count);
        Glyph.Kind sign = Glyph.Kind.BOX;
        Map<String, Supplier<Scene>> all = new LinkedHashMap<>();
        all.put("restart", () -> Scene.of(Verb.RESTART, "shop-web", sign).ports(List.of(8080, 8443, 9000)));
        all.put("stop", () -> Scene.of(Verb.STOP, "shop-web", sign).ports(List.of(8080)).back(false));
        all.put("start", () -> Scene.of(Verb.START, "shop-web", sign).running(false).back(false));
        all.put("delete", () -> Scene.of(Verb.REMOVE, "shop-web", sign).deleting(List.of(t("its log"), t("what it wrote inside")))
                .keeping(List.of(t("image"), t("{0} volumes", 2), t("1 folder"))));
        all.put("stack, restart", () -> Scene.of(Verb.RESTART, "shop", sign).units(4, containers).ports(List.of(8080)));
        all.put("stack, restart without compose", () -> Scene.of(Verb.RESTART_EACH, "shop", sign).units(3, containers)
                .named(List.of("web-1", "api-1", "notifications-worker-1")));
        all.put("stack, apply the file", () -> Scene.of(Verb.RECREATE, "shop", sign).units(2, containers)
                .called(t("apply the file")).deleting(List.of(t("their logs"), t("what they wrote inside")))
                .keeping(List.of(t("{0} volumes", 2), t("{0} folders", 3))));
        all.put("stack, update", () -> Scene.of(Verb.RECREATE, "shop", sign).units(3, containers).called(t("update"))
                .says(t("replaces and cuts only what has a newer image")));
        all.put("stack, take down", () -> Scene.of(Verb.REMOVE, "shop", sign).units(4, containers).called(t("take down"))
                .says(t("deleted, its file can start them again"))
                .deleting(List.of(t("their logs"), t("what they wrote inside"))).keeping(List.of(t("compose file"),
                        t("images"), t("{0} volumes", 2), t("{0} folders", 3))));
        return all;
    }

    private static Map<String, Supplier<Scene>> services() {
        Glyph.Kind sign = Glyph.Kind.PULSE;
        Map<String, Supplier<Scene>> all = new LinkedHashMap<>();
        all.put("restart", () -> Scene.of(Verb.RESTART, "nginx", Glyph.Kind.GLOBE));
        all.put("stop, on at boot", () -> Scene.of(Verb.STOP, "postgresql", sign).back(true));
        all.put("start, off at boot", () -> Scene.of(Verb.START, "redis-server", sign).running(false).back(false));
        all.put("turn on at boot", () -> Scene.of(Verb.BOOT_ON, "redis-server", sign));
        all.put("turn off at boot", () -> Scene.of(Verb.BOOT_OFF, "redis-server", sign));
        all.put("delete", () -> Scene.of(Verb.REMOVE, "shop-queue", sign).deleting(List.of(t("its service file"),
                t("its settings"))).keeping(List.of(t("the program it runs"))));
        all.put("send kill", () -> Scene.of(Verb.FORCE_OFF, "shop-queue", sign).back(true).called("kill"));
        all.put("machine, reboot", () -> Scene.of(Verb.REBOOT, "vm-web", Glyph.Kind.SERVER));
        all.put("machine, shut down", () -> Scene.of(Verb.SHUT_DOWN, "vm-web", Glyph.Kind.SERVER).back(true)
                .host(t("its host restarts")));
        all.put("machine, force off", () -> Scene.of(Verb.FORCE_OFF, "vm-web", Glyph.Kind.SERVER));
        all.put("machine, with its host", () -> Scene.of(Verb.BOOT_ON, "vm-web", Glyph.Kind.SERVER).running(false)
                .host(t("its host restarts")).says(t("nothing changes before its host restarts"))
                .called(t("start it with its host")));
        all.put("task, run now", () -> Scene.of(Verb.RUN_ONCE, "backup.sh", Glyph.Kind.CLOCK));
        return all;
    }

    private static Map<String, Supplier<Scene>> kubernetes() {
        IntFunction<String> copies = count -> count == 1 ? t("1 copy") : t("{0} copies", count);
        Glyph.Kind sign = Glyph.Kind.BOX;
        Map<String, Supplier<Scene>> all = new LinkedHashMap<>();
        all.put("deployment, restart", () -> Scene.of(Verb.ROLL, "shop-web", sign).units(3, copies).at("shop-web"));
        all.put("stateful set, restart", () -> Scene.of(Verb.RESTART_EACH, "shop-db", sign).units(3, copies)
                .named(List.of("pod 2", "pod 1", "pod 0")));
        all.put("more copies", () -> Scene.of(Verb.SCALE, "shop-web", sign).units(2, copies).to(5));
        all.put("fewer copies", () -> Scene.of(Verb.SCALE, "shop-web", sign).units(5, copies).to(2));
        all.put("none", () -> Scene.of(Verb.SCALE, "shop-web", sign).units(2, copies).to(0).called(t("stop it")));
        all.put("stateful set of nine", () -> Scene.of(Verb.RESTART_EACH, "shop-notifications-worker", sign).units(9, copies)
                .named(java.util.stream.IntStream.range(0, 9).mapToObj(i -> "pod " + (8 - i)).toList()));
        all.put("replace a pod", () -> Scene.of(Verb.RECREATE, "shop-web-7d9c5b-x2x", sign)
                .beside(t("{0} pods", 2)).called(com.kubo.i18n.Words.context("pod", "replace it")));
        all.put("empty a node", () -> Scene.of(Verb.RECREATE, "node-2", Glyph.Kind.SERVER)
                .units(6, count -> t("{0} pods", count)).called(t("empty it"))
                .says(t("start again on other nodes, cut meanwhile"))
                .deleting(List.of(t("their logs"), t("what they wrote inside"))));
        all.put("delete a pod", () -> Scene.of(Verb.REMOVE, "debug", sign)
                .says(t("deleted for good, nothing makes it again"))
                .deleting(List.of(t("its log"), t("what it wrote inside"))));
        return all;
    }

    private static Map<String, Supplier<Scene>> files() {
        Map<String, Supplier<Scene>> all = new LinkedHashMap<>();
        all.put("nginx, apply", () -> Scene.of(Verb.RELOAD, "nginx", Glyph.Kind.SERVER)
                .says(t("checked first, then read again, never cut")).called(t("apply")));
        all.put("systemd, apply", () -> Scene.of(Verb.RELOAD, "systemd", Glyph.Kind.SERVER).called(t("apply")));
        all.put("nginx, enable a site", () -> Scene.of(Verb.LINK, "shop.example.com", Glyph.Kind.SERVER));
        all.put("compose, what reads the file", () -> Scene.of(Verb.RECREATE, "compose.yaml", Glyph.Kind.PACKAGE)
                .called(t("restart")));
        return all;
    }

    private static void sheet(Path output, String name, Map<String, Supplier<Scene>> scenes) throws IOException {
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setVgap(14);
        grid.setPadding(new javafx.geometry.Insets(16));
        Worn.style(grid, "-fx-background-color: #15151d;");
        int index = 0;
        for (Map.Entry<String, Supplier<Scene>> one : scenes.entrySet()) {
            Label title = new Label(one.getKey());
            Worn.style(title, "-fx-text-fill: #6b6b80; -fx-font-family: Consolas; -fx-font-size: 10;");
            grid.add(new VBox(3, title, ActionPreview.framed(one.getValue().get())), index % 3, index / 3);
            index++;
        }
        write(grid, output, name);
    }

    /** In the cards that ask first, where their question says the name already. */
    private static void cards(Path output) throws IOException {
        List<ConfirmCard> cards = List.of(
                card(Glyph.Kind.TRASH, t("delete {0}?", "shop-web"), "", docker().get("delete").get()),
                card(Glyph.Kind.PULSE, t("stop {0}?", "postgresql"), t("needed by {0}", "shop-api"),
                        services().get("stop, on at boot").get()),
                card(Glyph.Kind.POWER, t("force {0} off?", "vm-web"), "", services().get("machine, force off").get()));
        GridPane grid = new GridPane();
        grid.setHgap(18);
        grid.setPadding(new javafx.geometry.Insets(16));
        Worn.style(grid, "-fx-background-color: #15151d;");
        for (int i = 0; i < cards.size(); i++) {
            grid.add(new StackPane(cards.get(i)), i, 0);
        }
        write(grid, output, "actions-cards");
    }

    private static ConfirmCard card(Glyph.Kind sign, String question, String more, Scene scene) {
        ConfirmCard card = new ConfirmCard(sign, question, more, null, scene.called(), true, done -> { }, () -> { });
        card.picture(ActionPreview.picture(scene));
        return card;
    }

    private static void write(Region root, Path output, String name) throws IOException {
        javafx.scene.Scene scene = new javafx.scene.Scene(Scenery.behind(root), Color.web("#15151d"));
        for (int pass = 0; pass < 3; pass++) {
            root.getScene().getRoot().applyCss();
            root.getScene().getRoot().layout();
        }
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }
}
