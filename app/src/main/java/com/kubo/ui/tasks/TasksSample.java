package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronRun;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Doing.Fact;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Findings.Alive;
import com.kubo.model.tasks.Findings.On;
import com.kubo.model.tasks.Findings.Sight;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Need;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TasksReport.Daemon;
import com.kubo.model.tasks.TasksReport.Folder;
import com.kubo.model.tasks.TasksReport.Host;
import com.kubo.model.tasks.TasksReport.Script;
import com.kubo.model.tasks.TimerTask;
import com.kubo.tasks.Crontab;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** The scheduled tasks of an invented shop, for the previews and the tests: some that go well, and one of each trouble. */
final class TasksSample {

    static final ZoneId ZONE = ZoneId.of("Europe/Paris");
    static final Instant NOW = at(24, 9, 41).plusSeconds(12);

    private static final Host HOST = new Host(Daemon.RUNNING, true, true, false, "/usr/bin:/bin",
            Map.of("root", "/root", "deploy", "/home/deploy", "postgres", "/var/lib/postgresql"));

    private static final String BACKUP = """
            #!/bin/bash
            set -euo pipefail
            day=$(date +%F)
            docker exec shop-db pg_dump -U shop shop | gzip > /srv/backup/shop-$day.sql.gz
            rsync -a /srv/backup/ backup@nas.example.com:/volume1/shop/
            find /srv/backup -name 'shop-*.sql.gz' -mtime +14 -delete
            """;
    private static final String EXPORT = """
            #!/bin/bash
            cd /srv/shop
            php artisan orders:export --yesterday > /srv/shop/exports/orders.csv
            curl -fsS -F file=@/srv/shop/exports/orders.csv https://books.example.com/import
            """;
    private static final String REPORT = """
            #!/usr/bin/env bash
            node /opt/shop/report.js | mail -s "The week" team@example.com
            """;
    private static final String INDEX = """
            #!/bin/bash
            cd /srv/shop
            php artisan search:build
            docker restart shop-search
            """;
    private static final String WARM = """
            #!/bin/bash
            sleep 20
            systemctl restart varnish
            curl -s https://shop.example.com/
            """;

    private TasksSample() {
    }

