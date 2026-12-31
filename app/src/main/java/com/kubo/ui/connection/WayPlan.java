package com.kubo.ui.connection;

import com.kubo.connection.Hops;
import com.kubo.connection.Road;
import com.kubo.connection.ssh.SshTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where everything stands on the map of the servers: a band for each network this computer goes through, the servers of that network under
 * it, and those reached through another one under that one. As large as they all fit: a few are drawn with all that is known of them,
 * many come closer, and the ones not used for the longest become small.
 */
record WayPlan(double w, List<Band> bands, double fresh, double tall) {

    /**
     * What a band is about.
     *
     * @param kind null for the hosts of ~/.ssh/config
     * @param name its addresses, or what a private network is called
     */
    record Net(Road.Kind kind, String name) {
    }

    private static final Net CONFIG = new Net(null, "");

    enum Size { WHOLE, ROW, CLOSE, SMALL }

    /**
     * @param y    the middle of it
     * @param x    where it starts, for a small one
     * @param wide how wide it is, for a small one
     * @param from the place of the one it hangs from in its band, or -1 for the network itself
     * @param deep how many servers it is behind, as it is drawn
     */
    record Spot(Way way, Size size, int from, int deep, double x, double y, double wide, double tall) {
        double top() {
            return y - tall / 2;
        }

        double bottom() {
            return y + tall / 2;
        }
    }

    /** @param y the middle of its sign */
    record Band(Net net, double y, List<Spot> spots) {
    }

    /** One with those reached through it. */
    private record Branch(Way way, List<Branch> behind) {
        int many() {
            return 1 + behind.stream().mapToInt(Branch::many).sum();
        }

        long recent() {
            return Math.max(way.used(), behind.stream().mapToLong(Branch::recent).max().orElse(0));
        }

        void into(List<Way> all) {
            all.add(way);
            behind.forEach(one -> one.into(all));
        }
    }

    /** Under what this computer is and the keys it has. */
    static final double FIRST = 134;
    static final double LEFT = 104;
    private static final double UNDER = 28;
    private static final double AFTER = 34;
    private static final double SMALLS = 34;
    private static final double CELL = 186;
    /** Behind more servers than that, one stands under the nearest there is room for. */
    static final int DEEPEST = 3;
    /** The last ones used stay on lines of their own when there are too many for all. */
    private static final int KEPT = 4;

    /** @param house a network that has its place even with no server on it, or null */
    static WayPlan of(List<Way> all, Net house, double w, double h) {
        Map<Net, List<Branch>> nets = nets(all);
        if (house != null && !nets.containsKey(house)) {
            // Before the hosts of the file, which are on no network of their own.
            List<Branch> config = nets.remove(CONFIG);
            nets.put(house, List.of());
            if (config != null) {
                nets.put(CONFIG, config);
            }
        }
        WayPlan made = null;
        for (int step = 0; step < 4; step++) {
            made = of(nets, w, step);
            if (made.tall() <= h) {
                break;
            }
        }
        return made;
    }

    // Who stands under what

    private static Map<Net, List<Branch>> nets(List<Way> all) {
        Map<String, Way> named = new LinkedHashMap<>();
        for (Way one : all) {
            named.putIfAbsent(address(one.target()), one);
        }
        Map<Way, List<Way>> behind = new LinkedHashMap<>();
        Set<Way> hung = new HashSet<>();
        for (Way one : all) {
            Way through = through(one, named);
            Set<Way> seen = new HashSet<>(Set.of(one));
            for (Way next = through; next != null; next = through(next, named)) {
                if (!seen.add(next)) {
                    // Each through the other: they stand side by side.
                    through = null;
                    break;
                }
            }
            if (through != null) {
                behind.computeIfAbsent(through, key -> new ArrayList<>()).add(one);
                hung.add(one);
            }
        }
        Map<Net, List<Branch>> nets = new LinkedHashMap<>();
        all.stream().filter(one -> !hung.contains(one)).map(one -> branch(one, behind)).sorted(Comparator.comparing((Branch one) ->
                one.way().sort() == Way.Sort.CONFIG).thenComparing(one -> one.way().road() == null || one.way().road().kind() == Road.Kind.UNKNOWN)
                .thenComparing(one -> -one.recent())).forEach(one -> nets.computeIfAbsent(net(one.way()), key -> new ArrayList<>()).add(one));
        return nets;
    }

