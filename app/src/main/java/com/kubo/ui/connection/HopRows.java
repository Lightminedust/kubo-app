package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.Hops;
import com.kubo.connection.Hops.Between;
import com.kubo.connection.Reach.Asks;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.keys.KeyRing;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Check;
import com.kubo.ui.look.Brush;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The servers in between, one under the other: what signs in to each, what is still to be typed for it, and what else could sign in. */
final class HopRows extends VBox {

    interface Hands {
        List<KeyRing.Entry> mine();

        /** This computer's own chooser, or null when nothing was chosen. */
        String choose(String near);

        /** Goes to one that is saved. */
        void open(String id);

        /** What signs in to one of them is no longer the same. */
        void changed();
    }

    /**
     * What is to be kept of one of them once it was gone through.
     *
     * @param by     what signs in to it, or null for what signs in to the server at the end
     * @param before those in between that lead to it
     * @param secret true to keep what was typed for it
     */
    record Keep(Between hop, SavedSession by, String before, boolean secret) {
    }

    private final class Line {
        private final PasswordField secret = new PasswordField();
        private final Check keep = new Check(t("remember it"), "", false, on -> { });
        private final Button change = Sheet.link(t("change"), () -> { });

        private Line() {
            secret.getStyleClass().add("kfield");
            secret.setPrefWidth(118);
            keep.setMinWidth(USE_PREF_SIZE);
        }
    }

    private final Hands hands;
    private final boolean remembers;
    /** What was typed stays with the one it is for while the others change. */
    private final Map<String, Line> lines = new HashMap<>();
    /** What was chosen here, by address; empty for the same as the server at the end. */
    private final Map<String, Optional<SavedSession>> given = new HashMap<>();
    private List<Between> hops = List.of();
    private Auth own = Auth.PASSWORD;
    private String ownKey = "";
    private boolean saves = true;
    private ContextMenu menu;

    HopRows(Hands hands, boolean remembers) {
        super(8);
        this.hands = hands;
        this.remembers = remembers;
        setMinWidth(0);
        Sheet.show(this, false);
    }

    /** Another server is in the form: nothing chosen here holds for it. */
    void clear() {
        lines.values().forEach(one -> one.secret.clear());
        lines.clear();
        given.clear();
    }

    /**
     * @param read  as they are saved and known
     * @param own   what signs in to the server at the end
     * @param key   its key, as a session keeps it, or empty
     * @param saves true when what is chosen here will be kept
     */
    void show(List<Between> read, Auth own, String key, boolean saves) {
        this.own = own;
        this.ownKey = key;
        this.saves = saves;
        hops = read.stream().map(one -> {
            Optional<SavedSession> chosen = given.get(Hops.address(one.target()));
            Between its = chosen == null ? one : one.with(chosen.orElse(null));
            // The same key: its passphrase is typed once.
            return Hops.shares(its.by(), own, key) ? its.with(null) : its;
        }).toList();
        getChildren().setAll(hops.stream().map(this::row).toList());
        Sheet.show(this, !hops.isEmpty());
    }

    List<Between> hops() {
        return hops;
    }

    /** What signs in to the last of them. */
    void lastWith(String keyFile) {
        if (!hops.isEmpty()) {
            Between last = hops.get(hops.size() - 1);
            given.put(Hops.address(last.target()), Optional.of(Hops.access(last.target(), Auth.KEY, keyFile)));
        }
    }

    // What is asked

    /** The first of them that something must be typed for, or null. */
    Between missing() {
        return hops.stream().filter(one -> asks(one) && line(one).secret.getText().isEmpty()).findFirst().orElse(null);
    }

    /** The first of them whose key file is not there, or null. */
    Between lost() {
        return hops.stream().filter(one -> one.asks() == Asks.KEY_FILE).findFirst().orElse(null);
    }

    private static boolean asks(Between one) {
        Asks asks = one.asks();
        return asks == Asks.PASSWORD || asks == Asks.PASSPHRASE;
    }

    void ask(Between one) {
        PasswordField field = line(one).secret;
        if (field.getScene() != null && field.getParent() != null) {
            field.requestFocus();
        }
    }

    /** What was typed for them, by what signs in to each; it is gone from the fields once it is taken. */
    Map<String, char[]> take() {
        Map<String, char[]> all = new HashMap<>();
        for (Between one : hops) {
            PasswordField field = line(one).secret;
            if (one.by() != null && !field.getText().isEmpty()) {
                all.put(one.by().id(), field.getText().toCharArray());
            }
            field.clear();
        }
        return all;
    }

    /** What is to be kept of them when this opens: read before what was typed is taken. */
    List<Keep> keeps() {
        List<Keep> all = new ArrayList<>();
        for (int i = 0; saves && i < hops.size(); i++) {
            Between one = hops.get(i);
            Line line = line(one);
            boolean secret = one.by() != null && line.keep.on() && !line.secret.getText().isEmpty() && remembers;
            if (secret || given.containsKey(Hops.address(one.target()))) {
                all.add(new Keep(one, one.by(), Hops.text(hops.subList(0, i).stream().map(Between::target).toList()), secret));
            }
        }
        return all;
    }

