package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import com.kubo.tasks.TaskCommands;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the tasks screen against a sample server to PNG files, without a connection.
 * Run it with: gradlew previewTasks
 *
 * <p>The sample goes through the same readers as a real answer: crontabs as cron writes them, systemctl show as
 * systemd prints it, and cron's log lines as the journal keeps them. One backup stopped two nights ago.
 */
public final class TasksPreview {

    private static final ZoneOffset OFFSET = ZoneOffset.ofHours(1);
    private static final Instant NOW = LocalDateTime.parse("2026-11-17T14:32:00").toInstant(OFFSET);

    private TasksPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                TasksReport report = report();
                String backup = report.cron().get(0).key();
                render(output, "tasks", 1400, 860, report, scope -> {
                    scope.pickForPreview(backup);
                    scope.anatomyForPreview(backup, anatomy(report, backup, BACKUP_FACTS, BACKUP_SCRIPT,
                            "/opt/backup/run.sh"));
                });
                render(output, "tasks-timeline", 1400, 860, report, scope -> {
                    scope.pickForPreview(backup);
                    scope.timelineForPreview();
                });
                render(output, "tasks-peek", 1400, 860, report, scope -> {
                    scope.pickForPreview(backup);
                    scope.anatomyForPreview(backup, anatomy(report, backup, BACKUP_FACTS, BACKUP_SCRIPT,
                            "/opt/backup/run.sh"));
                    scope.previewForPreview("/opt/backup/run.sh", BACKUP_SCRIPT);
                });
                String prune = report.cron().get(1).key();
                render(output, "tasks-broken", 1400, 860, report, scope -> {
                    scope.pickForPreview(prune);
                    scope.anatomyForPreview(prune, anatomy(report, prune, "d 0 - /var/www/shop\n"
                            + "- 0 - /var/www/shop/artisan\n", null, null));
                });
                render(output, "tasks-timer-made", 1400, 860, report, scope -> {
                    scope.pickForPreview("timer:certs-renew.timer");
                    scope.anatomyForPreview("timer:certs-renew.timer", anatomy(report, "timer:certs-renew.timer",
                            "f 214 text /etc/systemd/system/certs-renew.timer\n"
                                    + "f 391 text /etc/systemd/system/certs-renew.service\n"
                                    + "f 2210 text /usr/local/bin/renew-certs\n"
                                    + "f 90122 text /var/log/certs-renew.log\n", CERTS_SCRIPT,
                            "/usr/local/bin/renew-certs"));
                });
                render(output, "tasks-week", 1400, 860, report, scope -> {
                    scope.spanForPreview(TasksBoard.Span.WEEK);
                    scope.pickForPreview(backup);
                });
                render(output, "tasks-timer", 1400, 860, report, scope -> {
                    scope.pickForPreview("timer:certs-renew.timer");
                    scope.journalForPreview(JOURNAL);
                });
                render(output, "tasks-run", 1400, 860, report, scope -> {
                    scope.pickForPreview(report.cron().get(1).key());
                    scope.outputForPreview(report.cron().get(1).key(), "Running scheduled command: app:prune-sessions\n"
                            + "  412 expired sessions removed\n  done in 0.84s");
                });
                render(output, "tasks-new", 1400, 860, report, scope -> scope.newTaskForPreview("rotate uploads",
                        "/opt/shop/bin/rotate-uploads.sh"));
                render(output, "tasks-new-weekdays", 1400, 860, report, scope -> scope.scheduleForPreview(
                        "30 3,15 * * 1-5"));
                render(output, "tasks-new-monthly", 1400, 860, report, scope -> scope.scheduleForPreview(
                        "0 4 1,15 * *"));
                render(output, "tasks-narrow", 1100, 720, report, scope -> scope.pickForPreview(backup));
                mini(output, report);
                render(output, "tasks-empty", 1100, 640, new TasksReport(NOW, OFFSET, "alex", List.of(), List.of(),
                        List.of(), List.of(), null, false, List.of(), List.of()), scope -> { });
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void render(Path output, String name, int width, int height, TasksReport report,
                               Consumer<TasksScope> then) throws IOException {
        TasksScope scope = new TasksScope(null);
        StackPane holder = new StackPane(scope);
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        holder.applyCss();
        holder.layout();
        scope.apply(report);
        then.accept(scope);
        holder.applyCss();
        holder.layout();
        scope.board().freezeForPreview(3);
        holder.applyCss();
        holder.layout();
        scope.board().freezeForPreview(3);
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        scope.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** The card other screens open over themselves, in the language it is read in. */
    private static void mini(Path output, TasksReport report) throws IOException {
        com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
        mini(output, "tasks-mini", report, 1365, 735);
        mini(output, "tasks-mini-small", report, 760, 600);
        com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.ENGLISH);
    }

