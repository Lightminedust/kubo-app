package com.kubo.conf;

import com.kubo.command.AdminPath;
import com.kubo.command.JournalFiles;
import com.kubo.conf.ConfReading.Link;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.files.ShellQuote;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the server says about a configuration file, in one round trip that changes nothing: whether each thing the
 * file names is really there (a port something listens on, and what; a socket, a folder, a certificate and when it
 * ends, an account, a unit), whether the account the program runs as can reach it, and what the program itself
 * says: nginx's test and every other file it loaded, sshd's real values, a unit's state, a tunnel's peers.
 *
 * <p>The text checked is the one in the editor, sent on standard input into a temporary file removed at once.
 * What needs root is asked only as root; otherwise it stays unknown, and is said to need root.
 */
public final class ConfCheck {

    private ConfCheck() {
    }

    private static final int PATHS = 60;

    /** How Kubo itself signed in, for what a change to sshd would do to this very connection. */
    public record Session(String user, int port, boolean byKey) {
    }

    /** Something listening: "tcp", the address as ss writes it, the port, the program when it could be read. */
    public record Listener(String proto, String address, int port, String process) {
    }

    /**
     * A certificate as read.
     *
     * @param end   when it stops being valid, in seconds; 0 when not read
     * @param match "yes" when its key is the one beside it, "no" when not, empty when not asked
     */
    public record Cert(long end, String names, String match) {
    }

    /** A process that reads the file: a unit or a container, with when it last started, 0 when unknown. */
    public record Reader(String kind, String name, String state, long since) {
    }

    /** A tunnel peer as wg shows it: its key, where it was last seen, its last handshake, bytes in and out. */
    public record Peer(String key, String endpoint, long handshake, long received, long sent) {
    }

    /** A name another loaded file also answers on a port: nginx keeps the first one it read. */
    public record Elsewhere(String name, String port, String file) {
    }

    /**
     * What the program the file belongs to says.
     *
     * @param there     the program is installed
     * @param running   it runs now
     * @param enabled   for nginx the links that load this file; for a unit its enable state
     * @param loaded    when the running program last read its configuration, in seconds; 0 when unknown
     * @param status    the test's exit status: 0 passed, -1 not run
     * @param test      what the test said
     * @param effective sshd's values as it would use them now; a unit's properties
     * @param session   sshd's values for Kubo's own connection, with the text in the editor
     * @param dropIns   other files setting values, as "file: line"
     * @param upstreams for nginx, each upstream named here that another loaded file defines, with that file
     * @param includedBy loaded files that include this one
     * @param note      why something was not asked: "needs root", "no systemd"
     */
    public record Engine(boolean there, boolean running, List<String> enabled, long loaded, int status,
                         List<String> test, Map<String, String> effective, Map<String, String> session,
                         String sessionAddress, List<String> dropIns, List<Peer> peers, List<Elsewhere> sameNames,
                         Map<String, String> upstreams, List<String> includedBy, List<String> journal,
                         String link, String note) {
        static final Engine NONE = new Engine(false, false, List.of(), 0, -1, List.of(), Map.of(), Map.of(), "",
                List.of(), List.of(), List.of(), Map.of(), List.of(), List.of(), "", "");
    }

    /**
     * The answer.
     *
     * @param mode     the file's rights in octal; empty when it is not there
     * @param mtime    when it was last written, in seconds
     * @param real     the file a link leads to, or the path itself
     * @param paths    each path: "d" a folder, "f" a file, "s" a socket, "-" absent, "?" not readable from here,
     *                 "gN" a pattern N files match
     * @param account  the account the program runs as, whose reach was asked
     * @param reach    each path the account must reach: "ok" or "no"
     * @param accounts each account or group: "u", "g", "-"
     * @param units    each unit named, with its properties
     * @param programs each program named without a path, with where it is
     */
    public record Result(boolean read, boolean root, long now, String mode, String owner, String group, long mtime,
                         String real, boolean writable, Map<String, String> paths, String account,
                         Map<String, String> reach, List<Listener> listeners, Map<String, Cert> certs,
                         Map<String, String> accounts, Map<String, Map<String, String>> units,
                         Map<String, String> programs, List<Reader> readers, boolean systemd, Engine engine) {

        public static final Result NONE = new Result(false, false, 0, "", "", "", 0, "", false, Map.of(), "",
                Map.of(), List.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(), false, Engine.NONE);

        /** Who listens on a port, the closest match first: the same address, then any address. */
        public List<Listener> listening(String proto, String address, int port) {
            List<Listener> out = new ArrayList<>();
            for (Listener l : listeners) {
                if (l.port() == port && l.proto().startsWith(proto)) {
                    out.add(l);
                }
            }
            String want = bare(address);
            out.sort((x, y) -> Boolean.compare(!bare(x.address()).equals(want), !bare(y.address()).equals(want)));
            return out;
        }

        /** True when what listens on the port answers the address asked: the same address, or every address. */
        public boolean answers(String proto, String address, int port) {
            String want = bare(address);
            for (Listener l : listening(proto, address, port)) {
                String has = bare(l.address());
                if (has.equals(want) || wildcard(has) || want.isEmpty() || wildcard(want)
                        || local(want) && local(has)) {
                    return true;
                }
            }
            return false;
        }

        /** True when the file changed after the program last read it. */
        public boolean changedSinceLoaded() {
            return engine.loaded() > 0 && mtime > 0 && mtime > engine.loaded() + 1;
        }
    }

