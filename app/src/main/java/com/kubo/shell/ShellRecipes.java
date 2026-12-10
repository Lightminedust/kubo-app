package com.kubo.shell;

import com.kubo.files.ShellQuote;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Blocks a script often needs, written right: a few fields filled in and the lines come out quoted the way the
 * shell reads them. What the script should do is asked in plain fields; the shell syntax is Kubo's to get right.
 */
public final class ShellRecipes {

    private ShellRecipes() {
    }

    public enum FieldType { TEXT, PATH, NUMBER, PATTERN, COMMAND }

    /** One thing a recipe asks. */
    public record Field(String key, String label, String value, FieldType type) {
    }

    /**
     * A block.
     *
     * @param top  true for what belongs at the top of the script, before the work: strict mode, a lock, a log
     * @param kind what the block does, for its colour
     */
    public record Recipe(String id, String title, ScriptReading.Act.Kind kind, boolean top, List<Field> fields,
                         Function<Map<String, String>, String> build) {

        /** The lines, with the fields given, the others at their defaults. */
        public String text(Map<String, String> given) {
            Map<String, String> values = new LinkedHashMap<>();
            for (Field field : fields) {
                String value = given == null ? null : given.get(field.key());
                values.put(field.key(), clean(field, value));
            }
            return build.apply(values);
        }

        public String text() {
            return text(Map.of());
        }
    }

