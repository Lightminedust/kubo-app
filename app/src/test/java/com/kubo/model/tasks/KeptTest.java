package com.kubo.model.tasks;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KeptTest {

    private static final List<String> COMMANDS = List.of(
            "/opt/shop/backup.sh --full",
            "cd /srv/shop && php artisan stock:sync >> /var/log/shop.log 2>&1",
            "echo 'it''s done' # a comment",
            "sh -c 'echo \"$HOME\"; exit 3' &",
            "pg_dump shop > /srv/backup/shop-$(date +\\%F).sql",
            "awk '{ print \"\\'\" }' /etc/passwd");

    @Test
    void aLineWhoseRunsAreKeptGivesItsCommandBackAsItWas() {
        for (String command : COMMANDS) {
            String written = Kept.wrap("cron-backup", command);
            Kept read = Kept.read(written);
            assertEquals("cron-backup", read.name(), written);
            assertEquals(command, read.command(), written);
            assertFalse(written.contains("\n"));
        }
        assertEquals(new Kept("cron-stock", "/opt/stock.sh"), Kept.read("systemd-cat -t cron-stock sh -c 'umask 022; echo start; "
                + "\"$SHELL\" -c \"$1\"; echo \"exit $?\"' cron-stock '/opt/stock.sh'"), "from a Kubo that says more before it");
        assertNull(Kept.read("/opt/shop/backup.sh"));
        assertNull(Kept.read("systemd-cat -t backup /opt/shop/backup.sh"), "one a person wrote is a command like another");
    }

    @Test
    void whatAPercentGivesItToReadStaysOutsideTheQuotes() {
        // Cron ends the command there, whatever the quotes around it say.
        String written = Kept.wrap("cron-mail", "mail -s hello nell@example.com%Good morning%Bye");
        assertTrue(written.endsWith(" 'mail -s hello nell@example.com'%Good morning%Bye"), written);
        assertEquals("mail -s hello nell@example.com%Good morning%Bye", Kept.read(written).command());

        CronJob job = new CronJob(new CronSource(CronSource.Kind.USER, "nell", ""), 0, "nell", "@daily", written, "", false);
        assertEquals("mail -s hello nell@example.com", job.shell());
        assertEquals("Good morning\nBye\n", job.input());
        assertEquals("cron-mail", job.kept());
        CronJob dated = new CronJob(job.source(), 0, "nell", "@daily", "touch /tmp/$(date +\\%F)", "", false);
        assertEquals("touch /tmp/$(date +%F)", dated.shell());
        assertEquals("", dated.input());
        assertEquals("touch /tmp/$(date +%F)", dated.logged(), "the way cron writes it in its log");
    }

    @Test
    void aNameIsMadeOfTheTitleOfTheTask() {
        assertEquals("cron-backup", Kept.nameFor("backup.sh"));
        assertEquals("cron-sauvegarde-de-la-base", Kept.nameFor("Sauvegarde de la base"));
        assertEquals("cron-cafe-creme", Kept.nameFor("  Café, crème !"));
        assertEquals("cron-task", Kept.nameFor("…"));
        assertTrue(Kept.nameFor("x".repeat(80)).length() <= 45);
        assertFalse(Kept.nameFor("a".repeat(39) + " bcd").endsWith("-"));
    }

    @Test
    void oneThatNeverRunsTwiceGivesItsCommandBackToo() {
        for (String command : COMMANDS) {
            String written = Single.wrap("cron-backup", command);
            assertEquals(command, Single.bare(written), written);
            assertEquals(command, Single.read(Kept.read(Kept.wrap("cron-backup", written)).command()).command(),
                    "kept and alone at once");
        }
        assertEquals("flock -n /tmp/x.lock /opt/x.sh", Single.bare("flock -n /tmp/x.lock /opt/x.sh"), "a lock of somebody else");
        assertNull(Single.read("/opt/x.sh"));
        assertTrue(Single.wrap("cron-x", "/opt/x.sh").startsWith("flock -n -E 75 /tmp/cron-x.lock -c "));
    }
}
