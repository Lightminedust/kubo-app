package com.kubo.services;

import com.kubo.command.Script;
import com.kubo.files.ShellQuote;
import com.kubo.model.apps.AppLife;
import com.kubo.model.services.BootState;
import com.kubo.model.services.BootStory;
import com.kubo.model.services.BootTimes;
import com.kubo.model.services.Change;
import com.kubo.model.services.Door;
import com.kubo.model.services.Host;
import com.kubo.model.services.Lasting;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServiceUnit.Spared;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Starter;
import com.kubo.model.services.Trouble;
import com.kubo.model.services.UnitFacts;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.network.ListeningSocket;
import com.kubo.network.NetworkCommands;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the server prints of its services, read back: {@code read.sh} gives all of them, {@code look.sh} the life and
 * the files of one, {@code changed.sh} what was written since they started, {@code boot.sh} what the server waited for.
 */
public final class ServiceReading {

    public static final String READ = Script.of(ServiceReading.class, "read.sh");
    private static final String LOOK = Script.of(ServiceReading.class, "look.sh");
    private static final String CHANGED = Script.of(ServiceReading.class, "changed.sh");
    public static final String BOOT = Script.of(ServiceReading.class, "boot.sh");

    private static final Pattern MARKER = Pattern.compile("^@@([a-z]+)\\s*(.*)$");
    private static final Pattern PORT = Pattern.compile(":(\\d+)(?: \\((\\w+)\\))?$");
    /** For how long what is done once at start-up may take, and until when after its kernel a server is starting. */
    private static final Duration AT_ONCE = Duration.ofMinutes(1);
    private static final Duration STARTING = Duration.ofMinutes(5);
    /** Of the ports Docker holds, those that are its own; the others are those of the containers. */
    private static final Set<Integer> DOCKERS = Set.of(2375, 2376, 2377, 7946, 9323);

    private ServiceReading() {
    }

    /**
     * What one service wrote of its life.
     *
     * @param closed   the account may not read the journal: what is here is not all there is
     * @param read     false when the journal did not answer in time, or not at all
     * @param settings the file Kubo keeps beside its own, empty when there is none
     * @param file     its files as systemd reads them
     * @param trouble  what was looked at to know why it does not run, nothing for one that did not fail
     * @param reads    what its program reads its settings from, of what is there
     */
    public record Look(AppLife life, boolean closed, boolean read, String settings, String file, Trouble trouble,
                       List<Kept> reads) {

        public Look {
            reads = List.copyOf(reads);
        }
    }

    /** A file or a folder of settings. */
    public record Kept(String path, boolean folder) {
    }

    /** @param failed whether what it needs is to be looked at too, for somebody to be told why it does not run */
    public static String look(String unit, UnitFacts facts, boolean failed) {
        StringBuilder script = new StringBuilder("set -- ").append(ShellQuote.quote(ServiceCommands.checked(unit)));
        String check = failed ? ServiceSettings.check(unit) : null;
        if (failed) {
            Set<String> needed = new LinkedHashSet<>(List.of(facts.program(), facts.folder()));
            needed.addAll(facts.reads());
            needed.stream().filter(path -> path.startsWith("/")).limit(12).forEach(path -> script.append(' ')
                    .append(ShellQuote.quote(path)));
        }
        script.append('\n').append(LOOK).append("\necho '@@reads'\n");
        ServiceSettings.reads(unit, facts).stream().filter(path -> path.startsWith("/") && path.chars()
                .noneMatch(Character::isISOControl)).limit(12).map(ShellQuote::quote).forEach(path -> script.append("[ -d ")
                .append(path).append(" ] && printf 'd\\t%s\\n' ").append(path).append(" || { [ -e ").append(path)
                .append(" ] && printf 'f\\t%s\\n' ").append(path).append("; }\n"));
        return script.append(check == null ? "" : "echo '@@check'\n( " + check + " ) 2>&1\necho \"@@checked $?\"\n")
                .append("echo '@@end'\n").toString();
    }

    /** Asks which of these files were written since: each line has a service, when it started, a kind and a path. */
    public static String changed(List<String> lines) {
        // What the script reads is in the script: nothing else says where it ends but this word on a line of its own.
        return "{\n" + CHANGED + "\n} <<'KUBO_END'\n" + String.join("\n", lines) + "\nKUBO_END";
    }

