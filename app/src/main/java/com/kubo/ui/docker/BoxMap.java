package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.FileLinks.Link;
import com.kubo.docker.Known;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Var;
import com.kubo.model.docker.Health;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.BenchHands.Part;
import com.kubo.ui.drawn.Crate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * One container, large: the networks it is plugged into over it, who comes in on its left and by which port, whom it calls on its right,
 * what it keeps, what it is told and what it writes under it. Each thing opens where it is changed.
 */
final class BoxMap extends ClickMap {

    private static final double WALL = 92;
    private static final double TOP = WALL + 36;
    private static final double RAILS = 232;
    private static final double RAIL = 26;
    private static final double IN = 30;
    private static final double OUT = 36;
    private static final double LEAST = 204;
    private static final double KEPT = 25;
    private static final double LINE = 19;
    private static final double PLATE = 46;
    /** Where the names of those that call it begin. */
    private static final double NAMES = 104;

    private Board board;
    private String name = "";
    private Service its;
    private Box box;
    private double[] busy = {};
    private BenchHands hands;
    private Runnable back;
    private List<Port> ports = List.of();
    private List<Link> callers = List.of();
    private List<Link> calls = List.of();
    private List<Give> gives = List.of();
    /** The room the longest name of those that call it asks for, and of those it calls. */
    private double before;
    private double after;

    BoxMap() {
        super(true);
    }

    /** @param back to the whole stack */
    void setHands(BenchHands hands, Runnable back) {
        this.hands = hands;
        this.back = back;
    }

    /** @param busy the cores it kept busy, the last readings; empty when nothing was read */
    void show(Board board, String service, double[] busy) {
        if (!service.equals(name)) {
            scrollTo(0);
        }
        this.board = board;
        this.name = service;
        this.busy = busy;
        its = board.file().service(service);
        box = board.box(service);
        if (its != null) {
            ports = its.ports().stream().sorted(Comparator.comparing(Port::here).thenComparing(Port::port)).toList();
            callers = board.to(service).stream().filter(Link::calls).toList();
            calls = board.from(service).stream().sorted(Comparator.comparing((Link one) -> !one.calls())).toList();
            gives = its.gives().stream().filter(one -> !one.kind().equals("tmpfs")).toList();
            before = NAMES + longest(callers.stream().map(Link::from)) + 32 + PLATE;
            double another = board.file().services().size() > 1 ? width(t("wait for another"), FineSigns.LINE) : 0;
            after = calls.isEmpty() ? 66 + another : 38 + PLATE + 26 + 40 + Math.max(another, longest(calls.stream().map(Link::to)));
        }
        paint();
    }

    @Override
    protected double beyond() {
        return 8;
    }

    private Runnable can(Runnable act) {
        return hands == null ? null : act;
    }

    private Runnable part(Part part, Object which) {
        return can(() -> hands.open(name, part, which));
    }

    // Where things are

    private double tall() {
        return Math.max(LEAST, Math.max((ports.size() + callers.size() + 1) * IN + 12, (calls.size() + 1) * OUT + 8));
    }

    private static double longest(Stream<String> names) {
        return names.mapToDouble(one -> width(one, FineSigns.LINE)).max().orElse(0);
    }

    /** Narrower when long names stand on both sides of it. */
    private double wide(double w) {
        double usual = Math.max(236, Math.min(310, w * 0.35));
        return Math.round(Math.max(Math.min(usual, 274), Math.min(usual, w - before - after)));
    }

    /** In the middle, or as far from it as the names on one side ask for. */
    private double left(double w) {
        double free = w - wide(w);
        return Math.round(Math.max(Math.min(before, free - 210), Math.min(free / 2 - 6, Math.max(before, free - after))));
    }

    private double under() {
        return TOP + tall() + 24;
    }

    private int told() {
        return Math.min(its.variables().size(), 9);
    }

    @Override
    protected double content(double width) {
        return its == null ? 0 : under() + Math.max((gives.size() + 1) * KEPT + 6, Math.max(26 + (told() + 1) * LINE, 110));
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (its == null || w < 420) {
            return;
        }
        double up = -Math.round(offset());
        double x = left(w);
        double wide = wide(w);
        double tall = tall();
        rails(gc, w, up, x, wide);
        ins(gc, x, up, t);
        head(gc, up, t);
        wall(gc, w, up + WALL);
        outs(gc, w, x + wide, up, t);
        keeps(gc, x, x + wide, up);
        crate(gc, x, up + TOP, wide, tall);
        told(gc, x - 34, up + under());
        log(gc, x + wide + 34, w, up + under());
    }

