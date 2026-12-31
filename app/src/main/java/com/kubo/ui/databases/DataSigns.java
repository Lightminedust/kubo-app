package com.kubo.ui.databases;

import com.kubo.databases.Store.Kind;
import com.kubo.databases.redis.Key;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

/** The signs of the databases: what each keeps its data in, and what a key of a Redis is. */
public final class DataSigns {

    private static final Color SAND = Color.web("#e6c27a");

    private DataSigns() {
    }

    public static Color colour(Kind kind) {
        return switch (kind) {
            case REDIS -> FineSigns.VIOLET;
            case POSTGRES -> FineSigns.BLUE;
            case MYSQL -> MapSigns.CYAN;
            case MONGO -> MapSigns.GREEN;
        };
    }

    public static Color colour(Key.Kind kind) {
        return switch (kind) {
            case TEXT -> MapSigns.CYAN;
            case HASH -> FineSigns.VIOLET;
            case LIST -> FineSigns.BLUE;
            case SET -> MapSigns.GREEN;
            case RANKED -> MapSigns.MAGENTA;
            case STREAM -> SAND;
            case JSON -> MapSigns.HOUSE;
            case OTHER -> MapSigns.MUTED;
        };
    }

    /**
     * What a database keeps its data in: memory for a Redis, a disk for those that speak SQL, sheets for a Mongo.
     *
     * @param y     the middle of it
     * @param share how full it is, 0 to 1
     * @param off   it does not run, or nothing is known of it
     */
    public static void engine(Brush gc, Kind kind, double x, double y, double wide, double tall, double share, boolean lit, boolean off) {
        Color colour = off ? BoxSigns.OFF : colour(kind);
        gc.save();
        // Written with characters its rims, pins and corners would bristle.
        gc.fine();
        switch (kind) {
            case REDIS -> stick(gc, x, y, wide, tall, colour, share, lit, off);
            case POSTGRES, MYSQL -> drum(gc, x + wide / 2, y, Math.min(wide, tall * 1.5), tall, colour, lit, off);
            case MONGO -> sheets(gc, x + wide / 2, y, tall, colour, lit, off);
        }
        gc.restore();
    }

    /** A stick of memory, seen from its side. */
    private static void stick(Brush gc, double x, double y, double wide, double tall, Color colour, double share, boolean lit,
            boolean off) {
        double top = Math.round(y - tall / 2);
        double board = tall * 0.8;
        board(gc, x, top, wide, board, colour, lit, off);
        int chips = Math.max(4, (int) Math.floor((wide - 8) / 12));
        double step = (wide - 8) / chips;
        int full = share <= 0 ? 0 : (int) Math.max(1, Math.round(Math.min(1, share) * chips));
        for (int i = 0; i < chips; i++) {
            gc.setFill(MapSigns.faded(colour, off ? 0.14 : i < full ? 1 : 0.22));
            gc.fillRect(x + 4 + i * step + step * 0.14, top + board * 0.22, step * 0.72, board * 0.56);
        }
        pins(gc, x, top + board, wide, tall - board, colour, off);
    }

    /** The plate the chips are on, with the notch that says which way it goes in. */
    public static void board(Brush gc, double x, double top, double wide, double tall, Color colour, boolean lit, boolean off) {
        gc.setFill(Flow.WELL);
        gc.fillRect(x, top, wide, tall);
        gc.setFill(MapSigns.faded(colour, lit ? 0.2 : 0.08));
        gc.fillRect(x, top, wide, tall);
        gc.setStroke(MapSigns.faded(colour, off ? 0.65 : 1));
        gc.setLineWidth(lit ? 1.7 : 1.1);
        if (off) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRect(x + 0.5, top + 0.5, wide, tall);
        gc.setLineDashes();
        double r = Math.min(4, tall * 0.1);
        for (double side : new double[]{x + 0.5, x + wide + 0.5}) {
            gc.setFill(Flow.WELL);
            gc.fillOval(side - r, top + tall / 2 - r, 2 * r, 2 * r);
            gc.strokeArc(side - r, top + tall / 2 - r, 2 * r, 2 * r, side < x + 2 ? -90 : 90, 180, ArcType.OPEN);
        }
    }

    /** Its contacts, but for the notch between the two rows of them. */
    public static void pins(Brush gc, double x, double y, double wide, double tall, Color colour, boolean off) {
        gc.setFill(MapSigns.faded(colour, off ? 0.3 : 0.6));
        double notch = x + wide * 0.44;
        for (double at = x + 5; at < x + wide - 5; at += 4.5) {
            if (at < notch || at > notch + 7) {
                gc.fillRect(at, y + 1.5, 2.2, Math.max(2, tall - 2));
            }
        }
    }

    /** Three platters, one over the other. */
    private static void drum(Brush gc, double x, double y, double wide, double tall, Color colour, boolean lit, boolean off) {
        double left = Math.round(x - wide / 2) + 0.5;
        double e = wide * 0.13;
        double each = (tall - 2 * e) / 3;
        double top = y - tall / 2 + e;
        gc.setFill(Flow.WELL);
        gc.fillRect(left, top, wide, each * 3);
        gc.fillOval(left, top - e, wide, 2 * e);
        gc.fillOval(left, top + each * 3 - e, wide, 2 * e);
        gc.setFill(MapSigns.faded(colour, lit ? 0.3 : 0.12));
        gc.fillRect(left, top, wide, each * 3);
        gc.fillOval(left, top - e, wide, 2 * e);
        gc.fillArc(left, top + each * 3 - e, wide, 2 * e, 180, 180, ArcType.OPEN);
        gc.setStroke(MapSigns.faded(colour, off ? 0.65 : 1));
        gc.setLineWidth(lit ? 1.7 : 1.2);
        if (off) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeOval(left, top - e, wide, 2 * e);
        gc.strokeLine(left, top, left, top + each * 3);
        gc.strokeLine(left + wide, top, left + wide, top + each * 3);
        for (int i = 1; i <= 3; i++) {
            gc.strokeArc(left, top + each * i - e, wide, 2 * e, 180, 180, ArcType.OPEN);
        }
        gc.setLineDashes();
        gc.setFill(MapSigns.faded(colour, off ? 0.4 : 0.9));
        for (int i = 0; i < 3; i++) {
            gc.fillRect(left + wide * 0.76, top + each * i + e + each * 0.28, wide * 0.1, 2);
        }
    }

