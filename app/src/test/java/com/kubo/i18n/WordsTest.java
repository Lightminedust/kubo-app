package com.kubo.i18n;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WordsTest {

    /** {@code t("...")}, its text a literal or literals joined with {@code +}, the way every text is handed over. */
    private static final Pattern CALL = Pattern.compile(
            "(?<![\\w.])(?:Words\\.)?t\\(\\s*(\"(?:[^\"\\\\]|\\\\.)*\"(?:\\s*\\+\\s*\"(?:[^\"\\\\]|\\\\.)*\")*)");
    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final Pattern PLACE = Pattern.compile("\\{\\d{1,2}}");
    private static final Pattern CONTEXT = Pattern.compile(
            "Words\\.context\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*,\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    @AfterEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    @Test
    void englishIsTheTextItselfAndFrenchComesFromTheDictionary() {
        Words.use(Words.Language.ENGLISH);
        assertEquals("connect", Words.t("connect"));

        Words.use(Words.Language.FRENCH);
        assertEquals(Words.dictionary().get("connect"), Words.t("connect"));
        assertEquals("not in the dictionary yet", Words.t("not in the dictionary yet"),
                "a text with no french yet stays in english rather than leave a hole");
    }

    @Test
    void valuesGoWhereTheWordsPutThem() {
        assertEquals("3 of 5 up", Words.fill("{0} of {1} up", 3, 5));
        assertEquals("5 : 3", Words.fill("{1} : {0}", 3, 5));
        assertEquals("l'hôte {0}", Words.fill("l'hôte {0}"), "an apostrophe is only an apostrophe");
        assertEquals("{x} stays", Words.fill("{x} stays", 1));
    }

    @Test
    void everyTextHandedOverHasItsFrenchWithTheSameValues() throws IOException {
        Map<String, String> french = Words.dictionary();
        List<String> missing = new ArrayList<>();
        List<String> mismatched = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                String source = Files.readString(file);
                Matcher call = CALL.matcher(source);
                while (call.find()) {
                    StringBuilder joined = new StringBuilder();
                    Matcher part = LITERAL.matcher(call.group(1));
                    while (part.find()) {
                        joined.append(unescape(part.group(1)));
                    }
                    String english = joined.toString();
                    String said = french.get(english);
                    if (said == null || said.isBlank()) {
                        missing.add(file.getFileName() + ": " + english);
                    } else if (!places(english).equals(places(said))) {
                        mismatched.add(file.getFileName() + ": " + english + "  ->  " + said);
                    }
                }
                Matcher context = CONTEXT.matcher(source);
                while (context.find()) {
                    String key = unescape(context.group(1)) + "::" + unescape(context.group(2));
                    if (french.getOrDefault(key, "").isBlank()) {
                        missing.add(file.getFileName() + ": " + key);
                    }
                }
            }
        }
        assertTrue(missing.isEmpty(), "no french for:\n" + String.join("\n", missing));
        assertTrue(mismatched.isEmpty(), "not the same values:\n" + String.join("\n", mismatched));
    }

    @Test
    void everyWordTheScriptToolsHandOverHasItsFrench() {
        Map<String, String> french = Words.dictionary();
        TreeSet<String> words = new TreeSet<>(com.kubo.shell.ShellCompletion.hints());
        words.addAll(com.kubo.shell.ShellSecrets.kinds());
        for (String interpreter : List.of("bash", "sh")) {
            for (com.kubo.shell.ShellRecipes.Recipe recipe : com.kubo.shell.ShellRecipes.all(interpreter, "job.sh")) {
                words.add(recipe.title());
                recipe.fields().forEach(field -> words.add(field.label()));
            }
        }
        List<String> missing = words.stream().filter(word -> french.getOrDefault(word, "").isBlank()).toList();
        assertTrue(missing.isEmpty(), "no french for:\n" + String.join("\n", missing));
    }

    @Test
    void everyWordTheConfigurationToolsHandOverHasItsFrench() {
        Map<String, String> french = Words.dictionary();
        TreeSet<String> words = new TreeSet<>(com.kubo.conf.ConfWords.hints());
        words.addAll(com.kubo.conf.ConfReading.secretKinds());
        words.addAll(com.kubo.conf.ConfRecipes.words());
        words.addAll(com.kubo.conf.ConfApply.planWords());
        words.addAll(com.kubo.conf.ConfApply.lockoutWords());
        com.kubo.conf.ConfReading.verbWords().forEach(verb -> words.add("conf::" + verb));
        com.kubo.conf.ConfReading.factWords().forEach(fact -> words.add("conf::" + fact));
        List<String> missing = words.stream().filter(word -> french.getOrDefault(word, "").isBlank()).toList();
        assertTrue(missing.isEmpty(), "no french for:\n" + String.join("\n", missing));
    }

    private static TreeSet<String> places(String text) {
        TreeSet<String> found = new TreeSet<>();
        Matcher place = PLACE.matcher(text);
        while (place.find()) {
            found.add(place.group());
        }
        return found;
    }

    /** A Java string literal as the program sees it. */
    private static String unescape(String literal) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < literal.length(); i++) {
            char c = literal.charAt(i);
            if (c != '\\' || i + 1 >= literal.length()) {
                out.append(c);
                continue;
            }
            char next = literal.charAt(++i);
            switch (next) {
                case 'n' -> out.append('\n');
                case 't' -> out.append('\t');
                case 'u' -> {
                    out.append((char) Integer.parseInt(literal.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> out.append(next);
            }
        }
        return out.toString();
    }
}
