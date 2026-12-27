package com.kubo.ui.databases.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.ui.databases.sql.SchemePlan.Cable;
import com.kubo.ui.databases.sql.SchemePlan.Card;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SchemePlanTest {

    private static final List<Double> WIDTHS = List.of(420.0, 560.0, 700.0, 850.0, 1240.0, 1800.0);

    @Test
    void whatLeadsToAnotherIsDrawnOnceOrWritten() {
        all((name, scheme, plan) -> {
            Set<String> drawn = new HashSet<>();
            for (Cable cable : plan.cables()) {
                assertTrue(drawn.add(cable.from().called() + ">" + cable.to().called()), name + ": twice " + cable.from().called());
            }
            for (Card card : plan.cards()) {
                card.pins().stream().filter(pin -> pin.to() != null && pin.to() != card.table()).forEach(pin ->
                        assertTrue(drawn.add(card.table().called() + ">" + pin.to().called()),
                        name + ": drawn and written " + card.table().called()));
            }
            Set<String> wanted = new HashSet<>();
            for (Table table : scheme.tables()) {
                for (Link link : table.links()) {
                    if (scheme.to(link) != null && scheme.to(link) != table) {
                        wanted.add(table.called() + ">" + scheme.to(link).called());
                    }
                }
            }
            assertEquals(wanted, drawn, name);
            assertEquals(scheme.tables().size(), plan.cards().size(), name);
        });
    }

    @Test
    void noTableIsOnAnotherAndAllAreInside() {
        all((name, scheme, plan) -> {
            for (Card one : plan.cards()) {
                assertTrue(one.x() >= 0 && one.x() + one.wide() <= wide(name) + 1 && one.y() >= 0
                        && one.y() + one.tall() <= plan.tall() + 1, name + ": " + one.table().called());
                for (Card other : plan.cards()) {
                    if (one != other) {
                        assertTrue(one.x() + one.wide() <= other.x() || other.x() + other.wide() <= one.x() || one.y() + one.tall() <= other.y()
                                || other.y() + other.tall() <= one.y(), name + ": " + one.table().called() + " on " + other.table().called());
                    }
                }
            }
        });
    }

    @Test
    void noCableCrossesAnotherNorGoesOverATable() {
        all((name, scheme, plan) -> {
            for (int i = 0; i < plan.cables().size(); i++) {
                Cable one = plan.cables().get(i);
                for (int j = i + 1; j < plan.cables().size(); j++) {
                    Cable other = plan.cables().get(j);
                    if (one.to() != other.to()) {
                        assertTrue(!meet(one.points(), other.points()), name + ": " + said(one) + " and " + said(other));
                    }
                }
                for (Card card : plan.cards()) {
                    double[] its = one.points();
                    for (int k = 0; k + 3 < its.length; k += 2) {
                        boolean over = Math.max(its[k], its[k + 2]) > card.x() + 1 && Math.min(its[k], its[k + 2]) < card.x() + card.wide() - 1
                                && Math.max(its[k + 1], its[k + 3]) > card.y() + 1 && Math.min(its[k + 1], its[k + 3]) < card.y() + card.tall() - 1;
                        assertTrue(!over, name + ": " + said(one) + " goes over " + card.table().called());
                    }
                }
            }
        });
    }

    @Test
    void mostOfItIsDrawn() {
        for (Scheme scheme : List.of(SchemeSample.people(), SchemeSample.stars(), SchemeSample.shop(), SchemeSample.sixty())) {
            SchemePlan plan = SchemePlan.of(scheme, 850);
            long written = plan.cards().stream().flatMap(card -> card.pins().stream().filter(pin -> pin.to() != null && pin.to() != card.table()))
                    .count();
            assertTrue(plan.cables().size() >= 1.5 * written, plan.cables().size() + " drawn, " + written + " written");
        }
        assertEquals(6, SchemePlan.of(SchemeSample.people(), 850).cables().size());
    }

    @Test
    void aLongNameGoesOnWhereItMayBeCut() {
        assertEquals(List.of("talks.messages.", "  products.store"), SchemeBuild.pieces("talks.messages.products.store", 20));
        assertEquals(List.of("customer_id"), SchemeBuild.pieces("customer_id", 20));
        assertEquals("abcdefghijklmnopqrstuvwxyz", String.join("", SchemeBuild.pieces("abcdefghijklmnopqrstuvwxyz", 10)).replace(" ", ""));
    }

    private static double wide(String name) {
        return Double.parseDouble(name.substring(name.lastIndexOf(' ') + 1));
    }

    private interface Look {
        void at(String name, Scheme scheme, SchemePlan plan);
    }

    private static void all(Look look) {
        for (double w : WIDTHS) {
            for (int seed = 0; seed < 220; seed++) {
                Scheme its = SchemeSample.any(seed);
                look.at("seed " + seed + " at " + w, its, SchemePlan.of(its, w));
            }
            look.at("people at " + w, SchemeSample.people(), SchemePlan.of(SchemeSample.people(), w, one -> 50));
            look.at("stars at " + w, SchemeSample.stars(), SchemePlan.of(SchemeSample.stars(), w));
            look.at("shop at " + w, SchemeSample.shop(), SchemePlan.of(SchemeSample.shop(), w));
            look.at("sixty at " + w, SchemeSample.sixty(), SchemePlan.of(SchemeSample.sixty(), w));
        }
    }

    private static boolean meet(double[] one, double[] other) {
        List<double[]> its = new ArrayList<>();
        for (int i = 0; i + 3 < other.length; i += 2) {
            its.add(new double[]{other[i], other[i + 1], other[i + 2], other[i + 3]});
        }
        for (int i = 0; i + 3 < one.length; i += 2) {
            for (double[] piece : its) {
                if (Math.max(Math.min(one[i], one[i + 2]), Math.min(piece[0], piece[2])) <= Math.min(Math.max(one[i], one[i + 2]),
                        Math.max(piece[0], piece[2])) && Math.max(Math.min(one[i + 1], one[i + 3]), Math.min(piece[1], piece[3]))
                        <= Math.min(Math.max(one[i + 1], one[i + 3]), Math.max(piece[1], piece[3]))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String said(Cable its) {
        return its.from().called() + " > " + its.to().called() + " " + java.util.Arrays.toString(its.points());
    }
}
