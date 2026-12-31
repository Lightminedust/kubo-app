package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db;
import com.kubo.databases.mongo.MongoAsk;
import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.MongoTalk.Effort;
import com.kubo.databases.mongo.Shape;
import com.kubo.databases.mongo.Shape.Field;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.databases.sql.Grid;
import com.kubo.ui.databases.sql.Pick;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** The documents of a collection: what is looked for, in which order, what that costs the server, and the documents, as sheets or as a table. */
final class PapersPane extends VBox {

    interface Hands {
        void look(String text);

        /** @param path empty for the order they are kept in */
        void sort(String path, boolean down);

        void pick(int which);

        void follow(Shape.Link link, Object value);

        void more();

        void add();

        /** What would make it easier for the server. */
        void index(List<String> fields);
    }

    private static final int WIDE = 40;

    private final TextField find = new TextField();
    private final Label many = Sheet.quiet("");
    private final HBox order = new HBox(6);
    private final Button papersWord = new Button(t("sheets"));
    private final Button tableWord = new Button(Words.context("mongo", "table"));
    private final Button add;
    private final Label asked = new Label();
    private final Label cost = new Label();
    private final Button cure = new Button();
    private final HBox told;
    private final Papers papers = new Papers();
    private final Grid grid = new Grid();
    private Hands hands;
    private boolean table;
    private Shape shape = Shape.NONE;
    private List<Map<String, Object>> documents = List.of();
    private List<Shape.Link> links = List.of();
    private String sort = "";
    private boolean down;
    private boolean more;

