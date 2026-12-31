package com.kubo.ui.look;

import com.kubo.ui.FineSigns;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a look is written with. A size is always the one the letters of Kubo would have: each of the others has its own way of looking as
 * large as they do.
 */
public enum Letters {

    /** Those of Kubo itself. */
    CONSOLE("Consolas", "", 1.2),
    /** Round and soft. */
    ROUND("Varela Round", "VarelaRound-Regular", 1.24),
    /** Those of an editor. */
    CODE("JetBrains Mono", "JetBrainsMono", 1.32),
    /** Made of dots, as on the first screens. */
    DOTS("VT323", "VT323-Regular", 0.86),
    /** Even and quiet, those of a system of today. */
    INTER("Kubo Inter", "KuboInter-Regular", 1.25),
    /** A little wider, for what stands under a tall title. */
    JAKARTA("Kubo Jakarta", "KuboJakarta-Regular", 1.27),
    /** Of an old typewriter whose ribbon is worn. */
    TYPED("Kubo Elite", "KuboElite-Regular", 1.24);

    /** Tall and narrow, and nothing but capitals. */
    private static final String TALL = "Bebas Neue";
    private static Boolean tall;

    /** What Kubo itself is written with, on each system. */
    private static final Set<String> OURS = new HashSet<>(List.of("Consolas", "Monospaced", "Cascadia Mono", FineSigns.plain(12).getFamily()));

    private final String family;
    private final String file;
    private final double apart;
    private final Map<Double, Font> fonts = new HashMap<>();
    private final Map<Double, Font> closer = new HashMap<>();
    private final Map<Double, Font> strong = new HashMap<>();
    private final Map<Double, Font> closerStrong = new HashMap<>();
    private Boolean there;

    Letters(String family, String file, double apart) {
        this.family = family;
        this.file = file;
        this.apart = apart;
    }

    /** Its file is read the first time something is written with it. */
    private boolean there() {
        if (there == null) {
            there = !file.isEmpty() && read(file) && (!heavy() || read(file.replace("Regular", "Bold")));
        }
        return there;
    }

    private static boolean read(String file) {
        try (InputStream its = Letters.class.getResourceAsStream("/com/kubo/ui/fonts/" + file + ".ttf")) {
            return its != null && Font.loadFont(its, 12) != null;
        } catch (IOException e) {
            System.getLogger(Letters.class.getName()).log(System.Logger.Level.WARNING, "The letters were not read: " + file, e);
            return false;
        }
    }

    /** Whether they have a bold of their own. */
    private boolean heavy() {
        return this == INTER || this == JAKARTA;
    }

    /** Whether they are not all as wide: what stands in columns is not written with them. */
    boolean proportional() {
        return this == ROUND || this == INTER || this == JAKARTA || this == TYPED;
    }

    /** The tall ones, as large as that; null where they cannot be read. They have no small letters: never for what a server calls something. */
    static synchronized Font tall(double size) {
        if (tall == null) {
            tall = read("BebasNeue-Regular");
        }
        return tall ? Font.font(TALL, size) : null;
    }

    /** How large these are to look as large as that. */
    double its(double size) {
        return switch (this) {
            case CONSOLE -> size;
            case ROUND -> size * 1.02;
            case CODE -> size * 0.92;
            // Only where each is a whole number of dots wide are they sharp: at 16 a "c" closes into an "o".
            case DOTS -> size < 11.2 ? 15 : size < 17.5 ? 20 : size < 25 ? 30 : 40;
            case INTER -> size * 0.98;
            case JAKARTA -> size * 0.96;
            case TYPED -> size * 1.03;
        };
    }

    /** The same where many words stand close to each other, as on a map: none of them may need more room than those of Kubo. */
    double close(double size) {
        return switch (this) {
            case CONSOLE -> size;
            case ROUND -> size;
            case CODE -> size * 0.915;
            case DOTS -> size < 14.6 ? 15 : size < 19 ? 20 : size < 27 ? 30 : 40;
            case INTER -> size;
            case JAKARTA -> size * 0.94;
            case TYPED -> size;
        };
    }

    /** How much more room small words need than in those of Kubo. */
    public double room() {
        return this == DOTS ? 1.04 : 1;
    }

    /** These letters in the place of those of Kubo, as large; what is written in others stays as it is. */
    synchronized Font instead(Font font) {
        if (this == CONSOLE || !there()) {
            return font;
        }
        if (!OURS.contains(font.getFamily())) {
            return font;
        }
        return heavy() && font.getStyle().contains("Bold") ? closerStrong.computeIfAbsent(font.getSize(), size -> Font.font(family, FontWeight.BOLD, close(size)))
                : closer.computeIfAbsent(font.getSize(), size -> Font.font(family, close(size)));
    }

    /** The same for a text whose letters stand in columns: those that are not as wide as Kubo's would leave them. */
    Font columns(Font font) {
        return this == CODE ? instead(font) : font;
    }

    public synchronized Font plain(double size) {
        return fonts.computeIfAbsent(size, one -> there() ? Font.font(family, its(one)) : FineSigns.plain(one));
    }

    /** Those that have no bold stand out by their size. */
    public synchronized Font bold(double size) {
        return this == CONSOLE ? FineSigns.bold(size) : heavy() && there() ? strong.computeIfAbsent(size, one -> Font.font(family, FontWeight.BOLD, its(one))) : plain(size);
    }

    /** From one line to the next. */
    public double line(double size) {
        return Math.round((there() ? its(size) : size) * (there() ? apart : CONSOLE.apart));
    }

    /** A round dot among words, the largest these have themselves. */
    public String dot() {
        return this == ROUND || this == DOTS || this == TYPED ? "\u2022" : "\u25cf";
    }

    /** What a style sheet calls it. */
    String family() {
        return there() ? family : FineSigns.plain(12).getFamily();
    }
}
