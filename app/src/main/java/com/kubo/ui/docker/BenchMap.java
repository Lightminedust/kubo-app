package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.EnvText;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.BenchHands.Part;
import com.kubo.ui.docker.BenchPlan.Cable;
import com.kubo.ui.docker.BenchPlan.Card;
import com.kubo.ui.docker.BenchPlan.Entry;
import com.kubo.ui.docker.BenchPlan.Size;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.drawn.DrawnMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/**
 * A stack drawn from its files: its containers big enough to be read, by which port one comes in, who calls whom, what each one keeps and
 * the networks they are plugged into. What is new, changed or taken out since is seen on it.
 */
final class BenchMap extends DrawnMap {

    private Board board;
    private BenchHands hands;
    private BenchPlan plan;
    private Board planned;
    private double planTall;
    private final Map<Cable, Strand> strands = new HashMap<>();
    /** The network or the container under the pointer: what has nothing to do with it goes dim. */
    private String network = "";
    private String lit = "";
    private String chosen = "";

    void setHands(BenchHands hands) {
        this.hands = hands;
    }

    void show(Board board, String chosen) {
        this.board = board;
        this.chosen = chosen;
        paint();
    }

    private BenchPlan plan(double w) {
        double h = getHeight();
        if (plan == null || planned != board || plan.w != w || planTall != h) {
            plan = BenchPlan.of(board, w, h, WALL);
            planned = board;
            planTall = h;
            strands.clear();
            plan.cables.forEach(cable -> strands.put(cable, strand(cable.points())));
        }
        return plan;
    }

    private static Strand strand(double[] p) {
        return p.length == 4 && p[1] == p[3] ? Strand.line(p[0], p[1], p[2], p[3]) : Strand.bent(FineSigns.ROUND, p);
    }

    @Override
    protected double content(double width) {
        return board == null || width <= 0 ? 0 : plan(width).tall;
    }

    private Runnable can(Runnable act) {
        return hands == null ? null : act;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (board == null || w < 300) {
            return;
        }
        BenchPlan its = plan(w);
        double up = -Math.round(offset());
        String net = network;
        String on = lit;
        network = "";
        lit = "";
        trunks(gc, its, up, net, on);
        head(gc, w, up, t);
        wall(gc, w, up + WALL);
        for (Cable cable : its.cables) {
            cable(gc, cable, up, t, net, on);
        }
        for (Card card : its.cards) {
            if (card.y + up < h + 60 && card.y + up > -260) {
                gc.setGlobalAlpha(alpha(card, net, on));
                card(gc, card, up);
            }
        }
        gc.setGlobalAlpha(1);
        if (its.free != null) {
            ghost(gc, its.free[0], Math.round(its.free[1] + up), its.free[2], Math.min(BenchPlan.GHOST, its.size.tall), t("add a program"), t("add"),
                    hands == null ? null : hands::add);
        }
        if (!network.equals(net) || !lit.equals(on)) {
            javafx.application.Platform.runLater(this::paint);
        }
    }

    private double alpha(Card card, String net, String on) {
        if (!net.isEmpty()) {
            return card.service.networks().contains(net) ? 1 : DIM;
        }
        String name = card.service.name();
        return on.isEmpty() || on.equals(name) || board.links().stream().anyMatch(link -> link.from().equals(on) && link.to().equals(name)
                || link.to().equals(on) && link.from().equals(name)) ? 1 : DIM;
    }

    // Where one comes from

    private boolean outside() {
        return board.file().services().stream().flatMap(one -> one.ports().stream()).anyMatch(port -> !port.here());
    }

    private boolean inside() {
        return board.file().services().stream().flatMap(one -> one.ports().stream()).anyMatch(ComposeFile.Port::here);
    }

    private void trunks(GraphicsContext gc, BenchPlan its, double up, String net, String on) {
        for (int pass = 0; pass < 2; pass++) {
            for (Card card : its.cards) {
                boolean full = alpha(card, net, on) == 1;
                if (full != (pass == 1)) {
                    continue;
                }
                gc.setGlobalAlpha(full ? 1 : DIM);
                for (Entry entry : card.entries) {
                    if (entry.port != null) {
                        way(gc, entry, up);
                    }
                }
            }
        }
        gc.setGlobalAlpha(1);
    }

