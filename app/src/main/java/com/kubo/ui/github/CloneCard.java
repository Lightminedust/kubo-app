package com.kubo.ui.github;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.github.GitHubCommands;
import com.kubo.github.GitHubService;
import com.kubo.github.GitService;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Copies a GitHub repository onto the server.
 *
 * <p>Three questions: which repository, where on the server, and how the server signs in to GitHub. A public one
 * needs nothing. A private one gets a deploy key: made on the server by the account that will pull with it, the
 * public half given to GitHub through gh on this computer, the private half never leaving the server. Without gh
 * here the key is shown to paste on GitHub by hand.
 */
final class CloneCard extends KuboCard {

    /** How the card reaches the rest of the screen. */
    interface Hands {
        /** Opens the server's folders to walk to one, and hands back the one chosen. */
        void pickFolder(String start, Consumer<String> chosen);

        void browse(String url);

        /** Once cloned: open the new repository in the screen. */
        void cloned(String path, String owner);
    }

    private enum Access { PUBLIC, KEY }

    private final GitService git;
    private final GitHubService hub;
    private final Executor worker;
    private final Hands hands;
    private final String host;
    private final Field repository = Field.text(t("repository"), t("owner/name"), "");
    private final Field folder = Field.text(t("folder on the server"), "/srv/app", "");
    private final Field branch = Field.text(t("branch"), t("the default one"), "");
    private Choice<Access> access;
    private final VBox accessBox = new VBox();
    private final Label as = line("");
    private final VBox progress = new VBox(2);
    private final Deque<String> lines = new ArrayDeque<>();
    private final VBox keyBox = new VBox(8);
    private final Button go;
    private final Runnable onClose;
    private boolean working;
    /** Set once the key is on the server and GitHub has been told, or the operator says they pasted it. */
    private boolean keyReady;
    private boolean folderTyped;
    /** The server is signed in to GitHub. */
    private boolean account;

    /**
     * @param preset      owner/name to start with, or empty
     * @param privatePreset true when the account listing said it is private, null when not known
     * @param into        the folder to clone into, or the folder to clone inside of when it ends with a slash
     */
    CloneCard(GitService git, GitHubService hub, Executor worker, Hands hands, String host, String preset,
              Boolean privatePreset, String into, Runnable onClose) {
        super(Glyph.Kind.DOWNLOAD, GREEN, t("clone from github"), "", onClose);
        setMark("github");
        this.git = git;
        this.hub = hub;
        this.worker = worker;
        this.hands = hands;
        this.host = host == null ? "server" : host;
        this.onClose = onClose;
        setPrefWidth(620);
        setMaxWidth(620);

        repository.input().setText(preset == null ? "" : preset);
        String start = into == null || into.isBlank() ? "/srv/" : into;
        folder.input().setText(start.endsWith("/") ? start + nameOf(preset) : start);
        folderTyped = into != null && !into.isBlank() && !into.endsWith("/");
        repository.input().textProperty().addListener((observable, before, now) -> {
            keyReady = false;
            if (!folderTyped) {
                String text = folder.text();
                String parent = text.contains("/") ? text.substring(0, text.lastIndexOf('/') + 1) : "/srv/";
                folder.input().setText(parent + nameOf(now));
            }
        });
        folder.input().setOnKeyTyped(event -> folderTyped = true);

        Button browse = small(t("browse"), () -> hands.pickFolder(parentOf(folder.text()), chosen -> {
            folderTyped = false;
            folder.input().setText((chosen.endsWith("/") ? chosen : chosen + "/") + nameOf(repository.text()));
            readDestination();
        }));
        HBox where = new HBox(10, folder, browse);
        where.setAlignment(Pos.BOTTOM_LEFT);
        HBox.setHgrow(folder, Priority.ALWAYS);

        access = new Choice<>(List.of(
                new Option<>(Access.PUBLIC, Glyph.Kind.GLOBE, t("public"), "https", CYAN),
                new Option<>(Access.KEY, Glyph.Kind.KEY, t("private"), t("deploy key"), VIOLET)),
                Boolean.TRUE.equals(privatePreset) ? Access.KEY : Access.PUBLIC, chosen -> {
                    keyReady = false;
                    keyBox.getChildren().clear();
                });

        section(t("repository"), repository);
        section(t("where"), new VBox(6, where, as));
        section(t("branch"), branch);
        section(t("access"), accessBox);
        accessBox.getChildren().setAll(access);
        keyBox.setMinWidth(0);
        add(keyBox);
        progress.getStyleClass().add("kblock");
        Worn.style(progress, "-fx-border-color: " + rgba(GREEN, 0.25) + " " + rgba(GREEN, 0.12) + " "
                + rgba(GREEN, 0.12) + " " + hex(GREEN) + "; -fx-padding: 8 10 8 10;");
        progress.setVisible(false);
        progress.setManaged(false);
        add(progress);

        secondary(t("cancel"), onClose);
        go = primary(t("clone"), this::go);
        folder.input().focusedProperty().addListener((observable, before, focused) -> {
            if (!focused) {
                readDestination();
            }
        });
        Platform.runLater(() -> (repository.text().isBlank() ? repository : folder).input().requestFocus());
        if (preset != null && !preset.isBlank() && privatePreset == null) {
            learn(preset);
        }
        readDestination();
    }