    private boolean outside() {
        return ports.stream().anyMatch(port -> !port.here());
    }

    private void head(GraphicsContext gc, double up, double t) {
        long ways = ports.stream().filter(port -> !port.here()).count();
        boolean out = ways > 0;
        if (out) {
            gc.setStroke(MapSigns.faded(MapSigns.MAGENTA, 0.8));
            gc.setLineWidth(1.5);
            gc.strokeLine(BenchPlan.TRUNK + 0.5, up + 60, BenchPlan.TRUNK + 0.5, up + WALL);
        }
        Earth.draw(gc, BenchPlan.TRUNK, up + 32, 27, t, out ? MapSigns.MAGENTA : FineSigns.DEAD);
        write(gc, t("internet"), 68, up + 22, out ? MapSigns.MAGENTA : QUIET, FineSigns.HEAD);
        write(gc, ways == 0 ? t("no way in") : ways == 1 ? t("1 way in") : t("{0} ways in", ways), 68, up + 40, QUIET, FineSigns.SAID);
    }

    private void wall(GraphicsContext gc, double w, double y) {
        double x = 68;
        if (outside()) {
            line(gc, 0, y, BenchPlan.TRUNK - 6, y, FineSigns.WALL);
            FineSigns.dot(gc, BenchPlan.TRUNK + 0.5, y + 0.5, MapSigns.AMBER, 3.2);
        }
        line(gc, outside() ? BenchPlan.TRUNK + 6 : 0, y, 60, y, FineSigns.WALL);
        if (ports.stream().anyMatch(Port::here)) {
            FineSigns.dot(gc, BenchPlan.HERE + 0.5, y + 0.5, MapSigns.GREEN, 3.2);
        }
        boolean hot = back != null && hit(x - 4, y - 11, width(board.name(), FineSigns.HEAD) + 8, 22, back);
        double wide = write(gc, board.name(), x, y, hot ? Color.WHITE : MapSigns.CYAN, FineSigns.HEAD);
        if (back != null) {
            line(gc, x, y + 9, x + wide, y + 9, hot ? MUTED : FineSigns.UNDER);
        }
        String file = board.draft().paths().get(its.where().file());
        String words = file.substring(file.lastIndexOf('/') + 1);
        double text = width(words, FineSigns.LINE);
        boolean on = hands != null && hit(w - text - 6, y - 11, text + 10, 22, hands::text);
        writeTo(gc, words, w, y, on ? Color.WHITE : MUTED, FineSigns.LINE);
        line(gc, w - text, y + 9, w, y + 9, on ? MUTED : FineSigns.UNDER);
        line(gc, x + wide + 12, y, w - text - 12, y, FineSigns.WALL);
    }

