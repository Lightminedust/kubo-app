package com.kubo.connection;

import com.kubo.connection.ssh.SshTarget;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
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
 * sessions of their own the first time one is used.
 */
public final class SshConfig {

    public static final Path FILE = Path.of(System.getProperty("user.home"), ".ssh", "config");

    /**
     * One host of the file, resolved.
     *
     * @param alias        the name it is called by in the file: what {@code ssh alias} takes
     * @param identityFile the first key file it names, with ~ resolved, or empty
     * @param jump         the server it is reached through, as user@host:port, or empty
     * @param note         what Kubo cannot do the way the file asks, said in a few words, or empty
     */
    public record Host(String alias, String hostName, String user, int port, String identityFile, String jump,
                       String note) {

        public SshTarget target() {
            return new SshTarget(user, hostName, port);
        }

        /** This host, once its address and its jump read as Kubo reads one; throws when they do not. */
        Host validated() {
            target();
            if (!jump.isEmpty()) {
                SshTarget.parse(jump);
            }
            return this;
        }
    }

    private record Block(List<String> patterns, Map<String, List<String>> values) {
    }

    private SshConfig() {
    }

    /** The hosts of the user's own file; none when there is no file or it cannot be read. */
    public static List<Host> standard() {
        return read(FILE);
    }

    public static List<Host> read(Path file) {
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > 1_000_000) {
                return List.of();
            }
            List<Block> blocks = new ArrayList<>();
            blocks.add(new Block(List.of("*"), new HashMap<>()));
            parse(file, blocks, 0);
            return resolve(blocks, System.getProperty("user.name", "root"), System.getProperty("user.home"));
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    /** Reads a file's lines into blocks, following Include once deep enough to be useful and no deeper. */
    private static void parse(Path file, List<Block> blocks, int depth) throws IOException {
        for (String raw : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s*=\\s*|\\s+", 2);
            String key = parts[0].toLowerCase(Locale.ROOT);
            String value = parts.length > 1 ? unquote(parts[1].strip()) : "";
            switch (key) {
                case "host" -> blocks.add(new Block(List.of(value.split("\\s+")), new HashMap<>()));
                // A Match block depends on things Kubo does not know: nothing in it is taken.
                case "match" -> blocks.add(new Block(List.of(), new HashMap<>()));
                case "include" -> {
                    if (depth < 4) {
                        for (String pattern : value.split("\\s+")) {
                            for (Path included : expandInclude(pattern, file.getParent())) {
                                parse(included, blocks, depth + 1);
                            }
                        }
                    }
                }
                default -> blocks.get(blocks.size() - 1).values().computeIfAbsent(key, k -> new ArrayList<>())
                        .add(value);
            }
        }
    }