    PapersPane() {
        super(9);
        find.getStyleClass().addAll("kfield", "yard-find");
        find.setPromptText(t("words, total > 100, or { a question }"));
        find.setMinWidth(120);
        find.setPrefWidth(310);
        HBox.setHgrow(find, Priority.ALWAYS);
        find.setMaxWidth(430);
        find.setOnAction(event -> hands.look(find.getText().strip()));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE && !find.getText().isEmpty()) {
                find.clear();
                hands.look("");
                event.consume();
            }
        });
        add = chip("+  " + t("a document"), MapSigns.GREEN, () -> hands.add());
        for (Button one : List.of(papersWord, tableWord)) {
            one.setMnemonicParsing(false);
            one.setMinWidth(Region.USE_PREF_SIZE);
            one.setFocusTraversable(false);
        }
        papersWord.setOnAction(event -> as(false));
        tableWord.setOnAction(event -> as(true));
        order.setAlignment(Pos.CENTER_LEFT);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.SOMETIMES);
        HBox ways = new HBox(papersWord, tableWord);
        ways.setAlignment(Pos.CENTER);
        HBox head = new HBox(12, find, many, gap, order, ways, add);
        head.setAlignment(Pos.CENTER_LEFT);
        asked.getStyleClass().add("bench-line-said");
        asked.setMnemonicParsing(false);
        asked.setMinWidth(0);
        asked.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(asked, Priority.ALWAYS);
        cost.getStyleClass().add("bench-line-said");
        cost.setMinWidth(Region.USE_PREF_SIZE);
        told = new HBox(12, asked, cost, cure);
        told.setAlignment(Pos.CENTER_LEFT);
        told.setMinHeight(24);
        Sheet.show(told, false);
        StackPane both = new StackPane(papers, grid);
        both.setMinSize(0, 0);
        VBox.setVgrow(both, Priority.ALWAYS);
        getChildren().setAll(head, told, both);
        setMinSize(0, 0);
        as(false);
    }

    private static Button chip(String words, Color ink, Runnable act) {
        Button chip = new Button(words);
        chip.setOnAction(event -> act.run());
        return tint(chip, ink);
    }

    private static Button tint(Button chip, Color ink) {
        chip.getStyleClass().setAll("button", "bench-chip");
        chip.setMnemonicParsing(false);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        Worn.style(chip, "-fx-text-fill: " + KuboCard.hex(ink) + "; -fx-border-color: " + KuboCard.hex(ink) + "; -fx-background-color: "
                + KuboCard.rgba(ink, 0.12) + ";");
        return chip;
    }

    void setHands(Hands hands, Consumer<String> clip) {
        this.hands = hands;
        papers.setHands(new Papers.Hands() {
            @Override
            public void pick(int which) {
                hands.pick(which);
            }

            @Override
            public void follow(Shape.Link link, Object value) {
                hands.follow(link, value);
            }

            @Override
            public void more() {
                hands.more();
            }
        });
        grid.setHands(new Grid.Hands() {
            @Override
            public void pick(int row, int column) {
                hands.pick(row);
            }

            @Override
            public void change(int row, int column) {
                hands.pick(row);
            }

            @Override
            public void sort(Grid.Head head) {
                boolean same = head.name().equals(sort);
                hands.sort(same && down ? "" : head.name(), same);
            }

            @Override
            public void follow(Scheme.Link link, String value) {
                for (Shape.Link one : links) {
                    if (one.path().equals(link.name())) {
                        documents.stream().map(its -> its.get(one.path())).filter(its -> MongoPaper.said(its).equals(value)).findFirst()
                                .ifPresent(its -> hands.follow(one, its));
                    }
                }
            }

            @Override
            public void more() {
                hands.more();
            }
        }, clip);
    }

    private void as(boolean table) {
        this.table = table;
        papersWord.getStyleClass().setAll("button", table ? "bench-tab" : "bench-tab-on");
        tableWord.getStyleClass().setAll("button", table ? "bench-tab-on" : "bench-tab");
        Sheet.show(papers, !table);
        Sheet.show(grid, table);
        fill(false);
    }

    /** @param count minus the most that were counted when there are more, null while it is not known */
    void show(Shape shape, List<Map<String, Object>> documents, List<Shape.Link> links, String text, String sort, boolean down, boolean more,
            Long count,
            boolean writable, boolean fresh) {
        this.shape = shape;
        this.documents = documents;
        this.links = links;
        this.sort = sort;
        this.down = down;
        this.more = more;
        if (!find.isFocused() || fresh) {
            find.setText(text);
        }
        many.setText(count == null || count < 0 ? "" : MongoWords.documents(count));
        Worn.style(many, "");
        Sheet.show(add, writable);
        order();
        fill(fresh);
    }

    private void order() {
        List<String> all = new ArrayList<>(List.of("", "_id"));
        shape.every().stream().filter(one -> one.inside().isEmpty() && !one.path().equals("_id") && !one.path().contains("*")).limit(40)
                .map(Field::path)
                .forEach(all::add);
        if (!all.contains(sort)) {
            all.add(sort);
        }
        Pick pick = new Pick(all, sort, t("as they are kept"), its -> hands.sort(its, its.equals("_id") || kind(its).equals("date")));
        pick.setMaxWidth(170);
        order.getChildren().setAll(Sheet.quiet(t("by")), pick);
        if (!sort.isEmpty()) {
            Button way = new Button(down ? "\u2193" : "\u2191");
            way.getStyleClass().setAll("button", "bench-word");
            way.setMinWidth(Region.USE_PREF_SIZE);
            way.setOnAction(event -> hands.sort(sort, !down));
            order.getChildren().add(way);
        }
    }

    private String kind(String path) {
        Field its = shape.at(path);
        return its == null ? "" : its.kind();
    }

    private void fill(boolean fresh) {
        if (!table) {
            papers.show(documents, links, more, fresh);
            return;
        }
        Set<String> names = new LinkedHashSet<>(List.of("_id"));
        shape.fields().stream().filter(one -> !one.name().equals("*")).map(Field::name).forEach(names::add);
        documents.forEach(one -> names.addAll(one.keySet()));
        List<Grid.Head> heads = names.stream().limit(WIDE).map(name -> {
            String kind = kind(name);
            boolean figure = List.of("int", "long", "double", "decimal").contains(kind);
            Shape.Link link = links.stream().filter(one -> one.path().equals(name)).findFirst().orElse(null);
            return new Grid.Head(name, kind, figure ? new Column(name, "int", false, "", Made.NO, "", List.of()) : null, link == null ? null
                    : new Scheme.Link(name, List.of(name), "", link.to(), List.of("_id"), ""), name.equals("_id"));
        }).toList();
        List<List<String>> rows = documents.stream().map(one -> heads.stream().map(head -> {
            if (!one.containsKey(head.name())) {
                return "";
            }
            Object value = one.get(head.name());
            String said = value instanceof Map<?, ?> || value instanceof List<?> || value instanceof java.time.Instant ? MongoWords.said(value)
                    : value == null ? null : MongoPaper.said(value);
            return said != null && said.length() > 300 ? said.substring(0, 300) : said;
        }).toList()).toList();
        grid.show(heads, rows, sort, down, more, fresh);
    }

    void picked(int which) {
        if (which < 0) {
            grid.leave();
        }
        papers.pick(which);
    }

    /** What it was asked, and what that cost. Empty words when all of it is shown. */
    void told(String words, Effort effort, List<String> fields) {
        asked.setText(words);
        Worn.style(cost, "");
        String said = "";
        boolean heavy = effort != null && effort.heavy();
        if (effort != null) {
            said = heavy && effort.sorted() && !effort.index().isEmpty() ? t("sorts {0} documents by hand", DataWords.many(effort.read()))
                    : heavy ? t("reads {0} documents to give {1}", DataWords.many(effort.read()), DataWords.many(effort.given()))
                    : effort.index().isEmpty() ? t("without an index") + "  \u00b7  " + effort.millis() + " ms"
                    : t("by the index {0}", effort.index()) + "  \u00b7  " + effort.millis() + " ms";
            Worn.style(cost, "-fx-text-fill: " + KuboCard.hex(heavy ? MapSigns.AMBER : effort.index().isEmpty() ? MapSigns.MUTED : MapSigns.GREEN)
                    + ";");
        }
        cost.setText(said);
        tint(cure, MapSigns.AMBER);
        cure.setText(t("index on {0}", String.join(", ", fields)));
        cure.setOnAction(event -> hands.index(fields));
        Sheet.show(cure, heavy && !fields.isEmpty());
        Sheet.show(told, !words.isEmpty());
    }

    /** The question cannot be read, or was refused. */
    void wrong(String why) {
        asked.setText(why);
        cost.setText("");
        Sheet.show(cure, false);
        Sheet.show(told, true);
        Worn.style(asked, "-fx-text-fill: " + KuboCard.hex(FineSigns.FAULT) + ";");
    }

    void right() {
        Worn.style(asked, "");
    }

    String text() {
        return find.getText().strip();
    }

    Papers papers() {
        return papers;
    }

    Grid grid() {
        return grid;
    }

    void table(boolean on) {
        as(on);
    }

    TextField find() {
        return find;
    }

    /** Whether a name is hidden wherever it is shown. */
    static boolean secret(String name) {
        return Db.secret(name.substring(name.lastIndexOf('.') + 1));
    }

    static Map<String, Object> keys(List<String> fields) {
        Map<String, Object> all = new LinkedHashMap<>();
        fields.forEach(one -> all.put(one, 1));
        return all;
    }

    static List<String> wanted(Map<String, Object> filter, Map<String, Object> sort) {
        return MongoAsk.fields(filter, sort).stream().filter(one -> !one.equals("_id")).limit(4).toList();
    }
}
