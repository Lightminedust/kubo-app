package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.FileCommands;
import com.kubo.model.files.Account;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.look.Framed;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;
import java.util.Optional;

/**
 * Choosing where a copy or a move goes, visually: a tree of folders of its own, opened on the folder the entry
 * is in, where the user goes forward and back and clicks the destination.
 */
final class DestinationPicker extends VBox {

    private final FilesView view;
    private final List<RemoteEntry> sources;
    private final RemoteEntry sourceFolder;
    private final boolean move;
    private final Account account;
    private final BranchCanvas tree = new BranchCanvas();

    private final Label destinationLabel = label("—", "picker-destination");
    private final Label resultLabel = label("", "mono-muted");
    private final Label status = label("", "card-note");
    private final Button confirm = new Button();
    private final Button cancel = new Button(t("cancel"));
    private final Timeline working;

    private RemoteEntry destination;
    private boolean busy;

    DestinationPicker(FilesView view, List<RemoteEntry> sources, RemoteEntry sourceFolder, boolean move, String homePath,
                      boolean showHidden) {
        this.view = view;
        this.sources = List.copyOf(sources);
        this.sourceFolder = sourceFolder;
        this.move = move;
        this.account = view.account();
        getStyleClass().add("picker-card");
        Framed.on(this);

        String verb = move ? t("move to…") : t("copy to…");
        Label kicker = label(verb, "series");
        Label title = label(sources.size() == 1 ? t("Where should {0} go?", ActionCard.displayName(sources.get(0)))
                : t("Where should these {0} entries go?", sources.size()), "files-title");
        VBox heading = new VBox(4, kicker, title);
        HBox.setHgrow(heading, Priority.ALWAYS);

        Button back = ghost(t("back"), () -> tree.back());
        Button home = ghost(t("home"), tree::goHome);
        Button here = ghost(t("where it is"), () -> tree.showPath(homePath, sourceFolder.path()));
        Button fit = ghost(t("fit"), tree::fit);
        HBox navigation = new HBox(18, here, home, back, fit);
        navigation.setAlignment(Pos.TOP_RIGHT);
        HBox header = new HBox(24, heading, navigation);
        header.setPadding(new Insets(18, 26, 8, 24));

        tree.setMinSize(0, 0);
        VBox.setVgrow(tree, Priority.ALWAYS);

        confirm.getStyleClass().addAll("primary-button", "compact-button");
        confirm.setText(move ? t("move here") : t("copy here"));
        confirm.setOnAction(event -> confirm());
        cancel.getStyleClass().add("ghost-button");
        cancel.setOnAction(event -> view.closePicker());
        status.setWrapText(true);
        destinationLabel.setWrapText(true);
        resultLabel.setWrapText(true);
        VBox chosen = new VBox(3, label(t("destination"), "metric-label"), destinationLabel, resultLabel, status);
        HBox.setHgrow(chosen, Priority.ALWAYS);
        HBox footer = new HBox(22, chosen, cancel, confirm);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("picker-footer");
        footer.setPadding(new Insets(14, 26, 16, 24));

        getChildren().addAll(header, tree, footer);

        String[] frames = {"", ".", "..", "..."};
        int[] frame = {0};
        working = new Timeline(new KeyFrame(Duration.millis(300), event ->
                status.setText((move ? t("moving") : t("copying")) + frames[frame[0]++ % frames.length])));
        working.setCycleCount(Timeline.INDEFINITE);
        com.kubo.ui.OnScreen.only(this, working);

        tree.setOnOpen(directory -> view.load(tree, directory));
        tree.setOnSelect(this::choose);
        tree.setOnNavigate(directory -> {
            RemoteEntry selected = tree.selectedEntry();
            if (selected == null || !selected.isDirectory()) {
                choose(directory);
            }
        });
        tree.setFilter(false, showHidden || sourceFolder.path().contains("/."));
        tree.showPath(homePath, sourceFolder.path());
        choose(sourceFolder);
    }

    BranchCanvas tree() {
        return tree;
    }

