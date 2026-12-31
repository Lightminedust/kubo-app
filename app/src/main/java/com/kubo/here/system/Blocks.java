package com.kubo.here.system;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;

import java.io.IOException;

/** The disks and what they are cut in, told as {@code lsblk} does. */
public final class Blocks {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Blocks() {
    }

    public static ArrayNode none() {
        return MAPPER.createArrayNode();
    }

    public static int tell(Call call, ArrayNode all) throws IOException {
        if (call.args().stream().anyMatch(arg -> arg.equals("-J") || arg.equals("--json"))) {
            call.line(Bytes.in(MAPPER.writeValueAsString(MAPPER.createObjectNode().set("blockdevices", all))));
            return 0;
        }
        for (var disk : all) {
            call.line(Bytes.in(disk.path("name").asText() + " " + disk.path("size").asLong() + " disk " + disk.path("model").asText()));
            for (var part : disk.path("children")) {
                call.line(Bytes.in(part.path("name").asText() + " " + part.path("size").asLong() + " part " + part.path("mountpoint").asText("").replace("null", "")));
            }
        }
        return 0;
    }
}
