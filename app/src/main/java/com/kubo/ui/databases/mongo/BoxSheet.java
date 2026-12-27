package com.kubo.ui.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.i18n.Words.t;

import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import javafx.application.Platform;
import javafx.scene.Node;

/** One more collection: for documents, for the latest ones only, or for measures that come one after the other. */
final class BoxSheet extends Sheet {

    enum Kind { BOX, LATEST, MEASURES }

    private final YardStrip strip = new YardStrip();
    private final Field name = Field.text(null, "orders", "");
    private final Field size = Field.text(null, "100", "100");
    private final Field moment = Field.text(null, "at", "at");
    private final Field who = Field.text(null, "sensor", "");
    private final Field days = Field.text(null, t("for ever"), "");
    private final Segments<Kind> kind;
    private final Node large;
    private final Node when;
    private final Node by;
    private final Node kept;
    private final String base;

    BoxSheet(String base, Set<String> there, Runnable close, BiConsumer<String, Map<String, Object>> make) {
        super(t("new collection"), close);
        this.base = base;
        pin(strip);
        section(t("name"), name);
        kind = new Segments<>(List.of(new Cell<>(Kind.BOX, t("documents")), new Cell<>(Kind.LATEST, t("only the latest")), new Cell<>(Kind.MEASURES,
                t("measures"))), Kind.BOX, its -> draw());
        section(t("what it holds"), kind);
        large = section(t("at most, in MB"), size);
        when = section(t("the field of the moment"), moment);
        by = section(t("the field of who measures"), who);
        kept = section(t("kept for, in days"), days);
        primary(t("create"), () -> {
            String its = name.text().strip();
            if (its.isEmpty() || there.contains(its) || !its.matches("[^$\\x00]+") || its.startsWith("system.")) {
                name.say(its.isEmpty() ? t("it needs a name") : there.contains(its) ? t("{0} is there already", its) : t("not a name it takes"),
                        false);
                return;
            }
            Map<String, Object> options = new LinkedHashMap<>();
            if (kind.chosen() == Kind.LATEST) {
                if (!size.text().strip().matches("[1-9]\\d{0,6}")) {
                    size.say(t("a whole number"), false);
                    return;
                }
                options.put("capped", true);
                options.put("size", Long.parseLong(size.text().strip()) << 20);
            } else if (kind.chosen() == Kind.MEASURES) {
                if (moment.text().isBlank()) {
                    moment.say(t("to fill in"), false);
                    return;
                }
                Map<String, Object> series = doc("timeField", moment.text().strip());
                if (!who.text().isBlank()) {
                    series.put("metaField", who.text().strip());
                }
                options.put("timeseries", series);
                if (days.text().strip().matches("[1-9]\\d{0,5}")) {
                    options.put("expireAfterSeconds", Long.parseLong(days.text().strip()) * 86_400);
                }
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            make.accept(its, options);
        });
        name.input().textProperty().addListener((observable, before, now) -> {
            name.say("", true);
            draw();
        });
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    private void draw() {
        Kind its = kind.chosen();
        Sheet.show(large, its == Kind.LATEST);
        Sheet.show(when, its == Kind.MEASURES);
        Sheet.show(by, its == Kind.MEASURES);
        Sheet.show(kept, its == Kind.MEASURES);
        strip.show(List.of(Stop.of(its == Kind.MEASURES ? Sign.CHIP : Sign.FILE, name.text().isBlank() ? FineSigns.DEAD : MapSigns.GREEN,
                name.text().isBlank() ? "?" : name.text().strip(), t("new")), Stop.of(Sign.DISC, MapSigns.GREEN, base, "mongodb")),
                List.of(Tie.of(MapSigns.GREEN)));
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
