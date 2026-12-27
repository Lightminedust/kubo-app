package com.kubo.ui.tasks;

import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.Trouble;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

/** The colour of how a task goes: the same in the list, on its clock and in its runs. */
final class TaskInk {

    private TaskInk() {
    }

    static Color of(Run.Result result) {
        return switch (result) {
            case OK -> MapSigns.GREEN;
            case FAILED, CUT -> MapSigns.ALERT;
            case RUNNING -> MapSigns.CYAN;
            case STARTED, STOPPED -> MapSigns.DIM;
            case MISSED, ASLEEP -> MapSigns.AMBER;
            case SKIPPED -> MapSigns.MUTED;
        };
    }

    static Color of(Task task) {
        Trouble trouble = task.trouble();
        if (trouble != null) {
            return of(trouble);
        }
        return switch (task.state()) {
            case NEVER, FAILED -> MapSigns.ALERT;
            case MISSED -> MapSigns.AMBER;
            case RUNNING -> MapSigns.CYAN;
            case OK -> MapSigns.GREEN;
            case STARTED -> MapSigns.DIM;
            case WAITING, OFF -> MapSigns.MUTED;
        };
    }

    static Color of(Trouble trouble) {
        return trouble.weight() == Trouble.Weight.LATE || trouble.kind() == Trouble.Kind.SCRIPTS
                || trouble.kind() == Trouble.Kind.CALLS ? MapSigns.AMBER : MapSigns.ALERT;
    }
}
