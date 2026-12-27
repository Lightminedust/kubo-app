package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.List;

/** What apt says it would do, before it is allowed to do it. */
class ForecastTest {

    @Test
    void readsWhatWouldComeLeaveAndChange() {
        Forecast forecast = Forecast.read("""
                Reading package lists...
                Building dependency tree...
                Reading state information...
                The following additional packages will be installed:
                  libpq5 postgresql-16 postgresql-common
                Suggested packages:
                  postgresql-doc
                The following packages will be REMOVED:
                  old-thing* old-settings*
                The following NEW packages will be installed:
                  libpq5 postgresql postgresql-16
                  postgresql-common
                The following packages will be upgraded:
                  libssl3t64
                1 upgraded, 4 newly installed, 2 to remove and 88 not upgraded.
                Need to get 12.4 MB/40.1 MB of archives.
                After this operation, 51.2 MB of additional disk space will be used.
                'http://archive.example.com/pool/main/p/postgresql-16/postgresql-16_16.3-1_amd64.deb' postgresql-16_16.3-1_amd64.deb 15500000 MD5Sum:00
                """);

        assertEquals(List.of("libpq5", "postgresql", "postgresql-16", "postgresql-common"), forecast.coming());
        assertEquals(List.of("old-thing", "old-settings"), forecast.leaving());
        assertEquals(List.of("libssl3t64"), forecast.newer());
        // Apt counts by thousands.
        assertEquals(new AptCost(12_400_000, 40_100_000, 51_200_000), forecast.cost());
        assertFalse(forecast.refused());
        assertFalse(forecast.nothing());
    }

    @Test
    void roomThatIsGivenBackIsLessThanNothing() {
        Forecast forecast = Forecast.read("""
                The following packages will be REMOVED:
                  documentation
                0 upgraded, 0 newly installed, 1 to remove and 0 not upgraded.
                After this operation, 1,420 kB disk space will be freed.
                """);
        assertEquals(new AptCost(0, 0, -1_420_000), forecast.cost());
    }

    @Test
    void aFormerVersionIsToldApart() {
        Forecast forecast = Forecast.read("""
                The following packages will be DOWNGRADED:
                  curl libcurl4t64
                0 upgraded, 0 newly installed, 2 downgraded, 0 to remove and 3 not upgraded.
                Need to get 0 B/612 kB of archives.
                After this operation, 0 B of additional disk space will be used.
                """);
        assertEquals(List.of("curl", "libcurl4t64"), forecast.older());
        assertEquals(new AptCost(0, 612_000, 0), forecast.cost());
    }

    @Test
    void anOrdinaryChangeClosesAndBreaksNothing() {
        Forecast forecast = leaving("cowsay linux-image-7.0.0-44-generic");
        assertEquals(List.of(), forecast.closing());
        assertEquals(List.of(), forecast.breaking("7.0.0-56-generic"), "a former kernel may leave");
    }

    @Test
    void theWayInAndTheSystemAreNamed() {
        Forecast forecast = leaving("openssh-server libc6:amd64 systemd linux-image-7.0.0-56-generic nginx");
        assertEquals(List.of("openssh-server"), forecast.closing());
        assertEquals(List.of("libc6:amd64", "systemd", "linux-image-7.0.0-56-generic"), forecast.breaking("7.0.0-56-generic"));
    }

    @Test
    void anyKernelCountsWhenTheOneThatRunsIsNotKnown() {
        assertEquals(List.of("linux-image-7.0.0-44-generic"), leaving("linux-image-7.0.0-44-generic").breaking(""));
    }

    @Test
    void aRefusalIsSaidInAptsOwnWords() {
        Forecast forecast = Forecast.read("""
                Reading package lists...
                E: Unable to locate package nosuchthing
                E: Couldn't find any package by glob 'nosuchthing'
                """);
        assertTrue(forecast.refused());
        assertEquals("Unable to locate package nosuchthing\nCouldn't find any package by glob 'nosuchthing'", forecast.problem());
        assertTrue(forecast.nothing());
    }

    @Test
    void nothingIsNoRefusal() {
        assertFalse(Forecast.read("").refused());
        assertTrue(Forecast.read(null).nothing());
    }

    private static Forecast leaving(String names) {
        return Forecast.read("The following packages will be REMOVED:\n  " + names + "\n");
    }

    @Test
    void saysWhatIsMissingRatherThanThatSomethingIs() {
        Forecast forecast = Forecast.read("""
                Reading package lists...
                Some packages could not be installed.
                The following information may help to resolve the situation:

                The following packages have unmet dependencies:
                 mtr-tiny : Depends: nobody-has-it (>= 2) but it is not installable
                            Recommends: something but it is not installable
                E: Unable to correct problems, you have held broken packages.
                """);
        assertEquals("mtr-tiny : Depends: nobody-has-it (>= 2) but it is not installable\nRecommends: something but it is not installable",
                forecast.problem());
    }
}
