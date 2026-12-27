package com.kubo.ui;

import com.kubo.i18n.Words;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** What a program takes and since when, said and drawn the same way on every screen that has programs. */
public final class Figures {

    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");

    private Figures() {
    }

    /** 46 % in French, 46% otherwise. */
    public static String percent(double value) {
        return Math.round(value) + (Words.french() ? " %" : "%");
    }

    /** A size the way it is said: 694 Mo in French, 694 MB otherwise. */
    public static String bytes(long value) {
        boolean french = Words.french();
        if (value >= 1L << 30) {
            return String.format(french ? Locale.FRENCH : Locale.ROOT, "%.1f ", value / (double) (1L << 30))
                    + (french ? "Go" : "GB");
        }
        if (value >= 1L << 20) {
            return Math.round(value / (double) (1L << 20)) + (french ? " Mo" : " MB");
        }
        if (value >= 1L << 10) {
            return Math.round(value / (double) (1L << 10)) + (french ? " Ko" : " KB");
        }
        return value + (french ? " o" : " B");
    }

    public static String lasted(Duration time) {
        return Parts.duration(Math.max(0, time.toSeconds()));
    }

    /** How long something took, down to the millisecond for what is short: "2 min 3 s", "4.2 s", "310 ms". */
    public static String took(Duration time) {
        long millis = Math.max(0, time.toMillis());
        if (millis >= 60_000) {
            long seconds = Math.round(millis % 60_000 / 1000.0);
            return millis / 60_000 + " min" + (seconds == 0 ? "" : " " + seconds + " s");
        }
        return millis < 1000 ? millis + " ms" : String.format(Words.french() ? Locale.FRENCH : Locale.ROOT, "%.1f s", millis / 1000.0)
                .replaceFirst("[.,]0 ", " ");
    }

    /** "14:02" today, "21 Dec 14:02" before and after, "21 Dec 2025" for what is so far that its year is not plain. */
    public static String when(LocalDateTime at, LocalDateTime now) {
        String day = Math.abs(ChronoUnit.DAYS.between(at, now)) > 300 ? "d MMM yyyy" : "d MMM HH:mm";
        return at.toLocalDate().equals(now.toLocalDate()) ? at.format(HOUR)
                : at.format(DateTimeFormatter.ofPattern(day, Words.french() ? Locale.FRENCH : Locale.ENGLISH));
    }

    /**
     * How much of something the machine uses, on one line: its name, a bar, how much and of how much.
     *
     * @param label  how wide the names of such lines are
     * @param graph  how wide the bar is
     * @param share  from 0 to 1, negative when it is not known
     * @param its    the part of it that belongs to what is picked
     * @param values how wide the figures of such lines are
     * @param w      where the line ends
     */
    public static void gauge(GraphicsContext gc, String name, double y, double label, double graph, double share, double its,
                             String value, double values, String of, double w) {
        ClickMap.write(gc, name, 0, y, Flow.MUTED, Flow.SMALL);
        double top = Math.round(y) - 2;
        gc.setFill(ClickMap.RULE);
        gc.fillRect(label, top, graph, 5);
        if (share >= 0) {
            Color colour = share > 0.9 ? MapSigns.ALERT : share > 0.75 ? MapSigns.AMBER : MapSigns.CYAN;
            gc.setFill(ClickMap.faded(colour, 0.42));
            gc.fillRect(label, top, Math.max(1, graph * Math.min(1, share)), 5);
            gc.setFill(colour);
            gc.fillRect(label, top, Math.min(graph * Math.min(1, share), Math.max(its > 0 ? 2 : 0, graph * its)), 5);
        }
        ClickMap.writeTo(gc, value, label + graph + values, y, share < 0 ? Flow.MUTED : Flow.TEXT, Flow.SMALL);
        ClickMap.writeTo(gc, of, w - 5, y, Flow.MUTED, Flow.SMALL);
    }
}
