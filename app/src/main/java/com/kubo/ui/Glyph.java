package com.kubo.ui;

import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;

import javafx.scene.canvas.Canvas;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

/**
 * Kubo's small drawn signs, in the line style of the boards: a key, a shield, a globe, a clock, a lock. Drawn,
 * not typed, so they look the same on every system and take any colour.
 */
public final class Glyph {

    /** Every sign Kubo draws. */
    public enum Kind {
        KEY, USER, SHIELD, SHIELD_CHECK, GLOBE, CLOCK, LOCK, CHECK, CROSS, TERMINAL, PORT, PULSE, WRENCH, LINK,
        TRASH, PLUS, PACKAGE, FOLDER, FILE, PEOPLE, BOX, LOG, EYE, ARROWS, SERVER, LAPTOP, RESTART, DOWNLOAD,
        BRANCH, COMMIT, MAIL, POWER, DATABASE, WINDOW, CRATES, LINKED,
        TILES, PICTURE
    }

    private Glyph() {
    }

    /** A sign alone, on its own canvas. */
    public static Canvas of(Kind kind, double size, Color colour) {
        return Worn.still(new Canvas(size, size), gc -> draw(gc, kind, 0, 0, size, colour));
    }

    /** A sign in a rounded square tinted with its colour: the badge cards and tiles open with. */
    public static Canvas badge(Kind kind, double size, Color colour) {
        return Worn.still(new Canvas(size, size), gc -> {
            gc.setFill(colour.deriveColor(0, 1, 1, 0.13));
            gc.fillRoundRect(0, 0, size, size, size * 0.3, size * 0.3);
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.55));
            gc.setLineWidth(1);
            gc.strokeRoundRect(0.5, 0.5, size - 1, size - 1, size * 0.3, size * 0.3);
            double inner = size * 0.56;
            draw(gc, kind, (size - inner) / 2, (size - inner) / 2, inner, colour);
        });
    }

    /** Draws a sign in the square at x, y of this size. */
    public static void draw(Brush gc, Kind kind, double x, double y, double s, Color colour) {
        draw(gc, kind, x, y, s, colour, Math.max(1.2, s / 11));
    }

    /** The same sign in a hairline, for the drawings, where a heavy sign outweighs the lines around it. */
    public static void drawThin(Brush gc, Kind kind, double x, double y, double s, Color colour) {
        draw(gc, kind, x, y, s, colour, 1);
    }

    /** The same sign, its lines this wide. */
    public static void draw(Brush gc, Kind kind, double x, double y, double s, Color colour,
                            double width) {
        gc.save();
        gc.sign();
        gc.translate(x, y);
        gc.setStroke(colour);
        gc.setFill(colour);
        gc.setLineWidth(width);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        double c = s / 2;
        switch (kind) {
            case KEY -> {
                gc.strokeOval(s * 0.08, s * 0.32, s * 0.36, s * 0.36);
                gc.strokeLine(s * 0.44, c, s * 0.92, c);
                gc.strokeLine(s * 0.78, c, s * 0.78, s * 0.7);
                gc.strokeLine(s * 0.9, c, s * 0.9, s * 0.64);
            }
            case USER -> {
                gc.strokeOval(s * 0.33, s * 0.1, s * 0.34, s * 0.34);
                gc.strokeArc(s * 0.14, s * 0.52, s * 0.72, s * 0.7, 0, 180, javafx.scene.shape.ArcType.OPEN);
            }
            case PEOPLE -> {
                gc.strokeOval(s * 0.12, s * 0.18, s * 0.28, s * 0.28);
                gc.strokeArc(s * 0.0, s * 0.54, s * 0.52, s * 0.6, 0, 180, javafx.scene.shape.ArcType.OPEN);
                gc.strokeOval(s * 0.58, s * 0.14, s * 0.28, s * 0.28);
                gc.strokeArc(s * 0.46, s * 0.5, s * 0.52, s * 0.6, 0, 180, javafx.scene.shape.ArcType.OPEN);
            }
            case SHIELD, SHIELD_CHECK -> {
                double[] xs = {c, s * 0.88, s * 0.84, c, s * 0.16, s * 0.12};
                double[] ys = {s * 0.06, s * 0.22, s * 0.6, s * 0.94, s * 0.6, s * 0.22};
                gc.strokePolygon(xs, ys, 6);
                if (kind == Kind.SHIELD_CHECK) {
                    gc.strokeLine(s * 0.32, s * 0.5, s * 0.46, s * 0.64);
                    gc.strokeLine(s * 0.46, s * 0.64, s * 0.7, s * 0.36);
                }
            }
            case GLOBE -> {
                gc.strokeOval(s * 0.08, s * 0.08, s * 0.84, s * 0.84);
                gc.strokeOval(s * 0.3, s * 0.08, s * 0.4, s * 0.84);
                gc.strokeLine(s * 0.08, c, s * 0.92, c);
            }
            case CLOCK -> {
                gc.strokeOval(s * 0.08, s * 0.08, s * 0.84, s * 0.84);
                gc.strokeLine(c, c, c, s * 0.26);
                gc.strokeLine(c, c, s * 0.68, s * 0.62);
            }
            case LOCK -> {
                gc.strokeRoundRect(s * 0.18, s * 0.44, s * 0.64, s * 0.48, s * 0.12, s * 0.12);
                gc.strokeArc(s * 0.3, s * 0.1, s * 0.4, s * 0.62, 0, 180, javafx.scene.shape.ArcType.OPEN);
                gc.strokeLine(s * 0.3, s * 0.41, s * 0.3, s * 0.46);
                gc.strokeLine(s * 0.7, s * 0.41, s * 0.7, s * 0.46);
            }
            case CHECK -> {
                gc.strokeLine(s * 0.16, s * 0.54, s * 0.4, s * 0.78);
                gc.strokeLine(s * 0.4, s * 0.78, s * 0.86, s * 0.24);
            }
            case CROSS -> {
                gc.strokeLine(s * 0.2, s * 0.2, s * 0.8, s * 0.8);
                gc.strokeLine(s * 0.2, s * 0.8, s * 0.8, s * 0.2);
            }
            case TERMINAL -> {
                gc.strokeRoundRect(s * 0.06, s * 0.14, s * 0.88, s * 0.72, s * 0.12, s * 0.12);
                gc.strokeLine(s * 0.22, s * 0.36, s * 0.38, c);
                gc.strokeLine(s * 0.38, c, s * 0.22, s * 0.64);
                gc.strokeLine(s * 0.46, s * 0.66, s * 0.72, s * 0.66);
            }
            case PORT -> {
                gc.strokeRoundRect(s * 0.14, s * 0.24, s * 0.72, s * 0.52, s * 0.1, s * 0.1);
                gc.strokeLine(s * 0.3, s * 0.24, s * 0.3, s * 0.08);
                gc.strokeLine(s * 0.7, s * 0.24, s * 0.7, s * 0.08);
                gc.strokeLine(c, s * 0.76, c, s * 0.94);
            }
            case PULSE -> {
                gc.strokePolyline(new double[]{s * 0.04, s * 0.3, s * 0.42, s * 0.58, s * 0.7, s * 0.96},
                        new double[]{c, c, s * 0.16, s * 0.84, c, c}, 6);
            }
            case WRENCH -> {
                // An open spanner: its jaws to the upper right, its handle down to the left.
                gc.translate(c, c);
                gc.rotate(45);
                gc.beginPath();
                gc.moveTo(s * 0.11, s * 0.44);
                gc.lineTo(s * 0.11, -s * 0.06);
                gc.arc(0, -s * 0.29, s * 0.26, s * 0.26, -65, 130);
                gc.lineTo(s * 0.11, -s * 0.33);
                gc.lineTo(-s * 0.11, -s * 0.33);
                gc.lineTo(-s * 0.11, -s * 0.525);
                gc.arc(0, -s * 0.29, s * 0.26, s * 0.26, 115, 130);
                gc.lineTo(-s * 0.11, s * 0.44);
                gc.arc(0, s * 0.44, s * 0.11, s * 0.11, 180, 180);
                gc.closePath();
                gc.stroke();
            }
            case LINK -> {
                gc.strokeRoundRect(s * 0.06, s * 0.36, s * 0.48, s * 0.28, s * 0.28, s * 0.28);
                gc.strokeRoundRect(s * 0.46, s * 0.36, s * 0.48, s * 0.28, s * 0.28, s * 0.28);
            }
            case TRASH -> {
                gc.strokeLine(s * 0.14, s * 0.24, s * 0.86, s * 0.24);
                gc.strokeLine(s * 0.38, s * 0.24, s * 0.42, s * 0.1);
                gc.strokeLine(s * 0.62, s * 0.24, s * 0.58, s * 0.1);
                gc.strokePolyline(new double[]{s * 0.24, s * 0.3, s * 0.7, s * 0.76},
                        new double[]{s * 0.3, s * 0.92, s * 0.92, s * 0.3}, 4);
            }
            case PLUS -> {
                gc.strokeLine(c, s * 0.16, c, s * 0.84);
                gc.strokeLine(s * 0.16, c, s * 0.84, c);
            }
            case PACKAGE, BOX -> {
                gc.strokePolygon(new double[]{c, s * 0.9, s * 0.9, c, s * 0.1, s * 0.1},
                        new double[]{s * 0.06, s * 0.28, s * 0.74, s * 0.96, s * 0.74, s * 0.28}, 6);
                gc.strokeLine(s * 0.1, s * 0.28, c, s * 0.5);
                gc.strokeLine(c, s * 0.5, s * 0.9, s * 0.28);
                gc.strokeLine(c, s * 0.5, c, s * 0.96);
            }
            case FOLDER -> {
                gc.strokePolyline(new double[]{s * 0.06, s * 0.06, s * 0.4, s * 0.48, s * 0.94, s * 0.94, s * 0.06},
                        new double[]{s * 0.84, s * 0.16, s * 0.16, s * 0.28, s * 0.28, s * 0.84, s * 0.84}, 7);
            }
            case FILE -> {
                gc.strokePolyline(new double[]{s * 0.6, s * 0.18, s * 0.18, s * 0.82, s * 0.82, s * 0.6, s * 0.6,
                    s * 0.82}, new double[]{s * 0.06, s * 0.06, s * 0.94, s * 0.94, s * 0.28, s * 0.06, s * 0.28,
                    s * 0.28}, 8);
            }
            case LOG -> {
                for (int i = 0; i < 4; i++) {
                    double ly = s * (0.18 + i * 0.22);
                    gc.strokeLine(s * 0.1, ly, s * (i % 2 == 0 ? 0.9 : 0.66), ly);
                }
            }
            case EYE -> {
                gc.strokeArc(s * 0.04, s * 0.22, s * 0.92, s * 0.9, 30, 120, javafx.scene.shape.ArcType.OPEN);
                gc.strokeArc(s * 0.04, -s * 0.12, s * 0.92, s * 0.9, 210, 120, javafx.scene.shape.ArcType.OPEN);
                gc.strokeOval(s * 0.38, s * 0.38, s * 0.24, s * 0.24);
            }
            case RESTART -> {
                gc.strokeArc(s * 0.12, s * 0.12, s * 0.76, s * 0.76, 110, 290, javafx.scene.shape.ArcType.OPEN);
                gc.strokeLine(s * 0.36, s * 0.06, s * 0.38, s * 0.24);
                gc.strokeLine(s * 0.38, s * 0.24, s * 0.2, s * 0.28);
            }
            case MAIL -> {
                gc.strokeRect(s * 0.1, s * 0.22, s * 0.8, s * 0.56);
                gc.strokeLine(s * 0.1, s * 0.24, c, s * 0.56);
                gc.strokeLine(c, s * 0.56, s * 0.9, s * 0.24);
            }
            case POWER -> {
                gc.strokeArc(s * 0.16, s * 0.2, s * 0.68, s * 0.68, 130, 280, javafx.scene.shape.ArcType.OPEN);
                gc.strokeLine(c, s * 0.06, c, s * 0.48);
            }
            case DOWNLOAD -> {
                gc.strokeLine(c, s * 0.1, c, s * 0.62);
                gc.strokeLine(s * 0.3, s * 0.44, c, s * 0.64);
                gc.strokeLine(s * 0.7, s * 0.44, c, s * 0.64);
                gc.strokeLine(s * 0.14, s * 0.88, s * 0.86, s * 0.88);
            }
            case BRANCH -> {
                // Two lines out of one: the main line straight, the branch leaving it in a curve.
                gc.strokeOval(s * 0.18, s * 0.06, s * 0.2, s * 0.2);
                gc.strokeOval(s * 0.18, s * 0.74, s * 0.2, s * 0.2);
                gc.strokeOval(s * 0.62, s * 0.24, s * 0.2, s * 0.2);
                gc.strokeLine(s * 0.28, s * 0.26, s * 0.28, s * 0.74);
                gc.beginPath();
                gc.moveTo(s * 0.72, s * 0.44);
                gc.bezierCurveTo(s * 0.72, s * 0.62, s * 0.3, s * 0.52, s * 0.28, s * 0.7);
                gc.stroke();
            }
            case COMMIT -> {
                gc.strokeOval(s * 0.32, s * 0.32, s * 0.36, s * 0.36);
                gc.strokeLine(s * 0.04, c, s * 0.32, c);
                gc.strokeLine(s * 0.68, c, s * 0.96, c);
            }
            case ARROWS -> {
                gc.strokeLine(s * 0.08, s * 0.34, s * 0.86, s * 0.34);
                gc.strokeLine(s * 0.7, s * 0.2, s * 0.86, s * 0.34);
                gc.strokeLine(s * 0.92, s * 0.66, s * 0.14, s * 0.66);
                gc.strokeLine(s * 0.3, s * 0.8, s * 0.14, s * 0.66);
            }
            case SERVER -> {
                gc.strokeRoundRect(s * 0.1, s * 0.1, s * 0.8, s * 0.34, s * 0.1, s * 0.1);
                gc.strokeRoundRect(s * 0.1, s * 0.56, s * 0.8, s * 0.34, s * 0.1, s * 0.1);
                gc.fillOval(s * 0.22, s * 0.24, s * 0.08, s * 0.08);
                gc.fillOval(s * 0.22, s * 0.7, s * 0.08, s * 0.08);
            }
            case DATABASE -> {
                gc.strokeOval(s * 0.14, s * 0.06, s * 0.72, s * 0.26);
                gc.strokeLine(s * 0.14, s * 0.19, s * 0.14, s * 0.81);
                gc.strokeLine(s * 0.86, s * 0.19, s * 0.86, s * 0.81);
                gc.strokeArc(s * 0.14, s * 0.37, s * 0.72, s * 0.26, 180, 180, javafx.scene.shape.ArcType.OPEN);
                gc.strokeArc(s * 0.14, s * 0.68, s * 0.72, s * 0.26, 180, 180, javafx.scene.shape.ArcType.OPEN);
            }
            case WINDOW -> {
                // A program that runs: its window, and what starts it.
                gc.strokeRoundRect(s * 0.06, s * 0.12, s * 0.88, s * 0.76, s * 0.14, s * 0.14);
                gc.strokeLine(s * 0.06, s * 0.32, s * 0.94, s * 0.32);
                gc.fillPolygon(new double[]{s * 0.4, s * 0.4, s * 0.66}, new double[]{s * 0.44, s * 0.76, s * 0.6}, 3);
            }
            case CRATES -> {
                gc.strokeRect(s * 0.04, s * 0.52, s * 0.44, s * 0.38);
                gc.strokeRect(s * 0.52, s * 0.52, s * 0.44, s * 0.38);
                gc.strokeRect(s * 0.28, s * 0.1, s * 0.44, s * 0.38);
                gc.strokeLine(s * 0.26, s * 0.62, s * 0.26, s * 0.8);
                gc.strokeLine(s * 0.74, s * 0.62, s * 0.74, s * 0.8);
                gc.strokeLine(c, s * 0.2, c, s * 0.38);
            }
            case LINKED -> {
                // Two servers and the line between them.
                gc.strokeRoundRect(s * 0.04, s * 0.16, s * 0.3, s * 0.68, s * 0.08, s * 0.08);
                gc.strokeRoundRect(s * 0.66, s * 0.16, s * 0.3, s * 0.68, s * 0.08, s * 0.08);
                gc.strokeLine(s * 0.34, c, s * 0.66, c);
                gc.fillOval(s * 0.14, s * 0.28, s * 0.1, s * 0.1);
                gc.fillOval(s * 0.76, s * 0.28, s * 0.1, s * 0.1);
            }
            case TILES -> {
                for (int i = 0; i < 4; i++) {
                    gc.strokeRoundRect(s * (i % 2 == 0 ? 0.08 : 0.55), s * (i < 2 ? 0.08 : 0.55), s * 0.37, s * 0.37, s * 0.12, s * 0.12);
                }
            }
            case PICTURE -> {
                gc.strokeRoundRect(s * 0.06, s * 0.12, s * 0.88, s * 0.76, s * 0.12, s * 0.12);
                gc.strokeOval(s * 0.22, s * 0.26, s * 0.16, s * 0.16);
                gc.strokePolyline(new double[]{s * 0.08, s * 0.36, s * 0.48, s * 0.68, s * 0.92}, new double[]{s * 0.76, s * 0.54, s * 0.66, s * 0.42, s * 0.68}, 5);
            }
            case LAPTOP -> {
                gc.strokeRoundRect(s * 0.16, s * 0.18, s * 0.68, s * 0.46, s * 0.08, s * 0.08);
                gc.strokeLine(s * 0.04, s * 0.8, s * 0.96, s * 0.8);
            }
        }
        gc.restore();
    }
}
