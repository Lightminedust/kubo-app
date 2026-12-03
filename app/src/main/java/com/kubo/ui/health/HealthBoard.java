package com.kubo.ui.health;

import static com.kubo.i18n.Words.t;

import com.kubo.health.Finding;
import com.kubo.health.Gauge;
import com.kubo.health.HealthService;
import com.kubo.ui.Flow;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Tooltip;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every check on its own line, always in the same order: a light that says how it came out, what it measured drawn
 * small beside it (a bar for each disk, a dot for each service, app, task or account, the ports open to every
 * address, the updates waiting), what it found, and what to do about it. Read top to bottom like a checklist.
 */
final class HealthBoard extends Flow {

    /** What a click asks for. */
    interface Hands {
        void open(String area, String focus);

        void fix(Finding finding);

        /** Root, for what only root can tell; null when this screen cannot ask for it. */
        Runnable root();
    }

    private static final double MIN_LANE = 62;
    private static final double LINE = 34;
    private static final int MOST = 3;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font TITLE = Font.font("Consolas", FontWeight.NORMAL, 12.5);
    private static final Color RULE = Color.web("#1d1d27");

    private record Hit(double x0, double y0, double x1, double y1, Runnable act, String whole) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private Map<String, List<Finding>> found = Map.of();
    private Map<String, Gauge> gauges = Map.of();
    private Map<String, Boolean> reading = Map.of();
    private Hands hands;
    private final List<Hit> hits = new ArrayList<>();
    private double pointerX = -1;
    private double pointerY = -1;
    private String hinted = "";
    private Tooltip tip;

