package com.kubo.network;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Edge.Passage;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Link;
import com.kubo.model.server.ListeningPort;
import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading what is in front of the server, and the ways in that are not its ports: Tailscale, WireGuard, the tunnels
 * of Cloudflare, ngrok and the like.
 *
 * <p>These programs are started with a secret, often on their own command line. What is printed here is only what was
 * looked for: the names published and what they lead to, never a line of a configuration as it stands.
 */
public final class EdgeCommands {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Tunnels whose names are kept by who receives the visitors: only that they run can be told. */
    private static final String OTHERS = "frpc rathole bore newt zrok playit playit-agent localtonet pagekite";

    /** One command; what is not on the server prints nothing. */
    public static final String READ = """
            echo @@maker
            for f in sys_vendor product_name bios_vendor chassis_asset_tag; do cat /sys/class/dmi/id/$f 2>/dev/null; done
            head -c 3 /sys/hypervisor/uuid 2>/dev/null; echo
            echo @@wireguard
            ip -o link show type wireguard 2>/dev/null | awk -F': ' '{ print $2 }'
            if command -v tailscale >/dev/null 2>&1; then
              echo @@tailscale
              timeout 5 tailscale status --json --peers=false 2>/dev/null | grep -E '"(BackendState|DNSName)":|^ *"100[.]'
              echo @@serve
              timeout 5 tailscale serve status --json 2>/dev/null
            fi
            echo @@cloudflared
            n=$(pgrep -x cloudflared 2>/dev/null | grep -c .)
            for p in $(pgrep -x cloudflared 2>/dev/null); do
              echo run
              m=$(tr '\\0' '\\n' < /proc/$p/cmdline 2>/dev/null | sed -n '/^--metrics$/{n;p;};s/^--metrics=//p' | head -n1)
              [ -n "$m" ] || m=$(tr '\\0' '\\n' 2>/dev/null < /proc/$p/environ | sed -n 's/^TUNNEL_METRICS=//p')
              c=$(tr '\\0' '\\n' < /proc/$p/cmdline 2>/dev/null | sed -n '/^--config$/{n;p;};s/^--config=//p' | head -n1)
              for f in "$c" /etc/cloudflared/config.yml /etc/cloudflared/config.yaml /usr/local/etc/cloudflared/config.yml /root/.cloudflared/config.yml /home/nonroot/.cloudflared/config.yml "$HOME/.cloudflared/config.yml"; do
                if [ -n "$f" ] && [ -r "/proc/$p/root$f" ]; then
                  echo file
                  [ -n "$m" ] || m=$(sed -n 's/^metrics:.*:\\([0-9][0-9]*\\).*/:\\1/p' "/proc/$p/root$f" | head -n1)
                  grep -E '^[[:space:]-]*(hostname|service):' "/proc/$p/root$f"
                  break
                fi
              done
              b=$(grep -oE '[0-9a-f]{64}' /proc/$p/cgroup 2>/dev/null | head -n1)
              u=$(grep -oE '[^/]+[.]service' /proc/$p/cgroup 2>/dev/null | tail -n1)
              l=
              if [ -n "$b" ]; then
                l=$(timeout 5 docker logs "$b" 2>&1 | grep 'Updated to new configuration' | tail -n1)
              elif [ -n "$u" ]; then
                JOURNAL
                l=$(timeout 3 journalctl $j -u "$u" -o cat --no-pager -q -r -n 1 -g 'Updated to new configuration' 2>/dev/null)
              fi
              if [ -n "$l" ]; then
                echo log
                printf '%s\\n' "$l" | grep -oE '[\\]*"(hostname|service)[\\]*":[\\]*"[^"\\]*'
              fi
              a=127.0.0.1
              if [ -n "$b" ]; then
                a=$(timeout 5 docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}} {{end}}' "$b" 2>/dev/null | cut -d' ' -f1)
                [ -n "$m" ] || m=$(timeout 5 docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$b" 2>/dev/null | sed -n 's/^TUNNEL_METRICS=//p')
                [ -n "$a" ] || [ "$(docker inspect -f '{{.HostConfig.NetworkMode}}' "$b" 2>/dev/null)" != host ] || a=127.0.0.1
              fi
              o=${m##*:}
              if [ -z "$o" ] && [ "$a" = 127.0.0.1 ]; then
                o=$(ss -Hltnp 2>/dev/null | grep "pid=$p," | awk '{ sub(/.*:/, "", $4); print $4 }' | head -n5)
              fi
              if [ -z "$o" ] && { [ "$a" != 127.0.0.1 ] || [ "$n" = 1 ]; }; then
                o="20241 20242 20243 20244 20245"
              fi
              [ -z "$a" ] || for o in $o; do
                r=$({ curl -s -m 1 "http://$a:$o/ready" || wget -qO- -T 1 --content-on-error "http://$a:$o/ready"; } 2>/dev/null | grep -oE '"readyConnections":[0-9]+') || continue
                echo "ready ${r##*:}"
                break
              done
            done
            echo @@ngrok
            if pgrep -x ngrok >/dev/null 2>&1; then
              echo run
              { curl -fsS -m 3 http://127.0.0.1:4040/api/tunnels || wget -qO- -T 3 http://127.0.0.1:4040/api/tunnels; } 2>/dev/null | grep -oE '"(public_url|addr)":"[^"]*'
            fi
            echo @@others
            for n in OTHERS; do pgrep -x "$n" >/dev/null 2>&1 && echo "$n"; done
            echo @@end
            """.replace("OTHERS", OTHERS).replace("JOURNAL", com.kubo.command.JournalFiles.newest(400, 4));

