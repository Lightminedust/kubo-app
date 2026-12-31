package com.kubo.connection.ssh;

import com.kubo.vault.LocalSeal;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The keys servers are known by on this computer: those Kubo was told to trust, and those of {@code ~/.ssh/known_hosts}, read by the
 * rules ssh has for them. A server is known when any of these files knows its key.
 */
public final class KnownHosts {

    /** What a line says of its key. */
    enum Mark {
        /** It is the server's. */
        PLAIN,
        /** It signs the certificates of these servers. */
        AUTHORITY,
        /** It was given up: nobody who shows it is believed. */
        REVOKED
    }

    /**
     * A line of one of the files.
     *
     * @param names the servers it is for, as they are written: names, patterns, or one name nobody can read
     * @param key   the key itself, in base64
     * @param note  what follows the key
     */
    record Line(Path file, int number, boolean own, Mark mark, String names, String type, String key, String note) {

        boolean isFor(String name) {
            return KnownHosts.isFor(names, name);
        }

        Kept kept(String name) {
            return new Kept(new SshConnection.HostKey(name, type, fingerprint(key), key), file, number, own, since());
        }

        private LocalDate since() {
            if (!own || !note.startsWith(SINCE)) {
                return null;
            }
            try {
                return LocalDate.parse(note.substring(SINCE.length()).strip());
            } catch (DateTimeParseException other) {
                return null;
            }
        }
    }

    /**
     * A key a server is known by, and where that is written.
     *
     * @param own   true when Kubo was told to trust it, false when it is one of ssh's own files
     * @param since the day it was trusted, or null when nothing says so
     */
    public record Kept(SshConnection.HostKey key, Path file, int line, boolean own, LocalDate since) {

        /** The file as it is written in a home, and the line. */
        public String place() {
            Path home = Path.of(System.getProperty("user.home"));
            return (file.startsWith(home) ? "~/" + home.relativize(file).toString().replace('\\', '/') : file.toString()) + ":" + line;
        }
    }

    /** What compares a key with what somebody else says of it. */
    public enum Compared { NOTHING, SAME, OTHER }

    private static final String SINCE = "kubo ";
    private static final String HASHED = "|1|";
    private static final Pattern LINE = Pattern.compile("(?:@(\\S+)[ \\t]+)?(\\S+)[ \\t]+([a-z][a-z0-9@.-]*-[a-z0-9@.-]+)[ \\t]+([A-Za-z0-9+/]+={0,2})(?:[ \\t]+(.*))?");
    private static final Pattern PRINT = Pattern.compile("SHA256:([A-Za-z0-9+/]{43})=?");
    private static final Pattern OLD_PRINT = Pattern.compile("(?i)(?:MD5:)?([0-9a-f]{2}(?::[0-9a-f]{2}){15})");
    private static final Pattern WHOLE_KEY = Pattern.compile("(?:^|\\s)AAAA[A-Za-z0-9+/]{20,}={0,2}");
    /** Beyond it, it is no list of servers. */
    private static final long MOST = 32L << 20;
    /** One byte, one sign: what cannot be read here is written back as it was. */
    private static final Charset AS_IT_IS = StandardCharsets.ISO_8859_1;
    /** One change at a time, so two servers trusted at once both stay. */
    private static final Object CHANGES = new Object();

    private final Path own;
    private final Path theirs;
    private final List<Path> others;
    private final Clock clock;

    /**
     * @param own    the file of Kubo, the only one it always writes
     * @param theirs the one ssh writes for this account, or null to do without
     * @param others the ones that are only read
     */
    KnownHosts(Path own, Path theirs, List<Path> others, Clock clock) {
        this.own = own;
        this.theirs = theirs;
        this.others = List.copyOf(others);
        this.clock = clock;
    }

