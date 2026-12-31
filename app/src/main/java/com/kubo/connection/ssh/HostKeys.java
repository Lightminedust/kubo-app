package com.kubo.connection.ssh;

import static com.kubo.i18n.Words.t;

import com.hierynomus.sshj.userauth.certificate.Certificate;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.common.KeyType;
import net.schmizz.sshj.transport.verification.HostKeyVerifier;

import java.io.IOException;
import java.security.PublicKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/** The keys servers are known by: which are trusted, and who decides of a new one. */
final class HostKeys {

    static final String CHANGED = "The server's host key changed since the last connection.";
    static final String REJECTED = "The server's host key was not trusted.";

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

        /** Where it is written that the key it showed was given up; null when nothing says so. */
        default String revoked() {
            return null;
        }
    }

    static String blob(PublicKey key) {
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
     * What one attempt asks somebody, and what they answered. A question may take longer than a server waits: it stays open while the
     * line it came from is gone, and what was accepted counts for the next one.
     */
    static final class Questions {

        /** A server that is lost so soon after a question was not tired of waiting for the answer. */
        private static final long SOON = Duration.ofSeconds(5).toNanos();

        private final SshConnection.HostKeyPrompt prompt;
        private final KnownHosts books;
        /** The key accepted for each name, whether or not it could be written. */
        private final Map<String, String> accepted = new ConcurrentHashMap<>();
        private volatile CompletableFuture<Boolean> open;
        private volatile long since;
        private volatile Reason refusal = Reason.HOST_KEY_REJECTED;
        private volatile SshConnection.HostKey shown;
        private volatile String notSaved;

        Questions(SshConnection.HostKeyPrompt prompt, KnownHosts books) {
            this.prompt = prompt;
            this.books = books;
        }

        /** Who judges one server of the next line, by what is written now. */
        Asked judge() throws SshConnectionException {
            try {
                return new Asked(this, books.read());
            } catch (IOException e) {
                throw new SshConnectionException(Reason.HOST_KEY_REJECTED,
                        "Cannot read the trusted servers file " + books.own() + ": " + e.getMessage(), e);
            }
        }

        /** Why a key, trusted a moment ago, was not remembered; null when it was. */
        String notSaved() {
            return notSaved;
        }

        /**
         * After a line that was lost: waits for the answer to the question it left, if it left one.
         *
         * @return true when the key was accepted: another line will do
         * @throws SshConnectionException when it was refused
         */
        boolean answered(SshConnectionException lost) throws SshConnectionException {
            CompletableFuture<Boolean> its = open;
            open = null;
            boolean quick = its != null && its.isDone() && System.nanoTime() - since < SOON;
            if (its == null || quick || lost.reason() != Reason.UNREACHABLE) {
                return false;
            }
            boolean yes;
            try {
                yes = its.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                yes = false;
            } catch (ExecutionException e) {
                yes = false;
            }
            if (yes) {
                return true;
            }
            SshConnectionException refused = refusal == Reason.HOST_KEY_CHANGED
                    ? new SshConnectionException(refusal, CHANGED, lost, shown.host(), shown)
                    : new SshConnectionException(refusal, REJECTED, lost);
            throw lost.at() == null ? refused : refused.at(lost.at());
        }

        /** Asks, on a thread of its own: the one that waits belongs to the line, and ends with it. */
        private boolean ask(SshConnection.HostKey key, SshConnection.Change change) throws InterruptedException {
            CompletableFuture<Boolean> answer = new CompletableFuture<>();
            shown = key;
            refusal = change == null ? Reason.HOST_KEY_REJECTED : Reason.HOST_KEY_CHANGED;
            since = System.nanoTime();
            open = answer;
            SshConnection.POOL.execute(() -> {
                boolean yes = false;
                try {
                    SshConnection.Answer said = change != null ? prompt.changed(change)
                            : prompt.trust(key) ? SshConnection.Answer.ACCEPT : SshConnection.Answer.REFUSE;
                    yes = said != null && said != SshConnection.Answer.REFUSE;
                    if (yes) {
                        accepted.put(key.host(), key.key());
                        keep(key, said);
                    }
                } finally {
                    answer.complete(yes);
                }
            });
            try {
                return answer.get();
            } catch (ExecutionException e) {
                return false;
            }
        }

        private void keep(SshConnection.HostKey key, SshConnection.Answer said) {
            try {
                books.trust(key);
            } catch (IOException e) {
                // Trusted for this session only; the connection reports it so the user knows why they are asked again.
                notSaved = "Trusted for this session only (" + e.getMessage() + ")";
            }
            if (said == SshConnection.Answer.ACCEPT_EVERYWHERE) {
                try {
                    books.trustInSsh(key);
                } catch (IOException e) {
                    notSaved = t("not written in {0}: {1}", "~/.ssh/known_hosts", e.getMessage());
                }
            }
        }
    }

    /**
     * Known servers pass silently; for one nobody knows, or one that shows another key than the ones it is known by, somebody is
     * asked, and what they accept is remembered.
     */
    static final class Asked implements Judge {

        private final Questions questions;
        private final List<KnownHosts.Line> lines;
        private volatile PublicKey seen;
        private volatile boolean changed;
        private volatile String revoked;
        private volatile SshConnection.HostKey shown;

        private Asked(Questions questions, List<KnownHosts.Line> lines) {
            this.questions = questions;
            this.lines = lines;
        }

        @Override
        public boolean verify(String hostname, int port, PublicKey key) {
            // Without an authority that is known here, a certificate is worth the key in it, and no more.
            PublicKey plain = key instanceof Certificate<?> its ? its.getKey() : key;
            KeyType type = KeyType.fromKey(plain);
            if (type == KeyType.UNKNOWN) {
                return false;
            }
            String name = KnownHosts.name(hostname, port);
            String its = blob(plain);
            String authority = key instanceof Certificate<?> signed ? Base64.getEncoder().encodeToString(signed.getSignatureKey()) : "";
            SshConnection.HostKey showing = new SshConnection.HostKey(name, type.toString(), KnownHosts.fingerprint(its), its);
            revoked = lines.stream().filter(one -> one.mark() == KnownHosts.Mark.REVOKED && one.isFor(name)
                    && (one.key().equals(its) || one.key().equals(authority))).map(one -> one.kept(name).place()).findFirst().orElse(null);
            if (revoked != null) {
                shown = showing;
                return false;
            }
            boolean known = its.equals(questions.accepted.get(name)) || has(KnownHosts.Mark.PLAIN, name, its)
                    || !authority.isEmpty() && has(KnownHosts.Mark.AUTHORITY, name, authority)
                    // Known at its usual port, it is known at another one by the same key, as for ssh.
                    || port != 22 && has(KnownHosts.Mark.PLAIN, KnownHosts.name(hostname, 22), its);
            if (!known) {
                List<KnownHosts.Kept> before = lines.stream().filter(one -> one.mark() == KnownHosts.Mark.PLAIN && one.isFor(name))
                        .map(one -> one.kept(name)).toList();
                shown = showing;
                boolean yes;
                try {
                    yes = questions.ask(showing, before.isEmpty() ? null : new SshConnection.Change(showing, before,
                            KnownHosts.others(lines, showing), questions.books.replaces(lines, name)));
                } catch (InterruptedException lost) {
                    // The line was given up while somebody was thinking: their answer is waited for elsewhere.
                    Thread.currentThread().interrupt();
                    return false;
                }
                if (!yes) {
                    changed = !before.isEmpty();
                    return false;
                }
            }
            seen = key;
            return true;
        }

        private boolean has(KnownHosts.Mark mark, String name, String key) {
            return lines.stream().anyMatch(one -> one.mark() == mark && one.key().equals(key) && one.isFor(name));
        }

        /**
         * The sorts of keys to ask the server for first: those it is known by. With none, plain keys: a certificate nobody here can
         * check only gets in the way.
         */
        @Override
        public List<String> findExistingAlgorithms(String hostname, int port) {
            String name = KnownHosts.name(hostname, port);
            Set<String> all = new LinkedHashSet<>();
            boolean authority = lines.stream().anyMatch(one -> one.mark() == KnownHosts.Mark.AUTHORITY && one.isFor(name));
            for (KeyType one : KeyType.values()) {
                if (one != KeyType.UNKNOWN && (one.getParent() != null) == authority) {
                    all.addAll(algorithms(one.toString()));
                }
            }
            if (!authority) {
                String usual = KnownHosts.name(hostname, 22);
                Set<String> known = new LinkedHashSet<>();
                for (String place : List.of(name, usual)) {
                    if (known.isEmpty()) {
                        lines.stream().filter(one -> one.mark() == KnownHosts.Mark.PLAIN && one.isFor(place)).map(KnownHosts.Line::type)
                                .forEach(one -> known.addAll(algorithms(one)));
                    }
                }
                all = known.isEmpty() ? all : known;
            }
            return List.copyOf(all);
        }

        private static List<String> algorithms(String type) {
            return type.equals("ssh-rsa") ? List.of("rsa-sha2-512", "rsa-sha2-256", type) : List.of(type);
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
        public String revoked() {
            return revoked;
        }

        @Override
        public String changedHost() {
            return shown == null ? "" : shown.host();
        }

        @Override
        public SshConnection.HostKey shown() {
            return shown;
        }
    }
}
