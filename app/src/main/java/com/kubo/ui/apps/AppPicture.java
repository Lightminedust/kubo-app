package com.kubo.ui.apps;

import static com.kubo.i18n.Words.t;

import com.kubo.model.apps.AfterRestart;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.ui.Figures;
import com.kubo.ui.LifeLine;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.Stop;
import com.kubo.ui.network.RoadPicture;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.stream.Stream;

/** An application where it stands: who comes to it, its processes in its cabinet, what it calls, and under them its life. */
final class AppPicture extends RoadPicture {

    /** What a word of the picture does. */
    interface Hands {
        void saveList();

        /** Starts PM2 with the server, or not any more. */
        void boot();

        /** Changes how many processes it runs. */
        void workers();

        void open(String url);

        /** Goes to another application. */
        void pick(String key);

        /** Shows what one of its processes writes. */
        void process(int number);

        /** Reads as root what the account may not see, or null when that would say nothing more. */
        default Runnable root() {
            return null;
        }
    }

    /** What is told of each process: less when there are many. */
    private enum Detail { WHOLE, SHORT, SHARES }

    private App app;
    private AppsReport report = AppsReport.EMPTY;
    private Lives lives = Lives.NONE;
    private Hands hands;
    private ProcessHistory history = new ProcessHistory();
    private int written = -1;

    /**
     * @param road    the way to it, null while the network is not read
     * @param reading true while it is being read, or about to be
     * @param written the process whose log is shown under the picture, -1 when they all write in the same one
     * @param acts    what the words do, null to only look
     */
    void show(AppsReport read, App chosen, Lives heard, AppRoad road, boolean reading, ProcessHistory history, int written,
              Hands acts) {
        report = read;
        app = chosen;
        lives = heard == null ? Lives.NONE : heard;
        hands = acts;
        road(road, reading);
        this.history = history;
        this.written = written;
        paint();
    }

    private App app() {
        return app;
    }

    private AppsReport report() {
        return report;
    }

    private Hands hands() {
        return hands;
    }

    // What it is

    @Override
    protected boolean here() {
        return app != null;
    }

    @Override
    protected List<Integer> held() {
        return app.ports().stream().map(App.Listening::port).toList();
    }

    @Override
    protected int given() {
        return app.processes().stream().map(AppProcess::envPort).filter(port -> port > 0).findFirst().orElse(0);
    }

    /** Supervisor's programs belong to others, whose ports only root sees. */
    @Override
    protected boolean silent() {
        return road() != null && road().ports().isEmpty() && app.ports().isEmpty() && app.online() > 0
                && app.manager() == Manager.PM2;
    }

    @Override
    protected Color ink() {
        return falling() ? MapSigns.ALERT : app.state() == App.State.UP ? MapSigns.DIM : AppWords.ink(app.state());
    }

    @Override
    protected double edge() {
        return app.state() == App.State.UP && !falling() ? 0.5 : 0.9;
    }

    private boolean falling() {
        return lives.falling(app, Instant.now());
    }

    @Override
    protected Runnable to(Stop stop) {
        return hands != null && !stop.key().isEmpty() && !stop.key().equals(app.key()) && report.apps().stream()
                .anyMatch(one -> one.key().equals(stop.key())) ? () -> hands.pick(stop.key()) : null;
    }

    @Override
    protected Consumer<String> opens() {
        return hands == null ? null : hands::open;
    }

    @Override
    protected Runnable root() {
        return hands == null ? null : hands.root();
    }

    private Detail detail(double wide) {
        int count = app.processes().size();
        return count <= 6 ? Detail.WHOLE : count <= 16 && wide >= 230 ? Detail.SHORT : Detail.SHARES;
    }

    /** Whether it is one process that does not run: there is nothing to say of it but that. */
    private boolean still() {
        return app.processes().size() == 1 && app.online() == 0;
    }

    @Override
    protected double inside(double wide) {
        int count = app.processes().size();
        return switch (detail(wide)) {
            case WHOLE -> still() ? NEXT : count == 1 ? 2 * NEXT : (app.online() > 0 ? 16 : 0) + count * ROW;
            case SHORT -> (count + 1) / 2 * ROW;
            case SHARES -> 2 * NEXT + 16;
        };
    }

    // Its life

