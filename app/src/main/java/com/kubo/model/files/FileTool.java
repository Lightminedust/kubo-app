package com.kubo.model.files;

import com.kubo.model.tools.PackageManager;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A program the file manager uses when the server has it, and offers to install, on a click, when it has not:
 * archives Kubo cannot read or write without it, and what the properties of a file can tell with it.
 *
 * <p>The package names are constants here, never typed, as for {@link com.kubo.model.tools.Tool}.
 */
public enum FileTool {

    ZIP("zip", same("zip")),
    UNZIP("unzip", same("unzip")),
    XZ("xz", Map.of("apt", "xz-utils", "dnf", "xz", "yum", "xz", "pacman", "xz", "zypper", "xz", "apk", "xz")),
    ZSTD("zstd", same("zstd")),
    BZIP2("bzip2", same("bzip2")),
    GZIP("gzip", same("gzip")),
    FILE("file", same("file")),
    GETFACL("getfacl", same("acl")),
    LSOF("lsof", same("lsof")),
    FUSER("fuser", same("psmisc")),
    LSATTR("lsattr", Map.of("apt", "e2fsprogs", "dnf", "e2fsprogs", "yum", "e2fsprogs", "pacman", "e2fsprogs",
            "zypper", "e2fsprogs", "apk", "e2fsprogs-extra")),
    GETCAP("getcap", Map.of("apt", "libcap2-bin", "dnf", "libcap", "yum", "libcap", "pacman", "libcap",
            "zypper", "libcap-progs", "apk", "libcap-utils")),
    /** What scripts call most and a fresh server may lack, and what reads a script for its mistakes. */
    SHELLCHECK("shellcheck", Map.of("apt", "shellcheck", "dnf", "ShellCheck", "yum", "ShellCheck",
            "pacman", "shellcheck", "zypper", "ShellCheck", "apk", "shellcheck")),
    JQ("jq", same("jq")),
    RSYNC("rsync", same("rsync")),
    CURL("curl", same("curl")),
    WGET("wget", same("wget")),
    BC("bc", same("bc"));

    private final String binary;
    private final Map<String, String> packages;

    FileTool(String binary, Map<String, String> packages) {
        this.binary = binary;
        this.packages = packages;
    }

    public String binary() {
        return binary;
    }

    /** The package to install with this manager, or empty when Kubo does not know one. */
    public String packageFor(PackageManager manager) {
        return manager.known() ? packages.getOrDefault(manager.name().toLowerCase(Locale.ROOT), "") : "";
    }

    /** The tool a program is, by the name the server gives it. */
    public static Optional<FileTool> of(String binary) {
        for (FileTool tool : values()) {
            if (tool.binary.equals(binary)) {
                return Optional.of(tool);
            }
        }
        return Optional.empty();
    }

    private static Map<String, String> same(String name) {
        return Map.of("apt", name, "dnf", name, "yum", name, "pacman", name, "zypper", name, "apk", name);
    }
}
