package com.kubo.conf;

import com.kubo.shell.ShellSecrets;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a configuration file means, read from its text alone: its blocks; the doors things come in by (a port, a
 * domain, a schedule, the machine starting); the things it leads to (an address, a socket, a folder, a certificate,
 * a program, an account, another unit, a peer); what one line does to another (a value that hides one written
 * later, headers a block stops inheriting); and what is risky, each with its fix when there is one.
 *
 * <p>Nothing here asks the server; {@link ConfCheck} says, for each thing named, whether it is really there.
 */
public final class ConfReading {

    /** What a line does, for the sign in the margin and the words under the text. */
    public enum Sign {
        DOOR, NAME, FORWARD, FOLDER, FILE, CERT, INCLUDE, SECRET, PROGRAM, ACCOUNT, UNIT, PEER, NETWORK, REDIRECT,
        DENY, LOG, SCHEDULE, BOOT, SETTING, BLOCK
    }

    /** A block of an nginx file, or a section of the others. */
    public record Block(String kind, String label, int line, int end, int depth) {
    }

    public enum DoorKind { PORT, NAME, BOOT, SCHEDULE, SOCKET, WATCH, MANUAL, CHANGES }

    /**
     * A way things come in: a port and the names answered there, the machine starting, a schedule.
     *
     * @param ports what must be listening for it to be open, as "tcp:*:80", "tcp:[::]:443", "udp:*:51820"
     */
    public record Door(DoorKind kind, String label, String detail, int line, int block, List<String> ports) {
        public Door {
            ports = ports == null ? List.of() : List.copyOf(ports);
        }
    }

    public enum LinkKind {
        ADDRESS, SOCKET, UPSTREAM, PATH, FOLDER, CERT, KEY, INCLUDE, PROGRAM, ACCOUNT, UNIT, PEER, NETWORK,
        REDIRECT, LOG
    }

    /**
     * Something the file leads to.
     *
     * @param value what is checked on the server: an address, a path, a name
     * @param note  what the file says of it, in a few technical words: "tls", "optional", "%i"
     * @param via   the name it is reached through: an upstream, a peer; empty when direct
     */
    public record Link(LinkKind kind, String value, String note, List<Integer> lines, int block, String via) {
    }

    public enum Level { RISK, WARN, NOTE }

    public enum Kind {
        // every kind
        SECRET, CRLF,
        // nginx
        UNCLOSED, STRAY_CLOSE, NO_SEMICOLON, SSL_NO_CERT, NAME_TWICE, DEFAULT_TWICE, LOCATION_TWICE,
        HEADERS_DROPPED, HTTP_OPEN, AUTOINDEX, OLD_TLS, UPSTREAM_ELSEWHERE,
        // systemd
        NO_EXECSTART, MANY_EXECSTART, AS_ROOT, NO_RESTART, NO_INSTALL, SECRET_IN_UNIT, RELATIVE_PATH, KEY_CASE,
        // sshd
        FIRST_WINS, ROOT_LOGIN, PASSWORDS_ON, PASSWORDS_DEFAULT, EMPTY_PASSWORDS, NOT_IN_MATCH,
        // WireGuard
        OVERLAP, ALL_TRAFFIC, SAME_PEER, NO_PRIVATE_KEY, SAVE_CONFIG,
        // env and the others
        TWICE, SPACES, BAD_NAME
    }

    /** A change to the text, offered next to a finding: the whole text in, the whole text out. */
    public record Fix(String word, UnaryOperator<String> change) {
    }

    /**
     * Something read.
     *
     * @param subject   the thing it is about, as written: a key, a name, a path
     * @param other     what it collides with, as written; empty when nothing
     * @param otherLine the line of that other thing, 0 when none
     */
    public record Finding(Kind kind, Level level, int line, String subject, String other, int otherLine, Fix fix) {
    }

    /** What a line says, for under the text: what it does and to what. */
    public record Say(Sign sign, String detail) {
    }

    /** A key with its value, where it is written. */
    public record Setting(String key, String value, int line, String block) {
    }

    private final ConfKind kind;
    private final String path;
    private final String name;
    private final List<Block> blocks;
    private final List<Door> doors;
    private final List<Link> links;
    private final List<Finding> findings;
    private final List<ShellSecrets.Secret> secrets;
    private final Map<Integer, Sign> signs;
    private final Map<Integer, Say> says;
    private final List<String[]> facts;
    private final Set<String> verbs;
    private final List<Setting> settings;

