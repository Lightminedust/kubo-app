package com.kubo.ui.tools;

import com.kubo.model.packages.Forecast;
import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Renders the board of the tools on invented servers. */
public final class ToolsPreview {

    private ToolsPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/preview");
        Files.createDirectories(output);
        Platform.startup(() -> {
            try {
                render(output);
            } catch (IOException | RuntimeException failed) {
                failed.printStackTrace();
            } finally {
                Platform.exit();
            }
        });
    }

    public static void render(Path output) throws IOException {
        HelpersReport home = home();
        shot(output, "tools", "server", board -> board.forPreview(home, null, List.of(), null));
        shot(output, "tools-network", "network", board -> board.forPreview(home, null, List.of(), null));
        shot(output, "tools-missing", "hardware", board -> board.forPreview(home, Helper.SMART, List.of(), smart()));
        shot(output, "tools-here", "docker", board -> board.forPreview(home, Helper.DOCKER, List.of(), null));
        List<Helper> several = List.of(Helper.SMART, Helper.COMPOSE, Helper.GH, Helper.SQLITE);
        shot(output, "tools-several", "server", board -> board.forPreview(home, null, several, together()));
        shot(output, "tools-installing", "server", board -> {
            board.forPreview(home, null, several, together());
            board.installingForPreview(List.of("Reading package lists...", "Building dependency tree...",
                    "The following NEW packages will be installed:", "  docker-compose gh smartmontools sqlite3",
                    "Need to get 28.4 MB of archives.", "After this operation, 118 MB of additional disk space will be used.",
                    "Get:1 http://deb.example.org/debian trixie/main amd64 smartmontools amd64 7.4-3 [595 kB]",
                    "Get:2 http://deb.example.org/debian trixie/main amd64 gh amd64 2.46.0-3 [11.8 MB]"));
        });
        shot(output, "tools-installed", "server", board -> {
            board.forPreview(after(), null, List.of(), null);
            board.addedForPreview(List.of(Helper.SMART, Helper.COMPOSE));
        });
        shot(output, "tools-bare", "github", board -> board.forPreview(bare(), null, List.of(), null));
        shot(output, "tools-unread-lists", "github", board -> board.forPreview(bare(), Helper.GIT, List.of(),
                Forecast.read("Reading package lists...\nE: Unable to locate package git")));
        shot(output, "tools-other-system", "docker", board -> board.forPreview(alpine(), Helper.UFW, List.of(), null));
    }

    private static String line(String... words) {
        return String.join("\t", words);
    }

    private static List<String> facts() {
        long now = Instant.now().getEpochSecond();
        List<String> lines = new ArrayList<>(List.of(line("manager", "apt-get"), line("system", "Debian GNU/Linux 13 (trixie)"),
                line("free", "41875931136"), line("lists", String.valueOf(now - 3 * 86400)), line("compose", "docker-compose")));
        for (String[] one : new String[][]{{"unzip", "unzip", "6.0-29"}, {"xz", "xz-utils", "5.8.1-1"}, {"bzip2", "bzip2", "1.0.8-6"},
                {"lsof", "lsof", "4.99.4+dfsg-2"}, {"file", "file", "1:5.46-5"}, {"nginx", "nginx", "1.26.3-3+deb13u1"},
                {"fail2ban-client", "fail2ban", "1.1.0-8"}, {"dig", "bind9-dnsutils", "1:9.20.15-1"}, {"ping", "iputils-ping", "3:20240905-3"},
                {"docker", "docker.io", "26.1.5+dfsg1-9"}, {"psql", "postgresql-client-17", "17.7-0+deb13u1"},
                {"redis-server", "redis-server", "5:8.0.2-3"}, {"git", "git", "1:2.47.3-0+deb13u1"}, {"node", "nodejs", "20.19.2+dfsg-1"},
                {"wg", "wireguard-tools", "1.0.20210914-3"}, {"curl", "curl", "8.14.1-2"}, {"wget", "wget", "1.25.0-2"},
                {"rsync", "rsync", "3.4.1+ds1-5"}, {"htop", "htop", "3.4.1-5"}}) {
            lines.add(line("here", one[0], "/usr/bin/" + one[0]));
            lines.add(line("from", "/usr/bin/" + one[0], one[1], one[2]));
        }
        return lines;
    }

    private static HelpersReport home() {
        List<String> lines = facts();
        lines.addAll(List.of(line("found", "open", "5", "22 80 443 3000 8080"), line("found", "disks", "3", "sda sdb nvme0n1"),
                line("found", "alone", "1", ""), line("found", "github", "3", "/srv/shop/web/.git"),
                line("found", "bans", "1", "/var/lib/fail2ban/fail2ban.sqlite3"), line("found", "zst", "4", "/srv/backup/shop-2026-12-20.tar.zst"),
                line("found", "scripts", "6", "/usr/local/bin/backup.sh")));
        return HelpersReport.read(String.join("\n", lines));
    }

    private static HelpersReport after() {
        List<String> lines = facts();
        lines.addAll(List.of(line("here", "docker compose", ""), line("here", "smartctl", "/usr/sbin/smartctl"),
                line("from", "/usr/sbin/smartctl", "smartmontools", "7.4-3"), line("found", "scripts", "6", "/usr/local/bin/backup.sh")));
        return HelpersReport.read(String.join("\n", lines));
    }

    private static HelpersReport bare() {
        return HelpersReport.read(String.join("\n", line("manager", "apt-get"), line("system", "Ubuntu 24.04.3 LTS"), line("free", "8589934592"),
                line("found", "clones", "1", "/srv/shop/.git")));
    }

    private static HelpersReport alpine() {
        return HelpersReport.read(String.join("\n", line("manager", "apk"), line("system", "Alpine Linux v3.22"), line("free", "2147483648"),
                line("here", "docker", "/usr/bin/docker"), line("from", "/usr/bin/docker", "docker-cli", "28.3.3"),
                line("here", "docker compose", ""), line("here", "ping", "/bin/ping"), line("from", "/bin/ping", "busybox", "1.37.0"),
                line("here", "wget", "/usr/bin/wget"), line("from", "/usr/bin/wget", "busybox", "1.37.0")));
    }

    private static Forecast smart() {
        return Forecast.read("The following NEW packages will be installed:\n  smartmontools\n0 upgraded, 1 newly installed, 0 to remove and 4 not "
                + "upgraded.\nNeed to get 595 kB of archives.\nAfter this operation, 2,204 kB of additional disk space will be used.\n");
    }

    private static Forecast together() {
        return Forecast.read("The following NEW packages will be installed:\n  docker-compose gh libsqlite3-0 smartmontools sqlite3\n"
                + "0 upgraded, 5 newly installed, 0 to remove and 4 not upgraded.\nNeed to get 28.4 MB of archives.\n"
                + "After this operation, 118 MB of additional disk space will be used.\n");
    }

    private static void shot(Path output, String name, String from, Consumer<ToolBoard> fill) throws IOException {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        ToolBoard board = new ToolBoard(null, Runnable::run, from, new ToolBoard.Ways() {
            @Override
            public void open(String screen) {
            }

            @Override
            public void reveal(String path) {
            }

            @Override
            public void changed() {
            }
        }, () -> { });
        fill.accept(board);
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        StackPane root = new StackPane(scrim, board);
        root.getStyleClass().add("scope-view");
        Scene scene = new Scene(Scenery.behind(root), 1365, 732, Color.web("#050508"));
        for (int i = 0; i < 3; i++) {
            root.getScene().getRoot().applyCss();
            root.getScene().getRoot().layout();
        }
        WritableImage image = scene.snapshot(null);
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", output.resolve(name + ".png").toFile());
    }
}
