package com.kubo.ui.wiring;

import com.kubo.i18n.Words;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.look.Worn;
import com.kubo.wiring.Draft;
import com.kubo.wiring.Plan;
import com.kubo.wiring.Plan.Step;
import com.kubo.wiring.Plan.What;
import com.kubo.wiring.Refusal;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringJob.Kind;
import com.kubo.wiring.WiringJob.Told;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javax.imageio.ImageIO;

/** Renders the editor of the networks over invented ones to PNG files, without a server. */
public final class WiringPreview {

    private static Path output;

    private WiringPreview() {
    }

    /** What somebody draws. */
    private interface Drawn {
        void on(Draft draft) throws Refusal;
    }

    public static void main(String[] args) throws Exception {
        output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Words.use("fr".equals(System.getProperty("kubo.language", "fr")) ? Words.Language.FRENCH : Words.Language.ENGLISH);
                map("map-shop", WiringSample::shop, draft -> { }, map -> { });
                map("map-few", WiringSample::few, draft -> { }, map -> { });
                map("map-plain", WiringSample::plain, draft -> { }, map -> { });
                map("map-crowd", WiringSample::crowd, draft -> { }, map -> { });
                map("map-crowd-2", WiringSample::crowd, draft -> { }, map -> map.scrollForPreview(540));
                map("map-crowd-3", WiringSample::crowd, draft -> { }, map -> map.scrollForPreview(1080));
                map("map-drawn", WiringSample::shop, WiringPreview::drawn, map -> { });
                map("map-pick", WiringSample::shop, draft -> { }, map -> map.pick(WiringPick.OfNode.of("api")));
                map("map-call", WiringSample::shop, draft -> { }, map -> map.pick(new WiringPick.OfCall("api", "db", 5432)));
                map("map-net", WiringSample::shop, draft -> { }, map -> map.pick(new WiringPick.OfNet("shop_back")));
                map("map-hold", WiringSample::shop, draft -> { }, map -> {
                    double[] to = map.spotForPreview("prometheus", null);
                    map.holdForPreview("api", null, 0, to[0] + 60, to[1] + 6);
                });
                work("work", WiringSample::shop, draft -> { }, work -> { });
                work("work-drawn", WiringSample::shop, WiringPreview::drawn, work -> { });
                work("work-gone", WiringSample::shop, draft -> {
                    draft.gather("private", true, List.of("api", "worker", "db", "cache"));
                    draft.drop("shop_back");
                }, work -> { });
                work("work-net", WiringSample::shop, WiringPreview::drawn, work -> work.pick(new WiringPick.OfNet("payments")));
                work("work-net-old", WiringSample::shop, draft -> { }, work -> work.pick(new WiringPick.OfNet("shop_back")));
                work("work-box", WiringSample::shop, draft -> { }, work -> work.pick(WiringPick.OfNode.of("api")));
                work("work-door", WiringSample::shop, draft -> { }, work -> work.pick(new WiringPick.OfNode("web", 443, "tcp", 443)));
                work("work-call", WiringSample::shop, draft -> { }, work -> work.pick(new WiringPick.OfCall("api", "db", 5432)));
                work("work-app", WiringSample::shop, draft -> { }, work -> work.pick(WiringPick.OfNode.of("postgres")));
                work("work-calls", WiringSample::crowd, draft -> { }, work -> work.pick(WiringPick.OfNode.of("api"), WiringSide.Part.CALLS));
                work("work-crowd", WiringSample::crowd, draft -> { }, work -> work.pick(new WiringPick.OfNet("edge")));
                work("work-zones", WiringSample::zoned, draft -> { }, work -> work.pick(WiringPick.OfNode.of("cockpit"), WiringSide.Part.LET));
                work("work-zones-net", WiringSample::zoned, WiringPreview::zones, work -> work.pick(new WiringPick.OfNet("payments"),
                        WiringSide.Part.LETS));
                work("work-zones-door", WiringSample::zoned, draft -> { }, work -> work.pick(WiringPick.OfNode.of("nginx")));
                work("work-small", 1072, 520, WiringSample::crowd, draft -> { }, work -> { });
                reviews();
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    /** A few changes of each kind. */
    private static void drawn(Draft draft) throws Refusal {
        Net net = draft.make("payments", true);
        draft.plug("api", net.name());
        draft.link("web", "grafana", 3000, "tcp", Draft.Tie.APART);
        draft.unplug("worker", "shop_back");
        Node adminer = draft.now().node("adminer");
        draft.open("adminer", adminer.doors().get(0), com.kubo.model.wiring.Door.Who.SERVER, List.of(), 0);
        draft.drop("old_default");
        draft.turn("metrics_default", true);
    }

    /** What only the firewall has to be told. */
    private static void zones(Draft draft) throws Refusal {
        draft.make("payments", true);
        draft.let("cockpit", draft.now().node("cockpit").doors().get(0), "payments", false);
        draft.let("cockpit", draft.now().node("cockpit").doors().get(0), "shop_front", false);
        draft.open("nginx", draft.now().node("nginx").doors().get(0), com.kubo.model.wiring.Door.Who.SOME, List.of("10.8.0.0/24"), 0);
    }

    private static final WiringMap.Hands HANDS = new WiringMap.Hands() {
        @Override
        public void pick(WiringPick pick) {
        }

        @Override
        public void make(boolean closed) {
        }

        @Override
        public void drop(WiringMap.Grip grip, WiringMap.Place place) {
        }

        @Override
        public void again(WiringItem item) {
        }

        @Override
        public void again(Net net) {
        }

        @Override
        public void root() {
        }
    };

    private static final WiringReview.Hands DOES = new WiringReview.Hands() {
        @Override
        public void back() {
        }

        @Override
        public String never() {
            return "";
        }

        @Override
        public void root() {
        }

        @Override
        public void apply() {
        }

        @Override
        public void stop() {
        }

        @Override
        public void on() {
        }

        @Override
        public void undo() {
        }
    };

    private static final List<Step> STEPS = List.of(
            new Step(What.FILE, "shop", "/srv/shop/compose.yaml", List.of("+      - payments", "-      - back", "+  payments:", "+    internal: true",
                    "+    name: payments")),
            new Step(What.MAKE, "payments", "10.201.0.0/24", List.of(
                    "docker network create --internal --subnet 10.201.0.0/24 payments")),
            new Step(What.MAKE, "web-grafana", "10.201.1.0/24", List.of(
                    "docker network create --internal --subnet 10.201.1.0/24 web-grafana")),
            new Step(What.TURN, "metrics_default", "closed", List.of("docker network rm metrics_default",
                    "docker network create --internal --subnet 172.19.0.0/16 metrics_default")),
            new Step(What.AGAIN, "adminer", "", List.of("docker stop adminer", "docker create --name adminer -p 127.0.0.1:8088:8080 adminer:4",
                    "docker start adminer")),
            new Step(What.PLUG, "api", "payments", List.of("docker network connect --alias api payments shop-api-1")),
            new Step(What.PLUG, "web", "web-grafana", List.of("docker network connect --alias web web-grafana shop-web-1")),
            new Step(What.PLUG, "grafana", "web-grafana", List.of("docker network connect --alias grafana web-grafana metrics-grafana-1")),
            new Step(What.UNPLUG, "worker", "shop_back", List.of("docker network disconnect shop_back shop-worker-1")),
            new Step(What.DROP, "old_default", "", List.of("docker network rm old_default")),
            new Step(What.KNOCK, "", "", List.of("web grafana:3000", "api db:5432")),
            new Step(What.LINE, "", "", List.of()));

    private static Told told(Kind kind, int number, String words) {
        return new Told(kind, number, null, words);
    }

    /** As far as this step, which is at work. */
    private static void until(WiringReview review, int step) {
        review.running(true);
        for (int i = 1; i <= step; i++) {
            review.told(told(Kind.STEP, i, ""));
            if (i < step) {
                review.told(told(Kind.OK, i, ""));
            }
        }
    }

    private static void reviews() throws IOException {
        review("review", true, Map.of(), Map.of(), review -> { });
        shot("review-zones", () -> {
            Draft draft = new Draft(WiringSample.zoned());
            try {
                zones(draft);
            } catch (Refusal refusal) {
                throw new IllegalStateException(refusal);
            }
            return new WiringReview(draft.was(), draft.now(), Plan.of(draft.was(), draft.now(), new Plan.Kit(com.kubo.model.docker.Yard.EMPTY,
                    Map.of(), Map.of(), Map.of(), "")), "deploy", true, DOES);
        }, review -> ((WiringReview) review).railForPreview().openForPreview(1), 1337, 600);
        review("review-open", true, Map.of("shop", new Plan.Gap(Plan.Why.FILE, "", null)), Map.of(), review -> {
            review.railForPreview().openForPreview(0);
            review.railForPreview().openForPreview(1);
            review.railForPreview().scrollForPreview(330);
        });
        review("review-root", false, Map.of(), Map.of(), review -> { });
        review("review-stop", true, Map.of(), Map.of("adminer", new Plan.Gap(Plan.Why.RECIPE, "", null)), review -> { });
        review("review-run", true, Map.of(), Map.of(), review -> until(review, 6));
        review("review-hold", true, Map.of(), Map.of(), review -> {
            until(review, 12);
            review.told(told(Kind.KNOCK, 1, "yes"));
            review.told(told(Kind.HOLD, 60, ""));
        });
        review("review-done", true, Map.of(), Map.of(), review -> {
            until(review, 12);
            review.told(told(Kind.KNOCK, 1, "yes"));
            review.told(told(Kind.KNOCK, 2, "no"));
            review.told(told(Kind.OK, 12, ""));
            review.over(End.OK);
        });
        review("review-weak", true, Map.of(), Map.of(), review -> {
            until(review, 5);
            review.told(told(Kind.WEAK, 0, ""));
            review.told(told(Kind.SAID, 0, "error: getaddrinfo ENOTFOUND db"));
            review.told(told(Kind.BACK, 5, ""));
            for (int i = 5; i > 0; i--) {
                review.told(told(Kind.UNDO, i, ""));
            }
            review.over(End.BACK);
        });
        review("review-back", true, Map.of(), Map.of(), review -> {
            until(review, 5);
            review.told(told(Kind.SAID, 0, "Error response from daemon: driver failed programming external connectivity on endpoint adminer: "
                    + "Bind for 127.0.0.1:8088 failed: port is already allocated"));
            review.told(told(Kind.BACK, 5, ""));
            for (int i = 5; i > 0; i--) {
                review.told(told(Kind.UNDO, i, ""));
            }
            review.over(End.BACK);
        });
    }

    private static void review(String name, boolean root, Map<String, Plan.Gap> loose, Map<String, Plan.Gap> stops, Consumer<WiringReview> then)
            throws IOException {
        shot(name, () -> {
            Draft draft = new Draft(WiringSample.shop());
            try {
                drawn(draft);
            } catch (Refusal refusal) {
                throw new IllegalStateException(refusal);
            }
            return new WiringReview(draft.was(), draft.now(), new Plan(STEPS, loose, stops, Map.of("shop", List.of("api", "cache", "db")),
                    stops.isEmpty() ? "true" : ""), "deploy", root, DOES);
        }, review -> then.accept((WiringReview) review), 1337, 600);
    }

    private static void map(String name, Supplier<Wiring> what, Drawn drawn, Consumer<WiringMap> then) throws IOException {
        shot(name, () -> {
            Draft draft = new Draft(what.get());
            try {
                drawn.on(draft);
            } catch (Refusal refusal) {
                throw new IllegalStateException(refusal);
            }
            WiringMap map = new WiringMap();
            map.setHands(HANDS);
            map.show(draft.was(), draft.now());
            return map;
        }, map -> then.accept((WiringMap) map), 880, 610);
    }

    private static void work(String name, Supplier<Wiring> what, Drawn drawn, Consumer<WiringWork> then) throws IOException {
        work(name, 1337, 600, what, drawn, then);
    }

    private static void work(String name, double wide, double high, Supplier<Wiring> what, Drawn drawn, Consumer<WiringWork> then)
            throws IOException {
        shot(name, () -> {
            Draft draft = new Draft(what.get());
            try {
                drawn.on(draft);
            } catch (Refusal refusal) {
                throw new IllegalStateException(refusal);
            }
            return new WiringWork(draft, any -> { }, () -> { }, () -> { });
        }, work -> then.accept((WiringWork) work), wide, high);
    }

    private static void shot(String name, Supplier<Region> what, Consumer<Region> then, double wide, double high) throws IOException {
        String only = System.getProperty("kubo.only", "");
        if (!only.isEmpty() && !name.matches(only)) {
            return;
        }
        Region made = what.get();
        StackPane root = new StackPane(made);
        Worn.style(root, "-fx-background-color: #0b0b11; -fx-padding: 14;");
        Scene scene = new Scene(Scenery.behind(root), wide, high, Color.web("#0b0b11"));
        turns(scene.getRoot());
        then.accept(made);
        turns(scene.getRoot());
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
    }

    /** What is put off to the next turn happens here, as it does in a window. */
    private static void turns(Parent root) {
        for (int i = 0; i < 4; i++) {
            root.applyCss();
            root.layout();
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
    }
}
