package com.kubo.files;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TrashTest {

    private static final String OWN = "/home/nell/.local/share/Trash";

    @Test
    void aPathIsWrittenAsTheStandardAsks() {
        assertEquals("/srv/caf%C3%A9%20100%25", Trash.written("/srv/café 100%"));
        assertEquals("/srv/café 100%", Trash.read("/srv/caf%C3%A9%20100%25"));
        assertEquals("/srv/50%", Trash.read("/srv/50%"), "written by another program without its percent");
    }

    @Test
    void whereEachThingWent() {
        List<Trash.Went> went = Trash.went("put|/srv/a|" + OWN + "|a.2\ngone|/srv/b|\nmounted|/mnt|\n"
                + "failed|/srv/c|mv: cannot move: Permission denied\n");
        assertTrue(went.get(0).kept());
        assertEquals("a.2", went.get(0).name());
        assertEquals(Trash.Fate.GONE, went.get(1).fate());
        assertEquals(Trash.Fate.MOUNTED, went.get(2).fate());
        assertEquals("mv: cannot move: Permission denied", went.get(3).why());
    }

    @Test
    void whatIsInTheTrashesTheLastThrownFirst() {
        List<Trash.Thrown> read = Trash.list(String.join("\n", "@@@ " + OWN, "i|2026-12-20T08:00:00|/srv/a|a",
                "i|2026-12-25T09:30:00|/srv/old%20logs|old logs", "f|f|120|a", "f|d|4096|old logs", "f|f|5|stray",
                "d|9000|old logs", "@@@ /mnt/data/.Trash-1000", "i|2026-12-24T10:00:00|dump.sql|dump.sql", "f|f|77|dump.sql",
                "@@end"));

        assertEquals(List.of("old logs", "dump.sql", "a", "stray"), read.stream().map(Trash.Thrown::name).toList());
        assertEquals("/srv/old logs", read.get(0).path());
        assertEquals(9000, read.get(0).bytes());
        assertTrue(read.get(0).folder());
        assertEquals("/mnt/data/dump.sql", read.get(1).path(), "written from the top of its disk");
        assertEquals("", read.get(3).path(), "where a stray one was is not known");
        assertEquals(LocalDateTime.of(2026, 12, 20, 8, 0), read.get(2).when());
    }

    @Test
    void manyPathsAreSentInSeveralCommands() {
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            paths.add("/srv/a-rather-long-folder-name/with-a-file-number-" + i);
        }
        List<String> commands = Trash.put(paths);
        assertTrue(commands.size() > 1);
        assertTrue(commands.stream().allMatch(command -> command.length() < 100_000));
        List<String> back = Trash.back(paths.stream().map(path -> new Trash.Thrown(OWN, path.substring(path.lastIndexOf('/') + 1),
                path, null, false, -1)).toList());
        assertTrue(back.size() > 1);
        assertTrue(back.stream().allMatch(command -> command.startsWith("set -- back '") && command.length() < 100_000));
        assertEquals(2000, commands.stream().mapToInt(command -> command.split("number-").length - 1).sum() / 2);
    }

    @Test
    void theTopAndWhatIsNotInATrashAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> Trash.put(List.of("/")));
        assertThrows(IllegalArgumentException.class, () -> Trash.put(List.of("srv")));
        assertThrows(IllegalArgumentException.class, () -> Trash.empty(List.of(
                new Trash.Thrown("/srv", "shop", "/srv/shop", null, true, -1))));
        assertThrows(IllegalArgumentException.class, () -> Trash.empty(List.of(
                new Trash.Thrown(OWN, "../../x", "/srv/shop", null, true, -1))));
        assertThrows(IllegalArgumentException.class, () -> Trash.empty(List.of(new Trash.Thrown(OWN, "..", "", null, true, -1))));
    }

    @Test
    void fromATrashThingsOnlyGoForGood() {
        assertTrue(Trash.inside(OWN + "/files/a"));
        assertTrue(Trash.inside("/mnt/data/.Trash-1000/files/a"));
        assertFalse(Trash.inside("/srv/Trash/a"));
    }
}
