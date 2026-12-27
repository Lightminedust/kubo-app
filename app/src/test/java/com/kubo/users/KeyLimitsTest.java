package com.kubo.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.KeyLimits.Opens;
import com.kubo.model.users.Power;
import com.kubo.model.users.Reach;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.Standing;
import com.kubo.model.users.Trouble;
import com.kubo.model.users.UsersReport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

class KeyLimitsTest {

    static AuthorizedKey key(String options, String name) {
        return new AuthorizedKey(0, options, "ssh-ed25519", "AAAA", name, "SHA256:" + name);
    }

    private static KeyLimits read(String options) {
        return KeyLimits.of(key(options, "laptop"));
    }

    @Test
    @DisplayName("each limit is written as sshd reads it, and read back as it was asked")
    void writtenAndReadBack() {
        LocalDateTime end = LocalDateTime.of(2027, 1, 8, 18, 30);
        List<KeyLimits> asked = List.of(
                new KeyLimits(Opens.FILES, "", "", "203.0.113.7", end, List.of()),
                new KeyLimits(Opens.COMMAND, "/opt/shop/deploy.sh \"main\"", "", "", null, List.of()),
                new KeyLimits(Opens.PORT, "", "localhost:5432,db.internal:6379", "", end, List.of()),
                new KeyLimits(Opens.ALL, "", "", "203.0.113.0/24,!203.0.113.9", null, List.of("no-agent-forwarding")));
        for (KeyLimits one : asked) {
            assertNull(one.problem());
            assertEquals(one, read(one.options()), one.options());
        }
        assertEquals("restrict,command=\"internal-sftp\",from=\"203.0.113.7\",expiry-time=\"202701081830\"", asked.get(0).options());
        assertTrue(asked.get(2).options().contains("permitopen=\"127.0.0.1:5432\""), "sshd compares the words: under both its names");
        assertEquals("", KeyLimits.NONE.options());
        assertEquals(KeyLimits.NONE, read(""));
    }

    @Test
    void whatElseIsWrittenBeforeAKeyIsKept() {
        KeyLimits held = read("command=\"/bin/backup\",no-pty,environment=\"LANG=C\"");

        assertEquals(Opens.COMMAND, held.opens());
        assertTrue(held.options().contains("environment=\"LANG=C\"") && held.options().contains("no-pty"), held.options());
        assertTrue(held.options().contains("port-forwarding"), "written without restrict, it opened tunnels: it still does");
        assertEquals("expiry-time=\"soon\"", read("expiry-time=\"soon\"").options(), "an end that cannot be read is not lost");
    }

    @Test
    void aLineSshdCouldNotReadIsNeverWritten() {
        assertNotNull(new KeyLimits(Opens.COMMAND, "a\nb", "", "", null, List.of()).problem());
        assertNotNull(new KeyLimits(Opens.COMMAND, " ", "", "", null, List.of()).problem());
        assertNotNull(new KeyLimits(Opens.PORT, "", "5432", "", null, List.of()).problem());
        assertNotNull(new KeyLimits(Opens.PORT, "", "localhost:70000", "", null, List.of()).problem());
        assertNotNull(new KeyLimits(Opens.ALL, "", "", "203.0.113.7\" command=\"x", null, List.of()).problem());
    }

    private static UsersReport report(Standing alex, AuthorizedKey... keys) {
        Account account = new Account("alex", 1000, "/home/alex", "/bin/bash", true, false, Account.Password.LOCKED, List.of(keys), true,
                "");
        return new UsersReport(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.ofHours(9), "deploy", null, List.of(account),
                new SshdSettings(true, "22", "prohibit-password", true, true, false, true, "", false, true), List.of(), List.of(), true, "sudo",
                List.of(), true, "sshd's log", List.of(), List.of(), Map.of("alex", alex));
    }

    @Test
    @DisplayName("a key past its end lets nobody in, and one held to files gives nothing of what the account may do")
    void aHeldKeyIsNotTheAccount() {
        Standing free = new Standing(Standing.Expiry.NEVER, null, Standing.Sudo.FREE_ALL, List.of("ALL"));
        UsersReport whole = report(free, key("", "laptop"));
        UsersReport files = report(free, key("restrict,command=\"internal-sftp\"", "laptop"));
        // 19:30 there: the end is read by the clock of the server.
        UsersReport over = report(free, key("expiry-time=\"202612251900\"", "laptop"));
        UsersReport notYet = report(free, key("expiry-time=\"202612251901\"", "laptop"));

        assertEquals(Reach.Verdict.KEY_IS_ROOT, Reach.of(whole, whole.account("alex")).verdict());
        assertEquals(Power.ROOT, Power.of(whole, whole.account("alex")));
        assertEquals(List.of(Trouble.KEY_IS_ROOT), Trouble.of(whole, whole.account("alex")));
        assertEquals(Reach.Verdict.HELD, Reach.of(files, files.account("alex")).verdict());
        assertEquals(Power.OWN, Power.of(files, files.account("alex")));
        assertTrue(Trouble.of(files, files.account("alex")).isEmpty());
        assertEquals(Reach.Stop.OVER, Reach.of(over, over.account("alex")).ways().get(0).stop());
        assertEquals(Power.SHUT, Power.of(over, over.account("alex")));
        assertEquals(Reach.Stop.NONE, Reach.of(notYet, notYet.account("alex")).ways().get(0).stop());
        assertFalse(files.account("alex").keys().get(0).line(KeyLimits.NONE).startsWith("restrict"));
    }

    @Test
    void theServersKeysAreSaidAsSshSaysThem() {
        assertEquals(List.of("SHA256:abc/D+e (ED25519)", "SHA256:fgh (RSA)"), UserCommands.hostPrints("""
                256 SHA256:abc/D+e root@shop-1 (ED25519)
                /etc/ssh/ssh_host_ecdsa_key.pub is not a public key file.
                3072 SHA256:fgh made by hand (2026) (RSA)
                """));
        assertEquals(List.of(), UserCommands.hostPrints(""));
    }
}
