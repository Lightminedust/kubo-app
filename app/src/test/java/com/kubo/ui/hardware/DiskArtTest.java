package com.kubo.ui.hardware;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.Smart;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

class DiskArtTest {

    private static final Hardware.Pace WORKS = new Hardware.Pace(4_000_000, 0, 0.2);

    private static Smart says(Smart.Verdict verdict, Smart.Sign... signs) {
        return new Smart(verdict, List.of(signs), 38, 100, -1, -1, -1, null, -1, -1, "");
    }

    @Test
    void aDiskThatIsWellHasNoMark() {
        DiskArt.Life life = DiskArt.Life.of(WORKS, says(Smart.Verdict.GOOD));

        assertTrue(life.works());
        assertEquals(0, life.marks());
        assertFalse(life.cable());
    }

    @Test
    void nothingIsDrawnLostWhileTheDiskWasNotAsked() {
        DiskArt.Life life = DiskArt.Life.of(Hardware.Pace.STILL, null);

        assertFalse(life.works());
        assertFalse(life.asleep());
        assertEquals(0, life.marks());
    }

    @Test
    void aDiskThatSleptAndWorksWasWokenAndIsAskedOnce() {
        Smart sleeps = says(Smart.Verdict.ASLEEP);
        assertTrue(DiskArt.Life.of(Hardware.Pace.STILL, sleeps).asleep());
        assertFalse(DiskArt.Life.of(WORKS, sleeps).asleep());

        Set<String> asked = new HashSet<>();
        Smart.Report slept = new Smart.Report(true, Map.of("sda", sleeps, "sdb", sleeps), Map.of());
        assertFalse(HardwareWatch.wokenSince(slept, Map.of("sda", Hardware.Pace.STILL), asked));
        assertTrue(HardwareWatch.wokenSince(slept, Map.of("sda", WORKS), asked));
        assertFalse(HardwareWatch.wokenSince(slept, Map.of("sda", WORKS), asked), "asked again every five seconds");
        assertTrue(HardwareWatch.wokenSince(slept, Map.of("sda", WORKS, "sdb", WORKS), asked));

        // It said it was awake, slept again, and was woken again.
        assertFalse(HardwareWatch.wokenSince(new Smart.Report(true, Map.of("sda", says(Smart.Verdict.GOOD)), Map.of()),
                Map.of("sda", WORKS), asked));
        assertTrue(HardwareWatch.wokenSince(slept, Map.of("sda", WORKS), asked));
        assertFalse(HardwareWatch.wokenSince(null, Map.of("sda", WORKS), asked));
    }

    @Test
    void theMoreItLostTheMoreMarksButNeverTheWholePlatter() {
        int few = DiskArt.Life.of(WORKS, says(Smart.Verdict.WEAK, new Smart.Sign(Smart.Clue.UNREADABLE, 2))).marks();
        int many = DiskArt.Life.of(WORKS, says(Smart.Verdict.WEAK, new Smart.Sign(Smart.Clue.UNREADABLE, 300),
                new Smart.Sign(Smart.Clue.REPLACED, 40))).marks();
        int all = DiskArt.Life.of(WORKS, says(Smart.Verdict.FAILING, new Smart.Sign(Smart.Clue.UNREADABLE, 9_000_000)))
                .marks();

        assertTrue(few > 0 && few < many, few + " then " + many);
        assertEquals(14, all);
    }

    @Test
    void aDiskThatSaysItIsFailingIsMarkedEvenWithoutACount() {
        assertTrue(DiskArt.Life.of(WORKS, says(Smart.Verdict.FAILING, new Smart.Sign(Smart.Clue.SAYS_SO, 1)))
                .marks() > 0);
    }

    @Test
    void errorsOfTheCableAreNotTheDisks() {
        DiskArt.Life few = DiskArt.Life.of(WORKS, says(Smart.Verdict.GOOD, new Smart.Sign(Smart.Clue.CABLE, 3)));
        DiskArt.Life many = DiskArt.Life.of(WORKS, says(Smart.Verdict.GOOD, new Smart.Sign(Smart.Clue.CABLE, 4_000)));

        assertEquals(0, many.marks());
        assertTrue(many.cable());
        assertFalse(few.cable());
    }
}
