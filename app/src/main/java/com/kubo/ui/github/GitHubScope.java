package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.github.Git;
import com.kubo.github.GitHubCommands;
import com.kubo.github.GitHubService;
import com.kubo.github.GitService;
import com.kubo.github.RepoFiles;
import com.kubo.github.GitWords;
import com.kubo.model.files.PathKind;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.look.Worn;
import javafx.scene.canvas.Canvas;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The git repositories on the server and the GitHub they come from.
 *
 * <p>The left is a map: GitHub and the account that goes there, and under the wall of the server every repository by what it needs,
 * the commits that wait drawn on its line. The right is what waits for somebody, then the one picked: its line and GitHub's, what can
 * be done to it, and below, its changes with the diff in place and what makes a commit of them, its history, its branches and its
 * GitHub activity. "my github" swaps the left for the repositories of the account signed in with gh, each one a click from a clone.
 */
public final class GitHubScope extends StackPane {

    public static final String ATTENTION = "GITHUB";

    /** What the screen needs from the window around it. */
    public interface Hands {

        /** Shows a path in the files window. */
        void openFiles(String path, boolean folder);

        /** Shows one file in the editor, that is written there when it does not exist yet. */
        void edit(String path, Runnable saved);

        /** Opens the download page over this screen. */
        void software(Consumer<Region> show, Runnable hide);

        /** Reads the server's folders, for the folder picker. */
        PathPicker.Lister folders();

        /** Opens a link in the browser of this computer. */
        void browse(String url);

        /** Checks a root command, for the root button. */
        BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify();
    }

    /**
     * What to offer once a pull has brought new code into a folder: restarting the app that runs from it.
     *
     * @param words what the button says: "restart api"
     */
    public record FollowUp(String path, String words, Runnable run) {
    }

    private enum Mode { SERVER, ACCOUNT, GRAPH, KEYS }

    private enum Panel { CHANGES, HISTORY, BRANCHES, GITHUB }

    /** From here on there is a field to find one of them. */
    private static final int MANY = 12;
    /** How many workflows are named one by one. */
    private static final int FLOWS = 5;
    private static final Color FAINT = Color.web("#4a4a5c");