    /** Those of this computer: Kubo's, the account's, and those of the whole computer. */
    public static KnownHosts standard() {
        Path ssh = Path.of(System.getProperty("user.home"), ".ssh");
        List<Path> others = new ArrayList<>(List.of(ssh.resolve("known_hosts2")));
        String data = System.getenv("ProgramData");
        if (System.getProperty("os.name", "").startsWith("Windows")) {
            if (data != null && !data.isBlank()) {
                others.add(Path.of(data, "ssh", "ssh_known_hosts"));
            }
        } else {
            others.add(Path.of("/etc/ssh/ssh_known_hosts"));
            others.add(Path.of("/etc/ssh/ssh_known_hosts2"));
        }
        return new KnownHosts(SshConnection.KNOWN_HOSTS, ssh.resolve("known_hosts"), others, Clock.systemDefaultZone());
    }

    /** One file and no other, e.g. for tests. */
    static KnownHosts only(Path own) {
        return new KnownHosts(own, null, List.of(), Clock.systemDefaultZone());
    }

    Path own() {
        return own;
    }

    // Reading

    /**
     * Every line, Kubo's first.
     *
     * @throws IOException when Kubo's own cannot be read; the others are done without, as ssh does
     */
    List<Line> read() throws IOException {
        byte[] bytes = LocalSeal.forFile(own).read(own);
        List<Line> all = new ArrayList<>(lines(bytes == null ? "" : new String(bytes, AS_IT_IS), own, true));
        List<Path> files = new ArrayList<>(others);
        if (theirs != null) {
            files.add(0, theirs);
        }
        for (Path file : files) {
            try {
                if (Files.isRegularFile(file) && Files.size(file) <= MOST) {
                    all.addAll(lines(Files.readString(file, AS_IT_IS), file, false));
                }
            } catch (IOException | SecurityException unreadable) {
                // It knows nobody, then: the server is asked about.
            }
        }
        return all;
    }

    static List<Line> lines(String text, Path file, boolean own) {
        List<Line> all = new ArrayList<>();
        int number = 0;
        for (String each : text.split("\\r?\\n", -1)) {
            number++;
            Matcher read = LINE.matcher(each.strip());
            if (each.stripLeading().startsWith("#") || !read.matches()) {
                continue;
            }
            Mark mark = read.group(1) == null ? Mark.PLAIN : switch (read.group(1)) {
                case "cert-authority" -> Mark.AUTHORITY;
                case "revoked" -> Mark.REVOKED;
                default -> null;
            };
            if (mark != null && isKey(read.group(4))) {
                all.add(new Line(file, number, own, mark, read.group(2), read.group(3), read.group(4),
                        read.group(5) == null ? "" : read.group(5).strip()));
            }
        }
        return all;
    }

    private static boolean isKey(String base64) {
        try {
            return Base64.getDecoder().decode(base64).length > 8;
        } catch (IllegalArgumentException broken) {
            return false;
        }
    }

    /** What these files call a server: its address, with its port when it is not the usual one. */
    static String name(String host, int port) {
        String its = host.toLowerCase(Locale.ROOT);
        return port == 22 || port <= 0 ? its : "[" + its + "]:" + port;
    }

    /** Whether a list of names is for this one: any of them, and none of those with a "!". */
    static boolean isFor(String names, String name) {
        if (names.startsWith("|")) {
            return isHashOf(names, name);
        }
        boolean found = false;
        for (String one : names.split(",")) {
            boolean not = one.startsWith("!");
            if (matches((not ? one.substring(1) : one).toLowerCase(Locale.ROOT), 0, name, 0)) {
                if (not) {
                    return false;
                }
                found = true;
            }
        }
        return found;
    }

    private static boolean matches(String pattern, int at, String name, int from) {
        int p = at;
        int n = from;
        int star = -1;
        int back = 0;
        while (n < name.length()) {
            if (p < pattern.length() && pattern.charAt(p) == '*') {
                star = p++;
                back = n;
            } else if (p < pattern.length() && (pattern.charAt(p) == '?' || pattern.charAt(p) == name.charAt(n))) {
                p++;
                n++;
            } else if (star >= 0) {
                p = star + 1;
                n = ++back;
            } else {
                return false;
            }
        }
        while (p < pattern.length() && pattern.charAt(p) == '*') {
            p++;
        }
        return p == pattern.length();
    }

