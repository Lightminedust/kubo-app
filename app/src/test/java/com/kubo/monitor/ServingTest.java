package com.kubo.monitor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.ServiceKind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

class ServingTest {

    /** As an account that may not use Docker sees them. */
    private static final String PLAIN = String.join("\n", "@@ports",
            "LISTEN 0      511          0.0.0.0:443   0.0.0.0:* ino:13655 sk:1 cgroup:/system.slice/nginx.service <->",
            "LISTEN 0      511          0.0.0.0:80    0.0.0.0:* ino:13654 sk:2 cgroup:/system.slice/nginx.service <->",
            "LISTEN 0      4096         0.0.0.0:22    0.0.0.0:* ino:13072 sk:3 cgroup:/system.slice/ssh.socket <->",
            "LISTEN 0      4096      127.0.0.54:53    0.0.0.0:* uid:989 ino:7082 sk:4 "
                    + "cgroup:/system.slice/systemd-resolved.service <->",
            "LISTEN 0      4096         0.0.0.0:6379  0.0.0.0:* ino:17294 sk:5 cgroup:/system.slice/docker.service <->",
            "LISTEN 0      4096       127.0.0.1:5000  0.0.0.0:* uid:104 ino:14569 sk:7 "
                    + "cgroup:/system.slice/docker-registry.service <->",
            "LISTEN 0      4096       127.0.0.1:8081  0.0.0.0:* ino:17760 sk:9 cgroup:/system.slice/docker.service <->",
            "LISTEN 0      244        127.0.0.1:5432  0.0.0.0:* uid:108 ino:900 sk:c "
                    + "cgroup:/system.slice/system-postgresql.slice/postgresql@16-main.service <->",
            "LISTEN 0      4096            [::]:6379     [::]:* ino:17295 sk:d cgroup:/system.slice/docker.service "
                    + "v6only:1 <->",
            "LISTEN 0      511                *:3000        *:* users:((\"node\",pid=812,fd=20)) uid:1000 ino:88 sk:e "
                    + "cgroup:/system.slice/pm2-deploy.service v6only:0 <->",
            "LISTEN 0      5            0.0.0.0:7000  0.0.0.0:* uid:1001 ino:89 sk:f "
                    + "cgroup:/user.slice/user-1001.slice/session-4.scope <->",
            "@@docker", "@@over");

    private static List<Integer> ports(Serving.Program one) {
        return one.ports().stream().map(Serving.Port::number).toList();
    }

    @Test
    void theAccountAloneKnowsWhichServiceHoldsEachPort() {
        Serving read = Serving.parse(PLAIN);

        assertEquals(List.of("ssh", "nginx", "node", "docker", "", "systemd-resolved", "docker-registry", "postgresql"),
                read.programs().stream().map(Serving.Program::name).toList());
        assertEquals(List.of(80, 443), ports(read.on(443)));
        assertEquals("postgresql", read.on(5432).name());
        assertTrue(read.on(5432).local());
        assertTrue(read.on(53).aside());
        assertFalse(read.on(5432).aside());
        assertEquals("", read.on(7000).name(), "somebody's program: the system does not say more");
        assertNull(read.on(9999));
    }

    @Test
    void aProgramReachedAtOneAddressIsReached() {
        Serving.Program docker = Serving.parse(PLAIN).on(8081);
        assertEquals("docker", docker.name());
        assertEquals(List.of(new Serving.Port(6379, false), new Serving.Port(8081, true)), docker.ports());
        assertFalse(docker.local());
    }

