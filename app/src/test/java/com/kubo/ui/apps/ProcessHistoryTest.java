package com.kubo.ui.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Manager;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

/** What each process used is kept as long as it is drawn, and no longer. */
class ProcessHistoryTest {

    private static final Instant START = Instant.parse("2026-12-02T10:00:00Z");

    private static AppProcess process(int id, String status, double cpu) {
        return new AppProcess(Manager.PM2, "api", id, id, status, 100 + id, cpu, 1000, START, 0, "cluster",
                "/srv/api.js", "/srv", "", "", "", 0, "");
    }

    private static AppsReport report(AppProcess... processes) {
        App app = new App(Manager.PM2, "api", List.of(processes), List.of(), true);
        return new AppsReport(true, false, List.of(app), 4, 0, 0, "", List.of());
    }

    @Test
    void eachProcessKeepsItsOwnLine() {
        ProcessHistory history = new ProcessHistory();
        AppsReport read = report(process(0, "online", 12), process(1, "online", 3));
        history.add(read, START);
        App app = read.apps().get(0);
        assertEquals(12, history.of(app, app.processes().get(0)).get(0).cpu());
        assertEquals(3, history.of(app, app.processes().get(1)).get(0).cpu());
    }

    @Test
    void allOfThemTogetherAreOneLine() {
        ProcessHistory history = new ProcessHistory();
        AppsReport read = report(process(0, "online", 12), process(1, "online", 3), process(2, "stopped", 9));
        history.add(read, START);
        // One of them was not there yet at the reading before.
        history.add(report(process(0, "online", 20)), START.minusSeconds(5));
        List<ProcessHistory.Sample> all = history.of(read.apps().get(0));
        assertEquals(List.of(20.0, 15.0), all.stream().map(ProcessHistory.Sample::cpu).toList());
        assertEquals(List.of(1000L, 3000L), all.stream().map(ProcessHistory.Sample::memory).toList());
    }

    @Test
    void aStoppedProcessUsesNothing() {
        ProcessHistory history = new ProcessHistory();
        AppsReport read = report(process(0, "stopped", 12));
        history.add(read, START);
        App app = read.apps().get(0);
        assertEquals(0, history.of(app, app.processes().get(0)).get(0).cpu());
    }

    @Test
    void whatIsPastTheWindowGoes() {
        ProcessHistory history = new ProcessHistory();
        AppsReport read = report(process(0, "online", 5), process(1, "online", 5));
        for (int second = 0; second <= 900; second += 5) {
            history.add(second < 100 ? read : report(process(0, "online", 5)), START.plusSeconds(second));
        }
        App app = read.apps().get(0);
        List<ProcessHistory.Sample> kept = history.of(app, app.processes().get(0));
        assertTrue(kept.size() <= 70, "five minutes and a little, not fifteen: " + kept.size());
        assertTrue(history.of(app, app.processes().get(1)).isEmpty(), "a process long gone is forgotten");
    }
}
