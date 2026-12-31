package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.model.wiring.Wiring;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.drawn.WorkFrame;
import com.kubo.wiring.Fallout;
import com.kubo.wiring.Plan;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringJob.Kind;
import com.kubo.wiring.WiringJob.Told;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * What a server would become, before any of it is done: its new map, what comes of it, each step, and the name of the account to type.
 * The same place then says how far it is, and how it ended.
 */
final class WiringReview extends HBox {

    interface Hands {
        /** Back to the drawing. */
        void back();

        /** Why Kubo never is root there, empty when it can be. */
        String never();

        /** Root is asked for. */
        void root();

        void apply();

        /** Everything is put back now, while the server waits for a new line. */
        void stop();

        /** The server is read again, and drawn from there. */
        void on();

        /** What was done, the other way round. */
        void undo();
    }

    private static final double SIDE = 415;

    private final WiringMap map = new WiringMap();
    private final WiringRail rail = new WiringRail();
    private final HBox tabs = new HBox();
    private final VBox foot = new VBox(11);
    private final Label note = Sheet.words("");
    private final Label at = new Label();
    private final Button way = Tile.back(this::back);
    private final Wiring was;
    private final Wiring now;
    private final Plan plan;
    private final String account;
    private final Hands hands;
    private boolean before;
    private boolean running;
    private boolean over;

    /** @param root whether Kubo may do it as root already */
    WiringReview(Wiring was, Wiring now, Plan plan, String account, boolean root, Hands hands) {
        super(14);
        this.was = was;
        this.now = now;
        this.plan = plan;
        this.account = account;
        this.hands = hands;
        map.onlyLooked();
        map.show(now, now);
        rail.show(Fallout.of(was, now), plan);
        tabs.setAlignment(Pos.CENTER_RIGHT);
        tabs();
        Tile left = new Tile(t("new map"), map).accent("tile-amber").before(way).corner(tabs);
        HBox.setHgrow(left, Priority.ALWAYS);
        at.getStyleClass().add("bench-count");
        note.setWrapText(true);
        note.setMinHeight(Region.USE_PREF_SIZE);
        Sheet.show(note, false);
        foot.getStyleClass().add("bench-foot");
        VBox beside = new VBox(rail, foot);
        VBox.setVgrow(rail, Priority.ALWAYS);
        beside.setMinHeight(0);
        Tile right = new Tile(t("what is done"), beside).accent("tile-green");
        right.setMinWidth(SIDE);
        right.setPrefWidth(SIDE);
        right.setMaxWidth(SIDE);
        setMinSize(0, 0);
        getChildren().setAll(left, right);
        root(root);
        addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == MouseButton.BACK && back()) {
                event.consume();
            }
        });
    }

    /** @return false when it cannot be left now */
    boolean back() {
        if (running || over) {
            return false;
        }
        hands.back();
        return true;
    }

    boolean running() {
        return running;
    }

    private void tabs() {
        tabs.getChildren().setAll(WorkFrame.word(t("before"), before, () -> look(true)), WorkFrame.word(t("after"), !before, () -> look(false)));
    }

    /** The map glides from one to the other. */
    private void look(boolean before) {
        this.before = before;
        map.show(before ? was : now, before ? was : now);
        tabs();
    }

    // Under the steps: the name to type, then how far it is, then how it ended

    /** @param on whether Kubo is root there now */
    void root(boolean on) {
        if (running || over) {
            return;
        }
        if (plan.script().isEmpty()) {
            Button back = primary(t("back to the drawing"));
            back.setOnAction(event -> hands.back());
            foot.getChildren().setAll(note, line(gap(), back));
            return;
        }
        Button go = primary(on ? t("apply to the server") : t("become root"));
        go.setOnAction(event -> {
            if (on) {
                hands.apply();
            } else {
                hands.root();
            }
        });
        if (!on) {
            String never = hands.never();
            foot.getChildren().setAll(note, never.isEmpty() ? line(Sheet.quiet(t("only root can do this")), gap(), go)
                    : line(Sheet.tone(Sheet.words(never), "warn")));
            return;
        }
        KuboCard.Field typed = KuboCard.typedGuard(account, go).whole();
        typed.input().setId("wiring.account");
        HBox.setHgrow(typed, Priority.ALWAYS);
        HBox line = new HBox(14, typed, go);
        line.setAlignment(Pos.BOTTOM_LEFT);
        foot.getChildren().setAll(note, line);
    }

    /** @param words why it did not go on, null for nothing */
    void note(String words, String tone) {
        note.setText(words == null ? "" : words);
        Sheet.tone(note, tone);
        Sheet.show(note, words != null);
    }

    /** It is asked: from here on nothing else is until it ends. */
    void running(boolean on) {
        running = on;
        Sheet.show(way, !on);
        if (on) {
            note(null, "note");
            at.setText(t("reading the server again"));
            foot.getChildren().setAll(note, line(at, gap()));
        }
    }

    void told(Told told) {
        rail.told(told);
        int all = plan.steps().size();
        if (told.kind() == Kind.HOLD) {
            Button stop = Sheet.link(t("put everything back"), hands::stop);
            at.setText(t("waiting for a new line"));
            foot.getChildren().setAll(note, line(at, gap(), stop));
        } else if (told.kind() == Kind.STEP) {
            at.setText(t("step {0} of {1}", rail.step(), all));
        } else if (told.kind() == Kind.BACK) {
            at.setText(t("everything is put back"));
            foot.getChildren().setAll(note, line(at, gap()));
        }
    }

    /** @param end null when nobody knows how it ended */
    void over(End end) {
        running = false;
        over = true;
        rail.over(end);
        Button go = primary(end == End.BACK ? t("back to the drawing") : t("read the server again"));
        go.setOnAction(event -> {
            if (end == End.BACK) {
                hands.back();
            } else {
                hands.on();
            }
        });
        if (end == End.OK) {
            int silent = rail.silent();
            note(silent == 0 ? rail.answered() == 0 ? t("done") : t("done, every tie that was tried answers")
                    : silent == 1 ? t("done, but 1 tie gives no answer") : t("done, but {0} ties give no answer", silent),
                    silent == 0 ? "good" : "warn");
            go.setText(t("go on"));
            foot.getChildren().setAll(note, line(Sheet.link(t("put it back as it was"), hands::undo), gap(), go));
            return;
        }
        if (end == End.BACK) {
            look(true);
            note(t("nothing changed: everything was put back"), "warn");
        } else {
            note(end == null ? t("the line was lost: nobody knows how it ended") : t("part of it could not be put back"), "bad");
        }
        Sheet.show(way, false);
        foot.getChildren().setAll(note, line(gap(), go));
    }

    private static Button primary(String words) {
        Button go = new Button(words);
        go.getStyleClass().addAll("kprimary", "bench-apply");
        go.setMnemonicParsing(false);
        go.setMinWidth(Region.USE_PREF_SIZE);
        return go;
    }

    private static Region gap() {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        return gap;
    }

    private static HBox line(javafx.scene.Node... nodes) {
        HBox line = new HBox(14, nodes);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    // Only for the previews

    WiringRail railForPreview() {
        return rail;
    }
}
