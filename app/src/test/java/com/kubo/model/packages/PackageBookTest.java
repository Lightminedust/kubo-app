package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.PackageBook.Does;
import com.kubo.model.packages.PackageBook.Effect;
import com.kubo.model.packages.PackageBook.Stale;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.packages.Past.Step;
import com.kubo.model.services.Door;
import com.kubo.model.tools.PackageManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What the packages of a server mean to one another and to what runs on it. */
class PackageBookTest {

    private static final Instant BORN = Instant.parse("2026-01-10T00:00:00Z");
    private static final Instant BEFORE = BORN.minusSeconds(86400);
    private static final Instant AFTER = BORN.plusSeconds(86400);

    // A program is all of its packages

    @Test
    void aProgramIsUpdatedInOnePiece() {
        PackageBook book = book(List.of(pack("curl", "curl", true), pack("libcurl4t64", "curl", false), pack("libc6", "glibc", false)),
                List.of(offer("libcurl4t64", "curl", true), offer("curl", "curl", true), offer("libc6", "glibc", false)), List.of());

        assertEquals(List.of("curl", "libc6"), book.updates().stream().map(Update::name).toList(), "security comes first");
        Update curl = book.updates().get(0);
        assertEquals(List.of("curl", "libcurl4t64"), curl.names(), "what somebody asked for is shown before its library");
        assertTrue(curl.security());
        assertTrue(curl.has("libcurl4t64"));
        assertEquals(200, curl.bytes());
    }

    @Test
    void aKernelComesWithWhatGoesWithIt() {
        PackageBook book = book(List.of(pack("linux-image-virtual", "linux-meta", true), pack("linux-tools-common", "linux", false),
                pack("zlib1g", "zlib", false)), List.of(offer("linux-image-virtual", "linux-meta", false),
                offer("linux-tools-common", "linux", false), offer("zlib1g", "zlib", false)),
                List.of(offer("linux-image-7.0.0-56-generic", "linux-signed", false), offer("libnew1", "newlib", false)));

        assertEquals(List.of("linux", "zlib1g"), book.updates().stream().map(Update::name).toList());
        Update linux = book.updates().get(0);
        assertTrue(linux.kernel());
        assertEquals(List.of("linux-image-7.0.0-56-generic"), linux.along().stream().map(Offer::name).toList());
        assertEquals(List.of("libnew1"), book.strangers().stream().map(Offer::name).toList());
    }

    @Test
    void whatGoesWithTheKernelIsNoKernel() {
        PackageBook book = book(List.of(pack("linux-libc-dev", "linux", false)), List.of(offer("linux-libc-dev", "linux", false)),
                List.of());
        assertFalse(book.updates().get(0).kernel(), "nothing starts again for its headers");
    }

    // What it does to what runs

    @Test
    void whatANewVersionDoesToTheServices() {
        List<Pack> packs = List.of(pack("nginx", "nginx", true), pack("nginx-common", "nginx", false), pack("libssl3t64", "openssl", false));
        Map<String, List<Own>> own = Map.of("nginx-common", List.of(new Own("nginx.service", true, true), new Own("old.service", false, true)));
        Uses uses = new Uses(Map.of("nginx.service", Set.of("nginx", "libssl3t64"), "shop-api.service", Set.of("libssl3t64"),
                "systemd-resolved.service", Set.of("libssl3t64"), "shop-mail.service", Set.of("libssl3t64"), Uses.INIT, Set.of("libssl3t64")),
                Map.of(), List.of(), true);
        PackageBook book = new PackageBook(report(packs, plan(List.of(offer("nginx-common", "nginx", false), offer("libssl3t64", "openssl", true)),
                List.of()), own, Map.of("shop-api.service", List.of(new Door(8443, false, false))), null, List.of(), "7.0.0-44-generic"), uses);

        assertEquals(List.of(new Effect("shop-api.service", Does.KEEPS, List.of("libssl3t64")),
                new Effect("nginx.service", Does.KEEPS, List.of("libssl3t64")), new Effect("shop-mail.service", Does.KEEPS, List.of("libssl3t64")),
                new Effect("systemd-resolved.service", Does.KEEPS, List.of("libssl3t64"))).stream().sorted((a, b) -> a.unit().compareTo(b.unit()))
                .toList(), book.effects(update(book, "libssl3t64")).stream().sorted((a, b) -> a.unit().compareTo(b.unit())).toList());
        assertEquals("shop-api.service", book.effects(update(book, "libssl3t64")).get(0).unit(), "what somebody else gets to comes first");
        // Together, what its own package starts again needs nobody.
        assertEquals(new Effect("nginx.service", Does.AGAIN, List.of("nginx-common")), book.effects(book.updates()).get(0));
        assertEquals(List.of("shop-api.service", "nginx.service", "shop-mail.service", "systemd-resolved.service"), book.users("libssl3t64"));
    }

