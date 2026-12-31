package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.github.GitCommands;
import com.kubo.github.GitGraph;
import com.kubo.github.GitService;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.OverrunStyle;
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
import javafx.scene.shape.Circle;
import javafx.scene.shape.StrokeLineCap;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The history of a repository drawn as a graph: one coloured lane for each line of history, curves where branches
 * leave and meet, a dot for every commit with the branches and tags on it, and who wrote it.
 *
 * <p>The dots also say where the server stands: the ring is the commit checked out, a hollow dot is a commit the
 * server does not have yet, a violet ring is one it has and the remote does not. Picking a row opens the commit on
 * the right: its whole message, the files it changed with their lines added and taken out, and the diff of a file
 * in place under it.
 */
final class GraphScreen extends HBox {

    private static final double ROW = 30;
    private static final double LANE = 17;
    private static final int MOST_LANES = 16;
    private static final Color GROUND = Color.web("#06060b");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy  HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    /** The colours of the lanes, in the order lanes open. */
    static final Color[] LANES = {
            Color.web("#35e8ff"), Color.web("#b58cff"), Color.web("#35e0a1"), Color.web("#ffb347"),
            Color.web("#ff6fae"), Color.web("#6f9bff"), Color.web("#f5e663"), Color.web("#ff8a5c")};

    private final GitService git;
    private final Executor worker;
    private final Consumer<String> browse;
    private final Runnable back;

    private final ObservableList<GitGraph.Row> rows = FXCollections.observableArrayList();
    private final ListView<GitGraph.Row> list = new ListView<>(rows);
    private final ToggleGroup scopeGroup = new ToggleGroup();
    private final ToggleButton allView = scope(t("all branches"), true);
    private final ToggleButton headView = scope(t("this branch"), false);
    private final TextField search = new TextField();
    private final Pulse working = new Pulse();
    private final Label count = new Label();
    private final Label graphHead = new Label(t("graph"));
    private final VBox detail = new VBox(9);
    private final Tile graphTile;
    private final Tile commitTile;

    private Git.Repository repo;
    private boolean all = true;
    private int lanesWide = 1;
    private String headHash;
    private Set<String> inHead = Set.of();
    private Set<String> inUpstream = Set.of();
    private boolean hasUpstream;
    private long generation;

    private String pickedHash;
    private Git.CommitDetail picked;
    private boolean detailLoading;
    private String detailProblem;
    private String diffFile;
    private String diffText;
    private boolean diffLoading;

