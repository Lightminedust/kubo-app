package com.kubo.ui.look;

import com.kubo.ui.look.Saying.Mood;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** In which order the picture says things, and how often. */
class SpeechTest {

    private static Saying saying(String key, Mood mood) {
        return new Saying(key, mood, key, "", null);
    }

    private static final Saying FINE = saying("fine", Mood.CALM);
    private static final Saying TASK = saying("task", Mood.CALM);
    private static final Saying DISK = saying("disk", Mood.LOOK);
    private static final Saying DOWN = saying("down", Mood.FIX);
    private static final Saying CAME = saying("came", Mood.NEWS);

    /** What it says in so many seconds, one after the other. */
    private static List<String> said(Speech speech, double seconds) {
        List<String> all = new ArrayList<>();
        Saying last = speech.now() == null ? null : speech.now().its();
        for (double at = 0; at < seconds; at += 0.1) {
            speech.step(0.1, true);
            Saying now = speech.now() == null ? null : speech.now().its();
            if (now != null && now != last) {
                all.add(now.key());
            }
            last = now;
        }
        return all;
    }

    @Test
    void withNothingToSayItSaysNothing() {
        Speech speech = new Speech();
        assertEquals(List.of(), said(speech, 30));
        assertNull(speech.now());
    }

    @Test
    void whatBrokeComesFirstThenWhatHappenedThenTheRest() {
        Speech speech = new Speech();
        speech.tell(CAME);
        assertTrue(speech.know(List.of(FINE, TASK), List.of(DOWN, DISK)));
        assertEquals(List.of("down", "came", "disk", "fine", "task"), said(speech, 59));
        assertFalse(speech.know(List.of(FINE, TASK), List.of(DOWN, DISK)), "all of it was told");
    }

    @Test
    void whatIsWrongComesBackLessOftenThanTheRest() {
        Speech speech = new Speech();
        speech.know(List.of(FINE, TASK), List.of(DISK));
        List<String> all = said(speech, 400);
        assertEquals("disk", all.get(0));
        long wrong = all.stream().filter("disk"::equals).count();
        assertTrue(wrong >= 3 && wrong <= all.size() / 3 + 1, all.toString());
        for (int i = 1; i < all.size(); i++) {
            assertFalse(all.get(i).equals(all.get(i - 1)), "the same twice in a row: " + all);
        }
    }

    @Test
    void whatHappensWaitsForNothingThatIsOnlySaid() {
        Speech speech = new Speech();
        speech.know(List.of(FINE), List.of());
        said(speech, 2);
        assertEquals("fine", speech.now().its().key());
        speech.tell(CAME);
        speech.tell(CAME);
        assertEquals(List.of("came"), said(speech, 2.5));
        assertEquals(List.of("fine"), said(speech, 20), "told once, however often it was told of");
    }

    @Test
    void newTroubleIsSaidAtOnceAndGoesOnceRepaired() {
        Speech speech = new Speech();
        speech.know(List.of(FINE), List.of());
        said(speech, 3);
        assertTrue(speech.know(List.of(FINE), List.of(DOWN)));
        assertEquals(List.of("down"), said(speech, 2.5));
        assertFalse(speech.know(List.of(FINE), List.of()));
        said(speech, 0.3);
        assertNull(speech.now(), "it is no longer said");
        assertTrue(speech.know(List.of(FINE), List.of(DOWN)), "and is said again when it comes back");
    }

    @Test
    void whatTheChecksFindOfItAfterwardsIsNotToldAgain() {
        Speech speech = new Speech();
        speech.know(List.of(FINE), List.of());
        speech.tell(new Saying("failed", Mood.FIX, "shop-api failed", "at 14:32", List.of("shop-api"), null));
        Saying both = new Saying("wrong services", Mood.FIX, "2 services failed", "shop-api, shop-mail", null);
        assertFalse(speech.know(List.of(FINE), List.of(both)), "it is told already, or about to be");
        assertEquals(List.of("failed", "fine"), said(speech, 24));
        assertTrue(said(speech, 120).contains("wrong services"), "it comes in its turn");
        speech.know(List.of(FINE), List.of());
        assertTrue(speech.know(List.of(FINE), List.of(both)), "and is new when it comes back");
    }

    @Test
    void whenTooMuchHappensAtOnceWhatMattersLeastIsDropped() {
        Speech speech = new Speech();
        speech.tell(DOWN);
        speech.tell(CAME);
        for (int i = 0; i < 6; i++) {
            speech.tell(saying("runs " + i, Mood.GOOD));
        }
        assertEquals(List.of("down", "came", "runs 2", "runs 3", "runs 4", "runs 5"), said(speech, 100));
    }

    @Test
    void itStaysWhileItIsPointedAtAndGoesOnWhenAsked() {
        Speech speech = new Speech();
        speech.know(List.of(FINE, TASK), List.of());
        said(speech, 2);
        assertTrue(speech.point(true));
        assertFalse(speech.point(true));
        assertEquals(List.of(), said(speech, 120));
        speech.skip();
        assertEquals(List.of("task"), said(speech, 1));
    }

    @Test
    void whatMattersMostStaysToBeRead() {
        Speech speech = new Speech();
        speech.know(List.of(FINE), List.of(DISK));
        said(speech, 40);
        speech.settle();
        assertEquals("disk", speech.now().its().key());
        assertTrue(speech.now().typed());
        speech.tell(CAME);
        speech.settle();
        assertEquals("came", speech.now().its().key());
    }
}
