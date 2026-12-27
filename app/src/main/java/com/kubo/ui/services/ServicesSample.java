package com.kubo.ui.services;

import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Kin;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Vhost;
import com.kubo.model.services.BootStory;
import com.kubo.model.services.Change;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.network.FirewallCommands;
import com.kubo.network.NetworkCommands;
import com.kubo.services.ServiceReading;
import com.kubo.services.ServiceReading.Look;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * The servers the previews are drawn with. What systemd, ss and the journal would answer is written out and read by the
 * same parsers as a real answer.
 */
final class ServicesSample {

    /**
     * One server.
     *
     * @param readings the same server read several times, the last one at the end
     * @param network  null while it is not read
     */
    record Server(List<ServicesReport> readings, Map<String, List<Change>> changes, Map<String, Look> looks,
                  NetworkMap network, BootStory boot, Map<String, String> journals) {

        ServicesReport report() {
            return readings.get(readings.size() - 1);
        }

        Server unread() {
            return new Server(readings, changes, looks, null, boot, journals);
        }
    }

    private static final String LOCAL = "/etc/systemd/system/";
    private static final String BOOT = "1f0c7d8a5b1e4a7db0a53f0a5d1c9e42";
    private static final String BEFORE = "7c1e5a0b9d2f4c3e8a6b1d0f2e4c6a80";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm:ss 'UTC'", Locale.ENGLISH)
            .withZone(ZoneOffset.UTC);

    /** One service, as systemd describes it. */
    private static final class Made {

        private final String name;
        private final Map<String, String> said = new LinkedHashMap<>();
        private final List<String> life = new ArrayList<>();
        private final List<String> look = new ArrayList<>();
        private double cores = -1;
        private Duration worked = Duration.ZERO;

        private Made(String name, String description) {
            this.name = name.contains(".") ? name : name + ".service";
            said.put("Id", this.name);
            said.put("Description", description);
        }

        private Made set(String... pairs) {
            for (int i = 0; i < pairs.length; i += 2) {
                said.put(pairs[i], pairs[i + 1]);
            }
            return this;
        }

        /** What it takes now: megabytes, and processors. */
        private Made takes(double megabytes, double processors) {
            cores = processors;
            return set("MemoryCurrent", String.valueOf((long) (megabytes * (1 << 20))), "TasksCurrent",
                    String.valueOf(Math.max(1, (int) (megabytes / 24))));
        }

        /** Written on this server, in a file of its own. */
        private Made ours(String folder, String account) {
            set("FragmentPath", LOCAL + name);
            return folder.isEmpty() ? set("User", account) : set("WorkingDirectory", folder, "User", account);
        }

        /** What its program says when something is wrong. */
        private Made says(String... lines) {
            look.addAll(List.of(lines));
            return this;
        }
    }

    private final Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private final ZoneOffset zone;
    private final Duration up;
    private final int cores;
    private final double memory;
    private final double used;
    private final List<Made> made = new ArrayList<>();
    private final List<String> starters = new ArrayList<>();
    private final List<String> sockets = new ArrayList<>();
    private final List<String> forgotten = new ArrayList<>();
    private final Map<String, List<Change>> changes = new HashMap<>();
    private final Map<String, String> journals = new HashMap<>();
    private String finished = "24610000";
    private boolean names = true;

    private ServicesSample(int cores, double memory, double used, Duration up, ZoneOffset zone) {
        this.cores = cores;
        this.memory = memory;
        this.used = used;
        this.up = up;
        this.zone = zone;
    }

    private static ZoneOffset here() {
        return ZoneId.systemDefault().getRules().getOffset(Instant.now());
    }

    // The servers

    /** A shop: its site and its databases, the programs written for it, and most of what can go wrong with those. */
    static Server shop() {
        ServicesSample one = new ServicesSample(8, 16, 7.4, Duration.ofDays(21).plusHours(3), here());
        one.common();
        one.servers();
        one.ours();
        return one.server(SHOP_FIREWALL, List.of("shop.example.com,www.shop.example.com 3000", "api.example.com 8000"), List.of(
                "nginx > 8000 x6", "nginx > 3000 x11", "shop-api > 5432 x8", "shop-api > 6379 x3",
                "shop-api > 443@198.51.100.4,198.51.100.5 x2", "shop-web > 8000 x4", "shop-queue > 6379 x4", "shop-queue > 5432 x2",
                "shop-queue > 587@198.51.100.20 x1", "shop-sync > 5432 x1", "shop-sync > 443@198.51.100.44 x1"));
    }

    /** The same, read by an account that sees neither whose the ports are nor what happened. */
    static Server closed() {
        ServicesSample one = new ServicesSample(8, 16, 7.4, Duration.ofDays(21).plusHours(3), here());
        one.names = false;
        one.common();
        one.servers();
        one.ours();
        return one.server("ERROR: You need to be root to run this script", List.of(), List.of());
    }

    /** A small server somebody has at home, on the other side of the world: one program of theirs. */
    static Server small() {
        ServicesSample one = new ServicesSample(1, 1, 0.61, Duration.ofHours(9).plusMinutes(12), ZoneOffset.ofHours(-7));
        one.common();
        one.runs("nginx", "A high performance web server and a reverse proxy server", "/usr/sbin/nginx -g daemon on;",
                one.up).takes(9, 0.01).set("CanReload", "yes");
        one.listens("nginx", "0.0.0.0", 80, 443);
        one.runs("photos", "Photos of the family", "/usr/bin/node /srv/photos/server.js", Duration.ofHours(3)).ours("/srv/photos",
                "nell").takes(142, 0.06).set("Restart", "always", "RestartUSec", "5s");
        one.listens("photos", "127.0.0.1", 3000);
        one.life("photos").started(one.up).restarted(Duration.ofHours(3)).written();
        return one.server(SHOP_FIREWALL, List.of("photos.example.com 3000"), List.of("nginx > 3000 x2"));
    }

