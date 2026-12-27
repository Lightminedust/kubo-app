package com.kubo.ui.logs;

import com.kubo.i18n.Words;
import com.kubo.logs.Deed;
import com.kubo.logs.LogBook;
import com.kubo.logs.LogBook.Digest;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.Story.Did;
import com.kubo.logs.Story.Thing;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ScreenSigns;
import com.kubo.ui.drawn.SidePane;
import com.kubo.ui.scope.Format;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static com.kubo.i18n.Words.t;

/**
 * Beside what happened: what failed, what was touched, which screens asked and what took longest; or everything about the one that
 * is picked, with every other time the same thing was touched.
 */
final class LogsSide extends SidePane {

    interface Picks {
        void pick(Did did);

        /** That time, in the session where it happened. */
        void go(Path session, Command command);

        void screen(String origin);

        void thing(String object);

        void day(LocalDate day);

        /** Opens the screen a command came from. */
        void open(String origin);

        void copy(String text, String said);

        void export();

        void untick();
    }

    /** One screen, and how much of what is open it asked. */
    record Asked(String origin, int count, int acts) {
    }

    /** What is said of everything that is open. */
    record Whole(List<Did> failed, List<Thing> things, List<Asked> screens, List<Did> longest, List<Command> across) {
        static final Whole NOTHING = new Whole(List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /** One time the same thing was touched. */
    record Past(Path session, Command command) {
    }

    private static final double ROW = 22;
    private static final double NAMES = 86;

    private final Picks picks;
    private Whole whole = Whole.NOTHING;
    private String origin;
    private Did picked;
    private List<Past> past = List.of();
    private List<Did> ticked = List.of();
    private Path here;
    private boolean everything;
    private double tall;

    LogsSide(Picks picks) {
        this.picks = picks;
    }

    void show(Whole whole, String origin) {
        this.whole = whole;
        this.origin = origin;
        paint();
    }

    /** @param past every time the same thing was touched, the latest first; @param here the session it is shown in */
    void choose(Did did, List<Past> past, Path here) {
        boolean other = did == null || picked == null || !LogsStory.key(did).equals(LogsStory.key(picked));
        picked = did;
        this.past = past;
        this.here = here;
        if (other) {
            everything = false;
            scrollTo(0);
        }
        paint();
    }

    void ticks(List<Did> ticked) {
        this.ticked = ticked;
        paint();
    }

    @Override
    protected double content(double width) {
        return tall;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        double top = 14 - offset();
        double y = top;
        if (!ticked.isEmpty()) {
            y = several(gc, w, y);
        } else if (picked != null) {
            y = one(gc, w, y);
        } else {
            y = across(gc, w, y);
            y = failed(gc, w, y);
            y = things(gc, w, y);
            y = screens(gc, w, y);
            y = longest(gc, w, y);
        }
        tall = y - top + 14;
    }

    // Everything that is open

    /** When it happened, over all the time it did: a bar a day or a week, red as far as it failed. */
    private double across(GraphicsContext gc, double w, double y) {
        if (whole.across().isEmpty()) {
            return y;
        }
        LocalDate first = LogBook.day(whole.across().getFirst().at());
        LocalDate last = first;
        Map<LocalDate, int[]> days = new TreeMap<>();
        for (Command one : whole.across()) {
            LocalDate day = LogBook.day(one.at());
            first = day.isBefore(first) ? day : first;
            last = day.isAfter(last) ? day : last;
            int[] its = days.computeIfAbsent(day, any -> new int[2]);
            its[0]++;
            its[1] += one.success() ? 0 : 1;
        }
        head(gc, t("the days"), MapSigns.CYAN, String.valueOf(days.size()), w, y);
        y += TITLE;
        long span = Math.max(20, ChronoUnit.DAYS.between(first, last) + 1);
        int most = days.values().stream().mapToInt(one -> one[0]).max().orElse(1);
        double wide = Math.max(3, Math.min(9, Math.floor(w / span) - 1));
        double bottom = y + 40;
        for (Map.Entry<LocalDate, int[]> one : days.entrySet()) {
            double x = Math.round((span - 1 - ChronoUnit.DAYS.between(one.getKey(), last)) * (w - wide) / (span - 1));
            double high = Math.max(3, Math.round(38.0 * one.getValue()[0] / most));
            double red = Math.round(high * one.getValue()[1] / one.getValue()[0]);
            boolean hot = hit(x - 1, y - 2, wide + 2, 46, () -> picks.day(one.getKey()));
            gc.setFill(hot ? Color.WHITE : MapSigns.GREEN);
            gc.fillRect(x, bottom - high, wide, high - red);
            gc.setFill(FineSigns.FAULT);
            gc.fillRect(x, bottom - red, wide, red);
        }
        line(gc, 0, bottom, w, bottom, FineSigns.WALL);
        write(gc, LogsWords.brief(last.minusDays(span - 1)), 0, bottom + 12, QUIET, FineSigns.SMALLEST);
        writeTo(gc, LogsWords.brief(last), w, bottom + 12, QUIET, FineSigns.SMALLEST);
        return bottom + 44;
    }

    private double failed(GraphicsContext gc, double w, double y) {
        if (whole.failed().isEmpty()) {
            return y;
        }
        head(gc, Words.context("logs", "failed"), FineSigns.FAULT, String.valueOf(whole.failed().size()), w, y);
        y += TITLE;
        int shown = Math.min(whole.failed().size(), everything ? 60 : 5);
        for (Did one : whole.failed().subList(0, shown)) {
            y = line(gc, one, when(one.last()), w, y, FineSigns.FAULT);
        }
        if (shown < whole.failed().size()) {
            word(gc, t("{0} more", whole.failed().size() - shown), 24, y, TEXT, FineSigns.SAID, () -> {
                everything = true;
                paint();
            });
            y += ROW;
        }
        return y + 16;
    }

    /** The hour, or the day when several are open. */
    private String when(Command one) {
        return whole.across().isEmpty() ? LogsWords.clock(one.at()) : LogsWords.brief(LogBook.day(one.at())) + "  " + LogsWords.minutes(one.at());
    }

    /** One thing done on one line, under it what it was done to when both do not fit. */
    private double line(GraphicsContext gc, Did one, String right, double w, double y, Color ink) {
        String verb = LogsWords.raw(one) ? "" : LogsWords.verb(one.deed());
        String object = LogsWords.raw(one) ? LogsWords.first(one.last().command()) : LogsWords.object(one.deed());
        double end = w - width(right, FineSigns.SAID) - 12;
        double at = 24 + (verb.isEmpty() ? 0 : width(verb, FineSigns.LINE) + 7);
        boolean two = !object.isEmpty() && !verb.isEmpty() && at + width(object, FineSigns.STRONG) > end;
        double high = two ? ROW + 15 : ROW;
        boolean hot = hit(-6, y - 11, w + 12, high, () -> picks.pick(one));
        if (hot) {
            gc.setFill(PICKED);
            gc.fillRoundRect(-6, y - 11, w + 12, high, 6, 6);
        }
        Glyph.drawThin(gc, LogsWords.raw(one) ? Glyph.Kind.TERMINAL : LogsWords.kind(one.deed().sort()), 1, y - 7, 13, ink);
        if (!verb.isEmpty()) {
            write(gc, verb, 24, y, TEXT, FineSigns.LINE);
        }
        write(gc, cut(object, FineSigns.STRONG, two ? w - 24 : end - at), two ? 24 : at, two ? y + 16 : y, hot ? Color.WHITE : Color.web("#e4e4ee"),
                FineSigns.STRONG);
        writeTo(gc, right, w, y, MUTED, FineSigns.SAID);
        return y + high;
    }

    private double things(GraphicsContext gc, double w, double y) {
        if (whole.things().isEmpty()) {
            return y;
        }
        head(gc, t("touched"), MapSigns.GREEN, String.valueOf(whole.things().size()), w, y);
        y += TITLE;
        int most = whole.things().getFirst().runs().size();
        int shown = Math.min(8, whole.things().size());
        for (Thing one : whole.things().subList(0, shown)) {
            String name = LogsWords.object(new Deed(one.sort(), "", one.object(), 0, ""));
            double room = w - 24 - 84;
            boolean two = width(name, FineSigns.LINE) > room;
            double high = two ? ROW + 15 : ROW;
            boolean hot = hit(-6, y - 11, w + 12, high, () -> picks.thing(one.object()));
            if (hot) {
                gc.setFill(PICKED);
                gc.fillRoundRect(-6, y - 11, w + 12, high, 6, 6);
            }
            Glyph.drawThin(gc, LogsWords.kind(one.sort()), 1, y - 7, 13, LogsWords.ink(one.sort()));
            List<String> lines = two ? wrapped(name, FineSigns.LINE, room, 2) : List.of(name);
            for (int i = 0; i < lines.size(); i++) {
                write(gc, lines.get(i), 24, y + i * 15, hot ? Color.WHITE : TEXT, FineSigns.LINE);
            }
            double bar = 46.0 * one.runs().size() / most;
            double red = bar * one.failures() / one.runs().size();
            gc.setFill(MapSigns.faded(MapSigns.GREEN, 0.75));
            gc.fillRect(w - 76, y - 2, Math.max(2, bar - red), 4);
            gc.setFill(FineSigns.FAULT);
            gc.fillRect(w - 76 + bar - red, y - 2, red, 4);
            writeTo(gc, String.valueOf(one.runs().size()), w, y, MUTED, FineSigns.SAID);
            y += high;
        }
        return y + 16;
    }

    private double screens(GraphicsContext gc, double w, double y) {
        if (whole.screens().isEmpty()) {
            return y;
        }
        head(gc, t("asked by"), MapSigns.CYAN, "", w, y);
        if (origin != null) {
            wordTo(gc, t("everything"), w, y, TEXT, () -> picks.screen(null));
        }
        y += TITLE;
        int most = whole.screens().getFirst().count();
        double from = Math.max(w * 0.36, 40 + whole.screens().stream().mapToDouble(one -> width(one.origin().equals("USER") ? t("typed")
                : LogsWords.name(one.origin()), FineSigns.STRONG)).max().orElse(0));
        for (Asked one : whole.screens()) {
            boolean on = one.origin().equals(origin);
            boolean hot = hit(-6, y - 11, w + 12, ROW, () -> picks.screen(on ? null : one.origin()));
            if (on || hot) {
                gc.setFill(on ? MapSigns.faded(MapSigns.CYAN, 0.10) : PICKED);
                gc.fillRoundRect(-6, y - 11, w + 12, ROW, 6, 6);
            }
            boolean typed = one.origin().equals("USER");
            ScreenSigns.Sign sign = LogsWords.sign(one.origin());
            boolean dim = origin != null && !on;
            Glyph.drawThin(gc, sign.kind(), 1, y - 7, 13, dim ? FineSigns.DEAD : sign.ink());
            write(gc, typed ? t("typed") : sign.words(), 24, y, dim ? MUTED : on || hot ? Color.WHITE : TEXT, on ? FineSigns.STRONG : FineSigns.LINE);
            double room = w - from - 46;
            // What it did, then what it only read.
            double all = Math.max(2, room * one.count() / most);
            double acts = one.acts() == 0 ? 0 : Math.max(2, all * one.acts() / one.count());
            gc.setFill(MapSigns.faded(MapSigns.CYAN, dim ? 0.14 : 0.32));
            gc.fillRect(from, y - 3, all, 5);
            gc.setFill(MapSigns.faded(MapSigns.GREEN, dim ? 0.4 : 1));
            gc.fillRect(from, y - 3, acts, 5);
            writeTo(gc, Format.count(one.count()), w, y, MUTED, FineSigns.SAID);
            y += ROW;
        }
        return y + 16;
    }

    private double longest(GraphicsContext gc, double w, double y) {
        if (whole.longest().isEmpty()) {
            return y;
        }
        head(gc, t("took longest"), MapSigns.AMBER, "", w, y);
        y += TITLE;
        for (Did one : whole.longest()) {
            y = line(gc, one, LogsWords.took(one.last().durationMs()), w, y, MapSigns.AMBER);
        }
        return y + 16;
    }

    // The one that is picked

    private double one(GraphicsContext gc, double w, double y) {
        Command run = picked.last();
        Deed deed = picked.deed();
        boolean raw = LogsWords.raw(picked);
        boolean bad = !run.success();
        Color ink = bad ? FineSigns.FAULT : raw ? MapSigns.CYAN : LogsWords.ink(deed.sort());
        FineSigns.sign(gc, 0, y + 6, 40, 32, raw ? Glyph.Kind.TERMINAL : LogsWords.kind(deed.sort()), ink, true);
        write(gc, raw ? t("typed command") : LogsWords.verb(deed), 52, raw ? y + 6 : y - 2, raw ? Color.WHITE : ink,
                raw ? FineSigns.WHO : FineSigns.PLAIN);
        // What was typed is under, whole.
        List<String> names = raw ? List.of("") : wrapped(LogsWords.object(deed), FineSigns.WHO, w - 52, 4);
        for (String line : names) {
            write(gc, line, 52, y + 15, Color.WHITE, FineSigns.WHO);
            y += 17;
        }
        if (!deed.with().isEmpty()) {
            for (String line : wrapped(deed.with(), FineSigns.LINE, w - 52, 4)) {
                write(gc, line, 52, y + 15, MUTED, FineSigns.LINE);
                y += 16;
            }
        }
        y += 34;
        line(gc, 0, y - 10, w, y - 10, FineSigns.HAIR);
        y += 8;
        y = fact(gc, t("when"), LogsWords.clock(run.at()) + "   " + LogsWords.day(LogBook.day(run.at())), TEXT, y);
        boolean typed = run.byHand();
        ScreenSigns.Sign sign = LogsWords.sign(run.origin());
        write(gc, t("asked by"), 0, y, MUTED, FineSigns.LINE);
        Glyph.drawThin(gc, sign.kind(), NAMES, y - 7, 13, sign.ink());
        double x = NAMES + 20 + write(gc, run.origin().equals("USER") ? t("typed") : sign.words() + (typed ? ", " + t("typed") : ""), NAMES + 20, y,
                TEXT, FineSigns.LINE);
        if (!run.origin().equals("USER")) {
            wordTo(gc, t("open"), Math.max(x + 60, w), y, TEXT, () -> picks.open(run.origin()));
        }
        y += ROW;
        if (run.asRoot()) {
            y = fact(gc, Words.context("logs", "account"), "root", MapSigns.ALERT, y);
        }
        if (run.ran()) {
            y = fact(gc, t("took"), LogsWords.took(run.durationMs()), TEXT, y);
            if (run.outputBytes() > 0) {
                y = fact(gc, t("gave back"), Format.bytes(run.outputBytes()), TEXT, y);
            }
        }
        if (bad) {
            y = fact(gc, Words.context("logs", "ended"), run.ran() ? t("exit {0}", run.exitCode()) : t("no answer"), FineSigns.FAULT, y);
        }
        if (bad && !run.error().isBlank()) {
            y = well(gc, run.error().strip(), w, y - 2, FineSigns.FAULT, 14) + 12;
        }
        y += 12;
        head(gc, t("the command"), MapSigns.CYAN, "", w, y);
        wordTo(gc, t("copy"), w, y, TEXT, () -> picks.copy(run.command(), t("command copied")));
        y = well(gc, run.command().strip(), w, y + 24, null, everything ? 400 : 12);
        if (!everything && lines(run.command().strip(), w).size() > 12) {
            word(gc, t("all of it"), 0, y + 14, TEXT, FineSigns.SAID, () -> {
                everything = true;
                paint();
            });
            y += 22;
        }
        y += 24;
        y = durations(gc, w, y);
        return others(gc, w, y);
    }

    private double fact(GraphicsContext gc, String name, String value, Color ink, double y) {
        write(gc, name, 0, y, MUTED, FineSigns.LINE);
        write(gc, value, NAMES, y, ink, FineSigns.LINE);
        return y + ROW;
    }

    private static List<String> lines(String text, double w) {
        List<String> all = new ArrayList<>();
        for (String line : text.lines().toList()) {
            all.addAll(wrapped(line.replace("\t", "    "), FineSigns.SAID, w - 20, 200, " -/;|&,"));
        }
        return all;
    }

    /** A text whole, in its own box. Gives back where it ends. */
    private static double well(GraphicsContext gc, String text, double w, double y, Color ink, int most) {
        List<String> lines = lines(text, w);
        int shown = Math.min(most, lines.size());
        double high = shown * 16 + 14;
        gc.setFill(Color.web("#08080d"));
        gc.fillRoundRect(0, y, w, high, 6, 6);
        gc.setStroke(ink == null ? RULE : MapSigns.faded(ink, 0.45));
        gc.setLineWidth(1);
        gc.strokeRoundRect(0.5, y + 0.5, w - 1, high - 1, 6, 6);
        for (int i = 0; i < shown; i++) {
            boolean last = i == shown - 1 && shown < lines.size();
            write(gc, last ? cut(lines.get(i) + " \u2026", FineSigns.SAID, w - 20) : lines.get(i), 10, y + 15 + i * 16, ink == null ? TEXT : ink,
                    FineSigns.SAID);
        }
        return y + high;
    }

    /** How long the same command took each time, the last one lit. */
    private double durations(GraphicsContext gc, double w, double y) {
        List<Command> runs = new ArrayList<>(past.stream().map(Past::command)
                .filter(one -> one.command().equals(picked.last().command()) && one.ran()).toList().reversed());
        if (runs.isEmpty()) {
            runs.addAll(picked.runs());
        }
        if (runs.size() < 2) {
            return y;
        }
        runs = runs.subList(Math.max(0, runs.size() - (int) (w / 8)), runs.size());
        long most = Math.max(1, runs.stream().mapToLong(Command::durationMs).max().orElse(1));
        head(gc, t("each time it ran"), MapSigns.AMBER, String.valueOf(runs.size()), w, y);
        writeTo(gc, LogsWords.took(most), w, y, MUTED, FineSigns.SAID);
        double bottom = y + 62;
        double wide = Math.min(14, Math.floor(w / runs.size()) - 2);
        for (int i = 0; i < runs.size(); i++) {
            Command one = runs.get(i);
            double high = Math.max(2, Math.round(36.0 * one.durationMs() / most));
            boolean its = one.at().equals(picked.last().at());
            gc.setFill(!one.success() ? FineSigns.FAULT : MapSigns.faded(MapSigns.AMBER, its ? 1 : 0.42));
            gc.fillRect(i * (wide + 2), bottom - high, wide, high);
        }
        line(gc, 0, bottom, w, bottom, FineSigns.WALL);
        return bottom + 30;
    }

    private double others(GraphicsContext gc, double w, double y) {
        List<Past> others = past.stream().filter(one -> picked.runs().stream().noneMatch(run -> run.at().equals(one.command().at()))).toList();
        if (others.isEmpty()) {
            return y;
        }
        head(gc, t("the other times"), MapSigns.GREEN, String.valueOf(others.size()), w, y);
        if (others.size() > 8) {
            wordTo(gc, t("all"), w, y, TEXT, () -> picks.thing(picked.deed().object()));
        }
        y += TITLE;
        for (Past one : others.subList(0, Math.min(8, others.size()))) {
            boolean bad = !one.command().success();
            boolean hot = hit(-6, y - 11, w + 12, ROW, () -> picks.go(one.session(), one.command()));
            if (hot) {
                gc.setFill(PICKED);
                gc.fillRoundRect(-6, y - 11, w + 12, ROW, 6, 6);
            }
            FineSigns.dot(gc, 5, y, bad ? FineSigns.FAULT : MapSigns.GREEN, 3);
            LocalDate day = LogBook.day(one.command().at());
            String when = (one.session().equals(here) ? "" : LogsWords.brief(day) + "  ") + LogsWords.minutes(one.command().at());
            double right = w - writeTo(gc, when, w, y, MUTED, FineSigns.SAID) - 12;
            write(gc, cut(LogsWords.verb(com.kubo.logs.Deeds.of(one.command().command())), FineSigns.LINE, right - 18), 18, y,
                    hot ? Color.WHITE : TEXT, FineSigns.LINE);
            y += ROW;
        }
        return y + 16;
    }

    // Several taken together

    private double several(GraphicsContext gc, double w, double y) {
        head(gc, Words.context("logs", "picked"), MapSigns.GREEN, String.valueOf(ticked.size()), w, y);
        wordTo(gc, t("let go"), w, y, TEXT, picks::untick);
        y += TITLE + 2;
        Font font = FineSigns.LINE;
        word(gc, t("copy the commands"), 0, y, TEXT, font, () -> picks.copy(commands(), t("{0} commands copied", ticked.size())));
        wordTo(gc, t("export"), w, y, TEXT, picks::export);
        y += 26;
        word(gc, t("copy what was done"), 0, y, TEXT, font, () -> picks.copy(told(), t("{0} lines copied", ticked.size())));
        y += 32;
        for (Did one : ticked) {
            y = line(gc, one, LogsWords.clock(one.at()), w, y, one.last().success() ? LogsWords.raw(one) ? MapSigns.CYAN
                    : LogsWords.ink(one.deed().sort())
                    : FineSigns.FAULT);
        }
        return y + 10;
    }

    /** The ones taken, in the order they ran. */
    private String commands() {
        StringBuilder all = new StringBuilder();
        for (Did one : ticked.reversed()) {
            all.append(one.last().command().strip()).append('\n');
        }
        return all.toString();
    }

    private String told() {
        StringBuilder all = new StringBuilder();
        for (Did one : ticked.reversed()) {
            all.append(LogsWords.full(LogBook.day(one.at()))).append("  ").append(LogsWords.clock(one.at())).append("  ")
                    .append(LogsWords.line(one.last()));
            if (!one.last().success()) {
                all.append("  (").append(one.last().ran() ? t("exit {0}", one.last().exitCode()) : t("no answer")).append(')');
            }
            all.append('\n');
        }
        return all.toString();
    }

    /** Every time the same thing was touched in the sessions that are read, the latest first. */
    static List<Past> past(LogBook book, Did did) {
        List<Past> all = new ArrayList<>();
        Deed deed = did.deed();
        String command = did.last().command();
        boolean named = deed.acts() && !deed.object().isEmpty() && deed.sort() != Deed.Sort.RUN;
        for (Digest digest : book.digests()) {
            for (Command one : digest.acts().reversed()) {
                if (one.command().equals(command) || named && com.kubo.logs.Deeds.of(one.command()).object().equals(deed.object())
                        && com.kubo.logs.Deeds.of(one.command()).acts()) {
                    all.add(new Past(digest.path(), one));
                }
            }
        }
        return all;
    }
}
