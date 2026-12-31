package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.FullSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.image.PixelFormat;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.ArcType;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The signs of the screens the way the look has them: full, with a face, made of ice, of dots, of characters. Those of {@link FullSigns} are where all come from. */
public final class Signs {

    /** How many dots there are along one side of a sign made of dots. */
    private static final int DOTS = 16;
    private static final Color ROSE = Color.web("#ff9fb4");
    private static final Map<String, byte[]> GRIDS = new HashMap<>();
    /** The signs drawn by hand, in dots and in characters; one that is not among them is worked out from its shape. */
    private static final Map<String, List<String>> DRAWN = read("dots");
    private static final Map<String, List<String>> WRITTEN = read("letters");

    /** Where a face goes on a sign, and how large it is; with less than nothing first, what is filled for it: its middle and how far that goes. */
    private static final Map<String, double[][]> FACES = Map.ofEntries(
            Map.entry("files", new double[][]{{12, 14.4, 1.2}}),
            Map.entry("network", new double[][]{{12, 5.6, 0.72}, {5.4, 18, 0.72}, {18.6, 18, 0.72}}),
            Map.entry("users", new double[][]{{9, 8.1, 0.85}}),
            Map.entry("keys", new double[][]{{-1, 7.4, 12, 2.3}, {7.4, 11.9, 1}}),
            Map.entry("services", new double[][]{{-1, 12, 12, 3.4}, {12, 11.9, 1.1}}),
            Map.entry("apps", new double[][]{{-1, 12.4, 15, 3.9}, {12, 14.7, 1.2}}),
            Map.entry("docker", new double[][]{{7.1, 16.7, 0.85}, {16.9, 16.7, 0.85}, {12, 7, 0.85}}),
            Map.entry("databases", new double[][]{{12, 13.2, 0.9}}),
            Map.entry("servers", new double[][]{{6.2, 13.6, 0.85}, {17.8, 13.6, 0.85}}),
            Map.entry("server", new double[][]{{9.4, 16.4, 0.85}, {9.4, 7.4, 0.85}}),
            Map.entry("local", new double[][]{{12, 9.7, 1.1}}));

    private Signs() {
    }

