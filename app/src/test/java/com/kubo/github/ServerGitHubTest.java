package com.kubo.github;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ServerGitHubTest {

    @Test
    void whoIsSignedInIsReadFromOldAndNewAnswers() {
        ServerGitHub.State now = ServerGitHub.parse("""
                github.com
                  ✓ Logged in to github.com account nadia-acme (/home/deploy/.config/gh/hosts.yml)
                  - Active account: true
                  - Git operations protocol: https
                @@helper

                !/usr/bin/gh auth git-credential
                """);
        assertEquals(new ServerGitHub.State(true, "nadia-acme", false, true), now);
        assertTrue(now.in());
        ServerGitHub.State before = ServerGitHub.parse("""
                github.com
                  ✓ Logged in to github.com as nadia-acme (/home/deploy/.config/gh/hosts.yml)
                @@helper
                """);
        assertTrue(before.in());
        assertFalse(before.git());
    }

    @Test
    void nobodyAnExpiredAccountAndNoGhAreToldApart() {
        ServerGitHub.State nobody = ServerGitHub.parse("You are not logged into any GitHub hosts. To log in, run: gh auth login\n@@helper\n");
        assertTrue(nobody.installed());
        assertFalse(nobody.in());
        assertFalse(nobody.expired());
        ServerGitHub.State expired = ServerGitHub.parse("""
                github.com
                  X Failed to log in to github.com account nadia-acme (/home/deploy/.config/gh/hosts.yml)
                  - The token in /home/deploy/.config/gh/hosts.yml is invalid.
                @@helper
                """);
        assertTrue(expired.expired());
        assertFalse(expired.in());
        assertEquals("nadia-acme", expired.login());
        ServerGitHub.State two = ServerGitHub.parse("""
                github.com
                  ✓ Logged in to github.com account nadia-home (/home/deploy/.config/gh/hosts.yml)
                  - Active account: false
                  ✓ Logged in to github.com account nadia-acme (/home/deploy/.config/gh/hosts.yml)
                  - Active account: true
                @@helper
                """);
        assertEquals("nadia-acme", two.login(), "git goes through the active one");
        assertTrue(two.in());
        assertFalse(ServerGitHub.parse("@@none\n").installed());
        assertFalse(ServerGitHub.parse(null).installed());
    }

    @Test
    void onlyTheLineOfTheCodeGivesACode() {
        assertEquals(Optional.of("1A2B-3C4D"), ServerGitHub.code("! First copy your one-time code: 1A2B-3C4D"));
        assertEquals(Optional.empty(), ServerGitHub.code("Open this URL: https://github.com/login/device"));
        assertEquals(Optional.empty(), ServerGitHub.code("request ABCD-1234 failed"));
        assertEquals(Optional.empty(), ServerGitHub.code(null));
    }

    @Test
    void noTokenIsAskedFor() {
        for (String command : new String[]{ServerGitHub.STATE, ServerGitHub.SIGN_IN, ServerGitHub.SIGN_OUT}) {
            assertFalse(command.contains("--with-token"), command);
            assertFalse(command.contains("--show-token"), command);
        }
    }
}
