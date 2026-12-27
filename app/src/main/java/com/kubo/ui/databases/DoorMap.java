package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.sql.SqlWords;
import com.kubo.ui.docker.BoxSigns;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Who comes to a server of databases, by which port, and which databases it has: what stands over all that is in the one that is open. */
public abstract class DoorMap extends ClickMap {

    /** What a click on them does. */
    public interface Doors {
        void caller(Caller caller);

        void port();

        void base(String name);

        void create();
    }

    /** @param system one the server has for itself */
    public record Base(String name, long bytes, boolean system) {
    }

    /**
     * @param flaws what is wrong with the way in
     * @param used  how many are connected, of {@code most}; 0 for what is not known
     * @param base  the one that is open, empty for none
     */
    public record In(Held held, List<Flaw> flaws, int used, int most, String base, List<Base> bases) {
    }

    private static final double PEOPLE = 14;
    private static final double BUS = 34;
    private static final double PORT = 60;
    private static final double BASES = 112;
    private static final double BASE = 44;

    private In in;
    private Doors doing;
    /** Every database is shown, on as many lines as it takes. */
    private boolean every;

    protected DoorMap() {
        super(true);
    }

    protected final void doors(Doors doing) {
        this.doing = doing;
    }

    protected final void in(In in) {
        this.in = in;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    /** How tall all of it is. */
    protected final double over(double w) {
        return BASES + lines(w).size() * BASE + 4;
    }

    protected final void over(GraphicsContext gc, double w, double up) {
        people(gc, w, up);
        drawn(gc, w, up);
    }

    // Who comes in

    private void people(GraphicsContext gc, double w, double up) {
        Store store = in.held().store();
        Flaw open = in.flaws().stream().filter(one -> one.kind() == Flaw.Kind.OPEN || one.kind() == Flaw.Kind.KNOCKED).findFirst().orElse(null);
        Store.Door wide = store.wide();
        String port = String.valueOf(wide != null ? wide.port() : store.port());
        Color ink = open != null ? DataWords.ink(open) : MapSigns.GREEN;
        double chip = FineSigns.chip(port);
        double plug = 40;
        double centre = plug + chip / 2;
        List<Caller> callers = in.held().callers();
        double x = plug + chip + 34;
        double bus = up + BUS;
        double y = up + PEOPLE;
        double last = centre;
        if (open != null) {
            FineSigns.sign(gc, centre - 15, y, 30, 20, Glyph.Kind.GLOBE, ink, true);
        }
        if (callers.isEmpty() && open == null) {
            write(gc, t("nobody connected"), x, y, QUIET, FineSigns.LINE);
        }
        for (int i = 0; i < callers.size(); i++) {
            Caller one = callers.get(i);
            String name = DataWords.who(one);
            String count = String.valueOf(one.count());
            double its = 38 + width(name, FineSigns.LINE) + 7 + width(count, FineSigns.LINE);
            String rest = t("{0} more", callers.size() - i);
            if (x + its > w - (i < callers.size() - 1 ? width(rest, FineSigns.LINE) + 24 : 0)) {
                write(gc, rest, x, y, MUTED, FineSigns.LINE);
                break;
            }
            Color colour = one.who() == Who.CONTAINER ? MapSigns.AMBER : one.who() == Who.AWAY ? MapSigns.MAGENTA : MapSigns.CYAN;
            boolean hot = doing != null && hit(x - 4, y - 12, its + 8, 24, () -> doing.caller(one));
            if (one.who() == Who.CONTAINER) {
                BoxSigns.small(gc, x, y, colour, 0.5, hot ? BoxSigns.Look.LIT : BoxSigns.Look.PLAIN);
            } else {
                FineSigns.sign(gc, x, y, 30, 20, one.who() == Who.AWAY ? Glyph.Kind.GLOBE : Glyph.Kind.TERMINAL, colour, true);
            }
            write(gc, count, x + 38 + write(gc, name, x + 38, y, hot ? Color.WHITE : MapSigns.DIM, FineSigns.LINE) + 7, y, QUIET, FineSigns.LINE);
            FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, x + 15, y + 11, x + 15, bus, centre + 12, bus), MapSigns.faded(colour, hot ? 1 : 0.6),
                    Math.min(2.6, 1 + Math.log10(Math.max(1, one.count()))));
            last = x + 15;
            x += its + 26;
        }
        gc.setStroke(MapSigns.faded(open != null ? ink : MapSigns.AMBER, 0.8));
        gc.setLineWidth(1.6);
        if (open != null) {
            gc.strokeLine(centre, y + 11, centre, up + PORT - 11);
        }
        if (last > centre) {
            FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, centre + 14, bus, centre, bus, centre, up + PORT - 11),
                    MapSigns.faded(MapSigns.AMBER, 0.6),
                    1.6);
        }
        boolean hot = doing != null && hit(plug - 2, up + PORT - 12, chip + 4, 24, doing::port);
        FineSigns.chip(gc, plug, up + PORT, chip, 21, port, ink, hot);
        double said = plug + chip + 12;
        if (open != null) {
            said += write(gc, t("open to everyone"), said, up + PORT, ink, FineSigns.LINE) + 14;
        } else if (store.docker() && store.doors().isEmpty()) {
            said += write(gc, t("only from its network"), said, up + PORT, QUIET, FineSigns.SMALLEST) + 14;
        }
        if (in.most() > 0) {
            // How many places are left at the port.
            int used = in.used();
            double share = (double) used / in.most();
            Color full = share >= 0.8 ? FineSigns.FAULT : share >= 0.6 ? MapSigns.AMBER : MapSigns.GREEN;
            String words = SqlWords.connections(used, in.most());
            double from = w - width(words, FineSigns.LINE);
            write(gc, words, from, up + PORT, share >= 0.6 ? full : MUTED, FineSigns.LINE);
            double bar = Math.min(150, from - 14 - said);
            if (bar > 50) {
                BoxSigns.ribs(gc, from - 14 - bar, up + PORT - 5, bar, 10, List.of(new BoxSigns.Part(share, full, 0.9, "", full, false)), 1, 6);
            }
        }
    }

    // Its databases

    private record Placed(Base base, double x, double wide) {
    }

    private static double wide(Base one) {
        return 40 + Math.max(width(one.name(), FineSigns.STRONG), width(Figures.bytes(one.bytes()), FineSigns.SMALLEST)) + 10;
    }

    /** The databases as they stand on their lines: the largest first, those of the server itself after the others. */
    private List<List<Placed>> lines(double w) {
        List<Base> all = in.bases().stream().filter(one -> every || !one.system() || one.name().equals(in.base()))
                .sorted(Comparator.comparing(Base::system)).toList();
        double end = w - 8 - width(every ? t("less") : t("{0} more", 99), FineSigns.LINE) - 20 - 36;
        List<List<Placed>> lines = new ArrayList<>();
        List<Placed> line = new ArrayList<>();
        double x = 70;
        for (Base one : all) {
            double its = wide(one);
            if (x + its > end && !line.isEmpty()) {
                if (!every) {
                    if (one.name().equals(in.base())) {
                        // The one that is open is always there.
                        Placed out = line.remove(line.size() - 1);
                        line.add(new Placed(one, out.x(), its));
                    }
                    continue;
                }
                lines.add(line);
                line = new ArrayList<>();
                x = 70;
            }
            line.add(new Placed(one, x, its));
            x += its + 18;
        }
        lines.add(line);
        return lines;
    }

    private void drawn(GraphicsContext gc, double w, double up) {
        double chip = FineSigns.chip(String.valueOf(in.held().store().port()));
        double trunk = 40 + chip / 2;
        List<List<Placed>> lines = lines(w);
        int shown = lines.stream().mapToInt(List::size).sum();
        Color colour = DataSigns.colour(in.held().store().kind());
        double from = up + PORT + 11;
        for (int i = 0; i < lines.size(); i++) {
            double y = up + BASES + i * BASE;
            double bus = y - 27;
            double last = 0;
            for (Placed one : lines.get(i)) {
                Base base = one.base();
                boolean on = base.name().equals(in.base());
                double x = one.x();
                double middle = x + 16;
                last = middle;
                boolean hot = doing != null && hit(x - 4, y - 20, one.wide() + 4, 38, () -> doing.base(base.name()));
                FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, trunk + 10, bus, middle, bus, middle, y - 17), MapSigns.faded(colour, on ? 1 : 0.4),
                        on ? 1.8 : 1.1);
                DataSigns.engine(gc, in.held().store().kind(), x, y, 32, 28, 0, on || hot, false);
                write(gc, base.name(), x + 40, y - 6, on ? Color.WHITE : hot ? TEXT : base.system() ? QUIET : MapSigns.DIM,
                        on ? FineSigns.STRONG : FineSigns.LINE);
                write(gc, Figures.bytes(base.bytes()), x + 40, y + 9, on ? MUTED : QUIET, FineSigns.SMALLEST);
            }
            boolean end = i == lines.size() - 1;
            if (last > 0) {
                gc.setStroke(MapSigns.faded(colour, 0.6));
                gc.setLineWidth(1.4);
                gc.strokeLine(trunk, from, trunk, bus - (end ? FineSigns.ROUND : 0));
                FineSigns.cable(gc, Strand.bent(FineSigns.ROUND, trunk, bus - FineSigns.ROUND - 1, trunk, bus, trunk + 12, bus),
                        MapSigns.faded(colour, 0.6),
                        1.4);
            }
            if (end) {
                List<Placed> line = lines.get(i);
                double x = line.isEmpty() ? 70 : line.get(line.size() - 1).x() + line.get(line.size() - 1).wide() + 16;
                boolean hot = doing != null && hit(x - 4, y - 14, 28, 28, doing::create);
                gc.setStroke(MapSigns.faded(hot ? Color.WHITE : MUTED, hot ? 0.9 : 0.6));
                gc.setLineDashes(3, 3);
                gc.setLineWidth(1.1);
                gc.strokeRect(x + 0.5, y - 10.5, 20, 20);
                gc.setLineDashes();
                FineSigns.plus(gc, x + 10.5, y, hot ? Color.WHITE : MUTED);
                int more = in.bases().size() - shown;
                if (more > 0 || every && in.bases().stream().anyMatch(Base::system)) {
                    word(gc, every ? t("less") : t("{0} more", more), w, y, () -> {
                        every = !every;
                        paint();
                    });
                }
            }
        }
    }

    /** A word that ends at the edge. */
    protected final void word(GraphicsContext gc, String words, double right, double y, Runnable act) {
        double wide = width(words, FineSigns.SAID);
        boolean hot = hit(right - wide - 5, y - 10, wide + 10, 21, act);
        write(gc, words, right - wide, y, hot ? Color.WHITE : MUTED, FineSigns.SAID);
        line(gc, right - wide, y + 9, right, y + 9, hot ? MUTED : FineSigns.UNDER);
    }
}
