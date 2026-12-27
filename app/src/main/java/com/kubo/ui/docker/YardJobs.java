package com.kubo.ui.docker;

import com.kubo.command.CommandEntry;
import com.kubo.docker.DockerService;
import com.kubo.docker.Jobs;
import com.kubo.docker.LogCommands;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javafx.application.Platform;

/**
 * Has the server do what takes several steps, one job after the other. The server does it by itself: when the line is cut, the job goes
 * on there, and is followed again once the line is back.
 */
public final class YardJobs {

    /**
     * How one ended.
     *
     * @param end    null when nobody knows: the line did not come back
     * @param reason why it ended so, as {@link Jobs} says it
     * @param words  what the container or Docker said last
     * @param away   how many seconds the container was away, negative when it was not
     */
    public record Outcome(Jobs.End end, String reason, String words, int away) {
        public boolean good() {
            return end == Jobs.End.OK;
        }
    }

    /** How long a job is looked for again once its line was cut. */
    private static final long PATIENCE = 20 * 60_000L;
    private static final System.Logger LOG = System.getLogger(YardJobs.class.getName());

    private final DockerService docker;
    private volatile boolean closed;
    private int running;

    public YardJobs(DockerService docker) {
        this.docker = docker;
    }

    public void close() {
        closed = true;
    }

    /** Whether one is on its way. */
    public boolean running() {
        return running > 0;
    }

    /**
     * @param onStep told of each step as it begins, on the window's own thread
     * @param onEnd  told once it is over
     */
    public void run(String script, String plain, Consumer<Jobs.Told> onStep, Consumer<Outcome> onEnd) {
        running++;
        Thread thread = new Thread(() -> {
            Outcome outcome;
            try {
                outcome = follow(script, plain, told -> Platform.runLater(() -> onStep.accept(told)));
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "A job of the containers failed", e);
                outcome = new Outcome(Jobs.End.FAILED, "", YardReader.reason(e), -1);
            }
            Outcome over = outcome;
            Platform.runLater(() -> {
                running--;
                if (!closed) {
                    onEnd.accept(over);
                }
            });
        }, "kubo-docker-job");
        thread.setDaemon(true);
        thread.start();
    }

    private Outcome follow(String script, String plain, Consumer<Jobs.Told> onStep) {
        AtomicReference<String> folder = new AtomicReference<>("");
        AtomicReference<Jobs.Told> end = new AtomicReference<>();
        List<String> said = new ArrayList<>();
        List<String> printed = new ArrayList<>();
        int[] away = {-1};
        Consumer<Jobs.Told> heard = told -> {
            if (!told.at().isEmpty()) {
                folder.set(told.at());
            } else if (told.end() != null) {
                end.set(told);
            } else if (told.away() >= 0) {
                away[0] = told.away();
            } else if (told.step() == null && !told.words().isEmpty()) {
                (told.about().equals(Jobs.SAID) ? said : printed).add(told.words());
            }
            onStep.accept(told);
        };
        CommandEntry entry = docker.job(script, plain, heard);
        long until = System.currentTimeMillis() + PATIENCE;
        while (end.get() == null && !entry.ran() && !folder.get().isEmpty() && !closed && System.currentTimeMillis() < until) {
            try {
                Thread.sleep(3000);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                break;
            }
            // It tells everything from its beginning.
            said.clear();
            printed.clear();
            entry = docker.jobAgain(folder.get(), plain, heard);
        }
        Jobs.Told last = end.get();
        if (last != null && !folder.get().isEmpty()) {
            try {
                docker.jobOver(folder.get());
            } catch (RuntimeException cut) {
                LOG.log(System.Logger.Level.DEBUG, "The server clears it by itself", cut);
            }
        }
        // Why comes from the container itself; what Docker goes on printing while it puts things back is no reason.
        String words = !said.isEmpty() ? LogCommands.telling(said) : printed.isEmpty() ? "" : printed.get(printed.size() - 1);
        if (last == null) {
            // One that never began changed nothing; of one that did, only its own last line says how it ended.
            boolean began = !folder.get().isEmpty();
            return new Outcome(entry.ran() && !began ? Jobs.End.FAILED : null, "", words.isEmpty() ? DockerWords.problem(entry) : words, away[0]);
        }
        return new Outcome(last.end(), last.about(), words, away[0]);
    }
}
