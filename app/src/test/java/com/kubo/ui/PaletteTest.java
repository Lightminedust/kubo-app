package com.kubo.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaletteTest {

    private static final List<Palette.Entry> ALL = List.of(
            entry("files", "browse, edit, upload, download"),
            entry("services", "systemd: start, stop, at boot, journal"),
            entry("tasks", "cron and timers"),
            entry("terminal", "a shell on the server"),
            entry("local shell", "a shell on this computer"),
            entry("new task", "a cron line, written for you"),
            entry("new account", "an account on the server"),
            entry("network", "ports, firewall, nginx"));

    private static Palette.Entry entry(String name, String hint) {
        return new Palette.Entry(name, hint, "screen", () -> { });
    }

    private static List<String> names(String typed) {
        return Palette.match(ALL, typed).stream().map(Palette.Entry::name).toList();
    }

    @Test
    void aFewLettersFindTheScreenTheyStart() {
        assertEquals("tasks", names("tas").get(0));
        assertEquals("terminal", names("ter").get(0));
        assertEquals("files", names("FIL").get(0), "case does not matter");
    }

    @Test
    void aWordInsideTheNameAndInitialsFindItToo() {
        assertEquals("new account", names("acc").get(0));
        assertEquals("new account", names("na").get(1), "network starts with it; the initials come next");
        assertEquals("local shell", names("shell").get(0));
        assertTrue(names("cron").containsAll(List.of("tasks", "new task")), "the hint is read as well");
        assertTrue(names("zzz").isEmpty());
        assertEquals(ALL.size(), names("").size(), "nothing typed: everything");
    }
}
