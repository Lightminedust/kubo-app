package com.kubo.ui.services;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.i18n.Words;
import com.kubo.model.services.Action;
import com.kubo.services.ServiceReading.Look;
import com.kubo.ui.Flow;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.services.ServicesSample.Server;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the services screen against sample servers to PNG files, without a connection.
 * Run it with: gradlew previewServices [-Plang=en] [-Ponly=regex]
 *
 * <p>The samples go through the same parsers as a real answer: see {@link ServicesSample}.
 */
public final class ServicesPreview {

    private static final int WIDE = 1365;
    private static final int TALL = 735;

    private ServicesPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        Words.use(System.getProperty("kubo.language", "fr").equals("en") ? Words.Language.ENGLISH : Words.Language.FRENCH);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                screens(output);
                faults(output);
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

    private static void screens(Path output) throws IOException {
        Server shop = ServicesSample.shop();
        render(output, "services", shop, null, WIDE, TALL, null);
        render(output, "services-api", shop, "shop-api", WIDE, TALL, null);
        render(output, "services-wide", shop, "shop-api", 1600, 900, null);
        render(output, "services-narrow", shop, "shop-api", 1040, 620, null);
        render(output, "services-nginx", shop, "nginx", WIDE, TALL, null);
        render(output, "services-queue", shop, "shop-queue", WIDE, TALL, null);
        render(output, "services-redis", shop, "redis-server", WIDE, TALL, null);
        render(output, "services-postgres", shop, "postgresql@16-main", WIDE, TALL, null);
        render(output, "services-docker", shop, "docker", WIDE, TALL, null);
        render(output, "services-falling", shop, "shop-feed", WIDE, TALL, null);
        render(output, "services-lost", shop, "shop-sync", WIDE, TALL, null);
        render(output, "services-stopped", shop, "docs", WIDE, TALL, null);
        render(output, "services-timer", shop, "shop-backup", WIDE, TALL, null);
        render(output, "services-ssh", shop, "ssh", WIDE, TALL, null);
        render(output, "services-once", shop, "wg-quick@wg0", WIDE, TALL, null);
        render(output, "services-masked", shop, "apache2", WIDE, TALL, null);
        render(output, "services-called", shop, "cups", WIDE, TALL, null);
        render(output, "services-elsewhere", shop, "open-vm-tools", WIDE, TALL, null);
        render(output, "services-reading", shop.unread(), "shop-api", WIDE, TALL, ServicesScope::readingForPreview);
        render(output, "services-unread", shop.unread(), "shop-api", WIDE, TALL, null);
        render(output, "services-working", shop, "shop-api", WIDE, TALL, scope -> scope.doingForPreview(Words.t("restart")
                + "  ·  shop-api", null, true));
        render(output, "services-failed", shop, "shop-api", WIDE, TALL, scope -> scope.doingForPreview(null,
                "Failed to restart shop-api.service: Unit postgresql.service is masked.", false));
        render(output, "services-refused", shop, "nginx", WIDE, TALL, scope -> scope.refusedForPreview(Action.RELOAD,
                "unknown directive \"proxy_pas\" in /etc/nginx/sites-enabled/shop.conf:14"));
        render(output, "services-found", shop, "shop-api", WIDE, TALL, scope -> scope.findForPreview("shop"));
        render(output, "services-found-none", shop, "shop-api", WIDE, TALL, scope -> scope.findForPreview("mongo"));
        render(output, "services-file", shop, "shop-api", WIDE, TALL, scope -> scope.log().showFile(true));
        render(output, "services-small", ServicesSample.small(), "photos", WIDE, TALL, null);
        render(output, "services-large", ServicesSample.large(), null, WIDE, TALL, null);
        render(output, "services-large-api", ServicesSample.large(), "shop-api", WIDE, TALL, null);
        render(output, "services-large-postgres", ServicesSample.large(), "postgresql@16-main", WIDE, TALL, null);
        render(output, "services-closed", ServicesSample.closed(), "shop-api", WIDE, TALL, null);
        render(output, "services-starting", ServicesSample.starting(), "postgresql@16-main", WIDE, TALL, null);
        render(output, "services-absent", ServicesSample.absent(), null, WIDE, TALL, null);
        render(output, "services-first", null, null, WIDE, TALL, ServicesScope::firstReadingForPreview);
        render(output, "services-not-read", null, null, WIDE, TALL, scope -> scope.failed(
                Words.t("the server did not answer")));
        render(output, "services-shell", shop, "shop-api", WIDE, TALL, scope -> scope.consoleForPreview(true, null));
        Instant now = Instant.now();
        render(output, "services-commands", shop, "shop-api", WIDE, TALL, scope -> scope.consoleForPreview(false, List.of(
                sent(now, "# read every service with systemctl show and ss", false, 482),
                sent(now, "# look at when the files of the services were written", false, 55),
                sent(now, "LC_ALL=C systemctl restart shop-api.service", true, 1240))));
    }

