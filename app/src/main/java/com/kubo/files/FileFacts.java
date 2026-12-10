package com.kubo.files;

import com.kubo.command.AdminPath;
import com.kubo.model.files.RemoteEntry;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everything the server says about one file or folder, read in one round trip: what it is, its times, its owner and
 * rights down to ACLs, attributes and capabilities, the disk it is on, and the rights of every folder on the way to
 * it. What takes time, sizing a folder, fingerprints, who has it open, where it comes from, is read when asked.
 *
 * <p>Nothing is guessed: a program the server lacks leaves its part unknown, and says which program it was.
 */
public record FileFacts(
        String path,
        Stat stat,
        Stat target,
        List<String> chain,
        String finalPath,
        boolean broken,
        String kind,
        String mime,
        String encoding,
        boolean fileTool,
        Text text,
        Mount mount,
        long diskSize,
        long diskFree,
        List<String> acl,
        boolean aclTool,
        String attributes,
        boolean attrTool,
        String capabilities,
        boolean capTool,
        String selinux,
        List<Step> walk,
        String me,
        List<Someone> services
) {

    /** What stat says. Times the filesystem does not keep are null. */
    public record Stat(String type, long size, long blocks, long blockSize, String octal, String symbolic,
                       String owner, String group, int uid, int gid, long inode, long links, String device,
                       Instant accessed, Instant modified, Instant changed, Instant born) {

        /** Bytes it takes on the disk, which is less than its size for a sparse file. */
        public long onDisk() {
            return blocks * 512;
        }

        public boolean isDirectory() {
            return type.equals("directory");
        }

        public boolean isLink() {
            return type.equals("symbolic link");
        }

        public boolean isFile() {
            return type.startsWith("regular");
        }
    }

    /**
     * Lines and line endings of a text file.
     *
     * @param shebang the first line of a script, "#!/bin/sh", empty otherwise
     */
    public record Text(long lines, long carriageReturns, boolean bom, boolean endsWithNewline, String shebang) {
    }

    /** The mount a path lives on. */
    public record Mount(String target, String source, String type, String options) {

        public boolean has(String option) {
            for (String word : options.split(",")) {
                if (word.equals(option)) {
                    return true;
                }
            }
            return false;
        }
    }

    /** A folder on the way, or the entry itself at the end: its mode and owners; unknown when it could not be read. */
    public record Step(String path, String octal, String owner, String group, int uid, int gid, String type,
                       boolean acl, boolean known) {

        public int mode() {
            try {
                return Integer.parseInt(octal, 8);
            } catch (NumberFormatException e) {
                return -1;
            }
        }
    }

    /** An account of the server: its name, id and groups. */
    public record Someone(String name, int uid, List<String> groups) {
    }

    private static final String STAT = "%F|%s|%b|%B|%a|%A|%U|%G|%u|%g|%i|%h|%D|%X|%Y|%Z|%W";

    /** Accounts services run as, looked for to say whether they can reach a path. */
    static final String SERVICES = "www-data nginx apache http caddy postgres mysql redis git nobody";

    // Commands

    /** The facts of a path in one round trip, sections marked with "@@". */
    public static String command(String path) {
        StringBuilder walk = new StringBuilder();
        for (String step : ancestry(path)) {
            walk.append(' ').append(ShellQuote.quote(step));
        }
        return AdminPath.with("P=" + ShellQuote.quote(path) + "; S='" + STAT + "'; "
                + "if [ ! -e \"$P\" ] && [ ! -L \"$P\" ]; then echo 'No such file or folder' >&2; exit 2; fi; "
                + "echo '@@stat'; stat -c \"$S\" -- \"$P\"; "
                + "if [ -L \"$P\" ]; then echo '@@target'; stat -L -c \"$S\" -- \"$P\" 2>/dev/null; "
                + "echo '@@chain'; R=$P; i=0; while [ -L \"$R\" ] && [ $i -lt 40 ]; do T=$(readlink -- \"$R\"); "
                + "printf '%s\\n' \"$T\"; case \"$T\" in /*) R=$T;; *) R=$(dirname -- \"$R\")/$T;; esac; "
                + "i=$((i+1)); done; echo \"@@final $(readlink -f -- \"$P\")\"; "
                + "if [ ! -e \"$P\" ]; then echo '@@broken'; fi; fi; "
                + "echo '@@kind'; if command -v file >/dev/null 2>&1; then "
                + "file -bL -- \"$P\" 2>/dev/null | head -n 1; file -bL --mime-type -- \"$P\" 2>/dev/null | head -n 1; "
                + "file -bL --mime-encoding -- \"$P\" 2>/dev/null | head -n 1; else echo '@@nofile'; fi; "
                + "if [ -f \"$P\" ] && [ -r \"$P\" ] && [ \"$(stat -L -c %s -- \"$P\")\" -le 67108864 ]; then "
                + "echo '@@text'; printf '%s|%s|%s|%s\\n' \"$(wc -l < \"$P\")\" \"$(tr -cd '\\r' < \"$P\" | wc -c)\" "
                + "\"$(head -c 3 -- \"$P\" | od -An -tx1 | tr -d ' \\n')\" "
                + "\"$(tail -c 1 -- \"$P\" | od -An -tx1 | tr -d ' \\n')\"; "
                + "if [ \"$(head -c 2 -- \"$P\")\" = '#!' ]; then echo \"@@shebang $(head -n 1 -- \"$P\" | head -c 200)\"; fi; "
                + "fi; "
                + "echo '@@mount'; if command -v findmnt >/dev/null 2>&1; then "
                + "findmnt -n -P -T \"$P\" -o TARGET,SOURCE,FSTYPE,OPTIONS 2>/dev/null | head -n 1; else "
                + "df -PT -- \"$P\" 2>/dev/null | awk 'NR==2{print \"TARGET=\\\"\" $7 \"\\\" SOURCE=\\\"\" $1 "
                + "\"\\\" FSTYPE=\\\"\" $2 \"\\\" OPTIONS=\\\"\\\"\"}'; fi; "
                + "echo \"@@df $(df -Pk -- \"$P\" 2>/dev/null | awk 'NR==2{print $2\" \"$4}')\"; "
                + "echo '@@acl'; if command -v getfacl >/dev/null 2>&1; then getfacl -p --omit-header -- \"$P\" 2>/dev/null; "
                + "else echo '@@noacl'; fi; "
                + "echo '@@attr'; if command -v lsattr >/dev/null 2>&1; then lsattr -d \"$P\" 2>&1 | head -n 1; "
                + "else echo '@@noattr'; fi; "
                + "echo '@@cap'; if command -v getcap >/dev/null 2>&1; then getcap \"$P\" 2>/dev/null; "
                + "else echo '@@nocap'; fi; "
                + "echo \"@@selinux $(ls -Zd -- \"$P\" 2>/dev/null | awk '{print $1}')\"; "
                + "echo '@@walk'; for X in" + walk + "; do L=$(stat -L -c '%a|%U|%G|%u|%g|%F' -- \"$X\" 2>/dev/null) "
                + "|| L='?'; A=$(ls -ldnL -- \"$X\" 2>/dev/null | cut -c11); printf '%s|%s|%s\\n' \"$X\" \"$L\" \"$A\"; done; "
                // Run through sudo, the account that logged in is SUDO_USER.
                + "M=${SUDO_USER:-$(id -un)}; echo \"@@me $M\"; "
                + "echo '@@who'; for U in \"$M\" " + SERVICES + " \"$(stat -L -c %U -- \"$P\" 2>/dev/null)\"; do "
                + "if [ -n \"$U\" ] && id -u \"$U\" >/dev/null 2>&1; then "
                + "printf '%s|%s|%s\\n' \"$U\" \"$(id -u \"$U\")\" \"$(id -Gn \"$U\" | tr ' ' ',')\"; fi; done; "
                + "true");
    }

    /** A fingerprint of a file: sha256, sha1 or md5. */
    public static String sum(String path, String algorithm) {
        if (!algorithm.equals("sha256") && !algorithm.equals("sha1") && !algorithm.equals("md5")) {
            throw new IllegalArgumentException(algorithm);
        }
        return algorithm + "sum -- " + ShellQuote.quote(path) + " | cut -d ' ' -f 1";
    }

    /** What a folder holds: its size, on disk too, how many files and folders, the largest inside, by kind. */
    public static String folder(String path) {
        String quoted = ShellQuote.quote(path);
        return "P=" + quoted + "; "
                + "echo \"@@size $(du -sb -- \"$P\" 2>/dev/null | cut -f1)\"; "
                + "echo \"@@disk $(du -sB1 -- \"$P\" 2>/dev/null | cut -f1)\"; "
                + "echo \"@@files $(find \"$P\" -xdev -type f 2>/dev/null | head -n 2000000 | wc -l)\"; "
                + "echo \"@@folders $(find \"$P\" -xdev -mindepth 1 -type d 2>/dev/null | head -n 2000000 | wc -l)\"; "
                + "if find --version 2>/dev/null | head -n 1 | grep -q GNU; then "
                + "echo \"@@denied $(find \"$P\" -xdev ! -readable 2>/dev/null | head -n 100000 | wc -l)\"; fi; "
                + "echo '@@largest'; du -ab --max-depth=1 -- \"$P\" 2>/dev/null | sort -rn | head -n 7; "
                + "echo '@@types'; find \"$P\" -xdev -type f -printf '%s\\t%f\\n' 2>/dev/null | head -n 500000 "
                + "| awk -F '\\t' '{n=split($2,a,\".\"); e=(n>1&&a[1]!=\"\")?tolower(a[n]):\"-\"; b[e]+=$1; c[e]++} "
                + "END{for(e in b) print b[e]\"\\t\"c[e]\"\\t\"e}' | sort -rn | head -n 6";
    }

    /** Who has a path open: lsof, else fuser. */
    public static String users(String path) {
        String quoted = ShellQuote.quote(path);
        return AdminPath.with("if command -v lsof >/dev/null 2>&1; then echo '@@lsof'; lsof -w -F pcLu -- " + quoted
                + " 2>/dev/null; elif command -v fuser >/dev/null 2>&1; then echo '@@fuser'; fuser -v -- " + quoted
                + " 2>&1; else echo '@@none'; fi; true");
    }

    /** Where a path comes from: the package that installed it and whether it changed since, git, Docker. */
    public static String origin(String path) {
        String quoted = ShellQuote.quote(path);
        return AdminPath.with("P=" + quoted + "; echo '@@package'; "
                + "if command -v dpkg >/dev/null 2>&1; then "
                // dpkg knows a file by the path its package gave: /bin/tar where /bin leads to /usr/bin, or the
                // other way round. The path, where its links lead, and the other half of /usr are tried in turn.
                + "L=$(readlink -f -- \"$P\" 2>/dev/null); [ \"$L\" = \"$P\" ] && L=; O=; F=; "
                + "for Q in \"$P\" \"$L\"; do [ -n \"$Q\" ] || continue; "
                + "case \"$Q\" in /usr/bin/*|/usr/sbin/*|/usr/lib*) A=${Q#/usr};; /bin/*|/sbin/*|/lib*) A=/usr$Q;; "
                + "*) A=;; esac; for R in \"$Q\" \"$A\"; do [ -n \"$R\" ] || continue; "
                + "O=$(dpkg -S \"$R\" 2>/dev/null | awk -v p=\"$R\" 'index($0, \": \" p) && substr($0, length($0) - length(p) + 1) == p "
                + "{sub(/: .*/, \"\"); print; exit}'); "
                + "if [ -n \"$O\" ]; then F=$R; break 2; fi; done; done; "
                + "if [ -n \"$O\" ]; then echo \"dpkg|$O\"; for K in $(echo \"$O\" | tr ',' ' '); do "
                + "dpkg -V \"$K\" 2>/dev/null | awk -v p=\"$F\" '$NF==p{print \"@@modified \" $1}'; done; fi; "
                + "elif command -v rpm >/dev/null 2>&1; then "
                + "O=$(rpm -qf \"$P\" 2>/dev/null) && echo \"rpm|$O\" && rpm -Vf \"$P\" 2>/dev/null "
                + "| awk -v p=\"$P\" '$NF==p{print \"@@modified \" $1}'; fi; "
                + "echo '@@git'; if command -v git >/dev/null 2>&1; then "
                + "if [ -d \"$P\" ]; then G=$P; else G=$(dirname -- \"$P\"); fi; "
                + "if T=$(git -C \"$G\" rev-parse --show-toplevel 2>/dev/null); then echo \"@@repo $T\"; "
                + "echo \"@@branch $(git -C \"$G\" rev-parse --abbrev-ref HEAD 2>/dev/null)\"; "
                + "echo \"@@status $(git -C \"$G\" status --porcelain=v1 -- \"$P\" 2>/dev/null | head -n 1 | cut -c1-2)\"; "
                + "git -C \"$G\" log -1 --format='@@last %h|%an|%ad|%s' --date=short -- \"$P\" 2>/dev/null; fi; fi; "
                + "echo '@@docker'; if command -v docker >/dev/null 2>&1; then "
                + "L=$(docker ps --format '{{.ID}}' 2>&1); case \"$L\" in *ermission*denied*) echo '@@denied';; *) "
                + "for C in $L; do docker inspect --format '{{.Name}}|{{range .Mounts}}{{.Source}}>{{.Destination}};{{end}}' "
                + "\"$C\" 2>/dev/null; done;; esac; fi; true");
    }

    // Reading the answers

    public static Optional<FileFacts> parse(String path, String output) {
        Map<String, List<String>> sections = sections(output);
        List<String> statLines = sections.getOrDefault("stat", List.of());
        Stat stat = statLines.isEmpty() ? null : stat(statLines.get(0));
        if (stat == null) {
            return Optional.empty();
        }
        List<String> targetLines = sections.getOrDefault("target", List.of());
        Stat target = targetLines.isEmpty() ? null : stat(targetLines.get(0));
        String finalPath = first(sections, "final");
        List<String> kindLines = sections.getOrDefault("kind", List.of());
        boolean fileTool = !(kindLines.size() == 1 && kindLines.get(0).equals("@@nofile"));
        String kind = fileTool && !kindLines.isEmpty() ? kindLines.get(0) : "";
        String mime = fileTool && kindLines.size() > 1 ? kindLines.get(1) : "";
        String encoding = fileTool && kindLines.size() > 2 ? kindLines.get(2) : "";
        Text text = text(sections.get("text"), first(sections, "shebang"));
        Mount mount = mount(sections.getOrDefault("mount", List.of()));
        String[] df = first(sections, "df").split("\\s+");
        long size = df.length == 2 ? number(df[0]) * 1024 : -1;
        long free = df.length == 2 ? number(df[1]) * 1024 : -1;
        List<String> aclLines = sections.getOrDefault("acl", List.of());
        boolean aclTool = !(aclLines.size() == 1 && aclLines.get(0).equals("@@noacl"));
        List<String> attrLines = sections.getOrDefault("attr", List.of());
        boolean attrTool = !(attrLines.size() == 1 && attrLines.get(0).equals("@@noattr"));
        String attributes = attrTool && !attrLines.isEmpty() && !attrLines.get(0).startsWith("lsattr")
                ? attrLines.get(0).split("\\s+")[0] : "";
        List<String> capLines = sections.getOrDefault("cap", List.of());
        boolean capTool = !(capLines.size() == 1 && capLines.get(0).equals("@@nocap"));
        String capabilities = capTool && !capLines.isEmpty() ? capabilitiesOf(capLines.get(0)) : "";
        String selinux = first(sections, "selinux");
        if (selinux.equals("?")) {
            selinux = "";
        }
        return Optional.of(new FileFacts(path, stat, target, sections.getOrDefault("chain", List.of()), finalPath,
                sections.containsKey("broken"), kind, mime, encoding, fileTool, text, mount, size, free,
                aclTool ? aclLines.stream().filter(line -> !line.isBlank()).toList() : List.of(), aclTool,
                attributes, attrTool, capabilities, capTool, selinux, walk(sections.getOrDefault("walk", List.of())),
                first(sections, "me"), services(sections.getOrDefault("who", List.of()))));
    }

    /** True when the ACL says more than the mode: a named user or group, or defaults. */
    public boolean extendedAcl() {
        return acl.stream().anyMatch(line -> line.startsWith("default:") || line.matches("(user|group):[^:]+:.*"));
    }

    /** A text file, not a binary one, as far as file could tell. */
    public boolean isText() {
        return text != null && (encoding.isEmpty() ? true : !encoding.equals("binary"));
    }

    /** What sizing a folder found. Counts that could not be read are -1. */
    public record FolderSize(long bytes, long onDisk, long files, long folders, long denied,
                             List<Map.Entry<String, Long>> largest, List<Kind> kinds) {
    }

    /** Files of one ending inside a folder: their bytes and how many. */
    public record Kind(String ending, long bytes, long count) {
    }

    public static FolderSize parseFolder(String path, String output) {
        Map<String, List<String>> sections = sections(output);
        List<Map.Entry<String, Long>> largest = new ArrayList<>();
        String self = path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        for (String line : sections.getOrDefault("largest", List.of())) {
            int tab = line.indexOf('\t');
            if (tab <= 0) {
                continue;
            }
            String where = line.substring(tab + 1);
            if (where.equals(self)) {
                continue;
            }
            largest.add(Map.entry(RemoteEntry.folder(where).name(), number(line.substring(0, tab))));
        }
        List<Kind> kinds = new ArrayList<>();
        for (String line : sections.getOrDefault("types", List.of())) {
            String[] parts = line.split("\t");
            if (parts.length == 3) {
                kinds.add(new Kind(parts[2], number(parts[0]), number(parts[1])));
            }
        }
        return new FolderSize(number(first(sections, "size")), number(first(sections, "disk")),
                number(first(sections, "files")), number(first(sections, "folders")),
                sections.containsKey("denied") ? number(first(sections, "denied")) : -1, largest, kinds);
    }

    /** A process holding a path open. */
    public record Holder(long pid, String command, String user) {
    }

    /**
     * Who has a path open, or empty when neither lsof nor fuser is on the server.
     */
    public static Optional<List<Holder>> parseUsers(String output) {
        List<String> lines = output.lines().toList();
        if (lines.isEmpty() || lines.get(0).equals("@@none")) {
            return Optional.empty();
        }
        List<Holder> holders = new ArrayList<>();
        if (lines.get(0).equals("@@lsof")) {
            long pid = -1;
            String command = "";
            String user = "";
            for (String line : lines.subList(1, lines.size())) {
                if (line.isEmpty()) {
                    continue;
                }
                char field = line.charAt(0);
                String value = line.substring(1);
                switch (field) {
                    case 'p' -> {
                        if (pid >= 0) {
                            holders.add(new Holder(pid, command, user));
                        }
                        pid = number(value);
                        command = "";
                        user = "";
                    }
                    case 'c' -> command = value;
                    case 'L' -> user = value;
                    case 'u' -> {
                        if (user.isEmpty()) {
                            user = value;
                        }
                    }
                    default -> {
                    }
                }
            }
            if (pid >= 0) {
                holders.add(new Holder(pid, command, user));
            }
            return Optional.of(holders);
        }
        // fuser -v: "/path:   root   1234 f.... nginx", the path only on the first line.
        Pattern row = Pattern.compile("^(?:\\S*:)?\\s*(\\S+)\\s+(\\d+)\\s+\\S+\\s+(.+)$");
        for (String line : lines.subList(1, lines.size())) {
            Matcher match = row.matcher(line.strip());
            if (match.matches() && !match.group(1).equals("USER")) {
                holders.add(new Holder(number(match.group(2)), match.group(3).strip(), match.group(1)));
            }
        }
        return Optional.of(holders);
    }

    /** Where a path comes from. Empty texts for what was not found. */
    public record Origin(String manager, String packageName, String modified, String repository, String branch,
                         String status, String lastCommit, List<String> containers, boolean dockerDenied) {
    }

    public static Origin parseOrigin(String path, String output) {
        Map<String, List<String>> sections = sections(output);
        String manager = "";
        String name = "";
        for (String line : sections.getOrDefault("package", List.of())) {
            if (line.startsWith("dpkg|") || line.startsWith("rpm|")) {
                manager = line.substring(0, line.indexOf('|'));
                name = line.substring(line.indexOf('|') + 1);
            }
        }
        List<String> containers = new ArrayList<>();
        boolean denied = false;
        for (String line : sections.getOrDefault("docker", List.of())) {
            if (line.equals("@@denied")) {
                denied = true;
                continue;
            }
            int bar = line.indexOf('|');
            if (bar < 0) {
                continue;
            }
            String container = line.substring(0, bar).replaceFirst("^/", "");
            for (String mount : line.substring(bar + 1).split(";")) {
                int arrow = mount.indexOf('>');
                if (arrow <= 0) {
                    continue;
                }
                String source = mount.substring(0, arrow);
                if (path.equals(source) || path.startsWith(source.endsWith("/") ? source : source + "/")) {
                    containers.add(container + "  " + mount.substring(arrow + 1)
                            + path.substring(Math.min(path.length(), source.length())));
                } else if (source.startsWith(path + "/")) {
                    containers.add(container + "  " + mount.substring(arrow + 1));
                }
            }
        }
        return new Origin(manager, name, first(sections, "modified"), first(sections, "repo"),
                first(sections, "branch"), first(sections, "status"), first(sections, "last"),
                containers.stream().distinct().toList(), denied);
    }

    // Pieces

    /** "/home/xana/a" gives "/", "/home", "/home/xana", "/home/xana/a". */
    static List<String> ancestry(String path) {
        List<String> steps = new ArrayList<>();
        steps.add("/");
        StringBuilder walked = new StringBuilder();
        for (String part : path.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            walked.append('/').append(part);
            steps.add(walked.toString());
        }
        return steps;
    }

    /** Lines under each "@@name" marker; a marker with a value on its own line ("@@final /x") holds that value. */
    static Map<String, List<String>> sections(String output) {
        Map<String, List<String>> sections = new LinkedHashMap<>();
        List<String> current = null;
        for (String line : output.split("\n", -1)) {
            String text = line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
            Matcher marker = Pattern.compile("^@@([a-z]+)(?: (.*))?$").matcher(text);
            if (marker.matches() && !text.startsWith("@@no") && !text.equals("@@denied")) {
                current = new ArrayList<>();
                sections.put(marker.group(1), current);
                if (marker.group(2) != null) {
                    current.add(marker.group(2));
                }
                continue;
            }
            if (current != null && !text.isEmpty()) {
                current.add(text);
            }
        }
        return sections;
    }

    private static String first(Map<String, List<String>> sections, String name) {
        List<String> lines = sections.get(name);
        return lines == null || lines.isEmpty() ? "" : lines.get(0).strip();
    }

    static Stat stat(String line) {
        String[] f = line.split("\\|", -1);
        if (f.length < 17) {
            return null;
        }
        try {
            return new Stat(f[0], number(f[1]), number(f[2]), number(f[3]), f[4], f[5], f[6], f[7],
                    (int) number(f[8]), (int) number(f[9]), number(f[10]), number(f[11]), f[12],
                    instant(f[13]), instant(f[14]), instant(f[15]), instant(f[16]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Text text(List<String> lines, String shebang) {
        if (lines == null || lines.isEmpty()) {
            return null;
        }
        String[] f = lines.get(0).split("\\|", -1);
        if (f.length != 4) {
            return null;
        }
        return new Text(number(f[0].strip()), number(f[1].strip()), f[2].startsWith("efbbbf"),
                f[3].equals("0a"), shebang);
    }

    private static Mount mount(List<String> lines) {
        if (lines.isEmpty()) {
            return null;
        }
        Map<String, String> pairs = new LinkedHashMap<>();
        Matcher pair = Pattern.compile("([A-Z]+)=\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(lines.get(0));
        while (pair.find()) {
            pairs.put(pair.group(1), pair.group(2).replace("\\x20", " "));
        }
        if (!pairs.containsKey("TARGET")) {
            return null;
        }
        return new Mount(pairs.get("TARGET"), pairs.getOrDefault("SOURCE", ""), pairs.getOrDefault("FSTYPE", ""),
                pairs.getOrDefault("OPTIONS", ""));
    }

    private static List<Step> walk(List<String> lines) {
        List<Step> steps = new ArrayList<>();
        for (String line : lines) {
            String[] f = line.split("\\|", -1);
            if (f.length >= 3 && f[1].equals("?")) {
                steps.add(new Step(f[0], "", "", "", -1, -1, "", false, false));
                continue;
            }
            if (f.length < 8) {
                continue;
            }
            steps.add(new Step(f[0], f[1], f[2], f[3], (int) number(f[4]), (int) number(f[5]), f[6],
                    f[7].strip().equals("+"), true));
        }
        return steps;
    }

    private static List<Someone> services(List<String> lines) {
        Map<String, Someone> found = new LinkedHashMap<>();
        for (String line : lines) {
            String[] f = line.split("\\|", -1);
            if (f.length == 3 && !f[0].isEmpty()) {
                found.putIfAbsent(f[0], new Someone(f[0], (int) number(f[1]), List.of(f[2].split(","))));
            }
        }
        return List.copyOf(found.values());
    }

    /** The account that logged in, when the server named it. */
    public Optional<Someone> you() {
        return services.stream().filter(someone -> someone.name().equals(me)).findFirst();
    }

    /** The accounts worth walking the path as: whoever owns it, then the services found, not you. */
    public List<Someone> others() {
        List<Someone> others = new ArrayList<>();
        String owner = (target != null ? target : stat).owner();
        services.stream().filter(someone -> someone.name().equals(owner) && !owner.equals(me)).forEach(others::add);
        services.stream().filter(someone -> !someone.name().equals(owner) && !someone.name().equals(me))
                .forEach(others::add);
        return others;
    }

    /** "/usr/bin/ping cap_net_raw=ep" or "/usr/bin/ping = cap_net_raw+ep" gives the capabilities. */
    private static String capabilitiesOf(String line) {
        String text = line.strip();
        int equals = text.indexOf(" = ");
        if (equals >= 0) {
            return text.substring(equals + 3).strip();
        }
        int space = text.lastIndexOf(' ');
        return space < 0 ? "" : text.substring(space + 1).strip();
    }

    private static Instant instant(String seconds) {
        long value = number(seconds);
        return value <= 0 ? null : Instant.ofEpochSecond(value);
    }

    static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
