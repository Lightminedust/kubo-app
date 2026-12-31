package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.ArchiveIndex;
import com.kubo.files.FileSearch;
import com.kubo.files.NameSearch;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.util.List;

/**
 * Finding files: by name, by a text they hold, the largest ones, the ones changed last. In an archive, by name as it is
 * typed, from what was read of it; under a folder of the server, once the typing settles or on Enter, one search at a
 * time. A click on what was found opens the tree down to it, or the file at the line that holds the text.
 */
final class FindForm {

    /** Entries shown at most. */
    private static final int SHOWN = 200;

    /** What is looked for. */
    enum By {
        NAME, TEXT, LARGEST, RECENT;

        private String words() {
            return switch (this) {
                case NAME -> t("name");
                case TEXT -> t("text inside");
                case LARGEST -> t("largest");
                case RECENT -> t("changed last");
            };
        }

        private boolean typed() {
            return this == NAME || this == TEXT;
        }
    }

    private final ActionCard card;
    private final FilesView view;
    private final RemoteEntry where;
    private final KuboCard.Field field = KuboCard.Field.text(null, t("part of a name"), "");
    private final VBox found = new VBox(1);
    private final Label count = KuboCard.line("");
    private final PauseTransition settle = new PauseTransition(Duration.millis(450));
    private ArchiveIndex index;
    private String inner = "";
    private int asked;
    private By by = By.NAME;
    private final javafx.scene.control.ToggleGroup modes = new javafx.scene.control.ToggleGroup();

    private FindForm(ActionCard card, FilesView view, RemoteEntry where) {
        this.card = card;
        this.view = view;
        this.where = where;
    }

    static FindForm show(ActionCard card, FilesView view, RemoteEntry where, Runnable back) {
        card.form(Glyph.Kind.EYE, KuboCard.CYAN, ActionCard.displayName(where), where.path(),
                ActionCard.WIDTH + 260);
        card.setMark(t("find"));
        if (back != null) {
            card.secondary(t("back"), back);
        }
        FindForm form = new FindForm(card, view, where);
        form.fill();
        return form;
    }

    private void fill() {
        HBox ways = new HBox(6);
        card.add(ways);
        card.add(field);
        card.add(count);
        card.add(found);
        RemoteEntry archive = view.archives().opens(where) ? where : view.archives().knownHolder(where.path());
        if (archive != null) {
            field.input().setDisable(true);
            card.say(KuboCard.Tone.WORKING, t("reading {0}", archive.name()));
            view.withArchive(archive, read -> {
                index = read;
                inner = archive.path().equals(where.path()) ? "" : read.inner(where.path()).orElse("");
                field.input().setDisable(false);
                card.say(KuboCard.Tone.NOTE, "");
                field.input().textProperty().addListener((observable, before, now) -> inArchive(now));
                ActionCard.focus(field.input(), -1);
            }, listing -> card.say(KuboCard.Tone.PROBLEM, listing.missing().isEmpty()
                    ? ActionCard.lower(listing.error()) : t("needs {0}", listing.missing())));
            return;
        }
        for (By one : By.values()) {
            javafx.scene.control.ToggleButton button = new javafx.scene.control.ToggleButton(one.words());
            button.getStyleClass().add("kfilter");
            button.setFocusTraversable(false);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setUserData(one);
            button.setToggleGroup(modes);
            button.setSelected(one == by);
            button.setOnAction(event -> turn(one));
            ways.getChildren().add(button);
        }
        settle.setOnFinished(event -> onServer(field.text()));
        field.input().textProperty().addListener((observable, before, now) -> {
            if (now.strip().length() >= 2) {
                settle.playFromStart();
            } else {
                settle.stop();
            }
        });
        if (field.input() instanceof javafx.scene.control.TextField text) {
            text.setOnAction(event -> {
                settle.stop();
                onServer(field.text());
            });
        }
        ActionCard.focus(field.input(), -1);
    }

    /** Another way to look: what was typed is looked for that way, and what needs no word is looked for at once. */
    void turn(By now) {
        by = now;
        modes.getToggles().forEach(way -> way.setSelected(way.getUserData() == now));
        settle.stop();
        found.getChildren().clear();
        count.setText("");
        card.say(KuboCard.Tone.NOTE, "");
        com.kubo.ui.Parts.show(field, by.typed());
        com.kubo.ui.Parts.show(count, by.typed());
        field.input().setPromptText(by == By.TEXT ? t("a word or a part of a line") : t("part of a name"));
        if (by.typed()) {
            ActionCard.focus(field.input(), -1);
            if (field.text().strip().length() < 2) {
                asked++;
                return;
            }
        }
        onServer(field.text());
    }

