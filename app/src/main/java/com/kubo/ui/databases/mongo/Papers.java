package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.Shape;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.paint.Color;

/**
 * Documents as they are: each with its fields, two beside one another where they are short, and what is inside of others folded until it
 * is clicked.
 */
final class Papers extends ClickMap {

    interface Hands {
        void pick(int which);

        /** One of its values leads to another document. */
        void follow(Shape.Link link, Object value);

        /** The end of what was read is near. */
        void more();
    }

    /** @param of what one of them is of: a document, a list, or nothing for a value */
    private record Cell(String path, String name, Object value, int deep, boolean opens, Shape.Link link) {
    }

    private record Line(Cell left, Cell right, String more) {
    }

    private record Block(int which, double top, double tall, List<Line> lines, double names) {
    }

    private static final double ROW = 19;
    private static final double HEAD = 25;
    private static final double GAP = 11;
    private static final double SIDE = 13;
    private static final int MOST = 9;

    private List<Map<String, Object>> documents = List.of();
    private List<Shape.Link> links = List.of();
    private List<Block> blocks = List.of();
    private double planned = -1;
    private int picked = -1;
    private boolean more;
    private boolean asked;
    private final Set<String> open = new HashSet<>();
    private final Set<Integer> whole = new HashSet<>();
    private final Set<String> seen = new HashSet<>();
    private Hands hands;

