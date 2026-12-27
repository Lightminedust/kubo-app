package com.kubo.privilege;

import com.kubo.command.OnlyReading;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What only reads the server as root: ended there at its limit, and short in the log sudo keeps. */
class RootReadingTest {

    private static final String LONG = "echo " + "word ".repeat(120);

    private static Privilege with(RootAccess access) {
        Privilege privilege = new Privilege(access);
        if (access.needsPassword()) {
            privilege.setPassword("hunter2".toCharArray());
        }
        return privilege;
    }

    private static Privilege.Command reading(RootAccess access, String command) {
        Privilege privilege = with(access);
        return OnlyReading.of(() -> privilege.asRoot(command));
    }

    @Test
    @DisplayName("a short reading is told as it is, and ends at the limit it is given")
    void shortOne() {
        Privilege.Command free = reading(RootAccess.SUDO_NOPASSWD, "ufw status");
        assertTrue(free.command().startsWith("sudo -n -- /bin/sh -c '"), free.command());
        assertTrue(free.command().contains("exec timeout -k 2 " + OnlyReading.SECONDS + " /bin/sh -c \"$1\""), free.command());
        assertTrue(free.command().endsWith("' kubo 'ufw status'"), free.command());
        assertNull(free.input());

        Privilege.Command asked = reading(RootAccess.SUDO_PASSWORD, "ufw status");
        assertTrue(asked.command().startsWith("sudo -S -p '' -- "), asked.command());
        assertEquals("hunter2\n", new String(asked.input(), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("a long script goes after a mark on standard input, where a password left unread is not run")
    void longOne() {
        Privilege.Command asked = reading(RootAccess.SUDO_PASSWORD, LONG);
        assertFalse(asked.command().contains("word"), asked.command());
        assertTrue(asked.command().length() < 300, "what sudo writes each time: " + asked.command().length());
        assertEquals("hunter2\n#kubo\n" + LONG, new String(asked.input(), StandardCharsets.UTF_8));

        assertEquals("#kubo\n" + LONG, new String(reading(RootAccess.SUDO_NOPASSWD, LONG).input(), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("what changes something stays told in full, however long it is")
    void aChange() {
        Privilege.Command change = with(RootAccess.SUDO_NOPASSWD).asRoot(LONG);
        assertEquals("sudo -n -- /bin/sh -c '" + LONG + "'", change.command());
        assertNull(change.input());
    }

    @Test
    @DisplayName("a reading fed on standard input still has its password read each time")
    void withData() {
        Privilege privilege = with(RootAccess.SUDO_PASSWORD);
        Privilege.Command fed = OnlyReading.of(() -> privilege.asRootReadingInput("sh -s"));
        assertTrue(fed.command().startsWith("sudo -k -S -p '' -- /bin/sh -c '"), fed.command());
        assertTrue(fed.command().endsWith("' kubo 'sh -s'"), fed.command());
        assertEquals("hunter2\n", new String(fed.input(), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("root itself needs none of it, and nobody else is let through")
    void theOthers() {
        assertEquals(LONG, reading(RootAccess.ROOT, LONG).command());
        assertNull(reading(RootAccess.ROOT, LONG).input());
        assertThrows(IllegalStateException.class, () -> reading(RootAccess.NONE, "ufw status"));
        assertThrows(IllegalStateException.class,
                () -> OnlyReading.of(() -> new Privilege(RootAccess.SUDO_PASSWORD).asRoot(LONG)), "no password yet");
    }
}