    // In an archive

    private void inArchive(String text) {
        found.getChildren().clear();
        if (text.strip().isEmpty()) {
            count.setText("");
            return;
        }
        List<ArchiveMember> matches = index.search(text, inner.isEmpty() ? SHOWN : SHOWN * 20).stream()
                .filter(member -> inner.isEmpty() || member.path().startsWith(inner + "/"))
                .limit(SHOWN).toList();
        int total = inner.isEmpty() ? index.count(text) : matches.size();
        count.setText(total == 0 ? t("nothing found") : total > matches.size()
                ? t("{0} found, the first {1} shown", Format.count(total), Format.count(matches.size()))
                : t("{0} found", Format.count(total)));
        for (ArchiveMember member : matches) {
            String parent = member.parent();
            found.getChildren().add(row(index.entry(member),
                    parent.isEmpty() ? "/" : parent, member.isDirectory() || !member.sizeKnown() ? ""
                            : Format.bytes(member.size()), () -> {
                        view.closeCard();
                        view.revealInTree(index.treePath(member), member.isDirectory());
                    }));
        }
    }

    // On the server

    private void onServer(String text) {
        String wanted = text.strip();
        if (view.browser() == null || by.typed() && wanted.isEmpty()) {
            return;
        }
        if (by != By.NAME) {
            inFiles(by, wanted);
            return;
        }
        int token = ++asked;
        card.say(KuboCard.Tone.WORKING, t("finding {0}…", wanted));
        view.work(() -> view.browser().find(where.path(), wanted), result -> {
            if (token != asked) {
                return;
            }
            found.getChildren().clear();
            if (result == null || result.failed()) {
                card.say(KuboCard.Tone.PROBLEM, result == null ? t("no answer") : ActionCard.lower(result.error()));
                count.setText("");
                return;
            }
            card.say(KuboCard.Tone.NOTE, "");
            count.setText(result.found().isEmpty() ? t("nothing found") : result.more()
                    ? t("the first {0} found", Format.count(result.found().size()))
                    : t("{0} found", Format.count(result.found().size())));
            for (NameSearch.Found one : result.found()) {
                RemoteEntry.Type type = switch (one.kind()) {
                    case FOLDER -> RemoteEntry.Type.DIRECTORY;
                    case LINK -> RemoteEntry.Type.LINK;
                    case OTHER -> RemoteEntry.Type.OTHER;
                    default -> RemoteEntry.Type.FILE;
                };
                String name = RemoteEntry.folder(one.path()).name();
                RemoteEntry entry = new RemoteEntry(name, one.path(), type, Math.max(0, one.size()),
                        java.time.Instant.EPOCH, "", "", "", "", RemoteEntry.UNKNOWN, true);
                found.getChildren().add(row(entry, shortened(one.path()),
                        type == RemoteEntry.Type.FILE && one.size() >= 0 ? Format.bytes(one.size()) : "",
                        () -> {
                            view.closeCard();
                            view.revealInTree(one.path(), type == RemoteEntry.Type.DIRECTORY);
                        }));
            }
        });
    }

    private void inFiles(By now, String wanted) {
        FileSearch.Ask ask = switch (now) {
            case LARGEST -> FileSearch.Ask.LARGEST;
            case RECENT -> FileSearch.Ask.RECENT;
            default -> FileSearch.Ask.TEXT;
        };
        int token = ++asked;
        card.say(KuboCard.Tone.WORKING, now == By.TEXT ? t("looking for {0} in the files…", wanted)
                : t("reading the files…"));
        view.work(() -> view.browser().search(ask, where.path(), wanted), result -> {
            if (token == asked) {
                files(now, wanted, result);
            }
        });
    }

