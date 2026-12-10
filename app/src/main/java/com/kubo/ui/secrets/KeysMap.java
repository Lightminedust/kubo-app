package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.model.secrets.Secrets;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.CubicCurve;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Who holds each secret, the secret, and what it opens: three columns joined by hair-thin lines. An account on the
 * left, its keys and tokens in the middle, each one two lines of words (its name; what it is and what is wrong),
 * and on the right the places they open, GitHub, a registry, a site, this server. A line to a place is in the
 * colour of how the secret is kept, so a red line is a way in that others may borrow.
 */
final class KeysMap extends Pane {

    static final double HOLDER = 110;
    static final double SECRET_X = 160;
    static final double SECRET = 270;
    /** The least room between the secrets and the places, for the lines. */
    static final double GAP = 48;
    static final double TARGET = 170;
    static final double HEAD = 26;
    private static final double ROW = 42;
    private static final double GROUP_GAP = 14;

    private final Consumer<Secrets.Secret> pick;
    private final Map<Secrets.Secret, Region> rows = new LinkedHashMap<>();
    private Secrets.Secret picked;
    private List<Secrets.Secret> last = List.of();
    /** Where the places start: as far right as the width allows, so the lines have room. */
    private double targetX = SECRET_X + SECRET + GAP;
    /** How wide a secret's row is: narrower when the map is. */
    private double secretWidth = SECRET;

    KeysMap(Consumer<Secrets.Secret> pick) {
        this.pick = pick;
        setMinSize(SECRET_X + 190 + GAP + 110, 0);
        widthProperty().addListener((observable, before, width) -> {
            double room = width.doubleValue();
            double row = Math.max(190, Math.min(SECRET, room - SECRET_X - GAP - 130));
            double wanted = SECRET_X + row + Math.max(GAP, Math.min(160, room - SECRET_X - row - TARGET));
            if (Math.abs(wanted - targetX) > 1 || Math.abs(row - secretWidth) > 1) {
                targetX = wanted;
                secretWidth = row;
                show(last, picked);
            }
        });
    }

    static Color colour(Secrets.Tone tone) {
        return KuboCard.terminal(switch (tone) {
            case BAD -> KuboCard.RED;
            case WARN -> KuboCard.AMBER;
            case OK -> KuboCard.GREEN;
            case UNSEEN -> KuboCard.GREY;
        });
    }

    void show(List<Secrets.Secret> secrets, Secrets.Secret chosen) {
        getChildren().clear();
        rows.clear();
        last = secrets;
        picked = chosen;
        getChildren().addAll(head(t("held by"), 0), head(t("secret"), SECRET_X), head(t("opens"), targetX + 8));
        // Grouped by who holds them, in the order they come: the worst first.
        Map<String, List<Secrets.Secret>> byHolder = new LinkedHashMap<>();
        for (Secrets.Secret secret : secrets) {
            byHolder.computeIfAbsent(secret.owner(), owner -> new ArrayList<>()).add(secret);
        }
        List<Node> lines = new ArrayList<>();
        Map<String, List<Double>> targets = new LinkedHashMap<>();
        Map<String, List<Secrets.Secret>> targetSecrets = new LinkedHashMap<>();
        double y = HEAD + 4;
        for (Map.Entry<String, List<Secrets.Secret>> group : byHolder.entrySet()) {
            double top = y;
            for (Secrets.Secret secret : group.getValue()) {
                Region row = secretRow(secret);
                row.relocate(SECRET_X, y);
                getChildren().add(row);
                rows.put(secret, row);
                double middle = y + ROW / 2 - 2;
                if (!secret.opens().isBlank()) {
                    for (String place : secret.opens().split(",\\s*")) {
                        targets.computeIfAbsent(place, p -> new ArrayList<>()).add(middle);
                        targetSecrets.computeIfAbsent(place, p -> new ArrayList<>()).add(secret);
                    }
                }
                y += ROW;
            }
            double middle = (top + y - ROW) / 2 + ROW / 2 - 2;
            Region holder = holder(group.getKey(), group.getValue().size());
            holder.relocate(0, middle - 16);
            getChildren().add(holder);
            for (Secrets.Secret secret : group.getValue()) {
                double sy = rows.get(secret).getLayoutY() + ROW / 2 - 2;
                lines.add(curve(HOLDER, middle, SECRET_X - 6, sy, Color.web("#3a3a4a"), picked == null
                        || picked == secret ? 0.9 : 0.25));
            }
            y += GROUP_GAP;
        }

        // Places, each at the height of the secrets that open it, pushed apart when they would touch.
        List<Map.Entry<String, Double>> places = new ArrayList<>();
        targets.forEach((place, heights) -> places.add(Map.entry(place,
                heights.stream().mapToDouble(Double::doubleValue).average().orElse(0))));
        places.sort(Map.Entry.comparingByValue());
        double floor = HEAD;
        for (Map.Entry<String, Double> place : places) {
            double at = Math.max(place.getValue(), floor + 18);
            floor = at + 18;
            Label name = new Label(place(place.getKey()));
            name.getStyleClass().add("jv-plain");
            name.setMaxWidth(Math.max(60, getWidth() - targetX - 10));
            name.relocate(targetX + 8, at - 9);
            getChildren().add(name);
            for (Secrets.Secret secret : targetSecrets.get(place.getKey())) {
                double sy = rows.get(secret).getLayoutY() + ROW / 2 - 2;
                lines.add(curve(SECRET_X + secretWidth, sy, targetX, at, colour(secret.tone()), picked == null
                        || picked == secret ? 0.85 : 0.15));
            }
            Region dot = new Region();
            dot.setMinSize(5, 5);
            dot.setMaxSize(5, 5);
            dot.setStyle("-fx-background-color: #d8d8e2;");
            dot.relocate(targetX - 1, at - 2.5);
            getChildren().add(dot);
        }
        getChildren().addAll(0, lines);
        double height = Math.max(y, floor) + 8;
        setPrefSize(SECRET_X + SECRET + GAP + TARGET, height);
        setMinHeight(height);
    }

