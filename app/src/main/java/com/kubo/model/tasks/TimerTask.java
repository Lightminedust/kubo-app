package com.kubo.model.tasks;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * A systemd timer and the service it starts, as {@code systemctl show} describes both.
 *
 * @param unit       the service the timer starts
 * @param schedule   {@code OnCalendar=} or the monotonic rule, as systemd writes it
 * @param active     the timer's own state: active means it is counting towards its next run
 * @param bootState  enabled, disabled, static… what happens to the timer after a reboot
 * @param result     how the service ended last time: success, exit-code, timeout, signal…
 * @param running    true while the service is running now
 * @param ended      when it last ended, null when it did not or systemd forgot
 * @param details    what systemd says about the service and where both are written: FragmentPath,
 *                   TimerFragmentPath, WorkingDirectory, StandardOutput, EnvironmentFiles, User, LoadState,
 *                   InvocationID, Persistent, DropInPaths
 */
public record TimerTask(String id, String description, String unit, String schedule, Instant next, Instant last,
                        boolean active, String bootState, String result, int exitStatus, boolean running,
                        Instant ended, String command, Map<String, String> details) {

    /** Changed on this machine for its hour, by Kubo or with {@code systemctl edit}. */
    public static final String DROP_IN = "/etc/systemd/system/";

    public TimerTask(String id, String description, String unit, String schedule, Instant next, Instant last,
                     boolean active, String bootState, String result, int exitStatus, boolean running,
                     String command) {
        this(id, description, unit, schedule, next, last, active, bootState, result, exitStatus, running, null, command,
                Map.of());
    }

    public TimerTask {
        Objects.requireNonNull(id, "id");
        description = description == null ? "" : description;
        unit = unit == null ? "" : unit;
        schedule = schedule == null ? "" : schedule;
        bootState = bootState == null ? "" : bootState;
        result = result == null ? "" : result;
        command = command == null ? "" : command;
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public String key() {
        return "timer:" + id;
    }

    public String shortName() {
        return id.endsWith(".timer") ? id.substring(0, id.length() - ".timer".length()) : id;
    }

    /** Its last run, as the service still remembers it; null when it never ran. */
    Run run() {
        if (last == null) {
            return null;
        }
        Run.Result how = running ? Run.Result.RUNNING : failed() ? Run.Result.FAILED : Run.Result.OK;
        return new Run(last, running || ended == null || ended.isBefore(last) ? null : ended, how, running ? -1 : exitStatus,
                failed() ? result : "", "", details.getOrDefault("InvocationID", ""));
    }

    /** True when it ran and the service did not end well. */
    public boolean failed() {
        return last != null && !result.isEmpty() && !result.equals("success");
    }

    /** Its calendar as five fields, null when it has none or one they cannot say. */
    public CronSchedule calendar() {
        return CronSchedule.calendar(schedule);
    }

    /** True when it counts now and will not once the server has restarted. */
    public boolean lostAtBoot() {
        return active && bootState.equals("disabled");
    }

    /** True when systemd starts it as soon as the machine is back, for a run it was off for. */
    public boolean catchesUp() {
        return details.getOrDefault("Persistent", "").equals("yes");
    }

    /** True when its file came with a package: /etc is for what was written on this machine. */
    public boolean shipped() {
        String file = details.getOrDefault("TimerFragmentPath", "");
        return file.startsWith("/usr/lib/") || file.startsWith("/lib/") || file.startsWith("/run/");
    }
}
