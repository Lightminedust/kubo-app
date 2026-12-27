package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;
import javafx.application.Platform;

/** A network of its own for containers that must find each other by their names, open to the internet or closed to it. */
final class NetSheet extends Sheet {

    private final YardDesk desk;
    private final List<String> taken;
    private final YardStrip strip = new YardStrip();
    private final Field name = Field.text(null, "backend", "");
    private final Segments<Boolean> closed;

    NetSheet(YardDesk desk, List<String> taken) {
        super(t("new network"), desk::hide);
        this.desk = desk;
        this.taken = taken;
        pin(strip);
        section(t("name"), name);
        closed = new Segments<>(List.of(new Cell<>(false, Words.context("network", "open"), t("its containers reach the internet")),
                new Cell<>(true, t("closed"), t("its containers only reach each other"))), false, value -> draw());
        section(t("internet"), closed);
        primary(t("create"), this::go);
        name.input().textProperty().addListener((observable, before, now) -> draw());
        draw();
        Platform.runLater(() -> name.input().requestFocus());
    }

    private String called() {
        return name.text().strip();
    }

    private void draw() {
        String wrong = called().isEmpty() ? "" : !called().matches("[A-Za-z0-9][A-Za-z0-9_.-]*") ? t("letters, digits, . _ and - only")
                : taken.contains(called()) ? t("{0} is there already", called()) : "";
        name.say(wrong, false);
        primaryButton().setDisable(called().isEmpty() || !wrong.isEmpty());
        boolean open = !closed.chosen();
        strip.show(List.of(new Stop(Sign.BOX, FineSigns.DEAD, t("nobody yet"), "", "", 0, true),
                Stop.of(Sign.HUB, FineSigns.VIOLET, called().isEmpty() ? "?" : called(), ""),
                new Stop(Sign.GLOBE, open ? MapSigns.MAGENTA : FineSigns.DEAD, t("internet"), "", "", 0, !open)),
                List.of(Tie.of(FineSigns.VIOLET), open ? Tie.of(MapSigns.MAGENTA) : Tie.cut()));
    }

    private void go() {
        String its = called();
        boolean inside = closed.chosen();
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        desk.send(this, t("new network"), () -> desk.docker().createNetwork(its, inside), t("{0} created", its), null, why -> {
            if (why != null) {
                say(Tone.PROBLEM, why);
                primaryButton().setDisable(false);
            }
        });
    }
}
