package com.kubo.ui.logs;

import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Session;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogReportTest {

    private static final Instant START = Instant.parse("2026-12-20T09:00:00Z");

    private static Command run(int second, String command, int exit, String error, boolean root) {
        return new Command(START.plusSeconds(second), "SERVICES", command, exit, 40, 10, error, root, false);
    }

    private static final List<Session> TWO = List.of(
            new Session(Path.of("late"), "alex@203.0.113.42:22", START.plusSeconds(4000),
            List.of(run(4001, "docker restart shop-api", 0, "", false))),
            new Session(Path.of("early"), "alex@203.0.113.42:22", START, List.of(run(1, "cat /proc/stat", 0, "", false),
                    run(2, "systemctl restart nginx.service", 0, "", true), run(3, "systemctl start shop.service", 1, "password=hunter2", true),
                    run(4, "cd '/srv/shop' && docker compose up -d", 0, "", false), run(5, "crontab -u deploy -", 0, "", true))));

    @Test
    void theReportGoesFromTheFirstToTheLastAndLeavesOutWhatWasAnswered() {
        String page = LogReport.page("Logs", TWO, false);
        assertTrue(page.indexOf("nginx.service") < page.indexOf("docker restart shop-api"));
        assertFalse(page.contains("hunter2"), "what a command said when it failed may hold a secret");
        assertFalse(page.contains("/proc/stat"));
        assertTrue(page.contains("exit 1"));
        assertTrue(LogReport.page("Logs", TWO, true).contains("1 reading"));
    }

    @Test
    void theScriptRunsWhatWorkedAndNothingElse() {
        String script = LogReport.script("Logs", TWO);
        assertTrue(script.startsWith("#!/bin/sh\n"));
        assertTrue(script.contains("id -u"), "root is asked for at once, not half way");
        assertTrue(script.contains("\nsystemctl restart nginx.service\n"));
        assertTrue(script.contains("\n# systemctl start shop.service\n"), "one that failed is there but does nothing");
        assertTrue(script.contains("(\ncd '/srv/shop' && docker compose up -d\n)"), "it leaves its folder in a shell of its own");
        assertTrue(script.contains("\n# crontab -u deploy -\n"), "one that was given a file would wait for it");
        assertFalse(script.contains("hunter2"));
        assertEquals(-1, script.indexOf("/proc/stat"));
    }
}