    static String bare(String address) {
        String a = address.strip();
        int percent = a.indexOf('%');
        if (percent > 0) {
            a = a.substring(0, percent);
        }
        if (a.startsWith("[") && a.endsWith("]")) {
            a = a.substring(1, a.length() - 1);
        }
        if (a.startsWith("::ffff:")) {
            a = a.substring(7);
        }
        return a.equals("localhost") ? "127.0.0.1" : a;
    }

    private static boolean wildcard(String address) {
        return address.equals("*") || address.equals("0.0.0.0") || address.equals("::");
    }

    private static boolean local(String address) {
        return address.equals("127.0.0.1") || address.equals("::1");
    }

    /**
     * The command; the editor's text goes on standard input.
     *
     * @param path    the file's path on the server
     * @param session how Kubo signed in, for sshd; may be null
     */
    public static String command(ConfReading reading, String path, Session session) {
        ConfKind kind = reading.kind();
        StringBuilder out = new StringBuilder();
        String file = ShellQuote.quote(path);
        out.append("T=$(mktemp) && D=$(mktemp -d) || exit 1; trap 'rm -rf \"$T\" \"$D\"' EXIT; cat > \"$T\"; ");
        out.append("F=").append(file).append("; NOW=$(date +%s); ROOT=no; [ \"$(id -u)\" = 0 ] && ROOT=yes; ");
        out.append("SD=no; [ -d /run/systemd/system ] && SD=yes; ");
        out.append("echo '@@file'; echo \"root $ROOT\"; echo \"now $NOW\"; echo \"systemd $SD\"; ")
                .append("stat -c 'stat %a %U %G %Y' -- \"$F\" 2>/dev/null; R=$(readlink -f -- \"$F\" 2>/dev/null) ")
                .append("|| R=\"$F\"; [ -n \"$R\" ] || R=\"$F\"; echo \"real $R\"; ")
                .append("if [ -w \"$F\" ]; then echo 'w yes'; else echo 'w no'; fi; ");

        // Paths: each one's kind, a pattern by the files it matches.
        out.append("echo '@@paths'; for P in");
        List<String> paths = reading.paths().stream().limit(PATHS).toList();
        paths.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
        out.append("; do case $P in *'*'*|*'?'*) N=0; for G in $P; do [ -e \"$G\" ] && N=$((N+1)); done; ")
                .append("printf 'g%s %s\\n' \"$N\" \"$P\"; continue;; esac; ")
                .append("if [ -S \"$P\" ]; then printf 's %s\\n' \"$P\"; elif [ -d \"$P\" ]; then printf 'd %s\\n' \"$P\"; ")
                .append("elif [ -e \"$P\" ] || [ -L \"$P\" ]; then printf 'f %s\\n' \"$P\"; ")
                .append("elif [ -x \"$(dirname -- \"$P\")\" ]; then printf -- '- %s\\n' \"$P\"; ")
                .append("else printf '? %s\\n' \"$P\"; fi; done; ");

        // Reach: whether the account the program runs as gets to each path it must.
        List<String> reach = reach(reading);
        if (!reach.isEmpty()) {
            out.append(account(reading));
            out.append("echo '@@reach'; if [ \"$ROOT\" = yes ] && [ -n \"$ACC\" ] && id -u \"$ACC\" >/dev/null 2>&1 ")
                    .append("&& command -v runuser >/dev/null 2>&1; then echo \"as $ACC\"; for P in");
            reach.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
            out.append("; do M=${P%%:*}; Q=${P#*:}; [ -e \"$Q\" ] || continue; ")
                    .append("if runuser -u \"$ACC\" -- test -\"$M\" \"$Q\" 2>/dev/null; then printf 'ok %s\\n' \"$Q\"; ")
                    .append("else printf 'no %s\\n' \"$Q\"; fi; done; elif [ -n \"$ACC\" ]; then echo \"as $ACC\"; ")
                    .append("echo 'needs root'; fi; ");
        }

        // What listens, with the program when it may be read.
        boolean listens = !reading.addresses().isEmpty() || reading.doors().stream().anyMatch(d -> !d.ports().isEmpty());
        if (listens) {
            out.append("echo '@@listen'; { if command -v ss >/dev/null 2>&1; then ss -lntupH 2>/dev/null ")
                    .append("|| ss -lntup 2>/dev/null; elif command -v netstat >/dev/null 2>&1; then netstat -lntup ")
                    .append("2>/dev/null; fi; } | head -n 400; ");
        }

        // Certificates: when each ends, the names it covers, and whether its key is the one beside it.
        List<String> certs = reading.values(LinkKind.CERT).stream()
                .filter(c -> c.startsWith("/") && !c.contains("$")).limit(20).toList();
        if (!certs.isEmpty()) {
            out.append("echo '@@certs'; for C in");
            certs.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
            out.append("; do E=$(openssl x509 -noout -enddate -in \"$C\" 2>/dev/null | cut -d= -f2); ")
                    .append("[ -n \"$E\" ] || continue; printf 'end\\t%s\\t%s\\n' \"$C\" \"$(date -d \"$E\" +%s ")
                    .append("2>/dev/null || echo 0)\"; N=$(openssl x509 -noout -text -in \"$C\" 2>/dev/null ")
                    .append("| grep -A1 'Subject Alternative Name' | tail -n 1 | tr -d ' '); ")
                    .append("printf 'names\\t%s\\t%s\\n' \"$C\" \"$N\"; done; ");
            List<String> pairs = pairs(reading);
            if (!pairs.isEmpty()) {
                out.append("if [ \"$ROOT\" = yes ]; then for PAIR in");
                pairs.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
                out.append("; do C=${PAIR%%|*}; K=${PAIR#*|}; A=$(openssl x509 -noout -pubkey -in \"$C\" 2>/dev/null); ")
                        .append("B=$(openssl pkey -pubout -in \"$K\" 2>/dev/null); if [ -n \"$A\" ] && [ -n \"$B\" ]; ")
                        .append("then if [ \"$A\" = \"$B\" ]; then M=yes; else M=no; fi; ")
                        .append("printf 'match\\t%s\\t%s\\n' \"$C\" \"$M\"; fi; done; fi; ");
            }
        }

        List<String> accounts = reading.values(LinkKind.ACCOUNT).stream()
                .filter(a -> a.matches("[A-Za-z0-9._-]+\\$?")).limit(20).toList();
        if (!accounts.isEmpty()) {
            out.append("echo '@@accounts'; for A in");
            accounts.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
            out.append("; do if getent passwd \"$A\" >/dev/null 2>&1; then printf 'u %s\\n' \"$A\"; ")
                    .append("elif getent group \"$A\" >/dev/null 2>&1; then printf 'g %s\\n' \"$A\"; ")
                    .append("else printf -- '- %s\\n' \"$A\"; fi; done; ");
        }

        List<String> programs = reading.values(LinkKind.PROGRAM).stream()
                .filter(p -> !p.startsWith("/") && p.matches("[A-Za-z0-9._+-]+")).limit(30).toList();
        if (!programs.isEmpty()) {
            out.append("echo '@@programs'; for P in");
            programs.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
            out.append("; do W=$(command -v -- \"$P\" 2>/dev/null) && printf '%s\\t%s\\n' \"$P\" \"$W\"; done; ");
        }

        Set<String> units = new LinkedHashSet<>(reading.values(LinkKind.UNIT).stream()
                .filter(u -> u.matches("[A-Za-z0-9@._:\\\\-]+\\.[a-z]+")).limit(20).toList());
        if (kind == ConfKind.SYSTEMD) {
            units.add(unitOf(reading, path));
        }
        if (!units.isEmpty()) {
            out.append("echo '@@units'; if [ $SD = yes ]; then for U in");
            units.forEach(each -> out.append(' ').append(ShellQuote.quote(each)));
            out.append("; do echo \"@ $U\"; systemctl show -p Id,LoadState,ActiveState,SubState,UnitFileState,")
                    .append("NeedDaemonReload,FragmentPath,DropInPaths,NextElapseUSecRealtime,LastTriggerUSec,")
                    .append("ExecMainStatus,Result -- \"$U\" 2>/dev/null; ").append(since("$U")).append("done; fi; ");
        }

        if (kind != ConfKind.SYSTEMD) {
            out.append("echo '@@readers'; for U in $(grep -rlsF -e \"$F\" -e \"$R\" /etc/systemd/system ")
                    .append("/lib/systemd/system /usr/lib/systemd/system 2>/dev/null ")
                    .append("| sed 's|.*/\\([^/]*\\)\\.d/[^/]*$|\\1|; s|.*/||' | sort -u | head -n 6); do ")
                    .append("if [ $SD = yes ]; then S=$(systemctl show -p ActiveEnterTimestamp --value -- \"$U\" ")
                    .append("2>/dev/null); E=''; [ -n \"$S\" ] && E=$(date -d \"$S\" +%s 2>/dev/null); ")
                    .append("printf 'unit\\t%s\\t%s\\t%s\\n' \"$U\" \"$(systemctl is-active -- \"$U\" 2>/dev/null)\" ")
                    .append("\"$E\"; else printf 'unit\\t%s\\t\\t\\n' \"$U\"; fi; done; ");
        }

        out.append("echo '@@engine'; ");
        switch (kind) {
            case NGINX -> out.append(nginx());
            case SYSTEMD -> out.append(systemd(reading, path));
            case SSHD -> out.append(sshd(path, session));
            case WIREGUARD -> out.append(wireguard(path));
            case ENV -> out.append(env(path));
            case GENERIC -> {
            }
        }
        out.append("echo '@@end'");
        return AdminPath.with(out.toString());
    }

