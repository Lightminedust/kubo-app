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
            calm.opened();
        }
        assertEquals(3, calm.limit());
    }
}
