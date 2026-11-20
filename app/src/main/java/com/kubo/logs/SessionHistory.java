package com.kubo.logs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService.Origin;
import com.kubo.vault.SealedFile;
import com.kubo.vault.Vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Reads back the session logs: the sealed ones {@link SessionLog} writes, and the ones written in clear before,
 * which are only read to be sealed in turn.
 */
public final class SessionHistory {

    /**
     * One command as the log keeps it: no output, only its size.
     */
    public record Command(Instant at, String origin, String command, int exitCode, long durationMs, long outputBytes,
                          String error, boolean asRoot, boolean typed) {

        public Command {
            Objects.requireNonNull(at, "at");
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(command, "command");
            Objects.requireNonNull(error, "error");
        }

        /** A command sent by Kubo, not as root: the shape of every log written before either was recorded. */
        public Command(Instant at, String origin, String command, int exitCode, long durationMs, long outputBytes,
                       String error) {
            this(at, origin, command, exitCode, durationMs, outputBytes, error, false, false);
        }

        public static Command of(CommandEntry entry, Origin origin) {
            return of(entry, origin, false);
        }

        public static Command of(CommandEntry entry, Origin origin, boolean typed) {
            return new Command(entry.executedAt(), origin.name(), entry.command(), entry.exitCode(),
                    entry.duration().toMillis(), SessionLog.utf8Length(entry.output()),
                    entry.error().strip(), entry.asRoot(), typed);
        }

        /**
         * Typed by a person: the flag, or the USER origin every log before the flag used for it.
         */
        public boolean byHand() {
            return typed || origin.equals("USER");
        }

        public boolean success() {
            return exitCode == 0;
        }

        public boolean ran() {
            return exitCode != CommandEntry.NOT_RUN;
        }
    }

    public record Session(Path path, String target, Instant startedAt, List<Command> commands) {

        public Session {
            commands = List.copyOf(commands);
        }
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private SessionHistory() {
    }

    /**
     * One sealed session, as the list of sessions shows it: read from its first record only.
     */
    public record Listed(Path path, String target, Instant startedAt) {
    }

    /**
     * The sessions sealed in this vault, newest first. A file that does not open with it is left out.
     */
    public static List<Listed> list(Vault vault) throws IOException {
        Path directory = vault.directory();
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        List<Path> paths;
        try (Stream<Path> listed = Files.list(directory)) {
            paths = listed.filter(path -> path.getFileName().toString().endsWith(SessionLog.SUFFIX)).toList();
        }
        List<Listed> sessions = new ArrayList<>();
        for (Path path : paths) {
            try {
                SealedFile.Contents head = SealedFile.read(path, vault, 1);
                if (head.records().isEmpty()) {
                    continue;
                }
                JsonNode header = MAPPER.readTree(head.records().getFirst());
                Instant started = instant(header.path("startedAt").asText(""));
                sessions.add(new Listed(path, header.path("target").asText("?"),
                        started == null ? Instant.EPOCH : started));
            } catch (IOException unreadable) {
                // Not one of this vault's, or broken beyond its first record: nothing to list.
            }
        }
        sessions.sort(Comparator.comparing(Listed::startedAt).reversed());
        return sessions;
    }

    /**
     * Opens a sealed session log.
     *
     * @throws SealedFile.NotThisKey when this vault did not write it
     */
    public static Session read(Path path, Vault vault) throws IOException {
        List<byte[]> records = SealedFile.read(path, vault).records();
        if (records.isEmpty()) {
            throw new IOException("Not a Kubo session log: " + path.getFileName());
        }
        JsonNode header = MAPPER.readTree(records.getFirst());
        if (header == null || !header.isObject()) {
            throw new IOException("Not a Kubo session log: " + path.getFileName());
        }
        List<Command> commands = new ArrayList<>();
        for (byte[] record : records.subList(1, records.size())) {
            Command command = command(MAPPER.readTree(record));
            if (command != null) {
                commands.add(command);
            }
        }
        Instant started = instant(header.path("startedAt").asText(""));
        return new Session(path, header.path("target").asText("?"), started == null ? Instant.EPOCH : started,
                commands);
    }

    /**
     * Logs of a folder written in clear, as Kubo wrote them before they were sealed, newest first.
     */
    public static List<Path> plainFiles(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(directory)) {
            return paths.filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing((Path path) -> path.getFileName().toString()).reversed())
                    .toList();
        }
    }

    /** Reads a log written in clear, as Kubo wrote them before they were sealed. */
    public static Session readPlain(Path path) throws IOException {
        JsonNode root = MAPPER.readTree(path.toFile());
        if (root == null || !root.isObject()) {
            throw new IOException("Not a Kubo session log: " + path.getFileName());
        }
        List<Command> commands = new ArrayList<>();
        for (JsonNode node : root.path("commands")) {
            Command command = command(node);
            if (command != null) {
                commands.add(command);
            }
        }
        Instant started = instant(root.path("startedAt").asText(""));
        return new Session(path, root.path("target").asText("?"), started == null ? Instant.EPOCH : started, commands);
    }

    /** One command of a log, sealed or not; null when it has no time. */
    private static Command command(JsonNode node) {
        Instant at = instant(node.path("at").asText(""));
        if (at == null) {
            return null;
        }
        return new Command(at, node.path("origin").asText("?"), node.path("command").asText(""),
                node.path("exitCode").asInt(CommandEntry.NOT_RUN), node.path("durationMs").asLong(0),
                node.path("outputBytes").asLong(0), node.path("error").asText(""),
                node.path("asRoot").asBoolean(false), node.path("typed").asBoolean(false));
    }

    private static Instant instant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
