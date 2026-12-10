package com.kubo.links;

import com.kubo.command.CommandEntry;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.files.ShellQuote;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Makes, reads, changes and removes links between servers. The server a link goes out of is this one, reached
 * through {@code here}; the server it goes to is changed through an administrator's connection to it, given to each
 * call that needs one. Methods block: call them off the UI thread.
 */
public final class LinkService {

    /** Every action, as sent. */
    public static final String SCRIPT = load();

    private static final Duration READ = Duration.ofSeconds(30);
    private static final Duration ACT = Duration.ofSeconds(60);
    /** Installing acl or sudo may take a while on a slow mirror. */
    private static final Duration GRANT = Duration.ofMinutes(4);

    /**
     * A link about to be made.
     *
     * @param name    what to call it here, also its ssh name
     * @param host    the other server, as this server reaches it
     * @param account the account to make there
     * @param from    this server's name, written in the account's description over there
     * @param named   true to add the links to this account's ~/.ssh/config, so {@code ssh name} works here
     */
    public record Plan(String name, String host, int port, String account, Access access, List<String> paths,
                       String from, boolean named) {

        public Plan {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(host, "host");
            Objects.requireNonNull(account, "account");
            Objects.requireNonNull(access, "access");
            paths = access == Access.WRITE ? List.copyOf(paths) : List.of();
            from = from == null ? "" : from;
        }
    }

    /** What the other server says before anything is made there. */
    public record Look(String hostname, String seen, boolean root, List<String> hostKeys, String account,
                       boolean acl, boolean sudo) {

        /** True when the account name is free, or already one Kubo made. */
        public boolean accountUsable() {
            return account.equals("free") || account.equals("kubo");
        }
    }

    /** One record of what an action printed: its kind, then its fields. */
    public record Said(String kind, List<String> fields) {

        public String field(int index) {
            return index < fields.size() ? fields.get(index) : "";
        }
    }

    private final RemoteRunner here;
    private final SshConnection connection;

    public LinkService(RemoteRunner here, SshConnection connection) {
        this.here = Objects.requireNonNull(here, "here");
        this.connection = connection;
    }

    public boolean elevated() {
        return here.elevated();
    }

    // This server

    /** The links going out of this server and the accounts coming in; every account's as root. */
    public Links read() {
        CommandEntry entry = send(here, "read", Map.of(), here.elevated(), READ);
        if (!entry.ran()) {
            throw new IllegalStateException(problem(entry, "the server did not answer"));
        }
        return Links.parse(entry.output());
    }

    /**
     * The private key of a link, to sign in to the other server with. Read straight off the connection and never
     * written to the journal or the session's log. As root when the link is another account's.
     */
    public char[] key(Link link, boolean asRoot) {
        String script = "K_DIR=" + ShellQuote.quote(link.dir()) + "\n" + SCRIPT + "\nkubo_key\n";
        String command = "sh -s";
        CommandEntry entry;
        if (asRoot) {
            com.kubo.privilege.Privilege.Command wrapped = here.rootCommand(command, true);
            entry = connection.exec(wrapped.command(), join(wrapped.input(),
                    script.getBytes(StandardCharsets.UTF_8)), READ);
        } else {
            entry = connection.exec(command, script.getBytes(StandardCharsets.UTF_8), READ);
        }
        here.note(new CommandEntry(entry.executedAt(), "cat " + link.dir() + "/key", asRoot, entry.exitCode(),
                entry.success() ? "(the key, not kept)" : "", entry.error(), entry.duration()));
        if (!entry.success() || !entry.output().contains("PRIVATE KEY")) {
            throw new IllegalStateException(problem(entry, "the link's key could not be read"));
        }
        return entry.output().toCharArray();
    }

