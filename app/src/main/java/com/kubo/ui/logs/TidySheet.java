package com.kubo.ui.logs;

import com.kubo.i18n.Words;
import com.kubo.logs.LogBook;
import com.kubo.logs.SessionHistory.Listed;
import com.kubo.ui.Sheet;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.scene.control.Button;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;

import static com.kubo.i18n.Words.t;

/** Which sessions are let go of. The one that runs always stays, and nothing on the server changes. */
final class TidySheet extends Sheet {

    private final List<List<Path>> parts = new ArrayList<>();
    private final Segments<Integer> which;
    private final Button go;

    /** @param open the session that is open alone, or null */
    TidySheet(LogBook book, Path current, Path open, Executor worker, Runnable close, IntConsumer done) {
        super(t("sort out the sessions"), close);
        danger(true);
        List<Path> all = new ArrayList<>(book.listed().stream().map(Listed::path).toList());
        List<Cell<Integer>> cells = new ArrayList<>();
        LocalDate now = LocalDate.now();
        if (open != null) {
            cell(cells, book, open.equals(current) ? List.of() : List.of(open), t("this session"), open.equals(current) ? t("it is running") : "");
        }
        cell(cells, book, before(book, now.minusYears(1), current), t("older than a year"), "");
        cell(cells, book, before(book, now.minusMonths(3), current), t("older than 3 months"), "");
        cell(cells, book, before(book, now.minusMonths(1), current), t("older than a month"), "");
        cell(cells, book, before(book, now.minusWeeks(1), current), t("older than a week"), "");
        all.remove(current);
        cell(cells, book, all, Words.context("session", "all of them"), "");
        which = new Segments<>(cells, null, 2, value -> drawn());
        section(t("delete"), which);
        go = primary(t("delete"), () -> {
            List<Path> gone = parts.get(which.chosen());
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("deleting"));
            worker.execute(() -> {
                try {
                    int many = book.delete(gone);
                    Platform.runLater(() -> done.accept(many));
                } catch (IOException | RuntimeException refused) {
                    Platform.runLater(() -> {
                        say(Tone.PROBLEM, String.valueOf(refused.getMessage()));
                        primaryButton().setDisable(false);
                    });
                }
            });
        });
        drawn();
    }

    private static List<Path> before(LogBook book, LocalDate day, Path current) {
        Instant moment = day.atStartOfDay(ZoneId.systemDefault()).toInstant();
        return book.before(moment).stream().filter(one -> !one.equals(current)).toList();
    }

    private void cell(List<Cell<Integer>> cells, LogBook book, List<Path> paths, String words, String locked) {
        String said = paths.isEmpty() ? Words.context("session", "none") : (paths.size() == 1 ? t("1 session") : t("{0} sessions", paths.size()))
                + ", " + Format.bytes(book.bytes(paths));
        cells.add(new Cell<>(parts.size(), words, said, paths.isEmpty() ? locked.isEmpty() ? Words.context("session", "none") : locked : null));
        parts.add(paths);
    }

    private void drawn() {
        List<Path> chosen = which.chosen() == null ? List.of() : parts.get(which.chosen());
        go.setDisable(chosen.isEmpty());
        go.setText(chosen.isEmpty() ? t("delete") : chosen.size() == 1 ? t("delete 1 session") : t("delete {0} sessions", chosen.size()));
    }

    void chooseForPreview(int index) {
        which.choose(index);
        drawn();
    }
}
