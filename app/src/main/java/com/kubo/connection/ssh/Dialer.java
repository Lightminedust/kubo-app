package com.kubo.connection.ssh;

import com.kubo.connection.ssh.SshConnection.Step;
import com.kubo.connection.ssh.SshConnectionException.Reason;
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
import java.util.Arrays;
import java.util.function.Consumer;

/**
 * What it takes to open a line to a server, the first time and each time it breaks: where it is, the way there, and
 * what signs in. The key, or the password, stays in memory for as long as the connection does, is never written, and is
 * gone with it. The servers have to show the same keys as the first time: nobody is asked again.
 */
final class Dialer {

    private static final int CONNECT_TIMEOUT_MS = 10_000;
    /** Long enough for somebody to compare the fingerprint before the key exchange gives up. */
    private static final int FIRST_HANDSHAKE_MS = 180_000;
    private static final int HANDSHAKE_MS = 20_000;
    /** How long an answer of the server itself may take, once signed in. */
    private static final int ANSWER_MS = 30_000;

    private final SshTarget target;
    private final SshTarget jump;
    private final SshConnection via;
    private final DefaultConfig config = new DefaultConfig();
    private KeyProvider key;
    private char[] password;
    private PublicKey known;
    private PublicKey jumpKnown;

    /**
     * @param jump the server in between, signed in to with the same key or password; null to go straight
     * @param via  the open connection it goes through; null without one
     */
    Dialer(SshTarget target, SshTarget jump, SshConnection via) {
        this.target = target;
        this.jump = jump;
        this.via = via;
    }

    /** Reads the key, or takes a copy of the password. A wrong passphrase is reported without touching the network. */
    synchronized void with(SshCredentials credentials) throws SshConnectionException {
        if (credentials instanceof SshCredentials.KeyFile keyFile) {
            key = loadKey(keyFile);
        } else if (credentials instanceof SshCredentials.KeyText keyText) {
            key = loadText(keyText);
        } else if (credentials instanceof SshCredentials.Password given) {
            password = given.password().clone();
        }
    }

    /** The key that signs in, null with a password. */
    synchronized KeyProvider key() {
        return key;
    }

    SshConnection via() {
        return via;
    }

    /** Opens the first line. */
    LiveLine first(HostKeys.Judge judge, HostKeys.Judge jumpJudge, Consumer<Step> onStep) throws SshConnectionException {
        LiveLine line = dial(judge, jumpJudge, FIRST_HANDSHAKE_MS, onStep);
        synchronized (this) {
            known = judge.seen();
            jumpKnown = jumpJudge == null ? null : jumpJudge.seen();
        }
        return line;
    }

    /** Opens another one, to the same server and in the same way. */
    LiveLine again() throws SshConnectionException {
        HostKeys.Judge judge;
        HostKeys.Judge jumpJudge;
        synchronized (this) {
            if (known == null || key == null && password == null) {
                throw new SshConnectionException(Reason.AUTH_FAILED, "The session is over.");
            }
            judge = new HostKeys.Same(known);
            jumpJudge = jumpKnown == null ? null : new HostKeys.Same(jumpKnown);
        }
        return dial(judge, jumpJudge, HANDSHAKE_MS, step -> { });
    }

    /** Forgets what signs in. No line is opened after that. */
    synchronized void wipe() {
        if (password != null) {
            Arrays.fill(password, '\0');
            password = null;
        }
        key = null;
    }

    private LiveLine dial(HostKeys.Judge judge, HostKeys.Judge jumpJudge, int handshake, Consumer<Step> onStep)
            throws SshConnectionException {
        SSHClient client = client(handshake);
        client.addHostKeyVerifier(judge);
        SSHClient hop = null;
        LineSocket socket = null;
        LiveLine.Through through = null;
        try {
            onStep.accept(Step.REACHING_THE_SERVER);
            if (via != null) {
                LiveLine road = via.line();
                if (road == null) {
                    throw new SshConnectionException(Reason.UNREACHABLE, via.target().host() + " is not connected");
                }
                through = through(client, road.client, via.target(), judge);
            } else if (jump != null) {
                socket = new LineSocket();
                hop = client(handshake);
                hop.setSocketFactory(socket);
                hop.addHostKeyVerifier(jumpJudge);
                connect(hop, jump, jumpJudge);
                authenticate(hop, jump);
                through = through(client, hop, jump, judge);
            } else {
                socket = new LineSocket();
                client.setSocketFactory(socket);
                connect(client, target, judge);
            }
            onStep.accept(Step.AUTHENTICATING);
            authenticate(client, target);
            client.getTransport().setTimeoutMs(ANSWER_MS);
            client.getConnection().setTimeoutMs(ANSWER_MS);
            return new LiveLine(client, hop, socket, through);
        } catch (SshConnectionException | RuntimeException e) {
            LiveLine.quietly(client);
            if (hop != null) {
                LiveLine.quietly(hop);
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

    private LiveLine.Through through(SSHClient client, SSHClient from, SshTarget between, HostKeys.Judge judge)
            throws SshConnectionException {
        LiveLine.Through through = new LiveLine.Through(from, target);
        try {
            through.open();
            client.connectVia(through, target.host(), target.port());
            return through;
        } catch (IOException e) {
            if (judge.changed()) {
                throw changed(judge, e);
            }
            throw new SshConnectionException(Reason.UNREACHABLE, between.host() + " could not reach " + target.host() + ":"
                    + target.port() + " (" + e.getMessage() + ")", e);
        }
    }

    private static SshConnectionException changed(HostKeys.Judge judge, IOException e) {
        return new SshConnectionException(Reason.HOST_KEY_CHANGED, judge instanceof HostKeys.Pinned
                ? "The server's host key is not the one recorded when the link was made."
                : "The server's host key changed since the last connection.", e, judge.changedHost(), judge.shown());
    }

    private static void connect(SSHClient client, SshTarget target, HostKeys.Judge judge) throws SshConnectionException {
        try {
            client.connect(target.host(), target.port());
        } catch (TransportException e) {
            if (judge.changed()) {
                throw changed(judge, e);
            }
            if (e.getDisconnectReason() == DisconnectReason.HOST_KEY_NOT_VERIFIABLE) {
                throw new SshConnectionException(Reason.HOST_KEY_REJECTED, "The server's host key was not trusted.", e);
            }
            throw new SshConnectionException(Reason.UNREACHABLE, "Connection interrupted: " + e.getMessage(), e);
        } catch (UnknownHostException e) {
            throw new SshConnectionException(Reason.UNREACHABLE, "Unknown host: " + target.host(), e);
        } catch (IOException e) {
            throw new SshConnectionException(Reason.UNREACHABLE,
                    "No answer from " + target.host() + ":" + target.port() + " (" + e.getMessage() + ")", e);
        }
    }

    private void authenticate(SSHClient client, SshTarget target) throws SshConnectionException {
        KeyProvider with;
        char[] secret;
        synchronized (this) {
            with = key;
            secret = password == null ? null : password.clone();
        }
        try {
            if (with != null) {
                client.authPublickey(target.username(), with);
            } else if (secret != null) {
                // Servers take a password through "password" or "keyboard-interactive"; try both.
                PasswordFinder finder = secretFinder(secret);
                client.auth(target.username(), new AuthPassword(finder),
                        new AuthKeyboardInteractive(new PasswordResponseProvider(finder)));
            } else {
                throw new SshConnectionException(Reason.AUTH_FAILED, "The session is over.");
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

    private KeyProvider loadKey(SshCredentials.KeyFile keyFile) throws SshConnectionException {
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
