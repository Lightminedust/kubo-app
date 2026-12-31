package com.kubo.network;

import com.kubo.model.network.Connection;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reading who talks to whom: the connections of the server, which process started which, and the connections of each
 * container, which the server's own list does not have because every container has a network of its own.
 *
 * <p>All of it only reads, and any account may. Without root the server does not name the processes of the others,
 * and without Docker's leave there is no container in the answer.
 */
public final class TalkCommands {

    /**
     * What a container's sockets say, counted on the server: how many times each address is on a port the container
     * listens on, or is called by it. A container thousands of people visit is then a few lines, not thousands. Those
     * that are over count for none: the kernel remembers them for a minute, and most calls are over in no time. The
     * ports it listens on come first.
     */
    private static final String COUNTED = "awk '$4 == \"0A\" { split($2, a, \":\"); held[a[2]] = 1 } "
            + "$4 == \"01\" { pair[$2 \" \" $3] = 1 } $4 == \"06\" { pair[$2 \" \" $3] += 0 } "
            + "END { if (NR) { s = \"held\"; for (h in held) s = s \" \" h; print s } for (p in pair) { split(p, e, /[: ]/); "
            + "n[(e[2] in held) ? \"in \" e[2] \" \" e[3] : \"out \" e[4] \" \" e[3]] += pair[p] } "
            + "for (k in n) print k, n[k] }'";

    /** Containers on the network of the server, or of another container, have no sockets of their own to add. */
    public static final String READ = TrafficCommands.CONNECTIONS + "\n"
            + "echo '@@kin'; ps -eo pid=,ppid= 2>/dev/null | awk '$2 > 2'\n"
            + "echo '@@boxes'; command -v docker >/dev/null 2>&1 && docker ps -q 2>/dev/null"
            + " | xargs -r docker inspect -f '{{.State.Pid}}|{{.Name}}|{{.HostConfig.NetworkMode}}"
            + "{{range .NetworkSettings.Networks}}|{{.IPAddress}}{{end}}' 2>/dev/null"
            + " | while IFS='|' read -r pid name mode at; do\n"
            + "case $mode in host|container:*) continue;; esac\n"
            + "echo \"@$name#$pid|$at\"; cat /proc/$pid/net/tcp /proc/$pid/net/tcp6 2>/dev/null | " + COUNTED + "\n"
            + "done\n"
            + "exit ${said:-0}";

    private TalkCommands() {
    }

    /**
     * One container and who it is connected with.
     *
     * @param pid       the process it runs as on the server, 0 when that was not said
     * @param addresses its address on each of its networks
     * @param held      the ports it listens on, null when that was not said
     */
    public record Box(String name, int pid, List<String> addresses, List<Line> lines, Set<Integer> held) {

        public Box {
            addresses = List.copyOf(addresses);
            lines = List.copyOf(lines);
            held = held == null ? null : Set.copyOf(held);
        }

        public Box(String name, int pid, List<String> addresses, List<Line> lines) {
            this(name, pid, addresses, lines, null);
        }

        public Box(String name, List<String> addresses, List<Line> lines) {
            this(name, 0, addresses, lines);
        }
    }

    /**
     * @param in      true when the address came to a port of the container, false when the container called it
     * @param port    the port of whichever answers
     * @param address the other end
     * @param count   how many connections are open, none when they are over
     */
    public record Line(boolean in, int port, String address, int count) {
    }

    /** @param parents the process that started each one */
    public record Read(List<Connection> connections, Map<Integer, Integer> parents, List<Box> boxes) {

        public Read {
            connections = List.copyOf(connections);
            parents = Map.copyOf(parents);
            boxes = List.copyOf(boxes);
        }
    }

