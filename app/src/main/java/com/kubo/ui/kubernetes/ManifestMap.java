package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.kubernetes.Manifest;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.ManifestCheck;
import com.kubo.kubernetes.ManifestCheck.Flaw;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.BoxSigns;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.drawn.DrawnMap;
import com.kubo.ui.kubernetes.ManifestHands.Part;
import com.kubo.ui.kubernetes.ManifestPlan.Call;
import com.kubo.ui.kubernetes.ManifestPlan.Entry;
import com.kubo.ui.kubernetes.ManifestPlan.Front;
import com.kubo.ui.kubernetes.ManifestPlan.Gate;
import com.kubo.ui.kubernetes.ManifestPlan.Hold;
import com.kubo.ui.kubernetes.ManifestPlan.Plate;
import com.kubo.ui.kubernetes.ManifestPlan.Row;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/**
 * What a file of Kubernetes makes, drawn: the addresses people come in by, the services they lead to, what runs behind them and in how
 * many copies, what each one is given, and who calls whom.
 */
final class ManifestMap extends DrawnMap {

    /**
     * What is drawn.
     *
     * @param own   which of the files is looked at, the others being there for what they have to do with it
     * @param paths of the files
     */
    record View(Manifest all, int own, List<String> paths, List<Flaw> flaws) {

        boolean mine(Thing one) {
            return one != null && one.where().file() == own;
        }

        List<Flaw> of(Thing one) {
            return flaws.stream().filter(flaw -> flaw.thing() != null && flaw.thing().where().equals(one.where())
                    && flaw.thing().name().equals(one.name())).toList();
        }

        List<Flaw> ofMine() {
            return flaws.stream().filter(flaw -> flaw.file() == own).toList();
        }

        String file(Thing one) {
            String path = paths.get(one.where().file());
            return path.substring(path.lastIndexOf('/') + 1);
        }

        /** The namespaces the file names. */
        List<String> spaces() {
            return all.things().stream().filter(this::mine).map(one -> one.kind().equals("Namespace") ? one.name() : one.space())
                    .filter(one -> !one.isEmpty())
                    .distinct().toList();
        }
    }

    private View view;
    private ManifestHands hands;
    private ManifestPlan plan;
    private View planned;
    private double planTall;
    private final Map<Object, Strand> strands = new HashMap<>();
    private Thing chosen;
    /** What has to do with what is under the pointer; empty when nothing is. */
    private Set<Object> lit = Set.of();
    private Object under;

    void setHands(ManifestHands hands) {
        this.hands = hands;
    }

    void show(View view, Thing chosen) {
        this.view = view;
        this.chosen = chosen;
        paint();
    }

    private ManifestPlan plan(double w) {
        double h = getHeight();
        if (plan == null || planned != view || plan.w != w || planTall != h) {
            Set<Thing> told = new HashSet<>(view.all().things());
            told.removeIf(one -> view.mine(one) && view.of(one).isEmpty());
            plan = ManifestPlan.of(view.all(), view.own(), told, w, h, WALL + 18);
            planned = view;
            planTall = h;
            strands.clear();
        }
        return plan;
    }

    private Strand strand(Object key, double[] p) {
        return strands.computeIfAbsent(key, any -> p.length == 4 && p[1] == p[3] ? Strand.line(p[0], p[1], p[2], p[3])
                : Strand.bent(FineSigns.ROUND, p));
    }

    @Override
    protected double content(double width) {
        return view == null || width <= 0 ? 0 : plan(width).tall;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (view == null || w < 300) {
            return;
        }
        ManifestPlan its = plan(w);
        double up = -Math.round(offset());
        Object before = under;
        under = null;
        head(gc, its, w, up, t);
        int many = (int) view.all().things().stream().filter(view::mine).count();
        boolean out = !ways(its).isEmpty();
        String file = view.paths().get(view.own());
        wall(gc, w, up + WALL, file.substring(file.lastIndexOf('/') + 1), many == 1 ? t("1 object") : t("{0} objects", many), t("text"),
                hands == null ? null : hands::text, out, 0);
        trunks(gc, its, up);
        for (Call call : its.calls) {
            call(gc, call, up, t);
        }
        for (Row row : its.rows) {
            row(gc, its, row, up, t);
        }
        apart(gc, its, w, up);
        if (before != under) {
            lit = under == null ? Set.of() : around(its, under);
            javafx.application.Platform.runLater(this::paint);
        }
    }

