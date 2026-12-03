package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.List;
import java.util.function.Consumer;

/**
 * What PM2 and supervisor run, drawn: who can reach each application, the port it answers on, the application, and
 * its processes, each a cell filled by the processor it uses. A cross stands where nothing answers. Nothing moves.
 */
final class AppsMap extends Flow {

    private static final double LANE = 48;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12);
    private static final Color FAINT = Color.web("#24242f");
    private static final Color LANE_HOVER = Color.rgb(255, 255, 255, 0.022);
    private static final Color LANE_CHOSEN = Color.rgb(255, 255, 255, 0.045);

    private List<App> apps = List.of();
    private String chosen = "";
    private Consumer<String> onPick = key -> { };
    private double offset;
    private double pointerY = -1;

    AppsMap() {
        super(LANE, false);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerY = event.getY();
            setCursor(at(pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerY = -1;
            paint();
        });
        setOnScroll(event -> {
            offset = Fibers.clamp(offset - event.getDeltaY(), 0, Math.max(0, content() - getHeight()));
            event.consume();
            paint();
        });
        setOnMouseClicked(event -> {
            App app = at(event.getY());
            if (app != null) {
                onPick.accept(app.key());
            }
        });
    }

    void setOnPick(Consumer<String> onPick) {
        this.onPick = onPick;
    }

    void show(List<App> apps, String chosen) {
        this.apps = List.copyOf(apps);
        this.chosen = chosen == null ? "" : chosen;
        offset = Fibers.clamp(offset, 0, Math.max(0, content() - getHeight()));
        paint();
    }

    /** How tall it would like to be. */
    double content() {
        return Math.max(LANE, apps.size() * LANE) + 2;
    }

    private App at(double y) {
        int index = (int) Math.floor((y + offset) / LANE);
        return y >= 0 && index >= 0 && index < apps.size() ? apps.get(index) : null;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        App hot = pointerY < 0 ? null : at(pointerY);
        double y = -offset;
        for (App app : apps) {
            if (y < h && y + LANE > 0) {
                lane(gc, app, y, w, t, app == hot);
            }
            y += LANE;
        }
        double content = content();
        if (content > h + 1) {
            double size = Math.max(24, h * h / content);
            gc.setFill(Color.web("#262633"));
            gc.fillRect(w - 4, (h - size) * Math.min(1, offset / Math.max(1, content - h)), 4, size);
        }
    }

    private void lane(GraphicsContext gc, App app, double top, double w, double t, boolean hot) {
        double mid = top + LANE / 2;
        boolean picked = app.key().equals(chosen);
        boolean runs = app.online() > 0;
        Color colour = AppsBoard.stateColour(app.state());
        if (picked || hot) {
            gc.setFill(picked ? LANE_CHOSEN : LANE_HOVER);
            gc.fillRect(0, top + 1, w - 6, LANE - 2);
            if (picked) {
                gc.setFill(colour);
                gc.fillRect(0, top + 1, 2, LANE - 2);
            }
        }
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(14, top + LANE - 0.5, w - 10, top + LANE - 0.5);

        boolean wide = w > 640;
        double boxX = wide ? 264 : 224;
        double boxW = Math.max(130, Math.min(190, w * 0.24));
        double boxH = 34;

        // Who can reach it, and through which port.
        if (app.ports().isEmpty()) {
            write(gc, runs ? t("no port") : "", 40, mid, QUIET, SMALL);
            if (runs) {
                sign(gc, Glyph.Kind.PORT, 16, mid - 8, 16, QUIET);
            }
            proposed(gc, 40 + width(t("no port"), SMALL) + 8, mid, boxX, mid, QUIET);
        } else {
            App.Listening port = app.ports().get(0);
            boolean open = port.everywhere();
            Color way = open ? KuboCard.RED : KuboCard.CYAN;
            sign(gc, open ? Glyph.Kind.GLOBE : Glyph.Kind.SERVER, 16, mid - 8, 16, way);
            String who = open ? t("every address") : t("this server");
            write(gc, who, 40, mid, open ? way : MUTED, SMALL);
            String number = ":" + port.port() + (app.ports().size() > 1 ? " +" + (app.ports().size() - 1) : "");
            double chip = width(number, SMALL) + 18;
            double chipX = boxX - 34 - chip;
            double from = 40 + width(who, SMALL) + 8;
            if (chipX > from + 10) {
                line(gc, from, chipX, mid, runs ? way : QUIET, way);
            }
            gc.setFill(WELL);
            gc.fillRoundRect(chipX, mid - 10, chip, 20, 7, 7);
            gc.setStroke(runs ? way : QUIET);
            gc.setLineWidth(1);
            gc.strokeRoundRect(chipX + 0.5, mid - 9.5, chip - 1, 19, 7, 7);
            write(gc, number, chipX + 9, mid, runs ? way : QUIET, SMALL);
            if (runs) {
                line(gc, chipX + chip, boxX, mid, way, colour);
            } else {
                proposed(gc, chipX + chip, mid, boxX, mid, QUIET);
                stop(gc, chipX + chip + (boxX - chipX - chip) / 2, mid, KuboCard.RED);
            }
        }

        // The application.
        gc.setFill(colour.deriveColor(0, 1, 0.16, 1));
        gc.fillRoundRect(boxX, mid - boxH / 2, boxW, boxH, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        if (!runs) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(boxX + 0.5, mid - boxH / 2 + 0.5, boxW - 1, boxH - 1, 8, 8);
        gc.setLineDashes();
        write(gc, cut(app.name(), NAME, boxW - 24), boxX + 12, mid - 7, runs ? TEXT : MUTED, NAME);
        String state = state(app);
        if (width(state, SMALL) > boxW - 24) {
            // Saved or not is said under the drawing too.
            state = state.split("  ·  ")[0];
        }
        write(gc, cut(state, SMALL, boxW - 24), boxX + 12, mid + 8, colour, SMALL);

        // Its processes, filled by the processor each uses.
        List<AppProcess> processes = app.processes();
        double cellsX = boxX + boxW + 26;
        double cell = 12;
        double gap = 4;
        double figures = wide ? 148 : 78;
        int most = (int) Math.max(1, Math.floor((w - 20 - figures - cellsX) / (cell + gap)));
        int shown = Math.min(processes.size(), most);
        double cellH = 24;
        for (int i = 0; i < shown; i++) {
            AppProcess process = processes.get(i);
            double x = cellsX + i * (cell + gap);
            gc.setFill(WELL);
            gc.fillRect(x, mid - cellH / 2, cell, cellH);
            Color edge = process.online() ? colour : process.failed() ? KuboCard.RED : QUIET;
            if (process.online()) {
                double filled = Math.max(2, (cellH - 2) * Math.min(1, process.cpu() / 100));
                gc.setFill(colour.deriveColor(0, 1, 1, 0.75));
                gc.fillRect(x + 1, mid + cellH / 2 - 1 - filled, cell - 2, filled);
            }
            gc.setStroke(edge);
            gc.setLineWidth(1);
            gc.strokeRect(x + 0.5, mid - cellH / 2 + 0.5, cell - 1, cellH - 1);
        }
        if (shown > 0) {
            line(gc, boxX + boxW, cellsX - 4, mid, runs ? colour : QUIET, runs ? colour : QUIET);
        }
        if (processes.size() > shown) {
            write(gc, "+" + (processes.size() - shown), cellsX + shown * (cell + gap) + 2, mid, MUTED, SMALL);
        }

        // What it uses.
        if (runs) {
            double right = w - 18;
            number(gc, AppsBoard.percent(app.cores() * 100), wide ? right - 84 : right, wide ? mid : mid - 8);
            number(gc, AppsBoard.bytes(app.memory()), right, wide ? mid : mid + 8);
        }
    }

    /** A thin line from one colour to the other. */
    private static void line(GraphicsContext gc, double x1, double x2, double y, Color from, Color to) {
        gc.setStroke(new LinearGradient(x1, 0, x2, 0, false, CycleMethod.NO_CYCLE,
                new Stop(0, from.deriveColor(0, 1, 1, 0.6)), new Stop(1, to.deriveColor(0, 1, 1, 0.6))));
        gc.setLineWidth(1);
        gc.strokeLine(x1, Math.round(y) + 0.5, x2, Math.round(y) + 0.5);
    }

    private static void number(GraphicsContext gc, String words, double right, double y) {
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFont(LABEL);
        gc.setFill(TEXT);
        gc.fillText(words, right, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    /** How it holds, and whether it is saved. */
    static String state(App app) {
        String held = AppsBoard.stateWords(app);
        return app.saved() ? held : held + "  ·  " + t("not saved");
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }

    private static String cut(String words, Font font, double room) {
        if (width(words, font) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width(kept + "…", font) > room) {
            kept = kept.substring(0, kept.length() - 1);
        }
        return kept + "…";
    }
}
