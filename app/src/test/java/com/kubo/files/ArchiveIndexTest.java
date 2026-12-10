package com.kubo.files;

import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.files.RemoteEntry.Type;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveIndexTest {

    private static ArchiveMember file(String stored, long size) {
        return new ArchiveMember(ArchiveMember.clean(stored), stored, Type.FILE, size, true, Instant.EPOCH,
                "-rw-r--r--", "alice", "staff", "", false, false, -1);
    }

    private static ArchiveMember folder(String stored) {
        return new ArchiveMember(ArchiveMember.clean(stored), stored, Type.DIRECTORY, 0, true, Instant.EPOCH,
                "drwxr-xr-x", "alice", "staff", "", false, false, -1);
    }

    private static ArchiveMember link(String stored, String target) {
        return new ArchiveMember(ArchiveMember.clean(stored), stored, Type.LINK, 0, true, Instant.EPOCH,
                "lrwxrwxrwx", "alice", "staff", target, false, false, -1);
    }

    private static ArchiveIndex index(ArchiveMember... members) {
        return ArchiveIndex.of("/srv/site.tar.gz",
                new ArchiveListing(ArchiveFormat.TAR_GZ, "gnu", List.of(members), false, 0, "", "", ""));
    }

    @Test
    void foldersOnlyNamedByTheirFilesAreThereAllTheSame() {
        ArchiveIndex index = index(file("./site/css/main.css", 300), file("./site/index.html", 100));

        assertEquals(List.of("site"), index.children("").stream().map(ArchiveMember::name).toList());
        assertEquals(List.of("css", "index.html"), index.children("site").stream().map(ArchiveMember::name).toList());
        // The folder is asked for as the archive stores names, "./" included.
        assertEquals("./site/css", index.member("site/css").orElseThrow().stored());
        assertEquals(2, index.folders());
        assertEquals(2, index.files());
        assertEquals(400, index.bytes());
        assertEquals(Optional.of("site"), index.singleTop());
    }

    @Test
    void treePathsAndListingsReadLikeFoldersOfTheServer() {
        ArchiveIndex index = index(folder("site/"), file("site/a.txt", 5), file("site/b.txt", 6));

        assertEquals(Optional.of(""), index.inner("/srv/site.tar.gz"));
        assertEquals(Optional.of("site/a.txt"), index.inner("/srv/site.tar.gz/site/a.txt"));
        assertEquals(Optional.empty(), index.inner("/srv/site.tar.gzip"));

        DirectoryListing top = index.listing("");
        assertEquals("/srv/site.tar.gz", top.path());
        RemoteEntry site = top.entries().get(0);
        assertEquals("/srv/site.tar.gz/site", site.path());
        assertTrue(site.isDirectory());
        assertEquals(2, site.childCount());

        assertEquals("/srv/site.tar.gz/site/a.txt", index.listing("site").entries().get(0).path());
        assertTrue(index.listing("site/a.txt").failed());
    }

    @Test
    void entriesClimbingOutOrThroughALinkAreNeverShown() {
        ArchiveIndex index = index(
                file("../../etc/passwd", 10),
                link("out", "/etc"),
                file("out/cron.d/job", 10),
                link("up", "../.."),
                link("ok", "a.txt"),
                file("a.txt", 3));

        assertEquals(List.of("a.txt", "ok", "out", "up"),
                index.children("").stream().map(ArchiveMember::name).sorted().toList());
        assertEquals(ArchiveIndex.Risk.PARENT, ArchiveIndex.riskOf(file("../../etc/passwd", 1)));
        assertEquals(ArchiveIndex.Risk.LINK_OUT, index.risk(index.member("out").orElseThrow()));
        assertEquals(ArchiveIndex.Risk.LINK_OUT, index.risk(index.member("up").orElseThrow()));
        assertEquals(ArchiveIndex.Risk.NONE, index.risk(index.member("ok").orElseThrow()));
        assertEquals(ArchiveIndex.Risk.THROUGH_LINK, index.risk(index.member("out/cron.d/job").orElseThrow()));
        assertEquals(List.of("../../etc/passwd", "out/cron.d/job"),
                index.refused().stream().map(ArchiveMember::stored).sorted().toList());
        assertTrue(index.search("job", 10).isEmpty());
    }

    @Test
    void theLastEntryOfAPathWinsButAFolderStaysAFolder() {
        ArchiveIndex index = index(file("a.txt", 1), file("a.txt", 2), folder("d/"), file("d", 9));

        assertEquals(2, index.member("a.txt").orElseThrow().size());
        assertTrue(index.member("d").orElseThrow().isDirectory());
    }

    @Test
    void findsByNameBeforePathAndResolvesLinks() {
        ArchiveIndex index = index(file("conf/nginx.conf", 1), file("nginx/readme", 1), link("current", "conf"),
                link("loop", "loop"), link("cfg", "current/nginx.conf"));

        // Names holding the text first, then paths only passing through a folder that does.
        assertEquals(List.of("conf/nginx.conf", "nginx", "nginx/readme"),
                index.search("nginx", 10).stream().map(ArchiveMember::path).toList());
        assertEquals(3, index.count("NGINX"));
        assertEquals(1, index.search("nginx", 1).size());
        assertEquals("conf", index.resolve(index.member("current").orElseThrow()).orElseThrow().path());
        assertEquals(Optional.empty(), index.resolve(index.member("loop").orElseThrow()));
    }

    @Test
    void underAFolderIsTheFolderThenEverythingInIt() {
        ArchiveIndex index = index(file("site/a.txt", 5), file("site/sub/b.txt", 7), file("other.txt", 1));

        assertEquals(List.of("site", "site/a.txt", "site/sub/b.txt", "site/sub"),
                index.under("site").stream().map(ArchiveMember::path).toList());
        assertEquals(12, index.bytesUnder("site"));
        assertEquals(13, index.bytesUnder(""));
    }

    @Test
    void normalizesAndPrefixes() {
        assertEquals("a/c", ArchiveIndex.normalize("a/b/../c"));
        assertNull(ArchiveIndex.normalize("a/../../b"));
        assertEquals("./site/css", ArchiveIndex.storedPrefix("./site/css/a.css", 2));
        assertEquals("/abs", ArchiveIndex.storedPrefix("/abs/x", 1));
        assertTrue(index(file("a", 1)).sizesKnown());
    }
}
