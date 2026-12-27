package com.kubo.model.apps;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether PM2's saved list is what it runs, which says if writing it down again loses anything. */
class AppsReportTest {

    private static App app(Manager manager, String name, String status, int processes, boolean saved, int back) {
        return new App(manager, name, IntStream.range(0, processes).mapToObj(i -> new AppProcess(manager, name, i, i, status,
                100 + i, 0, 0, null, 0, "cluster", "", "", "", "", "", 0, "")).toList(), List.of(), saved, back);
    }

    private static AppsReport report(List<String> dropped, App... apps) {
        return new AppsReport(true, true, List.of(apps), 4, 0, 0, "enabled", List.of(), null, null, -1, dropped);
    }

    @Test
    void aListThatBringsEverythingBackIsUpToDate() {
        AppsReport read = report(List.of(), app(Manager.PM2, "web", "online", 4, true, 4),
                app(Manager.PM2, "old", "stopped", 1, true, 0));
        assertTrue(read.changed().isEmpty());
        assertTrue(read.listed());
    }

    @Test
    void whatWouldComeBackOtherwiseIsNamed() {
        App fewer = app(Manager.PM2, "web", "online", 4, true, 2);
        App unsaved = app(Manager.PM2, "api", "online", 1, false, 0);
        App stopped = app(Manager.PM2, "old", "stopped", 1, true, 1);
        assertEquals(List.of(fewer, unsaved, stopped), report(List.of(), fewer, unsaved, stopped,
                app(Manager.PM2, "jobs", "online", 1, true, 1)).changed());
    }

    @Test
    void whatIsNotKnownIsNotSaidToHaveChanged() {
        assertTrue(report(List.of(), app(Manager.PM2, "web", "online", 4, true, -1)).listed());
        // Supervisor has files, not a list to save.
        assertTrue(report(List.of(), app(Manager.SUPERVISOR, "worker", "RUNNING", 2, true, -1)).listed());
    }

    @Test
    void aListThatHasMoreIsNotUpToDateEither() {
        AppsReport read = report(List.of("import"), app(Manager.PM2, "web", "online", 4, true, 4));
        assertTrue(read.changed().isEmpty());
        assertFalse(read.listed());
    }
}
