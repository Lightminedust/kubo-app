package com.kubo.vault;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SealedFileTest {

    @TempDir
    Path temp;

    private Vault vault;
    private Path file;

    @BeforeEach
    void open() throws IOException {
        vault = VaultTest.vault(VaultTest.MACHINE, "xana", temp);
        file = temp.resolve("session.klog");
        try (SealedFile.Writer writer = SealedFile.Writer.create(file, vault)) {
            for (String record : List.of("first", "second", "third")) {
                writer.append(record.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    private static List<String> texts(SealedFile.Contents contents) {
        return contents.records().stream().map(bytes -> new String(bytes, StandardCharsets.UTF_8)).toList();
    }

    @Test
    void recordsComeBackInTheOrderTheyWereWritten() throws IOException {
        SealedFile.Contents contents = SealedFile.read(file, vault);

        assertEquals(List.of("first", "second", "third"), texts(contents));
        assertTrue(contents.complete());
        assertEquals(List.of("first"), texts(SealedFile.read(file, vault, 1)));
    }

    @Test
    void nothingIsWrittenInClear() throws IOException {
        String raw = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);

        assertTrue(raw.startsWith("KUBOSEAL"));
        assertFalse(raw.contains("first"));
        assertFalse(raw.contains("second"));
    }

    @Test
    void aFileCutShortKeepsEverythingBeforeTheCut() throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        Files.write(file, Arrays.copyOf(bytes, bytes.length - 5));

        SealedFile.Contents contents = SealedFile.read(file, vault);

        assertEquals(List.of("first", "second"), texts(contents));
        assertFalse(contents.complete());
    }

    @Test
    void aChangedByteStopsTheReadingThere() throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length - 3] ^= 1;
        Files.write(file, bytes);

        SealedFile.Contents contents = SealedFile.read(file, vault);

        assertEquals(List.of("first", "second"), texts(contents));
        assertFalse(contents.complete());
    }

    @Test
    void recordsSwappedRoundDoNotOpen() throws IOException {
        // "first" and "third" seal to records of the same length; swapped, each sits where it was not sealed for.
        byte[] bytes = Files.readAllBytes(file);
        int header = 24;
        int recordLength = 4 + 12 + "first".length() + 16;
        int secondLength = 4 + 12 + "second".length() + 16;
        byte[] swapped = bytes.clone();
        System.arraycopy(bytes, header + recordLength + secondLength, swapped, header, recordLength);
        System.arraycopy(bytes, header, swapped, header + recordLength + secondLength, recordLength);
        Files.write(file, swapped);

        assertThrows(SealedFile.NotThisKey.class, () -> SealedFile.read(file, vault));
    }

    @Test
    void somethingElseIsNotASealedFile() throws IOException {
        Path plain = Files.writeString(temp.resolve("plain.json"), "{\"target\": \"x\"}");
        Path tiny = Files.write(temp.resolve("tiny"), new byte[]{1, 2});

        IOException refused = assertThrows(IOException.class, () -> SealedFile.read(plain, vault));
        assertFalse(refused instanceof SealedFile.NotThisKey);
        assertThrows(IOException.class, () -> SealedFile.read(tiny, vault));
    }
}
