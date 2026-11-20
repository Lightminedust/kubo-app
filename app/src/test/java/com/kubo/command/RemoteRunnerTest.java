package com.kubo.command;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RemoteRunnerTest {

    @Test
    void theJournalHoldsTheCommandAndNeverTheScript() {
        List<String> sent = new ArrayList<>();
        List<byte[]> inputs = new ArrayList<>();
        CommandService commands = new CommandService();
        List<CommandService.Logged> journal = new ArrayList<>();
        commands.addLoggedListener(journal::add);
        RemoteRunner runner = new RemoteRunner((command, input, timeout) -> {
            sent.add(command);
            inputs.add(input);
            return new CommandEntry(Instant.now(), command, false, 0, "out", "", Duration.ZERO);
        }, commands, null, CommandService.Origin.DATABASES);
        runner.reading("psql -X", "select 'secret';", false, Duration.ofSeconds(5));
        assertTrue(sent.get(0).endsWith("psql -X"), "the admin directories go on the PATH of what is sent");
        assertEquals("select 'secret';", new String(inputs.get(0), StandardCharsets.UTF_8));
        CommandService.Logged logged = journal.get(0);
        assertEquals("psql -X", logged.entry().command(), "the journal says what the screen asked");
        assertEquals(CommandService.Origin.DATABASES, logged.origin());
        assertFalse(logged.entry().output().contains("secret"));
    }

    @Test
    void rootIsRefusedWhileItIsOff() {
        RemoteRunner runner = new RemoteRunner((command, input, timeout) -> {
            throw new AssertionError("nothing may be sent");
        }, new CommandService(), null, CommandService.Origin.MACHINES);
        assertFalse(runner.elevated());
        assertThrows(IllegalStateException.class, () -> runner.asRoot("pvesh get /", Duration.ofSeconds(5)));
    }
}
