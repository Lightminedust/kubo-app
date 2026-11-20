package com.kubo.logs;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService.Origin;
import com.kubo.vault.SealedFile;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SessionHistoryTest {

    @TempDir
    Path temp;

    private Vault vault;

    @BeforeEach
    void open() {
        vault = SessionLogTest.vault(temp);
    }

    @Test
    void readsBackWhatTheSessionLogWrote() throws IOException {
        Path file = temp.resolve("a.klog");
        Instant started = Instant.parse("2026-09-15T08:00:00Z");
        try (SessionLog log = new SessionLog(file, vault, "xana@203.0.113.42:22", started)) {
            log.append(new CommandEntry(started.plusSeconds(1), "uptime", false, 0, "up 3 days", "",
                    Duration.ofMillis(40)), Origin.MONITOR);
            log.append(new CommandEntry(started.plusSeconds(2), "rm x", false, 1, "", "rm: denied\n",
                    Duration.ofMillis(12)), Origin.USER);
        }

        SessionHistory.Session session = SessionHistory.read(file, vault);

        assertEquals("xana@203.0.113.42:22", session.target());
        assertEquals(started, session.startedAt());
        assertEquals(2, session.commands().size());
        SessionHistory.Command failed = session.commands().get(1);
        assertEquals("USER", failed.origin());
        assertEquals("rm x", failed.command());
        assertEquals(1, failed.exitCode());
        // The failure is still visible from the exit code; the message itself was never written to the file.
        assertEquals("", failed.error(), "the log keeps the size of standard error, never its text");
        assertFalse(failed.success());
        assertEquals(9, session.commands().get(0).outputBytes());
    }

    @Test
    void remembersWhatWasTypedAndWhatRanAsRoot() throws IOException {
        Path file = temp.resolve("typed.klog");
        Instant started = Instant.parse("2026-09-15T08:00:00Z");
        try (SessionLog log = new SessionLog(file, vault, "t", started)) {
            log.append(new com.kubo.command.CommandService.Logged(new CommandEntry(started, "ss -tn", false, 0, "",
                    "", Duration.ofMillis(3)), Origin.NETWORK, true));
            log.append(new CommandEntry(started, "ufw status", true, 0, "", "", Duration.ofMillis(3)), Origin.NETWORK);
        }

        List<SessionHistory.Command> commands = SessionHistory.read(file, vault).commands();

        assertTrue(commands.get(0).typed());
        assertTrue(commands.get(0).byHand());
        assertFalse(commands.get(0).asRoot());
        assertFalse(commands.get(1).byHand());
        assertTrue(commands.get(1).asRoot());
    }

    @Test
    void theVaultListsItsSessionsNewestFirstAndNothingElse() throws IOException {
        new SessionLog(vault.directory().resolve("old.klog"), vault, "xana@h:22",
                Instant.parse("2026-09-14T09:00:00Z")).close();
        new SessionLog(vault.directory().resolve("new.klog"), vault, "xana@h:22",
                Instant.parse("2026-09-15T09:00:00Z")).close();
        Files.writeString(vault.directory().resolve("notes.txt"), "x");
        Files.writeString(vault.directory().resolve("broken.klog"), "not sealed");
        Vault other = Vault.derive("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII), "xana",
                temp).orElseThrow();
        new SessionLog(vault.directory().resolve("stranger.klog"), other, "elsewhere", Instant.now()).close();

        List<SessionHistory.Listed> listed = SessionHistory.list(vault);

        assertEquals(List.of("new.klog", "old.klog"),
                listed.stream().map(session -> session.path().getFileName().toString()).toList());
        assertEquals("xana@h:22", listed.getFirst().target());
        assertTrue(SessionHistory.list(Vault.derive("fedcba9876543210fedcba9876543210".getBytes(
                StandardCharsets.US_ASCII), "xana", temp).orElseThrow()).isEmpty(), "a vault with no folder yet");
    }

    @Test
    void anotherServersVaultCannotOpenIt() throws IOException {
        Path file = temp.resolve("a.klog");
        new SessionLog(file, vault, "t", Instant.EPOCH).close();
        Vault other = Vault.derive("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII), "xana",
                temp).orElseThrow();

        assertThrows(SealedFile.NotThisKey.class, () -> SessionHistory.read(file, other));
    }

    @Test
    void readsLogsWrittenInClearBeforeTheyWereSealed() throws IOException {
        Path file = Files.writeString(temp.resolve("old.json"), """
                {"target": "t", "startedAt": "2026-09-01T08:00:00Z", "commands": [
                  {"at": "2026-09-01T08:00:01Z", "origin": "USER", "command": "ls", "exitCode": 0},
                  {"at": "2026-09-01T08:00:02Z", "origin": "MONITOR", "command": "uptime", "exitCode": 0}
                ]}
                """);

        List<SessionHistory.Command> commands = SessionHistory.readPlain(file).commands();

        assertTrue(commands.get(0).byHand(), "USER was how a typed command was marked before the flag");
        assertFalse(commands.get(0).typed());
        assertFalse(commands.get(1).byHand());
        assertFalse(commands.get(1).asRoot());
    }

    @Test
    void clearFilesAreListedNewestFirst() throws IOException {
        Files.writeString(temp.resolve("2026-09-14_09-00-00_a.json"), "{}");
        Files.writeString(temp.resolve("2026-09-15_09-00-00_a.json"), "{}");
        Files.writeString(temp.resolve("notes.txt"), "x");

        List<Path> files = SessionHistory.plainFiles(temp);

        assertEquals(2, files.size());
        assertTrue(files.get(0).getFileName().toString().startsWith("2026-09-15"));
        assertTrue(SessionHistory.plainFiles(temp.resolve("missing")).isEmpty());
    }

    @Test
    void liveCommandsLookLikeLoggedOnes() {
        CommandEntry entry = new CommandEntry(Instant.EPOCH, "ls", false, CommandEntry.NOT_RUN, "", " lost ",
                Duration.ofMillis(5));

        SessionHistory.Command command = SessionHistory.Command.of(entry, Origin.FILES);

        assertEquals("FILES", command.origin());
        assertEquals("lost", command.error());
        assertFalse(command.ran());
    }

    @Test
    void somethingElseIsRefused() throws IOException {
        Path file = Files.writeString(temp.resolve("bad.json"), "[1, 2]");

        assertThrows(IOException.class, () -> SessionHistory.readPlain(file));
        assertThrows(IOException.class, () -> SessionHistory.read(file, vault));
    }
}