    @Test
    void whatStillRunsTheFormerOne() {
        Past past = new Past(LocalDateTime.of(2026, 12, 20, 6, 12), "/usr/bin/unattended-upgrade", "", List.of(new Step("libssl3t64",
                Did.UPGRADED, "3.5.4", "3.5.5", true)), "");
        Uses uses = new Uses(Map.of("shop-api.service", Set.of("libssl3t64")), Map.of("shop-api.service", Set.of("libssl3t64", "libz1")),
                List.of(), true);
        PackageBook book = new PackageBook(report(List.of(pack("libssl3t64", "openssl", false)), Plan.NOTHING, Map.of(), Map.of(), null,
                List.of(past), ""), uses);
        assertEquals(List.of(new Stale("shop-api.service", List.of("libssl3t64", "libz1"), LocalDateTime.of(2026, 12, 20, 6, 12))),
                book.stale());
    }

    // The room

    @Test
    void theDiskThatIsTooSmall() {
        PackagesReport tight = room(new AptCost(300, 400, 500), new Room(List.of(new Room.Disk("/dev/sda1", 10000, 799, "/"),
                new Room.Disk("/dev/sda1", 10000, 799, "/usr")), Map.of()), List.of());
        assertEquals("/usr", new PackageBook(tight, Uses.UNREAD).tooSmall().path());
        assertEquals(800, new PackageBook(tight, Uses.UNREAD).needed());

        PackagesReport fine = room(new AptCost(300, 400, -500), new Room(List.of(new Room.Disk("/dev/sda1", 10000, 301, "/")), Map.of()),
                List.of());
        assertNull(new PackageBook(fine, Uses.UNREAD).tooSmall(), "what is given back needs no room");
    }

    @Test
    void aKernelNeedsRoomWhereItStartsFrom() {
        Room room = new Room(List.of(new Room.Disk("/dev/sda1", 1L << 40, 1L << 39, "/usr"), new Room.Disk("/dev/sda2", 1L << 29,
                60L << 20, "/boot")), Map.of());
        List<Offer> kernel = List.of(offer("linux-image-generic", "linux-meta", true));
        assertEquals("/boot", new PackageBook(room(new AptCost(1, 1, 1), room, kernel), Uses.UNREAD).tooSmall().path());
        assertNull(new PackageBook(room(new AptCost(1, 1, 1), room, List.of(offer("curl", "curl", true))), Uses.UNREAD).tooSmall());
    }

    // The restart of the server

