package com.kubo.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Ctrl+K: any screen or action of Kubo by typing a few of its letters. "tas" goes to the tasks, "nac" makes a new
 * account, "fil" opens the files.
 *
 * <p>Every Kubo window answers it, the same list everywhere: what the list holds is set by the screen in front of
 * the session, the connection screen before one, the server's main screen during one.
 */
public final class Palette {

    /**
     * One thing to go to or do.
     *
     * @param kind "screen", "action", "server": said on the right of the line
     * @param hint a few words on what it is, matched as well as the name
     */
    public record Entry(String name, String hint, String kind, Runnable run) {
    }

    private static volatile java.util.function.Function<Window, List<Entry>> entries = window -> List.of();
    private static Popup shown;

    private Palette() {
    }

    /** Sets what the palette offers, asked again each time it opens. */
    public static void offer(Supplier<List<Entry>> what) {
        entries = what == null ? window -> List.of() : window -> what.get();
    }

    /** Sets what the palette offers in each window, asked again each time it opens there. */
    public static void offerFor(java.util.function.Function<Window, List<Entry>> what) {
        entries = what == null ? window -> List.of() : what;
    }

    /** True for the key that opens it: Ctrl+K, or Cmd+K on a Mac. */
    public static boolean opens(KeyEvent event) {
        return event.getCode() == KeyCode.K && event.isShortcutDown() && !event.isAltDown();
    }

    /** Opens the palette over this window. */
    public static void open(Window owner) {
        if (owner == null) {
            return;
        }
        if (shown != null) {
            shown.hide();
        }
        List<Entry> all = entries.apply(owner);
        VBox list = new VBox(0);
        TextField field = new TextField();
        field.setPromptText("go to…");
        field.getStyleClass().add("palette-field");
        int[] picked = {0};
        List<Entry> matches = new ArrayList<>();
        Popup popup = new Popup();
        Runnable fill = () -> {
            matches.clear();
            matches.addAll(match(all, field.getText()));
            picked[0] = Math.min(picked[0], Math.max(0, matches.size() - 1));
            list.getChildren().clear();
            for (int i = 0; i < matches.size() && i < 9; i++) {
                Entry entry = matches.get(i);
                int index = i;
                list.getChildren().add(row(entry, i == picked[0], () -> run(popup, entry), () -> {
                    picked[0] = index;
                }));
            }
            if (matches.isEmpty()) {
                Label none = new Label(all.isEmpty() ? "nothing to go to yet" : "nothing by that name");
                none.getStyleClass().add("home-muted");
                none.setPadding(new Insets(8, 10, 8, 10));
                list.getChildren().add(none);
            }
        };
        field.textProperty().addListener((observable, before, now) -> {
            picked[0] = 0;
            fill.run();
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            switch (event.getCode()) {
                case DOWN -> {
                    picked[0] = Math.min(picked[0] + 1, Math.min(8, matches.size() - 1));
                    fill.run();
                    event.consume();
                }
                case UP -> {
                    picked[0] = Math.max(0, picked[0] - 1);
                    fill.run();
                    event.consume();
                }
                case ENTER -> {
                    if (!matches.isEmpty()) {
                        run(popup, matches.get(picked[0]));
                    }
                    event.consume();
                }
                case ESCAPE -> {
                    popup.hide();
                    event.consume();
                }
                default -> {
                    if (opens(event)) {
                        popup.hide();
                        event.consume();
                    }
                }
            }
        });
        Label keys = new Label("↑ ↓  ·  enter  ·  esc");
        keys.getStyleClass().add("home-muted");
        VBox card = new VBox(10, field, list, keys);
        card.getStyleClass().addAll("float-card", "palette-card");
        card.setPadding(new Insets(14, 14, 12, 14));
        card.setPrefWidth(560);
        if (owner.getScene() != null) {
            card.getStylesheets().addAll(owner.getScene().getStylesheets());
        }
        popup.getContent().add(card);
        popup.setAutoHide(true);
        popup.setOnHidden(event -> {
            if (shown == popup) {
                shown = null;
            }
        });
        fill.run();
        shown = popup;
        popup.show(owner, owner.getX() + (owner.getWidth() - 560) / 2, owner.getY() + Math.min(160,
                owner.getHeight() * 0.18));
        field.requestFocus();
    }

    private static void run(Popup popup, Entry entry) {
        popup.hide();
        entry.run().run();
    }

    private static HBox row(Entry entry, boolean picked, Runnable run, Runnable hover) {
        Label name = new Label(entry.name());
        name.getStyleClass().add(picked ? "palette-name-on" : "palette-name");
        name.setMnemonicParsing(false);
        Label hint = new Label(entry.hint());
        hint.getStyleClass().add("home-muted");
        hint.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label kind = new Label(entry.kind());
        kind.getStyleClass().add("palette-kind");
        kind.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(10, name, hint, gap, kind);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(7, 10, 7, 10));
        row.getStyleClass().add(picked ? "palette-row-on" : "palette-row");
        row.setCursor(Cursor.HAND);
        row.setOnMouseClicked(event -> run.run());
        row.setOnMouseEntered(event -> hover.run());
        return row;
    }

    /**
     * The entries matching what was typed, best first: a name that starts with it, then a word of the name that
     * does, then a name holding it, then the letters in their order anywhere in the name or the hint.
     */
    static List<Entry> match(List<Entry> all, String typed) {
        String query = typed == null ? "" : typed.strip().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            return all;
        }
        List<Entry> found = new ArrayList<>();
        List<Integer> scores = new ArrayList<>();
        for (Entry entry : all) {
            int score = score(entry, query);
            if (score > 0) {
                int at = 0;
                while (at < scores.size() && scores.get(at) >= score) {
                    at++;
                }
                found.add(at, entry);
                scores.add(at, score);
            }
        }
        return found;
    }

    private static int score(Entry entry, String query) {
        String name = entry.name().toLowerCase(Locale.ROOT);
        String hint = entry.hint().toLowerCase(Locale.ROOT);
        if (name.startsWith(query)) {
            return 100;
        }
        for (String word : name.split("[^a-z0-9]+")) {
            if (word.startsWith(query)) {
                return 80;
            }
        }
        if (name.contains(query)) {
            return 60;
        }
        if (initials(name).startsWith(query)) {
            return 50;
        }
        if (inOrder(name, query)) {
            return 30;
        }
        if (hint.contains(query)) {
            return 20;
        }
        return inOrder(hint, query) ? 10 : 0;
    }

    private static String initials(String name) {
        StringBuilder out = new StringBuilder();
        for (String word : name.split("[^a-z0-9]+")) {
            if (!word.isEmpty()) {
                out.append(word.charAt(0));
            }
        }
        return out.toString();
    }

    private static boolean inOrder(String text, String query) {
        int at = 0;
        for (char c : query.toCharArray()) {
            at = text.indexOf(c, at);
            if (at < 0) {
                return false;
            }
            at++;
        }
        return true;
    }
}
