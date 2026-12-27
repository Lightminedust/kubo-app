package com.kubo.docker;

import static com.kubo.docker.Looks.NOW;
import static com.kubo.docker.Looks.box;
import static com.kubo.docker.Looks.id;
import static com.kubo.docker.Looks.look;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Yard;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** One look after the other: what each container is, takes and calls. */
class BoxBookTest {

    private static Looks.One web() {
        return box("shop-web-1", 101).in("shop", "web").of("nginx:1.27").port("0.0.0.0", 443, 80).plug("shop_default", "172.18.0.2", "172.18.0.1")
                .needs("api");
    }

    private static Looks.One api() {
        return box("shop-api-1", 102).in("shop", "api").of("shop/api:1.4").plug("shop_default", "172.18.0.3", "172.18.0.1").needs("db")
                .memory(512_000_000);
    }

    private static Looks.One db() {
        return box("shop-db-1", 103).in("shop", "db").of("postgres:16.3").plug("shop_default", "172.18.0.4", "172.18.0.1").volume("shop_pg-data",
                "/var/lib/postgresql/data");
    }

    @Test
    void readsWhatDockerSaysOfOne() {
        BoxFacts facts = PulseCommands.parse(look(10, List.of(), List.of(),
                api().and("\"version\":\"1.4.2\"").and("\"failing\":3").and("\"said\":\" 502 \\n\"")
                .restarts(2))).facts().get(id("shop-api-1"));
        assertEquals("shop-api-1", facts.name());
        assertEquals("1.4.2", facts.version());
        assertEquals("/srv/shop/compose.yml", facts.place().file());
        assertEquals(List.of("db"), facts.place().needs());
        assertEquals(3, facts.life().failing());
        assertEquals("502", facts.life().healthSaid());
        assertEquals(2, facts.life().restarts());
        assertNull(facts.life().finished(), "the year 1 is never");
        assertTrue(facts.life().comesBack());
        assertEquals(512_000_000, facts.rights().memory());
        assertTrue(facts.log().endless());
        assertFalse(facts.commandsDocker());
        assertTrue(PulseCommands.parse(look(10, List.of(), List.of(), box("portainer", 9).bind("/var/run/docker.sock", "/var/run/docker.sock")))
                .facts()
                .get(id("portainer")).commandsDocker());
    }

    @Test
    void coresAreReadHoweverTheyWereGiven() {
        String line = "7 " + "a".repeat(64) + " bridge {\"name\":\"/one\",\"nano\":0,\"quota\":150000,\"period\":100000}";
        assertEquals(1.5, PulseCommands.facts(line).rights().cores(), 0.001);
        assertEquals(0.5, PulseCommands.facts(line.replace("\"nano\":0", "\"nano\":500000000")).rights().cores(), 0.001);
        assertNull(PulseCommands.facts("Error: no such object"));
        assertNull(PulseCommands.facts("7 a bridge {broken"));
    }

    @Test
    void whatItTakesNeedsTwoLooks() {
        BoxBook book = new BoxBook();
        String id = id("shop-api-1");
        Yard first = book.take(PulseCommands.parse(look(100, List.of(id + " 300000000 100000000 5000000000 100.0"), List.of(), api())), NOW);
        assertEquals(200_000_000, first.box(id).memory(), "what it only keeps to read faster is not what it takes");
        assertTrue(first.box(id).cores() < 0, "how busy it is, is not known yet");
        assertTrue(first.busy() < 0);
        Yard second = book.take(PulseCommands.parse(look(104, List.of(id + " 300000000 100000000 7000000000 104.0"), List.of(), api())),
                NOW.plusSeconds(4));
        assertEquals(0.5, second.box(id).cores(), 0.001, "two seconds of work in four");
        assertEquals(1, second.busy(), 0.001);
        assertEquals(1, book.busy(id).length);
    }

    @Test
    void factsThatDidNotChangeAreNotSentAgain() {
        BoxBook book = new BoxBook();
        book.take(PulseCommands.parse(look(100, List.of(), List.of(), api())), NOW);
        assertEquals("12-34", book.key());
        String again = look(103, List.of(), List.of(), api());
        String without = again.substring(0, again.indexOf("@@facts")) + again.substring(again.indexOf("@@machine"));
        Pulse look = PulseCommands.parse(without);
        assertNull(look.facts());
        assertEquals("/srv/shop/compose.yml", book.take(look, NOW).box(id("shop-api-1")).facts().place().file());
    }

