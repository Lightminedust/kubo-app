package com.kubo.ui.wiring;

import com.kubo.wiring.Draft;
import com.kubo.wiring.Refusal;

/** Where the networks are drawn, for what stands beside the drawing. */
interface WiringDesk {

    interface Act {
        void on(Draft draft) throws Refusal;
    }

    Draft draft();

    /** @return false when it cannot be; why is said */
    boolean change(Act act);

    /** Asks for the password of root. */
    void root();

    /** @param pick null for the whole of it */
    void pick(WiringPick pick);

    /** Looks at one of them with what is asked open beside it. */
    void pick(WiringPick pick, WiringSide.Part part);
}
