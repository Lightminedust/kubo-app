package com.kubo.ui.network;

import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Stacked;
import com.kubo.ui.Stacked.Group;
import com.kubo.ui.Stacked.Loose;
import com.kubo.ui.Stacked.Wish;
import com.kubo.ui.look.Worn;

import java.util.List;

/**
 * Where each thing of the firewall's picture stands, as on the network map. On the left who comes: the internet, over
 * the router when a house has one. Then the firewall. On the right the server, a cabinet with a socket in its wall for
 * each port. What is let in leaves the firewall by one line, which parts in as many as there are ports; so does what is
 * turned back, from the cross it stops on. What the firewall is not asked about goes over it. Everything is in pixels.
 */
final class FirewallPlan {

    /** What the firewall does of a port, from the top of the server to its bottom. */
    enum Kind {
        /** Nothing: Docker lets people in without asking it. */
        PAST,
        /** Let in from anywhere, and never meant to be. */
        EXPOSED,
        /** Let in from anywhere, the internet included. */
        OPEN,
        /** Let in from anywhere, which a router in front makes the local network. */
        NEAR,
        /** Let in for the addresses named. */
        TRUSTED,
        /** Kept out. */
        SHUT;

        /** Whoever comes gets through the firewall. */
        boolean anybody() {
            return this == EXPOSED || this == OPEN || this == NEAR;
        }
    }

    /**
     * Where each thing stands across.
     *
     * @param from  the middle of the Earth, and of the router
     * @param gate  the middle of the firewall
     * @param stem  where what leaves it together parts
     * @param words where what is written on the lines starts
     * @param side  the wall of the server, which the sockets are in
     */
    record Columns(double from, double gate, double stem, double words, double side, double right) {

        /**
         * @param words how wide the longest words on a line are
         * @param names how much room the longest line inside the server needs
         */
        static Columns of(double w, double words, double names) {
            double from = 56;
            double gate = from + GLOBE + 42 + SHIELD / 2;
            double stem = gate + SHIELD / 2 + 16;
            double right = w - 10;
            double least = stem + PARTING + words + AFTER + MapSigns.SOCKET / 2;
            double side = Math.round(Math.max(least, Math.min(right - names, least + MORE)));
            return new Columns(from, gate, stem, side - MapSigns.SOCKET / 2 - AFTER - words, side, right);
        }

        /** How wide what is written on a line can be. */
        double wide() {
            return side - MapSigns.SOCKET / 2 - AFTER - words;
        }

        /** Where a line is plugged in the server. */
        double plug() {
            return side - MapSigns.SOCKET / 2;
        }

        /** Where a line that comes to no port in particular ends. */
        double mouth() {
            return side - 6;
        }

        /** Where what the firewall turns back stops. */
        double cross() {
            return stem - 6;
        }
    }

    /** How large the Earth is, from its middle. */
    static final double GLOBE = 34;
    static final double SHIELD = 38;
    static final double SHIELD_TALL = SHIELD * 1.2;
    /** What lines need to part from one another, and the most they get over it. */
    private static final double PARTING = 52;
    private static final double MORE = 50;
    /** From the words of a line to its socket. */
    private static final double AFTER = 14;
    /** From the middle of the Earth to the router's: its words, and a line long enough. */
    private static final double DOWN = GLOBE + 10 + 2 * MapSigns.WORDS + 4 + 40 + MapSigns.ROUTER_TALL / 2;
    /** From the loosest to the tightest. */
    private static final List<Loose> LOOSE = List.of(new Loose(28, 16, 22), new Loose(27, 13, 22),
            new Loose(26, 10, 22), new Loose(25, 8, 21), new Loose(24, 6, 21), new Loose(23, 4, 20));
    private static final double TOP = 15;
    private static final double BOTTOM = 11;
    private static final double MARGIN = 10;

    private final Columns at;
    private final boolean router;
    private Stacked<Kind> lines;
    private double top;
    private double bottom;
    private double gateY;
    private double globeY;
    private double tall;

    /**
     * @param router true when one is between the internet and the server
     * @param h      the room there is, or 0 to take what the picture needs at its most comfortable
     */
    FirewallPlan(Columns at, boolean router, List<Wish<Kind>> wishes, double h) {
        this.at = at;
        this.router = router;
        for (Loose loose : LOOSE) {
            place(wishes, loose);
            if (h <= 0 || tall <= h) {
                break;
            }
        }
        move(Math.max(0, (h - tall) / 2));
    }

