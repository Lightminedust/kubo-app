package com.kubo.connection;

import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ssh.Route;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.keys.KeptKeys;
import com.kubo.keys.KeyReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntConsumer;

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
        if (session.auth() == Auth.AGENT) {
            return Asks.NOTHING;
        }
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
     * Opens a saved server, through those in between when it has some, each opened the way it is when it is opened by itself.
     * Blocks: never on the JavaFX thread.
     *
     * @param hops   those in between, the nearest first
     * @param typed  the passwords and passphrases typed now, by the id of the server they are for, wiped by the connection
     *               once used; those that are kept are used for the others
     * @param prompt asked when a server's host key is not known yet
     */
    public static ServerConnection open(SavedSession session, List<Hops.Between> hops, SessionStore store, Map<String, char[]> typed,
                                     SshConnection.HostKeyPrompt prompt) throws SshConnectionException {
        SshCredentials own = credentials(session, store, typed.get(session.id()));
        try {
            return SshConnection.open(session.target(), own, prompt, step -> { }, route(hops, store, typed, hop -> { }));
        } finally {
            own.wipe();
        }
    }

    /** The servers a saved one goes through, by what is saved now and by ~/.ssh/config. */
    public static List<Hops.Between> between(SavedSession session, SessionStore store) throws SshConnectionException {
        if (session.jump().isEmpty()) {
            return List.of();
        }
        try {
            return Hops.read(session.jump(), session.username(), store.list(), SshConfig.standard()).stream()
                    .map(one -> Hops.shares(one.by(), session.auth(), session.keyFile()) ? one.with(null) : one).toList();
        } catch (IllegalArgumentException broken) {
            throw new SshConnectionException(Reason.UNREACHABLE, broken.getMessage(), broken);
        }
    }

    /** @param crossing told which one is being signed in to, as {@link Route} says */
    public static Route route(List<Hops.Between> hops, SessionStore store, Map<String, char[]> typed, IntConsumer crossing)
            throws SshConnectionException {
        List<Route.Hop> all = new ArrayList<>();
        try {
            for (Hops.Between hop : hops) {
                try {
                    all.add(new Route.Hop(hop.target(), hop.by() == null ? null : credentials(hop.by(), store, typed.get(hop.by().id()))));
                } catch (SshConnectionException e) {
                    throw e.at(hop.target());
                }
            }
        } catch (SshConnectionException e) {
            all.stream().map(Route.Hop::credentials).filter(Objects::nonNull).forEach(SshCredentials::wipe);
            throw e;
        }
        return new Route(all, crossing);
    }

    private static SshCredentials credentials(SavedSession session, SessionStore store, char[] typed) throws SshConnectionException {
        char[] secret;
        try {
            secret = typed != null ? typed : session.remembersSecret() ? store.secret(session) : new char[0];
        } catch (IOException unreadable) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, unreadable.getMessage(), unreadable);
        }
        try {
            return switch (session.auth()) {
                case KEY -> new SshCredentials.KeyFile(Path.of(session.keyFile()), secret);
                case AGENT -> new SshCredentials.Agent(session.agentKey());
                case PASSWORD -> new SshCredentials.Password(secret);
            };
        } catch (IllegalArgumentException broken) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, broken.getMessage(), broken);
        }
    }
}
