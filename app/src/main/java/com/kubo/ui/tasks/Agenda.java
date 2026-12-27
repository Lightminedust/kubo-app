package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ClickMap;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The scheduled tasks in the order of time. What is wrong comes first, with the reason in words; then a line that starts
 * now, on the clock of the server, with each task on it at the hour it runs next. What runs all day long says how often
 * instead. What the system looks after by itself is one line, opened when asked for.
 */
final class Agenda extends ClickMap {

    /** Where a task is said, in the order they come. */
    private enum Part { STOPPED, WRONG, NOW, ALL_DAY, TODAY, TOMORROW, LATER, BOOT, OFF, SYSTEM }

    private enum Kind { HEADING, CLOCK, ROW, SYSTEM, CLOSED, NOTHING }

    /** One piece of the list, from the top of the whole picture. */
    private record Piece(Kind kind, Part part, Task task, double top, double tall) {
        double middle() {
            return top + tall / 2;
        }
    }

    /** The line of time, and where the names start after it. */
    private static final double LINE = 52;
    private static final double NAMES = LINE + 15;
    private static final double TWO = 42;
    private static final double ONE = 25;
    private static final double TITLE = 27;
    private static final int TICKS = 9;

    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private Supplier<Instant> clock = Instant::now;
    private List<Piece> pieces = List.of();
    private double tall;
    private String chosen = "";
    /** Where the list was when the chosen one was last brought in sight: anywhere else, somebody moved it since. */
    private double left = -1;
    private double high;
    private String wanted = "";
    private boolean brief;
    private boolean open;
    private Consumer<Task> onSelect = task -> {
    };
    private BiConsumer<Task, double[]> onMenu;
    private Runnable onCron;
    private Runnable onRoot;
    private Runnable onNew;

    Agenda() {
        super(false);
    }

    /** The short one: a line for each, and nothing of what the system does for itself. */
    Agenda brief() {
        brief = true;
        return this;
    }

    void setOnSelect(Consumer<Task> onSelect) {
        this.onSelect = onSelect;
    }

    /** Called with the task and where on the screen the right click was. */
    void setOnMenu(BiConsumer<Task, double[]> onMenu) {
        this.onMenu = onMenu;
    }

    /** Starts cron, or puts it in, when nothing runs because of it. */
    void setOnCron(Runnable onCron) {
        this.onCron = onCron;
    }

    /** Reads again as root, for a log this account may not read. Null when it would change nothing. */
    void setOnRoot(Runnable onRoot) {
        this.onRoot = onRoot;
        arrange();
        paint();
    }

    void setOnNew(Runnable onNew) {
        this.onNew = onNew;
    }

    /** Only those with these words in their name, in what they run or in who they run as. */
    void find(String words) {
        wanted = words == null ? "" : words.strip().toLowerCase(Locale.ROOT);
        arrange();
        if (wanted.isEmpty()) {
            see();
        } else {
            // The first ones found are the ones to see.
            scrollTo(0);
            left = -1;
        }
        paint();
    }

    /** @param clock the time on the server, now */
    void show(TasksReport read, List<Task> tasks, Supplier<Instant> clock) {
        boolean follows = follows();
        this.report = read;
        this.tasks = tasks;
        this.clock = clock;
        arrange();
        if (follows) {
            see();
        }
        paint();
    }

    void choose(String key) {
        if (key.equals(chosen)) {
            return;
        }
        chosen = key;
        Task task = tasks.stream().filter(one -> one.key().equals(key)).findFirst().orElse(null);
        if (task != null && !open && part(task) == Part.SYSTEM) {
            open = true;
            arrange();
        }
        see();
        paint();
    }

    /** The same, at another moment. */
    void tick() {
        paint();
    }

    /** The first there is to look at, what is wrong before the rest; null when there are only those of the system. */
    static Task first(TasksReport report, List<Task> tasks) {
        Agenda agenda = new Agenda();
        agenda.show(report, tasks, report::now);
        return agenda.pieces.stream().filter(piece -> piece.kind() == Kind.ROW).map(Piece::task).findFirst().orElse(null);
    }

    /** Those to look at, the worst first. What is wrong with cron itself is not theirs. */
    static List<Task> wrong(List<Task> tasks) {
        return tasks.stream().filter(task -> !task.off() && task.trouble() != null
                && task.trouble().kind() != Trouble.Kind.CRON_STOPPED).sorted(worst()).toList();
    }