    private static String since(String unit) {
        return "S=$(systemctl show -p ActiveEnterTimestamp --value -- " + unit + " 2>/dev/null); "
                + "[ -n \"$S\" ] && printf 'since=%s\\n' \"$(date -d \"$S\" +%s 2>/dev/null)\"; ";
    }

    /** The account whose reach is asked: nginx's workers', a unit's User=. */
    private static String account(ConfReading reading) {
        if (reading.kind() == ConfKind.NGINX) {
            return "ACC=''; M=$(pgrep -o -x nginx 2>/dev/null); [ -n \"$M\" ] && ACC=$(ps -o user= --ppid \"$M\" "
                    + "2>/dev/null | head -n 1 | tr -d ' '); [ -n \"$ACC\" ] || ACC=$(sed -n "
                    + "'s/^[[:space:]]*user[[:space:]]\\{1,\\}\\([^;[:space:]]*\\).*/\\1/p' /etc/nginx/nginx.conf "
                    + "2>/dev/null | head -n 1); [ -n \"$ACC\" ] || { id -u www-data >/dev/null 2>&1 && ACC=www-data; "
                    + "} || { id -u nginx >/dev/null 2>&1 && ACC=nginx; }; ";
        }
        String user = reading.settings().stream().filter(s -> s.key().equals("User")).map(ConfReading.Setting::value)
                .reduce((a, b) -> b).orElse("");
        return "ACC=" + (user.matches("[A-Za-z0-9._-]+") ? ShellQuote.quote(user) : "''") + "; ";
    }

