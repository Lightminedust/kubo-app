package com.kubo.ui.look;

import javafx.scene.paint.Color;

import java.util.List;

/**
 * One thing the picture says.
 *
 * @param key   what it is about
 * @param words one short sentence
 * @param more  a second line, softer; may be empty
 * @param names those it happened to; none when nothing happened
 * @param act   what a click on it does, null for nothing
 */
public record Saying(String key, Mood mood, String words, String more, List<String> names, Runnable act) {

    /** How it is said. */
    public enum Mood {
        /** How things are. */
        CALM,
        /** Something is well again. */
        GOOD,
        /** Something happened. */
        NEWS,
        /** Something to look at, then to repair. */
        LOOK, FIX;

        /** What the picture is lit with while it is said. */
        Color ink(Style style) {
            return switch (this) {
                case CALM, NEWS -> style.ink();
                case GOOD -> style.good();
                case LOOK -> style.look();
                case FIX -> style.fix();
            };
        }

        boolean presses() {
            return this == LOOK || this == FIX;
        }
    }

    public Saying {
        more = more == null ? "" : more;
        names = List.copyOf(names);
    }

    public Saying(String key, Mood mood, String words, String more, Runnable act) {
        this(key, mood, words, more, List.of(), act);
    }

    /** Whether it names all of those that happened to. */
    boolean covers(Saying happened) {
        return !happened.names.isEmpty() && happened.names.stream().allMatch(one -> words.contains(one) || more.contains(one));
    }

    /** Whether it says the same as that one. */
    boolean same(Saying other) {
        return other != null && key.equals(other.key) && mood == other.mood && words.equals(other.words) && more.equals(other.more);
    }
}
