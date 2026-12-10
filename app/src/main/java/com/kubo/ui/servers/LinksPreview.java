package com.kubo.ui.servers;

import com.kubo.KuboApp;
import com.kubo.bridge.BridgeMaker;
import com.kubo.bridge.BridgeRead;
import com.kubo.links.Link;
import com.kubo.links.LinkService;
import com.kubo.links.Links;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Offline renders of the servers screen: the links of a made up server, the card that makes one, and the window bar
 * with several servers open. Run it with: gradlew previewLinks
 */
public final class LinksPreview {

    private static final String DIR = "/home/deploy/.kubo/links/";

    /** What reading the links printed on a made up server: documentation addresses, sample keys. */
    public static final String READ = String.join("\n",
            "ME\tdeploy\tweb-01\t1000",
            "LINK\t" + DIR + "db-01\tdeploy",
            "FIELD\t" + DIR + "db-01\tname=db-01",
            "FIELD\t" + DIR + "db-01\thost=10.0.0.12",
            "FIELD\t" + DIR + "db-01\tport=22",
            "FIELD\t" + DIR + "db-01\taccount=kubo-web-01",
            "FIELD\t" + DIR + "db-01\taccess=write",
            "FIELD\t" + DIR + "db-01\tpath=/srv/backups",
            "FIELD\t" + DIR + "db-01\tpath=/var/lib/postgresql/dumps",
            "FIELD\t" + DIR + "db-01\tmade=2026-11-30T09:12:00Z",
            "FIELD\t" + DIR + "db-01\tseen=10.0.0.11",
            "KEY\t" + DIR + "db-01\t600\tSHA256:q3VxN0bLr8",
            "HOSTKEY\t" + DIR + "db-01\t10.0.0.12 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPreview",
            "LINK\t" + DIR + "backup-01\tdeploy",
            "FIELD\t" + DIR + "backup-01\tname=backup-01",
            "FIELD\t" + DIR + "backup-01\thost=192.0.2.40",
            "FIELD\t" + DIR + "backup-01\tport=2222",
            "FIELD\t" + DIR + "backup-01\taccount=kubo-web-01",
            "FIELD\t" + DIR + "backup-01\taccess=read",
            "FIELD\t" + DIR + "backup-01\tmade=2026-10-02T17:40:00Z",
            "FIELD\t" + DIR + "backup-01\tseen=198.51.100.7",
            "KEY\t" + DIR + "backup-01\t600\tSHA256:Lm2c7Hx0bQ",
            "LINK\t" + DIR + "edge-01\tdeploy",
            "FIELD\t" + DIR + "edge-01\tname=edge-01",
            "FIELD\t" + DIR + "edge-01\thost=10.0.0.5",
            "FIELD\t" + DIR + "edge-01\tport=22",
            "FIELD\t" + DIR + "edge-01\taccount=kubo-web-01",
            "FIELD\t" + DIR + "edge-01\taccess=root",
            "FIELD\t" + DIR + "edge-01\tmade=2026-12-01T08:00:00Z",
            "FIELD\t" + DIR + "edge-01\tseen=10.0.0.11",
            "KEY\t" + DIR + "edge-01\t644\tSHA256:gO81kPzQe3",
            "NAMED\tdeploy",
            "PEER\tkubo-ci-01\tci-01\t1",
            "PEERFIELD\tkubo-ci-01\taccess=write",
            "PEERFIELD\tkubo-ci-01\tpath=/var/www/shop",
            "PEERFIELD\tkubo-ci-01\taddress=10.0.0.30",
            "PEERFIELD\tkubo-ci-01\tkey=SHA256:Dc4q9mE0aL",
            "PEERFIELD\tkubo-ci-01\tmade=2026-11-12T10:00:00Z",
            "PEER\tkubo-dev-02\tdev-02\t0",
            "PEERCLOSED\tkubo-dev-02");

