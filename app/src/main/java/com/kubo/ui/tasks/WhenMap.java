package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ClickMap;
import com.kubo.ui.MapSigns;
import com.kubo.ui.tasks.When.Pace;
import com.kubo.ui.tasks.When.Row;
import javafx.geometry.Orientation;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Where the moment of a task is picked: a cell for each day, each hour and each minute, lit when it runs then. A click
 * moves it, a drag takes several, and the clock beside them says what it comes to. A dot in an hour is another task of the
 * server that runs in it.
 */
final class WhenMap extends ClickMap {

    private record Cell(Row row, int value, double x, double y, double wide) {
    }

    private static final double LEFT = 58;
    private static final double RADIUS = 50;
    /** What the clock takes on the right. */
    private static final double SIDE = 2 * RADIUS + 44;
    private static final double TOP = 36;
    private static final double CELL = 23;
    private static final double ROW = 33;
    /** The numbers under the minutes. */
    private static final double RULER = 12;
    private static final int DOTS = 4;

    private final Supplier<Instant> clock;
    private final TasksReport report;
    private final List<Task> others;
    /** What the crontab sets for the line, and the clock its hours are on: null when nobody here knows it. */
    private Map<String, String> settings = Map.of();
    private ZoneId zone;
    private final List<Cell> cells = new ArrayList<>();
    private CronSchedule schedule = When.USUAL;
    private Consumer<CronSchedule> onPick = picked -> {
    };
    /** The row where the next click adds one more, null when none does. */
    private Row more;
    private Cell grabbed;
    private Cell last;