    /** What is told of it, with its last start when the journal does not go that far. */
    private AppLife told(int most) {
        AppLife life = lives.of(app);
        Instant since = app.processes().stream().filter(AppProcess::online).map(AppProcess::since)
                .filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
        if (since == null) {
            return life.told(most);
        }
        LocalDateTime started = lives.local(since);
        Moment last = life.moments().isEmpty() ? null : life.moments().get(life.moments().size() - 1);
        if (last != null && !last.last().isBefore(started.minusMinutes(1))) {
            return life.told(most);
        }
        List<Moment> all = new ArrayList<>(life.moments());
        all.add(new Moment(Kind.STARTED, started, started, 1, 1, 0, "", true));
        return new AppLife(all, life.cut()).told(most);
    }

    private LifeLine.Life life(int most) {
        LocalDateTime now = lives.clock(Instant.now());
        AppLife told = told(most);
        List<LifeLine.Mark> marks = new ArrayList<>();
        for (Moment moment : told.moments()) {
            marks.add(AppWords.mark(moment, told.cut() && marks.isEmpty(), app.manager().word(), now));
        }
        Moment last = told.moments().isEmpty() ? null : told.moments().get(told.moments().size() - 1);
        return new LifeLine.Life(marks, told.cut(), falling() ? t("falls again and again") : since(last, now), falling()
                ? MapSigns.ALERT : app.online() > 0 ? app.state() == App.State.UP ? MapSigns.GREEN : MapSigns.AMBER
                : AppWords.ink(app.state()), app.online() > 0, List.of(restart()));
    }

    /** How it has been since the last thing that happened. */
    private String since(Moment last, LocalDateTime now) {
        String time = last == null ? "" : Figures.lasted(Duration.between(last.last(), now));
        return switch (app.state()) {
            case UP, PARTLY -> time.isEmpty() ? AppWords.state(app) : t("running for {0}", time);
            case FAILED -> time.isEmpty() || last.up() ? AppWords.state(app) : t("down for {0}", time);
            // That it is stopped is written under the mark it starts from.
            case STOPPED -> time.isEmpty() || last.up() ? AppWords.state(app) : t("for {0}", time);
            case MOVING -> AppWords.state(app);
        };
    }

    /** What becomes of it when the server restarts. */
    private LifeLine.Fate restart() {
        AfterRestart then = AfterRestart.of(app, report, lives);
        String note = then.fate() == AfterRestart.Fate.UNKNOWN && app.manager() == Manager.SUPERVISOR ? t("needs root") : "";
        String verb = switch (then.cure()) {
            case NONE -> "";
            case SAVE -> t("save the list");
            case BOOT -> t("start pm2 at boot");
        };
        return new LifeLine.Fate(t("if the server restarts"), AppWords.sign(then.fate()), AppWords.ink(app, then),
                AppWords.after(app, then), note, verb, hands == null ? null : then.cure() == AfterRestart.Cure.SAVE
                ? hands::saveList : hands::boot);
    }

    @Override
    protected double under() {
        return LifeLine.tall(life(LifeLine.MOST));
    }

    @Override
    protected void under(GraphicsContext gc, double left, double right, double top, double t) {
        LifeLine.draw(this, gc, this::life, left, right, top, t);
    }

    // Its cabinet

    @Override
    protected void title(GraphicsContext gc, double x, double y, double wide) {
        Color ink = ink();
        int count = app.processes().size();
        boolean changes = hands != null && app.manager() == Manager.PM2 && app.cluster() && app.online() > 0;
        String many = count > 1 || changes ? AppWords.processes(count) : "";
        // Its name is written whole: how many processes it has is seen under it, and goes first.
        double beside = changes ? width(t("change"), SMALL) + 14 : 0;
        Font type = Stream.of(TITLE, NAME, SMALL).filter(font -> width(app.name(), font) <= wide - 32).findFirst().orElse(SMALL);
        double named = width(app.name(), type);
        if (!many.isEmpty() && named + width(many, SMALL) + 14 + beside > wide - 32) {
            many = "";
        }
        changes &= named + beside <= wide - 32;
        double says = (many.isEmpty() ? 0 : width(many, SMALL) + 14) + (changes ? beside : 0);
        String title = cut(app.name(), type, wide - 32 - says);
        double at = x + 16;
        gc.setFill(WELL);
        gc.fillRect(at - 6, y - 9, width(title, type) + 12 + says, 19);
        at += write(gc, title, at, y, app.state() == App.State.UP ? TEXT : ink, type) + 14;
        if (!many.isEmpty()) {
            at += write(gc, many, at, y, MUTED, SMALL) + 14;
        }
        if (changes) {
            verb(gc, t("change"), at, y, MapSigns.CYAN, hands::workers);
        }
    }

