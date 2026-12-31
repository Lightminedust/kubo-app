package com.kubo.ui.connection;

import com.kubo.connection.Knock;
import com.kubo.connection.Road;
import com.kubo.connection.Visits;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.stream.Stream;

/**
 * One server this computer can reach, as the map draws it.
 *
 * @param target null for one that is still being typed
 * @param key    true when a key signs in, false for a password; not known of one that is only open, or at the end of a bridge
 * @param with   what the key is called, or empty
 * @param kept   true when what opens it is kept: nothing has to be typed
 * @param lost   true when its key file is no longer where it was
 * @param jump   the servers it goes through, the nearest first, as user@host:port,user@host, or empty
 * @param used   when it was last opened, in milliseconds, or 0
 * @param road   the network it stands on, or null while that is looked up
 * @param asking true while it is being asked whether it answers
 * @param knock  what answered, or null when nobody asked
 * @param last   how it was left, or null when that is not known
 * @param agent  true when an agent of this computer signs with the key
 * @param stand  where it stands in the session another one is added to
 * @param wrong  why it could not be opened there, or empty
 * @param ties   what joins it to an open server: a link, a bridge, or both
 */
record Way(String id, Sort sort, String title, SshTarget target, boolean key, String with, boolean kept, boolean lost, String jump, long used,
           Road road, boolean asking, Knock knock, Visits.Visit last, boolean agent, Stand stand, String wrong, List<Tie> ties) {

    Way(String id, Sort sort, String title, SshTarget target, boolean key, String with, boolean kept, boolean lost, String jump, long used,
        Road road, boolean asking, Knock knock, Visits.Visit last) {
        this(id, sort, title, target, key, with, kept, lost, jump, used, road, asking, knock, last, false);
    }

    Way(String id, Sort sort, String title, SshTarget target, boolean key, String with, boolean kept, boolean lost, String jump, long used,
        Road road, boolean asking, Knock knock, Visits.Visit last, boolean agent) {
        this(id, sort, title, target, key, with, kept, lost, jump, used, road, asking, knock, last, agent, Stand.CLOSED, "", List.of());
    }

    /** One thing that joins it to an open server, in words, and how that stands. */
    record Tie(String words, Color ink) {
    }

    enum Stand { CLOSED, OPENING, OPEN, FAILED }

    /** The same, where it stands in the session. */
    Way standing(Stand stand, String wrong) {
        return new Way(id, sort, title, target, key, with, kept, lost, jump, used, road, asking, knock, last, agent, stand, wrong, ties);
    }

    /** The same, joined to an open server by one thing more. */
    Way tied(String how, Color ink) {
        return new Way(id, sort, title, target, key, with, kept, lost, jump, used, road, asking, knock, last, agent, stand, wrong,
                Stream.concat(ties.stream(), Stream.of(new Tie(how, ink))).toList());
    }

    /** Whether picking it puts it in the form: one of the session is gone to instead. */
    boolean fills() {
        return sort != Sort.BETWEEN && sort != Sort.LINKED && sort != Sort.OPEN && stand != Stand.OPEN && stand != Stand.OPENING;
    }

    /** Whether Kubo signs in to it already, by itself or through a link. */
    boolean held() {
        return sort == Sort.SAVED || sort == Sort.LINKED || sort == Sort.OPEN;
    }

    enum Sort {
        SAVED,
        /** Written in ~/.ssh/config, and not opened from here yet. */
        CONFIG,
        /** Not kept: only known because others go through it. */
        BETWEEN,
        /** It answers on this computer's own network, and was never opened. */
        FOUND,
        /** Open in the session, and not saved. */
        OPEN,
        /** Reached by the link of an open server. */
        LINKED,
        /** At the other end of a bridge of an open server; nobody signed in there from here. */
        BRIDGED
    }

    /** What it is reached at, as the visits and the trusted keys name it. */
    String place() {
        return target.host() + ":" + target.port();
    }

    Color colour() {
        switch (stand) {
            case OPEN -> {
                return MapSigns.GREEN;
            }
            case OPENING -> {
                return MapSigns.AMBER;
            }
            case FAILED -> {
                return FineSigns.FAULT;
            }
            case CLOSED -> {
            }
        }
        if (lost) {
            return FineSigns.FAULT;
        }
        if (sort == Sort.LINKED) {
            return MapSigns.DIM;
        }
        return knock == null ? asking || sort != Sort.SAVED ? MapSigns.MUTED : MapSigns.DIM : switch (knock.found()) {
            case SSH -> MapSigns.GREEN;
            case SILENT -> MapSigns.AMBER;
            case OTHER, REFUSED, NO_NAME -> FineSigns.FAULT;
        };
    }
}
