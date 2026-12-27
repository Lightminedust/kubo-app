package com.kubo.files;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FolderSizeTest {

    private static FolderSize read(String path, String... lines) {
        return FolderSize.parse(path, String.join("\n", lines) + "\n");
    }

    @Test
    void readsAFolderAndWhatIsInIt() {
        FolderSize size = read("/srv/app", "@@mounts 0 0", "@@df 80000000 30000000", "@@size 9000", "@@closed 0",
                "@@largest", "8000\t/srv/app/big.bin", "1000\t/srv/app/lib", "@@disk 12288", "@@files 3", "@@folders 1",
                "@@types", "8000\t1\tbin", "1000\t2\t-", "@@end");

        assertEquals(9000, size.bytes());
        assertEquals(12288, size.onDisk());
        assertEquals(3, size.files());
        assertEquals(1, size.folders());
        assertEquals(List.of(Map.entry("big.bin", 8000L), Map.entry("lib", 1000L)), size.largest());
        assertEquals(List.of(new FolderSize.Kind("bin", 8000, 1), new FolderSize.Kind("-", 1000, 2)), size.kinds());
        assertFalse(size.whole());
        assertFalse(size.late());
        assertFalse(size.nowhere());
    }

    @Test
    void aWholeDiskIsNotReadThrough() {
        FolderSize size = read("/", "@@mounts 1 19", "@@df 1000 400", "@@end");

        assertTrue(size.whole());
        assertEquals(400 * 1024, size.bytes());
        assertEquals(1000 * 1024, size.of());
        assertEquals(19, size.mounted());
    }

    @Test
    void aWholeDiskCountedOnRequestSaysWhatWasCounted() {
        FolderSize size = read("/", "@@mounts 1 0", "@@df 1000 400", "@@size 300000", "@@closed 12", "@@end");

        assertEquals(300000, size.bytes());
        assertEquals(12, size.closed());
    }

    @Test
    void whatIsOnNoDiskHasNoSize() {
        FolderSize size = read("/proc/1", "@@mounts 0 0", "@@df 0 0", "@@end");

        assertTrue(size.nowhere());
        assertEquals(-1, size.bytes());
    }

    @Test
    void anUnfinishedCountSaysNoSize() {
        FolderSize size = read("/home", "@@mounts 0 1", "@@df 1000 400", "@@late", "@@size ", "@@closed 0", "@@largest", "@@end");

        assertTrue(size.late());
        assertEquals(-1, size.bytes());
        assertEquals(1, size.mounted());
        assertEquals(List.of(), size.largest());
    }

    @Test
    void whatTheServerDidNotSayStaysUnknown() {
        FolderSize size = read("/gone", "@@mounts 0 0", "@@df ", "@@size ", "@@closed 0", "@@largest", "@@end");

        assertEquals(-1, size.bytes());
        assertEquals(-1, size.of());
        assertEquals(-1, size.files());
        assertFalse(size.nowhere());
    }

    @Test
    void aNameCannotEndTheCommand() {
        String command = FolderSize.command("/srv/it's; rm -rf x", 5, false);

        assertTrue(command.startsWith("set -- '/srv/it'\\''s; rm -rf x' 5 ''\n"), command.lines().findFirst().orElse(""));
        assertTrue(FolderSize.command("/srv", 60, true).startsWith("set -- '/srv' 60 all\n"));
        assertFalse(command.contains("\r"));
    }

    @Test
    void whatEachEntryWeighsLeavesOutTheOnesNotReached() {
        assertEquals(Map.of("/a", 5L, "/srv/it's here", 9_000L),
                FolderSize.each("/", "@@each\n5\t//a\n9000\t/srv/it's here\nnothing\n@@late\n@@end\n"));
        assertTrue(FolderSize.eachCommand("/srv", 5).startsWith("set -- '/srv' 5 each\n"));
    }
}
