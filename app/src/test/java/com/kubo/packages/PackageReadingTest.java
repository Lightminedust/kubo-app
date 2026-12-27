package com.kubo.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.AptCost;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Own;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.PackageLook.From;
import com.kubo.model.packages.PackageLook.Kept;
import com.kubo.model.packages.PackageLook.Put;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Past;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.packages.Support;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Uses;
import com.kubo.model.services.Door;
import com.kubo.model.tools.PackageManager;
import com.kubo.packages.PackageReading.Found;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the server prints of its packages, read back. */
class PackageReadingTest {

    private final PackagesReport report = PackageReading.report(PackageAnswers.SERVER);

    @Test
    void theServerItself() {
        assertTrue(report.apt());
        assertEquals(Instant.ofEpochSecond(1798154068), report.machine().now());
        assertEquals(ZoneOffset.ofHours(1), report.machine().zone());
        assertEquals("Ubuntu 26.04.1 LTS", report.machine().system());
        assertEquals("7.0.0-44-generic", report.machine().kernel());
        assertEquals(7895, report.machine().up());
        assertTrue(report.machine().systemd());
        assertFalse(report.machine().working());
        assertEquals(new Support(LocalDate.of(2031, 5, 29), LocalDate.of(2036, 4, 23)), report.support());
        assertEquals(506572L << 10, report.room().of("/usr").free());
        assertEquals("/dev/sda13", report.room().of("/boot").device());
        assertEquals(227104 + 14000, report.room().kept());
        assertEquals(2, report.containers());
        assertTrue(report.kept());
    }

    @Test
    void eachPackage() {
        assertEquals(15, report.packs().size());
        Pack nginx = pack("nginx");
        assertEquals("1.28.3-2ubuntu1.14", nginx.version());
        assertEquals("small, powerful, scalable web/proxy server", nginx.about());
        assertEquals(List.of(List.of("libc6"), List.of("libssl3t64"), List.of("nginx-common"), List.of("logrotate", "cron")),
                nginx.needs());
        assertEquals(List.of("httpd", "httpd-cgi"), nginx.provides());
        assertTrue(nginx.asked());
        assertEquals(Instant.ofEpochSecond(1797000000), nginx.written());
        assertFalse(pack("nginx-common").asked());
        assertEquals(List.of(List.of("debconf", "debconf-2.0")), pack("nginx-common").needs());
        assertTrue(pack("shop-agent").local());
        assertTrue(pack("memcached").leftover());
        assertFalse(pack("memcached").here());
        assertTrue(pack("shop-broken").half());
        assertTrue(pack("shop-kept").held());
    }

    @Test
    void anotherArchitectureIsInTheName() {
        assertTrue(pack("libc6").asked());
        assertFalse(pack("libc6:i386").asked());
        assertEquals(Instant.ofEpochSecond(1796000000), pack("libc6").written());
    }

    @Test
    void whatWaits() {
        assertEquals(List.of("curl", "libcurl4t64", "nginx-common", "nginx", "linux-image-virtual"), report.plan().offers().stream()
                .map(Offer::name).toList());
        Offer curl = report.plan().offers().get(0);
        assertEquals("8.18.0-1ubuntu2.8", curl.from());
        assertEquals("8.18.0-1ubuntu2.9", curl.to());
        assertTrue(curl.security());
        assertEquals(List.of("resolute-updates", "resolute-security"), curl.suites());
        assertEquals(227104, curl.bytes(), "it was fetched before: its file says how big it is");
        assertEquals("curl", report.plan().offers().get(1).source());
        assertEquals(341000, report.plan().offers().get(1).bytes());
        assertEquals("archive.example.com", report.plan().offers().get(1).host());
        assertEquals("", curl.host(), "nobody says any more where that one came from");
        assertEquals(List.of("8.18.0-1ubuntu2"), report.former().get("curl"));
        assertEquals(List.of(new Offer("linux-image-7.0.0-56-generic", "", "7.0.0-56.56", "linux-signed", List.of(), false,
                "archive.example.com", 17093668)),
                report.plan().along());
        assertEquals(List.of("shop-kept"), report.plan().back());
        assertEquals(List.of("python3"), report.plan().deferred());
        assertEquals(List.of("cowsay"), report.plan().spare());
        assertEquals(new AptCost(380_000_000, 381_000_000, 222_000_000), report.plan().cost());
        assertEquals("", report.plan().problem());
    }