    private static Comparator<Task> worst() {
        return Comparator.comparing((Task task) -> task.trouble().kind()).thenComparing(Task::title);
    }

    /** Whether the list is where it was left for the chosen one, which stays in sight then whatever is read again. */
    private boolean follows() {
        return offset() == left;
    }

    /** Brings the chosen one in sight; before the list has a height, once it has one. */
    private void see() {
        for (Piece piece : pieces) {
            if (getHeight() > 0 && piece.kind() == Kind.ROW && piece.task().key().equals(chosen)) {
                reveal(piece.top() - TITLE, piece.top() + piece.tall() + 8);
            }
        }
        left = offset();
    }

    @Override
    protected void layoutChildren() {
        if (getHeight() != high) {
            high = getHeight();
            if (follows()) {
                see();
            }
        }
        super.layoutChildren();
    }

    // Where each one is

    private Part part(Task task) {
        Trouble trouble = task.trouble();
        if (!task.off() && trouble != null) {
            if (trouble.kind() != Trouble.Kind.CRON_STOPPED) {
                return Part.WRONG;
            }
            return task.system() ? Part.SYSTEM : Part.STOPPED;
        }
        if (task.system()) {
            return Part.SYSTEM;
        }
        if (task.off()) {
            return Part.OFF;
        }
        if (task.state() == Task.State.RUNNING) {
            return Part.NOW;
        }
        if (task.schedule() != null && task.schedule().atReboot()) {
            return Part.BOOT;
        }
        if (TaskWords.pace(task.schedule()) != null) {
            return Part.ALL_DAY;
        }
        if (task.next() == null) {
            return Part.LATER;
        }
        ZoneId zone = report.zone();
        long away = ChronoUnit.DAYS.between(LocalDate.ofInstant(clock.get(), zone), LocalDate.ofInstant(task.next(), zone));
        return away <= 0 ? Part.TODAY : away == 1 ? Part.TOMORROW : Part.LATER;
    }

