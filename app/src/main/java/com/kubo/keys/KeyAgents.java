package com.kubo.keys;

import com.kubo.connection.SshConfig;
import com.kubo.platform.Host;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * The key agents of this computer. They are found where each keeps its door, and nothing is started: on Windows a pipe
 * named after Pageant and one named after OpenSSH, that 1Password and others take too; elsewhere the socket the session
 * was given; and everywhere the ones {@code ~/.ssh/config} names.
 */
public final class KeyAgents {

    /** The one of Windows, or of whoever took its place. */
    private static final String OPENSSH_PIPE = "openssh-ssh-agent";
    private static final String PAGEANT_PIPE = "pageant.";
    private static final Duration PATIENCE = Duration.ofSeconds(4);

    /**
     * What was found.
     *
     * @param agents  the ones that answered
     * @param keys    all they hold, each once
     * @param silent  the ones that are there and did not answer
     * @param pageant the program of Pageant when it could be of use: not started, or too old to be asked; null otherwise
     */
    public record Look(List<KeyAgent> agents, List<KeyAgent.Held> keys, List<String> silent, Pageant pageant, boolean windowsOff) {

        public Look(List<KeyAgent> agents, List<KeyAgent.Held> keys, List<String> silent, Pageant pageant) {
            this(agents, keys, silent, pageant, false);
        }

        /** The key of this fingerprint, or null. */
        public KeyAgent.Held key(String fingerprint) {
            return keys.stream().filter(one -> one.fingerprint().equals(fingerprint)).findFirst().orElse(null);
        }
    }

    /** @param old true when it runs and has no pipe: it is older than 0.75 */
    public record Pageant(Path program, boolean old) {
    }

    private KeyAgents() {
    }

    /** The ones there is a way to, none of them asked yet. */
    public static List<KeyAgent> here() {
        List<String> named = new ArrayList<>(SshConfig.agents(SshConfig.FILE));
        String given = System.getenv("SSH_AUTH_SOCK");
        if (!Host.isWindows()) {
            // Kubo is not started from a terminal: what a shell sets for itself is not always known here.
            places(Path.of(System.getProperty("user.home", "")), given == null || given.isBlank() ? System.getenv("XDG_RUNTIME_DIR") : null).stream()
                    .filter(Files::exists).forEach(one -> named.add(one.toString()));
        }
        return here(Host.isWindows() ? pipes() : List.of(), given, named, System.getProperty("user.name", ""), Host.isWindows());
    }

    /**
     * Where agents put their socket when nobody chose another place.
     *
     * @param runtime the folder of the session for what runs, when it is not known which agent is the one of the session
     */
    static List<Path> places(Path home, String runtime) {
        List<Path> all = new ArrayList<>();
        if (runtime != null && !runtime.isBlank()) {
            for (String one : List.of("ssh-agent.socket", "openssh_agent", "gcr/ssh", "keyring/ssh")) {
                all.add(Path.of(runtime).resolve(one));
            }
        }
        for (String one : List.of(".1password/agent.sock", "Library/Group Containers/2BUA8C4S2C.com.1password/t/agent.sock",
                ".bitwarden-ssh-agent.sock", "snap/bitwarden/current/.bitwarden-ssh-agent.sock",
                ".var/app/com.bitwarden.desktop/data/.bitwarden-ssh-agent.sock",
                "Library/Containers/com.bitwarden.desktop/Data/.bitwarden-ssh-agent.sock")) {
            all.add(home.resolve(one));
        }
        return all;
    }

    /**
     * @param pipes the names of the pipes of this computer
     * @param given the agent the session was given, or null
     * @param named the ones of ~/.ssh/config
     */
    static List<KeyAgent> here(List<String> pipes, String given, List<String> named, String user, boolean windows) {
        Map<String, KeyAgent> all = new LinkedHashMap<>();
        // Pageant names its pipe after whoever it belongs to: the one of somebody else is not asked.
        String mine = (PAGEANT_PIPE + user + ".").toLowerCase(Locale.ROOT);
        pipes.stream().filter(one -> one.toLowerCase(Locale.ROOT).startsWith(mine)).forEach(one -> add(all, KeyAgent.PIPES + one));
        pipes.stream().filter(OPENSSH_PIPE::equalsIgnoreCase).forEach(one -> add(all, KeyAgent.PIPES + one));
        List<String> others = new ArrayList<>();
        if (given != null) {
            others.add(given);
        }
        others.addAll(named);
        for (String one : others) {
            String its = windows ? one.replace('/', '\\') : one;
            // On Windows a socket is one of Git or of Cygwin, that only their own programs can open.
            if (!its.isBlank() && its.startsWith(KeyAgent.PIPES) == windows) {
                add(all, its);
            }
        }
        return List.copyOf(all.values());
    }