    private static List<Path> expandInclude(String pattern, Path folder) throws IOException {
        String expanded = pattern.startsWith("~/") ? System.getProperty("user.home") + pattern.substring(1) : pattern;
        Path path = Path.of(expanded);
        if (!path.isAbsolute()) {
            path = folder.resolve(expanded);
        }
        String name = path.getFileName().toString();
        if (!name.contains("*") && !name.contains("?")) {
            return Files.isRegularFile(path) ? List.of(path) : List.of();
        }
        List<Path> found = new ArrayList<>();
        if (Files.isDirectory(path.getParent())) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(path.getParent(), name)) {
                for (Path one : stream) {
                    if (Files.isRegularFile(one)) {
                        found.add(one);
                    }
                }
            }
        }
        found.sort(null);
        return found;
    }

    /** Every name the file gives a host of its own, with what applies to it. */
    static List<Host> resolve(List<Block> blocks, String localUser, String home) {
        Set<String> aliases = new LinkedHashSet<>();
        for (Block block : blocks) {
            for (String pattern : block.patterns()) {
                if (!pattern.isEmpty() && !pattern.contains("*") && !pattern.contains("?") && !pattern.startsWith("!")) {
                    aliases.add(pattern);
                }
            }
        }
        Map<String, Map<String, String>> resolved = new HashMap<>();
        for (String alias : aliases) {
            resolved.put(alias, valuesFor(blocks, alias));
        }
        List<Host> hosts = new ArrayList<>();
        for (String alias : aliases) {
            Map<String, String> values = resolved.get(alias);
            String hostName = values.getOrDefault("hostname", alias).replace("%h", alias);
            String user = values.getOrDefault("user", localUser);
            int port = port(values.get("port"));
            String identity = values.containsKey("identityfile")
                    ? expand(values.get("identityfile"), home, localUser, user, hostName) : "";
            String note = "";
            String jump = "";
            String proxy = values.getOrDefault("proxyjump", "none");
            if (!proxy.equalsIgnoreCase("none")) {
                String[] hops = proxy.split(",");
                jump = hop(hops[0].strip(), resolved, localUser);
                if (hops.length > 1) {
                    note = "kubo goes through the first jump only";
                }
            } else if (values.containsKey("proxycommand")) {
                note = "it uses a ProxyCommand, which kubo does not run";
            }
            try {
                hosts.add(new Host(alias, hostName, user, port, identity, jump, note).validated());
            } catch (IllegalArgumentException unusable) {
                // A host name or a user ssh would take and Kubo does not read: left out.
            }
        }
        return hosts;
    }

    private static Map<String, String> valuesFor(List<Block> blocks, String alias) {
        Map<String, String> values = new HashMap<>();
        for (Block block : blocks) {
            if (!matches(block.patterns(), alias)) {
                continue;
            }
            for (Map.Entry<String, List<String>> entry : block.values().entrySet()) {
                values.putIfAbsent(entry.getKey(), entry.getValue().get(0));
            }
        }
        return values;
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

    private static boolean glob(String pattern, String name) {
        StringBuilder regex = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                default -> regex.append(java.util.regex.Pattern.quote(String.valueOf(c)));
            }
        }
        return java.util.regex.Pattern.compile(regex.toString(), java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(name).matches();
    }

    /** One jump as user@host:port: an alias of the file is replaced by what the file says of it. */
    private static String hop(String hop, Map<String, Map<String, String>> resolved, String localUser) {
        String user = null;
        String host = hop;
        int port = 22;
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
        Map<String, String> known = resolved.get(host);
        if (known != null) {
            if (user == null) {
                user = known.get("user");
            }
            if (colon <= 0 && known.containsKey("port")) {
                port = port(known.get("port"));
            }
            host = known.getOrDefault("hostname", host);
        }
        return (user == null ? localUser : user) + "@" + host + (port == 22 ? "" : ":" + port);
    }

    private static int port(String value) {
        try {
            int port = Integer.parseInt(value == null ? "22" : value.strip());
            return port >= 1 && port <= 65_535 ? port : 22;
        } catch (NumberFormatException e) {
            return 22;
        }
    }

    private static String expand(String path, String home, String localUser, String user, String host) {
        String text = path.replace("%d", home).replace("%u", localUser).replace("%r", user).replace("%h", host)
                .replace("%%", "%");
        if (text.startsWith("~/") || text.equals("~")) {
            text = home + text.substring(1);
        }
        Path resolved = Path.of(text);
        return (resolved.isAbsolute() ? resolved : Path.of(home).resolve(text)).normalize().toString();
    }

    private static String unquote(String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1) : value;
    }

    /** Only for the tests: the file's text, read as if it were the file. */
    static List<Host> parseForTest(String text, String localUser, String home) throws IOException {
        Path file = Files.createTempFile("ssh-config", "");
        try {
            Files.writeString(file, text);
            List<Block> blocks = new ArrayList<>();
            blocks.add(new Block(List.of("*"), new HashMap<>()));
            parse(file, blocks, 0);
            return resolve(blocks, localUser, home);
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
