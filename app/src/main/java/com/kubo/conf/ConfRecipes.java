package com.kubo.conf;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Blocks a configuration often needs, written right for its program: a few fields, and the lines come out in the
 * file's own syntax, put where that program reads them (inside the block under the caret, in their section, at the
 * top where sshd keeps the first value, at the end where a Match must go).
 */
public final class ConfRecipes {

    private ConfRecipes() {
    }

    /** Where a block goes. */
    public enum Place { CARET, TOP, END, SECTION }

    /** One thing a block asks. */
    public record Field(String key, String label, String value) {
    }

    /**
     * A block.
     *
     * @param section for {@link Place#SECTION}, the section it belongs to
     * @param risky   true for a block that may close a door, Kubo's own included: said before it goes in
     */
    public record Recipe(String id, String title, Place place, String section, boolean risky, List<Field> fields,
                         Function<Map<String, String>, String> build) {

        public String text(Map<String, String> given) {
            Map<String, String> values = new LinkedHashMap<>();
            for (Field field : fields) {
                String value = given == null ? null : given.get(field.key());
                values.put(field.key(), value == null || value.isBlank() ? field.value() : value.strip());
            }
            return build.apply(values);
        }

        public String text() {
            return text(Map.of());
        }
    }

    public static List<Recipe> all(ConfKind kind, String fileName) {
        String base = fileName == null || fileName.isBlank() ? "app"
                : fileName.replaceAll("\\.[A-Za-z0-9]+$", "").replaceAll("[^A-Za-z0-9_-]", "-");
        return switch (kind) {
            case NGINX -> nginx(base);
            case SYSTEMD -> systemd(base, fileName == null ? "" : fileName);
            case SSHD -> sshd();
            case WIREGUARD -> wireguard();
            case ENV -> env();
            case GENERIC -> List.of();
        };
    }

    public static Recipe find(ConfKind kind, String fileName, String id) {
        for (Recipe recipe : all(kind, fileName)) {
            if (recipe.id().equals(id)) {
                return recipe;
            }
        }
        return null;
    }

    private static List<Recipe> nginx(String base) {
        String domain = base.contains(".") ? base : "example.com";
        List<Recipe> out = new ArrayList<>();
        out.add(new Recipe("proxy", "reverse proxy site", Place.END, "", false,
                List.of(new Field("domain", "domain", domain), new Field("port", "port of the app", "3000")),
                v -> """
                        server {
                            listen 80;
                            listen [::]:80;
                            server_name %s;

                            location / {
                                proxy_pass http://127.0.0.1:%s;
                                proxy_set_header Host $host;
                                proxy_set_header X-Real-IP $remote_addr;
                                proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
                                proxy_set_header X-Forwarded-Proto $scheme;
                            }
                        }
                        """.formatted(v.get("domain"), v.get("port"))));
        out.add(new Recipe("https", "http to https", Place.END, "", false,
                List.of(new Field("domain", "domain", domain)),
                v -> """
                        server {
                            listen 80;
                            listen [::]:80;
                            server_name %s;
                            return 301 https://$host$request_uri;
                        }
                        """.formatted(v.get("domain"))));
        out.add(new Recipe("static", "static site", Place.END, "", false,
                List.of(new Field("domain", "domain", domain), new Field("root", "folder", "/var/www/" + base)),
                v -> """
                        server {
                            listen 80;
                            listen [::]:80;
                            server_name %s;
                            root %s;
                            index index.html;

                            location / {
                                try_files $uri $uri/ =404;
                            }
                        }
                        """.formatted(v.get("domain"), v.get("root"))));
        out.add(new Recipe("websocket", "WebSocket", Place.CARET, "", false,
                List.of(new Field("path", "path", "/ws"), new Field("port", "port of the app", "3000")),
                v -> """
                        location %s {
                            proxy_pass http://127.0.0.1:%s;
                            proxy_http_version 1.1;
                            proxy_set_header Upgrade $http_upgrade;
                            proxy_set_header Connection "upgrade";
                            proxy_set_header Host $host;
                            proxy_read_timeout 3600s;
                        }
                        """.formatted(v.get("path"), v.get("port"))));
        out.add(new Recipe("headers", "security headers", Place.CARET, "", false, List.of(),
                v -> """
                        add_header Strict-Transport-Security "max-age=31536000" always;
                        add_header X-Content-Type-Options "nosniff" always;
                        add_header X-Frame-Options "SAMEORIGIN" always;
                        add_header Referrer-Policy "strict-origin-when-cross-origin" always;
                        """));
        out.add(new Recipe("zone", "request limit zone", Place.TOP, "", false,
                List.of(new Field("zone", "zone name", base.replace('-', '_')), new Field("rate", "per second", "10")),
                v -> "limit_req_zone $binary_remote_addr zone=%s:10m rate=%sr/s;\n"
                        .formatted(v.get("zone"), v.get("rate"))));
        out.add(new Recipe("limit", "request limit", Place.CARET, "", false,
                List.of(new Field("zone", "zone name", base.replace('-', '_')), new Field("burst", "burst", "20")),
                v -> "limit_req zone=%s burst=%s nodelay;\n".formatted(v.get("zone"), v.get("burst"))));
        out.add(new Recipe("php", "PHP-FPM", Place.CARET, "", false,
                List.of(new Field("socket", "socket", "/run/php/php8.2-fpm.sock")),
                v -> """
                        location ~ \\.php$ {
                            include snippets/fastcgi-php.conf;
                            fastcgi_pass unix:%s;
                        }
                        """.formatted(v.get("socket"))));
        out.add(new Recipe("dotfiles", "hide dot files", Place.CARET, "", false, List.of(),
                v -> """
                        location ~ /\\.(?!well-known) {
                            deny all;
                        }
                        """));
        out.add(new Recipe("upload", "upload size", Place.CARET, "", false,
                List.of(new Field("size", "largest upload", "50m")),
                v -> "client_max_body_size %s;\n".formatted(v.get("size"))));
        out.add(new Recipe("password", "ask a password", Place.CARET, "", false,
                List.of(new Field("file", "password file", "/etc/nginx/.htpasswd")),
                v -> "auth_basic \"Restricted\";\nauth_basic_user_file %s;\n".formatted(v.get("file"))));
        return out;
    }

