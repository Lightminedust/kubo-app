package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Conversation;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Traffic;
import com.kubo.ui.Earth;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Out;
import com.kubo.ui.network.ServerLines.Place;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Who is connected right now, drawn as on the network map: the server is a cabinet, and everything that runs on it is
 * inside. Who comes from outside is on its left, each address with a line to the port it is on, in the wall. Inside, a
 * line goes from who calls to the port that answers. What is called outside leaves by the wall, to a cabinet under the
 * Earth.
 *
 * <p>A click on an address, a program or something outside keeps what has to do with it, here and in the list.
 */
final class ConnectionsMap extends ServerMap {

    /** The tallest the picture is in a window nobody measured, and the least and the most of it in any. */
    private static final double TALLEST = 306;
    private static final double SHORTEST = 220;
    private static final double MOST_TALL = 620;
    private static final double WIDE = 790;
    /** What it takes with nothing to show. */
    private static final double NOTHING = 96;
    private static final double ROW = 24;
    /** How many rows of addresses there are at the most, one port with another, and before lines are tightened. */
    private static final int MOST = 10;
    private static final int ENOUGH = 6;

    /**
     * One row of words on the left.
     *
     * @param who   one address, or all those there is no room for
     * @param more  true for those
     * @param alone true when they are all there is on that port
     */
    private record Comer(List<Conversation> who, boolean more, boolean alone, Place at) {

        boolean far() {
            return who.get(0).far();
        }

        int count() {
            return who.stream().mapToInt(Conversation::count).sum();
        }
    }

    /** The words of one who comes, and where they end. */
    private record Said(String name, String count, boolean you, boolean stopped, double wide) {
    }

    /** What has to do with what is looked at: rows of addresses, calls, lines of the server, what is outside. */
    private record Focus(Set<Integer> comers, Set<Integer> links, Set<Place> lines, Set<Integer> outs) {
    }

    private final String hostname;
    private NetworkMap map = NetworkMap.empty();
    private List<Conversation> all = List.of();
    private ServerLines lines = ServerLines.now(NetworkMap.empty());
    private List<Comer> comers = List.of();
    private Set<String> banned = Set.of();
    private String you = "";
    /** What the list shows, null for everything. */
    private Set<Conversation> kept;
    /** What was clicked: an address, a line of the server, something outside. */
    private Object chosen;
    private Consumer<Predicate<Conversation>> onPick = which -> { };
    private ConnectionsPlan plan;
    private double room = TALLEST;
    private double laidWide;
    private double laidTall;
    private Style worn;
    private Focus focus;

    /** @param hostname what the server is called on the network map */
    ConnectionsMap(String hostname) {
        this.hostname = hostname;
        getStyleClass().add("kdiagram");
    }

    /** What a click does: the list keeps what has to do with it, or everything when given null. */
    void setOnPick(Consumer<Predicate<Conversation>> onPick) {
        this.onPick = onPick;
    }

    void show(NetworkMap map) {
        this.map = map;
        this.all = map.conversations();
        this.lines = ServerLines.now(map);
        measure();
    }

    /** The addresses the server shuts out, as they are now. */
    void banned(Set<String> banned) {
        this.banned = Set.copyOf(banned);
        measure();
    }

    /** @param you the address this computer comes from, empty when the server did not say */
    void know(String you) {
        this.you = you == null ? "" : you;
        measure();
    }

    /** @param kept what the list shows, null for everything */
    void keep(Collection<Conversation> kept) {
        this.kept = kept == null ? null : Set.copyOf(kept);
        paint();
    }

    /** @param tall how much of the window is left to the picture */
    void room(double tall) {
        double now = Math.clamp(tall, SHORTEST, MOST_TALL);
        if (now != room) {
            room = now;
            measure();
        }
    }

    /** What a port is drawn in here. */
    Color colourOf(Traffic traffic) {
        if (traffic.leaves()) {
            return NetworkTree.colourOf(traffic.where());
        }
        Place at = lines.at(traffic.answers(), traffic.port());
        return at == null ? MUTED : colourOf(lines.at(at));
    }

