package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.look.Style.Frame;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.text.Font;

import java.util.Arrays;

/** What time it is, written large the way the look writes: in its letters, in dots, in the lines of a screen, in characters. */
public final class BigClock {

    /** The figures in squares, three wide and five tall, and what stands between the hours and the minutes. */
    private static final String[] FIGURES = {"111101101101111", "110010010010111", "111001111100111", "111001111001111", "101101111001001", "111100111001111", "111100111101111",
            "111001001001001", "111101111101111", "111101111001111"};
    private static final int WIDE = 3;
    private static final int TALL = 5;
    /** How many dots a square has along its side. */
    private static final int FINE = 4;

    private BigClock() {
    }

    /** @param tall how large the figures are, from their head to their foot */
    public static void draw(Brush gc, Style style, String time, double x, double y, double tall) {
        switch (style.frame()) {
            case DOTS -> dots(gc, style, time, x, y, tall);
            case SHELL -> stripes(gc, style, time, x, y, tall);
            case LETTERS -> characters(gc, style, time, x, y, tall);
            case CUT -> printed(gc, style, time, x, y, tall);
            case HAUNTED -> typed(gc, style, time, x, y, tall);
            default -> letters(gc, style, time, x, y, tall);
        }
    }

    // In letters

    /** In tall letters; what stands between the hours and the minutes is as red as the slash. */
    private static void printed(Brush gc, Style style, String time, double x, double y, double tall) {
        Font tallOnes = Letters.tall(tall * 1.43);
        Font font = tallOnes == null ? style.bold(tall * 1.4) : tallOnes;
        int at = time.indexOf(':');
        String[] parts = {time.substring(0, at), ":", time.substring(at + 1)};
        double gap = tall * 0.05;
        double left = x - (Flow.width(parts[0], font) + Flow.width(parts[1], font) + Flow.width(parts[2], font) + 2 * gap) / 2;
        gc.setFont(font);
        for (int i = 0; i < 3; i++) {
            gc.setFill(i == 1 ? style.accent() : style.text());
            gc.fillText(parts[i], left, y + tall * 0.05);
            left += Flow.width(parts[i], font) + gap;
        }
    }

    /** Typed, on a page that was typed on before. */
    private static void typed(Brush gc, Style style, String time, double x, double y, double tall) {
        Font font = style.plain(tall * 1.40);
        double left = x - Flow.width(time, font) / 2;
        gc.setFont(font);
        for (double[] one : new double[][]{{-5, 2.5, 0.13}, {4, -2, 0.17}}) {
            gc.setFill(style.text().deriveColor(0, 1, 1, one[2]));
            gc.fillText(time, left + one[0], y + one[1] + tall * 0.09);
        }
        gc.setFill(style.text());
        gc.fillText(time, left, y + tall * 0.09);
    }

    private static void letters(Brush gc, Style style, String time, double x, double y, double tall) {
        boolean round = style.letters() == Letters.ROUND;
        Font font = style.bold(tall * (round || style.frame() == Frame.ROUNDED ? 1.36 : 1.56));
        double left = x - Flow.width(time, font) / 2;
        Paint paint = style.frame() == Frame.SNOW ? Dress.ice(Color.WHITE, style.ink().interpolate(Color.web("#b8ccff"), 0.62)) : style.text();
        gc.setFont(font);
        gc.setFill(paint);
        if (!round) {
            gc.fillText(time, left, y);
            return;
        }
        // They have no bold: written several times around their place.
        double thick = tall * 0.024;
        for (int i = 0; i < 12; i++) {
            double at = i * Math.PI / 6;
            gc.fillText(time, left + thick * Math.cos(at), y + thick * Math.sin(at));
        }
    }

    // In squares

    private static boolean on(char figure, int column, int row) {
        return column >= 0 && column < WIDE && row >= 0 && row < TALL && FIGURES[figure - '0'].charAt(row * WIDE + column) == '1';
    }

