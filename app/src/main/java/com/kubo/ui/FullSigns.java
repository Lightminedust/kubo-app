package com.kubo.ui;

import com.kubo.ui.look.Brush;

import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.Stop;
import javafx.scene.shape.FillRule;

import java.util.Locale;
import java.util.Map;

/**
 * The full signs of the desktop: the screens of a server as the icons of programs. Each stands on a square of 24, what is in front of it
 * first, then what is behind and softer.
 */
public final class FullSigns {

    private static final Map<String, String[]> ALL = Map.ofEntries(
            Map.entry("files", new String[]{"M2.6 11.2A1.7 1.7 0 0 1 4.3 9.5H19.7A1.7 1.7 0 0 1 21.4 11.2L20.7 18A2.1 2.1 0 0 1 18.6 19.9H5.4A2.1 2.1 0 0 1 3.3 18Z",
                    "M3.4 6.3A1.9 1.9 0 0 1 5.3 4.4H9.1A2 2 0 0 1 10.6 5.1L12 6.7H18.7A1.9 1.9 0 0 1 20.6 8.6V8.7H3.4Z"}),
            Map.entry("network", new String[]{box(8.6, 2.6, 6.8, 6.4, 1.4) + box(2, 15, 6.8, 6.4, 1.4) + box(15.2, 15, 6.8, 6.4, 1.4),
                    "M11 9H13V11.1H19.6V15H17.6V13.1H6.4V15H4.4V11.1H11Z"}),
            Map.entry("users", new String[]{disc(9, 8, 3.8) + "M2 19.1C2 15.5 5.1 13.2 9 13.2S16 15.5 16 19.1A.9.9 0 0 1 15.1 20H2.9A.9.9 0 0 1 2 19.1Z",
                    disc(16.9, 8.9, 2.9) + "M17.6 20H21.1A.9.9 0 0 0 22 19.1C22 16 19.8 13.8 16.8 13.6C17.7 15.2 18 17.4 17.6 20Z"}),
            Map.entry("keys", new String[]{"M7.6 6.6A5.4 5.4 0 1 0 12.6 14H14.4V16.6H17.1V14H19V17.4H21.8V10H12.6A5.4 5.4 0 0 0 7.6 6.6Z" + disc(7.4, 12, 2.1)}),
            Map.entry("services", new String[]{gear()}),
            Map.entry("apps", new String[]{"M2.8 9.4H21.2V18A2.6 2.6 0 0 1 18.6 20.6H5.4A2.6 2.6 0 0 1 2.8 18ZM9.9 11.9V18.1L15.3 15Z",
                    "M5.4 3.4H18.6A2.6 2.6 0 0 1 21.2 6V8.2H2.8V6A2.6 2.6 0 0 1 5.4 3.4Z"}),
            Map.entry("docker", new String[]{box(2.8, 12.7, 8.6, 8.4, 1.5) + box(12.6, 12.7, 8.6, 8.4, 1.5), box(7.7, 3, 8.6, 8.4, 1.5)}),
            Map.entry("databases", new String[]{"M4 8.9C5.6 10.6 8.6 11.5 12 11.5S18.4 10.6 20 8.9V12.3C20 14.3 16.7 15.8 12 15.8S4 14.3 4 12.3ZM4 15.2C5.6 16.9 8.6 17.8 12 17.8S18.4"
                    + " 16.9 20 15.2V18.2C20 20.2 16.7 21.7 12 21.7S4 20.2 4 18.2Z", "M12 2.5C16.7 2.5 20 4 20 6S16.7 9.5 12 9.5 4 8 4 6 7.3 2.5 12 2.5Z"}),
            Map.entry("github", new String[]{disc(6.6, 5.2, 2.9) + disc(6.6, 18.8, 2.9) + disc(17.6, 7.4, 2.9),
                    "M5.6 8H7.6V16H5.6ZM16.6 10.2H18.6C18.6 14.6 14 15.4 8.9 16.6L7.6 15.1C13 13.8 16.6 13.6 16.6 10.2Z"}),
            Map.entry("tasks", new String[]{disc(12, 12, 9.4) + "M11 6.4V12.9L15.6 15.6L16.6 13.9L13 11.8V6.4Z"}),
            Map.entry("servers", new String[]{box(2.2, 3.2, 8, 17.6, 1.9) + disc(6.2, 7, 1.25) + box(13.8, 3.2, 8, 17.6, 1.9) + disc(17.8, 7, 1.25),
                    "M10.2 11H13.8V13H10.2Z"}),
            Map.entry("desktop", new String[]{box(3, 3, 8, 8, 1.4) + box(13, 3, 8, 8, 1.4) + box(3, 13, 8, 8, 1.4), box(13, 13, 8, 8, 1.4)}),
            Map.entry("server", new String[]{box(2.6, 3.8, 18.8, 7.4, 1.6) + disc(17.4, 7.5, 1.2) + box(2.6, 12.8, 18.8, 7.4, 1.6) + disc(17.4, 16.5, 1.2)}),
            Map.entry("hardware", new String[]{box(6, 6, 12, 12, 1.6) + box(9.4, 9.4, 5.2, 5.2, 0.7), pins()}),
            Map.entry("packages", new String[]{"M2.9 8.7L11.2 12.9V21.5L3.7 17.7A1.5 1.5 0 0 1 2.9 16.4Z",
                    "M12 2.5L20.6 6.9L12 11.3L3.4 6.9ZM21.1 8.7L12.8 12.9V21.5L20.3 17.7A1.5 1.5 0 0 0 21.1 16.4Z"}),
            Map.entry("shell", new String[]{box(2.4, 3.6, 19.2, 16.8, 2) + "M6 8.4L9.4 12L6 15.6L7.5 17L12.1 12L7.5 7ZM12.8 15H17.8V17H12.8Z"}),
            Map.entry("local", new String[]{"M6 4.2H18A1.9 1.9 0 0 1 19.9 6.1V15.4H4.1V6.1A1.9 1.9 0 0 1 6 4.2Z", "M1.9 17H22.1L21.1 19.2A1.4 1.4 0 0 1 19.8 20H4.2A1.4 1.4 0 0 1 2.9 19.2Z"}),
            Map.entry("logs", new String[]{box(4.4, 2.4, 15.2, 19.2, 1.8) + "M7.6 7H16.4V8.8H7.6ZM7.6 11H16.4V12.8H7.6ZM7.6 15H13.2V16.8H7.6Z"}),
            Map.entry("todo", new String[]{"M4.9 4.4H19.1A1.7 1.7 0 0 1 20.8 6.1V19.9A1.7 1.7 0 0 1 19.1 21.6H4.9A1.7 1.7 0 0 1 3.2 19.9V6.1A1.7 1.7 0 0 1 4.9 4.4ZM6.9 13.9L10.7 17.7L17.3 11.1L15.6 9.4"
                    + "L10.7 14.3L8.6 12.2Z", box(8, 2, 8, 4.6, 1.1)}),
            Map.entry("look", new String[]{"M3 19.6V4.4A1.4 1.4 0 0 1 4.4 3H19.6A1.4 1.4 0 0 1 21 4.4V13.4L16.2 9.2L10.4 15.4L7.6 12.8L3 17.2ZM8.4 6.2A1.9 1.9 0 1 0 8.4 10 1.9 1.9 0 1 0 8.4 6.2Z",
                    "M3 19.6V18.6L7.6 14.2L10.4 16.8L16.2 10.8L21 15V19.6A1.4 1.4 0 0 1 19.6 21H4.4A1.4 1.4 0 0 1 3 19.6Z"}));

