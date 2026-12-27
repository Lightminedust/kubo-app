package com.kubo.tasks;

import com.kubo.i18n.Words;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.Doing;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.TimerTask;
import com.kubo.model.tasks.Findings;
import com.kubo.model.tasks.Trouble;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TaskWordsTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final Instant NOW = at("2026-12-24T09:41:00");

    private static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(PARIS).toInstant();
    }

    private static String when(String schedule) {
        return TaskWords.when(CronSchedule.parse(schedule));
    }

    @BeforeEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    @AfterEach
    void back() {
        Words.use(Words.Language.ENGLISH);
    }

    // When

    @Test
    void aScheduleIsSaidTheWayPeopleSayIt() {
        assertEquals("every day at 03:30", when("30 3 * * *"));
        assertEquals("every day at 00:00 and 12:00", when("0 0,12 * * *"));
        assertEquals("every minute", when("* * * * *"));
        assertEquals("every 5 minutes", when("*/5 * * * *"));
        assertEquals("every hour", when("@hourly"));
        assertEquals("every hour at :15", when("15 * * * *"));
        assertEquals("every 6 hours", when("0 */6 * * *"));
        assertEquals("every 6 hours at :20", when("20 */6 * * *"));
        assertEquals("every 30 minutes from 08:00 to 18:30", when("0,30 8-18 * * *"));
        assertEquals("every hour from 09:00 to 17:00", when("0 9-17 * * *"));
        assertEquals("at every boot", when("@reboot"));
    }

    @Test
    void theDaysAreNamed() {
        assertEquals("mondays and fridays at 04:30", when("30 4 * * 1,5"));
        assertEquals("monday to friday at 07:00", when("0 7 * * 1-5"));
        assertEquals("weekends at 10:00", when("0 10 * * 0,6"));
        assertEquals("sundays at 02:00", when("0 2 * * 7"));
        assertEquals("the 1st of the month at 00:00", when("@monthly"));
        assertEquals("days 1st and 15th of the month at 05:00", when("0 5 1,15 * *"));
        assertEquals("every other day at 03:00", when("0 3 */2 * *"));
        assertEquals("the 1st of the month and mondays at 06:00", when("0 6 1 * 1"));
        assertEquals("the 1st of the month at 00:00, only in january", when("@yearly"));
        assertEquals("the 1st of the month at 04:00, every 3 months", when("0 4 1 */3 *"));
        assertEquals("0 3 */2 * 1", when("0 3 */2 * 1"), "both have to be right: its five fields say it better");
    }

    @Test
    void theyAreSaidInFrenchToo() {
        Words.use(Words.Language.FRENCH);
        assertEquals("tous les jours à 03:30", when("30 3 * * *"));
        assertEquals("toutes les 5 minutes", when("*/5 * * * *"));
        assertEquals("le lundi et le vendredi à 04:30", when("30 4 * * 1,5"));
        assertEquals("du lundi au vendredi à 07:00", when("0 7 * * 1-5"));
        assertEquals("le 1er du mois à 00:00", when("@monthly"));
        assertEquals("à chaque démarrage", when("@reboot"));
    }

    @Test
    void whatComesBackAllDayHasAPaceAndTheRestAnHour() {
        assertEquals("5 min", TaskWords.pace(CronSchedule.parse("*/5 * * * *")));
        assertEquals("1 h", TaskWords.pace(CronSchedule.parse("17 * * * *")));
        assertEquals("2 h", TaskWords.pace(CronSchedule.parse("0 */2 * * *")));
        assertEquals("30 min", TaskWords.pace(CronSchedule.parse("0,30 8-18 * * *")));
        assertNull(TaskWords.pace(CronSchedule.parse("0 */6 * * *")), "four times a day: its next hour says more");
        assertNull(TaskWords.pace(CronSchedule.parse("@reboot")));
        assertNull(TaskWords.pace(null));
    }

    @Test
    void aTimerCountedFromAStartIsSaidToo() {
        assertEquals("every 15 min", timer("OnUnitActiveSec=15min"));
        assertEquals("every 1 d", timer("OnUnitInactiveSec=1d"));
        assertEquals("5 min after a start", timer("OnBootSec=5min"));
        assertEquals("*-*-* 01:00:00; *-*-* 13:30:00", timer("*-*-* 01:00:00; *-*-* 13:30:00"), "what nobody says in words stays as written");
        Words.use(Words.Language.FRENCH);
        assertEquals("tous les 15 min".replace("tous", "toutes"), timer("OnUnitActiveSec=15min"));
        assertEquals("tous les 1 j", timer("OnUnitActiveSec=1d"));
    }

    private static String timer(String schedule) {
        TimerTask timer = new TimerTask("x.timer", "x", "x.service", schedule, null, null, true, "enabled", "success", 0, false, null,
                "/opt/x.sh", Map.of("LoadState", "loaded"));
        return TaskWords.when(Task.of(new TasksReport(NOW, PARIS, "nell", TasksReport.Host.UNKNOWN, List.of(), List.of(), List.of(timer),
                List.of(), Findings.NONE, List.of())).get(0));
    }

    // A moment, a length

    @Test
    void aMomentIsSaidFromToday() {
        assertEquals("02:30", TaskWords.moment(at("2026-12-24T02:30:00"), NOW, PARIS));
        assertEquals("yesterday 02:30", TaskWords.moment(at("2026-12-23T02:30:00"), NOW, PARIS));
        assertEquals("tomorrow 02:30", TaskWords.moment(at("2026-12-25T02:30:00"), NOW, PARIS));
        assertEquals("Sat 26 Dec 02:30", TaskWords.moment(at("2026-12-26T02:30:00"), NOW, PARIS));
        assertEquals("1 Jan 2028", TaskWords.day(at("2028-01-01T02:30:00"), NOW, PARIS));
        assertEquals("27 Dec", TaskWords.date(at("2026-12-27T02:30:00"), PARIS));
    }

    @Test
    void aLengthIsAsLongAsItNeedsToBe() {
        assertEquals("40 s", TaskWords.left(Duration.ofSeconds(40)));
        assertEquals("0 s", TaskWords.left(Duration.ofSeconds(-3)));
        assertEquals("12 min", TaskWords.left(Duration.ofSeconds(779)));
        assertEquals("9 h 05", TaskWords.left(Duration.ofMinutes(545)));
        assertEquals("2 d 4 h", TaskWords.left(Duration.ofHours(52)));
        assertEquals("30 d", TaskWords.left(Duration.ofDays(30)));
        assertEquals("under a second", TaskWords.took(Duration.ofMillis(4)));
        assertEquals("40 ms", TaskWords.took(Duration.ofMillis(40)));
        assertEquals("4.2 s", TaskWords.took(Duration.ofMillis(4_200)));
        assertEquals("2 min 13", TaskWords.took(Duration.ofSeconds(133)));
        assertEquals("1 h 04", TaskWords.took(Duration.ofMinutes(64)));
        assertEquals("700 MB", TaskWords.bytes(734_003_200L));
        assertEquals("1.2 GB", TaskWords.bytes(1_288_490_188L));
        assertEquals("912 B", TaskWords.bytes(912));
        Words.use(Words.Language.FRENCH);
        assertEquals("4,2 s", TaskWords.took(Duration.ofMillis(4_200)));
        assertEquals("1,2 Go", TaskWords.bytes(1_288_490_188L));
    }

    // How it went

    @Test
    void theWayARunEndedIsSaidInWords() {
        assertEquals("ended well", TaskWords.result(new Run(NOW, NOW, Run.Result.OK, 0, "", "", "")));
        assertEquals("command not found", TaskWords.ended("exit-code", 127));
        assertEquals("exit code 3", TaskWords.ended("", 3));
        assertEquals("killed, no memory left", TaskWords.ended("oom-kill", 9));
        assertEquals("took too long, stopped", TaskWords.ended("timeout", 15));
        assertEquals("started, its end is not known", TaskWords.result(Run.started(NOW, null)));
        assertEquals("server off", TaskWords.result(Run.due(NOW, true)));
    }

    @Test
    void everyTroubleHasItsWordsInBothLanguages() {
        Task task = Task.of(new TasksReport(NOW, PARIS, "nell", TasksReport.Host.UNKNOWN, List.of(), Crontab.jobs(
                new com.kubo.model.tasks.CronSource(com.kubo.model.tasks.CronSource.Kind.USER, "nell", "0 1 * * * /opt/x.sh\n")),
                List.of(), List.of(), Findings.NONE, List.of())).get(0);
        for (Words.Language language : Words.Language.values()) {
            Words.use(language);
            for (Trouble.Kind kind : Trouble.Kind.values()) {
                String said = TaskWords.trouble(new Trouble(kind, "/opt/x.sh", "", 3), task, NOW, PARIS);
                assertEquals(said.strip(), said, kind.name());
                assertEquals(-1, said.indexOf('{'), kind + ": " + said);
                assertEquals(false, said.isEmpty(), kind.name());
            }
            for (Doing.Verb verb : Doing.Verb.values()) {
                for (Doing.Thing thing : Doing.Thing.values()) {
                    Doing.Step step = new Doing.Step("tool", verb, thing, "x", "", -1, 0);
                    assertEquals(false, TaskWords.verb(step).isBlank() || TaskWords.thing(step).isBlank(), verb + " " + thing);
                }
            }
        }
        Words.use(Words.Language.FRENCH);
        assertEquals("cron ne voit pas node", TaskWords.trouble(new Trouble(Trouble.Kind.NOT_FOUND, "node", "/usr/local/bin", -1), task,
                NOW, PARIS));
        assertEquals("node n'est pas installé", TaskWords.trouble(new Trouble(Trouble.Kind.NOT_FOUND, "node", "", -1), task, NOW, PARIS));
    }

    @Test
    void whatTheServerKnowsOfAFileIsSaidBesideIt() {
        Doing.Step writes = new Doing.Step("gzip", Doing.Verb.WRITES, Doing.Thing.FILE, "/srv/shop-*.gz", "", -1, 0);
        assertEquals("700 MB · yesterday 02:32 · 14 in all", TaskWords.fact(writes, new Doing.Fact(Doing.Fact.Kind.FILE, "/srv/shop-1.gz",
                734_003_200L, at("2026-12-23T02:32:00"), 14), NOW, PARIS));
        assertEquals("not written yet", TaskWords.fact(writes, new Doing.Fact(Doing.Fact.Kind.MISSING, "", 0, null, 0), NOW, PARIS));
        Doing.Step reads = new Doing.Step("restic", Doing.Verb.READS, Doing.Thing.FILE, "/srv", "", -1, 0);
        assertEquals("not there", TaskWords.fact(reads, new Doing.Fact(Doing.Fact.Kind.MISSING, "", 0, null, 0), NOW, PARIS));
        assertEquals("", TaskWords.fact(reads, new Doing.Fact(Doing.Fact.Kind.FOLDER, "/srv", 0, NOW, 1), NOW, PARIS));
        Doing.Step deletes = new Doing.Step("find", Doing.Verb.DELETES, Doing.Thing.FILE, "/srv", "shop-*.gz", 14, 0);
        assertEquals("after 14 days · 12 kept", TaskWords.fact(deletes, new Doing.Fact(Doing.Fact.Kind.FILE, "/srv/shop-1.gz", 1, NOW, 12),
                NOW, PARIS));
        Doing.Step base = new Doing.Step("pg_dump", Doing.Verb.READS, Doing.Thing.DATABASE, "shop", "shop-db", -1, 0);
        assertEquals("in shop-db", TaskWords.fact(base, null, NOW, PARIS));
        Doing.Step artisan = new Doing.Step("php", Doing.Verb.RUNS, Doing.Thing.SCRIPT, "/srv/artisan", "stock:sync", -1, 0);
        assertEquals("", TaskWords.fact(artisan, null, NOW, PARIS));
        assertEquals("/srv/artisan stock:sync", TaskWords.thing(artisan));
    }

    @Test
    void whatIsSavedIsNotOnlyRead() {
        assertEquals("saves", TaskWords.verb(new Doing.Step("restic", Doing.Verb.READS, Doing.Thing.FILE, "/srv", "", -1, 0)));
        assertEquals("copies", TaskWords.verb(new Doing.Step("rsync", Doing.Verb.READS, Doing.Thing.FILE, "/srv", "", -1, 0)));
        assertEquals("reads", TaskWords.verb(new Doing.Step("source", Doing.Verb.READS, Doing.Thing.FILE, "/etc/x.env", "", -1, 0)));
        assertEquals("saves the database", TaskWords.verb(new Doing.Step("pg_dump", Doing.Verb.READS, Doing.Thing.DATABASE, "x", "", -1, 0)));
    }
}