    // All of them

    public static ServicesReport report(String output) {
        Map<String, List<String>> parts = parts(output);
        if (parts.containsKey("absent")) {
            return new ServicesReport(List.of(), Map.of(), Map.of(), List.of(), null, Host.UNKNOWN,
                    List.of(ServicesReport.NO_SYSTEMD));
        }
        Map<String, String> manager = properties(parts.getOrDefault("boot", List.of()));
        long finished = number(manager.get("FinishTimestampMonotonic"));
        // A container has the clock of the server it is on, which started long before; some are given one of their own.
        long before = "yes".equals(manager.get("container")) ? Math.max(0, number(manager.get("UserspaceTimestampMonotonic"))) / 1000 : 0;
        Host host = host(parts.getOrDefault("now", List.of()), finished, before);
        List<Starter> starters = starters(parts.getOrDefault("starters", List.of()));
        Set<String> forgotten = Set.copyOf(parts.getOrDefault("forgotten", List.of()));
        Map<String, UnitFacts> facts = new LinkedHashMap<>();
        List<ServiceUnit> units = new ArrayList<>();
        for (Map<String, String> block : blocks(parts.getOrDefault("services", List.of()))) {
            String name = block.getOrDefault("Id", "");
            UnitFacts its = new UnitFacts(block);
            // An older systemd tells the other names of a service as if they were services: they all answer with its own.
            if (!name.endsWith(".service") || facts.putIfAbsent(name, its) != null) {
                continue;
            }
            units.add(unit(name, its, host, starters.stream().filter(one -> one.starts().equals(name)).toList(),
                    forgotten.contains(name)));
        }
        List<String> unreadable = new ArrayList<>();
        if (units.isEmpty()) {
            unreadable.add("no service listed");
        }
        Map<String, List<Door>> doors = doors(parts, unreadable);
        return new ServicesReport(units, facts, doors, starters, times(manager), host, unreadable);
    }

    private static ServiceUnit unit(String name, UnitFacts facts, Host host, List<Starter> starters, boolean forgotten) {
        // Its condition was looked at and not met: it is meant for another kind of machine.
        boolean unmet = !facts.text("ConditionTimestamp").isEmpty() && !facts.text("ConditionResult").equals("yes");
        boolean called = starters.stream().anyMatch(Starter::armed);
        String state = facts.text("UnitFileState");
        ServiceUnit unit = new ServiceUnit(name, facts.text("Description"), facts.said().getOrDefault("LoadState", "loaded"),
                facts.text("ActiveState"), facts.text("SubState"), forgotten && state.equals("enabled-runtime") ? BootState.DISABLED
                : BootState.of(state), facts.text("Type"), facts.startup(host.started()), unmet ? Spared.UNMET : called
                ? Spared.CALLED : done(name, facts, host) ? Spared.DONE : Spared.NOTHING);
        // What does not start by itself, and that a socket or a timer starts, comes back like any other.
        return unit.standing() == Standing.WILL_NOT_RETURN && starters.stream().anyMatch(one -> one.boot() == BootState.ENABLED)
                ? unit.withBoot(BootState.INDIRECT) : unit;
    }

    /**
     * It started with the server, ended well by itself soon after, and nothing was to start it again: some of what a system
     * does once is not said to be so in its file. One that somebody wrote here and that ends at once is not expected to.
     */
    private static boolean done(String name, UnitFacts facts, Host host) {
        Instant since = facts.since();
        Instant stopped = facts.stopped();
        if (facts.written(name) || !facts.policy().equals("no") || !facts.text("ExecMainCode").equals("1") || facts.status() != 0
                || since == null || stopped == null || host.now() == null || host.up() <= 0) {
            return false;
        }
        Instant booted = host.now().minusMillis(host.up());
        return !stopped.isBefore(since) && Duration.between(since, stopped).compareTo(AT_ONCE) < 0
                && Duration.between(booted, since).compareTo(STARTING) < 0;
    }

