package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import java.util.function.Consumer;
import javafx.scene.control.Button;

/** Something that is done to many at once, or that cannot be taken back: what there is now, what there will be, and the word that does it. */
public final class SureSheet extends Sheet {

    /** @param guard what has to be typed first, empty when it can be taken back */
    public SureSheet(String title, String name, String now, String then, String word, String guard, Runnable close, Consumer<SureSheet> act) {
        super(title, close);
        YardStrip strip = new YardStrip();
        pin(strip);
        strip.show(List.of(Stop.of(Sign.DISC, FineSigns.VIOLET, name, now).over(t("now")),
                Stop.of(Sign.DISC, guard.isEmpty() ? MapSigns.AMBER : FineSigns.FAULT, name, then).over(t("then"))), List.of(Tie.of(MapSigns.AMBER)));
        Button go = primary(word, () -> {
            primaryButton().setDisable(true);
            say(Tone.WORKING, t("sending"));
            act.accept(this);
        });
        if (!guard.isEmpty()) {
            danger(true);
            add(typedGuard(guard, go));
        }
    }

    public void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }
}
