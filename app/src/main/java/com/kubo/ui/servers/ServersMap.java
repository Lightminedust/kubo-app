package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.links.Access;
import com.kubo.links.Link;
import com.kubo.links.Peer;
import com.kubo.ui.KuboCard;
import javafx.scene.paint.Color;

/**
 * What can be picked on the network of the Servers screen, and the colours and words of links and servers. A link
 * takes the colour of what it may do over there, grey to read, amber to write, red for root, so the strongest ways
 * in are seen first.
 */
final class ServersMap {

    /**
     * Something on the map: a link going out, an account coming in, a server, a bridge between two, a port a server
     * listens on, or connections open now from one server to a port of another.
     */
    sealed interface Item permits Out, In, Machine, Group, Bridged, Port, Works, Calls, Traffic {
    }

    /** A TCP port a server of the map listens on, by the server's id. */
    record Port(String id, int port) implements Item {
    }

    /** The programs of one kind on a server of the map, by its id; all of them when no kind is named. */
    record Works(String id, Family family) implements Item {
    }

    /** The connections open now from one server of the map to a port of another, by their ids. */
    record Traffic(String from, String to, int port) implements Item {
    }

    /** A server of the session, or this PC, by its id on the network. */
    record Machine(String id) implements Item {
    }

    /** Servers that stand together, by their ids. */
    record Group(java.util.List<String> ids) implements Item {
    }

    /** What these servers call on many others at once, such as what measures them all. */
    record Calls(java.util.List<String> from) implements Item {
    }

    /** A WireGuard bridge, by its interface and the ids of its two servers. */
    record Bridged(String iface, String a, String b) implements Item {
    }

    record Out(Link link) implements Item {
    }

    record In(Peer peer) implements Item {
    }

    /** How a server going out stands in this session. */
    enum State { OPEN, WATCHED, OPENING, KNOWN, FAILED, REACHES, DOES_NOT_REACH }

    private ServersMap() {
    }

    static Color colour(Access access) {
        if (access == null) {
            return KuboCard.GREY;
        }
        return KuboCard.terminal(switch (access) {
            case READ -> KuboCard.GREY;
            case WRITE -> KuboCard.AMBER;
            case ROOT -> KuboCard.RED;
        });
    }

    static Color colour(State state) {
        return KuboCard.terminal(switch (state) {
            case OPEN, WATCHED, REACHES -> KuboCard.GREEN;
            case OPENING -> KuboCard.AMBER;
            case FAILED, DOES_NOT_REACH -> KuboCard.RED;
            case KNOWN -> KuboCard.GREY;
        });
    }

    static String word(State state) {
        if (state == State.OPEN) {
            // The state, not the verb on the button.
            return com.kubo.i18n.Words.context("state", "open");
        }
        return t(switch (state) {
            case OPEN -> "open";
            case WATCHED -> "looked at";
            case OPENING -> "opening";
            case KNOWN -> "not open";
            case FAILED -> "unreachable";
            case REACHES -> "reaches";
            case DOES_NOT_REACH -> "does not reach";
        });
    }

    /** What the access is called on screen: a word of its own in French, not the verb. */
    static String access(Access access) {
        return access == null ? "?" : com.kubo.i18n.Words.context("access", access.word());
    }
}
