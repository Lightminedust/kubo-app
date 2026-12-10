package com.kubo.ui.files;

import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveCommands.Placement;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.ArchiveListing;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveFormsTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 9, 14, 12);

    private static RemoteEntry entry(String name, RemoteEntry.Type type) {
        return new RemoteEntry(name, "/srv/" + name, type, 10, Instant.EPOCH, "", "", "", "", RemoteEntry.UNKNOWN,
                true);
    }

    private static ArchiveMember member(String path, RemoteEntry.Type type, long size) {
        return new ArchiveMember(path, path, type, size, true, Instant.EPOCH, "", "", "", "", false, false, -1);
    }

    private static ArchiveIndex index(String path, ArchiveFormat format, ArchiveMember... members) {
        return ArchiveIndex.of(path, new ArchiveListing(format, format.isSingle() ? "single" : "gnu",
                List.of(members), false, 0, "", "", ""));
    }

    @Test
    void anArchiveMadeHereIsNamedAfterWhatItPacksAndTheTimeNeverOverAnother() {
        assertEquals("site", PackForm.base(entry("site", RemoteEntry.Type.DIRECTORY)));
        assertEquals("site.v2", PackForm.base(entry("site.v2", RemoteEntry.Type.DIRECTORY)));
        assertEquals("notes", PackForm.base(entry("notes.txt", RemoteEntry.Type.FILE)));
        assertEquals("access", PackForm.base(entry("access.log.gz", RemoteEntry.Type.FILE)));
        assertEquals(".bashrc", PackForm.base(entry(".bashrc", RemoteEntry.Type.FILE)));

        assertEquals("site-20261209-1412.tar.gz", PackForm.freeName(List.of(), "site", ArchiveFormat.TAR_GZ, NOW));
        assertEquals("site-20261209-1412-3.zip", PackForm.freeName(List.of(
                entry("site-20261209-1412.zip", RemoteEntry.Type.FILE),
                entry("site-20261209-1412-2.zip", RemoteEntry.Type.FILE)), "site", ArchiveFormat.ZIP, NOW));
    }

    @Test
    void everythingLandsInItsOwnFolderAndAFileAloneBesideTheRest() {
        ArchiveIndex site = index("/srv/site.tar.gz", ArchiveFormat.TAR_GZ,
                member("site/a.html", RemoteEntry.Type.FILE, 100), member("site/b.css", RemoteEntry.Type.FILE, 20));

        ArchiveCommands.Extraction all = UnpackForm.whole(site, "site.tar.gz", "/srv", Placement.AUTO,
                UnpackForm.folderName("site.tar.gz"), false, false);

        assertEquals(Placement.AUTO, all.placement());
        assertEquals("site", all.name());
        assertEquals(120, all.bytes());
        assertTrue(all.members().isEmpty());

        ArchiveIndex log = index("/srv/access.log.gz", ArchiveFormat.GZ,
                member("access.log", RemoteEntry.Type.FILE, 5000));
        ArchiveCommands.Extraction one = UnpackForm.whole(log, "access.log.gz", "/srv", Placement.AUTO, "x",
                true, false);

        assertEquals(Placement.MEMBER, one.placement());
        assertEquals("access", one.name());
        assertEquals(".log", one.ending());
        assertEquals(1, one.members().size());
    }

    @Test
    void oneEntryLandsUnderANameOfItsOwnWithWhatItHolds() {
        ArchiveIndex site = index("/srv/site.tar.gz", ArchiveFormat.TAR_GZ,
                member("site/css", RemoteEntry.Type.DIRECTORY, 0), member("site/css/a.css", RemoteEntry.Type.FILE, 30),
                member("site/css/b.css", RemoteEntry.Type.FILE, 12), member("site/nginx.conf", RemoteEntry.Type.FILE, 7));
        ArchiveMember css = site.member("site/css").orElseThrow();

        ArchiveCommands.Extraction folder = UnpackForm.member(site, css, "/tmp", false);

        assertEquals(Placement.MEMBER, folder.placement());
        assertEquals("css", folder.name());
        assertEquals("", folder.ending());
        assertEquals(42, folder.bytes());
        assertTrue(UnpackForm.count(site, css) >= 3);

        ArchiveCommands.Extraction file = UnpackForm.member(site, site.member("site/nginx.conf").orElseThrow(),
                "/tmp", true);
        assertEquals("nginx", file.name());
        assertEquals(".conf", file.ending());
        assertTrue(file.keepOwners());
    }

    @Test
    void namesSplitAtTheirLastDotUnlessHidden() {
        assertEquals(List.of("access", ".log"), List.of(UnpackForm.split("access.log")));
        assertEquals(List.of(".env", ""), List.of(UnpackForm.split(".env")));
        assertEquals(List.of("README", ""), List.of(UnpackForm.split("README")));
        assertEquals("site", UnpackForm.folderName("site.tar.gz"));
        assertEquals("extracted", UnpackForm.folderName("...tar.gz"));
    }
}