    private Comparator<Task> order(Part part) {
        return switch (part) {
            case WRONG -> worst();
            case ALL_DAY -> Comparator.comparing((Task task) -> -task.schedule().perDay()).thenComparing(Task::title);
            case TODAY, TOMORROW, LATER -> Comparator.comparing(Task::next, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(Task::title);
            default -> Comparator.comparing(Task::title);
        };
    }

    private boolean found(Task task) {
        return wanted.isEmpty() || (task.title() + " " + task.command() + " " + task.user()).toLowerCase(Locale.ROOT)
                .contains(wanted);
    }

    private void arrange() {
        Map<Part, List<Task>> parts = new EnumMap<>(Part.class);
        tasks.stream().filter(this::found).forEach(task -> parts.computeIfAbsent(part(task), key -> new ArrayList<>()).add(task));
        parts.forEach((part, all) -> all.sort(order(part)));
        List<Piece> made = new ArrayList<>();
        double y = 2;
        if (report.found().closed() && onRoot != null && wanted.isEmpty()) {
            made.add(new Piece(Kind.CLOSED, null, null, y, ONE));
            y += ONE + 4;
        }
        boolean clocked = false;
        for (Part part : Part.values()) {
            List<Task> all = parts.getOrDefault(part, List.of());
            boolean time = part.ordinal() >= Part.NOW.ordinal() && part.ordinal() <= Part.LATER.ordinal();
            if (time && !clocked && wanted.isEmpty() && report != TasksReport.EMPTY) {
                // The line starts here, whatever there is on it.
                clocked = true;
                y += made.isEmpty() ? 0 : 8;
                made.add(new Piece(Kind.CLOCK, part, null, y, ONE));
                y += ONE + 2;
            }
            if (all.isEmpty()) {
                continue;
            }
            if (part == Part.SYSTEM && made.stream().noneMatch(piece -> piece.kind() == Kind.ROW) && wanted.isEmpty()) {
                // Those of the system are nobody's: there is none yet.
                made.add(new Piece(Kind.NOTHING, null, null, y + 4, ONE));
                y += ONE + 8;
            }
            if (part == Part.SYSTEM) {
                if (!brief) {
                    y += 8;
                    made.add(new Piece(Kind.SYSTEM, part, null, y, ONE));
                    y += ONE;
                }
                if (brief || !open && wanted.isEmpty()) {
                    continue;
                }
            } else if (part != Part.NOW) {
                y += made.isEmpty() || part == Part.ALL_DAY && made.get(made.size() - 1).kind() == Kind.CLOCK ? 0 : 6;
                made.add(new Piece(Kind.HEADING, part, null, y, TITLE));
                y += TITLE;
            }
            for (Task task : all) {
                double each = part == Part.WRONG && !brief ? TWO : ONE;
                made.add(new Piece(Kind.ROW, part, task, y, each));
                y += each;
            }
        }
        if (made.stream().noneMatch(piece -> piece.kind() == Kind.ROW || piece.kind() == Kind.SYSTEM
                || piece.kind() == Kind.NOTHING) && report != TasksReport.EMPTY) {
            y += 6;
            made.add(new Piece(Kind.NOTHING, null, null, y, ONE));
            y += ONE;
        }
        pieces = List.copyOf(made);
        tall = y + 6;
    }

    @Override
    protected double content(double width) {
        return tall;
    }

    @Override
    protected boolean menu(MouseEvent event) {
        double y = event.getY() + offset();
        for (Piece piece : pieces) {
            if (onMenu != null && piece.kind() == Kind.ROW && y >= piece.top() && y < piece.top() + piece.tall()) {
                onSelect.accept(piece.task());
                onMenu.accept(piece.task(), new double[]{event.getScreenX(), event.getScreenY()});
                return true;
            }
        }
        return false;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        Instant now = clock.get();
        spine(gc);
        for (Piece piece : pieces) {
            double y = Math.round(piece.top() - offset());
            if (y + piece.tall() < 0 || y > h) {
                continue;
            }
            switch (piece.kind()) {
                case CLOSED -> closed(gc, y, w);
                case CLOCK -> clock(gc, y + piece.tall() / 2, w, now);
                case HEADING -> title(gc, piece, y + 15, w);
                case SYSTEM -> system(gc, y, w);
                case NOTHING -> nothing(gc, y + ONE / 2, w);
                case ROW -> row(gc, piece, y, w, now);
            }
        }
    }

    /** The line of time, from now to the last task that has an hour. */
    private void spine(GraphicsContext gc) {
        double from = -1;
        double to = -1;
        for (Piece piece : pieces) {
            boolean timed = piece.kind() == Kind.CLOCK || piece.kind() == Kind.ROW && piece.part().ordinal() >= Part.NOW.ordinal()
                    && piece.part().ordinal() <= Part.LATER.ordinal();
            if (timed) {
                from = from < 0 ? piece.middle() : from;
                to = piece.tall() == TWO ? piece.top() + 13 : piece.middle();
            }
        }
        if (to > from) {
            line(gc, LINE, from - offset(), LINE, to - offset(), faded(MapSigns.DIM, 0.22));
        }
    }

    /** The clock of the server, where the line starts, and the time here when it is not the same. */
    private void clock(GraphicsContext gc, double y, double w, Instant now) {
        ZoneId zone = report.zone();
        writeTo(gc, TaskWords.clock(now, zone), LINE - 11, y, MapSigns.CYAN, NAME);
        gc.setFill(MapSigns.CYAN);
        gc.fillPolygon(new double[]{LINE - 4, LINE + 4, LINE}, new double[]{y - 4, y - 4, y + 3}, 3);
        String zoned = t("now on the server, {0}", TaskWords.zone(zone));
        String yours = TaskWords.yours(now, zone);
        double end = w - 6;
        if (!yours.isEmpty()) {
            end -= writeTo(gc, t("here {0}", yours), end, y, MUTED, SMALL) + 10;
        }
        double from = NAMES + write(gc, width(zoned, SMALL) <= end - NAMES ? zoned : TaskWords.zone(zone), NAMES, y, MUTED, SMALL) + 9;
        if (end - from > 8) {
            line(gc, from, y, end, y, faded(MapSigns.CYAN, 0.25));
        }
    }

    private void title(GraphicsContext gc, Piece piece, double y, double w) {
        String name = switch (piece.part()) {
            case STOPPED -> report.host().daemon() == TasksReport.Daemon.ABSENT ? t("cron is not installed") : t("cron is stopped");
            case WRONG -> t("to look at");
            case ALL_DAY -> t("all day long");
            case TODAY -> t("today");
            case TOMORROW -> t("tomorrow");
            case LATER -> t("later");
            case BOOT -> t("when the server starts");
            case OFF -> t("paused");
            default -> "";
        };
        boolean bad = piece.part() == Part.WRONG || piece.part() == Part.STOPPED;
        boolean timed = piece.part().ordinal() >= Part.NOW.ordinal() && piece.part().ordinal() <= Part.LATER.ordinal();
        double x = timed ? NAMES : 0;
        if (piece.part() == Part.STOPPED && onCron != null) {
            String cure = report.host().daemon() == TasksReport.Daemon.ABSENT ? t("install it") : t("start it");
            double wide = width(cure, SMALL);
            verb(gc, cure, w - 6 - wide, y, MapSigns.CYAN, onCron);
            write(gc, name, x, y, MapSigns.ALERT, HEADING);
            line(gc, x + width(name, HEADING) + 9, y, w - 6 - wide - 10, y, RULE);
            return;
        }
        heading(gc, name, bad ? MapSigns.ALERT : timed ? MUTED : MapSigns.DIM, "", x, w - 6, y);
    }

    private void closed(GraphicsContext gc, double y, double w) {
        String cure = t("read as root");
        double wide = width(cure, SMALL);
        verb(gc, cure, w - 6 - wide, y + ONE / 2, MapSigns.CYAN, onRoot);
        write(gc, cut(t("how they went: needs root"), SMALL, w - wide - 24), 0, y + ONE / 2, MapSigns.AMBER, SMALL);
    }

    private void system(GraphicsContext gc, double y, double w) {
        long count = tasks.stream().filter(this::found).filter(task -> part(task) == Part.SYSTEM).count();
        String many = count == 1 ? t("1 of the system") : t("{0} of the system", count);
        String word = open ? t("hide") : t("show");
        double wide = width(word, SMALL);
        double end = w - 6;
        if (wanted.isEmpty()) {
            verb(gc, word, end - wide, y + ONE / 2, MapSigns.CYAN, () -> {
                open = !open;
                arrange();
                paint();
            });
            end -= wide + 10;
        }
        double from = write(gc, many, 0, y + ONE / 2, MUTED, SMALL) + 9;
        line(gc, from, y + ONE / 2, end, y + ONE / 2, RULE);
    }

    private void nothing(GraphicsContext gc, double y, double w) {
        double wide = write(gc, wanted.isEmpty() ? t("no task yet") : t("nothing with these words"), NAMES, y, MUTED, SMALL);
        if (wanted.isEmpty() && onNew != null) {
            verb(gc, t("new task"), NAMES + wide + 16, y, MapSigns.CYAN, onNew);
        }
    }

    private void row(GraphicsContext gc, Piece piece, double y, double w, Instant now) {
        Task task = piece.task();
        boolean on = task.key().equals(chosen);
        boolean hot = hit(0, y, w - 5, piece.tall(), () -> onSelect.accept(task));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(0, y, w - 5, piece.tall());
        }
        if (on) {
            gc.setFill(MapSigns.CYAN);
            gc.fillRect(w - 6.5, y + 3, 2, piece.tall() - 6);
        }
        boolean two = piece.tall() == TWO;
        double line = two ? y + 14 : y + piece.tall() / 2;
        boolean dim = piece.part() == Part.SYSTEM || piece.part() == Part.OFF;
        Label label = label(piece, now);
        writeTo(gc, label.words(), LINE - 11, line, label.ink(), SMALL);
        mark(gc, task, LINE, line);

        double end = w - 16;
        double ticks = ticks(gc, task, end, line);
        double room = end - (ticks > 0 ? ticks + 10 : 0);
        String running = task.state() == Task.State.RUNNING && task.last() != null
                ? TaskWords.left(Duration.between(task.last().at(), now)) : "";
        String name = cut(task.title(), NAME, room - NAMES);
        double after = NAMES + write(gc, name, NAMES, line, dim ? MUTED : TEXT, NAME);
        Trouble trouble = task.off() || piece.part() == Part.STOPPED ? null : task.trouble();
        String said = trouble != null ? TaskWords.trouble(trouble, task, now, report.zone()) : piece.part() == Part.NOW
                ? t("running for {0}", running) : TaskWords.when(task, report);
        if (trouble != null && width(said, SMALL) > w - 16 - NAMES) {
            said = TaskWords.brief(trouble, task, now, report.zone());
        }
        Color ink = trouble != null ? TaskInk.of(trouble) : piece.part() == Part.NOW ? MapSigns.CYAN : MUTED;
        if (two) {
            write(gc, cut(said, SMALL, w - 16 - NAMES), NAMES, y + 30, ink, SMALL);
        } else if (width(said, SMALL) <= room - after - 10) {
            // Half a sentence helps nobody: it is said in full once the task is picked.
            write(gc, said, after + 10, line, ink, SMALL);
        }
    }

