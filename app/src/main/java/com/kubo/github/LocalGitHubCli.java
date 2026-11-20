package com.kubo.github;

import com.kubo.command.CommandEntry;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Runs gh directly on this computer, without a shell or copying its credentials into Kubo. */
final class LocalGitHubCli {
    private static final int MAX_OUTPUT = 4 * 1024 * 1024;

    static CommandEntry execute(List<String> arguments) {
        return execute(arguments, (byte[]) null);
    }

    /**
     * @param input written to its standard input then closed, or null: a public key, never a secret
     */
    static CommandEntry execute(List<String> arguments, byte[] input) {
        List<String> command = new ArrayList<>();
        command.add(System.getProperty("os.name").startsWith("Windows") ? "gh.exe" : "gh");
        command.addAll(arguments);
        return execute(command, Duration.ofSeconds(30), input);
    }

    // Also used by subprocess tests with an offline child program.
    static CommandEntry execute(List<String> command, Duration timeout) {
        return execute(command, timeout, null);
    }

    static CommandEntry execute(List<String> command, Duration timeout, byte[] input) {
        Instant start = Instant.now();
        String logged = "[local] " + String.join(" ", command);
        Process process = null;
        FutureTask<byte[]> output = null;
        FutureTask<byte[]> error = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.environment().put("GH_PROMPT_DISABLED", "1");
            builder.environment().put("GH_PAGER", "cat");
            builder.environment().put("NO_COLOR", "1");
            builder.environment().put("GH_HOST", "github.com");
            process = builder.start();
            try (java.io.OutputStream stdin = process.getOutputStream()) {
                if (input != null) {
                    stdin.write(input);
                }
            }
            output = drain(process.getInputStream());
            error = drain(process.getErrorStream());
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                return result(start, logged, -1, "", "GitHub CLI timed out. Check the connection and try again.");
            }
            String stdout = new String(output.get(2, TimeUnit.SECONDS), StandardCharsets.UTF_8);
            String stderr = new String(error.get(2, TimeUnit.SECONDS), StandardCharsets.UTF_8);
            return result(start, logged, process.exitValue(), stdout, stderr);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return result(start, logged, -1, "", "GitHub reading cancelled.");
        } catch (IOException exception) {
            return result(start, logged, -1, "", "GitHub CLI is not on this computer.");
        } catch (Exception exception) {
            return result(start, logged, -1, "", "GitHub CLI returned too much data or its response could not be read.");
        } finally {
            if (process != null) {
                process.destroyForcibly();
                try { process.getInputStream().close(); } catch (IOException ignored) { }
                try { process.getErrorStream().close(); } catch (IOException ignored) { }
            }
            if (output != null) output.cancel(true);
            if (error != null) error.cancel(true);
        }
    }

    private static FutureTask<byte[]> drain(InputStream stream) {
        FutureTask<byte[]> read = new FutureTask<>(() -> {
            try (stream) {
                byte[] bytes = stream.readNBytes(MAX_OUTPUT + 1);
                if (bytes.length > MAX_OUTPUT) throw new IOException("Response exceeds limit");
                return bytes;
            }
        });
        Thread.ofVirtual().name("kubo-github-output").start(read);
        return read;
    }

    private static CommandEntry result(Instant start, String command, int code, String output, String error) {
        return new CommandEntry(start, command, false, code, output, error, Duration.between(start, Instant.now()));
    }
}
