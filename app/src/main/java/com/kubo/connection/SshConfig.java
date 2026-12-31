package com.kubo.connection;

import com.kubo.connection.SshConfigFile.Also;
import com.kubo.connection.SshConfigFile.For;
import com.kubo.connection.SshConfigFile.Said;
import com.kubo.connection.SshConfigFile.Step;
import com.kubo.connection.SshConfigFile.When;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.keys.KeyReader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The servers a person already has in {@code ~/.ssh/config}, read the way ssh reads them: for each name, the
 * first value found wins, going down the file, so {@code Host *} at the bottom fills in what nothing above said.
 *
 * <p>Read only: Kubo never writes this file. Its hosts appear beside the saved sessions, and become saved
 * sessions of their own the first time one is used, or all at once when they are imported.
 */
public final class SshConfig {

    public static final Path FILE = Path.of(System.getProperty("user.home"), ".ssh", "config");

    /** The keys ssh tries by itself, in its order. */
    private static final List<String> USUAL = List.of("id_rsa", "id_ecdsa", "id_ed25519");
    /** Where code is kept: ssh goes there for git, and nobody opens a session. */
    private static final Set<String> FORGES = Set.of("github.com", "ssh.github.com", "gist.github.com", "gitlab.com", "altssh.gitlab.com",
            "bitbucket.org", "altssh.bitbucket.org", "codeberg.org", "git.sr.ht", "ssh.dev.azure.com", "vs-ssh.visualstudio.com",
            "aur.archlinux.org");

    /**
     * One host of the file, resolved.
     *
     * @param alias        the name it is called by in the file: what {@code ssh alias} takes
     * @param identityFile the key file it names, with ~ resolved, or empty; the first that is there when it names several
     * @param jump         the servers it is reached through, the nearest first, as user@host:port,user@host, or empty
     * @param note         what Kubo cannot do the way the file asks, said in a few words, or empty
     * @param agent        true when it names the agent that signs in there
     * @param jumpKey      the key file that signs in to the last server in between, when the file says it on the same line; or empty
     * @param skipped      the test of a Match that Kubo does not run and that could change this host, as it is written; or empty
     */
    public record Host(String alias, String hostName, String user, int port, String identityFile, String jump,
                       String note, boolean agent, String jumpKey, String skipped) {

        public Host(String alias, String hostName, String user, int port, String identityFile, String jump, String note) {
            this(alias, hostName, user, port, identityFile, jump, note, false, "", "");
        }

        public SshTarget target() {
            return new SshTarget(user, hostName, port);
        }

        /** True for a place that keeps code: a key is used there, no session is opened. */
        public boolean forge() {
            return user.equals("git") || FORGES.contains(hostName.toLowerCase(Locale.ROOT));
        }

        /** True when the private key it names is there. */
        public boolean opensWithFile() {
            return !identityFile.isEmpty() && !identityFile.endsWith(".pub") && isFile(identityFile);
        }

        /**
         * The key an agent signs in with, as a session keeps it, empty for any of them, or null when no agent does: the file
         * names the agent, or the public half of a key and not its private one.
         */
        public String byAgent() {
            String half = identityFile.isEmpty() || identityFile.endsWith(".pub") ? identityFile : identityFile + ".pub";
            if (!half.isEmpty() && isFile(half)) {
                try {
                    KeyReader.Read read = KeyReader.fromPublicLine(Files.readString(Path.of(half)).strip(), "", "");
                    return (read.fingerprint() + " " + Path.of(half).getFileName().toString().replaceFirst("\\.pub$", "")).strip();
                } catch (IOException | RuntimeException odd) {
                    return agent ? "" : null;
                }
            }
            return agent ? "" : null;
        }

        /** This host, once its address and its jump read as Kubo reads one; throws when they do not. */
        Host validated() {
            target();
            for (String hop : jump.isEmpty() ? new String[0] : jump.split(",")) {
                SshTarget.parse(hop);
            }
            return this;
        }
    }

    /**
     * What a file says.
     *
     * @param left    the names whose address Kubo cannot read
     * @param usual   the keys ssh tries by itself for a host that names none: those that are there
     * @param problem why nothing could be read, or empty
     */
    public record Reading(Path file, List<Host> hosts, List<String> left, List<Path> usual, Problem problem) {
    }

