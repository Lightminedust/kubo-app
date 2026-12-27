package com.kubo.model.packages;

/**
 * A service that comes with a package.
 *
 * @param active it runs now: one that did its work and ended has nothing to start again
 * @param again  installing a new version starts it again, as the package's own scripts say
 */
public record Own(String unit, boolean active, boolean again) {
}
