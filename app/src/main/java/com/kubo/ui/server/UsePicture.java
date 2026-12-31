package com.kubo.ui.server;

import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Usage.Share;
import com.kubo.monitor.UseWatch;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.servers.Family;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * Who uses the machine: its programs in cabinets by what they are for, each with the port it answers on, and what it takes of
 * the processors and of the memory. A click opens the screen that looks after it.
 */
final class UsePicture extends ClickMap {

    private static final int CELLS = 8;
    private static final double NAMES = 32;
    private static final double END = 12;
    private static final double SIGN = 13;
    /** The gauges are filled by the one that takes the most, unless that is nearly nothing. */
    private static final double FULL_CPU = 0.25;
    private static final double FULL_MEMORY = 0.1;

    private List<Share> shares = List.of();
    /** False until two readings said who works. */
    private boolean timed;
    private double busy;
    private long used;
    private long memory;
    private Map<String, Serving.Program> served = Map.of();
    private Map<String, String> images = Map.of();
    /** The cabinets all of whose programs are asked for. */
    private final Set<Family> open = EnumSet.noneOf(Family.class);
    private UsePlan.Plan plan;
    private double planned;
    private double fitted;
    private Consumer<Share> onOpen = share -> {
    };

    UsePicture() {
        super(true);
    }

    void setOnOpen(Consumer<Share> onOpen) {
        this.onOpen = onOpen;
    }

    /**
     * @param served what answers on the ports of the server, by its name
     * @param images what the containers are made of, by their names
     */
    void show(UseWatch watch, Map<String, Serving.Program> served, Map<String, String> images) {
        shares = watch.shares();
        timed = watch.busy() >= 0;
        busy = watch.busy();
        used = watch.used();
        memory = watch.memory();
        this.served = served;
        this.images = images;
        plan = null;
        paint();
    }

    // Where it all is

    /** What it is for, as the servers screen says it. */
    static Family family(Share share, Serving.Program program, String image) {
        ServiceKind kind = image != null ? ServiceKind.ofImage(image) : program != null ? program.kind() : ServiceKind.of(share.name());
        return switch (share.what()) {
            case APP -> Family.of(kind, false);
            case MACHINE -> Family.CONTAINERS;
            case CONTAINER -> Family.of(kind, false);
            case SERVICE -> Family.of(kind, program != null && program.aside());
            // What somebody runs by hand and nobody calls is not one of the things the server is there for.
            case PROGRAM -> kind == ServiceKind.OTHER && program == null ? Family.SYSTEM : Family.of(kind, program != null && program.aside());
        };
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private UsePlan.Plan plan(double w, double h) {
        if (plan == null || planned != w || fitted != h) {
            Map<Family, List<Share>> families = new EnumMap<>(Family.class);
            for (Share share : shares) {
                families.computeIfAbsent(family(share, served.get(share.name()), images.get(share.name())), key -> new ArrayList<>()).add(share);
            }
            plan = UsePlan.of(families, open, memory, w, h - TOP - 2);
            planned = w;
            fitted = h;
        }
        return plan;
    }

    private static final double TOP = 8;

    @Override
    protected double content(double width) {
        return shares.isEmpty() ? 0 : plan(width, getHeight()).tall() + TOP + 2;
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (shares.isEmpty()) {
            String asked = t("reading who uses them");
            double x = (w - width(asked, LABEL) - 18) / 2;
            gc.setStroke(MapSigns.CYAN);
            gc.setLineWidth(1.2);
            gc.strokeArc(x, h / 2 - 5, 9, 9, -t * 260, 250, ArcType.OPEN);
            write(gc, asked, x + 18, h / 2, MUTED, LABEL);
            return;
        }
        // What they took comes from another reading than how busy it all is: together they never have more than all of it.
        double took = shares.stream().mapToDouble(Share::cpu).sum();
        double fit = timed && took > busy && took > 0 ? busy / took : 1;
        double fullCpu = Math.max(FULL_CPU, shares.stream().mapToDouble(Share::cpu).max().orElse(0) * fit);
        double fullMemory = Math.max(FULL_MEMORY * memory, shares.stream().mapToLong(Share::bytes).max().orElse(0));
        for (UsePlan.Cabinet one : plan(w, h).cabinets()) {
            double y = Math.round(one.top() + TOP - offset());
            if (y < h + TOP && y + one.tall() > -TOP) {
                cabinet(gc, one, y, fit, fullCpu, fullMemory, t);
            }
        }
    }

    private void cabinet(Brush gc, UsePlan.Cabinet cabinet, double y, double fit, double fullCpu, double fullMemory, double t) {
        double x = cabinet.x();
        double wide = cabinet.wide();
        MapSigns.cabinet(gc, x, y, wide, cabinet.tall(), MapSigns.DIM, 0.025, 0.36);
        String title = cabinet.family().word();
        double at = x + NAMES;
        gc.setFill(WELL);
        gc.fillRect(at - 6, y - 8, SIGN + 6, 16);
        sign(gc, cabinet.family(), at, y - SIGN / 2);
        MapSigns.onEdge(gc, title, at + SIGN + 7, y, TEXT, HEADING);
        double top = y + UsePlan.HEAD;
        for (UsePlan.Row row : cabinet.rows()) {
            row(gc, cabinet.family(), row, x, top, wide, cabinet.row(), fit, fullCpu, fullMemory, t);
            top += cabinet.row();
        }
    }

    private void row(Brush gc, Family family, UsePlan.Row row, double x, double top, double wide, double tall, double fit,
                     double fullCpu, double fullMemory, double t) {
        Share share = row.share();
        double y = top + tall / 2;
        Runnable act = share == null ? () -> unfold(family) : share.key().isEmpty() ? null : () -> onOpen.accept(share);
        boolean hot = act != null && hit(x + 1, top, wide - 2, tall, act);
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(x + 1.5, top, wide - 3, tall);
        }
        double end = x + wide - END;
        double cells = Cells.wide(CELLS);
        boolean hardMemory = used > 0.8 * memory && row.bytes() > 0.35 * memory;
        Cells.draw(gc, end - cells, y, 8, CELLS, row.bytes() / fullMemory, 0, share == null ? faint(MachinePicture.MEMORY)
                : hardMemory ? MapSigns.AMBER : MachinePicture.MEMORY, false, t);
        end -= cells + 7;
        writeTo(gc, Figures.bytes(row.bytes()), end, y, hardMemory ? MapSigns.AMBER : share == null ? MUTED : MachinePicture.MEMORY, SMALL);
        end -= 56;
        double cpu = row.cpu() * fit;
        boolean works = timed && cpu >= 0.005;
        boolean hardCpu = busy > 0.8 && cpu > 0.35;
        Color ink = hardCpu ? MapSigns.AMBER : MachinePicture.CPU;
        Cells.draw(gc, end - cells, y, 8, CELLS, works ? cpu / fullCpu : 0, 0, share == null ? faint(ink) : ink, works, t + y / 60);
        end -= cells + 7;
        if (timed) {
            writeTo(gc, part(cpu), end, y, works && share != null ? ink : MUTED, SMALL);
        }
        end -= 34;
        double from = x + NAMES;
        if (share == null) {
            MapSigns.start(gc, x, y, MapSigns.MUTED);
            write(gc, t("{0} others", row.others().size()), from, y, hot ? TEXT : MUTED, LABEL);
            return;
        }
        double after = from + write(gc, cut(share.name(), NAME, end - from), from, y, TEXT, NAME) + 8;
        ports(gc, share, x, after, end, y, hot);
    }

