package com.kubo.model.services;

import java.util.Map;

/** The second reading: which unit needs which, and what each holds and comes from. */
public record Surroundings(Dependencies links, Map<String, UnitFacts> facts) {

    public static final Surroundings EMPTY = new Surroundings(Dependencies.EMPTY, Map.of());

    public Surroundings {
        facts = Map.copyOf(facts);
    }
}