    /** What has to do with one of them: what leads to it, what it leads to and what it is given. */
    private static Set<Object> around(ManifestPlan its, Object one) {
        Set<Object> all = new HashSet<>(Set.of(one));
        for (Row row : its.rows) {
            for (Front front : row.fronts) {
                boolean behind = row.work != null && all.contains(row.work) || front.others.stream().anyMatch(other -> all.contains(other.work));
                if (one == front.name || one == front.service || behind) {
                    all.add(front.service == null ? front.name : front.service);
                    if (row.work != null) {
                        all.add(row.work);
                    }
                    front.others.forEach(other -> all.add(other.work));
                }
            }
        }
        for (Call call : its.calls) {
            if (call.from().work == one || call.to().service == one || call.to().row.work == one) {
                all.add(call.from().work);
                all.add(call.to().service);
                if (call.to().row.work != null) {
                    all.add(call.to().row.work);
                }
            }
        }
        for (Row row : its.rows) {
            for (Gate gate : row.gates) {
                if (gate.door == one) {
                    gate.paths.stream().filter(entry -> entry.to != null).forEach(entry -> {
                        all.add(entry.to.service == null ? entry.to.name : entry.to.service);
                        if (entry.to.row.work != null) {
                            all.add(entry.to.row.work);
                        }
                    });
                } else if (gate.paths.stream().anyMatch(entry -> entry.to != null && all.contains(entry.to.service))) {
                    all.add(gate.door);
                }
            }
            for (Hold hold : row.holds) {
                if (hold.its != null && hold.its == one) {
                    all.add(row.work);
                }
            }
        }
        return all;
    }

    private double alpha(Object one) {
        return lit.isEmpty() || one != null && lit.contains(one) ? 1 : DIM;
    }

    /** What another file holds is there, but further away. */
    private double alpha(Thing one, Object key) {
        return alpha(key) * (one == null || view.mine(one) ? 1 : 0.55);
    }

    // The whole of it

    private static List<Object> ways(ManifestPlan its) {
        List<Object> all = new java.util.ArrayList<>();
        for (Row row : its.rows) {
            row.gates.forEach(gate -> all.addAll(gate.paths.stream().filter(entry -> entry.to != null).toList()));
            row.fronts.stream().filter(front -> front.service != null && front.service.service().open()).forEach(all::add);
        }
        return all;
    }

    private void head(GraphicsContext gc, ManifestPlan its, double w, double up, double t) {
        world(gc, up, t, ways(its).size());
        write(gc, "namespace", RIGHT, up + 15, QUIET, FineSigns.SAID);
        List<String> spaces = view.spaces();
        boolean hot = hands != null && hit(RIGHT - 4, up + 3, w - RIGHT, 24, () -> hands.file(Part.SPACE));
        write(gc, cut(spaces.isEmpty() ? "default" : String.join(", ", spaces), FineSigns.LINE, w - SAID - 8), SAID, up + 15,
                hot ? Color.WHITE : spaces.isEmpty() ? MUTED : TEXT,
                FineSigns.LINE);
        List<String> beside = its.rows.stream().flatMap(row -> java.util.stream.Stream.concat(java.util.stream.Stream.of(row.work),
                java.util.stream.Stream.concat(
                row.fronts.stream().map(front -> front.service), java.util.stream.Stream.concat(row.gates.stream().map(gate -> gate.door),
                        row.holds.stream().map(hold -> hold.its))))).filter(one -> one != null && !view.mine(one)).map(view::file).distinct()
                        .toList();
        write(gc, t("read with"), RIGHT, up + 41, QUIET, FineSigns.SAID);
        write(gc, cut(beside.isEmpty() ? t("nothing else") : String.join("  ", beside), FineSigns.SAID, w - SAID - 8), SAID, up + 41, MUTED,
                FineSigns.SAID);
        List<Flaw> all = view.ofMine();
        String first = all.isEmpty() || all.get(0).thing() != null && !its.apart.contains(all.get(0).thing()) ? "" : ManifestWords.said(all.get(0));
        faults(gc, w, up + 67, (int) all.stream().filter(Flaw::grave).count(), all.size(), first, hands == null ? null : () ->
                hands.file(Part.FLAWS));
    }

    /** From the world to the addresses, and to the services that are open by themselves. */
    private void trunks(GraphicsContext gc, ManifestPlan its, double up) {
        for (Row row : its.rows) {
            for (Gate gate : row.gates) {
                trunk(gc, gate, its.gateX - 1, gate.y + GATE_LINE, up, alpha(gate.door));
            }
            for (Front front : row.fronts) {
                if (front.service != null && front.service.service().open()) {
                    trunk(gc, front, its.frontX - 5, front.plates.isEmpty() ? front.middle() : front.plates.get(0).y, up, alpha(front.service));
                }
            }
        }
        gc.setGlobalAlpha(1);
    }

