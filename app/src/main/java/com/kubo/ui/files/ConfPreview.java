package com.kubo.ui.files;

import com.kubo.conf.ConfApply;
import com.kubo.conf.ConfCheck;
import com.kubo.conf.ConfKind;
import com.kubo.conf.ConfReading;
import com.kubo.model.files.FileText;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Renders the configuration workbench on sample files to PNG files, without a server. What the server would say is
 * written as its answer and read by the same code as a real one.
 * Run it with: gradlew previewConf
 */
public final class ConfPreview {

    private static final long NOW = Instant.parse("2026-12-10T14:00:00Z").getEpochSecond();

    /** Made up, and put together here so no scanner takes them for leaks. */
    private static final String PRIVATE = "gH" + "Pq0mZ3kT7wXy1Lr8sVb2Nc4Fd6Gh9Jk0Ml1Qn3Rt5U=";
    private static final String LAPTOP = "gH" + "7a1Xc9Vb3Nm5Lk8Jh2Gf4Ds6Aq0Wz1Ex3Rc5Tv7Y=";
    private static final String PHONE = "gH" + "Ku2Lo4Pi6Uy8Tr0Ee1Ww3Qq5Aa7Ss9Dd1Ff3Gg5H=";
    private static final String OFFICE = "gH" + "Zx9Cv7Bn5Mm3Ll1Kk0Jj2Hh4Gg6Ff8Dd0Ss2Aa4Q=";
    private static final String TOKEN = "sk" + "_live_" + "FAKE51Hc0nfPr3v13wN0tR34l00";
    private static final String DB_PASSWORD = "Fake" + "Pw" + "9x2!";

    private ConfPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                nginx(output, "conf-nginx", 1365, 735, 0, 22);
                nginx(output, "conf-nginx-small", 1100, 640, 0, 22);
                nginx(output, "conf-nginx-live", 1365, 735, 1, 31);
                nginx(output, "conf-nginx-live-small", 1100, 640, 1, 31);
                nginx(output, "conf-nginx-blocks", 1365, 735, 2, 31);
                nginx(output, "conf-nginx-versions", 1365, 735, 3, 31);
                nginx(output, "conf-nginx-refused", 1365, 735, 4, 31);
                nginx(output, "conf-nginx-complete", 1365, 735, 5, 31);
                unit(output, "conf-unit", 1365, 735, 0);
                unit(output, "conf-unit-live", 1365, 735, 1);
                sshd(output, "conf-sshd", 1365, 735, 0);
                sshd(output, "conf-sshd-live", 1365, 735, 1);
                wireguard(output, "conf-wg", 1365, 735, 0);
                wireguard(output, "conf-wg-live", 1365, 735, 1);
                env(output, "conf-env", 1365, 735, 0);
                env(output, "conf-env-live", 1365, 735, 1);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    // nginx

    static final String SITE = """
            # shop: the front and its API
            upstream shop_api {
                server 127.0.0.1:8081;
                server 127.0.0.1:8082 backup;
            }

            server {
                listen 80;
                listen [::]:80;
                server_name shop.example.com www.shop.example.com;
                return 301 https://$host$request_uri;
            }

            server {
                listen 443 ssl;
                http2 on;
                server_name shop.example.com www.shop.example.com;

                ssl_certificate /etc/letsencrypt/live/shop.example.com/fullchain.pem;
                ssl_certificate_key /etc/letsencrypt/live/shop.example.com/privkey.pem;
                ssl_protocols TLSv1 TLSv1.2 TLSv1.3;

                root /var/www/shop/public;
                add_header X-Frame-Options DENY;

                location / {
                    try_files $uri $uri/ /index.html;
                }

                location /api/ {
                    proxy_pass http://shop_api;
                    proxy_set_header Host $host;
                }

                location /ws/ {
                    proxy_pass http://127.0.0.1:3001;
                    add_header Cache-Control no-store;
                }

                location /media/ {
                    alias /srv/shop/media/;
                    autoindex on;
                }

                access_log /var/log/nginx/shop.access.log;
                include snippets/shop-cache.conf;
            }
            """;

