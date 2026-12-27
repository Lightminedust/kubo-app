package com.kubo.model.users;

import static com.kubo.i18n.Words.t;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A folder given to a group: every file in it made the group's, readable or writable by its members, and every
 * folder in it marked so that what is made there later is the group's too (the set-group-id bit on folders).
 *
 * <p>The system's own folders are never given away: a group that owns /etc or /usr owns the server.
 *
 * @param write   true for read and write, false for read only
 * @param inherit true to mark the folders, so new files follow the group instead of their author's own
 */
public record Sharing(String path, String group, boolean write, boolean inherit) {

    private static final Pattern PATH = Pattern.compile("^/[A-Za-z0-9._/@+-]{0,200}$");

    /** Folders that are the system's, themselves and all under them. */
    private static final List<String> SYSTEM = List.of("/bin", "/boot", "/dev", "/etc", "/lib", "/lib32", "/lib64",
            "/libx32", "/proc", "/root", "/run", "/sbin", "/sys", "/usr", "/var/lib", "/var/log", "/var/cache",
            "/var/spool", "/var/backups", "/snap");

    /** Folders that hold everybody's things: given as a whole, never. */
    private static final List<String> SHARED_ROOTS = List.of("/", "/home", "/opt", "/srv", "/var", "/tmp",
            "/mnt", "/media", "/var/tmp");

    /** What the folder is, as stat said it before anything is changed. */
    public record Facts(String owner, String group, int mode, boolean folder, long entries, boolean more) {

        /** The three digits of a mode, as rwx for one of owner, group and others: 0, 1 or 2. */
        public String rights(int who) {
            int bits = mode >> (3 * (2 - who)) & 7;
            return ((bits & 4) != 0 ? "r" : "-") + ((bits & 2) != 0 ? "w" : "-") + ((bits & 1) != 0 ? "x" : "-");
        }

        /** True when the folder already passes its group on to what is made in it. */
        public boolean inherits() {
            return (mode & 02000) != 0;
        }
    }

    /** Why this folder may not be given to a group, or null. */
    public static String refusal(String path) {
        if (path == null || path.isBlank()) {
            return t("a folder");
        }
        String text = path.strip();
        if (!PATH.matcher(text).matches() || text.contains("//") || text.contains("/./") || text.contains("/../")
                || text.endsWith("/.") || text.endsWith("/..")) {
            return t("a plain full path");
        }
        String clean = text.length() > 1 && text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
        if (SHARED_ROOTS.contains(clean)) {
            return t("a folder inside {0}", clean);
        }
        for (String system : SYSTEM) {
            if (clean.equals(system) || clean.startsWith(system + "/")) {
                return t("the system's own folder");
            }
        }
        return null;
    }

    /** The path as it is sent: no slash at the end. */
    public String folder() {
        String text = path.strip();
        return text.length() > 1 && text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
    }
}