    /** How many squares wide it is, with one between two figures and what is between the hours and the minutes. */
    private static int across(String time) {
        return time.chars().map(one -> one == ':' ? 1 : WIDE).sum() + time.length() - 1;
    }

    /** In dots: a figure loses the one of each of its corners, and its foot is in the shade. */
    private static void dots(Brush gc, Style style, String time, double x, double y, double tall) {
        double dot = Math.max(2, Math.round(tall / (TALL * FINE)));
        double cell = dot * FINE;
        double left = Math.round(x - across(time) * cell / 2);
        double top = Math.round(y - TALL * cell / 2);
        Color shade = style.ink().interpolate(style.text(), 0.45);
        for (char one : time.toCharArray()) {
            if (one == ':') {
                for (int row : new int[]{1, 3}) {
                    gc.setFill(style.text());
                    gc.fillRect(left, top + row * cell, cell, cell - dot);
                    gc.setFill(shade);
                    gc.fillRect(left, top + (row + 1) * cell - dot, cell, dot);
                }
                left += 2 * cell;
                continue;
            }
            for (int row = 0; row < TALL * FINE; row++) {
                for (int column = 0; column < WIDE * FINE; column++) {
                    if (dot(one, column, row)) {
                        gc.setFill(dot(one, column, row + 1) ? style.text() : shade);
                        gc.fillRect(left + column * dot, top + row * dot, dot, dot);
                    }
                }
            }
            left += (WIDE + 1) * cell;
        }
    }

    private static boolean dot(char figure, int column, int row) {
        if (column < 0 || row < 0 || !on(figure, column / FINE, row / FINE)) {
            return false;
        }
        int inX = column % FINE;
        int inY = row % FINE;
        int nextX = inX == 0 ? -1 : inX == FINE - 1 ? 1 : 0;
        int nextY = inY == 0 ? -1 : inY == FINE - 1 ? 1 : 0;
        return nextX == 0 || nextY == 0 || on(figure, column / FINE + nextX, row / FINE) || on(figure, column / FINE, row / FINE + nextY);
    }

    /** In lines, as the signs of a terminal are. */
    private static void stripes(Brush gc, Style style, String time, double x, double y, double tall) {
        double cell = Math.max(4, Math.round(tall / TALL / 4) * 4);
        double left = Math.round(x - across(time) * cell / 2);
        double top = Math.round(y - TALL * cell / 2);
        gc.setFill(style.text());
        for (char one : time.toCharArray()) {
            boolean between = one == ':';
            for (int row = 0; row < TALL; row++) {
                int from = -1;
                for (int column = 0; column <= WIDE; column++) {
                    boolean there = between ? column == 0 && (row == 1 || row == 3) : on(one, column, row);
                    if (there && from < 0) {
                        from = column;
                    } else if (!there && from >= 0) {
                        for (double line = 0; line < cell; line += 4) {
                            gc.fillRect(left + from * cell, top + row * cell + line, (column - from) * cell, 3);
                        }
                        from = -1;
                    }
                }
            }
            left += ((between ? 1 : WIDE) + 1) * cell;
        }
    }

    /** Each square is two characters wide. */
    private static void characters(Brush gc, Style style, String time, double x, double y, double tall) {
        double line = tall / TALL;
        Font font = style.bold(line / 1.02);
        double cell = 2 * Flow.width("MMMMMMMMMM", font) / 10;
        double left = x - across(time) * cell / 2;
        for (int row = 0; row < TALL; row++) {
            StringBuilder all = new StringBuilder();
            for (char one : time.toCharArray()) {
                char[] its = new char[2 * (one == ':' ? 1 : WIDE)];
                Arrays.fill(its, ' ');
                for (int i = 0; i < its.length; i++) {
                    if (one == ':' ? row == 1 || row == 3 : on(one, i / 2, row)) {
                        its[i] = '#';
                    }
                }
                all.append(its).append("  ");
            }
            FineSigns.text(gc, all.toString().stripTrailing(), left, y + (row - (TALL - 1) / 2.0) * line, style.text(), font);
        }
    }
}
