package com.kubo.ui.drawn;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Where something is drawn and changed: the drawing large, all that can be changed beside it, and under that what was changed, the way
 * back and what is done with it.
 */
public abstract class WorkFrame extends HBox {

    private static final double SIDE = 415;

    private final StackPane stage = new StackPane();
    private final Tile map = new Tile("", stage).accent("tile-amber");
    private final HBox tabs = new HBox();
    private final Button way = Tile.back(this::back);
    private final Label count = new Label();
    private final Label problem = Sheet.words("");
    private final Button undo = Sheet.link(t("undo"), () -> { });
    private final Button apply = new Button();
    private final Button over = Sheet.link(t("start over"), () -> { });
    private final VBox foot = new VBox(8);

    protected WorkFrame() {
        super(14);
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.BACK && back()) {
                event.consume();
            }
        });
    }

    /** Whether something else is shown than the whole of it as it opens. */
    protected abstract boolean away();

    /** One step back to that. */
    protected abstract void retreat();

    /** @return false when there is nowhere to go back to */
    public final boolean back() {
        if (!away()) {
            return false;
        }
        retreat();
        lead();
        return true;
    }

    /** The word that leads back is there as soon as there is somewhere to go back to. */
    private void lead() {
        Sheet.show(way, away());
    }

    /** @param drawings what stands in the large tile, one of them at a time; @param undone takes back the last change */
    protected final void fill(List<? extends Node> drawings, PartRows<?> side, Runnable undone, Runnable act) {
        stage.getChildren().setAll(drawings);
        side.setOnOpen(this::lead);
        count.getStyleClass().add("bench-count");
        undo.setOnAction(event -> undone.run());
        apply.getStyleClass().addAll("kprimary", "bench-apply");
        apply.setMnemonicParsing(false);
        apply.setMinWidth(Region.USE_PREF_SIZE);
        apply.setOnAction(event -> act.run());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Sheet.show(over, false);
        Sheet.show(problem, false);
        HBox line = new HBox(16, count, undo, over, gap, apply);
        line.setAlignment(Pos.CENTER_LEFT);
        foot.getChildren().setAll(problem, line);
        foot.getStyleClass().add("bench-foot");
        VBox beside = new VBox(side, foot);
        VBox.setVgrow(side, Priority.ALWAYS);
        beside.setMinHeight(0);
        Tile sideTile = new Tile(t("settings"), beside).accent("tile-green");
        sideTile.setMinWidth(SIDE);
        sideTile.setPrefWidth(SIDE);
        sideTile.setMaxWidth(SIDE);
        HBox.setHgrow(map, Priority.ALWAYS);
        tabs.setAlignment(Pos.CENTER_RIGHT);
        map.before(way).corner(tabs);
        setMinSize(0, 0);
        getChildren().setAll(map, sideTile);
    }

    /** One more of what stands in the large tile. */
    protected final void stand(Node node) {
        stage.getChildren().add(node);
    }

    /** What the drawing is of; the words on its frame are taken off, for the new ones to be put. */
    protected final void title(String words) {
        map.setTitle(words);
        tabs.getChildren().clear();
        lead();
    }

    /** A word on the frame of the drawing. */
    protected final void tab(String word, boolean on, Runnable act) {
        tabs.getChildren().add(word(word, on, act));
    }

    /** One of the words that choose what a frame shows. */
    public static Button word(String word, boolean on, Runnable act) {
        Button tab = new Button(word);
        tab.getStyleClass().setAll("button", on ? "bench-tab-on" : "bench-tab");
        tab.setMnemonicParsing(false);
        tab.setMinWidth(Region.USE_PREF_SIZE);
        tab.setFocusTraversable(false);
        tab.setOnAction(event -> act.run());
        return tab;
    }

    /** Something went wrong, or nothing did when there are no words. */
    public final void tell(String words) {
        say(words, "bad");
    }

    /** What went well, where what went wrong is told. */
    protected final void good(String words) {
        say(words, "good");
    }

    private void say(String words, String tone) {
        problem.setText(words == null ? "" : words);
        Sheet.tone(problem, tone);
        Sheet.show(problem, words != null);
        Sheet.show(foot, words != null || undo.isVisible() || apply.isVisible());
    }

    /** What was changed cannot be written any more: one starts over. */
    protected final void over(Runnable again) {
        over(again, true);
        Sheet.show(foot, true);
    }

    /** @param shown whether there is something to start over */
    protected final void over(Runnable again, boolean shown) {
        over.setOnAction(event -> again.run());
        Sheet.show(over, shown);
    }

    /** @param many how many things are not as they were; @param broken it cannot be read as it is */
    protected final void foot(int many, boolean touched, boolean back, boolean broken, String verb) {
        count.setText(!touched || broken || many < 0 ? "" : many <= 1 ? t("1 change") : t("{0} changes", many));
        Sheet.show(count, !count.getText().isEmpty());
        Sheet.show(undo, back);
        apply.setText(verb);
        Sheet.show(apply, touched && !broken);
        Sheet.show(foot, touched || back || problem.isVisible());
    }
}
