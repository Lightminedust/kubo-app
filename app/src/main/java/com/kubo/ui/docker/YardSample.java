package com.kubo.ui.docker;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.ContainerStats;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.Way;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Invented servers for the previews of the Docker screen: a shop with a blog, one with too many containers, one with hardly any. */
final class YardSample {

    static final Instant NOW = LocalDateTime.parse("2026-11-17T14:32:10").atZone(ZoneId.systemDefault()).toInstant();
    private static final long MB = 1 << 20;

    private final List<Box> boxes = new ArrayList<>();
    private final List<BoxTalks.Call> calls = new ArrayList<>();
    private final List<BoxTalks.Away> away = new ArrayList<>();
    private final List<BoxTalks.Came> came = new ArrayList<>();
    private final List<DockerDisk.Volume> volumes = new ArrayList<>();
    private final Map<String, DockerImage> images = new HashMap<>();
    private final List<Way> ways = new ArrayList<>();
    private final List<Stack> asleep = new ArrayList<>();
    private final Map<String, Long> logs = new HashMap<>();
    private final List<Around.Event> events = new ArrayList<>();
    private final List<Integer> let = new ArrayList<>(List.of(22, 443));
    private List<String> addresses = List.of("203.0.113.10");
    private Pulse.Machine machine = new Pulse.Machine(8192 * MB, 5840 * MB, 4, 1.4, 18 * 86400);
    private long volume;
    private int count;

    /** One container being described. */
    static final class Making {
        private final YardSample of;
        private final String stack;
        private final String service;
        private final String image;
        private ContainerState state = ContainerState.RUNNING;
        private Health health = Health.NONE;
        private double memory;
        private double cores;
        private long limit;
        private double coreLimit;
        private int restarts;
        private int code;
        private int failing;
        private String said = "";
        private boolean killed;
        private String policy = "unless-stopped";
        private String most = "10m";
        private String version = "";
        private String id = "";
        private double hours = 76;
        private int variables = 3;
        private boolean privileged;
        private String mode = "";
        private String called = "";
        private String user = "";
        private final List<Mount> mounts = new ArrayList<>();
        private final List<PortMapping> ports = new ArrayList<>();
        private final List<String> needs = new ArrayList<>();

        private Making(YardSample of, String stack, String service, String image) {
            this.of = of;
            this.stack = stack;
            this.service = service;
            this.image = image;
        }

        Making takes(double megabytes, double cores) {
            memory = megabytes * MB;
            this.cores = cores;
            return this;
        }

        Making atMost(double megabytes, double cores) {
            limit = (long) (megabytes * MB);
            coreLimit = cores;
            return this;
        }

        Making is(ContainerState state, Health health) {
            this.state = state;
            this.health = health;
            return this;
        }

        Making again(int restarts, int code) {
            state = ContainerState.RESTARTING;
            this.restarts = restarts;
            this.code = code;
            return this;
        }

        Making unwell(int failing, String said) {
            health = Health.UNHEALTHY;
            this.failing = failing;
            this.said = said;
            return this;
        }

        Making ended(int code, boolean killed) {
            state = ContainerState.EXITED;
            this.code = code;
            this.killed = killed;
            return this;
        }

        Making policy(String policy) {
            this.policy = policy;
            return this;
        }

        Making endless(double megabytes) {
            most = "";
            of.logs.put(name(), (long) (megabytes * MB));
            return this;
        }

        Making since(double hours) {
            this.hours = hours;
            return this;
        }

        Making variables(int variables) {
            this.variables = variables;
            return this;
        }

        Making user(String user) {
            this.user = user;
            return this;
        }

        /** The network it was made on, when it is on another now. */
        Making born(String network) {
            mode = network;
            return this;
        }

        Making named(String name) {
            called = name;
            return this;
        }

        Making open(String address, int port, int inside) {
            ports.add(PortMapping.published(address, port, inside, "tcp"));
            return this;
        }

        Making everybody(int port, int inside) {
            return open("0.0.0.0", port, inside);
        }

