package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;

import java.util.List;

/**
 * A WireGuard bridge, drawn: one server on each side, the tunnel between them as a double line. Over it, the
 * interface and the UDP port. Each server shows its address inside the bridge and lists the ports it lets the other one
 * reach through the bridge, every other port being shut there. Drawn again as the card's answers change.
 */
final class BridgePicture extends Pane {

    /** Where the bridge stands. */
    enum Stage { PLANNED, MAKING, LIVE, SILENT, DOWN, CUT }

    /**
     * One server of the bridge.
     *
     * @param under  where the other side reaches it
     * @param tunnel its address inside the bridge, or empty before it is known
     * @param offers the ports it opens to the other side, such as "5432 postgres"
     * @param adds   what building the bridge installs there, or empty
     * @param read   false when its side could not be read: it needs root
     */
    record Side(String name, String under, String tunnel, List<String> offers, String adds, boolean read) {

        Side {
            offers = List.copyOf(offers);
        }
    }

    private static final double BOX = 196;
    private static final double LINE = 17;
    private static final double TOP = 10;

    private Side a = new Side("", "", "", List.of(), "", true);
    private Side b = new Side("", "", "", List.of(), "", true);
    private String over = "";
    private Stage stage = Stage.PLANNED;

    BridgePicture() {
        setMinWidth(0);
        widthProperty().addListener((observable, before, width) -> draw());
    }

    void show(Side a, Side b, String over, Stage stage) {
        this.a = a;
        this.b = b;
        this.over = over == null ? "" : over;
        this.stage = stage;
        draw();
    }

    static Color colour(Stage stage) {
        return KuboCard.terminal(switch (stage) {
            case PLANNED, MAKING -> KuboCard.LIGHT;
            case LIVE -> KuboCard.GREEN;
            case SILENT -> KuboCard.AMBER;
            case DOWN, CUT -> KuboCard.RED;
        });
    }

    private void draw() {
        getChildren().clear();
        double width = Math.max(getWidth(), 270);
        double box = Math.min(BOX, (width - 84) / 2);
        Region left = server(a, box, false);
        Region right = server(b, box, true);
        left.relocate(0, TOP);
        right.relocate(width - box, TOP);
        double tallest = Math.max(rows(a), rows(b)) * LINE + 14;
        double height = TOP + Math.max(tallest, 66) + 4;
        setMinHeight(height);
        setPrefHeight(height);
        setMaxHeight(height);

        Color colour = colour(stage);
        double y = TOP + 22;
        double x1 = box + 6;
        double x2 = width - box - 6;
        for (double offset : new double[]{-2.5, 2.5}) {
            Line rail = new Line(x1, y + offset, x2, y + offset);
            rail.setStroke(colour);
            rail.setStrokeWidth(1);
            rail.setOpacity(stage == Stage.PLANNED ? 0.7 : 1);
            if (stage == Stage.PLANNED || stage == Stage.MAKING || stage == Stage.SILENT) {
                rail.getStrokeDashArray().setAll(5.0, 4.0);
            }
            getChildren().add(rail);
        }
        getChildren().addAll(left, right);

        Label top = new Label(stage == Stage.CUT ? t("removed") : over);
        top.getStyleClass().add("jv-count");
        Worn.style(top, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        top.setMinWidth(0);
        top.setMaxWidth(x2 - x1);
        VBox words = new VBox(top);
        words.setFillWidth(false);
        words.setAlignment(Pos.CENTER);
        words.setPrefWidth(x2 - x1);
        words.relocate(x1, y - 21);
        getChildren().add(words);
        if (stage == Stage.CUT) {
            Label cut = new Label("×");
            Worn.style(cut, "-fx-text-fill: " + KuboCard.hex(colour) + "; -fx-font-size: 16px;");
            cut.relocate((x1 + x2) / 2 - 4, y - 12);
            getChildren().add(cut);
        }
    }

    private static int rows(Side side) {
        int offers = Math.max(1, Math.min(side.offers().size(), 4)) + (side.offers().size() > 4 ? 1 : 0);
        return 2 + (side.tunnel().isEmpty() ? 0 : 1) + offers + (side.adds().isEmpty() ? 0 : 1);
    }

    private static Region server(Side side, double width, boolean framed) {
        Label title = new Label(side.name().isEmpty() ? "?" : side.name());
        title.getStyleClass().add("jv-plain");
        Worn.style(title, "-fx-text-fill: #f4f4f7; -fx-font-weight: bold;");
        title.setMaxWidth(width - 16);
        Label where = new Label(side.under());
        where.getStyleClass().add("jv-count");
        where.setMaxWidth(width - 16);
        VBox box = new VBox(1, title, where);
        if (!side.tunnel().isEmpty()) {
            box.getChildren().add(line("wg " + side.tunnel(), KuboCard.GREY, width));
        }
        if (!side.read()) {
            box.getChildren().add(line(t("needs root"), KuboCard.AMBER, width));
        } else if (side.offers().isEmpty()) {
            box.getChildren().add(line(t("ping only"), KuboCard.GREY, width));
        } else {
            List<String> shown = side.offers().size() > 4 ? side.offers().subList(0, 4) : side.offers();
            for (String offer : shown) {
                box.getChildren().add(line("→ " + offer, KuboCard.LIGHT, width));
            }
            if (side.offers().size() > 4) {
                box.getChildren().add(line("+" + (side.offers().size() - 4), KuboCard.GREY, width));
            }
        }
        if (!side.adds().isEmpty()) {
            box.getChildren().add(line("+ " + side.adds(), KuboCard.AMBER, width));
        }
        box.setPrefWidth(width);
        box.setMaxWidth(width);
        Worn.style(box, "-fx-border-color: " + (framed ? "#d8d8e2" : "#3a3a4a") + "; -fx-border-width: 1;"
                + " -fx-padding: 6 8 6 8;");
        return box;
    }

    private static Label line(String text, Color colour, double width) {
        Label label = new Label(text);
        label.getStyleClass().add("jv-count");
        Worn.style(label, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(colour)) + ";");
        label.setMaxWidth(width - 16);
        return label;
    }
}