    /** @param before for how long the clock had been going when what is read began to start, in milliseconds */
    private static Host host(List<String> lines, long finished, long before) {
        Map<String, Long> numbers = new HashMap<>();
        String[] clock = lines.isEmpty() ? new String[0] : lines.get(0).split("\\s+");
        for (String line : lines) {
            String[] words = line.split("\\s+");
            if (words.length == 2) {
                numbers.put(words[0], number(words[1]));
            }
        }
        ZoneOffset zone = clock.length < 2 ? ZoneOffset.UTC : zone(clock[1]);
        long up = Math.max(0, numbers.getOrDefault("up", 0L));
        return new Host(clock.length == 0 || number(clock[0]) <= 0 ? null : Instant.ofEpochSecond(number(clock[0])), zone,
                lines.size() < 2 ? "" : lines.get(1).replace("-", ""), (int) Math.max(0, numbers.getOrDefault("cores", 0L)),
                1024 * Math.max(0, numbers.getOrDefault("MemTotal", 0L)), 1024 * Math.max(0, numbers.getOrDefault("MemAvailable", 0L)),
                Math.max(0, finished), up > before ? up - before : up, Math.max(0, numbers.getOrDefault("busy", 0L)),
                Math.max(0, numbers.getOrDefault("all", 0L)));
    }

    private static ZoneOffset zone(String text) {
        try {
            return ZoneOffset.of(text);
        } catch (java.time.DateTimeException e) {
            return ZoneOffset.UTC;
        }
    }

    /** Each part of the start is counted from the kernel's own clock; the first two are what came before it. */
    static BootTimes times(Map<String, String> manager) {
        long finished = number(manager.get("FinishTimestampMonotonic"));
        long services = number(manager.get("UserspaceTimestampMonotonic"));
        if (finished <= 0 || services < 0 || finished < services) {
            return null;
        }
        // The kernel of a container is the one of the server it is on, which started long before.
        boolean container = "yes".equals(manager.get("container"));
        long firmware = container ? 0 : Math.max(0, number(manager.get("FirmwareTimestampMonotonic")));
        long loader = container ? 0 : Math.max(0, number(manager.get("LoaderTimestampMonotonic")));
        long initrd = container ? 0 : Math.max(0, number(manager.get("InitRDTimestampMonotonic")));
        return new BootTimes(micros(Math.max(0, firmware - loader)), micros(loader), micros(container ? 0 : initrd > 0 ? initrd
                : services), micros(initrd > 0 ? services - initrd : 0), micros(finished - services));
    }

    private static Duration micros(long value) {
        return Duration.ofNanos(value * 1000);
    }

    private static List<Starter> starters(List<String> lines) {
        List<Starter> starters = new ArrayList<>();
        for (Map<String, String> block : blocks(lines)) {
            for (String starts : block.getOrDefault("Triggers", "").split("\\s+")) {
                if (starts.endsWith(".service")) {
                    starters.add(new Starter(block.getOrDefault("Id", ""), starts, "active".equals(block.get("ActiveState")),
                            BootState.of(block.get("UnitFileState")), UnitFacts.parseMoment(block.get("NextElapseUSecRealtime")),
                            UnitFacts.parseMoment(block.get("LastTriggerUSec"))));
                }
            }
        }
        return starters;
    }

    // Their ports