    /** @param others the other tasks of the server, to see at what hours it is busy */
    WhenMap(Supplier<Instant> clock, TasksReport report, List<Task> others) {
        super(false);
        this.clock = clock;
        this.report = report;
        this.zone = report.zone();
        this.others = others.stream().filter(task -> !task.off() && task.schedule() != null && !task.schedule().atReboot()
                && TaskWords.pace(task.schedule()) == null).toList();
        setPrefHeight(Region.USE_COMPUTED_SIZE);
        setMinHeight(Region.USE_PREF_SIZE);
        addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            grabbed = event.getButton() == MouseButton.PRIMARY ? cell(event.getX(), event.getY(), null) : null;
            last = grabbed;
        });
        addEventHandler(MouseEvent.MOUSE_DRAGGED, event -> {
            Cell now = grabbed == null || isDisabled() ? null : cell(event.getX(), event.getY(), grabbed.row());
            if (now != null && !now.equals(last)) {
                last = now;
                // A minute slides, the others stretch.
                pick(grabbed.row() == Row.MINUTE ? When.range(schedule, Row.MINUTE, now.value(), now.value())
                        : When.range(schedule, grabbed.row(), grabbed.value(), now.value()));
            }
        });
    }

    /** @param onPick told each time another moment is picked */
    void setOnPick(Consumer<CronSchedule> onPick) {
        this.onPick = onPick;
    }

    /** @param settings what its crontab sets for the line that is written */
    void on(Map<String, String> settings) {
        if (!settings.equals(this.settings)) {
            this.settings = settings;
            zone = report.zone(settings);
            paint();
        }
    }

    void show(CronSchedule schedule) {
        this.schedule = schedule;
        requestLayout();
        paint();
    }

    CronSchedule schedule() {
        return schedule;
    }

    private void pick(CronSchedule picked) {
        schedule = picked;
        requestLayout();
        paint();
        onPick.accept(picked);
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        return content(width);
    }

    @Override
    protected double content(double width) {
        return TOP + Math.max(rows().size() * ROW + RULER, 2 * Dial.reach(RADIUS)) + 40;
    }

    /** The days by their names or by their numbers, whichever it goes by; the months only when it goes by them. */
    private List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        if (schedule.months() != null) {
            rows.add(Row.MONTH);
        }
        boolean dated = !schedule.atReboot() && !When.whole(schedule, Row.DATE);
        if (dated) {
            rows.add(Row.DATE);
        }
        if (!dated || !When.whole(schedule, Row.DAY)) {
            rows.add(Row.DAY);
        }
        rows.add(Row.HOUR);
        rows.add(Row.MINUTE);
        return rows;
    }

    private Cell cell(double x, double y, Row row) {
        for (Cell cell : cells) {
            // Once a row is held, the pointer may leave it above and below.
            boolean across = x >= cell.x() && x < cell.x() + cell.wide();
            if (across && (row == null ? y >= cell.y() && y < cell.y() + CELL : cell.row() == row)) {
                return cell;
            }
        }
        return null;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        cells.clear();
        paces(gc, 11);
        double right = w - SIDE;
        double y = TOP;
        Cell over = null;
        for (Row row : rows()) {
            Cell found = row(gc, row, y, right);
            over = found == null ? over : found;
            y += ROW;
        }
        ruler(gc, y - ROW + CELL + 8, right);

        Instant now = clock.get();
        double cy = TOP + Dial.reach(RADIUS);
        if (zone != null) {
            Dial.draw(gc, w - Dial.reach(RADIUS) - 4, cy, RADIUS, Dial.Face.of(schedule, zone, now, zone));
        }
        double under = TOP + Math.max(rows().size() * ROW + RULER, 2 * Dial.reach(RADIUS)) + 12;
        String said = TaskWords.when(schedule, settings, report);
        boolean timed = !schedule.atReboot() && zone != null;
        List<Instant> next = timed ? schedule.next(now, zone, 3) : List.of();
        double x = write(gc, said, 0, under, timed && next.isEmpty() ? MapSigns.ALERT : TEXT, NAME);
        String yours = next.isEmpty() ? "" : TaskWords.yours(next.get(0), zone);
        if (!yours.isEmpty()) {
            write(gc, t("{0} here", yours), x + 14, under, MapSigns.CYAN, SMALL);
        }
        write(gc, cut(foot(over, next, now), SMALL, w), 0, under + 18, MUTED, SMALL);
    }

    /** What the pointer is on, or the runs to come. */
    private String foot(Cell over, List<Instant> next, Instant now) {
        if (over != null && over.row() == Row.HOUR) {
            List<String> names = in(over.value()).stream().map(Task::title).distinct().toList();
            if (!names.isEmpty()) {
                return t("also at {0} h: {1}", over.value(), String.join(", ", names));
            }
        }
        if (over != null && over.row() == Row.MINUTE) {
            return ":" + String.format(java.util.Locale.ROOT, "%02d", over.value());
        }
        if (schedule.atReboot() || zone == null) {
            return "";
        }
        return next.isEmpty() ? t("this date never comes") : t("then {0}", String.join("  ·  ", next.stream()
                .map(at -> TaskWords.moment(at, now, zone)).toList()));
    }

    /** The other tasks that run in this hour, on one day or another. */
    private List<Task> in(int hour) {
        return others.stream().filter(task -> hours(task).get(hour)).toList();
    }

    /** The hours another task runs in, on the clock of this line. */
    private BitSet hours(Task task) {
        ZoneId own = task.zone(report);
        BitSet hours = task.schedule().hours();
        if (own == null || zone == null || own.equals(zone)) {
            return hours;
        }
        BitSet here = new BitSet();
        LocalDate today = LocalDate.ofInstant(clock.get(), own);
        int minute = task.schedule().minutes().nextSetBit(0);
        hours.stream().forEach(hour -> here.set(today.atTime(hour, minute).atZone(own).withZoneSameInstant(zone).getHour()));
        return here;
    }

    private void paces(GraphicsContext gc, double y) {
        write(gc, Words.context("every", "every"), 0, y, MUTED, SMALL);
        Pace now = When.pace(schedule);
        double x = LEFT;
        for (Pace pace : Pace.values()) {
            String word = word(pace);
            double wide = width(word, SMALL);
            boolean lit = pace == now;
            boolean hot = hit(x - 5, y - 10, wide + 10, 20, () -> {
                more = null;
                pick(When.at(pace, schedule, LocalDate.ofInstant(clock.get(), zone == null ? report.zone() : zone)));
            });
            write(gc, word, x, y, lit ? MapSigns.CYAN : hot ? TEXT : MUTED, SMALL);
            if (lit) {
                line(gc, x, y + 9, x + wide, y + 9, MapSigns.CYAN);
            }
            x += wide + (pace == Pace.MINUTES_30 || pace == Pace.HOURS_12 || pace == Pace.YEAR ? 22 : 13);
        }
    }

    private static String word(Pace pace) {
        return switch (pace) {
            case MINUTE, MINUTES_5, MINUTES_10, MINUTES_15, MINUTES_30 -> pace.minutes + " min";
            case HOUR, HOURS_2, HOURS_6, HOURS_12 -> pace.minutes / 60 + " h";
            case DAY -> Words.context("every", "day");
            case WEEK -> Words.context("every", "week");
            case MONTH -> Words.context("every", "month");
            case YEAR -> Words.context("every", "year");
            case BOOT -> t("at boot");
        };
    }

    /** One row of cells; gives back the one under the pointer. */
    private Cell row(GraphicsContext gc, Row row, double y, double right) {
        String name = switch (row) {
            case DAY, DATE -> Words.context("row", "day");
            case HOUR -> Words.context("row", "hour");
            case MINUTE -> Words.context("row", "minute");
            case MONTH -> Words.context("row", "month");
        };
        write(gc, name, 0, y + CELL / 2, MUTED, SMALL);
        boolean clocked = row == Row.HOUR || row == Row.MINUTE;
        double wide = clocked ? right - LEFT - 24 : row == Row.DAY || row == Row.MONTH ? Math.min(right - LEFT - 24, 420)
                : right - LEFT;
        double each = wide / row.size();
        BitSet lit = schedule.atReboot() ? new BitSet() : When.lit(schedule, row);
        Cell found = null;
        for (int value = row.first; value <= row.last; value++) {
            double x = LEFT + (value - row.first) * each;
            Cell cell = new Cell(row, value, x, y, each);
            cells.add(cell);
            int picked = value;
            boolean hot = hit(x, y, each - 0.5, CELL, () -> {
                pick(When.click(schedule, row, picked, more == row));
                more = null;
            });
            found = hot ? cell : found;
            cell(gc, cell, lit.get(value), hot);
        }
        if (clocked && !schedule.atReboot() && lit.cardinality() < row.size()) {
            boolean on = more == row;
            boolean hot = hit(right - 20, y, 20, CELL, () -> {
                more = on ? null : row;
                paint();
            });
            write(gc, "+", right - 14, y + CELL / 2, on || hot ? MapSigns.CYAN : MUTED, NAME);
            if (on) {
                gc.setStroke(MapSigns.CYAN);
                gc.setLineWidth(1);
                gc.strokeRoundRect(right - 19.5, y + 2.5, 18, CELL - 5, 4, 4);
            }
        }
        return found;
    }

    private void cell(GraphicsContext gc, Cell cell, boolean lit, boolean hot) {
        double gap = cell.wide() > 12 ? 3 : 2;
        double x = cell.x();
        double y = cell.y();
        double wide = cell.wide() - gap;
        boolean joining = hot && more == cell.row();
        // A row that is lit whole asks for nothing: what is picked in the others is what counts.
        boolean whole = lit && When.whole(schedule, cell.row());
        gc.setFill(lit ? faded(MapSigns.CYAN, whole ? 0.08 : 0.2) : hot ? PICKED : HOVER);
        gc.fillRoundRect(x, y, wide, CELL, 4, 4);
        if (lit || hot) {
            gc.setStroke(whole && !hot ? faded(MapSigns.CYAN, 0.32) : lit || joining ? MapSigns.CYAN : MUTED);
            gc.setLineWidth(1);
            gc.strokeRoundRect(Math.round(x) + 0.5, y + 0.5, Math.round(wide) - 1, CELL - 1, 4, 4);
        }
        String word = switch (cell.row()) {
            case DAY -> cut(TaskWords.day(cell.value()), SMALL, 100).substring(0, 3);
            case MONTH -> TaskWords.month(cell.value());
            case DATE, HOUR -> String.valueOf(cell.value());
            case MINUTE -> "";
        };
        List<Task> with = cell.row() == Row.HOUR ? in(cell.value()) : List.of();
        double middle = y + CELL / 2 - (with.isEmpty() ? 0 : 3);
        if (width(word, SMALL) <= cell.wide()) {
            write(gc, word, x + wide / 2 - width(word, SMALL) / 2, middle, lit ? TEXT : MUTED, SMALL);
        }
        int dots = Math.min(DOTS, with.size());
        gc.setFill(lit ? MapSigns.AMBER : MapSigns.DIM);
        for (int i = 0; i < dots; i++) {
            gc.fillRect(Math.round(x + wide / 2 - dots * 2 + i * 4), y + CELL - 6, 2.5, 2.5);
        }
    }

    /** The minutes by their numbers, and the one that is picked by its own. */
    private void ruler(GraphicsContext gc, double y, double right) {
        double each = (right - LEFT - 24) / 60;
        BitSet lit = schedule.atReboot() ? new BitSet() : schedule.minutes();
        boolean few = lit.cardinality() <= 4;
        for (int minute = 0; minute < 60; minute++) {
            boolean said = few && lit.get(minute);
            int near = minute;
            if (said || minute % 5 == 0 && (!few || lit.stream().noneMatch(one -> Math.abs(one - near) < 3 && one != near))) {
                String word = String.valueOf(minute);
                write(gc, word, LEFT + (minute + 0.5) * each - 1 - width(word, SMALL) / 2, y, said ? MapSigns.CYAN : QUIET,
                        SMALL);
            }
        }
    }

    /** Only for the previews: with the next click adding an hour. */
    void addingForPreview() {
        more = Row.HOUR;
        paint();
    }
}
