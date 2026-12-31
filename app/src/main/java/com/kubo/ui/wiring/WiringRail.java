package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.wiring.Fallout;
import com.kubo.wiring.Fallout.Weight;
import com.kubo.wiring.Plan;
import com.kubo.wiring.Plan.Step;
import com.kubo.wiring.Plan.What;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringJob.Told;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.paint.Color;

/**
 * What comes of a drawing, and under it what the server is made to do, one step after the other: what each one is while nothing is done,
 * how far it is while it is.
 */
final class WiringRail extends ClickMap {

    private enum State {
        WAITING, DOING, DONE, FAILED,
        /** Taken back. */
        BACK,
        /** It could not be. */
        LOST
    }

    /** What is said over the steps, in the colour of how much it weighs. */
    private record Note(String words, Color colour) {
    }

    private static final double RAIL = 8;
    private static final double SAID = 27;
    private static final double ROW = 28;
    private static final double LINE = 17;
    private static final int MOST = 60;

    private final List<Note> notes = new ArrayList<>();
    private String count = "";
    private Color weight = MapSigns.GREEN;
    private Plan plan;
    private State[] states = {};
    private final Map<Integer, String> knocks = new HashMap<>();
    private final List<String> said = new ArrayList<>();
    private boolean weak;
    private final Set<Integer> open = new HashSet<>();
    private int doing = -1;
    private boolean back;
    private double hold;
    private double since;

    WiringRail() {
        super(true);
    }

    void show(List<Fallout> fallout, Plan plan) {
        this.plan = plan;
        notes.clear();
        plan.stops().forEach((what, why) -> notes.add(new Note(WiringWords.stops(what, why), FineSigns.FAULT)));
        fallout.forEach(one -> notes.add(new Note(WiringWords.said(one), colour(one.weight()))));
        plan.loose().forEach((stack, why) -> notes.add(new Note(WiringWords.loose(stack, why), MapSigns.AMBER)));
        plan.later().forEach((stack, names) -> notes.add(new Note(WiringWords.later(stack, names), MUTED)));
        long bad = fallout.stream().filter(one -> one.weight() == Weight.BAD).count();
        weight = !plan.stops().isEmpty() || bad > 0 ? FineSigns.FAULT : MapSigns.GREEN;
        long cut = fallout.stream().filter(Fallout::cuts).count();
        count = cut == 1 ? t("1 cut") : cut > 1 ? t("{0} cut", cut) : bad > 0 ? t("{0} to look at", bad) : t("nothing is cut");
        states = new State[plan.steps().size()];
        Arrays.fill(states, State.WAITING);
        knocks.clear();
        said.clear();
        weak = false;
        open.clear();
        doing = -1;
        back = false;
        hold = 0;
        paint();
    }

    private static Color colour(Weight weight) {
        return switch (weight) {
            case BAD -> FineSigns.FAULT;
            case WARN -> MapSigns.AMBER;
            case GOOD -> MapSigns.GREEN;
        };
    }

    /** One more line of what the server says. */
    void told(Told told) {
        int at = told.number() - 1;
        boolean its = at >= 0 && at < states.length;
        switch (told.kind()) {
            case STEP -> {
                if (its) {
                    states[at] = State.DOING;
                    doing = at;
                    follow();
                }
            }
            case OK -> {
                if (its) {
                    states[at] = State.DONE;
                }
            }
            case BACK -> {
                back = true;
                hold = 0;
                if (its) {
                    states[at] = State.FAILED;
                    open.add(at);
                }
            }
            case UNDO -> {
                if (its) {
                    doing = at;
                    if (states[at] != State.FAILED) {
                        states[at] = State.BACK;
                    }
                }
            }
            case SAID -> said.add(told.words());
            case WEAK -> weak = true;
            case HOLD -> {
                hold = told.number();
                since = System.nanoTime() / 1e9;
            }
            case KNOCK -> knocks.put(told.number(), told.words());
            default -> { }
        }
        paint();
    }

    void over(End end) {
        hold = 0;
        for (int i = 0; i < states.length; i++) {
            if (states[i] == State.DOING) {
                states[i] = end == End.OK ? State.DONE : State.LOST;
            } else if (end == End.BROKEN && back && states[i] == State.BACK) {
                states[i] = State.LOST;
            }
        }
        doing = -1;
        int tries = tries();
        if (tries >= 0 && knocks.values().stream().anyMatch("no"::equals)) {
            open.add(tries);
        }
        follow();
        paint();
    }

    /** How many of the ties that were tried gave no answer. */
    int silent() {
        return (int) knocks.values().stream().filter("no"::equals).count();
    }

    int answered() {
        return (int) knocks.values().stream().filter("yes"::equals).count();
    }

    int step() {
        return doing + 1;
    }

    boolean holds() {
        return hold > 0;
    }

    boolean goesBack() {
        return back;
    }

    private int tries() {
        for (int i = 0; i < plan.steps().size(); i++) {
            if (plan.steps().get(i).what() == What.KNOCK) {
                return i;
            }
        }
        return -1;
    }

    // Where each of them is

    @Override
    protected double content(double width) {
        return plan == null || width <= 0 ? 0 : lay(null, width, 0, 0);
    }

