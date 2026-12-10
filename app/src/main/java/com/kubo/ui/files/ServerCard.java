package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileBrowser;
import com.kubo.links.Access;
import com.kubo.model.files.Account;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.SpineList;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Another server of the session, over this one's tree, the way this computer's card is: its folders read top to
 * bottom, entries picked here and dragged onto a folder of the tree, or entries of the tree dropped here. What goes
 * across streams from one server to the other through this computer and never touches its disk.
 */
final class ServerCard extends VBox {

    /** Entries of the card carried onto the tree: their paths, one per line. */
    static final DataFormat ENTRIES = new DataFormat("application/x-kubo-server-entries");

    private static final Color ACCENT = BranchStyle.FOLDER;

    /** What the card asks of the window around it. */
    interface Hands {
        /** Takes the card away. */
        void close();

        /** Shows this server in the tree instead, open at this folder, and the tree's server in the card. */
        void swap(String folder);
    }

    private final FilesView view;
    private final String name;
    private final Object owner;
    private final Hands hands;
    private final ExecutorService reader = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-server-card");
        thread.setDaemon(true);
        return thread;
    });
    private final SpineList list = new SpineList(ACCENT);
    private final FlowPane places = new FlowPane(12, 4);
    private final FlowPane crumbs = new FlowPane(4, 2);
    private final Label accessLabel = label("", "access-pill");
    private final Label folderLabel = label("", "files-title");
    private final Label selectionLabel = label(t("nothing selected"), "metric-label");
    private final Label destinationLabel = label("", "mono-muted");
    private final Button sendButton = new Button(t("copy"));
    private final Button swapButton = new Button("⇄");
    private final ToggleButton hiddenToggle = new ToggleButton(t("hidden"));

    private FileBrowser browser;
    private Account account;
    private String current;
    /** The open folder as its parent listed it, with its rights; only its path when reached by a place or a crumb. */
    private RemoteEntry currentEntry;
    private List<RemoteEntry> entries = List.of();
    private boolean loading = true;
    private int generation;
    private RemoteEntry destination;
    // -2: no drop over the list, -1: over the open folder, otherwise the folder row under the cursor.
    private int dropRow = -2;

    /**
     * @param owner what the card shows, so the window finds it again; any object
     */
    ServerCard(FilesView view, String name, Object owner, Access access, Hands hands) {
        this.view = view;
        this.name = name;
        this.owner = owner;
        this.hands = hands;
        getStyleClass().addAll("float-card", "server-card");
        setSpacing(10);

        Label title = label(name, "card-title");
        setAccess(access);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        hiddenToggle.getStyleClass().add("kfilter");
        hiddenToggle.setFocusTraversable(false);
        hiddenToggle.selectedProperty().addListener((observable, previous, value) -> {
            if (current != null) {
                open(current, currentEntry);
            }
        });
        swapButton.getStyleClass().addAll("ghost-button", "server-card-swap");
        swapButton.setFocusTraversable(false);
        swapButton.setOnAction(event -> {
            if (current != null) {
                hands.swap(current);
            }
        });
        com.kubo.ui.Tips.later(swapButton, t("{0} in the tree", name));
        Button close = new Button("✕");
        close.getStyleClass().add("ghost-button");
        close.setFocusTraversable(false);
        close.setOnAction(event -> hands.close());
        HBox top = new HBox(10, title, accessLabel, spacer, hiddenToggle, swapButton, close);
        top.setAlignment(Pos.CENTER_LEFT);
        // Moved by its head and made larger by its corner, so the tree under it stays in sight.
        com.kubo.ui.Movable.by(top, this);
        com.kubo.ui.Movable.grip(this, 360, 300);

        folderLabel.setMinWidth(0);
        crumbs.setPrefWrapLength(360);

        list.setMinHeight(120);
        VBox.setVgrow(list, Priority.ALWAYS);
        list.setSeveral(true);
        list.setWaitingText(t("opening {0}", name));
        list.setOnPick(index -> updateSelection());
        list.setOnOpen(index -> {
            RemoteEntry entry = entries.get(index);
            if (entry.isDirectory()) {
                open(entry.path(), entry);
            }
        });
        list.setOnBack(() -> RemoteEntry.parentOf(current == null ? "/" : current)
                .ifPresent(parent -> open(parent, null)));

        sendButton.getStyleClass().addAll("primary-button", "compact-button", "server-button");
        sendButton.setOnAction(event -> send());
        sendButton.setMinWidth(Region.USE_PREF_SIZE);
        destinationLabel.setWrapText(true);
        destinationLabel.setMinHeight(Region.USE_PREF_SIZE);
        VBox chosen = new VBox(2, selectionLabel, destinationLabel);
        chosen.setMinWidth(0);
        HBox.setHgrow(chosen, Priority.ALWAYS);
        HBox footer = new HBox(12, chosen, sendButton);
        footer.setAlignment(Pos.CENTER_LEFT);

        getChildren().addAll(top, places, crumbs, folderLabel, list, footer);

        list.setOnDragDetected(this::handleDragStart);
        // An entry carried out of the tree: sent into the folder row under the cursor, or the open folder.
        list.setOnDragOver(event -> {
            if (!event.getDragboard().hasContent(BranchCanvas.REMOTE_PATH) || current == null || loading
                    || event.getGestureSource() != view.canvas()) {
                return;
            }
            int index = list.rowAt(event.getY());
            int row = index >= 0 && entries.get(index).isDirectory() ? index : -1;
            String problem = problem(row >= 0 ? entries.get(row) : folderEntry());
            showDrop(row, problem);
            if (problem == null) {
                event.acceptTransferModes(TransferMode.COPY);
            }
            event.consume();
        });
        list.setOnDragExited(event -> showDrop(-2, null));
        list.setOnDragDropped(event -> {
            Object carried = event.getDragboard().getContent(BranchCanvas.REMOTE_PATH);
            RemoteEntry into = dropRow >= 0 && dropRow < entries.size() ? entries.get(dropRow) : folderEntry();
            showDrop(-2, null);
            if (carried instanceof String path && into != null && problem(into) == null
                    && event.getGestureSource() == view.canvas()) {
                view.sendToCard(path, into);
                event.setDropCompleted(true);
            }
            event.consume();
        });

        setDestination(null);
        list.setLoading(true);
        list.setLoadingText(t("opening {0}", name));
    }

    void shutdown() {
        list.stop();
        reader.shutdownNow();
    }

    // What the window and the tree ask

    Object owner() {
        return owner;
    }

    String name() {
        return name;
    }

    /** The other server's files once it is open, else null. */
    FileBrowser browser() {
        return browser;
    }

    SpineList list() {
        return list;
    }

    /** The folder shown, as a path; null before the server is open. */
    String folder() {
        return current;
    }

    /** The folder shown, where what comes from the tree lands. */
    RemoteEntry folderEntry() {
        return current == null ? null : currentEntry != null ? currentEntry : RemoteEntry.folder(current);
    }

    String folderName() {
        return current == null ? "" : current.equals("/") ? "/" : RemoteEntry.folder(current).name();
    }

    /** Why nothing can land in this folder of the other server, or null when it can or only it can tell. */
    String problem(RemoteEntry folder) {
        if (current == null || folder == null) {
            return t("opening {0}", name);
        }
        if (browser != null && browser.elevated()) {
            return null;
        }
        return DropHandler.problem(folder, account);
    }

    /** The folder open in the tree, where the COPY button sends what is picked here. */
    void setDestination(RemoteEntry folder) {
        destination = folder;
        destinationLabel.setText(folder == null ? "" : t("into {0}", folder.path()));
        updateSelection();
    }

    void setAccess(Access access) {
        accessLabel.setText(access == null ? "" : com.kubo.i18n.Words.context("access", access.word()));
        accessLabel.getStyleClass().removeAll("access-write", "access-root");
        if (access == Access.WRITE) {
            accessLabel.getStyleClass().add("access-write");
        } else if (access == Access.ROOT) {
            accessLabel.getStyleClass().add("access-root");
        }
        accessLabel.setVisible(access != null);
        accessLabel.setManaged(access != null);
    }

    /**
     * The other server is open: its files are read, from this folder or from its root, the way the tree starts.
     *
     * @param marks  folders worth a click besides / and home, such as where a link may write
     * @param folder where to start, or null for /
     */
    void attach(FileBrowser browser, List<String> marks, String folder) {
        this.browser = browser;
        list.setLoadingText(t("reading {0}", name));
        reader.execute(() -> {
            var found = browser.account();
            Platform.runLater(() -> {
                account = found.orElse(null);
                String home = account == null ? "/" : account.home();
                Set<String> all = new LinkedHashSet<>();
                all.add("/");
                all.add(home);
                all.addAll(marks);
                places.getChildren().clear();
                for (String path : all) {
                    addPlace(path.equals(home) && !path.equals("/") ? t("home") : path, path);
                }
                open(folder != null ? folder : "/", null);
            });
        });
    }

    /** The other server could not be reached: said where the list stands. */
    void unreachable(String why) {
        loading = false;
        list.setLoading(false);
        list.setRows(List.of());
        list.setMessage(why == null || why.isBlank() ? t("unreachable") : why, true);
        updateSelection();
    }

    /** Something landed over there: read the folder again if it is the one shown, with what came lit. */
    void landed(String destination) {
        if (current == null || destination == null) {
            return;
        }
        RemoteEntry.parentOf(destination).ifPresent(parent -> {
            if (parent.equals(current)) {
                list.flash(RemoteEntry.folder(destination).name(), BranchStyle.CODE);
                open(current, currentEntry);
            }
        });
    }

    /** Reads the shown folder again: an entry of it moved away. */
    void refresh() {
        if (current != null) {
            open(current, currentEntry);
        }
    }

    /** Opens a folder of the other server; for the window and tests. */
    void reveal(String path) {
        if (browser != null && path != null && path.startsWith("/")) {
            open(path, null);
        }
    }

    /** The picked entries, read from the folder shown. */
    List<RemoteEntry> picked() {
        List<RemoteEntry> picked = new ArrayList<>();
        for (int index : list.selection()) {
            if (index >= 0 && index < entries.size()) {
                picked.add(entries.get(index));
            }
        }
        return picked;
    }

    /** Picks the entries with these names; for tests. */
    void pick(Set<String> names) {
        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (names.contains(entries.get(i).name())) {
                indices.add(i);
            }
        }
        list.setSelection(indices);
        updateSelection();
    }

    /** True once the shown folder is read. */
    boolean ready() {
        return browser != null && !loading;
    }

    /** Shows a folder without reading the server; for previews. */
    void showSample(String folder, List<RemoteEntry> sample, Set<String> selectedNames, List<String> marks) {
        current = folder;
        entries = sorted(sample, true);
        loading = false;
        places.getChildren().clear();
        for (String path : marks) {
            addPlace(path.startsWith("/home/") ? t("home") : path, path);
        }
        list.setLoading(false);
        list.setRows(rows(entries));
        List<Integer> picked = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            if (selectedNames.contains(entries.get(i).name())) {
                picked.add(i);
            }
        }
        list.setSelection(picked);
        list.settle();
        updateCrumbs();
        updateSelection();
    }

    /** Shows a drop hovering the list; for previews. */
    void setDropRow(int row) {
        showDrop(row, null);
    }

    void renderFrame() {
        list.settle();
    }

    // Reading

    private void open(String folder, RemoteEntry entry) {
        if (browser == null || folder == null) {
            return;
        }
        current = folder;
        currentEntry = entry;
        loading = true;
        int asked = ++generation;
        list.setLoadingText(folder);
        list.setLoading(true);
        updateCrumbs();
        updateSelection();
        boolean hidden = hiddenToggle.isSelected();
        reader.execute(() -> {
            DirectoryListing listing = browser.list(folder);
            // Reached by its path, the folder's own rights are read from its parent: a drop it would refuse is
            // refused before anything travels.
            RemoteEntry self = entry;
            if (self == null && !folder.equals("/")) {
                String parent = RemoteEntry.parentOf(folder).orElse("/");
                self = browser.list(parent).entries().stream().filter(one -> one.path().equals(folder))
                        .findFirst().orElse(null);
            }
            RemoteEntry known = self;
            Platform.runLater(() -> {
                if (asked != generation) {
                    return;
                }
                if (known != null) {
                    currentEntry = known;
                }
                entries = sorted(listing.entries(), hidden);
                loading = false;
                list.setLoading(false);
                list.setRows(rows(entries));
                list.setMessage(listing.failed() ? listing.error() : t("empty folder"), listing.failed());
                updateSelection();
            });
        });
    }

    private static List<RemoteEntry> sorted(List<RemoteEntry> read, boolean hidden) {
        return read.stream()
                .filter(entry -> hidden || !entry.name().startsWith("."))
                .sorted(Comparator.comparing((RemoteEntry entry) -> !entry.isDirectory())
                        .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT)))
                .toList();
    }

    /** As this computer's card draws them: a folder is a square, a file a dot with its bytes as a gauge. */
    private static List<SpineList.Row> rows(List<RemoteEntry> entries) {
        long largest = Math.max(1, entries.stream().filter(entry -> !entry.isDirectory())
                .mapToLong(RemoteEntry::sizeBytes).max().orElse(1));
        List<SpineList.Row> rows = new ArrayList<>(entries.size());
        for (RemoteEntry entry : entries) {
            if (entry.isDirectory()) {
                rows.add(new SpineList.Row(entry.name(), "", entry.readable(), entry.readable() ? ACCENT
                        : BranchStyle.ALERT));
            } else {
                double radius = 1.6 + Math.min(1.8, Math.log10(1 + entry.sizeBytes()) * 0.22);
                double weight = Math.log1p(entry.sizeBytes()) / Math.log1p(largest);
                rows.add(new SpineList.Row(entry.name(), Format.bytes(entry.sizeBytes()), false,
                        BranchStyle.color(entry), radius, weight));
            }
        }
        return rows;
    }

    private void updateCrumbs() {
        crumbs.getChildren().clear();
        List<String> chain = new ArrayList<>();
        for (String path = current; path != null; path = RemoteEntry.parentOf(path).orElse(null)) {
            chain.add(0, path);
            if (path.equals("/")) {
                break;
            }
        }
        for (int i = 0; i < chain.size(); i++) {
            String path = chain.get(i);
            Button crumb = new Button(path.equals("/") ? "/" : RemoteEntry.folder(path).name());
            crumb.getStyleClass().add(i == chain.size() - 1 ? "local-crumb-current" : "local-crumb");
            crumb.setFocusTraversable(false);
            crumb.setMnemonicParsing(false);
            crumb.setOnAction(event -> open(path, null));
            crumbs.getChildren().add(crumb);
            if (i < chain.size() - 1 && !path.equals("/")) {
                crumbs.getChildren().add(label("›", "mono-muted"));
            }
        }
        folderLabel.setText(folderName());
    }

    private void updateSelection() {
        List<RemoteEntry> picked = picked();
        long bytes = picked.stream().filter(entry -> !entry.isDirectory()).mapToLong(RemoteEntry::sizeBytes).sum();
        long folders = picked.stream().filter(RemoteEntry::isDirectory).count();
        selectionLabel.setText(picked.isEmpty() ? t("nothing selected")
                : t("{0} selected  ·  {1}", picked.size(), Format.bytes(bytes))
                + (folders > 0 ? " + " + (folders == 1 ? t("1 folder") : t("{0} folders", folders)) : ""));
        sendButton.setDisable(picked.isEmpty() || destination == null || loading);
        sendButton.setText(destination == null ? t("copy") : t("copy to {0}", ActionCard.displayName(destination)));
        swapButton.setDisable(current == null);
    }

    private void send() {
        List<RemoteEntry> picked = picked();
        if (destination == null || picked.isEmpty()) {
            return;
        }
        view.receiveFromCard(picked, destination);
        list.setSelection(List.of());
        updateSelection();
    }

    private void addPlace(String text, String path) {
        Button place = new Button(text);
        place.getStyleClass().addAll("local-place", "server-place");
        place.setFocusTraversable(false);
        place.setMnemonicParsing(false);
        place.setOnAction(event -> open(path, null));
        places.getChildren().add(place);
    }

    /** What the bottom of the list says while something from the tree hovers over it. */
    private void showDrop(int row, String problem) {
        dropRow = row;
        if (row < -1 || row >= entries.size()) {
            list.setDrop(-2, "", BranchStyle.CODE);
            return;
        }
        String into = row >= 0 ? entries.get(row).name() : folderName();
        list.setDrop(row, problem != null ? problem : t("⇄  drop to copy into {0}", into),
                problem != null ? BranchStyle.ALERT : BranchStyle.CODE);
    }

    // Input

    private void handleDragStart(MouseEvent event) {
        int index = list.rowAt(event.getY());
        if (index < 0 || loading) {
            return;
        }
        if (!list.selection().contains(index)) {
            list.select(index);
            updateSelection();
        }
        List<RemoteEntry> picked = picked();
        Dragboard board = list.startDragAndDrop(TransferMode.COPY);
        ClipboardContent content = new ClipboardContent();
        content.put(ENTRIES, String.join("\n", picked.stream().map(RemoteEntry::path).toList()));
        board.setContent(content);
        int count = picked.size();
        board.setDragView(LocalCard.tag("⇄  " + (count == 1 ? t("1 item") : t("{0} items", count)), "#9d4dff"),
                -12, -12);
        event.consume();
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }
}
