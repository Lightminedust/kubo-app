package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Way;
import org.junit.jupiter.api.Test;

import java.util.List;

/** The names proxies answer to, from the answer of a machine that runs Traefik and Caddy, and from files as written. */
class WayCommandsTest {

    private static Way way(List<Way> ways, String host) {
        return ways.stream().filter(one -> one.host().equals(host)).findFirst().orElseThrow();
    }

    /** One container as the server sends it. */
    private static String box(String id, String image, String ip, String ports, String labels) {
        return "{\"id\":\"" + id + "\",\"name\":\"/" + id + "\",\"image\":\"" + image + "\",\"service\":null,\"mode\":\"x\","
                + "\"ips\":[\"" + ip + "\",\"\"],\"ports\":{" + ports + "},\"labels\":[" + labels + "[]],\"env\":[\"\"]}\n";
    }

    private static String published(int inside, int outside) {
        return "\"" + inside + "/tcp\":[{\"HostIp\":\"0.0.0.0\",\"HostPort\":\"" + outside + "\"}]";
    }

    @Test
    void traefikLabelsAndACaddyfile() {
        List<Way> ways = WayCommands.parse(ComposeCommandsTest.recorded("ways.txt"));
        Way films = way(ways, "films.example.com");
        assertEquals("traefik", films.by());
        assertEquals("lab-media-web-1", films.container());
        assertEquals("https://films.example.com", films.url());
        Way notes = way(ways, "notes.example.com");
        assertEquals("lab-front-portal-1", notes.container());
        assertEquals("lab-front-caddy-1", notes.through());
        assertEquals("http://notes.example.com:8081", notes.url(), "caddy is published on another port");
        // A name picked out of a wildcard by a matcher.
        assertEquals("lab-front-portal-1", way(ways, "cache.home.example.com").container());
        assertEquals(3, ways.size());
    }

    @Test
    void nginxProxyManager() {
        String output = "@@own\n192.168.1.10 172.17.0.1 \n@@boxes\n"
                + box("jellyfin", "jellyfin/jellyfin", "172.18.0.5", published(8096, 8096), "")
                + box("npm", "jc21/nginx-proxy-manager:latest", "172.18.0.2", published(443, 443), "")
                + """
                @@manager npm
                server {
                  set $forward_scheme http;
                  set $server         "jellyfin";
                  set $port           8096;
                  listen 80;
                listen [::]:80;
                listen 443 ssl;
                  server_name films.example.com;
                x {
                }
                }
                server {
                  set $server         "192.168.1.10";
                  set $port           8096;
                  listen 80;
                  server_name tv.example.com;
                }
                server {
                  set $server         "192.168.1.44";
                  set $port           8123;
                  listen 80;
                  server_name maison.example.com;
                }
                @@end
                """;
        List<Way> ways = WayCommands.parse(output);
        assertEquals("jellyfin", way(ways, "films.example.com").container());
        assertTrue(way(ways, "films.example.com").secure());
        assertEquals("jellyfin", way(ways, "tv.example.com").container(), "by the server's own address and port");
        assertEquals("", way(ways, "maison.example.com").container(), "another machine of the house");
        assertEquals("192.168.1.44:8123", way(ways, "maison.example.com").target());
        assertEquals("nginx proxy manager", way(ways, "maison.example.com").by());
    }

    @Test
    void aProxyInAContainerDoesNotMeanTheServerByItsOwnLoopback() {
        String output = "@@own\n10.0.0.2 \n@@boxes\n"
                + box("app", "app", "172.18.0.5", published(80, 3000), "")
                + box("web", "nginx", "172.18.0.2", published(80, 80), "")
                + "@@nginx web\nserver {\nlisten 80;\nserver_name a.example.com;\nproxy_pass http://127.0.0.1:3000;\n}\n"
                + "@@nginx\nserver {\nlisten 80;\nserver_name b.example.com;\nproxy_pass http://127.0.0.1:3000;\n}\n@@end";
        List<Way> ways = WayCommands.parse(output);
        assertEquals("", way(ways, "a.example.com").container());
        assertEquals("app", way(ways, "b.example.com").container());
    }

    @Test
    void labelsOfAProxyThatDoesNotRunLeadNowhere() {
        String labels = "[\"traefik.http.routers.a.rule\",\"Host(`a.example.com`)\"],";
        assertTrue(WayCommands.parse("@@boxes\n" + box("app", "app", "172.18.0.5", "", labels) + "@@end").isEmpty());
        List<Way> ways = WayCommands.parse("@@boxes\n" + box("app", "app", "172.18.0.5", "", labels)
                + box("edge", "traefik:v3", "172.18.0.2", "", "") + "@@traefik edge\n@@end");
        assertEquals(List.of("a.example.com"), ways.stream().map(Way::host).toList());
    }

    @Test
    void rulesWithSeveralNames() {
        assertEquals(List.of("a.fr", "b.fr", "c.fr"), WayCommands.hosts(
                "Host(`a.fr`) || (Host(`b.fr`, `c.fr`) && PathPrefix(`/x`))"));
        assertEquals(List.of("a.fr", "b.fr"), WayCommands.hosts("Host:a.fr,b.fr"));
        assertTrue(WayCommands.hosts("HostRegexp(`.+`)").isEmpty());
        assertTrue(WayCommands.hosts("PathPrefix(`/api`)").isEmpty());
    }

    @Test
    void caddyByLabels() {
        String labels = "[\"caddy\",\"films.example.com\"],[\"caddy.reverse_proxy\",\"{{upstreams 8096}}\"],";
        Way way = WayCommands.parse("@@boxes\n" + box("films", "jellyfin", "172.18.0.5", "", labels)
                + box("caddy", "lucaslorentz/caddy-docker-proxy:2", "172.18.0.2", published(443, 443), "")
                + "@@caddy caddy\n@@end").get(0);
        assertEquals("films", way.container());
        assertEquals(8096, way.port());
        assertEquals("https://films.example.com", way.url());
    }

    @Test
    void aFileTraefikWatches() {
        List<Way> ways = WayCommands.parse("""
                @@boxes
                @@traefik
                http:
                  routers:
                    nas:
                      rule: "Host(`nas.example.com`)"
                      service: nas@file
                      tls:
                  services:
                    nas:
                      loadBalancer:
                        servers:
                          - url: "http://192.168.1.20:5000/"
                @@end
                """);
        assertEquals("192.168.1.20:5000", way(ways, "nas.example.com").target());
        assertTrue(way(ways, "nas.example.com").secure());
    }

    @Test
    void nginxPools() {
        Way way = WayCommands.parse("""
                @@own
                10.0.0.2
                @@boxes
                @@nginx
                upstream app {
                server 127.0.0.1:3000 weight=2;
                server 127.0.0.1:3001;
                }
                server {
                listen 443 ssl;
                server_name _ app.example.com www.example.com;
                x {
                proxy_pass http://app;
                }
                }
                @@end
                """).get(0);
        assertEquals("app.example.com", way.host());
        assertEquals("127.0.0.1:3000", way.target());
    }

    @Test
    void whatIsAskedNeverHoldsUsersNorKeys() {
        assertTrue(WayCommands.READ.contains("ne (index $p 2) \"middlewares\""));
        assertTrue(WayCommands.READ.contains("VIRTUAL_HOST"));
        assertTrue(!WayCommands.READ.contains("{{json .Config.Env}}") && !WayCommands.READ.contains("{{json .Config.Labels}}"));
    }
}
