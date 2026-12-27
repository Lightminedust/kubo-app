package com.kubo.model.docker;

import java.util.List;

/**
 * A Compose stack: the file that describes it, and what runs of it. The two drift apart every time somebody edits
 * the file, so each service says how far its containers are from what the file asks for.
 *
 * @param folder   the folder it was started from, empty when nothing says
 * @param files    its Compose files, whole paths, the later ones completing the first
 * @param envFiles the environment files named when it was started, empty for the usual .env
 * @param access   whether those files can be read on this server
 * @param tool     what runs Compose here
 * @param services the services, the ones that need others before the ones they need
 * @param problem  why Compose refuses the file, in its own words, empty when it takes it
 * @param unset    the variables the file uses that nothing gives a value to
 */
public record Stack(String name, String folder, List<String> files, List<String> envFiles, Access access, Tool tool,
                    List<Service> services, String problem, List<String> unset) {

    /** What the file is to this account. */
    public enum Access {
        /** Every file is there and can be read. */
        HERE,
        /** One of them is not on this server: a stack started by a manager that keeps its files in its container. */
        ELSEWHERE,
        /** There, and closed to this account. */
        CLOSED,
        /** Nothing says where they are. */
        UNKNOWN
    }

    /** What runs Compose on this server. */
    public enum Tool {
        PLUGIN("docker compose"), ALONE("docker-compose"), NONE("");

        private final String command;

        Tool(String command) {
            this.command = command;
        }

        public String command() {
            return command;
        }

        public static Tool of(String command) {
            for (Tool tool : values()) {
                if (tool.command.equals(command)) {
                    return tool;
                }
            }
            return NONE;
        }
    }

    /** How a service's containers stand against its Compose file. */
    public enum Fit {
        /** Made from what the file says now. */
        SAME,
        /** The file says something else since. */
        CHANGED,
        /** The file is the same, and a newer image of it is already on the server. */
        NEWER_IMAGE,
        /** In the file, never started. */
        ABSENT,
        /** Running, and no longer in the file. */
        DROPPED,
        /** Under the same name, started from another file. */
        OTHER_FILE,
        /** The file could not be read, or does not say. */
        UNKNOWN
    }

    /**
     * One service.
     *
     * @param containers the ids of its containers, more than one when it is scaled
     * @param needs      the services it waits for, by name
     * @param image      the image its containers were made from, empty when it has none
     * @param imageId    the id of that image, to tell a new one after an update
     */
    public record Service(String name, List<String> containers, String image, String imageId, List<String> needs,
                          List<Mount> mounts, List<PortMapping> ports, Fit fit) {

        public Service {
            name = name == null ? "" : name;
            containers = List.copyOf(containers == null ? List.of() : containers);
            image = image == null ? "" : image;
            imageId = imageId == null ? "" : imageId;
            needs = List.copyOf(needs == null ? List.of() : needs);
            mounts = List.copyOf(mounts == null ? List.of() : mounts);
            ports = List.copyOf(ports == null ? List.of() : ports);
            fit = fit == null ? Fit.UNKNOWN : fit;
        }

        /** True when starting the stack again would make its containers anew. */
        public boolean drifted() {
            return fit == Fit.CHANGED || fit == Fit.NEWER_IMAGE || fit == Fit.ABSENT || fit == Fit.DROPPED;
        }
    }

    public Stack {
        name = name == null ? "" : name;
        folder = folder == null ? "" : folder;
        files = List.copyOf(files == null ? List.of() : files);
        envFiles = List.copyOf(envFiles == null ? List.of() : envFiles);
        access = access == null ? Access.UNKNOWN : access;
        tool = tool == null ? Tool.NONE : tool;
        services = List.copyOf(services == null ? List.of() : services);
        problem = problem == null ? "" : problem.strip();
        unset = List.copyOf(unset == null ? List.of() : unset);
    }

    /** A stack known by its file alone: found in a folder, or taken down a moment ago. */
    public static Stack asleep(String name, String folder, List<String> files) {
        return new Stack(name, folder, files, List.of(), Access.UNKNOWN, Tool.NONE, List.of(), "", List.of());
    }

    /** The file to open when somebody wants to change it. */
    public String file() {
        return files.isEmpty() ? "" : files.get(0);
    }

    /** True when Compose can be asked to make the server match the file. */
    public boolean canApply() {
        return tool != Tool.NONE && access == Access.HERE && problem.isEmpty();
    }

    /** True when it has containers, running or not. */
    public boolean started() {
        return services.stream().anyMatch(one -> !one.containers().isEmpty());
    }

    /**
     * The service a line of Compose is about, which names the service itself, its image, or a container of it.
     *
     * @return empty when it is none of this stack's
     */
    public String serviceOf(String said) {
        for (Service one : services) {
            if (said.equals(one.name()) || said.equals(one.image())
                    || said.matches("\\Q" + name + "\\E[-_]\\Q" + one.name() + "\\E[-_]\\d+")) {
                return one.name();
            }
        }
        return "";
    }

    /** The services starting it again would touch. */
    public List<Service> drifted() {
        return services.stream().filter(Service::drifted).toList();
    }

    /** True when a container carries this stack's name and comes from another file. */
    public boolean sharesItsName() {
        return services.stream().anyMatch(one -> one.fit() == Fit.OTHER_FILE);
    }
}
