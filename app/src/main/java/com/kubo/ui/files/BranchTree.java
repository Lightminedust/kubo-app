package com.kubo.ui.files;

import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The open path of the file tree: one column per opened folder, each with its sorted and filtered entries,
 * and where every entry sits in world units. No drawing and no input: {@link BranchCanvas} turns user gestures
 * into calls here, {@link BranchPainter} reads it to draw.
 */
final class BranchTree {

    enum SortKey {
        NAME("name", true),
        DATE("date", false),
        SIZE("size", false),
        TYPE("type", true);

        final String label;
        final boolean ascendingByDefault;

        SortKey(String label, boolean ascendingByDefault) {
            this.label = label;
            this.ascendingByDefault = ascendingByDefault;
        }
    }

    // World units: one row per entry, one gap per depth level.
    static final double ROW = 24;
    /** The room between the rows of a column and the next column, for the cable and its fibres. */
    static final double GAP = 266;
    /**
     * How far a column's rows reach, names and weights included: as far as its longest name needs, between these two.
     * An opened folder's cable leaves from there, so no fibre ever crosses a name.
     */
    static final double LANE = 214;
    static final double LANE_MOST = 478;
    /** Where a name starts, past the sign of a folder or the end of a file's line. */
    static final double NAME = 24;
    /** How wide a letter is in a name, and in the smaller words beside it, at the usual zoom. */
    private static final double LETTER = 6.1;
    private static final double SMALL_LETTER = 5.5;
    /** What the ground of a tag takes on both sides of its word. */
    private static final double TAG = 9;
    /** What the gauge of a column sorted by weight takes. */
    static final double GAUGE = 46;
    static final double LABEL_MIN_FONT = 6;
    // "Fit" frames at most this many rows around each opened folder.
    static final int FIT_ROWS = 40;
    private static final double REVEAL_SECONDS = 0.75;
    private static final double TRANSITION_SECONDS = 0.45;

    record Ghost(RemoteEntry entry, double worldY, double start) {
    }

    static final class Column {
        RemoteEntry directory;
        List<RemoteEntry> entries = List.of();
        List<RemoteEntry> visible = List.of();
        // Entries that appeared or vanished at the last refresh, for their animations.
        Map<String, Double> born = new HashMap<>();
        List<Ghost> ghosts = new ArrayList<>();
        boolean refreshing;
        boolean loading;
        boolean truncated;
        String error = "";
        /** Why the last reading got no answer, or empty: what was read before it, if anything was, is still shown. */
        String missed = "";
        double loadingStart;
        double revealStart = -1;
        String openedPath;
        SortKey sortKey = SortKey.NAME;
        boolean ascending = true;
        Map<String, Double> previousY = Map.of();
        double transitionStart = -1;
        double top;
        /** For a column showing an archive or a folder inside one: what kind of archive, "tar.gz"; null otherwise. */
        String tag;
        /** While an archive is listed: its entries read so far, or -1. */
        int counted = -1;
        /** How far its rows reach, from the longest of them. */
        double lane = LANE;
        /** What its folders hold on the disk, by path, once it was weighed; empty until then. */
        Map<String, Long> weights = Map.of();
        boolean weighing;
        double weighStart;
        /** What was typed to keep only the names holding it; empty for all of them. */
        String narrow = "";

        Column(RemoteEntry directory) {
            this.directory = directory;
        }
    }

    /**
     * An entry of column {@code column}.
     */
    record Hit(RemoteEntry entry, int column) {
    }

    /**
     * What a listing changed.
     *
     * @param refreshed    true for a folder read again, false for a folder opened for the first time
     * @param pathShortened an opened folder disappeared, so the path now ends earlier
     * @param toSelect     the entry to select again or newly, or null
     * @param revealIndex  the row to bring on screen, or -1
     */
    record Delivery(int column, boolean refreshed, boolean pathShortened, RemoteEntry toSelect, int revealIndex) {
    }

    private final List<Column> columns = new ArrayList<>();
    private boolean showFiles = true;
    private boolean showHidden;
    /** Files the tree opens like folders: archives. */
    private java.util.function.Predicate<RemoteEntry> opensLikeFolder = entry -> false;
    /** What an entry is for on this server, in a few words beside its name; empty for nothing to say. */
    private java.util.function.Function<RemoteEntry, PlaceWords.Use> uses = entry -> PlaceWords.Use.NONE;
    private String homePath;
    private List<String> pendingChain = List.of();

    /**
     * Seconds, as the canvas animates; transitions and reveals are measured against it.
     */
    double clock;

