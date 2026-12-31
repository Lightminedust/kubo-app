package com.kubo.ui.wiring;

import com.kubo.model.network.Firewall;
import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Ear;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Site;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.FirewallCommands;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Invented networks, for the previews and the tests of the editor. */
public final class WiringSample {

    private WiringSample() {
    }

    /** A shop behind a proxy, what it is watched with, and what the server runs itself. */
    public static Wiring shop() {
        return read(SHOP, "ufw");
    }

    /** The same with nothing that keeps anybody out. */
    public static Wiring bare() {
        return read(SHOP, "off");
    }

    /** The same behind firewalld, which has a zone for the networks of Docker. */
    public static Wiring zoned() {
        return read(SHOP, "firewalld");
    }

    /** One stack alone. */
    public static Wiring few() {
        return read("""
                net notes_default open 172.18.0.0/16 notes
                box notes uptime-kuma notes notes_default 3001:3001@world
                app sshd 22@world
                """, "ufw");
    }

    /** No container at all. */
    public static Wiring plain() {
        return read("""
                app sshd 22@world
                app nginx 80@world,443@world
                app postgres 5432@server
                app api 4000@server
                call nginx api 4000 6
                call api postgres 5432 4
                """, "ufw");
    }

    /** A server many people work on. */
    public static Wiring crowd() {
        return read(CROWD, "ufw");
    }

    private static final String SHOP = """
            net shop_front open 172.20.0.0/16 shop
            net shop_back closed 172.21.0.0/16 shop
            net metrics_default open 172.19.0.0/16 metrics
            net old_default open 172.22.0.0/16 old
            net bridge open 172.17.0.0/16
            box web nginx shop shop_front 443:443@world,80:80@world
            box api shop-api shop shop_front,shop_back 3000:3000@server
            box worker shop-worker shop shop_back -
            box db postgres shop shop_back 5432
            box cache redis shop shop_back 6379
            box grafana grafana metrics metrics_default 3000:3300@server
            box prometheus prometheus metrics metrics_default 9090
            box node-exporter node-exporter metrics metrics_default 9100
            box adminer adminer - bridge 8080:8088@world
            box sandbox alpine - - - off
            app sshd 22@world
            app nginx 8443@world,8081@server
            app postgres 5433@some:203.0.113.7
            app cockpit 9091@shut
            app mariadb 3306@server
            app exim4 25@server
            call web api 3000 8
            call api db 5432 5
            call api cache 6379 3
            call worker db 5432 2
            call worker cache 6379 0
            call grafana prometheus 9090 1
            call prometheus node-exporter 9100 1
            call nginx grafana 3000 1
            """;