    private static final double GATE_LINE = 11;

    private void trunk(GraphicsContext gc, Object key, double x, double y, double up, double alpha) {
        gc.save();
        gc.translate(0, up);
        gc.setGlobalAlpha(alpha);
        FineSigns.cable(gc, strand("trunk" + System.identityHashCode(key), new double[]{TRUNK, WALL + 1, TRUNK, y, x, y}),
                MapSigns.faded(MapSigns.AMBER, 0.85), 1.4);
        gc.restore();
    }

    // Who calls whom

    private void call(GraphicsContext gc, Call call, double up, double t) {
        boolean full = lit.isEmpty() || under != null && lit.contains(call.from().work) && lit.contains(call.to().service);
        double[] p = call.points();
        Strand strand = strand(call, p);
        gc.save();
        gc.translate(0, up);
        gc.setGlobalAlpha(full || lit.contains(call.from().work) && lit.contains(call.to().service) ? 1 : DIM);
        FineSigns.cable(gc, strand, MapSigns.GREEN, 1.4);
        MapSigns.arrow(gc, p[p.length - 2] + 5, p[p.length - 1], 1, MapSigns.GREEN);
        FineSigns.dot(gc, p[0], p[1], FineSigns.START, 2.6);
        gc.restore();
    }

    // One row

    private void row(GraphicsContext gc, ManifestPlan its, Row row, double up, double t) {
        for (Gate gate : row.gates) {
            gc.setGlobalAlpha(alpha(gate.door, gate.door));
            gate(gc, its, gate, up);
        }
        for (Front front : row.fronts) {
            Object key = front.service == null ? front.name : front.service;
            gc.setGlobalAlpha(alpha(front.service, key));
            front(gc, its, front, up);
            leads(gc, its, front, up, t);
        }
        if (row.work != null) {
            gc.setGlobalAlpha(alpha(row.work, row.work));
            holds(gc, its, row, up);
            crate(gc, its, row, up);
        }
        gc.setGlobalAlpha(1);
    }

    /** An address with its paths, each one led to its service. */
    private void gate(GraphicsContext gc, ManifestPlan its, Gate gate, double up) {
        double y = gate.y + up;
        double x = its.gateX;
        double wide = its.gateWide;
        boolean hot = hands != null && hit(x, y, wide, gate.tall(), () -> hands.open(gate.door, Part.RULES, gate.host));
        if (hot) {
            under = gate.door;
        }
        boolean on = hot || same(chosen, gate.door);
        gc.setFill(MapSigns.faded(MapSigns.AMBER, on ? 0.16 : 0.07));
        gc.fillRect(x, y, wide, gate.tall());
        gc.setStroke(MapSigns.AMBER);
        gc.setLineWidth(on ? 1.6 : 1.1);
        gc.strokeRect(x + 0.5, y + 0.5, wide - 1, gate.tall() - 1);
        boolean sure = !gate.door.door().secrets().isEmpty();
        double left = x + 9;
        if (sure) {
            Glyph.drawThin(gc, Glyph.Kind.LOCK, x + 6, Math.round(y + 4), 14, MapSigns.AMBER);
            left += 14;
        }
        List<Flaw> flaws = view.of(gate.door);
        double room = x + wide - left - (flaws.isEmpty() ? 6 : 20);
        String host = gate.host.isEmpty() ? t("any address") : gate.host;
        write(gc, cut(host, FineSigns.STRONG, room), left, y + 12, gate.host.isEmpty() ? MUTED : TEXT, FineSigns.STRONG);
        if (!flaws.isEmpty()) {
            sign(gc, x + wide - 12, y + 12, ManifestWords.ink(flaws.get(0)));
        }
        line(gc, x + 1, y + 22, x + wide - 1, y + 22, MapSigns.faded(MapSigns.AMBER, 0.3));
        for (Entry entry : gate.paths) {
            double at = entry.y + up;
            write(gc, cut(entry.rule.path().isEmpty() ? "/" : entry.rule.path(), FineSigns.SAID, wide - 24), x + 9, at,
                    entry.to == null ? QUIET : MapSigns.DIM,
                    FineSigns.SAID);
            if (entry.to == null) {
                continue;
            }
            gc.save();
            gc.translate(0, up);
            boolean lost = entry.to.service == null || entry.plate != null && entry.plate.way == null;
            Strand strand = strand(entry, entry.way);
            Color colour = lost && grave(gate.door) ? FineSigns.FAULT : lost ? MUTED : MapSigns.AMBER;
            if (lost) {
                FineSigns.dashed(gc, strand, colour, 1.3);
            } else {
                FineSigns.cable(gc, strand, MapSigns.faded(colour, 0.9), 1.4);
            }
            MapSigns.arrow(gc, entry.way[entry.way.length - 2] + 5, entry.way[entry.way.length - 1], 1, colour);
            FineSigns.dot(gc, entry.way[0] - 1, entry.way[1], lost ? colour : FineSigns.START, 2.4);
            gc.restore();
        }
    }

