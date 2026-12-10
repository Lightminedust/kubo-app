package com.kubo.conf;

import com.kubo.conf.ConfReading.Builder;
import com.kubo.conf.ConfReading.DoorKind;
import com.kubo.conf.ConfReading.Fix;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Level;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Setting;
import com.kubo.conf.ConfReading.Sign;
import com.kubo.shell.ShellSecrets;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A systemd unit read the way systemd reads it: sections, keys whose case matters, lines continued with a
 * backslash, a program after its prefixes. What starts it (the machine starting, a timer, a socket, a path), what it
 * runs and as whom, what it waits for; and what systemd would refuse or quietly do otherwise.
 */
final class UnitRead {

    private UnitRead() {
    }

    static final Set<String> EXEC = Set.of("ExecStart", "ExecStartPre", "ExecStartPost", "ExecStop", "ExecStopPost",
            "ExecReload", "ExecCondition");
    private static final Set<String> RELATIONS = Set.of("After", "Before", "Requires", "Wants", "BindsTo", "PartOf",
            "Requisite", "Conflicts", "Upholds", "OnFailure", "OnSuccess", "PropagatesReloadTo", "ReloadPropagatedFrom");
    private static final Set<String> WATCHES = Set.of("PathExists", "PathExistsGlob", "PathChanged", "PathModified",
            "DirectoryNotEmpty");
    private static final Set<String> TIMES = Set.of("OnCalendar", "OnActiveSec", "OnBootSec", "OnStartupSec",
            "OnUnitActiveSec", "OnUnitInactiveSec");
    private static final Pattern ASSIGNMENT = Pattern.compile("\"([A-Za-z_][A-Za-z0-9_]*)=([^\"]*)\"|([A-Za-z_][A-Za-z0-9_]*)=(\\S*)");
    private static final Pattern SECRET_NAME = Pattern.compile(
            "(?i).*(password|passwd|passphrase|secret|token|api_?key|private_?key|credentials?).*");

