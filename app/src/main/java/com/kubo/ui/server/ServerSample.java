package com.kubo.ui.server;

import com.kubo.connection.Visits;
import com.kubo.health.Finding;
import com.kubo.health.Finding.Fix;
import com.kubo.health.Finding.Item;
import com.kubo.health.Finding.Severity;
import com.kubo.health.Gauge;
import com.kubo.health.HealthService.Answer;
import com.kubo.health.Moment;
import com.kubo.health.Space;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerIdentity;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Serving.Port;
import com.kubo.monitor.Usage;
import com.kubo.monitor.UseWatch;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.kubo.i18n.Words.t;

/** Servers nobody has, to look at the page with: one that works hard for a shop, a small one, and one where all is well. */
final class ServerSample {

    private static final long MB = 1L << 20;
    private static final long GB = 1L << 30;

    /** @param cpu in percent of all the processors, and the rest in megabytes */
    private record Program(String path, double cpu, long held) {
    }

    final Server server;
    final List<ServerMetrics> past = new ArrayList<>();
    final Map<String, Answer> answers = new LinkedHashMap<>();
    final Map<String, Serving.Program> served = new LinkedHashMap<>();
    final UseWatch watch = new UseWatch();
    final Visits.Visit before;
    final List<Space.Room> rooms;

    private ServerSample(Server server, Visits.Visit before, List<Space.Room> rooms) {
        this.server = server;
        this.before = before;
        this.rooms = rooms;
    }

    private static Server machine(String name, String cpu, int cores, long memory, double busy, long used, double load, int days,
                                  List<DiskPartition> disks) {
        return new Server(new ServerIdentity(name, "Debian GNU/Linux 13 (trixie)", "6.12.38+deb13-amd64", cpu, cores, memory,
                new ServerIdentity.UserIdentity("nell", false, true, true)), new ServerMetrics(Instant.now(), busy, 0,
                new ServerMetrics.LoadAverage(load, load, load), new ServerMetrics.MemoryMetrics(memory, memory - used, 2 * GB, GB + 512 * MB),
                new ServerMetrics.NetworkMetrics((long) (1.4 * MB), 310_000), days * 86_400L + 18_300, 287), List.of(), disks);
    }

    private static DiskPartition disk(String mount, double total, double used) {
        return new DiskPartition(mount, (long) (total * GB), (long) (used * GB), (long) ((total - used) * GB));
    }

    private void curves(double busy, double held) {
        long memory = server.identity().totalMemoryBytes();
        for (int i = 80; i > 0; i--) {
            double wave = busy * (0.72 + 0.25 * Math.sin(i / 7.0) + 0.16 * Math.sin(i / 2.3));
            past.add(new ServerMetrics(Instant.now().minusSeconds(i * 2L), Math.max(0, Math.min(100, wave)), 0,
                    new ServerMetrics.LoadAverage(1, 1, 1), new ServerMetrics.MemoryMetrics(memory, (long) (memory * (1 - held
                    + 0.01 * Math.sin(i / 9.0))), 2 * GB, 2 * GB), new ServerMetrics.NetworkMetrics((long) (MB * (1.2 + Math.sin(i / 3.0))),
                    (long) (300_000 * (1.1 + Math.cos(i / 4.0)))), 100_000, 200));
        }
    }

    private void programs(double busy, long used, Program... all) {
        long memory = server.identity().totalMemoryBytes();
        for (int turn = 1; turn <= 2; turn++) {
            long ticks = turn * 10_000L;
            List<Usage.Group> groups = new ArrayList<>();
            List<Usage.Process> processes = new ArrayList<>();
            Map<Integer, String> apps = new LinkedHashMap<>();
            for (Program one : all) {
                long worked = (long) (turn * 10_000L * 10_000 * one.cpu() / 100);
                if (one.path().startsWith("pm2:")) {
                    apps.put(100 + apps.size(), one.path().substring(4));
                    processes.add(new Usage.Process(99 + apps.size(), 1, worked, one.held() * MB, "node", ""));
                } else {
                    groups.add(new Usage.Group(one.path(), worked, one.held() * MB, 3, one.path()));
                }
            }
            watch.read(new Usage(ticks, (long) (ticks * (1 - busy / 100)), memory, memory - used, groups, processes, apps, "203.0.113.5"),
                    Map.of("aaaaaaaaaaaa", "shop-search", "bbbbbbbbbbbb", "shop-cache"));
        }
    }

