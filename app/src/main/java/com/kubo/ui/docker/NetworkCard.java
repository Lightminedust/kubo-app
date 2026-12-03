package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.DockerCommands;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;

import java.util.List;
import java.util.function.Consumer;

/** A new network: its name, and whether what stands on it reaches the outside. */
final class NetworkCard extends KuboCard {

    /** What the card asks for. */
    interface Go {
        void create(String name, boolean internal, Consumer<String> done);
    }

    private final IslandFlow island = new IslandFlow();
    private final Field name = Field.text(t("name"), "backend", "");
    private final Choice<Boolean> internal = new Choice<>(List.of(
            new Option<>(false, Glyph.Kind.GLOBE, t("goes out"), "", GREEN),
            new Option<>(true, Glyph.Kind.LOCK, t("nothing goes out"), "", AMBER)), false, chosen -> draw());

    NetworkCard(Go go, List<String> taken, Runnable onClose) {
        super(Glyph.Kind.LINK, CYAN, t("new network"), "", onClose);
        setPrefWidth(560);
        setMark(t("network"));
        pin(island);
        add(name);
        section(t("the internet"), internal);
        secondary(t("cancel"), onClose);
        Button make = primary(t("create it"), () -> { });
        make.setDisable(true);
        name.input().textProperty().addListener((observable, before, now) -> {
            String text = now == null ? "" : now.strip();
            boolean there = taken.contains(text);
            boolean good = DockerCommands.validNetworkName(text) && !there;
            make.setDisable(!good);
            name.say(text.isEmpty() || good ? "" : there ? t("already there") : t("letters, digits and . _ -"), false);
            draw();
        });
        make.setOnAction(event -> {
            make.setDisable(true);
            say(Tone.WORKING, t("sending"));
            go.create(name.text().strip(), Boolean.TRUE.equals(internal.chosen()), trouble -> {
                if (trouble != null) {
                    make.setDisable(false);
                    say(Tone.PROBLEM, trouble);
                }
            });
        });
        if (name.input() instanceof TextField field) {
            field.setOnAction(event -> {
                if (!make.isDisabled()) {
                    make.fire();
                }
            });
        }
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    private void draw() {
        island.show(IslandFlow.Change.CREATE, name.text().strip(), List.of(), "",
                Boolean.TRUE.equals(internal.chosen()));
    }

    /** Only for the previews. */
    void fillForPreview(String text, boolean closed) {
        name.input().setText(text);
        internal.pick(closed, true);
    }
}