    private FullSigns() {
    }

    private static String box(double x, double y, double w, double h, double r) {
        return String.format(Locale.ROOT, "M%1$.2f %2$.2fH%3$.2fA%5$.2f %5$.2f 0 0 1 %4$.2f %6$.2fV%7$.2fA%5$.2f %5$.2f 0 0 1 %3$.2f %8$.2fH%1$.2fA%5$.2f %5$.2f 0 0 1 %9$.2f "
                + "%7$.2fV%6$.2fA%5$.2f %5$.2f 0 0 1 %1$.2f %2$.2fZ", x + r, y, x + w - r, x + w, r, y + r, y + h - r, y + h, x);
    }

    private static String disc(double x, double y, double r) {
        return String.format(Locale.ROOT, "M%1$.2f %2$.2fA%3$.2f %3$.2f 0 1 1 %1$.2f %4$.2fA%3$.2f %3$.2f 0 1 1 %1$.2f %2$.2fZ", x, y - r, r, y + r);
    }

    private static String gear() {
        StringBuilder all = new StringBuilder();
        int teeth = 8;
        for (int i = 0; i < teeth * 4; i++) {
            double at = (i + 0.5) * Math.PI * 2 / (teeth * 4) - Math.PI / 2 - Math.PI / teeth / 2;
            double r = i % 4 < 2 ? 9.6 : 7.1;
            double shift = i % 4 == 0 ? 0.035 : i % 4 == 1 ? -0.035 : 0;
            all.append(String.format(Locale.ROOT, "%s%.2f %.2f", i == 0 ? "M" : "L", 12 + r * Math.cos(at + shift), 12 + r * Math.sin(at + shift)));
        }
        return all + "Z" + disc(12, 12, 3.1);
    }

