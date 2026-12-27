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
 * @param pid    the process of sshd that wrote it, 0 when the record does not say
 */
public record Login(String user, String from, Instant at, boolean ok, String method, String key, int pid) {

    public Login {
        user = user == null ? "" : user;
        from = from == null ? "" : from;
        method = method == null ? "" : method;
        key = key == null ? "" : key;
    }

    public Login(String user, String from, Instant at, boolean ok, String method, String key) {
        this(user, from, at, ok, method, key, 0);
    }

    /** A record that does not say how: what {@code last} and {@code lastb} print. */
    public Login(String user, String from, Instant at, boolean ok) {
        this(user, from, at, ok, "", "");
    }
}
