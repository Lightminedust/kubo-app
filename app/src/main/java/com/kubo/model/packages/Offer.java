package com.kubo.model.packages;

import java.util.List;

/**
 * A version a source has for a package of this server, or for one that would come along with another.
 *
 * @param from     the version that is here, empty for one that is not
 * @param source   what it is built from
 * @param suites   where it is offered, "noble-updates" and "noble-security"
 * @param security one of these is where the corrections of security are published
 * @param host     where it would be fetched, empty for what was fetched already or when that was not said
 * @param bytes    what there is to fetch, 0 when that was not said
 */
public record Offer(String name, String from, String to, String source, List<String> suites, boolean security, String host,
                    long bytes) {

    public Offer {
        suites = List.copyOf(suites);
    }

    public DebVersion.Leap leap() {
        return from.isEmpty() ? DebVersion.Leap.NEWER : DebVersion.leap(from, to);
    }
}
