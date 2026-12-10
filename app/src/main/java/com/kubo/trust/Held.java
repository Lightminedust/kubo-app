package com.kubo.trust;

/**
 * A private key an account holds, known by its fingerprint only: the key itself never leaves where it is.
 *
 * @param account     who holds it on its server; empty for a key of this PC
 * @param file        where the private half is
 * @param mode        its permissions as {@code stat} prints them, such as 600; empty when unknown
 * @param sealed      true when a passphrase guards it
 * @param fingerprint SHA256, as {@code ssh-keygen -l} prints it; empty when it could not be read
 * @param comment     what the key says of itself, often who made it where
 */
public record Held(String account, String file, String mode, boolean sealed, String fingerprint, String type,
                   String comment) {

    private static final String LINKS = "/.kubo/links/";

    public Held {
        account = account == null ? "" : account;
        file = file == null ? "" : file;
        mode = mode == null ? "" : mode;
        fingerprint = fingerprint == null ? "" : fingerprint;
        type = type == null ? "" : type;
        comment = comment == null ? "" : comment.strip();
    }

    /** True when others than its owner can read it: anyone in its group or on its server signs in with it. */
    public boolean exposed() {
        if (mode.length() < 2) {
            return false;
        }
        try {
            int group = Character.digit(mode.charAt(mode.length() - 2), 8);
            int others = Character.digit(mode.charAt(mode.length() - 1), 8);
            return (group & 4) != 0 || (others & 4) != 0;
        } catch (RuntimeException unreadable) {
            return false;
        }
    }

    /** True when it is the key of a Kubo link, kept in ~/.kubo/links/. */
    public boolean link() {
        return file.replace('\\', '/').contains(LINKS);
    }

    /** The link it belongs to, or empty. */
    public String linkName() {
        String path = file.replace('\\', '/');
        int at = path.indexOf(LINKS);
        if (at < 0) {
            return "";
        }
        String rest = path.substring(at + LINKS.length());
        int slash = rest.indexOf('/');
        return slash < 0 ? rest : rest.substring(0, slash);
    }

    /** The file's own name, without its folders. */
    public String fileName() {
        String path = file.replace('\\', '/');
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** What to call it: the link it serves, or its file's name. */
    public String label() {
        return link() ? linkName() : fileName();
    }
}
