package com.kubo.ui.logs;

import com.kubo.i18n.Words;
import com.kubo.logs.LogBook;
import com.kubo.logs.LogExport;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Session;
import com.kubo.logs.Story;
import com.kubo.ui.SaveCard;
import com.kubo.ui.Sheet;
import javafx.scene.layout.Region;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/** Which part of the logs is kept in a file, and how: to be read, to be run again, or as data. */
final class ExportSheet extends Sheet {

    private enum As {
        PAGE("md"), SCRIPT("sh"), DATA("json");

        final String ends;

        As(String ends) {
            this.ends = ends;
        }
    }

    private final List<Session> picked;
    private final String title;
    private final List<List<Session>> parts = new ArrayList<>();
    private final Segments<Integer> what;
    private final Segments<As> how;
    private final Check readings;
    private final Region reads;

    /** @param shown what is on screen when that is only a part, else empty */
    ExportSheet(List<Session> whole, List<Session> shown, String title, List<Session> picked, Executor worker, Consumer<Region> show,
            Runnable close) {
        super(t("export"), close);
        this.picked = picked;
        this.title = title;
        List<Cell<Integer>> cells = new ArrayList<>();
        if (!picked.isEmpty()) {
            cells.add(new Cell<>(parts.size(), t("what is picked"), size(picked)));
            parts.add(picked);
        }
        if (!shown.isEmpty()) {
            cells.add(new Cell<>(parts.size(), t("what is shown"), size(shown)));
            parts.add(shown);
        }
        if (!whole.isEmpty()) {
            cells.add(new Cell<>(parts.size(), whole.size() == 1 ? t("this session") : LogsWords.day(LogBook.day(whole.getFirst().startedAt())),
                    size(whole)));
            parts.add(whole);
        }
        what = new Segments<>(cells, 0, value -> { });
        section(t("what"), what);
        how = new Segments<>(List.of(new Cell<>(As.PAGE, t("a report"), ".md"), new Cell<>(As.SCRIPT, t("a script"), ".sh"),
                new Cell<>(As.DATA, t("data"), ".json")), As.PAGE, value -> drawn());
        section(Words.context("logs", "as"), how);
        readings = new Check(t("what was only read too"), "", false, value -> { });
        reads = section("", readings);
        primary(t("choose where"), () -> {
            As as = how.chosen();
            List<Session> sessions = chosen();
            boolean all = readings.on();
            SaveCard card = SaveCard.ask(getScene().getWindow(), t("the logs"), name(sessions, as), as.ends,
                    file -> {
                        if (as == As.DATA) {
                            LogExport.write(one(sessions), file, Instant.now());
                        } else {
                            Files.writeString(file, as == As.PAGE ? LogReport.page(named(sessions), sessions, all)
                                    : LogReport.script(named(sessions), sessions),
                                    StandardCharsets.UTF_8);
                        }
                    }, worker, close);
            if (card != null) {
                show.accept(card);
            }
        });
        drawn();
    }

    private List<Session> chosen() {
        return parts.isEmpty() ? List.of() : parts.get(what.chosen());
    }

    private void drawn() {
        show(reads, how.chosen() == As.PAGE);
    }

    private static String size(List<Session> sessions) {
        List<Command> all = sessions.stream().flatMap(one -> one.commands().stream()).toList();
        int acts = (int) all.stream().filter(Story::tells).count();
        return acts == 0 ? LogsWords.readings(all.size()) : LogsWords.actions(acts);
    }

    private String named(List<Session> sessions) {
        String target = sessions.isEmpty() ? "" : sessions.getFirst().target();
        return t("Logs of {0}", target) + ", " + (sessions == picked ? t("what is picked") : title);
    }

    /** Several sessions as one, for a file that holds one. */
    private static Session one(List<Session> sessions) {
        if (sessions.size() == 1) {
            return sessions.getFirst();
        }
        List<Command> all = new ArrayList<>();
        sessions.forEach(one -> all.addAll(one.commands()));
        all.sort(Comparator.comparing(Command::at));
        Session first = sessions.getLast();
        return new Session(first.path(), first.target(), first.startedAt(), all);
    }

    private static String name(List<Session> sessions, As as) {
        String target = sessions.isEmpty() ? "server" : sessions.getFirst().target().replaceAll("[^A-Za-z0-9.@-]+", "-");
        String day = sessions.isEmpty() ? "" : "-" + LogBook.day(sessions.getFirst().startedAt());
        return ("kubo-logs-" + target + day + "." + as.ends).toLowerCase(Locale.ROOT);
    }

    /** What is chosen, for the tests. */
    String madeForTest(String ends) {
        List<Session> sessions = chosen();
        return ends.equals("sh") ? LogReport.script(named(sessions), sessions) : LogReport.page(named(sessions), sessions, readings.on());
    }
}
