package com.kubo.connection;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The network this computer goes through to reach a server. Its own routing table says it: nothing is sent, so a
 * server that is off has its road too.
 *
 * @param kind    what that network is
 * @param net     its addresses, such as "192.168.1.0/24", or empty when they are not known
 * @param name    what a private network is called, such as "tailscale", or empty
 * @param own     this computer's address on it, or empty
 * @param address where the server's name leads, or empty when it leads nowhere
 */
public record Road(Kind kind, String net, String name, String own, String address) {

    public enum Kind {
        INTERNET,
        /** The network this computer is plugged in: its house, its office. */
        HOUSE,
        /** A private network laid over another for its members: Tailscale, WireGuard, a VPN. */
        MEMBERS,
        /** Inside this computer: the network of its virtual machines, or itself. */
        INSIDE,
        /** A private address, on a network this computer is not on. */
        ELSEWHERE,
        /** No address is known: the name leads nowhere, or was not looked up yet. */
        UNKNOWN
    }

    /** Nobody looked yet. */
    public static final Road UNKNOWN = new Road(Kind.UNKNOWN, "", "", "", "");

    /** A network card of this computer. */
    record Card(String name, String words, List<Seat> seats) {
    }

    /** An address of this computer, and how much of it names the network it is on. */
    record Seat(InetAddress own, int prefix) {

        boolean holds(InetAddress other) {
            byte[] mine = own.getAddress();
            byte[] its = other.getAddress();
            if (mine.length != its.length) {
                return false;
            }
            for (int bit = 0; bit < prefix; bit++) {
                int mask = 0x80 >> (bit % 8);
                if ((mine[bit / 8] & mask) != (its[bit / 8] & mask)) {
                    return false;
                }
            }
            return true;
        }

        /** "192.168.1.0/24". */
        String net() {
            byte[] first = own.getAddress();
            for (int bit = prefix; bit < first.length * 8; bit++) {
                first[bit / 8] &= (byte) ~(0x80 >> (bit % 8));
            }
            try {
                return plain(InetAddress.getByAddress(first)) + "/" + prefix;
            } catch (UnknownHostException impossible) {
                return "";
            }
        }
    }

    private static final InetAddress FAR = literal(1, 1, 1, 1);
    private static volatile Map<String, Road> pretended = Map.of();

    /** Where a host stands. Its name may have to be looked up: not for the thread that draws. */
    public static Road to(String host) {
        Road said = pretended.get(host);
        if (said != null) {
            return said;
        }
        InetAddress to;
        try {
            to = first(InetAddress.getAllByName(host));
        } catch (UnknownHostException | SecurityException nowhere) {
            return UNKNOWN;
        }
        InetAddress own = from(to);
        InetAddress out = from(FAR);
        Card card = card(own);
        return of(to, own, card, card != null && out != null && card.seats().stream()
                .anyMatch(seat -> seat.own().equals(out)));
    }

    /** The network this computer is plugged in: the one of cable or of air that leads outside, or {@link #UNKNOWN} when it is on none. */
    public static Road house() {
        InetAddress out = from(FAR);
        List<Card> real = cards().stream().filter(one -> member(one, null).isEmpty()).sorted(java.util.Comparator.comparing((Card one) -> one.seats()
                .stream().noneMatch(seat -> seat.own().equals(out)))).toList();
        for (Card card : real) {
            for (Seat seat : card.seats()) {
                if (seat.own() instanceof Inet4Address && seat.own().isSiteLocalAddress() && (seat.own().equals(out) || !inside(card))) {
                    return new Road(Kind.HOUSE, seat.net(), "", plain(seat.own()), "");
                }
            }
        }
        return UNKNOWN;
    }

    /** What this computer's networks look like now: another text once it moved to another one. */
    public static String seats() {
        StringBuilder all = new StringBuilder();
        for (Card card : cards()) {
            for (Seat seat : card.seats()) {
                all.append(card.name()).append(' ').append(plain(seat.own())).append('/').append(seat.prefix())
                        .append('\n');
            }
        }
        return all.toString();
    }

    /** Only for the previews and the filmed demonstrations: where these hosts are said to be. */
    public static void pretend(Map<String, Road> roads) {
        pretended = Map.copyOf(roads);
    }

    /** What was said of a host by {@link #pretend}, or null. */
    public static Road pretended(String host) {
        return pretended.get(host);
    }

