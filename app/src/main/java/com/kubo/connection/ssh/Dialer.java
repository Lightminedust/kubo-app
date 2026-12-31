package com.kubo.connection.ssh;

import com.kubo.connection.ssh.SshConnection.Step;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.keys.KeyAgent;
import com.kubo.keys.KeyAgents;
import net.schmizz.sshj.DefaultConfig;
import net.schmizz.sshj.SSHClient;
import net.schmizz.sshj.common.DisconnectReason;
import net.schmizz.sshj.transport.TransportException;
import net.schmizz.sshj.userauth.UserAuthException;
import net.schmizz.sshj.userauth.keyprovider.FileKeyProvider;
import net.schmizz.sshj.userauth.keyprovider.KeyFormat;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;
import net.schmizz.sshj.userauth.keyprovider.KeyProviderUtil;
import net.schmizz.sshj.userauth.method.AuthKeyboardInteractive;
import net.schmizz.sshj.userauth.method.AuthPassword;
import net.schmizz.sshj.userauth.method.PasswordResponseProvider;
import net.schmizz.sshj.userauth.password.PasswordFinder;
import net.schmizz.sshj.userauth.password.Resource;

import java.io.CharArrayReader;
import java.io.IOException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.security.PublicKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * What it takes to open a line to a server, the first time and each time it breaks: where it is, the way there, and
 * what signs in. The key, or the password, stays in memory for as long as the connection does, is never written, and is
 * gone with it. The servers have to show the same keys as the first time: nobody is asked again.
 */
final class Dialer {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    /** Somebody who compares fingerprints takes longer than that: their answer is waited for without the line. */
    private static final int FIRST_HANDSHAKE_MS = 40_000;
    /** Signing in may take a server a while, the first time. */
    private static final int FIRST_SIGN_IN_MS = 180_000;
    private static final int HANDSHAKE_MS = 20_000;
    /** How long an answer of the server itself may take, once signed in. */
    private static final int ANSWER_MS = 30_000;
    /** Somebody may have a passphrase to type into their agent; a server closes the door by itself after two minutes. */
    private static final Duration SIGNING = Duration.ofSeconds(110);

    private final SshTarget target;
    private final List<Route.Hop> hops;
    private final java.util.function.IntConsumer crossing;
    private final SshConnection via;
    private final DefaultConfig config = new DefaultConfig();
    /** What signs in to the server at the end, and to those in between that have nothing of their own. */
    private Access own = new Access();
    private final List<Access> theirs = new ArrayList<>();
    /** The key of the agent that opened each server on the way, by its fingerprint: the only one offered from then on. */
    private final Map<SshTarget, KeyAgent.Held> opened = new HashMap<>();
    private PublicKey known;
    private List<PublicKey> hopsKnown = List.of();

    /** What signs in to a server: one of the three. */
    private static final class Access {
        private KeyProvider key;
        private char[] password;
        private SshCredentials.Agent agent;

        private boolean none() {
            return key == null && password == null && agent == null;
        }

        private void wipe() {
            if (password != null) {
                Arrays.fill(password, '\0');
                password = null;
            }
            key = null;
            agent = null;
        }
    }

    /**
     * @param route the servers in between, each opened for this line only
     * @param via   the open connection it goes through; null without one
     */
    Dialer(SshTarget target, Route route, SshConnection via) {
        this.target = target;
        this.hops = route.hops();
        this.crossing = route.crossing();
        this.via = via;
    }

    /** Reads the key, or takes a copy of the password. A wrong passphrase is reported without touching the network. */
    synchronized void with(SshCredentials credentials) throws SshConnectionException {
        own = access(credentials);
        if (own.agent != null) {
            offers(target, own);
        }
        for (Route.Hop hop : hops) {
            try {
                Access its = hop.credentials() == null ? own : access(hop.credentials());
                theirs.add(its);
                if (its != own && its.agent != null) {
                    offers(hop.target(), its);
                }
            } catch (SshConnectionException e) {
                throw e.at(hop.target());
            }
        }
    }

