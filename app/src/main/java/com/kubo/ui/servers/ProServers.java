package com.kubo.ui.servers;

import com.kubo.bridge.BridgeRead;
import com.kubo.connection.Road;
import com.kubo.connection.SavedSession;
import com.kubo.model.server.DiskPartition;
import com.kubo.monitor.Serving;
import com.kubo.monitor.Vitals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Made up servers of people whose trade it is, for the previews and the tests: one that does everything by itself, and
 * the many of a company, each with its own work. Documentation addresses only.
 */
final class ProServers {

    private static final long GIB = 1L << 30;

    /**
     * @param programs what answers there, as {@link #serving} takes it
     */
    record One(String name, String host, String os, double cpu, int cores, int memory, double taken, String mount,
               int disk, double full, List<String> failed, boolean reboot, int updates, List<String> programs) {

        Vitals vitals() {
            long used = (long) (disk * GIB * full);
            return new Vitals(name, os, cpu, cores, cpu * cores * 1.1, memory * GIB, (long) (memory * GIB * (1 - taken)),
                    new DiskPartition(mount, disk * GIB, used, disk * GIB - used), failed, reboot, updates,
                    86_400L * (12 + Math.floorMod(name.hashCode(), 300)));
        }

        Serving serving() {
            return ProServers.serving(programs);
        }

        double[] busy() {
            double[] all = new double[Lookout.HISTORY];
            int seed = Math.floorMod(name.hashCode(), 40);
            for (int i = 0; i < all.length; i++) {
                all[i] = Math.max(0.01, Math.min(1, cpu * (1 + 0.5 * Math.sin(i * 0.9 + seed) * Math.cos(i * 0.4
                        + seed * 2))));
            }
            return all;
        }

        double answers() {
            return 6 + Math.floorMod(name.hashCode(), 30);
        }
    }

    private ProServers() {
    }

    /** What answers on a server: "nginx 80 443", "redis 6379-" for a port only the server itself reaches. */
    static Serving serving(List<String> programs) {
        List<Serving.Program> all = new ArrayList<>();
        for (String one : programs) {
            String[] words = one.split(" ");
            boolean container = words[0].startsWith("+");
            all.add(new Serving.Program(container ? words[0].substring(1) : words[0].equals("?") ? "" : words[0],
                    container, Arrays.stream(words).skip(1).map(port -> new Serving.Port(Integer.parseInt(
                    port.replace("-", "")), port.endsWith("-"))).toList()));
        }
        return new Serving(all);
    }

    /** Mail, a proxy before a dozen applications and as many containers, their bases, and what measures them. */
    static final List<String> EVERYTHING = List.of("vsftpd 21", "ssh 22", "postfix 25 465 587", "named 53 953-",
            "nginx 80 443", "dovecot 110 143 993 995 4190", "grafana-server 3000", "coturn 3478 5349",
            "systemd-resolved 5355 53-", "+keycloak 8443", "prometheus-node-exporter 9100", "alertmanager 9094 9093-",
            "+portainer 9443", "zabbix-agent 10050", "rabbitmq-server 4369 25672 5672- 15672-", "cups 631-",
            "node 3001- 3002- 3003- 3004- 3005- 3006- 3007- 3008- 3009- 3010- 3011- 3012-", "loki 3100- 9096-",
            "+gitea 3300- 2222", "mariadb 3306-", "+uptime-kuma 3400-", "+shop-web 4000-", "+shop-api 4001-",
            "+billing 4003-", "+crm 4004-", "+intranet 4005-", "+wiki 4006-", "+tickets 4007-", "+chat 4008-",
            "+calendar 4009-", "+registry 5000-", "postgresql 5432- 5433-", "+n8n 5678-", "redis-server 6379-",
            "pgbouncer 6432-", "+paperless 8010-", "+vaultwarden 8222-", "opendkim 8891-", "minio 9000- 9001-",
            "prometheus 9090-", "mysqld-exporter 9104-", "nginx-exporter 9113-", "blackbox-exporter 9115-",
            "redis-exporter 9121-", "postgres-exporter 9187-", "elasticsearch 9200- 9300-",
            "rspamd 11332- 11333- 11334-", "netdata 19999-", "+immich 2283-");

    /** The same as an account without root and without Docker sees it. */
    static final List<String> UNNAMED = List.of("vsftpd 21", "ssh 22", "postfix 25 465 587", "named 53 953-",
            "nginx 80 443", "dovecot 110 143 993 995 4190", "docker 8443 9443 2222 3300- 3400- 4000- 4001- 4003- 4004- "
                    + "4005- 4006- 4007- 4008- 4009- 5000- 5678- 8010- 8222- 2283-", "grafana-server 3000",
            "coturn 3478 5349", "systemd-resolved 5355 53-", "prometheus-node-exporter 9100",
            "alertmanager 9094 9093-", "zabbix-agent 10050", "rabbitmq-server 4369 25672 5672- 15672-", "cups 631-",
            "loki 3100- 9096-", "mariadb 3306-", "postgresql 5432- 5433-", "redis-server 6379-", "pgbouncer 6432-",
            "opendkim 8891-", "minio 9000- 9001-", "prometheus 9090-", "mysqld-exporter 9104-", "nginx-exporter 9113-",
            "blackbox-exporter 9115-", "redis-exporter 9121-", "postgres-exporter 9187-", "elasticsearch 9200- 9300-",
            "rspamd 11332- 11333- 11334-", "netdata 19999-",
            "? 3001- 3002- 3003- 3004- 3005- 3006- 3007- 3008- 3009- 3010- 3011- 3012-");

