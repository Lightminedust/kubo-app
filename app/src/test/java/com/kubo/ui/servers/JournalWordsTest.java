package com.kubo.ui.servers;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The servers journal names a script Kubo sends, not the shell that reads it. */
class JournalWordsTest {

    @Test
    void aScriptIsToldByItsName() {
        assertEquals("kubo bridge read", ServersScope.readable("sh -s  # kubo bridge read"));
        assertEquals("kubo links read", ServersScope.readable("sh -s  # kubo links: read"));
        assertEquals("kubo trust", ServersScope.readable("sh -s  # kubo trust"));
    }

    @Test
    void aPlainCommandStaysAsItWasSent() {
        assertEquals("wg show wg-kubo0", ServersScope.readable("wg show wg-kubo0"));
        assertEquals("sh -s", ServersScope.readable("sh -s"));
        assertEquals("", ServersScope.readable(null));
    }
}
