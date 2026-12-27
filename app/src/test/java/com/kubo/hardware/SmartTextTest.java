package com.kubo.hardware;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.hardware.Smart.Clue;
import com.kubo.hardware.Smart.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * The same emulated disks, asked by three versions of smartctl: the last one that only has words, the first one that
 * speaks JSON, and a recent one. The answers are recorded as they came.
 */
class SmartTextTest {

    private static String recorded(String version) throws IOException {
        try (var in = SmartTextTest.class.getResourceAsStream("/com/kubo/hardware/smart-" + version + ".txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"6.6", "7.0", "7.4"})
    void theAgeOfTheToolChangesNothingToTheDisk(String version) throws IOException {
        Smart.Report report = Smart.parse(recorded(version));
        assertTrue(report.tool());

        Smart sata = report.disks().get("sdb");
        assertEquals(Verdict.GOOD, sata.verdict());
        assertEquals(31, sata.celsius(), "31 (Min/Max 31/31)");
        assertEquals(1, sata.hours());
        assertEquals(2, sata.shortMinutes());
        assertEquals(54, sata.longMinutes());
        assertNull(sata.last());
        assertTrue(sata.testable());

        Smart nvme = report.disks().get("nvme0n1");
        assertEquals(Verdict.GOOD, nvme.verdict());
        assertEquals(50, nvme.celsius());
        assertEquals(0, nvme.worn());
        assertFalse(nvme.testable(), "this one has no test of its own");

        assertEquals(Verdict.SILENT, report.disks().get("sda").verdict(), "it lacks what it takes to say");
    }

    /** What was recorded, with the figures of a disk that goes bad. */
    @Test
    void anOldToolStillSeesADiskGoBad() throws IOException {
        String worse = recorded("6.6")
                .replace("  5 Reallocated_Sector_Ct   0x0003   100   100   036    Pre-fail  Always       -       0",
                        "  5 Reallocated_Sector_Ct   0x0003   100   100   036    Pre-fail  Always       -       24\n"
                                + "197 Current_Pending_Sector  0x0012   100   100   000    Old_age   Always       -       8")
                .replace("No self-tests have been logged.  [To run self-tests, use: smartctl -t]",
                        "Num  Test_Description    Status                  Remaining  LifeTime(hours)  LBA_of_first_error\n"
                                + "# 1  Extended offline    Completed: read failure       90%     31000         12345678")
                .replace("Critical Warning:                   0x00", "Critical Warning:                   0x04")
                .replace("Data Units Written:                 0", "Data Units Written:                 41,123,456 [21.0 TB]");
        Smart.Report report = Smart.parse(worse);
        Smart sata = report.disks().get("sdb");
        assertEquals(Verdict.WEAK, sata.verdict());
        assertEquals(24, sata.count(Clue.REPLACED));
        assertEquals(8, sata.count(Clue.UNREADABLE));
        assertTrue(sata.last().whole());
        assertFalse(sata.last().passed());
        assertEquals(31_000, sata.last().atHours());
        Smart nvme = report.disks().get("nvme0n1");
        assertEquals(Verdict.FAILING, nvme.verdict());
        assertEquals(41_123_456L * 512_000, nvme.written());
        assertEquals(Verdict.FAILING, Smart.parse(recorded("6.6").replace("test result: PASSED", "test result: FAILED!"))
                .disks().get("sdb").verdict());
    }

    @Test
    void aTestThatRunsAndADiskThatSleeps() {
        String head = "smartctl 6.6 2017-11-05 r4594 [x86_64-linux] (local build)\n\n";
        assertEquals(Verdict.ASLEEP, Smart.read(head + "Device is in STANDBY mode, exit(2)\n", 0).verdict());
        Smart runs = Smart.read(head + "SMART overall-health self-assessment test result: PASSED\n"
                + "Self-test execution status:      ( 249)\tSelf-test routine in progress...\n"
                + "\t\t\t\t\t90% of test remaining.\n", 0);
        assertEquals(10, runs.test());
    }

    /** A disk on a SAS card counts in its own words, in both languages. */
    @Test
    void aDiskOfAnOldServer() {
        String words = "smartctl 6.6 2017-11-05 r4594 [x86_64-linux] (local build)\n\nSMART Health Status: OK\n\n"
                + "Current Drive Temperature:     34 C\nElements in grown defect list: 12\n\nError counter log:\n"
                + "read:   3125482        2         0   3125484          2      98123.456           3\n"
                + "write:         0        0         0         0          0      45120.001           0\n";
        Smart old = Smart.read(words, 0);
        assertEquals(Verdict.WEAK, old.verdict());
        assertEquals(12, old.count(Clue.REPLACED));
        assertEquals(3, old.count(Clue.UNREPAIRED));
        assertEquals(34, old.celsius());
        assertTrue(old.testable());
        Smart now = Smart.read("""
                {"device":{"type":"scsi","protocol":"SCSI"},"smart_status":{"passed":true},"temperature":{"current":34},
                 "scsi_grown_defect_list":12,"scsi_error_counter_log":{"read":{"total_uncorrected_errors":3},
                 "write":{"total_uncorrected_errors":0}}}
                """, 0);
        assertEquals(old.signs(), now.signs());
        assertTrue(now.testable());
    }

    @Test
    void whatIsNoAnswerIsNotTakenForOne() {
        assertNull(Smart.read("smartctl 6.6 2017-11-05\n\nSmartctl open device: /dev/sdc failed: No such device\n", 0));
        assertNull(Smart.read("sh: smartctl: Permission denied", 0));
        assertNull(Smart.read("", 0));
        assertNull(Smart.read("{\"smartctl\":{\"version\":[7,4]", 0), "cut in the middle");
        assertEquals("sat", Smart.read("type sat\nsmartctl 6.6 2017-11-05\nSMART overall-health self-assessment test "
                + "result: PASSED\n", 0).type(), "its tests are asked for the same way");
    }
}
