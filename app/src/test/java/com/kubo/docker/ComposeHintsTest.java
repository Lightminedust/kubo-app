package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Kind;
import com.kubo.model.docker.ComposeFile;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** The caret is where "|" stands in the texts. */
class ComposeHintsTest {

    private static final String SHOP = """
            services:
              api:
                image: shop/api:2
                ports:
                  - "8080:3000"
                depends_on:
                  - db
                restart: always
              db:
                image: postgres:16
                environment:
                  POSTGRES_USER: shop
              cache:
                image: redis:7
            networks:
              front:
              back:
            volumes:
              data:
            """;

    private static Ask at(String marked) {
        return at(marked, List.of("SHOP_TOKEN", "SHOP_PORT", "OTHER"));
    }

    private static Ask at(String marked, List<String> variables) {
        int caret = marked.indexOf('|');
        String text = marked.substring(0, caret) + marked.substring(caret + 1);
        // While somebody types, the file is what it was when it could be read last.
        ComposeFile file = ComposeRead.of(SHOP, Map.of());
        return ComposeHints.compose(text, caret, file, variables, image -> image.equals("redis") ? List.of("8.12-alpine", "8.12", "7.4") : null);
    }

    private static List<String> labels(Ask ask) {
        return ask.hints().stream().map(Hint::label).toList();
    }

    private static String taken(String marked, String label) {
        int caret = marked.indexOf('|');
        String text = marked.substring(0, caret) + marked.substring(caret + 1);
        Ask ask = at(marked);
        String insert = ask.hints().stream().filter(one -> one.label().equals(label)).findFirst().orElseThrow().insert();
        return (text.substring(0, ask.from()) + insert + text.substring(caret)).replace("" + Hints.CARET, "");
    }

    @Test
    void aKeyIsFoundByItsNameThenByWhatItDoes() {
        String marked = SHOP.replace("    restart: always\n", "    restart: always\n    lo|\n");
        assertEquals(List.of("logging", "logging 10m x 3", "logging none"), labels(at(marked)).subList(0, 3));
        List<String> memory = labels(at(SHOP.replace("    restart: always\n", "    restart: always\n    memory|\n")));
        assertTrue(memory.contains("mem_limit"), memory.toString());
    }

    @Test
    void whatIsThereAlreadyIsNotProposedAgain() {
        List<String> all = labels(at(SHOP.replace("    restart: always\n", "    restart: always\n    |\n")));
        assertTrue(all.contains("volumes") && all.contains("environment"), all.toString());
        for (String there : List.of("image", "ports", "depends_on", "restart")) {
            assertFalse(all.contains(there), there);
        }
        // Above and below the line.
        List<String> above = labels(at(SHOP.replace("    image: shop/api:2\n", "    |\n    image: shop/api:2\n")));
        assertFalse(above.contains("image") || above.contains("restart"), above.toString());
    }

    @Test
    void whatIsWrittenWholeCanBeRead() {
        for (String label : List.of("logging 10m x 3", "logging none")) {
            String text = taken(SHOP.replace("    restart: always\n", "    restart: always\n    lo|\n"), label);
            Object api = ((Map<?, ?>) ((Map<?, ?>) new Yaml().load(text)).get("services")).get("api");
            Map<?, ?> logging = (Map<?, ?>) ((Map<?, ?>) api).get("logging");
            assertEquals(label.endsWith("none") ? "none" : "json-file", logging.get("driver"));
        }
        String text = taken(SHOP.replace("      POSTGRES_USER: shop\n", "      POSTGRES_USER: shop\n    health|\n"), "healthcheck postgres");
        ComposeFile file = ComposeRead.of(text, Map.of());
        assertTrue(file.service("db").check().test().contains("pg_isready"));
    }

    @Test
    void theValuesOfAKey() {
        assertEquals(List.of("unless-stopped"), labels(at(SHOP.replace("restart: always", "restart: un|"))));
        Ask restart = at(SHOP.replace("restart: always", "restart: |"));
        assertTrue(restart.value());
        assertEquals("\"no\"", restart.hints().stream().filter(one -> one.label().equals("no")).findFirst().orElseThrow().insert());
        assertEquals(List.of("true", "false"), labels(at(SHOP.replace("restart: always", "privileged: |"))));
    }

