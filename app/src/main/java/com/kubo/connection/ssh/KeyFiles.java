package com.kubo.connection.ssh;

import net.schmizz.sshj.DefaultConfig;
import net.schmizz.sshj.userauth.keyprovider.KeyProvider;

import java.io.IOException;
import java.nio.file.Path;
import java.security.KeyPair;

/** Reads a private key of this computer, whatever its format, for the agent it is given to. */
public final class KeyFiles {

    private KeyFiles() {
    }

    /** @param passphrase empty for a key that has none; the caller wipes it */
    public static KeyPair read(Path file, char[] passphrase) throws SshConnectionException {
        KeyProvider key = Dialer.loadKey(new DefaultConfig(), new SshCredentials.KeyFile(file, passphrase));
        try {
            return new KeyPair(key.getPublic(), key.getPrivate());
        } catch (IOException e) {
            throw new SshConnectionException(SshConnectionException.Reason.KEY_UNREADABLE, String.valueOf(e.getMessage()), e);
        }
    }
}