    @Test
    void tellsWhoCallsWhomAndWhoIsOnlySaidTo() {
        BoxBook book = new BoxBook();
        // 172.18.0.3 calls 172.18.0.4 on 5432, twice; somebody of the internet is on the web page; the api calls outside.
        Yard yard = book.take(PulseCommands.parse(look(100, List.of(), List.of("102 out 1538 040012AC 2 0", "103 in 1538 030012AC 2 0",
                "101 in 0050 09007AC6 1 0", "102 out 01BB 0A7100CB 1 0", "102 out 0035 0A7100CB 1 0", "102 out 1F90 0100007F 1 0"), web(), api(),
                db())), NOW);
        BoxTalks talks = yard.talks();
        assertEquals(List.of(new BoxTalks.Call("shop-api-1", "shop-db-1", 5432, 2, 0), new BoxTalks.Call("shop-web-1", "shop-api-1", 0, 0, 0)),
                talks.calls(),
                "what is seen, then what its file says");
        assertEquals(List.of(new BoxTalks.Away("shop-api-1", "203.0.113.10", 443, false, 1, 0)), talks.away(), "names and itself are no news");
        assertEquals(List.of(new BoxTalks.Came("shop-web-1", "198.122.0.9", 80, 1)), talks.came());
        // The page is over: it is remembered, and said to be closed.
        BoxTalks later = book.take(PulseCommands.parse(look(103, List.of(), List.of(), web(), api(), db())), NOW).talks();
        assertEquals(new BoxTalks.Call("shop-api-1", "shop-db-1", 5432, 0, 0), later.calls().get(0));
        assertEquals(0, later.away().get(0).open());
        assertTrue(later.came().isEmpty());
        // One that is gone is forgotten with what it called.
        assertTrue(book.take(PulseCommands.parse(look(106, List.of(), List.of(), web(), api())), NOW).talks().calls().stream()
                .noneMatch(call -> call.to()
                .equals("shop-db-1")));
    }

    @Test
    void oneThatCallsAPortOfTheServerCallsTheOneBehindIt() {
        // 172.17.0.5 calls the gateway on 443, which the web page publishes.
        Yard yard = new BoxBook().take(PulseCommands.parse(look(100, List.of(), List.of("104 out 01BB 010011AC 1 0"), web(),
                box("watch", 104).plug("bridge",
                "172.17.0.5", "172.17.0.1").mode("bridge"))), NOW);
        assertTrue(yard.talks().calls().contains(new BoxTalks.Call("watch", "shop-web-1", 80, 1, 0)), yard.talks().toString());
    }

    @Test
    void whatCouldNotBeHeardThisTimeStaysAsItWas() {
        BoxBook book = new BoxBook();
        book.take(PulseCommands.parse(look(100, List.of(), List.of("102 out 1538 040012AC 2 0"), web(), api(), db())), NOW);
        String deaf = look(103, List.of(), List.of(), web(), api(), db()).replace("@@heard\n", "");
        assertEquals(2, book.take(PulseCommands.parse(deaf), NOW).talks().calls().get(0).open());
    }

    @Test
    void groupsThemByStackAndKnowsTheVolumes() {
        Yard yard = Looks.yard(web(), api(), db(), box("kuma", 105).mode("bridge"));
        assertEquals(List.of("shop", ""), List.copyOf(yard.stacks().keySet()));
        assertEquals("kuma", yard.of("").get(0).called());
        Box db = yard.named("shop-db-1");
        assertEquals("db", db.called());
        assertTrue(db.database());
        assertEquals("16.3", db.version());
        assertEquals("shop_pg-data", db.data().get(0).volume());
        assertEquals(-1, yard.size("shop_pg-data"), "not measured is not empty");
        assertEquals(1, yard.named("shop-web-1").doors().size());
        assertEquals(Instant.parse("2026-12-20T12:00:00Z"), yard.at());
    }
}
