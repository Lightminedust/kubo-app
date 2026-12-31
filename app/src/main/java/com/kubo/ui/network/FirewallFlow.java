package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallDoors;
import com.kubo.model.network.FirewallDoors.Door;
import com.kubo.model.network.FirewallDoors.Entry;
import com.kubo.model.network.FirewallRule;
import com.kubo.network.ZoneOrders;
import com.kubo.ui.Earth;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Stacked.Group;
import com.kubo.ui.Stacked.Wish;
import com.kubo.ui.look.Brush;
import com.kubo.ui.network.FirewallPlan.Kind;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The firewall, drawn as on the network map: on the left the internet, then the firewall, on the right the server with a
 * socket in its wall for each port. What gets through has a line all the way to its socket, and the rule that lets it in
 * is written on it. What is turned back stops on a cross at the firewall, and the line from there to its port is dashed.
 * What Docker publishes goes over the firewall.
 *
 * <p>In a house the router is in front of it: what the firewall lets in is open to the local network, and to the internet
 * only where somebody of it was seen coming through.
 *
 * <p>A change asked for and not yet sent is drawn as it would leave the server, before anybody confirms it: the line it
 * changes says that the port opens or closes, and the "you" mark on the SSH port turns red the moment a change would
 * shut it.
 */
final class FirewallFlow extends ServerMap {

    /** The tallest the picture is: with more, the card would leave the window. Some ports are only counted then. */
    private static final double TALLEST = 356;
    /** What is kept for a line a change would add: the picture does not move the card. */
    private static final double SPARE = 16;
    /** The least and the most the words on a line are given, whatever the longest is now. */
    private static final double WRITTEN = 112;
    private static final double WRITTEN_AT_MOST = 140;
    /** The headings, those whose ports are counted rather than drawn last of all first: what anybody reaches. */
    private static final List<Kind> KEPT = List.of(Kind.EXPOSED, Kind.OPEN, Kind.PAST, Kind.TRUSTED, Kind.NEAR,
            Kind.SHUT);

    /** A change not sent yet. */
    sealed interface Pending permits Nothing, Removing, Switching, Adding {
    }

    record Nothing() implements Pending {
    }

    record Removing(Firewall.RuleGroup group) implements Pending {
    }

    record Switching(boolean on) implements Pending {
    }

    record Adding(boolean allow, String source, int port, String protocol) implements Pending {
    }

    /** What a line of the server is about. */
    private enum What {
        PORT,
        /** Every port, for one address. */
        EVERY,
        /** The ports no rule names. */
        REST
    }

    /**
     * One line of the server.
     *
     * @param now  the port as the change on screen would leave it, null for what is not a port
     * @param was  the port as it is, null when the change would add it
     * @param from the address every port is open to, empty for the rest
     */
    private record Row(What what, Door now, Door was, String from) {
        boolean changed() {
            return now != null && (was == null || !was.from().equals(now.from())
                    || was.entry() != now.entry() && !(anybody(was) && anybody(now)));
        }

        /** Whether whoever comes gets to it: past the wall or through it makes no difference to them. */
        static boolean anybody(Door door) {
            return door.letsIn() && door.entry() != Entry.SOME;
        }
    }

    /**
     * What there is to draw.
     *
     * @param lines  the lines of the server, under their headings
     * @param counts how many ports each heading has
     * @param hidden how many of them there is no room for
     * @param ways   how many ports anybody of the internet gets an answer from
     */
    private record Shown(Map<Kind, List<Row>> lines, Map<Kind, Integer> counts, Map<Kind, Integer> hidden,
                         int ways) {
    }

    private final Firewall firewall;
    private final String hostname;
    private final int sshPort;
    private final List<Endpoint> endpoints;
    private final Edge edge;
    private final boolean behind;
    private final FirewallDoors before;
    private Pending pending = new Nothing();

    /** @param hostname what the server is called on the network map */
    FirewallFlow(Firewall firewall, String hostname, int sshPort, List<Endpoint> endpoints, Edge edge) {
        getStyleClass().add("kdiagram");
        this.firewall = firewall;
        this.hostname = hostname;
        this.sshPort = sshPort;
        this.endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
        this.edge = edge;
        this.behind = edge.behind();
        this.before = FirewallDoors.of(firewall, firewall.rules(), firewall.isEnforcing(), this.endpoints);
        double height = Math.min(TALLEST, Math.ceil(plan(shown(before, TALLEST), 670, 0).tall() + SPARE));
        setMinHeight(height);
        setPrefHeight(height);
    }