    private static final String CROWD = """
            net edge open 172.20.0.0/16 edge
            net shop_front open 172.21.0.0/16 shop
            net shop_back closed 172.22.0.0/16 shop
            net billing_default open 172.23.0.0/16 billing
            net search_default open 172.24.0.0/16 search
            net metrics_default open 172.25.0.0/16 metrics
            net mail_default open 172.26.0.0/16 mail
            net ci_runners open 172.27.0.0/16 ci
            net files_default open 172.28.0.0/16 files
            net legacy_reporting_default closed 172.29.0.0/16 legacy
            net bridge open 172.17.0.0/16
            box traefik traefik edge edge 80:80@world,443:443@world,8080:8080@server
            box web shop-web shop edge,shop_front 3000
            box admin shop-admin shop edge,shop_front 3100
            box api shop-api shop shop_front,shop_back 4000
            box basket shop-basket shop shop_front,shop_back 4100
            box stock shop-stock shop shop_front,shop_back 4200
            box worker shop-worker shop shop_back -
            box scheduler shop-scheduler shop shop_back -
            box db postgres shop shop_back 5432
            box db-replica postgres shop shop_back 5432
            box cache redis shop shop_back 6379
            box queue rabbitmq shop shop_back 5672,15672:15672@server
            box billing billing-api billing edge,billing_default 5000
            box invoices billing-pdf billing billing_default 5100
            box billing-db mariadb billing billing_default 3306
            box search elasticsearch search search_default,shop_front 9200:9200@world
            box kibana kibana search search_default,edge 5601
            box indexer search-indexer search search_default,shop_back -
            box grafana grafana metrics metrics_default,edge 3000
            box prometheus prometheus metrics metrics_default 9090
            box alertmanager alertmanager metrics metrics_default 9093
            box node-exporter node-exporter metrics metrics_default 9100
            box cadvisor cadvisor metrics metrics_default 8080
            box loki loki metrics metrics_default 3100
            box promtail promtail metrics metrics_default 9080
            box postfix postfix mail mail_default 25:25@world,587:587@world
            box dovecot dovecot mail mail_default 993:993@world,143
            box rspamd rspamd mail mail_default 11334
            box webmail roundcube mail mail_default,edge 8000
            box runner-1 gitlab-runner ci ci_runners -
            box runner-2 gitlab-runner ci ci_runners -
            box runner-3 gitlab-runner ci ci_runners -
            box registry registry ci ci_runners,edge 5000
            box nextcloud nextcloud files files_default,edge 9000
            box nextcloud-db mariadb files files_default 3306
            box nextcloud-cache redis files files_default 6379
            box nextcloud-cron nextcloud files files_default -
            box quarterly-reporting-generator reports legacy legacy_reporting_default 7000
            box quarterly-reporting-database postgres legacy legacy_reporting_default 5432
            box portainer portainer - bridge 9000:9443@world
            box watchtower watchtower - bridge -
            app sshd 22@world
            app wireguard 51820@world
            app cockpit 9091@some:10.8.0.0/24
            app postgres 5433@some:203.0.113.7
            app mariadb 3306@shut
            app zabbix-agent 10050@shut
            app chronyd 323@server
            app exim4 26@server
            app redis 6380@server
            app php-fpm 9001@server
            call traefik web 3000 12
            call traefik admin 3100 1
            call traefik billing 5000 2
            call traefik kibana 5601 1
            call traefik grafana 3000 1
            call traefik webmail 8000 1
            call traefik registry 5000 1
            call traefik nextcloud 9000 3
            call web api 4000 9
            call admin api 4000 1
            call web basket 4100 2
            call basket stock 4200 1
            call api search 9200 3
            call api db 5432 9
            call api cache 6379 4
            call basket cache 6379 4
            call stock db 5432 2
            call worker db 5432 4
            call worker queue 5672 2
            call scheduler queue 5672 1
            call db-replica db 5432 1
            call billing billing-db 3306 2
            call billing invoices 5100 0
            call invoices billing-db 3306 1
            call kibana search 9200 1
            call indexer search 9200 1
            call indexer db 5432 1
            call grafana prometheus 9090 1
            call grafana loki 3100 1
            call prometheus alertmanager 9093 1
            call prometheus node-exporter 9100 1
            call prometheus cadvisor 8080 1
            call promtail loki 3100 1
            call webmail dovecot 143 1
            call postfix rspamd 11334 1
            call dovecot postfix 25 0
            call runner-1 registry 5000 1
            call runner-2 registry 5000 1
            call runner-3 registry 5000 1
            call nextcloud nextcloud-db 3306 2
            call nextcloud nextcloud-cache 6379 2
            call nextcloud-cron nextcloud-db 3306 1
            call quarterly-reporting-generator quarterly-reporting-database 5432 1
            """;

    /** One line for each: a network, a container, a program of the server, somebody who calls somebody. */
    public static Wiring read(String text, String wall) {
        List<Net> nets = new ArrayList<>();
        List<Node> nodes = new ArrayList<>();
        List<Call> calls = new ArrayList<>();
        List<String> taken = new ArrayList<>();
        List<String> ports = new ArrayList<>();
        int pid = 1000;
        for (String line : text.strip().split("\\R")) {
            String[] its = line.strip().split("\\s+");
            switch (its[0]) {
                case "net" -> {
                    String stack = its.length > 4 ? its[4] : "";
                    Map<String, String> labels = stack.isEmpty() ? Map.of() : Map.of("com.docker.compose.project", stack,
                            "com.docker.compose.network", its[1].startsWith(stack + "_") ? its[1].substring(stack.length() + 1) : its[1]);
                    String gate = its[3].replaceFirst("\\.0/\\d+$", ".1");
                    nets.add(new Net(its[1], its[2].equals("closed"), its[3], gate, new Net.Made("id-" + its[1], "bridge", "local", false,
                            false, its[1].equals("bridge") ? "docker0" : "br-" + Integer.toHexString(its[1].hashCode()),
                            List.of(new Net.Range(its[3], gate, "", Map.of())), Map.of(), labels)));
                    taken.add(its[3]);
                }
                case "box" -> {
                    String stack = its[3].equals("-") ? "" : its[3];
                    List<String> on = its[4].equals("-") ? List.of() : List.of(its[4].split(","));
                    boolean runs = its.length < 7;
                    int number = nodes.size() + 2;
                    List<Node.Seat> seats = on.stream().map(net -> new Node.Seat(net, runs ? address(nets, net, number) : "", "", false, List.of()))
                            .toList();
                    List<Door> doors = doors(its[5], false);
                    doors.stream().filter(Door::published).forEach(door -> ports.add(door.outside() + "/tcp"));
                    nodes.add(new Node(its[1], Node.Kind.CONTAINER, its[2], stack, its[1], List.of(new Node.Body("c" + number,
                            stack.isEmpty() ? its[1] : stack + "-" + its[1] + "-1", runs ? pid++ : 0, seats,
                            on.isEmpty() || on.get(0).equals(Net.USUAL) ? "" : on.get(0))), "", on, doors, runs));
                }
                case "app" -> {
                    List<String> all = wall.equals("firewalld") ? nets.stream().map(Net::name).toList() : List.of();
                    List<Door> doors = doors(its[2], true).stream().map(door -> door.within() ? door : door.nets(all)).toList();
                    doors.forEach(door -> ports.add(door.port() + "/tcp"));
                    nodes.add(new Node(its[1], Node.Kind.PROGRAM, its[1], "", its[1], List.of(), "", List.of(), doors, true));
                }
                case "call" -> calls.add(new Call(its[1], its[2], Integer.parseInt(its[3]), Integer.parseInt(its[4]), false));
                default -> throw new IllegalArgumentException(line);
            }
        }
        taken.add("203.0.113.0/24");
        return new Wiring(nets, nodes, calls, new Site(wall(wall, nets, nodes), "203.0.113.50", 22, List.of("10.8.0.1/24"), taken, ports, true, true,
                false));
    }