    private static final Pattern BACKEND = Pattern.compile("\"BackendState\": *\"([^\"]*)\"");

    private EdgeCommands() {
    }

    /**
     * @param output what {@link #READ} printed
     * @param client the address the session came from, as the server sees it
     */
    public static Edge parse(String output, Identity identity, String client) {
        Map<String, List<String>> read = Sections.split(output == null ? "" : output);
        String maker = String.join("\n", read.getOrDefault("maker", List.of()));
        boolean behind = Edge.behindARouter(identity, client, maker);
        String router = identity.defaultRoute().map(route -> route.gateway()).orElse("");
        List<Edge.Tunnel> tunnels = new ArrayList<>();
        List<Edge.Private> privates = privates(read, identity, tunnels);
        cloudflare(read.getOrDefault("cloudflared", List.of()), identity, tunnels);
        ngrok(read.getOrDefault("ngrok", List.of()), identity, tunnels);
        for (String other : read.getOrDefault("others", List.of())) {
            if (!other.isBlank()) {
                tunnels.add(new Edge.Tunnel(other.strip(), List.of(), false));
            }
        }
        return new Edge(behind, behind ? Edge.lanOf(identity) : "", behind ? router : "", Set.of(), privates, tunnels);
    }

    // Private networks

    private static List<Edge.Private> privates(Map<String, List<String>> read, Identity identity,
                                               List<Edge.Tunnel> tunnels) {
        List<Edge.Private> found = new ArrayList<>();
        // Stopped or signed out, Tailscale leaves its interface behind, and what it published in its settings.
        boolean away = read.getOrDefault("tailscale", List.of()).stream().map(BACKEND::matcher)
                .anyMatch(said -> said.find() && !said.group(1).equals("Running"));
        List<String> wireguard = read.getOrDefault("wireguard", List.of()).stream().map(String::strip)
                .map(name -> name.replaceAll("@.*", "")).toList();
        for (Link link : identity.realLinks()) {
            Edge.Maker maker = link.name().startsWith("tailscale") ? Edge.Maker.TAILSCALE
                    : link.name().matches("zt[a-z0-9]{8,}") ? Edge.Maker.ZEROTIER
                    : link.name().matches("wt\\d+") && wireguard.contains(link.name()) ? Edge.Maker.NETBIRD
                    : wireguard.contains(link.name()) ? Edge.Maker.WIREGUARD : null;
            if (maker == null || link.addresses().isEmpty() || link.state().equals("DOWN")
                    || maker == Edge.Maker.TAILSCALE && away) {
                continue;
            }
            String address = link.addresses().stream().filter(one -> !one.ipv6()).findFirst()
                    .orElse(link.addresses().get(0)).address();
            if (maker != Edge.Maker.TAILSCALE) {
                found.add(new Edge.Private(maker, link.name(), address, "", List.of()));
                continue;
            }
            String name = "";
            for (String line : read.getOrDefault("tailscale", List.of())) {
                Matcher said = Pattern.compile("\"DNSName\": *\"([^\"]+)\"").matcher(line);
                if (said.find()) {
                    name = said.group(1).replaceAll("\\.$", "");
                    break;
                }
            }
            List<Passage> inside = new ArrayList<>();
            List<Passage> outside = new ArrayList<>();
            served(String.join("\n", read.getOrDefault("serve", List.of())), identity, inside, outside);
            found.add(new Edge.Private(maker, link.name(), address, name, inside));
            if (!outside.isEmpty()) {
                tunnels.add(new Edge.Tunnel("tailscale funnel", outside, true));
            }
        }
        return found;
    }

