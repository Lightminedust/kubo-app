package com.kubo.ui.github;

import com.kubo.github.GitCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GitHubScopeWordsTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("git version", GitHubScope.words(GitCommands.VERSION));
        assertEquals("repositories", GitHubScope.words(GitCommands.find()));
        assertEquals("repository", GitHubScope.words(GitCommands.read("/srv/shop")));
        assertEquals("graph", GitHubScope.words(GitCommands.graph("/srv/shop", true)));
        assertNull(GitHubScope.words("uptime"));
    }
}
