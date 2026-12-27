package com.kubo.connection.ssh;

import com.kubo.vault.LocalSeal;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.common.KeyType;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;
import net.schmizz.sshj.transport.verification.OpenSSHKnownHosts;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** The keys servers are known by: which are trusted, and who decides of a new one. */
final class HostKeys {

    /** One change at a time to the trusted keys, so two servers trusted at once both stay. */
    private static final Object CHANGES = new Object();

    private HostKeys() {
    }

    /** Says whether a server is the one it should be, and keeps the key it showed. */
    interface Judge extends HostKeyVerifier {

        /** The key that was accepted, null while none was. */
        PublicKey seen();

        /** True when the server showed another key than the one it is known by. */
        boolean changed();

        /** The server whose key changed, as it is named among the trusted ones. */
        String changedHost();

        /** The key it showed instead, or null. */
        default SshConnection.HostKey shown() {
            return null;
        }
    }

    /** The keys a server is trusted by, in the order they were written. */
    static List<SshConnection.HostKey> known(Path knownHosts, String host, int port) throws IOException {
        String name = port == 22 ? host : "[" + host + "]:" + port;
        OpenSSHKnownHosts known = new OpenSSHKnownHosts(new StringReader(text(LocalSeal.forFile(knownHosts), knownHosts)));
        List<SshConnection.HostKey> all = new ArrayList<>();
        for (OpenSSHKnownHosts.KnownHostEntry entry : known.entries()) {
            if (entry.appliesTo(name)) {
                String[] parts = entry.getLine().strip().split("\\s+");
                for (int i = 0; i + 1 < parts.length; i++) {
                    if (parts[i].matches("(?:ssh|ecdsa|sk)-.+")) {
                        all.add(new SshConnection.HostKey(name, parts[i], fingerprint(parts[i + 1])));
                        break;
                    }
                }
            }
        }
        return all;
    }