    void pending(Pending change) {
        pending = change == null ? new Nothing() : change;
        paint();
    }

    Pending pending() {
        return pending;
    }

    /** The doors as the change on screen would leave them. */
    private FirewallDoors after() {
        List<FirewallRule> rules = new ArrayList<>(firewall.rules());
        boolean on = firewall.isEnforcing();
        switch (pending) {
            case Removing removing -> {
                if (removing.group().v4() != null) {
                    rules.remove(removing.group().v4());
                }
                if (removing.group().v6() != null) {
                    rules.remove(removing.group().v6());
                }
            }
            case Adding adding when adding.port() > 0 && firewall.kind() == Firewall.Kind.FIREWALLD -> {
                ZoneOrders orders = new ZoneOrders(firewall);
                String source = adding.source().strip();
                String zone = source.isEmpty() ? orders.outside() : orders.of(source);
                if (adding.allow()) {
                    orders.let(zone, source, adding.port(), adding.protocol(), true, 0);
                } else {
                    orders.refuse(zone, source, adding.port(), adding.protocol());
                }
                rules = orders.rules();
            }
            case Adding adding when adding.port() > 0 -> rules.add(new FirewallRule(0,
                    adding.port() + "/" + adding.protocol(),
                    adding.allow() ? FirewallRule.Action.ALLOW : FirewallRule.Action.DENY,
                    adding.source().isBlank() ? "Anywhere" : adding.source(), false, List.of(adding.port())));
            case Switching switching -> on = switching.on();
            default -> { }
        }
        return FirewallDoors.of(firewall, rules, on, endpoints);
    }

    // What there is to say

    /** The lines of the server under their headings. A port stays where it is while a change to it is looked at. */
    private Shown shown(FirewallDoors after, double h) {
        Map<Kind, List<Row>> lines = new EnumMap<>(Kind.class);
        for (Kind kind : Kind.values()) {
            lines.put(kind, new ArrayList<>());
        }
        for (Door now : after.doors()) {
            Door was = find(before, now.port());
            lines.get(kindOf(was == null ? now : was)).add(new Row(What.PORT, now, was, ""));
        }
        for (Door was : before.doors()) {
            if (find(after, was.port()) == null) {
                // Its only rule goes and nothing answers there: it falls with the ports no rule names.
                lines.get(kindOf(was)).add(new Row(What.PORT, new Door(was.port(), was.service(), List.of(),
                        after.rest().open() ? Entry.OPEN : Entry.WALLED, List.of(), was.holder(), was.container(),
                        was.listens(), was.localOnly(), was.sensitive(), false), was, ""));
            }
        }
        lines.values().forEach(rows -> rows.sort(java.util.Comparator.comparingInt(row -> row.now().port())));
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        lines.forEach((kind, rows) -> counts.put(kind, (int) rows.stream()
                .filter(row -> kind != Kind.SHUT || row.now().listens()).count()));
        int ways = (int) lines.values().stream().flatMap(List::stream)
                .filter(row -> Row.anybody(row.now()) && reached(row.now()) && far(row.now())).count();
        after.rest().from().forEach(source -> lines.get(Kind.TRUSTED).add(new Row(What.EVERY, null, null, source)));
        lines.get(!before.rest().open() ? Kind.SHUT : behind ? Kind.NEAR : Kind.OPEN)
                .add(new Row(What.REST, null, null, ""));
        return new Shown(lines, counts, fit(lines, h), ways);
    }

    /** Takes ports off the longest lists until the picture fits. Gives back how many went, by heading. */
    private Map<Kind, Integer> fit(Map<Kind, List<Row>> lines, double h) {
        Map<Kind, Integer> hidden = new EnumMap<>(Kind.class);
        while (FirewallPlan.least(behind, wishes(lines)) > h) {
            Kind longest = KEPT.stream().filter(kind -> spare(kind, lines.get(kind)) != null)
                    .max(java.util.Comparator.<Kind>comparingInt(kind -> lines.get(kind).size()
                            + (kind == Kind.SHUT ? 1 : 0)).thenComparing(KEPT::indexOf)).orElse(null);
            if (longest == null) {
                break;
            }
            lines.get(longest).remove(spare(longest, lines.get(longest)));
            hidden.merge(longest, 1, Integer::sum);
        }
        return hidden;
    }