    static Instant at(int day, int hour, int minute) {
        return ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, ZONE).toInstant();
    }

    // Servers

    /** Ten or so tasks, three of them with something wrong. */
    static TasksReport shop() {
        return shop(HOST, false);
    }

    /** The same server seen by an account that may not read what cron logs. */
    static TasksReport closed() {
        return shop(HOST, true);
    }

    /** The same, its cron stopped. */
    static TasksReport stopped() {
        return shop(new Host(Daemon.STOPPED, true, true, false, HOST.path(), HOST.homes()), false);
    }

    /** The same, as it is on screen before the server has said how they went. */
    static TasksReport first() {
        TasksReport all = shop();
        return all.with(Findings.NONE);
    }

    /** A server nobody has given anything to do. */
    static TasksReport bare() {
        CronSource system = new CronSource(CronSource.Kind.FILE, "/etc/crontab", CRONTAB, "644", "root", true, true,
                at(1, 10, 0));
        List<CronSource> sources = List.of(new CronSource(CronSource.Kind.USER, "deploy", ""), system);
        Book book = new Book();
        book.logged(system, 21, "");
        return report(HOST, sources, List.of(timer("apt-daily", "*-*-* 06,18:00:00", "/usr/lib/apt/apt.systemd.daily", true),
                timer("logrotate", "*-*-* 00:00:00", "/usr/sbin/logrotate /etc/logrotate.conf", true)), folders(false),
                book.findings(false));
    }

    private static final String CRONTAB = """
            SHELL=/bin/sh
            17 *\t* * *\troot\tcd / && run-parts --report /etc/cron.hourly
            25 6\t* * *\troot\ttest -x /usr/sbin/anacron || { cd / && run-parts --report /etc/cron.daily; }
            47 6\t* * 7\troot\ttest -x /usr/sbin/anacron || { cd / && run-parts --report /etc/cron.weekly; }
            """;

    private static TasksReport shop(Host host, boolean closed) {
        String deploy = "# database backup\n30 2 * * * " + Kept.wrap("cron-database-backup", "/opt/shop/backup.sh") + "\n\n"
                + "# orders to the books\n0 7 * * 1-5 /opt/shop/export-orders.sh >> /var/log/shop/export.log 2>&1\n\n"
                + "# stock\n*/15 * * * * " + Kept.wrap("cron-stock", "cd /srv/shop && php artisan stock:sync") + "\n\n"
                + "*/5 * * * * curl -fsS https://shop.example.com/cron/clean > /dev/null 2>&1\n\n"
                + "# search index\n0 */6 * * * " + Kept.wrap("cron-search-index", "/opt/shop/reindex.sh") + "\n\n"
                + "# photos to the cloud\n#kubo-off 0 4 * * 0 rclone sync /srv/shop/photos cloud:photos\n\n"
                + "# warm the cache\n@reboot /opt/shop/warm-cache.sh\n";
        String root = "# weekly report\n0 8 * * 1 /opt/shop/report.sh\n\n"
                + "15 3 * * * tar czf /srv/backup/site-$(date +\\%F).tar.gz /srv/www && find /srv/backup -name \"site-*.tar.gz\""
                + " -mtime +30 -delete\n";
        CronSource mine = new CronSource(CronSource.Kind.USER, "deploy", deploy, "", "", true, false, at(2, 18, 0));
        CronSource theirs = new CronSource(CronSource.Kind.USER, "root", root, "", "", true, false, at(3, 11, 0));
        CronSource system = new CronSource(CronSource.Kind.FILE, "/etc/crontab", CRONTAB, "644", "root", true, true,
                at(1, 10, 0));
        CronSource sql = new CronSource(CronSource.Kind.FILE, "/etc/cron.d/vacuum.cron",
                "0 5 * * 0 postgres vacuumdb --all --analyze\n", "644", "root", true, false, at(18, 9, 0));

        Book book = new Book();
        book.kept(mine, "cron-database-backup", 21, Duration.ofSeconds(134), 0.18);
        book.failed("cron-database-backup", "pg_dump: error: connection to server on socket failed: too many clients", 1);
        book.kept(mine, "cron-stock", 2, Duration.ofSeconds(9), 0.4);
        book.kept(mine, "cron-search-index", 21, Duration.ofSeconds(640), 0.12);
        book.running("cron-search-index", at(24, 9, 38), 48112, "deploy");
        book.logged(mine, 21, "");
        book.logged(theirs, 21, "report.sh");
        book.logged(system, 21, "");
        book.script("/opt/shop/backup.sh", BACKUP).script("/opt/shop/export-orders.sh", EXPORT)
                .script("/opt/shop/report.sh", REPORT).script("/opt/shop/warm-cache.sh", WARM)
                .script("/opt/shop/reindex.sh", INDEX);
        book.file("/srv/backup/shop-*.sql.gz", "/srv/backup/shop-2026-12-23.sql.gz", 734_003_200L, at(23, 2, 32), 14)
                .file("/srv/shop/exports/orders.csv", "/srv/shop/exports/orders.csv", 48_322, at(24, 7, 0), 1)
                .file("/var/log/shop/export.log", "/var/log/shop/export.log", 912_004, at(24, 7, 0), 1)
                .file("/srv/backup/site-*.tar.gz", "/srv/backup/site-2026-12-24.tar.gz", 1_288_490_188L, at(24, 3, 19), 30);
        book.facts.put("/srv", new Fact(Fact.Kind.FOLDER, "/srv", 0, at(24, 8, 55), 1));
        book.facts.put("/srv/shop/photos", new Fact(Fact.Kind.FOLDER, "/srv/shop/photos", 0, at(24, 8, 55), 1));
        book.sights.put("P\t/usr/bin:/bin\tnode", new Sight(Sight.Found.MISSING, "/usr/local/bin"));

        TimerTask restic = timer("restic-backup", "*-*-* 01:00:00", "/usr/local/bin/restic backup /srv", false);
        book.timed(restic, 12, Duration.ofSeconds(388));
        TimerTask certbot = timer("certbot", "*-*-* 00,12:00:00", "/usr/bin/certbot -q renew", true);
        book.timed(certbot, 9, Duration.ofSeconds(3));
        List<TimerTask> timers = List.of(restic, certbot,
                timer("apt-daily", "*-*-* 06,18:00:00", "/usr/lib/apt/apt.systemd.daily update", true),
                timer("logrotate", "*-*-* 00:00:00", "/usr/sbin/logrotate /etc/logrotate.conf", true),
                timer("fstrim", "Mon *-*-* 00:00:00", "/sbin/fstrim --fstab --verbose", true),
                timer("man-db", "*-*-* 00:00:00", "/usr/bin/mandb --quiet", true));
        return report(host, List.of(mine, theirs, system, sql), timers, folders(true), book.findings(closed));
    }

    /** Forty tasks of six accounts, as a server that has lived has them. */
    static TasksReport many() {
        String[] what = {"invoices", "payments", "newsletter", "stock", "prices", "photos", "search", "sessions", "thumbnails",
            "sitemap", "exports", "imports", "reviews", "carts", "coupons", "refunds", "parcels", "labels", "returns", "mails",
            "ledger", "taxes", "partners", "feeds", "audit", "metrics", "quotas", "archives", "mirrors", "licences"};
        String[] when = {"*/5 * * * *", "0 2 * * *", "30 7 * * 1-5", "*/10 * * * *", "15 * * * *", "0 4 * * 0", "20 1 * * *",
            "0 */4 * * *", "45 23 * * *", "5 5 1 * *", "0 6 * * *", "0 12 * * *", "0 18 * * 5", "10 3 * * *", "50 21 * * *"};
        StringBuilder deploy = new StringBuilder();
        StringBuilder root = new StringBuilder();
        for (int i = 0; i < what.length; i++) {
            (i % 3 == 0 ? root : deploy).append("# ").append(what[i]).append('\n').append(when[i % when.length]).append(' ')
                    .append(i % 4 == 0 ? Kept.wrap("cron-" + what[i], "/opt/jobs/" + what[i] + ".sh")
                            : "/opt/jobs/" + what[i] + ".sh").append("\n\n");
        }
        CronSource mine = new CronSource(CronSource.Kind.USER, "deploy", deploy.toString(), "", "", true, false, at(2, 18, 0));
        CronSource theirs = new CronSource(CronSource.Kind.USER, "root", root.toString(), "", "", true, false, at(2, 18, 0));
        Book book = new Book();
        for (int i = 0; i < what.length; i += 4) {
            book.kept(i % 3 == 0 ? theirs : mine, "cron-" + what[i], 21, Duration.ofSeconds(20 + 13L * i), 0.3);
        }
        book.failed("cron-prices", "the list of prices is not there", 2);
        book.failed("cron-parcels", "", 137);
        book.logged(mine, 21, "");
        book.logged(theirs, 21, "");
        book.sights.put("F\t/usr/bin:/bin\t/opt/jobs/licences.sh", new Sight(Sight.Found.MISSING, ""));
        book.sights.put("F\t/usr/bin:/bin\t/opt/jobs/labels.sh", new Sight(Sight.Found.WINDOWS, ""));
        TasksReport shop = shop();
        book.logged(shop.sources().get(2), 21, "");
        return report(HOST, List.of(mine, theirs, shop.sources().get(2)), shop.timers(), folders(false), book.findings(false));
    }

    static Task named(TasksReport report, String title) {
        return Task.of(report).stream().filter(task -> task.title().equals(title)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(title + " is none of " + Task.of(report).stream().map(Task::title)
                        .toList()));
    }

    /** What the server says of a line while it is typed. */
    static Task typed(TasksReport report, String command) {
        CronSource alone = new CronSource(CronSource.Kind.USER, "deploy", "0 1 * * * " + command + "\n");
        return Task.of(new TasksReport(NOW, ZONE, "deploy", report.host(), List.of(alone), Crontab.jobs(alone), List.of(), List.of(),
                report.found(), List.of())).get(0);
    }

    // Their parts

    private static TasksReport report(Host host, List<CronSource> sources, List<TimerTask> timers, List<Folder> folders,
                                      Findings found) {
        List<CronJob> jobs = new ArrayList<>();
        sources.forEach(source -> jobs.addAll(Crontab.jobs(source)));
        return new TasksReport(NOW, ZONE, "deploy", host, sources, jobs, timers, folders, found, List.of());
    }

    private static List<Folder> folders(boolean one) {
        List<Script> daily = new ArrayList<>(List.of(new Script("apt-compat", true, true, true),
                new Script("dpkg", true, true, true), new Script("logrotate", true, true, true)));
        if (one) {
            daily.add(new Script("rotate-exports", true, true, false));
            daily.add(new Script("clean-carts.sh", false, true, false));
        }
        return List.of(new Folder("hourly", "/etc/cron.hourly", List.of()), new Folder("daily", "/etc/cron.daily", daily),
                new Folder("weekly", "/etc/cron.weekly", List.of(new Script("man-db", true, true, true))));
    }

    private static TimerTask timer(String name, String calendar, String command, boolean shipped) {
        CronSchedule schedule = CronSchedule.calendar(calendar);
        Instant last = schedule.previous(NOW, ZONE, 40);
        Map<String, String> details = new LinkedHashMap<>();
        details.put("LoadState", "loaded");
        details.put("Persistent", "yes");
        details.put("TimerFragmentPath", (shipped ? "/usr/lib/systemd/system/" : "/etc/systemd/system/") + name + ".timer");
        details.put("FragmentPath", (shipped ? "/usr/lib/systemd/system/" : "/etc/systemd/system/") + name + ".service");
        return new TimerTask(name + ".timer", name, name + ".service", calendar, schedule.next(NOW, ZONE), last, true, "enabled",
                "success", 0, false, last == null ? null : last.plusSeconds(4), command, details);
    }

    /** What the server would say of them. */
    private static final class Book {

        private final List<CronRun> runs = new ArrayList<>();
        private final Map<String, List<Run>> own = new HashMap<>();
        private final List<Alive> alive = new ArrayList<>();
        private final Map<String, Sight> sights = new HashMap<>();
        private final Map<String, String> scripts = new HashMap<>();
        private final Map<String, Fact> facts = new HashMap<>();
        private final Random random = new Random(7);

        private Book script(String path, String text) {
            scripts.put(path, text);
            return this;
        }

        private Book file(String pattern, String path, long size, Instant written, int count) {
            facts.put(pattern, new Fact(Fact.Kind.FILE, path, size, written, count));
            return this;
        }

        /** The runs of a line that keeps them, with how long each took. */
        private void kept(CronSource source, String name, int days, Duration about, double spread) {
            for (CronJob job : Crontab.jobs(source)) {
                if (job.kept().equals(name)) {
                    own.put(name, runs(job.parsedSchedule(), days, about, spread, name));
                }
            }
        }

        private void timed(TimerTask timer, int days, Duration about) {
            own.put(timer.key(), runs(timer.calendar(), days, about, 0.15, timer.shortName()));
        }

        private List<Run> runs(CronSchedule schedule, int days, Duration about, double spread, String name) {
            List<Run> made = new ArrayList<>();
            List<Instant> dues = schedule.between(NOW.minus(Duration.ofDays(days)), NOW, ZONE, 2_000);
            for (Instant due : dues.subList(Math.max(0, dues.size() - 60), dues.size())) {
                long millis = Math.round(about.toMillis() * (1 + spread * random.nextGaussian()));
                Instant start = due.plusSeconds(1);
                made.add(new Run(start, start.plusMillis(Math.max(200, millis)), Run.Result.OK, 0, "", "", log(name, due)));
            }
            return made;
        }

        private static String log(String name, Instant due) {
            return String.format("%032x", (name + due).hashCode() & 0xffffffffL);
        }

        /** The last run of it ended badly. */
        private void failed(String name, String reason, int code) {
            List<Run> all = own.get(name);
            Run last = all.remove(all.size() - 1);
            all.add(new Run(last.at(), last.at().plusSeconds(3), Run.Result.FAILED, code, "", reason, last.log()));
        }

        private void running(String name, Instant since, int pid, String user) {
            own.get(name).add(new Run(since, null, Run.Result.RUNNING, -1, "", "", log(name, since)));
            alive.add(new Alive(pid, pid, user, since, Kept.words(name, "/opt/shop/reindex.sh")));
        }

        /** What cron logged of the lines of a source, but of those with these words. */
        private void logged(CronSource source, int days, String but) {
            for (CronJob job : Crontab.jobs(source)) {
                CronSchedule schedule = job.parsedSchedule();
                if (job.off() || schedule.atReboot() || !but.isEmpty() && job.written().contains(but)) {
                    continue;
                }
                if (job.isKept()) {
                    own.getOrDefault(job.kept(), List.of()).stream().filter(run -> run.result() != Run.Result.RUNNING)
                            .forEach(run -> runs.add(new CronRun(job.user(), job.logged(), run.at(), null, 0)));
                }
                List<Instant> dues = schedule.between(NOW.minus(Duration.ofDays(days)), NOW, ZONE, 20_000);
                dues.subList(Math.max(0, dues.size() - 60), dues.size()).forEach(due ->
                        runs.add(new CronRun(job.user(), job.logged(), due.plusSeconds(1), null, 0)));
            }
        }

        private Findings findings(boolean closed) {
            runs.sort(Comparator.comparing(CronRun::at));
            return new Findings(true, closed, NOW, closed ? null : NOW.minus(Duration.ofDays(21)), closed ? List.of() : runs, 60,
                    own, List.of(new On(at(1, 9, 0), NOW)), alive, sights, scripts, facts);
        }
    }

    /** The keys of what a line needs, for a test that says one of them is not there. */
    static List<String> needs(TasksReport report, String title) {
        return Need.of(named(report, title).cron(), report.host()).stream().map(Need::key).toList();
    }
}
