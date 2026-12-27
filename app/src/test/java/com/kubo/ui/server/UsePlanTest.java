package com.kubo.ui.server;

import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Usage.Share;
import com.kubo.monitor.Usage.What;
import com.kubo.ui.server.UsePlan.Cabinet;
import com.kubo.ui.server.UsePlan.Plan;
import com.kubo.ui.server.UsePlan.Row;
import com.kubo.ui.servers.Family;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where the programs of a server stand, few or many of them. */
class UsePlanTest {

    private static final long MEMORY = 1_000_000;

    private static Share share(String name, double cpu, long bytes) {
        return new Share(name, What.SERVICE, name, cpu, bytes);
    }

    private static List<Share> many(int count) {
        List<Share> all = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            all.add(share("p" + i, 0.01, 1000 - i));
        }
        return all;
    }

    private static Cabinet of(Plan plan, Family family) {
        return plan.cabinets().stream().filter(one -> one.family() == family).findFirst().orElseThrow();
    }

    @Test
    void whatTheSystemKeepsIsOneLineUnlessItIsHeavy() {
        Map<Family, List<Share>> few = Map.of(Family.APPS, many(2), Family.SYSTEM, List.of(share("cron", 0, 10), share("dbus", 0, 10),
                share("rsyslog", 0, 10)));
        assertEquals(List.of(3), sizes(of(UsePlan.of(few, Set.of(), MEMORY, 800, 400), Family.SYSTEM)));
        Map<Family, List<Share>> heavy = Map.of(Family.SYSTEM, List.of(share("journald", 0.2, 10), share("cron", 0, 10), share("dbus", 0, 10)));
        Cabinet system = of(UsePlan.of(heavy, Set.of(), MEMORY, 800, 400), Family.SYSTEM);
        assertEquals("journald", system.rows().get(0).share().name());
        assertEquals(2, system.rows().get(1).others().size());
        assertEquals(3, of(UsePlan.of(heavy, Set.of(Family.SYSTEM), MEMORY, 800, 400), Family.SYSTEM).rows().size());
    }

    /** How many each line stands for. */
    private static List<Integer> sizes(Cabinet cabinet) {
        return cabinet.rows().stream().map(row -> row.share() == null ? row.others().size() : 1).toList();
    }

    @Test
    void oneThatWouldBeTheOnlyOtherIsNamed() {
        Cabinet alone = of(UsePlan.of(Map.of(Family.SYSTEM, List.of(share("cron", 0, 10))), Set.of(), MEMORY, 800, 400), Family.SYSTEM);
        assertEquals("cron", alone.rows().get(0).share().name());
    }

    @Test
    void theOthersCountForAllOfThem() {
        Row row = new Row(null, List.of(share("a", 0.1, 10), share("b", 0.2, 20)));
        assertEquals(0.3, row.cpu(), 1e-9);
        assertEquals(30, row.bytes());
    }

    @Test
    void nobodyIsLostAndNothingIsOverAnotherHoweverManyThereAre() {
        Random dice = new Random(7);
        for (int turn = 0; turn < 300; turn++) {
            Map<Family, List<Share>> all = new EnumMap<>(Family.class);
            for (Family family : Family.values()) {
                if (dice.nextBoolean()) {
                    all.put(family, many(1 + dice.nextInt(turn % 3 == 0 ? 30 : 6)));
                }
            }
            double wide = 500 + dice.nextInt(500);
            double tall = 200 + dice.nextInt(400);
            Plan plan = UsePlan.of(all, Set.of(), MEMORY, wide, tall);
            assertEquals(all.keySet(), Set.copyOf(plan.cabinets().stream().map(Cabinet::family).toList()));
            for (Cabinet one : plan.cabinets()) {
                assertEquals(all.get(one.family()).size(), sizes(one).stream().mapToInt(Integer::intValue).sum());
                assertTrue(sizes(one).stream().skip(sizes(one).size() - 1).allMatch(last -> last != 0));
                assertTrue(one.x() + one.wide() <= wide + 0.01);
                assertTrue(one.top() + one.tall() <= plan.tall() + 0.01);
                for (Cabinet other : plan.cabinets()) {
                    assertTrue(one == other || one.x() != other.x() || one.top() + one.tall() < other.top()
                            || other.top() + other.tall() < one.top());
                }
            }
            // Taller than its place only when no more of them can stand behind the others.
            assertTrue(plan.tall() <= tall || plan.cabinets().stream().anyMatch(one -> one.rows().size() <= 2));
        }
    }

    @Test
    void theyStandByWhatTheyAreFor() {
        Share cache = new Share("shop-cache", What.CONTAINER, "shop-cache", 0, 1);
        assertEquals(Family.DATA, UsePicture.family(cache, null, "redis:7"));
        assertEquals(Family.APPS, UsePicture.family(cache, null, null));
        assertEquals(Family.APPS, UsePicture.family(new Share("shop-api", What.APP, "shop-api", 0, 1), null, null));
        assertEquals(Family.CONTAINERS, UsePicture.family(new Share("104", What.MACHINE, "104", 0, 1), null, null));
        Share hand = new Share("vim", What.PROGRAM, "", 0, 1);
        assertEquals(Family.SYSTEM, UsePicture.family(hand, null, null));
        assertEquals(Family.APPS, UsePicture.family(hand, new Serving.Program("vim", false, List.of(new Serving.Port(3000, false)),
                ServiceKind.OTHER), null));
        // Debian brings a mail server for its own reports: it only talks to itself.
        assertEquals(Family.SYSTEM, UsePicture.family(share("exim4", 0, 1), new Serving.Program("exim4", false,
                List.of(new Serving.Port(25, true))), null));
        assertEquals(Family.MAIL, UsePicture.family(share("exim4", 0, 1), new Serving.Program("exim4", false,
                List.of(new Serving.Port(25, false))), null));
    }
}
