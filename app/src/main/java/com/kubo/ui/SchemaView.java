package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.SqlSchema;
import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.CubicCurve;
import javafx.scene.shape.Line;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A database drawn as what it is: its tables side by side, each with its columns and keys, and a thin line from each
 * column that points at another table to that table. Tables nothing points at stand on the left, the ones that
 * point at them to their right, so a dump reads from what everything depends on to what depends on it.
 *
 * <p>A table picked lights up with the tables it is tied to; the rest steps back. Tables tied to none are put
 * apart, under "on their own", so the web of the others stays readable.
 */
public final class SchemaView extends VBox {

    private static final double WIDTH = 236;
    private static final double HEAD = 42;
    private static final double ROW = 19;
    private static final double GAP_X = 96;
    private static final double GAP_Y = 22;
    private static final double TALLEST = 1500;
    private static final int MOST_COLUMNS = 24;
    private static final int MOST_TABLES = 400;

    private static final Color LINE = Color.web("#b58cff");
    private static final Color KEY = Color.web("#ffb347");
    private static final Color NAME = Color.web("#35e0a1");

    private final SqlSchema schema;
    private final Pane canvas = new Pane();
    private final TextField search = new TextField();
    private final Map<String, VBox> boxes = new HashMap<>();
    private final List<Link> links = new ArrayList<>();
    private String picked;

    private record Link(String from, String to, Node shape, Circle start, Circle end) {
    }

    /**
     * @param where what was read, said under the counts: "dump.sql", "a SQLite database"
     */
    public SchemaView(SqlSchema schema, String where) {
        super(10);
        this.schema = schema;
        getStyleClass().add("jv-view");
        setMinSize(0, 0);

        Label summary = new Label(summary(schema));
        summary.getStyleClass().add("home-muted");
        summary.setMinWidth(0);
        search.getStyleClass().add("kfind");
        search.setPromptText(t("a table or a column"));
        search.setPrefColumnCount(20);
        search.setMinWidth(180);
        search.textProperty().addListener((observable, before, now) -> light());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox tools = new HBox(10, KuboCard.pill(where, KuboCard.CYAN), summary, gap, search);
        tools.setAlignment(Pos.CENTER_LEFT);

        if (schema.tables().isEmpty()) {
            getChildren().addAll(tools, Parts.empty(Glyph.Kind.BOX, KuboCard.GREY, t("no table in it"),
                    schema.statements() == 0 ? "" : t("{0} statements", schema.statements())));
            return;
        }
        draw();
        canvas.setOnMouseClicked(event -> {
            if (event.getTarget() == canvas) {
                pick(null);
            }
        });
        ScrollPane scroll = new ScrollPane(new Group(canvas));
        scroll.getStyleClass().add("track-scroll");
        scroll.setPannable(true);
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().addAll(tools, scroll);
    }

    private static String summary(SqlSchema schema) {
        List<String> parts = new ArrayList<>();
        parts.add(schema.tables().size() == 1 ? t("1 table") : t("{0} tables", schema.tables().size()));
        int relations = schema.relations();
        if (relations > 0) {
            parts.add(relations == 1 ? t("1 link") : t("{0} links", relations));
        }
        long rows = schema.rows();
        if (schema.tables().stream().anyMatch(table -> table.rows() >= 0)) {
            parts.add(rows == 1 ? t("1 row") : t("{0} rows", String.format(Locale.ROOT, "%,d", rows)
                    .replace(',', ' ')));
        }
        if (schema.views() > 0) {
            parts.add(schema.views() == 1 ? t("1 view") : t("{0} views", schema.views()));
        }
        if (schema.indexes() > 0) {
            parts.add(schema.indexes() == 1 ? t("1 index") : t("{0} indexes", schema.indexes()));
        }
        if (schema.triggers() > 0) {
            parts.add(schema.triggers() == 1 ? t("1 trigger") : t("{0} triggers", schema.triggers()));
        }
        return String.join("  ·  ", parts);
    }

    // Layout

