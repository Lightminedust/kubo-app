package com.kubo.ui.kubernetes;

import com.kubo.kubernetes.Manifest;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Take;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Way;
import com.kubo.kubernetes.ManifestRead;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where everything a file of Kubernetes describes is drawn. What runs has a row of its own: the addresses one comes in by on the left,
 * the services that lead to it, itself, and what it is given on the right. What the other files of the folder hold is there when it has
 * to do with this one.
 */
final class ManifestPlan {

    static final double TRUNK = 28;
    static final double PLATE = 42;
    static final double STEP = 21;
    static final double HEAD = 25;
    static final double KEPT = 20;
    static final double GATE = 24;
    static final double PATH = 19;
    /** Between two cables that go side by side. */
    private static final double LANE = 6;
    /** How far what it is given may stand over and under a box. */
    private static final double OVER = 7;

    /** How much is told of what runs: all of it, its name and its image, or its name alone when there are many. */
    enum Size { FULL, SMALL, TINY }

    /** An address people come in by, with what it leads to. */
    static final class Gate {
        final Thing door;
        final String host;
        final List<Entry> paths = new ArrayList<>();
        double y;

        Gate(Thing door, String host) {
            this.door = door;
            this.host = host;
        }

        double tall() {
            return GATE + paths.size() * PATH;
        }
    }

    /** One path of an address, and the port of a service it leads to. */
    static final class Entry {
        final Gate gate;
        final Rule rule;
        /** Null when it leads to something that has nothing to do with the file. */
        Front to;
        Plate plate;
        double y;
        double[] way = {};

        Entry(Gate gate, Rule rule) {
            this.gate = gate;
            this.rule = rule;
        }
    }

    /** A service, or the place of one that a door names and no file holds. */
    static final class Front {
        final Thing service;
        final String name;
        final List<Plate> plates = new ArrayList<>();
        /** The other rows it leads to. */
        final List<Row> others = new ArrayList<>();
        Row row;
        double y;
        /** Some address leads to it, or it is open by itself. */
        boolean open;
        /** Its name stands beside its first port. */
        boolean tiny;

        Front(Thing service, String name) {
            this.service = service;
            this.name = name;
        }

        double tall() {
            int many = Math.max(1, plates.size());
            return tiny ? many * STEP + 5 : HEAD + many * STEP + (service == null ? 15 : 0);
        }

        double middle() {
            return y + tall() / 2;
        }
    }

    /** @param way null when the port is asked for and the service does not have it */
    static final class Plate {
        final Front front;
        final Way way;
        final String asked;
        double y;

        Plate(Front front, Way way, String asked) {
            this.front = front;
            this.way = way;
            this.asked = asked;
        }
    }

    /** What something that runs is given: by the same object as many times as it takes something of it. */
    static final class Hold {
        final Role role;
        final String name;
        /** Null when no file holds it. */
        final Thing its;
        /** The room each copy gets for itself, -1 when it is not made for them. */
        final long own;
        final List<Take> takes = new ArrayList<>();
        double y;

        Hold(Role role, String name, Thing its, long own) {
            this.role = role;
            this.name = name;
            this.its = its;
            this.own = own;
        }
    }

    /** What runs, null for a service nobody is behind; and all that has to do with it. */
    static final class Row {
        final Thing work;
        final List<Gate> gates = new ArrayList<>();
        final List<Front> fronts = new ArrayList<>();
        final List<Hold> holds = new ArrayList<>();
        /** The services it calls, and the port of each. */
        final List<Front> asks = new ArrayList<>();
        double y;
        double tall;
        /** How tall the box of what runs is. */
        double box;
        /** Where its calls go along, by the first line for all of them when they are many. */
        double hall;
        boolean bus;

        Row(Thing work) {
            this.work = work;
        }

        double middle() {
            return y + box / 2;
        }

        /** How much of what it is given has a line of its own. */
        int shown(Size size) {
            return size == Size.SMALL && holds.size() > 3 ? 2 : holds.size();
        }
    }

    /** Who calls whom. */
    record Call(Row from, Front to, Plate plate, double[] points) {
    }

