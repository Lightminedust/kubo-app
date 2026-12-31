package com.kubo.ui.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.bridge.BridgeRead;
import com.kubo.connection.SavedSession;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.links.Access;
import com.kubo.links.Link;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** The servers of the session on the map another one is picked from. */
class BesideTest {

    private final Outside outside = new Outside() {
        @Override
        protected void away(Runnable work) {
            // Nothing is asked of any network.
        }
    };
    private Beside beside;

    @AfterEach
    void forget() {
        if (beside != null) {
            beside.close();
        }
        outside.close();
        Servers.clear();
    }

    private static Way saved(String id, String title, String target, String jump) {
        return new Way(id, Way.Sort.SAVED, title, SshTarget.parse(target), true, "key", true, false, jump, 1, null, false, null, null);
    }

    private Server open() {
        Server front = Servers.forPreview(new SavedSession("1", "deploy", "203.0.113.5", 22, SavedSession.Auth.PASSWORD, "", "", 9, "", "shop"));
        Servers.known(front, new Link("db", "/home/deploy/.kubo/links/db", "deploy", "10.0.0.4", 22, "kubo-shop", Access.READ, List.of(), Instant.now(),
                "", "600", "", List.of(), true));
        beside = new Beside(() -> { }, failed -> { });
        return front;
    }

    private static String bridge(String iface, String peer, String host, long handshake) {
        return "BRIDGE\t" + iface + "\nMETA\t" + iface + "\tpeer\t" + peer + "\nENDPOINT\t" + iface + "\t" + host + ":51820\nUP\t" + iface
                + "\nHANDSHAKE\t" + iface + "\tkey\t" + handshake + "\n";
    }

    private static Way named(List<Way> ways, String title) {
        return ways.stream().filter(one -> one.title().equals(title)).findFirst().orElse(null);
    }

    @Test
    void theOpenOnesSayItAndAreGoneToInsteadOfOpenedAgain() {
        Server front = open();
        List<Way> ways = beside.with(List.of(saved("1", "shop", "deploy@203.0.113.5", ""), saved("2", "shop", "root@203.0.113.5", ""),
                saved("3", "mail", "deploy@203.0.113.9", "")), outside, "");
        assertEquals(4, ways.size());
        assertEquals(List.of(Way.Stand.OPEN, Way.Stand.CLOSED, Way.Stand.CLOSED), ways.stream().limit(3).map(Way::stand).toList(),
                "another account of it is not open");
        assertSame(front, beside.of("1"));
        assertNull(beside.of("2"));
        assertFalse(ways.get(0).fills());
        assertTrue(ways.get(2).fills());

        Way db = named(ways, "db");
        assertEquals(Way.Sort.LINKED, db.sort());
        assertSame(front, beside.of(db.id()).via());
        WayPlan plan = WayPlan.of(ways, null, 846, 560);
        assertEquals("1", plan.bands().stream().flatMap(band -> band.spots().stream().filter(one -> one.way() == db).map(one -> band.spots().get(
                one.from()).way().id())).findFirst().orElse(""), "it hangs from the server that holds its link");
    }

    @Test
    void oneThatIsNotSavedHasItsPlaceAndIsDrawnOnce() {
        open();
        Way between = new Way("between", Way.Sort.BETWEEN, "203.0.113.5", SshTarget.parse("deploy@203.0.113.5"), true, "", true, false, "", 0, null,
                false, null, null);
        List<Way> ways = beside.with(List.of(between, saved("3", "inner", "deploy@10.0.0.9", "deploy@203.0.113.5")), outside, "");
        assertEquals(1, ways.stream().filter(one -> one.target().host().equals("203.0.113.5")).count());
        assertEquals(Way.Sort.OPEN, named(ways, "shop").sort());
        assertTrue(beside.with(List.of(), outside, "nothing like it").isEmpty(), "what is looked for is looked for among them too");
    }

    @Test
    void aBridgeIsSaidOnTheServerAtItsOtherEnd() {
        Server front = open();
        List<Way> all = List.of(saved("1", "shop", "deploy@203.0.113.5", ""), saved("3", "mail", "deploy@203.0.113.9", ""));
        assertTrue(beside.with(all, outside, "").stream().allMatch(one -> one.sort() == Way.Sort.LINKED || one.ties().isEmpty()),
                "nothing is said while root did not read them");
        beside.bridgesForPreview(Map.of(front, BridgeRead.parse("NOW\t1765190000\nROOT\tyes\n" + bridge("wg-kubo0", "db", "10.0.0.4", 1765189990)
                + bridge("wg-kubo1", "mx", "203.0.113.9", 0) + bridge("wg-kubo2", "backup", "198.51.100.20", 0) + "END")));
        List<Way> ways = beside.with(all, outside, "");
        assertEquals(4, ways.size());
        assertEquals(2, named(ways, "db").ties().size(), "a link and a bridge");
        assertTrue(named(ways, "mail").ties().get(0).words().contains("shop"), "found by its address, with the server the bridge starts from");
        Way backup = named(ways, "backup");
        assertEquals(Way.Sort.BRIDGED, backup.sort());
        assertSame(front, beside.bridgedTo(backup.id()));
        assertTrue(backup.fills() && named(ways, "shop").ties().isEmpty());
        assertEquals(3, beside.bridges(front));
    }
}
