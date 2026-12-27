package com.kubo.ui.tasks;

import com.kubo.command.CommandEntry;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.tasks.TaskService;
import com.kubo.tasks.Trace;
import javafx.application.Platform;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** One run by hand, listened to until it ends, on a thread of its own: it may last. */
final class Trial {

    /**
     * How far it is.
     *
     * @param lines   what it has written until now
     * @param ended   true once it said how it ended
     * @param code    what it ended with, -1 before
     * @param trouble why it could not be started or listened to, empty when it could
     */
    record State(List<JournalEntry> lines, boolean ended, int code, Duration took, String trouble) {
    }

    private static final long WAIT = 700;

    private final TaskService service;
    private final TasksReport report;
    private final Task task;
    private final Consumer<State> said;
    private volatile boolean left;
    private volatile boolean over;
    private volatile boolean stopping;
    /** It is not there any more, whether it could say so or not. */
    private volatile boolean stopped;

    /** @param said told on the UI thread each time there is something new */
    Trial(TaskService service, TasksReport report, Task task, Consumer<State> said) {
        this.service = service;
        this.report = report;
        this.task = task;
        this.said = said;
    }

    Trial start() {
        Thread thread = new Thread(this::listen, "kubo-tasks-trial");
        thread.setDaemon(true);
        thread.start();
        return this;
    }

    boolean goesOn() {
        return !over && !left;
    }

    /** Asked to end, and not ended yet. */
    boolean stopping() {
        return stopping && !over;
    }

    /** Nobody listens any more; it goes on by itself on the server. */
    void leave() {
        left = true;
    }

    /** Asks what was started to end. */
    void stop() {
        if (stopping) {
            return;
        }
        stopping = true;
        Thread thread = new Thread(() -> {
            try {
                Task now = service.again(task, report);
                CommandEntry entry = now.alive().isEmpty() ? null : service.stop(now, false);
                if (entry != null && !entry.success()) {
                    entry = service.stop(now, true);
                }
                stopped = entry == null || entry.success();
                stopping = stopped;
            } catch (RuntimeException e) {
                stopping = false;
                tell(new State(List.of(), true, -1, null, TasksScope.reason(e)));
            }
        }, "kubo-tasks-trial-stop");
        thread.setDaemon(true);
        thread.start();
    }

    private void listen() {
        long begun = System.nanoTime();
        try {
            if (!report.host().keeps()) {
                List<String> lines = new ArrayList<>();
                Trace trace = service.runHere(task, report, line -> {
                    lines.add(line);
                    tell(new State(JournalEntry.lines(String.join("\n", lines)), false, -1, null, ""));
                });
                over = true;
                tell(new State(trace.lines(), true, trace.code(), trace.took(), ""));
                return;
            }
            Instant since = service.start(task, report);
            int seen = -1;
            while (!left) {
                boolean gone = stopped;
                Trace trace = Trace.of(service.outputSince(task.journal(), since));
                if (trace.ended() || gone) {
                    over = true;
                    tell(new State(trace.lines(), true, trace.ended() ? trace.code() : Kept.STOPPED, trace.took() == null
                            ? since(begun) : trace.took(), ""));
                    return;
                }
                if (trace.lines().size() != seen) {
                    seen = trace.lines().size();
                    tell(new State(trace.lines(), false, -1, null, ""));
                }
                Thread.sleep(WAIT);
            }
        } catch (RuntimeException e) {
            over = true;
            tell(new State(List.of(), false, -1, null, TasksScope.reason(e)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Duration since(long begun) {
        return Duration.ofNanos(System.nanoTime() - begun);
    }

    private void tell(State state) {
        Platform.runLater(() -> {
            if (!left) {
                said.accept(state);
            }
        });
    }
}
