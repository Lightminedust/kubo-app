package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Way;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names people type to reach a container, read from whichever proxy sends them there: the labels Traefik and
 * Caddy read on the containers themselves, a Caddyfile, the files of Nginx Proxy Manager and of nginx, whether the
 * proxy runs on the server or in a container of its own.
 *
 * <p>Those files also hold passwords and the keys of domain providers. The server is asked for the few lines that say
 * a name or a target, and nothing else of them is ever sent. A name on a label counts only when the proxy that reads
 * it runs: otherwise nobody answers to it.
 */
public final class WayCommands {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** The labels a proxy reads, without the ones that hold its users and their passwords. */
    private static final String LABELS = "{{range $k,$v := .Config.Labels}}{{$p := split $k \".\"}}{{$a := index $p 0}}"
            + "{{if eq $a \"traefik\"}}{{if gt (len $p) 2}}{{if ne (index $p 2) \"middlewares\"}}"
            + "[{{json $k}},{{json $v}}],{{end}}{{else}}[{{json $k}},{{json $v}}],{{end}}"
            + "{{else if eq (index (split $a \"_\") 0) \"caddy\"}}[{{json $k}},{{json $v}}],{{end}}{{end}}[]";

    private static final String TEMPLATE = "{\"id\":{{json .Id}},\"name\":{{json .Name}},\"image\":{{json .Config.Image}}"
            + ",\"service\":{{json (index .Config.Labels \"com.docker.compose.service\")}}"
            + ",\"mode\":{{json .HostConfig.NetworkMode}}"
            + ",\"ips\":[{{range .NetworkSettings.Networks}}{{json .IPAddress}},{{end}}\"\"]"
            + ",\"ports\":{{json .NetworkSettings.Ports}},\"labels\":[" + LABELS + "]"
            + ",\"env\":[{{range .Config.Env}}{{$e := split . \"=\"}}"
            + "{{if eq (index $e 0) \"VIRTUAL_HOST\" \"VIRTUAL_PORT\"}}{{json .}},{{end}}{{end}}\"\"]}";

    /** An address may carry a name and a password in front of the host: they stay on the server. */
    private static final String BARE = " | sed 's#//[^/@[:space:]]*@#//#g'";

    /**
     * What is kept of an nginx file: its blocks without what they say, the names, the ports it listens on and where
     * it sends.
     */
    private static final String NGINX = "sed 's/#.*//' | awk '{ o = gsub(/[{]/, \"{\"); c = gsub(/[}]/, \"}\") }"
            + " $1 == \"server_name\" || $1 == \"listen\" || ($1 == \"server\" && o == 0) { print; next }"
            + " $1 == \"set\" && $2 ~ /^[$](server|port|forward_scheme|upstream_app|upstream_port|upstream_proto)$/"
            + " { print; next }"
            + " { if (o > c) print ($1 ~ /^server([{]|$)/ ? \"server {\" : $1 == \"upstream\" ? \"upstream \" $2 \" {\""
            + " : \"x {\"); if (match($0, /proxy_pass[ \\t]+[^;?]+/)) print substr($0, RSTART, RLENGTH) \";\";"
            + " if (c > o) print \"}\" }'" + BARE;

    /** What is kept of a Caddyfile: its blocks, its matchers on a name, and where it sends. */
    private static final String CADDY = "sed 's/^[[:space:]]*#.*//' | grep -E '^[[:space:]]*}[[:space:]]*$|"
            + "[{][[:space:]]*$|^[[:space:]]*(reverse_proxy|to)[[:space:]]|^[[:space:]]*@[^[:space:]]+[[:space:]]+host"
            + "[[:space:]]'" + BARE;

    /** What is kept of a file Traefik watches: its keys alone, the rules, the services they name and the addresses. */
    private static final String TRAEFIK = "sed 's/^\\([[:space:]]*\\)#.*/\\1/' | grep -E '^[[:space:]]*(- )?[A-Za-z0-9_.@-]+:"
            + "[[:space:]]*$|^[[:space:]]*(- )?(rule|service|url):'" + BARE;

