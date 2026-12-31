package com.kubo.here.mac;

import com.kubo.here.system.Came;
import com.kubo.here.system.Hole;
import com.kubo.here.system.Task;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the programs of a Mac write, read without one. */
class MacWordsTest {

    private static final String BYTES = """
            YnBsaXN0MDDZAQIDBAUGBwgJCgsMDQ4REhwdWUtlZXBBbGl2ZVVMYWJlbFRMb2FkVE5pY2VfEBBQcm9ncmFtQXJndW1lbnRzWVJ1bkF0TG9hZF8Q
            FVN0YXJ0Q2FsZW5kYXJJbnRlcnZhbF8QEFRocm90dGxlSW50ZXJ2YWxVVGl0bGUIXxAPY29tLnNob3AuYmFja3VwIz/4AAAAAAAAE//////////7
            og8QXxAVL3Vzci9sb2NhbC9iaW4vYmFja3VwVS0tYWxsCaITGNIUFRYXVEhvdXJWTWludXRlEAMQHtIUGRobV1dlZWtkYXkQBBAAEgABEXBuAFMA
            YQB1AHYAZQBnAGEAcgBkAGUAIADpAHQA6QAIABsAJQArADAANQBIAFIAagB9AIMAhACWAJ8AqACrAMMAyQDKAM0A0gDXAN4A4ADiAOcA7wDxAPMA
            +AAAAAAAAAIBAAAAAAAAAB4AAAAAAAAAAAAAAAAAAAEV""";

    private static byte[] bytes() {
        return Base64.getMimeDecoder().decode(BYTES);
    }

    @Test
    void readsAListKeptAsBytes() throws IOException {
        Map<String, Object> one = Plist.map(bytes());
        assertEquals("com.shop.backup", Plist.word(one.get("Label")));
        assertEquals(List.of("/usr/local/bin/backup", "--all"), Plist.list(one.get("ProgramArguments")));
        assertTrue(Plist.yes(one.get("RunAtLoad")));
        assertEquals(-5, Plist.whole(one.get("Nice")));
        assertEquals(70_000, Plist.whole(one.get("ThrottleInterval")));
        assertEquals("Sauvegarde été", Plist.word(one.get("Title")));
        assertEquals(2, Plist.list(one.get("StartCalendarInterval")).size());
    }

    @Test
    void readsTheSameAsWords() throws IOException {
        Map<String, Object> one = Plist.map("""
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
                <plist version="1.0"><dict>
                  <key>Label</key><string>com.shop.sync</string>
                  <key>KeepAlive</key><true/>
                  <key>StartInterval</key><integer>300</integer>
                  <key>ProgramArguments</key><array><string>/bin/sh</string><string>-c</string><string>a &amp;&amp; b</string></array>
                </dict></plist>""".getBytes(StandardCharsets.UTF_8));
        assertEquals("com.shop.sync", Plist.word(one.get("Label")));
        assertTrue(Plist.yes(one.get("KeepAlive")));
        assertEquals(300, Plist.whole(one.get("StartInterval")));
        assertEquals("a && b", Plist.list(one.get("ProgramArguments")).get(2));
    }

    /** One cut short is not a list, and never a loop. */
    @Test
    void refusesABrokenList() {
        byte[] cut = java.util.Arrays.copyOf(bytes(), bytes().length - 9);
        assertThrows(IOException.class, () -> Plist.read(cut));
    }

    @Test
    void readsWhatLaunchdHolds() {
        Map<String, String[]> held = new HashMap<>();
        Set<String> off = new HashSet<>();
        Launchd.told("""
                com.apple.xpc.launchd.domain.system = {
                \ttype = system
                \tservices = {
                \t\t       0     78 \tcom.shop.broken
                \t\t     402      - \thomebrew.mxcl.nginx
                \t}

                \tdisabled services = {
                \t\t"com.apple.ftpd" => disabled
                \t\t"com.shop.old" => true
                \t\t"com.shop.sync" => enabled
                \t}
                }
                """, held, off);
        assertArrayEquals(new String[]{"0", "78"}, held.get("com.shop.broken"));
        assertArrayEquals(new String[]{"402", "-"}, held.get("homebrew.mxcl.nginx"));
        assertEquals(Set.of("com.apple.ftpd", "com.shop.old"), off);
    }

    @Test
    void saysAMomentAsSystemdDoes() {
        assertEquals("*-*-* 03:30:00", Launchd.calendar(Map.of("Hour", 3, "Minute", 30)));
        assertEquals("Sun *-*-* 04:*:00", Launchd.calendar(Map.of("Weekday", 7, "Hour", 4)));
        assertEquals("*-*-01 00:00:00", Launchd.calendar(Map.of("Day", 1, "Hour", 0, "Minute", 0)));
    }

