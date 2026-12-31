package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ConfigImport;
import com.kubo.connection.ConfigImport.Line;
import com.kubo.connection.ConfigImport.State;
import com.kubo.connection.Hops;
import com.kubo.connection.SshConfig;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The servers of an ssh config file as they are reached: straight from this computer, or behind the one they go through. Each is taken or
 * left with a click, and what it needs comes with it.
 */
final class ConfigMap extends ClickMap {

    private static final double TRUNK = 50;
    private static final double TOP = 52;
    /** Where the first server of a row starts, and how much further those behind another one do. */
    private static final double FIRST = 80;
    private static final double DEEPER = 42;
    private static final double NARROWEST = 300;
    private static final double ROW = 42;
    private static final double GAP = 12;
    /** What the picture keeps free on both sides, as the questions under it do. */
    private static final double EDGE = 26;
    private static final double SAYS = 26;
    private static final Color TICK = Color.web("#08080d");

    /** @param line its place in the import, or -1 - its place among the names that are not read */
    private record Cell(int line, double x, double y, double wide) {
    }

    /** What several hang from: down from one place, along to each of these. */
    private record Rail(double x, double from, List<Double> to, double end, boolean here) {
    }

    private record Plan(double w, List<Cell> cells, List<Rail> rails, double out, double tall) {
    }

    private final String me;
    private ConfigImport its;
    private List<String> left = List.of();
    private final Set<Integer> taken = new TreeSet<>();
    private String opener = "";
    private Runnable onChange = () -> { };
    private Plan plan;

    ConfigMap(String me) {
        super(false);
        this.me = me;
    }

    void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    /** @param left the names of the file whose address is not read */
    void show(ConfigImport its, List<String> left) {
        this.its = its;
        this.left = List.copyOf(left);
        plan = null;
        all();
        scrollTo(0);
    }

    /** What signs in to those whose file names nothing. */
    void opener(String name) {
        opener = name;
        paint();
    }

    Set<Integer> taken() {
        return Set.copyOf(taken);
    }

    private void all() {
        taken.clear();
        for (int i = 0; i < its.lines().size(); i++) {
            if (its.lines().get(i).first()) {
                taken.add(i);
            }
        }
        changed();
    }

    private void flip(int line) {
        if (!its.lines().get(line).can()) {
            return;
        }
        if (taken.contains(line)) {
            taken.removeAll(its.without(line));
        } else {
            taken.addAll(its.with(line));
        }
        changed();
    }

    private void changed() {
        paint();
        onChange.run();
    }

    // Where each one is

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private Plan plan(double w) {
        if (plan == null || plan.w() != w) {
            plan = laid(w);
        }
        return plan;
    }

