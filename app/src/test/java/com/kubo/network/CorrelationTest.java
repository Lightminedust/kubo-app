package com.kubo.network;

import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.PmApp;
import com.kubo.model.network.Risk;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Vhost;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The engine that turns four separate readings into one chain: firewall, domain, port, process.
 */
class CorrelationTest {

    private static ListeningSocket socket(String address, int port, String process, int pid) {
        return new ListeningSocket(new ListeningPort(Protocol.TCP, address, port, process), pid);
    }

    private static Firewall active(String rules) {
        return FirewallCommands.parseUfw("Status: active\n" + rules);
    }

    @Test
    void aPidThatBelongsToPm2IsNamedAfterItsApplication() {
        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("127.0.0.1", 3000, "node", 1234)),
                List.of(new PmApp("gemmie-api", 0, 1234, "online", 2.5, 1024, 0, 3)),
                List.of(), List.of(), active("[ 1] 22/tcp ALLOW IN    Anywhere"));

        ServiceOwner owner = endpoints.get(0).owner();
        assertEquals(ServiceOwner.Kind.PM2, owner.kind());
        assertEquals("gemmie-api", owner.label());
        assertEquals("gemmie-api", owner.handle());
        assertTrue(owner.isManaged());
    }

    @Test
    void aProcessAnApplicationStartedIsThatApplication() {
        // One that runs on several processors: PM2 itself holds the port, whatever its version.
        PmApp web = new PmApp("shop-web", 1, 3001, "online", 2.5, 1024, 0, 0, true, 3080);
        List<Endpoint> endpoints = NetworkService.correlate(List.of(socket("0.0.0.0", 3080, "PM2 v5.4.3: God", 900)),
                List.of(web), List.of(), List.of(), active(""));
        assertEquals(ServiceOwner.Kind.PM2, endpoints.get(0).owner().kind());
        assertEquals("shop-web", endpoints.get(0).owner().handle(), "what restarts it is its name, not the pid of PM2");
    }

    @Test
    void aPortPm2HoldsForNobodyInParticularIsNamedPm2() {
        PmApp web = new PmApp("shop-web", 1, 3001, "online", 2.5, 1024, 0, 0, true, 0);
        PmApp admin = new PmApp("shop-admin", 2, 3002, "online", 2.5, 1024, 0, 0, true, 0);
        ServiceOwner owner = NetworkService.correlate(List.of(socket("0.0.0.0", 3080, "PM2 v5.4.3: God", 900)),
                List.of(web, admin), List.of(), List.of(), active("")).get(0).owner();
        assertEquals("pm2", owner.label());
        assertFalse(owner.isManaged());
    }

    @Test
    void aPublishedContainerPortIsNamedAfterItsContainer() {
        DockerContainer container = new DockerContainer("abc123", "gemmie-redis", "redis:7", ContainerState.RUNNING,
                Health.NONE, "Up", "", "", List.of(PortMapping.published("0.0.0.0", 6379, 6379, "tcp")), null);

        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("0.0.0.0", 6379, "docker-proxy", 900)),
                List.of(), List.of(container), List.of(), active(""));

        ServiceOwner owner = endpoints.get(0).owner();
        assertEquals(ServiceOwner.Kind.DOCKER, owner.kind());
        assertEquals("gemmie-redis", owner.label());
        assertEquals("redis:7", owner.detail());
        assertEquals("abc123", owner.handle());
    }

    @Test
    void aPortDockerPublishesEverywhereIsOpenWhateverUfwSays() {
        DockerContainer mongo = new DockerContainer("m1", "mongo", "mongo:7", ContainerState.RUNNING, Health.NONE,
                "Up", "", "", List.of(PortMapping.published("0.0.0.0", 27017, 27017, "tcp")), null);
        DockerContainer redis = new DockerContainer("r1", "redis", "redis:7", ContainerState.RUNNING, Health.NONE,
                "Up", "", "", List.of(PortMapping.published("127.0.0.1", 6379, 6379, "tcp")), null);
        Firewall denies = active("[ 1] 27017                      DENY IN     Anywhere");

        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("0.0.0.0", 27017, "docker-proxy", 900), socket("127.0.0.1", 6379, "docker-proxy", 901),
                        socket("0.0.0.0", 5432, "postgres", 902)),
                List.of(), List.of(mongo, redis), List.of(), denies);

        Endpoint published = endpoints.stream().filter(e -> e.port() == 27017).findFirst().orElseThrow();
        assertEquals(Endpoint.Reach.OPEN, published.reach());
        assertTrue(published.pastTheFirewall());
        assertEquals(Risk.Level.ALERT, Risk.of(published).orElseThrow().level());
        assertTrue(Risk.of(published).orElseThrow().detail().contains("Docker"));
        // Published on loopback only, it stays on the server; a plain daemon keeps the firewall in front of it.
        assertEquals(Endpoint.Reach.ISOLATED, endpoints.stream().filter(e -> e.port() == 6379).findFirst()
                .orElseThrow().reach());
        assertEquals(Endpoint.Reach.SHIELDED, endpoints.stream().filter(e -> e.port() == 5432).findFirst()
                .orElseThrow().reach());
    }

    @Test
    @DisplayName("a port Docker's proxy holds is open past the firewall even when no container could be named")
    void aPortDockerPublishesIsOpenEvenWithoutItsContainer() {
        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("0.0.0.0", 6379, "docker-proxy", 900), socket("127.0.0.1", 8080, "docker-proxy", 901)),
                List.of(), List.of(), List.of(), active("[ 1] 22                         ALLOW IN    Anywhere"));
        assertEquals(Endpoint.Reach.OPEN, endpoints.get(0).reach());
        assertTrue(endpoints.get(0).pastTheFirewall());
        assertEquals(Risk.Level.ALERT, Risk.of(endpoints.get(0)).orElseThrow().level());
        assertEquals(Endpoint.Reach.ISOLATED, endpoints.get(1).reach());

        List<Endpoint> both = NetworkService.correlate(List.of(socket("0.0.0.0", 6379, "docker-proxy", 900),
                socket("[::]", 6379, "docker-proxy", 902)), List.of(), List.of(), List.of(), Firewall.absent());
        assertEquals(2, both.size());
        assertEquals(1, NetworkService.risksOf(both).size(), "IPv4 and IPv6 of one port are one worry");
    }

    @Test
    void listeningIsCountedOnceForTheWholeScreen() {
        Firewall firewall = active("[ 1] 22/tcp                     ALLOW IN    Anywhere");
        List<Endpoint> endpoints = NetworkService.correlate(List.of(
                socket("0.0.0.0", 22, "sshd", 812), socket("[::]", 22, "sshd", 812),
                socket("127.0.0.53", 53, "systemd-resolve", 500),
                new ListeningSocket(new ListeningPort(Protocol.UDP, "127.0.0.53", 53, "systemd-resolve"), 500),
                socket("127.0.0.1", 3000, "node", 1), socket("172.17.0.1", 3000, "node", 1)),
                List.of(), List.of(), List.of(), firewall);

        List<Endpoint> listening = new com.kubo.model.network.NetworkMap(firewall, List.of(), endpoints, List.of(),
                List.of(), List.of()).listening();

        // ssh once for both families; 53 twice, TCP and UDP; 3000 twice, on loopback and on a Docker bridge.
        assertEquals(5, listening.size());
    }

    @Test
    void anOrdinaryDaemonKeepsItsOwnName() {
        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("0.0.0.0", 22, "sshd", 812)),
                List.of(), List.of(), List.of(), active(""));

        assertEquals(ServiceOwner.Kind.SYSTEM, endpoints.get(0).owner().kind());
        assertEquals("sshd", endpoints.get(0).owner().label());
        assertFalse(endpoints.get(0).owner().isManaged());
    }

    @Test
    void aSocketWithoutAProcessSaysSoRatherThanGuessing() {
        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("0.0.0.0", 5432, "", ListeningSocket.UNKNOWN_PID)),
                List.of(), List.of(), List.of(), active(""));

        assertEquals(ServiceOwner.Kind.UNKNOWN, endpoints.get(0).owner().kind());
    }

    @Test
    void aDomainIsTiedToThePortItForwardsTo() {
        Vhost vhost = new Vhost(List.of("gemmie.rw"), List.of(443), true,
                List.of(NetworkCommands.target("http://127.0.0.1:3000")), "/etc/ssl/cert.pem", "");

        List<Endpoint> endpoints = NetworkService.correlate(
                List.of(socket("127.0.0.1", 3000, "node", 1234), socket("127.0.0.1", 4000, "node", 5678)),
                List.of(), List.of(), List.of(vhost), active(""));

        assertTrue(endpoints.get(0).isBehindNginx());
        assertEquals("gemmie.rw", endpoints.get(0).servedBy().get(0).title());
        assertFalse(endpoints.get(1).isBehindNginx());
    }

    @Test
    void reachTellsIsolatedFromShieldedFromOpen() {
        Firewall firewall = active("""
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 27017                      DENY IN     Anywhere
                """);

        assertEquals(Endpoint.Reach.ISOLATED, Endpoint.reachOf(socket("127.0.0.1", 3000, "node", 1), firewall));
        assertEquals(Endpoint.Reach.PRIVATE, Endpoint.reachOf(socket("172.17.0.1", 5000, "x", 1), firewall));
        assertEquals(Endpoint.Reach.OPEN, Endpoint.reachOf(socket("0.0.0.0", 22, "sshd", 1), firewall));
        assertEquals(Endpoint.Reach.SHIELDED, Endpoint.reachOf(socket("0.0.0.0", 27017, "mongod", 1), firewall));
        // A port with no rule at all is shielded by UFW's default deny.
        assertEquals(Endpoint.Reach.SHIELDED, Endpoint.reachOf(socket("0.0.0.0", 9999, "x", 1), firewall));
    }

    @Test
    void anExposedDatabaseIsAnAlertAndAnIsolatedOneIsNot() {
        Firewall off = FirewallCommands.parseUfw("Status: inactive");

        Endpoint exposed = NetworkService.correlate(
                List.of(socket("0.0.0.0", 27017, "mongod", 700)), List.of(), List.of(), List.of(), off).get(0);
        Endpoint isolated = NetworkService.correlate(
                List.of(socket("127.0.0.1", 27017, "mongod", 700)), List.of(), List.of(), List.of(), off).get(0);

        Risk risk = Risk.of(exposed).orElseThrow();
        assertEquals(Risk.Level.ALERT, risk.level());
        assertTrue(risk.title().contains("MongoDB"));
        assertTrue(Risk.of(isolated).isEmpty());
    }

    @Test
    void aWebPortOpenToTheWorldIsNormalAndRaisesNothing() {
        Firewall firewall = active("[ 1] 80,443/tcp ALLOW IN    Anywhere");

        Endpoint web = NetworkService.correlate(
                List.of(socket("0.0.0.0", 443, "nginx", 999)), List.of(), List.of(), List.of(), firewall).get(0);

        assertTrue(web.isOpenToTheWorld());
        assertTrue(Risk.of(web).isEmpty());
    }

    @Test
    void aShieldedDatabaseRaisesNothingEvenThoughItBindsEverything() {
        Firewall firewall = active("[ 1] 22/tcp ALLOW IN    Anywhere");

        Endpoint shielded = NetworkService.correlate(
                List.of(socket("0.0.0.0", 6379, "redis-server", 800)),
                List.of(), List.of(), List.of(), firewall).get(0);

        assertEquals(Endpoint.Reach.SHIELDED, shielded.reach());
        assertTrue(Risk.of(shielded).isEmpty());
    }

    @Test
    void aKnownMinerOrABackdoorPortIsAnAlertEvenWhenOnlyTheServerReachesIt() {
        Firewall off = FirewallCommands.parseUfw("Status: inactive");

        Endpoint miner = NetworkService.correlate(
                List.of(socket("127.0.0.1", 9000, "kdevtmpfsi", 6662)), List.of(), List.of(), List.of(), off).get(0);
        Endpoint shell = NetworkService.correlate(
                List.of(socket("0.0.0.0", 4444, "nc", 71)), List.of(), List.of(), List.of(), off).get(0);
        Endpoint app = NetworkService.correlate(
                List.of(socket("0.0.0.0", 3000, "node", 72)), List.of(), List.of(), List.of(), off).get(0);

        assertEquals(Risk.Level.ALERT, Risk.of(miner).orElseThrow().level());
        assertTrue(Risk.alarming(miner));
        assertTrue(Risk.of(shell).orElseThrow().detail().contains("4444"));
        assertTrue(Risk.alarming(shell));
        assertFalse(Risk.alarming(app));
        assertEquals(Risk.Level.NOTE, Risk.of(app).orElseThrow().level());
    }
}
