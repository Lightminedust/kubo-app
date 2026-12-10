package com.kubo.conf;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the server says back, the safe apply, Kubo's own door, the blocks and the versions. */
class ConfToolsTest {

    private static final String SITE = """
            server {
                listen 80;
                server_name shop.example.com;
                location / {
                    proxy_pass http://127.0.0.1:3000;
                }
                location /api/ {
                    proxy_pass http://backend;
                }
                location /old/ {
                    proxy_pass http://127.0.0.1:3999;
                }
            }
            """;

    private static final String ANSWER = """
            @@file
            root yes
            now 1765400000
            systemd yes
            stat 644 root root 1765390000
            real /etc/nginx/sites-available/shop
            w yes
            @@paths
            @@listen
            tcp   LISTEN 0      511          0.0.0.0:80        0.0.0.0:*    users:(("nginx",pid=1234,fd=6))
            tcp   LISTEN 0      4096       127.0.0.1:3000      0.0.0.0:*    users:(("node",pid=99,fd=20))
            udp   UNCONN 0      0            0.0.0.0:51820     0.0.0.0:*
            @@certs
            end\t/etc/ssl/shop.pem\t1765500000
            names\t/etc/ssl/shop.pem\tDNS:shop.example.com, DNS:www.shop.example.com
            match\t/etc/ssl/shop.pem\tyes
            @@engine
            there yes
            running yes
            enabled /etc/nginx/sites-enabled/shop
            loaded 1765380000
            status 0
            test nginx: the configuration file /etc/nginx/nginx.conf syntax is ok
            @@dump
            # configuration file /etc/nginx/nginx.conf:
            http {
                include /etc/nginx/sites-enabled/*;
            }
            # configuration file /etc/nginx/sites-enabled/shop:
            server {
                listen 80;
                server_name shop.example.com;
            }
            # configuration file /etc/nginx/conf.d/upstreams.conf:
            upstream backend {
                server 127.0.0.1:4000;
            }
            # configuration file /etc/nginx/sites-enabled/old:
            server {
                listen 80;
                server_name shop.example.com;
            }
            @@end
            """;

    @Test
    void theServerAnswerIsReadForWhatTouchesTheFile() {
        ConfReading reading = ConfReading.read(ConfKind.NGINX, "/etc/nginx/sites-available/shop", SITE);
        ConfCheck.Result result = ConfCheck.parse(reading, ANSWER);

        assertTrue(result.read());
        assertTrue(result.root());
        assertEquals("644", result.mode());
        assertEquals(3, result.listeners().size());
        assertEquals("node", result.listening("tcp", "127.0.0.1", 3000).get(0).process());
        assertTrue(result.answers("tcp", "127.0.0.1", 3000));
        assertTrue(result.answers("tcp", "127.0.0.1", 80), "0.0.0.0 answers every address");
        assertFalse(result.answers("tcp", "127.0.0.1", 3999), "nothing listens there");
        assertTrue(result.changedSinceLoaded(), "changed after the workers started");

        ConfCheck.Cert cert = result.certs().get("/etc/ssl/shop.pem");
        assertEquals(1765500000L, cert.end());
        assertEquals("yes", cert.match());
        assertTrue(cert.names().contains("www.shop.example.com"));

        ConfCheck.Engine engine = result.engine();
        assertTrue(engine.there() && engine.running());
        assertEquals(0, engine.status());
        assertEquals("/etc/nginx/conf.d/upstreams.conf", engine.upstreams().get("backend"));
        assertEquals(List.of(new ConfCheck.Elsewhere("shop.example.com", "80", "/etc/nginx/sites-enabled/old")),
                engine.sameNames(), "the file itself, loaded through its link, is not counted");
        assertEquals(List.of("/etc/nginx/nginx.conf"), engine.includedBy());
    }

    @Test
    void anAnswerCutShortIsNotRead() {
        ConfReading reading = ConfReading.read(ConfKind.NGINX, "/etc/nginx/sites-available/shop", SITE);
        assertFalse(ConfCheck.parse(reading, "@@file\nroot yes\n").read());
    }

