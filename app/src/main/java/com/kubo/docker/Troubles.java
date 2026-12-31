package com.kubo.docker;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Trouble.Kind;
import com.kubo.model.docker.Yard;
import com.kubo.model.server.ListeningPort.Exposure;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds what somebody should look at among the containers, the worst first. Nothing is told of what was not read. */
public final class Troubles {

    private static final long MB = 1_000_000;
    /** A log with nothing to stop it is told from this size on. */
    private static final long BIG_LOG = 500 * MB;
    /** One that ended with an error longer ago than this has been left there on purpose. */
    private static final Duration RECENT = Duration.ofDays(3);
    /** How long a container may take to be ready. */
    private static final Duration PATIENCE = Duration.ofMinutes(5);
    /** One started this long ago is there to stay. */
    private static final Duration SETTLED = Duration.ofHours(1);

    private Troubles() {
    }

    /** @param words the last thing each of those that ended said, by its name */
    public static List<Trouble> of(Yard yard, Map<String, String> words) {
        List<Trouble> found = new ArrayList<>();
        Around server = yard.around();
        if (server.size() > 0 && (server.free() * 20 < server.size() || server.free() < 1000 * MB)) {
            found.add(new Trouble(Kind.FULL, null, server.free(), server.folder()));
        }
        Set<String> killed = new HashSet<>();
        for (Around.Event event : server.events()) {
            if (event.what() == Around.What.OUT_OF_MEMORY) {
                killed.add(event.name());
            }
        }
        for (Box box : yard.boxes()) {
            one(yard, box, killed.contains(box.name()), words.getOrDefault(box.name(), ""), found);
        }
        List<Trouble> around = around(yard);
        if (around.size() == 1) {
            found.add(around.get(0));
        } else if (!around.isEmpty()) {
            found.add(new Trouble(Kind.AROUND, null, around.size(), ""));
        }
        // Of two of the same kind, the one with the bigger figure; then what is known of one container stays together.
        found.sort(Comparator.comparing(Trouble::kind).thenComparing(Comparator.comparingLong(Trouble::figure).reversed())
                .thenComparing(trouble -> trouble.box() == null ? "" : trouble.box().name()));
        return List.copyOf(found);
    }

    /** It does nothing but start again. */
    private static boolean loops(Box box, Instant at) {
        ContainerState state = box.container().state();
        return state == ContainerState.RESTARTING || state == ContainerState.RUNNING && box.facts().life().restarts() >= 3
                && up(box, at).compareTo(Duration.ofMinutes(2)) < 0;
    }

    private static Duration up(Box box, Instant at) {
        Instant started = box.facts().life().started();
        return started == null ? Duration.ZERO : Duration.between(started, at);
    }

    /** It is started, and does not hold or does not answer its own checks. */
    public static boolean failing(Box box, Instant at) {
        return loops(box, at) || box.runs() && box.broken();
    }

    private static void one(Yard yard, Box box, boolean killed, String word, List<Trouble> found) {
        var life = box.facts().life();
        Duration up = up(box, yard.at());
        ContainerState state = box.container().state();
        if (loops(box, yard.at())) {
            found.add(new Trouble(Kind.AGAIN, box, life.restarts(), word.isEmpty() ? life.error() : word));
        } else if (state == ContainerState.PAUSED) {
            found.add(new Trouble(Kind.PAUSED, box, 0, ""));
        } else if (life.outOfMemory() || killed) {
            found.add(new Trouble(Kind.KILLED, box, box.facts().rights().memory(), word));
        } else if (box.broken() && !box.runs() && !box.facts().place().job() && recent(life.finished(), yard.at())) {
            found.add(new Trouble(Kind.ENDED, box, life.exitCode(), !life.error().isEmpty() ? life.error() : word));
        }
        if (box.container().health() == Health.UNHEALTHY) {
            found.add(new Trouble(Kind.UNWELL, box, life.failing(), life.healthSaid()));
        } else if (box.container().health() == Health.STARTING && life.started() != null && up.compareTo(PATIENCE) > 0) {
            found.add(new Trouble(Kind.SLOW, box, up.toMinutes(), life.healthSaid()));
        }
        PortMapping open = exposed(yard, box);
        if (open != null) {
            found.add(new Trouble(Kind.OPEN, box, open.hostPort(), ""));
        }
        Long log = yard.around().logs().get(box.id());
        if (log != null && box.facts().log().endless() && (log >= BIG_LOG || log >= 200 * MB && log * 50 >= yard.around().size())) {
            found.add(new Trouble(Kind.LOG, box, log, ""));
        }
        if (!box.runs()) {
            return;
        }
        long limit = box.facts().rights().memory();
        if (limit > 0 && box.memory() * 10 >= limit * 9) {
            found.add(new Trouble(Kind.TIGHT, box, limit, ""));
        }
        if (life.started() != null && !life.comesBack() && !life.policy().isEmpty() && up.compareTo(SETTLED) > 0
                && !box.facts().place().job()) {
            found.add(new Trouble(Kind.STAYS_OFF, box, 0, ""));
        }
        long kept = nameless(yard, box);
        if (kept > 0) {
            found.add(new Trouble(Kind.NAMELESS, box, kept, ""));
        }
    }

    /**
     * The ports that anybody reaches although the firewall does not let them in, for Docker opens its own way. Those already told
     * as worse than that are not there.
     */
    public static List<Trouble> around(Yard yard) {
        List<Trouble> found = new ArrayList<>();
        for (Box box : yard.boxes()) {
            if (box.runs() && exposed(yard, box) == null) {
                box.doors().stream().filter(yard::aroundTheWall).mapToInt(PortMapping::hostPort).distinct()
                        .forEach(port -> found.add(new Trouble(Kind.AROUND, box, port, "")));
            }
        }
        return found;
    }

    private static boolean recent(Instant ended, Instant now) {
        return ended == null || Duration.between(ended, now).compareTo(RECENT) < 0;
    }

    /**
     * The port by which anybody reaches a database, or something that commands Docker; null when there is none. A server at home
     * that has no address of the internet is open to its own network only: that is what it is there for, unless its firewall says no.
     */
    public static PortMapping exposed(Yard yard, Box box) {
        if (!box.runs() || !box.database() && !box.facts().commandsDocker() && !box.facts().rights().privileged()) {
            return null;
        }
        if (!yard.around().addresses().isEmpty() && !yard.around().onInternet() && !box.database()
                && box.doors().stream().noneMatch(yard::aroundTheWall)) {
            return null;
        }
        return box.doors().stream().filter(port -> port.exposure() == Exposure.PUBLIC).findFirst().orElse(null);
    }

    /** What it keeps in volumes nobody named, in bytes; 0 when there is none worth it or when they were not measured. */
    public static long nameless(Yard yard, Box box) {
        return box.facts().mounts().stream().filter(Mount::isNameless).mapToLong(mount -> Math.max(0, yard.size(mount.volume())))
                .filter(size -> size >= MB || box.database() && size > 0).sum();
    }
}