    /** What the account the program runs as must do with each path: read it, go through it, write to it. */
    static List<String> reach(ConfReading reading) {
        List<String> out = new ArrayList<>();
        for (Link link : reading.links()) {
            String value = link.value();
            if (!value.startsWith("/") || value.contains("$") || value.contains("%") || value.contains("*")) {
                continue;
            }
            String mode = switch (reading.kind()) {
                case NGINX -> switch (link.kind()) {
                    case FOLDER -> "x";
                    case PATH -> "r";
                    case SOCKET -> "w";
                    default -> "";
                };
                case SYSTEMD -> switch (link.kind()) {
                    case FOLDER -> link.note().isEmpty() || link.note().equals("optional") ? "x" : "";
                    case PROGRAM -> "x";
                    case PATH -> link.note().equals("argument") ? "r" : "";
                    default -> "";
                };
                default -> "";
            };
            String one = mode + ":" + value;
            if (!mode.isEmpty() && !out.contains(one)) {
                out.add(one);
            }
        }
        if (reading.kind() == ConfKind.SYSTEMD && reading.settings().stream().noneMatch(s -> s.key().equals("User"))) {
            return List.of();
        }
        return out.size() > 30 ? out.subList(0, 30) : out;
    }

    /** Each certificate with the key written beside it, in the same block. */
    static List<String> pairs(ConfReading reading) {
        List<String> out = new ArrayList<>();
        for (Link cert : reading.links()) {
            if (cert.kind() != LinkKind.CERT || !cert.note().isEmpty() || !cert.value().startsWith("/")) {
                continue;
            }
            for (Link key : reading.links()) {
                if (key.kind() == LinkKind.KEY && key.block() == cert.block() && key.value().startsWith("/")
                        && !key.value().contains("$")) {
                    out.add(cert.value() + "|" + key.value());
                    break;
                }
            }
        }
        return out;
    }

    static String unitOf(ConfReading reading, String path) {
        boolean dropIn = path.matches(".*\\.d/[^/]+\\.conf$");
        return dropIn ? UnitRead.changedUnit(path) : UnitRead.unitName(path);
    }

    private static String nginx() {
        return "if command -v nginx >/dev/null 2>&1; then echo 'there yes'; M=$(pgrep -o -x nginx 2>/dev/null); "
                + "if [ -n \"$M\" ]; then echo 'running yes'; A=$(ps -o etimes= --ppid \"$M\" 2>/dev/null "
                + "| sort -n | head -n 1 | tr -d ' '); [ -n \"$A\" ] && echo \"loaded $((NOW - A))\"; fi; "
                + "for L in /etc/nginx/sites-enabled/* /etc/nginx/conf.d/*.conf; do [ -e \"$L\" ] || continue; "
                + "[ \"$(readlink -f -- \"$L\")\" = \"$R\" ] && printf 'enabled %s\\n' \"$L\"; done; "
                + "if [ \"$ROOT\" = yes ]; then nginx -t > \"$D/t\" 2>&1; echo \"status $?\"; "
                + "sed 's/^/test /' \"$D/t\" | head -n 30; echo '@@dump'; nginx -T 2>/dev/null | head -n 8000; "
                + "else echo 'note needs root'; fi; else echo 'there no'; fi; ";
    }

    private static String systemd(ConfReading reading, String path) {
        String unit = ShellQuote.quote(unitOf(reading, path));
        boolean dropIn = path.matches(".*\\.d/[^/]+\\.conf$");
        StringBuilder out = new StringBuilder();
        out.append("if [ $SD = yes ]; then echo 'there yes'; U=").append(unit).append("; ")
                .append("[ \"$(systemctl is-active -- \"$U\" 2>/dev/null)\" = active ] && echo 'running yes'; ")
                .append("printf 'link %s\\n' \"$(systemctl is-enabled -- \"$U\" 2>/dev/null)\"; ");
        if (!dropIn) {
            out.append("cp \"$T\" \"$D/\"").append(ShellQuote.quote(UnitRead.unitName(path))).append("; ")
                    .append("if command -v systemd-analyze >/dev/null 2>&1; then systemd-analyze verify \"$D/\"")
                    .append(ShellQuote.quote(UnitRead.unitName(path))).append(" > \"$D/v\" 2>&1; ")
                    .append("echo \"status $?\"; grep -v '^$' \"$D/v\" | sed \"s|$D/||g; s/^/test /\" | head -n 30; fi; ");
        }
        out.append(JournalFiles.newest(30, 4)).append("; journalctl $j -u \"$U\" -n 8 --no-pager -o short-iso 2>/dev/null")
                .append(" | grep -v '^-- ' ")
                .append("| sed 's/^/journal /'; else echo 'there no'; echo 'note no systemd'; fi; ");
        return out.toString();
    }