    private Access access(SshCredentials credentials) throws SshConnectionException {
        Access its = new Access();
        if (credentials instanceof SshCredentials.KeyFile keyFile) {
            its.key = loadKey(config, keyFile);
        } else if (credentials instanceof SshCredentials.KeyText keyText) {
            its.key = loadText(keyText);
        } else if (credentials instanceof SshCredentials.Password given) {
            its.password = given.password().clone();
        } else if (credentials instanceof SshCredentials.Agent agent) {
            its.agent = agent;
        }
        return its;
    }

    /** The key of an agent that opened the server, null when something else did. */
    synchronized KeyAgent.Held agentKey() {
        return opened.get(target);
    }

    /** The key that signs in, null with a password. */
    synchronized KeyProvider key() {
        return own.key;
    }

    SshConnection via() {
        return via;
    }

    /** Opens the first line. */
    LiveLine first(HostKeys.Judge judge, List<? extends HostKeys.Judge> judges, Consumer<Step> onStep) throws SshConnectionException {
        LiveLine line = dial(judge, judges, FIRST_HANDSHAKE_MS, onStep, crossing);
        synchronized (this) {
            known = judge.seen();
            hopsKnown = judges.stream().map(HostKeys.Judge::seen).toList();
        }
        return line;
    }

    /** Opens another one, to the same server and in the same way. */
    LiveLine again() throws SshConnectionException {
        HostKeys.Judge judge;
        List<HostKeys.Judge> judges;
        synchronized (this) {
            if (known == null || own.none()) {
                throw new SshConnectionException(Reason.AUTH_FAILED, "The session is over.");
            }
            judge = new HostKeys.Same(known);
            judges = hopsKnown.stream().<HostKeys.Judge>map(HostKeys.Same::new).toList();
        }
        return dial(judge, judges, HANDSHAKE_MS, step -> { }, hop -> { });
    }

    /** Forgets what signs in. No line is opened after that. */
    synchronized void wipe() {
        own.wipe();
        theirs.forEach(Access::wipe);
    }

    private LiveLine dial(HostKeys.Judge judge, List<? extends HostKeys.Judge> judges, int handshake, Consumer<Step> onStep,
                          java.util.function.IntConsumer crossed) throws SshConnectionException {
        SSHClient client = client(handshake);
        client.addHostKeyVerifier(judge);
        List<SSHClient> between = new ArrayList<>();
        LineSocket socket = null;
        LiveLine.Through through = null;
        try {
            onStep.accept(Step.REACHING_THE_SERVER);
            if (via != null) {
                LiveLine road = via.line();
                if (road == null) {
                    throw new SshConnectionException(Reason.UNREACHABLE, via.target().host() + " is not connected");
                }
                through = through(client, road.client, via.target(), target, judge);
            } else if (!hops.isEmpty()) {
                socket = new LineSocket();
                for (int i = 0; i < hops.size(); i++) {
                    SshTarget its = hops.get(i).target();
                    SSHClient hop = client(handshake);
                    between.add(hop);
                    hop.addHostKeyVerifier(judges.get(i));
                    try {
                        if (i == 0) {
                            hop.setSocketFactory(socket);
                            connect(hop, its, judges.get(i));
                        } else {
                            through(hop, between.get(i - 1), hops.get(i - 1).target(), its, judges.get(i));
                        }
                        crossed.accept(i);
                        hop.getTransport().setTimeoutMs(handshake == FIRST_HANDSHAKE_MS ? FIRST_SIGN_IN_MS : handshake);
                        authenticate(hop, its, theirs.get(i), onStep);
                    } catch (SshConnectionException e) {
                        throw e.at(its);
                    }
                }
                crossed.accept(hops.size());
                through = through(client, between.get(between.size() - 1), hops.get(hops.size() - 1).target(), target, judge);
            } else {
                socket = new LineSocket();
                client.setSocketFactory(socket);
                connect(client, target, judge);
            }
            onStep.accept(Step.AUTHENTICATING);
            client.getTransport().setTimeoutMs(handshake == FIRST_HANDSHAKE_MS ? FIRST_SIGN_IN_MS : handshake);
            authenticate(client, target, own, onStep);
            client.getTransport().setTimeoutMs(ANSWER_MS);
            client.getConnection().setTimeoutMs(ANSWER_MS);
            return new LiveLine(client, between, socket, through);
        } catch (SshConnectionException | RuntimeException e) {
            LiveLine.quietly(client);
            for (int i = between.size() - 1; i >= 0; i--) {
                LiveLine.quietly(between.get(i));
            }
            throw e;
        }
    }

