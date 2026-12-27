package com.kubo.ui.gemmie;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * The chapters of a book where what they tell belongs. Those of the library: on this computer, on the line, inside a server, on the other
 * servers. Those of the news: one version after the other. The chapter that is read opens on its headings.
 */
final class BookMap extends ClickMap {

    enum Part { COMPUTER, LINE, SERVER, OTHERS, LAST, VERSION }

    /** @param block where it stands in its chapter */
    record Head(int block, String words) {
    }

    /** @param note what stands at its end, such as a date; @param here whether it is the version that runs */
    record Row(String name, String note, Glyph.Kind sign, Part part, List<Head> heads, boolean here) {
    }

    /** Where a row is, and how tall it is with its headings. */
    private record Place(double top, double tall) {
    }

    private static final double TRUNK = 24;
    private static final double SIGN = 48;
    private static final double NAME = 84;
    private static final double COMPUTER = 56;
    private static final double ROW = 26;
    private static final double VERSION = 32;
    private static final double HEAD = 17;
    private static final Font WORDS = FineSigns.PLAIN;

    private List<Row> rows = List.of();
    private String computer = "";
    /** A version that can be had and is not here yet, or empty. */
    private String offered = "";
    private Runnable onOffered = () -> { };
    private int open = -1;
    private int at = -1;
    private BiConsumer<Integer, Integer> onPick = (chapter, block) -> { };

    BookMap() {
        super(false);
    }

    /** @param onPick told which chapter is wanted and which block of it, below 0 for its beginning */
    void setOnPick(BiConsumer<Integer, Integer> onPick) {
        this.onPick = onPick;
    }

    void show(List<Row> rows, String computer) {
        this.rows = List.copyOf(rows);
        this.computer = computer;
        paint();
    }

    void offer(String version, Runnable act) {
        offered = version == null ? "" : version;
        onOffered = act;
        paint();
    }

    void open(int chapter) {
        open = chapter;
        at = -1;
        follow();
        requestLayout();
        paint();
    }

    /** The heading that is read now, by its block; below 0 for none. */
    void at(int block) {
        if (at != block) {
            at = block;
            paint();
        }
    }

    private boolean library() {
        return !rows.isEmpty() && rows.get(0).part() != Part.VERSION;
    }

    private static List<String> lines(Head head, double w) {
        return wrapped(head.words(), FineSigns.SAID, w - NAME - 14, 3);
    }

    private double tall(int index, double w) {
        Row row = rows.get(index);
        double its = row.part() == Part.VERSION ? VERSION : ROW;
        if (index == open && !row.heads().isEmpty()) {
            its += 8;
            for (Head head : row.heads()) {
                its += lines(head, w).size() * HEAD;
            }
        }
        return its;
    }

    /** The rows from the top down, then the top and the bottom of the server, then where all of it ends. */
    private List<Place> plan(double w) {
        List<Place> all = new ArrayList<>();
        double y = library() ? COMPUTER : offered.isEmpty() ? 4 : 4 + VERSION;
        double wall = 0;
        double floor = 0;
        Part before = null;
        for (int i = 0; i < rows.size(); i++) {
            Part part = rows.get(i).part();
            if (part != before && before != null) {
                if (before == Part.SERVER) {
                    floor = y + 6;
                    y = floor + 14;
                } else {
                    y += part == Part.LINE ? 4 : 14;
                }
                if (part == Part.SERVER) {
                    wall = y;
                    y = wall + 14;
                }
            }
            before = part;
            double tall = tall(i, w);
            all.add(new Place(y, tall));
            y += tall;
        }
        all.add(new Place(wall, floor - wall));
        all.add(new Place(y + 6, 0));
        return all;
    }

    @Override
    protected double content(double width) {
        List<Place> plan = plan(width);
        return plan.get(plan.size() - 1).top();
    }

    @Override
    protected double[] picked() {
        if (open < 0 || open >= rows.size()) {
            return null;
        }
        Place its = plan(getWidth()).get(open);
        return new double[]{open == 0 ? 0 : its.top(), its.top() + its.tall()};
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        List<Place> plan = plan(w);
        gc.save();
        gc.translate(0, -Math.round(offset()));
        if (library()) {
            library(gc, w, plan);
        } else {
            versions(gc, w, plan);
        }
        gc.restore();
    }

