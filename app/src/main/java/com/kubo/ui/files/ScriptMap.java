package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.shell.ScriptCheck;
import com.kubo.shell.ShellSecrets;
import com.kubo.shell.ScriptReading;
import com.kubo.shell.ScriptReading.Role;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What a script reaches, drawn from its lines: the script runs down the left as a strip of its lines, a tick at
 * each line that acts, in the colour of what it does; a fibre goes from those lines to each thing they touch,
 * grouped by what is done to it: deleted, written, read, run, reached over the network, driven as a service. A
 * thing is clicked to go to its line.
 */
final class ScriptMap extends Flow {

    private static final double ROW = 17;
    private static final double HEAD = 20;
    private static final double TOP = 8;
    private static final double SPINE = 16;
    private static final double LABELS = 64;
    private static final int MOST = 26;

    /** One thing drawn on the right. */
    record Subject(String group, String name, String note, Color colour, Glyph.Kind sign, List<Integer> lines,
                   boolean quiet) {
    }

    private final Consumer<List<Integer>> onPick;
    private List<Subject> subjects = List.of();
    private Map<Integer, ScriptReading.Act.Kind> ticks = Map.of();
    private int lines = 1;
    private int hidden;
    private int hover = -1;
    private final List<double[]> rows = new ArrayList<>();

    ScriptMap(Consumer<List<Integer>> onPick) {
        super(60, false);
        this.onPick = onPick;
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            hover = -1;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMouseClicked(event -> {
            int at = rowAt(event.getY());
            if (at >= 0) {
                onPick.accept(subjects.get(at).lines());
            }
        });
    }

    /** Draws a reading; the check, when here, says which paths are there. */
    void show(ScriptReading reading, int lineCount, ScriptCheck.Result check, Map<String, String> resolved) {
        lines = Math.max(1, lineCount);
        ticks = reading.lines();
        List<Subject> all = new ArrayList<>();
        Map<String, String> seen = check == null ? Map.of() : check.paths();
        for (ScriptReading.Touch touch : reading.touches()) {
            String state = seen.get(resolved.getOrDefault(touch.path(), touch.path()));
            String note = "";
            boolean quiet = false;
            if ("-".equals(state)) {
                boolean needed = touch.role() == Role.READS || touch.role() == Role.RUNS || touch.role() == Role.WORKS_IN;
                note = needed ? t("absent") : t("made by it");
                quiet = !needed;
            } else if ("?".equals(state)) {
                note = t("needs root");
                quiet = true;
            }
            all.add(new Subject(ScriptLook.role(touch.role()), ShellSecrets.mask(touch.path()), note,
                    ScriptLook.colour(touch.role()),
                    sign(touch.role(), touch.path()), touch.lines(), quiet));
        }
        for (ScriptReading.Remote remote : reading.remotes()) {
            all.add(new Subject(t("reaches"), ShellSecrets.mask(remote.host()), remote.how(), KuboCard.CYAN,
                    Glyph.Kind.GLOBE,
                    remote.lines(), false));
        }
        for (ScriptReading.Unit unit : reading.units()) {
            Glyph.Kind sign = unit.kind().equals("service") ? Glyph.Kind.RESTART : Glyph.Kind.BOX;
            String group = unit.kind().equals("service") ? t("services") : t("containers");
            all.add(new Subject(group, unit.name(), unit.verb(), KuboCard.AMBER, sign, unit.lines(), false));
        }
        hidden = Math.max(0, all.size() - MOST);
        subjects = all.size() > MOST ? List.copyOf(all.subList(0, MOST)) : List.copyOf(all);
        double height = TOP * 2 + rowsHeight() + (hidden > 0 ? ROW : 0);
        setMinHeight(Math.max(60, height));
        setPrefHeight(Math.max(60, height));
        paint();
    }

    private static Glyph.Kind sign(Role role, String path) {
        return switch (role) {
            case DELETES -> Glyph.Kind.TRASH;
            case MOVES -> Glyph.Kind.ARROWS;
            case CHANGES -> Glyph.Kind.LOCK;
            case RUNS -> Glyph.Kind.TERMINAL;
            case LOGS -> Glyph.Kind.LOG;
            case WORKS_IN -> Glyph.Kind.FOLDER;
            case WRITES, READS -> path.endsWith("/") ? Glyph.Kind.FOLDER : Glyph.Kind.FILE;
        };
    }

