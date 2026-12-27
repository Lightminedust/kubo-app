package com.kubo.model.tasks;

import com.kubo.shell.ScriptReading;

/** Paths as a line or a script writes them, and what they are on the server. */
final class Paths {

    private Paths() {
    }

    /**
     * The whole path, from the folder it is written in and the home of the user it runs as. What only the run knows, a
     * date or a variable, stays as written. Empty when there is nothing to start it from.
     */
    static String whole(String written, String folder, String home) {
        if (written.startsWith("/")) {
            return written;
        }
        String rest = written.equals("~") || written.equals("$HOME") || written.equals("${HOME}") ? ""
                : written.startsWith("~/") ? written.substring(2) : written.startsWith("$HOME/") ? written.substring(6)
                : written.startsWith("${HOME}/") ? written.substring(8) : null;
        if (rest != null) {
            return home.isEmpty() ? "" : ScriptReading.normal(home + "/" + rest);
        }
        if (folder.isEmpty() || written.startsWith("~") || written.startsWith("$") || written.isBlank()) {
            return "";
        }
        return ScriptReading.normal(folder + "/" + written);
    }

    /** Whether the server can be asked about it as it is. */
    static boolean plain(String path) {
        return path.length() > 1 && path.matches("/[A-Za-z0-9._@%+=:,~/ -]{1,400}");
    }

    /** What only the run knows, a date or a variable, as a star. */
    static String starred(String path) {
        return path.replaceAll("\\$\\([^)]*\\)|`[^`]*`|\\$\\{[^}]*}|\\$[A-Za-z_][A-Za-z0-9_]*", "*")
                .replaceAll("\\*{2,}", "*").replaceAll("(?<=.)/+$", "");
    }

    static String base(String path) {
        String clean = path.replaceAll("(?<=.)/+$", "");
        return clean.substring(clean.lastIndexOf('/') + 1);
    }
}
