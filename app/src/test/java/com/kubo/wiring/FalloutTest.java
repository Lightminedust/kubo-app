package com.kubo.wiring;

import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.wiring.Door.Who;
import com.kubo.wiring.Draft.Tie;
import com.kubo.wiring.Fallout.Weight;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** What comes of a drawing before anything of it is done. */
class FalloutTest {

    private final Draft draft = new Draft(shop());

    private List<Fallout> all() {
        return Fallout.of(draft.was(), draft.now());
    }

    private <T extends Fallout> Stream<T> of(Class<T> kind) {
        return all().stream().filter(kind::isInstance).map(kind::cast);
    }

    private List<String> cuts() {
        return of(Fallout.Cut.class).map(one -> one.call().from() + " " + one.call().to()).toList();
    }

    @Test
    void nothingComesOfNothing() {
        assertEquals(List.of(), all());
    }

    @Test
    void whoeverNeededWhatIsTakenAwayIsNamedFirst() throws Refusal {
        draft.unplug("db", "shop_back");
        assertEquals(List.of("api db", "worker db"), cuts());
        assertEquals(Weight.BAD, all().get(0).weight());
        draft.undo();
        draft.unplug("node-exporter", "metrics_default");
        assertEquals(List.of("prometheus node-exporter"), cuts());
        assertEquals(List.of("node-exporter"), of(Fallout.Offline.class).map(one -> one.node().name()).toList());
    }

    @Test
    void aNetworkThatIsClosedCutsTheInternetAndThePortsOfTheServer() throws Refusal {
        draft.turn("metrics_default", true);
        Fallout.Blink blink = of(Fallout.Blink.class).findFirst().orElseThrow();
        assertEquals(List.of("grafana", "prometheus", "node-exporter"), blink.on().stream().map(one -> one.name()).toList());
        assertEquals(List.of(3300), of(Fallout.Dead.class).map(one -> one.door().outside()).toList());
        assertTrue(of(Fallout.Dead.class).allMatch(Fallout.Dead::cuts));
        assertEquals(3, of(Fallout.Offline.class).count());
        Fallout.Moved moved = of(Fallout.Moved.class).findFirst().orElseThrow();
        assertEquals("nginx", moved.call().from());
        assertTrue(moved.now().where().startsWith("172.19.0."), "the server still goes there, by the address of the container");
        assertEquals(List.of(), cuts(), "they still reach one another");
    }

    @Test
    void whoIsMadeAgainBecauseANetworkGoesIsToldOnce() throws Refusal {
        draft.gather("private", true, List.of("db", "cache", "api", "worker"));
        draft.drop("shop_back");
        Fallout.Reborn reborn = of(Fallout.Reborn.class).findFirst().orElseThrow();
        assertEquals("shop_back", reborn.net().name());
        assertEquals(List.of("worker", "db", "cache"), reborn.nodes().stream().map(one -> one.name()).toList());
        assertFalse(reborn.cuts(), "they come back by themselves");
        assertEquals(0, of(Fallout.Again.class).count());
        draft.keep("shop_back");
        assertEquals(0, of(Fallout.Reborn.class).count());
        Draft lost = new Draft(ShiftTest.lost("prometheus"));
        lost.plug("prometheus", "shop_front");
        assertEquals(List.of("prometheus"), Fallout.of(lost.was(), lost.now()).stream().filter(Fallout.Again.class::isInstance)
                .map(one -> ((Fallout.Again) one).node().name()).toList(), "no network goes: it is only made again");
    }

    @Test
    void anotherWayToCallSomebodyIsTold() throws Refusal {
        draft.gather("private", true, List.of("api", "db", "cache"));
        assertEquals(0, of(Fallout.Anew.class).count(), "they are still where they were too");
        draft.unplug("api", "shop_back");
        assertEquals(List.of(), of(Fallout.Moved.class).toList(), "their names are the same on both");
        assertEquals(List.of(), cuts());
        assertEquals(List.of("cache [api]", "db [api]"), of(Fallout.Anew.class).map(one -> one.to().name() + " " + one.from()).sorted().toList(),
                "their open lines went by the one it left");
        draft.link("web", "adminer", 8080, "tcp", null);
        Fallout.Tied tied = of(Fallout.Tied.class).findFirst().orElseThrow();
        assertEquals("172.20.0.1:8088", tied.path().where());
        assertEquals(Weight.GOOD, tied.weight());
        draft.open("adminer", door(draft.now(), "adminer", 8080), Who.SERVER, List.of(), 0);
        assertEquals(Weight.BAD, of(Fallout.Tied.class).findFirst().orElseThrow().weight(), "it was drawn, and no longer gets there");
    }

    @Test
    void aPortOfAContainerIsChangedByMakingItAgain() throws Refusal {
        draft.open("prometheus", door(draft.now(), "prometheus", 9090), Who.WORLD, List.of(), 0);
        assertEquals(List.of("prometheus"), of(Fallout.Again.class).map(one -> one.node().name()).toList());
        assertEquals(1, of(Fallout.Bared.class).count());
        draft.undo();
        draft.open("web", door(draft.now(), "web", 443), Who.SERVER, List.of(), 0);
        draft.open("web", door(draft.now(), "web", 80), Who.SERVER, List.of(), 0);
        assertEquals(1, of(Fallout.Again.class).count(), "once, for both");
        assertEquals(2, of(Fallout.Hidden.class).count());
        assertEquals(0, of(Fallout.Bared.class).count());
    }

    @Test
    void aPortThatWouldLeadNowhereIsSaidUntilANetworkIsOpen() throws Refusal {
        draft.open("db", door(draft.now(), "db", 5432), Who.WORLD, List.of(), 0);
        Fallout.Dead dead = of(Fallout.Dead.class).findFirst().orElseThrow();
        assertEquals("db", dead.node().name());
        assertFalse(dead.cuts(), "nothing worked there");
        assertEquals(0, of(Fallout.Bared.class).count(), "nobody comes in there");
        draft.gather("db-out", false, List.of("db"));
        assertEquals(0, of(Fallout.Dead.class).count());
        assertEquals(List.of("db"), of(Fallout.Bared.class).map(one -> one.node().name()).toList());
    }

    @Test
    void aPortOfTheServerIsChangedWithoutStoppingAnybody() throws Refusal {
        draft.open("nginx", door(draft.now(), "nginx", 8443), Who.SHUT, List.of(), 0);
        assertEquals(1, of(Fallout.Hidden.class).count());
        assertEquals(1, all().size());
    }

    @Test
    void sshThatIsKeptForSomeIsSaid() throws Refusal {
        draft.open("sshd", door(draft.now(), "sshd", 22), Who.SOME, List.of("203.0.113.50"), 0);
        assertEquals(List.of("203.0.113.50"), of(Fallout.Narrow.class).findFirst().orElseThrow().from());
    }

    @Test
    void aDrawnTieByAPortOfTheServerOpensItToTheInternet() throws Refusal {
        draft.link("web", "db", 5432, "tcp", Tie.PORT);
        assertEquals(List.of("db"), of(Fallout.Bared.class).map(one -> one.node().name()).toList());
    }
}
