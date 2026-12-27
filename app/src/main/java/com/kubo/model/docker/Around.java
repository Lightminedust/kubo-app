package com.kubo.model.docker;

import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * What stands around the containers and changes slowly: the firewall, the disk, how big their logs are, and what Docker still
 * remembers of the last hours.
 *
 * @param root      whether it was read as root; what is not known without it stays unknown
 * @param wall      the firewall, {@link Firewall.State#UNREADABLE} when only root can read its rules
 * @param guarded   Docker was given rules of its own for what comes in: the ports it publishes do not simply go around the wall
 * @param logs      how big the log of each is, by its id; without those that could not be measured
 * @param folder    where Docker keeps everything
 * @param size      how big the disk under it is, 0 when it was not read
 * @param addresses those of the server
 * @param booted    when the server started, null when it did not say
 * @param events    the oldest first
 */
public record Around(boolean root, Firewall wall, boolean guarded, Map<String, Long> logs, String folder, long size, long free,
                     List<String> addresses, Instant booted, List<Event> events) {

    /** What happens to a container: it was made, it ended, it was killed for want of memory, its check changed its mind. */
    public enum What { MADE, STARTED, ENDED, OUT_OF_MEMORY, WELL, UNWELL, GONE }

    /** @param code how it ended, for {@link What#ENDED} */
    public record Event(Instant at, What what, String name, String image, int code) {
    }

    public static final Around NONE = new Around(false, Firewall.unchecked(), false, Map.of(), "", 0, 0, List.of(), null, List.of());

    public Around {
        logs = Map.copyOf(logs);
        addresses = List.copyOf(addresses);
        events = List.copyOf(events);
    }

    /** Whether the firewall is on and its rules were read. */
    public boolean walled() {
        return wall.state() == Firewall.State.ACTIVE;
    }

    /** Whether there is no firewall at work, as far as it was read. */
    public boolean open() {
        return wall.state() == Firewall.State.INACTIVE || wall.state() == Firewall.State.ABSENT;
    }

    /** Whether the firewall lets anybody in on this port. */
    public boolean lets(int port) {
        return wall.rules().stream().anyMatch(rule -> rule.opensToTheWorld(port)) || wall.defaults().letsEverythingIn()
                && wall.rules().stream().noneMatch(rule -> !rule.action().letsThrough() && !rule.ports().isEmpty() && rule.covers(port));
    }

    /** The ports the firewall lets anybody in on. */
    public List<Integer> let() {
        return wall.rules().stream().filter(rule -> rule.action().letsThrough() && !rule.v6()
                && rule.source().toLowerCase(java.util.Locale.ROOT).startsWith("anywhere")).map(FirewallRule::ports)
                .flatMap(List::stream).distinct().sorted().toList();
    }

    /** Whether the server has an address of the internet: a port open to everybody is then open to the whole world. */
    public boolean onInternet() {
        return addresses.stream().anyMatch(Around::isPublic);
    }

    private static boolean isPublic(String address) {
        if (address.contains(":")) {
            String low = address.toLowerCase(java.util.Locale.ROOT);
            return low.startsWith("2") || low.startsWith("3");
        }
        String[] part = address.split("\\.");
        if (part.length != 4) {
            return false;
        }
        try {
            int one = Integer.parseInt(part[0]);
            int two = Integer.parseInt(part[1]);
            return !(one == 10 || one == 127 || one == 172 && two >= 16 && two < 32 || one == 192 && two == 168
                    || one == 169 && two == 254 || one == 100 && two >= 64 && two < 128 || one == 0);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