    @Test
    void theServicesOfAPackage() {
        assertEquals(Map.of("nginx-common", List.of(new Own("nginx.service", true, true)),
                "shop-agent", List.of(new Own("shop-agent.service", true, false), new Own("shop-agent@paris.service", true, false))),
                report.own());
        Door web = report.doors().get("nginx.service").get(0);
        assertEquals(443, web.port());
        assertFalse(web.near());
        assertTrue(report.doors().get("shop-api.service").get(0).near());
    }

    @Test
    void theRestOfIt() {
        assertEquals(List.of("dbus", "linux-base"), report.asked());
        assertEquals("/etc/shop-agent.conf", report.asides().get(0).used());
        assertEquals("root", report.busy().get(0).user());
        assertEquals(Instant.ofEpochSecond(1798129985), report.index());
        assertTrue(report.habits().secured());
        assertFalse(report.habits().all());
        assertEquals(Instant.parse("2026-12-25T06:16:16Z"), report.habits().next());
        assertEquals("https://apt.shop.example.com", report.sources().get(0).uri());
    }

    @Test
    void whatAptDid() {
        List<Past> history = report.history();
        assertEquals(4, history.size());
        assertEquals("nell", history.get(0).by());
        assertEquals(new Past.Step("memcached", Did.REMOVED, "1.6.38-1", "", true), history.get(0).steps().get(0));
        Past alone = history.get(1);
        assertTrue(alone.alone());
        assertEquals(new Past.Step("libssl3t64", Did.UPGRADED, "3.5.4-1ubuntu1", "3.5.5-1ubuntu1", true), alone.steps().get(0));
        assertEquals("Sub-process /usr/bin/dpkg returned an error code (1)", alone.error());
        Past nginx = history.get(2);
        assertEquals(LocalDateTime.of(2026, 12, 11, 12, 10), nginx.at());
        assertEquals("apt-get install nginx", nginx.command(), "how it was asked not to stop is no part of what was asked");
        assertEquals(List.of(new Past.Step("nginx", Did.INSTALLED, "", "1.28.3-2ubuntu1.14", true),
                new Past.Step("nginx-common", Did.INSTALLED, "", "1.28.3-2ubuntu1.14", false)), nginx.steps());
    }

    @Test
    void anotherManagerIsNamedAndNothingElseIsRead() {
        PackagesReport other = PackageReading.report("@@manager\ndnf\nyum\n@@end\n");
        assertFalse(other.apt());
        assertEquals(PackageManager.DNF, other.manager());
        assertEquals(PackageManager.NONE, PackageReading.report("@@manager\n@@end\n").manager());
    }

    @Test
    void aServerThatSaysAlmostNothing() {
        PackagesReport bare = PackageReading.report("@@now\n1798154068 nowhere\n@@support\n@@room\n@@packages\nshort line\n@@apt\n"
                + "P E: The package lists or status file could not be parsed or opened.\n@@restart\n@@end\n");
        assertEquals(ZoneOffset.UTC, bare.machine().zone());
        assertNull(bare.support());
        assertNull(bare.asked());
        assertNull(bare.index());
        assertTrue(bare.packs().isEmpty());
        assertEquals("The package lists or status file could not be parsed or opened.", bare.plan().problem());
        assertFalse(bare.habits().secured());
    }

    // Whether a new version starts its services again

    @Test
    void aServiceStartedAgainByItsPackage() {
        assertTrue(PackageReading.again("ssh.service", List.of("_dh_action=restart", "_dh_action=start",
                "invoke-rc.d --skip-systemd-native ssh $_dh_action || exit 1", "deb-systemd-invoke restart ssh.service"), List.of()));
        assertTrue(PackageReading.again("nginx.service", List.of("_dh_action=restart",
                "deb-systemd-invoke $_dh_action 'nginx.service' >/dev/null || true"), List.of()));
        assertTrue(PackageReading.again("cron.service", List.of("deb-systemd-invoke $_dh_action 'cron.service'"),
                List.of("deb-systemd-invoke stop 'cron.service'")), "it is stopped before, and started after");
    }

    @Test
    void aServiceLeftAloneByItsPackage() {
        assertFalse(PackageReading.again("dbus.service", List.of("# dbus is not restarted", "_dh_action=start",
                "deb-systemd-invoke $_dh_action 'dbus.service'"), List.of()));
        assertFalse(PackageReading.again("shop-agent.service", List.of(), List.of("if [ \"$1\" = remove ]; then",
                "deb-systemd-invoke stop 'shop-agent.service'")), "what is done when it leaves does not count");
        assertFalse(PackageReading.again("shop.service", List.of("_dh_action=restart", "deb-systemd-invoke $_dh_action 'shop-api.service'"),
                List.of()));
    }

