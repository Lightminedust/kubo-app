package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.MappingIterator;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A file shown for what it holds rather than as text: JSON and YAML as a tree that folds, values coloured by what
 * they are; CSV as columns and rows; .env, .ini and .properties as names and values, with the secrets hidden until
 * asked for. The same text stays one click away for editing.
 *
 * <p>What cannot be read is said, with where it stopped, instead of shown wrong.
 */
public final class StructuredView extends VBox {

    /** What a file can be shown as. */
    public enum Format {
        JSON("json"), JSONL("json lines"), YAML("yaml"), CSV("csv"), TSV("tsv"), KEYS("settings"),
        SQL("sql"), PEM("certificate"), SSH("ssh keys"), SQLITE("sqlite");

        private final String word;

        Format(String word) {
            this.word = word;
        }

        public String word() {
            return t(word);
        }
    }

    /** Past this many rows the tree stops drawing and says how many more there are. */
    private static final int MOST_ROWS = 4000;
    private static final int MOST_TABLE_ROWS = 1000;
    /** A password inside an address: postgres://user:password@host. */
    private static final Pattern CREDENTIALS = Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*://[^:/@\\s]+:)[^@\\s]+@");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final Pattern NUMBER = Pattern.compile("-?\\d+([.,]\\d+)?([eE][-+]?\\d+)?%?");
    private static final Pattern SECRET = Pattern.compile("(?i).*(pass|secret|token|key|credential|private|auth|"
            + "salt|cookie|dsn).*");

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS, JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();
    private static final YAMLMapper YAML = new YAMLMapper();

    private final TextField search = new TextField();
    private final VBox rows = new VBox(0);
    private final Label where = new Label();
    private final Label summary = new Label();
    private final Format format;

    private JsonNode root;
    private final Set<String> open = new HashSet<>();
    private String picked;
    private int drawn;
    private List<List<String>> table = List.of();
    private List<Line> lines = List.of();
    private final Set<Integer> revealed = new HashSet<>();

    /** The format a file's name says it is, if Kubo can show it. */
    public static Optional<Format> formatOf(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        String name = fileName.toLowerCase(Locale.ROOT);
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        if (name.endsWith(".sql")) {
            return Optional.of(Format.SQL);
        }
        if (name.endsWith(".db") || name.endsWith(".sqlite") || name.endsWith(".sqlite3") || name.endsWith(".db3")) {
            return Optional.of(Format.SQLITE);
        }
        if (name.endsWith(".pem") || name.endsWith(".crt") || name.endsWith(".cer") || name.endsWith(".key")
                || name.endsWith(".csr") || name.matches("id_(rsa|ed25519|ecdsa|dsa)(_[a-z0-9_.-]+)?")
                && !name.endsWith(".pub")) {
            return Optional.of(Format.PEM);
        }
        if (name.endsWith(".pub") || name.equals("authorized_keys") || name.equals("authorized_keys2")
                || name.startsWith("known_hosts")) {
            return Optional.of(Format.SSH);
        }
        if (name.endsWith(".json") || name.endsWith(".jsonc") || name.endsWith(".geojson")
                || name.endsWith(".webmanifest") || name.endsWith(".har")) {
            return Optional.of(Format.JSON);
        }
        if (name.endsWith(".jsonl") || name.endsWith(".ndjson")) {
            return Optional.of(Format.JSONL);
        }
        if (name.endsWith(".yml") || name.endsWith(".yaml")) {
            return Optional.of(Format.YAML);
        }
        if (name.endsWith(".csv")) {
            return Optional.of(Format.CSV);
        }
        if (name.endsWith(".tsv")) {
            return Optional.of(Format.TSV);
        }
        if (name.equals(".env") || name.startsWith(".env.") || name.endsWith(".env") || name.endsWith(".ini")
                || name.endsWith(".properties") || name.endsWith(".cfg")) {
            return Optional.of(Format.KEYS);
        }
        return Optional.empty();
    }

    /**
     * The view of a file's text in its format: a tree, a table, a schema, a certificate. SQLite is not text and is
     * read by the server; see {@link SchemaView}.
     */
    public static Node viewOf(Format format, String text, String fileName) {
        return switch (format) {
            case SQL -> new SchemaView(com.kubo.model.files.SqlSchema.read(text), "sql");
            case PEM -> KeyFileView.pem(text);
            case SSH -> KeyFileView.ssh(text, fileName == null ? "" : fileName.substring(fileName.lastIndexOf('/') + 1));
            default -> new StructuredView(format, text);
        };
    }

