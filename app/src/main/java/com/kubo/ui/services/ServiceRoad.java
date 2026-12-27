package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.services.Door;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Starter;
import com.kubo.model.services.UnitFacts;
import com.kubo.ui.MapSigns;
import com.kubo.ui.network.AppRoad;
import com.kubo.ui.network.AppRoad.From;
import com.kubo.ui.network.AppRoad.Gate;
import com.kubo.ui.network.AppRoad.In;
import com.kubo.ui.network.AppRoad.Stop;
import com.kubo.ui.network.RoadPicture;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who comes to a service and what it calls, with what systemd ties it to: on its left what starts it and what stops when it
 * does, on its right what it does not run without. A service that is in both is there once.
 */
final class ServiceRoad {

    private static final String TIMER = "timer:";
    /** Without the network there is nobody from outside, so no firewall on the way. */
    private static final AppRoad.Wall NO_WALL = new AppRoad.Wall("", "", MapSigns.DIM, false, true);

    private ServiceRoad() {
    }

    /** The timer of this key, empty when it is one of something else. */
    static String timer(Stop stop) {
        return stop.key().startsWith(TIMER) ? stop.key().substring(TIMER.length()) : "";
    }

    /**
     * @param map the network, null while it is not read
     * @return null when that leaves nothing to say of who comes to it
     */
    static AppRoad of(NetworkMap map, ServiceUnit unit, ServicesReport report) {
        Map<Integer, Color> colours = map == null ? Map.of() : AppRoad.colours(map);
        List<In> tied = tied(unit, report, colours);
        List<Stop> needs = needs(unit, report, colours);
        if (map == null) {
            // Its ports without the way to them would look like ports nobody may come to.
            return report.doors(unit.name()).isEmpty() && !(tied.isEmpty() && needs.isEmpty())
                    ? new AppRoad(NO_WALL, tied, needs, Map.of(), false) : null;
        }
        Set<String> names = new LinkedHashSet<>(List.of(unit.name()));
        report.starters(unit.name()).stream().filter(one -> one.kind() == Starter.Kind.SOCKET).map(Starter::unit).forEach(names::add);
        AppRoad road = AppRoad.of(map, names, report.doors(unit.name()));
        List<In> ways = new ArrayList<>();
        for (In way : road.ways()) {
            Stop last = way.by().isEmpty() ? null : way.by().get(way.by().size() - 1);
            Stop same = last == null || last.key().isEmpty() ? null : tied.stream().map(one -> one.by().get(0)).filter(one -> one.key()
                    .equals(last.key())).findFirst().orElse(null);
            if (same == null) {
                ways.add(way);
                continue;
            }
            List<Stop> by = new ArrayList<>(way.by());
            by.set(by.size() - 1, said(last, same.under()));
            ways.add(new In(way.from(), way.place(), way.colour(), way.gate(), way.says(), by, way.sites(), way.port(), way.count()));
        }
        tied.stream().filter(one -> road.ways().stream().noneMatch(way -> way.by().stream().anyMatch(stop -> stop.key()
                .equals(one.by().get(0).key())))).forEach(ways::add);
        List<Stop> calls = new ArrayList<>();
        for (Stop stop : road.calls()) {
            calls.add(needs.stream().filter(one -> one.key().equals(stop.key())).findFirst().map(one -> said(stop, one.under()))
                    .orElse(stop));
        }
        needs.stream().filter(one -> road.calls().stream().noneMatch(stop -> stop.key().equals(one.key()))).forEach(calls::add);
        return new AppRoad(road.wall(), ways, calls, road.ports(), road.told());
    }

    /** Who has the port a service was to answer on, null when nobody is known to. */
    static Stop holder(NetworkMap map, ServicesReport report, ServiceUnit unit, int port) {
        if (port <= 0) {
            return null;
        }
        for (ServiceUnit other : report.units()) {
            if (!other.name().equals(unit.name()) && report.doors(other.name()).stream().anyMatch(door -> door.port() == port
                    && !door.udp())) {
                return new Stop(other.shortName(), port, "", MapSigns.DIM, AppRoad.service(other.name()), 0);
            }
        }
        String name = map == null ? null : AppRoad.holder(map, port);
        if (name == null || name.isEmpty() || name.equals(unit.shortName())) {
            return null;
        }
        String key = map.listening().stream().filter(one -> one.port() == port && one.owner().kind() == ServiceOwner.Kind.PM2)
                .findFirst().map(one -> AppRoad.app(one.owner().label())).orElse("");
        return new Stop(name, port, "", MapSigns.DIM, key, 0);
    }

    private static Stop said(Stop stop, String more) {
        return new Stop(stop.name(), stop.port(), stop.under().isEmpty() ? more : stop.under() + " · " + more, stop.colour(),
                stop.key(), stop.count());
    }

    /** What starts it without anybody asking, and what stops with it. */
    private static List<In> tied(ServiceUnit unit, ServicesReport report, Map<Integer, Color> colours) {
        List<In> tied = new ArrayList<>();
        for (Starter starter : report.starters(unit.name())) {
            String said = !starter.armed() ? "" : switch (starter.kind()) {
                case TIMER -> starter.next() == null ? t("starts it at its hour") : ServiceWords.at(starter.next(), report);
                case PATH -> t("starts it when a file changes");
                // One that runs has the port itself: what waited for the first call is not on the way any more.
                case SOCKET -> unit.active() ? "" : t("starts it when it is called");
            };
            if (!said.isEmpty()) {
                tied.add(way(new Stop(starter.unit(), 0, said, MapSigns.DIM, starter.kind() == Starter.Kind.TIMER ? TIMER
                        + starter.unit() : AppRoad.service(starter.unit()), 0)));
            }
        }
        if (unit.active()) {
            for (String name : UnitFacts.of(report.facts(), unit.name()).holds()) {
                ServiceUnit other = report.unit(name);
                if (other != null && other.running()) {
                    tied.add(way(stop(other, report, colours, t("stops with it"))));
                }
            }
        }
        return tied;
    }

    private static List<Stop> needs(ServiceUnit unit, ServicesReport report, Map<Integer, Color> colours) {
        List<Stop> needs = new ArrayList<>();
        for (String name : report.facts(unit.name()).needs()) {
            ServiceUnit other = report.unit(name);
            if (other != null && !other.load().equals("not-found")) {
                needs.add(stop(other, report, colours, other.active() || other.oneShot() ? t("required") : t("required") + " · "
                        + Words.context("service", other.failed() ? "failed" : "stopped")));
            }
        }
        return needs;
    }

    private static Stop stop(ServiceUnit other, ServicesReport report, Map<Integer, Color> colours, String under) {
        List<Door> doors = report.doors(other.name());
        int port = doors.isEmpty() ? 0 : doors.get(0).port();
        Color colour = other.failed() ? MapSigns.ALERT : port == 0 ? MapSigns.DIM : colours.getOrDefault(port, MapSigns.DIM);
        return new Stop(other.shortName(), port, under, colour, AppRoad.service(other.name()), 0);
    }

    private static In way(Stop stop) {
        return new In(From.SERVER, "", MapSigns.DIM, Gate.NONE, "", List.of(stop), List.of(), RoadPicture.NO_PORT, 0);
    }
}