    private record Label(String words, Color ink) {
    }

    /** What stands before the line: when it runs next, how often, when it went wrong, or that it never does. */
    private Label label(Piece piece, Instant now) {
        Task task = piece.task();
        ZoneId zone = report.zone();
        Trouble trouble = task.trouble();
        if (piece.part() == Part.STOPPED) {
            // Its heading says why, once for all of them.
            return new Label("", MUTED);
        }
        if (piece.part() == Part.WRONG && trouble.weight() == Trouble.Weight.NEVER) {
            return new Label(t("never"), MapSigns.ALERT);
        }
        Run last = task.runs().isEmpty() ? null : task.runs().get(task.runs().size() - 1);
        if (piece.part() == Part.WRONG && last != null && (last.bad() || last.result() == Run.Result.RUNNING)) {
            return new Label(near(last.at(), now, zone), TaskInk.of(trouble));
        }
        if (task.off() || piece.part() == Part.BOOT) {
            return new Label("", MUTED);
        }
        String pace = TaskWords.pace(task.schedule());
        if (piece.part() == Part.NOW) {
            return new Label(task.last() == null ? "" : near(task.last().at(), now, zone), MapSigns.CYAN);
        }
        return new Label(pace != null ? pace : task.next() == null ? "" : near(task.next(), now, zone),
                piece.part() == Part.SYSTEM ? MUTED : piece.part() == Part.WRONG ? TaskInk.of(trouble) : MapSigns.DIM);
    }

