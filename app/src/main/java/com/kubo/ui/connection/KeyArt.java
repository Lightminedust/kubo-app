package com.kubo.ui.connection;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.Base64;

/**
 * The picture OpenSSH draws of a key, the one a console shows when the key is made and {@code ssh-keygen -lv} shows again: two
 * keys that differ by one sign have pictures that do not look alike.
 */
final class KeyArt {

    static final int WIDE = 17;
    static final int TALL = 9;
    private static final String SIGNS = " .o+=*BOX@%&#/^SE";
    private static final int START = SIGNS.length() - 2;
    private static final int END = SIGNS.length() - 1;

    private KeyArt() {
    }

    /** Which sign stands in each place, by line then by column; null for what is no SHA256 fingerprint. */
    static int[][] of(String fingerprint) {
        byte[] print;
        try {
            print = fingerprint.startsWith("SHA256:") ? Base64.getDecoder().decode(fingerprint.substring(7)) : null;
        } catch (IllegalArgumentException broken) {
            print = null;
        }
        if (print == null || print.length != 32) {
            return null;
        }
        int[][] field = new int[TALL][WIDE];
        int x = WIDE / 2;
        int y = TALL / 2;
        for (byte one : print) {
            int rest = one;
            for (int step = 0; step < 4; step++, rest >>= 2) {
                x = Math.max(0, Math.min(WIDE - 1, x + ((rest & 1) == 1 ? 1 : -1)));
                y = Math.max(0, Math.min(TALL - 1, y + ((rest & 2) == 2 ? 1 : -1)));
                if (field[y][x] < START - 1) {
                    field[y][x]++;
                }
            }
        }
        field[TALL / 2][WIDE / 2] = START;
        field[y][x] = END;
        return field;
    }

    /** The same signs as the console, in lines. */
    static String[] lines(String fingerprint) {
        int[][] field = of(fingerprint);
        if (field == null) {
            return new String[0];
        }
        String[] lines = new String[TALL];
        for (int y = 0; y < TALL; y++) {
            StringBuilder line = new StringBuilder();
            for (int sign : field[y]) {
                line.append(SIGNS.charAt(sign));
            }
            lines[y] = line.toString();
        }
        return lines;
    }

    /** The picture in its frame, with the signs of the console on tiles that light as they were crossed. */
    static Canvas picture(String fingerprint, Color colour, double cell) {
        double tall = cell * 1.25;
        Canvas canvas = new Canvas(WIDE * cell + 18, TALL * tall + 18);
        GraphicsContext gc = canvas.getGraphicsContext2D();
        FineSigns.box(gc, 0, 0, canvas.getWidth(), canvas.getHeight(), colour, 0.05, MapSigns.faded(colour, 0.8), 1.2);
        gc.setTextBaseline(VPos.CENTER);
        int[][] field = of(fingerprint);
        for (int y = 0; field != null && y < TALL; y++) {
            for (int x = 0; x < WIDE; x++) {
                int sign = field[y][x];
                double left = 9 + x * cell;
                double top = 9 + y * tall;
                boolean edge = sign >= START;
                if (sign == 0) {
                    gc.setFill(MapSigns.faded(colour, 0.1));
                    gc.fillRect(left + cell / 2 - 0.75, top + tall / 2 - 0.75, 1.5, 1.5);
                    continue;
                }
                gc.setFill(MapSigns.faded(edge ? Color.WHITE : colour, edge ? 0.2 : Math.min(0.55, 0.1 + sign * 0.07)));
                gc.fillRect(left + 0.5, top + 0.5, cell - 1, tall - 1);
                String said = String.valueOf(SIGNS.charAt(sign));
                FineSigns.text(gc, said, left + (cell - Flow.width(said, FineSigns.STRONG)) / 2, top + tall / 2, edge ? Color.WHITE : colour,
                        FineSigns.STRONG);
            }
        }
        return canvas;
    }
}
