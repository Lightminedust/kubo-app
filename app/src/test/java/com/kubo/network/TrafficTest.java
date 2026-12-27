package com.kubo.network;

import com.kubo.model.network.Conversation;
import com.kubo.model.network.Naming.Place;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner.Kind;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Traffic;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrafficTest {

    private static final Program NGINX = new Program(Kind.SYSTEM, "nginx", 0);
    private static final Program SSHD = new Program(Kind.SYSTEM, "sshd", 0);
    private static final Program POSTGRES = new Program(Kind.SYSTEM, "postgres", 0);
    private static final Program API = new Program(Kind.PM2, "shop-api", 0);
    private static final Program REDIS = Program.container("shop-redis");

    private static Conversation visit(String address, Place where, Program to, int port, int count) {
        return new Conversation(null, to, address, "", where, port, false, count);
    }

    private static Conversation call(Program from, Program to, int port, int count) {
        return new Conversation(from, to, "", "", Place.THIS_SERVER, port, false, count);
    }

    private static Conversation away(Program from, String address, Place where, int port, int count) {
        return new Conversation(from, null, address, "", where, port, false, count);
    }

    @Test
    void everybodyOnOnePortIsOneEntryAndTheBusiestIsFirst() {
        List<Traffic> traffic = Traffic.group(List.of(
                visit("192.0.2.17", Place.INTERNET, NGINX, 443, 2),
                visit("198.51.100.9", Place.INTERNET, NGINX, 443, 5),
                visit("203.0.113.4", Place.INTERNET, NGINX, 443, 1)));

        assertEquals(1, traffic.size());
        Traffic https = traffic.get(0);
        assertEquals(443, https.port());
        assertEquals(NGINX, https.answers());
        assertEquals(List.of("198.51.100.9", "192.0.2.17", "203.0.113.4"),
                https.parties().stream().map(Conversation::address).toList());
        assertEquals(8, https.connections());
        assertEquals(3, https.addresses());
        assertTrue(https.visited() && https.fromTheInternet());
        assertEquals(List.of(), https.callers());
    }

    @Test
    void whoComesFromOutsideIsBeforeTheProgramsOfTheServer() {
        Traffic redis = Traffic.group(List.of(call(API, REDIS, 6379, 25),
                visit("192.0.2.17", Place.INTERNET, REDIS, 6379, 1))).get(0);

        assertTrue(redis.parties().get(0).comes(), "who got in is the question, however little they do");
        assertEquals(List.of(API), redis.callers());
        assertEquals(1, redis.addresses());
        assertEquals(26, redis.connections());
    }

    @Test
    void onePortHereAndTheSameOneOutsideAreTwoEntries() {
        List<Traffic> traffic = Traffic.group(List.of(call(API, POSTGRES, 5432, 1),
                away(API, "10.0.0.8", Place.PRIVATE, 5432, 3)));

        assertEquals(2, traffic.size());
        assertFalse(traffic.get(0).leaves());
        assertTrue(traffic.get(1).leaves(), "what is outside is last");
        assertEquals(Place.PRIVATE, traffic.get(1).where());
    }

    @Test
    void thePortsOfTwoContainersAreTwoEntriesThoughTheyHaveOneNumber() {
        assertEquals(2, Traffic.group(List.of(
                new Conversation(API, REDIS, "", "", Place.THIS_SERVER, 6379, true, 1),
                new Conversation(API, Program.container("blog-redis"), "", "", Place.THIS_SERVER, 6379, true, 1)))
                .size());
    }

    @Test
    void whatCameOffTheInternetComesFirstHoweverQuietItIs() {
        List<Traffic> traffic = Traffic.group(List.of(
                away(API, "192.0.2.80", Place.INTERNET, 443, 40),
                call(API, REDIS, 6379, 25),
                visit("192.168.1.7", Place.PRIVATE, POSTGRES, 5432, 12),
                visit("192.0.2.17", Place.INTERNET, SSHD, 22, 1)));

        assertEquals(List.of(22, 5432, 6379, 443), traffic.stream().map(Traffic::port).toList());
        assertTrue(traffic.get(0).fromTheInternet());
        assertFalse(traffic.get(1).fromTheInternet(), "from the house");
        assertFalse(traffic.get(3).fromTheInternet(), "nobody came: the server went there");
    }

    @Test
    void groupingNothingGivesNothing() {
        assertTrue(Traffic.group(List.of()).isEmpty());
    }

    @Test
    void onlyWhoIsConnectedNowIsAConversation() {
        Talks talks = new Talks(List.of(new Talks.Visit("192.0.2.17", "", Place.INTERNET, NGINX, 443, 2)),
                List.of(new Talks.Call(NGINX, API, 3000, false, 0), new Talks.Call(API, REDIS, 6379, true, 4)),
                List.of(new Talks.Away(API, 443, Place.INTERNET, List.of(new Talks.Spot("192.0.2.80", "", 1),
                        new Talks.Spot("192.0.2.81", "", 0)))));

        List<Conversation> all = Conversation.of(talks);

        assertEquals(3, all.size(), "neither what nginx is told to do nor what was seen earlier");
        assertTrue(all.get(0).comes() && all.get(0).far());
        assertTrue(all.get(1).inside() && all.get(1).within() && all.get(1).contained());
        assertFalse(all.get(1).far());
        assertTrue(all.get(2).leaves() && all.get(2).far());
        assertEquals("192.0.2.80", all.get(2).address());
    }

    @Test
    void theFilterLooksAtBothProgramsTheAddressItsPlaceAndThePort() {
        Conversation inside = call(API, REDIS, 6379, 3);
        for (String wanted : List.of("", "shop-api", "REDIS", "shop-redis", "6379")) {
            assertTrue(inside.matches(wanted), wanted);
        }
        assertFalse(inside.matches("nginx"));
        Conversation outside = new Conversation(null, NGINX, "172.19.0.2", "Docker shop_default", Place.DOCKER, 443,
                false, 1);
        for (String wanted : List.of("172.19", " shop_default ", "https", "nginx")) {
            assertTrue(outside.matches(wanted), wanted);
        }
    }
}
