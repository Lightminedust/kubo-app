package com.kubo.ui.files;

import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BranchTreeTest {

    @Test
    void ancestryListsEveryFolderDownToThePath() {
        assertEquals(List.of("/home", "/home/nell"), BranchTree.ancestry("/home/nell"));
        assertEquals(List.of("/srv"), BranchTree.ancestry("/srv/"));
        assertTrue(BranchTree.ancestry("/").isEmpty());
    }

    @Test
    void startingOpensTheRootAndFollowsThePathAsFoldersArrive() {
        BranchTree tree = new BranchTree();
        RemoteEntry root = tree.start("/home/nell", "/home/nell");
        assertTrue(tree.open(0, root));

        assertNotNull(tree.deliver(listing("/", folder("/home"), folder("/etc")), "/", null));
        RemoteEntry home = tree.nextInChain(1);
        assertEquals("/home", home.path());
        assertTrue(tree.open(1, home));
        tree.deliver(listing("/home", folder("/home/nell")), "/home", null);

        assertEquals("/home/nell", tree.nextInChain(2).path());
        assertTrue(tree.chainDone());
        assertEquals(3, tree.size());
    }

    @Test
    void pathStopsWhenAFolderIsMissing() {
        BranchTree tree = new BranchTree();
        tree.open(0, tree.start("/home/nell", "/home/nell"));
        tree.deliver(listing("/", folder("/etc")), "/", null);

        assertNull(tree.nextInChain(1));
        assertTrue(tree.chainDone());
    }

    @Test
    void foldersComeFirstThenTheChosenOrder() {
        BranchTree tree = openedAt("/srv", RemoteEntry.folder("/srv/b").withChildCount(2), file("/srv/a.txt", 10),
                RemoteEntry.folder("/srv/A").withChildCount(5), file("/srv/z.log", 99));

        assertEquals(List.of("A", "b", "a.txt", "z.log"), names(tree.column(2).visible));
        tree.sort(2, BranchTree.SortKey.SIZE);
        assertEquals(List.of("A", "b", "z.log", "a.txt"), names(tree.column(2).visible));
        tree.sort(2, BranchTree.SortKey.SIZE);
        assertEquals(List.of("b", "A", "a.txt", "z.log"), names(tree.column(2).visible));
    }

    @Test
    void filterHidesFilesAndHiddenEntries() {
        BranchTree tree = openedAt("/srv", folder("/srv/app"), folder("/srv/.git"), file("/srv/run.sh", 1));

        assertEquals(List.of("app", "run.sh"), names(tree.column(2).visible));
        tree.setFilter(false, true);
        assertEquals(List.of(".git", "app"), names(tree.column(2).visible));
    }

    @Test
    void filteringOutAnOpenedFolderShortensThePath() {
        BranchTree tree = openedAt("/srv", folder("/srv/.git"));
        tree.setFilter(true, true);
        assertTrue(tree.open(2, tree.column(2).visible.get(0)));

        assertTrue(tree.setFilter(true, false));
        assertEquals(3, tree.size());
    }

    @Test
    void refreshRecordsWhatAppearedAndVanishedAndSelectsTheNewEntry() {
        BranchTree tree = openedAt("/srv", file("/srv/old.txt", 1), file("/srv/keep.txt", 1));
        tree.markRefreshing("/srv");
        tree.clock = 5;

        BranchTree.Delivery delivery = tree.deliver(listing("/srv", file("/srv/keep.txt", 1), file("/srv/new.txt", 1)),
                "/srv/keep.txt", "/srv/new.txt");

        assertTrue(delivery.refreshed());
        assertEquals("/srv/new.txt", delivery.toSelect().path());
        assertTrue(delivery.revealIndex() >= 0);
        BranchTree.Column column = tree.column(2);
        assertEquals(5.0, column.born.get("/srv/new.txt"));
        assertEquals("/srv/old.txt", column.ghosts.get(0).entry().path());
    }

    @Test
    void refreshClosesAFolderThatNoLongerExists() {
        BranchTree tree = openedAt("/srv", folder("/srv/app"));
        tree.open(2, tree.column(2).visible.get(0));
        tree.markRefreshing("/srv");

        BranchTree.Delivery delivery = tree.deliver(listing("/srv"), null, null);

        assertTrue(delivery.pathShortened());
        assertEquals(3, tree.size());
    }

    @Test
    void listingForAFolderNoLongerWaitedForIsIgnored() {
        BranchTree tree = openedAt("/srv");

        assertNull(tree.deliver(listing("/elsewhere"), null, null));
    }

    @Test
    void columnsAreCentredOnTheirOpenedParent() {
        BranchTree tree = openedAt("/srv", folder("/srv/a"), folder("/srv/b"), folder("/srv/c"));
        tree.layout();

        BranchTree.Column column = tree.column(2);
        double middle = tree.nodeY(column, 1);
        double parent = tree.nodeY(tree.column(1), BranchTree.indexOf(tree.column(1).visible, "/srv"));
        assertEquals(parent, middle, 1e-9);
    }

    @Test
    void clickOnANameHitsItsEntryButNotTheEmptySpaceBeyond() {
        BranchTree tree = openedAt("/srv", folder("/srv/app"));
        tree.layout();
        BranchTree.Column column = tree.column(2);
        double x = tree.columnX(2);
        double y = tree.nodeY(column, 0);

        BranchTree.Hit hit = tree.hitAt(x + 20, y, 1);
        assertEquals("/srv/app", hit.entry().path());
        double beyond = tree.lane(2) + 40;
        assertNull(tree.hitAt(x + beyond, y, 1));
        assertEquals(2, tree.spaceAt(x + beyond, y));
    }

    @Test
    void aColumnIsAsWideAsItsLongestRowAndMovesTheNextOnes() {
        BranchTree narrow = openedAt("/srv", folder("/srv/app"));
        BranchTree wide = openedAt("/srv", folder("/srv/app"),
                file("/srv/shop.example.com-access-2026-12-25-archive.log", 1));
        assertTrue(wide.lane(2) > narrow.lane(2));
        assertTrue(wide.lane(2) <= BranchTree.LANE_MOST);
        assertEquals(narrow.columnX(2), wide.columnX(2), 1e-9, "a column starts where the ones before it end");

        double before = narrow.lane(2);
        narrow.setUses(entry -> new PlaceWords.Use("site a-rather-long-name.shop.example.com", null));
        assertTrue(narrow.lane(2) > before, "the words beside a name need room too");
    }

    @Test
    void typingNarrowsTheLastFolderToTheNamesHoldingIt() {
        BranchTree tree = openedAt("/srv", folder("/srv/logs"), file("/srv/Server.LOG", 1), file("/srv/run.sh", 1));

        tree.narrow("log");
        assertEquals("log", tree.narrowed());
        assertEquals(List.of("logs", "Server.LOG"), names(tree.column(2).visible));
        tree.narrow("");
        assertEquals(3, tree.column(2).visible.size());
    }

    @Test
    void onceWeighedFoldersAndFilesAreOrderedTogether() {
        BranchTree tree = openedAt("/srv", folder("/srv/a"), folder("/srv/b"), file("/srv/big.iso", 500), file("/srv/c", 2));
        assertFalse(tree.wantsWeights(2), "by name, nothing is weighed");
        tree.sort(2, BranchTree.SortKey.SIZE);
        assertTrue(tree.wantsWeights(2));

        tree.weighing("/srv");
        assertFalse(tree.wantsWeights(2), "asked once");
        tree.weighed("/srv", java.util.Map.of("/srv/a", 10L, "/srv/b", 9_000L));
        assertEquals(List.of("b", "big.iso", "a", "c"), names(tree.column(2).visible));
        assertFalse(tree.wantsWeights(2));
    }

    @Test
    void namesStayReadableWhenTheTreeIsSeenFromAfar() {
        assertEquals(11, BranchTree.nameSize(1), 1e-9);
        assertEquals(9, BranchTree.nameSize(0.6), 1e-9);
        for (double zoom = 0.44; zoom <= 2.5; zoom += 0.01) {
            assertTrue(BranchTree.nameSize(zoom) >= 9);
        }
        for (double zoom = 0.05; zoom <= 0.9; zoom += 0.01) {
            assertTrue(BranchTree.nameSize(zoom) <= BranchTree.ROW * zoom, "a name is never taller than its row");
        }

        BranchTree tree = openedAt("/srv", folder("/srv/app"));
        tree.layout();
        double y = tree.nodeY(tree.column(2), 0);
        assertNotNull(tree.hitAt(tree.columnX(2) + 100, y, 0.4), "a name that is written can be clicked");
        assertNull(tree.hitAt(tree.columnX(2) + 100, y, 0.1), "too far out for names, only the mark");
    }

    @Test
    void namesCutShortKeepTheirEnd() {
        assertEquals("photos-2…-16.tgz", BranchPainter.cutMiddle("photos-2026-12-16.tgz", 16));
        assertEquals("a…z", BranchPainter.cutMiddle("abcdefxyz", 3));
        assertEquals("short", BranchPainter.cutMiddle("short", 5));
        assertEquals(12, BranchPainter.cutMiddle("shop-2026-12-16.sql.gz", 12).length());
    }

    @Test
    void removingTheLastColumnStopsAtTheRootListing() {
        BranchTree tree = openedAt("/srv", folder("/srv/app"));

        assertNotNull(tree.removeLast());
        assertNull(tree.removeLast());
    }

    @Test
    void whatWasReadStaysWhenTheServerDoesNotAnswer() {
        BranchTree tree = openedAt("/srv", folder("/srv/app"), file("/srv/run.sh", 1));
        tree.open(2, tree.column(2).visible.get(0));
        tree.deliver(listing("/srv/app", file("/srv/app/main.js", 1)), "/srv/app", null);

        assertEquals(1, tree.markRefreshing("/srv").size());
        BranchTree.Delivery delivery = tree.deliver(DirectoryListing.unread("/srv", "the line is cut"), "/srv/app", null);

        assertFalse(delivery.pathShortened());
        assertEquals(List.of("app", "run.sh"), names(tree.column(2).visible));
        assertEquals(List.of("main.js"), names(tree.column(3).visible));
        assertEquals("the line is cut", tree.column(2).missed);
        assertEquals("", tree.column(2).error);
        assertEquals(List.of("/srv"), tree.markMissed().stream().map(RemoteEntry::path).toList());
        assertTrue(tree.markMissed().isEmpty(), "asked once");

        tree.deliver(listing("/srv", folder("/srv/app")), "/srv/app", null);
        assertEquals("", tree.column(2).missed);
        assertEquals(List.of("app"), names(tree.column(2).visible));
        assertEquals(4, tree.size());
    }

    @Test
    void theWayDownGoesOnOnceTheServerHasAnswered() {
        BranchTree tree = new BranchTree();
        tree.open(0, tree.start("/home/nell", "/home/nell"));
        tree.deliver(DirectoryListing.unread("/", "the line is cut"), "/", null);
        assertNull(tree.nextInChain(1));
        assertFalse(tree.chainDone());

        assertEquals(List.of("/"), tree.markMissed().stream().map(RemoteEntry::path).toList());
        assertTrue(tree.column(1).loading);
        assertFalse(tree.deliver(listing("/", folder("/home")), "/", null).refreshed());
        assertEquals("/home", tree.nextInChain(1).path());
    }

    @Test
    void aFolderThatRefusesIsNotAskedAgain() {
        BranchTree tree = openedAt("/srv", folder("/srv/secret"));
        tree.open(2, tree.column(2).visible.get(0));
        tree.deliver(DirectoryListing.failed("/srv/secret", "Permission denied"), "/srv/secret", null);

        assertEquals("", tree.column(3).missed);
        assertTrue(tree.markMissed().isEmpty());
    }

    /**
     * Root, then "/" listed with {@code path}, then {@code path} opened and listed with {@code entries}.
     */
    private static BranchTree openedAt(String path, RemoteEntry... entries) {
        BranchTree tree = new BranchTree();
        tree.open(0, tree.start("/", "/"));
        tree.deliver(listing("/", folder(path)), "/", null);
        tree.open(1, tree.column(1).visible.get(0));
        tree.deliver(listing(path, entries), path, null);
        return tree;
    }

    private static DirectoryListing listing(String path, RemoteEntry... entries) {
        return new DirectoryListing(path, List.of(entries), false, "");
    }

    private static RemoteEntry folder(String path) {
        return RemoteEntry.folder(path).withChildCount(0);
    }

    private static RemoteEntry file(String path, long size) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return new RemoteEntry(name, path, RemoteEntry.Type.FILE, size, Instant.EPOCH, "-rw-r--r--", "x", "x", "",
                RemoteEntry.UNKNOWN, true);
    }

    private static List<String> names(List<RemoteEntry> entries) {
        return entries.stream().map(RemoteEntry::name).toList();
    }
}
