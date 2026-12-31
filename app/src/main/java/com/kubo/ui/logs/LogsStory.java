package com.kubo.ui.logs;

import com.kubo.logs.Deed;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.Story;
import com.kubo.logs.Story.Did;
import com.kubo.logs.Story.Head;
import com.kubo.logs.Story.Reads;
import com.kubo.logs.Story.Row;
import com.kubo.logs.Story.Silent;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.DrawnMap;
import com.kubo.ui.look.Brush;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.kubo.i18n.Words.t;

/**
 * What happened, on one wire, the latest on top: each thing done with its sign and in words, what was read in between folded in a
 * line. On top, how many of each, and the same hours seen from afar.
 */
final class LogsStory extends DrawnMap {

    /** What is shown of it. */
    enum Only { DONE, FAILED, TYPED, ROOT, READ }

    interface Picks {
        void only(Only only);

        void pick(Did did);

        void tick(Did did);

        void session(Path path);
    }

    /** How many of each there are in what is open. */
    record Figures(int done, int failed, int typed, int root, int read) {
    }

    private record Line(Row row, Did kind, double top, double tall, List<String> named, List<String> wrong) {
    }

    private static final double HEAD = 112;
    private static final double RULER = 84;
    private static final double WIRE = 96;
    private static final double TEXT_AT = 122;
    private static final int KINDS = 12;

    private final Picks picks;
    private final Set<Instant> unfolded = new HashSet<>();
    private List<Row> rows = List.of();
    private List<Command> all = List.of();
    private Figures figures = new Figures(0, 0, 0, 0, 0);
    private Only only;
    private boolean once;
    private Did picked;
    private Set<String> ticked = Set.of();
    private boolean ruler;
    private Path live;
    private String nothing = "";
    private List<Line> lines = List.of();
    private double laid = -1;
    private double tall;

