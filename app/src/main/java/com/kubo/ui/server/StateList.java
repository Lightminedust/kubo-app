package com.kubo.ui.server;

import com.kubo.health.Finding;
import com.kubo.health.Finding.Severity;
import com.kubo.health.HealthService;
import com.kubo.health.Moment;
import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;
import javafx.scene.shape.ArcType;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * How the server is, from every screen at once: what is broken, what is worth a look, what only root can tell, and what is as
 * it should be, a line each. What is still being read is there from the start, under its own name.
 */
final class StateList extends ClickMap {

    /**
     * One line, from the top of the whole picture: a finding, or something that happened. A check that has not answered yet is
     * neither, and so are the things that happened and are not told.
     */
    private record Row(Finding finding, Moment moment, List<String> title, List<String> detail, boolean beside, double top,
                       double tall) {
    }

    /** @param news whether it holds what happened rather than findings; {@code kind} is null then, and for what is being read */
    private record Frame(Severity kind, boolean news, int count, double top, double tall) {
    }

    private record Plan(List<Frame> frames, List<Row> rows, double tall) {
    }

    private static final double WALL = 5;
    private static final double NAMES = 24;
    private static final double AFTER = 18;
    private static final double LINE = 16;
    private static final double UNDER = 14;
    private static final double BETWEEN = 28;
    /** Stands for the ones that are not told. */
    private static final Moment MORE = new Moment(Instant.EPOCH, Moment.Kind.CHANGED, "", "", "", "");

    private Map<String, List<Finding>> found = Map.of();
    private Map<String, Boolean> reading = Map.of();
    private List<Moment> news = List.of();
    private String since = "";
    /** Whether all that happened is told, and not only what matters the most. */
    private boolean whole;
    private Finding chosen;
    private boolean root;
    private Plan plan;
    private double planned;
    private Consumer<Finding> onPick = finding -> {
    };
    private Consumer<Finding> onOpen = finding -> {
    };
    private Consumer<Moment> onNews = moment -> {
    };
    private Runnable onRoot = () -> {
    };
    private Runnable onAgain = () -> {
    };