    @Test
    void readsItsSocketsAndWhoHoldsThem() {
        Map<String, Long> by = Sockets.holders("p402\nPTCP\nn127.0.0.1:8080\nn[::1]:8080\np321\nPTCP\nn192.168.1.20:52011->93.184.216.34:443\nPUDP\nn*:5353");
        List<Hole> all = Sockets.read("""
                Active Internet connections (including servers)
                Proto Recv-Q Send-Q  Local Address          Foreign Address        (state)
                tcp4       0      0  127.0.0.1.8080         *.*                    LISTEN
                tcp46      0      0  *.3000                 *.*                    LISTEN
                tcp6       0      0  ::1.8080               *.*                    LISTEN
                tcp4       0      0  192.168.1.20.52011     93.184.216.34.443      TIME_WAIT
                udp4       0      0  *.5353                 *.*
                udp4       0      0  *.*                    *.*""", by);
        assertEquals(List.of(new Hole(true, "LISTEN", "127.0.0.1", 8080, "*", 0, 402),
                new Hole(true, "LISTEN", "::", 3000, "*", 0, 0),
                new Hole(true, "LISTEN", "::1", 8080, "*", 0, 402),
                new Hole(true, "TIME-WAIT", "192.168.1.20", 52011, "93.184.216.34", 443, 321),
                new Hole(false, "UNCONN", "0.0.0.0", 5353, "*", 0, 321)), all);
    }

    @Test
    void countsWhatWentThroughEachCard() {
        Map<String, long[]> all = Sockets.counters("""
                Name       Mtu   Network       Address            Ipkts Ierrs     Ibytes    Opkts Oerrs     Obytes  Coll
                lo0        16384 <Link#1>                        500000     0  100000000   500000     0  100000000     0
                lo0        16384 127           127.0.0.1         500000     -  100000000   500000     -  100000000     -
                en0        1500  <Link#11>   a4:83:e7:00:11:22  3000000     2 4000000000  1000000     1  900000000     0""");
        assertEquals(Set.of("lo0", "en0"), all.keySet());
        assertArrayEquals(new long[]{3_000_000, 2, 4_000_000_000L, 1_000_000, 1, 900_000_000}, all.get("en0"));
    }

    @Test
    void writesANetworkInFull() {
        assertEquals("172.17.0.0/16", Sockets.network("172.17/16"));
        assertEquals("192.168.1.0/24", Sockets.network("192.168.1"));
        assertNull(Sockets.network("192.168.1.20/32"));
        assertNull(Sockets.network("224.0.0/4"));
        assertNull(Sockets.network("127"));
    }

    @Test
    void readsAProgramWhoseNameHasSpaces() {
        String path = "/Applications/Shop Desk.app/Contents/MacOS/Shop Desk";
        Task one = Mac.task("  321     1 204800 411900000   1:02.50 nell   Tue Dec  2 10:05:00 2025     " + path, Map.of(321L, path + " --open box"), Map.of());
        assertEquals("Shop_Desk", one.name());
        assertEquals("Shop_Desk --open box", one.line());
        assertEquals(62_500, one.busy());
        assertEquals(204_800 * 1024L, one.resident());
        assertEquals(LocalDateTime.of(2025, 12, 2, 10, 5).atZone(ZoneId.systemDefault()).toInstant(), Instant.ofEpochMilli(one.born()));
        assertNull(Mac.task("  PID  PPID", Map.of(), Map.of()));
    }

    @Test
    void countsTheTimeAProgramWorked() {
        assertEquals(754_560, Mac.busy("12:34.56"));
        assertEquals(2 * 86_400_000L + 4_354_000, Mac.busy("2-01:12:34"));
        assertEquals(0, Mac.busy("-"));
    }

    @Test
    void readsItsAccounts() {
        List<Map<String, String>> all = People.records("""
                RealName:
                 Nell Shore
                RecordName: nell
                UniqueID: 501
                -
                RecordName:
                 root
                 BUILTIN\\Local System
                dsAttrTypeNative:UniqueID: 0""");
        assertEquals(2, all.size());
        assertEquals("Nell Shore", all.get(0).get("RealName"));
        assertEquals("root BUILTIN\\Local System", all.get(1).get("RecordName"));
        assertEquals("0", all.get(1).get("UniqueID"));
    }

    /** Its log of who came has no year: one that would be to come was last year. */
    @Test
    void datesWhoCame() {
        List<Came> all = People.came("""
                nell  console                   Mon Dec 29 09:12   still logged in
                nell  ttys000  10.0.0.8         Wed Dec 31 10:12 - 10:45  (00:33)
                reboot time                                Tue Dec  2 09:59""", LocalDateTime.of(2026, 1, 2, 12, 0));
        assertEquals(2, all.size());
        assertEquals(LocalDateTime.of(2025, 12, 29, 9, 12).atZone(ZoneId.systemDefault()).toEpochSecond(), all.get(0).at());
        assertEquals(0, all.get(0).until());
        assertEquals("10.0.0.8", all.get(1).from());
        assertEquals(33 * 60, all.get(1).until() - all.get(1).at());
    }

    @Test
    void countsTheMemoryThatIsHeld() {
        assertEquals(16_384L * (900_000 - 10_000 + 200_000 + 110_000), Sheets.used("""
                Mach Virtual Memory Statistics: (page size of 16384 bytes)
                Pages free:                               10234.
                Pages wired down:                        200000.
                Pages purgeable:                          10000.
                Anonymous pages:                         900000.
                Pages occupied by compressor:            110000."""));
    }

    @Test
    void readsALineOfItsLog() {
        var one = Logs.line("{\"timestamp\":\"2026-01-05 10:00:00.123456+0100\",\"processImagePath\":\"\\/opt\\/homebrew\\/bin\\/nginx\",\"processID\":402,\"eventMessage\":\"ready\"}");
        assertEquals("nginx", one.who());
        assertEquals(Instant.parse("2026-01-05T09:00:00.123Z").toEpochMilli(), one.at());
        assertNull(Logs.line("{\"count\":1,\"finished\":1}"));
        assertNull(Logs.line("Filtering the log data using \"x\""));
    }
}