    private double rowsHeight() {
        double height = 0;
        String group = null;
        for (Subject subject : subjects) {
            if (!subject.group().equals(group)) {
                height += HEAD;
                group = subject.group();
            }
            height += ROW;
        }
        return height;
    }

    boolean isEmpty() {
        return subjects.isEmpty();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        rows.clear();
        if (subjects.isEmpty()) {
            return;
        }
        double spineTop = TOP + 4;
        double spineBottom = h - TOP - 4;
        // The script, as a strip of its lines.
        gc.setStroke(Color.web("#2a2a38"));
        gc.setLineWidth(1);
        gc.strokeLine(SPINE + 0.5, spineTop, SPINE + 0.5, spineBottom);
        for (Map.Entry<Integer, ScriptReading.Act.Kind> tick : ticks.entrySet()) {
            if (!ScriptLook.marked(tick.getValue())) {
                continue;
            }
            double y = lineY(tick.getKey(), spineTop, spineBottom);
            gc.setStroke(ScriptLook.colour(tick.getValue()).deriveColor(0, 1, 1, 0.8));
            gc.strokeLine(SPINE - 5, y, SPINE + 5, y);
        }
        // What it reaches, a fibre from each line to each thing.
        double y = TOP;
        String group = null;
        for (int k = 0; k < subjects.size(); k++) {
            Subject subject = subjects.get(k);
            if (!subject.group().equals(group)) {
                group = subject.group();
                gc.setFont(SMALL);
                gc.setFill(QUIET);
                gc.setTextAlign(TextAlignment.LEFT);
                gc.fillText(group.toUpperCase(java.util.Locale.ROOT), LABELS, y + HEAD / 2 + 1);
                y += HEAD;
            }
            double middle = y + ROW / 2;
            rows.add(new double[]{y, y + ROW});
            boolean lit = k == hover;
            Color colour = subject.colour();
            for (int line : subject.lines()) {
                double from = lineY(line, spineTop, spineBottom);
                Strand strand = Strand.cubic(SPINE + 6, from, SPINE + 30, from, LABELS - 30, middle, LABELS - 8,
                        middle);
                gc.setStroke(colour.deriveColor(0, 1, 1, lit ? 0.85 : hover >= 0 ? 0.08 : 0.3));
                gc.setLineWidth(lit ? 1.2 : 1);
                strand.stroke(gc);
            }
            if (lit) {
                gc.setFill(colour.deriveColor(0, 1, 1, 0.08));
                gc.fillRect(LABELS - 6, y, w - LABELS + 4, ROW);
            }
            sign(gc, subject.sign(), LABELS - 4, middle - 5, 10, subject.quiet() ? QUIET : colour);
            double noteWidth = subject.note().isEmpty() ? 0 : width(subject.note(), SMALL) + 10;
            String name = fit(subject.name(), SMALL, w - LABELS - 14 - noteWidth - 4);
            text(gc, name, LABELS + 12, middle, subject.quiet() ? MUTED : lit ? TEXT : Color.web("#cfcfda"));
            if (!subject.note().isEmpty()) {
                gc.setTextAlign(TextAlignment.RIGHT);
                gc.setFont(SMALL);
                gc.setFill(subject.note().equals(t("absent")) ? KuboCard.AMBER : QUIET);
                gc.fillText(subject.note(), w - 4, middle);
                gc.setTextAlign(TextAlignment.LEFT);
            }
            y += ROW;
        }
        if (hidden > 0) {
            text(gc, t("+{0} more", hidden), LABELS + 12, y + ROW / 2, QUIET);
        }
    }

    private double lineY(int line, double top, double bottom) {
        return top + (bottom - top) * (lines <= 1 ? 0.5 : (line - 1) / (double) (lines - 1));
    }

    private int rowAt(double y) {
        for (int k = 0; k < rows.size(); k++) {
            if (y >= rows.get(k)[0] && y < rows.get(k)[1]) {
                return k;
            }
        }
        return -1;
    }

    private void moved(MouseEvent event) {
        int at = event.getX() >= LABELS - 10 ? rowAt(event.getY()) : -1;
        if (at != hover) {
            hover = at;
            setCursor(at >= 0 ? Cursor.HAND : Cursor.DEFAULT);
            paint();
        }
    }
}
