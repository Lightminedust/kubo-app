package com.kubo.users;

import static com.kubo.i18n.Words.t;

import com.kubo.files.ShellQuote;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Login;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The commands that read and change accounts, SSH keys and the SSH server's settings, and the readers of what
 * they print.
 *
 * <p>No password hash ever crosses the connection: of each shadow entry only the first character is printed,
 * which is all it takes to tell a set password from a locked or an empty one. Every change is a fixed template;
 * a user name or a home folder from the server is checked against the shape it must have, then quoted; a key
 * or a settings file goes on standard input.
 */
public final class UserCommands {

    private static final Pattern USER = Pattern.compile("^[a-z_][a-z0-9_.-]{0,31}\\$?$");
    private static final Pattern HOME = Pattern.compile("^/[A-Za-z0-9._/@+-]{0,200}$");
    private static final Pattern GROUP = Pattern.compile("^[a-z_][a-z0-9_.-]{0,31}$");
    private static final Pattern SHELL = Pattern.compile("^/[A-Za-z0-9/._-]{1,100}$");
    private static final Pattern WHEN = Pattern.compile(
            "(Mon|Tue|Wed|Thu|Fri|Sat|Sun) (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) +(\\d{1,2}) "
                    + "(\\d{2}):(\\d{2}):(\\d{2}) (\\d{4})");
    private static final String[] MONTHS = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
        "Nov", "Dec"};
    /** Where Kubo writes the SSH server settings it changes: read first, so its values win. */
    public static final String KUBO_SSHD = "/etc/ssh/sshd_config.d/00-kubo.conf";

    /** How many lines of sshd's log are read, the latest ones. */
    static final int MOST_SIGN_INS = 6000;
    /** The lines of sshd's log that say who got in and who was refused. */
    private static final String SSH_EVENTS = "Accepted |Failed |Invalid user |(closed by|Disconnected from) "
            + "(authenticating|invalid) user ";

    /** A line of the log: when, in one of three forms, the program and its process, and what it said. */
    private static final Pattern LOG_LINE = Pattern.compile("^(?:(\\d{9,11})(?:\\.\\d+)?"
            + "|(\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d)(?:\\.\\d+)?(Z|[+-]\\d\\d:?\\d\\d)?"
            + "|([A-Z][a-z]{2}) +(\\d{1,2}) (\\d\\d:\\d\\d:\\d\\d))"
            + " \\S+ (sshd(?:-session)?|sudo|su)(?:\\[(\\d+)\\])?: +(.*)$");
    private static final Pattern ACCEPTED = Pattern.compile(
            "^Accepted (\\S+) for (\\S+) from (\\S+) port \\d+(?: ssh2)?(?:: \\S+ (SHA256:\\S+))?");
    private static final Pattern FAILED = Pattern.compile(
            "^Failed (\\S+) for (?:invalid user )?(\\S*) from (\\S+) port");
    private static final Pattern INVALID = Pattern.compile("^Invalid user (\\S*) from (\\S+)");
    private static final Pattern CLOSED = Pattern.compile(
            "^(?:Connection closed by|Disconnected from) (?:authenticating|invalid) user (\\S*) (\\S+) port");

    private UserCommands() {
    }

    /**
     * Every account's keys, services included: a key opens tunnels even where the shell is nologin. Without root
     * most of them are in a folder nobody else enters, where a file that is there looks like one that is not: the
     * last folder that can be seen on the way to it tells whether anything can be said.
     */
    static final String KEYS = String.join(" ",
            "echo '@@keys'; getent passwd | while IFS=: read -r u x uid gid g home shell; do",
            "f=\"$home/.ssh/authorized_keys\"; d=\"$home/.ssh\";",
            "while [ -n \"$d\" ] && [ ! -d \"$d\" ]; do case \"$d\" in */*) d=\"${d%/*}\";; *) d=;; esac; done;",
            "if [ -r \"$f\" ]; then echo \"@@@ $u\"; cat \"$f\"; echo;",
            "elif [ -e \"$f\" ] || [ ! -x \"${d:-/}\" ]; then echo \"@@! $u\"; fi;",
            "done;");

    /**
     * How the accounts stand and who is there: the clock, who is asking, the accounts, the groups that give sudo and
     * docker, whether each password is set, the authorized keys, the SSH server's settings, the open sessions. Run as
     * root when root is on, which is what makes other accounts' keys and the shadow entries readable.
     */
    public static final String STANDS = String.join(" ",
            "echo '@@now'; date +%s; date +%z;",
            "echo '@@login'; echo \"${SUDO_USER:-$(id -un)}\";",
            "echo '@@passwd'; getent passwd;",
            "echo '@@allgroups'; getent group;",
            "echo '@@shells'; grep -v '^#' /etc/shells 2>/dev/null;",
            "echo '@@group'; getent group sudo wheel admin docker 2>/dev/null;",
            // Of each shadow entry: the first character of the hash, never the hash, the day the account expires and
            // the one its password was last changed, in days since 1970.
            "echo '@@shadow'; getent shadow 2>/dev/null | awk -F: '{ print $1 \":\" substr($2, 1, 1) \":\" $8 \":\" $3 }';",
            // Where people's accounts start and end: below is the system's.
            "echo '@@uids'; awk '$1 == \"UID_MIN\" || $1 == \"UID_MAX\" { print $1, $2 }' /etc/login.defs"
                    + " 2>/dev/null;",
            KEYS,
            "echo '@@sshd'; sshd -T 2>/dev/null | grep -iE '^(port|permitrootlogin|passwordauthentication|"
                    + "pubkeyauthentication|kbdinteractiveauthentication|challengeresponseauthentication|"
                    + "permitemptypasswords|allowtcpforwarding) ';",
            "echo '@@include'; grep -iE '^[[:space:]]*Include[[:space:]].*sshd_config\\.d' /etc/ssh/sshd_config "
                    + "2>/dev/null;",
            "echo '@@kubo'; cat " + KUBO_SSHD + " 2>/dev/null;",
            // What runs as each account, from /proc: kernel threads have no memory and are left out. The groups
            // a process holds are the ones it started with.
            "echo '@@procs'; cat /proc/[0-9]*/status 2>/dev/null | awk '"
                    + "/^Name:/ { if (p != \"\" && r != \"\") print p, u, r, (g == \"\" ? \"-\" : g);"
                    + " p = \"\"; u = \"\"; r = \"\"; g = \"\" }"
                    + " /^Pid:/ { p = $2 } /^Uid:/ { u = $3 } /^VmRSS:/ { r = $2 }"
                    + " /^Groups:/ { g = \"\"; for (i = 2; i <= NF; i++) g = g (i > 2 ? \",\" : \"\") $i }"
                    + " END { if (p != \"\" && r != \"\") print p, u, r, (g == \"\" ? \"-\" : g) }';",
            "echo '@@hidepid'; if [ \"$(id -u)\" != 0 ] && grep -qE '^proc /proc proc .*hidepid=([1-9]|invisible|"
                    + "noaccess|ptraceable)' /proc/mounts 2>/dev/null; then echo hidden; fi;",
            "echo '@@tools'; echo \"systemctl $(command -v systemctl)\"; echo \"nologin $(command -v nologin"
                    + " || ls /usr/sbin/nologin /sbin/nologin 2>/dev/null | head -n 1)\";" + "\n" + Presence.SCRIPT);

    /**
     * What is long to read and changes little: who came and who was refused for two weeks, what was asked of root, and what
     * sudo lets each account do. Of the failed attempts only root is told.
     */
    public static final String LONG = String.join(" ",
            // Who may read the system journal: root, and the adm and systemd-journal groups.
            "echo '@@journal'; if [ \"$(id -u)\" = 0 ] || id -nG 2>/dev/null | grep -qwE 'adm|systemd-journal';"
                    + " then echo open; fi;",
            // Every sign in and every refused attempt of two weeks, as sshd logged them, and what was asked of sudo and
            // su: the journal, or the file of syslog when they write there instead. Kubo's own sessions are in it, in
            // last they are not: sshd writes wtmp only for sessions with a terminal. The newest first, and each stops once
            // it has enough: on a server attacked all day long, what was asked of root is a few lines among many
            // thousands, and the journal finds them by their name.
            "echo '@@sshlog'; sorts='(w == 2 || s >= " + MOST_SIGN_INS + ") && (w == 1 || " + RootLog.FULL + ") { exit }"
                    + " / sshd(-session)?\\[[0-9]+\\]: / { if (s < " + MOST_SIGN_INS + " && /" + SSH_EVENTS + "/) { s++; print }; next } "
                    + RootLog.FILTER + "'; " + com.kubo.command.JournalFiles.newest(14, 6)
                    + "; of() { w=$1; shift; timeout 10 journalctl $j -q --no-pager -r -o short-unix --since '14 days ago' \"$@\""
                    + " 2>/dev/null | LC_ALL=C awk -v w=\"$w\" \"$sorts\" | tac; };"
                    + " l=$(of 1 -t sshd -t sshd-session; of 2 -t sudo -t su);",
            "if [ -n \"$l\" ]; then printf '%s\\n' \"$l\"; else for f in /var/log/auth.log /var/log/secure; do"
                    + " [ -r \"$f\" ] && tail -c 20000000 \"$f\" | tac | LC_ALL=C awk \"$sorts\" | tac; done; fi;",
            "echo '@@rootlog'; if [ -r /var/log/auth.log ] || [ -r /var/log/secure ] || [ \"$(id -u)\" = 0 ] || id -nG 2>/dev/null"
                    + " | grep -qwE 'adm|systemd-journal'; then echo open; fi;",
            // What sudo lets each account do, and whether it asks first: root reads it with sudo -l, which also
            // sees the rules written straight into sudoers, not only the sudo group.
            "echo '@@sudo'; if [ \"$(id -u)\" = 0 ] && command -v sudo >/dev/null 2>&1; then getent passwd |"
                    + " while IFS=: read -r u x uid rest; do if [ \"$uid\" != 0 ];"
                    + " then echo \"@@@ $u\"; LC_ALL=C sudo -n -l -U \"$u\" </dev/null 2>&1 |"
                    + " sed -n '/may run the following/,$p;/not allowed/p'; fi; done; fi;",
            // Where each rule is written, so one without a password can be traced to its file, and Kubo's own
            // files read back: every line that is not a comment, with its file.
            "echo '@@sudoers'; if [ \"$(id -u)\" = 0 ]; then for f in /etc/sudoers /etc/sudoers.d/*; do"
                    + " [ -f \"$f\" ] && grep -HE '^[[:space:]]*[^#[:space:]]' \"$f\" 2>/dev/null; done; fi;",
            "echo '@@last'; LC_ALL=C last -F -w -n 300 2>/dev/null;",
            "echo '@@lastb'; LC_ALL=C lastb -F -w -n 400 2>/dev/null || echo '@@closed';",
            "echo '@@end'");

    /** Both, in one round trip. */
    public static final String READ = STANDS + "\n" + LONG;

    // Reading

    public static String section(String output, String name) {
        StringBuilder found = new StringBuilder();
        boolean inside = false;
        for (String line : (output == null ? "" : output).split("\\R", -1)) {
            Matcher marker = Pattern.compile("^@@([a-z]+)\\s*$").matcher(line);
            if (marker.matches()) {
                if (inside) {
                    break;
                }
                inside = marker.group(1).equals(name);
                continue;
            }
            if (inside) {
                found.append(line).append('\n');
            }
        }
        return found.toString();
    }

    public static Instant now(String output) {
        String[] lines = section(output, "now").strip().split("\\R");
        try {
            return Instant.ofEpochSecond(Long.parseLong(lines[0].strip()));
        } catch (RuntimeException e) {
            return Instant.now();
        }
    }

    public static ZoneOffset offset(String output) {
        String[] lines = section(output, "now").strip().split("\\R");
        if (lines.length < 2) {
            return ZoneOffset.UTC;
        }
        String text = lines[1].strip();
        try {
            return ZoneOffset.of(text.length() == 5 ? text.substring(0, 3) + ":" + text.substring(3) : text);
        } catch (RuntimeException e) {
            return ZoneOffset.UTC;
        }
    }

    /** The members of each group asked for, by group name. */
    public static Map<String, Set<String>> groups(String output) {
        Map<String, Set<String>> groups = new HashMap<>();
        for (String line : section(output, "group").split("\\R")) {
            String[] parts = line.strip().split(":", -1);
            if (parts.length >= 4) {
                Set<String> members = new HashSet<>();
                for (String member : parts[3].split(",")) {
                    if (!member.isBlank()) {
                        members.add(member.strip());
                    }
                }
                groups.put(parts[0], members);
            }
        }
        return groups;
    }

    /** The group that gives sudo on this server, the first of sudo, wheel and admin that exists. */
    public static String sudoGroup(Map<String, Set<String>> groups) {
        for (String name : List.of("sudo", "wheel", "admin")) {
            if (groups.containsKey(name)) {
                return name;
            }
        }
        return "";
    }

    /** Every group of the server, with its members. */
    public static List<com.kubo.model.users.Group> allGroups(String output) {
        List<com.kubo.model.users.Group> groups = new ArrayList<>();
        for (String line : section(output, "allgroups").split("\\R")) {
            String[] parts = line.strip().split(":", -1);
            if (parts.length < 4 || parts[0].isEmpty()) {
                continue;
            }
            int gid;
            try {
                gid = Integer.parseInt(parts[2]);
            } catch (NumberFormatException e) {
                continue;
            }
            List<String> members = parts[3].isBlank() ? List.of() : List.of(parts[3].strip().split(","));
            groups.add(new com.kubo.model.users.Group(parts[0], gid, members));
        }
        return groups;
    }

    /** The shells the server offers, from /etc/shells, and no-login, which it does not list. */
    public static List<String> shells(String output) {
        List<String> shells = new ArrayList<>();
        for (String line : section(output, "shells").split("\\R")) {
            String shell = line.strip();
            if (SHELL.matcher(shell).matches() && !shells.contains(shell)
                    && shells.stream().noneMatch(known -> sameShell(known, shell))) {
                shells.add(shell);
            }
        }
        return shells;
    }

    /** /bin/bash and /usr/bin/bash are one shell on a merged /usr: offered once. */
    private static boolean sameShell(String a, String b) {
        return a.substring(a.lastIndexOf('/')).equals(b.substring(b.lastIndexOf('/')))
                && (a.startsWith("/usr/bin/") || b.startsWith("/usr/bin/"));
    }

    /** Each account's password state, from the first character of its shadow entry. */
    public static Map<String, Account.Password> passwords(String output) {
        Map<String, Account.Password> states = new HashMap<>();
        for (String line : section(output, "shadow").split("\\R")) {
            int colon = line.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String[] fields = line.split(":", -1);
            String first = fields.length > 1 ? fields[1].strip() : "";
            states.put(line.substring(0, colon), first.isEmpty() ? Account.Password.EMPTY
                    : first.equals("!") || first.equals("*") ? Account.Password.LOCKED : Account.Password.SET);
        }
        return states;
    }

    /**
     * What root read of each account: the day it expires, from its shadow entry, and what sudo lets it do. Empty
     * when the shadow entries were not readable, which is when nothing here is known.
     *
     * @param today the server's own day, which says whether a day has passed
     */
    public static Map<String, com.kubo.model.users.Standing> standings(String output, java.time.LocalDate today) {
        Map<String, com.kubo.model.users.Standing> standings = new HashMap<>();
        for (String line : section(output, "shadow").split("\\R")) {
            String[] fields = line.strip().split(":", -1);
            if (fields.length < 3 || fields[0].isEmpty()) {
                continue;
            }
            com.kubo.model.users.Standing.Expiry expiry = com.kubo.model.users.Standing.Expiry.NEVER;
            java.time.LocalDate day = null;
            String written = fields[2].strip();
            if (!written.isEmpty()) {
                try {
                    long number = Long.parseLong(written);
                    day = java.time.LocalDate.ofEpochDay(number);
                    expiry = number >= 0 && number <= com.kubo.model.users.Standing.SUSPENDED_DAY
                            ? com.kubo.model.users.Standing.Expiry.SUSPENDED
                            : day.isAfter(today) ? com.kubo.model.users.Standing.Expiry.ON
                            : com.kubo.model.users.Standing.Expiry.EXPIRED;
                } catch (RuntimeException notADay) {
                    expiry = com.kubo.model.users.Standing.Expiry.UNKNOWN;
                }
            }
            standings.put(fields[0], com.kubo.model.users.Standing.UNKNOWN.withExpiry(expiry, day));
        }
        sudoRules(output).forEach((user, rule) -> standings.merge(user, rule,
                (known, read) -> known.withSudo(read.sudo(), read.freeCommands(), read.asksAll())));
        Map<String, List<String>> files = sudoers(output);
        if (!files.isEmpty()) {
            List<com.kubo.model.users.Group> groups = allGroups(output);
            for (Account account : everyone(output)) {
                List<String> mine = new ArrayList<>();
                for (com.kubo.model.users.Group group : groups) {
                    if (group.members().contains(account.name()) || group.gid() == account.gid()) {
                        mine.add("%" + group.name());
                    }
                }
                List<String> freeIn = new ArrayList<>();
                files.forEach((file, lines) -> {
                    for (String line : lines) {
                        String first = line.strip().split("\\s+")[0];
                        if ((first.equals(account.name()) || mine.contains(first)) && line.contains("NOPASSWD")
                                && !freeIn.contains(file)) {
                            freeIn.add(file);
                        }
                    }
                });
                com.kubo.model.users.SudoFile own = com.kubo.model.users.SudoFile.parse(
                        files.getOrDefault(com.kubo.model.users.SudoFile.pathFor(account.name()), List.of()),
                        account.name());
                if (!freeIn.isEmpty() || own.any()) {
                    com.kubo.model.users.Standing known = standings.getOrDefault(account.name(),
                            com.kubo.model.users.Standing.UNKNOWN);
                    standings.put(account.name(), known.withSources(freeIn, own));
                }
            }
        }
        return standings;
    }

    /** The lines of every sudoers file root read, by file, comments left out. */
    static Map<String, List<String>> sudoers(String output) {
        Map<String, List<String>> files = new LinkedHashMap<>();
        for (String line : section(output, "sudoers").split("\\R")) {
            int colon = line.indexOf(':');
            if (colon <= 0 || !line.startsWith("/")) {
                continue;
            }
            files.computeIfAbsent(line.substring(0, colon), file -> new ArrayList<>()).add(line.substring(colon + 1));
        }
        return files;
    }

    /**
     * What runs as each account, from the lines {@code /proc/PID/status} gave: the process, its effective uid, its
     * resident memory and the groups it holds.
     */
    public static Map<String, com.kubo.model.users.Activity> activity(String output) {
        Map<Integer, String> names = new HashMap<>();
        for (Account account : everyone(output)) {
            names.putIfAbsent(account.uid(), account.name());
        }
        Map<String, int[]> counts = new HashMap<>();
        Map<String, long[]> memory = new HashMap<>();
        Map<String, Set<Integer>> held = new HashMap<>();
        for (String line : section(output, "procs").split("\\R")) {
            String[] parts = line.strip().split("\\s+");
            if (parts.length < 3) {
                continue;
            }
            try {
                String name = names.get(Integer.parseInt(parts[1]));
                if (name == null) {
                    continue;
                }
                long kb = Long.parseLong(parts[2]);
                Set<Integer> gids = new HashSet<>();
                if (parts.length > 3 && !parts[3].equals("-")) {
                    for (String gid : parts[3].split(",")) {
                        gids.add(Integer.parseInt(gid));
                    }
                }
                counts.computeIfAbsent(name, key -> new int[1])[0]++;
                memory.computeIfAbsent(name, key -> new long[1])[0] += kb;
                held.computeIfAbsent(name, key -> new HashSet<>()).addAll(gids);
            } catch (NumberFormatException ignored) {
                // A line cut short by a process that ended while it was read.
            }
        }
        Map<String, com.kubo.model.users.Activity> activity = new HashMap<>();
        counts.forEach((name, count) -> activity.put(name, new com.kubo.model.users.Activity(count[0],
                memory.get(name)[0], held.get(name))));
        return activity;
    }

    /** False when /proc hides the other accounts' processes from the one reading, or nothing was read. */
    public static boolean activityRead(String output) {
        return !section(output, "hidepid").contains("hidden") && output.contains("@@procs");
    }

    /** Where systemctl and nologin are, as the server found them. */
    public static com.kubo.model.users.UsersReport.Tools tools(String output) {
        String systemctl = "";
        String nologin = "";
        for (String line : section(output, "tools").split("\\R")) {
            String[] parts = line.strip().split("\\s+", 2);
            if (parts.length == 2 && SHELL.matcher(parts[1]).matches()) {
                if (parts[0].equals("systemctl")) {
                    systemctl = parts[1];
                } else if (parts[0].equals("nologin")) {
                    nologin = parts[1];
                }
            }
        }
        return new com.kubo.model.users.UsersReport.Tools(systemctl, nologin);
    }

    /**
     * What {@code sudo -l -U} said of each account, read as root: nothing allowed, allowed after its password,
     * or some commands, or all of them, without one.
     */
    static Map<String, com.kubo.model.users.Standing> sudoRules(String output) {
        Map<String, com.kubo.model.users.Standing> rules = new HashMap<>();
        String user = null;
        boolean allowed = false;
        boolean free = false;
        boolean everything = false;
        boolean asksAll = false;
        List<String> commands = new ArrayList<>();
        for (String line : (section(output, "sudo") + "@@@ \n").split("\\R")) {
            if (line.startsWith("@@@ ")) {
                if (user != null) {
                    com.kubo.model.users.Standing.Sudo sudo = !allowed ? com.kubo.model.users.Standing.Sudo.NONE
                            : everything ? com.kubo.model.users.Standing.Sudo.FREE_ALL
                            : free ? com.kubo.model.users.Standing.Sudo.FREE_SOME
                            : com.kubo.model.users.Standing.Sudo.ASKS;
                    rules.put(user, com.kubo.model.users.Standing.UNKNOWN.withSudo(sudo,
                            sudo == com.kubo.model.users.Standing.Sudo.FREE_ALL ? List.of("ALL") : commands,
                            asksAll || sudo == com.kubo.model.users.Standing.Sudo.ASKS));
                }
                user = line.substring(4).strip();
                user = user.isEmpty() ? null : user;
                allowed = false;
                free = false;
                everything = false;
                asksAll = false;
                commands = new ArrayList<>();
                continue;
            }
            String text = line.strip();
            if (user == null || !text.startsWith("(")) {
                continue;
            }
            // "(ALL : ALL) ALL", "(ALL) NOPASSWD: /usr/bin/systemctl restart nginx, /usr/bin/journalctl"
            allowed = true;
            int close = text.indexOf(')');
            String rest = close < 0 ? "" : text.substring(close + 1).strip();
            boolean noPassword = false;
            Matcher tag = Pattern.compile("^([A-Z_]+):\\s*").matcher(rest);
            while (tag.find()) {
                noPassword |= tag.group(1).equals("NOPASSWD");
                rest = rest.substring(tag.end());
                tag = Pattern.compile("^([A-Z_]+):\\s*").matcher(rest);
            }
            if (!noPassword) {
                for (String command : rest.split(",\\s*")) {
                    asksAll |= command.strip().equals("ALL");
                }
                continue;
            }
            free = true;
            for (String command : rest.split(",\\s*")) {
                String one = command.strip();
                if (one.equals("ALL")) {
                    everything = true;
                } else if (!one.isEmpty() && !commands.contains(one)) {
                    commands.add(one);
                }
            }
        }
        return rules;
    }

    /** Sets the day an account stops signing in, or, with no day, takes the end away. */
    public static String expire(String user, java.time.LocalDate day) {
        return "chage -E " + (day == null ? "-1" : ShellQuote.quote(day.toString())) + " "
                + ShellQuote.quote(checkedUser(user));
    }

    /** Where Kubo puts the home folders it archives before deleting an account: root alone reads it. */
    public static final String ARCHIVES = "/var/backups/kubo";

    private static final Pattern STAMP = Pattern.compile("^\\d{8}-\\d{4}$");

    /** The archive an account's home goes to, named after it and the moment. */
    public static String archiveOf(String user, String stamp) {
        if (stamp == null || !STAMP.matcher(stamp).matches()) {
            throw new IllegalArgumentException("Not a stamp: " + stamp);
        }
        return ARCHIVES + "/" + checkedUser(user) + "-" + stamp + ".tar.gz";
    }

    /**
     * Deletes an account once its home folder is in an archive. If the archive cannot be made, nothing is
     * deleted.
     */
    public static String archiveAndDelete(String user, String home, String stamp) {
        String folder = checkedHome(home);
        int slash = folder.lastIndexOf('/');
        if (slash < 0 || folder.length() <= 1 || slash == folder.length() - 1) {
            throw new IllegalArgumentException("Not a home folder to archive: " + home);
        }
        String parent = slash == 0 ? "/" : folder.substring(0, slash);
        String base = folder.substring(slash + 1);
        String archive = ShellQuote.quote(archiveOf(user, stamp));
        return "mkdir -p " + ARCHIVES + " && chmod 700 " + ARCHIVES
                + " && if [ -d " + ShellQuote.quote(folder) + " ]; then tar -czf " + archive + " -C "
                + ShellQuote.quote(parent) + " " + ShellQuote.quote(base) + " && chmod 600 " + archive + "; fi"
                + " && userdel -r " + ShellQuote.quote(checkedUser(user));
    }

    /** Where people's accounts start and end, from login.defs: 1000 and 60000 when it says nothing. */
    public static int[] peopleRange(String output) {
        int min = 1000;
        int max = 60000;
        for (String line : section(output, "uids").split("\\R")) {
            String[] parts = line.strip().split("\\s+");
            if (parts.length != 2) {
                continue;
            }
            try {
                int value = Integer.parseInt(parts[1]);
                if (parts[0].equals("UID_MIN")) {
                    min = value;
                } else if (parts[0].equals("UID_MAX")) {
                    max = value;
                }
            } catch (NumberFormatException ignored) {
                // A line Kubo does not read.
            }
        }
        return new int[]{min, Math.min(max, 65533)};
    }

    private static boolean person(Account account, int[] range) {
        return account.uid() == 0 || account.uid() >= range[0] && account.uid() <= range[1];
    }

    /**
     * The accounts people sign in with: root, and every account in the range login.defs gives people, with its
     * groups, its password state and its keys.
     */
    public static List<Account> accounts(String output) {
        int[] range = peopleRange(output);
        return everyone(output).stream().filter(account -> person(account, range)).toList();
    }

    /** The accounts the system and its programs run as: every other one, nobody included. */
    public static List<Account> services(String output) {
        int[] range = peopleRange(output);
        return everyone(output).stream().filter(account -> !person(account, range)).toList();
    }

    /** Every account of passwd, with its groups, its password state and its keys. */
    private static List<Account> everyone(String output) {
        Map<String, Set<String>> groups = groups(output);
        String sudo = sudoGroup(groups);
        Map<String, Account.Password> passwords = passwords(output);
        String keysSection = section(output, "keys");
        Map<String, String> keyFiles = new LinkedHashMap<>();
        Set<String> closed = new HashSet<>();
        String current = null;
        StringBuilder text = new StringBuilder();
        for (String line : keysSection.split("\\R", -1)) {
            if (line.startsWith("@@@ ") || line.startsWith("@@! ")) {
                if (current != null) {
                    keyFiles.put(current, text.toString().replaceAll("\\s+$", ""));
                }
                current = null;
                text.setLength(0);
                if (line.startsWith("@@! ")) {
                    closed.add(line.substring(4).strip());
                } else {
                    current = line.substring(4).strip();
                }
                continue;
            }
            if (current != null) {
                text.append(line).append('\n');
            }
        }
        if (current != null) {
            keyFiles.put(current, text.toString().replaceAll("\\s+$", ""));
        }
        List<Account> accounts = new ArrayList<>();
        for (String line : section(output, "passwd").split("\\R")) {
            String[] parts = line.strip().split(":", -1);
            if (parts.length < 7) {
                continue;
            }
            int uid;
            try {
                uid = Integer.parseInt(parts[2]);
            } catch (NumberFormatException e) {
                continue;
            }
            int gid;
            try {
                gid = Integer.parseInt(parts[3]);
            } catch (NumberFormatException e) {
                gid = -1;
            }
            String name = parts[0];
            String file = keyFiles.getOrDefault(name, "");
            List<AuthorizedKey> keys = keys(file);
            boolean sudoer = uid == 0 || !sudo.isEmpty() && groups.getOrDefault(sudo, Set.of()).contains(name);
            boolean docker = groups.getOrDefault("docker", Set.of()).contains(name);
            accounts.add(new Account(name, uid, parts[5], parts[6], sudoer, docker,
                    passwords.getOrDefault(name, Account.Password.UNKNOWN), keys, !closed.contains(name), file, gid));
        }
        return accounts;
    }

    /** The keys of an authorized_keys file, with the index of each one's line. */
    public static List<AuthorizedKey> keys(String file) {
        List<AuthorizedKey> keys = new ArrayList<>();
        String[] lines = file.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            AuthorizedKey key = AuthorizedKey.parse(i, lines[i]);
            if (key != null) {
                keys.add(key);
            }
        }
        return keys;
    }

    /** The settings {@code sshd -T} printed, by lower-case name. */
    public static Map<String, String> sshd(String output) {
        Map<String, String> values = new HashMap<>();
        for (String line : section(output, "sshd").split("\\R")) {
            String[] parts = line.strip().split("\\s+", 2);
            if (parts.length == 2) {
                values.put(parts[0].toLowerCase(Locale.ROOT), parts[1].strip());
            }
        }
        return values;
    }

    /** True when sshd_config reads the files of sshd_config.d. */
    public static boolean readsDropIns(String output) {
        return !section(output, "include").isBlank();
    }

    /** The sign ins and refusals of one reading, and where they were read. */
    public record SignIns(List<Login> logins, List<Login> failures, boolean failuresRead, String from) {
    }

    /**
     * The sign ins of a reading: sshd's own log when there is one to read, which knows every session, Kubo's
     * included, and the key each used; else wtmp and btmp through last and lastb, which only know the sessions
     * that had a terminal.
     */
    public static SignIns signIns(String output, Instant now, ZoneOffset offset) {
        SshLog log = sshLog(section(output, "sshlog"), now, offset);
        if (log.any()) {
            return new SignIns(log.logins(), log.failures(), true, "sshd's log");
        }
        List<Login> logins = logins(section(output, "last"), true, offset);
        List<Login> failures = logins(section(output, "lastb"), false, offset);
        // lastb refuses without root, or is not there at all, and then the marker after it says so.
        boolean failuresRead = !output.contains("\n@@closed");
        return new SignIns(logins, failures, failuresRead, logins.isEmpty() && failures.isEmpty() ? "" : "last");
    }

    /** What sshd's log says: who signed in, and who was refused. */
    public record SshLog(List<Login> logins, List<Login> failures, boolean any) {
    }

    /**
     * Reads sshd's log. One connection is one process: every line it wrote is about the same attempt, so a
     * stranger trying three passwords counts once, and a typo followed by the right password counts as a sign
     * in, not as a failure.
     *
     * @param now    the server's clock, for the syslog lines that carry no year
     * @param offset the server's offset, for the lines that carry no zone
     */
    public static SshLog sshLog(String text, Instant now, ZoneOffset offset) {
        List<Login> logins = new ArrayList<>();
        Map<String, Login> refused = new LinkedHashMap<>();
        Set<String> accepted = new HashSet<>();
        boolean any = false;
        for (String line : text.split("\\R")) {
            LogLine read = logLine(line, now, offset);
            if (read == null || !read.program().startsWith("sshd")) {
                continue;
            }
            any = true;
            Instant at = read.at();
            int pid = read.pid();
            String message = read.message();
            Matcher found = ACCEPTED.matcher(message);
            if (found.find()) {
                logins.add(new Login(found.group(2), found.group(3), at, true, found.group(1),
                        found.group(4) == null ? "" : found.group(4), pid));
                accepted.add(pid + "|" + found.group(3));
                continue;
            }
            String user = null;
            String from = null;
            String method = "";
            if ((found = FAILED.matcher(message)).find()) {
                method = found.group(1);
                user = found.group(2);
                from = found.group(3);
            } else if ((found = INVALID.matcher(message)).find()) {
                user = found.group(1);
                from = found.group(2);
            } else if ((found = CLOSED.matcher(message)).find()) {
                user = found.group(1);
                from = found.group(2);
            }
            if (user != null) {
                refused.putIfAbsent(pid + "|" + from, new Login(user, from, at, false, method, ""));
            }
        }
        List<Login> failures = new ArrayList<>();
        for (Map.Entry<String, Login> entry : refused.entrySet()) {
            if (!accepted.contains(entry.getKey())) {
                failures.add(entry.getValue());
            }
        }
        logins.sort((a, b) -> b.at().compareTo(a.at()));
        failures.sort((a, b) -> b.at().compareTo(a.at()));
        return new SshLog(logins, failures, any);
    }

    /** One line of the log. */
    record LogLine(Instant at, String program, int pid, String message) {
    }

    /** Null for a line of something else, or one whose time cannot be read. */
    static LogLine logLine(String line, Instant now, ZoneOffset offset) {
        Matcher matcher = LOG_LINE.matcher(line.strip());
        Instant at = matcher.matches() ? logTime(matcher, now, offset) : null;
        return at == null ? null : new LogLine(at, matcher.group(7), matcher.group(8) == null ? 0 : (int) number(matcher.group(8)),
                matcher.group(9));
    }

    private static long number(String text) {
        return text.matches("\\d{1,9}") ? Long.parseLong(text) : 0;
    }

    /** Who is there and what was asked of root. */
    public static com.kubo.model.users.Comings comings(String output, List<Login> logins, Instant now, ZoneOffset offset) {
        Map<String, java.time.LocalDate> days = new HashMap<>();
        for (String line : section(output, "shadow").split("\\R")) {
            String[] fields = line.strip().split(":", -1);
            if (fields.length > 3 && number(fields[3]) > 0) {
                days.put(fields[0], java.time.LocalDate.ofEpochDay(number(fields[3])));
            }
        }
        List<com.kubo.model.users.RootAct> acts = RootLog.parse(section(output, "sshlog"), now, offset);
        return new com.kubo.model.users.Comings(Presence.parse(output, logins, now, offset), acts, !acts.isEmpty()
                || !section(output, "rootlog").isBlank(), days, Presence.version(output), since(section(output, "sshlog"), now, offset));
    }

    /** From when sshd's log was read, when there was more of it than is taken; null when there was not. */
    static Instant since(String log, Instant now, ZoneOffset offset) {
        List<String> its = log.lines().filter(line -> line.contains(" sshd")).toList();
        return its.size() < MOST_SIGN_INS ? null : its.stream().map(line -> logLine(line, now, offset)).filter(line -> line != null)
                .map(LogLine::at).findFirst().orElse(null);
    }

    private static Instant logTime(Matcher matcher, Instant now, ZoneOffset offset) {
        try {
            if (matcher.group(1) != null) {
                return Instant.ofEpochSecond(Long.parseLong(matcher.group(1)));
            }
            if (matcher.group(2) != null) {
                LocalDateTime local = LocalDateTime.parse(matcher.group(2));
                String zone = matcher.group(3);
                if (zone == null) {
                    return local.toInstant(offset);
                }
                if (!zone.equals("Z") && !zone.contains(":")) {
                    zone = zone.substring(0, 3) + ":" + zone.substring(3);
                }
                return local.toInstant(ZoneOffset.of(zone));
            }
            int month = java.util.Arrays.asList(MONTHS).indexOf(matcher.group(4)) + 1;
            if (month == 0) {
                return null;
            }
            int year = LocalDateTime.ofInstant(now, offset).getYear();
            LocalDateTime local = LocalDateTime.parse(String.format("%04d-%02d-%02dT%s", year, month,
                    Integer.parseInt(matcher.group(5)), matcher.group(6)));
            Instant at = local.toInstant(offset);
            // A December line read in January belongs to the year before.
            return at.isAfter(now.plusSeconds(86_400)) ? local.minusYears(1).toInstant(offset) : at;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The sign ins {@code last} or {@code lastb} printed; reboots and the footer are left out. */
    public static List<Login> logins(String text, boolean ok, ZoneOffset offset) {
        List<Login> found = new ArrayList<>();
        for (String line : text.split("\\R")) {
            Matcher when = WHEN.matcher(line);
            if (!when.find()) {
                continue;
            }
            String[] before = line.substring(0, when.start()).strip().split("\\s+");
            if (before.length < 1 || before[0].isEmpty() || before[0].equals("reboot") || before[0].equals("shutdown")
                    || line.startsWith("wtmp") || line.startsWith("btmp")) {
                continue;
            }
            String from = before.length >= 3 ? before[2] : "";
            int month = java.util.Arrays.asList(MONTHS).indexOf(when.group(2)) + 1;
            LocalDateTime at = LocalDateTime.of(Integer.parseInt(when.group(7)), month,
                    Integer.parseInt(when.group(3)), Integer.parseInt(when.group(4)), Integer.parseInt(when.group(5)),
                    Integer.parseInt(when.group(6)));
            found.add(new Login(before[0], from, at.toInstant(offset), ok));
        }
        return found;
    }

    // Changing

    // Suspending, and what runs

    /**
     * Shuts an account entirely: its end set to the second day of 1970, the way usermod(8) says to stop keys as well
     * as passwords. Its shell and its password stay as they are, so lifting it is only taking the end away.
     *
     * @param endSessions also ends everything that runs as it, its open sessions first among them
     */
    public static String suspend(String user, boolean endSessions) {
        String u = ShellQuote.quote(checkedUser(user));
        return "chage -E " + com.kubo.model.users.Standing.SUSPENDED_DAY + " " + u
                + (endSessions ? " && " + endAll(u) : "");
    }

    /** Lifts a suspension: the account no longer ends. */
    public static String resume(String user) {
        return "chage -E -1 " + ShellQuote.quote(checkedUser(user));
    }

    /** Ends everything that runs as an account: asked first, then made to, two seconds later. */
    public static String endSessions(String user) {
        return endAll(ShellQuote.quote(checkedUser(user)));
    }

    private static String endAll(String quoted) {
        return "{ pkill -TERM -u " + quoted + "; sleep 2; pkill -KILL -u " + quoted + "; true; }";
    }

    /** Ends one process, only if it still runs as that account: a number freed and taken again is left alone. */
    public static String endProcess(String user, int pid) {
        if (pid <= 1) {
            throw new IllegalArgumentException("Not a process Kubo ends: " + pid);
        }
        String u = ShellQuote.quote(checkedUser(user));
        return "[ \"$(ps -o uid= -p " + pid + " | tr -d ' ')\" = \"$(id -u " + u + ")\" ] && kill -TERM " + pid;
    }

    /**
     * Samples the processes of one account: the clock and each one's CPU ticks, twice a second apart, then their
     * memory, age and command line.
     */
    public static String sample(String user) {
        String u = ShellQuote.quote(checkedUser(user));
        return "p=$(pgrep -u " + u + " | tr '\\n' ' '); l=''; for i in $p; do l=\"$l /proc/$i/stat\"; done;"
                + " echo '@@tck'; getconf CLK_TCK;"
                + " echo '@@a'; cat /proc/uptime; [ -n \"$l\" ] && cat $l 2>/dev/null;"
                + " sleep 1;"
                + " echo '@@b'; cat /proc/uptime; [ -n \"$l\" ] && cat $l 2>/dev/null;"
                + " echo '@@ps'; [ -n \"$p\" ] && ps -ww -o pid=,rss=,etimes=,args= -p \"$(echo $p | tr ' ' ',')\""
                + " 2>/dev/null; echo '@@end'";
    }

    /** Reads a sample: each process's share of one core over the second between the two readings. */
    public static com.kubo.model.users.Running running(String output) {
        if (output == null || !output.contains("@@ps")) {
            return com.kubo.model.users.Running.NONE;
        }
        double tick = 100;
        try {
            tick = Double.parseDouble(section(output, "tck").strip());
        } catch (NumberFormatException ignored) {
            // The usual hundred.
        }
        double[] clock = new double[2];
        Map<Integer, Long> before = ticks(section(output, "a"), clock, 0);
        Map<Integer, Long> after = ticks(section(output, "b"), clock, 1);
        double elapsed = clock[1] - clock[0];
        List<com.kubo.model.users.Running.Process> processes = new ArrayList<>();
        for (String line : section(output, "ps").split("\\R")) {
            String[] parts = line.strip().split("\\s+", 4);
            if (parts.length < 4) {
                continue;
            }
            try {
                int pid = Integer.parseInt(parts[0]);
                double cpu = 0;
                if (elapsed > 0 && before.containsKey(pid) && after.containsKey(pid)) {
                    cpu = Math.max(0, (after.get(pid) - before.get(pid)) / tick / elapsed * 100);
                }
                processes.add(new com.kubo.model.users.Running.Process(pid, cpu, Long.parseLong(parts[1]),
                        Long.parseLong(parts[2]), parts[3].strip()));
            } catch (NumberFormatException ignored) {
                // Not a process line.
            }
        }
        processes.sort(java.util.Comparator.comparingDouble(com.kubo.model.users.Running.Process::cpu).reversed()
                .thenComparing(java.util.Comparator.comparingLong(
                        com.kubo.model.users.Running.Process::memoryKb).reversed()));
        return new com.kubo.model.users.Running(processes, true);
    }

    /** The CPU ticks of each process of one reading of /proc/PID/stat, and the clock it was read at. */
    private static Map<Integer, Long> ticks(String text, double[] clock, int which) {
        Map<Integer, Long> ticks = new HashMap<>();
        boolean first = true;
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            if (first) {
                first = false;
                try {
                    clock[which] = Double.parseDouble(line.strip().split("\\s+")[0]);
                } catch (NumberFormatException ignored) {
                    // No clock: no share either.
                }
                continue;
            }
            // pid (command, which may hold spaces and brackets) state ppid ... utime stime ...
            int close = line.lastIndexOf(')');
            int space = line.indexOf(' ');
            if (close < 0 || space < 0) {
                continue;
            }
            String[] rest = line.substring(close + 1).strip().split("\\s+");
            if (rest.length < 13) {
                continue;
            }
            try {
                ticks.put(Integer.parseInt(line.substring(0, space)), Long.parseLong(rest[11]) + Long.parseLong(rest[12]));
            } catch (NumberFormatException ignored) {
                // A line cut short.
            }
        }
        return ticks;
    }

    // sudo

    /**
     * Writes Kubo's sudoers file of an account from standard input. visudo checks it alone first, then the whole
     * configuration once it is in place; either refusing leaves sudo as it was.
     */
    public static String writeSudo(String user) {
        String file = ShellQuote.quote(com.kubo.model.users.SudoFile.pathFor(checkedUser(user)));
        return "f=$(mktemp) && cat > \"$f\" && visudo -cf \"$f\" >/dev/null && install -m 0440 -o root -g root \"$f\" "
                + file + " && { visudo -c >/dev/null || { rm -f " + file + "; false; }; }; r=$?; rm -f \"$f\"; exit $r";
    }

    /** Takes Kubo's sudoers file of an account away. */
    public static String removeSudo(String user) {
        return "rm -f " + ShellQuote.quote(com.kubo.model.users.SudoFile.pathFor(checkedUser(user)));
    }

    // Folders shared with a group

    /** What a folder is before it is shared: owner, group, mode, kind, and how many things are in it. */
    public static String folderFacts(String path) {
        String p = ShellQuote.quote(checkedFolder(path));
        return "[ ! -L " + p + " ] && stat -c '%U %G %a %F' -- " + p + " && find " + p
                + " -xdev 2>/dev/null | head -n 100001 | wc -l";
    }

    /** Reads what {@link #folderFacts} printed, or null when it is not a folder that could be read. */
    public static com.kubo.model.users.Sharing.Facts facts(String output) {
        String[] lines = output == null ? new String[0] : output.strip().split("\\R");
        if (lines.length < 2) {
            return null;
        }
        String[] parts = lines[0].strip().split("\\s+", 4);
        if (parts.length < 4) {
            return null;
        }
        try {
            long count = Long.parseLong(lines[1].strip());
            return new com.kubo.model.users.Sharing.Facts(parts[0], parts[1], Integer.parseInt(parts[2], 8),
                    parts[3].startsWith("directory"), Math.max(0, Math.min(count, 100000) - 1), count > 100000);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Gives a folder to a group: every file in it the group's, the group's rights added, and with {@code inherit}
     * every folder in it marked so what is made there later is the group's too. A link is never followed.
     */
    public static String share(com.kubo.model.users.Sharing sharing) {
        String refusal = com.kubo.model.users.Sharing.refusal(sharing.path());
        if (refusal != null) {
            throw new IllegalArgumentException(refusal);
        }
        String p = ShellQuote.quote(sharing.folder());
        String g = ShellQuote.quote(checkedAnyGroup(sharing.group()));
        return "[ -d " + p + " ] && [ ! -L " + p + " ] && chgrp -R -- " + g + " " + p
                + " && chmod -R " + (sharing.write() ? "g+rwX" : "g+rX,g-w") + " -- " + p
                + (sharing.inherit() ? " && find " + p + " -type d -exec chmod g+s {} +" : "");
    }

    private static String checkedFolder(String path) {
        if (path == null || !HOME.matcher(path).matches() || path.contains("..")) {
            throw new IllegalArgumentException("Not a folder Kubo reads: " + path);
        }
        return path;
    }

    public static String checkedUser(String user) {
        if (user == null || !USER.matcher(user).matches()) {
            throw new IllegalArgumentException("Not a user name Kubo sends: " + user);
        }
        return user;
    }

    public static String checkedHome(String home) {
        if (home == null || !HOME.matcher(home).matches() || home.contains("..")) {
            throw new IllegalArgumentException("Not a home folder Kubo writes in: " + home);
        }
        return home;
    }

    /**
     * Adds one key to an account, the key on standard input. The folder and the file are made with the rights
     * sshd insists on, and belong to the account.
     *
     * @param own true for the account this session signed in as, written without root
     */
    public static String addKey(String user, String home, boolean own) {
        if (own) {
            return "umask 077 && mkdir -p ~/.ssh && cat >> ~/.ssh/authorized_keys && chmod 700 ~/.ssh"
                    + " && chmod 600 ~/.ssh/authorized_keys";
        }
        String u = ShellQuote.quote(checkedUser(user));
        String h = ShellQuote.quote(checkedHome(home));
        return "u=" + u + "; h=" + h + "; g=\"$(id -gn \"$u\")\" && install -d -m 700 -o \"$u\" -g \"$g\" \"$h/.ssh\""
                + " && cat >> \"$h/.ssh/authorized_keys\" && chown \"$u:$g\" \"$h/.ssh/authorized_keys\""
                + " && chmod 600 \"$h/.ssh/authorized_keys\"";
    }

    /** Reads an account's key file again, to check nobody changed it before it is written. */
    public static String readKeys(String home, boolean own) {
        return own ? "cat ~/.ssh/authorized_keys 2>/dev/null; true"
                : "cat " + ShellQuote.quote(checkedHome(home) + "/.ssh/authorized_keys") + " 2>/dev/null; true";
    }

    /**
     * Writes an account's whole key file, the content on standard input. Through a file beside it and a rename,
     * so the account is never left with half a file.
     */
    public static String writeKeys(String user, String home, boolean own) {
        if (own) {
            return "umask 077 && cat > ~/.ssh/authorized_keys.kubo && chmod 600 ~/.ssh/authorized_keys.kubo"
                    + " && mv -f ~/.ssh/authorized_keys.kubo ~/.ssh/authorized_keys";
        }
        String u = ShellQuote.quote(checkedUser(user));
        String h = ShellQuote.quote(checkedHome(home));
        return "u=" + u + "; h=" + h + "; g=\"$(id -gn \"$u\")\" && cat > \"$h/.ssh/authorized_keys.kubo\""
                + " && chown \"$u:$g\" \"$h/.ssh/authorized_keys.kubo\" && chmod 600 \"$h/.ssh/authorized_keys.kubo\""
                + " && mv -f \"$h/.ssh/authorized_keys.kubo\" \"$h/.ssh/authorized_keys\"";
    }

    /** The key file without one line, every other line as it was. */
    public static String withoutLine(String file, int index) {
        List<String> lines = new ArrayList<>(List.of(file.split("\\R", -1)));
        if (index < 0 || index >= lines.size()) {
            throw new IllegalArgumentException(t("that key is not in the file any more"));
        }
        lines.remove(index);
        String text = String.join("\n", lines).replaceAll("\\s+$", "");
        return text.isEmpty() ? "" : text + "\n";
    }

    /** The key file with one of its lines written again, every other as it was. */
    public static String withLine(String file, int index, String line) {
        List<String> lines = new ArrayList<>(List.of(file.split("\\R", -1)));
        if (index < 0 || index >= lines.size()) {
            throw new IllegalArgumentException(t("that key is not in the file any more"));
        }
        lines.set(index, line);
        return String.join("\n", lines).replaceAll("\\s+$", "") + "\n";
    }

    public static String lock(String user) {
        return "passwd -l " + ShellQuote.quote(checkedUser(user));
    }

    public static String unlock(String user) {
        return "passwd -u " + ShellQuote.quote(checkedUser(user));
    }

    /** Adds an account to the group that gives sudo, or takes it out. */
    public static String sudo(String user, String group, boolean give) {
        String g = ShellQuote.quote(checkedGroup(group));
        return give ? "usermod -aG " + g + " " + ShellQuote.quote(checkedUser(user))
                : "gpasswd -d " + ShellQuote.quote(checkedUser(user)) + " " + g;
    }

    /** Sets a password: chpasswd reads "account:password" on its standard input, so the password is never in it. */
    public static final String SET_PASSWORD = "chpasswd";

    /** The fingerprint of each key the server proves itself with. */
    public static final String HOST_PRINTS = "for k in ed25519 ecdsa rsa; do f=/etc/ssh/ssh_host_${k}_key.pub; "
            + "[ -r \"$f\" ] && ssh-keygen -lf \"$f\" 2>/dev/null; done; true";

    /** Each as ssh says it to who comes for the first time: SHA256:… (ED25519). */
    public static List<String> hostPrints(String output) {
        List<String> prints = new ArrayList<>();
        for (String line : output.split("\\R")) {
            Matcher found = Pattern.compile("^\\d+ (SHA256:\\S+) .*\\((\\S+)\\)$").matcher(line.strip());
            if (found.find()) {
                prints.add(found.group(1) + " (" + found.group(2) + ")");
            }
        }
        return prints;
    }

    /** What chpasswd reads for one account. A line break in the password would start another line: refused. */
    public static byte[] passwordInput(String user, char[] password) {
        checkedUser(user);
        for (char c : password) {
            if (c == '\n' || c == '\r' || c == '\0') {
                throw new IllegalArgumentException(t("a password is one line"));
            }
        }
        java.nio.CharBuffer chars = java.nio.CharBuffer.allocate(user.length() + 2 + password.length);
        chars.put(user).put(':').put(password).put('\n').flip();
        java.nio.ByteBuffer bytes = java.nio.charset.StandardCharsets.UTF_8.encode(chars);
        byte[] out = java.util.Arrays.copyOf(bytes.array(), bytes.limit());
        java.util.Arrays.fill(bytes.array(), (byte) 0);
        java.util.Arrays.fill(chars.array(), '\0');
        return out;
    }

    /**
     * Renames an account; with {@code moveHome}, its home folder follows to /home/NEW. Its own group, when it has
     * one of the same name, is renamed with it.
     */
    public static String rename(String old, String neu, boolean moveHome) {
        String from = ShellQuote.quote(checkedUser(old));
        String to = ShellQuote.quote(checkedUser(neu));
        return "usermod -l " + to + " " + from
                + (moveHome ? " && usermod -d " + ShellQuote.quote(checkedHome("/home/" + neu)) + " -m " + to : "")
                + " && if getent group " + from + " >/dev/null; then groupmod -n " + to + " " + from + "; fi";
    }

    /** Puts an account in a group, or takes it out. */
    public static String member(String user, String group, boolean add) {
        String g = ShellQuote.quote(checkedAnyGroup(group));
        String u = ShellQuote.quote(checkedUser(user));
        return add ? "usermod -aG " + g + " " + u : "gpasswd -d " + u + " " + g;
    }

    /** Makes a group, with the next free number. */
    public static String createGroup(String group) {
        return "groupadd " + ShellQuote.quote(checkedAnyGroup(group));
    }

    /** Deletes a group. The server itself refuses when it is an account's own group. */
    public static String deleteGroup(String group) {
        return "groupdel " + ShellQuote.quote(checkedAnyGroup(group));
    }

    /** Gives an account another shell, or nologin to keep it from signing in. */
    public static String shell(String user, String shell) {
        if (shell == null || !SHELL.matcher(shell).matches()) {
            throw new IllegalArgumentException("Not a shell Kubo sets: " + shell);
        }
        return "usermod -s " + ShellQuote.quote(shell) + " " + ShellQuote.quote(checkedUser(user));
    }

    /** Makes an account with its home folder. */
    public static String create(String user, String shell) {
        if (shell == null || !SHELL.matcher(shell).matches()) {
            throw new IllegalArgumentException("Not a shell Kubo sets: " + shell);
        }
        return "useradd -m -s " + ShellQuote.quote(shell) + " " + ShellQuote.quote(checkedUser(user));
    }

    /** Deletes an account; with {@code removeHome}, its home folder and its mail go too. */
    public static String delete(String user, boolean removeHome) {
        return "userdel " + (removeHome ? "-r " : "") + ShellQuote.quote(checkedUser(user));
    }

    private static String checkedAnyGroup(String group) {
        if (group == null || !GROUP.matcher(group).matches()) {
            throw new IllegalArgumentException("Not a group name Kubo sends: " + group);
        }
        return group;
    }

    private static String checkedGroup(String group) {
        if (!List.of("sudo", "wheel", "admin").contains(group)) {
            throw new IllegalArgumentException("Not a sudo group: " + group);
        }
        return group;
    }

    /** The SSH server settings Kubo keeps, with one changed, every other line kept. */
    public static String withSetting(String file, String key, String value) {
        List<String> lines = new ArrayList<>();
        boolean replaced = false;
        for (String line : (file == null ? "" : file).split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            String first = line.strip().split("\\s+")[0];
            if (first.equalsIgnoreCase(key)) {
                if (!replaced) {
                    lines.add(key + " " + value);
                    replaced = true;
                }
                continue;
            }
            lines.add(line);
        }
        if (!replaced) {
            lines.add(key + " " + value);
        }
        if (lines.stream().noneMatch(line -> line.startsWith("#"))) {
            lines.add(0, "# Written by Kubo. Read before the other files, so these values win.");
        }
        return String.join("\n", lines) + "\n";
    }

    /** Writes Kubo's settings file from standard input, then checks the whole configuration. */
    public static final String WRITE_SSHD = "cat > " + KUBO_SSHD + " && chmod 644 " + KUBO_SSHD + " && sshd -t";
    /** Puts back what was there before, or nothing, when the new settings did not pass. */
    public static final String RESTORE_SSHD = "cat > " + KUBO_SSHD + " && chmod 644 " + KUBO_SSHD;
    public static final String REMOVE_SSHD = "rm -f " + KUBO_SSHD;
    /** A reload keeps the sessions already open, this one included. */
    public static final String RELOAD_SSHD = "systemctl reload ssh 2>/dev/null || systemctl reload sshd";
    public static final String CHECK_SSHD = "sshd -T 2>/dev/null | grep -iE "
            + "'^(permitrootlogin|passwordauthentication|kbdinteractiveauthentication|challengeresponseauthentication) '";

    /** The first of these settings that sshd does not follow, by its name; null when it follows them all. */
    public static String notTaken(String checked, Map<String, String> wanted) {
        // sshd says prohibit-password by the name it had before.
        String now = checked.toLowerCase(java.util.Locale.ROOT).replace("without-password", "prohibit-password");
        return wanted.entrySet().stream().filter(one -> !now.contains((one.getKey() + " " + one.getValue()).toLowerCase(java.util.Locale.ROOT)))
                .map(Map.Entry::getKey).findFirst().orElse(null);
    }
}
