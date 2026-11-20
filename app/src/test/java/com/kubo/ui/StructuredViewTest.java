package com.kubo.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StructuredViewTest {

    @Test
    void theNameSaysTheFormat() {
        assertEquals(StructuredView.Format.JSON, StructuredView.formatOf("/srv/app/package.json").orElseThrow());
        assertEquals(StructuredView.Format.JSON, StructuredView.formatOf("tsconfig.jsonc").orElseThrow());
        assertEquals(StructuredView.Format.JSONL, StructuredView.formatOf("events.ndjson").orElseThrow());
        assertEquals(StructuredView.Format.YAML, StructuredView.formatOf("docker-compose.YML").orElseThrow());
        assertEquals(StructuredView.Format.CSV, StructuredView.formatOf("orders.csv").orElseThrow());
        assertEquals(StructuredView.Format.TSV, StructuredView.formatOf("orders.tsv").orElseThrow());
        assertEquals(StructuredView.Format.KEYS, StructuredView.formatOf("/srv/app/.env").orElseThrow());
        assertEquals(StructuredView.Format.KEYS, StructuredView.formatOf(".env.production").orElseThrow());
        assertEquals(StructuredView.Format.KEYS, StructuredView.formatOf("php.ini").orElseThrow());
        assertTrue(StructuredView.formatOf("nginx.conf").isEmpty());
        assertTrue(StructuredView.formatOf("README.md").isEmpty());
        assertTrue(StructuredView.formatOf(null).isEmpty());
    }

    @Test
    void csvKeepsQuotesCommasAndLineBreaksInsideACell() {
        List<List<String>> table = StructuredView.csv("id,name,note\r\n1,\"Smith, Anna\",\"said \"\"hi\"\"\"\n"
                + "2,Tom,\"two\nlines\"\n\n", ',');
        assertEquals(3, table.size());
        assertEquals(List.of("1", "Smith, Anna", "said \"hi\""), table.get(1));
        assertEquals("two\nlines", table.get(2).get(2));
        assertEquals(';', StructuredView.delimiter("a;b;c\n1,5;2;3"));
        assertEquals(',', StructuredView.delimiter("a,b,c"));
    }

    @Test
    void settingsFilesReadAsNamesValuesSectionsAndComments() {
        List<StructuredView.Line> lines = StructuredView.keys("""
                # a comment
                [database]
                export HOST=127.0.0.1
                NAME = "shop"
                timeout: 30
                not a pair
                """);
        assertEquals(StructuredView.Line.Kind.COMMENT, lines.get(0).kind());
        assertEquals("database", lines.get(1).key());
        assertEquals("HOST", lines.get(2).key());
        assertEquals("127.0.0.1", lines.get(2).value());
        assertEquals("shop", lines.get(3).value(), "quotes around a value are not part of it");
        assertEquals("30", lines.get(4).value());
        assertEquals(StructuredView.Line.Kind.OTHER, lines.get(5).kind());
    }

    @Test
    void secretsAreRecognisedByTheirName() {
        for (String key : List.of("DB_PASSWORD", "STRIPE_SECRET_KEY", "api_token", "PRIVATE_KEY", "SESSION_COOKIE")) {
            assertTrue(StructuredView.secret(key), key);
        }
        for (String key : List.of("PORT", "NODE_ENV", "HOST", "CURRENCY")) {
            assertFalse(StructuredView.secret(key), key);
        }
    }

    @Test
    void pathsReadTheWayTheyAreWritten() {
        assertEquals(".name", StructuredView.key("name"));
        assertEquals("[\"content-type\"]", StructuredView.key("content-type"));
        assertEquals("[\"say \\\"hi\\\"\"]", StructuredView.key("say \"hi\""));
    }
}
