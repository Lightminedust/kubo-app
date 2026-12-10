package com.kubo.links;

import java.util.Locale;

/** What a linked server may do on the one it is linked to. */
public enum Access {

    /** It sees what any account sees, and the logs. */
    READ("read"),
    /** It also writes in the folders it was given. */
    WRITE("write"),
    /** It may do anything, through sudo without a password. */
    ROOT("root");

    private final String word;

    Access(String word) {
        this.word = word;
    }

    /** The word written in the link's description, and shown. */
    public String word() {
        return word;
    }

    /** The access a description names, or null for a word Kubo does not know. */
    public static Access of(String word) {
        if (word == null) {
            return null;
        }
        for (Access access : values()) {
            if (access.word.equals(word.strip().toLowerCase(Locale.ROOT))) {
                return access;
            }
        }
        return null;
    }
}
