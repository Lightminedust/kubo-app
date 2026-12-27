package com.kubo.databases.make;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.NewStore.Home;
import com.kubo.docker.Jobs;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** What is asked of a new database, one thing after the other, and what is said of it. */
class MakingTest {

    private static final Ground GROUND = new Ground(new DockerStatus(DockerStatus.Availability.USABLE, "28.1", false), Stack.Tool.PLUGIN, Yard.EMPTY,
            List.of("shop", "mongo"),
            Set.of(22, 5432), Set.of("redis_redis-data"), "/home/deploy", false);

    private static Making making(Flavour flavour) {
        return new Making(GROUND, flavour);
    }

    private static Home shop() {
        Stack stack = new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yaml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN, List.of(),
                "", List.of());
        return new Home(stack, List.of(new Jobs.Text("/srv/shop/compose.yaml",
                "services:\n  postgres:\n    image: postgres:16\n  api:\n    image: acme/api:1\n")),
                new Jobs.Text("/srv/shop/.env", null), false);
    }

    @Test
    void whatNobodyChoseFollows() {
        Making its = making(Flavour.POSTGRES);
        assertEquals("/home/deploy/postgres", its.folder());
        assertEquals(5433, its.asked().port());
        assertTrue(its.wrong().isEmpty());
        its.project("my-orders");
        assertEquals("/home/deploy/my-orders", its.folder());
        assertEquals("my_orders", its.asked().base());
        assertEquals("my_orders", its.asked().user());
        assertTrue(its.store().draft().text(0).contains("POSTGRES_DB: my_orders"));
        its.base("ledger");
        its.project("books");
        assertEquals("ledger", its.asked().base());
        its.folder("/opt/books");
        its.project("library");
        assertEquals("/opt/books", its.folder());
    }

    @Test
    void anotherEngineTakesAnotherNameAndPort() {
        Making its = making(Flavour.POSTGRES);
        its.flavour(Flavour.MONGO);
        assertEquals("mongo-2", its.project());
        assertEquals(27_017, its.asked().port());
        assertTrue(its.wrong().isEmpty(), its.wrong().toString());
        its.flavour(Flavour.REDIS);
        // A volume of that name waits there.
        assertEquals("redis-2", its.project());
        assertTrue(its.store().draft().text(0).contains("redis-server --requirepass ${REDIS_PASSWORD}"));
        its.flavour(Flavour.MYSQL);
        assertFalse(its.asked().root().isEmpty());
        assertFalse(its.asked().base().isEmpty());
        its.project("notes");
        its.flavour(Flavour.MARIADB);
        assertEquals("notes", its.project());
    }

    @Test
    void whatIsWrongIsSaidWhereItIs() {
        Making its = making(Flavour.MYSQL);
        its.project("Shop 2");
        assertEquals(Set.of(Part.NAME, Part.FOLDER), its.wrong().keySet());
        its.project("shop");
        assertEquals(Set.of(Part.NAME), its.wrong().keySet());
        its.project("fine");
        assertTrue(its.wrong().isEmpty());
        its.user("root");
        its.base("mysql");
        its.ask(its.asked().password("a b"));
        assertEquals(Set.of(Part.USER, Part.BASE, Part.PASSWORD), its.wrong().keySet());
        its.user("fine");
        its.base("fine");
        its.ask(its.asked().password("long-enough").reach(Reach.EVERYBODY, 22));
        assertEquals(Set.of(Part.REACH), its.wrong().keySet());
        assertEquals(23, its.another());
        its.ask(its.asked().reach(Reach.PROJECT, 22));
        assertTrue(its.wrong().isEmpty());
        its.ask(its.asked().memory(1L << 30).knob(Knob.CACHE, "2048"));
        assertEquals(Set.of(Part.KNOBS), its.wrong().keySet());
        its.ask(its.asked().knob(Knob.CACHE, "a lot"));
        assertEquals(Set.of(Part.KNOBS), its.wrong().keySet());
        // What cannot be written leaves the files as they were.
        assertTrue(its.store().draft().text(0).contains("2048M"));
        its.ask(its.asked().knob(Knob.CACHE, "").folder("data"));
        assertEquals(Set.of(Part.DATA), its.wrong().keySet());
    }

    @Test
    void whatAnImageBringsIsTurnedOn() {
        Making its = making(Flavour.POSTGRES);
        its.start("select 1;\n");
        its.ask(its.asked().version(Extra.VECTOR, "pg18"));
        assertEquals("create extension if not exists vector;\nselect 1;\n", its.start());
        its.ask(its.asked().version(Extra.PLACES, "18-3.6"));
        assertEquals("create extension if not exists postgis;\nselect 1;\n", its.start());
        its.flavour(Flavour.MARIADB);
        assertEquals("select 1;\n", its.start());
    }

    @Test
    void whatWasTypedGoesAlongWithItsProject() {
        Making its = making(Flavour.POSTGRES);
        its.type(0, its.store().draft().text(0).replace("    restart: unless-stopped\n", "    restart: always\n    shm_size: 256mb\n"));
        its.project("orders");
        assertEquals("orders", its.store().home().stack().name());
        assertTrue(its.store().draft().text(0).contains("shm_size: 256mb"));
        assertTrue(its.store().draft().text(0).contains("restart: always"));
        assertEquals("orders", its.asked().base());
        assertTrue(its.store().draft().text(0).contains("POSTGRES_DB: orders"));
        assertTrue(its.store().draft().env().contains(its.asked().password()));
        its.type(0, "services: {}\n");
        assertTrue(its.store().lost());
    }

    @Test
    void inAProjectThatIsThere() {
        Making its = making(Flavour.POSTGRES);
        its.into(shop());
        assertEquals("postgres-2", its.asked().service());
        assertEquals("shop", its.asked().base());
        assertEquals(Reach.PROJECT, its.asked().reach());
        assertTrue(its.wrong().isEmpty(), its.wrong().toString());
        its.ask(its.asked().users(List.of("api")));
        assertTrue(its.store().draft().text(0).contains("DATABASE_URL"));
        its.ask(its.asked().service("api"));
        assertEquals(Set.of(Part.NAME), its.wrong().keySet());
        its.into(null);
        assertTrue(its.own());
        assertEquals("postgres", its.project());
        assertEquals("postgres", its.asked().service());
        assertTrue(its.asked().users().isEmpty());
        assertNull(its.refused());
    }
}
