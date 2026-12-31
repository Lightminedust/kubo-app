package com.kubo.users;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The settings of an SSH server Kubo changes, a file for each. */
class SshdFilesTest {

    private static final String HEAD = "# Written by Kubo. Read before the other files, so its value wins.\n";

    @Test
    void eachSettingHasAFileThatSaysWhich() {
        Map<String, String> after = SshdFiles.with(Map.of(), Map.of("PermitRootLogin", "no"));
        assertEquals(Map.of("00-kubo-PermitRootLogin.conf", HEAD + "PermitRootLogin no\n"), after);
        assertEquals("mkdir -p /etc/ssh/sshd_config.d/ && cd /etc/ssh/sshd_config.d/ && printf '%s\\n' "
                + "'# Written by Kubo. Read before the other files, so its value wins.' 'PermitRootLogin no' > '00-kubo-PermitRootLogin.conf'"
                + " && chmod 644 '00-kubo-PermitRootLogin.conf'", SshdFiles.write(Map.of(), after));
        assertTrue(SshdFiles.write(after, Map.of()).endsWith("/ && rm -f '00-kubo-PermitRootLogin.conf'"), "and back");
    }

    @Test
    void theFileThatHeldThemAllIsTakenApart() {
        Map<String, String> before = SshdFiles.read("""
                @file /etc/ssh/sshd_config.d/00-kubo.conf
                # Written by Kubo. Read before the other files, so these values win.
                PasswordAuthentication no
                KbdInteractiveAuthentication no
                """);
        Map<String, String> after = SshdFiles.with(before, Map.of("PermitRootLogin", "prohibit-password"));
        assertEquals(Map.of("00-kubo-PasswordAuthentication.conf", HEAD + "PasswordAuthentication no\n", "00-kubo-KbdInteractiveAuthentication.conf",
                HEAD + "KbdInteractiveAuthentication no\n", "00-kubo-PermitRootLogin.conf", HEAD + "PermitRootLogin prohibit-password\n"), after);
        assertEquals(List.of("00-kubo-KbdInteractiveAuthentication.conf", "00-kubo-PasswordAuthentication.conf", "00-kubo-PermitRootLogin.conf",
                "00-kubo.conf"), SshdFiles.changed(before, after));
        assertTrue(SshdFiles.write(before, after).endsWith(" && rm -f '00-kubo.conf'"));
    }

    @Test
    void whatSomebodyWroteInItStays() {
        String mine = "PasswordAuthentication no\nX11Forwarding no\nMatch User backup\n  PasswordAuthentication yes\n";
        Map<String, String> after = SshdFiles.with(Map.of("00-kubo.conf", mine), Map.of("PasswordAuthentication", "yes"));
        assertEquals("X11Forwarding no\nMatch User backup\n  PasswordAuthentication yes\n", after.get("00-kubo.conf"));
        assertEquals(HEAD + "PasswordAuthentication yes\n", after.get("00-kubo-PasswordAuthentication.conf"));
    }

    @Test
    void onlyTheFilesThatChangeAreWritten() {
        Map<String, String> before = Map.of("00-kubo-PasswordAuthentication.conf", HEAD + "PasswordAuthentication no\n");
        String command = SshdFiles.write(before, SshdFiles.with(before, Map.of("PasswordAuthentication", "no", "PermitRootLogin", "no")));
        assertFalse(command.contains("PasswordAuthentication"));
        assertTrue(command.contains("PermitRootLogin no"));
    }

    @Test
    void theyComeBeforeThoseOfTheSystem() {
        for (String name : SshdFiles.places(List.of("PasswordAuthentication", "KbdInteractiveAuthentication", "PermitRootLogin"))) {
            assertTrue(name.compareTo("01-anything.conf") < 0 && name.compareTo("50-cloud-init.conf") < 0, name);
            assertTrue(name.compareTo(SshdFiles.ALL_IN_ONE) < 0, "and before the file of before");
        }
    }
}