    /** Whether the text is worth opening as a view rather than as text: an SQL file of queries alone is not. */
    public static boolean worthShowing(Format format, String text) {
        return switch (format) {
            case SQL -> com.kubo.model.files.SqlSchema.read(text).describesTables();
            case PEM -> com.kubo.model.files.KeyMaterial.isPem(text);
            case SSH -> !com.kubo.model.files.KeyMaterial.sshLines(text).isEmpty();
            case SQLITE -> false;
            default -> true;
        };
    }

    public StructuredView(Format format, String text) {
        super(10);
        this.format = format;
        getStyleClass().add("jv-view");
        setMinSize(0, 0);
        search.getStyleClass().add("kfind");
        search.setPromptText(format == Format.CSV || format == Format.TSV ? t("a word in a row")
                : format == Format.KEYS ? t("a name or a value") : t("a key or a value"));
        search.setPrefColumnCount(22);
        search.setMinWidth(200);
        search.textProperty().addListener((observable, before, now) -> draw());
        summary.getStyleClass().add("home-muted");
        summary.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox tools = new HBox(10, KuboCard.pill(format.word(), KuboCard.CYAN), summary, gap);
        tools.setAlignment(Pos.CENTER_LEFT);
        boolean tree = format == Format.JSON || format == Format.JSONL || format == Format.YAML;
        if (tree) {
            tools.getChildren().addAll(KuboCard.smallQuiet(t("unfold all"), () -> {
                openAll(root, "$");
                draw();
            }), KuboCard.smallQuiet(t("fold all"), () -> {
                open.clear();
                open.add("$");
                draw();
            }));
        }
        tools.getChildren().add(search);

        rows.setMinWidth(0);
        rows.setPadding(new Insets(6, 4, 6, 4));
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(format != Format.CSV && format != Format.TSV);
        scroll.getStyleClass().add("track-scroll");
        scroll.setMinHeight(0);
        VBox.setVgrow(scroll, Priority.ALWAYS);
        where.getStyleClass().add("mono-muted");
        where.setMinWidth(0);
        HBox.setHgrow(where, Priority.ALWAYS);
        where.setMaxWidth(Double.MAX_VALUE);
        Button copy = KuboCard.smallQuiet(t("copy the path"), () -> copy(picked));
        HBox bottom = new HBox(10, where, copy);
        bottom.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(tools, scroll);
        if (tree) {
            getChildren().add(bottom);
        }
        Parts.show(copy, false);
        where.textProperty().addListener((observable, before, now) -> Parts.show(copy, picked != null));

        String problem = read(text);
        if (problem != null) {
            rows.getChildren().setAll(Parts.empty(Glyph.Kind.CROSS, KuboCard.AMBER, t("this is not valid {0}", format.word()), problem));
            summary.setText("");
            return;
        }
        draw();
    }

    /** Reads the text; null when it worked, or where and why it stopped. */
    private String read(String text) {
        try {
            switch (format) {
                case JSON -> root = JSON.readTree(text);
                case JSONL -> {
                    ArrayNode all = JsonNodeFactory.instance.arrayNode();
                    int number = 0;
                    for (String line : text.split("\\R")) {
                        number++;
                        if (!line.isBlank()) {
                            try {
                                all.add(JSON.readTree(line));
                            } catch (JsonProcessingException wrong) {
                                return t("line {0} is not json: {1}", number, reason(wrong));
                            }
                        }
                    }
                    root = all;
                }
                case YAML -> {
                    List<JsonNode> documents = new ArrayList<>();
                    try (MappingIterator<JsonNode> each = YAML.readerFor(JsonNode.class).readValues(text)) {
                        while (each.hasNext()) {
                            JsonNode document = each.next();
                            if (document != null && !document.isMissingNode()) {
                                documents.add(document);
                            }
                        }
                    }
                    if (documents.size() == 1) {
                        root = documents.get(0);
                    } else {
                        ArrayNode all = JsonNodeFactory.instance.arrayNode();
                        documents.forEach(all::add);
                        root = all;
                    }
                }
                case CSV, TSV -> table = csv(text, format == Format.TSV ? '\t' : delimiter(text));
                case KEYS -> lines = keys(text);
            }
        } catch (JsonProcessingException wrong) {
            return reason(wrong);
        } catch (java.io.IOException | RuntimeException wrong) {
            // Reading YAML documents one after the other wraps the parser's complaint: unwrap it to say where.
            if (wrong.getCause() instanceof JsonProcessingException parsing) {
                return reason(parsing);
            }
            return wrong.getMessage() == null ? t("it could not be read") : Parts.lower(wrong.getMessage().split("\\R")[0]);
        }
        if ((format == Format.JSON || format == Format.YAML || format == Format.JSONL) && root == null) {
            return t("it is empty");
        }
        if (root != null) {
            open.add("$");
            boolean documents = format == Format.YAML && root.isArray() && root.size() > 1;
            openTo(root, "$", 0, format == Format.JSONL || root.isArray() && root.size() > 20 ? 1 : documents ? 3
                    : 2);
        }
        return null;
    }

