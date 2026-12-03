package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.Dependencies;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Shelf;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Surroundings;
import com.kubo.model.services.UnitFacts;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Every service of the machine, as a tree that grows to the right.
 *
 * <p>Across the top the five standings, each a block with how many services stand there, in its colour. A wire runs
 * from the open one down into its services, sorted on a few shelves; the ones seldom looked for are put away behind
 * one word. A click on a service grows a column beside it: what it leans on, and what leans on it. A click in that
 * column grows the next one. Nothing is taken away on the way, so the way back is always on the screen.
 */
final class ServicesBoard extends Flow {

    static final Color GREEN = Color.web("#35e0a1");
    static final Color AMBER = Color.web("#ffb347");
    static final Color RED = Color.web("#ff2d55");
    static final Color VIOLET = Color.web("#b58cff");
    static final Color CYAN = Color.web("#35e8ff");
    static final Color GREY = Color.web("#6b6b80");
    private static final Color BRIGHT = Color.web("#eaeaf2");
    private static final Color DIM = Color.web("#a9a9bb");
    private static final Color FAINT = Color.web("#24242f");
    private static final Color LANE_HOVER = Color.rgb(255, 255, 255, 0.022);
    private static final Color LANE_CHOSEN = Color.rgb(255, 255, 255, 0.045);

