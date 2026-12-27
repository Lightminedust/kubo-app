package com.kubo.ui.apps;

import com.kubo.apps.AppCommands;
import com.kubo.apps.LifeCommands;
import com.kubo.network.FirewallCommands;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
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
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The servers the previews are drawn with. What PM2, supervisor and the kernel would answer is written out and read
 * by the same parsers as a real answer.
 */
final class AppsSample {

    /** One server: its applications, what happened to them, and its network, null while it is not read. */
    record Server(AppsReport report, Lives lives, NetworkMap network) {

        Server unread() {
            return new Server(report, lives, null);
        }
    }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private final LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);
    private final Instant instant = Instant.now();
    private final List<String> processes = new ArrayList<>();
    private final List<String> sockets = new ArrayList<>();
    private final StringBuilder journal = new StringBuilder();
    private final Map<String, Integer> saved = new HashMap<>();
    private final List<AppProcess> programs = new ArrayList<>();
    private final Map<String, AppLife> told = new HashMap<>();
    private final Map<String, Boolean> auto = new HashMap<>();
    private LocalDateTime booted = now.minusDays(21);
    private int next;

    private AppsSample() {
    }

    // The servers

    /** A shop: what sells, what crashed, what is stopped, what works in the background. */
    static Server shop() {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        sample.web(4);
        LocalDateTime noon = sample.now.minusMinutes(52);
        sample.starts("shop-api", 1, sample.booted.plusSeconds(22));
        sample.reloads("shop-api", 1, sample.now.minusDays(6));
        for (int i = 0; i < 3; i++) {
            sample.falls("shop-api", noon.minusMinutes(4 - i), 1, "", true);
        }
        sample.restarts("shop-api", 1, noon);
        sample.pm2("shop-api", 1, "online", "fork", 23, 264, noon, 5, "/srv/shop/api/dist/main.js", 4000, "");
        sample.listens("0.0.0.0", 4000);
        sample.starts("shop-worker", 1, sample.booted.plusSeconds(22));
        LocalDateTime dead = sample.now.minusHours(2);
        for (int i = 0; i < 16; i++) {
            sample.falls("shop-worker", dead.plusSeconds(i / 3), 1, "", i < 15);
        }
        sample.line(dead.plusSeconds(6), "Script /srv/shop/worker/index.js had too many unstable restarts (16). Stopped. \"errored\"");
        sample.pm2("shop-worker", 1, "errored", "fork", 0, 0, null, 41, "/srv/shop/worker/index.js", 0, "");
        sample.starts("shop-mails", 1, sample.booted.plusSeconds(23));
        sample.grows("shop-mails", sample.now.minusHours(9), 7);
        sample.grows("shop-mails", sample.now.minusHours(3), 7);
        sample.pm2("shop-mails", 1, "online", "fork", 2, 212, sample.now.minusHours(3), 2, "/srv/shop/mails/queue.js", 0,
                ",\"max_memory_restart\":314572800");
        sample.starts("docs", 1, sample.booted.plusSeconds(23));
        sample.stops("docs", 1, sample.now.minusDays(2));
        sample.pm2("docs", 1, "stopped", "fork", 0, 0, null, 0, "/srv/docs/serve.js", 3100, "");
        sample.starts("shop-sync", 1, sample.now.minusDays(1));
        sample.pm2("shop-sync", 1, "online", "fork", 1, 88, sample.now.minusDays(1), 0, "/srv/shop/sync/run.js", 0, "");
        sample.saved.putAll(Map.of("shop-web", 4, "shop-api", 1, "shop-mails", 1, "docs", 0, "shop-worker", 1));

        String since = "uptime 5 days, 2:11:09";
        sample.supervise("shop-queue:shop-queue_00   RUNNING   pid 2210, " + since, 4.2, 96);
        sample.supervise("shop-queue:shop-queue_01   RUNNING   pid 2211, " + since, 2.8, 91);
        sample.supervise("shop-export   STOPPED   Not started", 0, 0);
        sample.auto.putAll(Map.of("shop-queue:shop-queue_00", true, "shop-queue:shop-queue_01", true, "shop-export", false));

        return sample.server(List.of(0.34, 0.21, 0.62, 0.11, 0.08, 0.27, 0.05, 0.78), 5.2, "enabled", """
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("0.0.0.0 22 system sshd", "0.0.0.0 80,443 system nginx", "127.0.0.1 5432 system postgres",
                "127.0.0.1 6379 system redis-server"), List.of("shop.example.com,www.shop.example.com 3000",
                "api.example.com 4000"), List.of("443 > 3000 x12", "443 > 4000 x3", "3000 > 4000 x4", "3000 > 6379 x4",
                "4000 > 5432 x8", "4000 > 6379 x2", "4000 > 443@198.51.100.4,198.51.100.5 x1", "shop-mails > 6379 x1",
                "shop-mails > 587@198.51.100.20 x1"), Edge.OPEN);
    }

    /** One application on a small server, on a port the firewall closes. */
    static Server one() {
        return one(List.of(0.04, 0.07));
    }

    /** The same on the smallest server there is, with one core. */
    static Server smallest() {
        return one(List.of(0.11));
    }

    private static Server one(List<Double> loads) {
        AppsSample sample = new AppsSample();
        sample.booted = sample.now.minusDays(40);
        LocalDateTime first = sample.now.minusDays(12);
        sample.daemon(first);
        sample.starts("Shop", 1, first.plusSeconds(1));
        sample.restarts("Shop", 1, sample.now.minusDays(4));
        sample.pm2("Shop", 1, "online", "fork", 1, 275, sample.now.minusDays(4), 2, "/srv/shop/server.js", 3080, "");
        sample.saved.put("Shop", 1);
        sample.listens("0.0.0.0", 3080);
        return sample.server(loads, 1.1, "disabled", """
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("0.0.0.0 22 system sshd", "0.0.0.0 80,443 system nginx", "127.0.0.1 27017 system mongod",
                "127.0.0.1 6379 system redis-server"), List.of("shop.example.com 3080"), List.of("443 > 3080 x3",
                "3080 > 27017 x6", "3080 > 6379 x2"), Edge.OPEN);
    }

    /** One that has just started: it does not listen yet on the port it is given. Beside it, one that never does. */
    static Server fresh() {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        sample.web(2);
        sample.starts("shop-mails", 1, sample.booted.plusSeconds(23));
        sample.pm2("shop-mails", 1, "online", "fork", 2, 96, sample.booted.plusSeconds(23), 0, "/srv/shop/mails/queue.js", 0, "");
        sample.starts("shop-new", 2, sample.now);
        sample.pm2("shop-new", 2, "online", "cluster", 0, 60, sample.now, 0, "/srv/shop/new/server.js", 3100, "");
        sample.saved.putAll(Map.of("shop-web", 2, "shop-mails", 1, "shop-new", 2));
        return sample.server(List.of(0.34, 0.21, 0.62, 0.11), 2.2, "enabled", """
                Status: active
                [ 1] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("0.0.0.0 80,443 system nginx", "127.0.0.1 6379 system redis-server"),
                List.of("shop.example.com 3000"), List.of("443 > 3000 x3", "3000 > 6379 x2", "shop-new > 6379 x2"), Edge.OPEN);
    }

    /** The same with its port open to one address, for a few hours. */
    static Server named() {
        Server one = one();
        return new Server(one.report(), one.lives(), new AppsSample().network("""
                Status: active
                [ 1] 80,443/tcp                 ALLOW IN    Anywhere
                [ 2] 3080/tcp                   ALLOW IN    203.0.113.44              # kubo until %d
                """.formatted(Instant.now().getEpochSecond() + 11_000), List.of("0.0.0.0 80,443 system nginx",
                "0.0.0.0 3080 pm2 Shop", "127.0.0.1 27017 system mongod"), List.of("shop.example.com 3080"),
                List.of("443 > 3080 x3", "3080 > 27017 x6"), Edge.OPEN));
    }

    /** The same through a tunnel, where no name leads to it but the tunnel's, and its port open to everybody. */
    static Server tunnel() {
        Server one = one();
        AppsSample sample = new AppsSample();
        Edge edge = new Edge(false, "", "", Set.of(), List.of(), List.of(new Edge.Tunnel("cloudflare",
                List.of(new Edge.Passage("shop.example.com", "", 3080)), true)));
        return new Server(one.report(), one.lives(), sample.network("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 3080/tcp                   ALLOW IN    Anywhere
                """, List.of("0.0.0.0 22 system sshd", "0.0.0.0 3080 pm2 Shop", "127.0.0.1 27017 system mongod"), List.of(),
                List.of("3080 > 27017 x6"), edge));
    }

    /** At home, behind a router: a name for everybody, one for the members of a private network, and what the house sees. */
    static Server home() {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        sample.starts("photos", 1, sample.booted.plusSeconds(21));
        sample.pm2("photos", 1, "online", "fork", 6, 412, sample.booted.plusSeconds(21), 0, "/srv/photos/server.js", 3080, "");
        sample.listens("0.0.0.0", 3080);
        sample.listens("0.0.0.0", 3081);
        sample.starts("photos-backup", 1, sample.booted.plusSeconds(22));
        sample.pm2("photos-backup", 1, "online", "fork", 1, 74, sample.booted.plusSeconds(22), 0, "/srv/photos/backup.js", 0, "");
        sample.saved.putAll(Map.of("photos", 1, "photos-backup", 1));
        Edge edge = new Edge(true, "192.168.1.0/24", "192.168.1.1", Set.of(443), List.of(new Edge.Private(Edge.Maker.TAILSCALE,
                "tailscale0", "100.64.0.7", "nas", List.of(new Edge.Passage("nas.example.ts.net", "", 3080)))), List.of());
        return sample.server(List.of(0.11, 0.07, 0.09, 0.05), 3.4, "enabled", """
                Status: active
                [ 1] 80,443/tcp                 ALLOW IN    Anywhere
                [ 2] 3080/tcp                   ALLOW IN    192.168.1.0/24
                [ 3] 3081/tcp                   ALLOW IN    192.168.1.20
                """, List.of("0.0.0.0 80,443 system nginx", "127.0.0.1 5432 system postgres"),
                List.of("photos.example.com 3080"), List.of("443 > 3080 x3", "photos-backup > 3080 x1", "3080 > 5432 x4"), edge);
    }

    /** Everything a company can name an application with. */
    static Server names() {
        AppsSample sample = new AppsSample();
        String name = "shop-administration-api";
        sample.daemon(sample.booted.plusSeconds(20));
        sample.starts(name, 2, sample.booted.plusSeconds(21));
        sample.pm2(name, 2, "online", "cluster", 12, 318, sample.booted.plusSeconds(21), 0,
                "/srv/applications/shop/administration/dist/main.js", 4010, "");
        for (int port : new int[] {4010, 4011, 4012, 9229}) {
            sample.listens(port == 9229 ? "127.0.0.1" : "0.0.0.0", port);
        }
        sample.saved.put(name, 2);
        return sample.server(List.of(0.34, 0.21, 0.62, 0.11), 5.2, "enabled", """
                Status: active
                [ 1] 80,443/tcp                 ALLOW IN    Anywhere
                [ 2] 4010/tcp                   ALLOW IN    203.0.113.44              # kubo until %d
                [ 3] 4012/tcp                   ALLOW IN    Anywhere
                """.formatted(Instant.now().getEpochSecond() + 11_000), List.of("0.0.0.0 80,443 system nginx",
                "127.0.0.1 5432 system postgres", "127.0.0.1 6379 system redis-server"), List.of(
                "administration.shop.example.com 4010", "www.shop-administration.example.com 4010", "admin.example.com 4010",
                "backoffice.example.com 4010"),
                List.of("443 > 4010 x12", "4010 > 5432 x4", "4010 > 6379 x4"), Edge.OPEN);
    }

    /** One application with as many processes as the machine has cores, or more. */
    static Server cluster(int processes) {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        sample.web(processes);
        sample.saved.put("shop-web", processes);
        return sample.server(List.of(0.34, 0.21, 0.62, 0.11, 0.08, 0.27, 0.05, 0.78), 5.2, "enabled", """
                Status: active
                [ 1] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("0.0.0.0 80,443 system nginx", "127.0.0.1 6379 system redis-server"),
                List.of("shop.example.com,www.shop.example.com 3000"), List.of("443 > 3000 x12", "3000 > 6379 x4"), Edge.OPEN);
    }

    /** The server of a company, with forty applications and what a few of them are up to. */
    static Server large() {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        List<String> names = List.of("shop-web", "shop-api", "shop-admin", "shop-search", "shop-cart", "shop-payments",
                "shop-invoices", "shop-mails", "shop-images", "shop-stock", "billing-web", "billing-api", "billing-worker",
                "crm-web", "crm-api", "crm-import", "intranet", "wiki", "tickets-web", "tickets-api", "tickets-mailbox",
                "calendar", "reports", "reports-nightly", "auth", "auth-ldap", "notifications", "push-gateway", "webhooks",
                "feeds", "translations", "status-page", "metrics-relay", "backoffice", "partners-api", "partners-portal");
        List<String> sites = new ArrayList<>();
        List<String> calls = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            int count = name.equals("crm-import") ? 1 : i % 9 == 0 ? 4 : i % 5 == 0 ? 2 : 1;
            LocalDateTime since = sample.now.minusHours(7L + i * 11 % 400);
            boolean works = name.endsWith("worker") || name.endsWith("import") || name.endsWith("nightly") || name.endsWith("mailbox")
                    || name.endsWith("relay") || name.endsWith("mails");
            int port = works ? 0 : 3000 + i;
            sample.starts(name, count, sample.booted.plusSeconds(25));
            if (name.equals("crm-import")) {
                for (int fall = 0; fall < 16; fall++) {
                    sample.falls(name, sample.now.minusMinutes(38), 1, "", fall < 15);
                }
                sample.line(sample.now.minusMinutes(38), "Script /srv/crm-import/index.js had too many unstable restarts (16)."
                        + " Stopped. \"errored\"");
                sample.pm2(name, count, "errored", "fork", 0, 0, null, 16, "/srv/" + name + "/index.js", port, "");
            } else if (name.equals("translations") || name.equals("feeds")) {
                sample.stops(name, count, since);
                sample.pm2(name, count, "stopped", "fork", 0, 0, null, 3, "/srv/" + name + "/index.js", port, "");
            } else {
                if (name.equals("reports")) {
                    sample.falls(name, sample.now.minusHours(1), 0, "SIGKILL", true);
                    since = sample.now.minusHours(1);
                } else {
                    sample.restarts(name, count, since);
                }
                sample.pm2(name, count, "online", count > 1 ? "cluster" : "fork", 1 + i * 7 % 23, 60 + i * 37 % 420, since, i % 6,
                        "/srv/" + name + "/dist/main.js", port, "");
                if (port > 0) {
                    sample.listens(i % 7 == 3 ? "0.0.0.0" : "127.0.0.1", port);
                    if (i % 4 != 1) {
                        sites.add(name + ".example.com " + port);
                        calls.add("443 > " + port + " x" + (1 + i % 5));
                    }
                    calls.add(port + " > 5432 x" + (2 + i % 4));
                }
            }
            if (!name.equals("backoffice")) {
                sample.saved.put(name, count);
            }
        }
        for (String name : List.of("queue-default", "queue-mails", "queue-images", "scheduler")) {
            sample.supervise(name + "   RUNNING   pid " + (5200 + sample.programs.size()) + ", uptime 9 days, 4:20:11", 3, 74);
            sample.auto.put(name, true);
        }
        return sample.server(List.of(0.64, 0.51, 0.72, 0.41, 0.58, 0.67, 0.35, 0.88), 27.4, 32, "enabled", """
                Status: active
                [ 1] 22/tcp                     ALLOW IN    203.0.113.24
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("0.0.0.0 22 system sshd", "0.0.0.0 80,443 system nginx", "127.0.0.1 5432 system postgres",
                "127.0.0.1 6379 system redis-server"), sites, calls, Edge.OPEN);
    }

    /** Four processes of one application, one of which does not start any more. */
    static Server partly() {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        LocalDateTime dead = sample.now.minusMinutes(14);
        sample.starts("shop-web", 4, sample.booted.plusSeconds(21));
        sample.next = 2;
        for (int i = 0; i < 16; i++) {
            sample.falls("shop-web", dead.plusSeconds(i / 3), 1, "", i < 15);
        }
        sample.line(dead.plusSeconds(6), "Script /srv/shop/web/server.js had too many unstable restarts (16). Stopped. \"errored\"");
        sample.next = 0;
        for (int i = 0; i < 4; i++) {
            sample.pm2("shop-web", 1, i == 2 ? "errored" : "online", "cluster", i == 2 ? 0 : 14, i == 2 ? 0 : 182, i == 2 ? null
                    : sample.booted.plusSeconds(21), i == 2 ? 16 : 0, "/srv/shop/web/server.js", 3000, "");
        }
        sample.listens("127.0.0.1", 3000);
        sample.saved.put("shop-web", 4);
        return sample.server(List.of(0.34, 0.21, 0.62, 0.11), 2.2, "enabled", """
                Status: active
                [ 1] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("0.0.0.0 80,443 system nginx", "127.0.0.1 6379 system redis-server"),
                List.of("shop.example.com 3000"), List.of("443 > 3000 x12", "3000 > 6379 x4"), Edge.OPEN);
    }

    /** What a simple account reads: supervisor answers to root only, and so does the firewall. */
    static Server locked() {
        AppsSample sample = new AppsSample();
        sample.daemon(sample.booted.plusSeconds(20));
        sample.web(2);
        sample.saved.put("shop-web", 2);
        sample.starts("shop-admin", 1, sample.booted.plusSeconds(22));
        sample.pm2("shop-admin", 1, "online", "fork", 1, 96, sample.booted.plusSeconds(22), 0, "/srv/shop/admin.js", 3080, "");
        sample.saved.put("shop-admin", 1);
        sample.listens("0.0.0.0", 3080);
        Server read = sample.server(List.of(0.34, 0.21), 2.2, "enabled", "ERROR: You need to be root to run this script",
                List.of("0.0.0.0 80,443 system nginx"), List.of("shop.example.com 3000"), List.of(), Edge.OPEN);
        AppsReport report = read.report();
        return new Server(new AppsReport(true, true, report.apps(), report.cores(), report.memoryTotal(), report.memoryUsed(),
                report.boot(), List.of("supervisor: needs root"), report.host(), report.coreLoads(), report.load(),
                report.dropped()), read.lives(), read.network());
    }

    /** PM2 with nothing to run yet. */
    static Server idle() {
        return idle(List.of());
    }

    /** The server restarted, PM2 did not start with it, and nobody brought its applications back. */
    static Server restarted() {
        return idle(List.of("shop-web", "shop-api", "shop-worker", "shop-mails", "shop-sync", "docs"));
    }

    private static Server idle(List<String> dropped) {
        AppsReport read = one().report();
        return new Server(new AppsReport(true, false, List.of(), read.cores(), read.memoryTotal(), read.memoryUsed(), "absent",
                List.of(), read.host(), read.coreLoads(), read.load(), dropped), Lives.NONE, null);
    }

    /** Neither PM2 nor supervisor. */
    static Server empty() {
        return new Server(new AppsReport(false, false, List.of(), 4, 4L << 30, 1L << 30, "", List.of()), Lives.NONE, null);
    }

    /** What everybody comes for, on as many processes as wanted. */
    private void web(int count) {
        starts("shop-web", count, booted.plusSeconds(21));
        reloads("shop-web", count, now.minusDays(3).minusHours(4));
        pm2("shop-web", count, "online", count > 1 ? "cluster" : "fork", 14, 182, now.minusDays(3).minusHours(4), 2,
                "/srv/shop/web/server.js", 3000, "");
        listens("127.0.0.1", 3000);
    }

    // What PM2 writes

    private void line(LocalDateTime at, String said) {
        journal.append(at.format(STAMP)).append(": PM2 log: ").append(said).append('\n');
    }

    private void daemon(LocalDateTime at) {
        line(at, "--- New PM2 Daemon started ----------------------------------------------------");
    }

    private void starts(String name, int count, LocalDateTime at) {
        for (int i = 0; i < count; i++) {
            line(at, "App [" + name + ":" + (next + i) + "] starting in -" + (count > 1 ? "cluster" : "fork") + " mode-");
        }
    }

    private void falls(String name, LocalDateTime at, int code, String signal, boolean again) {
        line(at, "App [" + name + ":" + next + "] exited with code [" + code + "] via signal ["
                + (signal.isEmpty() ? "SIGINT" : signal) + "]");
        if (again) {
            starts(name, 1, at);
        }
    }

    private void stops(String name, int count, LocalDateTime at) {
        for (int i = 0; i < count; i++) {
            line(at, "Stopping app:" + name + " id:" + (next + i));
            line(at, "App [" + name + ":" + (next + i) + "] exited with code [0] via signal [SIGINT]");
        }
    }

    private void restarts(String name, int count, LocalDateTime at) {
        stops(name, count, at);
        starts(name, count, at);
    }

    private void reloads(String name, int count, LocalDateTime at) {
        for (int i = 0; i < count; i++) {
            line(at, "App [" + name + ":" + (next + i) + "] starting in -cluster mode-");
            line(at, "Stopping app:" + name + " id:_old_" + (next + i));
            line(at, "App [" + name + ":_old_" + (next + i) + "] exited with code [0] via signal [SIGINT]");
        }
    }

    private void grows(String name, LocalDateTime at, int by) {
        line(at, "[PM2][WORKER] Process " + next + " restarted because it exceeds --max-memory-restart value (current_memory="
                + (314572800L + by) + " max_memory_limit=314572800 [octets])");
        restarts(name, 1, at);
    }

    private void pm2(String name, int count, String status, String mode, double cpu, long memory, LocalDateTime since,
                     int restarts, String script, int port, String more) {
        String folder = script.substring(0, script.lastIndexOf('/'));
        long started = since == null ? 0 : instant.minusSeconds(ChronoUnit.SECONDS.between(since, now)).toEpochMilli();
        for (int i = 0; i < count; i++) {
            int id = next++;
            String log = "/home/nell/.pm2/logs/" + name + (count > 1 ? "-%s-" + id : "-%s") + ".log";
            processes.add("{\"pid\":" + (status.equals("online") ? 1400 + id : 0) + ",\"name\":\"" + name + "\",\"pm_id\":" + id
                    + ",\"monit\":{\"memory\":" + (memory << 20) * (100 + i * 7 % 23) / 100 + ",\"cpu\":"
                    + Math.round(cpu * (70 + i * 31 % 60) / 100) + "},\"pm2_env\":{\"status\":\"" + status + "\",\"exec_mode\":\""
                    + mode + "_mode\",\"NODE_APP_INSTANCE\":" + i + ",\"restart_time\":" + restarts + ",\"pm_uptime\":" + started
                    + ",\"pm_exec_path\":\"" + script + "\",\"pm_cwd\":\"" + folder + "\",\"exec_interpreter\":\"node\""
                    + ",\"pm_out_log_path\":\"" + log.formatted("out") + "\",\"pm_err_log_path\":\"" + log.formatted("error")
                    + "\",\"version\":\"1.8.2\"" + more + ",\"env\":{" + (port > 0 ? "\"PORT\":\"" + port + "\"" : "") + "}}}");
        }
    }

    /** The port the last application added listens on: PM2 itself holds it for a cluster. */
    private void listens(String address, int port) {
        String last = processes.get(processes.size() - 1);
        boolean cluster = last.contains("cluster_mode");
        sockets.add("LISTEN 0 511 " + address + ":" + port + " 0.0.0.0:* users:((\"" + (cluster ? "PM2 v5.4.2: God\",pid=900"
                : "node\",pid=" + last.substring(7, last.indexOf(','))) + ",fd=21))");
    }

    private void supervise(String row, double cpu, long memory) {
        for (AppProcess one : AppCommands.parseSupervisor(row, instant)) {
            programs.add(new AppProcess(one.manager(), one.app(), one.id(), one.instance(), one.status(), one.pid(), cpu,
                    memory << 20, one.since(), 0, one.mode(), "", "", "", "", "", 0, ""));
        }
    }

    // Reading it

    private Server server(List<Double> loads, double used, String boot, String ufw, List<String> ports, List<String> sites,
                          List<String> calls, Edge edge) {
        return server(loads, used, 8, boot, ufw, ports, sites, calls, edge);
    }

    private Server server(List<Double> loads, double used, int memory, String boot, String ufw, List<String> ports,
                          List<String> sites, List<String> calls, Edge edge) {
        List<AppProcess> all = new ArrayList<>(AppCommands.parsePm2("[" + String.join(",", processes) + "]"));
        all.addAll(programs);
        List<App> apps = AppCommands.group(all, AppCommands.parseSockets(String.join("\n", sockets)), saved);
        AppsReport report = new AppsReport(true, !programs.isEmpty(), apps, loads.size(), (long) memory << 30,
                (long) (used * (1L << 30)), boot, List.of(), new AppsReport.Host("nell", "/home/nell",
                "/home/nell/.nvm/versions/node/v20.11.0/bin/pm2", "/home/nell/.nvm/versions/node/v20.11.0/bin/node"), loads, 1.42,
                AppCommands.dropped(saved, all));
        List<LifeCommands.Event> events = LifeCommands.parsePm2(journal.toString());
        for (App app : apps) {
            told.put(app.key(), app.manager() == Manager.PM2 ? LifeCommands.life(Set.of(app.name()), events, booted)
                    : AppLife.NONE);
        }
        Lives lives = new Lives(told, OffsetDateTime.now(), instant, booted, auto, "enabled");
        List<String> held = new ArrayList<>(ports);
        for (App app : apps) {
            app.ports().forEach(port -> held.add(port.address() + " " + port.port() + " pm2 " + app.name()));
        }
        return new Server(report, lives, network(ufw, held, sites, calls, edge));
    }

    /**
     * What the network screen reads of it.
     *
     * @param ports "0.0.0.0 80,443 system nginx"
     * @param sites "shop.example.com,www.shop.example.com 3000", which nginx sends to that port
     * @param calls "443 > 3000 x12" from the port or the name of who calls, "4000 > 443@198.51.100.4 x1" to what is outside
     */
    private NetworkMap network(String ufw, List<String> ports, List<String> sites, List<String> calls, Edge edge) {
        Firewall firewall = FirewallCommands.parseUfw(ufw);
        List<Vhost> names = sites.stream().map(site -> site.split(" ")).map(site -> new Vhost(List.of(site[0].split(",")),
                List.of(443), true, List.of(new Vhost.ProxyTarget("http://127.0.0.1:" + site[1], "127.0.0.1",
                Integer.parseInt(site[1]))), "", "")).toList();
        List<Endpoint> doors = new ArrayList<>();
        for (String line : ports) {
            String[] one = line.split(" ");
            int pid = 600 + Math.floorMod(one[3].hashCode(), 9000);
            for (String number : one[1].split(",")) {
                int port = Integer.parseInt(number);
                ListeningSocket socket = new ListeningSocket(new ListeningPort(Protocol.TCP, one[0], port, one[3]), pid);
                doors.add(new Endpoint(socket, new ServiceOwner(ServiceOwner.Kind.valueOf(one[2].toUpperCase(java.util.Locale.ROOT)),
                        one[3], "", one[3], pid), names.stream().filter(name -> name.proxyTargets().stream()
                        .anyMatch(to -> to.port() == port)).toList(), Endpoint.reachOf(socket, firewall)));
            }
        }
        Programs known = new Programs(doors, new Kin(Map.of(), List.of()));
        List<Talks.Call> inside = new ArrayList<>();
        List<Talks.Away> away = new ArrayList<>();
        for (String call : calls) {
            String[] one = call.split(" ");
            Program from = one[0].matches("[0-9]+") ? known.at(Integer.parseInt(one[0])).orElseThrow()
                    : new Program(ServiceOwner.Kind.PM2, one[0], 0);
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
        List<Talks.Visit> visits = known.at(443).stream().map(proxy -> new Talks.Visit("203.0.113.17", "",
                Naming.Place.INTERNET, proxy, 443, 9)).toList();
        return new NetworkMap(firewall, names, doors.stream().map(edge::judge).toList(), List.of(), List.of(), List.of(),
                Identity.empty(), Map.of(), List.of(), List.of(), Naming.of(Identity.empty(), List.of()), edge, List.of(),
                new Talks(visits, inside, away));
    }

    /** A reading every five seconds for five minutes, each process wandering around what it uses now. */
    static void past(ProcessHistory history, AppsReport report) {
        Instant now = Instant.now();
        for (App app : report.apps()) {
            for (AppProcess process : app.processes()) {
                java.util.Random random = new java.util.Random(app.name().hashCode() * 31L + process.instance());
                double drift = 0;
                for (int back = 66; back > 0; back--) {
                    drift = drift * 0.8 + (random.nextDouble() - 0.5) * 0.7;
                    double burst = random.nextInt(14) == 0 ? 1.4 : 0;
                    double cpu = process.online() ? Math.max(0.4, process.cpu() * (0.8 + drift + burst)) : 0;
                    history.add(app, process, new ProcessHistory.Sample(now.minusSeconds(back * 5L), cpu,
                            Math.round(process.memory() * (1 - back / 66.0 * 0.12))));
                }
            }
        }
    }
}
