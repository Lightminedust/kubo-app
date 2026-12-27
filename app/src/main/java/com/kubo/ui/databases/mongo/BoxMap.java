package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Flaw;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.Shape;
import com.kubo.databases.mongo.Shape.Field;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.sql.SchemePlan;
import com.kubo.ui.databases.sql.TiedMap;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/**
 * Who comes to the server, its databases, and the collections of the one that is open. Each shows what its documents look like: a line
 * for each field, as long as its name and what it holds, fainter when few documents have it.
 */
final class BoxMap extends TiedMap {

    interface Hands extends Doors {
        void box(Box box);

        void draft();
    }

    private enum Order { LINKED, SIZE, NAME }

    private static final double ROW = 25;
    private static final double GAP = 30;
    /** One line of what a document looks like, and how many stand under one another. */
    private static final double PITCH = 6;
    private static final int LINES = 7;
    private static final int COLUMNS = 3;
    /** Beyond that many collections, only their names. */
    private static final int MANY = 30;

    private MongoRoom room;
    private SchemePlan plan;
    private double planned = -1;
    private List<Box> sorted = List.of();
    private Order order = Order.LINKED;
    private Hands hands;

    void setHands(Hands hands) {
        this.hands = hands;
        doors(hands);
    }

    /** @param doors what is wrong with the way in */
    void show(MongoRoom room, List<Flaw> doors) {
        boolean other = this.room == null || !this.room.base().equals(room.base());
        if (this.room == null || this.room.boxes() != room.boxes() || this.room.shapes() != room.shapes() || this.room.links() != room.links()) {
            planned = -1;
        }
        this.room = room;
        int lines = room.facts() == null ? 0 : room.facts().lines();
        in(new In(room.held(), doors, lines, lines == 0 ? 0 : lines + room.facts().free(), room.base(), room.bases().stream().map(one ->
                new Base(one.name(), Math.max(0, one.bytes()), one.system())).toList()));
        if (other) {
            order = Order.LINKED;
            scrollTo(0);
        }
        sort();
        paint();
    }

    private void sort() {
        sorted = room.all().stream().sorted(order == Order.NAME ? Comparator.comparing(Box::name, String.CASE_INSENSITIVE_ORDER)
                : Comparator.comparingLong(Box::stored).reversed()).toList();
    }

