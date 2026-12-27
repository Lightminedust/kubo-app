package com.kubo.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;
import com.kubo.services.ServiceSettings.Place;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a service runs on, how its settings are looked at, and what the answer means. */
class ServiceSettingsTest {

    private static UnitFacts runs(String command, String... said) {
        java.util.HashMap<String, String> all = new java.util.HashMap<>(Map.of("ExecStart", "{ path=" + command.split(" ")[0]
                + " ; argv[]=" + command));
        for (int i = 0; i < said.length; i += 2) {
            all.put(said[i], said[i + 1]);
        }
        return new UnitFacts(all);
    }

    @Test
    void theSettingsOfKnownProgramsAreKnown() {
        assertEquals(List.of("/etc/nginx"), ServiceSettings.of("nginx.service"));
        assertEquals(List.of("/etc/postgresql/17/main"), ServiceSettings.of("postgresql@17-main.service"));
        assertEquals(List.of("/etc/wireguard/wg0.conf"), ServiceSettings.of("wg-quick@wg0.service"));
        assertEquals(List.of("/etc/php/8.3/fpm"), ServiceSettings.of("php8.3-fpm.service"));
        assertEquals(List.of(), ServiceSettings.of("shop-api.service"));
    }

    @Test
    void whatItsCommandNamesIsReadOrRun() {
        UnitFacts api = runs("/srv/shop/venv/bin/gunicorn --config=/etc/shop/gunicorn.toml --pid /run/shop.pid -b 127.0.0.1:8000 app.py",
                "WorkingDirectory", "/srv/shop", "EnvironmentFiles", "/etc/shop/api.env (ignore_errors=no)");
        assertEquals(Set.of("/etc/shop/api.env", "/etc/shop/gunicorn.toml"), ServiceSettings.reads("shop-api.service", api));
        assertEquals(Set.of("/srv/shop/app.py"), ServiceSettings.code(api), "a name beside it is in the folder it works in");
    }

    @Test
    void onlyThoseThatKnowHowAreAsked() {
        assertNull(ServiceSettings.check("shop-api.service"));
        String check = ServiceSettings.check("nginx.service");
        assertTrue(check.contains("command -v nginx >/dev/null 2>&1 || exit 0"), check);
        assertTrue(check.contains("timeout 20 nginx -t"), check);
        assertTrue(ServiceSettings.check("php8.3-fpm.service").contains("php-fpm8.3 -t"));
        assertTrue(ServiceSettings.check("ssh.service").contains("/run/sshd"), "Debian makes this folder when it starts it");
    }

    @Test
    void theFaultIsSaidInTheWordsOfTheProgram() {
        assertEquals("unknown directive \"proxy_pas\" in /etc/nginx/sites-enabled/shop.conf:14", ServiceSettings.wrong("""
                nginx: [warn] the "listen ... http2" directive is deprecated in /etc/nginx/sites-enabled/shop.conf:3
                nginx: [emerg] unknown directive "proxy_pas" in /etc/nginx/sites-enabled/shop.conf:14
                nginx: configuration file /etc/nginx/nginx.conf test failed
                """, 1));
        assertEquals("/etc/ssh/sshd_config line 12: Bad configuration option: Prot", ServiceSettings.wrong(
                "/etc/ssh/sshd_config line 12: Bad configuration option: Prot\n", 255 & 0x7b), "the file is no name of a program");
    }

    @Test
    void whatCouldNotBeLookedAtIsNotWrong() {
        assertEquals("", ServiceSettings.wrong("whatever it says", 0));
        assertEquals("", ServiceSettings.wrong("", 124), "it had no time to");
        assertEquals("", ServiceSettings.wrong("nginx: [emerg] open() \"/run/nginx.pid\" failed (13: Permission denied)", 1));
        assertEquals("", ServiceSettings.wrong("nginx: [emerg] bind() to 0.0.0.0:80 failed (98: Address already in use)", 1),
                "it runs: that says nothing of its settings");
    }

    @Test
    void theFileAProgramNamesFirstIsKept() {
        String said = ServiceSettings.wrong("/etc/ssh/sshd_config.d/wrong.conf: line 1: Bad configuration option: Prot\n"
                + "/etc/ssh/sshd_config.d/wrong.conf: terminating, 1 bad configuration options\n", 255);
        assertEquals("/etc/ssh/sshd_config.d/wrong.conf: line 1: Bad configuration option: Prot", said);
        assertEquals(new Place("/etc/ssh/sshd_config.d/wrong.conf", 1), ServiceSettings.place(said));
    }

