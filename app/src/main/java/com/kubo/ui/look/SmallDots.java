package com.kubo.ui.look;

import javafx.scene.control.TextField;
import javafx.scene.control.skin.TextFieldSkin;

/** What hides a password where the letters have no large dot: the one that others would lend them is far too large. */
public final class SmallDots extends TextFieldSkin {

    public SmallDots(TextField field) {
        super(field);
    }

    @Override
    protected String maskText(String words) {
        return "\u2022".repeat(words.length());
    }
}