    /** What a company rents: forty programs of its own, on a system that runs a hundred more. */
    static Server large() {
        ServicesSample one = new ServicesSample(32, 128, 91.5, Duration.ofDays(143), here());
        one.common();
        one.servers();
        one.ours();
        String[] all = {"accounts", "auth", "billing", "catalogue", "chat", "coupons", "crm", "delivery", "exports", "fraud",
                "geocoding", "images", "invoices", "ledger", "loyalty", "maps", "metrics", "notifications", "orders", "partners",
                "payments", "prices", "recommendations", "refunds", "reports", "returns", "reviews", "routing", "search-indexer",
                "sessions", "stock", "subscriptions", "suppliers", "taxes", "translations", "warehouse-synchronization"};
        Random random = new Random(7);
        int port = 8100;
        List<String> sites = new ArrayList<>(List.of("shop.example.com,www.shop.example.com 3000", "api.example.com 8000"));
        List<String> calls = new ArrayList<>(List.of("nginx > 8000 x6", "nginx > 3000 x11", "shop-api > 5432 x8",
                "shop-api > 6379 x3"));
        for (String name : all) {
            Duration since = Duration.ofMinutes(400 + random.nextInt(60_000));
            one.runs(name, "", "/srv/" + name + "/bin/" + name + " --port " + port, since).ours("/srv/" + name, name)
                    .takes(60 + random.nextInt(900), random.nextInt(100) / 100.0 * (random.nextInt(9) == 0 ? 3 : 0.4))
                    .set("Restart", "always", "RestartUSec", "2s", "EnvironmentFiles", "/etc/" + name + ".env (ignore_errors=no)");
            one.listens(name, "127.0.0.1", port);
            if (random.nextInt(3) == 0) {
                sites.add(name + ".example.com " + port);
                calls.add("nginx > " + port + " x" + (1 + random.nextInt(9)));
            }
            calls.add(name + " > 5432 x" + (1 + random.nextInt(4)));
            if (random.nextInt(4) == 0) {
                calls.add("shop-api > " + port + " x2");
            }
            one.life(name).started(one.up).restarted(since).written();
            port++;
        }
        for (String name : List.of("elasticsearch", "rabbitmq-server", "memcached", "haproxy", "prometheus", "grafana-server",
                "postfix", "dovecot", "named", "squid", "nfs-server", "smbd", "nmbd", "tomcat9", "varnish", "zabbix-agent")) {
            one.runs(name, "", "/usr/sbin/" + name, one.up).takes(30 + random.nextInt(2000), random.nextInt(30) / 100.0);
        }
        return one.server(SHOP_FIREWALL, sites, calls);
    }

    /** A server that just started, and still waits for one of its services. */
    static Server starting() {
        ServicesSample one = new ServicesSample(4, 8, 1.2, Duration.ofSeconds(48), here());
        one.finished = "0";
        one.common();
        one.servers();
        one.made("postgresql@16-main").set("ActiveState", "activating", "SubState", "start");
        return one.server(SHOP_FIREWALL, List.of(), List.of());
    }

    /** One where another program starts the services. */
    static Server absent() {
        return new Server(List.of(ServiceReading.report("@@absent\n@@end")), Map.of(), Map.of(), null, null, Map.of());
    }

    private static final String SHOP_FIREWALL = """
            Status: active
            [ 1] 22/tcp                     ALLOW IN    Anywhere
            [ 2] 80,443/tcp                 ALLOW IN    Anywhere
            """;

    // What runs on them

    /** What a common system runs for itself, and what it keeps at rest. */
    private void common() {
        for (String line : SYSTEM.strip().split("\n")) {
            String[] words = line.strip().split(" \\| ");
            Made unit = runs(words[0], words[1], words[2], up).takes(Double.parseDouble(words[3]), 0.001);
            if (words.length > 4) {
                unit.set("UnitFileState", words[4]);
            }
        }
        for (String line : ONCE.strip().split("\n")) {
            String[] words = line.strip().split(" \\| ");
            Made unit = made(words[0], words[1]).set("ActiveState", "active", "SubState", "exited", "Type", "oneshot", "Restart",
                    "no", "UnitFileState", words[3], "FragmentPath", "/usr/lib/systemd/system/" + words[0] + ".service", "ExecStart",
                    command(words[2]));
            boot(unit, 1.4 + made.size() * 0.05, 0.12 + made.size() % 7 * 0.14);
        }
        for (String line : REST.strip().split("\n")) {
            String[] words = line.strip().split(" \\| ");
            Made unit = made(words[0], words[1]).set("ActiveState", "inactive", "SubState", "dead", "Restart", "no", "UnitFileState",
                    words[2], "Type", words[3], "FragmentPath", "/usr/lib/systemd/system/" + words[0] + ".service");
            if (words.length > 4) {
                starter(words[4], unit.name, words[4].endsWith(".timer") ? LocalTime.of(6, 40).plusMinutes(made.size() * 7L % 900)
                        : null);
                unit.set("TriggeredBy", words[4]);
            }
        }
        made("apache2", "The Apache HTTP Server").set("LoadState", "masked", "ActiveState", "inactive", "SubState", "dead",
                "UnitFileState", "masked", "Restart", "no");
        made("open-vm-tools", "Service for virtual machines hosted on VMware").set("ActiveState", "inactive", "SubState", "dead",
                "UnitFileState", "enabled", "Type", "simple", "Restart", "no", "FragmentPath",
                "/usr/lib/systemd/system/open-vm-tools.service", "ConditionTimestamp", stamp(up), "ConditionResult", "no");
        for (String name : List.of("auditd", "plymouth-quit-wait", "syslog")) {
            made(name, name + ".service").set("LoadState", "not-found", "ActiveState", "inactive", "SubState", "dead", "Restart", "no");
        }
        listens("systemd-resolved", "127.0.0.53", 53);
        listens("ssh", "0.0.0.0", 22);
        made("ssh").set("CanReload", "yes", "Restart", "on-failure", "RestartUSec", "100ms", "ExecStart",
                command("/usr/sbin/sshd -D"));
        life("ssh").started(up).written();
        life("cron").started(up).written();
    }

