package com.kubo.ui.connection;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.connection.Road;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.ui.connection.WayPlan.Band;
import com.kubo.ui.connection.WayPlan.Net;
import com.kubo.ui.connection.WayPlan.Size;
import com.kubo.ui.connection.WayPlan.Spot;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Where the servers stand on the map of the connection page, and the pictures and paths of the keys. */
class WayPlanTest {

    private static final Road HOUSE = new Road(Road.Kind.HOUSE, "192.168.1.0/24", "", "192.168.1.23", "");
    private static final Road INTERNET = new Road(Road.Kind.INTERNET, "", "", "192.168.1.23", "");

    private static Way way(String host, Road road, String jump, long used) {
        return new Way(host, Way.Sort.SAVED, host, SshTarget.parse("deploy@" + host), true, "key", true, false, jump, used, road, false, null, null);
    }

    private static List<Way> many(int many) {
        List<Way> all = new ArrayList<>();
        for (int i = 0; i < many; i++) {
            all.add(i % 7 == 6 ? way("10.0.0." + i, new Road(Road.Kind.ELSEWHERE, "", "", "", ""), "deploy@server-0", i)
                    : way("server-" + i, i % 3 == 1 ? HOUSE : INTERNET, "", i));
        }
        return all;
    }

    private static List<Spot> spots(WayPlan plan) {
        return plan.bands().stream().flatMap(band -> band.spots().stream()).toList();
    }

    @Test
    void eachServerHasItsPlaceOnceAndNoneLiesOnAnother() {
        for (int servers : new int[]{0, 1, 2, 5, 9, 16, 40, 60}) {
            for (double w : new double[]{540, 846, 1300}) {
                WayPlan plan = WayPlan.of(many(servers), new Net(Road.Kind.HOUSE, "192.168.1.0/24"), w, 560);
                List<Spot> all = spots(plan);
                String said = servers + " in " + w;
                assertEquals(servers, all.stream().map(one -> one.way().id()).distinct().count(), said);
                assertEquals(servers, all.size(), said);
                for (int i = 0; i < all.size(); i++) {
                    Spot one = all.get(i);
                    assertTrue(one.x() >= 0 && one.x() + one.wide() <= w + 0.5, said);
                    assertTrue(one.top() >= WayPlan.FIRST && one.bottom() <= plan.fresh(), said);
                    for (Spot other : all.subList(i + 1, all.size())) {
                        boolean apart = one.bottom() <= other.top() + 0.5 || other.bottom() <= one.top() + 0.5
                                || one.x() + one.wide() <= other.x() + 0.5 || other.x() + other.wide() <= one.x() + 0.5;
                        assertTrue(apart, said + ": " + one.way().id() + " on " + other.way().id());
                    }
                }
                double last = 0;
                for (Band band : plan.bands()) {
                    assertTrue(band.y() - 17 >= last, said);
                    last = band.spots().stream().mapToDouble(Spot::bottom).max().orElse(band.y());
                }
            }
        }
    }

    @Test
    void oneReachedThroughAnotherStandsUnderIt() {
        WayPlan plan = WayPlan.of(List.of(way("10.0.0.12", INTERNET, "deploy@front", 9), way("front", INTERNET, "", 1),
                way("deeper", INTERNET, "deploy@10.0.0.12", 2)), null, 846, 560);
        Band band = plan.bands().get(0);
        assertEquals(List.of("front", "10.0.0.12", "deeper"), band.spots().stream().map(one -> one.way().id()).toList());
        assertEquals(List.of(-1, 0, 1), band.spots().stream().map(Spot::from).toList(), "each under the one it is reached from");
        assertEquals(List.of(0, 1, 2), band.spots().stream().map(Spot::deep).toList());
    }