    private boolean grave(Thing one) {
        return view.of(one).stream().anyMatch(Flaw::grave);
    }

    private static boolean same(Thing one, Thing other) {
        return one != null && other != null && one.where().equals(other.where()) && one.name().equals(other.name());
    }

    /** A service points to those that run, whoever they are now. */
    private void front(GraphicsContext gc, ManifestPlan its, Front front, double up) {
        double x = its.frontX;
        double y = front.y + up;
        double wide = its.frontWide;
        double tall = front.tall();
        Object key = front.service == null ? front.name : front.service;
        boolean hot = hands != null && front.service != null && hit(x, y, wide + 8, tall, () -> hands.open(front.service, null, null));
        if (hot) {
            under = key;
        }
        List<Flaw> flaws = front.service == null ? List.of() : view.of(front.service);
        Color colour = front.service == null ? QUIET : front.open ? MapSigns.AMBER : MapSigns.GREEN;
        boolean on = hot || same(chosen, front.service);
        double[] xs = {x + 0.5, x + wide - 9.5, x + wide + 0.5, x + wide - 9.5, x + 0.5};
        double[] ys = {y + 0.5, y + 0.5, y + tall / 2, y + tall - 0.5, y + tall - 0.5};
        gc.setFill(WELL);
        gc.fillPolygon(xs, ys, 5);
        gc.setFill(MapSigns.faded(colour, on ? 0.16 : 0.06));
        gc.fillPolygon(xs, ys, 5);
        gc.setStroke(colour);
        gc.setLineWidth(on ? 1.6 : 1.1);
        if (front.service == null) {
            gc.setLineDashes(4, 3);
        }
        gc.strokePolygon(xs, ys, 5);
        gc.setLineDashes();
        double left = front.tiny ? x + ManifestPlan.PLATE + 6 : x + 9;
        Font font = front.tiny ? FineSigns.TIGHT : FineSigns.STRONG;
        // One that is called as those behind it says where it leads instead.
        if (!front.tiny || front.plates.isEmpty() || front.row.work == null || !front.name.equals(front.row.work.name())) {
            write(gc, cut(front.name, font, x + wide - 14 - left - (flaws.isEmpty() ? 0 : 14)), left, y + 13,
                    front.service == null ? MUTED : TEXT, font);
        }
        if (!flaws.isEmpty()) {
            sign(gc, x + wide - 16, y + 13, ManifestWords.ink(flaws.get(0)));
        }
        for (Plate plate : front.plates) {
            plate(gc, plate, x, plate.y + up, wide, colour);
        }
        if (front.service == null && !front.tiny) {
            write(gc, t("not in these files"), x + 9, y + tall - 10, QUIET, FineSigns.SMALLEST);
        }
    }

    private void plate(GraphicsContext gc, Plate plate, double x, double y, double wide, Color colour) {
        double px = x - 1;
        boolean missing = plate.way == null;
        Color ink = missing && plate.front.service != null ? FineSigns.FAULT : colour;
        boolean hot = hands != null && plate.front.service != null && hit(px, y - 9, wide, 19, () ->
                hands.open(plate.front.service, Part.WAYS, plate.way));
        if (hot) {
            under = plate.front.service;
        }
        gc.setFill(WELL);
        gc.fillRect(px, y - 8.5, ManifestPlan.PLATE, 17);
        gc.setFill(MapSigns.faded(ink, hot ? 0.4 : 0.15));
        gc.fillRect(px, y - 8.5, ManifestPlan.PLATE, 17);
        gc.setStroke(ink);
        gc.setLineWidth(1.1);
        if (missing) {
            gc.setLineDashes(3, 2);
        }
        gc.strokeRect(px + 0.5, y - 8, ManifestPlan.PLATE - 1, 16);
        gc.setLineDashes();
        String asked = cut(plate.asked, FineSigns.SAID, ManifestPlan.PLATE - 6);
        write(gc, asked, px + (ManifestPlan.PLATE - width(asked, FineSigns.SAID)) / 2, y, hot ? Color.WHITE : ink, FineSigns.SAID);
        boolean named = plate.front.tiny && plate == plate.front.plates.get(0)
                && (plate.front.row.work == null || !plate.front.name.equals(plate.front.row.work.name()));
        if (plate.way == null || named) {
            return;
        }
        String to = plate.way.node() > 0 ? ":" + plate.way.node() : plate.way.target().equals(String.valueOf(plate.way.port())) ? "" : "→ "
                + plate.way.target();
        write(gc, cut(to, FineSigns.SAID, wide - ManifestPlan.PLATE - 18), px + ManifestPlan.PLATE + 7, y, MUTED, FineSigns.SAID);
    }