    private void draw() {
        List<SqlSchema.Table> tables = schema.tables().size() > MOST_TABLES
                ? schema.tables().subList(0, MOST_TABLES) : schema.tables();
        Map<String, SqlSchema.Table> byName = new LinkedHashMap<>();
        tables.forEach(table -> byName.put(key(table.name()), table));
        Set<String> tied = new HashSet<>();
        for (SqlSchema.Table table : tables) {
            for (String target : table.targets()) {
                if (byName.containsKey(key(target)) && !key(target).equals(key(table.name()))) {
                    tied.add(key(table.name()));
                    tied.add(key(target));
                }
            }
        }

        // Depth: how many tables a table leans on, through its keys. Cycles stop at the number of tables.
        Map<String, Integer> depth = new HashMap<>();
        for (SqlSchema.Table table : tables) {
            if (tied.contains(key(table.name()))) {
                depth(table, byName, depth, new HashSet<>());
            }
        }
        int deepest = depth.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        List<List<SqlSchema.Table>> layers = new ArrayList<>();
        for (int d = 0; d <= deepest; d++) {
            layers.add(new ArrayList<>());
        }
        for (SqlSchema.Table table : tables) {
            Integer d = depth.get(key(table.name()));
            if (d != null) {
                layers.get(d).add(table);
            }
        }

        double x = 0;
        Map<String, double[]> placed = new HashMap<>();
        for (int d = 0; d < layers.size(); d++) {
            List<SqlSchema.Table> layer = layers.get(d);
            if (d > 0) {
                // Each table near the tables it points at, so its lines run short.
                layer.sort(Comparator.comparingDouble(table -> table.targets().stream()
                        .map(target -> placed.get(key(target))).filter(java.util.Objects::nonNull)
                        .mapToDouble(at -> at[1]).average().orElse(Double.MAX_VALUE)));
            }
            double y = 0;
            for (SqlSchema.Table table : layer) {
                double height = height(table);
                if (y > 0 && y + height > TALLEST) {
                    x += WIDTH + GAP_X / 2;
                    y = 0;
                }
                place(table, x, y);
                placed.put(key(table.name()), new double[]{x, y + height / 2});
                y += height + GAP_Y;
            }
            if (!layer.isEmpty()) {
                x += WIDTH + GAP_X;
            }
        }

        List<SqlSchema.Table> alone = tables.stream().filter(table -> !tied.contains(key(table.name()))).toList();
        if (!alone.isEmpty()) {
            double top = tied.isEmpty() ? 0 : canvasBottom() + 46;
            if (!tied.isEmpty()) {
                Label title = new Label(t("on their own"));
                title.getStyleClass().add("jv-count");
                title.relocate(0, top - 26);
                Line rule = new Line(0, top - 8, Math.max(x - GAP_X, WIDTH * 3), top - 8);
                rule.setStroke(Color.web("#22222e"));
                canvas.getChildren().addAll(rule, title);
            }
            int across = Math.max(3, (int) Math.floor((Math.max(x - GAP_X, WIDTH * 4) + GAP_Y) / (WIDTH + GAP_Y)));
            double[] heights = new double[across];
            for (int i = 0; i < alone.size(); i++) {
                int column = 0;
                for (int c = 1; c < across; c++) {
                    if (heights[c] < heights[column]) {
                        column = c;
                    }
                }
                SqlSchema.Table table = alone.get(i);
                place(table, column * (WIDTH + GAP_Y), top + heights[column]);
                heights[column] += height(table) + GAP_Y;
            }
        }

        for (SqlSchema.Table table : tables) {
            int row = 0;
            for (SqlSchema.Column column : shown(table)) {
                String target = column.target().map(SchemaView::key).orElse(null);
                if (target != null && boxes.containsKey(target)) {
                    link(table, row, target);
                }
                row++;
            }
        }
        // Lines under the boxes.
        List<Node> lines = new ArrayList<>();
        for (Link link : links) {
            lines.add(link.shape());
            lines.add(link.start());
            lines.add(link.end());
        }
        canvas.getChildren().addAll(0, lines);
        canvas.setPadding(new Insets(10));
    }

    private int depth(SqlSchema.Table table, Map<String, SqlSchema.Table> byName, Map<String, Integer> depth,
                      Set<String> walking) {
        String name = key(table.name());
        Integer known = depth.get(name);
        if (known != null) {
            return known;
        }
        if (!walking.add(name) || walking.size() > byName.size()) {
            return 0;
        }
        int most = 0;
        for (String target : table.targets()) {
            SqlSchema.Table next = byName.get(key(target));
            if (next != null && !key(target).equals(name)) {
                most = Math.max(most, depth(next, byName, depth, walking) + 1);
            }
        }
        walking.remove(name);
        depth.put(name, most);
        return most;
    }

    private double canvasBottom() {
        return boxes.values().stream().mapToDouble(box -> box.getLayoutY() + box.getPrefHeight()).max().orElse(0);
    }

