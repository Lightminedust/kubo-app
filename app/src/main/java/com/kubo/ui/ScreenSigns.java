package com.kubo.ui;

import com.kubo.i18n.Words;
import javafx.scene.paint.Color;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** The sign and the colour of each screen, the same in every bar, map and log that names it. */
public final class ScreenSigns {

    /** @param key what the screen is called in the code, and the key of its name */
    public record Sign(String key, Glyph.Kind kind, Color ink) {
        /** The screen's name in the language spoken. */
        public String words() {
            return key.equals("connect") || key.equals("hardware") || key.equals("health") ? Words.t(key) : Words.context("screen", key);
        }
    }

    private static final Map<String, Sign> ALL = new LinkedHashMap<>();

    static {
        put("desktop", Glyph.Kind.TILES, MapSigns.HOUSE);
        put("server", Glyph.Kind.SERVER, MapSigns.GREEN);
        put("files", Glyph.Kind.FOLDER, MapSigns.SAPPHIRE);
        put("services", Glyph.Kind.PULSE, MapSigns.GREEN);
        put("apps", Glyph.Kind.WINDOW, MapSigns.CYAN);
        put("tasks", Glyph.Kind.CLOCK, MapSigns.AMBER);
        put("users", Glyph.Kind.PEOPLE, MapSigns.CYAN);
        put("network", Glyph.Kind.PORT, MapSigns.CYAN);
        put("docker", Glyph.Kind.CRATES, MapSigns.SAPPHIRE);
        put("databases", Glyph.Kind.DATABASE, FineSigns.VIOLET);
        put("redis", Glyph.Kind.DATABASE, FineSigns.VIOLET);
        put("github", Glyph.Kind.BRANCH, FineSigns.VIOLET);
        put("keys", Glyph.Kind.KEY, MapSigns.AMBER);
        put("servers", Glyph.Kind.LINKED, MapSigns.GREEN);
        put("kubernetes", Glyph.Kind.ARROWS, MapSigns.SAPPHIRE);
        put("machines", Glyph.Kind.LAPTOP, FineSigns.VIOLET);
        put("packages", Glyph.Kind.PACKAGE, MapSigns.AMBER);
        put("hardware", Glyph.Kind.WRENCH, MapSigns.CYAN);
        put("shell", Glyph.Kind.TERMINAL, MapSigns.GREEN);
        put("local", Glyph.Kind.LAPTOP, MapSigns.CYAN);
        put("logs", Glyph.Kind.LOG, MapSigns.GREEN);
        put("connect", Glyph.Kind.LAPTOP, MapSigns.CYAN);
    }

    private ScreenSigns() {
    }

    private static void put(String key, Glyph.Kind kind, Color ink) {
        ALL.put(key, new Sign(key, kind, ink));
    }

    /** The sign of a screen by its key or by the name its bar shows. */
    public static Sign of(String name) {
        String asked = name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
        Sign known = ALL.get(asked);
        if (known != null) {
            return known;
        }
        for (Sign one : ALL.values()) {
            if (asked.equals(Words.t(one.key())) || asked.equals(one.words())) {
                return one;
            }
        }
        return new Sign(asked, Glyph.Kind.TERMINAL, MapSigns.CYAN);
    }
}
