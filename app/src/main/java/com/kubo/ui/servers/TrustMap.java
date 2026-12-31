package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.trust.Held;
import com.kubo.trust.Power;
import com.kubo.trust.ServerTrust;
import com.kubo.trust.TrustGraph;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow.Strand;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.scene.canvas.Canvas;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Who can enter where: the keys on the left, held by this PC, by an account of a server, or by nobody known; the
 * doors on the right, each server's accounts with the keys their authorized_keys files let in. A hair-thin line
 * joins a key to every door it opens and takes the colour of what the account behind it reaches: red for root,
 * amber for sudo that asks a password, grey for an ordinary account. A door sshd keeps shut is dashed.
 */
final class TrustMap extends Pane {

    /** Something on the map: whoever holds keys, or an account with doors. */
    sealed interface Item permits Keys, Doors {
    }

    record Keys(TrustGraph.Holder holder) implements Item {
    }

    record Doors(TrustGraph.Entry entry) implements Item {
    }

    private static final double SIDE = 250;
    private static final double SIDE_MIN = 180;
    private static final double MIDDLE_MIN = 70;
    private static final double TOP = 26;
    private static final double GROUP = 24;
    private static final double ROW = 44;
    private static final double SPACE = 10;

    private final Consumer<Item> pick;
    /** Opens a server of the session that is not open, by its place's id. */
    private final Consumer<String> open;
    private TrustGraph graph = TrustGraph.EMPTY;
    private Function<String, String> names = id -> id;
    private Item picked;

    TrustMap(Consumer<Item> pick, Consumer<String> open) {
        this.pick = pick;
        this.open = open;
        setMinSize(SIDE_MIN * 2 + MIDDLE_MIN, 0);
        widthProperty().addListener((observable, before, width) -> draw());
    }

    static Color colour(Power power) {
        return KuboCard.terminal(power.root() ? KuboCard.RED : power == Power.SUDO ? KuboCard.AMBER : KuboCard.GREY);
    }

    /** What the power is called on screen. */
    static String word(Power power) {
        return power == Power.PLAIN ? "" : t(power.word());
    }

    /** The strongest power a holder's ways reach, or null when they reach none. */
    static Power reach(TrustGraph graph, TrustGraph.Holder holder) {
        Power best = null;
        for (TrustGraph.Way way : graph.from(holder)) {
            if (way.open() && (best == null || way.to().power().ordinal() < best.ordinal())) {
                best = way.to().power();
            }
        }
        return best;
    }

    /**
     * @param names what to call each place, by its id
     */
    void show(TrustGraph shown, Function<String, String> names, Item chosen) {
        this.graph = shown == null ? TrustGraph.EMPTY : shown;
        this.names = names;
        this.picked = chosen;
        draw();
    }

    private void draw() {
        getChildren().clear();
        double width = Math.max(getWidth(), getMinWidth());
        double side = Math.max(SIDE_MIN, Math.min(SIDE + 40, (width - MIDDLE_MIN) / 2));
        double rightX = width - side;
        getChildren().addAll(head(com.kubo.i18n.Words.context("ssh", "keys"), 0, TOP - 24, false),
                head(t("doors"), rightX, TOP - 24, false));

        Map<String, Double> holderY = new HashMap<>();
        double left = TOP + 6;
        for (Map.Entry<String, List<TrustGraph.Holder>> group : holderGroups().entrySet()) {
            getChildren().add(head(groupName(group.getValue().get(0)), 0, left, true));
            left += GROUP;
            for (TrustGraph.Holder holder : group.getValue()) {
                Region row = holderRow(holder, side);
                row.relocate(0, left);
                getChildren().add(row);
                holderY.put(holder.id(), left + (ROW - 6) / 2);
                left += ROW;
            }
            left += SPACE;
        }
        if (graph.holders().isEmpty()) {
            Label none = new Label(t("no key opens a door here"));
            none.getStyleClass().add("jv-count");
            none.relocate(0, left);
            getChildren().add(none);
            left += ROW;
        }

        Map<String, Double> entryY = new HashMap<>();
        double right = TOP + 6;
        for (TrustGraph.Place place : graph.places()) {
            if (place.pc()) {
                continue;
            }
            getChildren().add(placeHead(place, rightX, right, side));
            right += GROUP;
            List<TrustGraph.Entry> here = graph.entries().stream()
                    .filter(entry -> entry.place().equals(place.id())).toList();
            for (TrustGraph.Entry entry : here) {
                Region row = entryRow(entry, side);
                row.relocate(rightX, right);
                getChildren().add(row);
                entryY.put(entry.id(), right + (ROW - 6) / 2);
                right += ROW;
            }
            if (here.isEmpty()) {
                Label none = new Label(place.read() == null ? state(place)
                        : place.read().root() ? t("no door") : t("no door it can read"));
                none.getStyleClass().add("jv-count");
                HBox said = new HBox(12, none);
                said.setAlignment(Pos.CENTER_LEFT);
                if (place.read() == null && !place.state().equals("did not answer")) {
                    // Not open, or not reached: its doors are read once it is.
                    said.getChildren().add(KuboCard.small(t("open"), () -> open.accept(place.id())));
                }
                said.relocate(rightX + 15, right);
                getChildren().add(said);
                right += place.read() == null ? 34 : 22;
            }
            right += SPACE;
        }

        List<Node> lines = new ArrayList<>();
        for (TrustGraph.Way way : graph.ways()) {
            Double from = holderY.get(way.from().id());
            Double to = entryY.get(way.to().id());
            if (from == null || to == null) {
                continue;
            }
            lines.add(curve(side - 4, from, rightX + 2, to, colour(way.to().power()), lit(way) ? 0.9 : 0.15,
                    !way.open()));
        }
        getChildren().addAll(0, lines);
        double height = Math.max(left, right) + 4;
        setPrefHeight(height);
        setMinHeight(height);
    }

