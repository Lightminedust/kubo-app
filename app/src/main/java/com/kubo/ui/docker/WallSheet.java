package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Yard;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javafx.scene.Node;

/** What stands between the internet and the containers: the ports the firewall lets in, and those Docker opens beside it. */
final class WallSheet extends Sheet {

    private record Door(Box box, PortMapping port) {
    }

    WallSheet(YardDesk desk) {
        super(t("from the internet"), desk::hide);
        Yard yard = desk.yard();
        Around around = yard.around();
        List<Door> open = new ArrayList<>();
        for (Box box : yard.boxes()) {
            for (PortMapping port : box.doors()) {
                if (port.exposure() == Exposure.PUBLIC && open.stream().noneMatch(one -> one.port().hostPort() == port.hostPort()
                        && one.box().id().equals(box.id()))) {
                    open.add(new Door(box, port));
                }
            }
        }
        open.sort(Comparator.comparing((Door one) -> !yard.aroundTheWall(one.port())).thenComparing(one -> one.port().hostPort()));
        String wall = BoxWords.wall(yard);
        boolean known = around.walled() || around.open();
        List<Door> beside = open.stream().filter(one -> yard.aroundTheWall(one.port())).toList();
        YardStrip strip = new YardStrip();
        List<Stop> stops = new ArrayList<>(List.of(Stop.of(Sign.GLOBE, MapSigns.MAGENTA, t("internet"), ""),
                new Stop(Sign.SHIELD, around.walled() ? MapSigns.CYAN : FineSigns.DEAD, wall, !known ? t("needs root") : around.walled()
                        ? around.let().isEmpty() ? t("lets nothing in") : t("lets {0} in", some(around.let())) : t("off"), "", 0, !around.walled())));
        List<Tie> ties = new ArrayList<>(List.of(Tie.of(around.walled() ? MapSigns.CYAN : MapSigns.AMBER)));
        if (!open.isEmpty()) {
            stops.add(Stop.box(beside.isEmpty() ? MapSigns.GREEN : MapSigns.AMBER, open.size() == 1 ? t("1 port") : t("{0} ports", open.size()),
                    beside.isEmpty() ? "" : beside.size() == 1 ? t("1 beside {0}", wall) : t("{0} beside {1}", beside.size(), wall), 0));
            ties.add(Tie.of(beside.isEmpty() ? MapSigns.GREEN : MapSigns.AMBER));
        }
        strip.show(stops, ties);
        pin(strip);
        if (open.isEmpty()) {
            add(quiet(t("no container is open to the internet")));
            return;
        }
        List<Node> lines = new ArrayList<>();
        for (Door one : open) {
            boolean around1 = yard.aroundTheWall(one.port());
            String said = around1 ? t("docker lets it in beside {0}", wall) : around.walled() ? t("let in by {0}", wall) : "";
            lines.add(line(new javafx.scene.layout.HBox(14, tone(name(String.valueOf(one.port().hostPort())), around1 ? "warn" : ""),
                    words(BoxWords.among(yard, one.box())), quiet(said)), link(t("change"), () -> desk.door(one.box(), one.port()))));
        }
        add(lines(lines));
    }

    private static String some(List<Integer> ports) {
        String first = String.join(", ", ports.stream().limit(4).map(String::valueOf).toList());
        return ports.size() > 4 ? first + "…" : first;
    }
}