    static One everything() {
        return new One("prod-01", "203.0.113.10", "Debian GNU/Linux 13 (trixie)", 0.34, 32, 128, 0.71, "/srv", 1800,
                0.64, List.of(), true, 23, EVERYTHING);
    }

    private static One one(String name, int host, double cpu, int cores, int memory, double taken, int disk,
                           double full, String... programs) {
        List<String> all = new ArrayList<>(List.of("ssh 22", "prometheus-node-exporter 9100", "systemd-resolved 53-"));
        all.addAll(List.of(programs));
        return new One(name, "10.20.0." + host, "Debian GNU/Linux 12 (bookworm)", cpu, cores, memory, taken, "/", disk,
                full, List.of(), false, 0, all);
    }

    private static One ill(One one, List<String> failed, boolean reboot, int updates) {
        return new One(one.name(), one.host(), one.os(), one.cpu(), one.cores(), one.memory(), one.taken(), one.mount(),
                one.disk(), one.full(), failed, reboot, updates, one.programs());
    }

    /** The servers of a company: what lets in, what serves, what keeps, what watches. */
    static List<One> company() {
        List<One> all = new ArrayList<>(List.of(
                one("lb-01", 10, 0.12, 4, 8, 0.3, 40, 0.2, "haproxy 80 443 8404-", "keepalived 112-"),
                one("web-01", 21, 0.41, 8, 16, 0.55, 80, 0.4, "nginx 8080", "php8.3-fpm 9000-", "shop-web 4000-"),
                one("web-02", 22, 0.38, 8, 16, 0.52, 80, 0.4, "nginx 8080", "php8.3-fpm 9000-", "shop-web 4000-"),
                one("web-03", 23, 0.93, 8, 16, 0.88, 80, 0.42, "nginx 8080", "php8.3-fpm 9000-", "shop-web 4000-"),
                one("api-01", 31, 0.47, 16, 32, 0.6, 120, 0.51, "+orders 4001", "+billing 4002", "+stock 4003",
                        "+search 4004", "+mailer 4005", "+pdf 4006", "+auth 4007", "+files 4008", "+jobs 4009",
                        "+hooks 4010", "traefik 8000 8080-"),
                one("api-02", 32, 0.44, 16, 32, 0.58, 120, 0.5, "+orders 4001", "+billing 4002", "+stock 4003",
                        "+search 4004", "+mailer 4005", "+pdf 4006", "+auth 4007", "+files 4008", "+jobs 4009",
                        "+hooks 4010", "traefik 8000 8080-"),
                one("db-01", 41, 0.52, 32, 256, 0.79, 4000, 0.68, "postgresql 5432", "pgbouncer 6432",
                        "postgres-exporter 9187", "patroni 8008", "etcd 2379 2380"),
                one("db-02", 42, 0.18, 32, 256, 0.77, 4000, 0.68, "postgresql 5432", "pgbouncer 6432",
                        "postgres-exporter 9187", "patroni 8008", "etcd 2379 2380"),
                one("cache-01", 51, 0.09, 4, 64, 0.61, 40, 0.18, "redis-server 6379", "redis-sentinel 26379",
                        "redis-exporter 9121"),
                one("queue-01", 52, 0.22, 8, 32, 0.4, 200, 0.33, "rabbitmq-server 4369 5672 15672 15692 25672"),
                one("search-01", 53, 0.31, 16, 64, 0.83, 1000, 0.57, "elasticsearch 9200 9300", "kibana 5601"),
                one("mail-01", 61, 0.06, 4, 8, 0.44, 400, 0.72, "postfix 25 465 587", "dovecot 143 993 4190",
                        "rspamd 11332- 11333- 11334-", "redis-server 6379-", "nginx 80 443"),
                one("mon-01", 71, 0.27, 8, 32, 0.56, 1000, 0.91, "nginx 80 443", "grafana-server 3000-",
                        "prometheus 9090-", "alertmanager 9093- 9094-", "loki 3100-", "blackbox-exporter 9115-",
                        "tempo 3200-"),
                one("git-01", 81, 0.33, 8, 32, 0.74, 800, 0.59, "gitlab 80 443 8080- 8060- 8082- 8083- 8092- 8150- "
                        + "8151- 8154- 8155- 9090- 9093- 9100- 9121- 9168- 9187- 9229- 9236-"),
                one("ci-01", 82, 0.71, 16, 64, 0.49, 500, 0.63, "gitlab-runner 9252", "docker 2376-"),
                one("backup-01", 91, 0.03, 2, 4, 0.2, 12000, 0.77, "rsync 873", "restic-server 8000")));
        all.set(6, ill(all.get(6), List.of(), true, 14));
        all.set(9, ill(all.get(9), List.of("shovel.service", "logship.service"), false, 0));
        all.set(12, ill(all.get(12), List.of(), true, 41));
        return all;
    }

