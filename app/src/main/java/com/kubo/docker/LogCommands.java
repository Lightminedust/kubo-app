package com.kubo.docker;

import com.kubo.files.ShellQuote;
import com.kubo.model.docker.LogDigest;
import com.kubo.monitor.parse.Sections;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Counts a log on the server, where it is: a day of it can weigh a gigabyte, and what is worth telling holds in a page. */
public final class LogCommands {

    /** How many lines are counted at most, the last ones. */
    public static final int MOST = 60_000;
    private static final Pattern FILE = Pattern.compile("/[^\\s'\"]*/containers/[0-9a-f]{64}/[0-9a-f]{64}-json\\.log");
    private static final Pattern BAD = Pattern.compile("(?i)(?:^|[^a-z])(?:error|err|fatal|crit|critical|panic|emerg|severe|exception)(?:[^a-z]|$)"
            + "|[a-z](?:Error|Exception)[:( ]|\"level\":[56]0");

    private LogCommands() {
    }

    /**
     * One line of the log is an error when it says so itself. A level that says otherwise comes first: "INFO no error found" is none.
     * The same error is told by its words: figures and ids change from one time to the next.
     */
    private static final String COUNT = """
            {
              t = $1
              if (t !~ /^[0-9][0-9][0-9][0-9]-[0-9][0-9]-/) { if (n == 0 && x == "") x = $0; next }
              if (n++ == 0) first = t
              last = t
              b = substr(t, 1, 15)
              if (!(b in c)) o[++nb] = b
              c[b]++
              m = substr($0, length(t) + 2)
              s = " " tolower(m) " "
              if (s !~ /err|fatal|crit|panic|emerg|severe|exception|"level":[56]0|" 5[0-9][0-9] /) next
              gsub(/\\033\\[[0-9;]*m/, "", s)
              if (s ~ /"level":[56]0/ || s ~ /http\\/[0-9.]+" 5[0-9][0-9] /) bad = 1
              else {
                p = match(s, /[^a-z](error|err|fatal|crit|critical|panic|emerg|severe|exception)[^a-z]/)
                if (p == 0) p = match(s, /[a-z](error|exception)[:( ]/)
                q = match(substr(s, 1, 90), /[^a-z](info|debug|notice|trace|warn|warning)[^a-z]/)
                bad = p > 0 && (q == 0 || q > p)
                if (bad && s ~ /(^|[^a-z0-9])(no|0|without|zero) (error|exception)/) bad = 0
                if (bad && s ~ /errors?["' ]*[:=] *["']?(0|null|none|nil|false|\\[\\])[^0-9a-z]/) bad = 0
              }
              if (!bad) next
              errors++
              e[b]++
              k = s
              if (match(k, /"(msg|message|error)": *"[^"]*"/)) k = substr(k, RSTART, RLENGTH)
              gsub(/[0-9a-f]*[0-9][0-9a-f]*/, "#", k)
              gsub(/#[#.:_tz+-]*#/, "#", k)
              k = substr(k, 1, 160)
              if (!(k in g)) { if (ng >= 3000) next; ng++; gf[k] = t; gs[k] = substr(m, 1, 400) }
              g[k]++
              gl[k] = t
            }
            END {
              print "n|" n + 0 "|" errors + 0 "|" first "|" last
              if (n == 0) print "x|" x
              for (i = 1; i <= nb; i++) print "b|" o[i] "|" c[o[i]] "|" e[o[i]] + 0
              for (i = 0; i < 12; i++) {
                top = ""
                for (k in g) if (g[k] > 0 && (top == "" || g[k] > g[top] || g[k] == g[top] && gl[k] > gl[top])) top = k
                if (top == "") break
                print "g|" g[top] "|" gf[top] "|" gl[top] "|" gs[top]
                g[top] = 0
              }
            }
            """;

    /** The last day of a log. */
    public static String digest(String id) {
        return "timeout 25 docker logs --since 24h --timestamps --tail " + MOST + " " + ShellQuote.quote(id) + " 2>&1 | awk "
                + ShellQuote.quote(COUNT);
    }

