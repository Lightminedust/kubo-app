package com.kubo.here.system;

import com.kubo.files.ShellQuote;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Something this computer does at given hours, told as a timer of systemd and what it starts.
 *
 * @param unit   what a script calls it, without what kind of unit it is
 * @param last   when it ran, in seconds since 1970, or 0
 * @param result what its last run left, or null when nobody says
 * @param next   when it runs again, or 0
 * @param rules  each a calendar, or a rule that begins with On
 * @param file   where it is written, without its ending
 */
public record Clock(String unit, String says, boolean on, boolean running, long last, Integer result, long next, List<String> rules, String program,
                    String given, String folder, String user, String file) {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("EEE yyyy-MM-dd HH:mm:ss zzz", Locale.ENGLISH);

    /** What {@code systemctl show} says of its timer, or of what it starts. */
    public Map<String, String> properties(String asked, String zone) {
        ZoneId here = zone(zone);
        Map<String, String> said = new LinkedHashMap<>();
        if (asked.endsWith(".timer")) {
            said.put("Id", unit + ".timer");
            said.put("LoadState", "loaded");
            said.put("Description", says);
            said.put("Unit", unit + ".service");
            String after = next == 0 || !on ? "" : stamp(next, here);
            said.put("NextElapseUSecRealtime", after);
            said.put("NextElapseUSecMonotonic", "");
            said.put("LastTriggerUSec", last > 0 ? stamp(last, here) : "");
            List<String> calendar = new ArrayList<>();
            List<String> spans = new ArrayList<>();
            for (String rule : rules) {
                (rule.startsWith("On") ? spans : calendar).add(rule);
            }
            calendar.stream().filter(one -> !one.isEmpty()).forEach(one -> said.merge("TimersCalendar", "{ OnCalendar=" + one + " ; next_elapse=" + after + " }",
                    (before, more) -> before + " " + more));
            spans.forEach(one -> said.merge("TimersMonotonic", "{ " + one + " ; next_elapse=0 }", (before, more) -> before + " " + more));
            said.put("ActiveState", on ? "active" : "inactive");
            said.put("SubState", on ? "waiting" : "dead");
            said.put("UnitFileState", on ? "enabled" : "disabled");
            said.put("FragmentPath", file + ".timer");
            return said;
        }
        boolean failed = !running && result != null && result != 0;
        said.put("Id", unit + ".service");
        said.put("Type", "oneshot");
        said.put("LoadState", "loaded");
        said.put("ActiveState", running ? "activating" : failed ? "failed" : "inactive");
        said.put("SubState", running ? "start" : failed ? "failed" : "dead");
        said.put("Result", failed ? "exit-code" : "success");
        said.put("ExecMainStatus", Integer.toString(failed ? result : 0));
        said.put("ExecMainExitTimestamp", last > 0 && !running ? stamp(last, here) : "");
        said.put("ExecStart", program.isEmpty() ? "" : "{ path=" + program + " ; argv[]=" + (quoted(program) + " " + given).strip().replace(';', ',')
                + " ; ignore_errors=no }");
        said.put("FragmentPath", file + ".service");
        said.put("WorkingDirectory", folder);
        said.put("User", user);
        said.put("UnitFileState", "static");
        return said;
    }

    /** In one word of a shell. */
    public static String quoted(String word) {
        return word.matches("[A-Za-z0-9_@%+=:,./-]+") ? word : ShellQuote.quote(word);
    }

    static ZoneId zone(String name) {
        try {
            return name == null || name.isEmpty() ? ZoneId.systemDefault() : ZoneId.of(name);
        } catch (java.time.DateTimeException odd) {
            return ZoneId.systemDefault();
        }
    }

    static String stamp(long seconds, ZoneId zone) {
        return STAMP.format(Instant.ofEpochSecond(seconds).atZone(zone));
    }
}