    @Test
    void whereTheFaultIsIsFoundInItsWords() {
        assertEquals(new Place("/etc/nginx/sites-enabled/shop.conf", 14),
                ServiceSettings.place("unknown directive \"proxy_pas\" in /etc/nginx/sites-enabled/shop.conf:14"));
        assertEquals(new Place("/etc/ssh/sshd_config", 12), ServiceSettings.place("/etc/ssh/sshd_config line 12: Bad configuration"));
        assertEquals(new Place("/etc/apache2/ports.conf", 5), ServiceSettings.place(
                "AH00526: Syntax error on line 5 of /etc/apache2/ports.conf:"));
        assertEquals(new Place("/etc/caddy/Caddyfile", 0), ServiceSettings.place("cannot read /etc/caddy/Caddyfile"));
        assertNull(ServiceSettings.place("invalid value"));
    }

    @Test
    void whatIsLookedAtSinceItStarted() {
        ServiceUnit api = ServiceUnit.of("shop-api.service", "", "loaded", "active", "running");
        ServiceUnit cron = ServiceUnit.of("cron.service", "", "loaded", "active", "running");
        ServiceUnit still = ServiceUnit.of("docs.service", "", "loaded", "inactive", "dead");
        String since = "Thu 2026-12-24 12:00:00 UTC";
        ServicesReport report = new ServicesReport(List.of(api, cron, still), Map.of(
                "shop-api.service", runs("/usr/bin/node /srv/shop/api/server.js", "FragmentPath",
                        "/etc/systemd/system/shop-api.service", "ActiveEnterTimestamp", since, "WorkingDirectory", "/srv/shop/api"),
                "cron.service", runs("/usr/sbin/cron -f", "FragmentPath", "/usr/lib/systemd/system/cron.service",
                        "ActiveEnterTimestamp", since),
                "docs.service", runs("/srv/docs/run")), Map.of(), List.of(), null, com.kubo.model.services.Host.UNKNOWN, List.of());
        List<String> lines = ServiceSettings.watched(report);
        long at = java.time.Instant.parse("2026-12-24T12:00:05Z").getEpochSecond();
        assertEquals(List.of(
                "shop-api.service\t" + at + "\tunit\t/etc/systemd/system/shop-api.service",
                "shop-api.service\t" + at + "\tprogram\t/usr/bin/node",
                "shop-api.service\t" + at + "\tcode\t/srv/shop/api/server.js",
                "shop-api.service\t" + at + "\tcode\t/srv/shop/api/.git/logs/HEAD",
                "shop-api.service\t" + at + "\tcode\t/srv/shop/.git/logs/HEAD",
                "shop-api.service\t" + at + "\tcode\t/srv/.git/logs/HEAD",
                "cron.service\t" + at + "\tunit\t/usr/lib/systemd/system/cron.service",
                "cron.service\t" + at + "\tprogram\t/usr/sbin/cron"), lines, "one that does not run has nothing to be late on");
        assertFalse(lines.stream().anyMatch(line -> line.split("\t").length != 4));
    }

    @Test
    void aScriptWrittenHereIsCodeAndOneOfAPackageIsAProgram() {
        ServiceUnit ours = ServiceUnit.of("shop-queue.service", "", "loaded", "active", "running");
        ServiceUnit theirs = ServiceUnit.of("shop-agent.service", "", "loaded", "active", "running");
        String since = "Thu 2026-12-24 12:00:00 UTC";
        List<String> lines = ServiceSettings.watched(new ServicesReport(List.of(ours, theirs), Map.of(
                "shop-queue.service", runs("/opt/shop/queue.sh", "FragmentPath", "/etc/systemd/system/shop-queue.service",
                        "ActiveEnterTimestamp", since),
                "shop-agent.service", runs("/usr/share/agent/run.sh", "FragmentPath", "/usr/lib/systemd/system/shop-agent.service",
                        "ActiveEnterTimestamp", since)), Map.of(), List.of(), null, com.kubo.model.services.Host.UNKNOWN, List.of()));
        assertTrue(lines.stream().anyMatch(line -> line.endsWith("\tcode\t/opt/shop/queue.sh")), lines::toString);
        assertFalse(lines.stream().anyMatch(line -> line.endsWith("\tprogram\t/opt/shop/queue.sh")), lines::toString);
        assertTrue(lines.stream().anyMatch(line -> line.endsWith("\tprogram\t/usr/share/agent/run.sh")), lines::toString);
    }
}
