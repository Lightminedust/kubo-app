package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;

/** With nothing but characters: a line is made of dashes, a corner is a plus, an arrow is what a keyboard has for it. */
final class Characters extends Hand {

    /** How wide one is, and how far the next line of them is. */
    static final double CELL = 6;
    private static final double SIZE = CELL / 0.55;
    static final double LINE = 11;

    static Font plain() {
        return FineSigns.plain(SIZE);
    }

    private static Font bold(double size) {
        return FineSigns.bold(size);
    }

    /** In the middle of there. */
    private static void put(Ink ink, String words, double x, double y, Font font) {
        GraphicsContext gc = ink.gc;
        gc.setFont(font);
        gc.setFill(ink.colour);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(words, x, y);
    }

    /** What is dim as a line is read as nothing when it is made of characters. */
    private static Color seen(Color colour) {
        return new Color(colour.getRed(), colour.getGreen(), colour.getBlue(), Math.min(1, colour.getOpacity() * 1.45 + 0.10));
    }

    @Override
    void line(Ink ink, double[] xs, double[] ys, int from, int to, boolean closed) {
        if (ink.glow() || to - from < 2) {
            return;
        }
        if (ink.fine) {
            GraphicsContext gc = ink.gc;
            gc.setStroke(ink.colour);
            gc.setLineWidth(ink.width);
            double[] ax = java.util.Arrays.copyOfRange(xs, from, to);
            double[] ay = java.util.Arrays.copyOfRange(ys, from, to);
            if (closed) {
                gc.strokePolygon(ax, ay, ax.length);
            } else {
                gc.strokePolyline(ax, ay, ax.length);
            }
            return;
        }
        ink.colour = seen(ink.colour);
        int many = to - from + (closed ? 1 : 0);
        double[] ax = new double[many];
        double[] ay = new double[many];
        int kept = 0;
        for (int i = 0; i < many; i++) {
            double x = xs[from + i % (to - from)];
            double y = ys[from + i % (to - from)];
            // Straight on: one piece.
            if (kept > 1 && (same(ax[kept - 1], ax[kept - 2]) && same(x, ax[kept - 1]) || same(ay[kept - 1], ay[kept - 2]) && same(y, ay[kept - 1]))) {
                kept--;
            } else if (kept > 0 && same(x, ax[kept - 1]) && same(y, ay[kept - 1])) {
                continue;
            }
            ax[kept] = x;
            ay[kept++] = y;
        }
        for (int i = 1; i < kept; i++) {
            double wide = Math.abs(ax[i] - ax[i - 1]);
            double tall = Math.abs(ay[i] - ay[i - 1]);
            boolean before = i > 1;
            boolean after = i + 1 < kept;
            if (wide >= 0.5 && tall >= 0.5) {
                slope(ink, ax[i - 1], ay[i - 1], ax[i], ay[i]);
            } else if (tall < 0.5) {
                double left = Math.min(ax[i], ax[i - 1]) + ((ax[i] > ax[i - 1] ? before : after) ? CELL / 2 : 0);
                double right = Math.max(ax[i], ax[i - 1]) - ((ax[i] > ax[i - 1] ? after : before) ? CELL / 2 : 0);
                int count = (int) Math.floor((right - left) / CELL + 0.4);
                if (count > 0) {
                    put(ink, ink.dashed ? "- ".repeat((count + 1) / 2).stripTrailing() : "-".repeat(count), (left + right) / 2, ay[i], plain());
                }
            } else {
                double top = Math.min(ay[i], ay[i - 1]) + ((ay[i] > ay[i - 1] ? before : after) ? LINE / 2 : 0);
                double foot = Math.max(ay[i], ay[i - 1]) - ((ay[i] > ay[i - 1] ? after : before) ? LINE / 2 : 0);
                int count = (int) Math.floor((foot - top) / LINE + 0.4);
                double pitch = count == 0 ? 0 : (foot - top) / count;
                for (int row = 0; row < count; row++) {
                    put(ink, ink.dashed ? ":" : "|", ax[i], top + (row + 0.5) * pitch, plain());
                }
            }
            if (after) {
                put(ink, "+", ax[i], ay[i], plain());
            }
        }
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 0.5;
    }

    private static void slope(Ink ink, double x1, double y1, double x2, double y2) {
        double length = Math.hypot(x2 - x1, y2 - y1);
        double steep = Math.abs((y2 - y1) / (x2 - x1));
        String one = steep < 0.4 ? "-" : steep > 2.6 ? "|" : (y2 - y1) * (x2 - x1) < 0 ? "/" : "\\";
        if (length < 5 && length > 1.5) {
            put(ink, ".", (x1 + x2) / 2, (y1 + y2) / 2 - 3, plain());
            return;
        }
        int count = (int) Math.max(1, Math.round(length / 9));
        for (int i = 0; i < count; i++) {
            double k = (i + 0.5) / count;
            put(ink, one, x1 + (x2 - x1) * k, y1 + (y2 - y1) * k, plain());
        }
    }

