package com.kubo.network;

import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.network.ListeningSocket;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrustedPortsTest {

    private static final String STATUS = """
            Default: deny (incoming), allow (outgoing), disabled (routed)
            Status: active

                 To                         Action      From
                 --                         ------      ----
            [ 1] 22/tcp                     ALLOW IN    Anywhere
            [ 2] 5432/tcp                   ALLOW IN    203.0.113.5                # kubo until 1794950000
            [ 3] 5432/tcp                   ALLOW IN    10.0.0.0/8
            [ 4] 6379/tcp                   DENY IN     Anywhere
            [ 5] 22/tcp (v6)                ALLOW IN    Anywhere (v6)
            """;

    @Test
    void aPortLetInForNamedAddressesOnlyIsTrustedNotOpen() {
        Firewall firewall = FirewallCommands.parseUfw(STATUS);
        List<FirewallRule> trusted = firewall.trusted(5432);
        assertEquals(List.of("203.0.113.5", "10.0.0.0/8"), trusted.stream().map(FirewallRule::source).toList());
        assertEquals(Instant.ofEpochSecond(1794950000L), trusted.get(0).expiresAt(), "kubo's comment");
        assertNull(trusted.get(1).expiresAt(), "a rule that stays");
        assertTrue(firewall.trusted(22).isEmpty(), "open to anywhere is not trusted");

        assertEquals(Endpoint.Reach.TRUSTED, Endpoint.reachOf(socket(5432), firewall));
        assertEquals(Endpoint.Reach.OPEN, Endpoint.reachOf(socket(22), firewall));
        assertEquals(Endpoint.Reach.SHIELDED, Endpoint.reachOf(socket(6379), firewall));

        assertEquals(List.of(2), firewall.expired(Instant.ofEpochSecond(1794950001L)).stream()
                .map(FirewallRule::index).toList());
        assertTrue(firewall.expired(Instant.ofEpochSecond(1794949999L)).isEmpty());
    }

    @Test
    void aPortOpenedForATimeCarriesItsEndAndSystemdsTimerToCloseIt() {
        String timed = NetworkCommands.ufwOpen(List.of("203.0.113.5", "203.0.113.6"), 5432, ListeningPort.Protocol.TCP, 1794950000L,
                1794942800L);
        assertEquals("ufw allow from '203.0.113.5' to any port 5432 proto tcp comment 'kubo until 1794950000' && "
                + "ufw allow from '203.0.113.6' to any port 5432 proto tcp comment 'kubo until 1794950000'; s=$?; "
                + "command -v systemd-run >/dev/null 2>&1 && systemd-run --quiet --collect --unit "
                + "'kubo-close-5432-tcp-1794950000' --on-active=7200s /bin/sh -c " + com.kubo.files.ShellQuote.quote(NetworkCommands.CLOSE)
                + " 1794950000 >/dev/null 2>&1 || echo '@@no-timer'; [ $s -eq 0 ]", timed, "one timer for all: two at once undo each other");
        assertEquals("ufw allow 8080/tcp", NetworkCommands.ufwOpen(List.of(), 8080, ListeningPort.Protocol.TCP, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> NetworkCommands.ufwOpen(List.of("1.2.3.4; reboot"), 80,
                ListeningPort.Protocol.TCP, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> NetworkCommands.ufwOpen(List.of("1.2.3.4"), 80,
                ListeningPort.Protocol.TCP, 100, 200), "an end already past");
    }

    private static ListeningSocket socket(int port) {
        return new ListeningSocket(new ListeningPort(ListeningPort.Protocol.TCP, "0.0.0.0", port, "postgres"), 1200);
    }
}
