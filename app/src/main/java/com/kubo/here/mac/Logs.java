package com.kubo.here.mac;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.here.sh.Bytes;
import com.kubo.here.system.Journal;

import java.io.BufferedReader;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** What a Mac writes of what happens to it. */
final class Logs extends Journal {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter ASKED = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSSSSSxx");
    /** It writes thousands of lines a minute, and reads them all to find the last ones. */
    private static final Duration FAR = Duration.ofMinutes(5);
    private static final Duration FAR_OF_ONE = Duration.ofHours(12);

    private final Mac mac;

    Logs(Mac mac) {
        super(mac);
        this.mac = mac;
    }

    @Override
    protected List<Line> read(Set<String> units, Set<String> tags, boolean kernel, int most, long since, long until) throws IOException, InterruptedException {
        Set<String> names = new LinkedHashSet<>();
        for (String unit : units) {
            Launchd.Job job = mac.launchd().of(unit);
            String program = job == null ? "" : job.program();
            if (!program.isEmpty()) {
                names.add(Bytes.out(program.substring(program.lastIndexOf('/') + 1)));
            }
        }
        tags.forEach(tag -> names.add(Bytes.out(tag)));
        if (kernel) {
            names.add("kernel");
        }
        if (names.isEmpty() && !(units.isEmpty() && tags.isEmpty())) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        long from = Math.max(since, (until > 0 ? until : now) - (names.isEmpty() ? FAR : FAR_OF_ONE).toMillis());
        List<String> command = new ArrayList<>(List.of("log", "show", "--style", "ndjson", "--start", ASKED.format(Instant.ofEpochMilli(from))));
        if (until > 0) {
            command.addAll(List.of("--end", ASKED.format(Instant.ofEpochMilli(until + 999))));
        }
        if (!names.isEmpty()) {
            command.addAll(List.of("--predicate", String.join(" OR ", names.stream().map(one -> "process == \"" + one.replaceAll("[\"\\\\]", "") + "\"").toList())));
        }
        Deque<Line> last = new ArrayDeque<>();
        Process program = mac.start(command.toArray(String[]::new));
        try (BufferedReader reader = program.inputReader(java.nio.charset.StandardCharsets.UTF_8)) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                Line one = line(line);
                if (one != null && one.at() >= since && (until == 0 || one.at() <= until)) {
                    last.add(one);
                    if (last.size() > most) {
                        last.removeFirst();
                    }
                }
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
            }
        } finally {
            program.destroy();
        }
        List<Line> all = new ArrayList<>(last);
        Collections.reverse(all);
        return all;
    }

    static Line line(String said) {
        if (!said.startsWith("{")) {
            return null;
        }
        try {
            JsonNode one = MAPPER.readTree(said);
            String who = one.path("processImagePath").asText("");
            String text = one.path("eventMessage").asText("");
            if (text.isBlank()) {
                return null;
            }
            return new Line(OffsetDateTime.parse(one.path("timestamp").asText(), AT).toInstant().toEpochMilli(),
                    Bytes.in(who.substring(who.lastIndexOf('/') + 1).replace(' ', '_')), one.path("processID").asText(""), Bytes.in(text.replace('\n', '\u0001')));
        } catch (IOException | java.time.DateTimeException odd) {
            return null;
        }
    }
}
