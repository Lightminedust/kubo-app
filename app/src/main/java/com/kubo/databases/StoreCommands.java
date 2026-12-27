package com.kubo.databases;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.databases.Store.Door;
import com.kubo.databases.Store.Kind;
import com.kubo.databases.Store.Where;
import com.kubo.docker.AroundCommands;
import com.kubo.files.ShellQuote;
import com.kubo.model.network.Firewall;
import com.kubo.monitor.parse.Sections;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds every database of a server in one reading: the programs that run on it, those in its containers, the ports that lead to them and
 * where they keep their data.
 *
 * <p>The words a container was started with may hold a password. They are read to know that there is one: they are in no journal, and
 * nothing of them is kept but that.
 */
public final class StoreCommands {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** What a container was told about its database that is no secret. */
    private static final List<String> OWN = List.of("POSTGRES_USER", "POSTGRES_DB", "MYSQL_USER", "MYSQL_DATABASE", "MARIADB_USER",
            "MARIADB_DATABASE", "MONGO_INITDB_ROOT_USERNAME", "MONGODB_ROOT_USER", "MONGO_INITDB_DATABASE", "PGDATA");

    private static final String TEMPLATE = "{\"id\":{{json .Id}},\"name\":{{json .Name}},\"image\":{{json .Config.Image}},\"state\":{{json .State.Status}}"
            + ",\"pid\":{{.State.Pid}},\"since\":{{json .State.StartedAt}},\"entry\":{{json .Config.Entrypoint}},\"cmd\":{{json .Config.Cmd}}"
            + ",\"mode\":{{json .HostConfig.NetworkMode}},\"ports\":{{json .NetworkSettings.Ports}},\"mounts\":{{json .Mounts}}"
            + ",\"ips\":[{{range .NetworkSettings.Networks}}{{json .IPAddress}},{{end}}\"\"]"
            + ",\"project\":{{json (index .Config.Labels \"com.docker.compose.project\")}}"
            + ",\"service\":{{json (index .Config.Labels \"com.docker.compose.service\")}}"
            + ",\"folder\":{{json (index .Config.Labels \"com.docker.compose.project.working_dir\")}}"
            + ",\"keys\":[{{range .Config.Env}}{{json (index (split . \"=\") 0)}},{{end}}\"\"]"
            + ",\"env\":[{{range .Config.Env}}{{$e := split . \"=\"}}{{if eq (index $e 0) "
            + String.join(" ", OWN.stream().map(one -> "\"" + one + "\"")
            .toList()) + "}}{{json .}},{{end}}{{end}}\"\"]}";

    public static final String READ = "echo '@@who'; id -u\n"
            + "echo '@@now'; date +%s; grep MemTotal /proc/meminfo; hostname -I 2>/dev/null\n"
            + "echo '@@host'; for n in redis-server valkey-server keydb-server mongod postgres mysqld mariadbd; do\n"
            + "for p in $(pgrep -x \"$n\" 2>/dev/null); do\n"
            + "grep -qE 'docker|containerd|kubepods|libpod' \"/proc/$p/cgroup\" 2>/dev/null && continue\n"
            // One of them starts the others: it stands for all.
            + "q=$(ps -o ppid= -p \"$p\" | tr -d ' '); [ \"$(cat \"/proc/$q/comm\" 2>/dev/null)\" = \"$n\" ] && continue\n"
            + "echo \"$n|$p|$(ps -o etimes= -p \"$p\" | tr -d ' ')|$(tr '\\000' ' ' < \"/proc/$p/cmdline\" 2>/dev/null | cut -c1-600)\"\n"
            + "done; done\n"
            + "echo '@@open'; ss -H -ltn 2>/dev/null | awk '{ print $4 }'\n"
            + "echo '@@sockets'; ls -d /var/run/postgresql/.s.PGSQL.* /tmp/.s.PGSQL.* 2>/dev/null\n"
            + "echo '@@confs'; ls -d /etc/redis/*.conf /etc/redis.conf /etc/valkey/*.conf /etc/keydb/*.conf /etc/mongod.conf /etc/mongodb.conf"
            + " /etc/postgresql/*/*/postgresql.conf /var/lib/pgsql/data/postgresql.conf /var/lib/pgsql/*/data/postgresql.conf"
            + " /etc/mysql/mysql.conf.d/mysqld.cnf /etc/mysql/mariadb.conf.d/50-server.cnf /etc/my.cnf /etc/mysql/my.cnf 2>/dev/null\n"
            + AroundCommands.WALL
            + "echo '@@refused'; r=$(docker ps -aq --no-trunc 2>&1 >/dev/null) || echo \"$r\" | head -n 3\n"
            + "echo '@@boxes'; docker ps -aq --no-trunc 2>/dev/null | head -n 300 | xargs -r docker inspect --format " + ShellQuote.quote(TEMPLATE)
            + " 2>/dev/null\n"
            + "true";

