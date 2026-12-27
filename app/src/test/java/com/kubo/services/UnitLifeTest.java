package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.services.ServiceUnit;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/** The life of a service, told from what systemd wrote in the journal: the lines are as the script gives them. */
class UnitLifeTest {

    private static final String STARTED = "39f53479d3a045ac8e11786248231fbf";
    private static final String NOT_STARTED = "be02cf6855d2428ba40df7e9d022f03d";
    private static final String STOPPING = "de5b426a63be47a7b6ac3eaac82e2f6f";
    private static final String STOPPED = "9d1aaa27d60140bd96365438aad20286";
    private static final String RELOADED = "7b05ebc668384222baa8881179cfda54";
    private static final String PROCESS = "98e322203f7a4ed290d09fe03c09fe15";
    private static final String FAILED = "d9b373ed55a64feb8242e02dbe79a49c";
    private static final String RETURNS = "5eb03494b6584870a536b337290809b3";
    private static final String ENDED = "7ad2d189f7e94e70a38c781354912448";
    private static final String NO_MEMORY = "fe6faa94e7774663a0da52717891d8ef";

    /** Noon, on a server that was up for a day. */
    private static final LocalDateTime NOON = LocalDateTime.of(2026, 12, 24, 12, 0);

    private final List<String> lines = new ArrayList<>();
    private String boot = "b1";
    private LocalDateTime up = NOON.minusDays(1);

    private UnitLifeTest at(LocalDateTime when, String id, String... said) {
        String[] all = {"-", "-", "-", "-"};
        System.arraycopy(said, 0, all, 0, said.length);
        lines.add(0, when.toEpochSecond(ZoneOffset.UTC) * 1_000_000 + " " + java.time.Duration.between(up, when).toNanos() / 1000
                + " " + id + " " + boot + " " + String.join(" ", all));
        return this;
    }

    private List<Moment> told(String active, String sub, String type) {
        return UnitLife.of(lines, ZoneOffset.UTC, ServiceUnit.of("shop-api.service", "", "loaded", active, sub).withType(type))
                .moments();
    }

    private List<Kind> kinds() {
        return told("active", "running", "simple").stream().map(Moment::kind).toList();
    }

    @Test
    void whatStartsSoonAfterTheServerStartedWithIt() {
        at(up.plusSeconds(9), STARTED);
        assertEquals(List.of(Kind.REBOOTED), kinds());
        lines.clear();
        at(NOON, STARTED);
        assertEquals(List.of(Kind.STARTED), kinds());
    }

    @Test
    void stoppedAndStartedAtOnceIsRestarted() {
        at(up.plusSeconds(9), STARTED);
        at(NOON, STOPPING).at(NOON.plusSeconds(2), STOPPED).at(NOON.plusSeconds(3), STARTED);
        assertEquals(List.of(Kind.REBOOTED, Kind.RESTARTED), kinds());
        lines.clear();
        at(NOON, STOPPING).at(NOON.plusSeconds(2), STOPPED).at(NOON.plusHours(3), STARTED);
        assertEquals(List.of(Kind.STOPPED, Kind.STARTED), kinds());
        assertFalse(told("active", "running", "simple").get(0).up());
    }

    @Test
    void aFallIsToldWithWhatItsProgramEndedWith() {
        at(up.plusSeconds(9), STARTED).at(NOON, PROCESS, "exited", "3").at(NOON, FAILED, "-", "-", "exit-code");
        List<Moment> told = told("failed", "failed", "simple");
        assertEquals(List.of(Kind.REBOOTED, Kind.FELL), told.stream().map(Moment::kind).toList());
        assertEquals(3, told.get(1).code());
        assertFalse(told.get(1).up());
    }

    @Test
    void fallsCloseToEachOtherAreOneTroubleAndItComesBackAfterThem() {
        for (int i = 0; i < 3; i++) {
            LocalDateTime then = NOON.plusMinutes(i);
            at(then, PROCESS, "killed", "SEGV").at(then, FAILED, "-", "-", "signal").at(then.plusSeconds(1), RETURNS)
                    .at(then.plusSeconds(2), STARTED);
        }
        List<Moment> told = told("active", "running", "simple");
        assertEquals(1, told.size());
        assertEquals(3, told.get(0).count());
        assertEquals("SIGSEGV", told.get(0).signal());
        assertTrue(told.get(0).up(), "systemd started it again");
    }

