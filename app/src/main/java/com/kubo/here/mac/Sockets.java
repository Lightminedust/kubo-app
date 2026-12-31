package com.kubo.here.mac;

import com.kubo.here.system.Card;
import com.kubo.here.system.Hole;
import com.kubo.here.system.Way;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What the {@code netstat} and the {@code lsof} of a Mac say. */
final class Sockets {

    private static final Pattern LINK = Pattern.compile("^(\\S+?)\\*?\\s+\\d+\\s+<Link#\\d+>\\s+(.*)$");
    private static final Pattern ENDS = Pattern.compile("(\\S+?)(?:->(\\S+))?(?: \\(.*\\))?");

    private Sockets() {
    }

    /** Who holds each socket, by its protocol and its two ends: only those this account may look at are said. */
    static Map<String, Long> holders(String said) {
        Map<String, Long> all = new HashMap<>();
        long pid = 0;
        String protocol = "";
        for (String line : said.split("\n")) {
            if (line.isEmpty()) {
                continue;
            }
            String value = line.substring(1);
            switch (line.charAt(0)) {
                case 'p' -> pid = Mac.whole(value);
                case 'P' -> protocol = value;
                case 'n' -> {
                    Matcher ends = ENDS.matcher(value);
                    if (ends.matches()) {
                        all.putIfAbsent(protocol + " " + ends.group(1) + " " + (ends.group(2) == null ? "" : ends.group(2)), pid);
                    }
                }
                default -> {
                    // What it says of itself each time.
                }
            }
        }
        return all;
    }

    /** An end as netstat writes it, {@code 127.0.0.1.631}, in two. */
    private static String[] cut(String end) {
        int dot = end.lastIndexOf('.');
        return dot < 0 ? new String[]{end, "*"} : new String[]{end.substring(0, dot), end.substring(dot + 1)};
    }

    private static String named(String address, String port) {
        return (address.indexOf(':') >= 0 ? "[" + address + "]" : address) + ":" + port;
    }

    static List<Hole> read(String said, Map<String, Long> by) {
        List<Hole> all = new ArrayList<>();
        for (String line : said.split("\n")) {
            String[] part = line.strip().split("\\s+");
            boolean tcp = part[0].startsWith("tcp");
            if (part.length < 5 || !tcp && !part[0].startsWith("udp")) {
                continue;
            }
            String[] here = cut(part[3]);
            String[] there = cut(part[4]);
            if (!here[1].matches("\\d+")) {
                continue;
            }
            String state = !tcp ? there[1].equals("*") ? "UNCONN" : "ESTAB" : part.length > 5 ? state(part[5]) : "UNCONN";
            boolean open = there[1].equals("*");
            String protocol = tcp ? "TCP " : "UDP ";
            Long pid = by.get(protocol + named(here[0], here[1]) + " " + (open ? "" : named(there[0], there[1])));
            // Without its own card in the name, which lsof says another way.
            pid = pid != null ? pid : by.get(protocol + named(here[0].replaceFirst("%.*", ""), here[1]) + " " + (open ? "" : named(there[0].replaceFirst("%.*", ""), there[1])));
            String every = part[0].endsWith("6") ? "::" : "0.0.0.0";
            all.add(new Hole(tcp, state, here[0].equals("*") ? every : here[0].replaceFirst("%.*", ""), Integer.parseInt(here[1]),
                    open ? "*" : there[0].replaceFirst("%.*", ""), open ? 0 : (int) Mac.whole(there[1]), pid == null ? 0 : pid));
        }
        return all;
    }

    private static String state(String said) {
        return switch (said) {
            case "LISTEN" -> "LISTEN";
            case "TIME_WAIT" -> "TIME-WAIT";
            case "CLOSE_WAIT" -> "CLOSE-WAIT";
            case "SYN_SENT" -> "SYN-SENT";
            case "SYN_RCVD", "SYN_RECEIVED" -> "SYN-RECV";
            case "FIN_WAIT_1" -> "FIN-WAIT-1";
            case "FIN_WAIT_2" -> "FIN-WAIT-2";
            case "LAST_ACK" -> "LAST-ACK";
            case "CLOSING" -> "CLOSING";
            case "CLOSED" -> "UNCONN";
            default -> "ESTAB";
        };
    }

    /** What went through each card: packets, faults and bytes in, then the same out. */
    static Map<String, long[]> counters(String said) {
        Map<String, long[]> all = new HashMap<>();
        for (String line : said.split("\n")) {
            Matcher one = LINK.matcher(line);
            if (!one.matches()) {
                continue;
            }
            // Some have no address of their own: what is counted is read from the end.
            String[] part = one.group(2).strip().split("\\s+");
            int from = part.length - 7;
            if (from < 0) {
                continue;
            }
            long[] n = new long[6];
            for (int i = 0; i < 6; i++) {
                n[i] = Mac.whole(part[from + i]);
            }
            all.putIfAbsent(one.group(1), n);
        }
        return all;
    }

    static List<Way> ways(String said, List<Card> cards) {
        Map<String, Card> named = new HashMap<>();
        cards.forEach(card -> named.put(card.name(), card));
        List<Way> all = new ArrayList<>();
        for (String line : said.split("\n")) {
            String[] part = line.strip().split("\\s+");
            Card card = null;
            for (int i = 3; i < part.length && card == null; i++) {
                card = named.get(part[i]);
            }
            if (card == null || card.loopback()) {
                continue;
            }
            boolean six = part[1].indexOf(':') >= 0 && !part[1].matches("([0-9a-f]{1,2}:){5}[0-9a-f]{1,2}");
            String to = part[0].equals("default") ? "default" : network(part[0]);
            if (to == null) {
                continue;
            }
            String as = card.addresses().stream().filter(one -> one.indexOf(':') < 0).findFirst().orElse("").replaceFirst("/.*", "");
            all.add(new Way(to, part[1].matches("[\\d.]+") || six ? part[1].replaceFirst("%.*", "") : "", card.name(), six ? "" : as, 0));
        }
        all.sort(Comparator.comparing((Way one) -> !one.to().equals("default")));
        return all;
    }

    /** A network as it writes them, without what ends in nothing: {@code 192.168.1}, {@code 172.17/16}; null for one computer or a crowd. */
    static String network(String said) {
        Matcher one = Pattern.compile("(\\d+(?:\\.\\d+){0,3})(?:/(\\d+))?").matcher(said);
        if (!one.matches()) {
            return null;
        }
        int given = one.group(1).split("\\.").length;
        int bits = one.group(2) != null ? Integer.parseInt(one.group(2)) : given * 8;
        int first = Integer.parseInt(one.group(1).split("\\.")[0]);
        return bits >= 32 || first == 127 || first >= 224 ? null : one.group(1) + ".0".repeat(4 - given) + "/" + bits;
    }
}
