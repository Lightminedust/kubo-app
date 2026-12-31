package com.kubo.network;

import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.FirewallRule.Action;
import com.kubo.model.network.FirewallRule.Place;
import com.kubo.model.network.FirewallRule.Way;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads firewalld as it is at work: every zone, what it lets in, and who has to come by it.
 *
 * <p>Whoever comes is in one zone only: the one of their address, else the one of the interface they come by, else the default one. So a
 * port that is open in a zone is open to those of this zone, and to the whole internet only in the one everybody comes by. In a zone what
 * refuses is asked before what lets in, except for the rules that were given a priority of their own.
 */
final class FirewalldReading {

    /**
     * All of it in one look, since each question to firewalld takes the third of a second: by where one comes from the internet, the
     * interfaces, the zones, the policies when somebody made some, and which ports the services they name stand for.
     */
    static final String READ = """
            ip -o route show default 2>/dev/null; ip -o -6 route show default 2>/dev/null
            echo '@links' $(ls /sys/class/net 2>/dev/null)
            echo '@default' $(sed -n 's/^DefaultZone=//p' /etc/firewalld/firewalld.conf 2>/dev/null)
            z=$(LC_ALL=C firewall-cmd --list-all-zones 2>&1) && echo running || { printf '%s\\n' "$z" | head -n 3; z=; }
            echo '---'; printf '%s\\n' "$z"
            [ -z "$z" ] || [ -z "$(ls /etc/firewalld/policies/ 2>/dev/null)" ] || { echo '@policies'; LC_ALL=C firewall-cmd --list-all-policies 2>/dev/null; }
            svc() { for s in "$@"; do for d in /etc/firewalld /usr/lib/firewalld; do [ -r "$d/services/$s.xml" ] || continue
              echo "@service $s"; grep -oE '<(port|include|destination) [^>]*>' "$d/services/$s.xml"; break; done; done; }
            s=$(printf '%s\\n' "$z" | sed -n 's/^  services: *//p; s/.* service name="\\([^"]*\\)".*/\\1/p' | tr ' ' '\\n' | sort -u)
            svc $s; svc $(for i in $s; do cat "/etc/firewalld/services/$i.xml" 2>/dev/null || cat "/usr/lib/firewalld/services/$i.xml" 2>/dev/null
            done | sed -n 's/.*<include service="\\([^"]*\\)".*/\\1/p' | sort -u)""";

    private static final Pattern HEADER = Pattern.compile("^(\\S+)(?: \\((.*)\\))?\\s*$");
    private static final Pattern DEVICE = Pattern.compile(" dev (\\S+)");
    private static final Pattern PORT = Pattern.compile("(\\d{1,5})(?:-(\\d{1,5}))?/(\\w+)");
    private static final Pattern WORD = Pattern.compile("([\\w-]+)(?:=\"([^\"]*)\")?");
    private static final Pattern MARK = Pattern.compile("(\\w+)=\"([^\"]*)\"");
    private static final Pattern PRIORITY = Pattern.compile("\\bpriority=\"(-?\\d+)\"");

    /** A zone, or a policy, as firewalld prints it. */
    private static final class Zone {
        final String name;
        final boolean marked;
        final Map<String, List<String>> says = new LinkedHashMap<>();

        Zone(String name, boolean marked) {
            this.name = name;
            this.marked = marked;
        }

        List<String> all(String key) {
            return says.getOrDefault(key, List.of());
        }

        String target() {
            return all("target").isEmpty() ? "default" : all("target").get(0);
        }
    }

    /** What stands for a service: its ports, by protocol. */
    private record Service(Set<Integer> tcp, Set<Integer> udp, Set<String> with, boolean near) {
    }

    /** One thing a zone says, before it is known for whom. */
    private record Said(String to, Action action, String from, boolean v6, boolean both, List<Integer> ports, String protocol, String element) {
    }

    private final Map<String, Service> services = new LinkedHashMap<>();
    private final Set<String> out = new LinkedHashSet<>();
    private final Set<String> links = new LinkedHashSet<>();
    private final List<Zone> zones = new ArrayList<>();
    private final List<Zone> policies = new ArrayList<>();
    private final List<FirewallRule> rules = new ArrayList<>();
    private String usual = "";