    /** The recipes for a script read by this shell, named after this file. */
    public static List<Recipe> all(String interpreter, String fileName) {
        boolean bash = !"sh".equals(interpreter) && !"dash".equals(interpreter);
        String base = fileName == null || fileName.isBlank() ? "script"
                : fileName.replaceAll("\\.[A-Za-z0-9]+$", "").replaceAll("[^A-Za-z0-9._-]", "-");
        return List.of(
                new Recipe("strict", "stop at the first error", ScriptReading.Act.Kind.EXITS, true, List.of(),
                        values -> bash ? "set -euo pipefail\n" : "set -eu\n"),
                new Recipe("root", "stop unless root", ScriptReading.Act.Kind.EXITS, true, List.of(),
                        values -> """
                                if [ "$(id -u)" -ne 0 ]; then
                                  echo "run as root" >&2
                                  exit 1
                                fi
                                """),
                new Recipe("lock", "never twice at once", ScriptReading.Act.Kind.EXITS, true,
                        List.of(new Field("lock", "lock file", "/tmp/" + base + ".lock", FieldType.PATH)),
                        values -> "exec 9>" + dq(values.get("lock")) + "\n"
                                + "flock -n 9 || { echo \"already running\" >&2; exit 1; }\n"),
                new Recipe("log", "keep everything in a log", ScriptReading.Act.Kind.WRITES, true,
                        List.of(new Field("log", "log file", "/var/log/" + base + ".log", FieldType.PATH)),
                        values -> "exec >>" + dq(values.get("log")) + " 2>&1\n"
                                + "echo \"== $(date '+%F %T') start\"\n"),
                new Recipe("cleanup", "a work folder removed at the end", ScriptReading.Act.Kind.DELETES, true,
                        List.of(),
                        values -> "WORK=$(mktemp -d)\ntrap 'rm -rf \"$WORK\"' EXIT\n"),
                new Recipe("arguments", "arguments with defaults", ScriptReading.Act.Kind.OTHER, true,
                        List.of(new Field("first", "first argument", "TARGET", FieldType.TEXT),
                                new Field("firstValue", "default", "/srv/backups", FieldType.PATH),
                                new Field("second", "second argument", "DAYS", FieldType.TEXT),
                                new Field("secondValue", "default", "7", FieldType.TEXT)),
                        values -> {
                            StringBuilder out = new StringBuilder();
                            String first = name(values.get("first"), "TARGET");
                            out.append(first).append("=\"${1:-").append(inQuotes(values.get("firstValue")))
                                    .append("}\"\n");
                            String second = values.get("second");
                            if (!second.isBlank()) {
                                out.append(name(second, "DAYS")).append("=\"${2:-")
                                        .append(inQuotes(values.get("secondValue"))).append("}\"\n");
                            }
                            return out.toString();
                        }),
                new Recipe("options", "options -v and -f file", ScriptReading.Act.Kind.OTHER, true, List.of(),
                        values -> """
                                VERBOSE=0
                                FILE=""
                                while getopts "vf:" opt; do
                                  case "$opt" in
                                    v) VERBOSE=1 ;;
                                    f) FILE="$OPTARG" ;;
                                    *) echo "usage: $0 [-v] [-f file]" >&2; exit 2 ;;
                                  esac
                                done
                                shift $((OPTIND - 1))
                                """),
                new Recipe("each", "for each file", ScriptReading.Act.Kind.READS, false,
                        List.of(new Field("folder", "folder", "/var/log/app", FieldType.PATH),
                                new Field("pattern", "names", "*.log", FieldType.PATTERN)),
                        values -> "for f in " + dq(values.get("folder")) + "/" + glob(values.get("pattern"))
                                + "; do\n  [ -e \"$f\" ] || continue\n  echo \"$f\"\ndone\n"),
                new Recipe("older", "delete files older than", ScriptReading.Act.Kind.DELETES, false,
                        List.of(new Field("folder", "folder", "/var/log/app", FieldType.PATH),
                                new Field("pattern", "names", "*.log", FieldType.PATTERN),
                                new Field("days", "days", "14", FieldType.NUMBER)),
                        values -> "find " + dq(values.get("folder")) + " -type f -name "
                                + ShellQuote.quote(values.get("pattern")) + " -mtime +" + values.get("days")
                                + " -delete\n"),
                new Recipe("gzip", "compress old logs", ScriptReading.Act.Kind.PACKS, false,
                        List.of(new Field("folder", "folder", "/var/log/app", FieldType.PATH),
                                new Field("days", "days", "7", FieldType.NUMBER)),
                        values -> "find " + dq(values.get("folder")) + " -type f -name '*.log' -mtime +"
                                + values.get("days") + " -exec gzip -9 {} \\;\n"),
                new Recipe("backup", "back up a folder", ScriptReading.Act.Kind.PACKS, false,
                        List.of(new Field("source", "folder", "/var/www/site", FieldType.PATH),
                                new Field("into", "into", "/srv/backups", FieldType.PATH)),
                        values -> {
                            String source = values.get("source").replaceAll("/+$", "");
                            int slash = source.lastIndexOf('/');
                            String parent = slash <= 0 ? "/" : source.substring(0, slash);
                            String name = slash < 0 ? source : source.substring(slash + 1);
                            String stem = name.isEmpty() || name.contains("$") ? "backup" : name;
                            return "mkdir -p " + dq(values.get("into")) + "\n"
                                    + "tar -czf " + dqJoin(values.get("into"), stem + "-$(date +%F).tar.gz")
                                    + " -C " + dq(parent) + " " + dq(name.isEmpty() ? "." : name) + "\n";
                        }),
                new Recipe("keep", "keep only the newest", ScriptReading.Act.Kind.DELETES, false,
                        List.of(new Field("folder", "folder", "/srv/backups", FieldType.PATH),
                                new Field("pattern", "names", "*.tar.gz", FieldType.PATTERN),
                                new Field("count", "how many", "7", FieldType.NUMBER)),
                        values -> "find " + dq(values.get("folder")) + " -maxdepth 1 -type f -name "
                                + ShellQuote.quote(values.get("pattern")) + " -printf '%T@ %p\\n' \\\n"
                                + "  | sort -rn | tail -n +" + (Integer.parseInt(values.get("count")) + 1)
                                + " | cut -d' ' -f2- | xargs -r -d '\\n' rm -f --\n"),
                new Recipe("mysql", "save a MySQL database", ScriptReading.Act.Kind.DATABASE, false,
                        List.of(new Field("database", "database", "shop", FieldType.TEXT),
                                new Field("into", "into", "/srv/backups", FieldType.PATH)),
                        values -> "mysqldump --single-transaction --routines " + dq(values.get("database"))
                                + " | gzip > " + dqJoin(values.get("into"), stem(values.get("database"))
                                + "-$(date +%F).sql.gz") + "\n"),
                new Recipe("postgres", "save a PostgreSQL database", ScriptReading.Act.Kind.DATABASE, false,
                        List.of(new Field("database", "database", "shop", FieldType.TEXT),
                                new Field("into", "into", "/srv/backups", FieldType.PATH)),
                        values -> "runuser -u postgres -- pg_dump " + dq(values.get("database"))
                                + " | gzip > " + dqJoin(values.get("into"), stem(values.get("database"))
                                + "-$(date +%F).sql.gz") + "\n"),
                new Recipe("send", "send to another server", ScriptReading.Act.Kind.NETWORK, false,
                        List.of(new Field("source", "folder", "/srv/backups", FieldType.PATH),
                                new Field("host", "server", "backup@store.example.com", FieldType.TEXT),
                                new Field("into", "into", "/backups", FieldType.PATH)),
                        values -> "rsync -az " + dq(values.get("source").replaceAll("/+$", "") + "/") + " "
                                + dq(values.get("host") + ":" + values.get("into").replaceAll("/+$", "") + "/")
                                + "\n"),
                new Recipe("service", "restart a service when down", ScriptReading.Act.Kind.SERVICE, false,
                        List.of(new Field("service", "service", "nginx", FieldType.TEXT)),
                        values -> "if ! systemctl is-active --quiet " + dq(values.get("service")) + "; then\n"
                                + "  systemctl restart " + dq(values.get("service")) + "\n"
                                + "fi\n"),
                new Recipe("wait", "wait for a web address", ScriptReading.Act.Kind.NETWORK, false,
                        List.of(new Field("url", "address", "http://localhost:8080/health", FieldType.TEXT),
                                new Field("seconds", "seconds", "30", FieldType.NUMBER)),
                        values -> "for i in $(seq 1 " + values.get("seconds") + "); do\n"
                                + "  curl -fsS -o /dev/null " + dq(values.get("url")) + " && break\n"
                                + "  sleep 1\ndone\n"),
                new Recipe("retry", "try again when it fails", ScriptReading.Act.Kind.RUNS, false,
                        List.of(new Field("command", "command", "curl -fsS https://example.com",
                                        FieldType.COMMAND),
                                new Field("times", "times", "3", FieldType.NUMBER)),
                        values -> "for i in $(seq 1 " + values.get("times") + "); do\n"
                                + "  " + values.get("command") + " && break\n"
                                + "  sleep 5\ndone\n"),
                new Recipe("ask", "ask before going on", ScriptReading.Act.Kind.ASKS, false, List.of(),
                        values -> """
                                read -r -p "Go on? [y/N] " answer
                                case "$answer" in
                                  [yY]*) ;;
                                  *) exit 1 ;;
                                esac
                                """),
                new Recipe("disk", "stop when the disk is full", ScriptReading.Act.Kind.EXITS, false,
                        List.of(new Field("mount", "disk", "/", FieldType.PATH),
                                new Field("percent", "percent", "90", FieldType.NUMBER)),
                        values -> "used=$(df --output=pcent " + dq(values.get("mount"))
                                + " | tail -n 1 | tr -dc '0-9')\n"
                                + "if [ \"$used\" -ge " + values.get("percent") + " ]; then\n"
                                + "  echo \"disk " + inQuotes(values.get("mount")) + " is ${used}% full\" >&2\n"
                                + "  exit 1\nfi\n"),
                new Recipe("logger", "write in the system log", ScriptReading.Act.Kind.PRINTS, false,
                        List.of(new Field("tag", "name", base, FieldType.TEXT),
                                new Field("message", "message", "done", FieldType.TEXT)),
                        values -> "logger -t " + dq(values.get("tag")) + " " + dq(values.get("message")) + "\n"));
    }