    /**
     * The port of a heading to leave out first: one nothing answers on, or the last. Never the one Kubo came in by,
     * nor the one being changed, nor the only one, except among those kept out. Null when none can go.
     */
    private Row spare(Kind kind, List<Row> rows) {
        List<Row> ports = rows.stream().filter(row -> row.what() == What.PORT).toList();
        if (ports.size() < 2 && kind != Kind.SHUT) {
            return null;
        }
        // Throwing the switch changes them all.
        List<Row> free = ports.stream().filter(row -> row.now().port() != sshPort
                && (!row.changed() || pending instanceof Switching)).toList();
        List<Row> empty = free.stream().filter(row -> !row.now().listens()).toList();
        List<Row> from = empty.isEmpty() ? free : empty;
        return from.isEmpty() ? null : from.get(from.size() - 1);
    }

    private static Door find(FirewallDoors doors, int port) {
        return doors.doors().stream().filter(door -> door.port() == port).findFirst().orElse(null);
    }

    private static String from(Door door) {
        return some(door.from());
    }

    /** Several of those a rule lets in: addresses are counted, the first way in is named. */
    static String some(List<String> all) {
        if (all.size() == 1) {
            return all.get(0);
        }
        String way = all.stream().filter(one -> one.indexOf('.') < 0 && one.indexOf(':') < 0).findFirst().orElse("");
        return way.isEmpty() ? t("{0} addresses", all.size()) : way + " +" + (all.size() - 1);
    }

    private Kind kindOf(Door door) {
        return switch (door.entry()) {
            case AROUND -> Kind.PAST;
            case SOME -> Kind.TRUSTED;
            case OPEN -> !far(door) ? Kind.NEAR : alarming(door) ? Kind.EXPOSED : Kind.OPEN;
            case REFUSED, WALLED -> Kind.SHUT;
        };
    }

    /** Whether what the server lets in from anywhere comes from the internet: behind a router, only if it was seen. */
    private boolean far(Door door) {
        return !behind || edge.seen().contains(door.port());
    }

    private static boolean alarming(Door door) {
        return door.sensitive() && reached(door);
    }

    /** Whether something answers whoever is let in. */
    private static boolean reached(Door door) {
        return door.listens() && !door.localOnly();
    }

    /** The colours of the network map: a port has the same one on both. */
    private Color colourOf(Kind kind) {
        return switch (kind) {
            case PAST -> behind && edge.seen().isEmpty() ? MapSigns.HOUSE : MapSigns.AMBER;
            case TRUSTED -> MapSigns.SAPPHIRE;
            case EXPOSED -> MapSigns.ALERT;
            case OPEN -> MapSigns.AMBER;
            case NEAR -> MapSigns.HOUSE;
            case SHUT -> MapSigns.CYAN;
        };
    }

    private Color colourOf(Door door) {
        Kind kind = kindOf(door);
        boolean anybody = kind == Kind.PAST || kind == Kind.OPEN || kind == Kind.NEAR;
        if (anybody && alarming(door)) {
            return far(door) ? MapSigns.ALERT : MapSigns.AMBER;
        }
        return kind == Kind.PAST ? far(door) ? MapSigns.AMBER : MapSigns.HOUSE : colourOf(kind);
    }

    private static String title(Kind kind) {
        return switch (kind) {
            case PAST -> t("past the firewall");
            case TRUSTED -> t("trusted only");
            case EXPOSED -> t("exposed to the internet");
            case OPEN -> t("open to the internet");
            case NEAR -> t("open to the local network");
            case SHUT -> t("behind the firewall");
        };
    }

    private FirewallPlan plan(Shown shown, double w, double h) {
        return new FirewallPlan(columns(w), behind, wishes(shown.lines()), h);
    }

    /** Where things stand across: the same whatever change is looked at. */
    private FirewallPlan.Columns columns(double w) {
        double words = WRITTEN;
        double names = 0;
        for (Door door : before.doors()) {
            words = Math.max(words, width(written(new Row(What.PORT, door, door, ""), before, 1000), SMALL));
            names = Math.max(names, Across.INSET + width(holder(door), LABEL) + noted(door) + tagged(door) + 12);
        }
        for (String address : before.rest().from()) {
            words = Math.max(words, width(address, SMALL));
        }
        for (Kind kind : Kind.values()) {
            names = Math.max(names, Across.INDENT + width(title(kind), HEADING) + 40);
        }
        return FirewallPlan.Columns.of(w, Math.min(words, WRITTEN_AT_MOST), names);
    }

