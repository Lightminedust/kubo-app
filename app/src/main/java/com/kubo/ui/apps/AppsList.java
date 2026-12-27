package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Every application of the server. A cabinet for each manager, a line for each of its applications: the port it answers
 * on in the wall, its name, what it takes, and in words what matters most about it. Those in trouble come first, those
 * that are stopped last. On top, how busy the machine is, with the part of the one that is picked.
 */
final class AppsList extends ClickMap {

    /** What is most worth knowing of an application, and in which colour. */
    record Said(String words, Color ink) {
    }

    /** Where an application is, from the top of the whole picture. */
    private record Row(App app, double top, double tall) {
    }

    /**
     * @param note what is said of a manager that has no application to show, empty when it has
     * @param gone what PM2's saved list has besides
     */
    private record Group(Manager manager, List<App> apps, String note, List<String> gone, double top, double tall) {

        /** How many of those are named. */
        int named() {
            int most = apps.isEmpty() ? 12 : 4;
            return gone.size() > most ? most - 1 : gone.size();
        }
    }

    private static final double HEAD = 62;
    private static final double WALL = 23.5;
    private static final double TWO = 44;
    private static final double ONE = 25;
    /** From this many on, one line is enough for each. */
    private static final int MANY = 11;
    private static final int PAST = 14;
    /** The words over what is saved and does not run, each of them, and what can be done about it. */
    private static final double SAVED = 26;
    private static final double NAMED = 19;
    private static final double UNDER = 28;

    private AppsReport report = AppsReport.EMPTY;
    private Lives lives = Lives.NONE;
    private Map<Integer, Color> ports = Map.of();
    private ProcessHistory history = new ProcessHistory();
    private String chosen = "";
    private String wanted = "";
    private boolean brief;
    /** Without how busy the machine is, when there is only room for the applications. */
    private boolean bare;
    private Consumer<App> onSelect = app -> {
    };
    private Consumer<App> onOpen = app -> {
    };
    private BiConsumer<App, double[]> onMenu;
    private Runnable onRoot;
    private Runnable onBoot;
    private Runnable onNew;
    private Runnable onBring;
    private Runnable onForget;

    AppsList() {
        super(false);
    }

    /** One line for each, whatever their number. */
    AppsList brief() {
        brief = true;
        return this;
    }

    /** The applications only, for a place too low to say how busy the machine is over them. */
    void bare(boolean only) {
        if (bare != only) {
            bare = only;
            paint();
        }
    }

    void setOnSelect(Consumer<App> onSelect) {
        this.onSelect = onSelect;
    }

    void setOnOpen(Consumer<App> onOpen) {
        this.onOpen = onOpen;
    }

    /** Called with the application and where on the screen the right click was. */
    void setOnMenu(BiConsumer<App, double[]> onMenu) {
        this.onMenu = onMenu;
    }

    /** Reads again as root, for a manager that says nothing without it. */
    void setOnRoot(Runnable onRoot) {
        this.onRoot = onRoot;
    }

    /** Makes PM2 start with the server, or not any more. */
    void setOnBoot(Runnable onBoot) {
        this.onBoot = onBoot;
    }

    /** Starts a first application, where PM2 runs none. */
    void setOnNew(Runnable onNew) {
        this.onNew = onNew;
    }

    /** Starts what is saved and does not run, or takes it out of the saved list. */
    void setOnSaved(Runnable onBring, Runnable onForget) {
        this.onBring = onBring;
        this.onForget = onForget;
    }

    /** Only those whose name or port has these words in it. */
    void find(String words) {
        wanted = words == null ? "" : words.strip().toLowerCase(Locale.ROOT);
        scrollTo(0);
        paint();
    }

    /** @param ports the colour of each port the network was read for, which says how far it reaches */
    void show(AppsReport read, Lives heard, Map<Integer, Color> ports, ProcessHistory history) {
        this.report = read;
        this.lives = heard;
        this.ports = ports;
        this.history = history;
        paint();
    }

