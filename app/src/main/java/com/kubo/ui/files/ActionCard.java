package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.FileCommands;
import com.kubo.files.Trash;
import com.kubo.model.files.Account;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.PermissionMode;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.files.BranchCanvas.MenuRequest;
import com.kubo.ui.look.Worn;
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
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The card opened on an entry (right click) or on a folder's space (click): what can be done to it first, then
 * the chosen action's form in the same place. What cannot be done stays listed, locked, with the reason under the
 * pointer.
 */
final class ActionCard extends KuboCard {

    static final double WIDTH = 330;
    static final double WIDE = 700;

    private final FilesView view;
    private final RemoteEntry entry;
    private final RemoteEntry folder;
    /** The entries picked together this card is about; one or none for a card on a single entry or a folder. */
    private final List<RemoteEntry> several;
    private final Account account;
    /** The step on screen, shown again when root comes on or off; null for a form holding what was typed. */
    private Runnable shown;

    ActionCard(FilesView view, MenuRequest request) {
        super(icon(request.entry() != null ? request.entry() : request.folder()),
                BranchStyle.color(request.entry() != null ? request.entry() : request.folder()),
                displayName(request.entry() != null ? request.entry() : request.folder()), "", view::closeCard);
        this.view = view;
        this.entry = request.entry();
        this.folder = request.folder();
        this.several = request.together();
        this.account = view.account();
        if (entry != null) {
            menu().run();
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
        if (view.archives().inside(subject.path())) {
            showMemberMenu();
            return;
        }
        begin(subject, WIDTH);
        shown = this::showEntryMenu;
        String removal = removalProblem(subject);
        boolean archive = view.archives().opens(subject);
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
        } else if (archive) {
            // Opened like a folder: what it holds is listed once, then read from memory.
            String read = openProblem(subject, true);
            items.getChildren().addAll(
                    item(Glyph.Kind.FOLDER, t("explore"), t("double click"), read, false, () -> {
                        view.closeCard();
                        view.openFolder(subject);
                    }),
                    item(Glyph.Kind.BOX, t("extract here"), "", firstOf(read, createProblem(folder)), false,
                            () -> extractHere(subject)),
                    item(Glyph.Kind.BOX, t("extract to…"), "", read, false, () -> showUnpack(subject, null)),
                    item(Glyph.Kind.CHECK, t("test it"), "", read, false, () -> testArchive(subject)));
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
            boolean database = com.kubo.ui.StructuredView.formatOf(subject.name())
                    .filter(format -> format == com.kubo.ui.StructuredView.Format.SQLITE).isPresent();
            if (shows.isEmpty()) {
                // Read first: shown for what it holds, a JSON as a tree, an SQL dump as its tables.
                items.getChildren().add(item(Glyph.Kind.EYE, t("open"), t("enter"), openProblem(subject, database),
                        false, () -> {
                            view.closeCard();
                            view.open(subject);
                        }));
            }
            if (!database) {
                boolean writable = account == null || view.elevated() || account.canWrite(subject);
                items.getChildren().add(item(Glyph.Kind.FILE, t("edit"), "", writable ? editProblem(subject)
                        : t("no write permission"), false, () -> {
                            view.closeCard();
                            view.edit(subject);
                        }));
            }
        }
        items.getChildren().addAll(
                item(Glyph.Kind.DOWNLOAD, t("download"), "", downloadProblem(subject), false,
                        () -> showDownload(subject)),
                item(Glyph.Kind.TERMINAL, t("rename"), "F2", removal, false, this::showRename),
                item(Glyph.Kind.PLUS, t("copy to…"), "", copyProblem(subject), false,
                        () -> view.transfer(subject, folder, false)),
                item(Glyph.Kind.ARROWS, t("move to…"), "", removal, false, () -> view.transfer(subject, folder, true)));
        String peer = view.peerName();
        if (peer != null) {
            String send = firstOf(copyProblem(subject), view.peerProblem());
            items.getChildren().addAll(
                    item(Glyph.Kind.SERVER, t("copy to {0}", peer), view.peerFolderName(), send, false, () -> {
                        view.closeCard();
                        view.sendToPeer(subject, folder, false);
                    }),
                    item(Glyph.Kind.SERVER, t("move to {0}", peer), view.peerFolderName(), firstOf(removal, send),
                            false, () -> {
                                view.closeCard();
                                view.sendToPeer(subject, folder, true);
                            }));
        }
        if (!archive) {
            String pack = firstOf(copyProblem(subject), createProblem(folder));
            items.getChildren().addAll(
                    item(Glyph.Kind.PACKAGE, t("archive here"), "tar.gz", pack, false,
                            () -> packHere(folder.path(), subject.name(), PackForm.base(subject))),
                    item(Glyph.Kind.PACKAGE, t("archive…"), "", pack, false,
                            () -> showPack(folder.path(), List.of(subject.name()))));
        }
        items.getChildren().addAll(
                item(Glyph.Kind.LOCK, t("permissions"), "", modeProblem(subject), false,
                        () -> showPermissions(subject)),
                item(Glyph.Kind.EYE, t("properties"), t("alt+enter"), null, false, () -> showProperties(subject)),
                item(Glyph.Kind.LINK, t("copy path"), "ctrl+c", null, false, () -> {
                    view.closeCard();
                    view.copyPath(subject);
                }),
                separator(),
                item(Glyph.Kind.TRASH, t("delete"), t("del"), removal, true, this::showDelete));
        add(items);
    }

