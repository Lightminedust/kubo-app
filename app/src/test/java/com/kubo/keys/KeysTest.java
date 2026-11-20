package com.kubo.keys;

import com.hierynomus.sshj.userauth.keyprovider.OpenSSHKeyV1KeyFile;
import com.kubo.model.users.AuthorizedKey;
import net.schmizz.sshj.common.Buffer;
import net.schmizz.sshj.userauth.password.PasswordUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeysTest {

    @TempDir
    Path folder;

    /** The public key as sshj reads it from the private file: what Kubo signs in with. */
    private static PublicKey loaded(Path file, String passphrase) throws Exception {
        OpenSSHKeyV1KeyFile key = new OpenSSHKeyV1KeyFile();
        key.init(file.toFile(), passphrase == null ? null : PasswordUtils.createOneOff(passphrase.toCharArray()));
        key.getPrivate();
        return key.getPublic();
    }

    private static byte[] blob(PublicKey key) {
        return new Buffer.PlainBuffer().putPublicKey(key).getCompactData();
    }

    @Test
    void anEd25519KeyLockedByItsPassphraseOpensWithItAndOnlyWithIt() throws Exception {
        Path file = folder.resolve("kubo_ed25519");
        KeyMaker.Made made = KeyMaker.generate(KeyMaker.Type.ED25519, "xana@laptop", "correct horse".toCharArray(), file);
        assertTrue(made.encrypted());
        String written = Files.readString(file);
        assertTrue(written.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----\n"));
        assertFalse(written.contains("xana@laptop"), "the comment is inside the encrypted part");
        String publicLine = Files.readString(file.resolveSibling("kubo_ed25519.pub")).strip();
        assertEquals(made.publicLine(), publicLine);
        assertTrue(publicLine.startsWith("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5") && publicLine.endsWith(" xana@laptop"));
        assertNull(AuthorizedKey.problem(publicLine));

        PublicKey key = loaded(file, "correct horse");
        assertArrayEquals(Base64.getDecoder().decode(publicLine.split(" ")[1]), blob(key));
        assertEquals(made.fingerprint(), AuthorizedKey.fingerprint(publicLine.split(" ")[1]));
        assertThrows(Exception.class, () -> loaded(file, "wrong"));
    }

    @Test
    void anRsaKeyWithoutPassphraseOpensAsItIs() throws Exception {
        Path file = folder.resolve("kubo_rsa");
        KeyMaker.Made made = KeyMaker.generate(KeyMaker.Type.RSA, "", new char[0], file);
        assertFalse(made.encrypted());
        PublicKey key = loaded(file, null);
        assertEquals("RSA", key.getAlgorithm());
        assertArrayEquals(Base64.getDecoder().decode(made.publicLine().split(" ")[1]), blob(key));
    }

    @Test
    void aKeyIsNeverWrittenOverAndANameIsChecked() throws Exception {
        Path file = folder.resolve("taken");
        Files.writeString(file, "something");
        assertThrows(FileAlreadyExistsException.class,
                () -> KeyMaker.generate(KeyMaker.Type.ED25519, "", new char[0], file));
        assertEquals("something", Files.readString(file));
        assertThrows(IllegalArgumentException.class,
                () -> KeyMaker.generate(KeyMaker.Type.ED25519, "", new char[0], folder.resolve("../escape key")));
        assertThrows(IllegalArgumentException.class,
                () -> KeyMaker.generate(KeyMaker.Type.ED25519, "$(id)", new char[0], folder.resolve("fine")));
    }

    @Test
    void theReaderFindsThePublicHalfWithoutThePassphrase() throws Exception {
        Path file = folder.resolve("id_test");
        KeyMaker.Made made = KeyMaker.generate(KeyMaker.Type.ED25519, "ci", "secret".toCharArray(), file);
        Files.delete(file.resolveSibling("id_test.pub"));
        KeyReader.Read read = KeyReader.read(file);
        assertEquals(made.fingerprint(), read.fingerprint(), "from the header of the private file alone");
        assertEquals("passphrase", read.protection());
        assertEquals(file.toString(), read.privateFile());

        Path pub = folder.resolve("colleague.pub");
        Files.writeString(pub, made.publicLine().replace(" ci", " someone@else") + "\n", StandardCharsets.UTF_8);
        KeyReader.Read publicOnly = KeyReader.read(pub);
        assertEquals("", publicOnly.privateFile());
        assertEquals("someone@else", publicOnly.name());

        Path notAKey = folder.resolve("notes.txt");
        Files.writeString(notAKey, "hello");
        assertThrows(java.io.IOException.class, () -> KeyReader.read(notAKey));
    }

    @Test
    void theRingKeepsPathsFingerprintsAndPlacesNeverASecret() throws Exception {
        Path ringFile = folder.resolve("keys.json");
        KeyRing ring = new KeyRing(ringFile, Clock.fixed(Instant.parse("2026-11-17T12:00:00Z"), ZoneOffset.UTC));
        Path file = folder.resolve("kubo_ed25519");
        KeyMaker.Made made = KeyMaker.generate(KeyMaker.Type.ED25519, "xana@laptop", "pass".toCharArray(), file);
        KeyRing.Entry entry = ring.add(made, "laptop");
        assertEquals("passphrase", entry.protection());
        ring.placed(made.fingerprint(), "xana", "203.0.113.10", 22);
        ring.placed(made.fingerprint(), "xana", "203.0.113.10", 22);
        ring.placed(made.fingerprint(), "deploy", "shop.example", 2222);
        KeyRing.Entry read = ring.byFile(file.toString());
        assertEquals(2, read.placements().size(), "once per account");
        assertEquals("deploy@shop.example:2222", read.placements().get(0).words());
        String json = Files.readString(ringFile);
        assertFalse(json.contains("PRIVATE KEY") || json.contains("pass\""), "no secret in the list");

        // The same key read again from its files is not added twice.
        assertEquals(entry.id(), ring.add(KeyReader.read(file)).id());
        assertEquals(1, ring.list().size());
        ring.forget(entry.id());
        assertTrue(ring.list().isEmpty());
        assertTrue(Files.exists(file), "forgetting leaves the files");
    }
}
