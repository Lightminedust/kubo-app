package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.FileCommands;
import com.kubo.model.files.Account;
import com.kubo.model.files.PermissionMode;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.files.BranchCanvas.MenuRequest;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.DirectoryChooser;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The card opened on an entry (right click) or on a folder's space (click): what can be done to it first, then
 * the chosen action's form in the same place. What cannot be done stays listed, locked, with the reason under the
 * pointer.
 */
final class ActionCard extends KuboCard {

    private static final double WIDTH = 330;
    private static final double WIDE = 700;

    private final FilesView view;
    private final RemoteEntry entry;
    private final RemoteEntry folder;
    private final Account account;

    ActionCard(FilesView view, MenuRequest request) {
        super(icon(request.entry() != null ? request.entry() : request.folder()),
                BranchStyle.color(request.entry() != null ? request.entry() : request.folder()),
                displayName(request.entry() != null ? request.entry() : request.folder()), "", view::closeCard);
        this.view = view;
        this.entry = request.entry();
        this.folder = request.folder();
        this.account = view.account();
        if (entry != null) {
            showEntryMenu();
        } else {
            showFolderMenu();
        }
    }

    boolean onEntry() {
        return entry != null;
    }

    // Menus

    void showEntryMenu() {
        RemoteEntry subject = entry;
        begin(subject, WIDTH);
        String removal = removalProblem(subject);
        VBox items = new VBox(1);
        if (subject.isDirectory()) {
            items.getChildren().add(item(Glyph.Kind.FOLDER, t("open"), t("double click"), enterProblem(subject), false,
                    () -> {
                        view.closeCard();
                        view.openFolder(subject);
                    }));
            view.repositoryOf(subject).ifPresent(repository -> {
                if (view.hasGitHub()) {
                    items.getChildren().add(item(Glyph.Kind.BRANCH, t("its git repository"), "", null, false, () -> {
                        view.closeCard();
                        view.openRepository(repository);
                    }));
                }
            });
        } else {
            // A picture, a sound or a film goes to the viewer first: an editor opening an MP4 shows a page of
            // bytes, and the first thing it would do is offer to save them back.
            Optional<com.kubo.model.media.MediaKind> shows = com.kubo.model.media.MediaKind.playable(subject.name());
            Optional<com.kubo.model.media.MediaKind> media = com.kubo.model.media.MediaKind.of(subject.name());
            if (shows.isPresent()) {
                com.kubo.model.media.MediaKind kind = shows.get();
                items.getChildren().add(item(Glyph.Kind.EYE, kind == com.kubo.model.media.MediaKind.IMAGE ? t("view")
                        : t("play"), t("enter"), enterProblem(subject), false, () -> {
                            view.closeCard();
                            view.view(subject, kind);
                        }));
            } else if (media.isPresent()) {
                // Named rather than silent: told there is no decoder for it, somebody knows to download it.
                items.getChildren().add(item(Glyph.Kind.EYE, t("play"), "", lower(
                        com.kubo.model.media.MediaKind.whyNot(subject.name()).orElse(null)), false, () -> { }));
            }
            boolean writable = account == null || view.elevated() || account.canWrite(subject);
            items.getChildren().add(item(Glyph.Kind.FILE, writable ? t("edit") : t("read"), "", editProblem(subject),
                    false, () -> {
                        view.closeCard();
                        view.edit(subject);
                    }));
        }
        items.getChildren().addAll(
                item(Glyph.Kind.DOWNLOAD, t("download"), "", downloadProblem(subject), false,
                        () -> showDownload(subject)),
                item(Glyph.Kind.TERMINAL, t("rename"), "F2", removal, false, this::showRename),
                item(Glyph.Kind.PLUS, t("copy to…"), "", copyProblem(subject), false,
                        () -> view.transfer(subject, folder, false)),
                item(Glyph.Kind.ARROWS, t("move to…"), "", removal, false, () -> view.transfer(subject, folder, true)),
                item(Glyph.Kind.LOCK, t("permissions"), "", modeProblem(subject), false,
                        () -> showPermissions(subject)),
                separator(),
                item(Glyph.Kind.TRASH, t("delete"), t("del"), removal, true, this::showDelete));
        add(items);
    }

