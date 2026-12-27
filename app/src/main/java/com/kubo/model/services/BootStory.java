package com.kubo.model.services;

import java.time.Duration;
import java.util.List;

/**
 * What held up the last start of the server: each thing that was waited for before the next could begin.
 *
 * @param steps the first one first
 */
public record BootStory(List<Step> steps) {

    /**
     * @param at   when it began, counted from the first thing systemd started
     * @param took how long it was waited for, nothing for a mark on the way
     */
    public record Step(String unit, Duration at, Duration took) {
    }

    public BootStory {
        steps = List.copyOf(steps);
    }

    public boolean has(String unit) {
        return steps.stream().anyMatch(step -> step.unit().equals(unit));
    }
}
