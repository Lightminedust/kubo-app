package com.kubo.here.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Tool;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/** {@code ip}, as far as it only looks: the cards, their addresses and the ways out. */
public final class Ip implements Tool {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final Readings readings;

    public Ip(Readings readings) {
        this.readings = readings;
    }

    @Override
    public int run(Call call) throws IOException, InterruptedException {
        boolean json = false;
        boolean brief = false;
        boolean line = false;
        int family = 0;
        List<String> words = new ArrayList<>();
        for (String arg : call.args()) {
            switch (arg) {
                case "-j", "-json" -> json = true;
                case "-br", "-brief" -> brief = true;
                case "-o", "-oneline" -> line = true;
                case "-4" -> family = 4;
                case "-6" -> family = 6;
                default -> {
                    if (!arg.startsWith("-")) {
                        words.add(arg);
                    }
                }
            }
        }
        String about = words.isEmpty() ? "" : words.remove(0);
        String verb = words.isEmpty() ? "show" : words.get(0);
        if (!"show".startsWith(verb) && !"list".startsWith(verb) && !verb.equals("get") && !verb.equals("dev")) {
            return call.fail("Operation not permitted");
        }
        if (about.startsWith("a") || about.startsWith("l")) {
            return cards(call, about.startsWith("a"), words, json, brief, line, family);
        }
        if (about.startsWith("r")) {
            return ways(call, words, json, family);
        }
        // Neighbours and rules: not told by every system.
        if (json) {
            call.line("[]");
        }
        return 0;
    }

    private static String after(List<String> words, String word) {
        int at = words.indexOf(word);
        return at >= 0 && at + 1 < words.size() ? words.get(at + 1) : "";
    }

    /** One word, for what cuts its lines at the spaces. */
    private static String word(String name) {
        return name.replace(' ', '_');
    }

    private int cards(Call call, boolean addresses, List<String> words, boolean json, boolean brief, boolean line, int family)
            throws IOException, InterruptedException {
        String dev = after(words, "dev");
        String type = after(words, "type");
        String only = words.size() == 2 && !words.contains("dev") && !words.contains("type") && !words.get(1).equals("up") ? words.get(1) : dev;
        List<Card> all = new ArrayList<>();
        for (Card card : readings.cards()) {
            if ((only.isEmpty() || word(card.name()).equals(word(only)) || card.name().equals(only)) && (type.isEmpty() || kind(card).equals(type))) {
                all.add(card);
            }
        }
        if (all.isEmpty() && !only.isEmpty()) {
            return call.fail("Device \"" + only + "\" does not exist.");
        }
        if (json) {
            ArrayNode said = MAPPER.createArrayNode();
            for (Card card : all) {
                ObjectNode one = said.addObject();
                one.put("ifindex", card.index()).put("ifname", card.loopback() ? "lo" : Bytes.out(card.name())).put("mtu", card.mtu())
                        .put("operstate", state(card)).put("link_type", card.loopback() ? "loopback" : "ether").put("address", card.mac());
                if (addresses) {
                    ArrayNode its = one.putArray("addr_info");
                    for (String address : card.addresses()) {
                        boolean six = address.indexOf(':') >= 0;
                        if (family == 0 || (family == 6) == six) {
                            String[] part = address.split("/", 2);
                            its.addObject().put("family", six ? "inet6" : "inet").put("local", part[0]).put("prefixlen", Integer.parseInt(part[1]))
                                    .put("scope", scope(part[0])).put("label", Bytes.out(card.name()));
                        }
                    }
                }
            }
            call.line(Bytes.in(MAPPER.writeValueAsString(said)));
            return 0;
        }
        for (Card card : all) {
            String name = card.loopback() ? "lo" : word(card.name());
            List<String> its = card.addresses().stream().filter(one -> family == 0 || (family == 6) == (one.indexOf(':') >= 0)).toList();
            if (brief) {
                call.line(String.format("%-16s %-14s %s", name, state(card), addresses ? String.join(" ", its) : card.mac()));
                continue;
            }
            String head = card.index() + ": " + name + ": <" + (card.up() ? "UP,LOWER_UP" : "") + "> mtu " + card.mtu() + " state " + state(card);
            String link = "    link/" + (card.loopback() ? "loopback " : "ether ") + (card.mac().isEmpty() ? "00:00:00:00:00:00" : card.mac());
            if (!addresses) {
                call.line(line ? head + "\\" + link : head + "\n" + link);
                continue;
            }
            if (!line) {
                call.line(head + "\n" + link);
            }
            for (String address : its) {
                String said = "    " + (address.indexOf(':') >= 0 ? "inet6 " : "inet ") + address + " scope " + scope(address) + " " + name;
                call.line(line ? card.index() + ": " + name + said : said);
            }
        }
        return 0;
    }

    private static String kind(Card card) {
        String says = (card.name() + " " + card.says()).toLowerCase(java.util.Locale.ROOT);
        return says.contains("wireguard") ? "wireguard" : says.contains("hyper-v") || says.contains("bridge") ? "bridge" : "";
    }

    private static String state(Card card) {
        return card.loopback() ? "UNKNOWN" : card.up() ? "UP" : "DOWN";
    }

    private static String scope(String address) {
        return address.startsWith("127.") || address.startsWith("::1") ? "host" : address.toLowerCase(java.util.Locale.ROOT).startsWith("fe80:")
                || address.startsWith("169.254.") ? "link" : "global";
    }

    private int ways(Call call, List<String> words, boolean json, int family) throws IOException, InterruptedException {
        boolean first = words.contains("default");
        String dev = after(words, "dev");
        ArrayNode said = MAPPER.createArrayNode();
        for (Way way : readings.ways()) {
            boolean six = way.to().equals("default") ? way.gate().indexOf(':') >= 0 : way.to().indexOf(':') >= 0;
            if (six != (family == 6) || first && !way.to().equals("default") || !dev.isEmpty() && !word(way.card()).equals(word(dev))) {
                continue;
            }
            if (json) {
                ObjectNode one = said.addObject().put("dst", way.to());
                if (!way.gate().isEmpty()) {
                    one.put("gateway", way.gate());
                }
                one.put("dev", Bytes.out(way.card())).put("metric", way.cost());
                if (!way.as().isEmpty()) {
                    one.put("prefsrc", way.as());
                }
            } else {
                call.line(way.to() + (way.gate().isEmpty() ? "" : " via " + way.gate()) + " dev " + word(way.card()) + (way.gate().isEmpty() ? " scope link" : "")
                        + (way.as().isEmpty() ? "" : " src " + way.as()) + " metric " + way.cost());
            }
        }
        if (json) {
            call.line(Bytes.in(MAPPER.writeValueAsString(said)));
        }
        return 0;
    }

    /** The network of an address: {@code 192.168.1.20/24} is in {@code 192.168.1.0/24}. */
    public static String network(String address) {
        String[] part = address.split("/", 2);
        int bits = Integer.parseInt(part[1]);
        try {
            byte[] raw = InetAddress.getByName(part[0]).getAddress();
            for (int i = 0; i < raw.length; i++) {
                int kept = Math.max(0, Math.min(8, bits - 8 * i));
                raw[i] &= (byte) (0xff << 8 - kept);
            }
            return InetAddress.getByAddress(raw).getHostAddress() + "/" + bits;
        } catch (UnknownHostException odd) {
            return address;
        }
    }
}