    private SSHClient client(int handshake) {
        SSHClient client = new SSHClient(config);
        client.setConnectTimeout(CONNECT_TIMEOUT_MS);
        client.getTransport().setTimeoutMs(handshake);
        return client;
    }

    private static LiveLine.Through through(SSHClient client, SSHClient from, SshTarget between, SshTarget to, HostKeys.Judge judge)
            throws SshConnectionException {
        LiveLine.Through through = new LiveLine.Through(from, to);
        try {
            through.open();
            client.connectVia(through, to.host(), to.port());
            return through;
        } catch (IOException e) {
            if (judge.changed() || judge.revoked() != null) {
                throw changed(judge, e);
            }
            if (e instanceof TransportException its && its.getDisconnectReason() == DisconnectReason.HOST_KEY_NOT_VERIFIABLE) {
                throw new SshConnectionException(Reason.HOST_KEY_REJECTED, HostKeys.REJECTED, e);
            }
            throw new SshConnectionException(Reason.UNREACHABLE, t("{0} does not reach {1}", between.host(), to.host() + ":" + to.port()), e);
        }
    }

    private static SshConnectionException changed(HostKeys.Judge judge, IOException e) {
        if (judge.revoked() != null) {
            return new SshConnectionException(Reason.HOST_KEY_REVOKED, t("host key revoked in {0}", judge.revoked()), e, judge.changedHost(),
                    judge.shown());
        }
        return new SshConnectionException(Reason.HOST_KEY_CHANGED, judge instanceof HostKeys.Pinned
                ? "The server's host key is not the one recorded when the link was made." : HostKeys.CHANGED, e, judge.changedHost(),
                judge.shown());
    }

    private static void connect(SSHClient client, SshTarget target, HostKeys.Judge judge) throws SshConnectionException {
        try {
            client.connect(target.host(), target.port());
        } catch (TransportException e) {
            if (judge.changed() || judge.revoked() != null) {
                throw changed(judge, e);
            }
            if (e.getDisconnectReason() == DisconnectReason.HOST_KEY_NOT_VERIFIABLE) {
                throw new SshConnectionException(Reason.HOST_KEY_REJECTED, HostKeys.REJECTED, e);
            }
            throw new SshConnectionException(Reason.UNREACHABLE, "Connection interrupted: " + e.getMessage(), e);
        } catch (UnknownHostException e) {
            throw new SshConnectionException(Reason.UNREACHABLE, "Unknown host: " + target.host(), e);
        } catch (IOException e) {
            throw new SshConnectionException(Reason.UNREACHABLE,
                    "No answer from " + target.host() + ":" + target.port() + " (" + e.getMessage() + ")", e);
        }
    }