    /** Files found by what they hold, weigh, or when they changed; package-private for the preview. */
    void files(By now, String wanted, FileSearch.Result result) {
        found.getChildren().clear();
        if (result == null || result.failed()) {
            card.say(KuboCard.Tone.PROBLEM, result == null ? t("no answer") : ActionCard.lower(result.error()));
            count.setText("");
            return;
        }
        card.say(KuboCard.Tone.NOTE, "");
        List<FileSearch.Found> all = result.found();
        if (now == By.TEXT) {
            long files = all.stream().map(FileSearch.Found::path).distinct().count();
            count.setText(all.isEmpty() ? t("nothing found") : (result.more()
                    ? t("the first {0} lines found", Format.count(all.size())) : t("{0} lines", Format.count(all.size())))
                    + "  ·  " + (files == 1 ? t("1 file") : t("{0} files", Format.count(files))));
            inside(all);
            return;
        }
        count.setText(all.isEmpty() ? t("nothing found") : "");
        com.kubo.ui.Parts.show(count, all.isEmpty());
        java.time.Instant clock = java.time.Instant.now();
        for (FileSearch.Found one : all) {
            String age = one.modified() == null ? "" : RowWords.age(one.modified(), clock);
            String size = one.size() < 0 ? "" : Format.bytes(one.size());
            found.getChildren().add(row(file(one), shortened(one.path()), now == By.RECENT ? size + "   " + age
                    : age + "   " + size, () -> {
                view.closeCard();
                view.revealInTree(one.path(), false);
            }));
        }
    }

    /** Lines holding the text, under the file each is in; a click opens the file there. */
    private void inside(List<FileSearch.Found> all) {
        String before = "";
        for (FileSearch.Found one : all) {
            if (!one.path().equals(before)) {
                before = one.path();
                found.getChildren().add(row(file(one), shortened(one.path()), "", () -> {
                    view.closeCard();
                    view.revealInTree(one.path(), false);
                }));
            }
            Label number = new Label(String.valueOf(one.line()));
            number.getStyleClass().add("ktile-line");
            number.setMinWidth(40);
            number.setAlignment(Pos.CENTER_RIGHT);
            Label line = new Label(one.text());
            line.getStyleClass().add("kmenu-name");
            Worn.style(line, "-fx-font-size: 11px;");
            line.setMnemonicParsing(false);
            line.setWrapText(true);
            line.setMinWidth(0);
            HBox graphic = new HBox(10, number, line);
            graphic.setAlignment(Pos.TOP_LEFT);
            found.getChildren().add(pressed(graphic, () -> {
                view.closeCard();
                view.open(one.path(), one.line());
            }));
        }
    }

    private static RemoteEntry file(FileSearch.Found one) {
        return new RemoteEntry(RemoteEntry.folder(one.path()).name(), one.path(), RemoteEntry.Type.FILE,
                Math.max(0, one.size()), java.time.Instant.EPOCH, "", "", "", "", RemoteEntry.UNKNOWN, true);
    }

    /** Where something found is, from the folder it was looked for in. */
    private String shortened(String path) {
        String base = where.path().equals("/") ? "" : where.path();
        String parent = RemoteEntry.parentOf(path).orElse("/");
        return parent.startsWith(base) && parent.length() > base.length() ? parent.substring(base.length() + 1)
                : parent.equals(where.path()) ? "" : parent;
    }

    // Rows

    /** One entry found: its name, where it is, its size; a click opens the tree down to it. */
    private static Button row(RemoteEntry entry, String where, String size, Runnable open) {
        javafx.scene.Node title = EntryName.of(entry, 11.5);
        Label path = new Label(where);
        path.getStyleClass().add("ktile-line");
        path.setMnemonicParsing(false);
        path.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        path.setMinWidth(0);
        path.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(path, Priority.ALWAYS);
        Label bytes = new Label(size);
        bytes.getStyleClass().add("ktile-line");
        bytes.setMinWidth(Region.USE_PREF_SIZE);
        HBox graphic = new HBox(8, title, path, bytes);
        graphic.setAlignment(Pos.CENTER_LEFT);
        return pressed(graphic, open);
    }

    private static Button pressed(HBox graphic, Runnable open) {
        Button button = new Button(null, graphic);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.getStyleClass().add("kmenu-item");
        button.setFocusTraversable(false);
        button.setMaxWidth(Double.MAX_VALUE);
        graphic.prefWidthProperty().bind(button.widthProperty().subtract(22));
        button.setOnAction(event -> open.run());
        return button;
    }
}
