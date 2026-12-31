package com.kubo.ui.servers;

import com.kubo.bridge.BridgeMaker;
import com.kubo.bridge.BridgeRead;
import com.kubo.connection.Road;
import com.kubo.links.Link;
import com.kubo.links.LinkService;
import com.kubo.links.Links;
import com.kubo.monitor.Serving;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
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
                if (!"en".equals(System.getProperty("kubo.language", System.getenv("KUBO_PREVIEW_LANG")))) {
                    com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
                }
                snap(output, "servers-one", windowed(house(1)), 1365, 735);
                snap(output, "servers-two", windowed(house(2)), 1365, 735);
                snap(output, "servers-house", windowed(house(5)), 1365, 735);
                snap(output, "servers-house-small", windowed(house(5)), 1040, 640);
                snap(output, "servers-house-wide", windowed(house(5)), 1900, 980);
                snap(output, "servers-centre", windowed(bridged(null)), 1365, 735);
                snap(output, "servers-fleet", windowed(fleet(null, false)), 1365, 735);
                snap(output, "servers-fleet-wide", windowed(fleet(null, false)), 1900, 980);
                snap(output, "servers-fleet-picked", windowed(fleet("mail-01", false)), 1365, 735);
                snap(output, "servers-fleet-nas", windowed(fleet("nas", false)), 1365, 735);
                ServersScope asleep = fleet("staging", false);
                Parent asleepWindow = windowed(asleep);
                snap(output, "servers-fleet-asleep", asleepWindow, 1365, 735);
                asleep.drawForPreview(420);
                snap(output, "servers-fleet-asleep-down", asleepWindow, 1365, 735);
                snap(output, "servers-fleet-bridge", windowed(fleet("wg-kubo0", false)), 1365, 735);
                snap(output, "servers-fleet-narrow", windowed(fleet("backup-02", false)), 1040, 640);
                ServersScope many = fleet(null, true);
                Parent manyWindow = windowed(many);
                snap(output, "servers-many", manyWindow, 1365, 735);
                many.drawForPreview(420);
                snap(output, "servers-many-down", manyWindow, 1365, 735);
                snap(output, "servers-pro", windowed(pro(ProServers.EVERYTHING, null)), 1365, 735);
                snap(output, "servers-pro-unnamed", windowed(pro(ProServers.UNNAMED, null)), 1365, 735);
                snap(output, "servers-company", windowed(company(16, null)), 1365, 735);
                snap(output, "servers-company-few", windowed(company(5, null)), 1365, 735);
                snap(output, "servers-company-wide", windowed(company(16, null)), 1900, 980);
                snap(output, "servers-sixty", windowed(sixty()), 1365, 735);
                snap(output, "servers-pro-data", windowed(pro(ProServers.EVERYTHING, "prod-01/DATA")), 1365, 735);
                snap(output, "servers-company-group", windowed(company(16, "web-01+web-02+web-03")), 1365, 735);
                snap(output, "servers-company-calls", windowed(company(16, "mon-01>")), 1365, 735);
                snap(output, "servers-company-one", windowed(company(16, "queue-01")), 1365, 735);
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
                ServersScope linking = linked();
                linking.linkCardForPreview(new LinkService.Look("db-02", "10.0.0.11", true,
                        List.of("10.0.0.13 ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIPreview"), "free", true, true));
                snap(output, "servers-link", linking, 1365, 735);
                snap(output, "servers-link-small", linking, 1100, 640);
                ((LinkCard) linking.cardForPreview()).makingForPreview();
                snap(output, "servers-making", linking, 1365, 735);
                snap(output, "servers-bar", screenWindow(), 1100, 160);
                ServersScope trust = linked();
                trust.showTrustForPreview(trustGraph(), "s1|root");
                Parent trustWindow = windowed(trust);
                snap(output, "servers-trust", trustWindow, 1365, 735);
                snap(output, "servers-trust-1400", trustWindow, 1400, 760);
                ServersScope stranger = linked();
                stranger.showTrustForPreview(trustGraph(), "STRANGER||" + com.kubo.model.users.AuthorizedKey
                        .fingerprint(sampleKey(9)));
                snap(output, "servers-trust-small", windowed(stranger), 1100, 640);
                ServersScope closing = linked();
                closing.showTrustForPreview(trustGraph(), "s1|root");
                closing.closeCardForPreview();
                snap(output, "servers-trust-close", closing, 1365, 735);
                ServersScope closingSmall = linked();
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
            "KERNEL\t6.1.0-27-amd64", "UPTIME\t3888000", "ROUTE\t10.0.0.1\teth0", "WG\tyes", "NFT\tyes", "MODULE\tyes",
            "UFW\tactive", "PKG\tapt-get",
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
        ServersScope scope = linked();
        Server web = Servers.all().get(0);
        Server db = Servers.all().stream().filter(one -> one.name().equals("db-01")).findFirst().orElseThrow();
        Lookout lookout = scope.lookoutForPreview();
        long gib = 1L << 30;
        lookout.showForPreview(web, vitals("web-01", "Ubuntu 24.04.1 LTS", 0.34, 4, 1.2, 8 * gib, 4 * gib, "/",
                160 * gib, 0.47, List.of(), false, 1036800), wave(0.3, 1));
        lookout.showForPreview(web, serving("nginx 80 443", "shop-api 8081", "redis-server 6380-", "python3 8090-",
                "ssh 22"), 18);
        lookout.showForPreview(db, vitals("db-01", "Debian GNU/Linux 12 (bookworm)", 0.12, 8, 0.6, 32 * gib, 9 * gib,
                "/var", 500 * gib, 0.71, List.of(), true, 3888000), wave(0.12, 2));
        lookout.showForPreview(db, serving("postgresql 5432", "rsync 873", "redis-server 6379-", "ssh 22"), 19);
        Map<Server, BridgeRead> reads = new java.util.LinkedHashMap<>();
        reads.put(web, BridgeRead.parse(WEB));
        reads.put(db, BridgeRead.parse(DB));
        scope.showBridgesForPreview(reads);
        if (picked != null) {
            scope.pickForPreview(picked);
        }
        return scope;
    }

    /** This computer's address at home, and the network it is on. */
    private static final String ME = "192.168.1.12";
    private static final String HOUSE = "192.168.1.0/24";

    /** Where each made up server is: what this computer's own networks would say. */
    private static void roads() {
        Map<String, Road> roads = new java.util.HashMap<>();
        for (String host : List.of("203.0.113.10", "203.0.113.20", "203.0.113.31", "203.0.113.44", "198.51.100.20",
                "192.0.2.77")) {
            roads.put(host, new Road(Road.Kind.INTERNET, "", "", ME, host));
        }
        for (int i = 1; i <= 14; i++) {
            roads.put("198.51.100." + (100 + i), new Road(Road.Kind.INTERNET, "", "", ME, "198.51.100." + (100 + i)));
        }
        for (String host : List.of("192.168.1.10", "192.168.1.20", "192.168.1.21")) {
            roads.put(host, new Road(Road.Kind.HOUSE, HOUSE, "", ME, host));
        }
        roads.put("100.101.4.7", new Road(Road.Kind.MEMBERS, "", "tailscale", "100.90.12.3", "100.101.4.7"));
        roads.put("172.24.0.5", new Road(Road.Kind.INSIDE, "172.24.0.0/20", "", "172.24.0.1", "172.24.0.5"));
        Road.pretend(roads);
    }

    /** What answers on a server: "nginx 80 443", "redis 6379-" for a port only the server itself reaches. */
    private static Serving serving(String... programs) {
        List<Serving.Program> all = new java.util.ArrayList<>();
        for (String one : programs) {
            String[] words = one.split(" ");
            all.add(new Serving.Program(words[0], false, java.util.Arrays.stream(words).skip(1).map(port ->
                    new Serving.Port(Integer.parseInt(port.replace("-", "")), port.endsWith("-"))).toList()));
        }
        return new Serving(all);
    }

    /**
     * Servers at home and away, no link between them: the machine under the stairs alone, then a server on the
     * internet with it, then one that sleeps, one of a private network and a virtual machine of this computer.
     */
    private static ServersScope house(int count) throws Exception {
        roads();
        com.kubo.connection.SavedSession home = session("home", "192.168.1.10", 9);
        ServersScope scope = scope(Servers.forPreview(home));
        List<com.kubo.connection.SavedSession> saved = new java.util.ArrayList<>(List.of(home,
                session("web-01", "203.0.113.10", 8), session("nas", "192.168.1.20", 7),
                session("cabin", "100.101.4.7", 6), session("lab", "172.24.0.5", 5)).subList(0, count));
        Servers.saved(saved);
        Lookout lookout = scope.lookoutForPreview();
        long gib = 1L << 30;
        com.kubo.monitor.Vitals read = vitals("home", "Debian GNU/Linux 13 (trixie)", 0.18, 4, 0.7, 16 * gib, 9 * gib,
                "/", 460 * gib, 0.41, List.of(), false, 5184000);
        lookout.showForPreview(server("home"), new com.kubo.monitor.Vitals(read.hostname(), read.os(), read.cpu(),
                read.cores(), read.load(), read.memory(), read.free(), read.disk(), read.failed(), false, -1,
                read.uptime(), new com.kubo.hardware.Hardware.Sensor("coretemp", "Package id 0",
                com.kubo.hardware.Hardware.Part.PROCESSOR, "", 47, 100), List.of(), ""), wave(0.2, 5));
        lookout.showForPreview(server("home"), serving("nginx 80 443", "home-assistant 8123", "jellyfin 8096",
                "immich 2283", "vaultwarden 8010", "postgresql 5432-", "redis 6379-", "ssh 22"), 0.6);
        lookout.showForPreview(server("home"), new com.kubo.monitor.Waiting(12, 3, System.currentTimeMillis() / 1000));
        if (count > 1) {
            lookout.showForPreview(server("web-01"), vitals("web-01", "Ubuntu 24.04.1 LTS", 0.34, 2, 1.2, 4 * gib,
                    2 * gib, "/", 80 * gib, 0.9, List.of(), true, 1036800), wave(0.3, 1));
            lookout.showForPreview(server("web-01"), serving("nginx 80 443", "shop-api 3000-", "redis 6379-",
                    "ssh 22"), 18);
        }
        if (count > 2) {
            lookout.sleepForPreview(server("nas"), false);
        }
        if (count > 3) {
            lookout.showForPreview(server("cabin"), vitals("cabin", "Raspbian GNU/Linux 12 (bookworm)", 0.08, 4, 0.2,
                    4 * gib, 3 * gib, "/", 32 * gib, 0.3, List.of(), false, 864000), wave(0.08, 3));
            lookout.showForPreview(server("cabin"), serving("mosquitto 1883", "zigbee2mqtt 8080", "ssh 22"), 41);
        }
        scope.drawForPreview(0);
        return scope;
    }

    /**
     * Everything at once: web-01 and db-01 read, and the servers saved on this computer beside them, two looked at, the
     * others waiting, asking for something or not answering.
     */
    private static ServersScope fleet(String picked, boolean many) throws Exception {
        ServersScope scope = bridged(null);
        List<com.kubo.connection.SavedSession> saved = new java.util.ArrayList<>(List.of(
                session("web-01", "203.0.113.10", 10), session("shop-fr", "203.0.113.20", 9),
                session("mail-01", "203.0.113.31", 8),
                session("backup-02", "198.51.100.20", 7), session("", "192.0.2.77", 6),
                session("staging", "203.0.113.44", 5), session("nas", "192.168.1.20", 4)));
        for (int i = 1; many && i <= 14; i++) {
            saved.add(session("edge-" + (i < 10 ? "0" : "") + i, "198.51.100." + (100 + i), 0));
        }
        Servers.saved(saved);
        Lookout lookout = scope.lookoutForPreview();
        long gib = 1L << 30;
        lookout.showForPreview(server("web-01"), new com.kubo.monitor.Waiting(0, 0, System.currentTimeMillis() / 1000));
        lookout.showForPreview(server("db-01"), new com.kubo.monitor.Waiting(38, 9, System.currentTimeMillis() / 1000
                - 86_400 * 12));
        lookout.showForPreview(server("shop-fr"), vitals("shop-fr", "Ubuntu 22.04.5 LTS", 0.91, 2, 5.4, 4 * gib,
                gib / 5, "/", 80 * gib, 0.95, List.of(), false, 8640000), wave(0.8, 3));
        lookout.showForPreview(server("shop-fr"), serving("nginx 80 443", "php8.1-fpm 9000-", "mariadb 3306-",
                "ssh 22"), 24);
        lookout.showForPreview(server("mail-01"), vitals("mail-01", "Debian GNU/Linux 12 (bookworm)", 0.05, 2,
                0.1, 4 * gib, 2 * gib, "/", 40 * gib, 0.62, List.of("postfix.service", "dovecot.service"), true,
                432000), wave(0.06, 4));
        lookout.showForPreview(server("mail-01"), serving("rspamd 11332- 11333- 11334-", "ssh 22"), 31);
        // A machine at home: it has a heat of its own, and disks it can lose.
        com.kubo.monitor.Vitals nas = vitals("nas", "Debian GNU/Linux 13 (trixie)", 0.18, 4, 0.7, 16 * gib, 9 * gib,
                "/srv/media", 8000 * gib, 0.88, List.of(), false, 5184000);
        lookout.showForPreview(server("nas"), new com.kubo.monitor.Vitals(nas.hostname(), nas.os(), nas.cpu(),
                nas.cores(), nas.load(), nas.memory(), nas.free(), nas.disk(), nas.failed(), true, -1, nas.uptime(),
                new com.kubo.hardware.Hardware.Sensor("coretemp", "Package id 0",
                        com.kubo.hardware.Hardware.Part.PROCESSOR, "", 58, 100), List.of("md0"),
                "6.12.63+deb13-amd64"), wave(0.2, 5));
        lookout.showForPreview(server("nas"), new com.kubo.monitor.Waiting(12, 3, System.currentTimeMillis() / 1000));
        lookout.showForPreview(server("nas"), serving("smbd 139 445", "jellyfin 8096", "immich 2283",
                "nfs-server 2049", "ssh 22"), 0.6);
        for (int i = 1; many && i <= 9; i++) {
            lookout.showForPreview(server("edge-0" + i), vitals("edge-0" + i, "Alpine Linux v3.20", 0.03 * i, 1,
                    0.1, gib, gib / 2, "/", 10 * gib, 0.1 * i, null, false, 86400L * i), wave(0.03 * i, i));
            lookout.showForPreview(server("edge-0" + i), serving("caddy 80 443"), 20 + 7 * i);
        }
        lookout.failForPreview(server("backup-02"), new com.kubo.ui.connection.Reaching.Failure(
                com.kubo.ui.connection.Reaching.Why.PASSWORD, com.kubo.i18n.Words.t("password needed")));
        lookout.sleepForPreview(server("staging"), picked != null && picked.equals("staging"));
        lookout.failForPreview(server("192.0.2.77"), new com.kubo.ui.connection.Reaching.Failure(
                com.kubo.ui.connection.Reaching.Why.NO_ANSWER, com.kubo.i18n.Words.t("no answer")));
        scope.drawForPreview(0);
        if (picked != null) {
            scope.pickForPreview(picked);
        }
        return scope;
    }

    /** One server that does everything, and another on a network this computer is not on. */
    private static ServersScope pro(List<String> programs, String picked) throws Exception {
        ProServers.One one = ProServers.everything();
        Map<String, Road> roads = new java.util.HashMap<>(ProServers.roads(List.of(one), false));
        roads.put("10.97.0.241", new Road(Road.Kind.ELSEWHERE, "", "", "", "10.97.0.241"));
        Road.pretend(roads);
        com.kubo.connection.SavedSession own = session(one.name(), one.host(), 9);
        ServersScope scope = scope(Servers.forPreview(own));
        Servers.saved(List.of(own, session("", "10.97.0.241", 8)));
        Lookout lookout = scope.lookoutForPreview();
        lookout.showForPreview(server(one.name()), one.vitals(), one.busy());
        lookout.showForPreview(server(one.name()), ProServers.serving(programs), 18);
        scope.drawForPreview(0);
        if (picked != null) {
            scope.pickForPreview(picked);
        }
        return scope;
    }

    /** The servers of a company, behind its private network, all open: who calls whom is known. */
    private static ServersScope company(int count, String picked) throws Exception {
        List<ProServers.One> all = ProServers.company().subList(0, count);
        Road.pretend(ProServers.roads(all, true));
        List<com.kubo.connection.SavedSession> saved = ProServers.saved(all);
        ServersScope scope = scope(Servers.forPreview(saved.get(0)));
        Servers.saved(saved);
        for (Server one : List.copyOf(Servers.saved())) {
            Servers.open(one, opened -> { });
            Servers.opened(one, null);
        }
        Lookout lookout = scope.lookoutForPreview();
        Map<Server, BridgeRead> reads = new java.util.LinkedHashMap<>();
        for (ProServers.One one : all) {
            Server here = server(one.name());
            lookout.showForPreview(here, one.vitals(), one.busy());
            lookout.showForPreview(here, one.serving(), one.answers());
            reads.put(here, ProServers.read(one, ProServers.calls().get(one.name())));
        }
        scope.showBridgesForPreview(reads);
        if (picked != null) {
            scope.pickForPreview(picked);
        }
        return scope;
    }

    /** Sixty servers alike, one open, the others looked at. */
    private static ServersScope sixty() throws Exception {
        List<ProServers.One> all = ProServers.many(60);
        Road.pretend(ProServers.roads(all, false));
        List<com.kubo.connection.SavedSession> saved = ProServers.saved(all);
        ServersScope scope = scope(Servers.forPreview(saved.get(0)));
        Servers.saved(saved);
        Lookout lookout = scope.lookoutForPreview();
        for (ProServers.One one : all) {
            Server here = server(one.name());
            lookout.showForPreview(here, one.vitals(), one.busy());
            lookout.showForPreview(here, one.serving(), one.answers());
        }
        scope.drawForPreview(0);
        return scope;
    }

    private static Server server(String name) {
        return java.util.stream.Stream.concat(Servers.all().stream(), Servers.saved().stream())
                .filter(one -> one.name().equals(name)).findFirst().orElseThrow();
    }

    private static com.kubo.connection.SavedSession session(String name, String host, long used) {
        return new com.kubo.connection.SavedSession(host, "deploy", host, 22,
                com.kubo.connection.SavedSession.Auth.PASSWORD, "", "", used, "", name);
    }

    private static com.kubo.monitor.Vitals vitals(String name, String os, double cpu, int cores, double load,
                                                  long memory, long free, String mount, long disk, double used,
                                                  List<String> failed, boolean reboot, long uptime) {
        long taken = (long) (disk * used);
        return new com.kubo.monitor.Vitals(name, os, cpu, cores, load, memory, free,
                new com.kubo.model.server.DiskPartition(mount, disk, taken, disk - taken), failed, reboot, 12, uptime);
    }

    /** A processor's last readings around one figure. */
    private static double[] wave(double around, int seed) {
        double[] all = new double[Lookout.HISTORY];
        for (int i = 0; i < all.length; i++) {
            all[i] = Math.max(0.01, Math.min(1, around * (1 + 0.55 * Math.sin(i * 0.9 + seed) * Math.cos(i * 0.37
                    + seed * 2))));
        }
        return all;
    }

    /** The screen of web-01, with db-01 open, backup-01 known and edge-01 failing. */
    private static ServersScope linked() throws Exception {
        roads();
        Server here = Servers.forPreview(session("web-01", "203.0.113.10", 10));
        Links read = Links.parse(READ);
        for (Link link : read.out()) {
            Server known = Servers.known(here, link);
            switch (link.name()) {
                case "db-01" -> Servers.opened(known, null);
                case "edge-01" -> Servers.failed(known, com.kubo.i18n.Words.t("connection refused"),
                        Server.Met.REFUSAL);
                default -> {
                }
            }
        }
        ServersScope scope = scope(here);
        scope.showForPreview(read, null, Map.of("db-01", true, "backup-01", true, "edge-01", false));
        return scope;
    }

    private static ServersScope scope(Server here) throws Exception {
        com.kubo.command.CommandService commands = new com.kubo.command.CommandService();
        // Nothing is run: every command answers that it was not.
        com.kubo.command.RemoteRunner runner = new com.kubo.command.RemoteRunner((command, input, timeout) ->
                new com.kubo.command.CommandEntry(java.time.Instant.now(), command, false,
                        com.kubo.command.CommandEntry.NOT_RUN, "", "preview", java.time.Duration.ZERO),
                commands, new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD),
                com.kubo.command.CommandService.Origin.LINKS);
        ServersScope scope = new ServersScope(here, commands, runner,
                com.kubo.ui.connection.ConnectionPreview.sampleStore());
        scope.setWho("deploy@" + here.name());
        return scope;
    }

    /** A screen's own window, the files of web-01, while db-01 is open too: its bar switches and splits. */
    private static Parent screenWindow() throws Exception {
        linked();
        Stage stage = new Stage();
        com.kubo.ui.files.FilesView files = new com.kubo.ui.files.FilesView(null);
        Parent root = KuboWindow.install(stage, Scenery.behind(files));
        Servers.bind(stage, Servers.first(), "files");
        return root;
    }

    /** The screen in Kubo's own window, so the bar shows the servers open. */
    private static Parent windowed(ServersScope scope) {
        Stage stage = new Stage();
        Parent root = KuboWindow.install(stage, Scenery.behind(scope));
        Servers.markMain(stage);
        Servers.bind(stage, Servers.first(), null);
        return root;
    }

    /** Only the pictures whose name holds one of these words, or all of them. */
    private static final String[] WANTED = System.getProperty("kubo.only", "").split(",");

    private static void snap(Path output, String name, Parent root, int width, int height) throws Exception {
        if (java.util.Arrays.stream(WANTED).noneMatch(name::matches) && !WANTED[0].isEmpty()) {
            return;
        }
        Scene scene = root.getScene();
        if (scene == null) {
            scene = new Scene(root instanceof KuboWindow ? root : Scenery.behind(root), width, height, Color.web("#050508"));
        } else if (scene.getWidth() != width) {
            // The same screen at another size: a fresh scene of that size.
            root = detach(root);
            scene = new Scene(root instanceof KuboWindow ? root : Scenery.behind(root), width, height, Color.web("#050508"));
        }
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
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
