package com.kubo.model.docker;

import java.util.List;
import java.util.Objects;

/**
 * One container as seen in the list: what it is, its state and health, the Compose stack it belongs to, its
 * published ports, and the live figures when running.
 *
 * @param health  the healthcheck result, or {@link Health#NONE} when it has no healthcheck
 * @param project the Compose project (stack) it belongs to, empty when it is not part of one
 * @param service its service name inside that project, empty when none
 * @param stats   CPU and memory now, or null when the container is not running or figures have not arrived yet
 * @param networks the networks it is on, by name
 */
public record DockerContainer(String id, String name, String image, ContainerState state, Health health,
                              String status, String project, String service, List<PortMapping> ports,
                              ContainerStats stats, List<String> networks) {

    public DockerContainer(String id, String name, String image, ContainerState state, Health health, String status,
                           String project, String service, List<PortMapping> ports, ContainerStats stats) {
        this(id, name, image, state, health, status, project, service, ports, stats, List.of());
    }

    public DockerContainer {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(state, "state");
        health = health == null ? Health.NONE : health;
        image = image == null ? "" : image;
        status = status == null ? "" : status;
        project = project == null ? "" : project;
        service = service == null ? "" : service;
        ports = List.copyOf(ports == null ? List.of() : ports);
        networks = List.copyOf(networks == null ? List.of() : networks);
    }

    /**
     * The first twelve characters of the id, as Docker shows them.
     */
    public String shortId() {
        return id.length() > 12 ? id.substring(0, 12) : id;
    }

    /**
     * The name of its service when Compose made the container's name out of it, "immich" for "home-immich-1". Any other
     * name was chosen by somebody, and is the one they know it by.
     */
    public String shortName() {
        return shortName(name, project, service);
    }

    /** The same, for a container known only by its name and its two labels. */
    public static String shortName(String name, String project, String service) {
        boolean made = !service.isEmpty() && name.matches(java.util.regex.Pattern.quote(project) + "[-_]"
                + java.util.regex.Pattern.quote(service) + "[-_]\\d+");
        return made ? service : name;
    }

    public DockerContainer withStats(ContainerStats stats) {
        return new DockerContainer(id, name, image, state, health, status, project, service, ports, stats, networks);
    }

    public boolean inStack() {
        return !project.isEmpty();
    }

    /**
     * Ports actually reachable from the host.
     */
    public List<PortMapping> publishedPorts() {
        return ports.stream().filter(PortMapping::isPublished).toList();
    }
}
