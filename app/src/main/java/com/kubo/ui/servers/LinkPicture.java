package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.links.Access;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Polygon;

import java.util.List;

/**
 * A link, drawn: this server on the left, the other on the right, the key between them. Over the line, the account
 * it signs in as; under it, the one address it is let in from. The other server says what the account may do there,
 * and where. Drawn again as the card's answers change, so what will be made is seen before it is.
 */
final class LinkPicture extends Pane {

    /** Where the link stands. */
    enum Stage { PLANNED, MAKING, MADE, CUT }

    private static final double HEIGHT = 84;
    private static final double BOX = 190;
    private static final double LINE = 17;

    private String from = "";
    private String fromAs = "";
    private String to = "";
    private String account = "";
    private Access access = Access.READ;
    private List<String> paths = List.of();
    private String seen = "";
    private Stage stage = Stage.PLANNED;

    LinkPicture() {
        setMinHeight(HEIGHT);
        setPrefHeight(HEIGHT);
        setMaxHeight(HEIGHT);
        setMinWidth(0);
        widthProperty().addListener((observable, before, width) -> draw());
    }

    void show(String from, String fromAs, String to, String account, Access access, List<String> paths, String seen,
              Stage stage) {
        this.from = from == null ? "" : from;
        this.fromAs = fromAs == null ? "" : fromAs;
        this.to = to == null || to.isBlank() ? "?" : to;
        this.account = account == null ? "" : account;
        this.access = access == null ? Access.READ : access;
        this.paths = paths == null ? List.of() : paths;
        this.seen = seen == null ? "" : seen;
        this.stage = stage;
        draw();
    }

    private void draw() {
        getChildren().clear();
        double width = Math.max(getWidth(), 420);
        double box = Math.min(BOX, (width - 200) / 2);
        double y = 30;
        Region left = server(from, fromAs.isBlank() ? "" : t("as {0}", fromAs), null, List.of(), box, false);
        left.relocate(0, y - 16);
        List<String> where = access == Access.WRITE ? paths : List.of();
        Region right = server(to, account, access, where, box, true);
        right.relocate(width - box, y - 16);
        // As tall as the other server's box: its rights and the folders it may write in.
        int lines = 3 + Math.min(where.size(), 3) + (where.size() > 3 ? 1 : 0);
        double height = Math.max(HEIGHT, y - 16 + 14 + lines * LINE + 6);
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);

        Color colour = stage == Stage.CUT ? KuboCard.terminal(KuboCard.RED)
                : stage == Stage.MADE ? KuboCard.terminal(KuboCard.GREEN) : ServersMap.colour(access);
        double x1 = box + 8;
        double x2 = width - box - 10;
        Line line = new Line(x1, y, x2, y);
        line.setStroke(colour);
        line.setStrokeWidth(1);
        line.setOpacity(stage == Stage.PLANNED ? 0.75 : 1);
        if (stage == Stage.MAKING) {
            line.getStrokeDashArray().setAll(4.0, 4.0);
        }
        Polygon head = new Polygon(x2 + 6, y, x2 - 2, y - 4, x2 - 2, y + 4);
        head.setFill(colour);
        getChildren().addAll(line, head, left, right);

        Label key = new Label(stage == Stage.CUT ? t("removed") : t("key ed25519"));
        key.getStyleClass().add("jv-count");
        Worn.style(key, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        Label only = new Label(seen.isBlank() ? "" : t("only from {0}", seen));
        only.getStyleClass().add("jv-count");
        VBox words = new VBox(18, key, only);
        words.setAlignment(Pos.CENTER);
        words.setPrefWidth(x2 - x1);
        words.relocate(x1, y - 22);
        getChildren().add(words);
        if (stage == Stage.CUT) {
            Label cut = new Label("×");
            Worn.style(cut, "-fx-text-fill: " + KuboCard.hex(colour) + "; -fx-font-size: 16px;");
            cut.relocate((x1 + x2) / 2 - 4, y - 12);
            getChildren().add(cut);
            words.getChildren().remove(key);
        }
    }

    private static Region server(String name, String under, Access access, List<String> paths, double width,
                                 boolean framed) {
        Label title = new Label(name);
        title.getStyleClass().add("jv-plain");
        Worn.style(title, "-fx-text-fill: #f4f4f7; -fx-font-weight: bold;");
        title.setMaxWidth(width - 16);
        Label line = new Label(under);
        line.getStyleClass().add("jv-count");
        line.setMaxWidth(width - 16);
        VBox box = new VBox(1, title, line);
        if (access != null) {
            Label rights = new Label("[ " + ServersMap.access(access) + " ]");
            rights.getStyleClass().add("jv-count");
            Worn.style(rights, "-fx-text-fill: " + KuboCard.hex(ServersMap.colour(access)) + ";");
            box.getChildren().add(rights);
        }
        for (String path : paths.size() > 3 ? paths.subList(0, 3) : paths) {
            Label folder = new Label(path);
            folder.getStyleClass().add("jv-count");
            Worn.style(folder, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.AMBER)) + ";");
            folder.setMaxWidth(width - 16);
            box.getChildren().add(folder);
        }
        if (paths.size() > 3) {
            Label more = new Label("+" + (paths.size() - 3));
            more.getStyleClass().add("jv-count");
            box.getChildren().add(more);
        }
        box.setPrefWidth(width);
        box.setMaxWidth(width);
        Worn.style(box, "-fx-border-color: " + (framed ? "#d8d8e2" : "#3a3a4a") + "; -fx-border-width: 1;"
                + " -fx-padding: 6 8 6 8;");
        return box;
    }
}
