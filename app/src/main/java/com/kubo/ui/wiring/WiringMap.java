package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.network.Firewall;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.DrawnMap;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import com.kubo.ui.wiring.WiringItem.Chip;
import com.kubo.ui.wiring.WiringItem.Role;
import com.kubo.ui.wiring.WiringItem.State;
import com.kubo.ui.wiring.WiringPick.OfCall;
import com.kubo.ui.wiring.WiringPick.OfNet;
import com.kubo.ui.wiring.WiringPick.OfNode;
import com.kubo.ui.wiring.WiringPlan.Entry;
import com.kubo.ui.wiring.WiringPlan.Group;
import com.kubo.ui.wiring.WiringPlan.Zone;
import com.kubo.ui.wiring.WiringTree.Cable;
import com.kubo.ui.wiring.WiringTree.Edge;
import com.kubo.ui.wiring.WiringTree.Fate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.Cursor;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

/**
 * The networks of a server as somebody draws them. A port or a name is taken with the pointer and let go on another one, on a network, on
 * the internet or where a new network is: that is how they are tied, plugged and opened. What is only drawn is violet.
 */
final class WiringMap extends DrawnMap {

    /** What is taken with the pointer: one of them, by one of its ports or by its name, or the internet when it is nobody. */
    record Grip(WiringItem item, Chip chip) {
    }

    /** Where it is let go. */
    sealed interface Place {
        record OnItem(WiringItem item, Chip chip) implements Place {
        }

        record OnZone(Zone zone) implements Place {
        }

        record OnDock(Dock dock) implements Place {
        }
    }

    enum Dock { INTERNET, CLOSED, OPEN, OFF }

    interface Hands {
        /** @param pick null for nothing */
        void pick(WiringPick pick);

        void make(boolean closed);

        void drop(Grip grip, Place place);

        /** What was taken out of a network comes back to it. */
        void again(WiringItem item);

        void again(Net net);

        /** Only root may read the firewall. */
        void root();
    }

    private static final double SHIELD = 30;
    private static final double SHIELD_TALL = 36;
    private static final double DOCK = 50;
    private static final double GLIDE = 0.26;
    private static final double GHOST = 168;

    private Wiring was;
    private Wiring now;
    private Hands hands;
    /** Whether something can be changed on it, or only looked at. */
    private boolean draws;
    private WiringPlan plan;
    private double planned;
    private WiringPick picked;
    /** What is under the pointer, as the last picture found it. */
    private WiringPick lit;
    private WiringPick next;
    private double px = -1;
    private double py = -1;

    private Grip held;
    private double fromX;
    private double fromY;
    private boolean dragging;
    private final Map<Dock, double[]> docks = new HashMap<>();

    /** Where everything stood before the last change, and when that was. */
    private final Map<String, double[]> stood = new HashMap<>();
    private final Map<String, double[]> framed = new HashMap<>();
    private double since = -10;
    private double done = 1;