    private static String fingerprint(String base64) {
        try {
            byte[] print = java.security.MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(base64));
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(print);
        } catch (java.security.NoSuchAlgorithmException | IllegalArgumentException unreadable) {
            return "";
        }
    }

    /** @return how many keys were forgotten */
    static int forget(Path knownHosts, String host) throws IOException {
        Objects.requireNonNull(host, "host");
        if (host.isBlank()) {
            return 0;
        }
        LocalSeal seal = LocalSeal.forFile(knownHosts);
        synchronized (CHANGES) {
            OpenSSHKnownHosts known = new OpenSSHKnownHosts(new StringReader(text(seal, knownHosts)));
            StringBuilder kept = new StringBuilder();
            int forgotten = 0;
            for (OpenSSHKnownHosts.KnownHostEntry entry : known.entries()) {
                if (entry.appliesTo(host)) {
                    forgotten++;
                } else {
                    kept.append(entry.getLine()).append('\n');
                }
            }
            if (forgotten > 0) {
                seal.write(knownHosts, kept.toString().getBytes(StandardCharsets.UTF_8));
            }
            return forgotten;
        }
    }

    /** The trusted keys as text, opened if they are sealed; empty when there are none yet. */
    private static String text(LocalSeal seal, Path knownHosts) throws IOException {
        byte[] bytes = seal.read(knownHosts);
        return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
    }

    private static String blob(PublicKey key) {
        return Base64.getEncoder().encodeToString(new Buffer.PlainBuffer().putPublicKey(key).getCompactData());
    }

    /**
     * Accepts only a host key recorded beforehand, whatever name the server is reached by: the keys a link wrote down
     * when it was made.
     */
    static final class Pinned implements Judge {

        private final Set<String> keys = new HashSet<>();
        private final List<String> algorithms = new ArrayList<>();
        private volatile PublicKey seen;
        private volatile boolean refused;
        private volatile String host = "";

        Pinned(List<String> lines) {
            for (String line : lines) {
                String[] parts = line.strip().split("\\s+");
                // "type base64", or a known_hosts line "host type base64".
                int at = parts.length >= 3 && !parts[0].startsWith("ssh-") && !parts[0].startsWith("ecdsa-") ? 1 : 0;
                if (parts.length >= at + 2) {
                    keys.add(parts[at] + " " + parts[at + 1]);
                    if (!algorithms.contains(parts[at])) {
                        algorithms.add(parts[at]);
                    }
                }
            }
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            boolean known = keys.contains(KeyType.fromKey(key) + " " + blob(key));
            if (known) {
                seen = key;
            } else {
                refused = true;
                host = hostname;
            }
            return known;
        }

        @Override
        public List<String> findExistingAlgorithms(String hostname, int port) {
            return List.copyOf(algorithms);
        }

        @Override
        public PublicKey seen() {
            return seen;
        }

        @Override
        public boolean changed() {
            return refused;
        }

        @Override
        public String changedHost() {
            return host;
        }
    }

    /** Accepts the key a server already showed on this connection, and no other: nobody is asked twice. */
    static final class Same implements Judge {

        private final PublicKey known;
        private volatile boolean changed;
        private volatile String host = "";

        Same(PublicKey known) {
            this.known = Objects.requireNonNull(known, "known");
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            boolean same = blob(known).equals(blob(key));
            if (!same) {
                changed = true;
                host = hostname;
            }
            return same;
        }

        /** Asks the server for the key of the same sort: it has several, and another of its own would look changed. */
        @Override
        public List<String> findExistingAlgorithms(String hostname, int port) {
            String type = KeyType.fromKey(known).toString();
            return type.equals("ssh-rsa") ? List.of("rsa-sha2-512", "rsa-sha2-256", type) : List.of(type);
        }

        @Override
        public PublicKey seen() {
            return known;
        }

        @Override
        public boolean changed() {
            return changed;
        }

        @Override
        public String changedHost() {
            return host;
        }
    }

    /**
     * Known servers pass silently, new servers go through the prompt and are remembered,
     * servers whose key changed are refused.
     */
    static final class TrustOnFirstUse extends OpenSSHKnownHosts implements Judge {

        private final SshConnection.HostKeyPrompt prompt;
        private final Path knownHosts;
        private final LocalSeal seal;
        private volatile PublicKey seen;
        private volatile boolean changed;
        private volatile String changedHost = "";
        private volatile SshConnection.HostKey shown;
        private volatile String notSaved;

        TrustOnFirstUse(SshConnection.HostKeyPrompt prompt, Path knownHosts) throws IOException {
            this(prompt, knownHosts, LocalSeal.forFile(knownHosts));
        }

        private TrustOnFirstUse(SshConnection.HostKeyPrompt prompt, Path knownHosts, LocalSeal seal) throws IOException {
            // Read from the opened text: sealed on disk, the file itself is nothing sshj could read.
            super(new StringReader(text(seal, knownHosts)));
            this.prompt = prompt;
            this.knownHosts = knownHosts;
            this.seal = seal;
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            boolean trusted = super.verify(hostname, port, key);
            if (trusted) {
                seen = key;
            }
            return trusted;
        }

        @Override
        public PublicKey seen() {
            return seen;
        }

        @Override
        public boolean changed() {
            return changed;
        }

        @Override
        public String changedHost() {
            return changedHost;
        }

        @Override
        public SshConnection.HostKey shown() {
            return shown;
        }

        /** Why the key, trusted a moment ago, was not remembered; null when it was. */
        String notSaved() {
            return notSaved;
        }

        @Override
        protected boolean hostKeyUnverifiableAction(String hostname, PublicKey key) {
            KeyType type = KeyType.fromKey(key);
            if (!prompt.trust(new SshConnection.HostKey(hostname, type.toString(), SshConnection.fingerprint(key)))) {
                return false;
            }
            try {
                HostEntry entry = new HostEntry(null, hostname, type, key);
                synchronized (CHANGES) {
                    // What is there now, not what this verifier read: another server may have been trusted since.
                    String current = text(seal, knownHosts);
                    String separator = current.isEmpty() || current.endsWith("\n") ? "" : "\n";
                    seal.write(knownHosts, (current + separator + entry.getLine() + "\n").getBytes(StandardCharsets.UTF_8));
                }
            } catch (IOException e) {
                // Trusted for this session only; the connection reports it so the user knows why they are asked again.
                notSaved = "Trusted for this session only (" + e.getMessage() + ")";
            }
            return true;
        }

        @Override
        protected boolean hostKeyChangedAction(String hostname, PublicKey key) {
            changed = true;
            changedHost = hostname;
            shown = new SshConnection.HostKey(hostname, KeyType.fromKey(key).toString(), SshConnection.fingerprint(key));
            return false;
        }
    }
}
