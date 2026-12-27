package com.kubo.databases;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.databases.Elsewhere.Place;
import com.kubo.databases.Store.Kind;
import org.junit.jupiter.api.Test;

class ElsewhereTest {

    @Test
    void anAddressAsItIsPasted() {
        Place its = Elsewhere.of("rediss://default:p%40ss@cache.example.net:6390/2", Kind.POSTGRES);
        assertEquals(Kind.REDIS, its.kind());
        assertEquals("cache.example.net", its.host());
        assertEquals(6390, its.port());
        assertTrue(its.encrypted());
        assertFalse(its.trusting());
        assertEquals("default", its.user());
        assertEquals("p@ss", its.password());
        assertFalse(its.toString().contains("p@ss"));
        Place older = Elsewhere.of("redis://word@cache.example.net", null);
        assertEquals("word", older.password());
        assertEquals(6379, older.port());
        assertEquals(Kind.POSTGRES, Elsewhere.of("postgresql://shop:x@db.example.net/shop?sslmode=require", null).kind());
    }

    @Test
    void aSetOfServersUnderOneName() {
        Place its = Elsewhere.of("mongodb+srv://nell:p@ss@shop.ab1cd.db.example.net/?retryWrites=true", null);
        assertEquals("shop.ab1cd.db.example.net", its.host());
        assertEquals("nell", its.user());
        // Not written as it should be, and pasted all the same.
        assertEquals("p@ss", its.password());
        assertTrue(its.encrypted() && its.more().named());
        assertEquals("mongodb+srv://shop.ab1cd.db.example.net", its.typed());
        assertEquals("", its.more().by());
        Place blank = Elsewhere.of("mongodb+srv://nell:<db_password>@shop.ab1cd.db.example.net/", null);
        assertEquals("", blank.password());
        Place some = Elsewhere.of("mongodb://nell:x@a.example.net:27017,b.example.net,c.example.net:27019/shop?replicaSet=rs0&authSource=admin",
                null);
        assertEquals(java.util.List.of("b.example.net:27017", "c.example.net:27019"), some.more().others());
        assertEquals("admin", some.more().by());
        assertEquals("a.example.net:27017,b.example.net:27017,c.example.net:27019", some.typed());
        assertEquals("shop", Elsewhere.of("mongodb://nell:x@a.example.net/shop", null).more().by());
    }

    /** What was kept before a set had a name of its own is still read. */
    @Test
    void whatWasKeptBeforeIsStillRead() throws java.io.IOException {
        Place its = new com.fasterxml.jackson.databind.ObjectMapper().readValue("""
                {"kind":"MONGO","host":"a.example.net","port":27017,"encrypted":false,"trusting":false,"user":"","password":"","base":"",
                "here":false,"name":""}""", Place.class);
        assertEquals(Elsewhere.More.NONE, its.more());
    }

    @Test
    void aNameAloneIsOfTheKindThatIsChosen() {
        Place its = Elsewhere.of("db.example.net:5433", Kind.POSTGRES);
        assertEquals(Kind.POSTGRES, its.kind());
        assertEquals(5433, its.port());
        assertEquals(27017, Elsewhere.of("mongo.example.net", Kind.MONGO).port());
        assertNull(Elsewhere.of("", Kind.REDIS));
        assertNull(Elsewhere.of("https://example.net/page", Kind.REDIS));
    }
}
