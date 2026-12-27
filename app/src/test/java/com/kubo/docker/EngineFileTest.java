package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.kubo.docker.EngineCheck.Flaw;
import com.kubo.docker.EngineCheck.What;
import com.kubo.docker.EngineCommands.Now;
import com.kubo.docker.EngineCommands.Runs;
import com.kubo.model.docker.ComposeFile.Log;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EngineFileTest {

    private static final String FILE = """
            {
              "dns": ["1.1.1.1"],
              "log-driver": "json-file",
              "log-opts": {
                "max-size": "10m",
                "tag": "{{.Name}}"
              },
              "debug": false
            }
            """;

    private static List<What> flaws(String text) {
        return EngineCheck.of(EngineFile.of(text)).stream().map(Flaw::what).toList();
    }

    @Test
    void itIsRead() {
        EngineFile file = EngineFile.of(FILE);
        assertNull(file.broken());
        assertEquals(List.of("dns", "log-driver", "log-opts", "debug"), file.keys());
        assertEquals(new Log("json-file", "10m", ""), file.log());
        assertEquals(List.of("1.1.1.1"), file.list("dns"));
        assertEquals(4, file.line("log-opts"));
        assertEquals(8, file.line("debug"));
        assertTrue(file.limited());
        assertFalse(EngineFile.of("").limited());
        assertTrue(EngineFile.of("{\"log-driver\":\"journald\"}").limited());
        assertEquals(3, EngineFile.of("{\n  \"dns\": [],\n}").broken().line());
        assertEquals(List.of("dns"), EngineFile.of("{\"dns\":[],\"dns\":[\"1.1.1.1\"]}").twice());
        assertEquals(1, EngineFile.of("[]").broken().line());
    }

    @Test
    void whatIsChangedLeavesTheRestAsItIsWritten() {
        EngineFile file = EngineFile.of(FILE);
        assertEquals(FILE.replace("\"debug\": false", "\"debug\": true"), file.set("debug", BooleanNode.TRUE));
        assertEquals(FILE.replace("  \"dns\": [\"1.1.1.1\"],\n", ""), file.set("dns", null));
        assertEquals(FILE.replace(",\n  \"debug\": false", ""), file.set("debug", null));
        assertEquals(FILE.replace("\"debug\": false", "\"debug\": false,\n  \"ip\": \"127.0.0.1\""), file.set("ip", new TextNode("127.0.0.1")));
        assertEquals("{\n  \"dns\": [\"9.9.9.9\", \"1.1.1.1\"]\n}\n", EngineFile.of("").list("dns", List.of("9.9.9.9", "1.1.1.1")));
        assertEquals("{\"debug\":true, \"live-restore\": true}", EngineFile.of("{\"debug\":true}").goesOn(true));
        assertEquals("{}", EngineFile.of("{\n  \"debug\": true\n}").set("debug", null));
    }

    @Test
    void theLogKeepsItsOtherOptionsAsLongAsItIsTheSameOne() {
        assertEquals(FILE.replace("\"max-size\": \"10m\",\n    \"tag\": \"{{.Name}}\"",
                "\"tag\": \"{{.Name}}\",\n    \"max-size\": \"20m\",\n    \"max-file\": \"5\""),
                EngineFile.of(FILE).log(new Log("json-file", "20m", "5")));
        EngineFile none = EngineFile.of(EngineFile.of(FILE).log(new Log("none", "", "")));
        assertTrue(none.log().off());
        assertFalse(none.keys().contains("log-opts"));
        assertNull(EngineFile.of(EngineFile.of(FILE).log(null)).log());
        assertEquals("{\n  \"log-driver\": \"json-file\",\n  \"log-opts\": {\n    \"max-size\": \"10m\",\n    \"max-file\": \"3\"\n  }\n}\n",
                EngineFile.of("").log(new Log("json-file", "10m", "3")));
    }

    @Test
    void portsOpenAtTheSameAddressOnEveryNetwork() {
        String text = EngineFile.of("").opensAt("127.0.0.1");
        assertEquals("""
                {
                  "ip": "127.0.0.1",
                  "default-network-opts": {
                    "bridge": {
                      "com.docker.network.bridge.host_binding_ipv4": "127.0.0.1"
                    }
                  }
                }
                """, text);
        assertEquals("127.0.0.1", EngineFile.of(text).opensAt());
        assertTrue(EngineFile.of(text).opensAtOne());
        assertFalse(EngineFile.of("{\"ip\":\"127.0.0.1\"}").opensAtOne());
        assertEquals("{}", EngineFile.of(EngineFile.of(text).opensAt("")).text().strip());
    }

    @Test
    void whatIsWrongIsFoundAndPutRight() {
        assertEquals(List.of(What.BROKEN), flaws("{\"dns\":[],}"));
        assertEquals(List.of(What.NO_LOG_LIMIT), flaws(""));
        assertEquals(List.of(), flaws(FILE));
        String text = """
                {
                  "log-drvier": "local",
                  "live-restore": "yes",
                  "dns": "1.1.1.1",
                  "log-opts": {"max-size": "10m", "max-file": 3},
                  "registry-mirrors": ["mirror.example.com"],
                  "hosts": ["unix:///run/docker.sock", "tcp://0.0.0.0:2375"]
                }
                """;
        assertEquals(List.of(What.UNKNOWN, What.SHAPE, What.SHAPE, What.SHAPE, What.NO_SCHEME, What.OPEN), flaws(text));
        String right = text;
        for (Flaw flaw : EngineCheck.of(EngineFile.of(text))) {
            right = flaw.cure().apply(right);
        }
        assertEquals("""
                {
                  "live-restore": true,
                  "dns": ["1.1.1.1"],
                  "log-opts": {
                    "max-size": "10m",
                    "max-file": "3"
                  },
                  "registry-mirrors": ["https://mirror.example.com"],
                  "hosts": ["unix:///run/docker.sock"],
                  "log-driver": "local"
                }
                """, right);
        assertEquals(List.of(What.NO_DRIVER), flaws("{\"log-driver\":\"jurnald\"}"));
        assertEquals("{\"log-driver\":\"journald\"}", EngineCheck.of(EngineFile.of("{\"log-driver\":\"jurnald\"}")).get(0).cure()
                .apply("{\"log-driver\":\"jurnald\"}")
                .replace(": ", ":"));
        assertEquals(List.of(What.NO_SIZE), flaws("{\"log-opts\":{\"max-size\":\"ten\"}}"));
    }

    @Test
    void aContainerThatSaysNothingDoesWhatDockerDoes() {
        Log limited = new Log("json-file", "10m", "3");
        assertEquals(null, EngineFile.given(null, null));
        assertEquals(limited, EngineFile.given(null, limited));
        assertEquals(limited, EngineFile.given(new Log("json-file", "", ""), limited));
        assertEquals(new Log("json-file", "50m", "3"), EngineFile.given(new Log("json-file", "50m", ""), limited));
        assertEquals(new Log("none", "", ""), EngineFile.given(new Log("none", "", ""), limited));
        assertEquals(new Log("json-file", "", ""), EngineFile.given(new Log("json-file", "", ""), null));
    }

    @Test
    void containersGoOnUnlessTheirNetworkOrTheirDiskChanges() {
        EngineFile none = EngineFile.of("");
        assertTrue(EngineFile.of(FILE).gentle(none));
        assertFalse(EngineFile.of("{\"data-root\":\"/srv/docker\"}").gentle(none));
        assertFalse(none.gentle(EngineFile.of("{\"bip\":\"172.20.0.1/16\"}")));
        assertFalse(EngineFile.of("{\"dns\"}").gentle(none));
        assertTrue(EngineCommands.apply("", FILE, Optional.empty()).contains("if [ \"$SWARM\" != active ]"));
        assertFalse(EngineCommands.apply("", "{\"bip\":\"172.20.0.1/16\"}", Optional.empty()).contains("SWARM\" != active"));
        assertTrue(EngineCommands.apply("", FILE, Optional.of("1:2:3")).contains("!= '1:2:3' ]"));
    }

    @Test
    void howItRunsIsRead() {
        Now now = EngineCommands.parse("26.1.5\ttrue\tinactive\n/blog-web-1\tjson-file\t\t\tunless-stopped\n/shop-db-1\tjson-file\t10m\t3\tno\n@@end\n");
        assertEquals("26.1.5", now.version());
        assertTrue(now.goesOn());
        assertFalse(now.swarm());
        assertEquals(List.of(new Runs("blog-web-1", "json-file", "", "", true), new Runs("shop-db-1", "json-file", "10m", "3", false)), now.runs());
        assertTrue(now.runs().get(0).endless());
        assertFalse(now.runs().get(1).endless());
        assertFalse(EngineCommands.parse("").answers());
        assertFalse(EngineCommands.parse("26.1.5\ttrue\tinactive\n/blog").answers());
    }
}
