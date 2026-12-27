package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.Crate;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What a program brings with it before it is added: by which port one comes in, who uses it, what it keeps, the secrets it is given. */
final class AddMap extends Flow {

    private static final double TALL = 214;
    private static final double PLATE = 44;

    /**
     * @param ports    those it answers on
     * @param open     those of the server that lead to it
     * @param everyone whether everybody comes in by them, and not this server only
     * @param with     another program that comes with it, empty for none
     */
    record Seen(String name, String program, String version, List<Integer> ports, List<Integer> open, boolean everyone, List<String> users,
                List<String> keeps, List<String> secrets, String with) {
    }

    private Seen seen;

    AddMap() {
        super(TALL);
        getStyleClass().remove("kdiagram");
    }

    void show(Seen now) {
        seen = now;
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (seen == null || w < 200) {
            return;
        }
        double wide = Math.min(214, w - 200);
        double x = 178;
        double y = 26;
        double tall = Math.max(78, seen.ports().size() * 24 + 14);
        double middle = y + tall / 2;
        Color open = seen.everyone() ? MapSigns.AMBER : MapSigns.GREEN;
        boolean opened = !seen.open().isEmpty();
        List<String> users = seen.users();
        int rows = users.size() + (opened ? 1 : 0);
        double from = middle - (rows - 1) * 15;
        double at = from;
        if (opened) {
            if (seen.everyone()) {
                Earth.draw(gc, 18, at, 15, t, MapSigns.MAGENTA);
            } else {
                Glyph.drawThin(gc, Glyph.Kind.SERVER, 10, Math.round(at - 8), 16, MapSigns.GREEN);
            }
            String said = seen.open().size() == 1 ? String.valueOf(seen.open().get(0)) : seen.open().get(0) + " +" + (seen.open().size() - 1);
            double chip = FineSigns.chip(said);
            line(gc, 36, at, 44, at, open);
            FineSigns.chip(gc, 44, at, chip, 20, said, open, false);
            cable(gc, 44 + chip, at, x - PLATE - 8, middle, open);
            at += 30;
        }
        for (int i = 0; i < Math.min(5, users.size()); i++, at += 30) {
            BoxSigns.small(gc, 6, at, MapSigns.HOUSE, 0, BoxSigns.Look.PLAIN);
            String name = fit(users.get(i), FineSigns.SAID, 62);
            double end = 44 + FineSigns.text(gc, name, 44, at, TEXT, FineSigns.SAID);
            cable(gc, end + 7, at, x - PLATE - 8, middle, MapSigns.GREEN);
        }
        if (rows > 0) {
            MapSigns.arrow(gc, x - PLATE - 2, middle, 1, opened && users.isEmpty() ? open : MapSigns.GREEN);
        }
        Crate.draw(gc, x, y, wide, tall, Crate.NEW, Crate.Look.NEW, false);
        for (int i = 0; i < seen.ports().size(); i++) {
            double plate = middle + (i - (seen.ports().size() - 1) / 2.0) * 22;
            gc.setFill(WELL);
            gc.fillRect(x - PLATE, plate - 9, PLATE, 18);
            gc.setStroke(rows > 0 ? opened ? open : MapSigns.GREEN : FineSigns.DEAD);
            gc.setLineWidth(1.1);
            gc.strokeRect(x - PLATE + 0.5, Math.round(plate - 9) + 0.5, PLATE - 1, 17);
            String port = String.valueOf(seen.ports().get(i));
            FineSigns.text(gc, port, x - PLATE + (PLATE - width(port, FineSigns.SAID)) / 2, plate, rows > 0 ? opened ? open : MapSigns.GREEN : MUTED,
                    FineSigns.SAID);
        }
        double room = wide - Crate.DOOR - 22;
        FineSigns.text(gc, fit(seen.name(), FineSigns.WHO, room), x + 12, y + 22, TEXT, FineSigns.WHO);
        FineSigns.text(gc, fit(BoxWords.program(seen.program()) + " " + seen.version(), FineSigns.SAID, room), x + 12, y + 40, MUTED, FineSigns.SAID);
        if (!seen.with().isEmpty()) {
            FineSigns.text(gc, fit(t("with {0}", seen.with()), FineSigns.SAID, room), x + 12, y + 58, QUIET, FineSigns.SAID);
        }
        double under = y + tall + 18;
        for (int i = Math.min(3, seen.keeps().size()) - 1; i >= 0; i--) {
            FineSigns.hook(gc, x + 18, y + tall + 1, under + i * 21, x + 32, MapSigns.faded(FineSigns.VIOLET, 0.85), 1.3);
        }
        for (String place : seen.keeps().subList(0, Math.min(3, seen.keeps().size()))) {
            BoxSigns.disc(gc, x + 34, under, 14, 14, FineSigns.VIOLET, false);
            FineSigns.text(gc, fit(place, FineSigns.SAID, w - x - 58), x + 56, under, MapSigns.DIM, FineSigns.SAID);
            under += 21;
        }
        for (String secret : seen.secrets().subList(0, Math.min(2, seen.secrets().size()))) {
            Glyph.drawThin(gc, Glyph.Kind.KEY, Math.round(x + 35), Math.round(under - 6), 12, FineSigns.VIOLET);
            FineSigns.text(gc, fit(secret, FineSigns.SAID, w - x - 58 - 40), x + 56, under, MapSigns.DIM, FineSigns.SAID);
            double end = x + 56 + Math.min(width(secret, FineSigns.SAID), w - x - 98) + 8;
            FineSigns.text(gc, ".env", end, under, QUIET, FineSigns.SAID);
            under += 21;
        }
    }

    private static void line(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour) {
        FineSigns.cable(gc, Strand.line(x1, y1, x2, y2), colour, 1.4);
    }

    private static void cable(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour) {
        FineSigns.cable(gc, FineSigns.bend(x1, y1, 118, x2, y2), colour, 1.4);
    }
}