    /** As tall as it needs to be. Without the room for it, there are fewer addresses, then its lines are closer. */
    private void measure() {
        double needed = Double.MAX_VALUE;
        for (int most = MOST; most >= ENOUGH && needed > room; most--) {
            comers = rowsOf(most);
            needed = planned(WIDE, 0).tall();
        }
        if (needed > room) {
            List<Comer> best = List.of();
            needed = Double.MAX_VALUE;
            for (int most = MOST; most > 0 && needed > room; most--) {
                comers = rowsOf(most);
                double tall = planned(WIDE, room).tall();
                if (tall < needed) {
                    needed = tall;
                    best = comers;
                }
            }
            comers = best;
        }
        plan = null;
        double height = all.isEmpty() ? NOTHING : Math.ceil(Math.min(room, needed));
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
        paint();
    }

    // What there is to show

    /** Those off the internet first, each kind in the order of the lines they are on, and no more than there is room for. */
    private List<Comer> rowsOf(int most) {
        Map<Place, List<Conversation>> far = new LinkedHashMap<>();
        Map<Place, List<Conversation>> near = new LinkedHashMap<>();
        for (Conversation one : all) {
            Place at = one.comes() ? lines.at(one.answers(), one.port()) : null;
            if (at != null) {
                (one.far() ? far : near).computeIfAbsent(at, any -> new ArrayList<>()).add(one);
            }
        }
        List<Map.Entry<Place, List<Conversation>>> clusters = new ArrayList<>();
        for (Map<Place, List<Conversation>> some : List.of(far, near)) {
            some.entrySet().stream().sorted(Comparator.comparingInt(one -> one.getKey().line())).forEach(clusters::add);
        }
        int[] rows = clusters.stream().mapToInt(one -> one.getValue().size()).toArray();
        while (java.util.Arrays.stream(rows).sum() > Math.max(most, rows.length)) {
            int longest = 0;
            for (int i = 1; i < rows.length; i++) {
                longest = rows[i] > rows[longest] ? i : longest;
            }
            rows[longest]--;
        }
        List<Comer> found = new ArrayList<>();
        for (int i = 0; i < rows.length; i++) {
            Place at = clusters.get(i).getKey();
            List<Conversation> who = clusters.get(i).getValue().stream().sorted(Comparator
                    .comparing((Conversation one) -> !one.address().equals(you))
                    .thenComparing(Comparator.comparingInt(Conversation::count).reversed())
                    .thenComparing(Conversation::address)).toList();
            int shown = rows[i] < who.size() ? rows[i] - 1 : who.size();
            who.subList(0, shown).forEach(one -> found.add(new Comer(List.of(one), false, false, at)));
            if (shown < who.size()) {
                found.add(new Comer(who.subList(shown, who.size()), true, shown == 0, at));
            }
        }
        return found;
    }

    private ConnectionsPlan planned(double w, double h) {
        double left = 0;
        double inner = 0;
        double chip = 0;
        List<ConnectionsPlan.Group> groups = new ArrayList<>();
        for (int i = 0; i < lines.groups().size(); i++) {
            ServerLines.Group group = lines.groups().get(i);
            List<Inside.Row> rows = new ArrayList<>();
            for (int j = 0; j < group.lines().size(); j++) {
                double wide = width(nameOf(group.lines().get(j)), LABEL);
                rows.add(new Inside.Row(ROW, wide, 0, 0, lines.joined(new Place(i, j))));
                if (group.right()) {
                    inner = Math.max(inner, wide);
                    chip = Math.max(chip, MapSigns.chip(group.lines().get(j).port()));
                } else {
                    left = Math.max(left, wide);
                }
            }
            groups.add(new ConnectionsPlan.Group(group.right(), rows));
        }
        double words = comers.stream().mapToDouble(one -> said(one).wide() + (said(one).stopped() ? 20
                + width(t("banned"), SMALL) : 0)).max().orElse(0);
        double outs = lines.outs().stream().mapToDouble(ConnectionsMap::wide).max().orElse(0);
        Map<Naming.Place, Integer> count = new LinkedHashMap<>();
        lines.outs().forEach(out -> count.merge(out.where(), 1, Integer::sum));
        ConnectionsPlan.Calls calls = new ConnectionsPlan.Calls(lines.links(), lines.links().stream().map(this::hue).toList(),
                List.copyOf(count.values()));
        double origins = comers.stream().allMatch(Comer::far) ? 0 : width(nearby(), HEADING);
        return new ConnectionsPlan(ConnectionsPlan.columns(w, groups, calls, origins, words, outs, left, inner, chip),
                groups,
                calls, comers.stream().map(one -> new ConnectionsPlan.Comer(one.far(), one.at().group(),
                one.at().line())).toList(), counted() ? 2 : 1, h);
    }

