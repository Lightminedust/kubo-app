package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Troubles;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Yard;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The map holds every container of a server once, whatever the room it has. */
class YardPlanTest {

    /** The map in a window of 1366 by 768. */
    private static final double WIDE = 848;
    private static final double HIGH = 552;

    private static final Yard SHOP = YardSample.shop().yard(true);
    private static final Yard CROWD = YardSample.crowd().yard(true);
    private static final Yard FEW = YardSample.few().yard(true);

    private static YardPlan plan(Yard yard, double h, YardPlan.Asked asked) {
        return YardPlan.of(yard, YardPlan.order(yard, Troubles.of(yard, Map.of())), asked, WIDE, h);
    }

    /** Whom the map tells, one way or another: at length, on a line, or as stopped. */
    private static List<String> told(YardPlan plan, Yard yard) {
        List<String> all = new ArrayList<>();
        for (YardPlan.Group group : plan.groups) {
            group.units.stream().filter(unit -> !unit.guest).forEach(unit -> unit.same.forEach(box -> all.add(box.name())));
            Set<String> seen = new HashSet<>(all);
            List<String> stopped = group.all.stream().map(Box::name).filter(name -> !seen.contains(name)).toList();
            assertEquals(group.asleep, stopped.size(), group.stack);
            all.addAll(stopped);
        }
        plan.shelves.forEach(shelf -> shelf.cells().forEach(cell -> cell.boxes().forEach(box -> all.add(box.name()))));
        plan.rests.forEach(rest -> rest.all().forEach(one -> {
            if (one.box() != null) {
                all.add(one.box().name());
            } else {
                yard.of(one.stack()).forEach(box -> all.add(box.name()));
            }
        }));
        return all;
    }

    @Test
    void everyContainerIsThereOnce() {
        for (Yard yard : List.of(SHOP, CROWD, FEW)) {
            List<String> wanted = yard.boxes().stream().map(Box::name).sorted().toList();
            for (double h : new double[]{HIGH, 300, 2000}) {
                List<String> told = told(plan(yard, h, YardPlan.Asked.NOTHING), yard);
                assertEquals(List.of(), wanted.stream().filter(name -> !told.contains(name)).toList(), "missing in " + h);
                assertEquals(List.of(), wanted.stream().filter(name -> told.indexOf(name) != told.lastIndexOf(name)).toList(), "twice in " + h);
            }
        }
    }

    @Test
    void aSmallServerIsSeenAtLengthWithoutScrolling() {
        YardPlan few = plan(FEW, HIGH, YardPlan.Asked.NOTHING);
        assertTrue(few.shelves.isEmpty() && few.tall <= HIGH);
        YardPlan shop = plan(SHOP, HIGH, YardPlan.Asked.NOTHING);
        assertTrue(shop.tall <= HIGH, "tall: " + shop.tall);
    }

    @Test
    void ofManyTheWorstStaysOpenAndTheChosenOneToo() {
        YardPlan crowd = plan(CROWD, HIGH, YardPlan.Asked.NOTHING);
        assertEquals("shop", crowd.groups.get(0).stack);
        assertTrue(!crowd.shelves.isEmpty() && crowd.tall < 2 * HIGH, "tall: " + crowd.tall);
        YardPlan wiki = plan(CROWD, HIGH, new YardPlan.Asked(Set.of(), Map.of(), Set.of(), "wiki", false));
        assertTrue(wiki.groups.stream().anyMatch(group -> group.stack.equals("wiki")));
        YardPlan alone = plan(CROWD, HIGH, new YardPlan.Asked(Set.of(), Map.of(), Set.of(), "wiki", true));
        assertEquals(List.of("wiki"), alone.groups.stream().map(group -> group.stack).toList());
        assertTrue(alone.shelves.isEmpty() && alone.rests.isEmpty());
    }

    @Test
    void whoeverCallsStandsBeforeTheOneItCalls() {
        for (Yard yard : List.of(SHOP, CROWD, FEW)) {
            for (YardPlan.Group group : plan(yard, 4000, YardPlan.Asked.NOTHING).groups) {
                for (YardPlan.Wire wire : group.wires) {
                    if (wire.to() != null) {
                        assertTrue(wire.from().x < wire.to().x, wire.from().key() + " to " + wire.to().key());
                    }
                }
            }
        }
    }

    @Test
    void whatOneKeepsNeverStandsOnWhatItKeepsToo() {
        for (int many = 1; many < 7; many++) {
            YardSample sample = new YardSample();
            YardSample.Making base = sample.make("infra", "mongo", "mongo:7");
            for (int i = 0; i < many; i++) {
                base.keeps("folder-" + i, "/data/" + i, i);
            }
            base.add();
            sample.make("infra", "agent", "agent:1.0").add();
            Yard yard = sample.yard(true);
            for (double h : new double[]{HIGH, 250}) {
                List<Double> lines = plan(yard, h, YardPlan.Asked.NOTHING).groups.stream().flatMap(group -> group.stores.stream())
                        .map(store -> store.y)
                        .sorted().toList();
                for (int i = 1; i < lines.size(); i++) {
                    assertTrue(lines.get(i) - lines.get(i - 1) >= 14, many + " folders: " + lines);
                }
            }
        }
    }

    @Test
    void noNameRunsIntoTheNextOne() {
        for (Yard yard : List.of(SHOP, CROWD, FEW)) {
            for (YardPlan.Group group : plan(yard, HIGH, YardPlan.Asked.NOTHING).groups) {
                for (YardPlan.Unit one : group.units) {
                    for (YardPlan.Unit other : group.units) {
                        assertTrue(one == other || one.row != other.row || one.col >= other.col || one.end <= other.x,
                                one.key() + " ends at " + one.end + ", " + other.key() + " starts at " + other.x);
                    }
                    assertTrue(one.end <= WIDE, one.key());
                }
            }
        }
    }
}
