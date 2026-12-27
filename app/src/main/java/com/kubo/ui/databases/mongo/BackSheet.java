package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoPaper.Saved;
import com.kubo.databases.mongo.MongoTalk.Twice;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

/** A saved database on its way back: which of its collections, into which database, and what becomes of what is there already. */
final class BackSheet extends Sheet {

    interface Hands {
        void bring(String base, List<Saved> those, Twice twice);
    }

    private final AtomicBoolean cancelled;
    private final YardStrip strip = new YardStrip();
    private final Path file;
    private final List<Saved> all;
    private final List<Check> picked = new ArrayList<>();
    private final Segments<Boolean> where;
    private final Field name;
    private final Node called;
    private final Segments<Twice> twice;
    private final Node same;
    private final String base;
    private final Set<String> there;

    /** @param there the collections of the database that is open */
    BackSheet(Path file, List<Saved> all, String base, Set<String> there, Set<String> bases, Runnable close, Hands hands) {
        this(new AtomicBoolean(), file, all, base, there, bases, close, hands);
    }

    private BackSheet(AtomicBoolean cancelled, Path file, List<Saved> all, String base, Set<String> there, Set<String> bases, Runnable close,
            Hands hands) {
        super(t("import {0}", file.getFileName()), () -> {
            cancelled.set(true);
            close.run();
        });
        this.cancelled = cancelled;
        this.file = file;
        this.all = all;
        this.base = base;
        this.there = there;
        pin(strip);
        String plain = file.getFileName().toString().replaceAll("(?i)\\.zip$", "").replaceAll("-\\d{4}-\\d{2}-\\d{2}$", "")
                .replaceAll("[^\\w-]+", "_");
        String free = plain.isEmpty() ? "copy" : plain;
        for (int i = 2; bases.contains(free); i++) {
            free = plain + "_" + i;
        }
        name = Field.text(null, "shop", free);
        where = new Segments<>(List.of(new Cell<>(false, base.isEmpty() ? t("the one that is open") : base,
                base.isEmpty() ? "" : t("the one that is open"),
                base.isEmpty() ? t("none is open") : null), new Cell<>(true, t("a new one"), "")), true, its -> draw());
        section(t("into"), where);
        called = section(t("name"), name);
        VBox lines = new VBox(6);
        for (Saved one : all) {
            Check check = new Check(one.box(), one.bytes() > 0 ? Figures.bytes(one.bytes()) : "", true, on -> draw());
            picked.add(check);
            lines.getChildren().add(check);
        }
        section(t("in the file"), lines);
        twice = new Segments<>(List.of(new Cell<>(Twice.STOP, Words.context("sql", "stop")),
                new Cell<>(Twice.LEAVE, Words.context("sql", "leave it")),
                new Cell<>(Twice.REPLACE, Words.context("sql", "replace it"))), Twice.LEAVE, value -> { });
        same = section(t("same _id"), twice);
        primary(t("import"), () -> {
            String into = where.chosen() ? name.text().strip() : base;
            if (where.chosen() && (!into.matches("[^/\\\\. \"$*<>:|?]{1,63}") || bases.contains(into))) {
                name.say(into.isEmpty() ? t("it needs a name") : bases.contains(into) ? t("{0} is there already", into) : t("not a name it takes"),
                        false);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.bring(into, those(), twice.chosen());
        });
        name.input().textProperty().addListener((observable, before, now) -> {
            name.say("", true);
            draw();
        });
        draw();
    }

    private List<Saved> those() {
        List<Saved> its = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (picked.get(i).on()) {
                its.add(all.get(i));
            }
        }
        return its;
    }

    private void draw() {
        boolean fresh = where.chosen();
        List<Saved> those = those();
        Sheet.show(called, fresh);
        Sheet.show(same, !fresh && those.stream().anyMatch(one -> there.contains(one.box())));
        String into = fresh ? name.text().strip() : base;
        strip.show(List.of(Stop.of(Sign.FILE, MapSigns.CYAN, file.getFileName().toString(),
                those.size() == 1 ? t("1 collection") : t("{0} collections",
                those.size())), Stop.of(Sign.DISC, MapSigns.GREEN, into.isEmpty() ? "?" : into, fresh ? t("new") : "")),
                List.of(Tie.of(MapSigns.CYAN)));
        if (primaryButton() != null) {
            primaryButton().setDisable(those.isEmpty());
        }
    }

    boolean cancelled() {
        return cancelled.get();
    }

    void now(String box, long many) {
        say(Tone.WORKING, box + "  \u00b7  " + MongoWords.documents(many));
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