    /** Whether the Earth says how many there are: only when they are not all to be seen. */
    private boolean counted() {
        return comers.stream().anyMatch(one -> one.far() && one.more());
    }

    private void lay(double w, double h) {
        Style its = Worn.in(this);
        if (plan == null || laidWide != w || laidTall != h || worn != its) {
            plan = Worn.as(this, () -> planned(w, h));
            worn = its;
            laidWide = w;
            laidTall = h;
        }
    }

    private Color hue(Link link) {
        return link.out() >= 0 ? NetworkTree.colourOf(lines.outs().get(link.out()).where())
                : colourOf(lines.at(link.to()));
    }

    private String nameOf(Line line) {
        return line.what() instanceof ServerLines.Several several ? t("{0} more", several.programs().size())
                : NetworkTree.name(line.program(), map.naming());
    }

    private Said said(Comer comer) {
        Conversation first = comer.who().get(0);
        boolean mine = !comer.more() && !you.isEmpty() && first.address().equals(you);
        boolean stopped = !comer.more() && banned.contains(first.address());
        String name = !comer.more() ? brief(first.address()) : comer.alone() ? t("{0} addresses", comer.who().size())
                : t("{0} more", comer.who().size());
        String count = comer.count() > comer.who().size() ? "×" + comer.count() : "";
        double wide = width(name, SMALL) + (count.isEmpty() ? 0 : 6 + width(count, SMALL))
                + (mine ? 8 + tagWidth(t("you")) : 0);
        return new Said(name, count, mine, stopped, wide);
    }

    /** The two ends of a long address tell it apart; the list has the whole of it. */
    private static String brief(String address) {
        String[] parts = address.split(":");
        return address.length() < 19 || parts.length < 5 ? address
                : parts[0] + ":" + parts[1] + ":…:" + parts[parts.length - 1];
    }

    // Drawing

    @Override
    protected double content(double width) {
        if (all.isEmpty() || width <= 0) {
            return 0;
        }
        lay(width, getHeight());
        return plan.tall();
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (all.isEmpty()) {
            MapSigns.cabinet(gc, w / 2 - 110, h / 2 - 24, 220, 48, MapSigns.CYAN, 0.025, 0.75);
            MapSigns.titled(gc, cut(hostname, NAME, 180), w / 2 - 94, h / 2 - 24, MapSigns.CYAN, NAME);
            String none = t("no connection");
            write(gc, none, (w - width(none, LABEL)) / 2, h / 2 + 1, MUTED, LABEL);
            return;
        }
        lay(w, h);
        if (chosen != null) {
            hit(0, 0, w, h, () -> pick(chosen, null));
        }
        double dy = -offset();
        ConnectionsPlan.Columns at = plan.at();
        Across in = at.inside();
        focus = kept == null ? null : of(kept::contains);
        Focus pointed = focus == null ? pointed(dy) : null;
        gc.save();
        gc.translate(0, dy);
        MapSigns.cabinet(gc, in.side(), plan.top(), in.right() - in.side(), plan.bottom() - plan.top(), MapSigns.CYAN,
                0.025, 0.75);
        gc.restore();
        MapSigns.titled(gc, cut(hostname, NAME, in.right() - in.side() - 32), in.side() + 16, plan.top() + dy,
                MapSigns.CYAN, NAME);
        come(gc, dy, t, pointed);
        int first = 0;
        for (ConnectionsPlan.Abroad one : plan.abroad()) {
            abroad(gc, one, first, dy);
            first += one.rows().length;
        }
        gc.save();
        gc.translate(0, dy);
        calls(gc, focus != null ? focus : pointed, t);
        starts(gc);
        gc.restore();
        first = 0;
        for (ConnectionsPlan.Abroad one : plan.abroad()) {
            ports(gc, one, first, dy);
            first += one.rows().length;
        }
        for (int i = 0; i < lines.groups().size(); i++) {
            for (int j = 0; j < lines.groups().get(i).lines().size(); j++) {
                line(gc, new Place(i, j), dy);
            }
        }
    }

