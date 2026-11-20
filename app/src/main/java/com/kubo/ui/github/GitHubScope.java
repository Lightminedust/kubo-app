package com.kubo.ui.github;

import com.kubo.command.CommandEntry;
import com.kubo.github.Git;
import com.kubo.github.GitHubCommands;
import com.kubo.github.GitHubService;
import com.kubo.github.GitService;
import com.kubo.model.files.PathKind;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.PathPicker;
import com.kubo.ui.Pulse;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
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
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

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
import java.util.function.Supplier;

/**
 * The git repositories on the server and the GitHub they come from.
 *
 * <p>The left is every repository Kubo found, one row each, coloured by what it needs: a conflict, changes made on
 * the server, commits waiting to be pulled, commits not pushed. The counts on top choose which rows show. The right
 * is the one picked: where it is, what it follows, the buttons that act on it, and below, its changes with the
 * diff in place, its history with what a pull would bring, its branches and its GitHub activity. "my github" swaps
 * the left for the repositories of the account signed in with gh on this computer, each one a click from a clone.
 */
public final class GitHubScope extends StackPane {

    public static final String ATTENTION = "GITHUB";

    /** What the screen needs from the window around it. */
    public interface Hands {

        /** Shows a path in the files window. */
        void openFiles(String path, boolean folder);

        /** Opens the download page over this screen. */
        void software(Consumer<Region> show, Runnable hide);

        /** Reads the server's folders, for the folder picker. */
        PathPicker.Lister folders();

        /** Opens a link in the browser of this computer. */
        void browse(String url);

        /** Checks a root command, for the root button. */
        BiConsumer<Privilege.Command, Consumer<Boolean>> verify();
    }

    /**
     * What to offer once a pull has brought new code into a folder: restarting the app that runs from it.
     *
     * @param words what the button says: "restart api"
     */
    public record FollowUp(String path, String words, Runnable run) {
    }

    private enum Mode { SERVER, ACCOUNT, GRAPH }

    private enum Panel { CHANGES, HISTORY, BRANCHES, GITHUB }

    private enum Only { ALL, BEHIND, CHANGED, AHEAD }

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
    private final FilteredList<Git.Summary> shown = new FilteredList<>(found);
    private final ListView<Git.Summary> list = new ListView<>(shown);
    private final ObservableList<GitHubService.Repository> mine = FXCollections.observableArrayList();
    private final FilteredList<GitHubService.Repository> mineShown = new FilteredList<>(mine);
    private final ListView<GitHubService.Repository> mineList = new ListView<>(mineShown);

    private final Stat behindStat = new Stat("can pull", KuboCard.CYAN, () -> only(Only.BEHIND));
    private final Stat changedStat = new Stat("changed here", KuboCard.AMBER, () -> only(Only.CHANGED));
    private final Stat aheadStat = new Stat("not pushed", KuboCard.VIOLET, () -> only(Only.AHEAD));
    private final Stat allStat = new Stat("repositories", KuboCard.GREEN, () -> only(Only.ALL));
    private final TextField search = new TextField();
    private final TextField mineSearch = new TextField();

    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final Button serverTab = bar("on the server");
    private final Button accountTab = bar("my github");
    private final Button graphTab = bar("graph");
    private HBox mainBody;
    private GraphScreen graphScreen;
    private final Button findButton = bar("find again");
    private final Pulse working = new Pulse();
    private final Label tally = new Label();

    private final VBox serverBox = new VBox(14);
    private HBox stats;
    private final VBox accountBox = new VBox(12);
    private final VBox emptyBox = new VBox(10);
    private final Label accountWho = new Label();
    private final VBox accountTrouble = new VBox(10);
    private final Button previous = KuboCard.smallQuiet("previous", () -> loadAccount(this.page.number() - 1));
    private final Button next = KuboCard.smallQuiet("next", () -> loadAccount(this.page.number() + 1));
    private final Label pageLabel = new Label();
    private Tile leftTile;

    private final VBox detail = new VBox(8);
    private Tile repoTile;
    private final Button changesTab = bar("changes");
    private final Button historyTab = bar("history");
    private final Button branchesTab = bar("branches");
    private final Button githubTab = bar("github");
    private final VBox panelBody = new VBox(6);
    private final ScrollPane panelScroll = new ScrollPane(panelBody);
    private final Label panelNote = new Label();
    private Tile panelTile;
    private final ToggleGroup viewGroup = new ToggleGroup();
    private final ToggleButton prsView = filter("pull requests", GitHubCommands.View.PULL_REQUESTS);
    private final ToggleButton issuesView = filter("issues", GitHubCommands.View.ISSUES);
    private final ToggleButton runsView = filter("runs", GitHubCommands.View.ACTIONS);
    private final ToggleButton releasesView = filter("releases", GitHubCommands.View.RELEASES);

    private final Label statusMode = new Label("github");
    private final Label statusMessage = new Label();
    private final Label versionFact = new Label();
    private final Label countFact = new Label();

    private Mode mode = Mode.SERVER;
    private Panel panel = Panel.CHANGES;
    private Only only = Only.ALL;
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

    // Starting and opening