    private static Firewall wall(String kind, List<Net> nets, List<Node> nodes) {
        return switch (kind) {
            case "ufw" -> Firewall.of(Firewall.Kind.UFW, Firewall.State.ACTIVE);
            case "firewalld" -> zones(nets, nodes);
            default -> Firewall.absent();
        };
    }

    /** As firewalld prints them: the networks of Docker come to every port, everybody else to those that are open. */
    private static Firewall zones(List<Net> nets, List<Node> nodes) {
        String bridges = String.join(" ", nets.stream().map(net -> net.made().bridge()).toList());
        List<String> ports = new ArrayList<>();
        List<String> rich = new ArrayList<>();
        nodes.stream().filter(node -> !node.container()).flatMap(node -> node.doors().stream()).filter(door -> !door.within()).forEach(door -> {
            if (door.who() == Who.WORLD) {
                ports.add(door.port() + "/tcp");
            }
            door.from().forEach(from -> rich.add("rule family=\"ipv4\" source address=\"" + from + "\" port port=\"" + door.port()
                    + "\" protocol=\"tcp\" accept"));
        });
        return FirewallCommands.parseFirewalld("default via 203.0.113.1 dev eth0\n@links " + bridges + " eth0 lo\n@default public\nrunning\n---\n"
                + zone("docker (active)", "ACCEPT", bridges, List.of(), List.of())
                + zone("public (default, active)", "default", "eth0", ports, rich));
    }

    private static String zone(String name, String target, String links, List<String> ports, List<String> rich) {
        return name + "\n  target: " + target + "\n  interfaces: " + links + "\n  sources: \n  services: \n  ports: " + String.join(" ", ports)
                + "\n  forward-ports: \n  rich rules: \n" + String.join("", rich.stream().map(rule -> "\t" + rule + "\n").toList()) + "\n";
    }

    private static String address(List<Net> nets, String net, int number) {
        return nets.stream().filter(one -> one.name().equals(net)).findFirst().orElseThrow().range().replaceFirst("\\.0/\\d+$", "." + number);
    }

    /** 8080:3000@world: the port inside, the one of the server that leads to it, and who comes. */
    private static List<Door> doors(String text, boolean program) {
        List<Door> all = new ArrayList<>();
        for (String one : text.equals("-") ? new String[]{} : text.split(",")) {
            String[] half = one.split("@");
            String[] number = half[0].split(":");
            int port = Integer.parseInt(number[0]);
            int outside = program ? port : number.length > 1 ? Integer.parseInt(number[1]) : 0;
            String said = half.length > 1 ? half[1] : "nets";
            List<String> from = said.startsWith("some:") ? List.of(said.substring(5).split("\\+")) : List.of();
            Who who = switch (said.replaceFirst(":.*", "")) {
                case "world" -> Who.WORLD;
                case "some" -> Who.SOME;
                case "server" -> Who.SERVER;
                case "shut" -> Who.SHUT;
                default -> Who.NETS;
            };
            all.add(new Door(port, "tcp", outside, who, from, List.of(), program && who == Who.SERVER ? Ear.WITHIN : Ear.ANY));
        }
        return all;
    }
}
