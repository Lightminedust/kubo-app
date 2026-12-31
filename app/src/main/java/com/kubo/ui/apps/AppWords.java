package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.apps.AfterRestart;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.apps.AppProcess;
import com.kubo.ui.Figures;
import com.kubo.ui.LifeLine;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Locale;

/** How an application is said, and in which colour: the same in the list, in its picture and in the small card. */
final class AppWords {

    private AppWords() {
    }

    // How it is

    /** How it stands, in a word or two. */
    static String state(App app) {
        int up = app.online();
        int all = app.processes().size();
        return switch (app.state()) {
            case UP -> t("online");
            case PARTLY -> t("{0} of {1} online", up, all);
            case FAILED -> Words.context("app", "crashed");
            case MOVING -> app.first() == null ? t("starting") : status(app.first());
            case STOPPED -> Words.context("app", "stopped");
        };
    }

    /** The manager's word for one process, said plainly when there is a plainer one. */
    static String status(AppProcess process) {
        String word = process.status().toLowerCase(Locale.ROOT);
        return switch (word) {
            case "online", "running" -> t("online");
            case "stopped" -> Words.context("app", "stopped");
            case "errored", "fatal", "exited", "backoff" -> Words.context("app", "crashed");
            case "launching", "starting", "one-launch-status" -> t("starting");
            case "stopping" -> t("stopping");
            case "waiting restart" -> t("restarting");
            default -> word;
        };
    }

    static Color ink(App.State state) {
        return switch (state) {
            case UP -> MapSigns.GREEN;
            case PARTLY -> MapSigns.AMBER;
            case FAILED -> MapSigns.ALERT;
            case MOVING -> MapSigns.CYAN;
            case STOPPED -> MapSigns.MUTED;
        };
    }

    static Color ink(AppProcess process) {
        return process.online() ? MapSigns.GREEN : process.failed() ? MapSigns.ALERT : process.moving() ? MapSigns.CYAN
                : MapSigns.MUTED;
    }

    static String processes(int count) {
        return count == 1 ? t("1 process") : t("{0} processes", count);
    }

    /** How long its youngest process has been up, or null when none is. */
    static Duration up(App app, Instant now) {
        return app.processes().stream().map(process -> process.uptime(now)).filter(up -> !up.isZero())
                .min(Duration::compareTo).orElse(null);
    }

    // What happened

    /**
     * What happened, in a few words: "fell 3 times", "restarted".
     *
     * @param more   whether it happened more often than was read
     * @param keeper what starts it again
     */
    static String said(Moment moment, boolean more, String keeper) {
        boolean several = moment.count() > 1 || more;
        String times = moment.count() + (more ? "+" : "");
        return switch (moment.kind()) {
            case STARTED -> Words.context("app", "started");
            case REBOOTED -> several ? t("machine restarted {0} times", times) : t("machine restarted");
            case RETURNED -> t("{0} restarted", keeper);
            case RESTARTED -> several ? t("restarted {0} times", times) : Words.context("app", "restarted");
            case RELOADED -> several ? t("reloaded {0} times", times) : Words.context("app", "reloaded");
            case CHANGED -> t("a file changed");
            case TOO_BIG -> t("too much memory");
            case FELL -> several ? t("fell {0} times", times) : Words.context("app", "fell");
            case ENDED -> several ? t("ended {0} times", times) : t("ended by itself");
            case GIVEN_UP -> t("{0} gave up", keeper);
            case STOPPED -> Words.context("app", "stopped");
        };
    }

    /** What else is to be said of it, or empty: why it fell, how many times. */
    static String why(Moment moment, boolean more) {
        String times = moment.count() > 1 || more ? t("{0} times", moment.count() + (more ? "+" : "")) : "";
        return switch (moment.kind()) {
            case FELL -> ended(moment);
            case GIVEN_UP -> times.isEmpty() ? ended(moment) : times + " · " + ended(moment);
            case CHANGED, TOO_BIG -> times;
            default -> "";
        };
    }

