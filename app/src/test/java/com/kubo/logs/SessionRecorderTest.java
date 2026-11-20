package com.kubo.logs;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService.Logged;
import com.kubo.command.CommandService.Origin;
import com.kubo.vault.Vault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SessionRecorderTest {

    @TempDir
    Path temp;

    private Vault vault;

    @BeforeEach
    void open() {
        vault = SessionLogTest.vault(temp);
    }

    private static Logged logged(String command) {
        return new Logged(new CommandEntry(Instant.EPOCH, command, false, 0, "", "", Duration.ZERO), Origin.MONITOR,
                false);
    }

    @Test
    void commandsSentBeforeTheVaultOpenedAreWrittenFirstInOrder() throws IOException {
        SessionRecorder recorder = new SessionRecorder();
        recorder.append(logged(Vault.MACHINE_ID));
        recorder.append(logged("uptime"));
        assertNull(recorder.path());

        SessionLog log = SessionLog.start(vault, "xana@h:22");
        recorder.open(log);
        recorder.append(logged("df -P"));
        assertEquals(log.path(), recorder.path());
        recorder.close();

        assertEquals(java.util.List.of(Vault.MACHINE_ID, "uptime", "df -P"),
                SessionHistory.read(log.path(), vault).commands().stream().map(SessionHistory.Command::command)
                        .toList());
    }

    @Test
    void aSessionWithNoVaultWritesNothing() throws IOException {
        SessionRecorder recorder = new SessionRecorder();
        recorder.append(logged("uptime"));

        recorder.refuse();
        recorder.append(logged("df -P"));
        SessionLog late = SessionLog.start(vault, "xana@h:22");
        recorder.open(late);

        assertNull(recorder.path());
        assertEquals(0, SessionHistory.read(late.path(), vault).commands().size(), "a log opened too late is closed");
    }

    @Test
    void aSessionLeftBeforeItsVaultOpenedClosesTheLogItGetsAfterwards() throws IOException {
        SessionRecorder recorder = new SessionRecorder();
        recorder.append(logged("uptime"));
        recorder.close();

        SessionLog late = SessionLog.start(vault, "xana@h:22");
        recorder.open(late);
        late.append(logged("df -P"));

        assertEquals(0, SessionHistory.read(late.path(), vault).commands().size());
    }
}
