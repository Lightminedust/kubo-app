package com.kubo.privilege;

/**
 * How the connected user can act as root on this server, found once per session.
 */
public enum RootAccess {

    /**
     * The user is already root: nothing special is needed.
     */
    ROOT,

    /**
     * The user may sudo without a password (NOPASSWD).
     */
    SUDO_NOPASSWD,

    /**
     * sudo is there and needs a password. Whether this account may use it at all is only known once the password
     * is checked: sudo grants it through the sudo or wheel group, through any other group, or through a line in
     * /etc/sudoers naming the user, and only sudo itself can say which applies.
     */
    SUDO_PASSWORD,

    /** The computer Kubo runs on asks its owner by itself, in a window of its own: nothing is typed in Kubo. */
    SYSTEM_ASKS,

    /**
     * No way to become root: the user is not root and sudo is not installed.
     */
    NONE,

    /**
     * Not found out: the server did not answer when it was asked. It is asked again, and nothing is concluded
     * meanwhile about the account.
     */
    UNKNOWN;

    /**
     * The command that finds this out. It never blocks: {@code sudo -n} fails at once when a password is needed.
     */
    public static final String DETECT = "if [ \"$(id -u)\" = 0 ]; then echo ROOT; "
            + "elif command -v sudo >/dev/null 2>&1 && sudo -n true 2>/dev/null; then echo SUDO_NOPASSWD; "
            + "elif sudo -V 2>/dev/null | grep -q Windows; then echo SYSTEM_ASKS; "
            + "elif command -v sudo >/dev/null 2>&1; then echo SUDO_PASSWORD; else echo NONE; fi";

    public static RootAccess parse(String output) {
        return switch (output.strip()) {
            case "ROOT" -> ROOT;
            case "SUDO_NOPASSWD" -> SUDO_NOPASSWD;
            case "SUDO_PASSWORD" -> SUDO_PASSWORD;
            case "SYSTEM_ASKS" -> SYSTEM_ASKS;
            case "NONE" -> NONE;
            default -> UNKNOWN;
        };
    }

    public boolean available() {
        return this != NONE && this != UNKNOWN;
    }

    /**
     * True when acting as root is possible but a sudo password is still needed, or the word of the owner.
     */
    public boolean needsPassword() {
        return this == SUDO_PASSWORD || this == SYSTEM_ASKS;
    }
}