    /** An entry inside an archive: read straight out of it, saved on this computer, extracted on the server. */
    void showMemberMenu() {
        RemoteEntry subject = entry;
        RemoteEntry archive = view.archives().knownHolder(subject.path());
        beginInside(subject, archive);
        shown = this::showMemberMenu;
        Optional<Archives.Located> located = view.archives().locate(subject.path());
        String gone = located.isPresent() && archive != null ? null : t("being read again");
        boolean nested = view.archives().opens(subject);
        VBox items = new VBox(1);
        if (subject.isDirectory() || nested) {
            items.getChildren().add(item(Glyph.Kind.FOLDER, nested ? t("explore") : t("open"), t("double click"),
                    gone, false, () -> {
                        view.closeCard();
                        view.openFolder(subject);
                    }));
        }
        if (!subject.isDirectory()) {
            ArchiveMember leads = located.map(FilesView::followed).orElse(null);
            String read = gone != null ? gone
                    : leads == null ? t("leads out of the archive")
                    : leads.isDirectory() ? t("a folder")
                    : nested || com.kubo.model.media.MediaKind.of(subject.name()).isPresent() ? t("extract it first")
                    : null;
            String save = gone != null ? gone : leads == null || leads.isDirectory() ? t("extract it first") : null;
            items.getChildren().addAll(
                    item(Glyph.Kind.EYE, t("read"), nested ? "" : t("enter"), read, false, () -> {
                        view.closeCard();
                        view.readMember(subject);
                    }),
                    item(Glyph.Kind.DOWNLOAD, t("download"), "", save, false, () -> showDownload(subject)));
        }
        items.getChildren().addAll(
                item(Glyph.Kind.BOX, t("extract here"), "", gone, false, () -> extractMemberHere(archive, subject)),
                item(Glyph.Kind.BOX, t("extract to…"), "", gone, false,
                        () -> showUnpack(archive, located.get().member().path())),
                separator(),
                item(Glyph.Kind.EYE, t("properties"), t("alt+enter"), null, false, () -> showProperties(subject)),
                item(Glyph.Kind.LINK, t("copy path"), "ctrl+c", null, false, () -> {
                    view.closeCard();
                    view.copyPath(subject);
                }));
        add(items);
    }