    static void read(Builder b) {
        String unit = unitName(b.path);
        boolean dropIn = b.path.matches(".*\\.d/[^/]+\\.conf$");
        String type = type(dropIn ? changedUnit(b.path) : unit);

        List<Setting> all = settings(b);
        b.settings.addAll(all);
        Map<String, List<Setting>> byKey = new LinkedHashMap<>();
        for (Setting s : all) {
            byKey.computeIfAbsent(s.block() + "/" + s.key(), key -> new ArrayList<>()).add(s);
        }
        Map<String, int[]> sections = new LinkedHashMap<>();
        for (ConfReading.Block block : b.blocks) {
            sections.putIfAbsent(block.label(), new int[]{block.line(), block.end()});
        }

        Set<String> known = ConfWords.names(ConfKind.SYSTEMD);
        Map<String, String> lower = new LinkedHashMap<>();
        for (String name : known) {
            lower.put(name.toLowerCase(Locale.ROOT), name);
        }

        String user = "";
        boolean dynamic = false;
        String serviceType = "";
        String restart = "";
        List<Setting> starts = new ArrayList<>();
        for (Setting s : all) {
            String key = s.key();
            String value = s.value();
            if (!known.contains(key) && lower.containsKey(key.toLowerCase(Locale.ROOT))) {
                String right = lower.get(key.toLowerCase(Locale.ROOT));
                String line = b.line(s.line());
                int at = line.indexOf(key);
                b.find(Kind.KEY_CASE, Level.RISK, s.line(), key, right, 0,
                        new Fix(right, ConfReading.replaceLine(s.line(),
                                line.substring(0, at) + right + line.substring(at + key.length()))));
                key = right;
            }
            if (EXEC.contains(key)) {
                exec(b, s, key);
                if (key.equals("ExecStart") && s.block().equals("Service")) {
                    if (value.isBlank()) {
                        starts.clear();
                    } else {
                        starts.add(s);
                    }
                }
                continue;
            }
            switch (key) {
                case "User" -> {
                    user = value;
                    b.link(LinkKind.ACCOUNT, value, "user", s.line(), -1, "");
                    b.say(s.line(), Sign.ACCOUNT, value);
                }
                case "Group" -> {
                    b.link(LinkKind.ACCOUNT, value, "group", s.line(), -1, "");
                    b.say(s.line(), Sign.ACCOUNT, value);
                }
                case "DynamicUser" -> dynamic = value.matches("(?i)yes|true|1|on");
                case "Type" -> serviceType = value;
                case "Restart" -> {
                    restart = value;
                    b.say(s.line(), Sign.SETTING, value);
                    if (!value.equals("no")) {
                        b.verbs.add("restarts");
                    }
                }
                case "WorkingDirectory", "RootDirectory", "RuntimeDirectory", "StateDirectory" -> {
                    boolean optional = value.startsWith("-");
                    String folder = optional ? value.substring(1) : value;
                    if (key.equals("RuntimeDirectory") || key.equals("StateDirectory")) {
                        folder = (key.equals("RuntimeDirectory") ? "/run/" : "/var/lib/") + folder.split("\\s+")[0];
                    }
                    if (!folder.startsWith("/") && !folder.startsWith("~") && !folder.startsWith("%")) {
                        b.find(Kind.RELATIVE_PATH, Level.RISK, s.line(), folder);
                    }
                    b.link(LinkKind.FOLDER, folder, optional ? "optional" : key.equals("WorkingDirectory") ? "" : key,
                            s.line(), -1, "");
                    b.say(s.line(), Sign.FOLDER, folder);
                }
                case "EnvironmentFile" -> {
                    boolean optional = value.startsWith("-");
                    String file = optional ? value.substring(1) : value;
                    if (!file.startsWith("/") && !file.startsWith("%")) {
                        b.find(Kind.RELATIVE_PATH, Level.RISK, s.line(), file);
                    }
                    b.link(LinkKind.PATH, file, optional ? "env optional" : "env", s.line(), -1, "");
                    b.say(s.line(), Sign.FILE, file);
                }
                case "Environment" -> environment(b, s);
                case "ReadWritePaths", "ReadOnlyPaths", "InaccessiblePaths", "BindPaths", "BindReadOnlyPaths" -> {
                    for (String one : value.split("\\s+")) {
                        String path = one.replaceFirst("^[-+]", "").split(":")[0];
                        if (path.startsWith("/")) {
                            b.link(LinkKind.FOLDER, path, key, s.line(), -1, "");
                        }
                    }
                    b.say(s.line(), Sign.FOLDER, value);
                }
                case "StandardOutput", "StandardError" -> {
                    Matcher file = Pattern.compile("^(file|append|truncate):(.+)$").matcher(value);
                    if (file.matches()) {
                        b.link(LinkKind.LOG, file.group(2), key.equals("StandardOutput") ? "output" : "errors",
                                s.line(), -1, "");
                        b.say(s.line(), Sign.LOG, file.group(2));
                    }
                }
                case "Unit" -> {
                    b.link(LinkKind.UNIT, value, "starts", s.line(), -1, "");
                    b.say(s.line(), Sign.UNIT, value);
                }
                case "WantedBy", "RequiredBy", "UpheldBy", "Alias", "Also" -> {
                    if (key.equals("WantedBy") || key.equals("RequiredBy") || key.equals("UpheldBy")) {
                        for (String target : value.split("\\s+")) {
                            if (target.isEmpty()) {
                                continue;
                            }
                            b.doors.add(new ConfReading.Door(DoorKind.BOOT, target, key, s.line(), -1, List.of()));
                        }
                        b.say(s.line(), Sign.BOOT, value);
                        b.verbs.add("runs at boot");
                    } else {
                        for (String other : value.split("\\s+")) {
                            b.link(LinkKind.UNIT, other, key, s.line(), -1, "");
                        }
                        b.say(s.line(), Sign.UNIT, value);
                    }
                }
                case "ListenStream", "ListenDatagram", "ListenSequentialPacket", "ListenFIFO" -> {
                    String proto = key.equals("ListenDatagram") ? "udp" : "tcp";
                    if (value.startsWith("/") || value.startsWith("@")) {
                        b.link(LinkKind.SOCKET, value, "listens", s.line(), -1, "");
                        b.doors.add(new ConfReading.Door(DoorKind.SOCKET, value, key, s.line(), -1, List.of()));
                    } else {
                        String port = value.contains(":") ? value.substring(value.lastIndexOf(':') + 1) : value;
                        String host = value.contains(":") ? value.substring(0, value.lastIndexOf(':')) : "*";
                        b.doors.add(new ConfReading.Door(DoorKind.SOCKET, value, proto, s.line(), -1,
                                port.matches("\\d+") ? List.of(proto + ":" + host + ":" + port) : List.of()));
                    }
                    b.say(s.line(), Sign.DOOR, value);
                    b.verbs.add("listens");
                }
                default -> {
                    if (RELATIONS.contains(key)) {
                        for (String other : value.split("\\s+")) {
                            b.link(LinkKind.UNIT, other, key, s.line(), -1, "");
                        }
                        b.say(s.line(), Sign.UNIT, value);
                    } else if (TIMES.contains(key)) {
                        b.doors.add(new ConfReading.Door(DoorKind.SCHEDULE, value, key, s.line(), -1, List.of()));
                        b.say(s.line(), Sign.SCHEDULE, key.equals("OnCalendar") ? value : key + " " + value);
                        b.verbs.add("runs on a schedule");
                    } else if (WATCHES.contains(key)) {
                        b.doors.add(new ConfReading.Door(DoorKind.WATCH, value, key, s.line(), -1, List.of()));
                        b.link(LinkKind.PATH, value, "watched", s.line(), -1, "");
                        b.say(s.line(), Sign.FILE, value);
                        b.verbs.add("watches a path");
                    } else {
                        b.sign(s.line(), Sign.SETTING);
                    }
                }
            }
        }

        boolean service = type.equals("service");
        boolean hasService = sections.containsKey("Service");
        boolean oneshot = serviceType.equals("oneshot");
        if (dropIn) {
            String changed = changedUnit(b.path);
            b.doors.add(new ConfReading.Door(DoorKind.CHANGES, changed, "drop-in", 1, -1, List.of()));
            b.link(LinkKind.UNIT, changed, "changes", 1, -1, "");
            b.verbs.add("changes a unit");
        }
        if (service && hasService && !dropIn && starts.isEmpty() && !oneshot) {
            b.find(Kind.NO_EXECSTART, Level.RISK, sections.get("Service")[0], "ExecStart");
        }
        if (starts.size() > 1 && !oneshot) {
            b.find(Kind.MANY_EXECSTART, Level.RISK, starts.get(1).line(), "ExecStart", "", starts.get(0).line(), null);
        }
        if (service && hasService && !dropIn && user.isEmpty() && !dynamic && !starts.isEmpty()) {
            b.find(Kind.AS_ROOT, Level.NOTE, starts.get(0).line(), "root");
        }
        if (service && hasService && !dropIn && restart.isEmpty() && !oneshot && !starts.isEmpty()) {
            int last = lastLine(b, sections.get("Service"));
            b.find(Kind.NO_RESTART, Level.NOTE, starts.get(0).line(), "Restart",
                    new Fix("Restart=on-failure", ConfReading.insertAfter(last, "Restart=on-failure")));
        }
        boolean startable = Set.of("service", "timer", "socket", "path").contains(type);
        if (startable && !dropIn && !sections.containsKey("Install") && !unit.contains("@.")) {
            String target = switch (type) {
                case "timer" -> "timers.target";
                case "socket" -> "sockets.target";
                case "path" -> "paths.target";
                default -> "multi-user.target";
            };
            int last = lastLine(b, new int[]{1, b.lines.length});
            b.find(Kind.NO_INSTALL, Level.NOTE, 0, type,
                    new Fix("WantedBy=" + target, ConfReading.insertAfter(last, "\n[Install]\nWantedBy=" + target)));
        }
        if (type.equals("timer") && byKey.keySet().stream().noneMatch(k -> k.endsWith("/Unit")) && !dropIn) {
            String fired = unit.replaceFirst("\\.timer$", ".service");
            b.link(LinkKind.UNIT, fired, "starts", sections.getOrDefault("Timer", new int[]{1})[0], -1, "");
        }
        if (type.equals("path") && byKey.keySet().stream().noneMatch(k -> k.endsWith("/Unit")) && !dropIn) {
            String fired = unit.replaceFirst("\\.path$", ".service");
            b.link(LinkKind.UNIT, fired, "starts", sections.getOrDefault("Path", new int[]{1})[0], -1, "");
        }
        if (!dropIn && startable && b.doors.stream().noneMatch(d -> d.kind() == DoorKind.BOOT)) {
            b.doors.add(0, new ConfReading.Door(DoorKind.MANUAL, unit, "", 1, -1, List.of()));
        }

        b.fact("unit", dropIn ? changedUnit(b.path) : unit);
        b.fact("type", (type.isEmpty() ? "" : type) + (serviceType.isEmpty() ? "" : " · " + serviceType));
        if (!starts.isEmpty()) {
            b.fact("runs", program(starts.get(starts.size() - 1).value()));
        }
        if (service && hasService && !dropIn) {
            b.fact("as", dynamic ? "DynamicUser" : user.isEmpty() ? "root" : user);
        } else if (!user.isEmpty()) {
            b.fact("as", user);
        }
        List<String> after = new ArrayList<>();
        for (Setting s : all) {
            if (s.key().equals("Requires") || s.key().equals("After") || s.key().equals("BindsTo")) {
                for (String other : s.value().split("\\s+")) {
                    if (!other.isEmpty() && !after.contains(other)) {
                        after.add(other);
                    }
                }
            }
        }
        b.fact("waits for", String.join("  ", after.stream().limit(4).toList()));
        if (!restart.isEmpty()) {
            b.fact("restart", restart);
        }
    }