    /** The feet of a chip, four on each side. */
    private static String pins() {
        StringBuilder all = new StringBuilder();
        for (double at : new double[]{7.4, 10.1, 12.8, 15.5}) {
            all.append(box(at, 2.6, 1.3, 2.6, 0.3)).append(box(at, 18.8, 1.3, 2.6, 0.3)).append(box(2.6, at, 2.6, 1.3, 0.3)).append(box(18.8, at, 2.6, 1.3, 0.3));
        }
        return all.toString();
    }

    public static boolean has(String name) {
        return ALL.containsKey(name);
    }

    /** @param x its middle, and {@code y} too */
    public static void draw(Brush gc, String name, double x, double y, double size, Paint front, Paint behind) {
        String[] its = ALL.get(name);
        gc.save();
        gc.translate(x - size / 2, y - size / 2);
        gc.scale(size / 24, size / 24);
        gc.setFillRule(FillRule.EVEN_ODD);
        for (int i = its.length - 1; i >= 0; i--) {
            gc.setFill(i == 0 ? front : behind);
            gc.beginPath();
            gc.appendSVGPath(its[i]);
            gc.fill();
        }
        gc.restore();
    }

    /** All white, the part that is behind half as much. */
    public static void white(Brush gc, String name, double x, double y, double size, double much) {
        draw(gc, name, x, y, size, Color.gray(1, much), Color.gray(1, 0.52 * much));
    }

    /** White on a square of its own colour, as programs have them. */
    public static void coloured(Brush gc, String name, double x, double y, double size, double much) {
        Color ink = ink(name);
        double side = Math.round(size);
        double left = Math.round(x - side / 2);
        double top = Math.round(y - side / 2);
        gc.setFill(new LinearGradient(0, 0, 0, 1, true, CycleMethod.NO_CYCLE, new Stop(0, ink.interpolate(Color.WHITE, 0.14).deriveColor(0, 1, 1, much)),
                new Stop(1, ink.interpolate(Color.BLACK, 0.24).deriveColor(0, 1, 1, much))));
        gc.fillRect(left, top, side, side);
        draw(gc, name, left + side / 2, top + side / 2, side * 0.62, Color.gray(1, much), Color.gray(1, 0.62 * much));
    }

    /** The colour each has when they are not all white. */
    public static Color ink(String name) {
        return Color.web(switch (name) {
            case "files", "local" -> "#3b82f6";
            case "network" -> "#0ea5b7";
            case "users" -> "#7c5cff";
            case "keys", "packages" -> "#e2951c";
            case "services", "server" -> "#1fae6b";
            case "apps" -> "#e0457b";
            case "docker" -> "#1d8fe0";
            case "databases" -> "#5b5bf0";
            case "tasks" -> "#ec6a2c";
            case "servers", "hardware" -> "#14998a";
            case "look" -> "#c14fd8";
            case "shell" -> "#343843";
            default -> "#5a5f6e";
        });
    }
}