    List<Column> columns() {
        return columns;
    }

    Column column(int k) {
        return columns.get(k);
    }

    int size() {
        return columns.size();
    }

    boolean isEmpty() {
        return columns.isEmpty();
    }

    // Opening the tree

    /**
     * Starts over from the server root; the path down to {@code path} is then opened column by column.
     *
     * @return the root entry, to select and open
     */
    RemoteEntry start(String homePath, String path) {
        this.homePath = Objects.requireNonNull(homePath, "homePath");
        columns.clear();
        RemoteEntry root = RemoteEntry.folder("/");
        Column rootColumn = new Column(null);
        rootColumn.entries = List.of(root);
        rootColumn.visible = rootColumn.entries;
        columns.add(rootColumn);
        pendingChain = ancestry(Objects.requireNonNull(path, "path"));
        return root;
    }

    String homePath() {
        return homePath;
    }

    void setOpensLikeFolder(java.util.function.Predicate<RemoteEntry> opensLikeFolder) {
        this.opensLikeFolder = Objects.requireNonNull(opensLikeFolder, "opensLikeFolder");
    }

    void setUses(java.util.function.Function<RemoteEntry, PlaceWords.Use> uses) {
        this.uses = Objects.requireNonNull(uses, "uses");
        for (Column column : columns) {
            widen(column);
        }
    }

    /** What an entry is for, in the words written beside its name. */
    PlaceWords.Use use(RemoteEntry entry) {
        return uses.apply(entry);
    }

    /** True for what opens into a column: a folder, or a file opened like one. */
    boolean opens(RemoteEntry entry) {
        return entry.isDirectory() || opensLikeFolder.test(entry);
    }

    /** True for a file opened like a folder. */
    boolean opensLikeFolder(RemoteEntry entry) {
        return !entry.isDirectory() && opensLikeFolder.test(entry);
    }

    /**
     * Adds a loading column for a folder of column {@code column}, closing anything opened after it.
     *
     * @return false when it is not a folder or already open
     */
    boolean open(int column, RemoteEntry entry) {
        if (!opens(entry)) {
            return false;
        }
        Column source = columns.get(column);
        if (entry.path().equals(source.openedPath) && columns.size() > column + 1) {
            return false;
        }
        truncateAfter(column);
        source.openedPath = entry.path();
        Column next = new Column(entry);
        next.loading = true;
        next.loadingStart = clock;
        columns.add(next);
        return true;
    }

    /**
     * The next folder of the path being opened, found in column {@code column}; null when the path is complete or
     * the folder is not there (the path then stops).
     */
    RemoteEntry nextInChain(int column) {
        if (pendingChain.isEmpty()) {
            return null;
        }
        if (neverRead(columns.get(column))) {
            // The way goes on from here once the server has answered.
            return null;
        }
        int index = indexOf(columns.get(column).visible, pendingChain.get(0));
        if (index < 0) {
            pendingChain = List.of();
            return null;
        }
        pendingChain = pendingChain.subList(1, pendingChain.size());
        return columns.get(column).visible.get(index);
    }

    boolean chainDone() {
        return pendingChain.isEmpty();
    }

    /**
     * Closes the last opened folder.
     *
     * @return the removed column, or null when only the root and its content are left
     */
    Column removeLast() {
        if (columns.size() <= 2) {
            return null;
        }
        Column removed = columns.remove(columns.size() - 1);
        columns.get(columns.size() - 1).openedPath = null;
        return removed;
    }

    void truncateAfter(int column) {
        while (columns.size() > column + 1) {
            columns.remove(columns.size() - 1);
        }
    }

    /**
     * Marks every open column as being read again, as when root comes on and what was denied may now be readable.
     *
     * @return their folders, to read
     */
    List<RemoteEntry> markAllRefreshing() {
        List<RemoteEntry> folders = new ArrayList<>();
        for (int k = 1; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (mark(column)) {
                folders.add(column.directory);
            }
        }
        return folders;
    }

    /**
     * Marks the open columns the server did not answer about as being read again.
     *
     * @return their folders, to read
     */
    List<RemoteEntry> markMissed() {
        List<RemoteEntry> folders = new ArrayList<>();
        for (int k = 1; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (!column.missed.isEmpty() && mark(column)) {
                folders.add(column.directory);
            }
        }
        return folders;
    }

