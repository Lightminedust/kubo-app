package com.kubo.files;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileSearchTest {

    @Test
    void aLineFoundKeepsItsFileItsNumberAndHidesItsSecrets() {
        FileSearch.Result read = FileSearch.parse(FileSearch.Ask.TEXT,
                "/srv/a:b/app.conf\u000012:\tlisten 80;\n/srv/.env\u00003:DB_PASSWORD=not-a-real-one\ncut", "", true);

        assertEquals(2, read.found().size());
        assertEquals("/srv/a:b/app.conf", read.found().get(0).path());
        assertEquals(12, read.found().get(0).line());
        assertEquals("listen 80;", read.found().get(0).text());
        assertFalse(read.found().get(1).text().contains("real"));
        assertFalse(read.more());
    }

    @Test
    void theHeaviestAndTheLastChanged() {
        FileSearch.Result heavy = FileSearch.parse(FileSearch.Ask.LARGEST,
                "900\t1766600000.5\t/srv/big\u0000100\t1766600001.0\t/srv/a b\nc\u0000", "", true);
        assertEquals(900, heavy.found().get(0).size());
        assertEquals("/srv/a b\nc", heavy.found().get(1).path());

        FileSearch.Result recent = FileSearch.parse(FileSearch.Ask.RECENT, "1766600000.5\t900\t/srv/big\u0000", "", true);
        assertEquals(900, recent.found().get(0).size());
        assertEquals(1766600000500L, recent.found().get(0).modified().toEpochMilli());
    }

    @Test
    void noAnswerIsNotNothingFound() {
        assertTrue(FileSearch.parse(FileSearch.Ask.TEXT, "", "", false).failed());
        assertFalse(FileSearch.parse(FileSearch.Ask.TEXT, "", "", true).failed());
    }

    @Test
    void capitalsMatterOnlyOnceOneIsTyped() {
        assertTrue(FileSearch.command(FileSearch.Ask.TEXT, "/srv", "port").startsWith("set -- text '/srv' 301 'port' -i\n"));
        assertTrue(FileSearch.command(FileSearch.Ask.TEXT, "/srv", "Port").startsWith("set -- text '/srv' 301 'Port' ''\n"));
    }
}
