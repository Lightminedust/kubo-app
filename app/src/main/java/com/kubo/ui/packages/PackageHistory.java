package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.model.packages.Job;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.Past;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.packages.Past.Step;
import com.kubo.ui.ClickMap;
import com.kubo.ui.LifeLine;
import com.kubo.ui.LifeLine.Sign;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Subject;
import javafx.scene.paint.Color;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * All that apt did on this server: how much each day on top, then each time, the latest first, with who asked for it, what
 * changed, and what puts it back as it was when something can.
 */
final class PackageHistory extends ClickMap {

    interface Hands {

        void pick(Pick pick);

        /** Asks before things are put back as they were; null when this account may not. */
        java.util.function.Consumer<Job> undo();
    }

    private record Word(String words, Color ink, Runnable act) {
    }

    /** What happened to several packages at the same time, on as many lines as their names need. */
    private record Block(Did did, List<List<Word>> lines) {
    }

    private record Row(Past past, boolean day, List<Block> blocks, List<String> wrong, Job undo, double top, double tall) {
    }

    private record Day(LocalDate date, Map<Did, Integer> did) {

        int all() {
            return did.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    private static final double SPINE = 140;
    private static final double NAMES = SPINE + 20;
    private static final double LINE = 17;
    private static final double BARS = 46;
    /** From one time to the next. */
    private static final double APART = 15;
    private static final int LINES = 2;
    private static final int LEAST = 14;
    private static final int MOST = 120;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    private PackageBook book = PackageBook.EMPTY;
    private Hands hands;
    private List<Row> rows;
    private List<Day> days = List.of();
    private double planned;
    /** The times somebody asked to see all of. */
    private final Set<LocalDateTime> whole = new HashSet<>();

    PackageHistory() {
        super(false);
    }

    void show(PackageBook book, Hands hands) {
        this.book = book;
        this.hands = hands;
        days = days(book.report().history(), book.report().machine());
        rows = null;
        paint();
    }

    /** Each day from the first thing that happened to now, as far back as can be drawn. */
    private static List<Day> days(List<Past> history, Machine machine) {
        LocalDate today = machine.clock() == null ? LocalDate.now() : machine.clock().toLocalDate();
        LocalDate first = history.isEmpty() ? today : history.get(history.size() - 1).at().toLocalDate();
        long wide = Math.max(LEAST, Math.min(MOST, ChronoUnit.DAYS.between(first, today) + 1));
        List<Day> days = new ArrayList<>();
        for (long back = wide - 1; back >= 0; back--) {
            days.add(new Day(today.minusDays(back), new EnumMap<>(Did.class)));
        }
        for (Past past : history) {
            long back = ChronoUnit.DAYS.between(past.at().toLocalDate(), today);
            if (back >= 0 && back < wide) {
                past.steps().forEach(step -> days.get((int) (wide - 1 - back)).did().merge(step.did(), 1, Integer::sum));
            }
        }
        return days;
    }

    // Where it all is

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        rows = null;
    }

    private List<Row> rows() {
        if (rows != null && planned == getWidth()) {
            return rows;
        }
        planned = getWidth();
        List<Row> all = new ArrayList<>();
        double y = head() + 8;
        LocalDate before = null;
        for (Past past : book.report().history()) {
            boolean every = whole.contains(past.at());
            List<Block> blocks = new ArrayList<>();
            for (Did did : Did.values()) {
                List<Step> its = past.of(did).toList();
                if (!its.isEmpty()) {
                    blocks.add(block(past, did, its, every));
                }
            }
            List<String> wrong = past.error().isBlank() ? List.of() : wrapped(past.error().strip().lines().findFirst().orElse(""), SMALL,
                    getWidth() - NAMES - 14, 2);
            double tall = 24 + blocks.stream().mapToInt(block -> block.lines().size()).sum() * LINE + wrong.size() * LINE + APART;
            LocalDate day = past.at().toLocalDate();
            all.add(new Row(past, !day.equals(before), blocks, wrong, book.undo(past), y, tall));
            before = day;
            y += tall;
        }
        rows = all;
        return rows;
    }

    /** What somebody asked for before what came with it; on two lines until somebody asks for all of them. */
    private Block block(Past past, Did did, List<Step> its, boolean every) {
        double room = getWidth() - 14 - NAMES;
        double first = width(PackageWords.did(did), SMALL) + 12;
        boolean versions = its.size() <= 3;
        List<List<Word>> lines = new ArrayList<>(List.of(new ArrayList<>()));
        double at = first;
        int left = its.size();
        for (Step step : its.stream().sorted((a, b) -> Boolean.compare(b.asked(), a.asked())).toList()) {
            String name = step.name();
            String said = !versions || step.from().isEmpty() || step.to().isEmpty() ? "" : step.from().equals(step.to()) ? "  " + step.to()
                    : "  " + step.from() + " → " + step.to();
            double wide = width(name + said, SMALL);
            String more = t("{0} more", left);
            // The last line keeps room for how many are not on it.
            boolean last = !every && lines.size() == LINES;
            if (at > first && at + wide + (last && left > 1 ? width(more, SMALL) + 14 : 0) > room) {
                if (last) {
                    lines.get(lines.size() - 1).add(new Word(more, MUTED, () -> {
                        whole.add(past.at());
                        rows = null;
                        paint();
                    }));
                    break;
                }
                lines.add(new ArrayList<>());
                at = first;
            }
            Pack pack = book.pack(name);
            Runnable act = pack == null || !pack.here() || hands == null ? null : () -> hands.pick(new Pick(Subject.PACK, name));
            lines.get(lines.size() - 1).add(new Word(name, step.asked() ? TEXT : MapSigns.DIM, act));
            if (!said.isEmpty()) {
                lines.get(lines.size() - 1).add(new Word(said.strip(), MUTED, null));
            }
            at += wide + 14;
            left--;
        }
        return new Block(did, lines);
    }

