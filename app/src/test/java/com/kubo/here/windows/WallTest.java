package com.kubo.here.windows;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What Windows is given to close a port at its hour. Nothing is written here. */
class WallTest {

    private static String of(Document task, String name) {
        return task.getElementsByTagName(name).item(0).getTextContent();
    }

    @Test
    void closesAPortAtItsHour() throws Exception {
        Document task = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(
                Wall.closing("Kubo allow tcp 5432 from 203.0.113.5", 1_794_950_000L).getBytes(StandardCharsets.UTF_8)));
        assertEquals("2026-11-17T21:13:20Z", of(task, "StartBoundary"));
        assertEquals("PT1M", of(task, "Interval"), "a computer that was off closes it once it is on");
        assertEquals("S-1-5-18", of(task, "UserId"), "nobody has to be there");
        assertEquals("Kubo closes tcp 5432 from 203.0.113.5", of(task, "Description"));
        String given = of(task, "Arguments");
        String script = new String(Base64.getDecoder().decode(given.substring(given.lastIndexOf(' ') + 1)), StandardCharsets.UTF_16LE);
        assertTrue(script.contains("-lt 1794950000) { exit }"));
        assertTrue(script.contains("-eq 'Kubo allow tcp 5432 from 203.0.113.5' -and $_.Description -eq 'kubo until 1794950000'"), "one written since for good stays");
        assertTrue(script.contains("DeleteTask('close-tcp-5432-from-203-0-113-5',0)"));
    }
}
