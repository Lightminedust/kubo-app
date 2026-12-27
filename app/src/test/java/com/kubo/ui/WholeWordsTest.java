package com.kubo.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** What does not fit says how much more there is, and never stops in the middle of a word. */
class WholeWordsTest {

    private static String in(String said, int letters) {
        return Flow.whole(said, FineSigns.LINE, Flow.width("0".repeat(letters), FineSigns.LINE) + 0.5);
    }

    @Test
    void ofAListTheFirstOnesAndHowManyMore() {
        assertEquals("site, api, worker", in("site, api, worker", 17));
        assertEquals("site, api  +1", in("site, api, worker", 16));
        assertEquals("site  +2", in("site, api, worker", 9));
        assertEquals("", in(null, 9));
    }

    @Test
    void ofAPathItsEndAndOfACommandItsFirstWords() {
        assertEquals("…/postgres/data", in("./docker/files/postgres/data", 17));
        assertEquals("…/data  +1", in("/var/lib/postgresql/data, /etc/shop", 12));
        assertEquals("pg_isready -U …", in("pg_isready -U ${POSTGRES_USER} -d shop", 20));
    }

    @Test
    void aWordThatEndsWithTheLineStaysWhole() {
        double room = Flow.width("0".repeat(12), FineSigns.LINE) + 0.5;
        assertEquals(List.of("stays off", "after a", "reboot"), ClickMap.wrapped("stays off after a reboot", FineSigns.LINE, room - 14, 3, " "));
        assertEquals(List.of("stays off af", "ter"), ClickMap.wrapped("stays off after", FineSigns.LINE, room, 2, "?"));
        assertEquals(List.of("base open to", "everybody"), ClickMap.wrapped("base open to everybody", FineSigns.LINE, room, 2, " "));
    }
}
