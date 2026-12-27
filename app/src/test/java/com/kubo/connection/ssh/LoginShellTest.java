package com.kubo.connection.ssh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LoginShellTest {

    /** What each of them really answered. */
    @Test
    void aShellIsKnownByItsAnswer() {
        assertEquals(LoginShell.SH, LoginShell.of("bash \n", ""));
        assertEquals(LoginShell.SH, LoginShell.of("sh \n", ""));
        assertEquals(LoginShell.ZSH, LoginShell.of("zsh \n", ""));
        assertEquals(LoginShell.ZSH, LoginShell.of("/usr/bin/zsh \n", ""));
        assertEquals(LoginShell.FISH, LoginShell.of(" 4.0.2\n", ""));
        assertEquals(LoginShell.FISH, LoginShell.of("", "fish: $0 is not the current shell.\n"));
        assertEquals(LoginShell.CSH, LoginShell.of("", "FISH_VERSION: Undefined variable.\n"));
    }

    @Test
    void whatAStartFileSaysIsNotTheAnswer() {
        assertEquals(LoginShell.ZSH, LoginShell.of("welcome to shop-1\n\nzsh \n", ""));
        assertEquals(LoginShell.SH, LoginShell.of("zsh is better\nbash \n", ""));
        assertEquals(LoginShell.FISH, LoginShell.of("hello\n 3.7.0\n", ""));
    }

    @Test
    void anAnswerNobodyKnowsChangesNothing() {
        assertEquals(LoginShell.SH, LoginShell.of("", ""));
        assertEquals(LoginShell.SH, LoginShell.of("This account is currently not available.\n", ""));
    }

    @Test
    void theCommandReachesShAsItWasWritten() {
        String command = "for f in /etc/*.d; do\n  printf '%s\\n' \"it's $f\"\ndone";

        assertEquals(command, LoginShell.SH.hand(command));
        assertEquals("exec /bin/sh -c 'for f in /etc/*.d; do\n  printf '\\''%s\\n'\\'' \"it'\\''s $f\"\ndone'",
                LoginShell.ZSH.hand(command));
        assertEquals("exec /bin/sh -c 'for f in /etc/*.d; do\n  printf \\'%s\\\\n\\' \"it\\'s $f\"\ndone'",
                LoginShell.FISH.hand(command));
        assertEquals("exec /bin/sh -c 'eval \"$(echo dHJ1ZTsgZmFsc2U= | base64 -d)\"'", LoginShell.CSH.hand("true; false"));
    }
}
