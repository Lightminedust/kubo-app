package com.kubo.model.packages;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What runs has in memory, package by package.
 *
 * @param packs for each service, the packages whose files it has in memory
 * @param old   for each service, those of them that were replaced since it started: it still runs the former ones
 * @param people the accounts with a session that is in the same case
 * @param read  false when nobody could look: only root sees what others have in memory
 */
public record Uses(Map<String, Set<String>> packs, Map<String, Set<String>> old, List<String> people, boolean read) {

    /** The first program of the server: it is started again by itself, never as a service is. */
    public static final String INIT = "init.scope";

    public static final Uses UNREAD = new Uses(Map.of(), Map.of(), List.of(), false);

    public Uses {
        packs = Map.copyOf(packs);
        old = Map.copyOf(old);
        people = List.copyOf(people);
    }
}
