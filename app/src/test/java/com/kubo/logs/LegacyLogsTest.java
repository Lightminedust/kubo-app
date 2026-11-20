package com.kubo.logs;

import com.kubo.vault.Vault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyLogsTest {

    private static final String TARGET = "xana@203.0.113.10:22";

    @TempDir
    Path temp;

    private Path clear;
    private Vault vault;

    @BeforeEach
    void open() throws IOException {
        clear = Files.createDirectories(temp.resolve("logs"));
        vault = SessionLogTest.vault(temp.resolve("vaults"));
    }

    private Path clearLog(String time, String target, String commands) throws IOException {
        String name = time + "_" + LegacyLogs.fileSafe(target) + ".json";
        return Files.writeString(clear.resolve(name), "{\"target\": \"" + target + "\", \"startedAt\": \""
                + time.substring(0, 10) + "T" + time.substring(11).replace('-', ':') + "Z\", \"commands\": ["
                + commands + "]}");
    }

    @Test
    void thisServersClearLogsAreSealedThenDeleted() throws IOException {
        Path first = clearLog("2026-09-14_09-00-00", TARGET, """
                {"at": "2026-09-14T09:00:01Z", "origin": "MONITOR", "command": "uptime", "exitCode": 0,
                 "durationMs": 40, "outputBytes": 12},
                {"at": "2026-09-14T09:00:02Z", "origin": "USER", "command": "rm x", "exitCode": 1,
                 "error": "an error text an older kubo kept"}""");
        Path second = clearLog("2026-09-15_09-00-00", TARGET, "");
        SessionHistory.Session before = SessionHistory.readPlain(first);

        int moved = LegacyLogs.moveInto(vault, TARGET, clear);

        assertEquals(2, moved);
        assertFalse(Files.exists(first));
        assertFalse(Files.exists(second));
        List<SessionHistory.Listed> sealed = SessionHistory.list(vault);
        assertEquals(2, sealed.size());
        SessionHistory.Session after = SessionHistory.read(sealed.get(1).path(), vault);
        assertEquals(before.target(), after.target());
        assertEquals(before.startedAt(), after.startedAt());
        assertEquals(before.commands(), after.commands());
        assertEquals("an error text an older kubo kept", after.commands().get(1).error());
    }

    @Test
    void otherServersAndUnreadableFilesAreLeftWhereTheyAre() throws IOException {
        Path other = clearLog("2026-09-14_09-00-00", "root@198.51.100.7:22", "");
        Path similar = clearLog("2026-09-14_10-00-00", "x" + TARGET, "");
        Path broken = Files.writeString(clear.resolve("2026-09-14_11-00-00_" + LegacyLogs.fileSafe(TARGET) + ".json"),
                "{\"target\": \"" + TARGET + "\", \"commands\": [");
        Path lying = Files.writeString(clear.resolve("2026-09-14_12-00-00_" + LegacyLogs.fileSafe(TARGET) + ".json"),
                "{\"target\": \"someone@else:22\", \"startedAt\": \"2026-09-14T12:00:00Z\", \"commands\": []}");

        int moved = LegacyLogs.moveInto(vault, TARGET, clear);

        assertEquals(0, moved);
        assertTrue(Files.exists(other));
        assertTrue(Files.exists(similar), "a target that only ends like this one is another server");
        assertTrue(Files.exists(broken));
        assertTrue(Files.exists(lying), "the name says this server, the file says another: left alone");
        assertTrue(SessionHistory.list(vault).isEmpty(), "no half-made sealed copy is left behind");
    }

    @Test
    void sessionsSealedByTheMachineIdAloneMoveIntoTheVaultWithTheKey() throws IOException {
        byte[] key = new byte[32];
        java.util.Arrays.fill(key, (byte) 7);
        Vault keyed = Vault.derive((SessionLogTest.MACHINE + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                "xana", key, temp.resolve("vaults")).orElseThrow();
        java.time.Instant started = java.time.Instant.parse("2026-11-19T21:00:00Z");
        Path old;
        try (SessionLog log = new SessionLog(vault.directory().resolve("old.klog"), vault, TARGET, started)) {
            log.append(new com.kubo.command.CommandEntry(started, "uptime", false, 0, "up", "",
                    java.time.Duration.ofMillis(30)), com.kubo.command.CommandService.Origin.MONITOR);
            old = log.path();
        }
        SessionHistory.Session before = SessionHistory.read(old, vault);

        int moved = LegacyLogs.moveVault(vault, keyed);

        assertEquals(1, moved);
        assertFalse(Files.exists(old));
        assertFalse(Files.exists(vault.directory()), "the old vault's folder goes once empty");
        List<SessionHistory.Listed> now = SessionHistory.list(keyed);
        assertEquals(1, now.size());
        SessionHistory.Session after = SessionHistory.read(now.getFirst().path(), keyed);
        assertEquals(before.target(), after.target());
        assertEquals(before.startedAt(), after.startedAt());
        assertEquals(before.commands(), after.commands());
        assertEquals(0, LegacyLogs.moveVault(vault, keyed), "nothing left to move the next time");
    }

    @Test
    void noFolderOfClearLogsIsNothingToDo() {
        assertEquals(0, LegacyLogs.moveInto(vault, TARGET, temp.resolve("missing")));
    }
}
