package com.kubo.wiring;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The addresses of networks: which are free, which one holds which. */
class RangesTest {

    @Test
    void knowsWhatHoldsWhat() {
        assertTrue(Ranges.holds("10.0.0.0/8", "10.201.4.9"));
        assertTrue(Ranges.holds("172.16.0.0/12", "172.20.0.0/16"));
        assertFalse(Ranges.holds("172.20.0.0/16", "172.16.0.0/12"), "the smaller one does not hold the wider one");
        assertTrue(Ranges.holds("0.0.0.0/0", "203.0.113.7"));
        assertFalse(Ranges.holds("192.168.1.0/24", "192.168.2.1"));
        assertFalse(Ranges.holds("Anywhere", "192.168.2.1"));
        assertFalse(Ranges.holds("192.168.1.0/24", "::1"));
    }

    @Test
    void twoThatShareAnAddressOverlapWhicheverIsWider() {
        assertTrue(Ranges.overlap("10.0.0.0/8", "10.201.0.0/24"));
        assertTrue(Ranges.overlap("10.201.0.0/24", "10.0.0.0/8"));
        assertFalse(Ranges.overlap("10.201.0.0/24", "10.201.1.0/24"));
        assertFalse(Ranges.overlap("fd00::/64", "10.0.0.0/8"));
    }

    @Test
    void theFirstFreeOneIsGiven() {
        assertEquals("10.201.0.0/24", Ranges.free(List.of("172.17.0.0/16")));
        assertEquals("10.201.2.0/24", Ranges.free(List.of("10.201.0.0/24", "10.201.1.0/24")));
        assertEquals("10.202.0.0/24", Ranges.free(List.of("10.201.0.0/16")));
        assertEquals("", Ranges.free(List.of("10.0.0.0/8")), "a server whose own network takes all of them");
        List<String> all = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            all.add(Ranges.free(all));
        }
        assertEquals(300, all.stream().distinct().count());
    }

    @Test
    void readsWhatSomebodyTypes() {
        assertEquals("192.168.1.0/24", Ranges.of("192.168.1.10/24"));
        assertEquals("192.168.1.1", Ranges.gate("192.168.1.0/24"));
        assertTrue(Ranges.ok("192.168.1.4"));
        assertTrue(Ranges.ok("10.8.0.0/24"));
        for (String wrong : List.of("", "10.8.0", "10.8.0.256", "10.8.0.0/33", "10.8.0.0/x", "wg0", "10.8.0.0.0")) {
            assertFalse(Ranges.ok(wrong), wrong);
        }
    }
}
