package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.github.FileChanges;
import com.kubo.github.FileStory;
import com.kubo.github.Git;
import com.kubo.github.GitService;
import com.kubo.github.GitWords;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import com.kubo.ui.github.GitHubScope;
import com.kubo.ui.github.GitHubWindow;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Beside the text of a file that belongs to a cloned repository: what changed in it since the last commit, each place with a way back,
 * what makes a commit of this file alone, and the commits that made it. A file in no repository never has it.
 */
final class FileGit extends VBox {

    /** The editor around it. */
    interface Host {
        String text();

        /** Lets the text be changed, then does this; nothing when the file can only be read. */
        void edit(Runnable then);

        void replace(String text);

        void goTo(int line);

        /** Writes the file when it has changes not saved, then does this. */
        void save(Runnable then);

        /** What is known of the file is another: its marks are drawn again. */
        void told();

        /** A commit was made: whoever shows the repository asks again. */
        void committed();
    }

    static final double WIDTH = ScriptPanel.WIDTH;
    private static final int LINES = 6;
    private static final int PLACES = 12;

    private final Host host;
    private final GitService git;
    private final String path;
    private final ExecutorService worker;
    private final VBox rows = new VBox(8);
    private final TextField message = new TextField();
    private final TextField author = new TextField();
    private final TextField email = new TextField();
    private final Button commit = KuboCard.small(t("commit this file"), this::commit);

    private FileStory story = FileStory.NONE;
    /** The file as it was committed; null when it never was. */
    private String before;
    private FileChanges changes = FileChanges.NONE;
    private Map<Integer, Git.Commit> written = Map.of();
    private boolean all;
    private boolean acting;
    private String note = "";
    private boolean bad;
    /** The commit whose change is shown, and that change once it is read. */
    private String opened = "";
    private String openedText;

    FileGit(Host host, GitService git, String path, ExecutorService worker) {
        this.host = host;
        this.git = git;
        this.path = path;
        this.worker = worker;
        getStyleClass().add("script-panel");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        for (TextField field : List.of(message, author, email)) {
            field.getStyleClass().add("kfind");
            field.setMinWidth(0);
            HBox.setHgrow(field, Priority.ALWAYS);
            field.textProperty().addListener((observable, was, now) -> ready());
            field.setOnAction(event -> commit());
        }
        message.setPromptText(t("what changed, in a few words"));
        author.setPromptText(t("your name"));
        email.setPromptText(t("your address"));
        commit.setMinWidth(Region.USE_PREF_SIZE);
        rows.setPadding(new Insets(14, 16, 18, 16));
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        getChildren().add(scroll);
        visibleProperty().addListener((observable, was, now) -> draw());
    }

    // What is known

    /** Asks git about the file, then who wrote its lines, which can take longer. */
    void ask() {
        away(() -> {
            FileStory read = git.about(path);
            boolean known = read.told() && !read.state().equals("??");
            Optional<String> text = known ? git.version(read.root(), read.owner(), "HEAD", read.file()) : Optional.empty();
            Platform.runLater(() -> show(read, text.orElse(null)));
            if (text.isPresent()) {
                Map<Integer, Git.Commit> lines = git.written(read.root(), read.owner(), read.file());
                Platform.runLater(() -> written(lines));
            }
        }, why -> com.kubo.ui.Missed.in(this, this::ask));
    }

    void show(FileStory read, String committed) {
        story = read;
        before = committed == null ? null : committed.replace("\r\n", "\n");
        textChanged();
        host.told();
    }

    void written(Map<Integer, Git.Commit> lines) {
        written = lines;
        host.told();
    }

    /** The file is in a repository, and git was not told to leave it alone. */
    boolean told() {
        return story.told();
    }

    /** The text is another: compared again with what was committed. */
    void textChanged() {
        changes = before == null ? FileChanges.NONE : FileChanges.of(before, host.text());
        draw();
    }

    FileChanges changes() {
        return changes;
    }

    /** What the button that opens this says: how much changed since the last commit. */
    String summary() {
        if (before == null) {
            return "git  " + t("new");
        }
        return changes.hunks().isEmpty() ? "git" : "git  +" + changes.added() + " \u2212" + changes.removed();
    }

