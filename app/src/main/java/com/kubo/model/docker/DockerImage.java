package com.kubo.model.docker;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A Docker image on disk.
 *
 * @param dangling true for an untagged leftover ({@code <none>:<none>}), safe to prune
 * @param unique   what of its size it shares with no other image, or -1 when not known
 * @param others   the other names it goes by, with their tags: it only leaves the disk once it has none left
 */
public record DockerImage(String id, String repository, String tag, long sizeBytes, String createdSince,
                          boolean dangling, long unique, List<String> others) {

    public DockerImage(String id, String repository, String tag, long sizeBytes, String createdSince,
                       boolean dangling, long unique) {
        this(id, repository, tag, sizeBytes, createdSince, dangling, unique, List.of());
    }

    public DockerImage(String id, String repository, String tag, long sizeBytes, String createdSince,
                       boolean dangling) {
        this(id, repository, tag, sizeBytes, createdSince, dangling, -1);
    }

    public DockerImage {
        Objects.requireNonNull(id, "id");
        repository = repository == null ? "" : repository;
        tag = tag == null ? "" : tag;
        createdSince = createdSince == null ? "" : createdSince;
        others = List.copyOf(others);
    }

    public DockerImage named(List<String> others) {
        return new DockerImage(id, repository, tag, sizeBytes, createdSince, dangling, unique, others);
    }

    public String reference() {
        return dangling ? "<none>" : repository + ":" + tag;
    }

    /** All it has to be removed by: every one of its names, or its id when it has none. */
    public List<String> names() {
        List<String> all = new ArrayList<>();
        all.add(dangling ? id : reference());
        all.addAll(others);
        return all;
    }

    /** Whether an id written in full or in short, with or without what it was counted with, is the one of this image. */
    public boolean is(String written) {
        String mine = bare(id);
        String its = bare(written);
        return its.length() >= 12 && mine.length() >= 12 && (mine.startsWith(its) || its.startsWith(mine));
    }

    private static String bare(String id) {
        return id.startsWith("sha256:") ? id.substring(7) : id;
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
        String bare = bare(id);
        return bare.length() > 12 ? bare.substring(0, 12) : bare;
    }
}
