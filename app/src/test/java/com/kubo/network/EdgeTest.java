package com.kubo.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Link;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.Risk;
import com.kubo.model.network.Route;
import com.kubo.model.server.ListeningPort;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

class EdgeTest {

    private static Identity on(String... addresses) {
        List<Link.Address> all = new ArrayList<>();
        for (String one : addresses) {
            int slash = one.indexOf('/');
            all.add(new Link.Address(one.substring(0, slash), Integer.parseInt(one.substring(slash + 1)),
                    one.contains(":")));
        }
        return new Identity(List.of(new Link("lo", "UNKNOWN", "", 65536, List.of(new Link.Address("127.0.0.1", 8, false))),
                new Link("eth0", "UP", "", 1500, all),
                new Link("tailscale0", "UNKNOWN", "", 1280, List.of(new Link.Address("100.101.7.4", 32, false))),
                new Link("wg0", "UNKNOWN", "", 1420, List.of(new Link.Address("10.8.0.1", 24, false)))),
                List.of(new Route("default", "192.168.1.1", "eth0", "", 100)), Resolvers.none(), "");
    }

    @Test
    void aServerOfTheHouseIsNotOnTheInternet() {
        Identity home = on("192.168.1.20/24", "2001:db8:1:2::20/64");
        assertTrue(Edge.behindARouter(home, "192.168.1.12", "Dell Inc."));
        assertTrue(Edge.behindARouter(home, "2001:db8:1:2::99", ""), "a neighbour, whatever its address looks like");
        assertEquals("192.168.1.0/24", Edge.lanOf(home));
        assertEquals("10.4.0.0/14", Edge.lanOf(on("10.7.3.9/14")));
    }

    @Test
    void whatIsNotSureIsLeftOnTheInternet() {
        assertFalse(Edge.behindARouter(on("203.0.113.9/24"), "192.168.1.12", ""), "it has an address of its own");
        assertFalse(Edge.behindARouter(on("10.0.0.5/24"), "198.51.100.7", ""), "the session came from outside");
        assertFalse(Edge.behindARouter(on("10.0.0.5/24"), "10.0.0.9", "Amazon EC2\nt3.small"),
                "rented, its public address translated whole");
        assertFalse(Edge.behindARouter(on("10.0.0.5/24"), "", ""), "nothing said where the session came from");
    }

    @Test
    void theAddressesTailscaleGivesAreNobodysOnTheInternet() {
        assertEquals(ListeningPort.Exposure.INTERNAL, ListeningPort.exposureOf("100.64.0.1"));
        assertEquals(ListeningPort.Exposure.INTERNAL, ListeningPort.exposureOf("100.127.255.254"));
        assertEquals(ListeningPort.Exposure.PUBLIC, ListeningPort.exposureOf("100.63.0.1"));
        assertEquals(ListeningPort.Exposure.PUBLIC, ListeningPort.exposureOf("100.128.0.1"));
    }

    private static Endpoint open(int port) {
        ListeningSocket socket = new ListeningSocket(new ListeningPort(ListeningPort.Protocol.TCP, "0.0.0.0", port,
                "redis-server"), 7);
        return new Endpoint(socket, null, List.of(), Endpoint.reachOf(socket, Firewall.absent()));
    }

    @Test
    void behindARouterAPortIsOpenToTheHouseUntilSomebodyCameThrough() {
        Edge edge = EdgeCommands.parse("@@maker\nDell Inc.\n@@end\n", on("192.168.1.20/24"), "192.168.1.12");
        assertEquals("192.168.1.1", edge.router());
        Endpoint redis = edge.judge(open(6379));
        assertEquals(Endpoint.Reach.LAN, redis.reach());
        assertFalse(redis.isOpenToTheWorld());
        assertEquals(Risk.Level.NOTE, Risk.of(redis).orElseThrow().level());
        assertTrue(Risk.of(edge.judge(open(8096))).isEmpty(), "ordinary at home");
        Endpoint came = edge.with(Set.of(6379)).judge(open(6379));
        assertEquals(Endpoint.Reach.OPEN, came.reach());
        assertEquals(Risk.Level.ALERT, Risk.of(came).orElseThrow().level());
        assertEquals(Endpoint.Reach.OPEN, Edge.OPEN.judge(open(6379)).reach());
    }

