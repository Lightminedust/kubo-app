package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.docker.LogDigest;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.paint.Color;

/** A day of a log, ten minutes a bar with its errors in red, and under it the errors that come back. */
final class LogDay extends SideMap {

    /** A bar for every ten minutes of a day. */
    private static final int BARS = 144;
    private static final double TALL = 58;
    private static final double HOURS = 24;
    private static final double ECHO = 19;
    private static final int MOST = 3;
    private static final Color SHOWN = Color.web("#35e8ff", 0.10);

    private LogDigest digest;
    private List<LogSource.Echo> echoes = List.of();
    private Instant now = Instant.EPOCH;
    private String uncounted;
    private Instant from;
    private Instant moment;
    private boolean named;
    private boolean low;
    private Consumer<Instant> onMoment;
    private Consumer<String> onEcho;

    /** @param onMoment the start of ten minutes to be read, null for the end of it again */
    void setHands(Consumer<Instant> onMoment, Consumer<String> onEcho) {
        this.onMoment = onMoment;
        this.onEcho = onEcho;
    }

    /** @param low there is no room for what comes back */
    void show(LogSource source, Instant at, boolean low) {
        digest = source.digest();
        // The same reason is not told twice: the lines under it say it.
        uncounted = source.uncounted() != null && source.uncounted().equals(source.lost()) ? t("not counted") : source.uncounted();
        echoes = source.echoes();
        named = source.whose() != null && !source.whose().alone();
        from = source.first();
        moment = source.moment();
        now = at;
        this.low = low;
        double tall = tall();
        if (getPrefHeight() != tall) {
            setMinHeight(tall);
            setPrefHeight(tall);
            setMaxHeight(tall);
        }
        paint();
    }

    private double tall() {
        return TALL + HOURS + (echoes.isEmpty() || low ? 0 : 27 + Math.min(MOST, echoes.size()) * ECHO + 6);
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        bars(gc, w);
        if (!echoes.isEmpty() && !low) {
            echoes(gc, w, TALL + HOURS + 11);
        }
    }

    private void bars(Brush gc, double w) {
        double pitch = w / BARS;
        double wide = Math.max(1, Math.floor(pitch) - 1.6);
        line(gc, 0, TALL, w, TALL, FineSigns.HAIR);
        if (digest == null) {
            write(gc, uncounted == null ? t("counting a day of it") : cut(uncounted, FineSigns.SAID, w), 0, TALL / 2, QUIET, FineSigns.SAID);
        } else if (digest.slots().isEmpty()) {
            write(gc, t("nothing written in a day"), 0, TALL / 2, QUIET, FineSigns.SAID);
        } else {
            int[][] day = digest.day(now, BARS);
            int most = 1;
            for (int one : day[0]) {
                most = Math.max(most, one);
            }
            shown(gc, w);
            for (int i = 0; i < BARS; i++) {
                double x = i * pitch;
                int part = i;
                boolean hot = onMoment != null && day[0][i] > 0 && hit(x, 0, pitch, TALL + 4, () -> onMoment.accept(start(part)));
                if (day[0][i] == 0) {
                    continue;
                }
                // The square root: a thousand lines do not hide ten.
                double tall = Math.max(2, (TALL - 8) * Math.sqrt(day[0][i] / (double) most));
                gc.setFill(MapSigns.faded(MapSigns.CYAN, hot ? 0.95 : 0.42));
                gc.fillRect(x, TALL - tall, wide, tall);
                if (day[1][i] > 0) {
                    double red = Math.max(2.5, tall * day[1][i] / day[0][i]);
                    gc.setFill(hot ? Color.WHITE : MapSigns.ALERT);
                    gc.fillRect(x, TALL - red, wide, red);
                }
                if (hot) {
                    String said = BoxWords.hour(start(i)) + "  " + (day[0][i] == 1 ? t("1 line") : t("{0} lines", day[0][i])) + (day[1][i] == 0 ? ""
                            : "  ·  " + (day[1][i] == 1 ? t("1 error") : t("{0} errors", day[1][i])));
                    double its = width(said, FineSigns.SAID);
                    double at = Math.max(0, Math.min(w - its, x - its / 2));
                    gc.setFill(Color.web("#050508", 0.86));
                    gc.fillRect(at - 5, -1, its + 10, 17);
                    write(gc, said, at, 7, TEXT, FineSigns.SAID);
                }
            }
        }
        hours(gc, w);
    }

    private Instant start(int part) {
        long slot = Math.floorDiv(now.getEpochSecond() - 86_400 + (long) ((part + 0.5) * 86_400 / BARS), LogDigest.SLOT) * LogDigest.SLOT;
        return Instant.ofEpochSecond(slot);
    }

