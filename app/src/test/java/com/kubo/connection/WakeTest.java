package com.kubo.connection;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.Arrays;

class WakeTest {

    @Test
    void onlyACardThatWakesItsMachineIsKept() {
        assertEquals("b8:27:eb:01:0a:ff 192.168.1.20", Wake.read("B8:27:EB:01:0A:FF 192.168.1.20 enabled\n"));
        // Turned off, a virtual machine that has no such thing, an account with no shell.
        assertEquals("", Wake.read("b8:27:eb:01:0a:ff 192.168.1.20 disabled"));
        assertEquals("", Wake.read("52:54:00:85:5e:54 10.97.0.69 "));
        assertEquals("", Wake.read("This account is currently not available."));
        assertEquals("", Wake.read(null));
    }

    @Test
    void theCallAsNetworkCardsReadIt() {
        byte[] packet = Wake.packet("b8:27:eb:01:0a:ff");
        assertEquals(102, packet.length);
        assertArrayEquals(new byte[]{-1, -1, -1, -1, -1, -1}, Arrays.copyOf(packet, 6));
        for (int turn = 0; turn < 16; turn++) {
            assertArrayEquals(new byte[]{(byte) 0xb8, 0x27, (byte) 0xeb, 1, 10, (byte) 0xff},
                    Arrays.copyOfRange(packet, 6 + turn * 6, 12 + turn * 6));
        }
    }

    /** Whatever goes wrong, who waits is told once and at once: a page would otherwise wait for ever. */
    @Test
    void aCallThatCannotLeaveIsSaidAtOnce() throws Exception {
        // On no network of this computer, then two cards nobody can read.
        for (String card : java.util.List.of("b8:27:eb:01:0a:ff 192.0.2.7", "not a card", "zz:zz:zz:zz:zz:zz 127.0.0.1")) {
            java.util.concurrent.BlockingQueue<Wake.Silence> told = new java.util.concurrent.LinkedBlockingQueue<>();
            SavedSession asleep = new SavedSession("id", "me", "192.0.2.7", 22, SavedSession.Auth.PASSWORD, "", "", 0,
                    "", "", card);
            Wake.up(asleep, () -> true, () -> { }, told::add);
            assertEquals(Wake.Silence.NOT_CALLED, told.poll(5, java.util.concurrent.TimeUnit.SECONDS), card);
            assertNull(told.poll(50, java.util.concurrent.TimeUnit.MILLISECONDS), "told once");
        }
    }

    @Test
    void theSameNetworkOrNot() throws Exception {
        Wake.Net home = new Wake.Net(InetAddress.getByName("192.168.1.42"), 24, InetAddress.getByName("192.168.1.255"));
        assertTrue(home.holds(Wake.bytes("192.168.1.20")));
        assertFalse(home.holds(Wake.bytes("192.168.2.20")));
        Wake.Net wide = new Wake.Net(InetAddress.getByName("10.0.4.1"), 22, InetAddress.getByName("10.0.7.255"));
        assertTrue(wide.holds(Wake.bytes("10.0.7.9")));
        assertFalse(wide.holds(Wake.bytes("10.0.8.9")));
        assertNull(Wake.bytes("nas.local"));
        assertNull(Wake.bytes("1.2.3.999"));
    }
}