    private static final Pattern WHERE = Pattern.compile("line (\\d+), column (\\d+)");

    /** Where reading stopped and why, in a line: "line 20, column 1: found character that cannot start…". */
    static String reason(JsonProcessingException wrong) {
        // The whole message: YAML's original one stops at what it was doing and leaves out what it found.
        String message = wrong.getMessage() == null ? t("unreadable") : wrong.getMessage();
        var location = wrong.getLocation();
        java.util.regex.Matcher place = WHERE.matcher(message);
        // The parser's own mark first: Jackson's location points at the token before the fault.
        String at = place.find() ? t("line {0}, column {1}: ", place.group(1), place.group(2))
                : location != null && location.getLineNr() > 0 ? t("line {0}, column {1}: ", location.getLineNr(), location.getColumnNr()) : "";
        String[] parts = message.strip().split("\\R");
        // YAML says what it was doing first ("while scanning...") and what it found on the next line.
        String first = parts.length > 1 && parts[0].startsWith("while ") ? parts[1].strip() : parts[0].strip();
        first = first.replaceFirst("\\s*at \\[Source:.*$", "").replace("\\t(TAB)", t("a tab"));
        if (first.length() > 140) {
            first = first.substring(0, 140) + "…";
        }
        return at + Parts.lower(first);
    }

    // Drawing

    private void draw() {
        rows.getChildren().clear();
        drawn = 0;
        String query = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        switch (format) {
            case JSON, JSONL, YAML -> drawTree(query);
            case CSV, TSV -> drawTable(query);
            case KEYS -> drawKeys(query);
        }
    }

    private void drawTree(String query) {
        int[] counts = new int[2];
        count(root, 0, counts);
        summary.setText((format == Format.JSONL ? t("{0} lines  ·  ", root.size()) : format == Format.YAML && root.isArray()
                && root.size() > 1 ? t("{0} documents  ·  ", root.size()) : "") + t("{0} values  ·  {1} deep", counts[0], counts[1]));
        Set<String> matches = new HashSet<>();
        if (!query.isEmpty()) {
            find(root, "$", null, query, matches);
            if (matches.isEmpty()) {
                rows.getChildren().add(Parts.muted(t("nothing matches \"{0}\"", query)));
                return;
            }
        }
        if (root.isContainerNode()) {
            children(root, "$", 0, query, matches);
        } else {
            rows.getChildren().add(treeRow(null, root, "$", 0, query, matches));
        }
        if (drawn >= MOST_ROWS) {
            rows.getChildren().add(Parts.muted(t("… cut here: fold or search")));
        }
    }

    private void children(JsonNode node, String path, int depth, String query, Set<String> matches) {
        if (node.isObject()) {
            Iterator<Map.Entry<String, JsonNode>> fields = node.properties().iterator();
            while (fields.hasNext() && drawn < MOST_ROWS) {
                Map.Entry<String, JsonNode> field = fields.next();
                String child = path + key(field.getKey());
                if (query.isEmpty() || visible(child, matches)) {
                    rows.getChildren().add(treeRow(field.getKey(), field.getValue(), child, depth, query, matches));
                    if (field.getValue().isContainerNode() && expanded(child, query, matches)) {
                        children(field.getValue(), child, depth + 1, query, matches);
                    }
                }
            }
        } else {
            for (int i = 0; i < node.size() && drawn < MOST_ROWS; i++) {
                String child = path + "[" + i + "]";
                JsonNode value = node.get(i);
                if (query.isEmpty() || visible(child, matches)) {
                    rows.getChildren().add(treeRow(String.valueOf(i), value, child, depth, query, matches));
                    if (value.isContainerNode() && expanded(child, query, matches)) {
                        children(value, child, depth + 1, query, matches);
                    }
                }
            }
        }
    }

