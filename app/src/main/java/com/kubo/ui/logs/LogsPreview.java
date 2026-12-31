package com.kubo.ui.logs;

import com.kubo.logs.LogBook;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Session;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Renders the logs window with invented sessions; called by the files preview, on the JavaFX thread, or by itself.
 */
public final class LogsPreview {

    private static final String WHO = "alex@203.0.113.42:22";
    private static final ZoneId HERE = ZoneId.systemDefault();

    private LogsPreview() {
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
        LocalDate today = LocalDate.now();
        Session live = morning(today);
        List<Session> all = months(today);
        all.addFirst(live);
        shot(output, "logs", all, live, view -> { });
        shot(output, "logs-failed-one", all, live, view -> view.pickForPreview(1));
        shot(output, "logs-picked", all, live, view -> {
            view.pickForPreview(6);
            view.story().unfoldForPreview(1);
        });
        shot(output, "logs-several", all, live, view -> view.tickForPreview(2, 6));
        shot(output, "logs-a-thing", all, live, view -> {
            view.showForPreview(today, null, "", "nginx.service", null, null, false);
            view.pickForPreview(0);
        });
        shot(output, "logs-a-thing-whole", all, live, view -> view.showForPreview(today, null, "", "nginx.service", null, null, false));
        shot(output, "logs-found", all, live, view -> view.showForPreview(today, null, "shop-api", null, null, null, false));
        shot(output, "logs-each-once", all, live, view -> view.showForPreview(today, null, "", null, null, null, true));
        shot(output, "logs-a-day", all, live, view -> view.showForPreview(today.minusDays(3), null, "", null, null, null, false));
        shot(output, "logs-only-failed", all, live, view -> view.showForPreview(today, null, "", null, LogsStory.Only.FAILED, null, false));
        shot(output, "logs-export", all, live, view -> {
            view.tickForPreview(2, 6);
            view.exportForPreview();
        });
        shot(output, "logs-tidy", all, live, LogsView::tidyForPreview);
        shot(output, "logs-first-day", List.of(new Session(Path.of("first"), WHO, live.startedAt(), live.commands().subList(0, 3))), live,
                view -> { });
        Files.writeString(output.resolve("report.md"), LogReport.page("Logs", List.of(live), true));
        Files.writeString(output.resolve("script.sh"), LogReport.script("Logs", List.of(live)));
    }

    private static void shot(Path output, String name, List<Session> sessions, Session live, Consumer<LogsView> then) throws IOException {
        LogsView view = new LogsView(LogBook.of(sessions), sessions.size() == 1 ? null : live.path(), "alex@203.0.113.42");
        Scene scene = new Scene(Scenery.behind(view), 1365, 732, Color.web("#050508"));
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        then.accept(view);
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        view.getScene().getRoot().layout();
        WritableImage image = scene.snapshot(null);
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", output.resolve(name + ".png").toFile());
        view.shutdown();
        System.out.println("Wrote " + output.resolve(name + ".png").toAbsolutePath());
    }

    /** What a morning leaves behind. */
    private static Session morning(LocalDate day) {
        Making its = new Making(day.atTime(LocalTime.of(9, 12, 4)).atZone(HERE).toInstant());
        its.watch(6);
        its.asks("SERVICES", "systemctl list-units --type=service --all --no-pager --plain", 88, 9_400);
        its.asks("SERVICES", "systemctl show nginx.service --no-pager", 21, 2_300);
        its.does("SERVICES", "systemctl restart nginx.service", 1_240, true);
        its.watch(4);
        its.asks("NETWORK", "LC_ALL=C ss -tlnp", 34, 1_900);
        its.asks("NETWORK", "LC_ALL=C ufw status numbered", 212, 640);
        its.does("NETWORK", "ufw allow 443/tcp comment 'shop'", 318, true);
        its.watch(9);
        its.asks("FILES", "find '/srv/shop' -mindepth 1 -maxdepth 1 -printf '%f\\n'", 61, 1_830);
        its.typed("cd -- '/srv/shop' && git log --oneline -5", 44, 0, "");
        its.does("GITHUB", "git -C '/srv/shop' pull --ff-only", 2_850, false);
        its.does("DOCKER", "docker compose -f '/srv/shop/compose.yaml' up -d --build shop-api", 48_300, false);
        its.watch(5);
        its.does("DOCKER", "docker restart shop-api", 10_420, false);
        its.does("DOCKER", "docker restart shop-api", 10_260, false);
        its.asks("DOCKER", "docker ps -a --no-trunc --format '{{json .}}'", 64, 8_200);
        its.typed("tail -n 40 /var/log/nginx/error.log", 12, 1, "tail: cannot open '/var/log/nginx/error.log' for reading: Permission denied");
        its.does("FILES", "rm -rf --one-file-system -- '/srv/shop/tmp/build-2026-11'", 640, false);
        its.watch(3);
        its.fails("PACKAGES", "DEBIAN_FRONTEND=noninteractive apt-get install -y -- redis-tools", 3_100, 100,
                "E: Could not get lock /var/lib/dpkg/lock-frontend. It is held by process 8812 (unattended-upgr)", true);
        its.silent("MONITOR", "echo @@stat; head -n1 /proc/stat", 15_000, "No complete answer within 15 s");
        its.watch(4);
        its.does("PACKAGES", "DEBIAN_FRONTEND=noninteractive apt-get install -y -- redis-tools", 6_840, true);
        its.does("USERS", "usermod -aG docker -- 'lea'", 41, true);
        its.fails("SERVICES", "systemctl start shop-worker.service", 620, 1,
                "Job for shop-worker.service failed because the control process exited with error code.\nSee \"systemctl status shop-worker.service\"", true);
        its.watch(7);
        its.does("FILES", "chmod 640 -- '/srv/shop/.env'", 12, false);
        its.watch(8);
        return its.session("today");
    }

