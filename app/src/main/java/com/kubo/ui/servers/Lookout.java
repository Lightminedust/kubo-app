package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.Road;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.SessionStore;
import com.kubo.connection.Wake;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;
import com.kubo.monitor.Waiting;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.connection.Reaching;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Keeps an eye on every server at once while the servers screen is in sight: the ones open in the session, and the
 * saved ones looked at through a connection of their own. Each is read by itself, so a slow one holds back no other,
 * and never twice at a time. The connections it made are lent to their servers: opening one takes the connection over;
 * the others close once the screen is left.
 */
final class Lookout {

    /** A screen that shows what is read. */
    interface Watcher {
        /** Something moved: a server read, reached or lost. */
        void changed();

        /** True while what is read is on screen. */
        boolean inSight();
    }

    static final int HISTORY = 24;
    private static final long UPDATES_EVERY = java.time.Duration.ofHours(1).toNanos();
    private static final long SERVING_EVERY = java.time.Duration.ofMinutes(1).toNanos();
    private static final java.time.Duration PATIENCE = java.time.Duration.ofSeconds(6);
    /** How many answers the time a server takes is the middle of: one late answer alone changes nothing. */
    private static final int ANSWERS = 5;
    private static final Duration EVERY = Duration.seconds(10);
    private static Lookout current;