    private static Color colour(Entry entry) {
        return entry.port == null ? MapSigns.GREEN : entry.port.here() ? MapSigns.GREEN : MapSigns.AMBER;
    }

    private void way(GraphicsContext gc, Entry entry, double up) {
        double[] p = entry.way;
        double from = up + WALL + (entry.port.here() ? 3 : 1);
        Color colour = colour(entry);
        double[] points = new double[p.length + 2];
        points[0] = p[0];
        points[1] = from;
        for (int i = 0; i < p.length; i += 2) {
            points[i + 2] = p[i];
            points[i + 3] = p[i + 1] + up;
        }
        gc.save();
        FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, points), MapSigns.faded(colour, 0.85), 1.4);
        gc.restore();
    }

    private void head(GraphicsContext gc, double w, double up, double t) {
        world(gc, up, t, (int) board.file().services().stream().flatMap(one -> one.ports().stream()).filter(port -> !port.here()).count());
        nets(gc, w, up + 15);
        variables(gc, w, up + 41);
        List<Flaw> all = board.flaws();
        // What has to do with nobody in particular is said nowhere else.
        String first = all.isEmpty() || !all.get(0).services().isEmpty() ? "" : BenchWords.said(all.get(0));
        faults(gc, w, up + 67, (int) all.stream().filter(Flaw::grave).count(), all.size(), first, hands == null ? null : () ->
                hands.stack(Part.FLAWS, null));
    }

    private void nets(GraphicsContext gc, double w, double y) {
        List<ComposeFile.Net> all = board.networks();
        write(gc, t("networks"), RIGHT, y, QUIET, FineSigns.SAID);
        double x = SAID;
        for (ComposeFile.Net one : all) {
            String name = cut(BenchWords.net(one.name()), FineSigns.LINE, 150);
            double wide = width(name, FineSigns.LINE) + 30;
            if (x + wide > w - 26) {
                break;
            }
            Color colour = BenchWords.net(board, one.name());
            boolean hot = hands != null && hit(x - 4, y - 12, wide, 24, () -> hands.stack(Part.NETS, one.name()));
            if (hot) {
                network = one.name();
            }
            Crate.plug(gc, x + 6, y + 1, colour, true);
            write(gc, name, x + 18, y, hot ? Color.WHITE : TEXT, FineSigns.LINE);
            if (one.closed()) {
                line(gc, x + 18, y + 9, x + wide - 12, y + 9, colour);
            }
            x += wide + 6;
        }
        if (hands != null) {
            boolean hot = hit(x - 4, y - 12, 22, 24, () -> hands.stack(Part.NETS, ""));
            FineSigns.plus(gc, x + 7, y, hot ? Color.WHITE : MUTED);
        }
    }

    /** Each variable of its .env is a rib: those that are asked for and have no value are red. */
    private void variables(GraphicsContext gc, double w, double y) {
        List<EnvText.Entry> its = board.draft().env() == null ? List.of() : EnvText.of(board.draft().env()).entries();
        List<ComposeFile.Use> missing = board.draft().missing();
        write(gc, ".env", RIGHT, y, QUIET, FineSigns.SAID);
        double x = SAID;
        boolean hot = hands != null && hit(RIGHT - 4, y - 12, w - RIGHT, 24, () -> hands.stack(Part.ENV, null));
        int ribs = Math.min(40, its.size());
        for (int i = 0; i < ribs; i++) {
            gc.setFill(MapSigns.faded(FineSigns.VIOLET, hot ? 1 : 0.8));
            gc.fillRect(x + i * 6, y - 6, 3.4, 12);
        }
        x += ribs * 6;
        for (int i = 0; i < Math.min(12, missing.size()); i++, x += 6) {
            gc.setStroke(FineSigns.FAULT);
            gc.setLineWidth(1);
            gc.strokeRect(x + 0.5, y - 5.5, 3, 11);
        }
        x += ribs + missing.size() > 0 ? 10 : 0;
        String said = board.draft().shut() ? t("closed to this account") : board.draft().env() == null && missing.isEmpty() ? t("none")
                : its.size() == 1 ? t("1 variable") : t("{0} variables", its.size());
        x += write(gc, said, x, y, hot ? TEXT : MUTED, FineSigns.SAID) + 12;
        if (!missing.isEmpty()) {
            write(gc, cut(t("{0} without a value", missing.size()), FineSigns.SAID, w - x), x, y, FineSigns.FAULT, FineSigns.SAID);
        }
    }

    /** What only this server reaches starts at its own wall. */
    private void wall(GraphicsContext gc, double w, double y) {
        int many = board.file().services().size();
        String file = board.draft().paths().get(0);
        wall(gc, w, y, board.name(), many == 1 ? t("1 program") : t("{0} programs", many), file.substring(file.lastIndexOf('/') + 1),
                hands == null ? null : hands::text, outside(), inside() ? BenchPlan.HERE : 0);
    }

    // Who calls whom

    private boolean live(Cable cable) {
        Box from = board.box(cable.from().service.name());
        Box to = board.box(cable.to().card.service.name());
        return from != null && to != null && board.yard().talks().of(from.name()).stream()
                .anyMatch(one -> one.to().equals(to.name()) && one.open() > 0);
    }

    private void cable(GraphicsContext gc, Cable cable, double up, double t, String net, String on) {
        String from = cable.from().service.name();
        String to = cable.to().card.service.name();
        boolean full = net.isEmpty() ? on.isEmpty() || on.equals(from) || on.equals(to) : cable.link().network().equals(net);
        double[] p = cable.points();
        double x = p[p.length - 2];
        double y = p[p.length - 1];
        Strand strand = strands.get(cable);
        gc.save();
        gc.translate(0, up);
        gc.setGlobalAlpha(full ? 1 : DIM);
        if (!cable.link().calls()) {
            FineSigns.dashed(gc, strand, MapSigns.faded(MUTED, 0.8), 1.1);
            MapSigns.arrow(gc, x + 5, y, 1, MUTED);
        } else if (cable.link().network().isEmpty()) {
            FineSigns.dashed(gc, strand, FineSigns.FAULT, 1.4);
            BoxSigns.cross(gc, x, y, 4, FineSigns.FAULT);
        } else {
            FineSigns.cable(gc, strand, MapSigns.GREEN, 1.5);
            MapSigns.arrow(gc, x + 5, y, 1, MapSigns.GREEN);
            if (full && live(cable)) {
                light(gc, strand, MapSigns.GREEN, 1, t, Math.abs(p[1] * 0.013 + y * 0.007) % 1);
            }
        }
        FineSigns.dot(gc, p[0] - 1, p[1], cable.link().calls() ? FineSigns.START : MUTED, 2.6);
        gc.restore();
    }

    // The containers

    private Crate.Look look(Card card) {
        String name = card.service.name();
        Box box = board.box(name);
        return card.gone ? Crate.Look.GONE : board.added().contains(name) ? Crate.Look.NEW : board.changed().contains(name) ? Crate.Look.CHANGED
                : box != null && !box.runs() && !box.broken() ? Crate.Look.OFF : Crate.Look.PLAIN;
    }

    private void card(GraphicsContext gc, Card card, double up) {
        Service its = card.service;
        String name = its.name();
        double x = card.x;
        double y = Math.round(card.y + up);
        double tall = card.size.tall;
        Box box = board.box(name);
        Crate.Look look = look(card);
        boolean hot = hands != null && !card.gone && hit(x - 2, y - 2, card.wide + 5, tall + 5, () -> hands.open(name, null, null));
        if (hot) {
            lit = name;
        }
        Color colour = box == null ? MapSigns.HOUSE : BoxWords.colour(box);
        Crate.draw(gc, x, y, card.wide, tall, colour, look, hot || name.equals(chosen));
        for (int i = (int) Math.min(its.networks().size(), (card.wide - Crate.DOOR - 20) / 16) - 1; i >= 0 && !card.gone; i--) {
            String one = its.networks().get(i);
            Crate.plug(gc, x + card.wide - Crate.DOOR - 14 - i * 16, y + 0.5, BenchWords.net(board, one), true);
        }
        double left = x + 10;
        double room = card.wide - Crate.DOOR - 15;
        double line = name(gc, card, left, y, room);
        if (card.size != Size.TINY) {
            image(gc, card, left, line, room);
        }
        if (card.size.compareTo(Size.PLAIN) < 0) {
            third(gc, card, left, line + 17, room, box, look);
        }
        if (card.size == Size.FULL) {
            more(gc, card, left, line + 34, room, box);
        }
        if (!card.gone) {
            for (Entry entry : card.entries) {
                entry(gc, entry, up);
            }
        }
        keeps(gc, card, up);
    }

    /** Its name, in smaller letters or on two lines when it is long. Gives back where the next line goes. */
    private double name(GraphicsContext gc, Card card, double x, double y, double room) {
        String name = card.service.name();
        boolean tiny = card.size == Size.TINY;
        boolean small = card.size.tall == Size.SMALL.tall;
        boolean sign = card.flaw != null && !card.told();
        double its = room - (sign ? 14 : 0);
        Font font = width(name, FineSigns.WHO) <= its ? FineSigns.WHO : tiny && width(name, FineSigns.STRONG) > its ? FineSigns.TIGHT
                : FineSigns.STRONG;
        List<String> lines = wrapped(name, font, its, 2);
        boolean two = lines.size() == 2;
        double pitch = tiny ? 10.5 : 13;
        double at = y + (tiny ? two ? 8 : 13 : small ? two ? 12 : 16 : two ? 15 : 18);
        double end = x;
        for (String line : lines) {
            end = Math.max(end, x + write(gc, line, x, at, card.gone ? QUIET : TEXT, font));
            at += pitch;
        }
        if (sign) {
            sign(gc, end + 11, two ? at - pitch * 1.5 : at - pitch, BenchWords.ink(card.flaw));
        }
        return at + (two ? small ? 1 : 2 : small ? 3 : 4);
    }

    /** What it is made from. What does not fit is left out: the kind of its version first, then its version. */
    private void image(GraphicsContext gc, Card card, double x, double y, double room) {
        String newer = board.newer().get(card.service.name());
        double its = room - (newer == null ? 0 : 14);
        String image = BenchWords.image(card.service);
        double end = x;
        if (card.service.image().isEmpty() && !card.service.build().isEmpty() && width(image, FineSigns.SAID) > its) {
            FineSigns.folder(gc, x, y, MUTED);
            end += 19 + write(gc, DockerMap.tail(card.service.build(), FineSigns.SAID, its - 19), x + 19, y, MUTED, FineSigns.SAID);
        } else {
            Font font = width(image, FineSigns.SAID) <= its ? FineSigns.SAID : FineSigns.SMALLEST;
            // The end of a long name says more than its start.
            while (width(image, font) > its && image.matches("…?[^-_]+[-_].+")) {
                image = "…" + image.replaceFirst("^…?[^-_]+[-_]", "");
            }
            end += write(gc, cut(image, font, its), x, y, MUTED, font);
            String version = BenchWords.version(card.service);
            double left = x + its - end - 8;
            String said = width(version, FineSigns.SAID) <= left ? version : version.replaceFirst("(?<=.)-.*", "");
            if (!said.isEmpty() && width(said, FineSigns.SAID) <= left) {
                end += 8 + write(gc, said, end + 8, y, card.gone ? QUIET : MapSigns.DIM, FineSigns.SAID);
            }
        }
        if (newer != null) {
            BoxSigns.newer(gc, end + 9, y, FineSigns.VIOLET);
        }
    }

    /** What it takes and may take, or how it is when it does not run. */
    private void third(GraphicsContext gc, Card card, double x, double y, double room, Box box, Crate.Look look) {
        if (card.gone) {
            write(gc, t("taken out"), x, y, FineSigns.FAULT, FineSigns.SAID);
            return;
        }
        if (look == Crate.Look.NEW) {
            write(gc, t("new"), x, y, Crate.NEW, FineSigns.SAID);
            return;
        }
        long limit = card.service.memory();
        if (box == null || !box.container().state().isRunning() || box.memory() <= 0) {
            String said = box == null ? limit > 0 ? t("{0} at most", BoxWords.whole(limit)) : "" : BoxWords.state(board.yard(), box);
            write(gc, cut(said, FineSigns.SAID, room), x, y, box != null && box.broken() ? FineSigns.FAULT : QUIET, FineSigns.SAID);
            return;
        }
        String said = limit > 0 ? BoxRoute.of(box.memory(), limit) : BoxWords.size(box.memory());
        double words = width(said, FineSigns.SMALLEST);
        double wide = Math.max(36, Math.min(96, room - words - 8));
        long whole = limit > 0 ? limit : board.yard().machine().memory();
        double share = whole <= 0 ? 0 : (double) box.memory() / whole;
        Crate.ribs(gc, x, y - 4, wide, 8, share > 0.9 && limit > 0 ? FineSigns.FAULT : MapSigns.GREEN, share, limit > 0 ? 1 : 0);
        write(gc, cut(said, FineSigns.SMALLEST, room - wide - 6), x + wide + 6, y, MUTED, FineSigns.SMALLEST);
    }

    /** What there is room to say when they are few: its cores, and what its file sets. */
    private void more(GraphicsContext gc, Card card, double x, double y, double room, Box box) {
        Service its = card.service;
        double cores = box == null ? -1 : box.cores();
        double line = y;
        if (cores >= 0) {
            String said = BoxWords.cores(cores) + (cores < 0.995 ? "" : " " + t("cores"));
            double most = its.cores() > 0 ? its.cores() : Math.max(1, board.yard().machine().cores());
            double wide = Math.max(36, Math.min(96, room - width(said, FineSigns.SMALLEST) - 8));
            Crate.ribs(gc, x, y - 4, wide, 8, MapSigns.GREEN, cores / most, its.cores() > 0 ? 1 : 0);
            write(gc, said, x + wide + 6, y, MUTED, FineSigns.SMALLEST);
            line += 18;
        }
        String said = its.variables().isEmpty() ? "" : its.variables().size() == 1 ? t("1 variable") : t("{0} variables", its.variables().size());
        write(gc, cut(said, FineSigns.SAID, room), x, line, QUIET, FineSigns.SAID);
    }

    private void entry(GraphicsContext gc, Entry entry, double up) {
        double x = entry.x();
        double y = Math.round(entry.y + up);
        Color colour = colour(entry);
        if (entry.nameless()) {
            return;
        }
        double tall = 17;
        String words = entry.port == null ? String.valueOf(entry.number) : entry.port.port() == 0 ? "?" : String.valueOf(entry.port.port());
        boolean hot = hands != null && hit(x - 2, y - 10, BenchPlan.PLATE + 2, 20, () ->
                hands.open(entry.card.service.name(), Part.PORTS, entry.port));
        gc.setFill(WELL);
        gc.fillRect(x, y - tall / 2, BenchPlan.PLATE, tall);
        if (entry.port != null) {
            gc.setFill(MapSigns.faded(colour, hot ? 0.4 : 0.15));
            gc.fillRect(x, y - tall / 2, BenchPlan.PLATE, tall);
        }
        gc.setStroke(MapSigns.faded(colour, entry.port == null ? 0.45 : 1));
        gc.setLineWidth(1.1);
        gc.strokeRect(x + 0.5, y - tall / 2 + 0.5, BenchPlan.PLATE - 1, tall - 1);
        write(gc, words, x + (BenchPlan.PLATE - width(words, FineSigns.SAID)) / 2, y, hot ? Color.WHITE : colour, FineSigns.SAID);
    }

    private void keeps(GraphicsContext gc, Card card, double up) {
        double y = card.y + up + card.size.tall;
        if (card.size.lines == 0) {
            signs(gc, card, y);
            return;
        }
        double at = y + 6 + BenchPlan.KEPT / 2;
        double x = card.x + 8;
        double end = card.x + card.wide;
        String name = card.service.name();
        int shown = card.shown();
        for (int i = shown - 1; i >= 0; i--) {
            FineSigns.hook(gc, x, y + 2, at + i * BenchPlan.KEPT, x + 9, MapSigns.faded(FineSigns.VIOLET, 0.8), 1.2);
        }
        for (int i = 0; i < shown; i++) {
            Give give = card.keeps.get(i);
            boolean hot = hands != null && !card.gone && hit(x + 6, at - 10, card.wide - 12, 20, () -> hands.open(name, Part.DATA, give));
            double room = end - x - 28;
            if (i == shown - 1 && card.keeps.size() > shown) {
                room -= 8 + writeTo(gc, "+" + (card.keeps.size() - shown), end, at, MUTED, FineSigns.SAID);
            }
            kept(gc, give, x + 11, at, 13);
            // Its name whole, and where it is found inside when there is room left for it.
            String source = BenchWords.source(give);
            if (width(source, FineSigns.SMALLEST) > room && source.startsWith(name) && source.length() > name.length() + 2) {
                // Many are called after who has them, which is right over it.
                source = "…" + source.substring(name.length());
            }
            Font font = width(source, FineSigns.SAID) <= room ? FineSigns.SAID : FineSigns.SMALLEST;
            String said = give.kind().equals("volume") ? cut(source, font, room) : DockerMap.tail(source, font, room);
            double wide = write(gc, said, x + 30, at, hot ? Color.WHITE : MapSigns.DIM, font) + 7;
            write(gc, place(give.at(), room - wide), x + 30 + wide, at, QUIET, FineSigns.SMALLEST);
            at += BenchPlan.KEPT;
        }
        x = card.x + 8;
        if (card.told()) {
            boolean hot = hands != null && hit(card.x, at - 10, card.wide, 6 + card.said.size() * BenchPlan.SAID, () ->
                    hands.open(name, Part.FLAWS, card.flaw));
            Color colour = BenchWords.ink(card.flaw);
            sign(gc, x, at, colour);
            for (String line : card.said) {
                write(gc, line, x + 12, at, hot ? Color.WHITE : colour, FineSigns.SAID);
                at += BenchPlan.SAID;
            }
        }
    }

    /** What one of many keeps: a sign each on its lower wall. */
    private void signs(GraphicsContext gc, Card card, double y) {
        String name = card.service.name();
        boolean tiny = card.size == Size.TINY;
        int most = (int) ((card.wide - 34) / 19);
        double x = card.x + 9;
        for (int i = 0; i < Math.min(most, card.keeps.size()); i++, x += 19) {
            Give give = card.keeps.get(i);
            boolean hot = hands != null && !card.gone && hit(x - 2, y - 6, 18, 17, () -> hands.open(name, Part.DATA, give));
            gc.setFill(hot ? Crate.OFF : WELL);
            gc.fillRect(x - 2, y - 2, tiny ? 14 : 17, 5);
            kept(gc, give, x, y + (tiny ? 1 : 4), tiny ? 10 : 13);
        }
        if (card.keeps.size() > most) {
            write(gc, "+" + (card.keeps.size() - most), x, y + 7, MUTED, FineSigns.SMALLEST);
        }
    }

    private static void kept(GraphicsContext gc, Give give, double x, double y, double size) {
        boolean socket = give.source().endsWith("/docker.sock");
        Color colour = give.nameless() || socket ? MapSigns.AMBER : FineSigns.VIOLET;
        if (give.kind().equals("volume")) {
            BoxSigns.disc(gc, x, y, size, size, colour, false);
        } else {
            Glyph.drawThin(gc, Glyph.Kind.FOLDER, Math.round(x), Math.round(y - size / 2 - 0.5), size + 1, colour);
        }
    }

    /** The end of a path, as many of its folders as there is room for; nothing when not even its last name fits. */
    static String place(String path, double room) {
        String its = path;
        while (width(its, FineSigns.SMALLEST) > room) {
            int next = its.indexOf('/', its.startsWith("…/") ? 2 : 1);
            if (next < 0) {
                return "";
            }
            its = "…" + its.substring(next);
        }
        return its;
    }
}
