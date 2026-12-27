package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A quick look at one path of the server, inside the screen that asked: the beginning of a file as text, or what
 * a folder holds, each entry of which can be looked at in turn. Not a file manager: a glance, without leaving
 * where you are.
 */
public final class PathPeek extends VBox {

    /** Where the look comes from. Both answer on the UI thread, once the server has. */
    public interface Source {

        void list(String path, Consumer<DirectoryListing> done);

        /**
         * The beginning of a file; "@@binary SIZE" for one that is not text, "@@closed" for one this account
         * cannot read, or a text starting with "!" for what went wrong.
         */
        void read(String path, Consumer<String> done);
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());
    /** What a file shows of itself, at most: the reader sends no more. */
    private static final int LARGEST = 65_536;

    private final Source source;
    private final Consumer<String> edit;
    private final Label where = new Label();
    private final Button up = ghost(t("up one folder"));
    private final Button editButton = ghost(t("edit"));
    private final HBox top = new HBox(12);
    private final StackPane body = new StackPane();
    private final Pulse pulse = new Pulse();
    private String path = "";
    private long asked;

    /**
     * @param edit opens a file in the editor, or null when this screen has none
     */
    public PathPeek(Source source, Consumer<String> edit) {
        this.source = source;
        this.edit = edit;
        setSpacing(8);
        setMinHeight(0);
        where.getStyleClass().add("peek-path");
        where.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        where.setMinWidth(0);
        HBox.setHgrow(where, Priority.ALWAYS);
        where.setMaxWidth(Double.MAX_VALUE);
        up.setOnAction(event -> {
            String parent = parentOf(path);
            if (!parent.equals(path)) {
                show(parent, true);
            }
        });
        editButton.getStyleClass().add("apps-lit");
        editButton.setOnAction(event -> {
            if (this.edit != null) {
                this.edit.accept(path);
            }
        });
        top.getChildren().addAll(up, where, editButton);
        top.setAlignment(Pos.CENTER_LEFT);
        body.setMinHeight(0);
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().addAll(top, body);
        empty("");
    }

    /** A way back to what the look took the place of, at the end of its line. */
    public void leaving(String words, Runnable leave) {
        Button back = ghost(words);
        back.setOnAction(event -> leave.run());
        top.getChildren().add(back);
    }

    /** Looks at a path: its text when it is a file, its entries when it is a folder. */
    public void show(String target, boolean folder) {
        path = target;
        lastWasFolder = folder;
        if (!watching) {
            watching = true;
            // A look taken before root came on said "needs root": take it again.
            RootWatch.attach(this, () -> {
                if (path != null) {
                    show(path, lastWasFolder);
                }
            });
        }
        long mine = ++asked;
        where.setText(target);
        up.setDisable(target.equals("/"));
        editButton.setVisible(false);
        editButton.setManaged(false);
        pulse.setText(t("reading"));
        pulse.setRunning(true);
        body.getChildren().setAll(pulse);
        if (folder) {
            source.list(target, listing -> {
                if (mine == asked) {
                    showFolder(listing);
                }
            });
        } else {
            source.read(target, text -> {
                if (mine == asked) {
                    showFile(text);
                }
            });
        }
    }

    private boolean lastWasFolder;
    private boolean watching;

    public String path() {
        return path;
    }

    private void showFile(String text) {
        pulse.setRunning(false);
        if (text.startsWith("!")) {
            empty(text.substring(1));
            return;
        }
        if (text.startsWith("@@closed")) {
            empty(t("needs root"));
            return;
        }
        if (text.startsWith("@@binary")) {
            String size = text.substring(8).strip();
            empty(t("not text") + (size.isEmpty() ? "" : "  ·  " + bytes(size)));
            return;
        }
        if (text.isEmpty()) {
            empty(t("empty"));
            return;
        }
        editButton.setVisible(edit != null);
        editButton.setManaged(edit != null);
        TextArea area = new TextArea(text.length() >= LARGEST ? text + "\n… " + t("the first 64 KB only") : text);
        area.setEditable(false);
        area.setWrapText(true);
        area.getStyleClass().addAll("redis-diagnostic-output", "peek-text");
        area.setMinHeight(0);
        var format = StructuredView.formatOf(path);
        if (format.isPresent() && text.length() < LARGEST && StructuredView.worthShowing(format.get(), text)) {
            // Shown for what it holds; the plain text stays under a click.
            javafx.scene.Node view = StructuredView.viewOf(format.get(), text, path);
            Button asText = ghost(t("as text"));
            asText.setOnAction(event -> body.getChildren().setAll(area));
            VBox shown = new VBox(6, view, asText);
            VBox.setVgrow(view, Priority.ALWAYS);
            shown.setMinHeight(0);
            body.getChildren().setAll(shown);
            return;
        }
        body.getChildren().setAll(area);
    }

