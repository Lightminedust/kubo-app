package com.kubo.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;

class RoadTest {

    private static InetAddress at(String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (UnknownHostException wrong) {
            throw new IllegalArgumentException(wrong);
        }
    }

    private static Road.Card card(String name, String words, String own, int prefix) {
        return new Road.Card(name, words, List.of(new Road.Seat(at(own), prefix)));
    }

    private static Road road(String to, Road.Card card, boolean out) {
        return Road.of(at(to), card.seats().get(0).own(), card, out);
    }

    private static final Road.Card WIFI = card("wlan0", "Realtek WiFi 6 PCIe Adapter", "192.168.1.30", 24);

    @AfterEach
    void asItIs() {
        Road.pretend(Map.of());
    }

    @Test
    void aNeighbourIsReachedByTheNetworkOfTheHouse() {
        assertEquals(new Road(Road.Kind.HOUSE, "192.168.1.0/24", "", "192.168.1.30", "192.168.1.20"),
                road("192.168.1.20", WIFI, true));
        Road.Card wide = card("eth0", "Intel Ethernet", "10.4.37.9", 20);
        assertEquals("10.4.32.0/20", road("10.4.40.1", wide, true).net());
    }

    @Test
    void aPublicAddressIsReachedByTheInternetAndAPrivateOneOutOfHereIsElsewhere() {
        assertEquals(Road.Kind.INTERNET, road("203.0.113.10", WIFI, true).kind());
        assertEquals(new Road(Road.Kind.ELSEWHERE, "", "", "192.168.1.30", "192.168.50.3"),
                road("192.168.50.3", WIFI, true));
        assertEquals(Road.Kind.ELSEWHERE, road("172.31.9.9", WIFI, true).kind());
        assertEquals(Road.Kind.INTERNET, road("172.32.0.1", WIFI, true).kind());
        assertEquals(Road.Kind.ELSEWHERE, road("100.101.7.4", WIFI, true).kind(),
                "nothing says it is a private network this computer is on");
        assertEquals(Road.Kind.INTERNET, road("100.128.0.1", WIFI, true).kind());
    }

    @Test
    void aPrivateNetworkIsCalledByWhatMakesIt() {
        Road.Card tailscale = card("tun3", "Tailscale Tunnel", "100.101.7.9", 32);
        assertEquals(new Road(Road.Kind.MEMBERS, "", "tailscale", "100.101.7.9", "100.101.7.4"),
                road("100.101.7.4", tailscale, false));
        Road.Card wireguard = card("wg0", "WireGuard Tunnel", "10.8.0.2", 24);
        assertEquals(new Road(Road.Kind.MEMBERS, "10.8.0.0/24", "wireguard", "10.8.0.2", "10.8.0.1"),
                road("10.8.0.1", wireguard, false));
        assertEquals(Road.Kind.MEMBERS, road("192.168.1.20", wireguard, false).kind(), "a house reached from outside");
        assertEquals(Road.Kind.INTERNET, road("203.0.113.10", wireguard, true).kind(), "everything goes through it");
        assertEquals("tailscale", Road.member(card("utun4", "utun4", "100.99.1.1", 32), at("100.99.1.1")));
        assertEquals("netbird", Road.member(card("wt0", "wt0", "100.99.1.1", 16), at("100.99.1.1")));
        assertEquals("zerotier", Road.member(card("ztks54qvbn", "ztks54qvbn", "10.147.20.5", 24), null));
        assertEquals("", Road.member(WIFI, at("192.168.1.30")));
    }

    @Test
    void theMachinesOfThisComputerAreInsideIt() {
        Road.Card hyperV = card("ethernet_32775", "Hyper-V Virtual Ethernet Adapter", "172.21.208.1", 20);
        assertEquals(new Road(Road.Kind.INSIDE, "172.21.208.0/20", "", "172.21.208.1", "172.21.209.7"),
                road("172.21.209.7", hyperV, false));
        assertEquals(Road.Kind.HOUSE, road("172.21.209.7", hyperV, true).kind(),
                "a switch laid over the real card leads to the house");
        assertEquals(Road.Kind.INSIDE, road("192.168.122.10", card("virbr0", "virbr0", "192.168.122.1", 24), false)
                .kind());
        assertEquals(Road.Kind.INSIDE, Road.to("127.0.0.1").kind());
        assertEquals(Road.Kind.INSIDE, road("192.168.1.30", WIFI, true).kind(), "its own address");
    }

    @Test
    void anAddressOfTheNewKindIsReadToo() {
        Road.Card house = card("eth0", "Intel Ethernet", "2001:db8:1:2::30", 64);
        assertEquals(Road.Kind.HOUSE, road("2001:db8:1:2::20", house, true).kind());
        assertEquals(Road.Kind.INTERNET, road("2606:4700::1111", house, true).kind());
        assertEquals(Road.Kind.ELSEWHERE, road("fd12:3456::1", house, true).kind());
    }

    @Test
    void aNameThatLeadsNowhereHasNoRoad() {
        assertEquals(Road.UNKNOWN, Road.to("no-such-host.invalid"));
        Road said = new Road(Road.Kind.INTERNET, "", "", "", "203.0.113.10");
        Road.pretend(Map.of("no-such-host.invalid", said));
        assertEquals(said, Road.to("no-such-host.invalid"));
        assertNotEquals("", Road.seats());
    }
}
