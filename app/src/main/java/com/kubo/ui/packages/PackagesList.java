package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Room;
import com.kubo.model.packages.Trust;
import com.kubo.packages.PackageReading.Found;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.packages.PackageShelves.Item;
import com.kubo.ui.packages.PackageShelves.Kind;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Shelf;
import com.kubo.ui.packages.PackageWords.Said;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Every package of the server. First what something is to be done about: what stopped half way, the versions that wait, what
 * still runs a former one, the settings that were put aside, what may go. Then what is there: what somebody chose, and in
 * one line what the system is made of. On top, when the sources were last asked, who installs what they correct, and the room
 * there is.
 */
final class PackagesList extends ClickMap {

    /** What the lines above the shelves do. */
    interface Hands {

        /** Asks the sources again what they offer; null when this account may not. */
        Runnable read();

        /** Has the server install the corrections of security on its own, or not any more; null when this account may not. */
        Consumer<Boolean> habits();

        /** Reads again as root what this account does not see, null when it cannot be. */
        Runnable root();
    }

    private record Row(Item item, Kind kind, List<String> about, double top, double tall) {
    }

    /** One line for many. */
    private record Fold(Shelf shelf, double top) {
    }

    private record Frame(Shelf shelf, boolean open, double top, double tall) {
    }

    private record Plan(List<Frame> frames, List<Row> rows, List<Fold> folds, double tall) {
    }

    private static final double WALL = 23.5;
    private static final double NAMES = WALL + MapSigns.SOCKET / 2 + 11;
    /** What is left after the words at the end of a line. */
    private static final double AFTER = 18;
    private static final double ONE = 25;
    private static final double LINE = 14;
    /** Sources that were not read for longer say nothing any more of what waits. */
    private static final Duration OLD = Duration.ofDays(7);

    private PackageBook book = PackageBook.EMPTY;
    private String working = "";
    private String unseen = "";
    private Trust trust;
    private String wanted = "";
    private List<Found> found;
    private List<Shelf> shelves = List.of();
    private final Set<Kind> open = EnumSet.noneOf(Kind.class);
    private Plan plan;
    /** The width it was made for. */
    private double planned;
    private Pick chosen;
    private Consumer<Pick> onSelect = pick -> {
    };
    private Hands hands;