    /** Who wrote this line, null when nothing is known of it. */
    String wrote(int line) {
        if (before == null || written.isEmpty()) {
            return null;
        }
        Git.Commit whose = written.get(changes.was(line));
        return changes.was(line) == 0 ? t("not committed") : whose == null ? null : said(whose) + "  ·  " + whose.subject();
    }

    /** Opens the commit that wrote this line. */
    void openWriterOf(int line) {
        Git.Commit whose = written.get(changes.was(line));
        if (whose != null) {
            story.past().stream().filter(past -> past.commit().hash().startsWith(whose.hash()) || whose.hash().startsWith(past.commit().hash()))
                    .findFirst().filter(past -> !past.commit().hash().equals(opened)).ifPresent(this::open);
        }
    }

    private static String said(Git.Commit commit) {
        return commit.author() + "  ·  " + Parts.ago(commit.when());
    }

    // The side

    private void draw() {
        if (!isVisible() || !story.told()) {
            return;
        }
        List<Node> its = new ArrayList<>();
        Label name = new Label(story.github().isEmpty() ? story.root().substring(story.root().lastIndexOf('/') + 1) : story.github());
        name.getStyleClass().add("script-strong");
        name.setMinWidth(0);
        HBox head = line(name, Parts.muted(story.branch().isEmpty() ? t("no branch") : story.branch()));
        if (!story.github().isEmpty() && !story.fresh()) {
            head.getChildren().addAll(gap(), GitHubScope.action(t("open on github"), "apps-inline", this::browse));
        }
        its.add(head);

        its.add(heading(t("since the last commit"), before == null || changes.hunks().isEmpty() ? "" : "+" + changes.added() + " \u2212"
                + changes.removed(),
                MapSigns.AMBER));
        if (before == null) {
            its.add(Parts.muted(t("not committed yet")));
        } else if (changes.hunks().isEmpty()) {
            its.add(Parts.muted(t("nothing changed")));
        }
        List<FileChanges.Hunk> hunks = changes.hunks();
        for (FileChanges.Hunk hunk : hunks.subList(0, all ? hunks.size() : Math.min(PLACES, hunks.size()))) {
            its.add(place(hunk));
        }
        if (!all && hunks.size() > PLACES) {
            its.add(GitHubScope.action(t("all {0}", hunks.size()), "apps-inline", () -> {
                all = true;
                draw();
            }));
        }
        if (before == null || !hunks.isEmpty() || !story.state().isEmpty()) {
            if (!story.author().known()) {
                its.add(new HBox(10, author, email));
            }
            its.add(message);
            its.add(line(gap(), commit));
        }
        if (!note.isEmpty()) {
            Label said = KuboCard.line(note);
            Worn.style(said, "-fx-text-fill: " + KuboCard.hex(bad ? KuboCard.RED : acting ? KuboCard.CYAN : KuboCard.GREEN) + ";");
            its.add(said);
        }
        if (story.ahead() > 0) {
            Button push = GitHubScope.action(story.ahead() == 1 ? t("push 1 commit") : t("push {0} commits", story.ahead()), "apps-lit", this::push);
            push.setDisable(acting);
            its.add(push);
        }

        if (!story.past().isEmpty()) {
            its.add(heading(Words.context("file", "its commits"), String.valueOf(story.past().size()), MapSigns.CYAN));
            VBox past = new VBox();
            for (int i = 0; i < story.past().size(); i++) {
                past.getChildren().add(past(story.past().get(i), i == story.past().size() - 1));
            }
            its.add(past);
        }
        rows.getChildren().setAll(its);
        ready();
    }

    /** One place that changed: where, what it was and what it is, and the way back. */
    private Node place(FileChanges.Hunk hunk) {
        Button where = GitHubScope.action(hunk.in().size() < 2 ? t("line {0}", hunk.at()) : t("lines {0} to {1}", hunk.at(), hunk.end()),
                "apps-inline",
                () -> host.goTo(hunk.at()));
        Button back = GitHubScope.action(t("put back"), "apps-inline", () -> host.edit(() -> {
            // Counted again: the text may have moved since this was drawn.
            FileChanges now = FileChanges.of(before, host.text());
            if (now.hunks().contains(hunk)) {
                host.replace(FileChanges.without(host.text(), hunk));
            }
        }));
        VBox box = new VBox(1, line(where, gap(), back));
        lines(box, hunk.out(), "\u2212 ", "#ff5a6e");
        lines(box, hunk.in(), "+ ", "#35e0a1");
        return box;
    }

