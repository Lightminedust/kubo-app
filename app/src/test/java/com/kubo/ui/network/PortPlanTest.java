package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.network.PortPlan.Asked;
import com.kubo.ui.network.PortPlan.Shore;
import com.kubo.ui.network.PortPlan.Spot;
import com.kubo.ui.network.PortPlan.Wishes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Where everything stands on the picture of one port. */
class PortPlanTest {

    private static Asked asked(Random random) {
        return new Asked(1 + random.nextInt(2), random.nextInt(4), 0, random.nextInt(3) * 13);
    }

    private static List<Asked> several(Random random, int most) {
        List<Asked> all = new ArrayList<>();
        for (int i = random.nextInt(most + 1); i > 0; i--) {
            all.add(asked(random));
        }
        return all;
    }

    private static Shore shore(Random random, int least, int most) {
        List<Asked> rows = new ArrayList<>(several(random, most));
        while (rows.size() < least) {
            rows.add(asked(random));
        }
        return new Shore(rows, rows.stream().map(row -> random.nextInt(3)).toList());
    }

    private static Wishes any(Random random) {
        boolean sky = random.nextInt(4) > 0;
        boolean within = random.nextInt(6) > 0;
        List<Asked> steps = several(random, 3);
        return new Wishes(8 + random.nextInt(6), sky ? asked(random) : null, sky && random.nextInt(5) > 0,
                random.nextBoolean(), several(random, 6), steps, within, new Asked(1, random.nextInt(4), random.nextInt(2) * 24,
                0), within ? shore(random, 0, 7) : new Shore(List.of(), List.of()), !within ? List.of()
                : random.nextInt(3) == 0 ? List.of(shore(random, 1, 4), shore(random, 1, 3)) : random.nextBoolean()
                ? List.of(shore(random, 1, 4)) : List.of());
    }

    /** Everything that takes room, from the top. */
    private static List<double[]> bands(PortPlan plan, Wishes wishes) {
        List<double[]> bands = new ArrayList<>();
        if (plan.sky() != null) {
            bands.add(new double[]{plan.sky().top(), plan.sky().bottom()});
        }
        if (plan.door() >= 0) {
            bands.add(new double[]{plan.door() - PortPlan.SHIELD_TALL / 2, plan.door() + PortPlan.SHIELD_TALL / 2});
        }
        plan.beside().forEach(spot -> bands.add(new double[]{spot.top(), spot.bottom()}));
        plan.steps().forEach(spot -> bands.add(new double[]{spot.top(), spot.bottom()}));
        if (plan.edge() >= 0) {
            bands.add(new double[]{plan.edge() - PortPlan.WORDS / 2, plan.edge() + PortPlan.WORDS / 2});
        }
        bands.add(new double[]{plan.self().top(), plan.self().bottom()});
        int called = wishes.here().rows().size();
        plan.called().subList(0, called).forEach(spot -> bands.add(new double[]{spot.top(), spot.bottom()}));
        for (int i = 0; i < wishes.away().size(); i++) {
            bands.add(new double[]{plan.edges().get(i) - PortPlan.WORDS / 2, plan.edges().get(i) + PortPlan.WORDS / 2});
            for (int j = 0; j < wishes.away().get(i).rows().size(); j++) {
                Spot spot = plan.called().get(called++);
                bands.add(new double[]{spot.top(), spot.bottom()});
            }
        }
        return bands;
    }

    @Test
    void nothingStandsOnAnythingElseAndWhatFitsStaysInside() {
        for (int seed = 0; seed < 2000; seed++) {
            Random random = new Random(seed);
            Wishes wishes = any(random);
            double least = new PortPlan(wishes, 0).tall();
            double h = 150 + random.nextInt(700);
            PortPlan plan = new PortPlan(wishes, h);
            List<double[]> bands = bands(plan, wishes);
            for (int i = 1; i < bands.size(); i++) {
                assertTrue(bands.get(i)[0] >= bands.get(i - 1)[1] + 5, "picture " + seed + ", thing " + i);
            }
            assertTrue(bands.get(0)[0] >= 0);
            assertTrue(bands.get(bands.size() - 1)[1] <= plan.tall() + 1e-6);
            assertTrue(plan.tall() <= Math.max(h, least) + 1e-6, "picture " + seed + ": it is larger than its room");
            assertTrue(plan.tall() >= least - 1e-6);
        }
    }

    /** Turning into a row, a line meets every one that goes on: it has to be on their right. */
    @Test
    void noLineCrossesAnother() {
        for (int seed = 0; seed < 2000; seed++) {
            Wishes wishes = any(new Random(seed));
            PortPlan plan = new PortPlan(wishes, 500);
            List<Integer> hues = new ArrayList<>(wishes.here().hues());
            wishes.away().forEach(shore -> hues.addAll(shore.hues()));
            for (int i = 0; i < plan.called().size(); i++) {
                double[] line = plan.to(i, PortPlan.CHIP);
                assertTrue(line[0] >= PortPlan.TRUNK && line[0] + PortPlan.ROUND < PortPlan.CHIP, "picture " + seed);
                assertEquals(line[1], plan.self().y() + PortPlan.PLATE_TALL / 2, "it leaves from under the port");
                for (int j = i + 1; j < plan.called().size(); j++) {
                    double further = plan.to(j, PortPlan.CHIP)[0];
                    boolean alike = hues.subList(i, j + 1).stream().distinct().count() == 1;
                    assertTrue(alike ? further == line[0] : further <= line[0], "picture " + seed + ": " + i + " and " + j);
                    assertTrue(alike || hues.get(i).equals(hues.get(j)) || further < line[0],
                            "two colours never share a line");
                }
            }
        }
    }

    @Test
    void thereIsMoreAirWhenThereIsRoomAndNeverTooMuch() {
        Wishes wishes = new Wishes(13, new Asked(0, 2, 0, 27), true, false, List.of(), List.of(new Asked(1, 1, 0, 27)), true,
                new Asked(1, 2, 0, 0), new Shore(List.of(), List.of()), List.of());
        double least = new PortPlan(wishes, 0).tall();
        PortPlan some = new PortPlan(wishes, least + 30);
        assertEquals(least + 30, some.tall(), 0.01, "it takes the room there is");
        PortPlan all = new PortPlan(wishes, 5000);
        assertTrue(all.tall() < least * 1.6);
        assertEquals(27 * 1.8, all.steps().get(0).voice(), 0.01);
    }
}
