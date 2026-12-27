package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.TasksReport;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ClickMap;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** When something runs, where there is little room: its clock, and beside it the words of it and its next times. */
public final class NextRuns extends ClickMap {

    private static final double RADIUS = 46;
    private static final double TALL = 2 * RADIUS + 26;

    private final TasksReport report;
    private CronSchedule schedule;
    private Map<String, String> settings = Map.of();
    private boolean named = true;

    public NextRuns(TasksReport report) {
        super(false);
        this.report = report;
        setMinHeight(TALL);
        setPrefHeight(TALL);
        setMaxHeight(Region.USE_PREF_SIZE);
    }

    /** Without the words of it, where they are written above it already. */
    public NextRuns unnamed() {
        named = false;
        return this;
    }

    /**
     * @param schedule null while there is none to show
     * @param settings what its crontab sets for it
     */
    public void show(CronSchedule schedule, Map<String, String> settings) {
        this.schedule = schedule;
        this.settings = settings;
        paint();
    }

    @Override
    protected double content(double width) {
        return TALL;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        ZoneId own = report.zone(settings);
        if (schedule == null || own == null) {
            return;
        }
        Instant now = report.now();
        ZoneId zone = report.zone();
        double middle = Dial.reach(RADIUS) + 3;
        Dial.draw(gc, middle, middle, RADIUS, Dial.Face.of(schedule, own, now, zone));
        List<Instant> next = schedule.atReboot() ? List.of() : schedule.next(now, own, 3);
        List<String> said = named ? wrapped(TaskWords.when(schedule, settings, report), NAME, w - 2 * middle - 18, 2) : List.of();
        int times = schedule.atReboot() ? 0 : Math.max(1, next.size());
        double x = 2 * middle + 14;
        double y = middle - (said.size() * 17 + (said.isEmpty() || times == 0 ? 0 : 6) + times * 16) / 2.0 + 8;
        for (String line : said) {
            write(gc, line, x, y, next.isEmpty() && !schedule.atReboot() ? MapSigns.ALERT : TEXT, NAME);
            y += 17;
        }
        y += said.isEmpty() ? 0 : 6;
        if (next.isEmpty() && !schedule.atReboot()) {
            write(gc, t("this date never comes"), x, y, MUTED, SMALL);
        }
        for (Instant at : next) {
            write(gc, TaskWords.moment(at, now, zone), x, y, at.equals(next.get(0)) ? MapSigns.CYAN : MUTED, SMALL);
            y += 16;
        }
    }
}