    private void servers() {
        runs("nginx", "A high performance web server and a reverse proxy server", "/usr/sbin/nginx -g daemon on; master_process on;",
                up).takes(38, 0.04).set("CanReload", "yes", "Type", "forking", "Restart", "no");
        listens("nginx", "0.0.0.0", 80, 443);
        changes.put("nginx.service", List.of(new Change(Change.Kind.SETTINGS, "/etc/nginx/sites-enabled/shop.conf",
                now.minus(Duration.ofMinutes(42))), new Change(Change.Kind.SETTINGS, "/etc/nginx/snippets/tls.conf",
                now.minus(Duration.ofMinutes(47)))));
        life("nginx").started(up).reloaded(Duration.ofDays(9)).reloaded(Duration.ofDays(4)).reloaded(Duration.ofHours(30)).written();
        made("nginx").says("@@reads", "d\t/etc/nginx");
        runs("postgresql@16-main", "PostgreSQL Cluster 16-main", "/usr/lib/postgresql-common/pg_ctlcluster 16-main start", up)
                .takes(1840, 0.31).set("CanReload", "yes", "UnitFileState", "enabled-runtime", "RequiredBy", "", "Restart", "no");
        forgottenNot("postgresql@16-main");
        listens("postgresql@16-main", "127.0.0.1", 5432);
        life("postgresql@16-main").started(up).written();
        made("postgresql@16-main").says("@@reads", "d\t/etc/postgresql/16/main");
        runs("redis-server", "Advanced key-value store", "/usr/bin/redis-server 127.0.0.1:6379", up).takes(241, 0.05).set("Type",
                "notify", "StatusText", "Ready to accept connections", "MemoryMax", String.valueOf(256L << 20), "Restart", "always",
                "RestartUSec", "100ms", "RequiredBy", "shop-queue.service", "ConsistsOf", "shop-queue.service");
        listens("redis-server", "127.0.0.1", 6379);
        life("redis-server").started(up).written();
        runs("docker", "Docker Application Container Engine", "/usr/bin/dockerd -H fd:// --containerd=/run/containerd/containerd.sock",
                up).takes(184, 0.03).set("CanReload", "yes", "Type", "notify", "Restart", "always", "RestartUSec", "2s", "BindsTo",
                "containerd.service");
        changes.put("docker.service", List.of(new Change(Change.Kind.PROGRAM, "/usr/bin/dockerd", now.minus(Duration.ofHours(27)))));
        life("docker").started(up).written();
        runs("containerd", "containerd container runtime", "/usr/bin/containerd", up).takes(96, 0.02).set("BoundBy",
                "docker.service", "Restart", "always", "RestartUSec", "5s");
        runs("fail2ban", "Fail2Ban Service", "/usr/bin/fail2ban-server -xf start", up).takes(41, 0.01).set("CanReload", "yes");
        runs("pm2-nell", "PM2 process manager", "/home/nell/.nvm/versions/node/v20.11.0/bin/pm2 resurrect", up).takes(310, 0.12)
                .ours("", "nell");
        runs("node-exporter", "Prometheus Node Exporter", "/usr/bin/prometheus-node-exporter", up).takes(18, 0.01);
        listens("node-exporter", "0.0.0.0", 9100);
        boot(made("wg-quick@wg0", "WireGuard via wg-quick(8) for wg0"), 3.1, 0.2);
        made("wg-quick@wg0").set("ActiveState", "active", "SubState", "exited", "Type",
                "oneshot", "UnitFileState", "enabled", "Restart", "no", "FragmentPath", "/usr/lib/systemd/system/wg-quick@.service",
                "ExecStart", command("/usr/bin/wg-quick up wg0"), "CanReload", "yes");
    }

