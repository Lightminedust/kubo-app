package com.kubo.ui;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.HashMap;
import java.util.Map;

/**
 * A small face in pixels, made from a name: the same name always has the same one. Its eyes are open when somebody is there,
 * closed when they are away, and it is grey when nobody may come in under that name.
 */
public final class Face {

    public enum Look { AWAKE, ASLEEP, OFF }

    /** How many pixels of its own a face has each way: a size that is a multiple of it is drawn sharp. */
    public static final int GRID = 8;

    /** One half of a face, from its middle to its side: 1 is always there, 0 never, 2 depends on the name, E is an eye. */
    private static final String[] HALF = {"2220", "1120", "1112", "1E12", "1112", "2112", "1120", "2022"};
    private static final Color[][] COLOURS = {pair("#ff5fa8", "#b58cff"), pair("#b58cff", "#5c8dff"), pair("#5c8dff", "#35e8ff"),
            pair("#35e8ff", "#9ff5e6"), pair("#ff7d9a", "#ffb48a"), pair("#d58cff", "#ff6fb5")};
    private static final Color[] ROOT = pair("#ff2d55", "#ff7d9a");
    private static final Color[] GREY = pair("#3f4050", "#2b2b38");
    private static final Color BACK = Color.web("#07080e");
    /** How long its eyes stay closed when it blinks, in seconds. */
    private static final double BLINK = 0.14;

    private record Drawn(boolean[][] cells, Color[] colours, double beat, double phase) {
    }

    private static final Map<String, Drawn> KNOWN = new HashMap<>();

    private Face() {
    }

    private static Color[] pair(String top, String bottom) {
        return new Color[]{Color.web(top), Color.web(bottom)};
    }

    private static Drawn of(String name) {
        // Only the names on screen are ever asked for; a guard against a search that types thousands of them.
        if (KNOWN.size() > 2_000) {
            KNOWN.clear();
        }
        return KNOWN.computeIfAbsent(name, Face::make);
    }

    private static Drawn make(String name) {
        int hash = 0x811c9dc5;
        for (char letter : name.toCharArray()) {
            hash = (hash ^ letter) * 16_777_619;
        }
        boolean root = name.equals("root");
        boolean[][] cells = new boolean[GRID][GRID / 2];
        int seed = hash;
        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID / 2; x++) {
                char kind = HALF[y].charAt(x);
                boolean on = kind == '1' || kind == 'E';
                if (kind == '2') {
                    seed += 0x6D2B79F5;
                    int mixed = (seed ^ seed >>> 15) * (1 | seed);
                    mixed = mixed + (mixed ^ mixed >>> 7) * (61 | mixed) ^ mixed;
                    on = Integer.toUnsignedLong(mixed ^ mixed >>> 14) / 4_294_967_296.0 > 0.45;
                }
                // Root wears a crown.
                cells[y][x] = root && y == 0 ? x == 0 || x == 2 : root && y == 1 ? x != 3 : on;
            }
        }
        long number = Integer.toUnsignedLong(hash);
        return new Drawn(cells, root ? ROOT : COLOURS[(int) (number % COLOURS.length)], 4.2 + number % 7 * 0.6, number % 97 / 10.0);
    }

    /** The colour of its middle: what goes with it, such as a line under its name. */
    public static Color colour(String name) {
        Color[] its = of(name).colours();
        return its[0].interpolate(its[1], 0.5);
    }

    /** @param t seconds: a face that is awake blinks now and then; negative and it never does */
    public static void draw(GraphicsContext gc, String name, double left, double top, double size, Look look, double t) {
        Drawn its = of(name);
        Color[] colours = look == Look.OFF ? GREY : its.colours();
        double cell = size / GRID;
        double x0 = Math.round(left);
        double y0 = Math.round(top);
        for (int y = 0; y < GRID; y++) {
            Color colour = colours[0].interpolate(colours[1], (y + 0.5) / GRID);
            gc.setFill(look == Look.ASLEEP ? colour.interpolate(BACK, 0.3) : colour);
            for (int x = 0; x < GRID / 2; x++) {
                if (its.cells()[y][x]) {
                    pixel(gc, x0, y0, cell, GRID / 2 - 1 - x, y);
                    pixel(gc, x0, y0, cell, GRID / 2 + x, y);
                }
            }
        }
        boolean open = look == Look.AWAKE && (t < 0 || (t + its.phase()) % its.beat() > BLINK);
        eye(gc, x0 + 2 * cell, y0 + 3 * cell, cell, open);
        eye(gc, x0 + 5 * cell, y0 + 3 * cell, cell, open);
    }

    /** In how many seconds the eyes of a face that is awake close, or open again. */
    public static double next(String name, double t) {
        Drawn its = of(name);
        double at = (t + its.phase()) % its.beat();
        return at <= BLINK ? BLINK - at + 0.01 : its.beat() - at + 0.01;
    }

    private static void pixel(GraphicsContext gc, double x0, double y0, double cell, int x, int y) {
        double left = Math.round(x0 + x * cell);
        double top = Math.round(y0 + y * cell);
        gc.fillRect(left, top, Math.round(x0 + (x + 1) * cell) - left, Math.round(y0 + (y + 1) * cell) - top);
    }

    private static void eye(GraphicsContext gc, double x, double y, double cell, boolean open) {
        gc.setFill(BACK);
        if (!open) {
            gc.fillRect(x, y + Math.round(cell * 0.38), cell, Math.max(1, Math.round(cell * 0.26)));
            return;
        }
        gc.fillRect(x, y, cell, cell);
        gc.setFill(Color.WHITE);
        double pupil = Math.max(2, Math.round(cell / 2));
        double inside = Math.round((cell - pupil) / 2);
        gc.fillRect(x + inside, y + inside, pupil, pupil);
    }

    /** One that stays still, for a window. */
    public static Canvas still(String name, double size, Look look) {
        Canvas canvas = new Canvas(size, size);
        draw(canvas.getGraphicsContext2D(), name, 0, 0, size, look, -1);
        return canvas;
    }
}
