package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.Vendors.Vendor;
import com.kubo.packages.PackageCommands;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Optional;

/** The programs their authors publish on their own, and the commands that have another name than their package. */
class VendorsTest {

    @ParameterizedTest
    @CsvSource({"ubuntu,noble", "debian,trixie"})
    void eachOfThemCanBeWrittenAsItIs(String id, String code) {
        List<Vendor> vendors = Vendors.of(id, code);
        assertTrue(vendors.size() > 8);
        for (Vendor vendor : vendors) {
            assertEquals(Optional.empty(), PackageCommands.sourceProblem(vendor.source()), vendor.name());
            assertTrue(vendor.source().uri().startsWith("https://"), vendor.name());
            assertTrue(vendor.source().key().startsWith("https://"), "nothing is taken from it unsigned: " + vendor.name());
            assertFalse(vendor.packs().isEmpty(), vendor.name());
            vendor.packs().forEach(pack -> assertEquals(Optional.empty(), PackageCommands.nameProblem(pack)));
        }
        assertEquals(vendors.size(), vendors.stream().map(Vendor::name).distinct().count(), "each is picked by its name");
    }

    @Test
    void theyBuildForTwoSystems() {
        assertTrue(Vendors.of("raspbian", "bookworm").isEmpty());
        assertTrue(Vendors.of("ubuntu", "").isEmpty());
        assertTrue(vendor("docker", "debian", "trixie").source().uri().endsWith("/debian"));
        assertEquals("trixie", vendor("docker", "debian", "trixie").source().suite());
    }

    @Test
    void whatIsTypedFindsThem() {
        Vendor docker = vendor("docker", "ubuntu", "noble");
        assertTrue(docker.speaksOf("Dock"));
        assertTrue(docker.speaksOf("containerd"));
        assertTrue(docker.speaksOf("compose"));
        assertFalse(docker.speaksOf("d"), "one letter is about nothing");
        assertFalse(docker.speaksOf("nginx"));
        assertEquals("download.docker.com", docker.host());
    }

    @Test
    void oneThatIsThereAlreadyIsNotOfferedAgain() {
        Vendor docker = vendor("docker", "ubuntu", "noble");
        assertTrue(Vendors.known(docker, AptSource.parse("@@file /etc/apt/sources.list.d/docker.list\n"
                + "deb [arch=amd64] https://download.docker.com/linux/ubuntu/ noble stable\n")));
        assertFalse(Vendors.known(docker, AptSource.parse("@@file /etc/apt/sources.list.d/docker.list\n"
                + "# deb [arch=amd64] https://download.docker.com/linux/ubuntu noble stable\n")), "it is switched off");
        assertFalse(Vendors.known(docker, List.of()));
    }

    @ParameterizedTest
    @CsvSource({"dig,bind9-dnsutils", "ifconfig,net-tools", "PSQL,postgresql-client", "crontab,cron", "' make ',build-essential"})
    void aCommandThatHasAnotherNameThanItsPackage(String command, String pack) {
        assertEquals(pack, Commands.packageOf(command));
        assertEquals(Optional.empty(), PackageCommands.nameProblem(pack));
    }

    @Test
    void oneThatHasTheSameNameNeedsNoList() {
        assertEquals("", Commands.packageOf("nginx"));
    }

    private static Vendor vendor(String name, String id, String code) {
        return Vendors.of(id, code).stream().filter(vendor -> vendor.name().equals(name)).findFirst().orElseThrow();
    }
}
