package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.AptProgress.Phase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** How far apt is, from what it writes. */
class AptProgressTest {

    private AptProgress progress;

    @BeforeEach
    void start() {
        progress = new AptProgress();
    }

    @Test
    void nothingIsKnownBeforeItSpeaks() {
        assertEquals(Phase.ASKING, progress.phase());
        assertTrue(progress.share() < 0);
        say("", "   ");
        assertEquals(Phase.ASKING, progress.phase());
    }

    @Test
    void anotherOneThatHoldsThePackagesIsNamed() {
        say("Waiting for cache lock: Could not get lock /var/lib/dpkg/lock-frontend. It is held by process 4242 (unattended-upgr)");
        assertEquals(Phase.WAITING, progress.phase());
        assertEquals("unattended-upgr", progress.holder());
        say("Reading package lists...");
        assertEquals(Phase.READING, progress.phase());
    }

    @Test
    void whatIsFetched() {
        say("Get:1 http://archive.example.com/ubuntu noble-updates/main amd64 curl amd64 8.5.0-2ubuntu10.6 [227 kB]",
                "dlstatus:3:12.5:Retrieving file 3 of 40 (6 MB/s 8s remaining)");
        assertEquals(Phase.FETCHING, progress.phase());
        assertEquals(0.125, progress.share(), 1e-9);
        assertEquals(3, progress.file());
        assertEquals(40, progress.files());
        assertEquals("6 MB/s", progress.speed());
        assertEquals(Map.of("archive.example.com", true), progress.hosts());
    }

    @Test
    void aPlaceThatDoesNotAnswerIsTold() {
        say("Hit:1 http://archive.example.com/ubuntu noble InRelease", "Err:2 https://apt.shop.example.com stable InRelease");
        assertEquals(Map.of("archive.example.com", true, "apt.shop.example.com", false), progress.hosts());
    }

    @Test
    void eachPackageOneByOne() {
        say("pmstatus:dpkg-exec:0.0:Running dpkg", "pmstatus:libssl3t64:amd64:10.5:Preparing libssl3t64 (amd64)",
                "pmstatus:libssl3t64:20.0:Unpacking libssl3t64 (amd64)", "pmstatus:curl:35.7:Unpacking curl (amd64)",
                "pmstatus:libssl3t64:60:Installed libssl3t64 (amd64)");
        assertEquals(Phase.INSTALLING, progress.phase());
        assertEquals(0.6, progress.share(), 1e-9);
        assertEquals("libssl3t64", progress.about());
        assertTrue(progress.ready("libssl3t64"));
        assertTrue(progress.opened("curl"));
        assertFalse(progress.ready("curl"));
        assertEquals(Set.of("libssl3t64"), progress.ready());
    }

    @Test
    void theServicesAfterIt() {
        say("@again shop-api.service");
        assertEquals(Phase.SERVICES, progress.phase());
        assertEquals("shop-api.service", progress.starting());
        say("@up shop-api.service", "@again shop-mail.service", "@down shop-mail.service");
        assertEquals("", progress.starting());
        assertEquals(Map.of("shop-api.service", true, "shop-mail.service", false), progress.services());
        progress.finish(true);
        assertEquals(Phase.DONE, progress.phase());
        assertEquals(1, progress.share());
    }

    @Test
    void theServerItself() {
        say("@server");
        progress.finish(true);
        assertEquals(Phase.SERVER, progress.phase());
    }

    @Test
    void whatCouldNotBeSetUpSaysWhyItself() {
        say("Setting up shop-broken (1.0) ...", "pmstatus:shop-broken:60:Configuring shop-broken (all)", "/srv/shop is missing",
                "dpkg: error processing package shop-broken (--configure):",
                " installed shop-broken package post-installation script subprocess returned error exit status 3",
                "pmerror:shop-broken:75.0:installed shop-broken package post-installation script subprocess returned error exit status 3",
                "E: Sub-process /usr/bin/dpkg returned an error code (1)");
        progress.finish(false);
        assertEquals(Phase.FAILED, progress.phase());
        assertEquals(Map.of("shop-broken", "/srv/shop is missing"), progress.stuck());
        assertEquals(List.of(), progress.problems(), "what dpkg says after it adds nothing");
    }

    @Test
    void whatFailsWithoutAWordIsToldByDpkg() {
        say("Setting up shop-broken (1.0) ...", "dpkg: error processing package shop-broken (--configure):",
                "pmerror:shop-broken:75.0:installed shop-broken package post-installation script subprocess returned error exit status 3");
        assertEquals(Map.of("shop-broken", "installed shop-broken package post-installation script subprocess returned error exit status 3"),
                progress.stuck());
    }

    @Test
    void whatAptFindsWrongIsKeptOnce() {
        say("E: Unable to fetch some archives", "E: Unable to fetch some archives");
        assertEquals(List.of("Unable to fetch some archives"), progress.problems());
    }

    @Test
    void whatIsForPeopleIsKept() {
        say("Setting up curl (8.5.0-2ubuntu10.6) ...", "pmstatus:curl:90:Configuring curl (amd64)");
        assertEquals(List.of("Setting up curl (8.5.0-2ubuntu10.6) ..."), progress.lines());
    }

    private void say(String... lines) {
        List.of(lines).forEach(progress::accept);
    }
}
