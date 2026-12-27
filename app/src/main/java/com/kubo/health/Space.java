package com.kubo.health;

import com.kubo.files.ShellQuote;
import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.kubo.i18n.Words.t;

/**
 * What a disk can be rid of without a program missing it: what is kept to be installed again, journals nobody reads any
 * more, images no container uses. Each with its size, what goes with it, and the command that does it.
 */
public final class Space {

    /** What can go, and what is lost with it. */
    public enum Kind {
        PACKAGES("packages already installed", "fetched again if they are needed"),
        IMAGES("images no container uses", "fetched again if they are needed"),
        BUILDS("what docker keeps from its builds", "the next build takes longer"),
        CONTAINER_LOGS("logs of the containers", "what they wrote until now is lost"),
        APP_LOGS("logs of the apps", "what they wrote until now is lost"),
        JOURNAL("journal of the system", "its last 100 MB stay"),
        OLD_LOGS("older logs", "what is in /var/log for today stays"),
        CRASHES("memory of programs that crashed", "only useful to find out why");

        private final String words;
        private final String lost;

        Kind(String words, String lost) {
            this.words = words;
            this.lost = lost;
        }

        public String words() {
            return t(words);
        }

        public String lost() {
            return t(lost);
        }
    }

    /**
     * @param mount the filesystem it is on
     * @param what  how it is told from others of its kind: the program that keeps it, or its folder
     */
    public record Room(Kind kind, long bytes, String mount, String what) {
    }

    static final String MARK = "sh -s  # kubo space";

    private static final String OLD_LOGS = "find /var/log -xdev -type f \\( -name '*.gz' -o -name '*.xz' -o -name '*.bz2' -o -name"
            + " '*.zst' -o -name '*.old' -o -name '*.[1-9]' \\)";

    static final String SCRIPT = String.join("\n",
            "LC_ALL=C; export LC_ALL",
            "say() { [ \"${3:-0}\" -gt 0 ] 2>/dev/null && printf '%s\\t%s\\t%s\\t%s\\n' \"$1\" \"$2\" \"$3\""
                    + " \"$(df -P \"$4\" 2>/dev/null | awk 'NR == 2 { print $6 }')\"; }",
            "size() { du -sxk \"$1\" 2>/dev/null | cut -f1; }",
            "all() { du -ck \"$@\" 2>/dev/null | tail -n 1 | cut -f1; }",
            "echo '@@space'",
            "for one in apt:/var/cache/apt/archives dnf:/var/cache/dnf dnf:/var/cache/libdnf5 yum:/var/cache/yum"
                    + " zypper:/var/cache/zypp apk:/var/cache/apk; do",
            "  [ -d \"${one#*:}\" ] && say PACKAGES \"${one%%:*}\" \"$(size \"${one#*:}\")\" \"${one#*:}\"",
            "done",
            "[ -d /var/log/journal ] && say JOURNAL journal \"$(size /var/log/journal)\" /var/log/journal",
            "say OLD_LOGS /var/log \"$(" + OLD_LOGS + " -exec du -k {} + 2>/dev/null | awk '{ s += $1 } END { print s + 0 }')\" /var/log",
            "for d in $PM2_HOME /root/.pm2 /home/*/.pm2; do [ -d \"$d/logs\" ] && say APP_LOGS \"$d/logs\" \"$(all \"$d\"/logs/*.log)\""
                    + " \"$d\"; done",
            "[ -d /var/lib/systemd/coredump ] && say CRASHES /var/lib/systemd/coredump \"$(size /var/lib/systemd/coredump)\""
                    + " /var/lib/systemd/coredump",
            "root=$(docker info -f '{{.DockerRootDir}}' 2>/dev/null)",
            "if [ -n \"$root\" ]; then",
            "  say CONTAINER_LOGS \"$root/containers\" \"$(all \"$root\"/containers/*/*-json.log)\" \"$root\"",
            "  echo \"@@docker\"; df -P \"$root\" 2>/dev/null | awk 'NR == 2 { print $6 }'",
            "  docker system df --format '{{.Type}}\\t{{.Reclaimable}}' 2>/dev/null",
            "fi",
            "echo '@@over'",
            "");

    private static final Pattern SIZE = Pattern.compile("^([\\d.]+)\\s*([kMGT]?)B");
    private static final long KEPT = 100L << 20;
    /** Not worth a click under that. */
    private static final long LITTLE = 20L << 20;

    private Space() {
    }

    /** What can go, the largest first. */
    static List<Room> parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("over")) {
            throw new IllegalArgumentException("not the answer of the script that looks for room");
        }
        List<Room> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String line : sections.getOrDefault("space", List.of())) {
            String[] f = line.split("\t", -1);
            if (f.length >= 4 && f[2].matches("\\d{1,15}") && seen.add(f[0] + f[1])) {
                Kind kind = Kind.valueOf(f[0]);
                all.add(new Room(kind, Long.parseLong(f[2]) * 1024 - (kind == Kind.JOURNAL ? KEPT : 0), f[3], f[1]));
            }
        }
        List<String> docker = sections.getOrDefault("docker", List.of());
        for (String line : docker) {
            String[] f = line.split("\t", -1);
            Kind kind = f[0].equals("Images") ? Kind.IMAGES : f[0].equals("Build Cache") ? Kind.BUILDS : null;
            if (kind != null && f.length > 1) {
                all.add(new Room(kind, bytes(f[1]), docker.get(0).strip(), "docker"));
            }
        }
        return all.stream().filter(one -> one.bytes() >= LITTLE).sorted(Comparator.comparingLong(Room::bytes).reversed()).toList();
    }

    /** "4.2GB (60%)", as Docker writes it: in thousands. */
    static long bytes(String said) {
        Matcher size = SIZE.matcher(said.strip());
        return !size.find() ? 0 : (long) (Double.parseDouble(size.group(1)) * switch (size.group(2)) {
            case "k" -> 1e3;
            case "M" -> 1e6;
            case "G" -> 1e9;
            case "T" -> 1e12;
            default -> 1;
        });
    }

    /** What frees it, as root. */
    static String command(Room room) {
        return switch (room.kind()) {
            case PACKAGES -> switch (room.what()) {
                case "apt" -> "apt-get clean";
                case "zypper" -> "zypper --non-interactive clean";
                case "apk" -> "apk cache clean";
                default -> room.what() + " clean packages";
            };
            case IMAGES -> "docker image prune -af";
            case BUILDS -> "docker builder prune -af";
            case JOURNAL -> "journalctl --rotate; journalctl --vacuum-size=100M";
            case OLD_LOGS -> OLD_LOGS + " -delete";
            // Emptied and not removed: the program goes on writing in the same file.
            case APP_LOGS -> "truncate -s 0 " + ShellQuote.quote(room.what()) + "/*.log";
            case CONTAINER_LOGS -> "truncate -s 0 " + ShellQuote.quote(room.what()) + "/*/*-json.log";
            case CRASHES -> "find /var/lib/systemd/coredump -xdev -type f -delete";
        };
    }

    /** Whether Docker does it itself, which an account of its group may ask without root. */
    static boolean docker(Room room) {
        return room.kind() == Kind.IMAGES || room.kind() == Kind.BUILDS;
    }

    /** How long it may take: the images of a server are many small files. */
    static int seconds(Room room) {
        return docker(room) ? 600 : 180;
    }
}
