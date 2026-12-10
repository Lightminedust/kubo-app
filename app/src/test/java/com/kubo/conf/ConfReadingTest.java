package com.kubo.conf;

import com.kubo.conf.ConfReading.DoorKind;
import com.kubo.conf.ConfReading.Finding;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Link;
import com.kubo.conf.ConfReading.LinkKind;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfReadingTest {

    static final String SITE = """
            upstream shop_cluster {
                ip_hash;
                server 127.0.0.1:3080;
                server 127.0.0.1:3081 backup;
            }

            server {
                listen 80;
                server_name shop.example.com www.shop.example.com;
                root /var/www/html;
            }

            server {
                listen 443 ssl;
                http2 on;
                server_name shop.example.com;
                ssl_certificate /etc/letsencrypt/live/shop.example.com/fullchain.pem;
                ssl_certificate_key /etc/letsencrypt/live/shop.example.com/privkey.pem;
                ssl_protocols TLSv1 TLSv1.2;
                add_header Strict-Transport-Security "max-age=31536000" always;
                add_header X-Frame-Options SAMEORIGIN;
                root /var/www/shop;

                location / {
                    proxy_pass http://shop_cluster;
                    include /etc/nginx/snippets/shop-core.conf;
                }

                location /api/ {
                    add_header Cache-Control no-store;
                    proxy_pass http://127.0.0.1:4000
                    proxy_read_timeout 30s;
                }

                location /files/ {
                    alias /srv/files/;
                    autoindex on;
                }

                location /ws {
                    proxy_pass http://unix:/run/shop/ws.sock;
                }
            }

            server {
                listen 443 ssl;
                server_name shop.example.com;
                ssl_certificate /etc/ssl/other.pem;
                ssl_certificate_key /etc/ssl/other.key;
                return 301 https://example.com$request_uri;
            }
            """;

    private static List<Finding> found(ConfReading reading, Kind kind) {
        return reading.findings().stream().filter(f -> f.kind() == kind).toList();
    }

    private static Optional<Link> link(ConfReading reading, LinkKind kind, String value) {
        return reading.links().stream().filter(l -> l.kind() == kind && l.value().equals(value)).findFirst();
    }

    @Test
    void kindsAreToldFromPathAndText() {
        assertEquals(ConfKind.NGINX, ConfKind.of("/etc/nginx/sites-available/shop", SITE).orElseThrow());
        assertEquals(ConfKind.SYSTEMD, ConfKind.of("/etc/systemd/system/shop.service", "[Unit]\n").orElseThrow());
        assertEquals(ConfKind.SSHD, ConfKind.of("/etc/ssh/sshd_config", "Port 22\n").orElseThrow());
        assertEquals(ConfKind.WIREGUARD, ConfKind.of("/etc/wireguard/wg0.conf", "[Interface]\n").orElseThrow());
        assertEquals(ConfKind.ENV, ConfKind.of("/srv/app/.env", "A=1\n").orElseThrow());
        assertTrue(ConfKind.of("/srv/app/run.sh", "#!/bin/sh\n").isEmpty());
    }

    @Test
    void anNginxSiteIsReadWithItsDoorsAndWhereItGoes() {
        ConfReading reading = ConfReading.read(ConfKind.NGINX, "/etc/nginx/sites-available/shop", SITE);
        assertEquals(3, reading.doors().size());
        assertEquals(List.of("tcp:*:80"), reading.doors().get(0).ports());
        assertTrue(reading.doors().stream().allMatch(d -> d.kind() == DoorKind.PORT));

        Link first = link(reading, LinkKind.ADDRESS, "127.0.0.1:3080").orElseThrow();
        assertEquals("shop_cluster", first.via());
        assertTrue(first.lines().contains(2 + 1), "the upstream line");
        assertTrue(first.lines().size() >= 2, "and the proxy_pass reaching it");
        assertEquals("backup", link(reading, LinkKind.ADDRESS, "127.0.0.1:3081").orElseThrow().note());
        assertTrue(link(reading, LinkKind.ADDRESS, "127.0.0.1:4000").isPresent());
        assertTrue(link(reading, LinkKind.SOCKET, "/run/shop/ws.sock").isPresent());
        assertTrue(link(reading, LinkKind.FOLDER, "/srv/files/").isPresent());
        assertTrue(link(reading, LinkKind.CERT, "/etc/letsencrypt/live/shop.example.com/fullchain.pem").isPresent());
        assertTrue(link(reading, LinkKind.INCLUDE, "/etc/nginx/snippets/shop-core.conf").isPresent());
        assertTrue(reading.paths().contains("/run/shop/ws.sock"));
        assertTrue(reading.verbs().contains("forwards"));
        assertTrue(reading.verbs().contains("encrypts"));
    }

    @Test
    void nginxTrapsAreFoundWithTheirFixes() {
        ConfReading reading = ConfReading.read(ConfKind.NGINX, "/etc/nginx/sites-available/shop", SITE);
        Finding semicolon = found(reading, Kind.NO_SEMICOLON).get(0);
        assertEquals(31, semicolon.line());
        String fixed = semicolon.fix().change().apply(SITE);
        assertTrue(fixed.contains("proxy_pass http://127.0.0.1:4000;"));
        assertTrue(found(ConfReading.read(ConfKind.NGINX, "x", fixed), Kind.NO_SEMICOLON).isEmpty());

        Finding twice = found(reading, Kind.NAME_TWICE).get(0);
        assertEquals("shop.example.com:443", twice.subject());
        assertEquals(16, twice.otherLine());

        Finding headers = found(reading, Kind.HEADERS_DROPPED).get(0);
        assertEquals(30, headers.line());
        assertTrue(headers.other().contains("Strict-Transport-Security"));

        assertEquals(1, found(reading, Kind.OLD_TLS).size());
        assertTrue(found(reading, Kind.OLD_TLS).get(0).fix().change().apply(SITE)
                .contains("    ssl_protocols TLSv1.2 TLSv1.3;"));
        assertEquals(1, found(reading, Kind.AUTOINDEX).size());
        assertEquals(1, found(reading, Kind.HTTP_OPEN).size(), "port 80 serves the name with no redirect");
        assertTrue(found(reading, Kind.UNCLOSED).isEmpty());
    }

    @Test
    void anUnclosedBlockAndAStrayBraceAreSaid() {
        ConfReading open = ConfReading.read(ConfKind.NGINX, "x", "server {\n  listen 80;\n  location / {\n  }\n");
        assertEquals(1, found(open, Kind.UNCLOSED).size());
        assertEquals(1, found(open, Kind.UNCLOSED).get(0).line());
        ConfReading stray = ConfReading.read(ConfKind.NGINX, "x", "server {\n  listen 80;\n}\n}\n");
        assertEquals(4, found(stray, Kind.STRAY_CLOSE).get(0).line());
    }

    @Test
    void twoDefaultServersOnOnePortAreSaid() {
        String text = "server { listen 80 default_server; }\nserver { listen 80 default_server; }\n";
        assertEquals(1, found(ConfReading.read(ConfKind.NGINX, "x", text), Kind.DEFAULT_TWICE).size());
        String apart = "server { listen 80 default_server; }\nserver { listen [::]:80 default_server; }\n";
        assertTrue(found(ConfReading.read(ConfKind.NGINX, "x", apart), Kind.DEFAULT_TWICE).isEmpty());
    }

    static final String UNIT = """
            [Unit]
            Description=Shop API
            After=network.target postgresql.service
            Requires=postgresql.service

            [Service]
            Type=simple
            WorkingDirectory=/srv/shop
            EnvironmentFile=-/srv/shop/.env
            Environment=NODE_ENV=production DB_PASSWORD=hunter22
            ExecStart=/usr/bin/node /srv/shop/server.js --config=/etc/shop/config.json
            execstop=/bin/kill -TERM $MAINPID
            StandardOutput=append:/var/log/shop/out.log
            """;

    @Test
    void aUnitIsReadWithWhatStartsItAndWhatItRuns() {
        ConfReading reading = ConfReading.read(ConfKind.SYSTEMD, "/etc/systemd/system/shop.service", UNIT);
        assertTrue(link(reading, LinkKind.PROGRAM, "/usr/bin/node").isPresent());
        assertTrue(link(reading, LinkKind.PATH, "/srv/shop/server.js").isPresent());
        assertTrue(link(reading, LinkKind.PATH, "/etc/shop/config.json").isPresent());
        assertTrue(link(reading, LinkKind.FOLDER, "/srv/shop").isPresent());
        assertEquals("env optional", link(reading, LinkKind.PATH, "/srv/shop/.env").orElseThrow().note());
        assertTrue(link(reading, LinkKind.UNIT, "postgresql.service").isPresent());
        assertTrue(link(reading, LinkKind.LOG, "/var/log/shop/out.log").isPresent());
        assertEquals(DoorKind.MANUAL, reading.doors().get(0).kind());

        assertEquals(1, found(reading, Kind.SECRET_IN_UNIT).size());
        assertTrue(found(reading, Kind.SECRET).isEmpty());
        assertEquals(1, reading.secrets().size());
        assertEquals("hunter22", UNIT.substring(reading.secrets().get(0).start(), reading.secrets().get(0).end()));

        Finding casing = found(reading, Kind.KEY_CASE).get(0);
        assertEquals("ExecStop", casing.other());
        assertTrue(casing.fix().change().apply(UNIT).contains("\nExecStop=/bin/kill"));

        assertEquals(1, found(reading, Kind.AS_ROOT).size());
        Finding restart = found(reading, Kind.NO_RESTART).get(0);
        String withRestart = restart.fix().change().apply(UNIT);
        assertTrue(withRestart.contains("out.log\nRestart=on-failure"));
        Finding install = found(reading, Kind.NO_INSTALL).get(0);
        assertTrue(install.fix().change().apply(UNIT).contains("[Install]\nWantedBy=multi-user.target"));
        ConfReading after = ConfReading.read(ConfKind.SYSTEMD, "/etc/systemd/system/shop.service",
                install.fix().change().apply(withRestart));
        assertTrue(found(after, Kind.NO_INSTALL).isEmpty());
        assertTrue(found(after, Kind.NO_RESTART).isEmpty());
        assertEquals(DoorKind.BOOT, after.doors().get(0).kind());
    }

    @Test
    void aTimerSaysWhenAndWhatItStarts() {
        String timer = "[Timer]\nOnCalendar=*-*-* 03:00:00\nPersistent=true\n\n[Install]\nWantedBy=timers.target\n";
        ConfReading reading = ConfReading.read(ConfKind.SYSTEMD, "/etc/systemd/system/backup.timer", timer);
        assertTrue(reading.doors().stream().anyMatch(d -> d.kind() == DoorKind.SCHEDULE
                && d.label().equals("*-*-* 03:00:00")));
        assertTrue(link(reading, LinkKind.UNIT, "backup.service").isPresent());
    }

    @Test
    void twoStartsAndADropInAreRead() {
        String many = "[Service]\nExecStart=/bin/a\nExecStart=/bin/b\n";
        assertEquals(1, found(ConfReading.read(ConfKind.SYSTEMD, "/etc/systemd/system/x.service", many),
                Kind.MANY_EXECSTART).size());
        String dropIn = "[Service]\nExecStart=\nExecStart=/bin/b\n";
        ConfReading reading = ConfReading.read(ConfKind.SYSTEMD,
                "/etc/systemd/system/nginx.service.d/override.conf", dropIn);
        assertTrue(found(reading, Kind.MANY_EXECSTART).isEmpty());
        assertEquals(DoorKind.CHANGES, reading.doors().get(0).kind());
        assertEquals("nginx.service", reading.doors().get(0).label());
    }

    static final String SSHD = """
            Include /etc/ssh/sshd_config.d/*.conf
            Port 2222
            PermitRootLogin yes
            PasswordAuthentication yes
            permitrootlogin no
            PubkeyAuthentication yes
            AllowUsers deploy admin@10.0.0.*

            Match User backup
                ForceCommand /usr/local/bin/backup-only
                Port 2223
            """;

    @Test
    void sshdKeepsTheFirstValueAndRefusesSomeKeysInAMatch() {
        ConfReading reading = ConfReading.read(ConfKind.SSHD, "/etc/ssh/sshd_config", SSHD);
        Finding first = found(reading, Kind.FIRST_WINS).get(0);
        assertEquals(5, first.line());
        assertEquals("yes", first.other());
        assertEquals(3, first.otherLine());
        assertTrue(first.fix().change().apply(SSHD).contains("\n#permitrootlogin no\n"));

        assertEquals(1, found(reading, Kind.ROOT_LOGIN).size());
        assertEquals(1, found(reading, Kind.PASSWORDS_ON).size());
        Finding match = found(reading, Kind.NOT_IN_MATCH).get(0);
        assertEquals(11, match.line());
        String moved = match.fix().change().apply(SSHD);
        assertTrue(moved.indexOf("Port 2223") < moved.indexOf("Match User backup"));

        assertEquals(List.of("tcp:*:2222"), reading.doors().get(0).ports());
        assertTrue(link(reading, LinkKind.ACCOUNT, "deploy").isPresent());
        assertTrue(link(reading, LinkKind.ACCOUNT, "admin").isPresent());
        assertTrue(link(reading, LinkKind.PROGRAM, "/usr/local/bin/backup-only").isPresent());
        assertTrue(reading.verbs().contains("lets root in"));
    }

    static final String KEY_A = "gH" + "kz7Qd1yXbq3n0mV4c8tLr2pW6sJ9eUaF5oYiN1xTk=";
    static final String KEY_B = "mQ" + "2v8LdP0sXr7cN4bW1tYk9eJ3uHaG6oZiF5yTq0xRw=";

    static final String WG = """
            [Interface]
            Address = 10.8.0.1/24
            ListenPort = 51820
            PrivateKey = %s
            SaveConfig = true

            # laptop
            [Peer]
            PublicKey = %s
            AllowedIPs = 10.8.0.2/32

            [Peer]
            # Name = phone
            PublicKey = %s
            AllowedIPs = 10.8.0.2/32, 0.0.0.0/0
            Endpoint = vpn.example.org:51820
            """.formatted(KEY_A, KEY_B, KEY_A);

    @Test
    void aWireguardInterfaceIsReadPeerByPeer() {
        ConfReading reading = ConfReading.read(ConfKind.WIREGUARD, "/etc/wireguard/wg0.conf", WG);
        assertEquals(List.of("udp:*:51820"), reading.doors().get(0).ports());
        assertEquals("wg0", reading.doors().get(0).label());
        assertTrue(reading.links().stream().anyMatch(l -> l.kind() == LinkKind.PEER && l.note().equals("laptop")));
        assertTrue(reading.links().stream().anyMatch(l -> l.kind() == LinkKind.PEER && l.note().equals("phone")));
        Finding overlap = found(reading, Kind.OVERLAP).get(0);
        assertEquals("laptop", overlap.other());
        assertEquals(1, found(reading, Kind.ALL_TRAFFIC).size());
        assertEquals(1, found(reading, Kind.SAVE_CONFIG).size());
        assertTrue(found(reading, Kind.NO_PRIVATE_KEY).isEmpty());
        assertTrue(reading.secrets().stream().anyMatch(s -> s.kind().equals("private key")));
        assertTrue(link(reading, LinkKind.ADDRESS, "vpn.example.org:51820").isPresent());
    }

    static final String ENV = """
            # app
            DATABASE_URL=postgres://shop:s3cret@db.internal/shop
            REDIS_HOST=127.0.0.1
            REDIS_PORT=6379
            UPLOAD_DIR=/srv/shop/uploads
            APP_NAME=My Shop
            API_TOKEN=abc123def456
            REDIS_PORT=6380
            bad-name=1
            """;

    @Test
    void anEnvFileSaysWhereItsValuesLead() {
        ConfReading reading = ConfReading.read(ConfKind.ENV, "/srv/shop/.env", ENV);
        assertTrue(link(reading, LinkKind.ADDRESS, "db.internal:5432").isPresent());
        assertTrue(link(reading, LinkKind.ADDRESS, "127.0.0.1:6380").isPresent());
        assertTrue(link(reading, LinkKind.FOLDER, "/srv/shop/uploads").isPresent());
        Finding twice = found(reading, Kind.TWICE).get(0);
        assertEquals(4, twice.line());
        assertEquals(8, twice.otherLine());
        Finding spaces = found(reading, Kind.SPACES).get(0);
        assertTrue(spaces.fix().change().apply(ENV).contains("APP_NAME=\"My Shop\""));
        assertEquals(1, found(reading, Kind.BAD_NAME).size());
        assertTrue(reading.secrets().size() >= 2, "the URL password and the token");
        assertNotNull(found(reading, Kind.SECRET).get(0));
    }

    @Test
    void windowsLineEndingsAreSaidAndUndone() {
        ConfReading reading = ConfReading.read(ConfKind.SYSTEMD, "/etc/systemd/system/x.service",
                "[Service]\r\nExecStart=/bin/true\r\n");
        Finding crlf = found(reading, Kind.CRLF).get(0);
        assertFalse(crlf.fix().change().apply("a\r\nb").contains("\r"));
    }

    @Test
    void completionKnowsKeysValuesAndSections() {
        assertTrue(ConfWords.complete(ConfKind.SYSTEMD, "[Service]\nRest", 14).stream()
                .anyMatch(i -> i.label().equals("Restart")));
        assertTrue(ConfWords.complete(ConfKind.SYSTEMD, "[Service]\nRestart=on", 20).stream()
                .anyMatch(i -> i.label().equals("on-failure")));
        assertTrue(ConfWords.complete(ConfKind.SYSTEMD, "[Se", 3).stream()
                .anyMatch(i -> i.label().equals("[Service]")));
        assertTrue(ConfWords.complete(ConfKind.NGINX, "server {\n    proxy_p", 20).stream()
                .anyMatch(i -> i.label().equals("proxy_pass")));
        assertTrue(ConfWords.complete(ConfKind.SSHD, "PermitRootLogin pro", 19).stream()
                .anyMatch(i -> i.label().equals("prohibit-password")));
    }
}
