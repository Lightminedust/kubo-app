package com.kubo.bridge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One side of a WireGuard bridge Kubo made, as its server shows it: the conf Kubo wrote, and what the kernel says of
 * the interface once it is up.
 *
 * @param iface      wg-kuboN
 * @param meta       the "# kubo key=value" lines of the conf: peer, peer-tunnel, offers, peer-offers, made
 * @param address    this side's tunnel address with its mask, such as 10.200.0.1/30
 * @param listen     the UDP port it listens on
 * @param endpoint   where it sends to the other side, host:port
 * @param peerKey    the other side's public key, as written in the conf
 * @param enabled    what systemctl is-enabled says of wg-quick@iface
 * @param active     what systemctl is-active says
 * @param up         true when the interface exists
 * @param publicKey  this side's public key, read from the interface
 * @param handshake  the last handshake with the other side, in seconds since 1970; 0 for never
 * @param received   bytes received through it
 * @param sent       bytes sent through it
 * @param seen       where the other side was last heard from
 * @param guarded    true when Kubo's nftables file for it is there
 * @param ufwRules   the UFW rules Kubo added for it
 */
public record Bridge(String iface, Map<String, String> meta, String address, int listen, String endpoint,
                     String peerKey, String enabled, String active, boolean up, String publicKey, long handshake,
                     long received, long sent, String seen, boolean guarded, List<String> ufwRules) {

    /** How a bridge stands, from one side. */
    public enum State {
        /** Up, and the other side answered in the last three minutes. */
        LIVE,
        /** Up, but no answer lately, or never. */
        SILENT,
        /** The interface is not there. */
        DOWN
    }

    /** WireGuard renews keys every two minutes while traffic flows: past three, the other side is quiet. */
    public static final long QUIET_SECONDS = 180;

    public Bridge {
        meta = Map.copyOf(meta);
        ufwRules = List.copyOf(ufwRules);
    }

    public State state(long now) {
        if (!up) {
            return State.DOWN;
        }
        return handshake > 0 && now - handshake <= QUIET_SECONDS ? State.LIVE : State.SILENT;
    }

    /** The other server's name, as Kubo wrote it. */
    public String peer() {
        return meta.getOrDefault("peer", "");
    }

    /** This side's tunnel address, without its mask. */
    public String tunnel() {
        int slash = address.indexOf('/');
        return slash < 0 ? address : address.substring(0, slash);
    }

    /** The other side's tunnel address. */
    public String peerTunnel() {
        return meta.getOrDefault("peer-tunnel", "");
    }

    /** The TCP ports this side lets the other reach through the bridge. */
    public List<Integer> offers() {
        return ports(meta.get("offers"));
    }

    /** The TCP ports the other side lets this one reach. */
    public List<Integer> peerOffers() {
        return ports(meta.get("peer-offers"));
    }

    public String made() {
        return meta.getOrDefault("made", "");
    }

    /** The other side's address, without the port. */
    public String endpointHost() {
        int colon = endpoint.lastIndexOf(':');
        return colon < 0 ? endpoint : endpoint.substring(0, colon);
    }

    /** True when systemd brings it back at boot. */
    public boolean survivesReboot() {
        return enabled.equals("enabled");
    }

    /** Ports written as 5432,6379. */
    static List<Integer> ports(String written) {
        List<Integer> ports = new ArrayList<>();
        if (written == null || written.isBlank()) {
            return ports;
        }
        for (String one : written.split(",")) {
            try {
                int port = Integer.parseInt(one.strip());
                if (port > 0 && port < 65536 && !ports.contains(port)) {
                    ports.add(port);
                }
            } catch (NumberFormatException ignored) {
                // A port Kubo did not write is not one.
            }
        }
        return ports;
    }

    /** Gathers a bridge's records as the reading goes. */
    static final class Builder {
        private final String iface;
        private final Map<String, String> meta = new LinkedHashMap<>();
        private final List<String> ufw = new ArrayList<>();
        private String address = "";
        private int listen;
        private String endpoint = "";
        private String peerKey = "";
        private String enabled = "";
        private String active = "";
        private boolean up;
        private String publicKey = "";
        private long handshake;
        private long received;
        private long sent;
        private String seen = "";
        private boolean guarded;

        Builder(String iface) {
            this.iface = iface;
        }

        void take(String[] f) {
            switch (f[0]) {
                case "META" -> meta.put(BridgeRead.field(f, 2), BridgeRead.field(f, 3));
                case "ADDR" -> address = BridgeRead.field(f, 2);
                case "LISTEN" -> listen = (int) BridgeRead.number(f, 2);
                case "ENDPOINT" -> endpoint = BridgeRead.field(f, 2);
                case "PEERKEY" -> peerKey = BridgeRead.field(f, 2);
                case "ENABLED" -> enabled = BridgeRead.field(f, 2);
                case "ACTIVE" -> active = BridgeRead.field(f, 2);
                case "UP" -> up = true;
                case "PUBLIC" -> publicKey = BridgeRead.field(f, 2);
                case "HANDSHAKE" -> handshake = Math.max(handshake, BridgeRead.number(f, 3));
                case "TRANSFER" -> {
                    received += BridgeRead.number(f, 3);
                    sent += BridgeRead.number(f, 4);
                }
                case "SEEN" -> seen = BridgeRead.field(f, 3);
                case "GUARD" -> guarded = true;
                case "UFWRULE" -> ufw.add(BridgeRead.field(f, 2));
                default -> {
                    // Records of a newer Kubo are skipped.
                }
            }
        }

        Bridge build() {
            return new Bridge(iface, meta, address, listen, endpoint, peerKey, enabled, active, up, publicKey,
                    handshake, received, sent, seen, guarded, ufw);
        }
    }
}
