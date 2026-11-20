package com.kubo.ui.network;

import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

/**
 * How to read the network screen: the colours of the lanes, what the pointer does, and the commands behind the
 * buttons.
 */
final class NetworkHelp extends KuboCard {

    NetworkHelp(Runnable onClose) {
        super(Glyph.Kind.EYE, CYAN, "reading the map", "from the internet down to the programs that listen",
                onClose);
        setPrefWidth(640);

        GridPane lanes = grid();
        Object[][] rows = {
                {NetworkTree.ALERT, "exposed", "a database or admin port anyone can reach: act on this one"},
                {NetworkTree.AMBER, "open", "anyone can reach it, normal for 22, 80 and 443"},
                {NetworkTree.SAPPHIRE, "trusted", "only the addresses a rule names, the rings on the line"},
                {NetworkTree.CYAN, "shielded", "it listens everywhere, the firewall stops the internet"},
                {NetworkTree.VIOLET, "private", "a docker bridge or the provider's own network"},
                {NetworkTree.GREEN, "local", "bound to 127.0.0.1: nothing outside can open it"},
        };
        for (int i = 0; i < rows.length; i++) {
            Color colour = (Color) rows[i][0];
            Region dot = new Region();
            dot.setMinSize(10, 10);
            dot.setMaxSize(10, 10);
            dot.setStyle("-fx-background-radius: 5; -fx-background-color: " + hex(colour) + ";");
            Label name = new Label((String) rows[i][1]);
            name.getStyleClass().add("ktile-title");
            name.setStyle("-fx-text-fill: " + hex(colour) + ";");
            name.setMinWidth(92);
            lanes.add(dot, 0, i);
            lanes.add(name, 1, i);
            lanes.add(line((String) rows[i][2]), 2, i);
        }
        section("the lanes", "a port sits in the lane of the widest way in to it.", lanes);

        section("the pointer", null, table(
                "click a port", "shows it on the right; again to show them all",
                "right click a port", "what can be done to that port",
                "right click the map", "open or block a port at the firewall",
                "click a branch", "folds it or opens it",
                "drag, wheel", "moves the map, zooms where the pointer is",
                "double click", "puts the whole map back in the frame"));

        section("what the buttons send", "every command kubo sends is in the log, word for word.", table(
                "open a port", "ufw allow <port>/<proto>",
                "for a time", "the same, then a systemd timer that deletes it",
                "close a port", "ufw --force delete allow <port>/<proto>",
                "restart", "pm2 restart <app>",
                "kill", "kill -9 <pid>",
                "reload nginx", "nginx -t && systemctl reload nginx"));

        add(locked("root reads the rest", "the firewall rules and the nginx configuration answer to root only. turn "
                + "root on and the screen reads them again. kubo writes ufw rules only; on any other firewall it "
                + "reads and never writes."));
    }

    private static GridPane table(String... rows) {
        GridPane grid = grid();
        for (int i = 0; i < rows.length; i += 2) {
            Label key = new Label(rows[i]);
            key.getStyleClass().add("ktile-title");
            key.setMinWidth(150);
            grid.add(key, 0, i / 2);
            Label value = line(rows[i + 1]);
            if (rows[i + 1].contains("<") || rows[i + 1].contains("&&")) {
                value.getStyleClass().setAll("label", "kfact-value");
            }
            grid.add(value, 1, i / 2);
        }
        return grid;
    }

    private static GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(7);
        return grid;
    }
}