    public enum Problem { NONE, ABSENT, UNREADABLE, OTHER }

    /** One server of the file, and the other names it has there. */
    public record Server(Host host, List<String> also) {
    }

    private SshConfig() {
    }

    /** The hosts of the user's own file; none when there is no file or it cannot be read. */
    public static List<Host> standard() {
        return read(FILE);
    }

    public static List<Host> read(Path file) {
        return look(file).hosts();
    }

    /** What a file says, or why it says nothing. */
    public static Reading look(Path file) {
        if (!Files.isRegularFile(file)) {
            return new Reading(file, List.of(), List.of(), List.of(), Problem.ABSENT);
        }
        try {
            if (Files.size(file) > SshConfigFile.LARGEST) {
                return new Reading(file, List.of(), List.of(), List.of(), Problem.OTHER);
            }
            Path home = home(file);
            return resolve(file, SshConfigFile.read(file, home), user(home), home);
        } catch (IOException | RuntimeException e) {
            return new Reading(file, List.of(), List.of(), List.of(), Problem.UNREADABLE);
        }
    }

    /** What ~ is in this file: the folder it lies in the .ssh of, so the one of a Linux beside Windows keeps its own keys. */
    private static Path home(Path file) {
        Path folder = file.toAbsolutePath().normalize().getParent();
        return folder != null && folder.getFileName() != null && folder.getFileName().toString().equals(".ssh") && folder.getParent() != null
                ? folder.getParent() : Path.of(System.getProperty("user.home"));
    }

    /** Who ssh signs in as when the file does not say it. */
    private static String user(Path home) {
        Path mine = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        return home.equals(mine) || home.getFileName() == null ? System.getProperty("user.name", "root") : home.getFileName().toString();
    }

    /** The servers of these hosts, once each: a file often gives one several names. */
    public static List<Server> servers(List<Host> hosts) {
        Map<String, Host> first = new LinkedHashMap<>();
        Map<String, List<String>> also = new HashMap<>();
        for (Host one : hosts) {
            String place = one.target() + " " + one.jump();
            if (first.putIfAbsent(place, one) != null) {
                also.computeIfAbsent(place, its -> new ArrayList<>()).add(one.alias());
            }
        }
        return first.entrySet().stream().map(one -> new Server(one.getValue(), List.copyOf(also.getOrDefault(one.getKey(), List.of())))).toList();
    }

    /** The key agents the file names, wherever it does: a pipe or a socket each. */
    public static List<String> agents(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > SshConfigFile.LARGEST) {
                return List.of();
            }
            Path home = home(file);
            Set<String> all = new LinkedHashSet<>();
            agents(SshConfigFile.read(file, home), home.toString(), all);
            return List.copyOf(all);
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    private static void agents(List<Step> steps, String home, Set<String> all) {
        boolean known = true;
        for (Step step : steps) {
            switch (step) {
                case For its -> known = true;
                // Under a Match only when it is for everyone: what the others ask is not known here.
                case When its -> known = its.tests().equals(List.of("all"));
                case Also its -> its.files().forEach(one -> agents(one, home, all));
                case Said its -> {
                    String agent = known && its.key().equals("identityagent") ? agent(its.first(), home) : "";
                    if (!agent.isEmpty()) {
                        all.add(agent);
                    }
                }
            }
        }
    }

    /** Where an agent is, or empty for none and for the one the session was given anyway. */
    private static String agent(String value, String home) {
        String its = value.replace("%d", home);
        if (its.startsWith("$")) {
            String given = System.getenv(its.substring(1).replaceAll("[{}]", ""));
            its = given == null ? "" : given;
        }
        return its.equalsIgnoreCase("none") || its.equals("SSH_AUTH_SOCK") ? "" : its.startsWith("~/") ? home + its.substring(1) : its;
    }

    // What applies to one name

    /** One name taken down the file, as ssh does when it is asked for it. */
    private static final class Walk {

