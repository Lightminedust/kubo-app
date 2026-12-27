package com.kubo.ui.docker;

/** What to look for to find every line that says the same thing. */
final class LogSearch {

    private LogSearch() {
    }

    /** The longest piece of a line that has no figure in it: the figures are what changes from one time to the next. */
    static String steady(String line) {
        String best = "";
        for (String piece : line.split("[^\\s]*\\d[^\\s]*")) {
            String words = piece.strip();
            if (words.length() > best.length()) {
                best = words;
            }
        }
        return best.length() < 4 ? line.strip() : best;
    }
}