    /** From a service to those behind it, or to nobody. */
    private void leads(GraphicsContext gc, ManifestPlan its, Front front, double up, double t) {
        double x = its.frontX + its.frontWide + 1;
        double y = Math.round(front.middle());
        Color colour = front.open ? MapSigns.AMBER : MapSigns.GREEN;
        if (front.service == null) {
            return;
        }
        gc.save();
        gc.translate(0, up);
        if (front.row.work == null) {
            boolean grave = view.of(front.service).stream().anyMatch(flaw -> flaw.kind() == ManifestCheck.Kind.NOBODY);
            Color ink = grave ? FineSigns.FAULT : MUTED;
            FineSigns.dashed(gc, strand(front, new double[]{x + 2, y, its.boxX - 6, y}), ink, 1.3);
            if (grave) {
                BoxSigns.cross(gc, its.boxX - 2, y, 4, ink);
            }
            write(gc, grave ? t("leads to nobody") : t("those it leads to are not in these files"), its.boxX + 10, y, ink, FineSigns.SAID);
        } else {
            double to = Math.round(front.row.middle());
            double turn = its.frontX + its.frontWide + 20;
            double[] p = Math.abs(to - y) < 1.5 ? new double[]{x + 1, y, its.boxX - 5, y}
                    : new double[]{x + 1, y, turn, y, turn, to, its.boxX - 5, to};
            FineSigns.cable(gc, strand(front, p), MapSigns.faded(colour, 0.95), 1.5);
            MapSigns.arrow(gc, its.boxX - 1, p[p.length - 1], 1, colour);
            for (Row other : front.others) {
                double y2 = Math.round(other.middle());
                FineSigns.cable(gc, strand(List.of(System.identityHashCode(front), System.identityHashCode(other)),
                        new double[]{x + 1, y, turn, y, turn, y2, its.boxX - 5, y2}), MapSigns.faded(colour, 0.95), 1.5);
                MapSigns.arrow(gc, its.boxX - 1, y2, 1, colour);
            }
        }
        gc.restore();
    }

    /** What runs: what it is made from, how many of it there are and what it may take. */
    private void crate(GraphicsContext gc, ManifestPlan its, Row row, double up) {
        Thing work = row.work;
        double x = its.boxX;
        double y = Math.round(row.y + up);
        double wide = its.boxWide;
        boolean hot = hands != null && hit(x - 2, y - 2, wide + 5, row.box + 5, () -> hands.open(work, null, null));
        if (hot) {
            under = work;
        }
        boolean off = work.work().copies() == 0;
        Crate.draw(gc, x, y, wide, row.box, MapSigns.HOUSE, off ? Crate.Look.OFF : Crate.Look.PLAIN, hot || same(chosen, work));
        double left = x + 11;
        double room = wide - Crate.DOOR - 20;
        if (its.size == ManifestPlan.Size.TINY) {
            named(gc, work, left, y + row.box / 2 + 1, room);
            return;
        }
        // When it runs tells what it is.
        String kind = its.size == ManifestPlan.Size.SMALL && !work.work().schedule().isEmpty() ? ManifestWords.copies(work, view.all()) : "";
        if (kind.isEmpty() || width(kind, FineSigns.SMALLEST) + width(ManifestWords.name(work), FineSigns.WHO) + 12 > room) {
            kind = ManifestWords.kind(work);
        }
        double told = width(kind, FineSigns.SMALLEST);
        List<Flaw> flaws = view.of(work);
        String name = cut(ManifestWords.name(work), FineSigns.WHO, Math.max(room * 0.6, room - told - 10));
        double end = left + write(gc, name, left, y + (its.size == ManifestPlan.Size.SMALL ? 16 : 18), TEXT, FineSigns.WHO);
        if (left + room - told > end + 8) {
            write(gc, kind, left + room - told, y + (its.size == ManifestPlan.Size.SMALL ? 16 : 18), QUIET, FineSigns.SMALLEST);
        }
        List<Container> all = work.work().containers();
        double at = y + (its.size == ManifestPlan.Size.SMALL ? 33 : 36);
        int shown = its.size == ManifestPlan.Size.SMALL ? 1 : Math.min(3, all.size());
        for (int i = 0; i < shown && i < all.size(); i++) {
            Container one = all.get(i);
            double from = left;
            if (one.first()) {
                // It runs before the others, and ends.
                from += write(gc, "1", left, at, MapSigns.CYAN, FineSigns.SMALLEST) + 6;
            }
            String version = ManifestWords.version(one.image());
            double space = left + room - from - (its.size == ManifestPlan.Size.SMALL ? marks(gc, work, left + room, at) : 0);
            // The version keeps half of the line when both are long.
            double asWide = width(ManifestWords.image(one.image()), FineSigns.SAID);
            double figure = version.isEmpty() ? 0 : Math.min(Math.max(space * 0.5, space - asWide - 8), width(version, FineSigns.SAID)) + 8;
            double to = from + write(gc, cut(ManifestWords.image(one.image()), FineSigns.SAID, space - figure), from, at,
                    one.image().isEmpty() ? FineSigns.FAULT : MUTED,
                    FineSigns.SAID);
            write(gc, cut(version, FineSigns.SAID, figure - 8), to + 8, at, MapSigns.DIM, FineSigns.SAID);
            at += 17;
        }
        if (its.size == ManifestPlan.Size.FULL) {
            copies(gc, work, left, at + 1, room);
        }
        if (!flaws.isEmpty()) {
            flaw(gc, its, row, flaws, x, y + row.box);
        }
        if (!view.mine(work)) {
            write(gc, cut(view.file(work), FineSigns.SMALLEST, wide), x + 12, y + row.box + 11, MUTED, FineSigns.SMALLEST);
        }
    }