    private WayCommands() {
    }

    /** A file or a folder inside a container, without running anything in it. */
    private static String out(String path, String only) {
        return "docker cp \"$i:" + path + "\" - 2>/dev/null | tar -xOf - " + only + " 2>/dev/null";
    }

    public static final String READ = "echo '@@own'; hostname -I 2>/dev/null\n"
            + "ids=$(docker ps -q --no-trunc)\n"
            + "echo '@@boxes'; [ -z \"$ids\" ] || docker inspect --format " + ShellQuote.quote(TEMPLATE) + " $ids\n"
            + "docker ps --no-trunc --format '{{.ID}} {{.Image}}' | while read -r i image; do\n"
            + "case $image in\n"
            + "*caddy*) echo \"@@caddy $i\"; " + out("/etc/caddy/Caddyfile", "") + " | " + CADDY + ";;\n"
            + "*traefik*) echo \"@@traefik $i\"; { "
            + out("/etc/traefik", "--wildcards '*.yml' '*.yaml'") + "; "
            + out("/config", "--wildcards '*.yml' '*.yaml'") + "; "
            + out("/dynamic", "--wildcards '*.yml' '*.yaml'") + "; } | " + TRAEFIK + ";;\n"
            + "*nginx-proxy-manager*|*npmplus*) echo \"@@manager $i\"; "
            + out("/data/nginx/proxy_host", "--wildcards '*.conf'") + " | " + NGINX + ";;\n"
            + "*swag*|*letsencrypt*) echo \"@@nginx $i\"; { "
            + out("/config/nginx/proxy-confs", "--wildcards '*.conf'") + "; "
            + out("/config/nginx/site-confs", "--wildcards '*.conf'") + "; } | " + NGINX + ";;\n"
            + "*nginx*|*openresty*) echo \"@@nginx $i\"; "
            + out("/etc/nginx/conf.d", "--wildcards '*.conf'") + " | " + NGINX + ";;\n"
            + "esac; done\n"
            + "if pgrep -x caddy >/dev/null 2>&1; then echo '@@caddy'; cat /etc/caddy/Caddyfile 2>/dev/null | " + CADDY
            + "; fi\n"
            + "if pgrep -x traefik >/dev/null 2>&1; then echo '@@traefik'; "
            + "find /etc/traefik -name '*.y*ml' -exec cat {} + 2>/dev/null | " + TRAEFIK + "; fi\n"
            + "if pgrep -x nginx >/dev/null 2>&1; then echo '@@nginx'; "
            + "cat /etc/nginx/sites-enabled/* /etc/nginx/conf.d/*.conf 2>/dev/null | " + NGINX + "; fi\n"
            + "echo '@@end'";

    /** A container as a proxy sees it. */
    private record Box(String id, String name, String service, String image, boolean onHost, List<String> addresses,
                       List<PortMapping> ports, Map<String, String> labels) {
    }

    /** A name and where it is sent, before that place is found among the containers. */
    private record Sent(String host, String target, int port, boolean secure) {
    }

