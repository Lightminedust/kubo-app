package com.kubo.ui.files;

import com.kubo.ui.BranchCamera;

import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.LiveTimer;
import com.kubo.ui.files.BranchTree.Column;
import com.kubo.ui.files.BranchTree.Delivery;
import com.kubo.ui.files.BranchTree.Hit;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import javafx.scene.Cursor;
import javafx.scene.canvas.Canvas;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.input.ZoomEvent;
import javafx.scene.layout.Pane;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

import static com.kubo.ui.BranchCamera.HEADER_HEIGHT;
import static com.kubo.ui.files.BranchTree.GAP;
import static com.kubo.ui.files.BranchTree.ROW;
import static com.kubo.ui.files.BranchTree.indexOf;

/**
 * Folders as a lineage read from left to right, laid out on a map the user pans and zooms.
 * Opening a folder adds a column of its entries, centred on it and joined to it by fibers; earlier columns stay,
 * so the path remains visible, and going back removes the last one. Every entry keeps a full row whatever the
 * folder size, so large folders grow taller instead of collapsing. Each column sorts on its own.
 *
 * <p>This class handles the surface, the public API and the user's gestures; the columns live in
 * {@link BranchTree}, the view in {@link BranchCamera} and the drawing in {@link BranchPainter}.
 */
public final class BranchCanvas extends Pane {

    /**
     * A right-click on an entry, or a click on the empty space of a folder's branch.
     *
     * @param entry  the entry, or null for a folder's space
     * @param folder the folder holding the entry, or the folder whose space was clicked; null for the server root
     * @param x      where to anchor a floating card, in this pane's coordinates
     * @param together every entry picked with this one, itself included; empty when it is alone
     */
    public record MenuRequest(RemoteEntry entry, RemoteEntry folder, double x, double y, List<RemoteEntry> together) {

        public MenuRequest(RemoteEntry entry, RemoteEntry folder, double x, double y) {
            this(entry, folder, x, y, List.of());
        }

        public boolean onSpace() {
            return entry == null;
        }

        /**
         * What the menu is about: the entry, or the folder for a space.
         */
        public RemoteEntry subject() {
            return entry != null ? entry : folder;
        }
    }

    /**
     * Clipboard format of what is dragged out of the tree: paths on the server, one a line.
     */
    public static final DataFormat REMOTE_PATH = new DataFormat("application/x-kubo-remote-path");

    private record Focus(int column, double worldY, boolean snap) {
    }

    private final Canvas canvas = new Canvas();
    private final LiveTimer timer;
    private final BranchTree tree = new BranchTree();
    private final BranchCamera camera = new BranchCamera();
    private final BranchPainter painter = new BranchPainter(tree, camera);

    private double lastTime = -1;
    private double reportedZoom = 1;
    private Focus pendingFocus;

    private RemoteEntry selected;
    private String selectedPath;
    private String pendingSelect;

    // Folder spaces: highlighted under the cursor and while their card is open.
    private boolean menus;
    private int hoveredSpace = -1;
    private boolean transferDrag;
    /** Where a dragged entry can be dropped, written on the tag that follows the pointer. */
    private String dragTo = "";
    /** Entries of one column picked together, in the order they were picked; empty while only one is. */
    private final java.util.LinkedHashSet<String> together = new java.util.LinkedHashSet<>();
    private int togetherIn = -1;

    private Consumer<MenuRequest> onMenu = request -> {
    };
    private Consumer<RemoteEntry> onSelect = entry -> {
    };
    private Consumer<RemoteEntry> onOpen = entry -> {
    };
    /** Told when a file the tree does not open is double-clicked. */
    private Consumer<RemoteEntry> onActivate = entry -> {
    };
    private Consumer<RemoteEntry> onNavigate = entry -> {
    };
    /** Told the entries picked together, or nothing once only one is. */
    private Consumer<List<RemoteEntry>> onTogether = entries -> {
    };
    /** Told a folder whose own folders are to be weighed: its column was sorted by weight. */
    private Consumer<RemoteEntry> onWeigh = folder -> {
    };
    private DoubleConsumer onZoomChanged = value -> {
    };

