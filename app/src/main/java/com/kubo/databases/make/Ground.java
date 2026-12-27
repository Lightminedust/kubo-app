package com.kubo.databases.make;

import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import java.util.List;
import java.util.Set;

/**
 * What a new database finds on the server.
 *
 * @param tool     what runs Compose, {@code NONE} when nothing does
 * @param projects the projects whose containers are there
 * @param ports    those that somebody listens on
 * @param volumes  as Docker calls them
 * @param home     the folder of the account
 * @param root     whether what is asked is done as root
 */
public record Ground(DockerStatus docker, Stack.Tool tool, Yard yard, List<String> projects, Set<Integer> ports, Set<String> volumes, String home,
        boolean root) {

    public Ground {
        projects = List.copyOf(projects);
        ports = Set.copyOf(ports);
        volumes = Set.copyOf(volumes);
    }

    public boolean usable() {
        return docker.availability() == DockerStatus.Availability.USABLE;
    }

    /** The first port from this one that nobody has. */
    public int free(int port) {
        int its = port;
        while (taken(its) && its < 65_535) {
            its++;
        }
        return its;
    }

    /** Whether somebody listens on it, or a container that is stopped will. */
    public boolean taken(int port) {
        return ports.contains(port) || yard.boxes().stream().anyMatch(box -> box.doors().stream().anyMatch(door -> door.hostPort() == port));
    }

    /** Who has it, empty when that is not a container. */
    public String who(int port) {
        return yard.boxes().stream().filter(box -> box.doors().stream().anyMatch(door -> door.hostPort() == port))
                .map(com.kubo.model.docker.Box::called)
                .findFirst().orElse("");
    }

    /** Where the files of a project of its own go. */
    public String folder(String project) {
        return (root || home.isEmpty() ? "/srv" : home) + "/" + project;
    }

    /** A name no project has, and no volume begins with. */
    public String name(String wanted) {
        String its = wanted;
        for (int i = 2; there(its); i++) {
            its = wanted + "-" + i;
        }
        return its;
    }

    public boolean there(String project) {
        return projects.contains(project) || volumes.stream().anyMatch(one -> one.startsWith(project + "_"));
    }
}
