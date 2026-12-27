package com.kubo.model.packages;

import java.util.Comparator;
import java.util.List;

/**
 * One package looked at from close.
 *
 * @param sheet    what it says of itself
 * @param versions those there are, the newest first
 * @param puts     what it put on the server that somebody may want to open: commands, settings, services
 * @param kept     what it has besides, which its own scripts speak of: its data, and what goes with its settings
 */
public record PackageLook(PackageSheet sheet, List<Version> versions, List<Put> puts, List<Kept> kept) {

    /**
     * @param here  the one that is installed
     * @param from  where it can be had, empty when no source has it any more
     */
    public record Version(String version, boolean here, List<From> from) {

        public Version {
            from = List.copyOf(from);
        }
    }

    /** @param host "archive.ubuntu.com", and {@code suite} "noble-updates" */
    public record From(String host, String suite) {
    }

    public record Put(String path, boolean folder) {

        public boolean command() {
            return !folder && path.matches("(/usr)?(/local)?/s?bin/[^/]+|/usr/games/[^/]+");
        }

        public boolean setting() {
            return path.startsWith("/etc/") && !path.contains("/systemd/") && !path.startsWith("/etc/init.d/")
                    && !path.startsWith("/etc/rc") && !path.startsWith("/etc/default/");
        }
    }

    /**
     * @param kb   less than 0 when nobody counted it: it is not to be read, or it is too big
     * @param goes its own script deletes it, whole, once its settings are to be deleted too
     */
    public record Kept(String path, long kb, boolean goes) {
    }

    public PackageLook {
        versions = List.copyOf(versions);
        puts = List.copyOf(puts);
        kept = List.copyOf(kept);
    }

    /** Where the newest version comes from, null when nothing offers it. */
    public From from() {
        return versions.stream().flatMap(version -> version.from().stream()).findFirst().orElse(null);
    }

    public List<String> commands() {
        return puts.stream().filter(Put::command).map(put -> put.path().substring(put.path().lastIndexOf('/') + 1)).distinct()
                .toList();
    }

    /** The folders of its settings first, then its files right in /etc, then what it adds to the settings of others. */
    public List<Put> settings() {
        List<Put> all = puts.stream().filter(Put::setting).toList();
        return all.stream().filter(put -> all.stream().noneMatch(other -> other.folder() && other != put
                        && put.path().startsWith(other.path() + "/")))
                .sorted(Comparator.comparingInt(put -> put.folder() ? 0 : put.path().lastIndexOf('/') == 4 ? 1 : 2)).toList();
    }
}
