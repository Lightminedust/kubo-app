package com.kubo.trust;

import com.kubo.model.users.AuthorizedKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrustTest {

    /** A key's base64 form, different for every seed. */
    private static String blob(int seed) {
        byte[] type = "ssh-ed25519".getBytes(StandardCharsets.US_ASCII);
        ByteBuffer buffer = ByteBuffer.allocate(4 + type.length + 4 + 32);
        buffer.putInt(type.length).put(type).putInt(32);
        for (int i = 0; i < 32; i++) {
            buffer.put((byte) (seed * 31 + i));
        }
        return Base64.getEncoder().encodeToString(buffer.array());
    }

    private static String print(int seed) {
        return AuthorizedKey.fingerprint(blob(seed));
    }

    private static String line(String... fields) {
        return String.join("\t", fields);
    }

    /** web-01 read as root: deploy holds key 2 and may sudo without a password; root lets in this PC's key 1. */
    private static String web() {
        return String.join("\n",
                line("ME", "root", "web-01", "0"),
                "SSHDREAD",
                line("SSHD", "permitrootlogin prohibit-password"),
                line("SSHD", "pubkeyauthentication yes"),
                line("SSHD", "authorizedkeysfile .ssh/authorized_keys .ssh/authorized_keys2"),
                line("ACCOUNT", "root", "0", "/root", "/bin/bash"),
                line("DOOR", "root", "/root/.ssh/authorized_keys", "0", "ssh-ed25519 " + blob(1) + " me@pc"),
                line("GROUPS", "root", "root"),
                line("ACCOUNT", "deploy", "1000", "/home/deploy", "/bin/bash"),
                line("HELD", "deploy", "/home/deploy/.ssh/id_ed25519", "600", "bare",
                        "ssh-ed25519 " + blob(2) + " deploy@web-01", ""),
                line("HELD", "deploy", "/home/deploy/.kubo/links/db/key", "644", "bare", "",
                        "256 " + print(5) + " kubo link db (ED25519)"),
                line("DOOR", "deploy", "/home/deploy/.ssh/authorized_keys", "2", "ssh-ed25519 " + blob(1) + " me@pc"),
                line("GROUPS", "deploy", "deploy sudo"),
                line("SUDO", "deploy", "    (ALL) NOPASSWD: ALL"),
                "END");
    }

    /** db-01 read as root: root keeps a door for deploy@web-01's key and one for a key nobody here holds. */
    private static String db(String rootLogin) {
        return String.join("\n",
                line("ME", "root", "db-01", "0"),
                "SSHDREAD",
                line("SSHD", "permitrootlogin " + rootLogin),
                line("ACCOUNT", "root", "0", "/root", "/bin/bash"),
                line("DOOR", "root", "/root/.ssh/authorized_keys", "0",
                        "from=\"10.0.0.0/8,192.168.1.2\",no-pty ssh-ed25519 " + blob(2) + " deploy@web-01"),
                line("DOOR", "root", "/root/.ssh/authorized_keys", "3", "ssh-ed25519 " + blob(9) + " ci@runner"),
                line("GROUPS", "root", "root"),
                line("ACCOUNT", "backup", "1001", "/home/backup", "/bin/sh"),
                line("DOOR", "backup", "/home/backup/.ssh/authorized_keys", "0", "ssh-ed25519 " + blob(9) + " ci@runner"),
                line("GROUPS", "backup", "backup"),
                "END");
    }

    private static List<Held> pc() {
        return List.of(new Held("", "C:/Users/me/.ssh/id_ed25519", "", true, print(1), "ssh-ed25519", "me@pc"),
                new Held("", "C:/Users/me/.ssh/old", "", false, print(7), "ssh-ed25519", ""));
    }

    private static TrustGraph graph(String rootLogin) {
        return TrustGraph.of(List.of(TrustGraph.Place.pc(pc()),
                new TrustGraph.Place("s0", "web-01", false, ServerTrust.parse(web()), List.of(), "root", print(1), ""),
                new TrustGraph.Place("s1", "db-01", false, ServerTrust.parse(db(rootLogin)), List.of(), "", "", ""),
                new TrustGraph.Place("s2", "cache-01", false, null, List.of(), "", "", "not open")));
    }

    // Reading

    @Test
    void readsKeysDoorsAndPowersAsTheServerPrintedThem() {
        ServerTrust read = ServerTrust.parse(web());
        assertEquals("root", read.me());
        assertEquals("web-01", read.hostname());
        assertTrue(read.root());
        assertTrue(read.complete());
        assertTrue(read.gate().read());
        assertEquals(2, read.held().size());
        Held own = read.held().get(0);
        assertEquals(print(2), own.fingerprint());
        assertEquals("deploy@web-01", own.comment());
        assertFalse(own.exposed());
        Held link = read.held().get(1);
        assertEquals(print(5), link.fingerprint(), "a key without its .pub file is known by ssh-keygen -l");
        assertEquals("ed25519", link.type());
        assertEquals("kubo link db", link.comment());
        assertTrue(link.link());
        assertEquals("db", link.label());
        assertTrue(link.exposed(), "644: anyone on the server reads it");
        assertEquals(2, read.doors().size());
        assertEquals(2, read.doors().get(1).key().line(), "the line's index in its file");
        assertEquals(Power.ROOT, read.power("root"));
        assertEquals(Power.SUDO_FREE, read.power("deploy"));
    }

    @Test
    void aReadingCutShortSaysSoAndKeepsWhatCame() {
        String cut = web().substring(0, web().indexOf("END"));
        ServerTrust read = ServerTrust.parse(cut);
        assertFalse(read.complete());
        assertEquals(2, read.doors().size());
    }

    @Test
    void anOrdinaryReadingSaysTheOthersClosedAndKnowsSudoByItsGroup() {
        ServerTrust read = ServerTrust.parse(String.join("\n",
                line("ME", "deploy", "web-01", "1000"),
                line("SHUT", "backup"),
                line("SHUT", "www-data"),
                line("ACCOUNT", "deploy", "1000", "/home/deploy", "/bin/bash"),
                line("DOORSHUT", "deploy", "/home/deploy/.ssh/authorized_keys2"),
                line("DOOR", "deploy", "/home/deploy/.ssh/authorized_keys", "0", "ssh-ed25519 " + blob(1)),
                line("GROUPS", "deploy", "deploy sudo docker"),
                line("ACCOUNT", "ops", "1001", "/home/ops", "/bin/bash"),
                line("DOOR", "ops", "/home/ops/.ssh/authorized_keys", "0", "ssh-ed25519 " + blob(3)),
                line("GROUPS", "ops", "ops wheel"),
                "NOKEYGEN",
                "END"));
        assertFalse(read.root());
        assertFalse(read.gate().read());
        assertFalse(read.keygen());
        assertEquals(Set.of("backup", "www-data"), read.shut());
        assertEquals(List.of("/home/deploy/.ssh/authorized_keys2"), read.closed());
        assertEquals(Power.DOCKER, read.power("deploy"), "the docker group is root");
        assertEquals(Power.SUDO, read.power("ops"), "a sudo group, read without root: sudo, asked or not");
        assertNull(read.shutBySshd(read.doors().get(0)), "sshd unread: nothing is said");
    }

    @Test
    void asRootSudoIsWhatSudoListSaysNotTheGroup() {
        ServerTrust read = ServerTrust.parse(String.join("\n",
                line("ME", "root", "web-01", "0"),
                line("ACCOUNT", "ops", "1001", "/home/ops", "/bin/bash"),
                line("GROUPS", "ops", "ops sudo"),
                line("ACCOUNT", "dev", "1002", "/home/dev", "/bin/bash"),
                line("GROUPS", "dev", "dev"),
                line("SUDO", "dev", "    (ALL : ALL) ALL"),
                "END"));
        assertEquals(Power.PLAIN, read.power("ops"), "a sudo group with no rule, or no sudo at all, gives nothing");
        assertEquals(Power.SUDO, read.power("dev"));
        assertTrue(read.sudoAll("dev"));
    }

    @Test
    void theReadingAccountsOwnSudoWithoutPasswordIsRoot() {
        ServerTrust read = ServerTrust.parse(String.join("\n",
                line("ME", "deploy", "web-01", "1000"),
                line("FREE", "deploy"),
                line("ACCOUNT", "deploy", "1000", "/home/deploy", "/bin/bash"),
                "END"));
        assertEquals(Power.SUDO_FREE, read.power("deploy"));
        assertTrue(Power.SUDO_FREE.root());
        assertFalse(Power.SUDO.root());
    }

    // What sshd does

    private static Door door(String account, String options) {
        String text = (options.isEmpty() ? "" : options + " ") + "ssh-ed25519 " + blob(4) + " someone";
        return new Door(account, "/x", AuthorizedKey.parse(0, text));
    }

    @Test
    void sshdKeepsRootOutOrLetsItInForFixedCommandsOnly() {
        Gate no = Gate.of(Map.of("permitrootlogin", List.of("no")));
        assertEquals("root kept out", no.shut("root", true, Set.of(), door("root", "")));
        assertEquals("", no.shut("deploy", false, Set.of(), door("deploy", "")));
        Gate forced = Gate.of(Map.of("permitrootlogin", List.of("forced-commands-only")));
        assertEquals("root: fixed commands only", forced.shut("root", true, Set.of(), door("root", "")));
        assertEquals("", forced.shut("root", true, Set.of(), door("root", "command=\"/usr/bin/backup\"")));
        assertEquals("", Gate.of(Map.of()).shut("root", true, Set.of(), door("root", "")),
                "prohibit-password is the default: a key gets root in");
    }

    @Test
    void sshdListsOfUsersAndGroupsAreObeyed() {
        Gate allow = Gate.of(Map.of("allowusers", List.of("deploy", "ops@10.0.0.*")));
        assertEquals("", allow.shut("ops", false, Set.of(), door("ops", "")), "the host part is not read here");
        assertEquals("not in AllowUsers", allow.shut("backup", false, Set.of(), door("backup", "")));
        Gate deny = Gate.of(Map.of("denyusers", List.of("ba*")));
        assertEquals("in DenyUsers", deny.shut("backup", false, Set.of(), door("backup", "")));
        Gate groups = Gate.of(Map.of("allowgroups", List.of("ssh-users")));
        assertEquals("not in AllowGroups", groups.shut("dev", false, Set.of("dev"), door("dev", "")));
        assertEquals("", groups.shut("dev", false, Set.of("dev", "ssh-users"), door("dev", "")));
        Gate off = Gate.of(Map.of("pubkeyauthentication", List.of("no")));
        assertEquals("ssh refuses keys", off.shut("dev", false, Set.of(), door("dev", "")));
        assertNull(Gate.UNREAD.shut("dev", false, Set.of(), door("dev", "")));
        assertTrue(Gate.of(Map.of("authorizedkeyscommand", List.of("/usr/bin/sss_ssh_authorizedkeys")))
                .fromCommand());
    }

    @Test
    void aDoorsOptionsAreReadWithTheirQuotes() {
        Door door = door("deploy",
                "from=\"10.0.0.0/8,192.168.1.2\",command=\"echo \\\"hi\\\"\",no-port-forwarding,no-pty");
        assertEquals("10.0.0.0/8,192.168.1.2", door.from());
        assertEquals("echo \"hi\"", door.command());
        assertTrue(door.restricted());
        assertFalse(door("deploy", "").restricted());
        assertTrue(door("deploy", "restrict").restricted());
    }

    // Who enters where

    @Test
    void everyDoorFindsWhoeverHoldsItsKey() {
        TrustGraph graph = graph("prohibit-password");
        List<String> holders = graph.holders().stream().map(holder -> holder.kind() + " " + holder.name()).toList();
        assertEquals(List.of("PC id_ed25519", "ACCOUNT deploy", "STRANGER ci@runner"), holders,
                "this PC first, then the servers, the strangers last");
        TrustGraph.Holder pcKey = graph.holders().get(0);
        List<String> reached = graph.from(pcKey).stream().map(way -> way.to().account() + "@" + way.to().place())
                .toList();
        assertEquals(List.of("root@s0", "deploy@s0"), reached, "root first: it reaches furthest");
        TrustGraph.Holder deploy = graph.holders().get(1);
        assertEquals(2, deploy.keys().size(), "every key the account holds, the idle one too");
        TrustGraph.Way intoDb = graph.from(deploy).get(0);
        assertEquals("root", intoDb.to().account());
        assertEquals(Power.ROOT, intoDb.to().power());
        assertTrue(intoDb.open());
        assertEquals(1, intoDb.keys().size(), "the one key that opens it");
    }

    @Test
    void aKeyNobodyKnownHoldsIsAStrangerAtEveryDoorItOpens() {
        TrustGraph graph = graph("prohibit-password");
        TrustGraph.Holder stranger = graph.holders().get(2);
        assertEquals(TrustGraph.Kind.STRANGER, stranger.kind());
        assertEquals(print(9), stranger.fingerprint());
        assertEquals(List.of("root", "backup"), graph.from(stranger).stream().map(way -> way.to().account())
                .toList());
        Door strangers = graph.entries().stream().filter(entry -> entry.account().equals("backup")).findFirst()
                .orElseThrow().doors().get(0);
        assertTrue(graph.holdersOf(strangers, "s1").isEmpty());
    }

    @Test
    void rootKeptOutBySshdIsADoorThatDoesNotOpen() {
        TrustGraph open = graph("prohibit-password");
        TrustGraph shut = graph("no");
        assertEquals(4, open.rootWays(), "this PC and deploy and the stranger reach root, deploy's sudo too");
        TrustGraph.Way deployIntoDb = shut.ways().stream()
                .filter(way -> way.from().name().equals("deploy") && way.to().place().equals("s1")).findFirst()
                .orElseThrow();
        assertFalse(deployIntoDb.open());
        assertEquals("root kept out", deployIntoDb.shut());
        assertEquals(2, shut.rootWays());
    }

    @Test
    void theSessionsOwnDoorIsKnownAndKeysThatOpenNothingAreCounted() {
        TrustGraph graph = graph("prohibit-password");
        Door rootDoor = graph.entries().get(0).doors().get(0);
        assertTrue(graph.sessionDoor(rootDoor, "s0"));
        Door deployDoor = graph.entries().get(1).doors().get(0);
        assertFalse(graph.sessionDoor(deployDoor, "s0"), "same key, another account");
        assertEquals(List.of("C:/Users/me/.ssh/old"), graph.idle(graph.place(TrustGraph.PC)).stream()
                .map(Held::file).toList());
        assertTrue(graph.entries().stream().noneMatch(entry -> entry.place().equals("s2")),
                "a server not read has no doors here, not none");
    }

    // Changing

    @Test
    void aDoorIsTakenOutByWhatItSaysEvenWhenItMoved() {
        Door door = new Door("root", "/root/.ssh/authorized_keys",
                AuthorizedKey.parse(1, "no-pty ssh-ed25519 " + blob(2) + " deploy@web-01"));
        String file = "# kept\nssh-ed25519 " + blob(1) + " me@pc\nssh-ed25519 " + blob(3) + " new\n"
                + "no-pty ssh-ed25519 " + blob(2) + " deploy@web-01\n";
        assertEquals("# kept\nssh-ed25519 " + blob(1) + " me@pc\nssh-ed25519 " + blob(3) + " new\n",
                TrustService.without(file, door));
        assertThrows(IllegalStateException.class, () -> TrustService.without("ssh-ed25519 " + blob(1) + "\n", door),
                "gone already: nothing is written");
        String twice = "no-pty ssh-ed25519 " + blob(2) + " a\nx\nno-pty ssh-ed25519 " + blob(2) + " b\n";
        assertThrows(IllegalStateException.class, () -> TrustService.without(twice, door),
                "twice, and neither where it was: read again first");
        assertEquals("", TrustService.without("no-pty ssh-ed25519 " + blob(2) + "\n", door));
    }

    @Test
    void onlyPlainAbsolutePathsAreWritten() {
        assertEquals("/root/.ssh/authorized_keys", TrustService.checkedPath("/root/.ssh/authorized_keys"));
        assertThrows(IllegalArgumentException.class, () -> TrustService.checkedPath(".ssh/authorized_keys"));
        assertThrows(IllegalArgumentException.class, () -> TrustService.checkedPath("/home/a/../../etc/shadow"));
    }

    @Test
    void aKeyIsExposedWhenItsGroupOrOthersMayReadIt() {
        assertFalse(new Held("a", "/k", "600", false, "", "", "").exposed());
        assertFalse(new Held("a", "/k", "400", false, "", "", "").exposed());
        assertTrue(new Held("a", "/k", "640", false, "", "", "").exposed());
        assertTrue(new Held("a", "/k", "604", false, "", "", "").exposed());
        assertFalse(new Held("a", "/k", "", false, "", "", "").exposed(), "unknown is not exposed");
    }

    // This PC

    @Test
    void thisPcsKeysAreTheOnesWithAPrivateHalf(@TempDir Path ssh) throws Exception {
        Files.writeString(ssh.resolve("id_work"), "-----BEGIN RSA PRIVATE KEY-----\nxx\n-----END RSA PRIVATE KEY-----\n");
        Files.writeString(ssh.resolve("id_work.pub"), "ssh-ed25519 " + blob(1) + " me@pc\n");
        Files.writeString(ssh.resolve("lonely.pub"), "ssh-ed25519 " + blob(2) + " only the public half\n");
        Files.writeString(ssh.resolve("known_hosts"), "web-01 ssh-ed25519 " + blob(3) + "\n");
        List<Held> keys = PcKeys.read(ssh, List.of(), print(6), "");
        assertEquals(List.of(print(1), print(6)), keys.stream().map(Held::fingerprint).toList(),
                "the key with its private half, and the key the session signed in with");
        assertEquals("me@pc", keys.get(0).comment());
        assertFalse(keys.get(0).sealed());
        assertEquals(1, PcKeys.read(ssh, List.of(), print(1), "").size(), "the session's key, found already");
    }
}