    private static Branch branch(Way one, Map<Way, List<Way>> behind) {
        return new Branch(one, behind.getOrDefault(one, List.of()).stream().map(next -> branch(next, behind)).toList());
    }

    /** The server it is reached from: the last of those in between. */
    private static Way through(Way one, Map<String, Way> named) {
        List<SshTarget> hops = Hops.targets(one.jump(), one.target().username());
        return hops.isEmpty() ? null : named.get(address(hops.get(hops.size() - 1)));
    }

    static String address(SshTarget one) {
        return one.host().toLowerCase(java.util.Locale.ROOT) + ":" + one.port();
    }

    private static Net net(Way one) {
        if (one.sort() == Way.Sort.CONFIG) {
            return CONFIG;
        }
        Road road = one.road() == null ? Road.UNKNOWN : one.road();
        return new Net(one.road() == null ? Road.Kind.UNKNOWN : road.kind(), switch (road.kind()) {
            case HOUSE, INSIDE -> road.net();
            case MEMBERS -> road.name() + (road.net().isEmpty() ? "" : " " + road.net());
            default -> "";
        });
    }

    // Where they go

    private static WayPlan of(Map<Net, List<Branch>> nets, double w, int step) {
        List<Band> bands = new ArrayList<>();
        double y = FIRST;
        for (Map.Entry<Net, List<Branch>> net : nets.entrySet()) {
            List<Branch> branches = net.getValue();
            int many = branches.stream().mapToInt(Branch::many).sum();
            List<Spot> spots = new ArrayList<>();
            List<Way> small = new ArrayList<>();
            double top = y + UNDER;
            for (Branch branch : branches) {
                if (step == 3 && many > KEPT + 2 && spots.size() >= KEPT) {
                    branch.into(small);
                    continue;
                }
                top = stand(branch, size(branch.way(), step), -1, 0, top, w, spots);
            }
            int across = Math.max(1, (int) Math.floor((w - LEFT) / CELL));
            double wide = (w - LEFT) / across;
            for (int i = 0; i < small.size(); i++) {
                spots.add(new Spot(small.get(i), Size.SMALL, -1, 0, LEFT + i % across * wide, top + 6 + (i / across + 0.5) * SMALLS, wide - 8,
                        SMALLS - 2));
            }
            top += small.isEmpty() ? 0 : 6 + Math.ceil(small.size() / (double) across) * SMALLS;
            bands.add(new Band(net.getKey(), y, spots));
            y = top + AFTER - 8;
        }
        double fresh = bands.isEmpty() ? FIRST : y;
        return new WayPlan(w, bands, fresh, fresh + 24);
    }

    /** One, then those behind it. @return where the next one starts */
    private static double stand(Branch branch, Size size, int from, int deep, double top, double w, List<Spot> spots) {
        int at = spots.size();
        double tall = tall(branch.way(), size);
        spots.add(new Spot(branch.way(), size, from, deep, LEFT, top + tall / 2, w - LEFT, tall));
        double next = top + tall + (size == Size.WHOLE ? 16 : 0);
        for (Branch one : branch.behind()) {
            next = stand(one, size == Size.WHOLE ? Size.ROW : size, deep < DEEPEST ? at : from, Math.min(deep + 1, DEEPEST), next, w, spots);
        }
        return next;
    }

    private static Size size(Way one, int step) {
        return step == 0 && one.sort() == Way.Sort.SAVED ? Size.WHOLE : step <= 1 ? Size.ROW : Size.CLOSE;
    }

    private static double tall(Way one, Size size) {
        return switch (size) {
            case WHOLE -> one.last() == null ? 92 : 146;
            case ROW -> 50;
            case CLOSE -> 40;
            case SMALL -> SMALLS - 2;
        };
    }

    Spot spot(String id) {
        for (Band band : bands) {
            for (Spot spot : band.spots()) {
                if (spot.way().id().equals(id)) {
                    return spot;
                }
            }
        }
        return null;
    }
}
