package com.kubo.i18n;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import static com.kubo.i18n.Words.t;

/**
 * What Kubo says, in the language chosen.
 *
 * <p>The English text is written in the code, where it is read, and is its own key: {@code t("connect")}. French
 * comes from {@code fr.json}, written in French rather than translated word for word. A text with no French yet is
 * shown in English, so a screen is never left with a hole in it.
 *
 * <p>Values go in through {@code {0}}, {@code {1}}: the words can then move around them, which French needs. Only
 * what Kubo says changes language. Commands, paths, names and whatever the server prints are shown as they are.
 */
public final class Words {

    public enum Language {
        ENGLISH("en", "english"),
        FRENCH("fr", "français");

        private final String code;
        private final String name;

        Language(String code, String name) {
            this.code = code;
            this.name = name;
        }

        public String code() {
            return code;
        }

        /** Its name, in itself. */
        public String nativeName() {
            return name;
        }

        static Language of(String code) {
            return "fr".equalsIgnoreCase(code == null ? "" : code.strip()) ? FRENCH : ENGLISH;
        }
    }

    /** Where the choice is kept: a word, nothing else. */
    static final Path CHOICE = Path.of(System.getProperty("user.home"), ".kubo", "language");

    private static volatile Language current;
    private static volatile Map<String, String> french;

    private Words() {
    }

    /** The text in the language chosen; the English one when it has no translation yet. */
    public static String t(String english) {
        if (english == null || language() == Language.ENGLISH) {
            return english;
        }
        String said = dictionary().get(english);
        return said == null || said.isEmpty() ? english : said;
    }

    /** The same, with {@code {0}}, {@code {1}}… filled in after the words are chosen. */
    public static String t(String english, Object... values) {
        return fill(t(english), values);
    }

    /** A word whose meaning depends on where it appears, with the same English fallback. */
    public static String context(String context, String english) {
        if (language() == Language.ENGLISH) {
            return english;
        }
        return dictionary().getOrDefault(context + "::" + english, t(english));
    }

    /** The same, with its values filled in once the words are chosen. */
    public static String context(String context, String english, Object... values) {
        return fill(context(context, english), values);
    }

    /** True while Kubo speaks French: for what is written differently rather than with other words, like 8,0 Go. */
    public static boolean french() {
        return language() == Language.FRENCH;
    }

    /** The language chosen: the one picked in Kubo, or else this computer's. */
    public static Language language() {
        Language chosen = current;
        if (chosen == null) {
            // Through use(), so a preview rendered with KUBO_PREVIEW_LANG speaks that language too.
            use(read());
            chosen = current;
        }
        return chosen;
    }

    /** Picks a language and keeps the choice. Screens built from now on speak it. */
    public static void choose(Language language) {
        Objects.requireNonNull(language, "language");
        current = language;
        try {
            Files.createDirectories(CHOICE.getParent());
            Files.writeString(CHOICE, language.code() + "\n", StandardCharsets.US_ASCII);
        } catch (IOException notKept) {
            // Spoken for this run; the next start falls back to the computer's language.
        }
    }

    /** For tests and previews: a language for this run only, nothing written. */
    public static void use(Language language) {
        // Pictures for the English pages are rendered with KUBO_PREVIEW_LANG=en, whatever a preview asks for.
        String wanted = System.getenv("KUBO_PREVIEW_LANG");
        current = "en".equalsIgnoreCase(wanted) ? Language.ENGLISH : "fr".equalsIgnoreCase(wanted) ? Language.FRENCH
                : Objects.requireNonNull(language, "language");
        if ("en".equalsIgnoreCase(wanted)) {
            java.util.Locale.setDefault(java.util.Locale.US);
        } else if ("fr".equalsIgnoreCase(wanted)) {
            java.util.Locale.setDefault(java.util.Locale.FRANCE);
        }
    }

    /** Puts the values in place of {0}, {1}…, left as they are when there is no value for them. */
    static String fill(String text, Object... values) {
        if (values == null || values.length == 0 || text.indexOf('{') < 0) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{') {
                int close = text.indexOf('}', i);
                if (close > i + 1) {
                    String inside = text.substring(i + 1, close);
                    if (inside.chars().allMatch(Character::isDigit) && inside.length() <= 2) {
                        int index = Integer.parseInt(inside);
                        if (index < values.length) {
                            out.append(values[index]);
                            i = close;
                            continue;
                        }
                    }
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static Language read() {
        // Set by the build for its tests, so they read English whatever this computer speaks or was told.
        String forced = System.getProperty("kubo.language");
        if (forced != null && !forced.isBlank()) {
            return Language.of(forced);
        }
        try {
            if (Files.isRegularFile(CHOICE)) {
                return Language.of(Files.readString(CHOICE, StandardCharsets.US_ASCII));
            }
        } catch (IOException | RuntimeException unreadable) {
            // English, then.
        }
        // English until the French is complete: a screen half in each language is worse than one in English. Set
        // FOLLOW_THE_COMPUTER to true once every screen speaks French, and a French Windows opens Kubo in French.
        return FOLLOW_THE_COMPUTER ? Language.of(Locale.getDefault().getLanguage()) : Language.ENGLISH;
    }

    /** Whether a computer set to French opens Kubo in French without being asked. Off while the French is partial. */
    static final boolean FOLLOW_THE_COMPUTER = false;

    static Map<String, String> dictionary() {
        Map<String, String> loaded = french;
        if (loaded == null) {
            synchronized (Words.class) {
                loaded = french;
                if (loaded == null) {
                    loaded = load();
                    french = loaded;
                }
            }
        }
        return loaded;
    }

    private static Map<String, String> load() {
        try (InputStream in = Words.class.getResourceAsStream("fr.json")) {
            if (in == null) {
                return Map.of();
            }
            return Map.copyOf(new ObjectMapper().readValue(in, new TypeReference<Map<String, String>>() { }));
        } catch (IOException e) {
            return Map.of();
        }
    }
}