    public static List<Way> parse(String output) {
        List<Box> boxes = new ArrayList<>();
        Set<String> own = new LinkedHashSet<>(List.of("127.0.0.1", "localhost", "::1", "host.docker.internal"));
        List<Way> ways = new ArrayList<>();
        String part = "";
        List<String> lines = new ArrayList<>();
        List<Map.Entry<String, List<String>>> files = new ArrayList<>();
        for (String line : (output + "\n@@end").split("\\R")) {
            if (!line.startsWith("@@")) {
                lines.add(line);
                continue;
            }
            switch (part) {
                case "" -> { }
                case "own" -> lines.forEach(one -> own.addAll(List.of(one.strip().split("\\s+"))));
                case "boxes" -> lines.forEach(one -> box(one, boxes));
                default -> files.add(Map.entry(part, List.copyOf(lines)));
            }
            part = line.substring(2).strip();
            lines.clear();
        }
        for (Map.Entry<String, List<String>> file : files) {
            String[] who = file.getKey().split("\\s+");
            Box proxy = who.length < 2 ? null : boxes.stream().filter(one -> one.id().equals(who[1])).findFirst()
                    .orElse(null);
            String text = String.join("\n", file.getValue());
            List<Sent> sent = switch (who[0]) {
                case "caddy" -> caddy(text);
                case "traefik" -> traefik(text);
                case "nginx", "manager" -> nginx(text);
                default -> List.of();
            };
            String by = who[0].equals("manager") ? "nginx proxy manager" : who[0];
            sent.forEach(one -> ways.add(way(one, by, proxy, boxes, own)));
        }
        Box traefik = named(boxes, "traefik");
        Box caddy = named(boxes, "caddy");
        Box nginx = named(boxes, "nginx-proxy");
        boolean traefikHere = traefik != null || files.stream().anyMatch(one -> one.getKey().equals("traefik"));
        for (Box box : boxes) {
            if (traefikHere) {
                traefikLabels(box).forEach(one -> ways.add(straight(one, "traefik", traefik, box)));
            }
            if (caddy != null) {
                caddyLabels(box).forEach(one -> ways.add(straight(one, "caddy", caddy, box)));
            }
            if (nginx != null && !nginx.image().contains("manager")) {
                variables(box).forEach(one -> ways.add(straight(one, "nginx", nginx, box)));
            }
        }
        Map<String, Way> once = new LinkedHashMap<>();
        ways.stream().filter(one -> !one.host().isEmpty()).forEach(one -> once.merge(one.host() + " " + one.target(),
                one, (before, again) -> before.secure() ? before : again));
        return List.copyOf(once.values());
    }

    private static Box named(List<Box> boxes, String image) {
        return boxes.stream().filter(one -> one.image().contains(image)).findFirst().orElse(null);
    }

