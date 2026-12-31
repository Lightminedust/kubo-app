package com.kubo.health;

import com.kubo.command.CommandEntry;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A server that does not answer is not a server with nothing to say. */
class HealthServiceTest {

    private static final Finding BAD = Finding.fix("services", "nginx failed", "", "nginx.service");
    private static final Finding GOOD = Finding.fine("services", "the rest runs", "");
    private static final Gauge MEASURED = Gauge.dots(List.of(new Gauge.Mark("ssh", Gauge.Tone.GOOD)), "1 running");

    private static CommandEntry sent(boolean answered) {
        return new CommandEntry(Instant.EPOCH, "systemctl", false, answered ? 0 : CommandEntry.NOT_RUN, "",
                answered ? "" : "no complete answer within 15 s", Duration.ofSeconds(1));
    }

    @Test
    void whatWasAllAnsweredStaysAsItIs() {
        HealthService.Answer read = new HealthService.Answer(List.of(BAD, GOOD), MEASURED);
        assertSame(read, HealthService.told("services", read, List.of(sent(true), sent(true))));
    }

    @Test
    void whatHadNoAnswerAtAllSaysOnlyThat() {
        HealthService.Answer told = HealthService.told("services", new HealthService.Answer(List.of(GOOD), MEASURED),
                List.of(sent(false), sent(false)));
        assertEquals(List.of(Finding.silent("services", "the server did not answer", "no complete answer within 15 s")),
                told.findings());
        assertEquals(Gauge.NONE, told.gauge());
    }

    @Test
    void whatIsWrongIsKeptAndNothingIsCalledFineWhenAPartIsMissing() {
        HealthService.Answer told = HealthService.told("services", new HealthService.Answer(List.of(BAD, GOOD), MEASURED),
                List.of(sent(true), sent(false), sent(true)));
        assertEquals(List.of(BAD, Finding.silent("services", "1 reading of 3 had no answer", "no complete answer within 15 s")),
                told.findings());
        assertEquals(MEASURED, told.gauge());
    }

    @Test
    void whatWasReadOnTheWayIsKeptWhenAPartIsMissing() {
        HealthService.Aside aside = new HealthService.Aside(2, List.of(1, 0, 1), List.of(), java.time.ZoneOffset.UTC, "", null);
        HealthService.Answer read = new HealthService.Answer(List.of(GOOD), MEASURED, List.of(), aside);
        assertEquals(aside, HealthService.told("tasks", read, List.of(sent(true), sent(false))).aside());
        assertSame(HealthService.Aside.NOTHING, new HealthService.Answer(List.of(GOOD), MEASURED).aside());
    }
}
