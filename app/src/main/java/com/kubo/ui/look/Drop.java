package com.kubo.ui.look;

import com.kubo.i18n.Words;
import javafx.scene.image.Image;
import javafx.scene.paint.Color;

import java.util.function.Supplier;

/** The pictures to choose from, in the order they are shown. */
enum Drop {
    KUBO("kubo", "#a736ff"), NIGHT("night", "#a736ff"), CAT("cat", "#ffffff"), SNOW("penguin", "#6fb9ff"), SHELL("shell", "#4fd08a"), ASCII("ascii", "#35c9c0"), FUJI("Fuji", "#ff6f91"),
    PLANET("planet", "#6d83ff"), CITY("city", "#4f8dff"), MACOS("macOS", "#0a84ff"), GEMMIE("Gemmie", "#f0ede6"), CREEPY("creepy", "#e6dfcf"), PLAIN("plain", "#a736ff"),
    IMAGE("my image", "#a736ff");

    private final String name;
    private final Color ink;

    Drop(String name, String ink) {
        this.name = name;
        this.ink = Color.web(ink);
    }

    /** What it is kept as. */
    String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    static Drop of(String key) {
        for (Drop one : values()) {
            if (one.key().equals(key)) {
                return one;
            }
        }
        return KUBO;
    }

    String words() {
        return Words.context("backdrop", name);
    }

    /** The colour that goes with it. */
    Color ink() {
        return ink;
    }

    /** Whether each sign has a colour of its own with it, until the user says otherwise. */
    boolean coloured() {
        return this == KUBO || this == MACOS;
    }

    /**
     * What goes with it on the page: its colours, its letters, its panes and its signs.
     *
     * @param coloured whether each sign has a colour of its own
     */
    Style style(Color ink, boolean coloured) {
        return switch (this) {
            case KUBO -> Style.pane(ink, coloured);
            case NIGHT, PLAIN, IMAGE -> Style.glass(ink, coloured);
            case CAT -> Style.sticker(ink, coloured);
            case SNOW -> Style.snow(ink, coloured);
            case SHELL -> Style.shell(ink, coloured);
            case ASCII -> Style.letters(ink, coloured);
            case FUJI -> Style.dots(Color.web("#0b0a14"), Color.web("#fff6ea"), ink, coloured);
            case PLANET -> Style.dots(Color.web("#07070d"), Color.web("#fdfdff"), ink, coloured);
            case CITY -> Style.dots(Color.web("#080913"), Color.web("#f7f8ff"), ink, coloured);
            case MACOS -> Style.rounded(ink, coloured);
            case GEMMIE -> Style.cut(ink, coloured);
            case CREEPY -> Style.haunted(ink, coloured);
        };
    }

    /** @param image the user's own, null while there is none */
    Backdrop make(Look look, Image image, Supplier<Facts> facts) {
        return switch (this) {
            case KUBO -> new KuboDrop();
            case NIGHT -> new NightDrop();
            case CAT -> new CatDrop();
            case SNOW -> new SnowDrop();
            case SHELL -> new ShellDrop(facts);
            case ASCII -> new AsciiDrop();
            case FUJI -> new FujiDrop();
            case PLANET -> new PlanetDrop();
            case CITY -> new CityDrop();
            case MACOS -> new WavesDrop();
            case GEMMIE -> new SlashDrop();
            case CREEPY -> new HauntDrop();
            case PLAIN -> new PlainDrop();
            case IMAGE -> new ImageDrop(image, look.blur(), look.dark());
        };
    }
}