    private SchemePlan plan(double w) {
        if (planned != w || plan == null) {
            planned = w;
            boolean names = room.all().size() > MANY;
            plan = SchemePlan.of(room.scheme(), w, one -> names ? 0 : Math.min(LINES, room.shape(one.name()).every().size()) * PITCH + 9);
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
        if (room.boxes() == null) {
            return;
        }
        if (room.boxes().isEmpty()) {
            write(gc, t("no collection yet"), 0, y, QUIET, FineSigns.LINE);
        } else if (order == Order.LINKED) {
            linked(gc, plan(w), w, h, y);
        } else {
            list(gc, w, h, y);
        }
    }

    private void head(GraphicsContext gc, double w, double y) {
        if (room.base().isEmpty()) {
            return;
        }
        double x = write(gc, room.base(), 0, y, MapSigns.GREEN, NAME) + 12;
        if (room.boxes() != null) {
            int many = room.boxes().size();
            x += write(gc, many == 1 ? t("1 collection") : t("{0} collections", many), x, y, MUTED, FineSigns.LINE) + 16;
            verb(gc, t("new collection"), x, y, Color.WHITE, hands == null ? null : hands::draft);
        }
        double right = w;
        for (Order one : List.of(Order.NAME, Order.SIZE, Order.LINKED)) {
            String word = switch (one) {
                case LINKED -> Words.context("sql", "links");
                case SIZE -> Words.context("mongo", "biggest");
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
                line(gc, right, y + 9, right + wide, y + 9, MapSigns.GREEN);
            }
            right -= 16;
        }
        line(gc, 0, y + 14, w, y + 14, FineSigns.HAIR);
    }

    private static Color edge(Box box) {
        return switch (box.kind()) {
            case BOX -> MapSigns.GREEN;
            case VIEW -> FineSigns.VIOLET;
            case SERIES -> MapSigns.CYAN;
        };
    }

    private Color ink(Box box) {
        List<BoxFlaw> flaws = room.flaws(box);
        return flaws.isEmpty() ? null : flaws.stream().anyMatch(BoxFlaw::grave) ? FineSigns.FAULT : MapSigns.AMBER;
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
        Box box = room.box(card.table().name());
        if (box == null) {
            return;
        }
        double x = card.x();
        double wide = card.wide();
        boolean hot = hands != null && hit(x, y, wide, card.tall(), () -> hands.box(box));
        Color edge = edge(box);
        gc.setFill(Flow.WELL);
        gc.fillRect(x, y, wide, card.tall());
        gc.setFill(MapSigns.faded(edge, (hot || on ? 0.13 : 0.045) * alpha));
        gc.fillRect(x, y, wide, card.tall());
        gc.setStroke(MapSigns.faded(edge, (hot || on ? 1 : 0.5) * alpha));
        gc.setLineWidth(hot || on ? 1.5 : 1);
        if (box.kind() == Box.Kind.VIEW) {
            gc.setLineDashes(4, 3);
        }
        gc.strokeRect(x + 0.5, y + 0.5, wide - 1, card.tall() - 1);
        gc.setLineDashes();
        Color ink = ink(box);
        double right = x + wide - 10;
        if (ink != null) {
            gc.setFill(MapSigns.faded(ink, alpha));
            gc.fillPolygon(new double[]{right - 7, right - 3, right + 1}, new double[]{y + 16, y + 8, y + 16}, 3);
            right -= 14;
        }
        Color name = MapSigns.faded(hot || on ? Color.WHITE : TEXT, alpha);
        String many = MongoWords.many(box);
        mark(gc, card, y, alpha);
        if (card.head() < SchemePlan.HEAD) {
            double its = width(box.name(), FineSigns.STRONG);
            String few = many.replaceFirst("(?<=\\d) \\p{L}+$", "");
            double left = right - x - 9 - its - 10;
            String told = beside(card) ? "" : width(many, FineSigns.SMALLEST) <= left ? many : width(few, FineSigns.SMALLEST) <= left ? few : "";
            double end = told.isEmpty() ? -10 : writeTo(gc, told, right, y + card.head() / 2, MapSigns.faded(MUTED, alpha), FineSigns.SMALLEST);
            var font = its <= right - x - 9 ? FineSigns.STRONG : FineSigns.LINE;
            write(gc, cut(box.name(), font, right - end - 10 - x - 9), x + 9, y + card.head() / 2, name, font);
            pins(gc, card, y, alpha);
            return;
        }
        var font = width(box.name(), FineSigns.STRONG) <= right - x - 9 ? FineSigns.STRONG : FineSigns.TIGHT;
        write(gc, cut(box.name(), font, right - x - 9), x + 9, y + 13, name, font);
        double end = x + 9 + write(gc, many, x + 9, y + 28, MapSigns.faded(MUTED, alpha), FineSigns.SMALLEST) + 8;
        if (box.stored() > 0) {
            writeTo(gc, Figures.bytes(box.stored()), Math.max(x + wide - 10, end), y + 28, MapSigns.faded(QUIET, alpha), FineSigns.SMALLEST);
        }
        pins(gc, card, y, alpha);
        look(gc, room.shape(box.name()), x + 10, card.under() + y - card.y() + 3, wide - 20, 0.6 * alpha);
    }

    /** What its documents look like from afar. */
    static void look(GraphicsContext gc, Shape shape, double x, double y, double wide, double alpha) {
        List<Field> all = shape.every();
        double column = Math.floor(wide / COLUMNS);
        for (int i = 0; i < Math.min(all.size(), LINES * COLUMNS); i++) {
            Field one = all.get(i);
            int deep = (int) one.path().chars().filter(its -> its == '.').count();
            double left = x + i / LINES * column + Math.min(3, deep) * 5;
            double top = Math.round(y + i % LINES * PITCH);
            double room = column - 8 - Math.min(3, deep) * 5;
            double name = Math.min(room * 0.5, 4 + one.name().length() * 1.9);
            double value = Math.min(room - name - 3, size(one));
            double strong = (0.3 + 0.7 * one.share()) * alpha;
            gc.setFill(MapSigns.faded(Color.web("#8d8fa6"), 0.55 * strong));
            gc.fillRect(left, top, name, 2.6);
            gc.setFill(MapSigns.faded(MongoWords.ink(one.kind()), 0.95 * strong));
            gc.fillRect(left + name + 3, top, Math.max(3, value), 2.6);
        }
    }

    private static double size(Field its) {
        return switch (its.kind()) {
            case "string" -> 5 + 1.6 * its.some().stream().mapToInt(one -> Math.min(30, String.valueOf(one).length())).average().orElse(4);
            case "objectId", "uuid" -> 26;
            case "date" -> 20;
            case "bool" -> 6;
            case "object", "array" -> 5;
            default -> 10;
        };
    }

    // The same as a list

    private void list(GraphicsContext gc, double w, double h, double top) {
        int columns = columns(w);
        int lines = (int) Math.ceil((double) sorted.size() / columns);
        double wide = (w - (columns - 1) * GAP) / columns;
        long most = Math.max(1, sorted.stream().mapToLong(Box::stored).max().orElse(1));
        for (int i = 0; i < sorted.size(); i++) {
            double y = top - 8 + i % lines * ROW;
            if (y > h || y + ROW < 0) {
                continue;
            }
            Box box = sorted.get(i);
            double x = i / lines * (wide + GAP);
            double middle = y + ROW / 2;
            boolean hot = hands != null && hit(x, y, wide, ROW, () -> hands.box(box));
            if (hot) {
                gc.setFill(PICKED);
                gc.fillRect(x, y + 1, wide, ROW - 2);
            }
            Color ink = ink(box);
            FineSigns.dot(gc, x + 5, middle, ink != null ? ink : edge(box), 2.6);
            writeTo(gc, box.stored() > 0 ? Figures.bytes(box.stored()) : "", x + wide - 4, middle, MapSigns.DIM, FineSigns.SAID);
            double bar = x + wide - 130;
            gc.setFill(Color.rgb(255, 255, 255, 0.05));
            gc.fillRect(bar, middle - 3, 56, 6);
            gc.setFill(MapSigns.faded(edge(box), 0.8));
            gc.fillRect(bar, middle - 3, box.stored() <= 0 ? 0 : Math.max(2, 56.0 * box.stored() / most), 6);
            double many = writeTo(gc, MongoWords.many(box), bar - 14, middle, MUTED, FineSigns.SAID);
            write(gc, cut(box.name(), FineSigns.LINE, bar - 14 - many - 12 - x - 16), x + 16, middle, hot ? Color.WHITE : TEXT, FineSigns.LINE);
        }
    }

    /** What stands for each collection, so that a test can point at it. */
    Map<String, double[]> places() {
        Map<String, double[]> all = new LinkedHashMap<>();
        double up = over(getWidth()) + 34 - offset();
        plan(getWidth()).cards().forEach(one -> all.put(one.table().name(), new double[]{one.x() + one.wide() / 2, up + one.y() + 12}));
        return all;
    }
}
