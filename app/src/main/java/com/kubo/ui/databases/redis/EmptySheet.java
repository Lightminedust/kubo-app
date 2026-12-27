package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.RedisFacts;
import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import com.kubo.ui.docker.YardStrip;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.control.Button;

/** Everything a Redis holds deleted, in one of its databases or in all of them. There is no way back from it. */
final class EmptySheet extends Sheet {

    private final Room room;
    private final YardStrip strip = new YardStrip();
    private final Segments<Boolean> which;

    EmptySheet(Room room, Runnable close, Consumer<Boolean> act) {
        super(t("empty {0}", room.held().store().called()), close);
        this.room = room;
        danger(true);
        pin(strip);
        RedisFacts facts = room.facts();
        boolean several = facts.bases().size() > 1;
        which = new Segments<>(List.of(new Cell<>(false, t("database {0}", room.base()), DataWords.keys(facts.keys(room.base()))),
                new Cell<>(true, Words.context("redis", "all of them"), DataWords.keys(facts.keys()))), false, value -> draw());
        if (several) {
            section(Words.context("redis", "which"), which);
        }
        Button go = primary(t("delete everything"), () -> {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            act.accept(which.chosen());
        });
        add(typedGuard(room.held().store().called(), go));
        draw();
    }

    private void draw() {
        long keys = which.chosen() ? room.facts().keys() : room.facts().keys(room.base());
        strip.show(List.of(Stop.of(Sign.DISC, FineSigns.VIOLET, room.held().store().called(), DataWords.keys(keys)).over(t("now")),
                Stop.of(Sign.DISC, FineSigns.FAULT, room.held().store().called(), DataWords.keys(0)).over(t("then"))),
                List.of(Tie.of(MapSigns.AMBER)));
    }

    void failed(String why) {
        say(Tone.PROBLEM, why);
        primaryButton().setDisable(false);
    }
}
