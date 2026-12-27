package com.kubo.ui.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.apps.App;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.From;
import com.kubo.ui.network.AppRoad.Gate;
import com.kubo.ui.network.AppRoad.In;
import com.kubo.ui.network.AppRoad.Site;
import com.kubo.ui.network.AppRoad.Stop;
import com.kubo.ui.network.RoadPicture;
import com.kubo.ui.network.RoadPicture.Lane;
import com.kubo.ui.network.RoadPicture.Plan;
import com.kubo.ui.network.RoadPicture.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Where things are in the drawing of an application: words are whole, and no line runs through them. */
class AppPictureTest {

    /** The small card, the screen in its smallest window, on a laptop and on a large screen. */
    private static final double[] WIDTHS = {600, 640, 880, 1080};

    @Test
    void whatHasTheRoomStaysOnOneLine() {
        assertEquals(List.of("internet"), RoadPicture.lines("internet", 50));
        assertEquals(List.of("local network"), RoadPicture.lines("local network", 92));
    }

    @Test
    void whatIsLongerIsBrokenBetweenItsWords() {
        assertEquals(List.of("local", "network"), RoadPicture.lines("local network", 50));
        assertEquals(List.of("private", "network wg0"), RoadPicture.lines("private network wg0", 92),
                "where the longest of the two is the shortest");
        assertEquals(List.of("shop_backend_default"), RoadPicture.lines("shop_backend_default", 50), "one word has nowhere to break");
    }

    @Test
    void aCommaOrADotIsWhereItBreaksWhenBothHalvesFit() {
        assertEquals(List.of("désactivé,", "laisse tout entrer"), RoadPicture.lines("désactivé, laisse tout entrer", 130));
        assertEquals(List.of("désactivé, laisse", "tout entrer"), RoadPicture.lines("désactivé, laisse tout entrer", 100));
        assertEquals(List.of("only 203.0.113.44", "3 h left"), RoadPicture.lines("only 203.0.113.44 · 3 h left", 120));
    }

    @Test
    void aLongNameIsBrokenAtADot() {
        assertEquals(List.of("shop.example.com"), RoadPicture.host("shop.example.com", 132));
        assertEquals(List.of("administration", ".shop.example.com"), RoadPicture.host("administration.shop.example.com", 132));
        assertEquals(List.of("localhost"), RoadPicture.host("localhost", 132));
    }

    /** Whatever leads to an application: long names, rules, several ports, programs beside it. */
    @Test
    void noLineRunsThroughWords() {
        Random random = new Random(7);
        for (int i = 0; i < 600; i++) {
            AppRoad road = road(random);
            AppPicture picture = picture(road);
            for (double width : WIDTHS) {
                Plan plan = picture.plan(width);
                Map<Integer, Double> ports = picture.ports(plan, 0);
                List<Text> texts = plan.lanes().stream().flatMap(lane -> lane.texts().stream()).toList();
                for (Lane lane : plan.lanes()) {
                    if (lane.way().by().isEmpty() && lane.way().gate() == Gate.SHUT) {
                        continue;
                    }
                    Strand line = RoadPicture.line(plan, lane, 0, ports.get(lane.way().port()));
                    for (double at = 0; at <= line.length(); at += 1.5) {
                        double[] point = line.at(at);
                        for (Text text : texts) {
                            assertFalse(point[0] > text.from() - 2 && point[0] < text.to() + 2 && Math.abs(point[1] - text.y()) < 5.5,
                                    () -> "at " + width + " the way " + lane.way() + "\nruns through " + text + "\nin " + road.ways());
                        }
                    }
                }
            }
        }
    }

    @Test
    void whatIsWrittenIsWholeAndApart() {
        Random random = new Random(11);
        for (int i = 0; i < 600; i++) {
            AppRoad road = road(random);
            AppPicture picture = picture(road);
            for (double width : WIDTHS) {
                Plan plan = picture.plan(width);
                List<Text> texts = plan.lanes().stream().flatMap(lane -> lane.texts().stream()).toList();
                for (Lane lane : plan.lanes()) {
                    assertTrue(lane.words().stream().noneMatch(words -> words.contains("...") || words.contains("…")),
                            () -> "at " + width + " " + lane.words() + " in " + road.ways());
                }
                for (Text one : texts) {
                    assertTrue(one.to() < plan.door(), () -> "at " + width + " " + one + " runs into the port in " + road.ways());
                    for (Text other : texts) {
                        assertTrue(one == other || Math.abs(one.y() - other.y()) >= 11 || one.to() < other.from()
                                || other.to() < one.from(), () -> "at " + width + " " + one + " is on " + other + " in " + road.ways());
                    }
                }
            }
        }
    }