    public static LogDigest parse(String output) {
        Instant from = null;
        Instant to = null;
        long lines = 0;
        long errors = 0;
        String said = "";
        List<LogDigest.Slot> slots = new ArrayList<>();
        List<LogDigest.Echo> echoes = new ArrayList<>();
        for (String line : output.split("\n")) {
            String[] part = line.split("\\|", 5);
            try {
                switch (part[0]) {
                    case "n" -> {
                        lines = Long.parseLong(part[1]);
                        errors = Long.parseLong(part[2]);
                        from = moment(part[3]);
                        to = moment(part[4]);
                    }
                    case "b" -> slots.add(new LogDigest.Slot(Instant.parse(part[1] + "0:00Z"), Integer.parseInt(part[2]), Integer.parseInt(part[3])));
                    case "g" -> echoes.add(new LogDigest.Echo(Long.parseLong(part[1]), moment(part[2]), moment(part[3]), said(part[4])));
                    case "x" -> said = line.substring(2).strip();
                    default -> { }
                }
            } catch (NumberFormatException | DateTimeParseException | ArrayIndexOutOfBoundsException other) {
                // Not one of ours.
            }
        }
        return new LogDigest(from, to, lines, errors, slots, echoes, said);
    }

    private static Instant moment(String written) {
        try {
            return Instant.parse(written.strip());
        } catch (DateTimeParseException none) {
            return null;
        }
    }

    /** A line without its colours; of one that is written for machines, the words meant for people. */
    public static String said(String line) {
        String text = line.replaceAll("\u001b\\[[0-9;]*m", "").strip();
        if (text.startsWith("{")) {
            java.util.regex.Matcher words = Pattern.compile("\"(?:msg|message|error)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(text);
            if (words.find()) {
                return words.group(1).replace("\\\"", "\"").replace("\\n", " ");
            }
        }
        return text;
    }

    /**
     * What these wrote between two moments, the first lines of it, each after the name it is told by.
     *
     * @param names each container by its id
     */
    public static String between(Map<String, String> names, Instant from, Instant to, int most) {
        return each(names, "--since " + ShellQuote.quote(from.toString()) + " --until " + ShellQuote.quote(to.toString()) + " ", "| head -n "
                + Math.max(1, most) + " ");
    }

    /** All that these ever wrote and that Docker still has. */
    public static String whole(Map<String, String> names) {
        return names.size() == 1 ? "docker logs --timestamps " + ShellQuote.quote(names.keySet().iterator().next()) + " 2>&1" : each(names, "", "");
    }

    private static String each(Map<String, String> names, String which, String cut) {
        StringBuilder script = new StringBuilder();
        names.forEach((id, name) -> script.append(script.isEmpty() ? "" : "; ").append("docker logs ").append(which).append("--timestamps ")
                .append(ShellQuote.quote(id)).append(" 2>&1 ").append(cut).append("| sed ")
                .append(ShellQuote.quote("s/^/" + name.replaceAll("[^A-Za-z0-9_.-]", "") + " /")));
        return script.toString();
    }

    /** The last lines of a few containers, each after a line with its id. */
    public static String words(Collection<String> ids) {
        StringBuilder script = new StringBuilder();
        ids.forEach(id -> script.append("echo '@@").append(id.replaceAll("[^0-9a-f]", "")).append("'; timeout 5 docker logs --tail 25 ")
                .append(ShellQuote.quote(id)).append(" 2>&1; "));
        return script.toString();
    }

    /** Of each, the line that tells the most. */
    public static Map<String, String> parseWords(String output) {
        Map<String, String> told = new HashMap<>();
        Sections.split(output).forEach((id, lines) -> {
            String words = telling(lines);
            if (!words.isEmpty()) {
                told.put(id, words);
            }
        });
        return told;
    }

    /** Of these lines, the last that says an error, or simply the last one; empty when none says anything. */
    public static String telling(Collection<String> lines) {
        String told = "";
        boolean bad = false;
        for (String line : lines) {
            String said = said(line);
            boolean its = BAD.matcher(line).find();
            if (!said.isBlank() && (its || !bad)) {
                told = said;
                bad |= its;
            }
        }
        return told;
    }

    /**
     * Empties the file of a log without closing it: Docker goes on writing where it was.
     *
     * @throws IllegalArgumentException for a path that is no log of Docker's
     */
    public static String empty(String path) {
        if (!FILE.matcher(path).matches()) {
            throw new IllegalArgumentException("not a log: " + path);
        }
        return "truncate -s 0 " + ShellQuote.quote(path);
    }
}
