package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The day of a server's tasks: a lane each over twenty-four hours, a mark where it ran, a cross where it should have
 * and was not seen, a hollow mark where it runs next, the server's own clock as a red line down them all. What needs
 * looking at is on top; what the system brought for itself is behind one line.
 */
final class TasksDay extends Flow {

    private static final double AXIS = 30;
    private static final double LANE = 46;
    private static final double FOLD = 34;
    private static final double LEFT = 14;
    private static final Duration PAST = Duration.ofHours(18);
    private static final Duration AHEAD = Duration.ofHours(6);
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final Color FAINT = Color.web("#24242f");
    private static final Color LANE_HOVER = Color.rgb(255, 255, 255, 0.022);
    private static final Color LANE_CHOSEN = Color.rgb(255, 255, 255, 0.045);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private TasksReport report = TasksReport.EMPTY;
    private List<Task> seen = List.of();
    private List<Task> system = List.of();
    private String chosen = "";
    private boolean unfolded;
    private Consumer<String> onPick = key -> { };
    private double offset;
    private double pointerX = -1;
    private double pointerY = -1;

    TasksDay() {
        super(120);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(at(pointerY) != null || onFold(pointerY) ? Cursor.HAND : Cursor.DEFAULT);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnScroll(event -> {
            offset = Fibers.clamp(offset - event.getDeltaY(), 0, Math.max(0, content() - getHeight()));
            event.consume();
            paint();
        });
        setOnMouseClicked(event -> {
            if (onFold(event.getY())) {
                unfolded = !unfolded;
                offset = Fibers.clamp(offset, 0, Math.max(0, content() - getHeight()));
                paint();
                return;
            }
            Task task = at(event.getY());
            if (task != null) {
                onPick.accept(task.key());
            }
        });
    }

    void setOnPick(Consumer<String> onPick) {
        this.onPick = onPick;
    }

    /** @param tasks in the order they are read: what needs looking at first */
    void show(TasksReport report, List<Task> tasks, String chosen) {
        this.report = report;
        this.chosen = chosen == null ? "" : chosen;
        List<Task> mine = new ArrayList<>();
        List<Task> theirs = new ArrayList<>();
        for (Task task : tasks) {
            boolean trouble = task.state() == Task.State.FAILED || task.state() == Task.State.MISSED
                    || task.state() == Task.State.RUNNING;
            (TaskWords.system(task) && !trouble ? theirs : mine).add(task);
        }
        if (mine.isEmpty()) {
            mine = theirs;
            theirs = List.of();
        }
        seen = List.copyOf(mine);
        system = List.copyOf(theirs);
        if (system.stream().anyMatch(task -> task.key().equals(this.chosen))) {
            unfolded = true;
        }
        offset = Fibers.clamp(offset, 0, Math.max(0, content() - getHeight()));
        paint();
    }

    /** How tall it would like to be. */
    double content() {
        return AXIS + seen.size() * LANE + (system.isEmpty() ? 0 : FOLD + (unfolded ? system.size() * LANE : 0)) + 6;
    }

    private Task at(double y) {
        if (y < AXIS) {
            return null;
        }
        double in = y - AXIS + offset;
        int index = (int) Math.floor(in / LANE);
        if (index >= 0 && index < seen.size()) {
            return seen.get(index);
        }
        if (!unfolded) {
            return null;
        }
        double after = in - seen.size() * LANE - FOLD;
        int other = (int) Math.floor(after / LANE);
        return after >= 0 && other < system.size() ? system.get(other) : null;
    }

    private boolean onFold(double y) {
        double in = y - AXIS + offset - seen.size() * LANE;
        return y >= AXIS && !system.isEmpty() && in >= 0 && in <= FOLD;
    }

    // Drawing

    private double timeLeft(double w) {
        return Math.max(170, Math.min(270, w * 0.31));
    }

    private double timeRight(double w) {
        return w - 118;
    }

    private double xOf(Instant at, double w) {
        Instant from = report.now().minus(PAST);
        double share = Duration.between(from, at).toSeconds() / (double) PAST.plus(AHEAD).toSeconds();
        return timeLeft(w) + (timeRight(w) - timeLeft(w)) * share;
    }