    final List<Row> rows = new ArrayList<>();
    final List<Call> calls = new ArrayList<>();
    /** What has to do with nothing else in the files. */
    final List<Thing> apart = new ArrayList<>();
    final Size size;
    final double w;
    double tall;
    /** Where what is apart begins. */
    double under;
    double gateX;
    double gateWide;
    double frontX;
    double frontWide;
    double boxX;
    double boxWide;
    double holdX;
    private final Manifest all;
    private final Map<Front, Integer> lanes = new LinkedHashMap<>();
    private int ways;

    /** Those that have a word under their box. */
    private final Set<Thing> told;
    /** What is left of the page, shared between the rows. */
    private final double air;

    private ManifestPlan(Manifest all, Set<Thing> told, double w, Size size, double air) {
        this.all = all;
        this.told = told;
        this.w = w;
        this.size = size;
        this.air = air;
    }

    /**
     * As much of each as there is room for without going down the page, its name alone when they are too many.
     *
     * @param own  which of the files is looked at
     * @param told those that have a word under their box
     */
    static ManifestPlan of(Manifest all, int own, Set<Thing> told, double w, double h, double top) {
        ManifestPlan plan = null;
        for (Size size : Size.values()) {
            plan = new ManifestPlan(all, told, w, size, 0);
            plan.make(own, top);
            if (plan.tall <= h) {
                double air = Math.min(16, Math.floor((h - plan.tall) / Math.max(1, plan.rows.size())));
                if (air >= 2) {
                    plan = new ManifestPlan(all, told, w, size, air);
                    plan.make(own, top);
                }
                break;
            }
        }
        return plan;
    }

    private void make(int own, double top) {
        choose(own);
        ask();
        rows(top);
        share();
        columns();
        wire();
    }

    // What there is to draw

    private void choose(int own) {
        Set<Thing> mine = new LinkedHashSet<>(all.things().stream().filter(one -> one.where().file() == own).toList());
        Set<Thing> doors = new LinkedHashSet<>();
        Set<Thing> services = new LinkedHashSet<>();
        Set<Thing> works = new LinkedHashSet<>();
        for (Thing one : mine) {
            switch (one.role()) {
                case DOOR -> doors.add(one);
                case SERVICE -> services.add(one);
                case WORK -> works.add(one);
                case CONFIG, SECRET, CLAIM -> all.of(Role.WORK).stream().filter(work -> takes(work, one)).forEach(works::add);
                default -> {
                }
            }
        }
        doors.forEach(door -> door.door().rules().stream().map(rule -> all.named(Role.SERVICE, rule.service(), door)).filter(one -> one != null)
                .forEach(services::add));
        List.copyOf(works).forEach(work -> services.addAll(all.before(work)));
        services.forEach(service -> works.addAll(all.behind(service)));
        // Whom they call, and no further.
        for (Thing work : List.copyOf(works)) {
            if (mine.contains(work)) {
                for (Thing service : all.calls(work)) {
                    services.add(service);
                    works.addAll(all.behind(service));
                }
            }
        }
        for (Thing door : all.of(Role.DOOR)) {
            if (door.door().rules().stream().map(rule -> all.named(Role.SERVICE, rule.service(), door))
                    .anyMatch(one -> one != null && services.contains(one))) {
                doors.add(door);
            }
        }
        Map<Thing, Row> alone = new LinkedHashMap<>();
        for (Thing one : order(doors, services, works)) {
            Row row = new Row(one.role() == Role.WORK ? one : null);
            rows.add(row);
            if (row.work == null) {
                alone.put(one, row);
            }
        }
        for (Thing service : services) {
            Front front = new Front(service, service.name());
            front.open = service.service().open();
            service.service().ways().forEach(way -> front.plates.add(new Plate(front, way, String.valueOf(way.port()))));
            List<Row> its = rows.stream().filter(row -> row.work != null && all.behind(service).contains(row.work)).toList();
            Row row = its.isEmpty() ? alone.get(service) : its.get(0);
            row.fronts.add(front);
            front.row = row;
            its.stream().skip(1).forEach(front.others::add);
        }
        doors.forEach(door -> door(door, mine.contains(door)));
        Set<Thing> given = new LinkedHashSet<>();
        for (Row row : rows) {
            if (row.work != null) {
                hold(row, mine);
                row.holds.forEach(hold -> given.add(hold.its));
            }
        }
        for (Thing one : mine) {
            boolean drawn = doors.contains(one) && !one.door().rules().isEmpty() || services.contains(one) || works.contains(one)
                    || given.contains(one);
            if (!drawn && !one.kind().equals("Namespace")) {
                apart.add(one);
            }
        }
    }