    /** The programs written for the shop. */
    private void ours() {
        runs("shop-web", "The site of the shop", "/usr/bin/node /srv/shop/web/server.js", Duration.ofDays(6)).ours("/srv/shop/web",
                "shop").takes(264, 0.22).set("Restart", "always", "RestartUSec", "5s");
        listens("shop-web", "127.0.0.1", 3000);
        life("shop-web").started(up).restarted(Duration.ofDays(6)).written();
        runs("shop-api", "The orders and the stock of the shop",
                "/srv/shop/api/venv/bin/gunicorn --workers 4 --bind 127.0.0.1:8000 shop.wsgi", Duration.ofDays(2).plusHours(5))
                .ours("/srv/shop/api", "shop").takes(486, 1.38).set("Type", "notify", "Restart", "always", "RestartUSec", "5s",
                "CanReload", "yes", "StatusText", "Gunicorn arbiter booted", "Requires", "postgresql.service", "Requisite",
                "redis-server.service", "EnvironmentFiles", "/etc/shop/api.env (ignore_errors=no)", "MemoryMax",
                String.valueOf(1L << 30), "CPUQuotaPerSecUSec", "2s");
        listens("shop-api", "127.0.0.1", 8000);
        life("shop-api").started(up).fell(Duration.ofDays(9), 1, 3).restarted(Duration.ofDays(6)).tooBig(Duration.ofDays(4), 1)
                .restarted(Duration.ofDays(2).plusHours(5)).written();
        made("shop-api").says("@@settings", "[Service]", "MemoryMax=1G", "CPUQuota=200%", "@@reads", "f\t/etc/shop/api.env");
        journals.put("shop-api.service", API);
        runs("shop-queue", "What the shop does in the background", "/srv/shop/queue/venv/bin/celery -A queue worker --concurrency 4",
                Duration.ofDays(6)).ours("/srv/shop/queue", "shop").takes(398, 0.41).set("Restart", "on-failure", "RestartUSec",
                "10s", "Requires", "redis-server.service");
        changes.put("shop-queue.service", List.of(new Change(Change.Kind.CODE, "/srv/shop/queue", now.minus(
                Duration.ofMinutes(116)))));
        life("shop-queue").started(up).restarted(Duration.ofDays(6)).written();
        runs("shop-sync", "", "/srv/shop/sync/sync --every 30s", Duration.ofDays(1).plusHours(2)).ours("/srv/shop/sync", "shop")
                .takes(52, 0.02).set("UnitFileState", "disabled", "Restart", "no");
        life("shop-sync").since(Duration.ofDays(1).plusHours(2)).written();

        fails("shop-mailer", "Sends the mails of the shop", "/opt/shop/mailer/run.sh", 203, Duration.ofMinutes(26), "on-failure")
                .ours("/opt/shop/mailer", "shop");
        life("shop-mailer").started(up).fell(Duration.ofMinutes(26), 203, 5).written();
        made("shop-mailer").says("@@step", "shop-mailer.service: Failed at step EXEC spawning /opt/shop/mailer/run.sh: Permission denied",
                "@@needed", "/opt/shop/mailer/run.sh\t-rw-r--r--\t/bin/bash\t-rwxr-xr-x", "/opt/shop/mailer\tdrwxr-xr-x\t\t");
        journals.put("shop-mailer.service", """
                shop-mailer.service: Scheduled restart job, restart counter is at 5.
                Started shop-mailer.service - Sends the mails of the shop.
                shop-mailer.service: Unable to locate executable '/opt/shop/mailer/run.sh': Permission denied
                shop-mailer.service: Failed at step EXEC spawning /opt/shop/mailer/run.sh: Permission denied
                shop-mailer.service: Main process exited, code=exited, status=203/EXEC
                shop-mailer.service: Failed with result 'exit-code'.""");

        runs("shop-feed", "", "/usr/bin/python3 /srv/shop/feed/serve.py", Duration.ofSeconds(8)).ours("/srv/shop/feed", "shop")
                .set("Restart", "always", "RestartUSec", "3s", "NRestarts", "412", "ActiveState", "activating", "SubState",
                        "auto-restart", "Result", "exit-code", "ExecMainCode", "1", "ExecMainStatus", "1", "MainPID", "0");
        life("shop-feed").started(up).fell(Duration.ofMinutes(21), 1, 390).written();
        journals.put("shop-feed.service", """
                  File "/srv/shop/feed/serve.py", line 41, in <module>
                    server = HTTPServer(("127.0.0.1", 8000), Feed)
                  File "/usr/lib/python3.12/socketserver.py", line 473, in server_bind
                    self.socket.bind(self.server_address)
                OSError: [Errno 98] Address already in use: ('127.0.0.1', 8000)
                shop-feed.service: Main process exited, code=exited, status=1/FAILURE
                shop-feed.service: Failed with result 'exit-code'.
                shop-feed.service: Scheduled restart job, restart counter is at 412.""");

        made("shop-backup", "Copies the database of the shop").ours("/srv/shop", "postgres").set("ActiveState", "inactive",
                "SubState", "dead", "UnitFileState", "static", "Type", "oneshot", "Restart", "no", "TriggeredBy", "shop-backup.timer",
                "ExecMainCode", "1", "InactiveEnterTimestamp", stamp(Duration.ofHours(7)), "ExecStart",
                command("/usr/local/bin/shop-backup"));
        starter("shop-backup.timer", "shop-backup.service", LocalTime.of(3, 0));
        life("shop-backup").ended(Duration.ofHours(55)).ended(Duration.ofHours(31)).ended(Duration.ofHours(7)).written();
        made("docs", "The documentation of the shop").ours("/srv/docs", "nell").set("ActiveState", "inactive", "SubState", "dead",
                "UnitFileState", "enabled", "Type", "simple", "Restart", "always", "RestartUSec", "5s", "ExecStart",
                command("/usr/bin/node /srv/docs/serve.js"), "InactiveEnterTimestamp", stamp(Duration.ofDays(2)));
        life("docs").started(up).stopped(Duration.ofDays(2)).written();
    }