    @Test
    void netstatIsReadWhenSsIsMissing() {
        List<ConfCheck.Listener> found = ConfCheck.listeners(List.of(
                "Active Internet connections (only servers)",
                "Proto Recv-Q Send-Q Local Address           Foreign Address         State       PID/Program name",
                "tcp        0      0 0.0.0.0:80              0.0.0.0:*               LISTEN      1234/nginx: master",
                "tcp6       0      0 :::22                   :::*                    LISTEN      88/sshd"));
        assertEquals(2, found.size());
        assertEquals(new ConfCheck.Listener("tcp", "0.0.0.0", 80, "nginx"), found.get(0));
        assertEquals(new ConfCheck.Listener("tcp", "::", 22, "sshd"), found.get(1));
    }

    @Test
    void aRefusedTestStopsBeforeTheReload() {
        ConfApply.Outcome refused = ConfApply.parse("""
                @@test
                status 1
                nginx: [emerg] unknown directive "proxy_pas" in /etc/nginx/sites-enabled/shop:5
                nginx: configuration file /etc/nginx/nginx.conf test failed
                @@end
                """);
        assertTrue(refused.read());
        assertTrue(refused.refused());
        assertFalse(refused.passed());
        assertEquals(-1, refused.reload(), "never reloaded");
        assertEquals(2, refused.testLines().size());

        ConfApply.Outcome passed = ConfApply.parse("""
                @@test
                status 0
                nginx: the configuration file /etc/nginx/nginx.conf syntax is ok
                @@reload
                status 0
                @@after
                running yes
                loaded 1
                @@end
                """);
        assertTrue(passed.passed());
        assertFalse(passed.refused());
        assertEquals("yes", passed.running());

        ConfApply.Outcome stopped = ConfApply.parse("@@test\nstatus 0\n@@reload\nnot running\n@@end\n");
        assertTrue(stopped.notRunning());
        assertTrue(stopped.passed());

        assertFalse(ConfApply.parse("@@test\nstatus 0\n").read(), "cut short");
    }

    @Test
    void thePlanTestsBeforeItReloads() {
        List<String> words = ConfApply.plan(ConfKind.NGINX, "/etc/nginx/sites-available/shop").stream()
                .map(ConfApply.Step::word).toList();
        assertEquals(List.of("save", "previous version kept", "test", "reload", "still runs"), words);
        assertEquals(List.of("save"), ConfApply.plan(ConfKind.ENV, "/srv/app/.env").stream()
                .map(ConfApply.Step::word).toList());
        assertTrue(ConfApply.command(ConfKind.WIREGUARD, "/etc/wireguard/wg0.conf").contains("I='wg0'")
                || ConfApply.command(ConfKind.WIREGUARD, "/etc/wireguard/wg0.conf").contains("I=wg0"));
    }

    @Test
    void kuboSeesWhenAnSshChangeWouldShutItOut() {
        Map<String, String> session = Map.of("port", "2222", "passwordauthentication", "no",
                "pubkeyauthentication", "yes", "permitrootlogin", "no", "allowusers", "alice");

        List<String> words = ConfApply.lockout(session, new ConfCheck.Session("deploy", 22, true)).stream()
                .map(w -> w[0]).toList();
        assertEquals(List.of("port {0} closed", "not in AllowUsers"), words);

        words = ConfApply.lockout(session, new ConfCheck.Session("root", 2222, true)).stream()
                .map(w -> w[0]).toList();
        assertEquals(List.of("root refused", "not in AllowUsers"), words);

        Map<String, String> open = Map.of("port", "22\n2222", "passwordauthentication", "no",
                "allowusers", "deploy*", "@groups", "deploy sudo", "denygroups", "guests");
        assertEquals(List.of("passwords refused"), ConfApply.lockout(open,
                new ConfCheck.Session("deploy", 2222, false)).stream().map(w -> w[0]).toList());
        assertTrue(ConfApply.lockout(open, new ConfCheck.Session("deploy", 22, true)).isEmpty());

        Map<String, String> denied = Map.of("port", "22", "@groups", "deploy guests", "denygroups", "gue*",
                "authenticationmethods", "publickey,password");
        assertEquals(List.of("in DenyGroups"), ConfApply.lockout(denied,
                new ConfCheck.Session("deploy", 22, true)).stream().map(w -> w[0]).toList());

        assertTrue(ConfApply.lockout(Map.of(), new ConfCheck.Session("deploy", 22, true)).isEmpty(),
                "nothing read, nothing said");
        assertTrue(ConfApply.lockout(Map.of("@groups", "deploy", "@lport", "22"),
                new ConfCheck.Session("deploy", 2222, true)).isEmpty(), "without root, sshd -T was not read");

        Map<String, String> natted = Map.of("port", "22", "@lport", "22");
        assertTrue(ConfApply.lockout(natted, new ConfCheck.Session("deploy", 49153, true)).isEmpty(),
                "behind a NAT, the port the server saw counts");
        assertEquals("49153", ConfApply.serverPort(Map.of(), new ConfCheck.Session("deploy", 49153, true)));
    }

