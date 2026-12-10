package com.kubo.conf;

import com.kubo.conf.ConfReading.Builder;
import com.kubo.conf.ConfReading.Fix;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Level;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Setting;
import com.kubo.conf.ConfReading.Sign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An environment file: NAME=value lines read by an application, a container or a unit. Where its values lead (a
 * database URL, a host with its port, a folder), a name given twice (the later one is kept), a value with spaces a
 * shell would cut.
 */
final class EnvRead {

    private EnvRead() {
    }

    private static final Pattern LINE = Pattern.compile("^\\s*(export\\s+)?([^=\\s#][^=]*?)\\s*=(.*)$");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern URL = Pattern.compile(
            "^([a-zA-Z][a-zA-Z0-9+.-]*)://(?:[^@/\\s]*@)?(\\[[^]]+]|[^:/?#\\s]+)(?::(\\d+))?(/[^?#\\s]*)?.*$");

    /** The port a scheme answers on when the URL names none. */
    static int defaultPort(String scheme) {
        return switch (scheme.toLowerCase(Locale.ROOT).replaceAll("\\+.*$", "")) {
            case "http", "ws" -> 80;
            case "https", "wss" -> 443;
            case "postgres", "postgresql" -> 5432;
            case "mysql", "mariadb" -> 3306;
            case "redis" -> 6379;
            case "rediss" -> 6380;
            case "mongodb" -> 27017;
            case "amqp" -> 5672;
            case "amqps" -> 5671;
            case "smtp" -> 25;
            case "smtps" -> 465;
            case "ldap" -> 389;
            case "ldaps" -> 636;
            case "nats" -> 4222;
            case "memcached" -> 11211;
            case "ftp" -> 21;
            case "sftp", "ssh" -> 22;
            default -> 0;
        };
    }

    static void read(Builder b) {
        Map<String, Setting> seen = new LinkedHashMap<>();
        Map<String, Setting> hosts = new LinkedHashMap<>();
        Map<String, Setting> ports = new LinkedHashMap<>();
        int count = 0;
        for (int k = 1; k <= b.lines.length; k++) {
            String raw = b.line(k);
            String trimmed = raw.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            Matcher m = LINE.matcher(raw);
            if (!m.matches()) {
                continue;
            }
            String name = m.group(2).strip();
            String value = value(m.group(3));
            Setting setting = new Setting(name, value, k, "");
            b.settings.add(setting);
            count++;
            if (!NAME.matcher(name).matches()) {
                b.find(Kind.BAD_NAME, Level.WARN, k, name);
            }
            Setting before = seen.get(name);
            if (before != null) {
                String old = b.line(before.line());
                b.find(Kind.TWICE, Level.WARN, before.line(), name, value, k,
                        new Fix("comment out", ConfReading.replaceLine(before.line(), "#" + old)));
            }
            seen.put(name, setting);
            String written = m.group(3).strip();
            boolean quoted = written.startsWith("\"") || written.startsWith("'");
            String bare = quoted ? written : written.replaceFirst("\\s+#.*$", "");
            if (!quoted && bare.matches(".*\\S\\s+\\S.*")) {
                String line = raw;
                int at = line.indexOf('=') + 1;
                String rest = line.substring(at);
                String tail = rest.replaceFirst("^\\s*", "");
                String lead = rest.substring(0, rest.length() - tail.length());
                String comment = tail.length() > bare.length() ? tail.substring(bare.length()) : "";
                b.find(Kind.SPACES, Level.NOTE, k, name,
                        new Fix("quote", ConfReading.replaceLine(k, line.substring(0, at) + lead + "\""
                                + bare.replace("\"", "\\\"") + "\"" + comment)));
            }
            follow(b, name, value, k, hosts, ports);
        }
        // A host and its port written apart: DB_HOST with DB_PORT.
        for (Map.Entry<String, Setting> host : hosts.entrySet()) {
            Setting port = ports.get(host.getKey());
            String address = host.getValue().value() + (port == null ? "" : ":" + port.value());
            if (port != null || host.getValue().value().contains(":")) {
                b.link(LinkKind.ADDRESS, address, host.getValue().key(), host.getValue().line(), -1, "");
                if (port != null) {
                    b.link(LinkKind.ADDRESS, address, host.getValue().key(), port.line(), -1, "");
                }
                b.say(host.getValue().line(), Sign.FORWARD, address);
            }
        }
        b.verbs.add("sets variables");
        b.fact("variables", count == 0 ? "" : String.valueOf(count));
        b.fact("goes to", String.join("  ", b.links.stream().filter(l -> l.kind() == LinkKind.ADDRESS)
                .map(ConfReading.Link::value).distinct().limit(3).toList()));
    }

    /** A value as an application gets it: quotes taken off, a comment after a space dropped. */
    static String value(String written) {
        String v = written.strip();
        if (v.startsWith("\"") || v.startsWith("'")) {
            char q = v.charAt(0);
            int close = v.indexOf(q, 1);
            return close > 0 ? v.substring(1, close) : v.substring(1);
        }
        return v.replaceFirst("\\s+#.*$", "").strip();
    }

    private static void follow(Builder b, String name, String value, int line, Map<String, Setting> hosts,
                               Map<String, Setting> ports) {
        String upper = name.toUpperCase(Locale.ROOT);
        Matcher url = URL.matcher(value);
        if (url.matches() && !value.contains("${")) {
            String scheme = url.group(1);
            String host = url.group(2);
            int port = url.group(3) != null ? Integer.parseInt(url.group(3)) : defaultPort(scheme);
            String address = port > 0 ? host + ":" + port : host;
            b.link(LinkKind.ADDRESS, address, scheme.toLowerCase(Locale.ROOT), line, -1, "");
            b.say(line, Sign.FORWARD, scheme.toLowerCase(Locale.ROOT) + " " + address);
            return;
        }
        if (value.startsWith("/") && !value.contains(" ") && value.length() > 1) {
            b.link(upper.endsWith("DIR") || upper.endsWith("FOLDER") || upper.endsWith("ROOT") ? LinkKind.FOLDER
                    : LinkKind.PATH, value, name, line, -1, "");
            b.say(line, Sign.FILE, value);
            return;
        }
        String stem = upper.replaceFirst("_?(HOST|HOSTNAME|ADDR|ADDRESS|SERVER)$", "");
        if (!stem.equals(upper) && !value.isEmpty() && !value.contains("$")) {
            hosts.put(stem, new Setting(name, value, line, ""));
            b.sign(line, Sign.FORWARD);
            return;
        }
        String portStem = upper.replaceFirst("_?PORT$", "");
        if (!portStem.equals(upper) && value.matches("\\d{1,5}")) {
            ports.put(portStem, new Setting(name, value, line, ""));
            b.say(line, Sign.DOOR, value);
            return;
        }
        b.sign(line, Sign.SETTING);
    }
}