    private Plan laid(double w) {
        List<Cell> cells = new ArrayList<>();
        List<Rail> rails = new ArrayList<>();
        double y = behind(-1, FIRST, TRUNK, 40, TOP, w, cells, rails);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < its.lines().size(); i++) {
            if (out(its.lines().get(i))) {
                out.add(i);
            }
        }
        for (int i = 0; i < left.size(); i++) {
            out.add(-1 - i);
        }
        double from = -1;
        if (!out.isEmpty()) {
            from = y + 14;
            y = grid(out, EDGE, from + 18, w, cells, new ArrayList<>());
        }
        return new Plan(w, List.copyOf(cells), List.copyOf(rails), from, y + SAYS + 6);
    }

    /** Never one that others go through: its place is above them. */
    private boolean out(Line one) {
        return (one.state() == State.CODE || one.state() == State.COMMAND) && its.lines().stream().noneMatch(other -> other.under() >= 0
                && its.lines().get(other.under()) == one);
    }

    /** Those reached from one server, or from here, and below each of them those it leads to. */
    private double behind(int from, double x, double rail, double start, double y, double w, List<Cell> cells, List<Rail> rails) {
        List<Integer> plain = new ArrayList<>();
        List<Integer> ways = new ArrayList<>();
        for (int i = 0; i < its.lines().size(); i++) {
            int line = i;
            Line one = its.lines().get(i);
            if (one.under() == from && !out(one)) {
                (its.lines().stream().anyMatch(other -> other.under() == line) ? ways : plain).add(i);
            }
        }
        List<Double> to = new ArrayList<>();
        double next = grid(plain, x, y, w, cells, to);
        for (int one : ways) {
            next += plain.isEmpty() && one == ways.get(0) ? 0 : GAP;
            cells.add(new Cell(one, x, next + ROW / 2, w - x - EDGE + 6));
            to.add(next + ROW / 2);
            next = behind(one, x + DEEPER, x + 34, next + ROW / 2 + 11, next + ROW, w, cells, rails);
        }
        rails.add(new Rail(rail, start, List.copyOf(to), x - 4, from < 0));
        return next;
    }

    private double grid(List<Integer> all, double x, double y, double w, List<Cell> cells, List<Double> to) {
        int across = Math.max(1, Math.min(all.size() > 8 ? 3 : 2, (int) ((w - x - EDGE) / NARROWEST)));
        double wide = Math.floor((w - x - EDGE + 20) / across);
        for (int i = 0; i < all.size(); i++) {
            double middle = y + (i / across) * ROW + ROW / 2;
            cells.add(new Cell(all.get(i), x + i % across * wide, middle, wide - 14));
            if (i % across == 0) {
                to.add(middle);
            }
        }
        return y + (all.size() + across - 1) / across * ROW;
    }

    double whole(double w) {
        return plan(w).tall();
    }

    @Override
    protected double content(double width) {
        return its == null ? 0 : whole(width);
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (its == null) {
            return;
        }
        Plan plan = plan(w);
        double up = -Math.round(offset());
        for (Rail rail : plan.rails()) {
            Color colour = MapSigns.faded(rail.here() ? MapSigns.CYAN : MapSigns.GREEN, rail.here() ? 0.4 : 0.5);
            for (int i = 0; i < rail.to().size(); i++) {
                // One line down, however many hang from it.
                double from = i == 0 ? rail.from() : rail.to().get(i - 1) - FineSigns.ROUND;
                FineSigns.hook(gc, rail.x(), up + from, up + rail.to().get(i), rail.end(), colour, 1.3);
            }
        }
        MapSigns.laptop(gc, TRUNK, up + 24, 48, false, false);
        write(gc, me, FIRST + 6, up + 22, Color.WHITE, FineSigns.WHO);
        head(gc, w, up + 22);
        if (plan.out() >= 0) {
            double x = EDGE + write(gc, t("not imported"), EDGE, up + plan.out(), QUIET, FineSigns.SAID) + 10;
            line(gc, x, up + plan.out(), w - EDGE, up + plan.out(), RULE);
        }
        double end = h - SAYS;
        Cell over = null;
        for (Cell cell : plan.cells()) {
            double y = up + cell.y();
            if (y + ROW > 0 && y - ROW < h) {
                boolean inside = y - ROW / 2 < end && over(cell.x() - 4, y - ROW / 2 + 1, cell.wide() + 6, Math.min(ROW - 2, end - y + ROW / 2));
                over = inside ? cell : over;
                if (cell.line() < 0) {
                    unread(gc, left.get(-1 - cell.line()), cell, y);
                } else {
                    server(gc, cell, y, inside);
                }
            }
        }
        gc.setFill(WELL);
        gc.fillRect(0, end, w, SAYS);
        line(gc, 0, end, w, end, RULE);
        double y = end + SAYS / 2 + 1;
        if (over != null && over.line() >= 0) {
            write(gc, fit(said(its.lines().get(over.line())), FineSigns.SAID, w - 2 * EDGE), EDGE, y, MapSigns.DIM, FineSigns.SAID);
        } else {
            sums(gc, y);
        }
    }

    /** What the whole of them comes to, while none is looked at. */
    private void sums(Brush gc, double y) {
        double x = EDGE;
        x = sum(gc, count(State.NEW), t("1 new"), t("{0} new", count(State.NEW)), x, y, MapSigns.CYAN);
        long changed = count(State.MOVED) + count(State.OTHERWISE);
        x = sum(gc, changed, t("1 differs"), t("{0} differ", changed), x, y, MapSigns.AMBER);
        x = sum(gc, count(State.THERE), t("1 already there"), t("{0} already there", count(State.THERE)), x, y, MUTED);
        long gone = its.lines().stream().filter(one -> one.can() && one.was() == null && gone(one.host())).count();
        sum(gc, gone, t("1 key file not there"), t("{0} key files not there", gone), x, y, FineSigns.FAULT);
    }

    private long count(State state) {
        return its.lines().stream().filter(one -> one.state() == state).count();
    }

    private static double sum(Brush gc, long many, String one, String several, double x, double y, Color colour) {
        return many == 0 ? x : x + write(gc, many == 1 ? one : several, x, y, colour, FineSigns.SAID) + 22;
    }

    /** True when it names a private key that is not there. */
    private static boolean gone(SshConfig.Host host) {
        return !host.identityFile().isEmpty() && !host.opensWithFile() && host.byAgent() == null;
    }

    private void head(Brush gc, double w, double y) {
        long can = its.lines().stream().filter(Line::can).count();
        if (can < 2) {
            return;
        }
        String none = t("none");
        String all = t("all");
        double x = w - EDGE - width(none, FineSigns.SAID);
        verb(gc, none, x, y, MapSigns.CYAN, () -> {
            taken.clear();
            changed();
        });
        verb(gc, all, x - 18 - width(all, FineSigns.SAID), y, MapSigns.CYAN, this::all);
    }

    private void server(Brush gc, Cell cell, double y, boolean hot) {
        Line one = its.lines().get(cell.line());
        SshConfig.Host host = one.host();
        boolean can = one.can();
        boolean on = taken.contains(cell.line());
        if (can) {
            hit(cell.x() - 4, y - ROW / 2 + 1, cell.wide() + 6, ROW - 2, () -> flip(cell.line()));
        }
        if (hot && can) {
            gc.setFill(HOVER);
            gc.fillRoundRect(cell.x() - 4, y - ROW / 2 + 1, cell.wide() + 6, ROW - 2, 6, 6);
        }
        double x = cell.x() + 2;
        if (can) {
            double top = Math.round(y) - 7;
            FineSigns.box(gc, x, top, 14, 14, MapSigns.CYAN, on ? 0.95 : 0, on ? MapSigns.CYAN : hot ? MapSigns.DIM : MUTED, 1.2);
            if (on) {
                Glyph.drawThin(gc, Glyph.Kind.CHECK, x + 1.5, top + 1.5, 11, TICK);
            }
        } else if (one.state() == State.THERE) {
            Glyph.drawThin(gc, Glyph.Kind.CHECK, x + 1, Math.round(y) - 6, 12, MUTED);
        }
        Color rack = on ? MapSigns.CYAN : one.state() == State.THERE ? MapSigns.GREEN : MUTED;
        MapSigns.rack(gc, x + 24, y, 24, 20, rack, hot && can, !on && one.state() != State.THERE);
        x += 58;
        double end = cell.x() + cell.wide() - 6;

        String state = state(one);
        double right = state.isEmpty() ? 0 : Math.min(width(state, FineSigns.SAID), (end - x) * 0.6);
        String name = host.alias().isEmpty() ? host.hostName() : host.alias();
        double room = end - x - (right == 0 ? 0 : right + 12);
        double wide = write(gc, cut(name, FineSigns.STRONG, room), x, y - 8, hot && can ? Color.WHITE : can ? TEXT : MUTED, FineSigns.STRONG);
        if (!state.isEmpty()) {
            writeTo(gc, cut(state, FineSigns.SAID, right + 1), end, y - 8, one.state() == State.MOVED || one.state() == State.OTHERWISE
                    ? MapSigns.AMBER : QUIET, FineSigns.SAID);
        }
        String also = String.join(" ", one.also());
        if (!also.isEmpty() && room - wide > 40) {
            write(gc, fit(also, FineSigns.SAID, room - wide - 10), x + wide + 10, y - 8, QUIET, FineSigns.SAID);
        }

        double key = one.was() != null || !can ? 0 : key(gc, one, end, y + 9, (end - x) * 0.45);
        String address = one.state() == State.MOVED ? Hops.address(one.was().target()) + "  \u203a  " + Hops.address(host.target())
                : Hops.address(host.target());
        write(gc, fit(address, FineSigns.SMALLEST, end - x - key), x, y + 9, one.state() == State.MOVED ? MapSigns.AMBER : QUIET,
                FineSigns.SMALLEST);
    }

    /** What signs in there. */
    private double key(Brush gc, Line one, double end, double y, double most) {
        SshConfig.Host host = one.host();
        boolean file = host.opensWithFile();
        String agent = file ? null : host.byAgent();
        boolean gone = gone(host);
        String name = one.open() ? opener : agent != null ? t("key agent") : file(host.identityFile());
        boolean key = !one.open() || !opener.equals(t("password"));
        Color colour = gone ? FineSigns.FAULT : one.open() ? MapSigns.MUTED : FineSigns.VIOLET;
        double wide = writeTo(gc, fit(name, FineSigns.SMALLEST, most), end, y, colour, FineSigns.SMALLEST);
        Glyph.drawThin(gc, key ? Glyph.Kind.KEY : Glyph.Kind.LOCK, Math.round(end - wide - 16), Math.round(y - 6), 11, colour);
        return wide + 28;
    }

    private static String state(Line one) {
        return switch (one.state()) {
            case NEW -> one.host().skipped().isEmpty() ? "" : "Match " + one.host().skipped().split(" ")[0];
            case MOVED -> t("new address");
            case OTHERWISE -> one.was().title().equals(one.host().alias()) ? one.host().jump().isEmpty() ? t("now straight")
                    : t("now through another one")
                    : t("saved as {0}", one.was().title());
            case THERE -> t("already there");
            case CODE -> "git";
            case COMMAND -> "ProxyCommand";
        };
    }

    private void unread(Brush gc, String name, Cell cell, double y) {
        double x = cell.x() + 60;
        double end = cell.x() + cell.wide() - 6;
        MapSigns.rack(gc, cell.x() + 26, y, 24, 20, MUTED, false, true);
        write(gc, cut(name, FineSigns.STRONG, end - x), x, y - 8, MUTED, FineSigns.STRONG);
        write(gc, t("address not read"), x, y + 9, QUIET, FineSigns.SMALLEST);
    }

    /** The one under the pointer, in full. */
    private static String said(Line one) {
        SshConfig.Host host = one.host();
        List<String> all = new ArrayList<>();
        if (!host.alias().isEmpty()) {
            all.add(host.alias());
        }
        all.add(Hops.address(host.target()));
        if (!host.jump().isEmpty()) {
            all.add(t("through {0}", host.jump().replace(",", " \u203a ")));
        }
        if (!host.identityFile().isEmpty()) {
            all.add(KeysSheet.home(host.identityFile()) + (gone(host) ? " (" + t("file not there") + ")" : ""));
        }
        if (!host.skipped().isEmpty()) {
            all.add(t("not run: {0}", "Match " + host.skipped()));
        }
        return String.join("  \u00b7  ", all);
    }

    static String file(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return path.substring(slash + 1);
    }

    /** Only for the previews. */
    void flipForPreview(String alias) {
        for (int i = 0; i < its.lines().size(); i++) {
            if (its.lines().get(i).host().alias().equals(alias)) {
                flip(i);
            }
        }
    }
}
