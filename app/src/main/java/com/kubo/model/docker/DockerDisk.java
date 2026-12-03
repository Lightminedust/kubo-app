package com.kubo.model.docker;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What Docker keeps on the disk: images, volumes and the cache of its builds, and what of it nothing uses.
 *
 * @param images  largest first
 * @param cache   what the build cache takes, in bytes, or -1 when it was not read
 * @param idle    what of it no build is using, in bytes
 * @param full    false when only the images were read: the rest is not known, not empty
 */
public record DockerDisk(List<DockerImage> images, List<Volume> volumes, long cache, long idle, boolean full) {

    /** @param links how many containers use it, -1 when not known */
    public record Volume(String name, long size, int links) {
    }

    public static final DockerDisk EMPTY = new DockerDisk(List.of(), List.of(), -1, 0, false);

    public DockerDisk {
        images = List.copyOf(images);
        volumes = List.copyOf(volumes);
    }

    /** The containers made from an image, running or not. */
    public static List<DockerContainer> using(DockerImage image, List<DockerContainer> containers) {
        List<DockerContainer> found = new ArrayList<>();
        for (DockerContainer container : containers) {
            if (madeFrom(container.image(), image)) {
                found.add(container);
            }
        }
        return found;
    }

    /**
     * Whether what a container says it was made from names this image: by its name and tag, by its name alone for
     * the latest, or by the start of its id, which is all that is left once the tag moved to another image.
     */
    static boolean madeFrom(String written, DockerImage image) {
        String from = written.strip();
        String bare = image.id().startsWith("sha256:") ? image.id().substring(7) : image.id();
        String asId = from.startsWith("sha256:") ? from.substring(7) : from;
        if (asId.length() >= 12 && asId.toLowerCase(Locale.ROOT).matches("[0-9a-f]+")) {
            return bare.startsWith(asId) || asId.startsWith(bare) && bare.length() >= 12;
        }
        if (image.dangling()) {
            return false;
        }
        if (from.equals(image.reference())) {
            return true;
        }
        // "redis" is "redis:latest"; a port in the registry's name is not a tag.
        String last = from.substring(from.lastIndexOf('/') + 1);
        return !last.contains(":") && !from.contains("@") && image.tag().equals("latest")
                && from.equals(image.repository());
    }

    /** What removing the images no container uses would free. What they share with another stays. */
    public long reclaimable(List<DockerContainer> containers) {
        return images.stream().filter(image -> using(image, containers).isEmpty()).mapToLong(DockerImage::own).sum();
    }

    public long imagesSize() {
        // Layers shared between images are on the disk once: each image brings what is its own, and the largest
        // share stands for all of them.
        long own = images.stream().mapToLong(DockerImage::own).sum();
        long shared = images.stream().mapToLong(image -> Math.max(0, image.sizeBytes() - image.own())).max().orElse(0);
        return own + shared;
    }

    public long volumesSize() {
        return volumes.stream().mapToLong(volume -> Math.max(0, volume.size())).sum();
    }
}