    /** Each network is a rail over it, with the others that are plugged into it. */
    private void rails(GraphicsContext gc, double w, double up, double x, double wide) {
        List<String> nets = its.networks();
        int most = Math.min(3, nets.size());
        for (int i = 0; i < most; i++) {
            String net = nets.get(i);
            Color colour = BenchWords.net(board, net);
            double y = up + 16 + i * RAIL;
            double plug = x + wide - 44 - i * 22;
            boolean hot = hands != null && hit(RAILS - 4, y - 12, x + wide - RAILS, 24, part(Part.NETWORKS, net));
            double from = RAILS + write(gc, cut(BenchWords.net(net), NAME, plug - RAILS - 20), RAILS, y, hot ? Color.WHITE : colour, NAME) + 10;
            List<Service> others = board.file().on(net).stream().filter(one -> !one.name().equals(name)).toList();
            line(gc, from, y, others.isEmpty() ? plug : w, y, MapSigns.faded(colour, 0.7));
            gc.setStroke(colour);
            gc.setLineWidth(1.4);
            gc.strokeLine(plug + 0.5, y, plug + 0.5, up + TOP - 4);
            FineSigns.dot(gc, plug + 0.5, y + 0.5, colour, 3);
            double at = x + wide + 6;
            for (int n = 0; n < others.size(); n++) {
                Service one = others.get(n);
                String its = cut(one.name(), FineSigns.SAID, 90);
                double room = 24 + width(its, FineSigns.SAID) + 16;
                if (at + room > w - (n < others.size() - 1 ? 26 : 0)) {
                    gc.setFill(WELL);
                    gc.fillRect(at - 4, y - 8, 30, 16);
                    write(gc, "+" + (others.size() - n), at, y, MUTED, FineSigns.SAID);
                    break;
                }
                gc.setFill(Color.web("#0b0b11"));
                gc.fillRect(at - 5, y - 9, room - 4, 18);
                boolean on = hands != null && hit(at - 4, y - 12, room - 4, 24, () -> hands.open(one.name(), null, null));
                Box other = board.box(one.name());
                BoxSigns.tiny(gc, at, y, other == null ? MapSigns.HOUSE : BoxWords.colour(other), 0, on ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
                write(gc, its, at + 24, y, on ? Color.WHITE : MUTED, FineSigns.SAID);
                at += room;
            }
        }
        if (nets.isEmpty()) {
            String mode = its.mode().isEmpty() ? t("no network") : its.mode().equals("host") ? t("the server's own network") : its.mode();
            write(gc, mode, RAILS, up + 16, MUTED, FineSigns.LINE);
        }
        double y = up + 16 + most * RAIL;
        if (hands != null && its.mode().isEmpty()) {
            boolean hot = hit(RAILS - 6, y - 12, 160, 24, part(Part.NETWORKS, null));
            FineSigns.plus(gc, RAILS + 5, y, hot ? Color.WHITE : MUTED);
            write(gc, nets.size() > most ? t("{0} more", nets.size() - most) : t("plug into another"), RAILS + 18, y, hot ? Color.WHITE : MUTED,
                    FineSigns.SAID);
        }
    }

    // Who comes in

    private void ins(GraphicsContext gc, double x, double up, double t) {
        double y = up + TOP + 21;
        int i = 0;
        for (Port port : ports) {
            double at = y + i++ * IN;
            Color colour = port.here() ? MapSigns.GREEN : MapSigns.AMBER;
            double from = port.here() ? BenchPlan.HERE : BenchPlan.TRUNK;
            FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, from, up + WALL + 2, from, at, 66, at), MapSigns.faded(colour, 0.85), 1.5);
            boolean hot = hands != null && hit(60, at - 13, x - 60, 26, part(Part.PORTS, port));
            String out = port.port() == 0 ? "?" : String.valueOf(port.port());
            FineSigns.chip(gc, 66, at, 54, 20, out, colour, hot);
            Strand strand = Strand.line(121, at, x - PLATE - 8, at);
            FineSigns.cable(gc, strand, colour, 1.5);
            MapSigns.arrow(gc, x - PLATE - 2, at, 1, colour);
            if (box != null && box.runs() && !port.here()) {
                light(gc, strand, colour, 1, t, i * 0.31 % 1);
            }
            if (!port.protocol().equals("tcp") && !port.protocol().isEmpty()) {
                write(gc, port.protocol(), 126, at - 8, QUIET, FineSigns.SMALLEST);
            }
            plate(gc, x - PLATE, at, port.inside(), colour, hot);
        }
        for (Link link : callers) {
            double at = y + i++ * IN;
            Service from = board.file().service(link.from());
            Box other = board.box(link.from());
            boolean cut = link.network().isEmpty();
            Color colour = cut ? FineSigns.FAULT : MapSigns.GREEN;
            boolean hot = hands != null && hit(60, at - 13, x - 60 - PLATE, 26, () -> hands.open(link.from(), null, null));
            BoxSigns.small(gc, 66, at, other == null ? MapSigns.HOUSE : BoxWords.colour(other),
                    other == null ? 0 : BoxWords.share(board.yard(), other),
                    hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
            double end = named(gc, from.name(), NAMES, at, x - PLATE - NAMES - 28, hot ? Color.WHITE : TEXT) + 8;
            Strand strand = Strand.line(end, at, x - PLATE - 8, at);
            call(gc, strand, x - PLATE - 2, at, colour, cut);
            if (!cut && live(link)) {
                light(gc, strand, colour, 1, t, i * 0.31 % 1);
            }
            plate(gc, x - PLATE, at, number(its, link), colour, false);
        }
        if (hands != null && its.opens()) {
            double at = y + i * IN;
            boolean hot = hit(60, at - 12, 170, 24, part(Part.PORTS, null));
            FineSigns.plus(gc, 80, at, hot ? Color.WHITE : MUTED);
            write(gc, t("open a port"), 104, at, hot ? Color.WHITE : MUTED, FineSigns.LINE);
        }
    }

