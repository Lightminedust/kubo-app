package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.BootTimes;
import com.kubo.model.services.Cabinet;
import com.kubo.model.services.Cabinet.Kind;
import com.kubo.model.services.Change;
import com.kubo.model.services.Door;
import com.kubo.model.services.Host;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.services.UnitFacts;
import com.kubo.services.ServiceHistory;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.services.ServiceWords.Said;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Every service of the server. First those something is to be done about, with what is wrong; then what was written here,
 * what it serves, what lets in and guards: a line each, with the port it answers on in the wall and what it takes. What the
 * system runs for itself is one line, and so is each kind of what is at rest, until it is opened. On top, how busy the
 * machine is and how long it took to start, with the part of the service that is picked.
 */
final class ServicesList extends ClickMap {

    /** Where a service is, from the top of the whole picture. */
    private record Row(ServiceUnit unit, Kind kind, double top, double tall) {
    }

    /** One line for many: those of a kind that are at rest, or what the system runs. */
    private record Fold(Kind kind, List<ServiceUnit> units, boolean open, double top) {
    }

    private record Frame(Kind kind, int count, boolean open, double top, double tall) {
    }

    private record Plan(List<Frame> frames, List<Row> rows, List<Fold> folds, double tall) {
    }

    private static final double WALL = 23.5;
    /** Where the names start, and what is left after the last of the figures. */
    private static final double NAMES = WALL + MapSigns.SOCKET / 2 + 11;
    private static final double AFTER = 18;
    private static final double TWO = 44;
    private static final double ONE = 25;
    private static final double NEXT = 22;
    /** Up to this many have what is wrong with them on a line of its own. */
    private static final int FEW = 5;
    private static final int PAST = 14;

    private ServicesReport report = ServicesReport.EMPTY;
    private Map<String, List<Change>> changes = Map.of();
    private Map<Integer, Color> ports = Map.of();
    private ServiceHistory history = new ServiceHistory();
    private List<Cabinet> cabinets = List.of();
    private final Set<Kind> open = EnumSet.noneOf(Kind.class);
    private Plan plan;
    /** The width it was made for. */
    private double planned;
    private String chosen = "";
    private String wanted = "";
    /** Picked before there was a height to bring it in sight of. */
    private boolean unseen;
    private Consumer<ServiceUnit> onSelect = unit -> {
    };
    private Consumer<ServiceUnit> onOpen = unit -> {
    };
    private BiConsumer<ServiceUnit, double[]> onMenu;
    private Runnable onBoot;

