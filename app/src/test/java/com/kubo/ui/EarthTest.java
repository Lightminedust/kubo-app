package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class EarthTest {

    /** How much of the disc in sight is land, with this longitude in front. */
    private static double land(double longitude) {
        double all = 0;
        for (double[] ring : Earth.lands()) {
            for (double[][] face : Earth.seen(ring, longitude).faces()) {
                all += area(face);
            }
        }
        return all / Math.PI;
    }

    /** Positive when it turns left. */
    private static double area(double[][] face) {
        double twice = 0;
        for (int i = 0; i < face[0].length; i++) {
            int j = (i + 1) % face[0].length;
            twice += face[0][i] * face[1][j] - face[0][j] * face[1][i];
        }
        return twice / 2;
    }

    private static boolean onLand(double longitude) {
        return Earth.lands().stream().flatMap(ring -> Earth.seen(ring, longitude).faces().stream())
                .anyMatch(face -> holds(face, 0, 0));
    }

    private static boolean holds(double[][] face, double x, double y) {
        boolean in = false;
        int n = face[0].length;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            if (face[1][i] > y != face[1][j] > y && x < (face[0][j] - face[0][i]) * (y - face[1][i])
                    / (face[1][j] - face[1][i]) + face[0][i]) {
                in = !in;
            }
        }
        return in;
    }

    @Test
    void everyLandIsThereWithItsInsideOnTheLeft() {
        assertTrue(Earth.lands().size() > 30, "only " + Earth.lands().size());
        List<Double> turnedRight = new ArrayList<>();
        for (double[] ring : Earth.lands()) {
            for (int longitude = 0; longitude < 360; longitude += 5) {
                Earth.Seen seen = Earth.seen(ring, longitude);
                seen.faces().stream().map(EarthTest::area).filter(area -> area < -0.002).forEach(turnedRight::add);
            }
        }
        assertEquals(List.of(), turnedRight);
    }

    @Test
    void theLandsAreWhereTheyAre() {
        // Twenty degrees north: the Sahara, Arabia, India, Mexico; the Atlantic, the Pacific.
        for (int land : new int[]{0, 20, 45, 78, -102}) {
            assertTrue(onLand(land), "land at " + land);
        }
        for (int sea : new int[]{-40, -60, -150, 180, 150, 65}) {
            assertFalse(onLand(sea), "sea at " + sea);
        }
    }

    @Test
    void noLandAppearsOrGoesAtOnceWhileItTurns() {
        double before = land(0);
        for (double longitude = 0.5; longitude <= 360; longitude += 0.5) {
            double now = land(longitude);
            assertTrue(Math.abs(now - before) < 0.012, "from " + before + " to " + now + " at " + longitude);
            assertTrue(now > 0.04 && now < 0.62, now + " at " + longitude);
            before = now;
        }
    }

    @Test
    void nothingIsDrawnOutsideTheBall() {
        for (double[] ring : Earth.lands()) {
            for (int longitude = 0; longitude < 360; longitude += 9) {
                Earth.Seen seen = Earth.seen(ring, longitude);
                List<double[][]> all = new ArrayList<>(seen.faces());
                all.addAll(seen.coasts());
                for (double[][] line : all) {
                    for (int i = 0; i < line[0].length; i++) {
                        assertTrue(Math.hypot(line[0][i], line[1][i]) < 1.0001);
                    }
                }
            }
        }
    }
}