    /** Several entries picked together: what can be done to all of them at once. */
    void showTogetherMenu() {
        beginTogether();
        shown = this::showTogetherMenu;
        VBox items = new VBox(1);
        if (view.archives().archiveOrInside(folder)) {
            items.getChildren().add(item(Glyph.Kind.LINK, t("copy their paths"), "ctrl+c", null, false, () -> {
                view.closeCard();
                view.copyPaths(several);
            }));
            add(items);
            return;
        }
        String copies = first(this::copyProblem);
        String removal = first(this::removalProblem);
        items.getChildren().addAll(
                item(Glyph.Kind.DOWNLOAD, t("download"), "", first(this::downloadProblem), false, this::showDownloadAll),
                item(Glyph.Kind.PLUS, t("copy to…"), "", copies, false, () -> view.transfer(several, folder, false)),
                item(Glyph.Kind.ARROWS, t("move to…"), "", removal, false, () -> view.transfer(several, folder, true)));
        String peer = view.peerName();
        if (peer != null) {
            String send = firstOf(copies, view.peerProblem());
            items.getChildren().addAll(
                    item(Glyph.Kind.SERVER, t("copy to {0}", peer), view.peerFolderName(), send, false, () -> {
                        view.closeCard();
                        several.forEach(one -> view.sendToPeer(one, folder, false));
                    }),
                    item(Glyph.Kind.SERVER, t("move to {0}", peer), view.peerFolderName(), firstOf(removal, send), false,
                            () -> {
                                view.closeCard();
                                several.forEach(one -> view.sendToPeer(one, folder, true));
                            }));
        }
        items.getChildren().addAll(
                item(Glyph.Kind.PACKAGE, t("archive…"), "", firstOf(copies, createProblem(folder)), false,
                        this::showPackAll),
                item(Glyph.Kind.LINK, t("copy their paths"), "ctrl+c", null, false, () -> {
                    view.closeCard();
                    view.copyPaths(several);
                }),
                separator(),
                item(Glyph.Kind.TRASH, t("delete"), t("del"), removal, true, this::showDelete));
        add(items);
    }

    private void beginTogether() {
        clearBody();
        clearActions();
        unpin();
        body().setDisable(false);
        say(Tone.NOTE, "");
        setAccent(Glyph.Kind.FILE, BranchStyle.FOLDER);
        setMark(t("files"));
        setTitle(t("{0} picked", Format.count(several.size())));
        setSubtitle(folder.path());
        setWidths(WIDTH);
    }

    /** Why the first of the entries picked that cannot be acted on cannot, named; null when all can. */
    private String first(java.util.function.Function<RemoteEntry, String> problem) {
        for (RemoteEntry one : several) {
            String why = problem.apply(one);
            if (why != null) {
                return one.name() + "  ·  " + why;
            }
        }
        return null;
    }

    private static String firstOf(String first, String second) {
        return first != null ? first : second;
    }

