package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.kubo.model.services.BootState;
import com.kubo.model.services.Fault;
import com.kubo.model.services.Fault.Kind;
import com.kubo.model.services.Host;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Trouble;
import com.kubo.model.services.Trouble.Needed;
import com.kubo.model.services.Trouble.State;
import com.kubo.model.services.UnitFacts;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Why a service does not run: only what the server says, and what is only likely is not said. */
class FaultTest {

    private static final Instant NOW = Instant.parse("2026-12-24T12:00:00Z");
    private static final ServiceUnit DOWN = ServiceUnit.of("shop-api.service", "", "loaded", "failed", "failed");

    private static UnitFacts facts(String... said) {
        Map<String, String> all = new HashMap<>(Map.of("ExecStart", "{ path=/srv/shop/run ; argv[]=/srv/shop/run --all",
                "WorkingDirectory", "/srv/shop", "User", "shop", "Group", "shops", "Result", "exit-code", "ExecMainCode", "1"));
        for (int i = 0; i < said.length; i += 2) {
            all.put(said[i], said[i + 1]);
        }
        return new UnitFacts(all);
    }

    private static Fault why(ServiceUnit unit, UnitFacts facts, Trouble trouble, String... written) {
        ServicesReport report = new ServicesReport(List.of(unit, ServiceUnit.of("redis.service", "", "loaded", "inactive", "dead")),
                Map.of(unit.name(), facts), Map.of(), List.of(), null, new Host(NOW, ZoneOffset.UTC, "", 1, 0, 0, 0, 0, 0, 0),
                List.of());
        return Fault.of(unit, report, trouble, List.of(written));
    }

    private static Trouble answered(String step, String answer, Needed file) {
        return new Trouble(step, "/srv/shop/run", answer, List.of(), Map.of(step.equals("CHDIR") ? "/srv/shop" : "/srv/shop/run",
                file), "");
    }

    private static Kind program(String answer, State state, String mode, String runs, State with) {
        return why(DOWN, facts("ExecMainStatus", "203"), answered("EXEC", answer, new Needed(state, mode, runs, with))).kind();
    }

    @Test
    void whyItsProgramIsNotStartedIsToldApart() {
        assertEquals(Kind.NO_PROGRAM, program("No such file or directory", State.MISSING, "", "", State.CLOSED));
        assertEquals(Kind.NO_INTERPRETER, program("No such file or directory", State.THERE, "-rwxr-xr-x", "/usr/bin/python2",
                State.MISSING));
        assertEquals(Kind.WINDOWS_LINES, program("No such file or directory", State.THERE, "-rwxr-xr-x", "/bin/bash\\r",
                State.MISSING));
        assertEquals(Kind.NOT_EXECUTABLE, program("Permission denied", State.THERE, "-rw-r--r--", "/bin/bash", State.THERE));
        assertEquals(Kind.NOT_ALLOWED, program("Permission denied", State.THERE, "-rwx------", "/bin/bash", State.THERE));
        assertEquals(Kind.NOT_A_PROGRAM, program("Exec format error", State.THERE, "-rwxr-xr-x", "", State.CLOSED));
        assertEquals(Kind.NO_PROGRAM, program("No such file or directory", State.CLOSED, "", "", State.CLOSED),
                "the account may not look, and systemd says it is not there");
        assertEquals(Kind.NOT_STARTED, program("", State.CLOSED, "", "", State.CLOSED), "nothing says why");
    }

    @Test
    void whatSystemdDoesBeforeItsProgramIsToldByItsNumber() {
        assertEquals(new Fault(Kind.NO_ACCOUNT, "shop", "", 0), why(DOWN, facts("ExecMainStatus", "217"), Trouble.NONE));
        assertEquals(new Fault(Kind.NO_GROUP, "shops", "", 0), why(DOWN, facts("ExecMainStatus", "216"), Trouble.NONE));
        assertEquals(Kind.NO_LOG, why(DOWN, facts("ExecMainStatus", "209"), Trouble.NONE).kind());
        assertEquals(new Fault(Kind.NO_FOLDER, "/srv/shop", "", 0), why(DOWN, facts("ExecMainStatus", "200"), answered("CHDIR",
                "No such file or directory", new Needed(State.MISSING, "", "", State.CLOSED))));
        assertEquals(new Fault(Kind.FOLDER_CLOSED, "/srv/shop", "shop", 0), why(DOWN, facts("ExecMainStatus", "200"),
                answered("CHDIR", "Permission denied", new Needed(State.THERE, "drwx------", "", State.CLOSED))));
        assertEquals(new Fault(Kind.NOT_PREPARED, "NAMESPACE", "No such file or directory", 226), why(DOWN,
                facts("ExecMainStatus", "226"), answered("NAMESPACE", "No such file or directory", new Needed(State.CLOSED, "", "",
                        State.CLOSED))));
    }

