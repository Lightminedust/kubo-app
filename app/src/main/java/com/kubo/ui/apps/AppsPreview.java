package com.kubo.ui.apps;

import com.kubo.i18n.Words;
import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Launch.Sight;
import com.kubo.ui.Flow;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the apps screen against sample servers to PNG files, without a connection.
 * Run it with: gradlew previewApps [-Plang=en] [-Ponly=regex]
 *
 * <p>The samples go through the same parsers as a real answer: see {@link AppsSample}.
 */
public final class AppsPreview {

    private static final int WIDE = 1365;
    private static final int TALL = 735;

    private AppsPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        Words.use(System.getProperty("kubo.language", "fr").equals("en") ? Words.Language.ENGLISH : Words.Language.FRENCH);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                screens(output);
                cards(output);
                small(output);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void screens(Path output) throws IOException {
        AppsSample.Server shop = AppsSample.shop();
        render(output, "apps", shop, "pm2:shop-web", OUT, WIDE, TALL, null);
        render(output, "apps-wide", shop, "pm2:shop-api", OUT, 1600, 900, null);
        render(output, "apps-small", shop, "pm2:shop-api", OUT, 1000, 620, null);
        render(output, "apps-api", shop, "pm2:shop-api", OUT, WIDE, TALL, null);
        render(output, "apps-errors", shop, null, ERRORS, WIDE, TALL, null);
        render(output, "apps-memory", shop, "pm2:shop-mails", OUT, WIDE, TALL, null);
        render(output, "apps-unsaved", shop, "pm2:shop-sync", OUT, WIDE, TALL, null);
        render(output, "apps-stopped", shop, "pm2:docs", "", WIDE, TALL, null);
        render(output, "apps-supervisor", shop, "supervisor:shop-queue", OUT, WIDE, TALL, null);
        render(output, "apps-partly", AppsSample.partly(), null, ERRORS, WIDE, TALL, null);
        render(output, "apps-reading", shop.unread(), "pm2:shop-api", OUT, WIDE, TALL, AppsScope::readingForPreview);
        render(output, "apps-working", shop, "pm2:shop-api", OUT, WIDE, TALL, scope -> scope.doingForPreview(Words.t("restart")
                + "  ·  shop-api", null, true));
        render(output, "apps-failed", shop, "pm2:shop-api", OUT, WIDE, TALL, scope -> scope.doingForPreview(null,
                "[PM2][ERROR] Process or Namespace shop-api not found", false));
        render(output, "apps-log-unread", shop, "pm2:shop-api", OUT, WIDE, TALL, scope -> scope.logForPreview("!"
                + Words.t("the line to the server is cut, it is being opened again"), false));
        render(output, "apps-one", AppsSample.one(), "pm2:Shop", OUT, WIDE, TALL, null);
        render(output, "apps-fresh", AppsSample.fresh(), "pm2:shop-new", "", WIDE, TALL, null);
        render(output, "apps-fresh-mails", AppsSample.fresh(), "pm2:shop-mails", "", WIDE, TALL, null);
        render(output, "apps-named", AppsSample.named(), "pm2:Shop", OUT, WIDE, TALL, null);
        render(output, "apps-tunnel", AppsSample.tunnel(), "pm2:Shop", OUT, WIDE, TALL, null);
        render(output, "apps-home", AppsSample.home(), "pm2:photos", OUT, WIDE, TALL, null);
        render(output, "apps-names", AppsSample.names(), "pm2:shop-administration-api", OUT, WIDE, TALL, null);
        render(output, "apps-c16", AppsSample.cluster(16), "pm2:shop-web", OUT, WIDE, TALL, null);
        render(output, "apps-c32", AppsSample.cluster(32), "pm2:shop-web", OUT, WIDE, TALL, null);
        render(output, "apps-large", AppsSample.large(), null, ERRORS, WIDE, TALL, null);
        render(output, "apps-found", AppsSample.large(), "pm2:reports", OUT, WIDE, TALL, scope -> scope.findForPreview("repo"));
        render(output, "apps-auth", AppsSample.large(), "pm2:auth", OUT, WIDE, TALL, null);
        render(output, "apps-root", AppsSample.locked(), "pm2:shop-web", OUT, WIDE, TALL, null);
        render(output, "apps-root-open", AppsSample.locked(), "pm2:shop-admin", OUT, WIDE, TALL, null);
        render(output, "apps-empty", AppsSample.empty(), null, "", WIDE, TALL, null);
        render(output, "apps-idle", AppsSample.idle(), null, "", WIDE, TALL, null);
        render(output, "apps-restarted", AppsSample.restarted(), null, "", WIDE, TALL, null);
    }