    /** Every other way for a service not to start, each on a service of its own. */
    static Server faults() {
        ServicesSample one = new ServicesSample(4, 8, 2.1, Duration.ofDays(5), here());
        one.common();
        String[][] all = {
                {"no-program", "203", "/opt/app/server", "@@step", "x: Failed at step EXEC spawning /opt/app/server: No such file or directory",
                        "@@needed", "/opt/app/server\tmissing\t\t"},
                {"no-interpreter", "203", "/opt/app/start.py", "@@step",
                        "x: Failed at step EXEC spawning /opt/app/start.py: No such file or directory", "@@needed",
                        "/opt/app/start.py\t-rwxr-xr-x\t/usr/bin/python2\tmissing"},
                {"windows-lines", "203", "/opt/app/start.sh", "@@step",
                        "x: Failed at step EXEC spawning /opt/app/start.sh: No such file or directory", "@@needed",
                        "/opt/app/start.sh\t-rwxr-xr-x\t/bin/bash\\r\tmissing"},
                {"other-machine", "203", "/opt/app/server", "@@step", "x: Failed at step EXEC spawning /opt/app/server: Exec format error",
                        "@@needed", "/opt/app/server\t-rwxr-xr-x\t\t"},
                {"no-folder", "200", "/opt/app/server", "@@step", "x: Failed at step CHDIR spawning /opt/app/server: No such file or directory",
                        "@@needed", "/srv/app\tmissing\t\t"},
                {"no-account", "217", "/opt/app/server", "@@step", "x: Failed at step USER spawning /opt/app/server: No such process"},
                {"before-it", "0", "/opt/app/server", "@@around",
                        "ExecStartPre={ path=/opt/app/check ; argv[]=/opt/app/check --all ; ignore_errors=no ; code=exited ; status=2 }"},
                {"its-settings", "1", "/usr/sbin/nginx -g daemon on;", "@@check",
                        "nginx: [emerg] unknown directive \"proxy_pas\" in /etc/nginx/sites-enabled/shop.conf:14", "@@checked 1"},
                {"exit-code", "78", "/opt/app/server --config /etc/app/server.conf"},
                {"slow", "timeout", "/opt/app/server"},
                {"too-big", "oom-kill", "/opt/app/server"},
                {"signalled", "signal", "/opt/app/server"}};
        for (String[] each : all) {
            boolean number = each[1].matches("\\d+");
            Made unit = one.fails(each[0], "", each[2], number ? Integer.parseInt(each[1]) : 0, Duration.ofMinutes(12), "on-failure")
                    .ours("/srv/app", "app");
            int signal = each[1].equals("signal") ? 11 : each[1].equals("timeout") ? 15 : 9;
            if (!number) {
                unit.set("Result", each[1], "ExecMainCode", "2", "ExecMainStatus", String.valueOf(signal));
            }
            if (each[0].equals("slow")) {
                unit.set("TimeoutStartUSec", "30s");
            }
            if (each[0].equals("too-big")) {
                unit.set("MemoryMax", String.valueOf(512L << 20));
            }
            unit.says(Arrays.copyOfRange(each, 3, each.length));
            Life life = one.life(each[0]).started(one.up);
            (number ? life.fell(Duration.ofMinutes(12), Math.max(1, Integer.parseInt(each[1])), 1)
                    : life.killed(Duration.ofMinutes(12), each[1], signal)).written();
        }
        one.made("waits-for", "").ours("/srv/app", "app").set("ActiveState", "inactive", "SubState", "dead", "UnitFileState", "enabled",
                "Type", "simple", "Restart", "no", "Requires", "exit-code.service");
        return one.server(SHOP_FIREWALL, List.of(), List.of());
    }

    // Making them

    private Made made(String name, String description) {
        Made one = new Made(name, description.isEmpty() ? name + ".service" : description);
        made.add(one);
        return one;
    }

    private Made made(String name) {
        return made.stream().filter(one -> one.name.equals(name + ".service")).findFirst().orElseThrow();
    }

    private Made runs(String name, String description, String command, Duration since) {
        Made one = made(name, description).set("ActiveState", "active", "SubState", "running", "UnitFileState", "enabled", "Type",
                "simple", "Restart", "on-failure", "RestartUSec", "100ms", "FragmentPath", "/usr/lib/systemd/system/" + name
                        .replaceFirst("@.*", "@") + ".service", "ExecStart", command(command), "MainPID", String.valueOf(700
                        + made.size() * 13), "ControlGroup", "/system.slice/" + name + ".service", "ActiveEnterTimestamp", stamp(since),
                "StateChangeTimestamp", stamp(since));
        if (since.equals(up)) {
            boot(one, 2.2 + made.size() * 0.11, made.size() % 9 == 0 ? 4.4 : 0.05 + made.size() % 11 * 0.09);
        }
        return one;
    }

    private Made fails(String name, String description, String command, int status, Duration ago, String policy) {
        return made(name, description).set("ActiveState", "failed", "SubState", "failed", "UnitFileState", "enabled", "Type",
                "simple", "Restart", policy, "RestartUSec", "5s", "Result", "exit-code", "ExecMainCode", "1", "ExecMainStatus",
                String.valueOf(status), "ExecStart", command(command), "InactiveEnterTimestamp", stamp(ago), "NRestarts",
                policy.equals("no") ? "0" : "5");
    }

    /** It started with the server: so many seconds after it, for so long. */
    private void boot(Made one, double at, double took) {
        one.set("InactiveExitTimestampMonotonic", String.valueOf((long) (at * 1e6)), "ActiveEnterTimestampMonotonic",
                String.valueOf((long) ((at + took) * 1e6)), "ActiveEnterTimestamp", stamp(up.minusSeconds((long) (at + took))));
    }

    private static String command(String line) {
        return "{ path=" + line.split(" ")[0] + " ; argv[]=" + line;
    }

    private String stamp(Duration ago) {
        return STAMP.format(now.minus(ago));
    }