    private FirewalldReading() {
    }

    static Firewall read(String output) {
        String text = output == null ? "" : output;
        int split = text.indexOf("---");
        String head = split < 0 ? text : text.substring(0, split);
        String body = split < 0 ? "" : text.substring(split + 3);
        String low = head.toLowerCase(Locale.ROOT);
        if (low.contains("not running")) {
            return Firewall.of(Firewall.Kind.FIREWALLD, Firewall.State.INACTIVE);
        }
        // "Authorization failed", "Failed to connect to bus" and the like: present, but not readable from here.
        if (head.lines().noneMatch(line -> line.strip().equals("running")) || body.isBlank()
                || body.toLowerCase(Locale.ROOT).contains("authorization failed")) {
            return Firewall.of(Firewall.Kind.FIREWALLD, Firewall.State.UNREADABLE);
        }
        return new FirewalldReading().wall(head, body);
    }

    private Firewall wall(String head, String body) {
        for (String line : head.lines().toList()) {
            if (line.startsWith("default ")) {
                Matcher device = DEVICE.matcher(line);
                while (device.find()) {
                    out.add(device.group(1));
                }
            } else if (line.startsWith("@links")) {
                links.addAll(words(line.substring(6)));
            } else if (line.startsWith("@default")) {
                usual = line.substring(8).strip();
            }
        }
        links.removeIf(link -> link.equals("lo") || link.startsWith("veth"));
        body(body);
        Zone usually = usually();
        Set<String> bound = new LinkedHashSet<>();
        zones.forEach(zone -> bound.addAll(zone.all("interfaces")));
        Zone facing = null;
        Map<Zone, List<String>> by = new LinkedHashMap<>();
        for (Zone zone : zones) {
            Set<String> its = new LinkedHashSet<>(zone.all("interfaces"));
            if (zone == usually) {
                links.stream().filter(link -> !bound.contains(link)).forEach(its::add);
            }
            by.put(zone, List.copyOf(its));
            if (facing == null && its.stream().anyMatch(out::contains)) {
                facing = zone;
            }
        }
        if (facing == null) {
            facing = usually;
        }
        policies(true);
        for (Zone zone : zones) {
            List<Said> said = said(zone);
            List<String> sources = zone.all("sources");
            boolean one = sources.size() == 1 && by.get(zone).isEmpty();
            for (String source : sources) {
                said.forEach(its -> add(zone, its, its.from().isEmpty() ? address(source) : its.from(), List.of(), false, one));
                if (zone.target().equals("ACCEPT")) {
                    everything(zone, address(source), List.of(), source.contains(":"));
                }
            }
            if (zone != facing && !by.get(zone).isEmpty()) {
                said.forEach(its -> add(zone, its, its.from(), by.get(zone), false, sources.isEmpty()));
                if (zone.target().equals("ACCEPT")) {
                    everything(zone, "", by.get(zone), false);
                }
            }
        }
        for (Said its : said(facing)) {
            add(facing, its, its.from(), by.get(facing), true, facing.all("sources").isEmpty());
        }
        policies(false);
        String target = facing.target().toUpperCase(Locale.ROOT);
        List<Firewall.Zone> busy = new ArrayList<>();
        for (Zone zone : zones) {
            if (zone == facing || !by.get(zone).isEmpty() || !zone.all("sources").isEmpty()) {
                busy.add(new Firewall.Zone(zone.name, by.get(zone), zone.all("sources").stream().map(FirewalldReading::address).toList(),
                        zone == facing));
            }
        }
        return new Firewall(Firewall.Kind.FIREWALLD, Firewall.State.ACTIVE, rules, new Firewall.Defaults(target.equals("ACCEPT") ? "allow"
                : target.equals("DROP") ? "drop" : "reject", "allow", ""), busy);
    }

