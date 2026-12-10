package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.conf.ConfReading.Sign;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * A configuration file as a switchboard: the ways in on the left (a port and the names answered there, the machine
 * starting, a schedule), the file down the middle as a strip of its lines with a bracket for each block, and on the
 * right what it leads to, each with what the server said of it. A fibre runs from each way in to the block that
 * answers it, and from each line to what it names: a request is followed from the port to the program behind.
 */
final class ConfMap extends Flow {

    private static final double TOP = 8;
    private static final double DOOR_ROW = 30;
    private static final double ROW = 17;
    /** A row with what the server said under the name. */
    private static final double TALL = 29;
    private static final double HEAD = 20;
    private static final double DOORS = 112;
    private static final int MOST = 24;

    /** A way in. */
    record Door(String label, String detail, int line, Color colour, Glyph.Kind sign, boolean quiet) {
    }

    /** A block of the file, drawn as a bracket beside its lines. */
    record Block(int line, int end, int depth, Color colour) {
    }

    /** A thing it leads to. */
    record Target(String group, String name, String note, Color colour, Color noteColour, Glyph.Kind sign,
                  List<Integer> lines, boolean quiet) {
    }

    private final IntConsumer onPick;
    private List<Door> doors = List.of();
    private List<Block> blocks = List.of();
    private List<Target> targets = List.of();
    private Map<Integer, Sign> ticks = Map.of();
    private int lines = 1;
    private int hidden;
    private int hover = -1;
    private int hoverDoor = -1;
    private final List<double[]> rows = new ArrayList<>();
    private final List<double[]> doorRows = new ArrayList<>();

    ConfMap(IntConsumer onPick) {
        super(80, false);
        this.onPick = onPick;
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            hover = -1;
            hoverDoor = -1;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMouseClicked(event -> {
            int door = doorAt(event.getX(), event.getY());
            if (door >= 0) {
                onPick.accept(doors.get(door).line());
                return;
            }
            int at = rowAt(event.getX(), event.getY());
            if (at >= 0 && !targets.get(at).lines().isEmpty()) {
                onPick.accept(targets.get(at).lines().get(0));
            }
        });
    }

    void show(List<Door> doors, List<Block> blocks, List<Target> targets, Map<Integer, Sign> ticks, int lineCount) {
        this.lines = Math.max(1, lineCount);
        this.doors = List.copyOf(doors.size() > 8 ? doors.subList(0, 8) : doors);
        this.blocks = List.copyOf(blocks);
        this.ticks = ticks;
        this.hidden = Math.max(0, targets.size() - MOST);
        this.targets = List.copyOf(targets.size() > MOST ? targets.subList(0, MOST) : targets);
        double right = rightHeight() + (hidden > 0 ? ROW : 0);
        double left = this.doors.size() * DOOR_ROW;
        double height = TOP * 2 + Math.max(Math.max(left, right), 60);
        setMinHeight(height);
        setPrefHeight(height);
        paint();
    }

    boolean isEmpty() {
        return doors.isEmpty() && targets.isEmpty();
    }

    private double rightHeight() {
        double height = 0;
        String group = null;
        for (Target target : targets) {
            if (!target.group().equals(group)) {
                height += HEAD;
                group = target.group();
            }
            height += rowHeight(target);
        }
        return height;
    }

    private static double rowHeight(Target target) {
        return target.note().isEmpty() ? ROW : TALL;
    }

    private double spine() {
        return doors.isEmpty() ? 16 : DOORS + 14;
    }

