package com.kubo.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.connection.Knock.Found;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** What answers at a port before anybody signs in. */
class KnockTest {

    /** Something at a port of this computer that says these lines first. */
    private static Knock knock(String greeting, AtomicInteger heard) throws Exception {
        try (ServerSocket door = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread there = new Thread(() -> {
                try (Socket one = door.accept()) {
                    one.setSoTimeout(1500);
                    one.getOutputStream().write(greeting.getBytes(StandardCharsets.UTF_8));
                    one.getOutputStream().flush();
                    heard.set(one.getInputStream().read());
                } catch (IOException gone) {
                    heard.set(-2);
                }
            });
            there.start();
            Knock knock = Knock.at("127.0.0.1", door.getLocalPort(), 700);
            there.join(3000);
            return knock;
        }
    }

    @Test
    void anSshServerSaysWhatItIsAndNothingIsSentToIt() throws Exception {
        AtomicInteger heard = new AtomicInteger(-3);
        Knock knock = knock("SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13.5\r\n", heard);
        assertEquals(Found.SSH, knock.found());
        assertTrue(knock.answers());
        assertTrue(knock.millis() >= 1);
        assertEquals("OpenSSH 9.6", knock.program());
        assertEquals("Ubuntu", knock.system());
        assertEquals(-1, heard.get(), "the connection is only closed");
    }

    @Test
    void aGreetingBeforeItIsPassedOver() throws Exception {
        Knock knock = knock("welcome\r\nto shop\r\nSSH-2.0-dropbear_2022.83\r\n", new AtomicInteger());
        assertEquals(Found.SSH, knock.found());
        assertEquals("dropbear 2022.83", knock.program());
        assertEquals("", knock.system());
    }

    @Test
    void whatSpeaksSomethingElseOrNothingIsNoSshServer() throws Exception {
        assertEquals(Found.OTHER, knock("220 mail ready\r\n", new AtomicInteger()).found());
        assertEquals(Found.OTHER, knock("", new AtomicInteger()).found());
    }

    @Test
    void aClosedPortAndANameThatLeadsNowhereAreToldApart() throws Exception {
        int port;
        try (ServerSocket door = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            port = door.getLocalPort();
        }
        assertEquals(Found.REFUSED, Knock.at("127.0.0.1", port, 5000).found());
        assertEquals(Found.NO_NAME, Knock.at("no-such-host.invalid", 22, 700).found());
        assertFalse(new Knock(Found.SILENT, -1, "").answers());
    }

    @Test
    void theSystemIsReadFromWhatItSays() {
        assertEquals("Debian 12", new Knock(Found.SSH, 3, "SSH-2.0-OpenSSH_9.2p1 Debian-2+deb12u3").system());
        assertEquals("Windows", new Knock(Found.SSH, 3, "SSH-2.0-OpenSSH_for_Windows_9.5").system());
        assertEquals("OpenSSH 9.5", new Knock(Found.SSH, 3, "SSH-2.0-OpenSSH_for_Windows_9.5").program());
        assertEquals("", new Knock(Found.SSH, 3, "SSH-2.0-OpenSSH_9.9").system());
        assertEquals("", new Knock(Found.SILENT, -1, "").program());
    }

    @Test
    void everyAddressOfAHouseIsLookedAtButOnesOwn() {
        List<String> house = Around.places("192.168.1.0/24", "192.168.1.23");
        assertEquals(253, house.size());
        assertEquals("192.168.1.1", house.get(0));
        assertEquals("192.168.1.254", house.get(house.size() - 1));
        assertFalse(house.contains("192.168.1.23"));
        assertEquals(2, Around.places("10.0.0.4/30", "192.168.1.23").size());
        // Of an office of thousands, those next to this computer.
        List<String> office = Around.places("172.16.0.0/12", "172.20.4.9");
        assertEquals(253, office.size());
        assertTrue(office.contains("172.20.4.200") && !office.contains("172.20.5.1"));
        assertEquals(List.of(), Around.places("fd00::/64", "fd00::1"));
    }

    @Test
    void lookingAroundTellsWhatAnswersAndHowFarItWent() throws Exception {
        try (ServerSocket door = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))) {
            Thread there = new Thread(() -> {
                try (Socket one = door.accept()) {
                    one.getOutputStream().write("SSH-2.0-OpenSSH_9.2p1 Debian-2+deb12u3\r\n".getBytes(StandardCharsets.UTF_8));
                    one.getInputStream().read();
                } catch (IOException gone) {
                    // Nobody came.
                }
            });
            there.start();
            List<Around.Seen> seen = new CopyOnWriteArrayList<>();
            List<Integer> tried = new CopyOnWriteArrayList<>();
            Around.look(List.of("127.0.0.1", "127.0.0.2"), door.getLocalPort(), () -> true, tried::add, seen::add);
            assertEquals(List.of("127.0.0.1"), seen.stream().map(Around.Seen::host).toList());
            assertEquals("Debian 12", seen.get(0).knock().system());
            assertTrue(tried.contains(50) && tried.contains(100));
        }
    }

    @Test
    void lookingAroundStopsOnceNobodyWaits() throws Exception {
        List<Integer> tried = new CopyOnWriteArrayList<>();
        long from = System.nanoTime();
        Around.look("192.0.2.0/24", "192.0.2.1", () -> false, tried::add, one -> { });
        assertEquals(List.of(), tried);
        assertTrue(System.nanoTime() - from < 3_000_000_000L);
    }
}
