package com.kubo.bridge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one server has, as {@code kubo_wg_read} printed it: its system, the tools, the firewall, its addresses, the
 * ports in use, the connections open now, and the bridges Kubo made there.
 *
 * @param ufw         "active", "inactive", "none", or "unknown" when read without root
 * @param packager    the package tool found, such as apt-get, or empty
 * @param addresses   IPv4 addresses with their interface, lo included
 * @param nets        every network interface
 * @param confs       every WireGuard conf, Kubo's or not; empty without root
 * @param udp         UDP ports something listens on
 * @param tcp         TCP ports something listens on, with what when root read it
 * @param root        false when read as the account: the firewall and the bridges stay unknown
 * @param os          the distribution's own name for itself, or empty
 * @param uptime      seconds since boot, or -1
 * @param gateway     where the default route goes, or empty
 * @param routeDevice the interface of the default route, or empty
 * @param established TCP connections open now, as {@code ss} told them
 */
public record BridgeRead(long now, String hostname, boolean wg, boolean nft, boolean module, String ufw,
                         String packager, List<Address> addresses, Set<String> nets, Set<String> confs, Set<Integer> udp,
                         List<Listening> tcp, List<Bridge> bridges, boolean complete, boolean root, String os,
                         String kernel, long uptime, String gateway, String routeDevice,
                         List<Connection> established) {

    /** A TCP connection open now, from this server's side: its own end, then the other's. */
    public record Connection(String localAddress, int localPort, String peerAddress, int peerPort) {
    }

    /** An IPv4 address of the server, such as eth0 10.97.0.241/24. */
    public record Address(String device, String cidr) {

        public String ip() {
            int slash = cidr.indexOf('/');
            return slash < 0 ? cidr : cidr.substring(0, slash);
        }

        public int prefix() {
            int slash = cidr.indexOf('/');
            try {
                return slash < 0 ? 32 : Integer.parseInt(cidr.substring(slash + 1));
            } catch (NumberFormatException e) {
                return 32;
            }
        }

        /** True for an address worth giving another server: not loopback, Docker or a tunnel. */
        public boolean outward() {
            return !device.equals("lo") && !device.startsWith("docker") && !device.startsWith("br-")
                    && !device.startsWith("veth") && !device.startsWith("wg") && !device.startsWith("tun")
                    && !device.startsWith("virbr") && !device.startsWith("cni") && !device.startsWith("flannel");
        }
    }

    /** A TCP port something listens on: the port, the address it listens on, and the program when known. */
    public record Listening(int port, String address, String program) {

        /** True when only this server can reach it. */
        public boolean local() {
            return address.startsWith("127.") || address.equals("[::1]") || address.contains("%lo");
        }
    }

    public BridgeRead {
        addresses = List.copyOf(addresses);
        nets = Set.copyOf(nets);
        confs = Set.copyOf(confs);
        udp = Set.copyOf(udp);
        tcp = List.copyOf(tcp);
        bridges = List.copyOf(bridges);
        established = List.copyOf(established);
    }

    /** True when the bridges and the firewall were read: root read them. */
    public boolean bridgesKnown() {
        return root;
    }

    /** The interface whose network holds this address, such as eth0 for a neighbour on its network; null if none. */
    public Address toward(String ip) {
        long wanted = Address4.value(ip);
        if (wanted < 0) {
            return null;
        }
        Address best = null;
        for (Address one : addresses) {
            long mine = Address4.value(one.ip());
            int prefix = one.prefix();
            if (mine < 0 || prefix <= 0 || one.device().equals("lo")) {
                continue;
            }
            long mask = prefix >= 32 ? 0xffffffffL : (0xffffffffL << (32 - prefix)) & 0xffffffffL;
            if ((mine & mask) == (wanted & mask) && (best == null || prefix > best.prefix())) {
                best = one;
            }
        }
        return best;
    }

    /** True when this address is one of the server's own. */
    public boolean owns(String ip) {
        return addresses.stream().anyMatch(one -> one.ip().equals(ip));
    }

    /** The program listening on a TCP port, or empty when unknown. */
    public String program(int port) {
        return tcp.stream().filter(one -> one.port() == port && !one.program().isEmpty()).map(Listening::program)
                .findFirst().orElse("");
    }

    /** IPv4 addresses as numbers. */
    static final class Address4 {

        private Address4() {
        }

        static long value(String ip) {
            if (ip == null) {
                return -1;
            }
            String[] parts = ip.split("\\.");
            if (parts.length != 4) {
                return -1;
            }
            long value = 0;
            for (String part : parts) {
                try {
                    int number = Integer.parseInt(part);
                    if (number < 0 || number > 255) {
                        return -1;
                    }
                    value = value * 256 + number;
                } catch (NumberFormatException e) {
                    return -1;
                }
            }
            return value;
        }
    }

    public boolean ufwActive() {
        return ufw.equals("active");
    }

    /** The bridge with this interface, or null. */
    public Bridge bridge(String iface) {
        return bridges.stream().filter(one -> one.iface().equals(iface)).findFirst().orElse(null);
    }

    /** The TCP ports others could be offered, each once, the lowest first; the SSH port left out. */
    public List<Listening> offerable() {
        Map<Integer, Listening> seen = new java.util.TreeMap<>();
        for (Listening one : tcp) {
            if (one.port() == 22 || one.port() == 53) {
                continue;
            }
            Listening known = seen.get(one.port());
            if (known == null || known.program().isEmpty() && !one.program().isEmpty()) {
                seen.put(one.port(), one);
            }
        }
        return List.copyOf(seen.values());
    }

    /** Reads what {@code kubo_wg_read} printed. */
    public static BridgeRead parse(String output) {
        long now = 0;
        String hostname = "";
        boolean wg = false;
        boolean nft = false;
        boolean module = false;
        String ufw = "none";
        String packager = "";
        boolean complete = false;
        List<Address> addresses = new ArrayList<>();
        Set<String> nets = new LinkedHashSet<>();
        Set<String> confs = new LinkedHashSet<>();
        Set<Integer> udp = new LinkedHashSet<>();
        List<Listening> tcp = new ArrayList<>();
        Map<String, Bridge.Builder> bridges = new LinkedHashMap<>();
        boolean root = true;
        String os = "";
        String kernel = "";
        long uptime = -1;
        String gateway = "";
        String routeDevice = "";
        List<Connection> established = new ArrayList<>();
        for (String line : output.split("\n")) {
            String[] f = line.replace("\r", "").split("\t", -1);
            if (f.length == 0 || f[0].isEmpty()) {
                continue;
            }
            Bridge.Builder bridge = f.length > 1 ? bridges.get(f[1]) : null;
            switch (f[0]) {
                case "NOW" -> now = number(f, 1);
                case "ME" -> hostname = field(f, 1);
                case "WG" -> wg = "yes".equals(field(f, 1));
                case "NFT" -> nft = "yes".equals(field(f, 1));
                case "MODULE" -> module = "yes".equals(field(f, 1));
                case "UFW" -> ufw = field(f, 1);
                case "PKG" -> packager = field(f, 1);
                case "ADDR4" -> addresses.add(new Address(field(f, 1), field(f, 2)));
                case "NET" -> nets.add(field(f, 1));
                case "CONF" -> confs.add(field(f, 1));
                case "UDP" -> {
                    long port = number(f, 1);
                    if (port > 0) {
                        udp.add((int) port);
                    }
                }
                case "TCP" -> {
                    long port = number(f, 1);
                    if (port > 0) {
                        tcp.add(new Listening((int) port, field(f, 2), field(f, 3)));
                    }
                }
                case "BRIDGE" -> bridges.put(field(f, 1), new Bridge.Builder(field(f, 1)));
                case "ROOT" -> root = "yes".equals(field(f, 1));
                case "OS" -> os = field(f, 1);
                case "KERNEL" -> kernel = field(f, 1);
                case "UPTIME" -> uptime = field(f, 1).isEmpty() ? -1 : number(f, 1);
                case "ROUTE" -> {
                    gateway = field(f, 1);
                    routeDevice = field(f, 2);
                }
                case "EST" -> {
                    long local = number(f, 2);
                    long peer = number(f, 4);
                    if (local > 0 && peer > 0) {
                        established.add(new Connection(plain(field(f, 1)), (int) local, plain(field(f, 3)),
                                (int) peer));
                    }
                }
                case "END" -> complete = true;
                default -> {
                    if (bridge != null) {
                        bridge.take(f);
                    }
                }
            }
        }
        List<Bridge> built = new ArrayList<>();
        for (Bridge.Builder one : bridges.values()) {
            built.add(one.build());
        }
        return new BridgeRead(now, hostname, wg, nft, module, ufw, packager, addresses, nets, confs, udp, tcp,
                built, complete, root, os, kernel, uptime, gateway, routeDevice, established);
    }

    /** An address as ss writes it, without brackets or the IPv4-in-IPv6 prefix. */
    static String plain(String address) {
        String bare = address.startsWith("[") && address.endsWith("]")
                ? address.substring(1, address.length() - 1) : address;
        int zone = bare.indexOf('%');
        if (zone >= 0) {
            bare = bare.substring(0, zone);
        }
        return bare.startsWith("::ffff:") ? bare.substring(7) : bare;
    }

    static String field(String[] f, int index) {
        return index < f.length ? f[index].strip() : "";
    }

    static long number(String[] f, int index) {
        try {
            return Long.parseLong(field(f, index));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
