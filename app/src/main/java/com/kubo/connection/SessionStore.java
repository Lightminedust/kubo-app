package com.kubo.connection;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.platform.Host;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * The saved sessions, in {@code .kubo/sessions.json} under the user's home folder. Written whole to a temporary
 * file then moved into place, so the file is never half-written. Methods block when a secret is involved — the
 * system is asked to encrypt it — so call them off the UI thread.
 */
public final class SessionStore {

    public static final Path FILE = Path.of(System.getProperty("user.home"), ".kubo", "sessions.json");

    /**
     * How secrets are encrypted for storage.
     */
    public interface Protection {

        boolean available();

        /**
         * One sentence for the connection screen saying who can read a remembered secret, or why none is kept.
         * Shown to the user, so it has to be true of this system rather than of Kubo in general.
         */
        default String explanation() {
            return "";
        }

        String protect(char[] secret) throws IOException;

        char[] unprotect(String protectedSecret) throws IOException;
    }

    private record Document(List<SavedSession> sessions) {
    }

    /** A session as the file has it: {@link SavedSession#BY_AGENT} says why this is not the session itself. */
    private record Written(String id, String username, String host, int port, Auth auth, String keyFile, String protectedSecret,
                           long lastUsedMillis, String jump, String name, String card, String alias) {

        static Written of(SavedSession its) {
            boolean agent = its.auth() == Auth.AGENT;
            return new Written(its.id(), its.username(), its.host(), its.port(), agent ? Auth.KEY : its.auth(),
                    agent ? SavedSession.BY_AGENT + its.keyFile() : its.keyFile(), its.protectedSecret(), its.lastUsedMillis(),
                    its.jump(), its.name(), its.card(), its.alias());
        }
    }

    private record WrittenDocument(List<Written> sessions) {
    }

    private final Path file;
    private final Protection protection;
    private final Clock clock;
    private final com.kubo.vault.LocalSeal seal;
    /** Why the last reading came back empty when it should not have; empty when it did not. */
    private volatile String problem = "";
    private final ObjectMapper mapper = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    public SessionStore(Path file, Protection protection, Clock clock) {
        this(file, protection, clock, com.kubo.vault.LocalSeal.forFile(file));
    }

    /**
     * @param seal how the file is kept on disk: sealed in Kubo's own folder on Windows, as it is elsewhere
     */
    public SessionStore(Path file, Protection protection, Clock clock, com.kubo.vault.LocalSeal seal) {
        this.file = Objects.requireNonNull(file, "file");
        this.protection = Objects.requireNonNull(protection, "protection");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.seal = Objects.requireNonNull(seal, "seal");
    }

    /** Whether the list can be read without waiting on Windows for its key. */
    public boolean ready() {
        return seal.ready();
    }

    /** Runs once the list can be read, on whichever thread got there. */
    public void whenReady(Runnable then) {
        seal.whenReady(then);
    }

    /** Why the list came back empty when there is a file, or an empty string. */
    public String problem() {
        return problem;
    }

    /**
     * The user's own store, secrets protected by whatever this system offers — and not stored at all where it
     * offers nothing. One for the whole application: two of them changing the file at once would undo each other.
     */
    public static SessionStore standard() {
        return Standard.STORE;
    }

    private static final class Standard {
        private static final SessionStore STORE = new SessionStore(FILE, Host.isWindows() ? new WindowsSecrets()
                : new NoSecrets(), Clock.systemUTC());
    }

    public boolean canRememberSecrets() {
        return protection.available();
    }

    /**
     * What to tell the user about where a remembered secret lives on this system.
     */
    public String protectionNote() {
        return protection.explanation();
    }

    /**
     * Saved sessions, most recently used first. A file that cannot be read is set aside as "sessions.json.broken"
     * instead of being overwritten by the next save. A sealed file whose key Windows did not give back is left
     * exactly as it is, and {@link #problem()} says so.
     */
    public synchronized List<SavedSession> list() {
        try {
            return load();
        } catch (IOException unavailable) {
            return List.of();
        }
    }

    /**
     * What a change starts from.
     *
     * @throws IOException when the file is there but its key is not: nothing may be written over it
     */
    private List<SavedSession> load() throws IOException {
        byte[] bytes;
        try {
            bytes = seal.read(file);
        } catch (com.kubo.vault.LocalSeal.Unavailable unavailable) {
            problem = "windows did not unseal this list: restart kubo";
            throw unavailable;
        } catch (IOException | RuntimeException unreadable) {
            setAside();
            return List.of();
        }
        problem = "";
        if (bytes == null) {
            return List.of();
        }
        try {
            Document document = mapper.readValue(bytes, Document.class);
            List<SavedSession> sessions = new ArrayList<>(document.sessions() == null ? List.of() : document.sessions());
            sessions.removeIf(Objects::isNull);
            sessions.sort(Comparator.comparingLong(SavedSession::lastUsedMillis).reversed());
            return List.copyOf(sessions);
        } catch (IOException | RuntimeException e) {
            setAside();
            return List.of();
        }
    }

