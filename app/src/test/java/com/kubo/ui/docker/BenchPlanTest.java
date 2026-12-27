package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.Yard;
import com.kubo.ui.docker.BenchPlan.Cable;
import com.kubo.ui.docker.BenchPlan.Card;
import com.kubo.ui.docker.BenchPlan.Entry;
import com.kubo.ui.docker.BenchPlan.Size;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** A project is seen at once as long as it can be, and nothing of its drawing stands on something else. */
class BenchPlanTest {

    /** The drawing of the editor in a window of 1366 by 768. */
    private static final double WIDE = 838;
    private static final double HIGH = 570;
    private static final double WALL = 92;

    private static BenchPlan plan(Board board, double w, double h) {
        return BenchPlan.of(board, w, h, WALL);
    }

    @Test
    void aProjectIsSeenAtOnce() {
        for (Board board : List.of(BenchSample.few(), BenchSample.shop(), BenchSample.seven(), BenchSample.crowd(), BenchSample.home(24),
                BenchSample.home(36))) {
            BenchPlan plan = plan(board, WIDE, HIGH);
            assertEquals(board.file().services().size(), plan.cards.size());
            assertTrue(plan.tall <= HIGH, board.name() + " of " + plan.cards.size() + " is " + plan.tall + " tall");
            sound(plan, board.name() + " " + plan.cards.size());
        }
    }

    @Test
    void theMoreThereAreTheLessEachOneTakes() {
        assertEquals(Size.FULL, plan(BenchSample.shop(), WIDE, HIGH).size);
        assertEquals(Size.PLAIN, plan(BenchSample.seven(), WIDE, HIGH).size);
        assertEquals(Size.TINY, plan(BenchSample.home(40), WIDE, HIGH).size);
    }

    @Test
    void whoCallsStandsBeforeWhomItCalls() {
        BenchPlan plan = plan(BenchSample.shop(), WIDE, HIGH);
        for (Cable cable : plan.cables) {
            assertTrue(cable.from().col < cable.to().card.col, cable.from().service.name() + " after " + cable.to().card.service.name());
        }
    }

    @Test
    void nothingStandsOnSomethingElse() {
        for (int seed = 1; seed <= 200; seed++) {
            Random random = new Random(seed);
            Board board = board(random);
            double w = 420 + random.nextInt(1100);
            double h = 380 + random.nextInt(700);
            sound(plan(board, w, h), "seed " + seed + " in " + w + " by " + h);
        }
    }

    /** A file nobody would write, with calls in rings, many ports and many folders. */
    private static Board board(Random random) {
        int many = 1 + random.nextInt(random.nextInt(4) == 0 ? 40 : 14);
        StringBuilder text = new StringBuilder("services:\n");
        String[] images = {"postgres:16.3", "redis:7.4-alpine", "example.com/a/very-long-name-of-an-image:1.4", "nginx", "mongo:7"};
        for (int i = 0; i < many; i++) {
            text.append("  ").append(name(i)).append(":\n    image: ").append(images[random.nextInt(images.length)]).append('\n');
            int ports = random.nextInt(4) == 0 ? random.nextInt(7) : random.nextInt(2);
            if (ports > 0) {
                text.append("    ports:\n");
            }
            for (int p = 0; p < ports; p++) {
                text.append("      - \"").append(random.nextInt(3) == 0 ? "127.0.0.1:" : "").append(2000 + i * 10 + p).append(":80\"\n");
            }
            int folders = random.nextInt(3) == 0 ? random.nextInt(7) : random.nextInt(2);
            if (folders > 0) {
                text.append("    volumes:\n");
            }
            for (int f = 0; f < folders; f++) {
                text.append("      - ").append(random.nextBoolean() ? "./" : "").append(name(i)).append("_folder_").append(f).append(":/data/")
                        .append(f)
                        .append('\n');
            }
            int calls = random.nextInt(3);
            if (calls > 0 && many > 1) {
                text.append("    environment:\n");
                for (int c = 0; c < calls; c++) {
                    text.append("      URL_").append(c).append(": http://").append(name(random.nextInt(many)))
                            .append(random.nextBoolean() ? ":80\n" : "\n");
                }
            }
        }
        return Board.of("shop", BenchSample.draft("/srv/shop/compose.yml", text.toString(), null), Yard.EMPTY, Map.of());
    }

    private static String name(int i) {
        return (i % 5 == 0 ? "program-with-a-long-name-" : i % 3 == 0 ? "worker-" : "p") + i;
    }

    private static void sound(BenchPlan plan, String what) {
        for (Card card : plan.cards) {
            assertTrue(card.x >= 0 && (card.x + card.wide <= plan.w + 0.5 || card.wide < 132), what + ": " + card.service.name() + " goes out");
            for (Card other : plan.cards) {
                boolean apart = card == other || card.x + card.wide <= other.x || other.x + other.wide <= card.x
                        || card.y + card.size.tall + card.under() <= other.y || other.y + other.size.tall + other.under() <= card.y;
                assertTrue(apart, what + ": " + card.service.name() + " stands on " + other.service.name());
            }
            for (Entry entry : card.entries) {
                if (entry.port != null) {
                    double[] way = entry.way;
                    assertTrue(way[0] == BenchPlan.TRUNK || way[0] == BenchPlan.HERE, what + ": a port comes from nowhere");
                    assertEquals(entry.x(), way[way.length - 2], what);
                    assertEquals(entry.y, way[way.length - 1], what);
                    clear(plan, way, card, card, what + ": the port " + entry.port.port());
                }
                assertTrue(entry.y >= card.y && entry.y <= card.y + Math.max(card.size.tall, card.entries.size() * BenchPlan.STEP), what);
            }
        }
        for (Cable cable : plan.cables) {
            double[] way = cable.points();
            assertEquals(cable.from().x + cable.from().wide + 1, way[0], what);
            assertEquals(cable.to().y, way[way.length - 1], what);
            clear(plan, way, cable.from(), cable.to().card, what + ": the call of " + cable.from().service.name());
        }
        if (plan.free != null) {
            assertTrue(plan.cards.stream().noneMatch(card -> card.x == plan.free[0] && card.y <= plan.free[1]
                    && plan.free[1] < card.y + card.size.tall + card.under()), what + ": no room for one more");
        }
    }

    /** No cable goes through somebody, nor through what somebody keeps. */
    private static void clear(BenchPlan plan, double[] way, Card from, Card to, String what) {
        for (int i = 0; i + 3 < way.length; i += 2) {
            double left = Math.min(way[i], way[i + 2]);
            double right = Math.max(way[i], way[i + 2]);
            double top = Math.min(way[i + 1], way[i + 3]);
            double bottom = Math.max(way[i + 1], way[i + 3]);
            for (Card card : plan.cards) {
                boolean end = card == from && left >= card.x + card.wide || card == to && right <= card.x;
                assertTrue(end || right <= card.x || left >= card.x + card.wide || bottom <= card.y - 4 || top >= card.y + card.size.tall
                        + card.under(),
                        what + " goes through " + card.service.name());
            }
        }
    }
}