    @Test
    void aNewKernelWaitsForTheServer() {
        List<Pack> packs = List.of(pack("linux-image-7.0.0-44-generic", "linux-signed", false),
                pack("linux-image-7.0.0-56-generic", "linux-signed", false));
        PackageBook waits = new PackageBook(report(packs, Plan.NOTHING, Map.of(), Map.of(), null, List.of(), "7.0.0-44-generic"), Uses.UNREAD);
        assertEquals("7.0.0-56-generic", waits.kernelWaiting());
        assertTrue(waits.serverWaits());
        assertFalse(new PackageBook(report(packs, Plan.NOTHING, Map.of(), Map.of(), null, List.of(), "7.0.0-56-generic"), Uses.UNREAD)
                .serverWaits());
        assertTrue(new PackageBook(report(packs, Plan.NOTHING, Map.of(), Map.of(), List.of("dbus"), List.of(), "7.0.0-56-generic"), Uses.UNREAD)
                .serverWaits(), "the system asked for it itself");
    }

    // Why each is here

    @Test
    void whyALibraryIsHere() {
        Pack nginx = full("nginx", "nginx", "optional", AFTER, true, List.of(List.of("libssl3t64"), List.of("nginx-common")), List.of(), List.of());
        Pack common = full("nginx-common", "nginx", "optional", AFTER, false, List.of(List.of("debconf", "cdebconf")), List.of(), List.of());
        Pack debconf = full("cdebconf", "cdebconf", "important", AFTER, false, List.of(), List.of(), List.of());
        Pack ssl = full("libssl3t64", "openssl", "optional", AFTER, false, List.of(), List.of(), List.of("libssl3"));
        PackageBook book = book(List.of(nginx, common, debconf, ssl), List.of(), List.of());

        assertEquals(List.of("nginx", "libssl3t64"), names(book.why(ssl)));
        assertEquals(List.of("nginx", "nginx-common", "cdebconf"), names(book.why(debconf)), "one of the choices is enough");
        assertEquals(List.of("nginx"), names(book.why(nginx)));
        assertEquals(List.of("nginx"), names(book.needers(ssl)));
    }

    @Test
    void whatStandsForAnotherHoldsIt() {
        Pack shop = full("shop", "shop", "optional", AFTER, true, List.of(List.of("mail-transport-agent")), List.of(), List.of());
        Pack postfix = full("postfix", "postfix", "optional", AFTER, false, List.of(), List.of(), List.of("mail-transport-agent"));
        assertEquals(List.of("shop", "postfix"), names(book(List.of(shop, postfix), List.of(), List.of()).why(postfix)));
    }

    @Test
    void whatWasOnlyRecommendedIsHereForThatToo() {
        Pack docker = full("docker.io", "docker.io", "optional", AFTER, true, List.of(), List.of(List.of("pigz")), List.of());
        Pack pigz = full("pigz", "pigz", "optional", AFTER, false, List.of(), List.of(), List.of());
        assertEquals(List.of("docker.io", "pigz"), names(book(List.of(docker, pigz), List.of(), List.of()).why(pigz)));
    }

    @Test
    void whatNothingNeedsStandsAlone() {
        Pack cow = full("cowsay", "cowsay", "optional", AFTER, false, List.of(), List.of(), List.of());
        assertEquals(List.of(), book(List.of(cow), List.of(), List.of()).why(cow));
    }

    // What somebody chose

    @Test
    void whatSomebodyChoseIsToldFromTheSystem() {
        Pack nginx = full("nginx", "nginx", "optional", AFTER, true, List.of(), List.of(), List.of());
        Pack library = full("libssl3t64", "openssl", "optional", AFTER, false, List.of(), List.of(), List.of());
        Pack image = full("screen", "screen", "optional", BEFORE, true, List.of(), List.of(), List.of());
        Pack base = full("bash", "bash", "required", BEFORE, true, List.of(), List.of(), List.of());
        Pack cloud = full("cloud-init", "cloud-init", "optional", AFTER, true, List.of(), List.of(), List.of());
        PackageBook book = book(List.of(nginx, library, image, base, cloud), List.of(), List.of());

        assertEquals(List.of("nginx"), names(book.yours()));
        assertEquals(List.of("bash", "cloud-init", "libssl3t64", "screen"), names(book.system()));
    }