    private static String sshd(String path, Session session) {
        boolean dropIn = path.matches(".*/sshd_config\\.d/[^/]+$");
        String user = session == null || !session.user().matches("[A-Za-z0-9._-]+") ? "root" : session.user();
        int port = session == null ? 22 : session.port();
        StringBuilder out = new StringBuilder();
        out.append("S=$(command -v sshd 2>/dev/null); [ -n \"$S\" ] || { [ -x /usr/sbin/sshd ] && S=/usr/sbin/sshd; }; ")
                .append("if [ -n \"$S\" ]; then echo 'there yes'; pgrep -x sshd >/dev/null 2>&1 && echo 'running yes'; ")
                .append("grep -Hv '^[[:space:]]*\\(#\\|$\\)' /etc/ssh/sshd_config.d/*.conf 2>/dev/null ")
                .append("| sed 's/^/dropin /' | head -n 60; ");
        // Kubo's own connection as the server sees it, behind any NAT and through sudo: the sshd process this
        // shell descends from, and its socket.
        out.append("""
                CONN=$SSH_CONNECTION; L=; P=$$
                while [ "$P" -gt 1 ] 2>/dev/null; do
                    if [ -z "$CONN" ]; then
                        CONN=$(tr '\\0' '\\n' 2>/dev/null < /proc/$P/environ | sed -n 's/^SSH_CONNECTION=//p')
                    fi
                    case "$(cat /proc/$P/comm 2>/dev/null)" in sshd|sshd-session)
                        ss -Htnp state listening 2>/dev/null | awk '/"sshd"/ {sub(/^.*:/, "", $3); print $3}' > "$D/ports"
                        if [ ! -s "$D/ports" ] && [ "$ROOT" = yes ]; then
                            "$S" -T 2>/dev/null | awk '$1 == "listenaddress" {sub(/^.*:/, "", $2); print $2}' > "$D/configured"
                            ss -Htn state listening 2>/dev/null | awk 'FILENAME != "-" {ports[$1] = 1; next}
                                {sub(/^.*:/, "", $3); if ($3 in ports) print $3}' "$D/configured" - > "$D/ports"
                        fi
                        L=$(ss -Htn state established 2>/dev/null | awk -v conn="${CONN:-$SSH_CLIENT}" '
                            BEGIN {split(conn, c, " "); sub(/^::ffff:/, "", c[1])}
                            FILENAME != "-" {ports[$1] = 1; next}
                            {
                                port = $3; sub(/^.*:/, "", port)
                                if (!(port in ports)) next
                                peer = $4; sub(/:[^:]*$/, "", peer); sub(/^\\[/, "", peer); sub(/]$/, "", peer)
                                sub(/^::ffff:/, "", peer)
                                peerPort = $4; sub(/^.*:/, "", peerPort)
                                if (c[1] && (peer != c[1] || (c[2] && peerPort != c[2]))) next
                                pair = $3 " " peer
                                if (found && found != pair) ambiguous = 1
                                found = pair
                            }
                            END {if (!ambiguous && found) print found}' "$D/ports" -)
                        break;;
                    esac
                    P=$(awk '/^PPid:/ {print $2}' /proc/$P/status 2>/dev/null)
                done
                if [ -n "$L" ]; then
                    KL=${L% *}; KP=${KL##*:}; KL=${KL%:*}; KA=${L#* }
                else
                    read -r KA CLIENT_PORT KL KP <<EOF
                $CONN
                EOF
                fi
                """)
                .append("KA=$(printf %s \"$KA\" | sed 's/^\\[//; s/]$//; s/^::ffff://'); ")
                .append("KL=$(printf %s \"$KL\" | sed 's/^\\[//; s/]$//; s/^::ffff://'); ")
                .append("[ -n \"$KA\" ] || KA=127.0.0.1; [ -n \"$KP\" ] || KP=").append(port).append("; ")
                .append("echo \"addr $KA\"; echo \"lport $KP\"; ")
                .append("printf 'groups %s\\n' \"$(id -Gn ").append(user).append(" 2>/dev/null)\"; ");
        out.append("if [ \"$ROOT\" = yes ]; then ");
        if (dropIn) {
            String name = ShellQuote.quote(path.substring(path.lastIndexOf('/') + 1));
            out.append("mkdir \"$D/d\"; cp /etc/ssh/sshd_config.d/*.conf \"$D/d/\" 2>/dev/null; cp \"$T\" \"$D/d/\"")
                    .append(name).append("; sed -e \"s#/etc/ssh/sshd_config.d/#$D/d/#g\" ")
                    .append("-e \"s#^\\([[:space:]]*[Ii]nclude[[:space:]]\\{1,\\}\\)sshd_config.d/#\\1$D/d/#\" ")
                    .append("/etc/ssh/sshd_config > \"$D/main\"; C=\"$D/main\"; ");
        } else {
            out.append("C=\"$T\"; ");
        }
        String shown = path.substring(path.lastIndexOf('/') + 1).matches("[A-Za-z0-9._-]+")
                ? path.substring(path.lastIndexOf('/') + 1) : "file";
        out.append("\"$S\" -t -f \"$C\" > \"$D/t\" 2>&1; echo \"status $?\"; sed \"s|$D/[^ :]*|").append(shown)
                .append("|g; s|$T|").append(shown).append("|g; s/^/test /\" \"$D/t\" | head -n 20; ")
                .append("W=\"user=").append(user).append(",host=$KA,addr=$KA\"; [ -n \"$KL\" ] && W=\"$W,laddr=$KL,lport=$KP\"; ")
                .append("\"$S\" -T -f \"$C\" -C \"$W\" 2>/dev/null | sed 's/^/session /' | head -n 400; ")
                .append("\"$S\" -T 2>/dev/null | sed 's/^/effective /' | head -n 400; ")
                .append("else echo 'note needs root'; fi; else echo 'there no'; fi; ");
        return out.toString();
    }

