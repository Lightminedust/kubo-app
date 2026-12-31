package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;

/**
 * What a look is made of, under the same names for all of them. What is drawn with these and by {@link Dress}, and with no colour or
 * letters of its own, follows the look the user chose; for what is made of nodes the same are in {@link #sheet()}.
 *
 * @param ground what is behind everything where there is no picture
 * @param pane   what a pane is made of, and {@code thick} how little is seen through it, from 0 to 1
 * @param bar    the frame of the window: its head, its foot and what comes out of its sides
 * @param edge   the lines around panes
 * @param text   what is read first, then {@code soft}, then {@code quiet}
 * @param ink    the colour of the look
 * @param good   how something is that is as it should be; {@code look} what has to be looked at, {@code fix} what has to be repaired
 */
public record Style(Color ground, Color pane, double thick, Color bar, Color edge, Color text, Color soft, Color quiet, Color ink, Color good, Color look, Color fix,
                    Frame frame, Letters letters, boolean coloured) {

    /** How panes, signs and gauges are drawn. */
    public enum Frame {
        /** As the other windows of Kubo have them: a thin line, the name on it, and drawings in lines. */
        PANE,
        /** Frosted glass, full signs. */
        GLASS,
        /** Black and white like a sticker, and the signs have a face. */
        STICKER,
        /** Ice, with the snow that lies on it. */
        SNOW,
        /** The panes of a terminal, their names on their edge. */
        SHELL,
        /** Nothing but characters. */
        LETTERS,
        /** Large square dots, as in the games of old. */
        DOTS,
        /** The glass of a Mac: its corners are round, and every sign is on a plate of its own. */
        ROUNDED,
        /** Paper cut with a knife, along the slash of Gemmie. */
        CUT,
        /** Scratched into the dark, and somebody looks out of it. */
        HAUNTED
    }

    private static Color web(String colour) {
        return Color.web(colour);
    }

    /** The one Kubo has by itself: what does not follow the user's stays in it. */
    public static final Style KUBO = pane(web("#a736ff"), true);

    /** The other windows: their ground, the line around their panes, their letters. */
    static Style pane(Color ink, boolean coloured) {
        return new Style(web("#06060b"), Flow.WELL, 1, web("#0a0a11"), web("#262633"), web("#f4f3f8"), MapSigns.DIM, web("#8a8ca0"), ink, MapSigns.GREEN, MapSigns.AMBER,
                FineSigns.FAULT, Frame.PANE, Letters.CONSOLE, coloured);
    }

    static Style glass(Color ink, boolean coloured) {
        return new Style(web("#08080d"), web("#27262e").interpolate(ink, 0.09), 0.50, web("#08080b"), Color.gray(1, 0.13), web("#f4f3f8"), web("#bfbdc9"), web("#8a8ca0"),
                ink, MapSigns.GREEN, MapSigns.AMBER, FineSigns.FAULT, Frame.GLASS, Letters.CONSOLE, coloured);
    }

    static Style sticker(Color ink, boolean coloured) {
        return new Style(web("#0b0b0c"), web("#111112"), 0.92, web("#0b0b0c"), web("#f7f6f3"), web("#f7f6f3"), web("#cfccc6"), web("#918e89"), ink, MapSigns.GREEN,
                MapSigns.AMBER, FineSigns.FAULT, Frame.STICKER, Letters.ROUND, coloured);
    }

    static Style snow(Color ink, boolean coloured) {
        return new Style(web("#0a1024"), web("#1a2850"), 0.58, web("#0b1228"), Color.web("#cfdcff", 0.36), web("#f6f8ff"), web("#c9d5f3"), web("#93a3cf"), ink, MapSigns.GREEN,
                MapSigns.AMBER, web("#ff6b86"), Frame.SNOW, Letters.ROUND, coloured);
    }

    static Style shell(Color ink, boolean coloured) {
        Color night = web("#0a0c0d");
        return new Style(night, night.interpolate(ink, 0.03), 0.78, web("#070909"), night.interpolate(ink, 0.36), web("#eceff0"), web("#b3babb"), web("#778083"), ink,
                MapSigns.GREEN, MapSigns.AMBER, FineSigns.FAULT, Frame.SHELL, Letters.CODE, coloured);
    }

    static Style letters(Color ink, boolean coloured) {
        Color night = web("#0a0b0d");
        return new Style(night, night, 0.62, web("#070809"), night.interpolate(ink, 0.52), web("#f1f1f5"), web("#b6bcc0"), web("#7c8589"), ink, MapSigns.GREEN, MapSigns.AMBER,
                FineSigns.FAULT, Frame.LETTERS, Letters.CONSOLE, coloured);
    }

    /** @param night the darkest there is in the picture, and {@code light} the lightest */
    static Style dots(Color night, Color light, Color ink, boolean coloured) {
        return new Style(night, night.interpolate(ink, 0.13), 0.86, night.interpolate(ink, 0.045), night.interpolate(ink, 0.62), light, ink.interpolate(light, 0.74),
                ink.interpolate(light, 0.30).interpolate(night, 0.22), ink, MapSigns.GREEN, MapSigns.AMBER, web("#ff5a6e"), Frame.DOTS, Letters.DOTS, coloured);
    }

    static Style rounded(Color ink, boolean coloured) {
        // As the glass of a Mac, which takes on a little of the picture behind it.
        return new Style(web("#0f1118"), web("#232733"), 0.44, web("#171a22"), Color.gray(1, 0.18), web("#ffffff"), web("#d3d5df"), web("#a2a5b3"), ink, web("#32d74b"), web("#ff9f0a"),
                web("#ff453a"), Frame.ROUNDED, Letters.INTER, coloured);
    }

    static Style cut(Color ink, boolean coloured) {
        return new Style(web("#0a0a0a"), web("#131312"), 0.92, web("#0a0a0a"), web("#4c4a46"), SlashDrop.CREAM, web("#c8c4bb"), web("#8f8b83"), ink, MapSigns.GREEN, MapSigns.AMBER,
                web("#ff4a2b"), Frame.CUT, Letters.JAKARTA, coloured);
    }

    static Style haunted(Color ink, boolean coloured) {
        return new Style(web("#070909"), web("#101414"), 0.68, web("#090b0b"), web("#7f7a6c"), web("#efe9db"), web("#c3bdae"), web("#8f897b"), ink, web("#7fcf9a"), web("#e8a951"),
                web("#ff4d4d"), Frame.HAUNTED, Letters.TYPED, coloured);
    }

    /** The same turned over, dark on light: what is on a pane that is lit. */
    Style turned() {
        return new Style(text, text, thick, text, ground, web("#141415"), web("#3f3e3d"), web("#6f6c68"), Looks.light(ink) ? web("#141415") : ink, web("#12784a"), web("#9a5b00"),
                web("#cf1f49"), frame, letters, coloured);
    }

    /** What is drawn on a pane that is pointed at, from 0 to 1. */
    public Style on(double lit) {
        return frame == Frame.STICKER && lit > 0.5 ? turned() : this;
    }

    /** The same with other lines around its panes. */
    Style edged(Color edge) {
        return new Style(ground, pane, thick, bar, edge, text, soft, quiet, ink, good, look, fix, frame, letters, coloured);
    }

    /** The same with another colour: the one of what is on the pane. */
    public Style inked(Color ink) {
        return new Style(ground, pane, thick, bar, edge, text, soft, quiet, ink, good, look, fix, frame, letters, coloured);
    }

    /** The same with other words and signs. */
    Style written(Color text) {
        return new Style(ground, pane, thick, bar, edge, text, text, text, ink, good, look, fix, frame, letters, coloured);
    }

    /** What is written on its colour. */
    public Color on() {
        return Looks.light(ink) ? web("#141418") : Color.WHITE;
    }

    /** What is open or pointed at. That is the colour of the look, but for those whose colour is the one of their letters. */
    public Color accent() {
        return switch (frame) {
            case CUT -> SlashDrop.accent(ink);
            case HAUNTED -> HauntDrop.accent(ink);
            default -> ink;
        };
    }

    public Font plain(double size) {
        return letters.plain(size);
    }

    public Font bold(double size) {
        return letters.bold(size);
    }

    /** For a name Kubo itself gives to something, such as a screen. Never for one of the server: some looks have nothing but capitals for it. */
    public Font named(double size, boolean strong) {
        Font tall = frame == Frame.CUT ? Letters.tall(size * (strong ? 1.36 : 1.28)) : null;
        return tall != null ? tall : strong ? bold(size) : plain(size);
    }

    /** From one line of this size to the next. */
    public double line(double size) {
        return letters.line(size);
    }

    /** The colour of what is this full: its own until it has to be looked at. */
    public Color tint(double share) {
        return Facts.tint(share, ink) == ink ? ink : share >= 0.95 ? fix : look;
    }

    // For what is made of nodes

    private static String css(Color colour) {
        return String.format(Locale.ROOT, "rgba(%d, %d, %d, %.3f)", Math.round(colour.getRed() * 255), Math.round(colour.getGreen() * 255), Math.round(colour.getBlue() * 255),
                colour.getOpacity());
    }

    /** The colours to be looked up by a style sheet: -look-ground, -look-pane, -look-bar, -look-edge, -look-text, -look-soft, -look-quiet, -look-ink, -look-on… */
    String colours() {
        return ".dressed { -look-ground: " + css(ground) + "; -look-pane: " + css(pane) + "; -look-bar: " + css(bar) + "; -look-edge: " + css(edge) + "; -look-text: " + css(text)
                + "; -look-soft: " + css(soft) + "; -look-quiet: " + css(quiet) + "; -look-ink: " + css(ink) + "; -look-on: " + css(on()) + "; -look-good: " + css(good)
                + "; -look-look: " + css(look) + "; -look-fix: " + css(fix) + "; -look-rim: " + css(edge) + "; -look-told: " + css(soft) + "; -look-faint: " + css(quiet) + "; }\n";
    }

    /** A rule that gives these the letters of the look, as large as that. */
    private String written(double size, String... selectors) {
        return written(letters.family(), letters.plain(size).getSize(), selectors);
    }

    private static String written(String family, double size, String... selectors) {
        return ".dressed " + String.join(", .dressed ", selectors) + " { -fx-font-family: \"" + family + "\"; -fx-font-size: " + String.format(Locale.ROOT, "%.1f", size) + "px; }\n";
    }

    /** Everything has round corners, and the page that is shown stands on a plate instead of a line. */
    private String round() {
        return ".dressed .dock, .look-tray.dressed { -fx-background-radius: 18; -fx-border-radius: 18; }\n"
                + ".dressed .dock-item, .dressed .dock-item:focused { -fx-background-radius: 11; }\n"
                + ".dressed .dock-item-on, .dressed .dock-item-on:focused { -fx-background-color: rgba(255, 255, 255, 0.13); -fx-background-insets: -4 0 -3 0; -fx-border-color: transparent; }\n"
                + ".dressed .look-frame { -fx-border-radius: 9; }\n"
                + ".dressed .look-choice, .dressed .look-choice:focused { -fx-background-radius: 8; -fx-border-radius: 8; }\n"
                + ".dressed .look-choice.look-on { -fx-background-color: -look-ink; -fx-text-fill: -look-on; }\n"
                + ".dressed .look-ink, .dressed .look-ink:focused, .dressed .look-square { -fx-background-radius: 20; -fx-border-radius: 20; }\n"
                + ".dressed .slider .track, .dressed .slider .thumb { -fx-background-radius: 10; }\n"
                + ".dressed .slider .thumb { -fx-padding: 7; }\n";
    }

    /** The names of the pages in tall letters, and a red line under the one that is shown. */
    private String tall() {
        Font names = named(11, false);
        return written(names.getFamily(), names.getSize(), ".dock-item", ".dock-item:focused", ".look-picture", ".look-picture:focused")
                + written(names.getFamily(), named(14, true).getSize(), ".look-name")
                + ".dressed .dock-item-on, .dressed .dock-item-on:focused { -fx-border-color: transparent transparent " + css(accent()) + " transparent; }\n";
    }

    /** The style sheet of a window that follows the look. */
    public String sheet() {
        String all = colours()
                + written(11, ".dock-item", ".dock-item:focused", ".look-picture", ".look-picture:focused")
                + written(11.5, ".look-choice", ".look-choice:focused", ".look-title", ".look-trouble", ".status-line .label", ".term-bar .button")
                + written(12, ".status-line .status-message", ".term-bar .term-fact", ".term-bar .term-window-quiet")
                + written(13, ".term-bar .term-window")
                + written(14, ".look-name")
                // The letters made of dots are the widest: in a small window the next size below that is sharp.
                + (letters == Letters.DOTS ? written(11, ".look-narrow .look-choice", ".look-narrow .look-choice:focused", ".look-narrow .look-title") : "")
                + ".dressed .dock, .look-tray.dressed { -fx-border-width: " + (frame == Frame.STICKER ? 2 : frame == Frame.DOTS ? (int) Dress.DOT : 1) + "; -fx-border-style: "
                + (frame == Frame.LETTERS ? "segments(5, 4)" : "solid") + "; }\n"
                + switch (frame) {
                    case ROUNDED -> round();
                    case CUT -> tall();
                    case HAUNTED -> ".dressed .dock-item-on, .dressed .dock-item-on:focused { -fx-border-color: transparent transparent " + css(accent()) + " transparent; }\n";
                    default -> "";
                };
        return "data:text/css;base64," + Base64.getEncoder().encodeToString(all.getBytes(StandardCharsets.UTF_8));
    }
}