    // Who has them in memory

    @Test
    void whatEachServiceHasInMemory() {
        Uses uses = PackageReading.uses(PackageAnswers.USES, "amd64");
        assertTrue(uses.read());
        assertEquals(Set.of("libssl3t64", "libc6", "nginx"), uses.packs().get("nginx.service"));
        assertEquals(Set.of("libssl3t64"), uses.old().get("nginx.service"));
        assertEquals(Set.of("libssl3t64", "libcurl4t64"), uses.old().get("shop-api.service"), "a former file is found by its name");
        assertFalse(uses.old().containsKey(Uses.INIT));
        assertEquals(List.of("nell"), uses.people());
        assertFalse(uses.packs().containsKey("user:1000"));
    }

    // One of them

    @Test
    void oneFromClose() {
        PackageLook look = PackageReading.look(PackageAnswers.LOOK);
        assertEquals("small, powerful, scalable web/proxy server", look.sheet().summary());
        assertEquals("https://nginx.org", look.sheet().homepage());
        assertEquals(List.of("1.28.3-2ubuntu1.16", "1.28.3-2ubuntu1.14", "1.28.3-2ubuntu1"), look.versions().stream()
                .map(PackageLook.Version::version).toList());
        assertTrue(look.versions().get(1).here());
        assertTrue(look.versions().get(1).from().isEmpty(), "no source has it any more");
        assertEquals(new From("archive.example.com", "resolute-updates"), look.from());
        assertEquals(List.of("nginx"), look.commands());
        assertEquals(List.of("/etc/nginx", "/etc/ufw/applications.d/nginx"), look.settings().stream().map(Put::path).toList());
    }

    @Test
    void whatItWroteAndWhatLeavesWithIt() {
        PackageLook look = PackageReading.look(PackageAnswers.LOOK.replace("@@end", """
                @@kept
                goes 184320 /var/log/nginx
                stays 40960 /var/www/html
                stays  /srv/shop
                something else
                @@end"""));
        assertEquals(List.of(new Kept("/var/log/nginx", 184320, true), new Kept("/var/www/html", 40960, false),
                new Kept("/srv/shop", -1, false)), look.kept(), "how big the last one is was not found out in time");
    }

    @Test
    void oneThatIsNowhere() {
        PackageLook look = PackageReading.look("@@policy\n@@show\n@@files\n@@end\n");
        assertTrue(look.sheet().isEmpty());
        assertNull(look.from());
        assertTrue(look.commands().isEmpty());
    }

    @Test
    void theClosestNamesFirst() {
        String output = """
                python3-redis - Persistent key-value database with network interface (Python 3 library)
                redis-tools - Persistent key-value database with network interface (client)
                prometheus-redis-exporter - Prometheus exporter for redis server metrics
                redis - Persistent key-value database with network interface (metapackage)
                webdis - Simple web server providing an HTTP interface to Redis
                """;
        assertEquals(List.of("redis", "redis-tools", "python3-redis", "prometheus-redis-exporter", "webdis"),
                PackageReading.found(output, "Redis").stream().map(Found::name).toList());
        assertEquals(List.of(), PackageReading.found("", "redis"));
    }

    @Test
    void whoHasAFile() {
        String output = """
                @@has
                diversion by dash from: /etc/nginx
                nginx-common, libnginx-mod-stream:amd64: /etc/nginx/modules-available
                nginx-common: /etc/nginx/nginx.conf
                """;
        assertEquals(List.of(new Found("nginx-common", "", "/etc/nginx/modules-available"),
                new Found("libnginx-mod-stream", "", "/etc/nginx/modules-available")), PackageReading.found(output, "/etc/nginx"));
        assertEquals(List.of(), PackageReading.found("@@has\n", "/etc/nothing"));
    }

    @Test
    void whoHasACommand() {
        String output = """
                @@command
                bind9-dnsutils - Clients provided with BIND 9
                knot-dnsutils - Clients provided with Knot DNS (kdig, knsupdate)
                @@found
                digikam - digital photo management application
                bind9-dnsutils - Clients provided with BIND 9
                dig2 - something that begins with it
                """;
        List<Found> found = PackageReading.found(output, "dig");
        assertEquals(List.of("knot-dnsutils", "bind9-dnsutils", "dig2", "digikam"), found.stream().map(Found::name).toList(),
                "those that have the command come first");
        assertEquals("dig", found.get(1).has());
        assertEquals("Clients provided with Knot DNS (kdig, knsupdate)", found.get(0).about());
        assertEquals("Clients provided with BIND 9", found.get(1).about());
        assertEquals("", found.get(3).has());
    }

