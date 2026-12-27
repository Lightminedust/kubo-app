package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.files.ShellQuote;
import com.kubo.model.services.Action;
import com.kubo.model.services.BootState;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.Standing;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

/** What is asked of systemd, and what a service is said to be at from the two things it answers. */
class ServiceCommandsTest {

    private static ServiceUnit unit(String active, String sub, BootState boot) {
        return ServiceUnit.of("shop-api.service", "", "loaded", active, sub).withBoot(boot);
    }

    @Test
    @DisplayName("only a disabled unit fails to come back: static and indirect ones are pulled in by others")
    void onlyDisabledFailsToReturn() {
        assertTrue(BootState.ENABLED.returnsAfterReboot());
        assertTrue(BootState.STATIC.returnsAfterReboot());
        assertTrue(BootState.INDIRECT.returnsAfterReboot());
        assertFalse(BootState.DISABLED.returnsAfterReboot());
    }

    @Test
    @DisplayName("what runs now and what will run after a reboot are read together")
    void theTwoReadingsATerminalKeepsApart() {
        assertEquals(Standing.RUNNING, unit("active", "running", BootState.ENABLED).standing());
        assertEquals(Standing.WILL_NOT_RETURN, unit("active", "running", BootState.DISABLED).standing());
        assertEquals(Standing.RUNNING, unit("active", "running", BootState.INDIRECT).standing(), "a socket starts it");
        assertEquals(Standing.NOT_RUNNING, unit("inactive", "dead", BootState.ENABLED).standing());
        assertEquals(Standing.IDLE, unit("inactive", "dead", BootState.DISABLED).standing());
    }

    @Test
    @DisplayName("a one-shot task that has finished is not called out, though it is enabled and idle")
    void finishedOneShotsAreNotAnAlarm() {
        assertEquals(Standing.IDLE, unit("active", "exited", BootState.ENABLED).standing());
        assertEquals(Standing.IDLE, unit("inactive", "dead", BootState.ENABLED).withType("oneshot").standing());
    }

    @Test
    @DisplayName("a failure is a failure, whichever of the two columns systemd puts it in")
    void failuresAreFound() {
        assertEquals(Standing.FAILED, unit("failed", "failed", BootState.ENABLED).standing());
        assertEquals(Standing.FAILED, unit("active", "failed", BootState.ENABLED).standing());
    }

    @Test
    @DisplayName("a unit name reaches the shell quoted, never as something it could be read as")
    void unitNamesAreQuoted() {
        String name = "a'b; rm -rf /";
        for (String command : List.of(ServiceCommands.act(Action.RESTART, name), ServiceCommands.act(Action.START, name, true,
                true, null), ServiceCommands.journal(name, 200, 0, 0, 5), ServiceCommands.journalSaid(name, 200, 0, 0))) {
            assertFalse(command.contains("; rm -rf / "), command);
            assertTrue(command.contains(ShellQuote.quote(name)), command);
        }
        assertThrows(IllegalArgumentException.class, () -> ServiceReading.look(name, null, false));
        assertThrows(IllegalArgumentException.class, () -> ServiceCommands.dropInFile(name));
    }

    @Test
    @DisplayName("a service whose settings are wrong is left as it is")
    void itsSettingsAreLookedAtFirst() {
        String command = ServiceCommands.act(Action.RELOAD, "nginx.service", false, false, ServiceSettings.check("nginx.service"));

        assertTrue(command.indexOf("nginx -t") < command.indexOf("systemctl reload"), command);
        assertTrue(command.contains("exit " + ServiceCommands.WRONG), command);
        assertEquals("LC_ALL=C systemctl reload 'nginx.service'", ServiceCommands.act(Action.RELOAD, "nginx.service", false,
                false, null), "asked to go without, nothing is looked at");
    }

    @Test
    @DisplayName("what has to be done before a start is done with it")
    void whatComesBeforeAStart() {
        String command = ServiceCommands.said(Action.START, "shop-api.service", true, true);

        assertTrue(command.startsWith("LC_ALL=C systemctl daemon-reload && "), command);
        assertTrue(command.indexOf("reset-failed") < command.indexOf("systemctl start"), command);
    }
}
