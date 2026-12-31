package com.kubo.ui.wiring;

import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/** Somebody at one place of the drawing: the ports it answers on, and its name. One that is on several networks stands on each. */
final class WiringItem {

    /** How it is, beside what the server has now. */
    enum State { PLAIN, NEW, GONE }

    /** What it does where it stands. */
    enum Role {
        /** Its own place: all that is known of its ports is there. */
        HOME,
        /** It has its own place on another network. */
        ECHO,
        /** It is not on this network: it comes to it, or answers it, from the server. */
        GUEST,
        /** It stands a second time, for those it calls to have room. */
        AGAIN
    }

    /** One of its ports. */
    static final class Chip {
        final Door door;
        /** Who really comes in there, which its door alone does not say. */
        final Who who;
        final String words;
        final double wide;
        /** Its door is not what it is on the server. */
        boolean changed;
        /** A port of the server leads to it no more, though it is told to. */
        final boolean lost;
        double x;
        double y;

        Chip(Door door, Who who, String words) {
            this.door = door;
            this.who = who;
            this.words = words;
            this.lost = door.published() && who == Who.NETS;
            this.wide = Math.max(42, MapSigns.port(words));
        }
    }

    /** From the middle of one line to the middle of the next. */
    static final double PITCH = 28;
    private static final int SHOWN = 3;
    private static final double GAP = 4;
    private static final double LONGEST = 232;
    private static final double SHORTEST = 44;

    final Node node;
    /** Null for one of the server, and for one that is on no network. */
    final Net net;
    final Role role;
    final State state;
    final List<Chip> chips = new ArrayList<>();
    /** How many of its ports are not drawn. */
    int more;
    /** How many of the first chips stand one under the other, each with those that call it. */
    int stacked;
    /** Whether it calls somebody from here. */
    boolean calls;
    /** Whether nobody stands on its left. */
    boolean leads;
    String name = "";
    double x;
    double y;
    double nameX;
    double wide;
    /** Where it was last drawn, on its way to its place just after a change; null before that. */
    private double[] seen;

    WiringItem(Node node, Net net, Role role, State state) {
        this.node = node;
        this.net = net;
        this.role = role;
        this.state = state;
    }

    /** @param called the ports somebody calls here; @param all the doors it has here, those that matter most first */
    void fill(List<Door> all, Set<Integer> called, Function<Door, Who> who) {
        chips.clear();
        List<Door> first = new ArrayList<>();
        List<Door> rest = new ArrayList<>();
        for (Door door : all) {
            if (first.stream().noneMatch(one -> one.port() == door.port()) && called.contains(door.port())) {
                first.add(door);
            } else {
                rest.add(door);
            }
        }
        stacked = Math.max(1, first.size());
        first.forEach(door -> chips.add(chip(door, who.apply(door))));
        int room = Math.max(0, SHOWN - first.size());
        for (Door door : rest) {
            Chip its = chip(door, who.apply(door));
            if (chips.stream().anyMatch(chip -> chip.words.equals(its.words))) {
                continue;
            }
            if (room-- > 0) {
                chips.add(its);
            } else {
                more++;
            }
        }
        measure();
    }

    /** The port of the server is told where one comes in by it. */
    private Chip chip(Door door, Who who) {
        return new Chip(door, who, node.container() && role == Role.HOME && who != Who.NETS && door.outside() != door.port()
                ? door.outside() + ":" + door.port() : String.valueOf(door.port()));
    }

    /** Where each piece of it stands, from its own left. */
    void measure() {
        double at = 0;
        double widest = 0;
        for (int i = 0; i < chips.size(); i++) {
            Chip chip = chips.get(i);
            if (i < stacked) {
                chip.x = 0;
                chip.y = i * PITCH;
                widest = Math.max(widest, chip.wide);
                at = widest + GAP;
            } else {
                chip.x = at;
                chip.y = 0;
                at += chip.wide + GAP;
            }
        }
        if (more > 0) {
            at += Flow.width("+" + more, Flow.SMALL) + GAP;
        }
        nameX = chips.isEmpty() ? 0 : at + 4;
        if (role != Role.HOME) {
            nameX += 17;
        }
        name(LONGEST);
    }

    private void name(double most) {
        name = Flow.fit(WiringWords.name(node) + (node.bodies().size() > 1 ? " ×" + node.bodies().size() : ""), FineSigns.PLAIN, most);
        wide = nameX + Flow.width(name, FineSigns.PLAIN) + 11;
    }

    /** @param y from the top of the whole picture */
    void seen(double x, double y) {
        seen = new double[]{x, y};
    }

    /** Whether this place is on it, as it was last drawn. */
    boolean holds(double px, double py) {
        double left = seen == null ? x : seen[0];
        double top = seen == null ? y : seen[1];
        return px >= left - 3 && px <= left + wide + 3 && py >= top - 13 && py <= top + (rows() - 1) * PITCH + 13;
    }

    /** The one of its ports that is there, null for none. */
    Chip chip(double px, double py) {
        double left = seen == null ? x : seen[0];
        double top = seen == null ? y : seen[1];
        return chips.stream().filter(one -> px >= left + one.x - 2 && px <= left + one.x + one.wide + 2 && Math.abs(py - top - one.y) <= 12)
                .findFirst().orElse(null);
    }

    /** Takes less room: its name is cut, once those of its ports nobody calls from here are not enough to leave out. */
    void within(double most) {
        while (wide > most && nameX + SHORTEST + 11 > most && chips.size() > stacked) {
            chips.remove(chips.size() - 1);
            more++;
            measure();
        }
        if (wide > most) {
            name(Math.max(SHORTEST, most - nameX - 11));
        }
    }

    /** How many lines it takes. */
    int rows() {
        return Math.max(1, Math.min(stacked, Math.max(1, chips.size())));
    }

    /** Where its calls leave from, from its own left. */
    double leaves() {
        return wide - 3;
    }

    Chip chip(int port) {
        return chips.stream().filter(one -> one.door.port() == port).findFirst().orElse(chips.isEmpty() ? null : chips.get(0));
    }

    /** The same one, for what it calls to start again under it. */
    WiringItem again(boolean answers, Set<Integer> called) {
        WiringItem again = new WiringItem(node, net, Role.AGAIN, state);
        if (answers) {
            again.fill(chips.stream().map(chip -> chip.door).filter(door -> called.contains(door.port())).toList(), called, door -> Who.NETS);
        } else {
            again.measure();
        }
        return again;
    }

    /** The first of its ports the internet reaches, null when it reaches none. */
    Chip open() {
        return role != Role.HOME || state == State.GONE ? null : chips.stream().filter(chip -> chip.who == Who.WORLD).findFirst().orElse(null);
    }

    boolean is(String node) {
        return this.node.name().equals(node);
    }
}