    private static List<Wish<Kind>> wishes(Map<Kind, List<Row>> lines) {
        List<Wish<Kind>> wishes = new ArrayList<>();
        lines.forEach((kind, rows) -> {
            if (!rows.isEmpty()) {
                wishes.add(new Wish<>(kind, rows.size()));
            }
        });
        return wishes;
    }

    /** What the firewall does of a line once the change on screen is made: what its heading says, when there is none. */
    private Kind as(Kind kind, Row row, FirewallDoors doors) {
        Kind open = behind ? Kind.NEAR : Kind.OPEN;
        return switch (row.what()) {
            case PORT -> row.changed() ? kindOf(row.now()) : kind;
            case EVERY -> doors.rest().open() ? open : Kind.TRUSTED;
            case REST -> doors.rest().open() ? open : Kind.SHUT;
        };
    }

    /**
     * What decides for a line, written on it: the rule, or the addresses it is for. A change is said first.
     *
     * @param room how wide it can be
     */
    private static String written(Row row, FirewallDoors doors, double room) {
        if (row.what() != What.PORT) {
            return !doors.on() ? "" : row.what() == What.EVERY ? row.from() : t("no rule");
        }
        Door now = row.now();
        boolean was = row.was() != null && row.was().letsIn();
        if (row.changed() && was != now.letsIn()) {
            String said = now.letsIn() ? t("opens") : t("closes");
            String whom = now.entry() == Entry.SOME ? " · " + from(now) : "";
            return width(said + whom, SMALL) <= room ? said + whom : said;
        }
        return switch (now.entry()) {
            case AROUND -> "docker";
            case SOME -> from(now);
            case REFUSED -> t("denied");
            case WALLED -> t("no rule");
            case OPEN -> {
                if (!doors.on()) {
                    yield "";
                }
                String limited = now.limited() ? " · " + t("limited") : "";
                String all = now.rules().isEmpty() ? t("no rule") : String.join(" · ", now.rules());
                yield now.rules().size() < 2 || width(all + limited, SMALL) <= room ? all + limited
                        : now.rules().get(0) + " +" + (now.rules().size() - 1) + limited;
            }
        };
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        FirewallDoors doors = after();
        Shown shown = shown(doors, h);
        Map<Kind, List<Row>> lines = shown.lines();
        FirewallPlan plan = plan(shown, w, h);
        FirewallPlan.Columns at = plan.at();

        MapSigns.cabinet(gc, at.side(), plan.top(), at.right() - at.side(), plan.bottom() - plan.top(), MapSigns.CYAN,
                0.025, 0.75);
        MapSigns.titled(gc, cut(hostname, NAME, at.right() - at.side() - 32), at.side() + 16, plan.top(), MapSigns.CYAN,
                NAME);
        boolean in = !doors.on();
        for (Row row : lines.values().stream().flatMap(List::stream).toList()) {
            in |= row.what() == What.EVERY || row.what() == What.REST && doors.rest().open()
                    || row.what() == What.PORT && row.now().port() == sshPort && row.now().letsIn();
        }
        // What is turned back is under what goes through.
        Set<Kind> left = EnumSet.noneOf(Kind.class);
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < plan.groups().size(); i++) {
                Kind kind = plan.groups().get(i).kind();
                List<Row> rows = lines.get(kind);
                for (int j = 0; j < rows.size(); j++) {
                    Kind as = as(kind, rows.get(j), doors);
                    if (as == Kind.SHUT == (pass == 0)) {
                        way(gc, plan, i, j, rows.get(j), as, left.add(as), t);
                    }
                }
            }
        }
        for (int i = 0; i < plan.groups().size(); i++) {
            Group<Kind> group = plan.groups().get(i);
            List<Row> rows = lines.get(group.kind());
            heading(gc, at, group, rows, shown, doors);
            for (int j = 0; j < rows.size(); j++) {
                Row row = rows.get(j);
                Color colour = colourOf(row, as(group.kind(), row, doors));
                double y = group.rows()[j];
                String words = cut(written(row, doors, at.wide()), SMALL, at.wide());
                if (!words.isEmpty()) {
                    // The line stops for them, its light too.
                    gc.clearRect(at.words() - 5, Math.floor(y) - 4, Math.ceil(width(words, SMALL)) + 10, 9);
                    write(gc, words, at.words(), y, row.changed() ? colour.interpolate(TEXT, 0.15)
                            : colour.interpolate(TEXT, 0.45), SMALL);
                }
                ends(gc, at, y, row, colour, in, doors);
            }
        }
        come(gc, plan, shown.ways(), doors.on(), t);
    }

    /** What a line is drawn in: how far its port reaches, as on the network map. */
    private Color colourOf(Row row, Kind as) {
        return row.what() == What.PORT ? colourOf(row.now()) : colourOf(as);
    }

    /**
     * The way to one line of the server. What those of a kind have in common is one line, drawn with the first.
     *
     * @param first whether it is the first of its kind
     */
    private void way(Brush gc, FirewallPlan plan, int group, int index, Row row, Kind as, boolean first,
                     double t) {
        FirewallPlan.Columns at = plan.at();
        double y = plan.groups().get(group).rows()[index];
        Color colour = colourOf(row, as);
        boolean lit = row.changed() || over(at.stem(), y - 13, at.right() - at.stem(), 26);
        double offset = (group * 3 + index) * 0.37 % 1;
        Strand whole = plan.way(group, index, as, row.what() == What.PORT ? at.plug() : at.mouth());
        if (as == Kind.PAST) {
            MapSigns.strand(gc, whole, colour, lit, true, t, offset);
            return;
        }
        double stem = (at.stem() - at.gate()) / whole.length();
        double out = plan.out(as);
        if (as == Kind.SHUT) {
            MapSigns.dashed(gc, whole.between(stem, 1), colour, lit);
            if (first) {
                line(gc, at.gate(), out, at.cross() - 6, out, faded(colour, 0.6));
                stop(gc, at.cross(), out, colour);
            }
            return;
        }
        if (first) {
            MapSigns.strand(gc, whole.upTo(stem), colour, false, true, t, offset);
        }
        MapSigns.strand(gc, whole.between(stem, 1), colour, lit, true, t, offset);
        if (first && as == Kind.TRUSTED) {
            forSome(gc, at.cross(), out, colour);
        }
    }

    /** What the ports under it have in common, quieter when the change on screen would leave none of them so. */
    private void heading(Brush gc, FirewallPlan.Columns at, Group<Kind> group, List<Row> rows, Shown shown,
                         FirewallDoors doors) {
        int hidden = shown.hidden().getOrDefault(group.kind(), 0);
        boolean still = hidden > 0 && doors.on() == before.on()
                || rows.stream().anyMatch(row -> holds(group.kind(), row, doors));
        int count = shown.counts().get(group.kind());
        String said = hidden > 0 ? t("{0} more", hidden) : count == 0 ? "" : String.valueOf(count);
        heading(gc, title(group.kind()), still ? colourOf(group.kind()) : MUTED, said, at.side() + Across.INDENT,
                at.right() - 12, group.head());
    }

    /** Whether the change on screen would leave a line under the heading it is under. */
    private static boolean holds(Kind kind, Row row, FirewallDoors doors) {
        return switch (row.what()) {
            case PORT -> kind == Kind.TRUSTED ? row.now().entry() == Entry.SOME
                    : row.now().letsIn() != (kind == Kind.SHUT);
            case EVERY -> !doors.rest().open();
            case REST -> doors.rest().open() != (kind == Kind.SHUT);
        };
    }

    /** Where a line ends: a port in the wall of the server and who answers there, or all those no rule names. */
    private void ends(Brush gc, FirewallPlan.Columns at, double y, Row row, Color colour, boolean in,
                      FirewallDoors doors) {
        if (row.what() == What.PORT) {
            port(gc, at, y, row.now(), colour, in);
            return;
        }
        boolean open = row.what() == What.EVERY || doors.rest().open();
        if (open) {
            MapSigns.mouth(gc, at.side(), y, colour, false);
        }
        write(gc, row.what() == What.EVERY ? t("every port") : t("other ports"), at.side() + Across.INSET, y,
                row.what() == What.EVERY || open && behind ? MapSigns.DIM : open ? colour : MUTED, LABEL);
    }

    /** What answers on a port, in words. */
    private static String holder(Door door) {
        return !door.listens() ? t("nothing") : door.holder().isEmpty() ? t("unnamed") : door.holder();
    }

    /** What is said beside it: that only the server gets an answer there, or what usually does. */
    private static String note(Door door) {
        return door.localOnly() ? "127.0.0.1" : door.service();
    }

    private static double noted(Door door) {
        return note(door).isEmpty() ? 0 : width(note(door), SMALL) + 12;
    }

    /** What the mark of this computer takes after a name. */
    private double tagged(Door door) {
        return door.port() == sshPort ? 34 + Math.max(width(t("you"), SMALL), width(t("you: cut"), SMALL)) : 0;
    }

    /** A port, in the wall of the server, and what answers there. */
    private void port(Brush gc, FirewallPlan.Columns at, double y, Door door, Color colour, boolean in) {
        boolean reached = reached(door);
        Color shown = reached ? colour : MUTED;
        MapSigns.socketWell(gc, at.side(), y);
        if (reached) {
            MapSigns.socket(gc, String.valueOf(door.port()), at.side(), y, shown, false, false);
        } else {
            // Nothing is plugged in it from inside.
            gc.setStroke(shown);
            gc.setLineWidth(1);
            gc.setLineDashes(3, 3);
            gc.strokeRoundRect(at.side() - MapSigns.SOCKET / 2 + 0.5, y - 9, MapSigns.SOCKET - 1, 18, 6, 6);
            gc.setLineDashes();
            String number = String.valueOf(door.port());
            write(gc, number, at.side() - width(number, HEADING) / 2, y + 0.5, shown, HEADING);
        }
        double x = at.side() + Across.INSET;
        double end = at.right() - 12;
        double tag = tagged(door);
        if (width(holder(door), LABEL) + noted(door) + tag <= end - x) {
            writeTo(gc, note(door), end, y, MUTED, SMALL);
            end -= noted(door);
        }
        x += write(gc, cut(holder(door), LABEL, end - x - tag), x, y, reached ? MapSigns.DIM : MUTED, LABEL);
        if (door.port() == sshPort) {
            tag(gc, x + 14, y, in ? MapSigns.CYAN : MapSigns.ALERT, Glyph.Kind.LAPTOP, in ? t("you") : t("you: cut"));
        }
    }

    /** Who comes, as far as the firewall: the internet, or what the router of a house lets through. */
    private void come(Brush gc, FirewallPlan plan, int ways, boolean on, double t) {
        double x = plan.at().from();
        double y = plan.gateY();
        double wall = plan.at().gate() - FirewallPlan.SHIELD / 2;
        double globe = FirewallPlan.GLOBE;
        Earth.draw(gc, x, plan.globeY(), globe, t, MapSigns.MAGENTA);
        MapSigns.words(gc, x, plan.globeY() + globe + 16, t("internet"), MapSigns.MAGENTA, List.of(ways == 0 && behind
                ? t("router not read") : ways == 1 ? t("1 way in") : t("{0} ways in", ways)), 1);
        if (behind) {
            MapSigns.down(gc, x, plan.globeY() + globe + MapSigns.UNDER, y - MapSigns.ROUTER_TALL / 2, edge.seen(),
                    1, t);
            fibre(gc, Strand.line(x + MapSigns.ROUTER_WIDE / 2, y, wall, y), MapSigns.HOUSE, true, t, 0.4);
            MapSigns.router(gc, x, y, false, false);
            MapSigns.words(gc, x, y + MapSigns.ROUTER_TALL / 2 + 15, t("local network"), MapSigns.HOUSE,
                    edge.lan().isEmpty() ? List.of() : List.of(edge.lan()), 1);
        } else {
            fibre(gc, Strand.line(x + globe, y, wall, y), MapSigns.MAGENTA, true, t, 0);
        }
        Color colour = on ? MapSigns.GREEN : MapSigns.ALERT;
        MapSigns.shield(gc, plan.at().gate(), y, FirewallPlan.SHIELD, FirewallPlan.SHIELD_TALL, colour, on, true);
        MapSigns.words(gc, plan.at().gate(), y + FirewallPlan.SHIELD_TALL / 2 + 15,
                firewall.kind() == Firewall.Kind.NONE ? t("firewall") : firewall.title().toLowerCase(Locale.ROOT), colour,
                List.of(on ? Words.context("firewall", "on") : firewall.kind() == Firewall.Kind.NONE ? t("none")
                        : Words.context("firewall", "off")), 1);
    }
}