    Papers() {
        super(true);
        setFocusTraversable(true);
        addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> requestFocus());
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        setOnBlank(() -> {
            if (picked >= 0 && hands != null) {
                hands.pick(-1);
            }
        });
    }

    void setHands(Hands hands) {
        this.hands = hands;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    /** @param fresh what was folded out and how far it was scrolled do not count any more */
    void show(List<Map<String, Object>> documents, List<Shape.Link> links, boolean more, boolean fresh) {
        this.documents = documents;
        this.links = links;
        this.more = more;
        asked = false;
        planned = -1;
        if (fresh) {
            open.clear();
            whole.clear();
            seen.clear();
            picked = -1;
            scrollTo(0);
        }
        picked = picked >= documents.size() ? -1 : picked;
        paint();
    }

    void pick(int which) {
        boolean other = which != picked;
        picked = which;
        if (other && which >= 0 && getWidth() > 0) {
            Worn.as(this, () -> plan(getWidth()));
            Block its = blocks.get(which);
            reveal(its.top(), Math.min(its.top() + its.tall(), its.top() + getHeight() - 20));
        }
        paint();
    }

    private void key(KeyEvent event) {
        int to = event.getCode() == KeyCode.DOWN ? picked + 1 : event.getCode() == KeyCode.UP ? picked - 1 : -2;
        if (to >= 0 && to < documents.size() && hands != null) {
            hands.pick(to);
            event.consume();
        }
    }

    // Where each stands

    @Override
    protected void forget() {
        planned = -1;
    }

    private void plan(double w) {
        if (planned == w) {
            return;
        }
        planned = w;
        List<Block> all = new ArrayList<>();
        double y = 2;
        for (int i = 0; i < documents.size(); i++) {
            List<Cell> cells = new ArrayList<>();
            Map<String, Object> bare = new LinkedHashMap<>(documents.get(i));
            bare.remove("_id");
            cells(i, "", bare, 0, cells);
            double names = Math.min(150, cells.stream().filter(one -> one.deep() == 0).mapToDouble(one -> width(one.name(), FineSigns.LINE)).max()
                    .orElse(0)) + 22;
            double half = (w - 2 * SIDE - 16) / 2;
            List<Line> lines = new ArrayList<>();
            Cell waits = null;
            for (Cell one : cells) {
                boolean small = one.deep() == 0 && !one.opens() && half > 250 && names + width(shown(one), FineSigns.LINE) + 12 < half;
                if (small && waits != null) {
                    lines.set(lines.size() - 1, new Line(waits, one, ""));
                    waits = null;
                } else {
                    lines.add(new Line(one, null, ""));
                    waits = small ? one : null;
                }
            }
            if (lines.size() > MOST + 1 && !whole.contains(i) && open.stream().noneMatch(prefix(i)::equals) && !opened(i)) {
                int left = lines.subList(MOST, lines.size()).stream().mapToInt(one -> one.right() == null ? 1 : 2).sum();
                lines = new ArrayList<>(lines.subList(0, MOST));
                lines.add(new Line(null, null, t("{0} more fields", left)));
            } else if (whole.contains(i)) {
                lines.add(new Line(null, null, t("less")));
            }
            double tall = HEAD + lines.size() * ROW + 9;
            all.add(new Block(i, y, tall, lines, names));
            y += tall + GAP;
        }
        blocks = all;
    }

    private static String prefix(int which) {
        return which + ":";
    }

    private boolean opened(int which) {
        return open.stream().anyMatch(one -> one.startsWith(prefix(which)));
    }

    private void cells(int which, String path, Map<String, Object> its, int deep, List<Cell> to) {
        its.forEach((name, value) -> cell(which, path.isEmpty() ? name : path + "." + name, name, value, deep, to));
    }

    private void cell(int which, String path, String name, Object value, int deep, List<Cell> to) {
        boolean opens = value instanceof Map<?, ?> map && !map.isEmpty() || value instanceof List<?> list && !list.isEmpty() && (list.size() > 12
                || list.stream().anyMatch(one -> one instanceof Map<?, ?> || one instanceof List<?>)
                || width(MongoWords.said(value), FineSigns.LINE) > 420);
        String plain = path.replaceAll("\\.\\d+(?=\\.|$)", "");
        Shape.Link link = opens ? null : links.stream().filter(one -> one.path().equals(plain)).findFirst().orElse(null);
        to.add(new Cell(path, name, value, deep, opens, link));
        if (opens && open.contains(prefix(which) + path) && to.size() < 2_000) {
            if (value instanceof List<?> list) {
                for (int i = 0; i < Math.min(200, list.size()); i++) {
                    cell(which, path + "." + i, String.valueOf(i), list.get(i), deep + 1, to);
                }
            } else {
                cells(which, path, Bson.map(value), deep + 1, to);
            }
        }
    }

    private static String shown(Cell one) {
        return Db.secret(one.name()) && one.value() instanceof String its && !its.isEmpty() ? "\u2022\u2022\u2022\u2022\u2022\u2022"
                : MongoWords.said(one.value()).replaceAll("\\s*\\R\\s*", " ");
    }

    @Override
    protected double content(double width) {
        plan(width);
        return blocks.isEmpty() ? 0 : blocks.get(blocks.size() - 1).top() + blocks.get(blocks.size() - 1).tall() + 10;
    }

    // Drawn

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        plan(w);
        double up = -Math.round(offset());
        for (Block one : blocks) {
            double y = up + one.top();
            if (y > h) {
                break;
            }
            if (y + one.tall() > 0) {
                block(gc, one, w, h, y);
            }
        }
        if (more && !asked && hands != null && !blocks.isEmpty() && up + blocks.get(blocks.size() - 1).top() < h * 2) {
            asked = true;
            javafx.application.Platform.runLater(() -> hands.more());
        }
    }

    private void block(Brush gc, Block its, double w, double h, double y) {
        boolean on = its.which() == picked;
        boolean hot = hands != null && hit(0, y, w, its.tall(), () -> hands.pick(its.which()));
        gc.setFill(Flow.WELL);
        gc.fillRect(0, y, w, its.tall());
        gc.setFill(MapSigns.faded(MapSigns.GREEN, on ? 0.09 : hot ? 0.035 : 0.012));
        gc.fillRect(0, y, w, its.tall());
        gc.setStroke(MapSigns.faded(on ? MapSigns.GREEN : Color.web("#5a5d78"), on ? 0.9 : hot ? 0.75 : 0.4));
        gc.setLineWidth(1);
        gc.strokeRect(0.5, y + 0.5, w - 1, its.tall() - 1);
        // The corner of a sheet of paper.
        gc.setFill(Color.web("#0b0b12"));
        gc.fillPolygon(new double[]{w - 11, w + 1, w + 1}, new double[]{y - 1, y - 1, y + 11}, 3);
        gc.strokePolyline(new double[]{w - 11.5, w - 11.5, w - 0.5}, new double[]{y + 0.5, y + 11.5, y + 11.5}, 3);
        gc.strokeLine(w - 11.5, y + 0.5, w - 0.5, y + 11.5);
        Object id = documents.get(its.which()).get("_id");
        double right = w - 24;
        if (id instanceof Id made) {
            right -= writeTo(gc, MongoWords.said(made.at()), right, y + 14, QUIET, FineSigns.SMALLEST) + 14;
        }
        write(gc, cut(documents.get(its.which()).containsKey("_id") ? MongoWords.said(id) : String.valueOf(its.which() + 1), FineSigns.TIGHT,
                right - SIDE),
                SIDE, y + 14, on ? Color.WHITE : MongoWords.NAME, FineSigns.TIGHT);
        double at = Math.round(y + HEAD + ROW / 2);
        double half = (w - 2 * SIDE - 16) / 2;
        for (Line line : its.lines()) {
            if (at > -ROW && at < h + ROW) {
                if (!line.more().isEmpty()) {
                    boolean less = whole.contains(its.which());
                    double wide = width(line.more(), FineSigns.SAID);
                    boolean over = hit(SIDE - 4, at - 9, wide + 8, 19, () -> {
                        if (less) {
                            whole.remove(its.which());
                        } else {
                            whole.add(its.which());
                        }
                        planned = -1;
                        paint();
                    });
                    write(gc, line.more(), SIDE, at, over ? Color.WHITE : MUTED, FineSigns.SAID);
                    line(gc, SIDE, at + 8, SIDE + wide, at + 8, FineSigns.UNDER);
                } else {
                    cell(gc, its, line.left(), SIDE, line.right() == null ? w - 2 * SIDE : half, at);
                    if (line.right() != null) {
                        cell(gc, its, line.right(), SIDE + half + 16, half, at);
                    }
                }
            }
            at += ROW;
        }
    }

    private void cell(Brush gc, Block its, Cell one, double x, double wide, double y) {
        double left = x + one.deep() * 16;
        double names = one.deep() == 0 ? its.names() : 0;
        if (one.deep() > 0) {
            line(gc, left - 9, y - ROW / 2, left - 9, y + ROW / 2, FineSigns.HAIR);
        }
        String key = prefix(its.which()) + one.path();
        double from = left;
        double name = left + 12;
        boolean hot = false;
        if (one.opens()) {
            boolean on = open.contains(key);
            hot = hit(left - 2, y - 9, wide - (left - x), ROW - 1, () -> {
                if (!open.remove(key)) {
                    open.add(key);
                }
                planned = -1;
                paint();
            });
            gc.setStroke(on || hot ? Color.WHITE : MongoWords.ink(one.value()));
            gc.setLineWidth(1.3);
            gc.strokePolyline(on ? new double[]{from + 0.5, from + 4, from + 7.5} : new double[]{from + 2, from + 5.5, from + 2},
                    on ? new double[]{y - 2, y + 2, y - 2} : new double[]{y - 3.5, y, y + 3.5}, 3);
        }
        double most = names > 0 ? names - 20 : 190;
        double end = name + write(gc, cut(one.name(), FineSigns.LINE, most), name, y, hot ? Color.WHITE : MUTED, FineSigns.LINE);
        double value = Math.round(names > 0 ? x + names : end + 12);
        double room = x + wide - value;
        if (one.opens()) {
            int many = one.value() instanceof List<?> list ? list.size() : Bson.map(one.value()).size();
            value += write(gc, one.value() instanceof List<?> ? "[" + many + "]" : "{" + many + "}", value, y, MongoWords.ink(one.value()),
                    FineSigns.STRONG) + 9;
            if (!open.contains(key)) {
                write(gc, cut(MongoWords.said(one.value()), FineSigns.SAID, x + wide - value), value, y, QUIET, FineSigns.SAID);
            }
            return;
        }
        boolean secret = Db.secret(one.name()) && one.value() instanceof String text && !text.isEmpty();
        String said = secret && seen.contains(key) ? String.valueOf(one.value()) : shown(one);
        String cut = cut(said, FineSigns.LINE, room);
        if (one.link() != null) {
            String to = "\u2192 " + one.link().to();
            double long0 = width(to, FineSigns.SAID);
            cut = cut(said, FineSigns.LINE, room - long0 - 12);
            double after = value + width(cut, FineSigns.LINE) + 10;
            boolean over = hands != null && hit(value - 3, y - 9, after + long0 - value + 6, 18, () -> hands.follow(one.link(), one.value()));
            write(gc, cut, value, y, over ? Color.WHITE : MongoWords.NAME, FineSigns.LINE);
            write(gc, to, after, y, over ? Color.WHITE : MapSigns.AMBER, FineSigns.SAID);
            line(gc, after, y + 8, after + long0, y + 8, over ? MapSigns.AMBER : FineSigns.UNDER);
        } else if (secret) {
            boolean over = hit(value - 3, y - 9, width(cut, FineSigns.LINE) + 6, 18, () -> {
                if (!seen.remove(key)) {
                    seen.add(key);
                }
                paint();
            });
            write(gc, cut, value, y, over ? Color.WHITE : MUTED, FineSigns.LINE);
        } else {
            write(gc, one.value() instanceof String its0 && its0.isEmpty() ? "\u00b7\u00b7" : cut, value, y, MongoWords.ink(one.value()),
                    FineSigns.LINE);
        }
    }

    /** Where the head of a document is, for the tests. */
    double[] place(int which) {
        plan(getWidth());
        Block its = blocks.get(which);
        return new double[]{60, its.top() - offset() + 14};
    }

    /** What is folded out, for the pictures. */
    void open(int which, String path) {
        open.add(prefix(which) + path);
        planned = -1;
        paint();
    }

    int count() {
        return documents.size();
    }
}