    private static final Font BIG = Font.font("Consolas", FontWeight.BOLD, 19);
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 13);
    private static final Font LINK = Font.font("Consolas", 12);
    private static final Font KEY_FONT = Font.font("Consolas", 11.5);

    private static final double LEFT = 22;
    private static final double BLOCK_TOP = 68;
    private static final double BLOCK_H = 50;
    private static final double TREE = 142;
    private static final double SHELF = 30;
    private static final double LANE = 44;
    private static final double LINK_STEP = 33;
    private static final double LINK_H = 27;
    private static final double SECTION = 26;
    private static final double GAP = 54;
    /** How far into the first column its lanes start, past the line that carries them. */
    private static final double INDENT = 18;

    /** The order of the standings: what needs looking at first. */
    static final Standing[] ORDER = {Standing.FAILED, Standing.WILL_NOT_RETURN, Standing.NOT_RUNNING,
        Standing.RUNNING, Standing.IDLE};

    private ServicesReport report = ServicesReport.EMPTY;
    /** Null until the second reading lands: "not read yet" is not "leans on nothing". */
    private Dependencies dependencies;
    private Map<String, UnitFacts> facts = Map.of();
    private Standing open = Standing.RUNNING;
    /** What was clicked in each column, which is what the column after it grew from. */
    private final List<String> trail = new ArrayList<>();
    /** When each column appeared, so it can slide in. */
    private final Map<Integer, Double> grownAt = new HashMap<>();
    /** The shelves put away that were asked for. */
    private final Set<Shelf.Kind> unfolded = new HashSet<>();
    private final List<Block> blocks = new ArrayList<>();
    private final List<Slow> slowest = new ArrayList<>();
    private final List<Head> shelves = new ArrayList<>();
    private final List<Column> columns = new ArrayList<>();
    private String filter = "";
    private String chosen;
    private double pointerX = -1;
    private double pointerY = -1;
    private String emptyTitle = "";
    private String emptyDetail = "";
    private double camX;
    private double camY;
    private double targetX;
    private double targetY;
    private double pressX = Double.NaN;
    private double pressY;
    private double pressCamX;
    private double pressCamY;
    private double shownAt = -1;
    private boolean held;
    private double lastFrame = -1;
    private double placedWidth = -1;

    private Consumer<ServiceUnit> onSelect = unit -> { };
    private Consumer<ServiceUnit> onOpen = unit -> { };
    private BiConsumer<ServiceUnit, double[]> onMenu = (unit, at) -> { };

    /** A standing across the top. */
    private record Block(Standing standing, int count, double x, double width) {
    }

    /** One of the slowest services of the last boot, as a bar that picks it. */
    private record Slow(ServiceUnit unit, double x, double width) {
    }

    /** The name of a shelf in the first column, and where its line turns in. */
    private record Head(Shelf shelf, boolean folded, double y) {
    }

    /**
     * One service in a column. A name this reading does not hold, such as a unit that has gone, is still drawn, as a
     * name and nothing more.
     */
    private record Row(ServiceUnit unit, boolean known, int column, double x, double y, double width, double height) {
        boolean holds(double wx, double wy) {
            return wx >= x && wx <= x + width && wy >= y && wy <= y + height;
        }
    }

    /** A column: its rows and, for the ones grown from a service, the words over each run of them. */
    private static final class Column {
        final String title;
        final Color tint;
        final List<Row> rows = new ArrayList<>();
        final List<String> sectionWords = new ArrayList<>();
        final List<Double> sectionY = new ArrayList<>();
        /** How many of the rows hold up the service the column grew from; the rest lean on it. */
        int holding;
        double x;
        double width;
        double top;
        double bottom;
        String note;

        Column(String title, Color tint) {
            this.title = title;
            this.tint = tint;
        }
    }

    ServicesBoard() {
        super(160);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 0);
        setFocusTraversable(true);
        setOnMouseMoved(this::moved);
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            setCursor(Cursor.DEFAULT);
            paint();
        });
        setOnMousePressed(event -> {
            requestFocus();
            pressX = event.getX();
            pressY = event.getY();
            pressCamX = targetX;
            pressCamY = targetY;
        });
        setOnMouseDragged(event -> {
            if (Double.isNaN(pressX)) {
                return;
            }
            targetX = pressCamX - (event.getX() - pressX);
            targetY = pressCamY - (event.getY() - pressY);
            clamp();
            camX = targetX;
            camY = targetY;
            setCursor(Cursor.CLOSED_HAND);
        });
        setOnMouseReleased(event -> pressX = Double.NaN);
        setOnMouseClicked(this::clicked);
        setOnScroll(this::scrolled);
        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
                step(event.getCode() == KeyCode.DOWN ? 1 : -1);
                event.consume();
            } else if (event.getCode() == KeyCode.ENTER && unit(chosen) != null) {
                onOpen.accept(unit(chosen));
                event.consume();
            }
        });
    }

    void setOnSelect(Consumer<ServiceUnit> onSelect) {
        this.onSelect = onSelect;
    }

    /** A double click, or Enter: the journal of that service. */
    void setOnOpen(Consumer<ServiceUnit> onOpen) {
        this.onOpen = onOpen;
    }

    /** Called with the service and where on the screen the right click was. */
    void setOnMenu(BiConsumer<ServiceUnit, double[]> onMenu) {
        this.onMenu = onMenu;
    }

    /**
     * A new reading. The tree stays where it was; when the picked service changed standing, because it was
     * just stopped or started, the tree follows it there.
     */
    void show(ServicesReport read) {
        boolean first = report.units().isEmpty() && !read.units().isEmpty();
        report = read;
        if (first || shownAt < 0) {
            shownAt = clock();
        }
        ServiceUnit picked = unit(chosen);
        if (picked == null) {
            String pick = firstWorthPicking();
            if (pick != null) {
                choose(pick);
                return;
            }
        } else if (first || (!trail.isEmpty() && trail.get(0).equals(chosen) && picked.standing() != open)) {
            choose(chosen);
            return;
        }
        if (!trail.isEmpty() && unit(trail.get(0)) == null) {
            trail.clear();
        }
        place();
        paint();
    }

    void setSurroundings(Surroundings read) {
        boolean first = facts.isEmpty() && !read.facts().isEmpty();
        dependencies = read.links();
        facts = read.facts();
        place();
        if (first && !trail.isEmpty()) {
            // The shelves are only known now: the picked service may have moved to another one.
            reveal(0, trail.get(0));
        }
        paint();
    }

    UnitFacts facts(String unit) {
        return UnitFacts.of(facts, unit);
    }

    Dependencies dependencies() {
        return dependencies == null ? Dependencies.EMPTY : dependencies;
    }

    /** Only the services whose name or description holds this. Empty shows them all. */
    void setFilter(String text) {
        String next = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        if (next.equals(filter)) {
            return;
        }
        filter = next;
        if (!filter.isEmpty() && matching(open).isEmpty()) {
            for (Standing standing : ORDER) {
                if (!matching(standing).isEmpty()) {
                    open = standing;
                    break;
                }
            }
        }
        trail.clear();
        targetX = 0;
        targetY = 0;
        grownAt.put(0, clock());
        place();
        paint();
    }

    /** What to say when there is nothing to draw. */
    void setEmpty(String title, String detail) {
        emptyTitle = title == null ? "" : title;
        emptyDetail = detail == null ? "" : detail;
        paint();
    }

    /** Picks a service: its standing opens, and its links grow beside it. */
    void choose(String name) {
        ServiceUnit unit = unit(name);
        if (unit == null) {
            return;
        }
        chosen = name;
        if (!matches(unit)) {
            filter = "";
        }
        open = unit.standing();
        for (Shelf shelf : Shelf.of(open, matching(open), facts)) {
            if (shelf.units().stream().anyMatch(each -> each.name().equals(name))) {
                unfolded.add(shelf.kind());
            }
        }
        trail.clear();
        trail.add(name);
        grownAt.put(1, clock());
        place();
        reveal(0, name);
        paint();
    }

    /** Opens one standing, as a click on its block does. */
    void openStanding(Standing standing) {
        open = standing;
        trail.clear();
        targetX = 0;
        targetY = 0;
        grownAt.put(0, clock());
        place();
        paint();
    }

    ServiceUnit chosenUnit() {
        return unit(chosen);
    }

    ServiceUnit unit(String name) {
        if (name == null) {
            return null;
        }
        for (ServiceUnit unit : report.units()) {
            if (unit.name().equals(name)) {
                return unit;
            }
        }
        return null;
    }

    /** Only for the previews: one more step along the tree, as a click on that name in the last column. */
    void followForPreview(String name) {
        Column last = columns.get(columns.size() - 1);
        for (Row row : last.rows) {
            if (row.unit.name().equals(name)) {
                select(row);
                return;
            }
        }
    }

    /** Only for the previews: a shelf that was put away, opened. */
    void unfoldForPreview(Shelf.Kind kind) {
        unfolded.add(kind);
        place();
        paint();
    }

    /** Only for the previews: the picture held this long after it appeared. */
    void freezeForPreview(double seconds) {
        shownAt = 0;
        grownAt.replaceAll((index, at) -> 0.0);
        held = true;
        if (!trail.isEmpty()) {
            place();
            reveal(0, trail.get(0));
        }
        camX = targetX;
        camY = targetY;
        freeze(seconds);
    }

    @Override
    protected void layoutChildren() {
        if (placedWidth != getWidth()) {
            placedWidth = getWidth();
            place();
        }
        clamp();
        super.layoutChildren();
    }

    @Override
    protected double computePrefWidth(double h) {
        return 700;
    }

    @Override
    protected double computePrefHeight(double w) {
        return 600;
    }

    // Choosing

    /** The first service that needs looking at, or the first running one. */
    private String firstWorthPicking() {
        for (Standing standing : ORDER) {
            for (Shelf shelf : Shelf.of(standing, report.of(standing), facts)) {
                if (!shelf.units().isEmpty()) {
                    return shelf.units().get(0).name();
                }
            }
        }
        return null;
    }

    private boolean matches(ServiceUnit unit) {
        return filter.isEmpty() || unit.shortName().toLowerCase(Locale.ROOT).contains(filter)
                || unit.description().toLowerCase(Locale.ROOT).contains(filter);
    }

    private List<ServiceUnit> matching(Standing standing) {
        List<ServiceUnit> found = new ArrayList<>();
        for (ServiceUnit unit : report.of(standing)) {
            if (matches(unit)) {
                found.add(unit);
            }
        }
        return found;
    }

    /** The arrow keys walk the services in sight in the first column. */
    private void step(int direction) {
        List<Row> rows = columns.isEmpty() ? List.of() : columns.get(0).rows;
        if (rows.isEmpty()) {
            return;
        }
        int at = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (!trail.isEmpty() && rows.get(i).unit.name().equals(trail.get(0))) {
                at = i;
            }
        }
        select(rows.get(Math.max(0, Math.min(rows.size() - 1, at < 0 ? 0 : at + direction))));
    }

    /** Moves the view just enough for this row, and the column grown from it, to be in sight. */
    private void reveal(int column, String name) {
        if (column >= columns.size() || getWidth() <= 0) {
            return;
        }
        for (Row row : columns.get(column).rows) {
            if (row.unit.name().equals(name)) {
                double view = treeHeight();
                if (row.y - 40 < targetY) {
                    targetY = row.y - 40;
                } else if (row.y + row.height + 30 > targetY + view) {
                    targetY = row.y + row.height + 30 - view;
                }
            }
        }
        Column last = columns.get(columns.size() - 1);
        double right = last.x + last.width + LEFT;
        if (right > targetX + getWidth()) {
            targetX = right - getWidth();
        }
        double leftEdge = columns.get(Math.max(0, columns.size() - 2)).x - 30;
        if (leftEdge < targetX) {
            targetX = Math.max(0, leftEdge);
        }
        clamp();
    }

    // The pointer

    private double treeHeight() {
        return Math.max(0, getHeight() - TREE);
    }

    private double contentBottom() {
        double bottom = 0;
        for (Column column : columns) {
            bottom = Math.max(bottom, column.bottom + 16);
        }
        return bottom;
    }

    private void clamp() {
        double right = 0;
        for (Column column : columns) {
            right = Math.max(right, column.x + column.width + LEFT);
        }
        targetX = Math.max(0, Math.min(targetX, Math.max(0, right - getWidth())));
        targetY = Math.max(0, Math.min(targetY, Math.max(0, contentBottom() - treeHeight())));
    }

    private Block blockAt(double x, double y) {
        for (Block block : blocks) {
            if (x >= block.x && x <= block.x + block.width && y >= BLOCK_TOP && y <= BLOCK_TOP + BLOCK_H) {
                return block;
            }
        }
        return null;
    }

    private Slow slowAt(double x, double y) {
        for (Slow slow : slowest) {
            if (x >= slow.x - 4 && x <= slow.x + slow.width - 10 && y >= 12 && y <= 54) {
                return slow;
            }
        }
        return null;
    }

    private Head headAt(double x, double y) {
        if (y < TREE || columns.isEmpty()) {
            return null;
        }
        double wx = x + camX;
        double wy = y - TREE + camY;
        for (Head head : shelves) {
            if (head.shelf.away() && filter.isEmpty() && wx >= LEFT && wx <= columns.get(0).x + columns.get(0).width
                    && Math.abs(wy - head.y) <= SHELF / 2) {
                return head;
            }
        }
        return null;
    }

    private Row rowAt(double x, double y) {
        if (y < TREE) {
            return null;
        }
        double wx = x + camX;
        double wy = y - TREE + camY;
        for (Column column : columns) {
            for (Row row : column.rows) {
                if (row.holds(wx, wy)) {
                    return row;
                }
            }
        }
        return null;
    }

    private void moved(MouseEvent event) {
        pointerX = event.getX();
        pointerY = event.getY();
        boolean hot = rowAt(pointerX, pointerY) != null || blockAt(pointerX, pointerY) != null
                || headAt(pointerX, pointerY) != null || slowAt(pointerX, pointerY) != null;
        setCursor(hot ? Cursor.HAND : Cursor.DEFAULT);
        paint();
    }

    private void scrolled(ScrollEvent event) {
        double horizontal = event.isShiftDown() ? event.getDeltaY() : event.getDeltaX();
        double vertical = event.isShiftDown() ? 0 : event.getDeltaY();
        targetX -= horizontal;
        targetY -= vertical;
        clamp();
        event.consume();
    }

    private void clicked(MouseEvent event) {
        if (!event.isStillSincePress()) {
            return;
        }
        boolean primary = event.getButton() == MouseButton.PRIMARY;
        Block block = blockAt(event.getX(), event.getY());
        if (block != null && primary) {
            openStanding(block.standing);
            return;
        }
        Slow slow = slowAt(event.getX(), event.getY());
        if (slow != null && primary) {
            choose(slow.unit.name());
            onSelect.accept(slow.unit);
            return;
        }
        Head head = headAt(event.getX(), event.getY());
        if (head != null && primary) {
            if (!unfolded.remove(head.shelf.kind())) {
                unfolded.add(head.shelf.kind());
            }
            place();
            paint();
            return;
        }
        Row row = rowAt(event.getX(), event.getY());
        if (row == null) {
            return;
        }
        if (event.getButton() == MouseButton.SECONDARY) {
            if (row.known) {
                select(row);
                onMenu.accept(row.unit, new double[]{event.getScreenX(), event.getScreenY()});
            }
            return;
        }
        if (!primary) {
            return;
        }
        select(row);
        if (event.getClickCount() >= 2 && row.known) {
            onOpen.accept(row.unit);
        }
    }

    /** Carries the tree one step further from this row: everything after its column goes, a new one grows. */
    private void select(Row row) {
        while (trail.size() > row.column) {
            trail.remove(trail.size() - 1);
        }
        trail.add(row.unit.name());
        grownAt.put(row.column + 1, clock());
        if (row.known) {
            chosen = row.unit.name();
        }
        place();
        reveal(row.column, row.unit.name());
        if (row.known) {
            onSelect.accept(row.unit);
        }
        paint();
    }

    // Placing

    private void place() {
        blocks.clear();
        shelves.clear();
        columns.clear();
        double avail = Math.max(420, getWidth() - LEFT * 2);
        double blockGap = 10;
        double blockWidth = (avail - blockGap * (ORDER.length - 1)) / ORDER.length;
        double bx = LEFT;
        for (Standing standing : ORDER) {
            blocks.add(new Block(standing, filter.isEmpty() ? report.count(standing) : matching(standing).size(), bx,
                    blockWidth));
            bx += blockWidth + blockGap;
        }

        // The first column: the shelves of the open standing.
        boolean deep = trail.size() > 1;
        double gap = deep ? 38 : GAP;
        // Further along, the services keep their names and give their room to the links.
        double firstWidth = deep ? Math.max(200, Math.min(300, avail * 0.34)) : Math.max(250, Math.min(430, avail * 0.56));
        double linkWidth = deep ? Math.max(160, Math.min(260, (avail - firstWidth) / Math.max(2, trail.size()) - gap))
                : Math.max(180, Math.min(300, avail - firstWidth - gap));
        Column first = new Column(word(open), colour(open));
        first.x = LEFT;
        first.width = firstWidth;
        double y = 6;
        for (Shelf shelf : Shelf.of(open, matching(open), facts)) {
            boolean folded = shelf.away() && filter.isEmpty() && !unfolded.contains(shelf.kind());
            if (shelf.kind() != Shelf.Kind.ALL) {
                shelves.add(new Head(shelf, folded, y + SHELF / 2));
                y += SHELF;
            }
            if (!folded) {
                for (ServiceUnit unit : shelf.units()) {
                    first.rows.add(new Row(unit, true, 0, LEFT + INDENT, y, firstWidth - INDENT, LANE));
                    y += LANE;
                }
                y += 6;
            }
        }
        if (first.rows.isEmpty() && shelves.isEmpty()) {
            first.note = filter.isEmpty() ? t("none") : t("nothing matches");
            y += LANE;
        }
        first.bottom = y;
        columns.add(first);

        double x = LEFT + firstWidth + gap;
        for (int i = 0; i < trail.size(); i++) {
            String from = trail.get(i);
            ServiceUnit known = unit(from);
            Column column = new Column(shortName(from), known == null ? GREY : colour(known.standing()));
            column.x = x;
            column.width = linkWidth;
            // Level with the row it grew from, so the eye keeps the thread.
            column.top = 20;
            for (Row row : columns.get(i).rows) {
                if (row.unit.name().equals(from)) {
                    column.top = Math.max(20, row.y + (i == 0 ? 4 : -SECTION + 4));
                }
            }
            double at = column.top;
            if (dependencies == null) {
                column.note = t("reading");
                at += LINK_STEP;
            } else {
                List<String> needs = sorted(dependencies.needsOf(from));
                List<String> neededBy = sorted(dependencies.neededByOf(from));
                if (needs.isEmpty() && neededBy.isEmpty()) {
                    column.note = t("no link");
                    at += LINK_STEP;
                }
                at = section(column, t("leans on"), needs, i + 1, at);
                column.holding = column.rows.size();
                at = section(column, t("leaning on it"), neededBy, i + 1, at);
            }
            column.bottom = at;
            columns.add(column);
            x += linkWidth + gap;
        }
        clamp();
    }

    private double section(Column column, String words, List<String> names, int index, double from) {
        if (names.isEmpty()) {
            return from;
        }
        double y = from;
        column.sectionWords.add(words);
        column.sectionY.add(y + SECTION / 2);
        y += SECTION;
        for (String name : names) {
            ServiceUnit known = unit(name);
            column.rows.add(new Row(known == null ? ServiceUnit.of(name, "", "", "", "") : known, known != null,
                    index, column.x, y, column.width, LINK_H));
            y += LINK_STEP;
        }
        return y + 6;
    }

    private static List<String> sorted(List<String> names) {
        List<String> copy = new ArrayList<>(names);
        copy.sort(String.CASE_INSENSITIVE_ORDER);
        return copy;
    }

    // Drawing

    private double clock() {
        return held ? 0 : System.nanoTime() / 1e9;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (w < 260 || h < 120) {
            return;
        }
        double step = lastFrame < 0 || held ? 1 : Math.min(1, Math.max(0, t - lastFrame) * 7);
        lastFrame = t;
        camX += (targetX - camX) * step;
        camY += (targetY - camY) * step;
        if (Math.abs(targetX - camX) < 0.3) {
            camX = targetX;
        }
        if (Math.abs(targetY - camY) < 0.3) {
            camY = targetY;
        }
        gc.setGlobalAlpha(1);
        gc.setLineCap(StrokeLineCap.ROUND);
        if (report.units().isEmpty()) {
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setFont(LINK);
            gc.setFill(DIM);
            gc.fillText(emptyTitle, w / 2, h / 2 - 10);
            gc.setFont(SMALL);
            gc.setFill(QUIET);
            gc.fillText(emptyDetail, w / 2, h / 2 + 10);
            gc.setTextAlign(TextAlignment.LEFT);
            return;
        }
        drawBoot(gc, w);
        double since = t - shownAt;
        for (int i = 0; i < blocks.size(); i++) {
            drawBlock(gc, blocks.get(i), ease((since - i * 0.04) / 0.3));
        }
        gc.setGlobalAlpha(1);
        drawStem(gc, t);

        gc.save();
        gc.beginPath();
        gc.rect(0, TREE, w, h - TREE);
        gc.closePath();
        gc.clip();
        gc.translate(-camX, TREE - camY);
        drawSpine(gc, t, columnIn(0, t));
        drawWires(gc, t);
        for (int index = 0; index < columns.size(); index++) {
            drawColumn(gc, columns.get(index), index, t, columnIn(index, t));
        }
        gc.restore();
        drawTrack(gc, w, h);
        gc.setGlobalAlpha(1);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    private double columnIn(int index, double t) {
        double grown = Math.max(grownAt.getOrDefault(index, shownAt), shownAt);
        return ease((t - grown - (index == 0 ? 0.1 : 0)) / 0.3);
    }

    /** How long the last boot took, and the services that took most of it. */
    private void drawBoot(GraphicsContext gc, double w) {
        slowest.clear();
        Duration boot = report.boot();
        double mid = 32;
        text(gc, t("boot"), LEFT, mid, RED, KEY_FONT);
        if (boot == null) {
            text(gc, "—", LEFT + 84, mid, QUIET, SMALL);
            return;
        }
        String total = shortTime(boot);
        double left = LEFT + width(t("boot"), KEY_FONT) + 24;
        text(gc, total, left, mid - 6, BRIGHT, BIG);
        text(gc, t("the last one"), left, mid + 13, QUIET, SMALL);
        double x = left + Math.max(width(total, BIG), width(t("the last one"), SMALL)) + 30;
        double item = 132;
        int fits = (int) Math.max(0, Math.floor((w - LEFT - x + 20) / item));
        List<ServiceUnit> units = report.slowest(Math.min(4, fits));
        if (units.isEmpty()) {
            return;
        }
        double most = Math.max(1, units.get(0).startup().toMillis());
        for (ServiceUnit unit : units) {
            Slow slow = new Slow(unit, x, item);
            slowest.add(slow);
            boolean hot = slowAt(pointerX, pointerY) != null && slowAt(pointerX, pointerY).unit.equals(unit);
            text(gc, clip(unit.shortName(), SMALL, item - 20), x, mid - 6, hot || unit.name().equals(chosen) ? BRIGHT
                    : DIM, SMALL);
            double bar = 62;
            gc.setFill(FAINT);
            gc.fillRect(x, mid + 12, bar, 2);
            gc.setFill(unit.startup().toMillis() >= 5000 ? AMBER : GREY);
            gc.fillRect(x, mid + 12, Math.max(2, bar * unit.startup().toMillis() / most), 2);
            text(gc, shortTime(unit.startup()), x + bar + 8, mid + 13, hot ? BRIGHT : MUTED, SMALL);
            x += item;
        }
    }

    /** A standing: how many stand there, in its colour, and its name under it. */
    private void drawBlock(GraphicsContext gc, Block block, double in) {
        if (in <= 0) {
            return;
        }
        Color colour = colour(block.standing);
        boolean isOpen = block.standing == open;
        boolean pointed = blockAt(pointerX, pointerY) == block;
        boolean any = block.count > 0;
        double x = block.x;
        double y = BLOCK_TOP;
        gc.setGlobalAlpha(in);
        gc.setFill(isOpen ? colour.deriveColor(0, 1, 0.2, 1) : pointed ? Color.web("#11111a") : WELL);
        gc.fillRoundRect(x, y, block.width, BLOCK_H, 6, 6);
        gc.setGlobalAlpha(in * (isOpen ? 0.95 : any ? 0.4 : 0.7));
        gc.setStroke(isOpen || any ? colour : FAINT);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y + 0.5, block.width - 1, BLOCK_H - 1, 6, 6);
        gc.setGlobalAlpha(in * (any ? 1 : 0.3));
        gc.setFill(colour);
        gc.fillRect(x, y + 8, 2, BLOCK_H - 16);
        gc.setGlobalAlpha(in);
        String count = String.valueOf(block.count);
        text(gc, count, x + 13, y + 18, any ? block.standing == Standing.IDLE ? DIM : colour : QUIET, BIG);
        String words = word(block.standing);
        if (width(words, SMALL) > block.width - 18) {
            words = shortWord(block.standing);
        }
        text(gc, clip(words, SMALL, block.width - 18), x + 13, y + 37,
                isOpen ? BRIGHT : any ? DIM : QUIET, SMALL);
        // How much of the machine stands here, as a line beside the count.
        double from = x + 13 + width(count, BIG) + 10;
        double room = x + block.width - 12 - from;
        if (room > 8) {
            gc.setFill(FAINT);
            gc.fillRect(from, y + 18, room, 2);
            if (any) {
                gc.setFill(colour.deriveColor(0, 1, 1, 0.85));
                gc.fillRect(from, y + 18, Math.max(2, room * block.count / Math.max(1, report.units().size())), 2);
            }
        }
    }

    /** The wire from the open standing down to the line that carries its services. */
    private void drawStem(GraphicsContext gc, double t) {
        for (Block block : blocks) {
            if (block.standing != open) {
                continue;
            }
            Color colour = colour(open);
            double x1 = block.x + block.width / 2;
            double y1 = BLOCK_TOP + BLOCK_H;
            double x2 = LEFT + 0.5 - camX;
            double y2 = TREE;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.45));
            gc.setLineWidth(1);
            gc.beginPath();
            gc.moveTo(x1, y1);
            gc.bezierCurveTo(x1, y2 - 2, x2, y1 + 4, x2, y2);
            gc.stroke();
            if (flows(open)) {
                for (int i = 0; i < 3; i++) {
                    double k = ((t * 0.3 + i / 3.0) % 1 + 1) % 1;
                    double u = 1 - k;
                    traveller(gc, u * u * u * x1 + 3 * u * u * k * x1 + 3 * u * k * k * x2 + k * k * k * x2,
                            u * u * u * y1 + 3 * u * u * k * (y2 - 2) + 3 * u * k * k * (y1 + 4) + k * k * k * y2,
                            colour);
                }
            }
        }
    }

    private static boolean flows(Standing standing) {
        return standing == Standing.RUNNING || standing == Standing.WILL_NOT_RETURN;
    }

    /** The line the services of the open standing hang from, with a turn at each shelf. */
    private void drawSpine(GraphicsContext gc, double t, double in) {
        Column first = columns.get(0);
        Color colour = colour(open);
        double x = LEFT + 0.5;
        double last = 12;
        for (Head head : shelves) {
            last = Math.max(last, head.y - 4);
        }
        for (Row row : first.rows) {
            last = Math.max(last, row.y + LANE / 2);
        }
        gc.setGlobalAlpha(in);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.3));
        gc.setLineWidth(1);
        gc.strokeLine(x, 0, x, last);
        for (Head head : shelves) {
            gc.setFill(Color.web("#050508"));
            gc.fillOval(x - 4, head.y - 4, 8, 8);
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.85));
            gc.strokeOval(x - 4, head.y - 4, 8, 8);
            if (!head.folded) {
                gc.setFill(colour);
                gc.fillOval(x - 1.5, head.y - 1.5, 3, 3);
            }
        }
        for (Row row : first.rows) {
            double y = row.y + LANE / 2;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.3));
            gc.strokeLine(x, y, row.x - 4, y);
        }
        gc.setGlobalAlpha(1);
    }

    /** The wires from each clicked row to the column it grew. */
    private void drawWires(GraphicsContext gc, double t) {
        for (int index = 0; index < trail.size() && index + 1 < columns.size(); index++) {
            Column from = columns.get(index);
            Column to = columns.get(index + 1);
            double in = columnIn(index + 1, t);
            Row source = null;
            for (Row row : from.rows) {
                if (row.unit.name().equals(trail.get(index))) {
                    source = row;
                }
            }
            if (source == null || in <= 0) {
                continue;
            }
            gc.setGlobalAlpha(in);
            double x1 = source.x + source.width + 4;
            double y1 = source.y + source.height / 2;
            for (int i = 0; i < to.rows.size(); i++) {
                Row row = to.rows.get(i);
                Color tint = row.known ? colour(row.unit.standing()) : GREY;
                boolean runs = row.known && row.unit.running() && source.unit.running();
                // What holds it up flows into it; what leans on it flows out of it.
                if (i >= to.holding) {
                    path(gc, x1, y1, row.x - 4, row.y + row.height / 2, tint, runs, t, i * 0.17);
                } else {
                    path(gc, row.x - 4, row.y + row.height / 2, x1, y1, tint, runs, t, i * 0.17);
                }
            }
            gc.setGlobalAlpha(1);
        }
    }

    private void drawColumn(GraphicsContext gc, Column column, int index, double t, double in) {
        if (in <= 0) {
            return;
        }
        double viewTop = camY - 40;
        double viewBottom = camY + treeHeight() + 40;
        gc.setGlobalAlpha(in);
        if (index == 0) {
            Head hot = headAt(pointerX, pointerY);
            for (Head head : shelves) {
                drawHead(gc, head, head == hot, column);
            }
        }
        for (int s = 0; s < column.sectionWords.size(); s++) {
            text(gc, column.sectionWords.get(s), column.x, column.sectionY.get(s), MUTED, SMALL);
        }
        for (Row row : column.rows) {
            if (row.y + row.height < viewTop || row.y > viewBottom) {
                continue;
            }
            gc.setGlobalAlpha(in);
            if (index == 0) {
                drawLane(gc, row, t, in);
            } else {
                drawLink(gc, row);
            }
        }
        gc.setGlobalAlpha(in);
        if (column.note != null) {
            text(gc, column.note, column.x + (index == 0 ? INDENT : 0), (index == 0 ? 6 + LANE / 2 : column.top
                    + SECTION / 2), QUIET, SMALL);
        }
        gc.setGlobalAlpha(1);
    }

    private void drawHead(GraphicsContext gc, Head head, boolean hot, Column column) {
        String words = word(head.shelf.kind());
        double x = LEFT + INDENT;
        text(gc, words, x, head.y, RED, KEY_FONT);
        x += width(words, KEY_FONT) + 8;
        String count = String.valueOf(head.shelf.units().size());
        text(gc, count, x, head.y, QUIET, SMALL);
        x += width(count, SMALL) + 12;
        double right = column.x + column.width;
        if (head.shelf.away() && filter.isEmpty()) {
            String verb = head.folded ? t("show") : t("hide");
            double vx = right - width(verb, SMALL);
            text(gc, verb, vx, head.y, hot ? BRIGHT : MUTED, SMALL);
            gc.setStroke(hot ? BRIGHT : FAINT);
            gc.setLineWidth(1);
            gc.strokeLine(vx, head.y + 9, right, head.y + 9);
            right = vx - 12;
        }
        gc.setStroke(FAINT);
        gc.setLineWidth(1);
        if (right > x) {
            gc.strokeLine(x, head.y + 0.5, right, head.y + 0.5);
        }
    }

    /** A service: its sign, its name and what it is, and the memory it holds. */
    private void drawLane(GraphicsContext gc, Row row, double t, double in) {
        ServiceUnit unit = row.unit;
        boolean onTrail = !trail.isEmpty() && trail.get(0).equals(unit.name());
        boolean pointed = rowAt(pointerX, pointerY) == row;
        Color colour = colour(unit.standing());
        boolean idle = unit.standing() == Standing.IDLE;
        double mid = row.y + row.height / 2;
        double x = row.x + (1 - in) * 10;
        if (onTrail || pointed) {
            gc.setFill(onTrail ? LANE_CHOSEN : LANE_HOVER);
            gc.fillRect(x - 2, row.y + 2, row.width + 4, row.height - 4);
            if (onTrail) {
                gc.setFill(colour);
                gc.fillRect(x - 2, row.y + 2, 2, row.height - 4);
            }
        }
        double side = 22;
        double sx = x + 8;
        gc.setFill(colour.deriveColor(0, 1, idle ? 0.16 : 0.22, 1));
        gc.fillRoundRect(sx, mid - side / 2, side, side, 5, 5);
        gc.setStroke(colour.deriveColor(0, 1, 1, idle ? 0.5 : 0.9));
        gc.setLineWidth(1);
        gc.strokeRoundRect(sx + 0.5, mid - side / 2 + 0.5, side - 1, side - 1, 5, 5);
        sign(gc, sign(unit), sx + 5, mid - 6, 12, idle ? DIM : colour);

        long memory = facts(unit.name()).memory();
        double right = row.x + row.width - 8;
        double room = row.width - 48;
        if (unit.running() && memory > 0 && row.width > 250) {
            String size = bytes(memory);
            gc.setTextAlign(TextAlignment.RIGHT);
            gc.setFont(SMALL);
            gc.setFill(DIM);
            gc.fillText(size, right, mid - 5);
            gc.setTextAlign(TextAlignment.LEFT);
            double bar = 52;
            gc.setFill(FAINT);
            gc.fillRect(right - bar, mid + 8, bar, 2);
            gc.setFill(colour.deriveColor(0, 1, 1, 0.8));
            gc.fillRect(right - bar, mid + 8, Math.max(1.5, bar * memory / Math.max(1, heaviest())), 2);
            room -= Math.max(bar, width(size, SMALL)) + 14;
        }
        double nameX = sx + side + 12;
        text(gc, clip(unit.shortName(), NAME, room), nameX, mid - 7, onTrail ? Color.WHITE : idle ? DIM : BRIGHT, NAME);
        String under = unit.failed() ? t("failed") : unit.description().isEmpty() ? nowWord(unit) : unit.description();
        text(gc, clip(under, SMALL, room), nameX, mid + 9, unit.failed() ? RED : QUIET, SMALL);
    }

    private long heaviest() {
        long most = 1;
        for (ServiceUnit unit : report.units()) {
            most = Math.max(most, facts(unit.name()).memory());
        }
        return most;
    }

    /** A service it is linked to: a hairline box, its state in its dot. */
    private void drawLink(GraphicsContext gc, Row row) {
        ServiceUnit unit = row.unit;
        boolean onTrail = trail.size() > row.column && trail.get(row.column).equals(unit.name());
        boolean pointed = rowAt(pointerX, pointerY) == row;
        Color colour = row.known ? colour(unit.standing()) : GREY;
        double mid = row.y + row.height / 2;
        gc.setFill(onTrail ? colour.deriveColor(0, 1, 0.2, 1) : pointed ? Color.web("#11111a") : WELL);
        gc.fillRoundRect(row.x, row.y, row.width, row.height, 7, 7);
        gc.setStroke(onTrail || pointed ? colour : row.known ? colour.deriveColor(0, 1, 1, 0.45) : FAINT);
        gc.setLineWidth(1);
        if (!row.known) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(row.x + 0.5, row.y + 0.5, row.width - 1, row.height - 1, 7, 7);
        gc.setLineDashes();
        gc.setFill(row.known ? nowColour(unit) : FAINT);
        gc.fillOval(row.x + 10, mid - 2.5, 5, 5);
        text(gc, clip(shortName(unit.name()), LINK, row.width - 34), row.x + 24, mid, row.known ? onTrail ? Color.WHITE
                : BRIGHT : QUIET, LINK);
    }

    /** A thin bar on the right edge saying how far down the tree the view is, when it is taller than the board. */
    private void drawTrack(GraphicsContext gc, double w, double h) {
        double bottom = contentBottom();
        double view = treeHeight();
        if (bottom <= view + 1) {
            return;
        }
        double size = Math.max(28, view * view / bottom);
        double top = TREE + (view - size) * (camY / Math.max(1, bottom - view));
        gc.setGlobalAlpha(1);
        gc.setFill(Color.web("#262633"));
        gc.fillRect(w - 4, top, 4, size);
    }

    private static void text(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }

    // Words and colours, shared with the screen around the board

    /** The sign a service is drawn with. */
    static Glyph.Kind sign(ServiceUnit unit) {
        return switch (ServiceKind.of(unit.name())) {
            case WEB -> Glyph.Kind.GLOBE;
            case DATA -> Glyph.Kind.SERVER;
            case CONTAINERS -> Glyph.Kind.BOX;
            case APP -> Glyph.Kind.PULSE;
            case MAIL -> Glyph.Kind.MAIL;
            case WAY_IN -> Glyph.Kind.KEY;
            case GUARD -> Glyph.Kind.SHIELD;
            case SYSTEM -> Glyph.Kind.WRENCH;
            case OTHER -> Glyph.Kind.TERMINAL;
        };
    }

    static Color colour(Standing standing) {
        return switch (standing) {
            case FAILED -> RED;
            case WILL_NOT_RETURN -> AMBER;
            case NOT_RUNNING -> VIOLET;
            case RUNNING -> GREEN;
            case IDLE -> GREY;
        };
    }

    /** The standing's name as the screen writes it. */
    static String word(Standing standing) {
        return switch (standing) {
            case FAILED -> Words.context("service", "failed");
            case WILL_NOT_RETURN -> t("lost at reboot");
            case NOT_RUNNING -> t("should be up");
            case RUNNING -> Words.context("service", "running");
            case IDLE -> t("at rest");
        };
    }

    /** The same in one word, for a block too narrow for it. */
    private static String shortWord(Standing standing) {
        return switch (standing) {
            case WILL_NOT_RETURN -> Words.context("services", "lost");
            case NOT_RUNNING -> Words.context("services", "down");
            default -> word(standing);
        };
    }

    static String word(Shelf.Kind kind) {
        return switch (kind) {
            case ALL -> "";
            case WRITTEN -> t("written here");
            case SERVERS -> t("servers and apps");
            case DOORS -> t("access and guard");
            case OTHERS -> t("others");
            case SYSTEM -> t("system");
            case OFF -> t("turned off");
            case FINISHED -> t("done at boot");
            case ON_DEMAND -> t("on demand");
            case MASKED -> Words.context("service", "masked");
            case MISSING -> Words.context("service", "missing");
        };
    }

    /** What it does now, in one word. systemd's own word when there is no plainer one. */
    static String nowWord(ServiceUnit unit) {
        if (unit.failed()) {
            return Words.context("service", "failed");
        }
        String word = unit.subState().isEmpty() ? unit.activeState() : unit.subState();
        return switch (word) {
            case "" -> t("unknown");
            case "running" -> Words.context("service", "running");
            case "exited" -> Words.context("service", "done");
            case "dead" -> Words.context("service", "stopped");
            case "auto-restart" -> t("restarting");
            case "start", "start-pre", "start-post" -> t("starting");
            case "stop", "stop-sigterm", "stop-post", "stop-pre" -> t("stopping");
            case "reload" -> t("reloading");
            case "waiting" -> t("waiting");
            default -> word;
        };
    }

    static Color nowColour(ServiceUnit unit) {
        if (unit.failed()) {
            return RED;
        }
        if (unit.running()) {
            return GREEN;
        }
        String state = unit.activeState();
        if (state.equals("activating") || state.equals("deactivating") || state.equals("reloading")
                || unit.subState().equals("auto-restart")) {
            return AMBER;
        }
        return GREY;
    }

    static String shortTime(Duration duration) {
        long millis = duration.toMillis();
        if (millis >= 60_000) {
            return millis / 60_000 + " min " + Math.round(millis % 60_000 / 1000.0) + " s";
        }
        if (millis >= 1000) {
            return number(millis / 1000.0) + " s";
        }
        return millis + " ms";
    }

    /** A size the way it is said: 117,6 Mo in French, 117.6 MB otherwise. */
    static String bytes(long value) {
        boolean french = Words.french();
        String[] units = french ? new String[]{"o", "Ko", "Mo", "Go", "To"} : new String[]{"B", "KB", "MB", "GB", "TB"};
        double size = value;
        int unit = 0;
        while (size >= 1024 && unit < units.length - 1) {
            size /= 1024;
            unit++;
        }
        return (unit == 0 ? String.valueOf(value) : number(size)) + " " + units[unit];
    }

    private static String number(double value) {
        // 512 Mo, not 512,0 Mo.
        return Math.abs(value - Math.rint(value)) < 0.05 ? String.valueOf(Math.round(value))
                : String.format(Words.french() ? Locale.FRENCH : Locale.ROOT, "%.1f", value);
    }

    private static String shortName(String name) {
        return name.endsWith(".service") ? name.substring(0, name.length() - ".service".length()) : name;
    }

    private static double ease(double value) {
        double v = Math.max(0, Math.min(1, value));
        return 1 - Math.pow(1 - v, 3);
    }

    private static String clip(String text, Font font, double room) {
        if (width(text, font) <= room) {
            return text;
        }
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", font) > room) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }
}