    /** Marks a column as being read again, or as being read at last when nothing is known of its folder yet. */
    private boolean mark(Column column) {
        if (column.loading || column.refreshing) {
            return false;
        }
        if (neverRead(column)) {
            column.loading = true;
            column.error = "";
        } else {
            column.refreshing = true;
        }
        column.loadingStart = clock;
        return true;
    }

    private static boolean neverRead(Column column) {
        return !column.missed.isEmpty() && !column.error.isEmpty();
    }

    /**
     * Marks the open columns inside a path as being read again, outermost first.
     *
     * @return their folders, to read
     */
    List<RemoteEntry> markRefreshingInside(String path) {
        List<RemoteEntry> folders = new ArrayList<>();
        for (int k = 1; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (column.directory.path().startsWith(path + "/") && mark(column)) {
                folders.add(column.directory);
            }
        }
        return folders;
    }

    /**
     * Marks the open columns showing a folder as being read again.
     *
     * @return their folders, to read
     */
    List<RemoteEntry> markRefreshing(String path) {
        List<RemoteEntry> folders = new ArrayList<>();
        for (int k = 1; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (column.directory.path().equals(path) && mark(column)) {
                folders.add(column.directory);
            }
        }
        return folders;
    }

    /**
     * Puts a folder's content in the column waiting for it.
     *
     * @param selectedPath  the entry selected now
     * @param pendingSelect an entry to select once its folder is read again, or null
     * @return what changed, or null when no column waits for this folder any more
     */
    Delivery deliver(DirectoryListing listing, String selectedPath, String pendingSelect) {
        for (int k = 1; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (column.refreshing && column.directory.path().equals(listing.path())) {
                return refresh(k, listing, selectedPath, pendingSelect);
            }
            if (column.loading && column.directory.path().equals(listing.path())) {
                column.loading = false;
                column.missed = listing.answered() ? "" : listing.error();
                column.error = listing.error();
                column.truncated = listing.truncated();
                column.entries = listing.entries();
                settle(column);
                column.revealStart = clock;
                if (!listing.failed()) {
                    updateChildCount(k - 1, listing.path(), listing.entries().size());
                }
                return new Delivery(k, false, false, null, -1);
            }
        }
        return null;
    }

    private Delivery refresh(int k, DirectoryListing listing, String selectedPath, String pendingSelect) {
        Column column = columns.get(k);
        column.refreshing = false;
        column.missed = listing.answered() ? "" : listing.error();
        if (!listing.answered()) {
            // What it holds now is not known: what was read of it stays, with everything opened in it.
            return new Delivery(k, true, false, null, -1);
        }
        layout();
        beginTransition(column);

        Set<String> before = new HashSet<>();
        column.entries.forEach(entry -> before.add(entry.path()));
        Set<String> after = new HashSet<>();
        listing.entries().forEach(entry -> after.add(entry.path()));
        for (int i = 0; i < column.visible.size(); i++) {
            RemoteEntry old = column.visible.get(i);
            if (!after.contains(old.path())) {
                column.ghosts.add(new Ghost(old, nodeY(column, i), clock));
            }
        }
        for (String path : after) {
            if (!before.contains(path)) {
                column.born.put(path, clock);
            }
        }

        column.error = listing.error();
        column.truncated = listing.truncated();
        column.entries = listing.entries();
        column.weights = Map.of();
        settle(column);
        if (!listing.failed()) {
            updateChildCount(k - 1, listing.path(), listing.entries().size());
        }

        boolean shortened = false;
        if (column.openedPath != null) {
            int opened = indexOf(column.visible, column.openedPath);
            if (opened < 0) {
                truncateAfter(k);
                column.openedPath = null;
                shortened = true;
            } else if (k + 1 < columns.size()) {
                // Keep the next column's folder in step, e.g. after its mode changed.
                columns.get(k + 1).directory = column.visible.get(opened);
            }
        }
        String wanted = pendingSelect != null ? pendingSelect : selectedPath;
        int index = indexOf(column.visible, wanted);
        RemoteEntry toSelect = index >= 0 ? column.visible.get(index) : null;
        int reveal = index >= 0 && wanted.equals(pendingSelect) ? index : -1;
        return new Delivery(k, true, shortened, toSelect, reveal);
    }

    // Order and filter