    ConfReading(Builder b) {
        this.kind = b.kind;
        this.path = b.path;
        this.name = b.name;
        this.blocks = List.copyOf(b.blocks);
        this.doors = List.copyOf(b.doors);
        List<Link> merged = new ArrayList<>();
        for (Link link : b.links) {
            int same = -1;
            for (int k = 0; k < merged.size(); k++) {
                Link other = merged.get(k);
                if (other.kind() == link.kind() && other.value().equals(link.value()) && other.via().equals(link.via())) {
                    same = k;
                    break;
                }
            }
            if (same < 0) {
                merged.add(link);
            } else {
                Link other = merged.get(same);
                Set<Integer> lines = new java.util.TreeSet<>(other.lines());
                lines.addAll(link.lines());
                String note = other.note().isEmpty() ? link.note() : other.note();
                merged.set(same, new Link(other.kind(), other.value(), note, List.copyOf(lines), other.block(),
                        other.via()));
            }
        }
        this.links = List.copyOf(merged);
        List<Finding> sorted = new ArrayList<>(b.findings);
        sorted.sort((x, y) -> x.level() != y.level() ? x.level().compareTo(y.level())
                : Integer.compare(x.line(), y.line()));
        this.findings = List.copyOf(sorted);
        this.secrets = List.copyOf(b.secrets);
        this.signs = Collections.unmodifiableMap(new TreeMap<>(b.signs));
        this.says = Collections.unmodifiableMap(new TreeMap<>(b.says));
        this.facts = List.copyOf(b.facts);
        this.verbs = Collections.unmodifiableSet(new LinkedHashSet<>(b.verbs));
        this.settings = List.copyOf(b.settings);
    }

    /** Reads a file of a kind; the path says where relative names lead and names the unit or the interface. */
    public static ConfReading read(ConfKind kind, String path, String text) {
        String body = text == null ? "" : text;
        Builder b = new Builder(kind, path, body);
        switch (kind) {
            case NGINX -> NginxRead.read(b);
            case SYSTEMD -> UnitRead.read(b);
            case SSHD -> SshdRead.read(b);
            case WIREGUARD -> WireguardRead.read(b);
            case ENV -> EnvRead.read(b);
            case GENERIC -> IniRead.read(b);
        }
        b.common();
        return new ConfReading(b);
    }

    public ConfKind kind() {
        return kind;
    }

    public String name() {
        return name;
    }

    /** The path the file was read for. */
    public String path() {
        return path;
    }

    public List<Block> blocks() {
        return blocks;
    }

    public List<Door> doors() {
        return doors;
    }

    public List<Link> links() {
        return links;
    }

    public List<Finding> findings() {
        return findings;
    }

    public List<ShellSecrets.Secret> secrets() {
        return secrets;
    }

    public Map<Integer, Sign> signs() {
        return signs;
    }

    public Map<Integer, Say> says() {
        return says;
    }

    /** A few lines that sum the file up: a word, then what it holds. */
    public List<String[]> facts() {
        return facts;
    }

    /** What the file does, in a few English words the screen translates: "forwards", "runs at boot". */
    public Set<String> verbs() {
        return verbs;
    }

    /** Its keys and values in the order written: for sshd, systemd and the other files of keys. */
    public List<Setting> settings() {
        return settings;
    }

    /** The lines where something was found, for the margin. */
    public Set<Integer> findingLines() {
        Set<Integer> lines = new java.util.HashSet<>();
        for (Finding finding : findings) {
            if (finding.line() > 0) {
                lines.add(finding.line());
            }
        }
        return lines;
    }

    /** Every address, socket and path to ask the server about, without the ones a variable stands in. */
    public List<String> addresses() {
        List<String> out = new ArrayList<>();
        for (Link link : links) {
            if ((link.kind() == LinkKind.ADDRESS) && !link.value().contains("$") && !out.contains(link.value())) {
                out.add(link.value());
            }
        }
        return out;
    }

    public List<String> paths() {
        List<String> out = new ArrayList<>();
        for (Link link : links) {
            boolean path = switch (link.kind()) {
                case SOCKET, PATH, FOLDER, CERT, KEY, INCLUDE, PROGRAM, LOG -> true;
                default -> false;
            };
            String value = link.kind() == LinkKind.SOCKET && link.value().startsWith("unix:")
                    ? link.value().substring(5) : link.value();
            if (path && value.startsWith("/") && !value.contains("$") && !value.contains("%") && !out.contains(value)) {
                out.add(value);
            }
        }
        return out;
    }

    public List<String> values(LinkKind kind) {
        List<String> out = new ArrayList<>();
        for (Link link : links) {
            if (link.kind() == kind && !out.contains(link.value())) {
                out.add(link.value());
            }
        }
        return out;
    }