    /** The least room these groups can be drawn in: with less, there have to be fewer lines. */
    static double least(boolean router, List<Wish<Kind>> wishes) {
        return new FirewallPlan(Columns.of(670, 0, 0), router, wishes, 1).tall();
    }

    private void place(List<Wish<Kind>> wishes, Loose loose) {
        lines = Stacked.of(wishes, TOP, loose);
        double past = -1;
        double first = -1;
        double last = -1;
        for (Group<Kind> group : lines.groups()) {
            if (group.kind() == Kind.PAST) {
                past = group.last();
            } else if (group.rows().length > 0) {
                first = first < 0 ? group.rows()[0] : first;
                last = group.last();
            }
        }
        top = 0;
        bottom = Math.max(lines.bottom() + BOTTOM, 96);
        // Level with the middle of what goes through it, and under what goes over it.
        gateY = Math.max(first < 0 ? bottom / 2 : (first + last) / 2, past < 0 ? 0 : past + SHIELD_TALL / 2 + 14);
        globeY = router ? gateY - DOWN : gateY;
        double highest = Math.min(top - 8, globeY - GLOBE);
        double under = 10 + 2 * MapSigns.WORDS;
        double deepest = Math.max(bottom, gateY + under + Math.max(SHIELD_TALL / 2, router ? MapSigns.ROUTER_TALL / 2
                : GLOBE));
        move(MARGIN - highest);
        tall = deepest - highest + 2 * MARGIN;
    }

    private void move(double by) {
        top += by;
        bottom += by;
        gateY += by;
        globeY += by;
        lines = lines.moved(by);
    }

    /**
     * The way to a line of the server, from the firewall, or from who comes when it goes over it.
     *
     * @param as what the firewall does of it: what its group says, or what a change would make of that line
     * @param to where it ends across
     */
    Strand way(int group, int row, Kind as, double to) {
        double y = groups().get(group).rows()[row];
        double flat = at.words() - 8;
        Strand end = Strand.line(flat, y, to, y);
        if (as != Kind.PAST) {
            return Strand.join(Strand.fan(at.gate(), out(as), at.stem(), flat, y), end);
        }
        double[] up = over();
        if (Worn.square()) {
            double turn = Math.round(flat - 14);
            return Strand.join(router ? Strand.bent(0, up[0], up[1], turn, up[1], turn, y, flat, y) : Strand.bent(0, up[0], up[1], up[0], y, flat, y), end);
        }
        return Strand.join(router ? Strand.cubic(up[0], up[1], up[0] + 40, up[1], up[0] + 20, y, flat, y)
                : Strand.cubic(up[0], up[1], up[0] + 14, y, up[0] + 34, y, flat, y), end);
    }

    /** Where what goes over the firewall leaves: the Earth, or the router. */
    double[] over() {
        if (router) {
            return new double[]{at.from() + MapSigns.ROUTER_WIDE / 2, gateY - 8};
        }
        double angle = Math.toRadians(52);
        return new double[]{at.from() + GLOBE * Math.cos(angle), globeY - GLOBE * Math.sin(angle)};
    }

    /**
     * Where the lines of one kind leave the firewall: each a little under the one before, in the order of the groups.
     * What a change would make of a line leaves it too, over or under the others when there is none of that kind yet.
     */
    double out(Kind kind) {
        List<Kind> through = groups().stream().map(Group::kind).filter(one -> one != Kind.PAST).toList();
        double step = Math.min(14, SHIELD_TALL * 0.7 / Math.max(1, through.size() - 1));
        double place = through.indexOf(kind);
        if (place < 0 && kind.anybody()) {
            // With the others anybody gets to, or over the rest.
            place = through.stream().filter(Kind::anybody).findFirst().map(through::indexOf).orElse(-1);
        } else if (place < 0) {
            place = kind == Kind.SHUT ? through.size() : through.stream().filter(Kind::anybody).count() - 0.5;
        }
        double most = SHIELD_TALL / 2 - 3;
        return gateY + Math.clamp((place - (through.size() - 1) / 2.0) * step, -most, most);
    }

    Columns at() {
        return at;
    }

    List<Group<Kind>> groups() {
        return lines.groups();
    }

    /** The top of the server. */
    double top() {
        return top;
    }

    double bottom() {
        return bottom;
    }

    /** The middle of the firewall, and of the router. */
    double gateY() {
        return gateY;
    }

    /** The middle of the Earth. */
    double globeY() {
        return globeY;
    }

    double tall() {
        return tall;
    }
}