    private StoreCommands() {
    }

    /** A container that is no database, to know who calls one. */
    public record Box(String id, String name, String called, String project, String image, List<String> addresses, boolean runs) {
        public Box {
            addresses = List.copyOf(addresses);
        }
    }

    /**
     * What there is on a server.
     *
     * @param own     the server's own addresses
     * @param refused Docker does not answer this account: what it runs is not known
     */
    public record Found(List<Store> stores, List<Box> boxes, List<String> own, long memory, Instant now, Firewall wall, boolean root,
            boolean refused) {

        public static final Found NOTHING = new Found(List.of(), List.of(), List.of(), 0, Instant.EPOCH, Firewall.unchecked(), false, false);

        public Found {
            stores = List.copyOf(stores);
            boxes = List.copyOf(boxes);
            own = List.copyOf(own);
        }
    }

    public static Found parse(String output) {
        Map<String, List<String>> parts = Sections.split(output == null ? "" : output);
        boolean root = parts.getOrDefault("who", List.of()).contains("0");
        Instant now = Instant.now();
        long memory = 0;
        List<String> own = new ArrayList<>();
        for (String line : parts.getOrDefault("now", List.of())) {
            String its = line.strip();
            if (its.matches("\\d{9,12}")) {
                now = Instant.ofEpochSecond(Long.parseLong(its));
            } else if (its.startsWith("MemTotal")) {
                memory = figure(its.replaceAll("\\D", "")) * 1024;
            } else {
                own.addAll(List.of(its.split("\\s+")));
            }
        }
        List<Store> stores = new ArrayList<>();
        List<Box> boxes = new ArrayList<>();
        List<String> confs = parts.getOrDefault("confs", List.of()).stream().map(String::strip).toList();
        List<Door> open = new ArrayList<>();
        for (String line : parts.getOrDefault("open", List.of())) {
            int colon = line.lastIndexOf(':');
            if (colon > 0 && line.substring(colon + 1).strip().matches("\\d{1,5}")) {
                open.add(new Door(line.substring(0, colon).strip().replaceAll("%.*$", ""), Integer.parseInt(line.substring(colon + 1).strip())));
            }
        }
        for (String line : parts.getOrDefault("host", List.of())) {
            host(stores, line, open, parts.getOrDefault("sockets", List.of()), confs, now);
        }
        for (String line : parts.getOrDefault("boxes", List.of())) {
            box(stores, boxes, line);
        }
        boolean refused = String.join(" ", parts.getOrDefault("refused", List.of())).contains("permission denied");
        return new Found(stores, boxes, own, memory, now, AroundCommands.wall(parts, root), root, refused);
    }

    private static final Pattern BOUND = Pattern.compile("(\\S*):(\\d{1,5})(?:\\s|$)");
    private static final Pattern PORT = Pattern.compile("(?:^|\\s)--?p(?:ort)?[= ](\\d{1,5})(?=\\s|$)");
    private static final Pattern CONFIG = Pattern.compile("(?:^|\\s)(?:-f|--config|-c config_file)[= ](\\S+)");
    private static final Pattern DATA = Pattern.compile("(?:^|\\s)(?:-D|--dbpath|--datadir)[= ]?(/\\S+)");
    private static final Pattern SOCKET = Pattern.compile("\\.s\\.PGSQL\\.(\\d{2,5})$");