    private static boolean takes(Thing work, Thing one) {
        return work.near(one) && work.work().takes().stream().anyMatch(take -> take.role() == one.role() && take.name().equals(one.name()));
    }

    /** Those people come in to first, then whom they call, then the others; a job that comes back now and then last. A service nobody is behind stands for itself. */
    private List<Thing> order(Set<Thing> doors, Set<Thing> services, Set<Thing> works) {
        Set<Thing> order = new LinkedHashSet<>();
        for (Thing door : doors) {
            for (Rule rule : door.door().rules()) {
                Thing service = all.named(Role.SERVICE, rule.service(), door);
                if (service != null) {
                    order.addAll(behind(service));
                }
            }
        }
        services.stream().filter(one -> one.service().open()).forEach(one -> order.addAll(behind(one)));
        for (int again = 0; again < 3; again++) {
            for (Thing one : List.copyOf(order)) {
                if (one.role() == Role.WORK) {
                    all.calls(one).forEach(service -> order.addAll(behind(service)));
                }
            }
        }
        services.forEach(one -> order.addAll(behind(one)));
        order.addAll(works.stream().filter(one -> one.work().schedule().isEmpty()).toList());
        order.addAll(works);
        order.removeIf(one -> !works.contains(one) && !services.contains(one));
        return List.copyOf(order);
    }

    private List<Thing> behind(Thing service) {
        List<Thing> its = all.behind(service);
        return its.isEmpty() ? List.of(service) : its;
    }

    /** Its addresses, each beside the first service it leads to; one of another file only with those that have to do with this one. */
    private void door(Thing door, boolean mine) {
        Map<String, List<Rule>> hosts = new LinkedHashMap<>();
        door.door().rules().forEach(rule -> hosts.computeIfAbsent(rule.host(), any -> new ArrayList<>()).add(rule));
        hosts.forEach((host, rules) -> {
            Row row = rules.stream().map(rule -> front(door, rule)).filter(one -> one != null).map(one -> one.row).findFirst().orElse(null);
            if (row == null && !mine) {
                return;
            }
            if (row == null) {
                row = new Row(null);
                rows.add(0, row);
            }
            Gate gate = new Gate(door, host);
            row.gates.add(gate);
            for (Rule rule : rules) {
                Entry entry = new Entry(gate, rule);
                gate.paths.add(entry);
                lead(entry, front(door, rule), mine && all.named(Role.SERVICE, rule.service(), door) == null ? row : null);
            }
        });
    }

    private Front front(Thing door, Rule rule) {
        Thing service = all.named(Role.SERVICE, rule.service(), door);
        return rows.stream().flatMap(row -> row.fronts.stream()).filter(one ->
                one.service == service && (service != null || one.name.equals(rule.service())))
                .findFirst().orElse(null);
    }

    /** @param to null for a service no file holds: it gets a place in a row, when there is one for it */
    private void lead(Entry entry, Front to, Row row) {
        Front its = to;
        if (its == null) {
            if (row == null) {
                return;
            }
            its = new Front(null, entry.rule.service());
            its.row = row;
            row.fronts.add(its);
        }
        its.open = true;
        String port = entry.rule.port();
        Plate plate = its.plates.stream().filter(one -> one.asked.equals(port) || one.way != null && one.way.name().equals(port)).findFirst()
                .orElse(null);
        if (plate == null && !port.isEmpty()) {
            plate = new Plate(its, null, port);
            its.plates.add(plate);
        }
        entry.to = its;
        entry.plate = plate;
    }

    private void hold(Row row, Set<Thing> mine) {
        Map<String, Hold> holds = new LinkedHashMap<>();
        for (Take take : row.work.work().takes()) {
            Thing its = all.named(take.role(), take.name(), row.work);
            if (mine.contains(row.work) || mine.contains(its)) {
                holds.computeIfAbsent(take.role() + take.name(), any -> new Hold(take.role(), take.name(), its,
                        its == null && take.role() == Role.CLAIM ? ManifestRead.own(row.work, take.name()) : -1)).takes.add(take);
            }
        }
        row.holds.addAll(holds.values());
    }

    // Where it goes

    private void ask() {
        for (Row row : rows) {
            if (row.work == null) {
                continue;
            }
            for (Thing service : all.calls(row.work)) {
                rows.stream().flatMap(one -> one.fronts.stream()).filter(one -> one.service == service && one.row != row).findFirst()
                        .ifPresent(row.asks::add);
            }
            row.bus = row.asks.size() > 4 || size == Size.TINY;
        }
    }

