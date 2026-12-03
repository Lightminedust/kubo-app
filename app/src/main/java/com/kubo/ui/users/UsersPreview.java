package com.kubo.ui.users;

import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.users.UserCommands;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the users screen against a sample server to PNG files, without a connection.
 * Run it with: gradlew previewUsers
 *
 * <p>The sample goes through the same readers as a real answer: getent as it prints, the first character of each
 * shadow entry, authorized_keys files, sshd -T, and last and lastb with -F. The server still accepts passwords,
 * one person has no key, and strangers knock all day.
 */
public final class UsersPreview {

    private static final ZoneOffset OFFSET = ZoneOffset.ofHours(1);
    private static final Instant NOW = LocalDateTime.parse("2026-11-17T14:32:00").toInstant(OFFSET);
    private static final DateTimeFormatter LAST = DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm:ss yyyy", Locale.ENGLISH);

    private UsersPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                UsersReport report = report(true);
                render(output, "users", 1400, 860, report, scope -> scope.pickForPreview("alex"));
                render(output, "users-other", 1400, 860, report, scope -> scope.pickForPreview("sam"));
                render(output, "users-postgres", 1400, 860, report, scope -> scope.pickForPreview("postgres"));
                render(output, "users-git", 1400, 860, report, scope -> scope.pickForPreview("git"));
                render(output, "users-lea", 1400, 860, report, scope -> scope.pickForPreview("lea"));
                render(output, "users-processes", 1400, 860, report, scope -> {
                    scope.pickForPreview("alex");
                    scope.processesForPreview(SAMPLE);
                });
                render(output, "users-sudo", 1400, 860, report, scope -> scope.sudoForPreview("deploy", null));
                render(output, "users-sudo-vim", 1400, 860, report,
                        scope -> scope.sudoForPreview("deploy", "/usr/bin/vim /etc/nginx/nginx.conf"));
                render(output, "users-suspend", 1400, 860, report, scope -> scope.suspendForPreview("deploy"));
                render(output, "users-leave", 1400, 860, report, scope -> scope.leaveForPreview("alex", "docker"));
                render(output, "users-failed", 1400, 860, report, scope -> {
                    scope.pickForPreview("deploy");
                    scope.failedForPreview();
                });
                List<com.kubo.keys.KeyRing.Entry> mine = List.of(
                        new com.kubo.keys.KeyRing.Entry("1", "kubo_ed25519", "ssh-ed25519",
                                AuthorizedKey.fingerprint(blob(1)), "ssh-ed25519 " + blob(1) + " alex@laptop",
                                "C:/Users/alex/.ssh/kubo_ed25519", "passphrase", true, 0, List.of()),
                        new com.kubo.keys.KeyRing.Entry("2", "ci-runner", "ssh-ed25519",
                                AuthorizedKey.fingerprint(blob(77)), "ssh-ed25519 " + blob(77) + " ci@runner-04",
                                "", "", false, 0, List.of()));
                render(output, "users-add", 1400, 860, report, scope -> scope.addKeyForPreview("deploy",
                        "ssh-ed25519 " + blob(77) + " ci@runner-04", mine));
                render(output, "users-add-private", 1400, 860, report, scope -> scope.addKeyForPreview("deploy",
                        "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQ", List.of()));
                // A new key for an account: kept by Kubo, then written to a folder without and with a passphrase,
                // then for an account that cannot sign in at all.
                render(output, "users-make-key", 1400, 860, report,
                        scope -> scope.makeKeyForPreview("sam", null, false));
                render(output, "users-make-key-folder", 1400, 860, report,
                        scope -> scope.makeKeyForPreview("sam", System.getProperty("user.home")
                                + java.io.File.separator + "Documents" + java.io.File.separator + "keys", false));
                render(output, "users-make-key-locked", 1400, 860, report,
                        scope -> scope.makeKeyForPreview("deploy", System.getProperty("user.home")
                                + java.io.File.separator + "Documents" + java.io.File.separator + "keys", true));
                render(output, "users-make-key-no-shell", 1400, 860, report,
                        scope -> scope.makeKeyForPreview("backup-sync", null, false));
                // The groups, at the size of a laptop's window: by account, by group, adding, one picked, everything
                // open, and in a small window.
                groups(output, "users-groups", 1365, 735, report, scope -> scope.groupsForPreview(false, null, null));
                groups(output, "users-groups-by", 1365, 735, report, scope -> scope.groupsForPreview(true, null, null));
                // Really clicked: the way to add one more under deploy.
                groups(output, "users-groups-add", 1365, 735, report, scope -> {
                    GroupsNet net = scope.groupsForPreview(false, null, null);
                    scope.applyCss();
                    scope.layout();
                    net.clickForPreview("add:deploy");
                    return net;
                });
                groups(output, "users-groups-restrict", 1365, 735, report, scope -> {
                    GroupsNet net = scope.groupsForPreview(false, null, null);
                    scope.applyCss();
                    scope.layout();
                    net.clickForPreview("link:sam/sudo/restrict");
                    return net;
                });
                groups(output, "users-groups-remove", 1365, 735, report, scope -> {
                    GroupsNet net = scope.groupsForPreview(false, null, null);
                    scope.applyCss();
                    scope.layout();
                    net.clickForPreview("link:alex/docker/remove");
                    return net;
                });
                groups(output, "users-groups-add-to", 1365, 735, report,
                        scope -> scope.groupsForPreview(true, "devs", null));
                groups(output, "users-groups-picked", 1365, 735, report,
                        scope -> scope.groupsForPreview(true, null, "devs"));
                groups(output, "users-groups-all", 1365, 735, report, scope -> {
                    GroupsNet net = scope.groupsForPreview(true, null, null);
                    net.unfold("ACCESS");
                    net.unfold("system");
                    return net;
                });
                groups(output, "users-groups-small", 1100, 620, report,
                        scope -> scope.groupsForPreview(false, "deploy", null));
                render(output, "users-share", 1400, 860, report, scope -> scope.sharingForPreview("devs",
                        "/srv/shop", new com.kubo.model.users.Sharing.Facts("deploy", "deploy", 0755, true, 1542,
                                false)));
                render(output, "users-processes-deploy", 1400, 860, report, scope -> {
                    scope.pickForPreview("deploy");
                    scope.processesForPreview(SAMPLE.replace("alex", "deploy"));
                });
                render(output, "users-keys-only", 1400, 860, report, UsersScope::passwordsForPreview);
                render(output, "users-root-door", 1400, 860, report, UsersScope::rootForPreview);
                render(output, "users-settings", 1400, 860, report, scope -> scope.settingsForPreview("sam"));
                render(output, "users-settings-root", 1400, 860, report, scope -> scope.settingsForPreview("root"));
                render(output, "users-delete", 1400, 860, report, scope -> scope.deleteForPreview("sam"));
                render(output, "users-deploy", 1400, 860, report, scope -> scope.pickForPreview("deploy"));
                render(output, "users-root", 1400, 860, report, scope -> scope.pickForPreview("root"));
                render(output, "users-settings-you", 1400, 860, report, scope -> scope.settingsForPreview("alex"));
                render(output, "users-new", 1400, 860, report, UsersScope::newAccountForPreview);
                render(output, "users-no-root", 1400, 860, report(false), scope -> scope.pickForPreview("alex"));
                mini(output, report);
                render(output, "users-narrow", 1100, 720, report, scope -> scope.pickForPreview("alex"));
                render(output, "users-tall", 1400, 1180, report, scope -> scope.pickForPreview("git"));
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    /** What sampling alex's processes gives: two readings of /proc a second apart, then ps. */
    private static final String SAMPLE = """
            @@tck
            100
            @@a
            90000.00 170000.00
            2101 (bash) S 1 2101 2101 0 -1 4194560 100 0 0 0 40 10 0 0 20 0 1 0 100 0 0
            2102 (node) S 1 2102 2102 0 -1 4194560 100 0 0 0 91000 12000 0 0 20 0 11 0 100 0 0
            2103 (sshd-session) S 1 2103 2103 0 -1 4194560 100 0 0 0 300 120 0 0 20 0 1 0 100 0 0
            2104 (python3) S 1 2104 2104 0 -1 4194560 100 0 0 0 7000 900 0 0 20 0 1 0 100 0 0
            @@b
            90001.00 170001.00
            2101 (bash) S 1 2101 2101 0 -1 4194560 100 0 0 0 40 10 0 0 20 0 1 0 100 0 0
            2102 (node) S 1 2102 2102 0 -1 4194560 100 0 0 0 91037 12004 0 0 20 0 11 0 100 0 0
            2103 (sshd-session) S 1 2103 2103 0 -1 4194560 100 0 0 0 300 121 0 0 20 0 1 0 100 0 0
            2104 (python3) S 1 2104 2104 0 -1 4194560 100 0 0 0 7004 901 0 0 20 0 1 0 100 0 0
            @@ps
             2101  5400   1820 -bash
             2102 81200 349200 node /srv/shop/web/server.js --port 3000
             2103  4100   1820 sshd-session: alex@pts/0
             2104  9800  86400 python3 /home/alex/jobs/sync.py
            @@end
            """;