    /** The server is signed in: what this account may read is cloned as it, and needs no key of its own. */
    void signedIn(String login) {
        if (login == null || working) {
            return;
        }
        account = true;
        access = new Choice<>(List.of(
                new Option<>(Access.PUBLIC, Glyph.Kind.USER, "@" + login, t("public or private"), GREEN),
                new Option<>(Access.KEY, Glyph.Kind.KEY, t("private"), t("deploy key"), VIOLET)), Access.PUBLIC, chosen -> {
                    keyReady = false;
                    keyBox.getChildren().clear();
                });
        accessBox.getChildren().setAll(access);
    }

    /** Asks GitHub whether the repository is private, so the right way in is already picked. */
    private void learn(String name) {
        if (hub == null) {
            return;
        }
        worker.execute(() -> {
            try {
                GitHubService.About about = hub.about(name);
                Platform.runLater(() -> {
                    if (!working && repository.text().strip().equals(name)) {
                        access.pick(about.privateRepository() && !account ? Access.KEY : Access.PUBLIC, false);
                        if (branch.text().isBlank() && !about.branch().isBlank()) {
                            branch.input().setPromptText(about.branch());
                        }
                    }
                });
            } catch (RuntimeException unknown) {
                // gh missing or not signed in: the operator picks.
            }
        });
    }

    /** Says who the clone will belong to, and whether the folder is free. */
    private void readDestination() {
        if (git == null) {
            return;
        }
        String path = folder.text().strip();
        if (!path.startsWith("/")) {
            return;
        }
        worker.execute(() -> {
            try {
                GitService.Destination destination = git.destination(path);
                Platform.runLater(() -> showDestination(destination));
            } catch (RuntimeException ignored) {
                // Said again when the clone is asked for.
            }
        });
    }

    private void showDestination(GitService.Destination destination) {
        if (!destination.folder().equals(folder.text().strip())) {
            return;
        }
        if (destination.full()) {
            as.setText(t("the folder is not empty"));
            Worn.style(as, "-fx-text-fill: " + hex(RED) + ";");
            return;
        }
        Worn.style(as, "");
        as.setText(t("belongs to {0}", destination.as()));
    }

    /** Only for the previews: the card part way through, or with the key shown to paste by hand. */
    void showForPreview(List<String> printed, String publicKey) {
        as.setText(t("belongs to {0}", "www-data"));
        if (publicKey != null) {
            access.pick(Access.KEY, false);
            showKeyByHand(repository.text().strip(), publicKey, t("gh is not on this computer"));
        }
        if (printed != null) {
            working = true;
            show(progress, true);
            printed.forEach(this::print);
            say(Tone.WORKING, t("cloning {0}", repository.text().strip()));
            go.setDisable(true);
        }
    }

