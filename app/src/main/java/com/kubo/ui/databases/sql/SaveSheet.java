package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import java.util.function.Consumer;

/** A copy of a whole database on this computer: with its rows, or only what it is made of. */
final class SaveSheet extends Sheet {

    private final YardStrip strip = new YardStrip();
    private final Segments<Boolean> what;

    /** @param go gets whether the rows are left out */
    SaveSheet(String base, long bytes, int tables, Runnable close, Consumer<Boolean> go) {
        super(t("save a copy of {0}", base), close);
        pin(strip);
        what = new Segments<>(List.of(new Cell<>(false, t("everything"), bytes <= 0 ? "" : Figures.bytes(bytes)),
                new Cell<>(true, t("its tables without their rows"),
                String.valueOf(tables))), false, shape -> draw(base, bytes));
        section(t("what"), what);
        primary(t("choose where"), () -> go.accept(what.chosen()));
        draw(base, bytes);
    }

    private void draw(String base, long bytes) {
        strip.show(List.of(Stop.of(Sign.DISC, MapSigns.CYAN, base, what.chosen() || bytes <= 0 ? "" : Figures.bytes(bytes)),
                Stop.of(Sign.FILE, MapSigns.GREEN, base
                + ".sql.gz", "")), List.of(Tie.of(MapSigns.GREEN)));
    }
}
