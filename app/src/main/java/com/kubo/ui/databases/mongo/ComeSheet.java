package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.MongoTalk.Twice;
import com.kubo.databases.mongo.Shape;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import com.kubo.ui.look.Worn;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.layout.FlowPane;

/** The documents of a file on their way to a collection: what they are made of, where they go, and what becomes of those that are there already. */
final class ComeSheet extends Sheet {

    interface Hands {
        void bring(String box, Twice twice);
    }

    private final AtomicBoolean cancelled;
    private final MongoPaper.Sheet file;
    private final Shape shape;
    private final Set<String> there;
    private final YardStrip strip = new YardStrip();
    private final Field name;
    private final Segments<Twice> twice;
    private final Node same;

    /** @param box where they go, empty when that is to be chosen */
    ComeSheet(MongoPaper.Sheet file, String box, Set<String> there, Runnable close, Hands hands) {
        this(new AtomicBoolean(), file, box, there, close, hands);
    }

    private ComeSheet(AtomicBoolean cancelled, MongoPaper.Sheet file, String box, Set<String> there, Runnable close, Hands hands) {
        super(box.isEmpty() ? t("import") : t("import in {0}", box), () -> {
            cancelled.set(true);
            close.run();
        });
        this.cancelled = cancelled;
        this.file = file;
        this.there = there;
        shape = Shape.of(file.first());
        pin(strip);
        String plain = file.file().getFileName().toString().replaceAll("(?i)(\\.(json|jsonl|ndjson|csv|tsv|bson|gz))+$", "")
                .replaceAll("[^\\w.-]+", "_");
        name = Field.text(null, "orders", box.isEmpty() ? plain.substring(plain.lastIndexOf('.') + 1) : box);
        Sheet.show(section(t("collection"), name), box.isEmpty());
        FlowPane fields = new FlowPane(12, 6);
        shape.fields().stream().limit(24).forEach(one -> {
            var word = Sheet.quiet(one.name() + "  " + one.kind());
            Worn.style(word, "-fx-text-fill: " + com.kubo.ui.KuboCard.hex(MongoWords.ink(one.kind())) + ";");
            fields.getChildren().add(word);
        });
        section(t("fields"), fields);
        twice = new Segments<>(List.of(new Cell<>(Twice.STOP, Words.context("sql", "stop")),
                new Cell<>(Twice.LEAVE, Words.context("sql", "leave it")),
                new Cell<>(Twice.REPLACE, Words.context("sql", "replace it"))), Twice.STOP, value -> { });
        same = section(t("same _id"), twice);
        primary(t("import"), () -> {
            String to = name.text().strip();
            if (to.isEmpty() || !to.matches("[^$\\x00]+")) {
                name.say(t("it needs a name"), false);
                return;
            }
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            hands.bring(to, twice.chosen());
        });
        name.input().textProperty().addListener((observable, before, now) -> {
            name.say("", true);
            draw();
        });
        draw();
    }

    private void draw() {
        String to = name.text().strip();
        boolean fresh = !there.contains(to);
        Sheet.show(same, !fresh && shape.at("_id") != null);
        strip.show(List.of(Stop.of(Sign.FILE, MapSigns.AMBER, file.file().getFileName().toString(),
                file.all() ? MongoWords.documents(file.first().size())
                : t("more than {0}", MongoWords.documents(file.first().size()))), Stop.of(Sign.FILE, to.isEmpty() ? FineSigns.DEAD : MapSigns.GREEN,
                to.isEmpty() ? "?" : to, fresh ? t("new") : "")), List.of(Tie.of(MapSigns.AMBER)));
    }

    boolean cancelled() {
        return cancelled.get();
    }

    void now(long many) {
        say(Tone.WORKING, MongoWords.documents(many));
    }

    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }

    static Set<String> names(List<com.kubo.databases.mongo.Box> all) {
        return all.stream().map(com.kubo.databases.mongo.Box::name).collect(Collectors.toSet());
    }
}
