package com.kubo.ui.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.paint.Color;
import javafx.scene.paint.LinearGradient;
import org.junit.jupiter.api.Test;

/** The colours of a screen in each look: they change, what they say does not. */
class DyeTest {

    /** Each theme with the signs it has by itself, all in colours, and all in one. */
    static List<Style> all() {
        List<Style> all = new ArrayList<>();
        for (Drop drop : Drop.values()) {
            all.add(drop.style(drop.ink(), true));
            all.add(drop.style(drop.ink(), false));
            all.add(drop.style(Color.web("#a736ff"), false));
        }
        all.removeIf(Style.KUBO::equals);
        return all;
    }

    /** How far apart two hues are, round the circle. */
    private static double apart(Color one, Color other) {
        double way = Math.abs(one.getHue() - other.getHue()) % 360;
        return Math.min(way, 360 - way);
    }

    /** How much light a colour gives, as the eye has it. */
    private static double light(Color colour) {
        return 0.2126 * linear(colour.getRed()) + 0.7152 * linear(colour.getGreen()) + 0.0722 * linear(colour.getBlue());
    }

    private static double linear(double part) {
        return part <= 0.04045 ? part / 12.92 : Math.pow((part + 0.055) / 1.055, 2.4);
    }

    @Test
    void nothingChangesInTheLookOfKubo() {
        assertNull(Dye.of(Style.KUBO));
        assertEquals("-fx-fill: #35e8ff;", Sheets.alone("-fx-fill: #35e8ff;", Style.KUBO));
    }

    @Test
    void whatIsWrongStaysRedAndWhatHasToBeLookedAtStaysAmber() {
        for (Style style : all()) {
            Dye dye = Dye.of(style);
            for (Color red : List.of(MapSigns.ALERT, FineSigns.FAULT)) {
                assertTrue(apart(dye.of(red), MapSigns.ALERT) < 26 && dye.of(red).getSaturation() > 0.4, style + " " + dye.of(red));
            }
            assertTrue(apart(dye.of(MapSigns.AMBER), MapSigns.AMBER) < 12 && dye.of(MapSigns.AMBER).getSaturation() > 0.5, style + " " + dye.of(MapSigns.AMBER));
            assertTrue(apart(dye.of(MapSigns.GREEN), MapSigns.GREEN) < 40, style + " " + dye.of(MapSigns.GREEN));
        }
    }

    @Test
    void theRedThatOnlyNamesThingsIsTheColourOfTheLook() {
        for (Style style : all()) {
            Color its = Dye.of(style).named().of(Color.web("#ff2d55"));
            if (style.frame() != Style.Frame.PANE) {
                assertTrue(Math.abs(its.getRed() - style.ink().getRed()) + Math.abs(its.getGreen() - style.ink().getGreen())
                        + Math.abs(its.getBlue() - style.ink().getBlue()) < 0.02, style + " " + its);
            }
        }
    }

    @Test
    void inOneColourNothingElseIsLeftButTheThreeThatSayHowSomethingIs() {
        Style violet = Drop.SHELL.style(Color.web("#a736ff"), false);
        for (Color one : List.of(MapSigns.CYAN, MapSigns.SAPPHIRE, MapSigns.VIOLET, MapSigns.MAGENTA)) {
            assertTrue(apart(Dye.of(violet).of(one), violet.ink()) < 25, one + " became " + Dye.of(violet).of(one));
        }
        Style white = Drop.CAT.style(Drop.CAT.ink(), false);
        for (Color one : List.of(MapSigns.CYAN, MapSigns.SAPPHIRE, MapSigns.VIOLET, MapSigns.MAGENTA)) {
            assertTrue(Dye.of(white).of(one).getSaturation() < 0.12, one + " became " + Dye.of(white).of(one));
        }
    }

    @Test
    void wordsAreReadOnTheGroundOfEachLook() {
        for (Style style : all()) {
            Dye dye = Dye.of(style);
            double ground = light(dye.of(Flow.WELL));
            assertTrue(ground < 0.03, style + " is dark: " + ground);
            double before = 0;
            for (Color one : List.of(Flow.QUIET, Flow.MUTED, MapSigns.DIM, Flow.TEXT)) {
                double contrast = (light(dye.of(one)) + 0.05) / (ground + 0.05);
                assertTrue(contrast > 2.6, one + " in " + style + ": " + contrast);
                assertTrue(contrast >= before - 0.01, "what is read first is the lightest in " + style);
                before = contrast;
            }
        }
    }

    @Test
    void halfOfAColourStaysHalfOfIt() {
        for (Style style : all()) {
            Color faint = Dye.of(style).of(Color.web("#35e8ff", 0.25));
            Color full = Dye.of(style).of(Color.web("#35e8ff"));
            assertEquals(0.25 * full.getOpacity(), faint.getOpacity(), 0.004);
            assertEquals(full.getRed(), faint.getRed(), 0.004);
        }
    }

    @Test
    void whatRunsFromOneColourToAnotherStillDoes() {
        Style style = Drop.FUJI.style(Drop.FUJI.ink(), true);
        LinearGradient its = (LinearGradient) Dye.of(style).of(LinearGradient.valueOf("linear-gradient(to right, #35e8ff 0%, #ffb347 100%)"));
        assertEquals(Dye.of(style).of(Color.web("#35e8ff")), its.getStops().getFirst().getColor());
        assertEquals(Dye.of(style).of(Color.web("#ffb347")), its.getStops().getLast().getColor());
        assertSame(Dye.of(style), Dye.of(Drop.FUJI.style(Drop.FUJI.ink(), true)), "worked out once for each look");
    }
}
