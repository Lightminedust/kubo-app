package com.kubo.privilege;

import com.kubo.command.OnlyReading;
import com.kubo.files.ShellQuote;

import java.nio.charset.StandardCharsets;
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

    /** Sudo writes in the server's log the whole of what it runs: beyond that length, what only reads is not told there. */
    private static final int TOLD = 400;
    /** Between the password, which sudo may leave unread, and what follows it on standard input. */
    private static final String MARK = "#kubo";
    /**
     * Runs its first argument and ends it at the limit, with all it started. Sudo keeps from the program it runs whatever
     * is sent to the session, so that a reading nobody waits for any more would go on.
     */
    private static final String LIMITED = "timeout -k 2 9 true 2>/dev/null && exec timeout -k 2 " + OnlyReading.SECONDS
            + " /bin/sh -c \"$1\"; exec /bin/sh -c \"$1\"";
    /** The same, for what comes on standard input after the mark. */
    private static final String LIMITED_FROM_INPUT = "until [ \"$l\" = \"" + MARK + "\" ]; do read -r l || exit 97; done; "
            + "set -- \"$(cat)\"; " + LIMITED;

    private volatile RootAccess access;
    private char[] password;
    /** The system asked, and the owner of this computer said yes. */
    private volatile boolean granted;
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
        if (access == RootAccess.SYSTEM_ASKS) {
            return granted;
        }
        return password != null && password.length > 0;
    }

    /**
     * Keeps the sudo password for this session; the previous one is wiped. The caller may wipe its own copy after.
     */
    public void setPassword(char[] password) {
        wipe();
        this.password = password == null ? null : password.clone();
    }

    /** The owner of this computer said yes to it. */
    public void grant() {
        granted = true;
    }

    public void wipe() {
        if (granted) {
            granted = false;
            com.kubo.here.Twin.leave();
        }
        if (password != null) {
            com.kubo.here.Twin.leave(password);
            Arrays.fill(password, '\0');
            password = null;
        }
    }

    /**
     * Wraps {@code command} so it runs as root. What {@link OnlyReading only reads} also ends at its limit on the server,
     * and a long script of it is sent on standard input: sudo writes the command line in the server's log each time, where
     * what changes something stays told in full.
     *
     * @throws IllegalStateException when root is not available, or a password is needed but not set
     */
    public Command asRoot(String command) {
        Objects.requireNonNull(command, "command");
        if (access == RootAccess.ROOT) {
            return new Command(command, null);
        }
        if (OnlyReading.here() && command.length() > TOLD) {
            byte[] script = (MARK + "\n" + command).getBytes(StandardCharsets.UTF_8);
            return new Command(sudo("") + "'" + LIMITED_FROM_INPUT + "' kubo", after(passwordLine(), script));
        }
        return new Command(sudo("") + shell(command), passwordLine());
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
        if (access == RootAccess.ROOT) {
            return new Command(command, null);
        }
        return new Command(sudo("-k ") + shell(command), passwordLine());
    }

    /**
     * A harmless command that checks the sudo password is right, so the UI can tell before running a real action.
     */
    public Command verifyPassword() {
        if (!access.needsPassword()) {
            return new Command("true", null);
        }
        if (access == RootAccess.SYSTEM_ASKS) {
            return new Command("sudo -n -- true", null);
        }
        // In the C locale sudo answers in English whatever the server's language, so its words can be read.
        return new Command("LC_ALL=C sudo -S -p '' -k -- true", passwordLine());
    }

    /**
     * What a command run through sudo starts with. A login shell is not used: -n and -S both keep sudo from ever
     * prompting on a terminal Kubo has not got.
     *
     * @param ticket "-k " to have the password read each time, empty to let sudo keep its ticket
     */
    private String sudo(String ticket) {
        return switch (access) {
            case SUDO_NOPASSWD, SYSTEM_ASKS -> "sudo -n -- /bin/sh -c ";
            // -S reads the password from stdin, -p '' silences the prompt.
            case SUDO_PASSWORD -> "sudo " + ticket + "-S -p '' -- /bin/sh -c ";
            case ROOT, NONE, UNKNOWN -> throw new IllegalStateException("This user cannot act as root");
        };
    }

    /** What the shell is given: the command, ended at its limit when it only reads. */
    private static String shell(String command) {
        return OnlyReading.here() ? "'" + LIMITED + "' kubo " + ShellQuote.quote(command) : ShellQuote.quote(command);
    }

    /** The password sudo waits for, or null when it asks for none. */
    private byte[] passwordLine() {
        if (!access.needsPassword() || access == RootAccess.SYSTEM_ASKS && granted) {
            return null;
        }
        if (!hasPassword()) {
            throw new IllegalStateException("The sudo password is needed first");
        }
        return passwordBytes();
    }

    private static byte[] after(byte[] password, byte[] script) {
        if (password == null) {
            return script;
        }
        byte[] both = Arrays.copyOf(password, password.length + script.length);
        System.arraycopy(script, 0, both, password.length, script.length);
        Arrays.fill(password, (byte) 0);
        return both;
    }

    private byte[] passwordBytes() {
        char[] withNewline = Arrays.copyOf(password, password.length + 1);
        withNewline[password.length] = '\n';
        byte[] bytes = new String(withNewline).getBytes(StandardCharsets.UTF_8);
        Arrays.fill(withNewline, '\0');
        return bytes;
    }
}
