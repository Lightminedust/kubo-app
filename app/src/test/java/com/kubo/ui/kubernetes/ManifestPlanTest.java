package com.kubo.ui.kubernetes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.kubernetes.ManifestMade;
import com.kubo.kubernetes.ManifestRead;
import com.kubo.ui.kubernetes.ManifestPlan.Call;
import com.kubo.ui.kubernetes.ManifestPlan.Front;
import com.kubo.ui.kubernetes.ManifestPlan.Gate;
import com.kubo.ui.kubernetes.ManifestPlan.Row;
import com.kubo.ui.kubernetes.ManifestPlan.Size;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Where a file of Kubernetes is drawn: as much as there is room for, and nothing over something else. */
class ManifestPlanTest {

    /** What the editor leaves for the drawing in a window of 1366 by 768. */
    private static final double W = 838;
    private static final double H = 538;
    private static final double TOP = 110;

    private static ManifestPlan plan(String text) {
        return ManifestPlan.of(ManifestRead.of(List.of(text)), 0, Set.of(), W, H, TOP);
    }

    @Test
    @DisplayName("a shop of six programs and a file of twelve are seen at once, with their names at least")
    void seenAtOnce() {
        ManifestPlan shop = plan(ManifestSample.files().get("/srv/k8s/shop.yaml"));
        assertTrue(shop.tall <= H, "the shop: " + shop.tall);
        assertEquals(Size.SMALL, shop.size, "with the image of each");
        ManifestPlan many = plan(ManifestSample.files().get("/srv/many/many.yaml"));
        assertEquals(12, many.rows.stream().filter(row -> row.work != null).count());
        assertTrue(many.tall <= H, "twelve: " + many.tall);
        ManifestPlan one = plan(ManifestSample.files().get("/srv/notes/notes.yaml"));
        assertEquals(Size.FULL, one.size, "all that is known when it is alone");
    }

    @Test
    @DisplayName("nothing is drawn over something else, and every call arrives at a port of the one it calls")
    void nothingOverAnother() {
        Random random = new Random(7);
        for (int turn = 0; turn < 120; turn++) {
            int many = 1 + random.nextInt(24);
            List<String> names = new ArrayList<>();
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < many; i++) {
                String name = "part-" + i;
                String calls = "";
                for (String other : names) {
                    if (random.nextInt(Math.max(3, names.size())) == 0) {
                        calls += "            - name: " + other.toUpperCase().replace('-', '_') + "_URL\n              value: http://" + other + "\n";
                    }
                }
                names.add(name);
                all.append(i == 0 ? "" : "---\n").append(ManifestMade.program("shop", name, "shop/" + name + ":1.0", 3000 + i)
                        .replace("          resources:\n", (calls.isEmpty() ? "" : "          env:\n" + calls) + "          resources:\n"));
            }
            ManifestPlan plan = plan(all.toString());
            String said = "turn " + turn + ", " + many + " programs, " + plan.size;
            check(plan, said);
        }
    }

    private static void check(ManifestPlan plan, String said) {
        double end = 0;
        for (Row row : plan.rows) {
            assertTrue(row.y >= end + 5, said + ": " + row.y + " after " + end);
            end = row.y + Math.max(row.box, row.fronts.stream().mapToDouble(front -> front.y + front.tall() - row.y).max().orElse(0));
        }
        double gated = 0;
        for (Row row : plan.rows) {
            for (Gate gate : row.gates) {
                assertTrue(gate.y >= gated, said + ": two addresses on each other");
                gated = gate.y + gate.tall();
            }
        }
        assertTrue(plan.holdX < plan.w, said);
        for (Call call : plan.calls) {
            double[] p = call.points();
            double hall = p[3];
            for (Row row : plan.rows) {
                boolean over = hall > row.y && hall < row.y + row.box;
                assertTrue(!over, said + ": a call goes through " + (row.work == null ? "a service" : row.work.name()));
                for (Front front : row.fronts) {
                    assertTrue(hall <= front.y || hall >= front.y + front.tall(), said + ": a call goes through the service " + front.name);
                }
            }
            assertTrue(p[4] < plan.frontX && p[4] > ManifestPlan.TRUNK, said + ": a way up at " + p[4]);
            assertEquals(call.plate().y, p[p.length - 1], said);
            assertEquals(plan.frontX - 5, p[p.length - 2], said);
        }
        // Two ways up that are side by side do not lie on each other, unless they go to the same service.
        for (Call one : plan.calls) {
            for (Call other : plan.calls) {
                if (one.to() != other.to() && one.points()[4] == other.points()[4]) {
                    double[] a = {Math.min(one.points()[5], one.points()[7]), Math.max(one.points()[5], one.points()[7])};
                    double[] b = {Math.min(other.points()[5], other.points()[7]), Math.max(other.points()[5], other.points()[7])};
                    assertTrue(a[1] < b[0] || b[1] < a[0], said + ": the ways to " + one.to().name + " and " + other.to().name
                            + " lie on each other");
                }
            }
        }
    }
}
