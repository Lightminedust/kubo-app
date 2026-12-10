package com.kubo.trust;

/**
 * How far an account reaches once someone is in it. The first three are root, with nothing more to know: root
 * itself, sudo that asks no password, and the docker group, whose members start a container with the host's
 * disk mounted.
 */
public enum Power {
    ROOT("root"),
    SUDO_FREE("sudo, no password"),
    DOCKER("docker"),
    SUDO("sudo"),
    PLAIN("");

    private final String word;

    Power(String word) {
        this.word = word;
    }

    /** What it is called on screen, untranslated; empty for an ordinary account. */
    public String word() {
        return word;
    }

    /** True when getting in is getting root. */
    public boolean root() {
        return this == ROOT || this == SUDO_FREE || this == DOCKER;
    }
}