    // Whom they come from

    private static final String KEYS = """
            @@keys
            @@missing /etc/apt/keyrings/gone.gpg
            @@keyring /etc/apt/keyrings/shop.gpg
            pub:-:4096:1:7EA0A9C3F273FCD8:1487788586:1802284586::-:::scESC::::::23::0:
            uid:-::::1487788586::F52F::Shop <shop@example.com>::::::::::0:
            @@published
            apt.shop.example.com_dists_stable_InRelease Thu, 24 Dec 2026  3:14:26 UTC
            old.example.com_dists_stable_Release Sat, 05 Jul 2025 09:00:00 +0200
            broken.example.com_dists_stable_Release soon
            @@origins
            https://apt.shop.example.com stable/main shop agent
            https://flat.example.com ./ tools
            https://nobody.example.com stable/main
            @@end
            """;

    @Test
    void whomTheyComeFrom() {
        Trust trust = PackageReading.trust(KEYS);
        assertTrue(trust.gpg());
        assertEquals(Set.of("/etc/apt/keyrings/gone.gpg"), trust.missing());
        assertEquals(LocalDate.of(2027, 2, 10), trust.keys().get(0).expires());
        assertEquals("/etc/apt/keyrings/shop.gpg", trust.keys().get(0).keyring());
        assertEquals(Map.of("apt.shop.example.com_dists_stable_InRelease", Instant.parse("2026-12-24T03:14:26Z"),
                "old.example.com_dists_stable_Release", Instant.parse("2025-07-05T07:00:00Z")), trust.published());
        assertEquals(List.of(new Trust.Origin("https://apt.shop.example.com", "stable", List.of("shop", "agent")),
                new Trust.Origin("https://flat.example.com", "./", List.of("tools"))), trust.origins(), "one that has nothing of it is left out");
        assertFalse(PackageReading.trust("@@keys\n@@nogpg\n@@end\n").gpg());
    }

    /** The images of the clouds say in a file where to go: it is that place that is shown, and not the file. */
    @Test
    void aFileThatSaysWhereToGo() {
        String mirrors = "@@mirrors\n/etc/apt/mirrors/debian.list https://deb.example.org/debian\n";
        PackagesReport read = PackageReading.report(mirrors + """
                @@now
                1798154068 +0000
                @@apt
                L curl/trixie 2.0 amd64 [upgradable from: 1.0]
                P The following packages will be upgraded:
                P   curl
                P 'mirror+file:/etc/apt/mirrors/debian.list/pool/main/c/curl/curl_2.0_amd64.deb' curl_2.0_amd64.deb 100 SHA256:0
                @@sources
                @@file /etc/apt/sources.list.d/debian.sources
                Types: deb
                URIs: mirror+file:///etc/apt/mirrors/debian.list
                Suites: trixie
                Components: main
                @@end
                """);
        assertEquals("deb.example.org", read.sources().get(0).host());
        assertEquals("deb.example.org", read.plan().offers().get(0).host());

        Trust trust = PackageReading.trust(mirrors + """
                @@published
                _etc_apt_mirrors_debian.list_dists_trixie_InRelease Thu, 24 Dec 2026 03:14:26 UTC
                @@origins
                mirror+file:/etc/apt/mirrors/debian.list trixie/main curl
                @@end
                """);
        assertEquals(Instant.parse("2026-12-24T03:14:26Z"), trust.published(read.sources().get(0)));
        assertEquals(List.of("curl"), trust.packs(read.sources().get(0)));
    }

    @Test
    void aFolderOfTheServerItself() {
        PackagesReport read = PackageReading.report("@@now\n1798154068 +0000\n@@apt\nL shop/now 2.0 amd64 [upgradable from: 1.0]\n"
                + "P 'file:/opt/shop/./shop_2.0_amd64.deb' shop_2.0_amd64.deb 100 SHA256:0\n@@end\n");
        assertEquals("/opt/shop", read.plan().offers().get(0).host());
    }

    private Pack pack(String name) {
        return report.packs().stream().filter(pack -> pack.name().equals(name)).findFirst().orElseThrow();
    }
}
