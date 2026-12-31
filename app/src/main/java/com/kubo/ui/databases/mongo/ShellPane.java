package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoHints;
import com.kubo.databases.mongo.MongoHints.About;
import com.kubo.databases.mongo.MongoHints.Mode;
import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.MongoShell;
import com.kubo.databases.mongo.MongoShell.Act;
import com.kubo.databases.mongo.MongoShell.Call;
import com.kubo.databases.mongo.MongoTalk.Step;
import com.kubo.databases.mongo.MongoText;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Waiting;
import com.kubo.ui.files.YamlPane;
import com.kubo.ui.look.Worn;
import java.util.List;
import java.util.Map;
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

/** Where commands are written, as the shell of MongoDB takes them, and what they bring under them: documents, or a pipeline stage by stage. */
final class ShellPane extends VBox {

    interface Hands {
        void run(List<Call> calls);

        /** What goes through each of its stages. */
        void steps(Call call);

        void stop();

        void write(MongoPaper.Kind kind);
    }

    private final Supplier<MongoRoom> room;
    private final MongoInsight insight;
    private final YamlPane editor;
    private final Button run = new Button();
    private final Button every = Sheet.link("", () -> send(true));
    private final Button how = Sheet.link(t("stage by stage"), this::how);
    private final Button stop = Sheet.link(Words.context("verb", "stop"), () -> stop());
    private final Label state = new Label();
    private final HBox papers;
    private final HBox brought;
    private final StackPane below = new StackPane();
    private final Waiting waiting = new Waiting();
    private final Papers list = new Papers();
    private final StepsMap map = new StepsMap();
    private final Papers through = new Papers();
    private final VBox pipeline = new VBox(10, map, through);
    private final Label words = new Label();
    private Runnable over = () -> { };
    private Hands hands;
    private String text = "";
    private boolean busy;

