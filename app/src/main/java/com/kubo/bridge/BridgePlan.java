package com.kubo.bridge;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A WireGuard bridge between two servers before it is made: the interface number free on both, a /30 of 10.200.N.0
 * free on both, the UDP port each listens on, the address each reaches the other at, and the TCP ports each lets the
 * other reach through it. The files each side gets are written from it.
 *
 * @param index N in wg-kuboN and 10.200.N.0/30
 */
public record BridgePlan(int index, End a, End b) {

    /**
     * One side of the bridge.
     *
     * @param name    the server's name in Kubo
     * @param address where the other side reaches it, an IPv4 address or a host name
     * @param tunnel  its address inside the bridge
     * @param listen  the UDP port it listens on
     * @param offers  the TCP ports the other side may reach through the bridge; every other port is shut there
     */
    public record End(String name, String address, String tunnel, int listen, List<Integer> offers) {

        public End {
            offers = List.copyOf(offers);
        }
    }

    public static final int FIRST_PORT = 51820;
    private static final int MOST = 200;
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9+/]{42}[AEIMQUYcgkosw048]=");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.-]{0,252}");
    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");

    public String iface() {
        return "wg-kubo" + index;
    }

    /** The nftables table holding this bridge's firewall on each side. */
    public String table() {
        return "kubo_wg_kubo" + index;
    }

    /**
     * Picks what is free on both servers, or returns null when nothing is.
     *
     * @param fallbackA where A is reached when no address of A shares a network with B, such as its SSH host
     */
    public static BridgePlan plan(String nameA, BridgeRead a, String fallbackA, List<Integer> offersA,
                                  String nameB, BridgeRead b, String fallbackB, List<Integer> offersB) {
        for (int n = 0; n < MOST; n++) {
            String iface = "wg-kubo" + n;
            String net = "10.200." + n + ".";
            int port = FIRST_PORT + n;
            boolean taken = a.nets().contains(iface) || b.nets().contains(iface) || a.confs().contains(iface)
                    || b.confs().contains(iface) || a.udp().contains(port) || b.udp().contains(port)
                    || a.addresses().stream().anyMatch(one -> one.ip().startsWith(net))
                    || b.addresses().stream().anyMatch(one -> one.ip().startsWith(net));
            if (!taken) {
                End endA = new End(nameA, reach(b, a, fallbackA), net + "1", port, offersA);
                End endB = new End(nameB, reach(a, b, fallbackB), net + "2", port, offersB);
                return new BridgePlan(n, endA, endB);
            }
        }
        return null;
    }

    /**
     * Where {@code from} reaches {@code to}: an address of {@code to} on a network {@code from} is on, otherwise the
     * fallback.
     */
    static String reach(BridgeRead from, BridgeRead to, String fallback) {
        for (BridgeRead.Address there : to.addresses()) {
            if (!there.outward()) {
                continue;
            }
            for (BridgeRead.Address here : from.addresses()) {
                if (here.outward() && sameNetwork(here, there.ip())) {
                    return there.ip();
                }
            }
        }
        return fallback;
    }

    static boolean sameNetwork(BridgeRead.Address network, String ip) {
        long a = number(network.ip());
        long b = number(ip);
        if (a < 0 || b < 0) {
            return false;
        }
        int prefix = Math.max(0, Math.min(32, network.prefix()));
        long mask = prefix == 0 ? 0 : (0xffffffffL << (32 - prefix)) & 0xffffffffL;
        return (a & mask) == (b & mask);
    }

    private static long number(String ip) {
        var match = IPV4.matcher(ip);
        if (!match.matches()) {
            return -1;
        }
        long value = 0;
        for (int i = 1; i <= 4; i++) {
            int part = Integer.parseInt(match.group(i));
            if (part > 255) {
                return -1;
            }
            value = value << 8 | part;
        }
        return value;
    }

    static boolean ipv4(String text) {
        return number(text) >= 0;
    }

    public End me(boolean sideA) {
        return sideA ? a : b;
    }

    public End peer(boolean sideA) {
        return sideA ? b : a;
    }

    /**
     * The wg-quick conf of one side. The private key is not in it: the interface takes it from the key file beside
     * the conf once it is up.
     *
     * @param peerKey the other side's public key
     * @param made    when the bridge was made, ISO-8601
     */
    public String conf(boolean sideA, String peerKey, String made) {
        End me = me(sideA);
        End peer = peer(sideA);
        if (!KEY.matcher(peerKey).matches()) {
            throw new IllegalArgumentException("not a WireGuard public key");
        }
        checkHost(peer.address());
        return "# kubo bridge " + safe(me.name()) + " <-> " + safe(peer.name()) + "\n"
                + "# kubo peer=" + safe(peer.name()) + "\n"
                + "# kubo peer-tunnel=" + peer.tunnel() + "\n"
                + "# kubo offers=" + ports(me.offers()) + "\n"
                + "# kubo peer-offers=" + ports(peer.offers()) + "\n"
                + "# kubo made=" + safe(made) + "\n"
                + "[Interface]\n"
                + "Address = " + me.tunnel() + "/30\n"
                + "ListenPort = " + me.listen() + "\n"
                + "PostUp = wg set %i private-key /etc/wireguard/%i.key\n"
                + "PostUp = nft '" + nft(sideA) + "'\n"
                + "PostDown = nft delete table inet " + table() + "\n"
                + "\n"
                + "[Peer]\n"
                + "PublicKey = " + peerKey + "\n"
                + "Endpoint = " + peer.address() + ":" + peer.listen() + "\n"
                + "AllowedIPs = " + peer.tunnel() + "/32\n"
                + "PersistentKeepalive = 25\n";
    }

    /**
     * The firewall of one side, as one nftables line: the UDP port answers the other server's address only, and
     * through the bridge only the offered TCP ports, ping and replies come in. The table is made, emptied and filled
     * in one go, so bringing the bridge up again never doubles it. It goes in the conf's PostUp line rather than a
     * file: Ubuntu's AppArmor profile for wg-quick lets nft read no file of /etc/wireguard.
     */
    public String nft(boolean sideA) {
        End me = me(sideA);
        End peer = peer(sideA);
        String iface = "iifname \"" + iface() + "\" ";
        List<String> rules = new java.util.ArrayList<>();
        rules.add("type filter hook input priority -5");
        rules.add("policy accept");
        if (ipv4(peer.address())) {
            rules.add("udp dport " + me.listen() + " ip saddr != " + peer.address() + " drop");
            rules.add("meta nfproto ipv6 udp dport " + me.listen() + " drop");
        }
        rules.add(iface + "ct state established,related accept");
        rules.add(iface + "icmp type echo-request accept");
        if (!me.offers().isEmpty()) {
            rules.add(iface + "tcp dport { " + me.offers().stream().map(String::valueOf)
                    .collect(Collectors.joining(", ")) + " } accept");
        }
        rules.add(iface + "drop");
        return "table inet " + table() + "; delete table inet " + table() + "; table inet " + table()
                + " { chain input { " + String.join("; ", rules) + "; }; }";
    }

    /** The shell that writes one side's conf, checks its firewall parses, and says WRITTEN. */
    public String writeScript(boolean sideA, String peerKey, String made) {
        String conf = conf(sideA, peerKey, made);
        String dir = "/etc/wireguard/";
        return "umask 077\n"
                + "mkdir -p " + dir + " && chmod 700 " + dir + "\n"
                + "cat > " + dir + iface() + ".conf <<'KUBO_CONF'\n" + conf + "KUBO_CONF\n"
                + "chmod 600 " + dir + iface() + ".conf\n"
                + "if nft -c '" + nft(sideA) + "'; then kubo_tab WRITTEN " + iface() + "; fi\n"
                + "kubo_tab END\n";
    }

    static String ports(List<Integer> ports) {
        return ports.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    /** A name as the conf may hold it: letters, digits, dots, dashes and underscores. */
    static String safe(String text) {
        return text == null ? "" : text.replaceAll("[^A-Za-z0-9._:-]", "_");
    }

    private static void checkHost(String host) {
        if (!HOST.matcher(host).matches()) {
            throw new IllegalArgumentException("not a host: " + host);
        }
    }
}
