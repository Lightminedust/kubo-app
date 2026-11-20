package com.kubo.model.tasks;

import java.time.Instant;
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
 * @param details    what systemd says about the service and where both are written: FragmentPath,
 *                   TimerFragmentPath, WorkingDirectory, StandardOutput, EnvironmentFiles, User
 */
public record TimerTask(String id, String description, String unit, String schedule, Instant next, Instant last,
                        boolean active, String bootState, String result, int exitStatus, boolean running,
                        String command, java.util.Map<String, String> details) {

    public TimerTask(String id, String description, String unit, String schedule, Instant next, Instant last,
                     boolean active, String bootState, String result, int exitStatus, boolean running,
                     String command) {
        this(id, description, unit, schedule, next, last, active, bootState, result, exitStatus, running, command,
                java.util.Map.of());
    }

    public TimerTask {
        Objects.requireNonNull(id, "id");
        description = description == null ? "" : description;
        unit = unit == null ? "" : unit;
        schedule = schedule == null ? "" : schedule;
        bootState = bootState == null ? "" : bootState;
        result = result == null ? "" : result;
        command = command == null ? "" : command;
        details = details == null ? java.util.Map.of() : java.util.Map.copyOf(details);
    }

    public String key() {
        return "timer:" + id;
    }

    public String shortName() {
        return id.endsWith(".timer") ? id.substring(0, id.length() - ".timer".length()) : id;
    }

    /** True when it ran and the service did not end well. */
    public boolean failed() {
        return last != null && !result.isEmpty() && !result.equals("success");
    }
}
