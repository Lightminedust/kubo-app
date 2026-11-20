package com.kubo.ui.users;

import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Login;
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
                render(output, "users", 1400, 860, report, scope -> scope.pickForPreview("xana"));
                render(output, "users-other", 1400, 860, report, scope -> scope.pickForPreview("olivier"));
                render(output, "users-failed", 1400, 860, report, scope -> {
                    scope.pickForPreview("deploy");
                    scope.failedForPreview();
                });
                List<com.kubo.keys.KeyRing.Entry> mine = List.of(
                        new com.kubo.keys.KeyRing.Entry("1", "kubo_ed25519", "ssh-ed25519",
                                AuthorizedKey.fingerprint(blob(1)), "ssh-ed25519 " + blob(1) + " xana@laptop",
                                "C:/Users/xana/.ssh/kubo_ed25519", "passphrase", true, 0, List.of()),
                        new com.kubo.keys.KeyRing.Entry("2", "ci-runner", "ssh-ed25519",
                                AuthorizedKey.fingerprint(blob(77)), "ssh-ed25519 " + blob(77) + " ci@runner-04",
                                "", "", false, 0, List.of()));
                render(output, "users-add", 1400, 860, report, scope -> scope.addKeyForPreview("deploy",
                        "ssh-ed25519 " + blob(77) + " ci@runner-04", mine));
                render(output, "users-add-private", 1400, 860, report, scope -> scope.addKeyForPreview("deploy",
                        "-----BEGIN OPENSSH PRIVATE KEY-----\nb3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQ", List.of()));
                render(output, "users-keys-only", 1400, 860, report, UsersScope::passwordsForPreview);
                render(output, "users-settings", 1400, 860, report, scope -> scope.settingsForPreview("olivier"));
                render(output, "users-settings-you", 1400, 860, report, scope -> scope.settingsForPreview("xana"));
                render(output, "users-new", 1400, 860, report, UsersScope::newAccountForPreview);
                render(output, "users-no-root", 1400, 860, report(false), scope -> scope.pickForPreview("xana"));
                mini(output, report);
                render(output, "users-narrow", 1100, 720, report, scope -> scope.pickForPreview("xana"));
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void render(Path output, String name, int width, int height, UsersReport report,
                               Consumer<UsersScope> then) throws IOException {
        UsersScope scope = new UsersScope(null);
        StackPane holder = new StackPane(scope);
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        holder.applyCss();
        holder.layout();
        scope.apply(report);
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

    /** The card other screens open over themselves. */
    private static void mini(Path output, UsersReport report) throws IOException {
        UsersMini card = new UsersMini(null, null, (account, addKey) -> { }, () -> { });
        StackPane holder = new StackPane(card);
        holder.setStyle("-fx-background-color: #050508;");
        Scene scene = new Scene(holder, 760, 560, Color.web("#050508"));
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
        out.append("@@now\n").append(NOW.getEpochSecond()).append("\n+0100\n@@login\nxana\n");
        out.append("""
                @@passwd
                root:x:0:0:root:/root:/bin/bash
                daemon:x:1:1:daemon:/usr/sbin:/usr/sbin/nologin
                www-data:x:33:33:www-data:/var/www:/usr/sbin/nologin
                xana:x:1000:1000:Xana:/home/xana:/bin/bash
                deploy:x:1001:1001::/home/deploy:/bin/bash
                olivier:x:1002:1002:Olivier:/home/olivier:/bin/bash
                backup-sync:x:1003:1003::/srv/backup:/usr/sbin/nologin
                nobody:x:65534:65534:nobody:/nonexistent:/usr/sbin/nologin
                @@allgroups
                root:x:0:
                adm:x:4:xana
                www-data:x:33:deploy
                sudo:x:27:xana,olivier
                systemd-journal:x:999:
                docker:x:998:xana,deploy
                xana:x:1000:
                deploy:x:1001:
                olivier:x:1002:
                devs:x:1010:olivier,xana
                @@shells
                # /etc/shells: valid login shells
                /bin/sh
                /usr/bin/sh
                /bin/bash
                /usr/bin/bash
                /bin/zsh
                @@group
                sudo:x:27:xana,olivier
                docker:x:998:xana,deploy
                """);
        out.append("@@shadow\n");
        if (root) {
            out.append("root:*\nxana:$\ndeploy:!\nolivier:$\nbackup-sync:!\n");
        }
        out.append("@@keys\n");
        if (root) {
            out.append("@@@ root\nssh-ed25519 ").append(blob(1)).append(" xana@laptop\n\n");
        }
        out.append("@@@ xana\n# my laptop\nssh-ed25519 ").append(blob(1)).append(" xana@laptop\n")
                .append("ssh-ed25519 ").append(blob(2)).append(" xana@phone\n")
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
                out.append(last("xana", "pts/0", day % 3 == 0 ? "198.51.100.23" : "203.0.113.42", morning,
                        20 + random.nextInt(140)));
            }
            Instant deploy = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(1)).plusSeconds(random.nextInt(1800));
            if (day % 2 == 0 && deploy.isBefore(NOW)) {
                out.append(last("deploy", "pts/1", "140.82.112.4", deploy, 1));
            }
            if (day == 6 || day == 12) {
                out.append(last("olivier", "pts/2", "192.0.2.80", NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(8)),
                        45));
            }
        }
        out.append(last("root", "pts/3", "203.0.113.42", NOW.minus(Duration.ofDays(9)), 12));
        out.append("reboot   system boot  6.1.0-27-amd64   Mon Nov  2 22:00:01 2026   still running\n\n")
                .append("wtmp begins Sun Nov  1 00:00:01 2026\n");
        // lastb is root's, and with root sshd's journal answers first.
        out.append("@@lastb\n@@closed\n");
        out.append("@@end\n");
        String text = out.toString();

        List<Account> accounts = UserCommands.accounts(text);
        SshdSettings sshd = SshdSettings.of(UserCommands.sshd(text), UserCommands.readsDropIns(text),
                UserCommands.section(text, "kubo"));
        UserCommands.SignIns signIns = UserCommands.signIns(text, NOW, OFFSET);
        String session = AuthorizedKey.fingerprint(blob(1));
        List<String> notes = root ? List.of() : List.of("the ssh server's settings need root to be read");
        return new UsersReport(NOW, OFFSET, "xana", session, accounts, sshd, signIns.logins(), signIns.failures(),
                signIns.failuresRead(), UserCommands.sudoGroup(UserCommands.groups(text)), notes, root,
                signIns.from(), UserCommands.allGroups(text), UserCommands.shells(text));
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
                accepted(out, pid++, morning, "xana", day % 3 == 0 ? "198.51.100.23" : "203.0.113.42",
                        day % 4 == 1 ? phone : laptop);
            }
            Instant deploy = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(1)).plusSeconds(random.nextInt(1800));
            if (day % 2 == 0 && deploy.isBefore(NOW)) {
                accepted(out, pid++, deploy, "deploy", "140.82.112.4", actions);
            }
            if (day == 6 || day == 12) {
                Instant at = NOW.minus(Duration.ofDays(day)).minus(Duration.ofHours(8));
                out.append(at.getEpochSecond()).append(".000000 vps sshd-session[").append(pid++)
                        .append("]: Accepted password for olivier from 192.0.2.80 port 51022 ssh2\n");
            }
        }
        accepted(out, pid++, NOW.minus(Duration.ofDays(9)), "root", "203.0.113.42", laptop);
        String[] names = {"admin", "root", "ubuntu", "test", "oracle", "postgres", "git", "user", "xana", "deploy"};
        String[] sources = {"45.12.1.9", "45.12.1.9", "45.12.1.9", "193.32.162.14", "61.177.172.140",
            "218.92.0.112", "92.255.85.37"};
        for (int i = 0; i < 260; i++) {
            long seconds = (long) (Math.pow(random.nextDouble(), 1.4) * 86_400 * 6);
            Instant at = NOW.minusSeconds(seconds);
            String name = names[random.nextInt(names.length)];
            String from = sources[random.nextInt(sources.length)];
            boolean known = name.equals("root") || name.equals("xana") || name.equals("deploy");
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
