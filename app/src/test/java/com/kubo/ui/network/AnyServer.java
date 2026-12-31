package com.kubo.ui.network;

import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Endpoint.Reach;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.network.ServerLines.Also;
import com.kubo.ui.network.ServerLines.Group;
import com.kubo.ui.network.ServerLines.Kind;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Out;
import com.kubo.ui.network.ServerLines.Place;
import com.kubo.ui.network.ServerLines.Within;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Servers made up for the pictures to be checked on: told line by line, or drawn at random. */
final class AnyServer {

    /** What stands for the network a group is of, when it has one. */
    record Door(String name) {
    }

    private final List<Group> groups = new ArrayList<>();
    private final List<Link> links = new ArrayList<>();
    private final List<Integer> outs = new ArrayList<>();

    /** @param lines each as "nginx:443", more ports after commas, or a name alone for what listens on nothing */
    AnyServer group(Kind kind, String... lines) {
        return add(kind, null, lines);
    }

    /** What a tunnel or a private network publishes. */
    AnyServer door(Kind kind, String name, String... lines) {
        return add(kind, new Door(name), lines);
    }

    /** Who is on a network that was set apart; "+shop" is somebody it only names. */
    AnyServer network(String name, String... lines) {
        return add(Kind.NETWORK, new Door(name), lines);
    }

    private AnyServer add(Kind kind, Object of, String... lines) {
        List<Line> all = new ArrayList<>();
        boolean boxes = kind == Kind.DOCKER || kind == Kind.NETWORK;
        for (String line : lines) {
            String[] parts = line.split(":");
            boolean named = parts[0].startsWith("+");
            Program program = of != null && !boxes ? null : boxes ? Program.container(named ? parts[0].substring(1) : parts[0])
                    : new Program(ServiceOwner.Kind.SYSTEM, parts[0], 0);
            if (parts.length == 1) {
                all.add(new Line(named ? new Also(List.of(program)) : program == null ? new Door(parts[0]) : program, program, 0,
                        List.of()));
                continue;
            }
            List<Endpoint> ports = Arrays.stream(parts[1].split(",")).map(port -> port(kind, program,
                    Integer.parseInt(port))).toList();
            all.add(new Line(boxes ? new Within(program, ports.get(0).port()) : ports.get(0), program,
                    ports.get(0).port(), ports.subList(1, ports.size())));
        }
        groups.add(new Group(kind, of, all));
        return this;
    }

    private static Endpoint port(Kind kind, Program program, int port) {
        ServiceOwner owner = new ServiceOwner(program.kind(), program.name(), "", program.name(), 700);
        Reach reach = switch (kind) {
            case EXPOSED, OPEN -> Reach.OPEN;
            case LAN -> Reach.LAN;
            case TRUSTED -> Reach.TRUSTED;
            case UNREAD -> Reach.UNKNOWN;
            case SHIELDED -> Reach.SHIELDED;
            case PRIVATE -> Reach.PRIVATE;
            default -> Reach.ISOLATED;
        };
        return new Endpoint(new ListeningSocket(new ListeningPort(Protocol.TCP, reach == Reach.ISOLATED ? "127.0.0.1"
                : "0.0.0.0", port, program.name()), 700), owner, List.of(), reach);
    }

    /** @param to "shop:3000" for the line that starts with that port, or "out:443" for what is outside */
    AnyServer call(String from, String to) {
        String[] parts = to.split(":");
        int port = Integer.parseInt(parts[1]);
        if (parts[0].equals("out")) {
            if (!outs.contains(port)) {
                outs.add(port);
            }
            links.add(new Link(place(from), null, outs.indexOf(port), 1));
        } else {
            links.add(new Link(place(from), place(to), -1, 1));
        }
        return this;
    }

    /** Where a line is, by its name and its port when it has several; a heading by its name. */
    Place place(String told) {
        String[] parts = told.split(":");
        for (int i = 0; i < groups.size(); i++) {
            Group group = groups.get(i);
            if (group.of() instanceof Door door && door.name().equals(told)) {
                return new Place(i, -1);
            }
            for (int j = 0; j < group.lines().size(); j++) {
                Line line = group.lines().get(j);
                String name = line.what() instanceof Door door ? door.name() : line.program().name();
                if (name.equals(parts[0]) && (parts.length == 1 || line.port() == Integer.parseInt(parts[1]))) {
                    return new Place(i, j);
                }
            }
        }
        throw new IllegalArgumentException("nothing is called " + told);
    }

    ServerLines lines() {
        return new ServerLines(groups, links, outs.stream().map(port -> new Out(Naming.Place.INTERNET, port, 1,
                List.of(new Talks.Spot("192.0.2.80", "", 1)), List.of())).toList());
    }

