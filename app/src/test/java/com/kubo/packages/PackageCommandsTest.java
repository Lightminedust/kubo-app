package com.kubo.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.Job;
import com.kubo.model.packages.Job.Kind;
import com.kubo.model.packages.SourceDraft;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

/** What is sent to the server about its packages. */
class PackageCommandsTest {

    @ParameterizedTest
    @ValueSource(strings = {"nginx", "libstdc++6", "libc6:i386", "0ad", "linux-image-7.0.0-56-generic", "NGINX"})
    void namesOfPackages(String name) {
        assertTrue(PackageCommands.nameProblem(name).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a", "-y", "nginx; reboot", "nginx curl", "../etc", "$(id)", "nginx\nreboot", "nginx=1.0", "'x'"})
    void whatIsNoNameIsRefused(String name) {
        assertTrue(PackageCommands.nameProblem(name).isPresent());
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.words(new Job(Kind.INSTALL, List.of(name))));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.look(name, List.of()));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.hold(List.of(name), true));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.changelog(name));
    }

    @Test
    void theWordsOfEachJob() {
        assertEquals("update", PackageCommands.words(new Job(Kind.READ)));
        assertEquals("upgrade --with-new-pkgs", PackageCommands.words(new Job(Kind.UPGRADE)));
        assertEquals("full-upgrade", PackageCommands.words(new Job(Kind.ALL)));
        assertEquals("install --only-upgrade curl libcurl4t64", PackageCommands.words(new Job(Kind.ONE, List.of("curl", "libcurl4t64"))));
        assertEquals("install redis-server", PackageCommands.words(new Job(Kind.INSTALL, List.of("redis-server"))));
        assertEquals("remove --auto-remove cowsay", PackageCommands.words(new Job(Kind.REMOVE, List.of("cowsay"))));
        assertEquals("purge --auto-remove memcached", PackageCommands.words(new Job(Kind.PURGE, List.of("memcached"))));
        assertEquals("purge memcached", PackageCommands.words(new Job(Kind.SETTINGS, List.of("memcached"))), "nothing else leaves with them");
        assertEquals("autoremove", PackageCommands.words(new Job(Kind.SPARE)));
        assertEquals("install --allow-downgrades --allow-change-held-packages curl=8.5.0-2ubuntu10.1", PackageCommands.words(new Job(
                Kind.BACK, List.of("curl=8.5.0-2ubuntu10.1"))), "one that is held goes there too");
        assertEquals("install --reinstall nginx", PackageCommands.words(new Job(Kind.AGAIN, List.of("nginx"))));
        assertEquals("install --fix-broken", PackageCommands.words(new Job(Kind.REPAIR)));
    }

    @ParameterizedTest
    @EnumSource(value = Kind.class, names = {"ONE", "INSTALL", "REMOVE", "PURGE", "SETTINGS", "BACK", "AGAIN"})
    void aJobAboutNothingIsRefused(Kind kind) {
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.words(new Job(kind)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"curl", "curl=", "curl=1.0;reboot", "curl=1.0 nginx", "cu rl=1.0"})
    void aVersionThatIsNoneIsRefused(String name) {
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.words(new Job(Kind.BACK, List.of(name))));
    }

    @Test
    void aPlanDoesNothing() {
        String plan = PackageCommands.plan(new Job(Kind.UPGRADE));
        assertTrue(plan.contains("--print-uris"));
        assertTrue(plan.startsWith("LC_ALL=C "));
    }

    // What is at work apart from the connection

    @Test
    void theStepsOfAJob() {
        assertEquals("ONE curl\napt install --only-upgrade curl\nagain shop-api.service shop@paris.service\n",
                PackageCommands.steps(new Job(Kind.ONE, List.of("curl")), List.of(), List.of("shop-api.service", "shop@paris.service"),
                        false).replace("'", ""));
        assertEquals("SPARE\napt autoremove\n", PackageCommands.steps(new Job(Kind.SPARE), List.of(), List.of(), false));
    }

    @Test
    void aFormerVersionStaysOnceItIsThere() {
        assertEquals("""
                BACK curl=8.5.0-2 libcurl4t64=8.5.0-2
                apt install --allow-downgrades --allow-change-held-packages curl=8.5.0-2 libcurl4t64=8.5.0-2
                step apt-mark hold curl libcurl4t64
                again shop-api.service
                """, PackageCommands.steps(new Job(Kind.BACK, List.of("curl=8.5.0-2", "libcurl4t64=8.5.0-2")), List.of("curl", "libcurl4t64"),
                List.of("shop-api.service"), false).replace("'", ""), "nothing starts again before it is held");
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.steps(new Job(Kind.BACK, List.of("curl=1.0")),
                List.of("curl; reboot"), List.of(), false));
    }

    @Test
    void theServerStartsAgainInsteadOfItsServices() {
        assertEquals("UPGRADE\napt upgrade --with-new-pkgs\nrestart\n",
                PackageCommands.steps(new Job(Kind.UPGRADE), List.of(), List.of("shop-api.service"), true));
    }

    @Test
    void whatWasStoppedHalfWayIsFinishedFirst() {
        assertEquals("REPAIR\nstep dpkg --force-confdef --force-confold --configure -a\napt install --fix-broken\n",
                PackageCommands.steps(new Job(Kind.REPAIR), List.of(), List.of(), false));
    }

    @Test
    void onlyServices() {
        String steps = PackageCommands.steps(List.of("shop-api.service"));
        assertTrue(steps.startsWith("SERVICES shop-api.service\nagain "));
        assertFalse(steps.contains("apt"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"shop.timer", "shop", "a b.service", "x;reboot.service", "$(id).service", ".service"})
    void whatIsNoServiceIsRefused(String unit) {
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.steps(List.of(unit)));
    }

    @Test
    void whatIsFollowedGoesOnFromWhereItWas() {
        assertTrue(PackageCommands.follow(1234).startsWith("at=1234\n"));
        assertTrue(PackageCommands.follow(-5).startsWith("at=0\n"));
    }

    @Test
    void wordsThatAreLookedForStayWords() {
        String search = PackageCommands.search("lib(ssl) $(id); reboot");
        assertFalse(search.contains(" $(id)"), search);
        assertTrue(search.contains("lib\\(ssl\\)"), search);
        assertFalse(search.contains("; reboot"), search);
    }

    @Test
    void aPathIsLookedForAmongTheFilesOfWhatIsThere() {
        String search = PackageCommands.search(" /etc/nginx/it's.conf ");
        assertTrue(search.contains("echo '@@has'"), search);
        assertTrue(search.contains("dpkg-query -S"), search);
        assertFalse(search.contains("apt-cache"), "no source knows who has a file");
        assertFalse(search.contains(" /etc/nginx/it's.conf"), "it is quoted: " + search);
        // What dpkg would take as a pattern is no path.
        for (String pattern : List.of("/etc/*", "/etc/a?", "/etc/[a]", "/etc/a\\b", "/")) {
            assertEquals("true", PackageCommands.search(pattern), pattern);
        }
    }

    @Test
    void aWordMayBeACommandOfAPackageWithAnotherName() {
        String search = PackageCommands.search("dig");
        assertTrue(search.contains("command-not-found"), "the server's own list is asked first");
        assertTrue(search.contains("bind9-dnsutils"), "what is known of old is asked for by its name");
        assertTrue(search.indexOf("@@command") < search.indexOf("@@found"));
        assertFalse(PackageCommands.search("dig tools").contains("@@command"), "two words are no command");
        assertFalse(PackageCommands.search("nginx").contains("echo apt install"), "nothing is known of old about it");
    }

    // Settings

    @Test
    void oneFileThatWasPutAsideIsSettled() {
        assertEquals("rm -- /etc/shop-agent.conf.dpkg-dist",
                PackageCommands.settle("/etc/shop-agent.conf.dpkg-dist", false).replace("'", ""));
        String take = PackageCommands.settle("/etc/shop-agent.conf.dpkg-dist", true).replace("'", "");
        assertTrue(take.startsWith("chown --reference=/etc/shop-agent.conf -- /etc/shop-agent.conf.dpkg-dist"));
        assertTrue(take.contains("cp -p -- /etc/shop-agent.conf /etc/shop-agent.conf.dpkg-old"));
        assertTrue(take.endsWith("mv -- /etc/shop-agent.conf.dpkg-dist /etc/shop-agent.conf"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/etc/passwd", "/home/nell/a.dpkg-dist", "/etc/../home/a.dpkg-dist", "/etc/a\nb.dpkg-dist", ""})
    void noOtherFileIsTouched(String path) {
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.settle(path, false));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.settle(path, true));
    }

    @Test
    void theCorrectionsThatComeByThemselves() {
        assertTrue(PackageCommands.habits(true).contains("Unattended-Upgrade \"1\""));
        String on = PackageCommands.habits(true);
        assertTrue(on.contains("systemctl unmask apt-daily.timer apt-daily-upgrade.timer"), "somebody may have put them away");
        assertTrue(on.indexOf("systemctl enable") < on.indexOf("20auto-upgrades"), "nothing is written that nobody would read");
        assertTrue(PackageCommands.habits(false).contains("Unattended-Upgrade \"0\""));
        assertFalse(PackageCommands.habits(false).contains("systemctl"));
    }

    @Test
    void someStayAtTheirVersion() {
        assertEquals("apt-mark hold docker.io containerd", PackageCommands.hold(List.of("docker.io", "containerd"), true));
        assertEquals("apt-mark unhold docker.io", PackageCommands.hold(List.of("docker.io"), false));
    }

    // Sources

    @Test
    void aSourceIsSwitchedWhereItIsWritten() {
        assertTrue(PackageCommands.switchSource("/etc/apt/sources.list", 3, false).contains("3s/"));
        assertTrue(PackageCommands.switchSource("/etc/apt/sources.list.d/ubuntu.sources", 7, false).contains("Enabled: no"));
        String on = PackageCommands.switchSource("/etc/apt/sources.list.d/docker.list", 1, true);
        assertTrue(on.startsWith("sed -i ") && on.contains("1s/") && on.endsWith("'/etc/apt/sources.list.d/docker.list'"), on);
        for (String path : List.of("/etc/passwd", "/etc/apt/sources.list.d/../../shadow", "/etc/apt/sources.list.d/x;reboot", "",
                "/etc/apt/sources.listX")) {
            assertThrows(IllegalArgumentException.class, () -> PackageCommands.switchSource(path, 3, false), path);
        }
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.switchSource("/etc/apt/sources.list", 0, false));
    }

    private static SourceDraft shop(String name, String uri, String suite, String components, String key) {
        return new SourceDraft(name, uri, suite, components, "", key);
    }

    @Test
    void whatASourceIsMadeOf() {
        String sent = PackageCommands.source(shop("Shop", " https://apt.shop.example.com ", "stable", "main  contrib",
                "https://apt.shop.example.com/key.asc"));
        assertTrue(sent.startsWith("name='shop' uri='https://apt.shop.example.com' suite='stable' parts='main contrib' arch='' "
                + "key='https://apt.shop.example.com/key.asc' file='' ring='' from='' \n"), sent.lines().findFirst().orElse(""));
        // One that is only a folder has no parts.
        assertTrue(PackageCommands.source(shop("shop", "https://apt.shop.example.com", "./", "", "")).contains("suite='./' parts=''"));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.source(shop("shop", "https://apt.shop.example.com", "./", "main", "")));
        assertTrue(PackageCommands.source(new SourceDraft("alex-php", "ppa:alex/php", "noble", "main", "", "")).contains(
                "add-apt-repository -y ppa:alex/php "));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://x.example.com", "https://x.example.com stable\ndeb https://evil.example.com", "", "x", "https://x.example.com'",
            "ppa:alex/php;reboot", "ppa:alex"})
    void anAddressThatIsNoneIsRefused(String address) {
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.source(shop("shop", address, "stable", "main", "")));
    }

    @Test
    void whatIsNoSourceIsRefused() {
        String uri = "https://apt.shop.example.com";
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.source(shop("../shop", uri, "stable", "main", "")));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.source(shop("shop", uri, "sta ble", "main", "")));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.source(shop("shop", uri, "stable", "", "")));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.source(shop("shop", uri, "stable", "main", "/etc/shadow")));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.renew("/etc/passwd", "/etc/apt/keyrings/shop.asc", uri));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.renew("/etc/apt/sources.list.d/shop.list", "", uri));
    }

    @Test
    void whyASourceIsRefusedIsSaid() {
        assertEquals("", PackageCommands.sourceProblem(shop("shop", "https://apt.shop.example.com", "stable", "main", "")).orElse(""));
        assertTrue(PackageCommands.sourceProblem(shop("shop", "apt.shop.example.com", "stable", "main", "")).orElse("").contains("http"));
        assertTrue(PackageCommands.sourceProblem(shop("shop", "https://apt.shop.example.com", "", "main", "")).orElse("").contains("suite"));
        assertTrue(PackageCommands.sourceProblem(SourceDraft.EMPTY).isPresent());
    }

    @Test
    void aSourceFollowsTheSystem() {
        String sent = PackageCommands.follows("/etc/apt/sources.list.d/git-core.list", 1, "jammy", "noble");
        assertTrue(sent.lines().findFirst().orElse("").endsWith(
                "file='/etc/apt/sources.list.d/git-core.list' line='1' from='jammy' to='noble' "), sent);
        for (String bad : List.of("jammy noble", "", "../x", "a'b")) {
            assertThrows(IllegalArgumentException.class, () -> PackageCommands.follows("/etc/apt/sources.list", 1, bad, "noble"));
            assertThrows(IllegalArgumentException.class, () -> PackageCommands.follows("/etc/apt/sources.list", 1, "jammy", bad));
        }
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.follows("/etc/passwd", 1, "jammy", "noble"));
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.follows("/etc/apt/sources.list", 0, "jammy", "noble"));
    }

    @Test
    void aSourceLeavesWithItsKeyOnlyWhenNobodyElseUsesIt() {
        String file = "/etc/apt/sources.list.d/shop.list";
        assertEquals("rm -- '" + file + "'", PackageCommands.drop(file, ""));
        assertEquals("rm -- '" + file + "'", PackageCommands.drop(file, "/usr/share/keyrings/shop.gpg"), "that one is not Kubo's to delete");
        String both = PackageCommands.drop(file, "/etc/apt/keyrings/shop.gpg");
        assertTrue(both.contains("grep -rqsF -- '/etc/apt/keyrings/shop.gpg' /etc/apt/sources.list /etc/apt/sources.list.d || rm -f -- "), both);
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.drop("/etc/apt/sources.list", ""), "others are written in it");
        assertThrows(IllegalArgumentException.class, () -> PackageCommands.drop("/etc/apt/sources.list.d/../../passwd", ""));
    }

    @Test
    void theStampTakesOnlyServices() {
        assertTrue(PackageCommands.stamp(List.of("nginx.service", "x; reboot")).contains("ActiveEnterTimestampMonotonic 'nginx.service' 2>"));
        assertFalse(PackageCommands.stamp(List.of()).contains("systemctl"));
    }
}