    private LinksPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                if (!"en".equals(System.getenv("KUBO_PREVIEW_LANG"))) {
                    com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
                }
                snap(output, "servers-centre", windowed(bridged(null)), 1365, 735);
                // The beat, a picture every quarter of a second, to see the signal go through the network.
                ServersScope beating = bridged(null);
                Parent beatRoot = windowed(beating);
                Path frames = output.resolve("beat");
                Files.createDirectories(frames);
                double length = beating.freezeForPreview(0);
                for (int i = 0; i * 0.25 < length; i++) {
                    beating.freezeForPreview(i * 0.25);
                    snap(frames, String.format("beat-%02d", i), beatRoot, 1365, 735);
                }
                snap(output, "servers-port", windowed(bridged("db-01:5432")), 1365, 735);
                snap(output, "servers-flow", windowed(bridged("flow:5432")), 1365, 735);
                ServersScope bridged = bridged("wg-kubo0");
                bridged.bridgeTriedForPreview("wg-kubo0", List.of(
                        new String[]{"ok", "web-01 → db-01  ·  0.62 ms"},
                        new String[]{"ok", "web-01 → db-01:5432"},
                        new String[]{"ok", "db-01:22  ·  shut"}));
                snap(output, "servers", windowed(bridged), 1365, 735);
                snap(output, "servers-small", windowed(bridged("db-01")), 1100, 640);
                snap(output, "servers-link-picked", windowed(bridged("edge-01")), 1365, 735);
                snap(output, "servers-peer", windowed(bridged("kubo-ci-01")), 1365, 735);
                ServersScope building = bridged(null);
                building.bridgeCardForPreview(Servers.all().get(0), Servers.all().get(1), BridgeRead.parse(WEB),
                        BridgeRead.parse(DB), List.of(), List.of(5432));
                snap(output, "servers-bridge", building, 1365, 735);
                snap(output, "servers-bridge-small", building, 1100, 640);
                building.bridgeBuildingForPreview(List.of(
                        new Object[]{BridgeMaker.Step.READ, "web-01", true, "ufw"},
                        new Object[]{BridgeMaker.Step.READ, "db-01", true, ""},
                        new Object[]{BridgeMaker.Step.KEYS, "web-01", true, "wg-kubo2"},
                        new Object[]{BridgeMaker.Step.KEYS, "db-01", true, "wg-kubo2"},
                        new Object[]{BridgeMaker.Step.WRITE, "web-01", true, "10.200.2.1/30"}));
                snap(output, "servers-bridge-making", building, 1365, 735);
                ServersScope removing = bridged("wg-kubo0");
                removing.removeBridgeForPreview();
                snap(output, "servers-bridge-remove", removing, 1365, 735);
                ServersScope linking = scope(null);
                linking.linkCardForPreview(new LinkService.Look("db-02", "10.0.0.11", true,
                        List.of("10.0.0.13 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPreview"), "free", true, true));
                snap(output, "servers-link", linking, 1365, 735);
                snap(output, "servers-link-small", linking, 1100, 640);
                ((LinkCard) linking.cardForPreview()).makingForPreview();
                snap(output, "servers-making", linking, 1365, 735);
                snap(output, "servers-bar", screenWindow(), 1100, 160);
                ServersScope trust = scope(null);
                trust.showTrustForPreview(trustGraph(), "s1|root");
                Parent trustWindow = windowed(trust);
                snap(output, "servers-trust", trustWindow, 1365, 735);
                snap(output, "servers-trust-1400", trustWindow, 1400, 760);
                ServersScope stranger = scope(null);
                stranger.showTrustForPreview(trustGraph(), "STRANGER||" + com.kubo.model.users.AuthorizedKey
                        .fingerprint(sampleKey(9)));
                snap(output, "servers-trust-small", windowed(stranger), 1100, 640);
                ServersScope closing = scope(null);
                closing.showTrustForPreview(trustGraph(), "s1|root");
                closing.closeCardForPreview();
                snap(output, "servers-trust-close", closing, 1365, 735);
                ServersScope closingSmall = scope(null);
                closingSmall.showTrustForPreview(trustGraph(), "s1|root");
                closingSmall.closeCardForPreview();
                snap(output, "servers-trust-close-small", closingSmall, 1100, 640);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) {
            throw new IllegalStateException("Servers preview failed", failure.get());
        }
    }

    /** A sample key's base64 form, a different one for every seed. */
    static String sampleKey(int seed) {
        byte[] type = "ssh-ed25519".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(4 + type.length + 4 + 32);
        buffer.putInt(type.length).put(type).putInt(32);
        for (int i = 0; i < 32; i++) {
            buffer.put((byte) (seed * 37 + i * 5));
        }
        return java.util.Base64.getEncoder().encodeToString(buffer.array());
    }

    private static String print(int seed) {
        return com.kubo.model.users.AuthorizedKey.fingerprint(sampleKey(seed));
    }

    /**
     * Who enters where on the made up servers: this PC's key opens root and deploy on web-01; deploy holds a key
     * that opens root on db-01 and its link's key, which others can read; two keys nobody known holds open ci on
     * web-01, and postgres and backup on db-01, backup being in the docker group.
     */
    static com.kubo.trust.TrustGraph trustGraph() {
        String web = String.join("\n",
                "ME\troot\tweb-01\t0",
                "SSHDREAD",
                "SSHD\tpermitrootlogin prohibit-password",
                "ACCOUNT\troot\t0\t/root\t/bin/bash",
                "DOOR\troot\t/root/.ssh/authorized_keys\t0\tssh-ed25519 " + sampleKey(1) + " me@laptop",
                "GROUPS\troot\troot",
                "ACCOUNT\tdeploy\t1000\t/home/deploy\t/bin/bash",
                "HELD\tdeploy\t/home/deploy/.ssh/id_ed25519\t600\tbare\tssh-ed25519 " + sampleKey(2)
                        + " deploy@web-01\t",
                "HELD\tdeploy\t" + DIR + "db-01/key\t644\tbare\t\t256 " + print(3) + " kubo (ED25519)",
                "HELD\tdeploy\t/home/deploy/.ssh/old_rsa\t600\tsealed\t\t3072 " + print(4) + " no comment (RSA)",
                "DOOR\tdeploy\t/home/deploy/.ssh/authorized_keys\t0\tssh-ed25519 " + sampleKey(1) + " me@laptop",
                "GROUPS\tdeploy\tdeploy sudo",
                "SUDO\tdeploy\t    (ALL) NOPASSWD: ALL",
                "ACCOUNT\tci\t1001\t/home/ci\t/bin/sh",
                "DOOR\tci\t/home/ci/.ssh/authorized_keys\t0\tcommand=\"/usr/local/bin/deploy\",restrict ssh-ed25519 "
                        + sampleKey(8) + " github-actions",
                "GROUPS\tci\tci",
                "END");
        String db = String.join("\n",
                "ME\troot\tdb-01\t0",
                "SSHDREAD",
                "SSHD\tpermitrootlogin prohibit-password",
                "ACCOUNT\troot\t0\t/root\t/bin/bash",
                "DOOR\troot\t/root/.ssh/authorized_keys\t0\tfrom=\"10.0.0.11\" ssh-ed25519 " + sampleKey(2)
                        + " deploy@web-01",
                "GROUPS\troot\troot",
                "ACCOUNT\tkubo-web-01\t1002\t/home/kubo-web-01\t/bin/bash",
                "DOOR\tkubo-web-01\t/home/kubo-web-01/.ssh/authorized_keys\t0\tfrom=\"10.0.0.11\" ssh-ed25519 "
                        + sampleKey(3) + " kubo",
                "GROUPS\tkubo-web-01\tkubo-web-01",
                "ACCOUNT\tpostgres\t113\t/var/lib/postgresql\t/bin/bash",
                "DOOR\tpostgres\t/var/lib/postgresql/.ssh/authorized_keys\t0\tssh-ed25519 " + sampleKey(9)
                        + " old-laptop",
                "GROUPS\tpostgres\tpostgres",
                "ACCOUNT\tbackup\t1003\t/home/backup\t/bin/bash",
                "DOOR\tbackup\t/home/backup/.ssh/authorized_keys\t0\tssh-ed25519 " + sampleKey(9) + " old-laptop",
                "GROUPS\tbackup\tbackup docker",
                "END");
        List<com.kubo.trust.Held> pc = List.of(new com.kubo.trust.Held("", "C:/Users/me/.ssh/id_ed25519", "", true,
                print(1), "ssh-ed25519", "me@laptop"));
        return com.kubo.trust.TrustGraph.of(List.of(com.kubo.trust.TrustGraph.Place.pc(pc),
                new com.kubo.trust.TrustGraph.Place("s0", "web-01", false, com.kubo.trust.ServerTrust.parse(web),
                        List.of(), "root", print(1), ""),
                new com.kubo.trust.TrustGraph.Place("s1", "db-01", false, com.kubo.trust.ServerTrust.parse(db),
                        List.of(), "kubo-web-01", print(3), ""),
                new com.kubo.trust.TrustGraph.Place("s2", "backup-01", false, null, List.of(), "", "", "not open"),
                new com.kubo.trust.TrustGraph.Place("s3", "edge-01", false, null, List.of(), "", "",
                        "unreachable")));
    }

    private static final String KEY_WEB = "kL3wq9V2mN8xR5tY7uI0oP4aS6dF1gH2jK3lZ5xC7vE=";
    private static final String KEY_DB = "BwgJCgsMDQ4PEBESExQVFhcYGRobHB0eHyAhIiMkJSY=";
    private static final String NOW = "1765190000";

    /** What reading the bridges printed on web-01: one bridge to db-01, answering. */
    static final String WEB = String.join("\n",
            "NOW\t" + NOW, "ME\tweb-01", "ROOT\tyes", "OS\tUbuntu 24.04.1 LTS", "KERNEL\t6.8.0-49-generic",
            "UPTIME\t1036800", "ROUTE\t10.0.0.1\teth0", "WG\tyes", "NFT\tyes", "MODULE\tyes", "UFW\tactive", "PKG\tapt-get",
            "ADDR4\tlo\t127.0.0.1/8", "ADDR4\teth0\t10.0.0.11/24", "ADDR4\twg-kubo0\t10.200.0.1/30",
            "NET\tlo", "NET\teth0", "NET\twg-kubo0", "CONF\twg-kubo0", "UDP\t51820",
            "TCP\t22\t0.0.0.0\tsshd", "TCP\t80\t0.0.0.0\tnginx", "TCP\t443\t0.0.0.0\tnginx",
            "TCP\t6380\t127.0.0.1\tredis-server", "TCP\t8081\t0.0.0.0\tdocker-proxy",
            "TCP\t8090\t127.0.0.1\tpython3",
            "EST\t10.0.0.11\t22\t203.0.113.50\t51544", "EST\t10.0.0.11\t22\t203.0.113.50\t51560",
            "EST\t10.0.0.11\t443\t198.51.100.9\t40211", "EST\t10.200.0.1\t50110\t10.200.0.2\t5432",
            "BRIDGE\twg-kubo0", "META\twg-kubo0\tpeer\tdb-01", "META\twg-kubo0\tpeer-tunnel\t10.200.0.2",
            "META\twg-kubo0\toffers\t", "META\twg-kubo0\tpeer-offers\t5432",
            "META\twg-kubo0\tmade\t2026-12-08T09:14:00Z", "ADDR\twg-kubo0\t10.200.0.1/30",
            "LISTEN\twg-kubo0\t51820", "ENDPOINT\twg-kubo0\t10.0.0.12:51820", "PEERKEY\twg-kubo0\t" + KEY_DB,
            "ENABLED\twg-kubo0\tenabled", "ACTIVE\twg-kubo0\tactive", "UP\twg-kubo0",
            "PUBLIC\twg-kubo0\t" + KEY_WEB, "HANDSHAKE\twg-kubo0\t" + KEY_DB + "\t1765189962",
            "TRANSFER\twg-kubo0\t" + KEY_DB + "\t1843200\t942080", "GUARD\twg-kubo0",
            "UFWRULE\twg-kubo0\t51820/udp ALLOW 10.0.0.12 # kubo wg-kubo0", "END");

    /** What reading the bridges printed on db-01: the bridge to web-01, and one to a server not in the session. */
    static final String DB = String.join("\n",
            "NOW\t" + NOW, "ME\tdb-01", "ROOT\tyes", "OS\tDebian GNU/Linux 12 (bookworm)",
            "KERNEL\t6.1.0-27-amd64", "UPTIME\t3888000", "ROUTE\t10.0.0.1\teth0", "WG\tyes", "NFT\tyes", "MODULE\tyes", "UFW\tactive", "PKG\tapt-get",
            "ADDR4\tlo\t127.0.0.1/8", "ADDR4\teth0\t10.0.0.12/24", "ADDR4\twg-kubo0\t10.200.0.2/30",
            "ADDR4\twg-kubo1\t10.200.1.1/30",
            "NET\tlo", "NET\teth0", "NET\twg-kubo0", "NET\twg-kubo1", "CONF\twg-kubo0", "CONF\twg-kubo1",
            "UDP\t51820", "UDP\t51821",
            "TCP\t22\t0.0.0.0\tsshd", "TCP\t5432\t0.0.0.0\tpostgres", "TCP\t6379\t127.0.0.1\tredis-server",
            "TCP\t873\t0.0.0.0\trsync",
            "EST\t10.0.0.12\t22\t10.0.0.11\t40022", "EST\t10.200.0.2\t5432\t10.200.0.1\t50110",
            "EST\t10.200.0.2\t5432\t10.200.0.1\t50112", "EST\t10.200.0.2\t5432\t10.200.0.1\t50114",
            "BRIDGE\twg-kubo0", "META\twg-kubo0\tpeer\tweb-01", "META\twg-kubo0\tpeer-tunnel\t10.200.0.1",
            "META\twg-kubo0\toffers\t5432", "META\twg-kubo0\tpeer-offers\t",
            "META\twg-kubo0\tmade\t2026-12-08T09:14:00Z", "ADDR\twg-kubo0\t10.200.0.2/30",
            "LISTEN\twg-kubo0\t51820", "ENDPOINT\twg-kubo0\t10.0.0.11:51820", "PEERKEY\twg-kubo0\t" + KEY_WEB,
            "ENABLED\twg-kubo0\tenabled", "ACTIVE\twg-kubo0\tactive", "UP\twg-kubo0",
            "PUBLIC\twg-kubo0\t" + KEY_DB, "HANDSHAKE\twg-kubo0\t" + KEY_WEB + "\t1765189962",
            "TRANSFER\twg-kubo0\t" + KEY_WEB + "\t942080\t1843200", "GUARD\twg-kubo0",
            "UFWRULE\twg-kubo0\t51820/udp ALLOW 10.0.0.11 # kubo wg-kubo0",
            "UFWRULE\twg-kubo0\t5432/tcp on wg-kubo0 ALLOW 10.200.0.1 # kubo wg-kubo0",
            "BRIDGE\twg-kubo1", "META\twg-kubo1\tpeer\tbackup-02", "META\twg-kubo1\tpeer-tunnel\t10.200.1.2",
            "META\twg-kubo1\toffers\t873", "META\twg-kubo1\tpeer-offers\t",
            "META\twg-kubo1\tmade\t2026-11-21T18:02:00Z", "ADDR\twg-kubo1\t10.200.1.1/30",
            "LISTEN\twg-kubo1\t51821", "ENDPOINT\twg-kubo1\t198.51.100.20:51821",
            "PEERKEY\twg-kubo1\tVb8Mc1Kd4Fs6Gt9Jw0Ry3Pu5Ea7Sb2Nc4Qz7Hn2Lx5=", "ENABLED\twg-kubo1\tenabled",
            "ACTIVE\twg-kubo1\tactive", "UP\twg-kubo1", "PUBLIC\twg-kubo1\tRy3Pu5Ea7Sb2Nc4Qz7Hn2Lx5Vb8Mc1Kd4Fs6Gt9Jw0=",
            "HANDSHAKE\twg-kubo1\tVb8Mc1Kd4Fs6Gt9Jw0Ry3Pu5Ea7Sb2Nc4Qz7Hn2Lx5=\t1765183100",
            "TRANSFER\twg-kubo1\tVb8Mc1Kd4Fs6Gt9Jw0Ry3Pu5Ea7Sb2Nc4Qz7Hn2Lx5=\t52428800\t1024", "GUARD\twg-kubo1",
            "END");

    /** The screen of web-01 with the bridges read on web-01 and db-01, one thing picked. */
    private static ServersScope bridged(String picked) throws Exception {
        ServersScope scope = scope(null);
        Server web = Servers.all().get(0);
        Server db = Servers.all().stream().filter(one -> one.name().equals("db-01")).findFirst().orElseThrow();
        Map<Server, BridgeRead> reads = new java.util.LinkedHashMap<>();
        reads.put(web, BridgeRead.parse(WEB));
        reads.put(db, BridgeRead.parse(DB));
        scope.showBridgesForPreview(reads);
        if (picked != null) {
            scope.pickForPreview(picked);
        }
        return scope;
    }

    /** The screen of web-01, with db-01 open, backup-01 known and edge-01 failing. */
    private static ServersScope scope(String picked) throws Exception {
        Server here = Servers.forPreview("web-01");
        Links read = Links.parse(READ);
        for (Link link : read.out()) {
            Server known = Servers.known(here, link);
            switch (link.name()) {
                case "db-01" -> Servers.opened(known, null);
                case "edge-01" -> Servers.failed(known, "connection refused");
                default -> {
                }
            }
        }
        com.kubo.command.CommandService commands = new com.kubo.command.CommandService();
        // Nothing is run: every command answers that it was not.
        com.kubo.command.RemoteRunner runner = new com.kubo.command.RemoteRunner((command, input, timeout) ->
                new com.kubo.command.CommandEntry(java.time.Instant.now(), command, false,
                        com.kubo.command.CommandEntry.NOT_RUN, "", "preview", java.time.Duration.ZERO),
                commands, new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD),
                com.kubo.command.CommandService.Origin.LINKS);
        ServersScope scope = new ServersScope(here, commands, runner,
                com.kubo.ui.connection.ConnectionPreview.sampleStore());
        scope.setWho("deploy@web-01");
        scope.showForPreview(read, picked, Map.of("db-01", true, "backup-01", true, "edge-01", false));
        return scope;
    }

    /** A screen's own window, the files of web-01, while db-01 is open too: its bar switches and splits. */
    private static Parent screenWindow() throws Exception {
        scope(null);
        Stage stage = new Stage();
        com.kubo.ui.files.FilesView files = new com.kubo.ui.files.FilesView(null);
        Parent root = KuboWindow.install(stage, files);
        Servers.bind(stage, Servers.first(), "files");
        return root;
    }

    /** The screen in Kubo's own window, so the bar shows the servers open. */
    private static Parent windowed(ServersScope scope) {
        Stage stage = new Stage();
        Parent root = KuboWindow.install(stage, scope);
        Servers.markMain(stage);
        Servers.bind(stage, Servers.first(), null);
        return root;
    }

    private static void snap(Path output, String name, Parent root, int width, int height) throws Exception {
        Scene scene = root.getScene();
        if (scene == null) {
            scene = new Scene(root, width, height, Color.web("#050508"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
        } else if (scene.getWidth() != width) {
            // The same screen at another size: a fresh scene of that size.
            root = detach(root);
            scene = new Scene(root, width, height, Color.web("#050508"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
        }
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png",
                output.resolve(name + ".png").toFile());
        System.out.println("Wrote " + output.resolve(name + ".png").toAbsolutePath());
    }

    private static Parent detach(Parent root) {
        Scene old = root.getScene();
        if (old != null && old.getRoot() == root) {
            old.setRoot(new javafx.scene.layout.Region());
        }
        return root;
    }
}
