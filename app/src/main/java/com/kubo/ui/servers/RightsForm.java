package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.links.Access;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * What a link may do over there: read, write in the folders picked, or everything as root. The folders show only
 * for write, each with its cross, and "add a folder" opens the other server's folders to pick one.
 */
final class RightsForm extends VBox {

    private final KuboCard.Choice<Access> choice;
    private final List<String> paths = new ArrayList<>();
    private final FlowPane folders = new FlowPane(8, 8);
    private final VBox folderSection = new VBox(8);
    private final BiConsumer<String, Consumer<String>> pickFolder;
    private final Runnable changed;

    /**
     * @param rootLocked why root cannot be given, or null when it can
     * @param pickFolder opens the other server's folders at a path and hands back the one picked
     * @param changed    told after every change
     */
    RightsForm(Access start, List<String> startPaths, String rootLocked, BiConsumer<String, Consumer<String>> pickFolder,
               Runnable changed) {
        super(12);
        this.pickFolder = pickFolder;
        this.changed = changed;
        paths.addAll(startPaths == null ? List.of() : startPaths);
        choice = new KuboCard.Choice<>(List.of(
                new KuboCard.Option<>(Access.READ, Glyph.Kind.EYE, ServersMap.access(Access.READ), t("files, logs"),
                        KuboCard.GREY),
                new KuboCard.Option<>(Access.WRITE, Glyph.Kind.FOLDER, ServersMap.access(Access.WRITE),
                        t("the folders picked"), KuboCard.AMBER),
                new KuboCard.Option<>(Access.ROOT, Glyph.Kind.SHIELD, ServersMap.access(Access.ROOT),
                        t("everything"), KuboCard.RED, rootLocked)),
                start == null ? Access.READ : start, picked -> {
                    drawFolders();
                    changed.run();
                });
        Label title = new Label(t("folders it writes in"));
        title.getStyleClass().add("kfield-label");
        folderSection.getChildren().addAll(title, folders);
        getChildren().addAll(choice, folderSection);
        drawFolders();
    }

    Access access() {
        return choice.chosen();
    }

    List<String> paths() {
        return access() == Access.WRITE ? List.copyOf(paths) : List.of();
    }

    /** True when the answers can be sent: write needs at least one folder. */
    boolean ready() {
        return access() != Access.WRITE || !paths.isEmpty();
    }

    private void drawFolders() {
        boolean write = access() == Access.WRITE;
        folderSection.setVisible(write);
        folderSection.setManaged(write);
        folders.getChildren().clear();
        for (String path : paths) {
            Label name = KuboCard.mono(path);
            javafx.scene.control.Button drop = KuboCard.smallQuiet("×", () -> {
                paths.remove(path);
                drawFolders();
                changed.run();
            });
            HBox chip = new HBox(6, Glyph.of(Glyph.Kind.FOLDER, 12, KuboCard.terminal(KuboCard.AMBER)), name, drop);
            chip.setAlignment(Pos.CENTER_LEFT);
            chip.getStyleClass().add("kfact");
            folders.getChildren().add(chip);
        }
        folders.getChildren().add(KuboCard.small(t("add a folder"), () -> pickFolder.accept(
                paths.isEmpty() ? "/srv" : paths.get(paths.size() - 1), picked -> {
                    String clean = picked.length() > 1 ? picked.replaceAll("/+$", "") : picked;
                    if (!clean.isBlank() && !paths.contains(clean)) {
                        paths.add(clean);
                        drawFolders();
                        changed.run();
                    }
                })));
    }
}
