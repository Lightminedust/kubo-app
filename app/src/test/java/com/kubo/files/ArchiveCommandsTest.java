package com.kubo.files;

import com.kubo.command.CommandEntry;
import com.kubo.files.ArchiveCommands.Extraction;
import com.kubo.files.ArchiveCommands.Placement;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry.Type;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.OptionalLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveCommandsTest {

    private static final ArchiveSource SITE = ArchiveSource.onDisk("/srv/site's.tar.gz", ArchiveFormat.TAR_GZ);

    private static ArchiveMember file(String stored) {
        return new ArchiveMember(ArchiveMember.clean(stored), stored, Type.FILE, 10, true, Instant.EPOCH, "", "",
                "", "", false, false, -1);
    }

    private static CommandEntry entry(int code, String output, String error) {
        return new CommandEntry(Instant.now(), "x", false, code, output, error, Duration.ofMillis(3));
    }

    @Test
    void aFingerprintIsReadStraightOutOfTheArchiveAndSaysWhenItBroke() {
        String script = ArchiveCommands.sum(SITE, "gnu", file("etc/nginx.conf"), "sha256");

        assertTrue(script.contains("'/srv/site'\\''s.tar.gz'"), script);
        assertTrue(script.contains("| sha256sum | cut -d ' ' -f 1"), script);
        assertTrue(script.contains("@@BROKEN"), script);
        assertThrows(IllegalArgumentException.class,
                () -> ArchiveCommands.sum(SITE, "gnu", file("a"), "crc32; rm -rf /"));
    }

    @Test
    void anExtractionGoesIntoAPlainAbsoluteFolder() {
        assertThrows(IllegalArgumentException.class,
                () -> new Extraction("srv", Placement.AUTO, "site", "", List.of(), List.of(), 0, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new Extraction("/srv/../etc", Placement.AUTO, "site", "", List.of(), List.of(), 0, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new Extraction("/", Placement.AUTO, "site", "", List.of(), List.of(), 0, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new Extraction("/srv", Placement.FOLDER, "a/b", "", List.of(), List.of(), 0, false, false));
        assertThrows(IllegalArgumentException.class,
                () -> new Extraction("/srv", Placement.MEMBER, "a", "", List.of(), List.of(), 0, false, false));
        new Extraction("/srv/", Placement.MERGE, "", "", List.of(), List.of(), 0, false, false);
        new Extraction("/srv", Placement.MEMBER, "nginx", ".conf", List.of(file("etc/nginx.conf")), List.of(), 0,
                false, false);
    }

    @Test
    void extractingQuotesEveryPathAndLeavesRefusedEntriesOut() {
        Extraction what = new Extraction("/srv/out put", Placement.AUTO, "site", "", List.of(),
                List.of(file("../evil")), 4096, false, false);

        String script = ArchiveCommands.extract(SITE, "gnu", what);

        assertTrue(script.contains("'/srv/site'\\''s.tar.gz'"), script);
        assertTrue(script.contains("D='/srv/out put'"));
        assertTrue(script.contains("--exclude='../evil'"));
        assertTrue(script.contains("mktemp -d \"$D/.kubo-extract.XXXXXX\""));
        assertTrue(script.contains(" -o"), "files belong to whoever extracts them");
        assertTrue(script.contains(ArchiveCommands.ROOM + "68 "), "4 KiB and the margin");
    }

    @Test
    void mergingKeepsWhatIsThereUnlessAskedToReplace() {
        String keep = ArchiveCommands.extract(SITE, "gnu",
                new Extraction("/srv", Placement.MERGE, "", "", List.of(), List.of(), 0, false, true));
        String replace = ArchiveCommands.extract(SITE, "gnu",
                new Extraction("/srv", Placement.MERGE, "", "", List.of(), List.of(), 0, true, true));

        assertTrue(keep.contains("$SK"));
        assertTrue(replace.contains("$OW"));
        assertFalse(keep.contains("mktemp"));
        assertFalse(keep.contains(" -o "), "as root, owners are kept when asked");
    }

    @Test
    void aZipIsReadByUnzipOrByPython() {
        ArchiveSource zip = ArchiveSource.onDisk("/srv/a.zip", ArchiveFormat.ZIP);
        ArchiveMember star = file("data/[x]*.csv");

        assertTrue(ArchiveCommands.read(zip, "zipinfo", star, 1000, false)
                .contains("unzip -p '/srv/a.zip' 'data/[[]x][*].csv' | head -c 1001"));
        assertTrue(ArchiveCommands.read(zip, "python", star, 1000, true)
                .contains("python3 -c \"$KZ\" cat '/srv/a.zip' " + ArchiveCommands.hex("data/[x]*.csv")
                        + " | tail -c 1000"));
        assertThrows(IllegalArgumentException.class, () -> ArchiveCommands.list(
                ArchiveSource.inside(SITE, "gnu", file("inner.zip"), ArchiveFormat.ZIP)));
    }

    @Test
    void anArchiveInsideAnotherIsReadThroughIt() {
        ArchiveSource inner = ArchiveSource.inside(SITE, "gnu", file("backups/old.tar.xz"), ArchiveFormat.TAR_XZ);

        String list = ArchiveCommands.list(inner);

        assertTrue(list.contains("{ gzip -dc -- '/srv/site'\\''s.tar.gz' | tar -x -O -f - $NW -- 'backups/old.tar.xz' "
                + "| xz -dc || echo '@@BROKEN' >&2; } | tar -t -v $TO -f -"), list);
        assertEquals("/srv/site's.tar.gz/backups/old.tar.xz", inner.treePath());
        assertEquals(1, inner.depth());
        assertEquals("/srv/site's.tar.gz", inner.file());
    }

    @Test
    void packingLeavesTheArchiveOutOfItselfAndNeverWritesOverUnlessAsked() {
        String tar = ArchiveCommands.compress("/srv", List.of("site", "-rf"), "/srv/site.tar.gz",
                ArchiveFormat.TAR_GZ, false);
        String zip = ArchiveCommands.compress("/srv", List.of("site"), "/srv/site.zip", ArchiveFormat.ZIP, true);

        assertTrue(tar.contains("--exclude='.site.tar.gz.kubo-part'"));
        assertTrue(tar.contains(" -- 'site' '-rf'"), "names can never be read as options");
        assertTrue(tar.contains("exit " + FileCommands.EXISTS_EXIT));
        assertTrue(tar.contains("| gzip -c > \"$P\""));
        assertTrue(zip.contains("zip -r -y \"$P\" './site' -x '*.site.zip.kubo-part'"));
        assertFalse(zip.contains("exit " + FileCommands.EXISTS_EXIT));
        assertThrows(IllegalArgumentException.class,
                () -> ArchiveCommands.compress("/srv", List.of(), "/srv/a.tar", ArchiveFormat.TAR, false));
        assertThrows(IllegalArgumentException.class,
                () -> ArchiveCommands.compress("/srv", List.of("a"), "/srv/a.gz", ArchiveFormat.GZ, false));
    }

    @Test
    void readsResultsRoomTestsAndMeasures() {
        assertEquals(new ArchiveCommands.Result(1, "/srv/my site"),
                ArchiveCommands.parseResult("x\n@@RESULT 0 /srv/old\n@@RESULT 1 /srv/my site\n").orElseThrow());
        assertTrue(ArchiveCommands.parseResult("@@RESULT nope").isEmpty());
        assertArrayEquals(new long[]{2048, 1024}, ArchiveCommands.parseRoom("@@ROOM 2 1\n").orElseThrow());

        ArchiveCommands.Test whole = ArchiveCommands.parseTest(entry(0, "  128\n", ""));
        assertTrue(whole.whole());
        assertEquals(OptionalLong.of(128), whole.entries());
        ArchiveCommands.Test broken = ArchiveCommands.parseTest(entry(0, "12\n",
                "gzip: stdin: unexpected end of file\n@@BROKEN\n"));
        assertFalse(broken.whole());
        assertEquals("gzip: stdin: unexpected end of file", broken.problem());

        ArchiveCommands.Measure measure = ArchiveCommands.parseMeasure(entry(0,
                "@@BYTES 5000\n@@ENTRIES 12\n@@UNREADABLE 1\n@@FREE 100\n@@WRITABLE\n", "")).orElseThrow();
        assertEquals(new ArchiveCommands.Measure(5000, 12, 1, 102400, true, false), measure);
        assertTrue(ArchiveCommands.parseMeasure(entry(0, "@@BYTES 1\n@@EXISTS\n", "")).orElseThrow().exists());
        assertEquals(-1, ArchiveCommands.parseMeasure(entry(0, "@@BYTES 1\n", "")).orElseThrow().unreadable());
        assertTrue(ArchiveCommands.parseMeasure(entry(3, "", "Permission denied")).isEmpty());
    }

    @Test
    void namesAndFormats() {
        assertEquals("a[[]1][*][?]", ArchiveCommands.zipPattern("a[1]*?"));
        assertEquals(ArchiveFormat.TAR_GZ, ArchiveFormat.ofName("Site.TGZ").orElseThrow());
        assertEquals(ArchiveFormat.GZ, ArchiveFormat.ofName("access.log.1.gz").orElseThrow());
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.ofName("app.jar").orElseThrow());
        assertTrue(ArchiveFormat.ofName(".gz").isEmpty());
        assertTrue(ArchiveFormat.ofName("notes.txt").isEmpty());
        assertEquals("site", ArchiveFormat.baseName("site.tar.gz"));
        assertEquals("access.log", ArchiveFormat.baseName("access.log.gz"));
        assertEquals("notes", ArchiveFormat.baseName("notes.txt"));
        assertEquals(ArchiveFormat.TAR_XZ, ArchiveFormat.XZ.withTar());
        assertEquals("unzip", ArchiveFormat.ZIP.reader());
        assertEquals("zip", ArchiveFormat.ZIP.writer());
        assertEquals("tar", ArchiveFormat.TAR.writer());
        assertEquals("zstd", ArchiveFormat.TAR_ZST.writer());
    }
}
