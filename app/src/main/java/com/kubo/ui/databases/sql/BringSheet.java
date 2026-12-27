package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.sql.Scheme.Column;
import com.kubo.databases.sql.Scheme.Made;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.databases.sql.SqlPaper;
import com.kubo.databases.sql.SqlPaper.Rows;
import com.kubo.databases.sql.SqlPaper.Twice;
import com.kubo.i18n.Words;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The rows of a file on their way to a table: which column goes where, and what becomes of those that are there already. */
final class BringSheet extends Sheet {

    private final Table table;
    private final Rows rows;
    private final List<Pick> into = new ArrayList<>();
    private Segments<Twice> twice;

    BringSheet(Table table, Rows rows, Runnable close, BiConsumer<List<Column>, Twice> act) {
        super(t("import in {0}", table.called()), close);
        this.table = table;
        this.rows = rows;
        setPrefWidth(640);
        YardStrip strip = new YardStrip();
        pin(strip);
        strip.show(List.of(Stop.of(Sign.FILE, MapSigns.AMBER, rows.file().getFileName().toString(), rows.all() ? many(rows.first().size())
                : t("more than {0}", many(rows.first().size()))), Stop.of(Sign.DISC, MapSigns.CYAN, table.called(), SchemeMap.rows(table))),
                List.of(Tie.of(MapSigns.AMBER)));
        List<String> names = new ArrayList<>(List.of(""));
        table.columns().stream().filter(one -> one.made() != Made.COMPUTED).map(Column::name).forEach(names::add);
        VBox lines = new VBox(7);
        for (int i = 0; i < rows.names().size(); i++) {
            int at = i;
            String name = rows.names().get(i);
            Label from = Sheet.name(name);
            from.setMinWidth(130);
            from.setPrefWidth(130);
            Label sample = Sheet.quiet(rows.first().stream().map(row -> row.get(at)).filter(Objects::nonNull).findFirst().orElse("")
                    .replaceAll("\\s+", " "));
            sample.setMinWidth(0);
            sample.setWrapText(false);
            sample.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(sample, Priority.ALWAYS);
            Pick pick = new Pick(names, alike(name), Words.context("sql", "left out"), its -> draw());
            pick.setMinWidth(170);
            pick.setMaxWidth(170);
            into.add(pick);
            HBox line = new HBox(12, from, sample, Sheet.quiet("\u2192"), pick);
            line.setAlignment(Pos.CENTER_LEFT);
            lines.getChildren().add(line);
        }
        section(t("columns"), lines);
        if (!table.key().isEmpty()) {
            twice = new Segments<>(List.of(new Cell<>(Twice.STOP, Words.context("sql", "stop")),
                    new Cell<>(Twice.KEEP, Words.context("sql", "leave it")),
                    new Cell<>(Twice.REPLACE, Words.context("sql", "replace it"))), Twice.STOP, value -> { });
            section(t("same key"), twice);
        }
        primary(t("import"), () -> {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            act.accept(columns(), twice == null ? Twice.STOP : twice.chosen());
        });
        draw();
    }

    static String many(long rows) {
        return rows == 1 ? t("1 row") : t("{0} rows", DataWords.many(rows));
    }

    /** The column that is called the same, or nearly. */
    private String alike(String name) {
        String its = SqlPaper.plain(name).replace("_", "");
        return table.columns().stream().filter(one -> one.made() != Made.COMPUTED).map(Column::name)
                .filter(one -> one.toLowerCase(Locale.ROOT).replace("_", "").equals(its)).findFirst().orElse("");
    }

    private List<Column> columns() {
        List<Column> all = new ArrayList<>();
        into.forEach(one -> all.add(one.chosen().isEmpty() ? null : table.column(one.chosen())));
        return all;
    }

    private void draw() {
        if (primaryButton() == null) {
            return;
        }
        List<Column> all = columns().stream().filter(Objects::nonNull).toList();
        String missing = table.columns().stream().filter(one -> one.required() && one.byDefault().isEmpty() && one.made() == Made.NO
                && !all.contains(one))
                .map(Column::name).findFirst().orElse("");
        boolean twice0 = all.stream().distinct().count() < all.size();
        primaryButton().setDisable(all.isEmpty() || twice0);
        say(twice0 ? Tone.PROBLEM : Tone.NOTE, twice0 ? t("two of them go to the same column") : missing.isEmpty() ? ""
                : t("{0} is never empty", missing));
    }

    /** @param rows how many went already */
    void gone(long rows) {
        say(Tone.WORKING, many(rows));
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
