package com.kubo.model.packages;

import com.kubo.model.services.Door;
import com.kubo.model.tools.PackageManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * All that one reading says of the packages of a server.
 *
 * @param manager    what installs its programs: only apt is read any further
 * @param support    null when the system does not say how long it is followed
 * @param former     the versions of a package its sources still have, besides the one that is there and the newest
 * @param own        the services of each package
 * @param containers how many run now, and {@code kept} whether they go on while Docker starts again
 * @param doors      the ports each service answers on
 * @param asked      what asked for the server to restart, null when nothing did
 * @param asides     the new settings that were put beside those of the server, for somebody to choose
 * @param busy       who is using apt or dpkg now
 * @param index      when what the sources offer was last read, null when that is not known
 * @param history    what apt did, the latest first
 */
public record PackagesReport(PackageManager manager, Machine machine, Support support, Room room, List<Pack> packs, Plan plan,
                             Map<String, List<String>> former, Map<String, List<Own>> own, int containers, boolean kept,
                             Map<String, List<Door>> doors, List<String> asked, List<Aside> asides, List<Busy> busy, Instant index, Habits habits,
                             List<AptSource> sources, List<Past> history) {

    public static final PackagesReport EMPTY = none(PackageManager.NONE);

    /** @param path the new one; the one that is used has the same name without its ending */
    public record Aside(String path, Instant at) {

        /** The file the server goes on with. */
        public String used() {
            return path.substring(0, path.lastIndexOf('.'));
        }
    }

    public record Busy(String user, String command) {
    }

    public PackagesReport {
        packs = List.copyOf(packs);
        former = Map.copyOf(former);
        own = Map.copyOf(own);
        doors = Map.copyOf(doors);
        asked = asked == null ? null : List.copyOf(asked);
        asides = List.copyOf(asides);
        busy = List.copyOf(busy);
        sources = List.copyOf(sources);
        history = List.copyOf(history);
    }

    /** A server whose programs are not installed with apt. */
    public static PackagesReport none(PackageManager manager) {
        return new PackagesReport(manager, Machine.UNKNOWN, null, Room.UNKNOWN, List.of(), Plan.NOTHING, Map.of(), Map.of(), 0,
                false, Map.of(), null, List.of(), List.of(), null, Habits.NONE, List.of(), List.of());
    }

    public boolean apt() {
        return manager == PackageManager.APT;
    }
}