    /**
     * Applies what the tree shows to every column.
     *
     * @return true when an opened folder is now filtered out, so the path was shortened
     */
    boolean setFilter(boolean showFiles, boolean showHidden) {
        layout();
        for (int k = 1; k < columns.size(); k++) {
            beginTransition(columns.get(k));
        }
        this.showFiles = showFiles;
        this.showHidden = showHidden;
        for (int k = 1; k < columns.size(); k++) {
            settle(columns.get(k));
        }
        // A folder that is now filtered out cannot stay open.
        for (int k = 1; k < columns.size() - 1; k++) {
            Column column = columns.get(k);
            if (column.openedPath != null && indexOf(column.visible, column.openedPath) < 0) {
                truncateAfter(k);
                column.openedPath = null;
                return true;
            }
        }
        return false;
    }

    /**
     * Sorts one column; the same key again flips the direction.
     */
    void sort(int column, SortKey key) {
        if (column <= 0 || column >= columns.size()) {
            return;
        }
        Column target = columns.get(column);
        layout();
        boolean ascending = target.sortKey == key ? !target.ascending : key.ascendingByDefault;
        beginTransition(target);
        target.sortKey = key;
        target.ascending = ascending;
        settle(target);
    }

    // Weighing and narrowing a column

    /** True for a column sorted by weight whose folders were not weighed yet: until then they only say how many. */
    boolean wantsWeights(int k) {
        if (k <= 0 || k >= columns.size()) {
            return false;
        }
        Column column = columns.get(k);
        return column.sortKey == SortKey.SIZE && column.weights.isEmpty() && !column.weighing && column.tag == null
                && !column.loading && column.error.isEmpty()
                && column.entries.stream().anyMatch(entry -> entry.isDirectory() && entry.readable());
    }

    void weighing(String path) {
        for (Column column : columns) {
            if (column.directory != null && column.directory.path().equals(path)) {
                column.weighing = true;
                column.weighStart = clock;
            }
        }
    }

    /**
     * What the folders of an open folder hold, by path. Empty when nothing was read.
     */
    void weighed(String path, Map<String, Long> weights) {
        layout();
        for (int k = 1; k < columns.size(); k++) {
            Column column = columns.get(k);
            if (column.directory.path().equals(path) && column.weighing) {
                column.weighing = false;
                beginTransition(column);
                column.weights = Map.copyOf(weights);
                settle(column);
            }
        }
    }

    /** Keeps in the folder open last only the names holding this text; empty shows them all again. */
    void narrow(String text) {
        if (columns.size() < 2) {
            return;
        }
        Column column = columns.get(columns.size() - 1);
        if (column.loading || !column.error.isEmpty() || column.narrow.equals(text)) {
            return;
        }
        layout();
        beginTransition(column);
        column.narrow = text;
        settle(column);
    }

    /** What was typed to narrow the folder open last. */
    String narrowed() {
        return columns.isEmpty() ? "" : columns.get(columns.size() - 1).narrow;
    }

    /** Puts a column's entries in order, and makes it as wide as its longest row. */
    private void settle(Column column) {
        column.visible = arrange(column);
        widen(column);
    }

    private void widen(Column column) {
        double widest = 0;
        java.time.Instant now = java.time.Instant.now();
        for (RemoteEntry entry : column.visible) {
            PlaceWords.Use what = uses.apply(entry);
            String use = what.words();
            int name = entry.name().length() + (entry.linkTarget().isEmpty() ? 0 : entry.linkTarget().length() + 3);
            double row = NAME + name * LETTER + (use.isEmpty() ? 0 : 12 + use.length() * SMALL_LETTER + what.parts().size() * TAG) + 16
                    + RowWords.value(column, entry, now).length() * SMALL_LETTER;
            widest = Math.max(widest, row);
        }
        if (column.sortKey == SortKey.SIZE) {
            widest += GAUGE + 24;
        }
        // By steps, so that a name one letter longer moves nothing.
        column.lane = Math.clamp(Math.ceil((widest + 12 - LANE) / 24) * 24 + LANE, LANE, LANE_MOST);
    }