    private void authenticate(SSHClient client, SshTarget target, Access its, Consumer<Step> onStep) throws SshConnectionException {
        KeyProvider with;
        char[] secret;
        synchronized (this) {
            with = its.key;
            secret = its.password == null ? null : its.password.clone();
        }
        if (with == null && secret == null) {
            withAgent(client, target, its, onStep);
            return;
        }
        try {
            if (with != null) {
                client.authPublickey(target.username(), with);
            } else {
                // Servers take a password through "password" or "keyboard-interactive"; try both.
                PasswordFinder finder = secretFinder(secret);
                client.auth(target.username(), new AuthPassword(finder),
                        new AuthKeyboardInteractive(new PasswordResponseProvider(finder)));
            }
        } catch (UserAuthException e) {
            throw new SshConnectionException(Reason.AUTH_FAILED,
                    "Methods accepted by the server: "
                            + String.join(", ", client.getUserAuth().getAllowedMethods()), e);
        } catch (TransportException e) {
            throw new SshConnectionException(Reason.UNREACHABLE,
                    "Connection lost during authentication: " + e.getMessage(), e);
        } finally {
            if (secret != null) {
                Arrays.fill(secret, '\0');
            }
        }
    }

    /** The keys of the agents that may open this server, read from them now: they come and go. */
    private List<KeyAgent.Held> offers(SshTarget where, Access access) throws SshConnectionException {
        SshCredentials.Agent its;
        KeyAgent.Held before;
        synchronized (this) {
            its = access.agent;
            before = opened.get(where);
        }
        if (its == null) {
            throw new SshConnectionException(Reason.AUTH_FAILED, "The session is over.");
        }
        KeyAgents.Look look = KeyAgents.look(its.agents().get());
        if (look.agents().isEmpty()) {
            throw new SshConnectionException(Reason.AGENT_WITHOUT_KEY, t("no key agent answers on this computer"));
        }
        if (look.keys().isEmpty()) {
            throw new SshConnectionException(Reason.AGENT_WITHOUT_KEY, t("{0} holds no key", look.agents().get(0).name()));
        }
        String wanted = before != null ? before.fingerprint() : its.key();
        if (wanted.isEmpty()) {
            return look.keys();
        }
        List<KeyAgent.Held> first = look.keys().stream().filter(one -> one.fingerprint().equals(wanted)).toList();
        if (before == null && access == own && !where.equals(target)) {
            // It was chosen for the server at the end: the one in between may want another.
            return java.util.stream.Stream.concat(first.stream(), look.keys().stream().filter(one -> !first.contains(one))).toList();
        }
        if (first.isEmpty()) {
            throw new SshConnectionException(Reason.AGENT_WITHOUT_KEY, t("no agent holds this key any more: {0}",
                    before != null ? before.title() : KeyAgent.shortOf(wanted)));
        }
        return first;
    }

    private void withAgent(SSHClient client, SshTarget where, Access access, Consumer<Step> onStep) throws SshConnectionException {
        AgentAuth auth = new AgentAuth(offers(where, access), SIGNING, () -> onStep.accept(Step.AGENT_SIGNING));
        int before = client.getTransport().getTimeoutMs();
        client.getTransport().setTimeoutMs((int) SIGNING.plusSeconds(5).toMillis());
        try {
            client.auth(where.username(), auth);
        } catch (UserAuthException | TransportException e) {
            if (auth.unsigned() != null) {
                throw new SshConnectionException(Reason.AGENT_REFUSED, auth.unsigned().getMessage(), e);
            }
            if (saidTooMany(e)) {
                throw new SshConnectionException(Reason.AUTH_FAILED, t("it hung up after {0} keys", auth.offered()), e);
            }
            if (e instanceof TransportException) {
                throw new SshConnectionException(Reason.UNREACHABLE, "Connection lost during authentication: " + e.getMessage(), e);
            }
            throw new SshConnectionException(Reason.AUTH_FAILED, "Methods accepted by the server: "
                    + String.join(", ", client.getUserAuth().getAllowedMethods()), e);
        } finally {
            client.getTransport().setTimeoutMs(before);
        }
        synchronized (this) {
            opened.put(where, auth.signed());
        }
    }

    /** A server takes a handful of keys, then cuts the line. */
    private static boolean saidTooMany(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (String.valueOf(cause.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("too many authentication failures")) {
                return true;
            }
        }
        return false;
    }

