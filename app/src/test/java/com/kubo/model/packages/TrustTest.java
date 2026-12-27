package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.Trust.Origin;
import com.kubo.model.packages.Trust.Trouble;
import com.kubo.model.tools.PackageManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What is wrong with the places the packages come from, and with nothing else. */
class TrustTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:00:00Z");
    private static final String RING = "/etc/apt/keyrings/shop.gpg";
    private static final String SHOP = "deb [signed-by=" + RING + "] https://apt.shop.example.com stable main";
    private static final String LIST = "apt.shop.example.com_dists_stable_InRelease";
    private static final SigningKey KEY = new SigningKey(RING, "Shop", "ABCD1234", null);

    @Test
    void nothingIsWrong() {
        assertNull(trouble(SHOP, key(null), Map.of(LIST, NOW.minusSeconds(3600))));
    }

    @Test
    void theFileOfItsKeyIsNotThere() {
        Trust trust = new Trust(true, List.of(), Set.of(RING), Map.of(LIST, NOW), List.of());
        assertEquals(Trouble.KEY_MISSING, trouble(trust, SHOP));
    }

    @Test
    void itsKeyIsOverOrSoonIs() {
        assertEquals(Trouble.KEY_OVER, trouble(SHOP, key("2026-12-24"), Map.of(LIST, NOW)));
        assertEquals(Trouble.KEY_ENDS, trouble(SHOP, key("2027-01-20"), Map.of(LIST, NOW)));
        assertEquals(Trouble.KEY_ENDS, trouble(SHOP, key("2026-12-25"), Map.of(LIST, NOW)), "the last day still works");
        assertNull(trouble(SHOP, key("2028-01-20"), Map.of(LIST, NOW)));
    }

    @Test
    void aKeySomebodyElseHasIsWorseThanAll() {
        String redis = "deb [signed-by=" + RING + "] https://packages.redis.io/deb noble main";
        SigningKey given = new SigningKey(RING, "Redis", "5F4349D6BF53AA0C", LocalDate.parse("2026-12-24"));
        Trust trust = new Trust(true, List.of(given), Set.of(), Map.of(), List.of());
        assertEquals(Trouble.KEY_STOLEN, trouble(trust, redis));
        assertEquals(RING, trust.renewed(source(redis)));

        SigningKey everywhere = new SigningKey("/etc/apt/trusted.gpg.d/redis.gpg", "Redis", "5f4349d6bf53aa0c", null);
        Trust whole = new Trust(true, List.of(everywhere, new SigningKey("/etc/apt/trusted.gpg.d/shop.gpg", "Shop", "ABCD1234", null)), Set.of(),
                Map.of(LIST, NOW, "packages.redis.io_deb_dists_noble_InRelease", NOW), List.of());
        assertEquals(Trouble.KEY_STOLEN, trouble(whole, "deb https://packages.redis.io/deb noble main"));
        assertEquals("/etc/apt/trusted.gpg.d/redis.gpg", whole.renewed(source("deb https://packages.redis.io/deb noble main")));
        assertNull(trouble(whole, "deb https://apt.shop.example.com stable main"), "it is told of the place it is of");
    }

    @Test
    void aFileWithTheKeysOfOthersIsNotWrittenOver() {
        String line = "deb https://packages.redis.io/deb noble main";
        SigningKey given = new SigningKey("/etc/apt/trusted.gpg", "Redis", "5F4349D6BF53AA0C", null);
        assertEquals("", new Trust(true, List.of(given), Set.of(), Map.of(), List.of()).renewed(source(line)));
        String shared = "/etc/apt/trusted.gpg.d/all.gpg";
        assertEquals("", new Trust(true, List.of(new SigningKey(shared, "Redis", "5F4349D6BF53AA0C", null), new SigningKey(shared, "Shop",
                "ABCD1234", null)), Set.of(), Map.of(), List.of()).renewed(source(line)));
    }

    @Test
    void anotherOfItsKeysThatNeverEndsIsEnough() {
        Trust trust = new Trust(true, List.of(key("2026-12-24"), KEY), Set.of(), Map.of(LIST, NOW), List.of());
        assertNull(trouble(trust, SHOP));
        assertNull(trust.until(source(SHOP)));
    }

    @Test
    void itNeverAnswered() {
        assertEquals(Trouble.SILENT, trouble(SHOP, KEY, Map.of()));
        // Nothing was ever asked on that server: that is no fault of the source.
        assertNull(new Trust(true, List.of(KEY), Set.of(), Map.of(), List.of()).trouble(source(SHOP), report(null, SHOP)));
    }

    @Test
    void itWasWrittenForAnotherVersionOfTheSystem() {
        String old = "deb https://ppa.example.com/git/ubuntu jammy main";
        Map<String, Instant> lists = Map.of("ppa.example.com_git_ubuntu_dists_jammy_InRelease", NOW);
        assertEquals(Trouble.OTHER_SYSTEM, trouble(new Trust(true, List.of(), Set.of(), lists, List.of()), old));
        assertEquals("jammy", Trust.writtenFor(source(old), machine("noble")));
        assertEquals("", Trust.writtenFor(source(old), machine("jammy")));
        assertEquals("jammy", Trust.writtenFor(source("deb https://x.example.com jammy-pgdg main"), machine("noble")));
        assertEquals("", Trust.writtenFor(source(SHOP), machine("noble")), "a suite may have a name of its own");
        assertEquals("", Trust.writtenFor(source(old), machine("")), "what the system is called is not known");
    }

    @Test
    void theSamePlaceIsWrittenTwice() {
        Trust trust = new Trust(true, List.of(KEY), Set.of(), Map.of(LIST, NOW), List.of());
        String same = "deb [signed-by=" + RING + "] https://apt.shop.example.com/ stable main";
        PackagesReport both = report(NOW, SHOP, same);
        assertNull(trust.trouble(both.sources().get(0), both), "the first one is as it should be");
        assertEquals(Trouble.TWICE, trust.trouble(both.sources().get(1), both));

        PackagesReport more = report(NOW, SHOP, "deb [signed-by=" + RING + "] https://apt.shop.example.com stable main extra");
        assertNull(trust.trouble(more.sources().get(1), more), "it has something the other has not");
        PackagesReport off = report(NOW, "# " + SHOP, SHOP);
        assertNull(trust.trouble(off.sources().get(1), off));
    }

    @Test
    void nobodyChecksIt() {
        assertEquals(Trouble.UNCHECKED, trouble(new Trust(true, List.of(), Set.of(), Map.of(LIST, NOW), List.of()),
                "deb [trusted=yes] https://apt.shop.example.com stable main"));
        assertNull(trouble(Trust.UNREAD, "deb [trusted=yes] file:/opt/shop ./"), "it does not come over the network");
    }

    @Test
    void nothingNewForMoreThanAYear() {
        assertEquals(Trouble.OLD, trouble(SHOP, KEY, Map.of(LIST, NOW.minusSeconds(400L * 86400))));
        String own = "deb http://archive.ubuntu.com/ubuntu noble main";
        assertNull(trouble(new Trust(true, List.of(), Set.of(), Map.of("archive.ubuntu.com_ubuntu_dists_noble_InRelease",
                NOW.minusSeconds(900L * 86400)), List.of()), own), "a version of the system is written once");
    }

    @Test
    void nothingIsSaidOfOneThatIsOff() {
        assertNull(trouble(new Trust(true, List.of(), Set.of(RING), Map.of(), List.of()), "# " + SHOP));
    }

    // Its keys

    @Test
    void theKeysItIsCheckedWith() {
        SigningKey everywhere = new SigningKey("/etc/apt/trusted.gpg.d/old.gpg", "Old", "00000001", null);
        Trust trust = new Trust(true, List.of(KEY, everywhere), Set.of(), Map.of(), List.of());
        assertEquals(List.of(KEY), trust.keys(source(SHOP)));
        assertEquals(List.of(everywhere), trust.keys(source("deb https://apt.shop.example.com stable main")), "one the whole system trusts");
        assertEquals(List.of(), trust.keys(source("deb [trusted=yes] https://apt.shop.example.com stable main")));
        assertEquals(List.of(), trust.keys(new AptSource("/etc/apt/sources.list.d/shop.sources", 1, true, "deb",
                "https://apt.shop.example.com", "stable", "main", AptSource.INSIDE, false)), "its key is in its own file");
    }

    @Test
    void whatItOffersOfThisServer() {
        Trust trust = new Trust(true, List.of(), Set.of(), Map.of(), List.of(
                new Origin("https://apt.shop.example.com", "stable", List.of("shop", "agent")),
                new Origin("https://apt.shop.example.com/", "stable", List.of("shop", "tools")),
                new Origin("https://apt.shop.example.com", "beta", List.of("next"))));
        assertEquals(List.of("agent", "shop", "tools"), trust.packs(source(SHOP)));
    }

    // What apt calls the lists it fetched

    @ParameterizedTest
    @CsvSource({"http://archive.ubuntu.com/ubuntu,noble,archive.ubuntu.com_ubuntu_dists_noble_",
            "https://deb.nodesource.com/node_22.x/,nodistro,deb.nodesource.com_node%5f22.x_dists_nodistro_",
            "https://nell@apt.shop.example.com,./,apt.shop.example.com_._",
            "https://apt.example.com/a~b,stable,apt.example.com_a%7eb_dists_stable_"})
    void theNameOfAList(String uri, String suite, String name) {
        assertEquals(name, Trust.list(uri, suite));
    }

    @Test
    void theLatestOfItsListsCounts() {
        Trust trust = new Trust(true, List.of(), Set.of(), Map.of(
                "archive.ubuntu.com_ubuntu_dists_noble_InRelease", NOW.minusSeconds(86400L * 600),
                "archive.ubuntu.com_ubuntu_dists_noble-updates_Release", NOW.minusSeconds(3600),
                "archive.ubuntu.com_ubuntu_dists_noble-security_InRelease", NOW), List.of());
        assertEquals(NOW.minusSeconds(3600), trust.published(source("deb http://archive.ubuntu.com/ubuntu noble-updates main")));
        assertNull(trust.published(source("deb http://archive.ubuntu.com/ubuntu noble-backports main")));
    }

    @Test
    void theSystemsOwnComeFirst() {
        List<AptSource> sorted = Trust.sorted(report(NOW, "# deb https://off.example.com stable main", SHOP,
                "deb-src http://archive.ubuntu.com/ubuntu noble main", "deb http://archive.ubuntu.com/ubuntu noble main").sources());
        assertEquals(List.of("archive.ubuntu.com", "apt.shop.example.com", "off.example.com"), sorted.stream().map(AptSource::host).toList());
        assertTrue(sorted.stream().allMatch(AptSource::servesPackages));
    }

    // What they are made of

    private static SigningKey key(String ends) {
        return new SigningKey(RING, "Shop", "ABCD1234", ends == null ? null : LocalDate.parse(ends));
    }

    private static Trouble trouble(String line, SigningKey key, Map<String, Instant> published) {
        return trouble(new Trust(true, List.of(key), Set.of(), published, List.of()), line);
    }

    private static Trouble trouble(Trust trust, String line) {
        return trust.trouble(source(line), report(NOW, line));
    }

    private static AptSource source(String line) {
        return AptSource.parse("@@file /etc/apt/sources.list.d/shop.list\n" + line).get(0);
    }

    private static Machine machine(String code) {
        return new Machine(NOW, ZoneOffset.UTC, "Ubuntu", "ubuntu", code, "amd64", "", "", 100, null, true, false);
    }

    private static PackagesReport report(Instant index, String... lines) {
        return new PackagesReport(PackageManager.APT, machine("noble"), null, Room.UNKNOWN, List.of(), Plan.NOTHING, Map.of(), Map.of(), 0,
                false, Map.of(), null, List.of(), List.of(), index, Habits.NONE, AptSource.parse("@@file /etc/apt/sources.list.d/shop.list\n"
                + String.join("\n", lines)), List.of());
    }
}
