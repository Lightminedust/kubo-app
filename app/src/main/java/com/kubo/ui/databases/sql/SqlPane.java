package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Link;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlAnswer;
import com.kubo.databases.sql.SqlHints;
import com.kubo.databases.sql.SqlHints.Wrong;
import com.kubo.databases.sql.SqlPaper;
import com.kubo.databases.sql.SqlPlan;
import com.kubo.databases.sql.SqlText;
import com.kubo.databases.sql.SqlText.Act;
import com.kubo.databases.sql.SqlText.Statement;
import com.kubo.i18n.Words;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Waiting;
import com.kubo.ui.files.YamlPane;
import com.kubo.ui.look.Worn;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/** Where queries are written: the text with what fits in it, what they brought under it, and what is held until somebody keeps it. */
final class SqlPane extends VBox {

    interface Hands {
        /** One after the other, until one is refused. */
        void run(List<Statement> statements);

        /** @param measured it is done for good to be timed, and taken back */
        void plan(Statement statement, boolean measured);

        void stop();

        void settle(boolean keep);

        /** What the last question brings, all of it. */
        void write(SqlPaper.Kind kind);
    }

    private final Engine engine;
    private final Supplier<Scheme> scheme;
    private final SqlInsight insight;
    private final YamlPane editor;
    private final Button run = new Button();
    private final Button every = Sheet.link("", () -> send(true));
    private final Button how = Sheet.link(t("how it goes about it"), this::how);
    private final Button stop = Sheet.link(Words.context("verb", "stop"), this::stop);
    private final Button measured = Sheet.link(t("run it to measure"), this::measure);
    private final Label state = new Label();
    private final Label held = new Label();
    private final HBox holding;
    private final HBox papers;
    private final HBox brought;
    private final StackPane below = new StackPane();
    private final Waiting waiting = new Waiting();
    private Runnable over = () -> { };
    private final Grid grid = new Grid();
    private final PlanMap map = new PlanMap();
    private final Label words = new Label();
    private Hands hands;
    private String text = "";
    private Wrong refused;
    private Statement planned;
    private boolean busy;

