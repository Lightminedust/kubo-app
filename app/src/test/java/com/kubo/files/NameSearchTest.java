package com.kubo.files;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NameSearchTest {

    @Test
    void theTextIsMatchedAsItIsWrittenAnywhereInTheName() {
        assertEquals("a\\*b\\?\\[c\\]\\\\", NameSearch.glob("a*b?[c]\\"));

        String command = NameSearch.command("/srv/my site", "log's");

        assertTrue(command.contains("'/srv/my site'"), command);
        assertTrue(command.contains("-iname '*log'\\''s*'"), command);
        assertTrue(command.contains("-xdev"), command);
        assertTrue(command.contains("-maxdepth " + NameSearch.DEPTH), command);
    }

    @Test
    void readsWhatFindSaysEachEntryIs() {
        NameSearch.Result result = NameSearch.parse("d\t4096\t/srv/site\nf\t12\t/srv/site/a.log\r\n"
                + "l\t7\t/srv/x\np\t0\t/srv/fifo\n?\t-1\t/srv/y\nnot a line\n", "", true);

        assertFalse(result.failed());
        assertFalse(result.more());
        assertEquals(5, result.found().size());
        assertEquals(new NameSearch.Found("/srv/site", NameSearch.Kind.FOLDER, 4096), result.found().get(0));
        assertEquals(new NameSearch.Found("/srv/site/a.log", NameSearch.Kind.FILE, 12), result.found().get(1));
        assertEquals(NameSearch.Kind.LINK, result.found().get(2).kind());
        assertEquals(NameSearch.Kind.OTHER, result.found().get(3).kind());
        assertEquals(new NameSearch.Found("/srv/y", NameSearch.Kind.UNKNOWN, -1), result.found().get(4));
    }

    @Test
    void saysWhenThereWereMoreThanShown() {
        StringBuilder output = new StringBuilder();
        for (int i = 0; i <= NameSearch.MOST; i++) {
            output.append("f\t1\t/srv/f").append(i).append('\n');
        }

        NameSearch.Result result = NameSearch.parse(output.toString(), "", true);

        assertTrue(result.more());
        assertEquals(NameSearch.MOST, result.found().size());
    }

    @Test
    void aFolderThatIsNotThereOrNoAnswerIsSaid() {
        assertEquals("No such folder", NameSearch.parse("", "No such folder\n", true).error());
        assertTrue(NameSearch.parse("", "", false).failed());
        assertTrue(NameSearch.parse("", "", true).found().isEmpty());
        assertFalse(NameSearch.parse("", "", true).failed());
    }
}
