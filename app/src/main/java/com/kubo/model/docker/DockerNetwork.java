package com.kubo.model.docker;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A Docker network and the containers attached to it.
 *
 * @param driver     "bridge", "host", "overlay"…
 * @param containers names of the containers on this network
 * @param subnet     the addresses it gives, empty when not known
 * @param gateway    the server's own address on it, empty when not known
 * @param internal   true when nothing on it reaches the outside
 * @param addresses  the address of each container that has one, by its name
 */
public record DockerNetwork(String id, String name, String driver, String scope, List<String> containers,
                            String subnet, String gateway, boolean internal, Map<String, String> addresses) {

    public DockerNetwork(String id, String name, String driver, String scope, List<String> containers) {
        this(id, name, driver, scope, containers, "", "", false, Map.of());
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
    }

    public DockerNetwork withContainers(List<String> containers) {
        return new DockerNetwork(id, name, driver, scope, containers, subnet, gateway, internal, addresses);
    }

    /**
     * The default networks Docker always has, which the user rarely touches.
     */
    public boolean isBuiltIn() {
        return name.equals("bridge") || name.equals("host") || name.equals("none");
    }
}
