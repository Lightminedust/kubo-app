package com.kubo.docker;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Around.What;
import com.kubo.model.network.Firewall;
import com.kubo.monitor.parse.Sections;
import com.kubo.network.FirewallCommands;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads what stands around the containers: the firewall, the disk, the size of their logs, what Docker remembers. */
public final class AroundCommands {

    /** The rules of the firewall, for {@link #wall}: which it is, and what it says when it is root that asks. */
    public static final String WALL = "echo '@@tools'; " + FirewallCommands.DETECT + "\n"
            + "if [ \"$(id -u)\" = 0 ]; then\n"
            + "echo '@@ufw'; command -v ufw >/dev/null 2>&1 && { " + FirewallCommands.UFW + "; }\n"
            + "echo '@@firewalld'; command -v firewall-cmd >/dev/null 2>&1 && { " + FirewallCommands.FIREWALLD + "; }\n"
            + "fi\n";

    /**
     * Every line is a reading that costs little. The size of a log takes root, as do the rules of a firewall. Docker keeps its last
     * 256 events and no more, and the checks of the containers fill most of them.
     */
    public static final String READ = "echo '@@who'; id -u\n"
            + "echo '@@logs'; docker ps -aq --no-trunc | xargs -r docker inspect --format '{{.Id}} {{.LogPath}}' 2>/dev/null"
            + " | while read -r i p; do [ -n \"$p\" ] || continue; t=0\n"
            + "for n in $(stat -c %s \"$p\" \"$p\".* 2>/dev/null); do t=$((t + n)); done; [ $t = 0 ] || echo \"$i $t\"; done\n"
            + WALL
            + "if [ \"$(id -u)\" = 0 ]; then\n"
            + "echo '@@guard'; iptables -S DOCKER-USER 2>/dev/null | grep '^-A' | grep -v -- '-j RETURN$'\n"
            + "fi\n"
            + "echo '@@space'; d=$(docker info --format '{{.DockerRootDir}}' 2>/dev/null); echo \"$d\"\n"
            + "df -PB1 \"$d\" 2>/dev/null | tail -n 1\n"
            + "echo '@@here'; hostname -I 2>/dev/null; grep '^btime' /proc/stat\n"
            + "echo '@@events'; n=$(date +%s); timeout 5 docker events --since $((n - 86400)) --until \"$n\" --filter type=container"
            + " --filter event=die --filter event=oom --filter event=start --filter event=create --filter event=destroy"
            + " --filter event=health_status --format '{{.Time}}|{{.Action}}|{{index .Actor.Attributes \"name\"}}"
            + "|{{index .Actor.Attributes \"image\"}}|{{index .Actor.Attributes \"exitCode\"}}' 2>/dev/null\n"
            + "true";

    private AroundCommands() {
    }

    public static Around parse(String output) {
        Map<String, List<String>> parts = Sections.split(output);
        boolean root = one(parts, "who").equals("0");
        Map<String, Long> logs = new HashMap<>();
        for (String line : parts.getOrDefault("logs", List.of())) {
            String[] part = line.strip().split("\\s+");
            if (part.length == 2 && part[1].matches("\\d{1,18}")) {
                logs.put(part[0], Long.parseLong(part[1]));
            }
        }
        List<String> space = parts.getOrDefault("space", List.of());
        long size = 0;
        long free = 0;
        String folder = "";
        for (String line : space) {
            String[] part = line.strip().split("\\s+");
            if (part.length >= 6 && part[1].matches("\\d{1,18}") && part[3].matches("\\d{1,18}")) {
                size = Long.parseLong(part[1]);
                free = Long.parseLong(part[3]);
            } else if (line.startsWith("/")) {
                folder = line.strip();
            }
        }
        List<String> addresses = new ArrayList<>();
        Instant booted = null;
        for (String line : parts.getOrDefault("here", List.of())) {
            String[] part = line.strip().split("\\s+");
            if (part[0].equals("btime") && part.length == 2 && part[1].matches("\\d{1,12}")) {
                booted = Instant.ofEpochSecond(Long.parseLong(part[1]));
            } else {
                addresses.addAll(List.of(part));
            }
        }
        List<Around.Event> events = new ArrayList<>();
        parts.getOrDefault("events", List.of()).forEach(line -> event(line, events));
        return new Around(root, wall(parts, root), !parts.getOrDefault("guard", List.of()).isEmpty(), logs, folder, size, free, addresses,
                booted, events);
    }

    /** @param root whether it was root that asked: its rules are told to nobody else */
    public static Firewall wall(Map<String, List<String>> parts, boolean root) {
        List<Firewall.Kind> tools = FirewallCommands.parseTools(String.join("\n", parts.getOrDefault("tools", List.of())));
        boolean ufw = tools.contains(Firewall.Kind.UFW);
        boolean firewalld = tools.contains(Firewall.Kind.FIREWALLD);
        if (!root) {
            return ufw || firewalld ? Firewall.of(ufw ? Firewall.Kind.UFW : Firewall.Kind.FIREWALLD, Firewall.State.UNREADABLE)
                    : Firewall.unchecked();
        }
        Firewall first = ufw ? FirewallCommands.parseUfw(String.join("\n", parts.getOrDefault("ufw", List.of()))) : null;
        if (firewalld && (first == null || first.state() != Firewall.State.ACTIVE)) {
            Firewall other = FirewallCommands.parseFirewalld(String.join("\n", parts.getOrDefault("firewalld", List.of())));
            first = first == null || other.state() == Firewall.State.ACTIVE ? other : first;
        }
        return first != null ? first : Firewall.of(Firewall.Kind.NONE, Firewall.State.ABSENT);
    }

    private static void event(String line, List<Around.Event> events) {
        String[] part = line.strip().split("\\|", -1);
        if (part.length != 5 || !part[0].matches("\\d{1,12}") || part[2].isEmpty()) {
            return;
        }
        What what = switch (part[1]) {
            case "create" -> What.MADE;
            case "start" -> What.STARTED;
            case "die" -> What.ENDED;
            case "oom" -> What.OUT_OF_MEMORY;
            case "destroy" -> What.GONE;
            case "health_status: healthy" -> What.WELL;
            case "health_status: unhealthy" -> What.UNWELL;
            default -> null;
        };
        if (what != null) {
            events.add(new Around.Event(Instant.ofEpochSecond(Long.parseLong(part[0])), what, part[2], part[3],
                    part[4].matches("\\d{1,3}") ? Integer.parseInt(part[4]) : 0));
        }
    }

    private static String one(Map<String, List<String>> parts, String name) {
        List<String> lines = parts.getOrDefault(name, List.of());
        return lines.isEmpty() ? "" : lines.get(0).strip();
    }
}
