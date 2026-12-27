package com.kubo.ui.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.packages.PackageBook;
import com.kubo.packages.PackageReading.Found;
import com.kubo.ui.packages.PackageShelves.Item;
import com.kubo.ui.packages.PackageShelves.Kind;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Shelf;
import com.kubo.ui.packages.PackageShelves.Subject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.stream.Stream;

/** What the list of the packages has in it, and in which order. */
class PackageShelvesTest {

    private static List<Shelf> of(PackageBook book) {
        return PackageShelves.of(book, "", "", "", null);
    }

    private static List<Shelf> find(PackageBook book, String words, Found... found) {
        return PackageShelves.of(book, "", "", words, List.of(found));
    }

    private static Shelf shelf(List<Shelf> shelves, Kind kind) {
        return shelves.stream().filter(shelf -> shelf.kind() == kind).findFirst().orElseThrow(() -> new AssertionError("no " + kind));
    }

    private static List<String> names(Shelf shelf) {
        return Stream.concat(shelf.items().stream(), shelf.rest().stream()).map(Item::name).toList();
    }

    @Test
    void whatIsToBeDoneComesBeforeWhatIsThere() {
        List<Shelf> shelves = of(PackagesSample.shop().book());
        assertEquals(List.of(Kind.WAIT, Kind.RESTART, Kind.ASIDE, Kind.CLEAN, Kind.ALONE, Kind.CHOSEN, Kind.SYSTEM), shelves.stream()
                .map(Shelf::kind).toList());
        assertEquals("all together", shelf(shelves, Kind.WAIT).items().get(0).name());
        assertEquals(List.of("linux", "curl", "openssl"), names(shelf(shelves, Kind.WAIT)).subList(1, 4), "security, the kernel first");
        assertEquals("the server", names(shelf(shelves, Kind.RESTART)).get(0));
        assertEquals(List.of("nginx.conf", "sshd_config"), names(shelf(shelves, Kind.ASIDE)));
        assertEquals(List.of("nodejs", "shop-agent"), names(shelf(shelves, Kind.ALONE)), "held back, then without a source");
    }

    @Test
    void aSourceWithSomethingWrongIsALineAmongTheOthers() {
        List<Shelf> shop = PackageShelves.of(PackagesSample.shop().book(), PackagesSample.shop().trust(), "", "", "", null);
        assertEquals(List.of(Kind.WAIT, Kind.RESTART, Kind.ASIDE, Kind.SOURCES), shop.stream().limit(4).map(Shelf::kind).toList());
        assertEquals(List.of("ppa.launchpadcontent.net", "apt.grafana.com"), names(shelf(shop, Kind.SOURCES)), "the worst first");

        List<Shelf> stolen = PackageShelves.of(PackagesSample.stolen().book(), PackagesSample.stolen().trust(), "", "", "", null);
        assertEquals(Kind.SOURCES, stolen.get(0).kind(), "it comes before what waits");
        assertEquals("packages.redis.io", names(stolen.get(0)).get(0));
        assertEquals("its key was stolen", stolen.get(0).items().get(0).said().words());
        assertTrue(PackageShelves.of(PackagesSample.quiet().book(), PackagesSample.quiet().trust(), "", "", "", null).stream().noneMatch(shelf ->
                shelf.kind() == Kind.SOURCES));
    }

    @Test
    void whatAnswersOnAPortComesFirstAmongWhatWasChosen() {
        List<Item> chosen = shelf(of(PackagesSample.shop().book()), Kind.CHOSEN).items();
        List<Integer> ports = chosen.stream().map(Item::port).toList();
        assertTrue(ports.contains(443) && ports.contains(5432), ports.toString());
        assertFalse(ports.subList(ports.indexOf(0), ports.size()).stream().anyMatch(port -> port > 0), "none after one without a port");
        assertFalse(names(shelf(of(PackagesSample.shop().book()), Kind.CHOSEN)).contains("nodejs"), "it is said once, above");
    }

    @Test
    void eachIsThereOnce() {
        for (PackagesSample.Server server : List.of(PackagesSample.shop(), PackagesSample.quiet(), PackagesSample.half(),
                PackagesSample.full(), PackagesSample.large())) {
            List<Pick> picks = of(server.book()).stream().flatMap(shelf -> Stream.concat(shelf.items().stream(), shelf.rest().stream()))
                    .map(Item::pick).toList();
            assertEquals(picks.size(), picks.stream().distinct().count());
        }
    }

    @Test
    void aServerWithNothingToDoShowsOnlyWhatIsThere() {
        assertEquals(List.of(Kind.CHOSEN, Kind.SYSTEM), of(PackagesSample.quiet().book()).stream().map(Shelf::kind).toList());
    }

    @Test
    void whatStoppedHalfWayComesFirst() {
        List<Shelf> shelves = of(PackagesSample.half().book());
        assertEquals(Kind.HALF, shelves.get(0).kind());
        assertEquals(List.of("mysql-server-8.0"), names(shelves.get(0)));
    }