    private void setAside() {
        try {
            Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {
            // Left where it is; listing stays empty.
        }
    }

    /**
     * Saves or updates the session used for a successful connection.
     *
     * @param keyFile        the key's path, null for a password session
     * @param rememberSecret whether the user asked to remember the password or passphrase; when false any secret
     *                       saved before is erased
     * @param secret         the secret typed now, or null to keep the one already saved
     * @return the session as saved
     * @throws IOException when the file cannot be written or the secret cannot be protected; nothing is changed
     */
    public synchronized SavedSession remember(SshTarget target, Auth auth, String keyFile, boolean rememberSecret,
                                              char[] secret) throws IOException {
        return remember(target, auth, keyFile, rememberSecret, secret, "");
    }

    /**
     * @param jump the server it was reached through, as user@host:port, or empty
     */
    public synchronized SavedSession remember(SshTarget target, Auth auth, String keyFile, boolean rememberSecret,
                                              char[] secret, String jump) throws IOException {
        List<SavedSession> sessions = new ArrayList<>(load());
        SavedSession existing = sessions.stream().filter(session -> session.sameAs(target, auth, keyFile)).findFirst()
                .orElse(null);
        String protectedSecret = "";
        if (rememberSecret) {
            if (secret != null && secret.length > 0) {
                protectedSecret = protection.protect(secret);
            } else if (existing != null) {
                protectedSecret = existing.protectedSecret();
            }
        }
        long now = clock.millis();
        SavedSession saved = existing != null
                ? new SavedSession(existing.id(), existing.username(), existing.host(), existing.port(), auth,
                        existing.keyFile(), protectedSecret, now, jump, existing.name(), existing.card(),
                        existing.alias())
                : new SavedSession(UUID.randomUUID().toString(), target.username(), target.host(), target.port(), auth,
                keyFile, protectedSecret, now, jump, "");
        sessions.remove(existing);
        sessions.add(0, saved);
        write(sessions);
        return saved;
    }

    /**
     * Keeps servers that were read elsewhere, all in one writing: either every one of them is kept or none is. One that is already there
     * takes the place of the one with its identity, the others come after those that were used, in the order they are given.
     */
    public synchronized void bring(List<SavedSession> all) throws IOException {
        List<SavedSession> sessions = new ArrayList<>(load());
        for (SavedSession one : all) {
            int at = 0;
            while (at < sessions.size() && !sessions.get(at).id().equals(one.id())) {
                at++;
            }
            if (at < sessions.size()) {
                sessions.set(at, one);
            } else {
                sessions.add(one);
            }
        }
        write(sessions);
    }

    public synchronized void forgetSecret(String id) throws IOException {
        List<SavedSession> sessions = new ArrayList<>(load());
        sessions.replaceAll(session -> session.id().equals(id) ? session.withSecret("", session.lastUsedMillis()) : session);
        write(sessions);
    }

    /**
     * Points a key session at its key file where it now is. Everything else stays, the remembered passphrase
     * included: the key moved, it did not change.
     *
     * @throws IllegalArgumentException when the path is blank
     */
    public synchronized void relocateKey(String id, String keyFile) throws IOException {
        if (keyFile == null || keyFile.isBlank()) {
            throw new IllegalArgumentException("A key session needs its key file");
        }
        List<SavedSession> sessions = new ArrayList<>(load());
        sessions.replaceAll(session -> session.id().equals(id) && session.auth() == Auth.KEY
                ? new SavedSession(session.id(), session.username(), session.host(), session.port(), session.auth(),
                        keyFile, session.protectedSecret(), session.lastUsedMillis(), session.jump(), session.name(),
                        session.card(), session.alias())
                : session);
        write(sessions);
    }

    /**
     * Gives a saved session a key to sign in with from now on. A password it remembered goes: it was the
     * password's, not the key's.
     *
     * @throws IllegalArgumentException when the path is blank
     */
    public synchronized void useKey(String id, String keyFile) throws IOException {
        if (keyFile == null || keyFile.isBlank()) {
            throw new IllegalArgumentException("A key session needs its key file");
        }
        List<SavedSession> sessions = new ArrayList<>(load());
        sessions.replaceAll(session -> session.id().equals(id)
                ? new SavedSession(session.id(), session.username(), session.host(), session.port(), Auth.KEY,
                        keyFile, session.auth() == Auth.KEY && keyFile.equals(session.keyFile())
                        ? session.protectedSecret() : "", session.lastUsedMillis(), session.jump(), session.name(),
                        session.card(), session.alias())
                : session);
        write(sessions);
    }

    /**
     * Keeps what the server at this address calls itself, for every account saved there: an address says little in a
     * list of servers. Nothing is written when it is already known.
     */
    public synchronized void called(String host, int port, String name) throws IOException {
        if (name == null || name.isBlank()) {
            return;
        }
        change(host, port, session -> session.called(name));
    }

    /** Keeps what wakes the server at this address, for every account saved there; empty when nothing does any more. */
    public synchronized void wakes(String host, int port, String card) throws IOException {
        change(host, port, session -> session.withCard(card));
    }

    /** Every session of one server; nothing is written when nothing moves. */
    private void change(String host, int port, java.util.function.UnaryOperator<SavedSession> how) throws IOException {
        List<SavedSession> before = load();
        List<SavedSession> after = before.stream().map(session -> session.host().equals(host) && session.port() == port
                ? how.apply(session) : session).toList();
        if (!after.equals(before)) {
            write(after);
        }
    }

    public synchronized void delete(String id) throws IOException {
        List<SavedSession> sessions = new ArrayList<>(load());
        sessions.removeIf(session -> session.id().equals(id));
        write(sessions);
    }

    /**
     * Decrypts a remembered secret; the caller wipes it after use.
     */
    public char[] secret(SavedSession session) throws IOException {
        if (!session.remembersSecret()) {
            throw new IOException("No secret remembered for " + session.target());
        }
        return protection.unprotect(session.protectedSecret());
    }

    private void write(List<SavedSession> sessions) throws IOException {
        seal.write(file, mapper.writeValueAsBytes(new WrittenDocument(sessions.stream().map(Written::of).toList())));
    }
}