    /** What the lines under it cover. */
    private void shown(Brush gc, double w) {
        if (from == null) {
            return;
        }
        double start = now.getEpochSecond() - 86_400;
        double x0 = Math.max(0, (from.getEpochSecond() - start) / 86_400 * w);
        double x1 = moment == null ? w : Math.min(w, (moment.getEpochSecond() + LogDigest.SLOT - start) / 86_400 * w);
        x0 = Math.min(x0, x1 - 6);
        gc.setFill(SHOWN);
        gc.fillRoundRect(x0 - 1, 0.5, x1 - x0 + 1, TALL + 3, 4, 4);
        gc.setStroke(MapSigns.CYAN);
        gc.setLineWidth(1);
        gc.strokeRoundRect(Math.round(x0 - 1) + 0.5, 0.5, Math.round(x1 - x0), TALL + 3, 4, 4);
    }

    private void hours(Brush gc, double w) {
        double y = TALL + 14;
        double end = w - writeTo(gc, BoxWords.hour(now), w, y, MapSigns.CYAN, FineSigns.SMALLEST) - 14;
        String first = t("yesterday") + " " + BoxWords.hour(now);
        double from = write(gc, first, 0, y, QUIET, FineSigns.SMALLEST) + 14;
        ZonedDateTime at = now.minusSeconds(86_400).atZone(ZoneId.systemDefault()).withMinute(0).withSecond(0).withNano(0).plusHours(1);
        for (int i = 0; i < 25; i++, at = at.plusHours(1)) {
            if (at.getHour() % 6 != 0) {
                continue;
            }
            double x = (at.toEpochSecond() - (now.getEpochSecond() - 86_400)) / 86_400.0 * w;
            String said = BoxWords.hour(at.toInstant());
            double half = width(said, FineSigns.SMALLEST) / 2;
            if (x - half > from && x + half < end) {
                write(gc, said, x - half, y, QUIET, FineSigns.SMALLEST);
            }
        }
    }

    private void echoes(Brush gc, double w, double y) {
        double x = write(gc, t("what comes back"), 0, y, FineSigns.FAULT, NAME) + 10;
        long errors = digest == null ? 0 : digest.errors();
        write(gc, errors == 1 ? t("1 error") : t("{0} errors", errors), x, y, QUIET, FineSigns.LINE);
        line(gc, 0, y + 13, w, y + 13, FineSigns.HAIR);
        double at = y + 27;
        long most = Math.max(1, echoes.get(0).what().count());
        double bar = Math.round(w * 0.6);
        double full = Math.min(200, w * 0.24);
        for (LogSource.Echo one : echoes.subList(0, Math.min(MOST, echoes.size()))) {
            LogDigest.Echo echo = one.what();
            boolean hot = onEcho != null && hit(0, at - 9, w, ECHO, () -> onEcho.accept(LogSearch.steady(echo.sample())));
            Color ink = echo.count() * 10 >= most ? FineSigns.FAULT : MapSigns.AMBER;
            writeTo(gc, String.valueOf(echo.count()), 38, at, ink, FineSigns.STRONG);
            write(gc, "×", 44, at, QUIET, FineSigns.SAID);
            double from = 67;
            if (named) {
                from += write(gc, one.name(), from, at, FineSigns.VIOLET, FineSigns.LINE) + 10;
            }
            write(gc, cut(echo.sample().replace('\t', ' '), FineSigns.LINE, bar - from - 14), from, at, hot ? Color.WHITE : TEXT, FineSigns.LINE);
            gc.setFill(MapSigns.faded(ink, hot ? 0.8 : 0.55));
            gc.fillRect(bar, at - 3, Math.max(3, full * Math.sqrt(echo.count() / (double) most)), 7);
            writeTo(gc, since(echo), w, at, MUTED, FineSigns.SAID);
            at += ECHO;
        }
    }

    private String since(LogDigest.Echo echo) {
        if (echo.first() == null) {
            return "";
        }
        // From the first of its hours to now, it was there all day.
        boolean all = digest != null && digest.from() != null && echo.first().getEpochSecond() - digest.from().getEpochSecond() < 1800
                && now.getEpochSecond() - echo.first().getEpochSecond() > 72_000;
        boolean over = echo.last() != null && now.getEpochSecond() - echo.last().getEpochSecond() > 3600;
        return over ? t("last at {0}", BoxWords.when(echo.last(), now)) : all ? t("all day")
                : Words.context("lasting", "since {0}", BoxWords.when(echo.first(), now));
    }
}
