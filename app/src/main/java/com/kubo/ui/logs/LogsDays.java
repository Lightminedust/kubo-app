package com.kubo.ui.logs;

import com.kubo.logs.LogBook;
import com.kubo.logs.LogBook.Digest;
import com.kubo.logs.SessionHistory.Listed;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.SidePane;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.kubo.i18n.Words.t;

/** The month with what was done each day, and the sessions of the day that is open. */
final class LogsDays extends SidePane {

    interface Picks {
        void day(LocalDate day);

        void session(Path path);

        void tidy();
    }

    private static final double CELL = 33;
    private static final double SESSION = 46;
    private static final double FOOT = 30;

    private final Picks picks;
    private LogBook book;
    private Path current;
    private LocalDate day = LocalDate.now();
    private Path session;
    private YearMonth month = YearMonth.now();
    private Map<LocalDate, List<Listed>> days = Map.of();
    private long bytes;
    private int left;

    LogsDays(Picks picks) {
        this.picks = picks;
    }

    /**
     * @param session the one that is open alone, or null for the whole day
     * @param left    how many sessions are still to be read
     */
    void show(LogBook book, Path current, LocalDate day, Path session, long bytes, int left) {
        if (!day.equals(this.day)) {
            month = YearMonth.from(day);
        }
        this.book = book;
        this.current = current;
        this.day = day;
        this.session = session;
        this.bytes = bytes;
        this.left = left;
        Map<LocalDate, List<Listed>> found = new HashMap<>();
        for (Listed one : book.listed()) {
            Digest digest = book.digest(one.path());
            // One where nothing was asked is only a file.
            if (digest == null || digest.commands() > 0 || one.path().equals(current)) {
                found.computeIfAbsent(LogBook.day(one.startedAt()), any -> new ArrayList<>()).add(one);
            }
        }
        days = found;
        paint();
    }

    /** The nearest day before or after this one where something happened, or null. */
    LocalDate next(LocalDate from, boolean later) {
        return days.keySet().stream().filter(one -> later ? one.isAfter(from) : one.isBefore(from))
                .min((a, b) -> later ? a.compareTo(b) : b.compareTo(a)).orElse(null);
    }

    private int weeks() {
        return (month.atDay(1).getDayOfWeek().getValue() - 1 + month.lengthOfMonth() + 6) / 7;
    }

    @Override
    protected double content(double width) {
        int many = days.getOrDefault(day, List.of()).size();
        return 52 + weeks() * CELL + 44 + (many > 1 ? 30 : 0) + many * SESSION + FOOT;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double y = -offset();
        gc.save();
        gc.beginPath();
        gc.rect(-beyond(), 0, w + 2 * beyond(), h - FOOT);
        gc.clip();
        y = calendar(gc, w, y);
        sessions(gc, w, y);
        gc.restore();
        foot(gc, w, h);
    }

    private double calendar(GraphicsContext gc, double w, double top) {
        write(gc, LogsWords.month(month), 0, top + 12, Color.WHITE, FineSigns.HEAD);
        arrow(gc, w - 42, top + 12, "\u2039", () -> turn(-1), true);
        arrow(gc, w - 14, top + 12, "\u203a", () -> turn(1), month.isBefore(YearMonth.now()));
        double cell = w / 7;
        for (DayOfWeek one : DayOfWeek.values()) {
            String letter = one.getDisplayName(TextStyle.NARROW, LogsWords.locale());
            write(gc, letter, cell * (one.getValue() - 1) + (cell - width(letter, FineSigns.SMALLEST)) / 2, top + 38, QUIET, FineSigns.SMALLEST);
        }
        int before = month.atDay(1).getDayOfWeek().getValue() - 1;
        LocalDate today = LocalDate.now();
        for (int i = 1; i <= month.lengthOfMonth(); i++) {
            LocalDate its = month.atDay(i);
            int at = before + i - 1;
            double x = cell * (at % 7);
            double y = top + 52 + at / 7 * CELL;
            List<Listed> there = days.getOrDefault(its, List.of());
            boolean open = its.equals(day);
            boolean hot = !there.isEmpty() && hit(x + 1, y, cell - 2, CELL - 3, () -> picks.day(its));
            if (open || hot) {
                gc.setFill(open ? MapSigns.faded(MapSigns.CYAN, 0.14) : PICKED);
                gc.fillRoundRect(x + 1.5, y + 0.5, cell - 3, CELL - 4, 6, 6);
            }
            if (open) {
                gc.setStroke(MapSigns.CYAN);
                gc.setLineWidth(1.2);
                gc.strokeRoundRect(x + 1.5, y + 0.5, cell - 3, CELL - 4, 6, 6);
            }
            String number = String.valueOf(i);
            write(gc, number, x + (cell - width(number, FineSigns.SAID)) / 2, y + 11,
                    there.isEmpty() ? its.isAfter(today) ? FineSigns.UNDER : FineSigns.DEAD
                    : open || hot ? Color.WHITE : TEXT, there.isEmpty() ? FineSigns.SAID : FineSigns.TIGHT);
            if (its.equals(today)) {
                line(gc, x + cell / 2 - 5, y + 18, x + cell / 2 + 5, y + 18, MapSigns.ALERT);
            }
            ribs(gc, there, x + cell / 2, y + 26);
        }
        return top + 52 + weeks() * CELL + 10;
    }

