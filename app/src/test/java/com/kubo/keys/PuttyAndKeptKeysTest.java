package com.kubo.keys;

import com.hierynomus.sshj.userauth.keyprovider.OpenSSHKeyV1KeyFile;
import com.kubo.vault.LocalSeal;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.userauth.keyprovider.FileKeyProvider;
import net.schmizz.sshj.userauth.keyprovider.PuTTYKeyFile;
import net.schmizz.sshj.userauth.password.PasswordUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.CharArrayReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Keys made for an account: a PuTTY .ppk that an SSH library reads back, locked or not, and a key Kubo keeps sealed,
 * which is never on the disk in clear.
 */
class PuttyAndKeptKeysTest {

    @TempDir
    Path folder;

    private static FileKeyProvider ppk(String text, String passphrase) {
        PuTTYKeyFile key = new PuTTYKeyFile();
        if (passphrase == null) {
            key.init(new StringReader(text));
        } else {
            key.init(new StringReader(text), PasswordUtils.createOneOff(passphrase.toCharArray()));
        }
        return key;
    }

    private static byte[] blob(java.security.PublicKey key) {
        return new Buffer.PlainBuffer().putPublicKey(key).getCompactData();
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            if (Arrays.equals(haystack, i, i + needle.length, needle, 0, needle.length)) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("an Ed25519 .ppk, open, reads back as the same key")
    void ed25519Open() throws Exception {
        KeyMaker.Pair pair = KeyMaker.make(KeyMaker.Type.ED25519, "olivier@srv");
        String text = KeyMaker.privateText(pair, KeyMaker.Format.PPK, null);

        assertTrue(text.startsWith("PuTTY-User-Key-File-3: ssh-ed25519\nEncryption: none\nComment: olivier@srv\n"));
        assertTrue(text.contains("\nPrivate-MAC: "));
        FileKeyProvider read = ppk(text, null);
        assertArrayEquals(pair.publicBlob(), blob(read.getPublic()));
        byte[] seed = ((EdECPrivateKey) pair.keys().getPrivate()).getBytes().orElseThrow();
        assertTrue(contains(read.getPrivate().getEncoded(), seed), "the private half is the same secret");
    }

    @Test
    @DisplayName("a .ppk locked by a passphrase opens with it, and not without the right one")
    void ed25519Locked() throws Exception {
        KeyMaker.Pair pair = KeyMaker.make(KeyMaker.Type.ED25519, "olivier@srv");
        String text = KeyMaker.privateText(pair, KeyMaker.Format.PPK, "a long passphrase".toCharArray());

        assertTrue(text.contains("Encryption: aes256-cbc\n"));
        assertTrue(text.contains("Key-Derivation: Argon2id\n"));
        assertArrayEquals(pair.publicBlob(), blob(ppk(text, "a long passphrase").getPublic()));
        byte[] seed = ((EdECPrivateKey) pair.keys().getPrivate()).getBytes().orElseThrow();
        assertTrue(contains(ppk(text, "a long passphrase").getPrivate().getEncoded(), seed));
        assertThrows(IOException.class, () -> ppk(text, "wrong").getPrivate());
    }

    @Test
    @DisplayName("an RSA .ppk, locked, reads back with the same private exponent")
    void rsaLocked() throws Exception {
        KeyMaker.Pair pair = KeyMaker.make(KeyMaker.Type.RSA, "deploy");
        String text = KeyMaker.privateText(pair, KeyMaker.Format.PPK, "pass".toCharArray());

        FileKeyProvider read = ppk(text, "pass");
        assertArrayEquals(pair.publicBlob(), blob(read.getPublic()));
        assertEquals(((RSAPrivateCrtKey) pair.keys().getPrivate()).getPrivateExponent(),
                ((RSAPrivateKey) read.getPrivate()).getPrivateExponent());
    }

    @Test
    @DisplayName("written as a .ppk in a folder: name.ppk and name.pub, never over an existing key")
    void writtenToAFolder() throws Exception {
        KeyMaker.Pair pair = KeyMaker.make(KeyMaker.Type.ED25519, "olivier@srv");
        Path file = folder.resolve("olivier_srv.ppk");

        KeyMaker.Made made = KeyMaker.write(pair, file, KeyMaker.Format.PPK, new char[0]);

        assertEquals(folder.resolve("olivier_srv.pub"), made.publicFile());
        assertEquals(pair.publicLine(), Files.readString(made.publicFile()).strip());
        assertArrayEquals(pair.publicBlob(), blob(ppk(Files.readString(file), null).getPublic()));
        assertFalse(made.encrypted());
        assertThrows(FileAlreadyExistsException.class,
                () -> KeyMaker.write(pair, file, KeyMaker.Format.PPK, new char[0]));
    }

    /** A seal for the tests: reverses the bytes behind a mark, so a file in clear would be seen at once. */
    private static final class TestSeal implements LocalSeal {
        final Map<Path, byte[]> written = new HashMap<>();

        @Override
        public byte[] read(Path file) throws IOException {
            if (!Files.exists(file)) {
                return null;
            }
            byte[] sealed = Files.readAllBytes(file);
            byte[] plain = new byte[sealed.length - 4];
            for (int i = 0; i < plain.length; i++) {
                plain[i] = sealed[sealed.length - 1 - i];
            }
            return plain;
        }

        @Override
        public void write(Path file, byte[] content) throws IOException {
            byte[] sealed = new byte[content.length + 4];
            System.arraycopy("SEAL".getBytes(), 0, sealed, 0, 4);
            for (int i = 0; i < content.length; i++) {
                sealed[sealed.length - 1 - i] = content[i];
            }
            written.put(file, sealed);
            Files.write(file, sealed);
        }

        @Override
        public boolean seals() {
            return true;
        }
    }

    @Test
    @DisplayName("a key Kubo keeps is sealed on the disk and opens in memory as the same key")
    void kept() throws Exception {
        KeyMaker.Pair pair = KeyMaker.make(KeyMaker.Type.ED25519, "olivier@srv");
        KeptKeys keys = new KeptKeys(folder.resolve("keys"), new TestSeal());

        Path file = keys.keep(pair, "olivier_srv");

        String onDisk = Files.readString(file, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertFalse(onDisk.contains("OPENSSH PRIVATE KEY"), "never in clear on the disk");
        char[] opened = keys.open(file);
        OpenSSHKeyV1KeyFile read = new OpenSSHKeyV1KeyFile();
        read.init(new CharArrayReader(opened));
        assertArrayEquals(pair.publicBlob(), blob(read.getPublic()));
        assertThrows(FileAlreadyExistsException.class, () -> keys.keep(pair, "olivier_srv"));
    }

    @Test
    @DisplayName("on a computer that cannot seal, Kubo keeps no key")
    void noSealNoKeeping() throws Exception {
        KeptKeys keys = new KeptKeys(folder.resolve("keys"), LocalSeal.PLAIN);
        assertFalse(keys.canSeal());
        assertThrows(IOException.class, () -> keys.keep(KeyMaker.make(KeyMaker.Type.ED25519, ""), "any"));
        assertFalse(Files.exists(folder.resolve("keys").resolve("any")));
    }
}
