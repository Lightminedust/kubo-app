package com.kubo.docker;

import com.kubo.docker.Registry.Inside;
import java.io.IOException;
import java.util.List;

/** What the registry of an image says of it before anything is fetched: its versions, the ports it answers on, the folders it keeps. */
public final class Shelf {

    private final Registry registry;

    public Shelf(Registry registry) {
        this.registry = registry;
    }

    /** The versions an image has of the same kind as the one it is given with, the newest first. */
    public List<String> versions(String image) throws IOException {
        ImageName name = ImageName.of(image);
        return name == null ? List.of() : Tags.like(name.tag(), registry.tags(name));
    }

    /** All the versions an image has, the newest first. */
    public List<String> all(String image) throws IOException {
        ImageName name = ImageName.of(image);
        return name == null ? List.of() : Tags.finished(registry.tags(name));
    }

    /** Whatever the processor of the server is, an image opens and keeps the same. */
    public Inside inside(String image) throws IOException {
        ImageName name = ImageName.of(image);
        if (name == null) {
            throw new IOException(image);
        }
        try {
            return registry.look(name, "linux", "amd64").inside();
        } catch (Registry.Refused refused) {
            if (refused.why() != Registry.Why.ABSENT) {
                throw refused;
            }
            return registry.look(name, "linux", "arm64").inside();
        }
    }
}