    /**
     * @param step 0 reading, 1 live, 2 blocks, 3 versions, 4 an apply refused, 5 proposals while typing
     */
    private static void nginx(Path output, String name, double width, double height, int step, int caretLine)
            throws IOException {
        String path = "/etc/nginx/sites-available/shop.example.com";
        String text = SITE;
        String typed = switch (step) {
            case 3 -> SITE.replace("    autoindex on;\n", "    autoindex off;\n")
                    .replace("TLSv1 TLSv1.2", "TLSv1.2");
            case 4 -> SITE.replace("proxy_pass http://127.0.0.1:3001;", "proxy_pass http://127.0.0.1:3001");
            case 5 -> SITE.replace("        proxy_set_header Host $host;\n",
                    "        proxy_set_header Host $host;\n        proxy_\n");
            default -> SITE;
        };
        FileEditor editor = open(path, text, width, height);
        if (!typed.equals(text)) {
            editor.type(typed);
        }
        ConfReading reading = ConfReading.read(ConfKind.NGINX, path, typed);
        String answer = String.join("\n",
                "@@file", "root yes", "now " + NOW, "systemd yes",
                "stat 644 root root " + (NOW - 3600 * 2 + 120), "real " + path, "w yes",
                paths(reading, Map.of("/srv/shop/media", "-", "shop-cache", "f")),
                "@@reach", "as www-data", "ok /var/www/shop/public",
                "@@listen",
                "tcp   LISTEN 0      511          0.0.0.0:80        0.0.0.0:*    users:((\"nginx\",pid=812,fd=6))",
                "tcp   LISTEN 0      511          0.0.0.0:443       0.0.0.0:*    users:((\"nginx\",pid=812,fd=7))",
                "tcp   LISTEN 0      511             [::]:80           [::]:*    users:((\"nginx\",pid=812,fd=8))",
                "tcp   LISTEN 0      4096       127.0.0.1:8081      0.0.0.0:*    users:((\"node\",pid=1290,fd=21))",
                "tcp   LISTEN 0      128          0.0.0.0:22        0.0.0.0:*    users:((\"sshd\",pid=640,fd=3))",
                "@@certs",
                "end\t/etc/letsencrypt/live/shop.example.com/fullchain.pem\t" + (NOW + 9 * 86400 + 3000),
                "names\t/etc/letsencrypt/live/shop.example.com/fullchain.pem\tDNS:shop.example.com, "
                        + "DNS:www.shop.example.com",
                "match\t/etc/letsencrypt/live/shop.example.com/fullchain.pem\tyes",
                "@@engine", "there yes", "running yes", "enabled /etc/nginx/sites-enabled/shop.example.com",
                "loaded " + (NOW - 3600 * 5), "status 0",
                "test nginx: [warn] conflicting server name \"www.shop.example.com\" on 0.0.0.0:80, ignored",
                "test nginx: the configuration file /etc/nginx/nginx.conf syntax is ok",
                "test nginx: configuration file /etc/nginx/nginx.conf test is successful",
                "@@dump",
                "# configuration file /etc/nginx/nginx.conf:",
                "http {", "    include /etc/nginx/sites-enabled/*;", "}",
                "# configuration file /etc/nginx/sites-enabled/old-shop:",
                "server {", "    listen 80;", "    server_name www.shop.example.com;", "    root /var/www/old;", "}",
                "@@end");
        ConfCheck.Result check = ConfCheck.parse(reading, answer);
        editor.settleConf(check, step >= 4 ? (step == 4 ? 1 : 0) : step, caretLine);
        ConfPanel panel = editor.confPanel();
        if (step == 2) {
            panel.openBlock("websocket");
        } else if (step == 3) {
            panel.addVersion("applied", SITE.replace("TLSv1 TLSv1.2", "TLSv1.2"), 0);
            panel.showTab(3);
        } else if (step == 4) {
            panel.showOutcome(ConfApply.parse(String.join("\n", "@@test", "status 1",
                    "nginx: [emerg] unexpected \"}\" in " + path + ":37",
                    "nginx: configuration file /etc/nginx/nginx.conf test failed", "@@end")), true);
        } else if (step == 5) {
            editor.proposeAt(typed.indexOf("proxy_\n") + 6);
        }
        shoot(editor, output, name);
    }

    // systemd

    static final String UNIT = """
            [Unit]
            Description=Shop API
            After=network-online.target postgresql.service
            Wants=network-online.target

            [Service]
            Type=simple
            User=shop
            WorkingDirectory=/srv/shop/api
            EnvironmentFile=/srv/shop/.env
            Environment=STRIPE_KEY=%s
            ExecStartPre=/srv/shop/api/migrate.sh
            ExecStart=/usr/bin/node /srv/shop/api/server.js
            ExecReload=/bin/kill -HUP $MAINPID

            [Install]
            WantedBy=multi-user.target
            """.formatted(TOKEN);

