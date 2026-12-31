package com.kubo.ui.connection;

import static com.kubo.i18n.Words.t;

import com.kubo.bridge.Bridge;
import com.kubo.bridge.BridgeRead;
import com.kubo.bridge.BridgeService;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.Hops;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.links.Access;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.collections.ListChangeListener;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The servers that are open already when another one is asked for, as the map of the connection page draws them: those signed in to from this
 * computer, the ones their links lead to, and the ones a bridge joins to them. Used on the JavaFX thread only.
 */
final class Beside {

    private static final String SERVER = "server:";
    private static final String BRIDGED = "bridged:";

    private final Runnable changed;
    private final Consumer<Server> failed;
    private final Set<Server> followed = new HashSet<>();
    private final InvalidationListener moved = observable -> told();
    private final ListChangeListener<Server> listed = change -> {
        follow();
        told();
    };
    /** The servers of the session on the map, by what it calls them. */
    private final Map<String, Server> doors = new HashMap<>();
    /** The ones only a bridge is known of, with the server it starts from. */
    private final Map<String, Server> across = new HashMap<>();
    private Map<Server, BridgeRead> bridges = Map.of();
    /** The one that was asked for, until it is open or says why not. */
    private Server awaited;
    private boolean closed;

    /**
     * @param changed something of them is to be drawn again
     * @param failed  the one that was asked for could not be opened
     */
    Beside(Runnable changed, Consumer<Server> failed) {
        this.changed = changed;
        this.failed = failed;
        Servers.all().addListener(listed);
        follow();
        readBridges();
    }

    void close() {
        closed = true;
        Servers.all().removeListener(listed);
        for (Server one : followed) {
            one.stateProperty().removeListener(moved);
            one.nameProperty().removeListener(moved);
            one.linkProperty().removeListener(moved);
        }
        followed.clear();
    }

    private void follow() {
        for (Server one : Servers.all()) {
            if (followed.add(one)) {
                one.stateProperty().addListener(moved);
                one.nameProperty().addListener(moved);
                one.linkProperty().addListener(moved);
            }
        }
    }

    private void told() {
        if (closed) {
            return;
        }
        if (awaited != null && awaited.state() == Server.State.FAILED) {
            Server lost = awaited;
            awaited = null;
            failed.accept(lost);
        }
        changed.run();
    }

    /** Goes to one of them, reached first when it is not open. */
    void enter(Server server) {
        awaited = server.open() ? null : server;
        Servers.show(server);
    }

    /** The one the map calls so, or null for one that is not part of the session. */
    Server of(String id) {
        return doors.get(id);
    }

    /** The server at the other end of whose bridge this one stands, or null. */
    Server bridgedTo(String id) {
        return across.get(id);
    }

    /** The one signed in to from this computer with this very account, or null. */
    static Server signedIn(SshTarget target) {
        return Servers.all().stream().filter(one -> one.via() == null && !one.computer() && (one.state() == Server.State.OPEN
                || one.state() == Server.State.OPENING) && target.equals(target(one))).findFirst().orElse(null);
    }

    /** Where it is and who signs in there, or null when that is not known. */
    static SshTarget target(Server server) {
        if (server.connection() != null) {
            return server.connection().target();
        }
        if (server.link() != null) {
            String account = server.link().account();
            return new SshTarget(account == null || account.isBlank() ? "user" : account, server.link().host(), server.link().port());
        }
        return server.saved() == null ? null : server.saved().target();
    }

    // On the map

    /**
     * These with the servers of the session: the saved ones that are open say so, the others take their place among them.
     *
     * @param wanted what is looked for among them, in lower case, or empty
     */
    List<Way> with(List<Way> ways, Outside outside, String wanted) {
        doors.clear();
        across.clear();
        Map<Server, String> ids = new LinkedHashMap<>();
        Map<String, Way> all = new LinkedHashMap<>();
        Set<String> places = new HashSet<>();
        Set<String> hosts = new HashSet<>();
        for (Server one : Servers.all()) {
            SshTarget its = one.computer() ? null : target(one);
            if (its != null) {
                places.add(WayPlan.address(its));
                hosts.add(its.host());
            }
        }
        for (Way way : ways) {
            if (way.sort() == Way.Sort.BETWEEN && places.contains(WayPlan.address(way.target()))
                    || way.sort() == Way.Sort.FOUND && hosts.contains(way.target().host())) {
                // It is drawn as the open server it is.
                continue;
            }
            Server its = way.sort() == Way.Sort.SAVED || way.sort() == Way.Sort.CONFIG ? signedIn(way.target()) : null;
            if (its != null && !ids.containsKey(its)) {
                ids.put(its, way.id());
                doors.put(way.id(), its);
                all.put(way.id(), way.standing(stand(its), its.problem()));
            } else {
                all.put(way.id(), way);
            }
        }
        for (Server one : Servers.all()) {
            SshTarget target = target(one);
            if (one.computer() || ids.containsKey(one) || target == null) {
                continue;
            }
            Server via = one.via();
            if (via == null && one.state() != Server.State.OPEN && one.state() != Server.State.OPENING
                    || !wanted.isEmpty() && !(one.name() + " " + target).toLowerCase(java.util.Locale.ROOT).contains(wanted)) {
                continue;
            }
            outside.look(target);
            SshTarget from = via == null || via.computer() ? null : target(via);
            String id = SERVER + (one.link() == null ? target.toString() : one.link().dir() + "@" + (from == null ? "" : from));
            Way way = new Way(id, via == null ? Way.Sort.OPEN : Way.Sort.LINKED, one.name(), target, true, "", true, false,
                    from == null ? "" : Hops.text(List.of(from)), 0, outside.roadTo(target), false, null, null)
                    .standing(stand(one), one.problem());
            if (via != null) {
                Access access = one.access();
                way = way.tied(t("linked") + (access == null ? "" : " · " + Words.context("access", access.word())), colour(access));
            }
            ids.put(one, id);
            doors.put(id, one);
            all.put(id, way);
        }
        bridges.forEach((one, read) -> {
            if (ids.containsKey(one)) {
                read.bridges().forEach(bridge -> join(one, bridge, bridge.state(read.now()), ids, all, outside, wanted));
            }
        });
        return List.copyOf(all.values());
    }