    StateList() {
        super(false);
        setFocusTraversable(true);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && chosen != null) {
                onOpen.accept(chosen);
                event.consume();
            }
        });
    }

    void setOnPick(Consumer<Finding> onPick) {
        this.onPick = onPick;
    }

    void setOnOpen(Consumer<Finding> onOpen) {
        this.onOpen = onOpen;
    }

    /** Told what happened when it is clicked. */
    void setOnNews(Consumer<Moment> onNews) {
        this.onNews = onNews;
    }

    /** Asked for from what only root can tell. */
    void setOnRoot(Runnable onRoot) {
        this.onRoot = onRoot;
    }

    /** Asked for from what had no answer. */
    void setOnAgain(Runnable onAgain) {
        this.onAgain = onAgain;
    }

    /** @param root whether this account can become root */
    void show(Map<String, List<Finding>> found, Map<String, Boolean> reading, boolean root) {
        this.found = found;
        this.reading = reading;
        this.root = root;
        plan = null;
        paint();
    }

    /**
     * @param news  what happened since the server was last looked at, the latest first
     * @param since when that was, in words
     */
    void tell(List<Moment> news, String since) {
        if (!news.equals(this.news) || !since.equals(this.since)) {
            this.news = news;
            this.since = since;
            plan = null;
            paint();
        }
    }

    void choose(Finding finding) {
        chosen = finding;
        follow();
        paint();
    }

    /** Every finding, the worst first. */
    List<Finding> inOrder() {
        List<Finding> all = new ArrayList<>();
        for (Severity severity : Severity.values()) {
            for (List<Finding> some : found.values()) {
                some.stream().filter(one -> one.severity() == severity).forEach(all::add);
            }
        }
        return all;
    }

    private void step(int by) {
        List<Finding> all = inOrder();
        if (!all.isEmpty()) {
            int at = all.indexOf(chosen);
            onPick.accept(all.get(at < 0 ? 0 : Math.max(0, Math.min(all.size() - 1, at + by))));
        }
    }

    @Override
    protected double[] picked() {
        return plan().rows().stream().filter(row -> row.finding() != null && row.finding() == chosen).findFirst()
                .map(row -> new double[]{row.top() - 14, row.top() + row.tall() + 10}).orElse(null);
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
        double room = Math.max(120, planned - NAMES - AFTER);
        List<Frame> frames = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        List<String> waited = reading.entrySet().stream().filter(one -> one.getValue() && !found.containsKey(one.getKey()))
                .map(Map.Entry::getKey).toList();
        Map<Severity, List<Finding>> kinds = new EnumMap<>(Severity.class);
        inOrder().forEach(one -> kinds.computeIfAbsent(one.severity(), key -> new ArrayList<>()).add(one));
        double y = 10;
        boolean told = news.isEmpty();
        for (Map.Entry<Severity, List<Finding>> kind : kinds.entrySet()) {
            if (!told && kind.getKey() == Severity.FINE) {
                y = happened(frames, rows, room, y);
                told = true;
            }
            double top = y;
            y += 11;
            for (Finding finding : kind.getValue()) {
                Row row = row(finding, kind.getKey(), room, y);
                rows.add(row);
                y += row.tall();
            }
            frames.add(new Frame(kind.getKey(), false, kind.getValue().size(), top, y + 7 - top));
            y += BETWEEN;
        }
        if (!told) {
            y = happened(frames, rows, room, y);
        }
        if (!waited.isEmpty()) {
            double top = y;
            y += 11;
            for (String area : waited) {
                rows.add(new Row(null, null, List.of(words(area)), List.of(), false, y, 23));
                y += 23;
            }
            frames.add(new Frame(null, false, waited.size(), top, y + 7 - top));
            y += BETWEEN;
        }
        plan = new Plan(frames, rows, y - BETWEEN + 10);
        return plan;
    }

    /** What happened since the last visit, under what is wrong and over what is well. */
    private double happened(List<Frame> frames, List<Row> rows, double room, double from) {
        double y = from + 11;
        List<Moment> told = whole ? news : ServerNews.told(news, ServerNews.MOST);
        for (Moment one : told) {
            List<String> title = wrapped(one.said(), NAME, room - width(when(one), SMALL) - 12, 2);
            List<String> detail = one.why().isEmpty() ? List.of() : wrapped(one.why(), SMALL, room, 2);
            double tall = title.size() * LINE + detail.size() * UNDER + (detail.isEmpty() ? 7 : 10);
            rows.add(new Row(null, one, title, detail, false, y, tall));
            y += tall;
        }
        if (told.size() < news.size()) {
            rows.add(new Row(null, MORE, List.of(t("{0} more", news.size() - told.size())), List.of(), false, y, 22));
            y += 22;
        }
        frames.add(new Frame(null, true, 0, from, y + 7 - from));
        return y + BETWEEN;
    }

    private static String when(Moment one) {
        return Figures.when(LocalDateTime.ofInstant(one.at(), ZoneId.systemDefault()), LocalDateTime.now());
    }

    private static Row row(Finding finding, Severity kind, double room, double top) {
        List<String> title = wrapped(finding.title(), NAME, room, 2);
        boolean calm = kind == Severity.FINE;
        // What is well takes one line when its words leave room for the rest.
        boolean beside = calm && title.size() == 1 && width(finding.title(), LABEL) + 16 + width(finding.detail(), SMALL) <= room;
        List<String> detail = finding.detail().isEmpty() ? List.of() : wrapped(finding.detail(), SMALL, room, 2);
        double tall = title.size() * LINE + (beside ? 0 : detail.size() * UNDER) + (calm ? 7 : 11);
        return new Row(finding, null, title, detail, beside, top, tall);
    }

    /** What a check reads, in a few words. */
    static String words(String area) {
        return area.equals("hardware") ? HealthService.HARDWARE.words() : HealthService.CHECKS.stream()
                .filter(one -> one.area().equals(area)).map(HealthService.Check::words).findFirst().orElse(area);
    }

    @Override
    protected double content(double width) {
        return plan().tall();
    }

    // Drawing

    static Color colour(Severity kind) {
        return switch (kind) {
            case FIX -> MapSigns.ALERT;
            case LOOK, SILENT -> MapSigns.AMBER;
            case UNSEEN -> MapSigns.DIM;
            case FINE -> MapSigns.GREEN;
        };
    }

    private static String word(Severity kind) {
        return kind == null ? t("reading") : switch (kind) {
            case FIX -> t("to fix");
            case LOOK -> t("to look at");
            case SILENT -> t("no answer");
            case UNSEEN -> t("needs root");
            case FINE -> Words.context("health", "well");
        };
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        Plan all = plan();
        for (Frame frame : all.frames()) {
            if (frame.top() + frame.tall() > offset() - 10 && frame.top() < offset() + h + 10) {
                frame(gc, frame, w);
            }
        }
        for (Row row : all.rows()) {
            if (row.top() + row.tall() > offset() && row.top() < offset() + h) {
                row(gc, row, w, t);
            }
        }
    }

    private void frame(Brush gc, Frame frame, double w) {
        double y = Math.round(frame.top() - offset());
        Severity kind = frame.kind();
        boolean calls = kind == Severity.FIX || kind == Severity.LOOK || kind == Severity.SILENT;
        Color colour = calls ? colour(kind) : MapSigns.DIM;
        MapSigns.cabinet(gc, WALL, y, w - WALL - 5, frame.tall(), colour, calls ? 0.04 : 0.025, calls ? 0.6 : 0.34);
        String title = frame.news() ? t("since the last visit") : word(kind);
        MapSigns.onEdge(gc, title, NAMES + 10, y, calls ? colour : TEXT, HEADING);
        MapSigns.onEdge(gc, frame.news() ? since : String.valueOf(frame.count()), NAMES + 10 + width(title, HEADING) + 12, y, MUTED, SMALL);
        String verb = kind == Severity.UNSEEN && root ? t("become root") : kind == Severity.SILENT ? t("ask again") : "";
        if (!verb.isEmpty()) {
            double x = w - 18 - width(verb, SMALL);
            gc.setFill(WELL);
            gc.fillRect(x - 6, y - 8, width(verb, SMALL) + 12, 18);
            verb(gc, verb, x, y, MapSigns.CYAN, kind == Severity.UNSEEN ? onRoot : onAgain);
        }
    }

    private void row(Brush gc, Row row, double w, double t) {
        double top = row.top() - offset();
        if (row.moment() != null) {
            happened(gc, row, w, top);
            return;
        }
        Finding finding = row.finding();
        double y = top + (finding == null || finding.severity() == Severity.FINE ? 3.5 : 5.5) + LINE / 2;
        if (finding == null) {
            gc.setFill(WELL);
            gc.fillOval(WALL - 6, y - 6, 12, 12);
            gc.setStroke(MapSigns.CYAN);
            gc.setLineWidth(1.2);
            gc.strokeArc(WALL - 4, y - 4, 8, 8, -t * 260, 250, ArcType.OPEN);
            write(gc, row.title().get(0), NAMES, y, MUTED, LABEL);
            return;
        }
        boolean on = finding == chosen;
        boolean hot = hit(WALL + 1, top, w - WALL - 7, row.tall(), () -> onPick.accept(finding), () -> onOpen.accept(finding));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(WALL + 1.5, top, w - WALL - 8, row.tall());
        }
        if (on) {
            gc.setFill(MapSigns.CYAN);
            gc.fillRect(w - 8, top + 3, 2, row.tall() - 6);
        }
        Severity kind = finding.severity();
        Color colour = colour(kind);
        MapSigns.start(gc, WALL, y, colour);
        boolean calm = kind == Severity.FINE;
        Color ink = kind == Severity.FIX ? colour : calm && !on ? MapSigns.DIM : TEXT;
        for (String line : row.title()) {
            write(gc, line, NAMES, y, ink, calm ? LABEL : NAME);
            y += LINE;
        }
        if (row.beside()) {
            writeTo(gc, finding.detail(), w - AFTER, y - LINE, MUTED, SMALL);
            return;
        }
        for (String line : row.detail()) {
            write(gc, line, NAMES, y - 1.5, MUTED, SMALL);
            y += UNDER;
        }
    }

    private void happened(Brush gc, Row row, double w, double top) {
        Moment one = row.moment();
        boolean more = one == MORE;
        Runnable act = more ? () -> {
            whole = true;
            plan = null;
            paint();
        } : one.area().isEmpty() ? null : () -> onNews.accept(one);
        boolean hot = act != null && hit(WALL + 1, top, w - WALL - 7, row.tall(), act);
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(WALL + 1.5, top, w - WALL - 8, row.tall());
        }
        double y = top + 3.5 + LINE / 2;
        MapSigns.start(gc, WALL, y, more ? MapSigns.MUTED : one.kind() == Moment.Kind.STARTED ? MapSigns.GREEN
                : one.kind() == Moment.Kind.SIGNED_IN ? MapSigns.AMBER : MapSigns.DIM);
        if (!more) {
            writeTo(gc, when(one), w - AFTER, y, MUTED, SMALL);
        }
        for (String line : row.title()) {
            write(gc, line, NAMES, y, more ? hot ? TEXT : MUTED : TEXT, more ? LABEL : NAME);
            y += LINE;
        }
        for (String line : row.detail()) {
            write(gc, line, NAMES, y - 1.5, MUTED, SMALL);
            y += UNDER;
        }
    }
}