    private static String wireguard(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        String iface = ShellQuote.quote(name.endsWith(".conf") ? name.substring(0, name.length() - 5) : name);
        return "I=" + iface + "; if command -v wg >/dev/null 2>&1 || command -v wg-quick >/dev/null 2>&1; then "
                + "echo 'there yes'; ip -br link show dev \"$I\" >/dev/null 2>&1 && echo 'running yes'; "
                + "if [ $SD = yes ]; then printf 'link %s\\n' \"$(systemctl is-enabled \"wg-quick@$I\" 2>/dev/null)\"; "
                + "S=$(systemctl show -p ActiveEnterTimestamp --value \"wg-quick@$I\" 2>/dev/null); "
                + "[ -n \"$S\" ] && printf 'loaded %s\\n' \"$(date -d \"$S\" +%s 2>/dev/null)\"; fi; "
                + "if [ \"$ROOT\" = yes ]; then wg show \"$I\" dump 2>/dev/null | awk -F'\\t' "
                + "'NR>1{print \"peer \" $1 \"\\t\" $3 \"\\t\" $5 \"\\t\" $6 \"\\t\" $7}'; "
                + "cp \"$T\" \"$D/$I.conf\"; if command -v wg-quick >/dev/null 2>&1; then "
                + "wg-quick strip \"$D/$I.conf\" > /dev/null 2> \"$D/t\"; echo \"status $?\"; "
                + "sed \"s|$D/||g; s/^/test /\" \"$D/t\" | head -n 10; fi; else echo 'note needs root'; fi; "
                + "else echo 'there no'; fi; ";
    }

    private static String env(String path) {
        String folder = ShellQuote.quote(path.contains("/") ? path.substring(0, Math.max(1, path.lastIndexOf('/'))) : ".");
        return "DIR=" + folder + "; for Y in \"$DIR\"/compose.yaml \"$DIR\"/compose.yml \"$DIR\"/docker-compose.yml "
                + "\"$DIR\"/docker-compose.yaml; do [ -f \"$Y\" ] && printf 'compose %s\\n' \"$Y\"; done; "
                + "if command -v docker >/dev/null 2>&1; then for C in $(docker ps -aq --filter "
                + "\"label=com.docker.compose.project.working_dir=$DIR\" 2>/dev/null | head -n 20); do "
                + "docker inspect -f 'container {{.Name}}\t{{.State.Status}}\t{{.State.StartedAt}}' \"$C\" 2>/dev/null; "
                + "done; fi; ";
    }

    // Reading the answer

    private static final Pattern SS_PROCESS = Pattern.compile("\\(\\(\"([^\"]+)\"");

