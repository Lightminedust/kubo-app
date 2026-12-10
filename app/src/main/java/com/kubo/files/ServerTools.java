package com.kubo.files;

import com.kubo.command.AdminPath;
import com.kubo.model.tools.PackageManager;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Which of the programs archives and properties use the server has, read once in one round trip, and what would
 * install the others.
 *
 * @param have    the programs found
 * @param gnuTar  tar is GNU tar, which can be asked more than BusyBox's
 * @param infoZip unzip is Info-ZIP's, which lists a zip in full; BusyBox's cannot
 */
public record ServerTools(Set<String> have, boolean gnuTar, boolean infoZip, PackageManager manager) {

    /** Programs looked for. */
    static final String PROGRAMS = "tar gzip bzip2 xz zstd zip unzip python3 file getfacl lsattr getcap lsof fuser "
            + "sha256sum sha1sum md5sum git docker dpkg rpm findmnt";

    public static final String PROBE = AdminPath.with("printf '@@have'; for T in " + PROGRAMS + "; do "
            + "command -v $T >/dev/null 2>&1 && printf ' %s' $T; done; echo; "
            + "if tar --version 2>/dev/null | head -n 1 | grep -q GNU; then echo '@@tar gnu'; fi; "
            + "if unzip -v 2>/dev/null | head -n 1 | grep -q UnZip; then echo '@@unzip infozip'; fi; "
            + "printf '@@manager'; for M in apt-get dnf yum pacman zypper apk; do "
            + "command -v $M >/dev/null 2>&1 && printf ' %s' $M; done; echo");

    public ServerTools {
        have = Set.copyOf(have);
    }

    /** Nothing known yet: everything is offered, and the server says what it lacks when asked. */
    public static ServerTools unknown() {
        return new ServerTools(Set.of(), true, true, PackageManager.NONE);
    }

    public static ServerTools parse(String output) {
        Set<String> have = Set.of();
        boolean gnu = false;
        boolean info = false;
        PackageManager manager = PackageManager.NONE;
        for (String line : output.split("\\R")) {
            if (line.startsWith("@@have")) {
                have = Arrays.stream(line.substring(6).strip().split("\\s+")).filter(word -> !word.isEmpty())
                        .collect(Collectors.toSet());
            } else if (line.strip().equals("@@tar gnu")) {
                gnu = true;
            } else if (line.strip().equals("@@unzip infozip")) {
                info = true;
            } else if (line.startsWith("@@manager")) {
                for (String binary : line.substring(9).strip().split("\\s+")) {
                    PackageManager found = PackageManager.of(binary);
                    if (found.known() && manager == PackageManager.NONE) {
                        manager = found;
                    }
                }
            }
        }
        return new ServerTools(have, gnu, info, manager);
    }

    /** True when nothing was read: then nothing is refused in advance. */
    public boolean isUnknown() {
        return have.isEmpty();
    }

    public boolean has(String program) {
        return isUnknown() || have.contains(program);
    }

    /** The program missing to write this kind of archive, or empty when it can be written. */
    public String missingToWrite(ArchiveFormat format) {
        String writer = format.writer();
        return has(writer) ? "" : writer;
    }

    /** The program missing to read this kind of archive, or empty. A zip is read by Python when unzip is not there. */
    public String missingToRead(ArchiveFormat format) {
        if (format.isZip()) {
            return has("unzip") || has("python3") ? "" : "unzip";
        }
        String reader = format.reader();
        return has(reader) ? "" : reader;
    }
}