    @Test
    void whoMayUseDockerKnowsTheContainersToo() {
        String host = "a".repeat(64);
        Serving read = Serving.parse(PLAIN.replace("@@docker", String.join("\n",
                "LISTEN 0 128 0.0.0.0:32400 0.0.0.0:* ino:77 sk:aa cgroup:/system.slice/docker-" + host + ".scope <->",
                "@@docker",
                host + "\tplex\t\t\t",
                "b".repeat(64) + "\tshop-cache-1\tshop\tcache\t0.0.0.0:6379->6379/tcp, [::]:6379->6379/tcp",
                "c".repeat(64) + "\tshop-api-1\tshop\tapi\t127.0.0.1:8081->8080/tcp",
                "d".repeat(64) + "\tstats-api-1\tstats\tapi\t9000/tcp")));

        assertEquals("cache", read.on(6379).name());
        assertTrue(read.on(6379).container());
        assertEquals("shop-api-1", read.on(8081).name(), "two would be called api");
        assertEquals("plex", read.on(32400).name(), "it holds the port itself, on the server's own network");
        assertTrue(read.programs().stream().noneMatch(one -> one.name().equals("docker")));
    }

    @Test
    void aContainerIsKnownByItsWholeNameInItsOwnScreen() {
        Map<String, Serving.Kept> kept = Serving.kept(PLAIN.replace("@@docker", String.join("\n", "@@docker",
                "a".repeat(64) + "\tplex\t\t\t",
                "b".repeat(64) + "\tshop-cache-1\tshop\tcache\t0.0.0.0:6379->6379/tcp",
                "c".repeat(64) + "\tshop-api-1\tshop\tapi\t127.0.0.1:8081->8080/tcp",
                "d".repeat(64) + "\tstats-api-1\tstats\tapi\t9000/tcp")));
        assertEquals(Map.of("plex", new Serving.Kept("plex", ""), "cache", new Serving.Kept("shop-cache-1", "shop"), "shop-api-1",
                new Serving.Kept("shop-api-1", "shop"), "stats-api-1", new Serving.Kept("stats-api-1", "stats")), kept);
        assertEquals(Map.of(), Serving.kept(null));
    }

    @Test
    void aContainerIsForWhatItsImageIsFor() {
        Serving read = Serving.parse(PLAIN.replace("@@docker", String.join("\n", "@@docker",
                "b".repeat(64) + "\tshop-cache-1\tshop\tcache\t0.0.0.0:6379->6379/tcp\tdocker.io/library/redis:7-alpine",
                "c".repeat(64) + "\tshop-api-1\tshop\tapi\t127.0.0.1:8081->8080/tcp\tghcr.io/example/shop:1.4")));

        assertEquals(ServiceKind.DATA, read.on(6379).kind(), "its name does not say it, its image does");
        assertEquals(ServiceKind.OTHER, read.on(8081).kind());
        assertEquals(ServiceKind.DATA, read.on(5432).kind(), "a service is told by its name");
    }

    /** What the script prints with these ports held by these programs, and what they were started with. */
    private static Serving started(List<String> ports, String... apps) {
        return Serving.parse(String.join("\n", "@@ports", String.join("\n", ports), "@@docker", "@@apps",
                String.join("\n", apps), "@@over"));
    }

    private static String held(int port, String program, int pid, String group) {
        return "LISTEN 0 511 *:" + port + " *:* users:((\"" + program + "\",pid=" + pid + ",fd=20)) uid:1000 ino:"
                + port + " sk:1 cgroup:" + group + " v6only:0 <->";
    }

    @Test
    void anApplicationPm2KeepsIsCalledByTheNamePm2HasForIt() {
        String group = "/system.slice/pm2-deploy.service";
        Serving read = started(List.of(held(3000, "node", 812, group), held(3001, "node", 813, group),
                        held(3002, "node", 814, group)),
                "812\tname=shop-api\tpm_id=0\t", "813\tpm_id=1\tname=shop-worker\t", "814\t");

        assertEquals("shop-api", read.on(3000).name());
        assertEquals("shop-worker", read.on(3001).name());
        assertEquals("node", read.on(3002).name(), "nothing is said of this one: it keeps the name of its program");
    }

