package com.kubo.model.packages;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Stream;

/**
 * One time apt changed something on this server.
 *
 * @param at      in the time of the server
 * @param command what was typed, empty when nobody typed it
 * @param by      the account that asked, empty when it was root itself or the server on its own
 * @param error   what went wrong, empty when nothing did
 */
public record Past(LocalDateTime at, String command, String by, List<Step> steps, String error) {

    public enum Did { INSTALLED, UPGRADED, DOWNGRADED, REMOVED, REINSTALLED }

    /**
     * What happened to one package.
     *
     * @param from  the version it had, empty when it was not there
     * @param to    the version it has since, empty when it is gone
     * @param asked false for one that came because another needed it
     */
    public record Step(String name, Did did, String from, String to, boolean asked) {
    }

    public Past {
        steps = List.copyOf(steps);
    }

    /** The server did it on its own, as it is set to. */
    public boolean alone() {
        return command.matches("(\\S*python\\S* )?(\\S*/)?unattended-upgrades?( .*)?");
    }

    public Stream<Step> of(Did did) {
        return steps.stream().filter(step -> step.did() == did);
    }
}
