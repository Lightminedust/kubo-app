package com.kubo.model.packages;

/**
 * A program of the computer Kubo runs on.
 *
 * @param id     what its keeper calls it
 * @param next   the version that waits, empty when there is none
 * @param source where its keeper takes it from, empty for one that was installed another way
 */
public record HomeProgram(String id, String name, String version, String next, String source) {

    public boolean waits() {
        return !next.isEmpty();
    }

    /** True for one whose new versions are known. */
    public boolean followed() {
        return !source.isEmpty();
    }
}
