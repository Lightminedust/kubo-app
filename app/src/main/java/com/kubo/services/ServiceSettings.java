package com.kubo.services;

import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.UnitFacts;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a service runs on: where the settings of known programs are, and how each of them checks its own. */
public final class ServiceSettings {

    private static final Map<String, List<String>> KEPT = Map.ofEntries(
            Map.entry("nginx", List.of("/etc/nginx")),
            Map.entry("apache2", List.of("/etc/apache2")),
            Map.entry("httpd", List.of("/etc/httpd")),
            Map.entry("caddy", List.of("/etc/caddy")),
            Map.entry("haproxy", List.of("/etc/haproxy")),
            Map.entry("varnish", List.of("/etc/varnish")),
            Map.entry("mysql", List.of("/etc/mysql", "/etc/my.cnf", "/etc/my.cnf.d")),
            Map.entry("mysqld", List.of("/etc/mysql", "/etc/my.cnf", "/etc/my.cnf.d")),
            Map.entry("mariadb", List.of("/etc/mysql", "/etc/my.cnf", "/etc/my.cnf.d")),
            Map.entry("redis-server", List.of("/etc/redis/redis.conf")),
            Map.entry("redis", List.of("/etc/redis/redis.conf", "/etc/redis.conf")),
            Map.entry("valkey-server", List.of("/etc/valkey/valkey.conf")),
            Map.entry("mongod", List.of("/etc/mongod.conf")),
            Map.entry("memcached", List.of("/etc/memcached.conf")),
            Map.entry("rabbitmq-server", List.of("/etc/rabbitmq")),
            Map.entry("elasticsearch", List.of("/etc/elasticsearch")),
            Map.entry("mosquitto", List.of("/etc/mosquitto")),
            Map.entry("docker", List.of("/etc/docker/daemon.json")),
            Map.entry("containerd", List.of("/etc/containerd/config.toml")),
            Map.entry("ssh", List.of("/etc/ssh/sshd_config", "/etc/ssh/sshd_config.d")),
            Map.entry("sshd", List.of("/etc/ssh/sshd_config", "/etc/ssh/sshd_config.d")),
            Map.entry("fail2ban", List.of("/etc/fail2ban")),
            Map.entry("crowdsec", List.of("/etc/crowdsec")),
            Map.entry("postfix", List.of("/etc/postfix/main.cf", "/etc/postfix/master.cf")),
            Map.entry("dovecot", List.of("/etc/dovecot")),
            Map.entry("rspamd", List.of("/etc/rspamd")),
            Map.entry("named", List.of("/etc/bind", "/etc/named.conf")),
            Map.entry("bind9", List.of("/etc/bind")),
            Map.entry("unbound", List.of("/etc/unbound")),
            Map.entry("dnsmasq", List.of("/etc/dnsmasq.conf", "/etc/dnsmasq.d")),
            Map.entry("squid", List.of("/etc/squid")),
            Map.entry("vsftpd", List.of("/etc/vsftpd.conf")),
            Map.entry("proftpd", List.of("/etc/proftpd")),
            Map.entry("grafana-server", List.of("/etc/grafana")),
            Map.entry("prometheus", List.of("/etc/prometheus")),
            Map.entry("loki", List.of("/etc/loki")),
            Map.entry("telegraf", List.of("/etc/telegraf")),
            Map.entry("supervisor", List.of("/etc/supervisor")),
            Map.entry("supervisord", List.of("/etc/supervisord.conf", "/etc/supervisord.d")),
            Map.entry("rsyslog", List.of("/etc/rsyslog.conf", "/etc/rsyslog.d")),
            Map.entry("systemd-resolved", List.of("/etc/systemd/resolved.conf", "/etc/systemd/resolved.conf.d")));

    /** What the program of a service says of its settings without being started, for those that can. */
    private static final Map<String, String> CHECKS = Map.ofEntries(
            Map.entry("nginx", "nginx -t"),
            Map.entry("apache2", "apache2ctl configtest"),
            Map.entry("httpd", "httpd -t"),
            Map.entry("caddy", "caddy validate --config /etc/caddy/Caddyfile"),
            Map.entry("haproxy", "haproxy -c -q -f /etc/haproxy/haproxy.cfg"),
            Map.entry("ssh", "sshd -t"),
            Map.entry("sshd", "sshd -t"),
            Map.entry("named", "named-checkconf"),
            Map.entry("bind9", "named-checkconf"),
            Map.entry("unbound", "unbound-checkconf"),
            Map.entry("dnsmasq", "dnsmasq --test"),
            Map.entry("dovecot", "doveconf -n"),
            Map.entry("fail2ban", "fail2ban-client -t"),
            Map.entry("squid", "squid -k parse"),
            Map.entry("smbd", "testparm -s"),
            Map.entry("rsyslog", "rsyslogd -N1"),
            Map.entry("prometheus", "promtool check config /etc/prometheus/prometheus.yml"),
            Map.entry("docker", "dockerd --validate"));

