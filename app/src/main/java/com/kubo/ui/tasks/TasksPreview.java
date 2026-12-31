package com.kubo.ui.tasks;

import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.TasksReport;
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
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the tasks screen against sample servers to PNG files, without a connection.
 * Run it with: gradlew previewTasks [-Plang=en] [-Ponly=regex]
 *
 * <p>The samples are made of the same crontabs and the same answers as a server gives: see {@link TasksSample}.
 */
public final class TasksPreview {

    private static final int WIDE = 1365;
    private static final int TALL = 735;

    private TasksPreview() {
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
        TasksReport shop = TasksSample.shop();
        render(output, "tasks", shop, null, "", WIDE, TALL, null);
        render(output, "tasks-wide", shop, "database backup", FAILED, 1600, 900, null);
        render(output, "tasks-small", shop, "database backup", FAILED, 1000, 620, null);
        render(output, "tasks-log-unread", shop, "database backup", BACKUP, WIDE, TALL, scope -> scope.unreadForPreview(
                com.kubo.i18n.Words.t("the line to the server is cut, it is being opened again")));
        render(output, "tasks-past", shop, "database backup", null, WIDE, TALL, scope -> scope.writtenForPreview(4, BACKUP));
        render(output, "tasks-orders", shop, "orders to the books", EXPORT, WIDE, TALL, null);
        render(output, "tasks-stock", shop, "stock", STOCK, WIDE, TALL, null);
        render(output, "tasks-plain", shop, "curl shop.example.com", "", WIDE, TALL, null);
        render(output, "tasks-running", shop, "search index", INDEX, WIDE, TALL, null);
        render(output, "tasks-paused", shop, "photos to the cloud", "", WIDE, TALL, null);
        render(output, "tasks-reboot", shop, "warm the cache", "", WIDE, TALL, null);
        render(output, "tasks-unseen", shop, "weekly report", "", WIDE, TALL, null);
        render(output, "tasks-dot", shop, "vacuumdb", "", WIDE, TALL, null);
        render(output, "tasks-folder", shop, "cron.daily", "", WIDE, TALL, null);
        render(output, "tasks-timer", shop, "restic-backup", RESTIC, WIDE, TALL, null);
        render(output, "tasks-look", shop, "database backup", FAILED, WIDE, TALL, scope -> scope.lookForPreview(
                "/opt/shop/backup.sh"));
        render(output, "tasks-doing", shop, "database backup", FAILED, WIDE, TALL, scope -> scope.doingForPreview(
                Words.t("run now") + "  ·  database backup", null, true));
        render(output, "tasks-refused", shop, "database backup", FAILED, WIDE, TALL, scope -> scope.doingForPreview(null,
                "flock: cannot open lock file /tmp/cron-database-backup.lock: Permission denied", false));
        render(output, "tasks-root", TasksSample.closed(), null, null, WIDE, TALL, null);
        render(output, "tasks-stopped", TasksSample.stopped(), null, null, WIDE, TALL, null);
        render(output, "tasks-first", TasksSample.first(), null, null, WIDE, TALL, null);
        render(output, "tasks-bare", TasksSample.bare(), null, null, WIDE, TALL, null);
        render(output, "tasks-many", TasksSample.many(), null, null, WIDE, TALL, null);
        render(output, "tasks-found", TasksSample.many(), "sitemap", null, WIDE, TALL, scope -> scope.findForPreview("s"));
    }

    private static void cards(Path output) throws IOException {
        TasksReport shop = TasksSample.shop();
        CronSchedule night = CronSchedule.parse("0 1 * * *");
        render(output, "tasks-new-empty", shop, null, "", WIDE, TALL, scope -> scope.cardForPreview(null));
        render(output, "tasks-new", shop, null, "", WIDE, TALL, scope -> scope.cardForPreview(null).fillForPreview(
                "/opt/shop/reindex.sh", "search index", night, true, true));
        render(output, "tasks-new-says", shop, null, "", WIDE, TALL, scope -> typed(scope, shop, "/opt/shop/backup.sh"));
        render(output, "tasks-new-lost", shop, null, "", WIDE, TALL, scope -> typed(scope, shop, "node /srv/shop/digest.js"));
        render(output, "tasks-new-runs", shop, null, "", WIDE, TALL, scope -> typed(scope, shop, "/opt/shop/reindex.sh")
                .tryForPreview(new Trial.State(JournalEntry.lines(INDEX), false, -1, null, "")));
        render(output, "tasks-new-tried", shop, null, "", WIDE, TALL, scope -> typed(scope, shop, "/opt/shop/reindex.sh")
                .tryForPreview(new Trial.State(JournalEntry.lines(INDEX), true, 0, Duration.ofSeconds(640), "")));
        render(output, "tasks-new-failed", shop, null, "", WIDE, TALL, scope -> typed(scope, shop, "node /srv/shop/digest.js")
                .tryForPreview(new Trial.State(JournalEntry.lines("sh: 1: node: not found"), true, 127, Duration.ofMillis(12), "")));
        render(output, "tasks-change", shop, null, "", WIDE, TALL, scope -> scope.cardForPreview("orders to the books"));
        render(output, "tasks-hours", shop, "restic-backup", RESTIC, WIDE, TALL, scope -> scope.cardForPreview("restic-backup"));
        render(output, "tasks-keep", shop, "orders to the books", EXPORT, WIDE, TALL, TasksScope::keepForPreview);
        render(output, "tasks-delete", shop, "database backup", FAILED, WIDE, TALL, TasksScope::deleteForPreview);
        render(output, "tasks-see", shop, "weekly report", "", WIDE, TALL, TasksScope::folderForPreview);
        render(output, "tasks-log", shop, "stock", STOCK, WIDE, TALL, TasksScope::enlargeForPreview);
    }