    @Override
    protected void inside(GraphicsContext gc, double left, double right, double y, double wide) {
        switch (detail(wide)) {
            case WHOLE -> {
                if (still()) {
                    write(gc, AppWords.status(app.first()), left, y + NEXT / 2 - 2, ink(), HEADING);
                } else if (app.processes().size() == 1) {
                    alone(gc, app.first(), left, right, y);
                } else {
                    rows(gc, left, right, y);
                }
            }
            case SHORT -> pairs(gc, left, right, y);
            case SHARES -> shares(gc, left, right, y);
        }
    }

    /** What was taken of the processor at each reading. */
    static double[] cpu(List<ProcessHistory.Sample> past) {
        return past.stream().mapToDouble(ProcessHistory.Sample::cpu).toArray();
    }

    /** One process: what it takes of the processor and of the memory, each with its last minutes. */
    private void alone(GraphicsContext gc, AppProcess process, double left, double right, double y) {
        long limit = process.rules().memory();
        long total = limit > 0 ? limit : report().memoryTotal();
        double share = total <= 0 ? 0 : process.memory() / (double) total;
        takes(gc, left, right, y, cpu(history.of(app(), process)), Figures.percent(process.cpu()), t("of one core"), share,
                limit > 0 && share > 0.85 ? MapSigns.AMBER : MapSigns.CYAN, Figures.bytes(process.memory()), total <= 0 ? ""
                : limit > 0 ? t("restarts at {0}", Figures.bytes(limit)) : t("of {0}", Figures.bytes(total)));
    }

    /** Each process on its line. */
    private void rows(GraphicsContext gc, double left, double right, double y) {
        List<AppProcess> all = app().processes();
        double number = all.stream().mapToDouble(one -> width("#" + one.number(), SMALL)).max().orElse(0) + 10;
        double percents = width("100 %", SMALL) + 10;
        double sizes = Math.max(all.stream().mapToDouble(one -> width(Figures.bytes(one.memory()), SMALL)).max().orElse(0),
                width(t("memory"), SMALL)) + 14;
        double graph = right - left - number - percents - sizes;
        if (app().online() > 0) {
            // Over its graph, or over its figures when there is no room for one.
            double cpu = left + number + graph + percents;
            write(gc, t("processor"), graph < SHORTEST ? cpu - width(t("processor"), SMALL) : left + number, y + 6, MUTED, SMALL);
            writeTo(gc, t("memory"), right, y + 6, MUTED, SMALL);
        }
        double line = y + (app().online() > 0 ? 16 : 0) + ROW / 2;
        for (AppProcess process : all) {
            boolean hot = pickable(gc, process, left - 5, line - ROW / 2, right - left + 10, ROW);
            Color ink = AppWords.ink(process);
            write(gc, "#" + process.number(), left, line, process.online() ? hot ? TEXT : MapSigns.DIM : ink, SMALL);
            if (process.online()) {
                double[] past = cpu(history.of(app(), process));
                bars(gc, past, left + number, line, graph, cap(past), MapSigns.CYAN);
                writeTo(gc, Figures.percent(process.cpu()), left + number + graph + percents, line, TEXT, SMALL);
                writeTo(gc, Figures.bytes(process.memory()), right, line, TEXT, SMALL);
            } else {
                write(gc, AppWords.status(process), left + number, line, ink, SMALL);
            }
            line += ROW;
        }
    }

    /** The same on two columns, without what is past. */
    private void pairs(GraphicsContext gc, double left, double right, double y) {
        List<AppProcess> all = app().processes();
        int half = (all.size() + 1) / 2;
        double wide = (right - left - 18) / 2;
        for (int i = 0; i < all.size(); i++) {
            AppProcess process = all.get(i);
            double x = left + (i < half ? 0 : wide + 18);
            double line = y + (i % half) * ROW + ROW / 2;
            boolean hot = pickable(gc, process, x - 5, line - ROW / 2, wide + 10, ROW);
            double end = x + wide;
            write(gc, "#" + process.number(), x, line, process.online() ? hot ? TEXT : MapSigns.DIM : AppWords.ink(process), SMALL);
            if (!process.online()) {
                write(gc, AppWords.status(process), x + 30, line, AppWords.ink(process), SMALL);
                continue;
            }
            double memory = writeTo(gc, Figures.bytes(process.memory()), end, line, TEXT, SMALL);
            double sizes = Math.max(memory, width("888 MB", SMALL));
            writeTo(gc, Figures.percent(process.cpu()), end - sizes - 10, line, TEXT, SMALL);
            double graph = wide - sizes - 10 - width("100 %", SMALL) - 8 - 30;
            if (graph > 18) {
                gc.setFill(RULE);
                gc.fillRect(x + 30, Math.round(line) - 1, graph, 3);
                gc.setFill(MapSigns.CYAN);
                gc.fillRect(x + 30, Math.round(line) - 1, Math.max(1, graph * clamp(process.cpu() / 100, 0, 1)), 3);
            }
        }
    }