    /** What a process ended with: its exit code, or the signal that ended it. */
    static String ended(Moment moment) {
        return !moment.signal().isEmpty() ? switch (moment.signal()) {
            case "SIGKILL" -> Words.context("app", "killed");
            case "SIGSEGV", "SIGABRT", "SIGBUS", "SIGILL", "SIGFPE" -> t("native crash");
            default -> moment.signal();
        } : switch (moment.code()) {
            // What a shell says of a program that a signal ended, or that it did not find.
            case 137 -> Words.context("app", "killed");
            case 139 -> t("native crash");
            case 127 -> t("command not found");
            default -> t("exit code {0}", moment.code());
        };
    }

    /** One moment of its life, as it is drawn. */
    static LifeLine.Mark mark(Moment moment, boolean more, String keeper, LocalDateTime now) {
        LifeLine.Sign sign = switch (moment.kind()) {
            case FELL, GIVEN_UP, TOO_BIG -> LifeLine.Sign.CROSS;
            case STOPPED, ENDED -> LifeLine.Sign.SQUARE;
            case REBOOTED, RETURNED, STARTED -> LifeLine.Sign.FULL;
            case RESTARTED, RELOADED, CHANGED -> LifeLine.Sign.RING;
        };
        return new LifeLine.Mark(sign, ink(moment.kind()), said(moment, more, keeper), Figures.when(moment.last(), now),
                why(moment, more), moment.up());
    }

    static LifeLine.Sign sign(AfterRestart.Fate fate) {
        return switch (fate) {
            case RUNS -> LifeLine.Sign.FULL;
            case STOPPED -> LifeLine.Sign.SQUARE;
            case GONE -> LifeLine.Sign.CROSS;
            case UNKNOWN -> LifeLine.Sign.UNKNOWN;
        };
    }

    static Color ink(AppLife.Kind kind) {
        return switch (kind) {
            case FELL, GIVEN_UP -> MapSigns.ALERT;
            case TOO_BIG -> MapSigns.AMBER;
            case STOPPED, ENDED -> MapSigns.MUTED;
            case STARTED, REBOOTED, RETURNED, RESTARTED, RELOADED, CHANGED -> MapSigns.DIM;
        };
    }

    static String crashed(LocalDateTime at, LocalDateTime now) {
        return at.toLocalDate().equals(now.toLocalDate()) ? t("crashed at {0}", Figures.when(at, now)) : t("crashed on {0}", Figures.when(at, now));
    }

    static String fell(LocalDateTime at, LocalDateTime now) {
        return at.toLocalDate().equals(now.toLocalDate()) ? t("fell at {0}", Figures.when(at, now)) : t("fell on {0}", Figures.when(at, now));
    }

    // What becomes of it

    /** What becomes of it when the server restarts, in a few words. */
    static String after(App app, AfterRestart then) {
        return switch (then.fate()) {
            case RUNS -> app.state() == App.State.STOPPED ? t("starts again")
                    : then.processes() >= 0 && then.processes() != app.processes().size()
                    ? t("comes back with {0}", processes(then.processes())) : Words.context("app", "comes back");
            case STOPPED -> app.state() == App.State.STOPPED ? t("stays stopped") : t("comes back stopped");
            case GONE -> t("does not come back");
            case UNKNOWN -> t("not known");
        };
    }

    static Color ink(App app, AfterRestart then) {
        boolean stopped = app.state() == App.State.STOPPED;
        return switch (then.fate()) {
            case RUNS -> then.cure() != AfterRestart.Cure.NONE ? MapSigns.AMBER
                    : app.online() > 0 ? MapSigns.GREEN : MapSigns.DIM;
            case STOPPED, GONE -> stopped ? MapSigns.MUTED : MapSigns.AMBER;
            case UNKNOWN -> MapSigns.MUTED;
        };
    }
}