    @Override
    void box(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        if (ink.fine) {
            ink.gc.setStroke(ink.colour);
            ink.gc.setLineWidth(ink.width);
            ink.gc.strokeRect(x, y, wide, tall);
            return;
        }
        if (tall < 28) {
            Font font = bold(Math.max(11, Math.min(17, tall * 0.88)));
            put(ink, "[", x + 2.5, y + tall / 2, font);
            put(ink, "]", x + wide - 2.5, y + tall / 2, font);
            return;
        }
        line(ink, new double[]{x + 1, x + wide - 1, x + wide - 1, x + 1}, new double[]{y, y, y + tall, y + tall}, 0, 4, true);
        put(ink, "+", x + 1, y, plain());
    }

    @Override
    void filled(Ink ink, double x, double y, double wide, double tall) {
        ink.gc.fillRect(x, y, wide, tall);
    }

    @Override
    void ring(Ink ink, double x, double y, double wide, double tall) {
        if (ink.glow()) {
            return;
        }
        double middle = x + wide / 2;
        if (ink.fine) {
            ink.gc.setStroke(ink.colour);
            ink.gc.setLineWidth(ink.width);
            ink.gc.strokeOval(x, y, wide, tall);
        } else if (wide <= 7.5) {
            put(ink, "o", middle, y + tall / 2 - 1, bold(11));
        } else if (wide < 24) {
            Font font = bold(Math.min(19, 7 + wide * 0.55));
            put(ink, "(", middle - wide / 2 + 1, y + tall / 2, font);
            put(ink, ")", middle + wide / 2 - 1, y + tall / 2, font);
        } else {
            int count = (int) (Math.PI * (wide + tall) / 2 / 8);
            for (int i = 0; i < count; i++) {
                double angle = i * 2 * Math.PI / count;
                put(ink, ink.dashed && i % 2 == 1 ? " " : "·", middle + wide / 2 * Math.cos(angle), y + tall / 2 + tall / 2 * Math.sin(angle), bold(11));
            }
        }
    }

    @Override
    void disc(Ink ink, double x, double y, double wide, double tall) {
        if (ink.fine || wide > 12) {
            ink.gc.fillOval(x, y, wide, tall);
            return;
        }
        ink.colour = (Color) ink.gc.getFill();
        put(ink, wide < 4.6 ? "·" : "o", x + wide / 2, y + tall / 2 - (wide < 4.6 ? 0 : 1), bold(wide < 4.6 ? 13 : 11));
    }

    @Override
    void shape(Ink ink, Outline outline) {
        if (!ink.fine && outline.points == 3 && outline.parts == 1) {
            for (int tip = 0; tip < 3; tip++) {
                int a = (tip + 1) % 3;
                int b = (tip + 2) % 3;
                boolean across = Math.abs(outline.xs[a] - outline.xs[b]) < 0.01;
                if (across || Math.abs(outline.ys[a] - outline.ys[b]) < 0.01) {
                    boolean first = across ? outline.xs[tip] > outline.xs[a] : outline.ys[tip] > outline.ys[a];
                    ink.colour = (Color) ink.gc.getFill();
                    double x = (outline.xs[0] + outline.xs[1] + outline.xs[2]) / 3;
                    double y = (outline.ys[0] + outline.ys[1] + outline.ys[2]) / 3;
                    put(ink, across ? first ? ">" : "<" : first ? "v" : "^", x, y - (across ? 0.5 : 0), bold(13));
                    return;
                }
            }
        }
        GraphicsContext gc = ink.gc;
        gc.beginPath();
        for (int part = 0; part < outline.parts; part++) {
            gc.moveTo(outline.xs[outline.starts[part]], outline.ys[outline.starts[part]]);
            for (int i = outline.starts[part] + 1; i < outline.end(part); i++) {
                gc.lineTo(outline.xs[i], outline.ys[i]);
            }
            gc.closePath();
        }
        gc.fill();
    }

    @Override
    void pulse(Ink ink, Flow.Along line, double head, Color colour) {
        // From one character to the next, never between two.
        double at = Math.floor(head / CELL) * CELL;
        for (int i = 2; i >= 0; i--) {
            double way = at - i * CELL;
            if (way < 2 || way > line.length() - 2) {
                continue;
            }
            double[] here = line.at(way);
            double[] next = line.at(Math.min(line.length(), way + 2));
            double[] back = line.at(Math.max(0, way - 2));
            boolean across = Math.abs(next[0] - back[0]) >= Math.abs(next[1] - back[1]);
            ink.colour = i == 0 ? colour.interpolate(Color.WHITE, 0.7) : colour.deriveColor(0, 1, 1, i == 1 ? 0.9 : 0.55);
            put(ink, i == 0 ? "o" : across ? "=" : ":", here[0], here[1] - (i == 0 ? 1 : 0), bold(SIZE));
        }
    }
}