    private static void host(List<Store> stores, String line, List<Door> open, List<String> sockets, List<String> confs, Instant now) {
        String[] part = line.split("\\|", 4);
        if (part.length < 4 || !part[1].matches("\\d{1,9}")) {
            return;
        }
        String program = part[0];
        Kind kind = switch (program) {
            case "mongod" -> Kind.MONGO;
            case "postgres" -> Kind.POSTGRES;
            case "mysqld", "mariadbd" -> Kind.MYSQL;
            default -> Kind.REDIS;
        };
        String said = part[3].strip();
        int port = kind.port();
        Matcher bound = BOUND.matcher(said);
        Matcher named = PORT.matcher(said);
        if (kind == Kind.REDIS && bound.find()) {
            // Redis writes the address it listens on where its command line was.
            port = Integer.parseInt(bound.group(2));
        } else if (named.find()) {
            port = Integer.parseInt(named.group(1));
        } else if (kind == Kind.POSTGRES) {
            TreeSet<Integer> ports = new TreeSet<>();
            for (String socket : sockets) {
                Matcher its = SOCKET.matcher(socket.strip());
                if (its.find()) {
                    ports.add(Integer.parseInt(its.group(1)));
                }
            }
            // Several of them, and which is which is not said: each is taken once.
            for (int one : ports) {
                if (stores.stream().noneMatch(store -> store.kind() == Kind.POSTGRES && store.port() == one)) {
                    port = one;
                    break;
                }
            }
        }
        int its = port;
        Matcher data = DATA.matcher(said);
        String keeps = data.find() ? data.group(1) : switch (kind) {
            case REDIS -> "/var/lib/" + program.replace("-server", "");
            case MONGO -> "/var/lib/mongodb";
            case POSTGRES -> "/var/lib/postgresql";
            case MYSQL -> "/var/lib/mysql";
        };
        Matcher written = CONFIG.matcher(said);
        String config = written.find() ? written.group(1) : confs.stream().filter(one -> switch (kind) {
            case REDIS -> one.matches("/etc/(redis|valkey|keydb)(/(redis|valkey|keydb))?\\.conf");
            case MONGO -> one.contains("mongod");
            case POSTGRES -> one.contains("postgresql.conf");
            case MYSQL -> one.contains("my");
        }).findFirst().orElse("");
        List<Door> doors = open.stream().filter(one -> one.port() == its).distinct().toList();
        String name = kind == Kind.REDIS ? program.replace("-server", "") : program.equals("mariadbd") ? "mariadb" : kind.word();
        boolean more = stores.stream().anyMatch(store -> store.where() == Where.HOST && store.kind() == kind);
        stores.add(new Store(kind, Where.HOST, more ? name + " :" + its : name, more ? name + " :" + its : name, "", program, "", "",
                "127.0.0.1", its,
                doors, keeps, "", config, Integer.parseInt(part[1]), now.minusSeconds(figure(part[2])), true, Map.of(), false));
    }

    private static void box(List<Store> stores, List<Box> boxes, String line) {
        JsonNode node;
        try {
            node = JSON.readTree(line);
        } catch (IOException notJson) {
            return;
        }
        String image = node.path("image").asText();
        String name = node.path("name").asText().replaceFirst("^/", "");
        if (name.isEmpty()) {
            return;
        }
        boolean runs = node.path("state").asText().equals("running");
        String project = node.path("project").asText("");
        String service = node.path("service").asText("");
        String called = service.isEmpty() ? name : service;
        List<String> addresses = new ArrayList<>();
        node.path("ips").forEach(one -> {
            if (!one.asText().isEmpty()) {
                addresses.add(one.asText());
            }
        });
        boolean shared = node.path("mode").asText().equals("host");
        boxes.add(new Box(node.path("id").asText(), name, called, project, image, addresses, runs));
        Kind kind = Kind.of(image);
        if (kind == null) {
            return;
        }
        List<String> words = new ArrayList<>();
        node.path("entry").forEach(one -> words.add(one.asText()));
        node.path("cmd").forEach(one -> words.add(one.asText()));
        String said = String.join(" ", words);
        Matcher named = PORT.matcher(said);
        int port = named.find() ? Integer.parseInt(named.group(1)) : kind.port();
        List<Door> doors = new ArrayList<>();
        node.path("ports").fields().forEachRemaining(one -> {
            if (one.getKey().equals(port + "/tcp")) {
                one.getValue().forEach(to -> doors.add(new Door(to.path("HostIp").asText(""), to.path("HostPort").asInt())));
            }
        });
        String keeps = "";
        String volume = "";
        for (JsonNode mount : node.path("mounts")) {
            String at = mount.path("Destination").asText();
            boolean its = switch (kind) {
                case REDIS -> at.startsWith("/data") || at.contains("redis/data");
                case MONGO -> at.equals("/data/db") || at.contains("mongodb");
                case POSTGRES -> at.startsWith("/var/lib/postgresql") || at.contains("postgresql");
                case MYSQL -> at.startsWith("/var/lib/mysql") || at.contains("mariadb") || at.contains("mysql/data");
            };
            if (its) {
                keeps = mount.path("Source").asText("");
                String its2 = mount.path("Type").asText().equals("volume") ? mount.path("Name").asText("") : "";
                volume = its2;
            }
        }
        List<String> keys = new ArrayList<>();
        node.path("keys").forEach(one -> keys.add(one.asText()));
        boolean secret = keys.stream().anyMatch(one ->
                one.matches("(POSTGRES|MYSQL_ROOT|MARIADB_ROOT|MONGO_INITDB_ROOT|MONGODB_ROOT|REDIS|VALKEY)_PASSWORD(_FILE)?"))
                || said.contains("requirepass");
        Map<String, String> own = new HashMap<>();
        node.path("env").forEach(one -> {
            int equals = one.asText().indexOf('=');
            if (equals > 0) {
                own.put(one.asText().substring(0, equals), one.asText().substring(equals + 1));
            }
        });
        stores.add(new Store(kind, Where.CONTAINER, name, called, node.path("id").asText(), image, project, node.path("folder").asText(""),
                shared ? "127.0.0.1" : addresses.isEmpty() ? "" : addresses.get(0), port, doors, keeps, volume, "", node.path("pid").asInt(), instant(
                node.path("since").asText()), runs, own, secret));
    }

