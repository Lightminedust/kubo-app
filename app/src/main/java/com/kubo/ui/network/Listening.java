package com.kubo.ui.network;

import com.kubo.model.network.Voice;
import com.kubo.model.network.Voice.Between;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.util.Duration;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Listens to the ports that are drawn for as long as somebody looks at them: one short command at a time, the next one
 * only once the last came back, and none while the screen is behind another or when nothing is chosen.
 */
final class Listening {

    /** It takes two of them to know how much goes through: the second comes sooner than the others, in milliseconds. */
    private static final double SECOND = 1100;
    private static final double EACH = 2000;
    /** It rests that many times longer than the server took to answer, so that a slow one is asked less often. */
    private static final int REST = 9;
    /** After that many times without an answer nobody asks again until something else is chosen. */
    private static final int ENOUGH = 3;

    private static final System.Logger LOG = System.getLogger(Listening.class.getName());

    private final Function<Collection<Between>, Map<Between, Voice>> ask;
    private final BooleanSupplier seen;
    private final Consumer<Map<Between, Voice>> told;
    private final ExecutorService ear = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-listening");
        thread.setDaemon(true);
        return thread;
    });
    private final PauseTransition pause = new PauseTransition();

    private Set<Between> to = Set.of();
    /** Counts what was chosen, so that an answer about something else is let go. */
    private int turn;
    private int answers;
    private int missed;

    /**
     * @param ask  what is said between these, off this thread; null when nobody answered
     * @param seen whether somebody looks at the drawing
     * @param told given each answer, on the thread of the screen
     */
    Listening(Function<Collection<Between>, Map<Between, Voice>> ask, BooleanSupplier seen,
              Consumer<Map<Between, Voice>> told) {
        this.ask = ask;
        this.seen = seen;
        this.told = told;
        pause.setOnFinished(event -> listen());
    }

    /** Listens to these from now on, and to nobody when there are none. */
    void to(Collection<Between> talks) {
        Set<Between> now = Set.copyOf(talks);
        if (now.equals(to)) {
            return;
        }
        to = now;
        turn++;
        answers = 0;
        missed = 0;
        listen();
    }

    void stop() {
        to = Set.of();
        turn++;
        pause.stop();
        ear.shutdownNow();
    }

    private void listen() {
        pause.stop();
        if (to.isEmpty() || ear.isShutdown()) {
            return;
        }
        if (!seen.getAsBoolean()) {
            again(EACH);
            return;
        }
        int mine = turn;
        Set<Between> asked = to;
        ear.execute(() -> {
            long started = System.nanoTime();
            Map<Between, Voice> said = null;
            try {
                said = ask.apply(asked);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Listening to the ports failed", e);
            }
            Map<Between, Voice> answer = said;
            double took = (System.nanoTime() - started) / 1e6;
            Platform.runLater(() -> {
                if (mine == turn) {
                    answered(answer, took);
                }
            });
        });
    }

    private void answered(Map<Between, Voice> answer, double took) {
        if (answer == null) {
            missed++;
        } else {
            missed = 0;
            answers++;
            told.accept(answer);
        }
        if (missed < ENOUGH) {
            again(Math.max(answers == 1 ? SECOND : EACH, REST * took));
        }
    }

    private void again(double after) {
        pause.setDuration(Duration.millis(after));
        pause.playFromStart();
    }
}