    SqlPane(Engine engine, Supplier<Scheme> scheme) {
        super(0);
        this.engine = engine;
        this.scheme = scheme;
        insight = new SqlInsight(engine, scheme, this::cure);
        editor = new YamlPane(insight, this::typed);
        editor.setOnLine(line -> buttons());
        run.getStyleClass().addAll("kprimary", "bench-apply");
        run.setMnemonicParsing(false);
        run.setMinWidth(Region.USE_PREF_SIZE);
        run.setOnAction(event -> send(false));
        HBox foot = new HBox(16, Sheet.quiet("ctrl  +  " + Words.context("redis", "enter")), gap(), stop, how, every, run);
        foot.setAlignment(Pos.CENTER_RIGHT);
        foot.getStyleClass().add("bench-foot");
        foot.setMinHeight(46);

        held.getStyleClass().add("bench-line-said");
        Worn.style(held, "-fx-text-fill: " + KuboCard.hex(MapSigns.AMBER) + ";");
        held.setMinWidth(0);
        Button keep = new Button(t("keep"));
        keep.getStyleClass().setAll("button", "bench-chip");
        keep.setMnemonicParsing(false);
        keep.setMinWidth(Region.USE_PREF_SIZE);
        String ink = KuboCard.hex(MapSigns.GREEN);
        Worn.style(keep, "-fx-text-fill: " + ink + "; -fx-border-color: " + ink + "; -fx-background-color: " + KuboCard.rgba(MapSigns.GREEN, 0.12)
                + ";");
        keep.setOnAction(event -> hands.settle(true));
        holding = new HBox(14, held, gap(), Sheet.link(Words.context("sql", "take it back"), () -> hands.settle(false)), keep);
        holding.setAlignment(Pos.CENTER_LEFT);
        holding.setMinHeight(38);

        state.getStyleClass().add("bench-count");
        Worn.style(state, "-fx-text-fill: #a9abbd;");
        state.setMinWidth(0);
        papers = new HBox(14, Sheet.quiet(t("export")), Sheet.link("csv", () -> hands.write(SqlPaper.Kind.CSV)), Sheet.link("json", () ->
                hands.write(SqlPaper.Kind.JSON)), Sheet.link("sql", () -> hands.write(SqlPaper.Kind.SQL)));
        papers.setAlignment(Pos.CENTER_RIGHT);
        brought = new HBox(16, state, gap(), measured, papers);
        brought.setAlignment(Pos.CENTER_LEFT);
        brought.setMinHeight(34);

        words.getStyleClass().add("bench-line-said");
        words.setWrapText(true);
        words.setMinWidth(0);
        StackPane.setAlignment(words, Pos.TOP_LEFT);
        grid.still();
        below.getChildren().setAll(grid, map, words, waiting);
        below.setMinSize(0, 0);
        VBox.setVgrow(editor, Priority.ALWAYS);
        VBox.setVgrow(below, Priority.ALWAYS);
        editor.setMinHeight(130);
        getChildren().addAll(editor, foot, holding, brought, below);
        setMinSize(0, 0);
        holds("");
        empty();
        buttons();
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && event.isControlDown()) {
                send(event.isShiftDown());
                event.consume();
            }
        });
    }

    private static Region gap() {
        Region its = new Region();
        HBox.setHgrow(its, Priority.ALWAYS);
        return its;
    }

    void setHands(Hands hands, Consumer<String> clip, BiConsumer<Table, List<String>> index) {
        this.hands = hands;
        map.setHands(index);
        grid.setHands(new Grid.Hands() {
            @Override
            public void pick(int row, int column) {
            }

            @Override
            public void change(int row, int column) {
            }

            @Override
            public void sort(Grid.Head head) {
            }

            @Override
            public void follow(Link link, String value) {
            }

            @Override
            public void more() {
            }
        }, clip);
    }

    // The text

    private void typed(String now) {
        text = now;
        refused = null;
        insight.read(now, null);
        editor.told();
        buttons();
    }

    /** The tables were read again: what was unknown may be there. */
    void known() {
        insight.read(text, refused);
        editor.told();
    }

    String text() {
        editor.rest(this::typed);
        return text;
    }

    void text(String its) {
        editor.text(its);
        typed(its);
    }

    /** One more query under those there are, ready to be sent. */
    void put(String query) {
        editor.rest(this::typed);
        String its = query.strip() + (query.strip().endsWith(";") ? "" : ";") + "\n";
        int there = text.indexOf(query.strip());
        if (there < 0) {
            there = text.isBlank() ? 0 : text.stripTrailing().length() + 2;
            text(text.isBlank() ? its : text.stripTrailing() + "\n\n" + its);
        }
        editor.go((int) text.substring(0, there).chars().filter(one -> one == '\n').count() + 1);
        buttons();
    }

    void name(String name) {
        editor.insert(name);
    }

    private void cure(Wrong wrong) {
        if (wrong.from() >= 0 && wrong.to() <= text.length()) {
            String now = text.substring(0, wrong.from()) + wrong.instead() + text.substring(wrong.to());
            text(now);
            editor.go(line(now, wrong.from()));
        }
    }

    private List<Statement> statements() {
        editor.rest(this::typed);
        return SqlText.statements(engine, text);
    }

    private void buttons() {
        List<Statement> all = SqlText.statements(engine, text);
        Statement its = SqlText.at(all, editor.caret());
        Act act = its == null ? Act.READ : its.act();
        run.setText(act == Act.DROP ? t("run it, it takes away") : act == Act.READ || act == Act.SESSION ? t("run") : t("run it, it changes"));
        run.setDisable(busy || its == null);
        every.setText(t("run all {0}", all.size()));
        Sheet.show(every, all.size() > 1 && !busy);
        Sheet.show(how, its != null && !busy && (act == Act.READ && !SqlText.unfinished(its.tokens()).isEmpty() ? false : explained(its)));
        Sheet.show(stop, busy);
    }

    private static boolean explained(Statement its) {
        return its.tokens().stream().findFirst().filter(one -> List.of("select", "with", "update", "delete", "insert").stream().anyMatch(one::is))
                .isPresent();
    }

    private void send(boolean all) {
        if (busy || hands == null) {
            return;
        }
        List<Statement> its = statements();
        Statement one = SqlText.at(its, editor.caret());
        List<Statement> sent = all ? its : one == null ? List.of() : List.of(one);
        for (Statement each : sent) {
            String wrong = SqlText.unfinished(each.tokens());
            if (!wrong.isEmpty()) {
                words(wrong, true);
                editor.go(insight.faults().isEmpty() ? 1 : insight.faults().get(0).line());
                return;
            }
        }
        if (!sent.isEmpty()) {
            hands.run(sent);
        }
    }

    private void how() {
        Statement its = SqlText.at(statements(), editor.caret());
        if (its != null && hands != null) {
            hands.plan(its, false);
        }
    }

    private void stop() {
        hands.stop();
    }

    private void measure() {
        hands.plan(planned, true);
    }

    // What came of it

    void busy(boolean on) {
        busy = on;
        measured.setDisable(on);
        buttons();
        over.run();
        if (on) {
            // What comes takes the place of what was there: that is where it is waited for.
            if (!below.isVisible() || words.isVisible()) {
                see(waiting);
            }
            over = waiting.over(t("asking"), "", null);
        }
    }

    private void see(Node its) {
        for (Node one : List.of(grid, map, words)) {
            Sheet.show(one, one == its);
        }
        // What was brought takes the room; the text keeps what it needs.
        boolean large = its == grid || its == map || its == waiting;
        VBox.setVgrow(editor, large ? Priority.NEVER : Priority.ALWAYS);
        VBox.setVgrow(below, large ? Priority.ALWAYS : Priority.NEVER);
        editor.setPrefHeight(large ? Math.max(150, Math.min(250, 66 + 19 * Math.min(10, text.lines().count()))) : Region.USE_COMPUTED_SIZE);
        Sheet.show(brought, large && its != waiting);
        Sheet.show(below, its != null);
        Sheet.show(papers, its == grid);
        Sheet.show(measured, false);
    }

    private void empty() {
        see(null);
        Sheet.show(brought, false);
    }

    /** What was changed and is not kept yet, empty when nothing is. */
    void holds(String said) {
        held.setText(said);
        Sheet.show(holding, !said.isEmpty());
    }

    void show(SqlAnswer answer, String said) {
        if (answer.names().isEmpty()) {
            // What is held says it already.
            if (holding.isVisible()) {
                empty();
            } else {
                words(said, false);
            }
            return;
        }
        see(grid);
        state.setText(said);
        Table only = only(answer);
        grid.show(java.util.stream.IntStream.range(0, answer.names().size()).mapToObj(i -> {
            String name = answer.names().get(i);
            Scheme.Column column = only == null ? null : only.column(name);
            return new Grid.Head(name, column == null ? "" : column.said(), column, null, only != null && only.key().contains(name));
        }).toList(), answer.rows(), "", false, false, true);
    }

    /** The one table all the columns are of, null when there is none: what its columns hold is known then. */
    private Table only(SqlAnswer answer) {
        for (Table one : scheme.get().tables()) {
            if (answer.names().size() > 1 && answer.names().stream().allMatch(name -> one.column(name) != null)
                    && text.toLowerCase(java.util.Locale.ROOT).contains(one.name()
                    .toLowerCase(java.util.Locale.ROOT))) {
                return one;
            }
        }
        return null;
    }

    void words(String said, boolean bad) {
        see(words);
        words.setText(said);
        Worn.style(words, "-fx-text-fill: " + KuboCard.hex(bad ? com.kubo.ui.FineSigns.FAULT : MapSigns.GREEN) + ";");
    }

    /** The database would not: its words, on the line they are about. */
    void refused(Statement statement, SqlAnswer answer) {
        Wrong its = SqlHints.refused(engine, scheme.get(), statement, answer.wrong(), answer.line());
        int first = line(text, statement.start());
        refused = new Wrong(first + its.line() - 1, true, answer.wrong(), its.from(), its.to(), its.instead());
        insight.read(text, refused);
        // The line says it; only what is too long for it is said again under the text.
        if (answer.wrong().length() > 90) {
            words(answer.wrong(), true);
        } else {
            empty();
        }
        editor.go(refused.line());
        editor.told();
    }

    void plan(Statement statement, SqlPlan plan) {
        planned = statement;
        see(map);
        map.show(engine, scheme.get(), plan);
        state.setText(plan.took() >= 0 ? t("measured: {0}", PlanMap.ms(plan.took())) : t("as it is thought to go"));
        Sheet.show(measured, plan.took() < 0 && engine == Engine.POSTGRES && statement.act() == Act.READ);
    }

    // For the tests and the pictures

    YamlPane editor() {
        return editor;
    }

    Grid grid() {
        return grid;
    }

    /** Which line a place of a text is on, counted from 1. */
    private static int line(String text, int at) {
        return (int) text.substring(0, Math.min(Math.max(0, at), text.length())).chars().filter(one -> one == '\n').count() + 1;
    }
}
