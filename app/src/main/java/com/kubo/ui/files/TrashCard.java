package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileCommands;
import com.kubo.files.Trash;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * What was thrown away on the server, the last first: put back where it was, or deleted for good, one by one or all at
 * once. Every disk has a trash of its own; they are read together.
 */
final class TrashCard extends KuboCard {

    /** Rows drawn at most; the rest is counted, and emptied with them. */
    private static final int SHOWN = 150;

    private final FilesView view;
    private List<Trash.Thrown> things = List.of();

    TrashCard(FilesView view) {
        super(Glyph.Kind.TRASH, BranchStyle.LINK, view.serverName(), "", view::hideCard);
        setMark(t("trash"));
        this.view = view;
        setPrefWidth(640);
        setMaxWidth(640);
        setMaxHeight(Region.USE_PREF_SIZE);
        fitHeight(Math.max(300, view.getHeight() - 120));
        read();
    }

    private void read() {
        if (view.browser() == null) {
            return;
        }
        clearActions();
        say(Tone.WORKING, t("reading the trash"));
        view.work(view.browser()::trash, this::show);
    }

    /** What was read of it; package-private for the preview. */
    void show(Optional<List<Trash.Thrown>> read) {
        clearBody();
        clearActions();
        if (read == null || read.isEmpty()) {
            say(Tone.PROBLEM, t("not read"));
            secondary(t("read again"), this::read);
            return;
        }
        things = read.get();
        say(Tone.NOTE, "");
        setSubtitle(things.isEmpty() ? t("empty") : total(things));
        if (things.isEmpty()) {
            return;
        }
        VBox rows = new VBox(0);
        for (Trash.Thrown one : things.subList(0, Math.min(SHOWN, things.size()))) {
            rows.getChildren().add(row(one));
        }
        add(rows);
        if (things.size() > SHOWN) {
            add(line(t("and {0} more", Format.count(things.size() - SHOWN))));
        }
        secondary(t("empty it…"), () -> confirm(things, t("empty the trash")));
    }

    private static String total(List<Trash.Thrown> things) {
        long bytes = things.stream().mapToLong(Trash.Thrown::bytes).filter(one -> one > 0).sum();
        boolean all = things.stream().allMatch(one -> one.bytes() >= 0);
        String count = things.size() == 1 ? t("1 entry") : t("{0} entries", Format.count(things.size()));
        return count + "  ·  " + (all ? Format.bytes(bytes) : t("over {0}", Format.bytes(bytes)));
    }

    private Node row(Trash.Thrown one) {
        String path = one.path().isEmpty() ? "/" + one.name() : one.path();
        RemoteEntry entry = new RemoteEntry(RemoteEntry.folder(path).name(), path, one.folder() ? RemoteEntry.Type.DIRECTORY
                : RemoteEntry.Type.FILE, Math.max(0, one.bytes()), Instant.EPOCH, "", "", "", "", RemoteEntry.UNKNOWN, true);
        Label where = line(one.path().isEmpty() ? t("where it was is not known")
                : RemoteEntry.parentOf(one.path()).orElse("/"));
        where.setMinHeight(Region.USE_PREF_SIZE);
        VBox words = new VBox(2, EntryName.of(entry, 12), where);
        words.setMinWidth(0);
        HBox.setHgrow(words, Priority.ALWAYS);
        Label size = Parts.quiet(one.bytes() < 0 ? "" : Format.bytes(one.bytes()));
        size.setMinWidth(64);
        size.setAlignment(Pos.CENTER_RIGHT);
        Label when = Parts.quiet(one.when() == null ? "" : day(one.when()));
        when.setMinWidth(92);
        when.setAlignment(Pos.CENTER_RIGHT);
        Button back = smallQuiet(t("put back"), () -> putBack(one));
        back.setVisible(!one.path().isEmpty());
        HBox row = new HBox(12, words, size, when, back, smallQuiet(t("delete…"), () -> confirm(List.of(one),
                RemoteEntry.folder(path).name())));
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new javafx.geometry.Insets(6, 0, 6, 0));
        return row;
    }

    /** The server's own clock wrote it: said as it is written there. */
    private static String day(LocalDateTime when) {
        boolean french = com.kubo.i18n.Words.french();
        boolean today = when.toLocalDate().equals(LocalDateTime.now(ZoneId.systemDefault()).toLocalDate());
        return DateTimeFormatter.ofPattern(today ? "HH:mm" : "d MMM HH:mm", french ? Locale.FRANCE : Locale.ENGLISH)
                .format(when);
    }

    private void putBack(Trash.Thrown one) {
        body().setDisable(true);
        say(Tone.WORKING, t("putting back…"));
        view.run(() -> view.browser().putBack(List.of(one)), result -> {
            body().setDisable(false);
            if (!result.success()) {
                say(Tone.PROBLEM, ActionCard.lower(FileCommands.problem(result)));
                return;
            }
            view.changed(one.path(), RemoteEntry.parentOf(one.path()).orElse(null));
            view.notice(t("back  {0}", one.path()), false);
            read();
        });
    }

    /** For good asks once more, with what goes: from here nothing comes back. */
    private void confirm(List<Trash.Thrown> going, String what) {
        clearBody();
        clearActions();
        say(Tone.NOTE, "");
        Label names = line(what + "  ·  " + total(going));
        Label warning = line(t("cannot be undone"));
        Worn.style(warning, "-fx-text-fill: #ff8095;");
        VBox box = new VBox(6, names, warning);
        box.getStyleClass().add("kdanger");
        add(box);
        Button back = secondary(t("back"), () -> show(Optional.of(things)));
        Button delete = primary(t("delete for good"), () -> { });
        delete.setOnAction(event -> {
            back.setDisable(true);
            delete.setDisable(true);
            say(Tone.WORKING, t("deleting"));
            view.run(() -> view.browser().emptyTrash(going), result -> {
                if (!result.success()) {
                    say(Tone.PROBLEM, ActionCard.lower(FileCommands.problem(result)));
                    back.setDisable(false);
                    return;
                }
                going.stream().map(Trash.Thrown::trash).distinct()
                        .forEach(trash -> view.changed(null, RemoteEntry.join(trash, "files")));
                read();
            });
        });
        ActionCard.focus(back, -1);
    }
}