        private final String name;
        private final String localUser;
        private final Map<String, String> values = new HashMap<>();
        private final Set<String> keys = new LinkedHashSet<>();
        /** The name is written in a Host line that counts. */
        private boolean named;
        private boolean asksAgain;
        private boolean again;
        private String skipped = "";

        Walk(List<Step> steps, String name, String localUser) {
            this.name = name;
            this.localUser = localUser;
            run(steps, true, false);
            if (asksAgain) {
                // A "Match final" is for once the rest is known: ssh reads the file a second time for it.
                again = true;
                run(steps, true, false);
            }
        }

        private void run(List<Step> steps, boolean from, boolean never) {
            boolean active = from;
            String unknown = "";
            for (Step step : steps) {
                switch (step) {
                    case For its -> {
                        active = !never && matches(its.patterns(), name);
                        named |= active && its.patterns().contains(name);
                        unknown = "";
                    }
                    case When its -> {
                        String test = never ? null : test(its.tests());
                        active = test != null && test.isEmpty();
                        unknown = test == null ? "" : test;
                    }
                    case Also its -> {
                        for (List<Step> one : its.files()) {
                            run(one, active, never || !active);
                        }
                    }
                    case Said its -> {
                        if (active) {
                            take(its);
                        } else if (!unknown.isEmpty() && skipped.isEmpty() && changes(its)) {
                            skipped = unknown;
                        }
                    }
                }
            }
        }

        private void take(Said its) {
            if (its.key().equals("identityfile")) {
                keys.add(its.first());
            } else {
                // A command is the whole line, not its first word.
                values.putIfAbsent(its.key(), its.key().equals("proxycommand") ? its.rest() : its.first());
            }
        }

        private boolean changes(Said its) {
            return Set.of("hostname", "user", "port", "identityfile", "proxyjump", "proxycommand").contains(its.key())
                    && !values.containsKey(its.key());
        }

        /** Empty when the server passes, the test Kubo does not run when it could, null when it does not pass. */
        private String test(List<String> tests) {
            String unknown = "";
            for (int i = 0; i < tests.size(); i++) {
                String word = tests.get(i);
                boolean not = word.startsWith("!");
                String what = (not ? word.substring(1) : word).toLowerCase(Locale.ROOT);
                if (what.equals("all")) {
                    continue;
                }
                if (what.equals("final") || what.equals("canonical")) {
                    asksAgain |= what.equals("final");
                    if (again == not) {
                        return null;
                    }
                    continue;
                }
                int equal = what.indexOf('=');
                String value = equal > 0 ? word.substring(word.indexOf('=') + 1) : i + 1 < tests.size() ? tests.get(++i) : "";
                List<String> patterns = List.of(value.split(","));
                Boolean passes = switch (equal > 0 ? what.substring(0, equal) : what) {
                    case "host" -> matches(patterns.stream().map(one -> one.toLowerCase(Locale.ROOT)).toList(), hostName().toLowerCase(Locale.ROOT));
                    case "originalhost" -> matches(patterns, name);
                    case "user" -> matches(patterns, values.getOrDefault("user", localUser));
                    case "localuser" -> matches(patterns, localUser);
                    case "tagged" -> matches(patterns, values.getOrDefault("tag", ""));
                    default -> null;
                };
                if (passes == null) {
                    unknown = (word + (equal > 0 ? "" : " " + value)).strip();
                } else if (passes == not) {
                    return null;
                }
            }
            return unknown;
        }

        String hostName() {
            return values.getOrDefault("hostname", name).replace("%h", name).replace("%%", "%");
        }

        String user() {
            return variables(values.getOrDefault("user", localUser));
        }

        int port() {
            return SshConfig.port(values.get("port"));
        }
    }

    /** Every name the file gives a host of its own, with what applies to it. */
    private static final class Names {

        private final List<Step> steps;
        private final String localUser;
        private final Path home;
        private final Map<String, Walk> walks = new HashMap<>();

        Names(List<Step> steps, String localUser, Path home) {
            this.steps = steps;
            this.localUser = localUser;
            this.home = home;
        }

        Walk of(String name) {
            Walk its = walks.get(name);
            if (its == null) {
                its = new Walk(steps, name, localUser);
                walks.put(name, its);
            }
            return its;
        }