    private static final Pattern CODE = Pattern.compile(".*\\.(js|mjs|cjs|ts|py|pyc|rb|php|pl|jar|war|sh|bash|lua|exs?)$");
    /** What a program writes by itself, or that is no file it reads when it starts. */
    private static final Pattern OWN = Pattern.compile("^/(dev|proc|sys|run|tmp|var/(run|log|lib|spool|cache|tmp))/.*"
            + "|.*\\.(pid|sock|socket|log|lock|out|db|sqlite3?|rdb|aof)$");
    /** Those that read their settings again by replacing the processes that work for them, whoever asks. */
    private static final Set<String> WORKERS = Set.of("nginx", "apache2", "httpd");
    /** How long a service may write its own files while it starts, in seconds. */
    private static final int STARTING = 5;
    private static final Pattern VERSION = Pattern.compile("^php([0-9.]+)-fpm$");
    private static final Pattern CLUSTER = Pattern.compile("^postgresql@([0-9.]+)-(.+)$");
    private static final Pattern TUNNEL = Pattern.compile("^wg-quick@(.+)$");

    private ServiceSettings() {
    }

    private static String bare(String unit) {
        return unit.endsWith(".service") ? unit.substring(0, unit.length() - ".service".length()) : unit;
    }

    /** The files and the folders its program reads when it starts, as far as they are known. */
    public static List<String> of(String unit) {
        String name = bare(unit);
        Matcher php = VERSION.matcher(name);
        Matcher cluster = CLUSTER.matcher(name);
        Matcher tunnel = TUNNEL.matcher(name);
        return php.matches() ? List.of("/etc/php/" + php.group(1) + "/fpm")
                : cluster.matches() ? List.of("/etc/postgresql/" + cluster.group(1) + "/" + cluster.group(2))
                : tunnel.matches() ? List.of("/etc/wireguard/" + tunnel.group(1) + ".conf") : KEPT.getOrDefault(name, List.of());
    }

    /** All it reads its settings from, as far as its name and its command say: those of its command first. */
    public static Set<String> reads(String unit, UnitFacts facts) {
        Set<String> settings = new LinkedHashSet<>(facts.reads().stream().filter(file -> !OWN.matcher(file).matches()
                && !CODE.matcher(file).matches()).toList());
        settings.addAll(of(unit));
        return settings;
    }

    /** What its program runs, as far as its command says. */
    public static Set<String> code(UnitFacts facts) {
        return new LinkedHashSet<>(facts.reads().stream().filter(file -> !OWN.matcher(file).matches()
                && CODE.matcher(file).matches()).toList());
    }

    /**
     * What checks its settings before it is started again, null when its program does not know how. A program that is not
     * where it is looked for says nothing of its settings, nor does one too old to be asked.
     */
    public static String check(String unit) {
        String name = bare(unit);
        Matcher php = VERSION.matcher(name);
        String asked = php.matches() ? "php-fpm" + php.group(1) + " -t" : CHECKS.get(name);
        if (asked == null) {
            return null;
        }
        String guard = switch (name) {
            // Debian makes this folder when it starts it: without it there is nothing to be learnt.
            case "ssh", "sshd" -> "[ -d /run/sshd ] || [ ! -e /etc/debian_version ] || exit 0; ";
            case "docker" -> "[ -f /etc/docker/daemon.json ] && dockerd --help 2>&1 | grep -q -- --validate || exit 0; ";
            default -> "";
        };
        return "export LC_ALL=C PATH=\"$PATH:/usr/sbin:/sbin\"; command -v " + asked.split(" ")[0] + " >/dev/null 2>&1 || exit 0; "
                + guard + "timeout 20 " + asked + " >/dev/null";
    }

    private static final Pattern WRONG = Pattern.compile(
            "(?i).*(emerg|error|fatal|invalid|unknown|unrecognized|syntax|not found|no such|bad ).*");
    /** What was in the way of the check, and says nothing of the settings. */
    private static final Pattern IN_THE_WAY = Pattern.compile("(?i).*(permission denied|not permitted|must be (run as )?root"
            + "|address already in use).*");
    /** What a program writes before what it has to say: its name, the time, how serious it is. The file it is about stays. */
    private static final Pattern BEFORE = Pattern.compile("^(?:(?!/etc/)[\\w./-]+(?:\\[\\d+])?: |\\d{4}[-/]\\d{2}[-/]\\d{2}[ T][\\d:.]+ "
            + "|\\[?(?:emerg|error|fatal|alert|crit)]?:? |\\[[A-Z]+] )+", Pattern.CASE_INSENSITIVE);