    /** @param listening the ports the server listens on, which is what decides the direction of each connection */
    public static Read parse(String output, Set<Integer> listening) {
        String text = output == null ? "" : output;
        int kin = text.indexOf("@@kin");
        Map<Integer, Integer> parents = new HashMap<>();
        for (String line : LinkCommands.section(text, "kin").split("\\R")) {
            String[] pair = line.strip().split("\\s+");
            if (pair.length == 2 && pair[0].matches("\\d{1,9}") && pair[1].matches("\\d{1,9}")) {
                parents.put(Integer.parseInt(pair[0]), Integer.parseInt(pair[1]));
            }
        }
        List<Box> boxes = new ArrayList<>();
        String name = null;
        int pid = 0;
        List<String> addresses = List.of();
        List<Line> lines = new ArrayList<>();
        Set<Integer> held = null;
        for (String line : (LinkCommands.section(text, "boxes") + "@").split("\\R")) {
            if (line.startsWith("held")) {
                held = java.util.Arrays.stream(line.strip().split("\\s+")).skip(1).filter(one -> one.matches("[0-9A-Fa-f]{1,4}"))
                        .map(one -> Integer.parseInt(one, 16)).collect(java.util.stream.Collectors.toSet());
                continue;
            }
            if (!line.startsWith("@")) {
                read(line, lines);
                continue;
            }
            if (name != null) {
                boxes.add(new Box(name, pid, addresses, lines, held));
            }
            held = null;
            String[] parts = line.substring(1).split("\\|");
            String[] called = parts[0].replaceFirst("^/", "").split("#");
            name = called[0];
            pid = called.length > 1 && called[1].matches("\\d{1,9}") ? Integer.parseInt(called[1]) : 0;
            // One that is on no network yet has no address, which newer versions of Docker spell out.
            addresses = java.util.Arrays.stream(parts).skip(1).map(String::strip)
                    .filter(one -> one.matches("[0-9A-Fa-f.:]+")).toList();
            lines = new ArrayList<>();
        }
        return new Read(TrafficCommands.parseConnections(kin < 0 ? text : text.substring(0, kin), listening),
                parents, boxes);
    }

    private static void read(String text, List<Line> lines) {
        String[] parts = text.strip().split("\\s+");
        if (parts.length != 4) {
            return;
        }
        try {
            lines.add(new Line(parts[0].equals("in"), Integer.parseInt(parts[1], 16), address(parts[2]),
                    Integer.parseInt(parts[3])));
        } catch (NumberFormatException ignored) {
            // A line in a shape this does not read.
        }
    }

    /** An address as the kernel writes it: groups of four bytes, each from its last byte to its first. */
    public static String address(String hex) {
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int at = i / 4 * 4 + 3 - i % 4;
            if (at < bytes.length) {
                bytes[at] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
            }
        }
        try {
            // An IPv4 address written the IPv6 way comes back as the IPv4 address it is.
            InetAddress address = InetAddress.getByAddress(bytes);
            return bytes.length == 16 && address.getAddress().length == 16 ? shortened(address.getAddress())
                    : address.getHostAddress();
        } catch (UnknownHostException e) {
            throw new NumberFormatException("not an address: " + hex);
        }
    }

    /** An IPv6 address the way everything else on the server writes it: its longest run of zeros left out. */
    private static String shortened(byte[] bytes) {
        String[] groups = new String[8];
        for (int i = 0; i < 8; i++) {
            groups[i] = Integer.toHexString((bytes[2 * i] & 0xFF) << 8 | bytes[2 * i + 1] & 0xFF);
        }
        int start = -1;
        int most = 1;
        for (int i = 0; i < 8; i++) {
            int end = i;
            while (end < 8 && groups[end].equals("0")) {
                end++;
            }
            if (end - i > most) {
                start = i;
                most = end - i;
            }
            i = Math.max(i, end - 1);
        }
        if (start < 0) {
            return String.join(":", groups);
        }
        return String.join(":", java.util.Arrays.copyOfRange(groups, 0, start)) + "::"
                + String.join(":", java.util.Arrays.copyOfRange(groups, start + most, 8));
    }
}