    /** One key and its value: guides for its depth, a fold mark, the key, and the value in its colour. */
    private Node treeRow(String key, JsonNode value, String path, int depth, String query, Set<String> matches) {
        drawn++;
        HBox row = new HBox(0);
        row.getStyleClass().add("jv-row");
        row.setAlignment(Pos.CENTER_LEFT);
        for (int i = 0; i < depth; i++) {
            Region guide = new Region();
            guide.getStyleClass().add("jv-guide");
            guide.setMinWidth(18);
            guide.setPrefWidth(18);
            row.getChildren().add(guide);
        }
        boolean container = value.isContainerNode();
        boolean unfolded = container && expanded(path, query, matches);
        Label fold = new Label(container ? unfolded ? "▾" : "▸" : "");
        fold.getStyleClass().add("jv-fold");
        fold.setMinWidth(16);
        row.getChildren().add(fold);
        boolean index = key != null && path.endsWith("[" + key + "]");
        if (key != null) {
            Label name = new Label(index ? (format == Format.JSONL ? t("line {0}", Integer.parseInt(key) + 1)
                    : format == Format.YAML && depth == 0 && root.isArray() && root.size() > 1 ? t("document {0}", Integer.parseInt(key) + 1) : key) : key);
            name.getStyleClass().add(index ? "jv-index" : "jv-key");
            name.setMinWidth(Region.USE_PREF_SIZE);
            name.setMnemonicParsing(false);
            if (!query.isEmpty() && key.toLowerCase(Locale.ROOT).contains(query)) {
                name.getStyleClass().add("jv-hit");
            }
            Label colon = new Label(index ? "  " : ":  ");
            colon.getStyleClass().add("jv-punct");
            colon.setMinWidth(Region.USE_PREF_SIZE);
            row.getChildren().addAll(name, colon);
        }
        Label shown = valueLabel(value, unfolded);
        if (!query.isEmpty() && !container && value.asText("").toLowerCase(Locale.ROOT).contains(query)) {
            shown.getStyleClass().add("jv-hit");
        }
        row.getChildren().add(shown);
        if (path.equals(picked)) {
            row.getStyleClass().add("jv-picked");
        }
        row.setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY) {
                return;
            }
            picked = path;
            where.setText(path + (container ? "" : "  =  " + preview(value)));
            // A branch folds and unfolds on a click anywhere on its row; a value is only picked.
            if (container && !open.remove(path)) {
                open.add(path);
            }
            draw();
        });
        return row;
    }

    private Label valueLabel(JsonNode value, boolean unfolded) {
        Label label;
        if (value.isObject()) {
            label = new Label(unfolded ? "{ " + count(value.size(), "key") + " }" : "{ " + keysPreview(value) + " }");
            label.getStyleClass().add("jv-count");
        } else if (value.isArray()) {
            label = new Label("[ " + count(value.size(), "item") + " ]");
            label.getStyleClass().add("jv-count");
        } else if (value.isTextual()) {
            String text = value.asText();
            label = new Label("\"" + (text.length() > 240 ? text.substring(0, 240) + "…" : text) + "\"");
            label.getStyleClass().add("jv-string");
            if (text.length() > 240 || text.contains("\n")) {
                Tips.later(label, () -> {
                    Tooltip tip = new Tooltip(text.length() > 4000 ? text.substring(0, 4000) + "…" : text);
                    tip.setWrapText(true);
                    tip.setMaxWidth(640);
                    return tip;
                });
            }
        } else if (value.isNumber()) {
            label = new Label(value.asText());
            label.getStyleClass().add("jv-number");
        } else if (value.isBoolean()) {
            label = new Label(value.asText());
            label.getStyleClass().add("jv-bool");
        } else if (value.isNull()) {
            label = new Label("null");
            label.getStyleClass().add("jv-null");
        } else {
            label = new Label(value.asText());
            label.getStyleClass().add("jv-string");
        }
        label.setMinWidth(0);
        label.setMnemonicParsing(false);
        label.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        return label;
    }

    private static String keysPreview(JsonNode object) {
        List<String> names = new ArrayList<>();
        object.fieldNames().forEachRemaining(names::add);
        String joined = String.join(", ", names.subList(0, Math.min(4, names.size())));
        return names.isEmpty() ? "" : joined + (names.size() > 4 ? ", … " + t("{0} keys", names.size()) : "");
    }

    private boolean expanded(String path, String query, Set<String> matches) {
        return query.isEmpty() ? open.contains(path) : open.contains(path) || ancestorOfMatch(path, matches);
    }

    private static boolean ancestorOfMatch(String path, Set<String> matches) {
        for (String match : matches) {
            if (match.length() > path.length() && match.startsWith(path)
                    && (match.charAt(path.length()) == '.' || match.charAt(path.length()) == '[')) {
                return true;
            }
        }
        return false;
    }

    private static boolean visible(String path, Set<String> matches) {
        if (matches.contains(path) || ancestorOfMatch(path, matches)) {
            return true;
        }
        for (String match : matches) {
            if (path.startsWith(match) && path.length() > match.length()) {
                return true;
            }
        }
        return false;
    }

    private static void find(JsonNode node, String path, String key, String query, Set<String> matches) {
        if (key != null && key.toLowerCase(Locale.ROOT).contains(query)) {
            matches.add(path);
        }
        if (node.isObject()) {
            node.properties().forEach(field -> find(field.getValue(), path + key(field.getKey()),
                    field.getKey(), query, matches));
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                find(node.get(i), path + "[" + i + "]", null, query, matches);
            }
        } else if (node.asText("").toLowerCase(Locale.ROOT).contains(query)) {
            matches.add(path);
        }
    }

    private void openTo(JsonNode node, String path, int depth, int deepest) {
        if (depth >= deepest || !node.isContainerNode()) {
            return;
        }
        open.add(path);
        if (node.isObject()) {
            node.properties().forEach(field -> openTo(field.getValue(), path + key(field.getKey()), depth + 1,
                    deepest));
        } else {
            for (int i = 0; i < Math.min(node.size(), 50); i++) {
                openTo(node.get(i), path + "[" + i + "]", depth + 1, deepest);
            }
        }
    }

    private void openAll(JsonNode node, String path) {
        if (node == null || !node.isContainerNode() || open.size() > 20_000) {
            return;
        }
        open.add(path);
        if (node.isObject()) {
            node.properties().forEach(field -> openAll(field.getValue(), path + key(field.getKey())));
        } else {
            for (int i = 0; i < node.size(); i++) {
                openAll(node.get(i), path + "[" + i + "]");
            }
        }
    }

    private static void count(JsonNode node, int depth, int[] counts) {
        counts[1] = Math.max(counts[1], depth);
        if (node.isContainerNode()) {
            for (JsonNode child : node) {
                count(child, depth + 1, counts);
            }
        } else {
            counts[0]++;
        }
    }

    /** A key in a path: .name when it reads as one, ["any key"] otherwise. */
    static String key(String name) {
        return IDENTIFIER.matcher(name).matches() ? "." + name : "[\"" + name.replace("\"", "\\\"") + "\"]";
    }

    private static String preview(JsonNode value) {
        String text = value.isTextual() ? "\"" + value.asText() + "\"" : value.asText();
        return text.length() > 120 ? text.substring(0, 120) + "…" : text;
    }

    private static String count(int size, String word) {
        return switch (word) {
            case "key" -> size == 1 ? t("1 key") : t("{0} keys", size);
            case "item" -> size == 1 ? t("1 item") : t("{0} items", size);
            case "setting" -> size == 1 ? t("1 setting") : t("{0} settings", size);
            default -> size + " " + word + (size == 1 ? "" : "s");
        };
    }

    // Tables

    private void drawTable(String query) {
        if (table.isEmpty()) {
            rows.getChildren().add(Parts.muted(t("no row")));
            summary.setText("");
            return;
        }
        List<String> head = table.get(0);
        int columns = table.stream().mapToInt(List::size).max().orElse(0);
        List<List<String>> body = table.subList(1, table.size()).stream()
                .filter(row -> query.isEmpty() || row.stream().anyMatch(cell -> cell.toLowerCase(Locale.ROOT)
                        .contains(query))).toList();
        summary.setText(String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, t("%,d rows  ·  %d columns"), table.size() - 1, columns)
                + (query.isEmpty() ? "" : "  ·  " + t("{0} match", body.size())));
        double[] widths = new double[columns];
        for (List<String> row : table.subList(0, Math.min(table.size(), 400))) {
            for (int c = 0; c < row.size(); c++) {
                widths[c] = Math.max(widths[c], Math.min(340, 30 + 7.8 * row.get(c).length()));
            }
        }
        GridPane grid = new GridPane();
        grid.getStyleClass().add("jv-table");
        for (int c = 0; c < columns; c++) {
            Label cell = new Label(c < head.size() ? head.get(c) : "");
            cell.getStyleClass().add("jv-head");
            cell.setMinWidth(Math.max(60, widths[c]));
            cell.setPrefWidth(Math.max(60, widths[c]));
            grid.add(cell, c, 0);
        }
        int shown = 0;
        for (List<String> row : body) {
            if (++shown > MOST_TABLE_ROWS) {
                break;
            }
            for (int c = 0; c < columns; c++) {
                String value = c < row.size() ? row.get(c) : "";
                Label cell = new Label(value.isEmpty() ? "—" : value.length() > 200 ? value.substring(0, 200) + "…"
                        : value);
                cell.getStyleClass().add("jv-cell");
                cell.getStyleClass().add(value.isEmpty() ? "jv-null" : NUMBER.matcher(value.strip()).matches()
                        ? "jv-number" : value.equalsIgnoreCase("true") || value.equalsIgnoreCase("false")
                        ? "jv-bool" : "jv-plain");
                if (shown % 2 == 0) {
                    cell.getStyleClass().add("jv-even");
                }
                if (!query.isEmpty() && value.toLowerCase(Locale.ROOT).contains(query)) {
                    cell.getStyleClass().add("jv-hit");
                }
                cell.setMinWidth(Math.max(60, widths[c]));
                cell.setPrefWidth(Math.max(60, widths[c]));
                cell.setMaxWidth(Math.max(60, widths[c]));
                if (NUMBER.matcher(value.strip()).matches()) {
                    cell.setAlignment(Pos.CENTER_RIGHT);
                }
                grid.add(cell, c, shown);
            }
        }
        rows.getChildren().add(grid);
        if (body.size() > MOST_TABLE_ROWS) {
            rows.getChildren().add(Parts.muted(String.format(com.kubo.i18n.Words.french() ? Locale.FRANCE : Locale.ROOT, t("… %,d more rows"),
                    body.size() - MOST_TABLE_ROWS)));
        }
    }

    /** The separator a .csv uses: commas, or semicolons where a comma is the decimal mark. */
    static char delimiter(String text) {
        String first = text.lines().findFirst().orElse("");
        long commas = first.chars().filter(c -> c == ',').count();
        long semicolons = first.chars().filter(c -> c == ';').count();
        return semicolons > commas ? ';' : ',';
    }

    /** Rows and cells, quotes and doubled quotes and line breaks inside quotes included. */
    static List<List<String>> csv(String text, char separator) {
        List<List<String>> table = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '"') {
                        cell.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    cell.append(c);
                }
            } else if (c == '"' && cell.isEmpty()) {
                quoted = true;
            } else if (c == separator) {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                row.add(cell.toString());
                cell.setLength(0);
                if (!(row.size() == 1 && row.get(0).isEmpty())) {
                    table.add(row);
                }
                row = new ArrayList<>();
            } else {
                cell.append(c);
            }
        }
        if (!cell.isEmpty() || !row.isEmpty()) {
            row.add(cell.toString());
            table.add(row);
        }
        return table;
    }

    // Names and values

    /** One line of a settings file. */
    record Line(Kind kind, String key, String value, String text) {
        enum Kind { SECTION, PAIR, COMMENT, OTHER }
    }

    static List<Line> keys(String text) {
        List<Line> lines = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("#") || line.startsWith(";") || line.startsWith("!")) {
                lines.add(new Line(Line.Kind.COMMENT, "", "", line.substring(1).strip()));
            } else if (line.startsWith("[") && line.endsWith("]")) {
                lines.add(new Line(Line.Kind.SECTION, line.substring(1, line.length() - 1).strip(), "", line));
            } else {
                String body = line.startsWith("export ") ? line.substring(7).strip() : line;
                int equals = body.indexOf('=');
                int colon = body.indexOf(':');
                int at = equals < 0 ? colon : colon < 0 ? equals : Math.min(equals, colon);
                if (at > 0) {
                    String value = body.substring(at + 1).strip();
                    if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                            || value.startsWith("'") && value.endsWith("'"))) {
                        value = value.substring(1, value.length() - 1);
                    }
                    lines.add(new Line(Line.Kind.PAIR, body.substring(0, at).strip(), value, line));
                } else {
                    lines.add(new Line(Line.Kind.OTHER, "", "", line));
                }
            }
        }
        return lines;
    }

    static boolean secret(String key) {
        return SECRET.matcher(key).matches();
    }

    private void drawKeys(String query) {
        long pairs = lines.stream().filter(line -> line.kind() == Line.Kind.PAIR).count();
        long secrets = lines.stream().filter(line -> line.kind() == Line.Kind.PAIR && (secret(line.key())
                || CREDENTIALS.matcher(line.value()).find())).count();
        summary.setText(count((int) pairs, "setting") + (secrets == 0 ? "" : "  ·  " + t("{0} hidden", secrets)));
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            if (!query.isEmpty() && !(line.key() + " " + line.value() + " " + line.text()).toLowerCase(Locale.ROOT)
                    .contains(query)) {
                continue;
            }
            int number = i;
            HBox row = new HBox(0);
            row.getStyleClass().add("jv-row");
            row.setAlignment(Pos.CENTER_LEFT);
            switch (line.kind()) {
                case SECTION -> {
                    Label name = new Label(line.key());
                    name.getStyleClass().add("jv-section");
                    row.getChildren().add(name);
                    row.setPadding(new Insets(10, 4, 3, 4));
                }
                case COMMENT -> {
                    Label comment = new Label(line.text());
                    comment.getStyleClass().add("jv-comment");
                    comment.setMinWidth(0);
                    row.getChildren().add(comment);
                }
                case OTHER -> {
                    Label other = new Label(line.text());
                    other.getStyleClass().add("jv-plain");
                    row.getChildren().add(other);
                }
                case PAIR -> {
                    Label name = new Label(line.key());
                    name.getStyleClass().add("jv-key");
                    name.setMinWidth(220);
                    name.setPrefWidth(220);
                    Label equals = new Label("=  ");
                    equals.getStyleClass().add("jv-punct");
                    boolean secretKey = secret(line.key());
                    boolean hasCredentials = CREDENTIALS.matcher(line.value()).find();
                    boolean hidden = (secretKey || hasCredentials) && !revealed.contains(number);
                    String shownValue = !hidden ? line.value() : secretKey ? "••••••••"
                            : CREDENTIALS.matcher(line.value()).replaceFirst("$1••••••@");
                    Label value = new Label(shownValue.isEmpty() ? t("empty") : shownValue);
                    value.getStyleClass().add(line.value().isEmpty() ? "jv-null" : hidden && secretKey ? "jv-count"
                            : NUMBER.matcher(line.value()).matches() ? "jv-number"
                            : line.value().equalsIgnoreCase("true") || line.value().equalsIgnoreCase("false")
                            ? "jv-bool" : "jv-string");
                    value.setMinWidth(0);
                    HBox.setHgrow(value, Priority.ALWAYS);
                    row.getChildren().addAll(name, equals, value);
                    if ((secretKey || hasCredentials) && !line.value().isEmpty()) {
                        Button eye = KuboCard.smallQuiet(hidden ? t("show") : t("hide"), () -> {
                            if (!revealed.remove(number)) {
                                revealed.add(number);
                            }
                            draw();
                        });
                        HBox.setMargin(eye, new Insets(0, 0, 0, 12));
                        row.getChildren().add(eye);
                    }
                    if (!query.isEmpty() && line.key().toLowerCase(Locale.ROOT).contains(query)) {
                        name.getStyleClass().add("jv-hit");
                    }
                }
            }
            rows.getChildren().add(row);
        }
        if (rows.getChildren().isEmpty()) {
            rows.getChildren().add(Parts.muted(query.isEmpty() ? t("no setting in this file")
                    : t("nothing matches \"{0}\"", query)));
        }
    }

    private static void copy(String text) {
        if (text == null) {
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