    // One of them

    private Line line(Between one) {
        return lines.computeIfAbsent(Hops.address(one.target()), key -> new Line());
    }

    private Region row(Between one) {
        Line line = line(one);
        Asks asks = one.asks();
        boolean lost = asks == Asks.KEY_FILE;
        Canvas sign = new Canvas(24, 20);
        MapSigns.rack(Brush.of(sign), 1, 10, 22, 16, lost ? FineSigns.FAULT : MapSigns.DIM, false, one.by() == null || !one.saved());
        Label name = Sheet.words(one.title());
        name.setWrapText(false);
        name.setMinWidth(0);
        Label with = Sheet.quiet(with(one, asks));
        with.setWrapText(false);
        with.setMinWidth(0);
        Sheet.tone(with, lost ? "bad" : "");
        VBox said = new VBox(1, name, with);
        said.setMinWidth(0);
        HBox.setHgrow(said, Priority.ALWAYS);
        line.change.setMinWidth(USE_PREF_SIZE);
        line.change.setOnAction(event -> choose(one));
        HBox top = new HBox(8, sign, said, line.change);
        top.setAlignment(Pos.CENTER_LEFT);
        if (!asks(one)) {
            line.secret.clear();
            return top;
        }
        line.secret.setPromptText(asks == Asks.PASSWORD ? t("password") : t("passphrase"));
        // Beside it, or under it where there is no room.
        FlowPane typed = new FlowPane(12, 5, line.secret);
        typed.setPrefWrapLength(120);
        // What is chosen here is kept with it; what only ~/.ssh/config knows has nowhere to keep it.
        if (remembers && saves && (one.saved() || given.containsKey(Hops.address(one.target())))) {
            typed.getChildren().add(line.keep);
        }
        typed.setAlignment(Pos.CENTER_LEFT);
        typed.setPadding(new Insets(0, 0, 0, 32));
        VBox both = new VBox(5, top, typed);
        both.setMinWidth(0);
        return both;
    }

    private String with(Between one, Asks asks) {
        SavedSession by = one.by();
        if (by == null) {
            return switch (own) {
                case PASSWORD -> t("same password");
                case KEY -> t("same key");
                case AGENT -> t("same agent");
            };
        }
        return switch (by.auth()) {
            case PASSWORD -> asks == Asks.PASSWORD ? t("password") : t("password") + " · " + t("remembered");
            case AGENT -> by.agentKeyName().isEmpty() ? t("key agent") : t("key agent") + " · " + by.agentKeyName();
            case KEY -> asks == Asks.KEY_FILE ? t("file not there") + " · " + name(by.keyFile()) : t("key") + " · " + name(by.keyFile());
        };
    }

    private String name(String file) {
        return hands.mine().stream().filter(one -> KeysSheet.same(one.privateFile(), file)).map(KeyRing.Entry::name).findFirst()
                .orElseGet(() -> file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1));
    }

    /** All that could sign in to it. */
    void choose(Between one) {
        List<MenuItem> items = new ArrayList<>();
        if (one.by() != null) {
            items.add(item(switch (own) {
                case PASSWORD -> t("same password");
                case KEY -> t("same key");
                case AGENT -> t("same agent");
            }, () -> give(one, null)));
        }
        items.add(item(t("password"), () -> give(one, Hops.access(one.target(), Auth.PASSWORD, ""))));
        items.add(item(t("key agent"), () -> give(one, Hops.access(one.target(), Auth.AGENT, ""))));
        items.add(new SeparatorMenuItem());
        for (KeyRing.Entry key : hands.mine()) {
            if (!key.publicOnly()) {
                items.add(item(key.name() + "   " + key.shortType() + (key.protection().equals("passphrase") ? "   " + t("locked") : ""),
                        () -> give(one, Hops.access(one.target(), Auth.KEY, key.privateFile()))));
            }
        }
        items.add(item(t("a key file"), () -> {
            String file = hands.choose(one.by() != null && one.by().auth() == Auth.KEY ? one.by().keyFile() : "");
            if (file != null) {
                give(one, Hops.access(one.target(), Auth.KEY, file));
            }
        }));
        if (one.saved() && one.by() != null) {
            items.add(new SeparatorMenuItem());
            items.add(item(t("open {0}", one.title()), () -> hands.open(one.by().id())));
        }
        if (menu != null) {
            menu.hide();
        }
        menu = new ContextMenu(items.toArray(MenuItem[]::new));
        menu.getStyleClass().add("redis-context-menu");
        menu.setAutoHide(true);
        menu.show(line(one).change, Side.BOTTOM, 0, 4);
    }

    private void give(Between one, SavedSession by) {
        given.put(Hops.address(one.target()), Optional.ofNullable(by));
        line(one).secret.clear();
        hands.changed();
        ask(one);
    }

    private static MenuItem item(String words, Runnable act) {
        MenuItem item = new MenuItem(words);
        item.setMnemonicParsing(false);
        item.setOnAction(event -> act.run());
        return item;
    }
}
