package com.kubo.github;

import java.util.List;

/**
 * The files of a repository that are about git and GitHub themselves.
 *
 * @param there by their path in the repository
 * @param open  whether one more can be written
 */
public record RepoFiles(List<String> there, boolean open) {

    public static final String WORKFLOWS = ".github/workflows/";
    private static final List<String> NAMES = List.of("main", "deploy", "tests", "release", "nightly");

    public List<String> workflows() {
        return there.stream().filter(one -> one.startsWith(WORKFLOWS)).toList();
    }

    public List<String> others() {
        return there.stream().filter(one -> !one.startsWith(WORKFLOWS)).toList();
    }

    public boolean has(String name) {
        return there.stream().anyMatch(one -> one.equals(name) || one.endsWith("/" + name));
    }

    /** A name nobody has yet for one more workflow. */
    public String next() {
        for (String name : NAMES) {
            if (there.stream().noneMatch(one -> one.matches("\\.github/workflows/" + name + "\\.ya?ml"))) {
                return WORKFLOWS + name + ".yml";
            }
        }
        int at = 2;
        while (there.contains(WORKFLOWS + "main-" + at + ".yml")) {
            at++;
        }
        return WORKFLOWS + "main-" + at + ".yml";
    }

    static RepoFiles parse(String said) {
        List<String> all = said.lines().map(String::strip).filter(one -> !one.isEmpty()).toList();
        return new RepoFiles(all.stream().filter(one -> !one.startsWith("@@")).toList(), all.contains("@@open"));
    }
}
