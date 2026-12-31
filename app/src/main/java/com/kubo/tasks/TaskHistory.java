package com.kubo.tasks;

import com.kubo.connection.ServerConnection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * What the logs of a server have already told of its tasks. A journal can weigh gigabytes, and a small server takes a
 * minute to go through them: it is read once, and each look after that asks only for what was written since. Kept as
 * long as the connection, and shared by every screen that looks at the tasks.
 */
final class TaskHistory {

    /** How many runs of a line, or of a service, are kept: as many as {@code look.sh} gives at most. */
    private static final int RUNS = 60;
    private static final int EVENTS = 120;
    private static final int LINES = 8_000;
    /** What was being written at the last look may not have been read. */
    private static final long BACK = 60;

    /** What an account sees, then what root sees. */
    private static final Map<ServerConnection, TaskHistory[]> ALL = new WeakHashMap<>();

    static TaskHistory of(ServerConnection connection, boolean root) {
        synchronized (ALL) {
            return ALL.computeIfAbsent(connection, key -> new TaskHistory[]{new TaskHistory(), new TaskHistory()})[root ? 1 : 0];
        }
    }

    private final Set<String> names = new HashSet<>();
    private final Set<String> units = new HashSet<>();
    /** The server's clock at the last look that was read to its end; 0 before the first. */
    private long looked;
    private String boot = "";
    private String boots = "";
    /** How many times the starts of the machine were asked for in vain. */
    private int vain;
    private List<String> ran = List.of();
    private String alive = "";
    private boolean closed;
    private long from;
    private final Map<String, String> runs = new LinkedHashMap<>();
    private final Map<String, Long> replaced = new HashMap<>();
    private final Set<String> kept = new LinkedHashSet<>();
    private final Set<String> timed = new LinkedHashSet<>();
    private final Map<String, String> keptWords = new HashMap<>();
    private final Map<String, String> timedWords = new HashMap<>();
    private final Set<String> syslog = new LinkedHashSet<>();

    /**
     * What {@code look.sh} is told of the logs: from when on, what ran at the last look and the start of the machine it
     * was in. All there is, when a name comes that was never asked for.
     */
    synchronized String next(Collection<String> names, Collection<String> units) {
        boolean known = looked > 0 && this.names.containsAll(names) && this.units.containsAll(units);
        return (known ? looked - BACK : 0) + " '" + (known && !ran.isEmpty() ? String.join(" ", ran) : "-") + "' '"
                + (boot.isEmpty() ? "-" : boot) + "'";
    }

    /** True once the logs have been read. */
    synchronized boolean told() {
        return looked > 0;
    }

    /**
     * Takes what was just read in, and gives everything that is known since the first look, in the same words.
     *
     * @param parts the sections of the answer; without an end it was cut, and what is missing is asked for again
     */
    synchronized Map<String, String> with(Map<String, String> parts, Collection<String> names, Collection<String> units) {
        boolean whole = parts.containsKey("end");
        if (parts.containsKey("log")) {
            closed = false;
        }
        for (String line : lines(parts, "log", whole)) {
            String[] said = line.split("\t", 6);
            if (line.equals("closed")) {
                closed = true;
            } else if (said[0].equals("C") && said.length == 6) {
                // The same run is told with its end once it has one.
                runs.merge(said[1] + " " + said[3] + " " + said[4] + " " + said[5], line,
                        (old, now) -> old.split("\t", 4)[2].isEmpty() ? now : old);
            } else if (said[0].equals("R") && said.length > 2) {
                replaced.merge(said[2], number(said[1]), Math::max);
            } else if (said[0].equals("F") && said.length > 1) {
                from = from == 0 ? number(said[1]) : Math.min(from, number(said[1]));
            }
        }
        events(lines(parts, "own", whole), "K", kept, keptWords);
        events(lines(parts, "units", whole), "T", timed, timedWords);
        syslog.addAll(lines(parts, "syslog", whole));
        trim();
        if (parts.containsKey("boot")) {
            String now = parts.get("boot").strip();
            String said = parts.getOrDefault("boots", "").strip();
            if (!said.isEmpty()) {
                boots = said;
            } else if (!now.equals(boot)) {
                boots = "";
                vain++;
            }
            // It takes the longest to say: asked for once more when it could not be said in time, not at each look.
            boot = boots.isEmpty() && vain < 2 ? "" : now;
        }
        long at = number(parts.getOrDefault("at", "").strip());
        if (at > 0) {
            alive = parts.getOrDefault("alive", "");
            if (whole) {
                looked = at;
                this.names.addAll(names);
                this.units.addAll(units);
                ran = lines(parts, "alive", true).stream().map(line -> line.strip().split("\\s+", 6))
                        .filter(said -> said.length == 6 && said[0].matches("\\d{1,9}") && said[4].matches("\\d{1,12}"))
                        .map(said -> said[0] + ":" + Math.max(1, at - number(said[4]) - 5)).limit(60).toList();
            }
        }
        Map<String, String> all = new HashMap<>(parts);
        all.put("log", log());
        all.put("own", text(kept, keptWords));
        all.put("units", text(timed, timedWords));
        all.put("syslog", String.join("\n", syslog));
        all.put("boots", boots);
        all.put("alive", alive);
        if (at <= 0 && looked > 0) {
            all.put("at", String.valueOf(looked));
        }
        return all;
    }

