package com.kubo.health;

import com.kubo.health.Finding.Fix;
import com.kubo.health.Finding.Item;
import com.kubo.monitor.parse.Sections;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.kubo.i18n.Words.t;

/**
 * What goes wrong under every program without any of them saying it: a disk that takes no new file or none at all, programs
 * stopped because the memory ran out, a clock nobody sets, and the containers that would not come back after a restart.
 */
final class MachineCheck {

    static final String MARK = "sh -s  # kubo machine";

    static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            "echo '@@files'; df -P -i 2>/dev/null | grep '^/dev/' | grep -v '^/dev/loop'",
            // Closed by the system, which does that to a disk it found faults on: only where it was meant to be open.
            "echo '@@closed'; awk '$3 ~ /^(ext[234]|xfs|btrfs|f2fs)$/ && $4 ~ /^ro(,|$)/ { print $2 }' /proc/mounts",
            "echo '@@open'; awk '$1 !~ /^#/ && $4 !~ /(^|,)ro(,|$)/ { print $2 }' /etc/fstab 2>/dev/null",
            // A container counts those of the machine it is on.
            "echo '@@stopped'; [ -e /run/systemd/container ] || [ -e /.dockerenv ]"
                    + " || awk '$1 == \"oom_kill\" { print $2 }' /proc/vmstat",
            "echo '@@victims'; journalctl -k -b -q --no-pager -o short-unix 2>/dev/null | grep -F 'Killed process ' | tail -n 40",
            "echo '@@clock'; timedatectl show 2>/dev/null | grep -E '^(CanNTP|NTP|NTPSynchronized)='",
            "echo '@@up'; cut -d. -f1 /proc/uptime",
            "echo '@@unasked'; [ -S /var/run/docker.sock ] && ! [ -w /var/run/docker.sock ] && echo docker",
            "echo '@@docker'; ids=$(docker ps -q 2>/dev/null) && [ -n \"$ids\" ] && docker inspect -f '{{.Name}}\t{{if index"
                    + " .Config.Labels \"com.docker.swarm.task\"}}swarm{{else}}{{.HostConfig.RestartPolicy.Name}}{{end}}' $ids"
                    + " 2>/dev/null",
            "echo '@@over'",
            "");

    private static final Pattern VICTIM = Pattern.compile("^(\\d+)(?:\\.\\d+)? .*Killed process \\d+ \\(([^)]+)\\)");
    private static final Set<String> COMES_BACK = Set.of("always", "unless-stopped", "swarm");
    /** After that long, nobody looks into why the memory ran out. */
    private static final Duration OLD = Duration.ofDays(7);

    /** A program the system stopped to have its memory back. */
    record Victim(String name, Instant at) {
    }

    /**
     * @param full     the filesystems, by the part of their files that is used, in percent
     * @param closed   the ones that can only be read though they were meant to be written on
     * @param stopped  how many programs were stopped for their memory since the start, negative when it is not known
     * @param clock    what the system says of who sets its clock; empty when it does not say
     * @param mortal   the containers a restart would not bring back, null when none runs or when nobody could tell
     * @param unasked  whether Docker is there and does not answer to this account
     */
    record Machine(Map<String, Integer> full, List<String> closed, long stopped, List<Victim> victims, Map<String, String> clock,
                   long up, List<String> mortal, boolean unasked) {
    }

    private MachineCheck() {
    }

    static Machine parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("over")) {
            throw new IllegalArgumentException("not the answer of the script that reads the machine");
        }
        Map<String, Integer> full = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("files", List.of())) {
            Matcher row = Pattern.compile("^\\S+\\s+\\d+\\s+\\d+\\s+\\d+\\s+(\\d+)%\\s+(/.*)$").matcher(line.strip());
            if (row.matches()) {
                full.put(row.group(2), Integer.parseInt(row.group(1)));
            }
        }
        List<String> open = sections.getOrDefault("open", List.of()).stream().map(String::strip).toList();
        List<String> closed = sections.getOrDefault("closed", List.of()).stream().map(String::strip).filter(open::contains)
                .distinct().toList();
        long stopped = first(sections, "stopped");
        List<Victim> victims = new ArrayList<>();
        for (String line : sections.getOrDefault("victims", List.of())) {
            Matcher one = VICTIM.matcher(line);
            if (stopped > 0 && one.find()) {
                victims.add(new Victim(one.group(2), Instant.ofEpochSecond(Long.parseLong(one.group(1)))));
            }
        }
        Map<String, String> clock = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("clock", List.of())) {
            String[] said = line.strip().split("=", 2);
            if (said.length == 2) {
                clock.put(said[0], said[1]);
            }
        }
        List<String> containers = sections.getOrDefault("docker", List.of()).stream().filter(line -> line.contains("\t")).toList();
        List<String> mortal = new ArrayList<>();
        for (String line : containers) {
            String[] said = line.strip().split("\t", 2);
            String name = said[0].replaceFirst("^/", "");
            // Those of a cluster are started again by the cluster.
            if (!name.startsWith("k8s_") && !COMES_BACK.contains(said.length < 2 ? "" : said[1].strip())) {
                mortal.add(name);
            }
        }
        return new Machine(full, closed, stopped, List.copyOf(victims), clock, Math.max(0, first(sections, "up")),
                containers.isEmpty() ? null : List.copyOf(mortal),
                !sections.getOrDefault("unasked", List.of()).stream().allMatch(String::isBlank));
    }

    private static long first(Map<String, List<String>> sections, String name) {
        List<String> lines = sections.getOrDefault(name, List.of());
        String said = lines.isEmpty() ? "" : lines.get(0).strip();
        return said.matches("\\d{1,18}") ? Long.parseLong(said) : -1;
    }

    static List<Finding> findings(Machine machine, Instant now) {
        List<Finding> found = new ArrayList<>();
        for (String mount : machine.closed()) {
            found.add(Finding.fix("machine", t("nothing can be written on {0}", mount), t("the system closed it after an error of the disk"),
                    mount));
        }
        machine.full().forEach((mount, used) -> {
            if (used >= 90) {
                String title = t("{0}% of the files {1} can hold", used, mount);
                String detail = t("at 100% no new file is possible, whatever the room left");
                found.add(used >= 98 ? Finding.fix("machine", title, detail, mount) : Finding.look("machine", title, detail, mount));
            }
        });
        Instant latest = machine.victims().stream().map(Victim::at).max(Instant::compareTo).orElse(null);
        if (machine.stopped() > 0 && (latest == null ? machine.up() < OLD.toSeconds() : Duration.between(latest, now).compareTo(OLD) < 0)) {
            Map<String, Long> times = new LinkedHashMap<>();
            machine.victims().forEach(one -> times.merge(one.name(), 1L, Long::sum));
            found.add(Finding.look("machine", machine.stopped() == 1 ? t("1 program stopped for lack of memory")
                    : t("{0} programs stopped for lack of memory", machine.stopped()), t("the system took their memory back"), "")
                    .with(times.entrySet().stream().map(one -> new Item(one.getKey(), one.getValue() == 1 ? t("once")
                            : t("{0} times", one.getValue()), "")).toList(), Fix.NONE));
        }
        if ("yes".equals(machine.clock().get("CanNTP")) && "no".equals(machine.clock().get("NTP"))) {
            found.add(Finding.look("machine", t("nobody sets the clock"), t("certificates and tasks go by it"), "")
                    .with(List.of(), Fix.CLOCK));
        } else if ("yes".equals(machine.clock().get("NTP")) && "no".equals(machine.clock().get("NTPSynchronized"))
                && machine.up() > 3600) {
            found.add(Finding.look("machine", t("no time server answered the clock"), t("certificates and tasks go by it"), ""));
        }
        if (machine.mortal() != null && !machine.mortal().isEmpty()) {
            List<String> names = machine.mortal();
            found.add(Finding.look("docker", names.size() == 1 ? t("1 container not started at boot")
                    : t("{0} containers not started at boot", names.size()), t("gone after a restart of the server"), names.get(0))
                    .with(names.stream().map(one -> new Item(one, "", one)).toList(), Fix.CONTAINERS_AT_BOOT));
        }
        if (machine.unasked()) {
            found.add(Finding.unseen("docker", t("whether the containers start at boot"), t("docker needs root"), ""));
        }
        if (found.stream().noneMatch(one -> one.area().equals("machine")) && !machine.full().isEmpty()) {
            List<String> well = new ArrayList<>();
            if (machine.stopped() == 0) {
                well.add(t("never short of memory"));
            }
            if ("yes".equals(machine.clock().get("NTPSynchronized"))) {
                well.add(t("on time"));
            }
            found.add(Finding.fine("machine", t("the machine is well"), String.join("  ·  ", well)));
        }
        return found;
    }
}
