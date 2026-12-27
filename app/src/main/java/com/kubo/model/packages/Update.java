package com.kubo.model.packages;

import java.util.List;
import java.util.stream.Stream;

/**
 * The new version of one program, with every package it is made of: they change together.
 *
 * @param name   what people call it
 * @param offers what there is of it on the server, the one to show first ahead of the others
 * @param along  what is not there yet and comes with it
 * @param kernel only a restart of the server puts it in place
 */
public record Update(String name, List<Offer> offers, List<Offer> along, boolean kernel) {

    public Update {
        offers = List.copyOf(offers);
        along = List.copyOf(along);
    }

    public boolean security() {
        return offers.stream().anyMatch(Offer::security);
    }

    public long bytes() {
        return Stream.concat(offers.stream(), along.stream()).mapToLong(Offer::bytes).sum();
    }

    public Offer first() {
        return offers.get(0);
    }

    /** How far it goes, as its first package says it. */
    public DebVersion.Leap leap() {
        return first().leap();
    }

    public List<String> names() {
        return offers.stream().map(Offer::name).toList();
    }

    public boolean has(String pack) {
        return offers.stream().anyMatch(offer -> offer.name().equals(pack));
    }
}
