package com.kubo.model.apps;

import com.kubo.model.apps.AfterRestart.Cure;
import com.kubo.model.apps.AfterRestart.Fate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What becomes of an application when the server restarts, and what would bring it back as it is now. */
class AfterRestartTest {

    private static App pm2(String status, int processes, boolean saved, int back) {
        List<AppProcess> all = new ArrayList<>();
        for (int i = 0; i < processes; i++) {
            all.add(new AppProcess(Manager.PM2, "web", i, i, status, 100 + i, 0, 0, null, 0, "cluster", "", "", "", "",
                    "", 0, ""));
        }
        return new App(Manager.PM2, "web", all, List.of(), saved, back);
    }

    private static AfterRestart after(App app, String boot) {
        return AfterRestart.of(app, new AppsReport(true, false, List.of(app), 4, 0, 0, boot, List.of()), Lives.NONE);
    }

    @Test
    void whatIsSavedComesBackWhenPm2Does() {
        assertEquals(new AfterRestart(Fate.RUNS, 2, Cure.NONE), after(pm2("online", 2, true, 2), "enabled"));
        assertEquals(new AfterRestart(Fate.RUNS, 2, Cure.SAVE), after(pm2("online", 4, true, 2), "enabled"));
        assertEquals(new AfterRestart(Fate.GONE, 0, Cure.SAVE), after(pm2("online", 2, false, 0), "enabled"));
    }

    @Test
    void whatWasSavedStoppedStaysStopped() {
        assertEquals(new AfterRestart(Fate.STOPPED, 0, Cure.NONE), after(pm2("stopped", 1, true, 0), "enabled"));
        assertEquals(new AfterRestart(Fate.STOPPED, 0, Cure.SAVE), after(pm2("online", 1, true, 0), "enabled"));
        assertEquals(new AfterRestart(Fate.RUNS, 1, Cure.SAVE), after(pm2("stopped", 1, true, 1), "enabled"));
    }

    @Test
    void nothingComesBackWithoutPm2() {
        assertEquals(new AfterRestart(Fate.GONE, 0, Cure.BOOT), after(pm2("online", 2, true, 2), "absent"));
        assertEquals(new AfterRestart(Fate.GONE, 0, Cure.BOOT), after(pm2("online", 2, false, 0), "disabled"));
        assertEquals(new AfterRestart(Fate.GONE, 0, Cure.BOOT), after(pm2("errored", 1, true, 1), "disabled"));
        assertEquals(new AfterRestart(Fate.GONE, 0, Cure.NONE), after(pm2("stopped", 1, true, 0), "absent"));
    }

    @Test
    void whatCouldNotBeReadIsNotSaid() {
        assertEquals(new AfterRestart(Fate.UNKNOWN, -1, Cure.NONE), after(pm2("online", 2, true, 2), ""));
        assertEquals(new AfterRestart(Fate.GONE, 0, Cure.SAVE), after(pm2("online", 2, false, 0), ""));
    }

    @Test
    void supervisorStartsWhatItIsToldTo() {
        App app = new App(Manager.SUPERVISOR, "worker", List.of(new AppProcess(Manager.SUPERVISOR, "worker:worker_00", -1, 0,
                "RUNNING", 12, 0, 0, null, 0, "program", "", "", "", "", "", 0, "")), List.of(), true, -1);
        AppsReport report = new AppsReport(false, true, List.of(app), 4, 0, 0, "", List.of());
        assertEquals(Fate.UNKNOWN, AfterRestart.of(app, report, Lives.NONE).fate());
        assertEquals(Fate.RUNS, AfterRestart.of(app, report, lives(true, "enabled")).fate());
        assertEquals(Fate.GONE, AfterRestart.of(app, report, lives(true, "disabled")).fate());
        assertEquals(Fate.STOPPED, AfterRestart.of(app, report, lives(false, "enabled")).fate());
    }

    private static Lives lives(boolean auto, String supervisor) {
        return new Lives(Map.of(), null, null, null, Map.of("worker:worker_00", auto), supervisor);
    }
}
