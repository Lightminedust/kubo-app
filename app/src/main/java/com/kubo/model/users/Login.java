package com.kubo.model.users;

import java.time.Instant;

/**
 * A sign in, or a failed attempt at one, as sshd's log or {@code last} and {@code lastb} keep them.
 *
 * @param from   where it came from: an address, a host name, or empty for the console
 * @param ok     false for a failed attempt
 * @param method how it signed in, as sshd names it: publickey, password, keyboard-interactive/pam; empty when
 *               the record does not say
 * @param key    the fingerprint of the key it signed in with, as SHA256:..., or empty
 */
public record Login(String user, String from, Instant at, boolean ok, String method, String key) {

    public Login {
        user = user == null ? "" : user;
        from = from == null ? "" : from;
        method = method == null ? "" : method;
        key = key == null ? "" : key;
    }

    /** A record that does not say how: what {@code last} and {@code lastb} print. */
    public Login(String user, String from, Instant at, boolean ok) {
        this(user, from, at, ok, "", "");
    }
}