    private void library(GraphicsContext gc, double w, List<Place> plan) {
        MapSigns.laptop(gc, TRUNK, 22, 44, true, false);
        write(gc, t("this computer"), 58, 14, TEXT, FineSigns.HEAD);
        write(gc, computer, 58, 32, MUTED, FineSigns.SAID);
        Place server = plan.get(rows.size());
        double from = 40;
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            double y = plan.get(i).top() + ROW / 2;
            if (row.part() == Part.SERVER && (i == 0 || rows.get(i - 1).part() != Part.SERVER)) {
                FineSigns.box(gc, 2, server.top(), w - 4, server.tall(), MapSigns.CYAN, 0.025, FineSigns.WALL, 1);
                MapSigns.onEdge(gc, t("a server"), 48, server.top(), MapSigns.CYAN, FineSigns.HEAD);
                line(gc, TRUNK, from, TRUNK, server.top() - 5, MapSigns.faded(MapSigns.MAGENTA, 0.7));
                FineSigns.dot(gc, TRUNK + 0.5, server.top() + 0.5, MapSigns.CYAN, 3);
                from = server.top() + 4;
            }
            Color colour = colour(row.part());
            switch (row.part()) {
                case LAST -> {
                    if (rows.get(i - 1).part() != Part.LAST) {
                        line(gc, 2, plan.get(i).top() - 7, w - 2, plan.get(i).top() - 7, FineSigns.HAIR);
                    }
                }
                case OTHERS -> {
                    gc.setStroke(MapSigns.faded(MapSigns.CYAN, 0.5));
                    gc.setLineDashes(3, 3);
                    gc.strokeLine(TRUNK + 0.5, server.top() + server.tall(), TRUNK + 0.5, y - 6);
                    gc.setLineDashes();
                    FineSigns.hook(gc, TRUNK, y - 12, y, SIGN - 2, MapSigns.faded(MapSigns.CYAN, 0.5), 1.2);
                }
                default -> {
                    FineSigns.hook(gc, TRUNK, from, y, SIGN - 2, MapSigns.faded(colour, row.part() == Part.SERVER ? 0.4 : 0.7), 1.2);
                    from = y - 8;
                }
            }
            row(gc, row, i, plan.get(i), w, colour);
            FineSigns.sign(gc, SIGN, y, 24, 20, row.sign(), i == open ? colour : MapSigns.faded(colour, 0.85), i == open);
        }
    }

    private static Color colour(Part part) {
        return switch (part) {
            case COMPUTER -> FineSigns.VIOLET;
            case LINE -> MapSigns.MAGENTA;
            case SERVER, OTHERS -> MapSigns.CYAN;
            case LAST -> MapSigns.AMBER;
            case VERSION -> MapSigns.GREEN;
        };
    }

    private void versions(GraphicsContext gc, double w, List<Place> plan) {
        double last = plan.get(rows.size() - 1).top() + VERSION / 2;
        line(gc, TRUNK, plan.get(0).top() + VERSION / 2, TRUNK, last, FineSigns.WALL);
        if (!offered.isEmpty()) {
            double y = 4 + VERSION / 2;
            gc.setStroke(MapSigns.AMBER);
            gc.setLineDashes(3, 3);
            gc.strokeLine(TRUNK + 0.5, y + 6, TRUNK + 0.5, y + VERSION);
            gc.setLineDashes();
            FineSigns.ring(gc, TRUNK + 0.5, y, 5, MapSigns.AMBER);
            boolean hot = hit(8, 4, w - 16, VERSION, onOffered);
            write(gc, offered, SIGN, y, hot ? Color.WHITE : MapSigns.AMBER, FineSigns.HEAD);
            writeTo(gc, t("update"), w - 10, y, hot ? Color.WHITE : MapSigns.AMBER, FineSigns.SAID);
        }
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            double y = plan.get(i).top() + VERSION / 2;
            row(gc, row, i, plan.get(i), w, MapSigns.GREEN);
            gc.setFill(WELL);
            gc.fillOval(TRUNK - 6, y - 6, 13, 13);
            if (row.here()) {
                FineSigns.dot(gc, TRUNK + 0.5, y, MapSigns.GREEN, 4.5);
            } else {
                gc.setStroke(i == open ? Color.WHITE : FineSigns.WALL.brighter());
                gc.setLineWidth(1.3);
                gc.strokeOval(TRUNK - 4, y - 4.5, 9, 9);
            }
        }
    }

    private void row(GraphicsContext gc, Row row, int index, Place place, double w, Color colour) {
        boolean version = row.part() == Part.VERSION;
        double tall = version ? VERSION : ROW;
        double y = place.top() + tall / 2;
        double x = version ? SIGN : NAME;
        boolean lit = index == open;
        boolean hot = hit(SIGN - 6, place.top(), w - SIGN - 2, tall, () -> onPick.accept(index, -1), null);
        if (lit || hot) {
            gc.setFill(lit ? PICKED : HOVER);
            gc.fillRoundRect(SIGN - 6, place.top() + 1, w - SIGN, tall - 2, 6, 6);
        }
        double wide = write(gc, row.name(), x, y, lit || hot ? Color.WHITE : MapSigns.DIM, version || lit ? FineSigns.HEAD : WORDS);
        if (row.here()) {
            write(gc, Words.context("version", "installed"), x + wide + 12, y, MapSigns.GREEN, FineSigns.SAID);
        }
        writeTo(gc, row.note(), w - 10, y, MUTED, FineSigns.SAID);
        if (!lit || row.heads().isEmpty()) {
            return;
        }
        double top = place.top() + tall + 4;
        double rail = x + 1;
        line(gc, rail, top, rail, place.top() + place.tall() - 5, FineSigns.UNDER);
        for (Head head : row.heads()) {
            List<String> lines = lines(head, w);
            double its = lines.size() * HEAD;
            boolean over = hit(rail, top, w - rail - 4, its, () -> onPick.accept(index, head.block()), null);
            boolean now = head.block() == at;
            if (now) {
                gc.setFill(colour);
                gc.fillRect(rail, top + 2, 2, its - 4);
            }
            double line = top + HEAD / 2;
            for (String words : lines) {
                write(gc, words, rail + 12, line, over || now ? Color.WHITE : MUTED, FineSigns.SAID);
                line += HEAD;
            }
            top += its;
        }
    }
}
