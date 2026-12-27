package com.kubo.ui.docker;

import com.kubo.KuboApp;
import com.kubo.i18n.Words;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javax.imageio.ImageIO;

/** Renders the workshop of a stack and of a container over invented files to PNG files, without a server. */
public final class BenchPreview {

    private static Path output;

    private BenchPreview() {
    }

    public static void main(String[] args) throws Exception {
        output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Words.use("fr".equals(System.getProperty("kubo.language", "fr")) ? Words.Language.FRENCH : Words.Language.ENGLISH);
                map("map-shop", BenchSample::shop);
                map("map-crowd", BenchSample::crowd);
                map("map-few", BenchSample::few);
                map("map-seven", BenchSample::seven);
                map("map-24", () -> BenchSample.home(24));
                map("map-40", () -> BenchSample.home(40));
                bench("bench-seven", BenchSample::seven, bench -> { });
                bench("bench-seven-check", BenchSample::seven, bench -> bench.open("mongo", BenchHands.Part.CHECK, null));
                bench("bench-seven-runs", BenchSample::seven, bench -> bench.open("site", BenchHands.Part.RUNS, null));
                box("box-api", BenchSample::shop, "api");
                box("box-db", BenchSample::shop, "db");
                box("box-web", BenchSample::shop, "web");
                box("box-worker", BenchSample::shop, "worker");
                box("box-notes", BenchSample::few, "notes");
                bench("bench-shop", BenchSample::shop, bench -> { });
                bench("bench-few", BenchSample::few, bench -> { });
                for (String id : java.util.List.of("minio", "postgres", "nextcloud")) {
                    add("add-" + id, id);
                }
                bench("bench-flaws", BenchSample::shop, bench -> bench.stack(BenchHands.Part.FLAWS, null));
                bench("bench-env", BenchSample::shop, bench -> bench.stack(BenchHands.Part.ENV, null));
                bench("bench-nets", BenchSample::shop, bench -> bench.stack(BenchHands.Part.NETS, "back"));
                bench("bench-text", BenchSample::shop, bench -> later(() -> bench.textForPreview(0, "restart:", false)));
                bench("bench-text-key", BenchSample::shop, bench -> later(() -> {
                    bench.change("", pens -> { });
                    String text = bench.draft().text(0);
                    int at = text.indexOf("\n", text.indexOf("    image:"));
                    bench.draft().text(0, text.substring(0, at) + "\n    lo" + text.substring(at));
                    bench.textForPreview(0, "\n    lo", true);
                }));
                for (BenchHands.Part part : BenchTold.OF_ONE) {
                    bench("bench-api-" + part.name().toLowerCase(java.util.Locale.ROOT), BenchSample::shop, bench -> bench.open("api", part, null));
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void map(String name, Supplier<Board> board) throws IOException {
        shot(name, () -> {
            BenchMap map = new BenchMap();
            map.setHands(HANDS);
            map.show(board.get(), "");
            return map;
        }, 880, 610);
    }

    private static void box(String name, Supplier<Board> board, String service) throws IOException {
        shot(name, () -> {
            BoxMap map = new BoxMap();
            map.setHands(HANDS, () -> { });
            map.show(board.get(), service, new double[]{});
            return map;
        }, 880, 610);
    }

    private static void bench(String name, Supplier<Board> board, java.util.function.Consumer<Bench> set) throws IOException {
        shot(name, () -> {
            Bench bench = made(board.get());
            set.accept(bench);
            return bench;
        }, 1337, 640);
    }

    private static void add(String name, String id) throws IOException {
        shot(name, () -> {
            AddSheet sheet = new AddSheet(made(BenchSample.shop()), (image, got, missed) -> { }, () -> { });
            sheet.pickForPreview(id, id.equals("postgres") ? java.util.List.of("api", "worker") : java.util.List.of("api"));
            return new StackPane(sheet);
        }, 1000, 560);
    }

    /** What needs the page to be in a window first. */
    private static void later(Runnable act) {
        Platform.runLater(() -> Platform.runLater(act));
    }

    private static Bench made(Board its) {
        return new Bench(new Bench.Host() {
                @Override
                public com.kubo.model.docker.Yard yard() {
                    return its.yard();
                }

                @Override
                public java.util.Map<String, String> newer(com.kubo.docker.Draft draft) {
                    return its.newer();
                }

                @Override
                public double[] busy(String service) {
                    return new double[]{};
                }

                @Override
                public void tags(String image, java.util.function.Consumer<java.util.List<String>> got, java.util.function.Consumer<String> missed) {
                    got.accept(java.util.List.of("1.6", "1.5", "1.4"));
                }

                @Override
                public void add(Bench bench) {
                }

                @Override
                public void versions(String image, java.util.function.Consumer<java.util.List<String>> got,
                        java.util.function.Consumer<String> missed) {
                    got.accept(java.util.List.of("1.6", "1.5", "1.4"));
                }

                @Override
                public boolean around() {
                    return true;
                }

                @Override
                public String outside() {
                    return Words.t("all the containers");
                }

                @Override
                public String verb() {
                    return Words.t("apply");
                }

                @Override
                public void apply(Bench bench) {
                }

                @Override
                public void out() {
                }
            }, its.name(), its.draft());
    }

    private static final BenchHands HANDS = new BenchHands() {
        @Override
        public void open(String service, Part part, Object which) {
        }

        @Override
        public void stack(Part part, Object which) {
        }

        @Override
        public void add() {
        }

        @Override
        public void text() {
        }

        @Override
        public void cure(com.kubo.docker.ComposeCheck.Flaw flaw) {
        }
    };

    private static void shot(String name, Supplier<Region> what, double wide, double high) throws IOException {
        String only = System.getProperty("kubo.only", "");
        if (!only.isEmpty() && !name.matches(only)) {
            return;
        }
        StackPane root = new StackPane(what.get());
        root.setStyle("-fx-background-color: #0b0b11; -fx-padding: 14;");
        Scene scene = new Scene(root, wide, high, Color.web("#0b0b11"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        // What is put off to the next turn happens here, as it does in a window.
        for (int i = 0; i < 4; i++) {
            root.applyCss();
            root.layout();
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
    }
}
