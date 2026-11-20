package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Every run on one line of time, in the order they happen: what ran, what failed, what did not run when it
 * should have, and what comes next, with now between the past and the future.
 *
 * <p>The lanes show each task apart; this shows the server's day as it went. A task that runs every few minutes
 * would bury everything else, so those are said once at the top, how often and how it went, and only their
 * missed runs come down into the line.
 */
final class TasksTimeline extends Pane {

    private static final Color GREEN = TasksBoard.GREEN;
    private static final Color RED = TasksBoard.RED;
    private static final Color AMBER = TasksBoard.AMBER;
    private static final Color CYAN = TasksBoard.CYAN;
    private static final Color GREY = TasksBoard.GREY;
    private static final Color TEXT = Color.web("#eaeaf2");
    private static final Color DIM = Color.web("#a9a9bb");
    private static final Color MUTED = Color.web("#6b6b80");
    private static final Color FAINT = Color.web("#24242f");
    private static final Color KEY = Color.web("#ff2d55");
    private static final Color CHOSEN = Color.rgb(255, 255, 255, 0.045);
    private static final Color HOVER = Color.rgb(255, 255, 255, 0.022);

    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font TEXT_FONT = Font.font("Consolas", 12);
    private static final Font SMALL = Font.font("Consolas", 10.5);
    private static final Font KEY_FONT = Font.font("Consolas", 11.5);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH);

    private static final double LEFT = 22;
    private static final double ROW = 34;
    private static final double DAY_ROW = 34;
    private static final double ROUTINE_ROW = 22;
    /** More runs than this of one kind in the span, and a task is routine: said once, at the top. */
    private static final int ROUTINE = 12;

    /** What happened, or will. */
    enum What { RAN, FAILED, MISSED, NEXT }

    private record Event(Instant at, Task task, What what) {
    }

    /** A row as drawn: an event, the line for now, or the head of a day. */
    private record Row(double top, double height, Event event, boolean now, LocalDate day) {
    }

    private final Canvas canvas = new Canvas();
    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private TasksBoard.Span span = TasksBoard.Span.DAY;
    private final List<Task> routine = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private String chosen;
    private String hovered;
    private double nowY;
    private Consumer<Task> onSelect = task -> { };

    TasksTimeline() {
        canvas.setManaged(false);
        getChildren().add(canvas);
        setMinWidth(0);
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            hovered = null;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMouseClicked(event -> {
            Row row = rowAt(event.getY());
            if (row != null && row.event() != null) {
                chosen = row.event().task().key();
                onSelect.accept(row.event().task());
                paint();
            }
        });
    }

    void setOnSelect(Consumer<Task> onSelect) {
        this.onSelect = onSelect;
    }

    void show(TasksReport read, List<Task> all, TasksBoard.Span shown, String picked) {
        report = read;
        tasks = all;
        span = shown;
        chosen = picked;
        build();
        requestLayout();
        paint();
    }

    void choose(String key) {
        chosen = key;
        paint();
    }

    /** Where now is drawn, for the scroll to bring it into view. */
    double nowY() {
        return nowY;
    }

    @Override
    protected void layoutChildren() {
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        paint();
    }

    @Override
    protected double computePrefHeight(double width) {
        return heightNeeded();
    }

    @Override
    protected double computeMinHeight(double width) {
        return heightNeeded();
    }

    private double heightNeeded() {
        double y = top();
        for (Row row : rows) {
            y = Math.max(y, row.top() + row.height());
        }
        return Math.max(300, y + 24);
    }

    private double top() {
        return 44 + (routine.isEmpty() ? 0 : 26 + routine.size() * ROUTINE_ROW);
    }

    // What goes on the line

    private Instant from() {
        return report.now().minus(span.past);
    }

    private Instant to() {
        return report.now().plus(span.future);
    }

    private boolean inside(Instant at) {
        return at != null && !at.isBefore(from()) && !at.isAfter(to());
    }

    private List<Instant> ahead(Task task) {
        if (task.state() == Task.State.OFF) {
            return List.of();
        }
        CronSchedule schedule = task.cron() == null ? null : task.cron().parsedSchedule();
        if (schedule != null) {
            return schedule.atReboot() ? List.of() : schedule.between(report.now(), to(), report.offset(), 400);
        }
        return inside(task.next()) ? List.of(task.next()) : List.of();
    }

    private void build() {
        routine.clear();
        rows.clear();
        List<Event> events = new ArrayList<>();
        for (Task task : tasks) {
            List<Event> mine = new ArrayList<>();
            boolean failedTimer = task.kind() == Task.Kind.TIMER && task.state() == Task.State.FAILED;
            for (Instant at : task.ran()) {
                if (inside(at)) {
                    mine.add(new Event(at, task, failedTimer && at.equals(task.last()) ? What.FAILED : What.RAN));
                }
            }
            List<Event> missed = new ArrayList<>();
            for (Instant at : task.missed()) {
                if (inside(at)) {
                    missed.add(new Event(at, task, What.MISSED));
                }
            }
            for (Instant at : ahead(task)) {
                mine.add(new Event(at, task, What.NEXT));
            }
            if (mine.size() > ROUTINE) {
                routine.add(task);
                events.addAll(missed.subList(0, Math.min(ROUTINE, missed.size())));
            } else {
                events.addAll(mine);
                events.addAll(missed);
            }
        }
        events.sort((a, b) -> a.at().compareTo(b.at()));
        double y = top();
        LocalDate day = null;
        boolean nowDrawn = false;
        for (Event event : events) {
            if (!nowDrawn && event.at().isAfter(report.now())) {
                rows.add(new Row(y, ROW, null, true, null));
                nowY = y;
                y += ROW;
                nowDrawn = true;
            }
            LocalDate on = LocalDate.ofInstant(event.at(), report.offset());
            if (!on.equals(day)) {
                rows.add(new Row(y, DAY_ROW, null, false, on));
                y += DAY_ROW;
                day = on;
            }
            rows.add(new Row(y, ROW, event, false, null));
            y += ROW;
        }
        if (!nowDrawn) {
            rows.add(new Row(y, ROW, null, true, null));
            nowY = y;
        }
    }

    // The pointer

    private Row rowAt(double y) {
        for (Row row : rows) {
            if (row.event() != null && y >= row.top() && y < row.top() + row.height()) {
                return row;
            }
        }
        return null;
    }

    private void moved(MouseEvent event) {
        Row row = rowAt(event.getY());
        String now = row == null ? null : row.event().task().key();
        setCursor(row == null ? Cursor.DEFAULT : Cursor.HAND);
        if (!java.util.Objects.equals(now, hovered)) {
            hovered = now;
            paint();
        }
    }

    // Drawing

    private void paint() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setGlobalAlpha(1);
        gc.clearRect(0, 0, w, h);
        if (w < 300 || h < 100) {
            return;
        }
        gc.setTextBaseline(VPos.CENTER);
        gc.setLineCap(StrokeLineCap.ROUND);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(KEY_FONT);
        gc.setFill(KEY);
        gc.fillText(span == TasksBoard.Span.DAY ? "the last 18 hours and the next 6" : "the last 6 days and the next",
                LEFT, 20);
        if (tasks.isEmpty()) {
            gc.setFill(DIM);
            gc.setFont(TEXT_FONT);
            gc.fillText("nothing runs on a schedule here", LEFT, 50);
            return;
        }
        double axis = LEFT + 64;
        drawRoutine(gc, w);
        // The line of time itself, from the first row to the last.
        if (!rows.isEmpty()) {
            gc.setStroke(FAINT);
            gc.setLineWidth(2);
            gc.strokeLine(axis, rows.get(0).top(), axis, rows.get(rows.size() - 1).top() + ROW);
        }
        for (Row row : rows) {
            if (row.now()) {
                drawNow(gc, row, w, axis);
            } else if (row.day() != null) {
                drawDay(gc, row, w);
            } else {
                drawEvent(gc, row, w, axis);
            }
        }
    }

    /** The tasks that run every few minutes, said once: how often, how many ran, when next. */
    private void drawRoutine(GraphicsContext gc, double w) {
        if (routine.isEmpty()) {
            return;
        }
        double y = 48;
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        gc.fillText("every few minutes, said once", LEFT, y);
        y += 22;
        for (Task task : routine) {
            long ran = task.ran().stream().filter(this::inside).count();
            Color colour = TasksBoard.colour(task.state());
            gc.setFill(colour);
            gc.fillOval(LEFT + 2, y - 3, 6, 6);
            gc.setFont(TEXT_FONT);
            gc.setFill(task.key().equals(chosen) ? Color.WHITE : TEXT);
            gc.fillText(clip(task.title(), TEXT_FONT, 170), LEFT + 16, y);
            gc.setFill(MUTED);
            gc.setFont(SMALL);
            String said = task.when() + "  ·  " + ran + " ran" + (task.missed().isEmpty() ? ""
                    : "  ·  " + task.missed().size() + " missed") + (task.next() == null ? ""
                    : "  ·  next in " + TasksBoard.left(Duration.between(report.now(), task.next())));
            gc.fillText(clip(said, SMALL, w - LEFT - 200), LEFT + 196, y);
            y += ROUTINE_ROW;
        }
    }

    private void drawDay(GraphicsContext gc, Row row, double w) {
        double y = row.top() + row.height() / 2 + 4;
        String words = DAY.format(row.day()).toLowerCase(Locale.ROOT);
        LocalDate today = LocalDate.ofInstant(report.now(), report.offset());
        if (row.day().equals(today)) {
            words = "today  ·  " + words;
        } else if (row.day().equals(today.minusDays(1))) {
            words = "yesterday  ·  " + words;
        } else if (row.day().equals(today.plusDays(1))) {
            words = "tomorrow  ·  " + words;
        }
        gc.setFont(KEY_FONT);
        gc.setFill(KEY);
        gc.fillText(words, LEFT, y);
        double x = LEFT + width(words, KEY_FONT) + 12;
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        for (double hx = x; hx < Math.min(x + 60, w - LEFT); hx += 5) {
            gc.strokeLine(hx, y + 3, hx + 3, y - 3);
        }
        gc.strokeLine(Math.min(x + 66, w - LEFT), y + 0.5, w - LEFT, y + 0.5);
    }

    private void drawNow(GraphicsContext gc, Row row, double w, double axis) {
        double y = row.top() + row.height() / 2;
        gc.setStroke(RED);
        gc.setGlobalAlpha(0.8);
        gc.setLineWidth(1);
        gc.setLineDashes(3, 4);
        gc.strokeLine(LEFT, y + 0.5, w - LEFT, y + 0.5);
        gc.setLineDashes((double[]) null);
        gc.setGlobalAlpha(1);
        String time = CLOCK.format(LocalDateTime.ofInstant(report.now(), report.offset()));
        double width = width(time, NAME) + 14;
        gc.setFill(RED);
        gc.fillRoundRect(axis - width / 2, y - 9, width, 18, 9, 9);
        gc.setFill(Color.WHITE);
        gc.setFont(NAME);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(time, axis, y + 0.5);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(SMALL);
        gc.setFill(DIM);
        gc.fillText("now, on the server's clock", axis + width / 2 + 12, y);
    }

    private void drawEvent(GraphicsContext gc, Row row, double w, double axis) {
        Event event = row.event();
        Task task = event.task();
        double mid = row.top() + row.height() / 2;
        boolean picked = task.key().equals(chosen);
        boolean pointed = task.key().equals(hovered);
        boolean future = event.what() == What.NEXT;
        if (picked || pointed) {
            gc.setFill(picked ? CHOSEN : HOVER);
            gc.fillRect(LEFT - 10, row.top() + 2, w - LEFT * 2 + 20, row.height() - 4);
        }
        Color colour = switch (event.what()) {
            case RAN -> GREEN;
            case FAILED, MISSED -> RED;
            case NEXT -> soon(event.at()) ? CYAN : GREY;
        };
        // When.
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFont(TEXT_FONT);
        gc.setFill(future ? DIM : MUTED);
        gc.fillText(CLOCK.format(LocalDateTime.ofInstant(event.at(), report.offset())), axis - 16, mid);
        // The mark on the line.
        gc.setLineWidth(1.6);
        switch (event.what()) {
            case RAN, FAILED -> {
                gc.setGlobalAlpha(0.25);
                gc.setFill(colour);
                gc.fillOval(axis - 9, mid - 9, 18, 18);
                gc.setGlobalAlpha(1);
                gc.fillOval(axis - 5, mid - 5, 10, 10);
            }
            case MISSED -> {
                gc.setFill(Color.web("#0b0b12"));
                gc.fillOval(axis - 7, mid - 7, 14, 14);
                gc.setStroke(RED);
                gc.strokeOval(axis - 6, mid - 6, 12, 12);
                gc.strokeLine(axis - 2.5, mid - 2.5, axis + 2.5, mid + 2.5);
                gc.strokeLine(axis - 2.5, mid + 2.5, axis + 2.5, mid - 2.5);
            }
            case NEXT -> {
                gc.setFill(Color.web("#0b0b12"));
                gc.fillOval(axis - 6, mid - 6, 12, 12);
                gc.setStroke(colour);
                gc.strokeOval(axis - 5, mid - 5, 10, 10);
            }
        }
        // What happened.
        gc.setTextAlign(TextAlignment.LEFT);
        double x = axis + 20;
        gc.setFont(NAME);
        gc.setFill(picked ? Color.WHITE : future ? DIM : TEXT);
        String title = clip(task.title(), NAME, 200);
        gc.fillText(title, x, mid);
        x += width(title, NAME) + 12;
        String what = switch (event.what()) {
            case RAN -> "ran";
            case FAILED -> "failed" + (task.timer() != null && task.timer().exitStatus() != 0
                    ? " · exit " + task.timer().exitStatus() : "");
            case MISSED -> "should have run: not in the log";
            case NEXT -> "runs";
        };
        gc.setFont(TEXT_FONT);
        gc.setFill(event.what() == What.MISSED || event.what() == What.FAILED ? RED : event.what() == What.RAN
                ? GREEN : DIM);
        gc.fillText(what, x, mid);
        x += width(what, TEXT_FONT) + 12;
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        String who = task.user().isEmpty() ? "root" : task.user();
        String right = relative(event.at());
        double rightWidth = width(right, SMALL);
        gc.fillText(clip("as " + who, SMALL, w - LEFT - rightWidth - 16 - x), x, mid);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFill(future && soon(event.at()) ? CYAN : MUTED);
        gc.fillText(right, w - LEFT, mid);
    }

    private boolean soon(Instant at) {
        return Duration.between(report.now(), at).toMinutes() < 60;
    }

    private String relative(Instant at) {
        Duration between = Duration.between(report.now(), at);
        return between.isNegative() ? TasksBoard.left(between.negated()) + " ago" : "in " + TasksBoard.left(between);
    }

    private static double width(String text, Font font) {
        Text measure = new Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }

    private static String clip(String text, Font font, double room) {
        if (room <= 0) {
            return "";
        }
        if (width(text, font) <= room) {
            return text;
        }
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", font) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    /** Only for the previews: how many rows of each kind, to check what was built. */
    Map<String, Integer> countsForPreview() {
        Map<String, Integer> counts = new HashMap<>();
        for (Row row : rows) {
            String key = row.now() ? "now" : row.day() != null ? "day" : row.event().what().name();
            counts.merge(key, 1, Integer::sum);
        }
        counts.put("routine", routine.size());
        return counts;
    }
}
