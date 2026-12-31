package com.kubo.ui.wiring;

import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;

/** What is looked at on the drawing of the networks. */
sealed interface WiringPick {

    record OfNet(String net) implements WiringPick {
    }

    /** @param port one of its ports, 0 for the whole of it */
    record OfNode(String node, int port, String protocol, int outside) implements WiringPick {

        static OfNode of(String node) {
            return new OfNode(node, 0, "", 0);
        }

        static OfNode of(String node, Door door) {
            return door == null ? of(node) : new OfNode(node, door.port(), door.protocol(), door.outside());
        }

        boolean is(Door door) {
            return port == door.port() && protocol.equals(door.protocol()) && outside == door.outside();
        }
    }

    record OfCall(String from, String to, int port) implements WiringPick {

        static OfCall of(Call call) {
            return new OfCall(call.from(), call.to(), call.port());
        }

        boolean is(Call call) {
            return from.equals(call.from()) && to.equals(call.to()) && port == call.port();
        }
    }
}
