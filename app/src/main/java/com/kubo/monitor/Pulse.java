package com.kubo.monitor;

import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What can go from well to wrong on a server between two moments: its services, its containers, what the system stopped to have its memory
 * back, and who came in. One short script, asked for again every few seconds while the home is looked at.
 *
 * @param failed the services that failed; null when the system does not say
 * @param boxes  the containers by their name, whether they run or not; null when Docker does not say
 * @param killed how many programs were stopped for their memory since the start, negative when that is not known
 * @param in     who is signed in over SSH
 * @param lines  the other end of each line to the port of SSH, as address and port
 * @param here   the address this session comes from, as the server sees it; empty when it does not say
 */
public record Pulse(List<String> failed, Map<String, Box> boxes, long killed, List<Entry> in, Set<String> lines, String here) {

    /** How a container is, as Docker tells it in one line. */
    public enum State { RUNS, STARTS, SICK, PAUSED, RESTARTS, ENDED, OTHER }

    /**
     * @param code    what it ended on, or falls on each time it is started again; negative when it did not
     * @param settled whether it has been running for long enough to say that it holds
     */
    public record Box(State state, int code, boolean settled) {

        private static final Pattern CODE = Pattern.compile("^(?:Exited|Restarting) \\((\\d+)\\)");
        private static final Pattern SETTLED = Pattern.compile("^Up (?:\\d{2,} (?:minutes|hours|days)|[2-9] minutes|About an hour|\\d+ (?:hours|days|weeks|months|years))");

        /** @param status what {@code docker ps} writes of it: "Up 3 hours (unhealthy)", "Exited (1) 2 minutes ago" */
        public static Box of(String status) {
            Matcher code = CODE.matcher(status);
            State state = status.startsWith("Restarting") ? State.RESTARTS : status.startsWith("Exited") ? State.ENDED
                    : !status.startsWith("Up") ? State.OTHER : status.endsWith("(Paused)") ? State.PAUSED : status.endsWith("(unhealthy)") ? State.SICK
                    : status.endsWith("(health: starting)") || status.endsWith("(starting)") ? State.STARTS : State.RUNS;
            return new Box(state, code.find() ? Integer.parseInt(code.group(1)) : -1, status.endsWith("(healthy)") || SETTLED.matcher(status).find());
        }

        /** Whether its program is there. */
        public boolean up() {
            return state == State.RUNS || state == State.STARTS || state == State.SICK || state == State.PAUSED;
        }
    }

    /**
     * Somebody signed in.
     *
     * @param from where from, when the system says it to this account: of a session with a terminal; empty otherwise
     * @param mine whether it is the session this was read through
     */
    public record Entry(int pid, String user, String from, boolean mine) {
    }

    /** How the journal names the reading. */
    public static final String MARK = "sh -s  # kubo pulse";