    /** Between its start and its first answer, an application has a port in its wall and nobody that comes to it. */
    @Test
    void whatIsSaidOfAPortWithoutAnswerStandsInFrontOfIt() {
        AppsSample.Server server = AppsSample.fresh();
        for (String name : List.of("shop-new", "shop-mails")) {
            App app = server.report().apps().stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow();
            AppRoad road = AppRoad.of(server.network(), app);
            assertTrue(road.ways().isEmpty(), "nobody comes to " + name);
            AppPicture picture = picture(server, app, road);
            for (double width : WIDTHS) {
                Plan plan = picture.plan(width);
                Text front = picture.front(plan, 0);
                boolean given = !picture.ports(plan, 0).isEmpty();
                assertEquals(name.equals("shop-new"), given, "only the first is given a port");
                assertTrue(front.from() >= 0, () -> "at " + width + " " + name + " starts out of the picture: " + front);
                assertTrue(front.to() < (given ? plan.door() : plan.left()) - 4,
                        () -> "at " + width + " " + name + " runs into its wall: " + front + " in " + plan);
            }
        }
    }

    private static AppPicture picture(AppRoad road) {
        AppsSample.Server server = AppsSample.one();
        return picture(server, server.report().apps().get(0), road);
    }

    private static AppPicture picture(AppsSample.Server server, App app, AppRoad road) {
        AppPicture picture = new AppPicture();
        picture.show(server.report(), app, server.lives(), road, false, new ProcessHistory(), -1, null);
        return picture;
    }

    private static AppRoad road(Random random) {
        List<In> ways = new ArrayList<>();
        int count = 1 + random.nextInt(5);
        for (int i = 0; i < count; i++) {
            ways.add(way(random, 3080 + random.nextInt(2) * random.nextInt(3)));
        }
        List<Stop> calls = random.nextBoolean() ? List.of() : List.of(new Stop("postgres", 5432, "", MapSigns.GREEN, "", 1),
                new Stop("redis-server", 6379, "", MapSigns.GREEN, "", 1));
        return new AppRoad(new AppRoad.Wall("ufw", "", MapSigns.GREEN, true, true), ways, calls, Map.of(), true);
    }

    private static In way(Random random, int port) {
        Stop program = new Stop(any(random, "nginx", "caddy", "docker-proxy", "shop-web", "tunnel cloudflare"),
                random.nextBoolean() ? 443 : 0, "", MapSigns.GREEN, "", 1);
        From from = any(random, From.INTERNET, From.HOUSE, From.MEMBERS, From.SERVER);
        if (from == From.SERVER) {
            return new In(from, "", MapSigns.DIM, Gate.NONE, "", List.of(program), List.of(), port, 1);
        }
        Gate gate = any(random, Gate.values());
        String says = switch (gate) {
            case NONE, UNREAD -> "";
            case PASSES -> any(random, "autorisé · règle 2", "rule 12 lets it in");
            case SOME -> any(random, "seulement 203.0.113.44 · reste : 3 h", "only 192.168.1.0/24", "seulement 203.0.113.44");
            case SHUT -> any(random, "aucune règle ne l'ouvre", "no rule lets it in", "fermé par la règle 14");
        };
        String place = any(random, "internet", "réseau local", "tailscale", "private network wg0");
        if (random.nextBoolean()) {
            return new In(from, place, MapSigns.MAGENTA, gate, says, List.of(), List.of(), port, 1);
        }
        List<Site> sites = new ArrayList<>();
        for (int i = random.nextInt(6); i > 0; i--) {
            sites.add(new Site(any(random, "a.example", "shop.example.com", "www.shop-invoices.example.com",
                    "administration.shop.example.com"), ""));
        }
        return new In(from, place, MapSigns.MAGENTA, gate, says, List.of(program), sites, port, 1);
    }

    @SafeVarargs
    private static <T> T any(Random random, T... all) {
        return all[random.nextInt(all.length)];
    }
}
