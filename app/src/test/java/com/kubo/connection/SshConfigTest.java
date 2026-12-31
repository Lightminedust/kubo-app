package com.kubo.connection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SshConfigTest {

    private static final String HOME = Path.of("/home/nell").toString();

    @Test
    void eachHostTakesTheFirstValueFoundAndTheDefaultsAtTheBottom() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                # my servers
                Host shop
                    HostName 203.0.113.10
                    User deploy
                    Port 2222
                    IdentityFile ~/.ssh/shop_ed25519

                Host bastion
                    HostName bastion.example.com
                    User jump

                Host db internal-*
                    HostName 10.0.0.12
                    ProxyJump bastion

                Host old
                    HostName old.example.com
                    ProxyCommand ssh -W %h:%p gate

                Host *
                    User nell
                    IdentityFile ~/.ssh/id_ed25519
                    Port 22
                """, "nell", HOME);
        assertEquals(List.of("shop", "bastion", "db", "old"), hosts.stream().map(SshConfig.Host::alias).toList(),
                "internal-* is a pattern, not a host");
        SshConfig.Host shop = hosts.get(0);
        assertEquals("deploy@203.0.113.10:2222", shop.target().toString().replace(" ", ""));
        assertEquals(Path.of(HOME, ".ssh", "shop_ed25519").toString(), shop.identityFile());
        SshConfig.Host bastion = hosts.get(1);
        assertEquals("jump", bastion.user(), "its own User comes before the one of Host *");
        assertEquals(Path.of(HOME, ".ssh", "id_ed25519").toString(), bastion.identityFile(), "from Host *");
        SshConfig.Host db = hosts.get(2);
        assertEquals("10.0.0.12", db.hostName());
        assertEquals("nell", db.user());
        assertEquals("jump@bastion.example.com", db.jump(), "the alias of the jump is resolved");
        assertEquals("nell@gate", hosts.get(3).jump(), "an ssh -W is a server in between, and Host * is for it as well");
        assertEquals("", hosts.get(3).note());
    }

    @Test
    void aJumpWrittenOutAndNegatedPatternsAreReadAsSshReadsThem() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host web
                    HostName web.internal
                    ProxyJump admin@gate.example.com:2200,second

                Host * !web
                    User other
                """, "nell", HOME);
        SshConfig.Host web = hosts.get(0);
        assertEquals("admin@gate.example.com:2200,other@second", web.jump(), "all of them, the nearest first");
        assertEquals("", web.note());
        assertEquals("nell", web.user(), "Host * !web does not apply to web; the local name does");
        assertTrue(SshConfig.parseForTest("", "nell", HOME).isEmpty());
    }

    @Test
    void aProxyCommandIsAServerInBetweenWhenItIsAnSsh() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host bastion
                    HostName 203.0.113.5
                    User jump
                    Port 2222
                Host inner
                    HostName 10.0.0.12
                    ProxyCommand ssh -q -i ~/.ssh/bastion.pem -W %h:%p ubuntu@bastion.example.com
                Host old
                    HostName 10.0.0.13
                    ProxyCommand ssh bastion nc %h %p
                Host far
                    HostName 10.0.0.14
                    ProxyCommand ssh -J bastion -W [%h]:%p deploy@10.0.0.2
                Host cloud
                    HostName i-0abc
                    ProxyCommand aws ssm start-session --target %h --document-name AWS-StartSSHSession
                Host straight
                    HostName 10.0.0.15
                    ProxyCommand none
                Host first
                    HostName 10.0.0.16
                    ProxyJump none
                    ProxyCommand ssh -W %h:%p bastion
                """, "nell", HOME);
        SshConfig.Host inner = hosts.get(1);
        assertEquals("ubuntu@bastion.example.com", inner.jump());
        assertEquals(Path.of(HOME, ".ssh", "bastion.pem").toAbsolutePath().toString(), Path.of(inner.jumpKey()).toAbsolutePath().toString(),
                "the key of the bastion, not of the server");
        assertEquals("", inner.identityFile());
        assertEquals("jump@203.0.113.5:2222", hosts.get(2).jump(), "nc on the bastion does the same");
        assertEquals("jump@203.0.113.5:2222,deploy@10.0.0.2", hosts.get(3).jump());
        assertEquals("", hosts.get(4).jump());
        assertTrue(hosts.get(4).note().contains("ProxyCommand"), "that is said, not left out");
        assertEquals("", hosts.get(5).jump() + hosts.get(5).note());
        assertEquals("", hosts.get(6).jump(), "ProxyJump none comes first");
    }

    /** Each of these was asked to ssh itself, with "ssh -G". */
    @Test
    void theLinesAreCutAsSshCutsThem() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host first second # the two of them
                    HostName "10.0.0.9"   # behind the wall
                    IdentityFile "~/.ssh/with space"
                Host=third
                    HostName = %h.example.com
                    User=nell
                    IdentityFile none
                \tHost fourth
                \tport 2022
                """, "alex", HOME);
        assertEquals(List.of("first", "second", "third", "fourth"), hosts.stream().map(SshConfig.Host::alias).toList(), "a comment is no name");
        assertEquals("10.0.0.9", hosts.get(0).hostName());
        assertEquals(Path.of(HOME, ".ssh", "with space").toString(), hosts.get(0).identityFile());
        assertEquals("nell@third.example.com:22", hosts.get(2).target().toString());
        assertEquals("", hosts.get(2).identityFile(), "none is no file");
        assertEquals(2022, hosts.get(3).port());
        assertEquals(List.of("\\\\.\\pipe\\agent"), SshConfigFile.words("\"\\\\.\\pipe\\agent\" # Pageant writes two"));
        assertEquals(List.of("C:\\keys\\a b", "c d", "e"), SshConfigFile.words("C:\\keys\\a\\ b 'c d' e #f"));
    }

    @Test
    void aMatchCountsForWhatIsKnownAndSaysWhatIsNot() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host web
                    HostName 10.0.0.11
                Host db
                    HostName 10.0.0.12
                Match host 10.0.0.11
                    User matched
                Match originalhost db,other user alex
                    Port 2201
                Match !host 10.0.0.11 exec "ping -c1 gate"
                    ProxyJump gate
                Match final host=10.0.0.12
                    User late
                Match all
                    User everyone
                """, "alex", HOME);
        assertEquals("matched@10.0.0.11:22", hosts.get(0).target().toString());
        assertEquals("", hosts.get(0).skipped(), "that block is not for this one");
        assertEquals("everyone@10.0.0.12:2201", hosts.get(1).target().toString(), "final comes once the rest is read");
        assertEquals("", hosts.get(1).jump(), "a command of the file is not run");
        assertEquals("exec ping -c1 gate", hosts.get(1).skipped());
    }

    @Test
    void anIncludeGivesTheHostBack(@TempDir Path temp) throws Exception {
        Path folder = Files.createDirectories(temp.resolve(".ssh/conf.d/team"));
        Files.writeString(folder.resolve("web.conf"), "Port 2201\nHost inner\n  HostName 10.9.9.9\n");
        Files.writeString(folder.resolve("db.conf"), "Host db\n  HostName 10.0.0.12\n  IdentityFile ~/.ssh/db\n");
        Files.writeString(temp.resolve(".ssh/db"), "a key");
        Files.writeString(temp.resolve(".ssh/id_ed25519"), "a key");
        Path file = temp.resolve(".ssh/config");
        Files.writeString(file, "Include conf.d/*/db.conf\nHost web\n  HostName 10.0.0.1\n  Include conf.d/team/web.conf\n  User after\nInclude config\n");
        SshConfig.Reading read = SshConfig.look(file);
        assertEquals(List.of("db", "web"), read.hosts().stream().map(SshConfig.Host::alias).toList(),
                "inner is said for web only: nobody can ask for it");
        assertEquals("after@10.0.0.1:2201", read.hosts().get(1).target().toString());
        assertEquals(temp.resolve(".ssh/db").toString(), read.hosts().get(0).identityFile(), "~ is the folder this .ssh lies in");
        assertEquals(temp.getFileName().toString(), read.hosts().get(0).user(), "and its owner signs in");
        assertEquals(List.of(temp.resolve(".ssh/id_ed25519")), read.usual());
        assertEquals(SshConfig.Problem.ABSENT, SshConfig.look(temp.resolve("none")).problem());
    }

    @Test
    void theFirstKeyThatIsThereIsTaken(@TempDir Path temp) throws Exception {
        Files.createDirectories(temp.resolve(".ssh"));
        Files.writeString(temp.resolve(".ssh/web-alex"), "a key");
        Path file = temp.resolve(".ssh/config");
        Files.writeString(file, "Host web gone\n  IdentityFile ~/.ssh/missing\nHost web\n  IdentityFile ~/.ssh/%n-%r\nHost *\n  User alex\n");
        List<SshConfig.Host> hosts = SshConfig.read(file);
        assertEquals(temp.resolve(".ssh/web-alex").toString(), hosts.get(0).identityFile());
        assertEquals(temp.resolve(".ssh/missing").toString(), hosts.get(1).identityFile(), "none is there: the one it names is said");
        assertFalse(hosts.get(1).opensWithFile());
    }

    @Test
    void anAccentOrAnotherEncodingHidesNothing(@TempDir Path temp) throws Exception {
        String text = "# serveurs de la bo\u00eete\r\nHost web\r\n  HostName 10.0.0.1\r\n";
        Path file = temp.resolve("config");
        for (byte[] bytes : List.of(text.getBytes(StandardCharsets.UTF_8), text.getBytes(StandardCharsets.ISO_8859_1),
                ("\ufeff" + text).getBytes(StandardCharsets.UTF_8), ("\ufeff" + text).getBytes(StandardCharsets.UTF_16LE),
                ("\ufeff" + text).getBytes(StandardCharsets.UTF_16BE))) {
            Files.write(file, bytes);
            assertEquals(List.of("web"), SshConfig.read(file).stream().map(SshConfig.Host::alias).toList());
        }
    }

    @Test
    void aBastionBehindAnotherOneAndOneSentThroughItself() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host inner
                    HostName 10.0.0.3
                    ProxyJump second
                Host second
                    HostName 10.0.0.2
                Host bastion
                    HostName 203.0.113.5
                Host *
                    User deploy
                    ProxyJump bastion
                """, "nell", HOME);
        assertEquals("deploy@203.0.113.5,deploy@10.0.0.2", hosts.get(0).jump(), "ssh follows what the file says of the first one");
        assertEquals("deploy@203.0.113.5", hosts.get(1).jump());
        assertEquals("", hosts.get(2).jump());
    }

    @Test
    void severalNamesAreOneServerAndAPlaceForCodeIsNone() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host web web1 web.example.com
                    HostName 10.0.0.1
                Host root-web
                    HostName 10.0.0.1
                    User root
                Host github.com
                    IdentityFile ~/.ssh/github
                Host forge
                    HostName git.example.com
                    User git
                """, "nell", HOME);
        List<SshConfig.Server> servers = SshConfig.servers(hosts);
        assertEquals(List.of("web", "root-web", "github.com", "forge"), servers.stream().map(one -> one.host().alias()).toList());
        assertEquals(List.of("web1", "web.example.com"), servers.get(0).also());
        assertEquals(List.of(false, false, true, true), servers.stream().map(one -> one.host().forge()).toList());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aPathOfGitOrOfTheLinuxBesideWindowsIsOpenedFromHere() {
        Path here = Path.of("C:\\Users\\nell");
        Path linux = Path.of("\\\\wsl$\\Debian\\home\\nell");
        assertEquals("C:/Users/nell/.ssh/id", SshConfig.local("/c/Users/nell/.ssh/id", here));
        assertEquals("D:/keys/id", SshConfig.local("/mnt/d/keys/id", linux));
        assertEquals(Path.of("\\\\wsl$\\Debian\\home\\nell\\.ssh\\id"), Path.of(SshConfig.local("/home/nell/.ssh/id", linux)));
        assertEquals("/home/nell/.ssh/id", SshConfig.local("/home/nell/.ssh/id", here), "no such root here: said as it is written");
        assertEquals("C:/keys/id", SshConfig.local("C:/keys/id", linux));
    }
}