    /** What reading a server's own connections printed: who calls which of its ports. */
    static BridgeRead read(One one, Map<Integer, List<String>> callers) {
        List<String> lines = new ArrayList<>(List.of("NOW\t1765190000", "ME\t" + one.name(), "ROOT\tyes", "OS\t"
                + one.os(), "KERNEL\t6.1.0-27-amd64", "UPTIME\t3888000", "ROUTE\t10.20.0.1\teth0", "WG\tno", "NFT\tyes",
                "MODULE\tyes", "UFW\tactive", "PKG\tapt-get", "ADDR4\tlo\t127.0.0.1/8", "ADDR4\teth0\t" + one.host()
                        + "/24", "NET\tlo", "NET\teth0"));
        for (Serving.Program program : one.serving().programs()) {
            for (Serving.Port port : program.ports()) {
                lines.add("TCP\t" + port.number() + "\t" + (port.local() ? "127.0.0.1" : "0.0.0.0") + "\t"
                        + program.name());
            }
        }
        int far = 41_000;
        for (Map.Entry<Integer, List<String>> each : callers.entrySet()) {
            for (String caller : each.getValue()) {
                lines.add("EST\t" + one.host() + "\t" + each.getKey() + "\t" + caller + "\t" + far++);
            }
        }
        lines.add("END");
        return BridgeRead.parse(String.join("\n", lines));
    }

    /** Who calls whom in the company: the proxy its servers, these their bases, and what watches everybody. */
    static Map<String, Map<Integer, List<String>>> calls() {
        Map<String, Map<Integer, List<String>>> all = new LinkedHashMap<>();
        List<One> company = company();
        for (One one : company) {
            Map<Integer, List<String>> on = new LinkedHashMap<>();
            if (!one.name().equals("mon-01")) {
                on.put(9100, List.of("10.20.0.71"));
            }
            all.put(one.name(), on);
        }
        for (String web : List.of("web-01", "web-02", "web-03")) {
            all.get(web).put(8080, List.of("10.20.0.10", "10.20.0.10", "10.20.0.10"));
        }
        for (String api : List.of("api-01", "api-02")) {
            all.get(api).put(8000, List.of("10.20.0.21", "10.20.0.22", "10.20.0.23", "10.20.0.23"));
        }
        all.get("db-01").put(6432, List.of("10.20.0.31", "10.20.0.31", "10.20.0.32", "10.20.0.21", "10.20.0.22"));
        all.get("db-01").put(5432, List.of("10.20.0.42", "10.20.0.91"));
        all.get("cache-01").put(6379, List.of("10.20.0.21", "10.20.0.22", "10.20.0.23", "10.20.0.31", "10.20.0.32"));
        all.get("queue-01").put(5672, List.of("10.20.0.31", "10.20.0.32"));
        all.get("search-01").put(9200, List.of("10.20.0.31", "10.20.0.32"));
        return all;
    }

    /** The company's servers as saved on this computer. */
    static List<SavedSession> saved(List<One> all) {
        List<SavedSession> sessions = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            One one = all.get(i);
            sessions.add(new SavedSession(one.host(), "admin", one.host(), 22, SavedSession.Auth.PASSWORD, "", "",
                    1000 - i, "", one.name()));
        }
        return sessions;
    }

    /** A hosting company's many machines, each holding a few sites, in three places. */
    static List<One> many(int count) {
        List<One> all = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            String name = (i % 3 == 0 ? "par-" : i % 3 == 1 ? "fra-" : "ams-") + (i < 10 ? "0" : "") + i;
            One like = one(name, 100 + i, 0.05 + 0.011 * (i * 37 % 60), 4 + i % 4 * 4, 8 << i % 4, 0.3 + 0.01 * (i * 23
                    % 50), 80 * (1 + i % 5), 0.2 + 0.013 * (i * 17 % 50), "nginx 80 443", "php8.2-fpm 9000-",
                    "mariadb 3306-", "redis-server 6379-", "exim4 25-");
            all.add(i % 9 == 0 ? ill(like, List.of("certbot.service"), false, 0) : i % 7 == 0 ? ill(like, List.of(),
                    true, 12) : like);
        }
        return all;
    }

    /** The network each of them is reached through: a private one laid over the internet, or the internet itself. */
    static Map<String, Road> roads(List<One> all, boolean members) {
        Map<String, Road> roads = new LinkedHashMap<>();
        for (One one : all) {
            roads.put(one.host(), members ? new Road(Road.Kind.MEMBERS, "", "tailscale", "100.90.12.3", one.host())
                    : new Road(Road.Kind.INTERNET, "", "", "192.168.1.12", one.host()));
        }
        return roads;
    }
}
