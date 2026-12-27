package com.kubo.model.users;

import static com.kubo.i18n.Words.t;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One line of an {@code authorized_keys} file: a key that may sign in as that account.
 *
 * @param line        the line's index in the file, so it can be taken out alone
 * @param options     what is written before the key, such as {@code from="…"} or {@code command="…"}, or empty
 * @param fingerprint SHA256, as {@code ssh-keygen -l} prints it
 */
public record AuthorizedKey(int line, String options, String type, String blob, String comment, String fingerprint) {

    /** The key types OpenSSH takes in an authorized_keys file today. */
    public static final Set<String> TYPES = Set.of("ssh-ed25519", "ssh-rsa", "ecdsa-sha2-nistp256",
            "ecdsa-sha2-nistp384", "ecdsa-sha2-nistp521", "sk-ssh-ed25519@openssh.com",
            "sk-ecdsa-sha2-nistp256@openssh.com", "ssh-dss");

    private static final Pattern COMMENT = Pattern.compile("^[A-Za-z0-9@._+:= -]{0,120}$");
    /** What cloud images write in front of root's keys: whoever comes with one is told this, and shown out. */
    private static final Pattern SENT = Pattern.compile("^echo 'Please login as the user \"?([^\"\\s]+)\"? rather than ");

    public AuthorizedKey {
        options = options == null ? "" : options;
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(blob, "blob");
        comment = comment == null ? "" : comment;
    }

    /** What to call the key: its comment, or its type and the end of its fingerprint. */
    public String label() {
        if (!comment.isBlank()) {
            return comment.strip();
        }
        String shortType = type.replace("ssh-", "").replace("-sha2-nistp", "").replace("@openssh.com", "");
        return shortType + " " + fingerprint.substring(Math.max(0, fingerprint.length() - 6));
    }

    /** The options written before the key, by lower-case name; a flag such as no-pty has an empty value. */
    public Map<String, String> held() {
        Map<String, String> found = new LinkedHashMap<>();
        for (String option : written()) {
            int equals = option.indexOf('=');
            if (equals < 0) {
                found.put(option.toLowerCase(Locale.ROOT), "");
            } else {
                found.merge(option.substring(0, equals).strip().toLowerCase(Locale.ROOT), value(option), (a, b) -> a + "," + b);
            }
        }
        return found;
    }

    /** What an option is set to, out of its quotes; empty for a flag. */
    static String value(String option) {
        int equals = option.indexOf('=');
        String value = equals < 0 ? "" : option.substring(equals + 1).strip();
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1).replace("\\\"", "\"") : value;
    }

    /** Each option as it is written, one after the other. */
    List<String> written() {
        List<String> found = new ArrayList<>();
        StringBuilder one = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i <= options.length(); i++) {
            char c = i < options.length() ? options.charAt(i) : ',';
            if (c == '"' && (i == 0 || options.charAt(i - 1) != '\\')) {
                quoted = !quoted;
                one.append(c);
            } else if (c == ',' && !quoted) {
                if (!one.toString().isBlank()) {
                    found.add(one.toString().strip());
                }
                one.setLength(0);
            } else {
                one.append(c);
            }
        }
        return found;
    }

    /** The line it is, held to this and to nothing else. */
    public String line(KeyLimits limits) {
        String options = limits.options();
        return (options.isEmpty() ? "" : options + " ") + type + " " + blob + (comment.isEmpty() ? "" : " " + comment);
    }

    /** The one command it runs, as command= says, or empty when it opens a session. */
    public String command() {
        return held().getOrDefault("command", "");
    }

    /** The account it says to use instead, as cloud images do to root's keys: it opens nothing. Empty for any other. */
    public String sentTo() {
        Matcher sent = SENT.matcher(command());
        return sent.find() ? sent.group(1) : "";
    }

    /** True when this key only works with a hardware token. */
    public boolean hardware() {
        return type.startsWith("sk-");
    }

    /**
     * Reads one line as OpenSSH does: options first when there are any, then the type, the key, and a comment.
     * Returns null for anything that is not a key: a comment, a blank line, something broken.
     */
    public static AuthorizedKey parse(int index, String text) {
        String line = text == null ? "" : text.strip();
        if (line.isEmpty() || line.startsWith("#")) {
            return null;
        }
        String options = "";
        int start = 0;
        if (!startsWithType(line)) {
            int end = optionsEnd(line);
            if (end < 0) {
                return null;
            }
            options = line.substring(0, end).strip();
            start = end;
        }
        String[] rest = line.substring(start).strip().split("\\s+", 3);
        if (rest.length < 2 || !TYPES.contains(rest[0])) {
            return null;
        }
        String fingerprint = fingerprint(rest[1]);
        if (fingerprint == null) {
            return null;
        }
        return new AuthorizedKey(index, options, rest[0], rest[1], rest.length > 2 ? rest[2] : "", fingerprint);
    }

    private static boolean startsWithType(String line) {
        for (String type : TYPES) {
            if (line.startsWith(type + " ") || line.startsWith(type + "\t")) {
                return true;
            }
        }
        return false;
    }

    /** Where the options end: the first space outside quotes. */
    private static int optionsEnd(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && (i == 0 || line.charAt(i - 1) != '\\')) {
                quoted = !quoted;
            } else if (!quoted && Character.isWhitespace(c)) {
                return i;
            }
        }
        return -1;
    }

    /** The SHA256 fingerprint of a key in its base64 form, or null when it is not a key at all. */
    public static String fingerprint(String base64) {
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (blob.length < 8) {
            return null;
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(blob);
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by every Java runtime", e);
        }
    }

    /**
     * Checks a key somebody pasted or picked before it is added: one line, a type OpenSSH takes, a key whose
     * own first field names that same type, and a comment of plain characters. Returns what is wrong, or null.
     *
     * <p>Options are refused here. A pasted line with {@code command=} or {@code from=} in front of it may be
     * exactly what somebody meant, and may as easily be a line that does something nobody reading it noticed.
     */
    public static String problem(String text) {
        String line = text == null ? "" : text.strip();
        if (line.isEmpty()) {
            return t("a public key");
        }
        if (line.contains("PRIVATE KEY")) {
            return t("a private key: add the .pub one");
        }
        if (line.contains("\n") || line.contains("\r")) {
            return t("one key, on one line");
        }
        String[] parts = line.split("\\s+", 3);
        if (!TYPES.contains(parts[0])) {
            return t("start with its type: ssh-ed25519, ssh-rsa");
        }
        if (parts.length < 2 || fingerprint(parts[1]) == null) {
            return t("the key itself is not readable");
        }
        String inside = innerType(parts[1]);
        if (inside == null || !inside.equals(parts[0])) {
            return t("the key does not match its type");
        }
        if (parts.length > 2 && !COMMENT.matcher(parts[2]).matches()) {
            return t("comment: letters, digits, @ . _ - only");
        }
        return null;
    }

    /** The type a key names inside itself, the first field of its binary form. */
    static String innerType(String base64) {
        try {
            ByteBuffer blob = ByteBuffer.wrap(Base64.getDecoder().decode(base64));
            int length = blob.getInt();
            if (length <= 0 || length > 64 || length > blob.remaining()) {
                return null;
            }
            byte[] name = new byte[length];
            blob.get(name);
            return new String(name, StandardCharsets.US_ASCII);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
