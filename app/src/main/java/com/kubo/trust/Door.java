package com.kubo.trust;

import com.kubo.model.users.AuthorizedKey;

import java.util.Map;
import java.util.Objects;

/**
 * A door: one line of an account's authorized_keys file, through which the holder of that key signs in as the
 * account.
 *
 * @param file the file it is written in, so the line can be taken out
 */
public record Door(String account, String file, AuthorizedKey key) {

    public Door {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(key, "key");
    }

    public String fingerprint() {
        return key.fingerprint();
    }

    /** The options written before the key, by lower-case name; a flag such as no-pty has an empty value. */
    public Map<String, String> options() {
        return key.held();
    }

    /** Where it may be used from, as from= says, or empty for anywhere. */
    public String from() {
        return options().getOrDefault("from", "");
    }

    /** The one command it runs, as command= says, or empty for a shell. */
    public String command() {
        return key.command();
    }

    /** True when the options take away tunnels, terminals and forwarding: restrict, or no-port-forwarding. */
    public boolean restricted() {
        Map<String, String> options = options();
        return options.containsKey("restrict") || options.containsKey("no-port-forwarding");
    }
}