    private void go() {
        if (working) {
            return;
        }
        String name = GitHubCommands.parseTyped(repository.text()).orElse("");
        if (name.isEmpty()) {
            repository.say(t("owner/name"), false);
            return;
        }
        repository.input().setText(name);
        String path = folder.text().strip();
        if (!path.startsWith("/") || path.equals("/") || path.chars().anyMatch(Character::isISOControl)) {
            folder.say(t("a full path"), false);
            return;
        }
        String wanted = branch.text().strip();
        if (!wanted.isEmpty() && !com.kubo.github.GitCommands.validBranch(wanted)) {
            branch.say(t("not a branch name"), false);
            return;
        }
        boolean key = access.chosen() == Access.KEY;
        working = true;
        lock(true);
        say(Tone.WORKING, t("looking at {0}", path));
        worker.execute(() -> {
            try {
                GitService.Destination destination = git.destination(path);
                if (destination.full()) {
                    fail(t("the folder is not empty"));
                    return;
                }
                if (key && !keyReady) {
                    Platform.runLater(() -> say(Tone.WORKING, t("making a deploy key")));
                    String publicKey = git.deployKey(name, destination.as());
                    Platform.runLater(() -> say(Tone.WORKING, t("adding it on github")));
                    try {
                        hub.addDeployKey(name, "kubo " + host, publicKey);
                        keyReady = true;
                    } catch (RuntimeException noGh) {
                        Platform.runLater(() -> {
                            working = false;
                            lock(false);
                            showKeyByHand(name, publicKey, noGh.getMessage());
                        });
                        return;
                    }
                }
                cloneNow(name, path, wanted, key, destination.as());
            } catch (RuntimeException failed) {
                fail(failed.getMessage());
            }
        });
    }

    private void cloneNow(String name, String path, String wanted, boolean key, String owner) {
        Platform.runLater(() -> {
            lines.clear();
            progress.getChildren().clear();
            show(progress, true);
            say(Tone.WORKING, t("cloning {0}", name));
        });
        CommandEntry entry = git.cloneInto(name, path, wanted, key, owner,
                printed -> Platform.runLater(() -> print(printed)));
        if (!entry.success()) {
            String why = GitService.firstLine(entry);
            fail(why.contains("Permission denied (publickey)") || why.contains("Repository not found")
                    ? t("github refused: {0}", why)
                    : why);
            return;
        }
        Platform.runLater(() -> {
            working = false;
            say(Tone.DONE, t("cloned into {0}", path));
            clearActions();
            secondary(t("close"), onClose);
            primary(t("open"), () -> hands.cloned(path, owner));
        });
    }

    /** No gh here, or it refused: the key to paste on GitHub, and the way to carry on once it is there. */
    private void showKeyByHand(String name, String publicKey, String why) {
        keyBox.getChildren().clear();
        Label said = line("gh: " + (why == null ? t("no answer") : why.toLowerCase(java.util.Locale.ROOT)));
        Worn.style(said, "-fx-text-fill: " + hex(AMBER) + ";");
        Label key = mono(publicKey);
        key.setWrapText(true);
        Button copy = small(t("copy"), () -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(publicKey);
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            say(Tone.DONE, t("copied"));
        });
        Button page = smallQuiet("deploy keys", () ->
                hands.browse("https://github.com/" + name + "/settings/keys/new"));
        HBox buttons = new HBox(10, copy, page);
        buttons.setAlignment(Pos.CENTER_LEFT);
        keyBox.getChildren().add(block(VIOLET, said, key, buttons));
        keyReady = true;
        go.setText(t("added, clone"));
        say(Tone.NOTE, "");
    }

    private void print(String line) {
        String text = line.strip();
        if (text.isEmpty()) {
            return;
        }
        String head = text.contains(":") ? text.substring(0, text.indexOf(':')) : text;
        if (!lines.isEmpty() && lines.peekLast().startsWith(head + ":")) {
            lines.pollLast();
        }
        lines.addLast(text);
        while (lines.size() > 6) {
            lines.pollFirst();
        }
        progress.getChildren().setAll(lines.stream().map(KuboCard::mono).toList());
    }

    private void fail(String why) {
        Platform.runLater(() -> {
            working = false;
            lock(false);
            say(Tone.PROBLEM, why == null ? t("failed") : why);
        });
    }

    private void lock(boolean locked) {
        go.setDisable(locked);
        repository.input().setDisable(locked);
        folder.input().setDisable(locked);
        branch.input().setDisable(locked);
        access.setDisable(locked);
    }

    private static void show(javafx.scene.Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private static String nameOf(String typed) {
        String name = GitHubCommands.parseTyped(typed).orElse("");
        return name.isEmpty() ? "" : name.substring(name.indexOf('/') + 1);
    }

    private static String parentOf(String path) {
        if (path == null || !path.startsWith("/")) {
            return "/srv/";
        }
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash + 1);
    }
}