    @Test
    void whatPm2AnswersForItselfIsOfTheApplicationToldToUseThePort() {
        String group = "/system.slice/pm2-deploy.service";
        String[] apps = {"800\t\"name\":\"shop-web\t\"PORT\":3000\t", "800\t\"name\":\"shop-web\t\"PORT\":3000\t",
                "800\t\"name\":\"shop-admin\t\"PORT\":\"3001\t"};
        Serving read = started(List.of(held(3000, "PM2 v5.3.0: God", 800, group),
                held(3001, "PM2 v5.3.0: God", 800, group), held(3002, "PM2 v5.3.0: God", 800, group)), apps);

        assertEquals("shop-web", read.on(3000).name());
        assertEquals("shop-admin", read.on(3001).name());
        assertEquals("pm2", read.on(3002).name(), "nobody was told this one: it could be either");
        assertEquals("shop-web", started(List.of(held(3000, "PM2 v5.3.0: God", 800, group)),
                "800\t\"name\":\"shop-web\t").on(3000).name(), "it answers for one alone");
    }

    @Test
    void whatSupervisorStartsIsCalledByItsProgram() {
        String group = "/system.slice/supervisor.service";
        Serving read = started(List.of(held(8000, "gunicorn", 70, group), held(8001, "python3", 71, group),
                held(9001, "supervisord", 60, group)), "70\tSUPERVISOR_PROCESS_NAME=shop\t",
                "71\tSUPERVISOR_PROCESS_NAME=worker_00\t", "60\t");

        assertEquals("shop", read.on(8000).name());
        assertEquals("worker", read.on(8001).name(), "one of several alike");
        assertEquals("supervisor", read.on(9001).name());
    }

    @Test
    void whatCronOrASessionStartedIsNotCalledAfterIt() {
        String cron = "/system.slice/cron.service";
        Serving read = started(List.of(held(3000, "node", 90, cron), held(3001, "python3", 91, cron),
                held(22, "sshd", 92, "/system.slice/ssh.service"), held(3002, "node", 93, "/system.slice/ssh.service"),
                held(2222, "systemd", 1, "/system.slice/sshd.socket"),
                "LISTEN 0 511 *:3003 *:* uid:1000 ino:3003 sk:1 cgroup:" + cron + " v6only:0 <->",
                "LISTEN 0 511 *:23 *:* ino:23 sk:1 cgroup:/system.slice/ssh.service v6only:0 <->"),
                "90\tname=shop-api\tpm_id=0\t", "91\t");

        assertEquals("shop-api", read.on(3000).name(), "PM2, brought back at boot");
        assertEquals("python3", read.on(3001).name());
        assertEquals("node", read.on(3002).name());
        assertEquals("", read.on(3003).name(), "cron answers nobody, and what does is not said");
        assertEquals("ssh", read.on(22).name());
        assertEquals("ssh", read.on(23).name());
        assertEquals("sshd", read.on(2222).name(), "the system holds the port until somebody comes");
    }

    @Test
    void aNameNobodyGaveAnApplicationIsNotOne() {
        String group = "/user.slice/user-1000.slice/session-4.scope";
        Serving read = started(List.of(held(5000, "python3", 90, group)), "90\tname=whatever\t");
        assertEquals("python3", read.on(5000).name(), "a variable called name says nothing");
    }

    @Test
    void thatNoContainerIsNamedSaysNothingUnlessDockerAnswered() {
        assertFalse(Serving.dockerTold(PLAIN), "refused, stopped or not there");
        assertTrue(Serving.dockerTold(PLAIN.replace("@@over", "@@told\n@@over")));
        assertEquals(Serving.parse(PLAIN), Serving.parse(PLAIN.replace("@@over", "@@told\n@@over")), "the same ports");
        assertFalse(Serving.dockerTold(null));
    }

    @Test
    void onlyWhatNamesAnApplicationIsTakenFromItsEnvironment() {
        assertTrue(Serving.SCRIPT.contains("grep -zsoE '^(name|pm_id|SUPERVISOR_PROCESS_NAME)=.*|"
                + "\"(name|PORT)\":\"?[^\",}]+' /proc/$k/environ"));
        assertEquals(1, Serving.SCRIPT.split("environ", -1).length - 1, "and nothing else reads it");
    }

