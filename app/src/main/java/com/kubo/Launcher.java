package com.kubo;

import com.kubo.here.Twin;
import javafx.application.Application;

/**
 * Plain entry point: launching an Application subclass directly from a jar
 * fails with "JavaFX runtime components are missing".
 */
public final class Launcher {

    private Launcher() {
    }

    public static void main(String[] args) {
        if (args.length == 3 && args[0].equals(Twin.WORD)) {
            Twin.serve(args);
            return;
        }
        // Every window that is open keeps its drawings in the graphics memory. With the 512 MB JavaFX allows itself, a dozen of them on a large screen
        // are the most there can be, and the next one stays black.
        if (System.getProperty("prism.maxvram") == null) {
            System.setProperty("prism.maxvram", "1G");
        }
        Troubles.only();
        Application.launch(KuboApp.class, args);
    }
}
