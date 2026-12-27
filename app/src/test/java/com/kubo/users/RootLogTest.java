package com.kubo.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.users.RootAct;
import com.kubo.model.users.RootAct.Outcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

class RootLogTest {

    private static final Instant NOW = Instant.parse("2026-12-25T10:24:30Z");

    private static List<RootAct> read(String... lines) {
        return RootLog.parse(String.join("\n", lines), NOW, ZoneOffset.ofHours(1));
    }

    @Test
    @DisplayName("what each account asked of sudo and su, with what was refused and why")
    void whoAskedWhat() {
        List<RootAct> acts = read(
                "1798194201.120000 shop-1 sudo[310]:     alex : TTY=pts/1 ; PWD=/home/alex ; USER=root ; COMMAND=/usr/bin/systemctl reload ssh",
                "1798194202.120000 shop-1 sudo[311]:     alex : 1 incorrect password attempt ; PWD=/home/alex ; USER=root ; COMMAND=/usr/bin/cat /etc/shadow",
                "1798194203.120000 shop-1 sudo[312]:      lea : user NOT in sudoers ; PWD=/home/lea ; USER=root ; COMMAND=/usr/bin/cat /etc/shadow",
                "1798194204.120000 shop-1 sudo[313]:       ci : a password is required ; PWD=/srv ; USER=root ; COMMAND=/usr/bin/apt update",
                "1798194205.120000 shop-1 su[314]: (to root) sam on pts/2",
                "1798194206.120000 shop-1 su[315]: FAILED SU (to root) sam on pts/2",
                "1798194207.120000 shop-1 sudo[316]:     root : PWD=/root ; USER=root ; COMMAND=/usr/bin/id",
                "1798194208.120000 shop-1 sudo[317]:     root : PWD=/root ; USER=shop-db ; COMMAND=/usr/bin/psql",
                "1798194209.120000 shop-1 sshd[318]: Accepted password for alex from 203.0.113.42 port 22 ssh2");

        assertEquals(List.of("root", "sam", "sam", "ci", "lea", "alex", "alex"), acts.stream().map(RootAct::user).toList(),
                "the latest first, without what root does as itself");
        assertEquals("shop-db", acts.get(0).as());
        assertEquals(Outcome.WRONG_PASSWORD, acts.get(1).outcome());
        assertTrue(acts.get(2).opens(), "su opens a whole session");
        assertEquals(Outcome.NO_PASSWORD, acts.get(3).outcome());
        assertEquals(Outcome.NOT_ALLOWED, acts.get(4).outcome());
        assertEquals(Outcome.WRONG_PASSWORD, acts.get(5).outcome());
        assertEquals("/usr/bin/systemctl reload ssh", acts.get(6).command());
        assertEquals("/home/alex", acts.get(6).folder());
        assertFalse(acts.get(6).refused());
    }

    @Test
    void whatKuboChangedIsToldApartAndSecretsAreNotShown() {
        List<RootAct> acts = read("2026-12-25T10:20:00.5+01:00 shop-1 sudo:   deploy : PWD=/home/deploy ; USER=root ; "
                        + "COMMAND=/bin/sh -c export PATH=\"$PATH:/usr/local/sbin:/usr/sbin:/sbin\"; systemctl restart shop-api",
                "Dec 25 10:21:00 shop-1 sudo[9]: nell : PWD=/srv ; USER=root ; COMMAND=/usr/bin/env MYSQL_PWD=not-to-be-read mysqldump shop");

        assertEquals("systemctl restart shop-api", acts.get(1).command());
        assertTrue(acts.get(1).kubo());
        assertEquals(Instant.parse("2026-12-25T09:20:00Z"), acts.get(1).at().truncatedTo(java.time.temporal.ChronoUnit.SECONDS));
        assertFalse(acts.get(0).kubo());
        assertFalse(acts.get(0).command().contains("not-to-be-read"), acts.get(0).command());
        String dump = read("Dec 25 10:21:00 shop-1 sudo[9]: nell : PWD=/srv ; USER=root ; COMMAND=/usr/bin/mysqldump -u root -pnever-shown shop")
                .get(0).command();
        assertTrue(dump.startsWith("/usr/bin/mysqldump -u root -p") && dump.endsWith(" shop") && !dump.contains("never-shown"), dump);
        String port = read("Dec 25 10:21:00 shop-1 sudo[9]: nell : PWD=/srv ; USER=root ; COMMAND=/usr/bin/mysql -h db -P 3307 -p shop")
                .get(0).command();
        assertTrue(port.endsWith("-P 3307 -p shop"), "asked for, not written: " + port);
        assertTrue(new RootAct(NOW, "sam", "root", "/usr/bin/su -", "", Outcome.RAN, false).opens());
        assertFalse(new RootAct(NOW, "sam", "root", "/bin/sh -c id", "", Outcome.RAN, false).opens());
    }
}
