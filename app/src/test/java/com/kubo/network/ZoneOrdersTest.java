package com.kubo.network;

import static com.kubo.network.FirewalldReadingTest.DOCKER;
import static com.kubo.network.FirewalldReadingTest.read;
import static com.kubo.network.FirewalldReadingTest.zone;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Firewall;
import com.kubo.network.ZoneOrders.Order;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ZoneOrdersTest {

    private static final String HERE = "203.0.113.9";

    private static Firewall wall(String services, String ports, String... rich) {
        return read("br-0ab4b6cfc742 docker0 eth0 lo", DOCKER, zone("public (default, active)", "default", "eth0", "", services, ports, rich));
    }

    private static List<String> told(Firewall wall, Consumer<ZoneOrders> what) {
        ZoneOrders orders = new ZoneOrders(wall);
        what.accept(orders);
        // What it would be once done, asked again: nothing is left to say.
        ZoneOrders again = new ZoneOrders(new Firewall(wall.kind(), wall.state(), orders.rules(), wall.defaults(), wall.zones()));
        what.accept(again);
        assertEquals(List.of(), again.orders());
        return orders.orders().stream().map(Order::arguments).toList();
    }

    @Test
    @DisplayName("a port is opened and closed by itself")
    void everybody() {
        assertEquals(List.of("--zone=public --add-port=5432/tcp"), told(wall("ssh", ""), one -> one.let("public", "", 5432, "tcp", true, 0)));
        assertEquals(List.of("--zone=public --remove-port=5432/tcp"),
                told(wall("ssh", "5432/tcp"), one -> one.let("public", "", 5432, "tcp", false, 0)));
        assertEquals(List.of("--zone=public --remove-service=ssh"), told(wall("ssh", ""), one -> one.let("public", "", 22, "tcp", false, 0)));
        assertEquals(List.of(), told(wall("ssh", ""), one -> one.let("public", "", 22, "tcp", true, 0)));
        assertEquals(List.of("--zone=public --add-port=443/tcp"), told(wall("http3", ""), one -> one.let("public", "", 443, "tcp", true, 0)),
                "that service is about udp");
    }

    @Test
    @DisplayName("a port let in with others is refused before them")
    void shared() {
        assertEquals(List.of("--zone=public --add-rich-rule='rule port port=\"9001\" protocol=\"tcp\" drop'"), told(wall("ssh", "9000-9002/tcp"),
                one -> one.let("public", "", 9001, "tcp", false, 0)));
        assertEquals(List.of("--zone=public --add-rich-rule='rule port port=\"9001\" protocol=\"tcp\" drop'",
                "--zone=public --add-rich-rule='rule priority=\"-1\" family=\"ipv4\" source address=\"203.0.113.9\" port port=\"9001\" protocol=\"tcp\" accept'"),
                told(wall("ssh", "9000-9002/tcp"), one -> {
                    one.let("public", "", 9001, "tcp", false, 0);
                    one.let("public", HERE, 9001, "tcp", true, 0);
                }));
    }

    @Test
    @DisplayName("what refused goes when it is about this port alone, else what lets in is put before it")
    void refused() {
        String shut = "rule port port=\"5000\" protocol=\"tcp\" drop";
        assertEquals(List.of("--zone=public --add-port=5000/tcp", "--zone=public --remove-rich-rule='" + shut + "'"), told(wall("ssh", "", shut),
                one -> one.let("public", "", 5000, "tcp", true, 0)));
        assertEquals(List.of("--zone=public --remove-rich-rule='" + shut + "'"), told(wall("ssh", "5000/tcp", shut),
                one -> one.let("public", "", 5000, "tcp", true, 0)), "the port was there all along");
        String many = "rule priority=\"-3\" port port=\"5000-5010\" protocol=\"tcp\" reject";
        assertEquals(List.of("--zone=public --add-rich-rule='rule priority=\"-4\" port port=\"5000\" protocol=\"tcp\" accept'"),
                told(wall("ssh", "", many), one -> one.let("public", "", 5000, "tcp", true, 0)));
    }

    @Test
    @DisplayName("an address is let in, then no longer; the others see nothing of it")
    void address() {
        String rule = "rule family=\"ipv4\" source address=\"203.0.113.9\" port port=\"6379\" protocol=\"tcp\" accept";
        assertEquals(List.of("--zone=public --add-rich-rule='" + rule + "'"),
                told(wall("ssh", ""), one -> one.let("public", HERE, 6379, "tcp", true, 0)));
        assertEquals(List.of("--zone=public --remove-rich-rule='" + rule + "'"), told(wall("ssh", "", rule),
                one -> one.let("public", HERE, 6379, "tcp", false, 0)));
        assertEquals(List.of("--zone=public --add-rich-rule='rule family=\"ipv6\" source address=\"2001:db8::9\" port port=\"6379\" protocol=\"tcp\" accept'"),
                told(wall("ssh", ""), one -> one.let("public", "2001:db8::9", 6379, "tcp", true, 0)));
        assertEquals(List.of("--zone=public --add-rich-rule='rule family=\"ipv4\" source address=\"198.51.100.7\" port port=\"22\" protocol=\"tcp\" drop'"),
                told(wall("ssh", ""), one -> one.refuse("public", "198.51.100.7", 22, "tcp")));
    }

    @Test
    @DisplayName("a network of Docker is kept out of a port, then let in again")
    void network() {
        Firewall wall = wall("ssh", "");
        assertEquals("docker", new ZoneOrders(wall).by("br-0ab4b6cfc742"));
        assertEquals("docker", new ZoneOrders(wall).by("br-not-there-yet"));
        assertEquals("public", new ZoneOrders(wall).by("eth0"));
        String rule = "rule family=\"ipv4\" source address=\"172.19.0.0/16\" port port=\"5000\" protocol=\"tcp\" drop";
        assertEquals(List.of(), told(wall, one -> one.let("docker", "172.19.0.0/16", 5000, "tcp", true, 0)));
        assertEquals(List.of("--zone=docker --add-rich-rule='" + rule + "'"),
                told(wall, one -> one.let("docker", "172.19.0.0/16", 5000, "tcp", false, 0)));
        Firewall shut = read("br-0ab4b6cfc742 docker0 eth0 lo", zone("docker (active)", "ACCEPT", "docker0 br-0ab4b6cfc742", "", "", "", rule),
                zone("public (default, active)", "default", "eth0", "", "ssh", ""));
        assertEquals(List.of("--zone=docker --remove-rich-rule='" + rule + "'"),
                told(shut, one -> one.let("docker", "172.19.0.0/16", 5000, "tcp", true, 0)));
    }

    @Test
    @DisplayName("somebody of another zone is found where they are")
    void where() {
        Firewall wall = read("eth0 lo wg0", zone("internal (active)", "default", "wg0", "10.8.0.0/24", "", ""),
                zone("public (default, active)", "default", "eth0", "", "ssh", ""));
        ZoneOrders orders = new ZoneOrders(wall);
        assertEquals("internal", orders.of("10.8.0.4"));
        assertEquals("public", orders.of(HERE));
        assertEquals("internal", orders.by("wg0"));
        assertEquals("public", orders.outside());
    }

    @Test
    @DisplayName("a rule that says no is written even where nothing lets anybody in, once")
    void refuse() {
        String shut = "rule port port=\"8080\" protocol=\"tcp\" drop";
        assertEquals(List.of("--zone=public --add-rich-rule='" + shut + "'"), told(wall("ssh", ""), one -> one.refuse("public", "", 8080, "tcp")));
        assertEquals(List.of(), told(wall("ssh", "", shut), one -> one.refuse("public", "", 8080, "tcp")));
        ZoneOrders open = new ZoneOrders(wall("ssh", "8080/tcp"));
        open.refuse("public", "", 8080, "tcp");
        assertEquals(List.of("--zone=public --add-rich-rule='" + shut + "'", "--zone=public --remove-port=8080/tcp"),
                open.orders().stream().map(Order::arguments).toList());
    }

    private static String opened(Firewall wall, String source, int port, long seconds) {
        ZoneOrders orders = new ZoneOrders(wall);
        orders.open("public", source, port, "tcp", seconds);
        return orders.script();
    }

    @Test
    @DisplayName("what is open already is asked anew, or its first end would hold")
    void openedAgain() {
        String now = "firewall-cmd --zone=public --";
        String kept = "firewall-cmd --permanent --zone=public --";
        assertEquals(now + "add-port=8080/tcp --timeout=600", opened(wall("ssh", ""), "", 8080, 600));
        assertEquals(now + "remove-port=8080/tcp && " + now + "add-port=8080/tcp && " + kept + "add-port=8080/tcp", opened(wall("ssh", "8080/tcp"), "", 8080, 0));
        assertEquals(now + "remove-port=8080/tcp && " + now + "add-port=8080/tcp --timeout=600 && " + kept + "remove-port=8080/tcp",
                opened(wall("ssh", "8080/tcp"), "", 8080, 600));
        String rule = "rule family=\"ipv4\" source address=\"203.0.113.9\" port port=\"8080\" protocol=\"tcp\" accept";
        assertEquals(now + "remove-rich-rule='" + rule + "' && " + now + "add-rich-rule='" + rule + "' && " + kept + "add-rich-rule='" + rule + "'",
                opened(wall("ssh", "", rule), HERE, 8080, 0));
        assertEquals("true", opened(wall("ssh", ""), "", 22, 0), "a service it did not write is left as it is");
    }

    @Test
    @DisplayName("each order is said for now and for after a restart, except for what holds for a time")
    void script() {
        assertEquals("firewall-cmd --zone=public --add-port=80/tcp && firewall-cmd --permanent --zone=public --add-port=80/tcp",
                ZoneOrders.script(List.of(new Order("public", true, "port=80/tcp", 0))));
        assertEquals("firewall-cmd --zone=public --add-port=80/tcp --timeout=600",
                ZoneOrders.script(List.of(new Order("public", true, "port=80/tcp", 600))));
        assertEquals("true", ZoneOrders.script(List.of()));
        assertEquals("--zone=public --remove-port=80/tcp", new Order("public", true, "port=80/tcp", 0).back().arguments());
        assertTrue(new Order("a b", true, "rich-rule=rule port port=\"1\" protocol=\"tcp\" drop", 0).now()
                .contains("--zone='a b' --add-rich-rule='rule "));
        assertFalse(ZoneOrders.script(List.of(new Order("public", false, "service=ssh", 0))).contains("'"));
    }
}