    /** What starts it: at that hour, or when it is called. */
    private void starter(String unit, String starts, LocalTime at) {
        StringBuilder said = new StringBuilder("Id=" + unit + "\nActiveState=active\nUnitFileState=enabled\nTriggers=" + starts);
        if (at != null) {
            Instant next = now.atOffset(zone).with(at).toInstant();
            said.append("\nNextElapseUSecRealtime=").append(STAMP.format(next.isAfter(now) ? next : next.plus(Duration.ofDays(1))));
        }
        starters.add(said.toString());
    }

    private void listens(String unit, String address, int... ports) {
        for (int port : ports) {
            sockets.add("tcp LISTEN 0 511 " + address + ":" + port + " 0.0.0.0:*" + (names ? " ino:" + (4000 + port)
                    + " sk:1 cgroup:/system.slice/" + unit + ".service <->" : " ino:" + (4000 + port) + " sk:1 <->"));
        }
    }

    /** Started by another service at each start: that link is made again every time. */
    private void forgottenNot(String unit) {
        made(unit).set("UnitFileState", "enabled-runtime");
    }

    // What happened to them

    private Life life(String unit) {
        return new Life(made(unit));
    }

    /** What systemd writes in its journal, one thing after another; each is so long ago. */
    private final class Life {

        private final Made of;
        private final List<String> lines = new ArrayList<>();

        private Life(Made of) {
            this.of = of;
        }

        private void line(Duration ago, String id, String... said) {
            Instant at = now.minus(ago);
            long after = Math.max(4_000_000, up.minus(ago).toNanos() / 1000);
            boolean before = ago.compareTo(up) > 0;
            String[] all = {"-", "-", "-", "-"};
            System.arraycopy(said, 0, all, 0, said.length);
            lines.add(0, at.toEpochMilli() * 1000 + " " + (before ? 86_400_000_000L : after) + " " + id + " " + (before ? BEFORE : BOOT)
                    + " " + String.join(" ", all));
        }

        /** With the server. */
        private Life started(Duration ago) {
            return since(ago);
        }

        private Life since(Duration ago) {
            line(ago, "39f53479d3a045ac8e11786248231fbf");
            return this;
        }

        private Life stopped(Duration ago) {
            line(ago.plusSeconds(1), "de5b426a63be47a7b6ac3eaac82e2f6f");
            line(ago, "9d1aaa27d60140bd96365438aad20286");
            return this;
        }

        private Life restarted(Duration ago) {
            stopped(ago.plusSeconds(1));
            return since(ago);
        }

        private Life reloaded(Duration ago) {
            line(ago, "7b05ebc668384222baa8881179cfda54");
            return this;
        }

        private Life ended(Duration ago) {
            line(ago, "39f53479d3a045ac8e11786248231fbf");
            return this;
        }

        private Life fell(Duration ago, int code, int times) {
            for (int i = times - 1; i >= 0; i--) {
                Duration at = ago.plusSeconds(i * 3L);
                line(at, "98e322203f7a4ed290d09fe03c09fe15", "exited", String.valueOf(code));
                line(at, "d9b373ed55a64feb8242e02dbe79a49c", "-", "-", "exit-code");
                if (i > 0 || of.said.get("ActiveState").equals("active") || of.said.get("SubState").equals("auto-restart")) {
                    line(at, "5eb03494b6584870a536b337290809b3");
                    since(at);
                }
            }
            return this;
        }

        private Life killed(Duration ago, String result, int signal) {
            line(ago, "98e322203f7a4ed290d09fe03c09fe15", "killed", String.valueOf(signal));
            line(ago, "d9b373ed55a64feb8242e02dbe79a49c", "-", "-", result);
            return this;
        }

        private Life tooBig(Duration ago, int times) {
            for (int i = 0; i < times; i++) {
                line(ago, "fe6faa94e7774663a0da52717891d8ef");
                line(ago, "98e322203f7a4ed290d09fe03c09fe15", "killed", "9");
                line(ago, "d9b373ed55a64feb8242e02dbe79a49c", "-", "-", "oom-kill");
                line(ago, "5eb03494b6584870a536b337290809b3");
                since(ago.minusSeconds(5));
            }
            return this;
        }

        private void written() {
            of.life.clear();
            of.life.addAll(lines.subList(0, Math.min(400, lines.size())));
        }
    }

    // Reading them

    private Server server(String ufw, List<String> sites, List<String> calls) {
        List<ServicesReport> readings = new ArrayList<>();
        Random random = new Random(3);
        long all = 40_000_000;
        long busy = 9_000_000;
        for (int back = 24; back >= 0; back--) {
            double total = 0;
            for (Made one : made) {
                if (one.cores >= 0) {
                    double took = one.cores * (0.7 + random.nextDouble() * 0.6);
                    one.worked = one.worked.plusMillis((long) (took * 30_000));
                    one.set("CPUUsageNSec", String.valueOf(one.worked.toNanos()));
                    total += took;
                }
            }
            all += 3000L * cores;
            busy += (long) (3000 * Math.min(cores, total + 0.3));
            readings.add(ServiceReading.report(reading(Duration.ofSeconds(back * 30L), busy, all)));
        }
        ServicesReport report = readings.get(readings.size() - 1);
        Map<String, Look> looks = new HashMap<>();
        for (Made one : made) {
            ServiceUnit unit = report.unit(one.name);
            looks.put(one.name, ServiceReading.look("@@life\n" + String.join("\n", one.life) + (one.life.isEmpty() ? "" : "\n")
                    + "@@code 0\n" + (names ? "" : "@@closed\n") + "@@file\n" + file(one) + "\n" + String.join("\n", one.look)
                    + "\n@@end", zone, unit));
        }
        return new Server(readings, names ? changes : Map.of(), looks, network(ufw, sites, calls), ServiceReading.boot(CHAIN),
                journals);
    }

