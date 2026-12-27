package com.kubo.ui.servers;

import com.kubo.ui.servers.Folding.One;
import com.kubo.ui.servers.Folding.Size;
import com.kubo.ui.servers.Folding.Stand;
import com.kubo.ui.servers.Folding.Try;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoldingTest {

    private static One one(String name, String... work) {
        return one(name, false, false, work);
    }

    private static One one(String name, boolean uses, boolean used, String... work) {
        return new One(name, name, "internet", false, uses, used, Set.of(work));
    }

    /** What stands together in the first of the tries that is like this. */
    private static List<List<String>> together(List<Try> tries, Size size) {
        return tries.stream().filter(one -> one.size() == size).findFirst().orElseThrow().stands().stream()
                .map(Stand::ids).toList();
    }

    private static List<List<String>> together(Try one) {
        return one.stands().stream().map(Stand::ids).toList();
    }

    @Test
    void theNumberOfANameIsNotPartOfWhatItIsCalled() {
        Map.of("web-01", "web", "web01", "web", "db-b", "db", "shop_api_3", "shop_api", "web-01.example.com", "web",
                "10.0.0.12", "10.0.0", "web", "", "nas", "", "k8s", "", "42", "").forEach((name, stem) ->
                assertEquals(stem, Folding.stem(name), name));
        assertEquals("", Folding.stem(""));
        assertEquals("shop-web", Folding.stem("shop-web-12"));
    }

    @Test
    void theSecondComesBeforeTheTenth() {
        assertTrue(Folding.compare("web-2", "web-10") < 0);
        assertTrue(Folding.compare("web-10", "web-2") > 0);
        assertTrue(Folding.compare("api-1", "web-1") < 0);
        assertEquals(0, Folding.compare("web-1", "web-1"));
        assertTrue(Folding.compare("web", "web-1") < 0);
        assertNotEquals(0, Folding.compare("web-1", "web-01"), "two names are never the same one");
        assertTrue(Folding.compare("node-99999999999999999999", "node-100000000000000000000") < 0);
    }

    @Test
    void aFewHaveEachTheirOwnAsLongAsThereIsRoom() {
        List<One> all = List.of(one("web-01", "nginx"), one("web-02", "nginx"), one("web-03", "nginx"),
                one("db-01", "postgresql"));
        List<Try> tries = Folding.tries(all, 12);

        assertEquals(Size.WHOLE, tries.get(0).size());
        assertEquals(List.of(List.of("web-01"), List.of("web-02"), List.of("web-03"), List.of("db-01")),
                together(tries.get(0)));
        assertEquals(List.of(List.of("web-01", "web-02", "web-03"), List.of("db-01")), together(tries.get(1)));
        assertEquals(Size.WHOLE, tries.get(1).size(), "said once, and in full, before anything is left out");
        Stand web = tries.get(1).stands().get(0);
        assertEquals("web", web.title());
        assertTrue(web.same() && web.many());
        assertEquals("+web-01", web.id());
        assertEquals("db-01", tries.get(1).stands().get(1).id(), "one alone is called by itself");
    }

    @Test
    void ofManyServersTheOnesAlikeStandTogetherFromTheStart() {
        List<One> all = new ArrayList<>(IntStream.rangeClosed(1, 6).mapToObj(i -> one("web-" + i, "nginx")).toList());
        all.addAll(List.of(one("db-1", "postgresql"), one("db-2", "postgresql"), one("mail", "postfix")));
        List<Try> tries = Folding.tries(all, 12);
        assertEquals(List.of(List.of("web-1", "web-2", "web-3", "web-4", "web-5", "web-6"), List.of("db-1", "db-2"),
                List.of("mail")), together(tries.get(0)));
    }

    @Test
    void whatIsCalledAlikeAndDoesSomethingElseIsNotTheSame() {
        List<One> all = List.of(one("srv-1", "nginx", "php-fpm"), one("srv-2", "postgresql"),
                one("srv-3", "nginx", "php-fpm"), new One("srv-4", "srv-4", "internet", false, false, false, null));
        List<Try> tries = Folding.tries(all, 12);
        assertEquals(List.of(List.of("srv-1", "srv-3", "srv-4"), List.of("srv-2")), together(tries.get(1)),
                "one nobody read is taken by its name");

        // Where there is no room for more, they stand together, and none answers for the others.
        List<Stand> last = tries.stream().map(Try::stands).filter(stands -> stands.size() == 1).findFirst()
                .orElseThrow();
        assertEquals(List.of("srv-1", "srv-2", "srv-3", "srv-4"), last.get(0).ids());
        assertEquals("srv", last.get(0).title());
        assertFalse(last.get(0).same());
    }

    @Test
    void whatHasSomethingOfItsOwnOnTheMapStandsByItself() {
        One linked = new One("web-02", "web-02", "internet", true, false, false, Set.of("nginx"));
        One elsewhere = new One("web-03", "web-03", "10.0.0.0/24", false, false, false, Set.of("nginx"));
        List<One> all = List.of(one("web-01", "nginx"), linked, elsewhere, one("web-04", "nginx"));
        for (Try one : Folding.tries(all, 12)) {
            assertTrue(together(one).contains(List.of("web-02")), "a bridge or a link is of one server");
            assertTrue(together(one).contains(List.of("web-03")), "and a line goes one way");
        }
        assertTrue(together(Folding.tries(all, 12), Size.SMALL).contains(List.of("web-01", "web-04"))
                || together(Folding.tries(all, 12), Size.SMALL).contains(List.of("web-01")));
    }

    @Test
    void theOnesNothingTiesToAnotherAreGatheredBeforeTheOthers() {
        List<One> all = List.of(one("lb", true, false, "haproxy"), one("api", true, true, "node"),
                one("pg", false, true, "postgresql"), one("cache", false, true, "redis"), one("mail", "postfix"),
                one("git", "gitea"), one("ci", "drone"));
        List<List<List<String>>> tried = Folding.tries(all, 12).stream().filter(one -> one.size() == Size.SMALL)
                .map(FoldingTest::together).toList();

        List<List<String>> rest = List.of(List.of("lb"), List.of("api"), List.of("pg"), List.of("cache"),
                List.of("ci", "git", "mail"));
        List<List<String>> tiers = List.of(List.of("lb"), List.of("api"), List.of("cache", "pg"),
                List.of("ci", "git", "mail"));
        assertTrue(tried.contains(rest));
        assertTrue(tried.indexOf(rest) < tried.indexOf(tiers), "then the ones that only serve others, apart from them");
        List<List<String>> whole = List.of(List.of("api", "cache", "ci", "git", "lb", "mail", "pg"));
        assertTrue(tried.indexOf(tiers) < tried.indexOf(whole), "and at last everything there is");
    }

    @Test
    void whatIsMoreThanACabinetHoldsIsSplitUnderOneTitle() {
        List<One> all = IntStream.rangeClosed(1, 20).mapToObj(i -> one("web-" + i, "nginx")).toList();
        List<Stand> stands = Folding.tries(all, 8).get(0).stands();
        assertEquals(3, stands.size());
        assertEquals(Set.of("web"), Set.copyOf(stands.stream().map(Stand::title).toList()));
        assertEquals(List.of("web-1", "web-2", "web-3", "web-4", "web-5", "web-6"), stands.get(0).ids(),
                "by their numbers");
        assertEquals("web-20", stands.get(2).ids().get(stands.get(2).ids().size() - 1));
    }

    @Test
    void nobodyIsLostAndNobodyStandsTwice() {
        Random random = new Random(7);
        String[] names = {"web-", "db-", "api", "10.0.0.", "nas", "mail-", ""};
        for (int turn = 0; turn < 400; turn++) {
            List<One> all = new ArrayList<>();
            int count = random.nextInt(40);
            for (int i = 0; i < count; i++) {
                all.add(new One("s" + i, names[random.nextInt(names.length)] + (random.nextInt(3) == 0 ? "" : i),
                        "road" + random.nextInt(3), random.nextInt(6) == 0, random.nextBoolean(), random.nextBoolean(),
                        random.nextInt(4) == 0 ? null : Set.of("p" + random.nextInt(3))));
            }
            int most = 4 + random.nextInt(20);
            List<String> ids = all.stream().map(One::id).sorted().toList();
            List<Try> tries = Folding.tries(all, most);
            assertFalse(tries.isEmpty());
            for (Try one : tries) {
                String which = "turn " + turn + ", " + one;
                assertEquals(ids, one.stands().stream().flatMap(stand -> stand.ids().stream()).sorted().toList(), which);
                assertEquals(one.stands().size(), one.stands().stream().map(Stand::id).distinct().count(), which);
                for (Stand stand : one.stands()) {
                    List<One> here = all.stream().filter(server -> stand.ids().contains(server.id())).toList();
                    assertTrue(stand.ids().size() <= most, which);
                    assertEquals(1, here.stream().map(One::road).distinct().count(), which);
                    assertTrue(!stand.many() || here.stream().noneMatch(One::alone), which);
                    assertTrue(!stand.many() || stand.title().isEmpty()
                            || here.stream().allMatch(server -> Folding.stem(server.name()).equals(stand.title())), which);
                }
            }
        }
    }
}