    private static List<Recipe> systemd(String base, String fileName) {
        List<Recipe> out = new ArrayList<>();
        if (!fileName.endsWith(".timer")) {
            out.add(new Recipe("service", "a service", Place.END, "", false,
                    List.of(new Field("description", "what it is", base),
                            new Field("program", "program", "/usr/bin/node /srv/" + base + "/server.js"),
                            new Field("user", "account", base), new Field("folder", "folder", "/srv/" + base)),
                    v -> """
                            [Unit]
                            Description=%s
                            After=network.target

                            [Service]
                            Type=simple
                            User=%s
                            WorkingDirectory=%s
                            ExecStart=%s
                            Restart=on-failure
                            RestartSec=5

                            [Install]
                            WantedBy=multi-user.target
                            """.formatted(v.get("description"), v.get("user"), v.get("folder"), v.get("program"))));
        }
        out.add(new Recipe("timer", "a timer", Place.END, "", false,
                List.of(new Field("description", "what it is", base), new Field("when", "when", "*-*-* 03:00:00")),
                v -> """
                        [Unit]
                        Description=%s

                        [Timer]
                        OnCalendar=%s
                        Persistent=true

                        [Install]
                        WantedBy=timers.target
                        """.formatted(v.get("description"), v.get("when"))));
        out.add(new Recipe("restart", "restart on failure", Place.SECTION, "Service", false,
                List.of(new Field("wait", "wait before restarting", "5")),
                v -> "Restart=on-failure\nRestartSec=%s\n".formatted(v.get("wait"))));
        out.add(new Recipe("envfile", "variables file", Place.SECTION, "Service", false,
                List.of(new Field("file", "variables file", "/srv/" + base + "/.env")),
                v -> "EnvironmentFile=-%s\n".formatted(v.get("file"))));
        out.add(new Recipe("network", "wait for the network", Place.SECTION, "Unit", false, List.of(),
                v -> "After=network-online.target\nWants=network-online.target\n"));
        out.add(new Recipe("harden", "hardening", Place.SECTION, "Service", false, List.of(),
                v -> "NoNewPrivileges=yes\nPrivateTmp=yes\nProtectSystem=full\nProtectHome=read-only\n"));
        out.add(new Recipe("boot", "start at boot", Place.SECTION, "Install", false,
                List.of(new Field("target", "started by", fileName.endsWith(".timer") ? "timers.target"
                        : "multi-user.target")),
                v -> "WantedBy=%s\n".formatted(v.get("target"))));
        return out;
    }

