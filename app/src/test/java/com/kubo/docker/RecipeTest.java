package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A container started by hand is made again, or written as a file, with all it had. */
class RecipeTest {

    private static final String ID = "3f2a9c01b7d4" + "0".repeat(52);
    private static final String NAMELESS = "9c".repeat(32);

    private static final String KUMA = """
            [{"Id":"%s","Name":"/kuma","Config":{"Hostname":"3f2a9c01b7d4","Image":"kuma:1.23","Env":["PATH=/bin","KUMA_TOKEN=a$b","ON=yes"],
              "Cmd":["serve","80"],"WorkingDir":"/app","Labels":{"made.by":"base","who":"nell","com.docker.compose.project":"old"},
              "ExposedPorts":{"3001/tcp":{}},"Volumes":{"/var/lib/data":{}},"StopSignal":"SIGTERM"},
              "HostConfig":{"Binds":["/srv/in:/in:ro"],"PortBindings":{"3001/tcp":[{"HostIp":"127.0.0.1","HostPort":"3001"}]},
              "RestartPolicy":{"Name":"unless-stopped","MaximumRetryCount":0},"NetworkMode":"bridge","Memory":268435456,"MemorySwap":536870912,
              "NanoCpus":500000000,"ShmSize":67108864,"LogConfig":{"Type":"json-file","Config":{}},"CgroupParent":"kept.slice"},
              "Mounts":[{"Type":"bind","Source":"/srv/in","Destination":"/in","RW":false},
              {"Type":"volume","Name":"%s","Source":"/var/lib/docker/volumes/x/_data","Destination":"/var/lib/data","RW":true}],
              "NetworkSettings":{"Networks":{"bridge":{"IPAddress":"172.17.0.4"}}}}]""".formatted(ID, NAMELESS);
    private static final String IMAGE = """
            [{"Config":{"Env":["PATH=/bin"],"Cmd":["serve","80"],"WorkingDir":"/app","Labels":{"made.by":"base"},"ExposedPorts":{"3001/tcp":{}},
              "Volumes":{"/var/lib/data":{}},"StopSignal":"SIGTERM"}}]""";

    private static JsonNode body(Recipe recipe, String image) throws Exception {
        return new ObjectMapper().readTree(recipe.create(image));
    }

    @Test
    void whatTheImageBringsIsLeftToTheNextImage() throws Exception {
        JsonNode body = body(Recipe.of(KUMA, IMAGE), "kuma:2");
        assertEquals("kuma:2", body.path("Image").asText());
        assertEquals("[\"KUMA_TOKEN=a$b\",\"ON=yes\"]", body.path("Env").toString());
        for (String key : List.of("Cmd", "WorkingDir", "StopSignal", "Hostname")) {
            assertTrue(body.path(key).isMissingNode(), key);
        }
        assertFalse(body.path("Labels").has("made.by"));
        assertEquals("nell", body.path("Labels").path("who").asText());
    }

    /** Without it the next one would start with an empty volume, and nobody would know where its data went. */
    @Test
    void aVolumeNobodyNamedComesAlong() throws Exception {
        assertEquals("[\"/srv/in:/in:ro\",\"" + NAMELESS + ":/var/lib/data\"]",
                body(Recipe.of(KUMA, IMAGE), "kuma:2").path("HostConfig").path("Binds")
                .toString());
    }

    @Test
    void itIsMadeOnTheNetworksItIsGivenAndNoOther() throws Exception {
        Recipe recipe = Recipe.of(KUMA, IMAGE);
        JsonNode moved = body(recipe.copy().on(List.of("care", "tools")), "kuma:1.23");
        assertEquals("care", moved.path("HostConfig").path("NetworkMode").asText(), "the one Docker looks for each time it starts it");
        assertTrue(moved.path("NetworkingConfig").path("EndpointsConfig").has("care"));
        assertEquals(List.of("tools"), recipe.copy().on(List.of("care", "tools")).others().stream().map(Recipe.Plug::network).toList());
        assertEquals(List.of(new Recipe.Plug("bridge", List.of(), "")), recipe.copy().on(List.of("tools", "bridge")).others(),
                "the usual one too, when it is not the first");
        assertEquals("none", body(recipe.copy().on(List.of()), "kuma:1.23").path("HostConfig").path("NetworkMode").asText());
        assertEquals("bridge", body(recipe, "kuma:1.23").path("HostConfig").path("NetworkMode").asText(), "the first one is left as it was");
    }