    /** The zones, the policies and the services, one after the other. */
    private void body(String body) {
        List<Zone> into = zones;
        Zone zone = null;
        String key = "";
        String service = null;
        for (String line : body.lines().toList()) {
            if (line.startsWith("@policies")) {
                into = policies;
                zone = null;
            } else if (line.startsWith("@service ")) {
                service = line.substring(9).strip();
                services.putIfAbsent(service, new Service(new TreeSet<>(), new TreeSet<>(), new LinkedHashSet<>(), false));
            } else if (service != null) {
                service(service, line);
            } else if (!line.isBlank() && !Character.isWhitespace(line.charAt(0))) {
                Matcher header = HEADER.matcher(line);
                if (header.matches()) {
                    zone = new Zone(header.group(1), header.group(2) != null && header.group(2).contains("default"));
                    into.add(zone);
                }
            } else if (zone != null && !line.isBlank()) {
                boolean more = line.startsWith("\t") || line.startsWith("    ") || line.startsWith("  rule ") || line.startsWith("  port=");
                int colon = line.indexOf(':');
                if (!more && colon > 0) {
                    key = line.substring(0, colon).strip();
                }
                String value = more || colon < 0 ? line.strip() : line.substring(colon + 1).strip();
                boolean whole = key.equals("rich rules") || key.equals("forward-ports");
                if (!value.isEmpty()) {
                    zone.says.computeIfAbsent(key, any -> new ArrayList<>()).addAll(whole && !key.equals("forward-ports") ? List.of(value)
                            : words(value));
                }
            }
        }
    }

    private void service(String name, String line) {
        Map<String, String> marks = marks(line);
        Service its = services.get(name);
        if (line.startsWith("<port")) {
            Set<Integer> into = marks.getOrDefault("protocol", "").equals("udp") ? its.udp() : its.tcp();
            into.addAll(FirewallCommands.spread(marks.getOrDefault("port", "")));
        } else if (line.startsWith("<include")) {
            its.with().add(marks.getOrDefault("service", ""));
        } else if (line.startsWith("<destination")) {
            // For those of the same cable only, or for a group of them: nobody comes from further by it.
            String to = marks.getOrDefault("ipv4", marks.getOrDefault("ipv6", ""));
            if (to.startsWith("224.") || to.startsWith("239.") || to.startsWith("ff") || to.startsWith("fe80")) {
                services.put(name, new Service(its.tcp(), its.udp(), its.with(), true));
            }
        }
    }

    private static Map<String, String> marks(String line) {
        Map<String, String> marks = new LinkedHashMap<>();
        Matcher mark = MARK.matcher(line);
        while (mark.find()) {
            marks.put(mark.group(1), mark.group(2));
        }
        return marks;
    }

    private Zone usually() {
        return zones.stream().filter(zone -> zone.name.equals(usual)).findFirst().or(() -> zones.stream().filter(zone -> zone.marked)
                .findFirst()).or(() -> zones.stream().filter(zone -> zone.name.equals("public")).findFirst()).orElse(zones.isEmpty()
                ? new Zone("public", false) : zones.get(0));
    }

    /** What the policies somebody made say of who comes in: they are asked before the zones, or after them. */
    private void policies(boolean before) {
        for (Zone policy : policies) {
            List<String> priority = policy.all("priority");
            boolean first = !priority.isEmpty() && priority.get(0).startsWith("-");
            if (first != before || !policy.all("egress-zones").contains("HOST") || !policy.all("ingress-zones").contains("ANY")) {
                continue;
            }
            for (Said its : said(policy)) {
                add(policy, its, its.from(), List.of(), true, false);
            }
            if (policy.target().equals("ACCEPT") || policy.target().equals("DROP") || policy.target().equals("REJECT")) {
                rules.add(new FirewallRule(rules.size() + 1, "Anywhere", policy.target().equals("ACCEPT") ? Action.ALLOW : Action.DENY,
                        "Anywhere", false, List.of(), new Place(Way.IN, List.of(), true, policy.name, "", "", true)));
            }
        }
    }

    private void add(Zone zone, Said its, String from, List<String> by, boolean outside, boolean alone) {
        rules.add(new FirewallRule(rules.size() + 1, its.to(), its.action(), from.isEmpty() ? its.v6() ? "Anywhere (v6)" : "Anywhere" : from,
                its.v6(), its.ports(), new Place(Way.IN, by, outside, zone.name, alone ? its.element() : "", its.protocol(), its.both())));
    }

