package com.kubo.model.docker;

import java.util.Objects;

/**
 * A Docker image on disk.
 *
 * @param dangling true for an untagged leftover ({@code <none>:<none>}), safe to prune
 * @param unique   what of its size it shares with no other image, or -1 when not known
 */
public record DockerImage(String id, String repository, String tag, long sizeBytes, String createdSince,
                          boolean dangling, long unique) {

    public DockerImage(String id, String repository, String tag, long sizeBytes, String createdSince,
                       boolean dangling) {
        this(id, repository, tag, sizeBytes, createdSince, dangling, -1);
    }

    public DockerImage {
        Objects.requireNonNull(id, "id");
        repository = repository == null ? "" : repository;
        tag = tag == null ? "" : tag;
        createdSince = createdSince == null ? "" : createdSince;
    }

    public String reference() {
        return dangling ? "<none>" : repository + ":" + tag;
    }

    /** What removing it would free: its own layers, or all of them when the share is not known. */
    public long own() {
        return unique < 0 ? sizeBytes : unique;
    }

    /** How old it is in whole months, 0 when younger than one or not known: "13 months ago", "2 years ago". */
    public int months() {
        java.util.regex.Matcher age = java.util.regex.Pattern.compile("(\\d+) (month|year)s? ago").matcher(createdSince);
        return !age.find() ? 0 : Integer.parseInt(age.group(1)) * (age.group(2).equals("year") ? 12 : 1);
    }

    public String shortId() {
        String bare = id.startsWith("sha256:") ? id.substring(7) : id;
        return bare.length() > 12 ? bare.substring(0, 12) : bare;
    }
}