    /** A name as long as it is, on two lines when it has to. @return where it ends */
    private static double named(GraphicsContext gc, String name, double x, double y, double room, Color ink) {
        if (width(name, FineSigns.LINE) <= room) {
            return x + write(gc, name, x, y, ink, FineSigns.LINE);
        }
        List<String> lines = wrapped(name, FineSigns.SMALLEST, room, 2);
        double end = x;
        for (int i = 0; i < lines.size(); i++) {
            end = Math.max(end, x + write(gc, lines.get(i), x, y + (i * 2 - lines.size() + 1) * 6, ink, FineSigns.SMALLEST));
        }
        return end;
    }

    private static void call(GraphicsContext gc, Strand strand, double x, double y, Color colour, boolean cut) {
        if (cut) {
            FineSigns.dashed(gc, strand, colour, 1.4);
            BoxSigns.cross(gc, x - 5, y, 4, colour);
        } else {
            FineSigns.cable(gc, strand, colour, 1.5);
            MapSigns.arrow(gc, x, y, 1, colour);
        }
    }

    private static int number(Service to, Link link) {
        Known known = to == null ? null : Known.of(to.image());
        return link.port() > 0 ? link.port() : known == null ? 0 : known.port();
    }

    private boolean live(Link link) {
        Box from = board.box(link.from());
        Box to = board.box(link.to());
        return from != null && to != null && board.yard().talks().of(from.name()).stream()
                .anyMatch(one -> one.to().equals(to.name()) && one.open() > 0);
    }

    /** The port it listens on, on its wall. */
    private void plate(GraphicsContext gc, double x, double y, int number, Color colour, boolean hot) {
        double top = Math.round(y - 10);
        gc.setFill(WELL);
        gc.fillRect(x, top, PLATE, 20);
        gc.setFill(MapSigns.faded(colour, hot ? 0.34 : 0.1));
        gc.fillRect(x, top, PLATE, 20);
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokeRect(x + 0.5, top + 0.5, PLATE - 1, 19);
        String words = number > 0 ? String.valueOf(number) : "?";
        write(gc, words, x + (PLATE - width(words, FineSigns.LINE)) / 2, y, hot ? Color.WHITE : colour, FineSigns.LINE);
    }

    // Whom it calls