    /** What the target of a zone says: whoever is in it comes in everywhere. */
    private void everything(Zone zone, String from, List<String> by, boolean v6) {
        rules.add(new FirewallRule(rules.size() + 1, "Anywhere", Action.ALLOW, from.isEmpty() ? "Anywhere" : from, v6, List.of(),
                new Place(Way.IN, by, false, zone.name, "", "", from.isEmpty())));
    }

    private static String address(String source) {
        return source.startsWith("ipset:") ? "ipset " + source.substring(6) : source;
    }

    /** What a zone says, in the order it is asked. */
    private List<Said> said(Zone zone) {
        List<Said> rich = new ArrayList<>();
        for (String line : zone.all("rich rules")) {
            Said its = rich(line);
            if (its != null) {
                rich.add(its);
            }
        }
        rich.sort(Comparator.comparingInt((Said its) -> priority(its.element())));
        List<Said> all = new ArrayList<>(rich.stream().filter(its -> priority(its.element()) < 0).toList());
        rich.stream().filter(its -> priority(its.element()) == 0 && !its.action().letsThrough()).forEach(all::add);
        for (String name : zone.all("services")) {
            Service known = known(name, new LinkedHashSet<>());
            all.add(new Said(name, Action.ALLOW, "", false, true, ports(known), protocol(known), "service=" + name));
        }
        for (String port : zone.all("ports")) {
            all.add(new Said(port, Action.ALLOW, "", false, true, ports(port), port.substring(port.indexOf('/') + 1), "port=" + port));
        }
        for (String name : zone.all("protocols")) {
            all.add(new Said(name, Action.ALLOW, "", false, true, List.of(), "", "protocol=" + name));
        }
        for (String line : zone.all("forward-ports")) {
            all.add(forward(line));
        }
        for (String port : zone.all("source-ports")) {
            all.add(new Said("source port " + port, Action.ALLOW, "", false, true, List.of(), "", "source-port=" + port));
        }
        rich.stream().filter(its -> priority(its.element()) == 0 && its.action().letsThrough()).forEach(all::add);
        rich.stream().filter(its -> priority(its.element()) > 0).forEach(all::add);
        return all;
    }

    /** The one a rich rule was given: the lowest is asked first, 0 when it has none. */
    static int priority(String element) {
        Matcher priority = PRIORITY.matcher(element);
        return priority.find() ? Integer.parseInt(priority.group(1)) : 0;
    }

    /** "port=80:proto=tcp:toport=8080:toaddr=": the port one comes to, and where it leads. */
    private static Said forward(String line) {
        Map<String, String> its = new LinkedHashMap<>();
        for (String part : line.split(":")) {
            int equal = part.indexOf('=');
            if (equal > 0) {
                its.put(part.substring(0, equal), part.substring(equal + 1));
            }
        }
        String protocol = its.getOrDefault("proto", "tcp");
        String port = its.getOrDefault("port", "") + "/" + protocol;
        String address = its.getOrDefault("toaddr", "");
        String to = its.getOrDefault("toport", "");
        return new Said(port + " → " + address + (address.isEmpty() || to.isEmpty() ? "" : ":") + to, Action.ALLOW, "", false, true, ports(port),
                protocol, "forward-port=" + line);
    }