    /** The server the drawing was thought up on: a proxy, an application and its bases, and what comes with Linux. */
    static AnyServer shop() {
        return new AnyServer().group(Kind.OPEN, "sshd:22", "nginx:80,443")
                .group(Kind.SHIELDED, "shop:3080", "systemd-resolve:5355")
                .group(Kind.LOCAL, "exim4:25", "systemd-resolved:53", "node:3090", "mariadbd:3306", "postgres:5432",
                        "shop-redis:6379", "shop-core:8787", "mongodb:27017")
                .group(Kind.DOCKER, "shop-local-mongo:27017", "shop-local-postgres:5432", "shop-local-redis:6379")
                .call("nginx", "shop:3080").call("shop", "shop-redis:6379").call("shop", "out:27017")
                .call("shop-core", "shop-local-postgres:5432").call("shop-core", "shop-local-redis:6379")
                .call("shop-core", "shop-local-mongo:27017");
    }

    /** A shop that has a network in front and a closed one behind, with who is on both. */
    static AnyServer nets() {
        return new AnyServer().group(Kind.OPEN, "sshd:22", "web:80,443").group(Kind.SHIELDED, "cockpit:9091")
                .group(Kind.LOCAL, "exim4:25", "mariadbd:3306", "grafana:3001")
                .network("front", "api:3000", "+edge").network("back", "+client", "worker", "cache:6379", "db:5432", "mailbox:8025")
                .group(Kind.DOCKER, "prometheus:9090", "node-exporter:9100")
                .call("web", "api:3000").call("client", "db:5432").call("client", "cache:6379").call("worker", "db:5432")
                .call("grafana", "prometheus:9090").call("prometheus", "node-exporter:9100");
    }

    /** A server that does everything: mail, a proxy before eleven applications, their bases, and what measures them. */
    static AnyServer large() {
        AnyServer server = new AnyServer()
                .group(Kind.OPEN, "nginx:80,443", "postfix:587,25,465", "dovecot:143,993,4190",
                        "coturn:3478,5349,49160,49161,49162,49163")
                .group(Kind.TRUSTED, "sshd:22")
                .group(Kind.SHIELDED, "grafana:3000", "keycloak:8443", "prometheus:9090", "node_exporter:9100",
                        "systemd-resolve:5355", "zabbix_agentd:10050")
                .group(Kind.CALLERS, "rsync")
                .group(Kind.LOCAL, "shop-web:4000", "shop-api:4001", "shop-worker:4002", "billing:4003", "crm:4004",
                        "intranet:4005", "wiki:4006", "tickets:4007", "chat:4008", "calendar:4009", "paperless:4010",
                        "immich:4011", "mariadbd:3306", "postgres:5432", "redis-server:6379", "rabbitmq:5672,15672,25672",
                        "elasticsearch:9200,9300", "minio:9000", "rspamd:11332,11333,11334", "postgres_exporter:9187",
                        "redis_exporter:9121", "nginx-exporter:9113", "mysqld_exporter:9104", "named:53,953", "cupsd:631",
                        "netdata:8125,19999")
                .group(Kind.DOCKER, "keycloak-db:5432", "paperless-db:5432", "paperless-broker:6379", "immich-db:5432",
                        "immich-machine-learning:2283")
                .call("nginx", "grafana:3000").call("nginx", "keycloak:8443").call("grafana", "prometheus:9090")
                .call("keycloak", "keycloak-db:5432").call("rsync", "out:22").call("postfix", "out:25")
                .call("postfix", "rspamd:11332").call("postfix", "dovecot:143").call("rspamd", "redis-server:6379")
                .call("paperless", "paperless-db:5432").call("paperless", "paperless-broker:6379")
                .call("immich", "immich-db:5432").call("immich", "immich-machine-learning:2283")
                .call("shop-api", "elasticsearch:9200").call("shop-api", "minio:9000").call("shop-api", "out:443")
                .call("billing", "out:443").call("shop-worker", "postfix:587").call("chat", "calendar:4009")
                .call("calendar", "chat:4008");
        for (String seen : List.of("node_exporter:9100", "postgres_exporter:9187", "redis_exporter:9121",
                "nginx-exporter:9113", "mysqld_exporter:9104")) {
            server.call("prometheus", seen);
        }
        server.call("postgres_exporter", "postgres:5432").call("redis_exporter", "redis-server:6379")
                .call("mysqld_exporter", "mariadbd:3306");
        List<String> apps = List.of("shop-web:4000", "shop-api:4001", "shop-worker:4002", "billing:4003", "crm:4004",
                "intranet:4005", "wiki:4006", "tickets:4007", "chat:4008", "calendar:4009", "paperless:4010", "immich:4011");
        for (int i = 0; i < apps.size(); i++) {
            String app = apps.get(i).split(":")[0];
            if (i != 2) {
                server.call("nginx", apps.get(i));
            }
            if (i < 10) {
                server.call(app, i % 4 == 3 ? "mariadbd:3306" : "postgres:5432");
            }
            if (i < 4) {
                server.call(app, "redis-server:6379").call(app, "rabbitmq:5672");
            }
        }
        return server;
    }