    private void outs(GraphicsContext gc, double w, double x, double up, double t) {
        double y = up + TOP + 21;
        double chip = x + 38;
        double small = chip + PLATE + 26;
        for (int i = 0; i < calls.size(); i++) {
            Link link = calls.get(i);
            Service to = board.file().service(link.to());
            Box other = board.box(link.to());
            double at = y + i * OUT;
            boolean waits = !link.calls();
            boolean cut = link.calls() && link.network().isEmpty();
            Color colour = waits ? MUTED : cut ? FineSigns.FAULT : MapSigns.GREEN;
            boolean hot = hands != null && hit(small - 4, at - 15, w - small + 4, 30, () -> hands.open(link.to(), null, null));
            int number = waits ? 0 : number(to, link);
            FineSigns.dot(gc, x + 2, at, waits ? MUTED : FineSigns.START, 2.8);
            if (number > 0) {
                Strand first = Strand.line(x + 5, at, chip, at);
                Strand second = Strand.line(chip + PLATE, at, small - 8, at);
                if (cut) {
                    FineSigns.dashed(gc, first, colour, 1.4);
                } else {
                    FineSigns.cable(gc, first, colour, 1.5);
                }
                call(gc, second, small - 2, at, colour, cut);
                if (!cut && live(link)) {
                    light(gc, first, colour, 1, t, i * 0.37 % 1);
                }
                plate(gc, chip, at, number, colour, false);
            } else {
                Strand strand = Strand.line(x + 5, at, small - 8, at);
                if (waits) {
                    FineSigns.dashed(gc, strand, colour, 1.1);
                    MapSigns.arrow(gc, small - 2, at, 1, colour);
                    write(gc, t("waits"), chip - 4, at - 9, QUIET, FineSigns.SMALLEST);
                } else {
                    call(gc, strand, small - 2, at, colour, cut);
                }
            }
            BoxSigns.small(gc, small, at, other == null ? MapSigns.HOUSE : BoxWords.colour(other),
                    other == null ? 0 : BoxWords.share(board.yard(), other),
                    hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
            double words = small + 40;
            boolean two = width(link.to(), FineSigns.LINE) > w - words;
            named(gc, link.to(), words, at - 7, w - words, hot ? Color.WHITE : TEXT);
            String said = cut ? t("no network in common") : BenchWords.image(to) + " " + BenchWords.version(to);
            write(gc, cut(said.strip(), FineSigns.SMALLEST, w - words), words, at + (two ? 12 : 7), cut ? FineSigns.FAULT : QUIET,
                    FineSigns.SMALLEST);
        }
        if (hands != null && board.file().services().size() > 1) {
            double at = y + calls.size() * OUT;
            double words = calls.isEmpty() ? x + 62 : small + 40;
            boolean hot = hit(words - 40, at - 12, w - words + 40, 24, part(Part.NEEDS, null));
            FineSigns.plus(gc, words - 22, at, hot ? Color.WHITE : MUTED);
            named(gc, t("wait for another"), words, at, w - words, hot ? Color.WHITE : MUTED);
        }
    }

    // Itself

    private Crate.Look look() {
        return board.added().contains(name) ? Crate.Look.NEW : board.changed().contains(name) ? Crate.Look.CHANGED
                : box != null && !box.runs() && !box.broken() ? Crate.Look.OFF : Crate.Look.PLAIN;
    }

    private void crate(GraphicsContext gc, double x, double y, double wide, double tall) {
        Crate.Look look = look();
        Color colour = box == null ? MapSigns.HOUSE : BoxWords.colour(box);
        Crate.draw(gc, x, y, wide, tall, colour, look, false);
        List<String> nets = its.networks();
        for (int i = 0; i < Math.min(3, nets.size()); i++) {
            Crate.plug(gc, x + wide - 44 - i * 22 + 0.5, y + 0.5, BenchWords.net(board, nets.get(i)), true);
        }
        double left = x + 16;
        double right = x + wide - Crate.DOOR - 12;
        double at = y + 26;
        String state = look == Crate.Look.NEW ? t("new") : box == null ? "" : state();
        double said = width(state, FineSigns.SAID);
        write(gc, cut(name, FineSigns.TITLE, right - left - said - 10), left, at, TEXT, FineSigns.TITLE);
        writeTo(gc, state, right, at + 1, look == Crate.Look.NEW ? Crate.NEW : colour, FineSigns.SAID);
        at += 23;
        image(gc, left, at, right);
        at += 19;
        runs(gc, left, at, right);
        at += 14;
        line(gc, left, at, right, at, MapSigns.faded(colour, 0.22));
        at += 18;
        memory(gc, left, at, right);
        at += 21;
        cores(gc, left, at, right);
        at += 16;
        line(gc, left, at, right, at, MapSigns.faded(colour, 0.22));
        at += 18;
        check(gc, left, at, right);
        at += 21;
        comes(gc, left, at, right);
    }

    private String state() {
        String wrong = BoxWords.state(board.yard(), box);
        if (!wrong.isEmpty()) {
            return wrong;
        }
        return box.facts().life().started() == null ? DockerWords.state(box.container().state())
                : Words.context("lasting", "since {0}", BoxWords.lasted(box.facts().life().started(), board.yard().at()));
    }

    private boolean word(GraphicsContext gc, String words, double x, double y, Color ink, javafx.scene.text.Font font, Part part) {
        double wide = width(words, font);
        boolean hot = hands != null && hit(x - 5, y - 10, wide + 10, 20, part(part, null));
        write(gc, words, x, y, hot ? Color.WHITE : ink, font);
        if (hands != null && wide > 0) {
            line(gc, x, y + 9, x + wide, y + 9, hot ? MUTED : FineSigns.UNDER);
        }
        return hot;
    }

    private void image(GraphicsContext gc, double x, double y, double right) {
        String version = BenchWords.version(its);
        String newer = board.newer().get(name);
        double fresh = newer == null ? 0 : width(newer, FineSigns.SAID) + 18;
        String words = cut((BenchWords.image(its) + " " + version).strip(), FineSigns.PLAIN, right - x - fresh);
        word(gc, words, x, y, MapSigns.DIM, FineSigns.PLAIN, Part.IMAGE);
        if (newer != null) {
            double at = x + width(words, FineSigns.PLAIN) + 14;
            BoxSigns.newer(gc, at, y, FineSigns.VIOLET);
            boolean hot = hands != null && hit(at - 6, y - 10, fresh, 20, part(Part.IMAGE, newer));
            write(gc, newer, at + 9, y, hot ? Color.WHITE : FineSigns.VIOLET, FineSigns.SAID);
        }
    }

    private void runs(GraphicsContext gc, double x, double y, double right) {
        String user = its.user().isEmpty() ? "" : t("as {0}", its.user());
        double wide = user.isEmpty() ? 0 : width(user, FineSigns.SAID) + 10;
        String runs = its.command().isEmpty() ? t("what its image runs") : its.command();
        word(gc, cut(runs, FineSigns.SAID, right - x - wide), x, y, its.command().isEmpty() ? QUIET : MUTED, FineSigns.SAID, Part.RUNS);
        if (its.privileged()) {
            writeTo(gc, t("every right"), right, y, MapSigns.AMBER, FineSigns.SAID);
        } else if (!user.isEmpty()) {
            writeTo(gc, user, right, y, QUIET, FineSigns.SAID);
        }
    }

    private void bar(GraphicsContext gc, String title, double x, double y, double right, String said, Part part) {
        boolean hot = hands != null && hit(x - 5, y - 10, right - x + 10, 20, part(part, null));
        write(gc, title, x, y, hot ? TEXT : QUIET, FineSigns.SAID);
        writeTo(gc, said, right, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.SAID);
    }

    private void memory(GraphicsContext gc, double x, double y, double right) {
        long limit = its.memory();
        long takes = box == null ? 0 : box.memory();
        String said = takes > 0 ? limit > 0 ? BoxRoute.of(takes, limit) : BoxWords.size(takes) : limit > 0 ? t("{0} at most", BoxWords.whole(limit))
                : t("no limit");
        bar(gc, t("memory"), x, y, right, said, Part.MEMORY);
        double from = x + 54;
        long whole = limit > 0 ? limit : board.yard().machine().memory();
        double share = whole <= 0 ? 0 : (double) takes / whole;
        Crate.ribs(gc, from, y - 6, Math.max(24, right - from - width(said, FineSigns.SAID) - 8), 12, share > 0.9 && limit > 0 ? FineSigns.FAULT
                : MapSigns.GREEN, share, limit > 0 ? 1 : 0);
    }

    private void cores(GraphicsContext gc, double x, double y, double right) {
        double now = box == null ? -1 : box.cores();
        double limit = its.cores();
        String most = limit > 0 ? limit == 1 ? t("1 core") : t("{0} cores", BoxWords.cores(limit, 2)) : "";
        String takes = now < 0 ? "" : BoxWords.cores(now) + (now < 0.995 ? "" : " " + t("cores"));
        String said = takes.isEmpty() ? most.isEmpty() ? t("no limit") : most : most.isEmpty() ? takes : t("{0} of {1}", takes, most);
        bar(gc, t("cores"), x, y, right, said, Part.CORES);
        double from = x + 54;
        double wide = Math.max(24, right - from - width(said, FineSigns.SAID) - 8);
        if (busy.length < 2) {
            double whole = limit > 0 ? limit : Math.max(1, board.yard().machine().cores());
            Crate.ribs(gc, from, y - 6, wide, 12, MapSigns.GREEN, Math.max(0, now) / whole, limit > 0 ? 1 : 0);
            return;
        }
        double top = 0.25;
        for (double one : busy) {
            top = Math.max(top, one);
        }
        int many = Math.min(busy.length, (int) (wide / 4));
        for (int i = 0; i < many; i++) {
            double value = busy[busy.length - many + i];
            double tall = value < 0 ? 0 : Math.max(1.5, 13 * value / top);
            gc.setFill(MapSigns.faded(MapSigns.GREEN, i == many - 1 ? 1 : 0.6));
            gc.fillRect(from + i * 4, y + 6.5 - tall, 2.6, tall);
        }
    }

    /** Its heart: whether something looks at how it is, and what that says. */
    private void check(GraphicsContext gc, double x, double y, double right) {
        Check check = its.check();
        Health health = box == null ? Health.NONE : box.container().health();
        boolean asked = check != null && !check.off() || check == null && health != Health.NONE;
        Color colour = !asked ? FineSigns.DEAD : health == Health.UNHEALTHY ? FineSigns.FAULT : health == Health.HEALTHY ? MapSigns.GREEN
                : MapSigns.CYAN;
        beats(gc, x, y, 46, colour, asked);
        String every = check == null || check.every().isEmpty() ? "" : t("every {0}", check.every());
        String said = !asked ? t("nobody checks it") : health == Health.UNHEALTHY ? t("does not answer well") : health == Health.HEALTHY
                ? t("answers well")
                : health == Health.STARTING ? t("starting") : t("checked");
        word(gc, cut(every.isEmpty() || !asked ? said : said + ", " + every, FineSigns.SAID, right - x - 54), x + 54, y,
                asked ? colour == FineSigns.FAULT
                ? FineSigns.FAULT : MapSigns.DIM : QUIET, FineSigns.SAID, Part.CHECK);
    }

    private static void beats(GraphicsContext gc, double x, double y, double wide, Color colour, boolean alive) {
        gc.setStroke(colour);
        gc.setLineWidth(1.3);
        if (!alive) {
            gc.strokeLine(x, y + 0.5, x + wide, y + 0.5);
            return;
        }
        double c = x + wide * 0.42;
        double[] xs = {x, c - 7, c - 4, c, c + 4, c + 7, c + 10, x + wide};
        double[] ys = {y, y, y - 3, y + 5, y - 8, y + 4, y, y};
        gc.strokePolyline(xs, ys, xs.length);
    }

    private void comes(GraphicsContext gc, double x, double y, double right) {
        String policy = its.policy();
        boolean off = policy.equals("no");
        Glyph.drawThin(gc, Glyph.Kind.RESTART, Math.round(x + 16), Math.round(y - 7), 14, off ? FineSigns.DEAD : MapSigns.GREEN);
        String said = off ? t("stays off after a reboot") : policy.startsWith("on-failure") ? t("starts again when it fails")
                : t("starts again by itself");
        word(gc, cut(said, FineSigns.SAID, right - x - 54), x + 54, y, off ? MapSigns.AMBER : MapSigns.DIM, FineSigns.SAID, Part.COMES);
    }

    // What it keeps

    private void keeps(GraphicsContext gc, double x, double end, double up) {
        double y = up + TOP + tall();
        double at = up + under() + 4;
        double from = x + 20;
        if (!gives.isEmpty()) {
            for (int i = gives.size() - 1; i >= 0; i--) {
                FineSigns.hook(gc, from, y, at + i * KEPT, from + 15, MapSigns.faded(FineSigns.VIOLET, 0.85), 1.4);
            }
        }
        for (Give give : gives) {
            boolean hot = hands != null && hit(from + 12, at - 12, end - from, 24, part(Part.DATA, give));
            boolean socket = give.source().endsWith("/docker.sock");
            Color colour = give.nameless() || socket ? MapSigns.AMBER : FineSigns.VIOLET;
            if (give.kind().equals("volume")) {
                BoxSigns.disc(gc, from + 17, at, colour);
            } else {
                FineSigns.folder(gc, from + 17, at, colour);
            }
            double right = end;
            long size = size(give);
            String said = socket ? t("commands docker") : give.readOnly() ? t("read only") : size > 0 ? BoxWords.size(size) : "";
            if (!said.isEmpty()) {
                right -= writeTo(gc, said, end, at, socket ? MapSigns.AMBER : MUTED, FineSigns.SAID) + 10;
            }
            double words = from + 41;
            String source = BenchWords.source(give);
            words += write(gc, give.kind().equals("volume") ? cut(source, FineSigns.LINE, right - words)
                    : DockerMap.tail(source, FineSigns.LINE, right - words),
                    words, at, hot ? Color.WHITE : TEXT, FineSigns.LINE) + 9;
            write(gc, BenchMap.place(give.at(), right - words), words, at, QUIET, FineSigns.SMALLEST);
            at += KEPT;
        }
        if (hands != null) {
            boolean hot = hit(from - 8, at - 12, 170, 24, part(Part.DATA, null));
            FineSigns.plus(gc, from + 24, at, hot ? Color.WHITE : MUTED);
            write(gc, gives.isEmpty() ? t("keep a folder") : t("keep another folder"), from + 41, at, hot ? Color.WHITE : MUTED, FineSigns.LINE);
        }
    }

    private long size(Give give) {
        if (box == null || !give.kind().equals("volume")) {
            return -1;
        }
        return box.facts().mounts().stream().filter(one -> one.destination().equals(give.at()) && one.isVolume()).findFirst()
                .map(one -> board.yard().size(one.volume())).orElse(-1L);
    }

    // What it is told, what it writes

    private void told(GraphicsContext gc, double right, double y) {
        List<Var> all = its.variables();
        boolean hot = hands != null && hit(-4, y - 12, right + 8, 24, part(Part.VARIABLES, null));
        heading(gc, t("variables"), hot ? Color.WHITE : MapSigns.CYAN, all.isEmpty() ? "" : String.valueOf(all.size()), 0, right, y);
        double at = y + 24;
        List<Var> sorted = new ArrayList<>(all);
        sorted.sort(Comparator.comparing((Var one) -> !board.missing(one)));
        int shown = told();
        for (int i = 0; i < shown; i++) {
            Var one = sorted.get(i);
            boolean on = hands != null && hit(-4, at - 9, right + 8, 18, part(Part.VARIABLES, one));
            boolean missing = board.missing(one);
            boolean secret = !missing && Known.secret(one.name(), one.value());
            String value = missing ? t("no value") : secret ? "••••••" : one.value();
            double name = Math.min(right * 0.58, width(one.name(), FineSigns.SAID));
            write(gc, cut(one.name(), FineSigns.SAID, right * 0.58), 0, at, on ? Color.WHITE : MapSigns.DIM, FineSigns.SAID);
            if (!one.from().isEmpty() && !missing) {
                Glyph.drawThin(gc, Glyph.Kind.KEY, Math.round(name + 7), Math.round(at - 5), 10, FineSigns.VIOLET);
                name += 14;
            }
            writeTo(gc, BenchWords.shown(value, FineSigns.SAID, right - name - 14), right, at, missing ? FineSigns.FAULT : QUIET, FineSigns.SAID);
            at += LINE;
        }
        if (all.size() > shown) {
            write(gc, t("{0} more", all.size() - shown), 0, at, QUIET, FineSigns.SAID);
        } else if (hands != null) {
            boolean on = hit(-4, at - 10, 160, 20, part(Part.VARIABLES, ""));
            FineSigns.plus(gc, 6, at, on ? Color.WHITE : MUTED);
            write(gc, t("add a variable"), 20, at, on ? Color.WHITE : MUTED, FineSigns.SAID);
        }
    }

    /** Its log as the sheets that are kept of it: three of ten megabytes, or one that never ends. */
    private void log(GraphicsContext gc, double x, double w, double y) {
        Log log = board.log(its);
        Log next = board.next(its);
        boolean hot = hands != null && hit(x - 4, y - 12, w - x + 8, 96, part(Part.LOG, null));
        boolean off = log != null && log.off();
        boolean plain = LogPaper.plain(log);
        Double one = LogPaper.most(log);
        int files = LogPaper.files(log);
        long now = box == null ? 0 : board.yard().around().logs().getOrDefault(box.id(), 0L);
        heading(gc, Words.context("container", "log"), hot ? Color.WHITE : MapSigns.CYAN, now > 0 ? BoxWords.size(now) : "", x, w, y);
        double top = y + 18;
        if (off) {
            LogPaper.sheet(gc, x + 1, top, 1, FineSigns.DEAD, 0, false);
            write(gc, t("not kept"), x + 40, top + 18, MUTED, FineSigns.SAID);
            return;
        }
        if (one == null && plain) {
            LogPaper.sheet(gc, x + 1, top, 1, MapSigns.AMBER, now > 0 ? 1 : 0, true);
            write(gc, t("no limit"), x + 40, top + (next == null ? 18 : 11), MapSigns.AMBER, FineSigns.SAID);
            if (next != null) {
                write(gc, cut(t("once made again: {0}", BenchTold.log(next)), FineSigns.SMALLEST, w - x - 40), x + 40, top + 26, QUIET,
                        FineSigns.SMALLEST);
            }
            return;
        }
        if (one == null) {
            LogPaper.sheet(gc, x + 1, top, 1, MapSigns.GREEN, 0, false);
            write(gc, cut(log.driver(), FineSigns.SAID, w - x - 40), x + 40, top + 18, MUTED, FineSigns.SAID);
            return;
        }
        int shown = Math.min(5, files);
        double left = now;
        for (int i = 0; i < shown; i++) {
            LogPaper.sheet(gc, x + 1 + i * 32, top, 1, MapSigns.GREEN, Math.max(0, Math.min(1, left / one)), false);
            left -= one;
        }
        double words = x + 1 + shown * 32 + 8;
        write(gc, cut(t("{0} at most", BoxWords.whole((long) (one * files))), FineSigns.SAID, w - words), words, top + 11, MapSigns.DIM,
                FineSigns.SAID);
        if (files > 1) {
            write(gc, cut(t("{0} files", files), FineSigns.SMALLEST, w - words), words, top + 26, QUIET, FineSigns.SMALLEST);
        }
    }
}
