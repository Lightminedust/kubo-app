package com.kubo.vault;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeviceSealTest {

    @TempDir
    Path home;

    /** Stands in for DPAPI: reversible, and can be made to refuse, as Windows can. */
    static final class FakeGuard implements DeviceSeal.Guard {
        final AtomicBoolean refuses = new AtomicBoolean();
        final AtomicInteger asked = new AtomicInteger();

        @Override
        public String wrap(char[] secret) {
            return "guarded:" + new StringBuilder(new String(secret)).reverse();
        }

        @Override
        public char[] unwrap(String wrapped) throws IOException {
            asked.incrementAndGet();
            if (refuses.get()) {
                throw new IOException("Windows could not decrypt the secret");
            }
            return new StringBuilder(wrapped.substring("guarded:".length())).reverse().toString().toCharArray();
        }
    }

    private DeviceSeal seal(FakeGuard guard, Path... sealOnStart) {
        return new DeviceSeal(home.resolve("device.key"), guard, List.of(sealOnStart));
    }

    private static boolean sealedOnDisk(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).startsWith("KUBOSEAL");
    }

    @Test
    void theKeyIsKeptOnlyAsTheGuardSealedItAndFilesReadBack() throws IOException {
        FakeGuard guard = new FakeGuard();
        DeviceSeal seal = seal(guard);
        Path file = home.resolve("sessions.json");

        seal.write(file, "{\"host\": \"173.212.254.237\"}".getBytes(StandardCharsets.UTF_8));

        assertTrue(Files.readString(home.resolve("device.key")).startsWith("guarded:"));
        assertTrue(sealedOnDisk(file));
        assertFalse(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains("173.212"));
        assertEquals("{\"host\": \"173.212.254.237\"}", new String(seal.read(file), StandardCharsets.UTF_8));
        assertNull(seal.read(home.resolve("missing.json")));
    }

    @Test
    void theNextStartOpensWhatThisOneSealed() throws IOException {
        Path file = home.resolve("keys.json");
        seal(new FakeGuard()).write(file, "keys".getBytes(StandardCharsets.UTF_8));

        FakeGuard again = new FakeGuard();
        assertArrayEquals("keys".getBytes(StandardCharsets.UTF_8), seal(again).read(file));
        assertEquals(1, again.asked.get(), "Windows is asked once, the key then stays in memory");
    }

    @Test
    void filesStillInClearAreSealedOnStartAndReadTheSame() throws Exception {
        Path sessions = Files.writeString(home.resolve("sessions.json"), "{\"sessions\": []}");
        Path knownHosts = Files.writeString(home.resolve("known_hosts"), "203.0.113.42 ssh-ed25519 AAAA\n");
        DeviceSeal seal = seal(new FakeGuard(), sessions, knownHosts, home.resolve("keys.json"));
        CountDownLatch ready = new CountDownLatch(1);

        seal.whenReady(ready::countDown);

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        assertTrue(seal.ready());
        assertTrue(sealedOnDisk(sessions));
        assertTrue(sealedOnDisk(knownHosts));
        assertFalse(Files.exists(home.resolve("keys.json")), "a file that was not there is not made");
        assertEquals("203.0.113.42 ssh-ed25519 AAAA\n", new String(seal.read(knownHosts), StandardCharsets.UTF_8));
    }

    @Test
    void whenWindowsDoesNotGiveTheKeyBackNothingIsTouched() throws IOException {
        Path file = home.resolve("sessions.json");
        seal(new FakeGuard()).write(file, "kept".getBytes(StandardCharsets.UTF_8));
        byte[] before = Files.readAllBytes(file);
        Path clear = Files.writeString(home.resolve("known_hosts"), "still clear\n");
        FakeGuard refusing = new FakeGuard();
        refusing.refuses.set(true);
        DeviceSeal seal = seal(refusing, clear);

        assertThrows(LocalSeal.Unavailable.class, () -> seal.read(file));
        assertThrows(LocalSeal.Unavailable.class, () -> seal.write(file, "over".getBytes(StandardCharsets.UTF_8)));
        assertArrayEquals(before, Files.readAllBytes(file));
        assertEquals("still clear\n", new String(seal.read(clear), StandardCharsets.UTF_8),
                "a file not sealed yet still reads");

        refusing.refuses.set(false);
        assertArrayEquals("kept".getBytes(StandardCharsets.UTF_8), seal.read(file), "the next try opens it");
    }

    @Test
    void aFileSealedWithAKeyThatIsGoneDoesNotOpen() throws IOException {
        Path file = home.resolve("sessions.json");
        seal(new FakeGuard()).write(file, "kept".getBytes(StandardCharsets.UTF_8));
        Files.delete(home.resolve("device.key"));

        IOException refused = assertThrows(IOException.class, () -> seal(new FakeGuard()).read(file));
        assertFalse(refused instanceof LocalSeal.Unavailable, "gone for good, not unavailable for now");
    }
}
