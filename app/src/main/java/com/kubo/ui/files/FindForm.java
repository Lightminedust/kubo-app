package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.ArchiveIndex;
import com.kubo.files.NameSearch;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.scope.Format;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.util.List;

/**
 * Finding entries by name. In an archive, as it is typed, from what was read of it; under a folder of the server,
 * with find on the server once the typing settles or on Enter, one search at a time. A click on what was found
 * opens the tree down to it.
 */
final class FindForm {

    /** Entries shown at most. */
    private static final int SHOWN = 200;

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

    private FindForm(ActionCard card, FilesView view, RemoteEntry where) {
        this.card = card;
        this.view = view;
        this.where = where;
    }

    static void show(ActionCard card, FilesView view, RemoteEntry where, Runnable back) {
        card.form(Glyph.Kind.EYE, KuboCard.CYAN, ActionCard.displayName(where), where.path(),
                ActionCard.WIDTH + 190);
        card.setMark(t("find"));
        if (back != null) {
            card.secondary(t("back"), back);
        }
        new FindForm(card, view, where).fill();
    }

    private void fill() {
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
            found.getChildren().add(row(member.type(), BranchStyle.color(index.entry(member)), member.name(),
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
        if (wanted.isEmpty() || view.browser() == null) {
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
            String base = where.path().equals("/") ? "" : where.path();
            for (NameSearch.Found one : result.found()) {
                RemoteEntry.Type type = switch (one.kind()) {
                    case FOLDER -> RemoteEntry.Type.DIRECTORY;
                    case LINK -> RemoteEntry.Type.LINK;
                    case OTHER -> RemoteEntry.Type.OTHER;
                    default -> RemoteEntry.Type.FILE;
                };
                String name = RemoteEntry.folder(one.path()).name();
                String parent = RemoteEntry.parentOf(one.path()).orElse("/");
                String shown = parent.startsWith(base) && parent.length() > base.length()
                        ? "." + parent.substring(base.length()) : parent.equals(where.path()) ? "." : parent;
                RemoteEntry entry = new RemoteEntry(name, one.path(), type, Math.max(0, one.size()),
                        java.time.Instant.EPOCH, "", "", "", "", RemoteEntry.UNKNOWN, true);
                found.getChildren().add(row(type, BranchStyle.color(entry), name, shown,
                        type == RemoteEntry.Type.FILE && one.size() >= 0 ? Format.bytes(one.size()) : "",
                        () -> {
                            view.closeCard();
                            view.revealInTree(one.path(), type == RemoteEntry.Type.DIRECTORY);
                        }));
            }
        });
    }

    // Rows

    /** One entry found: its mark, its name, where it is, its size; a click opens the tree down to it. */
    private static Button row(RemoteEntry.Type type, Color colour, String name, String where, String size,
                              Runnable open) {
        Canvas mark = new Canvas(14, 14);
        BranchPainter.mark(mark.getGraphicsContext2D(), type, colour, 7, 7, 6, 0.5, false, 1);
        Label title = new Label(name);
        title.getStyleClass().add("kmenu-name");
        title.setMnemonicParsing(false);
        title.setMinWidth(Region.USE_PREF_SIZE);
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
        HBox graphic = new HBox(8, mark, title, path, bytes);
        graphic.setAlignment(Pos.CENTER_LEFT);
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
