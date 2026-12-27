package com.kubo.monitor;

import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who uses the processor and the memory of a server, as its system counts them. One reading says who holds the memory;
 * two of them say what each took of the processor in between. The account signed in is enough.
 *
 * <p>What systemd or Docker keeps in a group of its own is one program, however many processes it is made of, and the
 * group still counts for those that ended. What shares a group, as the apps PM2 runs or what was started from a session,
 * is told apart process by process.
 *
 * @param ticks     what the processors counted since the start, all of them together
 * @param idle      the part of it nobody used
 * @param memory    in bytes
 * @param available what could still be given, in bytes
 * @param apps      the apps of PM2, by the process each one is
 * @param here      the address this session comes from, as the server sees it; empty when it does not say
 */
public record Usage(long ticks, long idle, long memory, long available, List<Group> groups, List<Process> processes,
                    Map<Integer, String> apps, String here) {

    /**
     * @param worked in microseconds of processor since it started
     * @param bytes  what it holds of the memory and nobody else could have instead
     * @param first  what its first process is called
     */
    public record Group(String path, long worked, long bytes, int count, String first) {
    }

    /** @param unit the service it is in the group of, empty when none */
    public record Process(int pid, int parent, long worked, long bytes, String called, String unit) {
    }

    /** What a program is, which says where it is looked after. */
    public enum What { SERVICE, APP, CONTAINER, MACHINE, PROGRAM }

    /**
     * What one program uses.
     *
     * @param key what its own screen knows it by, empty when it has none
     * @param cpu the part of all the processors it took, from 0 to 1
     */
    public record Share(String name, What what, String key, double cpu, long bytes) {

        private Share with(double cpu, long bytes) {
            return new Share(name, what, key, this.cpu + cpu, this.bytes + bytes);
        }
    }

    /** How the journal names the reading. */
    public static final String MARK = "sh -s  # kubo use";

    /**
     * One awk that opens the files itself: a process that ends meanwhile is only passed over, and nothing else is
     * started. Of the processes that share a group, those that hardly count are left out.
     */
    public static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            "echo '@@here'; echo \"${SSH_CLIENT%% *}\"",
            "echo '@@use'",
            "awk -v page=\"$(getconf PAGESIZE 2>/dev/null || echo 4096)\" '",
            "function first(f,  l) { l = \"\"; if ((getline l < f) <= 0) l = \"\"; close(f); return l }",
            "function held(pid,  w) { split(first(\"/proc/\" pid \"/statm\"), w, \" \"); return (w[2] - w[3]) * page }",
            "BEGIN {",
            "  print first(\"/proc/stat\")",
            "  while ((getline l < \"/proc/meminfo\") > 0) if (l ~ /^Mem(Total|Available):/) print l",
            "  for (i = 1; i < ARGC; i++) {",
            "    d = ARGV[i]",
            "    if (d ~ /[.]pid$/) { l = first(d); if (l != \"\") print \"app\\t\" l \"\\t\" d; continue }",
            "    l = first(d \"/stat\"); if (!match(l, /.*[)]/)) continue",
            "    name = substr(l, index(l, \"(\") + 1, RLENGTH - index(l, \"(\") - 1)",
            "    split(substr(l, RLENGTH + 2), w, \" \"); pid = substr(d, 7)",
            "    if (w[2] == 2 || pid == 2) continue",
            "    worked = (w[12] + w[13]) * 10000; g = \"\"; f = d \"/cgroup\"",
            "    while ((getline l < f) > 0) {",
            "      if (l ~ /^[0-9]+:name=systemd:/) { sub(/^[^:]*:[^:]*:/, \"\", l); g = l }",
            "      else if (l ~ /^0::/ && (g == \"\" || g == \"/\")) g = substr(l, 4)",
            "    }",
            "    close(f)",
            "    if (g == \"\" || g == \"/\" || g ~ /\\/(pm2-|supervisor|crond?[.]|rc-local[.]|sshd?[.@])/"
                    + " || g ~ /\\/(init|session-[^\\/]*)[.]scope$/) {",
            "      size = held(pid)",
            "      if (worked >= 1000000 || size >= 8000000 || name ~ /^PM2/ || name == \"sshd\" && w[2] == 1)"
                    + " printf \"one\\t%d\\t%d\\t%.0f\\t%.0f\\t%s\\t%s\\n\", pid, w[2], worked, size, name, g",
            "      continue",
            "    }",
            "    if (!(g in n)) called[g] = name",
            "    n[g]++; all[g] = all[g] \" \" pid; sum[g] += worked",
            "  }",
            "  for (g in n) {",
            "    used = \"\"; size = -1; f = \"/sys/fs/cgroup\" g \"/cpu.stat\"",
            "    while ((getline l < f) > 0) if (l ~ /^usage_usec /) { used = substr(l, 12); break }",
            "    close(f); f = \"/sys/fs/cgroup\" g \"/memory.stat\"",
            "    while ((getline l < f) > 0) {",
            "      if (l ~ /^anon /) size = substr(l, 6) + 0",
            "      else if (l ~ /^shmem /) { size += substr(l, 7); break }",
            "    }",
            "    close(f)",
            "    if (used == \"\") used = sprintf(\"%.0f\", sum[g])",
            "    if (size < 0) { size = 0; k = split(all[g], w, \" \"); for (i = 1; i <= k; i++) size += held(w[i]) }",
            "    printf \"group\\t%s\\t%.0f\\t%d\\t%s\\t%s\\n\", used, size, n[g], called[g], g",
            "  }",
            "}' /proc/[0-9]* \"${PM2_HOME:-$HOME/.pm2}\"/pids/*.pid /home/*/.pm2/pids/*.pid /root/.pm2/pids/*.pid",
            "echo '@@over'",
            "");

    /** The processors count in hundredths of a second, whatever the machine. */
    private static final double TICK = 10_000;

    private static final Pattern CONTAINER =
            Pattern.compile("(?:docker-|/docker/|libpod-|cri-containerd-|crio-)([0-9a-f]{12,64})");
    private static final Pattern GUEST = Pattern.compile("machine-qemu\\\\x2d\\d+\\\\x2d(.+?)\\.scope|/qemu\\.slice/(\\d+)\\.scope");
    private static final Pattern LXC = Pattern.compile("/lxc(?:\\.payload\\.|/)([^/]+)");
    private static final Pattern APP = Pattern.compile("([^/]+)-\\d+\\.pid$");

    /**
     * @throws IllegalArgumentException when there is nothing of the script in the answer
     */
    public static Usage parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("over")) {
            throw new IllegalArgumentException("not the answer of the script that reads who uses the machine");
        }
        long ticks = 0;
        long idle = 0;
        long memory = 0;
        long available = 0;
        List<Group> groups = new ArrayList<>();
        List<Process> processes = new ArrayList<>();
        Map<Integer, String> apps = new HashMap<>();
        for (String line : sections.getOrDefault("use", List.of())) {
            String[] f = line.split("\t", -1);
            if (line.startsWith("cpu ")) {
                String[] counted = line.strip().split("\\s+");
                // The time of the guests is already in the first two.
                for (int i = 1; i < Math.min(counted.length, 9); i++) {
                    ticks += number(counted[i]);
                    idle += i == 4 || i == 5 ? number(counted[i]) : 0;
                }
            } else if (line.startsWith("Mem")) {
                long bytes = number(line.replaceAll("\\D+", "")) * 1024;
                memory = line.startsWith("MemTotal") ? bytes : memory;
                available = line.startsWith("MemAvailable") ? bytes : available;
            } else if (f[0].equals("group") && f.length >= 6) {
                groups.add(new Group(f[5], number(f[1]), number(f[2]), (int) number(f[3]), f[4]));
            } else if (f[0].equals("one") && f.length >= 6) {
                processes.add(new Process((int) number(f[1]), (int) number(f[2]), number(f[3]), number(f[4]), f[5],
                        f.length > 6 ? Serving.unit(f[6]) : ""));
            } else if (f[0].equals("app") && f.length >= 3) {
                Matcher named = APP.matcher(f[2]);
                if (named.find()) {
                    apps.put((int) number(f[1]), named.group(1));
                }
            }
        }
        return new Usage(ticks, idle, memory, available, List.copyOf(groups), List.copyOf(processes), Map.copyOf(apps),
                String.join("", sections.getOrDefault("here", List.of())).strip());
    }

    private static long number(String text) {
        String digits = text.strip();
        return digits.matches("\\d{1,18}") ? Long.parseLong(digits) : 0;
    }

    /** What the programs hold of the memory together. */
    public long used() {
        return Math.max(0, memory - available);
    }

    /** How busy the processors were since that reading, from 0 to 1; negative when that cannot be told. */
    public double busySince(Usage before) {
        long span = before == null ? 0 : ticks - before.ticks;
        return span <= 0 ? -1 : Math.max(0, Math.min(1, 1 - (idle - before.idle) / (double) span));
    }

    /**
     * What each program holds, and what it took of the processors since that reading: nothing when there was none.
     *
     * @param containers what the containers are called, by their number
     */
    public List<Share> since(Usage before, Map<String, String> containers) {
        double span = before == null ? 0 : (ticks - before.ticks) * TICK;
        Map<String, Long> groupsThen = new HashMap<>();
        Map<Integer, Long> processesThen = new HashMap<>();
        if (span > 0) {
            before.groups.forEach(one -> groupsThen.put(one.path(), one.worked()));
            before.processes.forEach(one -> processesThen.put(one.pid(), one.worked()));
        }
        Map<String, Share> all = new LinkedHashMap<>();
        for (Group group : groups) {
            // One that was not there then, or that counts from zero again, started meanwhile.
            long then = groupsThen.getOrDefault(group.path(), 0L);
            long worked = group.worked() >= then ? group.worked() - then : group.worked();
            Share its = called(group, containers);
            all.merge(its.what() + its.name(), its.with(span > 0 ? worked / span : 0, group.bytes()),
                    (one, other) -> one.with(other.cpu(), other.bytes()));
        }
        Map<Integer, Process> known = new HashMap<>();
        processes.forEach(one -> known.put(one.pid(), one));
        for (Process process : processes) {
            // One seen for the first time may only have been too small to be told until then.
            long then = processesThen.getOrDefault(process.pid(), process.worked());
            Share its = called(process, known);
            all.merge(its.what() + its.name(), its.with(span > 0 ? Math.max(0, process.worked() - then) / span : 0, process.bytes()),
                    (one, other) -> one.with(other.cpu(), other.bytes()));
        }
        return List.copyOf(all.values());
    }

    /** True when a container runs whose name is not known yet. */
    public boolean strangers(Map<String, String> containers) {
        return groups.stream().anyMatch(one -> {
            Matcher id = CONTAINER.matcher(one.path());
            return id.find() && container(id.group(1), containers) == null;
        });
    }

    private static Share called(Group group, Map<String, String> containers) {
        Matcher inside = LXC.matcher(group.path());
        if (inside.find()) {
            return new Share(inside.group(1), What.CONTAINER, "", 0, 0);
        }
        Matcher id = CONTAINER.matcher(group.path());
        if (id.find()) {
            String name = container(id.group(1), containers);
            return new Share(name == null ? group.first() : name, What.CONTAINER, name == null ? "" : name, 0, 0);
        }
        Matcher guest = GUEST.matcher(group.path());
        if (guest.find()) {
            String name = guest.group(1) == null ? guest.group(2) : guest.group(1).replace("\\x2d", "-");
            return new Share(name, What.MACHINE, name, 0, 0);
        }
        String unit = Serving.unit(group.path());
        if (unit.isEmpty() || unit.startsWith("user@")) {
            return new Share(group.first(), What.PROGRAM, "", 0, 0);
        }
        String last = group.path().substring(group.path().lastIndexOf('/') + 1).replace("\\x2d", "-");
        // What an account keeps running for itself is not among the services of the server.
        boolean own = group.path().contains("/user@");
        return new Share(unit, own ? What.PROGRAM : What.SERVICE, own ? "" : last.replaceFirst("\\.service$", ""), 0, 0);
    }

    private Share called(Process process, Map<Integer, Process> known) {
        Process one = process;
        for (int up = 0; one != null && up < 12; up++) {
            String app = apps.get(one.pid());
            if (app != null) {
                return new Share(app, What.APP, app, 0, 0);
            }
            one = known.get(one.parent());
        }
        // Read by itself because of what is started from its sessions, the way in is a service all the same.
        if (process.called().matches("sshd(-session|-auth)?")) {
            String way = processes.stream().map(Process::unit).filter(unit -> unit.matches("sshd?")).findFirst().orElse("");
            if (!way.isEmpty()) {
                return new Share(way, What.SERVICE, way, 0, 0);
            }
        }
        return new Share(process.called().startsWith("PM2") ? "pm2" : process.called(), What.PROGRAM, "", 0, 0);
    }

    private static String container(String id, Map<String, String> containers) {
        return containers.entrySet().stream().filter(one -> one.getKey().startsWith(id) || id.startsWith(one.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }
}
