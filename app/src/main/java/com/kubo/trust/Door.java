package com.kubo.trust;

import com.kubo.model.users.AuthorizedKey;

import java.util.LinkedHashMap;
import java.util.Locale;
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
        Map<String, String> found = new LinkedHashMap<>();
        String text = key.options();
        StringBuilder one = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i <= text.length(); i++) {
            char c = i < text.length() ? text.charAt(i) : ',';
            if (c == '"' && (i == 0 || text.charAt(i - 1) != '\\')) {
                quoted = !quoted;
                one.append(c);
            } else if (c == ',' && !quoted) {
                put(found, one.toString().strip());
                one.setLength(0);
            } else {
                one.append(c);
            }
        }
        return found;
    }

    private static void put(Map<String, String> into, String option) {
        if (option.isEmpty()) {
            return;
        }
        int equals = option.indexOf('=');
        if (equals < 0) {
            into.put(option.toLowerCase(Locale.ROOT), "");
            return;
        }
        String value = option.substring(equals + 1).strip();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1).replace("\\\"", "\"");
        }
        into.merge(option.substring(0, equals).strip().toLowerCase(Locale.ROOT), value, (a, b) -> a + "," + b);
    }

    /** Where it may be used from, as from= says, or empty for anywhere. */
    public String from() {
        return options().getOrDefault("from", "");
    }

    /** The one command it runs, as command= says, or empty for a shell. */
    public String command() {
        return options().getOrDefault("command", "");
    }

    /** True when the options take away tunnels, terminals and forwarding: restrict, or no-port-forwarding. */
    public boolean restricted() {
        Map<String, String> options = options();
        return options.containsKey("restrict") || options.containsKey("no-port-forwarding");
    }
}