    private static List<Recipe> sshd() {
        List<Recipe> out = new ArrayList<>();
        out.add(new Recipe("keys", "keys only", Place.TOP, "", true, List.of(),
                v -> "PasswordAuthentication no\nKbdInteractiveAuthentication no\nPubkeyAuthentication yes\n"));
        out.add(new Recipe("noroot", "no root sign-in", Place.TOP, "", true, List.of(),
                v -> "PermitRootLogin no\n"));
        out.add(new Recipe("users", "only these users", Place.TOP, "", true,
                List.of(new Field("users", "users", "deploy")),
                v -> "AllowUsers %s\n".formatted(v.get("users"))));
        out.add(new Recipe("idle", "close idle sessions", Place.TOP, "", false,
                List.of(new Field("every", "check the client every", "300")),
                v -> "ClientAliveInterval %s\nClientAliveCountMax 2\n".formatted(v.get("every"))));
        out.add(new Recipe("sftp", "SFTP only for a group", Place.END, "", false,
                List.of(new Field("group", "group", "sftponly"), new Field("folder", "chroot folder", "/srv/sftp/%u")),
                v -> """
                        Match Group %s
                            ChrootDirectory %s
                            ForceCommand internal-sftp
                            AllowTcpForwarding no
                            X11Forwarding no
                        """.formatted(v.get("group"), v.get("folder"))));
        return out;
    }

    private static List<Recipe> wireguard() {
        List<Recipe> out = new ArrayList<>();
        out.add(new Recipe("peer", "a peer", Place.END, "", false,
                List.of(new Field("name", "name", "laptop"), new Field("key", "peer key", ""),
                        new Field("address", "address on the network", "10.8.0.2/32"),
                        new Field("endpoint", "where the peer is", "")),
                v -> "# " + v.get("name") + "\n[Peer]\nPublicKey = " + v.get("key") + "\nAllowedIPs = "
                        + v.get("address") + "\n" + (v.get("endpoint").isEmpty() ? ""
                        : "Endpoint = " + v.get("endpoint") + "\nPersistentKeepalive = 25\n")));
        out.add(new Recipe("nat", "forwarding and NAT", Place.SECTION, "Interface", false,
                List.of(new Field("out", "outward interface", "eth0")),
                v -> ("PostUp = iptables -A FORWARD -i %%i -j ACCEPT; iptables -t nat -A POSTROUTING -o %s -j MASQUERADE\n"
                        + "PostDown = iptables -D FORWARD -i %%i -j ACCEPT; iptables -t nat -D POSTROUTING -o %s -j MASQUERADE\n")
                        .formatted(v.get("out"), v.get("out"))));
        return out;
    }

    private static List<Recipe> env() {
        List<Recipe> out = new ArrayList<>();
        out.add(new Recipe("database", "database URL", Place.END, "", false,
                List.of(new Field("user", "account", "app"), new Field("host", "host", "127.0.0.1"),
                        new Field("name", "database", "app")),
                v -> "DATABASE_URL=postgres://%s@%s:5432/%s\n".formatted(v.get("user"), v.get("host"), v.get("name"))));
        out.add(new Recipe("redis", "Redis", Place.END, "", false,
                List.of(new Field("host", "host", "127.0.0.1"), new Field("port", "port", "6379")),
                v -> "REDIS_HOST=%s\nREDIS_PORT=%s\n".formatted(v.get("host"), v.get("port"))));
        out.add(new Recipe("port", "port of the app", Place.END, "", false,
                List.of(new Field("port", "port", "3000")),
                v -> "PORT=%s\n".formatted(v.get("port"))));
        return out;
    }

    // Placing