    /** A new task while somebody writes it, once the server has answered. */
    private static TaskCard typed(TasksScope scope, TasksReport report, String command) {
        TaskCard card = scope.cardForPreview(null);
        card.fillForPreview(command, "", CronSchedule.parse("0 1 * * *"), true, false);
        card.found(TasksSample.typed(report, command));
        return card;
    }

    private static void small(Path output) throws IOException {
        TasksReport shop = TasksSample.shop();
        renderMini(output, "tasks-mini", shop, null, "", WIDE, TALL);
        renderMini(output, "tasks-mini-backup", shop, "database backup", FAILED, WIDE, TALL);
        renderMini(output, "tasks-mini-running", shop, "search index", INDEX, WIDE, TALL);
        renderMini(output, "tasks-mini-small", shop, "database backup", FAILED, 760, 600);
        renderMini(output, "tasks-mini-bare", TasksSample.bare(), null, "", WIDE, TALL);
        renderMini(output, "tasks-mini-many", TasksSample.many(), null, "", WIDE, TALL);
    }

    private static boolean wanted(String name) {
        return name.matches(System.getProperty("kubo.only", ".*"));
    }

    /** @param written what its last run wrote, null to leave it unread */
    private static void render(Path output, String name, TasksReport report, String chosen, String written, int width, int height,
                               Consumer<TasksScope> then) throws IOException {
        if (!wanted(name)) {
            return;
        }
        TasksScope scope = new TasksScope(null);
        Scene scene = new Scene(Scenery.behind(scope), width, height, Color.web("#050508"));
        scope.handsForPreview();
        scope.apply(report);
        if (chosen != null) {
            scope.chooseForPreview(chosen);
        }
        if (written != null) {
            scope.writtenForPreview(0, written);
        }
        if (then != null) {
            then.accept(scope);
        }
        settle(scope);
        write(scene, output, name);
        scope.shutdown();
    }

    /** The card other screens open, alone on the background it is put over. */
    private static void renderMini(Path output, String name, TasksReport report, String chosen, String written, int width,
                                   int height) throws IOException {
        if (!wanted(name)) {
            return;
        }
        TasksMini mini = new TasksMini(null, chosen, key -> { }, () -> { });
        StackPane back = new StackPane(mini);
        back.getStyleClass().add("scope-view");
        Scene scene = new Scene(Scenery.behind(back), width, height, Color.web("#050508"));
        mini.apply(report);
        mini.writtenForPreview(written);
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

    private static final String FAILED = String.join("\n",
            "pg_dump: error: connection to server on socket \"/var/run/postgresql/.s.PGSQL.5432\" failed: FATAL:  sorry, too many "
                    + "clients already");
    private static final String BACKUP = String.join("\n",
            "sending incremental file list",
            "shop-2026-12-20.sql.gz",
            "",
            "sent 733,812,004 bytes  received 35 bytes  5,682,957.51 bytes/sec",
            "total size is 10,270,031,872  speedup is 14.00");
    private static final String EXPORT = String.join("\n",
            "214 orders written to /srv/shop/exports/orders.csv",
            "{\"imported\":214,\"skipped\":0}");
    private static final String STOCK = String.join("\n",
            "reading the stock of 3 suppliers",
            "north: 1204 lines",
            "west: 388 lines",
            "warning: west sent 2 unknown references",
            "south: 97 lines",
            "stock updated in 8.4 s");
    private static final String INDEX = String.join("\n",
            "building the search index",
            "products 12000/48211",
            "products 24000/48211");
    private static final String RESTIC = String.join("\n",
            "using parent snapshot 6f1c2a90",
            "Files:          12 new,    84 changed, 91022 unmodified",
            "Added to the repository: 214.308 MiB (98.120 MiB stored)",
            "processed 91118 files, 48.220 GiB in 6:21",
            "snapshot 1b9e77c4 saved");
}