    /** One line for all of it: its name, whether something is wrong, and how many of it there are. */
    private void named(GraphicsContext gc, Thing work, double x, double y, double room) {
        String name = ManifestWords.name(work);
        double wide = width(name, FineSigns.TIGHT);
        double end = x + room;
        List<Flaw> flaws = view.of(work);
        if (!flaws.isEmpty()) {
            sign(gc, end - 5, y, ManifestWords.ink(flaws.get(0)));
            end -= 17;
        }
        // Its name comes first: what does not fit beside it is told once it is open.
        if (wide + 60 <= end - x) {
            end -= marks(gc, work, end, y);
        }
        double at = x + write(gc, cut(name, FineSigns.TIGHT, end - x), x, y, TEXT, FineSigns.TIGHT) + 10;
        String image = work.work().containers().stream().filter(one -> !one.first()).map(Container::image).findFirst().orElse("");
        String made = ManifestWords.image(image);
        if (image.isEmpty() || at + width(made, FineSigns.SMALLEST) > end) {
            return;
        }
        at += write(gc, made, at, y, MUTED, FineSigns.SMALLEST) + 7;
        String version = ManifestWords.version(image);
        if (at + width(version, FineSigns.SMALLEST) <= end) {
            write(gc, version, at, y, QUIET, FineSigns.SMALLEST);
        }
    }

    /** In a small box, how many of it there are, or when it runs. @return the room it takes at the end of the line */
    private double marks(GraphicsContext gc, Thing work, double right, double y) {
        int many = work.work().copies();
        boolean some = work.work().schedule().isEmpty() && !work.kind().equals("Pod") && !work.kind().equals("Job") && many > 0;
        if (some && many <= 5) {
            for (int i = 0; i < many; i++) {
                gc.setFill(MapSigns.faded(MapSigns.HOUSE, 0.75));
                gc.fillRect(Math.round(right - (i + 1) * 9) + 2, y - 3, 6, 6);
            }
            return many * 9 + 8;
        }
        String words = some ? "×" + many : work.kind().equals("Pod") || work.kind().equals("Job") ? "" : ManifestWords.copies(work, view.all());
        double wide = width(words, FineSigns.SMALLEST);
        if (words.isEmpty() || wide > 90) {
            return 0;
        }
        write(gc, words, right - wide, y, many == 0 ? QUIET : MapSigns.DIM, FineSigns.SMALLEST);
        return wide + 10;
    }

