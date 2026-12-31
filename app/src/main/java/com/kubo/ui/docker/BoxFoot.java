package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.PortMapping;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

/** What can be done with one container, under its way: its settings, and what it can be asked as it is now. */
final class BoxFoot extends HBox {

    private static final double WIDE = 16;
    private static final double NARROW = 5;

    /** What the buttons were last drawn for: one being rested on is not replaced by the same one. */
    private String drawnFor = "";

    BoxFoot() {
        super(WIDE);
        setAlignment(Pos.CENTER_LEFT);
        getStyleClass().add("route-foot");
        setMinHeight(Region.USE_PREF_SIZE);
        setMinWidth(0);
    }

    /** On a narrow window its words come closer together: none of them is cut. */
    @Override
    protected void layoutChildren() {
        double words = getManagedChildren().stream().mapToDouble(one -> one.prefWidth(-1)).sum();
        double room = getWidth() - snappedLeftInset() - snappedRightInset() - words;
        setSpacing(Math.max(NARROW, Math.min(WIDE, Math.floor(room / Math.max(1, getManagedChildren().size() - 1)))));
        super.layoutChildren();
    }

    /** @param working something is being done to it: nothing else can be asked */
    void show(Box box, YardHands hands, boolean working) {
        setDisable(working || hands == null);
        String now = box == null ? "" : box.id() + box.container().state();
        if (now.equals(drawnFor)) {
            return;
        }
        drawnFor = now;
        getChildren().clear();
        if (box == null) {
            return;
        }
        ContainerState state = box.container().state();
        getChildren().add(key(t("settings"), () -> hands.settings(box)));
        if (state == ContainerState.PAUSED) {
            getChildren().add(word(Words.context("container", "resume"), () -> hands.act(box, YardHands.Verb.RESUME)));
        }
        if (state.canStart()) {
            add(t("start"), box, ActionPreview.Verb.START, () -> hands.act(box, YardHands.Verb.START));
        }
        if (state.isRunning() || state == ContainerState.RESTARTING) {
            add(t("restart"), box, ActionPreview.Verb.RESTART, () -> hands.act(box, YardHands.Verb.RESTART));
        }
        if (state.canStop()) {
            add(t("stop"), box, ActionPreview.Verb.STOP, () -> hands.act(box, YardHands.Verb.STOP));
        }
        if (state == ContainerState.RUNNING) {
            getChildren().add(word(t("shell"), () -> hands.shell(box)));
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        getChildren().add(spacer);
        add(t("delete"), box, ActionPreview.Verb.REMOVE, () -> hands.act(box, YardHands.Verb.DELETE)).getStyleClass().add("route-danger");
    }

    private Button add(String words, Box box, ActionPreview.Verb verb, Runnable act) {
        Button button = word(words, act);
        ActionPreview.on(button, () -> scene(verb, box));
        getChildren().add(button);
        return button;
    }

    static Button word(String words, Runnable act) {
        Button button = new Button(words);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        button.setOnAction(event -> act.run());
        return button;
    }

    /** The one that opens what there is to set. */
    static Button key(String words, Runnable act) {
        Button button = word(words, act);
        button.getStyleClass().setAll("button", "route-key");
        return button;
    }

    /** What it would do: docker rm -f takes the container, its log and its own changes; the image and the volumes stay. */
    static ActionPreview.Scene scene(ActionPreview.Verb verb, Box box) {
        boolean removed = verb == ActionPreview.Verb.REMOVE;
        List<String> kept = new ArrayList<>(removed ? List.of(t("image")) : List.of());
        if (removed) {
            kept.addAll(Leftovers.kept(box.facts().mounts()));
        }
        return ActionPreview.Scene.of(verb, box.name(), Glyph.Kind.BOX)
                .ports(box.doors().stream().map(PortMapping::hostPort).distinct().toList())
                .running(box.container().state().isRunning())
                .back(removed ? null : returns(box.facts().life().policy(), verb == ActionPreview.Verb.STOP))
                .deleting(removed ? List.of(t("its log"), t("what it wrote inside")) : List.of())
                .keeping(kept);
    }

    /**
     * Whether Docker starts it with the server, once it was started or stopped by hand; null when that depends on how it
     * ends.
     */
    static Boolean returns(String policy, boolean stopped) {
        return switch (policy) {
            case "always" -> true;
            // Docker remembers that somebody stopped it.
            case "unless-stopped" -> !stopped;
            case "no" -> false;
            default -> null;
        };
    }
}
