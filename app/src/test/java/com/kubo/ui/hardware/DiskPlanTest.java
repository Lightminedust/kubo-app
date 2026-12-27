package com.kubo.ui.hardware;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareParser;
import com.kubo.hardware.HardwareParserTest;
import com.kubo.ui.hardware.DiskPlan.Box;
import com.kubo.ui.hardware.DiskPlan.Column;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class DiskPlanTest {

    private static final Hardware HOME = HardwareParser.parse(HardwareParserTest.HOME);

    private static Hardware.Uses users(int onMedia) {
        List<Hardware.Use> all = new ArrayList<>();
        for (int i = 0; i < onMedia; i++) {
            all.add(new Hardware.Use("/srv/media", Hardware.Who.CONTAINER, "app" + i, true, "/srv/media/" + i, "/data"));
        }
        return new Hardware.Uses(all, true, true);
    }

    @Test
    void theLinesGoFromTheDisksToWhoUsesThem() {
        DiskPlan plan = DiskPlan.of(HOME, users(2), 1200, 900);
        assertEquals(List.of(Column.MACHINE, Column.DISKS, Column.POOLS, Column.FOLDERS, Column.USERS),
                List.copyOf(plan.columns().keySet()));
        assertTrue(joined(plan, "sda", "md0") && joined(plan, "sdb", "md0"), "both disks of the raid");
        assertTrue(joined(plan, "md0", "/srv/media"));
        assertTrue(joined(plan, "nvme0n1", "/"), "a folder on a disk alone hangs from it");
        assertFalse(joined(plan, "sda", "/srv/media"), "never past the raid");
        assertTrue(plan.wires().stream().noneMatch(one -> one.from().id().equals("sdc")), "nothing uses that one");
    }

    @Test
    void nothingStandsOnAnotherAndEverythingFitsDownToTheNarrowestWindow() {
        for (int users : new int[]{0, 1, 5, 9}) {
            for (double w = 618; w <= 1900; w += 7) {
                DiskPlan plan = DiskPlan.of(HOME, users(users), w, 900);
                assertTrue(plan.wide() <= w + 0.01, "with " + users + " at " + w + " it takes " + plan.wide());
                List<Box> boxes = plan.boxes();
                for (Box one : boxes) {
                    assertTrue(one.y() + one.tall() <= plan.tall(), one + " goes under the picture at " + w);
                    for (Box other : boxes) {
                        assertTrue(one == other || one.right() <= other.x() || other.right() <= one.x()
                                || one.y() + one.tall() <= other.y() || other.y() + other.tall() <= one.y(),
                                one + " on " + other + " at " + w);
                    }
                }
            }
        }
    }

    @Test
    void whoUsesAFolderIsSaidByTheFolderWhenThereIsNoRoomForTheirColumn() {
        assertTrue(DiskPlan.of(HOME, users(2), 1200, 900).columns().containsKey(Column.USERS));
        DiskPlan narrow = DiskPlan.of(HOME, users(2), 680, 900);
        assertFalse(narrow.columns().containsKey(Column.USERS));
        assertEquals(DiskPlan.FOLDER_MORE, box(narrow, "/srv/media").tall());
        assertEquals(DiskPlan.FOLDER_TALL, box(narrow, "/").tall());
    }

    @Test
    void pastAFewTheRestIsCounted() {
        List<Box> five = drawn(DiskPlan.of(HOME, users(5), 1200, 900));
        assertEquals(5, five.size(), "one line for the last is no longer than saying there is one more");
        List<Box> nine = drawn(DiskPlan.of(HOME, users(9), 1200, 900));
        assertEquals(5, nine.size());
        assertEquals(5, nine.get(4).rest());
        assertEquals(-1, nine.get(4).index());
    }

    @Test
    void itIsSeenWholeBeforeItScrolls() {
        double least = 0;
        for (double h = 200; h <= 900; h += 9) {
            DiskPlan plan = DiskPlan.of(HOME, users(9), 1200, h);
            if (plan.tall() <= h) {
                least = least == 0 ? h : least;
            } else {
                assertEquals(0, least, "it fitted at " + least + " and no longer does at " + h);
            }
        }
        assertTrue(least > 0 && least < 480, "seen whole from " + least);
        assertEquals(DiskPlan.DISK_TALL, box(DiskPlan.of(HOME, users(9), 1200, 900), "sda").tall());
        List<Box> few = drawn(DiskPlan.of(HOME, users(9), 1200, least));
        assertEquals(9, few.stream().mapToInt(one -> Math.max(1, one.rest())).sum(), "nobody is forgotten");
    }

    @Test
    void aMachineThatJoinsNothingHasNoColumnForIt() {
        Hardware alone = HardwareParser.parse("""
                @@board
                product_name|NUC
                virt|none
                @@blocks
                {"blockdevices":[{"name":"sda","kname":"sda","type":"disk","size":100000000000,"rota":false,"rm":false,"tran":"sata","vendor":"ATA","model":"SSD","serial":"1","fstype":"ext4","label":null,"uuid":null,"mountpoint":"/"}]}
                @@usage
                Filesystem Type 1-blocks Used Available Capacity Mounted on
                /dev/sda ext4 99000000000 20000000000 74000000000 22% /
                @@end
                """);
        assertFalse(DiskPlan.of(alone, Hardware.Uses.NONE, 900, 900).columns().containsKey(Column.POOLS));
    }

    private static List<Box> drawn(DiskPlan plan) {
        return plan.boxes().stream().filter(one -> one.column() == Column.USERS).toList();
    }

    private static Box box(DiskPlan plan, String id) {
        return plan.boxes().stream().filter(one -> one.id().equals(id) && one.column() != Column.USERS).findFirst()
                .orElseThrow();
    }

    private static boolean joined(DiskPlan plan, String from, String to) {
        return plan.wires().stream().anyMatch(one -> one.from().id().equals(from) && one.to().id().equals(to));
    }
}