    private String log() {
        StringBuilder text = new StringBuilder(closed ? "closed\n" : "");
        runs.values().forEach(line -> text.append(line).append('\n'));
        replaced.forEach((user, at) -> text.append("R\t").append(at).append('\t').append(user).append('\n'));
        return from == 0 ? text.toString() : text.append("F\t").append(from).append('\n').toString();
    }

    /** The events of these, the last one first, then the last words of each. */
    private static String text(Set<String> events, Map<String, String> words) {
        return String.join("\n", events) + "\n" + String.join("\n", words.values()) + "\n";
    }

    private static void events(List<String> lines, String sort, Set<String> events, Map<String, String> words) {
        for (String line : lines) {
            String[] said = line.split("\t", 3);
            if (said[0].equals(sort) && said.length == 3) {
                // Something new of it: what it wrote last was another time.
                if (events.add(line)) {
                    words.remove(said[1]);
                }
            } else if (said[0].equals("L") && said.length > 1) {
                words.put(said[1], line);
            }
        }
    }

    /** What is older than what is shown goes. */
    private void trim() {
        Map<String, Integer> seen = new HashMap<>();
        List<Map.Entry<String, String>> newest = new ArrayList<>(runs.entrySet());
        newest.sort(Comparator.comparingLong((Map.Entry<String, String> run) -> -number(run.getValue().split("\t", 3)[1])));
        for (Map.Entry<String, String> run : newest) {
            String[] said = run.getValue().split("\t", 6);
            if (seen.merge(said[4] + " " + said[5], 1, Integer::sum) > RUNS) {
                runs.remove(run.getKey());
            }
        }
        sorted(kept, EVENTS);
        sorted(timed, RUNS * 8);
        if (syslog.size() > LINES) {
            List<String> last = List.copyOf(syslog).subList(syslog.size() - LINES, syslog.size());
            syslog.clear();
            syslog.addAll(last);
        }
    }

    private static void sorted(Set<String> events, int most) {
        List<String> all = new ArrayList<>(events);
        all.sort(Comparator.comparingLong((String line) -> -number(line.split("\t", 4)[2])));
        Map<String, Integer> seen = new HashMap<>();
        events.clear();
        for (String line : all) {
            if (seen.merge(line.split("\t", 3)[1], 1, Integer::sum) <= most) {
                events.add(line);
            }
        }
    }

    /** The lines of a section. The last one of an answer that was cut may be half of one. */
    private static List<String> lines(Map<String, String> parts, String name, boolean whole) {
        List<String> lines = parts.getOrDefault(name, "").lines().map(line -> line.replaceAll("\\r$", ""))
                .filter(line -> !line.isBlank()).toList();
        return whole || lines.isEmpty() ? lines : lines.subList(0, lines.size() - 1);
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