    /** Its copies side by side, those there may be more of only outlined; and the memory each one may take. */
    private void copies(GraphicsContext gc, Thing work, double x, double y, double room) {
        int[] between = ManifestWords.between(work, view.all());
        int least = between == null ? work.work().copies() : between[0];
        int most = between == null ? least : between[1];
        double at = x;
        if (work.work().copies() >= 0 && !work.kind().equals("Pod") && !work.kind().endsWith("Job")) {
            for (int i = 0; i < Math.min(8, most); i++, at += 10) {
                gc.setStroke(MapSigns.HOUSE);
                gc.setLineWidth(1);
                gc.strokeRect(at + 0.5, y - 3.5, 7, 7);
                if (i < least) {
                    gc.setFill(MapSigns.faded(MapSigns.HOUSE, 0.75));
                    gc.fillRect(at + 0.5, y - 3.5, 7, 7);
                }
            }
            at += most > 0 ? 4 : 0;
        }
        at += write(gc, cut(ManifestWords.copies(work, view.all()), FineSigns.SAID, room), at, y, work.work().copies() == 0 ? QUIET : MapSigns.DIM,
                FineSigns.SAID) + 12;
        long memory = work.work().containers().stream().filter(one -> !one.first()).mapToLong(Container::memory).sum();
        if (memory > 0) {
            write(gc, cut(ManifestWords.size(memory), FineSigns.SAID, x + room - at), at, y, MUTED, FineSigns.SAID);
        }
    }

    /** The first thing that is wrong with it, and how many more there are. */
    private void flaw(GraphicsContext gc, ManifestPlan its, Row row, List<Flaw> flaws, double x, double y) {
        Flaw flaw = flaws.get(0);
        Color colour = ManifestWords.ink(flaw);
        boolean hot = hands != null && hit(x, y + 2, its.boxWide, 19, () -> hands.open(row.work, Part.FLAWS, flaw));
        // The calls leave from the left of its wall.
        double from = x + 12 + its.calls.stream().filter(call -> call.from() == row).count() * 9
                + (its.calls.stream().anyMatch(call -> call.from() == row) ? 12 : 0);
        sign(gc, from, y + 12, colour);
        String more = flaws.size() > 1 ? "+" + (flaws.size() - 1) : "";
        // Few things given leave the room on the right to the words.
        double end = row.holds.size() < 3 ? w(its) : x + its.boxWide;
        String words = cut(ManifestWords.said(flaw), FineSigns.SAID, end - from - 16 - width(more, FineSigns.SAID));
        double to = from + 11 + write(gc, words, from + 11, y + 12, hot ? Color.WHITE : colour, FineSigns.SAID);
        write(gc, more, to + 8, y + 12, MUTED, FineSigns.SAID);
    }

    /** @return under the pointer, or not */
    private boolean over(Row row, Hold hold, double x, double y, double wide, double tall) {
        boolean its = view.mine(hold.its);
        boolean hot = hands != null && hit(x, y - tall / 2, wide, tall, () -> hands.open(its ? hold.its : row.work, its ? null : Part.GIVEN,
                hold.name));
        if (hot && hold.its != null) {
            under = hold.its;
        }
        return hot;
    }

    private static boolean lost(Hold hold) {
        return hold.its == null && hold.role != Role.OTHER && hold.own < 0;
    }

    private static Color ink(Hold hold) {
        return hold.role == Role.OTHER ? MapSigns.AMBER : lost(hold) ? MUTED : FineSigns.VIOLET;
    }

    private static void held(GraphicsContext gc, Hold hold, double x, double y) {
        if (hold.role == Role.CLAIM) {
            BoxSigns.disc(gc, x, y, 13, 13, ink(hold), lost(hold));
        } else {
            Glyph.drawThin(gc, hold.role == Role.SECRET ? Glyph.Kind.KEY : hold.role == Role.CONFIG ? Glyph.Kind.FILE : Glyph.Kind.FOLDER, x - 1,
                    Math.round(y - 7), 14, ink(hold));
        }
    }

    /** All it is given on one line: the names as long as they fit, then the signs alone. */
    private void beside(GraphicsContext gc, ManifestPlan its, Row row, double up) {
        double from = its.boxX + its.boxWide + 1;
        double y = Math.round(row.middle() + up);
        double x = its.holdX - 8;
        if (row.holds.isEmpty()) {
            return;
        }
        line(gc, from, y + 0.5, x - 5, y + 0.5, MapSigns.faded(FineSigns.VIOLET, 0.8));
        double left = row.holds.size() * 19;
        for (Hold hold : row.holds) {
            left -= 19;
            double wide = width(hold.name, FineSigns.SMALLEST);
            boolean said = x + 19 + wide + 10 + left <= w(its);
            boolean hot = over(row, hold, x - 3, y, said ? wide + 26 : 19, 20);
            held(gc, hold, x, y);
            if (said) {
                write(gc, hold.name, x + 18, y, hot ? Color.WHITE : lost(hold) ? MUTED : MapSigns.DIM, FineSigns.SMALLEST);
            }
            x += said ? wide + 28 : 19;
        }
    }

