package com.kubo.model.network;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Who is connected to whom right now, counted once for the two ends and the port that answers: an address outside and
 * a program of the server, two programs of the server, or one of them and what it calls outside. An application that
 * holds twenty five connections to its database is one of these.
 *
 * @param caller  the program that calls, null when it is somebody outside
 * @param answers the program that answers, null when it is outside
 * @param address the address outside, empty between two programs of the server
 * @param place   where that address is in words, empty when only the address is known
 * @param port    the port that answers
 * @param within  true when only containers reach that port
 * @param count   how many connections are open between the two
 */
public record Conversation(Program caller, Program answers, String address, String place, Naming.Place where,
                           int port, boolean within, int count) {

    /** Everybody who is connected; what is only known from before is left out. */
    public static List<Conversation> of(Talks talks) {
        Talks now = talks.now();
        List<Conversation> all = new ArrayList<>();
        for (Talks.Visit one : now.visits()) {
            all.add(new Conversation(null, one.to(), one.address(), one.place(), one.where(), one.port(), false,
                    one.count()));
        }
        for (Talks.Call one : now.calls()) {
            all.add(new Conversation(one.from(), one.to(), "", "", Naming.Place.THIS_SERVER, one.port(), one.within(),
                    one.count()));
        }
        for (Talks.Away one : now.away()) {
            for (Talks.Spot spot : one.spots()) {
                all.add(new Conversation(one.from(), null, spot.address(), spot.place(), one.where(), one.port(), false,
                        spot.count()));
            }
        }
        return List.copyOf(all);
    }

    /** Somebody outside came to the server. */
    public boolean comes() {
        return caller == null;
    }

    /** A program of the server went outside. */
    public boolean leaves() {
        return answers == null;
    }

    /** Between two programs of the server. */
    public boolean inside() {
        return !comes() && !leaves();
    }

    /** With an address of the internet, whoever called. */
    public boolean far() {
        return where == Naming.Place.INTERNET;
    }

    /** Whether one of the two runs in a container. */
    public boolean contained() {
        return caller != null && caller.kind() == ServiceOwner.Kind.DOCKER
                || answers != null && answers.kind() == ServiceOwner.Kind.DOCKER;
    }

    /** True when any of its words contain the text, for the filter field. */
    public boolean matches(String text) {
        String wanted = text.strip().toLowerCase(Locale.ROOT);
        return wanted.isEmpty() || String.join(" ", caller == null ? "" : caller.name(), answers == null ? ""
                : answers.name(), address, place, String.valueOf(port), PortNames.of(port)).toLowerCase(Locale.ROOT)
                .contains(wanted);
    }
}