    private final SessionStore store;
    private final List<Watcher> watchers = new ArrayList<>();
    private final Map<Server, Vitals> vitals = new IdentityHashMap<>();
    private final Map<Server, Waiting> waiting = new IdentityHashMap<>();
    /** When the updates of each were last asked for: it costs a small machine seconds. */
    private final Map<Server, Long> asked = new IdentityHashMap<>();
    private final Map<Server, Deque<Double>> history = new IdentityHashMap<>();
    private final Map<Server, Serving> serving = new IdentityHashMap<>();
    private final Map<Server, Served> served = new IdentityHashMap<>();
    /** How long its last answers took to come back, in milliseconds. */
    private final Map<Server, Deque<Double>> answers = new IdentityHashMap<>();
    /** The way to each host this computer reaches by itself. */
    private final Map<String, Road> roads = new HashMap<>();
    private final Set<String> lookedUp = new HashSet<>();
    /** What this computer's networks were when the roads were looked up. */
    private String seats = "";
    private boolean seating;
    private final Map<Server, String> silent = new IdentityHashMap<>();
    private final Map<Server, Reaching.Failure> failures = new IdentityHashMap<>();
    private final Map<Server, CommandService> journals = new IdentityHashMap<>();
    private final Set<Server> reading = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Server, com.kubo.command.Pace> paces = new IdentityHashMap<>();
    private final Set<Server> reaching = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Server> waking = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private final ExecutorService readers = Executors.newFixedThreadPool(8, runnable -> {
        Thread thread = new Thread(runnable, "kubo-vitals");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline clock = new Timeline(new KeyFrame(EVERY, event -> read()));
    private final PauseTransition leaving = new PauseTransition(Duration.seconds(4));
    private final Set<Server> pretended = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Server, Road> shownRoads = new IdentityHashMap<>();
    private boolean over;

    /** When what answers on a server was last asked for, and whether as root. */
    private record Served(long at, boolean root) {
    }

    private Lookout(SessionStore store) {
        this.store = store;
        clock.setCycleCount(Animation.INDEFINITE);
        leaving.setOnFinished(event -> close());
    }

    /** The session's lookout, made for the first screen that asks; every servers screen shares it. */
    static Lookout join(SessionStore store, Watcher watcher) {
        if (current == null || current.over) {
            current = new Lookout(store);
        }
        current.leaving.stop();
        current.watchers.add(watcher);
        current.clock.play();
        current.askRoads();
        return current;
    }

    /** The screen closes. Another may take its place at once: the connections wait a moment for it. */
    void leave(Watcher watcher) {
        watchers.remove(watcher);
        if (watchers.isEmpty()) {
            clock.stop();
            leaving.playFromStart();
        }
    }

    private void close() {
        if (!watchers.isEmpty() || over) {
            return;
        }
        over = true;
        for (Server one : List.copyOf(Servers.saved())) {
            drop(one);
        }
        readers.shutdownNow();
        if (current == this) {
            current = null;
        }
    }

    // What is known

    Vitals vitals(Server one) {
        return vitals.get(one);
    }

    /** The updates it has waiting, unknown while they are not read. */
    Waiting waiting(Server one) {
        return waiting.getOrDefault(one, Waiting.UNKNOWN);
    }

    /** What answers on it, or null while it is not read. */
    Serving serving(Server one) {
        return serving.get(one);
    }

    /** How long it takes to answer, in milliseconds, or -1 when nobody measured it. */
    double answers(Server one) {
        Deque<Double> all = answers.get(one);
        return all == null || all.isEmpty() ? -1 : all.stream().sorted().skip(all.size() / 2).findFirst().orElse(-1.0);
    }

    /** The network this computer reaches it through, or null: nobody looked yet, or another server leads to it. */
    Road road(Server one) {
        if (shownRoads.containsKey(one)) {
            return shownRoads.get(one);
        }
        String host = way(one);
        Road said = host.isEmpty() ? null : Road.pretended(host);
        return said != null ? said : roads.get(host);
    }

    /** The host this computer itself connects to in order to reach a server: the first it jumps through, if any. */
    private static String way(Server one) {
        if (one.via() != null) {
            return "";
        }
        if (one.saved() != null) {
            List<SshTarget> hops = one.saved().hops();
            return hops.isEmpty() ? one.saved().host() : hops.get(0).host();
        }
        ServerConnection open = one.connection();
        while (open != null && open.via().isPresent()) {
            open = open.via().get();
        }
        return open == null ? "" : open.target().host();
    }

    /** How busy its processor was at each reading, the oldest first. */
    double[] history(Server one) {
        Deque<Double> all = history.get(one);
        return all == null ? new double[0] : all.stream().mapToDouble(Double::doubleValue).toArray();
    }

    /** Why the last reading did not come back, or null. */
    String silent(Server one) {
        return silent.get(one);
    }

    Reaching.Failure failure(Server one) {
        return failures.get(one);
    }

    boolean reaching(Server one) {
        return reaching.contains(one);
    }

    /** True for a saved server looked at from here and not open in the session. */
    boolean watched(Server one) {
        return pretended.contains(one) && !failures.containsKey(one)
                || !one.open() && one.lent() != null && one.lent().isConnected();
    }

    /** The commands sent to a server looked at. */
    CommandService journal(Server one) {
        return one.open() && one.commands() != null ? one.commands()
                : journals.computeIfAbsent(one, key -> new CommandService());
    }

    /** The connection a server answers on: the session's, the one lent to it, or null. */
    static ServerConnection wire(Server one) {
        if (one.open()) {
            return one.connection();
        }
        return one.lent() != null && one.lent().isConnected() ? one.lent() : null;
    }

    // Acting

    /**
     * Reaches a saved server to look at it, without opening its screens.
     *
     * @param place where to ask for what it needs, or null to only try
     */
    void look(Server one, Reaching.Place place) {
        if (over || one.open() || one.saved() == null || watched(one) || !reaching.add(one)) {
            return;
        }
        failures.remove(one);
        silent.remove(one);
        changed();
        Reaching.open(one.saved(), store, place, open -> {
            reaching.remove(one);
            if (over || one.open() || one.state() == Server.State.OPENING || !Servers.saved().contains(one)) {
                closeAside(open);
                changed();
                return;
            }
            one.lend(open);
            read(one);
            changed();
        }, failure -> {
            reaching.remove(one);
            if (failure.why() != Reaching.Why.GIVEN_UP) {
                failures.put(one, failure);
            }
            changed();
        });
    }

    /** True while a server was called and has not answered yet. */
    boolean waking(Server one) {
        return waking.contains(one);
    }

    /** What is saved of it now: its card may have been learnt since the session began. */
    private com.kubo.connection.SavedSession saved(Server one) {
        return one.saved() == null || one.via() != null || !store.ready() ? null : store.list().stream()
                .filter(saved -> saved.id().equals(one.saved().id())).findFirst().orElse(one.saved());
    }

    boolean wakes(Server one) {
        return pretended.contains(one) && failures.containsKey(one) || Wake.possible(saved(one));
    }

    /** Wakes a server that sleeps on this network, and looks at it once it answers. */
    void wake(Server one, Reaching.Place place) {
        com.kubo.connection.SavedSession saved = saved(one);
        if (over || saved == null || !waking.add(one)) {
            return;
        }
        failures.remove(one);
        changed();
        Wake.up(saved, () -> !over && waking.contains(one), () -> Platform.runLater(() -> {
            waking.remove(one);
            look(one, place);
            changed();
        }), silence -> Platform.runLater(() -> {
            waking.remove(one);
            failures.put(one, new Reaching.Failure(Reaching.Why.CALLED, silence == Wake.Silence.CALLED
                    ? t("called, no answer") : t("the call could not leave this computer")));
            changed();
        }));
    }

    /** Reaches every saved server that opens without a question; the others say what they ask for. */
    void lookAtAll() {
        for (Server one : List.copyOf(Servers.saved())) {
            look(one, null);
        }
    }

    /** Stops looking at a saved server: its connection closes. */
    void drop(Server one) {
        ServerConnection lent = one.lent();
        one.lend(null);
        forget(one);
        if (lent != null) {
            closeAside(lent);
        }
        changed();
    }

    private void forget(Server one) {
        vitals.remove(one);
        waiting.remove(one);
        asked.remove(one);
        history.remove(one);
        serving.remove(one);
        served.remove(one);
        answers.remove(one);
        silent.remove(one);
        failures.remove(one);
        journals.remove(one);
    }

    /** Reads every server there is a connection to, if a screen shows it. */
    void read() {
        if (watchers.stream().noneMatch(Watcher::inSight)) {
            return;
        }
        List<Server> all = new ArrayList<>(Servers.others());
        all.addAll(Servers.saved());
        Set<Server> kept = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        kept.addAll(all);
        for (Server gone : new HashSet<>(vitals.keySet())) {
            if (!kept.contains(gone)) {
                forget(gone);
            }
        }
        paces.keySet().retainAll(kept);
        all.stream().filter(one -> !paces.containsKey(one) || paces.get(one).rested()).forEach(this::read);
        askRoads();
    }

    /**
     * Looks aside for the network each server is reached through: its name can take seconds to lead somewhere. Asked
     * again when this computer moves to another network, and for a name that led nowhere.
     */
    private void askRoads() {
        if (over || seating) {
            return;
        }
        seating = true;
        readers.execute(() -> {
            String now = Road.seats();
            Platform.runLater(() -> {
                seating = false;
                if (over) {
                    return;
                }
                if (!now.equals(seats)) {
                    seats = now;
                    lookedUp.clear();
                }
                List<Server> all = new ArrayList<>(Servers.others());
                all.addAll(Servers.saved());
                for (Server one : all) {
                    String host = way(one);
                    if (!host.isEmpty() && lookedUp.add(host)) {
                        askRoad(host, now);
                    }
                }
            });
        });
    }

    private void askRoad(String host, String from) {
        readers.execute(() -> {
            Road found = Road.to(host);
            Platform.runLater(() -> {
                if (over || !from.equals(seats)) {
                    return;
                }
                if (found.kind() == Road.Kind.UNKNOWN) {
                    lookedUp.remove(host);
                }
                if (!found.equals(roads.put(host, found))) {
                    changed();
                }
            });
        });
    }

    private void read(Server one) {
        ServerConnection wire = wire(one);
        if (wire == null) {
            boolean lost = one.lent() != null && !one.open() && vitals.containsKey(one);
            if (!one.open()) {
                vitals.remove(one);
                history.remove(one);
                serving.remove(one);
                served.remove(one);
                answers.remove(one);
            }
            if (lost) {
                one.lend(null);
                failures.put(one, new Reaching.Failure(Reaching.Why.NO_ANSWER, t("connection lost")));
                changed();
            }
            return;
        }
        if (over || !reading.add(one)) {
            return;
        }
        com.kubo.command.Pace pace = paces.computeIfAbsent(one, key -> new com.kubo.command.Pace(since -> {
            ServerConnection now = wire(key);
            return now == null || now.brokeSince(since);
        }));
        pace.begins();
        RemoteRunner runner = new RemoteRunner(wire, journal(one), null, CommandService.Origin.MONITOR);
        boolean first = !answers.containsKey(one);
        readers.execute(() -> {
            Vitals found = null;
            String why = null;
            // The very first answer waits until the server has set the session up: it is not the time of the road.
            java.time.Duration trip = first && wire.roundTrip(PATIENCE) == null ? null : wire.roundTrip(PATIENCE);
            try {
                CommandEntry entry = com.kubo.command.OnlyReading.of(() -> runner.unrecorded(Vitals.MARK, Vitals.SCRIPT,
                        false, java.time.Duration.ofSeconds(12)));
                found = Vitals.parse(entry.output());
            } catch (RuntimeException failed) {
                why = t("the server did not answer");
            }
            Vitals read = found;
            String trouble = why;
            if (read != null && one.via() == null && one.saved() != null && !read.hostname().isEmpty()) {
                try {
                    store.called(one.saved().host(), one.saved().port(), read.hostname());
                } catch (IOException notKept) {
                    // Its name is known for this session only.
                }
            }
            Platform.runLater(() -> {
                reading.remove(one);
                pace.ends();
                if (over || wire(one) != wire) {
                    return;
                }
                if (trip != null) {
                    Deque<Double> all = answers.computeIfAbsent(one, key -> new ArrayDeque<>());
                    all.addLast(trip.toNanos() / 1e6);
                    while (all.size() > ANSWERS) {
                        all.removeFirst();
                    }
                }
                if (read == null) {
                    silent.put(one, trouble);
                } else {
                    silent.remove(one);
                    vitals.put(one, read);
                    one.named(read.hostname());
                    askServing(one, wire);
                    askUpdates(one, wire, runner);
                    if (read.cpu() >= 0) {
                        Deque<Double> all = history.computeIfAbsent(one, key -> new ArrayDeque<>());
                        all.addLast(read.cpu());
                        while (all.size() > HISTORY) {
                            all.removeFirst();
                        }
                    }
                }
                changed();
            });
        });
    }

    /** Every minute, after the figures, and as soon as root comes on: what answers there, with the names root sees. */
    private void askServing(Server one, ServerConnection wire) {
        RootSession root = one.open() ? one.root() : null;
        boolean asRoot = root != null && root.isElevated();
        Served last = served.get(one);
        if (last != null && System.nanoTime() - last.at() < SERVING_EVERY && (last.root() || !asRoot)) {
            return;
        }
        served.put(one, new Served(System.nanoTime(), asRoot));
        RemoteRunner runner = new RemoteRunner(wire, journal(one), root, CommandService.Origin.MONITOR);
        readers.execute(() -> {
            Serving found;
            try {
                found = Serving.parse(com.kubo.command.OnlyReading.of(() -> runner.unrecorded(Serving.MARK, Serving.SCRIPT,
                        asRoot, java.time.Duration.ofSeconds(20))).output());
            } catch (RuntimeException notSaid) {
                return;
            }
            Platform.runLater(() -> {
                if (!over && wire(one) == wire) {
                    serving.put(one, found);
                    changed();
                }
            });
        });
    }

    /** Once in a while, after the figures: what its package manager has waiting. */
    private void askUpdates(Server one, ServerConnection wire, RemoteRunner runner) {
        Long last = asked.get(one);
        if (last != null && System.nanoTime() - last < UPDATES_EVERY) {
            return;
        }
        asked.put(one, System.nanoTime());
        readers.execute(() -> {
            Waiting found;
            try {
                found = Waiting.parse(com.kubo.command.OnlyReading.of(() -> runner.unrecorded(Waiting.MARK, Waiting.SCRIPT,
                        false, java.time.Duration.ofSeconds(60))).output());
            } catch (RuntimeException notSaid) {
                return;
            }
            Platform.runLater(() -> {
                if (!over && wire(one) == wire) {
                    waiting.put(one, found);
                    changed();
                }
            });
        });
    }

    private void changed() {
        List.copyOf(watchers).forEach(Watcher::changed);
    }

    private static void closeAside(ServerConnection open) {
        Thread closing = new Thread(open::close, "kubo-disconnect");
        closing.setDaemon(true);
        closing.start();
    }

    // Previews

    /** Only for the previews: a server as if read, a saved one as if looked at. */
    void showForPreview(Server one, Vitals read, double[] busy) {
        if (Servers.saved().contains(one)) {
            pretended.add(one);
        }
        vitals.put(one, read);
        Deque<Double> all = new ArrayDeque<>();
        for (double value : busy) {
            all.addLast(value);
        }
        history.put(one, all);
    }

    /** Only for the previews: what answers on it, and how long it takes to answer. */
    void showForPreview(Server one, Serving found, double milliseconds) {
        serving.put(one, found);
        answers.put(one, new ArrayDeque<>(List.of(milliseconds)));
    }

    /** Only for the previews: the network a server without an address is said to be reached through. */
    void showForPreview(Server one, Road road) {
        shownRoads.put(one, road);
    }

    /** Only for the previews: the updates it has waiting. */
    void showForPreview(Server one, Waiting found) {
        waiting.put(one, found);
    }

    /** Only for the previews: a server that could not be reached. */
    void failForPreview(Server one, Reaching.Failure failure) {
        failures.put(one, failure);
    }

    /** Only for the previews: a server at home that sleeps. */
    void sleepForPreview(Server one, boolean called) {
        failures.put(one, called ? new Reaching.Failure(Reaching.Why.CALLED, t("called, no answer"))
                : new Reaching.Failure(Reaching.Why.NO_ANSWER, t("no answer")));
        pretended.add(one);
    }
}
