package com.kubo.model.packages;

import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The kernels of a server, told by the names of their packages. */
public final class Kernels {

    /** "linux-image-7.0.0-56-generic", "linux-image-6.1.0-18-cloud-amd64", "linux-image-6.12.34+rpt-rpi-v8". */
    private static final Pattern IMAGE = Pattern.compile("linux-image-(?:unsigned-)?(\\d+\\.\\d+\\S*)");
    private static final Pattern PART = Pattern.compile("linux-(image|headers|modules|main-modules|objects|signatures|tools|"
            + "cloud-tools|buildinfo|kbuild|virtual|generic|aws|azure|gcp|oracle|kvm|raspi|oem|lowlatency|hwe|perf)(-.*)?");

    private Kernels() {
    }

    /** Whether a package is a kernel, or comes with one. */
    static boolean partOf(String name, String source) {
        return PART.matcher(name).matches() || source.equals("linux") || source.startsWith("linux-signed")
                || source.startsWith("linux-meta") || source.startsWith("linux-latest");
    }

    /** What {@code uname -r} would say of the kernel in this package, null when it holds none. */
    public static String release(String name) {
        Matcher image = IMAGE.matcher(name);
        return image.matches() ? image.group(1) : null;
    }

    /** "generic" for 7.0.0-56-generic: a server goes from one kernel to the next of its kind. */
    static String flavour(String release) {
        return release.replaceFirst("^\\d[0-9.]*(?:-\\d+(?:\\.\\d+)?)?(?:\\+\\w+)?-?", "");
    }

    /** The newest of those that would start in the place of the one that runs, null when that one is the newest. */
    public static String waiting(List<Pack> packs, String running) {
        List<String> its = packs.stream().filter(Pack::here).map(pack -> release(pack.plain())).filter(release -> release != null
                && flavour(release).equals(flavour(running))).toList();
        // One that is not among them was not started from here: a container has the kernel of its host.
        return !its.contains(running) ? null : its.stream().max(Comparator.comparing(release -> release, DebVersion::compare))
                .filter(newest -> !newest.equals(running)).orElse(null);
    }
}
