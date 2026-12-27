package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.sql.Scheme.Table;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DoorMap;
import com.kubo.ui.databases.sql.SchemePlan.Card;
import com.kubo.ui.databases.sql.SchemePlan.Clasp;
import com.kubo.ui.databases.sql.SchemePlan.Pin;
import com.kubo.ui.databases.sql.SchemePlan.Side;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** What the tables of an SQL database and the collections of a MongoDB have in common once they are drawn: what leads from one to another. */
public abstract class TiedMap extends DoorMap {

    /** The colours of what others lead to: a cable, the columns it comes from and the table it goes to have the same. */
    private static final List<Color> TINTS = List.of(MapSigns.AMBER, MapSigns.CYAN, FineSigns.VIOLET, MapSigns.GREEN, Color.web("#ff9ec4"),
            FineSigns.BLUE);

    private String lit = "";
    /** The one that was asked for by its name. */
    private String aim = "";

    protected TiedMap() {
        getStyleClass().add("tiles-map");
    }

    /** @param on the pointer is on it, or it was asked for */
    protected abstract void card(GraphicsContext gc, Card card, double y, double alpha, boolean on);

    /** How far under the top what is linked begins, as long as nothing is scrolled. */
    protected abstract double begins();

    protected static Color tint(int which) {
        return which < 0 ? MUTED : TINTS.get(which % TINTS.size());
    }

    protected final void linked(GraphicsContext gc, SchemePlan its, double w, double h, double up) {
        String over = its.cards().stream().filter(card -> over(card.x(), up + card.y(), card.wide(), card.tall())).map(card -> card.table().called())
                .findFirst().orElse("");
        if (!over.equals(lit)) {
            // Somebody who points at another one is done with the one that was looked for.
            aim = lit.isEmpty() || over.isEmpty() ? aim : "";
            lit = over;
        }
        String on = aim.isEmpty() ? lit : aim;
        for (SchemePlan.Cable cable : its.cables()) {
            if (on.isEmpty() || !of(cable, on)) {
                cable(gc, cable, up, on.isEmpty() ? 0.62 : 0.14, 1.2);
            }
        }
        for (SchemePlan.Cable cable : its.cables()) {
            if (!on.isEmpty() && of(cable, on)) {
                cable(gc, cable, up, 1, 2);
            }
        }
        for (Card card : its.cards()) {
            double y = up + card.y();
            if (y < h && y + card.tall() > 0) {
                String name = card.table().called();
                boolean near = on.isEmpty() || name.equals(on) || its.ties().getOrDefault(on, java.util.Set.of()).contains(name);
                card(gc, card, y, near ? 1 : 0.3, name.equals(on));
            }
        }
        if (its.alone() > 0) {
            heading(gc, t("without a link"), QUIET, "", 0, w, up + its.alone() - 16);
        }
    }

    private static boolean of(SchemePlan.Cable cable, String name) {
        return cable.from().called().equals(name) || cable.to().called().equals(name);
    }

    private static void cable(GraphicsContext gc, SchemePlan.Cable cable, double up, double strong, double wide) {
        Color colour = MapSigns.faded(tint(cable.tint()), strong);
        double[] points = cable.points().clone();
        for (int i = 1; i < points.length; i += 2) {
            points[i] += up;
        }
        int end = points.length - 2;
        double x = points[end];
        double y = points[end + 1];
        double dx = Math.signum(x - points[end - 2]);
        double dy = dx != 0 ? 0 : Math.signum(y - points[end - 1]);
        points[end] -= dx * 5;
        points[end + 1] -= dy * 5;
        if (points.length == 4) {
            gc.setStroke(colour);
            gc.setLineWidth(wide);
            gc.strokeLine(points[0], points[1], points[2], points[3]);
        } else {
            FineSigns.cable(gc, Strand.bent(6, points), colour, wide);
        }
        FineSigns.dot(gc, points[0], points[1], colour, 2.4);
        gc.setFill(colour);
        gc.fillPolygon(new double[]{x, x - dx * 7 - dy * 3.8, x - dx * 7 + dy * 3.8},
                new double[]{y, y - dy * 7 - dx * 3.8, y - dy * 7 + dx * 3.8}, 3);
    }