    @Override
    protected double content(double width) {
        List<Row> all = rows();
        return all.isEmpty() ? head() : all.get(all.size() - 1).top() + all.get(all.size() - 1).tall();
    }

    @Override
    protected double head() {
        return BARS + 44;
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        bars(gc, w);
        clipUnderHead(gc, w, h);
        List<Row> all = rows();
        if (all.isEmpty()) {
            write(gc, t("nothing is written of what apt did"), 4, head() + 14, MUTED, SMALL);
        } else {
            Row last = all.get(all.size() - 1);
            line(gc, SPINE, Math.max(head(), all.get(0).top() + 11 - offset()), SPINE, Math.min(h, last.top() + 11 - offset()), RULE);
        }
        for (Row row : all) {
            if (row.top() + row.tall() > offset() + head() && row.top() < offset() + h) {
                row(gc, row, w);
            }
        }
        gc.restore();
    }

    /** A bar for each day, as tall as what changed then: a day that changed everything does not flatten the others. */
    private void bars(Brush gc, double w) {
        double right = w - 8;
        double each = right / Math.max(1, days.size());
        double thick = Math.max(2, Math.min(16, each - 2));
        int most = days.stream().mapToInt(Day::all).max().orElse(0);
        double base = 14 + BARS;
        Day under = null;
        for (int i = 0; i < days.size(); i++) {
            Day day = days.get(i);
            double x = i * each;
            boolean hot = day.all() > 0 && hit(x, 8, each, BARS + 14, () -> rows().stream().filter(row -> row.past().at().toLocalDate()
                    .equals(day.date())).findFirst().ifPresent(row -> {
                        scrollTo(row.top() - head());
                        paint();
                    }));
            if (day.all() == 0) {
                continue;
            }
            under = hot ? day : under;
            double tall = Math.max(3, BARS * Math.sqrt(day.all() / (double) most));
            double y = base;
            for (Did did : Did.values()) {
                int many = day.did().getOrDefault(did, 0);
                double its = tall * many / day.all();
                gc.setFill(faded(PackageWords.ink(did), hot ? 1 : 0.75));
                gc.fillRect(x + (each - thick) / 2, y - its, thick, its);
                y -= its;
            }
        }
        line(gc, 0, base + 1, right, base + 1, RULE);
        if (!days.isEmpty()) {
            write(gc, day(days.get(0).date()), 0, base + 13, MUTED, SMALL);
            String now = t("today");
            writeTo(gc, now, right, base + 13, MUTED, SMALL);
            if (under != null) {
                String said = day(under.date()) + "  ·  " + PackageWords.packages(under.all());
                double wide = width(said, SMALL);
                double x = Math.max(width(day(days.get(0).date()), SMALL) + 14, Math.min(right - width(now, SMALL) - 14 - wide, days
                        .indexOf(under) * each + each / 2 - wide / 2));
                write(gc, said, x, base + 13, TEXT, SMALL);
            }
        }
    }

    private String day(LocalDate date) {
        return PackageWords.day(date, book.report().machine());
    }

    private void row(Brush gc, Row row, double w) {
        Past past = row.past();
        double y = row.top() - offset() + 11;
        if (row.day()) {
            write(gc, day(past.at().toLocalDate()), 0, y, TEXT, HEADING);
        }
        writeTo(gc, past.at().format(CLOCK), SPINE - 16, y, MUTED, SMALL);
        Did first = row.blocks().isEmpty() ? null : row.blocks().get(0).did();
        boolean failed = !row.wrong().isEmpty();
        gc.setFill(WELL);
        gc.fillOval(SPINE - 6.5, y - 7, 14, 14);
        LifeLine.sign(gc, failed || first == Did.REMOVED ? Sign.CROSS : first == Did.INSTALLED ? Sign.FULL : Sign.RING, SPINE + 0.5, y,
                failed ? MapSigns.ALERT : first == null ? MUTED : PackageWords.ink(first));
        double end = w - 10;
        if (row.undo() != null && hands != null && hands.undo() != null) {
            String verb = t("undo");
            verb(gc, verb, end - width(verb, SMALL), y, MapSigns.CYAN, () -> hands.undo().accept(row.undo()));
            end -= width(verb, SMALL) + 18;
        }
        if (!past.alone()) {
            end -= writeTo(gc, PackageWords.by(past), end, y, MapSigns.DIM, SMALL) + 18;
        }
        String asked = past.alone() ? t("by itself") : past.command().isBlank() ? "" : PackageShelves.program(past.command());
        write(gc, cut(asked, LABEL, end - NAMES), NAMES, y, past.alone() ? MapSigns.GREEN : TEXT, LABEL);
        y += 20;
        for (Block block : row.blocks()) {
            double from = NAMES + write(gc, PackageWords.did(block.did()), NAMES, y, PackageWords.ink(block.did()), SMALL) + 12;
            for (List<Word> line : block.lines()) {
                double x = from;
                for (Word word : line) {
                    String words = cut(word.words(), SMALL, w - 10 - x);
                    double wide = width(words, SMALL);
                    boolean hot = word.act() != null && y > head() && hit(x - 4, y - 8, wide + 8, 16, word.act());
                    write(gc, words, x, y, hot ? MapSigns.CYAN : word.ink(), SMALL);
                    x += wide + 14;
                }
                y += LINE;
            }
        }
        for (String line : row.wrong()) {
            write(gc, line, NAMES, y, MapSigns.ALERT, SMALL);
            y += LINE;
        }
    }
}