    /** A rule written in words. Null when it does not say who comes in: one that only takes notes, or changes addresses. */
    private Said rich(String line) {
        String section = "";
        Action action = null;
        String family = "";
        String from = "";
        String at = "";
        String to = "";
        String protocol = "";
        List<Integer> ports = List.of();
        boolean not = false;
        Map<String, String> its = new LinkedHashMap<>();
        Matcher word = WORD.matcher(line);
        while (word.find()) {
            String name = word.group(1);
            String value = word.group(2);
            if (value == null) {
                switch (name) {
                    case "rule" -> { }
                    case "NOT", "not" -> not = true;
                    case "accept" -> {
                        action = Action.ALLOW;
                        section = name;
                    }
                    case "drop", "reject" -> {
                        action = name.equals("drop") ? Action.DENY : Action.REJECT;
                        section = name;
                    }
                    case "limit" -> action = section.equals("accept") ? Action.LIMIT : action;
                    case "masquerade", "icmp-block", "icmp-type", "mark", "tcp-mss-clamp" -> {
                        return null;
                    }
                    default -> section = name;
                }
                continue;
            }
            switch (section + " " + name) {
                case " family" -> family = value;
                case "source address" -> from = (not ? "not " : "") + value;
                case "source ipset" -> from = (not ? "not " : "") + "ipset " + value;
                case "source mac" -> from = (not ? "not " : "") + "mac " + value;
                case "destination address" -> at = value;
                case "service name" -> {
                    Service known = known(value, new LinkedHashSet<>());
                    to = value;
                    ports = ports(known);
                    protocol = protocol(known);
                }
                case "protocol value" -> to = value;
                case "port port", "source-port port", "forward-port port", "forward-port to-port", "forward-port to-addr" -> its.put(name, value);
                case "port protocol" -> {
                    protocol = value;
                    to = its.get("port") + "/" + value;
                    ports = ports(to);
                }
                case "source-port protocol" -> to = "source port " + its.get("port") + "/" + value;
                case "forward-port protocol" -> protocol = value;
                default -> { }
            }
            if (section.equals("source") || section.equals("destination")) {
                not = false;
            }
        }
        if (its.containsKey("to-port") || its.containsKey("to-addr")) {
            Said led = forward("port=" + its.get("port") + ":proto=" + protocol + ":toport=" + its.getOrDefault("to-port", "") + ":toaddr="
                    + its.getOrDefault("to-addr", ""));
            action = action == null ? Action.ALLOW : action;
            to = led.to();
            ports = led.ports();
        }
        if (action == null) {
            return null;
        }
        to = to.isEmpty() ? "Anywhere" : to;
        return new Said(at.isEmpty() ? to : to.equals("Anywhere") ? at : at + " " + to, action, from, family.equals("ipv6"), family.isEmpty(), ports,
                protocol, "rich-rule=" + line);
    }

    /** The ports of a service, with those of the ones it is made of. */
    private Service known(String name, Set<String> seen) {
        Service its = services.get(name);
        if (its == null) {
            Integer port = FirewallCommands.SERVICE_PORTS.get(name.toLowerCase(Locale.ROOT));
            return new Service(port == null ? Set.of() : Set.of(port), Set.of(), Set.of(), false);
        }
        Set<Integer> tcp = new TreeSet<>(its.near() ? Set.of() : its.tcp());
        Set<Integer> udp = new TreeSet<>(its.near() ? Set.of() : its.udp());
        for (String one : its.with()) {
            if (seen.add(one)) {
                Service more = known(one, seen);
                tcp.addAll(more.tcp());
                udp.addAll(more.udp());
            }
        }
        return new Service(tcp, udp, Set.of(), its.near());
    }

    private static List<Integer> ports(Service service) {
        Set<Integer> all = new TreeSet<>(service.tcp());
        all.addAll(service.udp());
        return List.copyOf(all);
    }

    private static String protocol(Service service) {
        return service.udp().isEmpty() && !service.tcp().isEmpty() ? "tcp" : service.tcp().isEmpty() && !service.udp().isEmpty() ? "udp" : "";
    }

    private static List<Integer> ports(String spec) {
        Matcher port = PORT.matcher(spec);
        return port.matches() ? FirewallCommands.range(port.group(1), port.group(2)) : List.of();
    }

    private static List<String> words(String text) {
        return text.isBlank() ? List.of() : List.of(text.strip().split("\\s+"));
    }

    /** The interfaces everybody comes by, as {@code ip route} says it. */
    static Set<String> outward(Collection<String> lines) {
        Set<String> all = new LinkedHashSet<>();
        for (String line : lines) {
            if (line.startsWith("default ")) {
                Matcher device = DEVICE.matcher(line);
                while (device.find()) {
                    all.add(device.group(1));
                }
            }
        }
        return all;
    }
}
