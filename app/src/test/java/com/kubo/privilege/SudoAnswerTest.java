package com.kubo.privilege;

import com.kubo.command.CommandEntry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SudoAnswerTest {

    private static CommandEntry said(int code, String error) {
        return new CommandEntry(Instant.now(), "sudo", false, code, "", error, Duration.ZERO);
    }

    @Test
    void aWrongPasswordIsNotARefusedAccount() {
        assertEquals(SudoAnswer.ACCEPTED, SudoAnswer.of(said(0, "")));
        assertEquals(SudoAnswer.WRONG_PASSWORD, SudoAnswer.of(said(1,
                "Sorry, try again.\nsudo: no password was provided\nsudo: 1 incorrect password attempt")));
        assertEquals(SudoAnswer.NOT_ALLOWED, SudoAnswer.of(said(1, "none is not in the sudoers file.")));
        assertEquals(SudoAnswer.NOT_ALLOWED, SudoAnswer.of(said(1,
                "none is not in the sudoers file.  This incident will be reported.")));
        assertEquals(SudoAnswer.NOT_ALLOWED, SudoAnswer.of(said(1,
                "Sorry, user none is not allowed to execute '/usr/bin/true' as root on web.")));
    }

    @Test
    void noAnswerIsTheConnectionNotTheAccount() {
        assertEquals(SudoAnswer.NO_ANSWER, SudoAnswer.of(said(CommandEntry.NOT_RUN, "timed out")));
        assertEquals(SudoAnswer.NO_ANSWER, SudoAnswer.of(null));
    }

    @Test
    void anythingElseIsShownInSudosWords() {
        CommandEntry locked = said(1, "sudo: account validation failure, is your account locked?");
        assertEquals(SudoAnswer.OTHER, SudoAnswer.of(locked));
        assertEquals("account validation failure, is your account locked?", SudoAnswer.said(locked));
    }

    @Test
    void aRefusedAccountIsOfferedRootNoMore() {
        Privilege privilege = new Privilege(RootAccess.SUDO_PASSWORD);
        privilege.setPassword("secret".toCharArray());
        assertTrue(privilege.available());

        privilege.refuse();

        assertFalse(privilege.available());
        assertTrue(privilege.refused());
        assertFalse(privilege.needsPassword() && privilege.available());
    }

    @Test
    void sudoIsAskedInEnglish() {
        Privilege privilege = new Privilege(RootAccess.SUDO_PASSWORD);
        privilege.setPassword("secret".toCharArray());
        assertTrue(privilege.verifyPassword().command().startsWith("LC_ALL=C sudo "));
    }
}