    private static void unit(Path output, String name, double width, double height, int tab) throws IOException {
        String path = "/etc/systemd/system/shop-api.service";
        FileEditor editor = open(path, UNIT, width, height);
        ConfReading reading = ConfReading.read(ConfKind.SYSTEMD, path, UNIT);
        String answer = String.join("\n",
                "@@file", "root yes", "now " + NOW, "systemd yes",
                "stat 644 root root " + (NOW - 1800), "real " + path, "w yes",
                paths(reading, Map.of()),
                "@@reach", "as shop", "ok /srv/shop/api", "ok /srv/shop/.env", "ok /srv/shop/api/migrate.sh",
                "@@listen",
                "tcp   LISTEN 0      4096       127.0.0.1:8081      0.0.0.0:*    users:((\"node\",pid=1290,fd=21))",
                "@@accounts", "u shop",
                "@@programs", "node\t/usr/bin/node",
                "@@units",
                "@ network-online.target", "LoadState=loaded", "ActiveState=active", "SubState=active",
                "@ postgresql.service", "LoadState=loaded", "ActiveState=active", "SubState=exited",
                "@ shop-api.service", "LoadState=loaded", "ActiveState=active", "SubState=running",
                "UnitFileState=enabled", "NeedDaemonReload=yes", "since=" + (NOW - 3600 * 26),
                "@@engine", "there yes", "running yes", "link enabled", "status 0",
                "journal Dec 10 13:58:02 web node[1290]: GET /api/cart 200 14ms",
                "journal Dec 10 13:58:40 web node[1290]: GET /api/products 200 31ms",
                "journal Dec 10 13:59:12 web node[1290]: POST /api/checkout 502 upstream payment timeout",
                "@@end");
        editor.settleConf(ConfCheck.parse(reading, answer), tab, 11);
        shoot(editor, output, name);
    }

    // sshd

    static final String SSHD = """
            # Kubo: the way in
            Include /etc/ssh/sshd_config.d/*.conf

            Port 22
            PermitRootLogin yes
            PasswordAuthentication yes
            PubkeyAuthentication yes
            AllowUsers alice
            X11Forwarding no
            ClientAliveInterval 300

            Subsystem sftp /usr/lib/openssh/sftp-server

            Match User alice
                PasswordAuthentication no
                AllowTcpForwarding no
            """;

    private static void sshd(Path output, String name, double width, double height, int tab) throws IOException {
        String path = "/etc/ssh/sshd_config";
        FileEditor editor = open(path, SSHD, width, height);
        ConfReading reading = ConfReading.read(ConfKind.SSHD, path, SSHD);
        String answer = String.join("\n",
                "@@file", "root yes", "now " + NOW, "systemd yes",
                "stat 644 root root " + (NOW - 600), "real " + path, "w yes",
                paths(reading, Map.of("sshd_config.d", "g1")),
                "@@listen",
                "tcp   LISTEN 0      128          0.0.0.0:22        0.0.0.0:*    users:((\"sshd\",pid=640,fd=3))",
                "tcp   LISTEN 0      128             [::]:22           [::]:*    users:((\"sshd\",pid=640,fd=4))",
                "@@accounts", "u alice",
                "@@engine", "there yes", "running yes", "status 0",
                "dropin /etc/ssh/sshd_config.d/50-cloud-init.conf:PasswordAuthentication no",
                "addr 203.0.113.7", "groups deploy sudo",
                "session port 22", "session permitrootlogin yes", "session passwordauthentication yes",
                "session pubkeyauthentication yes", "session allowusers alice",
                "session authenticationmethods any",
                "effective port 22", "effective permitrootlogin yes", "effective passwordauthentication no",
                "effective pubkeyauthentication yes", "effective x11forwarding no",
                "effective clientaliveinterval 300",
                "@@end");
        editor.settleConf(ConfCheck.parse(reading, answer), tab, 5);
        shoot(editor, output, name);
    }

    // WireGuard

    static final String WG = String.join("\n",
            "[Interface]",
            "Address = 10.8.0.1/24",
            "ListenPort = 51820",
            "PrivateKey = " + PRIVATE,
            "SaveConfig = true",
            "PostUp = iptables -t nat -A POSTROUTING -o eth0 -j MASQUERADE",
            "PostDown = iptables -t nat -D POSTROUTING -o eth0 -j MASQUERADE",
            "",
            "# laptop",
            "[Peer]",
            "PublicKey = " + LAPTOP,
            "AllowedIPs = 10.8.0.2/32",
            "",
            "# phone",
            "[Peer]",
            "PublicKey = " + PHONE,
            "AllowedIPs = 10.8.0.3/32",
            "",
            "# office",
            "[Peer]",
            "PublicKey = " + OFFICE,
            "Endpoint = office.example.com:51820",
            "AllowedIPs = 10.8.0.0/24, 192.168.10.0/24",
            "PersistentKeepalive = 25",
            "");

