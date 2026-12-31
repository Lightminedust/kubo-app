package com.kubo.connection;

import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.ssh.SshTarget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionStoreTest {

    private static final SshTarget VPS = SshTarget.parse("xana@203.0.113.42");
    private static final String KEY = "C:\\Users\\xana\\keys\\vps.ppk";

    /**
     * Reversible and visibly different from the secret, so the tests can check nothing is stored in clear.
     */
    private static final SessionStore.Protection FAKE = new SessionStore.Protection() {
        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String protect(char[] secret) {
            return "sealed:" + new StringBuilder(new String(secret)).reverse();
        }

        @Override
        public char[] unprotect(String sealed) {
            return new StringBuilder(sealed.substring("sealed:".length())).reverse().toString().toCharArray();
        }
    };

    @TempDir
    Path temp;

    private long now = 1_000;

    private SessionStore store() {
        return new SessionStore(temp.resolve("sessions.json"), FAKE, new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.ofEpochMilli(now);
            }
        });
    }

    /** A seal whose guard can be made to refuse, as Windows can. */
    private com.kubo.vault.DeviceSeal sealed(java.util.concurrent.atomic.AtomicBoolean refuses) {
        return new com.kubo.vault.DeviceSeal(temp.resolve("device.key"), new com.kubo.vault.DeviceSeal.Guard() {
            @Override
            public String wrap(char[] secret) {
                return "guarded:" + new String(secret);
            }

            @Override
            public char[] unwrap(String wrapped) throws IOException {
                if (refuses.get()) {
                    throw new IOException("Windows could not decrypt the secret");
                }
                return wrapped.substring("guarded:".length()).toCharArray();
            }
        }, List.of());
    }

    private SessionStore store(com.kubo.vault.LocalSeal seal) {
        return new SessionStore(temp.resolve("sessions.json"), FAKE, Clock.fixed(Instant.ofEpochMilli(now),
                ZoneOffset.UTC), seal);
    }

    @Test
    void sealedSavedServersSayNothingOnDiskAndReadBack() throws IOException {
        SessionStore store = store(sealed(new java.util.concurrent.atomic.AtomicBoolean()));

        store.remember(VPS, Auth.KEY, KEY, false, null);

        String onDisk = new String(Files.readAllBytes(temp.resolve("sessions.json")),
                java.nio.charset.StandardCharsets.ISO_8859_1);
        assertTrue(onDisk.startsWith("KUBOSEAL"));
        assertFalse(onDisk.contains("203.0.113.42"));
        assertFalse(onDisk.contains("vps.ppk"));
        assertEquals("203.0.113.42", store.list().getFirst().host());
        assertEquals("", store.problem());
    }

    @Test
    void manyServersInASealedListAreFoundAgainAsBefore() throws IOException {
        SessionStore store = store(sealed(new java.util.concurrent.atomic.AtomicBoolean()));
        SshTarget shop = SshTarget.parse("deploy@203.0.113.10:2222");
        SshTarget db = SshTarget.parse("root@198.51.100.7");

        store.remember(VPS, Auth.KEY, KEY, false, null);
        store.remember(shop, Auth.PASSWORD, null, true, "s3cret".toCharArray());
        store.remember(db, Auth.KEY, KEY, false, null);
        // The same server again is the same saved session, found in the sealed list and moved to the top.
        SavedSession again = store.remember(VPS, Auth.KEY, KEY, false, null);

        List<SavedSession> sessions = store(sealed(new java.util.concurrent.atomic.AtomicBoolean())).list();
        assertEquals(3, sessions.size());
        assertEquals(again.id(), sessions.getFirst().id());
        assertEquals("203.0.113.10", sessions.stream().filter(s -> s.port() == 2222).findFirst().orElseThrow()
                .host());
        assertArrayEquals("s3cret".toCharArray(), store.secret(sessions.stream()
                .filter(SavedSession::remembersSecret).findFirst().orElseThrow()));
    }

    @Test
    void whenWindowsKeepsTheKeyTheListIsLeftExactlyAsItIs() throws IOException {
        java.util.concurrent.atomic.AtomicBoolean refuses = new java.util.concurrent.atomic.AtomicBoolean();
        store(sealed(refuses)).remember(VPS, Auth.KEY, KEY, false, null);
        byte[] before = Files.readAllBytes(temp.resolve("sessions.json"));
        refuses.set(true);
        SessionStore store = store(sealed(refuses));

        assertTrue(store.list().isEmpty());
        assertFalse(store.problem().isEmpty(), "the screen says why it is empty");
        assertThrows(IOException.class, () -> store.remember(SshTarget.parse("root@198.51.100.7"), Auth.PASSWORD,
                null, false, null), "a save would write one server over all the others");
        assertThrows(IOException.class, () -> store.delete("anything"));
        assertArrayEquals(before, Files.readAllBytes(temp.resolve("sessions.json")));
        assertFalse(Files.exists(temp.resolve("sessions.json.broken")), "not set aside: it is not broken");
    }

    @Test
    void keySessionRemembersThePathButNotThePassphraseByDefault() throws IOException {
        SavedSession saved = store().remember(VPS, Auth.KEY, KEY, false, "hunter2".toCharArray());

        assertEquals(KEY, saved.keyFile());
        assertFalse(saved.remembersSecret());
        String json = Files.readString(temp.resolve("sessions.json"));
        assertTrue(json.contains("vps.ppk"));
        assertFalse(json.contains("hunter2"));
        assertFalse(json.contains("2retnuh"));
    }

    @Test
    void secretIsKeptOnlyProtectedAndOnlyWhenAsked() throws IOException {
        SessionStore store = store();
        SavedSession saved = store.remember(VPS, Auth.PASSWORD, null, true, "hunter2".toCharArray());

        String json = Files.readString(temp.resolve("sessions.json"));
        assertFalse(json.contains("hunter2"));
        assertTrue(saved.remembersSecret());
        assertArrayEquals("hunter2".toCharArray(), store.secret(store.list().get(0)));
    }

    @Test
    void connectingAgainUpdatesTheSameEntry() throws IOException {
        SessionStore store = store();
        SavedSession first = store.remember(VPS, Auth.KEY, KEY, false, null);
        now = 5_000;
        SavedSession second = store.remember(VPS, Auth.KEY, KEY, false, null);

        assertEquals(1, store.list().size());
        assertEquals(first.id(), second.id());
        assertEquals(5_000, store.list().get(0).lastUsedMillis());
    }

    @Test
    void differentKeyOrMethodIsAnotherSession() throws IOException {
        SessionStore store = store();
        store.remember(VPS, Auth.KEY, KEY, false, null);
        store.remember(VPS, Auth.KEY, "C:\\other.ppk", false, null);
        store.remember(VPS, Auth.PASSWORD, null, false, null);

        assertEquals(3, store.list().size());
    }

    @Test
    void mostRecentComesFirst() throws IOException {
        SessionStore store = store();
        store.remember(VPS, Auth.KEY, KEY, false, null);
        now = 9_000;
        store.remember(SshTarget.parse("deploy@203.0.113.10:2222"), Auth.PASSWORD, null, false, null);

        List<SavedSession> sessions = store.list();
        assertEquals("deploy", sessions.get(0).username());
        assertEquals(2222, sessions.get(0).port());
    }

    @Test
    void keepingTheRememberedSecretNeedsNoRetyping() throws IOException {
        SessionStore store = store();
        store.remember(VPS, Auth.PASSWORD, null, true, "hunter2".toCharArray());
        store.remember(VPS, Auth.PASSWORD, null, true, null);

        assertArrayEquals("hunter2".toCharArray(), store.secret(store.list().get(0)));
    }

    @Test
    void notAskingAnymoreErasesTheSecret() throws IOException {
        SessionStore store = store();
        store.remember(VPS, Auth.PASSWORD, null, true, "hunter2".toCharArray());
        store.remember(VPS, Auth.PASSWORD, null, false, null);

        assertFalse(store.list().get(0).remembersSecret());
        assertThrows(IOException.class, () -> store.secret(store.list().get(0)));
    }

    @Test
    void secretCanBeForgottenAndSessionDeleted() throws IOException {
        SessionStore store = store();
        SavedSession saved = store.remember(VPS, Auth.PASSWORD, null, true, "hunter2".toCharArray());

        store.forgetSecret(saved.id());
        assertFalse(store.list().get(0).remembersSecret());
        store.delete(saved.id());
        assertTrue(store.list().isEmpty());
    }

    @Test
    void brokenFileIsSetAsideNotOverwritten() throws IOException {
        Files.writeString(temp.resolve("sessions.json"), "{ not json");

        assertTrue(store().list().isEmpty());
        assertTrue(Files.exists(temp.resolve("sessions.json.broken")));
    }

    @Test
    void aKeyThatMovedIsFoundAgainWithItsPassphrase() throws IOException {
        SessionStore store = store();
        SavedSession saved = store.remember(VPS, Auth.KEY, KEY, true, "phrase".toCharArray());

        store.relocateKey(saved.id(), "D:\\keys\\vps.ppk");

        SavedSession moved = store.list().get(0);
        assertEquals(saved.id(), moved.id());
        assertEquals("D:\\keys\\vps.ppk", moved.keyFile());
        assertArrayEquals("phrase".toCharArray(), store.secret(moved));
        assertThrows(IllegalArgumentException.class, () -> store.relocateKey(saved.id(), " "));
    }

    @Test
    void whatWakesAServerStaysWithIt() throws IOException {
        SessionStore store = store();
        SavedSession saved = store.remember(VPS, Auth.PASSWORD, null, false, null);
        assertEquals("", saved.card());

        store.wakes(VPS.host(), VPS.port(), "b8:27:eb:01:0a:ff 192.168.1.20");
        store.remember(VPS, Auth.PASSWORD, null, false, null);
        store.called(VPS.host(), VPS.port(), "nas");
        assertEquals("b8:27:eb:01:0a:ff 192.168.1.20", store().list().get(0).card());
        assertEquals("nas", store().list().get(0).name());
        // The card was changed, or the machine no longer wakes.
        store.wakes(VPS.host(), VPS.port(), "");
        assertEquals("", store().list().get(0).card());
    }

    @Test
    void keySessionWithoutKeyIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> new SavedSession("id", "xana", "host", 22, Auth.KEY, "", "", 0));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void windowsProtectsAndRestoresASecret() throws IOException {
        WindowsSecrets secrets = new WindowsSecrets();

        String sealed = secrets.protect("pässwörd €".toCharArray());

        assertNotEquals("pässwörd €", sealed);
        assertArrayEquals("pässwörd €".toCharArray(), secrets.unprotect(sealed));
    }

    @Test
    void whatAServerCallsItselfIsKeptForEveryAccountThere() throws IOException {
        SessionStore store = store();
        store.remember(VPS, Auth.KEY, KEY, true, "secret".toCharArray());
        store.remember(SshTarget.parse("root@203.0.113.42"), Auth.PASSWORD, null, false, null);
        store.remember(SshTarget.parse("deploy@203.0.113.9"), Auth.PASSWORD, null, false, null);

        store.called("203.0.113.42", 22, "web-01");
        store.called("203.0.113.42", 22, " ");

        assertEquals(List.of("203.0.113.9", "web-01", "web-01"), store.list().stream().map(SavedSession::title)
                .sorted().toList());
        // Connecting again keeps the name and the secret.
        store.remember(VPS, Auth.KEY, KEY, true, null);
        assertEquals("web-01", store.list().get(0).name());
        assertArrayEquals("secret".toCharArray(), store.secret(store.list().get(0)));
    }

    @Test
    void serversReadElsewhereComeAllAtOnceAfterThoseThatWereUsed() throws Exception {
        SessionStore store = store();
        SavedSession used = store.remember(VPS, Auth.KEY, KEY, true, "secret".toCharArray());
        store.bring(java.util.List.of(new SavedSession("a", "deploy", "10.0.0.1", 22, Auth.PASSWORD, "", "", 0, "", "", "", "web"),
                used.moved(SshTarget.parse("deploy@203.0.113.50"), "lea@gate", "shop"),
                new SavedSession("b", "deploy", "10.0.0.2", 22, Auth.AGENT, "", "", 0, "", "", "", "cache")));
        assertEquals(java.util.List.of("shop", "web", "cache"), store.list().stream().map(SavedSession::title).toList(), "in the order of the file");
        assertEquals(used.id(), store.list().get(0).id());
        assertArrayEquals("secret".toCharArray(), store.secret(store.list().get(0)));
        store.called("10.0.0.1", 22, "srv-83a1");
        SavedSession web = store.list().get(1);
        assertEquals("web", web.title(), "its owner's name for it comes before its own");
        assertEquals("srv-83a1", web.name());
        store.remember(web.target(), Auth.PASSWORD, null, false, null);
        assertEquals("web", store.list().get(0).title(), "and it stays once it is used");
    }
}
