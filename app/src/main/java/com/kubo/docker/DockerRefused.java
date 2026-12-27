package com.kubo.docker;

/**
 * Docker answered that it says nothing: it does not run, or it does not know this account. What it holds stays unknown, which is not the
 * same as nothing.
 */
public final class DockerRefused extends IllegalStateException {

    public DockerRefused(String why) {
        super(why);
    }
}