    /** Where they come from, their addresses, and a line from each to the port it is on. */
    private void come(Brush gc, double dy, double t, Focus pointed) {
        ConnectionsPlan.Columns at = plan.at();
        for (int i = 0; i < comers.size(); i++) {
            Comer comer = comers.get(i);
            Said said = said(comer);
            double y = plan.comer(i) + dy;
            boolean near = focus == null || focus.comers().contains(i);
            boolean lit = focus != null ? near : pointed != null && pointed.comers().contains(i);
            boolean faded = pointed != null && !lit;
            String address = comer.who().get(0).address();
            Line line = lines.at(comer.at());
            boolean on = !comer.more() && address.equals(chosen);
            boolean hot = hit(at.list() - 5, y - 9.5, said.wide() + 10, 19, () -> {
                // Those there is no room for are in the list, with everybody else on that port.
                boolean again = comer.more() ? line.what().equals(chosen) : on;
                pick(comer.more() ? line.what() : address, again ? null : comer.more() ? one -> about(line, one)
                        : one -> one.address().equals(address));
            });
            if (on || hot) {
                gc.setFill(PICKED);
                gc.fillRoundRect(at.list() - 5, y - 9.5, said.wide() + 10, 19, 6, 6);
            }
            gc.save();
            gc.translate(0, dy);
            gc.setGlobalAlpha(near && !faded ? 1 : MapSigns.FAR);
            Color origin = comer.far() ? MapSigns.MAGENTA : MapSigns.HOUSE;
            MapSigns.strand(gc, plan.from(i, comer.far()), said.stopped() ? MUTED : origin, false, !said.stopped(), t,
                    i * 0.29 % 1);
            double from = at.list() + said.wide() + ConnectionsPlan.AFTER;
            double middle = plan.comer(i);
            if (said.stopped()) {
                // Shut out: its line stops where it starts.
                stop(gc, from + 2, middle, MapSigns.ALERT);
                write(gc, t("banned"), from + 11, middle, MapSigns.ALERT, SMALL);
            } else {
                Color colour = colourOf(line);
                MapSigns.strand(gc, plan.in(i, from, plan.line(comer.at().group(), comer.at().line())), colour,
                        lit || hot, true, t, i * 0.37 % 1);
                gc.setFill(colour);
                gc.fillOval(from - 2.5, middle - 2.5, 5, 5);
            }
            gc.setGlobalAlpha(near ? 1 : MapSigns.FAR);
            double x = at.list() + write(gc, said.name(), at.list(), middle, comer.more() || said.stopped() ? MUTED
                    : on || hot || lit ? TEXT : MapSigns.DIM, SMALL);
            if (!said.count().isEmpty()) {
                write(gc, said.count(), x + 6, middle, MUTED, SMALL);
            }
            if (said.you()) {
                tag(gc, at.list() + said.wide() - tagWidth(t("you")), middle, MapSigns.CYAN, Glyph.Kind.LAPTOP, t("you"));
            }
            gc.setGlobalAlpha(1);
            gc.restore();
        }
        if (!Double.isNaN(plan.globeY())) {
            double y = plan.globeY() + dy;
            Earth.draw(gc, at.from(), y, plan.globe(), t, MapSigns.MAGENTA);
            MapSigns.words(gc, at.from(), y + plan.globe() + 16, t("internet"), MapSigns.MAGENTA,
                    counted() ? List.of(t("{0} addresses", all.stream().filter(one -> one.comes() && one.far())
                            .map(Conversation::address).distinct().count())) : List.of(), 1);
        }
        if (!Double.isNaN(plan.nearY())) {
            double y = plan.nearY() + dy;
            boolean house = map.edge().behind();
            if (house) {
                MapSigns.router(gc, at.from(), y, false, false);
            } else {
                MapSigns.frame(gc, at.from() - MapSigns.ROUTER_WIDE / 2, y - 12, MapSigns.ROUTER_WIDE, 24, 24,
                        MapSigns.HOUSE, false, false);
                sign(gc, Glyph.Kind.LINK, at.from() - 6, y - 6, 12, MapSigns.HOUSE);
            }
            MapSigns.words(gc, at.from(), y + MapSigns.ROUTER_TALL / 2 + 13, nearby(), MapSigns.HOUSE, List.of(), 1);
        }
    }