    /** The recipe with this id, or null. */
    public static Recipe find(String id, String interpreter, String fileName) {
        for (Recipe recipe : all(interpreter, fileName)) {
            if (recipe.id().equals(id)) {
                return recipe;
            }
        }
        return null;
    }

    /**
     * Where a block goes in the text: at the caret's line for the work, after the first line and the settings
     * already at the top for the top blocks. Returns the offset to insert at.
     */
    public static int placeOf(Recipe recipe, String text, int caret) {
        if (!recipe.top()) {
            int lineStart = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
            int lineEnd = text.indexOf('\n', caret);
            lineEnd = lineEnd < 0 ? text.length() : lineEnd;
            // An empty line takes the block; otherwise it goes under the caret's line.
            if (text.substring(lineStart, lineEnd).isBlank()) {
                return lineStart;
            }
            return lineEnd < text.length() ? lineEnd + 1 : text.length();
        }
        // After the first line, the comments right under it and the settings already there.
        int at = 0;
        int offset = 0;
        String[] lines = text.split("\n", -1);
        for (int k = 0; k < lines.length; k++) {
            String line = lines[k].strip();
            boolean shebang = k == 0 && line.startsWith("#!");
            boolean setting = line.startsWith("set -") || line.startsWith("shopt ") || line.startsWith("exec ")
                    || line.startsWith("flock ") || line.startsWith("trap ") || line.startsWith("WORK=")
                    || line.startsWith("umask ");
            boolean comment = !shebang && line.startsWith("#");
            if (!shebang && !setting && !comment && !line.isEmpty()) {
                break;
            }
            int before = offset;
            offset = Math.min(text.length(), offset + lines[k].length() + 1);
            if (shebang || setting || comment && at == before) {
                at = offset;
            }
        }
        return Math.min(at, text.length());
    }

