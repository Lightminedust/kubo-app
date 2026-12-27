package com.kubo.ui.databases;

import com.kubo.databases.Held;
import com.kubo.KuboApp;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Tile;
import com.kubo.ui.drawn.Pair;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javax.imageio.ImageIO;

/** Pictures of the databases with made up ones, without a server. */
public final class DataPreview {

    private static final Pattern ONLY = Pattern.compile(System.getProperty("kubo.only", ".*"));

    private DataPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                pictures(output);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) {
            failure.get().printStackTrace();
            System.exit(1);
        }
        System.exit(0);
    }

    private static void pictures(Path output) throws Exception {
        snap(output, "home", () -> home(DataSample.shop()), 1365, 732);
        snap(output, "home-busy", () -> home(DataSample.busy()), 1365, 732);
        snap(output, "home-named", () -> home(DataSample.named()), 1365, 732);
        snap(output, "home-waiting", () -> waited(home(DataSample.shop())), 1365, 732);
        snap(output, "home-none", () -> home(DataSample.data("shop-1", java.util.List.of(), java.util.List.of(), false)), 1365, 732);
        snap(output, "stick", () -> redis(com.kubo.ui.databases.redis.RedisSample.stick(DataSample.shop().here().get(1), DataSample.families(),
                DataSample.NOW)), 1365, 732);
        snap(output, "stick-big", () -> redis(com.kubo.ui.databases.redis.RedisSample.stick(DataSample.busy().here().get(9),
                DataSample.families().subList(0, 3),
                DataSample.NOW)), 1365, 732);
        for (String which : java.util.List.of("people", "stars", "shop", "sixty")) {
            for (int wide : new int[]{1365, 1920}) {
                snap(output, "links-" + which + (wide == 1365 ? "" : "-wide"), () -> links(which), wide, wide == 1365 ? 732 : 1040);
            }
            snap(output, "links-" + which + "-tall", () -> links(which), 1365, 2300);
        }
        snap(output, "links-lit", () -> pointed(links("people"), "stores"), 1365, 732);
        snap(output, "links-lit-sixty", () -> pointed(links("sixty"), "suppliers"), 1365, 732);
        making(output);
    }

    /** With the pointer on one of them. */
    private static Parent pointed(Parent frame, String name) {
        frame.setUserData(name);
        return frame;
    }

    /** What leads from one table to another, or from one collection to another. */
    private static Parent links(String which) {
        ScreenFrame frame = new ScreenFrame(com.kubo.i18n.Words.t("databases"));
        java.util.List<Held> here = DataSample.shop().here();
        java.util.function.Function<com.kubo.databases.Store.Kind, Held> of = kind -> here.stream().filter(one -> one.store().kind() == kind)
                .findFirst().orElse(here.get(0));
        javafx.scene.Node map = which.equals("people") ? com.kubo.ui.databases.mongo.MongoSample.map(of.apply(com.kubo.databases.Store.Kind.MONGO))
                : com.kubo.ui.databases.sql.SchemeSample.map(of.apply(com.kubo.databases.Store.Kind.POSTGRES), which.equals("stars")
                ? com.kubo.ui.databases.sql.SchemeSample.stars() : which.equals("shop") ? com.kubo.ui.databases.sql.SchemeSample.shop()
                : com.kubo.ui.databases.sql.SchemeSample.sixty());
        frame.setBody(new Pair(new Tile(com.kubo.i18n.Words.t("tables"), map).accent("tile-violet"),
                new Tile(com.kubo.i18n.Words.t("right now"), new javafx.scene.layout.Pane()).accent("tile-green")));
        return frame;
    }

    private static void making(Path output) throws Exception {
        for (String which : java.util.List.of("postgres", "project", "wrong", "mongo", "redis", "done")) {
            snap(output, "make-" + which, () -> com.kubo.ui.databases.make.MakeSample.page(which, 8L << 30), 1365, 732);
        }
        for (String which : java.util.List.of("project", "redis")) {
            snap(output, "make-tall-" + which, () -> com.kubo.ui.databases.make.MakeSample.page(which, 8L << 30), 1365, 1080);
        }
    }

    private static Parent redis(javafx.scene.Node[] both) {
        ScreenFrame frame = new ScreenFrame(com.kubo.i18n.Words.t("databases"));
        frame.setBody(new Pair(new Tile(com.kubo.i18n.Words.t("cache"), both[0]).accent("tile-violet"), new Tile(com.kubo.i18n.Words.t("right now"), both[1]).accent("tile-green")));
        return frame;
    }

    /** What is over it while what was clicked is on its way. */
    private static Parent waited(Parent home) {
        com.kubo.ui.Waiting waiting = new com.kubo.ui.Waiting();
        ScreenFrame frame = (ScreenFrame) home;
        frame.setBody(new javafx.scene.layout.StackPane(frame.lookup(".people-tiles"), waiting));
        waiting.over(com.kubo.i18n.Words.t("opening"), com.kubo.i18n.Words.t("new database"), () -> { });
        waiting.settleForPreview();
        return frame;
    }

    private static Parent home(Data data) {
        DataMap map = new DataMap();
        DataNow now = new DataNow();
        map.show(data);
        now.show(data);
        ScreenFrame frame = new ScreenFrame(com.kubo.i18n.Words.t("databases"));
        frame.setBody(new Pair(new Tile(com.kubo.i18n.Words.t("map"), map).accent("tile-amber"), new Tile(com.kubo.i18n.Words.t("right now"), now).accent("tile-green")));
        return frame;
    }

    static void snap(Path output, String name, Supplier<Parent> made, double width, double height) throws Exception {
        if (!ONLY.matcher(name).find()) {
            return;
        }
        Parent root = made.get();
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
        if (root.getUserData() instanceof String its && root.lookup(".tiles-map") instanceof com.kubo.ui.databases.sql.TiedMap map) {
            map.lookForPreview(its);
        }
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
    }
}