    public BranchCanvas() {
        canvas.setManaged(false);
        getChildren().add(canvas);
        setMinSize(0, 0);

        setOnMouseMoved(this::handleMove);
        setOnMouseExited(event -> {
            painter.hovered = null;
            hoveredSpace = -1;
            painter.mouseX = -1;
        });
        setOnMousePressed(event -> camera.press(event.getX(), event.getY(), System.nanoTime()));
        setOnMouseDragged(this::handleDrag);
        setOnMouseReleased(event -> {
            camera.release(System.nanoTime());
            handleMove(event);
        });
        setOnMouseClicked(this::handleClick);
        setOnScroll(this::handleScroll);
        setOnZoom(this::handlePinch);
        setOnDragDetected(this::handleDragDetected);
        setOnDragDone(event -> painter.carried = null);

        timer = new LiveTimer(this, () -> camera.moving() ? LiveTimer.EVERY_PULSE : LiveTimer.AMBIENT, time -> renderFrame(time, true));
        timer.start();
        Worn.follow(this, style -> {
            painter.forget();
            timer.changed();
        });
    }

    /**
     * Called with a single-clicked entry: show its details.
     */
    public void setOnSelect(Consumer<RemoteEntry> onSelect) {
        this.onSelect = Objects.requireNonNull(onSelect);
    }

    /**
     * Called with a folder whose content must be read; answer with {@link #setListing}.
     */
    public void setOnOpen(Consumer<RemoteEntry> onOpen) {
        this.onOpen = Objects.requireNonNull(onOpen);
    }

    /** Told when a file is double-clicked that does not open in the tree: to read it, show it, play it. */
    public void setOnActivate(Consumer<RemoteEntry> onActivate) {
        this.onActivate = Objects.requireNonNull(onActivate);
    }

    /** Which files open in the tree like folders: archives. Their marks say so. */
    public void setOpensLikeFolder(java.util.function.Predicate<RemoteEntry> opens) {
        tree.setOpensLikeFolder(opens);
    }

    /** True when the tree opens this entry into a column. */
    public boolean opens(RemoteEntry entry) {
        return tree.opens(entry);
    }

    /** Marks the open columns of a folder as an archive's, or inside one: drawn in its colour, its kind said. */
    public void markArchive(String path, String tag) {
        for (int k = 1; k < tree.size(); k++) {
            if (tree.column(k).directory.path().equals(path)) {
                tree.column(k).tag = tag;
            }
        }
    }

    /** How many entries of an archive being listed are read so far. */
    public void setArchiveCount(String path, int count) {
        for (int k = 1; k < tree.size(); k++) {
            if (tree.column(k).directory.path().equals(path)) {
                tree.column(k).counted = count;
            }
        }
    }

