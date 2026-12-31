package com.kubo.wiring;

import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What is not the same in two drawings, and the same changes on what the server became meanwhile. */
class ShiftTest {

    private static Draft drawn() throws Refusal {
        Draft draft = new Draft(shop());
        draft.gather("private", true, List.of("db", "worker"));
        draft.unplug("db", "shop_back");
        draft.turn("metrics_default", true);
        draft.open("prometheus", door(draft.now(), "prometheus", 9090), Who.SERVER, List.of(), 0);
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "shop_front", true);
        draft.drop("old_default");
        return draft;
    }

    @Test
    void whatIsMadeComesFirstAndWhatGoesComesLast() throws Refusal {
        Draft draft = drawn();
        assertEquals(List.of("Made", "Turned", "Opened", "Plugged", "Plugged", "Let", "Unplugged", "Dropped"),
                Shift.between(draft.was(), draft.now()).stream().map(one -> one.getClass().getSimpleName()).toList());
        assertTrue(Shift.between(draft.now(), draft.now()).isEmpty());
    }

    @Test
    void theSameChangesGiveTheSameDrawing() throws Refusal {
        Draft draft = drawn();
        Wiring again = Shift.again(shop(), Shift.between(draft.was(), draft.now()));
        assertEquals(List.of(), Shift.between(draft.now(), again));
        assertEquals(List.of(), Shift.between(again, draft.now()));
    }

    @Test
    void theOtherWayRoundPutsAllBack() throws Refusal {
        Draft draft = drawn();
        Wiring back = Shift.again(draft.now(), Shift.between(draft.now(), draft.was()));
        assertEquals(List.of(), Shift.between(draft.was(), back));
    }

    private static List<String> orphans(Draft draft) {
        return Shift.orphans(draft.was(), draft.now()).stream().map(Node::name).toList();
    }

    @Test
    void whoWasMadeOnANetworkThatGoesHasToBeMadeAgain() throws Refusal {
        Draft draft = new Draft(shop());
        draft.gather("private", true, List.of("db", "cache", "api"));
        draft.unplug("db", "shop_back");
        assertEquals(List.of(), orphans(draft), "it is still there: nobody needs anything");
        draft.drop("shop_back");
        assertEquals(List.of("db", "cache"), orphans(draft), "the api was made on another one, and the worker is on none any more");
        draft.keep("shop_back");
        assertEquals(List.of(), orphans(draft));
        assertEquals(List.of(), draft.now().on("shop_back"), "it stays, with nobody on it");
    }

    @Test
    void whoseNetworkIsGoneAlreadyIsMadeAgainOnlyToBePutSomewhere() throws Refusal {
        Draft draft = new Draft(lost("prometheus"));
        assertEquals(List.of(), orphans(draft), "it runs, and nothing is asked of it");
        draft.unplug("grafana", "metrics_default");
        assertEquals(List.of(), orphans(draft));
        draft.plug("prometheus", "shop_front");
        assertEquals(List.of("prometheus"), orphans(draft), "Docker puts it on no other network");
        draft.undo();
        draft.turn("metrics_default", true);
        assertEquals(List.of("prometheus"), orphans(draft), "nor back on its own once that one is made again");
    }

    /** One whose first network somebody took away before. */
    static Wiring lost(String name) {
        return shop().node(name, one -> new Node(one.name(), one.kind(), one.what(), one.stack(), one.called(), one.bodies().stream().map(body ->
                new Node.Body(body.id(), body.name(), body.pid(), body.seats(), "gone_default")).toList(), one.mode(), one.nets(), one.doors(),
                one.runs()));
    }

    @Test
    void theyStandOnWhatTheServerBecameMeanwhile() throws Refusal {
        Draft draft = drawn();
        List<Shift> shifts = Shift.between(draft.was(), draft.now());
        Wiring other = shop().node("adminer", one -> one.on(List.of("bridge", "shop_front")));
        Wiring now = Shift.again(other, shifts);
        assertTrue(now.node("adminer").on("shop_front"), "what somebody else did stays");
        assertTrue(now.node("db").on("private"));
    }

    @Test
    void theyDoNotWhenOneOfThemIsAboutWhatWent() throws Refusal {
        Draft draft = drawn();
        List<Shift> shifts = Shift.between(draft.was(), draft.now());
        Wiring noBase = new Wiring(shop().nets(), shop().nodes().stream().filter(one -> !one.name().equals("db")).toList(), shop().calls(),
                shop().site());
        assertNull(Shift.again(noBase, shifts));
        Draft meanwhile = new Draft(shop());
        meanwhile.make("private", false);
        assertNull(Shift.again(meanwhile.now(), shifts), "somebody else made a network called so");
    }

    @Test
    void onePortOfSeveralThatLeadToTheSameIsKnownByItsOwn() throws Refusal {
        Wiring twice = Drawn.read("""
                net site open 172.18.0.0/16 site
                box web nginx site site 80:8080@server,80:80@world
                """);
        Draft draft = new Draft(twice);
        Node web = twice.node("web");
        draft.open("web", web.doors().get(1), Who.SERVER, List.of(), 0);
        List<Shift> shifts = Shift.between(draft.was(), draft.now());
        assertEquals(1, shifts.size());
        Wiring again = Shift.again(twice, shifts);
        assertEquals(List.of(8080, 80), again.node("web").doors().stream().map(one -> one.outside()).toList());
        assertEquals(Who.SERVER, again.node("web").doors().get(1).who());
    }
}
