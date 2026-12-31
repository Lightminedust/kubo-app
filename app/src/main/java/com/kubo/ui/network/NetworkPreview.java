package com.kubo.ui.network;

import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.PmApp;
import com.kubo.model.network.Risk;
import com.kubo.model.network.Vhost;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.network.FirewallCommands;
import com.kubo.network.NetworkCommands;
import com.kubo.network.NetworkService;
import com.kubo.network.TalkBook;
import com.kubo.network.TalkCommands;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Renders the network screen against a sample server to PNG files, without a connection.
 * Run it with: gradlew previewNetwork
 */
public final class NetworkPreview {

    private NetworkPreview() {
    }

    /** The user's own picture is read meanwhile, when there is one behind the panes. */
    private static void settle() {
        Object read = new Object();
        Scenery.behind(new javafx.scene.layout.Pane());
        java.util.concurrent.CompletableFuture.delayedExecutor(Integer.getInteger("kubo.settle", 1), java.util.concurrent.TimeUnit.MILLISECONDS)
                .execute(() -> Platform.runLater(() -> Platform.exitNestedEventLoop(read, null)));
        Platform.enterNestedEventLoop(read);
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        com.kubo.i18n.Words.use(System.getProperty("kubo.language", "fr").equals("en")
                ? com.kubo.i18n.Words.Language.ENGLISH : com.kubo.i18n.Words.Language.FRENCH);
        Platform.startup(() -> {
            try {
                settle();
                render(output, "network-home", homeServer(true, java.util.Set.of(), false), -1);
                render(output, "network-home-cut", homeServer(true, java.util.Set.of(), true), -1);
                render(output, "network-home-came-in", homeServer(false, java.util.Set.of(443, 32400), false), -1);
                renderWay(output, "network-home-site", homeServer(true, java.util.Set.of(), false), true);
                renderWay(output, "network-home-router", homeServer(false, java.util.Set.of(443), false), false);
                render(output, "network", exposedServer(), -1);
                render(output, "network-focus", exposedServer(), 0);
                render(output, "network-safe", tidyServer(), -1);
                render(output, "network-crowded", crowdedServer(), -1);
                renderSize(output, "network-shop", shopServer(), 1366, 768);
                renderSize(output, "network-large", largeServer(), 1366, 768);
                renderSize(output, "network-nets", netServer(), 1366, 768);
                renderSize(output, "network-nets-small", netServer(), 1100, 640);
                renderSize(output, "network-nets-many", netsServer(), 1366, 768);
                renderSize(output, "network-nets-many-wide", netsServer(), 1920, 1080);
                renderSize(output, "network-zones", zonesServer(), 1366, 768);
                renderPort(output, "network-port-zones", zonesServer(), port(5432), true);
                renderPort(output, "network-port-zones-rich", zonesServer(), port(27017), true);
                renderPort(output, "network-port-net", netServer(), (map, lines) -> net(map, "shop_back"), true);
                renderPort(output, "network-port-net-many", netsServer(), (map, lines) -> net(map, "proxy"), true);
                renderPort(output, "network-port-on", netServer(), (map, lines) -> within(lines, 5432), true);
                renderSize(output, "network-large-wide", largeServer(), 1920, 1080);
                renderPort(output, "network-port-app", shopServer(), port(3080), true);
                renderPort(output, "network-port-proxy", shopServer(), port(443), true);
                renderPort(output, "network-port-base", shopServer(), port(6379), true);
                renderPort(output, "network-port-door", shopServer(), port(22), true);
                renderPort(output, "network-port-unread", shopServer(), port(8787), false);
                renderPort(output, "network-port-udp", shopServer(), (map, lines) -> map.endpoints().stream()
                        .filter(one -> one.port() == 5355 && one.socket().protocol() == Protocol.UDP).findFirst()
                        .orElseThrow(), false);
                renderPort(output, "network-port-outside", shopServer(), (map, lines) -> lines.outs().get(0), true);
                renderPort(output, "network-port-container", shopServer(), (map, lines) -> within(lines, 27017), true);
                renderPort(output, "network-port-docker", exposedServer(), port(27017), true);
                renderPort(output, "network-port-some", exposedServer(), port(5432), true);
                renderPort(output, "network-port-named", exposedServer(), port(3000), true);
                renderPort(output, "network-port-metrics", largeServer(), port(9090), true);
                renderPort(output, "network-port-shared", largeServer(), port(5432), true);
                renderPort(output, "network-port-front", largeServer(), port(443), true);
                renderPort(output, "network-port-program", largeServer(), (map, lines) -> lines.links().stream()
                        .map(link -> lines.at(link.from())).filter(line -> line != null && line.what() instanceof
                        com.kubo.model.network.Program).findFirst().orElseThrow().what(), true);
                renderPort(output, "network-port-home", homeServer(true, java.util.Set.of(), false), port(8096), true);
                renderPort(output, "network-port-house", homeServer(false, java.util.Set.of(443), false), port(443), true);
                renderPort(output, "network-port-tunnel", homeServer(true, java.util.Set.of(), false),
                        (map, lines) -> map.edge().tunnels().get(0), true);
                renderPort(output, "network-port-passage", homeServer(true, java.util.Set.of(), false),
                        (map, lines) -> map.edge().tunnels().get(0).passages().get(0), true);
                renderPort(output, "network-port-members", homeServer(true, java.util.Set.of(), false),
                        (map, lines) -> map.edge().privates().get(0), true);
                renderMachine(output, "network-machine-crowded", machineServer(), -1, -1);
                renderMachine(output, "network-machine-pointed", exposedServer(), 258, 525);
                renderReading(output);
                renderConsole(output);
                renderFirstReading(output);
                renderPortCard(output);
                renderTrustedCard(output);
                renderSizes(output);
                render(output, "network-no-root", unreadServer(), -1);
                renderCard(output, "network-diagnose", diagnostics(null));
                renderCard(output, "network-diagnose-answered", diagnosticsAnswered());
                // A trace that stops: a quiet router that is fine, one rationing its replies, then nothing.
                renderCard(output, "network-diagnose-route", diagnostics(String.join(NEWLINE,
                        "HOST: server                      Loss%   Snt   Last   Avg  Best  Wrst StDev",
                        "  1.|-- 203.0.113.1                0.0%     3    0.4   0.5   0.3   0.7   0.1",
                        "  2.|-- ???                       100.0     3    0.0   0.0   0.0   0.0   0.0",
                        "  3.|-- 80.81.192.1               33.3%     3    9.8  10.2   9.8  10.6   0.4",
                        "  4.|-- 62.115.44.9                0.0%     3   18.1  18.4  17.9  19.0   0.4",
                        "  5.|-- ???                       100.0     3    0.0   0.0   0.0   0.0   0.0",
                        "  6.|-- ???                       100.0     3    0.0   0.0   0.0   0.0   0.0")));
                ConnectionsCard.Hands watching = new ConnectionsCard.Hands() {
                    @Override public void ban(String address, java.util.function.Consumer<String> done) { }
                    @Override public void whois(String address,
                            java.util.function.Consumer<String> answer) { }
                };
                // One address looked up, one already banned: the two states the card could not show before.
                ConnectionsCard everything = new ConnectionsCard(exposedServer(), "203.0.113.10", watching, true, true,
                        true, java.util.Set.of("193.32.162.8"), () -> { });
                everything.showForPreview("141.98.10.60", String.join("\n",
                        "inetnum:        141.98.10.0 - 141.98.10.255",
                        "netname:        LT-HOSTING",
                        "country:        LT",
                        "org-name:       UAB Host Baltic"), null);
                everything.know("86.15.2.9");
                renderCard(output, "network-connections", everything);
                // The same card with a filter on, which is how a busy server is actually read.
                ConnectionsCard inside = new ConnectionsCard(exposedServer(), "203.0.113.10", watching, true, true, true,
                        java.util.Set.of(), () -> { });
                inside.know("86.15.2.9");
                inside.showOnly("INSIDE");
                renderCard(output, "network-connections-inside", inside);
                renderCard(output, "network-firewall", firewallCard(REAL_UFW, null));
                renderCard(output, "network-firewall-zones", firewallCard(ZONES, null));
                FirewallCard kept = firewallCard(ZONES, null);
                kept.flowForPreview().pending(new FirewallFlow.Adding(false, "203.0.113.9", 443, "tcp"));
                renderCard(output, "network-firewall-zones-adding", kept);
                FirewallCard adding = firewallCard(REAL_UFW, null);
                adding.flowForPreview().pending(new FirewallFlow.Adding(true, "203.0.113.9", 9090, "tcp"));
                renderCard(output, "network-firewall-adding", adding);
                // Switching the whole thing off: everything listening becomes reachable, in one command.
                renderCard(output, "network-firewall-off", firewallCard(REAL_UFW, null, Boolean.FALSE));
                // And switching one on that has no rule for SSH, which closes the way back in at the next
                // connection rather than at the click.
                renderCard(output, "network-firewall-on", firewallCard(String.join(NEWLINE,
                        "Status: inactive"), null, Boolean.TRUE));
                // The one confirmation that asks for a number: the only rule letting SSH in, about to go.
                renderCard(output, "network-firewall-lockout", firewallCard(String.join(NEWLINE,
                        "Default: deny (incoming), allow (outgoing), disabled (routed)",
                        "Status: active",
                        "[ 1] 22/tcp                     ALLOW IN    Anywhere",
                        "[ 2] 80                         ALLOW IN    Anywhere",
                        "[ 3] 443                        ALLOW IN    Anywhere"), "22/tcp"));
                renderScreen(output, "network-blocked", blockedScreen());
                // The screen as it looks on a server with no sqlite3: the addresses fail2ban names, without
                // the dates or the counts, and the reason said rather than an empty table.
                renderScreen(output, "network-blocked-bare", bareBlockedScreen());
                renderNginx(output, "network-nginx", exposedServer().endpoints());
                renderNginxSite(output, "network-nginx-off", "old-shop");
                // The pointer on one port: the way through it lit, from the names down to the machine.
                renderNginxPointed(output, "network-nginx-pointed", "port 3000");
                // The screen mid-read: the commands going out, rather than a word saying READING that looks
                // exactly like a command that has hung.
                renderNginx(output, "network-nginx-reading", exposedServer().endpoints(), List.of(), List.of(
                        "LC_ALL=C ss -tnlpH",
                        "ip -j -o addr show",
                        "LC_ALL=C ufw status verbose | grep -i '^default:'; LC_ALL=C ufw status numbered",
                        "nginx -T",
                        "ls -1 /etc/nginx/sites-available /etc/nginx/sites-enabled",
                        "for C in /etc/letsencrypt/live/*/fullchain.pem; do openssl x509 -enddate -noout -in $C; done"));
                // A machine that serves the web with something Kubo does not read. The screen has to say which,
                // rather than leave an empty column to be read as a fault.
                renderNginx(output, "network-nginx-elsewhere", exposedServer().endpoints(),
                        com.kubo.model.network.WebServer.parse(
                                String.join(NEWLINE, "HAVE caddy", "RUN caddy", "HAVE haproxy")));
                // The same site with nothing listening on the port it forwards to: the 502 nobody sees coming.
                renderNginx(output, "network-nginx-broken", exposedServer().endpoints().stream()
                        .filter(endpoint -> endpoint.socket().port() != 3000).toList());
                renderCard(output, "network-new-site", newSiteCard());
                NewSiteCard secure = newSiteCard();
                secure.securityForPreview(com.kubo.model.network.SiteDraft.Security.HTTPS,
                        com.kubo.model.network.SiteDraft.RateLimit.STRICT);
                renderCard(output, "network-new-site-https", secure);
                NewSiteCard spa = newSiteCard();
                spa.showForPreview("app.example.com", com.kubo.model.network.SiteDraft.Preset.SPA, "/var/www/app/dist");
                renderCard(output, "network-new-site-spa", spa);
                // PHP behind HTTPS with the tightest limit, scrolled down to its extras: the drawing stays.
                NewSiteCard php = newSiteCard();
                php.showForPreview("blog.example.com", com.kubo.model.network.SiteDraft.Preset.PHP,
                        "/var/www/blog");
                php.securityForPreview(com.kubo.model.network.SiteDraft.Security.HTTPS,
                        com.kubo.model.network.SiteDraft.RateLimit.TIGHT);
                php.certificateForPreview("/etc/letsencrypt/live/blog.example.com/fullchain.pem");
                renderScrolledCard(output, "network-new-site-php", php);
                // A pool Nginx already has: the lanes fan out to its servers, one of them marked down.
                NewSiteCard pooled = newSiteCard();
                pooled.poolForPreview("backend_nodes", true);
                renderCard(output, "network-new-site-pool", pooled);
                NewSiteCard plainSpa = newSiteCard();
                plainSpa.showForPreview("docs.example.com", com.kubo.model.network.SiteDraft.Preset.STATIC,
                        "/var/www/docs");
                renderCard(output, "network-new-site-static", plainSpa);
                renderCard(output, "network-folder-picker", folderPicker());
                // The same picker while the server is still answering: the reading, not a word saying READING.
                com.kubo.ui.PathPicker reading = new com.kubo.ui.PathPicker("Pick the site's folder",
                        com.kubo.model.files.PathKind.FOLDER, (path, answer) -> { }, "/var/www/kubo",
                        chosen -> { }, () -> { });
                reading.readingForPreview("/var/www/kubo", 0.74);
                renderCard(output, "network-folder-reading", reading);
                // A folder the server would not open, and what the reader can do about it.
                com.kubo.ui.PathPicker refused = new com.kubo.ui.PathPicker("Pick the site's folder",
                        com.kubo.model.files.PathKind.FOLDER, (path, answer) -> answer.accept(
                                com.kubo.model.files.DirectoryListing.failed(path, "Permission denied")),
                        "/root/sites", chosen -> { }, () -> { });
                renderCard(output, "network-folder-refused", refused);
                renderCard(output, "network-certificate-picker", certificatePicker());
                GuardCard edge = new GuardCard(sampleJails(), java.time.Instant.now(), new GuardCard.Hands() {
                    @Override public void ban(String jail, String address) { }
                    @Override public void unban(String jail, String address) { }
                }, () -> { });
                List<com.kubo.model.network.Certificate> edgeCertificates =
                        new java.util.ArrayList<>(sampleCertificates());
                // The certificate on the user's own server: fifteen years left, and trusted by Cloudflare only.
                edgeCertificates.add(new com.kubo.model.network.Certificate("/etc/ssl/cloudflare/kubo.pem",
                        java.time.Instant.now().plus(java.time.Duration.ofDays(5468)),
                        "O=CloudFlare, Inc., OU=CloudFlare Origin CA, CN=CloudFlare Origin Certificate",
                        "C=US, O=CloudFlare, Inc., OU=CloudFlare Origin SSL Certificate Authority", ""));
                edge.showCertificates(edgeCertificates, java.time.Instant.now());
                renderCard(output, "network-edge", edge);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void render(Path output, String name, NetworkMap map, int select) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(map, select);
        scope.ports().freeze(2.4);
        scope.pictureForPreview().freeze(2.4);
        write(scene, output, name);
        scope.shutdown();
    }

    /**
     * The screen for its machine panel, with the pointer resting somewhere on the drawing.
     *
     * @param x where the pointer is on the drawing, or -1 for nowhere
     */
    private static void renderMachine(Path output, String name, NetworkMap map, double x, double y)
            throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(map, -1);
        scope.ports().freeze(2.4);
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        MachineMap drawing = scope.machineForPreview().mapForPreview();
        drawing.freeze(1.6);
        if (x >= 0) {
            drawing.pointForPreview(x, y, "203.0.113.10");
        }
        write(scene, output, name);
        scope.shutdown();
    }

    /**
     * A machine that is harder to draw: a public address that is not on any interface (the provider puts it in
     * front), a tunnel, one network with nine containers, and five resolvers.
     */
    private static NetworkMap machineServer() {
        NetworkMap base = exposedServer();
        List<com.kubo.model.network.Link> links = new java.util.ArrayList<>(List.of(
                new com.kubo.model.network.Link("lo", "UNKNOWN", "", 65536,
                        List.of(new com.kubo.model.network.Link.Address("127.0.0.1", 8, false))),
                new com.kubo.model.network.Link("ens3", "UP", "fa:16:3e:00:00:01", 1450,
                        List.of(new com.kubo.model.network.Link.Address("10.0.0.5", 24, false))),
                new com.kubo.model.network.Link("wg0", "UNKNOWN", "", 1420,
                        List.of(new com.kubo.model.network.Link.Address("10.8.0.1", 24, false))),
                new com.kubo.model.network.Link("br-aa11bb22cc33", "UP", "02:42:00:00:00:01", 1500,
                        List.of(new com.kubo.model.network.Link.Address("172.22.0.1", 16, false))),
                new com.kubo.model.network.Link("docker0", "DOWN", "02:42:00:00:00:02", 1500,
                        List.of(new com.kubo.model.network.Link.Address("172.17.0.1", 16, false)))));
        List<String> shop = List.of("shop-web", "shop-api", "shop-worker", "shop-cron", "shop-redis", "shop-db",
                "shop-search", "shop-mail", "shop-images");
        for (int i = 0; i < shop.size(); i++) {
            links.add(new com.kubo.model.network.Link("veth" + (1000 + i), "UP", "", 1500, List.of(),
                    "br-aa11bb22cc33"));
        }
        com.kubo.model.network.Identity identity = new com.kubo.model.network.Identity(links,
                List.of(new com.kubo.model.network.Route("default", "10.0.0.1", "ens3", "", 100)),
                new com.kubo.model.network.Resolvers(List.of("10.0.0.2", "1.1.1.1", "8.8.8.8", "9.9.9.9",
                        "2606:4700:4700::1111"), List.of(), com.kubo.model.network.Resolvers.RESOLVECTL),
                "198.51.100.7");
        com.kubo.model.network.Naming naming = com.kubo.model.network.Naming.of(identity, List.of(
                new com.kubo.model.docker.DockerNetwork("aa11bb22cc33dd", "shop_default", "bridge", "local",
                        shop)), null, java.util.Map.of(
                "shop-web", List.of(PortMapping.published("0.0.0.0", 8080, 80, "tcp")),
                "shop-api", List.of(PortMapping.exposedOnly(3000, "tcp")),
                "shop-redis", List.of(PortMapping.published("127.0.0.1", 6379, 6379, "tcp")),
                "shop-db", List.of(PortMapping.exposedOnly(5432, "tcp")),
                // Folded away, and still seen: a search engine published to the world.
                "shop-search", List.of(PortMapping.published("0.0.0.0", 9200, 9200, "tcp"))));
        return new NetworkMap(base.firewall(), base.vhosts(), base.endpoints(), base.pm2(), base.risks(),
                base.notes(), identity, java.util.Map.of(
                        "ens3", new com.kubo.model.network.Counter.Rate(52_000, 31_000),
                        "wg0", new com.kubo.model.network.Counter.Rate(900, 400),
                        "br-aa11bb22cc33", new com.kubo.model.network.Counter.Rate(41_000, 22_000)),
                base.jails(), base.certificates(), imaged(naming)).withTalks(base.talks());
    }

    /** The two cards the rail opens, over the screen they belong to. */
    /**
     * The Nginx screen where it actually lives: inside the window, with the map put away behind it.
     */
    private static void renderNginx(Path output, String name,
                                    List<com.kubo.model.network.Endpoint> listening) throws IOException {
        renderNginx(output, name, listening, List.of());
    }

    /**
     * @param servers what else serves the web here; when it holds no Nginx the screen shows those instead of
     *                sites, which is the only thing it can honestly do
     */
    private static void renderNginx(Path output, String name,
                                    List<com.kubo.model.network.Endpoint> listening,
                                    List<com.kubo.model.network.WebServer> servers) throws IOException {
        renderNginx(output, name, listening, servers, List.of());
    }

    /** The Nginx screen with one site picked, as if it had been clicked. */
    private static void renderNginxSite(Path output, String name, String site) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        NginxScreen screen = nginxScreen(exposedServer().endpoints());
        screen.selectForPreview(site);
        scope.showNginxForPreview(screen);
        screen.freezeForPreview();
        write(scene, output, name);
        scope.shutdown();
    }

    /** The Nginx screen with the pointer resting on one node of the route. */
    private static void renderNginxPointed(Path output, String name, String key) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        NginxScreen screen = nginxScreen(exposedServer().endpoints());
        scope.showNginxForPreview(screen);
        screen.freezeForPreview();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        screen.pointForPreview(key);
        write(scene, output, name);
        scope.shutdown();
    }

