package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.github.Git;
import com.kubo.i18n.Words;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Missed;
import com.kubo.ui.github.GitHubScope;
import com.kubo.ui.github.RepoLine;
import javafx.animation.PauseTransition;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the files screen adds inside a cloned repository, and nowhere else: a line under the tree that says where it stands with GitHub,
 * what changed said beside each file, and the desk of the github screen beside the tree to commit, push, pull and look back.
 */
final class CloneDesk implements GitHubScope.Borrower {

    /** Several files are often written one after the other: read once they are. */
    private static final Duration SETTLED = Duration.millis(500);

    private final FilesView view;
    private final Supplier<GitHubScope> making;
    private final Consumer<String> graph;
    private final RepoLine line = new RepoLine(new RepoLine.Hands() {
        @Override
        public void open() {
            CloneDesk.this.open(null);
        }

        @Override
        public void commit() {
            CloneDesk.this.open("");
        }

        @Override
        public void pull() {
            scope.pullOrJoin();
        }

        @Override
        public void push() {
            scope.pushNow();
        }

        @Override
        public void ask() {
            scope.askGitHub();
        }
    });
    private final PauseTransition touched = new PauseTransition(SETTLED);
    /** Going from one folder to another passes by the ones above: a clone is left once the tree stays out of it. */
    private final PauseTransition left = new PauseTransition(Duration.millis(250));
    private GitHubScope scope;
    private Region desk;
    /** The repository the tree is in, empty outside of one. */
    private String at = "";
    private Git.Repository read;
    private Map<String, PlaceWords.Use> marks = Map.of();
    private boolean open;
    /** A repository to show the desk of as soon as the tree is in it. */
    private String wanted = "";

    /**
     * @param making the github screen that lends its desk, made the first time a clone is entered
     * @param graph  shows the history of a repository as a graph
     */
    CloneDesk(FilesView view, Supplier<GitHubScope> making, Consumer<String> graph) {
        this.view = view;
        this.making = making;
        this.graph = graph;
        line.setVisible(false);
        line.setManaged(false);
        left.setOnFinished(event -> now(""));
        touched.setOnFinished(event -> {
            if (scope != null && !at.isEmpty()) {
                scope.readAgain();
            }
        });
    }

    RepoLine line() {
        return line;
    }

    /** The tree is in this repository now, or in none. */
    void in(String path) {
        if (path == null && !at.isEmpty()) {
            left.playFromStart();
            return;
        }
        left.stop();
        now(path == null ? "" : path);
    }

    private void now(String path) {
        if (path.equals(at)) {
            return;
        }
        at = path;
        read = null;
        marks = Map.of();
        line.setVisible(!at.isEmpty());
        line.setManaged(!at.isEmpty());
        if (at.isEmpty()) {
            close();
            view.marked();
            return;
        }
        line.show(at, null);
        line.trouble("");
        if (scope == null) {
            scope = making.get();
            desk = scope.lend(this);
            desk.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
                if (event.getButton() == MouseButton.BACK) {
                    scope.stepBack();
                    event.consume();
                }
            });
        }
        scope.open(at);
        if (at.equals(wanted)) {
            open(null);
        }
        wanted = "";
    }

    /** Files changed in these folders: git is asked again when some are of this repository. */
    void touched(String... folders) {
        for (String folder : folders) {
            if (!at.isEmpty() && folder != null && (folder + "/").startsWith(at + "/")) {
                touched.playFromStart();
                return;
            }
        }
    }

    /** Shows the desk of the repository the tree is in, or the one of this path once it is there. */
    void openAt(String path) {
        if (path.equals(at)) {
            open(null);
        } else {
            wanted = path;
            view.openFolder(RemoteEntry.folder(path));
        }
    }

    /** @param file null for the repository, empty for all its changes, or the one to see */
    void open(String file) {
        if (scope == null || at.isEmpty()) {
            return;
        }
        open = true;
        line.opened(true);
        view.beside(desk);
        if (file != null) {
            scope.showChanges(file);
        }
    }

    boolean isOpen() {
        return open;
    }

    void stepBack() {
        scope.stepBack();
    }

    /** What git says of an entry, null when it says nothing. */
    PlaceWords.Use of(RemoteEntry entry) {
        return marks.get(entry.path());
    }

    /** The file of the repository an entry is, when it changed; empty otherwise. */
    String changed(RemoteEntry entry) {
        if (read == null || !entry.path().startsWith(at + "/")) {
            return "";
        }
        String file = entry.path().substring(at.length() + 1);
        return read.changes().stream().map(Git.Change::file).filter(file::equals).findFirst().orElse("");
    }

    void shutdown() {
        touched.stop();
        left.stop();
        if (scope != null) {
            scope.shutdown();
        }
    }

    // What the github screen says of it

    @Override
    public void read(Git.Repository repository) {
        if (repository != null && !repository.path().equals(at)) {
            return;
        }
        read = repository;
        marks = repository == null ? Map.of() : marks(at, repository);
        line.setVisible(repository != null);
        line.setManaged(repository != null);
        if (repository != null) {
            line.show(at, repository);
        }
        view.marked();
    }

    @Override
    public void unread(String why, Runnable again) {
        read = null;
        marks = Map.of();
        line.unread(why, again);
        if (again != null) {
            Missed.in(line, again);
        }
        close();
        view.marked();
    }

    /** Each file that changed says how, and each folder above it how many. */
    static Map<String, PlaceWords.Use> marks(String root, Git.Repository repository) {
        Map<String, PlaceWords.Use> marks = new HashMap<>();
        Map<String, Integer> under = new HashMap<>();
        for (Git.Change change : repository.changes()) {
            String file = change.file().endsWith("/") ? change.file().substring(0, change.file().length() - 1) : change.file();
            marks.put(root + "/" + file, new PlaceWords.Use(t(change.kind().word()), colour(change.kind())));
            for (int slash = file.lastIndexOf('/'); slash > 0; slash = file.lastIndexOf('/', slash - 1)) {
                under.merge(root + "/" + file.substring(0, slash), 1, Integer::sum);
            }
        }
        under.forEach((folder, many) -> marks.putIfAbsent(folder, new PlaceWords.Use(many == 1 ? t("1 changed")
                : Words.context("files", "{0} changed", many),
                MapSigns.AMBER, true)));
        return marks;
    }

    private static Color colour(Git.Kind kind) {
        return switch (kind) {
            case CONFLICT, DELETED -> FineSigns.FAULT;
            case ADDED, UNTRACKED -> MapSigns.GREEN;
            case RENAMED -> FineSigns.VIOLET;
            case MODIFIED -> MapSigns.AMBER;
        };
    }

    @Override
    public void doing(String words) {
        line.doing(words.isEmpty() || read == null ? "" : words);
    }

    @Override
    public void done(String words, boolean failed) {
        line.trouble(failed ? words : "");
        if (failed) {
            open(null);
        } else {
            view.gitMoved();
        }
    }

    @Override
    public void close() {
        if (open) {
            open = false;
            line.opened(false);
            view.beside(null);
        }
    }

    @Override
    public void show(Region card) {
        view.showCard(card);
    }

    @Override
    public void hide() {
        view.hideCard();
    }

    @Override
    public void graph(String path) {
        graph.accept(path);
    }
}