    List<RemoteEntry> arrange(Column column) {
        Comparator<RemoteEntry> order = switch (column.sortKey) {
            case NAME -> Comparator.comparing(entry -> entry.name().toLowerCase(Locale.ROOT));
            case DATE -> Comparator.comparing(RemoteEntry::modified);
            case SIZE -> Comparator.comparingLong(entry -> entry.isDirectory()
                    ? column.weights.isEmpty() ? Math.max(0L, entry.childCount())
                    : column.weights.getOrDefault(entry.path(), -1L) : entry.sizeBytes());
            case TYPE -> Comparator.comparing(RemoteEntry::extension)
                    .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT));
        };
        if (!column.ascending) {
            order = order.reversed();
        }
        // Folders stay above files whatever the order, except once weighed: the heaviest is then first, whatever it is.
        boolean together = column.sortKey == SortKey.SIZE && !column.weights.isEmpty();
        Comparator<RemoteEntry> foldersFirst = Comparator.comparing((RemoteEntry entry) -> !together
                && !entry.isDirectory());
        String wanted = column.narrow.toLowerCase(Locale.ROOT);
        return column.entries.stream()
                // An archive opens like a folder: it stays when only folders are shown.
                .filter(entry -> showFiles || opens(entry))
                .filter(entry -> showHidden || !entry.isHidden() || !wanted.isEmpty() && wanted.startsWith("."))
                .filter(entry -> wanted.isEmpty() || entry.path().equals(column.openedPath)
                        || entry.name().toLowerCase(Locale.ROOT).contains(wanted))
                .sorted(foldersFirst.thenComparing(order))
                .toList();
    }

    private void updateChildCount(int columnIndex, String path, int count) {
        Column column = columns.get(columnIndex);
        List<RemoteEntry> entries = new ArrayList<>(column.entries);
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).path().equals(path)) {
                entries.set(i, entries.get(i).withChildCount(count));
            }
        }
        column.entries = List.copyOf(entries);
        if (columnIndex == 0) {
            column.visible = column.entries;
        } else {
            settle(column);
        }
    }

    // Where things are

    /** Where a column stands, past the rows of those before it. */
    double columnX(int column) {
        double x = 0;
        for (int k = 0; k < column && k < columns.size(); k++) {
            x += columns.get(k).lane + GAP;
        }
        return x;
    }

    /** How far the rows of a column reach. */
    /**
     * How far a column's rows reach at a zoom. From afar the letters shrink less than the tree: the names take some of
     * the room of the fibres.
     */
    double reach(int column, double zoom) {
        return lane(column) + GAP * 0.55 * BranchStyle.clamp((0.6 - zoom) / 0.25, 0, 1);
    }

    double lane(int column) {
        return column >= 0 && column < columns.size() ? columns.get(column).lane : LANE;
    }

    /**
     * Centres every column on its opened parent; must run before reading node positions.
     */
    void layout() {
        for (int k = 0; k < columns.size(); k++) {
            Column column = columns.get(k);
            double parentY = 0;
            if (k > 0) {
                Column parent = columns.get(k - 1);
                int index = indexOf(parent.visible, parent.openedPath);
                parentY = index >= 0 ? nodeY(parent, index) : parent.top;
            }
            column.top = parentY - (Math.max(1, column.visible.size()) - 1) * ROW / 2;
        }
    }

    /**
     * World y of a node, gliding from its previous place during a sort or filter change.
     */
    double nodeY(Column column, int index) {
        double target = column.top + index * ROW;
        if (column.transitionStart < 0) {
            return target;
        }
        double t = (clock - column.transitionStart) / TRANSITION_SECONDS;
        if (t >= 1) {
            column.transitionStart = -1;
            column.previousY = Map.of();
            return target;
        }
        Double previous = column.previousY.get(column.visible.get(index).path());
        if (previous == null) {
            return target;
        }
        double eased = t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
        return previous + (target - previous) * eased;
    }

    private void beginTransition(Column column) {
        Map<String, Double> positions = new HashMap<>();
        for (int i = 0; i < column.visible.size(); i++) {
            positions.put(column.visible.get(i).path(), nodeY(column, i));
        }
        column.previousY = positions;
        column.transitionStart = clock;
    }

    /**
     * How far a node's appearance has gone, 0 to 1, rows following each other.
     */
    double progress(Column column, int index) {
        if (column.revealStart < 0) {
            return 1;
        }
        double stagger = Math.min(0.012, 0.4 / Math.max(1, column.visible.size()));
        return BranchStyle.clamp((clock - column.revealStart - index * stagger) / REVEAL_SECONDS, 0, 1);
    }

    /**
     * Where an entry's row starts and which column it is in, or null when it is not in the tree.
     */
    double[] nodePoint(String path) {
        for (int k = columns.size() - 1; k >= 0; k--) {
            Column column = columns.get(k);
            int index = indexOf(column.visible, path);
            if (index >= 0) {
                return new double[]{columnX(k), nodeY(column, index), k};
            }
        }
        return null;
    }

    /**
     * The entry under a world point, reading its dot and name. {@code zoom} matters because names keep a readable
     * size on screen whatever the zoom.
     */
    Hit hitAt(double worldX, double worldY, double zoom) {
        if (columns.isEmpty()) {
            return null;
        }
        layout();
        for (int k = columns.size() - 1; k >= 0; k--) {
            Column column = columns.get(k);
            double x = columnX(k);
            if (worldX < x - ROW * 0.8 || worldX > x + reach(k, zoom) || column.visible.isEmpty()) {
                continue;
            }
            int index = (int) Math.round((worldY - column.top) / ROW);
            if (index >= 0 && index < column.visible.size() && Math.abs(worldY - nodeY(column, index)) <= ROW / 2
                    && worldX <= x + rowReach(zoom, reach(k, zoom))) {
                return new Hit(column.visible.get(index), k);
            }
        }
        return null;
    }

    /**
     * How far an entry can be clicked: its whole row up to the end of the lane, or only the end of its line when
     * zoomed too far out for names.
     */
    static double rowReach(double zoom, double lane) {
        return nameSize(zoom) < LABEL_MIN_FONT ? ROW : lane;
    }

    /**
     * How big names are written at a zoom: half a row, but zoomed out they take nearly the whole row before they
     * shrink, so that a tree seen from afar can still be read.
     */
    static double nameSize(double zoom) {
        double row = ROW * zoom;
        return Math.min(11, Math.max(row * 0.5, Math.min(row * 0.86, 9)));
    }

    /**
     * The folder whose branch lies under a world point: the cable and the fibres leading to a column and its rows
     * belong to that column's folder, and everything right of the last column belongs to the last folder.
     *
     * @return the column index, or -1
     */
    int spaceAt(double worldX, double worldY) {
        if (columns.size() < 2) {
            return -1;
        }
        layout();
        int k = 0;
        while (k < columns.size() - 1 && worldX > columnX(k) + columns.get(k).lane - 10) {
            k++;
        }
        if (k < 1) {
            return -1;
        }
        double[] bounds = spaceBounds(k);
        return worldY >= bounds[0] && worldY <= bounds[1] ? k : -1;
    }

    /**
     * World top and bottom of a folder's space.
     */
    double[] spaceBounds(int k) {
        Column column = columns.get(k);
        double top = column.top - ROW * 2.5;
        double bottom = column.top + (Math.max(1, column.visible.size()) - 1) * ROW + ROW * 2.5;
        return new double[]{top, bottom};
    }

    /**
     * World bounds framing the open path: min x, max x, min y, max y.
     */
    double[] fitBounds() {
        layout();
        double minX = -60;
        double maxX = columnX(columns.size() - 1) + lane(columns.size() - 1) + 30;
        double minY = Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Column column : columns) {
            int count = Math.max(1, column.visible.size());
            int opened = indexOf(column.visible, column.openedPath);
            double center = opened >= 0 ? nodeY(column, opened) : column.top + (count - 1) * ROW / 2;
            double reach = Math.min(count, FIT_ROWS) * ROW / 2;
            minY = Math.min(minY, Math.max(column.top - ROW, center - reach));
            maxY = Math.max(maxY, Math.min(column.top + count * ROW, center + reach));
        }
        return new double[]{minX, maxX, minY, maxY};
    }

    int columnOf(RemoteEntry directory) {
        if (directory == null) {
            return -1;
        }
        for (int k = columns.size() - 1; k >= 1; k--) {
            if (columns.get(k).directory.path().equals(directory.path())) {
                return k;
            }
        }
        return -1;
    }

    /**
     * The folder whose entries column {@code k} shows; null for the column holding the server root.
     */
    RemoteEntry folderOf(int k) {
        return k >= 1 ? columns.get(k).directory : null;
    }

    /**
     * The folder at the end of the open path, or null before the tree starts.
     */
    RemoteEntry currentDirectory() {
        if (columns.isEmpty()) {
            return null;
        }
        Column last = columns.get(columns.size() - 1);
        return last.directory != null ? last.directory : last.entries.get(0);
    }

    /**
     * "/home/nell" gives ["/home", "/home/nell"].
     */
    static List<String> ancestry(String path) {
        List<String> chain = new ArrayList<>();
        int slash = path.indexOf('/', 1);
        while (slash > 0) {
            chain.add(path.substring(0, slash));
            slash = path.indexOf('/', slash + 1);
        }
        if (path.length() > 1) {
            chain.add(path.endsWith("/") ? path.substring(0, path.length() - 1) : path);
        }
        return chain.stream().distinct().toList();
    }

    static int indexOf(List<RemoteEntry> entries, String path) {
        if (path == null) {
            return -1;
        }
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).path().equals(path)) {
                return i;
            }
        }
        return -1;
    }
}
