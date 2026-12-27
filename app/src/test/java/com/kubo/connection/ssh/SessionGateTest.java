package com.kubo.connection.ssh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionGateTest {

    @Test
    void commandsBeyondTheLimitWaitForAPlace() throws Exception {
        SessionGate gate = new SessionGate(2);
        assertTrue(gate.enter(10));
        assertTrue(gate.enter(10));
        assertFalse(gate.enter(50), "a third waits, and gives up after its time");
        gate.leave();
        assertTrue(gate.enter(10));
    }

    @Test
    void aRefusalTeachesTheServersNumberAndCalmGrowsItBack() throws Exception {
        SessionGate gate = new SessionGate(6);
        gate.enter(10);
        gate.enter(10);
        gate.enter(10);
        // The fourth was refused by the server: three open is what it takes.
        gate.enter(10);
        gate.leave();
        gate.refused();
        assertEquals(3, gate.limit());
        assertFalse(gate.enter(20));

        // Nothing open and still refused: the server's places are taken by something else; one at a time.
        SessionGate busy = new SessionGate(6);
        busy.enter(10);
        busy.leave();
        busy.refused();
        assertEquals(1, busy.limit());

        // A long run at the limit without a refusal: one more place.
        SessionGate calm = new SessionGate(4);
        calm.enter(10);
        calm.enter(10);
        calm.enter(10);
        calm.leave();
        calm.refused();
        assertEquals(2, calm.limit());
        for (int i = 0; i < 40; i++) {
            calm.opened(false);
        }
        assertEquals(3, calm.limit());
    }

    @Test
    void whatScreensReadByThemselvesLeavesRoomForWhatIsClicked() throws InterruptedException {
        SessionGate gate = new SessionGate(6);
        for (int i = 0; i < 4; i++) {
            assertTrue(gate.enter(10, true));
        }
        assertFalse(gate.enter(10, true), "a fifth reading waits");
        assertTrue(gate.enter(10, false));
        assertTrue(gate.enter(10, false));
        assertFalse(gate.enter(10, false), "every place is taken");
    }

    @Test
    void whatScreensReadByThemselvesIsEnoughToGrowItBack() throws InterruptedException {
        SessionGate gate = new SessionGate(6);
        // Refused with nothing else open on it: terminals and followed logs held every place of the server.
        gate.enter(10, true);
        gate.leave();
        gate.refused();
        assertEquals(1, gate.limit());

        // From then on nobody clicks: screens read, as many at once as they may.
        int most = 0;
        for (int round = 0; round < 200; round++) {
            int open = 0;
            while (gate.enter(0, true)) {
                gate.opened(true);
                open++;
            }
            most = Math.max(most, open);
            for (int i = 0; i < open; i++) {
                gate.leave();
            }
        }
        assertEquals(6, gate.limit());
        assertEquals(4, most);
    }

    @Test
    void aServerThatAllowsFewReadsWithAllOfThemButOne() throws InterruptedException {
        SessionGate gate = new SessionGate(3);
        assertTrue(gate.enter(10, true));
        assertTrue(gate.enter(10, true));
        assertFalse(gate.enter(10, true), "a third reading waits");
        assertTrue(gate.enter(10, false), "a change does not");
    }

    @Test
    void aServerThatAllowsOneSessionStillReads() throws InterruptedException {
        SessionGate gate = new SessionGate(1);
        assertTrue(gate.enter(10, true));
    }
}
