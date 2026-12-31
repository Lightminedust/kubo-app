package com.kubo.ui.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The style sheet of Kubo in each look: all its rules, none of its colours. */
class SheetsTest {

    private static String kubo;

    @BeforeAll
    static void read() throws IOException {
        try (InputStream its = Sheets.class.getResourceAsStream("/com/kubo/ui/kubo.css")) {
            kubo = new String(its.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static int count(String what, String in) {
        Matcher all = Pattern.compile(what).matcher(in.replaceAll("(?s)/\\*.*?\\*/", ""));
        int many = 0;
        while (all.find()) {
            many++;
        }
        return many;
    }

    @Test
    void everyRuleIsThereAndNoColourOfKuboIsLeft() {
        for (Style style : DyeTest.all()) {
            String its = Sheets.turned(kubo, style);
            assertTrue(count("\\{", its) >= count("\\{", kubo), "a rule was lost in " + style);
            assertEquals(count("\\{", its), count("}", its));
            assertEquals(0, count("#[0-9a-fA-F]{3,8}\\b", its), "a colour was left in " + style);
        }
    }

    @Test
    void theLettersAreThoseOfTheLook() {
        String dots = Sheets.turned(kubo, Drop.FUJI.style(Drop.FUJI.ink(), true));
        assertTrue(dots.contains("-fx-font-family: \"" + Letters.DOTS.family() + "\""));
        // The dot of a port is no letter, and the text of a file stands in columns: each look has those of Kubo.
        assertTrue(dots.contains(".root .editor-area-coloured { -fx-font-family: \"" + Letters.CONSOLE.family() + "\""));
        assertEquals(2, count("-fx-font-family: \"" + Letters.CONSOLE.family() + "\"", dots));
    }

    @Test
    void whatIsPickedInAFieldIsRead() {
        Pattern behind = Pattern.compile("-fx-highlight-fill: rgba\\((\\d+), (\\d+), (\\d+), 1\\.000\\)");
        for (Style style : DyeTest.all()) {
            Matcher its = behind.matcher(Sheets.turned(kubo, style));
            int seen = 0;
            while (its.find()) {
                Color colour = Color.rgb(Integer.parseInt(its.group(1)), Integer.parseInt(its.group(2)), Integer.parseInt(its.group(3)));
                assertTrue(Sheets.contrast(style.text(), colour) >= 4.3, its.group() + " in " + style);
                seen++;
            }
            assertEquals(count("-fx-highlight-fill", kubo), seen, style.toString());
        }
    }

    @Test
    void passwordsHaveSmallDotsWhereTheLettersHaveNoLargeOne() {
        for (Style style : DyeTest.all()) {
            boolean small = Sheets.turned(kubo, style).contains("-fx-skin: \"" + SmallDots.class.getName() + "\"");
            assertEquals(style.letters().proportional() || style.letters() == Letters.DOTS, small, style.toString());
        }
    }

    @Test
    void whatStandsInColumnsKeepsThemWhereTheLettersAreNotAllAsWide() {
        int seen = 0;
        for (Drop drop : Drop.values()) {
            Style style = drop.style(drop.ink(), true);
            String its = Sheets.turned(kubo, style);
            for (String one : List.of(".text-area", ".diff-line", ".command-out")) {
                boolean kept = Pattern.compile("\\.root " + Pattern.quote(one) + "\\b[^{]*\\{ -fx-font-family: \"" + Pattern.quote(Letters.CONSOLE.family()) + "\"").matcher(its).find();
                assertEquals(style.letters().proportional(), kept, one + " in " + drop.key());
            }
            seen += style.letters().proportional() ? 1 : 0;
        }
        assertTrue(seen >= 5, "looks with such letters: " + seen);
    }

    @Test
    void redStaysRedOnlyWhereSomethingIsWrong() {
        Style violet = Drop.SHELL.style(Color.web("#a736ff"), false);
        String its = Sheets.turned(".journal-error { -fx-text-fill: #ff2d55; }\n.kcard-badge { -fx-background-color: #ff2d55; }", violet);
        String[] rules = its.split("}");
        assertTrue(rules[0].contains(Sheets.css(Dye.of(violet).of(Color.web("#ff2d55")))), rules[0]);
        assertTrue(rules[1].contains(Sheets.css(violet.ink())), rules[1]);
    }

    @Test
    void aRuleOfOneNodeFollowsToo() {
        Style shell = Drop.SHELL.style(Drop.SHELL.ink(), true);
        String its = Sheets.alone("-fx-background-color: #0b0b11; -fx-padding: 14; -fx-font-size: 12px; -fx-background-radius: 6;", shell);
        assertFalse(its.contains("#0b0b11"));
        assertTrue(its.contains("-fx-padding: 14;"), "what is no colour stays: " + its);
        assertTrue(its.contains("-fx-background-radius: 0"), "its corners are square: " + its);
        assertEquals("", Sheets.alone("", shell));
    }

    @Test
    void whatIsWrittenInHalfOfAColourIsSo() {
        String its = Sheets.turned(".a { -fx-background-color: rgba(53, 232, 255, 0.10), #35e8ff80; }", Drop.PLANET.style(Drop.PLANET.ink(), true));
        assertEquals(1, count("0\\.100\\)", its.substring(0, its.indexOf('}'))), its);
        assertEquals(1, count("0\\.502\\)", its.substring(0, its.indexOf('}'))), its);
    }
}