    ShellPane(Supplier<MongoRoom> room) {
        super(0);
        this.room = room;
        insight = new MongoInsight(() -> new About(Mode.SHELL, "", room.get().all().stream().map(com.kubo.databases.mongo.Box::name).toList(), box ->
                room.get().shape(box)), this::cure);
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
        state.getStyleClass().add("bench-count");
        Worn.style(state, "-fx-text-fill: #a9abbd;");
        state.setMinWidth(0);
        papers = new HBox(14, Sheet.quiet(t("export")), Sheet.link("json", () -> hands.write(MongoPaper.Kind.JSON)), Sheet.link("csv", () ->
                hands.write(MongoPaper.Kind.CSV)));
        papers.setAlignment(Pos.CENTER_RIGHT);
        brought = new HBox(16, state, gap(), papers);
        brought.setAlignment(Pos.CENTER_LEFT);
        brought.setMinHeight(34);
        words.getStyleClass().add("bench-line-said");
        words.setWrapText(true);
        words.setMinWidth(0);
        StackPane.setAlignment(words, Pos.TOP_LEFT);
        VBox.setVgrow(through, Priority.ALWAYS);
        pipeline.setMinSize(0, 0);
        below.getChildren().setAll(list, pipeline, words, waiting);
        below.setMinSize(0, 0);
        editor.setMinHeight(130);
        VBox.setVgrow(editor, Priority.ALWAYS);
        getChildren().addAll(editor, foot, brought, below);
        setMinSize(0, 0);
        see(null);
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

    void setHands(Hands hands) {
        this.hands = hands;
    }

    private void stop() {
        hands.stop();
    }

    // The text

    private void typed(String now) {
        text = now;
        insight.read(now, null);
        editor.told();
        buttons();
    }

    /** The collections were read again: what was unknown may be there. */
    void known() {
        insight.read(text, null);
        editor.told();
    }

    void text(String its) {
        editor.text(its);
        typed(its);
    }

    String text() {
        editor.rest(this::typed);
        return text;
    }

    /** One more under those there are, ready to be sent. */
    void put(String command) {
        editor.rest(this::typed);
        String its = command.strip() + "\n";
        int there = text.indexOf(command.strip());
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

    private void cure(MongoHints.Wrong wrong) {
        if (wrong.from() >= 0 && wrong.to() <= text.length()) {
            text(text.substring(0, wrong.from()) + wrong.instead() + text.substring(wrong.to()));
        }
    }

    private List<Call> calls() {
        try {
            return MongoShell.read(text);
        } catch (MongoText.Wrong unread) {
            return List.of();
        }
    }

    private void buttons() {
        List<Call> all = calls();
        Call its = MongoShell.at(all, editor.caret());
        Act act = its == null ? Act.READ : its.act();
        run.setText(act == Act.REMOVE ? t("run it, it takes away") : act == Act.READ ? t("run") : t("run it, it changes"));
        run.setDisable(busy || text.isBlank());
        every.setText(t("run all {0}", all.size()));
        Sheet.show(every, all.size() > 1 && !busy);
        Sheet.show(how, its != null && !busy && its.stages() != null && !its.stages().isEmpty());
        Sheet.show(stop, busy);
    }

    private void send(boolean all) {
        if (busy || hands == null) {
            return;
        }
        editor.rest(this::typed);
        try {
            List<Call> its = MongoShell.read(text);
            Call one = MongoShell.at(its, editor.caret());
            List<Call> sent = all ? its : one == null ? List.of() : List.of(one);
            if (!sent.isEmpty()) {
                hands.run(sent);
            }
        } catch (MongoText.Wrong wrong) {
            words(wrong.getMessage(), true);
            editor.go(wrong.line(text));
        }
    }

    private void how() {
        editor.rest(this::typed);
        Call its = MongoShell.at(calls(), editor.caret());
        if (its != null && its.stages() != null) {
            hands.steps(its);
        }
    }

    // What came of it

    void busy(boolean on) {
        busy = on;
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
        for (Node one : List.of(list, pipeline, words)) {
            Sheet.show(one, one == its);
        }
        boolean large = its == list || its == pipeline || its == waiting;
        VBox.setVgrow(editor, large ? Priority.NEVER : Priority.ALWAYS);
        VBox.setVgrow(below, large ? Priority.ALWAYS : Priority.NEVER);
        editor.setPrefHeight(large ? Math.max(150, Math.min(250, 66 + 19 * Math.min(10, text.lines().count()))) : Region.USE_COMPUTED_SIZE);
        Sheet.show(brought, large && its != waiting);
        Sheet.show(below, its != null);
        Sheet.show(papers, its == list);
    }

    void show(List<Map<String, Object>> documents, String said) {
        see(list);
        state.setText(said);
        list.show(documents, List.of(), false, true);
    }

    void words(String said, boolean bad) {
        see(words);
        words.setText(said);
        Worn.style(words, "-fx-text-fill: " + KuboCard.hex(bad ? FineSigns.FAULT : MapSigns.GREEN) + ";");
    }

    /** It was refused: its words, on the line it was asked from. */
    void refused(Call call, String why) {
        int line = 1 + (int) text.substring(0, Math.min(call.from(), text.length())).chars().filter(one -> one == '\n').count();
        insight.read(text, new MongoHints.Wrong(line, call.from(), call.to(), true, why, ""));
        words(why, true);
        editor.go(line);
        editor.told();
    }

    void steps(String box, List<Map<String, Object>> stages, List<Step> steps, String said) {
        see(pipeline);
        state.setText(said);
        map.setOnPick(which -> through(box, stages, steps, which));
        through(box, stages, steps, steps.size() - 1);
    }

    private void through(String box, List<Map<String, Object>> stages, List<Step> steps, int which) {
        map.show(box, stages, steps, which);
        double tall = Math.min(map.tall(), 5.5 * StepsMap.ROW);
        map.setMinHeight(tall);
        map.setPrefHeight(tall);
        map.setMaxHeight(tall);
        through.show(steps.get(which).first(), List.of(), false, true);
    }

    // For the tests and the pictures

    YamlPane editor() {
        return editor;
    }

    Papers list() {
        return list;
    }

    StepsMap map() {
        return map;
    }

    Consumer<String> typing() {
        return this::text;
    }
}