    /** What Tailscale publishes: to its members, or to everybody through what it calls a funnel. */
    private static void served(String json, Identity identity, List<Passage> inside, List<Passage> outside) {
        if (json.isBlank()) {
            return;
        }
        JsonNode all;
        try {
            all = JSON.readTree(json);
        } catch (JsonProcessingException wrong) {
            return;
        }
        all.path("Web").fields().forEachRemaining(site -> {
            List<Passage> to = all.path("AllowFunnel").path(site.getKey()).asBoolean() ? outside : inside;
            // Plain http when it was asked for, which a browser has to be told.
            boolean plain = all.path("TCP").path(site.getKey().replaceAll("^.*:", "")).path("HTTP").asBoolean();
            String host = plain ? "http://" + site.getKey().replaceAll(":80$", "")
                    : site.getKey().replaceAll(":443$", "");
            site.getValue().path("Handlers").fields().forEachRemaining(handler -> {
                String path = handler.getKey().equals("/") ? "" : handler.getKey();
                to.add(passage(host + path, handler.getValue().path("Proxy").asText(""), identity));
            });
        });
    }

    // Tunnels

    private static void cloudflare(List<String> lines, Identity identity, List<Edge.Tunnel> tunnels) {
        List<Passage> passages = new ArrayList<>();
        boolean runs = false;
        boolean told = false;
        long running = lines.stream().filter(line -> line.strip().equals("run")).count();
        // Each says how many ways it holds to Cloudflare: only when all of them say none is it cut.
        boolean cut = running > 0 && lines.stream().filter(line -> line.strip().equals("ready 0")).count() == running;
        String host = "";
        String service = "";
        for (String line : lines) {
            String said = line.strip();
            if (said.equals("run") || said.equals("file") || said.equals("log")) {
                runs = true;
                add(passages, host, service, identity);
                host = "";
                service = "";
                continue;
            }
            Matcher one = Pattern.compile("^(-\\s*)?\\\\*\"?(hostname|service)\\\\*\"?\\s*:\\s*\\\\*[\"']?([^\"'\\\\#\\s]*)")
                    .matcher(said);
            if (!one.find()) {
                continue;
            }
            told = true;
            boolean name = one.group(2).equals("hostname");
            // A new entry begins at a dash in the file, and at a value already filled in the log.
            if (one.group(1) != null || !(name ? host : service).isEmpty()) {
                add(passages, host, service, identity);
                host = "";
                service = "";
            }
            if (name) {
                host = one.group(3);
            } else {
                service = one.group(3);
            }
        }
        add(passages, host, service, identity);
        if (runs) {
            tunnels.add(0, new Edge.Tunnel("cloudflare", passages.stream().distinct().toList(), told, cut));
        }
    }

    /** The last entry of a tunnel answers everything else, and has no name. */
    private static void add(List<Passage> passages, String host, String service, Identity identity) {
        if (!host.isEmpty()) {
            passages.add(passage(host, service, identity));
        }
    }

    private static void ngrok(List<String> lines, Identity identity, List<Edge.Tunnel> tunnels) {
        if (lines.stream().noneMatch(line -> line.strip().equals("run"))) {
            return;
        }
        List<Passage> passages = new ArrayList<>();
        String host = "";
        for (String line : lines) {
            Matcher one = Pattern.compile("\"(public_url|addr)\":\"(.*)").matcher(line);
            if (!one.find()) {
                continue;
            }
            if (one.group(1).equals("public_url")) {
                host = one.group(2).replaceAll("^https?://", "");
            } else if (!host.isEmpty()) {
                passages.add(passage(host, one.group(2), identity));
                host = "";
            }
        }
        tunnels.add(new Edge.Tunnel("ngrok", passages, !passages.isEmpty()));
    }

    private static final Pattern SERVICE = Pattern.compile("^(?:([a-z+-]+)://)?(\\[[^]]+]|[^:/]+)(?::(\\d+))?(?:/.*)?$");

    /** What a service such as {@code http://jellyfin:8096} leads to; the server's own addresses are said by nothing. */
    static Passage passage(String host, String service, Identity identity) {
        Matcher parts = SERVICE.matcher(service.strip());
        if (!parts.matches() || service.startsWith("unix:") || service.startsWith("http_status:")) {
            return new Passage(host, service.strip(), -1);
        }
        String target = parts.group(2).replaceAll("[\\[\\]]", "");
        int port = parts.group(3) != null ? Integer.parseInt(parts.group(3))
                : target.matches("\\d+") && parts.group(1) == null ? Integer.parseInt(target)
                : switch (parts.group(1) == null ? "http" : parts.group(1)) {
                    case "https", "https+insecure" -> 443;
                    case "ssh" -> 22;
                    case "http" -> 80;
                    default -> -1;
                };
        boolean here = target.matches("\\d+") || target.equals("localhost") || target.equals("host.docker.internal")
                || ListeningPort.exposureOf(target) == ListeningPort.Exposure.LOCAL
                || identity.links().stream().flatMap(link -> link.addresses().stream())
                .anyMatch(address -> address.address().equals(target));
        return new Passage(host, here ? "" : target, port);
    }
}