    @Test
    void theNamesOfACloudflareTunnelAreReadFromItsFile() {
        Edge edge = EdgeCommands.parse("""
                @@cloudflared
                run
                file
                  - hostname: films.example.com
                    service: http://localhost:8096
                  - service: ssh://192.168.1.20:22
                    hostname: "ssh.example.com"
                  - hostname: photos.example.com   # the album
                    service: http://immich:2283/api
                  - service: http_status:404
                @@end
                """, on("192.168.1.20/24"), "192.168.1.12");
        assertEquals(1, edge.tunnels().size());
        assertEquals(List.of(new Edge.Passage("films.example.com", "", 8096), new Edge.Passage("ssh.example.com", "", 22),
                new Edge.Passage("photos.example.com", "immich", 2283)), edge.tunnels().get(0).passages());
        assertEquals("immich:2283", edge.tunnels().get(0).passages().get(2).to());
    }

    @Test
    void andFromItsLogWhenTheyAreKeptByCloudflare() {
        Edge edge = EdgeCommands.parse("""
                @@cloudflared
                run
                log
                \\"hostname\\":\\"films.example.com
                \\"service\\":\\"https://localhost
                \\"hostname\\":\\"home.example.com
                \\"service\\":\\"http://192.168.1.31:8123
                \\"service\\":\\"http_status:404
                @@end
                """, on("192.168.1.20/24"), "192.168.1.12");
        assertEquals(List.of(new Edge.Passage("films.example.com", "", 443),
                new Edge.Passage("home.example.com", "192.168.1.31", 8123)), edge.tunnels().get(0).passages());
    }

    @Test
    void aTunnelThatDoesNotSayWhatItPublishesIsStillSaidToRun() {
        Edge edge = EdgeCommands.parse("@@cloudflared\nrun\n@@ngrok\nrun\n@@others\nfrpc\n@@end\n",
                on("192.168.1.20/24"), "192.168.1.12");
        assertEquals(List.of("cloudflare", "ngrok", "frpc"), edge.tunnels().stream().map(Edge.Tunnel::by).toList());
        assertTrue(edge.tunnels().stream().noneMatch(Edge.Tunnel::told));
        assertTrue(EdgeCommands.parse("@@cloudflared\n@@ngrok\n@@others\n@@end\n", on("10.0.0.5/24"), "")
                .tunnels().isEmpty());
    }

    @Test
    void aTunnelThatReachesNobodyIsCut() {
        String file = "file\n  - hostname: films.example.com\n    service: http://127.0.0.1:8096\n";
        Identity home = on("192.168.1.20/24");
        Edge cut = EdgeCommands.parse("@@cloudflared\nrun\n" + file + "ready 0\n@@end\n", home, "192.168.1.12");
        assertTrue(cut.tunnels().get(0).cut());
        assertEquals("films.example.com", cut.tunnels().get(0).passages().get(0).host(), "what it would publish is known");
        assertTrue(cut.cut(cut.tunnels().get(0).passages().get(0)));
        // Connected, silent about it, or two of them and one still holds: none of these is said to be cut.
        for (String well : List.of(file + "ready 4\n", file, file + "ready 0\nrun\nready 2\n", file + "ready 0\nrun\n")) {
            assertFalse(EdgeCommands.parse("@@cloudflared\nrun\n" + well + "@@end\n", home, "").tunnels().get(0).cut(), well);
        }
    }