    PackagesList() {
        super(false);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            }
        });
    }

    void setOnSelect(Consumer<Pick> onSelect) {
        this.onSelect = onSelect;
    }

    void setHands(Hands hands) {
        this.hands = hands;
        paint();
    }

    /**
     * @param working what Kubo asked and is still going on, empty for nothing
     * @param trust   whom they come from, null until it was read
     * @param unseen  why nothing is known of what runs, empty when it was looked at
     */
    void show(PackageBook book, Trust trust, String working, String unseen) {
        this.book = book;
        this.trust = trust;
        this.working = working;
        this.unseen = unseen;
        fill();
    }

    /**
     * Only what has these words in it, wherever it is.
     *
     * @param found what the sources offer under them, null while they are asked
     */
    void find(String words, List<Found> found) {
        boolean other = !wanted.equals(words == null ? "" : words.strip());
        wanted = words == null ? "" : words.strip();
        this.found = found;
        fill();
        if (other) {
            scrollTo(0);
        }
    }

    private void fill() {
        shelves = PackageShelves.of(book, trust, working, unseen, wanted, found);
        plan = null;
        see();
        paint();
    }

    void choose(Pick pick) {
        chosen = pick;
        see();
        paint();
    }

    /** Brings what is picked in sight. One that is put away with many others is shown among them. */
    private void see() {
        shelves.stream().filter(shelf -> shelf.rest().stream().anyMatch(item -> item.pick().equals(chosen))).findFirst()
                .ifPresent(shelf -> {
                    if (open.add(shelf.kind())) {
                        plan = null;
                    }
                });
        follow();
    }

    /** What there is to show first: what is worst among the packages. Null when there is nothing. */
    Pick first() {
        return shelves.stream().filter(shelf -> shelf.kind() != Kind.SOURCES).flatMap(shelf -> shelf.items().stream()).findFirst().map(Item::pick)
                .orElse(null);
    }

    /** Whether it is still there to be picked. */
    boolean has(Pick pick) {
        return pick != null && shelves.stream().anyMatch(shelf -> shelf.items().stream().anyMatch(item -> item.pick().equals(pick))
                || shelf.rest().stream().anyMatch(item -> item.pick().equals(pick)));
    }

    List<Shelf> shelves() {
        return shelves;
    }

    /** Opens what is only counted. */
    void unfold(Kind kind) {
        if (open.add(kind)) {
            plan = null;
            paint();
        }
    }

    /** The one after it, or before, among those that are drawn. */
    private void step(int by) {
        List<Row> rows = plan().rows();
        int at = -1;
        for (int i = 0; i < rows.size(); i++) {
            at = rows.get(i).item().pick().equals(chosen) ? i : at;
        }
        if (!rows.isEmpty()) {
            onSelect.accept(rows.get(at < 0 ? 0 : Math.max(0, Math.min(rows.size() - 1, at + by))).item().pick());
        }
    }

    @Override
    protected double[] picked() {
        return plan().rows().stream().filter(row -> row.item().pick().equals(chosen)).findFirst().map(row -> new double[]{
                row.top() - 26, row.top() + row.tall() + 10}).orElse(null);
    }

    // Where it all is

    /** Everything stands where the letters it was measured in left it room. */
    @Override
    protected void forget() {
        plan = null;
    }

    private Plan plan() {
        if (plan != null && planned == getWidth()) {
            return plan;
        }
        planned = getWidth();
        List<Frame> frames = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        List<Fold> folds = new ArrayList<>();
        double y = head() + 14;
        for (Shelf shelf : shelves) {
            boolean opened = open.contains(shelf.kind());
            double top = y;
            y += 12;
            y = rows(rows, shelf.items(), shelf.kind(), y);
            if (opened) {
                y = rows(rows, shelf.rest(), shelf.kind(), y);
            } else if (!shelf.more().isEmpty()) {
                folds.add(new Fold(shelf, y));
                y += ONE;
            }
            frames.add(new Frame(shelf, opened, top, y + 8 - top));
            y += 30;
        }
        plan = new Plan(frames, rows, folds, y - 16);
        return plan;
    }

    private double rows(List<Row> rows, List<Item> items, Kind kind, double from) {
        double y = from;
        for (Item item : items) {
            // What it is matters when its name was not enough to find it.
            List<String> about = wanted.isEmpty() || item.about().isEmpty() ? List.of() : wrapped(item.about(), SMALL, getWidth()
                    - AFTER - NAMES, 2);
            double tall = ONE + about.size() * LINE;
            rows.add(new Row(item, kind, about, y, tall));
            y += tall;
        }
        return y;
    }

    @Override
    protected double content(double width) {
        return shelves.isEmpty() ? head() : plan().tall();
    }

    @Override
    protected double head() {
        return 84;
    }

    // Drawing

    /** The kinds, as they are said over their shelf. */
    static String word(Kind kind) {
        return switch (kind) {
            case WORK -> t("at work");
            case HALF -> t("stopped half way");
            case WAIT -> t("to install");
            case RESTART -> t("to restart");
            case ASIDE -> t("settings put aside");
            case SOURCES -> t("sources");
            case CLEAN -> t("may go");
            case ALONE -> t("nobody updates them");
            case CHOSEN -> t("chosen here");
            case SYSTEM -> t("system");
            case VENDOR -> t("from their own authors");
            case FOUND -> t("in the sources");
        };
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        PackagesReport report = book.report();
        if (!report.apt()) {
            return;
        }
        head(gc, report, w);
        clipUnderHead(gc, w, h);
        Plan all = plan();
        double from = offset() + head();
        double to = offset() + h;
        for (Frame frame : all.frames()) {
            if (frame.top() + frame.tall() > from - 10 && frame.top() < to + 10) {
                frame(gc, frame, w);
            }
        }
        for (Fold fold : all.folds()) {
            if (fold.top() + ONE > from && fold.top() < to) {
                fold(gc, fold, w);
            }
        }
        for (Row row : all.rows()) {
            if (row.top() + row.tall() > from && row.top() < to) {
                row(gc, row, w);
            }
        }
        if (all.frames().isEmpty()) {
            write(gc, t("nothing found"), 4, head() + 24, MUTED, SMALL);
        }
        gc.restore();
    }

    private void frame(Brush gc, Frame frame, double w) {
        double y = Math.round(frame.top() - offset());
        Color colour = frame.shelf().ink();
        boolean calls = !colour.equals(MapSigns.DIM);
        MapSigns.cabinet(gc, WALL, y, w - WALL - 5, frame.tall(), colour, calls ? 0.04 : 0.025, calls ? 0.6 : 0.34);
        String title = word(frame.shelf().kind());
        MapSigns.onEdge(gc, title, WALL + 34, y, calls ? colour : TEXT, HEADING);
        if (frame.shelf().count() > 0) {
            MapSigns.onEdge(gc, String.valueOf(count(frame.shelf())), WALL + 34 + width(title, HEADING) + 12, y, MUTED, SMALL);
        }
        if (frame.open() && !frame.shelf().rest().isEmpty()) {
            String hide = t("hide");
            double x = w - 16 - width(hide, SMALL);
            gc.setFill(WELL);
            gc.fillRect(x - 6, y - 8, width(hide, SMALL) + 12, 18);
            verb(gc, hide, x, y, MapSigns.CYAN, () -> {
                open.remove(frame.shelf().kind());
                plan = null;
                paint();
            });
        }
    }

    /** All that waits is one line of its shelf, and none of what waits. */
    private static int count(Shelf shelf) {
        return shelf.count() - (int) shelf.items().stream().filter(item -> item.pick().subject() == PackageShelves.Subject.ALL).count();
    }

    private void fold(Brush gc, Fold fold, double w) {
        double y = Math.round(fold.top() - offset());
        double from = Math.max(head(), y);
        boolean opens = !fold.shelf().rest().isEmpty();
        boolean hot = opens && y + ONE > from && hit(WALL, from, w - WALL - 5, y + ONE - from, () -> {
            open.add(fold.shelf().kind());
            plan = null;
            paint();
        });
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(WALL + 1, y, w - WALL - 7, ONE);
        }
        double line = y + ONE / 2;
        Runnable root = opens || fold.shelf().kind() != Kind.RESTART || hands == null ? null : hands.root();
        if (root != null) {
            String cure = t("read as root");
            verb(gc, cure, w - AFTER - width(cure, SMALL), line, MapSigns.CYAN, root);
        }
        double wide = write(gc, fold.shelf().more(), NAMES, line, hot ? MapSigns.CYAN : MUTED, SMALL);
        if (opens) {
            line(gc, NAMES, line + 8, NAMES + wide, line + 8, hot ? MapSigns.CYAN : RULE);
        }
    }

    private void row(Brush gc, Row row, double w) {
        Item item = row.item();
        double y = Math.round(row.top() - offset());
        boolean on = item.pick().equals(chosen);
        double from = Math.max(head(), y);
        boolean hot = y + row.tall() > from && hit(WALL, from, w - WALL - 5, y + row.tall() - from, () -> onSelect.accept(item.pick()));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(WALL + 1, y, w - WALL - 7, row.tall());
        }
        if (on) {
            gc.setFill(MapSigns.CYAN);
            gc.fillRect(w - 7.5, y + 3, 2, row.tall() - 6);
        }
        double line = y + ONE / 2;
        Color ink = item.ink() == null ? TEXT : item.ink();
        mark(gc, item, line, on);
        double end = w - AFTER;
        String said = item.said().words();
        double named = NAMES + width(item.name(), NAME);
        if (!said.isEmpty() && named + 10 + width(said, SMALL) <= end) {
            end -= writeTo(gc, said, end, line, item.said().ink(), SMALL) + 10;
        } else if (!said.isEmpty() && !item.said().ink().equals(MapSigns.MUTED)) {
            // No room for the words: what they say is in the colour of its name.
            ink = item.said().ink();
        }
        write(gc, cut(item.name(), NAME, end - NAMES), NAMES, line, ink, NAME);
        for (int i = 0; i < row.about().size(); i++) {
            write(gc, row.about().get(i), NAMES, line + 15 + i * LINE, MUTED, SMALL);
        }
    }

    /** The port its service answers on, in the wall; a mark on the wall for one without. */
    private void mark(Brush gc, Item item, double y, boolean on) {
        if (item.port() == 0) {
            gc.setFill(WELL);
            gc.fillOval(WALL - 4.5, y - 4.5, 9, 9);
            gc.setStroke(item.ink() != null ? item.ink() : item.said().ink().equals(MapSigns.MUTED) ? MapSigns.DIM : item.said().ink());
            gc.setLineWidth(1.1);
            gc.strokeOval(WALL - 3.5, y - 3.5, 7, 7);
            return;
        }
        MapSigns.socketWell(gc, WALL, y);
        MapSigns.socket(gc, String.valueOf(item.port()), WALL, y, MapSigns.DIM, false, on);
    }

    // On top

    private void head(Brush gc, PackagesReport report, double w) {
        double label = Math.max(width(t("sources"), SMALL), Math.max(width(t("security"), SMALL), width(t("disk"), SMALL))) + 12;
        String age = PackageWords.ago(report.index(), report.machine());
        boolean old = report.index() == null || report.machine().now() != null && Duration.between(report.index(), report.machine()
                .now()).compareTo(OLD) > 0;
        Runnable read = hands == null ? null : hands.read();
        fact(gc, t("sources"), 14, label, new Said(age.isEmpty() ? t("not known when they were asked")
                : Words.context("sources", "asked {0} ago", age), old
                ? MapSigns.AMBER : TEXT), read == null ? "" : t("ask again"), read, w);
        Consumer<Boolean> switches = hands == null ? null : hands.habits();
        boolean secured = report.habits().secured();
        fact(gc, t("security"), 36, label, PackageWords.habits(report.habits(), report.machine()), switches == null ? "" : secured
                ? t("turn off") : t("automate"), switches == null ? null : () -> switches.accept(!secured), w);
        room(gc, report, label, w);
    }

    /** A line of its own words, with what changes it at its end. */
    private void fact(Brush gc, String name, double y, double label, Said said, String verb, Runnable act, double w) {
        write(gc, name, 0, y, MUTED, SMALL);
        double end = w - 5;
        if (act != null) {
            double wide = width(verb, SMALL);
            verb(gc, verb, end - wide, y, MapSigns.CYAN, act);
            end -= wide + 10;
        }
        write(gc, cut(said.words(), SMALL, end - label), label, y, said.ink(), SMALL);
    }

    /** What is used of the disk, with what the versions that wait would take of it. */
    private void room(Brush gc, PackagesReport report, double label, double w) {
        Room.Disk disk = report.room().of("/usr") != null ? report.room().of("/usr") : report.room().of("/");
        Room.Disk small = book.tooSmall();
        disk = small != null ? small : disk;
        if (disk == null || disk.total() <= 0) {
            return;
        }
        String free = Words.context("disk", "{0} free", Figures.bytes(disk.free()));
        String of = small != null && small.path().equals("/boot") ? "/boot" : "";
        double values = width(free, SMALL) + 10;
        double ofs = of.isEmpty() ? 0 : width(of, SMALL) + 10;
        double graph = w - 5 - label - values - ofs;
        double used = 1 - disk.free() / (double) disk.total();
        double top = Math.round(58.0) - 2;
        double takes = Math.min(1 - used, book.needed() / (double) disk.total());
        Color ink = small != null || used + takes > 0.95 ? MapSigns.ALERT : used + takes > 0.85 ? MapSigns.AMBER : MapSigns.CYAN;
        write(gc, t("disk"), 0, 58, MUTED, SMALL);
        gc.setFill(RULE);
        gc.fillRect(label, top, graph, 5);
        gc.setFill(faded(ink, 0.42));
        gc.fillRect(label, top, graph * used, 5);
        gc.setFill(ink);
        gc.fillRect(label + graph * used, top, book.updates().isEmpty() ? 0 : Math.max(2, graph * takes), 5);
        writeTo(gc, free, label + graph + values, 58, small != null ? MapSigns.ALERT : TEXT, SMALL);
        if (!of.isEmpty()) {
            writeTo(gc, of, w - 5, 58, MUTED, SMALL);
        }
    }

    /** Only for the previews and the tests: where the line of this one is, in the middle of it. */
    double[] at(Pick pick) {
        return plan().rows().stream().filter(row -> row.item().pick().equals(pick)).findFirst().map(row -> new double[]{NAMES + 10,
                row.top() + row.tall() / 2 - offset()}).orElse(null);
    }
}
