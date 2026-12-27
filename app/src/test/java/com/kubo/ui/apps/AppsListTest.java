package com.kubo.ui.apps;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Kind;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import com.kubo.ui.apps.AppsList.Said;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/** What the list says of each application: the one thing that matters most, and those in trouble first. */
class AppsListTest {

    /** Half past two in the afternoon, on the server and here. */
    private static final Instant NOW = Instant.parse("2026-12-02T14:30:00Z");
    private static final LocalDateTime CLOCK = LocalDateTime.of(2026, 12, 2, 14, 30);

    private static App app(String name, boolean saved, String... statuses) {
        return new App(Manager.PM2, name, IntStream.range(0, statuses.length).mapToObj(i -> new AppProcess(Manager.PM2, name, i,
                i, statuses[i], 100 + i, 0, 0, NOW.minusSeconds(7200), 0, "cluster", "", "", "", "", "", 0, "")).toList(),
                List.of(), saved);
    }

    private static Said said(App app, Moment... moments) {
        AppsReport report = new AppsReport(true, false, List.of(app), 4, 0, 0, "enabled", List.of());
        return AppsList.said(app, report, lives(app, moments), NOW);
    }

    private static Lives lives(App app, Moment... moments) {
        return new Lives(Map.of(app.key(), new AppLife(List.of(moments), false)), OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC), NOW,
                null, Map.of(), "");
    }

    private static Moment moment(Kind kind, LocalDateTime at, int count, int code, String signal, boolean up) {
        return new Moment(kind, at.minusMinutes(count - 1), at, count, 1, code, signal, up);
    }

    @Test
    void thoseInTroubleComeFirstAndThoseThatAreStoppedLast() {
        App stopped = app("old", true, "stopped");
        App one = app("web", true, "online");
        App partly = app("api", true, "online", "errored");
        App crashed = app("jobs", true, "errored");
        App two = app("admin", true, "online");
        assertEquals(List.of(crashed, partly, one, two, stopped), AppsList.inOrder(List.of(stopped, one, partly, crashed, two), Lives.NONE, NOW),
                "and the others keep the order of their manager");
    }

    /** PM2 never gives up on one that takes more than a second to fall. */
    @Test
    void oneThatFallsAgainAndAgainComesBeforeThoseThatRun() {
        App web = app("web", true, "online");
        App jobs = app("jobs", true, "online");
        App partly = app("api", true, "online", "errored");
        Moment loop = new Moment(Kind.FELL, CLOCK.minusMinutes(3), CLOCK.minusSeconds(1), 160, 1, 1, "", true);
        assertEquals(new Said("falls again and again", MapSigns.ALERT), said(jobs, loop));
        Lives lives = lives(jobs, loop);
        assertEquals(List.of(jobs, partly, web), AppsList.inOrder(List.of(web, partly, jobs), lives, NOW));
        assertEquals(new Said("fell 160 times", MapSigns.AMBER), said(jobs, new Moment(Kind.FELL, CLOCK.minusMinutes(13),
                CLOCK.minusMinutes(10), 160, 1, 1, "", true)), "it has held for ten minutes since");
        assertEquals(new Said("fell 160 times", MapSigns.AMBER), said(jobs, loop, moment(Kind.RESTARTED, CLOCK, 1, 0, "", true)),
                "somebody just started it again");
        assertEquals(new Said("fell 3 times", MapSigns.AMBER), said(jobs, new Moment(Kind.FELL, CLOCK.minusHours(20),
                CLOCK.minusSeconds(5), 3, 1, 1, "", true)), "three times in a day is not without end");
        assertEquals(new Said("falls again and again", MapSigns.ALERT), said(jobs, moment(Kind.FELL, CLOCK.minusMinutes(3), 1, 1, "",
                true), moment(Kind.FELL, CLOCK.minusMinutes(2), 1, 2, "", true), moment(Kind.FELL, CLOCK.minusMinutes(1), 1, 1, "",
                true)), "whatever it ended on each time");
        assertEquals(new Said("fell 2 times", MapSigns.AMBER), said(jobs, moment(Kind.FELL, CLOCK, 2, 1, "", true)));
    }

    @Test
    void oneThatCrashedSaysWhenAndOnWhat() {
        App crashed = app("jobs", true, "errored");
        assertEquals(new Said("crashed", MapSigns.ALERT), said(crashed));
        assertEquals(new Said("crashed at 14:02 · exit code 1", MapSigns.ALERT),
                said(crashed, moment(Kind.GIVEN_UP, CLOCK.minusMinutes(28), 16, 1, "", false)));
        assertEquals(new Said("crashed on 30 Nov 14:30 · killed", MapSigns.ALERT),
                said(crashed, moment(Kind.FELL, CLOCK.minusDays(2), 1, 0, "SIGKILL", false)));
    }

    @Test
    void oneThatRunsSaysWhatWentWrongDuringTheDay() {
        App web = app("web", true, "online");
        assertEquals(new Said("up for 2 h", Flow.MUTED), said(web));
        assertEquals(new Said("fell at 13:30", MapSigns.AMBER), said(web, moment(Kind.FELL, CLOCK.minusHours(1), 1, 1, "", true)));
        assertEquals(new Said("fell 3 times", MapSigns.AMBER), said(web, moment(Kind.FELL, CLOCK.minusHours(1), 3, 1, "", true)));
        assertEquals(new Said("too much memory", MapSigns.AMBER),
                said(web, moment(Kind.TOO_BIG, CLOCK.minusHours(1), 2, 0, "", true)));
        assertEquals(new Said("up for 2 h", Flow.MUTED), said(web, moment(Kind.FELL, CLOCK.minusDays(2), 3, 1, "", true)),
                "what is older than a day is not news any more");
    }

    @Test
    void severalProcessesAreCounted() {
        assertEquals(new Said("4 processes · 2 h", Flow.MUTED), said(app("web", true, "online", "online", "online", "online")));
        assertEquals(new Said("3 of 4 online", MapSigns.AMBER), said(app("web", true, "online", "online", "online", "stopped")));
    }

    @Test
    void oneThatWouldNotComeBackSaysIt() {
        assertEquals(new Said("does not come back", MapSigns.AMBER), said(app("web", false, "online")));
    }

    @Test
    void oneThatIsStoppedSaysSinceWhen() {
        App old = app("old", true, "stopped");
        assertEquals(new Said("stopped", MapSigns.MUTED), said(old));
        assertEquals(new Said("stopped for 3 h", MapSigns.MUTED),
                said(old, moment(Kind.STOPPED, CLOCK.minusHours(3), 1, 0, "", false)));
    }
}
