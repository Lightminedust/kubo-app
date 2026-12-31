package com.kubo.network;

import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Link;
import com.kubo.model.network.Naming;
import com.kubo.model.network.PortNames;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.Route;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Turning the numbers into places.
 */
class NamingTest {

    private static final Identity MACHINE = new Identity(
            List.of(new Link("lo", "UNKNOWN", "", 65536,
                            List.of(new Link.Address("127.0.0.1", 8, false))),
                    new Link("eth0", "UP", "96:00:02:d1:4f:aa", 1500,
                            List.of(new Link.Address("203.0.113.10", 24, false))),
                    new Link("docker0", "UP", "02:42:1b:9c:11:02", 1500,
                            List.of(new Link.Address("172.17.0.1", 16, false))),
                    new Link("br-41317674355a", "UP", "02:42:aa:bb:cc:dd", 1500,
                            List.of(new Link.Address("172.19.0.1", 16, false)))),
            List.of(new Route("default", "203.0.113.1", "eth0", "", 100)),
            Resolvers.none(), "203.0.113.10");

    private static final List<DockerNetwork> NETWORKS = List.of(
            new DockerNetwork("41317674355ab9", "app-frontend_default", "bridge", "local", List.of()));

    private static final Naming NAMING = Naming.of(MACHINE, NETWORKS);

    private static DockerContainer container(String name, String project, String service) {
        return new DockerContainer(name + "-id", name, "", ContainerState.RUNNING, null, "", project, service, List.of(),
                null);
    }

    @Test
    void aNameComposeMadeIsShortenedToItsService() {
        Naming naming = NAMING.calling(List.of(container("home-immich-1", "home", "immich"),
                container("home_jellyfin_1", "home", "jellyfin"), container("home-immich-cache-1", "home",
                        "immich-cache")));
        assertEquals("immich", naming.called("home-immich-1"));
        assertEquals("jellyfin", naming.called("home_jellyfin_1"));
        assertEquals("immich-cache", naming.called("home-immich-cache-1"));
        assertEquals("another", naming.called("another"), "Docker was not asked about it");
        assertEquals(NAMING.networkName("docker0"), naming.networkName("docker0"), "what else is known stays");
    }

    @Test
    void aNameSomebodyChoseIsLeftAlone() {
        Naming naming = NAMING.calling(List.of(container("gemmie-api", "gemmie", "api"), container("web-1", "", ""),
                container("home-web-old", "home", "web")));
        assertEquals("gemmie-api", naming.called("gemmie-api"));
        assertEquals("web-1", naming.called("web-1"));
        assertEquals("home-web-old", naming.called("home-web-old"));
    }

    @Test
    void twoThatWouldBeCalledAlikeKeepTheirWholeNames() {
        Naming naming = NAMING.calling(List.of(container("shop-db-1", "shop", "db"), container("blog-db-1", "blog", "db"),
                container("shop-worker-1", "shop", "worker"), container("shop-worker-2", "shop", "worker"),
                container("shop-web-1", "shop", "web")));
        assertEquals("shop-db-1", naming.called("shop-db-1"));
        assertEquals("blog-db-1", naming.called("blog-db-1"));
        assertEquals("shop-worker-2", naming.called("shop-worker-2"));
        assertEquals("web", naming.called("shop-web-1"));
    }

    @Test
    @DisplayName("an address on a Docker bridge is named after the network Docker knows")
    void namesDockerNetworks() {
        assertEquals("Docker app-frontend_default", NAMING.place("172.19.0.2"));
        assertEquals("Docker", NAMING.place("172.17.0.5"), "the default bridge has no id in its name");
    }

    @Test
    @DisplayName("this server is called this server, whichever of its own addresses is used")
    void namesItself() {
        assertEquals("this server", NAMING.place("127.0.0.1"));
        assertEquals("this server", NAMING.place("203.0.113.10"));
    }

    @Test
    @DisplayName("an address nothing is known about is left alone rather than guessed at")
    void inventsNothing() {
        assertEquals("", NAMING.place("86.15.2.9"));
        assertEquals("86.15.2.9", NAMING.describe("86.15.2.9"));
        assertEquals("private network", NAMING.place("10.4.4.4"));
    }