    /** What the months before it left. */
    private static List<Session> months(LocalDate today) {
        Random dice = new Random(7);
        List<Session> all = new ArrayList<>();
        String[][] deeds = {{"SERVICES", "systemctl restart nginx.service"}, {"SERVICES", "systemctl reload nginx.service"},
                {"DOCKER", "docker restart shop-api"}, {"DOCKER", "docker compose -f '/srv/shop/compose.yaml' up -d"},
                {"FILES", "mv -- '/srv/shop/old.conf' '/srv/shop/shop.conf'"}, {"PACKAGES", "apt-get upgrade -y"},
                {"NETWORK", "ufw deny from 198.51.100.7"}, {"USERS", "passwd -l -- 'lea'"}, {"GITHUB", "git -C '/srv/shop' pull --ff-only"},
                {"DATABASES", "pg_dump -Fc shop > '/var/backups/shop.dump'"}, {"TASKS", "crontab -u deploy -"}};
        for (int back = 1; back < 74; back++) {
            int many = back == 3 ? 4 : dice.nextInt(7) < 3 ? 0 : 1 + dice.nextInt(2);
            for (int i = many - 1; i >= 0; i--) {
                Making its = new Making(today.minusDays(back).atTime(8 + i * 4, dice.nextInt(60), dice.nextInt(60)).atZone(HERE).toInstant());
                int acts = dice.nextInt(5) == 0 ? 0 : 1 + dice.nextInt(back % 9 == 0 ? 26 : 8);
                its.watch(3 + dice.nextInt(8));
                for (int k = 0; k < acts; k++) {
                    String[] one = deeds[dice.nextInt(deeds.length)];
                    boolean root = !one[0].equals("DOCKER") && !one[0].equals("GITHUB");
                    if (dice.nextInt(11) == 0) {
                        its.fails(one[0], one[1], 300 + dice.nextInt(900), 1, "Failed: exit status 1", root);
                    } else {
                        its.does(one[0], one[1], 300 + dice.nextInt(4_000), root);
                    }
                    its.watch(dice.nextInt(12));
                }
                all.add(its.session(back + "-" + i));
            }
        }
        return all;
    }

    /** Commands one after the other. */
    private static final class Making {
        private final Instant start;
        private final List<Command> commands = new ArrayList<>();
        private Instant at;

        Making(Instant start) {
            this.start = start;
            this.at = start;
        }

        private void add(String origin, String command, int exit, long ms, long bytes, String error, boolean root, boolean typed) {
            commands.add(new Command(at, origin, command, exit, ms, bytes, error, root, typed));
            at = at.plusMillis(ms + 2_300);
        }

        void watch(int times) {
            for (int i = 0; i < times; i++) {
                add("MONITOR", "echo @@stat; head -n1 /proc/stat; echo @@meminfo; cat /proc/meminfo; echo @@net; cat /proc/net/dev", 0, 38 + i,
                        4_210, "",
                        false, false);
                at = at.plusSeconds(9);
            }
        }

        void asks(String origin, String command, long ms, long bytes) {
            add(origin, command, 0, ms, bytes, "", false, false);
        }

        void does(String origin, String command, long ms, boolean root) {
            add(origin, command, 0, ms, 40, "", root, false);
        }

        void fails(String origin, String command, long ms, int exit, String error, boolean root) {
            add(origin, command, exit, ms, 0, error, root, false);
        }

        void typed(String command, long ms, int exit, String error) {
            add("USER", command, exit, ms, exit == 0 ? 320 : 0, error, false, true);
        }

        void silent(String origin, String command, long ms, String error) {
            add(origin, command, -1, ms, 0, error, false, false);
        }

        Session session(String name) {
            return new Session(Path.of(name), WHO, start, commands);
        }
    }
}