    private static Instant instant(String text) {
        try {
            Instant its = Instant.parse(text);
            return its.getEpochSecond() < 0 ? Instant.EPOCH : its;
        } catch (java.time.format.DateTimeParseException e) {
            return Instant.EPOCH;
        }
    }

    // What each keeps on the disk

    /** How much is in these folders. Those of a database are many files: each has a few seconds, and no more. */
    public static String weigh(Collection<String> folders) {
        StringBuilder script = new StringBuilder();
        for (String folder : folders) {
            script.append("s=$(timeout 6 du -sxB1 ").append(ShellQuote.quote(folder)).append(" 2>/dev/null | cut -f1); [ -n \"$s\" ] && echo \"$s ")
                    .append(folder.replaceAll("[^A-Za-z0-9/._@-]", "?")).append("\"\n");
        }
        return script.append("true").toString();
    }

    public static Map<String, Long> weighed(String output, Collection<String> folders) {
        Map<String, Long> all = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            String[] part = line.strip().split(" ", 2);
            if (part.length == 2 && part[0].matches("\\d{1,18}")) {
                folders.stream().filter(one -> one.replaceAll("[^A-Za-z0-9/._@-]", "?").equals(part[1]))
                        .forEach(one -> all.put(one, Long.parseLong(part[0])));
            }
        }
        return all;
    }

    // The password a container was given

    /** Its variables and the words it was started with: never in a journal. */
    public static String told(String container) {
        return "docker inspect --format '{\"env\":{{json .Config.Env}},\"entry\":{{json .Config.Entrypoint}},\"cmd\":{{json .Config.Cmd}}}' "
                + ShellQuote.quote(DbCommands.container(container));
    }

    /** What a program has for its address of a database, among its own variables. */
    public static Map<String, String> variables(String output) {
        Map<String, String> all = new LinkedHashMap<>();
        try {
            JSON.readTree(output).path("env").forEach(one -> {
                int equals = one.asText().indexOf('=');
                if (equals > 0) {
                    all.put(one.asText().substring(0, equals), one.asText().substring(equals + 1));
                }
            });
        } catch (IOException notJson) {
            return Map.of();
        }
        return all;
    }

    private static final Pattern REQUIRED = Pattern.compile("--requirepass[= ]+(\\S+)");

    /** @return the password this database was started with, null when none is said there */
    public static char[] password(Kind kind, String output) {
        Map<String, String> env = variables(output);
        List<String> names = switch (kind) {
            case REDIS -> List.of("REDIS_PASSWORD", "VALKEY_PASSWORD", "REDISCLI_AUTH");
            case MONGO -> List.of("MONGO_INITDB_ROOT_PASSWORD", "MONGODB_ROOT_PASSWORD");
            case POSTGRES -> List.of("POSTGRES_PASSWORD");
            case MYSQL -> List.of("MARIADB_ROOT_PASSWORD", "MYSQL_ROOT_PASSWORD");
        };
        if (kind == Kind.REDIS) {
            List<String> words = new ArrayList<>();
            try {
                JsonNode node = JSON.readTree(output);
                node.path("entry").forEach(one -> words.add(one.asText()));
                node.path("cmd").forEach(one -> words.add(one.asText()));
            } catch (IOException notJson) {
                return null;
            }
            for (int i = 0; i + 1 < words.size(); i++) {
                if (words.get(i).equals("--requirepass")) {
                    return resolved(words.get(i + 1), env);
                }
            }
            Matcher its = REQUIRED.matcher(String.join(" ", words));
            if (its.find()) {
                return resolved(its.group(1).replaceAll("^[\"']|[\"']$", ""), env);
            }
        }
        return names.stream().map(env::get).filter(one -> one != null && !one.isEmpty()).findFirst().map(String::toCharArray).orElse(null);
    }

    /** One that is started through a shell names a variable where the password goes. */
    private static char[] resolved(String word, Map<String, String> env) {
        Matcher named = Pattern.compile("\\$\\{?([A-Za-z_][A-Za-z0-9_]*).*").matcher(word);
        String value = named.matches() ? env.get(named.group(1)) : word;
        return value == null || value.isEmpty() ? null : value.toCharArray();
    }

    private static long figure(String text) {
        String its = text.strip();
        return its.matches("\\d{1,18}") ? Long.parseLong(its) : 0;
    }
}
