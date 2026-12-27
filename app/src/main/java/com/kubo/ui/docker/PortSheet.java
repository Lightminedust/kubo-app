package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Way;
import com.kubo.model.docker.Yard;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.paint.Color;

/** A port of the server that leads into a container: who may come in by it, or a new one. */
final class PortSheet extends MakeSheet {

    private enum Who { EVERYONE, HERE, NOBODY }

    private static final String LOCAL = "127.0.0.1";

    /** The one that is there, null for a new one. */
    private final PortMapping port;
    private final Who now;
    private final Field outside = Field.text(null, "8080", "");
    private final Field inside = Field.text(null, "80", "");
    private final Segments<String> protocol = new Segments<>(List.of(new Cell<>("tcp", "tcp"), new Cell<>("udp", "udp")), "tcp", value -> planned());
    private final Segments<Who> who;

    PortSheet(YardDesk desk, Box box, PortMapping port) {
        super(desk, box, port == null ? t("open a port of {0}", box.called()) : t("port {0} of {1}", String.valueOf(port.hostPort()), box.called()),
                port == null ? t("open") : t("apply"));
        this.port = port;
        now = port == null ? null : port.exposure() == Exposure.LOCAL ? Who.HERE : Who.EVERYONE;
        Yard yard = desk.yard();
        if (port == null) {
            PortMapping known = box.facts().ports().stream().filter(one -> !one.isPublished()).findFirst().orElse(null);
            int usual = known != null ? known.containerPort() : UsualPorts.of(box.facts().image());
            if (usual > 0) {
                inside.input().setText(String.valueOf(usual));
                outside.input().setText(String.valueOf(free(yard, usual < 1024 ? 8000 + usual : usual)));
            }
            Label into = quiet("→");
            HBox both = new HBox(12, outside, into, inside);
            HBox.setHgrow(outside, Priority.ALWAYS);
            HBox.setHgrow(inside, Priority.ALWAYS);
            both.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            section(t("server → container"), both);
            section(t("protocol"), protocol);
            outside.input().textProperty().addListener((observable, before, text) -> planned());
            inside.input().textProperty().addListener((observable, before, text) -> planned());
        }
        List<Cell<Who>> cells = new ArrayList<>();
        boolean walled = yard.around().walled();
        cells.add(new Cell<>(Who.EVERYONE, t("everyone"), walled && !yard.around().guarded()
                ? t("docker lets it in, whatever {0} says", BoxWords.wall(yard)) : ""));
        List<Way> ways = yard.ways(box.name());
        cells.add(new Cell<>(Who.HERE, t("this server only"), ways.isEmpty() ? "" : t("{0} still leads to it", String.join(", ", ways.stream()
                .map(Way::host).distinct().limit(3).toList()))));
        if (port != null) {
            cells.add(new Cell<>(Who.NOBODY, t("nobody"), t("the containers of its networks still reach it")));
        }
        who = new Segments<>(cells, port == null ? Who.HERE : now == Who.EVERYONE ? Who.HERE : Who.NOBODY, value -> planned());
        section(t("who comes in"), who);
        begin();
    }

    /** The first one nobody has, from there on. */
    private static int free(Yard yard, int from) {
        int port = from;
        while (taken(yard, port) != null && port < 65535) {
            port++;
        }
        return port;
    }

    private static Box taken(Yard yard, int port) {
        return yard.boxes().stream().filter(one -> one.doors().stream().anyMatch(door -> door.hostPort() == port)).findFirst().orElse(null);
    }

    private static int number(Field field) {
        try {
            int port = Integer.parseInt(field.text().strip());
            return port < 1 || port > 65535 ? 0 : port;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int host() {
        return port == null ? number(outside) : port.hostPort();
    }

    @Override
    protected List<Remake.Wish> wishes() {
        String address = who.chosen() == Who.HERE ? LOCAL : "";
        if (port == null) {
            return host() == 0 || number(inside) == 0 ? List.of() : List.of(new Remake.Open(address, host(), number(inside), protocol.chosen()));
        }
        return who.chosen() == now ? List.of() : List.of(who.chosen() == Who.NOBODY ? new Remake.Close(port.hostPort(), port.protocol())
                : new Remake.Reach(address, port.hostPort(), port.containerPort(), port.protocol()));
    }

    @Override
    protected String refusal() {
        if (port != null) {
            return "";
        }
        if (box.facts().rights().onHostNetwork()) {
            return t("it is on the network of the server: its ports are open already");
        }
        Box other = host() == 0 ? null : taken(desk.yard(), host());
        return other != null ? t("{0} is taken by {1}", String.valueOf(host()), other.called()) : "";
    }

    @Override
    protected String note() {
        return t("made again, cut while it starts");
    }

    @Override
    protected void draw() {
        Yard yard = desk.yard();
        List<Stop> stops = new ArrayList<>();
        List<Tie> ties = new ArrayList<>();
        Who its = who.chosen();
        boolean everyone = its == Who.EVERYONE;
        Color open = MapSigns.AMBER;
        String chip = host() == 0 ? "?" : String.valueOf(host());
        Stop world = new Stop(Sign.GLOBE, everyone ? MapSigns.MAGENTA : FineSigns.DEAD, t("internet"), "", "", 0, !everyone);
        stops.add(world);
        if (everyone) {
            if (yard.around().walled()) {
                boolean lets = yard.around().lets(host());
                stops.add(new Stop(Sign.SHIELD, lets ? MapSigns.CYAN : FineSigns.DEAD, BoxWords.wall(yard), lets ? t("lets it in") : t("not asked"),
                        "", 0, !lets));
                ties.add(Tie.of(open));
            }
            ties.add(Tie.of(open));
        } else {
            stops.add(new Stop(Sign.SERVER, its == Who.HERE ? MapSigns.GREEN : FineSigns.DEAD, t("this server"), "", "", 0, false));
            ties.add(Tie.cut());
            ties.add(its == Who.HERE ? Tie.of(MapSigns.GREEN) : Tie.cut());
        }
        Color inked = everyone ? open : its == Who.HERE ? MapSigns.GREEN : FineSigns.DEAD;
        stops.add(new Stop(Sign.CHIP, inked, chip, "", "", 0, its == Who.NOBODY));
        ties.add(its == Who.NOBODY ? Tie.dashed(FineSigns.DEAD) : Tie.of(inked));
        stops.add(Stop.box(BoxWords.colour(box), box.called(), port != null ? t("inside {0}", String.valueOf(port.containerPort()))
                : number(inside) == 0 ? "" : t("inside {0}", String.valueOf(number(inside))), BoxWords.share(yard, box)));
        strip.show(stops, ties);
    }

    private String said() {
        String its = String.valueOf(host());
        return port == null ? t("port {0} opened", its) : who.chosen() == Who.NOBODY ? t("port {0} closed", its)
                : who.chosen() == Who.HERE ? t("port {0} for this server only", its) : t("port {0} for everyone", its);
    }

    @Override
    protected Moment done(YardJobs.Outcome outcome) {
        return desk.moment(Moment.What.CHANGED, box, said(), 0);
    }

    @Override
    protected String told(YardJobs.Outcome outcome) {
        String cut = JobWords.cut(outcome.away());
        return box.called() + "  ·  " + said() + (cut.isEmpty() ? "" : "  ·  " + cut);
    }
}