    /**
     * What the check found wrong, in the words of the program; empty when it found nothing, or when it could not look: it had
     * no time to, or was not allowed.
     *
     * @param code what the check ended with
     */
    public static String wrong(String said, int code) {
        // 255 is what sshd ends with when it finds something wrong.
        if (code <= 0 || code >= 124 && code != 255) {
            return "";
        }
        List<String> lines = said.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        String line = lines.stream().filter(one -> WRONG.matcher(one).matches() && !one.toLowerCase(Locale.ROOT).contains("warn"))
                .findFirst().orElse(lines.isEmpty() ? "" : lines.get(0));
        return IN_THE_WAY.matcher(line).matches() ? "" : BEFORE.matcher(line).replaceFirst("");
    }

    /** A file and a line in it. */
    public record Place(String path, int line) {
    }

    private static final Pattern PLACE = Pattern.compile("(/[\\w./@+-]*[\\w+-])(?::(\\d+)|]?:? line:? (\\d+))?");
    private static final Pattern LINE_FIRST = Pattern.compile("(?i)line (\\d+) (?:of|in) (/[\\w./@+-]*[\\w+-])");

    /** Where the program says the fault is, null when it does not name a file. */
    public static Place place(String wrong) {
        Matcher first = LINE_FIRST.matcher(wrong);
        if (first.find()) {
            return new Place(first.group(2), Integer.parseInt(first.group(1)));
        }
        Matcher place = PLACE.matcher(wrong);
        if (!place.find()) {
            return null;
        }
        String line = place.group(2) != null ? place.group(2) : place.group(3);
        return new Place(place.group(1), line == null ? 0 : (int) Math.min(1_000_000, Long.parseLong(line)));
    }

    /**
     * What there is to look at to know what was written since each service started: a line for each file, with the service,
     * when it started, what the file is to it and where it is.
     */
    public static List<String> watched(ServicesReport report) {
        List<String> lines = new ArrayList<>();
        for (ServiceUnit unit : report.units()) {
            UnitFacts facts = report.facts(unit.name());
            if (!unit.running() || facts.since() == null) {
                continue;
            }
            long since = facts.since().getEpochSecond() + STARTING;
            List<String> files = new ArrayList<>(facts.dropIns());
            files.add(facts.file());
            files.stream().filter(file -> file.startsWith("/") && !file.startsWith("/run/") && !file.contains("/system.control/"))
                    .forEach(file -> add(lines, unit, since, "unit", file));
            // A script somebody wrote here and that is run as it is: its own program, but code to whoever wrote it.
            boolean script = facts.written(unit.name()) && CODE.matcher(facts.program()).matches();
            add(lines, unit, since, script ? "code" : "program", facts.program());
            if (ServiceKind.of(unit.name()) == ServiceKind.SYSTEM && !facts.written(unit.name())) {
                continue;
            }
            // Asked to read its settings again, it did: what was written before that is known to it.
            long settled = Math.max(since, facts.settled().getEpochSecond() + STARTING);
            if (WORKERS.contains(bare(unit.name())) && !facts.group().isEmpty()) {
                add(lines, unit, settled, "workers", facts.group());
            }
            Set<String> code = code(facts);
            // What it was given as its environment is read by systemd, and only when it starts it.
            reads(unit.name(), facts).forEach(file -> add(lines, unit, facts.environment().contains(file) ? since : settled,
                    "settings", file));
            code.forEach(file -> add(lines, unit, since, "code", file));
            Set<String> folders = new LinkedHashSet<>();
            folders.add(facts.folder());
            code.forEach(file -> folders.add(file.substring(0, Math.max(0, file.lastIndexOf('/')))));
            for (String folder : folders) {
                // Its folder, or one of those it is in: git writes there each time it changes what is in them.
                String at = folder;
                for (int up = 0; up < 3 && at.length() > 1; up++) {
                    add(lines, unit, since, "code", at + GIT);
                    at = at.substring(0, Math.max(0, at.lastIndexOf('/')));
                }
            }
        }
        return lines.stream().distinct().toList();
    }

    static final String GIT = "/.git/logs/HEAD";

    private static void add(List<String> lines, ServiceUnit unit, long since, String kind, String path) {
        // One line for each: a path with a line in it, or a tab, is no path of a service.
        if (path.startsWith("/") && path.chars().noneMatch(Character::isISOControl)) {
            lines.add(unit.name() + "\t" + since + "\t" + kind + "\t" + path);
        }
    }
}