        /** Servers in between as user@host:port each: a name of the file is replaced by what the file says of it. */
        String hops(String all, Set<String> seen) {
            List<String> hops = new ArrayList<>();
            for (String one : all.split(",")) {
                hop(one.strip(), hops, seen);
            }
            return String.join(",", hops);
        }

        private void hop(String hop, List<String> hops, Set<String> seen) {
            String user = null;
            String host = hop.startsWith("ssh://") ? hop.substring(6) : hop;
            int port = 0;
            int at = host.lastIndexOf('@');
            if (at > 0) {
                user = host.substring(0, at);
                host = host.substring(at + 1);
            }
            int colon = host.lastIndexOf(':');
            if (colon > 0 && host.indexOf(':') == colon) {
                port = port(host.substring(colon + 1));
                host = host.substring(0, colon);
            }
            if (host.isEmpty() || !seen.add(host)) {
                // "Host *" often sends the bastion through itself.
                return;
            }
            Walk its = of(host);
            // The first one may itself be behind another; the next ones are reached from the one before them.
            String before = its.values.getOrDefault("proxyjump", "none");
            if (hops.isEmpty() && !before.equalsIgnoreCase("none")) {
                for (String one : before.split(",")) {
                    hop(one.strip(), hops, seen);
                }
            }
            int door = port == 0 ? its.port() : port;
            hops.add((user == null ? its.user() : user) + "@" + its.hostName() + (door == 22 ? "" : ":" + door));
        }

        Host host(String alias) {
            Walk its = of(alias);
            String hostName = its.hostName();
            String user = its.user();
            String identity = "";
            for (String key : its.keys) {
                String path = key.equalsIgnoreCase("none") ? "" : expand(key, home, localUser, its);
                if (!path.isEmpty() && (identity.isEmpty() || !there(identity) && there(path))) {
                    identity = path;
                }
            }
            String note = "";
            String jump = "";
            String jumpKey = "";
            String proxy = its.values.getOrDefault("proxyjump", "");
            String command = its.values.getOrDefault("proxycommand", "none");
            if (!proxy.isEmpty()) {
                jump = proxy.equalsIgnoreCase("none") ? "" : hops(proxy, new LinkedHashSet<>(Set.of(alias)));
            } else if (!command.equalsIgnoreCase("none")) {
                // An ssh that hands over what it receives is a server in between, written the old way.
                SshLine through = SshLine.proxy(command.replace(" ~/", " \"" + home + "/\""));
                if (through == null) {
                    note = "it uses a ProxyCommand, which kubo does not run";
                } else {
                    jump = hops(through.hop(), new LinkedHashSet<>(Set.of(alias)));
                    jumpKey = through.key().isEmpty() ? "" : expand(through.key(), home, localUser, its);
                }
            }
            return new Host(alias, hostName, user, its.port(), identity, jump, note,
                    !agent(its.values.getOrDefault("identityagent", ""), home.toString()).isEmpty(), jumpKey, its.skipped).validated();
        }
    }

    private static Reading resolve(Path file, List<Step> steps, String localUser, Path home) {
        Set<String> aliases = new LinkedHashSet<>();
        aliases(steps, aliases);
        Names names = new Names(steps, localUser, home);
        List<Host> hosts = new ArrayList<>();
        List<String> left = new ArrayList<>();
        for (String alias : aliases) {
            if (names.of(alias).named) {
                try {
                    hosts.add(names.host(alias));
                } catch (IllegalArgumentException unusable) {
                    // A host name or a user ssh would take and Kubo does not read.
                    left.add(alias);
                }
            }
        }
        return new Reading(file, List.copyOf(hosts), List.copyOf(left), USUAL.stream().map(home.resolve(".ssh")::resolve)
                .filter(Files::isRegularFile).toList(), Problem.NONE);
    }

    private static void aliases(List<Step> steps, Set<String> all) {
        for (Step step : steps) {
            if (step instanceof For its) {
                its.patterns().stream().filter(one -> !one.isEmpty() && !one.contains("*") && !one.contains("?") && !one.startsWith("!"))
                        .forEach(all::add);
            } else if (step instanceof Also its) {
                its.files().forEach(one -> aliases(one, all));
            }
        }
    }