    void choose(String key) {
        chosen = key;
        follow();
        paint();
    }

    @Override
    protected double[] picked() {
        for (Group group : groups()) {
            for (Row row : rows(group)) {
                if (row.app().key().equals(chosen)) {
                    return new double[]{row.top() - 14, row.top() + row.tall() + 10};
                }
            }
        }
        return null;
    }

    // What it says

    /** Those in trouble first, those that are stopped last, the others as their manager has them. */
    static List<App> inOrder(List<App> apps, Lives lives, Instant now) {
        return apps.stream().sorted(Comparator.comparingInt(app -> switch (app.state()) {
            case FAILED -> 0;
            case PARTLY -> lives.falling(app, now) ? 1 : 2;
            case MOVING, UP -> lives.falling(app, now) ? 1 : 3;
            case STOPPED -> 4;
        })).toList();
    }

    /** What matters most about an application, in a few words. */
    static Said said(App app, AppsReport report, Lives lives, Instant now) {
        AppLife life = lives.of(app);
        LocalDateTime clock = lives.clock(now);
        Moment last = life.moments().isEmpty() ? null : life.moments().get(life.moments().size() - 1);
        Moment trouble = life.trouble();
        String count = AppWords.processes(app.processes().size());
        if (lives.falling(app, now)) {
            return new Said(t("falls again and again"), MapSigns.ALERT);
        }
        return switch (app.state()) {
            case FAILED -> new Said(trouble == null ? AppWords.state(app) : AppWords.crashed(trouble.last(), clock) + " · "
                    + AppWords.ended(trouble), MapSigns.ALERT);
            case PARTLY -> new Said(AppWords.state(app), MapSigns.AMBER);
            case MOVING -> new Said(AppWords.state(app), MapSigns.CYAN);
            case STOPPED -> new Said(last == null || last.up() ? AppWords.state(app)
                    : t("stopped for {0}", Figures.lasted(Duration.between(last.last(), clock))), MapSigns.MUTED);
            case UP -> {
                int falls = life.falls(clock.minusHours(24));
                if (falls > 0) {
                    yield new Said(trouble.kind() == Kind.TOO_BIG ? t("too much memory") : falls == 1
                            ? AppWords.fell(trouble.last(), clock) : t("fell {0} times", falls), MapSigns.AMBER);
                }
                if (report.startsAtBoot() && !app.saved()) {
                    yield new Said(t("does not come back"), MapSigns.AMBER);
                }
                Duration up = AppWords.up(app, now);
                yield new Said(up == null ? count : app.processes().size() == 1 ? t("up for {0}", Figures.lasted(up))
                        : count + " · " + Figures.lasted(up), MUTED);
            }
        };
    }

    // Where it all is

    private double each() {
        return brief || report.apps().size() >= MANY ? ONE : TWO;
    }

    private List<Group> groups() {
        List<Group> groups = new ArrayList<>();
        double y = head() + 14;
        for (Manager manager : Manager.values()) {
            List<App> all = report.apps().stream().filter(app -> app.manager() == manager).toList();
            List<App> mine = inOrder(all.stream().filter(this::found).toList(), lives, Instant.now());
            boolean here = manager == Manager.PM2 ? report.pm2() : report.supervisor();
            if (!mine.isEmpty() || all.isEmpty() && here && wanted.isEmpty()) {
                List<String> gone = manager == Manager.PM2 && !brief && wanted.isEmpty() ? report.dropped() : List.of();
                Group group = new Group(manager, mine, mine.isEmpty() ? silence(manager) : "", gone, y, 0);
                double tall = running(group) + (gone.isEmpty() ? 0 : SAVED + (group.named() + (group.named() < gone.size() ? 1
                        : 0)) * NAMED + UNDER);
                groups.add(new Group(manager, mine, group.note(), gone, y, tall));
                y += tall + 22;
            }
        }
        return groups;
    }

    /** How tall the part of a cabinet is that has what its manager has now. */
    private double running(Group group) {
        return 12 + Math.max(1, group.apps().size()) * (group.apps().isEmpty() ? ONE : each()) + 8;
    }

