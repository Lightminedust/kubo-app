package com.kubo.files;

import com.kubo.files.FileFacts.Step;
import com.kubo.files.Reach.Pass;
import com.kubo.files.Reach.Who;
import com.kubo.model.files.FileTool;
import com.kubo.model.tools.PackageManager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileFactsTest {

    private static final String OUTPUT = String.join("\n",
            "@@stat",
            "regular file|1234|8|4096|640|-rw-r-----|alice|www-data|1000|33|5512|1|803|1726390000|1726390100|1726390200|0",
            "@@kind",
            "ASCII text",
            "text/plain",
            "us-ascii",
            "@@text",
            "12|0|23212f|0a",
            "@@shebang #!/bin/sh",
            "@@mount",
            "TARGET=\"/\" SOURCE=\"/dev/sda1\" FSTYPE=\"ext4\" OPTIONS=\"rw,relatime,noexec\"",
            "@@df 1000 250",
            "@@acl",
            "user::rw-",
            "user:deploy:r--",
            "group::r--",
            "other::---",
            "@@attr",
            "----i---------e------- /srv/app/run.sh",
            "@@cap",
            "@@nocap",
            "@@selinux ?",
            "@@walk",
            "/|755|root|root|0|0|directory| ",
            "/srv|755|root|root|0|0|directory|",
            "/srv/app|750|alice|www-data|1000|33|directory|",
            "/srv/app/run.sh|640|alice|www-data|1000|33|regular file|+",
            "@@me alice",
            "@@who",
            "alice|1000|alice,sudo",
            "www-data|33|www-data",
            "nobody|65534|nogroup",
            "alice|1000|alice,sudo",
            "");

    @Test
    void readsEverythingOfOneRoundTrip() {
        FileFacts facts = FileFacts.parse("/srv/app/run.sh", OUTPUT).orElseThrow();

        assertTrue(facts.stat().isFile());
        assertEquals(1234, facts.stat().size());
        assertEquals(4096, facts.stat().onDisk());
        assertEquals("640", facts.stat().octal());
        assertEquals(Instant.ofEpochSecond(1726390100), facts.stat().modified());
        assertEquals(null, facts.stat().born());
        assertEquals("text/plain", facts.mime());
        assertTrue(facts.isText());
        assertEquals(12, facts.text().lines());
        assertTrue(facts.text().endsWithNewline());
        assertFalse(facts.text().bom());
        assertEquals("#!/bin/sh", facts.text().shebang());
        assertEquals("/dev/sda1", facts.mount().source());
        assertTrue(facts.mount().has("noexec"));
        assertEquals(1000 * 1024, facts.diskSize());
        assertEquals(250 * 1024, facts.diskFree());
        assertTrue(facts.extendedAcl());
        assertEquals("----i---------e-------", facts.attributes());
        assertFalse(facts.capTool());
        assertEquals("", facts.selinux());
        assertEquals(4, facts.walk().size());
        assertTrue(facts.walk().get(3).acl());
        assertEquals("alice", facts.you().orElseThrow().name());
        assertEquals(List.of("www-data", "nobody"), facts.others().stream().map(FileFacts.Someone::name).toList());
    }

    @Test
    void nothingIsReadWithoutStat() {
        assertTrue(FileFacts.parse("/x", "@@kind\n@@nofile\n").isEmpty());
        FileFacts plain = FileFacts.parse("/x", "@@stat\nregular file|1|1|512|644|-rw-r--r--|a|a|1|1|1|1|1|1|1|1|1\n"
                + "@@kind\n@@nofile\n@@acl\n@@noacl\n@@attr\n@@noattr\n").orElseThrow();
        assertFalse(plain.fileTool());
        assertFalse(plain.aclTool());
        assertFalse(plain.attrTool());
        assertEquals("", plain.kind());
    }

    @Test
    void walksThePathTheWayTheKernelDoes() {
        List<Step> steps = FileFacts.parse("/srv/app/run.sh", OUTPUT).orElseThrow().walk();
        Who alice = new Who("alice", 1000, Set.of("alice", "sudo"), false);
        Who web = new Who("www-data", 33, Set.of("www-data"), false);
        Who nobody = new Who("nobody", 65534, Set.of("nogroup"), false);

        Reach.Lane mine = Reach.walk(alice, steps);
        assertEquals(List.of(Pass.YES, Pass.YES, Pass.YES), mine.through());
        assertEquals(Pass.YES, mine.read());
        assertEquals(Pass.YES, mine.write());
        assertEquals(Pass.NO, mine.run());

        // Past the ACL, a named user may have been given more or less: unknown, not guessed.
        Reach.Lane web1 = Reach.walk(web, steps);
        assertEquals(Pass.UNKNOWN, web1.read());

        Reach.Lane anyone = Reach.walk(nobody, steps);
        assertEquals(2, anyone.stopped());
        assertEquals(Pass.NO, anyone.read());

        Reach.Lane root = Reach.walk(Who.superuser(), steps);
        assertEquals(Pass.YES, root.write());
        assertEquals(Pass.NO, root.run());
    }

    @Test
    void anUnreadFolderMakesTheRestUnknown() {
        List<Step> steps = List.of(
                new Step("/", "755", "root", "root", 0, 0, "directory", false, true),
                new Step("/root", "", "", "", -1, -1, "", false, false),
                new Step("/root/a", "", "", "", -1, -1, "", false, false));
        Reach.Lane lane = Reach.walk(new Who("bob", 1001, Set.of("bob"), false), steps);
        assertEquals(List.of(Pass.YES, Pass.UNKNOWN), lane.through());
        assertEquals(Pass.UNKNOWN, lane.read());
    }

    @Test
    void readsFolderSizesHoldersAndOrigins() {
        FileFacts.FolderSize size = FileFacts.parseFolder("/srv/app", String.join("\n",
                "@@size 9000", "@@disk 12288", "@@files 3", "@@folders 1", "@@denied 0",
                "@@largest", "9000\t/srv/app", "8000\t/srv/app/big.bin", "1000\t/srv/app/lib",
                "@@types", "8000\t1\tbin", "1000\t2\t-", ""));
        assertEquals(9000, size.bytes());
        assertEquals(List.of("big.bin", "lib"), size.largest().stream().map(java.util.Map.Entry::getKey).toList());
        assertEquals("bin", size.kinds().get(0).ending());

        List<FileFacts.Holder> lsof = FileFacts.parseUsers("@@lsof\np812\ncnginx\nLwww-data\np900\ncpython3\nu0\n")
                .orElseThrow();
        assertEquals(2, lsof.size());
        assertEquals("www-data", lsof.get(0).user());
        assertEquals("0", lsof.get(1).user());
        assertTrue(FileFacts.parseUsers("@@none\n").isEmpty());
        List<FileFacts.Holder> fuser = FileFacts.parseUsers(
                "@@fuser\n                     USER        PID ACCESS COMMAND\n/var/log/syslog:     root        512 F.... rsyslogd\n")
                .orElseThrow();
        assertEquals(512, fuser.get(0).pid());
        assertEquals("rsyslogd", fuser.get(0).command());

        FileFacts.Origin origin = FileFacts.parseOrigin("/srv/app/data/x.db", String.join("\n",
                "@@package", "dpkg|nginx-common", "@@modified ??5??????",
                "@@git", "@@repo /srv/app", "@@branch main", "@@status  M", "@@last 1a2b3c|Alice|2024-01-15|Fix",
                "@@docker", "/web|/srv/app/data>/var/lib/data;/etc/x>/etc/x;", ""));
        assertEquals("nginx-common", origin.packageName());
        assertEquals("??5??????", origin.modified());
        assertEquals("main", origin.branch());
        assertEquals(List.of("web  /var/lib/data/x.db"), origin.containers());
    }

    @Test
    void walksEveryFolderFromTheTop() {
        assertEquals(List.of("/", "/srv", "/srv/app"), FileFacts.ancestry("/srv/app/"));
        assertEquals(List.of("/"), FileFacts.ancestry("/"));
    }

    @Test
    void toolsHaveTheirPackages() {
        assertEquals("xz-utils", FileTool.XZ.packageFor(PackageManager.APT));
        assertEquals("libcap2-bin", FileTool.GETCAP.packageFor(PackageManager.APT));
        assertEquals("libcap-utils", FileTool.GETCAP.packageFor(PackageManager.APK));
        assertEquals("psmisc", FileTool.FUSER.packageFor(PackageManager.DNF));
        assertEquals("", FileTool.ZIP.packageFor(PackageManager.NONE));
        assertEquals(FileTool.UNZIP, FileTool.of("unzip").orElseThrow());

        ServerTools tools = ServerTools.parse("@@have tar gzip python3 file\n@@tar gnu\n@@manager apt-get\n");
        assertTrue(tools.gnuTar());
        assertFalse(tools.infoZip());
        assertEquals(PackageManager.APT, tools.manager());
        assertEquals("", tools.missingToRead(ArchiveFormat.ZIP), "Python reads a zip");
        assertEquals("zip", tools.missingToWrite(ArchiveFormat.ZIP));
        assertEquals("xz", tools.missingToWrite(ArchiveFormat.TAR_XZ));
        assertEquals("", tools.missingToWrite(ArchiveFormat.TAR_GZ));
        assertTrue(ServerTools.unknown().has("zstd"));
    }
}
