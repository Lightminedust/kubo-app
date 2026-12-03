package com.kubo.ui.services;

import com.kubo.model.services.BootState;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Surroundings;
import com.kubo.services.ServiceCommands;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the services screen against a sample server to PNG files, without a connection.
 * Run it with: gradlew previewServices
 *
 * <p>The sample is fed through the same parsers the real screen uses, so what the picture shows is what the
 * code reads, not what a hand-built object says it reads.
 */
public final class ServicesPreview {

    private ServicesPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                ServicesReport report = report();
                scope(output, "services", 1365, 735, report, "containerd.service", CONTAINERD_SHOW, "", scope -> {
                    scope.allowForPreview();
                    scope.linesForPreview(CONTAINERD_JOURNAL, false);
                });
                scope(output, "services-mail", 1365, 735, report, "exim4.service", EXIM_SHOW, "",
                        ServicesScope::allowForPreview);
                scope(output, "services-wide", 1600, 900, report, "nginx.service", SHOW, "",
                        ServicesScope::allowForPreview);
                scope(output, "services-small", 1100, 640, report, "docker.service", DOCKER_SHOW, "",
                        ServicesScope::allowForPreview);
                scope(output, "services-failed", 1365, 735, report, "redis-server.service", FAILED_SHOW, "", scope -> {
                    scope.allowForPreview();
                    scope.linesForPreview(FAILED_JOURNAL, false);
                });
                scope(output, "services-written", 1365, 735, report, "metrics.service", STATS_SHOW, DROP_IN,
                        ServicesScope::allowForPreview);
                scope(output, "services-timer", 1365, 735, report, "certbot.service", CERTBOT_SHOW, "",
                        ServicesScope::allowForPreview);
                scope(output, "services-file", 1365, 735, report, "nginx.service", SHOW, DROP_IN, scope -> {
                    scope.allowForPreview();
                    scope.linesForPreview(UNIT_FILE, true);
                });
                scope(output, "services-journal", 1365, 735, report, "containerd.service", CONTAINERD_SHOW, "",
                        scope -> {
                            scope.allowForPreview();
                            scope.linesForPreview(CONTAINERD_JOURNAL, false);
                            scope.enlargeForPreview();
                        });
                scope(output, "services-journal-closed", 1365, 735, report, "nginx.service", SHOW, "", scope -> {
                    scope.allowForPreview();
                    scope.linesForPreview(CLOSED_JOURNAL, false);
                });
                scope(output, "services-log", 1365, 735, report, "containerd.service", CONTAINERD_SHOW, "", scope -> {
                    scope.allowForPreview();
                    scope.consoleForPreview(false, sent());
                });
                scope(output, "services-find", 1365, 735, report, "postgresql@16-main.service", POSTGRES_SHOW, "",
                        scope -> scope.filterForPreview("postgres"));
                scope(output, "services-system", 1365, 735, report, "nginx.service", SHOW, "",
                        scope -> scope.board().unfoldForPreview(com.kubo.model.services.Shelf.Kind.SYSTEM));
                scope(output, "services-idle", 1365, 735, large(), "nginx.service", SHOW, "",
                        scope -> scope.openForPreview(Standing.IDLE));
                scope(output, "services-tree", 1365, 735, report, "nginx.service", SHOW, "",
                        scope -> scope.board().followForPreview("php8.2-fpm.service"));
                scope(output, "services-new", 1365, 735, report, "nginx.service", SHOW, "",
                        scope -> scope.newServiceForPreview("/opt/backup/run.sh", "/opt/backup"));
                scope(output, "services-new-empty", 1365, 735, report, "nginx.service", SHOW, "",
                        scope -> scope.newServiceForPreview("", ""));
                scope(output, "services-limits", 1365, 735, report, "nginx.service", SHOW, "",
                        scope -> scope.limitsForPreview("512M", "50%"));
                scope(output, "services-settings", 1365, 735, report, "nginx.service", SHOW, DROP_IN,
                        ServicesScope::settingsForPreview);
                scope(output, "services-confirm", 1365, 735, report, "nginx.service", SHOW, "",
                        ServicesScope::confirmForPreview);
                reading(output);
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    /** The whole screen, filled from the sample, one service picked and its journal read. */
    private static void scope(Path output, String name, int width, int height, ServicesReport report, String pick,
                              String show, String dropIn, Consumer<ServicesScope> then) throws IOException {
        ServicesScope scope = new ServicesScope(null, null, null, null, null);
        StackPane holder = new StackPane(scope);
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        holder.applyCss();
        holder.layout();
        scope.preview(report, around());
        scope.pickForPreview(pick, ServiceCommands.parseShow(show), dropIn);
        scope.linesForPreview(JOURNAL, false);
        then.accept(scope);
        holder.applyCss();
        holder.layout();
        scope.board().freezeForPreview(2.4);
        scope.life().freeze(2.4);
        freeze(scope);
        holder.applyCss();
        holder.layout();
        scope.board().freezeForPreview(2.4);
        // What the lists put off to the next turn happens here, as it does in a window.
        for (int i = 0; i < 4; i++) {
            holder.applyCss();
            holder.layout();
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
        holder.applyCss();
        holder.layout();
        write(scene, output, name);
        scope.shutdown();
    }

    private static void freeze(javafx.scene.Parent parent) {
        for (javafx.scene.Node node : parent.getChildrenUnmodifiable()) {
            if (node instanceof com.kubo.ui.ActionPreview preview) {
                preview.freezeAt(0.45);
            } else if (node instanceof com.kubo.ui.Flow flow && !(node instanceof ServicesBoard)) {
                flow.freeze(2.4);
            } else if (node instanceof javafx.scene.control.ScrollPane scroll
                    && scroll.getContent() instanceof javafx.scene.Parent inside) {
                freeze(inside);
            } else if (node instanceof javafx.scene.Parent inside) {
                freeze(inside);
            }
        }
    }

    /** The screen as it opens: the journal of what systemd is being asked, over the board it will fill. */
    private static void reading(Path output) throws IOException {
        ServicesScope scope = new ServicesScope(null, null, null, null, null);
        StackPane holder = new StackPane(scope);
        Scene scene = new Scene(holder, 1365, 735, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        holder.applyCss();
        holder.layout();
        scope.readingForPreview();
        holder.applyCss();
        holder.layout();
        write(scene, output, "services-reading");
        scope.shutdown();
    }

    private static void write(Scene scene, Path output, String name) throws IOException {
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static final String CLOSED_JOURNAL = """
            Hint: You are currently not seeing messages from other users and the system.
                  Users in groups 'adm', 'systemd-journal' can see all messages.
                  Pass -q to turn off this notice.
            -- No entries --
            """;

    private static final String DROP_IN = """
            [Service]
            Restart=always
            MemoryMax=512M
            """;

    private static final String FAILED_SHOW = """
            Id=redis-server.service
            Description=Advanced key-value store
            Type=notify
            ExecStart={ path=/usr/bin/redis-server ; argv[]=/usr/bin/redis-server /etc/redis/redis.conf ; ignore_errors=no }
            FragmentPath=/lib/systemd/system/redis-server.service
            MainPID=0
            NRestarts=5
            Restart=always
            Result=exit-code
            """;

    private static final String FAILED_JOURNAL = """
            2026-11-12T08:41:02+0000 vps systemd[1]: Starting redis-server.service - Advanced key-value store...
            2026-11-12T08:41:02+0000 vps redis-server[30211]: *** FATAL CONFIG FILE ERROR (Redis 7.0.15) ***
            2026-11-12T08:41:02+0000 vps redis-server[30211]: >>> 'maxmemory 2gb hard'
            2026-11-12T08:41:02+0000 vps redis-server[30211]: wrong number of arguments
            2026-11-12T08:41:02+0000 vps systemd[1]: redis-server.service: Main process exited, code=exited, status=1/FAILURE
            2026-11-12T08:41:02+0000 vps systemd[1]: redis-server.service: Failed with result 'exit-code'.
            2026-11-12T08:41:02+0000 vps systemd[1]: Failed to start redis-server.service - Advanced key-value store.
            2026-11-12T08:41:03+0000 vps systemd[1]: redis-server.service: Scheduled restart job, restart counter is at 5.
            2026-11-12T08:41:03+0000 vps systemd[1]: redis-server.service: Start request repeated too quickly.
            """;

    private static final String POSTGRES_SHOW = """
            Id=postgresql@16-main.service
            Description=PostgreSQL Cluster 16-main
            Type=forking
            ExecStart={ path=/usr/bin/pg_ctlcluster ; argv[]=/usr/bin/pg_ctlcluster --skip-systemctl-redirect 16-main start ; ignore_errors=no }
            FragmentPath=/lib/systemd/system/postgresql@.service
            MainPID=1043
            MemoryCurrent=91226112
            TasksCurrent=8
            ActiveEnterTimestamp=Fri 2026-09-18 04:12:16 UTC
            NRestarts=0
            Restart=on-failure
            Result=success
            """;

    private static final String DOCKER_SHOW = """
            Id=docker.service
            Description=Docker Application Container Engine
            Type=notify
            ExecStart={ path=/usr/bin/dockerd ; argv[]=/usr/bin/dockerd -H fd:// --containerd=/run/containerd/containerd.sock ; ignore_errors=no }
            FragmentPath=/lib/systemd/system/docker.service
            MainPID=977
            MemoryCurrent=78118912
            TasksCurrent=14
            ActiveEnterTimestamp=Fri 2026-09-18 04:12:11 UTC
            NRestarts=0
            Restart=always
            Result=success
            """;

    static Surroundings around() {
        return new Surroundings(ServiceCommands.parseRelations(RELATIONS + SMALL_RELATIONS),
                ServiceCommands.parseFacts(FACTS));
    }

    private static List<com.kubo.command.CommandService.Logged> sent() {
        List<com.kubo.command.CommandService.Logged> sent = new ArrayList<>();
        java.time.Instant at = java.time.Instant.parse("2026-12-02T16:54:26Z");
        for (String command : List.of(ServiceCommands.PRESENT, ServiceCommands.UNITS, ServiceCommands.UNIT_FILES,
                ServiceCommands.BLAME, ServiceCommands.BOOT_TIME)) {
            sent.add(new com.kubo.command.CommandService.Logged(new com.kubo.command.CommandEntry(at, command, false, 0,
                    "", "", Duration.ofMillis(651)), com.kubo.command.CommandService.Origin.SERVICES, false));
            at = at.plusSeconds(1);
        }
        return sent;
    }

    private static final String FACTS = """
            Id=metrics.service
            FragmentPath=/etc/systemd/system/metrics.service
            MemoryCurrent=48234496

            Id=backup-sync.service
            FragmentPath=/etc/systemd/system/backup-sync.service
            MemoryCurrent=1048576

            Id=pm2-alex.service
            FragmentPath=/etc/systemd/system/pm2-alex.service
            MemoryCurrent=391118848

            Id=nginx.service
            FragmentPath=/usr/lib/systemd/system/nginx.service
            MemoryCurrent=12648448

            Id=docker.service
            FragmentPath=/usr/lib/systemd/system/docker.service
            MemoryCurrent=201221632

            Id=containerd.service
            FragmentPath=/usr/lib/systemd/system/containerd.service
            MemoryCurrent=123312538

            Id=postgresql@16-main.service
            FragmentPath=/usr/lib/systemd/system/postgresql@.service
            MemoryCurrent=91226112

            Id=php8.2-fpm.service
            FragmentPath=/usr/lib/systemd/system/php8.2-fpm.service
            MemoryCurrent=33554432

            Id=ssh.service
            FragmentPath=/usr/lib/systemd/system/ssh.service
            MemoryCurrent=7340032

            Id=rsyslog.service
            FragmentPath=/usr/lib/systemd/system/rsyslog.service
            MemoryCurrent=3145728
            """;

    private static final String CONTAINERD_SHOW = """
            Id=containerd.service
            Description=containerd container runtime
            Type=notify
            ExecStart={ path=/usr/bin/containerd ; argv[]=/usr/bin/containerd ; ignore_errors=no }
            FragmentPath=/usr/lib/systemd/system/containerd.service
            MainPID=721
            MemoryCurrent=123312538
            MemoryMax=infinity
            CPUQuotaPerSecUSec=infinity
            TasksCurrent=60
            ActiveEnterTimestamp=Tue 2026-11-24 09:23:46 CET
            NRestarts=0
            Restart=always
            RestartUSec=5s
            Result=success
            """;

    private static final String EXIM_SHOW = """
            Id=exim4.service
            Description=exim Mail Transport Agent
            Type=exec
            ExecStart={ path=/usr/sbin/exim4 ; argv[]=/usr/sbin/exim4 -bdf -q30m ; ignore_errors=no }
            FragmentPath=/usr/lib/systemd/system/exim4.service
            MainPID=422950
            MemoryCurrent=17616077
            MemoryMax=infinity
            TasksCurrent=1
            ActiveEnterTimestamp=Thu 2026-11-26 06:24:10 CET
            NRestarts=0
            Restart=no
            Result=success
            """;

    private static final String STATS_SHOW = """
            Id=metrics.service
            Description=Metrics collector
            Type=simple
            ExecStart={ path=/usr/bin/node ; argv[]=/usr/bin/node /srv/shop/stats/collector.js ; ignore_errors=no }
            FragmentPath=/etc/systemd/system/metrics.service
            MainPID=1932
            MemoryCurrent=48234496
            MemoryMax=536870912
            CPUQuotaPerSecUSec=500ms
            TasksCurrent=11
            ActiveEnterTimestamp=Tue 2026-12-01 02:10:05 CET
            NRestarts=3
            Restart=always
            RestartUSec=5s
            Result=success
            """;

    private static final String CERTBOT_SHOW = """
            Id=certbot.service
            Description=Certbot
            Type=oneshot
            ExecStart={ path=/usr/bin/certbot ; argv[]=/usr/bin/certbot -q renew ; ignore_errors=no }
            FragmentPath=/usr/lib/systemd/system/certbot.service
            TriggeredBy=certbot.timer
            MainPID=0
            NRestarts=0
            Restart=no
            Result=success
            """;

    private static final String CONTAINERD_JOURNAL = """
            2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.101200001+01:00" level=info msg="loading plugin" id=io.containerd.snapshotter.v1.overlayfs type=io.containerd.snapshotter.v1
            2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.102200001+01:00" level=info msg="skip loading plugin" error="devmapper not configured" id=io.containerd.snapshotter.v1.devmapper type=io.containerd.snapshotter.v1
            2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.120200001+01:00" level=warning msg="failed to load plugin" error="aufs is not supported" id=io.containerd.snapshotter.v1.aufs
            2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.220200001+01:00" level=info msg=serving... address=/run/containerd/containerd.sock
            2026-11-24T09:23:46+0100 vmi containerd[721]: time="2026-11-24T09:23:46.221200001+01:00" level=info msg="containerd successfully booted in 0.142011s"
            2026-11-24T09:23:46+0100 vmi systemd[1]: Started containerd.service - containerd container runtime.
            2026-12-01T22:03:10+0100 vmi containerd[721]: time="2026-12-01T22:03:10.880200001+01:00" level=info msg="shim disconnected" id=4f1a namespace=moby
            2026-12-01T22:03:11+0100 vmi containerd[721]: time="2026-12-01T22:03:11.880200001+01:00" level=warning msg="cleaning up after shim disconnected" id=4f1a namespace=moby
            2026-12-01T22:03:11+0100 vmi containerd[721]: time="2026-12-01T22:03:11.980200001+01:00" level=info msg="cleaning up dead shim" namespace=moby
            2026-12-01T22:03:12+0100 vmi containerd[721]: time="2026-12-01T22:03:12.980200001+01:00" level=info msg="cleaning up dead shim" namespace=moby
            2026-12-01T22:03:13+0100 vmi containerd[721]: time="2026-12-01T22:03:13.980200001+01:00" level=error msg="failed to handle event" error="task 4f1a not found: not found"
            2026-12-02T17:40:02+0100 vmi containerd[721]: time="2026-12-02T17:40:02.480200001+01:00" level=info msg="connecting to shim 03efb03ae53569fc56460b001ee00f485a89e4197601e5a75f8729d644ae9091" address="unix:///run/containerd/s/03efb03ae53569fc56460b001ee00f485a89e4197601e5a75f8729d644ae9091" namespace=moby protocol=ttrpc version=3
            """;

    /**
     * A server the size of the one this screen was built for: nineteen services up and a hundred idle units
     * around them. The listings are written out and read back through the same parsers as a real answer, so
     * what the picture shows is what the code reads.
     */
    static ServicesReport large() {
        StringBuilder units = new StringBuilder();
        StringBuilder files = new StringBuilder();
        StringBuilder blame = new StringBuilder();
        for (int i = 0; i < RUNNING.length; i++) {
            String name = RUNNING[i] + ".service";
            units.append(name).append(" loaded active running ").append(RUNNING[i]).append(" service\n");
            files.append(name).append(" enabled enabled\n");
            blame.append(String.format(java.util.Locale.ROOT, "%12.3fs %s%n", 13.7 / (i + 1), name));
        }
        for (String idle : IDLE) {
            String name = idle + ".service";
            units.append(name).append(" loaded inactive dead ").append(idle).append(" task\n");
            files.append(name).append(" static -\n");
        }
        Map<String, BootState> boots = ServiceCommands.parseUnitFiles(files.toString());
        Map<String, Duration> times = ServiceCommands.parseBlame(blame.toString());
        List<ServiceUnit> all = new ArrayList<>();
        for (ServiceUnit unit : ServiceCommands.parseUnits(units.toString())) {
            all.add(unit.withBoot(boots.getOrDefault(unit.name(), BootState.UNKNOWN))
                    .withStartup(times.get(unit.name())));
        }
        return new ServicesReport(all, Duration.ofMillis(32_100), Duration.ofMillis(28_000), List.of());
    }

    private static final String[] RUNNING = {
        "nginx", "postgresql@16-main", "php8.2-fpm", "docker", "containerd", "redis-server", "ssh", "cron",
        "rsyslog", "systemd-journald", "systemd-logind", "systemd-networkd", "systemd-resolved", "systemd-udevd",
        "dbus", "polkit", "chrony", "fail2ban", "pm2-alex",
    };

    /** The static one-shot units a Debian install carries: the long tail nobody ever reads in a terminal. */
    private static final String[] IDLE = buildIdle();

    private static String[] buildIdle() {
        String[] roots = {"apparmor", "auditd", "blk-availability", "certbot", "console-setup", "cryptdisks",
            "dpkg-db-backup", "e2scrub_all", "e2scrub_reap", "emergency", "finalrd", "fstrim", "getty@tty1",
            "getty@tty2", "getty@tty3", "grub-common", "hwclock", "ifupdown-pre", "initrd-cleanup",
            "initrd-parse-etc", "initrd-switch-root", "initrd-udevadm-cleanup-db", "keyboard-setup",
            "kmod-static-nodes", "logrotate", "man-db", "modprobe@configfs", "modprobe@dm_mod",
            "modprobe@drm", "modprobe@efi_pstore", "modprobe@fuse", "modprobe@loop", "networking",
            "packagekit", "plymouth-quit", "plymouth-read-write", "plymouth-start", "postgresql",
            "procps", "quotaon", "rc-local", "rescue", "rsync", "setvtrgb", "ssh-agent", "sudo",
            "systemd-ask-password-console", "systemd-ask-password-wall", "systemd-binfmt",
            "systemd-boot-check-no-failures", "systemd-fsck-root", "systemd-fsckd", "systemd-halt",
            "systemd-hibernate", "systemd-hostnamed", "systemd-hwdb-update", "systemd-initctl",
            "systemd-journal-catalog-update", "systemd-journal-flush", "systemd-kexec", "systemd-localed",
            "systemd-machine-id-commit", "systemd-modules-load", "systemd-network-generator",
            "systemd-poweroff", "systemd-quotacheck", "systemd-random-seed", "systemd-reboot",
            "systemd-remount-fs", "systemd-suspend", "systemd-sysctl", "systemd-sysusers",
            "systemd-timedated", "systemd-timesyncd", "systemd-tmpfiles-clean", "systemd-tmpfiles-setup",
            "systemd-tmpfiles-setup-dev", "systemd-update-utmp", "systemd-user-sessions",
            "systemd-vconsole-setup", "ufw", "unattended-upgrades", "user-runtime-dir@1000", "user@1000",
            "uuidd", "apt-daily", "apt-daily-upgrade", "dbus-org.freedesktop.hostname1",
            "dbus-org.freedesktop.locale1", "dbus-org.freedesktop.login1", "dbus-org.freedesktop.timedate1",
            "docker-cleanup", "getty-static", "ifup@eth0", "kmod", "lvm2-monitor", "lvm2-pvscan",
            "openvpn", "qemu-guest-agent", "serial-getty@ttyS0", "snapd", "sysstat", "udisks2", "wpa_supplicant",
        };
        return roots;
    }

    /** A Debian server with a web stack, a database, Docker, and two real problems on it. */
    static ServicesReport report() {
        Map<String, BootState> boots = ServiceCommands.parseUnitFiles(UNIT_FILES);
        Map<String, Duration> blame = ServiceCommands.parseBlame(BLAME);
        List<ServiceUnit> units = new ArrayList<>();
        for (ServiceUnit unit : ServiceCommands.parseUnits(UNITS)) {
            units.add(unit.withBoot(boots.getOrDefault(unit.name(), BootState.UNKNOWN))
                    .withStartup(blame.get(unit.name())));
        }
        return new ServicesReport(units, ServiceCommands.parseTotalBoot(BOOT_TIME),
                ServiceCommands.parseUserspace(BOOT_TIME), List.of());
    }

    private static final String UNITS = """
            accounts-daemon.service loaded active running Accounts Service
            apparmor.service loaded active exited Load AppArmor profiles
            atd.service loaded active running Deferred execution scheduler
            certbot.service loaded inactive dead Certbot
            chrony.service loaded active running chrony, an NTP client/server
            containerd.service loaded active running containerd container runtime
            cron.service loaded active running Regular background program processing daemon
            dbus.service loaded active running D-Bus System Message Bus
            docker.service loaded active running Docker Application Container Engine
            e2scrub_reap.service loaded active exited Remove Stale Online ext4 Metadata Check Snapshots
            exim4.service loaded active running exim Mail Transport Agent
            fail2ban.service loaded failed failed Fail2Ban Service
            metrics.service loaded active running Metrics collector
            getty@tty1.service loaded active running Getty on tty1
            keyboard-setup.service loaded active exited Set the console keyboard layout
            kmod-static-nodes.service loaded active exited Create List of Static Device Nodes
            backup-sync.service loaded active running Nightly backup
            logrotate.service loaded inactive dead Rotate log files
            man-db.service loaded inactive dead Daily man-db regeneration
            networkd-dispatcher.service loaded active running Dispatcher daemon for systemd-networkd
            nginx.service loaded active running A high performance web server and a reverse proxy server
            packagekit.service loaded inactive dead PackageKit Daemon
            php8.2-fpm.service loaded active running The PHP 8.2 FastCGI Process Manager
            pm2-alex.service loaded active running PM2 process manager
            polkit.service loaded active running Authorization Manager
            postgresql@16-main.service loaded active running PostgreSQL Cluster 16-main
            postgresql.service loaded active exited PostgreSQL RDBMS
            redis-server.service loaded failed failed Advanced key-value store
            rsyslog.service loaded active running System Logging Service
            ssh.service loaded active running OpenBSD Secure Shell server
            systemd-journald.service loaded active running Journal Service
            systemd-logind.service loaded active running User Login Management
            systemd-modules-load.service loaded active exited Load Kernel Modules
            systemd-networkd.service loaded active running Network Configuration
            systemd-random-seed.service loaded active exited Load/Save Random Seed
            systemd-resolved.service loaded active running Network Name Resolution
            systemd-sysctl.service loaded active exited Apply Kernel Variables
            systemd-tmpfiles-setup.service loaded active exited Create Volatile Files and Directories
            systemd-udevd.service loaded active running Rule-based Manager for Device Events
            systemd-user-sessions.service loaded active exited Permit User Sessions
            ufw.service loaded active exited Uncomplicated firewall
            unattended-upgrades.service loaded inactive dead Unattended Upgrades Shutdown
            user@1000.service loaded active running User Manager for UID 1000
            uuidd.service loaded inactive dead Daemon for generating UUIDs
            """;

    private static final String UNIT_FILES = """
            accounts-daemon.service enabled enabled
            apparmor.service enabled enabled
            atd.service enabled enabled
            certbot.service static -
            chrony.service enabled enabled
            containerd.service enabled enabled
            cron.service enabled enabled
            dbus.service static -
            docker.service disabled disabled
            e2scrub_reap.service enabled enabled
            exim4.service enabled enabled
            fail2ban.service enabled enabled
            metrics.service enabled enabled
            getty@tty1.service enabled enabled
            backup-sync.service enabled enabled
            pm2-alex.service enabled enabled
            keyboard-setup.service enabled enabled
            kmod-static-nodes.service static -
            logrotate.service static -
            man-db.service static -
            networkd-dispatcher.service enabled enabled
            nginx.service enabled enabled
            packagekit.service static -
            php8.2-fpm.service enabled enabled
            polkit.service static -
            postgresql@16-main.service indirect -
            postgresql.service enabled enabled
            redis-server.service enabled enabled
            rsyslog.service enabled enabled
            ssh.service enabled enabled
            systemd-journald.service static -
            systemd-logind.service static -
            systemd-modules-load.service static -
            systemd-networkd.service enabled enabled
            systemd-random-seed.service static -
            systemd-resolved.service enabled enabled
            systemd-sysctl.service static -
            systemd-tmpfiles-setup.service static -
            systemd-udevd.service static -
            systemd-user-sessions.service static -
            ufw.service enabled enabled
            unattended-upgrades.service enabled enabled
            user@1000.service static -
            uuidd.service indirect -
            """;

    private static final String BLAME = """
                     9.812s postgresql@16-main.service
                     4.203s docker.service
                     3.117s php8.2-fpm.service
                     2.006s containerd.service
                     1.442s networkd-dispatcher.service
                      988ms nginx.service
                      642ms systemd-udevd.service
                      511ms ssh.service
                      402ms systemd-resolved.service
                      318ms rsyslog.service
                      205ms chrony.service
                      144ms cron.service
                       92ms polkit.service
                       61ms ufw.service
                       44ms dbus.service
            """;

    private static final String RELATIONS = """
            Id=nginx.service
            Requires=
            Wants=redis-server.service
            After=postgresql@16-main.service php8.2-fpm.service network.target

            Id=pm2-alex.service
            Requires=
            Wants=
            After=nginx.service redis-server.service

            Id=fail2ban.service
            Requires=
            Wants=
            After=nginx.service rsyslog.service
            """;

    private static final String SMALL_RELATIONS = """
            Id=docker.service
            Requires=containerd.service
            Wants=network-online.target
            After=containerd.service basic.target firewalld.service systemd-journald.socket

            Id=nginx.service
            Requires=
            Wants=
            After=network.target remote-fs.target postgresql.service

            Id=php8.2-fpm.service
            Requires=
            Wants=
            After=nginx.service

            Id=fail2ban.service
            Requires=
            Wants=
            After=rsyslog.service nginx.service
            """;

    private static final String SHOW = """
            Id=nginx.service
            Description=A high performance web server and a reverse proxy server
            Type=forking
            ExecStart={ path=/usr/sbin/nginx ; argv[]=/usr/sbin/nginx -g daemon on; ; ignore_errors=no }
            FragmentPath=/lib/systemd/system/nginx.service
            MainPID=812
            MemoryCurrent=12648448
            TasksCurrent=5
            ActiveEnterTimestamp=Fri 2026-09-18 04:12:07 UTC
            NRestarts=0
            Restart=on-failure
            Result=success
            """;

    private static final String UNIT_FILE = """
            # /lib/systemd/system/nginx.service
            [Unit]
            Description=A high performance web server and a reverse proxy server
            After=network.target nss-lookup.target

            [Service]
            Type=forking
            PIDFile=/run/nginx.pid
            ExecStartPre=/usr/sbin/nginx -t -q -g 'daemon on; master_process on;'
            ExecStart=/usr/sbin/nginx -g 'daemon on; master_process on;'
            ExecReload=/usr/sbin/nginx -g 'daemon on; master_process on;' -s reload
            TimeoutStopSec=5
            KillMode=mixed

            [Install]
            WantedBy=multi-user.target
            """;

    private static final String JOURNAL = """
            2026-09-18T04:12:07+0000 vps systemd[1]: Starting nginx.service - A high performance web server...
            2026-09-18T04:12:07+0000 vps systemd[1]: Started nginx.service.
            2026-09-19T06:25:01+0000 vps systemd[1]: Reloading nginx.service.
            2026-09-19T06:25:01+0000 vps systemd[1]: Reloaded nginx.service.
            2026-09-20T03:00:14+0000 vps systemd[1]: Reloading nginx.service.
            2026-09-20T03:00:14+0000 vps systemd[1]: Reloaded nginx.service.
            """;

    private static final String BOOT_TIME =
            "Startup finished in 4.181s (kernel) + 21.507s (userspace) = 25.689s";
}