    @Test
    void theNamesOfTheFile() {
        assertEquals(List.of("cache"), labels(at(SHOP.replace("      - db\n", "      - db\n      - |\n"))));
        assertEquals(List.of("front", "back"), labels(at(SHOP.replace("    restart: always\n", "    networks:\n      - |\n"))));
        assertEquals(List.of("back"), labels(at(SHOP.replace("    restart: always\n", "    networks: [front, b|]\n"))));
        String volume = taken(SHOP.replace("    environment:\n", "    volumes:\n      - |\n    environment:\n"), "data");
        assertTrue(volume.contains("- data:/var/lib/postgresql/data\n"), volume);
    }

    @Test
    void whatTheProgramOfAnImageAsksFor() {
        List<String> all = labels(at(SHOP.replace("      POSTGRES_USER: shop\n", "      POSTGRES_USER: shop\n      |\n")));
        assertEquals(List.of("POSTGRES_PASSWORD", "POSTGRES_DB"), all);
        List<Hint> ports = at(SHOP.replace("    environment:\n", "    ports:\n      - |\n    environment:\n")).hints();
        assertEquals("\"127.0.0.1:5432:5432\"", ports.get(0).insert());
        assertEquals(List.of("127.0.0.1:5432:5432", "5432:5432"), ports.stream().map(Hint::label).toList().subList(0, 2));
    }

    @Test
    void theVariablesOfTheEnvFile() {
        Ask ask = at(SHOP.replace("shop/api:2", "shop/api:${SHOP|"));
        assertEquals(List.of("SHOP_TOKEN", "SHOP_PORT"), labels(ask));
        assertEquals("${SHOP_TOKEN}", ask.hints().get(0).insert());
        assertEquals("${SHOP_TOKEN", at(SHOP.replace("shop/api:2", "shop/api:${SHOP|}")).hints().get(0).insert());
    }

    @Test
    void anImageThenItsVersions() {
        assertTrue(labels(at(SHOP.replace("image: redis:7", "image: post|"))).stream().anyMatch(one -> one.startsWith("postgres:")));
        assertEquals(List.of("8.12-alpine", "8.12"), labels(at(SHOP.replace("image: redis:7", "image: redis:8|"))));
        // Nobody asked for its versions yet.
        assertEquals("postgres", at(SHOP.replace("image: redis:7", "image: postgres:|")).image());
    }

    @Test
    void nothingInAWordNorInAComment() {
        assertNull(at(SHOP.replace("restart: always", "restart: al|ways")));
        assertNull(at(SHOP.replace("    restart: always\n", "    # res|\n")));
    }

    @Test
    void whatALineSets() {
        int at = SHOP.indexOf("restart");
        assertEquals("restart", ComposeHints.said(Book.compose(), SHOP, at + 2).key());
        assertEquals("depends_on", ComposeHints.said(Book.compose(), SHOP, SHOP.indexOf("- db") + 3).key());
        assertNull(ComposeHints.said(Book.compose(), SHOP, SHOP.indexOf("  cache") + 3));
        assertNull(ComposeHints.said(Book.compose(), "\n", 0));
    }

    @Test
    void theSettingsOfDockerItself() {
        String marked = "{\n  \"log|\n}";
        int caret = marked.indexOf('|');
        String text = marked.replace("|", "");
        Ask ask = ComposeHints.daemon(text, caret);
        assertEquals(Kind.READY, ask.hints().get(1).kind());
        String whole = text.substring(0, ask.from()) + ask.hints().get(1).insert() + text.substring(caret);
        Map<?, ?> read = new Yaml().load(whole);
        assertEquals("json-file", read.get("log-driver"));
        assertEquals("3", ((Map<?, ?>) read.get("log-opts")).get("max-file"));

        String driver = "{\n  \"log-driver\": \"l\n}";
        List<String> drivers = labels(ComposeHints.daemon(driver, driver.indexOf("\"l\n") + 2));
        assertTrue(drivers.contains("local"), drivers.toString());
    }
}
