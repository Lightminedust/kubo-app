package com.kubo.model.docker;

/**
 * Whether Docker can be used on this server.
 *
 * @param version    the Docker Engine version, empty unless usable
 * @param needsRoot  true when Docker is there but the user must act as root to reach it
 * @param said       what Docker answered instead of its version, empty when nothing needs telling
 */
public record DockerStatus(Availability availability, String version, boolean needsRoot, String said) {

    public enum Availability {
        /**
         * Docker is installed and the user can talk to it.
         */
        USABLE,
        /**
         * Docker is installed and running, and refuses this account: not root, not in the docker group.
         */
        NO_PERMISSION,
        /**
         * Docker is installed and its daemon does not run.
         */
        STOPPED,
        /**
         * The server did not answer: the connection, not Docker.
         */
        NO_ANSWER,
        /**
         * Docker answered something else, kept in {@code said}.
         */
        OTHER,
        /**
         * Docker is not installed.
         */
        ABSENT
    }

    public DockerStatus(Availability availability, String version, boolean needsRoot) {
        this(availability, version, needsRoot, "");
    }

    public DockerStatus {
        version = version == null ? "" : version;
        said = said == null ? "" : said;
    }

    public boolean usable() {
        return availability == Availability.USABLE;
    }
}