    public static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            "echo '@@failed'; systemctl list-units --failed --plain --no-legend --no-pager 2>/dev/null || echo '!'",
            "echo '@@boxes'; timeout 5 docker ps -a --format '{{.Names}}\t{{.Status}}' 2>/dev/null || echo '!'",
            // A container counts those of the machine it is on.
            "echo '@@killed'; [ -e /run/systemd/container ] || [ -e /.dockerenv ] || grep '^oom_kill ' /proc/vmstat 2>/dev/null",
            // sudo leaves out where the session comes from: the shell above it still has it.
            "c=$SSH_CONNECTION; p=$$; while [ -z \"$c\" ] && [ \"${p:-0}\" -gt 1 ]; do",
            "  c=$(tr '\\0' '\\n' 2>/dev/null < /proc/$p/environ | sed -n 's/^SSH_CONNECTION=//p')",
            "  p=$(sed -n 's/^PPid:[^0-9]*//p' /proc/$p/status 2>/dev/null)",
            "done",
            "echo '@@in'",
            // sshd calls each process it keeps after the account and its terminal, which any account may read.
            "[ -n \"$c\" ] && awk -v me=$$ '",
            "function first(f,  l) { l = \"\"; if ((getline l < f) <= 0) l = \"\"; close(f); return l }",
            "BEGIN {",
            "  for (i = 1; i < ARGC; i++) {",
            "    l = first(ARGV[i] \"/stat\"); if (!match(l, /.*[)]/)) continue",
            "    p = substr(ARGV[i], 7); split(substr(l, RLENGTH + 2), w, \" \"); up[p] = w[2]",
            "    if (l ~ /^[0-9]+ [(]sshd/) gate[++k] = p",
            "  }",
            "  for (p = me; p > 1 && (p in up); p = up[p]) mine[p] = 1",
            "  for (i = 1; i <= k; i++) {",
            "    t = first(\"/proc/\" gate[i] \"/cmdline\"); sub(/[^ -~].*/, \"\", t); sub(/ +$/, \"\", t)",
            // Between brackets are those that are not in yet.
            "    if (t ~ /^sshd(-session)?: .*@/ && t !~ /\\]$/) { sub(/^sshd(-session)?: /, \"\", t); held[gate[i]] = t }",
            "  }",
            "  for (i = 1; i <= k; i++) {",
            "    p = gate[i]; if ((p in held) && !(up[p] in held)) printf \"%s\\t%s\\t%d\\n\", p, held[p], (p in mine)",
            "  }",
            "}' /proc/[0-9]*",
            "echo '@@who'; who 2>/dev/null | grep -F ' pts/'",
            "echo '@@lines'; [ -n \"$c\" ] && ss -Htn state established \"( sport = :${c##* } )\" 2>/dev/null",
            "echo '@@here'; echo \"${c%% *}\"",
            "echo '@@over'",
            "");

    private static final Pattern TERMINAL = Pattern.compile("^(\\S+)\\s+(pts/\\d+)\\s.*\\(([^()]+)\\)\\s*$");

    /** @throws IllegalArgumentException when it is not the whole answer of the script */
    public static Pulse parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("over")) {
            throw new IllegalArgumentException("not the answer of the script that feels the pulse of a server");
        }
        List<String> units = sections.getOrDefault("failed", List.of("!"));
        List<String> failed = units.contains("!") ? null : units.stream().map(line -> line.strip().replaceFirst("^[●*]\\s+", "").split("\\s+")[0]).toList();
        List<String> containers = sections.getOrDefault("boxes", List.of("!"));
        Map<String, Box> boxes = null;
        if (!containers.contains("!")) {
            boxes = new LinkedHashMap<>();
            for (String line : containers) {
                String[] f = line.split("\t", 2);
                if (f.length == 2 && !f[0].isBlank()) {
                    // The names it goes by for others come with its own.
                    boxes.put(List.of(f[0].split(",")).stream().filter(one -> !one.contains("/")).findFirst().orElse(f[0]), Box.of(f[1].strip()));
                }
            }
        }
        String killed = String.join("", sections.getOrDefault("killed", List.of())).replaceAll("\\D+", "");
        Map<String, String> terminals = new HashMap<>();
        for (String line : sections.getOrDefault("who", List.of())) {
            Matcher one = TERMINAL.matcher(line);
            if (one.matches()) {
                terminals.put(one.group(1) + "@" + one.group(2), plain(one.group(3)));
            }
        }
        List<Entry> in = new ArrayList<>();
        for (String line : sections.getOrDefault("in", List.of())) {
            String[] f = line.split("\t", -1);
            int at = f.length < 3 ? -1 : f[1].lastIndexOf('@');
            if (at > 0 && f[0].matches("\\d{1,9}")) {
                String user = f[1].substring(0, at);
                String from = List.of(f[1].substring(at + 1).split(",")).stream().map(on -> terminals.getOrDefault(user + "@" + on, "")).filter(one -> !one.isEmpty())
                        .findFirst().orElse("");
                in.add(new Entry(Integer.parseInt(f[0]), user, from, f[2].equals("1")));
            }
        }
        Set<String> lines = new LinkedHashSet<>();
        for (String line : sections.getOrDefault("lines", List.of())) {
            String[] f = line.strip().split("\\s+");
            if (f.length >= 4) {
                lines.add(f[3]);
            }
        }
        return new Pulse(failed, boxes, killed.matches("\\d{1,18}") ? Long.parseLong(killed) : -1, List.copyOf(in), lines,
                plain(String.join("", sections.getOrDefault("here", List.of())).strip()));
    }

    /** The address alone, the way it is written everywhere else. */
    private static String plain(String address) {
        return address.replaceAll("[\\[\\]]", "").replaceFirst("^::ffff:(?=\\d+\\.)", "").replaceFirst("%.*$", "");
    }

    /** The address of one end of a line, without its port. */
    static String address(String end) {
        return plain(end.substring(0, Math.max(0, end.lastIndexOf(':'))));
    }
}
