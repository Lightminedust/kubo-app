package com.kubo.ui.github;

import com.kubo.github.GitCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GitHubScopeWordsTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("git's version", GitHubScope.words(GitCommands.VERSION));
        assertEquals("repositories in /srv, /var/www, /opt and the homes", GitHubScope.words(GitCommands.find()));
        assertEquals("changes, history and branches of the repository", GitHubScope.words(GitCommands.read("/srv/shop")));
        assertEquals("the history, as a graph", GitHubScope.words(GitCommands.graph("/srv/shop", true)));
        assertNull(GitHubScope.words("uptime"));
    }
}
