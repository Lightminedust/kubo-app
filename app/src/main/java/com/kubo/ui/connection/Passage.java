package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * What a connection goes through, one sign after another: the key or the password, the network, the server's own key, the account. Each
 * lights as it is reached and says how long it took; the one it stopped at is cut, in red.
 */
final class Passage extends Flow {

    enum Phase { IDLE, CONNECTING, HOST_KEY, CONNECTED, FAILED }

    enum Mark { WAITING, ACTIVE, DONE, FAILED }

    static final int KEY = 0;
    static final int REACH = 1;
    static final int HOST_KEY = 2;
    static final int SIGN_IN = 3;
    private static final int MANY = 4;
    static final double HEIGHT = 74;
    private static final double SIGN = 32;

    private final Mark[] marks = {Mark.WAITING, Mark.WAITING, Mark.WAITING, Mark.WAITING};
    private final long[] took = {-1, -1, -1, -1};
    private final long[] began = new long[MANY];
    private Phase phase = Phase.IDLE;
    private boolean key;
    private String outcome = "";
    /** Whether somebody was asked to trust the server, rather than finding it already known. */
    private boolean asked;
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

    void setKey(boolean key) {
        this.key = key;
        paint();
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
        for (int i = 0; i < MANY; i++) {
            marks[i] = Mark.WAITING;
            took[i] = -1;
        }
    }

    /** An attempt begins. With a password there is no key to unlock: that step is through at once. */
    void begin(boolean withKey) {
        clear();
        key = withKey;
        phase = Phase.CONNECTING;
        if (withKey) {
            activate(KEY);
        } else {
            marks[KEY] = Mark.DONE;
        }
        moved();
    }

    /** The connection reached this step: the ones before it are through. */
    void reach(int step) {
        long now = System.nanoTime();
        for (int i = 0; i < step; i++) {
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

    /** Somebody trusted the server: the sign in comes next. */
    void trusted() {
        marks[HOST_KEY] = Mark.DONE;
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
        for (int i = 0; i < MANY; i++) {
            marks[i] = i < step ? Mark.DONE : i == step ? Mark.FAILED : Mark.WAITING;
        }
        outcome = words == null ? "" : words;
        phase = Phase.FAILED;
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
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        double y = 20;
        double margin = 40;
        double step = (w - 2 * margin) / (MANY - 1);
        if (step < SIGN + 10) {
            return;
        }
        for (int i = 1; i < MANY; i++) {
            double from = margin + (i - 1) * step + SIGN / 2 + 3;
            double to = margin + i * step - SIGN / 2 - 3;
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
        for (int i = 0; i < MANY; i++) {
            double x = margin + i * step;
            Color colour = colour(marks[i]);
            gc.setGlobalAlpha(marks[i] == Mark.ACTIVE ? breath(t) : 1);
            FineSigns.sign(gc, x - SIGN / 2, y, SIGN, 26, sign(i), colour, marks[i] != Mark.WAITING);
            gc.setGlobalAlpha(1);
            String name = name(i);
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
            case KEY -> key ? Glyph.Kind.KEY : Glyph.Kind.LOCK;
            case REACH -> Glyph.Kind.GLOBE;
            case HOST_KEY -> Glyph.Kind.SHIELD;
            default -> Glyph.Kind.USER;
        };
    }

    private String name(int step) {
        return switch (step) {
            case KEY -> key ? t("key file") : t("password");
            case REACH -> t("network");
            case HOST_KEY -> t("host key");
            default -> t("account");
        };
    }

    private String said(int step) {
        return switch (marks[step]) {
            case FAILED -> outcome;
            case DONE -> took[step] >= 0 ? took[step] + " ms" : step == HOST_KEY ? asked ? t("accepted") : t("known") : "";
            case ACTIVE -> step == HOST_KEY ? t("never seen") : "";
            case WAITING -> "";
        };
    }
}
