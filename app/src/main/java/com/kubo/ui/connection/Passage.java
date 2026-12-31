package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.SavedSession.Auth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * What a connection goes through, one sign after another: the key or the password, the network, the servers in between when it has some,
 * the server's own key, the account. Each
 * lights as it is reached and says how long it took; the one it stopped at is cut, in red.
 */
final class Passage extends Flow {

    enum Phase { IDLE, CONNECTING, HOST_KEY, CONNECTED, FAILED }

    enum Mark { WAITING, ACTIVE, DONE, FAILED }

    static final int KEY = 0;
    static final int REACH = 1;
    static final int HOST_KEY = 2;
    static final int SIGN_IN = 3;
    /** The servers in between, all on one sign: there only when there are some. */
    static final int BETWEEN = 4;
    private static final int MANY = 5;
    private static final int[] STRAIGHT = {KEY, REACH, HOST_KEY, SIGN_IN};
    private static final int[] THROUGH = {KEY, REACH, BETWEEN, HOST_KEY, SIGN_IN};
    static final double HEIGHT = 74;
    private static final double SIGN = 32;

    private final Mark[] marks = {Mark.WAITING, Mark.WAITING, Mark.WAITING, Mark.WAITING, Mark.WAITING};
    private final long[] took = {-1, -1, -1, -1, -1};
    private final long[] began = new long[MANY];
    private Phase phase = Phase.IDLE;
    private Auth with = Auth.PASSWORD;
    private String outcome = "";
    /** Whether somebody was asked to trust the server, rather than finding it already known. */
    private boolean asked;
    /** What those in between are called, the nearest first, and the one it is at. */
    private List<String> hops = List.of();
    private int hop;
    /** Whether it stopped past that one, on the way to the next. */
    private boolean past;
    private Runnable onMove = () -> { };

    Passage() {
        super(HEIGHT, true);
        getStyleClass().remove("kdiagram");
        setMinSize(0, HEIGHT);
        setMaxHeight(HEIGHT);
    }

    /** Told each time it gets further, or stops. */
    void setOnMove(Runnable onMove) {
        this.onMove = onMove;
    }

    void setWith(Auth with) {
        this.with = with;
        paint();
    }

    /** What the servers in between are called, the nearest first; none to go straight. */
    void setThrough(List<String> names) {
        if (!names.equals(hops)) {
            hops = List.copyOf(names);
            hop = 0;
            paint();
        }
    }

    boolean goesThrough() {
        return !hops.isEmpty();
    }

    private int[] steps() {
        return hops.isEmpty() ? STRAIGHT : THROUGH;
    }

    private int place(int step) {
        int[] all = steps();
        for (int i = 0; i < all.length; i++) {
            if (all[i] == step) {
                return i;
            }
        }
        return 0;
    }

    /** It is at this one of those in between. */
    void between(int one) {
        hop = Math.clamp(one, 0, Math.max(0, hops.size() - 1));
        if (marks[BETWEEN] != Mark.ACTIVE) {
            reach(BETWEEN);
        } else {
            moved();
        }
    }

    /** Back to nothing happening. */
    void reset() {
        clear();
        moved();
    }

    private void clear() {
        phase = Phase.IDLE;
        outcome = "";
        asked = false;
        hop = 0;
        past = false;
        for (int i = 0; i < MANY; i++) {
            marks[i] = Mark.WAITING;
            took[i] = -1;
        }
    }

    /** An attempt begins. With a password there is no key to unlock: that step is through at once. */
    void begin(Auth its) {
        clear();
        with = its;
        phase = Phase.CONNECTING;
        if (its != Auth.PASSWORD) {
            activate(KEY);
        } else {
            marks[KEY] = Mark.DONE;
        }
        moved();
    }

    /** The connection reached this step: the ones before it are through. */
    void reach(int step) {
        long now = System.nanoTime();
        for (int i : steps()) {
            if (i == step) {
                break;
            }
            if (marks[i] == Mark.ACTIVE) {
                took[i] = (now - began[i]) / 1_000_000;
            }
            // A known host key is checked without a word: it is through, with no time of its own.
            marks[i] = Mark.DONE;
        }
        activate(step);
        asked |= step == HOST_KEY;
        phase = step == HOST_KEY ? Phase.HOST_KEY : Phase.CONNECTING;
        moved();
    }

    /** The server shows another key than the one it is known by: it goes no further until somebody says so. */
    void changed(String words) {
        marks[marks[BETWEEN] == Mark.ACTIVE ? BETWEEN : HOST_KEY] = Mark.FAILED;
        outcome = words;
        moved();
    }

    /** Somebody trusted the server: the sign in comes next. */
    void trusted() {
        if (marks[BETWEEN] == Mark.FAILED) {
            marks[BETWEEN] = Mark.ACTIVE;
        } else if (marks[BETWEEN] != Mark.ACTIVE) {
            marks[HOST_KEY] = Mark.DONE;
        }
        phase = Phase.CONNECTING;
        moved();
    }

    void connected() {
        long now = System.nanoTime();
        for (int i = 0; i < MANY; i++) {
            if (marks[i] == Mark.ACTIVE) {
                took[i] = (now - began[i]) / 1_000_000;
            }
            marks[i] = Mark.DONE;
        }
        phase = Phase.CONNECTED;
        moved();
    }

    /** It stopped at this step, in these words. */
    void failed(int step, String words) {
        int stop = place(step);
        for (int i : steps()) {
            marks[i] = place(i) < stop ? Mark.DONE : i == step ? Mark.FAILED : Mark.WAITING;
        }
        outcome = words == null ? "" : words;
        phase = Phase.FAILED;
        moved();
    }

