package com.kubo.ui.look;

import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

/** The pictures made of dots, while a window opens: it is then smaller than what will stand in it. */
class DottedTest {

    @Test
    void theFreePartMayGoOnUnderTheFootOfTheWindow() {
        for (Dotted one : List.of(new FujiDrop(), new PlanetDrop(), new CityDrop())) {
            for (int tall : new int[]{1, 30, 90, 200}) {
                one.wide = 160;
                one.tall = tall;
                one.x = 40;
                one.y = 12;
                one.w = 80;
                one.h = 140;
                one.tones = new float[one.wide * tall];
                one.over = new int[one.wide * tall];
                String what = one.getClass().getSimpleName() + ", " + tall + " dots tall";
                assertDoesNotThrow(() -> {
                    one.prepare(new Ground(480, tall * 3, 120, 36, 240, 420, Color.web("#ff6f91"), 2, false));
                    for (int second = 0; second < 90; second += 3) {
                        one.paint(second);
                    }
                }, what);
            }
        }
    }
}
