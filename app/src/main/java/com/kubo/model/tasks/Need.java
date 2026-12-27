package com.kubo.model.tasks;

import com.kubo.shell.ScriptReading;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Something a cron line cannot do without: the user it runs as, a program, a script, the folder it goes to first.
 *
 * @param path where programs are looked for, empty when that does not matter
 * @param what its name, or its whole path
 * @param runs true when it is run by itself, which takes the right to
 * @param line the line of the script that needs it, 0 for the cron line itself
 */
public record Need(Sort sort, String path, String what, boolean runs, int line) {

    public enum Sort { USER, PROGRAM, FILE, FOLDER }

    private static final Pattern PROGRAM = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.+-]*");
    /** What a person writes before a command that may not be there: what follows is not missed when it is not. */
    private static final Set<String> GUARDS = Set.of("test", "[", "[[", "command", "which", "type", "hash");
    /** A script that sets where it looks, or takes it from a profile, is not in the hands of cron. */
    private static final Pattern OWN_PATH = Pattern.compile(
            "(?m)(?:^|[\\s;])PATH=|(?:^|[\\s;])(?:source|\\.)\\s+\\S*(?:profile|rc\\b|nvm|activate|asdf|sdkman|cargo/env)");

    /** How the server is asked about it, and how its answer is found again in {@link Findings#sights}. */
    public String key() {
        return sort.name().charAt(0) + "\t" + path + "\t" + what;
    }

    /** What this line needs, in the order it is met. */
    public static List<Need> of(CronJob job, TasksReport.Host host) {
        List<Need> needs = new ArrayList<>();
        if (job.source().kind() == CronSource.Kind.FILE && !host.homes().containsKey(job.user())) {
            needs.add(new Need(Sort.USER, "", job.user(), false, 0));
        }
        ScriptReading reading = ScriptReading.read(Doing.bare(job.shell()), "");
        if (reading.acts().isEmpty() || GUARDS.contains(reading.acts().get(0).command())) {
            return needs;
        }
        String folders = job.env().getOrDefault("PATH", host.path());
        String home = host.homes().getOrDefault(job.user(), "");
        Set<String> given = new HashSet<>();
        for (ScriptReading.Act act : reading.acts()) {
            if (act.kind() == ScriptReading.Act.Kind.RUNS) {
                given.addAll(act.targets());
            }
        }
        List<String> stays = reading.touches().stream().filter(touch -> touch.role() == ScriptReading.Role.WORKS_IN)
                .map(touch -> Paths.whole(touch.path(), home, home)).toList();
        String folder = stays.isEmpty() ? home : stays.size() == 1 && Paths.plain(stays.get(0)) ? stays.get(0) : "";
        if (!stays.isEmpty() && folder.length() > 1) {
            needs.add(new Need(Sort.FOLDER, "", folder, false, 0));
        }
        for (ScriptReading.Touch touch : reading.touches()) {
            String whole = touch.role() == ScriptReading.Role.RUNS ? Paths.whole(touch.path(), folder, home) : "";
            if (Paths.plain(whole)) {
                needs.add(new Need(Sort.FILE, folders, whole, !given.contains(touch.path()), 0));
            }
        }
        for (String program : reading.programNames()) {
            if (PROGRAM.matcher(program).matches()) {
                needs.add(new Need(Sort.PROGRAM, folders, program, true, 0));
            }
        }
        return needs;
    }

    /**
     * The programs a script calls, to be looked for where cron looks. None when it says itself where to look: what the
     * server would answer would not be what happens.
     */
    public static List<Need> inside(CronJob job, Doing doing, TasksReport report) {
        String text = report.found().scripts().get(doing.script());
        String folders = job.env().getOrDefault("PATH", report.host().path());
        if (text == null || !Doing.shell(text) || OWN_PATH.matcher(text).find()) {
            return List.of();
        }
        List<Need> needs = new ArrayList<>();
        for (ScriptReading.Called called : ScriptReading.read(text, "").programs()) {
            boolean guarded = Pattern.compile("(?:command\\s+-v|which|type|hash)\\s+" + Pattern.quote(called.name())
                    + "\\b").matcher(text).find();
            if (!guarded && PROGRAM.matcher(called.name()).matches() && !called.lines().isEmpty()) {
                needs.add(new Need(Sort.PROGRAM, folders, called.name(), true, called.lines().get(0)));
            }
        }
        return needs;
    }
}
