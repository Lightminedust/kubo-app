package com.kubo.ui.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.sql.SqlPour.Copy;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.scene.Node;

/** A whole copy, or a file of statements, and the database it goes into: the one that is open, or a new one. */
final class PourSheet extends Sheet {

    interface Hands {
        /** @param fresh whether the database is to be made first */
        void pour(String base, boolean fresh);
    }

    private final AtomicBoolean cancelled;
    private final Copy copy;
    private final YardStrip strip = new YardStrip();
    private final Field name;
    private final Node called;
    private final Segments<Boolean> where;

    /**
     * @param base  the one that is open, empty for none
     * @param there those of its tables that are in the file too
     * @param bases all there are
     */
    PourSheet(Copy copy, String base, List<String> there, Set<String> bases, Runnable close, Hands hands) {
        this(new AtomicBoolean(), copy, base, there, bases, close, hands);
    }

    private PourSheet(AtomicBoolean cancelled, Copy copy, String base, List<String> there, Set<String> bases, Runnable close, Hands hands) {
        super(t("import {0}", copy.file().getFileName()), () -> {
            cancelled.set(true);
            close.run();
        });
        this.cancelled = cancelled;
        this.copy = copy;
        pin(strip);
        String plain = copy.file().getFileName().toString().replaceAll("(?i)(\\.(sql|dump|gz|backup))+$", "").replaceAll("[^A-Za-z0-9_]+", "_")
                .toLowerCase(java.util.Locale.ROOT);
        String free = plain.isEmpty() ? "copy" : plain;
        for (int i = 2; bases.contains(free); i++) {
            free = plain + "_" + i;
        }
        name = Field.text(null, "shop", free);
        boolean fresh = base.isEmpty() || !there.isEmpty();
        where = new Segments<>(List.of(new Cell<>(false, base.isEmpty() ? t("the one that is open") : base,
                base.isEmpty() ? "" : t("the one that is open"),
                base.isEmpty() ? t("none is open") : null), new Cell<>(true, t("a new one"), "")), fresh, its -> draw(base, there));
        section(t("into"), where);
        called = section(t("name"), name);
        List<String> said = new ArrayList<>();
        if (!copy.tables().isEmpty()) {
            said.add((copy.tables().size() == 1 ? t("1 table") : t("{0} tables", copy.tables().size())) + (copy.all() ? "" : " +") + ": "
                    + String.join(", ", copy.tables()));
        }
        if (copy.named()) {
            said.add(t("it says itself which database it goes to"));
        }
        if (!said.isEmpty()) {
            section(t("in the file"), words(String.join("\n", said)));
        }
        primary(t("import"), () -> {
            boolean made = where.chosen();
            String into = made ? name.text().strip() : base;
            if (made && (into.isEmpty() || bases.contains(into))) {
                name.say(into.isEmpty() ? t("it needs a name") : t("{0} is there already", into), false);
                return;
            }
            primaryButton().setDisable(true);
            where.setDisable(true);
            name.setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.pour(into, made);
        });
        name.input().textProperty().addListener((observable, before, now) -> draw(base, there));
        draw(base, there);
    }

    private void draw(String base, List<String> there) {
        boolean fresh = where.chosen();
        Sheet.show(called, fresh);
        String into = fresh ? name.text().strip() : base;
        List<String> gone = fresh ? List.of() : there.stream().filter(copy.drops()::contains).toList();
        List<String> twice = fresh ? List.of() : there.stream().filter(one -> !copy.drops().contains(one)).toList();
        strip.show(List.of(Stop.of(Sign.FILE, MapSigns.CYAN, copy.file().getFileName().toString(), Figures.bytes(copy.bytes())),
                Stop.of(Sign.DISC, fresh ? MapSigns.GREEN : gone.isEmpty() ? MapSigns.CYAN : MapSigns.AMBER, into.isEmpty() ? "?" : into,
                fresh ? t("new") : "")),
                List.of(Tie.of(gone.isEmpty() ? MapSigns.CYAN : MapSigns.AMBER)));
        if (copy.other()) {
            say(Tone.PROBLEM, t("it was written for another kind of database"));
            primaryButton().setDisable(true);
        } else if (!gone.isEmpty()) {
            say(Tone.NOTE, t("it replaces {0}", String.join(", ", gone)));
        } else if (!twice.isEmpty()) {
            say(Tone.NOTE, t("{0} are there already: it will be refused", String.join(", ", twice)));
        } else {
            say(Tone.NOTE, "");
        }
    }

    boolean cancelled() {
        return cancelled.get();
    }

    void now(long sent) {
        say(Tone.WORKING, sent >= copy.bytes() ? t("all of it is there, it is being done")
                : t("{0} of {1}", Figures.bytes(sent), Figures.bytes(copy.bytes())));
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        where.setDisable(false);
        name.setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