    private static void cards(Path output) throws IOException {
        AppsSample.Server shop = AppsSample.shop();
        String folder = "/srv/shop/billing";
        String script = folder + "/server.js";
        render(output, "apps-new-empty", shop, "pm2:shop-web", OUT, WIDE, TALL,
                scope -> scope.newAppForPreview(false, "", "", 1, null));
        render(output, "apps-new", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.newAppForPreview(false, script,
                "3002", 2, new Launch(Sight.THERE, script, folder, "", List.of())));
        render(output, "apps-new-npm", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.newAppForPreview(true, folder,
                "3002", 4, new Launch(Sight.THERE, script, folder, "node server.js", List.of())));
        render(output, "apps-new-npm-one", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.newAppForPreview(true,
                folder, "3002", 4, new Launch(Sight.THERE, "", folder, "next start", List.of())));
        render(output, "apps-new-taken", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.newAppForPreview(false,
                folder + "/server.py", "4000", 4, new Launch(Sight.THERE, "", folder, "", List.of())));
        render(output, "apps-new-absent", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.newAppForPreview(false,
                folder + "/serveur.js", "3002", 1, Launch.of(Sight.ABSENT)));
        render(output, "apps-new-two", AppsSample.one(), "pm2:Shop", OUT, WIDE, TALL, scope -> scope.newAppForPreview(false,
                script, "3002", 2, new Launch(Sight.THERE, script, folder, "", List.of())));
        render(output, "apps-new-smallest", AppsSample.smallest(), "pm2:Shop", OUT, WIDE, TALL, scope -> scope
                .newAppForPreview(false, script, "3002", 2, new Launch(Sight.THERE, script, folder, "", List.of())));
        render(output, "apps-workers", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.workersForPreview(6));
        render(output, "apps-workers-less", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.workersForPreview(2));
        render(output, "apps-workers-more", shop, "pm2:shop-web", OUT, WIDE, TALL, scope -> scope.workersForPreview(12));
        render(output, "apps-workers-32", AppsSample.cluster(32), "pm2:shop-web", OUT, WIDE, TALL, scope -> scope
                .workersForPreview(28));
        render(output, "apps-workers-two", AppsSample.locked(), "pm2:shop-web", OUT, WIDE, TALL, scope -> scope
                .workersForPreview(3));
        render(output, "apps-delete", shop, "pm2:shop-web", OUT, WIDE, TALL, AppsScope::deleteForPreview);
        render(output, "apps-log", shop, "pm2:shop-web", OUT, WIDE, TALL, AppsScope::enlargeForPreview);
    }

    private static void small(Path output) throws IOException {
        AppsSample.Server shop = AppsSample.shop();
        renderMini(output, "apps-mini", shop, "pm2:shop-web", null, WIDE, TALL);
        renderMini(output, "apps-mini-one", AppsSample.one(), "pm2:Shop", null, WIDE, TALL);
        renderMini(output, "apps-mini-fresh", AppsSample.fresh(), "pm2:shop-new", null, WIDE, TALL);
        renderMini(output, "apps-mini-named", AppsSample.named(), "pm2:Shop", null, WIDE, TALL);
        renderMini(output, "apps-mini-home", AppsSample.home(), "pm2:photos", null, WIDE, TALL);
        renderMini(output, "apps-mini-names", AppsSample.names(), "pm2:shop-administration-api", null, WIDE, TALL);
        renderMini(output, "apps-mini-root", AppsSample.locked(), "pm2:shop-web", null, WIDE, TALL);
        renderMini(output, "apps-mini-log", shop, "pm2:shop-worker", ERRORS, WIDE, TALL);
        renderMini(output, "apps-mini-small", shop, "pm2:shop-web", null, 760, 600);
        renderMini(output, "apps-mini-large", AppsSample.large(), "pm2:auth", null, WIDE, TALL);
    }

