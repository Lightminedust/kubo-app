package com.kubo.logs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.vault.SealedFile;
import com.kubo.vault.Vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Objects;

/**
 * Older histories moved into the vault that holds them now: the session logs Kubo wrote in clear before they were
 * sealed, and the sessions sealed by the machine id alone before the key that signs in was part of the formula.
 *
 * <p>Only the logs of the server just reached are moved: no other vault is open. Each is sealed into a new file,
 * that file is read back and compared with the clear one, and only when both say exactly the same is the clear one
 * deleted. Anything that does not read, or does not compare, is left where it was for the next connection.
 *
 * <p>Deleting a file does not scrub the disk under it: until that space is written over, a recovery tool may still
 * find the old text. That is true of every deleted file, and nothing Kubo can change from here.
 */
public final class LegacyLogs {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private LegacyLogs() {
    }

    /**
     * @param target the server as the logs name it, such as {@code xana@203.0.113.10:22}
     * @return how many logs were sealed and deleted
     */
    public static int moveInto(Vault vault, String target, Path directory) {
        Objects.requireNonNull(vault, "vault");
        Objects.requireNonNull(target, "target");
        // Clear logs were named after their time and their server, so most files are passed over by name alone.
        String ending = "_" + fileSafe(target) + ".json";
        int moved = 0;
        try {
            for (Path file : SessionHistory.plainFiles(directory)) {
                if (file.getFileName().toString().endsWith(ending) && move(vault, target, file)) {
                    moved++;
                }
            }
        } catch (IOException unreadableFolder) {
            // Nothing moved; the next connection tries again.
        }
        return moved;
    }

    private static boolean move(Vault vault, String target, Path file) {
        Path sealed = vault.directory().resolve(SessionLog.randomName());
        try {
            JsonNode root = MAPPER.readTree(file.toFile());
            if (root == null || !root.isObject() || !target.equals(root.path("target").asText(null))) {
                return false;
            }
            SessionHistory.Session before = SessionHistory.readPlain(file);
            Instant started = instant(root.path("startedAt").asText(""));
            try (SealedFile.Writer writer = SealedFile.Writer.create(sealed, vault)) {
                writer.append(SessionLog.header(target, started));
                // Each command exactly as it was written, whatever fields the Kubo of that day kept.
                for (JsonNode command : root.path("commands")) {
                    writer.append(MAPPER.writeValueAsBytes(command));
                }
            }
            SessionHistory.Session after = SessionHistory.read(sealed, vault);
            if (!after.target().equals(before.target()) || !after.startedAt().equals(before.startedAt())
                    || !after.commands().equals(before.commands())) {
                Files.deleteIfExists(sealed);
                return false;
            }
            Files.delete(file);
            return true;
        } catch (IOException | RuntimeException failed) {
            try {
                Files.deleteIfExists(sealed);
            } catch (IOException ignored) {
                // A sealed copy nobody points to; it opens like any other session of this vault.
            }
            return false;
        }
    }

    /**
     * Moves every session sealed in one vault into another: the vault of the machine id alone, from before the key
     * that signs in was part of the formula, into the one that has it. Each session is sealed again, read back, and
     * compared; only then is the first copy deleted.
     *
     * @return how many sessions moved
     */
    public static int moveVault(Vault from, Vault to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        int moved = 0;
        try {
            for (SessionHistory.Listed listed : SessionHistory.list(from)) {
                if (reseal(from, to, listed.path())) {
                    moved++;
                }
            }
        } catch (IOException | IllegalStateException unreadable) {
            // Nothing more moves now; the next connection tries again.
        }
        try {
            // Gone once empty, so nothing on disk says there ever was a second vault.
            Files.deleteIfExists(from.directory());
        } catch (IOException stillHoldsSomething) {
            // A session that did not move stays where it is.
        }
        return moved;
    }

    private static boolean reseal(Vault from, Vault to, Path file) {
        Path sealed = to.directory().resolve(SessionLog.randomName());
        try {
            SessionHistory.Session before = SessionHistory.read(file, from);
            try (SealedFile.Writer writer = SealedFile.Writer.create(sealed, to)) {
                for (byte[] record : SealedFile.read(file, from).records()) {
                    writer.append(record);
                }
            }
            SessionHistory.Session after = SessionHistory.read(sealed, to);
            if (!after.target().equals(before.target()) || !after.startedAt().equals(before.startedAt())
                    || !after.commands().equals(before.commands())) {
                Files.deleteIfExists(sealed);
                return false;
            }
            Files.delete(file);
            return true;
        } catch (IOException | RuntimeException failed) {
            try {
                Files.deleteIfExists(sealed);
            } catch (IOException ignored) {
                // A copy nobody points to; it opens like any other session of the vault it is in.
            }
            return false;
        }
    }

    /** How a clear log's file name spelled its server. */
    static String fileSafe(String target) {
        return target.replaceAll("[^A-Za-z0-9@._-]", "_");
    }

    private static Instant instant(String text) {
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException e) {
            return Instant.EPOCH;
        }
    }
}
