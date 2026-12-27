package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.RedisLines.Piece;
import com.kubo.databases.redis.RedisLines;
import com.kubo.i18n.Words;
import com.kubo.ui.Sheet;
import com.kubo.ui.files.YamlPane;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Where commands are written, several of them if one wants, and under it what came back. */
final class CommandPane extends VBox {

    interface Hands {
        /** Sends one line. What comes back goes to the answers. */
        void run(String line, List<Piece> pieces);
    }

    private final RedisInsight insight;
    private final YamlPane editor;
    private final Answers answers = new Answers();
    private final Button run = new Button(t("run the line"));
    private final Button all = Sheet.link(t("run them all"), () -> send(true));
    private String text = "";
    private int line = 1;
    private Hands hands;

    CommandPane(Function<String, List<String>> keys, Function<String, List<String>> fields) {
        insight = new RedisInsight(keys, fields);
        editor = new YamlPane(insight, this::typed);
        editor.setOnLine(its -> line = its);
        run.getStyleClass().addAll("kprimary", "bench-apply");
        run.setMnemonicParsing(false);
        run.setMinWidth(Region.USE_PREF_SIZE);
        run.setOnAction(event -> send(false));
        HBox gap = new HBox();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox foot = new HBox(16, Sheet.quiet("ctrl  +  " + Words.context("redis", "enter")), gap, all, run);
        foot.setAlignment(Pos.CENTER_RIGHT);
        foot.getStyleClass().add("bench-foot");
        Sheet.show(all, false);
        editor.setMinHeight(150);
        editor.setPrefHeight(190);
        editor.setMaxHeight(250);
        VBox.setVgrow(answers, Priority.ALWAYS);
        getChildren().addAll(editor, foot, answers);
        setMinSize(0, 0);
        addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ENTER && event.isControlDown()) {
                send(event.isShiftDown());
                event.consume();
            }
        });
    }

    void setHands(Hands hands, Consumer<com.kubo.databases.redis.RedisTalk.Undo> undo, Consumer<String> clip) {
        this.hands = hands;
        answers.setHands(undo, this::put, clip);
    }

    Answers answers() {
        return answers;
    }

    private void typed(String now) {
        text = now;
        insight.read(now);
        editor.told();
        Sheet.show(all, now.lines().filter(one -> !RedisLines.blank(one)).count() > 1);
    }

    String text() {
        return text;
    }

    /** One more line at the end, ready to be sent. */
    void put(String command) {
        editor.rest(this::typed);
        String its = text.isBlank() ? command : text.stripTrailing() + "\n" + command;
        editor.text(its);
        typed(its);
        editor.go((int) its.lines().count());
    }

    private void send(boolean every) {
        editor.rest(this::typed);
        List<String> lines = text.lines().toList();
        if (every) {
            lines.stream().filter(one -> !RedisLines.blank(one)).forEach(this::one);
        } else if (line >= 1 && line <= lines.size() && !RedisLines.blank(lines.get(line - 1))) {
            one(lines.get(line - 1));
        }
    }

    private void one(String its) {
        String command = its.strip();
        boolean wrong = RedisLines.wrong(command).stream().anyMatch(RedisLines.Wrong::grave);
        List<Piece> pieces = RedisLines.cut(command);
        if (wrong) {
            answers.failed(command, RedisLines.wrong(command).get(0).words());
        } else if (Answers.dangerous(command)) {
            answers.stop(command, RedisLines.wrong(command).stream().findFirst().map(RedisLines.Wrong::words).orElse(""), () ->
                    hands.run(command, pieces));
        } else if (hands != null) {
            hands.run(command, pieces);
        }
    }

    YamlPane editor() {
        return editor;
    }
}
