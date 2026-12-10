package com.kubo.ui.tasks;

import com.kubo.model.tasks.CronSchedule;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * A schedule, drawn: the days to come as lanes of twenty-four hours, a mark at every run, the server's clock as a
 * red line and the next run lit. "30 3 * * 1-5" stops being five fields to decode and becomes five marks on five
 * lanes, none at the weekend. A schedule that runs less than once a week is drawn over five weeks instead, and
 * one that runs at boot has no time to draw: it says so with its sign.
 */
public final class ScheduleStrip extends Flow {

    private static final Locale LANGUAGE = com.kubo.i18n.Words.french() ? Locale.FRENCH : Locale.ENGLISH;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d", LANGUAGE);
    private static final DateTimeFormatter WEEK = DateTimeFormatter.ofPattern("d MMM", LANGUAGE);
    private static final DateTimeFormatter NEXT = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", LANGUAGE);
    private static final Color RUN = KuboCard.CYAN;

    private final Instant now;
    private final ZoneOffset offset;
    private CronSchedule schedule;
    // Worked out once per change, not per frame: a run every minute is ten thousand marks a week.
    private boolean weekly;
    private LocalDateTime start;
    private Instant from;
    private List<Instant> runs = List.of();
    private Instant next;

    public ScheduleStrip(Instant now, ZoneOffset offset) {
        super(148);
        this.now = now;
        this.offset = offset;
    }

    /** @param schedule the schedule the choices make, or null when they make none yet */
    public void show(CronSchedule schedule) {
        this.schedule = schedule;
        if (schedule != null && !schedule.atReboot()) {
            weekly = !schedule.between(now, now.plus(Duration.ofDays(7)), offset, 1).isEmpty();
            start = LocalDateTime.ofInstant(now, offset).toLocalDate().atStartOfDay();
            from = start.toInstant(offset);
            Instant to = from.plus((weekly ? Duration.ofDays(1) : Duration.ofDays(7)).multipliedBy(weekly ? 7 : 5));
            runs = schedule.between(from, to, offset, 7 * 24 * 60);
            next = schedule.between(now, to, offset, 1).stream().findFirst().orElse(null);
        }
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (schedule == null) {
            text(gc, "—", 18, h / 2, QUIET);
            return;
        }
        if (schedule.atReboot()) {
            sign(gc, Glyph.Kind.RESTART, w / 2 - 70, h / 2 - 11, 22, RUN);
            text(gc, com.kubo.i18n.Words.t("at every boot"), w / 2 - 40, h / 2, RUN);
            return;
        }
        int lanes = weekly ? 7 : 5;
        Duration lane = weekly ? Duration.ofDays(1) : Duration.ofDays(7);

        double left = 70;
        double right = w - 18;
        double top = 24;
        double row = (h - top - 26) / lanes;

        // The axis: hours of a day, or days of a week.
        gc.setTextAlign(TextAlignment.CENTER);
        int steps = weekly ? 4 : 7;
        for (int i = 0; i <= steps; i++) {
            double x = left + (right - left) * i / steps;
            gc.setStroke(Color.web("#1e1e28"));
            gc.setLineWidth(1);
            gc.strokeLine(x, top - 4, x, top + lanes * row);
            gc.setFont(SMALL);
            gc.setFill(QUIET);
            if (weekly) {
                gc.fillText(String.format(Locale.ROOT, "%02d", i * 6), x, top - 12);
            } else if (i < steps) {
                // Each column is a day of the week, named from the day the lanes start on.
                String name = small(start.plusDays(i).getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT,
                        LANGUAGE));
                gc.fillText(name, x + (right - left) / steps / 2, top - 12);
            }
        }
        gc.setTextAlign(TextAlignment.LEFT);

        // The lanes.
        for (int i = 0; i < lanes; i++) {
            double y = top + i * row + row / 2;
            LocalDateTime day = start.plus(lane.multipliedBy(i));
            text(gc, small((weekly ? DAY : WEEK).format(day)), 18, y, i == 0 ? TEXT : MUTED);
            gc.setStroke(Color.web("#262633"));
            gc.setLineWidth(1);
            gc.strokeLine(left, y, right, y);
        }

        // Every run, as a mark on its lane.
        gc.setFill(RUN.deriveColor(0, 1, 1, 0.8));
        for (Instant run : runs) {
            double[] at = place(run, from, lane, lanes, left, right, top, row);
            gc.fillRect(at[0] - 0.8, at[1] - row * 0.32, 1.6, row * 0.64);
        }

        // The server's clock.
        double[] clock = place(now, from, lane, lanes, left, right, top, row);
        gc.setStroke(KuboCard.RED);
        gc.setLineWidth(1);
        gc.strokeLine(clock[0], clock[1] - row * 0.5, clock[0], clock[1] + row * 0.5);

        // The next run, lit, and a traveller going from now to it on its lane.
        if (next != null) {
            double[] at = place(next, from, lane, lanes, left, right, top, row);
            double pulse = 0.5 + 0.5 * Math.sin(t * 3);
            gc.setFill(RUN.deriveColor(0, 1, 1, 0.18 + 0.12 * pulse));
            gc.fillOval(at[0] - 7, at[1] - 7, 14, 14);
            gc.setFill(RUN);
            gc.fillOval(at[0] - 3, at[1] - 3, 6, 6);
            String words = com.kubo.i18n.Words.context("strip", "next") + "  "
                    + small(NEXT.format(LocalDateTime.ofInstant(next, offset)));
            text(gc, words, left, h - 12, RUN);
            long minutes = Duration.between(now, next).toMinutes();
            text(gc, minutes < 60 ? com.kubo.i18n.Words.t("in {0} min", minutes)
                    : minutes < 48 * 60 ? com.kubo.i18n.Words.t("in {0} h", minutes / 60)
                    : com.kubo.i18n.Words.t("in {0} days", minutes / 1440), left + words.length() * 6.4 + 14, h - 12,
                    MUTED);
        } else {
            text(gc, com.kubo.i18n.Words.t("no run in this span"), left, h - 12, QUIET);
        }
        if (runs.size() >= 7 * 24 * 60) {
            text(gc, com.kubo.i18n.Words.t("every minute"), right - 80, h - 12, MUTED);
        }
    }

    /** A date's words in lower case, without the dots French puts after short names. */
    private static String small(String text) {
        return text.replace(".", "").toLowerCase(LANGUAGE);
    }

    /** Where an instant sits: its lane, and how far along it. */
    private static double[] place(Instant at, Instant from, Duration lane, int lanes, double left, double right,
                                  double top, double row) {
        long into = Duration.between(from, at).toSeconds();
        long length = lane.toSeconds();
        int index = (int) Math.max(0, Math.min(lanes - 1, into / length));
        double share = (into - index * length) / (double) length;
        return new double[]{left + (right - left) * share, top + index * row + row / 2};
    }
}
