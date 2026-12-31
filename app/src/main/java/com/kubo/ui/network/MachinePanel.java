package com.kubo.ui.network;

import com.kubo.model.network.Counter;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Identity;
import com.kubo.model.network.MachineSketch;
import com.kubo.model.network.Naming;
import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.Map;

/**
 * Where this server sits on the network, drawn: the way out to the internet, and the Docker networks inside with
 * their containers ({@link MachineMap}). Under it, whatever Kubo could not read.
 */
final class MachinePanel extends ScrollPane {

    private final MachineMap map = new MachineMap();
    private final VBox notes = new VBox(4);

    MachinePanel() {
        getStyleClass().add("track-scroll");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        notes.setMinWidth(0);
        notes.setPadding(new Insets(0, 8, 8, 0));
        map.setMinWidth(0);
        VBox holder = new VBox(14, map, notes);
        holder.setPadding(new Insets(0, 4, 0, 0));
        setContent(holder);
        show(Identity.empty(), Map.of(), Naming.none(), List.of());
    }

    /** It is the computer Kubo runs on, not a server. */
    void setHere(boolean here) {
        map.setHere(here);
    }

    /** A click on a container's port: the screen picks that port. */
    void setOnPort(java.util.function.Consumer<Endpoint> onPort) {
        map.setOnPort(onPort);
    }

    /**
     * @param rates     bytes per second per interface, empty on the first read of a session
     * @param listening every port the server answers on, for its doors and the ones each container publishes
     */
    void show(Identity identity, Map<String, Counter.Rate> rates, Naming naming, List<Endpoint> listening) {
        map.show(MachineSketch.of(identity, naming, rates, listening));
    }

    /** What Kubo could not read on the last reading, at the bottom, short and in amber. */
    void setNotes(List<String> said) {
        notes.getChildren().clear();
        for (String note : said) {
            Label line = new Label(note);
            line.getStyleClass().add("fetch-note");
            line.setWrapText(true);
            line.setMinHeight(Region.USE_PREF_SIZE);
            notes.getChildren().add(line);
        }
    }

    MachineMap mapForPreview() {
        return map;
    }
}
