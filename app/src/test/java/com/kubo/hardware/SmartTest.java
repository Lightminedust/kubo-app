package com.kubo.hardware;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.hardware.Smart.Clue;
import com.kubo.hardware.Smart.Verdict;
import org.junit.jupiter.api.Test;

import java.util.List;

class SmartTest {

    private static final String DISK = """
            {"json_format_version":[1,0],"smartctl":{"version":[7,4],"exit_status":0},
             "device":{"name":"/dev/sda","type":"sat","protocol":"ATA"},"model_name":"ST4000VN008-2DR166",
             "logical_block_size":512,"smart_status":{"passed":%s},
             "ata_smart_data":{"self_test":{"status":{"value":0,"string":"completed without error","passed":true},
               "polling_minutes":{"short":1,"extended":612}}},
             "ata_smart_attributes":{"table":[
               {"id":5,"name":"Reallocated_Sector_Ct","value":100,"raw":{"value":%d,"string":"0"}},
               {"id":9,"name":"Power_On_Hours","raw":{"value":31000}},
               {"id":197,"name":"Current_Pending_Sector","raw":{"value":%d}},
               {"id":199,"name":"UDMA_CRC_Error_Count","raw":{"value":%d}},
               {"id":241,"name":"Total_LBAs_Written","raw":{"value":2000}}]},
             "power_on_time":{"hours":31000},"temperature":{"current":38},
             "ata_smart_self_test_log":{"standard":{"table":[
               {"type":{"value":2,"string":"Extended offline"},"status":{"value":0,"string":"Completed without error","passed":true},"lifetime_hours":30900}]}}}
            """;

    private static String disk(boolean passed, int replaced, int pending, int cable) {
        return DISK.formatted(passed, replaced, pending, cable);
    }

    @Test
    void aDiskThatIsWell() {
        Smart read = Smart.read(disk(true, 0, 0, 0), 0);

        assertEquals(Verdict.GOOD, read.verdict());
        assertEquals(List.of(), read.signs());
        assertEquals(38, read.celsius());
        assertEquals(31000, read.hours());
        assertEquals(2000 * 512, read.written());
        assertEquals(-1, read.test());
        assertTrue(read.last().whole());
        assertTrue(read.last().passed());
        assertEquals(30900, read.last().atHours());
        assertEquals(612, read.longMinutes());
    }

    @Test
    void aDiskThatLosesSectorsIsWeakEvenWhenItSaysItIsWell() {
        Smart read = Smart.read(disk(true, 16, 8, 0), 0);

        assertEquals(Verdict.WEAK, read.verdict());
        assertEquals(List.of(Clue.UNREADABLE, Clue.REPLACED), read.signs().stream().map(Smart.Sign::clue).toList());
        assertEquals(8, read.count(Clue.UNREADABLE));
    }

    @Test
    void aFewErrorsOfTheCableSayNothingOfTheDisk() {
        assertEquals(Verdict.GOOD, Smart.read(disk(true, 0, 0, 3), 0).verdict());
        assertEquals(Verdict.WEAK, Smart.read(disk(true, 0, 0, 4000), 0).verdict());
    }

    @Test
    void aDiskThatSaysItFails() {
        assertEquals(Verdict.FAILING, Smart.read(disk(false, 0, 0, 0), 0).verdict());
        assertEquals(Verdict.WEAK, Smart.read(disk(true, 0, 0, 0), 12).verdict());
    }

    @Test
    void anNvmeDisk() {
        Smart read = Smart.read("""
                {"device":{"name":"/dev/nvme0n1","type":"nvme"},"smart_status":{"passed":true,"nvme":{"value":0}},
                 "nvme_smart_health_information_log":{"critical_warning":0,"temperature":41,"available_spare":100,
                   "available_spare_threshold":10,"percentage_used":93,"data_units_written":1000,"media_errors":0,"power_on_hours":9000},
                 "temperature":{"current":41},"power_on_time":{"hours":9000},
                 "nvme_self_test_log":{"current_self_test_operation":{"value":1,"string":"Short self-test in progress"},"current_self_test_completion_percent":40,
                   "table":[{"self_test_code":{"value":1,"string":"Short"},"self_test_result":{"value":0,"string":"Completed without error"},"power_on_hours":8000}]}}
                """, 0);

        assertEquals(Verdict.WEAK, read.verdict());
        assertTrue(read.has(Clue.WORN));
        assertEquals(93, read.worn());
        assertEquals(512_000_000, read.written());
        assertEquals(40, read.test());
        assertFalse(read.last().whole());
        assertEquals(Verdict.FAILING, Smart.read("""
                {"nvme_smart_health_information_log":{"critical_warning":9,"available_spare":2,"percentage_used":100}}
                """, 0).verdict());
    }

    @Test
    void oneThatSleepsOrKnowsNothing() {
        assertEquals(Verdict.ASLEEP, Smart.read("""
                {"smartctl":{"messages":[{"string":"Device is in STANDBY mode, exit(2)","severity":"information"}],"exit_status":2},"device":{"type":"sat"}}
                """, 0).verdict());
        assertEquals(Verdict.SILENT, Smart.read("""
                {"smartctl":{"messages":[{"string":"/dev/sdc: Unknown USB bridge [0x1f75:0x0918 (0x100)]","severity":"error"}],"exit_status":1}}
                """, 0).verdict());
        assertNull(Smart.read("smartctl 6.6: UNRECOGNIZED OPTION: j", 0));
    }

    @Test
    void readsAWholeReport() {
        Smart.Report report = Smart.parse("@@tool\nyes\n@@disk sda\n" + disk(true, 0, 0, 0)
                + "@@disk sdb\nsmartctl: old\n@@errors\n     12 I/O error, dev sdb\n      3 I/O error, dev sda\n@@end\n");

        assertTrue(report.tool());
        assertEquals(java.util.Set.of("sda"), report.disks().keySet());
        assertEquals(3, report.disks().get("sda").count(Clue.KERNEL));
        assertEquals(12L, report.errors().get("sdb"));
        assertFalse(Smart.parse("@@errors\n@@end\n").tool());
    }

    @Test
    void errorsThatWereNotCountedSinceTheStartSaySinceWhen() {
        String disk = "@@tool\nyes\n@@disk sda\n{\"smart_status\":{\"passed\":true}}\n@@errors\n3 I/O error, dev sda\n";
        assertNull(Smart.parse(disk + "@@end\n").disks().get("sda").signs().get(0).since());
        assertEquals(java.time.Instant.ofEpochSecond(1_798_130_200L),
                Smart.parse(disk + "since 1798130200\n@@end\n").disks().get("sda").signs().get(0).since());
        assertThrows(IllegalArgumentException.class, () -> Smart.parse("@@tool\nyes\n"));
    }
}
