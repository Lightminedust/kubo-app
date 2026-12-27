package com.kubo.ui.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.ui.Crossings;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Stacked.Group;
import com.kubo.ui.Stacked.Wish;
import com.kubo.ui.network.FirewallPlan.Columns;
import com.kubo.ui.network.FirewallPlan.Kind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class FirewallPlanTest {

    /** The card on a laptop, narrower, and wider; then how long the words are, on the lines and in the server. */
    private static final double[] WIDTHS = {620, 670, 760, 900};
    private static final double[][] WORDS = {{112, 180}, {140, 320}};

    /** Every mix of what goes over the firewall, through it and no further than it. */
    private static List<List<Wish<Kind>>> servers() {
        List<List<Wish<Kind>>> all = new ArrayList<>();
        int[][] rows = {{0, 0, 1, 0, 0, 0}, {0, 0, 0, 0, 0, 1}, {0, 0, 3, 0, 0, 3}, {2, 0, 1, 0, 0, 2},
                {1, 1, 1, 0, 1, 1}, {0, 0, 0, 4, 0, 1}, {0, 0, 0, 7, 1, 2}, {3, 0, 0, 0, 0, 1}, {2, 0, 0, 3, 0, 1},
                {0, 2, 0, 0, 0, 4}, {4, 2, 3, 0, 2, 1}, {1, 1, 1, 1, 1, 1}, {0, 0, 0, 0, 3, 1}, {5, 0, 0, 1, 0, 0},
                {0, 1, 1, 0, 1, 0}};
        for (int[] server : rows) {
            List<Wish<Kind>> wishes = new ArrayList<>();
            for (int i = 0; i < server.length; i++) {
                if (server[i] > 0) {
                    wishes.add(new Wish<>(Kind.values()[i], server[i]));
                }
            }
            all.add(wishes);
        }
        return all;
    }

    private interface Check {
        /** @param room how tall the picture is */
        void on(FirewallPlan plan, boolean router, double room, String where);
    }

    private static void everywhere(Check check) {
        for (List<Wish<Kind>> wishes : servers()) {
            for (boolean router : new boolean[]{false, true}) {
                double least = FirewallPlan.least(router, wishes);
                for (double w : WIDTHS) {
                    for (double[] words : WORDS) {
                        for (double h : new double[]{0, least, least + 50}) {
                            FirewallPlan plan = new FirewallPlan(Columns.of(w, words[0], words[1]), router, wishes, h);
                            check.on(plan, router, Math.max(h, plan.tall()), wishes + (router ? " at home" : " rented")
                                    + " in " + w + "x" + h);
                        }
                    }
                }
            }
        }
    }

    private static Strand way(FirewallPlan plan, int group, int row) {
        return plan.way(group, row, plan.groups().get(group).kind(), plan.at().plug());
    }

    private static List<Strand> ways(FirewallPlan plan) {
        List<Strand> all = new ArrayList<>();
        for (int i = 0; i < plan.groups().size(); i++) {
            for (int j = 0; j < plan.groups().get(i).rows().length; j++) {
                all.add(way(plan, i, j));
            }
        }
        return all;
    }

    @Test
    void everyLineEndsInTheServerLevelWithItsPort() {
        everywhere((plan, router, room, where) -> {
            for (int i = 0; i < plan.groups().size(); i++) {
                Group<Kind> group = plan.groups().get(i);
                for (int j = 0; j < group.rows().length; j++) {
                    for (double to : new double[]{plan.at().plug(), plan.at().mouth()}) {
                        Strand line = plan.way(i, j, group.kind(), to);
                        double[] end = line.at(line.length());
                        assertEquals(to, end[0], 0.01, group.kind() + " " + where);
                        assertEquals(group.rows()[j], end[1], 0.01, group.kind() + " " + where);
                    }
                }
            }
        });
    }

    @Test
    void whatTheFirewallDecidesLeavesItInOneLineForEachKind() {
        everywhere((plan, router, room, where) -> {
            for (int i = 0; i < plan.groups().size(); i++) {
                Kind kind = plan.groups().get(i).kind();
                if (kind == Kind.PAST) {
                    continue;
                }
                double out = plan.out(kind);
                assertTrue(Math.abs(out - plan.gateY()) <= FirewallPlan.SHIELD_TALL / 2 - 4, "not out of the firewall, "
                        + kind + " " + where);
                for (int j = 0; j < plan.groups().get(i).rows().length; j++) {
                    Strand line = way(plan, i, j);
                    assertEquals(plan.at().gate(), line.at(0)[0], 0.01, where);
                    assertEquals(out, line.at(0)[1], 0.01, where);
                    assertEquals(out, line.at(plan.at().cross() - plan.at().gate())[1], 0.01, "they part before the"
                            + " cross that stops them all, " + where);
                }
            }
        });
    }

    @Test
    void aLineAChangeWouldDrawLeavesTheFirewallTooWhateverIsThere() {
        everywhere((plan, router, room, where) -> {
            for (Kind kind : Kind.values()) {
                if (kind != Kind.PAST) {
                    assertTrue(Math.abs(plan.out(kind) - plan.gateY()) <= FirewallPlan.SHIELD_TALL / 2 - 2, kind + " leaves "
                            + (plan.out(kind) - plan.gateY()) + " from its middle, " + where);
                }
            }
        });
    }

    @Test
    void whatDockerPublishesGoesOverTheFirewall() {
        everywhere((plan, router, room, where) -> {
            for (int i = 0; i < plan.groups().size(); i++) {
                if (plan.groups().get(i).kind() != Kind.PAST) {
                    continue;
                }
                for (int j = 0; j < plan.groups().get(i).rows().length; j++) {
                    Strand line = way(plan, i, j);
                    double[] start = line.at(0);
                    if (router) {
                        assertEquals(plan.at().from() + MapSigns.ROUTER_WIDE / 2, start[0], 0.01, where);
                        assertTrue(Math.abs(start[1] - plan.gateY()) < MapSigns.ROUTER_TALL / 2, where);
                    } else {
                        assertEquals(FirewallPlan.GLOBE, Math.hypot(start[0] - plan.at().from(),
                                start[1] - plan.globeY()), 0.01, "from the edge of the Earth, " + where);
                    }
                    for (double d = 0; d < line.length(); d += 1) {
                        double[] at = line.at(d);
                        double aside = Math.abs(at[0] - plan.at().gate()) / (FirewallPlan.SHIELD / 2);
                        // Its shoulders are lower than its middle.
                        double edge = plan.gateY() - FirewallPlan.SHIELD_TALL * (0.5 - 0.12 * Math.min(1, aside));
                        assertTrue(aside > 1.1 || at[1] < edge - 3, "through it at " + at[0] + "," + at[1] + " " + where);
                    }
                }
            }
        });
    }

    @Test
    void noLineCrossesAnother() {
        everywhere((plan, router, room, where) -> {
            List<Strand> all = ways(plan);
            all.add(Strand.line(plan.at().from() + (router ? MapSigns.ROUTER_WIDE / 2 : FirewallPlan.GLOBE),
                    plan.gateY(), plan.at().gate(), plan.gateY()));
            assertEquals("", Crossings.of(all), where);
        });
    }

    @Test
    void nothingStandsOnAnotherAndAllOfItIsInThePicture() {
        everywhere((plan, router, room, where) -> {
            assertTrue(plan.top() - 8 >= 0, "the name of the server is cut, " + where);
            double before = plan.top();
            for (Group<Kind> group : plan.groups()) {
                assertTrue(group.head() - 9 >= before, group.kind() + " " + where);
                double last = group.head();
                for (double row : group.rows()) {
                    assertTrue(row - last >= 20, group.kind() + " " + where);
                    last = row;
                }
                before = last + 9;
            }
            assertTrue(plan.bottom() >= before && plan.bottom() + 8 <= room, where);
            assertTrue(plan.globeY() - FirewallPlan.GLOBE >= 8, "the Earth is cut, " + where);
            double under = plan.gateY() + Math.max(FirewallPlan.SHIELD_TALL / 2, router ? MapSigns.ROUTER_TALL / 2
                    : FirewallPlan.GLOBE) + 10 + 2 * MapSigns.WORDS;
            assertTrue(under + 8 <= room, "the words under it are cut, " + where);
            assertEquals(router, plan.globeY() != plan.gateY(), where);
            assertTrue(!router || plan.gateY() - MapSigns.ROUTER_TALL / 2 - plan.globeY() - FirewallPlan.GLOBE
                    - MapSigns.UNDER >= 39.9, "no line to be seen from the Earth to the router, " + where);
        });
    }

    @Test
    void theColumnsKeepTheirOrderAtEveryWidth() {
        for (double w = 620; w <= 1100; w += 4) {
            for (double[] words : WORDS) {
                Columns at = Columns.of(w, words[0], words[1]);
                assertTrue(at.from() - FirewallPlan.GLOBE >= 8, "the Earth is cut at " + w);
                assertTrue(at.gate() - FirewallPlan.SHIELD / 2 - at.from() - FirewallPlan.GLOBE >= 40,
                        "no line to see before the firewall at " + w);
                assertTrue(at.cross() - at.gate() - FirewallPlan.SHIELD / 2 >= 8, "the cross on the firewall at " + w);
                assertTrue(at.words() - 8 - at.stem() >= 40, "the lines have no room to part at " + w);
                assertTrue(at.wide() >= words[0] - 0.01, "words on a line are cut at " + w);
                assertTrue(at.plug() - at.words() - at.wide() >= 10, "words on a port at " + w);
                assertTrue(at.right() - at.side() >= Math.min(words[1], w - 440), "no room in the server at " + w);
                assertTrue(at.right() <= w - 8, "the server is cut at " + w);
            }
        }
    }

    @Test
    void itTakesTheRoomItIsGivenWheneverItCan() {
        for (List<Wish<Kind>> wishes : servers()) {
            for (boolean router : new boolean[]{false, true}) {
                double least = FirewallPlan.least(router, wishes);
                Columns at = Columns.of(670, 112, 180);
                double tall = new FirewallPlan(at, router, wishes, 0).tall();
                assertTrue(least <= tall, "the tightest is no taller than the loosest, " + wishes);
                for (double h = least; h <= tall + 40; h += 3) {
                    assertTrue(new FirewallPlan(at, router, wishes, h).tall() <= h + 0.01, wishes + " in " + h);
                }
            }
        }
    }
}
