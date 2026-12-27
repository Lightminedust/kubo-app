package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Who;
import com.kubo.databases.Flaw;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlFlaw;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Who comes to the server, its databases, and the tables of the one that is open with what leads from one to another. */
final class SchemeMap extends TiedMap {

    interface Hands extends Doors {
        void table(Table table);

        void draft();
    }

    private enum Order { LINKED, SIZE, NAME }

    private static final double ROW = 25;
    private static final double GAP = 30;

    private SqlRoom room;
    private SchemePlan plan;
    private double planned = -1;
    private List<Table> sorted = List.of();
    private Order order = Order.LINKED;
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
        doors(hands);
    }

    /** @param doors what is wrong with the way in */
    void show(SqlRoom room, List<Flaw> doors) {
        boolean other = this.room == null || !this.room.base().equals(room.base());
        if (this.room == null || this.room.scheme() != room.scheme()) {
            planned = -1;
        }
        this.room = room;
        in(new In(room.held(), doors, room.overview() == null ? 0 : room.overview().sessions().size(), room.overview() == null ? 0
                : room.overview().maxConnections(), room.base(), room.bases().stream().map(one -> new Base(one.name(), one.bytes(), one.system()))
                .toList()));
        if (other) {
            order = Order.LINKED;
            scrollTo(0);
        }
        sort();
        paint();
    }

    private void sort() {
        sorted = room.scheme().tables().stream().sorted(order == Order.NAME ? Comparator.comparing(Table::called)
                : Comparator.comparingLong(Table::bytes).reversed()).toList();
    }

    private SchemePlan plan(double w) {
        if (planned != w || plan == null) {
            planned = w;
            plan = SchemePlan.of(room.scheme(), w);
        }
        return plan;
    }

    private int columns(double w) {
        return w > 620 && sorted.size() > 5 ? 2 : 1;
    }

    @Override
    protected double content(double width) {
        if (room == null) {
            return 0;
        }
        double from = over(width) + 34;
        return order == Order.LINKED ? from + plan(width).tall() + 10 : from + Math.ceil((double) sorted.size() / columns(width)) * ROW + 10;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (room == null) {
            return;
        }
        double up = -Math.round(offset());
        over(gc, w, up);
        double y = up + over(w);
        head(gc, w, y);
        y += 34;
        if (room.scheme().tables().isEmpty()) {
            if (!room.base().isEmpty() && room.scheme() != Scheme.EMPTY) {
                write(gc, t("no table yet"), 0, y, QUIET, FineSigns.LINE);
            }
            return;
        }
        if (order == Order.LINKED) {
            linked(gc, plan(w), w, h, y);
        } else {
            list(gc, w, h, y);
        }
    }

    // Its tables

    private void head(GraphicsContext gc, double w, double y) {
        if (room.base().isEmpty()) {
            return;
        }
        double x = write(gc, room.base(), 0, y, FineSigns.VIOLET, NAME) + 12;
        int many = room.scheme().tables().size();
        if (room.scheme() != Scheme.EMPTY) {
            x += write(gc, many == 1 ? t("1 table") : t("{0} tables", many), x, y, MUTED, FineSigns.LINE) + 16;
            x += verb(gc, t("new table"), x, y, Color.WHITE, hands == null ? null : hands::draft) + 16;
        }
        double right = w;
        for (Order one : List.of(Order.NAME, Order.SIZE, Order.LINKED)) {
            String word = switch (one) {
                case LINKED -> Words.context("sql", "links");
                case SIZE -> t("biggest");
                case NAME -> t("by name");
            };
            double wide = width(word, FineSigns.SAID);
            right -= wide;
            boolean hot = hit(right - 5, y - 10, wide + 10, 20, () -> {
                order = one;
                sort();
                paint();
            });
            write(gc, word, right, y, one == order ? Color.WHITE : hot ? TEXT : QUIET, FineSigns.SAID);
            if (one == order) {
                line(gc, right, y + 9, right + wide, y + 9, FineSigns.VIOLET);
            }
            right -= 16;
        }
        line(gc, 0, y + 14, w, y + 14, FineSigns.HAIR);
    }

    private static Color edge(Table table) {
        return switch (table.kind()) {
            case TABLE -> MapSigns.CYAN;
            case VIEW, STORED -> FineSigns.VIOLET;
            case FOREIGN -> MapSigns.MAGENTA;
        };
    }

    static String rows(Table table) {
        return table.rows() < 0 ? switch (table.kind()) {
            case VIEW -> Words.context("sql", "view");
            case STORED -> t("stored view");
            case FOREIGN -> t("elsewhere");
            default -> "";
        } : table.rows() == 1 ? t("1 row") : t("{0} rows", DataWords.many(table.rows()));
    }

    private Color ink(Table table) {
        List<SqlFlaw> flaws = room.flaws(table);
        return flaws.isEmpty() ? null : flaws.stream().anyMatch(SqlFlaw::grave) ? FineSigns.FAULT : MapSigns.AMBER;
    }

    @Override
    protected double begins() {
        return over(getWidth()) + 34;
    }

    @Override
    protected SchemePlan plan() {
        return plan;
    }

    @Override
    protected void card(GraphicsContext gc, SchemePlan.Card card, double y, double alpha, boolean on) {
        Table table = card.table();
        double x = card.x();
        double wide = card.wide();
        boolean hot = hands != null && hit(x, y, wide, card.tall(), () -> hands.table(table));
        Color edge = edge(table);
        gc.setFill(Flow.WELL);
        gc.fillRect(x, y, wide, card.tall());
        gc.setFill(MapSigns.faded(edge, (hot || on ? 0.16 : 0.055) * alpha));
        gc.fillRect(x, y, wide, card.tall());
        gc.setStroke(MapSigns.faded(edge, (hot || on ? 1 : 0.55) * alpha));
        gc.setLineWidth(hot || on ? 1.5 : 1);
        if (table.kind() != Kind.TABLE) {
            gc.setLineDashes(4, 3);
        }
        gc.strokeRect(x + 0.5, y + 0.5, wide - 1, card.tall() - 1);
        gc.setLineDashes();
        Color ink = ink(table);
        double right = x + wide - 10;
        if (ink != null) {
            gc.setFill(MapSigns.faded(ink, alpha));
            gc.fillPolygon(new double[]{right - 7, right - 3, right + 1}, new double[]{y + 16, y + 8, y + 16}, 3);
            right -= 14;
        }
        String rows = rows(table);
        Color name = MapSigns.faded(hot || on ? Color.WHITE : TEXT, alpha);
        mark(gc, card, y, alpha);
        if (card.head() < SchemePlan.HEAD) {
            // Its name is whole: what is told of its rows is what gives way.
            double its = width(table.called(), FineSigns.STRONG);
            String few = rows.replaceFirst("(?<=\\d) \\p{L}+$", "");
            double room = right - x - 9 - its - 10;
            String told = beside(card) ? "" : width(rows, FineSigns.SMALLEST) <= room ? rows : width(few, FineSigns.SMALLEST) <= room ? few : "";
            double many = told.isEmpty() ? -10 : writeTo(gc, told, right, y + card.head() / 2, MapSigns.faded(MUTED, alpha), FineSigns.SMALLEST);
            write(gc, cut(table.called(), its <= right - x - 9 ? FineSigns.STRONG : FineSigns.LINE, right - many - 10 - x - 9), x + 9,
                    y + card.head() / 2, name,
                    its <= right - x - 9 ? FineSigns.STRONG : FineSigns.LINE);
            pins(gc, card, y, alpha);
            return;
        }
        write(gc, fit(table.called(), FineSigns.STRONG, right - x - 9), x + 9, y + 13, name, FineSigns.STRONG);
        double end = x + 9 + write(gc, rows, x + 9, y + 28, MapSigns.faded(MUTED, alpha), FineSigns.SMALLEST) + 8;
        if (table.bytes() > 0) {
            writeTo(gc, Figures.bytes(table.bytes()), Math.max(x + wide - 10, end), y + 28, MapSigns.faded(QUIET, alpha), FineSigns.SMALLEST);
        }
        pins(gc, card, y, alpha);
    }

    // The same as a list

    private void list(GraphicsContext gc, double w, double h, double top) {
        int columns = columns(w);
        int lines = (int) Math.ceil((double) sorted.size() / columns);
        double wide = (w - (columns - 1) * GAP) / columns;
        long most = Math.max(1, sorted.stream().mapToLong(Table::bytes).max().orElse(1));
        for (int i = 0; i < sorted.size(); i++) {
            double y = top - 8 + i % lines * ROW;
            if (y > h || y + ROW < 0) {
                continue;
            }
            Table table = sorted.get(i);
            double x = i / lines * (wide + GAP);
            double middle = y + ROW / 2;
            boolean hot = hands != null && hit(x, y, wide, ROW, () -> hands.table(table));
            if (hot) {
                gc.setFill(PICKED);
                gc.fillRect(x, y + 1, wide, ROW - 2);
            }
            Color ink = ink(table);
            FineSigns.dot(gc, x + 5, middle, ink != null ? ink : edge(table), 2.6);
            writeTo(gc, table.bytes() > 0 ? Figures.bytes(table.bytes()) : "", x + wide - 4, middle, MapSigns.DIM, FineSigns.SAID);
            double bar = x + wide - 130;
            gc.setFill(Color.rgb(255, 255, 255, 0.05));
            gc.fillRect(bar, middle - 3, 56, 6);
            gc.setFill(MapSigns.faded(edge(table), 0.8));
            gc.fillRect(bar, middle - 3, table.bytes() <= 0 ? 0 : Math.max(2, 56.0 * table.bytes() / most), 6);
            double many = writeTo(gc, rows(table), bar - 14, middle, MUTED, FineSigns.SAID);
            write(gc, fit(table.called(), FineSigns.LINE, bar - 14 - many - 12 - x - 16), x + 16, middle, hot ? Color.WHITE : TEXT, FineSigns.LINE);
        }
    }

    /** What stands for each table, so that a preview can point at it. */
    Map<String, double[]> places() {
        Map<String, double[]> all = new LinkedHashMap<>();
        double up = over(getWidth()) + 34 - offset();
        plan(getWidth()).cards().forEach(one -> all.put(one.table().called(), new double[]{one.x() + one.wide() / 2, up + one.y() + 12}));
        return all;
    }
}