    private boolean found(App app) {
        return wanted.isEmpty() || app.name().toLowerCase(Locale.ROOT).contains(wanted)
                || app.ports().stream().anyMatch(port -> String.valueOf(port.port()).startsWith(wanted));
    }

    /** Why a manager shows nothing: what it said, or that it runs nothing. */
    private String silence(Manager manager) {
        String start = manager.word() + ": ";
        return report.notes().stream().filter(note -> note.startsWith(start)).map(note -> note.substring(start.length()))
                .findFirst().orElse("nothing running");
    }

    private List<Row> rows(Group group) {
        List<Row> rows = new ArrayList<>();
        double y = group.top() + 12;
        for (App app : group.apps()) {
            rows.add(new Row(app, y, each()));
            y += each();
        }
        return rows;
    }

    @Override
    protected double content(double width) {
        List<Group> groups = groups();
        return groups.isEmpty() ? head() : groups.get(groups.size() - 1).top() + groups.get(groups.size() - 1).tall() + 6;
    }

    @Override
    protected double head() {
        return bare ? 0 : HEAD;
    }

    @Override
    protected boolean menu(MouseEvent event) {
        if (onMenu == null || event.getY() < head()) {
            return false;
        }
        for (Group group : groups()) {
            for (Row row : rows(group)) {
                double y = event.getY() + offset();
                if (y >= row.top() && y < row.top() + row.tall()) {
                    onSelect.accept(row.app());
                    onMenu.accept(row.app(), new double[]{event.getScreenX(), event.getScreenY()});
                    return true;
                }
            }
        }
        return false;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        Instant now = Instant.now();
        App picked = report.apps().stream().filter(app -> app.key().equals(chosen)).findFirst().orElse(null);
        if (!bare) {
            machine(gc, w, picked);
        }
        clipUnderHead(gc, w, h);
        for (Group group : groups()) {
            double y = Math.round(group.top() - offset());
            MapSigns.cabinet(gc, WALL, y, w - WALL - 5, group.tall(), MapSigns.DIM, 0.025, 0.34);
            String title = group.manager().word();
            MapSigns.onEdge(gc, title, WALL + 34, y, TEXT, HEADING);
            int count = group.apps().size();
            String many = count == 0 ? "" : count == 1 ? t("1 app") : t("{0} apps", count);
            if (count > 0) {
                MapSigns.onEdge(gc, many, WALL + 34 + width(title, HEADING) + 12, y, MUTED, SMALL);
            }
            // The short list only says what is wrong.
            if (group.manager() == Manager.PM2 && onBoot != null && (brief ? report.stopsAtBoot() : !report.boot().isEmpty())) {
                boot(gc, y, w - 16, WALL + 34 + width(title, HEADING) + 12 + width(many, SMALL) + 12);
            }
            if (!group.gone().isEmpty()) {
                gone(gc, group, w, y + running(group));
            }
            if (count == 0) {
                nothing(gc, group, y + 12 + ONE / 2);
            }
            for (Row row : rows(group)) {
                if (row.top() + row.tall() > offset() + head() && row.top() < offset() + h) {
                    app(gc, row, w, now);
                }
            }
        }
        gc.restore();
    }

    /** Whether PM2 starts with the server, on the edge of its cabinet, and what changes that. */
    private void boot(GraphicsContext gc, double y, double end, double left) {
        boolean starts = report.startsAtBoot();
        String said = starts ? t("at boot") : t("not at boot");
        String change = starts ? t("turn off") : t("turn on");
        double wide = width(said, SMALL) + 10 + width(change, SMALL);
        double x = end - wide;
        if (x < left) {
            return;
        }
        gc.setFill(WELL);
        gc.fillRect(x - 6, y - 8, wide + 12, 18);
        write(gc, said, x, y, starts ? MUTED : MapSigns.AMBER, SMALL);
        verb(gc, change, end - width(change, SMALL), y, MapSigns.CYAN, onBoot);
    }

