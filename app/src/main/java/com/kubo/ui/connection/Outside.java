package com.kubo.ui.connection;

import com.kubo.connection.Around;
import com.kubo.connection.Knock;
import com.kubo.connection.Road;
import com.kubo.connection.Visits;
import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.SshTarget;
import javafx.application.Platform;

import java.io.IOException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * What is learnt of the servers without signing in to any: the network that leads there, whether something answers at their port, how they
 * were left, the key they are trusted by. All of it is asked for away from the thread that draws, and told on it.
 */
class Outside {

    /** An answer stays good that long: coming back to the page does not knock at every door again. */
    private static final long FRESH = 5 * 60_000L;

    private record Told(Knock knock, long at) {
    }

    private static final Map<String, Told> TOLD = new ConcurrentHashMap<>();
    /** What answered on each network that was looked round, by its addresses. */
    private static final Map<String, Map<String, Around.Seen>> SEEN = new ConcurrentHashMap<>();

    private final Map<String, Road> roads = new HashMap<>();
    private final Map<String, Knock> knocks = new HashMap<>();
    private final Map<String, Visits.Visit> visits = new HashMap<>();
    private final Set<String> known = new HashSet<>();
    private final Set<String> asked = new HashSet<>();
    private final Set<String> looked = new HashSet<>();
    private final ExecutorService hands = Executors.newFixedThreadPool(8, runnable -> {
        Thread thread = new Thread(runnable, "kubo-outside");
        thread.setDaemon(true);
        return thread;
    });
    private Runnable onTold = () -> { };
    private boolean waits;
    private Road home;
    private int searched = -1;
    private volatile boolean closed;

    /** Told on the thread that draws each time something more is known. */
    final void setOnTold(Runnable onTold) {
        this.onTold = onTold;
    }

    /** The keys the agents of this computer hold, now. */
    final void agents(Consumer<com.kubo.keys.KeyAgents.Look> heard) {
        away(() -> {
            com.kubo.keys.KeyAgents.Look its = agents();
            back(() -> heard.accept(its));
        });
    }

    // How it is learnt; the previews say it themselves

    protected com.kubo.keys.KeyAgents.Look agents() {
        return com.kubo.keys.KeyAgents.look();
    }

    protected Road road(String host) {
        return Road.to(host);
    }

    protected Knock knock(String host, int port) {
        return Knock.at(host, port);
    }

    protected Visits.Visit visit(String place) {
        return Visits.standard().last(place);
    }

    protected List<KnownHosts.Kept> keys(String host, int port) throws IOException {
        return KnownHosts.standard().of(host, port);
    }

    protected Road house() {
        return Road.house();
    }

    protected void round(Road house, IntConsumer tried, Consumer<Around.Seen> seen) throws InterruptedException {
        Around.look(house.net(), house.own(), () -> !closed, tried, seen);
    }

    /** Away from the thread that draws; the answer is told on it. */
    protected void away(Runnable work) {
        if (!closed) {
            hands.execute(work);
        }
    }

    protected void back(Runnable said) {
        Platform.runLater(() -> {
            if (!closed) {
                said.run();
            }
        });
    }

    // What is known

    static String place(SshTarget target) {
        return target.host() + ":" + target.port();
    }

    final Road roadTo(SshTarget target) {
        return roads.get(target.host());
    }

    final Knock at(SshTarget target) {
        return knocks.get(place(target));
    }

    final boolean asking(SshTarget target) {
        return asked.contains(place(target));
    }

    final Visits.Visit left(SshTarget target) {
        return visits.get(place(target));
    }

    /** Finds the network that leads there and how it was left, once. */
    final void look(SshTarget target) {
        String host = target.host();
        if (looked.add(host)) {
            away(() -> {
                Road road = road(host);
                back(() -> {
                    roads.put(host, road);
                    told();
                });
            });
        }
        String place = place(target);
        if (known.add(place)) {
            away(() -> {
                Visits.Visit visit = visit(place);
                back(() -> {
                    if (visit != null) {
                        visits.put(place, visit);
                        told();
                    }
                });
            });
        }
    }

    /** Knocks at its port, unless that was done a moment ago. */
    final void ask(SshTarget target, boolean again) {
        String place = place(target);
        Told told = TOLD.get(place);
        if (!again && told != null && System.currentTimeMillis() - told.at() < FRESH) {
            knocks.put(place, told.knock());
            return;
        }
        if (!asked.add(place)) {
            return;
        }
        if (again) {
            knocks.remove(place);
        }
        away(() -> {
            Knock knock = knock(target.host(), target.port());
            back(() -> {
                asked.remove(place);
                hear(target, knock);
            });
        });
    }

    /** What an attempt to open it met there: as good as a knock. */
    final void hear(SshTarget target, Knock knock) {
        knocks.put(place(target), knock);
        TOLD.put(place(target), new Told(knock, System.currentTimeMillis()));
        told();
    }

    final void again() {
        roads.clear();
        looked.clear();
        known.clear();
    }

    /** The keys a server is known by, for Kubo or for ssh. */
    final void trusted(SshTarget target, Consumer<List<KnownHosts.Kept>> then) {
        away(() -> {
            List<KnownHosts.Kept> all;
            try {
                all = keys(target.host(), target.port());
            } catch (IOException | RuntimeException unreadable) {
                all = null;
            }
            List<KnownHosts.Kept> its = all;
            back(() -> then.accept(its));
        });
    }

    // The network of this computer

    /** Finds which network this computer is plugged in. */
    final void home() {
        away(() -> {
            Road its = house();
            back(() -> {
                home = its;
                told();
            });
        });
    }

    /** The network this computer is plugged in, or null while it is not known or when it is on none. */
    final Road plugged() {
        return home == null || home.kind() != Road.Kind.HOUSE ? null : home;
    }

    /** The servers that answered on it, in the order of their addresses; null when nobody looked. */
    final List<Around.Seen> seen() {
        Map<String, Around.Seen> all = home == null ? null : SEEN.get(home.net());
        return all == null ? null : all.values().stream().sorted(Comparator.comparing(Outside::order)).toList();
    }

    /** How far the search went, in hundredths, or -1 when none goes on. */
    final int searched() {
        return searched;
    }

    /** Looks for the servers of this computer's own network. */
    final void search() {
        Road its = plugged();
        if (its == null || searched >= 0) {
            return;
        }
        searched = 0;
        Map<String, Around.Seen> all = new ConcurrentHashMap<>();
        SEEN.put(its.net(), all);
        told();
        away(() -> {
            try {
                round(its, tried -> back(() -> {
                    if (tried > searched && searched >= 0) {
                        searched = tried;
                        told();
                    }
                }), one -> {
                    all.put(one.host(), one);
                    back(this::told);
                });
            } catch (InterruptedException closing) {
                Thread.currentThread().interrupt();
            }
            back(() -> {
                searched = -1;
                told();
            });
        });
    }

    private static String order(Around.Seen one) {
        StringBuilder its = new StringBuilder();
        for (String part : one.host().split("\\.")) {
            its.append("%3s".formatted(part));
        }
        return its.toString();
    }

    /** Many answers come at once: the page is drawn once for them. */
    private void told() {
        if (!waits) {
            waits = true;
            back(() -> {
                waits = false;
                onTold.run();
            });
        }
    }

    final void close() {
        closed = true;
        hands.shutdownNow();
    }
}