    private static void render(Path output, String name, int width, int height, UsersReport report,
                               Consumer<UsersScope> then) throws IOException {
        UsersScope scope = new UsersScope(null);
        StackPane holder = new StackPane(scope);
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        holder.applyCss();
        holder.layout();
        scope.apply(report);
        if (report.asRoot()) {
            scope.handsForPreview();
        }
        then.accept(scope);
        holder.applyCss();
        holder.layout();
        scope.board().freezeForPreview(3);
        holder.applyCss();
        holder.layout();
        scope.board().freezeForPreview(3);
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        scope.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** The groups card over the screen: laid out to its window first, then stopped and drawn. */
    private static void groups(Path output, String name, int width, int height, UsersReport report,
                               java.util.function.Function<UsersScope, GroupsNet> then) throws IOException {
        UsersScope scope = new UsersScope(null);
        StackPane holder = new StackPane(scope);
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        holder.applyCss();
        holder.layout();
        scope.apply(report);
        scope.handsForPreview();
        GroupsNet net = then.apply(scope);
        for (int i = 0; i < 4; i++) {
            holder.applyCss();
            holder.layout();
        }
        scope.board().freezeForPreview(3);
        net.freeze(1.2);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", file.toFile());
        scope.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** The card other screens open over themselves. */
    private static void mini(Path output, UsersReport report) throws IOException {
        UsersMini card = new UsersMini(null, null, (account, addKey) -> { }, () -> { });
        StackPane holder = new StackPane(card);
        holder.setStyle("-fx-background-color: #050508;");
        Scene scene = new Scene(holder, 760, 780, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        card.apply(report);
        holder.applyCss();
        holder.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve("users-mini.png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** An ed25519 public key as authorized_keys carries it: made up, the same at each run. */
    static String blob(int seed) {
        byte[] point = new byte[32];
        new Random(seed).nextBytes(point);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] type = "ssh-ed25519".getBytes(StandardCharsets.US_ASCII);
        writeInt(bytes, type.length);
        bytes.writeBytes(type);
        writeInt(bytes, point.length);
        bytes.writeBytes(point);
        return Base64.getEncoder().encodeToString(bytes.toByteArray());
    }

    private static void writeInt(ByteArrayOutputStream bytes, int value) {
        bytes.write(value >>> 24);
        bytes.write(value >>> 16);
        bytes.write(value >>> 8);
        bytes.write(value);
    }

    private static String last(String user, String line, String from, Instant at, long minutes) {
        LocalDateTime start = LocalDateTime.ofInstant(at, OFFSET);
        LocalDateTime end = start.plusMinutes(minutes);
        return String.format("%-8s %-12s %-16s %s - %s  (%02d:%02d)%n", user, line, from, start.format(LAST),
                end.format(LAST), minutes / 60, minutes % 60);
    }

    /** The sample server, read with root on or off. */
    static UsersReport report(boolean root) {
        StringBuilder out = new StringBuilder();
        out.append("@@now\n").append(NOW.getEpochSecond()).append("\n+0100\n@@login\nalex\n");
        out.append("""
                @@passwd
                root:x:0:0:root:/root:/bin/bash
                daemon:x:1:1:daemon:/usr/sbin:/usr/sbin/nologin
                bin:x:2:2:bin:/bin:/usr/sbin/nologin
                sys:x:3:3:sys:/dev:/usr/sbin/nologin
                www-data:x:33:33:www-data:/var/www:/usr/sbin/nologin
                backup:x:34:34:backup:/var/backups:/usr/sbin/nologin
                systemd-network:x:997:997:systemd Network Management:/:/usr/sbin/nologin
                messagebus:x:100:107::/nonexistent:/usr/sbin/nologin
                sshd:x:101:65534::/run/sshd:/usr/sbin/nologin
                postgres:x:113:120:PostgreSQL administrator:/var/lib/postgresql:/bin/bash
                git:x:114:121:Gitea:/home/git:/bin/bash
                redis:x:115:122::/var/lib/redis:/usr/sbin/nologin
                alex:x:1000:1000:Alex:/home/alex:/bin/bash
                deploy:x:1001:1001::/home/deploy:/bin/bash
                sam:x:1002:1002:Sam:/home/sam:/bin/bash
                backup-sync:x:1003:1003::/srv/backup:/usr/sbin/nologin
                lea:x:1004:1004:Lea:/home/lea:/bin/bash
                nobody:x:65534:65534:nobody:/nonexistent:/usr/sbin/nologin
                @@uids
                UID_MIN 1000
                UID_MAX 60000
                @@allgroups
                root:x:0:
                adm:x:4:alex
                www-data:x:33:deploy
                sudo:x:27:alex,sam
                ssl-cert:x:110:postgres
                postgres:x:120:
                git:x:121:
                redis:x:122:
                systemd-journal:x:999:
                docker:x:998:alex
                alex:x:1000:
                deploy:x:1001:
                sam:x:1002:
                backup-sync:x:1003:
                lea:x:1004:
                devs:x:1010:sam,alex,deploy
                @@shells
                # /etc/shells: valid login shells
                /bin/sh
                /usr/bin/sh
                /bin/bash
                /usr/bin/bash
                /bin/zsh
                @@group
                sudo:x:27:alex,sam
                docker:x:998:alex
                """);
        out.append("@@shadow\n");
        if (root) {
            out.append("root:*:\nalex:$:\ndeploy:!:\nsam:$:\nbackup-sync:!:\nlea:$:1\n"
                    + "daemon:*:\nbin:*:\nsys:*:\nwww-data:*:\nbackup:*:\nsystemd-network:!:\nmessagebus:!:\n"
                    + "sshd:!:\npostgres:*:\ngit:!:\nredis:!:\nnobody:*:\n");
        }
        out.append("@@keys\n");
        if (root) {
            out.append("@@@ root\nssh-ed25519 ").append(blob(1)).append(" alex@laptop\n\n");
        }
        out.append("@@@ git\nssh-ed25519 ").append(blob(9)).append(" gitea-runner\n\n");
        out.append("@@@ lea\nssh-ed25519 ").append(blob(11)).append(" lea@macbook\n\n");
        out.append("@@@ alex\n# my laptop\nssh-ed25519 ").append(blob(1)).append(" alex@laptop\n")
                .append("ssh-ed25519 ").append(blob(2)).append(" alex@phone\n")
                .append("from=\"10.0.0.0/8\",no-pty ssh-ed25519 ").append(blob(3)).append(" backup pull\n\n");
        if (root) {
            out.append("@@@ deploy\nssh-ed25519 ").append(blob(4)).append(" github-actions\n")
                    .append("ssh-ed25519 ").append(blob(5)).append(" ci@runner-03\n\n");
        } else {
            out.append("@@! root\n@@! deploy\n");
        }
        if (root) {
            out.append("""
                    @@sshd
                    port 22
                    permitrootlogin prohibit-password
                    passwordauthentication yes
                    pubkeyauthentication yes
                    kbdinteractiveauthentication no
                    permitemptypasswords no
                    allowtcpforwarding yes
                    """);
        } else {
            out.append("@@sshd\n");
        }
        out.append("@@include\nInclude /etc/ssh/sshd_config.d/*.conf\n@@kubo\n");
        // Root reads sshd's journal, with the key of each session; without it, only last is left.
        out.append(root ? "@@journal\nopen\n@@sshlog\n" : "@@journal\n@@sshlog\n");
        Random random = new Random(17);
        if (root) {
            journal(out, random);
        }
        out.append("@@last\n");
        for (int day = 0; day < 15; day++) {
            Instant morning = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(5)).plusSeconds(random.nextInt(3600));
            if (day % 7 != 5 && morning.isBefore(NOW)) {
                out.append(last("alex", "pts/0", day % 3 == 0 ? "198.51.100.23" : "203.0.113.42", morning,
                        20 + random.nextInt(140)));
            }
            Instant deploy = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(1)).plusSeconds(random.nextInt(1800));
            if (day % 2 == 0 && deploy.isBefore(NOW)) {
                out.append(last("deploy", "pts/1", "140.82.112.4", deploy, 1));
            }
            if (day == 6 || day == 12) {
                out.append(last("sam", "pts/2", "192.0.2.80", NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(8)),
                        45));
            }
        }
        out.append(last("root", "pts/3", "203.0.113.42", NOW.minus(Duration.ofDays(9)), 12));
        out.append("reboot   system boot  6.1.0-27-amd64   Mon Nov  2 22:00:01 2026   still running\n\n")
                .append("wtmp begins Sun Nov  1 00:00:01 2026\n");
        // lastb is root's, and with root sshd's journal answers first.
        out.append("@@lastb\n@@closed\n");
        // What runs: alex's shell and its app hold docker and sudo but not devs, given since; deploy left docker
        // and its deploy still holds it.
        out.append("@@procs\n");
        int[][] runs = {
            {2101, 1000, 5400}, {2102, 1000, 81200}, {2103, 1000, 4100}, {2104, 1000, 9800},
            {2201, 1001, 3900}, {2202, 1001, 46000},
            {801, 33, 12400}, {802, 33, 38000}, {803, 33, 37600}, {804, 33, 36200},
            {901, 113, 28000}, {902, 113, 9100}, {903, 113, 8200}, {904, 113, 7900}, {905, 113, 12000},
            {950, 115, 14800}, {960, 100, 4800}, {970, 997, 6100}, {980, 0, 13100}, {981, 0, 9200}};
        for (int[] run : runs) {
            String groups = switch (run[1]) {
                case 1000 -> "4,27,998,1000";
                case 1001 -> "33,998,1001";
                case 113 -> "110,120";
                default -> "-";
            };
            out.append(run[0]).append(' ').append(run[1]).append(' ').append(run[2]).append(' ').append(groups)
                    .append('\n');
        }
        out.append("@@hidepid\n@@tools\nsystemctl /usr/bin/systemctl\nnologin /usr/sbin/nologin\n");
        out.append("@@end\n");
        String text = out.toString();

        List<Account> accounts = UserCommands.accounts(text);
        List<Account> services = UserCommands.services(text);
        SshdSettings sshd = SshdSettings.of(UserCommands.sshd(text), UserCommands.readsDropIns(text),
                UserCommands.section(text, "kubo"));
        UserCommands.SignIns signIns = UserCommands.signIns(text, NOW, OFFSET);
        String session = AuthorizedKey.fingerprint(blob(1));
        List<String> notes = root ? List.of() : List.of("the ssh server's settings need root to be read");
        // What root reads besides: deploy's sudo rule for nginx without a password, sam's end of contract,
        // backup-sync expired.
        java.util.Map<String, com.kubo.model.users.Standing> standings = new java.util.HashMap<>();
        if (root) {
            java.time.LocalDate today = java.time.LocalDate.ofInstant(NOW, OFFSET);
            standings.put("root", com.kubo.model.users.Standing.UNKNOWN
                    .withExpiry(com.kubo.model.users.Standing.Expiry.NEVER, null));
            standings.put("alex", new com.kubo.model.users.Standing(com.kubo.model.users.Standing.Expiry.NEVER, null,
                    com.kubo.model.users.Standing.Sudo.ASKS, List.of()));
            com.kubo.model.users.SudoFile deployRule = new com.kubo.model.users.SudoFile(
                    List.of("/usr/bin/systemctl restart nginx", "/usr/bin/systemctl reload nginx"), true);
            standings.put("deploy", new com.kubo.model.users.Standing(com.kubo.model.users.Standing.Expiry.NEVER,
                    null, com.kubo.model.users.Standing.Sudo.FREE_SOME, deployRule.commands(),
                    List.of(com.kubo.model.users.SudoFile.pathFor("deploy")), deployRule, false));
            standings.put("sam", new com.kubo.model.users.Standing(com.kubo.model.users.Standing.Expiry.ON,
                    today.plusDays(61), com.kubo.model.users.Standing.Sudo.FREE_ALL, List.of("ALL"),
                    List.of("/etc/sudoers.d/90-cloud-init-users"), com.kubo.model.users.SudoFile.NONE, false));
            standings.put("backup-sync", new com.kubo.model.users.Standing(com.kubo.model.users.Standing.Expiry.EXPIRED,
                    today.minusDays(20), com.kubo.model.users.Standing.Sudo.NONE, List.of()));
            standings.put("lea", new com.kubo.model.users.Standing(com.kubo.model.users.Standing.Expiry.SUSPENDED,
                    java.time.LocalDate.ofEpochDay(1), com.kubo.model.users.Standing.Sudo.NONE, List.of()));
            for (String service : List.of("daemon", "bin", "sys", "www-data", "backup", "systemd-network",
                    "messagebus", "sshd", "postgres", "git", "redis", "nobody")) {
                standings.put(service, new com.kubo.model.users.Standing(com.kubo.model.users.Standing.Expiry.NEVER,
                        null, com.kubo.model.users.Standing.Sudo.NONE, List.of()));
            }
        }
        return new UsersReport(NOW, OFFSET, "alex", session, accounts, sshd, signIns.logins(), signIns.failures(),
                signIns.failuresRead(), UserCommands.sudoGroup(UserCommands.groups(text)), notes, root,
                signIns.from(), UserCommands.allGroups(text), UserCommands.shells(text), standings, services,
                UserCommands.activity(text), UserCommands.activityRead(text), UserCommands.tools(text));
    }

    /** Two weeks of sshd's journal: the sign ins with their keys, and the strangers knocking. */
    private static void journal(StringBuilder out, Random random) {
        String laptop = AuthorizedKey.fingerprint(blob(1));
        String phone = AuthorizedKey.fingerprint(blob(2));
        String actions = AuthorizedKey.fingerprint(blob(4));
        int pid = 3000;
        for (int day = 14; day >= 0; day--) {
            Instant morning = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(5)).plusSeconds(random.nextInt(3600));
            if (day % 7 != 5 && morning.isBefore(NOW)) {
                accepted(out, pid++, morning, "alex", day % 3 == 0 ? "198.51.100.23" : "203.0.113.42",
                        day % 4 == 1 ? phone : laptop);
            }
            Instant deploy = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(1)).plusSeconds(random.nextInt(1800));
            if (day % 2 == 0 && deploy.isBefore(NOW)) {
                accepted(out, pid++, deploy, "deploy", "140.82.112.4", actions);
            }
            if (day == 6 || day == 12) {
                Instant at = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(8));
                out.append(at.getEpochSecond()).append(".000000 vps sshd-session[").append(pid++)
                        .append("]: Accepted password for sam from 192.0.2.80 port 51022 ssh2\n");
            }
        }
        accepted(out, pid++, NOW.minus(Duration.ofDays(9)), "root", "203.0.113.42", laptop);
        String[] names = {"admin", "root", "ubuntu", "test", "oracle", "postgres", "git", "user", "alex", "deploy"};
        String[] sources = {"45.12.1.9", "45.12.1.9", "45.12.1.9", "193.32.162.14", "61.177.172.140",
            "218.92.0.112", "92.255.85.37"};
        for (int i = 0; i < 260; i++) {
            long seconds = (long) (Math.pow(random.nextDouble(), 1.4) * 86_400 * 6);
            Instant at = NOW.minusSeconds(seconds);
            String name = names[random.nextInt(names.length)];
            String from = sources[random.nextInt(sources.length)];
            boolean known = name.equals("root") || name.equals("alex") || name.equals("deploy");
            out.append(at.getEpochSecond()).append(".000000 vps sshd-session[").append(pid++).append("]: ")
                    .append(known ? "Connection closed by authenticating user " + name + " " + from
                            + " port " + (40000 + i) + " [preauth]"
                            : "Invalid user " + name + " from " + from + " port " + (40000 + i)).append('\n');
        }
    }

    private static void accepted(StringBuilder out, int pid, Instant at, String user, String from, String key) {
        out.append(at.getEpochSecond()).append(".000000 vps sshd-session[").append(pid).append("]: Accepted publickey for ")
                .append(user).append(" from ").append(from).append(" port 51234 ssh2: ED25519 ").append(key).append('\n');
    }
}
