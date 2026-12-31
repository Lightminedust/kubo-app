package com.kubo.connection.ssh;

import com.kubo.keys.KeyAgent;
import org.apache.sshd.common.util.buffer.Buffer;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.channels.Channels;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.Signature;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** A key agent living inside the test: it speaks what Pageant and ssh-agent speak, over a socket. */
final class FakeAgent implements AutoCloseable {

    final KeyAgent door;
    /** The comments of the keys it was asked to sign with, in order. */
    final List<String> signed = new CopyOnWriteArrayList<>();
    final Map<String, KeyPair> keys = new LinkedHashMap<>();
    volatile boolean refuses;
    volatile long thinksMs;

    private final ServerSocketChannel server;

    FakeAgent(Path socket) throws IOException {
        server = ServerSocketChannel.open(StandardProtocolFamily.UNIX);
        server.bind(UnixDomainSocketAddress.of(socket));
        door = new KeyAgent("ssh-agent", socket.toString());
        Thread listens = new Thread(() -> {
            while (server.isOpen()) {
                try {
                    SocketChannel one = server.accept();
                    Thread serves = new Thread(() -> serve(one));
                    serves.setDaemon(true);
                    serves.start();
                } catch (IOException over) {
                    return;
                }
            }
        });
        listens.setDaemon(true);
        listens.start();
    }

    static byte[] blob(KeyPair key) {
        Buffer blob = new ByteArrayBuffer();
        blob.putRawPublicKey(key.getPublic());
        return blob.getCompactData();
    }

    private void serve(SocketChannel socket) {
        try (socket) {
            DataInputStream in = new DataInputStream(Channels.newInputStream(socket));
            DataOutputStream out = new DataOutputStream(Channels.newOutputStream(socket));
            while (true) {
                byte[] asked = new byte[in.readInt()];
                in.readFully(asked);
                byte[] answer = answer(new ByteArrayBuffer(asked));
                out.writeInt(answer.length);
                out.write(answer);
                out.flush();
            }
        } catch (IOException | InterruptedException | GeneralSecurityException over) {
            // Whoever asked is gone.
        }
    }

    private byte[] answer(Buffer asked) throws IOException, InterruptedException, GeneralSecurityException {
        Buffer answer = new ByteArrayBuffer();
        int what = asked.getByte();
        if (what == 11) {
            answer.putByte((byte) 12);
            answer.putInt(keys.size());
            keys.forEach((name, key) -> {
                answer.putBytes(blob(key));
                answer.putString(name);
            });
            return answer.getCompactData();
        }
        byte[] blob = asked.getBytes();
        byte[] data = asked.getBytes();
        int flags = asked.getInt();
        for (Map.Entry<String, KeyPair> one : keys.entrySet()) {
            if (java.util.Arrays.equals(blob(one.getValue()), blob)) {
                signed.add(one.getKey());
                Thread.sleep(thinksMs);
                if (refuses) {
                    break;
                }
                Signature signs = Signature.getInstance(flags == 4 ? "SHA512withRSA" : flags == 2 ? "SHA256withRSA" : "SHA1withRSA");
                signs.initSign(one.getValue().getPrivate());
                signs.update(data);
                String algorithm = flags == 4 ? "rsa-sha2-512" : flags == 2 ? "rsa-sha2-256" : "ssh-rsa";
                Buffer signature = new ByteArrayBuffer();
                signature.putString(algorithm);
                signature.putBytes(signs.sign());
                answer.putByte((byte) 14);
                answer.putBytes(signature.getCompactData());
                return answer.getCompactData();
            }
        }
        return new byte[]{5};
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
