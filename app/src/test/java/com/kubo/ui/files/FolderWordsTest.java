package com.kubo.ui.files;

import com.kubo.files.FolderSize;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FolderWordsTest {

    private static String words(String... lines) {
        return DetailsPanel.words(FolderSize.parse("/srv", String.join("\n", lines)));
    }

    @Test
    void theFigureSaysWhatIsNotInIt() {
        assertEquals("12 KB", words("@@mounts 0 0", "@@df 1000 400", "@@size 12288", "@@closed 0"));
        assertEquals("over 12 KB", words("@@mounts 0 0", "@@df 1000 400", "@@size 12288", "@@closed 3"));
        assertEquals("12 KB  on this disk", words("@@mounts 0 2", "@@df 1000 400", "@@size 12288", "@@closed 0"));
        assertEquals("over 12 KB  on this disk", words("@@mounts 0 2", "@@df 1000 400", "@@size 12288", "@@closed 1"));
    }

    @Test
    void aDiskSaysHowFullItIsAndTheRestIsNotMadeUp() {
        assertEquals("400 KB of 1000 KB", words("@@mounts 1 4", "@@df 1000 400"));
        assertEquals("not on a disk", words("@@mounts 1 0", "@@df 0 0"));
        assertEquals("too long to count", words("@@mounts 0 0", "@@df 1000 400", "@@late", "@@size "));
        assertEquals("not readable", words("@@mounts 0 0", "@@df ", "@@size "));
    }
}
