package com.kubo.monitor;

import com.kubo.monitor.parse.Sections;

import java.util.List;
import java.util.Map;

/**
 * The updates a server has waiting, by its own package manager and from the lists it already has: nothing is fetched
 * and nothing is locked. Working it out costs a small machine a few seconds of processor, so it is asked rarely, and
 * after everything else.
 *
 * @param updates  how many packages have a newer version, or -1 when the server cannot say
 * @param security how many of them mend a security hole, or -1 when it does not tell them apart
 * @param listed   when it last asked for the lists, in seconds since 1970, or 0 when unknown
 */
public record Waiting(int updates, int security, long listed) {

    public static final Waiting UNKNOWN = new Waiting(-1, -1, 0);

    /** How the journal names the reading. */
    public static final String MARK = "sh -s  # kubo updates";

    public static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            "n() { nice -n 19 \"$@\" 2>/dev/null; }",
            "newest() { stat -c %Y \"$@\" 2>/dev/null | sort -n | tail -n 1; }",
            "if command -v apt-get >/dev/null 2>&1; then",
            "  ls /var/lib/apt/lists/*Release >/dev/null 2>&1 || exit 0",
            "  echo '@@apt'; n apt-get -s -o Debug::NoLocking=true dist-upgrade | grep '^Inst [^ ]* \\['",
            "  echo '@@listed'; newest /var/lib/apt/lists",
            "elif command -v dnf >/dev/null 2>&1; then",
            "  echo '@@dnf'; n dnf -q -C check-update; echo \"exit $?\"",
            "elif command -v pacman >/dev/null 2>&1; then",
            "  ls /var/lib/pacman/sync/*.db >/dev/null 2>&1 || exit 0",
            "  echo '@@pacman'; n pacman -Qu",
            "  echo '@@listed'; newest /var/lib/pacman/sync/*.db",
            "elif command -v apk >/dev/null 2>&1; then",
            "  ls /var/cache/apk/APKINDEX* >/dev/null 2>&1 || ls /etc/apk/cache/APKINDEX* >/dev/null 2>&1 || exit 0",
            "  echo '@@apk'; n apk version -l '<'",
            "  echo '@@listed'; newest /var/cache/apk/APKINDEX* /etc/apk/cache/APKINDEX*",
            "fi",
            "");

    public static Waiting parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        long listed = 0;
        for (String line : sections.getOrDefault("listed", List.of())) {
            listed = line.strip().matches("\\d{1,12}") ? Long.parseLong(line.strip()) : listed;
        }
        if (sections.containsKey("apt")) {
            List<String> all = sections.get("apt");
            // "Debian-Security:12/stable-security", "Ubuntu:24.04/noble-security": the archive it comes from.
            return new Waiting(all.size(), (int) all.stream().filter(line -> line.toLowerCase(java.util.Locale.ROOT)
                    .contains("-security")).count(), listed);
        }
        if (sections.containsKey("dnf")) {
            return dnf(sections.get("dnf"));
        }
        if (sections.containsKey("pacman")) {
            return new Waiting((int) sections.get("pacman").stream().filter(line -> !line.contains("[ignored]"))
                    .count(), -1, listed);
        }
        if (sections.containsKey("apk")) {
            return new Waiting((int) sections.get("apk").stream().filter(line -> line.contains(" < ")).count(), -1,
                    listed);
        }
        return UNKNOWN;
    }

    /** 100 when some wait, 0 when none do, anything else when it could not work it out. */
    private static Waiting dnf(List<String> lines) {
        if (lines.contains("exit 0")) {
            return new Waiting(0, -1, 0);
        }
        if (!lines.contains("exit 100")) {
            return UNKNOWN;
        }
        int count = 0;
        for (String line : lines) {
            if (line.startsWith("Obsoleting")) {
                break;
            }
            // "name.arch  version  repository"; a line that starts with a space goes on with the one before.
            count += line.matches("\\S+\\.\\S+\\s+\\S+\\s+\\S+\\s*") ? 1 : 0;
        }
        return new Waiting(count, -1, 0);
    }

    /** How many days ago the lists were asked for, or -1 when unknown. */
    public long age(long now) {
        return listed <= 0 ? -1 : Math.max(0, (now - listed) / 86_400);
    }
}