    @Test
    void whatWasTypedIsOnesOwnWhateverItsDate() {
        Past typed = new Past(LocalDateTime.of(2026, 1, 1, 10, 0), "apt install screen", "nell", List.of(new Step("screen", Did.INSTALLED,
                "", "4.9", true)), "");
        Pack image = full("screen", "screen", "optional", BEFORE, true, List.of(), List.of(), List.of());
        PackageBook book = new PackageBook(report(List.of(image), Plan.NOTHING, Map.of(), Map.of(), null, List.of(typed), ""), Uses.UNREAD);
        assertEquals(List.of("screen"), names(book.yours()));
        assertEquals("nell", book.steps("screen").get(0).past().by());
        assertEquals(Did.INSTALLED, book.steps("screen").get(0).did());
    }

    // What is left over

    @Test
    void whatIsLeftOver() {
        List<Pack> packs = new ArrayList<>(List.of(state("cowsay", "ii ", 90, false), state("tree", "ii ", 400, false),
                state("memcached", "rc ", 700, false), state("shop-broken", "iF ", 20, false), state("shop-kept", "hi ", 20, false),
                state("shop-loose", "ii ", 20, true), state("linux-image-6.8.0-1-generic", "ii ", 17000, true)));
        PackageBook book = book(packs, List.of(), List.of(), List.of("tree", "cowsay", "gone"));

        assertEquals(List.of("tree", "cowsay"), names(book.spare()), "the biggest first");
        assertEquals(List.of("memcached"), names(book.leftovers()));
        assertEquals(List.of("shop-broken"), names(book.half()));
        assertEquals(List.of("shop-kept"), names(book.held()));
        assertEquals(List.of("shop-loose"), names(book.unfollowed()), "a former kernel leaves the sources by itself");
        assertFalse(book.here().contains(book.pack("memcached")));
    }

    @Test
    void anEmptyServerSaysNothing() {
        PackageBook book = PackageBook.EMPTY;
        assertTrue(book.updates().isEmpty());
        assertTrue(book.stale().isEmpty());
        assertNull(book.tooSmall());
        assertFalse(book.serverWaits());
        assertEquals(List.of(), book.effects(List.of()));
    }

    // What puts things back

    @Test
    void whatWasDoneIsUndoneOnlyWhenAllOfItGoesBack() {
        Past came = done("apt install nginx", new Step("nginx", Did.INSTALLED, "", "1.0", true), new Step("libpcre", Did.INSTALLED, "",
                "1.0", false));
        Past gone = done("apt remove redis", new Step("redis", Did.REMOVED, "7.0", "", true), new Step("libc6", Did.REMOVED, "1.0", "",
                false));
        Past newer = done("apt upgrade", new Step("curl", Did.UPGRADED, "0.9", "1.0", true));
        Past older = done("apt upgrade", new Step("curl", Did.UPGRADED, "0.9", "1.0", true), new Step("libc6", Did.UPGRADED, "0.9",
                "1.0", true));
        Past since = done("apt upgrade", new Step("curl", Did.UPGRADED, "0.8", "0.9", true));
        Past both = done("apt full-upgrade", new Step("curl", Did.UPGRADED, "0.9", "1.0", true), new Step("cron", Did.REMOVED, "3.0",
                "", true));
        PackageBook book = new PackageBook(report(List.of(pack("nginx", "nginx", true), pack("libpcre", "pcre", false), pack("curl",
                "curl", true), pack("libc6", "glibc", false)), plan(List.of(), List.of()), Map.of("curl", List.of("0.9", "0.8")),
                Map.of(), Map.of(), null, List.of(), ""), Uses.UNREAD);

        assertEquals(new Job(Job.Kind.REMOVE, List.of("nginx")), book.undo(came), "what came along leaves with it");
        assertEquals(new Job(Job.Kind.INSTALL, List.of("redis")), book.undo(gone), "what is there again is left as it is");
        assertEquals(new Job(Job.Kind.BACK, List.of("curl=0.9")), book.undo(newer));
        assertNull(book.undo(older), "no source has the former version of one of them any more");
        assertNull(book.undo(since), "it has another version since");
        assertNull(book.undo(both), "what came and went together is not one thing any more");
    }