    @Test
    void oneThatFellTooOftenIsGivenUp() {
        for (int i = 0; i < 5; i++) {
            LocalDateTime then = NOON.plusSeconds(i * 5L);
            at(then, PROCESS, "exited", "203").at(then, FAILED, "-", "-", "exit-code");
            if (i < 4) {
                at(then.plusSeconds(1), RETURNS).at(then.plusSeconds(2), STARTED);
            }
        }
        List<Moment> told = told("failed", "failed", "simple");
        assertEquals(List.of(Kind.GIVEN_UP), told.stream().map(Moment::kind).toList());
        assertEquals(5, told.get(0).count());
        assertEquals(203, told.get(0).code());
    }

    @Test
    void whyItWasSlowIsNotTheSignalThatEndedIt() {
        at(NOON, PROCESS, "killed", "TERM").at(NOON, FAILED, "-", "-", "timeout");
        assertEquals("timeout", told("failed", "failed", "simple").get(0).signal());
        lines.clear();
        at(NOON, PROCESS, "dumped", "ABRT").at(NOON, FAILED, "-", "-", "watchdog");
        assertEquals("watchdog", told("failed", "failed", "simple").get(0).signal());
    }

    @Test
    void theKernelThatEndsItForItsMemoryIsSaid() {
        at(NOON, NO_MEMORY).at(NOON, PROCESS, "killed", "KILL").at(NOON, FAILED, "-", "-", "oom-kill");
        assertEquals(Kind.TOO_BIG, told("failed", "failed", "simple").get(0).kind());
    }

    @Test
    void toldToStopItEndsAsItLikes() {
        at(up.plusSeconds(9), STARTED).at(NOON, STOPPING).at(NOON.plusSeconds(1), PROCESS, "exited", "143")
                .at(NOON.plusSeconds(1), FAILED, "-", "-", "exit-code");
        List<Moment> told = told("failed", "failed", "simple");
        assertEquals(List.of(Kind.REBOOTED, Kind.STOPPED), told.stream().map(Moment::kind).toList(), "somebody asked for it");
    }

    @Test
    void whatItNeedsMayKeepItFromStarting() {
        at(NOON, NOT_STARTED);
        assertEquals("dependency", told("inactive", "dead", "simple").get(0).signal());
        lines.clear();
        at(NOON, PROCESS, "exited", "1").at(NOON, FAILED, "-", "-", "exit-code").at(NOON.plusSeconds(1), NOT_STARTED);
        assertEquals(1, told("failed", "failed", "simple").size(), "the same fall told twice is one");
    }

    @Test
    void oneThatEndsByItselfDidSo() {
        at(up.plusSeconds(9), STARTED).at(NOON, ENDED);
        assertEquals(List.of(Kind.REBOOTED, Kind.ENDED), kinds());
        lines.clear();
        at(NOON.minusDays(1), STARTED).at(NOON, STARTED);
        assertEquals(List.of(Kind.ENDED, Kind.ENDED), told("inactive", "dead", "oneshot").stream().map(Moment::kind).toList(),
                "one that runs once is told by each time it ran");
    }

    @Test
    void theServerGoingDownIsNotAStop() {
        at(up.plusSeconds(9), STARTED).at(NOON, STOPPING).at(NOON.plusSeconds(1), STOPPED);
        boot = "b2";
        up = NOON.plusMinutes(1);
        at(NOON.plusMinutes(1).plusSeconds(8), STARTED);
        assertEquals(List.of(Kind.REBOOTED, Kind.REBOOTED), kinds());
    }

    @Test
    void readAgainIsNotStartedAgain() {
        at(up.plusSeconds(9), STARTED).at(NOON, RELOADED);
        assertEquals(List.of(Kind.REBOOTED, Kind.RELOADED), kinds());
        assertTrue(told("active", "running", "simple").get(1).up());
    }

    @Test
    void whatCannotBeReadIsLeftOut() {
        lines.addAll(List.of("", "- - - - - - - -", "not a line at all", "1 2 3"));
        at(NOON, STARTED);
        assertEquals(1, kinds().size());
        assertFalse(UnitLife.of(lines, ZoneOffset.UTC, ServiceUnit.of("a.service", "", "", "active", "running")).cut());
        List<String> many = new ArrayList<>();
        for (int i = 0; i < UnitLife.MOST; i++) {
            many.add(lines.get(0));
        }
        AppLife cut = UnitLife.of(many, ZoneOffset.UTC, ServiceUnit.of("a.service", "", "", "active", "running"));
        assertTrue(cut.cut(), "with all the lines that were asked for, there is more before");
    }

    @Test
    void signalsHaveTheirNameWhateverTheVersion() {
        assertEquals("SIGKILL", UnitLife.signal("9"));
        assertEquals("SIGKILL", UnitLife.signal("KILL"));
        assertEquals("SIGRTMIN+3", UnitLife.signal("RTMIN+3"));
        assertEquals("", UnitLife.signal("-"));
    }
}