    void showFolderMenu() {
        RemoteEntry subject = folder;
        if (view.archives().opens(subject) || view.archives().inside(subject.path())) {
            showArchiveSpaceMenu();
            return;
        }
        begin(subject, WIDTH);
        shown = this::showFolderMenu;
        String create = createProblem(subject);
        String above = RemoteEntry.parentOf(subject.path()).orElse(null);
        RemoteEntry holder = view.holderOf(subject.path()).orElse(null);
        String pack = above == null ? "/" : firstOf(downloadProblem(subject), holder == null ? null
                : createProblem(holder));
        VBox items = new VBox(1,
                item(Glyph.Kind.FILE, t("new file"), "", create, false, () -> showCreate(false)),
                item(Glyph.Kind.FOLDER, t("new folder"), "", create, false, () -> showCreate(true)),
                item(Glyph.Kind.EYE, t("find…"), "ctrl+f", enterProblem(subject), false, this::showFind),
                item(Glyph.Kind.PACKAGE, t("archive this folder"), "tar.gz", pack, false,
                        () -> packHere(above, subject.name(), subject.name())),
                item(Glyph.Kind.PACKAGE, t("archive…"), "", pack, false,
                        () -> showPack(above, List.of(subject.name()))),
                item(Glyph.Kind.LOCK, t("permissions"), "", modeProblem(subject), false, () -> showPermissions(subject)),
                item(Glyph.Kind.DOWNLOAD, t("download this folder"), "", downloadProblem(subject), false,
                        () -> showDownload(subject)));
        String peer = view.peerName();
        if (peer != null) {
            RemoteEntry parent = above == null ? null : RemoteEntry.folder(above);
            items.getChildren().add(item(Glyph.Kind.SERVER, t("copy to {0}", peer), view.peerFolderName(),
                    firstOf(downloadProblem(subject), view.peerProblem()), false, () -> {
                        view.closeCard();
                        view.sendToPeer(subject, parent, false);
                    }));
        }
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
                item(Glyph.Kind.RESTART, t("read it again"), "F5", null, false, () -> {
                    view.closeCard();
                    view.changed(null, subject.path());
                }),
                item(Glyph.Kind.EYE, t("properties"), t("alt+enter"), null, false, () -> showProperties(subject)));
        add(items);
    }

    /** The space of an archive open in the tree, or of a folder in one: found, extracted, tested; nothing written. */
    private void showArchiveSpaceMenu() {
        RemoteEntry subject = folder;
        RemoteEntry archive = view.archives().opens(subject) ? subject : view.archives().knownHolder(subject.path());
        if (archive == null) {
            begin(subject, WIDTH);
            return;
        }
        beginInside(subject, archive);
        shown = this::showFolderMenu;
        boolean whole = archive.path().equals(subject.path());
        String inner = whole ? null : view.archives().at(archive.path())
                .flatMap(index -> index.inner(subject.path())).orElse(null);
        String gone = whole || inner != null ? null : t("being read again");
        VBox items = new VBox(1,
                item(Glyph.Kind.EYE, t("find…"), "ctrl+f", null, false, this::showFind),
                item(Glyph.Kind.BOX, whole ? t("extract here") : t("extract this folder here"), "", gone, false, () -> {
                    if (whole) {
                        extractHere(archive);
                    } else {
                        extractMemberHere(archive, subject);
                    }
                }),
                item(Glyph.Kind.BOX, t("extract to…"), "", gone, false, () -> showUnpack(archive, inner)),
                item(Glyph.Kind.CHECK, whole ? t("test it") : t("test the archive"), "", null, false,
                        () -> testArchive(archive)));
        if (whole && !view.archives().inside(archive.path())) {
            items.getChildren().add(item(Glyph.Kind.DOWNLOAD, t("download"), "", downloadProblem(archive), false,
                    () -> showDownload(archive)));
        }
        items.getChildren().addAll(
                separator(),
                item(Glyph.Kind.RESTART, t("read it again"), "F5", null, false, () -> {
                    view.closeCard();
                    view.readArchiveAgain(archive.path());
                }),
                item(Glyph.Kind.EYE, t("properties"), t("alt+enter"), null, false, () -> showProperties(subject)));
        add(items);
    }

    /** The head of a card on an archive or on what it holds: where it is, not rights the server never applies. */
    private void beginInside(RemoteEntry subject, RemoteEntry archive) {
        clearBody();
        clearActions();
        unpin();
        body().setDisable(false);
        say(Tone.NOTE, "");
        boolean itself = archive != null && archive.path().equals(subject.path());
        setAccent(itself ? Glyph.Kind.BOX : icon(subject), itself ? ArchivePicture.ARCHIVE : BranchStyle.color(subject));
        if (itself) {
            setMark(t("archive"));
        }
        setTitle(displayName(subject));
        String tag = view.archives().tagOf(subject.path()).orElse("");
        setSubtitle(itself ? tag + (subject.sizeBytes() >= 0 ? "  ·  " + Format.bytes(subject.sizeBytes()) : "")
                : archive == null ? subject.path() : t("in {0}", archive.name()));
        setWidths(WIDTH);
    }

    /** Back to a menu: its colour, its name, and what the account may do with it. */
    private void begin(RemoteEntry subject, double width) {
        clearBody();
        clearActions();
        unpin();
        body().setDisable(false);
        say(Tone.NOTE, "");
        boolean archive = view.archives().opens(subject);
        setAccent(archive ? Glyph.Kind.BOX : icon(subject), archive ? ArchivePicture.ARCHIVE : BranchStyle.color(subject));
        if (archive) {
            setMark(t("archive"));
        }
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
        section(t("name"), field);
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

    /** What this card would delete: the entry it is on, or those picked with it. */
    private List<RemoteEntry> subjects() {
        return several.size() > 1 ? several : List.of(entry);
    }

    /** Deleting asks where to: the trash, from where it can come back, or nowhere. */
    void showDelete() {
        List<RemoteEntry> subjects = subjects();
        if (subjects.stream().anyMatch(one -> Trash.inside(one.path()))) {
            showDeleteForGood();
            return;
        }
        form(Glyph.Kind.TRASH, BranchStyle.LINK, subjects.size() == 1 ? displayName(subjects.get(0))
                : t("{0} picked", Format.count(subjects.size())), subjects.size() == 1 ? subjects.get(0).path()
                : folder.path(), WIDTH + 60);
        add(line(scope(subjects)));
        add(line(t("can be put back, frees its room once the trash is emptied")));
        Button back = secondary(t("back"), menu());
        Button good = secondary(t("for good…"), this::showDeleteForGood);
        Button trash = primary(t("to the trash"), () -> { });
        trash.setOnAction(event -> {
            List<Button> controls = List.of(trash, good, back);
            say(Tone.WORKING, t("moving to the trash"));
            controls.forEach(control -> control.setDisable(true));
            view.work(() -> view.browser().throwAway(subjects.stream().map(RemoteEntry::path).toList()), result -> {
                List<Trash.Went> went = result == null ? List.of() : result.went();
                String refused = refused(result == null ? null : result.entry(), went, subjects.size());
                if (refused == null) {
                    view.closeCard();
                }
                view.thrown(went, folder.path());
                if (refused != null) {
                    say(Tone.PROBLEM, refused);
                    good.setDisable(false);
                    back.setDisable(false);
                }
            });
        });
        focus(trash, -1);
    }

    /** Why something is not in the trash, or null when all of it is. */
    private static String refused(CommandEntry entry, List<Trash.Went> went, int asked) {
        for (Trash.Went one : went) {
            String name = RemoteEntry.folder(one.path()).name();
            switch (one.fate()) {
                case MOUNTED -> {
                    return name + "  ·  " + t("a disk is mounted there");
                }
                case NONE -> {
                    return name + "  ·  " + t("no trash can be made on its disk");
                }
                case FAILED -> {
                    return name + "  ·  " + lower(one.why());
                }
                default -> { }
            }
        }
        return went.size() >= asked ? null
                : entry == null || entry.error().isBlank() ? t("no answer") : lower(FileCommands.problem(entry));
    }

    private void showDeleteForGood() {
        List<RemoteEntry> subjects = subjects();
        RemoteEntry subject = subjects.get(0);
        boolean one = subjects.size() == 1;
        form(Glyph.Kind.TRASH, RED, t("delete for good"), one ? subject.path() : folder.path(), WIDTH + 60);
        boolean guarded = !one || subject.isDirectory() && subject.childCount() != 0;
        Label scope = line(scope(subjects));
        Label warning = line(t("cannot be undone"));
        Worn.style(warning, "-fx-text-fill: #ff8095;");
        VBox box = new VBox(6, scope, warning);
        box.getStyleClass().add("kdanger");
        add(box);
        Button back = secondary(t("back"), Trash.inside(subject.path()) ? menu() : this::showDelete);
        Button delete = primary(one ? t("delete it") : t("delete them"), () -> { });
        Field confirm = null;
        if (guarded) {
            confirm = typedGuard(one ? subject.name() : String.valueOf(subjects.size()), delete);
            add(confirm);
        }
        Field typed = confirm;
        delete.setOnAction(event -> run(t("deleting"), typed == null ? List.of(delete, back) : List.of(delete, back, typed),
                () -> one ? view.browser().delete(subject) : view.browser().deleteAll(subjects), () -> {
                    view.closeCard();
                    subjects.forEach(gone -> view.forget(gone.path()));
                    view.changed(null, folder.path());
                    view.notice(one ? t("deleted  {0}", subject.path())
                            : t("{0} entries deleted", Format.count(subjects.size())), false);
                }));
        focus(guarded ? confirm.input() : back, -1);
    }

    private static String scope(List<RemoteEntry> subjects) {
        if (subjects.size() == 1) {
            return deletionScope(subjects.get(0));
        }
        long folders = subjects.stream().filter(RemoteEntry::isDirectory).count();
        String count = t("{0} entries", Format.count(subjects.size()));
        return folders == 0 ? count + "  ·  " + Format.bytes(subjects.stream().mapToLong(RemoteEntry::sizeBytes).sum())
                : count + "  ·  " + (folders == 1 ? t("1 folder and all inside")
                : t("{0} folders and all inside", Format.count(folders)));
    }

    /** Every entry picked saved in one folder of this computer. */
    void showDownloadAll() {
        download(several, folder.path());
    }

    void showPackAll() {
        showPack(folder.path(), several.stream().map(RemoteEntry::name).toList());
    }

    void showCreate(boolean directory) {
        form(directory ? Glyph.Kind.FOLDER : Glyph.Kind.FILE, directory ? Color.web("#9d4dff") : GREEN,
                directory ? t("new folder") : t("new file"), t("in {0}", folder.path()), WIDTH + 60);
        Field field = Field.text(null, directory ? t("folder name") : t("file-name.txt"), "");
        section(t("its name"), field);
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
        download(List.of(subject), subject.path());
    }

    private void download(List<RemoteEntry> subjects, String detail) {
        form(Glyph.Kind.DOWNLOAD, CYAN, t("download"), detail, WIDTH + 90);
        Path[] target = {view.downloadFolder()};
        boolean links = subjects.stream().anyMatch(RemoteEntry::isDirectory);
        add(line((subjects.size() == 1 ? "" : t("{0} entries", Format.count(subjects.size())) + "  ·  ")
                + (links ? t("links left out")
                : Format.bytes(subjects.stream().mapToLong(RemoteEntry::sizeBytes).sum()))));
        Label where = mono(target[0].toString());
        where.setWrapText(true);
        where.setMinHeight(Region.USE_PREF_SIZE);
        Button choose = smallQuiet(t("another folder…"), () -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle(t("Download {0} to", subjects.size() == 1 ? displayName(subjects.get(0))
                    : t("{0} entries", subjects.size())));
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
        section(t("to this computer"), row);
        secondary(t("back"), menu());
        Button download = primary(t("download"), () -> {
            if (!Files.isDirectory(target[0]) || !Files.isWritable(target[0])) {
                say(Tone.PROBLEM, t("this folder cannot be written"));
                return;
            }
            view.closeCard();
            subjects.forEach(subject -> view.download(subject, target[0]));
        });
        focus(download, -1);
    }

    void showPermissions(RemoteEntry subject) {
        form(Glyph.Kind.LOCK, VIOLET, t("permissions"), subject.path(), WIDE);
        PermissionMode mode = PermissionMode.parseSymbolic(subject.permissions()).orElseThrow();
        String lock = !gated() || account.canChangeMode(subject) ? null
                : t("only {0} or root", subject.owner());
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

    // Archives

    /** Where "here" is for an archive: the folder of the server holding it, or holding the outermost one around it. */
    private String besideArchive(RemoteEntry archive) {
        return view.archives().inside(archive.path()) ? view.archives().serverFolder(archive.path())
                : RemoteEntry.parentOf(archive.path()).orElse("/");
    }

    /** The whole archive extracted beside it in one click: its one top folder, else a new folder named after it. */
    private void extractHere(RemoteEntry archive) {
        String destination = besideArchive(archive);
        withIndex(archive, index -> {
            ArchiveCommands.Extraction what;
            try {
                what = UnpackForm.whole(index, archive.name(), destination, ArchiveCommands.Placement.AUTO,
                        UnpackForm.folderName(archive.name()), false, false);
            } catch (IllegalArgumentException refused) {
                say(Tone.PROBLEM, lower(refused.getMessage()));
                return;
            }
            view.closeCard();
            view.extract(archive.path(), what, index.listing().members().size());
        }, card -> card.extractHere(archive));
    }

    /** One entry of an archive, file or folder, extracted beside the archive under a name of its own. */
    private void extractMemberHere(RemoteEntry archive, RemoteEntry subject) {
        String destination = besideArchive(archive);
        withIndex(archive, index -> {
            Optional<ArchiveMember> member = index.inner(subject.path()).flatMap(index::member);
            if (member.isEmpty()) {
                say(Tone.PROBLEM, t("not in the archive"));
                return;
            }
            ArchiveCommands.Extraction what;
            try {
                what = UnpackForm.member(index, member.get(), destination, false);
            } catch (IllegalArgumentException refused) {
                say(Tone.PROBLEM, lower(refused.getMessage()));
                return;
            }
            view.closeCard();
            view.extract(archive.path(), what, UnpackForm.count(index, member.get()));
        }, card -> card.extractMemberHere(archive, subject));
    }

    /** Reads an archive to its end, to say whether it is whole. */
    private void testArchive(RemoteEntry archive) {
        withIndex(archive, index -> {
            view.closeCard();
            view.test(archive.path());
        }, card -> card.testArchive(archive));
    }

    /**
     * What an archive holds, read first when it is not in memory: the card says so meanwhile and takes no other
     * click; a program the server lacks to read it is offered to install, then the same is asked again.
     */
    private void withIndex(RemoteEntry archive, Consumer<ArchiveIndex> then, Consumer<ActionCard> again) {
        say(Tone.WORKING, t("reading {0}", displayName(archive)));
        body().setDisable(true);
        view.withArchive(archive, index -> {
            body().setDisable(false);
            say(Tone.NOTE, "");
            then.accept(index);
        }, listing -> {
            body().setDisable(false);
            if (!listing.missing().isEmpty()) {
                showInstall(listing.missing(), () -> view.cardFor(archive.path(), again));
                return;
            }
            say(Tone.PROBLEM, lower(listing.error()));
        });
    }

    /** Packs in one click: a tar.gz beside what it packs, named after it and the time, never over another. */
    private void packHere(String where, String name, String base) {
        say(Tone.WORKING, t("reading the server…"));
        body().setDisable(true);
        view.withTools(tools -> {
            body().setDisable(false);
            say(Tone.NOTE, "");
            String missing = tools.missingToWrite(ArchiveFormat.TAR_GZ);
            if (!missing.isEmpty()) {
                showInstall(missing, () -> view.cardFor(RemoteEntry.join(where, name),
                        card -> card.packHere(where, name, base)));
                return;
            }
            String output = RemoteEntry.join(where, PackForm.freeName(view.entriesOf(where), base,
                    ArchiveFormat.TAR_GZ));
            view.closeCard();
            view.pack(where, List.of(name), output, ArchiveFormat.TAR_GZ, false, 0);
        });
    }

    void showPack(String where, List<String> picked) {
        PackForm.show(this, view, where, picked, menu());
    }

    /**
     * @param inner the entry of the archive to extract, or null for all of it
     */
    void showUnpack(RemoteEntry archive, String inner) {
        UnpackForm.show(this, view, archive, inner, menu());
    }

    // Finding, properties, installs

    void showFind() {
        FindForm.show(this, view, folder != null ? folder : entry, menu());
    }

    void showProperties(RemoteEntry subject) {
        PropertiesForm.show(this, view, subject, menu(), false);
    }

    /** The same, the folder counted at once. */
    void showCounted(RemoteEntry subject) {
        PropertiesForm.show(this, view, subject, menu(), true);
    }

    /**
     * A program the server lacks for what was asked, offered to install.
     *
     * @param then what was asked, asked again once it is installed
     */
    void showInstall(String program, Runnable then) {
        InstallForm.show(this, view, program, shown, then);
    }

    /** Keeps how to show the step on screen again, once what it may offer changes. */
    void remember(Runnable again) {
        shown = again;
    }

    /** Root came on or off: the step on screen is shown again with what it now allows. */
    void rootChanged() {
        if (shown != null) {
            shown.run();
        }
    }

    /** A card wide enough for a drawing and its facts, as the tree's room allows. */
    double wideWidth() {
        double room = view.getWidth() > 0 ? view.getWidth() - 140 : 600;
        return Math.max(WIDTH + 90, Math.min(600, room));
    }

    /** The menu this card opened on, to go back to. */
    private Runnable menu() {
        return entry == null ? this::showFolderMenu : several.size() > 1 ? this::showTogetherMenu : this::showEntryMenu;
    }

    /** A form in place of the menu: its own sign and colour, the path under its title. */
    void form(Glyph.Kind icon, Color colour, String title, String detail, double width) {
        clearBody();
        clearActions();
        unpin();
        body().setDisable(false);
        shown = null;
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
    boolean gated() {
        return account != null && !view.elevated();
    }

    /** Why nothing can be created in a folder, or null. */
    private String createProblem(RemoteEntry where) {
        if (where == null) {
            return "/";
        }
        if (!view.elevated() && !where.readable()) {
            return t("no access");
        }
        return gated() && !account.canCreateIn(where) ? t("not writable") : null;
    }

    private String removalProblem(RemoteEntry subject) {
        if (folder == null) {
            return "/";
        }
        if (gated() && !account.canRemove(subject, folder)) {
            return t("needs write permission on {0}", displayName(folder));
        }
        return null;
    }

    private String downloadProblem(RemoteEntry subject) {
        if (subject.path().equals("/")) {
            return "/";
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
            return "/";
        }
        if (gated() && !account.canRead(subject)) {
            return t("no read permission");
        }
        return subject.isDirectory() ? enterProblem(subject) : null;
    }

    private String openProblem(RemoteEntry subject, boolean database) {
        if (subject.type() == RemoteEntry.Type.OTHER) {
            return t("not a regular file");
        }
        if (gated() && !account.canRead(subject)) {
            return t("no read permission");
        }
        if (!database && subject.type() == RemoteEntry.Type.FILE && subject.sizeBytes() > FileCommands.MAX_READ_BYTES) {
            return t("over {0}", Format.bytes(FileCommands.MAX_READ_BYTES));
        }
        return null;
    }

    private String editProblem(RemoteEntry subject) {
        if (subject.type() == RemoteEntry.Type.OTHER) {
            return t("not a regular file");
        }
        if (gated() && !account.canRead(subject)) {
            return t("no read permission");
        }
        if (subject.type() == RemoteEntry.Type.FILE && subject.sizeBytes() > FileCommands.MAX_EDIT_BYTES) {
            return t("over {0}", Format.bytes(FileCommands.MAX_EDIT_BYTES));
        }
        return null;
    }

    private static String modeProblem(RemoteEntry subject) {
        if (subject.type() == RemoteEntry.Type.LINK) {
            return t("link");
        }
        return PermissionMode.parseSymbolic(subject.permissions()).isEmpty() ? t("its mode is not read yet") : null;
    }

    private static String deletionScope(RemoteEntry subject) {
        return switch (subject.type()) {
            case DIRECTORY -> subject.childCount() > 0
                    ? subject.childCount() == 1 ? t("1 entry and all inside")
                    : t("{0} entries and all inside", subject.childCount())
                    : subject.childCount() == 0 ? t("empty folder") : t("and all inside");
            case LINK -> t("the link only, {0} stays", subject.linkTarget());
            default -> Format.bytes(subject.sizeBytes());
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
            return "root";
        }
        if (account.isRoot()) {
            return "root";
        }
        if (PermissionMode.parseSymbolic(subject.permissions()).isEmpty()) {
            return t("unknown");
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
        return (rights.isEmpty() ? t("none") : String.join(" · ", rights)) + as;
    }

    // Building blocks

    void run(String working, List<Node> controls, Supplier<CommandEntry> action, Runnable done) {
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

    void setWidths(double width) {
        setPrefWidth(width);
        setMinWidth(width);
        setMaxWidth(width);
    }

    /**
     * One thing to do: its sign, its word, its key. One that cannot be done is locked, with why under the pointer.
     */
    static Node item(Glyph.Kind icon, String text, String key, String blocked, boolean danger,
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

    static Region separator() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox.setMargin(rule, new javafx.geometry.Insets(5, 4, 5, 4));
        return rule;
    }

    static void enter(Field field, Button button) {
        if (field.input() instanceof TextField text) {
            text.setOnAction(event -> {
                if (!button.isDisabled()) {
                    button.fire();
                }
            });
        }
    }

    static void focus(Node node, int caret) {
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
            case FILE -> com.kubo.files.ArchiveFormat.ofName(entry.name())
                    .map(format -> t("{0} archive", format.tag()))
                    .orElseGet(() -> entry.extension().isEmpty() ? t("file")
                            : t("{0} file", entry.extension().toLowerCase(java.util.Locale.ROOT)));
        };
    }

    static String lower(String text) {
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
