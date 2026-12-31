package com.kubo.ui.home;

import com.kubo.ui.Glyph;
import com.kubo.ui.ScreenSigns;
import javafx.scene.paint.Color;

/** What stands on the home of a server: a sign each, that opens the screen of the same name. */
public enum Place {
    FILES("files"), NETWORK("network"), USERS("users"), KEYS("keys"), SERVICES("services"), APPS("apps"), DOCKER("docker"), DATABASES("databases"),
    GITHUB("github"), TASKS("tasks"), SERVERS("servers");

    private final String screen;

    Place(String screen) {
        this.screen = screen;
    }

    public String screen() {
        return screen;
    }

    Color ink() {
        return ScreenSigns.of(screen).ink();
    }

    Glyph.Kind sign() {
        return ScreenSigns.of(screen).kind();
    }
}