    @Test
    void ofAHundredThatWaitThoseOfSecurityAreShown() {
        Shelf waits = shelf(of(PackagesSample.large().book()), Kind.WAIT);
        assertEquals("all together", waits.items().get(0).name());
        assertTrue(waits.items().size() <= 13, "the rest of the list is still in sight: " + waits.items().size());
        assertTrue(waits.items().stream().skip(1).limit(9).allMatch(item -> item.said().words().equals("security")));
        assertTrue(waits.more().startsWith(waits.rest().size() + " more"), waits.more());
        assertEquals(139, waits.count(), "a hundred and thirty eight, and all of them together");
    }

    @Test
    void whatNobodyCouldLookAtIsSaid() {
        Shelf restart = shelf(PackageShelves.of(PackagesSample.shop().early(), "", "needs root", "", null), Kind.RESTART);
        assertEquals(List.of("the server"), names(restart));
        assertEquals("the services: needs root", restart.more());
        Shelf quiet = shelf(PackageShelves.of(PackagesSample.quiet().early(), "", "needs root", "", null), Kind.RESTART);
        assertTrue(quiet.items().isEmpty(), "that nobody looked is not that there is nothing");
    }

    @Test
    void whatKuboDoesHidesWhatItSeesOfItself() {
        assertEquals(List.of("everything that waits"), names(shelf(PackageShelves.of(PackagesSample.shop().book(), "everything that waits",
                "", "", null), Kind.WORK)));
    }

    // Looking for something

    @Test
    void onlyWhatHasTheseWords() {
        List<Shelf> found = find(PackagesSample.shop().book(), "ngin", new Found("nginx", "small web server", ""),
                new Found("nginx-extras", "nginx web/proxy server (extended version)", ""));
        assertEquals(List.of("nginx"), names(shelf(found, Kind.WAIT)));
        assertEquals(List.of("nginx.conf"), names(shelf(found, Kind.ASIDE)));
        assertEquals(List.of("nginx", "python3-certbot-nginx"), names(shelf(found, Kind.CHOSEN)));
        assertEquals(List.of("nginx-extras"), names(shelf(found, Kind.FOUND)), "what is there already is not to be installed");
        assertEquals(List.of("nginx"), names(shelf(found, Kind.VENDOR)));
    }

    @Test
    void aPortFindsWhoAnswersOnIt() {
        List<Shelf> found = find(PackagesSample.shop().book(), "5432");
        assertEquals(List.of("postgresql"), names(shelf(found, Kind.CHOSEN)));
    }

    @Test
    void aFileFindsWhoPutItThere() {
        List<Shelf> found = find(PackagesSample.shop().book(), "/etc/redis/redis.conf", new Found("redis-tools", "", "/etc/redis/redis.conf"));
        assertEquals(1, found.size());
        assertEquals("/etc/redis/redis.conf", found.get(0).items().get(0).about());
    }

    @Test
    void aCommandFindsThePackageThatHasIt() {
        List<Shelf> found = find(PackagesSample.shop().book(), "dig", new Found("bind9-dnsutils", "Clients provided with BIND 9", "dig"));
        assertEquals("has the command dig  ·  Clients provided with BIND 9", shelf(found, Kind.FOUND).items().get(0).about());
    }

    @Test
    void whileTheSourcesAreAsked() {
        List<Shelf> searching = PackageShelves.of(PackagesSample.shop().book(), "", "", "zzz", null);
        assertEquals("searching", searching.get(0).more());
        assertEquals(0, searching.get(0).count());
        assertTrue(find(PackagesSample.shop().book(), "zzz").isEmpty());
    }

    @Test
    void aProgramThatIsFetchedFromItsAuthorsIsNotOfferedAgain() {
        assertFalse(find(PackagesSample.shop().book(), "docker").stream().anyMatch(shelf -> shelf.kind() == Kind.VENDOR));
        assertTrue(find(PackagesSample.quiet().book(), "docker").stream().anyMatch(shelf -> shelf.kind() == Kind.VENDOR));
    }

    @ParameterizedTest
    @CsvSource({"web/proxy server,prox,true", "search engine,ngi,false", "search engine,engine,true", "'',x,false", "Engine,eng,true"})
    void onlyAWordThatBeginsWithThem(String about, String words, boolean says) {
        assertEquals(says, PackageShelves.says(about, words));
    }

    @ParameterizedTest
    @CsvSource({"/usr/bin/python3 /usr/bin/unattended-upgrade,unattended-upgrade", "/usr/bin/apt-get -y -o Dpkg::Options::=x upgrade,apt-get upgrade",
            "apt-get install --fix-broken,apt-get install --fix-broken", "dpkg --configure -a,dpkg --configure",
            "sudo apt install nginx,apt install nginx"})
    void whatIsAtWork(String command, String said) {
        assertEquals(said, PackageShelves.program(command));
    }

    @Test
    void whoeverElseIsAtWorkIsNamed() {
        PackageBook book = PackagesSample.shop().book();
        assertFalse(of(book).stream().anyMatch(shelf -> shelf.kind() == Kind.WORK));
        assertEquals(new Pick(Subject.WORK, ""), new Pick(Subject.WORK));
    }
}
