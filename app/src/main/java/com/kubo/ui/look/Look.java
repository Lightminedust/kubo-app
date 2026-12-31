package com.kubo.ui.look;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * What the home looks like, as the user chose it.
 *
 * @param backdrop the picture behind it, by the name of a {@link Drop}
 * @param ink      the colour of the theme, "#rrggbb"; empty for the one that goes with the picture
 * @param signs    {@link #WHITE} for all of them, {@link #COLOURED} for a colour of its own each; empty for what goes with the picture
 * @param still    whether nothing moves in the picture
 * @param image    the file of the user's own picture, empty while there is none
 * @param quiet    whether the picture says nothing of the server
 * @param blur     how blurred that one is, from 0 to 1, and {@code dark} how much darker
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Look(String backdrop, String ink, @JsonAlias("coloured") String signs, boolean still, boolean quiet, String image, double blur, double dark) {

    static final String WHITE = "white";
    static final String COLOURED = "coloured";
    static final Look FIRST = new Look(Drop.KUBO.key(), "", "", false, false, "", 0, 0.2);

    public Look {
        backdrop = Drop.of(backdrop).key();
        ink = ink != null && ink.matches("#[0-9a-fA-F]{6}") ? ink : "";
        // It was only whether they are coloured, once.
        signs = COLOURED.equals(signs) || "true".equals(signs) ? COLOURED : WHITE.equals(signs) ? WHITE : "";
        image = image == null ? "" : image;
        blur = Double.isFinite(blur) ? Math.max(0, Math.min(1, blur)) : 0;
        dark = Double.isFinite(dark) ? Math.max(0, Math.min(1, dark)) : 0;
    }

    /** Whether the picture has the system of the server and its figures written on it. */
    public boolean written() {
        return backdrop.equals(Drop.SHELL.key());
    }

    /** Whether each sign has a colour of its own. */
    public boolean coloured() {
        return signs.isEmpty() ? Drop.of(backdrop).coloured() : signs.equals(COLOURED);
    }

    Look on(Drop drop) {
        return new Look(drop.key(), ink, signs, still, quiet, image, blur, dark);
    }

    Look ink(String ink) {
        return new Look(backdrop, ink, signs, still, quiet, image, blur, dark);
    }

    Look signs(String signs) {
        return new Look(backdrop, ink, signs, still, quiet, image, blur, dark);
    }

    /** What goes with the picture is no choice: the next picture has its own again. */
    Look coloured(boolean coloured) {
        return signs(coloured == Drop.of(backdrop).coloured() ? "" : coloured ? COLOURED : WHITE);
    }

    Look still(boolean still) {
        return new Look(backdrop, ink, signs, still, quiet, image, blur, dark);
    }

    Look quiet(boolean quiet) {
        return new Look(backdrop, ink, signs, still, quiet, image, blur, dark);
    }

    /** With this file as the user's own picture, shown at once. */
    Look image(String file) {
        return new Look(Drop.IMAGE.key(), ink, signs, still, quiet, file, blur, dark);
    }

    Look blur(double blur) {
        return new Look(backdrop, ink, signs, still, quiet, image, blur, dark);
    }

    Look dark(double dark) {
        return new Look(backdrop, ink, signs, still, quiet, image, blur, dark);
    }
}