    private static List<SqlSchema.Column> shown(SqlSchema.Table table) {
        // Keys first among the ones cut, so a long table never hides what ties it to the others.
        if (table.columns().size() <= MOST_COLUMNS) {
            return table.columns();
        }
        List<SqlSchema.Column> kept = new ArrayList<>(table.columns().subList(0, MOST_COLUMNS));
        for (SqlSchema.Column column : table.columns().subList(MOST_COLUMNS, table.columns().size())) {
            if (column.target().isPresent() || column.primary()) {
                kept.add(column);
            }
        }
        return kept;
    }

    private static double height(SqlSchema.Table table) {
        int rows = shown(table).size() + (table.columns().size() > shown(table).size() ? 1 : 0);
        return HEAD + rows * ROW + 8;
    }

    // A table

    private void place(SqlSchema.Table table, double x, double y) {
        Label name = new Label(table.name());
        name.getStyleClass().add("jv-key");
        Worn.style(name, "-fx-text-fill: " + KuboCard.hex(NAME) + "; -fx-font-weight: bold;");
        name.setMinWidth(0);
        name.setMaxWidth(WIDTH - 90);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label rows = new Label(table.rows() < 0 ? "" : table.rows() == 1 ? t("1 row")
                : t("{0} rows", String.format(Locale.ROOT, "%,d", table.rows()).replace(',', ' ')));
        rows.getStyleClass().add("jv-count");
        rows.setMinWidth(Region.USE_PREF_SIZE);
        HBox head = new HBox(8, name, gap, rows);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setMinHeight(HEAD - 12);
        head.setPrefHeight(HEAD - 12);
        Region rule = new Region();
        rule.setPrefHeight(1);
        rule.setMinHeight(1);
        Worn.style(rule, "-fx-background-color: #262633;");
        VBox box = new VBox(0, head, rule);
        box.setPadding(new Insets(6, 10, 4, 10));
        for (SqlSchema.Column column : shown(table)) {
            box.getChildren().add(columnRow(column));
        }
        int hidden = table.columns().size() - shown(table).size();
        if (hidden > 0) {
            Label more = new Label(t("+ {0} columns", hidden));
            more.getStyleClass().add("jv-count");
            more.setMinHeight(ROW);
            box.getChildren().add(more);
        }
        Worn.style(box, "-fx-background-color: #08080d; -fx-border-color: #262633; -fx-border-width: 1;");
        box.setPrefSize(WIDTH, height(table));
        box.setMinSize(WIDTH, height(table));
        box.setMaxSize(WIDTH, height(table));
        box.relocate(x, y);
        box.setCursor(javafx.scene.Cursor.HAND);
        String key = key(table.name());
        box.setOnMouseClicked(event -> {
            pick(key.equals(picked) ? null : key);
            event.consume();
        });
        Tips.later(box, tip(table));
        boxes.put(key, box);
        canvas.getChildren().add(box);
    }

    private String tip(SqlSchema.Table table) {
        List<String> lines = new ArrayList<>();
        lines.add(table.name());
        List<String> keys = table.keys().stream().map(SqlSchema.Column::name).toList();
        if (!keys.isEmpty()) {
            lines.add(t("key") + "  " + String.join(", ", keys));
        }
        if (!table.targets().isEmpty()) {
            lines.add(t("points at") + "  " + String.join(", ", table.targets()));
        }
        List<String> from = schema.tables().stream()
                .filter(other -> other.targets().stream().anyMatch(target -> target.equalsIgnoreCase(table.name())))
                .map(SqlSchema.Table::name).toList();
        if (!from.isEmpty()) {
            lines.add(t("pointed at by") + "  " + String.join(", ", from));
        }
        return String.join("\n", lines);
    }

    private static HBox columnRow(SqlSchema.Column column) {
        Label mark = new Label(column.primary() ? "key" : column.target().isPresent() ? "→" : column.unique()
                ? "uniq" : "");
        mark.getStyleClass().add("jv-count");
        mark.setMinWidth(30);
        mark.setPrefWidth(30);
        if (column.primary()) {
            Worn.style(mark, "-fx-text-fill: " + KuboCard.hex(KEY) + ";");
        } else if (column.target().isPresent()) {
            Worn.style(mark, "-fx-text-fill: " + KuboCard.hex(LINE) + ";");
        }
        Label name = new Label(column.name());
        name.getStyleClass().add(column.primary() ? "jv-number" : "jv-plain");
        name.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        String said = column.target().map(target -> "→ " + target).orElse(column.type())
                + (column.notNull() || column.primary() ? "" : " ?");
        Label type = new Label(said);
        type.getStyleClass().add(column.target().isPresent() ? "jv-bool" : "jv-count");
        type.setMinWidth(0);
        type.setMaxWidth(110);
        HBox row = new HBox(4, mark, name, gap, type);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinHeight(ROW);
        row.setPrefHeight(ROW);
        row.setMaxHeight(ROW);
        row.setUserData(column);
        return row;
    }

