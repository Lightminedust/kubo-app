package com.kubo.connection.ssh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LinkLossTest {

    @Test
    void unansweredKeepAlivesAreASilence() {
        assertEquals(LinkLoss.Cause.SILENT, LinkLoss.classify("CONNECTION_LOST",
                "Did not receive any keep-alive response for 75 seconds"));
        assertEquals(LinkLoss.Cause.SILENT, LinkLoss.classify(null, "Read timed out"));
    }

    @Test
    void aResetIsACutNotAServerClosing() {
        assertEquals(LinkLoss.Cause.CUT, LinkLoss.classify("UNKNOWN", "Connection reset"));
        assertEquals(LinkLoss.Cause.CUT, LinkLoss.classify(null, "Connection lost: Broken pipe"));
    }

    @Test
    void whatTheServerSentIsItClosingTheSession() {
        assertEquals(LinkLoss.Cause.CLOSED, LinkLoss.classify("PROTOCOL_ERROR", "Timeout, client not responding"));
        assertEquals(LinkLoss.Cause.CLOSED, LinkLoss.classify("BY_APPLICATION", ""));
        assertEquals(LinkLoss.Cause.CLOSED, LinkLoss.classify("UNKNOWN", "Broken transport; encountered EOF"));
    }

    @Test
    void anythingElseSaysNothingOfWhere() {
        assertEquals(LinkLoss.Cause.UNKNOWN, LinkLoss.classify(null, "The connection to the server is closed"));
        assertEquals(LinkLoss.Cause.UNKNOWN, LinkLoss.classify(null, null));
    }
}
