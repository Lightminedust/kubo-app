package com.kubo.tools;

import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;
import com.kubo.model.tools.HelpersReport.Found;
import com.kubo.model.tools.PackageManager;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HelperServiceTest {

    private static final String DEBIAN = String.join("\n",
            "here\tgit\t/usr/bin/git\t", "here\tnode\t/usr/local/bin/node\t", "here\tdocker\t/usr/bin/docker\t",
            "manager\tapt-get\t\t", "system\tDebian GNU/Linux 13 (trixie)\t\t", "free\t12884901888\t\t",
            "from\t/usr/bin/git\tgit\t1:2.47.3-0+deb13u1", "from\t/usr/bin/docker\tdocker.io\t26.1.5+dfsg1-9+b9",
            "compose\tdocker-compose\t\t", "lists\t1766700000\t\t",
            "found\tdisks\t2\tsda sdb", "found\talone\t1\t", "found\tbases\t3\t/srv/app/shop.db",
            "found\tbans\t1\t/var/lib/fail2ban/fail2ban.sqlite3",
            "found\tguesses\t0\t", "found\tgithub\t2\t/srv/shop/.git", "found\tclones\t2\t/srv/shop/.git", "found\tsomething\t2\t/srv", "end\t1\t\t");

    @Test
    void readsWhatIsHereWithItsPackageAndItsVersion() {
        HelpersReport report = HelpersReport.read(DEBIAN);
        assertEquals("2.47.3", report.here().get(Helper.GIT).version());
        assertEquals("git", report.here().get(Helper.GIT).from());
        assertEquals("26.1.5", report.here().get(Helper.DOCKER).version());
        // One that came with no package is here all the same, and no version is made up for it.
        assertEquals("/usr/local/bin/node", report.here().get(Helper.NODE).path());
        assertEquals("", report.here().get(Helper.NODE).version());
        assertEquals(PackageManager.APT, report.manager());
        assertEquals(12L << 30, report.free());
        assertEquals(1766700000, report.lists());
        assertFalse(report.has(Helper.GH));
    }

    @Test
    void saysOnceWhyOneIsOfUseAndNeverForOneThatIsHere() {
        HelpersReport report = HelpersReport.read(DEBIAN);
        assertEquals(List.of(Found.DISKS, Found.ALONE, Found.GITHUB, Found.BASES),
                report.reasons().stream().map(HelpersReport.Reason::found).toList());
        assertEquals("sda sdb", report.reason(Helper.SMART).orElseThrow().where());
        assertTrue(report.reason(Helper.GIT).isEmpty());
    }

    @Test
    void composeIsThePackageTheServerFoundAndNoOther() {
        assertEquals("docker-compose", HelpersReport.read(DEBIAN).packageFor(Helper.COMPOSE));
        assertFalse(HelpersReport.read("manager\tapt-get\t\t").offered(Helper.COMPOSE));
        assertFalse(HelpersReport.read("manager\tapt-get\t\t\ncompose\tx; reboot\t\t").offered(Helper.COMPOSE));
    }

    @Test
    void installsSeveralTogetherAndNothingTwice() {
        HelpersReport report = HelpersReport.read(DEBIAN);
        assertEquals("DEBIAN_FRONTEND=noninteractive apt-get install -y smartmontools python3-pip python3-venv || { apt-get update && "
                + "DEBIAN_FRONTEND=noninteractive apt-get install -y smartmontools python3-pip python3-venv; }",
                HelperService.command(List.of(Helper.SMART, Helper.PIP), report).replace("python3-pip python3-venv smartmontools",
                        "smartmontools python3-pip python3-venv"));
        assertEquals("apt-get install zip gh", HelperService.said(List.of(Helper.GH, Helper.ZIP), report));
        assertEquals("apk add --no-cache nodejs npm", HelperService.command(List.of(Helper.NODE), HelpersReport.read("manager\tapk\t\t")));
        assertThrows(IllegalArgumentException.class, () -> HelperService.command(List.of(Helper.UFW), HelpersReport.read("manager\tzypper\t\t")));
        assertThrows(IllegalArgumentException.class, () -> HelperService.command(List.of(Helper.GIT), HelpersReport.read("system\tNixOS\t\t")));
    }

    /** What each one is for is chosen while Kubo runs: nothing else would tell that one of them has no French. */
    @Test
    void whatEachOneIsForHasItsFrench() throws java.io.IOException {
        java.util.Map<?, ?> french = new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                java.nio.file.Path.of("src/main/resources/com/kubo/i18n/fr.json").toFile(), java.util.Map.class);
        for (Helper helper : Helper.values()) {
            helper.uses().forEach(use -> assertTrue(french.containsKey(use.words()), use.words()));
        }
    }

    @Test
    void everyOneHasItsPlaceAndPlainNames() {
        for (Helper helper : Helper.values()) {
            assertTrue(Helper.SCREENS.contains(helper.screen()), helper.name());
            for (PackageManager manager : PackageManager.values()) {
                assertTrue(helper.packageFor(manager).matches("[A-Za-z0-9 .+-]*"), helper + " " + manager);
            }
            assertTrue(helper.binary().contains(" ") || HelperService.LOOK.lines().findFirst().orElseThrow().contains(" " + helper.binary()),
                    helper.name());
        }
        for (String screen : Helper.SCREENS) {
            assertFalse(Helper.of(screen).isEmpty(), screen);
        }
    }
}