    private static void wireguard(Path output, String name, double width, double height, int tab)
            throws IOException {
        String path = "/etc/wireguard/wg0.conf";
        FileEditor editor = open(path, WG, width, height);
        ConfReading reading = ConfReading.read(ConfKind.WIREGUARD, path, WG);
        String answer = String.join("\n",
                "@@file", "root yes", "now " + NOW, "systemd yes",
                "stat 600 root root " + (NOW - 86400 * 3), "real " + path, "w yes",
                paths(reading, Map.of()),
                "@@listen", "udp   UNCONN 0      0            0.0.0.0:51820     0.0.0.0:*",
                "@@programs", "iptables\t/usr/sbin/iptables",
                "@@engine", "there yes", "running yes", "link enabled", "status 0",
                "peer " + LAPTOP + "\t198.51.100.23:40112\t" + (NOW - 40) + "\t48211904\t3221225",
                "peer " + PHONE + "\t(none)\t0\t0\t0",
                "peer " + OFFICE + "\t203.0.113.50:51820\t" + (NOW - 3600 * 2) + "\t912384\t1203912",
                "@@end");
        editor.settleConf(ConfCheck.parse(reading, answer), tab, 11);
        shoot(editor, output, name);
    }

    // An app's variables

    static final String ENV = String.join("\n",
            "# shop api",
            "APP_ENV=production",
            "PORT=8081",
            "DATABASE_URL=postgres://shop:" + DB_PASSWORD + "@127.0.0.1:5432/shop",
            "REDIS_URL=redis://127.0.0.1:6379/0",
            "UPLOAD_DIR=/srv/shop/uploads",
            "LOG_FILE=/var/log/shop/api.log",
            "SMTP_HOST=mail.example.com",
            "SMTP_PORT=587",
            "STRIPE_KEY=" + TOKEN,
            "SHOP NAME=The Shop",
            "PORT=8082",
            "");

    private static void env(Path output, String name, double width, double height, int tab) throws IOException {
        String path = "/srv/shop/.env";
        FileEditor editor = open(path, ENV, width, height);
        ConfReading reading = ConfReading.read(ConfKind.ENV, path, ENV);
        String answer = String.join("\n",
                "@@file", "root no", "now " + NOW, "systemd yes",
                "stat 640 shop shop " + (NOW - 900), "real " + path, "w yes",
                paths(reading, Map.of("/srv/shop/uploads", "-")),
                "@@listen",
                "tcp   LISTEN 0      4096       127.0.0.1:8081      0.0.0.0:*    users:((\"node\",pid=1290,fd=21))",
                "tcp   LISTEN 0      244        127.0.0.1:5432      0.0.0.0:*    users:((\"postgres\",pid=702,fd=5))",
                "@@readers", "unit\tshop-api.service\tactive\t" + (NOW - 3600 * 26),
                "@@engine", "container /shop-worker\trunning\t2026-12-09T08:12:44.123Z",
                "@@end");
        editor.settleConf(ConfCheck.parse(reading, answer), tab, 4);
        shoot(editor, output, name);
    }

    // Pieces

    private static FileEditor open(String path, String text, double width, double height) {
        FileEditor editor = new FileEditor(null, path);
        Scene scene = new Scene(Scenery.behind(editor), width, height, Color.web("#050508"));
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        editor.show(new FileText(path, text, "1796900000.123456789:2048:393221", false, "", ""));
        return editor;
    }

    /** The paths the file names, as the server would say them: there by their kind, unless told otherwise. */
    private static String paths(ConfReading reading, Map<String, String> told) {
        StringBuilder out = new StringBuilder("@@paths");
        for (ConfReading.Link link : reading.links()) {
            String value = link.value();
            String seen = switch (link.kind()) {
                case FOLDER -> "d";
                case SOCKET -> "s";
                case INCLUDE -> value.contains("*") ? "g2" : "f";
                case PATH, CERT, KEY, LOG -> "f";
                case PROGRAM -> value.startsWith("/") ? "f" : null;
                default -> null;
            };
            for (Map.Entry<String, String> entry : told.entrySet()) {
                if (value.contains(entry.getKey())) {
                    seen = entry.getValue();
                }
            }
            if (seen != null) {
                out.append('\n').append(seen).append(' ').append(value.startsWith("unix:") ? value.substring(5)
                        : value);
            }
        }
        return out.toString();
    }

    private static void shoot(FileEditor editor, Path output, String name) throws IOException {
        editor.paintScript();
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
        editor.paintScript();
        WritableImage image = editor.getScene().snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        editor.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }
}