    /** Reads a key held in memory, without turning it into a String or writing it anywhere. */
    private KeyProvider loadText(SshCredentials.KeyText keyText) throws SshConnectionException {
        try {
            KeyFormat format = KeyProviderUtil.detectKeyFileFormat(new CharArrayReader(keyText.key()), false);
            FileKeyProvider provider = net.schmizz.sshj.common.Factory.Named.Util.create(
                    config.getFileKeyProviderFactories(), format.toString());
            if (provider == null) {
                throw new SshConnectionException(Reason.KEY_UNREADABLE, "Unsupported key format: " + format);
            }
            provider.init(new CharArrayReader(keyText.key()), null,
                    keyText.passphrase().length == 0 ? null : secretFinder(keyText.passphrase()));
            // Read now, while the text is in hand: the provider keeps what it read, and nothing else.
            provider.getPrivate();
            provider.getPublic();
            return provider;
        } catch (IOException e) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, "Cannot read the link's key: " + e.getMessage(), e);
        }
    }

    static KeyProvider loadKey(DefaultConfig config, SshCredentials.KeyFile keyFile) throws SshConnectionException {
        if (!Files.isRegularFile(keyFile.file())) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE, "Key file not found: " + keyFile.file());
        }
        if (com.kubo.keys.KeptKeys.holds(keyFile.file())) {
            return loadKept(keyFile);
        }
        String location = keyFile.file().toString();
        try (SSHClient reader = new SSHClient(config)) {
            // The format (PuTTY .ppk, OpenSSH, PEM) is detected from the file content.
            KeyProvider key = keyFile.passphrase().length == 0
                    ? reader.loadKeys(location)
                    : reader.loadKeys(location, secretFinder(keyFile.passphrase()));
            // Read now, while the passphrase is in hand: the provider keeps what it read.
            key.getPrivate();
            key.getPublic();
            return key;
        } catch (IOException e) {
            if (keyFile.passphrase().length == 0) {
                // Nothing was given for a key that is locked: not a wrong passphrase, a missing one.
                throw new SshConnectionException(Reason.KEY_UNREADABLE,
                        "Passphrase needed (" + e.getMessage() + ")", e);
            }
            throw new SshConnectionException(Reason.KEY_UNREADABLE,
                    "Cannot read the private key (wrong passphrase or unsupported format): " + e.getMessage(), e);
        }
    }

    /**
     * A key Kubo keeps sealed: opened in memory, read by the SSH library from there, and the opened copy wiped as
     * soon as it has been read. It is never written in clear.
     */
    private static KeyProvider loadKept(SshCredentials.KeyFile keyFile) throws SshConnectionException {
        char[] text;
        try {
            text = com.kubo.keys.KeptKeys.standard().open(keyFile.file());
        } catch (IOException e) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE,
                    "Kubo's sealed key does not open on this computer: " + e.getMessage(), e);
        }
        try {
            boolean putty = new String(text, 0, Math.min(text.length, 20)).startsWith("PuTTY-User-Key-File");
            FileKeyProvider key = putty ? new net.schmizz.sshj.userauth.keyprovider.PuTTYKeyFile()
                    : new com.hierynomus.sshj.userauth.keyprovider.OpenSSHKeyV1KeyFile();
            if (keyFile.passphrase().length == 0) {
                key.init(new CharArrayReader(text));
            } else {
                key.init(new CharArrayReader(text), secretFinder(keyFile.passphrase()));
            }
            // Read now, while the text is in hand: the provider keeps what it read.
            key.getPrivate();
            key.getPublic();
            return key;
        } catch (IOException e) {
            throw new SshConnectionException(Reason.KEY_UNREADABLE,
                    "Cannot read Kubo's sealed key: " + e.getMessage(), e);
        } finally {
            Arrays.fill(text, '\0');
        }
    }

    private static PasswordFinder secretFinder(char[] secret) {
        return new PasswordFinder() {
            @Override
            public char[] reqPassword(Resource<?> resource) {
                return secret.clone();
            }

            @Override
            public boolean shouldRetry(Resource<?> resource) {
                return false;
            }
        };
    }
}
