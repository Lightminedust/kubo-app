package com.kubo.files;

import com.kubo.command.CommandEntry;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry.Type;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveReaderTest {

    private static CommandEntry ran(int code, String error) {
        return new CommandEntry(Instant.now(), "list", false, code, "", error, Duration.ofMillis(5));
    }

    private static ArchiveListing read(String output, String name, long packed, CommandEntry entry) {
        ArchiveReader reader = new ArchiveReader(null);
        byte[] bytes = output.getBytes(StandardCharsets.ISO_8859_1);
        // In odd pieces, as the network hands them over.
        for (int i = 0; i < bytes.length; i += 7) {
            reader.write(bytes, i, Math.min(7, bytes.length - i));
        }
        return reader.finish(name, packed, entry);
    }

    @Test
    void readsGnuTarLinesWithLinksAndEscapedNames() {
        String output = String.join("\n",
                "@@FORMAT tar.gz",
                "@@ENGINE gnu",
                "drwxr-xr-x alice/staff       0 2024-01-15 10:23:45 ./site/",
                "-rw-r--r-- alice/staff    1234 2024-01-15 10:23:45 ./site/index.html",
                "lrwxrwxrwx alice/staff       0 2024-01-15 10:23:45 ./site/latest -> index.html",
                "hrw-r--r-- alice/staff       0 2024-01-15 10:23:45 ./site/copy.html link to ./site/index.html",
                "-rw-r--r-- alice/staff       5 2024-01-15 10:23:45 ./site/caf\\303\\251 \\\\x.txt",
                "@@END 0", "");

        ArchiveListing listing = read(output, "site.tar.gz", 900, ran(0, ""));

        assertFalse(listing.failed());
        assertEquals(ArchiveFormat.TAR_GZ, listing.format());
        assertEquals("gnu", listing.engine());
        List<ArchiveMember> members = listing.members();
        assertEquals(5, members.size());
        assertEquals("site", members.get(0).path());
        assertEquals(Type.DIRECTORY, members.get(0).type());
        assertEquals("./site/index.html", members.get(1).stored());
        assertEquals(1234, members.get(1).size());
        assertEquals("alice", members.get(1).owner());
        assertEquals("staff", members.get(1).group());
        assertEquals("-rw-r--r--", members.get(1).permissions());
        assertEquals(Instant.parse("2024-01-15T10:23:45Z"), members.get(1).modified());
        assertEquals(Type.LINK, members.get(2).type());
        assertEquals("index.html", members.get(2).linkTarget());
        assertEquals("site/latest", members.get(2).path());
        assertTrue(members.get(3).hardLink());
        assertEquals("./site/index.html", members.get(3).linkTarget());
        assertEquals("site/café \\x.txt", members.get(4).path());
    }

    @Test
    void readsBusyBoxLinesAsTheyAre() {
        String output = "@@FORMAT tar\n@@ENGINE busybox\n"
                + "-rw-r--r-- 0/0        12 2023-05-01 08:00:00 etc/motd\n"
                + "crw-r--r-- 0/0       1,3 2023-05-01 08:00:00 dev/null\n"
                + "@@END 0\n";
        byte[] utf8 = "-rw-r--r-- 0/0 3 2023-05-01 08:00:00 été.txt\n".getBytes(StandardCharsets.UTF_8);

        ArchiveReader reader = new ArchiveReader(null);
        reader.write(output.substring(0, output.indexOf("@@END")).getBytes(StandardCharsets.ISO_8859_1));
        reader.write(utf8, 0, utf8.length);
        reader.write("@@END 0\n".getBytes(StandardCharsets.ISO_8859_1));
        ArchiveListing listing = reader.finish("etc.tar", 100, ran(0, ""));

        assertEquals(3, listing.members().size());
        assertEquals("etc/motd", listing.members().get(0).path());
        assertEquals(Type.OTHER, listing.members().get(1).type());
        assertEquals(0, listing.members().get(1).size());
        assertEquals("été.txt", listing.members().get(2).path());
    }

    @Test
    void readsZipinfoAndTellsEncryptedEntries() {
        String output = String.join("\n",
                "@@FORMAT zip",
                "@@ENGINE zipinfo",
                "Archive:  site.zip",
                "Zip file size: 1234 bytes, number of entries: 3",
                "drwxr-xr-x  3.0 unx        0 bx        0 stor 20240115.102345 site/",
                "-rw-r--r--  3.0 unx     1234 tx      567 defN 20240115.102345 site/index.html",
                "-rw-a--     6.3 fat      100 TX      120 defN 20240115.102345 site/secret.txt",
                "3 files, 1334 bytes uncompressed, 687 bytes compressed:  48.5%",
                "@@END 0", "");

        ArchiveListing listing = read(output, "site.zip", 1234, ran(0, ""));

        assertEquals(ArchiveFormat.ZIP, listing.format());
        assertEquals(0, listing.unread());
        assertEquals(3, listing.members().size());
        ArchiveMember index = listing.members().get(1);
        assertEquals(567, index.packed());
        assertFalse(index.encrypted());
        ArchiveMember secret = listing.members().get(2);
        assertTrue(secret.encrypted());
        assertEquals("", secret.permissions());
        assertTrue(listing.members().get(0).isDirectory());
    }

    @Test
    void readsKubosOwnPythonLines() {
        String name = ArchiveCommands.hex("docs/read me.txt");
        String output = "@@FORMAT zip\n@@ENGINE python\n"
                + "100644\t42\t30\t20240115.102345\t0\t0\t" + name + "\n"
                + "40755\t0\t0\t20240115.102345\t1\t0\t" + ArchiveCommands.hex("docs/") + "\n"
                + "@@END 0\n";

        ArchiveListing listing = read(output, "docs.zip", 200, ran(0, ""));

        assertEquals(2, listing.members().size());
        assertEquals("docs/read me.txt", listing.members().get(0).path());
        assertEquals("-rw-r--r--", listing.members().get(0).permissions());
        assertEquals(Type.DIRECTORY, listing.members().get(1).type());
    }

    @Test
    void oneCompressedFileIsItsOwnEntry() {
        ArchiveListing listing = read("@@FORMAT gz\n@@ENGINE single\n@@SIZE 52000\n@@END 0\n", "access.log.gz",
                3000, ran(0, ""));

        assertEquals(1, listing.members().size());
        assertEquals("access.log", listing.members().get(0).path());
        assertEquals(52000, listing.members().get(0).size());
        assertTrue(listing.members().get(0).sizeKnown());

        // gzip counts modulo 4 GiB: past that, its count is not trusted.
        ArchiveListing big = read("@@FORMAT gz\n@@ENGINE single\n@@SIZE 52000\n@@END 0\n", "dump.sql.gz",
                5_000_000_000L, ran(0, ""));
        assertFalse(big.members().get(0).sizeKnown());
    }

    @Test
    void saysWhatIsMissingDeniedOrNotAnArchive() {
        assertEquals("unzip", read("@@NEED unzip\n", "a.zip", 10, ran(0, "")).missing());
        assertTrue(read("@@DENIED\n", "a.zip", 10, ran(0, "")).failed());
        assertTrue(read("@@NOTARCHIVE\n", "a.tar", 10, ran(0, "")).failed());
        assertTrue(read("", "a.tar", 10, new CommandEntry(Instant.now(), "list", false, CommandEntry.NOT_RUN, "",
                "Timed out", Duration.ZERO)).error().contains("Timed out"));
    }

    @Test
    void aListingWithoutItsEndIsAFailureAndADamagedEndAWarning() {
        String start = "@@FORMAT tar.gz\n@@ENGINE gnu\n-rw-r--r-- a/a 1 2024-01-15 10:23:45 a.txt\n";

        assertTrue(read(start, "a.tar.gz", 10, ran(0, "")).failed());

        ArchiveListing damaged = read(start + "@@END 2\n", "a.tar.gz", 10,
                ran(0, "gzip: stdin: unexpected end of file\ntar: Child returned status 1\n"));
        assertFalse(damaged.failed());
        assertEquals(1, damaged.members().size());
        assertTrue(damaged.warning().contains("unexpected end of file"));

        ArchiveListing nothing = read("@@FORMAT tar.gz\n@@ENGINE gnu\n@@END 2\n", "a.tar.gz", 10,
                ran(0, "gzip: stdin: not in gzip format\n"));
        assertTrue(nothing.failed());
    }

    @Test
    void countsAsItReadsAndStopsAtTheLimit() {
        List<Integer> counts = new ArrayList<>();
        ArchiveReader reader = new ArchiveReader(counts::add);
        StringBuilder lines = new StringBuilder("@@FORMAT tar\n@@ENGINE busybox\n");
        for (int i = 0; i < 2500; i++) {
            lines.append("-rw-r--r-- 0/0 1 2024-01-15 10:23:45 f").append(i).append('\n');
        }
        reader.write(lines.toString().getBytes(StandardCharsets.ISO_8859_1));
        assertEquals(List.of(1000, 2000), counts);
        assertEquals(2500, reader.count());
    }

    @Test
    void decodesEscapesAndModes() {
        assertEquals("a\nb", ArchiveReader.decode("a\\nb", true));
        assertEquals("a\\nb", ArchiveReader.decode("a\\nb", false));
        assertEquals("é", ArchiveReader.decode("\\303\\251", true));
        assertEquals("drwxr-x---", ArchiveReader.symbolic(0750, true, false));
        assertEquals("-rw-------", ArchiveReader.symbolic(0600, false, false));
        assertNull(ArchiveReader.tar("total 12", true));
        assertNull(ArchiveReader.zipinfo("Archive:  x.zip"));
        assertNull(ArchiveReader.python("not\tenough"));
    }

    @Test
    void anArchiveCutShortIsSaidDamagedEvenWhenTarWasContent() {
        String output = "@@FORMAT tar.xz\n@@ENGINE gnu\n"
                + "-rw-r--r-- deploy/deploy    8392 2026-12-10 00:42 logs/access.log\n"
                + "@@END 0\n";

        ArchiveListing listing = read(output, "site.tar.xz", 600,
                ran(0, "xz: (stdin): Unexpected end of input\n@@BROKEN\n"));

        assertFalse(listing.failed());
        assertEquals(1, listing.members().size());
        assertEquals("xz: (stdin): Unexpected end of input", listing.warning());

        ArchiveListing quiet = read(output, "site.tar.xz", 600, ran(0, "@@BROKEN\n"));
        assertEquals("damaged", quiet.warning());

        ArchiveListing nothing = read("@@FORMAT tar.xz\n@@ENGINE gnu\n@@END 0\n", "site.tar.xz", 600,
                ran(0, "xz: (stdin): File format not recognized\n@@BROKEN\n"));
        assertTrue(nothing.failed());
        assertEquals("xz: (stdin): File format not recognized", nothing.error());
    }
}