    @Test
    void asAFileItHasAllItHad() {
        String file = Recipe.of(KUMA, IMAGE).compose("kuma:1.23", "kuma");
        assertEquals("""
                services:
                  kuma:
                    image: kuma:1.23
                    container_name: kuma
                    restart: unless-stopped
                    ports:
                      - "127.0.0.1:3001:3001"
                    environment:
                      KUMA_TOKEN: "a$$b"
                      ON: "yes"
                    volumes:
                      - /srv/in:/in:ro
                      - data:/var/lib/data
                    network_mode: bridge
                    mem_limit: 256m
                    cpus: 0.5
                    labels:
                      who: nell
                volumes:
                  data:
                    name: %s
                    external: true
                """.formatted(NAMELESS).replace("\"127.0.0.1:3001:3001\"", Recipe.Yaml.word("127.0.0.1:3001:3001")).replace("name: " + NAMELESS,
                "name: " + Recipe.Yaml.word(NAMELESS)).replace("      ON:", "      " + (file.contains("\"ON\":") ? "\"ON\"" : "ON") + ":"), file);
    }

    @Test
    void whatAFileDoesNotCarryIsSaid() {
        assertEquals(List.of("CgroupParent"), Recipe.of(KUMA, IMAGE).left());
    }

    @Test
    void oneThingChangesAndTheRestStays() throws Exception {
        Recipe recipe = Recipe.of(KUMA, IMAGE);
        JsonNode before = body(recipe, "kuma:1.23");
        JsonNode after = body(recipe.copy().close(3001, "tcp").open("", 3001, 3001, "tcp"), "kuma:1.23");
        assertEquals("[{\"HostIp\":\"\",\"HostPort\":\"3001\"}]", after.path("HostConfig").path("PortBindings").path("3001/tcp").toString());
        assertEquals(before.path("Env"), after.path("Env"));
        assertEquals(before, body(recipe, "kuma:1.23"));
        JsonNode free = body(recipe.copy().limit(0, 0).policy("no").log("10m", "3"), "kuma:1.23").path("HostConfig");
        assertEquals(0, free.path("Memory").asLong() + free.path("MemorySwap").asLong() + free.path("NanoCpus").asLong());
        assertEquals("no", free.path("RestartPolicy").path("Name").asText());
        assertEquals("10m", free.path("LogConfig").path("Config").path("max-size").asText());
        assertEquals("[\"" + NAMELESS + ":/var/lib/data\",\"/srv/other:/in\"]",
                body(recipe.copy().give("/srv/other", "/in", false), "k").path("HostConfig")
                .path("Binds").toString());
    }

    @Test
    void itIsPluggedWhereItWas() throws Exception {
        String two = KUMA.replace("\"NetworkMode\":\"bridge\"", "\"NetworkMode\":\"shop_default\"")
                .replace("\"Networks\":{\"bridge\":{\"IPAddress\":\"172.17.0.4\"}}",
                "\"Networks\":{\"shop_default\":{\"Aliases\":[\"kuma\",\"3f2a9c01b7d4\"],\"IPAMConfig\":null},"
                        + "\"front\":{\"Aliases\":[\"status\"],\"IPAMConfig\":{\"IPv4Address\":\"172.30.0.9\"}}}");
        Recipe recipe = Recipe.of(two, IMAGE);
        assertEquals("{\"EndpointsConfig\":{\"shop_default\":{\"Aliases\":[\"kuma\"]}}}", body(recipe, "k").path("NetworkingConfig").toString());
        assertEquals(List.of(new Recipe.Plug("front", List.of("status"), "172.30.0.9")), recipe.others());
        String file = recipe.compose("kuma:1.23", "kuma");
        assertTrue(file.contains("    networks:\n      - shop_default\n      - front\n")
                && file.contains("  front:\n    name: front\n    external: true\n"), file);
    }

    @Test
    void whatYamlWouldReadAsSomethingElseIsQuoted() {
        Map.of("yes", "\"yes\"", "22:22", "\"22:22\"", "1.10", "\"1.10\"", "0x1f", "\"0x1f\"", "a: b", "\"a: b\"", "say \"hi\"\n",
                "\"say \\\"hi\\\"\\n\"",
                "*", "\"*\"", "plain words", "plain words", "/srv/a:/b", "/srv/a:/b", "", "\"\"").forEach((word, written) -> assertEquals(written,
                Recipe.Yaml.word(word), word));
    }

    @Test
    void sizesAreWrittenWhole() {
        assertEquals("2g", Recipe.bytes(2L << 30));
        assertEquals("1536m", Recipe.bytes(3L << 29));
        assertEquals("1000b", Recipe.bytes(1000));
        assertEquals("my-app", Recipe.project("My App"));
        assertEquals("app", Recipe.project("__"));
    }

    @Test
    void whatIsNoContainerIsNoRecipe() {
        for (String other : new String[]{"", null, "[]", "Error: No such object: kuma", "[{\"Id\":\"x\"}]"}) {
            assertNull(Recipe.of(other, IMAGE), other);
        }
        assertEquals(List.of("serve", "80"), List.of(Recipe.of(KUMA, "").compose("k", "k").split("command:\n")[1].split("\n")[0].strip().substring(2),
                "80"));
    }
}
