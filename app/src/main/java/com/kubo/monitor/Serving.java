package com.kubo.monitor;

import com.kubo.model.docker.DockerContainer;
import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What answers on a server: each program that waits for connections, with its ports. The account signed in is enough,
 * since the system tells anybody which service holds a port. Only the names behind the ports Docker publishes need an
 * account that may use Docker, or root.
 */
public record Serving(List<Program> programs) {

    /** A port, and whether only the server itself can reach it. */
    public record Port(int number, boolean local) {
    }

    /** Ports as they are written: one, or the first and the last of many that follow each other. */
    public record Run(int from, int to, boolean local) {

        /** From this many on, ports that follow each other are written together. */
        private static final int LONG = 4;

        public String words() {
            return from == to ? String.valueOf(from) : from + "-" + to;
        }

        public int count() {
            return to - from + 1;
        }

        private static void add(List<Run> all, List<Port> row) {
            if (row.size() < LONG) {
                row.forEach(port -> all.add(new Run(port.number(), port.number(), port.local())));
            } else {
                all.add(new Run(row.get(0).number(), row.get(row.size() - 1).number(), row.get(0).local()));
            }
        }
    }

    /**
     * @param name      the service, the container, the application or the program, or empty when the system does not say
     * @param container true for a container
     * @param ports     each once, the ones others can reach first
     * @param kind      what it is for, by its name; for a container, by its image
     */
    public record Program(String name, boolean container, List<Port> ports, ServiceKind kind) {

        /** What listens on this server and is only spoken to by it. */
        private static final Pattern CARRIER = Pattern.compile("exim4?|postfix|master|sendmail|containerd");

        public Program(String name, boolean container, List<Port> ports) {
            this(name, container, ports, ServiceKind.of(name));
        }

        /** True when only the server itself can reach it. */
        public boolean local() {
            return ports.stream().allMatch(Port::local);
        }

        /**
         * True when nobody came to the server for it: a part of the system, or what only measures it. What carries
         * mail for the machine alone is one: Debian brings it for its own reports.
         */
        public boolean aside() {
            return kind == ServiceKind.SYSTEM || kind == ServiceKind.GUARD || kind == ServiceKind.GAUGE
                    || !container && local() && CARRIER.matcher(name).matches();
        }

        /** Its ports as they are written, the ones others can reach first. */
        public List<Run> runs() {
            return Serving.runs(ports);
        }
    }

    /** These ports as they are written, in this order. */
    public static List<Run> runs(List<Port> ports) {
        List<Run> all = new ArrayList<>();
        List<Port> row = new ArrayList<>();
        for (Port port : ports) {
            if (!row.isEmpty() && (port.number() != row.get(row.size() - 1).number() + 1
                    || port.local() != row.get(0).local())) {
                Run.add(all, row);
                row.clear();
            }
            row.add(port);
        }
        Run.add(all, row);
        return all;
    }

    /** How the journal names the reading. */
    public static final String MARK = "sh -s  # kubo ports";

    private static final String GROUPS = "/sys/fs/cgroup/system.slice";