    WiringMap() {
        addEventHandler(MouseEvent.MOUSE_MOVED, this::at);
        addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            if (!dragging) {
                px = -1;
                py = -1;
            }
        });
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            at(event);
            held = event.getButton() == MouseButton.PRIMARY && draws ? grip(px, py) : null;
            fromX = px;
            fromY = py + offset();
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            at(event);
            if (held != null && !dragging && Math.hypot(px - fromX, py + offset() - fromY) > 5) {
                dragging = true;
                setCursor(Cursor.CLOSED_HAND);
            }
            if (dragging) {
                paint();
            }
        });
        addEventHandler(MouseEvent.MOUSE_RELEASED, event -> {
            at(event);
            Grip grip = held;
            boolean moved = dragging;
            Place place = moved ? place(px, py) : null;
            held = null;
            dragging = false;
            if (moved) {
                setCursor(Cursor.DEFAULT);
                if (place != null) {
                    hands.drop(grip, place);
                }
                paint();
            }
        });
        setOnBlank(() -> {
            if (hands != null) {
                Cable cable = near();
                hands.pick(cable == null ? null : OfCall.of(cable.edge().call()));
            }
        });
    }

    private void at(MouseEvent event) {
        px = event.getX();
        py = event.getY();
    }

    void setHands(Hands hands) {
        this.hands = hands;
        this.draws = true;
    }

    /** Nothing changes on it: what is clicked is only lit, with all it has to do with. */
    void onlyLooked() {
        this.draws = false;
        this.hands = new Hands() {
            @Override
            public void pick(WiringPick pick) {
                WiringMap.this.pick(pick);
            }

            @Override
            public void make(boolean closed) {
            }

            @Override
            public void drop(Grip grip, Place place) {
            }

            @Override
            public void again(WiringItem item) {
            }

            @Override
            public void again(Net net) {
            }

            @Override
            public void root() {
            }
        };
    }

    /** @param was what the server has; @param now what is drawn, the same for what is only looked at */
    void show(Wiring was, Wiring now) {
        if (now == this.now && was == this.was) {
            paint();
            return;
        }
        if (plan != null && getWidth() > 0) {
            remember();
        }
        this.was = was;
        this.now = now;
        plan = null;
        paint();
    }

    void pick(WiringPick pick) {
        picked = pick;
        follow();
        paint();
    }

    private WiringPlan plan(double w) {
        if (plan == null || planned != w) {
            plan = Worn.as(this, () -> WiringPlan.of(was, now, w, TOP + 6));
            planned = w;
        }
        return plan;
    }

    @Override
    protected void forget() {
        plan = null;
        stood.clear();
        framed.clear();
    }

    @Override
    protected double content(double width) {
        return now == null || width <= 0 ? 0 : plan(width).tall + (dragging ? DOCK : 0);
    }

    @Override
    protected double[] picked() {
        if (plan == null || picked == null) {
            return null;
        }
        Zone zone = picked instanceof OfNet its ? plan.zone(its.net()) : null;
        if (zone != null) {
            return new double[]{zone.y - 24, zone.y + zone.tall + 14};
        }
        if (picked instanceof OfCall its) {
            return tie(its);
        }
        WiringItem item = picked instanceof OfNode its ? plan.places(its.node()).stream().findFirst().orElse(null) : null;
        return item == null ? null : new double[]{item.y - 60, item.y + 40};
    }

    /** Where a tie is drawn, with the name of the network it goes by. */
    private double[] tie(OfCall its) {
        for (Zone zone : plan.zones) {
            for (Cable cable : zone.tree.cables) {
                if (its.is(cable.edge().call())) {
                    double top = Double.MAX_VALUE;
                    double bottom = 0;
                    for (int i = 1; i < cable.points().length; i += 2) {
                        top = Math.min(top, cable.points()[i]);
                        bottom = Math.max(bottom, cable.points()[i]);
                    }
                    return new double[]{Math.max(zone.y - 24, top - 60), bottom + 40};
                }
            }
        }
        return null;
    }

    // Moving from one drawing to the next

    private static String key(WiringItem item) {
        return item.node.name() + "\n" + (item.net == null ? "" : item.net.name()) + "\n" + item.role;
    }

    private void remember() {
        Map<String, double[]> items = new HashMap<>();
        Map<String, double[]> zones = new HashMap<>();
        for (Zone zone : plan.zones) {
            zones.put(zone.name(), frame(zone));
            zone.tree.items.forEach(item -> items.put(key(item), spot(item)));
        }
        plan.groups.forEach(group -> group.items().forEach(item -> items.put(key(item) + group.who(), spot(item))));
        stood.clear();
        stood.putAll(items);
        framed.clear();
        framed.putAll(zones);
        since = System.nanoTime() / 1e9;
    }

    private double[] spot(WiringItem item) {
        double[] old = stood.get(key(item));
        return old == null || done >= 1 ? new double[]{item.x, item.y}
                : new double[]{old[0] + (item.x - old[0]) * done, old[1] + (item.y - old[1]) * done};
    }

    private double[] frame(Zone zone) {
        double[] old = framed.get(zone.name());
        double[] now = {zone.x, zone.y, zone.wide, zone.tall};
        if (old != null && done < 1) {
            for (int i = 0; i < 4; i++) {
                now[i] = old[i] + (now[i] - old[i]) * done;
            }
        }
        return now;
    }

    // What is looked at

    private WiringPick focus() {
        return dragging ? null : lit != null ? lit : picked;
    }

    private double alpha(WiringItem item) {
        return shown(item) ? 1 : DIM;
    }

    private boolean shown(WiringItem item) {
        return switch (focus()) {
            case null -> true;
            case OfNet its -> item.net != null && item.net.name().equals(its.net());
            case OfNode its -> item.is(its.node()) || tied(item, its.node());
            case OfCall its -> (item.is(its.from()) || item.is(its.to())) && (item.net == null || drawn(its, item.net.name()));
        };
    }

    private boolean tied(WiringItem item, String node) {
        if (item.net == null) {
            return plan.near.stream().anyMatch(edge -> edge.call().from().equals(node) && item.is(edge.call().to())
                    || edge.call().to().equals(node) && item.is(edge.call().from()));
        }
        Zone zone = plan.zone(item.net.name());
        return zone != null && zone.tree.cables.stream().map(Cable::edge).anyMatch(edge -> edge.from() == item && edge.to().is(node)
                || edge.to() == item && edge.from().is(node));
    }

    private boolean drawn(OfCall call, String net) {
        Zone zone = plan.zone(net);
        return zone != null && zone.tree.cables.stream().anyMatch(cable -> call.is(cable.edge().call()));
    }

    private boolean shown(Edge edge) {
        return switch (focus()) {
            case null -> true;
            case OfNet its -> edge.from() != null && edge.from().net != null && edge.from().net.name().equals(its.net());
            case OfNode its -> edge.call().from().equals(its.node()) || edge.call().to().equals(its.node());
            case OfCall its -> its.is(edge.call());
        };
    }

    private boolean shown(Zone zone) {
        return switch (focus()) {
            case null -> true;
            case OfNet its -> zone.name().equals(its.net());
            case OfNode its -> zone.tree.items.stream().anyMatch(item -> item.is(its.node()));
            case OfCall its -> zone.tree.cables.stream().anyMatch(cable -> its.is(cable.edge().call()));
        };
    }

    /** The line under the pointer. */
    private Cable near() {
        if (plan == null || px < 0) {
            return null;
        }
        Cable best = null;
        double least = 7;
        for (Zone zone : plan.zones) {
            for (Cable cable : zone.tree.cables) {
                double far = strand(cable.points()).distanceTo(px, py + offset());
                if (far < least) {
                    least = far;
                    best = cable;
                }
            }
        }
        return best;
    }

    // Taking and letting go

    private Grip grip(double x, double y) {
        if (now == null || plan == null) {
            return null;
        }
        if (Math.hypot(x - TRUNK, y + offset() - 32) < 28) {
            return new Grip(null, null);
        }
        WiringItem item = item(x, y);
        return item == null || item.state == State.GONE ? null : new Grip(item, chip(item, x, y));
    }

    private WiringItem item(double x, double y) {
        double at = y + offset();
        for (Zone zone : plan.zones) {
            for (WiringItem item : zone.tree.items) {
                if (item.holds(x, at)) {
                    return item;
                }
            }
        }
        for (Group group : plan.groups) {
            for (WiringItem item : group.items()) {
                if (item.holds(x, at)) {
                    return item;
                }
            }
        }
        return null;
    }

    private Chip chip(WiringItem item, double x, double y) {
        return item.chip(x, y + offset());
    }

    private Place place(double x, double y) {
        if (x < 0 || x > getWidth() || y < 0 || y > getHeight()) {
            return null;
        }
        for (Map.Entry<Dock, double[]> one : docks.entrySet()) {
            double[] box = one.getValue();
            if (x >= box[0] && x <= box[0] + box[2] && y >= box[1] && y <= box[1] + box[3]) {
                return new Place.OnDock(one.getKey());
            }
        }
        if (y > getHeight() - DOCK) {
            return null;
        }
        if (held.item() != null && (Math.hypot(x - TRUNK, y + offset() - 32) < 34 || open(x, y))) {
            return new Place.OnDock(Dock.INTERNET);
        }
        WiringItem item = item(x, y);
        if (item != null && (held.item() == null || !item.is(held.item().node.name())) && item.state != State.GONE) {
            return new Place.OnItem(item, chip(item, x, y));
        }
        double at = y + offset();
        for (Zone zone : plan.zones) {
            boolean mine = held.item() == null || zone.net == null || zone.state == State.GONE
                    || held.item().node.on(zone.name());
            if (!mine && x >= zone.x && x <= zone.x + zone.wide && at >= zone.y - 12 && at <= zone.y + zone.tall) {
                return new Place.OnZone(zone);
            }
        }
        return null;
    }

    /** On the name of what is open to the internet. */
    private boolean open(double x, double y) {
        return x > WiringPlan.RING - 14 && x < WiringPlan.NAMED + width(WiringWords.who(Who.WORLD), FineSigns.STRONG) + 12
                && plan.groups.stream().anyMatch(group -> group.who() == Who.WORLD && Math.abs(y + offset() - group.y()) < 14);
    }

    // The picture

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (now == null || w < 300) {
            return;
        }
        if (dragging) {
            creep(h);
        }
        WiringPlan its = plan(w);
        double past = System.nanoTime() / 1e9 - since;
        double k = Math.max(0, Math.min(1, past / GLIDE));
        done = k * k * (3 - 2 * k);
        double up = -Math.round(offset());
        next = null;
        Place place = dragging ? place(px, py) : null;
        entries(gc, its, up);
        sky(gc, w, up, t, its);
        for (Group group : its.groups) {
            group(gc, group, up, place);
        }
        for (Zone zone : its.zones) {
            if (zone.y + up < h + 40 && zone.y + zone.tall + up > -40) {
                zone(gc, zone, up, place);
            }
        }
        gc.setGlobalAlpha(done);
        for (int pass = 0; pass < 2; pass++) {
            for (Zone zone : its.zones) {
                for (Cable cable : zone.tree.cables) {
                    if (shown(cable.edge()) == (pass == 1)) {
                        cable(gc, cable, up, t);
                    }
                }
            }
        }
        gc.setGlobalAlpha(1);
        for (Zone zone : its.zones) {
            for (WiringItem item : zone.tree.items) {
                if (item.y + up < h + 20 && item.y + up > -100) {
                    item(gc, item, up, place, "");
                }
            }
        }
        near(gc, its, up, t);
        if (dragging) {
            dock(gc, w, h);
            pulled(gc, up, place);
        } else {
            docks.clear();
        }
        if (next == null) {
            Cable cable = near();
            next = cable == null || focused(cable) ? null : OfCall.of(cable.edge().call());
        }
        if (!java.util.Objects.equals(next, lit) || done < 1) {
            lit = next;
            javafx.application.Platform.runLater(this::paint);
        }
    }

    /** Nothing lies over it. */
    private boolean focused(Cable cable) {
        return px < 0 || cable == null;
    }

    /** Near an edge, what is out of sight comes in. */
    private void creep(double h) {
        if (py >= 0 && py < 34) {
            scrollTo(offset() - 9);
        } else if (py > h - DOCK - 34 && py < h - DOCK) {
            scrollTo(offset() + 9);
        }
    }

    private static Strand strand(double... p) {
        return p.length == 4 && p[1] == p[3] ? Strand.line(p[0], p[1], p[2], p[3]) : Strand.bent(FineSigns.ROUND, p);
    }

    private static Color mixed(Color colour, double strength) {
        return Worn.over(colour, strength);
    }

    // The internet, the firewall, and what comes in

    private void sky(Brush gc, double w, double up, double t, WiringPlan its) {
        long unread = now.nodes().stream().flatMap(node -> node.doors().stream()).filter(door -> door.who() == Who.UNKNOWN).count();
        if (its.open() == 0 && unread > 0) {
            world(gc, up, t, false, unread == 1 ? t("1 unknown") : t("{0} unknown", unread));
        } else {
            world(gc, up, t, its.open());
        }
        if (draws && !dragging && now.site().docker()) {
            double wide = Math.min(GHOST, (w - RIGHT - 12) / 2);
            ghost(gc, w - 2 * wide - 12, Math.round(up + 15), wide, 34, t("closed network"), () -> hands.make(true));
            ghost(gc, w - wide - 1, Math.round(up + 15), wide, 34, t("open network"), () -> hands.make(false));
        }
        double y = up + WALL;
        Firewall wall = now.site().wall();
        Color colour = WiringWords.colour(wall);
        double x = TRUNK + SHIELD / 2 + 12;
        double from = x;
        x += write(gc, WiringWords.name(wall), x, y, colour, FineSigns.HEAD) + 8;
        boolean asks = draws && wall.unread();
        double told = width(WiringWords.wall(wall), FineSigns.SAID);
        boolean hot = asks && hit(x - 4, y - 11, told + 8, 22, hands::root);
        if (asks) {
            line(gc, x, y + 9, x + told, y + 9, hot ? TEXT : FineSigns.UNDER);
        }
        x += write(gc, WiringWords.wall(wall), x, y, hot ? TEXT : MUTED, FineSigns.SAID) + 10;
        long boxes = now.nodes().stream().filter(com.kubo.model.wiring.Node::container).count();
        String why = WiringWords.docker(now.site());
        String said = why != null ? why : boxes == 1 ? t("1 container") : t("{0} containers", boxes);
        double words = width(said, FineSigns.SAID);
        double name = width(t("server"), FineSigns.HEAD);
        boolean shut = draws && now.site().engine() == Availability.NO_PERMISSION;
        boolean over = shut && hit(w - words - 18, y - 11, words + 8, 22, hands::root);
        if (shut) {
            line(gc, w - words - 14, y + 9, w - 14, y + 9, over ? TEXT : FineSigns.UNDER);
        }
        write(gc, said, w - words - 14, y, over ? TEXT : MUTED, FineSigns.SAID);
        write(gc, t("server"), w - words - name - 22, y, MapSigns.CYAN, FineSigns.HEAD);
        line(gc, x, y, w - words - name - 32, y, FineSigns.WALL);
        line(gc, w - 8, y, w, y, FineSigns.WALL);
        line(gc, 0, y, TRUNK - SHIELD / 2 - 6, y, FineSigns.WALL);
        MapSigns.shield(gc, TRUNK + 0.5, y, SHIELD, SHIELD_TALL, colour, wall.isEnforcing(), !wall.unread());
    }

    private Color ink(Entry entry) {
        return WiringWords.colour(entry.chip().door, entry.chip().who);
    }

    private void entries(Brush gc, WiringPlan its, double up) {
        double top = WALL + up + SHIELD_TALL / 2 - 2;
        for (Group group : its.groups) {
            way(gc, group, top, up);
        }
        for (int pass = 0; pass < 2; pass++) {
            for (Entry entry : its.entries) {
                boolean full = shown(entry.item());
                if (full != (pass == 1)) {
                    continue;
                }
                double[] p = entry.points();
                double[] all = new double[p.length + 4];
                all[0] = TRUNK + 0.5;
                all[1] = top;
                all[2] = TRUNK + 0.5;
                all[3] = p[1] + up;
                for (int i = 0; i < p.length; i += 2) {
                    all[i + 4] = p[i];
                    all[i + 5] = p[i + 1] + up;
                }
                if (p[0] == 0) {
                    // Straight in: its first point is on what comes down.
                    all = java.util.Arrays.copyOfRange(all, 0, all.length);
                    double[] less = new double[all.length - 2];
                    System.arraycopy(all, 0, less, 0, 4);
                    System.arraycopy(all, 6, less, 4, all.length - 6);
                    all = less;
                }
                Color colour = entry.item().state == State.NEW || entry.chip().changed ? WiringWords.DRAWN : ink(entry);
                gc.setGlobalAlpha(done);
                if (colour == WiringWords.DRAWN) {
                    FineSigns.dashed(gc, strand(all), mixed(colour, full ? 0.95 : 0.3), 1.4);
                } else {
                    FineSigns.cable(gc, strand(all), mixed(colour, full ? 0.72 : 0.2), 1.3);
                }
                gc.setGlobalAlpha(1);
            }
        }
    }

    /** What comes down to one kind of ways into the server itself. */
    private void way(Brush gc, Group group, double top, double up) {
        double x = switch (group.who()) {
            case WORLD -> TRUNK + 0.5;
            case SOME, AT -> TRUNK - 8.5;
            case SHUT, UNKNOWN -> TRUNK - 17.5;
            default -> 0;
        };
        if (x == 0) {
            return;
        }
        double y = group.y() + up;
        Strand strand = strand(x, group.who() == Who.WORLD ? top : top - 8, x, y, WiringPlan.RING - 6, y);
        Color colour = WiringWords.colour(group.who());
        boolean full = focus() == null || group.items().stream().anyMatch(this::shown);
        if (group.who() == Who.SHUT || group.who() == Who.UNKNOWN) {
            gc.setLineDashes(3, 4);
            FineSigns.cable(gc, strand, mixed(colour, full ? 0.6 : 0.2), 1.1);
            gc.setLineDashes();
            if (group.who() == Who.SHUT) {
                stop(gc, x, top + 3, mixed(colour, full ? 0.9 : 0.3));
            }
        } else {
            FineSigns.cable(gc, strand, mixed(colour, full ? 0.72 : 0.2), 1.3);
        }
    }

    private void group(Brush gc, Group group, double up, Place place) {
        double y = Math.round(group.y() + up);
        boolean target = group.who() == Who.WORLD && place instanceof Place.OnDock its && its.dock() == Dock.INTERNET;
        Color colour = target ? Color.WHITE : WiringWords.colour(group.who());
        boolean full = target || focus() == null || group.items().stream().anyMatch(this::shown);
        gc.setGlobalAlpha(full ? 1 : DIM);
        FineSigns.node(gc, WiringPlan.RING, y + 0.5, colour, true);
        write(gc, WiringWords.who(group.who()), WiringPlan.NAMED, y, colour, FineSigns.STRONG);
        gc.setGlobalAlpha(1);
        for (WiringItem item : group.items()) {
            item(gc, item, up, place, group.who().name());
        }
    }

    // A network

    private void zone(Brush gc, Zone zone, double up, Place place) {
        double[] box = frame(zone);
        double x = Math.round(box[0]);
        double y = Math.round(box[1] + up);
        double wide = Math.round(box[2]);
        double tall = Math.round(box[3]);
        Net net = zone.net;
        boolean fresh = !framed.isEmpty() && !framed.containsKey(zone.name());
        gc.setGlobalAlpha((shown(zone) ? 1 : 0.4) * (fresh ? done : 1));
        boolean target = place instanceof Place.OnZone its && its.zone() == zone;
        boolean hot = hands != null && !dragging && hit(x, y - 11, wide, tall + 11, () -> press(zone));
        if (hot && net != null) {
            next = new OfNet(zone.name());
        }
        boolean on = picked instanceof OfNet its && net != null && its.net().equals(net.name());
        Color colour = zone.state == State.NEW ? WiringWords.DRAWN : zone.state == State.GONE ? FineSigns.FAULT : target ? WiringWords.DRAWN
                : net != null && net.usual() ? FineSigns.DEAD : WiringWords.colour(net);
        if (target || on) {
            gc.setFill(MapSigns.faded(colour, target ? 0.09 : 0.05));
            gc.fillRect(x, y, wide, tall);
        }
        gc.setStroke(mixed(colour, target || on ? 1 : zone.state == State.GONE ? 0.55 : hot ? 0.75 : 0.45));
        gc.setLineWidth(target || on ? 1.5 : 1.1);
        if (zone.state != State.PLAIN || net == null) {
            gc.setLineDashes(5, 4);
        }
        gc.strokeRect(x + 0.5, y + 0.5, wide - 1, tall - 1);
        gc.setLineDashes();
        title(gc, zone, x, y, wide, colour);
        if (zone.members == 0 && zone.state != State.GONE) {
            empty(gc, zone, x, y, wide);
        }
        gc.setGlobalAlpha(1);
    }

    private void press(Zone zone) {
        Cable cable = near();
        hands.pick(cable != null ? OfCall.of(cable.edge().call()) : zone.net == null || zone.state == State.GONE ? null : new OfNet(zone.name()));
    }

    /** What it is called, on its upper edge. */
    private void title(Brush gc, Zone zone, double x, double y, double wide, Color colour) {
        Net net = zone.net;
        double at = x + 14;
        if (net == null) {
            String said = t("on no network");
            MapSigns.gap(gc, at - 6, y, width(said, FineSigns.STRONG) + 12);
            write(gc, said, at, y, MUTED, FineSigns.STRONG);
            return;
        }
        String state = zone.state == State.GONE ? t("taken away") : zone.state == State.NEW ? t("new") + " · " + WiringWords.state(net)
                : WiringWords.state(net);
        double right = width(state, FineSigns.SAID);
        double room = wide - 28 - right - 46 - width(net.range(), FineSigns.SAID);
        String name = cut(net.name(), FineSigns.STRONG, Math.max(60, room));
        double words = 18 + width(name, FineSigns.STRONG) + 9 + width(net.range(), FineSigns.SAID);
        MapSigns.gap(gc, at - 6, y, words + 12);
        Color ink = zone.state == State.PLAIN ? net.usual() ? MUTED : WiringWords.colour(net) : colour;
        Glyph.drawThin(gc, net.closed() ? Glyph.Kind.LOCK : Glyph.Kind.GLOBE, at, Math.round(y - 6.5), 13, ink);
        double end = at + 18 + write(gc, name, at + 18, y, ink, FineSigns.STRONG);
        if (zone.state == State.GONE) {
            line(gc, at + 16, y + 1, end + 2, y + 1, FineSigns.FAULT);
        }
        write(gc, net.range(), end + 9, y, MUTED, FineSigns.SAID);
        if (zone.state == State.GONE && draws) {
            String back = t("put back");
            double its = width(back, SMALL);
            MapSigns.gap(gc, x + wide - 14 - its - 6, y, its + 12);
            verb(gc, back, x + wide - 14 - its, y, TEXT, () -> hands.again(net));
            return;
        }
        MapSigns.gap(gc, x + wide - 14 - right - 6, y, right + 12);
        write(gc, state, x + wide - 14 - right, y, zone.turned ? WiringWords.DRAWN : ink, FineSigns.SAID);
    }

    private void empty(Brush gc, Zone zone, double x, double y, double wide) {
        if (!zone.tree.items.isEmpty()) {
            return;
        }
        double middle = y + WiringPlan.HEADER;
        if (!draws || zone.net == null || !zone.net.ours()) {
            write(gc, t("nobody"), x + WiringPlan.PAD, middle, QUIET, FineSigns.SAID);
            return;
        }
        String said = t("plug a container");
        boolean hot = !dragging && hit(x + WiringPlan.PAD - 6, middle - 12, width(said, FineSigns.PLAIN) + 34, 24,
                () -> hands.pick(new OfNet(zone.name())));
        FineSigns.plus(gc, x + WiringPlan.PAD + 7, middle, hot ? Color.WHITE : MUTED);
        write(gc, said, x + WiringPlan.PAD + 22, middle, hot ? Color.WHITE : MUTED, FineSigns.PLAIN);
    }

    // Who is there

    private void item(Brush gc, WiringItem item, double up, Place place, String group) {
        double[] old = done >= 1 ? null : stood.get(key(item) + group);
        double dx = old == null ? 0 : (old[0] - item.x) * (1 - done);
        double dy = old == null ? 0 : (old[1] - item.y) * (1 - done);
        double x = item.x + dx;
        double y = Math.round(item.y + dy + up);
        item.seen(x, item.y + dy);
        boolean gone = item.state == State.GONE;
        boolean fresh = done < 1 && old == null && !stood.isEmpty();
        gc.setGlobalAlpha(alpha(item) * (gone ? 0.8 : 1) * (fresh ? done : 1));
        boolean dead = WiringWords.dead(item.node);
        boolean target = place instanceof Place.OnItem its && its.item() == item;
        double tall = (item.rows() - 1) * WiringItem.PITCH + 24;
        boolean hot = hands != null && !dragging && hit(x - 3, y - 12, item.wide + 6, tall, () -> press(item));
        if (hot) {
            next = OfNode.of(item.node.name());
        }
        for (Chip chip : item.chips) {
            boolean aimed = target && (((Place.OnItem) place).chip() == chip || ((Place.OnItem) place).chip() == null && chip == item.chips.get(0));
            chip(gc, item, chip, x, y, dead, aimed);
        }
        double end = item.chips.isEmpty() ? x : x + item.nameX - (item.role == Role.HOME ? 0 : 17) - 4;
        if (item.more > 0) {
            String more = "+" + item.more;
            write(gc, more, end - width(more, SMALL) - 3, y, QUIET, SMALL);
        }
        double name = x + item.nameX;
        Color ink = gone ? FineSigns.FAULT : target ? Color.WHITE : item.state == State.NEW ? Color.web("#cbb2ff") : dead ? QUIET
                : item.role == Role.HOME ? hot ? Color.WHITE : MapSigns.DIM : hot ? TEXT : MUTED;
        if (item.role != Role.HOME) {
            stand(gc, item, name - 17, y, ink);
        }
        write(gc, item.name, name, y, ink, FineSigns.PLAIN);
        double wide = width(item.name, FineSigns.PLAIN);
        if (gone) {
            line(gc, name - 2, y + 1, name + wide + 2, y + 1, FineSigns.FAULT);
            if (hot && draws) {
                write(gc, t("put back"), name + wide + 10, y, TEXT, SMALL);
            }
        } else if (item.calls) {
            FineSigns.dot(gc, x + item.leaves(), y + 0.5, FineSigns.START, 2.4);
        }
        gc.setGlobalAlpha(1);
    }

    private void press(WiringItem item) {
        if (item.state == State.GONE && draws) {
            hands.again(item);
            return;
        }
        Chip chip = chip(item, px, py);
        hands.pick(OfNode.of(item.node.name(), chip == null ? null : chip.door));
    }

    /** Why its name is there a second time: a rack for what is of the server, a tie for what has its own place elsewhere. */
    private static void stand(Brush gc, WiringItem item, double x, double y, Color colour) {
        if (item.role == Role.GUEST && !item.node.container()) {
            Glyph.drawThin(gc, Glyph.Kind.SERVER, x, y - 6, 12, colour);
        } else {
            Glyph.drawThin(gc, Glyph.Kind.LINK, x, y - 6, 12, colour);
        }
    }

    private void chip(Brush gc, WiringItem item, Chip chip, double x, double y, boolean dead, boolean aimed) {
        double left = x + chip.x;
        double middle = y + chip.y;
        boolean on = aimed || picked instanceof OfNode its && item.is(its.node()) && its.is(chip.door);
        boolean hot = hands != null && !dragging && over(left - 2, middle - 11, chip.wide + 4, 22);
        Color colour = item.state == State.GONE ? FineSigns.FAULT : aimed ? WiringWords.DRAWN : dead ? FineSigns.DEAD
                : WiringWords.colour(chip.door, chip.who);
        MapSigns.port(gc, chip.words, left, middle, chip.wide, colour, chip.who == Who.NETS || dead, on, hot);
        if (chip.lost || chip.changed && item.role == Role.HOME) {
            gc.setFill(chip.lost ? FineSigns.FAULT : WiringWords.DRAWN);
            gc.fillRect(left + chip.wide - 6, middle - 12, 6, 5);
        }
    }

    // Who calls whom

    private void cable(Brush gc, Cable cable, double up, double t) {
        Edge edge = cable.edge();
        double[] p = cable.points();
        Strand strand = strand(p);
        boolean full = shown(edge);
        double x = p[p.length - 2];
        double y = p[p.length - 1];
        gc.save();
        gc.translate(0, up);
        double strength = full ? 1 : DIM;
        boolean on = focus() instanceof OfCall its && its.is(edge.call());
        double wide = on ? 2 : 1.4;
        Color colour = switch (edge.fate()) {
            case PLAIN -> MapSigns.GREEN;
            case NEW -> WiringWords.DRAWN;
            case VAIN, CUT, MISSING -> FineSigns.FAULT;
            case UNSURE, MOVED -> MapSigns.AMBER;
        };
        Color ink = mixed(colour, strength * (edge.fate() == Fate.PLAIN ? 0.85 : 1));
        if (edge.fate() == Fate.PLAIN) {
            FineSigns.cable(gc, strand, ink, wide);
            if (full && edge.call().open() > 0) {
                light(gc, strand, colour, 1, t, Math.abs(p[1] * 0.013 + y * 0.007) % 1);
            }
        } else {
            FineSigns.dashed(gc, strand, ink, wide);
        }
        if (edge.fate().bad()) {
            boolean left = plan.early.contains(edge);
            stop(gc, left ? p[0] + 11 : x - 6, left ? p[1] : y, ink);
        } else {
            MapSigns.arrow(gc, x, y, 1, ink);
        }
        gc.restore();
    }

    /** What two programs of the server say to one another, while one of them is looked at. */
    private void near(Brush gc, WiringPlan its, double up, double t) {
        if (!(focus() instanceof OfNode one)) {
            return;
        }
        for (Edge edge : its.near) {
            if (!edge.call().from().equals(one.node()) && !edge.call().to().equals(one.node())) {
                continue;
            }
            WiringItem from = its.places(edge.call().from()).stream().filter(item -> item.net == null).findFirst().orElse(null);
            WiringItem to = its.places(edge.call().to()).stream().filter(item -> item.net == null && item.chips.stream()
                    .anyMatch(chip -> chip.door.port() == edge.call().port())).findFirst().orElse(null);
            if (from == null || to == null) {
                continue;
            }
            Chip chip = to.chip(edge.call().port());
            double x1 = from.x + from.leaves() + 3;
            double y1 = from.y + up;
            double x2 = to.x + chip.x - 1;
            double y2 = to.y + chip.y + up;
            Strand strand = x2 > x1 + 20 ? strand(x1, y1, (x1 + x2) / 2, y1, (x1 + x2) / 2, y2, x2, y2)
                    : strand(x1, y1, x1 + 14, y1, x1 + 14, y2 - WiringItem.PITCH / 2, x2 - 12, y2 - WiringItem.PITCH / 2, x2 - 12, y2, x2, y2);
            FineSigns.cable(gc, strand, MapSigns.GREEN, 1.3);
            MapSigns.arrow(gc, x2, y2, 1, MapSigns.GREEN);
            if (edge.call().open() > 0) {
                light(gc, strand, MapSigns.GREEN, 1, t, 0);
            }
        }
    }

    // What is held

    private void pulled(Brush gc, double up, Place place) {
        double x1 = fromX;
        double y1 = fromY + up;
        if (held.item() == null) {
            x1 = TRUNK;
            y1 = up + 32;
        } else if (held.chip() != null) {
            x1 = held.item().x + held.chip().x + held.chip().wide / 2;
            y1 = held.item().y + held.chip().y + up;
        }
        double x2 = px;
        double y2 = py;
        if (place instanceof Place.OnItem its && !its.item().chips.isEmpty()) {
            Chip chip = its.chip() == null ? its.item().chips.get(0) : its.chip();
            x2 = its.item().x + chip.x - 2;
            y2 = its.item().y + chip.y + up;
        }
        Color colour = place == null ? MUTED : WiringWords.DRAWN;
        gc.setStroke(colour);
        gc.setLineWidth(1.6);
        gc.setLineDashes(5, 5);
        double bend = Math.max(30, Math.abs(x2 - x1) / 2);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(x1 + bend, y1, x2 - bend, y2, x2, y2);
        gc.stroke();
        gc.setLineDashes();
        if (held.item() == null) {
            FineSigns.dot(gc, px, py, MapSigns.MAGENTA, 4);
            return;
        }
        String words = held.chip() != null ? held.chip().words : "";
        double wide = held.chip() != null ? held.chip().wide : 0;
        double name = width(held.item().name, FineSigns.PLAIN);
        double all = wide + (wide > 0 ? 8 : 0) + name + 16;
        double left = px + 12;
        double y = py + 16;
        gc.setFill(MapSigns.faded(WELL, 0.94));
        gc.fillRect(left, y - 14, all, 28);
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokeRect(left + 0.5, y - 13.5, all - 1, 27);
        if (wide > 0) {
            MapSigns.port(gc, words, left + 8, y, wide, WiringWords.DRAWN, false, false, false);
        }
        write(gc, held.item().name, left + 8 + (wide > 0 ? wide + 8 : 0), y, Color.WHITE, FineSigns.PLAIN);
    }

    /** What it can become when it is let go on none of the others. */
    private void dock(Brush gc, double w, double h) {
        docks.clear();
        List<Dock> all = new ArrayList<>();
        WiringItem item = held.item();
        if (item == null) {
            return;
        }
        if (held.chip() != null || item.chips.size() == 1) {
            all.add(Dock.INTERNET);
        }
        if (item.node.free()) {
            all.add(Dock.CLOSED);
            all.add(Dock.OPEN);
            if (item.net != null && item.role != Role.GUEST) {
                all.add(Dock.OFF);
            }
        }
        double y = h - DOCK;
        gc.setFill(MapSigns.faded(WELL, 0.94));
        gc.fillRect(-8, y - 6, w + 16, DOCK + 6);
        line(gc, 0, y - 6, w, y - 6, WiringWords.DRAWN);
        double wide = Math.min(230, (w - (all.size() - 1) * 10) / Math.max(1, all.size()));
        double x = 0;
        for (Dock dock : all) {
            docks.put(dock, new double[]{x, y + 4, wide, 36});
            boolean hot = px >= x && px <= x + wide && py >= y - 2;
            Color colour = dock == Dock.OFF ? FineSigns.FAULT : dock == Dock.INTERNET ? MapSigns.AMBER : dock == Dock.CLOSED ? WiringWords.CLOSED
                    : WiringWords.OPEN;
            gc.setFill(MapSigns.faded(colour, hot ? 0.2 : 0.04));
            gc.fillRect(x, y + 4, wide, 36);
            gc.setStroke(MapSigns.faded(colour, hot ? 1 : 0.6));
            gc.setLineWidth(hot ? 1.5 : 1.1);
            gc.setLineDashes(4, 4);
            gc.strokeRect(x + 0.5, y + 4.5, wide - 1, 35);
            gc.setLineDashes();
            Glyph.Kind kind = switch (dock) {
                case INTERNET -> Glyph.Kind.GLOBE;
                case CLOSED -> Glyph.Kind.LOCK;
                case OPEN -> Glyph.Kind.PLUS;
                case OFF -> Glyph.Kind.CROSS;
            };
            Glyph.drawThin(gc, kind, x + 12, y + 15, 14, hot ? Color.WHITE : colour);
            write(gc, cut(said(dock, item), FineSigns.PLAIN, wide - 42), x + 34, y + 22, hot ? Color.WHITE : colour, FineSigns.PLAIN);
            x += wide + 10;
        }
    }

    private static String said(Dock dock, WiringItem item) {
        return switch (dock) {
            case INTERNET -> t("open to the internet");
            case CLOSED -> t("new closed network");
            case OPEN -> t("new open network");
            case OFF -> t("off {0}", item.net.name());
        };
    }

    // Only for the previews

    void holdForPreview(String node, String net, int port, double x, double y) {
        plan(getWidth());
        WiringItem item = plan.places(node).stream().filter(one -> net == null || one.net != null && one.net.name().equals(net)).findFirst()
                .orElse(null);
        if (item == null) {
            return;
        }
        held = new Grip(item, port == 0 ? null : item.chip(port));
        fromX = item.x + item.nameX + 10;
        fromY = item.y;
        px = x;
        py = y;
        dragging = true;
        paint();
    }

    double[] spotForPreview(String node, String net) {
        plan(getWidth());
        return plan.places(node).stream().filter(one -> net == null || one.net != null && one.net.name().equals(net)).findFirst()
                .map(one -> new double[]{one.x, one.y - offset()}).orElse(null);
    }
}