    @Test
    void oneBehindSeveralStandsUnderTheLastOfThem() {
        WayPlan plan = WayPlan.of(List.of(way("front", INTERNET, "", 1), way("inner", INTERNET, "deploy@front", 1),
                way("db", INTERNET, "deploy@front,deploy@inner", 9), way("side", INTERNET, "deploy@front", 2)), null, 846, 560);
        Band band = plan.bands().get(0);
        assertEquals(List.of("front", "inner", "db", "side"), band.spots().stream().map(one -> one.way().id()).toList());
        assertEquals(List.of(-1, 0, 1, 0), band.spots().stream().map(Spot::from).toList());
    }

    @Test
    void aLongChainNeverRunsOutOfTheMap() {
        List<Way> all = new ArrayList<>(List.of(way("s0", INTERNET, "", 0)));
        for (int i = 1; i < 8; i++) {
            all.add(way("s" + i, INTERNET, "deploy@s" + (i - 1), i));
        }
        List<Spot> spots = spots(WayPlan.of(all, null, 846, 900));
        assertEquals(8, spots.size());
        assertEquals(WayPlan.DEEPEST, spots.stream().mapToInt(Spot::deep).max().orElse(0));
        spots.forEach(one -> assertEquals(one.deep(), one.from() < 0 ? 0 : spots.get(one.from()).deep() + 1, one.way().id()));
    }

    @Test
    void twoThatGoThroughEachOtherAreStillDrawn() {
        List<Spot> all = spots(WayPlan.of(List.of(way("a", INTERNET, "deploy@b", 1), way("b", INTERNET, "deploy@a", 2)), null, 846, 560));
        assertEquals(2, all.size());
    }

    @Test
    void aFewAreWholeAndManyBecomeSmall() {
        assertEquals(Size.WHOLE, spots(WayPlan.of(many(2), null, 846, 560)).get(0).size());
        List<Spot> all = spots(WayPlan.of(many(60), null, 846, 560));
        assertTrue(all.stream().anyMatch(one -> one.size() == Size.SMALL));
        // The ones used last keep a line of their own.
        assertFalse(all.stream().filter(one -> one.way().used() >= 57).anyMatch(one -> one.size() == Size.SMALL));
    }

    @Test
    void theNetworkOfThisComputerIsThereWithNoServerOnIt() {
        Net house = new Net(Road.Kind.HOUSE, "192.168.1.0/24");
        assertEquals(List.of(house), WayPlan.of(List.of(), house, 846, 560).bands().stream().map(Band::net).toList());
        assertEquals(1, WayPlan.of(List.of(way("nas", HOUSE, "", 1)), house, 846, 560).bands().size());
        assertEquals(List.of(), WayPlan.of(List.of(), null, 846, 560).bands());
    }

    /** As {@code ssh-keygen -lv} drew it. */
    @Test
    void theKeyHasThePictureOpenSshDraws() {
        assertArrayEquals(new String[]{"  o.             ", " o .       o .   ", ". o .   . . o .  ", "++ o . o = o .   ", "*o+ o . S + . .  ",
                ".*==E. + +   o   ", "=.==o     o   .  ", "oB  ..     .     ", "X=o              "},
                KeyArt.lines("SHA256:lmx5PkDfT4TYioKjuma+U/YAdjDFK+4sLgXoYsPw83A"));
        assertNull(KeyArt.of("MD5:00:11"));
        assertNull(KeyArt.of("SHA256:short"));
    }

    @Test
    void aPathOfTheHomeFolderIsSaidShortAndFoundAgain() {
        String key = Path.of(System.getProperty("user.home"), ".ssh", "id_shop").toString();
        assertEquals("~/.ssh/id_shop", KeysSheet.home(key));
        assertEquals(key, KeysSheet.path("~/.ssh/id_shop"));
        String away = Path.of(System.getProperty("user.home") + "-old", "id_shop").toString();
        assertEquals(away, KeysSheet.home(away));
        assertEquals(away, KeysSheet.path(away));
        assertTrue(KeysSheet.same(key, Path.of(System.getProperty("user.home"), ".ssh", "..", ".ssh", "id_shop").toString()));
        assertFalse(KeysSheet.same("", ""));
    }
}