    @Test
    void blocksGoWhereTheyBelong() {
        String site = "server {\n    listen 80;\n    location / {\n        root /var/www;\n    }\n}\n";
        ConfRecipes.Recipe websocket = ConfRecipes.find(ConfKind.NGINX, "shop.example.com", "websocket");
        int caret = site.indexOf("root /var/www");
        int at = ConfRecipes.placeOf(websocket, ConfKind.NGINX, site, caret);
        assertEquals(site.indexOf("    }\n}"), at, "under the caret's line");
        String changed = ConfRecipes.insert(websocket, ConfKind.NGINX, site, at, websocket.text());
        String added = changed.substring(at, at + changed.length() - site.length());
        added.lines().filter(line -> !line.isBlank())
                .forEach(line -> assertTrue(line.startsWith("        "), "indented as the line above: " + line));

        String unit = "[Unit]\nDescription=shop\n\n[Service]\nExecStart=/usr/bin/shop\n\n[Install]\n"
                + "WantedBy=multi-user.target\n";
        ConfRecipes.Recipe restart = ConfRecipes.find(ConfKind.SYSTEMD, "shop.service", "restart");
        int inService = ConfRecipes.placeOf(restart, ConfKind.SYSTEMD, unit, 0);
        String withRestart = ConfRecipes.insert(restart, ConfKind.SYSTEMD, unit, inService, restart.text());
        assertTrue(withRestart.indexOf("Restart=") > withRestart.indexOf("ExecStart=")
                && withRestart.indexOf("Restart=") < withRestart.indexOf("[Install]"), withRestart);

        String bare = "[Unit]\nDescription=shop\n\n[Service]\nExecStart=/usr/bin/shop\n";
        ConfRecipes.Recipe boot = ConfRecipes.find(ConfKind.SYSTEMD, "shop.service", "boot");
        String withBoot = ConfRecipes.insert(boot, ConfKind.SYSTEMD, bare,
                ConfRecipes.placeOf(boot, ConfKind.SYSTEMD, bare, 0), boot.text());
        assertTrue(withBoot.contains("\n\n[Install]\nWantedBy="), "the missing section made: " + withBoot);

        String sshd = "# Kubo\n\nPort 22\nMatch User guest\n    X11Forwarding no\n";
        ConfRecipes.Recipe keys = ConfRecipes.find(ConfKind.SSHD, "sshd_config", "keys");
        assertEquals(sshd.indexOf("Port 22"), ConfRecipes.placeOf(keys, ConfKind.SSHD, sshd, sshd.length()),
                "before any Match, after the first comments");

        String crlf = "A=1\r\nB=2\r\n";
        ConfRecipes.Recipe port = ConfRecipes.find(ConfKind.ENV, ".env", "port");
        String withPort = ConfRecipes.insert(port, ConfKind.ENV, crlf, crlf.length(), port.text());
        assertFalse(withPort.replace("\r\n", "").contains("\n"), "line endings kept: " + withPort);
    }

    @Test
    void versionsAreComparedLineByLine() {
        List<LineDiff.Line> diff = LineDiff.of("a\nb\nc\nd\n", "a\nB\nc\nd\ne\n");
        assertEquals(List.of(LineDiff.Change.SAME, LineDiff.Change.OUT, LineDiff.Change.IN, LineDiff.Change.SAME,
                LineDiff.Change.SAME, LineDiff.Change.IN), diff.stream().map(LineDiff.Line::change).toList());
        int[] count = LineDiff.count(diff);
        assertEquals(2, count[0]);
        assertEquals(1, count[1]);
        int[] same = LineDiff.count(LineDiff.of("x\ny\n", "x\ny\n"));
        assertEquals(0, same[0] + same[1]);
        assertEquals(3, LineDiff.count(LineDiff.of("", "1\n2\n3\n"))[0]);
    }
}
