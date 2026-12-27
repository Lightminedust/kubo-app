package com.kubo.apps;

import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What happened to the applications, read in the journals PM2 and supervisor keep of what they do. Each writes a line
 * when a process starts, when it is told to stop and when it ends: one that ends without having been told to fell.
 */
public final class LifeCommands {

    /** How much of a journal is looked at, and how many lines are kept of what it says of one application. */
    private static final int BYTES = 8_000_000;
    private static final int LINES = 300;
    private static final int SUPERVISOR_BYTES = 200_000;

    /**
     * The time on the server, which its journals are written in, and when it started: from how long it has been up,
     * because a server that is a container on another is told there when that other one started.
     */
    static final String CLOCK = "echo '@@clock'; date '+%Y-%m-%dT%H:%M:%S %z'; echo '@@booted';"
            + " date -d \"@$(awk -v now=\"$(date +%s)\" '{ print int(now - $1) }' /proc/uptime 2>/dev/null)\""
            + " '+%Y-%m-%dT%H:%M:%S' 2>/dev/null;";

    /**
     * Supervisor's programs with whether it starts them by itself, the end of its own journal, wherever it is kept,
     * and whether it starts with the server.
     */
    public static final String SUPERVISOR = CLOCK + " echo '@@auto'; supervisorctl avail; echo '@@boot';"
            + " systemctl is-enabled supervisor 2>/dev/null || systemctl is-enabled supervisord 2>/dev/null;"
            + " echo '@@life'; supervisorctl maintail -" + SUPERVISOR_BYTES + "; echo; echo '@@end'";

    /** The last lines about each application, read from the last to the first: one that keeps falling hides no other. */
    private static final String LAST_OF_EACH = "tac | awk '{ k = $0;"
            + " if (sub(/^.*App \\[/, \"\", k)) { sub(/:[^:]*\\].*$/, \"\", k); sub(/\\].*$/, \"\", k) }"
            + " else if (sub(/^.*Stopping app:/, \"\", k)) sub(/ id:[^ ]*$/, \"\", k);"
            + " else if (sub(/^.* for app /, \"\", k)) sub(/ - restarting$/, \"\", k);"
            + " else if (sub(/^.*Process /, \"#\", k)) sub(/ .*$/, \"\", k);"
            + " else sub(/^[^ ]* /, \"\", k);"
            + " if (n[k]++ < " + LINES + ") print }' | tac";

    /** Started right after its manager: with it. */
    private static final Duration ALONG = Duration.ofMinutes(2);
    /** A manager goes through its list without a pause: what starts later than this after the last one, somebody started. */
    private static final Duration NEXT = Duration.ofSeconds(20);
    /** So long after the server, a manager started with it. */
    private static final Duration BOOTING = Duration.ofMinutes(10);
    /** Stopped for less than this, it was restarted. */
    private static final Duration AT_ONCE = Duration.ofSeconds(30);
    /** The same thing done to several processes is one thing. */
    private static final Duration TOGETHER = Duration.ofMinutes(1);
    /** Falls this close to each other are one trouble. */
    private static final Duration AGAIN = Duration.ofMinutes(10);