    /** The text with the block put in, on lines of its own, indented like the line it goes into. */
    public static String insert(String text, int at, String block) {
        String before = text.substring(0, at);
        String after = text.substring(at);
        String body = block.endsWith("\n") ? block : block + "\n";
        if (!before.isEmpty() && !before.endsWith("\n")) {
            body = "\n" + body;
        }
        int lineStart = before.lastIndexOf('\n') + 1;
        String indent = after.isEmpty() ? "" : leading(text.substring(lineStart));
        if (!indent.isEmpty() && before.endsWith("\n")) {
            StringBuilder indented = new StringBuilder();
            for (String line : body.split("\n", -1)) {
                if (indented.length() > 0) {
                    indented.append('\n');
                }
                indented.append(line.isEmpty() ? "" : indent + line);
            }
            body = indented.toString();
        }
        return before + body + after;
    }

    // Quoting

    private static String clean(Field field, String value) {
        String given = value == null ? "" : value.strip();
        if (given.isEmpty() && !field.key().equals("second")) {
            given = field.value();
        }
        if (field.type() == FieldType.NUMBER && !given.matches("\\d{1,6}")) {
            given = field.value();
        }
        if (given.contains("\n") || given.contains("\r")) {
            given = given.replaceAll("[\r\n]+", " ");
        }
        return given;
    }

    /** A value in double quotes: its variables still expand, nothing else does. "~/x" becomes "$HOME/x". */
    static String dq(String value) {
        return "\"" + inQuotes(value) + "\"";
    }

    /** A folder and a name after it, in one pair of quotes. */
    private static String dqJoin(String folder, String name) {
        String base = folder.replaceAll("/+$", "");
        return "\"" + inQuotes(base) + "/" + name + "\"";
    }

    /** What goes between double quotes so the shell reads it back as given. */
    static String inQuotes(String value) {
        String text = value;
        if (text.equals("~")) {
            text = "$HOME";
        } else if (text.startsWith("~/")) {
            text = "$HOME/" + text.substring(2);
        }
        boolean variables = text.matches(".*\\$\\{?[A-Za-z_].*");
        StringBuilder out = new StringBuilder();
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\' || c == '`' || c == '$' && !variables) {
                out.append('\\');
            }
            out.append(c);
        }
        return out.toString();
    }

    /** A pattern after a folder in quotes: the stars stay outside the quotes, where they still match. */
    private static String glob(String pattern) {
        StringBuilder out = new StringBuilder();
        StringBuilder plain = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            if (c == '*' || c == '?') {
                out.append(safe(plain.toString()));
                plain.setLength(0);
                out.append(c);
            } else {
                plain.append(c);
            }
        }
        out.append(safe(plain.toString()));
        return out.toString();
    }

    /** Plain letters as they are, anything else in quotes. */
    private static String safe(String piece) {
        return piece.isEmpty() || piece.matches("[A-Za-z0-9._+-]+") ? piece : dq(piece);
    }

    private static String name(String value, String fallback) {
        String upper = value == null ? "" : value.strip();
        return upper.matches("[A-Za-z_][A-Za-z0-9_]*") ? upper : fallback;
    }

    private static String stem(String database) {
        return database.matches("[A-Za-z0-9._-]+") ? database : "database";
    }

    private static String leading(String line) {
        int k = 0;
        while (k < line.length() && (line.charAt(k) == ' ' || line.charAt(k) == '\t')) {
            k++;
        }
        return line.substring(0, k);
    }
}