    /**
     * @param own  the address this computer leaves from to go there, or null when it cannot
     * @param card the card that address is on, or null
     * @param out  true when the same card leads to the internet
     */
    static Road of(InetAddress to, InetAddress own, Card card, boolean out) {
        String address = plain(to);
        String me = own == null ? "" : plain(own);
        if (to.isLoopbackAddress() || to.equals(own)) {
            return new Road(Kind.INSIDE, "", "", me, address);
        }
        Seat seat = card == null ? null : card.seats().stream().filter(one -> one.holds(to)).findFirst().orElse(null);
        boolean apart = apart(to);
        String member = card == null ? "" : member(card, own);
        if (!member.isEmpty() && (apart || seat != null)) {
            String net = seat != null && seat.prefix() < to.getAddress().length * 8 ? seat.net() : "";
            return new Road(Kind.MEMBERS, net, member, me, address);
        }
        if (seat != null) {
            // The card that leads out is a real one, whatever drives it: a virtual switch can be laid over it.
            return new Road(inside(card) && !out ? Kind.INSIDE : Kind.HOUSE, seat.net(), "", me, address);
        }
        return new Road(apart ? Kind.ELSEWHERE : Kind.INTERNET, "", "", me, address);
    }

    /** The address this computer would leave from to go there. Joining a datagram socket asks the system, no more. */
    private static InetAddress from(InetAddress to) {
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.connect(new InetSocketAddress(to, 9));
            InetAddress own = socket.getLocalAddress();
            return own == null || own.isAnyLocalAddress() ? null : own;
        } catch (IOException | RuntimeException noWay) {
            return null;
        }
    }

    private static Card card(InetAddress own) {
        return own == null ? null : cards().stream().filter(card -> card.seats().stream()
                .anyMatch(seat -> seat.own().equals(own))).findFirst().orElse(null);
    }

    private static List<Card> cards() {
        List<Card> all = new ArrayList<>();
        try {
            for (NetworkInterface one : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                List<Seat> seats = new ArrayList<>();
                for (InterfaceAddress address : one.getInterfaceAddresses()) {
                    if (address != null && address.getAddress() != null) {
                        seats.add(new Seat(address.getAddress(), address.getNetworkPrefixLength()));
                    }
                }
                if (!seats.isEmpty() && one.isUp()) {
                    all.add(new Card(one.getName(), one.getDisplayName() == null ? "" : one.getDisplayName(), seats));
                }
            }
        } catch (SocketException unread) {
            // No card is known: the roads that need one stay unsaid.
        }
        return all;
    }

    /** What makes a private network of a card, or empty for one of cable, of air or of virtual machines. */
    static String member(Card card, InetAddress own) {
        String name = card.name().toLowerCase(Locale.ROOT);
        String words = card.words().toLowerCase(Locale.ROOT) + " " + name;
        if (words.contains("netbird") || name.matches("wt\\d+")) {
            return "netbird";
        }
        if (words.contains("zerotier") || name.matches("zt[a-z0-9]{6,}")) {
            return "zerotier";
        }
        if (words.contains("tailscale") || own != null && shared(own) && name.startsWith("utun")) {
            return "tailscale";
        }
        if (words.contains("wireguard") || words.contains("wintun") || name.matches("wg[-\\w]*")) {
            return "wireguard";
        }
        if (words.contains("openvpn") || words.contains("tap-windows") || words.contains("vpn")
                || words.contains("anyconnect") || words.contains("fortinet") || words.contains("pangp")
                || name.matches("(tun|tap|utun|ppp)\\d+")) {
            return "vpn";
        }
        return "";
    }

    /** A card made for the virtual machines or the containers of this computer. */
    static boolean inside(Card card) {
        String name = card.name().toLowerCase(Locale.ROOT);
        String words = card.words().toLowerCase(Locale.ROOT);
        return words.contains("hyper-v") || words.contains("virtualbox") || words.contains("vmware")
                || words.contains("vmnet") || words.contains("parallels") || words.contains("wsl")
                || name.matches("(vboxnet|vmnet|virbr|docker|br-|mpqemubr|mpbr|lxdbr|incusbr|podman|cni|bridge1\\d\\d)"
                        + ".*");
    }

    /** An address no route of the internet leads to. */
    static boolean apart(InetAddress address) {
        byte[] raw = address.getAddress();
        if (address instanceof Inet6Address) {
            return address.isLinkLocalAddress() || address.isSiteLocalAddress() || (raw[0] & 0xfe) == 0xfc;
        }
        return address.isSiteLocalAddress() || address.isLinkLocalAddress() || shared(address);
    }

    /** 100.64.0.0/10, which nobody owns: Tailscale and its like give their members addresses there. */
    private static boolean shared(InetAddress address) {
        byte[] raw = address.getAddress();
        return raw.length == 4 && (raw[0] & 0xff) == 100 && (raw[1] & 0xc0) == 64;
    }

    private static InetAddress first(InetAddress[] all) {
        for (InetAddress one : all) {
            if (one instanceof Inet4Address) {
                return one;
            }
        }
        return all[0];
    }

    /** An address without the interface Java writes after it. */
    private static String plain(InetAddress address) {
        return address.getHostAddress().replaceFirst("%.*$", "");
    }

    private static InetAddress literal(int... parts) {
        byte[] raw = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            raw[i] = (byte) parts[i];
        }
        try {
            return InetAddress.getByAddress(raw);
        } catch (UnknownHostException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
