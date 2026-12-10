package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.ArchiveListing;
import com.kubo.files.ArchiveSource;
import com.kubo.files.FileBrowser;
import com.kubo.files.ServerTools;
import com.kubo.model.files.Account;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.scope.Format;
import com.kubo.ui.files.BranchCanvas.MenuRequest;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The file manager: the folder lineage in the middle, details of the clicked entry on the right,
 * a shell at the bottom that follows the open folder. Actions float over the tree where they were asked for.
 *
 * <p>This class wires the parts together and offers them shared services (running commands, reloading folders,
 * opening editors and transfers); the parts are {@link BranchCanvas}, {@link DetailsPanel}, {@link FloatingLayer},
 * {@link DropHandler}, {@link TransferPanel}, {@link LocalCard} and {@link CommandPrompt}.
 */
public final class FilesView extends StackPane {

    // Folders read less than this long ago are not read again, e.g. when returning home.
    private static final long CACHE_NANOS = 30_000_000_000L;

    private record CachedListing(DirectoryListing listing, long readAt) {
    }

    private final FileBrowser browser;
    private final ExecutorService worker = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "kubo-files");
        thread.setDaemon(true);
        return thread;
    });
    private final BranchCanvas canvas = new BranchCanvas();
    private final CommandPrompt prompt;
    private final DetailsPanel details;
    private final StackPane map;
    private final FloatingLayer floating;
    private final TransferPanel transfers;
    private final Label notice = new Label();
    private final PauseTransition noticeTimer = new PauseTransition(Duration.seconds(4));

    private final Label pathLabel = label("", "mono-muted");
    private final ToggleGroup viewGroup = new ToggleGroup();
    private final ToggleButton foldersOnly = toggle(t("folders"));
    private final ToggleButton foldersAndFiles = toggle(t("folders + files"));
    /** Holds the ROOT button once the session's root state is known. */
    private final HBox rootSlot = new HBox();
    private com.kubo.privilege.RootSession rootSession;
    private StackPane rootOverlay;
    private final ToggleButton hiddenToggle = toggle(t("hidden files"));
    private final ToggleButton shellToggle = toggle(t("shell"));

    private final Map<String, CachedListing> cache = new HashMap<>();
    /** Archives opened in the tree like folders, read once on the server. */
    private final Archives archives = new Archives();
    private Consumer<String> openRepository;
    private Consumer<String> cloneInside;
    private final Map<String, EditorWindow> editors = new HashMap<>();
    /** One window per file, so opening the same picture twice brings the first one back. */
    private final Map<String, com.kubo.ui.media.MediaWindow> viewers = new HashMap<>();
    private Account account;
    private LocalCard localCard;
    private Runnable onLogs = () -> {
    };
    private int unseen;
    private Path lastDownloadFolder = defaultDownloads();
    /** A path asked for before the home folder was known: the folder to open, the entry to pick. */
    private String[] revealing;
    /** Another server of the session, over the tree: entries go from one to the other. */
    private ServerCard serverCard;
    private String serverName = "";
    /** The other servers of the session, beside "this computer", each opening its card. */
    private final HBox serverSlot = new HBox(18);
    private com.kubo.ui.Tile detailsTile;

    /**
     * @param browser null to build the view without a server (previews)
     */
    public FilesView(FileBrowser browser) {
        this.browser = browser;
        this.prompt = new CommandPrompt(browser, worker);
        this.details = new DetailsPanel(browser, worker, canvas);
        getStyleClass().add("files-view");

        notice.getStyleClass().add("files-notice");
        notice.setVisible(false);
        notice.setMouseTransparent(true);
        StackPane.setAlignment(notice, Pos.BOTTOM_LEFT);
        StackPane.setMargin(notice, new Insets(0, 0, 18, 36));
        noticeTimer.setOnFinished(event -> FloatingLayer.fade(notice, false));

        transfers = new TransferPanel(this);
        StackPane.setAlignment(transfers, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(transfers, new Insets(0, 24, 62, 0));
        map = new StackPane(canvas);
        floating = new FloatingLayer(this, map, canvas);
        // The cards float over everything else on the map, the zoom bar included.
        map.getChildren().addAll(buildZoomBar(), notice, transfers, floating.overlay());
        map.setMinSize(0, 0);
        // Floating cards may reach below the tree: they stay above the shell.
        map.setViewOrder(-1);
        new DropHandler(this, map, canvas);

        com.kubo.ui.Tile treeTile = new com.kubo.ui.Tile(t("tree"), map).accent("tile-violet");
        treeTile.setMinWidth(0);
        VBox center = new VBox(14, treeTile, prompt);
        VBox.setVgrow(treeTile, Priority.ALWAYS);
        HBox.setHgrow(center, Priority.ALWAYS);
        prompt.setOnHide(() -> setShellVisible(false));
        prompt.setOnLogs(() -> onLogs.run());
        prompt.setOnActivity(() -> {
            if (!prompt.isVisible()) {
                unseen++;
                shellToggle.setText("shell · " + unseen);
            }
        });

        detailsTile = new com.kubo.ui.Tile(t("details"), details).accent("tile-cyan");
        detailsTile.setMinWidth(300);
        detailsTile.setPrefWidth(340);
        detailsTile.setMaxWidth(380);
        HBox body = new HBox(18, center, detailsTile);
        body.getStyleClass().addAll("home-body", "tiles");
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().add(new VBox(buildBar(), buildHeader(), body));

        canvas.setOnOpen(directory -> load(canvas, directory));
        // Archives open in the tree like folders; a file double-clicked is read, shown or played.
        canvas.setOpensLikeFolder(archives::opens);
        canvas.setOnActivate(this::activate);
        details.setArchives(archives);
        details.setOnProperties(() -> showProperties(canvas.selectedEntry()));
        // Root on or off: what was read as the connected user said "no access" where root may read.
        com.kubo.ui.RootWatch.attach(this, () -> {
            cache.clear();
            details.clearMeasurements();
            canvas.refreshAll();
            ActionCard card = floating.card();
            if (card != null) {
                card.rootChanged();
            }
        });
        canvas.setOnSelect(entry -> {
            details.show(entry, account, elevated());
            details.repository(!hasGitHub() || !entry.isDirectory() ? null : repositoryOf(entry)
                    .<Runnable>map(repository -> () -> openRepository(repository)).orElse(null));
            details.compose(openCompose == null || !entry.isDirectory() || !composed(entry) ? null
                    : () -> openCompose.accept(entry.path()));
        });
        canvas.setOnNavigate(directory -> {
            // An archive closed in the tree stops being read.
            archives.stopUnless(canvas::isOpen);
            pathLabel.setText(directory.path());
            // Inside an archive, the shell and what is sent here go to the folder holding it.
            RemoteEntry real = destination();
            prompt.setDirectory(real == null ? directory.path() : real.path());
            if (localCard != null) {
                localCard.setDestination(real);
            }
            if (serverCard != null) {
                serverCard.setDestination(real);
            }
        });
        canvas.setOnMenu(floating::showCard);

        viewGroup.selectedToggleProperty().addListener((observable, previous, selected) -> {
            if (selected == null) {
                previous.setSelected(true);
                return;
            }
            applyFilter();
        });
        hiddenToggle.selectedProperty().addListener((observable, previous, selected) -> applyFilter());
        addEventHandler(KeyEvent.KEY_PRESSED, this::handleKey);
        // Folders and files from the start; the top bar switches it at any time.
        choose(true);
    }

    public void shutdown() {
        closeServerCard();
        floating.closePicker();
        transfers.shutdown();
        if (localCard != null) {
            localCard.shutdown();
        }
        canvas.stop();
        worker.shutdownNow();
        editors.values().forEach(EditorWindow::close);
        editors.clear();
        viewers.values().forEach(com.kubo.ui.media.MediaWindow::close);
        viewers.clear();
    }

    /**
     * Editors with changes not saved yet; they are brought to the front.
     */
    public boolean hasUnsavedEditors() {
        boolean unsaved = false;
        for (EditorWindow editor : editors.values()) {
            if (editor.isShowing() && editor.isDirty()) {
                editor.show();
                unsaved = true;
            }
        }
        return unsaved;
    }

    /**
     * Transfers still running; closing now would cut them.
     */
    public boolean hasActiveUploads() {
        return transfers.active();
    }

    public void setOnLogs(Runnable onLogs) {
        this.onLogs = onLogs;
    }

    /**
     * How the files reach git: a folder opened as a repository in the github screen, and a clone started inside
     * a folder.
     */
    public void setGitHub(Consumer<String> openRepository, Consumer<String> cloneInside) {
        this.openRepository = openRepository;
        this.cloneInside = cloneInside;
    }

    /** How a folder Compose starts containers from is looked at, or null when the window has no Docker. */
    public void setCompose(Consumer<String> openCompose) {
        this.openCompose = openCompose;
    }

    /** True when the folder read holds a compose file. */
    boolean composed(RemoteEntry folder) {
        CachedListing cached = cache.get(folder.path());
        return cached != null && cached.listing().entries().stream().anyMatch(entry -> COMPOSE_FILES.contains(
                entry.name()));
    }

    private static final java.util.Set<String> COMPOSE_FILES = java.util.Set.of("compose.yaml", "compose.yml",
            "docker-compose.yml", "docker-compose.yaml");
    private Consumer<String> openCompose;

    /** True when git is connected to this window at all. */
    boolean hasGitHub() {
        return openRepository != null;
    }

    void openRepository(String path) {
        if (openRepository != null) {
            openRepository.accept(path);
        }
    }

    void cloneInside(String folder) {
        if (cloneInside != null) {
            cloneInside.accept(folder);
        }
    }

    /**
     * The repository a folder belongs to, as far as the folders already read can tell: the folder itself when it
     * holds a .git, or the folder above when it is the .git. Empty when nothing read says so.
     */
    java.util.Optional<String> repositoryOf(RemoteEntry folder) {
        if (folder == null) {
            return java.util.Optional.empty();
        }
        if (folder.name().equals(".git")) {
            String path = folder.path();
            int slash = path.lastIndexOf('/');
            return java.util.Optional.of(slash <= 0 ? "/" : path.substring(0, slash));
        }
        CachedListing cached = cache.get(folder.path());
        if (cached != null && cached.listing().entries().stream()
                .anyMatch(entry -> entry.name().equals(".git"))) {
            return java.util.Optional.of(folder.path());
        }
        return java.util.Optional.empty();
    }

    // Another server of the session

    /** This server's name, as the other server's card and the transfers name it. */
    public void setServerName(String name) {
        serverName = name == null ? "" : name;
    }

    String serverName() {
        return serverName;
    }

    /** The buttons of the session's other servers, shown after "this computer". */
    public void setServerButtons(List<? extends javafx.scene.Node> buttons) {
        serverSlot.getChildren().setAll(buttons);
        serverSlot.setVisible(!buttons.isEmpty());
        serverSlot.setManaged(!buttons.isEmpty());
    }

    /** Opens another server's card over the tree, in place of this computer's or another server's. */
    void showServerCard(ServerCard card) {
        closeServerCard();
        if (localCard != null) {
            toggleLocal();
        }
        serverCard = card;
        canvas.setTransferDrag(true);
        canvas.setDragMark("⇄");
        card.setDestination(destination());
        card.setPrefWidth(460);
        card.setMaxWidth(460);
        // Tall enough to read a folder like / at a glance; its corner makes it larger, its head moves it.
        card.setPrefHeight(540);
        card.maxHeightProperty().bind(map.heightProperty().subtract(40));
        StackPane.setAlignment(card, Pos.BOTTOM_LEFT);
        StackPane.setMargin(card, new Insets(0, 0, 16, 16));
        map.getChildren().add(map.getChildren().indexOf(transfers), card);
        FloatingLayer.fade(card, true);
    }

    /** Takes the other server's card away, if one is open. */
    public void closeServerCard() {
        ServerCard gone = serverCard;
        if (gone == null) {
            return;
        }
        serverCard = null;
        map.getChildren().remove(gone);
        gone.maxHeightProperty().unbind();
        gone.shutdown();
        canvas.setTransferDrag(localCard != null);
        canvas.setDragMark("⇩");
    }

    ServerCard serverCard() {
        return serverCard;
    }

    /** The folder of the server open in the tree, or holding the archive open in it; null before home is read. */
    String currentPath() {
        RemoteEntry directory = destination();
        return directory == null ? null : directory.path();
    }

    /**
     * The folder of the server things go into from the tree: the folder open, or the one holding the archive open in
     * it, since nothing is written inside an archive.
     */
    RemoteEntry destination() {
        RemoteEntry directory = canvas.currentDirectory();
        if (directory == null) {
            return null;
        }
        String real = archives.serverFolder(directory.path());
        return real.equals(directory.path()) ? directory
                : canvas.directoryAt(real).orElse(RemoteEntry.folder(real));
    }

    /** The other server's name while its card is open and read, else null. */
    String peerName() {
        return serverCard == null || serverCard.folder() == null ? null : serverCard.name();
    }

    /** Why nothing can go into the folder open in the other server's card, or null when it can. */
    String peerProblem() {
        if (serverCard == null) {
            return "/";
        }
        return serverCard.problem(serverCard.folderEntry());
    }

    /** The folder open in the other server's card, as its short name. */
    String peerFolderName() {
        return serverCard == null ? "" : serverCard.folderName();
    }

    /**
     * Sends an entry of this tree into the folder open in the other server's card.
     *
     * @param folder the folder holding the entry, read again here once a move is done
     * @param move   true to take it away here once it is there
     */
    void sendToPeer(RemoteEntry entry, RemoteEntry folder, boolean move) {
        if (serverCard == null) {
            return;
        }
        if (archives.inside(entry.path())) {
            notice(t("{0}  ·  extract it first", entry.name()), true);
            return;
        }
        String problem = peerProblem();
        if (problem != null) {
            notice(serverCard.name() + "  ·  " + problem, true);
            return;
        }
        send(entry, folder, serverCard.folderEntry(), move);
    }

    /** An entry of the tree dropped on the other server's card: copied into that folder over there. */
    void sendToCard(String path, RemoteEntry into) {
        if (archives.inside(path)) {
            notice(t("{0}  ·  extract it first", RemoteEntry.folder(path).name()), true);
            return;
        }
        canvas.menuFor(path).ifPresent(request -> {
            if (request.entry() != null) {
                send(request.entry(), request.folder(), into, false);
            }
        });
    }

    private void send(RemoteEntry entry, RemoteEntry folder, RemoteEntry into, boolean move) {
        ServerCard card = serverCard;
        if (card == null || card.browser() == null || browser == null) {
            return;
        }
        transfers.send(browser, serverName, entry, card.browser(), card.name(), into, move, () -> {
            forget(entry.path());
            changed(null, folder == null ? null : folder.path());
        }, card::landed);
    }

    /** Entries of the other server's card, copied into a folder of this tree. */
    void receiveFromCard(List<RemoteEntry> entries, RemoteEntry target) {
        ServerCard card = serverCard;
        if (card == null || card.browser() == null || browser == null) {
            return;
        }
        for (RemoteEntry entry : entries) {
            transfers.receive(card.browser(), card.name(), entry, target, false, card::refresh);
        }
    }

    /**
     * Opens the tree down to this path, with the file picked when it is one.
     *
     * @param folder true when the path is a folder
     */
    public void reveal(String path, boolean folder) {
        if (path == null || !path.startsWith("/")) {
            return;
        }
        String directory = folder ? path : path.substring(0, Math.max(1, path.lastIndexOf('/')));
        String select = folder ? null : path;
        if (account == null) {
            revealing = new String[]{directory, select};
            return;
        }
        canvas.showPath(account.home(), directory, select);
    }

    void choose(boolean showFiles) {
        (showFiles ? foldersAndFiles : foldersOnly).setSelected(true);
        applyFilter();
        if (browser == null) {
            return;
        }
        details.status(t("locating home"), "");
        worker.execute(() -> {
            var found = browser.account();
            List<String> missing = browser.missingGnuTools();
            Platform.runLater(() -> {
                if (found.isPresent()) {
                    account = found.get();
                    if (revealing != null) {
                        canvas.showPath(account.home(), revealing[0], revealing[1]);
                        revealing = null;
                    } else {
                        canvas.setHome(account.home());
                    }
                } else {
                    details.status(t("home not found"), "");
                }
                if (!missing.isEmpty()) {
                    notice(t("missing gnu tools: {0}", String.join(", ", missing)), true);
                }
            });
        });
    }

    // Parts, for previews

    BranchCanvas canvas() {
        return canvas;
    }

    CommandPrompt prompt() {
        return prompt;
    }

    DestinationPicker picker() {
        return floating.picker();
    }

    ActionCard card() {
        return floating.card();
    }

    TransferPanel transfers() {
        return transfers;
    }

    LocalCard localCard() {
        return localCard;
    }

    void setAccount(Account account) {
        this.account = account;
    }

    // Services for cards, the picker, transfers and editors

    FileBrowser browser() {
        return browser;
    }

    Account account() {
        return account;
    }

    /**
     * Runs a command off the UI thread and hands its result back on it.
     */
    void run(Supplier<CommandEntry> action, Consumer<CommandEntry> done) {
        if (browser == null) {
            return;
        }
        worker.execute(() -> {
            CommandEntry result = action.get();
            Platform.runLater(() -> done.accept(result));
        });
    }

    /**
     * What the account may do changed, its link's rights on this server for one: everything read is read again.
     */
    void readAgain() {
        cache.clear();
        details.clearMeasurements();
        canvas.refreshAll();
    }

    /**
     * Folders changed on the server: forget what was read about them and read the open ones again.
     *
     * @param select an entry to select once read again, or null
     */
    void changed(String select, String... folders) {
        details.clearMeasurements();
        if (select != null && archives.at(select).isPresent()) {
            // An archive written over: what was read of it is read again.
            readArchiveAgain(select);
        }
        for (String folder : folders) {
            if (folder != null) {
                cache.remove(folder);
                canvas.refresh(folder, select);
            }
        }
    }

    /**
     * An entry is gone: its details are cleared if they were shown.
     */
    void forget(String path) {
        details.forget(path);
        archives.forget(path);
    }

    void showCard(MenuRequest request) {
        floating.showCard(request);
    }

    void closeCard() {
        floating.closeCard();
    }

    void openFolder(RemoteEntry folder) {
        canvas.openPath(folder.path());
    }

    /**
     * Shows a picture, plays a sound or a film.
     *
     * <p>Separate from {@link #edit}, because an editor opening an MP4 shows a page of bytes and the first
     * thing it would do is offer to save them back.
     */
    void view(RemoteEntry file, com.kubo.model.media.MediaKind kind) {
        if (browser == null) {
            return;
        }
        com.kubo.ui.media.MediaWindow window = viewers.get(file.path());
        if (window == null || !window.isShowing()) {
            window = new com.kubo.ui.media.MediaWindow(browser, file, kind);
            viewers.put(file.path(), window);
        }
        window.show();
    }

    /** Opens a file to read it: shown for what it holds, nothing changes until "edit" is pressed. */
    void open(RemoteEntry file) {
        if (browser == null) {
            return;
        }
        EditorWindow window = editors.get(file.path());
        if (window == null || !window.isShowing()) {
            window = new EditorWindow(browser, file.path(), (String saved) ->
                    changed(saved, RemoteEntry.parentOf(saved).orElse(null)), true);
            editors.put(file.path(), window);
        }
        window.show();
    }

    void edit(RemoteEntry file) {
        if (browser == null) {
            return;
        }
        EditorWindow window = editors.get(file.path());
        if (window == null || !window.isShowing()) {
            window = new EditorWindow(browser, file.path(), (String saved) ->
                    changed(saved, RemoteEntry.parentOf(saved).orElse(null)));
            editors.put(file.path(), window);
        }
        window.show();
    }

    /**
     * Opens the destination tree for a copy or a move.
     */
    void transfer(RemoteEntry entry, RemoteEntry folder, boolean move) {
        String home = account != null ? account.home() : folder.path();
        floating.openPicker(entry, folder, move, home, hiddenToggle.isSelected());
    }

    void closePicker() {
        floating.closePicker();
    }

    void load(BranchCanvas tree, RemoteEntry directory) {
        if (browser == null) {
            return;
        }
        if (tree == canvas && (archives.opens(directory) || archives.inside(directory.path()))) {
            loadArchive(directory);
            return;
        }
        CachedListing cached = cache.get(directory.path());
        if (cached != null && System.nanoTime() - cached.readAt() < CACHE_NANOS) {
            // Delivered on the next pulse, once the tree has finished opening the column.
            Platform.runLater(() -> tree.setListing(cached.listing()));
            return;
        }
        worker.execute(() -> {
            DirectoryListing listing = browser.list(directory.path());
            Platform.runLater(() -> {
                if (!listing.failed()) {
                    cache.put(listing.path(), new CachedListing(listing, System.nanoTime()));
                }
                tree.setListing(listing);
                if (tree != canvas) {
                    // A folder read for the picker is fresh for the main tree too.
                    canvas.setListing(listing);
                }
            });
        });
    }

    void notice(String text, boolean error) {
        notice.setText(text);
        notice.getStyleClass().setAll("label", "files-notice");
        if (error) {
            notice.getStyleClass().add("files-notice-error");
        }
        FloatingLayer.fade(notice, true);
        noticeTimer.playFromStart();
    }

    // Shell and this computer

    /**
     * Shows or hides the shell; hidden, the top bar counts what it missed.
     */
    void setShellVisible(boolean visible) {
        prompt.setVisible(visible);
        prompt.setManaged(visible);
        shellToggle.setSelected(visible);
        if (visible) {
            unseen = 0;
            shellToggle.setText(t("shell"));
        }
    }

    /**
     * Opens or closes the view of this computer, for uploads and downloads.
     */
    void toggleLocal() {
        if (localCard != null) {
            map.getChildren().remove(localCard);
            localCard.shutdown();
            localCard = null;
            canvas.setTransferDrag(serverCard != null);
            return;
        }
        closeServerCard();
        localCard = new LocalCard(this);
        // With the card open, dragging an entry of the tree carries it there to download it.
        canvas.setTransferDrag(true);
        localCard.setDestination(destination());
        localCard.setPrefWidth(430);
        localCard.setMaxWidth(430);
        localCard.maxHeightProperty().bind(map.heightProperty().subtract(112));
        StackPane.setAlignment(localCard, Pos.BOTTOM_LEFT);
        StackPane.setMargin(localCard, new Insets(0, 0, 16, 16));
        map.getChildren().add(map.getChildren().indexOf(transfers), localCard);
        FloatingLayer.fade(localCard, true);
    }

    /**
     * Queues local files and folders for a folder of the server.
     */
    void upload(List<Path> paths, RemoteEntry folder) {
        if (!paths.isEmpty()) {
            transfers.upload(paths, folder);
        }
    }

    /**
     * Queues a file or folder of the server for a folder of this computer.
     */
    void download(RemoteEntry entry, Path folder) {
        lastDownloadFolder = folder;
        if (archives.inside(entry.path())) {
            downloadMember(entry, folder);
            return;
        }
        transfers.download(entry, folder);
    }

    /**
     * An entry dragged out of the tree and dropped on this computer's card.
     */
    void downloadPath(String remotePath, Path folder) {
        canvas.menuFor(remotePath).map(MenuRequest::entry).ifPresent(entry -> download(entry, folder));
    }

    /**
     * Where a download goes when nothing else is chosen: the folder open in this computer's card, otherwise the
     * last one used, otherwise Downloads.
     */
    Path downloadFolder() {
        if (localCard != null && localCard.currentFolder() != null) {
            return localCard.currentFolder();
        }
        return lastDownloadFolder;
    }

    /**
     * A download finished: said, and shown in this computer's card if it displays that folder.
     */
    void downloaded(Path saved) {
        notice(t("saved  {0}", saved), false);
        if (localCard != null) {
            localCard.refreshIfShowing(saved.getParent(), saved.getFileName().toString());
        }
    }

    // Keys

    private void handleKey(KeyEvent event) {
        boolean typing = getScene() != null && getScene().getFocusOwner() instanceof TextInputControl;
        ActionCard card = floating.card();
        DestinationPicker picker = floating.picker();
        if (event.getCode() == KeyCode.ESCAPE) {
            if (card != null) {
                floating.closeCard();
            } else if (picker != null && !picker.busy()) {
                floating.closePicker();
            } else {
                return;
            }
            event.consume();
            return;
        }
        if (picker != null) {
            if (!typing && (event.getCode() == KeyCode.BACK_SPACE || event.isAltDown() && event.getCode() == KeyCode.LEFT)) {
                picker.back();
                event.consume();
            }
            return;
        }
        if (event.isAltDown() && event.getCode() == KeyCode.LEFT) {
            canvas.back();
            event.consume();
            return;
        }
        if (typing || card != null) {
            return;
        }
        RemoteEntry selected = canvas.selectedEntry();
        switch (event.getCode()) {
            case BACK_SPACE -> canvas.back();
            case PLUS, ADD, EQUALS -> canvas.zoomIn();
            case MINUS, SUBTRACT -> canvas.zoomOut();
            case DIGIT0, NUMPAD0 -> canvas.resetZoom();
            case F -> {
                if (event.isShortcutDown()) {
                    showFind();
                } else {
                    canvas.fit();
                }
            }
            case F5 -> readAgainHere();
            case C -> {
                if (!event.isShortcutDown() || selected == null) {
                    return;
                }
                copyPath(selected);
            }
            case DELETE, F2 -> {
                if (selected == null) {
                    return;
                }
                canvas.menuFor(selected.path()).ifPresent(request -> {
                    floating.showCard(request);
                    ActionCard opened = floating.card();
                    if (opened == null || request.folder() == null) {
                        return;
                    }
                    if (account == null || account.canRemove(selected, request.folder())) {
                        if (event.getCode() == KeyCode.DELETE) {
                            opened.showDelete();
                        } else {
                            opened.showRename();
                        }
                    }
                });
            }
            case ENTER -> {
                if (event.isAltDown()) {
                    showProperties(selected != null ? selected : canvas.currentDirectory());
                } else if (selected == null) {
                    return;
                } else if (canvas.opens(selected)) {
                    canvas.openPath(selected.path());
                } else {
                    activate(selected);
                }
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    // Archives, opened like folders

    /** An archive, or a folder of one, for the tree: listed once on the server, then read from memory. */
    private void loadArchive(RemoteEntry directory) {
        String path = directory.path();
        if (archives.opens(directory)) {
            openArchive(directory);
            return;
        }
        archives.tagOf(path).ifPresent(tag -> canvas.markArchive(path, tag));
        Optional<DirectoryListing> listing = archives.listingAt(path);
        if (listing.isPresent()) {
            // Delivered on the next pulse, once the tree has finished opening the column.
            Platform.runLater(() -> canvas.setListing(listing.get()));
            return;
        }
        RemoteEntry holder = archives.knownHolder(path);
        if (holder == null) {
            Platform.runLater(() -> canvas.setListing(DirectoryListing.failed(path, t("Not in the archive"))));
            return;
        }
        // The archive holding it is being read, or is not in memory any more: this waits for it.
        archives.await(holder.path(), directory);
        if (!archives.isReading(holder.path())) {
            loadArchive(holder);
        }
    }

    /** Lists an archive, unless what was read of it is still fresh; an archive in an archive is read through it. */
    private void openArchive(RemoteEntry archive) {
        String path = archive.path();
        archives.know(archive);
        archives.tagOf(path).ifPresent(tag -> canvas.markArchive(path, tag));
        Optional<ArchiveIndex> kept = archives.fresh(archive);
        if (kept.isPresent()) {
            Platform.runLater(() -> canvas.setListing(kept.get().listing("")));
            return;
        }
        Optional<ArchiveSource> found = archives.sourceOf(archive);
        if (found.isEmpty()) {
            // Inside an archive that is not in memory any more: that one is read again first.
            RemoteEntry holder = archives.knownHolder(path);
            if (holder == null) {
                Platform.runLater(() -> canvas.setListing(DirectoryListing.failed(path,
                        t("Not an archive Kubo can read"))));
                return;
            }
            archives.await(holder.path(), archive);
            if (!archives.isReading(holder.path())) {
                loadArchive(holder);
            }
            return;
        }
        ArchiveSource source = found.get();
        AtomicBoolean cancelled = archives.startReading(path);
        long packed = archive.type() == RemoteEntry.Type.FILE ? archive.sizeBytes() : -1;
        worker.execute(() -> {
            ArchiveListing listing = browser.listArchive(source, packed,
                    count -> Platform.runLater(() -> canvas.setArchiveCount(path, count)), cancelled::get);
            Platform.runLater(() -> archiveRead(archive, source, listing, cancelled));
        });
    }

    private void archiveRead(RemoteEntry archive, ArchiveSource source, ArchiveListing listing,
                             AtomicBoolean token) {
        String path = archive.path();
        if (!archives.doneReading(path, token)) {
            return;
        }
        if (listing.failed()) {
            String error = listing.missing().isEmpty() ? listing.error() : t("needs {0}", listing.missing());
            canvas.setListing(DirectoryListing.failed(path, error));
            failWaiting(path, error);
            if (!listing.missing().isEmpty() && canvas.isOpen(path)) {
                offerInstall(listing.missing(), path, () -> readArchiveAgain(path));
            }
            return;
        }
        ArchiveIndex index = ArchiveIndex.of(path, listing);
        // A file of the server is known by its first bytes now, which can say otherwise than its name.
        ArchiveSource read = source.onDisk() ? ArchiveSource.onDisk(source.diskPath(), index.format()) : source;
        archives.keep(path, index, read, archive);
        canvas.markArchive(path, index.format().tag());
        canvas.setListing(index.listing(""));
        // Read again: the folders open inside it are read from the new listing.
        canvas.refreshInside(path);
        archives.waitingFor(path).forEach(this::loadArchive);
        int refused = index.refused().size();
        if (refused > 0) {
            notice(t("{0}  ·  {1} entries kept out", archive.name(), Format.count(refused)), true);
        } else if (listing.truncated()) {
            notice(t("{0}  ·  first {1} entries only", archive.name(), Format.count(listing.members().size())), true);
        } else if (!listing.warning().isEmpty()) {
            notice(archive.name() + "  ·  " + listing.warning(), true);
        }
    }

    /** An archive could not be read: what waited for it says why, and so does what waited for those. */
    private void failWaiting(String path, String error) {
        for (RemoteEntry entry : archives.waitingFor(path)) {
            canvas.setListing(DirectoryListing.failed(entry.path(), error));
            failWaiting(entry.path(), error);
        }
    }

    /** Reads an archive again, and the folders open inside it. */
    void readArchiveAgain(String path) {
        archives.forget(path);
        canvas.refresh(path, null);
    }

    /** F5: the folder open read again, or the archive it is in. */
    private void readAgainHere() {
        RemoteEntry directory = canvas.currentDirectory();
        if (directory == null) {
            return;
        }
        String archive = archives.opens(directory) ? directory.path() : null;
        if (archive == null && archives.inside(directory.path())) {
            RemoteEntry holder = archives.knownHolder(directory.path());
            archive = holder == null ? null : holder.path();
        }
        if (archive != null) {
            readArchiveAgain(archive);
        } else {
            changed(null, directory.path());
        }
    }

    /**
     * A program the server lacks for what was asked: offered to install on the entry it was asked for, never
     * installed without a click.
     *
     * @param then what was asked, done again once it is installed
     */
    void offerInstall(String program, String path, Runnable then) {
        if (floating.card() != null || floating.picker() != null) {
            return;
        }
        canvas.menuFor(path).ifPresent(request -> {
            floating.showCard(request);
            ActionCard card = floating.card();
            if (card != null) {
                card.showInstall(program, then);
            }
        });
    }

    /** The archive programs the server has: asked once, then known until something is installed. */
    void withTools(Consumer<ServerTools> then) {
        if (browser == null || !archives.toolsUnknown()) {
            then.accept(archives.tools());
            return;
        }
        worker.execute(() -> {
            ServerTools found = browser.tools();
            Platform.runLater(() -> {
                archives.setTools(found);
                then.accept(found);
            });
        });
    }

    /** Something was installed: the server's programs are asked again next time. */
    void forgetTools() {
        archives.setTools(ServerTools.unknown());
    }

    Archives archives() {
        return archives;
    }

    /**
     * A file double-clicked or entered in the tree: read, shown or played. Inside an archive, it is read straight
     * out of it; what cannot be read there gets its card.
     */
    void activate(RemoteEntry entry) {
        if (entry.type() == RemoteEntry.Type.OTHER) {
            return;
        }
        if (archives.inside(entry.path())) {
            if (com.kubo.model.media.MediaKind.of(entry.name()).isPresent()
                    || ArchiveFormat.ofName(entry.name()).isPresent()) {
                canvas.menuFor(entry.path()).ifPresent(floating::showCard);
            } else {
                readMember(entry);
            }
            return;
        }
        Optional<com.kubo.model.media.MediaKind> shows = com.kubo.model.media.MediaKind.playable(entry.name());
        if (shows.isPresent()) {
            view(entry, shows.get());
        } else {
            open(entry);
        }
    }

    /** What an entry of an archive leads to: itself, or the file a link of the archive names; null out of it. */
    static ArchiveMember followed(Archives.Located located) {
        ArchiveMember member = located.member();
        if (member.type() == RemoteEntry.Type.LINK || member.hardLink()) {
            return located.index().resolve(member).orElse(null);
        }
        return member;
    }

    /** Reads a file of an archive straight out of it, in a window that cannot write it back; its end on asking. */
    void readMember(RemoteEntry entry) {
        Archives.Located located = archives.locate(entry.path()).orElse(null);
        if (located == null || browser == null) {
            return;
        }
        ArchiveMember member = followed(located);
        if (member == null || member.isDirectory()) {
            notice(t("{0}  ·  leads out of the archive", entry.name()), true);
            return;
        }
        EditorWindow window = editors.get(entry.path());
        if (window == null || !window.isShowing()) {
            ArchiveSource source = located.source();
            String engine = located.engine();
            window = new EditorWindow(browser, entry.path(),
                    (Boolean end) -> browser.readMember(source, engine, member, entry.path(), end));
            editors.put(entry.path(), window);
        }
        window.show();
    }

    /** Saves a file of an archive on this computer, straight out of the archive. */
    private void downloadMember(RemoteEntry entry, Path folder) {
        Archives.Located located = archives.locate(entry.path()).orElse(null);
        if (located == null) {
            return;
        }
        ArchiveMember member = followed(located);
        if (member == null || member.isDirectory()) {
            notice(t("{0}  ·  extract it first", entry.name()), true);
            return;
        }
        transfers.downloadMember(located.source(), located.engine(), member, entry, folder);
    }

    /**
     * Extracts on the server, shown with the transfers while it runs; the tree shows the result once there.
     *
     * @param archivePath the archive in the tree
     * @param entries     entries it writes, for its progress; 0 when not known
     */
    void extract(String archivePath, ArchiveCommands.Extraction what, long entries) {
        Optional<ArchiveIndex> index = archives.at(archivePath);
        Optional<ArchiveSource> source = archives.sourceAt(archivePath);
        if (index.isEmpty() || source.isEmpty()) {
            return;
        }
        String engine = index.get().listing().engine();
        transfers.extract(source.get(), engine, what, RemoteEntry.folder(archivePath).name(), entries,
                engine.equals("python"));
    }

    /** Packs entries of a folder into an archive on the server, shown with the transfers while it runs. */
    void pack(String folder, List<String> names, String output, ArchiveFormat format, boolean replace, long entries) {
        transfers.pack(folder, names, output, format, replace, entries);
    }

    /** Reads an archive to its end to say whether it is whole, shown with the transfers. */
    void test(String archivePath) {
        Optional<ArchiveIndex> index = archives.at(archivePath);
        Optional<ArchiveSource> source = archives.sourceAt(archivePath);
        if (index.isEmpty() || source.isEmpty()) {
            return;
        }
        transfers.test(source.get(), index.get().listing().engine(), RemoteEntry.folder(archivePath).name(),
                index.get().listing().members().size());
    }

    /** Everything about an entry, in its card: Alt+Enter, or the card's own item. */
    void showProperties(RemoteEntry entry) {
        if (entry != null) {
            cardFor(entry.path(), card -> card.showProperties(entry));
        }
    }

    /**
     * Opens the card of an entry of the tree, or of a folder's space, and turns it to one of its steps: after an
     * install, what was asked is asked again there.
     */
    void cardFor(String path, Consumer<ActionCard> step) {
        if (floating.picker() != null) {
            return;
        }
        Optional<MenuRequest> request = canvas.menuFor(path);
        if (request.isEmpty()) {
            request = canvas.spaceMenuFor(path);
        }
        request.ifPresent(found -> {
            floating.showCard(found);
            ActionCard card = floating.card();
            if (card != null) {
                step.accept(card);
            }
        });
    }

    /**
     * What an archive holds, for a card that asks without opening it in the tree: from memory while fresh, else
     * listed on the server and kept, as opening it would.
     */
    void withArchive(RemoteEntry archive, Consumer<ArchiveIndex> then, Consumer<ArchiveListing> failed) {
        archives.know(archive);
        Optional<ArchiveIndex> kept = archives.fresh(archive);
        if (kept.isPresent()) {
            then.accept(kept.get());
            return;
        }
        if (browser == null) {
            failed.accept(ArchiveListing.failed(t("No answer")));
            return;
        }
        Optional<ArchiveSource> found = archives.sourceOf(archive);
        if (found.isEmpty()) {
            failed.accept(ArchiveListing.failed(t("Open the archive holding it again")));
            return;
        }
        ArchiveSource source = found.get();
        long packed = archive.type() == RemoteEntry.Type.FILE ? archive.sizeBytes() : -1;
        worker.execute(() -> {
            ArchiveListing listing = browser.listArchive(source, packed, count -> { }, () -> false);
            Platform.runLater(() -> {
                if (listing.failed()) {
                    failed.accept(listing);
                    return;
                }
                ArchiveIndex index = ArchiveIndex.of(archive.path(), listing);
                ArchiveSource read = source.onDisk() ? ArchiveSource.onDisk(source.diskPath(), index.format()) : source;
                archives.keep(archive.path(), index, read, archive);
                canvas.markArchive(archive.path(), index.format().tag());
                then.accept(index);
            });
        });
    }

    /** A folder of the server picked by walking to it, over everything, for a form that needs one. */
    void pickFolder(String title, String start, Consumer<String> chosen) {
        if (browser == null) {
            return;
        }
        com.kubo.ui.PathPicker picker = new com.kubo.ui.PathPicker(title, com.kubo.model.files.PathKind.FOLDER,
                (path, done) -> worker.execute(() -> {
                    DirectoryListing listing;
                    try {
                        listing = browser.list(path);
                    } catch (RuntimeException failed) {
                        listing = DirectoryListing.failed(path, failed.getMessage() == null ? "Unreadable"
                                : failed.getMessage());
                    }
                    DirectoryListing answer = listing;
                    Platform.runLater(() -> done.accept(answer));
                }), start, path -> {
                    hideRootCard();
                    chosen.accept(path);
                }, this::hideRootCard);
        showRootCard(picker);
    }

    /** Work for a card off the JavaFX thread, its answer back on it. */
    <T> void work(Supplier<T> task, Consumer<T> done) {
        worker.execute(() -> {
            T answer;
            try {
                answer = task.get();
            } catch (RuntimeException failed) {
                answer = null;
            }
            T result = answer;
            Platform.runLater(() -> done.accept(result));
        });
    }

    /** Ctrl+F: finds entries by name in the archive open, or under the folder open. */
    void showFind() {
        RemoteEntry directory = canvas.currentDirectory();
        if (directory == null || floating.picker() != null) {
            return;
        }
        canvas.spaceMenuFor(directory.path()).ifPresent(request -> {
            floating.showCard(request);
            ActionCard card = floating.card();
            if (card != null) {
                card.showFind();
            }
        });
    }

    /** Opens the tree down to a path and picks it; inside an archive read, the path is opened from memory. */
    void revealInTree(String path, boolean folder) {
        if (account == null) {
            reveal(path, folder);
            return;
        }
        String directory = folder ? path : RemoteEntry.parentOf(path).orElse("/");
        canvas.showPath(account.home(), directory, folder ? null : path);
    }

    /** Why nothing can be dropped into a folder of the tree, or null when it can. */
    String dropProblem(RemoteEntry folder) {
        if (archives.archiveOrInside(folder)) {
            return t("inside an archive");
        }
        return elevated() ? null : DropHandler.problem(folder, account);
    }

    /** Puts a path on this computer's clipboard. */
    void copyPath(RemoteEntry entry) {
        ClipboardContent content = new ClipboardContent();
        content.putString(entry.path());
        Clipboard.getSystemClipboard().setContent(content);
        notice(t("copied  {0}", entry.path()), false);
    }

    /** The folder holding an entry, as the tree read it; empty when its column is not there. */
    Optional<RemoteEntry> holderOf(String path) {
        return canvas.menuFor(path).map(MenuRequest::folder);
    }

    /** The folder's entries as last read, for the forms that pick among them; empty when not read. */
    List<RemoteEntry> entriesOf(String folder) {
        CachedListing cached = cache.get(folder);
        if (cached != null) {
            return cached.listing().entries();
        }
        return canvas.entriesOf(folder);
    }

    // Building

    private void applyFilter() {
        canvas.setFilter(foldersAndFiles.isSelected(), hiddenToggle.isSelected());
    }

    private HBox buildZoomBar() {
        Button out = new Button("−");
        Button in = new Button("+");
        Button reset = new Button("100 %");
        Button fit = new Button(t("fit"));
        for (Button button : new Button[]{out, in, reset, fit}) {
            button.getStyleClass().add("zoom-button");
            button.setFocusTraversable(false);
        }
        out.setOnAction(event -> canvas.zoomOut());
        in.setOnAction(event -> canvas.zoomIn());
        reset.setOnAction(event -> canvas.resetZoom());
        fit.setOnAction(event -> canvas.fit());
        canvas.setOnZoomChanged(value -> reset.setText(Math.round(value * 100) + " %"));

        HBox bar = new HBox(4, out, reset, in, fit);
        bar.setAlignment(Pos.CENTER_RIGHT);
        bar.getStyleClass().add("zoom-bar");
        bar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        StackPane.setAlignment(bar, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(bar, new Insets(0, 24, 18, 0));
        return bar;
    }

    /**
     * Gives the file manager the session's root state: the ROOT button appears, and every file command runs as
     * root while root mode is on.
     */
    public void setRootSession(com.kubo.privilege.RootSession session) {
        this.rootSession = session;
        if (browser != null) {
            browser.setRootSession(session);
        }
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session,
                (command, done) -> worker.execute(() -> {
                    com.kubo.command.CommandEntry entry = browser == null ? null : browser.verify(command);
                    Platform.runLater(() -> done.accept(entry));
                }),
                this::showRootCard, this::hideRootCard));
    }

    /** The root state given to these files, or null before it is known. */
    com.kubo.privilege.RootSession rootSession() {
        return rootSession;
    }

    /**
     * True when file commands are currently running as root, so the cards stop withholding actions the connected
     * user could not do on their own but root can.
     */
    boolean elevated() {
        return browser != null && browser.elevated();
    }

    /** A card from outside the file manager, such as a look at a repository, over it. */
    public void showCard(Region card) {
        showRootCard(card);
    }

    public void hideCard() {
        hideRootCard();
    }

    private void showRootCard(Region card) {
        hideRootCard();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        rootOverlay = new StackPane(scrim, card);
        rootOverlay.setMinSize(0, 0);
        getChildren().add(rootOverlay);
    }

    private void hideRootCard() {
        if (rootOverlay != null) {
            getChildren().remove(rootOverlay);
            rootOverlay = null;
        }
    }

    /** The window's bar: the wordmark, where the tree is, and the root button. */
    private HBox buildBar() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label(t("files"));
        window.getStyleClass().add("term-window");
        pathLabel.getStyleClass().setAll("label", "term-window-quiet");
        pathLabel.setMinWidth(0);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, pathLabel, spacer, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");
        return bar;
    }

    /** What moves the tree and what it shows, as the row of words every screen has under its bar. */
    private HBox buildHeader() {
        foldersOnly.setToggleGroup(viewGroup);
        foldersAndFiles.setToggleGroup(viewGroup);
        foldersAndFiles.setSelected(true);
        Button homeButton = bar(t("home"), event -> canvas.goHome());
        Button backButton = bar(t("back"), event -> canvas.back());
        Button importButton = bar(t("this computer"), event -> toggleLocal());
        importButton.getStyleClass().add("apps-lit");
        Button logsButton = bar(t("log"), event -> onLogs.run());
        shellToggle.setSelected(true);
        shellToggle.setOnAction(event -> setShellVisible(shellToggle.isSelected()));
        for (Region control : new Region[]{foldersOnly, foldersAndFiles, hiddenToggle, shellToggle}) {
            control.setMinWidth(Region.USE_PREF_SIZE);
        }
        Region rule = new Region();
        rule.getStyleClass().add("rail-separator");
        rule.setMinSize(1, 16);
        rule.setMaxSize(1, 16);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox shows = new HBox(6, foldersOnly, foldersAndFiles, hiddenToggle);
        shows.setAlignment(Pos.CENTER_LEFT);
        serverSlot.setAlignment(Pos.CENTER_LEFT);
        setServerButtons(List.of());
        HBox header = new HBox(18, homeButton, backButton, importButton, serverSlot, rule, shows, spacer, logsButton,
                shellToggle);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().addAll("home-nav", "redis-actions");
        return header;
    }

    private static Button bar(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(action);
        return button;
    }

    private static ToggleButton toggle(String text) {
        ToggleButton toggle = new ToggleButton(text);
        toggle.getStyleClass().add("kfilter");
        toggle.setFocusTraversable(false);
        return toggle;
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static Path defaultDownloads() {
        Path home = Path.of(System.getProperty("user.home"));
        Path downloads = home.resolve("Downloads");
        return Files.isDirectory(downloads) ? downloads : home;
    }
}