    /** The secret kinds this reading can name, for the words to translate. */
    /** Every verb a reading can give, for the words to translate. */
    public static List<String> verbWords() {
        return List.of("forwards", "redirects", "runs on a schedule", "encrypts", "serves files", "lets in by key",
                "refuses", "lets root in", "routes all traffic", "lets in by password", "asks a password", "limits",
                "restarts", "changes a unit", "runs at boot", "listens", "watches a path", "joins a private network",
                "sets variables", "lets in only some users");
    }

    /** Every word a fact line can start with. */
    public static List<String> factWords() {
        return List.of("servers", "names", "ports", "goes to", "unit", "type", "runs", "as", "waits for", "restart",
                "port", "passwords", "root", "users", "match", "interface", "address", "peers", "variables",
                "sections", "keys");
    }

    public static Set<String> secretKinds() {
        Set<String> kinds = new java.util.TreeSet<>(ShellSecrets.kinds());
        kinds.add("private key");
        kinds.add("shared key");
        kinds.add("password");
        return kinds;
    }

    // Building

    /** What the readers fill in. */
    static final class Builder {
        final ConfKind kind;
        final String path;
        final String name;
        final String text;
        final String[] lines;
        final int[] starts;
        final List<Block> blocks = new ArrayList<>();
        final List<Door> doors = new ArrayList<>();
        final List<Link> links = new ArrayList<>();
        final List<Finding> findings = new ArrayList<>();
        final List<ShellSecrets.Secret> secrets = new ArrayList<>();
        final Map<Integer, Sign> signs = new LinkedHashMap<>();
        final Map<Integer, Say> says = new LinkedHashMap<>();
        final List<String[]> facts = new ArrayList<>();
        final Set<String> verbs = new LinkedHashSet<>();
        final List<Setting> settings = new ArrayList<>();

        Builder(ConfKind kind, String path, String text) {
            this.kind = kind;
            this.path = path == null ? "" : path;
            this.name = this.path.substring(this.path.lastIndexOf('/') + 1);
            this.text = text;
            this.lines = text.split("\n", -1);
            this.starts = new int[lines.length];
            int at = 0;
            for (int k = 0; k < lines.length; k++) {
                starts[k] = at;
                at += lines[k].length() + 1;
            }
        }

        /** The line holding an offset, counted from 1. */
        int lineOf(int offset) {
            int index = java.util.Arrays.binarySearch(starts, offset);
            return (index >= 0 ? index : -index - 2) + 1;
        }

        /** A line's text, counted from 1, without its line ending. */
        String line(int line) {
            String raw = line >= 1 && line <= lines.length ? lines[line - 1] : "";
            return raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
        }

        void sign(int line, Sign sign) {
            Sign before = signs.get(line);
            // A secret outranks what the line otherwise does: it is what the margin must show.
            if (before == null || sign == Sign.SECRET) {
                signs.put(line, sign);
            }
        }

        void say(int line, Sign sign, String detail) {
            says.putIfAbsent(line, new Say(sign, detail));
            sign(line, sign);
        }

        void link(LinkKind kind, String value, String note, int line, int block, String via) {
            if (value == null || value.isBlank()) {
                return;
            }
            links.add(new Link(kind, value, note == null ? "" : note, List.of(line), block, via == null ? "" : via));
        }

        void find(Kind kind, Level level, int line, String subject) {
            findings.add(new Finding(kind, level, line, subject, "", 0, null));
        }

        void find(Kind kind, Level level, int line, String subject, Fix fix) {
            findings.add(new Finding(kind, level, line, subject, "", 0, fix));
        }

        void find(Kind kind, Level level, int line, String subject, String other, int otherLine, Fix fix) {
            findings.add(new Finding(kind, level, line, subject, other, otherLine, fix));
        }

        void fact(String word, String value) {
            if (value != null && !value.isBlank()) {
                facts.add(new String[]{word, value});
            }
        }

        /** What every kind shares: the secrets and Windows line endings. */
        void common() {
            for (ShellSecrets.Secret secret : ConfReading.findSecrets(kind, text)) {
                if (secrets.stream().anyMatch(o -> secret.start() < o.end() && secret.end() > o.start())) {
                    continue;
                }
                secrets.add(secret);
                sign(secret.line(), Sign.SECRET);
            }
            secrets.sort(java.util.Comparator.comparingInt(ShellSecrets.Secret::start));
            if (!secrets.isEmpty() && findings.stream().noneMatch(f -> f.kind() == Kind.SECRET_IN_UNIT)) {
                ShellSecrets.Secret first = secrets.get(0);
                find(Kind.SECRET, Level.WARN, first.line(), first.kind(),
                        secrets.size() > 1 ? String.valueOf(secrets.size()) : "", 0, null);
            }
            if (text.contains("\r\n")) {
                find(Kind.CRLF, kind == ConfKind.NGINX || kind == ConfKind.GENERIC ? Level.NOTE : Level.RISK, 0, "",
                        new Fix("to LF", all -> all.replace("\r\n", "\n")));
            }
        }
    }

