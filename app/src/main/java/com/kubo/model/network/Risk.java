package com.kubo.model.network;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Something about the network that deserves the user's attention, worded plainly enough to act on.
 */
public record Risk(Level level, int port, String title, String detail) {

    public enum Level {
        /** Reachable from the internet and holding data or administration: act now. */
        ALERT,
        /** Worth knowing, but not necessarily wrong. */
        NOTE
    }

    /**
     * Ports whose services are never meant to face the internet. Exposing one of these usually means the service
     * was started without binding it to loopback.
     */
    private static final Map<Integer, String> SENSITIVE = Map.ofEntries(
            Map.entry(27017, "MongoDB"), Map.entry(27018, "MongoDB"),
            Map.entry(3306, "MySQL / MariaDB"), Map.entry(5432, "PostgreSQL"),
            Map.entry(6379, "Redis"), Map.entry(11211, "Memcached"),
            Map.entry(9200, "Elasticsearch"), Map.entry(9300, "Elasticsearch"),
            Map.entry(5672, "RabbitMQ"), Map.entry(15672, "RabbitMQ management"),
            Map.entry(2375, "Docker API, unencrypted"), Map.entry(2376, "Docker API"),
            Map.entry(9042, "Cassandra"), Map.entry(7474, "Neo4j"), Map.entry(8086, "InfluxDB"),
            Map.entry(5984, "CouchDB"), Map.entry(1433, "SQL Server"), Map.entry(1521, "Oracle"));

    /** Ports that shells left behind and attack tools listen on by default. Nothing ordinary waits there. */
    private static final Map<Integer, String> BACKDOOR_PORTS = Map.ofEntries(
            Map.entry(4444, "Metasploit's default"), Map.entry(1337, "a common backdoor port"),
            Map.entry(31337, "a common backdoor port"), Map.entry(12345, "NetBus"),
            Map.entry(6666, "a common botnet port"), Map.entry(6667, "IRC, used by botnets"));

    /** Names of malware seen on Linux servers, mostly miners that come in through an exposed service. */
    private static final java.util.Set<String> MALWARE = java.util.Set.of("kinsing", "kdevtmpfsi", "xmrig",
            "xmr-stak", "kthreaddi", "kworkerds", "dbused", "sysupdate", "networkservice", "tsunami", "mirai");

    public Risk {
        Objects.requireNonNull(level, "level");
        title = title == null ? "" : title;
        detail = detail == null ? "" : detail;
    }

    /**
     * Judges one endpoint. Returns nothing when there is nothing worth saying.
     */
    public static java.util.Optional<Risk> of(Endpoint endpoint) {
        int port = endpoint.port();
        String suspicion = suspicion(endpoint);
        if (!suspicion.isEmpty()) {
            String owner = endpoint.owner().label();
            return java.util.Optional.of(new Risk(Level.ALERT, port,
                    (owner.isBlank() ? "A process" : owner) + " listens on port " + port, suspicion + "."));
        }
        String service = SENSITIVE.get(port);
        if (endpoint.reach() == Endpoint.Reach.UNKNOWN && service != null) {
            return java.util.Optional.of(new Risk(Level.NOTE, port,
                    service + " listens on every interface on port " + port,
                    "Firewall needs root."));
        }
        if (endpoint.reach() == Endpoint.Reach.LAN && service != null) {
            return java.util.Optional.of(new Risk(Level.NOTE, port,
                    service + " is open to the local network on port " + port, ""));
        }
        if (!endpoint.isOpenToTheWorld()) {
            return java.util.Optional.empty();
        }
        if (service != null) {
            return java.util.Optional.of(new Risk(Level.ALERT, port,
                    service + " is open to the internet on port " + port,
                    endpoint.pastTheFirewall() ? "Published by Docker, past the firewall."
                            : "Bound to " + endpoint.socket().bindAddress() + ", no firewall rule."));
        }
        if (port == 22) {
            return java.util.Optional.of(new Risk(Level.NOTE, port,
                    "SSH is reachable from the internet",
                    ""));
        }
        if (port == 80 || port == 443 || port == 8080 || port == 8443) {
            return java.util.Optional.empty();
        }
        String owner = endpoint.owner().label();
        return java.util.Optional.of(new Risk(Level.NOTE, port,
                "Port " + port + " is open to the internet",
                endpoint.pastTheFirewall() ? owner + ", published by Docker past the firewall."
                        : (owner.isBlank() ? "A process" : owner) + " on every interface."));
    }

    /**
     * True when this port carries a service that should never face the internet.
     */
    public static boolean isSensitive(int port) {
        return SENSITIVE.containsKey(port);
    }

    /**
     * Why this listener looks like something nobody installed: a known malware name, or a port only backdoors use.
     * Empty when nothing about it is odd.
     */
    public static String suspicion(Endpoint endpoint) {
        String process = endpoint.socket().processName().toLowerCase(Locale.ROOT);
        if (MALWARE.contains(process)) {
            return "Known malware name";
        }
        String port = BACKDOOR_PORTS.get(endpoint.port());
        return port == null ? "" : "Port " + endpoint.port() + ", " + port;
    }

    /** True when this listener should be drawn as a danger: a service never meant for the internet, or a stranger. */
    public static boolean alarming(Endpoint endpoint) {
        return isSensitive(endpoint.port()) || !suspicion(endpoint).isEmpty();
    }

    public static String serviceOn(int port) {
        return SENSITIVE.getOrDefault(port, "");
    }

    public String label() {
        return level == Level.ALERT ? "ALERT" : "NOTE";
    }

    public String shortTitle() {
        return title.toUpperCase(Locale.ROOT);
    }
}
