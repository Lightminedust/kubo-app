package com.kubo.users;

import com.kubo.model.users.Account;
import com.kubo.model.users.Activity;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Memberships;
import com.kubo.model.users.Reach;
import com.kubo.model.users.Running;
import com.kubo.model.users.Sharing;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.Standing;
import com.kubo.model.users.SudoFile;
import com.kubo.model.users.UsersReport;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UsersReachTest {

    private static final String KEY = "AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl";

    private static final String READ = """
            @@now
            1764600000
            +0100
            @@login
            xana
            @@passwd
            root:x:0:0:root:/root:/bin/bash
            www-data:x:33:33:www-data:/var/www:/usr/sbin/nologin
            postgres:x:113:120:PostgreSQL:/var/lib/postgresql:/bin/bash
            git:x:114:121::/home/git:/usr/bin/git-shell
            xana:x:1000:1000:Xana:/home/xana:/bin/bash
            deploy:x:1001:1001::/home/deploy:/bin/bash
            tunnel:x:1002:1002::/home/tunnel:/usr/sbin/nologin
            nobody:x:65534:65534::/nonexistent:/usr/sbin/nologin
            @@uids
            UID_MIN 1000
            UID_MAX 60000
            @@allgroups
            root:x:0:
            www-data:x:33:deploy
            sudo:x:27:xana
            docker:x:998:xana
            ssl-cert:x:110:postgres
            postgres:x:120:
            xana:x:1000:
            deploy:x:1001:
            tunnel:x:1002:
            devs:x:1010:xana,deploy
            @@group
            sudo:x:27:xana
            docker:x:998:xana
            @@shadow
            root:*:
            www-data:*:
            postgres:*:
            git:!:
            xana:$:
            deploy:!:
            tunnel:!:1
            nobody:*:
            @@keys
            @@@ git
            ssh-ed25519 %1$s gitea
            @@@ xana
            ssh-ed25519 %1$s xana@laptop
            @@@ deploy
            ssh-ed25519 %1$s ci
            @@@ tunnel
            ssh-ed25519 %1$s tunnel
            @@sshd
            port 22
            permitrootlogin prohibit-password
            passwordauthentication no
            pubkeyauthentication yes
            kbdinteractiveauthentication no
            permitemptypasswords no
            allowtcpforwarding yes
            @@sudo
            @@@ xana
            User xana may run the following commands on srv:
                (ALL : ALL) ALL
                (root) NOPASSWD: /usr/bin/systemctl restart nginx
            @@@ deploy
            User deploy may run the following commands on srv:
                (root) NOPASSWD: /usr/bin/systemctl reload nginx, /usr/bin/vim /etc/nginx/nginx.conf
            @@@ postgres
            User postgres is not allowed to run sudo on srv.
            @@@ git
            User git is not allowed to run sudo on srv.
            @@sudoers
            /etc/sudoers:root ALL=(ALL:ALL) ALL
            /etc/sudoers:%%sudo ALL=(ALL:ALL) ALL
            /etc/sudoers.d/90-cloud:xana ALL=(root) NOPASSWD: /usr/bin/systemctl restart nginx
            /etc/sudoers.d/kubo-deploy:deploy ALL=(root) NOPASSWD: /usr/bin/systemctl reload nginx, /usr/bin/vim /etc/nginx/nginx.conf
            @@procs
            501 1000 5120 27,998,1000,1010
            502 1000 1024 27,1000,1010
            601 33 20480 -
            602 33 10240 -
            701 1001 2048 33,1001
            @@hidepid
            @@tools
            systemctl /usr/bin/systemctl
            nologin /usr/sbin/nologin
            @@end
            """.formatted(KEY);

    private static UsersReport report() {
        LocalDate today = LocalDate.of(2025, 12, 1);
        return new UsersReport(Instant.ofEpochSecond(1764600000), ZoneOffset.ofHours(1), "xana", null,
                UserCommands.accounts(READ), SshdSettings.of(UserCommands.sshd(READ), true, ""), List.of(), List.of(),
                false, "sudo", List.of(), true, "", UserCommands.allGroups(READ), List.of("/bin/bash"),
                UserCommands.standings(READ, today), UserCommands.services(READ), UserCommands.activity(READ),
                UserCommands.activityRead(READ), UserCommands.tools(READ));
    }

    @Test
    void peopleAndServicesAreToldApartByTheRangeLoginDefsGivesPeople() {
        UsersReport report = report();
        assertEquals(List.of("root", "xana", "deploy", "tunnel"),
                report.accounts().stream().map(Account::name).toList());
        assertEquals(List.of("www-data", "postgres", "git", "nobody"),
                report.services().stream().map(Account::name).toList());
        assertEquals(120, report.account("postgres").gid(), "the primary group comes from passwd");
        assertNotNull(report.account("www-data"), "a service is found by its name too");
        assertTrue(report.service(report.account("git")));
        assertEquals(List.of("git"), report.openServices().stream().map(Account::name).toList(),
                "postgres has a shell and nothing to open it with; git has a key");
        assertEquals("/usr/bin/systemctl", report.tools().systemctl());
        assertEquals("/usr/sbin/nologin", report.tools().nologin());
    }

    @Test
    void whatRunsAsEachAccountAndTheGroupsItsProcessesStillHold() {
        UsersReport report = report();
        Activity xana = report.activity("xana");
        assertEquals(2, xana.processes());
        assertEquals(6144, xana.memoryKb());
        assertTrue(xana.liveGids().contains(998));
        assertEquals(2, report.activity("www-data").processes());
        assertFalse(report.activity("tunnel").running());

        // deploy is in www-data and its process holds it; it is in devs since its sign in, which does not.
        Account deploy = report.account("deploy");
        assertTrue(report.waitsForSignIn(deploy, report.group("devs")));
        assertFalse(report.waitsForSignIn(deploy, report.group("www-data")));
        // xana's processes hold sudo and docker; xana is in both, so nothing lingers.
        Account xanaAccount = report.account("xana");
        assertFalse(report.keepsAfterLeaving(xanaAccount, report.group("docker")));
        UsersReport left = withGroups(report, List.of(new Group("docker", 998, List.of())));
        assertTrue(left.keepsAfterLeaving(left.account("xana"), left.group("docker")),
                "taken out of docker, its open session still holds it");
        assertFalse(UserCommands.activityRead("@@procs\n@@hidepid\nhidden\n@@end\n"),
                "/proc hides the others' processes: their activity is unknown, not none");
    }

    @Test
    void groupsAreSortedByWhatTheyAreFor() {
        UsersReport report = report();
        assertEquals(Group.Kind.ROOT, report.kindOf(report.group("docker")));
        assertEquals(Group.Kind.ROOT, report.kindOf(report.group("sudo")));
        assertEquals(Group.Kind.ACCESS, report.kindOf(report.group("ssl-cert")));
        assertEquals(Group.Kind.ACCESS, report.kindOf(report.group("www-data")));
        assertEquals(Group.Kind.PROJECT, report.kindOf(report.group("devs")));
        assertEquals(Group.Kind.PRIVATE, report.kindOf(report.group("xana")));
        assertEquals(Group.Kind.PRIVATE, report.kindOf(report.group("postgres")));
        assertEquals(List.of("postgres"), report.primaryMembers(report.group("postgres")).stream()
                .map(Account::name).toList());
    }

    @Test
    void sudoIsTracedToTheFileThatGivesItAndKubosOwnRuleIsReadBack() {
        Map<String, Standing> standings = report().standings();
        Standing xana = standings.get("xana");
        assertEquals(Standing.Sudo.FREE_SOME, xana.sudo());
        assertTrue(xana.asksAll(), "all after its password, and one command without");
        assertEquals(List.of("/etc/sudoers.d/90-cloud"), xana.freeIn());
        assertFalse(xana.own().any());
        Standing deploy = standings.get("deploy");
        assertFalse(deploy.asksAll());
        assertEquals(List.of("/usr/bin/systemctl reload nginx", "/usr/bin/vim /etc/nginx/nginx.conf"),
                deploy.own().commands());
        assertTrue(deploy.own().noPassword());
        assertEquals(Standing.Expiry.SUSPENDED, standings.get("tunnel").expiry(), "day 1 is Kubo's suspension");
    }

    @Test
    void theShortestWalkToRootIsTheVerdict() {
        UsersReport report = report();
        // xana: a key gets in, and docker is root.
        Reach xana = Reach.of(report, report.account("xana"));
        assertEquals(Reach.Verdict.KEY_IS_ROOT, xana.verdict());
        assertEquals(Reach.Stop.DOOR, xana.ways().get(xana.ways().size() - 1).stop(),
                "ssh refuses passwords: the password stops at the door");
        assertTrue(xana.ups().stream().anyMatch(up -> up.kind() == Reach.UpKind.SUDO
                && up.pass() == Reach.Pass.PASSWORD));
        // deploy: vim through sudo without a password is a root shell, whatever it was given for.
        Reach deploy = Reach.of(report, report.account("deploy"));
        assertEquals(Reach.Verdict.KEY_IS_ROOT, deploy.verdict());
        assertTrue(deploy.ups().stream().anyMatch(up -> up.kind() == Reach.UpKind.COMMAND && up.shell()));
        assertTrue(deploy.ups().stream().anyMatch(up -> up.group() != null && up.group().name().equals("devs")
                && up.waits()), "devs is deploy's from its next sign in");
        // tunnel: suspended, nothing gets in.
        Reach tunnel = Reach.of(report, report.account("tunnel"));
        assertEquals(Reach.Gate.SUSPENDED, tunnel.gate());
        assertEquals(Reach.Verdict.NO_ENTRY, tunnel.verdict());
        assertEquals(Reach.Stop.ACCOUNT, tunnel.ways().get(0).stop());
        // root: a key, and root itself.
        assertEquals(Reach.Verdict.NO_ENTRY, Reach.of(report, report.account("root")).verdict(),
                "root has no key here");
        // git: git-shell is a shell, a key gets in, no sudo.
        Reach git = Reach.of(report, report.account("git"));
        assertEquals(Reach.Verdict.NO_ROOT, git.verdict());
    }

    @Test
    void aNologinAccountWithAKeyStillOpensTunnels() {
        UsersReport report = report();
        Account tunnel = report.account("tunnel");
        Map<String, Standing> standings = new java.util.HashMap<>(report.standings());
        standings.put("tunnel", standings.get("tunnel").withExpiry(Standing.Expiry.NEVER, null));
        UsersReport open = new UsersReport(report.now(), report.offset(), report.login(), null, report.accounts(),
                report.sshd(), List.of(), List.of(), false, "sudo", List.of(), true, "", report.groups(),
                report.shells(), standings, report.services(), report.activity(), true, report.tools());
        Reach reach = Reach.of(open, tunnel);
        assertEquals(Reach.Gate.TUNNELS, reach.gate());
        assertEquals(Reach.Verdict.TUNNELS_ONLY, reach.verdict());
    }

    @Test
    void sudoRulesKuboWritesAreFullPathsAndPlainWords() {
        assertNull(SudoFile.problem("/usr/bin/systemctl restart nginx"));
        assertEquals("a full path, from /", SudoFile.problem("systemctl restart nginx"));
        assertEquals("letters, digits and . _ / @ + - only", SudoFile.problem("/bin/echo a,b"));
        assertEquals("letters, digits and . _ / @ + - only", SudoFile.problem("/usr/bin/systemctl restart *"));
        assertEquals("a plain path", SudoFile.problem("/usr/bin/../bin/sh"));
        assertEquals("/usr/bin/systemctl reload php8.2-fpm",
                SudoFile.serviceCommand("/usr/bin/systemctl", "reload", "php8.2-fpm"));
        assertNull(SudoFile.serviceCommand("/usr/bin/systemctl", "status", "nginx"), "status opens a pager");
        assertNull(SudoFile.serviceCommand("/usr/bin/systemctl", "restart", "nginx; reboot"));
        assertTrue(SudoFile.escapes("/usr/bin/vim /etc/hosts"));
        assertTrue(SudoFile.escapes("/usr/bin/journalctl -u nginx"));
        assertTrue(SudoFile.escapes("/usr/bin/systemctl status nginx"));
        assertTrue(SudoFile.escapes("/usr/bin/python3.12 /srv/app/job.py"));
        assertFalse(SudoFile.escapes("/usr/bin/systemctl restart nginx"));
        assertEquals("/etc/sudoers.d/kubo-jean_dupont", SudoFile.pathFor("jean.dupont"), "sudo skips dotted names");
        SudoFile rule = SudoFile.NONE.with("/usr/bin/systemctl restart nginx").with("/usr/bin/systemctl reload nginx");
        assertEquals("# Written by Kubo from its users screen: 2 commands for deploy.\n"
                + "deploy ALL=(root) NOPASSWD: /usr/bin/systemctl restart nginx, /usr/bin/systemctl reload nginx\n",
                rule.text("deploy"));
        assertEquals(rule, SudoFile.parse(List.of(rule.text("deploy").split("\n")), "deploy"));
        assertEquals("deploy ALL=(root) /usr/bin/systemctl restart nginx",
                rule.without("/usr/bin/systemctl reload nginx").asking(true).text("deploy").split("\n")[1]);
        assertEquals("", SudoFile.NONE.text("deploy"));
    }

    @Test
    void theCommandsAreFixedTemplates() {
        assertEquals("chage -E 1 'olivier'", UserCommands.suspend("olivier", false));
        assertEquals("chage -E 1 'olivier' && { pkill -TERM -u 'olivier'; sleep 2; pkill -KILL -u 'olivier'; true; }",
                UserCommands.suspend("olivier", true));
        assertEquals("chage -E -1 'olivier'", UserCommands.resume("olivier"));
        assertEquals("[ \"$(ps -o uid= -p 4242 | tr -d ' ')\" = \"$(id -u 'olivier')\" ] && kill -TERM 4242",
                UserCommands.endProcess("olivier", 4242));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.endProcess("olivier", 1));
        assertEquals("f=$(mktemp) && cat > \"$f\" && visudo -cf \"$f\" >/dev/null && install -m 0440 -o root -g root"
                + " \"$f\" '/etc/sudoers.d/kubo-deploy' && { visudo -c >/dev/null || { rm -f"
                + " '/etc/sudoers.d/kubo-deploy'; false; }; }; r=$?; rm -f \"$f\"; exit $r",
                UserCommands.writeSudo("deploy"));
        assertEquals("rm -f '/etc/sudoers.d/kubo-deploy'", UserCommands.removeSudo("deploy"));
        assertEquals("[ -d '/srv/site' ] && [ ! -L '/srv/site' ] && chgrp -R -- 'devs' '/srv/site'"
                + " && chmod -R g+rwX -- '/srv/site' && find '/srv/site' -type d -exec chmod g+s {} +",
                UserCommands.share(new Sharing("/srv/site/", "devs", true, true)));
        assertEquals("[ -d '/srv/site' ] && [ ! -L '/srv/site' ] && chgrp -R -- 'devs' '/srv/site'"
                + " && chmod -R g+rX,g-w -- '/srv/site'", UserCommands.share(new Sharing("/srv/site", "devs", false,
                false)));
        assertThrows(IllegalArgumentException.class, () -> UserCommands.share(new Sharing("/etc/nginx", "devs",
                true, true)));
    }

    @Test
    void theSystemsOwnFoldersAreNeverGivenAway() {
        assertNull(Sharing.refusal("/srv/site"));
        assertNull(Sharing.refusal("/var/www/shop"));
        assertNull(Sharing.refusal("/home/xana/projects"));
        assertEquals("a folder inside /srv", Sharing.refusal("/srv"));
        assertEquals("a folder inside /", Sharing.refusal("/"));
        assertEquals("the system's own folder", Sharing.refusal("/etc/nginx"));
        assertEquals("the system's own folder", Sharing.refusal("/usr/local/bin"));
        assertEquals("the system's own folder", Sharing.refusal("/var/lib/docker"));
        assertEquals("a plain full path", Sharing.refusal("/srv/../etc"));
        assertEquals("a plain full path", Sharing.refusal("srv/site"));
        Sharing.Facts facts = UserCommands.facts("www-data www-data 2775 directory\n1543\n");
        assertNotNull(facts);
        assertEquals("rwx", facts.rights(1));
        assertEquals("r-x", facts.rights(2));
        assertTrue(facts.inherits());
        assertEquals(1542, facts.entries(), "the folder itself is not counted");
        assertNull(UserCommands.facts(""));
    }

    @Test
    void eachProcesssShareOfACoreIsMeasuredOverTheSecondSampled() {
        String sample = """
                @@tck
                100
                @@a
                5000.00 9000.00
                4242 (node server) S 1 4242 4242 0 -1 4194560 100 0 0 0 1000 200 0 0 20 0 11 0 100 0 0
                4243 (bash) S 1 4243 4243 0 -1 4194560 100 0 0 0 10 5 0 0 20 0 1 0 100 0 0
                @@b
                5001.00 9001.00
                4242 (node server) S 1 4242 4242 0 -1 4194560 100 0 0 0 1040 210 0 0 20 0 11 0 100 0 0
                4243 (bash) S 1 4243 4243 0 -1 4194560 100 0 0 0 10 5 0 0 20 0 1 0 100 0 0
                @@ps
                 4243  3200   600 -bash
                 4242 81200 86400 node /srv/app/server.js
                 4250  4000   120 sshd: deploy@pts/0
                @@end
                """;
        Running running = UserCommands.running(sample);
        assertTrue(running.read());
        assertEquals(3, running.processes().size());
        assertEquals(4242, running.processes().get(0).pid(), "the busiest first");
        assertEquals(50.0, running.processes().get(0).cpu(), 0.01, "50 ticks in a second at 100 a second");
        assertEquals("node /srv/app/server.js", running.processes().get(0).command());
        assertEquals(0.0, running.processes().get(2).cpu(), 0.01, "not sampled: none measured");
        assertTrue(running.processes().stream().anyMatch(Running.Process::session));
        assertEquals(88400, running.memoryKb());
        assertFalse(UserCommands.running("").read());
    }

    @Test
    void kuboNeverSuspendsOrEndsItsOwnWayIn() {
        UsersReport report = report();
        assertNotNull(Lockout.suspending(report, report.account("root")));
        assertNotNull(Lockout.suspending(report, report.account("xana")), "Kubo is signed in as xana");
        assertNull(Lockout.suspending(report, report.account("deploy")));
        assertNotNull(Lockout.endingAll(report, report.account("xana")));
        Running.Process session = new Running.Process(10, 0, 0, 0, "sshd: xana@notty");
        Running.Process job = new Running.Process(11, 0, 0, 0, "node job.js");
        assertNotNull(Lockout.endingProcess(report, report.account("xana"), session));
        assertNull(Lockout.endingProcess(report, report.account("xana"), job));
        assertNotNull(Lockout.writingSudo(report, report.account("root")));
    }

    @Test
    void theReadingAsksForEverythingInOneRoundTrip() {
        assertTrue(UserCommands.READ.contains("@@procs"));
        assertTrue(UserCommands.READ.contains("hidepid"));
        assertTrue(UserCommands.READ.contains("permitemptypasswords|allowtcpforwarding"));
        assertTrue(UserCommands.READ.contains("UID_MIN"));
        assertFalse(UserCommands.READ.contains("getent shadow;"), "a hash never comes over");
        AuthorizedKey key = AuthorizedKey.parse(0, "ssh-ed25519 " + KEY + " x");
        assertNotNull(key);
    }

    private static UsersReport withGroups(UsersReport report, List<Group> changed) {
        List<Group> groups = new java.util.ArrayList<>(report.groups());
        for (Group group : changed) {
            groups.removeIf(other -> other.name().equals(group.name()));
            groups.add(group);
        }
        return new UsersReport(report.now(), report.offset(), report.login(), report.sessionKey(), report.accounts(),
                report.sshd(), report.logins(), report.failures(), report.failuresRead(), report.sudoGroup(),
                report.notes(), report.asRoot(), report.signInsFrom(), groups, report.shells(), report.standings(),
                report.services(), report.activity(), report.activityRead(), report.tools());
    }

    @Test
    void membershipsAreReadBothWaysAndAnAccountsOwnGroupIsNotOne() {
        UsersReport report = report();
        Memberships all = Memberships.of(report);
        Account deploy = report.account("deploy");
        assertEquals(List.of("www-data", "devs"), all.of(deploy).stream().map(link -> link.group().name()).toList(),
                "what it opens first, then the projects; its own group is not a link");
        assertEquals(Memberships.State.MEMBER, all.of(deploy).get(0).state());
        assertEquals(Memberships.State.WAITS, all.of(deploy).get(1).state(), "its process started before devs");
        assertEquals(List.of("xana"), all.of(report.group("docker")).stream()
                .map(link -> link.account().name()).toList());
        assertEquals(List.of("www-data", "postgres"), all.telling().stream().map(Account::name).toList(),
                "www-data by its primary group, postgres by ssl-cert");
        assertEquals(List.of("git", "nobody"), all.silent().stream().map(Account::name).toList());
        assertTrue(all.openTo(report.account("root")).isEmpty(), "root has nothing to gain");
        assertEquals(List.of("docker", "sudo", "ssl-cert"), all.openTo(deploy).stream().map(Group::name).toList());
        assertEquals(List.of("xana", "tunnel"), all.openTo(report.group("www-data")).stream().map(Account::name)
                .toList(), "people but root and who is in; a service only when it runs something");
    }

    @Test
    void anAccountPutInAnothersOwnGroupIsSeenAndOneThatLeftIsStillThere() {
        UsersReport report = withGroups(report(), List.of(new Group("deploy", 1001, List.of("www-data")),
                new Group("docker", 998, List.of())));
        Memberships all = Memberships.of(report);
        assertTrue(all.of(report.group("deploy")).stream().anyMatch(link -> link.account().name().equals("www-data")
                && link.kind() == Group.Kind.PRIVATE));
        assertEquals(Memberships.State.LINGERING, all.of(report.group("docker")).get(0).state(),
                "taken out of docker, its process still holds it");
        assertTrue(all.openTo(report.group("docker")).stream().anyMatch(account -> account.name().equals("xana")),
                "it can be put back");
        assertTrue(all.empty(Group.Kind.ROOT).isEmpty(), "somebody still has docker, and sudo has xana");
    }

    @Test
    void aShellThatRunsOneThingAndLeavesIsNotAShell() {
        for (String shell : List.of("/bin/sync", "/sbin/halt", "/sbin/shutdown", "/bin/true", "/usr/sbin/nologin")) {
            assertFalse(new Account("sync", 4, "/bin", shell, false, false, Account.Password.LOCKED, List.of(), true,
                    "").canSignIn(), shell);
        }
    }
}
