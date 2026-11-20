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

    /**
     * No way to become root: the user is not root and sudo is not installed.
     */
    NONE;

    /**
     * The command that finds this out. It never blocks: {@code sudo -n} fails at once when a password is needed.
     */
    public static final String DETECT = "if [ \"$(id -u)\" = 0 ]; then echo ROOT; "
            + "elif command -v sudo >/dev/null 2>&1 && sudo -n true 2>/dev/null; then echo SUDO_NOPASSWD; "
            + "elif command -v sudo >/dev/null 2>&1; then echo SUDO_PASSWORD; else echo NONE; fi";

    public static RootAccess parse(String output) {
        return switch (output.strip()) {
            case "ROOT" -> ROOT;
            case "SUDO_NOPASSWD" -> SUDO_NOPASSWD;
            case "SUDO_PASSWORD" -> SUDO_PASSWORD;
            default -> NONE;
        };
    }

    public boolean available() {
        return this != NONE;
    }

    /**
     * True when acting as root is possible but a sudo password is still needed.
     */
    public boolean needsPassword() {
        return this == SUDO_PASSWORD;
    }
}