    /** True while a folder is open in a column of the tree. */
    public boolean isOpen(String path) {
        for (int k = 1; k < tree.size(); k++) {
            if (tree.column(k).directory.path().equals(path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Called with the folder at the end of the path whenever it changes.
     */
    public void setOnNavigate(Consumer<RemoteEntry> onNavigate) {
        this.onNavigate = Objects.requireNonNull(onNavigate);
    }

    /** The folder of an open column, as the tree holds it. */
    public Optional<RemoteEntry> directoryAt(String path) {
        for (int k = 1; k < tree.size(); k++) {
            if (tree.column(k).directory.path().equals(path)) {
                return Optional.of(tree.column(k).directory);
            }
        }
        return Optional.empty();
    }

    /** The entries of an open column as last read, or nothing when it is not open. */
    public List<RemoteEntry> entriesOf(String path) {
        for (int k = 1; k < tree.size(); k++) {
            Column column = tree.column(k);
            if (column.directory.path().equals(path) && !column.loading) {
                return column.entries;
            }
        }
        return List.of();
    }

    /**
     * Called with the zoom factor (1 = 100 %) as it changes.
     */
    public void setOnZoomChanged(DoubleConsumer onZoomChanged) {
        this.onZoomChanged = Objects.requireNonNull(onZoomChanged);
    }

    /**
     * Called with a right-clicked entry, or a clicked folder space. Setting it turns folder spaces on.
     */
    public void setOnMenu(Consumer<MenuRequest> onMenu) {
        this.onMenu = Objects.requireNonNull(onMenu);
        this.menus = true;
    }

    /**
     * Starts over from the server root and opens the path down to the user's home folder, so the system sits
     * on the left, the user's own tree on the right, and the home folder in the middle among its siblings.
     */
    public void setHome(String homePath) {
        showPath(homePath, homePath);
    }

    /**
     * Starts over from the server root and opens the path down to any folder, which ends up in the middle.
     * Columns inside {@code homePath} are marked as the user's.
     */
    public void showPath(String homePath, String path) {
        RemoteEntry root = tree.start(homePath, path);
        camera.resetZoomInstantly();
        select(root);
        open(0, root);
        pendingFocus = new Focus(1, 0, true);
    }

    /**
     * Opens the path down to a folder, as {@link #showPath(String, String)}, and picks one of its entries once
     * the folder is read.
     *
     * @param select the entry to pick, or null
     */
    public void showPath(String homePath, String path, String select) {
        pendingSelect = select;
        showPath(homePath, path);
    }

    /**
     * Reads an open folder again after a change, keeping the path open when its folders still exist.
     * Entries that appeared light up, entries that vanished dissolve.
     *
     * @param select an entry to select once the folder is read again, or null
     */
    public void refresh(String path, String select) {
        pendingSelect = select;
        tree.markRefreshing(path).forEach(onOpen);
    }

    /** Reads every open folder again, keeping the path open and the selection where it was. */
    public void refreshAll() {
        pendingSelect = null;
        tree.markAllRefreshing().forEach(onOpen);
    }

    /** The open folders the server did not answer about, for the tests: the tree is drawn, not written. */
    List<String> missed() {
        return tree.columns().stream().filter(column -> !column.missed.isEmpty()).map(column -> column.directory.path())
                .toList();
    }

    /** Reads again the open folders the server did not answer about. */
    void readMissed() {
        tree.markMissed().forEach(onOpen);
    }

    /** Reads again the open folders inside a path, such as the folders of an archive read again. */
    public void refreshInside(String path) {
        tree.markRefreshingInside(path).forEach(onOpen);
    }

    /**
     * Opens a folder shown in the tree, as a double-click would.
     */
    public void openPath(String path) {
        for (int k = tree.size() - 1; k >= 0; k--) {
            if (indexOf(tree.column(k).visible, path) >= 0) {
                open(k, path);
                return;
            }
        }
    }

    public RemoteEntry selectedEntry() {
        return selected;
    }

    /**
     * Drops the selection when what was selected has gone.
     *
     * <p>The tree stops drawing a deleted entry by itself, but {@link #selectedEntry()} would go on
     * answering with it, and a screen that asks what is selected would be handed a file that is not there.
     *
     * @param path what has gone, which takes anything under it with it
     */
    public void forget(String path) {
        if (selectedPath == null || path == null) {
            return;
        }
        if (!selectedPath.equals(path) && !selectedPath.startsWith(path + "/")) {
            return;
        }
        selected = null;
        selectedPath = null;
        painter.selectedPath = null;
    }

    /**
     * The card anchored on an entry of the tree, e.g. for the Delete key; empty when the entry is not shown.
     */
    public Optional<MenuRequest> menuFor(String path) {
        tree.layout();
        for (int k = tree.size() - 1; k >= 0; k--) {
            Column column = tree.column(k);
            int index = indexOf(column.visible, path);
            if (index >= 0) {
                // Past the row's own words when a card fits there: it hides neither them nor the ones around.
                double end = camera.sx(tree.columnX(k) + tree.reach(k, camera.zoom)) - 20;
                double x = end + ActionCard.WIDTH + 50 < canvas.getWidth() ? end : camera.sx(tree.columnX(k));
                return Optional.of(new MenuRequest(column.visible.get(index), tree.folderOf(k),
                        x, camera.sy(tree.nodeY(column, index)),
                        together.contains(path) ? together() : List.of()));
            }
        }
        return Optional.empty();
    }

    /**
     * The card of an open folder's space, anchored in the middle of its branch; for previews.
     */
    Optional<MenuRequest> spaceMenuFor(String path) {
        tree.layout();
        for (int k = tree.size() - 1; k >= 1; k--) {
            Column column = tree.column(k);
            if (column.directory.path().equals(path)) {
                double y = column.top + (Math.max(1, column.visible.size()) - 1) * ROW / 2;
                return Optional.of(new MenuRequest(null, column.directory,
                        camera.sx(tree.columnX(k) - GAP * 0.6), camera.sy(y)));
            }
        }
        return Optional.empty();
    }

    /**
     * Marks what an open card is about, or nothing with null.
     */
    public void setMenuTarget(MenuRequest request) {
        painter.menuTarget = request;
    }

    /**
     * The folder something dropped at this point goes into: the folder there, the one holding the file there, or the
     * folder whose space it is.
     */
    public Optional<RemoteEntry> folderAt(double x, double y) {
        Hit hit = hitTest(x, y);
        if (hit != null) {
            return hit.entry().isDirectory() ? Optional.of(hit.entry()) : Optional.ofNullable(tree.folderOf(hit.column()));
        }
        int space = spaceTest(x, y);
        return space >= 1 ? Optional.of(tree.column(space).directory) : Optional.empty();
    }

    /**
     * Highlights where a drag would drop, in red with the reason when it cannot; null clears it.
     */
    public void setDropTarget(RemoteEntry folder, String problem) {
        painter.dropTarget = folder;
        painter.dropProblem = problem;
    }

    /**
     * Folders receiving an upload right now: particles stream into them.
     */
    public void setIncoming(Set<String> folders) {
        painter.incoming = Set.copyOf(folders);
    }

    /**
     * Entries being downloaded right now: particles stream out of them.
     */
    public void setOutgoing(Set<String> paths) {
        painter.outgoing = Set.copyOf(paths);
    }

    /** Where what is dragged out of the tree goes, in the words of the tag that follows the pointer. */
    public void setDragTo(String where) {
        this.dragTo = where == null ? "" : where;
    }

    /** Told the entries picked together with ctrl or shift; an empty list once a single one is. */
    public void setOnTogether(Consumer<List<RemoteEntry>> onTogether) {
        this.onTogether = Objects.requireNonNull(onTogether);
    }

    /** Told a folder to weigh, entry by entry; answer with {@link #setWeights}. */
    public void setOnWeigh(Consumer<RemoteEntry> onWeigh) {
        this.onWeigh = Objects.requireNonNull(onWeigh);
    }

    /** What the folders of an open folder hold on the disk, by path. */
    public void setWeights(String folder, java.util.Map<String, Long> weights) {
        tree.weighed(folder, weights);
        keepLane();
        timer.changed();
    }

    /** The rows of the folder open last grew longer: kept whole in sight, unless something else is looked at. */
    private void keepLane() {
        int last = tree.size() - 1;
        if (last < 1 || canvas.getWidth() < 1) {
            return;
        }
        tree.layout();
        camera.revealRight(tree.columnX(last), tree.columnX(last) + tree.lane(last), canvas.getWidth());
    }

    /** What an entry of the tree holds on the disk, once its folder was weighed. */
    Optional<Long> weightOf(String path) {
        return tree.columns().stream().map(column -> column.weights.get(path)).filter(Objects::nonNull).findFirst();
    }

    /** What an entry is for on this server, in a few words written beside its name. */
    void setUses(java.util.function.Function<RemoteEntry, PlaceWords.Use> uses) {
        tree.setUses(uses);
        keepLane();
        timer.changed();
    }

    /** The server's name, written over its root. */
    public void setServerName(String name) {
        painter.serverName = name == null ? "" : name;
    }

    /**
     * When on, dragging an entry (instead of empty space) carries it out of the tree, e.g. to download it.
     */
    public void setTransferDrag(boolean enabled) {
        this.transferDrag = enabled;
    }

    /**
     * Re-opens the path to the home folder.
     */
    public void goHome() {
        if (tree.homePath() != null) {
            setHome(tree.homePath());
        }
    }

    /**
     * Delivers the content of a folder requested through {@code onOpen}. Ignored if the user moved elsewhere meanwhile.
     */
    public void setListing(DirectoryListing listing) {
        timer.changed();
        Delivery delivery = tree.deliver(listing, selectedPath, pendingSelect);
        if (delivery == null) {
            return;
        }
        if (!delivery.refreshed()) {
            continueChain(delivery.column());
            // How long its rows are is only known now.
            keepLane();
            return;
        }
        keepTogether();
        weighIfAsked(delivery.column());
        if (delivery.pathShortened()) {
            onNavigate.accept(currentDirectory());
        }
        if (delivery.toSelect() != null) {
            select(delivery.toSelect());
            if (delivery.revealIndex() >= 0) {
                pendingSelect = null;
                tree.layout();
                camera.reveal(tree.columnX(delivery.column()), tree.nodeY(tree.column(delivery.column()), delivery.revealIndex()),
                        canvas.getWidth(), canvas.getHeight());
            }
        }
    }

    public void setFilter(boolean showFiles, boolean showHidden) {
        if (tree.setFilter(showFiles, showHidden)) {
            onNavigate.accept(currentDirectory());
        }
    }

    /**
     * Closes the last opened folder.
     *
     * @return false when already at the root
     */
    public boolean back() {
        Column removed = tree.removeLast();
        if (removed == null) {
            return false;
        }
        int last = tree.size() - 1;
        tree.layout();
        focus(last, tree.column(last).top + (tree.column(last).visible.size() - 1) * ROW / 2, false);
        select(removed.directory);
        onNavigate.accept(currentDirectory());
        return true;
    }

    /**
     * The folder at the end of the open path, or null before the tree starts.
     */
    public RemoteEntry currentDirectory() {
        return tree.currentDirectory();
    }

    /**
     * Marks the entry whose total size is being measured, or none with null.
     */
    public void setMeasuring(String path) {
        painter.measuringPath = path;
        timer.changed();
    }

    /** At a zoom, for previews. */
    void seenAt(double zoom) {
        camera.zoomAround(zoom / camera.targetZoom, canvas.getWidth() / 2, (canvas.getHeight() + HEADER_HEIGHT) / 2, true);
    }

    public void zoomIn() {
        camera.zoomAround(1.3, canvas.getWidth() / 2, (canvas.getHeight() + HEADER_HEIGHT) / 2, true);
    }

    public void zoomOut() {
        camera.zoomAround(1 / 1.3, canvas.getWidth() / 2, (canvas.getHeight() + HEADER_HEIGHT) / 2, true);
    }

    public void resetZoom() {
        camera.zoomAround(1 / camera.targetZoom, canvas.getWidth() / 2, (canvas.getHeight() + HEADER_HEIGHT) / 2, true);
    }

    /**
     * Zooms and pans so the whole open path fits the screen. Large folders only contribute the rows around
     * their opened entry, so one folder with hundreds of entries does not shrink everything to dots.
     */
    public void fit() {
        if (tree.isEmpty() || canvas.getWidth() < 1) {
            return;
        }
        camera.fit(tree.fitBounds(), canvas.getWidth(), canvas.getHeight());
    }

    public void stop() {
        timer.stop();
    }

    /**
     * Opens a visible folder by path, as a double-click would; for previews.
     */
    void open(int column, String path) {
        Column source = tree.column(column);
        int index = indexOf(source.visible, path);
        if (index >= 0) {
            select(source.visible.get(index));
            open(column, source.visible.get(index));
        }
    }

    void selectPath(int column, String path) {
        Column source = tree.column(column);
        int index = indexOf(source.visible, path);
        if (index >= 0) {
            select(source.visible.get(index));
        }
    }

    void sort(int column, BranchTree.SortKey key) {
        tree.sort(column, key);
        weighIfAsked(column);
    }

    /** Sorted by weight, a column needs to know what its folders hold: asked once, when it is not known. */
    private void weighIfAsked(int column) {
        if (tree.wantsWeights(column)) {
            RemoteEntry folder = tree.column(column).directory;
            tree.weighing(folder.path());
            onWeigh.accept(folder);
        }
    }

    // Picking several entries of a column

    /** The entries picked together, in the order of their column; empty when at most one is picked. */
    public List<RemoteEntry> together() {
        if (together.size() < 2 || togetherIn < 0 || togetherIn >= tree.size()) {
            return List.of();
        }
        return tree.column(togetherIn).visible.stream().filter(entry -> together.contains(entry.path())).toList();
    }

    /** Back to one entry at a time. */
    void alone() {
        if (!together.isEmpty()) {
            together.clear();
            togetherIn = -1;
            sayTogether();
        }
    }

    /** Every entry shown in the folder open last, as ctrl+A does. */
    void pickAll() {
        int k = tree.size() - 1;
        if (k >= 1 && !tree.column(k).visible.isEmpty()) {
            pickTogether(k, tree.column(k).visible.stream().map(RemoteEntry::path).toList());
        }
    }

    /** Picks these entries of a column together; the first one is the one whose details would show alone. */
    void pickTogether(int column, java.util.Collection<String> paths) {
        together.clear();
        together.addAll(paths);
        togetherIn = column;
        sayTogether();
    }

    /** What was picked and is not there any more, after a folder is read again, is let go. */
    private void keepTogether() {
        if (together.isEmpty()) {
            return;
        }
        if (togetherIn >= tree.size()) {
            alone();
            return;
        }
        List<RemoteEntry> visible = tree.column(togetherIn).visible;
        if (together.removeIf(path -> indexOf(visible, path) < 0)) {
            sayTogether();
        }
    }

    private void sayTogether() {
        List<RemoteEntry> picked = together();
        painter.together = picked.isEmpty() ? Set.of() : Set.copyOf(together);
        timer.changed();
        onTogether.accept(picked);
    }

    /** Ctrl adds an entry to those picked or takes it away; shift takes everything from the last one to it. */
    private void pickWith(Hit hit, boolean range) {
        List<RemoteEntry> visible = tree.column(hit.column()).visible;
        int from = indexOf(visible, selectedPath);
        if (range) {
            int to = indexOf(visible, hit.entry().path());
            if (from < 0 || from == to) {
                select(hit.entry());
                return;
            }
            pickTogether(hit.column(), visible.subList(Math.min(from, to), Math.max(from, to) + 1).stream()
                    .map(RemoteEntry::path).toList());
            return;
        }
        if (togetherIn != hit.column()) {
            together.clear();
            togetherIn = hit.column();
        }
        if (together.isEmpty() && from >= 0) {
            together.add(selectedPath);
        }
        if (!together.remove(hit.entry().path())) {
            together.add(hit.entry().path());
        }
        if (together.size() == 1) {
            String last = together.iterator().next();
            together.clear();
            sayTogether();
            int left = indexOf(visible, last);
            if (left >= 0) {
                select(visible.get(left));
            }
            return;
        }
        if (from < 0) {
            select(hit.entry());
        }
        sayTogether();
    }

    // The keyboard

    /**
     * Walks the tree with the arrows: up and down along a folder, right into the one picked, left back to the one that
     * holds it.
     *
     * @return false when the key means nothing here
     */
    boolean walk(javafx.scene.input.KeyCode key) {
        if (tree.size() < 2) {
            return false;
        }
        int k = tree.size() - 1;
        while (k > 0 && indexOf(tree.column(k).visible, selectedPath) < 0) {
            k--;
        }
        Column column = tree.column(k);
        int at = indexOf(column.visible, selectedPath);
        int page = Math.max(1, (int) ((canvas.getHeight() - HEADER_HEIGHT) / (ROW * camera.zoom)) - 2);
        switch (key) {
            case UP -> walkTo(k, at - 1);
            case DOWN -> walkTo(k, at + 1);
            case PAGE_UP -> walkTo(k, at - page);
            case PAGE_DOWN -> walkTo(k, at + page);
            case HOME -> walkTo(k, 0);
            case END -> walkTo(k, column.visible.size() - 1);
            case RIGHT -> {
                if (at < 0 || !tree.opens(column.visible.get(at))) {
                    return true;
                }
                if (column.visible.get(at).path().equals(column.openedPath) && k + 1 < tree.size()) {
                    walkTo(k + 1, 0);
                } else {
                    open(k, column.visible.get(at));
                }
            }
            case LEFT -> {
                if (k >= 1) {
                    Column above = tree.column(k - 1);
                    walkTo(k - 1, Math.max(0, indexOf(above.visible, above.openedPath)));
                }
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void walkTo(int k, int index) {
        Column column = tree.column(k);
        if (column.loading || column.visible.isEmpty()) {
            return;
        }
        alone();
        int to = Math.clamp(index, 0, column.visible.size() - 1);
        select(column.visible.get(to));
        tree.layout();
        camera.reveal(tree.columnX(k), tree.nodeY(column, to), canvas.getWidth(), canvas.getHeight());
    }

    /** Keeps in the folder open last only the names holding this text, and picks the first of them. */
    void narrow(String text) {
        tree.narrow(text);
        timer.changed();
        int k = tree.size() - 1;
        if (k < 1 || tree.column(k).visible.isEmpty()) {
            return;
        }
        Column column = tree.column(k);
        int at = indexOf(column.visible, selectedPath);
        if (at < 0 && !text.isEmpty()) {
            walkTo(k, 0);
        } else {
            // The rows moved closer together, or apart again: the one picked is kept in sight.
            tree.layout();
            camera.reveal(tree.columnX(k), tree.nodeY(column, Math.max(0, at)), canvas.getWidth(), canvas.getHeight());
        }
    }

    /** What the folder open last is narrowed to; empty when it is whole. */
    String narrowed() {
        return tree.narrowed();
    }

    /**
     * Advances time without drawing, then draws; for previews.
     */
    void simulate(double from, double to) {
        for (double time = from; time < to; time += 1.0 / 30) {
            renderFrame(time, false);
        }
        renderFrame(to, true);
    }

    void renderFrame(double time, boolean draw) {
        double since = lastTime < 0 ? 0 : time - lastTime;
        double dt = Math.min(0.1, since);
        lastTime = time;
        tree.clock = time;
        if (canvas.getWidth() < 1 || tree.isEmpty()) {
            return;
        }

        tree.layout();
        if (pendingFocus != null) {
            focus(pendingFocus.column(), pendingFocus.worldY(), pendingFocus.snap());
            pendingFocus = null;
        }
        camera.follow(since);
        if (Math.abs(camera.zoom - reportedZoom) > 0.004) {
            reportedZoom = camera.zoom;
            onZoomChanged.accept(camera.zoom);
        }
        MenuRequest menuTarget = painter.menuTarget;
        int wantedSpace = menuTarget != null && menuTarget.onSpace() ? tree.columnOf(menuTarget.folder()) : hoveredSpace;
        if (wantedSpace >= 1) {
            if (wantedSpace != painter.shownSpace) {
                painter.spaceAlpha = painter.shownSpace >= 1 ? painter.spaceAlpha * 0.4 : painter.spaceAlpha;
                painter.shownSpace = wantedSpace;
            }
            painter.spaceAlpha += (1 - painter.spaceAlpha) * Math.min(1, dt * 9);
        } else {
            painter.spaceAlpha += (0 - painter.spaceAlpha) * Math.min(1, dt * 9);
        }
        if (draw) {
            Worn.as(this, () -> painter.paint(Brush.of(canvas), canvas.getWidth(), canvas.getHeight()));
        }
    }

    @Override
    protected void layoutChildren() {
        double before = canvas.getWidth();
        canvas.setWidth(getWidth());
        canvas.setHeight(getHeight());
        // The window split in two, made whole again or maximized: the open folder is brought back into view,
        // where it would otherwise stay placed for the old width, off to one side.
        if (before >= 1 && Math.abs(getWidth() - before) > 80 && !tree.isEmpty()) {
            // Aimed at the open folder in the column holding it, so its own entries come with it.
            int at = Math.max(0, tree.size() - 2);
            Column column = tree.column(at);
            int opened = column.openedPath == null ? -1 : indexOf(column.visible, column.openedPath);
            focus(at, opened >= 0 ? tree.nodeY(column, opened)
                    : column.top + Math.max(0, column.visible.size() - 1) * ROW / 2, false);
        }
    }

    // Navigation

    private void open(int column, RemoteEntry entry) {
        alone();
        if (!tree.open(column, entry)) {
            // Open already: asked for again, it is read again when the server did not answer about it.
            readMissed();
            return;
        }
        tree.layout();
        Column source = tree.column(column);
        int index = indexOf(source.visible, entry.path());
        focus(column + 1, index < 0 ? 0 : tree.nodeY(source, index), false);
        onOpen.accept(entry);
        onNavigate.accept(entry);
    }

    /**
     * While opening the way to a folder, opens the next folder of the path once its parent is listed.
     */
    private void continueChain(int columnIndex) {
        RemoteEntry next = tree.nextInChain(columnIndex);
        if (next == null) {
            selectPending(columnIndex);
            return;
        }
        select(next);
        open(columnIndex, next);
        if (tree.chainDone()) {
            // The folder reached ends up in the middle of the screen. Read from memory, the way down can end before
            // the first frame: the framing asked when it started is then out of date.
            pendingFocus = null;
            tree.layout();
            Column column = tree.column(columnIndex);
            reach(columnIndex);
            camera.center(tree.columnX(columnIndex), tree.nodeY(column, indexOf(column.visible, next.path())),
                    canvas.getWidth(), canvas.getHeight());
        }
    }

    /** Once the folder a path was opened down to is read: picks the entry asked for in it, and centres it. */
    private void selectPending(int columnIndex) {
        String wanted = pendingSelect;
        if (wanted == null || columnIndex < 0 || columnIndex >= tree.size()) {
            return;
        }
        Column column = tree.column(columnIndex);
        int index = indexOf(column.visible, wanted);
        if (index < 0) {
            return;
        }
        pendingSelect = null;
        pendingFocus = null;
        select(column.visible.get(index));
        tree.layout();
        camera.center(tree.columnX(columnIndex), tree.nodeY(column, index), canvas.getWidth(), canvas.getHeight());
    }

    private void select(RemoteEntry entry) {
        selected = entry;
        selectedPath = entry.path();
        painter.selectedPath = selectedPath;
        onSelect.accept(entry);
    }

    /** An opened folder's entries, names included, end this far right of it: kept in view in a half window. */
    private void reach(int column) {
        camera.setNextReach(tree.lane(column) + GAP + tree.lane(column + 1) + 10);
    }

    private void focus(int column, double worldY, boolean snap) {
        reach(column);
        if (canvas.getWidth() < 1) {
            pendingFocus = new Focus(column, worldY, snap);
            return;
        }
        camera.focus(tree.columnX(column), worldY, canvas.getWidth(), canvas.getHeight(), snap);
    }

    // Input

    private Hit hitTest(double screenX, double screenY) {
        if (screenY < HEADER_HEIGHT) {
            return null;
        }
        // From afar a name is taller than its row: it is the one that is read that is clicked.
        Hit named = painter.nameAt(screenX, screenY);
        return named != null ? named : tree.hitAt(camera.worldX(screenX), camera.worldY(screenY), camera.zoom);
    }

    private int spaceTest(double screenX, double screenY) {
        if (screenY < HEADER_HEIGHT) {
            return -1;
        }
        return tree.spaceAt(camera.worldX(screenX), camera.worldY(screenY));
    }

    private void handleMove(MouseEvent event) {
        painter.mouseX = event.getX();
        painter.mouseY = event.getY();
        painter.hovered = hitTest(event.getX(), event.getY());
        boolean overChip = painter.chipAt(event.getX(), event.getY()) != null;
        hoveredSpace = menus && painter.hovered == null && !overChip ? spaceTest(event.getX(), event.getY()) : -1;
        setCursor(painter.hovered != null || overChip ? Cursor.HAND : Cursor.DEFAULT);
    }

    private void handleDrag(MouseEvent event) {
        if (event.getButton() != MouseButton.PRIMARY && event.getButton() != MouseButton.MIDDLE) {
            return;
        }
        camera.drag(event.getX(), event.getY(), System.nanoTime());
        setCursor(Cursor.CLOSED_HAND);
    }

    private void handleDragDetected(MouseEvent event) {
        if (!transferDrag || event.getButton() != MouseButton.PRIMARY) {
            return;
        }
        // The first pixels already panned the map: look where the press was.
        double[] panned = camera.rewindToPress();
        Hit hit = hitTest(camera.pressX(), camera.pressY());
        if (hit == null || hit.column() == 0) {
            camera.restore(panned);
            return;
        }
        camera.settle();
        painter.carried = hit.entry().path();
        List<RemoteEntry> carried = together.contains(painter.carried) ? together() : List.of(hit.entry());
        Dragboard board = startDragAndDrop(TransferMode.COPY);
        ClipboardContent content = new ClipboardContent();
        content.put(REMOTE_PATH, String.join("\n", carried.stream().map(RemoteEntry::path).toList()));
        board.setContent(content);
        String what = carried.size() == 1 ? hit.entry().name() : com.kubo.i18n.Words.t("{0} items", carried.size());
        board.setDragView(LocalCard.tag(dragTo.isEmpty() ? what : what + "  →  " + dragTo, "#6ee0c8"), -12, -12);
        event.consume();
    }

    private void handleClick(MouseEvent event) {
        if (event.getButton() == MouseButton.BACK) {
            back();
            return;
        }
        boolean primary = event.getButton() == MouseButton.PRIMARY;
        boolean secondary = event.getButton() == MouseButton.SECONDARY;
        if (!primary && !secondary || !event.isStillSincePress()) {
            return;
        }
        requestFocus();
        if (primary) {
            BranchPainter.SortChip chip = painter.chipAt(event.getX(), event.getY());
            if (chip != null) {
                if (chip.key() == null) {
                    narrow("");
                } else {
                    sort(chip.column(), chip.key());
                }
                return;
            }
        }
        Hit hit = hitTest(event.getX(), event.getY());
        if (primary && hit != null && hit.column() >= 1 && menus && (event.isShortcutDown() || event.isShiftDown())) {
            pickWith(hit, event.isShiftDown());
            return;
        }
        if (hit == null || primary || !together.contains(hit.entry().path())) {
            alone();
        }
        if (hit == null) {
            int space = menus && event.getClickCount() == 1 ? spaceTest(event.getX(), event.getY()) : -1;
            if (space >= 1) {
                onMenu.accept(new MenuRequest(null, tree.column(space).directory, event.getX(), event.getY()));
            }
            return;
        }
        if (!hit.entry().path().equals(selectedPath) && !together.contains(hit.entry().path())) {
            select(hit.entry());
        }
        if (secondary) {
            if (menus) {
                menuFor(hit.entry().path()).ifPresent(onMenu);
            }
            return;
        }
        if (event.getClickCount() == 2) {
            if (tree.opens(hit.entry())) {
                open(hit.column(), hit.entry());
            } else {
                onActivate.accept(hit.entry());
            }
        }
    }

    private void handleScroll(ScrollEvent event) {
        if (event.isControlDown()) {
            camera.zoomAround(Math.exp(event.getDeltaY() * 0.0022), event.getX(), event.getY(), true);
        } else {
            double horizontal = event.isShiftDown() ? event.getDeltaY() : event.getDeltaX();
            double vertical = event.isShiftDown() ? 0 : event.getDeltaY();
            camera.wheel(horizontal, vertical);
        }
        event.consume();
    }

    private void handlePinch(ZoomEvent event) {
        camera.zoomAround(event.getZoomFactor(), event.getX(), event.getY(), false);
        event.consume();
    }
}
