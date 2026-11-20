package com.kubo.users;

import com.kubo.files.ShellQuote;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Login;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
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

    /** The lines of sshd's log that say who got in and who was refused. */
    private static final String SSH_EVENTS = "Accepted |Failed |Invalid user |(closed by|Disconnected from) "
            + "(authenticating|invalid) user ";

    /** A line of sshd's log: when, in one of three forms, the process, and what it said. */
    private static final Pattern LOG_LINE = Pattern.compile("^(?:(\\d{9,11})(?:\\.\\d+)?"
            + "|(\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d)(?:\\.\\d+)?(Z|[+-]\\d\\d:?\\d\\d)?"
            + "|([A-Z][a-z]{2}) +(\\d{1,2}) (\\d\\d:\\d\\d:\\d\\d))"
            + " \\S+ sshd(?:-session)?\\[(\\d+)\\]: (.*)$");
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
     * One round trip: the clock, who is asking, the accounts, the groups that give sudo and docker, whether
     * each password is set, the authorized keys, the SSH server's settings, and the sign ins. Run as root when
     * root is on, which is what makes other accounts' keys, the shadow entries and the failed attempts
     * readable.
     */
    public static final String READ = String.join(" ",
            "echo '@@now'; date +%s; date +%z;",
            "echo '@@login'; echo \"${SUDO_USER:-$(id -un)}\";",
            "echo '@@passwd'; getent passwd;",
            "echo '@@allgroups'; getent group;",
            "echo '@@shells'; grep -v '^#' /etc/shells 2>/dev/null;",
            "echo '@@group'; getent group sudo wheel admin docker 2>/dev/null;",
            "echo '@@shadow'; getent shadow 2>/dev/null | awk -F: '{ print $1 \":\" substr($2, 1, 1) }';",
            "echo '@@keys'; getent passwd | while IFS=: read -r u x uid gid g home shell; do",
            "if [ \"$uid\" = 0 ] || { [ \"$uid\" -ge 1000 ] && [ \"$uid\" -lt 65534 ]; }; then",
            "f=\"$home/.ssh/authorized_keys\";",
            "if [ -r \"$f\" ]; then echo \"@@@ $u\"; cat \"$f\"; echo; elif [ -e \"$f\" ]; then echo \"@@! $u\"; fi;",
            "fi; done;",
            "echo '@@sshd'; sshd -T 2>/dev/null | grep -iE '^(port|permitrootlogin|passwordauthentication|"
                    + "pubkeyauthentication|kbdinteractiveauthentication|challengeresponseauthentication) ';",
            "echo '@@include'; grep -iE '^[[:space:]]*Include[[:space:]].*sshd_config\\.d' /etc/ssh/sshd_config "
                    + "2>/dev/null;",
            "echo '@@kubo'; cat " + KUBO_SSHD + " 2>/dev/null;",
            // Who may read the system journal: root, and the adm and systemd-journal groups.
            "echo '@@journal'; if [ \"$(id -u)\" = 0 ] || id -nG 2>/dev/null | grep -qwE 'adm|systemd-journal';"
                    + " then echo open; fi;",
            // Every sign in and every refused attempt of two weeks, as sshd logged them: the journal, or the
            // syslog file when sshd writes there instead. Kubo's own sessions are in it, last is not: sshd
            // writes wtmp only for sessions with a terminal.
            "echo '@@sshlog'; j=$(journalctl -q --no-pager -o short-unix --since '14 days ago' -t sshd"
                    + " -t sshd-session 2>/dev/null | grep -E '" + SSH_EVENTS + "' | tail -n 6000);",
            "if [ -n \"$j\" ]; then printf '%s\\n' \"$j\"; else for f in /var/log/auth.log /var/log/secure; do"
                    + " [ -r \"$f\" ] && grep -hE 'sshd(-session)?\\[' \"$f\" | grep -E '" + SSH_EVENTS
                    + "' | tail -n 6000; done; fi;",
            "echo '@@last'; LC_ALL=C last -F -w -n 300 2>/dev/null;",
            "echo '@@lastb'; LC_ALL=C lastb -F -w -n 400 2>/dev/null || echo '@@closed';",
            "echo '@@end'");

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
            String first = line.substring(colon + 1).strip();
            states.put(line.substring(0, colon), first.isEmpty() ? Account.Password.EMPTY
                    : first.equals("!") || first.equals("*") ? Account.Password.LOCKED : Account.Password.SET);
        }
        return states;
    }

    /**
     * The accounts people sign in with: root, and every account from uid 1000 up to the one before nobody,
     * with its groups, its password state and its keys.
     */
    public static List<Account> accounts(String output) {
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
            if (uid != 0 && (uid < 1000 || uid >= 65534)) {
                continue;
            }
            String name = parts[0];
            String file = keyFiles.getOrDefault(name, "");
            List<AuthorizedKey> keys = keys(file);
            boolean sudoer = uid == 0 || !sudo.isEmpty() && groups.getOrDefault(sudo, Set.of()).contains(name);
            boolean docker = groups.getOrDefault("docker", Set.of()).contains(name);
            accounts.add(new Account(name, uid, parts[5], parts[6], sudoer, docker,
                    passwords.getOrDefault(name, Account.Password.UNKNOWN), keys, !closed.contains(name), file));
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
            Matcher matcher = LOG_LINE.matcher(line.strip());
            if (!matcher.matches()) {
                continue;
            }
            any = true;
            Instant at = logTime(matcher, now, offset);
            if (at == null) {
                continue;
            }
            String pid = matcher.group(7);
            String message = matcher.group(8);
            Matcher found = ACCEPTED.matcher(message);
            if (found.find()) {
                logins.add(new Login(found.group(2), found.group(3), at, true, found.group(1),
                        found.group(4) == null ? "" : found.group(4)));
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
            throw new IllegalArgumentException("That key is not in the file any more");
        }
        lines.remove(index);
        String text = String.join("\n", lines).replaceAll("\\s+$", "");
        return text.isEmpty() ? "" : text + "\n";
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

    /** What chpasswd reads for one account. A line break in the password would start another line: refused. */
    public static byte[] passwordInput(String user, char[] password) {
        checkedUser(user);
        for (char c : password) {
            if (c == '\n' || c == '\r' || c == '\0') {
                throw new IllegalArgumentException("A password is one line");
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
}