    private void rows(double top) {
        double y = top;
        double gated = 0;
        for (Row row : rows) {
            row.y = y;
            row.box = row.work == null ? 0 : box(row.work);
            row.fronts.forEach(front -> front.tiny = size == Size.TINY);
            double gap = size == Size.TINY ? 6 : 10;
            double fronts = row.fronts.stream().mapToDouble(Front::tall).sum() + Math.max(0, row.fronts.size() - 1) * gap;
            double holds = size == Size.TINY ? 0 : (row.shown(size) + (row.shown(size) < row.holds.size() ? 1 : 0)) * KEPT;
            row.tall = Math.max(Math.max(row.box, fronts), holds - 2 * OVER);
            double at = y + Math.max(0, (row.box - fronts) / 2);
            for (Front front : row.fronts) {
                front.y = Math.round(at);
                for (int i = 0; i < front.plates.size(); i++) {
                    front.plates.get(i).y = Math.round(front.y + (front.tiny ? 13 : HEAD + STEP / 2 - 2) + i * STEP);
                }
                at += front.tall() + gap;
            }
            // Nothing else stands in their column: they go on beside the rows under theirs.
            double gates = row.gates.stream().mapToDouble(Gate::tall).sum() + Math.max(0, row.gates.size() - 1) * 10;
            at = Math.max(gated, y + Math.max(0, (row.box - gates) / 2));
            for (Gate gate : row.gates) {
                gate.y = Math.round(at);
                for (int i = 0; i < gate.paths.size(); i++) {
                    gate.paths.get(i).y = Math.round(gate.y + GATE + PATH / 2 - 3 + i * PATH);
                }
                at += gate.tall() + 10;
                gated = at;
            }
            at = y + Math.max(KEPT / 2 - OVER, (row.box - holds) / 2 + KEPT / 2);
            for (Hold hold : row.holds) {
                hold.y = Math.round(size == Size.TINY ? row.middle() : at);
                at += KEPT;
            }
            row.hall = Math.round(y + row.tall + (size == Size.TINY ? 6 : 10));
            y += row.tall + under(row);
        }
        double end = rows.isEmpty() ? top : Math.max(gated - 10, rows.stream().mapToDouble(row -> row.y + row.tall + said(row)).max().orElse(top));
        end = Math.max(end, rows.stream().filter(row -> !row.asks.isEmpty()).mapToDouble(row -> hall(row, row.asks.size() - 1)).max().orElse(top));
        under = rows.isEmpty() ? top : end + 24;
        tall = apart.isEmpty() ? end + 5 : under + 26 * Math.ceil(apart.size() / (double) abreast()) + 4;
    }

    /** How many of what is apart stand side by side. */
    int abreast() {
        return apart.size() > 4 ? 3 : 2;
    }

    /** The room under a row: for its calls, and for what is told right under the box. */
    private double under(Row row) {
        if (size == Size.TINY) {
            return (row.asks.isEmpty() ? 6 : 12) + air;
        }
        double halls = row.asks.isEmpty() ? 0 : hall(row, row.asks.size() - 1) - row.y - row.tall;
        return Math.max(halls, said(row)) + 14 + air;
    }

    /** Something is wrong with it, or it comes from another file: both are written under its box. */
    private double said(Row row) {
        return size == Size.TINY || row.work == null || !told.contains(row.work) ? 0 : Math.max(0, 20 - (row.tall - row.box));
    }

    private double hall(Row row, int which) {
        return row.hall + (row.bus ? 0 : which * LANE);
    }

    private double box(Thing work) {
        int lines = Math.min(3, work.work().containers().size());
        return size == Size.TINY ? 26 : size == Size.SMALL ? 46 : 62 + Math.max(1, lines) * 17;
    }

