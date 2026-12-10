package com.kubo.secrets;

import com.kubo.command.CommandEntry;
import com.kubo.command.RemoteRunner;
import com.kubo.files.ShellQuote;
import com.kubo.model.secrets.Secrets;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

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

    private final RemoteRunner runner;

    public SecretsService(RemoteRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    public boolean elevated() {
        return runner.elevated();
    }

    public Secrets read() {
        CommandEntry entry = runner.elevated() ? runner.asRoot(SCAN, READ) : runner.run(SCAN, READ);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        return Secrets.parse(entry.output(), Instant.now());
    }

    /**
     * Leaves a file to its owner alone: read and write for them, nothing for anyone else. As root when root is
     * on, since the file is often another account's.
     */
    public CommandEntry restrict(String path) {
        String command = "chmod go-rwx -- " + ShellQuote.quote(path);
        return runner.elevated() ? runner.asRoot(command, ACT) : runner.run(command, ACT);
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
