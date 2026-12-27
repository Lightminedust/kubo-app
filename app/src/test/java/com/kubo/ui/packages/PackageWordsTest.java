package com.kubo.ui.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.i18n.Words;
import com.kubo.model.packages.Machine;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.SigningKey;
import com.kubo.model.packages.Update;
import com.kubo.ui.MapSigns;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/** How packages are said. */
class PackageWordsTest {

    private static final Machine MACHINE = new Machine(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC, "Ubuntu", "ubuntu", "noble",
            "amd64", "", "", 100, null, true, false);

    @AfterEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    private static Offer offer(String name, String from, String to, boolean security) {
        return new Offer(name, from, to, name, List.of("noble"), security, "", 0);
    }

    private static Update update(boolean kernel, Offer offer, Offer... along) {
        return new Update(offer.name(), List.of(offer), List.of(along), kernel);
    }

    @ParameterizedTest
    @CsvSource({"1.24.0-2ubuntu7.5,1.24.0-2ubuntu7.6,2ubuntu7.5 → 2ubuntu7.6", "1.24.0-2,1.26.1-1,1.24.0 → 1.26.1",
            "5:29.1.2-1~ubuntu.24.04~noble,5:29.1.3-1~ubuntu.24.04~noble,29.1.2 → 29.1.3", "2026b-0ubuntu0.24.04,2026c-0ubuntu0.24.04,2026b → 2026c",
            "'',1.0-1,→ 1.0", "0.9.4,0.9.5,0.9.4 → 0.9.5"})
    void fromWhereToWhere(String from, String to, String said) {
        assertEquals(said, PackageWords.versions(offer("x", from, to, false)));
    }

    @Test
    void aKernelIsCalledAsTheSystemDoes() {
        assertEquals("→ 6.8.0-90", PackageWords.versions(update(true, offer("linux-image-generic", "6.8.0-88.89", "6.8.0-90.91", true),
                offer("linux-image-6.8.0-90-generic", "", "6.8.0-90.91", false))));
    }

    @Test
    void whatIsMostWorthKnowingOfIt() {
        assertEquals("security", PackageWords.said(update(false, offer("curl", "8.5.0-1", "8.5.0-2", true))).words());
        assertEquals("correction", PackageWords.said(update(false, offer("curl", "8.5.0-1", "8.5.0-2", false))).words());
        assertEquals(MapSigns.AMBER, PackageWords.said(update(false, offer("node", "22.1-1", "24.0-1", false))).ink(), "a major version");
        assertEquals("22.1 → 24.0", PackageWords.said(update(false, offer("node", "22.1-1", "24.0-1", false))).words());
    }

    @Test
    void theDiskBeforeAndAfter() {
        assertEquals("10 GB free → 8.0 GB".replace(".0", ""), PackageWords.disk(10L << 30, 2L << 30).replace(".0", ""));
        assertEquals("frees 10 MB", PackageWords.disk(500L << 30, -10L << 20).replace(".0", ""), "what changes, when the rest looks the same");
        assertEquals("10 MB on the disk", PackageWords.disk(500L << 30, 10L << 20).replace(".0", ""));
        assertTrue(PackageWords.disk(1L << 20, 1L << 30).endsWith("→ 0 B"), PackageWords.disk(1L << 20, 1L << 30));
    }

    @ParameterizedTest
    @CsvSource({"Docker Release (CE deb) <docker@docker.com>,Docker Release", "Grafana Labs <engineering@grafana.com>,Grafana Labs",
            "Ubuntu Archive Automatic Signing Key (2018) <ftpmaster@ubuntu.com>,Ubuntu",
            "Launchpad PPA for Ubuntu Git Maintainers,Ubuntu Git Maintainers",
            "<nobody@example.com>,ABCD1234"})
    void whoAKeyIsOf(String identity, String said) {
        assertEquals(said, PackageWords.signer(new SigningKey("/k.gpg", identity, "00000000ABCD1234", null)));
    }

    @Test
    void aDayOfAnotherYearHasIt() {
        assertEquals("9 Nov", PackageWords.day(LocalDate.of(2026, 11, 9), MACHINE));
        assertEquals("9 Nov 2025", PackageWords.day(LocalDate.of(2025, 11, 9), MACHINE));
        Words.use(Words.Language.FRENCH);
        assertEquals("9 nov.", PackageWords.day(LocalDate.of(2026, 11, 9), MACHINE));
    }

    @Test
    void aFewOfThem() {
        assertEquals("a, b", PackageWords.few(List.of("a", "b"), 2));
        assertEquals("a, b, 3 more", PackageWords.few(List.of("a", "b", "c", "d", "e"), 2));
        assertEquals("", PackageWords.few(List.of(), 2));
    }

    @Test
    void theNameOfAService() {
        assertEquals("nginx", PackageWords.service("nginx.service"));
        assertEquals("systemd", PackageWords.service("init.scope"));
        assertEquals("shop.timer", PackageWords.service("shop.timer"));
    }
}