    /** The mark of one that others lead to, in its colour. */
    protected final void mark(GraphicsContext gc, Card card, double y, double alpha) {
        if (card.tint() >= 0) {
            gc.setFill(MapSigns.faded(tint(card.tint()), alpha));
            gc.fillRect(card.x(), y + (card.head() < SchemePlan.HEAD ? card.head() / 2 : 13) - 7, 3, 14);
        }
    }

    /** Whether what leads elsewhere stands on the line of its name. */
    protected static boolean beside(Card card) {
        return card.pins().stream().anyMatch(one -> one.line() < 0);
    }

    /** What leads elsewhere, each in the colour of where it leads. */
    protected final void pins(GraphicsContext gc, Card card, double y, double alpha) {
        double down = y - card.y();
        double x = card.x();
        double right = x + card.wide();
        for (Pin pin : card.pins()) {
            double at = card.line(pin.line()) + down;
            boolean own = pin.tint() < 0;
            Color colour = MapSigns.faded(own ? MUTED : tint(pin.tint()), 0.95 * alpha);
            if (pin.side() == Side.RIGHT) {
                writeTo(gc, pin.words(), right - 10, at, colour, FineSigns.SMALLEST);
                continue;
            }
            double wrote = write(gc, pin.words(), x + 10, at, pin.to() != null || own ? MapSigns.faded(MapSigns.DIM, 0.85 * alpha) : colour,
                    FineSigns.SMALLEST);
            if (own) {
                // It leads to another one of the same.
                gc.setStroke(MapSigns.faded(MUTED, alpha));
                gc.setLineWidth(1.1);
                gc.strokeArc(right - 20, at - 4, 9, 9, -40, 270, javafx.scene.shape.ArcType.OPEN);
            } else if (pin.to() != null) {
                // No cable goes there: it would have to cross another.
                double from = x + 10 + (pin.words().isEmpty() ? 0 : wrote + 8);
                String name = fitted(pin.to().called(), right - 8 - from - 13);
                double wide = 13 + width(name, FineSigns.SMALLEST);
                boolean hot = hit(from - 3, at - 8, wide + 6, 16, () -> go(pin.to()));
                gc.setStroke(colour);
                gc.setLineWidth(1.1);
                gc.strokeLine(from, at, from + 8, at);
                gc.setFill(colour);
                gc.fillPolygon(new double[]{from + 9, from + 4, from + 4}, new double[]{at, at - 3, at + 3}, 3);
                write(gc, name, from + 13, at, hot ? Color.WHITE : colour, FineSigns.SMALLEST);
                if (hot) {
                    line(gc, from + 13, at + 7, from + wide, at + 7, colour);
                }
            }
        }
        for (Clasp clasp : card.clasps()) {
            if (clasp.last() > clasp.first()) {
                double edge = clasp.side() == Side.RIGHT ? right - 5.5 : x + 5.5;
                double top = card.line(clasp.first()) + down - 5;
                double end = card.line(clasp.last()) + down + 5;
                double way = clasp.side() == Side.RIGHT ? -2.5 : 2.5;
                gc.setStroke(MapSigns.faded(tint(clasp.tint()), 0.8 * alpha));
                gc.setLineWidth(1.1);
                gc.strokePolyline(new double[]{edge + way, edge, edge, edge + way}, new double[]{top, top, end, end}, 4);
            }
        }
    }

    private static String fitted(String name, double room) {
        return com.kubo.ui.Flow.fit(name, FineSigns.SMALLEST, room);
    }

    /** Where a name that is written leads: it is brought in sight and lit until somebody points at another one. */
    private void go(Table table) {
        SchemePlan plan = plan();
        Card card = plan == null ? null : plan.card(table);
        if (card != null) {
            reveal(begins() + card.y() - 30, begins() + card.y() + card.tall() + 30);
            Platform.runLater(() -> {
                aim = table.called();
                paint();
            });
        }
    }

    /** Only for the previews: as if somebody pointed at this one. */
    public final void lookForPreview(String name) {
        aim = name;
        paint();
    }

    protected abstract SchemePlan plan();
}