    /**
     * @param git  null only in the previews
     * @param back takes the screen back to the repositories
     */
    GraphScreen(GitService git, Executor worker, Consumer<String> browse, Runnable back) {
        super(18);
        this.git = git;
        this.worker = worker;
        this.browse = browse;
        this.back = back;
        getStyleClass().addAll("home-body", "tiles");

        search.getStyleClass().add("kfind");
        search.setPromptText(t("filter"));
        search.setPrefColumnCount(22);
        search.setMinWidth(230);
        search.textProperty().addListener((observable, before, text) -> list.refresh());
        working.setRunning(false);
        count.getStyleClass().add("home-muted");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox tools = new HBox(10, GitHubScope.action("← " + t("repositories"), null, back), allView, headView, gap, working,
                count, search);
        tools.setAlignment(Pos.CENTER_LEFT);

        graphHead.getStyleClass().add("fetch-key");
        Label message = columnHead(t("message"));
        HBox.setHgrow(message, Priority.ALWAYS);
        message.setMaxWidth(Double.MAX_VALUE);
        HBox heads = new HBox(10, graphHead, message, columnHead(t("author"), 150), columnHead(t("when"), 92),
                columnHead("commit", 62));
        // The rows' own padding and the scroll bar beside them, so each title sits over its column.
        heads.setPadding(new Insets(0, 22, 0, 2));
        heads.setAlignment(Pos.CENTER_LEFT);

        list.getStyleClass().add("redis-list");
        list.setFixedCellSize(ROW);
        list.setCellFactory(view -> new GraphCell());
        list.setPlaceholder(GitHubScope.muted(t("no commit")));
        list.getSelectionModel().selectedItemProperty().addListener((observable, before, chosen) -> {
            if (chosen != null && !chosen.commit().hash().equals(pickedHash)) {
                pick(chosen.commit().hash());
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);

        VBox left = new VBox(12, tools, heads, list, legend());
        graphTile = new Tile("graph", left).accent("tile-cyan");
        graphTile.setMinWidth(560);
        HBox.setHgrow(graphTile, Priority.ALWAYS);

        detail.setMinWidth(0);
        commitTile = new Tile("commit", GitHubScope.scroll(detail)).accent("tile-violet");
        commitTile.setMinWidth(360);
        commitTile.setPrefWidth(440);
        commitTile.setMaxWidth(480);
        getChildren().addAll(graphTile, commitTile);
        drawDetail();
    }

    // Loading

    /** Shows the history of a repository, read again from the server. */
    void show(Git.Repository repository) {
        boolean same = repo != null && repository != null && repo.path().equals(repository.path());
        repo = repository;
        if (!same) {
            pickedHash = null;
            picked = null;
        }
        load();
    }

    private void load() {
        if (repo == null) {
            rows.clear();
            drawDetail();
            return;
        }
        graphTile.setTitle(t("graph") + "  ·  " + name(repo.path()));
        if (git == null) {
            return;
        }
        long asked = ++generation;
        String path = repo.path();
        String owner = repo.owner();
        boolean wanted = all;
        working.setText("reading the history");
        working.setRunning(true);
        worker.execute(() -> {
            List<Git.GraphCommit> commits;
            try {
                commits = git.graph(path, owner, wanted);
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    if (asked == generation) {
                        working.setRunning(false);
                        count.setText("failed: " + failed.getMessage());
                    }
                });
                return;
            }
            Platform.runLater(() -> {
                if (asked == generation) {
                    working.setRunning(false);
                    showCommits(commits);
                }
            });
        });
    }

    private void showCommits(List<Git.GraphCommit> commits) {
        List<GitGraph.Row> laid = GitGraph.layout(commits);
        lanesWide = Math.max(1, Math.min(MOST_LANES, laid.stream().mapToInt(GitGraph.Row::width).max().orElse(1)));
        graphHead.setMinWidth(graphWidth());
        graphHead.setPrefWidth(graphWidth());
        headHash = null;
        String upstreamHash = null;
        for (Git.GraphCommit commit : commits) {
            for (Git.Ref ref : commit.refs()) {
                if (ref.head() && headHash == null) {
                    headHash = commit.hash();
                }
                if (ref.kind() == Git.RefKind.REMOTE && repo != null && ref.name().equals(repo.upstream())) {
                    upstreamHash = commit.hash();
                }
            }
        }
        if (headHash == null && repo != null && !repo.head().isEmpty()) {
            for (Git.GraphCommit commit : commits) {
                if (commit.hash().startsWith(repo.head())) {
                    headHash = commit.hash();
                    break;
                }
            }
        }
        hasUpstream = upstreamHash != null;
        inHead = GitGraph.reachable(commits, headHash);
        inUpstream = GitGraph.reachable(commits, upstreamHash);
        rows.setAll(laid);
        int lanes = laid.stream().mapToInt(GitGraph.Row::width).max().orElse(0);
        count.setText((commits.size() >= GitCommands.GRAPH_COMMITS ? t("the last {0} commits", commits.size())
                : commits.size() == 1 ? t("1 commit") : t("{0} commits", commits.size())) + "  ·  "
                + (lanes == 1 ? t("1 line") : t("{0} lines", lanes)));
        String chosen = pickedHash != null ? pickedHash : headHash;
        for (int i = 0; i < laid.size(); i++) {
            if (laid.get(i).commit().hash().equals(chosen)) {
                list.getSelectionModel().select(i);
                list.scrollTo(Math.max(0, i - 3));
                break;
            }
        }
        if (list.getSelectionModel().isEmpty() && !laid.isEmpty()) {
            list.getSelectionModel().select(0);
        }
    }

