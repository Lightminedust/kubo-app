package com.kubo.ui.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.i18n.Words;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.Job.Kind;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.Uses;
import com.kubo.ui.packages.Columns.End;
import com.kubo.ui.packages.Columns.Group;
import com.kubo.ui.packages.Columns.Line;
import com.kubo.ui.packages.Columns.Scene;
import com.kubo.ui.packages.Columns.Tie;
import com.kubo.ui.packages.PackagePicture.Detail;
import com.kubo.ui.packages.PackageShelves.Item;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Subject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/** What is drawn of each thing that can be picked on every server there is a preview of. */
class PackagePicturesTest {

    private static final double[] WIDTHS = {520, 640, 880, 1300};

    @AfterEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    private static List<PackagesSample.Server> servers() {
        return List.of(PackagesSample.shop(), PackagesSample.quiet(), PackagesSample.half(), PackagesSample.full(), PackagesSample.large(),
                PackagesSample.shop().unseen());
    }

    private static PackagePicture picture(PackagesSample.Server server, Pick pick) {
        PackagePicture picture = new PackagePicture();
        PackageLook look = server.looks().get(pick.name());
        picture.show(server.book(), pick, new Detail(look, null, "", "", null, null), null, server.uses() == Uses.UNREAD ? "needs root" : "",
                null);
        return picture;
    }

    /** Every strand leads from something that is drawn to something that is drawn, and nothing stands there tied to nothing. */
    @ParameterizedTest
    @EnumSource(Words.Language.class)
    void everythingOnTheSidesIsTiedToSomething(Words.Language language) {
        Words.use(language);
        for (PackagesSample.Server server : servers()) {
            for (Pick pick : picks(server)) {
                PackagePicture picture = picture(server, pick);
                Scene scene = picture.sceneForTest();
                assertNotNull(scene, () -> "nothing is drawn of " + pick);
                for (double width : WIDTHS) {
                    List<Line> lines = picture.linesForTest(width);
                    assertTrue(!lines.isEmpty() && lines.stream().allMatch(line -> line.tall() > 0), () -> pick + " at " + width);
                    if (!scene.chain()) {
                        tied(pick, scene.left(), lines.stream().flatMap(line -> line.from().stream()).toList());
                    }
                    tied(pick, scene.right().stream().flatMap(group -> group.ends().stream()).toList(), lines.stream().flatMap(line -> line
                            .to().stream()).toList());
                    assertTrue(picture.needed(width) > 0);
                }
            }
        }
    }

    private static void tied(Pick pick, List<End> ends, List<Tie> ties) {
        Set<String> drawn = new HashSet<>(ends.stream().map(End::key).toList());
        Set<String> tied = new HashSet<>(ties.stream().map(Tie::end).toList());
        assertEquals(drawn.size(), ends.size(), () -> pick + " has one twice: " + ends);
        assertTrue(tied.containsAll(drawn), () -> pick + ": " + drawn + " and only " + tied + " tied");
        assertTrue(drawn.containsAll(tied), () -> pick + ": a strand to nowhere, " + tied + " for " + drawn);
        for (String end : drawn) {
            assertTrue(ties.stream().anyMatch(tie -> tie.end().equals(end) && tie.first()), () -> pick + ": " + end
                    + " is only tied under the pointer");
        }
    }

    /** All that has a line of its own, and of what is there one in forty. */
    private static List<Pick> picks(PackagesSample.Server server) {
        List<Pick> picks = new ArrayList<>();
        for (PackageShelves.Shelf shelf : PackageShelves.of(server.book(), "", "", "", null)) {
            List<Item> all = Stream.concat(shelf.items().stream(), shelf.rest().stream()).toList();
            for (int i = 0; i < all.size(); i += all.size() > 60 ? 40 : 1) {
                picks.add(all.get(i).pick());
            }
        }
        return picks;
    }

    @Test
    void whatWaitsComesFromItsSourcesAndTouchesWhatRuns() {
        Scene scene = picture(PackagesSample.shop(), new Pick(Subject.ALL)).sceneForTest();
        assertEquals(Set.of("archive.ubuntu.com", "download.docker.com"), new HashSet<>(scene.left().stream().map(End::name).toList()));
        assertEquals(List.of("start again by themselves", "to restart afterwards", ""), scene.right().stream().map(Group::title).toList());
        assertTrue(names(scene, "start again by themselves").containsAll(List.of("nginx", "docker")));
        assertTrue(names(scene, "to restart afterwards").contains("containerd"), "its package leaves it alone");
        assertEquals("its containers stop with it", end(scene, "docker.service").under());
        assertEquals("restarts on its new kernel", end(scene, "@server").under());
    }

    @Test
    void whatNobodyCouldLookAtIsSaidAndNotLeftOut() {
        Scene scene = picture(PackagesSample.shop().unseen(), new Pick(Subject.UPDATE, "openssl")).sceneForTest();
        assertTrue(scene.right().stream().anyMatch(group -> group.title().equals("what runs with them") && group.more().equals("needs root")));
    }

