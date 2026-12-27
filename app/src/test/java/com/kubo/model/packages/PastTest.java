package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

class PastTest {

    private static boolean alone(String command) {
        return new Past(null, command, "", List.of(), "").alone();
    }

    @ParameterizedTest
    @CsvSource({"/usr/bin/unattended-upgrade, true", "/usr/bin/python3 /usr/bin/unattended-upgrade, true",
            "/usr/bin/python3 /usr/bin/unattended-upgrade --download-only, true", "unattended-upgrades, true",
            "apt-get upgrade, false"})
    void theServerDidItByItself(String command, boolean alone) {
        assertEquals(alone, alone(command));
    }

    @Test
    void somebodyWhoInstallsWhatDoesItIsNotTheServer() {
        assertEquals(false, alone("apt-get install unattended-upgrades"));
        assertEquals(false, alone("apt install -y unattended-upgrades apt-listchanges"));
    }
}