    /** Asks for git's version, then looks for repositories. */
    public void start() {
        if (git == null) {
            return;
        }
        begin("looking for repositories");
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
                if (said != null) {
                    notice("the search did not work: " + said, true);
                }
            });
        });
    }

    /** Opens one folder of the server as a repository, whether the search found it or not. */
    public void open(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        setMode(Mode.SERVER);
        if (!searched) {
            wantedPath = path;
            return;
        }
        for (Git.Summary summary : found) {
            if (summary.path().equals(path)) {
                only = Only.ALL;
                search.clear();
                applyFilter();
                list.getSelectionModel().select(summary);
                list.scrollTo(summary);
                return;
            }
        }
        list.getSelectionModel().clearSelection();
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
            if (closed || gitVersion == null || gitVersion.isEmpty()) {
                return;
            }
            refind();
        };
        RootSession.elevatedProperty().addListener(listener);
        dropRootListener = () -> RootSession.elevatedProperty().removeListener(listener);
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
        journal.opening(commands, who, "git, the repositories under the usual folders, the first one's state",
                com.kubo.command.CommandService.Origin.GITHUB);
    }

    /** What one of the github commands asks, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.github.GitCommands.VERSION)) {
            return "git's version";
        }
        if (command.contains("@@repo")) {
            return "repositories in /srv, /var/www, /opt and the homes";
        }
        if (command.contains("echo '@@status'")) {
            return "changes, history and branches of the repository";
        }
        if (command.contains("log --topo-order")) {
            return "the history, as a graph";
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
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label("github");
        window.getStyleClass().add("term-window");
        who.getStyleClass().add("term-window-quiet");
        who.setText(target);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button software = new Button();
        software.setGraphic(Glyph.of(Glyph.Kind.DOWNLOAD, 15, KuboCard.terminal(KuboCard.CYAN)));
        software.getStyleClass().add("kicon-button");
        software.setFocusTraversable(false);
        Tooltip.install(software, new Tooltip("add software to this server"));
        software.setOnAction(event -> hands.software(this::showOverlay, this::hideOverlay));
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, who, spacer, software, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");
        return bar;
    }

    private HBox buildActions() {
        serverTab.setOnAction(event -> setMode(Mode.SERVER));
        accountTab.setOnAction(event -> setMode(Mode.ACCOUNT));
        graphTab.setOnAction(event -> setMode(Mode.GRAPH));
        graphTab.setDisable(true);
        Tooltip.install(graphTab, new Tooltip("the history of the repository picked, as a graph"));
        findButton.setOnAction(event -> refind());
        Button clone = bar("clone from github");
        clone.getStyleClass().add("apps-lit");
        clone.setOnAction(event -> clone(null, null, null));
        Button openPath = bar("open a folder");
        openPath.setOnAction(event -> askPath());
        Button help = bar("?");
        help.setOnAction(event -> showOverlay(new GitHubHelp(this::hideOverlay)));
        Region rule = new Region();
        rule.getStyleClass().add("rail-separator");
        rule.setMinSize(1, 16);
        rule.setMaxSize(1, 16);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        working.setRunning(false);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, serverTab, accountTab, graphTab, rule, findButton, clone, openPath, help, spacer,
                working, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    private StackPane buildBody() {
        // The repositories on the server.
        behindStat.setTip("github has commits these do not: a pull brings them");
        changedStat.setTip("files edited on the server and not committed");
        aheadStat.setTip("commits made on the server and never pushed");
        allStat.setTip("every repository found under " + "/srv, /var/www, /opt and the homes");
        stats = new HBox(10, behindStat, changedStat, aheadStat, allStat);
        search.getStyleClass().add("kfind");
        search.setPromptText("a name, a path or a branch");
        search.textProperty().addListener((observable, before, text) -> applyFilter());
        list.getStyleClass().add("redis-list");
        list.setFixedCellSize(52);
        list.setCellFactory(view -> new RepoRow());
        list.setPlaceholder(muted("nothing matches"));
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, chosen) -> {
            if (chosen != null && !chosen.path().equals(pickedPath == null ? "" : pickedPath)) {
                read(chosen.path(), chosen.owner());
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        emptyBox.setMinHeight(Region.USE_PREF_SIZE);
        serverBox.getChildren().setAll(stats, search, emptyBox, list);
        VBox.setVgrow(serverBox, Priority.ALWAYS);

        // The repositories of the account signed in on this computer.
        accountWho.getStyleClass().add("kpanel-name");
        accountWho.setMinWidth(0);
        mineSearch.getStyleClass().add("kfind");
        mineSearch.setPromptText("filter this page");
        mineSearch.textProperty().addListener((observable, before, text) -> applyMineFilter());
        mineList.getStyleClass().add("redis-list");
        mineList.setFixedCellSize(52);
        mineList.setCellFactory(view -> new MineRow());
        mineList.setPlaceholder(muted("nothing on this page"));
        mineList.getSelectionModel().selectedItemProperty().addListener((observable, before, chosen) -> {
            pickedMine = chosen;
            activity = null;
            activityProblem = null;
            drawDetail();
            drawPanel();
        });
        VBox.setVgrow(mineList, Priority.ALWAYS);
        pageLabel.getStyleClass().add("home-muted");
        HBox pages = new HBox(10, previous, pageLabel, next);
        pages.setAlignment(Pos.CENTER_LEFT);
        accountTrouble.setMinHeight(Region.USE_PREF_SIZE);
        accountBox.getChildren().setAll(accountWho, accountTrouble, mineSearch, mineList, pages);
        VBox.setVgrow(accountBox, Priority.ALWAYS);

        StackPane left = new StackPane(serverBox, accountBox);
        leftTile = new Tile("on the server", left).accent("tile-cyan");
        leftTile.setMinWidth(500);
        HBox.setHgrow(leftTile, Priority.ALWAYS);

        // The repository picked.
        // As tall as what it says: the panel under it takes the rest.
        detail.setMinWidth(0);
        detail.setMinHeight(Region.USE_PREF_SIZE);
        repoTile = new Tile("repository", detail).accent("tile-violet");
        repoTile.setMinHeight(Region.USE_PREF_SIZE);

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
        VBox panelBox = new VBox(10, tabs, panelScroll);
        panelTile = new Tile("changes", panelBox).accent("tile-green");
        panelTile.setMinHeight(220);
        VBox.setVgrow(panelTile, Priority.ALWAYS);

        VBox right = new VBox(18, repoTile, panelTile);
        right.setMinWidth(440);
        right.setPrefWidth(540);
        right.setMaxWidth(640);

        mainBody = new HBox(18, leftTile, right);
        mainBody.getStyleClass().addAll("home-body", "tiles");
        graphScreen = new GraphScreen(git, worker, hands::browse, () -> setMode(Mode.SERVER));
        show(graphScreen, false);
        return new StackPane(mainBody, graphScreen);
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        versionFact.getStyleClass().add("status-fact");
        countFact.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, countFact, versionFact);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("status-line");
        return line;
    }

    // The two sides

    private void setMode(Mode wanted) {
        if (wanted == Mode.GRAPH && repo == null) {
            return;
        }
        mode = wanted;
        boolean graph = wanted == Mode.GRAPH;
        show(mainBody, !graph);
        show(graphScreen, graph);
        serverTab.getStyleClass().remove("tab-on");
        accountTab.getStyleClass().remove("tab-on");
        graphTab.getStyleClass().remove("tab-on");
        (graph ? graphTab : wanted == Mode.SERVER ? serverTab : accountTab).getStyleClass().add("tab-on");
        show(findButton, wanted == Mode.SERVER);
        if (graph) {
            graphScreen.show(repo);
            notice("the history of " + repo.path(), false);
            return;
        }
        boolean server = wanted == Mode.SERVER;
        show(serverBox, server);
        show(accountBox, !server);
        leftTile.setTitle(server ? "on the server" : "my github");
        leftTile.getStyleClass().removeAll("tile-cyan", "tile-violet");
        leftTile.accent(server ? "tile-cyan" : "tile-violet");
        if (!server && page == null && !accountLoading && accountProblem == null) {
            loadAccount(1);
        }
        if (!server) {
            panel = Panel.GITHUB;
        } else if (panel == Panel.GITHUB && repo == null) {
            panel = Panel.CHANGES;
        }
        drawAccount();
        drawDetail();
        drawPanel();
        drawTally();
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
        begin("looking for repositories again");
        worker.execute(() -> {
            List<Git.Summary> summaries;
            try {
                summaries = git.find();
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    notice("the search did not work: " + failed.getMessage(), true);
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
        versionFact.setText(gitVersion == null || gitVersion.isEmpty() ? "no git" : "git " + gitVersion);
        who.setText(target + (gitVersion == null || gitVersion.isEmpty() ? "" : "  ·  git " + gitVersion));
        paintStats();
        applyFilter();
        drawEmpty();
        drawTally();
        if (wantedPath != null) {
            String path = wantedPath;
            wantedPath = null;
            open(path);
        } else if (pickedPath != null) {
            for (Git.Summary summary : found) {
                if (summary.path().equals(pickedPath)) {
                    list.getSelectionModel().select(summary);
                }
            }
        } else if (!shown.isEmpty()) {
            list.getSelectionModel().select(0);
        }
        notice(gitVersion != null && gitVersion.isEmpty() ? "git is not on this server" : found.isEmpty()
                ? "no repository found" : found.size() + (found.size() == 1 ? " repository" : " repositories")
                + " found", false);
    }

    private void paintStats() {
        behindStat.set(found.stream().filter(summary -> summary.behind() > 0).count());
        changedStat.set(found.stream().filter(summary -> summary.changes() > 0).count());
        aheadStat.set(found.stream().filter(summary -> summary.ahead() > 0).count());
        allStat.set(found.size());
        behindStat.setLit(only == Only.BEHIND);
        changedStat.setLit(only == Only.CHANGED);
        aheadStat.setLit(only == Only.AHEAD);
        allStat.setLit(only == Only.ALL);
    }

    private void only(Only which) {
        only = only == which && which != Only.ALL ? Only.ALL : which;
        paintStats();
        applyFilter();
    }

    private void applyFilter() {
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        shown.setPredicate(summary -> (only != Only.BEHIND || summary.behind() > 0)
                && (only != Only.CHANGED || summary.changes() > 0)
                && (only != Only.AHEAD || summary.ahead() > 0)
                && (text.isEmpty() || (summary.path() + " " + summary.branch() + " " + summary.github())
                .toLowerCase(Locale.ROOT).contains(text)));
    }

    /** What the left says when there is nothing to list: no git at all, or no repository found. */
    private void drawEmpty() {
        emptyBox.getChildren().clear();
        boolean noGit = gitVersion != null && gitVersion.isEmpty();
        boolean none = searched && found.isEmpty() && !noGit;
        show(emptyBox, noGit || none);
        show(list, !noGit && !none);
        show(stats, !noGit);
        show(search, !noGit && !none);
        if (noGit) {
            HBox actions = new HBox(10, KuboCard.small("add git", () -> hands.software(this::showOverlay,
                    this::hideOverlay)));
            emptyBox.getChildren().add(KuboCard.block(KuboCard.GREY, headline(Glyph.Kind.BRANCH, KuboCard.GREY,
                            "git is not on this server"),
                    KuboCard.line("kubo reads repositories with it. adding it takes one click and root."), actions));
        } else if (none) {
            HBox actions = new HBox(10, KuboCard.small("clone from github", () -> clone(null, null, null)),
                    KuboCard.smallQuiet("open a folder", this::askPath));
            emptyBox.getChildren().add(KuboCard.block(KuboCard.CYAN, headline(Glyph.Kind.BRANCH, KuboCard.CYAN,
                            "no repository found"),
                    KuboCard.line("kubo looked in /srv, /var/www, /opt and the homes, four folders deep"
                            + (git != null && !git.elevated() ? ". with root on it can look in every home." : ".")),
                    actions));
        }
    }

    // One repository

    private void read(String path, String owner) {
        if (git == null || closed) {
            return;
        }
        pickedPath = path;
        diffFile = null;
        diffText = null;
        begin("reading " + path);
        worker.execute(() -> {
            Git.Repository read;
            try {
                read = git.read(path, owner);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    notice(failed.getMessage(), true);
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
        }
        if (repo != null && !repo.github().equals(activityFor)) {
            activity = null;
            activityProblem = null;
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
                    list.getSelectionModel().select(kept);
                    paintStats();
                }
                return;
            }
        }
        found.add(updated);
        paintStats();
        drawEmpty();
    }

    private static Git.Summary summaryOf(Git.Repository read) {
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
            detail.getChildren().add(head(KuboCard.GREY, notRepository, "not a repository"));
            boolean refused = notRepositoryWhy.contains("dubious ownership");
            detail.getChildren().add(fact("git says", lower(notRepositoryWhy.isEmpty() ? "no repository here"
                    : notRepositoryWhy), refused ? KuboCard.AMBER : null));
            if (refused) {
                detail.getChildren().add(KuboCard.line("this folder belongs to another account. turn root on and "
                        + "kubo works in it as its owner."));
            }
            HBox actions = new HBox(18, action("clone a repository here", "apps-lit", () -> cloneInto(notRepository)),
                    action("show in files", null, () -> hands.openFiles(notRepository, true)));
            actions.setAlignment(Pos.CENTER_LEFT);
            detail.getChildren().addAll(rule(), actions);
            return;
        }
        if (repo == null) {
            repoTile.setTag("");
            detail.getChildren().add(muted(searched && found.isEmpty() ? "nothing to show yet"
                    : "pick a repository on the left"));
            return;
        }
        Git.Summary summary = summaryOf(repo);
        Color colour = colour(summary.state());
        repoTile.setTag(repo.github().isEmpty() ? "" : "github");
        detail.getChildren().add(head(colour, summary.name(), summary.state().word()));

        detail.getChildren().add(fact("where", repo.path(), null,
                KuboCard.smallQuiet("files", () -> hands.openFiles(repo.path(), true))));
        detail.getChildren().add(fact("branch", repo.branch().isEmpty() ? "none, detached at " + repo.head()
                : repo.branch() + (repo.head().isEmpty() ? "" : "  ·  " + repo.head()), null));
        detail.getChildren().add(fact("follows", follows(), repo.upstreamGone() ? KuboCard.RED
                : repo.behind() > 0 ? KuboCard.CYAN : repo.ahead() > 0 ? KuboCard.VIOLET : null));
        if (!repo.github().isEmpty()) {
            detail.getChildren().add(fact("github", repo.github(), null, KuboCard.smallQuiet("open", () ->
                    hands.browse("https://github.com/" + repo.github()))));
        } else {
            detail.getChildren().add(fact("origin", repo.origin().isEmpty() ? "none" : repo.origin(),
                    KuboCard.GREY));
        }
        boolean other = !repo.owner().isEmpty() && git != null && !repo.owner().equals(git.me());
        detail.getChildren().add(fact("owner", repo.owner().isEmpty() ? "unknown" : repo.owner()
                + (!other ? "" : git.elevated() ? "  ·  kubo works as " + repo.owner()
                : "  ·  root on to work as " + repo.owner()), other && !git.elevated() ? KuboCard.AMBER : null));
        detail.getChildren().add(fact("fetched", Git.age(repo.fetched(), now), repo.fetched() == null
                || now.getEpochSecond() - repo.fetched().getEpochSecond() > 86_400 * 7 ? KuboCard.AMBER : null));
        detail.getChildren().add(fact("signs in", signsIn(), null));
        if (repo.stashes() > 0) {
            detail.getChildren().add(fact("aside", repo.stashes() == 1 ? "one set of changes put aside"
                    : repo.stashes() + " sets of changes put aside", KuboCard.AMBER));
        }

        detail.getChildren().add(rule());
        HBox actions = new HBox(14);
        actions.setAlignment(Pos.CENTER_LEFT);
        Button graph = action("graph", null, () -> setMode(Mode.GRAPH));
        Button fetch = action("fetch", null, this::fetch);
        Button pull = action(repo.behind() > 0 ? "pull " + repo.behind() : "pull",
                repo.behind() > 0 ? "apps-lit" : null, this::pull);
        pull.setDisable(repo.upstream().isEmpty() || repo.upstreamGone());
        actions.getChildren().addAll(graph, fetch, pull);
        if (!repo.changes().isEmpty()) {
            actions.getChildren().add(action("put changes aside", "apps-warn", this::stash));
        } else if (repo.stashes() > 0) {
            actions.getChildren().add(action("bring changes back", null, this::unstash));
        }
        if (!repo.github().isEmpty() && !repo.kubosKey() && repo.origin().startsWith("https://")) {
            actions.getChildren().add(action("give it a key", null, this::giveKey));
        }
        actions.getChildren().forEach(node -> node.setDisable(node.isDisable() || acting));
        detail.getChildren().add(actions);

        if (acting || !live.isEmpty()) {
            VBox lines = new VBox(2);
            if (acting) {
                lines.getChildren().add(KuboCard.line(actingWords));
            }
            live.forEach(line -> lines.getChildren().add(KuboCard.mono(line)));
            detail.getChildren().add(KuboCard.block(acting ? KuboCard.CYAN : KuboCard.GREY,
                    lines.getChildren().toArray(Node[]::new)));
        }
        if (!actionNote.isEmpty()) {
            Label note = KuboCard.line(actionNote);
            note.setStyle("-fx-text-fill: " + KuboCard.hex(actionNoteBad ? KuboCard.RED : KuboCard.GREEN) + ";");
            detail.getChildren().add(note);
        }
        if (offerFollowUp && followUp != null && followUp.path().equals(repo.path())) {
            Button again = action(followUp.words(), "apps-lit", () -> {
                offerFollowUp = false;
                followUp.run().run();
                notice(followUp.words() + ": asked", false);
                drawDetail();
            });
            HBox row = new HBox(10, again, muted("the new code runs once it starts again"));
            row.setAlignment(Pos.CENTER_LEFT);
            detail.getChildren().add(row);
        }
    }

    private String follows() {
        if (repo.upstream().isEmpty()) {
            return "nothing: a pull has nowhere to come from";
        }
        if (repo.upstreamGone()) {
            return repo.upstream() + ", gone from the remote";
        }
        List<String> parts = new ArrayList<>();
        parts.add(repo.upstream());
        if (repo.behind() > 0) {
            parts.add("↓ " + repo.behind() + " to pull");
        }
        if (repo.ahead() > 0) {
            parts.add("↑ " + repo.ahead() + " not pushed");
        }
        if (repo.behind() == 0 && repo.ahead() == 0) {
            parts.add("level");
        }
        return String.join("  ·  ", parts);
    }

    private String signsIn() {
        if (repo.kubosKey()) {
            return "with a deploy key kubo made";
        }
        if (!repo.key().isEmpty()) {
            return "with its own ssh command";
        }
        if (repo.origin().startsWith("https://")) {
            return "over https: fine while it is public";
        }
        if (repo.origin().startsWith("git@") || repo.origin().startsWith("ssh://")) {
            return "with " + (repo.owner().isEmpty() ? "the account" : repo.owner()) + "'s own ssh keys";
        }
        return "nothing to sign in to";
    }

    // The repositories of the account on this computer

    private void loadAccount(int number) {
        if (hub == null || closed || accountLoading || number < 1) {
            return;
        }
        accountLoading = true;
        accountProblem = null;
        drawAccount();
        begin("asking github for your repositories");
        hubWorker.execute(() -> {
            GitHubService.Page read;
            try {
                read = hub.account(number);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    end();
                    accountLoading = false;
                    accountProblem = failed.getMessage() == null ? "github did not answer" : failed.getMessage();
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
            mineList.getSelectionModel().select(0);
        }
        drawAccount();
        drawTally();
    }

    private void drawAccount() {
        accountTrouble.getChildren().clear();
        boolean trouble = accountProblem != null;
        show(accountTrouble, trouble || accountLoading);
        show(mineList, !trouble);
        show(mineSearch, !trouble && page != null);
        if (accountLoading) {
            accountTrouble.getChildren().add(Pulse.waiting("asking github, through gh on this computer"));
        }
        if (trouble) {
            boolean missing = accountProblem.contains("not on this computer");
            HBox actions = new HBox(10);
            if (missing) {
                actions.getChildren().add(KuboCard.small("get gh", () -> hands.browse("https://cli.github.com")));
            }
            actions.getChildren().add(KuboCard.smallQuiet("try again", () -> loadAccount(page == null ? 1
                    : page.number())));
            accountTrouble.getChildren().add(KuboCard.block(KuboCard.VIOLET,
                    headline(Glyph.Kind.LOCK, KuboCard.VIOLET, missing ? "gh is not on this computer"
                            : "github did not answer"),
                    KuboCard.line(missing ? "kubo reads your github with the github cli of this computer, never "
                            + "with a password of its own. install it, run gh auth login in a terminal, then try "
                            + "again." : lower(accountProblem)),
                    actions));
        }
        if (page == null) {
            accountWho.setText(trouble ? "my github" : "…");
            pageLabel.setText("");
        } else {
            accountWho.setText("@" + page.account().login() + (page.account().name().isBlank() ? ""
                    : "  ·  " + page.account().name().toLowerCase(Locale.ROOT)));
            pageLabel.setText("page " + page.number());
        }
        previous.setDisable(page == null || page.number() <= 1 || accountLoading);
        next.setDisable(page == null || !page.hasNext() || accountLoading);
    }

    private void applyMineFilter() {
        String text = mineSearch.getText() == null ? "" : mineSearch.getText().strip().toLowerCase(Locale.ROOT);
        mineShown.setPredicate(one -> text.isEmpty() || (one.name() + " " + one.description() + " " + one.language())
                .toLowerCase(Locale.ROOT).contains(text));
    }

    private void drawMineDetail() {
        GitHubService.Repository one = pickedMine;
        if (one == null) {
            repoTile.setTag("");
            detail.getChildren().add(muted(page == null ? "your repositories show once github answers"
                    : "pick one of your repositories"));
            return;
        }
        repoTile.setTag(one.privateRepository() ? "private" : "public");
        detail.getChildren().add(head(one.privateRepository() ? KuboCard.VIOLET : KuboCard.CYAN, one.name(),
                one.archived() ? "archived" : one.privateRepository() ? "private" : "public"));
        if (!one.description().isBlank()) {
            detail.getChildren().add(fact("about", one.description(), null));
        }
        detail.getChildren().add(fact("branch", one.branch().isBlank() ? "—" : one.branch(), null));
        if (!one.language().isBlank()) {
            detail.getChildren().add(fact("language", one.language().toLowerCase(Locale.ROOT), null));
        }
        detail.getChildren().add(fact("pushed", Git.age(one.pushed(), now), null));
        List<Git.Summary> here = found.stream().filter(summary -> summary.github().equalsIgnoreCase(one.name()))
                .toList();
        if (here.isEmpty()) {
            detail.getChildren().add(fact("on the server", searched ? "not cloned here" : "not searched yet",
                    KuboCard.GREY));
        } else {
            for (Git.Summary summary : here) {
                detail.getChildren().add(fact("on the server", summary.path(), KuboCard.GREEN,
                        KuboCard.smallQuiet("open it", () -> open(summary.path()))));
            }
        }
        detail.getChildren().add(rule());
        HBox actions = new HBox(14, action(here.isEmpty() ? "clone onto the server" : "clone it again", here.isEmpty()
                        ? "apps-lit" : null, () -> clone(one.name(), one.privateRepository(), null)),
                action("open on github", null, () -> hands.browse("https://github.com/" + one.name())));
        actions.setAlignment(Pos.CENTER_LEFT);
        detail.getChildren().add(actions);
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
        changesTab.setText(repo == null || repo.changes().isEmpty() ? "changes" : "changes " + repo.changes().size());
        branchesTab.setText(repo == null ? "branches" : "branches " + repo.branches().stream()
                .filter(branch -> !branch.remote()).count());
        historyTab.setText(repo == null || repo.incoming().isEmpty() ? "history"
                : "history ↓" + repo.incoming().size());
        panelNote.setText("");
        panelBody.getChildren().clear();
        switch (panel) {
            case CHANGES -> drawChanges();
            case HISTORY -> drawHistory();
            case BRANCHES -> drawBranches();
            case GITHUB -> drawGitHub();
        }
        panelTile.setTitle(switch (panel) {
            case CHANGES -> "changes";
            case HISTORY -> "history";
            case BRANCHES -> "branches";
            case GITHUB -> "github";
        });
    }

    private void drawChanges() {
        if (repo == null) {
            panelBody.getChildren().add(muted("the files changed on the server show here"));
            return;
        }
        if (repo.changes().isEmpty()) {
            panelBody.getChildren().add(headline(Glyph.Kind.CHECK, KuboCard.GREEN,
                    "nothing changed since the last commit"));
            return;
        }
        panelNote.setText("click a file to see what changed");
        for (Git.Change change : repo.changes()) {
            panelBody.getChildren().add(changeRow(change));
            if (change.file().equals(diffFile)) {
                panelBody.getChildren().add(diffBox(change));
            }
        }
    }

    private Node changeRow(Git.Change change) {
        Color colour = colour(change.kind());
        Label letter = new Label(letter(change.kind()));
        letter.getStyleClass().add("ktile-title");
        letter.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
        letter.setMinWidth(16);
        Label file = new Label(change.file());
        file.getStyleClass().add("fetch-value");
        file.setMinWidth(0);
        HBox.setHgrow(file, Priority.ALWAYS);
        file.setMaxWidth(Double.MAX_VALUE);
        Label word = new Label(change.kind().word() + (change.staged() ? "  ·  staged" : ""));
        word.getStyleClass().add("redis-row-ttl");
        word.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(10, letter, file, word);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(5, 8, 5, 8));
        row.getStyleClass().add("kmenu-item");
        if (change.file().equals(diffFile)) {
            row.setStyle("-fx-background-color: " + KuboCard.rgba(colour, 0.10) + ";");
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
        box.setStyle("-fx-background-color: #08080d; -fx-border-color: #262633; -fx-border-width: 1;");
        if (change.kind() == Git.Kind.UNTRACKED) {
            box.getChildren().addAll(KuboCard.line("a new file git does not know yet: there is nothing to compare "
                    + "it with"), KuboCard.smallQuiet("glance at it in files", () ->
                    hands.openFiles(repo.path() + "/" + change.file(), false)));
            return box;
        }
        if (diffLoading || diffText == null) {
            box.getChildren().add(Pulse.waiting("reading the difference"));
            return box;
        }
        box.getChildren().add(diffLines(diffText));
        return box;
    }

    /** A diff as Kubo shows one: the lines taken out in red, the lines put in in green, the headers left out. */
    static VBox diffLines(String text) {
        VBox box = new VBox(1);
        String[] lines = text == null ? new String[0] : text.split("\\R");
        int shown = 0;
        for (String line : lines) {
            if (line.startsWith("diff --git") || line.startsWith("index ") || line.startsWith("--- ")
                    || line.startsWith("+++ ")) {
                continue;
            }
            if (++shown > 400) {
                box.getChildren().add(muted("… the rest is longer than kubo shows here"));
                break;
            }
            Label label = new Label(line.isEmpty() ? " " : line);
            label.getStyleClass().add("mono");
            label.setMinWidth(0);
            label.setStyle("-fx-text-fill: " + (line.startsWith("+") ? "#35e0a1" : line.startsWith("-") ? "#ff5a6e"
                    : line.startsWith("@@") ? "#35e8ff" : line.startsWith("fatal:") ? "#ffb347" : "#8a8ca0") + ";");
            box.getChildren().add(label);
        }
        if (shown == 0) {
            box.getChildren().add(muted(lines.length > 0 && lines[0].startsWith("Binary") ? "a binary file"
                    : "no difference in the text: only its mode changed"));
        }
        return box;
    }

    /** The commits as a line: what a pull would bring at the top, then where the server is, then before. */
    private void drawHistory() {
        if (repo == null) {
            panelBody.getChildren().add(muted("the commits show here"));
            return;
        }
        HBox open = new HBox(10, KuboCard.small("open the graph", () -> setMode(Mode.GRAPH)),
                muted("every branch, its merges and each commit's files"));
        open.setAlignment(Pos.CENTER_LEFT);
        open.setPadding(new Insets(0, 0, 6, 0));
        panelBody.getChildren().add(open);
        Set<String> notPushed = new HashSet<>();
        repo.outgoing().forEach(commit -> notPushed.add(commit.hash()));
        if (!repo.incoming().isEmpty()) {
            panelNote.setText(repo.incoming().size() + " arrive with a pull");
            for (Git.Commit commit : repo.incoming()) {
                panelBody.getChildren().add(commitRow(commit, KuboCard.CYAN, "to pull", true, false));
            }
        }
        boolean first = true;
        for (Git.Commit commit : repo.history()) {
            boolean ahead = notPushed.contains(commit.hash());
            Color colour = first ? KuboCard.GREEN : ahead ? KuboCard.VIOLET : FAINT;
            String tag = first ? "here" : ahead ? "not pushed" : "";
            panelBody.getChildren().add(commitRow(commit, colour, first && ahead ? "here, not pushed" : tag, false,
                    commit == repo.history().get(repo.history().size() - 1)));
            first = false;
        }
        if (repo.history().isEmpty()) {
            panelBody.getChildren().add(muted("no commit yet"));
        }
    }

    private Node commitRow(Git.Commit commit, Color colour, String tag, boolean hollow, boolean last) {
        Region line = new Region();
        line.setMinWidth(2);
        line.setMaxWidth(2);
        line.setStyle("-fx-background-color: " + KuboCard.rgba(colour, hollow ? 0.35 : 0.25) + ";");
        line.setMaxHeight(last ? 18 : Double.MAX_VALUE);
        Circle dot = new Circle(4.5);
        dot.setFill(hollow ? Color.web("#06060b") : colour);
        dot.setStroke(colour);
        dot.setStrokeWidth(1.6);
        StackPane rail = new StackPane(line, dot);
        rail.setMinWidth(16);
        rail.setMaxWidth(16);
        StackPane.setAlignment(line, last ? Pos.TOP_CENTER : Pos.CENTER);
        StackPane.setAlignment(dot, Pos.TOP_CENTER);
        StackPane.setMargin(dot, new Insets(6, 0, 0, 0));
        Label hash = new Label(commit.hash());
        hash.getStyleClass().add("mono");
        hash.setStyle("-fx-text-fill: " + KuboCard.hex(colour == FAINT ? KuboCard.GREY : colour) + ";");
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
            panelBody.getChildren().add(muted("the branches show here"));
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
        panelNote.setText(locals.size() + " here  ·  " + (ordered.size() - locals.size()) + " only on the remote");
        for (Git.Branch branch : ordered) {
            panelBody.getChildren().add(branchRow(branch));
        }
        if (ordered.isEmpty()) {
            panelBody.getChildren().add(muted("no branch yet"));
        }
    }

    private Node branchRow(Git.Branch branch) {
        boolean current = !branch.remote() && branch.name().equals(repo.branch());
        Color colour = current ? KuboCard.GREEN : branch.remote() ? KuboCard.GREY : KuboCard.CYAN;
        Label name = new Label(branch.name());
        name.getStyleClass().add(current ? "kaddress" : "fetch-value");
        name.setMinWidth(0);
        Label meta = new Label((branch.upstream().isEmpty() ? branch.remote() ? "on the remote only" : "follows nothing"
                : "follows " + branch.upstream()) + "  ·  " + Git.age(branch.when(), now));
        meta.getStyleClass().add("redis-row-ttl");
        VBox words = new VBox(1, name, meta);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = new HBox(10, Glyph.of(Glyph.Kind.BRANCH, 14, KuboCard.terminal(colour)), words);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 4, 4, 4));
        if (current) {
            row.getChildren().add(KuboCard.pill("here", KuboCard.GREEN));
        } else if (!repo.changes().isEmpty()) {
            row.getChildren().add(KuboCard.locked("switch", "put the changes aside first: they would follow you to "
                    + "the other branch"));
        } else if (!com.kubo.github.GitCommands.validBranch(branch.local())) {
            row.getChildren().add(KuboCard.locked("switch", "its name has characters kubo does not send"));
        } else {
            Button switchTo = KuboCard.small("switch", () -> switchTo(branch.local()));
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
            panelBody.getChildren().add(muted(mode == Mode.ACCOUNT ? "pick one of your repositories"
                    : repo == null ? "the pull requests, issues, runs and releases show here"
                    : "this repository does not come from github"));
            return;
        }
        HBox filters = new HBox(8, prsView, issuesView, runsView, releasesView);
        filters.setAlignment(Pos.CENTER_LEFT);
        panelBody.getChildren().add(filters);
        if (activity == null && activityProblem == null && !activityLoading
                || !name.equals(activityFor) || view != activityView) {
            loadActivity(name, view);
        }
        if (activityLoading) {
            panelBody.getChildren().add(Pulse.waiting("asking github"));
            return;
        }
        if (activityProblem != null) {
            boolean missing = activityProblem.contains("neither") || activityProblem.contains("not on this computer");
            HBox actions = new HBox(10, KuboCard.smallQuiet("try again", () -> loadActivity(name, view)));
            if (missing) {
                actions.getChildren().add(0, KuboCard.small("get gh", () -> hands.browse("https://cli.github.com")));
            }
            panelBody.getChildren().add(KuboCard.block(KuboCard.AMBER, KuboCard.line(lower(activityProblem)),
                    actions));
            return;
        }
        if (activity == null) {
            return;
        }
        panelNote.setText(activity.source() == GitHubService.Source.THIS_COMPUTER ? "read with gh on this computer"
                : "read with gh on the server");
        if (activity.items().isEmpty()) {
            panelBody.getChildren().add(headline(Glyph.Kind.CHECK, KuboCard.GREEN, switch (view) {
                case PULL_REQUESTS -> "no open pull request";
                case ISSUES -> "no open issue";
                case ACTIONS -> "no workflow run";
                case RELEASES -> "no release";
            }));
            return;
        }
        for (GitHubService.Item item : activity.items()) {
            panelBody.getChildren().add(itemRow(item));
        }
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
        Label state = KuboCard.pill(item.state().toLowerCase(Locale.ROOT).replace('_', ' '), colour);
        HBox row = new HBox(10, Glyph.of(icon(view), 14, KuboCard.terminal(colour)), words, state);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(5, 8, 5, 8));
        row.getStyleClass().add("kmenu-item");
        if (safeLink(item.url())) {
            row.setCursor(Cursor.HAND);
            com.kubo.ui.Tips.later(row, "open on github");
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
                trouble = failed.getMessage() == null ? "github did not answer" : failed.getMessage();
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
        act("asking " + (repo.upstream().isEmpty() ? "the remote" : repo.upstream().split("/")[0])
                        + " for new commits", watch -> git.fetch(repo.path(), repo.owner(), watch),
                "fetched: the counts are up to date", true);
    }

    private void pull() {
        act("pulling " + repo.behind() + (repo.behind() == 1 ? " commit" : " commits"),
                watch -> git.pull(repo.path(), repo.owner(), watch), "pulled: the files are the new ones", true);
    }

    private void stash() {
        act("putting the changes aside", watch -> git.stash(repo.path(), repo.owner()),
                "the changes are put aside: bring them back once you have pulled", false);
    }

    private void unstash() {
        act("bringing the changes back", watch -> git.unstash(repo.path(), repo.owner()),
                "the changes are back", false);
    }

    private void switchTo(String branch) {
        act("switching to " + branch, watch -> git.switchTo(repo.path(), repo.owner(), branch),
                "on " + branch + " now", false);
    }

    /**
     * Runs one action on the repository picked, shows what git prints while it runs, then reads the repository
     * again so every count on screen is the new one.
     */
    private void act(String doing, java.util.function.Function<Consumer<String>, CommandEntry> action, String done,
                     boolean watched) {
        if (acting || repo == null || git == null) {
            return;
        }
        acting = true;
        actingWords = doing;
        actionNote = "";
        offerFollowUp = false;
        live.clear();
        begin(doing);
        drawDetail();
        drawPanel();
        String path = repo.path();
        String owner = repo.owner();
        boolean pulling = doing.startsWith("pulling");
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
        if (path.equals(pickedPath)) {
            read(path, owner);
        }
        drawDetail();
    }

    private void liveLine(String line) {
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
        String text = why == null ? "" : why;
        if (text.contains("Not possible to fast-forward") || text.contains("diverge")) {
            return "the server and github both have new commits. kubo only fast-forwards: merge them in the shell";
        }
        if (text.contains("would be overwritten") || text.contains("commit your changes or stash")) {
            return "a file changed here is changed on github too: put the changes aside, pull, then bring them back";
        }
        if (text.contains("no tracking information") || text.contains("There is no tracking")) {
            return "this branch follows nothing, so a pull has nowhere to come from";
        }
        if (text.contains("Permission denied (publickey)") || text.contains("Could not read from remote")
                || text.contains("could not read Username") || text.contains("Authentication failed")
                || text.contains("Repository not found")) {
            return "github did not let the server in. a private repository needs a key: give it one";
        }
        if (text.contains("dubious ownership")) {
            return "this folder belongs to " + (owner == null || owner.isEmpty() ? "another account" : owner)
                    + ": turn root on so kubo works in it as its owner";
        }
        if (text.contains("Permission denied") || text.contains("unable to create") || text.contains("insufficient "
                + "permission")) {
            return "the account cannot write in this folder: turn root on so kubo works as its owner";
        }
        if (text.contains("runuser")) {
            return "this server has no runuser, so kubo cannot work as another account here";
        }
        return lower(text);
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
        actingWords = "making a key on the server for " + name;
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
            Platform.runLater(() -> finish(path, owner, entry, null, "the repository pulls with its own key now",
                    false));
        });
    }

    /** gh could not add the key: the key itself, to paste on github, and the step after. */
    private void showKeyCard(String name, String path, String owner, String publicKey, String why) {
        KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.VIOLET, "a key for " + name,
                "paste it on github as a deploy key", this::hideOverlay);
        card.setPrefWidth(580);
        Label said = KuboCard.line("gh could not add it here (" + lower(why == null ? "no answer" : why) + ").");
        said.setStyle("-fx-text-fill: " + KuboCard.hex(KuboCard.AMBER) + ";");
        Label key = KuboCard.mono(publicKey);
        key.setWrapText(true);
        card.add(said);
        card.add(KuboCard.block(KuboCard.VIOLET, key));
        HBox buttons = new HBox(10, KuboCard.small("copy the key", () -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(publicKey);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            card.say(KuboCard.Tone.DONE, "the key is copied");
        }), KuboCard.smallQuiet("open the deploy keys page", () ->
                hands.browse("https://github.com/" + name + "/settings/keys/new")));
        card.add(buttons);
        card.secondary("cancel", this::hideOverlay);
        card.primary("it is on github", () -> {
            hideOverlay();
            act("pointing the repository at github over ssh", watch -> git.useKey(path, name, owner),
                    "the repository pulls with its own key now", false);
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
                PathPicker picker = new PathPicker("where it goes", PathKind.FOLDER, hands.folders(), start,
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
        showOverlay(card);
    }

    /** A folder typed or walked to, opened as a repository. */
    private void askPath() {
        KuboCard card = new KuboCard(Glyph.Kind.FOLDER, KuboCard.CYAN, "open a folder",
                "a repository kubo did not find on its own", this::hideOverlay);
        card.setPrefWidth(520);
        KuboCard.Field path = KuboCard.Field.text("folder on the server", "/srv/app", pickedPath == null ? ""
                : pickedPath);
        Button browse = KuboCard.small("browse", () -> {
            PathPicker picker = new PathPicker("the repository", PathKind.FOLDER, hands.folders(),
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
                path.say("a full path, such as /srv/app", false);
                return;
            }
            hideOverlay();
            open(typed.length() > 1 && typed.endsWith("/") ? typed.substring(0, typed.length() - 1) : typed);
        };
        if (path.input() instanceof TextField field) {
            field.setOnAction(event -> go.run());
        }
        card.secondary("cancel", this::hideOverlay);
        card.primary("open", go);
        showOverlay(card);
        Platform.runLater(() -> path.input().requestFocus());
    }

    private void showOverlay(Region card) {
        hideOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        overlay.setPadding(new Insets(24));
        getChildren().add(overlay);
    }

    private void hideOverlay() {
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
        topOverlay.setPadding(new Insets(24));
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
    }

    private void end() {
        busy = Math.max(0, busy - 1);
        if (busy == 0) {
            working.setRunning(false);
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
            tally.setText(page == null ? "" : page.repositories().size() + " on page " + page.number());
        } else {
            long behind = found.stream().filter(summary -> summary.behind() > 0).count();
            tally.setText(found.isEmpty() ? "" : found.size() + " repositories" + (behind == 0 ? ""
                    : "  ·  " + behind + " can pull"));
        }
        countFact.setText(found.isEmpty() ? "" : found.size() + " on the server");
        leftTile.setTag(mode == Mode.ACCOUNT ? page == null ? "" : String.valueOf(page.repositories().size())
                : found.isEmpty() ? "" : String.valueOf(found.size()));
    }

    // Rows

    /** One repository on the server: its sign in the colour of what it needs, where it is, and how far it is. */
    private final class RepoRow extends ListCell<Git.Summary> {

        RepoRow() {
            getStyleClass().add("redis-row");
        }

        @Override
        protected void updateItem(Git.Summary summary, boolean empty) {
            super.updateItem(summary, empty);
            setText(null);
            if (empty || summary == null) {
                setGraphic(null);
                return;
            }
            Color colour = colour(summary.state());
            Label name = new Label(summary.name());
            name.getStyleClass().add("kaddress");
            boolean other = git != null && !summary.owner().isEmpty() && !summary.owner().equals(git.me());
            Label where = new Label(summary.path() + (other ? "  ·  " + summary.owner() : ""));
            where.getStyleClass().add("redis-row-ttl");
            VBox words = new VBox(1, name, where);
            words.setMinWidth(160);
            HBox.setHgrow(words, Priority.ALWAYS);
            words.setMaxWidth(Double.MAX_VALUE);

            Label branch = KuboCard.pill(summary.branch().isEmpty() ? "detached" : summary.branch(),
                    summary.branch().isEmpty() ? KuboCard.AMBER : KuboCard.GREY);
            branch.setMaxWidth(150);
            Label moves = new Label(moves(summary));
            moves.getStyleClass().add("redis-row-ttl");
            moves.setStyle("-fx-text-fill: " + KuboCard.hex(summary.behind() > 0 ? KuboCard.CYAN
                    : summary.ahead() > 0 ? KuboCard.VIOLET : FAINT) + ";");
            moves.setMinWidth(64);
            Label changed = new Label(summary.conflicts() > 0 ? summary.conflicts() + " in conflict"
                    : summary.changes() > 0 ? summary.changes() + " changed" : "");
            changed.getStyleClass().add("redis-row-ttl");
            changed.setStyle("-fx-text-fill: " + KuboCard.hex(summary.conflicts() > 0 ? KuboCard.RED
                    : KuboCard.AMBER) + ";");
            changed.setMinWidth(84);
            Label age = new Label(Git.age(summary.last(), now));
            age.getStyleClass().add("redis-row-ttl");
            age.setMinWidth(82);
            HBox row = new HBox(14, Glyph.of(Glyph.Kind.BRANCH, 16, KuboCard.terminal(colour)), words, branch, moves, changed, age);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(0, 4, 0, 4));
            setGraphic(row);
        }
    }

    /** One repository of the account: private or public, what it is, and whether the server has it already. */
    private final class MineRow extends ListCell<GitHubService.Repository> {

        MineRow() {
            getStyleClass().add("redis-row");
        }

        @Override
        protected void updateItem(GitHubService.Repository one, boolean empty) {
            super.updateItem(one, empty);
            setText(null);
            if (empty || one == null) {
                setGraphic(null);
                return;
            }
            Color colour = one.archived() ? KuboCard.GREY : one.privateRepository() ? KuboCard.VIOLET : KuboCard.CYAN;
            Label name = new Label(one.name());
            name.getStyleClass().add("kaddress");
            Label about = new Label(one.description().isBlank() ? one.privateRepository() ? "private" : "public"
                    : one.description());
            about.getStyleClass().add("redis-row-ttl");
            VBox words = new VBox(1, name, about);
            words.setMinWidth(160);
            HBox.setHgrow(words, Priority.ALWAYS);
            words.setMaxWidth(Double.MAX_VALUE);
            HBox row = new HBox(14, Glyph.of(one.privateRepository() ? Glyph.Kind.LOCK : Glyph.Kind.GLOBE, 15,
                    KuboCard.terminal(colour)), words);
            boolean here = found.stream().anyMatch(summary -> summary.github().equalsIgnoreCase(one.name()));
            if (here) {
                row.getChildren().add(KuboCard.pill("on the server", KuboCard.GREEN));
            }
            Label language = new Label(one.language().toLowerCase(Locale.ROOT));
            language.getStyleClass().add("redis-row-ttl");
            language.setMinWidth(76);
            Label age = new Label(Git.age(one.pushed(), now));
            age.getStyleClass().add("redis-row-ttl");
            age.setMinWidth(82);
            row.getChildren().addAll(language, age);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(0, 4, 0, 4));
            setGraphic(row);
        }
    }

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

    private static Color colour(Git.Kind kind) {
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

    private static String moves(Git.Summary summary) {
        if (summary.upstream().isEmpty()) {
            return "no upstream";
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
            if (view != value) {
                view = value;
                drawPanel();
            }
        });
        return button;
    }

    static HBox head(Color colour, String name, String state) {
        Region square = new Region();
        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        square.setStyle("-fx-background-color: " + KuboCard.hex(colour) + ";");
        Label title = new Label(name);
        title.getStyleClass().add("kpanel-name");
        title.setMinWidth(0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label word = new Label("●  " + state);
        word.getStyleClass().add("home-muted");
        word.setMinWidth(Region.USE_PREF_SIZE);
        word.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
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
            text.setStyle("-fx-text-fill: " + KuboCard.hex(colour) + ";");
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(10, name, text);
        row.getChildren().addAll(after);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    static Button action(String text, String style, Runnable run) {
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
        list.getSelectionModel().clearSelection();
        if (picked != null) {
            pickedPath = picked.path();
            for (Git.Summary summary : found) {
                if (summary.path().equals(picked.path())) {
                    list.getSelectionModel().select(summary);
                }
            }
            showRepository(picked);
        }
        if (file != null) {
            diffFile = file;
            diffText = diff;
        }
        if (listing != null && picked != null) {
            activityFor = picked.github();
            activityView = view;
            activity = listing;
        }
        panel = Panel.valueOf(panelName);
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