    /** Makes the link's folder and key here; returns the folder, then the public key line. */
    public String[] prepare(Plan plan) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("K_NAME", plan.name());
        values.put("K_COMMENT", "kubo-link " + plan.from() + "->" + plan.name());
        CommandEntry entry = send(here, "prepare " + plan.name(), values, false, ACT);
        List<Said> said = said(entry);
        String dir = first(said, "DIR");
        String pub = first(said, "PUB");
        if (!entry.success() || dir.isEmpty() || pub.isEmpty()) {
            throw new IllegalStateException(problem(entry, "the key could not be made here"));
        }
        return new String[]{dir, pub};
    }

    /** Writes the link's description and the other server's host keys here, then tries it once from here. */
    public List<Said> finish(Plan plan, List<String> hostKeys, String seen) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("K_NAME", plan.name());
        values.put("K_HOST", plan.host());
        values.put("K_PORT", String.valueOf(plan.port()));
        values.put("K_ACCOUNT", plan.account());
        values.put("K_ACCESS", plan.access().word());
        values.put("K_PATHS", String.join("\n", plan.paths()));
        values.put("K_MADE", now());
        values.put("K_ADDRESS", seen);
        values.put("K_NAMED", plan.named() ? "yes" : "no");
        values.put("K_HOSTKEYS", String.join("\n", knownHosts(plan.host(), plan.port(), hostKeys)));
        CommandEntry entry = send(here, "finish " + plan.name(), values, false, ACT);
        if (!entry.success()) {
            throw new IllegalStateException(problem(entry, "the link could not be written here"));
        }
        return said(entry);
    }

    /** Whether this server reaches the other one through the link, the way its own scripts would. */
    public List<Said> tryAll() {
        return said(send(here, "try", Map.of(), false, Duration.ofSeconds(90)));
    }

    /** Writes new rights into the link's description here. */
    public CommandEntry describe(Link link, Access access, List<String> paths) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("K_NAME", link.name());
        values.put("K_ACCESS", access.word());
        values.put("K_PATHS", String.join("\n", access == Access.WRITE ? paths : List.of()));
        return send(here, "describe " + link.name(), values, false, ACT);
    }

    /** Takes the link's folder and ssh name away from here. */
    public CommandEntry forget(String name) {
        return send(here, "forget " + name, Map.of("K_NAME", name), false, ACT);
    }

    // The other server, through an administrator's connection to it

    /** What the other server says of itself, before anything is made: run as root there. */
    public static Look look(RemoteRunner admin, String account) {
        CommandEntry entry = send(admin, "look", Map.of("K_ACCOUNT", account), admin.elevated(), READ);
        if (!entry.ran()) {
            throw new IllegalStateException(problem(entry, "the server did not answer"));
        }
        List<Said> said = said(entry);
        List<String> keys = said.stream().filter(one -> one.kind().equals("HOSTKEY")).map(one -> one.field(0))
                .filter(line -> !line.isBlank()).toList();
        return new Look(first(said, "HOST"), first(said, "SEEN"), first(said, "ROOT").equals("0"), keys,
                first(said, "ACCOUNT"), said.stream().anyMatch(one -> one.kind().equals("HAS")
                && one.field(0).equals("setfacl")), said.stream().anyMatch(one -> one.kind().equals("HAS")
                && one.field(0).equals("sudo")));
    }

    /** Makes the account over there, gives it the key and its rights. */
    public static List<Said> grant(RemoteRunner admin, Plan plan, String publicKey, String seen) {
        Map<String, String> values = rights(plan.account(), plan.access(), plan.paths(), plan.from(), seen,
                fingerprint(publicKey));
        values.put("K_KEYLINE", keyLine(publicKey, seen));
        CommandEntry entry = send(admin, "grant " + plan.account() + " " + plan.access().word(), values, true, GRANT);
        if (!entry.success()) {
            throw new IllegalStateException(problem(entry, "the account could not be made over there"));
        }
        return said(entry);
    }

    /** Gives the account over there new rights; the old ones are taken back first. */
    public static List<Said> change(RemoteRunner admin, Link link, Access access, List<String> paths, String from,
                                    String fingerprint) {
        Map<String, String> values = rights(link.account(), access, access == Access.WRITE ? paths : List.of(),
                from, link.seen(), fingerprint);
        CommandEntry entry = send(admin, "rights " + link.account() + " " + access.word(), values, true, GRANT);
        if (!entry.success()) {
            throw new IllegalStateException(problem(entry, "the rights could not be changed over there"));
        }
        return said(entry);
    }

    /** Gives an account coming into this server new rights, here, as root here. */
    public static List<Said> change(RemoteRunner admin, Peer peer, Access access, List<String> paths) {
        Map<String, String> values = rights(peer.account(), access, access == Access.WRITE ? paths : List.of(),
                peer.from(), peer.address(), peer.fingerprint());
        CommandEntry entry = send(admin, "rights " + peer.account() + " " + access.word(), values, true, GRANT);
        if (!entry.success()) {
            throw new IllegalStateException(problem(entry, "the rights could not be changed"));
        }
        return said(entry);
    }

    /** Removes the account over there and every right it had. */
    public static List<Said> revoke(RemoteRunner admin, String account) {
        CommandEntry entry = send(admin, "revoke " + account, Map.of("K_ACCOUNT", account), true, ACT);
        if (!entry.success()) {
            throw new IllegalStateException(problem(entry, "the account could not be removed over there"));
        }
        return said(entry);
    }

    /** A name an account may have: lower case letters, digits and dashes, at most 32 long. */
    public static String accountFor(String from) {
        String cleaned = from.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]+", "-")
                .replaceAll("^-+|-+$", "");
        String name = "kubo-" + (cleaned.isEmpty() ? "link" : cleaned);
        return name.length() > 32 ? name.substring(0, 32).replaceAll("-+$", "") : name;
    }

    /** A name a link may have here: also its ssh name, so letters, digits, dots, dashes and underscores. */
    public static String nameFor(String host) {
        String cleaned = host.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9._-]+", "-")
                .replaceAll("^[-.]+|[-.]+$", "");
        return cleaned.isEmpty() ? "server" : cleaned.length() > 40 ? cleaned.substring(0, 40) : cleaned;
    }

    public static boolean validName(String name) {
        return name != null && name.matches("[a-z0-9][a-z0-9._-]{0,39}") && !name.equals("config");
    }

    public static boolean validAccount(String account) {
        return account != null && account.matches("[a-z_][a-z0-9_-]{0,31}");
    }

    /** The line put in the account's authorized_keys: the key, limited to this server's address. */
    static String keyLine(String publicKey, String seen) {
        String options = "no-agent-forwarding,no-X11-forwarding,no-user-rc";
        if (seen != null && seen.matches("[0-9a-fA-F.:]+")) {
            options = "from=\"" + seen + "\"," + options;
        }
        return options + " " + publicKey.strip();
    }

    /** known_hosts lines for the other server, as this server names it. */
    static List<String> knownHosts(String host, int port, List<String> hostKeys) {
        String name = port == 22 ? host : "[" + host + "]:" + port;
        return hostKeys.stream().map(String::strip).filter(line -> line.split(" ").length >= 2)
                .map(line -> name + " " + line.split(" ")[0] + " " + line.split(" ")[1]).toList();
    }

    static String fingerprint(String publicKey) {
        String[] parts = publicKey.strip().split("\\s+");
        return parts.length >= 2 ? com.kubo.model.users.AuthorizedKey.fingerprint(parts[1]) : "";
    }

    private static Map<String, String> rights(String account, Access access, List<String> paths, String from,
                                              String seen, String fingerprint) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("K_ACCOUNT", account);
        values.put("K_ACCESS", access.word());
        values.put("K_PATHS", String.join("\n", paths));
        values.put("K_FROM", from);
        values.put("K_ADDRESS", seen == null ? "" : seen);
        values.put("K_FINGERPRINT", fingerprint == null ? "" : fingerprint);
        values.put("K_MADE", now());
        return values;
    }

    /**
     * Sends the script with its values on standard input; the journal gets a short line naming the action.
     */
    private static CommandEntry send(RemoteRunner runner, String action, Map<String, String> values, boolean asRoot,
                                     Duration timeout) {
        StringBuilder script = new StringBuilder();
        for (Map.Entry<String, String> value : values.entrySet()) {
            script.append(value.getKey()).append('=').append(ShellQuote.quote(value.getValue())).append('\n');
        }
        script.append(SCRIPT).append("\nkubo_").append(action.split(" ")[0].replace("try", "try_all")).append('\n');
        return runner.reading("sh -s  # kubo links: " + action, script.toString(), asRoot, timeout);
    }

    static List<Said> said(CommandEntry entry) {
        List<Said> said = new ArrayList<>();
        for (String line : entry.output().split("\n")) {
            String[] parts = line.replace("\r", "").split("\t", -1);
            if (parts[0].isBlank()) {
                continue;
            }
            said.add(new Said(parts[0], List.of(parts).subList(1, parts.length)));
        }
        return said;
    }

    private static String first(List<Said> said, String kind) {
        return said.stream().filter(one -> one.kind().equals(kind)).map(one -> one.field(0)).findFirst().orElse("");
    }

    private static String problem(CommandEntry entry, String fallback) {
        String error = entry.error() == null ? "" : entry.error().strip();
        return error.isEmpty() ? fallback : error.lines().reduce((a, b) -> b).orElse(fallback);
    }

    private static String now() {
        return Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static byte[] join(byte[] first, byte[] second) {
        if (first == null) {
            return second;
        }
        byte[] both = new byte[first.length + second.length];
        System.arraycopy(first, 0, both, 0, first.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    private static String load() {
        try (InputStream in = LinkService.class.getResourceAsStream("links.sh")) {
            if (in == null) {
                throw new IllegalStateException("links.sh is missing from Kubo");
            }
            // A script written on Windows must still run in bash: no carriage return reaches the server.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
