package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;

/** One more network for a container: whom it will reach there. */
final class PlugSheet extends Sheet {

    private final YardDesk desk;
    private final Box box;
    private final YardStrip strip = new YardStrip();
    private Segments<String> all;

    PlugSheet(YardDesk desk, Box box) {
        super(t("plug in {0}", box.called()), desk::hide);
        this.desk = desk;
        this.box = box;
        setSubtitle(box.stack());
        pin(strip);
        primary(t("plug in"), this::go).setDisable(true);
        strip.show(List.of(Stop.box(BoxWords.colour(box), box.called(), "", BoxWords.share(desk.yard(), box))), List.of());
        say(Tone.WORKING, t("reading"));
    }

    void take(List<DockerNetwork> networks) {
        List<String> its = box.facts().plugs().stream().map(BoxFacts.Plug::network).toList();
        List<Cell<String>> cells = networks.stream().filter(one -> !one.isBuiltIn() && !its.contains(one.name()))
                .map(one -> new Cell<>(one.name(), one.name(), one.internal() ? t("no way out to the internet") : "")).toList();
        say(Tone.NOTE, box.stack().isEmpty() ? "" : t("its file does not know: gone the next time it is made again"));
        if (cells.isEmpty()) {
            say(Tone.PROBLEM, t("there is no other network"));
            return;
        }
        all = new Segments<>(cells, cells.get(0).value(), Math.min(3, cells.size()), value -> draw());
        section(t("network"), all);
        primaryButton().setDisable(false);
        draw();
    }

    void lose(String why) {
        say(Tone.PROBLEM, why);
    }

    private void draw() {
        strip.show(stops(desk.yard(), box, all.chosen()), List.of(Tie.of(FineSigns.VIOLET), Tie.of(FineSigns.VIOLET)));
    }

    /** It, a network, and those it reaches there. */
    static List<Stop> stops(Yard yard, Box box, String network) {
        List<Box> others = yard.boxes().stream().filter(one -> !one.id().equals(box.id())
                && one.facts().plugs().stream().anyMatch(plug -> plug.network().equals(network))).toList();
        String names = String.join(", ", others.stream().limit(2).map(one -> BoxWords.among(yard, one)).toList())
                + (others.size() > 2 ? " +" + (others.size() - 2) : "");
        Stop there = others.isEmpty() ? new Stop(Sign.BOX, FineSigns.DEAD, t("nobody yet"), "", "", 0, true)
                : Stop.box(BoxWords.colour(others.get(0)), names, others.size() == 1 ? "" : DockerWords.containers(others.size()),
                BoxWords.share(yard, others.get(0)));
        return List.of(Stop.box(BoxWords.colour(box), box.called(), "", BoxWords.share(yard, box)), Stop.of(Sign.HUB, FineSigns.VIOLET, network, ""),
                there);
    }

    private void go() {
        String network = all.chosen();
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        desk.send(this, t("plug in {0}", box.called()), () -> desk.docker().connect(network, box.name()), box.called() + "  →  " + network,
                desk.moment(Moment.What.CHANGED, box, t("plugged into {0}", network), 0), why -> {
                    if (why != null) {
                        say(Tone.PROBLEM, why);
                        primaryButton().setDisable(false);
                    }
                });
    }
}
