package com.kubo.ui.health;

import com.kubo.health.Finding;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

/**
 * Renders the health tab against sample answers, without a server. Run it with: gradlew previewHealth
 */
public final class HealthPreview {

    private HealthPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Map<String, List<Finding>> answers = new LinkedHashMap<>();
                answers.put("disk", List.of(new Finding(Finding.Severity.LOOK, "disk", "/ is 91% full",
                        "6.8 GB left of 75.0 GB", "/", Finding.Fix.NONE)));
                answers.put("services", List.of(
                        new Finding(Finding.Severity.FIX, "services", "2 services failed", "fail2ban, certs-renew",
                                "fail2ban", Finding.Fix.NONE),
                        new Finding(Finding.Severity.LOOK, "services", "1 service won't come back after a reboot",
                                "pm2-xana: running now, not started at boot", "pm2-xana", Finding.Fix.NONE)));
                answers.put("apps", List.of(new Finding(Finding.Severity.LOOK, "apps", "1 app not in pm2's saved list",
                        "gone after a reboot until saved", "", Finding.Fix.PM2_SAVE)));
                answers.put("tasks", List.of(new Finding(Finding.Severity.LOOK, "tasks", "nightly backup did not run",
                        "2 runs missing from the log  ·  last seen sun 15 nov", "cron:xana:1", Finding.Fix.NONE)));
                answers.put("users", List.of(
                        new Finding(Finding.Severity.LOOK, "users", "the ssh server accepts passwords",
                                "olivier sign in with a password only", "", Finding.Fix.NONE),
                        new Finding(Finding.Severity.UNSEEN, "users", "whether an account has an empty password",
                                "only root can read /etc/shadow  ·  4 accounts can sign in", "", Finding.Fix.NONE)));
                render(output, "health", answers);
                // The server of 2026-11-20: root off, ufw only root can read, ports shielded in truth.
                Map<String, List<Finding>> blind = new LinkedHashMap<>();
                blind.put("disk", List.of(new Finding(Finding.Severity.FINE, "disk", "the disks have room",
                        "/ 10%  ·  /boot/efi 7%", "", Finding.Fix.NONE)));
                blind.put("services", List.of(new Finding(Finding.Severity.FINE, "services",
                        "every service as it should be", "21 running", "", Finding.Fix.NONE)));
                blind.put("apps", List.of(new Finding(Finding.Severity.FINE, "apps", "1 app up and saved", "", "",
                        Finding.Fix.NONE)));
                blind.put("tasks", List.of(new Finding(Finding.Severity.FINE, "tasks", "8 tasks ran on time", "", "",
                        Finding.Fix.NONE)));
                blind.put("users", List.of(
                        new Finding(Finding.Severity.UNSEEN, "users", "whether an account has an empty password",
                                "only root can read /etc/shadow  ·  2 accounts can sign in", "", Finding.Fix.NONE),
                        new Finding(Finding.Severity.UNSEEN, "users", "whether ssh accepts passwords",
                                "only root can read the ssh server's settings here", "", Finding.Fix.NONE)));
                blind.put("network", List.of(new Finding(Finding.Severity.UNSEEN, "network",
                        "ports 3080, 5355 listen on every address",
                        "ufw is there, but only root can read whether it lets the internet in", "3080",
                        Finding.Fix.NONE)));
                blind.put("packages", List.of(new Finding(Finding.Severity.LOOK, "packages", "a reboot is waiting",
                        "an update needs it to take effect: the kernel, or a library everything uses", "",
                        Finding.Fix.NONE)));
                render(output, "health-no-root", blind);
                Map<String, List<Finding>> calm = new LinkedHashMap<>();
                calm.put("disk", List.of(new Finding(Finding.Severity.FINE, "disk", "the disks have room",
                        "/ 42%  ·  /boot 12%", "", Finding.Fix.NONE)));
                calm.put("services", List.of(new Finding(Finding.Severity.FINE, "services",
                        "every service as it should be", "21 running", "", Finding.Fix.NONE)));
                calm.put("apps", List.of(new Finding(Finding.Severity.FINE, "apps", "3 apps up and saved", "", "",
                        Finding.Fix.NONE)));
                calm.put("tasks", List.of(new Finding(Finding.Severity.FINE, "tasks", "9 tasks ran on time", "", "",
                        Finding.Fix.NONE)));
                calm.put("users", List.of(new Finding(Finding.Severity.FINE, "users",
                        "keys only: a password alone gets nobody in", "3 accounts can sign in", "", Finding.Fix.NONE)));
                calm.put("network", List.of(new Finding(Finding.Severity.FINE, "network",
                        "nothing exposed that should not be", "3 open to the internet, all expected", "",
                        Finding.Fix.NONE)));
                calm.put("packages", List.of(new Finding(Finding.Severity.FINE, "packages",
                        "no security update waiting", "4 other updates when convenient", "", Finding.Fix.NONE)));
                render(output, "health-calm", calm);
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void render(Path output, String name, Map<String, List<Finding>> answers) throws Exception {
        HealthView view = new HealthView(null, (area, focus) -> { });
        StackPane holder = new StackPane(view);
        holder.getStyleClass().add("scope-view");
        Scene scene = new Scene(holder, 1280, 720, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        view.setRootOn(false, "xana");
        view.showForPreview(answers);
        holder.applyCss();
        holder.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }
}