    @Test
    void aPortThatIsTakenIsFoundInWhatItWrote() {
        for (String line : List.of("Error: listen EADDRINUSE: address already in use 127.0.0.1:8000",
                "OSError: [Errno 98] Address already in use: ('127.0.0.1', 8000)", "Connection in use: ('0.0.0.0', 8000)",
                "nginx: [emerg] bind() to 0.0.0.0:8000 failed (98: Address already in use)",
                "listen tcp :8000: bind: address already in use", "Port 8000 is already in use")) {
            assertEquals(new Fault(Kind.PORT_TAKEN, "", "", 8000), why(DOWN, facts("ExecMainStatus", "1"), Trouble.NONE, line), line);
        }
        assertEquals(new Fault(Kind.PORT_TAKEN, "", "", 8000), why(DOWN, facts("ExecMainStatus", "1"), Trouble.NONE,
                "Error: listen EADDRINUSE: address already in use", "    at Server.setupListenHandle", "  port: 8000"),
                "said some lines further");
        assertEquals(new Fault(Kind.PORT_TAKEN, "", "", 0), why(DOWN, facts("ExecMainStatus", "1"), Trouble.NONE,
                "12:41:07 [Errno 98] Address already in use"), "neither the time nor the number of the error is the port");
        assertEquals(Kind.CODE, why(DOWN, facts("ExecMainStatus", "1"), Trouble.NONE, "ready on 127.0.0.1:8000").kind());
    }

    @Test
    void whatItsOwnCheckFindsIsTheReason() {
        assertEquals(new Fault(Kind.SETTINGS, "unknown directive in /etc/a:3", "", 0), why(DOWN, facts("ExecMainStatus", "1"),
                new Trouble("", "", "", List.of(), Map.of(), "unknown directive in /etc/a:3")));
        assertEquals(new Fault(Kind.BEFORE, "/srv/shop/check --all", "", 2), why(DOWN, facts(), new Trouble("", "", "",
                List.of(new Trouble.Around("/srv/shop/check --all", 2, false)), Map.of(), "")));
    }

    @Test
    void theRestIsTheWordOfSystemd() {
        assertEquals(Kind.TOO_SLOW, why(DOWN, facts("Result", "timeout", "ExecMainCode", "2", "ExecMainStatus", "15"),
                Trouble.NONE).kind());
        assertEquals(Kind.SILENT, why(DOWN, facts("Result", "watchdog", "ExecMainCode", "3", "ExecMainStatus", "6"), Trouble.NONE)
                .kind());
        assertEquals(Kind.TOO_BIG, why(DOWN, facts("Result", "oom-kill", "ExecMainCode", "2", "ExecMainStatus", "9"), Trouble.NONE)
                .kind());
        assertEquals(new Fault(Kind.NOT_AS_SAID, "forking", "", 0), why(DOWN, facts("Result", "protocol", "Type", "forking"),
                Trouble.NONE));
        assertEquals(new Fault(Kind.SIGNAL, "", "", 11), why(DOWN, facts("Result", "signal", "ExecMainCode", "2", "ExecMainStatus",
                "11"), Trouble.NONE));
        assertEquals(new Fault(Kind.CODE, "", "", 78), why(DOWN, facts("ExecMainStatus", "78"), Trouble.NONE));
        assertEquals(Kind.GAVE_UP, why(DOWN, facts("Result", "start-limit-hit"), Trouble.NONE).kind());
        assertEquals(new Fault(Kind.CODE, "", "", 200 + 50), why(DOWN, facts("ExecMainStatus", "250"), Trouble.NONE),
                "that number is not one of systemd");
    }

    @Test
    void whatRunsOrIsNotExpectedToHasNoFault() {
        ServiceUnit up = ServiceUnit.of("shop-api.service", "", "loaded", "active", "running").withBoot(BootState.ENABLED);
        assertNull(why(up, facts("Result", "success"), Trouble.NONE, "address already in use :8000"), "that was another day");
        assertNull(why(ServiceUnit.of("shop-api.service", "", "loaded", "inactive", "dead"), facts(), Trouble.NONE));
    }

    @Test
    void betweenTwoFallsItIsWhatItWroteThatTells() {
        ServiceUnit up = ServiceUnit.of("shop-api.service", "", "loaded", "active", "running").withBoot(BootState.ENABLED);
        UnitFacts falling = facts("Result", "success", "NRestarts", "41", "ActiveEnterTimestamp", "Thu 2026-12-24 11:59:58 UTC");
        assertEquals(new Fault(Kind.PORT_TAKEN, "", "", 8000), why(up, falling, Trouble.NONE, "address already in use :8000"));
        assertNull(why(up, falling, Trouble.NONE, "ready"));
        ServiceUnit waits = ServiceUnit.of("shop-api.service", "", "loaded", "activating", "auto-restart").withBoot(BootState.ENABLED);
        assertEquals(new Fault(Kind.CODE, "", "", 3), why(waits, facts("ExecMainStatus", "3"), Trouble.NONE),
                "what it fell on is still known while it waits");
    }

    @Test
    void whatItDoesNotRunWithoutIsNamed() {
        ServiceUnit stopped = ServiceUnit.of("shop-api.service", "", "loaded", "inactive", "dead").withBoot(BootState.ENABLED);
        assertEquals(new Fault(Kind.NEEDS, "redis.service", "", 0), why(stopped, facts("Requires", "redis.service"), Trouble.NONE));
        assertNull(why(stopped, facts(), Trouble.NONE), "nobody says why");
    }
}