    private static CommandService.Logged sent(Instant now, String command, boolean root, long millis) {
        return new CommandService.Logged(new CommandEntry(now, command, root, 0, "", "", Duration.ofMillis(millis)),
                CommandService.Origin.SERVICES, false);
    }

    private static void faults(Path output) throws IOException {
        Server faults = ServicesSample.faults();
        for (String name : List.of("no-program", "no-interpreter", "windows-lines", "other-machine", "no-folder", "no-account",
                "before-it", "its-settings", "exit-code", "slow", "too-big", "signalled", "waits-for")) {
            render(output, "fault-" + name, faults, name, WIDE, TALL, null);
        }
    }

    private static void cards(Path output) throws IOException {
        Server shop = ServicesSample.shop();
        render(output, "services-boot", shop, "shop-api", WIDE, TALL, scope -> scope.bootForPreview(shop.boot()));
        render(output, "services-boot-large", ServicesSample.large(), "shop-api", WIDE, TALL, scope -> scope.bootForPreview(
                shop.boot()));
        render(output, "services-boot-unread", shop, "shop-api", WIDE, TALL, scope -> scope.bootForPreview(null));
        render(output, "services-journal", shop, "shop-api", WIDE, TALL, ServicesScope::enlargeForPreview);
        render(output, "services-new-empty", shop, "shop-api", WIDE, TALL, scope -> scope.newServiceForPreview("", ""));
        render(output, "services-new", shop, "shop-api", WIDE, TALL, scope -> scope.newServiceForPreview("/srv/shop/billing/server.py",
                "/srv/shop/billing"));
        render(output, "services-limits", shop, "shop-api", WIDE, TALL, scope -> scope.limitsForPreview("512M", "100%"));
        render(output, "services-limits-none", shop, "nginx", WIDE, TALL, scope -> scope.limitsForPreview(null, null));
        render(output, "services-settings", shop, "shop-api", WIDE, TALL, ServicesScope::settingsForPreview);
        render(output, "services-ask-restart", shop, "redis-server", WIDE, TALL, scope -> scope.askForPreview(Action.RESTART));
        render(output, "services-ask-stop", shop, "shop-api", WIDE, TALL, scope -> scope.askForPreview(Action.STOP));
        render(output, "services-refuse-stop", shop, "ssh", WIDE, TALL, scope -> scope.askForPreview(Action.STOP));
        render(output, "services-delete", shop, "shop-sync", WIDE, TALL, ServicesScope::removeForPreview);
    }

    /** @param server null for one that was not read yet */
    private static void render(Path output, String name, Server server, String chosen, int width, int height,
                               Consumer<ServicesScope> then) throws IOException {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        ServicesScope scope = new ServicesScope(null, null, null, null, null);
        Scene scene = new Scene(Scenery.behind(scope), width, height, Color.web("#050508"));
        if (server != null) {
            scope.allowForPreview();
            server.readings().forEach(report -> scope.apply(report, server.changes()));
            scope.walk(server.network());
            if (chosen != null) {
                scope.chooseForPreview(chosen);
            }
            String unit = scope.chosenForPreview();
            Look look = server.looks().get(unit);
            if (look != null) {
                scope.log().fillForPreview(server.journals().getOrDefault(unit, ""));
                scope.looked(look);
            }
        }
        if (then != null) {
            then.accept(scope);
        }
        settle(scope);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
        scope.shutdown();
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
}