    private void holds(GraphicsContext gc, ManifestPlan its, Row row, double up) {
        if (its.size == ManifestPlan.Size.TINY) {
            beside(gc, its, row, up);
            return;
        }
        double from = its.boxX + its.boxWide + 1;
        double y1 = row.middle();
        double turn = from + 14;
        double x = its.holdX;
        int shown = row.shown(its.size);
        if (shown < row.holds.size()) {
            double y = row.holds.get(shown).y;
            boolean hot = hands != null && hit(x - 4, y + up - 10, 60, 20, () -> hands.open(row.work, Part.GIVEN, null));
            gc.save();
            gc.translate(0, up);
            FineSigns.cable(gc, strand("more" + System.identityHashCode(row), new double[]{from, y1, turn, y1, turn, y, x - 6, y}),
                    MapSigns.faded(FineSigns.VIOLET, 0.8), 1.2);
            gc.restore();
            write(gc, "+" + (row.holds.size() - shown), x, y + up, hot ? Color.WHITE : MUTED, FineSigns.SAID);
        }
        for (Hold hold : row.holds.subList(0, shown)) {
            boolean lost = lost(hold);
            Color colour = ink(hold);
            double[] p = Math.abs(hold.y - y1) < 1.5 ? new double[]{from, hold.y, x - 6, hold.y}
                    : new double[]{from, y1, turn, y1, turn, hold.y, x - 6, hold.y};
            gc.save();
            gc.translate(0, up);
            if (lost) {
                FineSigns.dashed(gc, strand(hold, p), colour, 1.1);
            } else {
                FineSigns.cable(gc, strand(hold, p), MapSigns.faded(colour, 0.8), 1.2);
            }
            gc.restore();
            double y = hold.y + up;
            boolean hot = over(row, hold, x - 4, y, w(its) - x, 20);
            held(gc, hold, x, y);
            String place = hold.own > 0 ? ManifestWords.size(hold.own) : hold.role == Role.CLAIM && !ManifestWords.room(hold.its).isEmpty()
                    ? ManifestWords.room(hold.its) : ManifestWords.place(hold.takes);
            String name = cut(hold.name, FineSigns.SAID, w(its) - x - 19);
            double end = x + 19 + write(gc, name, x + 19, y, hot ? Color.WHITE : lost ? MUTED : MapSigns.DIM, FineSigns.SAID) + 8;
            if (end + width(place, FineSigns.SMALLEST) <= w(its)) {
                write(gc, place, end, y, QUIET, FineSigns.SMALLEST);
            }
        }
    }

    private static double w(ManifestPlan its) {
        return its.w - 6;
    }

    /** What has to do with nothing else. */
    private void apart(GraphicsContext gc, ManifestPlan its, double w, double up) {
        if (its.apart.isEmpty()) {
            return;
        }
        int abreast = its.abreast();
        double wide = Math.min(420, w / abreast - 6);
        for (int i = 0; i < its.apart.size(); i++) {
            Thing one = its.apart.get(i);
            double x = TRUNK + 20 + i % abreast * wide;
            double y = its.under + up + i / abreast * 26;
            boolean hot = hands != null && hit(x - 6, y - 12, wide - 10, 24, () -> hands.open(one, null, null));
            boolean on = hot || same(chosen, one);
            Glyph.Kind glyph = switch (one.role()) {
                case CONFIG -> Glyph.Kind.FILE;
                case SECRET -> Glyph.Kind.KEY;
                case CLAIM -> Glyph.Kind.BOX;
                case SCALER -> Glyph.Kind.ARROWS;
                case DOOR -> Glyph.Kind.GLOBE;
                default -> Glyph.Kind.SHIELD;
            };
            if (one.role() == Role.CLAIM) {
                BoxSigns.disc(gc, x, y, 13, 13, FineSigns.VIOLET, false);
            } else {
                Glyph.drawThin(gc, glyph, x, Math.round(y - 7), 14, one.role() == Role.OTHER ? MUTED : FineSigns.VIOLET);
            }
            double end = x + 22 + write(gc, cut(ManifestWords.name(one), FineSigns.LINE, wide * 0.55), x + 22, y, on ? Color.WHITE : MapSigns.DIM,
                    FineSigns.LINE) + 9;
            end += write(gc, cut(ManifestWords.kind(one), FineSigns.SAID, x + wide - 24 - end), end, y, QUIET, FineSigns.SAID) + 9;
            List<Flaw> flaws = view.of(one);
            if (!flaws.isEmpty()) {
                sign(gc, end + 4, y, ManifestWords.ink(flaws.get(0)));
            }
        }
    }
}
