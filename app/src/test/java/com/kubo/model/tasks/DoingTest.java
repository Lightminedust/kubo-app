package com.kubo.model.tasks;

import com.kubo.model.tasks.Doing.Fact;
import com.kubo.model.tasks.Doing.Reading;
import com.kubo.model.tasks.Doing.Step;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DoingTest {

    private static final String HOME = "/home/nell";

    /** Each step in a few words: what is done, to what, and what goes with it. */
    private static List<String> steps(String command) {
        return said(Doing.of(command, HOME, HOME));
    }

    private static List<String> said(Doing doing) {
        return doing.steps().stream().map(step -> (step.verb() + " " + step.thing() + " " + step.name()).strip()
                + (step.more().isEmpty() ? "" : " + " + step.more()) + (step.days() < 0 ? "" : " > " + step.days() + "d")).toList();
    }

    private static Doing read(String command, String script, String text) {
        Findings found = new Findings(true, false, null, null, List.of(), 60, Map.of(), List.of(), List.of(), Map.of(),
                Map.of(script, text), Map.of());
        return Doing.of(command, HOME, HOME).with(found, HOME, command);
    }

    // The line itself

    /** What node or python reads is not a list of commands. */
    @Test
    void aScriptOfAnotherLanguageIsNotReadAsAShellWould() {
        for (String line : List.of("node /srv/shop/digest.js", "/usr/local/bin/node /srv/shop/digest.js", "cd /srv/shop && node digest.js",
                "/srv/shop/report.py", "php -q /srv/shop/worker", "PATH=/opt/bin:$PATH node --max-old-space-size=512 /srv/shop/digest")) {
            Doing doing = Doing.of(line, "", "/home/nell");
            assertEquals(Reading.OTHER, doing.reading(), line);
        }
        for (String line : List.of("/opt/shop/backup.sh", "bash /opt/shop/backup", "cd /opt/shop && ./node.sh", "sh /opt/node/run")) {
            assertEquals(Reading.WAITING, Doing.of(line, "", "/home/nell").reading(), line);
        }
    }

    @Test
    void aBackupSaysTheDatabaseItSavesAndTheFileItWrites() {
        assertEquals(List.of("READS DATABASE shop + shop-db", "WRITES FILE /var/backups/db-$(date +%F).sql.gz"),
                steps("docker exec shop-db pg_dump -U shop shop | gzip > /var/backups/db-$(date +%F).sql.gz"));
        assertEquals(List.of("READS DATABASE shop + db", "WRITES FILE /var/backups/db.sql"), steps(
                "docker compose -f /srv/shop/docker-compose.yml exec -T db sh -c 'pg_dump -U shop shop' > /var/backups/db.sql 2>/dev/null"));
        assertEquals(List.of("READS DATABASE shop", "WRITES FILE /root/shop.sql.gz"),
                steps("mysqldump -u root shop | gzip > /root/shop.sql.gz"));
        Step written = Doing.of("pg_dump shop > /srv/backup/shop-$(date +%F).sql", "/", "").steps().get(1);
        assertEquals("/srv/backup/shop-*.sql", written.pattern(), "the day is only known when it runs");
    }

    @Test
    void whatIsSentAwaySaysWhatIsTakenAndWhereItGoes() {
        assertEquals(List.of("READS FILE /srv"), steps("/usr/local/bin/restic backup /srv"), "the line does not say where to");
        assertEquals(List.of("READS FILE /srv/data", "SENDS SITE s3:s3.example.com/shop"),
                steps("restic -r s3:s3.example.com/shop backup /srv/data --exclude /srv/data/cache"));
        assertEquals(List.of("READS FILE /srv/shop", "READS FILE /etc", "WRITES FILE /mnt/backup/repo"),
                steps("borg create /mnt/backup/repo::shop-{now} /srv/shop /etc"));
        assertEquals(List.of("READS FILE /home/nell/docs", "SENDS SITE ssh://nas.example.com/./repo"),
                steps("borg create ssh://nas.example.com/./repo::a ~/docs"));
        assertEquals(List.of("READS FILE /srv/photos", "SENDS SITE b2:photos"),
                steps("rclone sync /srv/photos b2:photos --transfers 4 --bwlimit 2M"));
        assertEquals(List.of("READS FILE /srv/data", "SENDS SERVER backup.example.com"),
                steps("rsync -e 'ssh -p 2222' -az /srv/data backup.example.com:/srv"));
        assertEquals(List.of("READS FILE /srv/data", "WRITES FILE /mnt/usb"), steps("rsync -a /srv/data /mnt/usb/"));
    }

    @Test
    void whatComesBackIsNotSaidToBeSent() {
        assertEquals(List.of("FETCHES SITE b2:photos", "WRITES FILE /srv/photos"), steps("rclone copy b2:photos /srv/photos"));
        assertEquals(List.of("FETCHES SITE s3://shop-assets", "WRITES FILE /srv/www/assets"),
                steps("aws s3 sync s3://shop-assets /srv/www/assets"));
        assertEquals(List.of("FETCHES SERVER backup.example.com", "WRITES FILE /srv/data/"),
                steps("rsync -az backup.example.com:/srv/data/ /srv/data/"));
    }

    @Test
    void aFolderCalledBackupIsNotAnOrderToSave() {
        assertEquals(List.of("RUNS NOTHING borg prune"), steps("borg prune --keep-daily 7 /mnt/backup/repo"));
        assertEquals(List.of("RUNS NOTHING restic forget"), steps("restic forget --keep-daily 7 --prune"));
    }

    @Test
    void theOldFilesItDeletesSayTheirNamesAndTheirAge() {
        assertEquals(List.of("DELETES FILE /srv/backup + shop-*.gz > 14d"),
                steps("find /srv/backup -name \"shop-*.gz\" -mtime +14 -delete"));
        assertEquals(List.of("DELETES FILE /tmp > 7d"), steps("find /tmp -type f -mtime +7 -delete"));
    }

    @Test
    void whatKeepsTheServerInOrderIsNamed() {
        assertEquals(List.of("CLEANS DATABASE postgres"), steps("vacuumdb --all --analyze"));
        assertEquals(List.of("CLEANS DATABASE shop"), steps("reindexdb --dbname=shop"));
        assertEquals(List.of("CLEANS UNUSED"), steps("docker system prune -af"));
        assertEquals(List.of("RENEWS CERTIFICATES"), steps("certbot renew --quiet --post-hook \"systemctl reload nginx\""));
        assertEquals(List.of("UPDATES PACKAGES"), steps("apt-get -y upgrade"));
        assertEquals(List.of("UPDATES FILE /srv/site"), steps("cd /srv/site && git pull --ff-only"));
        assertEquals(List.of("UPDATES FILE /srv/site"), steps("git -C /srv/site pull"));
        assertEquals(List.of("REBOOTS MACHINE"), steps("/sbin/shutdown -r now"));
        assertEquals(List.of("RESTARTS SERVICE shop-api"), steps("pm2 restart shop-api"));
    }

    @Test
    void aProgramThatDoesWhatItIsAskedSaysWhatThatIs() {
        assertEquals(List.of("RUNS SCRIPT /srv/shop/artisan + stock:sync"), steps("cd /srv/shop && php artisan stock:sync"));
        assertEquals(List.of("RUNS SCRIPT /srv/site/manage.py + clearsessions"),
                steps("/usr/bin/python3 /srv/site/manage.py clearsessions"));
        assertEquals(List.of("RUNS NOTHING npm run digest"), steps("npm --prefix /srv/app run digest"));
        assertEquals(List.of("RUNS NOTHING npm run digest"), steps("cd /srv/app && npm run --silent digest"));
        assertEquals(List.of("RUNS CONTAINER artisan queue:prune + shop-app"), steps("docker exec shop-app php artisan queue:prune"));
        assertNull(Doing.of("docker exec shop-app php /srv/x.php", "/", "").steps().get(0).pattern(),
                "a file of the container is not one of the server");
    }

    @Test
    void whatIsPutBeforeACommandChangesNothingOfIt() {
        String script = "RUNS SCRIPT /opt/jobs/sync.sh";
        for (String command : List.of("/opt/jobs/sync.sh", "flock -n /tmp/sync.lock /opt/jobs/sync.sh",
                "/usr/bin/flock -w 10 /tmp/sync.lock -c '/opt/jobs/sync.sh'", "nice -n 10 ionice -c3 /opt/jobs/sync.sh",
                "timeout 300 /opt/jobs/sync.sh", "timeout -k 5 1h /opt/jobs/sync.sh", "bash /opt/jobs/sync.sh",
                "sh -c '/opt/jobs/sync.sh'", "chronic /opt/jobs/sync.sh", "sudo -u www-data /opt/jobs/sync.sh",
                Single.wrap("cron-sync", "/opt/jobs/sync.sh"))) {
            assertEquals(List.of(script), steps(command), command);
            assertEquals("/opt/jobs/sync.sh", Doing.of(command, HOME, HOME).script(), command);
        }
    }

    @Test
    void whatItWritesGoesToItsLog() {
        Doing doing = Doing.of("cd /srv/shop && node jobs/sync.js >> /var/log/sync.log 2>&1", HOME, HOME);
        assertEquals(List.of("RUNS SCRIPT /srv/shop/jobs/sync.js", "LOGS FILE /var/log/sync.log"), said(doing));
        assertEquals("/srv/shop/jobs/sync.js", doing.script());
        assertEquals("/srv/shop", doing.folder());
        assertEquals("/var/log/sync.log", doing.log());
        assertEquals(Reading.OTHER, doing.reading(), "no shell reads it");
        assertEquals("", Doing.of("/opt/x.sh > /dev/null 2>&1", HOME, HOME).log());
        assertEquals("/home/nell/backup.log", Doing.of("$HOME/scripts/backup.sh >> $HOME/backup.log 2>&1", HOME, HOME).log());
    }

    // Its script

    private static final String BACKUP = """
            #!/usr/bin/env bash
            set -euo pipefail
            DEST=/srv/backup
            DAY=$(date +%F)
            source /etc/shop/backup.env
            mkdir -p "$DEST"
            TMP=$(mktemp)
            docker exec shop-db pg_dump -U shop shop | gzip > "$DEST/shop-$DAY.sql.gz"
            tar -czf $DEST/files-$DAY.tar.gz -C /srv/shop uploads
            rsync -az "$DEST/" backup@nas.example.com:/volume1/shop/
            find "$DEST" -name 'shop-*.sql.gz' -mtime +14 -delete
            rm -f "$TMP"
            systemctl restart shop-worker
            curl -fsS https://hooks.example.com/backup > /dev/null
            """;

    @Test
    void aScriptSaysWhatItDoesInItsOrder() {
        Doing doing = read("/opt/shop/backup.sh", "/opt/shop/backup.sh", BACKUP);
        assertEquals(Reading.READ, doing.reading());
        assertEquals(List.of("READS FILE /etc/shop/backup.env", "READS DATABASE shop + shop-db",
                "WRITES FILE /srv/backup/shop-$DAY.sql.gz", "WRITES FILE /srv/backup/files-$DAY.tar.gz",
                "SENDS SERVER nas.example.com", "DELETES FILE /srv/backup + shop-*.sql.gz > 14d",
                "RESTARTS SERVICE shop-worker", "CALLS SITE hooks.example.com"), said(doing),
                "the folder it has just written to is not said again when it is sent");
        assertEquals(8, doing.steps().get(1).line());
        assertTrue(doing.patterns().contains("/srv/backup/shop-*.sql.gz"));
    }

    @Test
    void whatIsWrittenAsideAndPutInPlaceIsWrittenOnce() {
        assertEquals(List.of("READS DATABASE shop", "WRITES FILE /srv/backup/shop.sql"), said(read("/opt/x.sh", "/opt/x.sh",
                "pg_dump shop > /srv/backup/shop.sql.part\nmv /srv/backup/shop.sql.part /srv/backup/shop.sql\n")));
        assertEquals(List.of("READS DATABASE shop", "WRITES FILE /srv/backup/shop.sql.gz"), said(read("/opt/x.sh", "/opt/x.sh",
                "cd /srv/backup\npg_dump shop > shop.sql\ngzip shop.sql\n")));
    }

    @Test
    void aScriptInAnotherLanguageIsOneStep() {
        Doing doing = read("/opt/jobs/main.py", "/opt/jobs/main.py", "#!/usr/bin/env python3\nimport os\nos.remove('/tmp/x')\n");
        assertEquals(Reading.OTHER, doing.reading());
        assertEquals(List.of("RUNS SCRIPT /opt/jobs/main.py"), said(doing));
        Findings nothing = new Findings(true, false, null, null, List.of(), 60, Map.of(), List.of(), List.of(), Map.of(), Map.of(),
                Map.of());
        assertEquals(Reading.CLOSED, Doing.of("/opt/jobs/x.sh", HOME, HOME).with(nothing, HOME, "/opt/jobs/x.sh").reading());
        assertEquals(Reading.NONE, Doing.of("curl https://example.com", HOME, HOME).with(nothing, HOME, "").reading());
    }

    @Test
    void aBackupWithNothingInItIsFound() {
        Doing doing = Doing.of("pg_dump shop | gzip > /srv/backup/shop.sql.gz", "/", "");
        assertNull(doing.empty(), "nobody has looked yet");
        assertEquals(20, facts(doing, "/srv/backup/shop.sql.gz", 20).empty().size(), "what gzip makes of nothing");
        assertNull(facts(doing, "/srv/backup/shop.sql.gz", 4_000).empty());
        Doing log = Doing.of("/usr/bin/tool > /srv/state.json", "/", "");
        assertNull(facts(log, "/srv/state.json", 0).empty(), "only what is saved is expected to have something in it");
    }

    private static Doing facts(Doing doing, String path, long size) {
        Fact fact = new Fact(Fact.Kind.FILE, path, size, Instant.EPOCH, 1);
        return new Doing(doing.steps(), doing.script(), doing.folder(), doing.log(), doing.reading(), Map.of(path, fact));
    }

    // Its name

    @Test
    void aCommandNobodyNamedIsCalledByWhatItRuns() {
        assertEquals("backup.sh --all", Doing.nameOf("/opt/jobs/backup.sh --all"));
        assertEquals("cron.daily", Doing.nameOf("test -x /usr/sbin/anacron || { cd / && run-parts --report /etc/cron.daily; }"));
        assertEquals("artisan schedule:run", Doing.nameOf("cd /srv/site && php artisan schedule:run >> /dev/null 2>&1"));
        assertEquals("pg_dump shop (shop-db)", Doing.nameOf("docker exec shop-db pg_dump -U shop shop > /srv/x.sql"));
        assertEquals("curl shop.example.com", Doing.nameOf("curl -fsS https://shop.example.com/cron/run > /dev/null"));
        assertEquals("docker system prune", Doing.nameOf("docker system prune -af"));
        assertEquals("vacuumdb", Doing.nameOf("vacuumdb --all --analyze"));
        assertEquals("find /tmp", Doing.nameOf("find /tmp -type f -mtime +7 -delete"));
        assertEquals("git pull", Doing.nameOf("git -C /srv/site pull"));
        assertEquals("sync.sh", Doing.nameOf("flock -n /tmp/sync.lock -c 'cd /srv/app && ./sync.sh'"));
        assertEquals("debian-sa1", Doing.nameOf("command -v debian-sa1 > /dev/null && debian-sa1 1 1"));
    }

    @Test
    void aPlaceOnADiskOfWindowsIsReadToo() {
        assertEquals("backup.ps1", Doing.nameOf("C:\\Jobs\\backup.ps1"));
        assertEquals("backup.ps1", Doing.nameOf("D:/Jobs/backup.ps1"));
        assertEquals("/D:/Jobs/backup.ps1", Doing.of("D:\\Jobs\\backup.ps1", "/", "").script());
        assertEquals("sed", Doing.nameOf("sed -i 's:\\n: :' notes").split(" ")[0], "a colon and what follows it are no disk");
        assertEquals("sed -i 's:\\n: :' notes", Doing.bare("sed -i 's:\\n: :' notes"));
    }

    @Test
    void aScriptWhoseNameSaysNothingIsCalledByItsFolderToo() {
        assertEquals("backup/run.sh", Doing.nameOf("/opt/backup/run.sh"));
        assertEquals("shop/scripts/run.sh", Doing.nameOf("/bin/bash /home/deploy/shop/scripts/run.sh"));
        assertEquals("shop/…/index.js", Doing.nameOf("cd /srv/shop && node dist/jobs/index.js"));
        assertEquals("/opt/run.sh", Doing.nameOf("/opt/run.sh"), "no folder says more: its whole path does");
        assertEquals("/root/start.sh", Doing.nameOf("bash /root/start.sh"));
        assertEquals("backup.sh", Doing.nameOf("/home/deploy/scripts/backup.sh"), "its name says enough");
    }
}
