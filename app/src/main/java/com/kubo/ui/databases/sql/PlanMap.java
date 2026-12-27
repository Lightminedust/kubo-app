package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlPlan;
import com.kubo.databases.sql.SqlPlan.Step;
import com.kubo.databases.sql.SqlText;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.BoxSigns;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** How the database goes about a query: what each step reads, by which way, how many rows come out of it and what it costs. */
final class PlanMap extends ClickMap {

    private record Line(Step step, int deep, int above) {
    }

    private static final double ROW = 46;
    private static final double IN = 22;
    private static final double SHARE = 120;

    private SqlPlan plan;
    private Scheme scheme = Scheme.EMPTY;
    private Engine engine = Engine.POSTGRES;
    private final List<Line> lines = new ArrayList<>();
    private BiConsumer<Table, List<String>> index = (table, columns) -> { };

    PlanMap() {
        super(true);
    }

    /** @param index makes one on these columns */
    void setHands(BiConsumer<Table, List<String>> index) {
        this.index = index;
    }

    void show(Engine engine, Scheme scheme, SqlPlan plan) {
        this.engine = engine;
        this.scheme = scheme;
        this.plan = plan;
        lines.clear();
        put(plan.first(), 0, -1);
        scrollTo(0);
        paint();
    }

    private void put(Step step, int deep, int above) {
        lines.add(new Line(step, deep, above));
        int its = lines.size() - 1;
        step.from().forEach(one -> put(one, deep + 1, its));
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double content(double width) {
        return lines.size() * ROW + 12;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (plan == null) {
            return;
        }
        double top = 20 - Math.round(offset());
        for (int i = 0; i < lines.size(); i++) {
            Line one = lines.get(i);
            if (one.above() >= 0) {
                double x = 7 + (one.deep() - 1) * IN;
                FineSigns.hook(gc, x, top + one.above() * ROW + 7, top + i * ROW, 7 + one.deep() * IN - 6, FineSigns.UNDER, 1.3);
            }
        }
        for (int i = 0; i < lines.size(); i++) {
            step(gc, lines.get(i), w, top + i * ROW);
        }
    }

    private void step(GraphicsContext gc, Line line, double w, double y) {
        Step its = line.step();
        double x = 7 + line.deep() * IN;
        Color ink = its.whole() ? MapSigns.AMBER : !its.index().isEmpty() ? MapSigns.GREEN : its.table().isEmpty() ? FineSigns.VIOLET : MapSigns.CYAN;
        FineSigns.node(gc, x, y, ink, true);
        double right = w - SHARE - 4;
        String rows = its.rows() < 0 ? "" : t("{0} rows", DataWords.brief(Math.round(its.rows())));
        double end = right - 16 - writeTo(gc, rows, right - 16, y, TEXT, FineSigns.LINE);
        // A guess that is far off is why a wrong way was taken.
        if (its.guess() >= 0 && (its.guess() > 20 * Math.max(1, its.rows()) || its.rows() > 20 * Math.max(1, its.guess()))) {
            writeTo(gc, t("{0} expected", DataWords.brief(Math.round(its.guess()))), right - 16, y + 16, MapSigns.AMBER, FineSigns.SMALLEST);
        }
        if (its.cost() > 0.004) {
            BoxSigns.ribs(gc, right, y - 5, SHARE, 9, List.of(new BoxSigns.Part(its.cost(), its.cost() > 0.5 ? MapSigns.AMBER : MapSigns.CYAN, 0.9,
                    "", ink, false)), 1, 6);
        }
        writeTo(gc, its.took() >= 0 ? ms(its.took()) : its.cost() < 0.005 ? "" : Math.round(its.cost() * 100) + " %", w - 4, y + 16, MUTED,
                FineSigns.SMALLEST);
        double at = x + 14;
        String does = said(its);
        at += write(gc, cut(does, FineSigns.STRONG, end - at - 8), at, y, its.whole() ? MapSigns.AMBER : TEXT, FineSigns.STRONG) + 9;
        if (!its.table().isEmpty() && at < end - 30) {
            at += write(gc, cut(its.table(), FineSigns.STRONG, end - at), at, y, MapSigns.CYAN, FineSigns.STRONG) + 9;
        }
        if (!its.index().isEmpty() && at < end - 30) {
            write(gc, cut(its.index(), FineSigns.LINE, end - at), at, y, MapSigns.GREEN, FineSigns.LINE);
        }
        double under = x + 14;
        List<String> wanted = its.whole() ? wanted(its) : List.of();
        if (!wanted.isEmpty()) {
            Table table = scheme.table(its.table());
            under += verb(gc, t("an index on {0}", String.join(", ", wanted)), under, y + 17, MapSigns.AMBER, () -> index.accept(table, wanted)) + 14;
        }
        if (!its.on().isEmpty()) {
            write(gc, cut(its.on().replaceAll("::[a-z ]+(\\(\\d+\\))?", ""), FineSigns.SAID, right - 110 - under), under, y + 17, QUIET,
                    FineSigns.SAID);
        }
    }

    static String ms(double took) {
        return took < 10 ? String.format(Locale.ROOT, "%.1f ms", took) : took < 10_000 ? Math.round(took) + " ms" : Math.round(took / 1000) + " s";
    }

    /** The columns it is filtered by, when no index begins with them. */
    private List<String> wanted(Step step) {
        Table table = scheme.table(step.table());
        if (table == null || !table.holds() || step.on().isEmpty()) {
            return List.of();
        }
        List<String> all = new ArrayList<>();
        for (SqlText.Token one : SqlText.cut(engine, step.on())) {
            Scheme.Column column = one.kind() == SqlText.Kind.WORD || one.kind() == SqlText.Kind.NAME ? table.column(one.name()) : null;
            if (column != null && !column.json() && !column.bytes() && !all.contains(column.name())) {
                all.add(column.name());
            }
        }
        return all.size() > 3 ? all.subList(0, 3) : all;
    }

    /** What it does in the words of somebody, the engine's own when there are none. */
    static String said(Step step) {
        String its = step.does().toLowerCase(Locale.ROOT);
        return switch (its) {
            case "seq scan", "full scan" -> t("reads the whole of");
            case "index scan", "index only scan", "bitmap heap scan", "ref", "eq_ref", "range", "index", "const", "ref_or_null",
                    "bitmap index scan" ->
                    t("finds its rows in");
            case "hash join", "nested loop", "merge join" -> t("puts them side by side");
            case "hash" -> t("keeps them at hand");
            case "sort", "ordering", "filesort", "incremental sort" -> t("sorts them");
            case "aggregate", "grouping", "hashaggregate", "groupaggregate", "temporary table" -> t("adds them up");
            case "limit" -> t("takes the first ones");
            case "gather", "gather merge" -> t("shares the work");
            case "materialize", "memoize" -> t("remembers them");
            case "unique", "duplicates removal" -> t("leaves out those alike");
            case "result" -> t("gives the answer");
            default -> its;
        };
    }
}
