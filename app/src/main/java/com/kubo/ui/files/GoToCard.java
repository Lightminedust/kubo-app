package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.Place;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Going somewhere without walking there. A path is typed, each folder of it offering what it holds; anything else typed
 * looks among what this server runs, so that a site, a service or a container leads to its folder.
 */
final class GoToCard extends KuboCard {

    /** Rows offered at most. */
    private static final int OFFERED = 80;

    /** One line offered: what it writes in the field, and where it leads. */
    private record Row(HBox node, String path, boolean folder) {
    }

    private final FilesView view;
    private final Field field;
    private final VBox rows = new VBox(0);
    private final PauseTransition settle = new PauseTransition(Duration.millis(160));
    private List<Row> offered = List.of();
    private int lit = -1;
    /** The folder this card looks under, or empty for the whole server. */
    private final String under;

    GoToCard(FilesView view, String typed) {
        super(Glyph.Kind.FOLDER, BranchStyle.FOLDER, view.serverName(), "", view::hideCard);
        setMark(t("go to"));
        this.view = view;
        boolean inside = typed.length() > 1 && typed.endsWith("/");
        under = inside ? typed.substring(0, typed.length() - 1) : "";
        setSubtitle(under);
        setPrefWidth(620);
        setMaxWidth(620);
        setMaxHeight(Region.USE_PREF_SIZE);
        fitHeight(Math.max(300, view.getHeight() - 120));
        field = Field.text(null, t("/a/path, a site, a service"), inside ? "" : typed);
        TextField input = (TextField) field.input();
        add(field);
        add(rows);
        settle.setOnFinished(event -> offer());
        input.textProperty().addListener((observable, before, now) -> {
            say(Tone.NOTE, "");
            settle.playFromStart();
        });
        input.addEventFilter(KeyEvent.KEY_PRESSED, this::key);
        offer();
        javafx.application.Platform.runLater(() -> {
            input.requestFocus();
            input.end();
        });
    }

    private void key(KeyEvent event) {
        if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.UP) {
            light(lit + (event.getCode() == KeyCode.DOWN ? 1 : -1));
        } else if (event.getCode() == KeyCode.TAB) {
            if (!offered.isEmpty()) {
                write(offered.get(Math.max(0, lit)));
            }
        } else if (event.getCode() == KeyCode.ENTER) {
            String typed = field.text().strip();
            if (lit >= 0 && lit < offered.size()) {
                go(offered.get(lit).path());
            } else if (typed.startsWith("/")) {
                go(typed);
            } else if (!offered.isEmpty()) {
                go(offered.get(0).path());
            }
        } else {
            return;
        }
        event.consume();
    }

    /** Puts a line in the field as if it had been typed, so that what is in the folder is offered next. */
    private void write(Row row) {
        TextField input = (TextField) field.input();
        input.setText(row.path() + (row.folder() && !row.path().endsWith("/") ? "/" : ""));
        input.end();
    }

    private void go(String path) {
        view.hideCard();
        view.goTo(path);
    }

    private void light(int to) {
        if (offered.isEmpty()) {
            return;
        }
        if (lit >= 0 && lit < offered.size()) {
            offered.get(lit).node().getStyleClass().remove("kmenu-lit");
        }
        lit = Math.clamp(to, 0, offered.size() - 1);
        offered.get(lit).node().getStyleClass().add("kmenu-lit");
    }

    private void offer() {
        String typed = field.text().strip();
        if (typed.startsWith("/")) {
            int slash = typed.lastIndexOf('/');
            String folder = slash == 0 ? "/" : typed.substring(0, slash);
            String start = typed.substring(slash + 1);
            view.listed(folder, entries -> {
                if (field.text().strip().equals(typed)) {
                    entries(entries, start);
                }
            });
        } else {
            places(typed.toLowerCase(Locale.ROOT));
        }
    }

    /** What a folder holds whose name starts as typed, folders first; hidden ones only once a dot is typed. */
    void entries(List<RemoteEntry> entries, String start) {
        String wanted = start.toLowerCase(Locale.ROOT);
        List<Node> nodes = new ArrayList<>();
        List<Row> found = new ArrayList<>();
        for (RemoteEntry entry : entries) {
            if (found.size() >= OFFERED) {
                break;
            }
            String name = entry.name().toLowerCase(Locale.ROOT);
            if (!name.startsWith(wanted) || name.startsWith(".") && !wanted.startsWith(".")) {
                continue;
            }
            Label use = Parts.quiet(PlaceWords.said(view, entry));
            use.setMaxWidth(Double.MAX_VALUE);
            use.setAlignment(Pos.CENTER_RIGHT);
            HBox.setHgrow(use, Priority.ALWAYS);
            HBox node = row(entry.path(), EntryName.of(entry, 12), use);
            found.add(new Row(node, entry.path(), entry.isDirectory()));
            nodes.add(node);
        }
        show(nodes, found);
    }

    /** What this server runs, by what it is, each leading to its folder. */
    private void places(String wanted) {
        List<Place> known = under.isEmpty() ? view.places().all() : view.places().under(under);
        List<Node> nodes = new ArrayList<>();
        List<Row> found = new ArrayList<>();
        Place.Kind kind = null;
        for (Place place : known) {
            if (found.size() >= OFFERED) {
                break;
            }
            if (known.stream().anyMatch(other -> other.same(place) && place.path().startsWith(other.path() + "/"))) {
                // Its folder is offered: not its program in it as well.
                continue;
            }
            String name = place.name().isEmpty() ? t("site") : place.name();
            if (!wanted.isEmpty() && !(PlaceWords.said(place) + " " + place.path()).toLowerCase(Locale.ROOT)
                    .contains(wanted)) {
                continue;
            }
            if (place.kind() != kind) {
                kind = place.kind();
                Label title = new Label(PlaceWords.kind(place));
                title.getStyleClass().add("fetch-key");
                title.setPadding(new Insets(nodes.isEmpty() ? 0 : 10, 0, 3, 0));
                nodes.add(title);
            }
            Label title = new Label(name);
            title.getStyleClass().add("kmenu-name");
            title.setMinWidth(Region.USE_PREF_SIZE);
            title.setMnemonicParsing(false);
            Label path = Parts.quiet(place.path());
            path.setTextOverrun(javafx.scene.control.OverrunStyle.CENTER_ELLIPSIS);
            path.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(path, Priority.ALWAYS);
            Label state = Parts.quiet(PlaceWords.state(place));
            state.setMinWidth(Region.USE_PREF_SIZE);
            Worn.style(state, "-fx-text-fill: " + hex(PlaceWords.colour(place)) + ";");
            HBox node = row(place.path(), title, path, state);
            found.add(new Row(node, place.path(), true));
            nodes.add(node);
        }
        show(nodes, found);
    }

    private HBox row(String path, Node... parts) {
        HBox row = Parts.row(parts);
        Worn.style(row, "-fx-padding: 4 8 4 8;");
        row.setOnMouseClicked(event -> go(path));
        return row;
    }

    private void show(List<Node> nodes, List<Row> found) {
        offered = found;
        lit = -1;
        rows.getChildren().setAll(nodes);
        if (found.isEmpty() && !field.text().isBlank()) {
            rows.getChildren().setAll(line(t("nothing found")));
        }
    }
}
