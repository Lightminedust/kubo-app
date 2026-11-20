package com.kubo.logs;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService.Origin;
import com.kubo.vault.Vault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionLogTest {

    static final String MACHINE = "8f1c3a5e9b2d4f60a7c8e1d2b3f4a5c6";
    private static final Instant STARTED = Instant.parse("2026-09-15T10:00:00Z");

    @TempDir
    Path directory;

    private Vault vault;

    static Vault vault(Path root) {
        return Vault.derive((MACHINE + "\n").getBytes(StandardCharsets.US_ASCII), "xana", root).orElseThrow();
    }

    @BeforeEach
    void open() {
        vault = vault(directory);
    }

    @Test
    void aNewLogSaysWhichServerAndWhenButNotInClear() throws IOException {
        Path file = directory.resolve("session.klog");
        try (SessionLog ignored = new SessionLog(file, vault, "xana@203.0.113.10:22", STARTED)) {
            SessionHistory.Session session = SessionHistory.read(file, vault);

            assertEquals("xana@203.0.113.10:22", session.target());
            assertEquals(STARTED, session.startedAt());
            assertTrue(session.commands().isEmpty());
            assertFalse(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains("203.0.113.10"));
        }
    }

    @Test
    void everyCommandReadsBackAtOnceAndNothingOfItIsInClear() throws IOException {
        Path file = directory.resolve("session.klog");
        try (SessionLog log = new SessionLog(file, vault, "xana@host:22", STARTED)) {
            log.append(new CommandEntry(STARTED, "cat /proc/loadavg", false, 0, "0.42 0.30 0.25 3/287 12345\n", "",
                    Duration.ofMillis(38)), Origin.MONITOR);
            assertEquals(1, SessionHistory.read(file, vault).commands().size());

            log.append(new CommandEntry(STARTED.plusSeconds(3), "echo \"quoted\" \\ done", false, 1, "",
                    "permission denied", Duration.ofMillis(52)), Origin.USER);
            List<SessionHistory.Command> commands = SessionHistory.read(file, vault).commands();

            assertEquals(2, commands.size());
            SessionHistory.Command second = commands.get(1);
            assertEquals("USER", second.origin());
            assertEquals("echo \"quoted\" \\ done", second.command());
            assertEquals(1, second.exitCode());
            assertEquals(52, second.durationMs());
            assertEquals(0, second.outputBytes());
            assertEquals(27, commands.get(0).outputBytes());
            // Standard error is output too, and a failing program may print a path or a secret into it: the log
            // keeps its size, never its text.
            assertEquals("", second.error());
            String raw = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
            assertFalse(raw.contains("loadavg"));
            assertFalse(raw.contains("permission denied"));
        }
    }

    @Test
    void appendAfterCloseIsIgnored() throws IOException {
        Path file = directory.resolve("session.klog");
        SessionLog log = new SessionLog(file, vault, "xana@host:22", STARTED);
        log.close();

        log.append(new CommandEntry(STARTED, "ls", false, 0, "", "", Duration.ZERO), Origin.USER);

        assertEquals(0, SessionHistory.read(file, vault).commands().size());
    }

    @Test
    void onceTheVaultIsClosedNothingMoreIsWrittenAndNothingBreaks() throws IOException {
        Path file = directory.resolve("session.klog");
        try (SessionLog log = new SessionLog(file, vault, "xana@host:22", STARTED)) {
            log.append(new CommandEntry(STARTED, "ls", false, 0, "", "", Duration.ZERO), Origin.USER);
            vault.close();

            log.append(new CommandEntry(STARTED, "ls -la", false, 0, "", "", Duration.ZERO), Origin.USER);
        }

        assertEquals(1, SessionHistory.read(file, vault(directory)).commands().size());
    }

    @Test
    void startNamesTheFileWithNothingInIt() throws IOException {
        try (SessionLog log = SessionLog.start(vault, "xana@203.0.113.10:22")) {
            String name = log.path().getFileName().toString();

            assertTrue(name.matches("[0-9a-f]{16}\\.klog"), name);
            assertEquals(vault.directory(), log.path().getParent());
        }
    }

    @Test
    void sizesAreCountedAsUtf8WithoutCopyingTheText() {
        for (String text : List.of("", "ascii", "héllo wörld", "日本語", "emoji 😀 end", "lone \uD800 surrogate")) {
            assertEquals(text.getBytes(StandardCharsets.UTF_8).length, SessionLog.utf8Length(text), text);
        }
    }
}