    /** @param unreadable told when nobody says who holds one of them */
    public static Map<String, List<Door>> doors(Map<String, List<String>> parts, List<String> unreadable) {
        Map<Integer, String> groups = new HashMap<>();
        for (String line : parts.getOrDefault("groups", List.of())) {
            String[] words = line.split("\\s+", 2);
            if (words.length == 2) {
                groups.put((int) number(words[0]), words[1]);
            }
        }
        Map<String, String> triggers = new HashMap<>();
        Map<String, Map<Integer, Door>> found = new LinkedHashMap<>();
        for (Map<String, String> block : blocks(parts.getOrDefault("starters", List.of()))) {
            String starts = block.getOrDefault("Triggers", "").split("\\s+")[0];
            triggers.put(block.getOrDefault("Id", ""), starts);
            for (String listen : block.getOrDefault("Listen", "").split("\n")) {
                Matcher port = PORT.matcher(listen.strip());
                if (!listen.startsWith("/") && port.find() && number(port.group(1)) > 0 && number(port.group(1)) < 65536) {
                    add(found, starts, (int) number(port.group(1)), "Datagram".equals(port.group(2)),
                            listen.startsWith("127.") || listen.startsWith("[::1]"));
                }
            }
        }
        for (String line : parts.getOrDefault("ports", List.of())) {
            ListeningSocket socket = NetworkCommands.parseSocket(line).orElse(null);
            if (socket == null) {
                continue;
            }
            String unit = socket.unit().isEmpty() ? NetworkCommands.unitIn(groups.getOrDefault(socket.pid(), ""))
                    : socket.unit();
            unit = unit.endsWith(".socket") ? triggers.getOrDefault(unit, "") : unit;
            if (unit.isEmpty() && socket.pid() <= 0 && !line.contains("cgroup:") && !unreadable.contains(ServicesReport.PORTS)) {
                unreadable.add(ServicesReport.PORTS);
            }
            if (!unit.endsWith(".service") || unit.equals("docker.service") && !DOCKERS.contains(socket.port())) {
                continue;
            }
            add(found, unit, socket.port(), socket.protocol() == ListeningPort.Protocol.UDP,
                    socket.exposure() == ListeningPort.Exposure.LOCAL);
        }
        Map<String, List<Door>> doors = new LinkedHashMap<>();
        // What somebody calls first: a port of UDP is most often there for the service itself.
        found.forEach((unit, ports) -> doors.put(unit, ports.values().stream().sorted(Comparator.comparing(Door::udp)
                .thenComparing(Door::port)).toList()));
        return doors;
    }

    private static void add(Map<String, Map<Integer, Door>> found, String unit, int port, boolean udp, boolean near) {
        // The same port on several addresses is as open as the most open of them.
        found.computeIfAbsent(unit, any -> new TreeMap<>()).merge(udp ? -port : port, new Door(port, udp, near), (one, other) ->
                new Door(port, udp, one.near() && other.near()));
    }

    // One of them

    public static Look look(String output, ZoneOffset zone, ServiceUnit unit) {
        Map<String, List<String>> parts = parts(output);
        List<String> life = parts.getOrDefault("life", List.of());
        String code = parts.getOrDefault("code", List.of("")).get(0);
        // Nothing to read is told with a code of its own by some versions.
        boolean read = code.equals("0") || code.equals("1") && life.isEmpty();
        return new Look(UnitLife.of(life, zone, unit), parts.containsKey("closed"), read,
                String.join("\n", parts.getOrDefault("settings", List.of())).strip(),
                String.join("\n", parts.getOrDefault("file", List.of())).strip(), trouble(parts), reads(parts));
    }

    private static List<Kept> reads(Map<String, List<String>> parts) {
        return parts.getOrDefault("reads", List.of()).stream().filter(line -> line.matches("[df]\t/.*"))
                .map(line -> new Kept(line.substring(2), line.startsWith("d"))).toList();
    }

    /** "shop-mailer.service: Failed at step EXEC spawning /opt/shop/mailer: No such file or directory". */
    private static final Pattern STEP = Pattern.compile("step ([A-Z_]+) spawning (.+): ([^:]+)$");
    private static final Pattern AROUND = Pattern.compile("argv\\[]=(.*?) ; ignore_errors=.* ; code=(\\w+) ; status=(\\d+)");

    private static Trouble trouble(Map<String, List<String>> parts) {
        Matcher step = STEP.matcher(String.join("", parts.getOrDefault("step", List.of())).strip());
        boolean stopped = step.find();
        List<Trouble.Around> around = new ArrayList<>();
        for (String line : parts.getOrDefault("around", List.of())) {
            Matcher failed = AROUND.matcher(line);
            if (failed.find()) {
                around.add(new Trouble.Around(failed.group(1).strip(), (int) number(failed.group(3)), !failed.group(2)
                        .equals("exited")));
            }
        }
        Map<String, Trouble.Needed> files = new LinkedHashMap<>();
        for (String line : parts.getOrDefault("needed", List.of())) {
            String[] words = line.split("\t", -1);
            if (words.length == 4) {
                Trouble.State state = state(words[1]);
                files.put(words[0], new Trouble.Needed(state, state == Trouble.State.THERE ? words[1] : "", words[2],
                        state(words[3])));
            }
        }
        String code = parts.getOrDefault("checked", List.of("0")).get(0);
        return new Trouble(stopped ? step.group(1) : "", stopped ? step.group(2) : "", stopped ? step.group(3) : "", around,
                files, ServiceSettings.wrong(String.join("\n", parts.getOrDefault("check", List.of())), (int) number(code)));
    }