    private static boolean wanted(String name) {
        return name.matches(System.getProperty("kubo.only", ".*"));
    }

    private static void render(Path output, String name, AppsSample.Server server, String chosen, String log, int width,
                               int height, Consumer<AppsScope> then) throws IOException {
        if (!wanted(name)) {
            return;
        }
        AppsScope scope = new AppsScope(null, "nell");
        Scene scene = new Scene(Scenery.behind(scope), width, height, Color.web("#050508"));
        scope.handsForPreview();
        AppsSample.past(scope.history(), server.report());
        scope.apply(server.report());
        scope.hear(server.lives());
        scope.walk(server.network());
        if (chosen != null) {
            scope.chooseForPreview(chosen);
        }
        scope.logForPreview(log, log.equals(ERRORS));
        if (then != null) {
            then.accept(scope);
        }
        settle(scope);
        write(scene, output, name);
        scope.shutdown();
    }

    /** The card other screens open, alone on the background it is put over. */
    private static void renderMini(Path output, String name, AppsSample.Server server, String chosen, String log, int width,
                                   int height) throws IOException {
        if (!wanted(name)) {
            return;
        }
        AppsMini mini = new AppsMini(null, null, chosen, key -> { }, () -> { });
        StackPane back = new StackPane(mini);
        back.getStyleClass().add("scope-view");
        Scene scene = new Scene(Scenery.behind(back), width, height, Color.web("#050508"));
        AppsSample.past(mini.history(), server.report());
        mini.apply(server.report());
        mini.hear(server.lives());
        mini.walk(server.network());
        if (log != null) {
            mini.logForPreview(log, true);
        }
        settle(back);
        write(scene, output, name);
    }

    /** What is put off to the next turn happens here, as it does in a window. */
    private static void settle(Parent root) {
        for (int i = 0; i < 4; i++) {
            root.getScene().getRoot().applyCss();
            root.getScene().getRoot().layout();
            freeze(root);
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
    }

    private static void write(Scene scene, Path output, String name) throws IOException {
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static void freeze(Parent parent) {
        for (Node node : parent.getChildrenUnmodifiable()) {
            if (node instanceof Flow flow) {
                flow.freeze(2.4);
            } else if (node instanceof ScrollPane scroll && scroll.getContent() instanceof Parent inside) {
                freeze(inside);
            } else if (node instanceof Parent inside) {
                freeze(inside);
            }
        }
    }

    private static final String OUT = String.join("\n",
            "2026-11-12T09:58:01: listening on 127.0.0.1:3000 (worker 0)",
            "2026-11-12T09:58:01: listening on 127.0.0.1:3000 (worker 1)",
            "2026-11-12T09:59:12: GET /api/health 200 3ms",
            "2026-11-12T09:59:40: warn: slow query on orders.find 812ms",
            "2026-11-12T10:00:02: GET / 200 18ms",
            "2026-11-12T10:00:05: POST /api/orders 201 44ms",
            "2026-11-12T10:00:09: cache warmed, 1204 keys");

    private static final String ERRORS = String.join("\n",
            "2026-11-12T09:41:03: Error: connect ECONNREFUSED 127.0.0.1:6380",
            "    at TCPConnectWrap.afterConnect [as oncomplete] (node:net:1595:16)",
            "2026-11-12T09:41:04: Error: connect ECONNREFUSED 127.0.0.1:6380",
            "2026-11-12T09:41:05: Error: connect ECONNREFUSED 127.0.0.1:6380",
            "    at TCPConnectWrap.afterConnect [as oncomplete] (node:net:1595:16)");
}