    LogsStory(Picks picks) {
        this.picks = picks;
        addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            if (event.isStillSincePress() && ruler && event.getY() >= 36 && event.getY() <= RULER + 6) {
                at(event.getX());
            }
        });
    }

    /** What makes a line the same one once the list was made again. */
    static String key(Did did) {
        return did.first().at() + did.first().command();
    }

    /**
     * @param rows  the latest first
     * @param all   every command behind them in the order they ran, for the hours on top; empty for no hours
     * @param live  the session that runs, or null
     */
    void show(List<Row> rows, List<Command> all, Figures figures, Only only, boolean once, Path live, String nothing) {
        Line top = null;
        for (Line one : lines) {
            if (one.top() + one.tall() > offset() + head() && one.row() instanceof Did) {
                top = one;
                break;
            }
        }
        double was = top == null ? 0 : top.top() - offset();
        boolean still = offset() > 0 && top != null;
        String key = still ? key((Did) top.row()) : "";
        this.rows = rows;
        this.all = all;
        this.figures = figures;
        this.only = only;
        this.once = once;
        this.live = live;
        this.nothing = nothing;
        ruler = !all.isEmpty() && !once;
        laid = -1;
        if (still && getWidth() > 0) {
            lay(getWidth());
            for (Line one : lines) {
                if (one.row() instanceof Did did && key(did).equals(key)) {
                    scrollTo(one.top() - was);
                    break;
                }
            }
        }
        paint();
    }

    void toTop() {
        scrollTo(0);
        paint();
    }

    void choose(Did did, Set<String> ticks) {
        picked = did;
        ticked = ticks;
        if (did != null) {
            follow();
        }
        paint();
    }

    /** The things done that are shown, the latest first. */
    List<Did> dids() {
        return rows.stream().filter(Did.class::isInstance).map(Did.class::cast).toList();
    }

    @Override
    protected double[] picked() {
        if (picked == null) {
            return null;
        }
        if (laid != getWidth()) {
            lay(getWidth());
        }
        String key = key(picked);
        for (Line one : lines) {
            Did did = one.kind() != null ? one.kind() : one.row() instanceof Did its ? its : null;
            if (did != null && key(did).equals(key)) {
                return new double[]{one.top() - 8, one.top() + one.tall() + 8};
            }
        }
        return null;
    }

    @Override
    protected double head() {
        return ruler ? HEAD : 40;
    }

    @Override
    protected double content(double width) {
        if (laid != width) {
            lay(width);
        }
        return tall;
    }

    // Where every line stands

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        laid = -1;
    }

    private void lay(double w) {
        laid = w;
        List<Line> found = new ArrayList<>();
        double y = head() + 6;
        for (Row row : rows) {
            switch (row) {
                case Head head -> {
                    found.add(new Line(row, null, y, 38, List.of(), List.of()));
                    y += 38;
                }
                case Did did -> {
                    Line line = line(did, null, y, w);
                    found.add(line);
                    y += line.tall();
                }
                case Reads reads -> {
                    found.add(new Line(row, null, y, 24, List.of(), List.of()));
                    y += 24;
                    if (unfolded.contains(reads.runs().getFirst().at())) {
                        for (Did kind : reads.kinds()) {
                            found.add(new Line(row, kind, y, 22, List.of(), List.of()));
                            y += 22;
                        }
                        y += 4;
                    }
                }
                case Silent silent -> {
                    found.add(new Line(row, null, y, 42, List.of(), List.of()));
                    y += 42;
                }
            }
        }
        lines = found;
        tall = y + 14;
    }

    private static double room(Did did, double w) {
        return w - TEXT_AT - 186 - (did.asRoot() ? 46 : 0);
    }

    private Line line(Did did, Did kind, double y, double w) {
        String text = LogsWords.raw(did) ? LogsWords.first(did.first().command()) : LogsWords.object(did.deed());
        double verb = LogsWords.raw(did) ? 0 : width(LogsWords.verb(did.deed()), FineSigns.PLAIN) + 9;
        double room = room(did, w);
        List<String> named = new ArrayList<>();
        if (!text.isEmpty()) {
            if (width(text, FineSigns.HEAD) <= room - verb) {
                named.add(text);
            } else {
                // Too long to stand after the word: under it, whole.
                named.add("");
                named.addAll(wrapped(text, FineSigns.HEAD, room, LogsWords.raw(did) ? 2 : 4));
                if (verb == 0) {
                    named.removeFirst();
                }
            }
        }
        List<String> wrong = List.of();
        Command last = did.last();
        if (!last.success() && !last.error().isBlank()) {
            wrong = wrapped(LogsWords.first(last.error()), FineSigns.SAID, w - TEXT_AT - 70, 2);
        }
        double tall = 30 + Math.max(0, named.size() - 1) * 16 + wrong.size() * 16;
        return new Line(did, kind, y, tall, named, wrong);
    }

    // The drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (laid != w) {
            lay(w);
        }
        clipUnderHead(gc, w, h);
        double up = offset();
        Line first = null;
        Line last = null;
        double from = Double.NaN;
        double to = Double.NaN;
        for (Line one : lines) {
            double y = one.top() - up;
            if (y > h) {
                break;
            }
            if (y + one.tall() < head()) {
                continue;
            }
            if (!(one.row() instanceof Head)) {
                first = first == null ? one : first;
                last = one;
            }
            from = Double.isNaN(from) ? y : from;
            to = y + one.tall();
        }
        if (!Double.isNaN(from)) {
            line(gc, WIRE, Math.max(from, head()) + 2, WIRE, Math.min(to, h) - 2, FineSigns.WALL);
        }
        for (Line one : lines) {
            double y = one.top() - up;
            if (y > h) {
                break;
            }
            if (y + one.tall() >= head()) {
                draw(gc, one, y, w);
            }
        }
        if (rows.isEmpty() && !nothing.isEmpty()) {
            write(gc, nothing, TEXT_AT, head() + 40, MUTED, FineSigns.PLAIN);
        }
        gc.restore();
        figures(gc);
        if (ruler) {
            hours(gc, w, first, last);
        }
    }

    private void draw(Brush gc, Line one, double y, double w) {
        if (one.kind() != null) {
            kind(gc, one.kind(), y, w);
            return;
        }
        switch (one.row()) {
            case Head head -> head(gc, head, y, w);
            case Did did -> did(gc, one, did, y, w);
            case Reads reads -> reads(gc, reads, y, w);
            case Silent silent -> silent(gc, silent, y, w);
        }
    }

    private void head(Brush gc, Head head, double y, double w) {
        double middle = y + 22;
        boolean session = head.path() != null;
        boolean hot = session && hit(0, y + 6, w, 30, () -> picks.session(head.path()));
        gc.setFill(WELL);
        gc.fillRect(WIRE - 14, y, 28, 36);
        double x = TEXT_AT;
        if (session) {
            boolean now = head.path().equals(live);
            MapSigns.rack(gc, WIRE - 13, middle, 26, 20, now ? MapSigns.GREEN : MapSigns.MUTED, now || hot, false);
            write(gc, LogsWords.brief(com.kubo.logs.LogBook.day(head.at())), 0, middle, hot ? Color.WHITE : MapSigns.CYAN, FineSigns.STRONG);
            x += write(gc, LogsWords.between(head.at(), now ? head.at() : head.end()), x, middle, Color.WHITE, FineSigns.HEAD) + 12;
            x += write(gc, head.name(), x, middle, MUTED, FineSigns.LINE) + 12;
            if (now) {
                x += write(gc, t("now"), x, middle, MapSigns.GREEN, FineSigns.LINE) + 12;
            }
        } else {
            com.kubo.ui.ScreenSigns.Sign sign = LogsWords.sign(head.name());
            FineSigns.sign(gc, WIRE - 13, middle, 26, 20, sign.kind(), sign.ink(), true);
            x += write(gc, sign.words(), x, middle, sign.ink(), FineSigns.HEAD) + 12;
            x += write(gc, t("{0} in all, {1} different", head.figure(), head.other()), x, middle, MUTED, FineSigns.LINE) + 12;
        }
        line(gc, x, middle, w, middle, FineSigns.HAIR);
    }

    private void did(Brush gc, Line line, Did did, double y, double w) {
        double middle = y + 15;
        boolean open = picked != null && key(picked).equals(key(did));
        boolean hot = hit(0, y + 1, w, line.tall() - 2, () -> picks.pick(did));
        if (open || hot) {
            gc.setFill(open ? MapSigns.faded(MapSigns.CYAN, 0.10) : PICKED);
            gc.fillRoundRect(18, y + 1, w - 18, line.tall() - 2, 6, 6);
        }
        box(gc, did, middle);
        write(gc, LogsWords.clock(did.at()), 24, middle, open || hot ? TEXT : MUTED, FineSigns.LINE);
        boolean bad = !did.last().success();
        Deed.Sort sort = did.deed().sort();
        gc.setFill(WELL);
        gc.fillRect(WIRE - 13, middle - 11, 26, 22);
        FineSigns.sign(gc, WIRE - 13, middle, 26, 20, LogsWords.raw(did) ? Glyph.Kind.TERMINAL : LogsWords.kind(sort),
                bad ? FineSigns.FAULT : LogsWords.raw(did) ? MapSigns.CYAN : LogsWords.ink(sort), true);
        double x = TEXT_AT;
        Color ink = bad ? FineSigns.FAULT : TEXT;
        if (!LogsWords.raw(did)) {
            x += write(gc, LogsWords.verb(did.deed()), x, middle, bad ? FineSigns.FAULT : LogsWords.ink(sort) == MapSigns.MUTED ? TEXT
                    : LogsWords.ink(sort),
                    FineSigns.PLAIN) + 9;
        }
        double under = middle;
        for (int i = 0; i < line.named().size(); i++) {
            if (i > 0) {
                under += 16;
                x = TEXT_AT;
            }
            x += write(gc, line.named().get(i), x, under, open || hot ? Color.WHITE : LogsWords.raw(did) ? ink : Color.web("#f0f0f5"),
                    FineSigns.HEAD);
        }
        double end = !once ? TEXT_AT + room(did, w) : did.asRoot() ? w - 236 : w - 66;
        if (did.runs().size() > 1) {
            x += 9 + write(gc, LogsWords.times(did.runs()), x + 9, under, MapSigns.AMBER, FineSigns.STRONG);
        }
        String with = did.deed().with().isEmpty() && once && sort == Deed.Sort.LOOK ? LogsWords.first(did.last().command()) : did.deed().with();
        if (!with.isEmpty() && end - x > 50) {
            write(gc, cut(with, FineSigns.LINE, end - x - 10), x + 10, under, MUTED, FineSigns.LINE);
        }
        // Who asked, as root or not, and how long it took.
        writeTo(gc, LogsWords.took(once ? did.averageMs() : did.last().durationMs()), w - 4, middle, MUTED, FineSigns.LINE);
        if (!once || did.typed()) {
            com.kubo.ui.ScreenSigns.Sign screen = LogsWords.sign(did.typed() ? "USER" : did.last().origin());
            String name = did.typed() ? t("typed") : screen.words();
            double at = w - 62 - width(name, FineSigns.SAID);
            write(gc, name, at, middle, MUTED, FineSigns.SAID);
            Glyph.drawThin(gc, screen.kind(), at - 17, middle - 6, 12, MapSigns.faded(screen.ink(), 0.8));
        }
        if (did.asRoot()) {
            FineSigns.box(gc, w - 226, middle - 8, 38, 16, MapSigns.ALERT, 0.13, MapSigns.faded(MapSigns.ALERT, 0.7), 1);
            write(gc, "root", w - 226 + 6.5, middle, MapSigns.ALERT, FineSigns.SMALLEST);
        }
        for (String wrong : line.wrong()) {
            under += 16;
            write(gc, wrong, TEXT_AT, under, FineSigns.FAULT, FineSigns.SAID);
        }
        if (bad && line.wrong().isEmpty() && did.last().ran()) {
            write(gc, t("exit {0}", did.last().exitCode()), Math.max(x, TEXT_AT) + 12, under, FineSigns.FAULT, FineSigns.LINE);
        }
    }

    /** Taken with the others, to be copied or kept together. */
    private void box(Brush gc, Did did, double middle) {
        boolean on = ticked.contains(key(did));
        boolean hot = hit(-4, middle - 11, 24, 22, () -> picks.tick(did));
        gc.setStroke(on ? MapSigns.GREEN : hot ? TEXT : FineSigns.UNDER);
        gc.setLineWidth(1.2);
        gc.strokeRoundRect(2.5, middle - 5.5, 11, 11, 3, 3);
        if (on) {
            gc.setFill(MapSigns.GREEN);
            gc.fillRoundRect(5, middle - 3, 6, 6, 2, 2);
        }
    }

    private void reads(Brush gc, Reads reads, double y, double w) {
        double middle = y + 12;
        Instant key = reads.runs().getFirst().at();
        boolean open = unfolded.contains(key);
        boolean hot = hit(18, y, w - 18, 24, () -> {
            if (!unfolded.remove(key)) {
                unfolded.add(key);
            }
            laid = -1;
            paint();
        });
        if (hot) {
            gc.setFill(PICKED);
            gc.fillRoundRect(18, y + 1, w - 18, 22, 6, 6);
        }
        gc.setFill(WELL);
        gc.fillOval(WIRE - 4, middle - 4, 8, 8);
        gc.setStroke(open || hot ? MUTED : FineSigns.DEAD);
        gc.setLineWidth(1.2);
        gc.strokeOval(WIRE - 3, middle - 3, 6, 6);
        write(gc, LogsWords.clock(reads.at()), 24, middle, QUIET, FineSigns.LINE);
        double x = TEXT_AT + write(gc, LogsWords.readings(reads.runs().size()), TEXT_AT, middle, open || hot ? TEXT : MUTED, FineSigns.LINE) + 12;
        if (!open) {
            Map<String, Integer> what = new LinkedHashMap<>();
            for (Did kind : reads.kinds()) {
                what.merge(LogsWords.object(kind.deed()), kind.runs().size(), Integer::sum);
            }
            what.remove("");
            int left = what.size();
            for (String one : what.keySet()) {
                String more = left > 1 ? "  +" + (left - 1) : "";
                if (x + width(one, FineSigns.SAID) + 40 > w - 20) {
                    write(gc, "+" + left, x, middle, QUIET, FineSigns.SAID);
                    break;
                }
                x += write(gc, one + (left > 1 ? ", " : ""), x, middle, QUIET, FineSigns.SAID);
                left--;
            }
        }
        writeTo(gc, open ? "\u2212" : "+", w - 6, middle, hot ? Color.WHITE : FineSigns.DEAD, FineSigns.HEAD);
    }

    /** One kind of reading, how often and how long it took. */
    private void kind(Brush gc, Did kind, double y, double w) {
        double middle = y + 11;
        boolean open = picked != null && key(picked).equals(key(kind));
        boolean hot = hit(TEXT_AT - 10, y, w - TEXT_AT + 10, 22, () -> picks.pick(kind));
        if (open || hot) {
            gc.setFill(open ? MapSigns.faded(MapSigns.CYAN, 0.10) : PICKED);
            gc.fillRoundRect(TEXT_AT - 10, y + 1, w - TEXT_AT + 10, 20, 5, 5);
        }
        FineSigns.hook(gc, WIRE, y - 4, middle, TEXT_AT - 14, FineSigns.UNDER, 1);
        writeTo(gc, LogsWords.times(kind.runs()), TEXT_AT + 40, middle, MUTED, FineSigns.LINE);
        String name = LogsWords.name(kind.last().origin());
        String what = LogsWords.object(kind.deed());
        double end = w - 62 - width(name, FineSigns.SAID) - 30;
        write(gc, cut(what.isEmpty() ? LogsWords.first(kind.last().command()) : what, FineSigns.LINE, end - TEXT_AT - 52), TEXT_AT + 52, middle,
                open || hot ? Color.WHITE : TEXT, FineSigns.LINE);
        writeTo(gc, LogsWords.took(kind.averageMs()), w - 4, middle, MUTED, FineSigns.LINE);
        writeTo(gc, name, w - 62, middle, QUIET, FineSigns.SAID);
    }

    private void silent(Brush gc, Silent silent, double y, double w) {
        gc.setFill(WELL);
        gc.fillRect(WIRE - 3, y + 2, 6, 38);
        FineSigns.dashed(gc, com.kubo.ui.Flow.Strand.line(WIRE, y + 3, WIRE, y + 39), MapSigns.AMBER, 1.4);
        write(gc, LogsWords.clock(silent.at()), 24, y + 15, MapSigns.AMBER, FineSigns.LINE);
        double x = TEXT_AT + write(gc, t("the server did not answer"), TEXT_AT, y + 15, MapSigns.AMBER, FineSigns.STRONG) + 12;
        write(gc, LogsWords.length(silent.length()), x, y + 15, TEXT, FineSigns.LINE);
        String why = LogsWords.first(silent.runs().getFirst().error());
        write(gc, cut(why, FineSigns.SAID, w - TEXT_AT - 10), TEXT_AT, y + 31, MUTED, FineSigns.SAID);
    }

    // What stays on top

    private void figures(Brush gc) {
        double x = 0;
        x = figure(gc, x, figures.done(), LogsWords.actions(figures.done()), MapSigns.GREEN, Only.DONE);
        x = figure(gc, x, figures.failed(), LogsWords.failures(figures.failed()), FineSigns.FAULT, Only.FAILED);
        x = figure(gc, x, figures.typed(), figures.typed() == 1 ? t("1 typed") : t("{0} typed", figures.typed()), MapSigns.CYAN, Only.TYPED);
        x = figure(gc, x, figures.root(), t("{0} as root", figures.root()), MapSigns.ALERT, Only.ROOT);
        figure(gc, x, figures.read(), LogsWords.readings(figures.read()), MapSigns.MUTED, Only.READ);
    }

    private double figure(Brush gc, double x, int count, String words, Color ink, Only its) {
        if (count == 0 && only != its) {
            return x;
        }
        boolean on = only == its;
        double wide = Math.ceil(width(words, on ? FineSigns.STRONG : FineSigns.LINE)) + 22;
        boolean hot = hit(x, 2, wide, 26, () -> picks.only(on ? null : its));
        FineSigns.box(gc, x, 4, wide, 22, ink, on ? 0.36 : hot ? 0.22 : 0.08, on || hot ? ink : MapSigns.faded(ink, 0.55), 1.2);
        write(gc, words, x + 11, 15, on ? Color.WHITE : ink, on ? FineSigns.STRONG : FineSigns.LINE);
        return x + wide + 8;
    }

    /** The same hours from afar: what was read under, what was done over it, and what part is in sight. */
    private void hours(Brush gc, double w, Line first, Line last) {
        Instant from = all.getFirst().at();
        Instant to = all.getLast().at().plusMillis(all.getLast().durationMs());
        double span = Math.max(20_000, Duration.between(from, to).toMillis());
        if (first != null && last != null && content(w) > getHeight() + 1) {
            double x1 = Math.max(0, x(last.row().at(), from, span, w) - 3);
            double x2 = Math.min(w, x(first.row().at(), from, span, w) + 3);
            gc.setFill(Color.rgb(255, 255, 255, 0.05));
            gc.fillRect(x1, 40, Math.max(4, x2 - x1), RULER - 40);
        }
        int[] reads = new int[(int) Math.max(1, w / 4)];
        for (Command one : all) {
            if (!Story.tells(one)) {
                reads[Math.min(reads.length - 1, (int) (x(one.at(), from, span, w) / 4))]++;
            }
        }
        gc.setFill(MapSigns.faded(MapSigns.CYAN, 0.28));
        for (int i = 0; i < reads.length; i++) {
            if (reads[i] > 0) {
                double high = Math.min(16, 2 + Math.log(reads[i] + 1) * 3.2);
                gc.fillRect(i * 4, RULER - high, 3, high);
            }
        }
        // What was done in the same moment is one mark, the higher the more there is of it.
        int[][] done = new int[reads.length][2];
        for (Command one : all) {
            if (Story.tells(one)) {
                int[] its = done[Math.min(done.length - 1, (int) (x(one.at(), from, span, w) / 4))];
                its[0]++;
                its[1] += Story.failed(one) ? 1 : 0;
            }
        }
        for (int i = 0; i < done.length; i++) {
            if (done[i][0] > 0) {
                double high = 24 + Math.min(16, 5 * Math.log(done[i][0]) / Math.log(2));
                double red = done[i][1] == 0 ? 0 : Math.max(high * done[i][1] / done[i][0], 10);
                gc.setFill(MapSigns.GREEN);
                gc.fillRect(i * 4, RULER - high, done[i][0] == 1 ? 2 : 3, high - red);
                gc.setFill(FineSigns.FAULT);
                gc.fillRect(i * 4, RULER - red, done[i][0] == 1 ? 2 : 3, red);
            }
        }
        line(gc, 0, RULER, w, RULER, FineSigns.WALL);
        marks(gc, w, from, span);
        hit(0, 36, w, RULER - 30, null);
        line(gc, 0, HEAD - 4, w, HEAD - 4, FineSigns.HAIR);
    }

    private static double x(Instant at, Instant from, double span, double w) {
        return Math.max(0, Math.min(w, Duration.between(from, at).toMillis() / span * w));
    }

    private static final long[] STEPS = {10, 30, 60, 120, 300, 600, 1800, 3600, 7200, 10_800, 21_600, 43_200};

    private void marks(Brush gc, double w, Instant from, double span) {
        long step = STEPS[STEPS.length - 1];
        for (long one : STEPS) {
            if (one * 1000 / span * w >= 74) {
                step = one;
                break;
            }
        }
        ZonedDateTime day = from.atZone(ZoneId.systemDefault()).truncatedTo(ChronoUnit.DAYS);
        long seconds = Duration.between(day.toInstant(), from).toSeconds();
        for (long at = (seconds + step - 1) / step * step; ; at += step) {
            Instant when = day.toInstant().plusSeconds(at);
            double x = Duration.between(from, when).toMillis() / span * w;
            String words = step < 60 ? LogsWords.clock(when) : LogsWords.minutes(when);
            if (x > w) {
                break;
            }
            line(gc, x, RULER, x, RULER + 4, FineSigns.WALL);
            double wide = width(words, FineSigns.SMALLEST);
            if (x + wide / 2 <= w && x - wide / 2 >= 0) {
                write(gc, words, x - wide / 2, RULER + 13, QUIET, FineSigns.SMALLEST);
            }
        }
    }

    /** Brings the line nearest to this moment in sight. */
    private void at(double x) {
        if (all.isEmpty() || getWidth() <= 0) {
            return;
        }
        Instant from = all.getFirst().at();
        double span = Math.max(20_000, Duration.between(from, all.getLast().at().plusMillis(all.getLast().durationMs())).toMillis());
        Instant when = from.plusMillis((long) (x / getWidth() * span));
        Line best = null;
        long near = Long.MAX_VALUE;
        for (Line one : lines) {
            long far = Math.abs(Duration.between(one.row().at(), when).toMillis());
            // What was done is what one looks for.
            if (!(one.row() instanceof Head) && far + (one.row() instanceof Did ? 0 : span / 200) < near) {
                near = (long) (far + (one.row() instanceof Did ? 0 : span / 200));
                best = one;
            }
        }
        if (best != null) {
            scrollTo(best.top() - (getHeight() + head()) / 2);
            paint();
            if (best.row() instanceof Did did) {
                picks.pick(did);
            }
        }
    }

    /** How far down it is scrolled. */
    double scrolled() {
        return offset();
    }

    /** For the previews: what was read there, opened. */
    void unfoldForPreview(int index) {
        List<Reads> reads = rows.stream().filter(Reads.class::isInstance).map(Reads.class::cast).toList();
        if (index < reads.size()) {
            unfolded.add(reads.get(index).runs().getFirst().at());
            laid = -1;
            paint();
        }
    }
}
