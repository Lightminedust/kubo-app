package com.kubo.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Voice;
import com.kubo.model.network.Voice.Beat;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** What the last minute between two programs says of how they talk. */
class VoiceTest {

    /** These are the last ones; nobody was listening before. */
    private static Voice voice(int open, int met, double quiet, Beat... last) {
        List<Beat> beats = new ArrayList<>(Collections.nCopies(Voice.BEATS - last.length, Beat.UNHEARD));
        beats.addAll(List.of(last));
        return new Voice(open, met, beats, quiet);
    }

    @Test
    void whatIsSaidNowIsWhatWentThroughLately() {
        Voice voice = voice(1, 1, 0, new Beat(9000, 9000, 0), new Beat(100, 0, 0), new Beat(200, 0, 0), new Beat(0, 0, 0),
                new Beat(0, 50, 0), new Beat(200, 0, 0));
        assertEquals(100, voice.asked(), "the last ten seconds");
        assertEquals(10, voice.answered());
        assertTrue(voice.talks());
    }

    @Test
    void silenceIsNotTheSameAsNotHavingListened() {
        Voice unheard = voice(1, 1, -1);
        assertEquals(-1, unheard.asked());
        assertFalse(unheard.talks());
        Voice silent = voice(1, 1, 12, new Beat(0, 0, 0));
        assertEquals(0, silent.asked());
        assertFalse(silent.talks());
    }

    @Test
    void shortCallsAreThoseNobodyCouldListenTo() {
        assertTrue(voice(0, 0, -1, new Beat(-1, -1, 1)).calls(), "one that was over before anybody looked");
        assertFalse(voice(1, 3, 0, new Beat(10, 10, 2)).calls(), "both of them were heard while they were open");
        assertTrue(voice(1, 1, 0, new Beat(10, 10, 4), new Beat(10, 10, 5)).calls());
        assertEquals(9, voice(1, 1, 0, new Beat(10, 10, 4), new Beat(10, 10, 5)).ended());
    }

    @Test
    void severalProgramsDrawnAsOneTalkTogether() {
        Voice both = voice(2, 2, 8, new Beat(100, 10, 1), new Beat(50, 0, 0)).and(voice(1, 4, 3, Beat.UNHEARD,
                new Beat(5, 5, 2)));
        assertEquals(3, both.open());
        assertEquals(6, both.met());
        assertEquals(3, both.quiet(), "whoever spoke last");
        assertEquals(new Beat(100, 10, 1), both.beats().get(Voice.BEATS - 2), "one of them was heard");
        assertEquals(new Beat(55, 5, 2), both.beats().get(Voice.BEATS - 1));
        assertFalse(both.beats().get(0).heard());
        assertEquals(8, voice(1, 1, 8).and(voice(0, 0, -1)).quiet());
    }
}
