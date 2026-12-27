package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;

/** One more container for a network. */
final class JoinSheet extends Sheet {

    private final YardDesk desk;
    private final DockerNetwork network;
    private final YardStrip strip = new YardStrip();
    private Box chosen;

    JoinSheet(YardDesk desk, DockerNetwork network) {
        super(t("add to {0}", network.name()), desk::hide);
        this.desk = desk;
        this.network = network;
        Yard yard = desk.yard();
        List<Box> others = yard.boxes().stream().filter(one -> !one.facts().rights().onHostNetwork()
                && one.facts().plugs().stream().noneMatch(plug -> plug.network().equals(network.name()))).toList();
        primary(t("plug in"), this::go).setDisable(others.isEmpty());
        if (others.isEmpty()) {
            add(quiet(t("every container is in it already")));
            return;
        }
        chosen = others.get(0);
        pin(strip);
        section(t("container"), new Segments<>(others.stream().map(one -> new Cell<>(one, BoxWords.among(yard, one))).toList(), chosen,
                Math.min(4, others.size()), one -> {
                    chosen = one;
                    draw();
                }));
        draw();
    }

    private void draw() {
        strip.show(PlugSheet.stops(desk.yard(), chosen, network.name()), List.of(Tie.of(FineSigns.VIOLET), Tie.of(FineSigns.VIOLET)));
        say(Tone.NOTE, chosen.stack().isEmpty() ? "" : t("its file does not know: gone the next time it is made again"));
    }

    private void go() {
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        desk.send(this, t("add to {0}", network.name()), () -> desk.docker().connect(network.name(), chosen.name()),
                chosen.called() + "  →  " + network.name(),
                desk.moment(Moment.What.CHANGED, chosen, t("plugged into {0}", network.name()), 0), why -> {
                    if (why != null) {
                        say(Tone.PROBLEM, why);
                        primaryButton().setDisable(false);
                    }
                });
    }
}
