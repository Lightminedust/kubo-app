package com.kubo.connection;

import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.keys.KeptKeys;
import com.kubo.keys.KeyReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

/**
 * Opening a server saved on this computer: what it asks for before it can be tried, and the opening itself, with the
 * secret kept for it or the one typed now.
 */
public final class Reach {

    /** What must be typed or put back before a saved server can be opened. */
    public enum Asks {
        /** Nothing: it opens as it was saved. */
        NOTHING,
        /** Its password, which is not kept. */
        PASSWORD,
        /** The passphrase of its key, which is not kept. */
        PASSPHRASE,
        /** Its key file, which is no longer where it was. */
        KEY_FILE
    }

    private Reach() {
    }

    /** What this session asks for, read from its key file when it has one. */
    public static Asks asks(SavedSession session) {
        if (session.auth() == Auth.PASSWORD) {
            return session.remembersSecret() ? Asks.NOTHING : Asks.PASSWORD;
        }
        Path key;
        try {
            key = Path.of(session.keyFile());
        } catch (InvalidPathException broken) {
            return Asks.KEY_FILE;
        }
        if (!Files.isRegularFile(key)) {
            return Asks.KEY_FILE;
        }
        // A key Kubo keeps sealed says nothing before it is opened: tried as it is.
        if (session.remembersSecret() || KeptKeys.holds(key)) {
            return Asks.NOTHING;
        }
        return KeyReader.protectionOf(key).equals("passphrase") ? Asks.PASSPHRASE : Asks.NOTHING;
    }

    /**
     * Opens a saved server, through its jump host when it has one. Blocks: never on the JavaFX thread.
     *
     * @param typed  the password or passphrase typed now, wiped by the connection once used; null to use the one kept
     * @param prompt asked when the server's host key is not known yet
     */
    public static SshConnection open(SavedSession session, SessionStore store, char[] typed,
                                     SshConnection.HostKeyPrompt prompt) throws SshConnectionException {
        char[] secret;
        try {
            secret = typed != null ? typed : session.remembersSecret() ? store.secret(session) : new char[0];
        } catch (IOException unreadable) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, unreadable.getMessage(), unreadable);
        }
        SshCredentials credentials;
        SshTarget jump = null;
        try {
            credentials = session.auth() == Auth.KEY
                    ? new SshCredentials.KeyFile(Path.of(session.keyFile()), secret)
                    : new SshCredentials.Password(secret);
            if (!session.jump().isEmpty()) {
                jump = SshTarget.parse(session.jump().contains("@") ? session.jump()
                        : session.username() + "@" + session.jump());
            }
        } catch (IllegalArgumentException broken) {
            throw new SshConnectionException(Reason.UNREACHABLE, broken.getMessage(), broken);
        }
        return SshConnection.open(session.target(), credentials, prompt, step -> { }, jump);
    }
}
