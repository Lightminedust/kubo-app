package com.kubo.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;
import com.kubo.github.GitCommands;
import com.kubo.model.secrets.Secrets;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds where keys, tokens and certificates live on the server and tightens a file that says too much. The scan
 * runs as root when root is on, else as the account, which then sees its own home only: the rest is said closed.
 * Methods block: call them off the UI thread.
 */
public final class SecretsService {

    /** The scan, as sent: it prints kinds, modes and fingerprints, never a secret. */
    public static final String SCAN = load();

    private static final Duration READ = Duration.ofSeconds(90);
    private static final Duration ACT = Duration.ofSeconds(20);
    private static final Duration ASK = Duration.ofSeconds(45);

    /** What a place said to a key. */
    public enum Said { OPENS, REFUSED, UNKNOWN_HOST, TOO_OPEN, UNREACHED }

    /** @param who who the place takes the key for, empty when it does not say */
    public record Tried(Said said, String who, String words) {
    }

    /**
     * A key that was made.
     *
     * @param publicHalf what to give to the place it goes to
     * @param routed     whether the ssh config sends it there; false when that place was in it already
     */
    public record Made(String path, String publicHalf, boolean routed) {
    }

    private final RemoteRunner runner;

    public SecretsService(RemoteRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    public boolean elevated() {
        return runner.elevated();
    }

    public Secrets read() {
        return OnlyReading.of(() -> readNow());
    }

    private Secrets readNow() {
        CommandEntry entry = runner.elevated() ? runner.asRoot(SCAN, READ) : runner.run(SCAN, READ);
        return Secrets.parse(entry.answered().output(), Instant.now());
    }

    /**
     * Leaves a file to its owner alone: read and write for them, nothing for anyone else. As root when root is
     * on, since the file is often another account's.
     */
    public CommandEntry restrict(String path) {
        return restrict(List.of(path));
    }

    /** The same for several of them at once. */
    public CommandEntry restrict(List<String> paths) {
        String command = SecretsCommands.restrict(paths);
        return runner.elevated() ? runner.asRoot(command, ACT) : runner.run(command, ACT);
    }

    /** Gives a file back the rights it had before. */
    public CommandEntry restore(String path, String mode) {
        String command = SecretsCommands.restore(path, mode);
        return runner.elevated() ? runner.asRoot(command, ACT) : runner.run(command, ACT);
    }

    /** The public half of a key, one line. */
    public String publicHalf(Secrets.Secret key) {
        CommandEntry entry = as(key.owner(), SecretsCommands.publicHalf(key.path()), null, ACT);
        return done(entry).output().strip();
    }

    /** Knocks at a place with this key and no other. */
    public Tried attempt(Secrets.Secret key, String to) {
        CommandEntry entry = as(key.owner(), SecretsCommands.attempt(key.path(), to), null, ASK).answered();
        return said(entry.exitCode(), entry.output() + "\n" + entry.error());
    }

    static Tried said(int code, String words) {
        String last = words.strip().lines().filter(line -> !line.isBlank()).reduce((first, second) -> second).orElse("").strip();
        Matcher hub = Pattern.compile("Hi ([^!\\s]+)! You've successfully authenticated|Welcome to GitLab, @?([^!\\s]+)!").matcher(words);
        if (hub.find()) {
            return new Tried(Said.OPENS, hub.group(1) == null ? hub.group(2) : hub.group(1), last);
        }
        if (words.contains("UNPROTECTED PRIVATE KEY") || words.contains("bad permissions")) {
            return new Tried(Said.TOO_OPEN, "", last);
        }
        if (words.contains("Host key verification failed")) {
            return new Tried(Said.UNKNOWN_HOST, "", last);
        }
        if (words.contains("Permission denied") || words.contains("Too many authentication failures")) {
            return new Tried(Said.REFUSED, "", last);
        }
        return new Tried(code == 255 ? Said.UNREACHED : Said.OPENS, "", code == 255 ? last : "");
    }

    /**
     * Makes a key for an account.
     *
     * @param phrase locks it, or null
     * @param to     where it goes, or null
     * @throws IllegalStateException with what the server said when it was not made
     */
    public Made make(String owner, String home, String name, String comment, char[] phrase, SecretsCommands.Place to) {
        CommandEntry entry = as(owner, SecretsCommands.make(name, comment, phrase != null, to), phrase, ASK).answered();
        if (entry.exitCode() == SecretsCommands.TAKEN) {
            throw new IllegalStateException(t("{0} is there already", name));
        }
        String output = done(entry).output();
        String half = output.lines().filter(line -> line.startsWith("PUB\t")).map(line -> line.substring(4).strip()).findFirst().orElse("");
        return new Made(home + "/.ssh/" + name, half, output.contains("ROUTE\twritten"));
    }

    /** Locks a key that nothing locks. */
    public void lock(Secrets.Secret key, char[] phrase) {
        done(as(key.owner(), SecretsCommands.lock(key.path()), phrase, ACT));
    }

    /**
     * Takes the token out of a repository's address, into the file git keeps passwords in for its owner alone.
     *
     * @return false when the repository no longer answered that way: everything was put back
     */
    public boolean moveToken(Secrets.Secret repository) {
        CommandEntry entry = as(repository.owner(), SecretsCommands.moveToken(repository.path()), null, ASK).answered();
        if (entry.exitCode() == SecretsCommands.PUT_BACK) {
            return false;
        }
        if (entry.exitCode() != SecretsCommands.NOTHING) {
            done(entry);
        }
        return true;
    }

    /** As the account whose key it is: ssh reads its own files, and what is written belongs to it. */
    private CommandEntry as(String owner, String command, char[] phrase, Duration timeout) {
        String input = phrase == null ? null : new String(phrase) + "\n";
        boolean root = runner.elevated();
        String sent = root ? GitCommands.asOwner(owner, command) : command;
        return input != null ? runner.reading(sent, input, root, timeout) : root ? runner.asRoot(sent, timeout) : runner.run(sent, timeout);
    }

    private static CommandEntry done(CommandEntry entry) {
        CommandEntry its = entry.answered();
        if (!its.success()) {
            String why = its.error().strip().lines().findFirst().orElse("");
            throw new IllegalStateException(why.isEmpty() ? t("it said no (exit {0})", its.exitCode()) : why);
        }
        return its;
    }

    public CommandEntry verify(com.kubo.privilege.Privilege.Command command) {
        return runner.verify(command);
    }

    private static String load() {
        try (InputStream in = SecretsService.class.getResourceAsStream("scan.sh")) {
            if (in == null) {
                throw new IllegalStateException("scan.sh is missing from Kubo");
            }
            // A script written on Windows must still run in bash: no carriage return reaches the server.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
