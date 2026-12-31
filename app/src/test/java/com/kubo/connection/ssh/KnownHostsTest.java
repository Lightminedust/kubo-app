package com.kubo.connection.ssh;

import com.kubo.connection.ssh.KnownHosts.Compared;
import com.kubo.connection.ssh.KnownHosts.Kept;
import com.kubo.connection.ssh.KnownHosts.Line;
import com.kubo.connection.ssh.SshConnection.HostKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The known hosts, read and written the way ssh and ssh-keygen do it. */
class KnownHostsTest {

    private static final String OLD = "AAAAC3NzaC1lZDI1NTE5AAAAIAzoR45ZcjrOaIIzVtjdVKGmoBt8SEIZTAsX8Umoae7M";
    private static final String NEW = "AAAAC3NzaC1lZDI1NTE5AAAAIIXKRBAqd/qlEcYlEaPPTQU91YKbVNRb+0p9eB9GnY1k";
    private static final String RSA = "AAAAB3NzaC1yc2EAAAADAQABAAAAgQDEXAMPLEKEYEXAMPLEKEYE";
    /** What {@code ssh-keygen -H} made of "one.example.com". */
    private static final String HIDDEN = "|1|Y/L6bzzwt2bB/tsN/jmJ/I3GzW4=|uZMX79gSneXQLWbmXJ2OSLBuJ60=";
    private static final Clock DAY = Clock.fixed(Instant.parse("2026-12-29T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path temp;

    private static HostKey key(String host, String base64) {
        return new HostKey(host, base64.equals(RSA) ? "ssh-rsa" : "ssh-ed25519", KnownHosts.fingerprint(base64), base64);
    }

    private KnownHosts books(String own, String theirs) throws Exception {
        Path its = own == null ? temp.resolve("kubo") : Files.writeString(temp.resolve("kubo"), own);
        return new KnownHosts(its, theirs == null ? temp.resolve("ssh") : Files.writeString(temp.resolve("ssh"), theirs),
                List.of(temp.resolve("absent")), DAY);
    }

    @Test
    void aNameIsFoundAsSshFindsIt() {
        assertTrue(KnownHosts.isFor("one.example.com,203.0.113.4", "203.0.113.4"));
        assertTrue(KnownHosts.isFor("One.Example.com", "one.example.com"));
        assertTrue(KnownHosts.isFor("*.lab.example.com,!bad.lab.example.com", "x.lab.example.com"));
        assertFalse(KnownHosts.isFor("*.lab.example.com,!bad.lab.example.com", "bad.lab.example.com"));
        assertTrue(KnownHosts.isFor("10.0.?.1*", "10.0.4.17"));
        assertFalse(KnownHosts.isFor("10.0.?.1*", "10.0.44.17"));
        assertTrue(KnownHosts.isFor("[two.example.com]:2222", "[two.example.com]:2222"));
        assertFalse(KnownHosts.isFor("two.example.com", "[two.example.com]:2222"));
        assertTrue(KnownHosts.isFor(HIDDEN, "one.example.com"));
        assertFalse(KnownHosts.isFor(HIDDEN, "two.example.com"));
        assertFalse(KnownHosts.isFor("|1|broken", "one.example.com"));
        assertEquals("[one.example.com]:2222", KnownHosts.name("One.example.com", 2222));
        assertEquals("one.example.com", KnownHosts.name("One.example.com", 22));
    }

    @Test
    void onlyLinesWithAKeyAreRead() {
        List<Line> lines = KnownHosts.lines("""
                # a note
                \t one.example.com ssh-ed25519 %s left by hand

                @revoked * ssh-ed25519 %s
                @cert-authority *.corp.example.com ssh-rsa %s ca
                @other a.example.com ssh-rsa %s
                old.example.com 1024 35 1234567
                broken.example.com ssh-ed25519 A
                """.formatted(OLD, NEW, RSA, RSA), Path.of("x"), false);
        assertEquals(List.of(2, 4, 5), lines.stream().map(Line::number).toList());
        assertEquals(List.of(KnownHosts.Mark.PLAIN, KnownHosts.Mark.REVOKED, KnownHosts.Mark.AUTHORITY), lines.stream().map(Line::mark).toList());
        assertEquals("left by hand", lines.get(0).note());
    }

    @Test
    void aServerIsKnownByEveryFileKubosFirst() throws Exception {
        KnownHosts books = books("shop.example.com ssh-ed25519 " + NEW + " kubo 2026-09-14\n",
                "other.example.com ssh-ed25519 " + OLD + "\nshop.example.com ssh-rsa " + RSA + "\n");
        List<Kept> known = books.of("SHOP.example.com", 22);
        assertEquals(List.of("ssh-ed25519", "ssh-rsa"), known.stream().map(one -> one.key().algorithm()).toList());
        assertTrue(known.get(0).own());
        assertEquals(LocalDate.of(2026, 9, 14), known.get(0).since());
        assertEquals(2, known.get(1).line());
        assertNull(known.get(1).since());
        assertEquals(List.of(), books.of("shop.example.com", 2222), "another port is another name");
    }

    @Test
    void theSameKeyIsFoundUnderOtherNames() throws Exception {
        KnownHosts books = books(null, "a.example.com,203.0.113.4 ssh-ed25519 " + OLD + "\n" + HIDDEN + " ssh-ed25519 " + OLD + "\nb ssh-ed25519 "
                + NEW + "\n");
        assertEquals(List.of("a.example.com", "203.0.113.4", ""), books.others(key("new.example.com", OLD)).stream().map(one -> one.key().host())
                .toList());
        assertEquals(List.of(), books.others(key("new.example.com", RSA)));
    }

    @Test
    void aTrustedKeyIsWrittenWithItsDayInPlaceOfTheOldOne() throws Exception {
        KnownHosts books = books("# trusted by kubo\nshop.example.com ssh-ed25519 " + OLD + "\n[shop.example.com]:2222 ssh-ed25519 " + OLD + "\n",
                null);
        books.trust(key("shop.example.com", NEW));
        assertEquals("# trusted by kubo\nshop.example.com ssh-ed25519 " + NEW + " kubo 2026-12-29\n[shop.example.com]:2222 ssh-ed25519 " + OLD + "\n",
                Files.readString(temp.resolve("kubo")));
        books(null, null).trust(key("first.example.com", NEW));
        assertTrue(Files.readString(temp.resolve("kubo")).endsWith("first.example.com ssh-ed25519 " + NEW + " kubo 2026-12-29\n"));
        assertFalse(Files.exists(temp.resolve("ssh")), "the file of ssh is not made");
    }

    @Test
    void theFileOfSshIsChangedForThisServerOnly() throws Exception {
        String before = "# mine\r\nshop.example.com,203.0.113.4 ssh-ed25519 " + OLD + " by hand\r\nshop.example.com ssh-rsa " + RSA
                + "\r\n*.example.com ssh-rsa " + RSA + "\r\nlast.example.com ssh-rsa " + RSA;
        KnownHosts books = books(null, before);
        assertTrue(books.replaces(books.read(), "shop.example.com"));
        assertFalse(books.replaces(books.read(), "wild.example.com"), "a pattern is for others too");
        books.trustInSsh(key("shop.example.com", NEW));
        assertEquals("# mine\r\nshop.example.com ssh-ed25519 " + NEW + " by hand\r\n203.0.113.4 ssh-ed25519 " + OLD
                + " by hand\r\n*.example.com ssh-rsa "
                + RSA + "\r\nlast.example.com ssh-rsa " + RSA, Files.readString(temp.resolve("ssh")));
        assertEquals(before, Files.readString(temp.resolve("ssh.old")), "as it was, beside it");
    }

    @Test
    void aHiddenNameStaysHidden() {
        String after = KnownHosts.with(HIDDEN + " ssh-ed25519 " + OLD + "\n", key("one.example.com", NEW), "");
        assertFalse(after.contains("one.example.com"));
        Line its = KnownHosts.lines(after, Path.of("x"), false).get(0);
        assertTrue(its.isFor("one.example.com") && its.key().equals(NEW));
        assertFalse(after.contains(OLD));
    }

    @Test
    void aFileWithoutALastLineBreakGetsOne() {
        assertEquals("a ssh-rsa " + RSA + "\nb ssh-ed25519 " + NEW + "\n", KnownHosts.with("a ssh-rsa " + RSA, key("b", NEW), ""));
        assertEquals("b ssh-ed25519 " + NEW + "\n", KnownHosts.with("", key("b", NEW), ""));
    }

    @Test
    void whatTheConsoleSaysIsCompared() {
        HostKey shown = key("shop.example.com", NEW);
        String print = shown.fingerprint();
        for (String same : List.of(print, print.substring(7), print + "=", "256 " + print + " root@shop (ED25519)",
                "ssh-ed25519 " + NEW + " root@shop", NEW,
                "  " + print + "\n+--[ED25519 256]--+")) {
            assertEquals(Compared.SAME, KnownHosts.compare(shown, same), same);
        }
        for (String other : List.of(KnownHosts.fingerprint(OLD), "ssh-ed25519 " + OLD, "MD5:00:11:22:33:44:55:66:77:88:99:aa:bb:cc:dd:ee:ff")) {
            assertEquals(Compared.OTHER, KnownHosts.compare(shown, other), other);
        }
        for (String nothing : List.of("", "SHA256:", "SHA256:abc", "hello", print.substring(0, 40))) {
            assertEquals(Compared.NOTHING, KnownHosts.compare(shown, nothing), nothing);
        }
        assertEquals(Compared.SAME, KnownHosts.compare(shown, "MD5:" + md5(NEW)));
        assertEquals(Compared.SAME, KnownHosts.compare(shown, md5(NEW).toUpperCase()));
    }

    private static String md5(String key) {
        try {
            byte[] all = java.security.MessageDigest.getInstance("MD5").digest(java.util.Base64.getDecoder().decode(key));
            return java.util.HexFormat.ofDelimiter(":").formatHex(all);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
