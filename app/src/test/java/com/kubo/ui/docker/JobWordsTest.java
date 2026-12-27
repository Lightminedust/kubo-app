package com.kubo.ui.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class JobWordsTest {

    @Test
    void anImageThatIsNotThereIsSaidInAFewWords() {
        assertEquals("there is no redis 0.0.1-nobody", JobWords.missing("error response from daemon: manifest for redis:0.0.1-nobody not found: "
                + "manifest unknown: manifest unknown"));
        assertEquals("there is no redis 0.0.1-nobody", JobWords.missing("failed to resolve reference \"docker.io/library/redis:0.0.1-nobody\": "
                + "docker.io/library/redis:0.0.1-nobody: not found"));
        assertEquals("example/nothing does not exist, or asks to sign in", JobWords.missing("error response from daemon: pull access denied for "
                + "example/nothing, repository does not exist or may require 'docker login'"));
        assertNull(JobWords.missing("dial tcp: lookup registry-1.docker.io: no such host"));
    }
}
