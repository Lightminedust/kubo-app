package com.kubo.model.network;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One rule of the firewall: a numbered line of {@code ufw status numbered}, or one thing a zone of firewalld says.
 *
 * @param index  the number UFW gave it, which is what a deletion refers to; for firewalld, which is read first
 * @param to     the destination it covers, e.g. "22/tcp", "80,443/tcp", "Anywhere"
 * @param from   where it applies from, e.g. "Anywhere", "192.168.1.0/24"
 * @param v6     true for the IPv6 half of a rule
 * @param ports  the ports the rule names, empty when it names none (such as an "Anywhere" rule)
 * @param place  by where one has to come for it, and where the firewall keeps it
 */
public record FirewallRule(int index, String to, Action action, String from, boolean v6, List<Integer> ports, Place place) {

    /** What UFW does with matching traffic. */
    public enum Action {
        ALLOW, DENY, REJECT, LIMIT, OTHER;

        public static Action parse(String text) {
            String upper = text == null ? "" : text.strip().toUpperCase(Locale.ROOT);
            if (upper.startsWith("ALLOW")) {
                return ALLOW;
            }
            if (upper.startsWith("DENY")) {
                return DENY;
            }
            if (upper.startsWith("REJECT")) {
                return REJECT;
            }
            if (upper.startsWith("LIMIT")) {
                return LIMIT;
            }
            return OTHER;
        }

        /** True when traffic is let through rather than stopped. */
        public boolean letsThrough() {
            return this == ALLOW || this == LIMIT;
        }
    }

    /** Which way what it is about goes: in, out, or from one network to another. */
    public enum Way { IN, OUT, THROUGH }

    /**
     * By where one has to come for a rule to be about them.
     *
     * @param links    the interfaces it is about, empty for all of them
     * @param outside  whether the one everybody comes by is among them
     * @param zone     the zone of firewalld it is in, empty for UFW
     * @param element  how firewalld names it, as {@code port=8080/tcp}, empty when it is not something one takes out
     * @param protocol the one it is about, "tcp" or "udp", empty when it is about both or does not say
     * @param both     whether it is for IPv4 and for IPv6 at once
     */
    public record Place(Way way, List<String> links, boolean outside, String zone, String element, String protocol, boolean both) {

        private static final Pattern ON = Pattern.compile("(?:^| )on (\\S+)");
        /** The interfaces of a server that lead to its own networks, its containers and its tunnels. */
        private static final Pattern INNER = Pattern.compile("(?:lo|docker.*|br-.*|veth.*|virbr.*|lxc.*|lxdbr.*|incusbr.*|podman.*"
                + "|cni.*|flannel.*|cali.*|wg.*|tun.*|tap.*|tailscale.*|zt.*|nebula.*)");

        public Place {
            links = List.copyOf(links);
        }

        /**
         * What a line of UFW says of it: "5432/tcp on wg0".
         *
         * @param out the interfaces everybody comes by, empty when the server did not say: their names tell then
         */
        public static Place of(Way way, String to, Set<String> out) {
            Matcher on = ON.matcher(to);
            String link = on.find() ? on.group(1) : "";
            boolean outside = link.isEmpty() || (out.isEmpty() ? !INNER.matcher(link).matches() : out.contains(link));
            String low = to.toLowerCase(Locale.ROOT);
            return new Place(way, link.isEmpty() ? List.of() : List.of(link), outside, "", "",
                    low.contains("/tcp") ? "tcp" : low.contains("/udp") ? "udp" : "", false);
        }
    }

    /** A range as it is written: 6000:6007 by UFW, 6000-6007 by firewalld. */
    private static final Pattern RANGE = Pattern.compile("(?<![\\d.:])(\\d{1,5})[:-](\\d{1,5})(?![\\d.:])");

    public FirewallRule {
        to = to == null ? "" : to;
        from = from == null ? "" : from;
        action = action == null ? Action.OTHER : action;
        ports = List.copyOf(ports == null ? List.of() : ports);
        place = place == null ? Place.of(Way.IN, to, Set.of()) : place;
    }

    public FirewallRule(int index, String to, Action action, String from, boolean v6, List<Integer> ports) {
        this(index, to, action, from, v6, ports, null);
    }

    /** Whether it is about who comes in: what goes out, or through, is not asked for a port of the server. */
    public boolean comesIn() {
        return place.way() == Way.IN;
    }

    /** Whether it names this port, by itself or in a range. */
    public boolean names(int port) {
        if (ports.contains(port)) {
            return true;
        }
        Matcher range = RANGE.matcher(destination());
        while (range.find()) {
            if (Integer.parseInt(range.group(1)) <= port && port <= Integer.parseInt(range.group(2))) {
                return true;
            }
        }
        return false;
    }

    /** Whether it is about every port. One that names something nobody knows the port of is not. */
    public boolean everything() {
        return ports.isEmpty() && destination().toLowerCase(Locale.ROOT).startsWith("anywhere");
    }

    /** Whether it decides something for whoever comes to this port. */
    public boolean covers(int port) {
        return comesIn() && (names(port) || everything());
    }

    /** What it is about, without the interface. */
    private String destination() {
        int on = to.indexOf(" on ");
        return on < 0 ? to : to.substring(0, on);
    }

    /** The address or network the rule is about, without its comment or the (v6) UFW adds. */
    public String source() {
        String text = from;
        int hash = text.indexOf('#');
        if (hash >= 0) {
            text = text.substring(0, hash);
        }
        return text.replace("(v6)", "").strip();
    }

    /** Whether it says nothing of the address one comes from. */
    public boolean anySource() {
        return source().isEmpty() || source().toLowerCase(Locale.ROOT).startsWith("anywhere");
    }

    /** Whether it is about whoever comes: from any address, and by the way everybody does. */
    public boolean anybody() {
        return comesIn() && place.outside() && anySource();
    }

    /** Whom it is about when it is not anybody: an address, or by where they come. Empty for anybody. */
    public String whom() {
        if (!anySource()) {
            return source();
        }
        if (place.outside()) {
            return "";
        }
        return place.links().size() == 1 && !place.zone().equals("docker") || place.zone().isEmpty() ? String.join(", ", place.links())
                : place.zone();
    }

    /** Whether it says something of this protocol, "tcp" or "udp". */
    public boolean speaks(String protocol) {
        return place.protocol().isEmpty() || place.protocol().equals(protocol);
    }

    /** What the rule's comment says, or empty: Kubo writes "kubo until SECONDS" on the rules it opens for a time. */
    public String comment() {
        int hash = from.indexOf('#');
        return hash < 0 ? "" : from.substring(hash + 1).strip();
    }

    /** When a rule Kubo opened for a time closes, or null for a rule that stays. */
    public java.time.Instant expiresAt() {
        Matcher until = Pattern.compile("kubo until (\\d{9,11})").matcher(comment());
        return until.find() ? java.time.Instant.ofEpochSecond(Long.parseLong(until.group(1))) : null;
    }

    /** True when the rule lets this port in for one address, one network or one way in, not for anybody. */
    public boolean trusts(int port) {
        return action.letsThrough() && comesIn() && names(port) && !anybody();
    }

    /**
     * True when the rule opens this port to anybody, which is what makes a port reachable from the internet.
     */
    public boolean opensToTheWorld(int port) {
        return action.letsThrough() && names(port) && anybody();
    }
}