    @Test
    void aLibraryIsThereForWhatSomebodyAskedFor() {
        Scene scene = picture(PackagesSample.shop(), new Pick(Subject.PACK, "libpcre2-8-0")).sceneForTest();
        assertTrue(scene.chain());
        assertEquals("nginx", scene.left().get(0).name());
        assertTrue(scene.left().get(0).under().startsWith("asked for by nell"), scene.left().get(0).under());
        assertEquals(List.of("nginx"), names(scene, "run with it"));
    }

    @Test
    void whatIsGoneSinceIsNotDrawn() {
        assertNull(picture(PackagesSample.quiet(), new Pick(Subject.PACK, "gone")).sceneForTest());
        assertNull(picture(PackagesSample.quiet(), new Pick(Subject.UPDATE, "gone")).sceneForTest());
    }

    // Before something is done

    private static Scene change(PackageBook book, Job job, Forecast forecast, PackageLook look) {
        ChangePicture picture = new ChangePicture();
        picture.show(book, job, forecast, look, job.kind() == Kind.PURGE);
        Scene scene = picture.sceneForTest();
        List<Line> lines = picture.linesForTest(700);
        tied(new Pick(Subject.PACK, job.toString()), scene.right().stream().flatMap(group -> group.ends().stream()).toList(), lines.stream()
                .flatMap(line -> line.to().stream()).toList());
        return scene;
    }

    private static Forecast forecast(String words) {
        return Forecast.read(words);
    }

    @Test
    void whatLeavesStopsItsServicesAndLosesItsData() {
        PackagesSample.Server shop = PackagesSample.shop();
        Forecast forecast = forecast("""
                The following packages will be REMOVED:
                  postgresql postgresql-16* postgresql-common
                0 upgraded, 0 newly installed, 3 to remove and 0 not upgraded.
                After this operation, 50 MB disk space will be freed.
                """);
        assertEquals(Map.of("postgresql@16-main.service", 5432), ChangePicture.stops(shop.book(), forecast));
        PackageLook look = shop.looks().get("postgresql-16");
        assertEquals(List.of("/etc/postgresql", "/etc/postgresql-common", "/var/lib/postgresql/16", "/var/log/postgresql"), ChangePicture
                .lost(look));
        Scene purge = change(shop.book(), new Job(Kind.PURGE, List.of("postgresql-16")), forecast, look);
        assertEquals("leaves", purge.title());
        assertEquals(List.of("stop with it", "its settings and what it wrote", ""), purge.right().stream().map(Group::title).toList());
        assertTrue(end(purge, "//var/lib/postgresql/16").under().endsWith("deleted"));
        Scene remove = change(shop.book(), new Job(Kind.REMOVE, List.of("postgresql-16")), forecast, look);
        assertTrue(end(remove, "//var/lib/postgresql/16").under().endsWith("stays"), "its data only leave with its settings");
    }

    @Test
    void whatStartsAgainAndWhatGoesOnWithTheFormerOne() {
        PackagesSample.Server shop = PackagesSample.shop();
        Forecast forecast = forecast("""
                The following packages will be upgraded:
                  libssl3t64 nginx nginx-common openssl
                4 upgraded, 0 newly installed, 0 to remove and 0 not upgraded.
                """);
        Job job = new Job(Kind.ONE, List.of("openssl", "libssl3t64", "nginx", "nginx-common"));
        List<String> keep = ChangePicture.keep(shop.book(), job, forecast);
        assertTrue(keep.contains("redis-server.service") && keep.contains("ssh.service"), keep.toString());
        assertTrue(!keep.contains("nginx.service"), "its own package starts it again");
        Scene scene = change(shop.book(), job, forecast, null);
        assertEquals(List.of("start again by themselves"), scene.right().stream().map(Group::title).toList(), "nothing is said of the disk");
        assertEquals("changes", scene.title());
    }

    @Test
    void whatIsNewerThanWhatIsThereIsNotCalledGoingBack() {
        PackageBook book = PackagesSample.shop().book();
        Job back = book.at(book.pack("docker-ce"), "5:29.0.4-1~ubuntu.24.04~noble");
        assertEquals(List.of("docker-ce=5:29.0.4-1~ubuntu.24.04~noble"), back.names());
        Scene scene = change(book, back, forecast("The following packages will be DOWNGRADED:\n  docker-ce\n"), null);
        assertEquals("goes back", scene.title());
        Job on = new Job(Kind.BACK, List.of("docker-ce=5:29.1.3-1~ubuntu.24.04~noble"));
        assertEquals("changes", change(book, on, forecast("The following packages will be upgraded:\n  docker-ce\n"), null).title());
    }

    // What they are made of

    private static List<String> names(Scene scene, String group) {
        return scene.right().stream().filter(one -> one.title().equals(group)).flatMap(one -> one.ends().stream()).map(End::name).toList();
    }

    private static End end(Scene scene, String key) {
        return scene.right().stream().flatMap(group -> group.ends().stream()).filter(end -> end.key().equals(key)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + key + " in " + scene.right()));
    }
}