    private boolean inside(Instant at) {
        return !at.isBefore(report.now().minus(PAST)) && !at.isAfter(report.now().plus(AHEAD));
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (seen.isEmpty()) {
            return;
        }
        axis(gc, w);
        gc.save();
        gc.beginPath();
        gc.rect(0, AXIS, w, h - AXIS);
        gc.closePath();
        gc.clip();
        Task hot = pointerY < 0 ? null : at(pointerY);
        double y = AXIS - offset;
        for (Task task : seen) {
            lane(gc, task, y, w, h, t, task == hot);
            y += LANE;
        }
        if (!system.isEmpty()) {
            fold(gc, y, w, onFold(pointerY));
            y += FOLD;
            if (unfolded) {
                for (Task task : system) {
                    lane(gc, task, y, w, h, t, task == hot);
                    y += LANE;
                }
            }
        }
        // Now, down every lane, on the server's own clock.
        double now = Math.round(xOf(report.now(), w)) + 0.5;
        gc.setStroke(KuboCard.RED.deriveColor(0, 1, 1, 0.8));
        gc.setLineWidth(1);
        gc.setLineDashes(3, 4);
        gc.strokeLine(now, AXIS, now, Math.min(h, y));
        gc.setLineDashes();
        gc.restore();
        double content = content();
        if (content > h + 1) {
            double track = h - AXIS;
            double size = Math.max(24, track * track / (content - AXIS));
            gc.setFill(Color.web("#262633"));
            gc.fillRect(w - 4, AXIS + (track - size) * Math.min(1, offset / Math.max(1, content - h)), 4, size);
        }
    }

    private void axis(GraphicsContext gc, double w) {
        Instant from = report.now().minus(PAST);
        Instant to = report.now().plus(AHEAD);
        double y = 13;
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setFont(SMALL);
        double perHour = (timeRight(w) - timeLeft(w)) / 24;
        int every = perHour * 3 >= 46 ? 3 : 6;
        double now = xOf(report.now(), w);
        LocalDateTime hour = LocalDateTime.ofInstant(from, report.offset()).truncatedTo(ChronoUnit.HOURS).plusHours(1);
        while (!hour.toInstant(report.offset()).isAfter(to)) {
            double x = xOf(hour.toInstant(report.offset()), w);
            if (hour.getHour() % every == 0) {
                gc.setStroke(FAINT);
                gc.setLineWidth(1);
                gc.strokeLine(x, AXIS - 6, x, AXIS - 1);
                if (Math.abs(x - now) > 40) {
                    gc.setFill(hour.getHour() == 0 ? TEXT : QUIET);
                    gc.fillText(CLOCK.format(hour), x, y);
                }
            }
            hour = hour.plusHours(1);
        }
        String clock = CLOCK.format(LocalDateTime.ofInstant(report.now(), report.offset()));
        gc.setFill(KuboCard.RED);
        gc.fillRect(now - 21, y - 8, 42, 16);
        gc.setFill(WELL);
        gc.setFont(NAME);
        gc.fillText(clock, now, y + 0.5);
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setStroke(FAINT);
        gc.strokeLine(LEFT, AXIS - 0.5, w - 10, AXIS - 0.5);
    }

    private void fold(GraphicsContext gc, double top, double w, boolean hot) {
        double y = top + FOLD / 2;
        write(gc, t("system"), LEFT, y, KuboCard.RED, SMALL, TextAlignment.LEFT);
        double x = LEFT + width(t("system"), SMALL) + 8;
        String count = String.valueOf(system.size());
        write(gc, count, x, y, QUIET, SMALL, TextAlignment.LEFT);
        x += width(count, SMALL) + 12;
        String verb = unfolded ? t("hide") : t("show");
        double vx = w - 14 - width(verb, SMALL);
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(x, y, vx - 12, y);
        write(gc, verb, vx, y, hot ? TEXT : MUTED, SMALL, TextAlignment.LEFT);
        gc.strokeLine(vx, y + 9, w - 14, y + 9);
    }