        Making here(int port, int inside) {
            return open("127.0.0.1", port, inside);
        }

        Making keeps(String volume, String at, double megabytes) {
            mounts.add(new Mount("volume", volume, at, true));
            of.volumes.add(new DockerDisk.Volume(volume, megabytes < 0 ? -1 : (long) (megabytes * MB), 1));
            return this;
        }

        Making folder(String source, String at, boolean writes) {
            mounts.add(new Mount("bind", source, at, writes));
            return this;
        }

        Making needs(String... services) {
            needs.addAll(List.of(services));
            return this;
        }

        private String name() {
            return !called.isEmpty() ? called : stack.isEmpty() ? service : stack + "-" + service + "-1";
        }

        String add() {
            String name = name();
            id = String.format(Locale.ROOT, "%012x", 0xa3f9c21be0d1L + 7919L * of.count++ * 104729);
            Instant started = NOW.minusSeconds((long) (hours * 3600));
            boolean runs = state == ContainerState.RUNNING || state == ContainerState.PAUSED;
            String folder = "/srv/" + stack;
            BoxFacts.Place place = stack.isEmpty() ? BoxFacts.Place.HAND
                    : new BoxFacts.Place(stack, service, folder, List.of(folder + "/compose.yml"), needs, false);
            BoxFacts.Life life = new BoxFacts.Life(started.minusSeconds(2), started, runs ? null : NOW.minusSeconds(3600), code, killed, "",
                    restarts, failing, said, policy);
            String network = stack.isEmpty() ? "bridge" : stack + "_default";
            BoxFacts facts = new BoxFacts(id, name, runs ? 2000 + of.count : 0, image, "sha256:" + Integer.toHexString(image.hashCode()), version,
                    place, life, new BoxFacts.Rights(limit, coreLimit, privileged, mode, user), List.of(new BoxFacts.Plug(network,
                    runs ? "172.18.0." + (1 + of.count) : "", "", "172.18.0.1")), mounts, ports, variables,
                    new BoxFacts.Log("json-file", most, most.isEmpty() ? "" : "3", "/var/lib/docker/containers/" + id + "/" + id + "-json.log"));
            ContainerStats stats = runs ? new ContainerStats(cores * 100, (long) memory, limit > 0 ? limit : of.machine.memory(),
                    memory * 100 / of.machine.memory()) : null;
            String status = runs ? "Up 3 days" : "Exited (" + code + ") 1 hour ago";
            of.boxes.add(new Box(new DockerContainer(id, name, image, state, health, status, stack, stack.isEmpty() ? "" : service, ports, stats),
                    facts));
            Long log = of.logs.remove(name);
            if (log != null) {
                of.logs.put(id, log);
            }
            of.images.computeIfAbsent(image, its -> new DockerImage("sha256:" + Integer.toHexString(its.hashCode()), Box.bare(its), Box.tag(its),
                    180 * MB + Math.abs(its.hashCode() % 300) * MB, "3 weeks ago", false, 90 * MB));
            return name;
        }
    }

    Making make(String stack, String service, String image) {
        return new Making(this, stack, service, image);
    }

    YardSample call(String from, String to, int port, int open) {
        calls.add(new BoxTalks.Call(from, to, port, open, 0));
        return this;
    }

    YardSample cut(String from, String to, int port) {
        calls.add(new BoxTalks.Call(from, to, port, 0, 3));
        return this;
    }

    YardSample name(String host, String by, String through, String container, int port, int door) {
        ways.add(new Way(host, by, through, container, container + ":" + port, port, true, door));
        return this;
    }

    private Around around(boolean root) {
        List<FirewallRule> rules = new ArrayList<>();
        for (int port : let) {
            rules.add(new FirewallRule(rules.size() + 1, port + "/tcp", FirewallRule.Action.ALLOW, "Anywhere", false, List.of(port)));
        }
        Firewall wall = root ? new Firewall(Firewall.Kind.UFW, Firewall.State.ACTIVE, rules, new Firewall.Defaults("deny", "allow", "deny"))
                : Firewall.of(Firewall.Kind.UFW, Firewall.State.UNREADABLE);
        return new Around(root, wall, false, root ? logs : Map.of(), "/var/lib/docker", 81_920 * MB, 31_000 * MB, addresses,
                NOW.minusSeconds(18 * 86400), events);
    }

