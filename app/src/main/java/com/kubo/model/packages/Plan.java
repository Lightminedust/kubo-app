package com.kubo.model.packages;

import java.util.List;

/**
 * What apt would do now if it were told to install what waits, as it says it itself.
 *
 * @param offers   the versions that wait
 * @param along    what would come with them and is not there yet
 * @param back     what has a newer version and would stay as it is
 * @param deferred what the distribution gives to a part of the servers first, and not to this one yet
 * @param spare    what came because something else needed it, and nothing does any more
 * @param problem  why apt would do nothing, in its own words; empty when it would
 */
public record Plan(List<Offer> offers, List<Offer> along, List<String> back, List<String> deferred, List<String> spare,
                   AptCost cost, String problem) {

    public static final Plan NOTHING = new Plan(List.of(), List.of(), List.of(), List.of(), List.of(), new AptCost(0, 0, 0), "");

    public Plan {
        offers = List.copyOf(offers);
        along = List.copyOf(along);
        back = List.copyOf(back);
        deferred = List.copyOf(deferred);
        spare = List.copyOf(spare);
    }
}
