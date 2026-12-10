package com.kubo.links;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a server knows of Kubo's links: the ones its accounts made to other servers, and the accounts Kubo made on
 * it for other servers.
 *
 * @param me       the account the reading ran as
 * @param hostname this server's short name
 * @param root     true when it ran as root, so every account's links were read
 * @param out      the links going out of this server
 * @param in       the accounts other servers come in with
 * @param closed   folders of links that could not be opened: unknown, never "none"
 */
public record Links(String me, String hostname, boolean root, List<Link> out, List<Peer> in, List<String> closed) {

    public static final Links NONE = new Links("", "", false, List.of(), List.of(), List.of());

    public Links {
        out = List.copyOf(out);
        in = List.copyOf(in);
        closed = List.copyOf(closed);
    }

    /** The link of this name made by this account, or null. */
    public Link out(String name) {
        return out.stream().filter(link -> link.name().equals(name)).findFirst().orElse(null);
    }

    /** Reads what {@code kubo_read} printed. Lines it does not know are skipped. */
    public static Links parse(String output) {
        String me = "";
        String hostname = "";
        boolean root = false;
        Map<String, String> owners = new LinkedHashMap<>();
        Map<String, Map<String, List<String>>> fields = new LinkedHashMap<>();
        Map<String, String[]> keys = new LinkedHashMap<>();
        Map<String, List<String>> hostKeys = new LinkedHashMap<>();
        Set<String> named = new LinkedHashSet<>();
        Map<String, String[]> peers = new LinkedHashMap<>();
        Map<String, Map<String, List<String>>> peerFields = new LinkedHashMap<>();
        Set<String> peersClosed = new LinkedHashSet<>();
        List<String> closed = new ArrayList<>();
        for (String line : output.split("\n")) {
            String[] parts = line.replace("\r", "").split("\t", -1);
            switch (parts[0]) {
                case "ME" -> {
                    if (parts.length >= 4) {
                        me = parts[1];
                        hostname = parts[2];
                        root = parts[3].equals("0");
                    }
                }
                case "LINK" -> {
                    if (parts.length >= 3) {
                        owners.put(parts[1], parts[2]);
                    }
                }
                case "FIELD" -> {
                    if (parts.length >= 3) {
                        field(fields.computeIfAbsent(parts[1], dir -> new LinkedHashMap<>()), parts[2]);
                    }
                }
                case "KEY" -> {
                    if (parts.length >= 4) {
                        keys.put(parts[1], new String[]{parts[2], parts[3]});
                    }
                }
                case "HOSTKEY" -> {
                    if (parts.length >= 3) {
                        hostKeys.computeIfAbsent(parts[1], dir -> new ArrayList<>()).add(parts[2]);
                    }
                }
                case "NAMED" -> {
                    if (parts.length >= 2) {
                        named.add(parts[1]);
                    }
                }
                case "CLOSED" -> {
                    if (parts.length >= 2) {
                        closed.add(parts[1]);
                    }
                }
                case "PEER" -> {
                    if (parts.length >= 4) {
                        peers.put(parts[1], new String[]{parts[2], parts[3]});
                    }
                }
                case "PEERFIELD" -> {
                    if (parts.length >= 3) {
                        field(peerFields.computeIfAbsent(parts[1], account -> new LinkedHashMap<>()), parts[2]);
                    }
                }
                case "PEERCLOSED" -> {
                    if (parts.length >= 2) {
                        peersClosed.add(parts[1]);
                    }
                }
                default -> {
                }
            }
        }
        List<Link> out = new ArrayList<>();
        for (Map.Entry<String, String> entry : owners.entrySet()) {
            String dir = entry.getKey();
            Map<String, List<String>> values = fields.getOrDefault(dir, Map.of());
            String name = first(values, "name");
            String host = first(values, "host");
            if (name.isEmpty() || host.isEmpty()) {
                continue;
            }
            String[] key = keys.getOrDefault(dir, new String[]{"", ""});
            out.add(new Link(name, dir, entry.getValue(), host, port(first(values, "port")), first(values, "account"),
                    Access.of(first(values, "access")), values.getOrDefault("path", List.of()),
                    instant(first(values, "made")), first(values, "seen"), key[0], key[1],
                    hostKeys.getOrDefault(dir, List.of()), named.contains(entry.getValue())));
        }
        List<Peer> in = new ArrayList<>();
        for (Map.Entry<String, String[]> entry : peers.entrySet()) {
            String account = entry.getKey();
            Map<String, List<String>> values = peerFields.getOrDefault(account, Map.of());
            boolean shut = peersClosed.contains(account) || values.isEmpty();
            int running;
            try {
                running = Integer.parseInt(entry.getValue()[1].strip());
            } catch (NumberFormatException unreadable) {
                running = 0;
            }
            in.add(new Peer(account, entry.getValue()[0], running, shut,
                    shut ? null : Access.of(first(values, "access")), values.getOrDefault("path", List.of()),
                    first(values, "address"), first(values, "key"), instant(first(values, "made"))));
        }
        return new Links(me, hostname, root, out, in, closed);
    }

    private static void field(Map<String, List<String>> into, String line) {
        int equals = line.indexOf('=');
        if (equals <= 0) {
            return;
        }
        into.computeIfAbsent(line.substring(0, equals), key -> new ArrayList<>()).add(line.substring(equals + 1));
    }

    private static String first(Map<String, List<String>> values, String key) {
        List<String> found = values.get(key);
        return found == null || found.isEmpty() ? "" : found.get(0).strip();
    }

    private static int port(String value) {
        try {
            int port = Integer.parseInt(value);
            return port > 0 && port < 65536 ? port : 22;
        } catch (NumberFormatException unreadable) {
            return 22;
        }
    }

    private static Instant instant(String value) {
        try {
            return value.isEmpty() ? null : Instant.parse(value);
        } catch (DateTimeParseException unreadable) {
            return null;
        }
    }
}