    @Override
    protected double[] picked() {
        // Once it is over, the one that failed and what it says.
        int at = doing >= 0 ? doing : Arrays.asList(states).indexOf(State.FAILED);
        if (at < 0 || plan == null || getWidth() <= 0) {
            return null;
        }
        double y = notes(null, getWidth(), 0) + 30;
        for (int i = 0; i < at; i++) {
            y += tall(i, getWidth());
        }
        return new double[]{y - 40, y + tall(at, getWidth()) + 20};
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (plan != null) {
            lay(gc, w, -Math.round(offset()), t);
        }
    }

    private double lay(Brush gc, double w, double up, double t) {
        double y = notes(gc, w, up);
        if (plan.steps().size() < 2 || !plan.stops().isEmpty()) {
            return y;
        }
        if (gc != null) {
            double x = write(gc, t("steps"), 0, y + up, MapSigns.CYAN, FineSigns.STRONG);
            write(gc, String.valueOf(plan.steps().size()), x + 10, y + up, MUTED, FineSigns.SAID);
            boolean all = open.size() == plan.steps().size();
            String word = all ? t("hide the commands") : t("see the commands");
            verb(gc, word, w - width(word, SMALL) - 6, y + up, TEXT, () -> {
                open.clear();
                for (int i = 0; !all && i < states.length; i++) {
                    open.add(i);
                }
                paint();
            });
        }
        y += 28;
        double first = y;
        for (int i = 0; i < states.length; i++) {
            double tall = tall(i, w);
            if (gc != null && i < states.length - 1) {
                between(gc, i, y + up, y + tall + up, t);
            }
            y += tall;
        }
        if (gc == null) {
            return y;
        }
        y = first;
        for (int i = 0; i < states.length; i++) {
            step(gc, i, w, y + up, t);
            y += tall(i, w);
        }
        return y;
    }

    private double notes(Brush gc, double w, double up) {
        double y = 10;
        if (gc != null) {
            double x = write(gc, t("consequences"), 0, y + up, MapSigns.CYAN, FineSigns.STRONG);
            write(gc, count, x + 10, y + up, weight, FineSigns.SAID);
        }
        y += 26;
        for (Note note : notes) {
            List<String> lines = wrapped(note.words(), FineSigns.LINE, w - 26, 4, " ,");
            if (gc != null) {
                boolean heavy = note.colour() == MapSigns.AMBER || note.colour() == FineSigns.FAULT;
                if (heavy) {
                    sign(gc, y + up, note.colour());
                } else {
                    FineSigns.dot(gc, 6, y + up, note.colour(), 2.4);
                }
                for (int i = 0; i < lines.size(); i++) {
                    write(gc, lines.get(i), 19, y + up + i * LINE, note.colour() == MapSigns.GREEN ? TEXT : note.colour(), FineSigns.LINE);
                }
            }
            y += lines.size() * LINE + 6;
        }
        return y + 14;
    }

    private static void sign(Brush gc, double y, Color colour) {
        gc.setFill(colour);
        gc.fillPolygon(new double[]{2, 6, 10}, new double[]{y + 4, y - 4, y + 4}, 3);
    }

    // One step

    private double tall(int i, double w) {
        return ROW + (shows(i) ? lines(i, w).size() * LINE + 8 : 0);
    }

    private boolean shows(int i) {
        return open.contains(i);
    }

    private record Line(String words, Color colour, String end, Color ink) {
    }

    /** What is under it once it is open: its orders, its lines in a file, the ties it tries, what went wrong. */
    private List<Line> lines(int i, double w) {
        Step step = plan.steps().get(i);
        List<Line> all = new ArrayList<>();
        double room = w - SAID - 10;
        if (states[i] == State.FAILED) {
            if (step.what() == What.LINE) {
                all.add(new Line(t("no new line opened"), FineSigns.FAULT, "", null));
            } else if (weak) {
                all.add(new Line(t("it did not hold"), FineSigns.FAULT, "", null));
            }
            said.stream().skip(Math.max(0, said.size() - 4)).forEach(words -> wrapped(words, FineSigns.SAID, room, 4).forEach(one ->
                    all.add(new Line(one, FineSigns.FAULT, "", null))));
        }
        List<String> orders = step.orders();
        for (int k = 0; k < Math.min(MOST, orders.size()); k++) {
            String order = orders.get(k);
            if (step.what() == What.KNOCK) {
                String answer = knocks.getOrDefault(k + 1, "");
                all.add(new Line(order.replaceFirst(" ", " → "), MUTED, switch (answer) {
                    case "yes" -> t("answers");
                    case "no" -> t("no answer");
                    case "untried" -> t("not tried");
                    default -> "";
                }, answer.equals("yes") ? MapSigns.GREEN : answer.equals("no") ? MapSigns.AMBER : QUIET));
            } else if (step.what() == What.FILE) {
                all.add(new Line(cut(order.charAt(0) + " " + order.substring(1), FineSigns.SAID, room), order.startsWith("+") ? MapSigns.GREEN
                        : FineSigns.FAULT, "", null));
            } else {
                wrapped(order, FineSigns.SAID, room, 4, " =").forEach(one -> all.add(new Line(one, MUTED, "", null)));
            }
        }
        if (orders.size() > MOST) {
            all.add(new Line(t("{0} more", orders.size() - MOST), QUIET, "", null));
        }
        return all;
    }

