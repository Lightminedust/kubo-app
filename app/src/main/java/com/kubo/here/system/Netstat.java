package com.kubo.here.system;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What the {@code netstat -ano} of a Windows says, in whatever language it says it. */
public final class Netstat {

    private Netstat() {
    }

    public static List<Hole> read(String said) {
        List<Hole> all = new ArrayList<>();
        for (String line : said.split("\\r?\\n")) {
            String[] parts = line.strip().split("\\s+");
            boolean tcp = parts[0].equalsIgnoreCase("TCP");
            if (parts.length < 4 || !tcp && !parts[0].equalsIgnoreCase("UDP")) {
                continue;
            }
            int from = parts[1].lastIndexOf(':');
            int to = parts[2].lastIndexOf(':');
            if (from < 0 || to < 0) {
                continue;
            }
            try {
                int port = Integer.parseInt(parts[1].substring(from + 1));
                String far = parts[2].substring(to + 1);
                int farPort = far.equals("*") ? 0 : Integer.parseInt(far);
                long pid = Long.parseLong(parts[parts.length - 1]);
                // Whoever listens has nobody at the other end: that is said the same way everywhere.
                String state = !tcp ? "UNCONN" : farPort == 0 ? "LISTEN" : state(parts[3]);
                all.add(new Hole(tcp, state, bare(parts[1].substring(0, from)), port, farPort == 0 ? "*" : bare(parts[2].substring(0, to)), farPort, pid));
            } catch (NumberFormatException odd) {
                // A line of a title.
            }
        }
        return all;
    }

    private static String bare(String address) {
        return address.startsWith("[") ? address.substring(1, address.length() - 1) : address;
    }

    private static String state(String said) {
        return switch (said.toUpperCase(Locale.ROOT)) {
            case "TIME_WAIT", "WARTEND" -> "TIME-WAIT";
            case "CLOSE_WAIT", "SCHLIESSEN_WARTEN" -> "CLOSE-WAIT";
            case "SYN_SENT", "SYN_GESENDET" -> "SYN-SENT";
            case "SYN_RECEIVED", "SYN_RCVD", "SYN_EMPFANGEN" -> "SYN-RECV";
            case "FIN_WAIT_1", "FIN_WARTEN_1" -> "FIN-WAIT-1";
            case "FIN_WAIT_2", "FIN_WARTEN_2" -> "FIN-WAIT-2";
            case "LAST_ACK", "LETZTE_ACK" -> "LAST-ACK";
            case "CLOSING" -> "CLOSING";
            default -> "ESTAB";
        };
    }
}
