package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.apps.AppCommands;
import com.kubo.i18n.Words;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Manager;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One application at work: what comes in by its port is shared out to its processes, and each process is a thin line
 * that rises with the processor it uses, the last minutes drifting to the left, one ridge behind the other. Under them
 * the two ways PM2 brings it back, as two loops from the end of the lines to the door: after a crash, with how often
 * it happened, and after a reboot. A loop that would not bring it back is cut on a cross.
 */
final class AppWaves extends Flow {

    /** What a click asks for; null for a drawing nobody can act on. */
    interface Hands {
        void saveList();

        /** Turns PM2 at boot on, or off. */
        void boot();

        void resetRestarts();

        void workers();
    }

    private static final int SHOWN = 8;
    private static final double TOP = 28;
    /** The figures at the end of the lines: all of them, and without the memory where there is little room. */
    private static final double LABELS = 118;
    private static final double FEW_LABELS = 74;
    private static final double LOOP = 24;
    private static final Color LINE = Color.web("#262633");
    private static final Color GROUND = Color.web("#050508");

    private record Hit(String key, double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private final ProcessHistory history = new ProcessHistory();
    private final List<Hit> hits = new ArrayList<>();
    private AppsReport report = AppsReport.EMPTY;
    private App app;
    private Hands hands;
    private double pointerX = -1;
    private double pointerY = -1;

    AppWaves() {
        super(170);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                hit.act().run();
            }
        });
    }

    /** Every reading, whichever application is drawn: the lines of the others are ready when they are picked. */
    void reading(AppsReport read) {
        history.add(read, Instant.now());
    }

    ProcessHistory history() {
        return history;
    }

    void show(AppsReport report, App app, Hands hands) {
        this.report = report;
        this.app = app;
        this.hands = hands;
        double height = app == null ? 10 : heightNeeded();
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
        paint();
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    // Where things stand

    private int rows() {
        return Math.max(1, Math.min(SHOWN, app.processes().size()));
    }

    private double step() {
        return switch (rows()) {
            case 1 -> 0;
            case 2 -> 42;
            case 3, 4 -> 29;
            case 5, 6 -> 24;
            default -> 19;
        };
    }

    private double rise() {
        return rows() == 1 ? 66 : rows() == 2 ? 46 : 34;
    }

    /** Where the first line rests, and the last. */
    private double firstBase() {
        return TOP + rise();
    }

    private double lastBase() {
        return firstBase() + step() * (rows() - 1);
    }

    private boolean scales() {
        return app.manager() == Manager.PM2 && app.cluster();
    }

    private double heightNeeded() {
        return lastBase() + (scales() ? 30 : 8) + (app.manager() == Manager.PM2 ? LOOP * 2 + 12 : 4) + 8;
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        if (app == null) {
            return;
        }
        boolean named = app.manager() != Manager.PM2 || AppCommands.validName(app.name());
        double first = firstBase();
        double last = lastBase();
        double middle = (first + last) / 2 - (rows() == 1 ? 18 : 10);
        double gate = door(gc, middle);
        double x0 = gate + 44;
        boolean few = w - x0 - LABELS < 150;
        double xR = w - (few ? FEW_LABELS : LABELS);
        uses(gc, x0, xR, w);

        List<AppProcess> processes = app.processes();
        double most = 10;
        for (AppProcess process : processes) {
            for (ProcessHistory.Sample sample : history.of(app, process)) {
                most = Math.max(most, sample.cpu() * 1.1);
            }
            most = Math.max(most, process.cpu() * 1.1);
        }
        // Under everything: the ways back, then the strands from the door, then the lines, the nearest last.
        if (app.manager() == Manager.PM2) {
            double bottom = last + (scales() ? 30 : 8);
            loop(gc, gate, xR, middle + 14, last, bottom + LOOP, false, named);
            loop(gc, gate - 12, xR + 12, middle + 14, last, bottom + LOOP * 2, true, named);
        }
        for (int i = 0; i < rows(); i++) {
            strand(gc, gate, middle, x0, first + step() * i, processes.isEmpty() ? null : processes.get(i));
        }
        for (int i = 0; i < Math.min(rows(), processes.size()); i++) {
            ridge(gc, processes.get(i), x0, xR, first + step() * i, most, few, i, processes.size());
        }
        if (scales()) {
            more(gc, gate, middle, x0, last + 24, named);
        }
        port(gc, gate, middle);
    }

    /** Who comes in, and how far their words go. */
    private double door(GraphicsContext gc, double middle) {
        boolean runs = app.online() > 0;
        if (app.ports().isEmpty()) {
            String words = runs ? t("no port") : "—";
            sign(gc, Glyph.Kind.PORT, 2, middle - 8, 15, QUIET);
            write(gc, words, 24, middle, QUIET, SMALL);
            return 24 + Math.max(70, width(words, SMALL)) + 22;
        }
        App.Listening port = app.ports().get(0);
        Color colour = !runs ? QUIET : port.everywhere() ? KuboCard.RED : Heart.ROSE;
        String name = ":" + port.port() + (app.ports().size() > 1 ? "  +" + (app.ports().size() - 1) : "");
        String who = port.everywhere() ? t("every address") : t("this server");
        sign(gc, port.everywhere() ? Glyph.Kind.GLOBE : Glyph.Kind.SERVER, 2, middle - 15, 15, colour);
        write(gc, name, 24, middle - 7, TEXT, LABEL);
        write(gc, who, 24, middle + 8, port.everywhere() ? colour : MUTED, SMALL);
        double end = 24 + Math.max(width(name, LABEL), width(who, SMALL));
        double gate = end + 32;
        gc.setStroke(colour.deriveColor(0, 1, 1, runs ? 0.7 : 0.5));
        gc.setLineWidth(1);
        if (!runs) {
            gc.setLineDashes(3, 4);
        }
        gc.strokeLine(end + 8, middle, gate - 4, middle);
        gc.setLineDashes();
        return gate;
    }

    /** The door itself: a small ring everything goes through. */
    private void port(GraphicsContext gc, double gate, double middle) {
        boolean runs = app.online() > 0;
        Color colour = app.state() == App.State.FAILED ? KuboCard.RED : !runs ? QUIET
                : app.exposed() ? KuboCard.RED : Heart.ROSE;
        gc.setFill(GROUND);
        gc.fillOval(gate - 5, middle - 5, 10, 10);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeOval(gate - 4.5, middle - 4.5, 9, 9);
        gc.setFill(colour);
        gc.fillOval(gate - 1.5, middle - 1.5, 3, 3);
    }

    /** What all of it takes: cells for the cores, a line for the memory. */
    private void uses(GraphicsContext gc, double x0, double xR, double w) {
        double y = 11;
        boolean runs = app.online() > 0;
        double x = 2;
        int cores = report.cores();
        int cells = Math.min(16, cores);
        for (int i = 0; i < cells; i++) {
            double filled = Math.max(0, Math.min(1, app.cores() - i));
            gc.setStroke(LINE);
            gc.setLineWidth(1);
            gc.strokeRect(x + 0.5, y - 5.5, 8, 10);
            if (filled > 0 && runs) {
                double tall = Math.max(1, 9 * filled);
                gc.setFill(Heart.BLUE);
                gc.fillRect(x + 1, y + 4 - tall, 7, tall);
            }
            x += 11;
        }
        x += cells > 0 ? 5 : 0;
        String cpu = runs ? app.cores() >= 1.5 ? t("{0} cores in use", decimal(app.cores()))
                : t("{0} of a core", AppsBoard.percent(app.cores() * 100)) : "—";
        write(gc, cpu, x, y, TEXT, SMALL);
        x += width(cpu, SMALL) + 26;
        double bar = 70;
        boolean known = report.memoryTotal() > 0;
        if (known) {
            gc.setStroke(LINE);
            gc.setLineWidth(1);
            gc.strokeLine(x, y + 0.5, x + bar, y + 0.5);
            if (runs) {
                gc.setStroke(Heart.ICE);
                gc.setLineWidth(2);
                gc.strokeLine(x, y + 0.5, x + Math.max(2, bar * Math.min(1, app.memory()
                        / (double) report.memoryTotal())), y + 0.5);
                gc.setLineWidth(1);
            }
            x += bar + 9;
        }
        String memory = runs ? AppsBoard.bytes(app.memory()) : "—";
        write(gc, memory, x, y, TEXT, SMALL);
        x += width(memory, SMALL) + 6;
        if (known) {
            String of = t("of {0}", AppsBoard.bytes(report.memoryTotal()));
            if (x + width(of, SMALL) < w) {
                write(gc, of, x, y, QUIET, SMALL);
            }
        }
    }

    private static String decimal(double value) {
        return String.format(Words.french() ? java.util.Locale.FRENCH : java.util.Locale.ROOT, "%.1f", value);
    }

    /** From the door to where a process's line starts. */
    private void strand(GraphicsContext gc, double gate, double middle, double x0, double y, AppProcess process) {
        boolean runs = process != null && process.online();
        boolean failed = process != null && process.failed();
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineWidth(1);
        gc.setStroke(runs ? new LinearGradient(gate, 0, x0, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, app.exposed() ? KuboCard.RED.deriveColor(0, 1, 1, 0.8) : Heart.ROSE.deriveColor(0, 1, 1, 0.8)),
                new Stop(1, Heart.ROSE.deriveColor(0, 1, 1, 0.5))) : QUIET.deriveColor(0, 1, 1, 0.6));
        if (!runs) {
            gc.setLineDashes(3, 4);
        }
        gc.beginPath();
        gc.moveTo(gate, middle);
        gc.bezierCurveTo(gate + 24, middle, x0 - 24, y, x0, y);
        gc.stroke();
        gc.setLineDashes();
        if (failed) {
            stop(gc, (gate + x0) / 2, (middle + y) / 2, KuboCard.RED);
        }
    }

    /** One process: its last minutes as a line, what it uses now at its end. */
    private void ridge(GraphicsContext gc, AppProcess process, double x0, double xR, double base, double most,
                       boolean few, int index, int count) {
        boolean hot = pointerY >= 0 && pointerX > x0 && Math.abs(pointerY - base + 6) < Math.max(8, step() / 2);
        boolean runs = process.online();
        if (!runs) {
            Color colour = process.failed() ? KuboCard.RED : QUIET;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.55));
            gc.setLineWidth(1);
            gc.setLineDashes(3, 4);
            gc.strokeLine(x0, base, xR, base);
            gc.setLineDashes();
            write(gc, "#" + number(process, index) + "  " + AppsBoard.status(process), xR + 12, base, colour, SMALL);
            return;
        }
        List<ProcessHistory.Sample> samples = history.of(app, process);
        Instant now = Instant.now();
        double span = ProcessHistory.WINDOW.toMillis();
        List<double[]> points = new ArrayList<>();
        for (ProcessHistory.Sample sample : samples) {
            double x = xR - (xR - x0) * Duration.between(sample.at(), now).toMillis() / span;
            // It rises out of the strand it came by.
            double out = Math.max(0, Math.min(1, (x - x0) / 26));
            points.add(new double[]{x, base - rise() * Math.min(1, sample.cpu() / most) * out * out * (3 - 2 * out)});
        }
        double tipY = base - rise() * Math.min(1, process.cpu() / most);
        points.add(new double[]{xR, points.isEmpty() ? tipY : points.get(points.size() - 1)[1]});
        double from = Math.max(x0, points.get(0)[0]);

        gc.save();
        gc.beginPath();
        gc.rect(x0, base - rise() - 4, xR - x0, rise() + 5);
        gc.closePath();
        gc.clip();
        // What is behind goes under: the ridge is filled with the ground it stands on.
        gc.beginPath();
        gc.moveTo(points.get(0)[0], base);
        trace(gc, points);
        gc.lineTo(xR, base);
        gc.closePath();
        gc.setFill(GROUND);
        gc.fill();
        gc.setFill(new LinearGradient(0, base - rise(), 0, base, false, CycleMethod.NO_CYCLE,
                new Stop(0, Heart.BLUE.deriveColor(0, 1, 1, hot ? 0.34 : 0.2)),
                new Stop(1, Heart.LILAC.deriveColor(0, 1, 1, 0.02))));
        gc.fill();
        gc.beginPath();
        gc.moveTo(points.get(0)[0], points.get(0)[1]);
        trace(gc, points);
        gc.setStroke(new LinearGradient(x0, 0, xR, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, Heart.ROSE.deriveColor(0, 1, 1, 0.5)), new Stop(0.4, Heart.LILAC.deriveColor(0, 1, 1, 0.85)),
                new Stop(0.75, Heart.BLUE), new Stop(1, Heart.ICE)));
        gc.setLineWidth(hot ? 1.4 : 1);
        gc.stroke();
        gc.restore();
        gc.setLineWidth(1);
        // Not read yet: nothing was seen of it then.
        if (from > x0 + 2) {
            gc.setStroke(Heart.ROSE.deriveColor(0, 1, 1, 0.22));
            gc.setLineDashes(2, 4);
            gc.strokeLine(x0, base, from, base);
            gc.setLineDashes();
        }
        double tip = points.get(points.size() - 1)[1];
        gc.setFill(GROUND);
        gc.fillOval(xR - 2.5, tip - 2.5, 5, 5);
        gc.setStroke(Heart.ICE);
        gc.strokeOval(xR - 2.5, tip - 2.5, 5, 5);

        String number = "#" + number(process, index);
        write(gc, number, xR + 12, base - 4, hot ? TEXT : QUIET, SMALL);
        write(gc, AppsBoard.percent(process.cpu()), xR + 34, base - 4, TEXT, SMALL);
        if (!few) {
            write(gc, AppsBoard.bytes(process.memory()), xR + 70, base - 4, MUTED, SMALL);
        }
        if (index == SHOWN - 1 && count > SHOWN) {
            write(gc, t("+{0} more", count - SHOWN), xR + 12, base + 12, QUIET, SMALL);
        }
    }

    private int number(AppProcess process, int index) {
        return app.cluster() ? process.instance() : Math.max(index, process.id());
    }

    /** A line through the points that bends rather than breaks. */
    private static void trace(GraphicsContext gc, List<double[]> points) {
        gc.lineTo(points.get(0)[0], points.get(0)[1]);
        for (int i = 1; i < points.size(); i++) {
            double[] before = points.get(i - 1);
            double[] after = points.get(i);
            double middle = (before[0] + after[0]) / 2;
            gc.bezierCurveTo(middle, before[1], middle, after[1], after[0], after[1]);
        }
    }

    /** The line that is not there: how many processes, and the way to change it. */
    private void more(GraphicsContext gc, double gate, double middle, double x0, double y, boolean named) {
        boolean act = hands != null && named;
        gc.setStroke(QUIET.deriveColor(0, 1, 1, 0.6));
        gc.setLineWidth(1);
        gc.setLineDashes(2, 4);
        gc.beginPath();
        gc.moveTo(gate, middle);
        gc.bezierCurveTo(gate + 20, middle, gate + 14, y, x0 - 2, y);
        gc.stroke();
        gc.setLineDashes();
        int count = app.processes().size();
        String words = count == 1 ? t("1 process") : t("{0} processes", count);
        write(gc, words, x0 + 4, y, MUTED, SMALL);
        if (act) {
            verb(gc, "workers", t("change"), KuboCard.CYAN, x0 + 4 + width(words, SMALL) + 12, y, () -> hands.workers());
        }
    }

    /**
     * A way back: from the end of the lines, under them, up to the door.
     *
     * @param reboot the one after a reboot; otherwise the one after a crash
     */
    private void loop(GraphicsContext gc, double gate, double xR, double top, double from, double y, boolean reboot,
                      boolean named) {
        boolean saved = app.saved();
        boolean boot = report.startsAtBoot();
        boolean works = !reboot || saved && boot;
        int restarts = app.restarts();
        Color colour = !reboot ? restarts > 20 ? KuboCard.RED : restarts > 3 ? KuboCard.AMBER : Heart.LILAC
                : works ? Heart.ROSE : KuboCard.AMBER;
        Glyph.Kind sign = reboot ? Glyph.Kind.POWER : Glyph.Kind.RESTART;
        String name = reboot ? t("at boot") : t("restarts");
        String state = !reboot ? restarts == 0 ? t("none yet") : restarts == 1 ? t("once") : t("{0} times", restarts)
                : !saved ? t("not saved") : boot ? Words.context("boot", "comes back") : t("pm2 turned off");
        String verb = hands == null ? null : !reboot ? restarts > 0 && named ? t("back to 0") : null
                : !saved ? t("save") : boot ? t("turn off") : t("turn on");
        Runnable act = hands == null ? null : !reboot ? () -> hands.resetRestarts() : !saved ? () -> hands.saveList()
                : () -> hands.boot();

        double words = 18 + width(name, SMALL) + 8 + width(state, SMALL) + (verb == null ? 0 : 12 + width(verb, SMALL));
        if (words > xR - gate - 56) {
            // The sign says it: its state and what changes it are the part that is needed.
            words -= width(name, SMALL) + 8;
            name = "";
        }
        double middle = (gate + xR) / 2;
        double left = Math.max(gate + 16, middle - words / 2 - 10);
        double right = Math.min(xR - 12, middle + words / 2 + 10);
        double corner = 10;
        gc.setLineWidth(1);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setStroke(colour.deriveColor(0, 1, 1, works ? 0.55 : 0.4));
        if (!works) {
            gc.setLineDashes(3, 4);
        }
        // Down from the end of the lines and along to the words.
        gc.beginPath();
        gc.moveTo(xR, from + 8);
        gc.lineTo(xR, y - corner);
        gc.quadraticCurveTo(xR, y, xR - corner, y);
        gc.lineTo(right, y);
        gc.stroke();
        // From the words back up to the door.
        double up = reboot ? top - 14 : top;
        gc.beginPath();
        gc.moveTo(left, y);
        gc.lineTo(gate + corner, y);
        gc.quadraticCurveTo(gate, y, gate, y - corner);
        gc.lineTo(gate, works ? up : (y + up) / 2 + 12);
        gc.stroke();
        gc.setLineDashes();
        if (works) {
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.8));
            if (reboot) {
                // It joins the line coming in.
                gc.strokeLine(gate - 3, up + 5, gate, up);
                gc.strokeLine(gate + 3, up + 5, gate, up);
            } else {
                gc.strokeLine(gate - 3, up + 5, gate, up - 1);
                gc.strokeLine(gate + 3, up + 5, gate, up - 1);
            }
        } else {
            stop(gc, gate, (y + up) / 2 + 2, colour);
        }

        double x = left + 10;
        sign(gc, sign, x, y - 6, 12, colour);
        x += 18;
        if (!name.isEmpty()) {
            write(gc, name, x, y, TEXT, SMALL);
            x += width(name, SMALL) + 8;
        }
        write(gc, state, x, y, works && (reboot || restarts <= 3) ? MUTED : colour, SMALL);
        x += width(state, SMALL) + 12;
        if (verb != null) {
            verb(gc, reboot ? "boot" : "restarts", verb, reboot && works ? KuboCard.AMBER : KuboCard.GREEN, x, y, act);
        }
    }

    private void verb(GraphicsContext gc, String key, String words, Color colour, double x, double y, Runnable act) {
        double wide = width(words, SMALL);
        Hit hit = new Hit(key, x - 5, y - 10, x + wide + 5, y + 11, act);
        boolean hot = hit.holds(pointerX, pointerY);
        write(gc, words, x, y, hot ? colour : MUTED, SMALL);
        gc.setStroke(hot ? colour : LINE);
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 8.5, x + wide, y + 8.5);
        hits.add(hit);
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