    private void lane(GraphicsContext gc, Task task, double top, double w, double h, double t, boolean hot) {
        if (top > h || top + LANE < AXIS) {
            return;
        }
        double mid = top + LANE / 2;
        boolean picked = task.key().equals(chosen);
        boolean off = task.state() == Task.State.OFF;
        Color colour = TasksBoard.colour(task.state());
        if (picked || hot) {
            gc.setFill(picked ? LANE_CHOSEN : LANE_HOVER);
            gc.fillRect(0, top + 1, w - 6, LANE - 2);
            if (picked) {
                gc.setFill(colour);
                gc.fillRect(0, top + 1, 2, LANE - 2);
            }
        }
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        gc.strokeLine(LEFT, top + LANE - 0.5, w - 10, top + LANE - 0.5);

        // How it has been going, its name, and when it runs.
        double side = 20;
        gc.setFill(colour.deriveColor(0, 1, 0.2, 1));
        gc.fillRoundRect(LEFT, mid - side / 2, side, side, 5, 5);
        gc.setStroke(colour);
        gc.strokeRoundRect(LEFT + 0.5, mid - side / 2 + 0.5, side - 1, side - 1, 5, 5);
        Glyph.Kind sign = switch (task.state()) {
            case OK -> Glyph.Kind.CHECK;
            case FAILED, MISSED -> Glyph.Kind.CROSS;
            case RUNNING -> Glyph.Kind.PULSE;
            case UNCHECKED, OFF -> Glyph.Kind.CLOCK;
        };
        sign(gc, sign, LEFT + 4.5, mid - 5.5, 11, colour);
        double nameX = LEFT + side + 10;
        double room = timeLeft(w) - nameX - 14;
        write(gc, cut(task.title(), NAME, room), nameX, mid - 8, off ? MUTED : TEXT, NAME, TextAlignment.LEFT);
        write(gc, cut(TaskWords.when(task), SMALL, room), nameX, mid + 8, QUIET, SMALL, TextAlignment.LEFT);

        // Its day.
        double left = timeLeft(w);
        double right = timeRight(w);
        double now = xOf(report.now(), w);
        gc.setStroke(FAINT);
        gc.strokeLine(left, mid, right, mid);
        List<Instant> ahead = ahead(task);
        long dense = ahead.size() + task.ran().stream().filter(this::inside).count();
        Color ran = task.kind() == Task.Kind.TIMER && task.state() == Task.State.FAILED ? KuboCard.RED : KuboCard.GREEN;
        CronSchedule schedule = task.cron() == null ? null : task.cron().parsedSchedule();
        if (schedule != null && schedule.atReboot()) {
            write(gc, t("at boot"), left + 6, mid - 9, off ? QUIET : KuboCard.VIOLET, SMALL, TextAlignment.LEFT);
        }
        if (dense > 90) {
            // Every few minutes: a band says it better than a hundred marks.
            gc.setFill(ran.deriveColor(0, 1, 1, 0.55));
            gc.fillRect(left, mid - 2, Math.max(0, now - left), 4);
            gc.setFill(QUIET.deriveColor(0, 1, 1, 0.5));
            gc.fillRect(now, mid - 2, right - now, 4);
        } else {
            for (Instant at : ahead) {
                double x = xOf(at, w);
                gc.setStroke(off ? QUIET : MUTED);
                gc.setLineWidth(1);
                gc.strokeRect(Math.round(x) - 2.5, mid - 6.5, 5, 13);
            }
            for (Instant at : task.ran()) {
                if (inside(at)) {
                    gc.setFill(ran);
                    gc.fillRect(Math.round(xOf(at, w)) - 2, mid - 7, 4, 14);
                }
            }
        }
        long missed = task.missed().stream().filter(this::inside).count();
        if (missed > 40) {
            gc.setFill(KuboCard.RED.deriveColor(0, 1, 1, 0.6));
            gc.fillRect(left, mid + 6, Math.max(0, now - left), 2);
        } else {
            for (Instant at : task.missed()) {
                if (inside(at)) {
                    stop(gc, xOf(at, w), mid, KuboCard.RED);
                }
            }
        }

        // When it runs next, and under it how it went.
        String next = off ? TaskWords.state(task.state()) : task.next() == null ? "—"
                : TaskWords.in(Duration.between(report.now(), task.next()));
        boolean soon = !off && task.next() != null && Duration.between(report.now(), task.next()).toMinutes() < 60;
        write(gc, next, w - 14, mid - 8, off ? QUIET : soon ? KuboCard.CYAN : TEXT, SMALL, TextAlignment.RIGHT);
        String went = switch (task.state()) {
            case MISSED -> task.missed().size() == 1 ? t("1 missed") : t("{0} missed", task.missed().size());
            case OK -> task.last() == null ? TaskWords.state(task.state())
                    : TaskWords.ago(Duration.between(task.last(), report.now()));
            case OFF -> "";
            default -> TaskWords.state(task.state());
        };
        write(gc, went, w - 14, mid + 8, colour, SMALL, TextAlignment.RIGHT);
    }

    /** The runs to come in what is drawn. */
    private List<Instant> ahead(Task task) {
        if (task.state() == Task.State.OFF) {
            return List.of();
        }
        CronSchedule schedule = task.cron() == null ? null : task.cron().parsedSchedule();
        if (schedule != null) {
            return schedule.atReboot() ? List.of() : schedule.between(report.now(), report.now().plus(AHEAD),
                    report.offset(), 200);
        }
        return task.next() != null && inside(task.next()) ? List.of(task.next()) : List.of();
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font,
                              TextAlignment align) {
        gc.setTextAlign(align);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    private static String cut(String words, Font font, double room) {
        if (width(words, font) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width(kept + "…", font) > room) {
            kept = kept.substring(0, kept.length() - 1);
        }
        return kept + "…";
    }
}