    /**
     * The ways up and down to the services, left of them: all that goes to one goes by the same, and two that are never side by side take the
     * same place.
     */
    private void share() {
        Map<Front, double[]> spans = new LinkedHashMap<>();
        for (Row row : rows) {
            for (Gate gate : row.gates) {
                for (Entry entry : gate.paths) {
                    if (entry.to != null && Math.abs(entry.y - port(entry.to, entry.plate)) >= 1.5) {
                        span(spans, entry.to, entry.y, port(entry.to, entry.plate));
                    }
                }
            }
            // By any of its lines: which one is known once the ways are.
            for (Front to : row.asks) {
                span(spans, to, hall(row, 0), port(to, plate(row.work, to)));
                span(spans, to, hall(row, row.asks.size() - 1), port(to, plate(row.work, to)));
            }
        }
        List<List<double[]>> taken = new ArrayList<>();
        spans.entrySet().stream().sorted(java.util.Comparator.comparingDouble(one -> one.getValue()[1] - one.getValue()[0])).forEach(one -> {
            double[] its = one.getValue();
            int lane = 0;
            while (lane < taken.size() && taken.get(lane).stream().anyMatch(other -> its[0] < other[1] + 8 && other[0] < its[1] + 8)) {
                lane++;
            }
            if (lane == taken.size()) {
                taken.add(new ArrayList<>());
            }
            taken.get(lane).add(its);
            lanes.put(one.getKey(), lane);
        });
        ways = taken.size();
    }

    private static void span(Map<Front, double[]> spans, Front to, double from, double y) {
        double[] its = spans.computeIfAbsent(to, any -> new double[]{y, y});
        its[0] = Math.min(its[0], Math.min(from, y));
        its[1] = Math.max(its[1], Math.max(from, y));
    }

    private static double port(Front to, Plate plate) {
        return plate == null ? to.middle() : plate.y;
    }

    /** What is not there leaves its room to the others. */
    private void columns() {
        boolean gates = rows.stream().anyMatch(row -> !row.gates.isEmpty());
        boolean fronts = rows.stream().anyMatch(row -> !row.fronts.isEmpty());
        boolean holds = rows.stream().anyMatch(row -> !row.holds.isEmpty());
        double wide = Math.min(w, 1240);
        double more = Math.max(0, wide - 820);
        double space = 26 + ways * LANE;
        gateX = 60;
        gateWide = gates ? 158 + more * 0.25 : 0;
        frontX = gates ? gateX + gateWide + Math.max(38, space) : fronts ? Math.max(82, TRUNK + 4 + space) : TRUNK + 20;
        frontWide = fronts ? (gates ? 132 : 160) + more * 0.1 : 0;
        boxX = fronts ? frontX + frontWide + 36 : TRUNK + 40;
        double left = wide - boxX;
        boxWide = holds ? Math.min(left * 0.52, 300) : Math.min(left, 320);
        holdX = boxX + boxWide + 28;
    }

    private double lane(Front to) {
        return Math.round(frontX - 15 - lanes.getOrDefault(to, 0) * LANE);
    }

    private void wire() {
        for (Row row : rows) {
            for (Gate gate : row.gates) {
                for (Entry entry : gate.paths) {
                    if (entry.to == null) {
                        continue;
                    }
                    double from = gateX + gateWide;
                    double to = port(entry.to, entry.plate);
                    entry.way = Math.abs(entry.y - to) < 1.5 ? new double[]{from, to, frontX - 5, to}
                            : new double[]{from, entry.y, lane(entry.to), entry.y, lane(entry.to), to, frontX - 5, to};
                }
            }
        }
        for (Row row : rows) {
            // The lowest line goes to the nearest way for those under it, to the furthest for those over it: they do not cross each other.
            row.asks.sort(java.util.Comparator.comparingDouble(to -> to.y > row.y ? lane(to) : -lane(to)));
            for (int i = 0; i < row.asks.size(); i++) {
                Front to = row.asks.get(i);
                Plate plate = plate(row.work, to);
                double x = Math.round(boxX + 16 + (row.bus ? 0 : i * 9));
                double hall = hall(row, i);
                calls.add(new Call(row, to, plate, new double[]{x, row.y + row.box + 1, x, hall, lane(to), hall, lane(to), port(to, plate),
                        frontX - 5,
                        port(to, plate)}));
            }
        }
    }

    /** The port of it that its caller writes, its first one when none is. */
    private static Plate plate(Thing work, Front to) {
        for (Plate plate : to.plates) {
            if (work.work().containers().stream().flatMap(one -> one.variables().stream())
                    .anyMatch(one -> one.value() != null && one.value().contains(to.name + ":" + plate.asked))) {
                return plate;
            }
        }
        return to.plates.isEmpty() ? null : to.plates.get(0);
    }
}
