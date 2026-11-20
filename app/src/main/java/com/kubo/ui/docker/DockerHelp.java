package com.kubo.ui.docker;

import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/**
 * What the Docker screen's marks mean and what each action sends.
 */
final class DockerHelp extends KuboCard {

    DockerHelp(Runnable onClose) {
        super(Glyph.Kind.EYE, CYAN, "reading the containers", "each dot is a container, each frame a stack",
                onClose);
        setPrefWidth(620);

        section("the dots", null, table(
                dot(Color.web("#35e0a1")), "running", "up; the particles flow to the daemon",
                dot(Color.web("#ffb347")), "restarting", "docker is bringing it back",
                dot(Color.web("#35e8ff")), "paused", "frozen, still in memory",
                ring(Color.web("#ff5a6e")), "stopped", "exited or dead: a hollow dot",
                dot(Color.web("#ff2d55")), "open to all", "a port the internet can reach",
                dot(Color.web("#8a4dff")), "inside only", "a port on a private network"));

        section("what the buttons send", "every docker command kubo sends is in the log, word for word.", table(
                null, "start", "docker start",
                null, "stop", "docker stop",
                null, "restart", "docker restart",
                null, "delete", "docker rm -f, asked twice",
                null, "logs", "docker logs, the last 200 lines",
                null, "shell", "docker exec, one command at a time"));

        add(locked("some need root", "when docker answers to root only, kubo asks for the sudo password once and "
                + "keeps it in memory for the session, never on disk."));
    }

    private static GridPane table(Object... rows) {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(7);
        for (int i = 0; i < rows.length; i += 3) {
            int row = i / 3;
            if (rows[i] instanceof Node mark) {
                HBox box = new HBox(mark);
                box.setAlignment(Pos.CENTER);
                box.setMinWidth(18);
                grid.add(box, 0, row);
            }
            Label name = new Label((String) rows[i + 1]);
            name.getStyleClass().add("ktile-title");
            name.setMinWidth(110);
            grid.add(name, 1, row);
            Label what = line((String) rows[i + 2]);
            if (rows[i] == null) {
                what.getStyleClass().setAll("label", "kfact-value");
            }
            grid.add(what, 2, row);
        }
        return grid;
    }

    private static Circle dot(Color color) {
        return new Circle(5, color);
    }

    private static Circle ring(Color color) {
        Circle circle = new Circle(5);
        circle.setFill(Color.TRANSPARENT);
        circle.setStroke(color);
        return circle;
    }
}
