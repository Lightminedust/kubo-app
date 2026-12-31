package com.kubo.model.docker;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A Docker network and the containers attached to it.
 *
 * @param driver     "bridge", "host", "overlay"…
 * @param containers names of the containers on this network
 * @param subnet     the addresses it gives, empty when not known
 * @param gateway    the server's own address on it, empty when not known
 * @param internal   true when nothing on it reaches the outside
 * @param addresses  the address of each container that has one, by its name
 * @param bridge     the name somebody chose for the interface that carries it, empty when Docker did
 */
public record DockerNetwork(String id, String name, String driver, String scope, List<String> containers,
                            String subnet, String gateway, boolean internal, Map<String, String> addresses,
                            String bridge) {

    /** What Docker makes for itself on servers that are joined in a swarm. */
    private static final Set<String> SWARM = Set.of("ingress", "docker_gwbridge");

    public DockerNetwork(String id, String name, String driver, String scope, List<String> containers) {
        this(id, name, driver, scope, containers, "", "", false, Map.of());
    }

    public DockerNetwork(String id, String name, String driver, String scope, List<String> containers, String subnet,
                         String gateway, boolean internal, Map<String, String> addresses) {
        this(id, name, driver, scope, containers, subnet, gateway, internal, addresses, "");
    }

    public DockerNetwork {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        driver = driver == null ? "" : driver;
        scope = scope == null ? "" : scope;
        containers = List.copyOf(containers == null ? List.of() : containers);
        subnet = subnet == null ? "" : subnet;
        gateway = gateway == null ? "" : gateway;
        addresses = Map.copyOf(addresses == null ? Map.of() : addresses);
        bridge = bridge == null ? "" : bridge;
    }

    public DockerNetwork withContainers(List<String> containers) {
        return new DockerNetwork(id, name, driver, scope, containers, subnet, gateway, internal, addresses, bridge);
    }

    /**
     * Whether this interface of the server carries it. Docker calls it {@code br-} followed by the first twelve
     * characters of the network's id, so the two can be matched with no extra command, unless somebody chose its name.
     */
    public boolean carriedBy(String link) {
        if (!bridge.isEmpty()) {
            return bridge.equals(link);
        }
        return link.equals("docker0") ? name.equals("bridge") : link.length() > 3 && link.startsWith("br-")
                && id.startsWith(link.substring(3));
    }

    /**
     * Whether somebody set it apart: it is closed, or has a name of its own, where Compose makes one for every stack
     * without being asked.
     */
    public boolean apart() {
        return (driver.equals("bridge") || driver.equals("overlay")) && !isBuiltIn() && !SWARM.contains(name)
                && (internal || !name.endsWith("_default"));
    }

    /**
     * The default networks Docker always has, which the user rarely touches.
     */
    public boolean isBuiltIn() {
        return name.equals("bridge") || name.equals("host") || name.equals("none");
    }
}
