package com.kubo.users;

import com.kubo.model.users.Login;
import com.kubo.model.users.Session;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Who is on the server now. sshd calls each process it keeps after the account and its terminals, which any account may
 * read. The rest is put beside it from where it is written: the address of the connection, which only root is told, the
 * address and the key in the log of sshd, and what is in front on each terminal.
 */
final class Presence {

    /** One awk that opens the files itself: a process that ends meanwhile is only passed over. */
    static final String SCRIPT = String.join("\n",
            "echo '@@sessions'",
            "LC_ALL=C awk -v me=$$ -v tick=\"$(getconf CLK_TCK 2>/dev/null || echo 100)\" '",
            "function first(f,  l) { l = \"\"; if ((getline l < f) <= 0) l = \"\"; close(f); return l }",
            "BEGIN {",
            "  while ((getline l < \"/proc/stat\") > 0) if (l ~ /^btime /) boot = substr(l, 7)",
            "  for (i = 1; i < ARGC; i++) {",
            "    l = first(ARGV[i] \"/stat\"); if (!match(l, /.*[)]/)) continue",
            "    p = substr(ARGV[i], 7); n = substr(l, index(l, \"(\") + 1, RLENGTH - index(l, \"(\") - 1)",
            "    split(substr(l, RLENGTH + 2), w, \" \")",
            "    name[p] = n; up[p] = w[2]; began[p] = w[20]",
            "    if (w[5] != 0 && w[6] == p) front[w[5]] = n",
            "    if (n ~ /^sshd/) gate[++k] = p",
            "  }",
            "  for (p = me; p > 1 && (p in up); p = up[p]) mine[p] = 1",
            "  for (i = 1; i <= k; i++) {",
            "    t = first(\"/proc/\" gate[i] \"/cmdline\"); sub(/[^ -~].*/, \"\", t); sub(/ +$/, \"\", t)",
            // Between brackets are those that are not in yet.
            "    if (t ~ /^sshd(-session)?: .*@/ && t !~ /\\]$/) { sub(/^sshd(-session)?: /, \"\", t); held[gate[i]] = t }",
            "  }",
            "  for (i = 1; i <= k; i++) {",
            "    p = gate[i]; if (!(p in held) || (up[p] in held)) continue",
            "    user = held[p]; sub(/@[^@]*$/, \"\", user); on = substr(held[p], length(user) + 2); runs = \"\"",
            "    if (on ~ /pts/) {",
            "      m = split(on, e, \",\")",
            "      for (j = 1; j <= m; j++) {",
            "        d = substr(e[j], 5); d = (136 + int(d / 256)) * 256 + d % 256; if (d in front) runs = runs \",\" front[d]",
            "      }",
            "    } else for (q in up) if (up[q] == p) runs = runs \",\" ((q in held) ? held[q] : name[q])",
            "    printf \"%s\\t%s\\t%.0f\\t%s\\t%s\\t%s\\t%d\\n\", p, up[p], boot + began[p] / tick, user, on, substr(runs, 2), (p in mine)",
            "  }",
            "}' /proc/[0-9]*",
            "echo '@@peers'; ss -tnp state established 2>/dev/null | grep '\"sshd'",
            "echo '@@console'; who 2>/dev/null | grep -E ' (tty[0-9]+|:[0-9]+) '",
            "echo '@@client'; echo \"${SSH_CLIENT%% *}\"",
            "echo '@@openssh'; { ssh -V 2>&1 || sshd -V 2>&1; } | head -n 1",
            "");

    private static final Pattern PID = Pattern.compile("pid=(\\d+)");
    private static final Pattern CONSOLE = Pattern.compile("^(\\S+)\\s+(tty\\d+|:\\d+)\\s+(.+?)(?:\\s+\\(.*\\))?\\s*$");
    private static final Pattern VERSION = Pattern.compile("OpenSSH_(\\d+)\\.(\\d+)");
    private static final Set<String> SHELLS = Set.of("sh", "bash", "dash", "zsh", "fish", "ash", "ksh", "tcsh", "csh", "sudo", "su",
            "login", "sshd", "sshd-session", "timeout");
    /** Between somebody let in and the process that is theirs. */
    private static final Duration APART = Duration.ofMinutes(2);

    private Presence() {
    }