    /** What those who are not on the internet come from. */
    private String nearby() {
        return map.edge().behind() ? t("local network") : t("private network");
    }

    /** One line of the server: its port, in the wall when somebody can come to it, and who answers on it. */
    private void line(Brush gc, Place place, double dy) {
        Across at = plan.at().inside();
        Line line = lines.at(place);
        boolean right = lines.groups().get(place.group()).right();
        double y = plan.line(place.group(), place.line()) + dy;
        double from = right ? at.chips() - 3 : line.port() > 0 ? at.side() - MapSigns.SOCKET / 2 : at.names() - 8;
        double words = right ? at.inner() : at.names();
        double end = right ? at.innerEnds() : at.ends();
        double wide = end + 8 - from;
        boolean on = line.what().equals(chosen);
        boolean hot = hit(from, y - 11, wide, 22, () -> pick(line.what(), on ? null : one -> about(line, one)));
        gc.setGlobalAlpha(near(place) ? 1 : MapSigns.FAR);
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            double back = right || line.port() == 0 ? from : at.side() + MapSigns.SOCKET / 2 - 4;
            gc.fillRect(back, y - 11, end + 8 - back, 22);
        }
        Color colour = colourOf(line);
        if (right) {
            MapSigns.chip(gc, String.valueOf(line.port()), at.chips(), y, at.chip(), colour, on, hot);
        } else if (line.port() > 0) {
            double alpha = gc.getGlobalAlpha();
            gc.setGlobalAlpha(1);
            MapSigns.socketWell(gc, at.side(), y);
            gc.setGlobalAlpha(alpha);
            MapSigns.socket(gc, String.valueOf(line.port()), at.side(), y, colour, on, hot);
        }
        write(gc, cut(nameOf(line), LABEL, end - words), words, y, on || hot ? TEXT : line.program() != null
                && line.program().known() ? MapSigns.DIM : MUTED, LABEL);
        gc.setGlobalAlpha(1);
    }

    /** The calls, in the colour of what they go to. What several have in common is one line. */
    private void calls(Brush gc, Focus on, double t) {
        Inside inside = plan.inside();
        for (int pass = 0; pass < 2; pass++) {
            for (Wires.Wire wire : inside.lines()) {
                Shown how = on == null ? Shown.PLAIN
                        : inside.links(wire).stream().anyMatch(on.links()::contains) ? Shown.LIT : Shown.FAR;
                if ((pass == 1) != (how == Shown.LIT)) {
                    continue;
                }
                Color colour = hue(lines.links().get(inside.links(wire).get(0)));
                gc.setGlobalAlpha(how == Shown.FAR ? MapSigns.FAR * 0.7 : 1);
                MapSigns.strand(gc, how == Shown.LIT ? wire.whole() : wire.own(), colour, how == Shown.LIT, true, t,
                        wire.call() * 0.31 % 1);
                MapSigns.arrow(gc, wire.x(), wire.y(), wire.way(), colour);
                gc.setGlobalAlpha(1);
            }
        }
    }

    /** Where they start, joined to the name of who calls. */
    private void starts(Brush gc) {
        for (Inside.Bracket held : plan.inside().brackets()) {
            gc.setStroke(faded(TEXT, 0.35));
            gc.setLineWidth(1);
            double x = Math.round(held.x()) + 0.5;
            double top = Math.round(held.top()) + 0.5;
            double bottom = Math.round(held.bottom()) + 0.5;
            gc.strokePolyline(new double[]{x, x + 5, x + 5, x}, new double[]{top, top, bottom, bottom}, 4);
        }
        for (Inside.Start start : plan.inside().starts()) {
            gc.setGlobalAlpha(near(new Place(start.group(), start.line())) ? 1 : MapSigns.FAR);
            if (Math.abs(start.x() - start.from()) > 4) {
                line(gc, start.from(), start.y(), start.x(), start.y(), faded(TEXT, 0.35));
            }
            MapSigns.start(gc, start.x(), start.y(), TEXT);
        }
        gc.setGlobalAlpha(1);
    }

    /** What is called at one kind of place: its frame, and what each port is. */
    private void abroad(Brush gc, ConnectionsPlan.Abroad one, int first, double dy) {
        double wall = plan.at().abroad();
        Naming.Place where = lines.outs().get(first).where();
        Color colour = NetworkTree.colourOf(where);
        String title = where == Naming.Place.INTERNET ? t("internet") : t("private network");
        double end = wall - MapSigns.SOCKET / 2 - 6;
        double words = 0;
        boolean near = false;
        for (int i = 0; i < one.rows().length; i++) {
            words = Math.max(words, wide(lines.outs().get(first + i)));
            near |= near(first + i);
        }
        double left = Math.max(plan.at().left(), Math.min(end - words - 12, wall - width(title, HEADING) - 30));
        gc.setGlobalAlpha(near ? 1 : MapSigns.FAR);
        MapSigns.cabinet(gc, left, one.top() + dy, wall - left, one.bottom() - one.top(), colour, 0.03, 0.6);
        MapSigns.onEdge(gc, cut(title, HEADING, wall - left - 24), left + 12, one.top() + dy, colour, HEADING);
        for (int i = 0; i < one.rows().length; i++) {
            Out out = lines.outs().get(first + i);
            double y = one.rows()[i] + dy;
            boolean on = same(out, chosen);
            boolean hot = hit(left, y - 12, wall + MapSigns.SOCKET / 2 - left, 24, () -> pick(on ? null : out,
                    call -> call.leaves() && answers(out, call)));
            if (on || hot) {
                gc.setFill(on ? PICKED : HOVER);
                gc.fillRect(left + 2, y - 11, wall - left - 4, 22);
            }
            gc.setGlobalAlpha(near(first + i) ? 1 : MapSigns.FAR);
            double from = left + 10;
            String count = many(out);
            if (width(calledAs(out), LABEL) + 12 + width(count, SMALL) > end - from) {
                count = "";
            }
            Font font = width(calledAs(out), LABEL) <= end - from ? LABEL : SMALL;
            write(gc, cut(calledAs(out), font, end - from), from, y, on || hot ? TEXT : MapSigns.DIM, font);
            writeTo(gc, count, end, y, MUTED, SMALL);
        }
        gc.setGlobalAlpha(1);
    }

    /** The ports it answers on, in its wall, and where the calls to them leave the server. */
    private void ports(Brush gc, ConnectionsPlan.Abroad one, int first, double dy) {
        ConnectionsPlan.Columns at = plan.at();
        for (int i = 0; i < one.rows().length; i++) {
            Out out = lines.outs().get(first + i);
            Color colour = NetworkTree.colourOf(out.where());
            double y = one.rows()[i] + dy;
            boolean on = same(out, chosen);
            double alpha = near(first + i) ? 1 : MapSigns.FAR;
            gc.setGlobalAlpha(alpha);
            MapSigns.mouth(gc, at.side(), y, colour, on);
            if (out.port() == 0) {
                MapSigns.mouth(gc, at.abroad(), y, colour, on);
                continue;
            }
            gc.setGlobalAlpha(1);
            MapSigns.socketWell(gc, at.abroad(), y);
            gc.setGlobalAlpha(alpha);
            MapSigns.socket(gc, String.valueOf(out.port()), at.abroad(), y, colour, on, over(at.left(), y - 12,
                    at.abroad() + MapSigns.SOCKET / 2 - at.left(), 24));
        }
        gc.setGlobalAlpha(1);
    }

    /** How wide the words of something outside are. */
    private static double wide(Out out) {
        return width(calledAs(out), LABEL) + (many(out).isEmpty() ? 0 : 12 + width(many(out), SMALL));
    }

    // What belongs together

    /** Whether something outside has to do with what is looked at, by its place among them. */
    private boolean near(int out) {
        return focus == null || focus.outs().contains(out);
    }

    private void pick(Object what, Predicate<Conversation> which) {
        chosen = which == null ? null : what;
        onPick.accept(which);
        paint();
    }

    private boolean near(Place place) {
        return focus == null || focus.lines().contains(place);
    }

    /** Whether somebody is on this line, or its program calls: on any of its ports, a program is the same one. */
    private static boolean about(Line line, Conversation one) {
        if (line.what() instanceof ServerLines.Several several) {
            return one.caller() != null && several.programs().contains(one.caller());
        }
        Program program = line.program();
        return program.equals(one.caller()) || program.equals(one.answers()) && one.port() == line.port();
    }

    private boolean answers(Out out, Conversation one) {
        return out.where() == one.where() && (out.port() == one.port() || out.port() == 0 && lines.outs().stream()
                .noneMatch(other -> other.where() == one.where() && other.port() == one.port()));
    }

    /** Which call of the picture this one is, or -1. */
    private int link(Conversation one) {
        for (int i = 0; i < lines.links().size(); i++) {
            Link link = lines.links().get(i);
            Line from = lines.at(link.from());
            boolean calls = one.caller().equals(from.program()) || from.what() instanceof ServerLines.Several several
                    && several.programs().contains(one.caller());
            if (calls && (one.leaves() ? link.out() >= 0 && answers(lines.outs().get(link.out()), one)
                    : link.to() != null && link.to().equals(lines.at(one.answers(), one.port())))) {
                return i;
            }
        }
        return -1;
    }

    private Focus of(Predicate<Conversation> which) {
        Focus found = new Focus(new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>());
        for (int i = 0; i < comers.size(); i++) {
            if (comers.get(i).who().stream().anyMatch(which)) {
                found.comers().add(i);
                found.lines().add(comers.get(i).at());
            }
        }
        for (Conversation one : all) {
            int index = one.comes() || !which.test(one) ? -1 : link(one);
            if (index >= 0) {
                Link link = lines.links().get(index);
                found.links().add(index);
                found.lines().add(link.from());
                if (link.to() != null) {
                    found.lines().add(link.to());
                }
                if (link.out() >= 0) {
                    found.outs().add(link.out());
                }
                // Lines held together call as one.
                for (int i = 1; i < lines.joined(link.from()); i++) {
                    found.lines().add(new Place(link.from().group(), link.from().line() + i));
                }
            }
        }
        return found;
    }

    /** What the pointer is on, null when it is on nothing that anybody talks to. */
    private Focus pointed(double dy) {
        ConnectionsPlan.Columns at = plan.at();
        for (int i = 0; i < comers.size(); i++) {
            Comer comer = comers.get(i);
            if (over(at.list() - 5, plan.comer(i) + dy - 9.5, said(comer).wide() + 10, 19)) {
                return of(comer.who()::contains);
            }
        }
        for (int i = 0; i < lines.groups().size(); i++) {
            boolean right = lines.groups().get(i).right();
            double from = right ? at.inside().chips() - 3 : at.plug();
            double end = (right ? at.inside().innerEnds() : at.inside().ends()) + 8;
            for (int j = 0; j < lines.groups().get(i).lines().size(); j++) {
                Line line = lines.at(new Place(i, j));
                if (over(from, plan.line(i, j) + dy - 11, end - from, 22)) {
                    return of(one -> about(line, one));
                }
            }
        }
        int first = 0;
        for (ConnectionsPlan.Abroad place : plan.abroad()) {
            for (int i = 0; i < place.rows().length; i++) {
                Out out = lines.outs().get(first + i);
                if (over(at.left(), place.rows()[i] + dy - 12, at.abroad() + MapSigns.SOCKET / 2 - at.left(), 24)) {
                    return of(one -> one.leaves() && answers(out, one));
                }
            }
            first += place.rows().length;
        }
        return null;
    }
}