    /** The holders by where they hold their keys: this PC, each server, then nobody known. */
    private Map<String, List<TrustGraph.Holder>> holderGroups() {
        Map<String, List<TrustGraph.Holder>> groups = new LinkedHashMap<>();
        for (TrustGraph.Holder holder : graph.holders()) {
            groups.computeIfAbsent(holder.kind() + "|" + holder.place(), key -> new ArrayList<>()).add(holder);
        }
        return groups;
    }

    private String groupName(TrustGraph.Holder first) {
        return switch (first.kind()) {
            case PC -> t("this PC");
            case ACCOUNT -> names.apply(first.place());
            case STRANGER -> t("held by nobody known");
        };
    }

    private boolean lit(TrustGraph.Way way) {
        if (picked == null) {
            return true;
        }
        if (picked instanceof Keys keys) {
            return keys.holder().id().equals(way.from().id());
        }
        return picked instanceof Doors doors && doors.entry().id().equals(way.to().id());
    }

    private static Label head(String text, double x, double y, boolean group) {
        Label label = new Label(text);
        label.getStyleClass().add(group ? "jv-plain" : "jv-count");
        if (group) {
            Worn.style(label, "-fx-text-fill: #d8d8e2; -fx-font-weight: bold;");
        }
        label.relocate(x, y);
        return label;
    }