    Yard yard(boolean root) {
        long size = images.values().stream().mapToLong(DockerImage::sizeBytes).sum();
        List<DockerImage> all = new ArrayList<>(images.values());
        all.sort(java.util.Comparator.comparing(DockerImage::repository));
        all.add(new DockerImage("sha256:old1", "registry.example.com/shop/api", "1.2", 412 * MB, "4 months ago", false, 230 * MB)
                .named(List.of("registry.example.com/shop/api:stable")));
        all.add(new DockerImage("sha256:old2", "<none>", "<none>", 388 * MB, "5 months ago", true, 388 * MB));
        return new Yard(boxes, machine, machine.busy(), new BoxTalks(calls, away, came), around(root), new DockerDisk(all, volumes, 1200 * MB,
                2100 * MB, true), ways, asleep, NOW);
    }

    // The servers

    /** What the approved picture shows. */
    static YardSample shop() {
        YardSample s = new YardSample();
        String web = s.make("shop", "web", "nginx:1.27").takes(64, 0.03).everybody(443, 443).everybody(80, 80).folder("/srv/shop/site",
                "/usr/share/nginx/html", false).needs("api").is(ContainerState.RUNNING, Health.HEALTHY).add();
        String api = s.make("shop", "api", "registry.example.com/shop/api:1.4").takes(1100, 0.12).atMost(1900, 0).endless(2100)
                .keeps("shop_uploads", "/data/uploads", 3400).folder("/srv/shop/conf", "/app/conf", false).variables(13).needs("db", "cache")
                .is(ContainerState.RUNNING, Health.HEALTHY).add();
        String worker = s.make("shop", "worker", "registry.example.com/shop/worker:1.4").again(14, 1).since(1).needs("cache").add();
        String db = s.make("shop", "db", "postgres:16.3").takes(512, 0.05).atMost(1900, 0).keeps("shop_pg-data", "/var/lib/postgresql/data", 1200)
                .is(ContainerState.RUNNING, Health.HEALTHY).variables(5).user("postgres").add();
        String cache = s.make("shop", "cache", "redis:7.4").takes(24, 0.01).add();
        String blog = s.make("blog", "web", "ghost:5.96").takes(1700, 0.88).atMost(1900, 0).everybody(8443, 2368).unwell(3, "502 on /")
                .keeps("blog_content", "/var/lib/ghost/content", 1900).needs("db").add();
        String mysql = s.make("blog", "db", "mysql:8.4").takes(410, 0.09).keeps("blog_mysql", "/var/lib/mysql", 640).add();
        s.make("", "portainer", "portainer/portainer-ce:2.21").takes(60, 0.01).everybody(9443, 9443).keeps("portainer", "/data", 12)
                .folder("/var/run/docker.sock", "/var/run/docker.sock", true).add();
        s.make("", "kuma", "louislam/uptime-kuma:1.23").born("old_default").takes(140, 0.02).here(3001, 3001).policy("no").since(300)
                .keeps("9f2c41d07e3b8a65c4d1f0e29b7a83c65d2e1f4a7b8c9d0e1f2a3b4c5d6e7f80", "/app/data", 86).add();
        s.make("", "sandbox", "alpine:3.20").ended(0, false).policy("no").add();
        String grafana = s.make("metrics", "grafana", "grafana/grafana:11.2").takes(180, 0.04).here(3000, 3000).needs("prometheus").add();
        String prometheus = s.make("metrics", "prometheus", "prom/prometheus:v2.54").takes(620, 0.06).keeps("metrics_metrics", "/prometheus",
                2100).needs("node").add();
        String node = s.make("metrics", "node", "prom/node-exporter:v1.8").takes(14, 0).add();
        s.call(web, api, 3000, 6).call(api, db, 5432, 12).call(api, cache, 6379, 3).cut(worker, cache, 6379).call(blog, mysql, 3306, 4)
                .call(grafana, prometheus, 9090, 2).call(prometheus, node, 9100, 1);
        s.away.add(new BoxTalks.Away(api, "198.51.100.24", 443, false, 2, 0));
        s.came.add(new BoxTalks.Came(web, "192.0.2.41", 443, 9));
        s.name("shop.example.com", "nginx", web, web, 80, 0).name("blog.example.com", "nginx", "", blog, 2368, 8443);
        s.let.add(8443);
        s.asleep.add(Stack.asleep("wiki", "/srv/wiki", List.of("/srv/wiki/compose.yml")));
        s.happened(web, api, worker, blog);
        return s;
    }

