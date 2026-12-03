package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.shell.LogLine;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * A journal to read: the time in grey, then what was said, wrapped; a line per day; the name of who wrote only when
 * it is not the service itself. What was written several times in a row is one line and a count. Lines are
 * selected and copied as everywhere.
 */
public final class LogList extends ListView<LogList.Row> {

    /** A line of the list: a day, or an entry. */
    public record Row(String day, JournalEntry entry) {
    }

    private final ObservableList<Row> rows = FXCollections.observableArrayList();
    private List<JournalEntry> entries = List.of();
    private String service = "";
    private String wanted = "";
    private boolean onlyTrouble;
    private boolean timed;

    public LogList(IntConsumer onCopied) {
        setItems(rows);
        getStyleClass().add("log-lines");
        setMinHeight(0);
        setCellFactory(view -> new Cell());
        ListSelect.install(this, onCopied, new ListSelect.Copy<>(t("COPY"), LogList::textOf));
    }

    /**
     * Shows what was read. The view stays at the end when it was there, and where the reader was otherwise.
     *
     * @param unit the service: its own name is not repeated on its lines
     */
    public void show(String unit, List<JournalEntry> read) {
        boolean end = !unit.equals(service) || (getSelectionModel().isEmpty() && atTheEnd());
        service = unit;
        if (!end && read.equals(entries)) {
            return;
        }
        entries = List.copyOf(read);
        fill();
        if (end) {
            toEnd();
        }
    }

    public void setFilter(String text) {
        wanted = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        fill();
        toEnd();
    }

    public void setOnlyTrouble(boolean only) {
        onlyTrouble = only;
        fill();
        toEnd();
    }

    /** How many of the lines say something is wrong. */
    public long troubles() {
        return entries.stream().filter(entry -> entry.level() == LogLine.Level.ERROR
                || entry.level() == LogLine.Level.WARN).count();
    }

    public int size() {
        return entries.size();
    }

    private void fill() {
        List<Row> next = new ArrayList<>();
        timed = entries.stream().anyMatch(entry -> !entry.time().isEmpty());
        String day = "";
        for (JournalEntry entry : entries) {
            if (onlyTrouble && entry.level() != LogLine.Level.ERROR && entry.level() != LogLine.Level.WARN) {
                continue;
            }
            if (!wanted.isEmpty() && !entry.message().toLowerCase(Locale.ROOT).contains(wanted)
                    && !entry.process().toLowerCase(Locale.ROOT).contains(wanted)) {
                continue;
            }
            if (!entry.day().isEmpty() && !entry.day().equals(day)) {
                day = entry.day();
                next.add(new Row(dayWords(day), null));
            }
            next.add(new Row(null, entry));
        }
        rows.setAll(next);
    }

    /** The last line at the bottom, once the lines have wrapped and how tall they are is known. */
    private void toEnd() {
        Platform.runLater(() -> {
            settle();
            Platform.runLater(this::settle);
        });
    }

    private void settle() {
        if (rows.isEmpty() || getScene() == null) {
            return;
        }
        applyCss();
        layout();
        ScrollBar bar = bar();
        // A log that fits is read from its top: scrolling it would leave a hole under its last line.
        scrollTo(bar != null && bar.isVisible() ? rows.size() - 1 : 0);
    }

    private ScrollBar bar() {
        for (javafx.scene.Node node : lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar bar && bar.getOrientation() == javafx.geometry.Orientation.VERTICAL) {
                return bar;
            }
        }
        return null;
    }

    private boolean atTheEnd() {
        ScrollBar bar = bar();
        return bar == null || bar.getMax() <= bar.getMin()
                || bar.getValue() >= bar.getMax() - (bar.getMax() - bar.getMin()) * 0.02;
    }

    private static String textOf(List<Row> lines) {
        StringBuilder text = new StringBuilder();
        for (Row row : lines) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            JournalEntry entry = row.entry();
            text.append(entry == null ? row.day() : (entry.time().isEmpty() ? "" : entry.time() + "  ")
                    + (entry.process().isEmpty() ? "" : entry.process() + ": ") + entry.message());
        }
        return text.toString();
    }

    private static String dayWords(String day) {
        Locale locale = Words.french() ? Locale.FRENCH : Locale.ENGLISH;
        try {
            return LocalDate.parse(day).format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
                    .toLowerCase(locale);
        } catch (DateTimeParseException e) {
            return day;
        }
    }

    private final class Cell extends ListCell<Row> {

        private final Label time = new Label();
        private final Label who = new Label();
        private final Label said = new Label();
        private final Label times = new Label();
        private final HBox line = new HBox(10, time, who, said, times);
        private final Label day = new Label();
        private final Region rule = new Region();
        private final HBox dayLine = new HBox(10, day, rule);

        Cell() {
            time.getStyleClass().add("journal-time");
            time.setMinWidth(62);
            who.setMinWidth(Region.USE_PREF_SIZE);
            who.getStyleClass().add("journal-who");
            said.setWrapText(true);
            said.setMinWidth(0);
            said.setMinHeight(Region.USE_PREF_SIZE);
            HBox.setHgrow(said, Priority.ALWAYS);
            times.getStyleClass().add("journal-times");
            times.setMinWidth(Region.USE_PREF_SIZE);
            line.setAlignment(Pos.TOP_LEFT);
            line.maxWidthProperty().bind(LogList.this.widthProperty().subtract(30));
            line.prefWidthProperty().bind(LogList.this.widthProperty().subtract(30));
            day.getStyleClass().add("journal-day");
            day.setMinWidth(Region.USE_PREF_SIZE);
            rule.getStyleClass().add("fetch-rule");
            rule.setMinHeight(1);
            rule.setMaxHeight(1);
            HBox.setHgrow(rule, Priority.ALWAYS);
            dayLine.setAlignment(Pos.CENTER_LEFT);
            dayLine.prefWidthProperty().bind(LogList.this.widthProperty().subtract(30));
            setText(null);
            ListSelect.dragAcross(this);
        }

        /** A wrapped line is as tall as it wraps at the list's own width, which the list does not ask with. */
        @Override
        protected double computePrefHeight(double width) {
            if (getGraphic() == null) {
                return super.computePrefHeight(width);
            }
            double room = Math.max(80, LogList.this.getWidth() - 30);
            return Math.ceil(getGraphic().prefHeight(room)) + snappedTopInset() + snappedBottomInset()
                    + (getGraphic() == dayLine ? 6 : 1);
        }

        @Override
        protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            setText(null);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            JournalEntry entry = row.entry();
            if (entry == null) {
                day.setText(row.day());
                setGraphic(dayLine);
                return;
            }
            time.setText(entry.time());
            // A log that carries no time at all does not leave its place empty.
            time.setManaged(timed);
            time.setVisible(timed);
            boolean other = !entry.process().isEmpty() && !entry.process().equals(service)
                    && !service.startsWith(entry.process());
            who.setText(other ? entry.process() : "");
            who.setVisible(other);
            who.setManaged(other);
            said.setText(entry.message().isEmpty() ? " " : entry.message());
            said.getStyleClass().setAll("label", switch (entry.level()) {
                case ERROR -> "journal-error";
                case WARN -> "journal-warning";
                default -> other ? "journal-other" : "journal-command";
            });
            boolean many = entry.times() > 1;
            times.setText(many ? "×" + entry.times() : "");
            times.setVisible(many);
            times.setManaged(many);
            setGraphic(line);
        }
    }
}