    /** A server's name over its doors, with what the reading could see. */
    private Region placeHead(TrustGraph.Place place, double x, double y, double width) {
        Label name = new Label(names.apply(place.id()));
        name.getStyleClass().add("jv-plain");
        Worn.style(name, "-fx-text-fill: #d8d8e2; -fx-font-weight: bold;");
        name.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(8, name);
        row.setAlignment(Pos.BASELINE_LEFT);
        ServerTrust read = place.read();
        if (read != null) {
            Label as = new Label(read.root() ? com.kubo.i18n.Words.context("state", "read as root")
                    : t("as {0}", read.me()));
            as.getStyleClass().add("jv-count");
            as.setMinWidth(0);
            row.getChildren().add(as);
            if (!read.root() && !read.shut().isEmpty()) {
                int shut = read.shut().size();
                Label closed = new Label(shut == 1 ? t("1 needs root") : t("{0} need root", shut));
                closed.getStyleClass().add("jv-count");
                Worn.style(closed, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.AMBER)) + ";");
                closed.setMinWidth(0);
                row.getChildren().add(closed);
            }
        }
        row.setMaxWidth(width);
        row.relocate(x, y);
        return row;
    }

    private static String state(TrustGraph.Place place) {
        return place.state().isEmpty() ? t("not open") : t(place.state());
    }

    private Region holderRow(TrustGraph.Holder holder, double width) {
        Power reach = reach(graph, holder);
        Color mark = reach == null ? KuboCard.terminal(KuboCard.GREY) : colour(reach);
        Label name = new Label(holder.name());
        name.getStyleClass().add("jv-plain");
        name.setMinWidth(0);
        long opens = graph.from(holder).size();
        Label count = new Label(opens == 1 ? t("opens 1") : t("opens {0}", opens));
        count.getStyleClass().add("jv-count");
        count.setMinWidth(Region.USE_PREF_SIZE);
        HBox top = new HBox(10, name, count);
        top.setAlignment(Pos.BASELINE_LEFT);
        top.setMaxWidth(width - 24);
        boolean warn = false;
        String under;
        switch (holder.kind()) {
            case PC -> {
                Held key = holder.keys().get(0);
                under = brief(key.type(), key.fingerprint()) + " · " + (key.sealed() ? t("passphrase")
                        : t("no passphrase"));
            }
            case ACCOUNT -> {
                long exposed = holder.keys().stream().filter(Held::exposed).count();
                int keys = holder.keys().size();
                under = (keys == 1 ? t("1 key") : t("{0} keys", keys))
                        + (exposed > 0 ? " · " + t("key exposed") : "");
                warn = exposed > 0;
            }
            default -> under = brief(typeOf(holder), holder.fingerprint());
        }
        Label below = new Label(under);
        below.getStyleClass().add("jv-count");
        below.setMaxWidth(width - 24);
        if (warn) {
            Worn.style(below, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(KuboCard.RED)) + ";");
        }
        boolean chosen = picked instanceof Keys keys && keys.holder().id().equals(holder.id());
        return row(dot(mark, holder.kind() == TrustGraph.Kind.STRANGER), name, top, below, count, width, chosen,
                () -> pick.accept(new Keys(holder)));
    }

    private String typeOf(TrustGraph.Holder stranger) {
        for (TrustGraph.Way way : graph.from(stranger)) {
            if (!way.doors().isEmpty()) {
                return way.doors().get(0).key().type();
            }
        }
        return "";
    }

    private Region entryRow(TrustGraph.Entry entry, double width) {
        Color mark = colour(entry.power());
        Label name = new Label(entry.account());
        name.getStyleClass().add("jv-plain");
        name.setMinWidth(Region.USE_PREF_SIZE);
        Label power = new Label(word(entry.power()));
        power.getStyleClass().add("jv-count");
        Worn.style(power, "-fx-text-fill: " + KuboCard.hex(mark) + ";");
        power.setMinWidth(0);
        HBox top = new HBox(10, name, power);
        top.setAlignment(Pos.BASELINE_LEFT);
        top.setMaxWidth(width - 24);
        int doors = entry.doors().size();
        long strangers = graph.into(entry).stream()
                .filter(way -> way.from().kind() == TrustGraph.Kind.STRANGER).count();
        String under = (doors == 1 ? t("1 door") : t("{0} doors", doors))
                + (strangers > 0 ? " · " + (strangers == 1 ? t("1 from nobody known")
                : t("{0} from nobody known", strangers)) : "");
        String shut = shutOf(entry);
        if (shut != null && !shut.isEmpty()) {
            under += " · " + t(shut);
        }
        Label below = new Label(under);
        below.getStyleClass().add("jv-count");
        below.setMaxWidth(width - 24);
        boolean chosen = picked instanceof Doors one && one.entry().id().equals(entry.id());
        return row(dot(mark, false), name, top, below, power, width, chosen, () -> pick.accept(new Doors(entry)));
    }

    /** Why sshd keeps every door of the account shut, or null when one opens or sshd was not read. */
    private String shutOf(TrustGraph.Entry entry) {
        List<TrustGraph.Way> ways = graph.into(entry);
        if (ways.isEmpty() || ways.stream().anyMatch(TrustGraph.Way::open)) {
            return null;
        }
        return ways.get(0).shut();
    }

    static String brief(String type, String fingerprint) {
        String shortType = type == null ? "" : type.replace("ssh-", "").replace("ecdsa-sha2-nistp", "ecdsa")
                .replace("@openssh.com", "");
        String tail = fingerprint == null || fingerprint.length() < 7 ? ""
                : "…" + fingerprint.substring(fingerprint.length() - 6);
        return (shortType + " " + tail).strip();
    }

    private Region row(Region mark, Label name, Node top, Label under, Label side, double width, boolean chosen,
                       Runnable click) {
        VBox words = new VBox(0, top, under);
        words.setAlignment(Pos.CENTER_LEFT);
        HBox row = new HBox(8, mark, words);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPrefSize(width, ROW - 6);
        row.setMaxSize(width, ROW - 6);
        row.setCursor(Cursor.HAND);
        Worn.style(row, chosen ? "-fx-background-color: #d8d8e2; -fx-padding: 0 6 0 6;" : "-fx-padding: 0 6 0 6;");
        if (chosen) {
            Worn.style(name, "-fx-text-fill: #050508;");
            Worn.style(under, "-fx-text-fill: #050508;");
            Worn.style(side, "-fx-text-fill: #050508;");
        } else if (picked != null) {
            row.setOpacity(0.55);
        }
        row.setOnMouseClicked(event -> click.run());
        com.kubo.ui.Tips.later(row, name.getText() + "\n" + under.getText());
        return row;
    }

    /** A filled square; hollow for a key nobody known holds. */
    private static Region dot(Color colour, boolean hollow) {
        Region mark = new Region();
        mark.setMinSize(7, 7);
        mark.setMaxSize(7, 7);
        Worn.style(mark, hollow ? "-fx-border-color: " + KuboCard.hex(colour) + "; -fx-border-width: 1;"
                : "-fx-background-color: " + KuboCard.hex(colour) + ";");
        return mark;
    }

    private static Node curve(double x1, double y1, double x2, double y2, Color colour, double opacity,
                              boolean dashed) {
        double pull = Math.max(24, (x2 - x1) / 2);
        double left = Math.floor(x1) - 4;
        double top = Math.floor(Math.min(y1, y2)) - 4;
        Canvas curve = new Canvas(Math.ceil(x2) + 4 - left, Math.ceil(Math.max(y1, y2)) + 4 - top);
        curve.relocate(left, top);
        curve.setOpacity(opacity);
        curve.setMouseTransparent(true);
        return Worn.still(curve, gc -> {
            Strand way = Strand.cubic(x1 - left, y1 - top, x1 + pull - left, y1 - top, x2 - pull - left, y2 - top, x2 - left, y2 - top);
            if (dashed) {
                FineSigns.dashed(gc, way, colour, 1);
            } else {
                FineSigns.cable(gc, way, colour, 1);
            }
        });
    }
}