    private void nothing(GraphicsContext gc, Group group, double y) {
        double x = WALL + MapSigns.SOCKET / 2 + 11;
        boolean root = group.note().equals("needs root");
        double wide = write(gc, t(group.note()), x, y, root ? MapSigns.AMBER : MUTED, SMALL);
        if (root && onRoot != null) {
            verb(gc, t("read as root"), x + wide + 16, y, MapSigns.CYAN, onRoot);
        } else if (!root && group.manager() == Manager.PM2 && onNew != null) {
            verb(gc, t("new app"), x + wide + 16, y, MapSigns.CYAN, onNew);
        }
    }

    /**
     * What PM2 saved and does not have: deleted since without saving, and then it comes back with the server, or not
     * started again after a restart.
     */
    private void gone(GraphicsContext gc, Group group, double w, double top) {
        double x = WALL + MapSigns.SOCKET / 2 + 11;
        line(gc, WALL + 1, top, w - 6, top, RULE);
        write(gc, t("saved, not running"), x, top + 14, MapSigns.AMBER, SMALL);
        double y = top + SAVED + NAMED / 2;
        for (String name : group.gone().subList(0, group.named())) {
            gc.setFill(WELL);
            gc.fillOval(WALL - 4.5, y - 4.5, 9, 9);
            gc.setStroke(MapSigns.MUTED);
            gc.setLineWidth(1.1);
            gc.setLineDashes(2, 2);
            gc.strokeOval(WALL - 3.5, y - 3.5, 7, 7);
            gc.setLineDashes();
            write(gc, cut(name, NAME, w - 18 - x), x, y, MUTED, NAME);
            y += NAMED;
        }
        if (group.named() < group.gone().size()) {
            write(gc, t("{0} more", group.gone().size() - group.named()), x, y, MUTED, SMALL);
            y += NAMED;
        }
        if (onBring != null) {
            double wide = verb(gc, t("start"), x, y + 2, MapSigns.CYAN, onBring);
            verb(gc, t("forget"), x + wide + 16, y + 2, MapSigns.ALERT, onForget);
        }
    }

    private void app(GraphicsContext gc, Row row, double w, Instant now) {
        App app = row.app();
        double y = Math.round(row.top() - offset());
        double tall = row.tall();
        boolean on = app.key().equals(chosen);
        double from = Math.max(head(), y);
        boolean hot = y + tall > from && hit(WALL, from, w - WALL - 5, y + tall - from, () -> onSelect.accept(app),
                () -> onOpen.accept(app));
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
        socket(gc, app, two ? y + tall / 2 : line, on);

        double x = WALL + MapSigns.SOCKET / 2 + 11;
        double end = w - 18;
        App.State state = app.state();
        boolean up = app.online() > 0;
        Said said = said(app, report, lives, now);
        Color ink = lives.falling(app, now) ? MapSigns.ALERT : state == App.State.UP ? TEXT : AppWords.ink(state);
        double figures = end;
        // One line has room for its name and for what matters most: words when there is something to say, figures if not.
        boolean words = up && !two && !said.ink().equals(MUTED) && x + width(app.name(), NAME) + 10 + width(said.words(), SMALL)
                + 10 + width("100 %", SMALL) + 10 + Math.max(width("888 MB", SMALL), width(Figures.bytes(app.memory()), SMALL))
                > end;
        if (words) {
            figures = end - writeTo(gc, said.words(), end, line, said.ink(), SMALL) - 10;
        } else if (up) {
            // Its name comes first: for a long one, what is seen beside the list once it is picked is left out.
            double named = x + width(app.name(), NAME) + 10;
            double sizes = Math.max(width("888 MB", SMALL), width(Figures.bytes(app.memory()), SMALL)) + 10;
            String cpu = Figures.percent(app.cores() * 100);
            double percent = Math.max(width(cpu, SMALL), width("100 %", SMALL)) + 10;
            if (named <= end - sizes - percent + 10) {
                writeTo(gc, Figures.bytes(app.memory()), end, line, two ? MapSigns.DIM : MUTED, SMALL);
                figures -= sizes;
            }
            if (named <= figures - percent + 10) {
                writeTo(gc, cpu, figures, line, TEXT, SMALL);
                figures -= percent;
            }
        } else if (!two) {
            String word = width(said.words(), SMALL) + width(app.name(), NAME) + 10 < end - x ? said.words() : AppWords.state(app);
            figures = end - writeTo(gc, word, end, line, AppWords.ink(state), SMALL) - 10;
        }
        String name = cut(app.name(), NAME, figures - x);
        write(gc, name, x, line, state == App.State.STOPPED ? MUTED : ink, NAME);
        if (two) {
            double low = y + 31;
            double graph = up ? PAST * 4 : 0;
            if (up) {
                List<ProcessHistory.Sample> past = history.of(app);
                double most = past.stream().mapToDouble(ProcessHistory.Sample::cpu).max().orElse(0);
                AppPicture.bars(gc, AppPicture.cpu(past), end - graph + 1, low, graph, Math.max(25, most), MapSigns.CYAN);
            }
            write(gc, cut(said.words(), SMALL, end - (up ? graph + 10 : 0) - x), x, low, said.ink(), SMALL);
        } else if (up && !words && !said.ink().equals(MUTED)) {
            write(gc, said.words(), x + width(name, NAME) + 10, line, said.ink(), SMALL);
        }
    }

