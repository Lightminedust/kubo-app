package com.kubo.ui.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.SqlPour.Copy;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;

/** A file too long to be written by hand: what it makes, and whether it can be read by the one that is asked. */
final class CopyCard extends VBox {

    CopyCard(Copy copy, Engine engine, Runnable drop) {
        super(10);
        YardStrip strip = new YardStrip();
        boolean wrong = copy.other();
        strip.show(List.of(Stop.of(Sign.FILE, MapSigns.CYAN, copy.file().getFileName().toString(), Figures.bytes(copy.bytes())),
                Stop.of(Sign.DISC, wrong ? FineSigns.FAULT : MapSigns.GREEN, copy.tables().isEmpty() ? engine == Engine.POSTGRES ? "PostgreSQL"
                : "MySQL"
                        : copy.tables().size() == 1 ? t("1 table") : t("{0} tables", copy.tables().size()), "")),
                List.of(wrong ? Tie.cut() : Tie.of(MapSigns.GREEN)));
        getChildren().add(strip);
        if (wrong) {
            getChildren().add(Sheet.tone(Sheet.words(t("it was written for another kind of database")), "bad"));
        }
        if (!copy.tables().isEmpty()) {
            Label tables = Sheet.quiet(String.join("  \u00b7  ", copy.tables().subList(0, Math.min(60, copy.tables().size())))
                    + (copy.tables().size() > 60 ? "  \u00b7  " + t("{0} more", copy.tables().size() - 60) : ""));
            getChildren().add(tables);
        }
        getChildren().add(Sheet.link(t("without it"), drop));
        setPadding(new javafx.geometry.Insets(6, 4, 0, 4));
    }
}