    private static void lines(VBox box, List<String> its, String sign, String colour) {
        for (String text : its.subList(0, Math.min(LINES, its.size()))) {
            Label label = new Label(sign + text.replace("\t", "    "));
            label.getStyleClass().add("mono");
            label.setMinWidth(0);
            Worn.style(label, "-fx-text-fill: " + colour + ";");
            box.getChildren().add(label);
        }
        if (its.size() > LINES) {
            box.getChildren().add(Parts.muted(t("+{0} more", its.size() - LINES)));
        }
    }

    private Node past(FileStory.Past one, boolean last) {
        Git.Commit its = one.commit();
        boolean open = its.hash().equals(opened);
        Color colour = open ? Color.WHITE : MapSigns.CYAN;
        Region rail = new Region();
        rail.setMinWidth(2);
        rail.setMaxWidth(2);
        rail.setMaxHeight(last && !open ? 14 : Double.MAX_VALUE);
        Worn.style(rail, "-fx-background-color: " + KuboCard.rgba(MapSigns.CYAN, 0.25) + ";");
        Circle dot = new Circle(4, open ? colour : Color.web("#06060b"));
        dot.setStroke(colour);
        dot.setStrokeWidth(1.5);
        StackPane side = new StackPane(rail, dot);
        side.setMinWidth(14);
        side.setMaxWidth(14);
        StackPane.setAlignment(rail, Pos.TOP_CENTER);
        StackPane.setAlignment(dot, Pos.TOP_CENTER);
        StackPane.setMargin(dot, new Insets(6, 0, 0, 0));
        Label subject = new Label(its.subject());
        subject.getStyleClass().add("fetch-value");
        subject.setMinWidth(0);
        Label who = new Label(said(its) + "  ·  " + its.hash());
        who.getStyleClass().add("redis-row-ttl");
        who.setMinWidth(0);
        VBox words = new VBox(1, subject, who);
        words.setMinWidth(0);
        words.setPadding(new Insets(0, 0, 10, 0));
        HBox.setHgrow(words, Priority.ALWAYS);
        if (open) {
            Button take = GitHubScope.action(t("take this version"), "apps-inline", () -> take(one));
            take.setDisable(acting || story.past().get(0) == one && changes.hunks().isEmpty());
            words.getChildren().add(line(GitHubScope.action("\u2039 " + t("back"), "apps-inline", () -> {
                opened = "";
                draw();
            }), gap(), take));
            words.getChildren().add(openedText == null ? KuboCard.line(t("reading")) : GitHubScope.diffLines(openedText));
        } else {
            subject.setOnMouseClicked(event -> open(one));
            who.setOnMouseClicked(event -> open(one));
            words.setCursor(javafx.scene.Cursor.HAND);
        }
        HBox row = new HBox(10, side, words);
        row.setMinWidth(0);
        return row;
    }

    private void open(FileStory.Past one) {
        opened = one.commit().hash();
        openedText = null;
        draw();
        if (git == null) {
            return;
        }
        String file = one.file().isEmpty() ? story.file() : one.file();
        away(() -> {
            String read = git.commitDiff(story.root(), story.owner(), one.commit().hash(), file);
            Platform.runLater(() -> openedText(one.commit().hash(), read));
        }, why -> openedText(one.commit().hash(), "fatal: " + t("the server does not answer")));
    }

    void openedText(String hash, String text) {
        if (hash.equals(opened)) {
            openedText = text;
            draw();
        }
    }

    // What can be done

    /** Puts the file as it was in this commit in the text, where it can still be undone; nothing is written until it is saved. */
    private void take(FileStory.Past one) {
        String file = one.file().isEmpty() ? story.file() : one.file();
        act(t("reading"), () -> {
            Optional<String> read = git.version(story.root(), story.owner(), one.commit().hash(), file);
            Platform.runLater(() -> {
                if (read.isPresent()) {
                    host.edit(() -> host.replace(read.get().replace("\r\n", "\n")));
                    over(t("in the text, not saved yet"), false);
                } else {
                    over(t("this commit took it out"), true);
                }
            });
        });
    }

