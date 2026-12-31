package com.kubo.wiring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.monitor.parse.Sections;
import com.kubo.wiring.Cabling.Ear;
import com.kubo.wiring.Cabling.Link;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Reads how the networks of Docker were made and who sits where, in one command that changes nothing. */
public final class WiringCommands {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** What the relays Kubo makes are called: kubo-link-5432-shop. */
    static final String LINK = "kubo-link-";
    static final String UNITS = "/etc/systemd/system/";

    static final String READ = "echo '@@who'; id -u\n"
            + "echo '@@nets'; docker network ls -q --no-trunc 2>/dev/null | xargs -r docker network inspect 2>/dev/null\n"
            + "I=$(docker ps -aq --no-trunc 2>/dev/null)\n"
            + "echo '@@seats'; [ -z \"$I\" ] || docker inspect --format '{{.Id}} {{json .NetworkSettings.Networks}}' $I 2>/dev/null\n"
            + "echo '@@homes'; [ -z \"$I\" ] || docker inspect --format '{{.Id}} {{.HostConfig.AutoRemove}} {{.HostConfig.NetworkMode}}' $I"
            + " 2>/dev/null\n"
            + "echo '@@ears'; [ -z \"$I\" ] || docker inspect --format '{{.State.Pid}}' $I 2>/dev/null | while read -r p; do\n"
            + "[ \"${p:-0}\" -gt 0 ] && [ -r \"/proc/$p/net/tcp\" ] || continue; echo \"$p\"\n"
            + "cat \"/proc/$p/net/tcp\" \"/proc/$p/net/tcp6\" 2>/dev/null | awk -v p=\"$p\" '$4 == \"0A\" { print p, $2 }'; done\n"
            + "echo '@@routes'; ip -4 route show table all 2>/dev/null | awk '$1 ~ /\\// { print $1 }' | sort -u\n"
            + "echo '@@relay'; [ -d /run/systemd/system ] && ls /usr/lib/systemd/systemd-socket-proxyd /lib/systemd/systemd-socket-proxyd 2>/dev/null"
            + " | head -n 1\n"
            + "echo '@@links'; ls " + UNITS + LINK + "*.socket 2>/dev/null | while read -r f; do sed -n 's/^# kubo //p' \"$f\"; done\n"
            + "echo '@@guard'; [ \"$(id -u)\" != 0 ] || iptables -S DOCKER-USER 2>/dev/null | grep '^-A' | grep -v -- '-j RETURN$'\n"
            + "true";

    private WiringCommands() {
    }

    static Cabling parse(String output) {
        Map<String, List<String>> parts = Sections.split(output);
        Map<String, List<Node.Seat>> seats = new HashMap<>();
        for (String line : parts.getOrDefault("seats", List.of())) {
            int space = line.indexOf(' ');
            if (space > 0) {
                seats.put(line.substring(0, space), seats(line.substring(0, space), line.substring(space + 1)));
            }
        }
        List<Net> nets = nets(String.join("\n", parts.getOrDefault("nets", List.of())));
        Map<String, String> homes = new HashMap<>();
        for (String line : parts.getOrDefault("homes", List.of())) {
            String[] part = line.strip().split(" ", 3);
            String home = part.length == 3 && !part[1].equals("true") ? home(part[2], nets) : "";
            if (!home.isEmpty()) {
                homes.put(part[0], home);
            }
        }
        Map<Integer, List<Ear>> ears = new HashMap<>();
        for (String line : parts.getOrDefault("ears", List.of())) {
            String[] part = line.strip().split("\\s+");
            if (part[0].matches("\\d{1,9}")) {
                List<Ear> its = ears.computeIfAbsent(Integer.parseInt(part[0]), any -> new ArrayList<>());
                Ear ear = part.length == 2 ? ear(part[1]) : null;
                if (ear != null) {
                    // On every address and on its own: the first says it all.
                    its.removeIf(one -> one.port() == ear.port() && one.within() && !ear.within());
                    if (its.stream().noneMatch(one -> one.port() == ear.port())) {
                        its.add(ear);
                    }
                }
            }
        }
        List<Link> links = new ArrayList<>();
        for (String line : parts.getOrDefault("links", List.of())) {
            String[] part = line.strip().split("\\s+");
            if (part.length == 2 && part[1].matches("\\d{1,5}")) {
                links.add(new Link(part[0], Integer.parseInt(part[1])));
            }
        }
        return new Cabling(nets, seats, homes, ears,
                parts.getOrDefault("routes", List.of()).stream().map(String::strip).filter(Ranges::ok).toList(),
                String.join("", parts.getOrDefault("relay", List.of())).strip(), links, !parts.getOrDefault("guard", List.of()).isEmpty(),
                String.join("", parts.getOrDefault("who", List.of())).strip().equals("0"));
    }