    private static boolean isHashOf(String hashed, String name) {
        String[] parts = hashed.startsWith(HASHED) ? hashed.substring(HASHED.length()).split("\\|") : new String[0];
        if (parts.length != 2) {
            return false;
        }
        try {
            return MessageDigest.isEqual(Base64.getDecoder().decode(parts[1]), hash(Base64.getDecoder().decode(parts[0]), name));
        } catch (IllegalArgumentException broken) {
            return false;
        }
    }

    private static byte[] hash(byte[] salt, String name) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(salt, "HmacSHA1"));
            return mac.doFinal(name.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA1 is required by every Java runtime", e);
        }
    }

    private static String hashed(String name) {
        byte[] salt = new byte[20];
        new SecureRandom().nextBytes(salt);
        Base64.Encoder base64 = Base64.getEncoder();
        return HASHED + base64.encodeToString(salt) + "|" + base64.encodeToString(hash(salt, name));
    }

    static String fingerprint(String key) {
        try {
            byte[] print = MessageDigest.getInstance("SHA-256").digest(Base64.getDecoder().decode(key));
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(print);
        } catch (NoSuchAlgorithmException | IllegalArgumentException unreadable) {
            return "";
        }
    }

    // What is asked of them

    /** The keys a server is known by, Kubo's first. Reads the disk. */
    public List<Kept> of(String host, int port) throws IOException {
        String name = name(host, port);
        return read().stream().filter(one -> one.mark() == Mark.PLAIN && one.isFor(name)).map(one -> one.kept(name)).toList();
    }

    /** Other servers known by the same key, one for each name that can be read: the same machine under another name. */
    public List<Kept> others(SshConnection.HostKey key) {
        try {
            return others(read(), key);
        } catch (IOException unreadable) {
            return List.of();
        }
    }

    static List<Kept> others(List<Line> lines, SshConnection.HostKey key) {
        List<Kept> all = new ArrayList<>();
        for (Line one : lines) {
            if (one.mark() != Mark.PLAIN || !one.key().equals(key.key()) || one.isFor(key.host())) {
                continue;
            }
            for (String name : one.names().startsWith("|") ? new String[] {""} : one.names().split(",")) {
                if (all.stream().noneMatch(its -> its.key().host().equals(name))) {
                    all.add(one.kept(name));
                }
            }
        }
        return all;
    }

    /**
     * Compares the key a server shows with what its console, or somebody who knows it, says: a fingerprint, the line
     * {@code ssh-keygen -l} prints, or the whole key.
     */
    public static Compared compare(SshConnection.HostKey shown, String said) {
        String words = said == null ? "" : said.strip();
        Matcher whole = WHOLE_KEY.matcher(words);
        if (whole.find()) {
            return whole.group().strip().equals(shown.key()) ? Compared.SAME : Compared.OTHER;
        }
        Matcher print = PRINT.matcher(words.matches("[A-Za-z0-9+/]{43}=?") ? "SHA256:" + words : words);
        if (print.find()) {
            return shown.fingerprint().equals("SHA256:" + print.group(1)) ? Compared.SAME : Compared.OTHER;
        }
        Matcher old = OLD_PRINT.matcher(words);
        if (old.find() && !shown.key().isEmpty()) {
            return old.group(1).equalsIgnoreCase(oldPrint(shown.key())) ? Compared.SAME : Compared.OTHER;
        }
        return Compared.NOTHING;
    }

    private static String oldPrint(String key) {
        try {
            StringBuilder all = new StringBuilder();
            for (byte one : MessageDigest.getInstance("MD5").digest(Base64.getDecoder().decode(key))) {
                all.append(all.isEmpty() ? "" : ":").append(String.format("%02x", one));
            }
            return all.toString();
        } catch (NoSuchAlgorithmException | IllegalArgumentException unreadable) {
            return "";
        }
    }

    // Writing

    /** Keeps the key a server showed, in place of the ones Kubo knew it by. */
    void trust(SshConnection.HostKey key) throws IOException {
        LocalSeal seal = LocalSeal.forFile(own);
        synchronized (CHANGES) {
            // What is there now, not what was read before the question: another server may have been trusted since.
            byte[] bytes = seal.read(own);
            String text = bytes == null ? "" : new String(bytes, AS_IT_IS);
            seal.write(own, with(text, key, SINCE + LocalDate.now(clock)).getBytes(AS_IT_IS));
        }
    }

    /** True when ssh's own file of this account knows the server by a key that can be replaced there. */
    static boolean replaces(List<Line> lines, Path theirs, String name) {
        return theirs != null && lines.stream().anyMatch(one -> one.file().equals(theirs) && one.mark() == Mark.PLAIN && named(one.names(), name));
    }

    boolean replaces(List<Line> lines, String name) {
        return replaces(lines, theirs, name);
    }

    /**
     * Puts the key a server showed in ssh's own file, in place of the ones it was known by there. As {@code ssh-keygen -R} does, the file
     * as it was is kept beside it, as {@code known_hosts.old}.
     */
    void trustInSsh(SshConnection.HostKey key) throws IOException {
        synchronized (CHANGES) {
            if (theirs == null || !Files.isRegularFile(theirs)) {
                return;
            }
            String text = Files.readString(theirs, AS_IT_IS);
            String after = with(text, key, "");
            Files.copy(theirs, theirs.resolveSibling(theirs.getFileName() + ".old"), StandardCopyOption.REPLACE_EXISTING);
            // Written over, not moved in place: it keeps its owner, its rights, and the link it may be.
            Files.write(theirs, after.getBytes(AS_IT_IS));
        }
    }

    /** The text where a server is known by this key and no other. The rest stays as it is, to the letter. */
    static String with(String text, SshConnection.HostKey key, String note) {
        String end = text.contains("\r\n") ? "\r\n" : "\n";
        List<String> all = new ArrayList<>();
        int place = -1;
        boolean secret = false;
        String said = note;
        for (String line : text.isEmpty() ? new String[0] : text.split("(?<=\\n)")) {
            List<Line> read = lines(line, Path.of(""), false);
            Line one = read.isEmpty() ? null : read.get(0);
            if (one == null || one.mark() != Mark.PLAIN || !named(one.names(), key.host())) {
                all.add(line);
                continue;
            }
            if (place < 0) {
                place = all.size();
                secret = one.names().startsWith("|");
                said = note.isEmpty() ? one.note() : note;
            }
            // The other names of the line were not shown a new key: they stay known by the old one.
            String rest = String.join(",", Arrays.stream(one.names().split(",")).filter(name -> !name.equalsIgnoreCase(key.host())).toList());
            if (!one.names().startsWith("|") && !rest.isEmpty()) {
                all.add(line.replaceFirst(Pattern.quote(one.names()), Matcher.quoteReplacement(rest)));
            }
        }
        String its = (secret ? hashed(key.host()) : key.host()) + " " + key.algorithm() + " " + key.key() + (said.isEmpty() ? "" : " " + said) + end;
        if (place < 0) {
            if (!all.isEmpty() && !all.get(all.size() - 1).endsWith("\n")) {
                all.set(all.size() - 1, all.get(all.size() - 1) + end);
            }
            place = all.size();
        }
        all.add(place, its);
        return String.join("", all);
    }

    /** True when a line names the server itself, and not a pattern it falls under. */
    private static boolean named(String names, String name) {
        return isFor(names, name) && (names.startsWith("|") || Arrays.stream(names.split(",")).anyMatch(name::equalsIgnoreCase));
    }
}