    @Test
    void tailscaleTurnedOffIsNoWayIn() {
        String serve = "@@serve\n{\"Web\":{\"nas.home.lab:443\":{\"Handlers\":{\"/\":{\"Proxy\":\"http://127.0.0.1:3000\"}}}},"
                + "\"AllowFunnel\":{\"nas.home.lab:443\":true}}\n@@end\n";
        Identity home = on("192.168.1.20/24");
        for (String state : List.of("Stopped", "NeedsLogin", "NoState", "Starting")) {
            Edge off = EdgeCommands.parse("@@tailscale\n  \"BackendState\": \"" + state + "\",\n" + serve, home, "");
            assertTrue(off.privates().stream().noneMatch(one -> one.maker() == Edge.Maker.TAILSCALE), state);
            assertTrue(off.tunnels().isEmpty(), "what it had opened to everybody is closed too");
        }
        // Its program does not answer this account: the interface is there, and that is all that is said.
        Edge mute = EdgeCommands.parse("@@tailscale\n@@serve\n@@end\n", home, "");
        assertEquals("", mute.privates().stream().filter(one -> one.maker() == Edge.Maker.TAILSCALE).findFirst()
                .orElseThrow().name());
    }

    /** As Tailscale 1.104 printed it. */
    @Test
    void whatTailscaleServesWithoutTlsOpensWithoutTls() {
        Edge edge = EdgeCommands.parse("""
                @@tailscale
                  "BackendState": "Running",
                    "DNSName": "nas.home.lab.",
                @@serve
                {
                  "TCP": {"80": {"HTTP": true}},
                  "Web": {"nas.home.lab:80": {"Handlers": {"/": {"Proxy": "http://127.0.0.1:3000"}}}}
                }
                @@end
                """, on("192.168.1.20/24"), "");
        assertEquals("http://nas.home.lab", edge.privates().get(0).serves().get(0).url());
        assertEquals(3000, edge.privates().get(0).serves().get(0).port());
    }

    @Test
    void tailscaleSaysItsNameWhatItServesAndWhatItOpensToEverybody() {
        Edge edge = EdgeCommands.parse("""
                @@wireguard
                wg0
                @@tailscale
                  "BackendState": "Running",
                    "DNSName": "mini.tail1a2b3.ts.net.",
                    "DNSName": "other.tail1a2b3.ts.net.",
                @@serve
                {
                  "TCP": {"443": {"HTTPS": true}, "8443": {"HTTPS": true}},
                  "Web": {
                    "mini.tail1a2b3.ts.net:443": {"Handlers": {"/": {"Proxy": "http://127.0.0.1:3000"}}},
                    "mini.tail1a2b3.ts.net:8443": {"Handlers": {"/hook": {"Proxy": "http://127.0.0.1:9000"}}}
                  },
                  "AllowFunnel": {"mini.tail1a2b3.ts.net:8443": true}
                }
                @@ngrok
                run
                "public_url":"https://a1b2.ngrok-free.app
                "addr":"http://localhost:8080
                @@end
                """, on("192.168.1.20/24"), "192.168.1.12");
        assertEquals(List.of(Edge.Maker.TAILSCALE, Edge.Maker.WIREGUARD),
                edge.privates().stream().map(Edge.Private::maker).toList());
        assertEquals("mini.tail1a2b3.ts.net", edge.privates().get(0).name());
        assertEquals(List.of(new Edge.Passage("mini.tail1a2b3.ts.net", "", 3000)), edge.privates().get(0).serves());
        assertEquals(new Edge.Passage("mini.tail1a2b3.ts.net:8443/hook", "", 9000),
                edge.tunnels().get(0).passages().get(0));
        assertEquals("tailscale funnel", edge.tunnels().get(0).by());
        assertEquals(new Edge.Passage("a1b2.ngrok-free.app", "", 8080), edge.tunnels().get(1).passages().get(0));
    }

    @Test
    void theScriptNeverPrintsACommandLineNorAWholeFile() {
        assertFalse(EdgeCommands.READ.contains("ps -"), "a tunnel's secret is often on its command line");
        for (String line : EdgeCommands.READ.split("\\R")) {
            assertFalse(line.strip().startsWith("cat ") && !line.contains("/sys/"), line);
            if (line.contains("cmdline")) {
                assertTrue(line.contains("--config") || line.contains("--metrics"), line);
            }
            if (line.contains("environ") || line.contains(".Config.Env")) {
                assertTrue(line.contains("sed -n 's/^TUNNEL_METRICS=//p'"), line);
            }
        }
    }
}