    /** Says the bridge on the server at its other end, which has its place with what is known of it even when nobody ever signed in there. */
    private void join(Server one, Bridge bridge, Bridge.State state, Map<Server, String> ids, Map<String, Way> all, Outside outside,
                      String wanted) {
        String peer = bridge.peer();
        String host = bridge.endpointHost();
        if (peer.isBlank() && host.isBlank()) {
            return;
        }
        String mine = ids.get(one);
        Way other = ids.keySet().stream().filter(its -> its != one && (its.name().equalsIgnoreCase(peer) || its.via() == one
                && its.link() != null && its.link().host().equals(host))).findFirst().map(its -> all.get(ids.get(its)))
                .orElseGet(() -> all.values().stream().filter(its -> !its.id().equals(mine) && its.sort() != Way.Sort.BETWEEN
                        && (its.title().equalsIgnoreCase(peer) || its.target().host().equals(host))).findFirst().orElse(null));
        SshTarget from = target(one);
        if (other == null) {
            if (host.isBlank() || !wanted.isEmpty() && !(peer + " " + host).toLowerCase(java.util.Locale.ROOT).contains(wanted)) {
                return;
            }
            SshTarget target = new SshTarget("user", host, SshTarget.DEFAULT_PORT);
            outside.look(target);
            other = new Way(BRIDGED + bridge.iface() + "@" + from, Way.Sort.BRIDGED, peer.isBlank() ? host : peer, target, false, "", false,
                    false, Hops.text(List.of(from)), 0, outside.roadTo(target), false, null, null);
            across.put(other.id(), one);
        }
        boolean under = other.jump().equals(Hops.text(List.of(from)));
        String how = switch (state) {
            case LIVE -> t("live");
            case SILENT -> t("silent");
            case DOWN -> Words.context("state", "down");
        };
        all.put(other.id(), other.tied((under ? t("bridge") : t("bridge with {0}", one.name())) + " · " + how, switch (state) {
            case LIVE -> MapSigns.GREEN;
            case SILENT -> MapSigns.AMBER;
            case DOWN -> FineSigns.FAULT;
        }));
    }

    private static Way.Stand stand(Server server) {
        return switch (server.state()) {
            case OPEN -> Way.Stand.OPEN;
            case OPENING -> Way.Stand.OPENING;
            case FAILED -> Way.Stand.FAILED;
            case KNOWN -> Way.Stand.CLOSED;
        };
    }

    /** What a link may do there, in the colours of the servers screen. */
    private static Color colour(Access access) {
        return access == null ? MapSigns.MUTED : switch (access) {
            case READ -> MapSigns.DIM;
            case WRITE -> MapSigns.AMBER;
            case ROOT -> MapSigns.ALERT;
        };
    }

    // The bridges

    /** Only root reads them: where it is off nothing is known of them, and nothing is said. */
    void readBridges() {
        Map<Server, RemoteRunner> readers = new LinkedHashMap<>();
        for (Server one : Servers.open()) {
            if (!one.computer() && one.commands() != null && rooted(one)) {
                readers.put(one, new RemoteRunner(one.connection(), one.commands(), one.root(), CommandService.Origin.LINKS));
            }
        }
        if (readers.isEmpty()) {
            return;
        }
        Thread thread = new Thread(() -> {
            Map<Server, BridgeRead> found = new LinkedHashMap<>();
            readers.forEach((one, runner) -> {
                try {
                    found.put(one, new BridgeService(runner).look());
                } catch (RuntimeException unread) {
                    // Not known: the map says nothing of its bridges.
                }
            });
            Platform.runLater(() -> {
                bridges = found;
                told();
            });
        }, "kubo-bridges");
        thread.setDaemon(true);
        thread.start();
    }

    /** How many bridges start from it, or -1 while that is not known. */
    int bridges(Server server) {
        BridgeRead read = bridges.get(server);
        return read == null || !read.bridgesKnown() ? -1 : read.bridges().size();
    }

    static boolean rooted(Server server) {
        return server.root() != null && server.root().isElevated();
    }

    void bridgesForPreview(Map<Server, BridgeRead> read) {
        bridges = new LinkedHashMap<>(read);
        told();
    }

    /** The server the page was opened from; for a page opened from this computer, the first one there is to link, or null. */
    static Server from() {
        Server shown = Servers.shown();
        List<Server> others = new ArrayList<>(Servers.others());
        return shown != null && !shown.computer() ? shown : others.stream().filter(one -> one.state() == Server.State.OPEN).findFirst().orElse(null);
    }
}