    /** Sheets that need not all say the same. */
    private static void sheets(Brush gc, double x, double y, double tall, Color colour, boolean lit, boolean off) {
        double wide = tall * 0.82;
        double high = tall * 0.78;
        for (int i = 2; i >= 0; i--) {
            double left = Math.round(x - wide / 2 + i * 6 - 6) + 0.5;
            double top = Math.round(y - high / 2 - i * 4 + 4) + 0.5;
            gc.setFill(Flow.WELL);
            gc.fillRect(left, top, wide, high);
            gc.setFill(MapSigns.faded(colour, lit ? 0.24 : 0.08));
            gc.fillRect(left, top, wide, high);
            gc.setStroke(MapSigns.faded(colour, off ? 0.6 : i == 0 ? 1 : 0.6));
            gc.setLineWidth(lit && i == 0 ? 1.7 : 1.1);
            if (off) {
                gc.setLineDashes(3, 3);
            }
            gc.strokeRect(left, top, wide, high);
            gc.setLineDashes();
            if (i == 0) {
                gc.setFill(MapSigns.faded(colour, off ? 0.4 : 0.9));
                double[] lines = {0.42, 0.62, 0.34, 0.5};
                for (int j = 0; j < lines.length; j++) {
                    gc.fillRect(left + (j == 0 || j == 3 ? 4 : 8), top + 5 + j * (high - 9) / 4, wide * lines[j], 1.8);
                }
            }
        }
    }

    /** What a key holds, 26 wide and 18 tall. @param y the middle of it */
    public static void type(Brush gc, Key.Kind kind, double x, double y, Color colour) {
        double top = Math.round(y - 9);
        gc.setStroke(colour);
        gc.setFill(colour);
        gc.setLineWidth(1.1);
        switch (kind) {
            case TEXT -> {
                frame(gc, x, top, colour);
                gc.fillRect(x + 5, top + 6, 16, 1.7);
                gc.fillRect(x + 5, top + 11, 10, 1.7);
            }
            case HASH -> {
                for (int i = 0; i < 3; i++) {
                    gc.setFill(MapSigns.faded(colour, 0.9));
                    gc.fillRect(x, top + 1 + i * 6, 8, 4);
                    gc.setFill(MapSigns.faded(colour, 0.35));
                    gc.fillRect(x + 10, top + 1 + i * 6, 16 - i * 3, 4);
                }
            }
            case LIST -> {
                for (int i = 0; i < 4; i++) {
                    gc.setFill(MapSigns.faded(colour, 0.95 - i * 0.2));
                    gc.fillRect(x + 20 - i * 5.5, top + 3, 3.6, 12);
                }
                MapSigns.arrow(gc, x + 28, top + 9, 1, colour);
            }
            case SET -> {
                double[][] dots = {{5, 5}, {13, 3.5}, {21, 7}, {8, 13}, {17, 14}};
                for (double[] dot : dots) {
                    FineSigns.dot(gc, x + dot[0], top + dot[1], colour, 2.4);
                }
            }
            case RANKED -> {
                double[] all = {24, 17, 11, 6};
                for (int i = 0; i < all.length; i++) {
                    gc.setFill(MapSigns.faded(colour, 1 - i * 0.2));
                    gc.fillRect(x, top + 1 + i * 4.5, all[i], 2.8);
                }
            }
            case STREAM -> {
                gc.strokeLine(x, top + 9.5, x + 26, top + 9.5);
                for (int i = 0; i < 6; i++) {
                    gc.fillRect(x + 2 + i * 4.2, top + (i % 2 == 0 ? 4 : 6), 1.8, i % 2 == 0 ? 11 : 7);
                }
            }
            case JSON -> {
                for (int side : new int[]{1, -1}) {
                    double at = side > 0 ? x + 9 : x + 17;
                    gc.beginPath();
                    gc.moveTo(at, top + 1.5);
                    gc.quadraticCurveTo(at - 4.5 * side, top + 1.5, at - 4.5 * side, top + 5.5);
                    gc.quadraticCurveTo(at - 4.5 * side, top + 9, at - 8 * side, top + 9);
                    gc.quadraticCurveTo(at - 4.5 * side, top + 9, at - 4.5 * side, top + 12.5);
                    gc.quadraticCurveTo(at - 4.5 * side, top + 16.5, at, top + 16.5);
                    gc.stroke();
                }
            }
            case OTHER -> {
                gc.setLineDashes(2, 2);
                gc.strokeRect(x + 0.5, top + 1.5, 25, 15);
                gc.setLineDashes();
            }
        }
    }

    private static void frame(Brush gc, double x, double top, Color colour) {
        gc.setFill(MapSigns.faded(colour, 0.12));
        gc.fillRect(x, top + 1, 26, 16);
        gc.setStroke(colour);
        gc.strokeRect(x + 0.5, top + 1.5, 25, 15);
        gc.setFill(colour);
    }
}
