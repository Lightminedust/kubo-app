package com.kubo.shell;

import com.kubo.shell.ScriptReading.Act;
import com.kubo.shell.ScriptReading.Finding;
import com.kubo.shell.ScriptReading.Role;
import com.kubo.shell.ScriptReading.Touch;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptReadingTest {

    private static final String BACKUP = """
            #!/usr/bin/env bash
            set -euo pipefail
            SRC=/var/www/site
            DEST="/srv/backups"
            NOW=$(date +%F)
            mkdir -p "$DEST"
            tar -czf "$DEST/site-$NOW.tar.gz" -C "$SRC" .
            mysqldump --single-transaction shop > "$DEST/shop.sql"
            find "$DEST" -name '*.tar.gz' -mtime +7 -delete
            rsync -a "$DEST/" backup@store.example.com:/backups/
            systemctl restart nginx php8.2-fpm
            docker compose -f /srv/app/compose.yml up -d
            echo "done $NOW" >> /var/log/backup.log
            """;

    private static Optional<Touch> touch(ScriptReading reading, String path) {
        return reading.touches().stream().filter(touch -> touch.path().equals(path)).findFirst();
    }

    @Test
    void aBackupScriptIsReadLineByLine() {
        ScriptReading reading = ScriptReading.read(BACKUP, "backup.sh");
        assertEquals("bash", reading.interpreter());
        assertTrue(reading.strict());
        assertFalse(reading.crlf());
        assertEquals(Act.Kind.WRITES, reading.lines().get(6));
        assertEquals(Act.Kind.PACKS, reading.lines().get(7));
        assertEquals(Act.Kind.DATABASE, reading.lines().get(8));
        assertEquals(Act.Kind.DELETES, reading.lines().get(9));
        assertEquals(Act.Kind.NETWORK, reading.lines().get(10));
        assertEquals(Act.Kind.SERVICE, reading.lines().get(11));
        assertEquals(Act.Kind.CONTAINER, reading.lines().get(12));
        assertEquals(Act.Kind.DELETES, reading.strongest());
    }

    @Test
    void pathsAreShownWithTheValuesTheScriptGaveThem() {
        ScriptReading reading = ScriptReading.read(BACKUP, "backup.sh");
        assertEquals(Role.DELETES, touch(reading, "/srv/backups").orElseThrow().role());
        assertEquals(Role.WRITES, touch(reading, "/srv/backups/site-$NOW.tar.gz").orElseThrow().role());
        assertEquals(Role.WORKS_IN, touch(reading, "/var/www/site").orElseThrow().role());
        assertEquals(Role.WRITES, touch(reading, "/srv/backups/shop.sql").orElseThrow().role());
        assertEquals(Role.LOGS, touch(reading, "/var/log/backup.log").orElseThrow().role());
        assertEquals(Role.READS, touch(reading, "/srv/app/compose.yml").orElseThrow().role());
        assertTrue(reading.absolutePaths().contains("/var/www/site"));
        assertFalse(reading.absolutePaths().contains("/srv/backups/site-$NOW.tar.gz"));
    }

    @Test
    void whatTarPacksIsNamedFromTheFolderItWentInto() {
        ScriptReading reading = ScriptReading.read("#!/bin/bash\n"
                + "tar -czf /srv/backups/pictures.tar.gz -C /var/www/shop/public images\n", "pack.sh");
        assertEquals(Role.READS, touch(reading, "/var/www/shop/public/images").orElseThrow().role());
        assertTrue(touch(reading, "images").isEmpty());
    }

    @Test
    void machinesServicesAndProgramsAreNamed() {
        ScriptReading reading = ScriptReading.read(BACKUP, "backup.sh");
        assertTrue(reading.remotes().stream().anyMatch(remote -> remote.host().equals("store.example.com")
                && remote.how().equals("rsync")));
        assertTrue(reading.units().stream().anyMatch(unit -> unit.name().equals("nginx")
                && unit.verb().equals("restart")));
        assertTrue(reading.units().stream().anyMatch(unit -> unit.name().equals("php8.2-fpm")));
        assertTrue(reading.units().stream().anyMatch(unit -> unit.kind().equals("compose")
                && unit.verb().equals("up")));
        List<String> programs = reading.programNames();
        assertTrue(programs.containsAll(List.of("date", "mkdir", "tar", "mysqldump", "find", "rsync", "systemctl",
                "docker")), programs.toString());
        assertFalse(programs.contains("echo"));
        assertFalse(programs.contains("set"));
    }

    @Test
    void whatMustComeFromOutsideIsTold() {
        String text = """
                #!/bin/sh
                TARGET=${1:-/tmp}
                echo "$TARGET $2 for $USER with $API_TOKEN"
                while getopts "vf:" opt; do :; done
                """;
        ScriptReading reading = ScriptReading.read(text, "x.sh");
        assertEquals(List.of("$1", "$2"), reading.arguments());
        assertEquals(List.of("-v", "-f …"), reading.options());
        List<String> needed = reading.needed().stream().map(ScriptReading.Variable::name).toList();
        assertEquals(List.of("API_TOKEN"), needed);
    }

    @Test
    void theCostlyMistakesAreFound() {
        String text = "cd /srv/app\r\nrm -rf $BUILD/\r\nrm -rf \"$OUT\"/cache\r\nsudo apt-get update\r\n";
        ScriptReading reading = ScriptReading.read(text, "deploy.sh");
        List<Finding.Kind> kinds = reading.findings().stream().map(Finding::kind).toList();
        assertTrue(reading.crlf());
        assertTrue(kinds.contains(Finding.Kind.CRLF));
        assertTrue(kinds.contains(Finding.Kind.NO_SHEBANG));
        assertTrue(kinds.contains(Finding.Kind.CD_UNCHECKED));
        assertTrue(reading.findings().stream().anyMatch(finding -> finding.kind() == Finding.Kind.RM_UNQUOTED
                && finding.line() == 2 && finding.subject().equals("$BUILD")));
        assertTrue(reading.findings().stream().anyMatch(finding -> finding.kind() == Finding.Kind.RM_EMPTY
                && finding.line() == 3 && finding.subject().equals("$OUT")));
        assertTrue(reading.findings().stream().anyMatch(finding -> finding.kind() == Finding.Kind.SUDO
                && finding.line() == 4));
        assertTrue(reading.actsOn(4).stream().anyMatch(act -> act.kind() == Act.Kind.PACKAGES && act.sudo()));
    }

    @Test
    void aCheckedCdAndAGuardedRemovalSayNothing() {
        String text = "#!/bin/bash\ncd /srv/app || exit 1\nOUT=/tmp/build\nrm -rf \"${OUT:?}/cache\"\n";
        ScriptReading reading = ScriptReading.read(text, "ok.sh");
        assertTrue(reading.findings().isEmpty(), reading.findings().toString());
    }

    @Test
    void echoSaysWhatItPrints() {
        ScriptReading reading = ScriptReading.read("#!/bin/sh\necho -n \"Starting the job\"\n", "x.sh");
        Act act = reading.actsOn(2).get(0);
        assertEquals(Act.Kind.PRINTS, act.kind());
        assertEquals(List.of("Starting the job"), act.targets());
    }

    @Test
    void movesCopiesAndRightsHaveTheirRoles() {
        String text = "#!/bin/sh\nmv /tmp/a /srv/a\ncp -r /etc/nginx /root/nginx.bak\nchmod 600 /etc/secret\n"
                + "chown -R www-data:www-data /var/www\nsed -i 's/a/b/' /etc/app.conf\n";
        ScriptReading reading = ScriptReading.read(text, "x.sh");
        assertEquals(Role.MOVES, touch(reading, "/tmp/a").orElseThrow().role());
        assertEquals(Role.WRITES, touch(reading, "/srv/a").orElseThrow().role());
        assertEquals(Role.READS, touch(reading, "/etc/nginx").orElseThrow().role());
        assertEquals(Role.WRITES, touch(reading, "/root/nginx.bak").orElseThrow().role());
        assertEquals(Role.CHANGES, touch(reading, "/etc/secret").orElseThrow().role());
        assertEquals(Role.CHANGES, touch(reading, "/var/www").orElseThrow().role());
        assertEquals(Role.WRITES, touch(reading, "/etc/app.conf").orElseThrow().role());
        assertEquals(Act.Kind.MOVES, reading.lines().get(2));
        assertEquals(Act.Kind.COPIES, reading.lines().get(3));
        assertEquals(Act.Kind.RIGHTS, reading.lines().get(4));
        assertEquals(Act.Kind.WRITES, reading.lines().get(6));
    }

    @Test
    void aFunctionCalledIsNotAProgramToFind() {
        String text = "#!/bin/bash\nlog() { echo \"$*\" >&2; }\nfunction clean {\n  rm -f /tmp/x\n}\nlog hi\nclean\n";
        ScriptReading reading = ScriptReading.read(text, "x.sh");
        assertEquals(List.of("log", "clean"), reading.functions());
        assertFalse(reading.programNames().contains("log"));
        assertFalse(reading.programNames().contains("clean"));
        assertTrue(reading.programNames().contains("rm"));
    }

    @Test
    void otherScriptsAndCommandsInsideSubstitutionsAreSeen() {
        String text = "#!/bin/bash\nsource /etc/profile.d/app.sh\n./deploy.sh prod\nCOUNT=$(grep -c ERR /var/log/app.log)\n"
                + "ssh deploy@10.0.0.5 'uptime'\n";
        ScriptReading reading = ScriptReading.read(text, "x.sh");
        assertEquals(Role.RUNS, touch(reading, "/etc/profile.d/app.sh").orElseThrow().role());
        assertEquals(Role.RUNS, touch(reading, "./deploy.sh").orElseThrow().role());
        assertEquals(Role.READS, touch(reading, "/var/log/app.log").orElseThrow().role());
        assertTrue(reading.programNames().contains("grep"));
        assertTrue(reading.remotes().stream().anyMatch(remote -> remote.host().equals("10.0.0.5")));
    }

    @Test
    void theChoicesOfACaseAreComparedAndNotRun() {
        ScriptReading reading = ScriptReading.read("""
                #!/bin/sh
                case "$1" in
                  start|restart) systemctl start shop ;;
                  https://example.com) curl -fsS "$1" ;;
                  /opt/old/*.sh)
                    /opt/jobs/known.sh
                    ;;
                  (-h|--help) echo help ;;
                  a) case $2 in b) uptime;; c|d) df;; esac ;;
                esac
                case $2 in one|two) free;; esac
                /opt/jobs/after.sh
                """, "x.sh");
        assertEquals(List.of("systemctl", "curl", "known.sh", "echo", "uptime", "df", "free", "after.sh"),
                reading.acts().stream().map(Act::command).toList());
        assertEquals(Set.of("systemctl", "curl", "uptime", "df", "free"), Set.copyOf(reading.programNames()));
        assertEquals(Set.of("/opt/jobs/known.sh", "/opt/jobs/after.sh"), Set.copyOf(reading.touches().stream()
                .filter(touch -> touch.role() == Role.RUNS).map(Touch::path).toList()));
    }

    @Test
    void aHereDocumentIsNotRead() {
        String text = "#!/bin/sh\ncat > /etc/motd <<EOF\nrm -rf /\nEOF\n";
        ScriptReading reading = ScriptReading.read(text, "x.sh");
        assertTrue(touch(reading, "/").isEmpty());
        assertEquals(Role.WRITES, touch(reading, "/etc/motd").orElseThrow().role());
        assertFalse(reading.lines().containsValue(Act.Kind.DELETES));
    }

    @Test
    void emptyAndBrokenTextsGiveAnAnswer() {
        for (String text : List.of("", "\n\n", "echo \"open", "if then fi", "x=$(", "rm", "cd", "tar")) {
            ScriptReading reading = ScriptReading.read(text, "x.sh");
            assertEquals("sh", reading.interpreter());
        }
    }
}