    static List<Session> parse(String output, List<Login> logins, Instant now, ZoneOffset offset) {
        Map<Integer, String> peers = new HashMap<>();
        for (String line : UserCommands.section(output, "peers").split("\\R")) {
            String[] words = line.strip().split("\\s+");
            if (words.length < 5) {
                continue;
            }
            String peer = words[3].substring(0, Math.max(0, words[3].lastIndexOf(':'))).replaceAll("[\\[\\]]", "")
                    .replaceFirst("^::ffff:", "").replaceFirst("%.*$", "");
            Matcher pids = PID.matcher(line);
            while (pids.find()) {
                peers.put(Integer.parseInt(pids.group(1)), peer);
            }
        }
        String client = UserCommands.section(output, "client").strip();
        List<Session> all = new ArrayList<>();
        for (String line : UserCommands.section(output, "sessions").split("\\R")) {
            String[] f = line.split("\t", -1);
            if (f.length < 7 || !f[0].matches("\\d+") || !f[1].matches("\\d+") || !f[2].matches("\\d+")) {
                continue;
            }
            int pid = Integer.parseInt(f[0]);
            int above = Integer.parseInt(f[1]);
            Instant since = Instant.ofEpochSecond(Long.parseLong(f[2]));
            boolean kubo = f[6].equals("1");
            // What let it in was written by the process over it, or by itself for root.
            Login came = logins.stream().filter(one -> one.ok() && one.user().equals(f[3]) && near(one.at(), since, APART)
                    && (one.pid() == pid || one.pid() == above)).findFirst().orElse(logins.stream().filter(one -> one.ok()
                    && one.pid() == 0 && one.user().equals(f[3]) && near(one.at(), since, Duration.ofSeconds(3))).findFirst()
                    .orElse(null));
            String from = peers.getOrDefault(pid, peers.getOrDefault(above, came != null ? came.from() : kubo ? client : ""));
            List<String> terminals = Arrays.stream(f[4].split(",")).filter(one -> one.startsWith("pts/")).toList();
            all.add(new Session(pid, f[3], from, since, came == null ? "" : came.method(), came == null ? "" : came.key(),
                    terminals, kubo ? List.of() : runs(f[5]), kubo));
        }
        for (String line : UserCommands.section(output, "console").split("\\R")) {
            Matcher console = CONSOLE.matcher(line);
            if (console.matches()) {
                all.add(new Session(0, console.group(1), "", written(console.group(3), now, offset), "", "",
                        List.of(console.group(2)), List.of(), false));
            }
        }
        all.sort(Comparator.comparing(Session::kubo).thenComparing(Session::since, Comparator.nullsLast(Comparator.reverseOrder())));
        return List.copyOf(all);
    }

    private static boolean near(Instant one, Instant other, Duration most) {
        return Duration.between(one, other).abs().compareTo(most) <= 0;
    }

    /** What somebody has in front of them: a shell that waits says nothing, and what moves files is one thing. */
    private static List<String> runs(String names) {
        return Arrays.stream(names.split(",")).map(String::strip).map(one -> one.replaceFirst("^-", ""))
                .map(one -> one.contains("sftp") ? "sftp" : one).filter(one -> !one.isEmpty() && !SHELLS.contains(one)).distinct()
                .limit(3).toList();
    }

    /** When somebody sat down at the machine, as who writes it: with the year, or with the month in letters. */
    private static Instant written(String text, Instant now, ZoneOffset offset) {
        String said = text.strip().replaceAll("\\s+", " ");
        try {
            return LocalDateTime.parse(said, DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")).toInstant(offset);
        } catch (DateTimeParseException inLetters) {
            try {
                int year = now.atOffset(offset).getYear();
                Instant at = LocalDateTime.parse(year + " " + said, DateTimeFormatter.ofPattern("uuuu MMM d HH:mm", Locale.ENGLISH))
                        .toInstant(offset);
                return at.isAfter(now.plus(Duration.ofDays(1))) ? at.atOffset(offset).minusYears(1).toInstant() : at;
            } catch (DateTimeParseException neither) {
                return null;
            }
        }
    }

    /** The version of OpenSSH, as 907 for 9.7; 0 when it does not say. */
    static int version(String output) {
        Matcher version = VERSION.matcher(UserCommands.section(output, "openssh"));
        return version.find() ? Integer.parseInt(version.group(1)) * 100 + Integer.parseInt(version.group(2)) : 0;
    }

    /**
     * Ends one session, when the process is still the one of that account: the number may have been given to another
     * since. What was left running apart from the terminal goes on.
     */
    static String end(Session session) {
        String user = com.kubo.files.ShellQuote.quote(UserCommands.checkedUser(session.user()));
        return "p=" + session.pid() + "; u=" + user + "; t=$(tr '\\0' ' ' < \"/proc/$p/cmdline\" 2>/dev/null); case \"$t\" in"
                + " \"sshd: $u@\"*|\"sshd-session: $u@\"*) kill \"$p\" || exit 1; i=0;"
                + " while [ -d \"/proc/$p\" ] && [ $i -lt 25 ]; do sleep 0.2; i=$((i + 1)); done; [ ! -d \"/proc/$p\" ];;"
                + " *) echo 'that session is over' >&2; exit 3;; esac";
    }
}
