package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.ui.ClickMap;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.paint.Color;

/**
 * Rows, as they are: a table that is read, or what a query brought back. A figure stands on the right, what leads to another table is
 * a link, and what is a secret is hidden until somebody clicks it.
 */
public final class Grid extends ClickMap {

    /** @param link what it leads to, null for nothing */
    public record Head(String name, String type, Column column, Link link, boolean key) {

        public static Head of(Table table, Column one) {
            return new Head(one.name(), one.said(), one, table.link(one.name()), table.key().contains(one.name()));
        }

        boolean right() {
            return column != null && column.figure();
        }

        boolean secret() {
            return Db.secret(name);
        }
    }

    public interface Hands {
        /** One cell is picked. */
        void pick(int row, int column);

        /** What it holds is to be changed. */
        void change(int row, int column);

        void sort(Head head);

        void follow(Link link, String value);

        /** The end of what was read is near. */
        void more();
    }

    private static final double HEAD = 40;
    static final double ROW = 24;
    private static final double LEAST = 58;
    private static final double MOST = 290;
    private static final double SIDE = 9;
    private static final Color STRING = Color.web("#d5d5e2");
    private static final Color FIGURE = Color.web("#9fdcff");
    private static final Color TRUTH = Color.web("#c9a8ff");

    private List<Head> heads = List.of();
    private List<List<String>> rows = List.of();
    private double[] at = {0};
    private String sort = "";
    private boolean down;
    private boolean more;
    private boolean asked;
    private int row = -1;
    private int column;
    private boolean sortable = true;
    private final Set<Long> seen = new HashSet<>();
    private Hands hands;
    private Consumer<String> clip = words -> { };