    public static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            "echo '@@ports'; p=$(ss -Hltnpe 2>/dev/null || netstat -ltn 2>/dev/null); echo \"$p\"",
            // An older system gives the number of the service's group in place of its name.
            "case \"$p\" in *unreachable:*) echo '@@groups'; stat -c '%i %n' " + GROUPS + "/*.service " + GROUPS
                    + "/*.socket " + GROUPS + "/*.scope " + GROUPS + "/*.slice/*.service 2>/dev/null;; esac",
            "echo '@@docker'; docker ps --no-trunc --format '{{.ID}}\t{{.Names}}\t"
                    + "{{.Label \"com.docker.compose.project\"}}\t{{.Label \"com.docker.compose.service\"}}\t{{.Ports}}"
                    + "\t{{.Image}}' 2>/dev/null && echo '@@told'",
            // PM2 and supervisor say in the environment of what they start which application it is. That and the port
            // it was given are all that is taken: the rest can hold passwords. A port several processes share is held
            // by PM2 itself, for the ones it started.
            "echo '@@apps'; for i in $(echo \"$p\" | grep -E 'cgroup:([^ ]*(/pm2-|/supervisor|/crond?[.]|/rc-local[.]"
                    + "|/sshd?[.]|/user[.]slice)|/ |/init[.]scope)|\"PM2 v' | sed -n 's/.*pid=\\([0-9]*\\).*/\\1/p'"
                    + " | sort -un); do c=$i; case \"$(cat /proc/$i/comm 2>/dev/null)\" in "
                    + "'PM2 v'*) c=$(cat /proc/$i/task/$i/children 2>/dev/null);; esac; "
                    + "for k in $c; do printf '%s\\t' $i; grep -zsoE '^(name|pm_id|SUPERVISOR_PROCESS_NAME)=.*|"
                    + "\"(name|PORT)\":\"?[^\",}]+' /proc/$k/environ | tr '\\000\\n' '\\t\\t'; echo; done; done",
            "echo '@@over'",
            "");

    private static final Pattern PROCESS = Pattern.compile("users:\\(\\(\"([^\"]+)\",pid=(\\d+)");
    private static final Pattern GROUP = Pattern.compile("cgroup:(\\S+)");
    private static final Pattern CONTAINER = Pattern.compile("(?:docker-|/docker/)([0-9a-f]{12,64})");
    private static final Pattern PUBLISHED = Pattern.compile("^(?:.*:)?(\\d+)(?:-(\\d+))?->.*/tcp$");

    /** What PM2 calls itself, as far as the fifteen letters a process name is cut to. */
    private static final String PM2 = "PM2 v";

    /** A container that runs: how to call it, what it is made of, and the ports of the server it answers on. */
    private record Contained(String id, String name, String whole, String project, List<Integer> ports, String image) {
    }

    /** An application PM2 or supervisor started, and the port it was told to answer on, 0 when it was told none. */
    private record App(String name, int port) {
    }

    /**
     * Reads what the script printed.
     *
     * @throws IllegalArgumentException when there is nothing of the script in the answer
     */
    public static Serving parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("over")) {
            throw new IllegalArgumentException("not the answer of the ports script");
        }
        Map<String, String> groups = new HashMap<>();
        for (String line : sections.getOrDefault("groups", List.of())) {
            String[] words = line.strip().split("\\s+", 2);
            if (words.length == 2 && words[0].matches("\\d{1,19}")) {
                groups.put(Long.toHexString(Long.parseLong(words[0])), words[1]);
            }
        }
        List<Contained> containers = containers(sections.getOrDefault("docker", List.of()));
        Map<Integer, Contained> published = new HashMap<>();
        containers.forEach(one -> one.ports().forEach(port -> published.put(port, one)));
        Map<Integer, List<App>> apps = apps(sections.getOrDefault("apps", List.of()));

        // One port can be listened on at several addresses: it is reached if one of them is.
        Map<Integer, Boolean> local = new TreeMap<>();
        Map<Integer, Name> names = new HashMap<>();
        for (String line : sections.getOrDefault("ports", List.of())) {
            String[] words = line.strip().split("\\s+");
            if (words.length < 5 || !words[3].matches(".*:\\d{1,5}")) {
                continue;
            }
            int colon = words[3].lastIndexOf(':');
            int port = Integer.parseInt(words[3].substring(colon + 1));
            local.merge(port, own(words[3].substring(0, colon)), (one, other) -> one && other);
            Name said = published.containsKey(port) ? Name.of(published.get(port))
                    : name(line, port, groups, containers, apps);
            Name known = names.get(port);
            if (known == null || known.words().isEmpty()) {
                names.put(port, said);
            }
        }
        Map<Name, List<Port>> programs = new LinkedHashMap<>();
        local.forEach((port, own) -> programs.computeIfAbsent(names.get(port), key -> new ArrayList<>())
                .add(new Port(port, own)));
        List<Program> all = new ArrayList<>();
        programs.forEach((name, ports) -> {
            ports.sort(Comparator.comparing(Port::local).thenComparingInt(Port::number));
            all.add(new Program(name.words(), name.container(), List.copyOf(ports), name.kind()));
        });
        // What others reach first; what has no name last.
        all.sort(Comparator.comparing(Program::local).thenComparing((Program one) -> one.name().isEmpty())
                .thenComparingInt(one -> one.ports().get(0).number()));
        return new Serving(List.copyOf(all));
    }

    /** What holds a port: what it is called, whether it is a container, and what it is for. */
    private record Name(String words, boolean container, ServiceKind kind) {

        Name(String words) {
            this(words, false, ServiceKind.of(words));
        }

        static Name of(Contained container) {
            return new Name(container.name(), true, ServiceKind.ofImage(container.image()));
        }
    }

    private static boolean own(String address) {
        return address.startsWith("127.") || address.equals("[::1]") || address.equals("::1")
                || address.contains("%lo") || address.startsWith("[::ffff:127.");
    }

    /**
     * The service that holds it, by the group the system keeps it in; else the program itself, which only root sees
     * for the others' programs.
     */
    private static Name name(String line, int port, Map<String, String> groups, Collection<Contained> containers,
                             Map<Integer, List<App>> apps) {
        Matcher process = PROCESS.matcher(line);
        boolean seen = process.find();
        String program = seen ? process.group(1) : "";
        Matcher in = GROUP.matcher(line);
        String group = in.find() ? in.group(1) : "";
        if (group.startsWith("unreachable:")) {
            group = groups.getOrDefault(group.substring("unreachable:".length()), "");
        }
        Matcher container = CONTAINER.matcher(group);
        if (container.find()) {
            String id = container.group(1);
            return containers.stream().filter(one -> one.id().startsWith(id) || id.startsWith(one.id())).findFirst()
                    .map(Name::of).orElse(new Name(program, true, ServiceKind.of(program)));
        }
        String app = seen ? app(apps.getOrDefault(Integer.parseInt(process.group(2)), List.of()), port) : "";
        if (!app.isEmpty()) {
            return new Name(app);
        }
        String unit = unit(group);
        if (program.startsWith(PM2) || program.isEmpty() && unit.startsWith("pm2-")) {
            // Several applications share its ports, or nobody may ask which: PM2, whatever its version.
            return new Name("pm2");
        }
        return new Name(unit.isEmpty() || unit.startsWith("pm2-") || unit.startsWith("user@") || started(unit, program)
                ? program : unit);
    }

    /**
     * True when the service only started what holds the port: cron answers nobody itself, and where sessions have no
     * group of their own, what is started from one stays in the group of ssh.
     */
    private static boolean started(String unit, String program) {
        return unit.matches("crond?|anacron|atd|rc-local")
                || unit.matches("sshd?") && !program.matches("(sshd.*|systemd|init)?");
    }

    /** The application behind a port: the one told to answer on it, or the only one there is; else empty. */
    private static String app(List<App> all, int port) {
        List<String> told = all.stream().filter(one -> one.port() == port).map(App::name).distinct().toList();
        List<String> silent = all.stream().filter(one -> one.port() == 0 || all.size() == 1).map(App::name).distinct()
                .toList();
        return told.size() == 1 ? told.get(0) : told.isEmpty() && silent.size() == 1 ? silent.get(0) : "";
    }

    /** By the process that holds the ports, the applications it answers for. */
    private static Map<Integer, List<App>> apps(List<String> lines) {
        Map<Integer, List<App>> all = new HashMap<>();
        for (String line : lines) {
            String[] f = line.split("\t");
            String name = "";
            String supervised = "";
            boolean pm2 = false;
            int port = 0;
            for (int i = 1; i < f.length; i++) {
                String value = f[i].substring(f[i].indexOf(f[i].startsWith("\"") ? ':' : '=') + 1).replace("\"", "");
                if (f[i].startsWith("pm_id=")) {
                    pm2 = true;
                } else if (f[i].startsWith("SUPERVISOR_PROCESS_NAME=")) {
                    // One of several alike is called worker_00.
                    supervised = value.replaceFirst("_\\d+$", "");
                } else if (f[i].startsWith("\"PORT\"") && value.matches("\\d{1,5}")) {
                    port = port == 0 ? Integer.parseInt(value) : port;
                } else if (f[i].startsWith("name=") || f[i].startsWith("\"name\"")) {
                    pm2 |= f[i].startsWith("\"");
                    name = name.isEmpty() ? value : name;
                }
            }
            String called = pm2 && !name.isEmpty() ? name : supervised;
            if (!called.isEmpty() && f[0].matches("\\d{1,9}")) {
                all.computeIfAbsent(Integer.parseInt(f[0]), key -> new ArrayList<>()).add(new App(called, port));
            }
        }
        return all;
    }

    /** "/system.slice/system-postgresql.slice/postgresql@16-main.service" is postgresql; a session is nobody. */
    static String unit(String group) {
        String last = group.substring(group.lastIndexOf('/') + 1);
        if (!last.endsWith(".service") && !last.endsWith(".socket")) {
            return "";
        }
        String name = last.substring(0, last.lastIndexOf('.')).replace("\\x2d", "-");
        if (name.startsWith("snap.")) {
            String[] parts = name.split("\\.");
            return parts.length > 1 ? parts[1] : name;
        }
        return name.startsWith("user@") ? name : name.replaceFirst("@.*$", "");
    }

    /** What each container that runs is called, by its number, from the answer of the script. */
    public static Map<String, String> containers(String output) {
        Map<String, String> all = new HashMap<>();
        containers(Sections.split(output == null ? "" : output).getOrDefault("docker", List.of()))
                .forEach(one -> all.put(one.id(), one.name()));
        return all;
    }

    /** Whether Docker said which containers run: without it, that none is named says nothing. */
    public static boolean dockerTold(String output) {
        return Sections.split(output == null ? "" : output).containsKey("told");
    }

    /** What each container that runs is made of, by what it is called. */
    public static Map<String, String> images(String output) {
        Map<String, String> all = new HashMap<>();
        containers(Sections.split(output == null ? "" : output).getOrDefault("docker", List.of()))
                .forEach(one -> all.put(one.name(), one.image()));
        return all;
    }

    /**
     * A container as Docker knows it.
     *
     * @param whole   its whole name, which its own screen goes by
     * @param project what it is part of, empty for nothing
     */
    public record Kept(String whole, String project) {
    }

    /** Each container that runs, by what it is called here. */
    public static Map<String, Kept> kept(String output) {
        Map<String, Kept> all = new HashMap<>();
        containers(Sections.split(output == null ? "" : output).getOrDefault("docker", List.of()))
                .forEach(one -> all.put(one.name(), new Kept(one.whole(), one.project())));
        return all;
    }

    /** Called by their short names; two that would be called alike keep their whole ones. */
    private static List<Contained> containers(List<String> lines) {
        List<String[]> read = new ArrayList<>();
        Map<String, Integer> alike = new HashMap<>();
        for (String line : lines) {
            String[] f = line.split("\t", -1);
            if (f.length >= 5) {
                read.add(f);
                alike.merge(DockerContainer.shortName(f[1], f[2], f[3]), 1, Integer::sum);
            }
        }
        List<Contained> all = new ArrayList<>();
        for (String[] f : read) {
            String called = DockerContainer.shortName(f[1], f[2], f[3]);
            List<Integer> ports = new ArrayList<>();
            for (String one : f[4].split(",\\s*")) {
                Matcher published = PUBLISHED.matcher(one);
                if (published.matches()) {
                    int first = Integer.parseInt(published.group(1));
                    int last = published.group(2) == null ? first : Integer.parseInt(published.group(2));
                    for (int port = first; port <= Math.min(last, first + 200); port++) {
                        ports.add(port);
                    }
                }
            }
            all.add(new Contained(f[0], alike.get(called) == 1 ? called : f[1], f[1], f[2], ports, f.length > 5 ? f[5] : ""));
        }
        return all;
    }

    /** What answers on a port, or null when nothing does as far as is known. */
    public Program on(int port) {
        return programs.stream().filter(one -> one.ports().stream().anyMatch(held -> held.number() == port))
                .findFirst().orElse(null);
    }
}
