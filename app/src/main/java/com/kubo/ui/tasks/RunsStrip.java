package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ClickMap;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * The runs of a task: a bar for each, as tall as it was long and in the colour of how it went, up to now; after now, the
 * ones to come. The one that is picked says when it was and how it ended, over the bars.
 */
final class RunsStrip extends ClickMap {

    /** What can be asked for here; a word is not there when what it does would change nothing. */
    interface Hands {

        /** One of its runs, to read what it wrote. */
        void pick(Run run);

        /** What it wrote, over the whole screen; null when there is nothing to read. */
        Runnable enlarge();

        /** Reads again as root, null when it would change nothing. */
        Runnable root();
    }

    static final double TALL = 76;
    private static final double EACH = 12;
    private static final double BARS = 34;

    private TasksReport report = TasksReport.EMPTY;
    private Task task;
    private Supplier<Instant> clock = Instant::now;
    private Run picked;
    private Hands hands;

    RunsStrip() {
        super(false);
    }

    /**
     * @param picked the run whose output is read, null for none
     * @param hands  what may be asked for, null in a picture nobody acts on
     */
    void show(TasksReport read, Task task, Supplier<Instant> clock, Run picked, Hands hands) {
        this.report = read;
        this.task = task;
        this.clock = clock;
        this.picked = picked;
        this.hands = hands;
        paint();
    }

    /** The same, at another moment. */
    void tick() {
        paint();
    }

    static boolean same(Run run, Run other) {
        return run != null && other != null && run.at().equals(other.at()) && run.log().equals(other.log());
    }

    /** How tall it is: without a run to draw, only what is said of them. */
    static double tall(Task task) {
        return task.runs().isEmpty() ? 22 : TALL;
    }

    /** How many there are and how many went wrong, empty when none is known. */
    static String many(Task task) {
        List<Run> runs = task.runs();
        if (runs.isEmpty()) {
            return "";
        }
        long bad = runs.stream().filter(Run::bad).count();
        return (runs.size() == 1 ? t("1 run") : t("{0} runs", runs.size())) + (bad == 0 ? "" : "  ·  " + (bad == 1
                ? t("1 went wrong") : t("{0} went wrong", bad)));
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (task == null) {
            return;
        }
        Instant now = clock.get();
        ZoneId zone = report.zone();
        double base = 20 + BARS;
        List<Instant> coming = task.coming(report, 3);
        double ahead = coming.isEmpty() ? 14 : coming.size() * EACH + 96;
        double nowX = Math.round(w - ahead);
        List<Run> runs = task.runs();
        int most = (int) Math.floor((nowX - 8) / EACH);
        List<Run> shown = runs.subList(Math.max(0, runs.size() - most), runs.size());
        double longest = shown.stream().map(Run::took).filter(Objects::nonNull).mapToDouble(Duration::toMillis).max().orElse(0);
        if (shown.isEmpty()) {
            // A line of time with nothing on it says less than its absence.
            caption(gc, shown, null, 7, w, now);
            return;
        }
        line(gc, 0, base, nowX - 6, base, RULE);

        Run said = picked;
        double x = nowX - 6 - shown.size() * EACH;
        for (Run run : shown) {
            boolean on = same(run, picked);
            boolean hot = hands != null && hit(x, 16, EACH, BARS + 12, () -> hands.pick(run));
            if (hot) {
                said = run;
            }
            if (on || hot) {
                gc.setFill(on ? PICKED : HOVER);
                gc.fillRect(x, 17, EACH, BARS + 3);
            }
            bar(gc, run, x + 2, base, EACH - 4, longest);
            if (on) {
                gc.setFill(MapSigns.CYAN);
                gc.fillRect(x + 1, base + 2, EACH - 2, 2);
            }
            x += EACH;
        }

        coming(gc, coming, nowX, base, w, now);
        caption(gc, shown, said, 7, w, now);
        under(gc, shown, base + 12, nowX, now, longest);
    }

    /** Now, and what comes after. */
    private void coming(GraphicsContext gc, List<Instant> coming, double nowX, double base, double w, Instant now) {
        gc.setFill(MapSigns.CYAN);
        gc.fillRect(nowX, 18, 1, BARS + 6);
        double next = nowX + 8;
        for (Instant at : coming) {
            gc.setStroke(faded(MapSigns.CYAN, at.equals(coming.get(0)) ? 0.9 : 0.45));
            gc.setLineWidth(1);
            gc.setLineDashes(2, 2);
            gc.strokeRect(Math.round(next) + 0.5, base - 14.5, EACH - 5, 14);
            gc.setLineDashes();
            next += EACH;
        }
        if (!coming.isEmpty()) {
            write(gc, TaskWords.clock(coming.get(0), report.zone()), next + 4, base - 7, MapSigns.CYAN, SMALL);
            write(gc, cut(TaskWords.day(coming.get(0), now, report.zone()), SMALL, w - next - 4), next + 4, base + 12, MUTED,
                    SMALL);
        }
    }