    private static void add(Map<String, KeyAgent> all, String address) {
        all.putIfAbsent(address.toLowerCase(Locale.ROOT), new KeyAgent(nameOf(address), address));
    }

    /** Who keeps this door, as far as its address says it. */
    static String nameOf(String address) {
        String its = address.toLowerCase(Locale.ROOT);
        return its.contains("pageant") ? "Pageant" : its.contains("1password") ? "1Password" : its.contains("bitwarden") ? "Bitwarden"
                : its.contains("gnupg") || its.contains("gpg-agent") ? "gpg-agent" : its.contains("keyring") || its.endsWith("/gcr/ssh")
                ? "GNOME Keyring"
                : its.contains("secretive") ? "Secretive" : "ssh-agent";
    }

    private static List<String> pipes() {
        List<String> all = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(Path.of(KeyAgent.PIPES))) {
            for (Path one : stream) {
                String name = one.toString();
                all.add(name.startsWith(KeyAgent.PIPES) ? name.substring(KeyAgent.PIPES.length()) : name);
            }
        } catch (IOException | InvalidPathException | DirectoryIteratorException | SecurityException unread) {
            return all;
        }
        return all;
    }

    /** Asks each of them which keys it holds. Blocks for a few seconds at most: never on the JavaFX thread. */
    public static Look look() {
        Look its = look(here());
        if (!Host.isWindows()) {
            return its;
        }
        boolean pageant = its.agents().stream().anyMatch(one -> one.name().equals("Pageant"));
        boolean own = its.agents().stream().anyMatch(one -> one.address().equalsIgnoreCase(KeyAgent.PIPES + OPENSSH_PIPE))
                || its.silent().contains("ssh-agent");
        return new Look(its.agents(), its.keys(), its.silent(), pageant ? null : pageant(),
                !own && Files.isRegularFile(system("OpenSSH\\ssh-agent.exe")));
    }

    private static Path system(String program) {
        String root = System.getenv("SystemRoot");
        return Path.of(root == null ? "C:\\Windows" : root, "System32").resolve(program);
    }

    /**
     * Turns on the agent that comes with Windows, off until somebody wants it: now, and each time the computer starts, as
     * Microsoft says to. Windows asks for an administrator first. Blocks until that is answered.
     */
    public static void startWindows() throws IOException, InterruptedException {
        String does = "Set-Service ssh-agent -StartupType Automatic; Start-Service ssh-agent";
        Path shell = system("WindowsPowerShell\\v1.0\\powershell.exe");
        new ProcessBuilder(shell.toString(), "-NoProfile", "-NonInteractive", "-Command", "Start-Process -FilePath '" + shell
                + "' -Verb RunAs -WindowStyle Hidden -Wait -ArgumentList '-NoProfile','-NonInteractive','-Command','" + does + "'")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor();
    }

    public static Look look(List<KeyAgent> all) {
        List<CompletableFuture<List<KeyAgent.Held>>> asked = all.stream().map(one -> CompletableFuture.supplyAsync(() -> {
            try {
                return one.keys(PATIENCE);
            } catch (IOException silent) {
                return null;
            }
        })).toList();
        List<KeyAgent> agents = new ArrayList<>();
        List<String> silent = new ArrayList<>();
        Map<String, KeyAgent.Held> keys = new LinkedHashMap<>();
        for (int i = 0; i < all.size(); i++) {
            List<KeyAgent.Held> its = asked.get(i).join();
            if (its == null) {
                silent.add(all.get(i).name());
                continue;
            }
            agents.add(all.get(i));
            // A certificate and its key are two things to a server, even with one fingerprint.
            its.forEach(one -> keys.putIfAbsent(one.type() + one.fingerprint(), one));
        }
        return new Look(List.copyOf(agents), List.copyOf(keys.values()), List.copyOf(silent), null);
    }

    /** The Pageant that runs, or null. */
    public static Path running() {
        return ProcessHandle.allProcesses().map(one -> one.info().command().orElse(""))
                .filter(one -> one.toLowerCase(Locale.ROOT).endsWith("\\pageant.exe")).findFirst().map(Path::of).orElse(null);
    }

    /** Where Pageant is on this computer: running without its pipe, or installed and not started. */
    private static Pageant pageant() {
        Path running = running();
        if (running != null) {
            return new Pageant(running, true);
        }
        for (String folder : new String[]{System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)")}) {
            if (folder != null) {
                Path program = Path.of(folder, "PuTTY", "pageant.exe");
                if (Files.isRegularFile(program)) {
                    return new Pageant(program, false);
                }
            }
        }
        return null;
    }
}
