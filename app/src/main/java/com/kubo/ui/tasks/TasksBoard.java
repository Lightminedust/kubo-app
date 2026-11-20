package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.ui.LiveTimer;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Every scheduled task on one stretch of time.
 *
 * <p>Across the top, the hours or the days, and a line for now. One lane per task under it, grouped by where the
 * task is written. On each lane the runs: a full dot where the log saw it run, a red ring where it should have
 * run and the log does not show it, a hollow dot where it will run next. Twenty past three every night shows as
 * a column of dots, and the night it did not happen shows as the ring in the column.
 */
final class TasksBoard extends Pane {

    static final Color GREEN = Color.web("#35e0a1");
    static final Color AMBER = Color.web("#ffb347");
    static final Color RED = Color.web("#ff2d55");
    static final Color CYAN = Color.web("#35e8ff");
    static final Color VIOLET = Color.web("#b58cff");
    static final Color GREY = Color.web("#6b6b80");
    private static final Color TEXT = Color.web("#eaeaf2");
    private static final Color DIM = Color.web("#a9a9bb");
    private static final Color MUTED = Color.web("#6b6b80");
    private static final Color FAINT = Color.web("#24242f");
    private static final Color WELL = Color.web("#0b0b12");
    private static final Color KEY = Color.web("#ff2d55");
    private static final Color LANE_HOVER = Color.rgb(255, 255, 255, 0.022);
    private static final Color LANE_CHOSEN = Color.rgb(255, 255, 255, 0.045);

    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 19);
    private static final Font TEXT_FONT = Font.font("Consolas", 12);
    private static final Font SMALL = Font.font("Consolas", 10.5);
    private static final Font KEY_FONT = Font.font("Consolas", 11.5);

    private static final double LEFT = 22;
    private static final double TOP_BLOCK = 132;
    private static final double GROUP = 30;
    private static final double LANE = 50;
    private static final double NEXT_ROOM = 104;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH);

    /** How much of the past and of the future the board covers. */
    enum Span {
        DAY(Duration.ofHours(18), Duration.ofHours(6)),
        WEEK(Duration.ofDays(6), Duration.ofDays(1));

        final Duration past;
        final Duration future;

        Span(Duration past, Duration future) {
            this.past = past;
            this.future = future;
        }
    }

    private final Canvas canvas = new Canvas();
    private final LiveTimer timer;
    private TasksReport report = TasksReport.EMPTY;
    private List<Task> tasks = List.of();
    private final List<Slot> slots = new ArrayList<>();
    private Span span = Span.DAY;
    private String chosen;
    private String hovered;
    private String tip;
    private double tipX;
    private double tipY;
    private String emptyTitle = "reading";
    /** The standing card picked above the lanes, or null: failed, missed, ran, unchecked, off. */
    private String focus;
    private String hoveredCard;
    private final List<Card> cards = new ArrayList<>();
    private String emptyDetail = "";
    private double shownAt = -1;
    private double frozen = -1;

    private Consumer<Task> onSelect = task -> { };
    private Consumer<Task> onOpen = task -> { };
    private BiConsumer<Task, double[]> onMenu = (task, at) -> { };

    private record Slot(Task task, String group, double top, boolean heads) {
    }

    /** A standing card where it was drawn, for the pointer. */
    private record Card(String id, double x, double y, double width, double height) {
        boolean holds(double px, double py) {
            return px >= x && px <= x + width && py >= y && py <= y + height;
        }
    }

    /** The standing card a state counts towards. */
    static String standing(Task.State state) {
        return switch (state) {
            case FAILED -> "failed";
            case MISSED -> "missed";
            case OK, RUNNING -> "ran";
            case UNCHECKED -> "unchecked";
            case OFF -> "off";
        };
    }

    TasksBoard() {
        canvas.setManaged(false);
        getChildren().add(canvas);
        setMinWidth(0);
        timer = new LiveTimer(this, LiveTimer.AMBIENT, seconds -> paint());
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            hovered = null;
            tip = null;
            setCursor(Cursor.DEFAULT);
        });
        setOnMouseClicked(this::clicked);
        timer.start();
    }

    void setOnSelect(Consumer<Task> onSelect) {
        this.onSelect = onSelect;
    }

    void setOnOpen(Consumer<Task> onOpen) {
        this.onOpen = onOpen;
    }

    void setOnMenu(BiConsumer<Task, double[]> onMenu) {
        this.onMenu = onMenu;
    }

    void show(TasksReport read, List<Task> all) {
        boolean first = tasks.isEmpty() && !all.isEmpty();
        report = read;
        tasks = all;
        if (first || shownAt < 0) {
            shownAt = clock();
        }
        if (chosen() == null && !all.isEmpty()) {
            chosen = worstFirst().key();
        }
        requestLayout();
        paint();
    }

    void setEmpty(String title, String detail) {
        emptyTitle = title == null ? "" : title;
        emptyDetail = detail == null ? "" : detail;
        paint();
    }

    void setSpan(Span value) {
        span = value;
        paint();
    }

    Span span() {
        return span;
    }

    void choose(String key) {
        chosen = key;
        paint();
    }

    /** The task picked, or null. */
    Task chosen() {
        for (Task task : tasks) {
            if (task.key().equals(chosen)) {
                return task;
            }
        }
        return null;
    }

    /** The one that needs looking at first, for the pick before anybody clicked. */
    private Task worstFirst() {
        Task best = tasks.get(0);
        for (Task task : tasks) {
            if (task.state().ordinal() < best.state().ordinal()) {
                best = task;
            }
        }
        return best;
    }

    void stop() {
        timer.stop();
    }

    void freezeForPreview(double seconds) {
        shownAt = 0;
        frozen = seconds;
        paint();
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
        double y = TOP_BLOCK;
        String last = null;
        for (Task task : tasks) {
            if (!task.group().equals(last)) {
                y += GROUP;
                last = task.group();
            }
            y += LANE;
        }
        return Math.max(TOP_BLOCK + 220, y + 20);
    }

    // The pointer

    private Slot slotAt(double y) {
        for (Slot slot : slots) {
            if (y >= slot.top && y < slot.top + LANE) {
                return slot;
            }
        }
        return null;
    }

    private Card cardAt(double x, double y) {
        for (Card card : cards) {
            if (card.holds(x, y)) {
                return card;
            }
        }
        return null;
    }

    private void moved(MouseEvent event) {
        Card card = cardAt(event.getX(), event.getY());
        hoveredCard = card == null ? null : card.id();
        if (card != null) {
            hovered = null;
            tip = null;
            setCursor(Cursor.HAND);
            return;
        }
        Slot slot = slotAt(event.getY());
        hovered = slot == null ? null : slot.task.key();
        setCursor(slot == null ? Cursor.DEFAULT : Cursor.HAND);
        tip = slot == null ? null : tipAt(slot, event.getX());
        tipX = event.getX();
        tipY = slot == null ? 0 : slot.top + 4;
    }

    private void clicked(MouseEvent event) {
        Card card = cardAt(event.getX(), event.getY());
        if (card != null) {
            focus = card.id().equals(focus) ? null : card.id();
            // The first task of the card is the one shown, so the click answers "which one".
            if (focus != null) {
                for (Task task : tasks) {
                    if (standing(task.state()).equals(focus)) {
                        chosen = task.key();
                        onSelect.accept(task);
                        break;
                    }
                }
            }
            paint();
            return;
        }
        Slot slot = slotAt(event.getY());
        if (slot == null) {
            return;
        }
        chosen = slot.task.key();
        onSelect.accept(slot.task);
        if (event.getButton() == MouseButton.SECONDARY) {
            onMenu.accept(slot.task, new double[]{event.getScreenX(), event.getScreenY()});
        } else if (event.getClickCount() >= 2) {
            onOpen.accept(slot.task);
        }
        paint();
    }

    // Time on the board

    private double timeLeft() {
        double w = canvas.getWidth();
        return LEFT + Math.max(200, Math.min(320, w * 0.28)) + 18;
    }

    private double timeRight() {
        return canvas.getWidth() - LEFT - NEXT_ROOM;
    }

    private Instant from() {
        return report.now().minus(span.past);
    }

    private Instant to() {
        return report.now().plus(span.future);
    }

    private double xOf(Instant at) {
        double left = timeLeft();
        double right = timeRight();
        double whole = Duration.between(from(), to()).toMillis();
        return left + (right - left) * Duration.between(from(), at).toMillis() / whole;
    }

    private boolean inside(Instant at) {
        return at != null && !at.isBefore(from()) && !at.isAfter(to());
    }

    /** The runs this task will have inside the board, after now. */
    private List<Instant> ahead(Task task) {
        if (task.state() == Task.State.OFF) {
            return List.of();
        }
        if (task.kind() == Task.Kind.CRON && task.cron() != null) {
            CronSchedule schedule = task.cron().parsedSchedule();
            if (schedule != null) {
                return schedule.between(report.now(), to(), report.offset(), 400);
            }
        }
        return task.next() != null && inside(task.next()) ? List.of(task.next()) : List.of();
    }

    private String tipAt(Slot slot, double x) {
        Task task = slot.task;
        String best = null;
        double gap = 7;
        for (Instant at : task.ran()) {
            if (inside(at) && Math.abs(xOf(at) - x) < gap) {
                gap = Math.abs(xOf(at) - x);
                best = (task.kind() == Task.Kind.TIMER && task.state() == Task.State.FAILED ? "failed " : "ran ")
                        + stamp(at);
            }
        }
        for (Instant at : task.missed()) {
            if (inside(at) && Math.abs(xOf(at) - x) < gap) {
                gap = Math.abs(xOf(at) - x);
                best = "not seen " + stamp(at);
            }
        }
        for (Instant at : ahead(task)) {
            if (Math.abs(xOf(at) - x) < gap) {
                gap = Math.abs(xOf(at) - x);
                best = "next " + stamp(at);
            }
        }
        return best;
    }

    private String stamp(Instant at) {
        LocalDateTime local = LocalDateTime.ofInstant(at, report.offset());
        return DAY.format(local).toLowerCase(Locale.ROOT) + " " + CLOCK.format(local);
    }

    // Drawing

    private double clock() {
        return frozen >= 0 ? frozen : System.nanoTime() / 1e9;
    }

    private void paint() {
        double w = canvas.getWidth();
        double h = canvas.getHeight();
        GraphicsContext gc = canvas.getGraphicsContext2D();
        gc.setGlobalAlpha(1);
        gc.clearRect(0, 0, w, h);
        if (w < 420 || h < 100) {
            return;
        }
        double t = clock();
        gc.setTextBaseline(VPos.CENTER);
        gc.setLineCap(StrokeLineCap.ROUND);
        place();
        cards.clear();
        drawStanding(gc, w);
        if (tasks.isEmpty()) {
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setFont(TEXT_FONT);
            gc.setFill(DIM);
            double middle = TOP_BLOCK + (h - TOP_BLOCK) / 2;
            gc.fillText(emptyTitle, w / 2, middle - 10);
            gc.setFont(SMALL);
            gc.setFill(MUTED);
            gc.fillText(emptyDetail, w / 2, middle + 10);
            return;
        }
        drawAxis(gc, h);
        double since = t - shownAt;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            double in = ease((since - Math.min(i, 14) * 0.05) / 0.35);
            if (in <= 0) {
                continue;
            }
            if (slot.heads) {
                drawGroup(gc, slot, w, in);
            }
            drawLane(gc, slot, w, t, in);
        }
        drawNow(gc, h);
        if (tip != null) {
            drawTip(gc, w);
        }
    }

    private void place() {
        slots.clear();
        double y = TOP_BLOCK;
        String last = null;
        for (Task task : tasks) {
            boolean heads = !task.group().equals(last);
            if (heads) {
                y += GROUP;
                last = task.group();
            }
            slots.add(new Slot(task, task.group(), y, heads));
            y += LANE;
        }
    }

    /**
     * The standing of every task as cards, the way the services screen counts its units: failed, not seen
     * running, ran, not checked, off. A card picked steps the other lanes back. Beside them, what runs next.
     */
    private void drawStanding(GraphicsContext gc, double w) {
        if (tasks.isEmpty()) {
            return;
        }
        String[][] kinds = {{"failed", "failed"}, {"missed", "not seen"}, {"ran", "ran on time"},
            {"unchecked", "not checked"}, {"off", "turned off"}};
        List<String[]> shown = new ArrayList<>();
        for (String[] kind : kinds) {
            long count = tasks.stream().filter(task -> standing(task.state()).equals(kind[0])).count();
            if (count > 0 || kind[0].equals("failed") || kind[0].equals("missed")) {
                shown.add(new String[]{kind[0], kind[1], String.valueOf(count)});
            }
        }
        boolean coming = w >= 820;
        double room = w - LEFT * 2 - (coming ? 262 : 0);
        double gap = 10;
        double width = Math.max(92, Math.min(176, (room - gap * (shown.size() - 1)) / shown.size()));
        double y = 12;
        double height = 54;
        double x = LEFT;
        for (String[] kind : shown) {
            int count = Integer.parseInt(kind[2]);
            Color colour = switch (kind[0]) {
                case "failed" -> RED;
                case "missed" -> AMBER;
                case "ran" -> GREEN;
                case "unchecked" -> VIOLET;
                default -> GREY;
            };
            boolean lit = kind[0].equals(focus);
            boolean pointed = kind[0].equals(hoveredCard);
            double weight = count == 0 ? 0.45 : 1;
            gc.setGlobalAlpha(weight * (lit ? 0.16 : pointed ? 0.1 : 0.05));
            gc.setFill(colour);
            gc.fillRoundRect(x, y, width, height, 8, 8);
            gc.setGlobalAlpha(weight * (lit ? 0.95 : pointed ? 0.7 : 0.4));
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 8, 8);
            gc.setGlobalAlpha(weight);
            gc.fillRect(x, y + 8, 3, height - 16);
            gc.setTextAlign(TextAlignment.LEFT);
            gc.setFont(BIG);
            gc.setFill(count == 0 ? MUTED : colour);
            gc.fillText(kind[2], x + 14, y + 20);
            gc.setFont(SMALL);
            gc.setFill(count == 0 ? MUTED : DIM);
            gc.fillText(clip(kind[1], SMALL, width - 20), x + 14, y + 40);
            double barLeft = x + 14 + width(kind[2], BIG) + 12;
            double barRight = x + width - 12;
            if (barRight - barLeft > 16) {
                gc.setFill(FAINT);
                gc.fillRoundRect(barLeft, y + 19, barRight - barLeft, 3, 2, 2);
                gc.setFill(colour);
                gc.fillRoundRect(barLeft, y + 19, Math.max(count == 0 ? 0 : 3,
                        (barRight - barLeft) * count / Math.max(1, tasks.size())), 3, 2, 2);
            }
            cards.add(new Card(kind[0], x, y, width, height));
            x += width + gap;
        }
        gc.setGlobalAlpha(1);
        if (coming) {
            drawComing(gc, w);
        }
    }

    /** The next three runs of all: in how long, which task, and how far along the wait is. */
    private void drawComing(GraphicsContext gc, double w) {
        double x = w - LEFT - 236;
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(KEY_FONT);
        gc.setFill(KEY);
        gc.fillText("coming up", x, 18);
        List<Task> next = tasks.stream().filter(task -> task.state() != Task.State.OFF && task.next() != null
                && task.next().isAfter(report.now())).sorted((a, b) -> a.next().compareTo(b.next())).limit(3).toList();
        double y = 36;
        for (Task task : next) {
            Duration wait = Duration.between(report.now(), task.next());
            gc.setFont(TEXT_FONT);
            gc.setTextAlign(TextAlignment.RIGHT);
            gc.setFill(wait.toMinutes() < 60 ? CYAN : DIM);
            gc.fillText(left(wait), x + 58, y);
            gc.setTextAlign(TextAlignment.LEFT);
            gc.setFill(task.key().equals(chosen) ? Color.WHITE : TEXT);
            gc.fillText(clip(task.title(), TEXT_FONT, 112), x + 68, y);
            double along = along(task);
            if (along >= 0) {
                gc.setFill(FAINT);
                gc.fillRoundRect(x + 188, y - 1.5, 48, 3, 2, 2);
                gc.setFill(wait.toMinutes() < 60 ? CYAN : GREY);
                gc.fillRoundRect(x + 188, y - 1.5, Math.max(2, 48 * along), 3, 2, 2);
            }
            y += 17;
        }
        if (next.isEmpty()) {
            gc.setFont(SMALL);
            gc.setFill(MUTED);
            gc.fillText("nothing due", x, y);
        }
    }

    /** The hours or days across the top, and faint columns down the lanes. */
    private void drawAxis(GraphicsContext gc, double h) {
        double left = timeLeft();
        double right = timeRight();
        double y = TOP_BLOCK - 14;
        gc.setGlobalAlpha(1);
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(left, y + 0.5, right, y + 0.5);
        LocalDateTime start = LocalDateTime.ofInstant(from(), report.offset());
        gc.setFont(SMALL);
        gc.setTextAlign(TextAlignment.CENTER);
        if (span == Span.DAY) {
            // A label every 3, 6 or 12 hours, whichever leaves room between two of them.
            double perHour = (right - left) / Math.max(1, Duration.between(from(), to()).toHours());
            int every = perHour * 3 >= 46 ? 3 : perHour * 6 >= 46 ? 6 : 12;
            LocalDateTime hour = start.truncatedTo(ChronoUnit.HOURS).plusHours(1);
            while (!hour.toInstant(report.offset()).isAfter(to())) {
                double x = xOf(hour.toInstant(report.offset()));
                boolean labelled = hour.getHour() % every == 0;
                gc.setStroke(labelled ? Color.web("#33333f") : FAINT);
                gc.strokeLine(x + 0.5, y - (labelled ? 5 : 2), x + 0.5, y);
                if (labelled) {
                    gc.setStroke(Color.rgb(255, 255, 255, 0.025));
                    gc.strokeLine(x + 0.5, y + 4, x + 0.5, h - 10);
                    gc.setFill(hour.getHour() == 0 ? DIM : MUTED);
                    gc.fillText(hour.getHour() == 0 ? DAY.format(hour).toLowerCase(Locale.ROOT)
                            : CLOCK.format(hour), x, y - 13);
                }
                hour = hour.plusHours(1);
            }
        } else {
            LocalDateTime day = start.truncatedTo(ChronoUnit.DAYS).plusDays(1);
            while (!day.toInstant(report.offset()).isAfter(to())) {
                double x = xOf(day.toInstant(report.offset()));
                gc.setStroke(Color.web("#33333f"));
                gc.strokeLine(x + 0.5, y - 5, x + 0.5, y);
                gc.setStroke(Color.rgb(255, 255, 255, 0.025));
                gc.strokeLine(x + 0.5, y + 4, x + 0.5, h - 10);
                double next = xOf(day.plusDays(1).toInstant(report.offset()));
                gc.setFill(MUTED);
                String label = next - x >= 52 ? DAY.format(day).toLowerCase(Locale.ROOT)
                        : day.getDayOfWeek().name().substring(0, 1).toLowerCase(Locale.ROOT);
                gc.fillText(label, Math.min((x + next) / 2, right - 20), y - 13);
                day = day.plusDays(1);
            }
        }
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFill(MUTED);
        gc.fillText("next", canvas.getWidth() - LEFT, y - 13);
    }

    /** Now, down every lane, with the server's own clock on it: every schedule here is read on that clock. */
    private void drawNow(GraphicsContext gc, double h) {
        double x = xOf(report.now());
        gc.setGlobalAlpha(0.8);
        gc.setStroke(RED);
        gc.setLineWidth(1);
        gc.setLineDashes(3, 4);
        gc.strokeLine(x + 0.5, TOP_BLOCK - 8, x + 0.5, h - 10);
        gc.setLineDashes((double[]) null);
        gc.setGlobalAlpha(1);
        LocalDateTime local = LocalDateTime.ofInstant(report.now(), report.offset());
        String time = CLOCK.format(local);
        double width = width(time, NAME) + 14;
        double y = TOP_BLOCK - 14;
        gc.setFill(RED);
        gc.fillRoundRect(x - width / 2, y - 9, width, 18, 9, 9);
        gc.setFill(Color.WHITE);
        gc.setFont(NAME);
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(time, x, y + 0.5);
    }

    private void drawGroup(GraphicsContext gc, Slot slot, double w, double in) {
        double y = slot.top - GROUP / 2 + 3;
        long count = tasks.stream().filter(task -> task.group().equals(slot.group)).count();
        gc.setGlobalAlpha(in);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(KEY_FONT);
        gc.setFill(KEY);
        gc.fillText(slot.group, LEFT, y);
        double x = LEFT + width(slot.group, KEY_FONT) + 8;
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        String tally = String.valueOf(count);
        gc.fillText(tally, x, y + 0.5);
        x += width(tally, SMALL) + 12;
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        for (double hx = x; hx < Math.min(x + 60, w - LEFT); hx += 5) {
            gc.strokeLine(hx, y + 3, hx + 3, y - 3);
        }
        gc.strokeLine(Math.min(x + 66, w - LEFT), y + 0.5, w - LEFT, y + 0.5);
    }

    private void drawLane(GraphicsContext gc, Slot slot, double w, double t, double in) {
        Task task = slot.task;
        double top = slot.top;
        double mid = top + LANE / 2;
        boolean picked = task.key().equals(chosen);
        boolean pointed = task.key().equals(hovered);
        boolean off = task.state() == Task.State.OFF;
        // A standing card picked above: the others step back.
        double alpha = in * (focus == null || focus.equals(standing(task.state())) ? 1 : 0.22);
        Color colour = colour(task.state());
        double slide = (1 - in) * 10;
        if (picked || pointed) {
            gc.setGlobalAlpha(alpha);
            gc.setFill(picked ? LANE_CHOSEN : LANE_HOVER);
            gc.fillRect(LEFT - 10, top + 2, w - LEFT * 2 + 20, LANE - 4);
            if (picked) {
                gc.setFill(colour);
                gc.fillRect(LEFT - 10, top + 2, 2, LANE - 4);
            }
        }
        gc.setGlobalAlpha(alpha);
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(LEFT, top + LANE - 0.5, w - LEFT, top + LANE - 0.5);

        // How it has been going, as a sign in a square; its name, and under it when it runs.
        double square = LEFT + slide;
        glyph(gc, task.state(), square, mid, colour, t, alpha);
        double nameX = square + 30;
        double room = timeLeft() - nameX - 18;
        gc.setGlobalAlpha(alpha);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setFont(NAME);
        gc.setFill(picked ? Color.WHITE : off ? MUTED : TEXT);
        gc.fillText(clip(task.title(), NAME, room), nameX, mid - 8);
        gc.setFont(SMALL);
        gc.setFill(MUTED);
        String under = task.when() + (task.user().isEmpty() || task.user().equals(report.login())
                || task.kind() == Task.Kind.TIMER && task.user().equals("root") ? "" : "  ·  " + task.user());
        gc.fillText(clip(under, SMALL, room), nameX, mid + 9);

        // The stretch of time: a well, the past in it plain, the future hatched; the runs in it.
        double left = timeLeft();
        double right = timeRight();
        double now = xOf(report.now());
        gc.setGlobalAlpha(alpha * (off ? 0.5 : 1));
        gc.setFill(WELL);
        gc.fillRoundRect(left - 6, mid - 11, right - left + 12, 22, 6, 6);
        gc.setStroke(FAINT);
        gc.strokeRoundRect(left - 5.5, mid - 10.5, right - left + 11, 21, 6, 6);
        gc.setStroke(Color.rgb(255, 255, 255, 0.035));
        for (double hx = now + 4; hx < right + 4; hx += 6) {
            gc.strokeLine(hx, mid + 9, Math.min(hx + 10, right + 5), mid - 9);
        }
        CronSchedule schedule = task.cron() == null ? null : task.cron().parsedSchedule();
        if (schedule != null && schedule.atReboot()) {
            chip(gc, "at boot", left + 2, mid, off ? GREY : VIOLET, alpha);
        }
        List<Instant> ahead = ahead(task);
        long dense = ahead.size() + task.ran().stream().filter(this::inside).count();
        boolean failedTimer = task.kind() == Task.Kind.TIMER && task.state() == Task.State.FAILED;
        if (dense > 90) {
            // Every minute, or nearly: a band says it better than ninety marks.
            gc.setGlobalAlpha(alpha * 0.55);
            gc.setFill(task.state() == Task.State.MISSED ? AMBER : GREEN);
            gc.fillRoundRect(left, mid - 3, now - left, 6, 4, 4);
            gc.setGlobalAlpha(alpha * 0.35);
            gc.setFill(GREY);
            gc.fillRoundRect(now, mid - 3, right - now, 6, 4, 4);
        } else {
            for (Instant at : ahead) {
                double x = xOf(at);
                gc.setGlobalAlpha(alpha);
                gc.setStroke(off ? GREY : DIM);
                gc.setLineWidth(1.2);
                gc.strokeRoundRect(x - 2.5, mid - 6.5, 5, 13, 4, 4);
            }
            for (Instant at : task.ran()) {
                if (!inside(at)) {
                    continue;
                }
                double x = xOf(at);
                Color mark = failedTimer ? RED : GREEN;
                gc.setGlobalAlpha(alpha * 0.22);
                gc.setFill(mark);
                gc.fillRoundRect(x - 6, mid - 10, 12, 20, 8, 8);
                gc.setGlobalAlpha(alpha);
                gc.fillRoundRect(x - 2.5, mid - 7, 5, 14, 4, 4);
            }
            for (Instant at : task.missed()) {
                if (!inside(at)) {
                    continue;
                }
                double x = xOf(at);
                gc.setGlobalAlpha(alpha * 0.18);
                gc.setFill(RED);
                gc.fillRoundRect(x - 6, mid - 10, 12, 20, 8, 8);
                gc.setGlobalAlpha(alpha);
                gc.setStroke(RED);
                gc.setLineWidth(1.4);
                gc.strokeLine(x - 3.5, mid - 3.5, x + 3.5, mid + 3.5);
                gc.strokeLine(x - 3.5, mid + 3.5, x + 3.5, mid - 3.5);
            }
        }

        // When it runs next, in words, and under it how far along the wait is.
        gc.setGlobalAlpha(alpha);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setFont(TEXT_FONT);
        String next;
        if (off) {
            next = "off";
        } else if (schedule != null && schedule.atReboot()) {
            next = "at boot";
        } else if (task.next() == null) {
            next = "—";
        } else {
            next = "in " + left(Duration.between(report.now(), task.next()));
        }
        boolean soon = !off && task.next() != null && Duration.between(report.now(), task.next()).toMinutes() < 60;
        gc.setFill(off ? MUTED : soon ? CYAN : DIM);
        gc.fillText(next, w - LEFT, mid - 5);
        double along = along(task);
        if (along >= 0) {
            double barRight = w - LEFT;
            double barLeft = barRight - 64;
            gc.setFill(FAINT);
            gc.fillRoundRect(barLeft, mid + 7, 64, 3, 2, 2);
            gc.setFill(soon ? CYAN : GREY);
            gc.fillRoundRect(barLeft, mid + 7, Math.max(2, 64 * along), 3, 2, 2);
        }
    }

    /** How much of the wait between its last run and its next is gone, from 0 to 1, or -1 when unknown. */
    private double along(Task task) {
        if (task.next() == null || task.state() == Task.State.OFF) {
            return -1;
        }
        Instant before = null;
        CronSchedule schedule = task.cron() == null ? null : task.cron().parsedSchedule();
        if (schedule != null && !schedule.atReboot()) {
            before = schedule.previous(report.now(), report.offset(), 32);
        } else if (task.last() != null) {
            before = task.last();
        }
        if (before == null || !before.isBefore(task.next())) {
            return -1;
        }
        double whole = Duration.between(before, task.next()).toMillis();
        double gone = Duration.between(before, report.now()).toMillis();
        return Math.max(0, Math.min(1, gone / whole));
    }

    /** The sign in the square at the head of a lane: a tick, an exclamation mark, a cross, a dash, two bars. */
    private static void glyph(GraphicsContext gc, Task.State state, double x, double mid, Color colour, double t,
                              double alpha) {
        double size = 20;
        double y = mid - size / 2;
        if (state == Task.State.RUNNING) {
            double beat = 0.5 + 0.5 * Math.sin(t * 3);
            gc.setGlobalAlpha(alpha * 0.35 * beat);
            gc.setFill(new RadialGradient(0, 0, x + size / 2, mid, 16, false, CycleMethod.NO_CYCLE,
                    new Stop(0, colour), new Stop(1, Color.TRANSPARENT)));
            gc.fillOval(x - 6, mid - 16, size + 12, 32);
        }
        gc.setGlobalAlpha(alpha);
        gc.setFill(colour.deriveColor(0, 1, 0.22, 1));
        gc.fillRoundRect(x, y, size, size, 6, 6);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y + 0.5, size - 1, size - 1, 6, 6);
        double cx = x + size / 2;
        gc.setLineWidth(1.6);
        switch (state) {
            case OK -> {
                gc.strokeLine(cx - 4.5, mid + 0.5, cx - 1.5, mid + 3.5);
                gc.strokeLine(cx - 1.5, mid + 3.5, cx + 4.5, mid - 3.5);
            }
            case FAILED -> {
                gc.strokeLine(cx, mid - 5, cx, mid + 1.5);
                gc.setFill(colour);
                gc.fillOval(cx - 1.3, mid + 3.5, 2.6, 2.6);
            }
            case MISSED -> {
                gc.strokeLine(cx - 3.5, mid - 3.5, cx + 3.5, mid + 3.5);
                gc.strokeLine(cx - 3.5, mid + 3.5, cx + 3.5, mid - 3.5);
            }
            case RUNNING -> {
                gc.setFill(colour);
                gc.fillOval(cx - 3.5, mid - 3.5, 7, 7);
            }
            case UNCHECKED -> gc.strokeLine(cx - 4, mid, cx + 4, mid);
            case OFF -> {
                gc.strokeLine(cx - 2.5, mid - 4, cx - 2.5, mid + 4);
                gc.strokeLine(cx + 2.5, mid - 4, cx + 2.5, mid + 4);
            }
        }
    }

    private void drawTip(GraphicsContext gc, double w) {
        gc.setGlobalAlpha(1);
        gc.setFont(SMALL);
        double width = width(tip, SMALL) + 14;
        double x = Math.max(LEFT, Math.min(tipX - width / 2, w - LEFT - width));
        double y = tipY - 12;
        gc.setFill(Color.web("#14141c"));
        gc.fillRoundRect(x, y - 9, width, 18, 4, 4);
        gc.setStroke(Color.web("#33333f"));
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y - 8.5, width - 1, 17, 4, 4);
        gc.setFill(TEXT);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.fillText(tip, x + 7, y);
    }

    private static void chip(GraphicsContext gc, String word, double x, double y, Color colour, double in) {
        double width = width(word, SMALL) + 10;
        gc.setGlobalAlpha(in);
        gc.setFill(WELL);
        gc.fillRoundRect(x, y - 7.5, width, 15, 4, 4);
        gc.setGlobalAlpha(in * 0.7);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y - 7, width - 1, 14, 4, 4);
        gc.setGlobalAlpha(in);
        gc.setFill(colour);
        gc.setFont(SMALL);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.fillText(word, x + 5, y);
    }

    // Words and colours, shared with the screen around the board

    static Color colour(Task.State state) {
        return switch (state) {
            case FAILED -> RED;
            case MISSED -> AMBER;
            case RUNNING -> CYAN;
            case OK -> GREEN;
            case UNCHECKED, OFF -> GREY;
        };
    }

    static String word(Task.State state) {
        return switch (state) {
            case FAILED -> "failed";
            case MISSED -> "not seen running";
            case RUNNING -> "running";
            case OK -> "ran";
            case UNCHECKED -> "not checked";
            case OFF -> "off";
        };
    }

    /** A duration the way a person says how long until something: 3h 12m, 2d 4h, 40s. */
    static String left(Duration duration) {
        long seconds = Math.max(0, duration.getSeconds());
        if (seconds < 60) {
            return seconds + "s";
        }
        long minutes = seconds / 60;
        if (minutes < 60) {
            return minutes + "m";
        }
        long hours = minutes / 60;
        if (hours < 48) {
            return hours + "h " + (minutes % 60) + "m";
        }
        return hours / 24 + "d " + (hours % 24) + "h";
    }

    private static double ease(double value) {
        double v = Math.max(0, Math.min(1, value));
        return 1 - Math.pow(1 - v, 3);
    }

    private static double width(String text, Font font) {
        Text measure = new Text(text);
        measure.setFont(font);
        return measure.getLayoutBounds().getWidth();
    }

    private static String clip(String text, Font font, double room) {
        if (width(text, font) <= room) {
            return text;
        }
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", font) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }
}
