package com.kubo.model.users;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * An account a person signs in with: root, and the users the system made for people (uid 1000 and up).
 *
 * @param shell        what the account gets when it signs in; nologin or false means it cannot
 * @param password     whether a password is set, locked or empty, read from the first character of its
 *                     shadow entry, never from the hash itself
 * @param keys         its authorized keys, empty when it has none or they could not be read
 * @param keysReadable false when the file is closed to this account, or lies in a folder it cannot enter, where
 *                     nobody can tell whether there is one: root reads it
 * @param keyFile      the authorized_keys file as it was read, so a change can be checked against it
 * @param gid          its primary group's number, from passwd; -1 when it was not read
 */
public record Account(String name, int uid, String home, String shell, boolean sudo, boolean docker,
                      Password password, List<AuthorizedKey> keys, boolean keysReadable, String keyFile, int gid) {

    public enum Password {
        /** A password is set: it can sign in with it where the SSH server allows passwords. */
        SET,
        /** Locked: no password works. Keys still do. */
        LOCKED,
        /** Empty: anybody can sign in without one where empty passwords are allowed. */
        EMPTY,
        /** Unknown: reading it needs root. */
        UNKNOWN
    }

    public Account {
        Objects.requireNonNull(name, "name");
        home = home == null ? "" : home;
        shell = shell == null ? "" : shell;
        password = password == null ? Password.UNKNOWN : password;
        keys = List.copyOf(keys);
        keyFile = keyFile == null ? "" : keyFile;
    }

    public Account(String name, int uid, String home, String shell, boolean sudo, boolean docker, Password password,
                   List<AuthorizedKey> keys, boolean keysReadable, String keyFile) {
        this(name, uid, home, shell, sudo, docker, password, keys, keysReadable, keyFile, -1);
    }

    public boolean root() {
        return uid == 0;
    }

    /** Shells that open no session: they refuse, or run one thing and leave, as Debian's sync account does. */
    private static final java.util.Set<String> NO_SESSION = java.util.Set.of("nologin", "false", "true", "sync",
            "halt", "shutdown");

    /** False when its shell opens no session. An empty shell is /bin/sh: see passwd(5). */
    public boolean canSignIn() {
        return !NO_SESSION.contains(shell.substring(shell.lastIndexOf('/') + 1));
    }

    /** The shell it gets: the one written, or /bin/sh when none is. */
    public String shellShown() {
        return shell.isEmpty() ? "/bin/sh" : shell;
    }

    /** The last time this key signed in as it, from the logins given, or null. */
    public static Instant lastUse(String name, String fingerprint, List<Login> logins) {
        Instant last = null;
        for (Login login : logins) {
            if (login.ok() && login.user().equals(name) && login.key().equals(fingerprint)
                    && (last == null || login.at().isAfter(last))) {
                last = login.at();
            }
        }
        return last;
    }

    /** True when this key is one of its own. */
    public boolean holds(String fingerprint) {
        return fingerprint != null && keys.stream().anyMatch(key -> key.fingerprint().equals(fingerprint));
    }

    /** The last time it signed in, from the logins given, or null. */
    public static Instant lastOf(String name, List<Login> logins) {
        Instant last = null;
        for (Login login : logins) {
            if (login.user().equals(name) && login.ok() && (last == null || login.at().isAfter(last))) {
                last = login.at();
            }
        }
        return last;
    }
}