    // Secrets

    private static final Pattern KEY_VALUE_SECRET = Pattern.compile(
            "(?im)^[ \\t]*(?:export[ \\t]+)?[A-Za-z0-9_.-]*(?:password|passwd|passphrase|secret|token|api[_.-]?key|"
                    + "requirepass|masterauth|private[_.-]?key)[A-Za-z0-9_.-]*[ \\t]*[=:][ \\t]*"
                    + "(?:\"([^\"\\n$][^\"\\n]*)\"|'([^'\\n]+)'|([^\\s\"'$#;][^\\s#;]*))");
    private static final Pattern NOT_A_SECRET = Pattern.compile(
            "(?i)^[ \\t]*(?:export[ \\t]+)?[A-Za-z0-9_.-]*[_.-](?:file|path|dir|name|user|len|length|url|header|count|env|"
                    + "var|cmd|command|enabled|required|min|max|minlength)[ \\t]*[=:]");
    private static final Pattern WG_KEY = Pattern.compile("(?im)^[ \\t]*(PrivateKey|PresharedKey)[ \\t]*=[ \\t]*(\\S+)");

    /** The secrets of a file: what a script's would be, then the keys a configuration names for what they hold. */
    static List<ShellSecrets.Secret> findSecrets(ConfKind kind, String text) {
        List<ShellSecrets.Secret> found = new ArrayList<>(ShellSecrets.find(text));
        Matcher wg = WG_KEY.matcher(text);
        while (wg.find()) {
            add(found, text, wg.start(2), wg.end(2), wg.group(1).equalsIgnoreCase("PrivateKey") ? "private key"
                    : "shared key");
        }
        if (kind != ConfKind.NGINX) {
            Matcher m = KEY_VALUE_SECRET.matcher(text);
            while (m.find()) {
                int group = m.group(1) != null ? 1 : m.group(2) != null ? 2 : 3;
                if (m.group(group) == null || NOT_A_SECRET.matcher(m.group()).find()) {
                    continue;
                }
                String value = m.group(group);
                if (value.matches("(?i)(yes|no|true|false|on|off|none|null|changeme|\\*+|x+)")) {
                    continue;
                }
                add(found, text, m.start(group), m.end(group), "password");
            }
        }
        found.sort(java.util.Comparator.comparingInt(ShellSecrets.Secret::start));
        return found;
    }

    private static void add(List<ShellSecrets.Secret> found, String text, int start, int end, String kind) {
        if (end <= start || found.stream().anyMatch(other -> start < other.end() && end > other.start())) {
            return;
        }
        int line = 1;
        for (int k = 0; k < start; k++) {
            if (text.charAt(k) == '\n') {
                line++;
            }
        }
        found.add(new ShellSecrets.Secret(line, start, end, kind));
    }

    /** The text with every secret put out of sight, for the words shown about it. */
    public String masked(String value) {
        return ShellSecrets.mask(value);
    }

    // Helpers the readers share

    /** A line with its value part replaced, keeping its indent and what precedes the value. */
    static UnaryOperator<String> replaceLine(int line, String changed) {
        return all -> {
            String[] parts = all.split("\n", -1);
            if (line < 1 || line > parts.length) {
                return all;
            }
            boolean cr = parts[line - 1].endsWith("\r");
            parts[line - 1] = changed + (cr ? "\r" : "");
            return String.join("\n", parts);
        };
    }

    /** A text put after a line, on its own lines. */
    static UnaryOperator<String> insertAfter(int line, String added) {
        return all -> {
            String[] parts = all.split("\n", -1);
            int at = Math.max(0, Math.min(parts.length, line));
            List<String> out = new ArrayList<>(List.of(parts));
            List<String> more = List.of(added.split("\n", -1));
            out.addAll(at, more);
            return String.join("\n", out);
        };
    }

    static String indentOf(String line) {
        int k = 0;
        while (k < line.length() && (line.charAt(k) == ' ' || line.charAt(k) == '\t')) {
            k++;
        }
        return line.substring(0, k);
    }
}