    void showFolderMenu() {
        RemoteEntry subject = folder;
        begin(subject, WIDTH);
        setSubtitle(t("the space of this folder"));
        String create = !view.elevated() && !subject.readable() ? t("no permission to enter this folder")
                : gated() && !account.canCreateIn(subject) ? t("no write permission in this folder") : null;
        VBox items = new VBox(1,
                item(Glyph.Kind.FILE, t("new file"), "", create, false, () -> showCreate(false)),
                item(Glyph.Kind.FOLDER, t("new folder"), "", create, false, () -> showCreate(true)),
                item(Glyph.Kind.LOCK, t("permissions"), "", modeProblem(subject), false, () -> showPermissions(subject)),
                item(Glyph.Kind.DOWNLOAD, t("download this folder"), "", downloadProblem(subject), false,
                        () -> showDownload(subject)));
        if (view.hasGitHub()) {
            items.getChildren().add(separator());
            view.repositoryOf(subject).ifPresent(repository -> items.getChildren().add(item(Glyph.Kind.BRANCH,
                    t("this git repository"), "", null, false, () -> {
                        view.closeCard();
                        view.openRepository(repository);
                    })));
            items.getChildren().add(item(Glyph.Kind.PLUS, t("clone from github here"), "", null, false, () -> {
                view.closeCard();
                view.cloneInside(subject.path());
            }));
        }
        items.getChildren().addAll(
                separator(),
                item(Glyph.Kind.RESTART, t("read it again"), "", null, false, () -> {
                    view.closeCard();
                    view.changed(null, subject.path());
                }));
        add(items);
    }

    /** Back to a menu: its colour, its name, and what the account may do with it. */
    private void begin(RemoteEntry subject, double width) {
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        setAccent(icon(subject), BranchStyle.color(subject));
        setTitle(displayName(subject));
        Optional<PermissionMode> mode = PermissionMode.parseSymbolic(subject.permissions());
        setSubtitle(mode.isEmpty() ? subject.path() : mode.get().octal() + "  ·  " + subject.owner() + ":"
                + subject.group());
        setWidths(width);
        String access = accessText(account, subject, view.elevated());
        if (!access.isEmpty()) {
            add(line(access));
        }
    }

    // Forms

    void showRename() {
        form(Glyph.Kind.TERMINAL, BranchStyle.color(entry), t("rename"), entry.path(), WIDTH + 60);
        Field field = Field.text(t("its new name"), t("new name"), entry.name());
        section(t("name"), null, field);
        Button back = secondary(t("back"), this::showEntryMenu);
        Button apply = primary(t("rename"), () -> { });
        Runnable check = () -> {
            Optional<String> problem = FileCommands.nameProblem(field.text());
            field.say(problem.map(ActionCard::lower).orElse(""), false);
            apply.setDisable(problem.isPresent() || field.text().equals(entry.name()));
        };
        field.input().textProperty().addListener((observable, previous, text) -> check.run());
        check.run();
        apply.setOnAction(event -> {
            String name = field.text();
            String target = RemoteEntry.join(folder.path(), name);
            run(t("renaming"), List.of(apply, back, field), () -> view.browser().move(entry.path(), target), () -> {
                view.closeCard();
                view.forget(entry.path());
                view.changed(target, folder.path());
                view.notice(t("renamed  {0}  →  {1}", entry.name(), name), false);
            });
        });
        enter(field, apply);
        int dot = entry.isDirectory() ? -1 : entry.name().lastIndexOf('.');
        focus(field.input(), dot > 0 ? dot : entry.name().length());
    }

    void showDelete() {
        RemoteEntry subject = entry;
        form(Glyph.Kind.TRASH, RED, t("delete for good"), subject.path(), WIDTH + 60);
        boolean confirmByName = subject.isDirectory() && subject.childCount() != 0;
        Label scope = line(deletionScope(subject));
        Label warning = line(t("a server has no trash: this cannot be undone"));
        warning.setStyle("-fx-text-fill: #ff8095;");
        VBox box = new VBox(6, scope, warning);
        box.getStyleClass().add("kdanger");
        add(box);
        Button back = secondary(t("back"), this::showEntryMenu);
        Button delete = primary(t("delete it"), () -> { });
        Field confirm = null;
        if (confirmByName) {
            confirm = typedGuard(subject.name(), delete);
            add(confirm);
        }
        Field typed = confirm;
        delete.setOnAction(event -> run(t("deleting"), typed == null ? List.of(delete, back) : List.of(delete, back, typed),
                () -> view.browser().delete(subject), () -> {
                    view.closeCard();
                    view.forget(subject.path());
                    view.changed(null, folder.path());
                    view.notice(t("deleted  {0}", subject.path()), false);
                }));
        focus(confirmByName ? confirm.input() : back, -1);
    }

