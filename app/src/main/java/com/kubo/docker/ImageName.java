package com.kubo.docker;

/**
 * An image as it is written, taken apart the way Docker does: the first word is a registry when it has a dot, a colon or is
 * localhost; everything else is on Docker Hub, where the images of nobody in particular are under "library".
 *
 * @param registry   docker.io, ghcr.io, registry.example.com:5000
 * @param repository library/postgres, grafana/grafana
 * @param tag        empty when it is told by its digest alone
 */
public record ImageName(String registry, String repository, String tag, String digest) {

    public static final String HUB = "docker.io";

    /** Null for what is no name: an id left alone once its name went to another image. */
    public static ImageName of(String written) {
        String text = written == null ? "" : written.strip();
        if (text.isEmpty() || text.startsWith("sha256:") || text.matches("[0-9a-f]{64}") || !text.matches("[A-Za-z0-9][A-Za-z0-9._/:@-]*")) {
            return null;
        }
        String digest = "";
        int at = text.indexOf('@');
        if (at >= 0) {
            digest = text.substring(at + 1);
            text = text.substring(0, at);
        }
        String tag = digest.isEmpty() ? "latest" : "";
        int colon = text.lastIndexOf(':');
        if (colon > text.lastIndexOf('/')) {
            tag = text.substring(colon + 1);
            text = text.substring(0, colon);
        }
        int slash = text.indexOf('/');
        String first = slash < 0 ? "" : text.substring(0, slash);
        if (first.contains(".") || first.contains(":") || first.equals("localhost")) {
            String registry = first.equals("index.docker.io") || first.equals("registry-1.docker.io") ? HUB : first;
            String rest = text.substring(slash + 1);
            return new ImageName(registry, registry.equals(HUB) && !rest.contains("/") ? "library/" + rest : rest, tag, digest);
        }
        return new ImageName(HUB, slash < 0 ? "library/" + text : text, tag, digest);
    }

    public ImageName with(String tag) {
        return new ImageName(registry, repository, tag, "");
    }

    /** The image as it was written, with another tag. */
    public static String with(String written, String tag) {
        return com.kubo.model.docker.Box.bare(written.strip()) + ":" + tag;
    }
}