    private void step(Brush gc, int i, double w, double y, double t) {
        Step step = plan.steps().get(i);
        State state = states[i];
        double middle = y + ROW / 2;
        boolean opens = !step.orders().isEmpty() || state == State.FAILED;
        boolean hot = opens && hit(0, y, w, ROW, () -> {
            if (!open.remove(i)) {
                open.add(i);
            }
            paint();
        });
        Color ink = ink(state);
        node(gc, middle, state, ink, t);
        String end = switch (state) {
            case WAITING -> WiringWords.more(step);
            case DOING -> step.what() == What.LINE && hold > 0 ? left() : "[ .... ]";
            case DONE -> "[  OK  ]";
            case FAILED -> "[ FAIL ]";
            case BACK -> "[ BACK ]";
            case LOST -> "[  ??  ]";
        };
        double from = w - 6 - width(end, FineSigns.SAID);
        write(gc, end, from, middle, state == State.WAITING ? MUTED : ink, FineSigns.SAID);
        write(gc, cut(WiringWords.said(step), FineSigns.PLAIN, from - SAID - 10), SAID, middle, hot ? Color.WHITE : state == State.WAITING
                || state == State.DOING ? TEXT : MapSigns.DIM, FineSigns.PLAIN);
        if (!shows(i)) {
            return;
        }
        double at = y + ROW + 5;
        for (Line line : lines(i, w)) {
            write(gc, line.words(), SAID, at, line.colour(), FineSigns.SAID);
            if (!line.end().isEmpty()) {
                writeTo(gc, line.end(), w - 6, at, line.ink(), FineSigns.SAID);
            }
            at += LINE;
        }
    }

    /** How long the server still waits before it puts everything back by itself. */
    private String left() {
        return Math.max(0, Math.round(hold - (System.nanoTime() / 1e9 - since))) + " s";
    }

    private static Color ink(State state) {
        return switch (state) {
            case WAITING -> WiringWords.DRAWN;
            case DOING -> MapSigns.CYAN;
            case DONE -> MapSigns.GREEN;
            case FAILED, LOST -> FineSigns.FAULT;
            case BACK -> MapSigns.AMBER;
        };
    }

    private static void node(Brush gc, double y, State state, Color colour, double t) {
        gc.setFill(WELL);
        gc.fillOval(RAIL - 6.5, y - 6.5, 13, 13);
        gc.setStroke(colour);
        gc.setLineWidth(1.5);
        if (state == State.WAITING) {
            gc.setLineDashes(2.5, 2.5);
        }
        gc.strokeOval(RAIL - 5.5, y - 5.5, 11, 11);
        gc.setLineDashes();
        switch (state) {
            case DOING -> FineSigns.dot(gc, RAIL, y, faded(colour, 0.45 + 0.55 * Math.abs(Math.sin(t * 3))), 2.6);
            case DONE -> {
                gc.setLineWidth(1.6);
                gc.strokePolyline(new double[]{RAIL - 2.8, RAIL - 0.7, RAIL + 3}, new double[]{y + 0.2, y + 2.4, y - 2.2}, 3);
            }
            case FAILED, LOST -> Glyph.drawThin(gc, Glyph.Kind.CROSS, RAIL - 4, y - 4, 8, colour);
            case BACK -> {
                gc.setLineWidth(1.4);
                gc.strokeLine(RAIL, y + 3, RAIL, y - 2.6);
                gc.strokePolyline(new double[]{RAIL - 2.6, RAIL, RAIL + 2.6}, new double[]{y - 0.4, y - 3, y - 0.4}, 3);
            }
            default -> { }
        }
    }

    /** From one step to the next: light goes down it while the next one is done, and up it while they are taken back. */
    private void between(Brush gc, int i, double top, double bottom, double t) {
        double y1 = top + ROW / 2 + 7;
        double y2 = bottom + ROW / 2 - 7;
        State above = states[i];
        State below = states[i + 1];
        Color colour = above == State.BACK || above == State.FAILED && back ? MapSigns.AMBER : above == State.DONE ? MapSigns.GREEN
                : above == State.LOST ? FineSigns.FAULT : WiringWords.DRAWN;
        boolean live = above == State.DONE && below == State.DOING;
        boolean rises = back && doing == i && above == State.BACK;
        Strand strand = rises ? Strand.line(RAIL, y2, RAIL, y1) : Strand.line(RAIL, y1, RAIL, y2);
        if (above == State.WAITING || above == State.DOING) {
            FineSigns.dashed(gc, strand, faded(colour, 0.55), 1.3);
        } else {
            FineSigns.cable(gc, strand, faded(colour, 0.75), 1.3);
        }
        if (live || rises) {
            light(gc, strand, colour, 1, t * 1.6, 0);
        }
    }

    // Only for the previews

    void openForPreview(int step) {
        open.add(step);
        paint();
    }
}