    HealthBoard() {
        super(400, false);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            Hit hit = hitAt(pointerX, pointerY);
            setCursor(hit == null || hit.act() == null ? Cursor.DEFAULT : Cursor.HAND);
            hint(hit == null ? "" : hit.whole());
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            hint("");
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null && hit.act() != null) {
                hit.act().run();
            }
        });
        widthProperty().addListener((observable, before, now) -> fit());
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    void show(Map<String, List<Finding>> found, Map<String, Gauge> gauges, Map<String, Boolean> reading) {
        this.found = Map.copyOf(found);
        this.gauges = Map.copyOf(gauges);
        this.reading = Map.copyOf(reading);
        fit();
        paint();
    }

    private void fit() {
        double height = 4;
        for (HealthService.Check check : HealthService.CHECKS) {
            height += lane(check.area(), getWidth() > 0 ? getWidth() : 1200);
        }
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
    }

    /** What a line says: what is wrong first, what is fine last, and the fine only when nothing else is. */
    private List<Finding> shown(String area) {
        List<Finding> all = new ArrayList<>(found.getOrDefault(area, List.of()));
        all.sort((a, b) -> a.severity().compareTo(b.severity()));
        List<Finding> wrong = all.stream().filter(one -> one.severity() != Finding.Severity.FINE).toList();
        return wrong.isEmpty() ? all : wrong;
    }

    private double lane(String area, double w) {
        int lines = Math.max(1, Math.min(MOST, shown(area).size()));
        return Math.max(MIN_LANE, Math.max(18 + lines * LINE, gaugeHeight(area, gaugeWidth(w)) + 22));
    }

    private static double gaugeWidth(double w) {
        return Math.max(170, Math.min(320, w * 0.24));
    }

    private double gaugeHeight(String area, double wide) {
        Gauge gauge = gauges.getOrDefault(area, Gauge.NONE);
        if (!gauge.bars().isEmpty()) {
            return Math.min(4, gauge.bars().size()) * 15;
        }
        if (gauge.named()) {
            double x = 0;
            int rows = 1;
            for (Gauge.Mark mark : gauge.marks()) {
                double wide2 = width(mark.label(), SMALL) + 12;
                if (x + wide2 > wide) {
                    rows++;
                    x = 0;
                }
                x += wide2;
            }
            return Math.min(3, rows) * 16 + (gauge.words().isEmpty() ? 0 : 16);
        }
        int perRow = Math.max(1, (int) (wide / 11));
        int rows = Math.max(1, (gauge.marks().size() + perRow - 1) / perRow);
        return Math.min(4, rows) * 11 + 18;
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    private void hint(String whole) {
        String text = whole == null ? "" : whole;
        if (text.equals(hinted)) {
            return;
        }
        hinted = text;
        if (tip != null) {
            tip.hide();
            Tooltip.uninstall(this, tip);
            tip = null;
        }
        if (!text.isEmpty()) {
            tip = new Tooltip(text);
            tip.setShowDelay(Duration.millis(200));
            tip.setWrapText(true);
            tip.setMaxWidth(420);
            Tooltip.install(this, tip);
        }
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        double y = 2;
        for (HealthService.Check check : HealthService.CHECKS) {
            double tall = lane(check.area(), w);
            lane(gc, check, y, tall, w);
            y += tall;
        }
    }

    private void lane(GraphicsContext gc, HealthService.Check check, double top, double tall, double w) {
        String area = check.area();
        boolean busy = reading.getOrDefault(area, false);
        Finding.Severity worst = busy ? null : found.getOrDefault(area, List.of()).stream().map(Finding::severity)
                .min(Enum::compareTo).orElse(null);
        Color colour = busy || worst == null ? QUIET : colour(worst);
        double mid = top + tall / 2;
        boolean hot = pointerY >= top && pointerY < top + tall;
        if (worst == Finding.Severity.FIX || worst == Finding.Severity.LOOK) {
            gc.setFill(colour.deriveColor(0, 1, 1, worst == Finding.Severity.FIX ? 0.06 : 0.035));
            gc.fillRect(0, top + 1, w, tall - 2);
            gc.setFill(colour);
            gc.fillRect(0, top + 8, 2, tall - 16);
        } else if (hot) {
            gc.setFill(Color.rgb(255, 255, 255, 0.018));
            gc.fillRect(0, top + 1, w, tall - 2);
        }
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(0, Math.round(top + tall) - 0.5, w, Math.round(top + tall) - 0.5);

        // The light, the name, the verdict.
        light(gc, 26, mid, busy, worst, colour);
        write(gc, check.words(), 48, mid - 8, TEXT, NAME);
        String verdict = busy ? t("reading") : worst == null ? t("nothing to check") : switch (worst) {
            case FIX -> t("to fix");
            case LOOK -> t("to look at");
            case UNSEEN -> t("needs root");
            case FINE -> t("all well");
        };
        write(gc, verdict, 48, mid + 9, busy || worst == null ? QUIET : colour, SMALL);

        // What it measured.
        double gx = Math.max(210, w * 0.17);
        double gw = gaugeWidth(w);
        gauge(gc, gauges.getOrDefault(area, Gauge.NONE), gx, mid, gw, busy);

        // What to do, on the right, so what was found takes the room between.
        double ax = actions(gc, area, mid, w - 14, busy, worst);
        double fx = gx + gw + 30;
        double room = ax - fx - 20;
        List<Finding> shown = busy ? List.of() : shown(area);
        int lines = Math.min(MOST, shown.size());
        double y = mid - (lines - 1) * LINE / 2;
        for (int i = 0; i < lines; i++) {
            Finding finding = shown.get(i);
            int more = i == MOST - 1 ? shown.size() - MOST : 0;
            finding(gc, finding, fx, y, room, more);
            y += LINE;
        }
    }

    /** The light: a mark in a ring, filled when something is broken. */
    private static void light(GraphicsContext gc, double x, double y, boolean busy, Finding.Severity worst,
                              Color colour) {
        double r = 10;
        gc.setLineWidth(1);
        if (worst == Finding.Severity.FIX) {
            gc.setFill(colour);
            gc.fillOval(x - r, y - r, r * 2, r * 2);
        } else {
            gc.setFill(WELL);
            gc.fillOval(x - r, y - r, r * 2, r * 2);
            gc.setStroke(colour);
            if (busy || worst == null || worst == Finding.Severity.UNSEEN) {
                gc.setLineDashes(2, 3);
            }
            gc.strokeOval(x - r + 0.5, y - r + 0.5, r * 2 - 1, r * 2 - 1);
            gc.setLineDashes();
        }
        String mark = busy ? "…" : worst == null ? "–" : switch (worst) {
            case FIX, LOOK -> "!";
            case UNSEEN -> "#";
            case FINE -> "✓";
        };
        gc.setFont(NAME);
        gc.setFill(worst == Finding.Severity.FIX ? WELL : colour);
        gc.fillText(mark, x - width(mark, NAME) / 2, y + 0.5);
    }

    /** The measure: bars for what fills up, a dot for each thing counted, names when there are few. */
    private void gauge(GraphicsContext gc, Gauge gauge, double x, double mid, double wide, boolean busy) {
        if (busy) {
            return;
        }
        if (!gauge.bars().isEmpty()) {
            int count = Math.min(4, gauge.bars().size());
            double y = mid - (count - 1) * 15 / 2.0;
            for (int i = 0; i < count; i++) {
                Gauge.Bar bar = gauge.bars().get(i);
                Color colour = tone(bar.tone());
                String label = fit(bar.label(), SMALL, 70);
                write(gc, label, x, y, MUTED, SMALL);
                double bx = x + 76;
                double bw = wide - 76 - 40;
                gc.setFill(Color.web("#1c1c24"));
                gc.fillRect(bx, y - 1.5, bw, 3);
                gc.setFill(colour.deriveColor(0, 1, 1, bar.tone() == Gauge.Tone.GOOD ? 0.7 : 1));
                gc.fillRect(bx, y - 1.5, Math.max(2, bw * Math.min(1, bar.share())), 3);
                String percent = String.format(Locale.ROOT, "%.0f", bar.share() * 100)
                        + (com.kubo.i18n.Words.french() ? " %" : "%");
                write(gc, percent, bx + bw + 8, y, bar.tone() == Gauge.Tone.GOOD ? TEXT : colour, SMALL);
                y += 15;
            }
            return;
        }
        if (gauge.named()) {
            double cx = x;
            double y = mid - (gaugeHeight(gauge, wide) - 16) / 2;
            int row = 0;
            for (Gauge.Mark mark : gauge.marks()) {
                double chip = width(mark.label(), SMALL) + 12;
                if (cx + chip > x + wide) {
                    if (++row >= 3) {
                        break;
                    }
                    cx = x;
                    y += 16;
                }
                Color colour = tone(mark.tone());
                write(gc, mark.label(), cx, y, mark.tone() == Gauge.Tone.UNKNOWN ? MUTED : colour, SMALL);
                if (mark.tone() == Gauge.Tone.UNKNOWN) {
                    gc.setStroke(QUIET);
                    gc.setLineDashes(2, 2);
                    gc.strokeLine(cx, y + 7.5, cx + chip - 12, y + 7.5);
                    gc.setLineDashes();
                }
                cx += chip;
            }
            if (!gauge.words().isEmpty()) {
                write(gc, gauge.words(), x, gauge.marks().isEmpty() ? mid : y + 16, QUIET, SMALL);
            }
            return;
        }
        if (gauge.marks().isEmpty()) {
            if (!gauge.words().isEmpty()) {
                write(gc, gauge.words(), x, mid, QUIET, SMALL);
            }
            return;
        }
        int perRow = Math.max(1, (int) (wide / 11));
        int rows = Math.min(4, (gauge.marks().size() + perRow - 1) / perRow);
        double y = mid - (rows * 11 + 18) / 2 + 6;
        int shown = 0;
        for (Gauge.Mark mark : gauge.marks()) {
            int row = shown / perRow;
            if (row >= rows) {
                break;
            }
            double dx = x + 4 + (shown % perRow) * 11;
            double dy = y + row * 11;
            Color colour = tone(mark.tone());
            if (mark.tone() == Gauge.Tone.UNKNOWN) {
                gc.setStroke(QUIET);
                gc.setLineDashes(1.5, 1.5);
                gc.strokeOval(dx - 3.5, dy - 3.5, 7, 7);
                gc.setLineDashes();
            } else {
                gc.setFill(colour.deriveColor(0, 1, 1, mark.tone() == Gauge.Tone.GOOD ? 0.75 : 1));
                gc.fillOval(dx - 3.5, dy - 3.5, 7, 7);
            }
            hits.add(new Hit(dx - 5, dy - 5, dx + 5, dy + 5, null, mark.label()));
            shown++;
        }
        String words = gauge.words() + (gauge.marks().size() > shown ? "  ·  +" + (gauge.marks().size() - shown) : "");
        write(gc, fit(words, SMALL, wide), x, y + rows * 11 + 6, QUIET, SMALL);
    }

    private double gaugeHeight(Gauge gauge, double wide) {
        double x = 0;
        int rows = 1;
        for (Gauge.Mark mark : gauge.marks()) {
            double chip = width(mark.label(), SMALL) + 12;
            if (x + chip > wide) {
                rows++;
                x = 0;
            }
            x += chip;
        }
        return Math.min(3, rows) * 16 + (gauge.words().isEmpty() ? 0 : 16);
    }

    private void finding(GraphicsContext gc, Finding finding, double x, double y, double room, int more) {
        Color colour = colour(finding.severity());
        double textRoom = room - (more > 0 ? 34 : 0);
        String title = fit(finding.title(), TITLE, textRoom);
        Color ink = finding.severity() == Finding.Severity.FIX ? KuboCard.RED
                : finding.severity() == Finding.Severity.LOOK ? KuboCard.AMBER : TEXT;
        write(gc, title, x, y - 7, ink, TITLE);
        String detail = fit(finding.detail(), SMALL, textRoom);
        write(gc, detail, x, y + 9, QUIET, SMALL);
        boolean cut = !title.equals(finding.title()) || !detail.equals(finding.detail());
        hits.add(new Hit(x - 4, y - 16, x + room, y + 16, () -> hands.open(finding.area(), finding.focus()),
                cut ? finding.title() + (finding.detail().isEmpty() ? "" : "\n" + finding.detail()) : ""));
        if (more > 0) {
            write(gc, "+" + more, x + room - 26, y - 7, colour, SMALL);
        }
    }

    /** The verbs of a line, right aligned. @return where they begin */
    private double actions(GraphicsContext gc, String area, double y, double right, boolean busy,
                           Finding.Severity worst) {
        if (busy || worst == null) {
            return right;
        }
        List<Finding> all = found.getOrDefault(area, List.of());
        double x = right;
        String focus = shown(area).stream().filter(one -> !one.focus().isEmpty()).map(Finding::focus).findFirst()
                .orElse("");
        x = verb(gc, t("open {0}", t(area.equals("disk") ? "server" : area)), x, y,
                worst == Finding.Severity.FIX ? KuboCard.RED : Heart.ICE, () -> hands.open(area, focus));
        Finding fixable = all.stream().filter(one -> one.fix() == Finding.Fix.PM2_SAVE).findFirst().orElse(null);
        if (fixable != null) {
            x = verb(gc, t("save the list"), x - 18, y, KuboCard.AMBER, () -> hands.fix(fixable));
        }
        Runnable root = hands == null ? null : hands.root();
        if (root != null && all.stream().anyMatch(one -> one.severity() == Finding.Severity.UNSEEN)) {
            x = verb(gc, t("become root"), x - 18, y, KuboCard.AMBER, root);
        }
        return x;
    }

    /** @return where the verb begins, so the next one goes to its left */
    private double verb(GraphicsContext gc, String words, double right, double y, Color colour, Runnable act) {
        double wide = width(words, SMALL);
        double x = right - wide;
        Hit hit = new Hit(x - 4, y - 10, right + 4, y + 11, act, "");
        boolean hot = hit.holds(pointerX, pointerY);
        write(gc, words, x, y, hot ? colour : TEXT, SMALL);
        gc.setStroke(hot ? colour : colour.deriveColor(0, 1, 1, 0.45));
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 9.5, right, y + 9.5);
        hits.add(0, hit);
        return x;
    }

    static Color colour(Finding.Severity severity) {
        return switch (severity) {
            case FIX -> KuboCard.RED;
            case LOOK -> KuboCard.AMBER;
            case UNSEEN -> KuboCard.GREY;
            case FINE -> KuboCard.GREEN;
        };
    }

    private static Color tone(Gauge.Tone tone) {
        return switch (tone) {
            case GOOD -> KuboCard.GREEN;
            case WARN -> KuboCard.AMBER;
            case BAD -> KuboCard.RED;
            case UNKNOWN -> QUIET;
        };
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }
}