    private static Past done(String command, Step... steps) {
        return new Past(LocalDateTime.parse("2026-12-20T10:00:00"), command, "nell", List.of(steps), "");
    }

    // What they are made of

    private static List<String> names(List<Pack> packs) {
        return packs.stream().map(Pack::name).toList();
    }

    private static Update update(PackageBook book, String name) {
        return book.updates().stream().filter(update -> update.name().equals(name)).findFirst().orElseThrow();
    }

    private static Pack pack(String name, String source, boolean asked) {
        return new Pack(name, "1.0", 10, name.startsWith("lib") ? "libs" : "web", "optional", false, "ii ", source, List.of(), List.of(),
                List.of(), "", AFTER, asked, false);
    }

    private static Pack full(String name, String source, String priority, Instant written, boolean asked, List<List<String>> needs,
                             List<List<String>> likes, List<String> provides) {
        return new Pack(name, "1.0", 10, "misc", priority, false, "ii ", source, needs, likes, provides, "", written, asked, false);
    }

    private static Pack state(String name, String status, long kb, boolean local) {
        return new Pack(name, "1.0", kb, "misc", "optional", false, status, name, List.of(), List.of(), List.of(), "", AFTER, false, local);
    }

    private static Offer offer(String name, String source, boolean security) {
        return new Offer(name, "1.0", "1.1", source, List.of("stable"), security, "packages.example.com", 100);
    }

    private static Plan plan(List<Offer> offers, List<Offer> along) {
        return new Plan(offers, along, List.of(), List.of(), List.of(), new AptCost(0, 0, 0), "");
    }

    private static PackageBook book(List<Pack> packs, List<Offer> offers, List<Offer> along) {
        return new PackageBook(report(packs, plan(offers, along), Map.of(), Map.of(), null, List.of(), ""), Uses.UNREAD);
    }

    private static PackageBook book(List<Pack> packs, List<Offer> offers, List<Offer> along, List<String> spare) {
        return new PackageBook(report(packs, new Plan(offers, along, List.of(), List.of(), spare, new AptCost(0, 0, 0), ""), Map.of(),
                Map.of(), null, List.of(), ""), Uses.UNREAD);
    }

    private static PackagesReport report(List<Pack> packs, Plan plan, Map<String, List<Own>> own, Map<String, List<Door>> doors,
                                         List<String> asked, List<Past> history, String kernel) {
        return report(packs, plan, Map.of(), own, doors, asked, history, kernel);
    }

    private static PackagesReport report(List<Pack> packs, Plan plan, Map<String, List<String>> former, Map<String, List<Own>> own,
                                         Map<String, List<Door>> doors, List<String> asked, List<Past> history, String kernel) {
        Machine machine = new Machine(Instant.parse("2026-12-25T10:00:00Z"), ZoneOffset.UTC, "Ubuntu", "ubuntu", "resolute", "amd64", kernel, "3",
                100, BORN, true, false);
        return new PackagesReport(PackageManager.APT, machine, null, Room.UNKNOWN, packs, plan, former, own, 0, false, doors, asked,
                List.of(), List.of(), null, Habits.NONE, List.of(), history);
    }

    private static PackagesReport room(AptCost cost, Room room, List<Offer> offers) {
        return new PackagesReport(PackageManager.APT, Machine.UNKNOWN, null, room, List.of(), new Plan(offers, List.of(), List.of(), List.of(),
                List.of(), cost, ""), Map.of(), Map.of(), 0, false, Map.of(), null, List.of(), List.of(), null, Habits.NONE, List.of(), List.of());
    }
}
