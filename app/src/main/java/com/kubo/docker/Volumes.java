package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The volumes Kubo filled with a copy of another one, or of a folder. */
public final class Volumes {

    /**
     * @param copy   what the copy is called
     * @param of     the volume or the folder it was made from
     * @param at     when, null when it does not say
     * @param before the version it was made ahead of, empty when it was asked for by itself
     * @param box    the container it was made for
     */
    public record Kept(String copy, String of, Instant at, String before, String box) {
    }

    static final String READ = "docker volume ls -q --filter label=kubo.copy | xargs -r docker volume inspect --format "
            + "'{\"name\":{{json .Name}},\"labels\":{{json .Labels}}}'";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Volumes() {
    }

    /** The last made first. */
    static List<Kept> parse(String output) {
        List<Kept> all = new ArrayList<>();
        for (String line : output.split("\n")) {
            if (!line.startsWith("{")) {
                continue;
            }
            try {
                JsonNode one = MAPPER.readTree(line);
                JsonNode labels = one.path("labels");
                long at = labels.path("kubo.at").asLong(0);
                all.add(new Kept(one.path("name").asText(""), labels.path("kubo.copy").asText(""), at == 0 ? null : Instant.ofEpochSecond(at),
                        labels.path("kubo.before").asText(""), labels.path("kubo.of").asText("")));
            } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
                // A warning of Docker's.
            }
        }
        all.sort(Comparator.comparing(Kept::at, Comparator.nullsFirst(Comparator.naturalOrder())).reversed());
        return all;
    }
}
