package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.ActionPreview.Scene;
import com.kubo.ui.ActionPreview.Verb;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * What an action does, told before it is asked for: in one line of words, then along a line of time that goes from how
 * things are now to how they are after, with the click between the two.
 *
 * @param says  what it comes down to, for whoever uses the thing
 * @param marks the moments that matter, from left to right
 * @param lanes what becomes of each thing it is done to
 * @param more  how many go the same way as the last ones
 * @param goes  what is deleted with it
 * @param stays what is found again
 */
record ActionStory(String says, Color ink, List<Mark> marks, List<Lane> lanes, int more, List<String> goes,
                   List<String> stays) {

    /** What a moment is. */
    enum Sign {
        /** Before the click, or once all is done. */
        TIME,
        CLICK,
        /** Something else that happens later, such as the server restarting. */
        LATER
    }

    /** A moment, this far along the line, 0 to 1. */
    record Mark(double at, Sign sign, String words) {
    }

    /** One thing, or several that go the same way; without a name when there is only one. */
    record Lane(String name, List<Piece> pieces) {
    }

    enum State {
        RUNS,
        /** On its way up or down. */
        MOVES,
        /** Not running, as was asked. */
        STOPPED,
        /** Not running, and somebody may notice. */
        CUT,
        GONE
    }

    /** How a thing is for a while, in a word. */
    record Piece(double from, double to, State state, String words) {
    }

    private static final double CLICK = 0.27;
    /** Where a restart ends. */
    private static final double BACK = 0.62;
    /** Where the server restarts, in a story that goes that far. */
    private static final double LATER = 0.64;
    /** More things than this are told by the first ones. */
    private static final int LANES = 4;

    private static final Color GREEN = MapSigns.GREEN;
    private static final Color AMBER = MapSigns.AMBER;
    private static final Color RED = MapSigns.ALERT;

    static ActionStory of(Scene scene) {
        return switch (scene.verb()) {
            case START -> start(scene);
            case STOP, SHUT_DOWN, FORCE_OFF -> stop(scene);
            case RESTART, REBOOT -> restart(scene);
            case RESTART_EACH -> each(scene);
            case ROLL -> roll(scene);
            case RELOAD -> reload(scene);
            case REMOVE -> remove(scene);
            case RECREATE -> recreate(scene);
            case SCALE -> scale(scene);
            case BOOT_ON, BOOT_OFF -> boot(scene);
            case RUN_ONCE -> once(scene);
            case PAUSE, RESUME -> hold(scene);
            case LINK -> link(scene);
        };
    }

    /** Whether something still runs at that moment. */
    boolean runs(double at) {
        return lanes.stream().flatMap(lane -> lane.pieces().stream()).anyMatch(piece -> piece.state() == State.RUNS
                && piece.from() <= at && at < piece.to());
    }

    // The verbs

    private static ActionStory start(Scene scene) {
        String says = Boolean.FALSE.equals(scene.back()) ? t("runs until the machine restarts")
                : Boolean.TRUE.equals(scene.back()) ? t("starts now, and with the server")
                : scene.at().isEmpty() ? t("starts now") : t("starts now, answers on {0}", scene.at());
        double up = CLICK + (scene.back() == null ? 0.19 : 0.15);
        List<Piece> pieces = new ArrayList<>(List.of(stopped(0, CLICK), new Piece(CLICK, up, State.MOVES, word("starting"))));
        pieces.add(runs(up, scene.back() == null ? 1 : LATER));
        return later(scene, says, Boolean.FALSE.equals(scene.back()) ? AMBER : GREEN, pieces);
    }

    private static ActionStory stop(Scene scene) {
        boolean asks = scene.verb() == Verb.SHUT_DOWN;
        boolean cut = scene.verb() == Verb.FORCE_OFF;
        String at = scene.at();
        String says = cut ? t("cut at once, what it was writing is lost") : asks ? t("its system closes everything, then turns off")
                : scene.back() == null ? at.isEmpty() ? t("stopped until it is started again")
                        : t("no answer on {0} until it is started again", at)
                : scene.back() ? at.isEmpty() ? t("stopped until the machine restarts")
                        : t("no answer on {0} until the machine restarts", at)
                : at.isEmpty() ? t("stopped, even after the machine restarts")
                        : t("no answer on {0}, even after the machine restarts", at);
        double down = asks ? CLICK + 0.19 : CLICK;
        List<Piece> pieces = new ArrayList<>(List.of(before(scene, CLICK)));
        if (asks) {
            pieces.add(new Piece(CLICK, down, State.MOVES, word("closing")));
        }
        pieces.add(new Piece(down, scene.back() == null ? 1 : LATER, cut ? State.CUT : State.STOPPED, word("stopped")));
        return later(scene, says, cut ? RED : AMBER, pieces);
    }

    private static ActionStory restart(Scene scene) {
        boolean machine = scene.verb() == Verb.REBOOT;
        String says = machine ? t("off, then on again") : !scene.at().isEmpty() ? t("no answer on {0} while it restarts", scene.at())
                : scene.units() > 1 ? t("all stop, then start again") : t("stops, then starts again");
        return new ActionStory(scene.said(says), AMBER, marks(scene, BACK), List.of(new Lane(scene.units() > 1 ? scene.counted(scene.units())
                : "", List.of(before(scene, CLICK), new Piece(CLICK, BACK, State.CUT, word("restarting")), runs(BACK, 1)))),
                0, scene.goes(), scene.kept());
    }

    /** One after the other, each of them cut in its turn. */
    private static ActionStory each(Scene scene) {
        return staggered(scene, t("each one is cut while it restarts"), AMBER, (from, to) -> List.of(runs(0, from),
                new Piece(from, to, State.CUT, word("cut")), runs(to, 1)));
    }

    /**
     * A new one is ready before the old one goes, so something answers throughout; the old one goes with what it has not
     * answered yet, unless it is written to finish that first.
     */
    private static ActionStory roll(Scene scene) {
        return staggered(scene, t("answers throughout, a call under way may be cut"), GREEN, (from, to) -> List.of(
                runs(0, to), new Piece(to, 1, State.RUNS, word("the new one"))));
    }

    private interface Turn {
        List<Piece> of(double from, double to);
    }

    private static ActionStory staggered(Scene scene, String says, Color ink, Turn turn) {
        int shown = Math.min(LANES, scene.units());
        int turns = (shown + scene.pace() - 1) / scene.pace();
        double end = turns == 1 ? BACK : 0.8;
        double step = (end - CLICK) / turns;
        List<Lane> lanes = new ArrayList<>();
        for (int i = 0; i < shown; i++) {
            double from = CLICK + i / scene.pace() * step;
            lanes.add(new Lane(scene.units() == 1 ? "" : scene.called(i), turn.of(from, from + step)));
        }
        return new ActionStory(scene.said(says), ink, marks(scene, shown < scene.units() ? -1 : end), lanes,
                scene.units() - shown, scene.goes(), scene.kept());
    }

    private static ActionStory reload(Scene scene) {
        return new ActionStory(scene.said(t("never cut: it only reads its settings again")), GREEN, marks(scene, -1), List.of(new Lane("",
                List.of(before(scene, CLICK), new Piece(CLICK, 1, State.RUNS, word("running, with the new settings"))))),
                0, scene.goes(), scene.kept());
    }

    private static ActionStory remove(Scene scene) {
        boolean back = Boolean.TRUE.equals(scene.back());
        List<Piece> pieces = new ArrayList<>(List.of(before(scene, CLICK), new Piece(CLICK, back ? LATER : 1, State.GONE,
                word("gone"))));
        Scene shown = back ? scene : scene.back(null);
        return later(shown, back ? t("gone, but back when the machine restarts") : t("deleted for good"), RED, pieces);
    }

    private static ActionStory recreate(Scene scene) {
        boolean alone = scene.beside().isEmpty();
        String says = !alone ? t("a new one takes its place, the others keep running") : scene.units() > 1
                ? t("each is replaced by a new one, cut while it starts") : t("a new one takes its place, cut while it starts");
        List<Lane> lanes = new ArrayList<>();
        if (!alone) {
            lanes.add(new Lane(scene.beside(), List.of(runs(0, 1))));
        }
        lanes.add(new Lane(!alone ? t("this one") : scene.units() == 1 ? "" : scene.counted(scene.units()), List.of(
                before(scene, CLICK), new Piece(CLICK, BACK, State.CUT, word("replaced")), new Piece(BACK, 1, State.RUNS,
                        word(scene.units() > 1 ? "running" : "the new one")))));
        return new ActionStory(scene.said(says), AMBER, marks(scene, BACK), lanes, 0, scene.goes(), scene.kept());
    }

    private static ActionStory scale(Scene scene) {
        int now = scene.running() ? scene.units() : 0;
        int then = scene.to();
        double up = CLICK + 0.19;
        List<Lane> lanes = new ArrayList<>();
        if (Math.min(now, then) > 0) {
            lanes.add(new Lane(scene.counted(Math.min(now, then)), List.of(runs(0, 1))));
        }
        if (then > now) {
            lanes.add(new Lane(now == 0 ? scene.counted(then) : t("{0} more", then - now), List.of(new Piece(0, CLICK, State.STOPPED, ""),
                    new Piece(CLICK, up, State.MOVES, word("starting")), runs(up, 1))));
        } else if (then < now) {
            lanes.add(new Lane(then == 0 ? scene.counted(now) : t("{0} fewer", now - then), List.of(runs(0, CLICK), new Piece(CLICK, 1,
                    State.STOPPED, word("stopped")))));
        }
        String says = then == 0 ? t("all stop") : now == 0 ? t("starts now") : then > now
                ? t("from {0} to {1}, nothing is cut", now, then) : t("from {0} to {1}, the others keep running", now, then);
        return new ActionStory(scene.said(says), then == 0 ? AMBER : GREEN, marks(scene, -1), lanes, 0, scene.goes(), scene.kept());
    }

    private static ActionStory boot(Scene scene) {
        boolean on = scene.verb() == Verb.BOOT_ON;
        Piece now = new Piece(0, LATER, scene.running() ? State.RUNS : State.STOPPED, word(scene.running() ? "running" : "stopped"));
        return later(scene.back(on), t("nothing changes before the machine restarts"), on ? GREEN : AMBER, List.of(now));
    }

    private static ActionStory once(Scene scene) {
        return new ActionStory(scene.said(t("runs once now, its schedule does not change")), GREEN, marks(scene, BACK), List.of(new Lane("",
                List.of(new Piece(0, CLICK, State.STOPPED, word("waiting")), new Piece(CLICK, BACK, State.RUNS, word("running")),
                        new Piece(BACK, 1, State.STOPPED, word("waiting"))))), 0, scene.goes(), scene.kept());
    }

    /** What runs at given hours, no longer started or started again; the next hour is a moment of the story. */
    private static ActionStory hold(Scene scene) {
        boolean off = scene.verb() == Verb.PAUSE;
        List<Mark> marks = new ArrayList<>(marks(scene, -1));
        boolean due = !scene.at().isEmpty();
        if (due) {
            marks.add(new Mark(BACK, Sign.TIME, scene.at()));
        }
        double next = due ? BACK : 1;
        List<Piece> pieces = new ArrayList<>(List.of(new Piece(0, CLICK, State.STOPPED, word(off ? "waiting" : "paused")),
                new Piece(CLICK, next, State.STOPPED, word(off ? "paused" : "waiting"))));
        if (due) {
            pieces.add(off ? new Piece(next, 1, State.CUT, word("left out")) : runs(next, 1));
        }
        return new ActionStory(scene.said(off ? t("not started until it is resumed") : t("started again at its hours")),
                off ? AMBER : GREEN, marks, List.of(new Lane("", pieces)), 0, scene.goes(), scene.kept());
    }

    /** A site put where its server reads them, which it does at its next reload. */
    private static ActionStory link(Scene scene) {
        List<Mark> marks = new ArrayList<>(marks(scene, -1));
        marks.add(new Mark(LATER, Sign.LATER, t("nginx reloads")));
        return new ActionStory(scene.said(t("served from the next reload on")), GREEN, marks, List.of(new Lane("", List.of(new Piece(0, CLICK,
                State.STOPPED, word("ignored")), new Piece(CLICK, LATER, State.MOVES, word("listed")),
                new Piece(LATER, 1, State.RUNS, word("served"))))), 0, scene.goes(), scene.kept());
    }

    // The pieces

    /** How it is before the click. */
    private static Piece before(Scene scene, double to) {
        return scene.isScheduled() ? new Piece(0, to, State.STOPPED, word(scene.running() ? "waiting" : "paused"))
                : scene.running() ? runs(0, to) : stopped(0, to);
    }

    private static Piece runs(double from, double to) {
        return new Piece(from, to, State.RUNS, word("running"));
    }

    private static Piece stopped(double from, double to) {
        return new Piece(from, to, State.STOPPED, word("stopped"));
    }

    private static String word(String state) {
        return Words.context("action", state);
    }

    /** @param after where all is done, below 0 when the click is all there is to it */
    private static List<Mark> marks(Scene scene, double after) {
        List<Mark> marks = new ArrayList<>(List.of(new Mark(0, Sign.TIME, t("now")), new Mark(CLICK, Sign.CLICK, scene.called())));
        if (after > 0) {
            marks.add(new Mark(after, Sign.TIME, word("after")));
        }
        return marks;
    }

    /** With what becomes of it when the server restarts, when that is known. */
    private static ActionStory later(Scene scene, String says, Color ink, List<Piece> pieces) {
        List<Mark> marks = marks(scene, -1);
        List<Piece> all = new ArrayList<>(pieces);
        if (scene.back() != null) {
            marks.add(new Mark(LATER, Sign.LATER, scene.host()));
            all.add(scene.back() ? runs(LATER, 1) : stopped(LATER, 1));
        }
        return new ActionStory(scene.said(says), ink, marks, List.of(new Lane(scene.units() > 1 ? scene.counted(scene.units()) : "", all)),
                0, scene.goes(), scene.kept());
    }
}