    /**
     * Any server.
     *
     * @param size about how many programs it runs
     */
    static AnyServer random(Random random, int size) {
        AnyServer server = new AnyServer();
        List<String> callers = new ArrayList<>();
        List<String> ports = new ArrayList<>();
        int doors = random.nextInt(4) == 0 ? 1 + random.nextInt(3) : 0;
        for (int i = 0; i < doors; i++) {
            Kind kind = i == 0 && random.nextBoolean() ? Kind.MEMBERS : Kind.TUNNEL;
            String[] names = new String[random.nextInt(4)];
            for (int j = 0; j < names.length; j++) {
                names[j] = "site" + i + j + ".example.com";
                callers.add(names[j]);
            }
            String name = (kind == Kind.MEMBERS ? "network" : "tunnel") + i;
            server.door(kind, name, names);
            if (random.nextInt(3) == 0) {
                callers.add(name);
            }
        }
        int port = 1000;
        for (Kind kind : Kind.values()) {
            boolean usual = List.of(Kind.OPEN, Kind.SHIELDED, Kind.LOCAL).contains(kind);
            if (kind == Kind.MEMBERS || kind == Kind.TUNNEL || random.nextInt(4) > (usual ? 2 : 0)) {
                continue;
            }
            if (kind == Kind.NETWORK) {
                for (int i = random.nextInt(random.nextInt(3) == 0 ? 9 : 3); i >= 0; i--) {
                    port = network(server, random, i, port, callers, ports);
                }
                continue;
            }
            List<String> lines = new ArrayList<>();
            int count = 1 + random.nextInt(Math.max(1, size / (usual ? 3 : 5)));
            for (int i = 0; i < count; i++) {
                String name = "x".repeat(random.nextInt(14)) + kind.name().toLowerCase(java.util.Locale.ROOT) + i;
                callers.add(name);
                if (kind == Kind.CALLERS) {
                    lines.add(name);
                    continue;
                }
                // Several lines of one program are those of its ports that are called.
                for (int j = random.nextInt(6) == 0 ? 1 + random.nextInt(2) : 0; j >= 0; j--) {
                    StringBuilder line = new StringBuilder(name).append(':').append(++port);
                    ports.add(name + ":" + port);
                    for (int more = kind == Kind.DOCKER || random.nextInt(5) > 0 ? 0 : random.nextInt(8); more > 0; more--) {
                        line.append(',').append(++port);
                    }
                    lines.add(line.toString());
                }
            }
            server.group(kind, lines.toArray(String[]::new));
        }
        int calls = callers.isEmpty() ? 0 : random.nextInt(size + 1);
        for (int i = 0; i < calls; i++) {
            // A few are called by many, as bases are.
            String from = callers.get(random.nextInt(callers.size()));
            String to = random.nextInt(5) == 0 || ports.isEmpty() ? "out:" + List.of(443, 587, 5432, 27017)
                    .get(random.nextInt(4)) : ports.get(random.nextInt(random.nextBoolean() ? ports.size()
                    : Math.min(3, ports.size())));
            if (!to.startsWith(from + ":") && server.links.stream().noneMatch(link -> link.from()
                    .equals(server.place(from)) && server.says(link).equals(to))) {
                server.call(from, to);
            }
        }
        return server;
    }

    /** One more network: who answers on it, who only calls, who is only named there. */
    private static int network(AnyServer server, Random random, int number, int port, List<String> callers, List<String> ports) {
        List<String> lines = new ArrayList<>();
        int last = port;
        for (int i = random.nextInt(8); i >= 0; i--) {
            String name = "x".repeat(random.nextInt(14)) + "net" + number + "-" + i;
            int what = random.nextInt(4);
            lines.add(what == 0 ? "+" + name : what == 1 ? name : name + ":" + ++last);
            callers.add(name);
            if (what > 1) {
                ports.add(name + ":" + last);
            }
        }
        server.network("network-" + number, lines.toArray(String[]::new));
        return last;
    }

    private String says(Link link) {
        if (link.to() == null) {
            return "out:" + outs.get(link.out());
        }
        Line line = groups.get(link.to().group()).lines().get(link.to().line());
        return line.program().name() + ":" + line.port();
    }
}