    public static Result parse(ConfReading reading, String output) {
        Map<String, List<String>> sections = new LinkedHashMap<>();
        String current = null;
        for (String raw : output.split("\\R")) {
            if (raw.startsWith("@@") && raw.matches("@@[a-z]+")) {
                current = raw.substring(2);
                sections.put(current, new ArrayList<>());
                continue;
            }
            if (current != null) {
                sections.get(current).add(raw);
            }
        }
        if (!sections.containsKey("end")) {
            return Result.NONE;
        }
        boolean root = false;
        boolean systemd = false;
        long now = 0;
        String mode = "";
        String owner = "";
        String group = "";
        long mtime = 0;
        String real = "";
        boolean writable = false;
        for (String line : sections.getOrDefault("file", List.of())) {
            String[] w = line.strip().split(" ", 2);
            if (w.length < 2) {
                continue;
            }
            switch (w[0]) {
                case "root" -> root = w[1].equals("yes");
                case "systemd" -> systemd = w[1].equals("yes");
                case "now" -> now = number(w[1]);
                case "real" -> real = w[1];
                case "w" -> writable = w[1].equals("yes");
                case "stat" -> {
                    String[] s = w[1].split(" ");
                    if (s.length >= 4) {
                        mode = s[0];
                        owner = s[1];
                        group = s[2];
                        mtime = number(s[3]);
                    }
                }
                default -> {
                }
            }
        }
        Map<String, String> paths = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("paths", List.of())) {
            int space = line.indexOf(' ');
            if (space > 0) {
                paths.put(line.substring(space + 1), line.substring(0, space));
            }
        }
        String account = "";
        Map<String, String> reach = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("reach", List.of())) {
            if (line.startsWith("as ")) {
                account = line.substring(3).strip();
            } else if (line.equals("needs root")) {
                reach.put("", "needs root");
            } else if (line.startsWith("ok ") || line.startsWith("no ")) {
                reach.put(line.substring(3), line.substring(0, 2));
            }
        }
        List<Listener> listeners = listeners(sections.getOrDefault("listen", List.of()));
        Map<String, Cert> certs = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("certs", List.of())) {
            String[] t = line.split("\t", -1);
            if (t.length < 3) {
                continue;
            }
            Cert before = certs.getOrDefault(t[1], new Cert(0, "", ""));
            switch (t[0]) {
                case "end" -> certs.put(t[1], new Cert(number(t[2]), before.names(), before.match()));
                case "names" -> certs.put(t[1], new Cert(before.end(), t[2].replace("DNS:", "").replace(",", " "),
                        before.match()));
                case "match" -> certs.put(t[1], new Cert(before.end(), before.names(), t[2]));
                default -> {
                }
            }
        }
        Map<String, String> accounts = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("accounts", List.of())) {
            int space = line.indexOf(' ');
            if (space > 0) {
                accounts.put(line.substring(space + 1).strip(), line.substring(0, space));
            }
        }
        Map<String, Map<String, String>> units = new LinkedHashMap<>();
        Map<String, String> unit = null;
        for (String line : sections.getOrDefault("units", List.of())) {
            if (line.startsWith("@ ")) {
                unit = new LinkedHashMap<>();
                units.put(line.substring(2).strip(), unit);
            } else if (unit != null && line.contains("=")) {
                unit.put(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1));
            }
        }
        Map<String, String> programs = new LinkedHashMap<>();
        for (String line : sections.getOrDefault("programs", List.of())) {
            String[] t = line.split("\t", 2);
            if (t.length == 2) {
                programs.put(t[0], t[1]);
            }
        }
        List<Reader> readers = new ArrayList<>();
        for (String line : sections.getOrDefault("readers", List.of())) {
            String[] t = line.split("\t", -1);
            if (t.length >= 4 && t[0].equals("unit")) {
                readers.add(new Reader("unit", t[1], t[2], number(t[3])));
            }
        }
        Engine engine = engine(reading, sections, readers);
        return new Result(true, root, now, mode, owner, group, mtime, real.isEmpty() ? "" : real, writable,
                paths, account, reach, listeners, certs, accounts, units, programs, List.copyOf(readers), systemd,
                engine);
    }

    /** ss or netstat lines: what listens, where, and which program when it could be read. */
    static List<Listener> listeners(List<String> lines) {
        List<Listener> out = new ArrayList<>();
        for (String line : lines) {
            String[] t = line.strip().split("\\s+");
            if (t.length < 5 || t[0].equalsIgnoreCase("Netid") || t[0].equalsIgnoreCase("Proto")
                    || t[0].startsWith("Active")) {
                continue;
            }
            boolean ss = !t[1].matches("\\d+");
            String proto = t[0].toLowerCase(Locale.ROOT).replace("6", "");
            String local = ss ? t[4] : t[3];
            int colon = local.lastIndexOf(':');
            if (colon < 0) {
                continue;
            }
            String address = local.substring(0, colon);
            String portText = local.substring(colon + 1);
            if (!portText.matches("\\d+")) {
                continue;
            }
            String process = "";
            Matcher m = SS_PROCESS.matcher(line);
            if (m.find()) {
                process = m.group(1);
            } else if (!ss) {
                // netstat: "1234/nginx: master" after the state, the program after the number.
                for (int k = 4; k < t.length; k++) {
                    if (t[k].matches("\\d+/\\S+")) {
                        process = t[k].substring(t[k].indexOf('/') + 1).replaceFirst(":$", "");
                        break;
                    }
                }
            }
            Listener listener = new Listener(proto, address, Integer.parseInt(portText), process);
            if (!out.contains(listener)) {
                out.add(listener);
            }
        }
        return List.copyOf(out);
    }

    private static Engine engine(ConfReading reading, Map<String, List<String>> sections, List<Reader> readers) {
        boolean there = false;
        boolean running = false;
        List<String> enabled = new ArrayList<>();
        long loaded = 0;
        int status = -1;
        List<String> test = new ArrayList<>();
        Map<String, String> effective = new LinkedHashMap<>();
        Map<String, String> session = new LinkedHashMap<>();
        String address = "";
        List<String> dropIns = new ArrayList<>();
        List<Peer> peers = new ArrayList<>();
        List<String> journal = new ArrayList<>();
        String link = "";
        String note = "";
        for (String line : sections.getOrDefault("engine", List.of())) {
            int space = line.indexOf(' ');
            String word = space < 0 ? line.strip() : line.substring(0, space);
            String rest = space < 0 ? "" : line.substring(space + 1);
            switch (word) {
                case "there" -> there = rest.equals("yes");
                case "running" -> running = rest.equals("yes");
                case "enabled" -> enabled.add(rest);
                case "loaded" -> loaded = number(rest);
                case "status" -> status = (int) number(rest);
                case "test" -> test.add(rest);
                case "link" -> link = rest.strip();
                case "note" -> note = rest.strip();
                case "addr" -> address = rest.strip();
                case "groups" -> session.put("@groups", rest.strip());
                case "lport" -> session.put("@lport", rest.strip());
                case "journal" -> journal.add(rest);
                case "dropin" -> dropIns.add(rest);
                case "session", "effective" -> {
                    int gap = rest.indexOf(' ');
                    String key = gap < 0 ? rest : rest.substring(0, gap);
                    String value = gap < 0 ? "" : rest.substring(gap + 1);
                    Map<String, String> into = word.equals("session") ? session : effective;
                    into.merge(key.toLowerCase(Locale.ROOT), value, (a, b) -> a + "\n" + b);
                }
                case "peer" -> {
                    String[] t = rest.split("\t", -1);
                    if (t.length >= 5) {
                        peers.add(new Peer(t[0], t[1].equals("(none)") ? "" : t[1], number(t[2]), number(t[3]),
                                number(t[4])));
                    }
                }
                case "compose" -> readers.add(new Reader("compose", rest.strip(), "", 0));
                case "container" -> {
                    String[] t = rest.split("\t", -1);
                    if (t.length >= 3) {
                        long started = 0;
                        try {
                            started = Instant.parse(t[2].strip()).getEpochSecond();
                        } catch (RuntimeException ignored) {
                            // A container never started has a zero date.
                        }
                        readers.add(new Reader("container", t[0].replaceFirst("^/", ""), t[1], started));
                    }
                }
                default -> {
                }
            }
        }
        if (reading.kind() == ConfKind.SYSTEMD) {
            Map<String, String> props = null;
            for (String line : sections.getOrDefault("units", List.of())) {
                if (line.startsWith("@ ")) {
                    String name = line.substring(2).strip();
                    props = name.equals(unitOf(reading, reading.path())) ? effective : null;
                } else if (props != null && line.contains("=")) {
                    props.put(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1));
                }
            }
            loaded = number(effective.getOrDefault("since", "0"));
        }
        List<Elsewhere> same = new ArrayList<>();
        Map<String, String> upstreams = new LinkedHashMap<>();
        List<String> includedBy = new ArrayList<>();
        if (reading.kind() == ConfKind.NGINX && sections.containsKey("dump")) {
            dump(reading, sections.get("dump"), sections.getOrDefault("file", List.of()), enabled, same, upstreams,
                    includedBy);
        }
        return new Engine(there, running, List.copyOf(enabled), loaded, status, List.copyOf(test), effective,
                session, address, List.copyOf(dropIns), List.copyOf(peers), List.copyOf(same), upstreams,
                List.copyOf(includedBy), List.copyOf(journal), link, note);
    }

    /**
     * nginx -T: every file nginx loaded, each after a "# configuration file X:" line. Read for what touches this
     * file: another file answering the same name on the same port, the upstreams it names defined elsewhere, the
     * files including it.
     */
    private static void dump(ConfReading reading, List<String> lines, List<String> fileLines, List<String> enabled,
                             List<Elsewhere> same, Map<String, String> upstreams, List<String> includedBy) {
        String real = fileLines.stream().filter(l -> l.startsWith("real ")).map(l -> l.substring(5).strip())
                .findFirst().orElse("");
        Set<String> mine = new LinkedHashSet<>(enabled);
        if (!real.isEmpty()) {
            mine.add(real);
        }
        Map<String, StringBuilder> files = new LinkedHashMap<>();
        StringBuilder current = null;
        Pattern header = Pattern.compile("^# configuration file (.+):$");
        for (String line : lines) {
            Matcher m = header.matcher(line);
            if (m.matches()) {
                current = files.computeIfAbsent(m.group(1), k -> new StringBuilder());
                continue;
            }
            if (current != null) {
                current.append(line).append('\n');
            }
        }
        Set<String> names = new LinkedHashSet<>();
        for (ConfReading.Say say : namesOf(reading)) {
            for (String name : say.detail().split("\\s+")) {
                if (!name.isEmpty() && !name.equals("_")) {
                    names.add(name.toLowerCase(Locale.ROOT));
                }
            }
        }
        Set<String> ports = new LinkedHashSet<>();
        reading.doors().forEach(d -> d.ports().forEach(p -> ports.add(p.substring(p.lastIndexOf(':') + 1))));
        Set<String> wanted = new LinkedHashSet<>(reading.values(LinkKind.UPSTREAM));
        for (Map.Entry<String, StringBuilder> entry : files.entrySet()) {
            String name = entry.getKey();
            if (mine.contains(name)) {
                continue;
            }
            ConfReading other = ConfReading.read(ConfKind.NGINX, name, entry.getValue().toString());
            for (Link include : other.links()) {
                if (include.kind() == LinkKind.INCLUDE && mine.stream().anyMatch(p -> glob(include.value(), p))
                        && !includedBy.contains(name)) {
                    includedBy.add(name);
                }
            }
            for (int k = 0; k < other.blocks().size(); k++) {
                ConfReading.Block block = other.blocks().get(k);
                if (block.kind().equals("upstream") && wanted.contains(block.label().strip())) {
                    upstreams.put(block.label().strip(), name);
                }
                if (!block.kind().equals("server") || names.isEmpty()) {
                    continue;
                }
                int index = k;
                Set<String> otherPorts = new LinkedHashSet<>();
                other.doors().stream().filter(d -> d.block() == index)
                        .forEach(d -> d.ports().forEach(p -> otherPorts.add(p.substring(p.lastIndexOf(':') + 1))));
                for (Map.Entry<Integer, ConfReading.Say> say : other.says().entrySet()) {
                    if (say.getValue().sign() != ConfReading.Sign.NAME || say.getKey() < block.line()
                            || say.getKey() > block.end()) {
                        continue;
                    }
                    for (String n : say.getValue().detail().split("\\s+")) {
                        if (!names.contains(n.toLowerCase(Locale.ROOT))) {
                            continue;
                        }
                        for (String port : otherPorts) {
                            Elsewhere found = new Elsewhere(n, port, name);
                            if (ports.contains(port) && !same.contains(found)) {
                                same.add(found);
                            }
                        }
                    }
                }
            }
        }
    }

    private static List<ConfReading.Say> namesOf(ConfReading reading) {
        return reading.says().values().stream().filter(s -> s.sign() == ConfReading.Sign.NAME).toList();
    }

    /** Whether a path matches an nginx include pattern: "*" and "?" within one folder. */
    static boolean glob(String pattern, String path) {
        StringBuilder regex = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '*' -> regex.append("[^/]*");
                case '?' -> regex.append("[^/]");
                default -> regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return path.matches(regex.toString());
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