    /** The port it answers on, in the wall; a mark on the wall for one without. */
    private void socket(GraphicsContext gc, App app, double y, boolean on) {
        int port = !app.ports().isEmpty() ? app.ports().get(0).port()
                : app.processes().stream().mapToInt(AppProcess::envPort).max().orElse(0);
        if (port <= 0) {
            gc.setFill(WELL);
            gc.fillOval(WALL - 4.5, y - 4.5, 9, 9);
            gc.setStroke(lives.falling(app, Instant.now()) ? MapSigns.ALERT : app.online() > 0 ? MapSigns.DIM
                    : AppWords.ink(app.state()));
            gc.setLineWidth(1.1);
            gc.strokeOval(WALL - 3.5, y - 3.5, 7, 7);
            return;
        }
        Color colour = app.ports().isEmpty() ? MUTED : ports.getOrDefault(port, MapSigns.DIM);
        MapSigns.socketWell(gc, WALL, y);
        MapSigns.socket(gc, String.valueOf(port), WALL, y, colour, false, on);
    }

    /** How busy the machine is, and the part of the application that is picked. */
    private void machine(GraphicsContext gc, double w, App picked) {
        List<Double> loads = report.coreLoads();
        int cores = report.cores();
        double busy = loads.isEmpty() ? -1 : loads.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double its = picked == null || cores == 0 ? 0 : picked.cores() / cores;
        double label = Math.max(width(t("processor"), SMALL), width(t("memory"), SMALL)) + 12;
        String all = cores == 0 ? "" : cores == 1 ? t("1 core") : t("{0} cores", cores);
        String total = report.memoryTotal() <= 0 ? "" : t("of {0}", Figures.bytes(report.memoryTotal()));
        double values = Math.max(width("100 %", SMALL), width("88.8 GB", SMALL)) + 10;
        double ofs = Math.max(width(all, SMALL), width(total, SMALL)) + 10;
        double graph = w - 5 - label - values - ofs;
        Figures.gauge(gc, t("processor"), 14, label, graph, busy, its, busy < 0 ? "…" : Figures.percent(busy * 100), values, all, w);
        Figures.gauge(gc, t("memory"), 36, label, graph, report.memoryTotal() <= 0 ? -1 : report.memoryUsed()
                / (double) report.memoryTotal(), picked == null || report.memoryTotal() <= 0 ? 0 : picked.memory()
                / (double) report.memoryTotal(), report.memoryTotal() <= 0 ? "…" : Figures.bytes(report.memoryUsed()), values,
                total, w);
    }
}
