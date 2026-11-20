package com.kubo.logs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService.Origin;
import com.kubo.vault.SealedFile;
import com.kubo.vault.Vault;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Every command of one session, sealed into the server's {@link Vault} as it happens: one record per command, each
 * on disk once it is appended, so the file reads back whole even if Kubo stops abruptly.
 *
 * <p>The first record says which server and when; each one after it is a command:
 * <pre>
 * { "target": "...", "startedAt": "..." }
 * { "at": ..., "origin": ..., "typed": ..., "command": ..., "asRoot": ..., "exitCode": ..., ... }
 * </pre>
 * Command output is not stored — neither standard output nor standard error — only its size. Either can be large,
 * and either can carry file contents, paths or a secret a program printed while failing. What happened is still
 * recorded: the command, whether it ran as root, its exit code and how long it took.
 *
 * <p>The file's name is random: it says neither the server nor the time.
 */
public final class SessionLog implements AutoCloseable {

    /** Where logs were written in clear before they were sealed. Only read now, to move them into their vault. */
    public static final Path LEGACY_DIRECTORY = Path.of(System.getProperty("user.home"), ".kubo", "logs");

    /** The ending of a sealed session log. */
    public static final String SUFFIX = ".klog";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path path;
    private final SealedFile.Writer file;
    private boolean closed;

    SessionLog(Path path, Vault vault, String target, Instant startedAt) throws IOException {
        this.path = Objects.requireNonNull(path, "path");
        this.file = SealedFile.Writer.create(path, vault);
        try {
            file.append(header(target, startedAt));
        } catch (IOException | RuntimeException e) {
            file.close();
            throw e;
        }
    }

    /**
     * Starts a new log in the vault's folder.
     */
    public static SessionLog start(Vault vault, String target) throws IOException {
        java.nio.file.Files.createDirectories(vault.directory());
        // The server's folder and what is made in it from now on: this account's alone.
        com.kubo.vault.OwnerOnly.directory(vault.directory());
        return new SessionLog(vault.directory().resolve(randomName()), vault, target, Instant.now());
    }

    public Path path() {
        return path;
    }

    /**
     * Adds a command. Failures to write are ignored: logging must never interrupt the session.
     */
    public void append(CommandEntry entry, Origin origin) {
        append(new com.kubo.command.CommandService.Logged(entry, origin, false));
    }

    /**
     * Adds a command, saying whether a person typed it. Failures to write are ignored: logging must never
     * interrupt the session, and once the vault is closed nothing more is written.
     */
    public synchronized void append(com.kubo.command.CommandService.Logged logged) {
        if (closed) {
            return;
        }
        try {
            file.append(MAPPER.writeValueAsBytes(toJson(logged.entry(), logged.origin(), logged.typed())));
        } catch (IOException | IllegalStateException ignored) {
            // The session goes on without this entry.
        }
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            file.close();
        } catch (IOException ignored) {
            // Nothing left to release.
        }
    }

    /** A file name with nothing in it: sixteen random hexadecimal digits. */
    static String randomName() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes) + SUFFIX;
    }

    /** The first record of a session log. */
    static byte[] header(String target, Instant startedAt) throws JsonProcessingException {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("target", target);
        json.put("startedAt", startedAt.toString());
        return MAPPER.writeValueAsBytes(json);
    }

    private static Map<String, Object> toJson(CommandEntry entry, Origin origin, boolean typed) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("at", entry.executedAt().toString());
        json.put("origin", origin.name());
        json.put("typed", typed);
        json.put("command", entry.command());
        json.put("asRoot", entry.asRoot());
        json.put("exitCode", entry.exitCode());
        json.put("durationMs", entry.duration().toMillis());
        json.put("outputBytes", utf8Length(entry.output()));
        json.put("errorBytes", utf8Length(entry.error()));
        return json;
    }

    /** The size of a text in UTF-8, without making a copy of it the size of a file. */
    static long utf8Length(String text) {
        long bytes = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 0x80) {
                bytes += 1;
            } else if (c < 0x800) {
                bytes += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < text.length()
                    && Character.isLowSurrogate(text.charAt(i + 1))) {
                bytes += 4;
                i++;
            } else if (Character.isSurrogate(c)) {
                // Unpaired: the encoder writes a single '?' for it.
                bytes += 1;
            } else {
                bytes += 3;
            }
        }
        return bytes;
    }
}
