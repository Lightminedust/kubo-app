package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.MongoHints;
import com.kubo.databases.mongo.MongoHints.About;
import com.kubo.databases.mongo.MongoHints.Mode;
import com.kubo.databases.mongo.MongoText;
import com.kubo.databases.mongo.Shape.Link;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.files.YamlPane;
import com.kubo.ui.look.Worn;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** One document, written as it is and changed where it stands; what leads to it; and a new one, filled the same way. */
final class PaperSide extends VBox {

    /** Beyond that many letters it is only shown. */
    private static final int MOST = 300_000;

    private final MongoDesk desk;
    private final MongoInsight insight;
    private final YamlPane editor;
    private final FlowPane ties = new FlowPane(8, 8);
    private final VBox leads = new VBox(6, Sheet.quiet(t("what leads to it")), ties);
    private final Label said = new Label();
    private final Button save = new Button();
    private final Button copy = Sheet.link(Words.context("data", "copy it"), () -> desk().copy(now()));
    private final Button drop = Sheet.link(t("delete"), () -> desk().remove(its()));
    private Map<String, Object> was;
    private boolean fresh;
    private String text = "";

    PaperSide(MongoDesk desk) {
        super(10);
        this.desk = desk;
        insight = new MongoInsight(() -> new About(Mode.DOCUMENT, desk.box() == null ? "" : desk.box().name(), List.of(), box ->
                desk.room().shape(box)),
                wrong -> { });
        editor = new YamlPane(insight, this::typed);
        editor.setMinHeight(0);
        VBox.setVgrow(editor, Priority.ALWAYS);
        said.getStyleClass().add("bench-line-said");
        said.setWrapText(true);
        said.setMinWidth(0);
        said.setMaxWidth(Double.MAX_VALUE);
        Worn.style(said, "-fx-text-fill: " + KuboCard.hex(FineSigns.FAULT) + ";");
        save.getStyleClass().setAll("button", "bench-chip");
        save.setMnemonicParsing(false);
        save.setMinWidth(Region.USE_PREF_SIZE);
        tint(save, MapSigns.GREEN);
        save.setOnAction(event -> save());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox acts = new HBox(16, copy, drop, gap, save);
        acts.setAlignment(Pos.CENTER_LEFT);
        acts.setMinHeight(32);
        getChildren().setAll(editor, said, leads, acts);
        setMinSize(0, 0);
    }

    private static void tint(Button chip, Color ink) {
        Worn.style(chip, "-fx-text-fill: " + KuboCard.hex(ink) + "; -fx-border-color: " + KuboCard.hex(ink) + "; -fx-background-color: "
                + KuboCard.rgba(ink,
                0.12) + ";");
    }

    private MongoDesk desk() {
        return desk;
    }

    private Map<String, Object> its() {
        return was;
    }

    /** As it is written now, or as it was when that cannot be read. */
    private Map<String, Object> now() {
        editor.rest(this::typed);
        try {
            return MongoText.document(text);
        } catch (MongoText.Wrong unread) {
            return was;
        }
    }

    boolean isFresh() {
        return fresh;
    }

    void leave() {
        fresh = false;
        was = null;
    }

    /** Whether something was typed that is not on the server. */
    boolean changed() {
        editor.rest(this::typed);
        return was != null && !text.equals(MongoText.write(was));
    }

    /** @param fresh one that is not on the server yet */
    void show(Map<String, Object> document, boolean fresh) {
        was = document;
        this.fresh = fresh;
        text = MongoText.write(document);
        editor.setReadOnly(text.length() > MOST || !desk.box().writable());
        editor.text(text);
        typed(text);
        Sheet.show(copy, !fresh && desk.box().writable());
        Sheet.show(drop, !fresh && desk.box().writable());
        Sheet.show(save, desk.box().writable());
        save.setText(fresh ? t("add it") : t("save"));
        List<Link> into = fresh ? List.of() : desk.room().into(desk.box().name());
        ties.getChildren().setAll(into.stream().limit(10).map(one -> {
            Button chip = new Button(one.box() + "." + one.path());
            chip.getStyleClass().setAll("button", "bench-chip");
            chip.setMnemonicParsing(false);
            tint(chip, MapSigns.CYAN);
            chip.setOnAction(event -> desk.open(one.box(), one.path(), was.get("_id")));
            return chip;
        }).toList());
        Sheet.show(leads, !into.isEmpty());
    }

    private void typed(String now) {
        text = now;
        insight.read(now, null);
        editor.told();
        say("");
        save.setDisable(insight.grave() || !fresh && now.equals(MongoText.write(was)));
    }

    private void save() {
        editor.rest(this::typed);
        Map<String, Object> now;
        try {
            now = MongoText.document(text);
        } catch (MongoText.Wrong wrong) {
            insight.read(text, new MongoHints.Wrong(wrong.line(text), wrong.at(), wrong.at(), true, wrong.getMessage(), ""));
            editor.told();
            editor.go(wrong.line(text));
            return;
        }
        if (fresh) {
            desk.add(now);
            return;
        }
        if (!MongoText.line(now.get("_id")).equals(MongoText.line(was.get("_id")))) {
            say(t("its _id stays the same: copy it to have another one"));
            return;
        }
        // The name comes first, wherever it was put.
        Map<String, Object> its = new LinkedHashMap<>(Bson.doc("_id", was.get("_id")));
        its.putAll(now);
        desk.save(was, its);
    }

    void say(String why) {
        said.setText(why);
        Sheet.show(said, !why.isEmpty());
    }

    // For the tests

    YamlPane editor() {
        return editor;
    }

    void type(String its) {
        editor.text(its);
        typed(its);
    }

    String text() {
        return text;
    }

    Button saves() {
        return save;
    }
}