    /** The hour when it is today or tomorrow, the day when it is further. */
    private static String near(Instant at, Instant now, ZoneId zone) {
        long away = ChronoUnit.DAYS.between(LocalDate.ofInstant(now, zone), LocalDate.ofInstant(at, zone));
        return away == 0 || away == 1 ? TaskWords.clock(at, zone) : TaskWords.date(at, zone);
    }

    /** How it went last, by its shape and by its colour. */
    static void mark(GraphicsContext gc, Task task, double x, double y) {
        Color colour = TaskInk.of(task);
        gc.setFill(WELL);
        gc.fillOval(x - 6, y - 6, 12, 12);
        gc.setLineDashes();
        gc.setLineWidth(1.3);
        gc.setStroke(colour);
        switch (task.state()) {
            case NEVER, FAILED -> stop(gc, x, y, colour);
            case MISSED -> {
                gc.setLineDashes(2, 2);
                gc.strokeOval(x - 3.5, y - 3.5, 7, 7);
                gc.setLineDashes();
            }
            case RUNNING -> {
                gc.setFill(colour);
                gc.fillOval(x - 2.5, y - 2.5, 5, 5);
                gc.strokeOval(x - 5, y - 5, 10, 10);
            }
            case OK -> {
                gc.setFill(colour);
                gc.fillOval(x - 3.5, y - 3.5, 7, 7);
            }
            case STARTED -> gc.strokeOval(x - 3.5, y - 3.5, 7, 7);
            case WAITING -> {
                gc.setLineWidth(1);
                gc.strokeOval(x - 2.5, y - 2.5, 5, 5);
            }
            case OFF -> {
                gc.strokeLine(x - 2, y - 3.5, x - 2, y + 3.5);
                gc.strokeLine(x + 2, y - 3.5, x + 2, y + 3.5);
            }
        }
    }

    /** Its last runs, the newest on the right, each in the colour of how it went. Gives back how wide they are. */
    private double ticks(GraphicsContext gc, Task task, double end, double y) {
        List<Run> runs = task.runs();
        if (runs.isEmpty()) {
            return 0;
        }
        List<Run> last = runs.subList(Math.max(0, runs.size() - TICKS), runs.size());
        double x = end - last.size() * 4 + 1;
        for (Run run : last) {
            Color colour = TaskInk.of(run.result());
            double top = Math.round(y) - 4;
            if (run.ran()) {
                gc.setFill(run.result() == Run.Result.STARTED ? faded(colour, 0.45) : colour);
                gc.fillRect(x, top, 2, 9);
            } else {
                gc.setFill(colour);
                gc.fillRect(x, top, 2, 2);
                gc.fillRect(x, top + 7, 2, 2);
            }
            x += 4;
        }
        return last.size() * 4;
    }
}