    private static Trouble.State state(String word) {
        return word.equals("missing") ? Trouble.State.MISSING : word.isEmpty() || word.equals("closed") ? Trouble.State.CLOSED
                : Trouble.State.THERE;
    }

    /** What was written since each service started, the newest first. */
    public static Map<String, List<Change>> changes(String output) {
        Map<String, List<Change>> changes = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            String[] words = line.split("\t", 4);
            if (words.length == 4 && number(words[2]) > 0) {
                Change.Kind kind = switch (words[1]) {
                    case "program" -> Change.Kind.PROGRAM;
                    case "code" -> Change.Kind.CODE;
                    case "unit" -> Change.Kind.UNIT;
                    default -> Change.Kind.SETTINGS;
                };
                // What git wrote is said of the folder it is in.
                String path = words[3].endsWith(ServiceSettings.GIT) ? words[3].substring(0, words[3].length()
                        - ServiceSettings.GIT.length()) : words[3];
                changes.computeIfAbsent(words[0], any -> new ArrayList<>()).add(new Change(kind, path,
                        Instant.ofEpochSecond(number(words[2]))));
            }
        }
        changes.replaceAll((unit, all) -> all.stream().sorted(Comparator.comparing(Change::at).reversed()).toList());
        return changes;
    }

    // The start of the server

    private static final Pattern LINK = Pattern.compile(
            "^([\\s`|│└├─-]*)([^\\s@]\\S*\\.[a-z]+)(?: @(.+?))?(?: \\+(.+))?$");

    /** What the server waited for, the first thing first; null when systemd would not say. */
    public static BootStory boot(String output) {
        List<BootStory.Step> steps = new ArrayList<>();
        int depth = -1;
        for (String line : parts(output).getOrDefault("chain", List.of())) {
            Matcher link = LINK.matcher(line.stripTrailing());
            // Only the first of each branch: it is the one that was waited for.
            if (!link.matches() || link.group(1).length() <= depth) {
                continue;
            }
            depth = link.group(1).length();
            Duration at = Lasting.parse(link.group(3));
            Duration took = Lasting.parse(link.group(4));
            if (at != null) {
                steps.add(0, new BootStory.Step(link.group(2), at, took == null ? Duration.ZERO : took));
            }
        }
        return steps.isEmpty() ? null : new BootStory(steps);
    }

    // What everything above is read from

    /** What each {@code @@name} introduces; what is written after a name is its first line. */
    private static Map<String, List<String>> parts(String output) {
        Map<String, List<String>> parts = new LinkedHashMap<>();
        List<String> lines = new ArrayList<>();
        for (String line : output.split("\\R", -1)) {
            Matcher marker = MARKER.matcher(line);
            if (marker.matches()) {
                lines = parts.computeIfAbsent(marker.group(1), any -> new ArrayList<>());
                if (!marker.group(2).isEmpty()) {
                    lines.add(marker.group(2));
                }
            } else {
                lines.add(line);
            }
        }
        return parts;
    }

    private static Map<String, String> properties(List<String> lines) {
        return blocks(lines).stream().findFirst().orElse(Map.of());
    }

    /** One block for each unit, with a blank line between them. A property said twice has both, on a line each. */
    private static List<Map<String, String>> blocks(List<String> lines) {
        List<Map<String, String>> blocks = new ArrayList<>();
        Map<String, String> block = new LinkedHashMap<>();
        for (String line : lines) {
            int equals = line.indexOf('=');
            if (equals > 0) {
                block.merge(line.substring(0, equals), line.substring(equals + 1), (one, other) -> one + "\n" + other);
            } else if (line.isBlank() && !block.isEmpty()) {
                blocks.add(block);
                block = new LinkedHashMap<>();
            }
        }
        if (!block.isEmpty()) {
            blocks.add(block);
        }
        return blocks;
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text == null ? "" : text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
