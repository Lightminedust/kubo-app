package com.kubo.ui.look;

import javafx.scene.paint.Color;

/**
 * What a backdrop is drawn on: the whole of it, and the part of it nothing stands on, where its subject goes.
 *
 * @param x     where the free part begins, and {@code y}, {@code wide} and {@code tall} how large it is
 * @param ink   the colour of the theme
 * @param lit   what the cursor of the logo is lit with now: that colour, or the one of what is said
 * @param scale how many dots of the screen one of its points has
 * @param small whether it is only a small picture to choose from
 */
public record Ground(double w, double h, double x, double y, double wide, double tall, Color ink, Color lit, double scale, boolean small) {

    public Ground(double w, double h, double x, double y, double wide, double tall, Color ink, double scale, boolean small) {
        this(w, h, x, y, wide, tall, ink, ink, scale, small);
    }

    Ground lit(Color lit) {
        return new Ground(w, h, x, y, wide, tall, ink, lit, scale, small);
    }

    double cx() {
        return x + wide / 2;
    }

    double cy() {
        return y + tall / 2;
    }
}