    /** A place in the reader's words: "ssh as deploy" is said in French too. */
    static String place(String place) {
        return place.startsWith("ssh as ") ? t("ssh as {0}", place.substring("ssh as ".length())) : place;
    }

    private static Label head(String text, double x) {
        Label label = new Label(text);
        label.getStyleClass().add("jv-count");
        label.relocate(x, 2);
        return label;
    }

    private Region holder(String owner, int count) {
        Label name = new Label(owner.equals("*") ? t("everyone") : owner);
        name.getStyleClass().add("jv-key");
        name.setStyle("-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.GREEN)) + "; -fx-font-weight: bold;");
        Label under = new Label(count == 1 ? t("1 secret") : t("{0} secrets", count));
        under.getStyleClass().add("jv-count");
        VBox box = new VBox(0, name, under);
        box.setPrefWidth(HOLDER);
        box.setMaxWidth(HOLDER);
        box.setAlignment(Pos.CENTER_RIGHT);
        return box;
    }

    private Region secretRow(Secrets.Secret secret) {
        Color tone = colour(secret.tone());
        Region mark = new Region();
        mark.setMinSize(7, 7);
        mark.setMaxSize(7, 7);
        mark.setStyle("-fx-background-color: " + KuboCard.hex(tone) + ";");
        Label name = new Label(secret.name());
        name.getStyleClass().add("jv-plain");
        name.setMaxWidth(secretWidth - 20);
        String first = secret.flags().isEmpty() ? "" : "  ·  " + t(secret.flags().get(0));
        Label under = new Label(t(secret.kind().word()) + first);
        under.getStyleClass().add("jv-count");
        if (!first.isEmpty()) {
            under.setStyle("-fx-text-fill: " + KuboCard.hex(tone) + ";");
        }
        under.setMaxWidth(secretWidth - 20);
        VBox words = new VBox(0, name, under);
        HBox row = new HBox(8, mark, words);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPrefSize(secretWidth, ROW - 4);
        row.setMaxSize(secretWidth, ROW - 4);
        row.setCursor(Cursor.HAND);
        row.setStyle(secret == picked ? "-fx-background-color: #d8d8e2; -fx-padding: 0 6 0 6;"
                : "-fx-padding: 0 6 0 6;");
        if (secret == picked) {
            name.setStyle("-fx-text-fill: #050508;");
            under.setStyle("-fx-text-fill: #050508;");
        } else if (picked != null) {
            row.setOpacity(0.55);
        }
        row.setOnMouseClicked(event -> pick.accept(secret));
        return row;
    }

    private static Node curve(double x1, double y1, double x2, double y2, Color colour, double opacity) {
        double pull = Math.max(24, (x2 - x1) / 2);
        CubicCurve curve = new CubicCurve(x1, y1, x1 + pull, y1, x2 - pull, y2, x2, y2);
        curve.setFill(null);
        curve.setStroke(colour);
        curve.setStrokeWidth(1);
        curve.setOpacity(opacity);
        curve.setMouseTransparent(true);
        return curve;
    }
}