    private final GitService git;
    private final GitHubService hub;
    private final Hands hands;
    private final String target;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-github");
        thread.setDaemon(true);
        return thread;
    });
    /** GitHub on its own thread, so a slow answer from it never holds the server's reads back. */
    private final ExecutorService hubWorker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-github-hub");
        thread.setDaemon(true);
        return thread;
    });

    private final ObservableList<Git.Summary> found = FXCollections.observableArrayList();
    private final RepoMap map = new RepoMap();
    private final RepoNow waiting = new RepoNow();
    /** Who the server is signed in to GitHub as, null while that is not known. */
    private com.kubo.github.ServerGitHub.State account;
    private Tile nowTile;
    private final Button fromRepo = Tile.back(this::letGo);
    /** The changed files that stay out of the next commit. */
    private final Set<String> leftOut = new HashSet<>();
    /** The files of the repository that are about git itself, and whose they are. */
    private RepoFiles files;
    private String filesOf = "";
    private final TextField message = new TextField();
    private final TextField authorName = new TextField();
    private final TextField authorEmail = new TextField();
    private final VBox commitBox = new VBox(8);
    private Button commitButton;
    /** GitHub did not take the account or the key it was asked with. */
    private boolean refused;
    private final ObservableList<GitHubService.Repository> mine = FXCollections.observableArrayList();
    private final FilteredList<GitHubService.Repository> mineShown = new FilteredList<>(mine);
    private final MineBoard mineBoard = new MineBoard();
    private final RepoTrack track = new RepoTrack();
    /** The folders of the changes list opened by hand. */
    private final Set<String> openFolders = new HashSet<>();

    private final TextField search = new TextField();
    private final TextField mineSearch = new TextField();

    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final Button serverTab = bar(t("on the server"));
    private final Button accountTab = bar(t("my github"));
    private final Button graphTab = bar(t("graph"));
    /** The keys and tokens that reach GitHub from this server, and who commits as whom. */
    private final Button keysTab = bar(t("keys and tokens"));
    private final VBox keysScreen = new VBox(14);
    private final VBox keysTop = new VBox(10);
    private com.kubo.ui.secrets.KeysBoard keysBoard;
    private com.kubo.secrets.SecretsService secrets;
    private Runnable allKeys = () -> { };
    private com.kubo.model.secrets.Secrets secretsRead;
    private String secretsProblem;
    private boolean secretsReading;
    private HBox mainBody;
    private GraphScreen graphScreen;
    private final Button findButton = bar(t("search again"));
    private final Pulse working = new Pulse();
    private final Label tally = new Label();

    private final VBox serverBox = new VBox(14);
    private final VBox accountBox = new VBox(12);
    private final VBox emptyBox = new VBox(10);
    private final Label accountWho = new Label();
    private final VBox accountTrouble = new VBox(10);
    private final Button previous = KuboCard.smallQuiet(t("previous"), () -> loadAccount(this.page.number() - 1));
    private final Button next = KuboCard.smallQuiet(t("next"), () -> loadAccount(this.page.number() + 1));
    private final Label pageLabel = new Label();
    private Tile leftTile;

    private final VBox detail = new VBox(8);
    private Tile repoTile;
    private final Button changesTab = bar(t("changes"));
    private final Button historyTab = bar(t("history"));
    private final Button branchesTab = bar(t("branches"));
    private final Button githubTab = bar("github");
    private final VBox panelBody = new VBox(6);
    private final ScrollPane panelScroll = new ScrollPane(panelBody);
    private final Label panelNote = new Label();
    private final ToggleGroup viewGroup = new ToggleGroup();
    private final ToggleButton prsView = filter(t("pull requests"), GitHubCommands.View.PULL_REQUESTS);
    private final ToggleButton issuesView = filter(t("issues"), GitHubCommands.View.ISSUES);
    private final ToggleButton runsView = filter(t("runs"), GitHubCommands.View.ACTIONS);
    private final ToggleButton releasesView = filter(t("releases"), GitHubCommands.View.RELEASES);
    /** Stars, forks, languages, visits: GitHub's numbers about the repository. */
    private final ToggleButton statsView = statsFilter();
    private boolean showingStats = true;
    private GitHubService.Stats stats;
    private String statsFor = "";
    private String statsProblem;
    private boolean statsLoading;

    private final Label statusMode = new Label("github");
    private final Label statusMessage = new Label();
    private final Label versionFact = new Label();

    private Mode mode = Mode.SERVER;
    private Panel panel = Panel.CHANGES;
    private GitHubCommands.View view = GitHubCommands.View.PULL_REQUESTS;
    private Instant now = Instant.now();

    /** null while unknown, empty when the server has no git. */
    private String gitVersion;
    private boolean searched;
    private Git.Repository repo;
    private String pickedPath;
    /** A path asked for that turned out not to be a repository, with what git said. */
    private String notRepository;
    private String notRepositoryWhy = "";
    private String wantedPath;
    private String diffFile;
    private String diffText;
    private boolean diffLoading;

    private GitHubService.Page page;
    private GitHubService.Repository pickedMine;
    private String accountProblem;
    private boolean accountLoading;

    private GitHubService.Listing activity;
    private String activityFor = "";
    private GitHubCommands.View activityView;
    private String activityProblem;
    private boolean activityLoading;

    private int busy;
    private boolean acting;
    private String actingWords = "";
    private final Deque<String> live = new ArrayDeque<>();
    private String actionNote = "";
    private boolean actionNoteBad;
    private FollowUp followUp;
    private boolean offerFollowUp;
    private Runnable dropRootListener = () -> { };

    private StackPane overlay;
    private StackPane topOverlay;
    private boolean closed;
    private com.kubo.ui.Journal journal;

    public GitHubScope(GitService git, GitHubService hub, Hands hands, String target) {
        this.git = git;
        this.hub = hub;
        this.hands = hands;
        this.target = target == null ? "" : target;
        getStyleClass().add("scope-view");

        VBox page = new VBox(buildBar(), buildActions(), buildBody(), buildStatus());
        page.getStyleClass().add("scope-view");
        VBox.setVgrow(page.getChildren().get(2), Priority.ALWAYS);
        getChildren().add(page);
        setMode(Mode.SERVER);
        drawDetail();
        drawPanel();
    }

    // Lent to another screen

    /** The screen that shows one repository of its own, with the right side of this one: what it is told, and what it does instead. */
    public interface Borrower {
        /** A repository was read, again after each action; null when the folder is none. */
        void read(Git.Repository repository);

        /** It could not be read: why, and what asks again, null when asking again would not help. */
        void unread(String why, Runnable again);

        /** What is being asked of the server, empty once it is over. */
        void doing(String words);

        /** What was asked of git went well, or why it did not. */
        void done(String words, boolean failed);

        /** Nothing more to go back from: the screen shows its own side again. */
        void close();

        void show(Region card);

        void hide();

        /** The history of this repository as a graph. */
        void graph(String path);
    }

    private Borrower borrower;

    /** Gives the side of the repository picked to another screen; this one is then never shown itself. */
    public Region lend(Borrower borrower) {
        this.borrower = borrower;
        searched = true;
        ((StackPane) repoTile.getParent()).getChildren().remove(repoTile);
        show(repoTile, true);
        readAccount();
        return repoTile;
    }

    /** One step back, as "back" and Escape do. */
    public void stepBack() {
        if (!back()) {
            borrower.close();
        }
    }

    /** Reads the repository shown again, when something else changed its files. */
    public void readAgain() {
        if (pickedPath != null && !acting) {
            read(pickedPath, repo == null ? null : repo.owner());
        }
    }

    /** The same once gh is there: who the server is signed in as may have changed too. */
    public void againWithAccount() {
        readAgain();
        readAccount();
    }

    /** What the repository needs, done from the screen that borrowed it. */
    public void pullOrJoin() {
        if (repo != null) {
            if (repo.ahead() > 0 && repo.behind() > 0) {
                join();
            } else {
                pull();
            }
        }
    }

    public void pushNow() {
        push();
    }

    public void askGitHub() {
        if (repo != null) {
            fetch();
        }
    }

    /** Its changes, with what makes a commit of them; one of them open when named. */
    public void showChanges(String file) {
        setPanel(Panel.CHANGES);
        if (repo == null) {
            return;
        }
        repo.changes().stream().filter(change -> change.file().equals(file)).findFirst().ifPresent(change -> {
            openFolders.add(parentOf(file));
            if (!file.equals(diffFile)) {
                loadDiff(change);
            }
        });
        if (repo.conflicts() == 0) {
            message.requestFocus();
        }
    }

    /** Opens the graph of this repository. */
    public void openGraph(String path) {
        toDo = () -> setMode(Mode.GRAPH);
        toDoTo = path;
        if (repo != null && repo.path().equals(path)) {
            toDo = null;
            setMode(Mode.GRAPH);
        } else {
            open(path);
        }
    }

    // Starting and opening

    /** Asks for git's version, then looks for repositories. */
    public void start() {
        if (git == null) {
            return;
        }
        begin(t("searching"));
        worker.execute(() -> {
            String version;
            List<Git.Summary> summaries = List.of();
            String trouble = null;
            try {
                version = git.version();
                if (!version.isEmpty()) {
                    summaries = git.find();
                }
            } catch (RuntimeException failed) {
                version = gitVersion == null ? "?" : gitVersion;
                trouble = failed.getMessage();
            }
            String answer = version;
            List<Git.Summary> repositories = summaries;
            String said = trouble;
            Platform.runLater(() -> {
                end();
                if (closed) {
                    return;
                }
                gitVersion = answer;
                showFound(repositories);
                readAccount();
                if (said != null) {
                    notice(t("search failed: {0}", said), true);
                    com.kubo.ui.Missed.in(this, this::start);
                }
            });
        });
    }

    /** Opens one folder of the server as a repository, whether the search found it or not. */
    public void open(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        if (borrower != null) {
            // Entered again: what was known of it is shown while it is read.
            boolean same = repo != null && repo.path().equals(path);
            if (same) {
                borrower.read(repo);
            }
            read(path, same ? repo.owner() : null);
            return;
        }
        setMode(Mode.SERVER);
        if (!searched) {
            wantedPath = path;
            return;
        }
        for (Git.Summary summary : found) {
            if (summary.path().equals(path)) {
                search.clear();
                pickSummary(summary);
                return;
            }
        }
        read(path, null);
    }

    /** Opens the clone card with a folder already chosen: the folder to clone inside of. */
    public void cloneInto(String folder) {
        clone(null, null, folder == null ? null : folder.endsWith("/") ? folder : folder + "/");
    }

    /** What to offer after a pull into one folder. */
    public void setFollowUp(FollowUp followUp) {
        this.followUp = followUp;
        drawDetail();
    }

    /** Gives this screen the session's root state, which puts the root button in its header. */
    public void setRootSession(RootSession session) {
        if (session == null) {
            return;
        }
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session, hands.verify(), this::showOverlay,
                this::hideOverlay));
        // Root changes whose files git works on, and which repositories it can see: read again.
        ChangeListener<Boolean> listener = (observable, before, elevated) -> {
            if (closed) {
                return;
            }
            if (secretsRead != null || secretsProblem != null) {
                readKeys(true);
            }
            if (borrower == null && (gitVersion == null || gitVersion.isEmpty())) {
                return;
            }
            refind();
        };
        session.elevatedProperty().addListener(listener);
        dropRootListener = () -> session.elevatedProperty().removeListener(listener);
    }

    /**
     * Lays the journal over the screen until its first reading is in: call before {@link #start}.
     *
     * @param who user@host
     */
    public void openJournal(com.kubo.command.CommandService commands, String who) {
        if (journal == null) {
            journal = new com.kubo.ui.Journal(GitHubScope::words);
            // Over the page, under any card.
            getChildren().add(1, journal);
        }
        journal.opening(commands, who, com.kubo.command.CommandService.Origin.GITHUB);
    }

    /** What one of the github commands asks, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.github.GitCommands.VERSION)) {
            return t("git version");
        }
        if (command.contains("@@repo")) {
            return t("repositories");
        }
        if (command.contains("echo '@@status'")) {
            return t("repository");
        }
        if (command.contains("log --topo-order")) {
            return t("graph");
        }
        return null;
    }

    public void shutdown() {
        closed = true;
        if (journal != null) {
            journal.close();
        }
        dropRootListener.run();
        worker.shutdownNow();
        hubWorker.shutdownNow();
    }

    // Building

    private HBox buildBar() {
        Label window = new Label("github");
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText(target);
        Button software = new Button(t("tools"));
        software.setGraphic(Glyph.of(Glyph.Kind.DOWNLOAD, 13, KuboCard.terminal(KuboCard.CYAN)));
        software.getStyleClass().add("head-button");
        software.setFocusTraversable(false);
        com.kubo.ui.Tips.later(software, t("software"));
        software.setOnAction(event -> hands.software(this::showOverlay, this::hideOverlay));
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new com.kubo.ui.HeadBar(com.kubo.ui.ScreenSigns.of("github"), window, who, software, rootSlot);
        return bar;
    }

    private HBox buildActions() {
        serverTab.setOnAction(event -> setMode(Mode.SERVER));
        accountTab.setOnAction(event -> setMode(Mode.ACCOUNT));
        graphTab.setOnAction(event -> setMode(Mode.GRAPH));
        graphTab.setDisable(true);
        keysTab.setOnAction(event -> setMode(Mode.KEYS));
        show(keysTab, false);
        findButton.setOnAction(event -> {
            refind();
            readAccount();
        });
        Button clone = bar(t("clone from github"));
        clone.getStyleClass().add("apps-lit");
        clone.setOnAction(event -> clone(null, null, null));
        Button openPath = bar(t("open a folder"));
        openPath.setOnAction(event -> askPath());
        Region rule = new Region();
        rule.getStyleClass().add("rail-separator");
        rule.setMinSize(1, 16);
        rule.setMaxSize(1, 16);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        working.setRunning(false);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        search.setPrefWidth(150);
        show(search, false);
        HBox row = new HBox(18, serverTab, accountTab, graphTab, keysTab, rule, findButton, clone, openPath, search, spacer,
                working, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    private StackPane buildBody() {
        // The repositories on the server.
        search.getStyleClass().add("kfind");
        search.setPromptText(t("filter"));
        search.textProperty().addListener((observable, before, text) -> applyFilter());
        RepoMap.Hands its = new RepoMap.Hands() {
            @Override
            public void open(Git.Summary one) {
                if (one.path().equals(pickedPath)) {
                    letGo();
                } else {
                    pickSummary(one);
                }
            }

            @Override
            public void act(Git.Summary one) {
                actOn(one);
            }

            @Override
            public void account() {
                signIn(null);
            }
        };
        map.setHands(its);
        map.setOnBlank(this::letGo);
        waiting.setHands(its);
        VBox.setVgrow(map, Priority.ALWAYS);
        emptyBox.setMinHeight(Region.USE_PREF_SIZE);
        serverBox.getChildren().setAll(emptyBox, map);
        VBox.setVgrow(serverBox, Priority.ALWAYS);

        // The repositories of the account signed in on this computer.
        accountWho.getStyleClass().add("kpanel-name");
        accountWho.setMinWidth(0);
        mineSearch.getStyleClass().add("kfind");
        mineSearch.setPromptText(t("filter"));
        mineSearch.textProperty().addListener((observable, before, text) -> applyMineFilter());
        mineBoard.setHands(new MineBoard.Hands() {
            @Override
            public void pick(GitHubService.Repository repository) {
                pickMine(repository);
            }

            @Override
            public void open(String path) {
                GitHubScope.this.open(path);
            }

            @Override
            public void clone(GitHubService.Repository repository) {
                GitHubScope.this.clone(repository.name(), repository.privateRepository(), null);
            }
        });
        VBox.setVgrow(mineBoard, Priority.ALWAYS);
        pageLabel.getStyleClass().add("home-muted");
        HBox pages = new HBox(10, previous, pageLabel, next);
        pages.setAlignment(Pos.CENTER_LEFT);
        accountTrouble.setMinHeight(Region.USE_PREF_SIZE);
        accountBox.getChildren().setAll(accountWho, accountTrouble, mineSearch, mineBoard, pages);
        VBox.setVgrow(accountBox, Priority.ALWAYS);

        StackPane left = new StackPane(serverBox, accountBox);
        leftTile = new Tile(t("map"), left).accent("tile-amber");
        leftTile.setMinWidth(500);
        HBox.setHgrow(leftTile, Priority.ALWAYS);

        // The repository picked.
        // As tall as what it says: the panel under it takes the rest.
        detail.setMinWidth(0);
        detail.setMinHeight(Region.USE_PREF_SIZE);
        // Short windows scroll the repository rather than push its changes off the screen.
        ScrollPane detailScroll = new ScrollPane(detail) {
            @Override
            protected double computePrefHeight(double width) {
                double inner = getViewportBounds().getWidth();
                return Math.ceil(detail.prefHeight(inner > 0 ? inner : -1)) + 4;
            }
        };
        detailScroll.setFitToWidth(true);
        detailScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        detailScroll.getStyleClass().add("track-scroll");
        detailScroll.setMinHeight(0);
        detail.heightProperty().addListener((observable, before, now) -> detailScroll.requestLayout());

        // Its changes, history, branches and github.
        changesTab.setOnAction(event -> setPanel(Panel.CHANGES));
        historyTab.setOnAction(event -> setPanel(Panel.HISTORY));
        branchesTab.setOnAction(event -> setPanel(Panel.BRANCHES));
        githubTab.setOnAction(event -> setPanel(Panel.GITHUB));
        panelNote.getStyleClass().add("home-muted");
        panelNote.setMinWidth(0);
        Region tabGap = new Region();
        HBox.setHgrow(tabGap, Priority.ALWAYS);
        HBox tabs = new HBox(16, changesTab, historyTab, branchesTab, githubTab, tabGap, panelNote);
        tabs.setAlignment(Pos.CENTER_LEFT);
        panelBody.setMinWidth(0);
        panelScroll.setFitToWidth(true);
        panelScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        panelScroll.getStyleClass().add("track-scroll");
        VBox.setVgrow(panelScroll, Priority.ALWAYS);
        panelScroll.setMinHeight(0);
        panelScroll.setPrefHeight(60);
        tabs.setMinHeight(Region.USE_PREF_SIZE);
        commitBox.setMinHeight(Region.USE_PREF_SIZE);
        prepareCommit();

        // The repository takes what it needs, its changes everything else, and never less than half.
        VBox desk = new VBox(12, detailScroll, tabs, panelScroll, commitBox) {
            @Override
            protected void layoutChildren() {
                double room = getHeight();
                // Few changes leave it more.
                double under = tabs.prefHeight(getWidth()) + panelBody.prefHeight(getWidth()) + 48
                        + (commitBox.isManaged() ? commitBox.prefHeight(getWidth()) + 12 : 0);
                double wanted = Math.min(Math.max(110, room - Math.min(under,
                        Math.max(200, room * (borrower != null && diffFile != null ? 0.74 : 0.5)))), detailScroll.prefHeight(getWidth()));
                detailScroll.setMinHeight(wanted);
                detailScroll.setMaxHeight(wanted);
                super.layoutChildren();
            }
        };
        desk.setMinHeight(0);
        repoTile = new Tile(t("repository"), desk).accent("tile-violet").before(fromRepo);
        repoTile.setMinHeight(0);
        nowTile = new Tile(t("right now"), waiting).accent("tile-green");
        nowTile.setMinHeight(0);
        StackPane right = new StackPane(nowTile, repoTile);
        right.setMinHeight(0);
        right.setMinWidth(440);
        right.setPrefWidth(460);
        right.setMaxWidth(620);

        mainBody = new HBox(18, leftTile, right);
        mainBody.widthProperty().addListener((observable, before, now) ->
                right.setPrefWidth(Math.max(440, Math.min(560, now.doubleValue() * 0.34))));
        mainBody.getStyleClass().addAll("home-body", "tiles", "people-tiles");
        addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getButton() == javafx.scene.input.MouseButton.BACK && overlay == null && back()) {
                event.consume();
            }
        });
        addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == javafx.scene.input.KeyCode.ESCAPE && overlay == null && back()) {
                event.consume();
            }
        });
        graphScreen = new GraphScreen(git, worker, hands::browse, () -> setMode(Mode.SERVER));
        show(graphScreen, false);
        keysScreen.getStyleClass().addAll("home-body", "tiles");
        keysScreen.setMinHeight(0);
        show(keysScreen, false);
        return new StackPane(mainBody, graphScreen, keysScreen);
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        versionFact.getStyleClass().add("status-fact");
        return new com.kubo.ui.FootBar(statusMode, statusMessage, versionFact);
    }

    // The two sides

    private void setMode(Mode wanted) {
        if (wanted == Mode.GRAPH && repo == null) {
            return;
        }
        mode = wanted;
        boolean graph = wanted == Mode.GRAPH;
        boolean keys = wanted == Mode.KEYS;
        show(mainBody, !graph && !keys);
        show(graphScreen, graph);
        show(keysScreen, keys);
        serverTab.getStyleClass().remove("tab-on");
        accountTab.getStyleClass().remove("tab-on");
        graphTab.getStyleClass().remove("tab-on");
        keysTab.getStyleClass().remove("tab-on");
        (graph ? graphTab : keys ? keysTab : wanted == Mode.SERVER ? serverTab : accountTab).getStyleClass()
                .add("tab-on");
        show(findButton, wanted == Mode.SERVER);
        if (keys) {
            if (secretsRead == null && !secretsReading) {
                readKeys(false);
            }
            drawKeys();
            return;
        }
        if (graph) {
            graphScreen.show(repo);
            notice(t("the history of {0}", repo.path()), false);
            return;
        }
        boolean server = wanted == Mode.SERVER;
        show(serverBox, server);
        show(accountBox, !server);
        leftTile.setTitle(server ? t("map") : t("my github"));
        leftTile.getStyleClass().removeAll("tile-amber", "tile-violet");
        leftTile.accent(server ? "tile-amber" : "tile-violet");
        if (!server && page == null && !accountLoading && accountProblem == null) {
            loadAccount(1);
        }
        if (!server) {
            panel = Panel.GITHUB;
        } else if (panel == Panel.GITHUB) {
            panel = Panel.CHANGES;
        }
        drawAccount();
        drawDetail();
        drawPanel();
        drawTally();
    }

    // Keys and tokens

    /**
     * Lets the screen show the keys and tokens that reach GitHub: the tab appears.
     *
     * @param hands   what the board opens elsewhere; its restrict is done here
     * @param allKeys opens the keys screen, with every secret of the server
     */
    public void setKeys(com.kubo.secrets.SecretsService service, com.kubo.ui.secrets.KeysBoard.Hands hands,
                        Runnable allKeys) {
        secrets = service;
        this.allKeys = allKeys == null ? () -> { } : allKeys;
        keysBoard = new com.kubo.ui.secrets.KeysBoard(service, worker, new com.kubo.ui.secrets.KeysBoard.Hands() {
            @Override
            public void reveal(String path, boolean folder) {
                hands.reveal(path, folder);
            }

            @Override
            public void read(String path) {
                hands.read(path);
            }

            @Override
            public void repository(String path) {
                open(path);
            }
        }, new com.kubo.ui.secrets.KeysBoard.Screen() {
            @Override
            public void notice(String words, boolean bad) {
                GitHubScope.this.notice(bad ? lower(words) : words, bad);
            }

            @Override
            public void cover(Region card) {
                showOverlay(card);
            }

            @Override
            public void uncover() {
                hideOverlay();
            }

            @Override
            public void again() {
                readKeys(true);
            }

            @Override
            public void root() {
                rootSlot.getChildren().stream().filter(com.kubo.ui.RootButton.class::isInstance).map(com.kubo.ui.RootButton.class::cast).findFirst()
                        .ifPresent(com.kubo.ui.RootButton::fire);
            }
        }, true);
        VBox.setVgrow(keysBoard, Priority.ALWAYS);
        keysScreen.getChildren().setAll(keysTop, keysBoard);
        show(keysTab, true);
    }

    private void readKeys(boolean quiet) {
        if (secrets == null || secretsReading || closed) {
            return;
        }
        secretsReading = true;
        if (!quiet) {
            begin(t("looking for keys"));
        }
        Runnable over = quiet ? () -> { } : keysBoard.over(t("reading"), t("keys, tokens, certificates"));
        drawKeys();
        worker.execute(() -> {
            com.kubo.model.secrets.Secrets answer = null;
            String trouble = null;
            try {
                answer = secrets.read();
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("the server did not answer") : failed.getMessage();
            }
            com.kubo.model.secrets.Secrets found = answer;
            String said = trouble;
            Platform.runLater(() -> {
                secretsReading = false;
                over.run();
                if (!quiet) {
                    end();
                }
                if (closed) {
                    return;
                }
                if (found != null) {
                    secretsRead = found;
                    secretsProblem = null;
                } else {
                    secretsProblem = said;
                    if (mode == Mode.KEYS) {
                        notice(lower(said), true);
                    }
                    com.kubo.ui.Missed.in(keysTop, () -> readKeys(false));
                }
                drawKeys();
            });
        });
    }

    private void drawKeys() {
        if (keysBoard == null) {
            return;
        }
        keysTop.getChildren().clear();
        com.kubo.model.secrets.Secrets read = secretsRead;
        HBox line = new HBox(18);
        line.setAlignment(Pos.CENTER_LEFT);
        if (read == null && secretsProblem != null) {
            line.getChildren().add(KuboCard.line(lower(secretsProblem)));
        }
        line.getChildren().addAll(com.kubo.ui.ScreenFrame.action(t("new key"), keysBoard::make),
                com.kubo.ui.ScreenFrame.action(t("read again"), () -> readKeys(false)),
                com.kubo.ui.ScreenFrame.action(t("every key of the server"), allKeys));
        keysTop.getChildren().add(line);
        keysBoard.show(read, t("no key or token for github on this server"));
        if (mode == Mode.KEYS) {
            notice(read == null ? "" : t("keys and tokens that reach github"), false);
        }
    }

    /** Only for the previews: the keys tab, with what a scan found and one secret picked. */
    void showKeysForPreview(com.kubo.model.secrets.Secrets found, String pickedName) {
        secretsRead = found;
        setMode(Mode.KEYS);
        keysBoard.pick(pickedName);
    }

    private void setPanel(Panel wanted) {
        panel = wanted;
        drawPanel();
    }

    // The search

    private void refind() {
        if (git == null || closed) {
            return;
        }
        if (borrower != null) {
            readAgain();
            return;
        }
        begin(t("searching"));
        worker.execute(() -> {
            List<Git.Summary> summaries;
            try {
                summaries = git.find();
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    notice(t("search failed: {0}", failed.getMessage()), true);
                });
                return;
            }
            Platform.runLater(() -> {
                end();
                if (!closed) {
                    showFound(summaries);
                    if (pickedPath != null) {
                        read(pickedPath, repo == null ? null : repo.owner());
                    }
                }
            });
        });
    }

    private void showFound(List<Git.Summary> summaries) {
        searched = true;
        now = Instant.now();
        List<Git.Summary> ordered = new ArrayList<>(summaries);
        ordered.sort(Comparator.comparing((Git.Summary summary) -> summary.state().ordinal())
                .thenComparing(Git.Summary::name, String.CASE_INSENSITIVE_ORDER));
        found.setAll(ordered);
        versionFact.setText(gitVersion == null || gitVersion.isEmpty() ? t("no git") : t("read at {0}",
                java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss").format(java.time.LocalTime.now())));
        who.setText(target);
        drawEmpty();
        drawTally();
        if (wantedPath != null) {
            String path = wantedPath;
            wantedPath = null;
            open(path);
        }
        drawBoard();
        notice(gitVersion != null && gitVersion.isEmpty() ? t("git is not on this server") : found.isEmpty()
                ? t("no repository found") : found.size() == 1 ? t("1 repository found")
                : t("{0} repositories found", found.size()), false);
    }

    private void drawBoard() {
        show(search, mode == Mode.SERVER && (found.size() >= MANY || !search.getText().isEmpty()));
        map.show(found, search.getText(), git == null ? "" : git.me(), gitVersion);
        map.choose(pickedPath);
        waiting.show(found);
        drawRight();
    }

    /** What waits, or the one that is picked. */
    private void drawRight() {
        boolean one = mode != Mode.SERVER || pickedPath != null;
        show(nowTile, !one);
        show(repoTile, one);
        show(fromRepo, mode == Mode.SERVER);
    }

    /** All of them again. */
    private void letGo() {
        if (borrower != null) {
            borrower.close();
            return;
        }
        if (acting) {
            return;
        }
        pickedPath = null;
        repo = null;
        notRepository = null;
        diffFile = null;
        graphTab.setDisable(true);
        drawBoard();
        drawDetail();
        drawPanel();
    }

    private void seeGraph() {
        if (borrower != null) {
            borrower.graph(repo.path());
        } else {
            setMode(Mode.GRAPH);
        }
    }

    /** One step back from what is shown. False when there is nowhere to go. */
    private boolean back() {
        if (mode != Mode.SERVER) {
            setMode(Mode.SERVER);
            return true;
        }
        if (pickedPath == null || acting) {
            return false;
        }
        if (diffFile != null) {
            diffFile = null;
            drawPanel();
        } else if (borrower != null) {
            return false;
        } else {
            letGo();
        }
        return true;
    }

    /** What a repository needs, from the map: the one thing that is sure to be wanted, the others shown first. */
    private void actOn(Git.Summary one) {
        switch (RepoMap.Need.of(one)) {
            case BEHIND -> whenRead(one, this::pull);
            case AHEAD -> whenRead(one, this::push);
            default -> whenRead(one, () -> {
                setPanel(one.changes() > 0 ? Panel.CHANGES : Panel.HISTORY);
                if (one.conflicts() == 0 && one.changes() > 0) {
                    message.requestFocus();
                }
            });
        }
    }

    /** A repository picked on the board: read in full unless it is the one already shown. */
    private void pickSummary(Git.Summary chosen) {
        if (chosen != null && !chosen.path().equals(pickedPath == null ? "" : pickedPath)) {
            read(chosen.path(), chosen.owner());
        }
        drawBoard();
    }

    /** Does something to a repository, read first when it is not the one shown. */
    private void whenRead(Git.Summary summary, Runnable act) {
        if (repo != null && repo.path().equals(summary.path())) {
            act.run();
            return;
        }
        toDo = act;
        toDoTo = summary.path();
        pickSummary(summary);
    }

    private Runnable toDo;
    private String toDoTo;

    private void applyFilter() {
        drawBoard();
    }

    /** What the left says when there is nothing to list: no git at all, or no repository found. */
    private void drawEmpty() {
        emptyBox.getChildren().clear();
        boolean noGit = gitVersion != null && gitVersion.isEmpty();
        boolean none = searched && found.isEmpty() && !noGit;
        show(emptyBox, noGit || none);
        show(map, !noGit && !none);
        if (noGit) {
            HBox actions = new HBox(10, KuboCard.small(t("add git"), () -> hands.software(this::showOverlay,
                    this::hideOverlay)));
            emptyBox.getChildren().add(KuboCard.block(KuboCard.GREY, headline(Glyph.Kind.BRANCH, KuboCard.GREY,
                    t("no git")), actions));
        } else if (none) {
            HBox actions = new HBox(10, KuboCard.small(t("clone from github"), () -> clone(null, null, null)),
                    KuboCard.smallQuiet(t("open a folder"), this::askPath));
            emptyBox.getChildren().add(KuboCard.block(KuboCard.CYAN, headline(Glyph.Kind.BRANCH, KuboCard.CYAN,
                    t("no repository found")), actions));
        }
    }

    // One repository

    private void read(String path, String owner) {
        if (git == null || closed) {
            return;
        }
        pickedPath = path;
        if (repo == null || !repo.path().equals(path)) {
            repo = null;
            notRepository = null;
            diffFile = null;
            diffText = null;
            openFolders.clear();
            leftOut.clear();
            message.clear();
            actionNote = "";
            refused = false;
            live.clear();
            panel = Panel.CHANGES;
            drawDetail();
            drawPanel();
        }
        drawBoard();
        begin(t("reading {0}", path));
        worker.execute(() -> {
            Git.Repository read;
            try {
                read = git.read(path, owner);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    Runnable again = () -> {
                        if (path.equals(pickedPath)) {
                            read(path, owner);
                        }
                    };
                    if (borrower != null) {
                        borrower.unread(t("the server does not answer"), again);
                        return;
                    }
                    notice(failed.getMessage(), true);
                    com.kubo.ui.Missed.in(statusMode, again);
                });
                return;
            }
            Platform.runLater(() -> {
                end();
                if (!closed && path.equals(pickedPath)) {
                    showRepository(read);
                }
            });
        });
    }

    private void showRepository(Git.Repository read) {
        now = Instant.now();
        boolean isRepository = read.problem().isEmpty() || !read.branch().isEmpty() || !read.head().isEmpty();
        if (!isRepository) {
            repo = null;
            notRepository = read.path();
            notRepositoryWhy = read.problem();
        } else {
            repo = read;
            notRepository = null;
            replaceSummary(read);
            readFiles(read);
        }
        if (repo != null && !repo.github().equals(activityFor)) {
            activity = null;
            activityProblem = null;
        }
        if (borrower != null && repo == null && notRepositoryWhy.contains("dubious ownership")) {
            borrower.unread(GitWords.explain(notRepositoryWhy, ""), null);
        } else if (borrower != null) {
            borrower.read(repo);
        }
        graphTab.setDisable(repo == null);
        if (mode == Mode.GRAPH) {
            if (repo == null) {
                setMode(Mode.SERVER);
            } else {
                graphScreen.show(repo);
            }
        }
        drawDetail();
        drawPanel();
        drawTally();
        if (repo != null && repo.path().equals(toDoTo)) {
            Runnable act = toDo;
            toDo = null;
            toDoTo = null;
            act.run();
        }
    }

    /** The row of the list made to say what the full reading said. */
    private void replaceSummary(Git.Repository read) {
        Git.Summary updated = summaryOf(read);
        for (int i = 0; i < found.size(); i++) {
            if (found.get(i).path().equals(read.path())) {
                Git.Summary before = found.get(i);
                if (!before.equals(updated)) {
                    Git.Summary kept = new Git.Summary(updated.path(), updated.owner(), updated.branch(),
                            updated.upstream(), updated.ahead(), updated.behind(), updated.changes(),
                            updated.conflicts(), updated.origin(), updated.github(), updated.last(),
                            updated.lastSubject(), updated.fetched());
                    found.set(i, kept);
                    drawBoard();
                }
                return;
            }
        }
        found.add(updated);
        drawBoard();
        drawEmpty();
    }

    static Git.Summary summaryOf(Git.Repository read) {
        Git.Commit last = read.history().isEmpty() ? null : read.history().get(0);
        return new Git.Summary(read.path(), read.owner(), read.branch(), read.upstream(), read.ahead(),
                read.behind(), read.changes().size(), (int) read.conflicts(), read.origin(), read.github(),
                last == null ? null : last.when(), last == null ? "" : last.subject(), read.fetched());
    }

    private void drawDetail() {
        detail.getChildren().clear();
        if (mode == Mode.ACCOUNT) {
            drawMineDetail();
            return;
        }
        if (notRepository != null) {
            repoTile.setTag("");
            HBox head = Parts.head(KuboCard.GREY, folderName(notRepository), t("not a git repository"));
            head.setPadding(Insets.EMPTY);
            boolean refused = notRepositoryWhy.contains("dubious ownership");
            Label said = muted(refused ? t("belongs to another account") : notRepository);
            if (refused) {
                Worn.style(said, "-fx-text-fill: " + KuboCard.hex(KuboCard.AMBER) + ";");
            }
            FlowPane actions = actions(action(t("clone a repository here"), "apps-lit", () -> cloneInto(notRepository)),
                    action(t("files"), null, () -> hands.openFiles(notRepository, true)));
            detail.getChildren().addAll(head, said, actions);
            return;
        }
        if (repo == null) {
            repoTile.setTag("");
            return;
        }
        Git.Summary summary = summaryOf(repo);
        Color colour = colour(summary.state());
        repoTile.setTag(repo.github().isEmpty() ? "" : "github");
        boolean both = repo.ahead() > 0 && repo.behind() > 0 && repo.conflicts() == 0;
        HBox head = both ? Parts.head(KuboCard.RED, summary.name(), t("both sides moved")) : Parts.head(colour, summary.name(),
                t(summary.state().word()));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);

        // Where it is, whose it is, and how it reaches GitHub.
        boolean other = !repo.owner().isEmpty() && git != null && !repo.owner().equals(git.me());
        List<String> where = new ArrayList<>();
        where.add(repo.path());
        if (other) {
            where.add(t("belongs to {0}", repo.owner()));
        }
        where.add(t("signs in by {0}", signsIn()));
        Label line = muted(String.join("  ·  ", where));
        line.setWrapText(false);
        line.setMinWidth(0);
        line.setTextOverrun(javafx.scene.control.OverrunStyle.LEADING_ELLIPSIS);
        if (other && git != null && !git.elevated()) {
            Worn.style(line, "-fx-text-fill: " + KuboCard.hex(KuboCard.AMBER) + ";");
        }
        Button files = action(t("files"), "apps-inline", () -> hands.openFiles(repo.path(), true));
        show(files, borrower == null);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox whereRow = new HBox(10, line, gap, files);
        whereRow.setAlignment(Pos.CENTER_LEFT);
        line.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(line, Priority.SOMETIMES);
        detail.getChildren().add(whereRow);
        track.show(repo);
        detail.getChildren().add(track);
        if (!repo.github().isEmpty() || repo.stashes() > 0) {
            FlowPane known = new FlowPane(10, 4);
            known.setAlignment(Pos.CENTER_LEFT);
            if (!repo.github().isEmpty()) {
                known.getChildren().addAll(muted("github  " + repo.github()), action(t("open"), "apps-inline",
                        () -> hands.browse("https://github.com/" + repo.github())));
            }
            if (repo.stashes() > 0) {
                Label stashed = muted(repo.stashes() == 1 ? t("1 change set aside") : t("{0} changes set aside",
                        repo.stashes()));
                Worn.style(stashed, "-fx-text-fill: " + KuboCard.hex(KuboCard.AMBER) + ";");
                known.getChildren().add(stashed);
            }
            detail.getChildren().add(known);
        }
        drawFiles();

        Button graph = action(t("graph"), null, this::seeGraph);
        Button fetch = action(t("ask github"), null, this::fetch);
        Button pull = both ? action(t("join both sides"), "apps-lit", this::join) : action(repo.behind() == 1 ? t("pull 1 commit") : repo.behind() > 1
                ? t("pull {0} commits", repo.behind()) : t("pull"), repo.behind() > 0 ? "apps-lit" : null, this::pull);
        pull.setDisable(repo.upstream().isEmpty() || repo.upstreamGone());
        FlowPane actions = actions(graph, fetch, pull);
        if (repo.unsent()) {
            actions.getChildren().add(action(repo.ahead() == 0 ? t("push the branch") : repo.ahead() == 1 ? t("push 1 commit")
                    : t("push {0} commits", repo.ahead()), repo.behind() == 0 ? "apps-lit" : null, this::push));
            actions.getChildren().get(3).setDisable(both);
        }
        if (!repo.changes().isEmpty()) {
            actions.getChildren().add(action(t("set the changes aside"), "apps-warn", this::stash));
        } else if (repo.stashes() > 0) {
            actions.getChildren().add(action(t("take them back"), null, this::unstash));
        }
        boolean https = repo.origin().startsWith("https://");
        if (!repo.github().isEmpty() && account != null && (refused || !account.in())) {
            if (!account.in()) {
                actions.getChildren().add(action(t("sign in to github"), refused ? "apps-lit" : null, () -> signIn(repo.owner())));
            } else if (!https || !account.git()) {
                actions.getChildren().add(action(t("go through @{0}", account.login()), "apps-lit", this::useAccount));
            }
        }
        if (!repo.github().isEmpty() && !repo.kubosKey() && https && (account == null || !account.in())) {
            actions.getChildren().add(action(t("deploy key"), null, this::giveKey));
        }
        actions.getChildren().forEach(node -> node.setDisable(node.isDisable() || acting));
        detail.getChildren().add(actions);

        if (!actionNote.isEmpty()) {
            Label note = KuboCard.line(actionNote);
            Worn.style(note, "-fx-text-fill: " + KuboCard.hex(actionNoteBad ? KuboCard.RED : KuboCard.GREEN) + ";");
            detail.getChildren().add(note);
        }
        if (acting || !live.isEmpty()) {
            VBox lines = new VBox(2);
            if (acting) {
                lines.getChildren().add(KuboCard.line(actingWords));
            }
            live.forEach(said -> lines.getChildren().add(KuboCard.mono(said)));
            detail.getChildren().add(KuboCard.block(acting ? KuboCard.CYAN : KuboCard.GREY,
                    lines.getChildren().toArray(Node[]::new)));
        }
        if (offerFollowUp && followUp != null && followUp.path().equals(repo.path())) {
            Button again = action(followUp.words(), "apps-lit", () -> {
                offerFollowUp = false;
                followUp.run().run();
                notice(t("{0}: asked", followUp.words()), false);
                drawDetail();
            });
            detail.getChildren().add(again);
        }
    }

    /** The files that are about git and GitHub themselves, each one a click from its page. */
    private void drawFiles() {
        if (files == null || !filesOf.equals(repo.path())) {
            return;
        }
        String root = repo.path().replaceFirst("/$", "") + "/";
        FlowPane its = new FlowPane(12, 4);
        its.setAlignment(Pos.CENTER_LEFT);
        its.getChildren().add(muted(t("set by")));
        for (String one : files.others()) {
            its.getChildren().add(action(one.equals(".git/config") ? t("git settings") : one.substring(one.lastIndexOf('/') + 1), "apps-inline",
                    () -> hands.edit(root + one, this::readAgain)));
        }
        List<String> flows = files.workflows();
        int shown = flows.size() <= FLOWS ? flows.size() : FLOWS - 1;
        flows.stream().limit(shown).forEach(one -> its.getChildren().add(action(one.substring(one.lastIndexOf('/') + 1), "apps-inline",
                () -> hands.edit(root + one, this::readAgain))));
        if (shown < flows.size()) {
            its.getChildren().add(action("+" + (flows.size() - shown), "apps-inline", () -> hands.openFiles(root + RepoFiles.WORKFLOWS, true)));
        }
        if (files.open()) {
            if (!files.has(".gitignore")) {
                its.getChildren().add(action("+ .gitignore", "apps-inline", () -> hands.edit(root + ".gitignore", this::readAgain)));
            }
            if (!repo.github().isEmpty()) {
                its.getChildren().add(action("+ " + t("workflow"), "apps-inline", () -> write(files.next())));
                if (!files.has("dependabot.yml") && !files.has("dependabot.yaml")) {
                    its.getChildren().add(action("+ dependabot", "apps-inline", () -> write(".github/dependabot.yml")));
                }
            }
        }
        detail.getChildren().add(its);
    }

    private void readFiles(Git.Repository read) {
        if (git == null) {
            return;
        }
        worker.execute(() -> {
            RepoFiles now;
            try {
                now = git.files(read.path(), read.owner());
            } catch (RuntimeException failed) {
                return;
            }
            Platform.runLater(() -> {
                boolean same = now.equals(files) && filesOf.equals(read.path());
                files = now;
                filesOf = read.path();
                if (!same && !closed && repo != null && repo.path().equals(read.path()) && mode != Mode.ACCOUNT) {
                    drawDetail();
                }
            });
        });
    }

    /** One more file for GitHub: its folder is made when there is none, the file only once it is saved. */
    private void write(String file) {
        Git.Repository in = repo;
        begin(t("reading {0}", file));
        worker.execute(() -> {
            CommandEntry entry = null;
            String trouble = "";
            try {
                entry = git.roomFor(in.path(), in.owner(), file);
            } catch (RuntimeException failed) {
                trouble = String.valueOf(failed.getMessage());
            }
            String why = entry != null && !entry.success() ? GitService.firstLine(entry) : trouble;
            Platform.runLater(() -> {
                end();
                if (!why.isEmpty()) {
                    notice(why, true);
                } else {
                    hands.edit(in.path().replaceFirst("/$", "") + "/" + file, this::readAgain);
                }
            });
        });
    }

    private static FlowPane actions(Node... buttons) {
        FlowPane row = new FlowPane(14, 8, buttons);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 0, 0, 0));
        return row;
    }

    private static String folderName(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 || slash == path.length() - 1 ? path : path.substring(slash + 1);
    }

    private String signsIn() {
        if (repo.kubosKey()) {
            return t("a deploy key");
        }
        if (!repo.key().isEmpty()) {
            return t("its own ssh command");
        }
        if (repo.origin().startsWith("https://")) {
            return "https";
        }
        if (repo.origin().startsWith("git@") || repo.origin().startsWith("ssh://")) {
            return "ssh";
        }
        return t("nothing");
    }

    // The repositories of the account on this computer

    private void loadAccount(int number) {
        if (hub == null || closed || accountLoading || number < 1) {
            return;
        }
        accountLoading = true;
        accountProblem = null;
        drawAccount();
        begin(t("asking github"));
        hubWorker.execute(() -> {
            GitHubService.Page read;
            try {
                read = hub.account(number);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    accountLoading = false;
                    accountProblem = failed.getMessage() == null ? t("github did not answer") : failed.getMessage();
                    drawAccount();
                    drawDetail();
                });
                return;
            }
            Platform.runLater(() -> {
                end();
                accountLoading = false;
                showAccount(read);
            });
        });
    }

    private void showAccount(GitHubService.Page read) {
        page = read;
        now = Instant.now();
        mine.setAll(read.repositories());
        mineSearch.clear();
        applyMineFilter();
        if (!mineShown.isEmpty()) {
            pickMine(mineShown.get(0));
        }
        drawAccount();
        drawTally();
    }

    private void drawAccount() {
        accountTrouble.getChildren().clear();
        boolean trouble = accountProblem != null;
        show(accountTrouble, trouble || accountLoading);
        show(mineBoard, !trouble);
        show(mineSearch, !trouble && page != null);
        if (accountLoading) {
            accountTrouble.getChildren().add(Pulse.waiting(t("asking github")));
        }
        if (trouble) {
            boolean missing = accountProblem.contains("not installed");
            HBox actions = new HBox(10);
            if (missing) {
                actions.getChildren().add(KuboCard.small(t("get gh"), () -> hands.browse("https://cli.github.com")));
            }
            actions.getChildren().add(KuboCard.smallQuiet(t("try again"), () -> loadAccount(page == null ? 1
                    : page.number())));
            accountTrouble.getChildren().add(KuboCard.block(KuboCard.VIOLET,
                    headline(Glyph.Kind.LOCK, KuboCard.VIOLET, missing ? t("gh is not on this computer")
                            : t("github did not answer")),
                    missing ? KuboCard.mono("gh auth login") : KuboCard.line(lower(accountProblem)),
                    actions));
        }
        if (page == null) {
            accountWho.setText(trouble ? t("my github") : "…");
            pageLabel.setText("");
        } else {
            accountWho.setText("@" + page.account().login() + (page.account().name().isBlank() ? ""
                    : "  ·  " + page.account().name().toLowerCase(Locale.ROOT)));
            pageLabel.setText(t("page {0}", page.number()));
        }
        previous.setDisable(page == null || page.number() <= 1 || accountLoading);
        next.setDisable(page == null || !page.hasNext() || accountLoading);
    }

    private void applyMineFilter() {
        String text = mineSearch.getText() == null ? "" : mineSearch.getText().strip().toLowerCase(Locale.ROOT);
        mineShown.setPredicate(one -> text.isEmpty() || (one.name() + " " + one.description() + " " + one.language())
                .toLowerCase(Locale.ROOT).contains(text));
        drawMine();
    }

    private void drawMine() {
        mineBoard.show(List.copyOf(mineShown), found, pickedMine == null ? "" : pickedMine.name(), searched);
    }

    private void pickMine(GitHubService.Repository chosen) {
        pickedMine = chosen;
        activity = null;
        activityProblem = null;
        drawMine();
        drawDetail();
        drawPanel();
    }

    private void drawMineDetail() {
        GitHubService.Repository one = pickedMine;
        if (one == null) {
            repoTile.setTag("");
            return;
        }
        repoTile.setTag(one.privateRepository() ? t("private") : t("public"));
        HBox head = Parts.head(one.privateRepository() ? KuboCard.VIOLET : KuboCard.CYAN, one.name(),
                one.archived() ? t("archived") : one.privateRepository() ? t("private") : t("public"));
        head.setPadding(Insets.EMPTY);
        detail.getChildren().add(head);
        List<String> under = new ArrayList<>();
        if (!one.description().isBlank()) {
            under.add(one.description());
        }
        if (!one.language().isBlank()) {
            under.add(one.language().toLowerCase(Locale.ROOT));
        }
        under.add(t("pushed {0}", Git.age(one.pushed(), now)));
        if (!one.branch().isBlank()) {
            under.add(one.branch());
        }
        detail.getChildren().add(muted(String.join("  ·  ", under)));
        List<Git.Summary> here = found.stream().filter(summary -> summary.github().equalsIgnoreCase(one.name()))
                .toList();
        if (here.isEmpty()) {
            detail.getChildren().add(muted(searched ? t("not on the server") : t("the server is being searched")));
        } else {
            for (Git.Summary summary : here) {
                Label at = muted(summary.path() + "  ·  " + t(summary.state().word()));
                Worn.style(at, "-fx-text-fill: " + KuboCard.hex(colour(summary.state())) + ";");
                HBox row = new HBox(10, Glyph.of(Glyph.Kind.SERVER, 13, KuboCard.terminal(KuboCard.GREEN)), at,
                        action(t("open"), "apps-inline", () -> open(summary.path())));
                row.setAlignment(Pos.CENTER_LEFT);
                detail.getChildren().add(row);
            }
        }
        detail.getChildren().add(actions(action(here.isEmpty() ? t("clone") : t("clone again"), here.isEmpty()
                        ? "apps-lit" : null, () -> clone(one.name(), one.privateRepository(), null)),
                action(t("open on github"), null, () -> hands.browse("https://github.com/" + one.name()))));
    }

    // The panel under the repository

    private void drawPanel() {
        boolean server = mode == Mode.SERVER;
        show(changesTab, server);
        show(historyTab, server);
        show(branchesTab, server);
        for (Button tab : new Button[]{changesTab, historyTab, branchesTab, githubTab}) {
            tab.getStyleClass().remove("tab-on");
        }
        (panel == Panel.CHANGES ? changesTab : panel == Panel.HISTORY ? historyTab
                : panel == Panel.BRANCHES ? branchesTab : githubTab).getStyleClass().add("tab-on");
        changesTab.setText(repo == null || repo.changes().isEmpty() ? t("changes") : t("changes") + " "
                + repo.changes().size());
        branchesTab.setText(repo == null ? t("branches") : t("branches") + " " + repo.branches().stream()
                .filter(branch -> !branch.remote()).count());
        historyTab.setText(repo == null || repo.incoming().isEmpty() ? t("history")
                : t("history") + " ↓" + repo.incoming().size());
        panelNote.setText("");
        panelBody.getChildren().clear();
        switch (panel) {
            case CHANGES -> drawChanges();
            case HISTORY -> drawHistory();
            case BRANCHES -> drawBranches();
            case GITHUB -> drawGitHub();
        }
        drawCommit();
    }

    /**
     * What changed here, folder by folder: each folder with how much of each kind it holds, opened on a click. A few
     * changes are shown whole; a hundred are not a list anyone reads.
     */
    private void drawChanges() {
        if (repo == null) {
            return;
        }
        if (repo.changes().isEmpty()) {
            panelBody.getChildren().add(headline(Glyph.Kind.CHECK, KuboCard.GREEN, t("nothing changed here")));
            return;
        }
        java.util.Map<String, List<Git.Change>> byFolder = new java.util.LinkedHashMap<>();
        for (Git.Change change : repo.changes()) {
            byFolder.computeIfAbsent(parentOf(change.file()), key -> new ArrayList<>()).add(change);
        }
        List<java.util.Map.Entry<String, List<Git.Change>>> folders = new ArrayList<>(byFolder.entrySet());
        folders.sort((a, b) -> b.getValue().size() != a.getValue().size()
                ? Integer.compare(b.getValue().size(), a.getValue().size()) : a.getKey().compareTo(b.getKey()));
        // How many of each kind, in the colours of the bars under it.
        java.util.Map<Git.Kind, Long> kinds = new java.util.EnumMap<>(Git.Kind.class);
        repo.changes().forEach(change -> kinds.merge(change.kind(), 1L, Long::sum));
        FlowPane summary = new FlowPane(16, 4);
        summary.setPadding(new Insets(0, 0, 6, 2));
        kinds.forEach((kind, count) -> {
            Label said = new Label(kindCount(kind, count));
            said.getStyleClass().add("redis-row-ttl");
            Worn.style(said, "-fx-text-fill: " + KuboCard.hex(colour(kind)) + ";");
            summary.getChildren().add(said);
        });
        panelBody.getChildren().add(summary);
        boolean few = repo.changes().size() <= 12 || folders.size() == 1;
        for (java.util.Map.Entry<String, List<Git.Change>> folder : folders) {
            boolean open = few || openFolders.contains(folder.getKey())
                    || folder.getValue().stream().anyMatch(change -> change.file().equals(diffFile));
            if (!few) {
                panelBody.getChildren().add(folderRow(folder.getKey(), folder.getValue(), open));
            }
            if (open) {
                for (Git.Change change : folder.getValue()) {
                    panelBody.getChildren().add(changeRow(change, !few));
                    if (change.file().equals(diffFile)) {
                        panelBody.getChildren().add(diffBox(change));
                    }
                }
            }
        }
    }

    private static String kindCount(Git.Kind kind, long count) {
        return switch (kind) {
            case MODIFIED -> count == 1 ? t("1 modified") : t("{0} modified", count);
            case ADDED -> count == 1 ? t("1 added") : t("{0} added", count);
            case DELETED -> count == 1 ? t("1 deleted") : t("{0} removed", count);
            case RENAMED -> count == 1 ? t("1 renamed") : t("{0} renamed", count);
            case UNTRACKED -> count == 1 ? t("1 not in git") : t("{0} not in git", count);
            case CONFLICT -> t("{0} in conflict", count);
        };
    }

    private static String parentOf(String file) {
        int slash = file.lastIndexOf('/');
        return slash <= 0 ? "." : file.substring(0, slash);
    }

    /** A folder of changes: its name, a thin bar of what kinds it holds, and how many. */
    private Node folderRow(String folder, List<Git.Change> changes, boolean open) {
        java.util.Map<Git.Kind, Long> kinds = new java.util.EnumMap<>(Git.Kind.class);
        changes.forEach(change -> kinds.merge(change.kind(), 1L, Long::sum));
        Canvas bar = Worn.still(new Canvas(96, 6), gc -> {
            gc.setFill(Color.web("#1c1c24"));
            gc.fillRect(0, 2, 96, 2);
            double x = 0;
            for (java.util.Map.Entry<Git.Kind, Long> kind : kinds.entrySet()) {
                double wide = Math.max(2, 96.0 * kind.getValue() / changes.size());
                gc.setFill(colour(kind.getKey()));
                gc.fillRect(x, 2, wide - 1, 2);
                x += wide;
            }
        });
        Label name = new Label((open ? "▾  " : "▸  ") + (folder.equals(".") ? t("at the root") : folder + "/"));
        name.getStyleClass().add("fetch-value");
        name.setMinWidth(0);
        name.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(name, Priority.ALWAYS);
        Label count = new Label(String.valueOf(changes.size()));
        count.getStyleClass().add("redis-row-ttl");
        count.setMinWidth(34);
        count.setAlignment(Pos.CENTER_RIGHT);
        long in = changes.stream().filter(change -> !leftOut.contains(change.file())).count();
        HBox row = new HBox(10, tick(in == changes.size(), in > 0, () -> {
            changes.forEach(change -> {
                if (in == changes.size()) {
                    leftOut.add(change.file());
                } else {
                    leftOut.remove(change.file());
                }
            });
            drawPanel();
        }), Glyph.of(Glyph.Kind.FOLDER, 13, KuboCard.terminal(KuboCard.AMBER)), name, bar, count);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(5, 8, 5, 8));
        row.getStyleClass().add("kmenu-item");
        row.setCursor(Cursor.HAND);
        row.setOnMouseClicked(event -> {
            if (!openFolders.remove(folder)) {
                openFolders.add(folder);
            }
            drawPanel();
        });
        return row;
    }

    private Node changeRow(Git.Change change, boolean inFolder) {
        Color colour = colour(change.kind());
        Label letter = new Label(letter(change.kind()));
        letter.getStyleClass().add("ktile-title");
        Worn.style(letter, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        letter.setMinWidth(16);
        String shown = inFolder ? change.file().substring(change.file().lastIndexOf('/') + 1) : change.file();
        Label file = new Label(shown);
        file.getStyleClass().add("fetch-value");
        file.setMinWidth(0);
        file.setTextOverrun(javafx.scene.control.OverrunStyle.LEADING_ELLIPSIS);
        HBox.setHgrow(file, Priority.ALWAYS);
        file.setMaxWidth(Double.MAX_VALUE);
        Label word = new Label(t(change.kind().word()) + (change.staged() ? "  ·  " + t("staged") : ""));
        word.getStyleClass().add("redis-row-ttl");
        word.setMinWidth(Region.USE_PREF_SIZE);
        boolean in = !leftOut.contains(change.file());
        HBox row = new HBox(10, tick(in, in, () -> {
            if (in) {
                leftOut.add(change.file());
            } else {
                leftOut.remove(change.file());
            }
            drawPanel();
        }), letter, file, word);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 8, 4, inFolder ? 30 : 8));
        row.getStyleClass().add("kmenu-item");
        if (change.file().equals(diffFile)) {
            Worn.style(row, "-fx-background-color: " + KuboCard.rgba(colour, 0.10) + ";");
        }
        row.setCursor(Cursor.HAND);
        row.setOnMouseClicked(event -> {
            if (change.file().equals(diffFile)) {
                diffFile = null;
                drawPanel();
            } else {
                loadDiff(change);
            }
        });
        return row;
    }

    /** Whether it goes in the next commit: a small square, half full when only some of a folder does. */
    private static Node tick(boolean all, boolean some, Runnable act) {
        Canvas box = Worn.still(new Canvas(13, 13), gc -> {
            gc.fine();
            Color colour = some ? com.kubo.ui.MapSigns.GREEN : com.kubo.ui.FineSigns.DEAD;
            com.kubo.ui.FineSigns.box(gc, 0, 0, 13, 13, colour, 0.1, colour, 1.2);
            if (some) {
                gc.setFill(colour);
                gc.fillRect(4, all ? 4 : 6, 5, all ? 5 : 1.5);
            }
        });
        StackPane around = new StackPane(box);
        around.setPadding(new Insets(3));
        around.setCursor(Cursor.HAND);
        around.setPickOnBounds(true);
        around.setOnMouseClicked(event -> {
            event.consume();
            act.run();
        });
        return around;
    }

    private void loadDiff(Git.Change change) {
        if (repo == null) {
            return;
        }
        diffFile = change.file();
        diffText = null;
        if (change.kind() == Git.Kind.UNTRACKED) {
            drawPanel();
            return;
        }
        diffLoading = true;
        drawPanel();
        String path = repo.path();
        String owner = repo.owner();
        worker.execute(() -> {
            String text;
            try {
                text = git.diff(path, owner, change.file());
            } catch (RuntimeException failed) {
                text = "fatal: " + failed.getMessage();
            }
            String read = text;
            Platform.runLater(() -> {
                diffLoading = false;
                if (change.file().equals(diffFile)) {
                    diffText = read;
                    drawPanel();
                }
            });
        });
    }

    /** What changed in a file, in place under its row: the lines taken out in red, the lines put in in green. */
    private Node diffBox(Git.Change change) {
        VBox box = new VBox(1);
        box.setPadding(new Insets(8, 10, 8, 10));
        Worn.style(box, "-fx-background-color: #08080d; -fx-border-color: #262633; -fx-border-width: 1;");
        if (change.kind() == Git.Kind.UNTRACKED) {
            box.getChildren().addAll(muted(t("not in git")), KuboCard.smallQuiet(t("open"), () ->
                    hands.openFiles(repo.path() + "/" + change.file(), false)));
            return box;
        }
        if (diffLoading || diffText == null) {
            box.getChildren().add(Pulse.waiting(t("reading")));
            return box;
        }
        box.getChildren().add(diffLines(diffText));
        return box;
    }

    /** A diff as Kubo shows one: the lines taken out in red, the lines put in in green, the headers left out. */
    public static VBox diffLines(String text) {
        VBox box = new VBox(1);
        String[] lines = text == null ? new String[0] : text.split("\\R");
        int shown = 0;
        for (String line : lines) {
            if (line.startsWith("diff --git") || line.startsWith("index ") || line.startsWith("--- ")
                    || line.startsWith("+++ ")) {
                continue;
            }
            if (++shown > 400) {
                box.getChildren().add(muted(t("the first 400 lines")));
                break;
            }
            Label label = new Label(line.isEmpty() ? " " : line);
            label.getStyleClass().addAll("mono", "diff-line");
            label.setMinWidth(0);
            Worn.style(label, "-fx-text-fill: " + (line.startsWith("+") ? "#35e0a1" : line.startsWith("-") ? "#ff5a6e"
                    : line.startsWith("@@") ? "#35e8ff" : line.startsWith("fatal:") ? "#ffb347" : "#8a8ca0") + ";");
            box.getChildren().add(label);
        }
        if (shown == 0) {
            box.getChildren().add(muted(lines.length > 0 && lines[0].startsWith("Binary") ? t("binary")
                    : t("mode changed")));
        }
        return box;
    }

    /** The commits as a line: what a pull would bring at the top, then where the server is, then before. */
    private void drawHistory() {
        if (repo == null) {
            return;
        }
        HBox open = new HBox(10, KuboCard.small(t("graph"), this::seeGraph));
        open.setAlignment(Pos.CENTER_LEFT);
        open.setPadding(new Insets(0, 0, 6, 0));
        panelBody.getChildren().add(open);
        Set<String> notPushed = new HashSet<>();
        repo.outgoing().forEach(commit -> notPushed.add(commit.hash()));
        if (!repo.incoming().isEmpty()) {
            panelNote.setText("↓ " + repo.incoming().size());
            for (Git.Commit commit : repo.incoming()) {
                panelBody.getChildren().add(commitRow(commit, KuboCard.CYAN, t("to pull"), true, false));
            }
        }
        boolean first = true;
        for (Git.Commit commit : repo.history()) {
            boolean ahead = notPushed.contains(commit.hash());
            Color colour = first ? KuboCard.GREEN : ahead ? KuboCard.VIOLET : FAINT;
            String tag = first ? t("here") : ahead ? t("not pushed") : "";
            panelBody.getChildren().add(commitRow(commit, colour, first && ahead ? t("here, not pushed") : tag, false,
                    commit == repo.history().get(repo.history().size() - 1)));
            first = false;
        }
        if (repo.history().isEmpty()) {
            panelBody.getChildren().add(muted(t("no commit yet")));
        }
    }

    private Node commitRow(Git.Commit commit, Color colour, String tag, boolean hollow, boolean last) {
        Region line = new Region();
        line.setMinWidth(2);
        line.setMaxWidth(2);
        Worn.style(line, "-fx-background-color: " + KuboCard.rgba(colour, hollow ? 0.35 : 0.25) + ";");
        line.setMaxHeight(last ? 18 : Double.MAX_VALUE);
        Canvas dot = Worn.still(new Canvas(12, 12), brush -> {
            brush.fine();
            brush.setFill(hollow ? Color.web("#06060b") : colour);
            brush.fillOval(1.5, 1.5, 9, 9);
            brush.setStroke(colour);
            brush.setLineWidth(1.6);
            brush.strokeOval(1.5, 1.5, 9, 9);
        });
        StackPane rail = new StackPane(line, dot);
        rail.setMinWidth(16);
        rail.setMaxWidth(16);
        StackPane.setAlignment(line, last ? Pos.TOP_CENTER : Pos.CENTER);
        StackPane.setAlignment(dot, Pos.TOP_CENTER);
        StackPane.setMargin(dot, new Insets(5.2, 0, 0, 0));
        Label hash = new Label(commit.hash());
        hash.getStyleClass().add("mono");
        Worn.style(hash, "-fx-text-fill: " + KuboCard.hex(colour == FAINT ? KuboCard.GREY : colour) + ";");
        hash.setMinWidth(66);
        Label subject = new Label(commit.subject());
        subject.getStyleClass().add("fetch-value");
        subject.setMinWidth(0);
        Label meta = new Label(commit.author().toLowerCase(Locale.ROOT) + "  ·  " + Git.age(commit.when(), now));
        meta.getStyleClass().add("redis-row-ttl");
        VBox words = new VBox(1, subject, meta);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = new HBox(10, rail, hash, words);
        if (repo != null && mode == Mode.SERVER && repo.ahead() > 0 && !repo.history().isEmpty() && commit == repo.history().get(0)
                && repo.history().size() > 1) {
            Button take = action(com.kubo.i18n.Words.context("commit", "take it back"), null, this::uncommit);
            take.setDisable(acting);
            row.getChildren().add(take);
        }
        if (!tag.isEmpty()) {
            Label pill = KuboCard.pill(tag, colour);
            HBox.setMargin(pill, new Insets(3, 0, 0, 0));
            row.getChildren().add(pill);
        }
        row.setAlignment(Pos.TOP_LEFT);
        row.setMinHeight(40);
        return row;
    }

    private void drawBranches() {
        if (repo == null) {
            return;
        }
        Set<String> locals = new HashSet<>();
        List<Git.Branch> ordered = new ArrayList<>();
        for (Git.Branch branch : repo.branches()) {
            if (!branch.remote()) {
                locals.add(branch.name());
                ordered.add(branch);
            }
        }
        for (Git.Branch branch : repo.branches()) {
            if (branch.remote() && !locals.contains(branch.local())) {
                ordered.add(branch);
            }
        }
        panelNote.setText(t("{0} here", locals.size()) + "  ·  " + t("{0} on github", ordered.size() - locals.size()));
        TextField fresh = new TextField();
        fresh.getStyleClass().add("kfind");
        fresh.setPromptText(t("new branch, from {0}", repo.branch().isEmpty() ? repo.head() : repo.branch()));
        HBox.setHgrow(fresh, Priority.ALWAYS);
        Button make = KuboCard.small(t("create"), () -> newBranch(fresh.getText().strip()));
        make.setDisable(true);
        fresh.textProperty().addListener((observable, before, text) -> make.setDisable(acting
                || !com.kubo.github.GitCommands.validBranch(text.strip()) || locals.contains(text.strip())));
        fresh.setOnAction(event -> make.fire());
        HBox line = new HBox(10, fresh, make);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setPadding(new Insets(0, 0, 6, 0));
        panelBody.getChildren().add(line);
        for (Git.Branch branch : ordered) {
            panelBody.getChildren().add(branchRow(branch));
        }
        if (ordered.isEmpty()) {
            panelBody.getChildren().add(muted(t("no branch yet")));
        }
    }

    private Node branchRow(Git.Branch branch) {
        boolean current = !branch.remote() && branch.name().equals(repo.branch());
        Color colour = current ? KuboCard.GREEN : branch.remote() ? KuboCard.GREY : KuboCard.CYAN;
        Label name = new Label(branch.name());
        name.getStyleClass().add(current ? "kaddress" : "fetch-value");
        name.setMinWidth(0);
        Label meta = new Label((branch.upstream().isEmpty() ? branch.remote() ? t("on github only") : t("follows nothing")
                : t("follows {0}", branch.upstream())) + "  ·  " + Git.age(branch.when(), now));
        meta.getStyleClass().add("redis-row-ttl");
        VBox words = new VBox(1, name, meta);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = new HBox(10, Glyph.of(Glyph.Kind.BRANCH, 14, KuboCard.terminal(colour)), words);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 4, 4, 4));
        if (current) {
            row.getChildren().add(KuboCard.pill(t("here"), KuboCard.GREEN));
        } else if (!repo.changes().isEmpty()) {
            row.getChildren().add(KuboCard.locked(t("switch"), t("set the changes aside first")));
        } else if (!com.kubo.github.GitCommands.validBranch(branch.local())) {
            row.getChildren().add(KuboCard.locked(t("switch"), t("unsafe name")));
        } else {
            Button switchTo = KuboCard.small(t("switch"), () -> switchTo(branch.local()));
            switchTo.setDisable(acting);
            row.getChildren().add(switchTo);
        }
        return row;
    }

    private String activityName() {
        if (mode == Mode.ACCOUNT) {
            return pickedMine == null ? "" : pickedMine.name();
        }
        return repo == null ? "" : repo.github();
    }

    private void drawGitHub() {
        String name = activityName();
        if (name.isEmpty()) {
            if (mode != Mode.ACCOUNT && repo != null) {
                panelBody.getChildren().add(muted(t("not on github")));
            }
            return;
        }
        HBox filters = new HBox(8, statsView, prsView, issuesView, runsView, releasesView);
        filters.setAlignment(Pos.CENTER_LEFT);
        panelBody.getChildren().add(filters);
        if (showingStats) {
            drawStats(name);
            return;
        }
        if (activity == null && activityProblem == null && !activityLoading
                || !name.equals(activityFor) || view != activityView) {
            loadActivity(name, view);
        }
        if (activityLoading) {
            panelBody.getChildren().add(Pulse.waiting(t("asking github")));
            return;
        }
        if (activityProblem != null) {
            boolean missing = activityProblem.contains("not installed");
            HBox actions = new HBox(10, KuboCard.smallQuiet(t("try again"), () -> loadActivity(name, view)));
            if (missing) {
                actions.getChildren().add(0, KuboCard.small(t("get gh"), () -> hands.browse("https://cli.github.com")));
            }
            panelBody.getChildren().add(KuboCard.block(KuboCard.AMBER, KuboCard.line(lower(activityProblem)),
                    actions));
            return;
        }
        if (activity == null) {
            return;
        }
        if (activity.items().isEmpty()) {
            panelBody.getChildren().add(headline(Glyph.Kind.CHECK, KuboCard.GREEN, switch (view) {
                case PULL_REQUESTS -> t("no open pull request");
                case ISSUES -> t("no open issue");
                case ACTIONS -> t("no workflow run");
                case RELEASES -> t("no release");
            }));
            return;
        }
        for (GitHubService.Item item : activity.items()) {
            panelBody.getChildren().add(itemRow(item));
        }
    }

    private void drawStats(String name) {
        if (!name.equals(statsFor) || stats == null && statsProblem == null && !statsLoading) {
            loadStats(name);
        }
        if (statsLoading) {
            panelBody.getChildren().add(Pulse.waiting(t("asking github")));
            return;
        }
        if (statsProblem != null) {
            boolean missing = statsProblem.contains("not installed");
            HBox actions = new HBox(10, KuboCard.smallQuiet(t("try again"), () -> loadStats(name)));
            if (missing) {
                actions.getChildren().add(0, KuboCard.small(t("get gh"), () -> hands.browse("https://cli.github.com")));
            }
            panelBody.getChildren().add(KuboCard.block(KuboCard.AMBER, KuboCard.line(lower(statsProblem)), actions));
            return;
        }
        if (stats != null) {
            panelBody.getChildren().add(new RepoStats(stats, now, hands::browse));
        }
    }

    private void loadStats(String name) {
        if (hub == null || closed) {
            return;
        }
        statsFor = name;
        stats = null;
        statsProblem = null;
        statsLoading = true;
        hubWorker.execute(() -> {
            GitHubService.Stats read = null;
            String trouble = null;
            try {
                read = hub.stats(name);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("github did not answer") : failed.getMessage();
            }
            GitHubService.Stats answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                if (!name.equals(statsFor)) {
                    return;
                }
                statsLoading = false;
                stats = answer;
                statsProblem = said;
                if (panel == Panel.GITHUB) {
                    drawPanel();
                }
            });
        });
    }

    private Node itemRow(GitHubService.Item item) {
        Color colour = itemColour(item.state());
        Label title = new Label((view == GitHubCommands.View.RELEASES ? "" : view == GitHubCommands.View.ACTIONS ? ""
                : "#" + item.number() + "  ") + item.title());
        title.getStyleClass().add("fetch-value");
        title.setMinWidth(0);
        List<String> parts = new ArrayList<>();
        if (view == GitHubCommands.View.RELEASES) {
            parts.add(item.number());
        }
        if (!item.who().isBlank()) {
            parts.add(item.who().toLowerCase(Locale.ROOT));
        }
        if (!item.branch().isBlank()) {
            parts.add(item.branch());
        }
        parts.add(Git.age(item.updated(), now));
        Label meta = new Label(String.join("  ·  ", parts));
        meta.getStyleClass().add("redis-row-ttl");
        VBox words = new VBox(1, title, meta);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        Label state = KuboCard.pill(t(item.state().toLowerCase(Locale.ROOT).replace('_', ' ')), colour);
        HBox row = new HBox(10, Glyph.of(icon(view), 14, KuboCard.terminal(colour)), words, state);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(5, 8, 5, 8));
        row.getStyleClass().add("kmenu-item");
        if (safeLink(item.url())) {
            row.setCursor(Cursor.HAND);
            com.kubo.ui.Tips.later(row, t("open on github"));
            row.setOnMouseClicked(event -> hands.browse(item.url()));
        }
        return row;
    }

    private void loadActivity(String name, GitHubCommands.View which) {
        if (hub == null || closed) {
            return;
        }
        activityFor = name;
        activityView = which;
        activity = null;
        activityProblem = null;
        activityLoading = true;
        hubWorker.execute(() -> {
            GitHubService.Listing read = null;
            String trouble = null;
            try {
                read = hub.list(name, which);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("github did not answer") : failed.getMessage();
            }
            GitHubService.Listing answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                if (!name.equals(activityFor) || which != activityView) {
                    return;
                }
                activityLoading = false;
                activity = answer;
                activityProblem = said;
                if (panel == Panel.GITHUB) {
                    drawPanel();
                }
            });
        });
    }

    // Acting on the repository picked

    private void fetch() {
        act(t("asking github"), watch -> git.fetch(repo.path(), repo.owner(), watch), t("github asked"), true);
    }

    private void pull() {
        act(repo.behind() == 1 ? t("pulling 1 commit") : t("pulling {0} commits", repo.behind()),
                watch -> git.pull(repo.path(), repo.owner(), watch), t("pulled"), true, true);
    }

    /** Each side has commits the other has not: a merge here, then there is only to push. */
    private void join() {
        boolean known = repo.author().known();
        act(t("joining both sides"), watch -> git.join(repo.path(), repo.owner(), known, watch), t("joined"), true, true);
    }

    private void push() {
        if (repo == null) {
            return;
        }
        String branch = repo.branch();
        act(repo.ahead() == 1 ? t("pushing 1 commit") : repo.ahead() > 1 ? t("pushing {0} commits", repo.ahead()) : t("pushing {0}", branch),
                watch -> git.push(repo.path(), repo.owner(), branch, watch), t("on github"), true);
    }

    // A commit

    private void prepareCommit() {
        for (TextField field : List.of(message, authorName, authorEmail)) {
            field.getStyleClass().add("kfind");
            field.setMinWidth(0);
            field.textProperty().addListener((observable, before, text) -> readyToCommit());
            field.setOnAction(event -> commit());
        }
        message.setPromptText(t("what changed, in a few words"));
        authorName.setPromptText(t("your name"));
        authorEmail.setPromptText(t("your address"));
        HBox.setHgrow(message, Priority.ALWAYS);
        HBox.setHgrow(authorName, Priority.ALWAYS);
        HBox.setHgrow(authorEmail, Priority.ALWAYS);
        commitButton = KuboCard.small(com.kubo.i18n.Words.context("git", "commit"), this::commit);
        commitButton.setMinWidth(Region.USE_PREF_SIZE);
    }

    private List<Git.Change> goingIn() {
        return repo == null ? List.of() : repo.changes().stream().filter(change -> !leftOut.contains(change.file())).toList();
    }

    /** What makes a commit of the changes that are ticked: its message, and who it is from when git does not know. */
    private void drawCommit() {
        boolean some = mode == Mode.SERVER && panel == Panel.CHANGES && repo != null && !repo.changes().isEmpty() && repo.conflicts() == 0;
        show(commitBox, some);
        if (!some) {
            return;
        }
        List<Node> rows = new ArrayList<>();
        if (!repo.author().known()) {
            if (authorName.getText().isEmpty() && account != null && account.in()) {
                authorName.setText(account.login());
            }
            rows.add(new HBox(10, authorName, authorEmail));
        }
        HBox line = new HBox(10, message, commitButton);
        line.setAlignment(Pos.CENTER_LEFT);
        rows.add(line);
        if (!commitBox.getChildren().equals(rows)) {
            commitBox.getChildren().setAll(rows);
        }
        readyToCommit();
    }

    private void readyToCommit() {
        int many = goingIn().size();
        commitButton.setText(many == 1 ? t("commit 1 file") : t("commit {0} files", many));
        commitButton.setDisable(acting || many == 0 || message.getText().isBlank() || repo == null || !repo.author().known()
                && (authorName.getText().isBlank() || !authorEmail.getText().strip().matches("[^\\s<>@]+@[^\\s<>@]+")));
    }

    private void commit() {
        if (repo == null || commitButton.isDisabled()) {
            return;
        }
        List<Git.Change> its = goingIn();
        List<Git.Change> which = its.size() == repo.changes().size() ? null : its;
        String said = message.getText().strip();
        boolean known = repo.author().known();
        String name = authorName.getText().strip();
        String email = authorEmail.getText().strip();
        act(its.size() == 1 ? t("committing 1 file") : t("committing {0} files", its.size()), watch -> {
            if (!known) {
                CommandEntry signed = git.author(repo.path(), repo.owner(), name, email);
                if (!signed.success()) {
                    return signed;
                }
            }
            CommandEntry entry = git.commit(repo.path(), repo.owner(), which, said);
            if (entry.success()) {
                Platform.runLater(() -> {
                    message.clear();
                    leftOut.clear();
                });
            }
            return entry;
        }, t("committed"), false);
    }

    private void uncommit() {
        act(t("taking the commit back"), watch -> git.uncommit(repo.path(), repo.owner()), t("taken back, its changes are still here"), false);
    }

    private void newBranch(String name) {
        act(t("making {0}", name), watch -> git.newBranch(repo.path(), repo.owner(), name), t("on {0}", name), false);
    }

    // The account of the server

    private void readAccount() {
        if (git == null || closed) {
            return;
        }
        hubWorker.execute(() -> {
            try {
                com.kubo.github.ServerGitHub.State read = git.signedIn(null);
                Platform.runLater(() -> showAccountOf(read));
            } catch (RuntimeException unknown) {
                // Not told: it stays unknown, and is asked again with the next reading.
            }
        });
    }

    private void showAccountOf(com.kubo.github.ServerGitHub.State read) {
        if (closed) {
            return;
        }
        account = read;
        map.account(read);
        waiting.account(read);
        drawDetail();
    }

    /** @param owner whose repository it is for: that account signs in when root is on, the one Kubo is in as otherwise */
    private void signIn(String owner) {
        if (account == null) {
            return;
        }
        String who = owner == null || owner.isEmpty() || git == null || !git.elevated() ? git == null ? "deploy" : git.me() : owner;
        boolean mine = git == null || who.equals(git.me());
        SignInCard card = new SignInCard(git, who, hostOf(target), mine ? account : new com.kubo.github.ServerGitHub.State(account.installed(),
                "", false, false), new SignInCard.Hands() {
            @Override
            public void browse(String url) {
                hands.browse(url);
            }

            @Override
            public void install() {
                hideOverlay();
                hands.software(GitHubScope.this::showOverlay, GitHubScope.this::hideOverlay);
            }

            @Override
            public void changed(com.kubo.github.ServerGitHub.State state) {
                refused = false;
                if (mine) {
                    page = null;
                    accountProblem = null;
                    showAccountOf(state);
                } else {
                    drawDetail();
                }
            }

            @Override
            public void close() {
                hideOverlay();
            }
        });
        showOverlay(card);
    }

    private void useAccount() {
        String name = repo.github();
        act(t("going through github's page"), watch -> git.useAccount(repo.path(), name, repo.owner()), t("goes through the account"), false);
    }

    private void stash() {
        act(t("setting the changes aside"), watch -> git.stash(repo.path(), repo.owner()), t("set aside"), false);
    }

    private void unstash() {
        act(t("taking the changes back"), watch -> git.unstash(repo.path(), repo.owner()), t("taken back"), false);
    }

    private void switchTo(String branch) {
        act(t("switching to {0}", branch), watch -> git.switchTo(repo.path(), repo.owner(), branch),
                t("on {0}", branch), false);
    }

    /**
     * Runs one action on the repository picked, shows what git prints while it runs, then reads the repository
     * again so every count on screen is the new one.
     */
    private void act(String doing, java.util.function.Function<Consumer<String>, CommandEntry> action, String done,
                     boolean watched) {
        act(doing, action, done, watched, false);
    }

    private void act(String doing, java.util.function.Function<Consumer<String>, CommandEntry> action, String done,
                     boolean watched, boolean pulling) {
        if (acting || repo == null || git == null) {
            return;
        }
        acting = true;
        actingWords = doing;
        actionNote = "";
        refused = false;
        offerFollowUp = false;
        live.clear();
        begin(doing);
        drawDetail();
        drawPanel();
        String path = repo.path();
        String owner = repo.owner();
        worker.execute(() -> {
            CommandEntry entry;
            try {
                entry = action.apply(watched ? line -> Platform.runLater(() -> liveLine(line)) : line -> { });
            } catch (RuntimeException failed) {
                Platform.runLater(() -> finish(path, owner, null, failed.getMessage(), done, false));
                return;
            }
            Platform.runLater(() -> finish(path, owner, entry, null, done, pulling));
        });
    }

    private void finish(String path, String owner, CommandEntry entry, String trouble, String done, boolean pulling) {
        end();
        acting = false;
        if (closed) {
            return;
        }
        if (entry != null && entry.success()) {
            actionNote = done;
            actionNoteBad = false;
            offerFollowUp = pulling && followUp != null && followUp.path().equals(path);
            notice(done, false);
        } else {
            String why = trouble != null ? trouble : GitService.firstLine(entry);
            actionNote = explain(why, owner);
            actionNoteBad = true;
            notice(actionNote, true);
        }
        if (borrower != null) {
            borrower.done(actionNote, actionNoteBad);
        }
        if (path.equals(pickedPath)) {
            read(path, owner);
        }
        drawDetail();
    }

    private void liveLine(String line) {
        if (line.startsWith("@@")) {
            return;
        }
        String text = line.strip();
        if (text.isEmpty()) {
            return;
        }
        String head = text.contains(":") ? text.substring(0, text.indexOf(':')) : text;
        if (!live.isEmpty() && live.peekLast().startsWith(head + ":")) {
            live.pollLast();
        }
        live.addLast(text.length() > 140 ? text.substring(0, 140) + "…" : text);
        while (live.size() > 5) {
            live.pollFirst();
        }
        drawDetail();
    }

    /** What git said, in words that say what to do about it. */
    private String explain(String why, String owner) {
        refused |= GitWords.unknown(why);
        return GitWords.explain(why, owner);
    }

    /**
     * Gives a repository cloned over https a deploy key: made on the server, given to github with gh on this
     * computer, and the repository pointed at github over ssh with it.
     */
    private void giveKey() {
        if (repo == null || acting) {
            return;
        }
        String name = repo.github();
        String path = repo.path();
        String owner = repo.owner();
        acting = true;
        actingWords = t("making a deploy key");
        actionNote = "";
        live.clear();
        begin(actingWords);
        drawDetail();
        worker.execute(() -> {
            String publicKey;
            try {
                publicKey = git.deployKey(name, owner);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> finish(path, owner, null, failed.getMessage(), "", false));
                return;
            }
            try {
                hub.addDeployKey(name, "kubo " + hostOf(target), publicKey);
            } catch (RuntimeException noGh) {
                Platform.runLater(() -> {
                    end();
                    acting = false;
                    drawDetail();
                    showKeyCard(name, path, owner, publicKey, noGh.getMessage());
                });
                return;
            }
            CommandEntry entry = git.useKey(path, name, owner);
            Platform.runLater(() -> finish(path, owner, entry, null, t("deploy key in use"), false));
        });
    }

    /** gh could not add the key: the key itself, to paste on github, and the step after. */
    private void showKeyCard(String name, String path, String owner, String publicKey, String why) {
        KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.VIOLET, t("a key for {0}", name), "",
                this::hideOverlay);
        card.setPrefWidth(580);
        Label said = KuboCard.line("gh: " + lower(why == null ? t("no answer") : why));
        Worn.style(said, "-fx-text-fill: " + KuboCard.hex(KuboCard.AMBER) + ";");
        Label key = KuboCard.mono(publicKey);
        key.setWrapText(true);
        card.add(said);
        card.add(KuboCard.block(KuboCard.VIOLET, key));
        HBox buttons = new HBox(10, KuboCard.small(t("copy"), () -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(publicKey);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            card.say(KuboCard.Tone.DONE, t("copied"));
        }), KuboCard.smallQuiet(t("deploy keys"), () ->
                hands.browse("https://github.com/" + name + "/settings/keys/new")));
        card.add(buttons);
        card.secondary(t("cancel"), this::hideOverlay);
        card.primary(t("added"), () -> {
            hideOverlay();
            act(t("switching to ssh"), watch -> git.useKey(path, name, owner), t("deploy key in use"), false);
        });
        showOverlay(card);
    }

    // Cards over the screen

    private void clone(String preset, Boolean privatePreset, String into) {
        if (git == null) {
            return;
        }
        if (gitVersion != null && gitVersion.isEmpty()) {
            hands.software(this::showOverlay, this::hideOverlay);
            return;
        }
        CloneCard card = new CloneCard(git, hub, worker, new CloneCard.Hands() {
            @Override
            public void pickFolder(String start, Consumer<String> chosen) {
                PathPicker picker = new PathPicker(t("where it goes"), PathKind.FOLDER, hands.folders(), start,
                        picked -> {
                            hideTop();
                            chosen.accept(picked);
                        }, GitHubScope.this::hideTop);
                showOnTop(picker);
            }

            @Override
            public void browse(String url) {
                hands.browse(url);
            }

            @Override
            public void cloned(String path, String owner) {
                hideOverlay();
                if (path != null) {
                    setMode(Mode.SERVER);
                    pickedPath = null;
                    wantedPath = path;
                    refind();
                }
            }
        }, hostOf(target), preset, privatePreset, into, this::hideOverlay);
        if (account != null && account.in() && account.git()) {
            card.signedIn(account.login());
        }
        showOverlay(card);
    }

    /** A folder typed or walked to, opened as a repository. */
    private void askPath() {
        KuboCard card = new KuboCard(Glyph.Kind.FOLDER, KuboCard.CYAN, t("open a folder"), "",
                this::hideOverlay);
        card.setPrefWidth(520);
        KuboCard.Field path = KuboCard.Field.text(t("folder on the server"), "/srv/app", pickedPath == null ? ""
                : pickedPath);
        Button browse = KuboCard.small(t("browse"), () -> {
            PathPicker picker = new PathPicker(t("the repository"), PathKind.FOLDER, hands.folders(),
                    path.text().isBlank() ? "/srv" : path.text(), picked -> {
                        hideTop();
                        path.input().setText(picked);
                    }, this::hideTop);
            showOnTop(picker);
        });
        HBox row = new HBox(10, path, browse);
        row.setAlignment(Pos.BOTTOM_LEFT);
        HBox.setHgrow(path, Priority.ALWAYS);
        card.add(row);
        Runnable go = () -> {
            String typed = path.text().strip();
            if (!typed.startsWith("/") || typed.chars().anyMatch(Character::isISOControl)) {
                path.say(t("a full path"), false);
                return;
            }
            hideOverlay();
            open(typed.length() > 1 && typed.endsWith("/") ? typed.substring(0, typed.length() - 1) : typed);
        };
        if (path.input() instanceof TextField field) {
            field.setOnAction(event -> go.run());
        }
        card.secondary(t("cancel"), this::hideOverlay);
        card.primary(t("open"), go);
        showOverlay(card);
        Platform.runLater(() -> path.input().requestFocus());
    }

    private void showOverlay(Region card) {
        if (borrower != null) {
            borrower.show(card);
            return;
        }
        hideOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        StackPane.setMargin(card, new Insets(24));
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        if (borrower != null) {
            borrower.hide();
            return;
        }
        hideTop();
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    private void showOnTop(Region card) {
        hideTop();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        topOverlay = new StackPane(scrim, card);
        topOverlay.setMinSize(0, 0);
        StackPane.setMargin(card, new Insets(24));
        getChildren().add(topOverlay);
    }

    private void hideTop() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    // The bottom line and the pulse

    private void begin(String doing) {
        busy++;
        working.setText(doing);
        working.setRunning(true);
        if (borrower != null) {
            borrower.doing(doing);
        }
    }

    private void end() {
        busy = Math.max(0, busy - 1);
        if (busy == 0) {
            working.setRunning(false);
            if (borrower != null) {
                borrower.doing("");
            }
            if (journal != null) {
                journal.idle(() -> busy == 0);
            }
        }
    }

    private void notice(String text, boolean error) {
        statusMessage.setText(text == null ? "" : text);
        statusMode.getStyleClass().setAll("label", "status-mode", error ? "status-mode-error" : "status-mode-ok");
        if (error && journal != null) {
            journal.trouble(text);
        }
    }

    private void drawTally() {
        if (mode == Mode.ACCOUNT) {
            tally.setText(page == null ? "" : t("{0} on page {1}", page.repositories().size(), page.number()));
        } else {
            long behind = found.stream().filter(summary -> summary.behind() > 0).count();
            tally.setText(found.isEmpty() ? "" : (found.size() == 1 ? t("1 repository") : t("{0} repositories",
                    found.size())) + (behind == 0 ? "" : "  ·  " + t("{0} can pull", behind)));
        }
        leftTile.setTag(mode == Mode.ACCOUNT ? page == null ? "" : String.valueOf(page.repositories().size())
                : "");
    }

    // Rows

    // Pieces

    static Color colour(Git.State state) {
        return switch (state) {
            case CONFLICT -> KuboCard.RED;
            case CHANGED -> KuboCard.AMBER;
            case BEHIND -> KuboCard.CYAN;
            case AHEAD -> KuboCard.VIOLET;
            case ALONE -> KuboCard.GREY;
            case CLEAN -> KuboCard.GREEN;
        };
    }

    static Color colour(Git.Kind kind) {
        return switch (kind) {
            case MODIFIED -> KuboCard.AMBER;
            case ADDED -> KuboCard.GREEN;
            case DELETED, CONFLICT -> KuboCard.RED;
            case RENAMED -> KuboCard.VIOLET;
            case UNTRACKED -> KuboCard.GREY;
        };
    }

    private static String letter(Git.Kind kind) {
        return switch (kind) {
            case MODIFIED -> "M";
            case ADDED -> "A";
            case DELETED -> "D";
            case RENAMED -> "R";
            case UNTRACKED -> "?";
            case CONFLICT -> "U";
        };
    }

    private static Color itemColour(String state) {
        String value = state.toUpperCase(Locale.ROOT);
        return switch (value) {
            case "SUCCESS", "LATEST", "MERGED" -> KuboCard.GREEN;
            case "FAILURE", "STARTUP_FAILURE", "TIMED_OUT", "CLOSED" -> KuboCard.RED;
            case "IN_PROGRESS", "QUEUED", "PENDING", "WAITING", "REQUESTED", "PRERELEASE" -> KuboCard.AMBER;
            case "DRAFT", "CANCELLED", "SKIPPED", "NEUTRAL" -> KuboCard.GREY;
            case "OPEN" -> KuboCard.CYAN;
            default -> KuboCard.VIOLET;
        };
    }

    private static Glyph.Kind icon(GitHubCommands.View view) {
        return switch (view) {
            case PULL_REQUESTS -> Glyph.Kind.BRANCH;
            case ISSUES -> Glyph.Kind.PULSE;
            case ACTIONS -> Glyph.Kind.RESTART;
            case RELEASES -> Glyph.Kind.PACKAGE;
        };
    }

    static String moves(Git.Summary summary) {
        if (summary.upstream().isEmpty()) {
            return t("follows nothing");
        }
        List<String> parts = new ArrayList<>();
        if (summary.behind() > 0) {
            parts.add("↓" + summary.behind());
        }
        if (summary.ahead() > 0) {
            parts.add("↑" + summary.ahead());
        }
        return parts.isEmpty() ? "level" : String.join("  ", parts);
    }

    private ToggleButton statsFilter() {
        ToggleButton button = new ToggleButton(t("stats"));
        button.getStyleClass().add("kfilter");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setToggleGroup(viewGroup);
        button.setSelected(true);
        button.setOnAction(event -> {
            if (!button.isSelected()) {
                button.setSelected(true);
            }
            if (!showingStats) {
                showingStats = true;
                drawPanel();
            }
        });
        return button;
    }

    private ToggleButton filter(String text, GitHubCommands.View value) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().add("kfilter");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setToggleGroup(viewGroup);
        button.setSelected(value == GitHubCommands.View.PULL_REQUESTS);
        button.setOnAction(event -> {
            if (!button.isSelected()) {
                button.setSelected(true);
            }
            if (view != value || showingStats) {
                view = value;
                showingStats = false;
                drawPanel();
            }
        });
        return button;
    }

    static HBox head(Color colour, String name, String state) {
        Region square = new Region();
        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        Worn.style(square, "-fx-background-color: " + KuboCard.hex(colour) + ";");
        Label title = new Label(name);
        title.getStyleClass().add("kpanel-name");
        title.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label word = new Label("●  " + state);
        word.getStyleClass().add("home-muted");
        word.setMinWidth(Region.USE_PREF_SIZE);
        Worn.style(word, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        HBox head = new HBox(10, square, title, gap, word);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(0, 0, 4, 0));
        return head;
    }

    static HBox headline(Glyph.Kind icon, Color colour, String text) {
        Label words = new Label(text);
        words.getStyleClass().add("ktile-title");
        words.setWrapText(true);
        HBox row = new HBox(10, Glyph.of(icon, 15, KuboCard.terminal(colour)), words);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    static HBox fact(String key, String value, Color colour, Node... after) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(80);
        Label text = new Label(value);
        text.getStyleClass().add("fetch-value");
        text.setWrapText(true);
        text.setMinWidth(0);
        if (colour != null) {
            Worn.style(text, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(10, name, text);
        row.getChildren().addAll(after);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    public static Button action(String text, String style, Runnable run) {
        Button button = bar(text);
        if (style != null) {
            button.getStyleClass().add(style);
        }
        button.setOnAction(event -> run.run());
        return button;
    }

    static Button bar(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    static Region rule() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox.setMargin(rule, new Insets(4, 0, 4, 0));
        return rule;
    }

    static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        return scroll;
    }

    static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        return label;
    }

    static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() > 1 && Character.isUpperCase(text.charAt(1))) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    private static String hostOf(String target) {
        String host = target.contains("@") ? target.substring(target.indexOf('@') + 1) : target;
        host = host.replaceAll("[^A-Za-z0-9._:-]", "");
        return host.isEmpty() ? "server" : host.length() > 60 ? host.substring(0, 60) : host;
    }

    static boolean safeLink(String value) {
        try {
            URI uri = URI.create(value);
            return "https".equals(uri.getScheme()) && "github.com".equalsIgnoreCase(uri.getHost())
                    && uri.getUserInfo() == null && uri.getPort() == -1;
        } catch (IllegalArgumentException | NullPointerException exception) {
            return false;
        }
    }

    // Previews

    /** Only for the previews: a server with repositories, one picked, and a panel open. */
    void previewServer(String version, List<Git.Summary> summaries, Git.Repository picked, String panelName,
                       String file, String diff, GitHubService.Listing listing) {
        gitVersion = version;
        showFound(summaries);
        if (picked != null) {
            pickedPath = picked.path();
            showRepository(picked);
            drawBoard();
        }
        if (file != null) {
            diffFile = file;
            diffText = diff;
        }
        if (listing != null && picked != null) {
            activityFor = picked.github();
            activityView = view;
            activity = listing;
            showingStats = false;
            prsView.setSelected(true);
        }
        panel = Panel.valueOf(panelName);
        drawPanel();
    }

    /** Only for the previews: who the server is signed in as, and its card with a code when there is one. */
    void previewSignedIn(com.kubo.github.ServerGitHub.State state, boolean card, String code) {
        showAccountOf(state);
        if (card) {
            signIn(null);
            if (code != null) {
                ((SignInCard) overlay.getChildren().get(1)).given(code);
            }
        }
    }

    /** Only for the previews: a commit half written. */
    void previewMessage(String said, String left) {
        message.setText(said);
        leftOut.add(left);
        drawPanel();
    }

    /** Only for the previews: GitHub's numbers about the repository picked. */
    void previewStats(GitHubService.Stats read) {
        statsFor = read.name();
        stats = read;
        showingStats = true;
        statsView.setSelected(true);
        drawPanel();
    }

    /** Only for the previews: the graph of a repository with one commit open. */
    void previewGraph(String version, List<Git.Summary> summaries, Git.Repository picked,
                      List<Git.GraphCommit> commits, String hash, Git.CommitDetail commit, String file, String diff) {
        previewServer(version, summaries, picked, "CHANGES", null, null, null);
        setMode(Mode.GRAPH);
        graphScreen.showForPreview(picked, commits, hash, commit, file, diff);
    }

    /** Only for the previews: the account side, with one repository picked. */
    void previewAccount(GitHubService.Page read, String problem, GitHubService.Listing listing) {
        accountProblem = problem;
        mode = Mode.ACCOUNT;
        if (read != null) {
            showAccount(read);
            if (listing != null && pickedMine != null) {
                activityFor = pickedMine.name();
                activityView = view;
                activity = listing;
            }
        }
        setMode(Mode.ACCOUNT);
    }

    /** Only for the previews: an action part way through. */
    void previewActing(String words, List<String> lines) {
        acting = true;
        actingWords = words;
        live.addAll(lines);
        begin(words);
        drawDetail();
    }

    /** Only for the previews: the clone card, part way through or with a key to paste. */
    void previewClone(String preset, String into, List<String> printed, String publicKey) {
        CloneCard card = new CloneCard(null, null, Runnable::run, new CloneCard.Hands() {
            @Override
            public void pickFolder(String start, Consumer<String> chosen) {
            }

            @Override
            public void browse(String url) {
            }

            @Override
            public void cloned(String path, String owner) {
            }
        }, "production", preset, publicKey != null, into, this::hideOverlay);
        card.showForPreview(printed, publicKey);
        showOverlay(card);
    }
}