    /** The settings of a unit, continued lines joined, each with its section; the sections become blocks. */
    static List<Setting> settings(Builder b) {
        List<Setting> out = new ArrayList<>();
        String section = "";
        int sectionBlock = -1;
        int k = 1;
        while (k <= b.lines.length) {
            String line = b.line(k);
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                k++;
                continue;
            }
            if (trimmed.startsWith("[")) {
                int close = trimmed.indexOf(']');
                section = close > 0 ? trimmed.substring(1, close).strip() : trimmed.substring(1);
                if (sectionBlock >= 0) {
                    close(b, sectionBlock, k - 1);
                }
                b.blocks.add(new ConfReading.Block("section", section, k, k, 0));
                sectionBlock = b.blocks.size() - 1;
                b.sign(k, Sign.BLOCK);
                k++;
                continue;
            }
            int first = k;
            StringBuilder joined = new StringBuilder();
            String part = trimmed;
            while (part.endsWith("\\") && k < b.lines.length) {
                joined.append(part, 0, part.length() - 1).append(' ');
                k++;
                part = b.line(k).strip();
                // A comment between continued lines is skipped by systemd.
                while ((part.startsWith("#") || part.startsWith(";")) && k < b.lines.length) {
                    k++;
                    part = b.line(k).strip();
                }
            }
            joined.append(part.endsWith("\\") ? part.substring(0, part.length() - 1) : part);
            String whole = joined.toString();
            int eq = whole.indexOf('=');
            if (eq > 0) {
                out.add(new Setting(whole.substring(0, eq).strip(), whole.substring(eq + 1).strip().replaceAll("\\s+", " "),
                        first, section));
            }
            k++;
        }
        if (sectionBlock >= 0) {
            close(b, sectionBlock, b.lines.length);
        }
        return out;
    }

    private static void close(Builder b, int index, int end) {
        ConfReading.Block block = b.blocks.get(index);
        int last = end;
        while (last > block.line() && b.line(last).isBlank()) {
            last--;
        }
        b.blocks.set(index, new ConfReading.Block(block.kind(), block.label(), block.line(), last, block.depth()));
    }

    private static int lastLine(Builder b, int[] range) {
        int last = Math.min(range[1], b.lines.length);
        while (last > range[0] && b.line(last).isBlank()) {
            last--;
        }
        return last;
    }

    /** An Exec line: the program after its prefixes, and the files its arguments name. */
    private static void exec(Builder b, Setting s, String key) {
        String value = s.value();
        if (value.isBlank()) {
            b.say(s.line(), Sign.SETTING, key + "=");
            return;
        }
        String program = program(value);
        String note = switch (key) {
            case "ExecStart" -> "start";
            case "ExecStartPre" -> "before";
            case "ExecStartPost" -> "after";
            case "ExecStop", "ExecStopPost" -> "stop";
            case "ExecReload" -> "reload";
            default -> "condition";
        };
        if (!program.startsWith("/") && !program.startsWith("%") && !program.startsWith("$")) {
            b.find(Kind.RELATIVE_PATH, Level.NOTE, s.line(), program);
        }
        b.link(LinkKind.PROGRAM, program, note, s.line(), -1, "");
        b.say(s.line(), Sign.PROGRAM, value);
        if (program.endsWith("/sh") || program.endsWith("/bash")) {
            Matcher script = Pattern.compile("(?:^|\\s)(/\\S+\\.sh)\\b").matcher(value);
            if (script.find()) {
                b.link(LinkKind.PROGRAM, script.group(1), "script", s.line(), -1, "");
            }
        }
        String[] words = value.split("\\s+");
        for (int k = 1; k < words.length; k++) {
            String word = words[k].replaceAll("^['\"]|['\"]$", "");
            int eq = word.indexOf('=');
            if (word.startsWith("-") && eq > 0) {
                word = word.substring(eq + 1);
            }
            if (word.startsWith("/") && word.length() > 1 && !word.contains("$") && !word.equals(program)
                    && !word.startsWith("/dev/")) {
                b.link(word.endsWith(".sh") ? LinkKind.PROGRAM : LinkKind.PATH, word,
                        word.endsWith(".sh") ? "script" : "argument", s.line(), -1, "");
            }
        }
    }

    /** The program of an Exec value, without the prefixes systemd reads before it: - @ : + !. */
    static String program(String value) {
        String v = value.strip();
        int k = 0;
        while (k < v.length() && "-@:+!|".indexOf(v.charAt(k)) >= 0) {
            k++;
        }
        String rest = v.substring(k).strip();
        int space = rest.indexOf(' ');
        return space < 0 ? rest : rest.substring(0, space);
    }

    /** Environment=: each variable said, and a secret written here is seen by anyone who can run systemctl show. */
    private static void environment(Builder b, Setting s) {
        Matcher m = ASSIGNMENT.matcher(s.value());
        List<String> names = new ArrayList<>();
        String line = b.line(s.line());
        int lineStart = b.starts[s.line() - 1];
        while (m.find()) {
            String name = m.group(1) != null ? m.group(1) : m.group(3);
            String value = m.group(1) != null ? m.group(2) : m.group(4);
            names.add(name);
            if (SECRET_NAME.matcher(name).matches() && !value.isEmpty() && !value.startsWith("$")
                    && !value.startsWith("%") && !name.matches("(?i).*(_file|_path|_dir)$")) {
                int at = line.indexOf(name + "=" + value);
                if (at >= 0) {
                    int start = lineStart + at + name.length() + 1;
                    b.secrets.add(new ShellSecrets.Secret(s.line(), start, start + value.length(), "password"));
                    b.sign(s.line(), Sign.SECRET);
                    b.find(Kind.SECRET_IN_UNIT, Level.WARN, s.line(), name);
                }
            }
        }
        b.say(s.line(), Sign.SETTING, String.join(" ", names));
    }

    /** The unit a file is: its name, or for a template instance its template's. */
    static String unitName(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** The unit a drop-in changes: the folder's name without ".d". */
    static String changedUnit(String path) {
        String folder = path.substring(0, Math.max(0, path.lastIndexOf('/')));
        String name = folder.substring(folder.lastIndexOf('/') + 1);
        return name.endsWith(".d") ? name.substring(0, name.length() - 2) : name;
    }

    static String type(String unit) {
        int dot = unit.lastIndexOf('.');
        return dot < 0 ? "" : unit.substring(dot + 1);
    }
}