    @Test
    @DisplayName("every address is put in a kind of place, so a screen can sort on it")
    void sortsPlacesIntoKinds() {
        assertEquals(Naming.Place.LOOPBACK, NAMING.kindOf("127.0.0.1"));
        assertEquals(Naming.Place.THIS_SERVER, NAMING.kindOf("203.0.113.10"));
        assertEquals(Naming.Place.DOCKER, NAMING.kindOf("172.19.0.2"));
        assertEquals(Naming.Place.DOCKER, NAMING.kindOf("172.17.0.5"));
        assertEquals(Naming.Place.PRIVATE, NAMING.kindOf("10.4.4.4"));
        assertEquals(Naming.Place.INTERNET, NAMING.kindOf("86.15.2.9"));
        assertEquals(Naming.Place.INTERNET, NAMING.kindOf(""), "nothing known means nothing to reassure anyone with");
    }

    @Test
    @DisplayName("each interface is told what it is for")
    void describesInterfaces() {
        assertEquals("the way in and out", NAMING.role(MACHINE.links().get(1)));
        assertEquals("the server talking to itself", NAMING.role(MACHINE.links().get(0)));
        assertEquals("Docker default bridge", NAMING.role(MACHINE.links().get(2)));
        assertEquals("a Docker network", NAMING.role(MACHINE.links().get(3)));
        assertEquals("one container", NAMING.role(new Link("vethfb8a471", "UP", "", 1500, List.of())));
        assertEquals("a VPN", NAMING.role(new Link("wg0", "UP", "", 1420, List.of())));
    }

    @Test
    @DisplayName("the interfaces that multiply with the containers are told from the real ones")
    void tellsVirtualApart() {
        assertTrue(NAMING.virtual(new Link("vethfb8a471", "UP", "", 1500, List.of())));
        assertTrue(NAMING.virtual(new Link("br-41317674355a", "UP", "", 1500, List.of())));
        assertFalse(NAMING.virtual(MACHINE.links().get(1)));
        assertFalse(NAMING.virtual(MACHINE.links().get(0)));
    }

    @Test
    @DisplayName("a bridge somebody named is one of Docker's all the same")
    void knowsABridgeByTheNameItWasGiven() {
        DockerNetwork shop = new DockerNetwork("7777aaaabbbbcccc", "shop", "bridge", "local", List.of("shop-db"), "10.201.0.0/24",
                "10.201.0.1", true, java.util.Map.of(), "shop0");
        DockerNetwork again = new DockerNetwork("8888aaaabbbbcccc", "blog", "bridge", "local", List.of(), "10.201.1.0/24",
                "10.201.1.1", false, java.util.Map.of(), "br-000011112222");
        Identity machine = new Identity(List.of(new Link("shop0", "UP", "", 1500, List.of(new Link.Address("10.201.0.1", 24, false))),
                new Link("br-000011112222", "UP", "", 1500, List.of(new Link.Address("10.201.1.1", 24, false)))), List.of(), null, "");
        Naming naming = Naming.of(machine, List.of(shop, again));
        assertEquals("shop", naming.networkName("shop0"));
        assertEquals(List.of("shop-db"), naming.containersOn("shop0"));
        assertEquals("blog", naming.networkName("br-000011112222"), "made again under the name its bridge had");
        assertEquals("Docker shop", naming.place("10.201.0.7"));
        assertEquals("a Docker network", naming.role(machine.links().get(0)));
        assertTrue(naming.bridge("shop0"));
        assertFalse(naming.bridge("eth0"));
    }

    @Test
    @DisplayName("a network somebody set apart is told from the one Compose makes")
    void knowsTheNetworksThatWereSetApart() {
        assertTrue(network("payments", "bridge", false).apart());
        assertTrue(network("shop_default", "bridge", true).apart(), "a closed one");
        assertFalse(network("shop_default", "bridge", false).apart());
        assertFalse(network("bridge", "bridge", false).apart());
        assertFalse(network("host", "host", false).apart());
        assertFalse(network("lan", "macvlan", false).apart(), "who is on it is out there, not inside");
        assertFalse(network("docker_gwbridge", "bridge", false).apart());
        Naming naming = Naming.of(Identity.empty(), List.of(network("open", "bridge", false), network("closed", "bridge", true)));
        assertEquals(List.of("closed", "open"), naming.apart("shop-db").stream().map(DockerNetwork::name).toList());
    }

    private static DockerNetwork network(String name, String driver, boolean closed) {
        return new DockerNetwork("id-" + name, name, driver, "local", List.of("shop-db"), "", "", closed, java.util.Map.of());
    }

    @Test
    @DisplayName("a port nobody agreed on keeps its number and gains no name")
    void namesOnlyWhatIsKnown() {
        assertEquals("Redis", PortNames.of(6379));
        assertEquals("SMB", PortNames.of(445));
        assertEquals("NFS", PortNames.of(2049));
        assertEquals("", PortNames.of(54032));
        assertEquals("54032", PortNames.describe(54032));
        assertEquals("443 HTTPS", PortNames.describe(443));
    }
}
