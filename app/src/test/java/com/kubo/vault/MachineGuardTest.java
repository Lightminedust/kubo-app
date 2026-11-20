package com.kubo.vault;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MachineGuardTest {

    private static final String HERE = "0f1e2d3c4b5a69788796a5b4c3d2e1f0";
    private static final String ELSEWHERE = "aa1e2d3c4b5a69788796a5b4c3d2e1f0";

    @TempDir
    Path home;

    private static MachineGuard guard(String id) {
        return MachineGuard.of((id + "\n").getBytes(StandardCharsets.US_ASCII)).orElseThrow();
    }

    @Test
    void whatThisComputerWrapsItOpensAndNoOtherDoes() throws IOException {
        String wrapped = guard(HERE).wrap("c2VjcmV0IGtleQ==".toCharArray());

        assertFalse(wrapped.contains("c2VjcmV0"));
        assertArrayEquals("c2VjcmV0IGtleQ==".toCharArray(), guard(HERE).unwrap(wrapped));
        IOException refused = assertThrows(IOException.class, () -> guard(ELSEWHERE).unwrap(wrapped));
        assertTrue(refused.getMessage().contains("another computer"), refused.getMessage());
    }

    @Test
    void aCopiedKuboFolderDoesNotOpenOnAnotherComputer() throws IOException {
        Path file = home.resolve("sessions.json");
        new DeviceSeal(home.resolve("device.key"), guard(HERE), List.of())
                .write(file, "{\"host\": \"203.0.113.42\"}".getBytes(StandardCharsets.UTF_8));

        assertArrayEquals("{\"host\": \"203.0.113.42\"}".getBytes(StandardCharsets.UTF_8),
                new DeviceSeal(home.resolve("device.key"), guard(HERE), List.of()).read(file));
        assertThrows(LocalSeal.Unavailable.class,
                () -> new DeviceSeal(home.resolve("device.key"), guard(ELSEWHERE), List.of()).read(file));
        assertEquals("{\"host\": \"203.0.113.42\"}",
                new String(new DeviceSeal(home.resolve("device.key"), guard(HERE), List.of()).read(file),
                        StandardCharsets.UTF_8), "and nothing was harmed by trying");
        assertFalse(Files.readString(home.resolve("device.key")).contains("c2Vj"));
    }

    @Test
    void onlyAMachineIdMakesAGuard() {
        assertTrue(MachineGuard.of("".getBytes(StandardCharsets.US_ASCII)).isEmpty());
        assertTrue(MachineGuard.of("not an id".getBytes(StandardCharsets.US_ASCII)).isEmpty());
    }

    @Test
    void macOsPlatformIdIsFoundInWhatIoregPrints() {
        String output = """
                +-o Root  <class IORegistryEntry, id 0x100000100, retain 31>
                  {
                    "IOPlatformSerialNumber" = "C02XXXXXXXXX"
                    "IOPlatformUUID" = "564D1E2C-8F3A-4B2D-9C1E-0A2B3C4D5E6F"
                    "IOConsoleUsers" = ()
                  }
                """;

        assertEquals("564D1E2C8F3A4B2D9C1E0A2B3C4D5E6F",
                new String(MachineGuard.fromIoreg(output), StandardCharsets.US_ASCII));
        assertTrue(MachineGuard.of(MachineGuard.fromIoreg(output)).isPresent());
        assertNull(MachineGuard.fromIoreg("nothing like it"));
    }
}