    // Lines

    private void link(SqlSchema.Table from, int row, String target) {
        VBox source = boxes.get(key(from.name()));
        VBox goal = boxes.get(target);
        double sy = source.getLayoutY() + 6 + HEAD - 12 + 1 + row * ROW + ROW / 2;
        double gy = goal.getLayoutY() + 6 + (HEAD - 12) / 2;
        boolean goalLeft = goal.getLayoutX() + WIDTH / 2 < source.getLayoutX() + WIDTH / 2;
        double sx = goalLeft ? source.getLayoutX() : source.getLayoutX() + WIDTH;
        double gx = goalLeft ? goal.getLayoutX() + WIDTH : goal.getLayoutX();
        Node shape;
        if (source == goal) {
            // A table pointing at itself: a loop on its right edge.
            double right = source.getLayoutX() + WIDTH;
            CubicCurve loop = new CubicCurve(right, sy, right + 40, sy, right + 40, gy, right, gy);
            shape = style(loop);
            sx = right;
            gx = right;
        } else if (Math.abs(sx - gx) < 1 && goal.getLayoutX() == source.getLayoutX()) {
            double left = source.getLayoutX();
            CubicCurve side = new CubicCurve(left, sy, left - 44, sy, left - 44, gy, left, gy);
            shape = style(side);
            sx = left;
            gx = left;
        } else {
            double pull = Math.max(40, Math.abs(gx - sx) / 2);
            double direction = goalLeft ? -1 : 1;
            CubicCurve curve = new CubicCurve(sx, sy, sx + direction * pull, sy, gx - direction * pull, gy, gx, gy);
            shape = style(curve);
        }
        Circle start = new Circle(sx, sy, 2, LINE);
        Circle end = new Circle(gx, gy, 2.6, Color.TRANSPARENT);
        end.setStroke(LINE);
        end.setStrokeWidth(1);
        links.add(new Link(key(from.name()), target, shape, start, end));
    }

    private static CubicCurve style(CubicCurve curve) {
        curve.setFill(null);
        curve.setStroke(LINE);
        curve.setStrokeWidth(1);
        curve.setOpacity(0.55);
        curve.setMouseTransparent(true);
        return curve;
    }

    // Picking and finding

    private void pick(String key) {
        picked = key;
        light();
    }

    private void light() {
        String query = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        Set<String> near = new HashSet<>();
        if (picked != null) {
            near.add(picked);
            for (Link link : links) {
                if (link.from().equals(picked)) {
                    near.add(link.to());
                }
                if (link.to().equals(picked)) {
                    near.add(link.from());
                }
            }
        }
        for (Map.Entry<String, VBox> entry : boxes.entrySet()) {
            VBox box = entry.getValue();
            boolean found = query.isEmpty() || entry.getKey().contains(query) || box.getChildren().stream()
                    .anyMatch(child -> child.getUserData() instanceof SqlSchema.Column column
                            && column.name().toLowerCase(Locale.ROOT).contains(query));
            boolean shown = found && (picked == null || near.contains(entry.getKey()));
            box.setOpacity(shown ? 1 : 0.22);
            Worn.style(box, "-fx-background-color: #08080d; -fx-border-width: 1; -fx-border-color: "
                    + (entry.getKey().equals(picked) ? "#d8d8e2" : "#262633") + ";");
            for (Node child : box.getChildren()) {
                if (child.getUserData() instanceof SqlSchema.Column column) {
                    boolean hit = !query.isEmpty() && column.name().toLowerCase(Locale.ROOT).contains(query);
                    Worn.style(child, hit ? "-fx-background-color: rgba(255, 179, 71, 0.18);" : "");
                }
            }
        }
        for (Link link : links) {
            boolean lit = picked != null && (link.from().equals(picked) || link.to().equals(picked));
            double opacity = picked == null && query.isEmpty() ? 0.55 : lit ? 1 : 0.08;
            link.shape().setOpacity(opacity);
            link.start().setOpacity(opacity);
            link.end().setOpacity(opacity);
        }
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
