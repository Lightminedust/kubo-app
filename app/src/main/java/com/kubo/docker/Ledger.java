package com.kubo.docker;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.model.docker.Moment;
import com.kubo.vault.DeviceSeal;
import com.kubo.vault.LocalSeal;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What was done to the containers of each server from this computer: which version took the place of which, how long it took them
 * away, where the copy of their data is. Docker keeps none of it. It stays here, sealed, and nothing of it goes on the server.
 */
public final class Ledger {

    /** @param at in milliseconds */
    public record Line(long at, String what, String name, String stack, String said, long count) {
    }

    public record Document(Map<String, List<Line>> servers) {
    }

    private static final int SERVERS = 200;
    private static final int LINES = 200;
    private static final Object LOCK = new Object();
    private final Path file;
    private final LocalSeal seal;
    private final ObjectMapper mapper = new ObjectMapper();

    public Ledger(Path file, LocalSeal seal) {
        this.file = file;
        this.seal = seal;
    }

    public static Ledger standard() {
        return new Ledger(LocalSeal.HOME.resolve("docker.json"), DeviceSeal.standard());
    }

    public void note(String server, Moment moment) throws IOException {
        synchronized (LOCK) {
            Map<String, List<Line>> all = read();
            List<Line> its = new ArrayList<>(all.getOrDefault(server, List.of()));
            its.add(new Line(moment.at().toEpochMilli(), moment.what().name(), moment.name(), moment.stack(), moment.said(),
                    moment.count()));
            while (its.size() > LINES) {
                its.remove(0);
            }
            all.remove(server);
            all.put(server, its);
            while (all.size() > SERVERS) {
                all.remove(all.keySet().iterator().next());
            }
            seal.write(file, mapper.writeValueAsBytes(new Document(all)));
        }
    }

    /** What was noted of a server, the oldest first. */
    public List<Moment> of(String server) throws IOException {
        synchronized (LOCK) {
            List<Moment> told = new ArrayList<>();
            for (Line line : read().getOrDefault(server, List.of())) {
                try {
                    told.add(new Moment(Instant.ofEpochMilli(line.at()), Moment.What.valueOf(line.what()), line.name(), line.stack(),
                            line.said(), line.count()));
                } catch (IllegalArgumentException later) {
                    // Written by a later version of Kubo.
                }
            }
            return List.copyOf(told);
        }
    }

    private Map<String, List<Line>> read() throws IOException {
        byte[] content;
        try {
            content = seal.read(file);
        } catch (LocalSeal.Unavailable later) {
            throw later;
        } catch (IOException damaged) {
            return new LinkedHashMap<>();
        }
        try {
            Document read = content == null ? null : mapper.readValue(content, Document.class);
            return read == null || read.servers() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(read.servers());
        } catch (IOException unreadable) {
            return new LinkedHashMap<>();
        }
    }
}
