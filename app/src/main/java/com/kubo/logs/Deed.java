package com.kubo.logs;

import java.util.Objects;

/**
 * What a command did, in a word, and what it did it to: "restart" and "nginx.service", "write" and "/etc/hosts".
 *
 * @param sort   what kind of thing it is, which gives its sign and its colour
 * @param verb   the word, as the key of its translation
 * @param object what it was done to, as the command names it; empty when the word says all of it
 * @param more   how many others the same command did it to
 * @param with   what says it all: the limit set, the group joined, the words of the commit; empty when nothing is to be added
 */
public record Deed(Sort sort, String verb, String object, int more, String with) {

    /** What kind of thing was done. */
    public enum Sort {
        /** It only read: the server is as it was before. */
        LOOK,
        FILE, GONE, POWER, PACKAGE, PEOPLE, DOOR, BOX, DATA, GIT, TASK, SETTING,
        /** A program that is not known: it may have changed anything. */
        RUN
    }

    public Deed {
        Objects.requireNonNull(sort, "sort");
        Objects.requireNonNull(verb, "verb");
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(with, "with");
    }

    public Deed(Sort sort, String verb, String object, int more) {
        this(sort, verb, object, more, "");
    }

    public Deed(Sort sort, String verb, String object) {
        this(sort, verb, object, 0);
    }

    /** The same, with what completes it. */
    public Deed with(String told) {
        return new Deed(sort, verb, object, more, told.strip());
    }

    /** True when it may have changed something on the server. */
    public boolean acts() {
        return sort != Sort.LOOK;
    }

    /** True when both did something to the same thing. */
    public boolean sameThing(Deed other) {
        return acts() && other.acts() && !object.isEmpty() && object.equals(other.object) && kin(sort) == kin(other.sort);
    }

    /** Of a file it is all the same whether it was written or deleted. */
    private static Sort kin(Sort sort) {
        return sort == Sort.GONE ? Sort.FILE : sort;
    }
}