    /** The network a container was made on: Docker was told its name, or its number. One that is always there says nothing. */
    private static String home(String mode, List<Net> nets) {
        if (List.of("", "default", Net.USUAL, "host", "none").contains(mode) || mode.startsWith("container:")) {
            return "";
        }
        return nets.stream().filter(net -> net.name().equals(mode)).findFirst().or(() -> nets.stream().filter(net -> mode.length() > 11
                && net.made().id().startsWith(mode)).findFirst()).map(Net::name).orElse(mode);
    }

    /** One line of what the kernel says it listens on: the address and the port, each in hexadecimal. */
    private static Ear ear(String told) {
        int colon = told.indexOf(':');
        if (colon < 0) {
            return null;
        }
        String address = told.substring(0, colon);
        try {
            int port = Integer.parseInt(told.substring(colon + 1), 16);
            // The least significant byte comes first: 0100007F is 127.0.0.1. Docker answers for names on 127.0.0.11.
            boolean four = address.length() == 8;
            if (four && address.equals("0B00007F")) {
                return null;
            }
            boolean within = four ? address.endsWith("7F") : address.equals("00000000000000000000000001000000")
                    || address.startsWith("0000000000000000FFFF0000") && address.endsWith("7F");
            return new Ear(port, within);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static List<Node.Seat> seats(String id, String json) {
        List<Node.Seat> all = new ArrayList<>();
        try {
            MAPPER.readTree(json).fields().forEachRemaining(entry -> {
                JsonNode one = entry.getValue();
                List<String> aliases = new ArrayList<>();
                for (JsonNode alias : one.path("Aliases")) {
                    // Docker adds the beginning of its id by itself, another one each time.
                    if (!id.startsWith(alias.asText("-")) && !aliases.contains(alias.asText())) {
                        aliases.add(alias.asText());
                    }
                }
                all.add(new Node.Seat(entry.getKey(), one.path("IPAddress").asText(""), one.path("GlobalIPv6Address").asText(""),
                        !one.path("IPAMConfig").path("IPv4Address").asText("").isEmpty(), aliases));
            });
        } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
            return List.of();
        }
        return all;
    }

    static List<Net> nets(String json) {
        List<Net> all = new ArrayList<>();
        JsonNode told;
        try {
            told = json.isBlank() ? MAPPER.createArrayNode() : MAPPER.readTree(json);
        } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
            return List.of();
        }
        for (JsonNode one : told) {
            String name = one.path("Name").asText("");
            String driver = one.path("Driver").asText("");
            if (name.isEmpty() || driver.equals("host") || driver.equals("null") || one.path("Ingress").asBoolean(false)) {
                continue;
            }
            List<Net.Range> ranges = new ArrayList<>();
            for (JsonNode range : one.path("IPAM").path("Config")) {
                Map<String, String> spare = new TreeMap<>();
                range.path("AuxiliaryAddresses").fields().forEachRemaining(its -> spare.put(its.getKey(), its.getValue().asText("")));
                ranges.add(new Net.Range(range.path("Subnet").asText(""), range.path("Gateway").asText("").replaceFirst("/\\d+$", ""),
                        range.path("IPRange").asText(""), spare));
            }
            Map<String, String> options = map(one.path("Options"));
            String id = one.path("Id").asText("");
            String bridge = !driver.equals("bridge") ? "" : options.getOrDefault("com.docker.network.bridge.name",
                    "br-" + id.substring(0, Math.min(12, id.length())));
            Net.Range first = ranges.stream().filter(range -> !range.subnet().contains(":")).findFirst().orElse(null);
            all.add(new Net(name, one.path("Internal").asBoolean(false), first == null ? "" : first.subnet(),
                    first == null ? "" : first.gate().isEmpty() ? Ranges.gate(first.subnet()) : first.gate(),
                    new Net.Made(id, driver, one.path("Scope").asText(""), one.path("EnableIPv6").asBoolean(false),
                            one.path("Attachable").asBoolean(false), bridge, ranges, options, map(one.path("Labels")))));
        }
        // Those of a stack one after the other, the usual one of Docker last.
        all.sort(java.util.Comparator.comparing((Net net) -> net.usual() ? 1 : 0).thenComparing(net -> net.stack().isEmpty() ? 1 : 0)
                .thenComparing(Net::stack).thenComparing(Net::name));
        return all;
    }

    private static Map<String, String> map(JsonNode node) {
        Map<String, String> all = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> all.put(entry.getKey(), entry.getValue().asText("")));
        return all;
    }
}