    private double labels() {
        return spine() + 36;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        rows.clear();
        doorRows.clear();
        if (isEmpty()) {
            return;
        }
        double spine = spine();
        double labels = labels();
        double top = TOP + 4;
        double bottom = h - TOP - 4;
        boolean lit = hover >= 0 || hoverDoor >= 0;

        // The file, as a strip of its lines, a tick where a line does something.
        gc.setStroke(Color.web("#2a2a38"));
        gc.setLineWidth(1);
        gc.strokeLine(spine + 0.5, top, spine + 0.5, bottom);
        for (Map.Entry<Integer, Sign> tick : ticks.entrySet()) {
            if (!ConfLook.marked(tick.getValue())) {
                continue;
            }
            double y = lineY(tick.getKey(), top, bottom);
            gc.setStroke(ConfLook.colour(tick.getValue()).deriveColor(0, 1, 1, 0.75));
            gc.strokeLine(spine - 4, y, spine + 4, y);
        }
        // Its blocks, a bracket each, nested ones further out.
        for (Block block : blocks) {
            double x = spine + 8 + Math.min(block.depth(), 3) * 5;
            double y1 = lineY(block.line(), top, bottom);
            double y2 = Math.max(y1 + 3, lineY(block.end(), top, bottom));
            gc.setStroke(block.colour().deriveColor(0, 1, 1, 0.55));
            gc.strokeLine(x + 0.5, y1, x + 0.5, y2);
            gc.strokeLine(x - 2, y1 + 0.5, x + 0.5, y1 + 0.5);
            gc.strokeLine(x - 2, y2 - 0.5, x + 0.5, y2 - 0.5);
        }

        // The ways in, each joined to the line that answers it.
        double y = TOP;
        for (int k = 0; k < doors.size(); k++) {
            Door door = doors.get(k);
            doorRows.add(new double[]{y, y + DOOR_ROW});
            boolean on = k == hoverDoor;
            double middle = y + 10;
            double to = lineY(door.line(), top, bottom);
            Strand strand = Strand.cubic(DOORS - 2, middle, DOORS + 6, middle, spine - 12, to, spine - 5, to);
            gc.setStroke(door.colour().deriveColor(0, 1, 1, on ? 0.9 : lit ? 0.1 : 0.4));
            gc.setLineWidth(on ? 1.2 : 1);
            strand.stroke(gc);
            sign(gc, door.sign(), 0, middle - 5, 10, door.quiet() ? QUIET : door.colour());
            gc.setFont(SMALL);
            gc.setTextAlign(TextAlignment.LEFT);
            text(gc, fit(door.label(), SMALL, DOORS - 18), 14, middle, door.quiet() ? MUTED : on ? TEXT
                    : door.colour());
            if (!door.detail().isEmpty()) {
                text(gc, fit(door.detail(), SMALL, DOORS - 14), 14, middle + 12, QUIET);
            }
            y += DOOR_ROW;
        }

        // What it leads to, a fibre from each line naming it.
        y = TOP;
        String group = null;
        for (int k = 0; k < targets.size(); k++) {
            Target target = targets.get(k);
            if (!target.group().equals(group)) {
                group = target.group();
                gc.setFont(SMALL);
                gc.setFill(QUIET);
                gc.setTextAlign(TextAlignment.LEFT);
                gc.fillText(group.toUpperCase(java.util.Locale.ROOT), labels, y + HEAD / 2 + 1);
                y += HEAD;
            }
            double tall = rowHeight(target);
            double middle = y + ROW / 2;
            rows.add(new double[]{y, y + tall});
            boolean on = k == hover;
            Color colour = target.colour();
            for (int line : target.lines()) {
                double from = lineY(line, top, bottom);
                Strand strand = Strand.cubic(spine + 5, from, spine + 20, from, labels - 22, middle, labels - 8,
                        middle);
                gc.setStroke(colour.deriveColor(0, 1, 1, on ? 0.85 : lit ? 0.07 : 0.3));
                gc.setLineWidth(on ? 1.2 : 1);
                strand.stroke(gc);
            }
            if (on) {
                gc.setFill(colour.deriveColor(0, 1, 1, 0.08));
                gc.fillRect(labels - 6, y, w - labels + 4, tall);
            }
            sign(gc, target.sign(), labels - 4, middle - 5, 10, target.quiet() ? QUIET : colour);
            double room = w - labels - 14;
            String name = target.name().startsWith("/") ? tail(target.name(), room) : fit(target.name(), SMALL, room);
            text(gc, name, labels + 12, middle, target.quiet() ? MUTED : on ? TEXT : Color.web("#cfcfda"));
            if (!target.note().isEmpty()) {
                text(gc, fit(target.note(), SMALL, room), labels + 12, middle + 12, target.noteColour());
            }
            y += tall;
        }
        if (hidden > 0) {
            text(gc, t("+{0} more", hidden), labels + 12, y + ROW / 2, QUIET);
        }
    }

    /** A path cut from its start, so its file name stays. */
    private static String tail(String path, double room) {
        if (width(path, SMALL) <= room) {
            return path;
        }
        String cut = path;
        while (cut.length() > 4 && width("…" + cut, SMALL) > room) {
            int slash = cut.indexOf('/', 1);
            cut = slash > 0 && width("…" + cut.substring(slash), SMALL) > room * 0.5 ? cut.substring(slash)
                    : cut.substring(1);
        }
        return "…" + cut;
    }

    private double lineY(int line, double top, double bottom) {
        return top + (bottom - top) * (lines <= 1 ? 0.5 : (Math.max(1, Math.min(line, lines)) - 1) / (double) (lines - 1));
    }

    private int rowAt(double x, double y) {
        if (x < labels() - 10) {
            return -1;
        }
        for (int k = 0; k < rows.size(); k++) {
            if (y >= rows.get(k)[0] && y < rows.get(k)[1]) {
                return k;
            }
        }
        return -1;
    }

    private int doorAt(double x, double y) {
        if (x > DOORS || doors.isEmpty()) {
            return -1;
        }
        for (int k = 0; k < doorRows.size(); k++) {
            if (y >= doorRows.get(k)[0] && y < doorRows.get(k)[1]) {
                return k;
            }
        }
        return -1;
    }

    private void moved(MouseEvent event) {
        int door = doorAt(event.getX(), event.getY());
        int at = door >= 0 ? -1 : rowAt(event.getX(), event.getY());
        if (at != hover || door != hoverDoor) {
            hover = at;
            hoverDoor = door;
            setCursor(at >= 0 || door >= 0 ? Cursor.HAND : Cursor.DEFAULT);
            paint();
        }
    }
}
