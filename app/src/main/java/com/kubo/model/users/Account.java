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
 * @param keysReadable false when the file is there but closed to this account: root reads it
 * @param keyFile      the authorized_keys file as it was read, so a change can be checked against it
 */
public record Account(String name, int uid, String home, String shell, boolean sudo, boolean docker,
                      Password password, List<AuthorizedKey> keys, boolean keysReadable, String keyFile) {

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

    public boolean root() {
        return uid == 0;
    }

    /** False when its shell refuses every sign in. An empty shell is /bin/sh: see passwd(5). */
    public boolean canSignIn() {
        String base = shell.substring(shell.lastIndexOf('/') + 1);
        return !base.equals("nologin") && !base.equals("false");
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
