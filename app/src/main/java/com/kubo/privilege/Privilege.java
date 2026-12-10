package com.kubo.privilege;

import com.kubo.files.ShellQuote;

import java.util.Arrays;
import java.util.Objects;

/**
 * Turns a plain shell command into one that runs as root, according to how this user can become root.
 * The sudo password stays in memory only, never on disk, and is wiped with {@link #wipe()}.
 *
 * <p>Kubo never becomes root on its own: every root action is asked about first, in the UI.
 */
public final class Privilege {

    /**
     * A command ready to run: the shell string and the bytes to send on its input (the sudo password, or none).
     *
     * @param input sent on standard input then closed, or null
     */
    public record Command(String command, byte[] input) {
    }

    private volatile RootAccess access;
    private char[] password;
    /** Sudo said no to this account with the right password: it is not in the sudoers. */
    private boolean refused;

    /** Told when sudo refuses this account, so the session's root button can say so. */
    private final Runnable onRefused;

    public Privilege(RootAccess access) {
        this(access, () -> { });
    }

    public Privilege(RootAccess access, Runnable onRefused) {
        this.access = Objects.requireNonNull(access, "access");
        this.onRefused = Objects.requireNonNull(onRefused, "onRefused");
    }

    public RootAccess access() {
        return access;
    }

    /**
     * The account's way to root changed on the server while connected, as when a link's rights change. A password
     * typed for the old way is forgotten, and a refusal is no longer taken as the last word.
     */
    void reaccess(RootAccess now) {
        access = Objects.requireNonNull(now, "now");
        refused = false;
        wipe();
    }

    public boolean available() {
        return access.available() && !refused;
    }

    /**
     * Sudo refused this account although the password was right. Root stops being offered for the session: asking
     * again would only get the same answer.
     */
    public void refuse() {
        refused = true;
        wipe();
        onRefused.run();
    }

    public boolean refused() {
        return refused;
    }

    /**
     * True when a root command cannot run yet because the sudo password is needed and not set.
     */
    public boolean needsPassword() {
        return access.needsPassword() && !hasPassword();
    }

    public boolean hasPassword() {
        return password != null && password.length > 0;
    }

    /**
     * Keeps the sudo password for this session; the previous one is wiped. The caller may wipe its own copy after.
     */
    public void setPassword(char[] password) {
        wipe();
        this.password = password == null ? null : password.clone();
    }

    public void wipe() {
        if (password != null) {
            Arrays.fill(password, '\0');
            password = null;
        }
    }

    /**
     * Wraps {@code command} so it runs as root.
     *
     * @throws IllegalStateException when root is not available, or a password is needed but not set
     */
    public Command asRoot(String command) {
        Objects.requireNonNull(command, "command");
        return switch (access) {
            case ROOT -> new Command(command, null);
            // A login shell is not used: -n and -S both keep sudo from ever prompting on a terminal Kubo has not got.
            case SUDO_NOPASSWD -> new Command("sudo -n -- /bin/sh -c " + ShellQuote.quote(command), null);
            case SUDO_PASSWORD -> {
                if (!hasPassword()) {
                    throw new IllegalStateException("The sudo password is needed first");
                }
                // -S reads the password from stdin, -p '' silences the prompt, -k is not used so sudo may cache it.
                yield new Command("sudo -S -p '' -- /bin/sh -c " + ShellQuote.quote(command), passwordBytes());
            }
            case NONE -> throw new IllegalStateException("This user cannot act as root");
        };
    }

    /**
     * Wraps a command that reads its own data from standard input, such as writing a file with {@code cat > file}.
     *
     * <p>This cannot use the ordinary wrapper. {@code sudo -S} takes the password from stdin, and the command's
     * data follows on the same stream — so whether sudo consumes a password line has to be certain. With a cached
     * sudo ticket it would consume nothing, and the password line would be written into the user's file. {@code -k}
     * drops any cached ticket first, so sudo always prompts and always eats exactly one line.
     *
     * <p>The returned {@link Command#input()} is the password line to send <em>before</em> the data, or null when
     * no password is involved at all.
     *
     * @throws IllegalStateException when root is not available, or a password is needed but not set
     */
    public Command asRootReadingInput(String command) {
        Objects.requireNonNull(command, "command");
        return switch (access) {
            case ROOT -> new Command(command, null);
            case SUDO_NOPASSWD -> new Command("sudo -n -- /bin/sh -c " + ShellQuote.quote(command), null);
            case SUDO_PASSWORD -> {
                if (!hasPassword()) {
                    throw new IllegalStateException("The sudo password is needed first");
                }
                yield new Command("sudo -k -S -p '' -- /bin/sh -c " + ShellQuote.quote(command), passwordBytes());
            }
            case NONE -> throw new IllegalStateException("This user cannot act as root");
        };
    }

    /**
     * A harmless command that checks the sudo password is right, so the UI can tell before running a real action.
     */
    public Command verifyPassword() {
        if (!access.needsPassword()) {
            return new Command("true", null);
        }
        if (!hasPassword()) {
            throw new IllegalStateException("The sudo password is needed first");
        }
        // In the C locale sudo answers in English whatever the server's language, so its words can be read.
        return new Command("LC_ALL=C sudo -S -p '' -k -- true", passwordBytes());
    }

    private byte[] passwordBytes() {
        char[] withNewline = Arrays.copyOf(password, password.length + 1);
        withNewline[password.length] = '\n';
        byte[] bytes = new String(withNewline).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Arrays.fill(withNewline, '\0');
        return bytes;
    }
}