    @Test
    void portsThatFollowEachOtherAreWrittenTogether() {
        List<String> ports = new java.util.ArrayList<>();
        for (int port = 3001; port <= 3012; port++) {
            ports.add(held(port, "shop", 12, "/system.slice/shop.service"));
        }
        ports.add(held(8080, "shop", 12, "/system.slice/shop.service"));
        ports.add(held(8081, "shop", 12, "/system.slice/shop.service"));
        ports.add(held(3013, "shop", 12, "/system.slice/shop.service").replace("*:3013", "127.0.0.1:3013"));
        List<Serving.Run> runs = started(ports).on(3001).runs();

        assertEquals(List.of("3001-3012", "8080", "8081", "3013"), runs.stream().map(Serving.Run::words).toList());
        assertEquals(List.of(12, 1, 1, 1), runs.stream().map(Serving.Run::count).toList());
        assertTrue(runs.get(3).local(), "only the server reaches it: it is not one of the others");
        assertFalse(runs.get(0).local());
    }

    @Test
    void whatNobodyCameForIsAside() {
        Serving read = Serving.parse(String.join("\n", "@@ports",
                held(9100, "node_exporter", 5, "/system.slice/prometheus-node-exporter.service"),
                held(9090, "prometheus", 6, "/system.slice/prometheus.service"),
                "LISTEN 0 20 127.0.0.1:25 0.0.0.0:* users:((\"exim4\",pid=7,fd=4)) cgroup:/system.slice/exim4.service <->",
                held(587, "master", 8, "/system.slice/postfix.service"),
                held(111, "rpcbind", 9, "/system.slice/rpcbind.service"), "@@docker", "@@over"));

        assertTrue(read.on(9100).aside(), "it measures the server for somebody else");
        assertFalse(read.on(9090).aside(), "that is the somebody else");
        assertTrue(read.on(25).aside(), "it carries the mail of the machine alone");
        assertFalse(read.on(587).aside(), "and this one the mail of others");
        assertTrue(read.on(111).aside());
    }

    @Test
    void anOlderSystemGivesTheNumberOfTheGroup() {
        Serving read = Serving.parse(String.join("\n", "@@ports",
                "LISTEN 0 511 0.0.0.0:80 0.0.0.0:* ino:23144 sk:1 cgroup:unreachable:1b9c <->",
                "LISTEN 0 511 0.0.0.0:81 0.0.0.0:* ino:23145 sk:2 cgroup:unreachable:ffff <->",
                "@@groups", "7068 /sys/fs/cgroup/system.slice/nginx.service",
                "7069 /sys/fs/cgroup/system.slice/ssh.service", "@@docker", "@@over"));
        assertEquals("nginx", read.on(80).name());
        assertEquals("", read.on(81).name());
    }

    @Test
    void aSmallSystemWithoutSsSaysItsPortsOnly() {
        Serving read = Serving.parse(String.join("\n", "@@ports",
                "Active Internet connections (only servers)",
                "Proto Recv-Q Send-Q Local Address           Foreign Address         State       ",
                "tcp        0      0 0.0.0.0:22              0.0.0.0:*               LISTEN      ",
                "tcp        0      0 127.0.0.1:9001          0.0.0.0:*               LISTEN      ",
                "tcp        0      0 :::22                   :::*                    LISTEN      ",
                "@@docker", "@@over"));
        assertEquals(List.of(""), read.programs().stream().map(Serving.Program::name).toList());
        assertEquals(List.of(22, 9001), ports(read.programs().get(0)));
        assertFalse(read.programs().get(0).local());
    }

    @Test
    void anAnswerThatIsNotTheScriptsIsNoAnswer() {
        assertThrows(IllegalArgumentException.class, () -> Serving.parse("sh: not found"));
        assertTrue(Serving.parse("@@ports\n\n@@docker\n@@over").programs().isEmpty());
    }
}
