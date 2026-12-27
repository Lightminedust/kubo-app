package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.model.services.JournalEntry;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A journal or a log over the whole screen: everything or what went wrong, a word to find, and how far back. */
public final class LogCard extends KuboCard {

    /** What the card asks the screen for; the screen answers by showing again. */
    public interface Hands {
        void follow(boolean on);

        void readAsRoot();

        void lines(int count);

        /** Lines older than those the server gave at once. */
        default void further() {
        }
    }

    private static final int[] COUNTS = {200, 1000, 2000};

    private final Region host;
    private final Hands hands;
    private final LogList list = new LogList(count -> say(Tone.DONE, count == 1 ? t("1 line copied")
            : t("{0} lines copied", count)));
    private final Label empty = new Label();
    private final Button everything = word(t("everything"), () -> narrow(false));
    private final Button trouble = word(t("errors"), () -> narrow(true));
    private final Button follow = word(t("follow"), () -> { });
    private final Map<Integer, Button> counts = new LinkedHashMap<>();
    private final Pulse pulse = new Pulse();
    private final TextField find = new TextField();
    private Button asRoot;
    private Button older;
    private boolean onlyTrouble;
    private boolean following;
    private boolean read;

    public LogCard(Region host, String mark, String name, Runnable onClose, Hands hands) {
        super(Glyph.Kind.LOG, CYAN, name, "", onClose);
        setMark(mark);
        this.host = host;
        this.hands = hands;
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find"));
        find.setPrefWidth(180);
        find.textProperty().addListener((observable, before, now) -> {
            list.setFilter(now);
            drawEmpty();
        });
        follow.setOnAction(event -> hands.follow(!following));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label last = new Label(t("last lines"));
        last.getStyleClass().add("home-muted");
        HBox tools = new HBox(16, everything, trouble, find, pulse, gap, last);
        tools.setAlignment(Pos.CENTER_LEFT);
        for (int count : COUNTS) {
            Button button = word(String.valueOf(count), () -> {
                reading();
                hands.lines(count);
            });
            counts.put(count, button);
            tools.getChildren().add(button);
        }
        tools.getChildren().add(follow);
        pulse.setRunning(false);
        Parts.show(pulse, false);
        empty.getStyleClass().add("home-muted");
        StackPane stage = new StackPane(list, empty);
        StackPane.setAlignment(empty, Pos.TOP_LEFT);
        pin(new VBox(12, tools, stage));
        showBody(false);

        ChangeListener<Number> fit = (observable, before, now) -> fit();
        host.widthProperty().addListener(fit);
        host.heightProperty().addListener(fit);
        sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                host.widthProperty().removeListener(fit);
                host.heightProperty().removeListener(fit);
            }
        });
        fit();
    }

    private void fit() {
        double wide = Math.max(480, Math.min(1240, host.getWidth() - 64));
        setPrefWidth(wide);
        setMaxWidth(wide);
        double tall = Math.max(160, host.getHeight() - 250);
        list.setMinHeight(tall);
        list.setPrefHeight(tall);
        list.setMaxHeight(tall);
    }

    /** For what is written once and for all, such as what a run that ended wrote: there is nothing to follow. */
    public void over(boolean ended) {
        Parts.show(follow, !ended);
    }

    /** Until the server answers. */
    public void reading() {
        pulse.setText(t("reading"));
        pulse.setRunning(true);
        Parts.show(pulse, true);
    }

    /** The last reading got no answer: what was read before it stays. */
    public void unread(String why) {
        pulse.setRunning(false);
        Parts.show(pulse, false);
        say(Tone.PROBLEM, why);
    }

    /** What was read last. */
    public void show(String service, List<JournalEntry> entries, boolean closed, boolean canRoot, boolean following,
              int wanted) {
        show(service, entries, closed, canRoot, following, wanted, null);
    }

    /** @param before the moment before which nothing was looked at, in words; null when nothing was left out */
    public void show(String service, List<JournalEntry> entries, boolean closed, boolean canRoot, boolean following,
              int wanted, String before) {
        this.following = following;
        read = true;
        pulse.setRunning(false);
        Parts.show(pulse, false);
        list.show(service, entries);
        say(Tone.NOTE, closed ? canRoot ? t("needs root") : t("needs root or the adm group")
                : before != null ? t("not read before {0}", before) : "");
        if (closed && canRoot && asRoot == null) {
            asRoot = secondary(t("read as root"), hands::readAsRoot);
        } else if (!(closed && canRoot) && asRoot != null) {
            removeAction(asRoot);
            asRoot = null;
        }
        if (before != null && older == null) {
            older = secondary(t("read further back"), () -> {
                reading();
                hands.further();
            });
        } else if (before == null && older != null) {
            removeAction(older);
            older = null;
        }
        counts.forEach((count, button) -> Parts.lit(button, count == wanted));
        Parts.lit(follow, following);
        follow.setText(following ? t("following") : t("follow"));
        long troubles = list.troubles();
        trouble.setText(troubles == 0 ? t("errors") : t("errors {0}", troubles));
        narrowed();
    }

    private static Button word(String text, Runnable action) {
        Button button = ghost(text);
        button.setOnAction(event -> action.run());
        return button;
    }

    private void narrow(boolean only) {
        onlyTrouble = only;
        list.setOnlyTrouble(only);
        narrowed();
    }

    private void narrowed() {
        Parts.lit(everything, !onlyTrouble);
        Parts.lit(trouble, onlyTrouble);
        drawEmpty();
    }

    private void drawEmpty() {
        boolean none = read && list.getItems().isEmpty();
        empty.setText(list.size() == 0 ? older != null ? t("nothing since") : t("nothing written") : !find.getText().isBlank() ? t("nothing matches")
                : t("no error"));
        Parts.show(empty, none);
    }
}