    void showCreate(boolean directory) {
        form(directory ? Glyph.Kind.FOLDER : Glyph.Kind.FILE, directory ? Color.web("#9d4dff") : GREEN,
                directory ? t("new folder") : t("new file"), t("in {0}", folder.path()), WIDTH + 60);
        Field field = Field.text(null, directory ? t("folder name") : t("file-name.txt"), "");
        section(t("its name"), directory ? t("an empty folder, with the server's usual mode.")
                : t("an empty file, opened in the editor right after."), field);
        Button back = secondary(t("back"), this::showFolderMenu);
        Button create = primary(t("create it"), () -> { });
        Runnable check = () -> {
            Optional<String> problem = FileCommands.nameProblem(field.text());
            field.say(field.text().isEmpty() ? "" : problem.map(ActionCard::lower).orElse(""), false);
            create.setDisable(problem.isPresent());
        };
        field.input().textProperty().addListener((observable, previous, text) -> check.run());
        check.run();
        create.setOnAction(event -> {
            String name = field.text();
            String path = RemoteEntry.join(folder.path(), name);
            Supplier<CommandEntry> action = directory
                    ? () -> view.browser().createFolder(path)
                    : () -> view.browser().createFile(path);
            run(t("creating"), List.of(create, back, field), action, () -> {
                view.closeCard();
                view.changed(path, folder.path());
                view.notice(t("created  {0}", path), false);
                if (!directory) {
                    view.edit(new RemoteEntry(name, path, RemoteEntry.Type.FILE, 0, Instant.now(), "", "", "", "",
                            RemoteEntry.UNKNOWN, true));
                }
            });
        });
        enter(field, create);
        focus(field.input(), 0);
    }