    /** Where a block goes in the text: an offset at the start of a line. */
    public static int placeOf(Recipe recipe, ConfKind kind, String text, int caret) {
        return switch (recipe.place()) {
            case END -> text.length();
            case TOP -> top(kind, text);
            case CARET -> {
                int end = text.indexOf('\n', Math.max(0, Math.min(caret, text.length())));
                yield end < 0 ? text.length() : end + 1;
            }
            case SECTION -> {
                int at = sectionEnd(text, recipe.section());
                yield at < 0 ? text.length() : at;
            }
        };
    }

    /** The text with the block put in at a place: indented like the line above for a block under the caret. */
    public static String insert(Recipe recipe, ConfKind kind, String text, int at, String block) {
        String body = block.endsWith("\n") ? block : block + "\n";
        String before = text.substring(0, at);
        String after = text.substring(at);
        boolean crlf = text.contains("\r\n");
        switch (recipe.place()) {
            case END -> {
                String gap = before.isEmpty() ? "" : before.endsWith("\n\n") || before.endsWith("\r\n\r\n") ? ""
                        : before.endsWith("\n") ? "\n" : "\n\n";
                body = gap + body;
            }
            case SECTION -> {
                if (sectionEnd(text, recipe.section()) < 0) {
                    String gap = before.isEmpty() ? "" : before.endsWith("\n\n") ? "" : before.endsWith("\n") ? "\n"
                            : "\n\n";
                    body = gap + "[" + recipe.section() + "]\n" + body;
                } else if (!before.isEmpty() && !before.endsWith("\n")) {
                    body = "\n" + body;
                }
            }
            case CARET -> {
                int lineStart = before.lastIndexOf('\n', Math.max(0, before.length() - 2)) + 1;
                String line = before.substring(lineStart);
                String indent = ConfReading.indentOf(line);
                String trimmed = line.strip();
                if (kind == ConfKind.NGINX && trimmed.endsWith("{")) {
                    indent += indent.contains("\t") ? "\t" : "    ";
                }
                if (!before.isEmpty() && !before.endsWith("\n")) {
                    body = "\n" + body;
                }
                body = indented(body, indent);
            }
            case TOP -> {
            }
        }
        if (crlf) {
            body = body.replace("\r\n", "\n").replace("\n", "\r\n");
        }
        return before + body + after;
    }

    private static String indented(String block, String indent) {
        if (indent.isEmpty()) {
            return block;
        }
        StringBuilder out = new StringBuilder();
        for (String line : block.split("\n", -1)) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(line.isEmpty() ? "" : indent + line);
        }
        return out.toString();
    }

    /** For sshd, where the first value counts: above the first line that sets anything. */
    private static int top(ConfKind kind, String text) {
        int at = 0;
        while (at < text.length()) {
            int end = text.indexOf('\n', at);
            String line = (end < 0 ? text.substring(at) : text.substring(at, end)).strip();
            if (!line.isEmpty() && !line.startsWith("#") && !line.startsWith(";")) {
                return at;
            }
            if (end < 0) {
                return text.length();
            }
            at = end + 1;
        }
        return kind == ConfKind.SSHD ? 0 : text.length();
    }

    /** The start of the line after a section's last line, or -1 when the text has no such section. */
    static int sectionEnd(String text, String section) {
        String[] lines = text.split("\n", -1);
        int offset = 0;
        boolean inside = false;
        int lastEnd = -1;
        for (String raw : lines) {
            String line = raw.strip();
            int next = offset + raw.length() + 1;
            if (line.startsWith("[")) {
                if (inside) {
                    return lastEnd;
                }
                inside = line.equalsIgnoreCase("[" + section + "]");
                if (inside) {
                    lastEnd = Math.min(next, text.length());
                }
            } else if (inside && !line.isEmpty()) {
                lastEnd = Math.min(next, text.length());
            }
            offset = next;
        }
        return inside ? lastEnd : -1;
    }

    /** Every title and label, for the words to translate. */
    public static List<String> words() {
        List<String> out = new ArrayList<>();
        for (ConfKind kind : ConfKind.values()) {
            for (String name : List.of("shop.example.com", "app.service", "app.timer")) {
                for (Recipe recipe : all(kind, name)) {
                    if (!out.contains(recipe.title())) {
                        out.add(recipe.title());
                    }
                    recipe.fields().forEach(field -> {
                        if (!out.contains(field.label())) {
                            out.add(field.label());
                        }
                    });
                }
            }
        }
        return out;
    }
}
