package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.github.Git;
import com.kubo.github.GitService;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Supplier;

/**
 * One repository at a glance, over the screen that asked: the line on GitHub and the line on the server, the last
 * commit, what changed here, and the one thing worth doing now. The github screen is a click away, not where every
 * look at code has to go.
 */
public final class RepoGlance extends KuboCard {

    /** What the card hands back to the screen it stands on. */
    public interface Hands {
        /** The github screen, open on this repository. */
        void openFull();

        /** A clone into this folder, when it is not a repository; null when the screen offers none. */
        default Runnable cloneHere() {
            return null;
        }
    }

    private final GitService git;
    private final String path;
    private final Hands hands;
    private final GitHubScope.FollowUp followUp;
    private final RepoTrack track = new RepoTrack();
    private final Runnable onClose;
    private Git.Repository read;

    /**
     * @param git      null for the previews, which hand the repository in with {@link #show}
     * @param followUp what to offer once a pull is in, such as restarting the app it runs; null for nothing
     */
    public RepoGlance(GitService git, String path, Hands hands, GitHubScope.FollowUp followUp, Runnable onClose) {
        super(Glyph.Kind.BRANCH, CYAN, name(path), "", onClose);
        this.git = git;
        this.path = path;
        this.hands = hands;
        this.followUp = followUp;
        this.onClose = onClose == null ? () -> { } : onClose;
        setMark("git");
        setPrefWidth(620);
        pin(track);
        track.setVisible(false);
        track.setManaged(false);
        add(Parts.muted(path));
        read();
    }

    private static String name(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 || slash == path.length() - 1 ? path : path.substring(slash + 1);
    }

    private void read() {
        if (git == null) {
            return;
        }
        say(Tone.WORKING, t("reading"));
        work(() -> {
            Git.Repository repository;
            try {
                repository = git.read(path, null);
            } catch (RuntimeException e) {
                Platform.runLater(() -> say(Tone.PROBLEM, t("the server does not answer")));
                return;
            }
            Platform.runLater(() -> show(repository));
        });
    }

    /** What git said of the folder. */
    public void show(Git.Repository repository) {
        read = repository;
        clearBody();
        clearActions();
        secondary(t("close"), this::close);
        say(Tone.NOTE, "");
        String problem = repository.problem();
        if (!problem.isEmpty()) {
            boolean none = problem.contains("not a git repository");
            setAccent(none ? Glyph.Kind.FOLDER : Glyph.Kind.LOCK, none ? GREY : AMBER);
            setTitle(none ? t("not a git repository") : name(path));
            add(Parts.muted(path));
            track.setVisible(false);
            track.setManaged(false);
            if (none) {
                Runnable clone = hands.cloneHere();
                if (clone != null) {
                    primary(t("clone a repository here"), clone);
                }
            } else {
                say(Tone.PROBLEM, problem.contains("dubious ownership") ? t("belongs to another account")
                        : Parts.lower(problem));
            }
            return;
        }
        setAccent(Glyph.Kind.BRANCH, repository.conflicts() > 0 ? RED : repository.behind() > 0
                || !repository.changes().isEmpty() ? AMBER : CYAN);
        setTitle(repository.github().isEmpty() ? name(path) : repository.github());
        track.show(repository);
        track.setVisible(true);
        track.setManaged(true);

        if (!repository.history().isEmpty()) {
            Git.Commit last = repository.history().get(0);
            Label subject = new Label(last.subject());
            subject.getStyleClass().add("kfact-value");
            subject.setWrapText(true);
            subject.setMinHeight(Region.USE_PREF_SIZE);
            Label who = Parts.muted(last.author() + "  ·  " + Parts.ago(last.when()) + "  ·  " + last.hash());
            section(t("last commit"), new VBox(3, subject, who));
        }
        if (!repository.changes().isEmpty()) {
            VBox rows = new VBox(3);
            repository.changes().stream().limit(5).forEach(change -> rows.getChildren().add(change(change)));
            if (repository.changes().size() > 5) {
                rows.getChildren().add(Parts.muted(t("+{0} more", repository.changes().size() - 5)));
            }
            section(t("changed here"), rows);
        }

        boolean follows = !repository.upstream().isEmpty() && !repository.upstreamGone();
        boolean pulls = follows && repository.behind() > 0 && repository.changes().isEmpty();
        if (follows) {
            secondary(t("ask github"), () -> send(t("ask github"), () -> git.fetch(path, null, line -> { }), false));
        }
        if (pulls) {
            secondary(t("open in github"), this::openFull);
            primary(repository.behind() == 1 ? t("pull 1 commit") : t("pull {0} commits", repository.behind()),
                    () -> send(t("pull"), () -> git.pull(path, null, line -> { }), true));
        } else {
            primary(t("open in github"), this::openFull);
        }
    }

    private static HBox change(Git.Change change) {
        Label kind = new Label(t(change.kind().word()));
        kind.getStyleClass().add("home-muted");
        kind.setMinWidth(92);
        Worn.style(kind, "-fx-text-fill: " + hex(change.kind() == Git.Kind.CONFLICT ? RED : change.kind()
                == Git.Kind.UNTRACKED ? GREY : AMBER) + ";");
        Label file = new Label(change.file());
        file.getStyleClass().add("kfact-value");
        file.setMinWidth(0);
        file.setTextOverrun(javafx.scene.control.OverrunStyle.LEADING_ELLIPSIS);
        HBox.setHgrow(file, Priority.ALWAYS);
        HBox row = new HBox(10, kind, file);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** A fetch or a pull, then the repository read again; a pull that came in offers what follows it. */
    private void send(String what, Supplier<CommandEntry> call, boolean pull) {
        if (git == null) {
            return;
        }
        Button go = primaryButton();
        if (go != null) {
            go.setDisable(true);
        }
        say(Tone.WORKING, what);
        work(() -> {
            CommandEntry entry = call.get();
            Git.Repository again;
            try {
                again = git.read(path, null);
            } catch (RuntimeException e) {
                again = null;
            }
            Git.Repository after = again;
            Platform.runLater(() -> {
                if (after != null) {
                    show(after);
                }
                if (!entry.ran()) {
                    say(Tone.PROBLEM, t("the server does not answer"));
                } else if (!entry.success()) {
                    say(Tone.PROBLEM, Parts.lower(GitService.firstLine(entry)));
                } else {
                    say(Tone.DONE, t("{0}: done", what));
                    if (pull && followUp != null) {
                        primary(followUp.words(), () -> {
                            followUp.run().run();
                            close();
                        });
                    }
                }
            });
        });
    }

    private void openFull() {
        close();
        hands.openFull();
    }

    private void close() {
        onClose.run();
    }

    /** Only for the previews: the repository as git would have said it. */
    Git.Repository shown() {
        return read;
    }

    private static void work(Runnable task) {
        Thread thread = new Thread(task, "kubo-repo-glance");
        thread.setDaemon(true);
        thread.start();
    }
}