    void showDownload(RemoteEntry subject) {
        form(Glyph.Kind.DOWNLOAD, CYAN, t("download"), subject.path(), WIDTH + 90);
        Path[] target = {view.downloadFolder()};
        add(line(subject.isDirectory()
                ? t("the folder and all inside it, sent as one stream and rebuilt here. links are left out.")
                : t("this file, {0}.", Format.bytes(subject.sizeBytes()))));
        Label where = mono(target[0].toString());
        where.setWrapText(true);
        where.setMinHeight(Region.USE_PREF_SIZE);
        Button choose = smallQuiet(t("another folder…"), () -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle(t("Download {0} to", displayName(subject)));
            if (Files.isDirectory(target[0])) {
                chooser.setInitialDirectory(target[0].toFile());
            }
            File picked = getScene() == null ? null : chooser.showDialog(getScene().getWindow());
            if (picked != null) {
                target[0] = picked.toPath();
                where.setText(target[0].toString());
            }
        });
        HBox row = new HBox(10, Glyph.of(Glyph.Kind.LAPTOP, 15, CYAN), where, choose);
        row.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(where, Priority.ALWAYS);
        section(t("to this computer"), t("or open this pc, and drag entries of the tree onto it."), row);
        secondary(t("back"), entry != null ? this::showEntryMenu : this::showFolderMenu);
        Button download = primary(t("download"), () -> {
            if (!Files.isDirectory(target[0]) || !Files.isWritable(target[0])) {
                say(Tone.PROBLEM, t("this folder cannot be written"));
                return;
            }
            view.closeCard();
            view.download(subject, target[0]);
        });
        focus(download, -1);
    }

    void showPermissions(RemoteEntry subject) {
        form(Glyph.Kind.LOCK, VIOLET, t("permissions"), subject.path(), WIDE);
        PermissionMode mode = PermissionMode.parseSymbolic(subject.permissions()).orElseThrow();
        String lock = !gated() || account.canChangeMode(subject) ? null
                : t("only {0} (the owner) or root can change this mode. you can still read it here.", subject.owner());
        PermissionsPanel panel = new PermissionsPanel(subject, mode, lock);
        panel.setOnBack(entry != null ? this::showEntryMenu : this::showFolderMenu);
        panel.setOnApply(next -> {
            panel.working(t("applying {0}…", next.octal()));
            view.run(() -> view.browser().changeMode(subject.path(), next), result -> {
                if (result.success()) {
                    view.closeCard();
                    view.changed(subject.path(), RemoteEntry.parentOf(subject.path()).orElse(null));
                    view.notice(t("mode {0}  ({1})  set on  {2}", next.octal(), next.symbolic(), subject.path()),
                            false);
                } else {
                    panel.failed(FileCommands.problem(result));
                }
            });
        });
        add(panel);
    }

    /** A form in place of the menu: its own sign and colour, the path under its title. */
    private void form(Glyph.Kind icon, Color colour, String title, String detail, double width) {
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        setAccent(icon, colour);
        setTitle(title);
        setSubtitle(detail);
        setWidths(width);
    }

    // Reasons an action is not offered

    /**
     * True while the connected user's own permissions still decide what is offered. Root mode lifts them: the
     * command will run as root, so withholding the action would be telling the user something untrue.
     */
    private boolean gated() {
        return account != null && !view.elevated();
    }

    private String removalProblem(RemoteEntry subject) {
        if (folder == null) {
            return t("the server root cannot be changed");
        }
        if (gated() && !account.canRemove(subject, folder)) {
            return t("needs write permission on {0}", displayName(folder));
        }
        return null;
    }

    private String downloadProblem(RemoteEntry subject) {
        if (subject.path().equals("/")) {
            return t("the whole server cannot be downloaded");
        }
        if (subject.type() == RemoteEntry.Type.OTHER) {
            return t("not a regular file");
        }
        if (gated() && !account.canRead(subject)) {
            return t("no read permission");
        }
        return subject.isDirectory() ? enterProblem(subject) : null;
    }

    private String enterProblem(RemoteEntry subject) {
        if (view.elevated()) {
            return null;
        }
        return !subject.readable() || account != null && !account.canExecute(subject)
                ? t("no permission to enter") : null;
    }

    private String copyProblem(RemoteEntry subject) {
        if (folder == null) {
            return t("the server root cannot be copied");
        }
        if (gated() && !account.canRead(subject)) {
            return t("no read permission");
        }
        return subject.isDirectory() ? enterProblem(subject) : null;
    }

    private String editProblem(RemoteEntry subject) {
        if (subject.type() == RemoteEntry.Type.OTHER) {
            return t("not a regular file");
        }
        if (gated() && !account.canRead(subject)) {
            return t("no read permission");
        }
        if (subject.type() == RemoteEntry.Type.FILE && subject.sizeBytes() > FileCommands.MAX_EDIT_BYTES) {
            return t("too large to edit here ({0} at most)", Format.bytes(FileCommands.MAX_EDIT_BYTES));
        }
        return null;
    }

    private static String modeProblem(RemoteEntry subject) {
        if (subject.type() == RemoteEntry.Type.LINK) {
            return t("a link uses the mode of its target");
        }
        return PermissionMode.parseSymbolic(subject.permissions()).isEmpty() ? t("its mode is not read yet") : null;
    }

    private static String deletionScope(RemoteEntry subject) {
        return switch (subject.type()) {
            case DIRECTORY -> subject.childCount() > 0
                    ? t("this folder and all inside it: {0} entries at its first level, and all their content.", subject.childCount())
                    : subject.childCount() == 0 ? t("this empty folder.") : t("this folder and all inside it.");
            case LINK -> t("this link only: what it points to ({0}) stays.", subject.linkTarget());
            default -> t("this file, {0}.", Format.bytes(subject.sizeBytes()));
        };
    }

    /**
     * What the connected user may do with an entry, in words.
     */
    static String accessText(Account account, RemoteEntry subject, boolean elevated) {
        if (account == null) {
            return "";
        }
        if (elevated) {
            return t("root is on: everything is allowed");
        }
        if (account.isRoot()) {
            return t("you are root: everything is allowed");
        }
        if (PermissionMode.parseSymbolic(subject.permissions()).isEmpty()) {
            return t("your rights: not known yet");
        }
        boolean folder = subject.isDirectory();
        List<String> rights = new ArrayList<>();
        if (account.canRead(subject)) {
            rights.add(folder ? t("list") : t("read"));
        }
        if (account.canWrite(subject)) {
            rights.add(folder ? t("change inside") : t("write"));
        }
        if (account.canExecute(subject)) {
            rights.add(folder ? t("enter") : t("run"));
        }
        String as = t(" as {0}", t(account.classOf(subject).name().toLowerCase(java.util.Locale.ROOT)));
        return rights.isEmpty() ? t("you have no right here") + as : t("you can {0}", String.join(" · ", rights)) + as;
    }

    // Building blocks

    private void run(String working, List<Node> controls, Supplier<CommandEntry> action, Runnable done) {
        say(Tone.WORKING, working);
        controls.forEach(control -> control.setDisable(true));
        view.run(action, result -> {
            if (result.success()) {
                done.run();
            } else {
                say(Tone.PROBLEM, lower(FileCommands.problem(result)));
                controls.forEach(control -> control.setDisable(false));
            }
        });
    }

    private void setWidths(double width) {
        setPrefWidth(width);
        setMinWidth(width);
        setMaxWidth(width);
    }

    /**
     * One thing to do: its sign, its word, its key. One that cannot be done is locked, with why under the pointer.
     */
    private static Node item(Glyph.Kind icon, String text, String key, String blocked, boolean danger,
                             Runnable run) {
        // A line of a terminal menu: a cursor that shows on the line under the pointer, the word, its key.
        Label cursor = new Label("›");
        cursor.getStyleClass().add("kmenu-cursor");
        cursor.setMinWidth(10);
        Label name = new Label(text);
        name.getStyleClass().add("kmenu-name");
        name.setMnemonicParsing(false);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label hint = new Label(blocked != null ? t("locked") : key);
        hint.getStyleClass().add("ktile-line");
        HBox graphic = new HBox(6, cursor, name, spacer, hint);
        graphic.setAlignment(Pos.CENTER_LEFT);
        Button button = new Button(null, graphic);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.getStyleClass().add("kmenu-item");
        button.setFocusTraversable(false);
        if (danger) {
            button.getStyleClass().add("kmenu-danger");
        }
        button.setMaxWidth(Double.MAX_VALUE);
        graphic.prefWidthProperty().bind(button.widthProperty().subtract(22));
        if (blocked != null) {
            button.getStyleClass().add("kmenu-locked");
            Tooltip tip = new Tooltip(blocked);
            tip.setWrapText(true);
            tip.setMaxWidth(320);
            tip.setShowDelay(javafx.util.Duration.millis(120));
            button.setTooltip(tip);
        } else {
            button.setOnAction(event -> run.run());
        }
        return button;
    }

    private static Region separator() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox.setMargin(rule, new javafx.geometry.Insets(5, 4, 5, 4));
        return rule;
    }

    private static void enter(Field field, Button button) {
        if (field.input() instanceof TextField text) {
            text.setOnAction(event -> {
                if (!button.isDisabled()) {
                    button.fire();
                }
            });
        }
    }

    private static void focus(Node node, int caret) {
        Platform.runLater(() -> {
            node.requestFocus();
            if (node instanceof TextField field && caret >= 0) {
                field.selectRange(0, caret);
            }
        });
    }

    private static Glyph.Kind icon(RemoteEntry subject) {
        return switch (subject.type()) {
            case DIRECTORY -> Glyph.Kind.FOLDER;
            case LINK -> Glyph.Kind.LINK;
            default -> Glyph.Kind.FILE;
        };
    }

    static String displayName(RemoteEntry subject) {
        return subject.path().equals("/") ? "/" : subject.name();
    }

    static String typeName(RemoteEntry entry) {
        return switch (entry.type()) {
            case DIRECTORY -> t("folder");
            case LINK -> t("link");
            case OTHER -> t("special");
            case FILE -> entry.extension().isEmpty() ? t("file")
                    : t("{0} file", entry.extension().toLowerCase(java.util.Locale.ROOT));
        };
    }

    private static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        // A line apt or the shell wrote in capitals reads as shouting here; anything else keeps its case past the
        // first letter, so a name such as SSH stays one.
        if (text.chars().filter(Character::isLetter).allMatch(Character::isUpperCase)) {
            return text.toLowerCase(java.util.Locale.ROOT);
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