    /** The first port is a socket on the wall of its cabinet; the others are beside the name, as many as there is room for. */
    private void ports(Brush gc, Share share, double x, double after, double end, double y, boolean hot) {
        Serving.Program program = served.get(share.name());
        List<Serving.Run> runs = program == null ? List.of() : program.runs();
        if (runs.isEmpty()) {
            MapSigns.start(gc, x, y, MapSigns.DIM);
            return;
        }
        double first = MapSigns.port(runs.get(0).words());
        MapSigns.port(gc, runs.get(0).words(), Math.round(x - first / 2), y, first, MapSigns.DIM, runs.get(0).local(), false, hot);
        for (int i = 1; i < runs.size(); i++) {
            Serving.Run run = runs.get(i);
            double port = MapSigns.port(run.words());
            // The ones there is no room for are counted, and their count needs its own.
            if (after + port + (i == runs.size() - 1 ? 0 : 22) > end) {
                write(gc, "+" + (runs.size() - i), after, y, MUTED, SMALL);
                return;
            }
            MapSigns.port(gc, run.words(), after, y, port, MapSigns.DIM, run.local(), false, hot);
            after += port + 4;
        }
    }

    private void unfold(Family family) {
        open.add(family);
        plan = null;
        paint();
    }

    private static Color faint(Color colour) {
        return colour.interpolate(MapSigns.MUTED, 0.45);
    }

    /** A part of the processors that is too small to round is still not nothing. */
    private static String part(double cpu) {
        return cpu > 0.0005 && cpu < 0.005 ? "< " + Figures.percent(1) : Figures.percent(cpu * 100);
    }

    /** What stands on the edge of a cabinet, before its name. */
    private static void sign(Brush gc, Family family, double x, double y) {
        Color ink = MapSigns.DIM;
        if (family == Family.DATA) {
            gc.setStroke(ink);
            gc.setLineWidth(1.1);
            double wide = SIGN - 3;
            for (double at : new double[]{y + 5, y + 8.5}) {
                gc.strokeArc(x + 1, at - 2, wide, 4, 180, 180, ArcType.OPEN);
            }
            gc.strokeOval(x + 1, y, wide, 4);
            gc.strokeLine(x + 1, y + 2, x + 1, y + 8.5);
            gc.strokeLine(x + 1 + wide, y + 2, x + 1 + wide, y + 8.5);
            return;
        }
        Glyph.drawThin(gc, switch (family) {
            case WEB -> Glyph.Kind.GLOBE;
            case APPS, DATA -> Glyph.Kind.TERMINAL;
            case MAIL -> Glyph.Kind.MAIL;
            case FILES -> Glyph.Kind.FOLDER;
            case NETWORK -> Glyph.Kind.KEY;
            case CONTAINERS -> Glyph.Kind.BOX;
            case WATCH -> Glyph.Kind.EYE;
            case UNKNOWN, SYSTEM -> Glyph.Kind.WRENCH;
        }, x, y, SIGN, ink);
    }
}
