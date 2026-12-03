package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.control.Button;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Puts a container on a network: which one, with the island drawn as it would be. */
final class JoinCard extends KuboCard {

    private final IslandFlow island = new IslandFlow();
    private final DockerNetwork network;
    private DockerContainer chosen;

    /** @param onGo receives the container, and a callback for null once done or for what went wrong */
    JoinCard(DockerNetwork network, List<DockerContainer> all,
             BiConsumer<DockerContainer, Consumer<String>> onGo, Runnable onClose) {
        super(Glyph.Kind.LINK, CYAN, t("add to {0}", network.name()), "", onClose);
        this.network = network;
        setMark(t("network"));
        setPrefWidth(600);
        pin(island);
        List<DockerContainer> others = all.stream().filter(one -> !network.containers().contains(one.name())).toList();
        secondary(t("cancel"), onClose);
        draw();
        if (others.isEmpty()) {
            showBody(false);
            say(Tone.NOTE, t("every container is on it"));
            return;
        }
        Button go = primary(t("add it"), () -> { });
        go.setDisable(true);
        section(t("container"), new Choice<>(others.stream().map(one -> new Option<>(one, Glyph.Kind.BOX, one.name(),
                DockerWords.word(one), DockerWords.colour(one))).toList(), null, picked -> {
            chosen = picked;
            go.setDisable(false);
            draw();
        }));
        go.setOnAction(event -> {
            go.setDisable(true);
            say(Tone.WORKING, t("sending"));
            onGo.accept(chosen, trouble -> {
                if (trouble != null) {
                    go.setDisable(false);
                    say(Tone.PROBLEM, trouble);
                }
            });
        });
    }

    private void draw() {
        island.show(IslandFlow.Change.JOIN, network.name(), network.containers(), chosen == null ? "" : chosen.name(),
                network.internal());
    }

    /** Only for the previews. */
    void pickForPreview(DockerContainer container) {
        chosen = container;
        draw();
    }
}
