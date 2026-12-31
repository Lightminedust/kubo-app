package com.kubo.here.system;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The table of sockets of Windows, whatever the language of its titles. */
class NetstatTest {

    @Test
    void readsItInAnyLanguage() {
        assertEquals(List.of(new Hole(true, "LISTEN", "0.0.0.0", 445, "*", 0, 4),
                new Hole(true, "ESTAB", "192.168.1.20", 52011, "93.184.216.34", 443, 8800),
                new Hole(true, "LISTEN", "::1", 8080, "*", 0, 4120),
                new Hole(true, "TIME-WAIT", "127.0.0.1", 5000, "127.0.0.1", 52100, 0),
                new Hole(false, "UNCONN", "0.0.0.0", 5353, "*", 0, 2044)), Netstat.read("""

                Connexions actives

                  Proto  Adresse locale         Adresse distante       État            PID
                  TCP    0.0.0.0:445            0.0.0.0:0              LISTENING       4
                  TCP    192.168.1.20:52011     93.184.216.34:443      ESTABLISHED     8800
                  TCP    [::1]:8080             [::]:0                 ABHÖREN         4120
                  TCP    127.0.0.1:5000         127.0.0.1:52100        WARTEND         0
                  UDP    0.0.0.0:5353           *:*                                    2044
                """));
    }

    @Test
    void findsTheNetworkOfAnAddress() {
        assertEquals("192.168.1.0/24", Ip.network("192.168.1.20/24"));
        assertEquals("172.16.0.0/12", Ip.network("172.25.96.1/12"));
        assertEquals("10.0.0.4/32", Ip.network("10.0.0.4/32"));
    }
}
