package com.kubo.docker;

import static com.kubo.docker.Looks.NOW;
import static com.kubo.docker.Looks.around;
import static com.kubo.docker.Looks.box;
import static com.kubo.docker.Looks.id;
import static com.kubo.docker.Looks.yard;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Trouble.Kind;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Firewall;
import com.kubo.network.FirewallCommands;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TroublesTest {

    private static final Firewall WALL = FirewallCommands.parseUfw("""
            Status: active
            Logging: on (low)
            Default: deny (incoming), allow (outgoing), deny (routed)
            New profiles: skip

            To                         Action      From
            --                         ------      ----
            [ 1] 22/tcp                     ALLOW IN    Anywhere
            [ 2] 443/tcp                    ALLOW IN    Anywhere
            """);

    private static List<Kind> kinds(Yard yard) {
        return Troubles.of(yard, Map.of()).stream().map(Trouble::kind).toList();
    }

    @Test
    void nothingIsWrongWithWhatRunsWell() {
        assertEquals(List.of(), kinds(yard(around(WALL, Map.of(), null, List.of()), box("web", 1).of("nginx:1.27").port("0.0.0.0", 443, 80))));
        assertEquals(List.of(), kinds(yard(box("base", 0).state("exited", "Exited (0) 2 days ago").ended(NOW.minusSeconds(60), 0))));
        assertEquals(List.of(), kinds(yard(box("base", 0).state("exited", "Exited (143) 1 hour ago").ended(NOW.minusSeconds(3600), 143))),
                "somebody stopped it");
    }

    @Test
    void theWorstComesFirst() {
        Yard yard = yard(around(WALL, Map.of(id("chatty"), 2_100_000_000L), null,
                List.of(new Around.Event(NOW.minusSeconds(500), Around.What.OUT_OF_MEMORY,
                        "hungry", "ghost:5", 0))),
                box("quiet", 1).policy("no"), box("chatty", 2), box("hungry", 3).memory(900),
                box("worker", 4).state("restarting", "Restarting (1) 3 seconds ago")
                        .restarts(14), box("portainer", 5).port("0.0.0.0", 9443, 9443).bind("/var/run/docker.sock", "/var/run/docker.sock"),
                box("blog", 6).state("running", "Up 2 hours (unhealthy)").and("\"failing\":3").and("\"said\":\"502 on /\""),
                box("page", 7).port("0.0.0.0", 80, 80),
                box("batch", 0).state("exited", "Exited (3) 1 hour ago").ended(NOW.minusSeconds(3600), 3));
        List<Trouble> all = Troubles.of(yard, Map.of("worker", "connect ECONNREFUSED cache:6379", "batch", "no such table"));
        assertEquals(List.of(Kind.AGAIN, Kind.KILLED, Kind.UNWELL, Kind.ENDED, Kind.OPEN, Kind.AROUND, Kind.LOG, Kind.STAYS_OFF),
                all.stream().map(Trouble::kind)
                .toList());
        assertEquals("connect ECONNREFUSED cache:6379", all.get(0).said());
        assertEquals(14, all.get(0).figure());
        assertEquals("502 on /", all.get(2).said());
        assertEquals("no such table", all.get(3).said());
        assertEquals(9443, all.get(4).figure());
        assertEquals(80, all.get(5).figure());
        assertEquals("page", all.get(5).box().name());
    }

    @Test
    void severalPortsAroundTheWallAreToldOnce() {
        List<Trouble> all = Troubles.of(yard(around(WALL, Map.of(), null, List.of()), box("a", 1).port("0.0.0.0", 80, 80),
                box("b", 2).port("0.0.0.0", 8080, 80),
                box("c", 3).port("127.0.0.1", 9000, 80), box("d", 4).port("0.0.0.0", 443, 80)), Map.of());
        assertEquals(1, all.size());
        assertEquals(new Trouble(Kind.AROUND, null, 2, ""), all.get(0));
        assertEquals(2, Troubles.around(yard(around(WALL, Map.of(), null, List.of()), box("a", 1).port("0.0.0.0", 80, 80),
                box("b", 2).port("0.0.0.0", 8080, 80)))
                .size());
    }

    @Test
    void aServerAtHomeIsNotOpenToTheInternet() {
        Around home = new Around(true, Firewall.of(Firewall.Kind.NONE, Firewall.State.ABSENT), false, Map.of(), "/var/lib/docker", 0, 0,
                List.of("192.168.1.20"),
                null, List.of());
        Looks.One portainer = box("portainer", 5).port("0.0.0.0", 9443, 9443).bind("/var/run/docker.sock", "/var/run/docker.sock");
        assertEquals(List.of(), kinds(yard(home, portainer)));
        assertEquals(List.of(Kind.OPEN), kinds(yard(home, box("db", 6).of("postgres:16").port("0.0.0.0", 5432, 5432))),
                "a database is told everywhere");
    }

    @Test
    void whatIsNotKnownIsNotTold() {
        Around unread = new Around(false, Firewall.of(Firewall.Kind.UFW, Firewall.State.UNREADABLE), false, Map.of(), "", 0, 0,
                List.of("203.0.113.7"), null,
                List.of());
        assertEquals(List.of(), kinds(yard(unread, box("page", 7).port("0.0.0.0", 80, 80))));
    }

    @Test
    void oneThatWasLeftLongAgoAndOneThatTakesItsTime() {
        assertEquals(List.of(), kinds(yard(box("old", 0).state("exited", "Exited (1) 5 days ago").ended(NOW.minusSeconds(5 * 86_400), 1))));
        assertEquals(List.of(Kind.SLOW), kinds(yard(box("slow", 1).state("running", "Up 9 minutes (health: starting)")
                .started(NOW.minusSeconds(540)))));
        assertEquals(List.of(), kinds(yard(box("soon", 1).state("running", "Up 1 minute (health: starting)").started(NOW.minusSeconds(60)))));
        assertEquals(List.of(Kind.PAUSED), kinds(yard(box("one", 1).state("paused", "Up 1 hour (Paused)"))));
    }

    @Test
    void aFullDiskIsSaidBeforeTheRest() {
        Around full = new Around(true, WALL, false, Map.of(), "/var/lib/docker", 80_000_000_000L, 900_000_000L, List.of(), null, List.of());
        assertTrue(kinds(yard(full, box("quiet", 1).policy("no"))).indexOf(Kind.FULL) == 0);
    }
}