    /** A file of signs: the name of each after "==", then its lines. */
    private static Map<String, List<String>> read(String file) {
        Map<String, List<String>> all = new HashMap<>();
        try (InputStream its = Signs.class.getResourceAsStream("/com/kubo/ui/look/" + file + ".txt")) {
            List<String> now = new ArrayList<>();
            for (String line : new String(its.readAllBytes(), StandardCharsets.UTF_8).split("\\R")) {
                if (line.startsWith("== ")) {
                    now = new ArrayList<>();
                    all.put(line.substring(3).strip(), now);
                } else {
                    now.add(line);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return all;
    }

    private static Glyph.Kind kind(String name) {
        return name.equals("look") ? Glyph.Kind.PICTURE : name.equals("todo") ? Glyph.Kind.CHECK : ScreenSigns.of(name).kind();
    }

    /** The colour a sign has in this look. */
    public static Color ink(Style style, String name) {
        return !style.coloured() ? style.text() : style.frame() != Frame.PANE ? FullSigns.ink(name) : name.equals("look") ? MapSigns.MAGENTA : ScreenSigns.of(name).ink();
    }

    /** Next to the name it goes with, as large as its letters. Gives back how wide it is. */
    public static double beside(Brush gc, Style style, String name, double left, double y, Color colour) {
        double side = 13;
        if (style.frame() == Frame.PANE) {
            Glyph.drawThin(gc, kind(name), Math.round(left), Math.round(y - side / 2), side, colour);
        } else {
            FullSigns.draw(gc, name, Math.round(left) + side / 2, Math.round(y - side / 2) + side / 2, side, colour, colour.deriveColor(0, 1, 1, 0.6));
        }
        return side;
    }

    /** @param x its middle, and {@code y} too; {@code much} how much of it is seen, from 0 to 1 */
    public static void draw(Brush gc, Style style, String name, double x, double y, double size, double much) {
        double before = gc.getGlobalAlpha();
        gc.setGlobalAlpha(before * much);
        boolean coloured = style.coloured();
        Color own = coloured ? FullSigns.ink(name) : style.text();
        switch (style.frame()) {
            case PANE -> Glyph.draw(gc, kind(name), Math.round(x - size / 2), Math.round(y - size / 2), size, ink(style, name), Math.max(1.2, size / 28));
            case GLASS -> {
                if (coloured) {
                    FullSigns.coloured(gc, name, x, y, size * 1.06, 1);
                } else {
                    FullSigns.draw(gc, name, x, y, size, style.text(), style.text().deriveColor(0, 1, 1, 0.52));
                }
            }
            case STICKER -> {
                double its = size;
                Color front = style.text();
                if (coloured) {
                    double side = Math.round(size * 1.06);
                    gc.setFill(own.interpolate(Color.WHITE, 0.24));
                    gc.fillRect(Math.round(x - side / 2), Math.round(y - side / 2), side, side);
                    its = side * 0.66;
                    front = Color.WHITE;
                }
                Color ink = coloured ? own.interpolate(Color.BLACK, 0.55) : style.pane();
                if (name.equals("tasks")) {
                    clock(gc, x, y, its, front, coloured ? own.interpolate(Color.WHITE, 0.24) : style.pane(), ink);
                } else {
                    FullSigns.draw(gc, name, x, y, its, front, front.deriveColor(0, 1, 1, 0.56));
                    faces(gc, name, x, y, its, front, ink);
                }
            }
            case SNOW -> {
                if (coloured) {
                    FullSigns.coloured(gc, name, x, y, size * 1.06, 1);
                    double side = Math.round(size * 1.06);
                    Dress.snow(gc, x - side / 2, x + side / 2, y - side / 2);
                } else {
                    Color cold = style.ink().interpolate(Color.web("#b8ccff"), 0.55);
                    FullSigns.draw(gc, name, x, y, size, Dress.ice(Color.WHITE, cold), Dress.ice(cold.interpolate(style.pane(), 0.25), cold.interpolate(style.pane(), 0.55)));
                }
            }
            case ROUNDED -> {
                if (coloured) {
                    double side = Math.round(size * 1.06);
                    plate(gc, style, name, x - side / 2, y - side / 2, side, false, 1);
                } else {
                    FullSigns.draw(gc, name, x, y, size, style.text(), style.text().deriveColor(0, 1, 1, 0.58));
                }
            }
            case CUT, HAUNTED -> {
                Color front = coloured ? own.interpolate(style.text(), 0.42) : style.text();
                FullSigns.draw(gc, name, x, y, size, front, front.deriveColor(0, 1, 1, 0.52));
                if (style.frame() == Frame.HAUNTED) {
                    eyes(gc, name, x, y, size, front, 0, style.accent());
                }
            }
            case SHELL -> stripes(gc, name, x, y, size, coloured ? own.interpolate(Color.WHITE, 0.34) : style.text());
            case LETTERS -> characters(gc, style, name, x, y, size, coloured ? own.interpolate(Color.WHITE, 0.34) : style.text());
            case DOTS -> {
                double dot = Math.max(1, Math.round(size / DOTS));
                if (coloured) {
                    double side = Math.round(size * 1.08 / Dress.DOT) * Dress.DOT;
                    Dress.pane(gc, style.edged(own.interpolate(Color.WHITE, 0.42)), own, Math.round(x - side / 2), Math.round(y - side / 2), side, side);
                    dot = Math.max(1, Math.floor(side * 0.74 / DOTS));
                }
                dots(gc, name, x, y, dot, coloured ? Color.WHITE : style.text(), coloured ? own.interpolate(Color.WHITE, 0.62) : style.ink().interpolate(style.text(), 0.45),
                        coloured ? own.interpolate(Color.WHITE, 0.42) : style.ink().interpolate(style.pane(), 0.28));
            }
        }
        gc.setGlobalAlpha(before);
    }

    /**
     * A screen on its square.
     *
     * @param side  how large that is, from the corner of the canvas
     * @param on    whether it is the one that is shown, or pointed at
     * @param times how many times as large as it will stand
     */
    public static void page(Brush gc, Style style, String name, double side, boolean on, double times) {
        double middle = side / 2;
        double thin = times;
        if (style.frame() == Frame.PANE) {
            // The box the sign of a screen stands in, on top of its window.
            Color its = ink(style, name);
            gc.setFill(MapSigns.faded(its, on ? 0.34 : 0.10));
            gc.fillRect(0, 0, side, side);
            gc.setStroke(MapSigns.faded(its, on ? 1 : 0.62));
            gc.setLineWidth(thin);
            gc.strokeRect(thin / 2, thin / 2, side - thin, side - thin);
            Glyph.draw(gc, kind(name), side * 0.25, side * 0.25, side * 0.5, on ? Color.WHITE : its, 1.3 * times);
            return;
        }
        if (style.frame() == Frame.ROUNDED) {
            plate(gc, style, name, 0, 0, side, on, times);
            return;
        }
        if (style.frame() == Frame.CUT || style.frame() == Frame.HAUNTED) {
            own(gc, style, name, side, on, times);
            return;
        }
        if (style.coloured()) {
            boolean marks = style.frame() == Frame.SHELL || style.frame() == Frame.LETTERS;
            draw(gc, style, name, middle, middle, marks ? side * 0.86 : side * 0.90, 1);
            return;
        }
        Color sign = on ? style.on() : style.text();
        Style its = on ? style.written(sign) : style;
        switch (style.frame()) {
            case STICKER -> {
                double top = Math.round(side * head(style));
                gc.setFill(on ? style.text() : style.pane());
                gc.fillRect(0, top, side, side - top);
                gc.setStroke(on ? style.text() : style.text().deriveColor(0, 1, 1, 0.34));
                double line = 1.5 * times;
                gc.setLineWidth(line);
                gc.strokeRect(line / 2, top + line / 2, side - line, side - top - line);
                if (on) {
                    Dress.ears(gc, side * 0.06, side * 0.94, top + 1, side * 0.28, side * 0.16, style.text());
                }
                draw(gc, on ? style.turned() : style, name, middle, top + (side - top) / 2, side * (times > 1 ? 0.54 : 0.63), 1);
            }
            case SHELL -> {
                if (on) {
                    gc.setFill(style.ink());
                    gc.fillRect(0, 0, side, side);
                }
                draw(gc, its, name, middle, middle, side * 0.74, 1);
            }
            case LETTERS -> {
                if (on) {
                    gc.setFill(style.ink());
                    gc.fillRect(0, side * 0.08, side, side * 0.84);
                }
                draw(gc, its, name, middle, middle, side * 0.70, 1);
            }
            case DOTS -> {
                Style framed = style.edged(on ? style.text() : style.edge().interpolate(style.pane(), 0.45));
                gc.save();
                // The dots of its frame are as many times as large.
                gc.scale(times, times);
                Dress.pane(gc, framed, on ? style.ink() : style.pane(), 0, 0, side / times, side / times);
                gc.restore();
                draw(gc, its, name, middle, middle, side * 0.6, 1);
            }
            default -> {
                gc.setFill(on ? style.ink() : style.text().deriveColor(0, 1, 1, 0.11));
                gc.fillRect(0, 0, side, side);
                if (on || style.frame() == Frame.GLASS) {
                    FullSigns.draw(gc, name, middle, middle, side * 0.58, sign, sign.deriveColor(0, 1, 1, 0.6));
                } else {
                    draw(gc, style, name, middle, middle, side * 0.58, 1);
                }
            }
        }
    }

    /** On a plate of glass or of its own colour, lit from above. */
    private static void plate(Brush gc, Style style, String name, double x, double y, double side, boolean on, double times) {
        double r = side * 0.46;
        Color own = style.coloured() ? bright(name) : on ? style.ink() : null;
        if (own == null) {
            gc.setFill(Dress.ice(Color.gray(1, 0.24), Color.gray(1, 0.12)));
        } else {
            gc.setFill(Dress.ice(own.interpolate(Color.WHITE, on ? 0.40 : 0.20), own.interpolate(Color.BLACK, on ? 0.04 : 0.20)));
        }
        gc.fillRoundRect(x, y, side, side, r, r);
        gc.setStroke(Dress.ice(Color.gray(1, on ? 0.60 : 0.38), Color.gray(1, 0.06)));
        gc.setLineWidth(times);
        gc.strokeRoundRect(x + times / 2, y + times / 2, side - times, side - times, r - times, r - times);
        Color front = own != null && !style.coloured() ? style.on() : Color.WHITE;
        FullSigns.draw(gc, name, x + side / 2, y + side / 2, side * 0.60, front, front.deriveColor(0, 1, 1, 0.62));
    }

    /** The colour of a plate: those of the signs, stronger. */
    private static Color bright(String name) {
        Color its = FullSigns.ink(name);
        return its.getSaturation() < 0.3 ? its : its.deriveColor(0, 1.12, 1.10, 1);
    }

    /** In two squares, one in the other, as the logo of Gemmie is; or on what is left of a plate that somebody scratched around. */
    private static void own(Brush gc, Style style, String name, double side, boolean on, double times) {
        Color own = style.coloured() ? FullSigns.ink(name) : null;
        Color front = own != null && !on ? own.interpolate(style.text(), 0.42) : style.text();
        if (style.frame() == Frame.CUT) {
            double in = Math.round(3 * times);
            gc.setStroke(on ? style.accent() : style.text().deriveColor(0, 1, 1, 0.40));
            gc.setLineWidth(times);
            gc.strokeRect(times / 2, times / 2, side - times, side - times);
            gc.setFill(on ? style.accent() : style.ground().interpolate(style.text(), 0.085));
            gc.fillRect(in, in, side - 2 * in, side - 2 * in);
            FullSigns.draw(gc, name, side / 2, side / 2, side * 0.56, on ? on(style) : front, (on ? on(style) : front).deriveColor(0, 1, 1, 0.55));
            return;
        }
        double in = 2.5 * times;
        gc.setFill(on ? new LinearGradient(0, 0, 0, side, false, CycleMethod.NO_CYCLE, new Stop(0, style.accent()), new Stop(1, style.accent().interpolate(style.ground(), 0.45)))
                : Dress.ice(style.text().deriveColor(0, 1, 1, 0.10), style.text().deriveColor(0, 1, 1, 0.05)));
        gc.fillRect(in, in, side - 2 * in, side - 2 * in);
        gc.save();
        gc.scale(times, times);
        double large = side / times;
        Scratched.frame(gc, 2.5, 2.5, large - 5, large - 5, style.text().deriveColor(0, 1, 1, on ? 0.85 : 0.38), 4);
        gc.restore();
        Color its = on ? on(style) : front;
        FullSigns.draw(gc, name, side / 2, side / 2, side * 0.60, its, its.deriveColor(0, 1, 1, 0.52));
        eyes(gc, name, side / 2, side / 2, side * 0.60, its, on ? 1 : 0, style.accent());
    }

    /** What stands on what is open or pointed at. */
    private static Color on(Style style) {
        return Looks.light(style.accent()) ? Color.web("#141418") : style.text();
    }

    /** How far down the square of a sign begins, for a side of 1: what pricks up its ears needs room for them. */
    public static double head(Style style) {
        return style.frame() == Frame.STICKER && !style.coloured() ? 0.17 : 0;
    }

    // With an eye

    /** @param open whether they are, from 0 to 1 */
    private static void eyes(Brush gc, String name, double x, double y, double size, Color front, double open, Color iris) {
        double[][] all = FACES.get(name);
        if (all == null || size < 20) {
            return;
        }
        double k = size / 24;
        for (double[] one : all) {
            if (one[0] < 0) {
                gc.setFill(front);
                double r = one[3] * k;
                gc.fillOval(x + (one[1] - 12) * k - r, y + (one[2] - 12) * k - r, 2 * r, 2 * r);
            } else {
                Eye.draw(gc, x + (one[0] - 12) * k, y + (one[1] - 12) * k, one[2] * 3.5 * k, open, 0, 0.2, iris.interpolate(Color.BLACK, 0.12), Color.web("#121414"));
            }
        }
    }

    // With a face

    private static void faces(Brush gc, String name, double x, double y, double size, Color front, Color ink) {
        double[][] all = FACES.get(name);
        if (all == null || size < 30) {
            return;
        }
        double k = size / 24;
        gc.save();
        gc.translate(x - size / 2, y - size / 2);
        gc.scale(k, k);
        for (double[] one : all) {
            if (one[0] < 0) {
                gc.setFill(front);
                gc.fillOval(one[1] - one[3], one[2] - one[3], 2 * one[3], 2 * one[3]);
            } else {
                face(gc, one[0], one[1], one[2], ink);
            }
        }
        gc.restore();
    }

    /** An alarm clock: with the hands of the full sign there is no room for a face. */
    private static void clock(Brush gc, double x, double y, double size, Color front, Color behind, Color ink) {
        gc.save();
        gc.translate(x - size / 2, y - size / 2);
        gc.scale(size / 24, size / 24);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setFill(front);
        gc.fillOval(1.9, 1.7, 6.8, 6.8);
        gc.fillOval(15.3, 1.7, 6.8, 6.8);
        gc.setStroke(front);
        gc.setLineWidth(2.4);
        gc.strokeLine(6.8, 19.6, 4.9, 21.9);
        gc.strokeLine(17.2, 19.6, 19.1, 21.9);
        gc.setFill(behind);
        gc.fillOval(12 - 9.9, 12.7 - 9.9, 19.8, 19.8);
        gc.setFill(front);
        gc.fillOval(12 - 8.7, 12.7 - 8.7, 17.4, 17.4);
        gc.setStroke(ink);
        gc.setLineWidth(1.2);
        for (int i = 0; i < 4; i++) {
            double cos = Math.cos(i * Math.PI / 2);
            double sin = Math.sin(i * Math.PI / 2);
            gc.strokeLine(12 + 6.2 * cos, 12.7 + 6.2 * sin, 12 + 7.2 * cos, 12.7 + 7.2 * sin);
        }
        if (size >= 30) {
            face(gc, 12, 12.7, 1.15, ink);
        }
        gc.setLineCap(StrokeLineCap.SQUARE);
        gc.restore();
    }

    /** Two eyes, a mouth and red cheeks. */
    public static void face(Brush gc, double x, double y, double s, Color ink) {
        gc.setFill(ROSE.deriveColor(0, 1.1, 1, 0.9));
        gc.fillOval(x - 4.4 * s, y + 0.55 * s, 1.7 * s, 1.0 * s);
        gc.fillOval(x + 2.7 * s, y + 0.55 * s, 1.7 * s, 1.0 * s);
        gc.setFill(ink);
        gc.fillOval(x - 2.75 * s, y - 1.25 * s, 1.35 * s, 1.75 * s);
        gc.fillOval(x + 1.40 * s, y - 1.25 * s, 1.35 * s, 1.75 * s);
        gc.setStroke(ink);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineWidth(0.42 * s);
        gc.strokeArc(x - 1.1 * s, y + 0.15 * s, 1.1 * s, 1.1 * s, 180, 180, ArcType.OPEN);
        gc.strokeArc(x, y + 0.15 * s, 1.1 * s, 1.1 * s, 180, 180, ArcType.OPEN);
        gc.setLineCap(StrokeLineCap.SQUARE);
    }

    // In dots

    /** A sign cut into so many squares each way: 0 where there is nothing, 1 in front, 2 behind, 3 in front and in the shade. */
    private static byte[] grid(String name, int many) {
        return GRIDS.computeIfAbsent(name + " " + many, key -> {
            List<String> drawn = DRAWN.get(name);
            return many == DOTS && drawn != null ? drawn(drawn) : cut(name, many);
        });
    }

    private static byte[] drawn(List<String> lines) {
        byte[] all = new byte[DOTS * DOTS];
        // In the middle of the square, however many of its lines are empty.
        int first = 0;
        int last = 0;
        for (int row = 0; row < lines.size(); row++) {
            if (!lines.get(row).replace(".", "").isEmpty()) {
                last = row;
            }
        }
        int down = (DOTS - 1 - last - first) / 2;
        for (int row = 0; row <= last; row++) {
            for (int i = 0; i < Math.min(DOTS, lines.get(row).length()); i++) {
                all[(row + down) * DOTS + i] = (byte) Math.max(0, ".#o+".indexOf(lines.get(row).charAt(i)));
            }
        }
        return all;
    }

    private static byte[] cut(String name, int many) {
        int fine = many > 40 ? 2 : 5;
        int side = many * fine;
        Canvas canvas = new Canvas(side, side);
        FullSigns.draw(Brush.of(canvas), name, side / 2.0, side / 2.0, side, Color.RED, Color.BLUE);
        SnapshotParameters how = new SnapshotParameters();
        how.setFill(Color.BLACK);
        int[] dots = new int[side * side];
        canvas.snapshot(how, new WritableImage(side, side)).getPixelReader().getPixels(0, 0, side, side, PixelFormat.getIntArgbInstance(), dots, 0, side);
        byte[] all = new byte[many * many];
        for (int at = 0; at < all.length; at++) {
            int front = 0;
            int behind = 0;
            for (int i = 0; i < fine * fine; i++) {
                int one = dots[(at / many * fine + i / fine) * side + at % many * fine + i % fine];
                front += one >> 16 & 0xff;
                behind += one & 0xff;
            }
            int half = fine * fine * 117;
            all[at] = (byte) (front > half ? 1 : front + behind > half ? 2 : 0);
        }
        return all;
    }

    /** In large dots, those at its foot in the shade. */
    private static void dots(Brush gc, String name, double x, double y, double dot, Color front, Color shade, Color behind) {
        byte[] all = grid(name, DOTS);
        double left = Math.round(x - DOTS * dot / 2);
        double top = Math.round(y - DOTS * dot / 2);
        for (int at = 0; at < all.length; at++) {
            if (all[at] != 0) {
                gc.setFill(all[at] == 2 ? behind : all[at] == 3 ? shade : front);
                gc.fillRect(left + at % DOTS * dot, top + at / DOTS * dot, dot, dot);
            }
        }
    }

    /** In lines, as the screen of a terminal draws. */
    private static void stripes(Brush gc, String name, double x, double y, double size, Color colour) {
        int many = (int) Math.round(size);
        byte[] all = grid(name, many);
        double left = Math.round(x - many / 2.0);
        double top = Math.round(y - many / 2.0);
        for (int row = 0; row + 2 < many; row += 4) {
            int from = 0;
            for (int i = 1; i <= many; i++) {
                int before = all[(row + 1) * many + i - 1];
                if (i == many || all[(row + 1) * many + i] != before) {
                    if (before != 0) {
                        gc.setFill(before == 1 ? colour : colour.deriveColor(0, 1, 1, 0.45));
                        gc.fillRect(left + from, top + row, i - from, 3);
                    }
                    from = i;
                }
            }
        }
    }

    // In characters

    private static void characters(Brush gc, Style style, String name, double x, double y, double size, Color colour) {
        List<String> its = WRITTEN.getOrDefault(name, List.of("[" + name + "]"));
        int longest = its.stream().mapToInt(String::length).max().orElse(1);
        int first = its.stream().filter(one -> !one.isBlank()).mapToInt(one -> one.length() - one.stripLeading().length()).min().orElse(0);
        Font font = style.bold(Math.min(size / its.size() * 1.06, size * 1.42 / (longest - first) / 0.55));
        double line = font.getSize() * 1.02;
        double cell = Flow.width("MMMMMMMMMM", font) / 10;
        for (int i = 0; i < its.size(); i++) {
            FineSigns.text(gc, its.get(i), x - (longest + first) * cell / 2, y + (i - (its.size() - 1) / 2.0) * line, colour, font);
        }
    }
}
