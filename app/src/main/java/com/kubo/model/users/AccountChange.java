package com.kubo.model.users;

/**
 * Something about an account that is not as it was when somebody last said that all was as it should be.
 *
 * @param what  what it is about: the name of a key or of a group, a day, a number
 * @param id    what tells it from the others of its kind: the fingerprint of a key, else the same words
 * @param grave true when it lets somebody in, or lets them do more
 */
public record AccountChange(Kind kind, String account, String what, String id, boolean grave) {

    public enum Kind {
        ACCOUNT, ACCOUNT_GONE,
        /** Its number is another: with 0 it is root under another name. */
        NUMBER,
        SHELL, SHELL_GONE,
        KEY, KEY_GONE,
        /** The key is the same, and what it is held to is not. */
        KEY_LIMITS,
        PASSWORD, PASSWORD_CHANGED, PASSWORD_GONE,
        GROUP, GROUP_GONE,
        SUDO, SUDO_LESS
    }

    public AccountChange {
        what = what == null ? "" : what;
        id = id == null ? "" : id;
    }
}
