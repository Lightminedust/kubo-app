package com.kubo.connection;

import com.kubo.connection.ssh.SshTarget;
import com.kubo.keys.KeyAgent;

import java.util.List;
import java.util.Objects;

/**
 * A server the user connected to, remembered for next time. The key file is remembered as a path; the
 * password or passphrase only when the user explicitly asked, and then only encrypted for their Windows account.
 *
 * @param keyFile        path of the private key, empty for a password session; for a key an agent holds, its fingerprint and
 *                       what it is called
 * @param protectedSecret the password or passphrase encrypted by {@link WindowsSecrets}, empty when not remembered
 * @param lastUsedMillis  when it was last used, to list the most recent first
 * @param jump            the servers it is reached through, the nearest first, as user@host:port,user@host, or empty to reach it
 *                        directly
 * @param name            what the server called itself the last time it was reached, or empty
 * @param card            its network card and its address on this network, as {@link Wake} reads them, or empty for a
 *                        server that cannot be woken from here
 * @param alias           what its owner calls it, as it was imported, or empty: it comes before what the server calls itself
 */
public record SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                           String protectedSecret, long lastUsedMillis, String jump, String name, String card,
                           String alias) {

    public enum Auth { PASSWORD, KEY, AGENT }

    /**
     * How a session opened by an agent is written: as a key whose file is not one. A Kubo older than agents reads it as a
     * key that is missing, and keeps the list.
     */
    static final String BY_AGENT = "agent:";

    public SavedSession {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(auth, "auth");
        keyFile = keyFile == null ? "" : keyFile;
        if (auth == Auth.KEY && keyFile.startsWith(BY_AGENT)) {
            auth = Auth.AGENT;
            keyFile = keyFile.substring(BY_AGENT.length());
        }
        protectedSecret = protectedSecret == null ? "" : protectedSecret;
        jump = jump == null ? "" : jump.strip();
        name = name == null ? "" : name.strip();
        card = card == null ? "" : card.strip();
        alias = alias == null ? "" : alias.strip();
        // Validates username, host and port the same way a typed target is.
        new SshTarget(username, host, port);
        if (auth == Auth.KEY && keyFile.isBlank()) {
            throw new IllegalArgumentException("A key session needs its key file");
        }
    }

    public SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                        String protectedSecret, long lastUsedMillis) {
        this(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, "", "", "", "");
    }

    public SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                        String protectedSecret, long lastUsedMillis, String jump, String name) {
        this(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name, "", "");
    }

    public SavedSession(String id, String username, String host, int port, Auth auth, String keyFile,
                        String protectedSecret, long lastUsedMillis, String jump, String name, String card) {
        this(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name, card, "");
    }

    /** What to call it: what its owner calls it, else its own name once it was reached, else its address. */
    public String title() {
        return !alias.isEmpty() ? alias : name.isEmpty() ? host : name;
    }

    public SshTarget target() {
        return new SshTarget(username, host, port);
    }

    /** The servers it is reached through, the nearest first; none when this computer reaches it itself. */
    public List<SshTarget> hops() {
        return Hops.targets(jump, username);
    }

    /** The server it is reached from: the last of those in between, or null when this computer reaches it itself. */
    public SshTarget through() {
        List<SshTarget> all = hops();
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    public boolean remembersSecret() {
        return !protectedSecret.isEmpty();
    }

    /**
     * True for the same server, user, method and key: saving it again updates this entry instead of adding one.
     */
    public boolean sameAs(SshTarget target, Auth auth, String keyFile) {
        String its = keyFile == null ? "" : keyFile;
        return target().equals(target) && this.auth == auth
                && (auth == Auth.AGENT ? fingerprint(this.keyFile).equals(fingerprint(its)) : this.keyFile.equals(its));
    }

    /** The fingerprint of the key an agent signs in with, empty for any other session. */
    public String agentKey() {
        return auth == Auth.AGENT ? fingerprint(keyFile) : "";
    }

    /** What the key of an agent is called, or a short form of its fingerprint; empty for any other session. */
    public String agentKeyName() {
        int space = keyFile.indexOf(' ');
        return auth != Auth.AGENT || keyFile.isEmpty() ? "" : space < 0 ? KeyAgent.shortOf(keyFile) : keyFile.substring(space + 1);
    }

    /** How the key of an agent is named in a session: its fingerprint, then what its owner calls it. */
    public static String agentKey(KeyAgent.Held key) {
        return (key.fingerprint() + " " + key.comment().strip()).strip();
    }

    private static String fingerprint(String said) {
        int space = said.indexOf(' ');
        return space < 0 ? said : said.substring(0, space);
    }

    public SavedSession called(String name) {
        return new SavedSession(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name,
                card, alias);
    }

    public SavedSession withCard(String card) {
        return new SavedSession(id, username, host, port, auth, keyFile, protectedSecret, lastUsedMillis, jump, name,
                card, alias);
    }

    /** The same access under this name, at this address, behind these servers. */
    public SavedSession moved(SshTarget to, String jump, String alias) {
        boolean stays = to.host().equals(host) && to.port() == port;
        return new SavedSession(id, to.username(), to.host(), to.port(), auth, keyFile, protectedSecret, lastUsedMillis, jump,
                stays ? name : "", stays ? card : "", alias);
    }

    public SavedSession withSecret(String protectedSecret, long usedMillis) {
        return new SavedSession(id, username, host, port, auth, keyFile, protectedSecret, usedMillis, jump, name, card,
                alias);
    }
}
