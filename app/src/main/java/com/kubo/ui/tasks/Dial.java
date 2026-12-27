package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Run;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The clock of a task: the whole day around, midnight on top, a notch at each time it runs, and in the middle how long
 * until the next. A task that comes back within the hour has the clock of an hour instead. What ran today has the colour
 * of how it went.
 */
final class Dial {

    private static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 17);
    private static final Font LESS = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Color RING = Color.web("#33333f");

    /**
     * What it shows.
     *
     * @param schedule when it runs, null when five fields do not say it
     * @param own      the clock its hours are read on
     * @param zone     the clock that is drawn, the server's
     * @param next     when it runs next, null when it does not or nobody knows
     * @param runs     what is known of it, for the ones of today
     * @param above    a word over the big one, may be empty
     * @param big      how long until the next, or how it is
     * @param below    a word under it, may be empty
     * @param ink      the colour of the big word
     * @param still    drawn as for something that does not run
     */
    record Face(CronSchedule schedule, ZoneId own, Instant now, ZoneId zone, Instant next, List<Run> runs, String above,
                String big, String below, Color ink, boolean still) {

        /** The clock of a schedule nothing has run by yet. */
        static Face of(CronSchedule schedule, ZoneId own, Instant now, ZoneId zone) {
            if (schedule.atReboot()) {
                return new Face(schedule, own, now, zone, null, List.of(), "", t("at boot"), "", ClickMap.TEXT, false);
            }
            Instant next = schedule.next(now, own);
            if (next == null) {
                return new Face(schedule, own, now, zone, null, List.of(), "", t("never"), "", MapSigns.ALERT, true);
            }
            return new Face(schedule, own, now, zone, next, List.of(), Words.context("next", "in"),
                    TaskWords.left(Duration.between(now, next)), TaskWords.day(next, now, zone), ClickMap.TEXT, false);
        }
    }

    private Dial() {
    }

    /** How far from its middle the dial reaches, notches and all. */
    static double reach(double r) {
        return r + 9;
    }

    /** Whether an hour is the better clock: it runs several times in every hour of the day. */
    static boolean hourly(CronSchedule schedule) {
        return schedule != null && schedule.every() > 0 && schedule.every() <= 30;
    }

    static void draw(GraphicsContext gc, double cx, double cy, double r, Face face) {
        boolean hour = hourly(face.schedule());
        gc.setLineDashes();
        gc.setStroke(RING);
        gc.setLineWidth(1);
        if (face.still()) {
            gc.setLineDashes(2, 4);
        }
        gc.strokeOval(cx - r, cy - r, 2 * r, 2 * r);
        gc.setLineDashes();
        marks(gc, cx, cy, r, hour, Flow.width(face.big(), font(face, r)));

        LocalDateTime now = LocalDateTime.ofInstant(face.now(), face.zone());
        double hand = hour ? (now.getMinute() + now.getSecond() / 60.0) / 60 : (now.getHour() * 60 + now.getMinute()) / 1440.0;
        if (!face.still()) {
            notches(gc, cx, cy, r, face, hour, now);
        }
        // From now to the next, the way the hand goes; more than a turn away, only the notch says where.
        if (face.next() != null && !face.still()) {
            Duration away = Duration.between(face.now(), face.next());
            double turn = away.toSeconds() / (hour ? 3_600.0 : 86_400.0);
            if (turn > 0 && turn < 1) {
                gc.setStroke(MapSigns.faded(MapSigns.CYAN, 0.5));
                gc.setLineWidth(2);
                gc.strokeArc(cx - r + 5, cy - r + 5, 2 * r - 10, 2 * r - 10, 90 - hand * 360, -turn * 360, ArcType.OPEN);
            }
        }
        spoke(gc, cx, cy, r - 13, r + 1, hand, Flow.TEXT, 1.2);
        words(gc, cx, cy, r, face);
    }

    /** @param middle how wide the word in the middle is */
    private static void marks(GraphicsContext gc, double cx, double cy, double r, boolean hour, double middle) {
        int count = hour ? 12 : 24;
        for (int i = 0; i < count; i++) {
            boolean quarter = i % (count / 4) == 0;
            spoke(gc, cx, cy, r - (quarter ? 5 : 3), r, i / (double) count, quarter ? MapSigns.MUTED : RING, 1);
        }
        String[] names = hour ? new String[]{":00", ":15", ":30", ":45"} : new String[]{"0 h", "6", "12", "18"};
        gc.setFont(Flow.SMALL);
        gc.setFill(MapSigns.MUTED);
        gc.setTextBaseline(VPos.CENTER);
        double in = r - 14;
        // The word in the middle has the room, when it needs it.
        boolean beside = middle < 2 * r - 44;
        gc.setTextAlign(TextAlignment.CENTER);
        gc.fillText(names[0], cx, cy - in + 1);
        gc.fillText(names[2], cx, cy + in - 1);
        if (beside) {
            gc.setTextAlign(TextAlignment.RIGHT);
            gc.fillText(names[1], cx + r - 8, cy);
            gc.setTextAlign(TextAlignment.LEFT);
            gc.fillText(names[3], cx - r + 8, cy);
        }
    }

    /** One for each time it runs on this turn: how it went when that is behind, bright for the next, dim after. */
    private static void notches(GraphicsContext gc, double cx, double cy, double r, Face face, boolean hour, LocalDateTime now) {
        double nextAt = -1;
        if (face.next() != null) {
            nextAt = share(LocalDateTime.ofInstant(face.next(), face.zone()), hour);
        }
        if (face.schedule() != null && !face.schedule().atReboot()) {
            LocalDateTime from = hour ? now.truncatedTo(ChronoUnit.HOURS) : now.toLocalDate().atStartOfDay();
            int count = hour ? face.schedule().minutes().cardinality() : face.schedule().perDay();
            // So many that they would touch: a band says the same.
            double wide = count > 144 ? 1.2 : 2.2;
            for (int minute = face.schedule().minutes().nextSetBit(0); minute >= 0;
                    minute = face.schedule().minutes().nextSetBit(minute + 1)) {
                for (int at = hour ? 0 : face.schedule().hours().nextSetBit(0); at >= 0;
                        at = hour ? -1 : face.schedule().hours().nextSetBit(at + 1)) {
                    LocalDateTime time = here(face, hour ? from.plusMinutes(minute) : from.plusHours(at).plusMinutes(minute), hour);
                    Run run = time.isAfter(now) ? null : ran(face, time);
                    Color colour = run != null ? TaskInk.of(run.result()) : MapSigns.MUTED;
                    spoke(gc, cx, cy, r - 1, r + (count > 144 ? 4 : 6), share(time, hour), run == null && count > 144
                            ? MapSigns.faded(colour, 0.6) : colour, wide);
                }
            }
        }
        if (nextAt >= 0) {
            spoke(gc, cx, cy, r - 3, r + 8, nextAt, MapSigns.CYAN, 2.6);
        }
    }

    /** An hour of its schedule on the clock that is drawn, on the same turn of it. */
    private static LocalDateTime here(Face face, LocalDateTime time, boolean hour) {
        if (face.own().equals(face.zone())) {
            return time;
        }
        LocalTime at = time.atZone(face.own()).withZoneSameInstant(face.zone()).toLocalTime();
        return hour ? time.withMinute(at.getMinute()) : time.with(at);
    }

    private static double share(LocalDateTime time, boolean hour) {
        return hour ? time.getMinute() / 60.0 : (time.getHour() * 60 + time.getMinute()) / 1440.0;
    }

    private static Run ran(Face face, LocalDateTime due) {
        Instant at = due.atZone(face.zone()).toInstant();
        Run found = null;
        for (Run run : face.runs()) {
            if (Math.abs(run.at().getEpochSecond() - at.getEpochSecond()) <= 90) {
                found = run;
            }
        }
        return found;
    }

    /** A straight mark from one distance of the middle to another, this share of a turn after the top. */
    private static void spoke(GraphicsContext gc, double cx, double cy, double from, double to, double turn, Color colour,
                              double wide) {
        double angle = turn * 2 * Math.PI - Math.PI / 2;
        gc.setStroke(colour);
        gc.setLineWidth(wide);
        gc.strokeLine(cx + Math.cos(angle) * from, cy + Math.sin(angle) * from, cx + Math.cos(angle) * to,
                cy + Math.sin(angle) * to);
    }

    /** Smaller for a long word, so that the hours on both sides stay in sight as often as they can. */
    private static Font font(Face face, double r) {
        return Flow.width(face.big(), BIG) <= 2 * r - 56 ? BIG : LESS;
    }

    private static void words(GraphicsContext gc, double cx, double cy, double r, Face face) {
        boolean above = !face.above().isEmpty();
        boolean below = !face.below().isEmpty();
        gc.setTextAlign(TextAlignment.CENTER);
        gc.setTextBaseline(VPos.CENTER);
        Font font = font(face, r);
        gc.setFont(font);
        gc.setFill(face.ink());
        gc.fillText(Flow.fit(face.big(), font, 2 * r - 14), cx, cy);
        gc.setFont(Flow.SMALL);
        gc.setFill(Flow.MUTED);
        if (above) {
            gc.fillText(face.above(), cx, cy - 16);
        }
        if (below) {
            // It stands under the names of the hours, where the ring is still wide.
            gc.fillText(Flow.fit(face.below(), Flow.SMALL, 2 * r - 26), cx, cy + 16);
        }
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
