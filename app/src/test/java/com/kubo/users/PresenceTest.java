package com.kubo.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.users.Login;
import com.kubo.model.users.Session;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

class PresenceTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:24:30Z");

    /** As a Debian 13 prints it, read as root through the session of deploy. */
    private static String output() {
        return "@@sessions\n"
                + "293\t281\t1798194259\talex\tpts/1,pts/2\ttop,-bash\t0\n"
                + "295\t283\t1798194261\tlea\tnotty\tsftp-server\t0\n"
                + "290\t280\t1798190000\tnell\tpts/0\t-bash\t0\n"
                + "367\t359\t1798194267\tdeploy\tnotty\tsh\t1\n"
                + "@@peers\n"
                + "0      0      172.17.0.2:22   203.0.113.42:51544 users:((\"sshd-session\",pid=293,fd=7),(\"sshd-session\",pid=281,fd=7))\n"
                + "0      0      [::ffff:172.17.0.2]:22   [::ffff:198.51.100.7]:40022 users:((\"sshd-session\",pid=283,fd=7))\n"
                + "@@console\nroot     tty1         2026-12-25 09:12\n"
                + "@@client\n192.0.2.9\n@@openssh\nOpenSSH_10.0p2 Debian-7, OpenSSL 3.5.1 1 Jul 2025\n@@journal\n";
    }

    @Test
    @DisplayName("who is there is read with where from, how, what runs, and the session of the reading is told apart")
    void whoIsThere() {
        List<Login> logins = List.of(
                new Login("alex", "203.0.113.42", Instant.ofEpochSecond(1798194258), true, "publickey", "SHA256:laptop", 281),
                new Login("nell", "192.0.2.80", Instant.ofEpochSecond(1798190000), true, "password", "", 0),
                new Login("lea", "198.51.100.7", Instant.ofEpochSecond(1798194260), false, "", "", 283));
        List<Session> all = Presence.parse(output(), logins, NOW, ZoneOffset.ofHours(1));

        assertEquals(List.of("lea", "alex", "nell", "root", "deploy"), all.stream().map(Session::user).toList(),
                "the latest first, and the one of the reading last");
        Session alex = all.get(1);
        assertEquals("203.0.113.42", alex.from());
        assertEquals("SHA256:laptop", alex.key());
        assertEquals(List.of("pts/1", "pts/2"), alex.terminals());
        assertEquals(List.of("top"), alex.runs(), "a shell that waits says nothing");
        Session lea = all.get(0);
        assertEquals("198.51.100.7", lea.from(), "an address of IPv4 written in IPv6 is the one of IPv4");
        assertEquals(List.of("sftp"), lea.runs());
        assertEquals("", lea.method(), "a refused attempt is not how it came in");
        assertEquals("192.0.2.80", all.get(2).from(), "without its process in the log, the one of the same second");
        assertTrue(all.get(3).console());
        assertEquals(Instant.parse("2026-12-25T08:12:00Z"), all.get(3).since());
        assertTrue(all.get(4).kubo());
        assertEquals("192.0.2.9", all.get(4).from(), "its own address is told to any account");
        assertEquals(1000, Presence.version(output()));
    }

    @Test
    void whatIsNotReadIsNotSaid() {
        List<Session> all = Presence.parse("@@sessions\n293\t281\t1798194259\talex\tpts/1\t\t0\nbroken\t\n@@peers\n@@console\n@@client\n\n"
                + "@@openssh\nsh: 1: ssh: not found\n", List.of(), NOW, ZoneOffset.UTC);

        assertEquals(1, all.size());
        assertEquals("", all.get(0).from());
        assertEquals("", all.get(0).method());
        assertEquals(0, Presence.version("@@openssh\nsh: 1: ssh: not found\n"));
    }

    @Test
    void aSessionIsOnlyEndedWhileItsProcessIsStillThatAccounts() {
        String command = Presence.end(new Session(293, "alex", "", null, "", "", List.of(), List.of(), false));

        assertTrue(command.contains("u='alex'") && command.contains("\"sshd: $u@\"*"), command);
        assertTrue(command.indexOf("case \"$t\"") < command.indexOf("kill \"$p\""), command);
        assertFalse(command.contains("kill -9"), command);
    }
}