    ServicesList() {
        super(false);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && report.unit(chosen) != null) {
                onOpen.accept(report.unit(chosen));
                event.consume();
            }
        });
    }

    void setOnSelect(Consumer<ServiceUnit> onSelect) {
        this.onSelect = onSelect;
    }

    void setOnOpen(Consumer<ServiceUnit> onOpen) {
        this.onOpen = onOpen;
    }

    /** Called with the service and where on the screen the right click was. */
    void setOnMenu(BiConsumer<ServiceUnit, double[]> onMenu) {
        this.onMenu = onMenu;
    }

    /** Shows what the last start of the server was made of. */
    void setOnBoot(Runnable onBoot) {
        this.onBoot = onBoot;
    }

    /** Only those whose name, description or port has these words in it, wherever they are. */
    void find(String words) {
        wanted = words == null ? "" : words.strip().toLowerCase(Locale.ROOT);
        plan = null;
        scrollTo(0);
        paint();
    }

    /** @param ports the colour of each port the network was read for, which says how far it reaches */
    void show(ServicesReport read, Map<String, List<Change>> changes, Map<Integer, Color> ports, ServiceHistory history) {
        this.report = read;
        this.changes = changes;
        this.ports = ports;
        this.history = history;
        cabinets = Cabinet.of(read, changes);
        plan = null;
        if (unseen) {
            see();
        }
        paint();
    }

    void choose(String unit) {
        chosen = unit == null ? "" : unit;
        see();
        paint();
    }

    /** Brings the one that is picked in sight. One that is put away with many others is shown among them. */
    private void see() {
        Kind kind = cabinets.stream().filter(one -> one.units().stream().anyMatch(its -> its.name().equals(chosen))).findFirst()
                .map(Cabinet::kind).orElse(null);
        unseen = kind == null;
        if (!unseen && folds(kind) && open.add(kind)) {
            plan = null;
        }
        follow();
    }

    /** What something is to be done about, the worst first. */
    List<ServiceUnit> toLookAt() {
        return cabinets.stream().filter(one -> one.kind() == Kind.LOOK).findFirst().map(Cabinet::units).orElse(List.of());
    }

    /** The first one there is to show, null when there is none. */
    ServiceUnit first() {
        return cabinets.isEmpty() ? null : cabinets.get(0).units().get(0);
    }

    private static boolean folds(Kind kind) {
        return kind == Kind.SYSTEM || kind.rest();
    }

    /** The one after it, or before, among those that are drawn. */
    private void step(int by) {
        List<Row> rows = plan().rows();
        int at = -1;
        for (int i = 0; i < rows.size(); i++) {
            at = rows.get(i).unit().name().equals(chosen) ? i : at;
        }
        if (!rows.isEmpty()) {
            onSelect.accept(rows.get(at < 0 ? 0 : Math.max(0, Math.min(rows.size() - 1, at + by))).unit());
        }
    }

    @Override
    protected double[] picked() {
        return plan().rows().stream().filter(row -> row.unit().name().equals(chosen)).findFirst().map(row -> new double[]{
                row.top() - 14, row.top() + row.tall() + 10}).orElse(null);
    }

    // Where it all is

    private boolean found(ServiceUnit unit) {
        return wanted.isEmpty() || unit.shortName().toLowerCase(Locale.ROOT).contains(wanted)
                || unit.description().toLowerCase(Locale.ROOT).contains(wanted)
                || report.doors(unit.name()).stream().anyMatch(door -> String.valueOf(door.port()).startsWith(wanted));
    }

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private Plan plan() {
        if (plan != null && planned == getWidth()) {
            return plan;
        }
        planned = getWidth();
        List<Frame> frames = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        List<Fold> folds = new ArrayList<>();
        double y = head() + 14;
        double rests = -1;
        int resting = 0;
        for (Cabinet cabinet : cabinets) {
            List<ServiceUnit> its = wanted.isEmpty() ? cabinet.units() : cabinet.units().stream().filter(this::found).toList();
            if (its.isEmpty()) {
                continue;
            }
            Kind kind = cabinet.kind();
            boolean opened = !folds(kind) || !wanted.isEmpty() || open.contains(kind);
            if (kind.rest()) {
                // Those at rest are in one cabinet, whatever keeps them there.
                if (rests < 0) {
                    rests = y;
                    y += 12;
                }
                resting += its.size();
                folds.add(new Fold(kind, its, opened, y));
                y += NEXT;
                y = opened ? rows(rows, its, kind, y) + 6 : y;
                continue;
            }
            double top = y;
            y += 12;
            if (opened) {
                y = rows(rows, its, kind, y);
            } else {
                folds.add(new Fold(kind, its, false, y));
                y += ONE;
            }
            frames.add(new Frame(kind, its.size(), opened, top, y + 8 - top));
            y += 30;
        }
        if (rests >= 0) {
            frames.add(new Frame(Kind.OFF, resting, true, rests, y + 8 - rests));
            y += 30;
        }
        plan = new Plan(frames, rows, folds, y - 16);
        return plan;
    }

    private double rows(List<Row> rows, List<ServiceUnit> units, Kind kind, double from) {
        double y = from;
        for (ServiceUnit unit : units) {
            double tall = kind == Kind.LOOK && (units.size() <= FEW || !beside(unit)) ? TWO : ONE;
            rows.add(new Row(unit, kind, y, tall));
            y += tall;
        }
        return y;
    }

    /** Whether there is room for what is wrong with it on the line of its name. */
    private boolean beside(ServiceUnit unit) {
        String words = ServiceWords.said(unit, report, changes.getOrDefault(unit.name(), List.of())).words();
        return getWidth() <= 0 || NAMES + width(unit.shortName(), NAME) + 10 + width(words, SMALL) <= getWidth() - AFTER;
    }

    @Override
    protected double content(double width) {
        return report.units().isEmpty() ? head() : plan().tall();
    }

    @Override
    protected double head() {
        return report.boot() == null ? 62 : 84;
    }

    @Override
    protected boolean menu(MouseEvent event) {
        if (onMenu == null || event.getY() < head()) {
            return false;
        }
        double y = event.getY() + offset();
        for (Row row : plan().rows()) {
            if (y >= row.top() && y < row.top() + row.tall()) {
                onSelect.accept(row.unit());
                onMenu.accept(row.unit(), new double[]{event.getScreenX(), event.getScreenY()});
                return true;
            }
        }
        return false;
    }

    // Drawing

    /** The kinds, as they are said over their cabinet. */
    static String word(Kind kind) {
        return switch (kind) {
            case LOOK -> t("to look at");
            case WRITTEN -> t("written here");
            case SERVERS -> t("servers and apps");
            case DOORS -> t("access and guard");
            case OTHERS -> t("others");
            case SYSTEM -> t("system");
            case OFF -> t("turned off");
            case FINISHED -> t("done at boot");
            case ON_DEMAND -> t("on demand");
            case ELSEWHERE -> t("not for this machine");
            case MASKED -> Words.context("services", "masked");
            case MISSING -> Words.context("service", "missing");
        };
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (report.units().isEmpty()) {
            return;
        }
        machine(gc, w, report.unit(chosen));
        clipUnderHead(gc, w, h);
        Plan all = plan();
        double from = offset() + head();
        double to = offset() + h;
        for (Frame frame : all.frames()) {
            if (frame.top() + frame.tall() > from - 10 && frame.top() < to + 10) {
                frame(gc, frame, w);
            }
        }
        for (Fold fold : all.folds()) {
            if (fold.top() + ONE > from && fold.top() < to) {
                fold(gc, fold, w);
            }
        }
        for (Row row : all.rows()) {
            if (row.top() + row.tall() > from && row.top() < to) {
                service(gc, row, w);
            }
        }
        if (all.frames().isEmpty()) {
            write(gc, t("nothing found"), 4, head() + 24, MUTED, SMALL);
        }
        gc.restore();
    }

    private void frame(Brush gc, Frame frame, double w) {
        double y = Math.round(frame.top() - offset());
        boolean look = frame.kind() == Kind.LOOK;
        Color colour = !look ? MapSigns.DIM : toLookAt().stream().anyMatch(unit -> unit.failed() || report.falling(unit))
                ? MapSigns.ALERT : MapSigns.AMBER;
        MapSigns.cabinet(gc, WALL, y, w - WALL - 5, frame.tall(), colour, look ? 0.04 : 0.025, look ? 0.6 : 0.34);
        String title = frame.kind().rest() ? t("at rest") : word(frame.kind());
        MapSigns.onEdge(gc, title, WALL + 34, y, look ? colour : TEXT, HEADING);
        MapSigns.onEdge(gc, String.valueOf(frame.count()), WALL + 34 + width(title, HEADING) + 12, y, MUTED, SMALL);
        if (frame.kind() == Kind.SYSTEM && frame.open() && wanted.isEmpty()) {
            String hide = t("hide");
            double x = w - 16 - width(hide, SMALL);
            gc.setFill(WELL);
            gc.fillRect(x - 6, y - 8, width(hide, SMALL) + 12, 18);
            verb(gc, hide, x, y, MapSigns.CYAN, () -> fold(Kind.SYSTEM));
        }
    }

    /** Opens what is on one line, or puts it away again. */
    private void fold(Kind kind) {
        if (!open.remove(kind)) {
            open.add(kind);
        }
        plan = null;
        paint();
    }

    private void fold(Brush gc, Fold fold, double w) {
        double y = Math.round(fold.top() - offset());
        boolean system = fold.kind() == Kind.SYSTEM;
        double tall = system ? ONE : NEXT;
        double line = y + tall / 2;
        double x = NAMES;
        double end = w - AFTER;
        double from = Math.max(head(), y);
        boolean hot = wanted.isEmpty() && y + tall > from && hit(WALL, from, w - WALL - 5, y + tall - from, () -> fold(fold.kind()));
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(WALL + 1, y, w - WALL - 7, tall);
        }
        if (!system) {
            write(gc, word(fold.kind()), x, line, fold.open() || hot ? TEXT : MapSigns.DIM, SMALL);
            writeTo(gc, String.valueOf(fold.units().size()), end, line, MUTED, SMALL);
            return;
        }
        // All of them run, or they would be among those to look at: together, what they take.
        double cores = 0;
        long memory = 0;
        boolean known = false;
        for (ServiceUnit unit : fold.units()) {
            double its = history.cores(unit.name());
            known |= its >= 0;
            cores += Math.max(0, its);
            memory += Math.max(0, report.facts(unit.name()).memory());
        }
        write(gc, t("show"), x, line, hot ? MapSigns.CYAN : MUTED, SMALL);
        line(gc, x, line + 8, x + width(t("show"), SMALL), line + 8, hot ? MapSigns.CYAN : RULE);
        figures(gc, known ? cores * 100 : -1, memory, end, line, x + width(t("show"), SMALL) + 10, false);
    }

    /**
     * What it takes, at the end of its line: the memory last. What does not fit is left out.
     *
     * @param from where its name ends
     * @return where they start
     */
    private double figures(Brush gc, double percent, long memory, double end, double y, double from, boolean bright) {
        double at = end;
        String held = memory > 0 ? Figures.bytes(memory) : "";
        String taken = percent >= 0 ? Figures.percent(percent) : "";
        double sizes = held.isEmpty() ? 0 : Math.max(width("888 MB", SMALL), width(held, SMALL)) + 10;
        double percents = taken.isEmpty() ? 0 : Math.max(width("100 %", SMALL), width(taken, SMALL)) + 10;
        if (sizes > 0 && from + sizes - 10 <= end) {
            writeTo(gc, held, end, y, bright ? MapSigns.DIM : MUTED, SMALL);
            at -= sizes;
        }
        if (percents > 0 && from + percents - 10 <= at) {
            writeTo(gc, taken, at, y, TEXT, SMALL);
            at -= percents;
        }
        return at;
    }

    private void service(Brush gc, Row row, double w) {
        ServiceUnit unit = row.unit();
        UnitFacts facts = report.facts(unit.name());
        double y = Math.round(row.top() - offset());
        double tall = row.tall();
        boolean on = unit.name().equals(chosen);
        double from = Math.max(head(), y);
        boolean hot = y + tall > from && hit(WALL, from, w - WALL - 5, y + tall - from, () -> onSelect.accept(unit),
                () -> onOpen.accept(unit));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(WALL + 1, y, w - WALL - 7, tall);
        }
        if (on) {
            gc.setFill(MapSigns.CYAN);
            gc.fillRect(w - 7.5, y + 3, 2, tall - 6);
        }
        boolean two = tall == TWO;
        double line = two ? y + 15 : y + tall / 2;
        List<Door> doors = report.doors(unit.name());
        Color ink = ServiceWords.ink(unit, report);
        socket(gc, unit, doors, ink, two ? y + tall / 2 : line, on);

        double x = NAMES;
        double end = w - AFTER;
        boolean up = unit.running() && !report.falling(unit);
        Said said = ServiceWords.said(unit, report, changes.getOrDefault(unit.name(), List.of()));
        double named = x + width(unit.shortName(), NAME);
        double cores = history.cores(unit.name());
        double figures = end;
        boolean words = !said.words().isEmpty();
        if (two) {
            String since = up || unit.standing() == Standing.NOT_RUNNING ? "" : ServiceWords.ago(facts.stopped(), report);
            if (up) {
                figures = figures(gc, cores * 100, facts.memory(), end, line, named + 10, true);
            } else if (!since.isEmpty() && named + 10 + width(t("for {0}", since), SMALL) <= end) {
                figures = end - writeTo(gc, t("for {0}", since), end, line, MUTED, SMALL) - 10;
            }
            double low = y + 31;
            double[] past = up ? history.past(unit.name()) : new double[0];
            double graph = past.length > 1 && x + width(said.words(), SMALL) + 10 + PAST * 4 <= end ? PAST * 4 : 0;
            if (graph > 0) {
                ServicePicture.bars(gc, past, end - graph + 1, low, graph, Math.max(25, java.util.Arrays.stream(past).max()
                        .orElse(0)), MapSigns.CYAN);
            }
            write(gc, cut(said.words(), SMALL, end - (graph > 0 ? graph + 10 : 0) - x), x, low, said.ink(), SMALL);
        } else if (words && named + 10 + width(said.words(), SMALL) <= end) {
            figures = end - writeTo(gc, said.words(), end, line, said.ink(), SMALL) - 10;
        } else if (words) {
            // No room for the words: how it stands is in the colour of its name.
            figures = end;
        } else if (up) {
            figures = figures(gc, cores * 100, facts.memory(), end, line, named + 10, false);
        }
        String name = cut(unit.shortName(), NAME, figures - x);
        double after = x + write(gc, name, x, line, up || unit.active() && !report.falling(unit) ? TEXT : ink, NAME) + 9;
        others(gc, doors, after, figures, line);
    }

    /** The other ports it answers on, after its name; how many they are when there is no room for each. */
    private static void others(Brush gc, List<Door> doors, double from, double end, double y) {
        List<String> numbers = doors.stream().map(door -> String.valueOf(door.port())).distinct().skip(1).toList();
        if (numbers.isEmpty()) {
            return;
        }
        String all = String.join(" ", numbers);
        String said = from + width(all, SMALL) <= end - 6 ? all : "+" + numbers.size();
        if (from + width(said, SMALL) <= end) {
            write(gc, said, from, y, MUTED, SMALL);
        }
    }

    /** The port it answers on, in the wall; a mark on the wall for one without. */
    private void socket(Brush gc, ServiceUnit unit, List<Door> doors, Color ink, double y, boolean on) {
        if (doors.isEmpty()) {
            gc.setFill(WELL);
            gc.fillOval(WALL - 4.5, y - 4.5, 9, 9);
            gc.setStroke(ink.equals(MapSigns.GREEN) ? MapSigns.DIM : ink);
            gc.setLineWidth(1.1);
            gc.strokeOval(WALL - 3.5, y - 3.5, 7, 7);
            return;
        }
        int port = doors.get(0).port();
        MapSigns.socketWell(gc, WALL, y);
        MapSigns.socket(gc, String.valueOf(port), WALL, y, unit.active() ? ports.getOrDefault(port, MapSigns.DIM) : MUTED, false,
                on);
    }

    // The machine

    /** How busy the machine is and how long it took to start, with the part of the service that is picked. */
    private void machine(Brush gc, double w, ServiceUnit picked) {
        Host host = report.host();
        UnitFacts its = picked == null ? UnitFacts.UNKNOWN : report.facts(picked.name());
        BootTimes boot = report.boot();
        double label = Math.max(width(t("processor"), SMALL), Math.max(width(t("memory"), SMALL), boot == null ? 0
                : width(t("start-up"), SMALL))) + 12;
        String cores = host.cores() == 0 ? "" : host.cores() == 1 ? t("1 core") : t("{0} cores", host.cores());
        String total = host.memory() <= 0 ? "" : t("of {0}", Figures.bytes(host.memory()));
        String detail = boot == null ? "" : t("detail");
        String took = boot == null ? "" : Figures.took(boot.total());
        double values = Math.max(Math.max(width("100 %", SMALL), width("88.8 GB", SMALL)), width(took, SMALL)) + 10;
        double ofs = Math.max(Math.max(width(cores, SMALL), width(total, SMALL)), width(detail, SMALL)) + 10;
        double graph = w - 5 - label - values - ofs;
        double busy = history.busy();
        double part = picked == null || host.cores() == 0 ? 0 : Math.max(0, history.cores(picked.name())) / host.cores();
        Figures.gauge(gc, t("processor"), 14, label, graph, busy, part, busy < 0 ? "…" : Figures.percent(busy * 100), values, cores,
                w);
        boolean known = host.memory() > 0 && host.used() > 0;
        Figures.gauge(gc, t("memory"), 36, label, graph, known ? host.used() / (double) host.memory() : -1, known
                ? Math.max(0, its.memory()) / (double) host.memory() : 0, known ? Figures.bytes(host.used()) : "…", values, total, w);
        if (boot != null) {
            start(gc, boot, its, 58, label, graph, values, w);
        }
    }

    /** How long the server took to start: what came before the services, then them, the one that is picked where it was. */
    private void start(Brush gc, BootTimes boot, UnitFacts its, double y, double label, double graph, double values,
                       double w) {
        write(gc, t("start-up"), 0, y, MUTED, SMALL);
        double top = Math.round(y) - 2;
        double all = Math.max(1, boot.total().toMillis());
        double before = boot.firmware().plus(boot.loader()).toMillis() / all * graph;
        double kernel = boot.kernel().plus(boot.initrd()).toMillis() / all * graph;
        gc.setFill(RULE);
        gc.fillRect(label, top, graph, 5);
        gc.setFill(faded(MapSigns.DIM, 0.35));
        gc.fillRect(label, top, before, 5);
        gc.setFill(faded(MapSigns.DIM, 0.6));
        gc.fillRect(label + before, top, kernel, 5);
        gc.setFill(faded(MapSigns.CYAN, 0.42));
        gc.fillRect(label + before + kernel, top, graph - before - kernel, 5);
        Duration began = its.began(report.host().started());
        Duration took = its.startup(report.host().started());
        if (began != null && took != null) {
            // The clock it is read on may be the one of the server this one is a container of.
            double since = began.toMillis() - (report.host().started() / 1000.0 - boot.services().toMillis());
            double x = label + before + kernel + since / all * graph;
            gc.setFill(MapSigns.CYAN);
            gc.fillRect(Math.min(x, label + graph - 2), top, Math.max(2, Math.min(label + graph - x, took.toMillis() / all * graph)), 5);
        }
        writeTo(gc, Figures.took(boot.total()), label + graph + values, y, TEXT, SMALL);
        String detail = t("detail");
        if (onBoot == null) {
            return;
        }
        verb(gc, detail, w - 5 - width(detail, SMALL), y, MapSigns.CYAN, onBoot);
    }
}