    /** Too many for a line each: a bar for each, side by side, for the processor and for the memory. */
    private void shares(GraphicsContext gc, double left, double right, double y) {
        List<AppProcess> all = app().processes();
        double label = Math.max(width(t("processor"), SMALL), width(t("memory"), SMALL)) + 12;
        double values = Math.max(width(Figures.percent(888), NAME), width(Figures.bytes(app().memory()), NAME)) + 12;
        double graph = right - left - label - values;
        double each = Math.max(2, Math.min(14, Math.floor(graph / all.size())));
        double thick = each > 4 ? each - 2 : each - 1;
        double cpu = Math.max(25, all.stream().mapToDouble(AppProcess::cpu).max().orElse(0));
        double memory = Math.max(1, all.stream().mapToLong(AppProcess::memory).max().orElse(1));
        double first = Math.round(y + NEXT / 2) + 7;
        double second = first + NEXT;
        AppProcess looked = null;
        for (int i = 0; i < all.size(); i++) {
            AppProcess process = all.get(i);
            double x = Math.round(left + label) + i * each;
            boolean hot = hit(x, y, each, 2 * NEXT, hands() == null || written < 0 ? null
                    : () -> hands().process(process.number()));
            if (hot || process.number() == written) {
                gc.setFill(PICKED);
                gc.fillRect(x - 1, y, thick + 2, 2 * NEXT);
            }
            Color ink = process.online() ? MapSigns.CYAN : AppWords.ink(process);
            gc.setFill(faded(ink, hot || process.number() == written ? 1 : 0.6));
            double busy = process.online() ? Math.max(1, Math.round(17 * process.cpu() / cpu)) : 17;
            gc.fillRect(x, first - busy, thick, busy);
            if (process.online()) {
                double holds = Math.max(1, Math.round(17 * process.memory() / memory));
                gc.fillRect(x, second - holds, thick, holds);
            }
            looked = hot ? process : looked;
        }
        write(gc, t("processor"), left, first - 7, MUTED, SMALL);
        write(gc, t("memory"), left, second - 7, MUTED, SMALL);
        // What is under the pointer, or all of them.
        double wide = all.size() * each;
        double end = left + label + wide + values;
        boolean one = looked != null;
        if (!one || looked.online()) {
            writeTo(gc, Figures.percent(one ? looked.cpu() : app().cores() * 100), end, first - 7, TEXT, NAME);
            writeTo(gc, Figures.bytes(one ? looked.memory() : app().memory()), end, second - 7, TEXT, NAME);
        } else {
            writeTo(gc, AppWords.status(looked), end, first - 7, AppWords.ink(looked), SMALL);
        }
        double low = second + 11;
        String from = "#" + all.get(0).number();
        String to = "#" + all.get(all.size() - 1).number();
        if (one) {
            String its = "#" + looked.number();
            double x = left + label + all.indexOf(looked) * each + thick / 2 - width(its, SMALL) / 2;
            write(gc, its, clamp(x, left + label, left + label + wide - width(its, SMALL)), low, TEXT, SMALL);
        } else {
            write(gc, from, left + label, low, MUTED, SMALL);
            writeTo(gc, to, left + label + wide, low, MUTED, SMALL);
        }
    }

    /** The line of a process, which shows what it writes. True under the pointer. */
    private boolean pickable(GraphicsContext gc, AppProcess process, double x, double y, double wide, double tall) {
        boolean hot = hands() != null && written >= 0 && hit(x, y, wide, tall, () -> hands().process(process.number()));
        if (process.number() == written || hot) {
            gc.setFill(process.number() == written ? PICKED : HOVER);
            gc.fillRoundRect(x, y + 1, wide, tall - 2, 4, 4);
        }
        return hot;
    }
}
