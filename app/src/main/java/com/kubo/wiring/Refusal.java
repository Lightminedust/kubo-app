package com.kubo.wiring;

/** Something that cannot be done to the networks of a server, and why. */
public final class Refusal extends Exception {

    public enum Why {
        /** Not a name Docker takes. */
        NAME,
        /** Another one is called so. */
        TAKEN,
        /** Another container or another program holds this port of the server. */
        PORT,
        /** Kubo would not come in any more. */
        SSH,
        /** Docker made it, or it goes over several servers. */
        NOT_OURS,
        /** It has no network of its own. */
        BORROWED,
        /** What keeps people out is not one Kubo steers. */
        WALL,
        /** Nothing keeps people out. */
        NO_WALL,
        /** It answers to the server alone, and nothing here can hand it over. */
        WITHIN,
        /** No network is left to give. */
        FULL,
        /** Not an address. */
        ADDRESS
    }

    private final Why why;
    private final String about;

    Refusal(Why why, String about) {
        super(why + " " + about);
        this.why = why;
        this.about = about;
    }

    public Why why() {
        return why;
    }

    public String about() {
        return about;
    }
}