    private void serves(String name, List<Port> its) {
        served.put(name, new Serving.Program(name, false, its));
    }

    private static Program service(String name, double cpu, long held) {
        return new Program("/system.slice/" + name + ".service", cpu, held);
    }

    private static Finding of(Severity severity, String area, String title, String detail, String focus, Fix fix, Item... items) {
        return new Finding(severity, area, title, detail, focus, fix, List.of(items));
    }

    private void told(String area, Finding... findings) {
        answers.put(area, new Answer(List.of(findings), Gauge.NONE));
    }

    private void told(String area, Gauge gauge, List<Moment> moments, Finding... findings) {
        answers.put(area, new Answer(List.of(findings), gauge, moments));
    }

    private static Gauge running(int count) {
        List<Gauge.Mark> marks = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            marks.add(new Gauge.Mark("", Gauge.Tone.GOOD));
        }
        return Gauge.dots(marks, t("{0} running", count));
    }

    private static Instant ago(double hours) {
        return Instant.now().minus(Duration.ofMinutes((long) (hours * 60)));
    }

    /** A shop with everything on one large machine, and a few things nobody looked after. */
    static ServerSample shop() {
        ServerSample one = new ServerSample(machine("shop-01", "AMD EPYC 7282 16-Core Processor", 8, 16 * GB, 64, (long) (11.2 * GB), 5.21, 12,
                List.of(disk("/", 75, 68.2), disk("/boot/efi", 0.5, 0.04), disk("/srv", 200, 81))),
                new Visits.Visit(ago(196).toEpochMilli(), Map.of("/", (long) (64.1 * GB), "/srv", (long) (80.8 * GB))),
                List.of(new Space.Room(Space.Kind.IMAGES, (long) (4.2 * GB), "/", "docker"),
                        new Space.Room(Space.Kind.APP_LOGS, (long) (2.6 * GB), "/", "/home/nell/.pm2/logs"),
                        new Space.Room(Space.Kind.JOURNAL, 880 * MB, "/", "journal"),
                        new Space.Room(Space.Kind.PACKAGES, 410 * MB, "/", "apt")));
        one.curves(64, 0.7);
        one.programs(64, (long) (11.2 * GB), new Program("pm2:shop-api", 31.4, 1240), service("postgresql", 12.2, 3480),
                new Program("/system.slice/docker-aaaaaaaaaaaa.scope", 6.1, 2310), new Program("pm2:shop-worker", 7.9, 640),
                service("mariadb", 1.3, 980), service("nginx", 1.8, 74), new Program("/system.slice/docker-bbbbbbbbbbbb.scope", 0.6, 420),
                service("dockerd", 0.7, 190), service("containerd", 0.2, 82), service("php8.4-fpm", 0.4, 310), service("fail2ban", 0.1, 44),
                service("systemd-journald", 0.2, 61), service("prometheus-node-exporter", 0.1, 22), service("cron", 0, 3));
        one.serves("shop-api", List.of(new Port(3000, true)));
        one.serves("postgresql", List.of(new Port(5432, true)));
        one.serves("shop-search", List.of(new Port(7700, true)));
        one.serves("mariadb", List.of(new Port(3306, true)));
        one.serves("nginx", List.of(new Port(80, false), new Port(443, false)));
        one.serves("shop-cache", List.of(new Port(6379, false)));
        one.told("disk", of(Severity.LOOK, "disk", t("{0} is {1}% full", "/", 91), t("{0} left of {1}", "6.8 GB", "75.0 GB"), "/", Fix.NONE));
        one.told("machine",
                of(Severity.LOOK, "machine", t("{0} programs stopped for lack of memory", 3), t("the system took their memory back"), "",
                        Fix.NONE, new Item("node", t("{0} times", 2), ""), new Item("mysqld", t("once"), "")),
                of(Severity.LOOK, "docker", t("1 container not started at boot"), t("gone after a restart of the server"), "shop-cache",
                        Fix.CONTAINERS_AT_BOOT, new Item("shop-cache", "", "shop-cache")));
        one.told("services",
                of(Severity.FIX, "services", t("{0} services failed", 2), "certs-renew, shop-mailer", "certs-renew", Fix.NONE,
                        new Item("certs-renew", t("since {0}", "thu 25 dec"), "certs-renew"),
                        new Item("shop-mailer", t("since {0}", "mon 22 dec"), "shop-mailer")),
                of(Severity.LOOK, "services", t("{0} services not started at boot", 2), "shop-sync, minio", "shop-sync", Fix.SERVICES_AT_BOOT,
                        new Item("shop-sync", "Sends the orders to the warehouse", "shop-sync"),
                        new Item("minio", "MinIO", "minio")));
        one.told("apps", of(Severity.LOOK, "apps", t("1 app not in pm2's saved list"), t("gone after a reboot until saved"), "", Fix.PM2_SAVE,
                new Item("shop-worker", "", "pm2:shop-worker")));
        one.told("tasks", of(Severity.FINE, "tasks", t("{0} tasks ran on time", 9), "", "", Fix.NONE));
        one.told("users", Gauge.NONE, List.of(new Moment(ago(52), Moment.Kind.SIGNED_IN, t("{0} signed in", "deploy"), t("from {0}",
                        "198.51.100.24"), "users", "deploy")),
                of(Severity.LOOK, "users", t("the ssh server accepts passwords"), t("{0} signs in with a password only", "sam"), "", Fix.NONE));
        one.told("network", of(Severity.FIX, "network", t("port {0} open to the internet", "6379"), t("no firewall is in front of them"), "6379",
                Fix.NONE));
        one.told("packages", Gauge.NONE, List.of(new Moment(ago(75), Moment.Kind.CHANGED, t("{0} packages updated", 12), t("by itself"),
                        "packages", "")),
                of(Severity.FIX, "packages", t("{0} security updates waiting", 6), "openssl, curl, sudo, libc6", "updates", Fix.NONE,
                        new Item("openssl", "3.5.1-1 → 3.5.4-1", "package:openssl"), new Item("curl", "8.14.1-2 → 8.14.1-2+deb13u2", "package:curl"),
                        new Item("sudo", "1.9.16p2-3 → 1.9.16p2-3+deb13u1", "package:sudo"), new Item("libc6", "2.41-12 → 2.41-12+deb13u1",
                                "package:libc6"), new Item("libssl3t64", "3.5.1-1 → 3.5.4-1", "package:libssl3t64"),
                        new Item("bind9-libs", "9.20.11-4 → 9.20.15-1", "package:bind9-libs")),
                of(Severity.LOOK, "packages", t("the server waits for a restart"), t("new kernel {0}", "6.12.57"), "restart", Fix.NONE));
        return one;
    }

    /** A server of a company, with forty programs on it. */
    static ServerSample company() {
        ServerSample one = shop();
        ServerSample many = new ServerSample(one.server, one.before, one.rooms);
        many.past.addAll(one.past);
        many.answers.putAll(one.answers);
        many.programs(64, (long) (11.2 * GB), service("nginx", 1.8, 74), service("haproxy", 0.9, 48), service("php8.4-fpm", 0.4, 310),
                new Program("pm2:shop-api", 21.4, 1240), new Program("pm2:shop-worker", 7.9, 640), new Program("pm2:shop-admin", 0.2, 210),
                new Program("pm2:shop-mail", 0.1, 120), service("shop-sync", 0.6, 96), service("shop-stock", 0.3, 88),
                service("shop-prices", 0.2, 75), service("shop-reports", 0, 60), service("shop-images", 3.1, 420),
                service("warehouse-gateway", 0.4, 150), service("partner-feed", 0.1, 58), service("chat-server", 0.8, 240),
                service("postgresql", 12.2, 3480), service("mariadb", 1.3, 980), new Program("/system.slice/docker-bbbbbbbbbbbb.scope", 0.6, 420),
                new Program("/system.slice/docker-aaaaaaaaaaaa.scope", 6.1, 2310), service("rabbitmq-server", 1.1, 260),
                service("memcached", 0.1, 66),
                service("minio", 0.3, 180), service("postfix", 0, 24), service("dovecot", 0.1, 31), service("rspamd", 0.2, 170),
                service("ssh", 0.1, 9), service("wg-quick@wg0", 0, 1), service("unbound", 0.1, 38), service("dockerd", 0.7, 190),
                service("containerd", 0.2, 82), service("prometheus", 0.8, 390), service("grafana-server", 0.3, 160), service("loki", 0.4, 130),
                service("prometheus-node-exporter", 0.1, 22), service("fail2ban", 0.1, 44), service("systemd-journald", 0.2, 61),
                service("cron", 0, 3), service("chronyd", 0, 4), service("rsyslog", 0, 7), service("systemd-udevd", 0, 9));
        int[] number = {3001};
        for (String app : List.of("shop-api", "shop-admin", "shop-stock", "shop-prices", "shop-images", "warehouse-gateway", "chat-server")) {
            many.serves(app, List.of(new Port(number[0]++, true)));
        }
        many.serves("nginx", List.of(new Port(80, false), new Port(443, false), new Port(8443, false)));
        many.serves("haproxy", List.of(new Port(8080, false), new Port(9000, false), new Port(9001, false)));
        many.serves("postgresql", List.of(new Port(5432, true)));
        many.serves("mariadb", List.of(new Port(3306, true)));
        many.serves("shop-cache", List.of(new Port(6379, false)));
        many.serves("shop-search", List.of(new Port(7700, true)));
        many.serves("rabbitmq-server", List.of(new Port(5672, true), new Port(15672, false)));
        many.serves("memcached", List.of(new Port(11211, true)));
        many.serves("minio", List.of(new Port(9100, false)));
        many.serves("postfix", List.of(new Port(25, false), new Port(587, false)));
        many.serves("dovecot", List.of(new Port(993, false)));
        many.serves("ssh", List.of(new Port(22, false)));
        many.serves("unbound", List.of(new Port(53, true)));
        many.serves("prometheus", List.of(new Port(9090, true)));
        many.serves("grafana-server", List.of(new Port(3000, false)));
        return many;
    }

    /** A small rented server, seen by an account that is not root. */
    static ServerSample small() {
        ServerSample one = new ServerSample(machine("nell-vps", "Intel Xeon Processor (Skylake)", 1, 2 * GB, 3, (long) (0.9 * GB), 0.08, 41,
                List.of(disk("/", 40, 11.6))), null, null);
        one.curves(4, 0.45);
        one.programs(3, (long) (0.9 * GB), service("mariadb", 0.4, 212), new Program("pm2:shop-web", 1.6, 148), service("nginx", 0.2, 21),
                service("sshd", 0.1, 9), service("systemd-journald", 0.1, 31));
        one.serves("shop-web", List.of(new Port(3000, true)));
        one.serves("mariadb", List.of(new Port(3306, true)));
        one.serves("nginx", List.of(new Port(80, false), new Port(443, false)));
        one.told("disk", of(Severity.FINE, "disk", t("the disks have room"), "/ 29%", "", Fix.NONE));
        one.told("machine", of(Severity.FINE, "machine", t("the machine is well"), t("on time"), "", Fix.NONE));
        one.told("services", running(23), List.of(), of(Severity.FINE, "services", t("every service as it should be"), t("{0} running", 23), "",
                Fix.NONE));
        one.told("apps", of(Severity.FINE, "apps", t("1 app up and saved"), "", "", Fix.NONE));
        one.told("tasks", of(Severity.UNSEEN, "tasks", t("whether the tasks ran"), t("cron log needs root"), "", Fix.NONE));
        one.told("users", of(Severity.UNSEEN, "users", t("whether an account has an empty password"), t("/etc/shadow needs root  ·  {0}",
                t("{0} accounts can sign in", 3)), "", Fix.NONE));
        one.told("network", of(Severity.UNSEEN, "network", t("ports {0} listen on every address", "3080, 5355"), t("{0}: rules need root",
                "ufw"), "3080", Fix.NONE));
        return one;
    }

    /** Nothing to do, and nothing that happened. */
    static ServerSample well() {
        ServerSample one = new ServerSample(machine("db-02", "AMD EPYC 9354P 32-Core Processor", 16, 64 * GB, 11, 31 * GB, 1.72, 88,
                List.of(disk("/", 60, 9), disk("/var/lib/postgresql", 900, 402))),
                new Visits.Visit(ago(70).toEpochMilli(), Map.of("/", 9 * GB, "/var/lib/postgresql", 398 * GB)), List.of());
        one.curves(11, 0.48);
        one.programs(11, 31 * GB, service("postgresql", 9.1, 29_800), service("pgbouncer", 0.8, 48), service("pgbackrest", 0.4, 210),
                service("prometheus-postgres-exporter", 0.1, 39), service("systemd-journald", 0.1, 88), service("chronyd", 0, 4));
        one.serves("postgresql", List.of(new Port(5432, true)));
        one.serves("pgbouncer", List.of(new Port(6432, false)));
        one.told("disk", of(Severity.FINE, "disk", t("the disks have room"), "/ 15%  ·  /var/lib/postgresql 45%", "", Fix.NONE));
        one.told("machine", of(Severity.FINE, "machine", t("the machine is well"), t("never short of memory") + "  ·  " + t("on time"), "",
                Fix.NONE));
        one.told("services", running(31), List.of(), of(Severity.FINE, "services", t("every service as it should be"), t("{0} running", 31), "",
                Fix.NONE));
        one.told("apps");
        one.told("tasks", of(Severity.FINE, "tasks", t("{0} tasks ran on time", 4), "", "", Fix.NONE));
        one.told("users", of(Severity.FINE, "users", t("keys only"), t("{0} accounts can sign in", 2), "", Fix.NONE));
        one.told("network", of(Severity.FINE, "network", t("nothing exposed that should not be"), t("{0} accounts can sign in", 2), "", Fix.NONE));
        one.told("packages", of(Severity.FINE, "packages", t("no security update waiting"), t("{0} other updates when convenient", 3), "", Fix.NONE));
        return one;
    }

    /** Just opened: the first checks answered, and nobody knows yet who uses what. */
    static ServerSample reading() {
        ServerSample one = small();
        List.of("tasks", "users", "network").forEach(one.answers::remove);
        ServerSample now = new ServerSample(one.server, null, null);
        now.past.addAll(one.past.subList(70, 80));
        now.answers.putAll(one.answers);
        return now;
    }

    ServerPage page() {
        ServerPage page = new ServerPage(new ServerPage.Hands() {
            @Override
            public void open(String area, String focus) {
            }

            @Override
            public void openProgram(Usage.What what, String key) {
            }

            @Override
            public void askRoot() {
            }

            @Override
            public void readNow() {
            }

            @Override
            public boolean hardware() {
                return false;
            }
        });
        past.forEach(page::past);
        page.figures(server);
        page.showForPreview(answers, watch, served, before, rooms, true);
        return page;
    }
}