    void back() {
        if (!busy) {
            tree.back();
        }
    }

    boolean busy() {
        return busy;
    }

    void shutdown() {
        tree.stop();
        working.stop();
    }

    private void choose(RemoteEntry folder) {
        if (busy) {
            return;
        }
        if (!folder.isDirectory()) {
            destinationLabel.setText(folder.path());
            resultLabel.setText("");
            setStatus(folder.type() == RemoteEntry.Type.LINK
                    ? t("link") : t("choose a folder"), true);
            confirm.setDisable(true);
            return;
        }
        destination = folder;
        RemoteEntry first = sources.get(0);
        String target = move ? RemoteEntry.join(folder.path(), first.name())
                : FileCommands.destinationPath(first.path(), folder.path());
        destinationLabel.setText(folder.path());
        resultLabel.setText(sources.size() == 1 ? "→  " + target : "");

        // Root mode lifts the user's own permissions: the move or copy will run as root, so a destination they
        // could not write to on their own is still a valid target.
        boolean gated = account != null && !view.elevated();
        Optional<String> problem = sources.stream()
                .flatMap(source -> FileCommands.destinationProblem(source.path(), folder.path(), move).stream()).findFirst()
                .or(() -> !view.elevated() && !folder.readable()
                        ? Optional.of(t("no access")) : Optional.empty())
                .or(() -> gated && !account.canCreateIn(folder)
                        ? Optional.of(t("No write permission in {0}", ActionCard.displayName(folder))) : Optional.empty());
        if (problem.isPresent()) {
            setStatus(problem.get(), true);
        } else if (folder.path().equals(sourceFolder.path())) {
            setStatus(t("copy with a new name"), false);
        } else {
            setStatus("", false);
        }
        confirm.setDisable(problem.isPresent());
    }

    private void confirm() {
        if (destination == null || busy) {
            return;
        }
        RemoteEntry folder = destination;
        busy = true;
        confirm.setDisable(true);
        cancel.setDisable(true);
        setStatus("", false);
        working.play();
        List<RemoteEntry> done = new java.util.concurrent.CopyOnWriteArrayList<>();
        view.run(() -> {
                    // One after the other, and no further than the first that fails.
                    CommandEntry last = null;
                    for (RemoteEntry source : sources) {
                        String target = FileCommands.destinationPath(source.path(), folder.path());
                        last = move ? view.browser().move(source.path(), target)
                                : view.browser().copy(source.path(), target);
                        if (!last.success()) {
                            break;
                        }
                        done.add(source);
                    }
                    return last;
                }, result -> {
                    busy = false;
                    working.stop();
                    if (move) {
                        done.forEach(source -> view.forget(source.path()));
                    }
                    RemoteEntry first = sources.get(0);
                    String target = FileCommands.destinationPath(first.path(), folder.path());
                    if (!done.isEmpty()) {
                        view.changed(sources.size() == 1 ? target : null, folder.path(),
                                move ? sourceFolder.path() : null);
                    }
                    if (result.success()) {
                        view.closePicker();
                        view.notice(sources.size() > 1
                                ? move ? t("{0} entries moved to {1}", done.size(), folder.path())
                                : t("{0} entries copied to {1}", done.size(), folder.path())
                                : move ? t("moved  {0}  →  {1}", first.path(), target)
                                : t("copied  {0}  →  {1}", first.path(), target), false);
                    } else if (!done.isEmpty()) {
                        view.closePicker();
                        view.notice(t("{0} of {1} done", done.size(), sources.size()) + "  ·  "
                                + com.kubo.ui.Parts.lower(FileCommands.problem(result)), true);
                    } else {
                        setStatus(FileCommands.problem(result), true);
                        confirm.setDisable(false);
                        cancel.setDisable(false);
                    }
                });
    }

    private void setStatus(String text, boolean problem) {
        status.getStyleClass().setAll("label", problem ? "card-problem" : "card-note");
        status.setText(text);
    }

    private static Button ghost(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