    private void happened(String web, String api, String worker, String blog) {
        Instant noon = NOW.minusSeconds(5700);
        events.add(new Around.Event(NOW.minusSeconds(90_000), Around.What.OUT_OF_MEMORY, blog, "ghost:5.96", 137));
        events.add(new Around.Event(NOW.minusSeconds(19_200), Around.What.UNWELL, blog, "ghost:5.96", 0));
        events.add(new Around.Event(noon, Around.What.GONE, api, "registry.example.com/shop/api:1.3", 0));
        events.add(new Around.Event(noon.plusSeconds(3), Around.What.MADE, api, "registry.example.com/shop/api:1.4", 0));
        events.add(new Around.Event(noon.plusSeconds(4), Around.What.STARTED, api, "registry.example.com/shop/api:1.4", 0));
        for (int i = 14; i > 0; i--) {
            events.add(new Around.Event(NOW.minusSeconds(i * 60L), Around.What.ENDED, worker, "registry.example.com/shop/worker:1.4", 1));
        }
    }

    static List<Moment> noted() {
        return List.of(new Moment(NOW.minusSeconds(5696), Moment.What.UPDATED, "api", "shop", "1.3 → 1.4", 4));
    }

    /** One proxy in front of everything, as many do at home and at work. */
    static YardSample proxy() {
        YardSample s = new YardSample();
        String traefik = s.make("proxy", "traefik", "traefik:3.1").takes(90, 0.02).everybody(443, 443).everybody(80, 80)
                .folder("/var/run/docker.sock", "/var/run/docker.sock", false).folder("/srv/proxy/letsencrypt", "/letsencrypt", true).add();
        String cloud = s.make("cloud", "nextcloud", "nextcloud:30").takes(420, 0.1).keeps("cloud_files", "/var/www/html", 212_000).needs("db",
                "cache").add();
        String db = s.make("cloud", "db", "mariadb:11.4").takes(260, 0.02).keeps("cloud_db", "/var/lib/mysql", 1800).add();
        String cache = s.make("cloud", "cache", "redis:7-alpine").takes(18, 0).add();
        s.make("cloud", "cron", "nextcloud:30").takes(30, 0).needs("db", "cache").add();
        String jelly = s.make("films", "jellyfin", "jellyfin/jellyfin:10.10").takes(1400, 1.2).keeps("films_config", "/config", 940)
                .folder("/mnt/media/films", "/media", true).folder("/mnt/media/series", "/series", true).folder("/mnt/media/music", "/music", true)
                .add();
        String vault = s.make("", "vaultwarden", "vaultwarden/server:1.32").takes(48, 0).keeps("vaultwarden", "/data", 8).add();
        s.make("", "watch-the-house-assistant", "ghcr.io/home-assistant/home-assistant:2026.11").takes(610, 0.08).open("192.168.1.20", 8123, 8123)
                .folder("/srv/home", "/config", true).add();
        s.call(traefik, cloud, 80, 8).call(traefik, jelly, 8096, 2).call(traefik, vault, 80, 0).call(cloud, db, 3306, 5).call(cloud, cache, 6379, 2)
                .call("cloud-cron-1", db, 3306, 0).call("cloud-cron-1", cache, 6379, 0);
        s.name("cloud.example.com", "traefik", traefik, cloud, 80, 0).name("films.example.com", "traefik", traefik, jelly, 8096, 0)
                .name("vault.example.com", "traefik", traefik, vault, 80, 0);
        s.addresses = List.of("192.168.1.20");
        s.machine = new Pulse.Machine(16_384 * MB, 7200 * MB, 8, 1.9, 40 * 86400);
        return s;
    }