    private String reading(Duration ago, long busy, long all) {
        StringBuilder said = new StringBuilder("@@now\n").append(now.minus(ago).getEpochSecond()).append(' ')
                .append(zone.getId().equals("Z") ? "+0000" : zone.getId().replace(":", "")).append('\n').append(BOOT)
                .append("\ncores ").append(cores).append("\nMemTotal ").append((long) (memory * (1 << 20))).append("\nMemAvailable ")
                .append((long) ((memory - used) * (1 << 20))).append("\nup ").append(up.minus(ago).toMillis()).append("\nbusy ")
                .append(busy).append("\nall ").append(all).append("\n@@boot\nVersion=255\nFirmwareTimestampMonotonic=6100000\n")
                .append("LoaderTimestampMonotonic=1900000\nInitRDTimestampMonotonic=1200000\nUserspaceTimestampMonotonic=2050000\n")
                .append("FinishTimestampMonotonic=").append(finished).append("\n@@services\n");
        for (Made one : made) {
            one.said.forEach((key, value) -> {
                if (!value.isEmpty()) {
                    said.append(key).append('=').append(value).append('\n');
                }
            });
            said.append('\n');
        }
        return said.append("@@code 0\n@@forgotten\n").append(String.join("\n", forgotten)).append("\n@@starters\n")
                .append(String.join("\n\n", starters)).append("\n@@ports\n").append(String.join("\n", sockets))
                .append("\n@@groups\n@@end").toString();
    }

    private static String file(Made one) {
        String path = one.said.getOrDefault("FragmentPath", "");
        if (path.isEmpty()) {
            return "";
        }
        StringBuilder file = new StringBuilder("# " + path + "\n[Unit]\nDescription=" + one.said.get("Description")
                + "\nAfter=network-online.target\n");
        if (one.said.containsKey("Requires")) {
            file.append("Requires=").append(one.said.get("Requires")).append('\n');
        }
        file.append("\n[Service]\n");
        for (String key : List.of("Type", "User", "WorkingDirectory", "EnvironmentFiles", "ExecStart", "Restart", "RestartUSec")) {
            String value = one.said.get(key);
            if (value != null) {
                file.append(key.replace("EnvironmentFiles", "EnvironmentFile").replace("USec", "Sec")).append('=').append(value
                        .replaceFirst("^\\{ path=.*? ; argv\\[]=", "").replaceFirst(" \\(ignore_errors=\\w+\\)$", "")).append('\n');
            }
        }
        return file.append("\n[Install]\nWantedBy=multi-user.target").toString();
    }

    /**
     * What the network screen reads of it.
     *
     * @param sites "shop.example.com,www.shop.example.com 3000", which nginx sends to that port
     * @param calls "shop-api > 5432 x8", "shop-api > 443@198.51.100.4 x1" to what is outside
     */
    private NetworkMap network(String ufw, List<String> sites, List<String> calls) {
        Firewall firewall = FirewallCommands.parseUfw(ufw);
        List<Vhost> hosts = sites.stream().map(site -> site.split(" ")).map(site -> new Vhost(List.of(site[0].split(",")),
                List.of(443), true, List.of(new Vhost.ProxyTarget("http://127.0.0.1:" + site[1], "127.0.0.1",
                Integer.parseInt(site[1]))), "", "")).toList();
        List<Endpoint> doors = new ArrayList<>();
        for (ListeningSocket socket : NetworkCommands.parseSockets(String.join("\n", sockets))) {
            doors.add(new Endpoint(socket, ServiceOwner.of("", socket.unit(), socket.pid()), hosts.stream().filter(host -> host
                    .proxyTargets().stream().anyMatch(to -> to.port() == socket.port())).toList(), Endpoint.reachOf(socket, firewall)));
        }
        Programs known = new Programs(doors, new Kin(Map.of(), List.of()));
        Map<String, Set<Program>> units = new HashMap<>();
        List<Talks.Call> inside = new ArrayList<>();
        List<Talks.Away> away = new ArrayList<>();
        for (String call : calls) {
            String[] one = call.split(" ");
            Program from = known.of(0, "", one[0] + ".service");
            units.put(one[0] + ".service", Set.of(from));
            int count = Integer.parseInt(one[3].substring(1));
            if (one[2].contains("@")) {
                String[] to = one[2].split("@");
                away.add(new Talks.Away(from, Integer.parseInt(to[0]), Naming.Place.INTERNET, Arrays.stream(to[1].split(","))
                        .map(address -> new Talks.Spot(address, "", count)).toList()));
            } else {
                int port = Integer.parseInt(one[2]);
                inside.add(new Talks.Call(from, known.at(port).orElseThrow(), port, false, count));
            }
        }
        for (ListeningSocket socket : NetworkCommands.parseSockets(String.join("\n", sockets))) {
            if (!socket.unit().isEmpty()) {
                units.putIfAbsent(socket.unit(), Set.of(known.at(socket.port()).orElseThrow()));
            }
        }
        List<Talks.Visit> visits = known.at(443).stream().map(proxy -> new Talks.Visit("203.0.113.17", "",
                Naming.Place.INTERNET, proxy, 443, 9)).toList();
        return new NetworkMap(firewall, hosts, doors.stream().map(Edge.OPEN::judge).toList(), List.of(), List.of(), List.of(),
                Identity.empty(), Map.of(), List.of(), List.of(), Naming.of(Identity.empty(), List.of()), Edge.OPEN, List.of(),
                new Talks(visits, inside, away, units));
    }