    private static void mini(Path output, String name, TasksReport report, int width, int height) throws IOException {
        TasksMini card = new TasksMini(null, null, key -> { }, () -> { });
        StackPane holder = new StackPane(card);
        holder.setStyle("-fx-background-color: #050508;");
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        card.apply(report);
        holder.applyCss();
        holder.layout();
        card.freezeForPreview();
        holder.applyCss();
        holder.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** A task's anatomy as the screen gets it: planned, the paths seen, the script read, its paths seen. */
    private static com.kubo.model.tasks.Anatomy anatomy(TasksReport report, String key, String facts, String script,
                                                       String scriptPath) {
        com.kubo.model.tasks.Task task = com.kubo.model.tasks.Task.of(report).stream()
                .filter(one -> one.key().equals(key)).findFirst().orElseThrow();
        com.kubo.model.tasks.Anatomy plan = com.kubo.model.tasks.Anatomy.plan(task)
                .seen(TaskCommands.inspected(facts));
        if (script == null) {
            return plan;
        }
        List<com.kubo.model.tasks.Anatomy.Part> touched = com.kubo.model.tasks.Anatomy.touches(script, scriptPath,
                plan.workingDirectory());
        return plan.with(new com.kubo.model.tasks.Anatomy(touched).seen(TaskCommands.inspected(facts)).parts());
    }

    private static final String BACKUP_FACTS = """
            f 1843 text /opt/backup/run.sh
            f 482113 text /var/log/backup.log
            f 212 text /etc/backup.conf
            d 0 - /mnt/backup
            f 734003200 binary /mnt/backup/files.tgz
            d 0 - /mnt/backup/storage
            - 0 - /mnt/backup/old
            d 0 - /srv/shop/uploads
            d 0 - /etc/nginx
            d 0 - /var/www/shop/storage
            - 0 - /tmp/backup.lock
            """;

    private static final String BACKUP_SCRIPT = """
            #!/bin/bash
            # Nightly backup of the shop: the database, the uploads, the nginx settings.
            set -euo pipefail
            source /etc/backup.conf
            BACKUP_DIR=/mnt/backup
            LOG=/var/log/backup.log
            echo "start $(date)" >> "$LOG"
            pg_dump shop > "$BACKUP_DIR/db-$(date +%F).sql"
            tar czf "$BACKUP_DIR/files.tgz" /srv/shop/uploads /etc/nginx
            rsync -a /var/www/shop/storage/ "${BACKUP_DIR}/storage/"
            find /mnt/backup/old -mtime +14 -delete
            rm -f /tmp/backup.lock
            """;

    private static final String CERTS_SCRIPT = """
            #!/bin/sh
            for site in /etc/ssl/sites/*.conf; do
              /usr/local/bin/acme-renew --config "$site" --out /etc/ssl/private
            done
            systemctl reload nginx
            """;

    private static final String ALEX = """
            # nightly backup
            30 3 * * * /opt/backup/run.sh --full >> /var/log/backup.log 2>&1
            # prune sessions
            0 */4 * * * cd /var/www/shop && /usr/bin/php artisan app:prune-sessions
            */15 * * * * /usr/local/bin/heartbeat --quiet
            #kubo-off 0 6 * * 1 /opt/shop/bin/weekly-report.sh
            """;

    private static final String ROOT = """
            # logs to the archive disk
            15 2 * * * /usr/local/sbin/ship-logs
            @reboot /usr/local/sbin/warm-cache
            """;

    private static final String SYSTEM = """
            SHELL=/bin/sh
            PATH=/usr/local/sbin:/usr/local/bin:/sbin:/bin:/usr/sbin:/usr/bin
            17 *\t* * *\troot\tcd / && run-parts --report /etc/cron.hourly
            25 6\t* * *\troot\ttest -x /usr/sbin/anacron || { cd / && run-parts --report /etc/cron.daily; }
            47 6\t* * 7\troot\ttest -x /usr/sbin/anacron || { cd / && run-parts --report /etc/cron.weekly; }
            """;

    private static final String SHOW = """
            Id=certs-renew.timer
            Description=Renew the certificates
            Unit=certs-renew.service
            FragmentPath=/etc/systemd/system/certs-renew.timer
            NextElapseUSecRealtime=Wed 2026-11-18 04:00:00 CET
            LastTriggerUSec=Tue 2026-11-17 04:00:02 CET
            TimersCalendar={ OnCalendar=*-*-* 04:00:00 ; next_elapse=Wed 2026-11-18 04:00:00 CET }
            ActiveState=active
            UnitFileState=enabled

            Id=certs-renew.service
            FragmentPath=/etc/systemd/system/certs-renew.service
            StandardOutput=append:/var/log/certs-renew.log
            ActiveState=failed
            SubState=failed
            Result=exit-code
            ExecMainStatus=1
            ExecStart={ path=/usr/local/bin/renew-certs ; argv[]=/usr/local/bin/renew-certs --all ; ignore_errors=no }

            Id=logrotate.timer
            Description=Daily rotation of log files
            Unit=logrotate.service
            NextElapseUSecRealtime=Wed 2026-11-18 00:00:00 CET
            LastTriggerUSec=Tue 2026-11-17 00:00:01 CET
            TimersCalendar={ OnCalendar=*-*-* 00:00:00 ; next_elapse=Wed 2026-11-18 00:00:00 CET }
            ActiveState=active
            UnitFileState=enabled

            Id=logrotate.service
            ActiveState=inactive
            SubState=dead
            Result=success
            ExecMainStatus=0
            ExecStart={ path=/usr/sbin/logrotate ; argv[]=/usr/sbin/logrotate /etc/logrotate.conf ; ignore_errors=no }

            Id=apt-daily.timer
            Description=Daily apt download activities
            Unit=apt-daily.service
            NextElapseUSecRealtime=Tue 2026-11-17 18:41:12 CET
            LastTriggerUSec=Tue 2026-11-17 06:12:40 CET
            TimersCalendar={ OnCalendar=*-*-* 6,18:00 ; next_elapse=Tue 2026-11-17 18:41:12 CET }
            ActiveState=active
            UnitFileState=enabled

            Id=apt-daily.service
            ActiveState=inactive
            SubState=dead
            Result=success
            ExecMainStatus=0
            ExecStart={ path=/usr/lib/apt/apt.systemd.daily ; argv[]=/usr/lib/apt/apt.systemd.daily update ; ignore_errors=no }
            """;

    private static final String JOURNAL = """
            2026-11-17T04:00:02+0100 vps systemd[1]: Starting certs-renew.service - Renew the certificates...
            2026-11-17T04:00:03+0100 vps renew-certs[90112]: checking 3 certificates
            2026-11-17T04:00:04+0100 vps renew-certs[90112]: shop.example.com: renewal failed: connection refused by the CA
            2026-11-17T04:00:04+0100 vps systemd[1]: certs-renew.service: Main process exited, code=exited, status=1/FAILURE
            2026-11-17T04:00:04+0100 vps systemd[1]: certs-renew.service: Failed with result 'exit-code'.
            2026-11-17T04:00:04+0100 vps systemd[1]: Failed to start certs-renew.service - Renew the certificates.
            """;

    static TasksReport report() {
        CronSource alex = new CronSource(CronSource.Kind.USER, "alex", ALEX);
        CronSource root = new CronSource(CronSource.Kind.USER, "root", ROOT);
        CronSource system = new CronSource(CronSource.Kind.FILE, "/etc/crontab", SYSTEM);
        List<CronJob> cron = new ArrayList<>();
        for (CronSource source : List.of(alex, root, system)) {
            cron.addAll(TaskCommands.parseSource(source));
        }
        Map<String, Map<String, String>> shown = TaskCommands.parseShow(SHOW);
        List<TimerTask> timers = new ArrayList<>();
        for (String id : List.of("certs-renew.timer", "logrotate.timer", "apt-daily.timer")) {
            Map<String, String> timer = shown.get(id);
            timers.add(TaskCommands.timer(timer, shown.get(timer.get("Unit")), OFFSET));
        }
        // Six nights of cron's log. The backup stopped running two nights ago; everything else ran.
        List<CronRun> runs = new ArrayList<>();
        Instant from = NOW.minus(java.time.Duration.ofDays(6));
        for (CronJob job : cron) {
            CronSchedule schedule = job.parsedSchedule();
            if (job.off() || schedule == null || schedule.atReboot()) {
                continue;
            }
            for (Instant at : schedule.between(from, NOW, OFFSET, 2000)) {
                boolean stopped = job.command().startsWith("/opt/backup") && at.isAfter(NOW.minus(java.time.Duration.ofDays(2)));
                if (!stopped) {
                    runs.add(new CronRun(job.user(), job.command(), at.plusSeconds(1)));
                }
            }
        }
        Instant logFrom = runs.stream().map(CronRun::at).min(Instant::compareTo).orElse(null);
        List<String> periodic = List.of("hourly /etc/cron.hourly/fake-hwclock", "daily /etc/cron.daily/apt-compat",
                "daily /etc/cron.daily/dpkg", "daily /etc/cron.daily/logrotate", "daily /etc/cron.daily/man-db",
                "weekly /etc/cron.weekly/man-db");
        return new TasksReport(NOW, OFFSET, "alex", List.of(alex, root, system), cron, timers, runs, logFrom, false,
                periodic, List.of());
    }
}