    private void pick(String hash) {
        pickedHash = hash;
        picked = null;
        detailProblem = null;
        diffFile = null;
        diffText = null;
        if (git == null || repo == null) {
            drawDetail();
            return;
        }
        detailLoading = true;
        drawDetail();
        String path = repo.path();
        String owner = repo.owner();
        worker.execute(() -> {
            Git.CommitDetail read = null;
            String trouble = null;
            try {
                read = git.commit(path, owner, hash);
                if (read == null) {
                    trouble = t("unknown commit");
                }
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            Git.CommitDetail answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                if (hash.equals(pickedHash)) {
                    detailLoading = false;
                    picked = answer;
                    detailProblem = said;
                    drawDetail();
                }
            });
        });
    }

    private void loadDiff(Git.FileStat file) {
        if (file.file().equals(diffFile)) {
            diffFile = null;
            drawDetail();
            return;
        }
        diffFile = file.file();
        diffText = null;
        if (git == null || repo == null || picked == null) {
            drawDetail();
            return;
        }
        diffLoading = true;
        drawDetail();
        String path = repo.path();
        String owner = repo.owner();
        String hash = picked.hash();
        worker.execute(() -> {
            String text;
            try {
                text = git.commitDiff(path, owner, hash, file.file());
            } catch (RuntimeException failed) {
                text = "fatal: " + failed.getMessage();
            }
            String read = text;
            Platform.runLater(() -> {
                if (file.file().equals(diffFile) && picked != null && hash.equals(picked.hash())) {
                    diffLoading = false;
                    diffText = read;
                    drawDetail();
                }
            });
        });
    }

    // The commit picked

    private void drawDetail() {
        detail.getChildren().clear();
        if (pickedHash == null) {
            commitTile.setTag("");
            return;
        }
        GitGraph.Row row = rowOf(pickedHash);
        Color colour = row == null ? KuboCard.GREY : lane(row.lane());
        Label hash = KuboCard.pill(pickedHash.substring(0, Math.min(7, pickedHash.length())), colour);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label where = new Label("●  " + where(pickedHash));
        where.getStyleClass().add("home-muted");
        Worn.style(where, "-fx-text-fill: " + KuboCard.hex(whereColour(pickedHash)) + ";");
        where.setMinWidth(Region.USE_PREF_SIZE);
        HBox head = new HBox(10, Glyph.of(Glyph.Kind.COMMIT, 16, colour), hash, gap, where);
        head.setAlignment(Pos.CENTER_LEFT);
        detail.getChildren().add(head);
        commitTile.setTag(row != null && row.commit().merge() ? t("merge") : "");

        if (row != null) {
            Label subject = new Label(row.commit().subject());
            subject.getStyleClass().add("kpanel-name");
            subject.setWrapText(true);
            subject.setMinHeight(Region.USE_PREF_SIZE);
            detail.getChildren().add(subject);
        }
        if (detailLoading) {
            detail.getChildren().add(Pulse.waiting(t("reading")));
            return;
        }
        if (detailProblem != null) {
            detail.getChildren().add(GitHubScope.muted(GitHubScope.lower(detailProblem)));
            return;
        }
        if (picked == null) {
            if (row != null) {
                detail.getChildren().add(fact(t("author"), authorBox(row.commit().author())));
                detail.getChildren().add(GitHubScope.fact(t("when"), when(row.commit().when()), null));
            }
            return;
        }
        if (!picked.body().isEmpty()) {
            Label body = KuboCard.line(picked.body());
            body.setMinHeight(Region.USE_PREF_SIZE);
            detail.getChildren().add(KuboCard.block(KuboCard.GREY, body));
        }
        detail.getChildren().add(fact(t("author"), authorBox(picked.author())));
        detail.getChildren().add(GitHubScope.fact(t("when"), when(picked.when()), null));
        if (!picked.parents().isEmpty()) {
            HBox parents = new HBox(8);
            parents.setAlignment(Pos.CENTER_LEFT);
            for (String parent : picked.parents()) {
                parents.getChildren().add(KuboCard.smallQuiet(parent.substring(0, Math.min(7, parent.length())),
                        () -> select(parent)));
            }
            detail.getChildren().add(fact(picked.parents().size() > 1 ? t("parents") : t("parent"), parents));
        }
        if (row != null && !row.commit().refs().isEmpty()) {
            FlowPane names = new FlowPane(6, 6);
            row.commit().refs().forEach(ref -> names.getChildren().add(refPill(ref)));
            detail.getChildren().add(fact(t("names"), names));
        }

        detail.getChildren().add(GitHubScope.rule());
        int added = picked.files().stream().filter(file -> !file.binary()).mapToInt(Git.FileStat::added).sum();
        int deleted = picked.files().stream().filter(file -> !file.binary()).mapToInt(Git.FileStat::deleted).sum();
        Label filesHead = new Label(picked.files().size() == 1 ? t("1 file changed")
                : t("{0} files changed", picked.files().size()));
        filesHead.getStyleClass().add("ktile-title");
        Label plus = new Label("+" + added);
        plus.getStyleClass().add("mono");
        Worn.style(plus, "-fx-text-fill: #35e0a1;");
        Label minus = new Label("−" + deleted);
        minus.getStyleClass().add("mono");
        Worn.style(minus, "-fx-text-fill: #ff5a6e;");
        Region filesGap = new Region();
        HBox.setHgrow(filesGap, Priority.ALWAYS);
        HBox filesLine = new HBox(10, filesHead, filesGap, plus, minus);
        filesLine.setAlignment(Pos.CENTER_LEFT);
        detail.getChildren().add(filesLine);
        int most = Math.max(1, picked.files().stream().filter(file -> !file.binary())
                .mapToInt(file -> file.added() + file.deleted()).max().orElse(1));
        for (Git.FileStat file : picked.files()) {
            detail.getChildren().add(fileRow(file, most));
            if (file.file().equals(diffFile)) {
                VBox box = new VBox(1);
                box.setPadding(new Insets(8, 10, 8, 10));
                Worn.style(box, "-fx-background-color: #08080d; -fx-border-color: #262633; -fx-border-width: 1;");
                box.getChildren().add(diffLoading || diffText == null ? Pulse.waiting(t("reading"))
                        : GitHubScope.diffLines(diffText));
                detail.getChildren().add(box);
            }
        }
        if (picked.files().isEmpty()) {
            detail.getChildren().add(GitHubScope.muted(t("no file changed")));
        }

        detail.getChildren().add(GitHubScope.rule());
        HBox actions = new HBox(14, GitHubScope.action(t("copy the hash"), null, () -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(picked.hash());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
        }));
        if (repo != null && !repo.github().isEmpty()) {
            actions.getChildren().add(GitHubScope.action("github", null, () ->
                    browse.accept("https://github.com/" + repo.github() + "/commit/" + picked.hash())));
        }
        actions.setAlignment(Pos.CENTER_LEFT);
        detail.getChildren().add(actions);
    }

    /** One file of the commit: its name, a bar of what it gained and lost, and the counts. */
    private Node fileRow(Git.FileStat file, int most) {
        Label name = new Label(file.shown());
        name.getStyleClass().add("fetch-value");
        name.setMinWidth(0);
        name.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        HBox.setHgrow(name, Priority.ALWAYS);
        name.setMaxWidth(Double.MAX_VALUE);
        Node bar;
        Label counts;
        if (file.binary()) {
            bar = new Region();
            counts = new Label(t("binary"));
        } else {
            double width = 56;
            double share = (file.added() + file.deleted()) / (double) most;
            double total = Math.max(3, width * share);
            double green = file.added() + file.deleted() == 0 ? 0 : total * file.added() / (file.added()
                    + file.deleted());
            Region gained = segment(green, "#35e0a1");
            Region lost = segment(total - green, "#ff5a6e");
            Region track = new Region();
            track.getStyleClass().add("kmeter-track");
            track.setMinSize(width, 5);
            track.setMaxSize(width, 5);
            HBox fill = new HBox(gained, lost);
            fill.setMaxSize(total, 5);
            StackPane stack = new StackPane(track, fill);
            StackPane.setAlignment(fill, Pos.CENTER_LEFT);
            stack.setMinWidth(width);
            stack.setMaxWidth(width);
            bar = stack;
            counts = new Label("+" + file.added() + " −" + file.deleted());
        }
        counts.getStyleClass().add("redis-row-ttl");
        counts.setMinWidth(70);
        counts.setAlignment(Pos.CENTER_RIGHT);
        HBox row = new HBox(10, Glyph.of(Glyph.Kind.FILE, 13, file.file().equals(diffFile) ? KuboCard.CYAN
                : KuboCard.GREY), name, bar, counts);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(4, 8, 4, 8));
        row.getStyleClass().add("kmenu-item");
        if (file.file().equals(diffFile)) {
            Worn.style(row, "-fx-background-color: rgba(53, 232, 255, 0.08);");
        }
        row.setCursor(Cursor.HAND);
        row.setOnMouseClicked(event -> loadDiff(file));
        return row;
    }

    private static Region segment(double width, String colour) {
        Region part = new Region();
        part.setMinSize(width, 5);
        part.setMaxSize(width, 5);
        Worn.style(part, "-fx-background-color: " + colour + ";");
        return part;
    }

    private void select(String hash) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).commit().hash().equals(hash)) {
                list.getSelectionModel().select(i);
                list.scrollTo(Math.max(0, i - 3));
                return;
            }
        }
        pick(hash);
    }

    private GitGraph.Row rowOf(String hash) {
        for (GitGraph.Row row : rows) {
            if (row.commit().hash().equals(hash)) {
                return row;
            }
        }
        return null;
    }

    /** Where a commit stands for the server: checked out, still to pull, not pushed, or only elsewhere. */
    private String where(String hash) {
        if (hash.equals(headHash)) {
            return hasUpstream && !inUpstream.contains(hash) ? t("here, not pushed") : t("here");
        }
        if (inHead.contains(hash)) {
            return hasUpstream && !inUpstream.contains(hash) ? t("not pushed") : t("in this branch");
        }
        if (inUpstream.contains(hash)) {
            return t("to pull");
        }
        return t("on another branch");
    }

    private Color whereColour(String hash) {
        String said = where(hash);
        return said.startsWith(t("here")) ? KuboCard.GREEN : said.equals(t("not pushed")) ? KuboCard.VIOLET
                : said.equals(t("to pull")) ? KuboCard.CYAN : KuboCard.GREY;
    }

    // Rows

    /** One commit: its piece of the graph, its names and subject, who wrote it, when, and its hash. */
    private final class GraphCell extends ListCell<GitGraph.Row> {

        private final Canvas canvas = new Canvas(LANE, ROW);

        GraphCell() {
            getStyleClass().add("redis-row");
            Worn.style(this, "-fx-padding: 0 6 0 0;");
            Worn.still(canvas, brush -> {
                if (getItem() != null && !isEmpty()) {
                    paint(brush, getItem());
                }
            });
        }

        @Override
        protected void updateItem(GitGraph.Row row, boolean empty) {
            super.updateItem(row, empty);
            setText(null);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            canvas.setWidth(graphWidth());
            paint(Brush.of(canvas), row);

            Git.GraphCommit commit = row.commit();
            HBox message = new HBox(6);
            message.setAlignment(Pos.CENTER_LEFT);
            message.setMinWidth(0);
            int shown = 0;
            for (Git.Ref ref : commit.refs()) {
                if (shown++ == 3) {
                    Label more = KuboCard.pill("+" + (commit.refs().size() - 3), KuboCard.GREY);
                    message.getChildren().add(more);
                    break;
                }
                message.getChildren().add(refPill(ref));
            }
            Label subject = new Label(commit.subject());
            subject.getStyleClass().add(commit.hash().equals(headHash) ? "redis-row-name" : "fetch-value");
            subject.setMinWidth(0);
            Worn.style(subject, commit.merge() ? "-fx-text-fill: #8a8ca0;" : "");
            message.getChildren().add(subject);
            HBox.setHgrow(message, Priority.ALWAYS);
            message.setMaxWidth(Double.MAX_VALUE);

            HBox author = authorBox(commit.author());
            author.setMinWidth(150);
            author.setPrefWidth(150);
            author.setMaxWidth(150);
            Label when = new Label(Git.age(commit.when(), Instant.now()));
            when.getStyleClass().add("redis-row-ttl");
            when.setMinWidth(92);
            when.setPrefWidth(92);
            Label hash = new Label(commit.shortHash());
            hash.getStyleClass().add("redis-row-ttl");
            Worn.style(hash, "-fx-font-size: 10.5px;");
            hash.setMinWidth(62);

            HBox words = new HBox(10, message, author, when, hash);
            words.setAlignment(Pos.CENTER_LEFT);
            HBox.setHgrow(words, Priority.ALWAYS);
            words.setOpacity(matches(commit) ? 1 : 0.25);
            HBox line = new HBox(10, canvas, words);
            line.setAlignment(Pos.CENTER_LEFT);
            line.setMinHeight(ROW);
            line.setMaxHeight(ROW);
            // Takes the width of the row and no more: a long subject is cut, the columns after it stay.
            line.setMinWidth(0);
            line.setPrefWidth(0);
            line.setMaxWidth(Double.MAX_VALUE);
            words.setMinWidth(0);
            message.setPrefWidth(0);
            setGraphic(line);
        }
    }

    /** Draws one row of the graph: the lines through it, into its commit and out of it, then the commit's dot. */
    private void paint(Brush g, GitGraph.Row row) {
        double width = graphWidth();
        g.setFill(Color.TRANSPARENT);
        g.clearRect(0, 0, width, ROW);
        double middle = ROW / 2;
        double node = x(row.lane());
        g.setLineCap(StrokeLineCap.ROUND);
        g.setLineWidth(2);
        for (int lane : row.through()) {
            g.setStroke(lane(lane).deriveColor(0, 1, 1, 0.85));
            g.strokeLine(x(lane), 0, x(lane), ROW);
        }
        for (int lane : row.into()) {
            g.setStroke(lane(lane));
            curve(g, x(lane), -0.5, node, middle);
        }
        for (int lane : row.out()) {
            g.setStroke(lane(lane));
            curve(g, node, middle, x(lane), ROW + 0.5);
        }

        String hash = row.commit().hash();
        Color colour = lane(row.lane());
        boolean here = hash.equals(headHash);
        boolean mine = inHead.contains(hash);
        boolean notPushed = mine && hasUpstream && !inUpstream.contains(hash);
        g.setLineDashes();
        // Drawn as fine as a letter: one made of dots or of characters would fall to pieces at this size.
        g.save();
        g.fine();
        if (here) {
            g.setFill(colour.deriveColor(0, 1, 1, 0.18));
            g.fillOval(node - 11, middle - 11, 22, 22);
            g.setFill(GROUND);
            g.fillOval(node - 7, middle - 7, 14, 14);
            g.setStroke(colour);
            g.setLineWidth(2.2);
            g.strokeOval(node - 7, middle - 7, 14, 14);
            g.setFill(colour);
            g.fillOval(node - 3.5, middle - 3.5, 7, 7);
        } else if (!mine) {
            // A commit the checked out branch does not have: drawn hollow, dashed when it is coming with a pull.
            g.setFill(GROUND);
            g.fillOval(node - 5, middle - 5, 10, 10);
            g.setStroke(colour);
            g.setLineWidth(1.8);
            if (inUpstream.contains(hash)) {
                coming(g, 2.2);
            }
            g.strokeOval(node - 5, middle - 5, 10, 10);
            g.setLineDashes();
            g.setGlobalAlpha(1);
        } else {
            double radius = row.commit().merge() ? 3.6 : 5;
            g.setFill(GROUND);
            g.fillOval(node - radius - 1.5, middle - radius - 1.5, (radius + 1.5) * 2, (radius + 1.5) * 2);
            g.setFill(colour);
            g.fillOval(node - radius, middle - radius, radius * 2, radius * 2);
        }
        if (notPushed) {
            g.setStroke(KuboCard.VIOLET);
            g.setLineWidth(1.3);
            g.strokeOval(node - 9, middle - 9, 18, 18);
        }
        g.restore();
    }

    private static void curve(Brush g, double x1, double y1, double x2, double y2) {
        g.beginPath();
        g.moveTo(x1, y1);
        if (Math.abs(x1 - x2) < 0.5) {
            g.lineTo(x2, y2);
        } else {
            double turn = (y1 + y2) / 2;
            g.bezierCurveTo(x1, turn, x2, turn, x2, y2);
        }
        g.stroke();
    }

    /** The ring of what comes with a pull: dashed, or fainter where a ring this small has too few dots for that. */
    private static void coming(Brush g, double dash) {
        if (g.style().frame() == Style.Frame.DOTS) {
            g.setGlobalAlpha(0.5);
        } else {
            g.setLineDashes(dash, dash);
        }
    }

    private double x(int lane) {
        return 10 + Math.min(lane, MOST_LANES - 1) * LANE;
    }

    private double graphWidth() {
        return 20 + (lanesWide - 1) * LANE;
    }

    static Color lane(int lane) {
        return LANES[Math.floorMod(lane, LANES.length)];
    }

    // Small pieces

    /** A name on a commit: the branch checked out in green, the others in cyan, remotes grey, tags amber. */
    private static Label refPill(Git.Ref ref) {
        Color colour = switch (ref.kind()) {
            case LOCAL -> ref.head() ? KuboCard.GREEN : KuboCard.CYAN;
            case REMOTE -> KuboCard.GREY;
            case TAG -> KuboCard.AMBER;
            case HEAD -> KuboCard.RED;
        };
        Label pill = KuboCard.pill(ref.kind() == Git.RefKind.HEAD ? t("detached") : ref.name(), colour);
        pill.setGraphic(Glyph.of(ref.kind() == Git.RefKind.TAG ? Glyph.Kind.PACKAGE : Glyph.Kind.BRANCH, 10,
                colour));
        pill.setMinWidth(Region.USE_PREF_SIZE);
        return pill;
    }

    /** Who wrote it: a round mark with their initials in a colour of their own, then the name. */
    static HBox authorBox(String author) {
        String name = author == null || author.isBlank() ? "?" : author.strip();
        Color colour = LANES[Math.floorMod(name.toLowerCase(Locale.ROOT).hashCode(), LANES.length)];
        Circle disc = new Circle(9);
        Worn.style(disc, "-fx-fill: " + KuboCard.rgba(colour, 0.9) + ";");
        Label initials = new Label(initials(name));
        Worn.style(initials, "-fx-font-family: \"Consolas\"; -fx-font-size: 8.5px; -fx-font-weight: bold; "
                + "-fx-text-fill: #0a0a10;");
        StackPane mark = new StackPane(disc, initials);
        mark.setMinSize(18, 18);
        mark.setMaxSize(18, 18);
        Label words = new Label(name.toLowerCase(Locale.ROOT));
        words.getStyleClass().add("redis-row-ttl");
        Worn.style(words, "-fx-font-size: 10.5px; -fx-text-fill: #9a9caf;");
        words.setMinWidth(0);
        HBox box = new HBox(7, mark, words);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    static String initials(String name) {
        String[] parts = name.strip().split("[\\s._-]+");
        StringBuilder letters = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty() && Character.isLetterOrDigit(part.charAt(0))) {
                letters.append(Character.toUpperCase(part.charAt(0)));
            }
            if (letters.length() == 2) {
                break;
            }
        }
        return letters.isEmpty() ? "?" : letters.toString();
    }

    private boolean matches(Git.GraphCommit commit) {
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        if (text.isEmpty()) {
            return true;
        }
        return commit.subject().toLowerCase(Locale.ROOT).contains(text)
                || commit.author().toLowerCase(Locale.ROOT).contains(text) || commit.hash().startsWith(text)
                || commit.refs().stream().anyMatch(ref -> ref.name().toLowerCase(Locale.ROOT).contains(text));
    }

    private static String when(Instant when) {
        return when == null ? t("unknown") : Git.age(when, Instant.now()) + "  ·  " + DATE.format(when);
    }

    private static HBox fact(String key, Node value) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(80);
        HBox row = new HBox(10, name, value);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(value, Priority.ALWAYS);
        return row;
    }

    /** What the dots say, along the bottom of the graph. */
    private static HBox legend() {
        HBox box = new HBox(18,
                key(dot(true, false, false), t("checked out")),
                key(dot(false, false, false), t("in this branch")),
                key(dot(false, true, true), t("to pull")),
                key(dot(false, false, true), t("not pushed")),
                key(dot(false, true, false), t("on another branch")));
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static Canvas dot(boolean here, boolean hollow, boolean special) {
        return Worn.still(new Canvas(20, 20), g -> dot(g, here, hollow, special));
    }

    private static void dot(Brush g, boolean here, boolean hollow, boolean special) {
        Color colour = LANES[0];
        double c = 10;
        g.fine();
        if (here) {
            g.setStroke(colour);
            g.setLineWidth(2);
            g.strokeOval(c - 6, c - 6, 12, 12);
            g.setFill(colour);
            g.fillOval(c - 3, c - 3, 6, 6);
        } else if (hollow) {
            g.setStroke(colour);
            g.setLineWidth(1.6);
            if (special) {
                coming(g, 2);
            }
            g.strokeOval(c - 4.5, c - 4.5, 9, 9);
        } else {
            g.setFill(colour);
            g.fillOval(c - 4.5, c - 4.5, 9, 9);
            if (special) {
                g.setStroke(KuboCard.VIOLET);
                g.setLineWidth(1.2);
                g.strokeOval(c - 8, c - 8, 16, 16);
            }
        }
    }

    private static HBox key(Node mark, String words) {
        Label label = new Label(words);
        label.getStyleClass().add("redis-row-ttl");
        HBox box = new HBox(6, mark, label);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private static Label columnHead(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("fetch-key");
        return label;
    }

    private static Label columnHead(String text, double width) {
        Label label = columnHead(text);
        label.setMinWidth(width);
        label.setPrefWidth(width);
        return label;
    }

    private ToggleButton scope(String text, boolean everything) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().add("kfilter");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setToggleGroup(scopeGroup);
        button.setSelected(everything);
        button.setOnAction(event -> {
            if (!button.isSelected()) {
                button.setSelected(true);
            }
            if (all != everything) {
                all = everything;
                load();
            }
        });
        return button;
    }

    private static String name(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 || slash == path.length() - 1 ? path : path.substring(slash + 1);
    }

    // Previews

    /** Only for the previews: a history, one commit open, one of its files with its diff. */
    void showForPreview(Git.Repository repository, List<Git.GraphCommit> commits, String hash,
                        Git.CommitDetail commit, String file, String diff) {
        repo = repository;
        graphTile.setTitle(t("graph") + "  ·  " + name(repository.path()));
        pickedHash = hash;
        showCommits(commits);
        pickedHash = hash;
        picked = commit;
        detailLoading = false;
        diffFile = file;
        diffText = diff;
        drawDetail();
    }
}