    /** The run that is pointed at, or the one that is picked: when it was, how it ended, how long it took. */
    private void caption(GraphicsContext gc, List<Run> shown, Run said, double y, double w, Instant now) {
        double end = w;
        Runnable enlarge = hands == null ? null : hands.enlarge();
        if (enlarge != null) {
            end -= width(t("enlarge"), SMALL);
            verb(gc, t("enlarge"), end, y, MapSigns.CYAN, enlarge);
            end -= 18;
        }
        Run failure = shown.stream().filter(run -> run.result() == Run.Result.FAILED).reduce((one, other) -> other).orElse(null);
        if (failure != null && hands != null && !same(failure, picked)) {
            end -= width(t("last failure"), SMALL);
            verb(gc, t("last failure"), end, y, MapSigns.ALERT, () -> hands.pick(failure));
            end -= 18;
        }
        if (shown.isEmpty()) {
            nothing(gc, y);
            return;
        }
        if (said == null) {
            return;
        }
        double x = write(gc, TaskWords.moment(said.at(), now, report.zone()), 0, y, TEXT, SMALL) + 12;
        Color ink = said.result() == Run.Result.STARTED ? MUTED : TaskInk.of(said.result());
        x += write(gc, cut(TaskWords.result(said), SMALL, end - x), x, y, ink, SMALL) + 12;
        Duration took = said.result() == Run.Result.RUNNING ? Duration.between(said.at(), now) : said.took();
        if (took != null && said.result() != Run.Result.STARTED) {
            write(gc, cut(TaskWords.took(took), SMALL, end - x), x, y, MUTED, SMALL);
        }
    }

    private void nothing(GraphicsContext gc, double y) {
        boolean waiting = !report.found().read();
        boolean closed = report.found().closed() && task.kind() == Task.Kind.CRON;
        double wide = write(gc, waiting ? t("reading its runs…") : closed ? t("its runs: needs root") : t("no run known yet"), 0,
                y, closed && !waiting ? MapSigns.AMBER : MUTED, SMALL);
        Runnable root = closed && !waiting && hands != null ? hands.root() : null;
        if (root != null) {
            verb(gc, t("read as root"), wide + 16, y, MapSigns.CYAN, root);
        }
    }

    /** Where they start, where now is, and how long the tallest one took, at its height. */
    private void under(GraphicsContext gc, List<Run> shown, double y, double nowX, Instant now, double longest) {
        double first = nowX - 6 - shown.size() * EACH;
        String since = TaskWords.moment(shown.get(0).at(), now, report.zone());
        String word = Words.context("time", "now");
        double limit = nowX - 2 - width(word, SMALL) - 12 - width(since, SMALL);
        if (limit >= 0) {
            write(gc, since, Math.max(0, Math.min(first, limit)), y, MUTED, SMALL);
        }
        writeTo(gc, word, nowX + 1, y, MapSigns.CYAN, SMALL);
        String most = TaskWords.took(Duration.ofMillis((long) longest));
        if (longest >= 1_000 && first > width(most, SMALL) + 8) {
            writeTo(gc, most, first - 6, 26, QUIET, SMALL);
        }
    }

    private static void bar(GraphicsContext gc, Run run, double x, double base, double wide, double longest) {
        Color colour = TaskInk.of(run.result());
        Duration took = run.took();
        double tall = took == null || longest <= 0 ? 8 : Math.max(4, Math.round(BARS * took.toMillis() / longest));
        if (!run.ran()) {
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.setLineDashes(2, 2);
            gc.strokeRect(Math.round(x) + 0.5, base - 13.5, wide - 1, 13);
            gc.setLineDashes();
            return;
        }
        if (run.result() == Run.Result.STARTED) {
            gc.setStroke(faded(colour, 0.7));
            gc.setLineWidth(1);
            gc.strokeRect(Math.round(x) + 0.5, base - 7.5, wide - 1, 7);
            return;
        }
        gc.setFill(faded(colour, run.result() == Run.Result.OK ? 0.75 : 0.95));
        gc.fillRect(Math.round(x), base - tall, wide, tall);
    }
}