    /**
     * It stopped at this one of those in between, in these words.
     *
     * @param past true when that one was signed in to and did not reach the next
     */
    void failedAt(int one, boolean past, String words) {
        failed(BETWEEN, words);
        hop = Math.clamp(one, 0, Math.max(0, hops.size() - 1));
        this.past = past;
        moved();
    }

    /** How far it is with one of those in between, or with what follows the last of them. */
    Mark hop(int one) {
        if (marks[BETWEEN] == Mark.WAITING || marks[BETWEEN] == Mark.DONE) {
            return marks[BETWEEN];
        }
        int at = past ? hop + 1 : hop;
        return one < at ? Mark.DONE : one == at ? marks[BETWEEN] : Mark.WAITING;
    }

    int hops() {
        return hops.size();
    }

    /** Somebody is asked to trust this one of those in between. */
    void asked(int one) {
        between(one);
        phase = Phase.HOST_KEY;
        moved();
    }

    Phase phase() {
        return phase;
    }

    Mark mark(int step) {
        return marks[step];
    }

    /** Only for the previews: the times a real attempt would have measured. */
    void timesForPreview(long keyMs, long reachMs, long signInMs) {
        took[KEY] = keyMs;
        took[REACH] = reachMs;
        took[SIGN_IN] = signInMs;
        paint();
    }

    private void moved() {
        paint();
        onMove.run();
    }

    private void activate(int step) {
        marks[step] = Mark.ACTIVE;
        began[step] = System.nanoTime();
    }

    static Color colour(Mark mark) {
        return switch (mark) {
            case WAITING -> FineSigns.DEAD;
            case ACTIVE -> MapSigns.AMBER;
            case DONE -> MapSigns.GREEN;
            case FAILED -> FineSigns.FAULT;
        };
    }

    /** How bright what is going on is: it breathes, and nothing moves. */
    static double breath(double t) {
        return 0.62 + 0.38 * Math.sin(t * 4.2);
    }

    // Drawing

    @Override
    protected void paint(Brush gc, double w, double h, double t) {
        double y = 20;
        int[] steps = steps();
        double margin = hops.isEmpty() ? 40 : 30;
        double step = (w - 2 * margin) / (steps.length - 1);
        if (step < SIGN + 10) {
            return;
        }
        for (int at = 1; at < steps.length; at++) {
            int i = steps[at];
            double from = margin + (at - 1) * step + SIGN / 2 + 3;
            double to = margin + at * step - SIGN / 2 - 3;
            if (marks[i] == Mark.WAITING) {
                FineSigns.dashed(gc, Strand.line(from, y, to, y), phase == Phase.IDLE ? FineSigns.UNDER : FineSigns.DEAD, 1.2);
            } else {
                Color colour = colour(marks[i]);
                double lit = marks[i] == Mark.ACTIVE ? breath(t) : 0.9;
                FineSigns.cable(gc, Strand.line(from, y, to, y), MapSigns.faded(colour, lit), 1.6);
                if (marks[i] == Mark.FAILED) {
                    stop(gc, (from + to) / 2, y, colour);
                }
            }
        }
        for (int at = 0; at < steps.length; at++) {
            int i = steps[at];
            double x = margin + at * step;
            Color colour = colour(marks[i]);
            gc.setGlobalAlpha(marks[i] == Mark.ACTIVE ? breath(t) : 1);
            FineSigns.sign(gc, x - SIGN / 2, y, SIGN, 26, sign(i), colour, marks[i] != Mark.WAITING);
            gc.setGlobalAlpha(1);
            String name = hops.isEmpty() ? name(i) : fit(name(i), FineSigns.SAID, step - 2);
            FineSigns.text(gc, name, Math.max(0, Math.min(w - width(name, FineSigns.SAID), x - width(name, FineSigns.SAID) / 2)), 45,
                    marks[i] == Mark.WAITING ? MUTED : TEXT, FineSigns.SAID);
            String said = said(i);
            double left = Math.max(0, Math.min(w - width(said, FineSigns.SMALLEST), x - width(said, FineSigns.SMALLEST) / 2));
            FineSigns.text(gc, said, left, 61, marks[i] == Mark.FAILED ? colour : i == HOST_KEY && asked ? MapSigns.AMBER : QUIET,
                    FineSigns.SMALLEST);
        }
    }

    private Glyph.Kind sign(int step) {
        return switch (step) {
            case KEY -> with == Auth.PASSWORD ? Glyph.Kind.LOCK : Glyph.Kind.KEY;
            case REACH -> Glyph.Kind.GLOBE;
            case HOST_KEY -> Glyph.Kind.SHIELD;
            case BETWEEN -> Glyph.Kind.SERVER;
            default -> Glyph.Kind.USER;
        };
    }

    private String name(int step) {
        return switch (step) {
            case KEY -> switch (with) {
                case KEY -> hops.isEmpty() ? t("key file") : t("key");
                case AGENT -> hops.isEmpty() ? t("key agent") : t("agent");
                case PASSWORD -> t("password");
            };
            case REACH -> t("network");
            case HOST_KEY -> t("host key");
            case BETWEEN -> hops.isEmpty() ? "" : hops.get(hop);
            default -> t("account");
        };
    }

    private String said(int step) {
        return switch (marks[step]) {
            case FAILED -> outcome;
            case DONE -> took[step] >= 0 ? took[step] + " ms" : step == HOST_KEY ? asked ? t("accepted") : t("known") : "";
            case ACTIVE -> step == HOST_KEY ? t("never seen") : step == BETWEEN && hops.size() > 1 ? (hop + 1) + " / " + hops.size() : "";
            case WAITING -> step == BETWEEN && hops.size() > 1 ? "+ " + (hops.size() - 1) : "";
        };
    }
}
