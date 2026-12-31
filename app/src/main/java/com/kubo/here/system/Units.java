package com.kubo.here.system;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** What runs behind on this computer, asked about and told what to do as systemd is. */
public abstract class Units {

    private final Readings system;

    protected Units(Readings system) {
        this.system = system;
    }

    /** All of them. */
    protected abstract Collection<Unit> units() throws IOException, InterruptedException;

    /** The one of that name, or null. */
    protected abstract Unit unit(String name) throws IOException, InterruptedException;

    /** What is done at given hours. */
    protected abstract List<Clock> clocks() throws IOException, InterruptedException;

    /** The one a unit stands for, a timer or what it starts, or null. */
    protected abstract Clock clock(String unit) throws IOException, InterruptedException;

    /**
     * Does what systemctl is asked for.
     *
     * @param now true to start or stop it as well when it is only switched
     * @return why it was not done, or nothing
     */
    protected abstract String act(String verb, String unit, boolean now) throws IOException, InterruptedException;

    /** Switches this computer off, or on again. */
    protected abstract String leave(boolean again) throws IOException, InterruptedException;

    // systemctl

    public int systemctl(Call call) throws IOException, InterruptedException {
        List<String> words = new ArrayList<>();
        Set<String> wanted = new LinkedHashSet<>();
        List<String> types = new ArrayList<>();
        List<String> states = new ArrayList<>();
        boolean value = false;
        boolean quiet = false;
        boolean now = false;
        boolean every = false;
        List<String> args = call.args();
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.equals("--")) {
                words.addAll(args.subList(i + 1, args.size()));
                break;
            }
            if (!arg.startsWith("-") || arg.equals("-")) {
                words.add(arg);
                continue;
            }
            int equal = arg.indexOf('=');
            String key = arg.startsWith("--") && equal > 0 ? arg.substring(0, equal) : arg;
            String given = arg.startsWith("--") && equal > 0 ? arg.substring(equal + 1) : null;
            switch (key) {
                case "-p", "--property" -> wanted.addAll(List.of((given != null ? given : ++i < args.size() ? args.get(i) : "").split(",")));
                case "-t", "--type" -> types.addAll(List.of((given != null ? given : ++i < args.size() ? args.get(i) : "").split(",")));
                case "--state" -> states.addAll(List.of((given != null ? given : ++i < args.size() ? args.get(i) : "").split(",")));
                case "--value" -> value = true;
                case "-q", "--quiet" -> quiet = true;
                case "--now" -> now = true;
                case "-a", "--all" -> every = true;
                case "-n", "--lines", "-o", "--output", "-H", "-M" -> {
                    if (given == null) {
                        i++;
                    }
                }
                case "--failed" -> states.add("failed");
                case "--version" -> {
                    call.line("systemd 0 (" + system.machine("kernel") + " " + system.machine("version") + ")");
                    return 0;
                }
                default -> {
                    if (arg.startsWith("-p") && !arg.startsWith("--")) {
                        wanted.addAll(List.of(arg.substring(2).split(",")));
                    }
                }
            }
        }
        String verb = words.isEmpty() ? "list-units" : words.remove(0);
        return switch (verb) {
            case "show" -> show(call, words, wanted, value);
            case "list-units" -> {
                timers(call, types, every || states.isEmpty(), true);
                yield units(call, types, states, every);
            }
            case "list-unit-files" -> {
                timers(call, types, words.isEmpty(), false);
                yield files(call, types, words);
            }
            case "is-active" -> is(call, words, quiet, true);
            case "is-enabled" -> is(call, words, quiet, false);
            case "is-failed" -> {
                Unit one = words.isEmpty() ? null : unit(words.get(0));
                if (!quiet) {
                    call.line(one == null ? "inactive" : one.active());
                }
                yield one != null && one.failed() ? 0 : 1;
            }
            case "is-system-running" -> {
                boolean failed = units().stream().anyMatch(Unit::failed);
                call.line(failed ? "degraded" : "running");
                yield failed ? 1 : 0;
            }
            case "status" -> status(call, words);
            case "cat" -> cat(call, words);
            case "start", "stop", "restart", "try-restart", "reload", "reload-or-restart", "enable", "disable", "mask", "unmask" ->
                    act(call, verb, words, now);
            case "daemon-reload", "reset-failed", "daemon-reexec" -> 0;
            case "list-timers", "list-sockets", "list-dependencies", "list-jobs" -> 0;
            case "reboot", "poweroff" -> leave(call, verb.equals("reboot"));
            default -> call.fail("Unknown command verb " + verb + ".");
        };
    }

    /** What is done at given hours, among the units. */
    private void timers(Call call, List<String> types, boolean wanted, boolean live) throws IOException, InterruptedException {
        if (!wanted || !types.isEmpty() && !types.contains("timer")) {
            return;
        }
        for (Clock job : clocks()) {
            call.line(job.unit() + ".timer " + (live ? "loaded " + (job.on() ? "active waiting " : "inactive dead ") + job.says() : job.on() ? "enabled enabled" : "disabled enabled"));
        }
    }

    /** What stands for those names, which may be patterns; a name nothing answers to is null. */
    private Map<String, Unit> asked(List<String> words) throws IOException, InterruptedException {
        Map<String, Unit> found = new LinkedHashMap<>();
        for (String word : words) {
            if (word.indexOf('*') >= 0 || word.indexOf('?') >= 0) {
                Pattern like = Pattern.compile(("\\Q" + word + "\\E").replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q"), Pattern.CASE_INSENSITIVE);
                for (Unit one : units()) {
                    if (like.matcher(one.unit()).matches()) {
                        found.put(one.unit(), one);
                    }
                }
            } else if (!word.isEmpty()) {
                Unit one = unit(word);
                found.put(one != null ? one.unit() : word.indexOf('.') > 0 ? word : word + ".service", one);
            }
        }
        return found;
    }

    private int show(Call call, List<String> words, Set<String> wanted, boolean value) throws IOException, InterruptedException {
        if (words.isEmpty()) {
            Map<String, String> known = Map.of("Version", system.machine("version"), "NNames", Integer.toString(units().size()));
            for (String key : wanted) {
                if (known.containsKey(key)) {
                    call.line((value ? "" : key + "=") + known.get(key));
                }
            }
            return 0;
        }
        Map<Long, Task> tasks = new HashMap<>();
        system.tasks().forEach(task -> tasks.put(task.pid(), task));
        long boot = system.boot();
        String zone = call.variable("TZ");
        boolean first = true;
        for (Map.Entry<String, Unit> one : asked(words).entrySet()) {
            if (!first) {
                call.line("");
            }
            first = false;
            Clock job = one.getValue() == null ? clock(one.getKey()) : null;
            Map<String, String> all = job != null ? job.properties(one.getKey(), zone)
                    : one.getValue() == null ? unknown(one.getKey()) : properties(one.getValue(), tasks, boot, zone);
            for (Map.Entry<String, String> property : all.entrySet()) {
                if (wanted.isEmpty() || wanted.contains(property.getKey())) {
                    call.line((value ? "" : property.getKey() + "=") + property.getValue());
                }
            }
        }
        return 0;
    }

    private static Map<String, String> unknown(String unit) {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("Id", unit);
        all.put("Description", unit);
        all.put("LoadState", "not-found");
        all.put("ActiveState", "inactive");
        all.put("SubState", "dead");
        all.put("UnitFileState", "");
        return all;
    }

    private Map<String, String> properties(Unit one, Map<Long, Task> tasks, long boot, String zone) throws IOException, InterruptedException {
        Map<String, String> all = new LinkedHashMap<>();
        Task task = one.pid() > 0 ? tasks.get(one.pid()) : null;
        all.put("Type", one.once() ? "oneshot" : "simple");
        all.put("Restart", one.again());
        all.put("ExecMainStatus", Integer.toString(one.exit()));
        all.put("ExecMainCode", one.failed() ? "1" : "0");
        all.put("Result", one.failed() ? "exit-code" : "success");
        all.put("MainPID", Long.toString(one.pid()));
        if (task != null) {
            all.put("ControlGroup", "/system.slice/" + one.unit());
            // Several may live in one process: what it takes is nobody's in particular.
            if (one.alone()) {
                all.put("MemoryCurrent", Long.toString(task.resident()));
                all.put("CPUUsageNSec", Long.toString(task.busy() * 1_000_000));
                if (task.threads() > 0) {
                    all.put("TasksCurrent", Integer.toString(task.threads()));
                }
            }
        }
        all.put("ExecStart", one.line().isEmpty() ? "" : "{ path=" + one.path() + " ; argv[]=" + one.line()
                + " ; ignore_errors=no ; start_time=[n/a] ; stop_time=[n/a] ; pid=" + one.pid() + " ; code=(null) ; status=0/0 }");
        all.put("User", one.user());
        all.put("Id", one.unit());
        all.put("Names", one.unit());
        all.put("Requires", String.join(" ", one.needs()));
        List<String> back = new ArrayList<>();
        for (Unit other : units()) {
            if (other.needs().stream().anyMatch(one.unit()::equalsIgnoreCase)) {
                back.add(other.unit());
            }
        }
        all.put("RequiredBy", String.join(" ", back));
        all.put("Description", one.says());
        all.put("LoadState", one.masked() ? "masked" : "loaded");
        all.put("ActiveState", one.active());
        all.put("SubState", one.sub());
        all.put("UnitFileState", one.enabled());
        all.put("NeedDaemonReload", "no");
        all.put("CanReload", "no");
        if (task != null && task.born() > 0) {
            String since = Clock.stamp(task.born() / 1000, Clock.zone(zone));
            all.put("ActiveEnterTimestamp", since);
            all.put("StateChangeTimestamp", since);
            String after = Long.toString(Math.max(1, task.born() - boot) * 1000);
            all.put("InactiveExitTimestampMonotonic", after);
            all.put("ActiveEnterTimestampMonotonic", after);
        }
        return all;
    }

    private int units(Call call, List<String> types, List<String> states, boolean every) throws IOException, InterruptedException {
        if (!types.isEmpty() && !types.contains("service")) {
            return 0;
        }
        for (Unit one : units()) {
            boolean wanted = states.isEmpty() ? every || !one.active().equals("inactive") : states.contains(one.active()) || states.contains(one.sub());
            if (wanted) {
                call.line(one.unit() + " loaded " + one.active() + " " + one.sub() + " " + one.says());
            }
        }
        return 0;
    }

    private int files(Call call, List<String> types, List<String> words) throws IOException, InterruptedException {
        if (!types.isEmpty() && !types.contains("service")) {
            return 0;
        }
        for (Unit one : words.isEmpty() ? units() : asked(words).values()) {
            if (one != null) {
                call.line(one.unit() + " " + one.enabled() + " " + (one.preset() ? "enabled" : "disabled"));
            }
        }
        return 0;
    }

    private int is(Call call, List<String> words, boolean quiet, boolean active) throws IOException, InterruptedException {
        boolean any = false;
        for (Unit one : asked(words).values()) {
            String said = one == null ? active ? "inactive" : "not-found" : active ? one.active() : one.enabled();
            any |= said.equals("active") || said.equals("enabled");
            if (!quiet && (active || one != null)) {
                call.line(said);
            }
        }
        return any ? 0 : active ? 3 : 1;
    }

    private int status(Call call, List<String> words) throws IOException, InterruptedException {
        int worst = 0;
        for (Map.Entry<String, Unit> asked : asked(words).entrySet()) {
            Unit one = asked.getValue();
            if (one == null) {
                call.complain("Unit " + asked.getKey() + " could not be found.");
                return 4;
            }
            call.line(Bytes.in("● ") + one.unit() + " - " + one.says());
            call.line("     Loaded: loaded (" + one.enabled() + ")");
            call.line("     Active: " + one.active() + " (" + one.sub() + ")");
            if (one.pid() > 0) {
                call.line("   Main PID: " + one.pid());
            }
            worst = one.active().equals("active") ? worst : 3;
        }
        return worst;
    }

    /** Kept in no file of that kind: this is what its settings say, written as one. */
    private int cat(Call call, List<String> words) throws IOException, InterruptedException {
        for (Map.Entry<String, Unit> asked : asked(words).entrySet()) {
            Unit one = asked.getValue();
            if (one == null) {
                return call.fail("No files found for " + asked.getKey() + ".");
            }
            call.line("[Unit]");
            call.line("Description=" + one.says());
            if (!one.needs().isEmpty()) {
                call.line("Requires=" + String.join(" ", one.needs()));
            }
            call.line("");
            call.line("[Service]");
            call.line("ExecStart=" + one.line());
            call.line("User=" + one.user());
            call.line("Restart=" + one.again());
        }
        return 0;
    }

    private int act(Call call, String verb, List<String> words, boolean now) throws IOException, InterruptedException {
        for (Map.Entry<String, Unit> asked : asked(words).entrySet()) {
            Clock clock = asked.getValue() == null ? clock(asked.getKey()) : null;
            if (asked.getValue() == null && clock == null) {
                call.complain("Failed to " + verb + " " + asked.getKey() + ": Unit " + asked.getKey() + " not found.");
                return 5;
            }
            String why = act(verb, asked.getKey(), now);
            if (!why.isEmpty()) {
                return call.fail("Failed to " + verb + " " + asked.getKey() + ": " + why);
            }
        }
        return 0;
    }

    private int leave(Call call, boolean again) throws IOException, InterruptedException {
        String said = leave(again).strip();
        return said.isEmpty() ? 0 : call.fail(Bytes.in(said));
    }
}
