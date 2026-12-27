package com.kubo.monitor;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareCommands;
import com.kubo.hardware.HardwareParser;
import com.kubo.model.server.DiskPartition;
import com.kubo.monitor.parse.DisksParser;
import com.kubo.monitor.parse.MetricsParser;
import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * How a server is doing, in the few figures that let several be compared at a glance. One script, sent as the account:
 * nothing here needs root. What the server does not say stays unknown.
 *
 * @param cpu      busy share of the processor over the reading, 0 to 1, or -1 when unknown
 * @param cores    how many processors it has, or 0 when unknown
 * @param load     how many processes wanted a processor over the last minute, or -1
 * @param memory   total memory in bytes, or 0 when unknown
 * @param free     memory still available to programs, in bytes
 * @param disk     its fullest disk, or null when unknown
 * @param failed   the services that failed, or null when the server does not say
 * @param reboot   true when an update waits for a reboot
 * @param updates  updates waiting, or -1 when the server does not keep the count
 * @param uptime   seconds since it started, or -1
 * @param heat     its hottest part, or null when it has no sensor, as a rented machine
 * @param broken   the arrays and pools that miss a disk, by name
 * @param kernel   a newer kernel installed since it started, or empty
 */
public record Vitals(String hostname, String os, double cpu, int cores, double load, long memory, long free,
                     DiskPartition disk, List<String> failed, boolean reboot, int updates, long uptime,
                     Hardware.Sensor heat, List<String> broken, String kernel) {

    /** What needs a look on a server, the worst first. */
    public enum Trouble { SERVICES, ARRAY, HEAT, DISK, MEMORY, LOAD, REBOOT }

    /**
     * @param grave true for what breaks something now, false for what is about to or can wait
     */
    public record Concern(Trouble trouble, boolean grave) {
    }

    /** A server that says nothing of its hardware. */
    public Vitals(String hostname, String os, double cpu, int cores, double load, long memory, long free,
                  DiskPartition disk, List<String> failed, boolean reboot, int updates, long uptime) {
        this(hostname, os, cpu, cores, load, memory, free, disk, failed, reboot, updates, uptime, null, List.of(), "");
    }

    /** How the journal names the reading. */
    public static final String MARK = "sh -s  # kubo vitals";

    public static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            Sections.script(
                    "cpu", "head -n1 /proc/stat",
                    "host", "hostname 2>/dev/null || cat /proc/sys/kernel/hostname",
                    "os", "( . /etc/os-release && echo \"$PRETTY_NAME\" ) 2>/dev/null",
                    "cores", "grep -c '^processor' /proc/cpuinfo",
                    "load", "cat /proc/loadavg",
                    "memory", "cat /proc/meminfo",
                    "disks", DisksParser.COMMAND + " 2>/dev/null",
                    "uptime", "cat /proc/uptime",
                    "failed", "systemctl list-units --failed --plain --no-legend --no-pager 2>/dev/null || echo '!'",
                    "reboot", "[ -e /var/run/reboot-required ] && echo yes",
                    "kernel", Kernels.COMMAND,
                    "updates", "cat /var/lib/update-notifier/updates-available 2>/dev/null",
                    "heat", HardwareCommands.HEAT,
                    "arrays", HardwareCommands.ARRAYS,
                    "again", "sleep 0.4; head -n1 /proc/stat"),
            "");

    /**
     * Reads what the script printed. A figure that is missing or unreadable is unknown; the others stay.
     *
     * @throws IllegalArgumentException when there is nothing of the script in the answer
     */
    public static Vitals parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("again")) {
            throw new IllegalArgumentException("not the answer of the vitals script");
        }
        long[] memory = MetricsParser.memoryOf(sections.get("memory"));
        String load = first(sections, "load");
        String up = first(sections, "uptime");
        List<String> failed = null;
        List<String> units = sections.getOrDefault("failed", List.of("!"));
        if (!units.contains("!")) {
            failed = new ArrayList<>();
            for (String unit : units) {
                failed.add(unit.strip().split("\\s+")[0]);
            }
            failed = List.copyOf(failed);
        }
        String kernel = Kernels.waiting(sections.getOrDefault("kernel", List.of()));
        return new Vitals(first(sections, "host"), first(sections, "os"),
                MetricsParser.busy(first(sections, "cpu"), first(sections, "again")),
                (int) number(first(sections, "cores"), 0), number(load, -1), memory[0], memory[1],
                fullest(sections.getOrDefault("disks", List.of())), failed,
                !first(sections, "reboot").isEmpty() || !kernel.isEmpty(),
                updates(sections.getOrDefault("updates", List.of())), (long) number(up, -1),
                hottest(sections.getOrDefault("heat", List.of())),
                HardwareParser.broken(sections.getOrDefault("arrays", List.of())), kernel);
    }

    /**
     * The part nearest to its own limit. Boards carry sensors wired to nothing, which read what they like: only the
     * parts that say what they are count.
     */
    private static Hardware.Sensor hottest(List<String> lines) {
        return HardwareParser.heat(lines).stream().filter(one -> switch (one.part()) {
            case PROCESSOR, GRAPHICS, DISK, MEMORY -> true;
            case BOARD, NETWORK, OTHER -> false;
        }).max(java.util.Comparator.<Hardware.Sensor, Boolean>comparing(one -> one.level() == Hardware.Level.HOT)
                .thenComparing(one -> one.part() == Hardware.Part.PROCESSOR)
                .thenComparing(one -> one.celsius() / one.scale())).orElse(null);
    }

    private static String first(Map<String, List<String>> sections, String name) {
        List<String> lines = sections.getOrDefault(name, List.of());
        return lines.isEmpty() ? "" : lines.get(0).strip();
    }

    private static double number(String line, double unknown) {
        try {
            return line.isEmpty() ? unknown : Double.parseDouble(line.split("\\s+")[0]);
        } catch (NumberFormatException odd) {
            return unknown;
        }
    }

    private static DiskPartition fullest(List<String> lines) {
        DiskPartition worst = null;
        for (DiskPartition one : DisksParser.parse(String.join("\n", lines))) {
            if (worst == null || one.usedPercentage() > worst.usedPercentage()) {
                worst = one;
            }
        }
        return worst;
    }

    /** "12 updates can be applied immediately.": the count Ubuntu keeps for its login message. */
    private static int updates(List<String> lines) {
        for (String line : lines) {
            String[] words = line.strip().split("\\s+");
            if (words.length > 1 && words[0].matches("\\d{1,6}") && line.contains("can be")) {
                return Integer.parseInt(words[0]);
            }
        }
        return -1;
    }

    /** Memory in use, 0 to 1, or -1 when unknown. */
    public double memoryUsed() {
        return memory <= 0 ? -1 : Math.max(0, Math.min(1, (memory - free) / (double) memory));
    }

    /** How full the fullest disk is, 0 to 1, or -1 when unknown. */
    public double diskUsed() {
        return disk == null ? -1 : disk.usedPercentage() / 100;
    }

    /** What to look at, the worst first; empty when nothing is. */
    public List<Concern> concerns() {
        List<Concern> all = new ArrayList<>();
        if (failed != null && !failed.isEmpty()) {
            all.add(new Concern(Trouble.SERVICES, true));
        }
        if (!broken.isEmpty()) {
            all.add(new Concern(Trouble.ARRAY, true));
        }
        if (heat != null && heat.level() == Hardware.Level.HOT) {
            all.add(new Concern(Trouble.HEAT, true));
        }
        if (diskUsed() >= 0.85) {
            all.add(new Concern(Trouble.DISK, diskUsed() >= 0.93));
        }
        if (memoryUsed() >= 0.90) {
            all.add(new Concern(Trouble.MEMORY, memoryUsed() >= 0.96));
        }
        if (cores > 0 && load >= 2.0 * cores) {
            all.add(new Concern(Trouble.LOAD, false));
        }
        if (reboot) {
            all.add(new Concern(Trouble.REBOOT, false));
        }
        all.sort(java.util.Comparator.comparing(one -> !one.grave()));
        return all;
    }

    public Concern concern(Trouble trouble) {
        return concerns().stream().filter(one -> one.trouble() == trouble).findFirst().orElse(null);
    }
}