    /**
     * @param asking the commands already sent, for the screen as it looks while it is still reading
     */
    private static void renderNginx(Path output, String name,
                                    List<com.kubo.model.network.Endpoint> listening,
                                    List<com.kubo.model.network.WebServer> servers,
                                    List<String> asking) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        NginxScreen screen = servers.isEmpty() ? nginxScreen(listening) : emptyNginxScreen(servers);
        scope.showNginxForPreview(screen);
        screen.freezeForPreview();
        if (!asking.isEmpty()) {
            scope.screenReadingForPreview(asking.stream().map(command -> answer(command, 0, 40)).toList());
        }
        write(scene, output, name);
        scope.shutdown();
    }

    /**
     * The Nginx screen with a server that has a redirect, a proxy, a pool, a folder and a certificate: the
     * shape of every small VPS that outgrew one process.
     */
    /**
     * The form that writes a site, filled the way somebody would fill it, with the file it will write beside
     * it. The whole point of the card is that the file is readable before anything is written.
     */
    private static NewSiteCard newSiteCard() {
        NewSiteCard card = new NewSiteCard(new NewSiteCard.Hands() {
            @Override public void exists(String site, java.util.function.Consumer<Boolean> done,
                                         java.util.function.Consumer<String> unread) { }
            @Override public void create(com.kubo.model.network.SiteDraft draft,
                    java.util.function.Consumer<String> done) { }
            @Override public void delete(String site, java.util.function.Consumer<String> done) { }
            @Override public void pick(com.kubo.model.files.PathKind kind, String start,
                    java.util.function.Consumer<String> chosen) { }
        }, List.of(new com.kubo.model.network.Upstream("backend_nodes", "least_conn", List.of(
                        new com.kubo.model.network.Upstream.Member("10.0.0.11:3000", 1, false, false),
                        new com.kubo.model.network.Upstream.Member("10.0.0.12:3000", 1, false, false),
                        new com.kubo.model.network.Upstream.Member("10.0.0.13:3000", 1, true, false)))),
                exposedServer().endpoints(), () -> { }, () -> { });
        card.showForPreview("api.example.com www.api.example.com",
                com.kubo.model.network.SiteDraft.Preset.NODE, "3000");
        return card;
    }

    private static final String NEWLINE = String.valueOf((char) 10);

    /**
     * @param trace an mtr report to show as already answered, or null for the card as it opens
     */
    private static DiagnosticsCard diagnostics(String trace) {
        DiagnosticsCard card = new DiagnosticsCard(sampleIdentity(),
                java.util.Set.of(com.kubo.model.tools.Tool.PING, com.kubo.model.tools.Tool.DIG,
                        com.kubo.model.tools.Tool.MTR),
                new DiagnosticsCard.Hands() {
                    @Override public void probe(String title, java.util.function.Supplier<String> command,
                            java.util.function.Consumer<String> answer) { }
                    @Override public void openTools() { }
                }, () -> { });
        if (trace != null) {
            card.showForPreview("45.135.232.17", java.util.Map.of(ProbeMap.ROUTE, trace,
                    ProbeMap.PORT, "bash: connect: Connection timed out" + NEWLINE + "EXIT:124"));
        }
        card.mapForPreview().freeze(1.2);
        return card;
    }

    /**
     * The gateway and the internet answering, one resolver that does and one that does not, a host pinged and its
     * port open, and another resolver being asked.
     */
    private static DiagnosticsCard diagnosticsAnswered() {
        DiagnosticsCard card = diagnostics(null);
        String ping = String.join(NEWLINE, "3 packets transmitted, 3 received, 0% packet loss, time 2003ms",
                "rtt min/avg/max/mdev = 0.312/0.402/0.511/0.081 ms");
        String far = String.join(NEWLINE, "3 packets transmitted, 3 received, 0% packet loss, time 2003ms",
                "rtt min/avg/max/mdev = 11.1/12.4/13.9/1.1 ms");
        String host = String.join(NEWLINE, "3 packets transmitted, 3 received, 0% packet loss, time 2003ms",
                "rtt min/avg/max/mdev = 38.1/41.7/44.0/2.1 ms");
        String answered = String.join(NEWLINE, ";; ->>HEADER<<- opcode: QUERY, status: NOERROR, id: 4112",
                ";; ANSWER SECTION:", "example.com.\t\t3600\tIN\tA\t93.184.215.14", "", ";; Query time: 4 msec");
        String silent = ";; connection timed out; no servers could be reached";
        String open = "EXIT:0";
        card.showForPreview("shop.example.org", java.util.Map.of(
                ProbeMap.GATEWAY, ping,
                ProbeMap.INTERNET, far,
                ProbeMap.resolver("1.1.1.1"), answered,
                ProbeMap.resolver("8.8.8.8"), silent,
                ProbeMap.PING, host,
                ProbeMap.PORT, open));
        card.askingForPreview(ProbeMap.ROUTE);
        return card;
    }

    /** The UFW rules of a real server: two ways SSH gets in, and most rules written twice, once per family. */
    private static final String REAL_UFW = String.join(NEWLINE,
            "Default: deny (incoming), allow (outgoing), disabled (routed)",
            "Status: active",
            "[ 1] OpenSSH                    ALLOW IN    Anywhere",
            "[ 2] 80                         ALLOW IN    Anywhere",
            "[ 3] 443                        ALLOW IN    Anywhere",
            "[ 4] Nginx Full                 ALLOW IN    Anywhere",
            "[ 5] 3080                       DENY IN     Anywhere",
            "[ 6] 22/tcp                     ALLOW IN    Anywhere",
            "[ 7] OpenSSH (v6)               ALLOW IN    Anywhere (v6)",
            "[ 8] 80 (v6)                    ALLOW IN    Anywhere (v6)",
            "[ 9] 443 (v6)                   ALLOW IN    Anywhere (v6)",
            "[10] Nginx Full (v6)            ALLOW IN    Anywhere (v6)",
            "[11] 3080 (v6)                  DENY IN     Anywhere (v6)",
            "[12] 4444/tcp                   ALLOW IN    Anywhere",
            "[13] 5432/tcp                   ALLOW IN    203.0.113.24",
            "[14] 5432/tcp                   ALLOW IN    203.0.113.9");

    /**
     * @param deleting the rule whose delete is being asked about, or null for none
     */
    private static FirewallCard firewallCard(String ufw, String deleting) {
        return firewallCard(ufw, deleting, null);
    }

    /**
     * @param switching TRUE for the confirmation shown before switching the firewall on, FALSE before switching
     *                  it off, null for neither
     */
    private static FirewallCard firewallCard(String ufw, String deleting, Boolean switching) {
        FirewallCard card = new FirewallCard(rules(ufw), "203.0.113.10",
                new FirewallCard.Hands() {
                    @Override public void allowFrom(String source, int port,
                            com.kubo.model.server.ListeningPort.Protocol protocol) { }
                    @Override public void denyFrom(String source, int port,
                            com.kubo.model.server.ListeningPort.Protocol protocol) { }
                    @Override public void delete(com.kubo.model.network.Firewall.RuleGroup group) { }
                    @Override public void setOn(boolean on) { }
                }, 22, exposedServer().endpoints(), com.kubo.model.network.Edge.OPEN, () -> { });
        card.flowForPreview().freeze(1.4);
        if (deleting != null) {
            card.askForPreview(deleting);
        }
        if (switching != null) {
            card.askToSwitchForPreview(switching);
        }
        return card;
    }

    /** A picker opened on a folder, with what is in it, one entry picked. */
    private static com.kubo.ui.PathPicker pathPicker(String title, com.kubo.model.files.PathKind kind,
                                                     String folder, List<com.kubo.model.files.RemoteEntry> entries,
                                                     int pick) {
        com.kubo.ui.PathPicker picker = new com.kubo.ui.PathPicker(title, kind, (path, done) -> { }, folder,
                chosen -> { }, () -> { });
        picker.showForPreview(folder, entries, pick);
        return picker;
    }

    private static com.kubo.model.files.RemoteEntry entry(String folder, String name,
                                                          com.kubo.model.files.RemoteEntry.Type type) {
        return new com.kubo.model.files.RemoteEntry(name, folder + "/" + name, type, 4096, java.time.Instant.now(),
                "rwxr-xr-x", "root", "root", "", type == com.kubo.model.files.RemoteEntry.Type.DIRECTORY ? 3
                : com.kubo.model.files.RemoteEntry.UNKNOWN, true);
    }

    private static com.kubo.ui.PathPicker folderPicker() {
        String folder = "/var/www";
        List<com.kubo.model.files.RemoteEntry> entries = new java.util.ArrayList<>();
        for (String name : List.of("example", "html", "kubo", "old-shop", "shared")) {
            entries.add(entry(folder, name, com.kubo.model.files.RemoteEntry.Type.DIRECTORY));
        }
        entries.add(entry(folder, "robots.txt", com.kubo.model.files.RemoteEntry.Type.FILE));
        return pathPicker("Pick the site's folder", com.kubo.model.files.PathKind.FOLDER, folder, entries, 0);
    }

    /** Where Let's Encrypt keeps one certificate: four links and a README, only some of them certificates. */
    private static com.kubo.ui.PathPicker certificatePicker() {
        String folder = "/etc/letsencrypt/live/api.example.com";
        List<com.kubo.model.files.RemoteEntry> entries = List.of(
                entry(folder, "cert.pem", com.kubo.model.files.RemoteEntry.Type.LINK),
                entry(folder, "chain.pem", com.kubo.model.files.RemoteEntry.Type.LINK),
                entry(folder, "fullchain.pem", com.kubo.model.files.RemoteEntry.Type.LINK),
                entry(folder, "privkey.pem", com.kubo.model.files.RemoteEntry.Type.LINK),
                entry(folder, "README", com.kubo.model.files.RemoteEntry.Type.FILE));
        com.kubo.ui.PathPicker picker = pathPicker("Pick the certificate", com.kubo.model.files.PathKind.CERTIFICATE,
                folder, entries, 2);
        // What the server said when fullchain.pem was picked: its armour line, and only that.
        picker.knowForPreview(folder + "/fullchain.pem", "-----BEGIN CERTIFICATE-----");
        return picker;
    }

    /** The screen as it looks on a machine with no Nginx: no sites, and what is there named instead. */
    private static NginxScreen emptyNginxScreen(List<com.kubo.model.network.WebServer> servers) {
        NginxScreen screen = new NginxScreen(new NginxScreen.Hands() {
            @Override public void enable(String site, java.util.function.Consumer<String> done) { }
            @Override public void disable(String site, java.util.function.Consumer<String> done) { }
            @Override public void test(java.util.function.Consumer<String> done) { }
            @Override public void reload(java.util.function.Consumer<String> done) { }
            @Override public void readFile(String path, java.util.function.Consumer<String> done) { }
            @Override public void readLog(String path, java.util.function.Consumer<String> done) { }
            @Override public void back() { }
            @Override public void reread() { }
            @Override public void newSite() { }
            @Override public void showPort(int port) { }
            @Override public void browse(String path) { }
            @Override public void edit(String path) { }
        });
        screen.setServers(servers);
        screen.show(com.kubo.model.network.NginxSites.none(), List.of(), List.of(), List.of(), List.of());
        return screen;
    }

    /** Every address the server has shut out, sorted by who keeps coming back. */
    private static BlockedScreen blockedScreen() {
        BlockedScreen screen = new BlockedScreen(new BlockedScreen.Hands() {
            @Override public void whois(String address,
                    java.util.function.Consumer<com.kubo.model.network.WhoisSummary> done) { }
            @Override public void release(com.kubo.model.network.BlockedAddress one,
                    java.util.function.Consumer<String> done) { }
            @Override public void export(List<com.kubo.model.network.BlockedAddress> blocked,
                    java.util.function.BiConsumer<Boolean, String> done) { }
            @Override public void back() { }
            @Override public void reread() { }
        }, java.time.Instant.ofEpochSecond(1758700000));
        screen.showForPreview(com.kubo.network.GuardCommands.parseHistory(String.join(NEWLINE,
                        "@@current",
                        "45.135.232.17|sshd|1758696400|600|11",
                        "45.135.232.18|sshd|1758699100|600|7",
                        "91.0.0.4|sshd|1758699600|600|1",
                        "20.114.5.33|nginx-bad|1758699000|3600|3",
                        "@@history",
                        "45.135.232.17|nginx-bad|1758699900|3600|2|1",
                        "45.135.232.90|sshd|1758600000|600|4|4",
                        "8.42.77.190|sshd|1758500000|600|1|1")),
                java.util.Map.of(
                        "45.135.232.17", com.kubo.model.network.WhoisSummary.parse(String.join(NEWLINE,
                                "netname:        NL-SERVERION", "country:        NL",
                                "org-name:       Serverion BV")),
                        "20.114.5.33", com.kubo.model.network.WhoisSummary.parse(String.join(NEWLINE,
                                "netname:        MSFT", "country:        US",
                                "org-name:       Microsoft Corporation"))),
                "");
        return screen;
    }

    /** Everything fail2ban names, on a machine whose database could not be read. */
    private static BlockedScreen bareBlockedScreen() {
        BlockedScreen screen = new BlockedScreen(new BlockedScreen.Hands() {
            @Override public void whois(String address,
                    java.util.function.Consumer<com.kubo.model.network.WhoisSummary> done) { }
            @Override public void release(com.kubo.model.network.BlockedAddress one,
                    java.util.function.Consumer<String> done) { }
            @Override public void export(List<com.kubo.model.network.BlockedAddress> blocked,
                    java.util.function.BiConsumer<Boolean, String> done) { }
            @Override public void back() { }
            @Override public void reread() { }
        }, java.time.Instant.ofEpochSecond(1758700000));
        List<com.kubo.model.network.BlockedAddress> bare = new java.util.ArrayList<>();
        for (String address : List.of("187.251.123.104", "168.232.66.60", "20.157.117.15", "122.3.179.176",
                "45.198.224.120", "78.38.94.140")) {
            bare.add(new com.kubo.model.network.BlockedAddress(address, "sshd",
                    com.kubo.model.network.BlockedAddress.Source.FAIL2BAN, null, null, 1, 0, true));
        }
        screen.showForPreview(bare, java.util.Map.of(),
                "sqlite3 is not installed: no ban history.");
        return screen;
    }

    private static NginxScreen nginxScreen(List<com.kubo.model.network.Endpoint> listening) {
        NginxScreen screen = new NginxScreen(new NginxScreen.Hands() {
            @Override public void enable(String site, java.util.function.Consumer<String> done) { }
            @Override public void disable(String site, java.util.function.Consumer<String> done) { }
            @Override public void test(java.util.function.Consumer<String> done) { }
            @Override public void reload(java.util.function.Consumer<String> done) { }
            @Override public void readFile(String path, java.util.function.Consumer<String> done) { }
            @Override public void readLog(String path, java.util.function.Consumer<String> done) {
                done.accept(String.join("\n",
                        "45.135.232.17 - - [23/Sep/2026:10:04:11 +0000] \"GET / HTTP/1.1\" 200 5312 \"-\" \"-\"",
                        "86.15.2.9 - - [23/Sep/2026:10:04:12 +0000] \"GET /api/v1/health HTTP/1.1\" 200 18 \"-\" \"-\"",
                        "91.0.0.4 - - [23/Sep/2026:10:04:14 +0000] \"GET /wp-login.php HTTP/1.1\" 404 162 \"-\" \"-\"",
                        "20.114.5.33 - - [23/Sep/2026:10:04:19 +0000] \"POST /api/v1/orders HTTP/1.1\" 502 166 \"-\" \"-\"",
                        "8.42.77.190 - - [23/Sep/2026:10:04:21 +0000] \"GET /static/app.css HTTP/1.1\" 200 41233 \"-\" \"-\"",
                        "141.98.10.60 - - [23/Sep/2026:10:04:25 +0000] \"GET / HTTP/1.1\" 301 169 \"-\" \"-\""));
            }
            @Override public void reread() { }
            @Override public void newSite() { }
            @Override public void showPort(int port) { }
            @Override public void browse(String path) { }
            @Override public void edit(String path) { }
            @Override public void back() { }
        });
        screen.setMachine("shop-prod");
        String config = """
                # configuration file /etc/nginx/nginx.conf:
                http {
                    upstream backend_nodes {
                        least_conn;
                        server 127.0.0.1:3000 weight=2;
                        server 127.0.0.1:3001;
                        server 127.0.0.1:3002 down;
                    }
                }

                # configuration file /etc/nginx/sites-enabled/shop:
                server {
                    listen 80;
                    server_name example.com www.example.com;
                    return 301 https://$host$request_uri;
                }

                server {
                    listen 443 ssl;
                    server_name example.com www.example.com;
                    ssl_certificate /etc/letsencrypt/live/example.com/fullchain.pem;
                    access_log /var/log/nginx/shop.access.log;

                    location / {
                        proxy_pass http://127.0.0.1:3000;
                        proxy_set_header Host $host;
                    }

                    location /api/v1 {
                        proxy_pass http://backend_nodes;
                    }

                    location /ws {
                        proxy_pass http://127.0.0.1:8081;
                        proxy_set_header Upgrade $http_upgrade;
                        proxy_set_header Connection "upgrade";
                    }

                    location /static {
                        alias /var/www/assets;
                    }
                }

                # configuration file /etc/nginx/sites-available/old-shop:
                server {
                    listen 80;
                    server_name shop.example.com;
                    root /var/www/old-shop;

                    location / {
                        try_files $uri $uri/ =404;
                    }

                    location /checkout {
                        proxy_pass http://127.0.0.1:4100;
                    }
                }
                """;
        com.kubo.model.network.NginxSites sites = new com.kubo.model.network.NginxSites(
                List.of("default", "shop", "kubo.example.com", "old-shop"),
                List.of("shop", "kubo.example.com"),
                java.util.Map.of("shop", List.of("example.com", "www.example.com"),
                        "kubo.example.com", List.of("kubo.example.com"),
                        "old-shop", List.of("shop.example.com")));
        screen.show(sites,
                com.kubo.network.NetworkCommands.parseNginx(config),
                com.kubo.network.NetworkCommands.parseUpstreams(config),
                List.of(new com.kubo.model.network.Certificate(
                        "/etc/letsencrypt/live/example.com/fullchain.pem",
                        java.time.Instant.now().plus(java.time.Duration.ofDays(28)),
                        "CN=example.com", "Let's Encrypt", "")),
                listening);
        return screen;
    }

    /** A card scrolled to its bottom, for what stays in sight while it scrolls. */
    private static void renderScrolledCard(Path output, String name, javafx.scene.layout.Region card)
            throws IOException {
        NetworkScope scope = new NetworkScope();
        StackPane holder = new StackPane(scope, card);
        Scene scene = new Scene(Scenery.behind(holder), 1248, 760, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        if (card.lookup(".kcard-scroll") instanceof javafx.scene.control.ScrollPane scroll) {
            scroll.setVvalue(1);
        }
        scene.getRoot().layout();
        write(scene, output, name);
        scope.shutdown();
    }

    /** A screen that takes the whole window. */
    private static void renderScreen(Path output, String name, javafx.scene.layout.Region screen) throws IOException {
        Scene scene = new Scene(Scenery.behind(screen), 1365, 767, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        write(scene, output, name);
    }

    private static void renderCard(Path output, String name, javafx.scene.layout.Region card) throws IOException {
        NetworkScope scope = new NetworkScope();
        StackPane holder = new StackPane(scope, card);
        Scene scene = new Scene(Scenery.behind(holder), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        write(scene, output, name);
        scope.shutdown();
    }

    /** The screen while a reading is in flight, with the log opened under it. */
    private static void renderReading(Path output) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        // Just after root was turned on: a reading somebody is waiting on, answer by answer.
        scope.readingForPreview(List.of(
                answer(com.kubo.network.LinkCommands.MACHINE, 0, 118),
                answer(com.kubo.network.NetworkCommands.PM2, 0, 41),
                answer(com.kubo.network.FirewallCommands.DETECT, 0, 17),
                answer(com.kubo.network.FirewallCommands.UFW, 0, 63),
                answer(com.kubo.network.NetworkCommands.NGINX, 1, 212)));
        scene.getRoot().layout();
        write(scene, output, "network-reading");
        scope.shutdown();
    }

    /** The very first reading of a session, before there is any tree to show. */
    private static void renderFirstReading(Path output) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.readingForPreview(List.of(answer(com.kubo.network.LinkCommands.MACHINE, 0, 124),
                answer(com.kubo.network.NetworkCommands.PM2, 0, 38)));
        scope.ports().freeze(2.4);
        write(scene, output, "network-loading");
        scope.shutdown();
    }

    /** What was sent to the server, then its shell, under the map. */
    private static void renderConsole(Path output) throws IOException {
        for (boolean shell : new boolean[]{false, true}) {
            NetworkScope scope = new NetworkScope();
            Scene scene = new Scene(Scenery.behind(scope), 1365, 767, Color.web("#050508"));
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            scope.showForPreview(exposedServer(), -1);
            scope.ports().freeze(2.4);
            if (shell) {
                scope.showShellForPreview(List.of("$ apt update", "Hit:1 http://deb.debian.org/debian bookworm InRelease",
                        "Reading package lists... Done", "142 packages can be upgraded.", "[sudo] password for deploy: "));
            } else {
                scope.showLogForPreview(java.util.stream.Stream.of(answer("ss -Htulpn", 0, 118), answer("pm2 jlist", 0, 412),
                        answer("ufw status verbose", 1, 17), answer("nginx -T", 0, 63), answer("fail2ban-client status", 127, 9))
                        .map(entry -> new com.kubo.command.CommandService.Logged(entry, com.kubo.command.CommandService.Origin.NETWORK, false)).toList());
            }
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            write(scene, output, shell ? "network-shell" : "network-log");
            scope.shutdown();
        }
    }

    /** The narrowest window the screen is made for, and a wide one: the same words, at the same size. */
    private static void renderSizes(Path output) throws IOException {
        renderSize(output, "network-narrow", homeServer(true, java.util.Set.of(), false), 1040, 700);
        renderSize(output, "network-laptop", exposedServer(), 1366, 768);
        renderSize(output, "network-wide", exposedServer(), 1920, 1080);
        renderSize(output, "network-many", manyPorts(), 1366, 768);
    }

    /**
     * A server told line by line: "tcp 0.0.0.0 3080 pm2 shop", or "box - 5432 docker shop-base" for a port only its
     * network reaches, 0 for none, or "net payments closed 10.201.0.0/24 shop-api,shop-base" for a network; then who
     * talks to whom.
     *
     * @param calls "443 > 3080 x4" from the port of who calls, or its name, to the port or the name of what answers;
     *              "3080 > 27017@52.1.2.3 x3" for what is outside
     */
    private static NetworkMap told(String ufw, List<String> lines, List<Integer> visited, List<String> calls) {
        Firewall firewall = rules(ufw);
        List<Endpoint> endpoints = new java.util.ArrayList<>();
        java.util.Map<String, com.kubo.model.network.Program> within = new java.util.HashMap<>();
        List<com.kubo.model.docker.DockerNetwork> nets = new java.util.ArrayList<>();
        java.util.Map<String, List<PortMapping>> ports = new java.util.HashMap<>();
        for (String line : lines) {
            String[] one = line.split(" ");
            if (one[0].equals("net")) {
                nets.add(new com.kubo.model.docker.DockerNetwork("id-" + one[1], one[1], "bridge", "local", List.of(one[4]
                        .split(",")), one[3], one[3].replaceAll("0/\\d+$", "1"), one[2].equals("closed"), java.util.Map.of()));
                continue;
            }
            // One process for each name, however many ports it holds.
            int pid = 600 + Math.floorMod(one[4].hashCode(), 9000);
            com.kubo.model.network.ServiceOwner.Kind kind = com.kubo.model.network.ServiceOwner.Kind.valueOf(one[3]
                    .toUpperCase(java.util.Locale.ROOT));
            if (one[0].equals("box")) {
                within.put(one[4], com.kubo.model.network.Program.container(one[4]));
                ports.put(one[4], one[2].equals("0") ? List.of() : List.of(PortMapping.exposedOnly(Integer.parseInt(one[2]), "tcp")));
                continue;
            }
            if (kind == com.kubo.model.network.ServiceOwner.Kind.DOCKER) {
                ports.put(one[4], java.util.Arrays.stream(one[2].split(",")).map(Integer::parseInt).map(port -> PortMapping
                        .published(one[1], port, port, "tcp")).toList());
            }
            for (String number : one[2].split(",")) {
                ListeningSocket socket = new ListeningSocket(new ListeningPort(Protocol.valueOf(one[0]
                        .toUpperCase(java.util.Locale.ROOT)), one[1], Integer.parseInt(number), one[4]), pid);
                endpoints.add(new Endpoint(socket, new com.kubo.model.network.ServiceOwner(kind, one[4], "", one[4], pid),
                        List.of(), Endpoint.reachOf(socket, firewall)));
            }
        }
        com.kubo.model.network.Programs programs = new com.kubo.model.network.Programs(endpoints,
                new com.kubo.model.network.Kin(java.util.Map.of(), List.of()));
        List<com.kubo.model.network.Talks.Visit> visits = visited.stream().map(port ->
                new com.kubo.model.network.Talks.Visit("203.0.113." + port % 200, "", com.kubo.model.network.Naming.Place
                        .INTERNET, programs.at(port).orElseThrow(), port, 1 + port % 3)).toList();
        List<com.kubo.model.network.Talks.Call> inside = new java.util.ArrayList<>();
        List<com.kubo.model.network.Talks.Away> away = new java.util.ArrayList<>();
        for (String call : calls) {
            String[] one = call.split(" ");
            com.kubo.model.network.Program from = one[0].matches("[0-9]+") ? programs.at(Integer.parseInt(one[0]))
                    .orElseThrow() : within.getOrDefault(one[0], new com.kubo.model.network.Program(com.kubo.model.network
                    .ServiceOwner.Kind.SYSTEM, one[0], 0));
            int count = Integer.parseInt(one[3].substring(1));
            if (one[2].contains("@")) {
                String[] to = one[2].split("@");
                away.add(new com.kubo.model.network.Talks.Away(from, Integer.parseInt(to[0]), com.kubo.model.network.Naming
                        .Place.INTERNET, java.util.Arrays.stream(to[1].split(",")).map(address -> new com.kubo.model.network
                        .Talks.Spot(address, "", count)).toList()));
            } else if (one[2].contains(":")) {
                String[] to = one[2].split(":");
                inside.add(new com.kubo.model.network.Talks.Call(from, within.get(to[0]), Integer.parseInt(to[1]), true,
                        count));
            } else {
                int port = Integer.parseInt(one[2]);
                inside.add(new com.kubo.model.network.Talks.Call(from, programs.at(port).orElseThrow(), port, false,
                        count));
            }
        }
        List<Risk> risks = endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream).toList();
        return new NetworkMap(firewall, List.of(), endpoints, List.of(), risks, List.of(), sampleIdentity(), sampleRates(),
                List.of(), List.of(), imaged(com.kubo.model.network.Naming.of(sampleIdentity(), nets, null, ports)))
                .withTalks(new com.kubo.model.network.Talks(visits, inside, away));
    }

    /** What firewalld says of a server: a zone for its containers, one for those who come by a tunnel, and the internet's. */
    private static final String ZONES = """
            default via 203.0.113.1 dev eth0 proto static
            @links br-4f2a docker0 eth0 lo wg0
            @default public
            running
            ---
            docker (active)
              target: ACCEPT
              interfaces: br-4f2a docker0
              sources: \s
              services: \s
              ports: \s
              rich rules: \s
            \trule family="ipv4" source address="172.20.0.0/16" port port="9091" protocol="tcp" drop

            internal (active)
              target: default
              interfaces: wg0
              sources: \s
              services: ssh
              ports: 5432/tcp 9091/tcp
              rich rules: \s

            public (default, active)
              target: default
              interfaces: eth0
              sources: \s
              services: ssh http https
              ports: 8000-8010/tcp
              rich rules: \s
            \trule family="ipv4" source address="203.0.113.24" port port="27017" protocol="tcp" accept
            \trule family="ipv4" source address="198.51.100.0/24" drop

            @service ssh
            <port protocol="tcp" port="22"/>
            @service http
            <port protocol="tcp" port="80"/>
            @service https
            <port protocol="tcp" port="443"/>
            """;

    /** As ufw prints them, or firewalld. */
    private static Firewall rules(String text) {
        return text.contains("---") ? FirewallCommands.parseFirewalld(text) : FirewallCommands.parseUfw(text);
    }

    /** Behind firewalld, where a port is open to those who come by one way and shut to the others. */
    static NetworkMap zonesServer() {
        return told(ZONES, List.of("tcp 0.0.0.0 22 system sshd", "tcp 0.0.0.0 80,443 system nginx", "tcp 0.0.0.0 5432 system postgres",
                "tcp 0.0.0.0 27017 system mongod", "tcp 0.0.0.0 9091 system cockpit", "tcp 0.0.0.0 8001 pm2 shop", "tcp 0.0.0.0 3306 system mariadbd",
                "tcp 127.0.0.1 6379 system redis-server", "tcp 0.0.0.0 9443 docker portainer"), List.of(22, 443),
                List.of("443 > 8001 x4", "8001 > 5432 x3", "8001 > 6379 x2"));
    }

    /** A shop with a network in front and a closed one behind, and a few things that are on the usual ones. */
    static NetworkMap netServer() {
        return told("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("tcp 0.0.0.0 22 system sshd", "tcp 0.0.0.0 80,443 docker shop-web", "tcp 0.0.0.0 9091 system cockpit",
                "tcp 127.0.0.1 3306 system mariadbd", "tcp 127.0.0.1 25 system exim4", "tcp 127.0.0.1 3001 docker grafana",
                "box - 3000 docker shop-api", "box - 5432 docker shop-db", "box - 6379 docker shop-cache", "box - 0 docker shop-worker",
                "box - 9090 docker prometheus", "box - 9100 docker node-exporter", "box - 8025 docker mailbox",
                "net shop_front open 172.20.0.0/16 shop-web,shop-api", "net shop_back closed 10.201.0.0/24 shop-api,shop-db,shop-cache,"
                        + "shop-worker,mailbox", "net metrics_default open 172.19.0.0/16 grafana,prometheus,node-exporter"),
                List.of(22, 443), List.of("443 > shop-api:3000 x4", "shop-api > shop-db:5432 x3", "shop-api > shop-cache:6379 x2",
                        "shop-worker > shop-db:5432 x1", "3001 > prometheus:9090 x1", "prometheus > node-exporter:9100 x1"));
    }

    /** Twelve stacks behind one proxy, each with a closed network of its own. */
    static NetworkMap netsServer() {
        List<String> lines = new java.util.ArrayList<>(List.of("tcp 0.0.0.0 22 system sshd", "tcp 0.0.0.0 80,443 docker traefik",
                "tcp 127.0.0.1 9000 docker portainer"));
        List<String> calls = new java.util.ArrayList<>();
        List<String> behind = new java.util.ArrayList<>(List.of("traefik", "portainer"));
        List<String> names = List.of("shop", "billing", "wiki", "tickets", "calendar", "photos", "paperless", "chat", "crm", "intranet",
                "forms", "reports");
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            behind.add(name + "-web");
            lines.addAll(List.of("box - " + (3000 + i) + " docker " + name + "-web", "box - 5432 docker " + name + "-db",
                    "box - 6379 docker " + name + "-cache", "box - 0 docker " + name + "-worker", "net " + name + "_private closed 10.201."
                            + i + ".0/24 " + name + "-web," + name + "-db," + name + "-cache," + name + "-worker"));
            calls.addAll(List.of("443 > " + name + "-web:" + (3000 + i) + " x" + (1 + i % 4), name + "-web > " + name + "-db:5432 x2"));
            if (i % 3 == 0) {
                calls.addAll(List.of(name + "-web > " + name + "-cache:6379 x1", name + "-worker > " + name + "-db:5432 x1"));
            }
        }
        lines.add("net proxy open 172.30.0.0/16 " + String.join(",", behind));
        return told("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """, lines, List.of(22, 443), calls);
    }

    static Object net(NetworkMap map, String name) {
        return map.naming().networks().stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow();
    }

    /** A proxy, an application and its bases, with what comes with Linux: most rented servers look like this one. */
    private static NetworkMap shopServer() {
        return told("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """, List.of("tcp 0.0.0.0 22 system sshd", "tcp 0.0.0.0 80,443 system nginx", "tcp 0.0.0.0 3080 pm2 Shop",
                "tcp 0.0.0.0 5355 system systemd-resolve", "udp 0.0.0.0 5355 system systemd-resolve",
                "tcp 127.0.0.1 25 system exim4", "tcp 127.0.0.53 53 system systemd-resolve",
                "udp 127.0.0.53 53 system systemd-resolve", "tcp 127.0.0.1 3090 system node",
                "tcp 127.0.0.1 3306 system mariadbd", "tcp 127.0.0.1 5432 system postgres",
                "tcp 127.0.0.1 6379 docker shop-redis", "tcp 127.0.0.1 8787 system shop-core",
                "tcp 127.0.0.1 27017 system mongodb", "box - 5432 docker shop-local-postgres",
                "box - 6379 docker shop-local-redis", "box - 27017 docker shop-local-mongo"), List.of(22, 443),
                List.of("443 > 3080 x4", "3080 > 6379 x2", "3080 > 27017@198.51.100.4,198.51.100.5,198.51.100.6 x1",
                        "8787 > shop-local-postgres:5432 x3", "8787 > shop-local-redis:6379 x1",
                        "8787 > shop-local-mongo:27017 x2"));
    }

    /** A machine that holds everything of a small company: sixty ports, and as many calls between them. */
    private static NetworkMap largeServer() {
        List<String> lines = new java.util.ArrayList<>(List.of("tcp 0.0.0.0 22 system sshd",
                "tcp 0.0.0.0 80,443 system nginx", "tcp 0.0.0.0 25,465,587 system postfix",
                "tcp 0.0.0.0 143,993,4190 system dovecot", "tcp 0.0.0.0 8443 docker keycloak",
                "tcp 0.0.0.0 3478,5349 system coturn", "udp 0.0.0.0 3478 system coturn",
                "udp 0.0.0.0 " + String.join(",", java.util.stream.IntStream.rangeClosed(49160, 49200)
                        .mapToObj(String::valueOf).toList()) + " system coturn",
                "tcp 0.0.0.0 9090 docker prometheus", "tcp 0.0.0.0 3000 docker grafana", "tcp 0.0.0.0 5355 system systemd-resolve",
                "tcp 0.0.0.0 9100 system node_exporter", "tcp 0.0.0.0 10050 system zabbix_agentd",
                "tcp 127.0.0.1 5432 system postgres", "tcp 127.0.0.1 3306 system mariadbd", "tcp 127.0.0.1 6379 system redis-server",
                "tcp 127.0.0.1 5672,15672,25672 docker rabbitmq", "tcp 127.0.0.1 9200,9300 docker elasticsearch",
                "tcp 127.0.0.1 53 system named", "tcp 127.0.0.1 953 system named", "tcp 127.0.0.1 631 system cupsd",
                "tcp 127.0.0.1 11332,11333,11334 system rspamd", "tcp 127.0.0.1 9000 docker minio",
                "tcp 127.0.0.1 8125 system netdata", "tcp 127.0.0.1 19999 system netdata", "tcp 127.0.0.1 6010 system sshd",
                "tcp 127.0.0.1 9187 system postgres_exporter", "tcp 127.0.0.1 9121 system redis_exporter",
                "tcp 127.0.0.1 9113 system nginx-exporter", "tcp 127.0.0.1 9104 system mysqld_exporter",
                "box - 5432 docker keycloak-db", "box - 6379 docker paperless-broker", "box - 5432 docker paperless-db",
                "box - 2283 docker immich-machine-learning", "box - 5432 docker immich-db"));
        List<String> calls = new java.util.ArrayList<>(List.of("9090 > 9100 x1", "9090 > 9187 x1", "9090 > 9121 x1",
                "9090 > 9113 x1", "9090 > 9104 x1", "3000 > 9090 x2", "9187 > 5432 x1", "9121 > 6379 x1", "9104 > 3306 x1",
                "443 > 8443 x2", "443 > 3000 x1", "8443 > keycloak-db:5432 x4", "25 > 11332 x1", "25 > 143 x0",
                "11332 > 6379 x2", "rsync > 22@198.51.100.77 x1", "25 > 25@198.51.100.12,198.51.100.13 x2"));
        for (int i = 0; i < 12; i++) {
            String name = List.of("shop-web", "shop-api", "shop-worker", "billing", "crm", "intranet", "wiki", "tickets",
                    "chat", "calendar", "paperless", "immich").get(i);
            lines.add("tcp 127.0.0.1 " + (4000 + i) + (i % 3 == 0 ? " docker " : " pm2 ") + name);
            if (i != 2) {
                calls.add("443 > " + (4000 + i) + " x" + i % 4);
            }
            calls.add((4000 + i) + " > " + (i == 10 ? "paperless-db:5432" : i == 11 ? "immich-db:5432" : i % 4 == 3 ? "3306"
                    : "5432") + " x" + (1 + i % 3));
            if (i < 4) {
                calls.add((4000 + i) + " > 6379 x1");
                calls.add((4000 + i) + " > 5672 x1");
            }
        }
        calls.addAll(List.of("4001 > 9200 x2", "4001 > 9000 x1", "4003 > 443@198.51.100.30 x1", "4001 > 443@198.51.100.31 x2",
                "4002 > 587 x1", "4010 > paperless-broker:6379 x1", "4011 > immich-machine-learning:2283 x1",
                "4008 > 4009 x1", "4009 > 4008 x1"));
        return told("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    203.0.113.24
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                [ 3] 25,465,587/tcp             ALLOW IN    Anywhere
                [ 4] 143,993,4190/tcp           ALLOW IN    Anywhere
                [ 5] 3478/tcp                   ALLOW IN    Anywhere
                [ 6] 3478/udp                   ALLOW IN    Anywhere
                [ 7] 5349/tcp                   ALLOW IN    Anywhere
                [ 8] 49160:49200/udp            ALLOW IN    Anywhere
                """, lines, List.of(22, 443, 993, 25), calls);
    }

    /** Thirty containers, each on its own port of the house: more than the tile holds. */
    private static NetworkMap manyPorts() {
        NetworkMap home = homeServer(true, java.util.Set.of(), false);
        List<Endpoint> all = new java.util.ArrayList<>(home.endpoints());
        for (int i = 0; i < 30; i++) {
            all.add(home.edge().judge(new Endpoint(socket("0.0.0.0", 9000 + i * 7, "app" + i, 3000 + i),
                    com.kubo.model.network.ServiceOwner.system("app" + i, 3000 + i), List.of(), Endpoint.Reach.OPEN)));
        }
        return new NetworkMap(home.firewall(), home.vhosts(), all, home.pm2(), home.risks(), home.notes(),
                home.identity(), home.rates(), home.jails(), home.certificates(), home.naming(), home.edge());
    }

    private static void renderSize(Path output, String name, NetworkMap map, double wide, double tall)
            throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), wide, tall, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(map, -1);
        scope.ports().freeze(2.4);
        write(scene, output, name);
        scope.shutdown();
    }

    private static java.util.function.BiFunction<NetworkMap, ServerLines, Object> port(int number) {
        return (map, lines) -> map.endpoints().stream().filter(one -> one.port() == number).findFirst().orElseThrow();
    }

    private static Object within(ServerLines lines, int number) {
        return lines.groups().stream().flatMap(group -> group.lines().stream()).map(ServerLines.Line::what)
                .filter(what -> what instanceof ServerLines.Within one && one.port() == number).findFirst().orElseThrow();
    }

    /** The screen with something chosen on it, and what its picture says once somebody has listened for a minute. */
    private static void renderPort(Path output, String name, NetworkMap map, java.util.function.BiFunction<NetworkMap,
            ServerLines, Object> what, boolean heard) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1366, 768, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(map, -1);
        scope.wayForPreview(what.apply(map, scope.ports().lines()));
        scope.pictureForPreview().know("203.0.113.22");
        if (heard) {
            scope.pictureForPreview().hear(sampleVoices(scope.pictureForPreview().talks()));
        }
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.ports().freeze(2.4);
        scope.pictureForPreview().freeze(2.4);
        write(scene, output, name);
        scope.shutdown();
    }

    /** A last minute for each of them: one that never stops, short calls, one that speaks now and then, one that waits. */
    private static java.util.Map<com.kubo.model.network.Voice.Between, com.kubo.model.network.Voice> sampleVoices(
            List<com.kubo.model.network.Voice.Between> talks) {
        java.util.Map<com.kubo.model.network.Voice.Between, com.kubo.model.network.Voice> all = new java.util.HashMap<>();
        for (int i = 0; i < talks.size(); i++) {
            java.util.Random random = new java.util.Random(31L * i + 7);
            List<com.kubo.model.network.Voice.Beat> beats = new java.util.ArrayList<>();
            for (int beat = 0; beat < com.kubo.model.network.Voice.BEATS; beat++) {
                double swell = 0.55 + 0.45 * Math.sin(beat / 4.0 + i);
                beats.add(switch (i % 4) {
                    case 0 -> new com.kubo.model.network.Voice.Beat(2_100 * swell * random.nextDouble(),
                            41_000 * swell * random.nextDouble(), 0);
                    case 1 -> new com.kubo.model.network.Voice.Beat(0, 0, random.nextInt(4));
                    case 2 -> random.nextInt(5) == 0 ? new com.kubo.model.network.Voice.Beat(310 * random.nextDouble(),
                            1_900 * random.nextDouble(), 0) : new com.kubo.model.network.Voice.Beat(0, 0, 0);
                    default -> new com.kubo.model.network.Voice.Beat(0, 0, 0);
                });
            }
            int open = i % 4 == 1 ? 0 : 1 + i % 3;
            all.put(talks.get(i), new com.kubo.model.network.Voice(open, open, beats, i % 4 == 3 ? 240 : i % 4 == 2 ? 12
                    : 0.4));
        }
        return all;
    }

    /** The port card on trusted addresses, for two hours. */
    private static void renderTrustedCard(Path output) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        scope.trustedCardForPreview();
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        write(scene, output, "network-port-trusted");
        scope.shutdown();
    }

    /** The form a right-click on the map opens. */
    private static void renderPortCard(Path output) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1400, 860, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(exposedServer(), -1);
        scope.ports().freeze(2.4);
        scope.portCardForPreview();
        write(scene, output, "network-port-card");
        scope.shutdown();
    }

    private static com.kubo.command.CommandEntry answer(String command, int exit, long millis) {
        return new com.kubo.command.CommandEntry(java.time.Instant.now(), command, true, exit, "", "",
                java.time.Duration.ofMillis(millis));
    }

    private static void write(Scene scene, Path output, String name) throws IOException {
        // -Dkubo.only=network-home.* draws a few of them, while one drawing is being worked on.
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static ListeningSocket socket(String address, int port, String process, int pid) {
        return new ListeningSocket(new ListeningPort(Protocol.TCP, address, port, process), pid);
    }

    /**
     * A server with a real mistake on it: MongoDB bound to every interface with the firewall switched off.
     */
    /** The same server read without root: ufw is there, and only root may read what it lets in. */
    private static NetworkMap unreadServer() {
        NetworkMap read = exposedServer();
        Firewall unread = Firewall.of(Firewall.Kind.UFW, Firewall.State.UNREADABLE);
        List<Endpoint> endpoints = read.endpoints().stream().map(endpoint -> new Endpoint(endpoint.socket(),
                endpoint.owner(), endpoint.servedBy(), Endpoint.reachOf(endpoint.socket(), unread))).toList();
        List<Risk> risks = endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream).toList();
        return new NetworkMap(unread, read.vhosts(), endpoints, read.pm2(), risks, read.notes(), read.identity(),
                read.rates(), read.jails(), read.certificates(), read.naming()).withTalks(read.talks());
    }

    private static NetworkMap exposedServer() {
        // PostgreSQL let in for two addresses only, one of them for two hours: the trusted branch.
        Firewall firewall = FirewallCommands.parseUfw("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                [ 3] 27017/tcp                  ALLOW IN    Anywhere
                [ 4] 5432/tcp                   ALLOW IN    203.0.113.24             # kubo until %d
                [ 5] 5432/tcp                   ALLOW IN    203.0.113.9
                [ 6] 4444/tcp                   ALLOW IN    Anywhere
                """.formatted(java.time.Instant.now().plusSeconds(6_300).getEpochSecond()));
        List<Vhost> vhosts = List.of(
                new Vhost(List.of("shop.example.com", "www.shop.example.com"), List.of(443), true,
                        List.of(NetworkCommands.target("http://127.0.0.1:3000")),
                        "/etc/letsencrypt/live/shop.example.com/fullchain.pem", ""),
                new Vhost(List.of("api.shop.example.com"), List.of(443), true,
                        List.of(NetworkCommands.target("http://127.0.0.1:4000")),
                        "/etc/letsencrypt/live/api.shop.example.com/fullchain.pem", ""),
                new Vhost(List.of("blog.example.com"), List.of(80), false,
                        List.of(NetworkCommands.target("http://127.0.0.1:8080")), "", ""));
        List<PmApp> pm2 = List.of(
                new PmApp("shop-web", 0, 1412, "online", 1.4, 178_000_000L, 0, 2),
                new PmApp("shop-api", 1, 1490, "online", 6.2, 264_000_000L, 0, 0),
                new PmApp("shop-worker", 2, 0, "errored", 0, 0, 0, 41));
        List<DockerContainer> containers = List.of(
                new DockerContainer("c1a2b3", "shop-redis", "redis:7-alpine", ContainerState.RUNNING,
                        Health.NONE, "Up", "shop", "cache",
                        List.of(PortMapping.published("127.0.0.1", 6379, 6379, "tcp")), null),
                new DockerContainer("d4e5f6", "mongodb_shop", "mongo:7", ContainerState.RUNNING,
                        Health.HEALTHY, "Up", "shop", "db",
                        List.of(PortMapping.published("0.0.0.0", 27017, 27017, "tcp")), null));
        List<ListeningSocket> sockets = List.of(
                socket("0.0.0.0", 22, "sshd", 812),
                socket("0.0.0.0", 80, "nginx", 999),
                socket("0.0.0.0", 443, "nginx", 999),
                socket("127.0.0.1", 3000, "node", 1412),
                socket("127.0.0.1", 4000, "node", 1490),
                socket("127.0.0.1", 8080, "node", 1533),
                socket("127.0.0.1", 6379, "docker-proxy", 2100),
                socket("0.0.0.0", 27017, "docker-proxy", 2140),
                socket("0.0.0.0", 5432, "postgres", 880),
                socket("127.0.0.53", 53, "systemd-resolve", 500),
                // Bound to the world but not allowed through: the case the firewall pane exists to show.
                socket("0.0.0.0", 9090, "cockpit", 1700),
                // Something nobody installed: a process started from /tmp, listening for anyone, let through.
                socket("0.0.0.0", 4444, "kdevtmpfsi", 6662));
        List<Endpoint> endpoints = NetworkService.correlate(sockets, pm2, containers, vhosts, firewall);
        List<Risk> risks = endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream).toList();
        com.kubo.model.network.Naming naming = com.kubo.model.network.Naming.of(sampleIdentity(), List.of(
                        new com.kubo.model.docker.DockerNetwork("41317674355ab9", "app-frontend_default",
                                "bridge", "local", List.of("shop-front", "shop-proxy")),
                        new com.kubo.model.docker.DockerNetwork("6c0ba91b6845e1", "shop_default",
                                "bridge", "local", List.of("shop-redis", "mongodb_shop", "shop-api",
                                        "shop-old")),
                        new com.kubo.model.docker.DockerNetwork("60996f590ad5c2", "monitoring",
                                "bridge", "local", List.of()),
                        new com.kubo.model.docker.DockerNetwork("252a2d9e7737f0", "n8n_default",
                                "bridge", "local", List.of()),
                        new com.kubo.model.docker.DockerNetwork("9f00aa11bb22", "bridge",
                                "bridge", "local", List.of())),
                        java.util.Set.of("shop-front", "shop-proxy", "shop-redis", "mongodb_shop",
                                "shop-api"),
                        java.util.Map.of(
                                "shop-redis", List.of(PortMapping.published("127.0.0.1", 6379, 6379, "tcp"),
                                        PortMapping.published("127.0.0.1", 8001, 8001, "tcp")),
                                "mongodb_shop", List.of(PortMapping.published("0.0.0.0", 27017, 27017, "tcp"),
                                        PortMapping.published("::", 27017, 27017, "tcp")),
                                "shop-api", List.of(PortMapping.exposedOnly(4000, "tcp")),
                                "shop-front", List.of(PortMapping.exposedOnly(80, "tcp")),
                                "shop-proxy", List.of(PortMapping.exposedOnly(80, "tcp"),
                                        PortMapping.exposedOnly(443, "tcp"))));
        TalkCommands.Read heard = new TalkCommands.Read(sampleConnections(), java.util.Map.of(), List.of(
                new TalkCommands.Box("shop-redis", List.of("172.19.0.2"), List.of()),
                new TalkCommands.Box("mongodb_shop", List.of("172.19.0.3"), List.of())));
        return new NetworkMap(firewall, vhosts, endpoints, pm2, risks,
                List.of("Nginx configuration needs ROOT."),
                sampleIdentity(), sampleRates(), sampleJails(), sampleCertificates(), imaged(naming))
                .withTalks(TalkBook.once(heard, endpoints, naming, new com.kubo.model.network.Kin(java.util.Map.of(),
                        pm2), vhosts, List.of()));
    }

    /** The same with an image for each container, told by its name: a server that was read has one. */
    private static com.kubo.model.network.Naming imaged(com.kubo.model.network.Naming naming) {
        java.util.Set<String> names = new java.util.TreeSet<>(naming.withPorts());
        naming.networks().forEach(network -> names.addAll(network.containers()));
        return naming.calling(names.stream().map(name -> new DockerContainer(name, name, imageOf(name), ContainerState.RUNNING,
                Health.NONE, "Up", "", "", List.of(), null)).toList());
    }

    private static String imageOf(String name) {
        for (String[] known : new String[][]{{"redis|cache|broker", "redis:7"}, {"mongo", "mongo:7"}, {"search", "elasticsearch:8"},
                {"mail", "boky/postfix"}, {"(proxy|web|front)$", "nginx:1.27"}, {"(db|base|postgres)$", "postgres:16"}}) {
            if (java.util.regex.Pattern.compile(known[0]).matcher(name).find()) {
                return known[1];
            }
        }
        return name.contains("shop-") ? "acme/" + name : name;
    }

    /**
     * A machine with one public interface, a Docker bridge and a resolver, which is what a small VPS looks like.
     */
    static com.kubo.model.network.Identity sampleIdentity() {
        com.kubo.model.network.Link lo = new com.kubo.model.network.Link("lo", "UNKNOWN", "", 65536,
                List.of(new com.kubo.model.network.Link.Address("127.0.0.1", 8, false)));
        com.kubo.model.network.Link eth0 = new com.kubo.model.network.Link("eth0", "UP", "96:00:02:d1:4f:aa", 1500,
                List.of(new com.kubo.model.network.Link.Address("203.0.113.10", 24, false),
                        new com.kubo.model.network.Link.Address("2001:db8:2044:1::1", 64, true),
                        new com.kubo.model.network.Link.Address("fe80::9400:2ff:fed1:4faa", 64, true)));
        com.kubo.model.network.Link docker0 = new com.kubo.model.network.Link("docker0", "DOWN",
                "02:42:1b:9c:11:02", 1500,
                List.of(new com.kubo.model.network.Link.Address("172.17.0.1", 16, false),
                        new com.kubo.model.network.Link.Address("fe80::42:1bff:fe9c:1102", 64, true)));
        // Three Docker networks the way a server that grew a few compose files has them: two with containers
        // plugged in, one Docker cannot name the container of, one empty.
        com.kubo.model.network.Link front = new com.kubo.model.network.Link("br-41317674355a", "UP",
                "02:42:aa:bb:cc:dd", 1500,
                List.of(new com.kubo.model.network.Link.Address("172.18.0.1", 16, false)));
        com.kubo.model.network.Link shop = new com.kubo.model.network.Link("br-6c0ba91b6845", "UP",
                "02:42:aa:bb:cc:de", 1500,
                List.of(new com.kubo.model.network.Link.Address("172.19.0.1", 16, false)));
        com.kubo.model.network.Link n8n = new com.kubo.model.network.Link("br-252a2d9e7737", "UP",
                "02:42:aa:bb:cc:df", 1500,
                List.of(new com.kubo.model.network.Link.Address("172.21.0.1", 16, false)));
        com.kubo.model.network.Link idle = new com.kubo.model.network.Link("br-60996f590ad5", "UP",
                "02:42:aa:bb:cc:e0", 1500,
                List.of(new com.kubo.model.network.Link.Address("172.20.0.1", 16, false)));
        List<com.kubo.model.network.Link> links = new java.util.ArrayList<>(List.of(lo, eth0, docker0, front,
                shop, idle, n8n));
        String[][] cables = {
                {"vethfb8a471", "br-41317674355a"}, {"veth2c91d03", "br-41317674355a"},
                {"veth7896bfa", "br-6c0ba91b6845"}, {"veth1dce5ad", "br-6c0ba91b6845"},
                {"veth81f266e", "br-6c0ba91b6845"}, {"veth6a1351a", "br-252a2d9e7737"}};
        for (String[] cable : cables) {
            links.add(new com.kubo.model.network.Link(cable[0], "UP", "9a:11:02:aa:bb:01", 1500,
                    List.of(new com.kubo.model.network.Link.Address("fe80::3024:51ff:fe96:1", 64, true)),
                    cable[1]));
        }
        return new com.kubo.model.network.Identity(links,
                List.of(new com.kubo.model.network.Route("default", "203.0.113.1", "eth0", "", 100),
                        new com.kubo.model.network.Route("172.17.0.0/16", "", "docker0", "172.17.0.1", -1)),
                new com.kubo.model.network.Resolvers(List.of("1.1.1.1", "8.8.8.8"), List.of("example.com"),
                        com.kubo.model.network.Resolvers.RESOLVECTL),
                "203.0.113.10");
    }

    /**
     * A server under ordinary load: a web server answering the internet, an SSH session, a connection pool to
     * Redis and a database. Deliberately crowded, because the flat list was fine at eight rows and unreadable
     * at fifty, and a preview that never shows fifty never shows the problem.
     */
    static List<com.kubo.model.network.Connection> sampleConnections() {
        List<com.kubo.model.network.Connection> connections = new java.util.ArrayList<>();
        // The internet on 443, several callers, some of them holding more than one socket.
        String[] callers = {"45.135.232.17", "86.15.2.9", "193.32.162.8", "51.210.44.7", "8.42.77.190",
                "141.98.10.60", "20.114.5.33"};
        int port = 40000;
        for (int index = 0; index < callers.length; index++) {
            for (int socket = 0; socket <= index % 3; socket++) {
                connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "203.0.113.10", 443,
                        callers[index], ++port, "nginx", 700, true));
            }
        }
        // One person logged in.
        connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "203.0.113.10", 22, "86.15.2.9",
                51234, "sshd", 8213, true));
        // Nginx sends them to the applications, and those keep their pools open: a raw list is unreadable here.
        int[][] calls = {{700, 3000, 3}, {700, 4000, 2}, {1412, 6379, 2}, {1490, 6379, 14}, {1490, 27017, 5}};
        for (int[] call : calls) {
            for (int socket = 0; socket < call[2]; socket++) {
                connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "127.0.0.1", ++port, "127.0.0.1",
                        call[1], call[0] == 700 ? "nginx" : "node", call[0], false));
            }
        }
        // The other half of a pool: Docker's proxy, called on 6379 and calling the container.
        for (int socket = 0; socket < 14; socket++) {
            connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "127.0.0.1", 6379, "127.0.0.1",
                    52000 + socket, "docker-proxy", 2100, true));
            connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "172.19.0.1", 54000 + socket,
                    "172.19.0.2", 6379, "docker-proxy", 2100, false));
        }
        // What takes the payments, somewhere on the internet.
        for (int socket = 0; socket < 3; socket++) {
            connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "203.0.113.10", 47000 + socket,
                    socket < 2 ? "198.51.100.24" : "198.51.100.11", 443, "node", 1490, false));
        }
        // What nobody installed reports to whoever put it there.
        connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "203.0.113.10", 47100, "192.0.2.66", 3333,
                "kdevtmpfsi", 6662, false));
        // And a database on the private network.
        for (int socket = 0; socket < 5; socket++) {
            connections.add(new com.kubo.model.network.Connection(Protocol.TCP, "10.4.4.1", 49000 + socket,
                    "10.4.4.9", 5432, "node", 1490, false));
        }
        return List.copyOf(connections);
    }

    static java.util.Map<String, com.kubo.model.network.Counter.Rate> sampleRates() {
        return java.util.Map.of("eth0", new com.kubo.model.network.Counter.Rate(184_320, 2_411_724),
                "br-6c0ba91b6845", new com.kubo.model.network.Counter.Rate(14_200, 168_000),
                "br-41317674355a", new com.kubo.model.network.Counter.Rate(11, 14),
                "br-252a2d9e7737", new com.kubo.model.network.Counter.Rate(0, 0));
    }

    static List<com.kubo.model.network.Jail> sampleJails() {
        return List.of(
                new com.kubo.model.network.Jail("sshd", 3, 1892, 57,
                        List.of("45.135.232.17", "193.32.162.8")),
                new com.kubo.model.network.Jail("nginx-http-auth", 0, 0, 0, List.of()));
    }

    static List<com.kubo.model.network.Certificate> sampleCertificates() {
        java.time.Instant now = java.time.Instant.now();
        return List.of(
                new com.kubo.model.network.Certificate("/etc/letsencrypt/live/example.com/fullchain.pem",
                        now.plus(java.time.Duration.ofDays(64)), "CN = example.com", "CN = R11", ""),
                new com.kubo.model.network.Certificate("/etc/letsencrypt/live/api.example.com/fullchain.pem",
                        now.plus(java.time.Duration.ofDays(9)), "CN = api.example.com", "CN = R11", ""),
                com.kubo.model.network.Certificate.unreadable("/etc/ssl/private/old.pem",
                        "Could not open file or uri for loading certificate: Permission denied"));
    }

    /**
     * A real-world server with no firewall and a crowd of unnamed sockets: the case that has to stay legible.
     */
    private static NetworkMap crowdedServer() {
        Firewall firewall = FirewallCommands.parseUfw("ERROR: You need to be root to run this script");
        List<Vhost> vhosts = List.of(new Vhost(List.of("shop.example.com"), List.of(443), true,
                List.of(NetworkCommands.target("http://127.0.0.1:3080")), "/etc/ssl/fullchain.pem", ""));
        List<PmApp> pm2 = List.of(new PmApp("shop-api", 0, 3301, "online", 3.1, 210_000_000L, 0, 1));
        List<ListeningSocket> sockets = new java.util.ArrayList<>(List.of(
                socket("0.0.0.0", 22, "", ListeningSocket.UNKNOWN_PID),
                socket("[::]", 22, "", ListeningSocket.UNKNOWN_PID),
                socket("0.0.0.0", 80, "", ListeningSocket.UNKNOWN_PID),
                socket("127.0.0.1", 3080, "node", 3301),
                socket("0.0.0.0", 5355, "", ListeningSocket.UNKNOWN_PID),
                socket("[::]", 5355, "", ListeningSocket.UNKNOWN_PID),
                socket("0.0.0.0", 25, "", ListeningSocket.UNKNOWN_PID),
                socket("[::1]", 25, "", ListeningSocket.UNKNOWN_PID),
                socket("127.0.0.53", 53, "", ListeningSocket.UNKNOWN_PID),
                socket("127.0.0.54", 53, "", ListeningSocket.UNKNOWN_PID),
                socket("127.0.0.1", 6379, "docker-proxy", 2100),
                socket("127.0.0.1", 8001, "docker-proxy", 2101),
                socket("127.0.0.1", 27017, "docker-proxy", 2102)));
        List<DockerContainer> containers = List.of(
                new DockerContainer("c1", "shop-redis", "redis:7", ContainerState.RUNNING, Health.NONE, "Up",
                        "", "", List.of(PortMapping.published("127.0.0.1", 6379, 6379, "tcp")), null),
                new DockerContainer("c2", "shop-api", "shop/api", ContainerState.RUNNING, Health.NONE, "Up",
                        "", "", List.of(PortMapping.published("127.0.0.1", 8001, 8001, "tcp")), null),
                new DockerContainer("c3", "mongodb_shop", "mongo:7", ContainerState.RUNNING, Health.NONE, "Up",
                        "", "", List.of(PortMapping.published("127.0.0.1", 27017, 27017, "tcp")), null));
        List<Endpoint> endpoints = NetworkService.correlate(sockets, pm2, containers, vhosts, firewall);
        List<Risk> risks = endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream).toList();
        return new NetworkMap(firewall, vhosts, endpoints, pm2, risks,
                // Taken from the model, so the preview says exactly what the real screen would say.
                List.of(firewall.problem()));
    }

    /** A server of the house, behind its router: Tailscale and WireGuard on it, a tunnel of Cloudflare. */
    private static NetworkMap homeServer(boolean tunnel, java.util.Set<Integer> seen, boolean cut) {
        Firewall firewall = tunnel ? Firewall.absent() : FirewallCommands.parseUfw("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 443/tcp                    ALLOW IN    Anywhere
                [ 3] 8096/tcp                   ALLOW IN    Anywhere
                [ 4] 32400/tcp                  ALLOW IN    Anywhere
                [ 5] 445/tcp                    ALLOW IN    192.168.1.0/24
                """);
        com.kubo.model.network.Identity identity = new com.kubo.model.network.Identity(List.of(
                new com.kubo.model.network.Link("lo", "UNKNOWN", "", 65536,
                        List.of(new com.kubo.model.network.Link.Address("127.0.0.1", 8, false))),
                new com.kubo.model.network.Link("enp3s0", "UP", "a8:a1:59:00:00:01", 1500,
                        List.of(new com.kubo.model.network.Link.Address("192.168.1.20", 24, false))),
                new com.kubo.model.network.Link("tailscale0", "UNKNOWN", "", 1280,
                        List.of(new com.kubo.model.network.Link.Address("100.101.7.4", 32, false))),
                new com.kubo.model.network.Link("wg0", "UNKNOWN", "", 1420,
                        List.of(new com.kubo.model.network.Link.Address("10.8.0.1", 24, false)))),
                List.of(new com.kubo.model.network.Route("default", "192.168.1.1", "enp3s0", "", 100)),
                new com.kubo.model.network.Resolvers(List.of("192.168.1.1"), List.of(),
                        com.kubo.model.network.Resolvers.RESOLVECTL), "192.168.1.20");
        com.kubo.model.network.Edge edge = com.kubo.network.EdgeCommands.parse("""
                @@maker
                Dell Inc.
                @@wireguard
                %s
                @@tailscale
                  "BackendState": "Running",
                    "DNSName": "mini.tail1a2b3.ts.net.",
                @@cloudflared
                %s
                @@end
                """.formatted(tunnel ? "" : "wg0", !tunnel ? "" : """
                run
                log
                \\"hostname\\":\\"films.example.com
                \\"service\\":\\"http://localhost:8096
                \\"hostname\\":\\"photos.example.com
                \\"service\\":\\"http://immich:2283
                \\"hostname\\":\\"home.example.com
                \\"service\\":\\"http://192.168.1.31:8123
                """ + (cut ? "ready 0" : "ready 4")), identity, "192.168.1.12").with(seen);
        List<DockerContainer> containers = List.of(
                new DockerContainer("c1", "jellyfin", "jellyfin/jellyfin", ContainerState.RUNNING, Health.HEALTHY,
                        "Up", "media", "jellyfin", List.of(PortMapping.published("0.0.0.0", 8096, 8096, "tcp")), null),
                new DockerContainer("c2", "plex", "plexinc/pms-docker", ContainerState.RUNNING, Health.NONE, "Up",
                        "media", "plex", List.of(PortMapping.published("0.0.0.0", 32400, 32400, "tcp")), null),
                new DockerContainer("c3", "npm", "jc21/nginx-proxy-manager", ContainerState.RUNNING, Health.NONE,
                        "Up", "proxy", "npm", List.of(PortMapping.published("0.0.0.0", 443, 443, "tcp")), null));
        List<ListeningSocket> sockets = List.of(
                socket("0.0.0.0", 22, "sshd", 812),
                socket("0.0.0.0", 443, "docker-proxy", 999),
                socket("0.0.0.0", 8096, "docker-proxy", 1412),
                socket("0.0.0.0", 32400, "docker-proxy", 1413),
                socket("0.0.0.0", 445, "smbd", 1500),
                socket("0.0.0.0", 6379, "redis-server", 1600),
                socket("127.0.0.1", 631, "cupsd", 700));
        List<Endpoint> endpoints = NetworkService.correlate(sockets, List.of(), containers, List.of(), firewall)
                .stream().map(edge::judge).toList();
        List<Risk> risks = endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream).toList();
        return new NetworkMap(firewall, List.of(), endpoints, List.of(), risks, List.of(), identity,
                java.util.Map.of("enp3s0", new com.kubo.model.network.Counter.Rate(184_320, 2_411_724)), List.of(),
                List.of(), com.kubo.model.network.Naming.of(identity, List.of(
                        new com.kubo.model.docker.DockerNetwork("41317674355ab9", "media_default", "bridge", "local",
                                List.of("jellyfin", "plex"))), null, java.util.Map.of()).calling(containers), edge).withWays(List.of(
                new com.kubo.model.network.Way("films.home.example", "nginx proxy manager", "npm", "jellyfin",
                        "jellyfin:8096", 8096, true, 0),
                new com.kubo.model.network.Way("plex.home.example", "nginx proxy manager", "npm", "plex",
                        "192.168.1.20:32400", 32400, true, 0),
                new com.kubo.model.network.Way("maison.home.example", "nginx proxy manager", "npm", "",
                        "192.168.1.31:8123", 8123, true, 0)));
    }

    /** The screen once a way in that is not a port was clicked: a name of the tunnel, or the router. */
    private static void renderWay(Path output, String name, NetworkMap map, boolean site) throws IOException {
        NetworkScope scope = new NetworkScope();
        Scene scene = new Scene(Scenery.behind(scope), 1365, 767, Color.web("#050508"));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.showForPreview(map, -1);
        scope.wayForPreview(site ? map.edge().tunnels().get(0).passages().get(0) : map.edge());
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        scope.ports().freeze(2.4);
        write(scene, output, name);
        scope.shutdown();
    }

    /**
     * The same server once the database has been put back behind loopback.
     */
    private static NetworkMap tidyServer() {
        Firewall firewall = FirewallCommands.parseUfw("""
                Status: active
                [ 1] 22/tcp                     ALLOW IN    Anywhere
                [ 2] 80,443/tcp                 ALLOW IN    Anywhere
                """);
        List<Vhost> vhosts = List.of(new Vhost(List.of("shop.example.com"), List.of(443), true,
                List.of(NetworkCommands.target("http://127.0.0.1:3000")), "/etc/ssl/fullchain.pem", ""));
        List<PmApp> pm2 = List.of(new PmApp("shop-web", 0, 1412, "online", 1.4, 178_000_000L, 0, 2));
        List<ListeningSocket> sockets = List.of(
                socket("0.0.0.0", 22, "sshd", 812),
                socket("0.0.0.0", 443, "nginx", 999),
                socket("127.0.0.1", 3000, "node", 1412),
                socket("127.0.0.1", 27017, "mongod", 2140));
        List<Endpoint> endpoints = NetworkService.correlate(sockets, pm2, List.of(), vhosts, firewall);
        List<Risk> risks = endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream).toList();
        return new NetworkMap(firewall, vhosts, endpoints, pm2, risks, List.of());
    }
}