    public Grid() {
        super(true);
        setFocusTraversable(true);
        addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> requestFocus());
        addEventHandler(KeyEvent.KEY_PRESSED, this::key);
        setOnBlank(() -> {
            if (row >= 0) {
                go(-1, column);
            }
        });
    }

    public void setHands(Hands hands, Consumer<String> clip) {
        this.hands = hands;
        this.clip = clip;
    }

    /** @param fresh what was picked and how far it was scrolled do not count any more */
    public void show(List<Head> heads, List<List<String>> rows, String sort, boolean down, boolean more, boolean fresh) {
        boolean other = !heads.equals(this.heads);
        this.heads = heads;
        this.rows = rows;
        this.sort = sort;
        this.down = down;
        this.more = more;
        asked = false;
        if (fresh) {
            row = -1;
            seen.clear();
            scrollTo(0);
        }
        if (other) {
            column = 0;
            slideTo(0);
        }
        if (row >= rows.size()) {
            row = -1;
        }
        Worn.as(this, this::measure);
        paint();
    }

    /** What a query brought is in the order it was asked in. */
    public void still() {
        sortable = false;
    }

    /** Nothing is picked any more. */
    public void leave() {
        row = -1;
        paint();
    }

    public int row() {
        return row;
    }

    int column() {
        return column;
    }

    Head head(int column) {
        return heads.get(column);
    }

    @Override
    protected void forget() {
        Worn.as(this, this::measure);
    }

    private void measure() {
        at = new double[heads.size() + 1];
        for (int i = 0; i < heads.size(); i++) {
            Head head = heads.get(i);
            double wide = Math.max(width(head.name(), FineSigns.STRONG) + (head.key() ? 30 : 16), width(head.type(), FineSigns.SMALLEST));
            for (int r = 0; r < Math.min(120, rows.size()); r++) {
                String value = rows.get(r).get(i);
                wide = Math.max(wide, value == null ? 26 : head.secret() ? 60 : width(shown(value), FineSigns.LINE));
            }
            at[i + 1] = at[i] + Math.max(LEAST, Math.min(MOST, Math.ceil(wide) + 2 * SIDE + 2));
        }
    }

    /** On one line, whatever it holds. */
    private static String shown(String value) {
        String its = value.length() > 90 ? value.substring(0, 90) : value;
        return its.replace("\r", "").replace("\n", " \u21b5 ").replace("\t", "  ");
    }

    /** The first column stays in sight when it is what tells the rows from each other. */
    private double held() {
        return heads.size() > 2 && heads.get(0).key() && slide() > 0 ? at[1] : 0;
    }

    @Override
    protected double beyond() {
        return 8;
    }

    @Override
    protected double head() {
        return HEAD;
    }

    @Override
    protected double content(double width) {
        return HEAD + rows.size() * ROW + (more ? ROW : 0) + (across(width) > width + 1 ? 10 : 4);
    }

    @Override
    protected double across(double width) {
        return at[at.length - 1];
    }

    @Override
    protected double[] picked() {
        return row < 0 ? null : new double[]{HEAD + row * ROW, HEAD + (row + 1) * ROW + 12};
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (heads.isEmpty()) {
            return;
        }
        double held = held();
        gc.save();
        gc.beginPath();
        gc.rect(0, 0, w, h);
        gc.clip();
        clipUnderHead(gc, w, h);
        int first = Math.max(0, (int) (offset() / ROW));
        int last = Math.min(rows.size(), (int) ((offset() + h - HEAD) / ROW) + 1);
        for (int r = first; r < last; r++) {
            double y = Math.round(HEAD + r * ROW - offset());
            int its = r;
            if (r == row) {
                gc.setFill(PICKED);
                gc.fillRect(0, y, w, ROW);
            }
            line(gc, 0, y + ROW - 1, Math.min(w, across(w)), y + ROW - 1, FineSigns.HAIR);
            for (int c = 0; c < heads.size(); c++) {
                double x = c == 0 && held > 0 ? 0 : at[c] - slide();
                if (x + at[c + 1] - at[c] < held || x > w || c == 0 && held > 0) {
                    continue;
                }
                cell(gc, its, c, x, y, Math.max(0, held));
            }
            if (held > 0) {
                gc.setFill(com.kubo.ui.Flow.WELL);
                gc.fillRect(0, y, held, ROW - 1);
                if (r == row) {
                    gc.setFill(PICKED);
                    gc.fillRect(0, y, held, ROW - 1);
                }
                cell(gc, its, 0, 0, y, 0);
            }
        }
        if (rows.isEmpty()) {
            write(gc, t("no row"), SIDE, HEAD + 18, QUIET, FineSigns.LINE);
        } else if (more) {
            write(gc, t("reading"), SIDE, HEAD + rows.size() * ROW - offset() + ROW / 2, QUIET, FineSigns.LINE);
        }
        gc.restore();
        for (int c = 0; c < heads.size(); c++) {
            if (!(c == 0 && held > 0)) {
                title(gc, heads.get(c), at[c] - slide(), at[c + 1] - at[c], held, w);
            }
        }
        if (held > 0) {
            gc.setFill(com.kubo.ui.Flow.WELL);
            gc.fillRect(0, 0, held, HEAD);
            title(gc, heads.get(0), 0, at[1], 0, w);
            line(gc, held - 1, 0, held - 1, h, FineSigns.UNDER);
        }
        line(gc, 0, HEAD - 2, w, HEAD - 2, FineSigns.UNDER);
        gc.restore();
        if (more && !asked && last >= rows.size() - 40 && hands != null) {
            asked = true;
            hands.more();
        }
    }

    private void title(Brush gc, Head head, double x, double wide, double held, double w) {
        if (x + wide < held || x > w) {
            return;
        }
        double from = Math.max(x, held);
        boolean hot = sortable && hands != null && hit(from, 0, x + wide - from, HEAD - 3, () -> hands.sort(head));
        boolean on = sort.equals(head.name());
        gc.save();
        gc.beginPath();
        gc.rect(from, 0, x + wide - from, HEAD);
        gc.clip();
        double left = x + SIDE;
        double name = width(head.name(), FineSigns.STRONG);
        double start = head.right() ? x + wide - SIDE - name - (on ? 12 : 0) : left;
        if (head.key()) {
            key(gc, head.right() ? start - 13 : left, 12);
            start += head.right() ? 0 : 14;
        }
        write(gc, head.name(), start, 12, on ? Color.WHITE : hot ? Color.WHITE : TEXT, FineSigns.STRONG);
        if (on) {
            double tip = start + name + 7;
            gc.setFill(FineSigns.VIOLET);
            gc.fillPolygon(new double[]{tip - 3.5, tip, tip + 3.5}, down ? new double[]{10, 15, 10} : new double[]{14, 9, 14}, 3);
        }
        Color ink = head.link() != null ? MapSigns.AMBER : QUIET;
        String type = head.link() != null ? "\u2192 " + head.link().table() : head.type();
        double kind = width(type, FineSigns.SMALLEST);
        write(gc, type, head.right() && kind < wide - 2 * SIDE ? x + wide - SIDE - kind : left, 28, ink, FineSigns.SMALLEST);
        gc.restore();
    }

    /** What tells one row from the others. */
    static void key(Brush gc, double x, double y) {
        gc.setStroke(MapSigns.AMBER);
        gc.setLineWidth(1.2);
        gc.strokeOval(x, y - 2.5, 5, 5);
        gc.strokeLine(x + 5, y, x + 10, y);
        gc.strokeLine(x + 9.5, y, x + 9.5, y + 2.5);
    }

    private void cell(Brush gc, int r, int c, double x, double y, double held) {
        Head head = heads.get(c);
        String value = rows.get(r).get(c);
        double wide = at[c + 1] - at[c];
        double from = Math.max(x, held);
        double middle = y + ROW / 2;
        boolean hidden = head.secret() && value != null && !value.isEmpty() && !seen.contains((long) r << 16 | c);
        boolean hot = middle > HEAD && hands != null && hit(from, y, x + wide - from, ROW - 1, () -> {
            if (hidden && r == row && c == column) {
                seen.add((long) r << 16 | c);
            }
            go(r, c);
        }, () -> hands.change(r, c));
        gc.save();
        gc.beginPath();
        gc.rect(from, y, x + wide - from, ROW);
        gc.clip();
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRect(x, y, wide, ROW - 1);
        }
        double left = x + SIDE;
        double room = wide - 2 * SIDE;
        if (value == null) {
            write(gc, "null", head.right() ? x + wide - SIDE - width("null", FineSigns.SMALLEST) : left, middle, FineSigns.DEAD, FineSigns.SMALLEST);
        } else if (hidden) {
            for (int i = 0; i < 6; i++) {
                FineSigns.dot(gc, left + 4 + i * 8, middle, hot ? TEXT : MUTED, 2);
            }
        } else if (head.link() != null && head.link().from().size() == 1) {
            double end = head.right() ? x + wide - SIDE : left + width(cut(shown(value), FineSigns.LINE, room - 14), FineSigns.LINE) + 14;
            boolean go = middle > HEAD && hit(end - 12, y, 16, ROW - 1, () -> hands.follow(head.link(), value));
            Color ink = go ? Color.WHITE : MapSigns.AMBER;
            String its = cut(shown(value), FineSigns.LINE, room - 14);
            write(gc, its, end - 14 - width(its, FineSigns.LINE), middle, go ? Color.WHITE : STRING, FineSigns.LINE);
            gc.setStroke(ink);
            gc.setLineWidth(1.2);
            gc.strokeLine(end - 9, middle, end - 2, middle);
            gc.strokePolyline(new double[]{end - 5, end - 1.5, end - 5}, new double[]{middle - 3, middle, middle + 3}, 3);
        } else if (head.column() != null && head.column().truth()) {
            boolean yes = value.matches("(?i)t|true|1");
            FineSigns.node(gc, left + 5, middle, yes ? MapSigns.GREEN : FineSigns.DEAD, yes);
            write(gc, yes ? t("yes") : t("no"), left + 17, middle, yes ? MapSigns.GREEN : MUTED, FineSigns.LINE);
        } else {
            String its = cut(shown(value), FineSigns.LINE, room);
            Color ink = head.column() == null ? value.matches("-?\\d+(\\.\\d+)?") ? FIGURE : STRING : head.column().figure() ? FIGURE
                    : head.column().json() || !head.column().choices().isEmpty() ? TRUTH : head.column().moment() ? MapSigns.DIM : STRING;
            if (value.isEmpty()) {
                write(gc, "\u00b7\u00b7", left, middle, FineSigns.DEAD, FineSigns.LINE);
            } else if (head.column() != null && head.column().moment()) {
                moment(gc, its, left, middle);
            } else {
                write(gc, its, head.right() ? x + wide - SIDE - width(its, FineSigns.LINE) : left, middle, ink, FineSigns.LINE);
            }
        }
        if (r == row && c == column) {
            gc.setStroke(isFocused() ? FineSigns.VIOLET : MUTED);
            gc.setLineWidth(1.2);
            gc.strokeRect(x + 1.5, y + 0.5, wide - 3, ROW - 3);
        }
        gc.restore();
    }

    /** The day first, the hour in a lower voice, and the crumbs of a second lower still. */
    private static void moment(Brush gc, String value, double x, double y) {
        int space = value.indexOf(' ');
        if (space < 0) {
            write(gc, value, x, y, MapSigns.DIM, FineSigns.LINE);
            return;
        }
        x += write(gc, value.substring(0, space), x, y, MapSigns.DIM, FineSigns.LINE) + 7;
        String hour = value.substring(space + 1);
        int crumb = hour.length() > 8 ? 8 : hour.length();
        x += write(gc, hour.substring(0, crumb), x, y, MUTED, FineSigns.LINE);
        write(gc, hour.substring(crumb), x, y, FineSigns.DEAD, FineSigns.SMALLEST);
    }

    // By hand

    /** Picks a cell and says it. */
    void go(int r, int c) {
        row = r;
        column = c;
        if (r >= 0) {
            follow();
            if (c > 0 || held() == 0) {
                revealAcross(at[c] - held(), at[c + 1]);
            }
        }
        paint();
        if (hands != null) {
            hands.pick(r, c);
        }
    }

    private void key(KeyEvent event) {
        if (rows.isEmpty()) {
            return;
        }
        int page = (int) Math.max(1, (getHeight() - HEAD) / ROW - 1);
        KeyCode code = event.getCode();
        switch (code) {
            case UP -> go(Math.max(0, row - 1), column);
            case DOWN -> go(Math.min(rows.size() - 1, row + 1), column);
            case PAGE_UP -> go(Math.max(0, row - page), column);
            case PAGE_DOWN -> go(Math.min(rows.size() - 1, row + page), column);
            case LEFT -> go(Math.max(0, row), Math.max(0, column - 1));
            case RIGHT -> go(Math.max(0, row), Math.min(heads.size() - 1, column + 1));
            case HOME -> go(0, column);
            case END -> go(rows.size() - 1, column);
            case ENTER, F2 -> {
                if (row >= 0 && hands != null) {
                    hands.change(row, column);
                }
            }
            case C -> {
                if (!event.isShortcutDown() || row < 0) {
                    return;
                }
                clip.accept(rows.get(row).get(column) == null ? "" : rows.get(row).get(column));
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    /** Where a cell stands in this pane: its left, its top, how wide it is. Null when it is out of sight. */
    double[] place(int r, int c) {
        double x = c == 0 && held() > 0 ? 0 : at[c] - slide();
        double y = HEAD + r * ROW - offset();
        return y < HEAD || y + ROW > getHeight() ? null : new double[]{Math.max(0, x), y, Math.min(getWidth() - Math.max(0, x), at[c + 1] - at[c])};
    }

    List<Head> heads() {
        return new ArrayList<>(heads);
    }

    public static void clip(String words) {
        ClipboardContent content = new ClipboardContent();
        content.putString(words);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