    /** Fifty eight of them, in fifteen stacks. */
    static YardSample crowd() {
        YardSample s = shop();
        s.machine = new Pulse.Machine(65_536 * MB, 50_000 * MB, 16, 6.2, 90 * 86400);
        Object[][] stacks = {
                {"crm", 1, "crm.example.com", 5100, "app", "db", "cache", "jobs"}, {"forge", 1, "git.example.com", 4200, "gitea", "db", "runner"},
                {"mail", 1, "mail.example.com", 3400, "front", "smtp", "imap", "spam", "admin", "webmail"},
                {"wiki", 1, "wiki.example.com", 1100, "outline", "db"}, {"cloud", 1, "cloud.example.com", 2600, "app", "db", "cache", "cron", "push"},
                {"stats", 1, "stats.example.com", 900, "plausible", "clickhouse", "db"},
                {"search", 0, "", 11000, "elastic", "kibana", "ingest"}, {"queues", 0, "", 1500, "rabbitmq", "ui"},
                {"data", 0, "", 8000, "postgres", "pgbouncer", "replica"}, {"backups", 0, "", 40, "restic"}};
        int port = 8001;
        for (Object[] one : stacks) {
            String stack = (String) one[0];
            boolean open = (int) one[1] == 1;
            for (int i = 4; i < one.length; i++) {
                Making making = s.make(stack, (String) one[i], "registry.example.com/" + stack + "/" + one[i] + ":" + (i - 1) + ".2");
                making.takes((int) one[3] / (double) (one.length - 4), 0.05 * i);
                if (i == 4 && !stack.equals("backups")) {
                    if (open) {
                        making.everybody(port, 80);
                        s.let.add(port++);
                    } else {
                        making.here(stack.equals("search") ? 9200 : stack.equals("queues") ? 15672 : 5432, 80);
                    }
                }
                if (stack.equals("cloud") && one[i].equals("cron")) {
                    making.is(ContainerState.RUNNING, Health.STARTING).since(0.1);
                }
                String name = making.add();
                if (i == 4 && open) {
                    s.name((String) one[2], "nginx", "", name, 80, 0);
                }
            }
        }
        for (String name : List.of("old-api", "old-web", "test-db", "scratch")) {
            s.make("old", name, "registry.example.com/old/" + name + ":0.9").ended(0, false).add();
        }
        return s;
    }

    /** A small server of one's own. */
    static YardSample few() {
        YardSample s = new YardSample();
        s.machine = new Pulse.Machine(4096 * MB, 1640 * MB, 2, 0.2, 9 * 86400);
        String n8n = s.make("auto", "n8n", "n8nio/n8n:1.68").takes(620, 0.08).everybody(443, 5678).keeps("auto_n8n", "/home/node/.n8n", 64)
                .endless(710).needs("db").add();
        String db = s.make("auto", "db", "postgres:16.4").takes(240, 0.03).keeps("auto_pg-data", "/var/lib/postgresql/data", 210).add();
        String vault = s.make("", "vault", "vaultwarden/server:1.32").takes(90, 0.01).everybody(8443, 80).policy("no").since(400)
                .keeps("vault", "/data", 8).add();
        s.make("", "sandbox", "alpine:3.20").ended(0, false).policy("no").add();
        s.call(n8n, db, 5432, 3);
        s.name("auto.example.com", "nginx", "", n8n, 5678, 0).name("vault.example.com", "nginx", "", vault, 80, 0);
        s.let.add(8443);
        return s;
    }
}