    private static final Pattern PM2_LINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2})[T ](\\d{2}:\\d{2}:\\d{2})\\S*?:? (?:PM2 (?:log|error): )?(.*)$");
    private static final Pattern PM2_START = Pattern.compile("^App \\[(.+):(\\w+)] starting in -.*$");
    private static final Pattern PM2_EXIT = Pattern.compile(
            "^App \\[(.+?)(?::(\\w+)]|] with id \\[(\\w+)] and pid \\[\\d+],) exited with code \\[(\\d*)] via signal \\[(\\w*)].*$");
    private static final Pattern PM2_STOP = Pattern.compile("^Stopping app:(.+) id:(\\w+)$");
    private static final Pattern PM2_LIMIT = Pattern.compile("^\\[PM2]\\[WORKER] Process (\\w+) restarted because it exceeds.*$");
    private static final Pattern PM2_CHANGE = Pattern.compile("^Change detected on path .* for app (.+) - restarting$");
    /** What PM2 calls a process it is replacing. */
    private static final String REPLACED = "_old_";

    private static final Pattern SUPERVISOR_LINE = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}) (\\d{2}:\\d{2}:\\d{2}),\\d+ \\w+ (.*)$");
    private static final Pattern SUPERVISOR_START = Pattern.compile("^spawned: '(.+)' with pid \\d+$");
    private static final Pattern SUPERVISOR_EXIT = Pattern.compile(
            "^(exited|stopped): (.+) \\((?:exit status (\\d+)|terminated by (\\w+)).*\\)$");
    private static final Pattern SUPERVISOR_END = Pattern.compile("^gave up: (.+) entered FATAL state.*$");
    private static final Pattern SUPERVISOR_ROW = Pattern.compile("^(\\S+)\\s+.*?\\s(auto|manual)\\s+\\d+:\\d+$");
    private static final DateTimeFormatter CLOCK_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss xx");

    /** MANAGER_ENDS and MANAGER_STARTS are about no application: they are about all of them. */
    public enum What { START, STOP, EXIT, GAVE_UP, MANAGER_ENDS, MANAGER_STARTS }

    /**
     * One line of a journal.
     *
     * @param app  the application, empty when it is about the manager itself
     * @param id   which of its processes
     * @param why  why it was told to stop
     */
    public record Event(LocalDateTime at, What what, String app, String id, Kind why, int code, String signal) {

        private static Event of(LocalDateTime at, What what, String app, String id) {
            return new Event(at, what, app, id, null, 0, "");
        }
    }

    private LifeCommands() {
    }

    // Commands

    /**
     * What PM2 wrote of its applications in its own journal since a place in it, with the time on the server and
     * how long the journal is now: nothing after that is read, or it would be read again the next time.
     *
     * @param from how long it was the last time, 0 the first
     */
    public static String pm2(long from) {
        return "f=\"${PM2_HOME:-$HOME/.pm2}/pm2.log\"; s=$(wc -c < \"$f\" 2>/dev/null || echo 0); " + CLOCK
                + " echo '@@size'; echo \"$s\"; echo '@@life'; { if [ \"$s\" -ge " + Math.max(0, from)
                + " ]; then tail -c +" + (Math.max(0, from) + 1) + " \"$f\" | head -c \"$((s - " + Math.max(0, from)
                + "))\"; else head -c \"$s\" \"$f\"; fi; } 2>/dev/null"
                + " | tail -c " + BYTES + " | grep -aE 'exited with code|Stopping app:|starting in -|"
                + "exceeds --max-memory-restart|too many unstable restarts|Change detected on path|New PM2 Daemon started|"
                + "PM2 successfully stopped|pm2 has been killed by signal' | " + LAST_OF_EACH + "; echo '@@end'";
    }

    // Reading

    /** The time on the server, null when it did not say. */
    public static OffsetDateTime clock(String output) {
        try {
            return OffsetDateTime.parse(AppCommands.section(output, "clock").strip(), CLOCK_FORMAT);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** When the server last started, null when it does not say. */
    public static LocalDateTime booted(String output) {
        String said = AppCommands.section(output, "booted").strip();
        int day = said.indexOf('T');
        return day < 0 ? null : time(said.substring(0, day), said.substring(day + 1));
    }

    /** How long the journal is, 0 when there is none. */
    public static long size(String output) {
        try {
            return Long.parseLong(AppCommands.section(output, "size").strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** What PM2's journal says of its applications. */
    public static List<Event> parsePm2(String journal) {
        List<Event> found = new ArrayList<>();
        // The reason comes a line before: by the number of the process, or by the name of the application.
        Set<String> tooBig = new HashSet<>();
        Set<String> changed = new HashSet<>();
        String fell = "";
        for (String line : (journal == null ? "" : journal).split("\\R")) {
            Matcher row = PM2_LINE.matcher(line);
            if (!row.matches()) {
                continue;
            }
            LocalDateTime at = time(row.group(1), row.group(2));
            String said = row.group(3);
            Matcher start = PM2_START.matcher(said);
            Matcher exit = PM2_EXIT.matcher(said);
            Matcher stop = PM2_STOP.matcher(said);
            Matcher limit = PM2_LIMIT.matcher(said);
            Matcher change = PM2_CHANGE.matcher(said);
            if (at == null) {
                continue;
            }
            if (start.matches()) {
                found.add(Event.of(at, What.START, start.group(1), start.group(2)));
            } else if (exit.matches()) {
                fell = exit.group(1);
                String signal = exit.group(5);
                // PM2 writes SIGINT when no signal ended it.
                found.add(new Event(at, What.EXIT, fell, exit.group(2) == null ? exit.group(3) : exit.group(2), null,
                        exit.group(4).isEmpty() ? 0 : Integer.parseInt(exit.group(4)), signal.equals("SIGINT") ? "" : signal));
            } else if (stop.matches()) {
                Kind why = tooBig.remove(stop.group(2)) ? Kind.TOO_BIG : changed.remove(stop.group(1)) ? Kind.CHANGED
                        : Kind.RESTARTED;
                found.add(new Event(at, What.STOP, stop.group(1), stop.group(2), why, 0, ""));
            } else if (limit.matches()) {
                tooBig.add(limit.group(1));
            } else if (change.matches()) {
                changed.add(change.group(1));
            } else if (said.contains("had too many unstable restarts")) {
                // It names the script only: it is about the one that ended just before.
                found.add(Event.of(at, What.GAVE_UP, fell, ""));
            } else if (said.contains("New PM2 Daemon started")) {
                found.add(Event.of(at, What.MANAGER_STARTS, "", ""));
            } else if (said.contains("PM2 successfully stopped") || said.startsWith("pm2 has been killed by signal")) {
                found.add(Event.of(at, What.MANAGER_ENDS, "", ""));
            }
        }
        return found;
    }

    /** What supervisor's journal says of its programs, which it names without their group. */
    public static List<Event> parseSupervisor(String journal) {
        List<Event> found = new ArrayList<>();
        for (String line : (journal == null ? "" : journal).split("\\R")) {
            Matcher row = SUPERVISOR_LINE.matcher(line);
            LocalDateTime at = row.matches() ? time(row.group(1), row.group(2)) : null;
            if (at == null) {
                continue;
            }
            String said = row.group(3);
            Matcher start = SUPERVISOR_START.matcher(said);
            Matcher exit = SUPERVISOR_EXIT.matcher(said);
            Matcher end = SUPERVISOR_END.matcher(said);
            if (start.matches()) {
                found.add(Event.of(at, What.START, start.group(1), ""));
            } else if (exit.matches()) {
                if (exit.group(1).equals("stopped")) {
                    found.add(new Event(at, What.STOP, exit.group(2), "", Kind.RESTARTED, 0, ""));
                }
                found.add(new Event(at, What.EXIT, exit.group(2), "", null, exit.group(3) == null ? 0
                        : Integer.parseInt(exit.group(3)), exit.group(4) == null ? "" : exit.group(4)));
            } else if (end.matches()) {
                found.add(Event.of(at, What.GAVE_UP, end.group(1), ""));
            } else if (said.startsWith("supervisord started with pid")) {
                found.add(Event.of(at, What.MANAGER_STARTS, "", ""));
            } else if (said.matches("received SIG\\w+ indicating (exit|restart) request")) {
                found.add(Event.of(at, What.MANAGER_ENDS, "", ""));
            }
        }
        return found;
    }

    /** Which programs supervisor starts by itself, by their names. */
    public static Map<String, Boolean> parseAutostart(String output) {
        Map<String, Boolean> found = new HashMap<>();
        for (String line : (output == null ? "" : output).split("\\R")) {
            Matcher row = SUPERVISOR_ROW.matcher(line.strip());
            if (row.matches()) {
                found.put(row.group(1), row.group(2).equals("auto"));
            }
        }
        return found;
    }

    private static LocalDateTime time(String day, String hour) {
        try {
            return LocalDateTime.parse(day + "T" + hour);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    // What it comes to

    /**
     * What happened to one application, by the lines of its manager's journal.
     *
     * @param names  what the journal calls it: its name, or that of each of its programs
     * @param booted when the server last started, or null
     */
    public static AppLife life(Set<String> names, List<Event> events, LocalDateTime booted) {
        Telling telling = new Telling(booted);
        int heard = 0;
        for (Event event : events) {
            boolean its = names.contains(event.app());
            if (its || event.app().isEmpty()) {
                telling.hear(event);
                heard += its ? 1 : 0;
            }
            if (event.what() == What.START) {
                telling.launched(event.app() + ":" + event.id(), event.at());
            }
        }
        return telling.told(heard >= LINES);
    }

    /** Several times the same thing, while it is being told. */
    private static final class Same {

        private final Kind kind;
        private final LocalDateTime first;
        private final Map<String, Integer> times = new HashMap<>();
        private LocalDateTime last;
        private int code;
        private String signal = "";
        private boolean up;

        private Same(Kind kind, LocalDateTime at, boolean up) {
            this.kind = kind;
            this.first = at;
            this.last = at;
            this.up = up;
        }

        /** What is done to all of its processes is done once; each fall is one. */
        private Moment moment() {
            int count = kind.bad() || kind == Kind.ENDED ? times.values().stream().mapToInt(Integer::intValue).sum()
                    : times.values().stream().mapToInt(Integer::intValue).max().orElse(1);
            return new Moment(kind, first, last, Math.max(1, count), Math.max(1, times.size()), code, signal, up);
        }
    }

    /** A process that ended, and why it was told to; null when it was not. */
    private record Out(LocalDateTime at, Kind why, Same fall) {
    }

    private static final class Telling {

        private final List<Same> all = new ArrayList<>();
        private final Set<String> alive = new HashSet<>();
        private final Map<String, Kind> asked = new HashMap<>();
        private final Map<String, Out> out = new HashMap<>();
        private final LocalDateTime booted;
        private LocalDateTime manager;
        /** The processes its manager started since it started itself, and when the last of them was. */
        private final Set<String> launches = new HashSet<>();
        private LocalDateTime launched;
        private boolean withServer;
        private boolean closing;
        /** It ran before: when it starts with its manager, it comes back. */
        private boolean known;

        private Telling(LocalDateTime booted) {
            this.booted = booted;
        }

        private void hear(Event event) {
            // What a manager stops before it ends itself is not somebody stopping an application.
            if (closing && event.what() != What.MANAGER_STARTS) {
                return;
            }
            switch (event.what()) {
                case MANAGER_ENDS -> {
                    leave(one -> !within(one, event.at(), TOGETHER));
                    closing = true;
                }
                case MANAGER_STARTS -> {
                    leave(one -> true);
                    closing = false;
                    // Only the first one after the server started, started with it.
                    withServer = booted != null && !event.at().isBefore(booted) && within(booted, event.at(), BOOTING)
                            && (manager == null || manager.isBefore(booted));
                    manager = event.at();
                    launched = event.at();
                    launches.clear();
                }
                case STOP -> asked.put(event.id(), event.why());
                case EXIT -> ends(event);
                case START -> starts(event.at(), event.id());
                case GAVE_UP -> {
                    Same falls = all.isEmpty() ? null : all.get(all.size() - 1);
                    boolean its = falls != null && falls.kind == Kind.FELL;
                    Same end = new Same(Kind.GIVEN_UP, its ? falls.first : event.at(), !alive.isEmpty());
                    end.last = event.at();
                    if (its) {
                        // The falls it comes after are what it is about.
                        end.times.putAll(falls.times);
                        end.code = falls.code;
                        end.signal = falls.signal;
                        all.remove(falls);
                    }
                    all.add(end);
                }
            }
        }

        /** One more process of the list its manager goes through; one that falls and starts again counts once. */
        private void launched(String process, LocalDateTime at) {
            if (alongside(at) && launches.add(process)) {
                launched = at;
            }
        }

        /** Whether what starts now is started by a manager that has just started itself. */
        private boolean alongside(LocalDateTime at) {
            return manager != null && within(manager, at, ALONG) && within(launched, at, NEXT);
        }

        /** The manager is gone: nothing it ran runs any more. */
        private void leave(Predicate<LocalDateTime> before) {
            stopped(before);
            alive.clear();
            asked.clear();
            out.clear();
        }

        private void ends(Event event) {
            if (event.id().startsWith(REPLACED)) {
                asked.remove(event.id());
                add(Kind.RELOADED, event.at(), event.id(), true);
                return;
            }
            Kind why = asked.remove(event.id());
            alive.remove(event.id());
            Same fall = null;
            if (why == null) {
                fall = add(event.code() == 0 && event.signal().isEmpty() ? Kind.ENDED : Kind.FELL, event.at(), event.id(),
                        !alive.isEmpty());
                fall.code = event.code();
                fall.signal = event.signal();
            }
            out.put(event.id(), new Out(event.at(), why, fall));
        }

        private void starts(LocalDateTime at, String id) {
            Out before = out.remove(id);
            boolean others = !alive.isEmpty();
            if (before != null && before.fall() != null) {
                before.fall().up = true;
            } else if (before != null && within(before.at(), at, AT_ONCE)) {
                add(before.why(), at, id, true);
            } else if (!others) {
                if (before != null) {
                    add(Kind.STOPPED, before.at(), id, false);
                }
                add(!known || !alongside(at) ? Kind.STARTED
                        : withServer ? Kind.REBOOTED : Kind.RETURNED, at, id, true);
            }
            // Anything else is one more process of an application that is running.
            alive.add(id);
            known = true;
        }

        /** What was told to stop and never started again, when nothing of the application is left running. */
        private void stopped(Predicate<LocalDateTime> when) {
            if (alive.isEmpty()) {
                out.values().stream().filter(one -> one.why() != null).map(Out::at).max(Comparator.naturalOrder())
                        .filter(when).ifPresent(at -> add(Kind.STOPPED, at, "", false));
            }
        }

        private Same add(Kind kind, LocalDateTime at, String id, boolean up) {
            Same last = all.isEmpty() ? null : all.get(all.size() - 1);
            Duration near = kind == Kind.FELL || kind == Kind.ENDED ? AGAIN : TOGETHER;
            Same one = last != null && last.kind == kind && within(last.last, at, near) ? last : new Same(kind, at, up);
            if (one != last) {
                all.add(one);
            }
            one.last = at;
            one.up = up;
            one.times.merge(id.startsWith(REPLACED) ? id.substring(REPLACED.length()) : id, 1, Integer::sum);
            return one;
        }

        private AppLife told(boolean cut) {
            stopped(any -> true);
            return new AppLife(all.stream().map(Same::moment).sorted(Comparator.comparing(Moment::last)).toList(), cut);
        }

        private static boolean within(LocalDateTime before, LocalDateTime after, Duration most) {
            return Duration.between(before, after).compareTo(most) <= 0;
        }
    }
}
