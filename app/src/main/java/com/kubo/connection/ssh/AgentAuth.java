package com.kubo.connection.ssh;

import com.kubo.keys.KeyAgent;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.common.Message;
import net.schmizz.sshj.common.SSHPacket;
import net.schmizz.sshj.transport.TransportException;
import net.schmizz.sshj.userauth.AuthParams;
import net.schmizz.sshj.userauth.UserAuthException;
import net.schmizz.sshj.userauth.method.AbstractAuthMethod;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Signs in with the keys of an agent. The server is first asked whether it knows a key, which takes no signature: so
 * nobody is asked for a passphrase or a yes for a key that opens nothing here.
 */
final class AgentAuth extends AbstractAuthMethod {

    private static final Pattern OPENSSH = Pattern.compile("OpenSSH_(\\d+)\\.(\\d+)");

    /** One key offered in one way. */
    private record Offer(KeyAgent.Held key, String algorithm, int flags) {
    }

    private final List<KeyAgent.Held> keys;
    private final Duration patience;
    private final Runnable onSign;
    private final Deque<Offer> offers = new ArrayDeque<>();
    private Offer now;
    private volatile int offered;
    private volatile KeyAgent.Held signed;
    private volatile IOException unsigned;

    /** @param onSign told each time the agent is asked to sign */
    AgentAuth(List<KeyAgent.Held> keys, Duration patience, Runnable onSign) {
        super("publickey");
        this.keys = keys;
        this.patience = patience;
        this.onSign = onSign;
    }

    /** The key that opened the server, null as long as none did. */
    KeyAgent.Held signed() {
        return signed;
    }

    /** Why the agent did not sign, null when it was not asked or did. */
    IOException unsigned() {
        return unsigned;
    }

    /** How many keys were shown to the server. */
    int offered() {
        return offered;
    }

    @Override
    public void init(AuthParams params) {
        super.init(params);
        offers.clear();
        List<List<String>> ways = rsa(params.getTransport().getServerVersion());
        for (int way = 0; way < ways.size(); way++) {
            // Every key once before any of them again: a server counts, and stops listening after a few.
            for (KeyAgent.Held key : keys) {
                boolean rsa = key.type().startsWith("ssh-rsa");
                if (!rsa && way == 0) {
                    offers.add(new Offer(key, key.type(), 0));
                } else if (rsa) {
                    String its = ways.get(way).get(0);
                    offers.add(new Offer(key, key.type().replaceFirst("^ssh-rsa", its), flags(its)));
                }
            }
        }
    }

    /** How an RSA key may sign for this server, the best first. */
    static List<List<String>> rsa(String version) {
        Matcher its = OPENSSH.matcher(version == null ? "" : version);
        if (its.find()) {
            int major = Integer.parseInt(its.group(1));
            boolean old = major < 7 || major == 7 && Integer.parseInt(its.group(2)) < 2;
            return List.of(List.of(old ? "ssh-rsa" : "rsa-sha2-512"));
        }
        return List.of(List.of("rsa-sha2-512"), List.of("rsa-sha2-256"), List.of("ssh-rsa"));
    }

    private static int flags(String algorithm) {
        return switch (algorithm) {
            case "rsa-sha2-512" -> KeyAgent.RSA_SHA512;
            case "rsa-sha2-256" -> KeyAgent.RSA_SHA256;
            default -> 0;
        };
    }

    @Override
    public void request() throws UserAuthException, TransportException {
        now = offers.poll();
        if (now == null) {
            throw new UserAuthException("No key to offer");
        }
        offered++;
        params.getTransport().write(ask(now, false));
    }

    @Override
    public boolean shouldRetry() {
        // One that signed and was refused all the same is not the one that opened.
        signed = null;
        return !offers.isEmpty();
    }

    @Override
    public void handle(Message message, SSHPacket packet) throws UserAuthException, TransportException {
        if (message != Message.USERAUTH_60) {
            super.handle(message, packet);
            return;
        }
        // The server knows it. The agent may take its time, and somebody with it: the line is not held meanwhile.
        Offer its = now;
        onSign.run();
        SshConnection.POOL.execute(() -> {
            try {
                sign(its);
            } catch (IOException | RuntimeException e) {
                unsigned = e instanceof IOException said ? said : new IOException(e.getMessage(), e);
                params.getTransport().die(new UserAuthException(String.valueOf(e.getMessage()), e));
            }
        });
    }

    private void sign(Offer offer) throws IOException {
        SSHPacket request = ask(offer, true);
        byte[] whole = new Buffer.PlainBuffer().putString(params.getTransport().getSessionID()).putBuffer(request).getCompactData();
        byte[] signature = offer.key().agent().sign(offer.key(), whole, offer.flags(), patience);
        signed = offer.key();
        request.putString(signature);
        params.getTransport().write(request);
    }

    private SSHPacket ask(Offer offer, boolean signs) throws UserAuthException {
        SSHPacket request = buildReq();
        request.putBoolean(signs);
        request.putString(offer.algorithm());
        request.putString(offer.key().blob());
        return request;
    }
}
