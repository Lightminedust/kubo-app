package com.kubo.connection;

import com.kubo.connection.ssh.SshTarget;

import java.util.Objects;

/**
 * A server the user connected to, remembered for next time. The key file is remembered as a path; the
 * password or passphrase only when the user explicitly asked, and then only encrypted for their Windows account.
 *
 * @param keyFile        path of the private key, empty for a password session
 * @param protectedSecret the password or passphrase encrypted by {@link WindowsSecrets}, empty when not remembered
 * @param lastUsedMillis  when it was last used, to list the most recent first
 * @param jump            the server it is reached through, as user@host:port, or empty to reach it directly
 * @param name            what the server called itself the last time it was reached, or empty
 * @param card            its network card and its address on this network, as {@link Wake} reads them, or empty for a
 *                        server that cannot be woken from here
 */
public record SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                           String protectedSecret, long lastUsedMillis, String jump, String name, String card) {

    public enum Auth { PASSWORD, KEY }

    public SavedSession {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(auth, "auth");
        keyFile = keyFile == null ? "" : keyFile;
        protectedSecret = protectedSecret == null ? "" : protectedSecret;
        jump = jump == null ? "" : jump.strip();
        name = name == null ? "" : name.strip();
        card = card == null ? "" : card.strip();
        // Validates username, host and port the same way a typed target is.
        new SshTarget(username, host, port);
        if (auth == Auth.KEY && keyFile.isBlank()) {
            throw new IllegalArgumentException("A key session needs its key file");
        }
    }

    public SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                        String protectedSecret, long lastUsedMillis) {
        this(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, "", "", "");
    }

    public SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                        String protectedSecret, long lastUsedMillis, String jump, String name) {
        this(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name, "");
    }

    /** What to call it: its own name once it was reached, its address until then. */
    public String title() {
        return name.isEmpty() ? host : name;
    }

    public SshTarget target() {
        return new SshTarget(username, host, port);
    }

    /** The server it is reached through, or null when this computer reaches it itself. */
    public SshTarget through() {
        try {
            return jump.isEmpty() ? null : SshTarget.parse(jump);
        } catch (IllegalArgumentException unreadable) {
            return null;
        }
    }

    public boolean remembersSecret() {
        return !protectedSecret.isEmpty();
    }

    /**
     * True for the same server, user, method and key: saving it again updates this entry instead of adding one.
     */
    public boolean sameAs(SshTarget target, Auth auth, String keyFile) {
        return target().equals(target) && this.auth == auth && this.keyFile.equals(keyFile == null ? "" : keyFile);
    }

    public SavedSession called(String name) {
        return new SavedSession(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name,
                card);
    }

    public SavedSession withCard(String card) {
        return new SavedSession(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name,
                card);
    }

    public SavedSession withSecret(String protectedSecret, long usedMillis) {
        return new SavedSession(id, username, host, port, auth, keyFile, protectedSecret, usedMillis, jump, name, card);
    }
}