    /** What was done that day, one rib for a few things, two for more: red as far as they failed. */
    private void ribs(GraphicsContext gc, List<Listed> there, double middle, double y) {
        int done = 0;
        int failed = 0;
        boolean read = false;
        for (Listed one : there) {
            Digest digest = book.digest(one.path());
            if (digest != null) {
                read = true;
                done += digest.acts().size();
                failed += digest.failed();
            }
        }
        if (there.isEmpty()) {
            return;
        }
        int ribs = read ? Math.max(1, steps(done)) : 1;
        int red = Math.min(ribs, steps(failed));
        double x = middle - (ribs * 4 - 1) / 2.0;
        for (int i = 0; i < ribs; i++) {
            gc.setFill(i >= ribs - red ? FineSigns.FAULT : done == 0 ? FineSigns.UNDER : MapSigns.GREEN);
            gc.fillRect(Math.round(x + i * 4), y - 3, 3, 5);
        }
    }

    private static int steps(int count) {
        return count == 0 ? 0 : Math.min(6, 1 + (int) (Math.log(count) / Math.log(2.6)));
    }

    private void turn(int by) {
        month = month.plusMonths(by);
        paint();
    }

    private void arrow(GraphicsContext gc, double x, double y, String sign, Runnable act, boolean can) {
        boolean hot = can && hit(x - 5, y - 12, 24, 24, act);
        write(gc, sign, x, y - 1, !can ? FineSigns.UNDER : hot ? Color.WHITE : MUTED, FineSigns.TITLE);
    }

    private void sessions(GraphicsContext gc, double w, double top) {
        List<Listed> there = days.getOrDefault(day, List.of());
        head(gc, LogsWords.day(day), MapSigns.CYAN, there.size() == 1 ? t("1 session") : t("{0} sessions", there.size()), w, top + 8);
        double y = top + 34;
        if (there.size() > 1) {
            boolean hot = hit(-6, y - 5, w + 12, 26, () -> picks.session(null));
            row(gc, -6, y - 5, w + 12, 26, session == null, hot);
            write(gc, t("the whole day"), 24, y + 8, session == null ? Color.WHITE : hot ? TEXT : MUTED,
                    session == null ? FineSigns.STRONG : FineSigns.LINE);
            y += 30;
        }
        double from = y + 14;
        for (int i = 0; i < there.size(); i++) {
            Listed one = there.get(i);
            Digest digest = book.digest(one.path());
            boolean live = one.path().equals(current);
            boolean open = one.path().equals(session) || there.size() == 1;
            boolean hot = hit(-6, y - 5, w + 12, SESSION - 4, () -> picks.session(one.path()));
            row(gc, -6, y - 5, w + 12, SESSION - 4, open, hot);
            if (i < there.size() - 1) {
                line(gc, 9, y + 14, 9, y + 9 + SESSION, FineSigns.WALL);
            }
            Color ink = live ? MapSigns.GREEN : digest != null && digest.failed() > 0 ? FineSigns.FAULT : MapSigns.MUTED;
            FineSigns.dot(gc, 9, y + 9, ink, live ? 4 : 3);
            String hours = LogsWords.between(one.startedAt(), live || digest == null ? one.startedAt() : digest.end());
            double x = 24 + write(gc, hours, 24, y + 8, open || hot ? Color.WHITE : TEXT, FineSigns.STRONG);
            if (live) {
                write(gc, t("now"), x + 10, y + 8, MapSigns.GREEN, FineSigns.LINE);
            }
            if (digest == null) {
                write(gc, t("reading"), 24, y + 25, QUIET, FineSigns.SAID);
            } else {
                x = 24 + write(gc, digest.acts().isEmpty() ? LogsWords.readings(digest.reads()) : LogsWords.actions(digest.acts().size()), 24, y + 25,
                        MUTED, FineSigns.SAID);
                if (digest.failed() > 0) {
                    write(gc, LogsWords.failures(digest.failed()), x + 12, y + 25, FineSigns.FAULT, FineSigns.SAID);
                }
            }
            // Who was connected, when it was not always the same account.
            String who = one.target().contains("@") ? one.target().substring(0, one.target().indexOf('@')) : one.target();
            writeTo(gc, who, w, y + 8, who.equals("root") ? MapSigns.ALERT : MUTED, FineSigns.SAID);
            y += SESSION;
        }
        if (there.isEmpty()) {
            write(gc, t("nothing that day"), 0, from - 6, QUIET, FineSigns.LINE);
        }
    }

    private static void row(GraphicsContext gc, double x, double y, double wide, double tall, boolean open, boolean hot) {
        if (open || hot) {
            gc.setFill(open ? MapSigns.faded(MapSigns.CYAN, 0.10) : PICKED);
            gc.fillRoundRect(x, y, wide, tall, 6, 6);
        }
    }

    /** How much is kept, and what lets go of it. */
    private void foot(GraphicsContext gc, double w, double h) {
        line(gc, 0, h - FOOT + 4, w, h - FOOT + 4, FineSigns.HAIR);
        double y = h - 10;
        int all = book == null ? 0 : book.listed().size();
        write(gc, left > 0 ? t("reading {0} of {1}", all - left, all) : t("{0} kept", com.kubo.ui.scope.Format.bytes(bytes)), 0, y, MUTED,
                FineSigns.SAID);
        if (all > 0) {
            wordTo(gc, t("sort out"), w, y, TEXT, picks::tidy);
        }
    }

    /** For the previews: this month. */
    void turnForPreview(YearMonth to) {
        month = to;
        paint();
    }
}
