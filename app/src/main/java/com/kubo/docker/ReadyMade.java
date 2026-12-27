package com.kubo.docker;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Service;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A program many people add to a stack, with all it takes to run well from the first time: its place for its data, a password of its
 * own, how it is asked whether it is well, and what the others need to reach it.
 *
 * @param tag     the version it was tried with
 * @param doors   the ports it answers on, the main one first
 * @param keeps   what it keeps, by the folder it finds it in
 * @param values  its variables; {@code *} stands for a secret that is made, {@code @} for the name of the service
 * @param command empty for the one of its image
 * @param gives   the variables the others reach it with, {@code #NAME} being one of its own
 * @param with    another one it does not run without, empty for none
 */
public record ReadyMade(String id, String name, Use use, String image, String tag, List<Door> doors, List<String> keeps, Map<String, String> values,
                        String command, Check check, Map<String, String> gives, String with) {

    /** What it is there for. */
    public enum Use { DATA, FILES, SEARCH, QUEUE, WATCH, WEB, APP, TOOL }

    /** What one comes in for by a port. */
    public enum What { ITSELF, CONSOLE, MAIL, GIT, TLS }

    /** @param port the usual one of the server, when somebody opens it */
    public record Door(int inside, int port, What what) {
    }

    /**
     * How it is added.
     *
     * @param service its name in the file
     * @param open    the ports that are opened: by the port inside, the one of the server
     * @param all     whether everybody comes in by them, and not this server only
     * @param users   the services that need it: they get what reaches it, and wait for it
     */
    public record Wish(String service, String tag, Map<Integer, Integer> open, boolean all, List<String> users) {
        public Wish {
            open = Map.copyOf(open);
            users = List.copyOf(users);
        }
    }

    private static Map<String, String> pairs(String... all) {
        Map<String, String> pairs = new LinkedHashMap<>();
        for (int i = 0; i < all.length; i += 2) {
            pairs.put(all[i], all[i + 1]);
        }
        return pairs;
    }

    private static Check check(String test) {
        return new Check(test, "10s", 6, "30s");
    }

    private static Door door(int inside) {
        return new Door(inside, inside, What.ITSELF);
    }

    public static final List<ReadyMade> ALL = List.of(
            new ReadyMade("postgres", "PostgreSQL", Use.DATA, "postgres", "18.7-alpine", List.of(door(5432)), List.of("/var/lib/postgresql"),
                    pairs("POSTGRES_USER", "app", "POSTGRES_PASSWORD", "*", "POSTGRES_DB", "app"), "", check("pg_isready -U app -d app"),
                    pairs("DATABASE_URL", "postgres://app:#POSTGRES_PASSWORD@@:5432/app"), ""),
            new ReadyMade("mysql", "MySQL", Use.DATA, "mysql", "9.7", List.of(door(3306)), List.of("/var/lib/mysql"),
                    pairs("MYSQL_DATABASE", "app", "MYSQL_USER", "app", "MYSQL_PASSWORD", "*", "MYSQL_ROOT_PASSWORD", "*"), "",
                    check("mysqladmin ping -h 127.0.0.1 --silent"), pairs("DATABASE_URL", "mysql://app:#MYSQL_PASSWORD@@:3306/app"), ""),
            new ReadyMade("mariadb", "MariaDB", Use.DATA, "mariadb", "12.3", List.of(door(3306)), List.of("/var/lib/mysql"),
                    pairs("MARIADB_DATABASE", "app", "MARIADB_USER", "app", "MARIADB_PASSWORD", "*", "MARIADB_RANDOM_ROOT_PASSWORD", "yes"), "",
                    check("healthcheck.sh --connect --innodb_initialized"), pairs("DATABASE_URL", "mysql://app:#MARIADB_PASSWORD@@:3306/app"), ""),
            new ReadyMade("mongo", "MongoDB", Use.DATA, "mongo", "8.0", List.of(door(27017)), List.of("/data/db"),
                    pairs("MONGO_INITDB_ROOT_USERNAME", "app", "MONGO_INITDB_ROOT_PASSWORD", "*"), "",
                    check("mongosh --quiet --eval 'db.adminCommand(\"ping\").ok'"),
                    pairs("MONGO_URL", "mongodb://app:#MONGO_INITDB_ROOT_PASSWORD@@:27017/?authSource=admin"), ""),
            new ReadyMade("redis", "Redis", Use.DATA, "redis", "8.12-alpine", List.of(door(6379)), List.of("/data"), pairs("REDIS_PASSWORD", "*"),
                    "redis-server --appendonly yes --requirepass #REDIS_PASSWORD", check("REDISCLI_AUTH=$REDIS_PASSWORD redis-cli ping | grep PONG"),
                    pairs("REDIS_URL", "redis://:#REDIS_PASSWORD@@:6379"), ""),
            new ReadyMade("valkey", "Valkey", Use.DATA, "valkey/valkey", "9.2-alpine", List.of(door(6379)), List.of("/data"),
                    pairs("VALKEY_PASSWORD", "*"), "valkey-server --appendonly yes --requirepass #VALKEY_PASSWORD",
                    check("REDISCLI_AUTH=$VALKEY_PASSWORD valkey-cli ping | grep PONG"), pairs("REDIS_URL", "redis://:#VALKEY_PASSWORD@@:6379"), ""),
            new ReadyMade("minio", "MinIO", Use.FILES, "cgr.dev/chainguard/minio", "latest", List.of(new Door(9001, 9001, What.CONSOLE), door(9000)),
                    List.of("/data"), pairs("MINIO_ROOT_USER", "app", "MINIO_ROOT_PASSWORD", "*"), "server /data --console-address :9001", null,
                    pairs("S3_ENDPOINT", "http://@:9000", "S3_ACCESS_KEY", "app", "S3_SECRET_KEY", "#MINIO_ROOT_PASSWORD"), ""),
            new ReadyMade("rustfs", "RustFS", Use.FILES, "rustfs/rustfs", "1.1.0", List.of(new Door(9001, 9001, What.CONSOLE), door(9000)),
                    List.of("/data"), pairs("RUSTFS_ACCESS_KEY", "app-storage", "RUSTFS_SECRET_KEY", "*", "RUSTFS_CONSOLE_ENABLE", "true"), "",
                    check("curl -fs http://127.0.0.1:9000/health"),
                    pairs("S3_ENDPOINT", "http://@:9000", "S3_ACCESS_KEY", "app-storage", "S3_SECRET_KEY", "#RUSTFS_SECRET_KEY"), ""),
            new ReadyMade("meilisearch", "Meilisearch", Use.SEARCH, "getmeili/meilisearch", "v1.60", List.of(door(7700)), List.of("/meili_data"),
                    pairs("MEILI_ENV", "production", "MEILI_MASTER_KEY", "*", "MEILI_NO_ANALYTICS", "true"), "",
                    check("curl -fs http://127.0.0.1:7700/health"), pairs("MEILI_URL", "http://@:7700", "MEILI_KEY", "#MEILI_MASTER_KEY"), ""),
            new ReadyMade("rabbitmq", "RabbitMQ", Use.QUEUE, "rabbitmq", "4.4-management-alpine",
                    List.of(new Door(15672, 15672, What.CONSOLE), door(5672)), List.of("/var/lib/rabbitmq"),
                    pairs("RABBITMQ_DEFAULT_USER", "app", "RABBITMQ_DEFAULT_PASS", "*"), "", check("rabbitmq-diagnostics -q ping"),
                    pairs("AMQP_URL", "amqp://app:#RABBITMQ_DEFAULT_PASS@@:5672"), ""),
            new ReadyMade("grafana", "Grafana", Use.WATCH, "grafana/grafana", "13.4.1", List.of(door(3000)), List.of("/var/lib/grafana"),
                    pairs("GF_SECURITY_ADMIN_USER", "admin", "GF_SECURITY_ADMIN_PASSWORD", "*"), "",
                    check("curl -fs http://127.0.0.1:3000/api/health"),
                    Map.of(), ""),
            new ReadyMade("prometheus", "Prometheus", Use.WATCH, "prom/prometheus", "v3.17.0", List.of(door(9090)), List.of("/prometheus"),
            Map.of(), "",
                    check("wget -qO- http://127.0.0.1:9090/-/healthy"), Map.of(), ""),
            new ReadyMade("kuma", "Uptime Kuma", Use.WATCH, "louislam/uptime-kuma", "2.5.13", List.of(door(3001)), List.of("/app/data"), Map.of(), "",
                    null, Map.of(), ""),
            new ReadyMade("nginx", "nginx", Use.WEB, "nginx", "1.30-alpine", List.of(new Door(80, 8080, What.ITSELF)), List.of(), Map.of(), "",
                    check("wget -qO- http://127.0.0.1:80/"), Map.of(), ""),
            new ReadyMade("caddy", "Caddy", Use.WEB, "caddy", "2.11-alpine", List.of(new Door(80, 80, What.ITSELF), new Door(443, 443, What.TLS)),
                    List.of("/data", "/config"), Map.of(), "", null, Map.of(), ""),
            new ReadyMade("wordpress", "WordPress", Use.APP, "wordpress", "7.2-apache", List.of(new Door(80, 8080, What.ITSELF)),
            List.of("/var/www/html"),
                    Map.of(), "", null, Map.of(), "mariadb"),
            new ReadyMade("nextcloud", "Nextcloud", Use.APP, "nextcloud", "34-apache", List.of(new Door(80, 8081, What.ITSELF)),
            List.of("/var/www/html"),
                    Map.of(), "", null, Map.of(), "mariadb"),
            new ReadyMade("n8n", "n8n", Use.APP, "n8nio/n8n", "2.50.20", List.of(door(5678)), List.of("/home/node/.n8n"),
                    pairs("N8N_ENCRYPTION_KEY", "*", "N8N_SECURE_COOKIE", "false"), "", check("wget -qO- http://127.0.0.1:5678/healthz"),
                    Map.of(), ""),
            new ReadyMade("gitea", "Gitea", Use.APP, "gitea/gitea", "1.27", List.of(door(3000), new Door(22, 2222, What.GIT)), List.of("/data"),
                    Map.of(), "", check("curl -fs http://127.0.0.1:3000/api/healthz"), Map.of(), ""),
            new ReadyMade("vaultwarden", "Vaultwarden", Use.APP, "vaultwarden/server", "1.38.0", List.of(new Door(80, 8082, What.ITSELF)),
                    List.of("/data"), pairs("ADMIN_TOKEN", "*", "SIGNUPS_ALLOWED", "false"), "", null, Map.of(), ""),
            new ReadyMade("adminer", "Adminer", Use.TOOL, "adminer", "6", List.of(door(8080)), List.of(), Map.of(), "", null, Map.of(), ""),
            new ReadyMade("mailpit", "Mailpit", Use.TOOL, "axllent/mailpit", "v1.35", List.of(door(8025), new Door(1025, 1025, What.MAIL)),
                    List.of("/data"), pairs("MP_DATABASE", "/data/mailpit.db"), "", null, pairs("SMTP_HOST", "@", "SMTP_PORT", "1025"), ""));

    public static ReadyMade of(String id) {
        return ALL.stream().filter(one -> one.id().equals(id)).findFirst().orElse(null);
    }

    /** Whether it answers to one of these words. */
    public boolean answers(String wanted) {
        String word = wanted.strip().toLowerCase(Locale.ROOT);
        return word.isEmpty() || name.toLowerCase(Locale.ROOT).contains(word) || id.contains(word) || image.contains(word)
                || (use == Use.FILES && "s3 storage bucket".contains(word)) || (use == Use.DATA && "database sql cache".contains(word));
    }

    /** Letters and figures only: it goes through a file, a command and an address without a mark around it. */
    public static String secret() {
        String letters = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder made = new StringBuilder();
        for (int i = 0; i < 28; i++) {
            made.append(letters.charAt(random.nextInt(letters.length())));
        }
        return made.toString();
    }

    /** Where this version looks for its data: a PostgreSQL before the 18 has it one folder further, and would keep it nowhere else. */
    public List<String> keeps(String tag) {
        Matcher version = Pattern.compile("(?:pg)?(\\d+).*").matcher(tag);
        return id.equals("postgres") && version.matches() && Integer.parseInt(version.group(1)) < 18 ? List.of("/var/lib/postgresql/data") : keeps;
    }

    /** A name nobody in the file has: its own, or its own with a number. */
    public String free(ComposeFile file) {
        String name = id;
        for (int i = 2; file.service(name) != null; i++) {
            name = id + "-" + i;
        }
        return name;
    }

    /**
     * Writes it in the files of a stack, with its secrets in the .env.
     *
     * @param file    what they say before
     * @param secrets makes a secret
     */
    public void add(Draft.Pens pens, ComposeFile file, Wish wish, Supplier<String> secrets) throws Refused {
        if (!with.isEmpty()) {
            ReadyMade other = of(with);
            Service there = file.services().stream().filter(one -> !one.name().equals(wish.service()) && Known.of(one.image()) != null
                    && other.image().equals(Known.of(one.image()).program())).findFirst().orElse(null);
            if (there == null) {
                other.add(pens, file, new Wish(other.free(file), other.tag(), Map.of(), false, List.of(wish.service())), secrets, List.of());
            }
        }
        add(pens, file, wish, secrets, networks(file, wish.users()));
        for (String user : wish.users()) {
            Service its = file.service(user);
            if (its == null) {
                continue;
            }
            for (Map.Entry<String, String> one : reached(pens, wish.service()).entrySet()) {
                if (its.variable(one.getKey()) == null) {
                    pens.of(user, "environment").variable(user, one.getKey(), one.getValue());
                }
            }
            pens.of(user, "depends_on").needs(user, wish.service(), check == null ? "service_started" : "service_healthy");
        }
    }

    /** The networks of the file those who need it are on: it goes on the first one they share, or on one of each. */
    private static List<String> networks(ComposeFile file, List<String> users) {
        List<String> all = new ArrayList<>();
        for (String user : users) {
            Service one = file.service(user);
            if (one != null && one.mode().isEmpty() && one.networks().stream().noneMatch(all::contains)) {
                all.add(one.networks().get(0));
            }
        }
        return all.equals(List.of("default")) ? List.of() : all;
    }

    private void add(Draft.Pens pens, ComposeFile file, Wish wish, Supplier<String> secrets, List<String> networks) throws Refused {
        Map<String, Object> its = new LinkedHashMap<>();
        its.put("image", image + ":" + (wish.tag().isEmpty() ? tag : wish.tag()));
        its.put("restart", "unless-stopped");
        Map<String, Object> variables = new LinkedHashMap<>();
        for (Map.Entry<String, String> one : values.entrySet()) {
            boolean made = one.getValue().equals("*");
            String name = called(one.getKey(), wish.service());
            if (made && !pens.env().values().containsKey(name)) {
                pens.env().set(name, secrets.get());
            }
            variables.put(one.getKey(), made ? "${" + name + "}" : one.getValue());
        }
        if (id.equals("wordpress") || id.equals("nextcloud")) {
            base(pens, file, wish, variables);
        }
        if (!command.isEmpty()) {
            its.put("command", filled(command, wish.service()));
        }
        if (!variables.isEmpty()) {
            its.put("environment", variables);
        }
        List<String> ports = new ArrayList<>();
        for (Door door : doors) {
            Integer port = wish.open().get(door.inside());
            if (port != null) {
                ports.add((wish.all() ? "" : "127.0.0.1:") + port + ":" + door.inside());
            }
        }
        if (!ports.isEmpty()) {
            its.put("ports", ports);
        }
        List<String> volumes = new ArrayList<>();
        for (String at : keeps(wish.tag().isEmpty() ? tag : wish.tag())) {
            String volume = wish.service() + (keeps.size() == 1 ? "-data" : "-" + at.substring(at.lastIndexOf('/') + 1));
            volumes.add(volume + ":" + at);
        }
        if (!volumes.isEmpty()) {
            its.put("volumes", volumes);
        }
        if (!networks.isEmpty()) {
            its.put("networks", networks);
        }
        if (id.equals("wordpress") || id.equals("nextcloud")) {
            its.put("depends_on", Map.of(baseOf(file, wish), Map.of("condition", "service_healthy")));
        }
        if (check != null) {
            Map<String, Object> asked = new LinkedHashMap<>();
            asked.put("test", ComposePen.literal(check.test()));
            asked.put("interval", check.every());
            asked.put("timeout", "5s");
            asked.put("retries", check.retries());
            asked.put("start_period", check.start());
            its.put("healthcheck", asked);
        }
        its.put("logging", things("driver", "json-file", "options", things("max-size", "10m", "max-file", "3")));
        ComposePen first = pens.first();
        first.service(wish.service(), its);
        for (String volume : volumes) {
            first.volume(volume.substring(0, volume.indexOf(':')));
        }
    }

    private static Map<String, Object> things(String one, Object first, String two, Object second) {
        Map<String, Object> pairs = new LinkedHashMap<>();
        pairs.put(one, first);
        pairs.put(two, second);
        return pairs;
    }

    /** The name of a secret in the .env: its own for the first of its kind, with the name of its service for another one. */
    private String called(String variable, String service) {
        return service.equals(id) ? variable : service.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_") + "_" + variable;
    }

    private String filled(String text, String service) {
        String said = text;
        for (String one : values.keySet()) {
            said = said.replace("#" + one, "${" + called(one, service) + "}");
        }
        return said;
    }

    /** What the others reach it with, by the name of the variable. */
    private Map<String, String> reached(Draft.Pens pens, String service) {
        Map<String, String> all = new LinkedHashMap<>();
        gives.forEach((name, value) -> all.put(name, filled(value.replace("@@", "@\u0001").replace("//@", "//\u0001"), service)
                .replace("\u0001", service)
                .replaceAll("^@$", service)));
        return all;
    }

    // What runs on a database

    private String baseOf(ComposeFile file, Wish wish) {
        return file.services().stream().filter(one -> !one.name().equals(wish.service()) && Known.of(one.image()) != null
                && Known.of(one.image()).program().equals("mariadb")).map(Service::name).findFirst().orElse(of(with).free(file));
    }

    private void base(Draft.Pens pens, ComposeFile file, Wish wish, Map<String, Object> variables) {
        String base = baseOf(file, wish);
        Service there = file.service(base);
        String password = there == null ? "${" + of(with).called("MARIADB_PASSWORD", base) + "}" : raw(there, "MARIADB_PASSWORD", "MYSQL_PASSWORD");
        String user = there == null ? "app" : raw(there, "MARIADB_USER", "MYSQL_USER");
        String name = there == null ? "app" : raw(there, "MARIADB_DATABASE", "MYSQL_DATABASE");
        boolean press = id.equals("wordpress");
        variables.put(press ? "WORDPRESS_DB_HOST" : "MYSQL_HOST", base);
        variables.put(press ? "WORDPRESS_DB_USER" : "MYSQL_USER", user);
        variables.put(press ? "WORDPRESS_DB_PASSWORD" : "MYSQL_PASSWORD", password);
        variables.put(press ? "WORDPRESS_DB_NAME" : "MYSQL_DATABASE", name);
    }

    private static String raw(Service service, String... names) {
        for (String one : names) {
            if (service.variable(one) != null && service.variable(one).raw() != null) {
                return service.variable(one).raw();
            }
        }
        return "";
    }

    /** The ports of the server that are taken by none of these. */
    public Map<Integer, Integer> free(Collection<Integer> taken) {
        Map<Integer, Integer> all = new LinkedHashMap<>();
        for (Door door : doors) {
            int port = door.port();
            while (taken.contains(port) || all.containsValue(port)) {
                port = port < 1024 ? port + 8000 : port + 1;
            }
            all.put(door.inside(), port);
        }
        return all;
    }
}