    /** True when one of the patterns takes the name and none of the negated ones refuses it. */
    static boolean matches(List<String> patterns, String name) {
        boolean taken = false;
        for (String pattern : patterns) {
            if (pattern.startsWith("!")) {
                if (glob(pattern.substring(1), name)) {
                    return false;
                }
            } else if (glob(pattern, name)) {
                taken = true;
            }
        }
        return taken;
    }

    /** Whether a pattern takes a name: * for any letters, ? for one. */
    static boolean glob(String pattern, String name) {
        int p = 0;
        int n = 0;
        int star = -1;
        int from = 0;
        while (n < name.length()) {
            if (p < pattern.length() && pattern.charAt(p) == '*') {
                star = p++;
                from = n;
            } else if (p < pattern.length() && (pattern.charAt(p) == '?' || pattern.charAt(p) == name.charAt(n))) {
                p++;
                n++;
            } else if (star >= 0) {
                p = star + 1;
                n = ++from;
            } else {
                return false;
            }
        }
        while (p < pattern.length() && pattern.charAt(p) == '*') {
            p++;
        }
        return p == pattern.length();
    }

    private static boolean isFile(String file) {
        try {
            return Files.isRegularFile(Path.of(file));
        } catch (InvalidPathException notOne) {
            return false;
        }
    }

    /** A key that can sign in: its file, or its public half when an agent holds the other one. */
    private static boolean there(String key) {
        return isFile(key) || isFile(key + ".pub");
    }

    private static int port(String value) {
        try {
            int port = Integer.parseInt(value == null ? "22" : value.strip());
            return port >= 1 && port <= 65_535 ? port : 22;
        } catch (NumberFormatException e) {
            return 22;
        }
    }

    private static String expand(String path, Path home, String localUser, Walk its) {
        String text = variables(path).replace("%d", home.toString()).replace("%u", localUser).replace("%r", its.user())
                .replace("%h", its.hostName()).replace("%n", its.name).replace("%p", String.valueOf(its.port())).replace("%%", "%");
        if (text.startsWith("~/") || text.startsWith("~\\") || text.equals("~")) {
            text = home + text.substring(1);
        }
        try {
            Path resolved = Path.of(local(text, home));
            return (resolved.isAbsolute() ? resolved : home.resolve(resolved)).normalize().toString();
        } catch (InvalidPathException odd) {
            return text;
        }
    }

    /** ${NAME} replaced by what this computer's session holds under it. */
    static String variables(String text) {
        int from = text.indexOf("${");
        int to = from < 0 ? -1 : text.indexOf('}', from);
        String its = to < 0 ? null : System.getenv(text.substring(from + 2, to));
        return its == null ? text : text.substring(0, from) + its + variables(text.substring(to + 1));
    }

    /** A path as this Windows opens it: Git writes C:\ as /c/, the Linux beside Windows as /mnt/c/, and has files of its own. */
    static String local(String path, Path home) {
        if (!com.kubo.platform.Host.isWindows() || !path.startsWith("/") || path.startsWith("//")) {
            return path;
        }
        java.util.regex.Matcher drive = java.util.regex.Pattern.compile("^/(?:mnt/|cygdrive/)?([a-zA-Z])(/.*)?$").matcher(path);
        if (drive.matches()) {
            return drive.group(1).toUpperCase(Locale.ROOT) + ":" + (drive.group(2) == null ? "/" : drive.group(2));
        }
        // \\wsl$\Debian\ is the root of that Linux.
        Path root = home.getRoot();
        return root != null && root.toString().toLowerCase(Locale.ROOT).startsWith("\\\\wsl") ? root + path.substring(1) : path;
    }

    /** Only for the tests: the file's text, read as if it were the file. */
    static List<Host> parseForTest(String text, String localUser, String home) throws IOException {
        Path file = Files.createTempFile("ssh-config", "");
        try {
            Files.writeString(file, text);
            return resolve(file, SshConfigFile.read(file, Path.of(home)), localUser, Path.of(home)).hosts();
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