    private static void box(String line, List<Box> into) {
        if (line.isBlank()) {
            return;
        }
        try {
            JsonNode node = MAPPER.readTree(line);
            Map<String, String> labels = new LinkedHashMap<>();
            node.path("labels").forEach(pair -> {
                if (pair.size() == 2) {
                    labels.put(pair.get(0).asText(), pair.get(1).asText());
                }
            });
            node.path("env").forEach(one -> {
                int equals = one.asText("").indexOf('=');
                if (equals > 0) {
                    labels.put(one.asText().substring(0, equals), one.asText().substring(equals + 1));
                }
            });
            List<String> addresses = new ArrayList<>();
            node.path("ips").forEach(one -> {
                if (!one.asText("").isEmpty()) {
                    addresses.add(one.asText());
                }
            });
            String name = node.path("name").asText("");
            String service = node.path("service").asText("");
            into.add(new Box(node.path("id").asText(""), name.startsWith("/") ? name.substring(1) : name,
                    service.equals("<no value>") || service.equals("null") ? "" : service,
                    node.path("image").asText(""), node.path("mode").asText("").equals("host"), addresses,
                    DockerCommands.parseInspectPorts(node.path("ports")), labels));
        } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
            // A line that is not the one asked for is skipped.
        }
    }

    // From a target to a container

    private static Way straight(Sent sent, String by, Box proxy, Box box) {
        return new Way(sent.host(), by, proxy == null ? "" : proxy.name(), box.name(),
                box.name() + (sent.port() > 0 ? ":" + sent.port() : ""), sent.port(), sent.secure(),
                door(proxy, sent.secure()));
    }

    private static Way way(Sent sent, String by, Box proxy, List<Box> boxes, Set<String> own) {
        String container = "";
        for (Box box : boxes) {
            if (box.name().equals(sent.target()) || box.service().equals(sent.target())
                    || box.addresses().contains(sent.target())) {
                container = box.name();
                break;
            }
        }
        // The server itself, by one of its addresses: whoever publishes that port. From inside a container, its own
        // loopback is not the server's.
        boolean loopback = sent.target().startsWith("127.") || sent.target().equals("localhost")
                || sent.target().equals("::1");
        if (container.isEmpty() && own.contains(sent.target()) && !(loopback && proxy != null && !proxy.onHost())) {
            container = boxes.stream().filter(box -> box.ports().stream().anyMatch(port -> port.isPublished()
                    && port.hostPort() == sent.port())).map(Box::name).findFirst().orElse("");
        }
        return new Way(sent.host(), by, proxy == null ? "" : proxy.name(), container,
                sent.target() + (sent.port() > 0 ? ":" + sent.port() : ""), sent.port(), sent.secure(),
                door(proxy, sent.secure()));
    }

    /** The port of the server the proxy's own 80 or 443 is published on, when it is another one. */
    private static int door(Box proxy, boolean secure) {
        if (proxy == null) {
            return 0;
        }
        int usual = secure ? 443 : 80;
        return proxy.ports().stream().filter(one -> one.isPublished() && one.containerPort() == usual)
                .mapToInt(PortMapping::hostPort).filter(one -> one != usual).findFirst().orElse(0);
    }

    // What containers say of themselves

    private static final Pattern HOST_RULE = Pattern.compile("(?i)\\bHost(?:SNI)?\\s*[(:]\\s*([^)]*)");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9*](?:[A-Za-z0-9*.-]*[A-Za-z0-9*])?");

    /** The names in a rule: Host(`a.fr`) || Host(`b.fr`, `c.fr`). */
    static List<String> hosts(String rule) {
        List<String> names = new ArrayList<>();
        Matcher found = HOST_RULE.matcher(rule);
        while (found.find()) {
            for (String one : found.group(1).split(",")) {
                String name = one.replaceAll("[`'\"\\s]", "");
                if (NAME.matcher(name).matches()) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    private static List<Sent> traefikLabels(Box box) {
        if (box.labels().getOrDefault("traefik.enable", "true").equalsIgnoreCase("false")) {
            return List.of();
        }
        int port = 0;
        for (Map.Entry<String, String> label : box.labels().entrySet()) {
            if (label.getKey().endsWith(".loadbalancer.server.port") || label.getKey().equals("traefik.port")) {
                port = number(label.getValue());
            }
        }
        List<Sent> sent = new ArrayList<>();
        for (Map.Entry<String, String> label : box.labels().entrySet()) {
            String key = label.getKey();
            if (!key.startsWith("traefik.") || !key.endsWith(".rule")) {
                continue;
            }
            String router = key.substring(0, key.length() - ".rule".length());
            boolean secure = box.labels().keySet().stream().anyMatch(one -> one.startsWith(router + ".tls"))
                    || box.labels().getOrDefault(router + ".entrypoints", "").matches("(?i).*(websecure|https).*");
            for (String host : hosts(label.getValue())) {
                sent.add(new Sent(host, box.name(), port, secure));
            }
        }
        return sent;
    }

    private static final Pattern UPSTREAMS = Pattern.compile("\\{\\{\\s*upstreams(?:\\s+https?)?\\s*(\\d+)?\\s*}}");

    private static List<Sent> caddyLabels(Box box) {
        List<Sent> sent = new ArrayList<>();
        for (Map.Entry<String, String> label : box.labels().entrySet()) {
            if (!label.getKey().matches("caddy(_\\d+)?")) {
                continue;
            }
            String target = box.labels().getOrDefault(label.getKey() + ".reverse_proxy", "");
            Matcher upstream = UPSTREAMS.matcher(target);
            int port = upstream.find() && upstream.group(1) != null ? number(upstream.group(1)) : 0;
            for (String site : label.getValue().split("[,\\s]+")) {
                site(site, box.name(), port, sent);
            }
        }
        return sent;
    }

    private static List<Sent> variables(Box box) {
        List<Sent> sent = new ArrayList<>();
        for (String host : box.labels().getOrDefault("VIRTUAL_HOST", "").split(",")) {
            if (NAME.matcher(host.strip()).matches()) {
                sent.add(new Sent(host.strip(), box.name(), number(box.labels().getOrDefault("VIRTUAL_PORT", "")),
                        false));
            }
        }
        return sent;
    }

    // Caddy

    /** An address as Caddy writes it: with https by itself, unless it says http. */
    private static void site(String address, String target, int port, List<Sent> into) {
        boolean plain = address.startsWith("http://");
        String host = address.replaceFirst("^https?://", "").replaceFirst("/.*$", "").replaceFirst(":\\d+$", "");
        if (NAME.matcher(host).matches() && !host.matches("\\d+")) {
            into.add(new Sent(host, target, port, !plain && !address.endsWith(":80")));
        }
    }

    static List<Sent> caddy(String text) {
        List<Sent> sent = new ArrayList<>();
        Deque<List<String>> open = new ArrayDeque<>();
        Map<String, List<String>> matchers = new LinkedHashMap<>();
        boolean plain = false;
        for (String raw : text.split("\\R")) {
            String line = raw.strip();
            if (line.equals("}")) {
                if (!open.isEmpty()) {
                    open.pop();
                }
                continue;
            }
            boolean opens = line.endsWith("{");
            String said = opens ? line.substring(0, line.length() - 1).strip() : line;
            List<String> words = new ArrayList<>(List.of(said.split("[,\\s]+")));
            if (open.isEmpty()) {
                matchers.clear();
                plain = said.contains("http://");
                if (opens) {
                    // The settings of Caddy itself and its snippets answer to no name.
                    open.push(said.isEmpty() || said.startsWith("(") ? List.of() : words);
                }
                continue;
            }
            List<String> names = open.peek();
            String verb = words.get(0);
            if (verb.startsWith("@") && words.size() > 2 && words.get(1).equals("host")) {
                String scheme = plain ? "http://" : "";
                matchers.put(verb, words.subList(2, words.size()).stream().map(one -> one.contains("://") ? one
                        : scheme + one).toList());
            } else if (verb.equals("reverse_proxy") || verb.equals("to")) {
                List<String> from = names;
                for (String word : words.subList(1, words.size())) {
                    if (word.startsWith("@")) {
                        from = matchers.getOrDefault(word, names);
                    } else if (!word.startsWith("/") && !word.contains("{") && !word.equals("*")) {
                        String place = word.replaceFirst("^(https?|h2c)://", "");
                        int colon = place.lastIndexOf(':');
                        String target = colon < 0 ? place : place.substring(0, colon);
                        int port = colon < 0 ? 80 : number(place.substring(colon + 1));
                        for (String name : from) {
                            site(name, target.isEmpty() ? "localhost" : target, port, sent);
                        }
                        break;
                    }
                }
            }
            if (opens) {
                String matcher = words.stream().filter(one -> one.startsWith("@")).findFirst().orElse("");
                open.push(matchers.getOrDefault(matcher, names));
            }
        }
        return sent;
    }

    // nginx, and what is built on it

    private static final Pattern PASS = Pattern.compile("proxy_pass\\s+(https?)://([^;/\\s]+)");
    private static final Pattern SET = Pattern.compile("set\\s+\\$(\\w+)\\s+\"?([^\";]+)\"?\\s*;");

    static List<Sent> nginx(String text) {
        Map<String, String> pools = new LinkedHashMap<>();
        List<Sent> sent = new ArrayList<>();
        int depth = 0;
        int inServer = -1;
        String pool = "";
        List<String> names = new ArrayList<>();
        List<String> targets = new ArrayList<>();
        Map<String, String> set = new LinkedHashMap<>();
        boolean secure = false;
        for (String raw : text.replace(";", ";\n").replace("{", "{\n").replace("}", "\n}\n").split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            if (line.endsWith("{")) {
                if (inServer < 0 && line.matches("server\\s*\\{")) {
                    inServer = depth;
                    names.clear();
                    targets.clear();
                    set.clear();
                    secure = false;
                } else if (line.startsWith("upstream ")) {
                    pool = line.substring(9, line.length() - 1).strip();
                }
                depth++;
            } else if (line.equals("}")) {
                depth = Math.max(0, depth - 1);
                pool = "";
                if (depth == inServer) {
                    inServer = -1;
                    if (targets.isEmpty() && set.containsKey("server")) {
                        targets.add(set.get("server") + ":" + set.getOrDefault("port", "80"));
                    }
                    for (String name : names) {
                        for (String target : targets.stream().limit(1).toList()) {
                            String place = pools.getOrDefault(target, target);
                            int colon = place.lastIndexOf(':');
                            sent.add(new Sent(name, colon < 0 ? place : place.substring(0, colon),
                                    colon < 0 ? 80 : number(place.substring(colon + 1)), secure));
                        }
                    }
                }
            } else if (!pool.isEmpty() && line.startsWith("server ")) {
                pools.putIfAbsent(pool, line.substring(7).replace(";", "").strip().split("\\s+")[0]);
            } else if (inServer >= 0) {
                Matcher pass = PASS.matcher(line);
                Matcher given = SET.matcher(line);
                if (line.startsWith("server_name ")) {
                    for (String name : line.substring(12).replace(";", "").strip().split("\\s+")) {
                        if (NAME.matcher(name).matches() && !name.equals("_") && !name.equals("localhost")) {
                            names.add(name);
                        }
                    }
                } else if (line.startsWith("listen ") && (line.contains(" ssl") || line.contains("443"))) {
                    secure = true;
                } else if (given.find()) {
                    set.put(given.group(1), given.group(2).strip());
                } else if (pass.find()) {
                    String target = pass.group(2);
                    for (Map.Entry<String, String> one : set.entrySet()) {
                        target = target.replace("$" + one.getKey(), one.getValue());
                    }
                    if (!target.contains("$")) {
                        targets.add(target);
                    }
                }
            }
        }
        return sent;
    }

    // The files Traefik watches

    static List<Sent> traefik(String text) {
        Map<String, String> rules = new LinkedHashMap<>();
        Map<String, String> services = new LinkedHashMap<>();
        Map<String, String> addresses = new LinkedHashMap<>();
        Set<String> secured = new LinkedHashSet<>();
        Deque<Map.Entry<Integer, String>> path = new ArrayDeque<>();
        for (String raw : text.split("\\R")) {
            if (raw.isBlank()) {
                continue;
            }
            int indent = raw.length() - raw.stripLeading().length();
            String line = raw.strip();
            if (line.startsWith("- ")) {
                line = line.substring(2).strip();
                indent += 2;
            }
            int colon = line.indexOf(':');
            String key = line.substring(0, colon);
            String value = line.substring(colon + 1).strip().replaceAll("^['\"]|['\"]$", "");
            while (!path.isEmpty() && path.peek().getKey() >= indent) {
                path.pop();
            }
            List<String> above = new ArrayList<>(path.stream().map(Map.Entry::getValue).toList()).reversed();
            int routers = above.indexOf("routers");
            int pool = above.indexOf("services");
            if (routers >= 0 && above.size() > routers + 1) {
                String router = above.get(routers + 1);
                switch (key) {
                    case "rule" -> rules.put(router, value);
                    case "service" -> services.put(router, value.replaceFirst("@.*$", ""));
                    case "tls" -> secured.add(router);
                    default -> { }
                }
            } else if (pool >= 0 && above.size() > pool + 1 && key.equals("url")) {
                addresses.putIfAbsent(above.get(pool + 1), value);
            }
            path.push(Map.entry(indent, key));
        }
        List<Sent> sent = new ArrayList<>();
        rules.forEach((router, rule) -> {
            String url = addresses.getOrDefault(services.getOrDefault(router, router), "");
            Matcher place = Pattern.compile("^(https?)://\\[?([^/\\]]+?)]?(?::(\\d+))?/?$").matcher(url);
            if (place.matches()) {
                for (String host : hosts(rule)) {
                    sent.add(new Sent(host, place.group(2), place.group(3) == null ? place.group(1).equals("https")
                            ? 443 : 80 : number(place.group(3)), secured.contains(router)));
                }
            }
        });
        return sent;
    }

    private static int number(String text) {
        try {
            int port = Integer.parseInt(text.strip());
            return port > 0 && port < 65536 ? port : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
