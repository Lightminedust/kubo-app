package com.kubo.conf;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The kinds of configuration file Kubo reads for what they mean, told apart by where the file is, its name, and
 * what its text looks like. Each has its own grammar, its own way of deciding which line wins, and its own program
 * that tests it and takes it.
 */
public enum ConfKind {

    /** An nginx file: blocks in braces, directives ending in a semicolon. */
    NGINX("nginx"),
    /** A systemd unit, or a drop-in that changes one: sections and Key=value lines. */
    SYSTEMD("systemd"),
    /** The SSH server's settings: Key value lines, the first value read wins, Match blocks at the end. */
    SSHD("sshd"),
    /** A WireGuard interface: [Interface] and one [Peer] per machine it talks to. */
    WIREGUARD("wireguard"),
    /** Variables handed to a program: KEY=value lines. */
    ENV("env"),
    /** Any other file of sections and keys: php.ini, my.cnf, a program's .conf. */
    GENERIC("conf");

    private final String word;

    ConfKind(String word) {
        this.word = word;
    }

    /** The short name shown on the file's pill. */
    public String word() {
        return word;
    }

    private static final Pattern NGINX_TEXT = Pattern.compile(
            "(?m)^\\s*(server|location|upstream|http|events)\\b[^\\n{;]*\\{|^\\s*(listen|server_name|proxy_pass|root)\\s+[^\\n]*;");
    private static final Pattern UNIT_TEXT = Pattern.compile("(?m)^\\s*\\[(Unit|Service|Install|Timer|Socket|Mount|Path)]");
    private static final Pattern WG_TEXT = Pattern.compile("(?m)^\\s*\\[Interface]");
    private static final Pattern SSHD_TEXT = Pattern.compile(
            "(?mi)^\\s*(PermitRootLogin|PasswordAuthentication|PubkeyAuthentication|AuthorizedKeysFile|ChallengeResponseAuthentication|KbdInteractiveAuthentication|UsePAM|Subsystem)\\s");
    private static final Pattern ENV_TEXT = Pattern.compile("(?m)^\\s*(export\\s+)?[A-Za-z_][A-Za-z0-9_]*=");
    private static final Pattern INI_TEXT = Pattern.compile("(?m)^\\s*(\\[[^\\]\\n]+]|[A-Za-z_][\\w.-]*\\s*[=:])");

    /**
     * The kind of a file, from its path and its text; empty for a file that is not a configuration Kubo reads,
     * such as a script, a document or data.
     */
    public static Optional<ConfKind> of(String path, String text) {
        String p = path == null ? "" : path.replace('\\', '/');
        String name = p.substring(p.lastIndexOf('/') + 1);
        String lower = name.toLowerCase(Locale.ROOT);
        String body = text == null ? "" : text.length() > 20_000 ? text.substring(0, 20_000) : text;
        if (lower.endsWith(".sh") || lower.endsWith(".bash") || body.startsWith("#!")) {
            return Optional.empty();
        }
        if (lower.matches(".*\\.(service|socket|timer|mount|automount|path|target|slice|scope)$")) {
            return Optional.of(SYSTEMD);
        }
        if (p.matches(".*/systemd/[^/]*/[^/]+\\.[a-z]+\\.d/[^/]+\\.conf$")
                || p.contains("/systemd/") && lower.endsWith(".conf") && UNIT_TEXT.matcher(body).find()) {
            return Optional.of(SYSTEMD);
        }
        if (lower.equals("sshd_config") || p.matches(".*/ssh/sshd_config\\.d/[^/]+\\.conf$")) {
            return Optional.of(SSHD);
        }
        if (p.contains("/wireguard/") && lower.endsWith(".conf") || WG_TEXT.matcher(body).find()
                && body.contains("PrivateKey")) {
            return Optional.of(WIREGUARD);
        }
        boolean nginxPlace = p.contains("/nginx/") || p.contains("/openresty/") || lower.equals("nginx.conf");
        boolean nginxText = NGINX_TEXT.matcher(body).find() && !UNIT_TEXT.matcher(body).find();
        if (nginxPlace || nginxText && (lower.endsWith(".conf") || lower.endsWith(".vhost") || !lower.contains("."))) {
            return Optional.of(NGINX);
        }
        if (lower.equals(".env") || lower.startsWith(".env.") || lower.endsWith(".env")
                || p.startsWith("/etc/default/") && ENV_TEXT.matcher(body).find()) {
            return Optional.of(ENV);
        }
        if (lower.endsWith(".service.conf") || UNIT_TEXT.matcher(body).find() && lower.endsWith(".conf")) {
            return Optional.of(SYSTEMD);
        }
        if (lower.matches(".*\\.(ini|cnf|cfg|conf|properties|toml)$") && INI_TEXT.matcher(body).find()
                && !SSHD_TEXT.matcher(body).find()) {
            return Optional.of(GENERIC);
        }
        if (lower.endsWith(".conf") && SSHD_TEXT.matcher(body).find()) {
            return Optional.of(SSHD);
        }
        return Optional.empty();
    }
}