    private void showFolder(DirectoryListing listing) {
        pulse.setRunning(false);
        if (listing.failed()) {
            empty(listing.error() == null || listing.error().isBlank() ? t("unreadable")
                    : listing.error().strip().lines().findFirst().orElse(""));
            if (!listing.answered()) {
                Missed.in(this, () -> show(path, lastWasFolder));
            }
            return;
        }
        List<RemoteEntry> entries = new ArrayList<>(listing.entries());
        entries.sort((a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1)
                : a.name().compareToIgnoreCase(b.name()));
        if (entries.isEmpty()) {
            empty(t("an empty folder"));
            return;
        }
        VBox rows = new VBox(0);
        for (RemoteEntry entry : entries.subList(0, Math.min(400, entries.size()))) {
            rows.getChildren().add(row(entry));
        }
        if (entries.size() > 400 || listing.truncated()) {
            Label more = new Label(t("and more"));
            more.getStyleClass().add("home-muted");
            more.setPadding(new Insets(6, 0, 0, 4));
            rows.getChildren().add(more);
        }
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        scroll.setMinHeight(0);
        body.getChildren().setAll(scroll);
    }

    private HBox row(RemoteEntry entry) {
        boolean folder = entry.isDirectory();
        Region mark = new Region();
        mark.setMinSize(8, 8);
        mark.setMaxSize(8, 8);
        mark.getStyleClass().add(folder ? "peek-mark-folder" : "peek-mark-file");
        Label name = new Label(entry.name() + (folder ? "/" : ""));
        name.getStyleClass().add(entry.isHidden() ? "peek-name-hidden" : folder ? "peek-name-folder" : "peek-name");
        name.setMinWidth(0);
        name.setMnemonicParsing(false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label size = new Label(folder ? "" : bytes(String.valueOf(entry.sizeBytes())));
        size.getStyleClass().add("home-muted");
        size.setMinWidth(Region.USE_PREF_SIZE);
        Label when = new Label(entry.modified().getEpochSecond() == 0 ? "" : DAY.format(entry.modified())
                .toLowerCase(Locale.ROOT));
        when.getStyleClass().add("home-muted");
        when.setMinWidth(when.getText().isEmpty() ? 0 : 90);
        when.setAlignment(Pos.CENTER_RIGHT);
        HBox row = new HBox(8, mark, name, gap, size, when);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(3, 4, 3, 4));
        row.getStyleClass().add("peek-row");
        boolean opens = folder ? entry.readable() : entry.type() == RemoteEntry.Type.FILE
                || entry.type() == RemoteEntry.Type.LINK;
        if (opens) {
            row.setCursor(Cursor.HAND);
            row.setOnMouseClicked(event -> show(entry.path(), folder));
        }
        return row;
    }

    private void empty(String text) {
        pulse.setRunning(false);
        Label said = new Label(text);
        said.getStyleClass().add("home-muted");
        said.setWrapText(true);
        StackPane.setAlignment(said, Pos.TOP_LEFT);
        StackPane.setMargin(said, new Insets(6, 0, 0, 2));
        body.getChildren().setAll(said);
    }

    private static String parentOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    private static String bytes(String text) {
        long size;
        try {
            size = Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return text;
        }
        return com.kubo.ui.scope.Format.bytes(size);
    }

    private static Button ghost(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }
}