    private void ready() {
        boolean known = story.author().known() || !author.getText().isBlank() && email.getText().strip().matches("[^\\s<>@]+@[^\\s<>@]+");
        commit.setDisable(acting || message.getText().isBlank() || !known);
    }

    private void commit() {
        if (commit.isDisabled() || git == null) {
            return;
        }
        String said = message.getText().strip();
        String name = author.getText().strip();
        String address = email.getText().strip();
        host.save(() -> act(t("committing 1 file"), () -> {
            FileStory its = story;
            if (!its.author().known()) {
                CommandEntry signed = git.author(its.root(), its.owner(), name, address);
                if (!signed.success()) {
                    refused(signed);
                    return;
                }
            }
            Git.Change change = new Git.Change(its.file(), its.state().equals("??") ? Git.Kind.UNTRACKED : Git.Kind.MODIFIED, false);
            after(git.commit(its.root(), its.owner(), List.of(change), said), t("committed"), message::clear);
        }));
    }

    private void push() {
        act(story.ahead() == 1 ? t("pushing 1 commit") : t("pushing {0} commits", story.ahead()), () -> after(git.push(story.root(), story.owner(),
                story.branch(), line -> { }), t("on github"), () -> { }));
    }

    private void act(String doing, Runnable work) {
        if (acting || git == null) {
            return;
        }
        acting = true;
        bad = false;
        note = doing;
        draw();
        away(work, why -> over(why, true));
    }

    private void after(CommandEntry entry, String done, Runnable then) {
        if (!entry.success()) {
            refused(entry);
            return;
        }
        Platform.runLater(() -> {
            then.run();
            over(done, false);
            host.committed();
            ask();
        });
    }

    private void refused(CommandEntry entry) {
        String why = GitWords.explain(entry.ran() ? GitService.firstLine(entry) : t("the server does not answer"), story.owner());
        Platform.runLater(() -> over(why, true));
    }

    private void over(String words, boolean failed) {
        acting = false;
        note = words;
        bad = failed;
        draw();
    }

    private void away(Runnable work, Consumer<String> failed) {
        if (git == null) {
            return;
        }
        try {
            worker.execute(() -> {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    Platform.runLater(() -> failed.accept(e.getMessage() == null ? t("the server does not answer") : e.getMessage()));
                }
            });
        } catch (RejectedExecutionException closed) {
            // The window is closed.
        }
    }

    /** The page of the file on GitHub, on the line one is on when it is there too. */
    private void browse() {
        String file = String.join("/", List.of(story.file().split("/")).stream().map(FileGit::escaped).toList());
        String branch = story.ahead() < 0 || story.branch().isEmpty() ? "HEAD" : story.branch();
        GitHubWindow.openLink(worker, "https://github.com/" + story.github() + "/blob/" + String.join("/", List.of(branch.split("/")).stream()
                .map(FileGit::escaped).toList()) + "/" + file + (lineNow.get() > 0 ? "#L" + lineNow.get() : ""));
    }

    private Supplier<Integer> lineNow = () -> 0;

    /** @param line the line one is on, as it was committed */
    void setLine(Supplier<Integer> line) {
        lineNow = () -> changes.was(line.get());
    }

    private static String escaped(String part) {
        return URLEncoder.encode(part, StandardCharsets.UTF_8).replace("+", "%20");
    }

    // Small parts

    private static Node heading(String words, String many, Color colour) {
        Label title = new Label(words);
        title.setFont(FineSigns.HEAD);
        title.setTextFill(colour);
        Worn.style(title, "-fx-font-family: Consolas; -fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: " + KuboCard.hex(colour) + ";");
        Region rule = new Region();
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        Worn.style(rule, "-fx-background-color: #1a1a24;");
        HBox.setHgrow(rule, Priority.ALWAYS);
        HBox row = line(title, rule);
        if (!many.isEmpty()) {
            row.getChildren().add(1, Parts.muted(many));
        }
        VBox.setMargin(row, new Insets(8, 0, 0, 0));
        return row;
    }

    private static HBox line(Node... nodes) {
        HBox row = new HBox(10, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        return row;
    }

    private static Region gap() {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        return gap;
    }
}