    // What the server prints

    private static final String CHAIN = """
            @@chain
            The time when unit became active or started is printed after the "@" character.
            The time the unit took to start is printed after the "+" character.

            graphical.target @22.560s
            └─multi-user.target @22.558s
              └─docker.service @13.204s +9.350s
                └─network-online.target @13.190s
                  └─systemd-networkd-wait-online.service @5.120s +8.066s
                    └─systemd-networkd.service @4.830s +281ms
                      └─network-pre.target @4.812s
                        └─cloud-init-local.service @2.410s +2.398s
                          └─systemd-remount-fs.service @1.102s +88ms
                            └─systemd-journald.socket @1.020s
            @@code 0
            @@end""";

    private static final String API = """
            [2210] [INFO] Booting worker with pid: 2214
            [2210] [INFO] Booting worker with pid: 2215
            GET /health 200 2ms
            POST /orders 201 48ms
            GET /stock/4412 200 9ms
            slow query on orders.find: 812 ms
            GET /health 200 2ms
            POST /orders 201 51ms""";

    private static final String SYSTEM = """
            ssh | OpenBSD Secure Shell server | /usr/sbin/sshd -D | 7
            cron | Regular background program processing daemon | /usr/sbin/cron -f -P | 2
            dbus | D-Bus System Message Bus | /usr/bin/dbus-daemon --system | 5 | static
            systemd-journald | Journal Service | /usr/lib/systemd/systemd-journald | 118 | static
            systemd-logind | User Login Management | /usr/lib/systemd/systemd-logind | 8 | static
            systemd-networkd | Network Configuration | /usr/lib/systemd/systemd-networkd | 9
            systemd-resolved | Network Name Resolution | /usr/lib/systemd/systemd-resolved | 13
            systemd-timesyncd | Network Time Synchronization | /usr/lib/systemd/systemd-timesyncd | 6
            systemd-udevd | Rule-based Manager for Device Events and Files | /usr/lib/systemd/systemd-udevd | 24 | static
            rsyslog | System Logging Service | /usr/sbin/rsyslogd -n -iNONE | 6
            snapd | Snap Daemon | /usr/lib/snapd/snapd | 62
            unattended-upgrades | Unattended Upgrades Shutdown | /usr/bin/python3 /usr/share/unattended-upgrades/unattended-upgrade-shutdown | 21
            polkit | Authorization Manager | /usr/lib/polkit-1/polkitd --no-debug | 7 | static
            multipathd | Device-Mapper Multipath Device Controller | /sbin/multipathd -d -s | 26
            qemu-guest-agent | QEMU Guest Agent | /usr/sbin/qemu-ga | 3 | static
            getty@tty1 | Getty on tty1 | /sbin/agetty -o -p tty1 linux | 1
            serial-getty@ttyS0 | Serial Getty on ttyS0 | /sbin/agetty -o -p ttyS0 vt220 | 1 | enabled-runtime
            user@1000 | User Manager for UID 1000 | /usr/lib/systemd/systemd --user | 12 | static
            """;

    private static final String ONCE = """
            apparmor | Load AppArmor profiles | /lib/apparmor/apparmor.systemd reload | enabled
            cloud-init-local | Cloud-init: Local Stage | /usr/bin/cloud-init init --local | enabled
            console-setup | Set console font and keymap | /lib/console-setup/console-setup.sh | enabled
            finalrd | Create final runtime dir for shutdown pivot root | /bin/true | enabled
            keyboard-setup | Set the console keyboard layout | /lib/console-setup/keyboard-setup.sh | enabled
            kmod-static-nodes | Create List of Static Device Nodes | /usr/bin/kmod static-nodes | static
            postgresql | PostgreSQL RDBMS | /bin/true | enabled
            systemd-networkd-wait-online | Wait for Network to be Configured | /usr/lib/systemd/systemd-networkd-wait-online | enabled
            systemd-remount-fs | Remount Root and Kernel File Systems | /usr/lib/systemd/systemd-remount-fs | enabled-runtime
            systemd-sysctl | Apply Kernel Variables | /usr/lib/systemd/systemd-sysctl | static
            ufw | Uncomplicated firewall | /usr/lib/ufw/ufw-init start quiet | enabled
            """;

    private static final String REST = """
            apt-daily | Daily apt download activities | static | oneshot | apt-daily.timer
            apt-daily-upgrade | Daily apt upgrade and clean activities | static | oneshot | apt-daily-upgrade.timer
            certbot | Certbot | static | oneshot | certbot.timer
            cups | CUPS Scheduler | enabled | notify | cups.socket
            e2scrub_all | Online ext4 Metadata Check for All Filesystems | static | oneshot | e2scrub_all.timer
            fstrim | Discard unused blocks on filesystems | static | oneshot | fstrim.timer
            logrotate | Rotate log files | static | oneshot | logrotate.timer
            man-db | Daily man-db regeneration | static | oneshot | man-db.timer
            debug-shell | Early root shell on /dev/tty9 FOR DEBUGGING ONLY | disabled | simple
            exim4 | LSB: exim Mail Transport Agent | disabled | forking
            nftables | nftables | disabled | oneshot
            rsync | fast remote file copy program daemon | disabled | simple
            emergency | Emergency Shell | static | idle
            rescue | Rescue Shell | static | idle
            systemd-hostnamed | Hostname Service | static | notify
            systemd-timedated | Time & Date Service | static | dbus
            """;
}
