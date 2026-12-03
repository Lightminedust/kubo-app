package com.kubo.ui.health;

import com.kubo.health.Finding;
import com.kubo.health.Gauge;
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
                com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
                boolean fr = com.kubo.i18n.Words.french();
                Map<String, List<Finding>> answers = new LinkedHashMap<>();
                answers.put("disk", List.of(look("disk", t("{0} is {1}% full", "/", 91),
                        t("{0} left of {1}", fr ? "6,8 Go" : "6.8 GB", fr ? "75,0 Go" : "75.0 GB"), "/")));
                answers.put("services", List.of(
                        fix("services", t("{0} services failed", 2), "fail2ban, certs-renew", "fail2ban"),
                        look("services", t("1 service not started at boot"), "pm2-alex", "pm2-alex")));
                answers.put("apps", List.of(new Finding(Finding.Severity.LOOK, "apps", t("1 app not in pm2's saved list"),
                        t("gone after a reboot until saved"), "", Finding.Fix.PM2_SAVE)));
                answers.put("tasks", List.of(look("tasks", t("{0} did not run", "nightly backup"),
                        t("{0} runs missing from the log", 2) + "  ·  " + t("last seen {0}", fr ? "dim. 15 nov." : "Sun 15 Nov"),
                        "cron:alex:1"), fine("tasks", t("{0} tasks ran on time", 8), "")));
                answers.put("users", List.of(
                        look("users", t("the ssh server accepts passwords"),
                                t("{0} signs in with a password only", "sam"), ""),
                        unseen("users", t("whether an account has an empty password"),
                                t("/etc/shadow needs root  ·  {0}", t("{0} accounts can sign in", 4)), "")));
                answers.put("network", List.of(fix("network", t("port {0} open to the internet", "6379"),
                        t("no firewall is in front of them"), "6379")));
                answers.put("packages", List.of(fix("packages", t("{0} security updates waiting", 3),
                        t("not installed yet"), ""), look("packages", t("a reboot is waiting"),
                        t("for the kernel or a core library"), "")));
                Map<String, Gauge> measured = new LinkedHashMap<>();
                measured.put("disk", Gauge.bars(List.of(new Gauge.Bar("/", 0.91, Gauge.Tone.WARN),
                        new Gauge.Bar("/boot/efi", 0.07, Gauge.Tone.GOOD))));
                measured.put("services", Gauge.dots(dots(2, Gauge.Tone.BAD, 1, Gauge.Tone.WARN, 22, Gauge.Tone.GOOD),
                        t("{0} running", 22)));
                measured.put("apps", Gauge.dots(dots(0, Gauge.Tone.BAD, 1, Gauge.Tone.WARN, 2, Gauge.Tone.GOOD),
                        t("{0} apps", 3)));
                measured.put("tasks", Gauge.dots(dots(0, Gauge.Tone.BAD, 1, Gauge.Tone.WARN, 8, Gauge.Tone.GOOD),
                        t("{0} tasks", 9)));
                measured.put("users", Gauge.named(List.of(new Gauge.Mark("root", Gauge.Tone.UNKNOWN),
                        new Gauge.Mark("alex", Gauge.Tone.GOOD), new Gauge.Mark("sam", Gauge.Tone.WARN),
                        new Gauge.Mark("deploy", Gauge.Tone.GOOD)), ""));
                measured.put("network", Gauge.named(List.of(new Gauge.Mark(":22", Gauge.Tone.GOOD),
                        new Gauge.Mark(":80", Gauge.Tone.GOOD), new Gauge.Mark(":443", Gauge.Tone.GOOD),
                        new Gauge.Mark(":6379", Gauge.Tone.BAD)), ""));
                measured.put("packages", Gauge.dots(dots(3, Gauge.Tone.BAD, 0, Gauge.Tone.WARN, 9, Gauge.Tone.GOOD),
                        t("{0} updates", 12) + "  ·  " + t("a reboot is waiting")));
                render(output, "health", answers, measured, 1365, 620);
                render(output, "health-small", answers, measured, 1100, 520);
                // The server of 2026-11-20: root off, ufw only root can read, ports shielded in truth.
                Map<String, List<Finding>> blind = new LinkedHashMap<>();
                blind.put("disk", List.of(fine("disk", t("the disks have room"), "/ 11%  ·  /boot/efi 7%")));
                blind.put("services", List.of(fine("services", t("every service as it should be"),
                        t("{0} running", 25))));
                blind.put("apps", List.of(fine("apps", t("1 app up and saved"), "")));
                blind.put("tasks", List.of(fine("tasks", t("{0} tasks ran on time", 9), "")));
                blind.put("users", List.of(
                        unseen("users", t("whether an account has an empty password"),
                                t("/etc/shadow needs root  ·  {0}", t("{0} accounts can sign in", 3)), ""),
                        unseen("users", t("whether ssh accepts passwords"), t("sshd settings need root"), "")));
                blind.put("network", List.of(unseen("network", t("ports {0} listen on every address", "3080, 5355"),
                        t("{0}: rules need root", "ufw"), "3080")));
                blind.put("packages", List.of(fine("packages", t("no security update waiting"),
                        t("{0} other updates when convenient", 4))));
                Map<String, Gauge> calm = new LinkedHashMap<>();
                calm.put("disk", Gauge.bars(List.of(new Gauge.Bar("/", 0.11, Gauge.Tone.GOOD),
                        new Gauge.Bar("/boot/efi", 0.07, Gauge.Tone.GOOD))));
                calm.put("services", Gauge.dots(dots(0, Gauge.Tone.BAD, 0, Gauge.Tone.WARN, 25, Gauge.Tone.GOOD),
                        t("{0} running", 25)));
                calm.put("apps", Gauge.dots(dots(0, Gauge.Tone.BAD, 0, Gauge.Tone.WARN, 1, Gauge.Tone.GOOD),
                        t("1 app")));
                calm.put("tasks", Gauge.dots(dots(0, Gauge.Tone.BAD, 0, Gauge.Tone.WARN, 9, Gauge.Tone.GOOD),
                        t("{0} tasks", 9)));
                calm.put("users", Gauge.named(List.of(new Gauge.Mark("root", Gauge.Tone.UNKNOWN),
                        new Gauge.Mark("alex", Gauge.Tone.UNKNOWN), new Gauge.Mark("none", Gauge.Tone.UNKNOWN)), ""));
                calm.put("network", Gauge.named(List.of(new Gauge.Mark(":22", Gauge.Tone.GOOD),
                        new Gauge.Mark(":3080", Gauge.Tone.UNKNOWN), new Gauge.Mark(":5355", Gauge.Tone.UNKNOWN)),
                        ""));
                calm.put("packages", Gauge.dots(dots(0, Gauge.Tone.BAD, 0, Gauge.Tone.WARN, 4, Gauge.Tone.GOOD),
                        t("{0} updates", 4)));
                render(output, "health-no-root", blind, calm, 1365, 620);
                Map<String, List<Finding>> reading = new LinkedHashMap<>(blind);
                reading.remove("network");
                reading.remove("packages");
                render(output, "health-reading", reading, calm, 1365, 620);
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static String t(String english, Object... values) {
        return com.kubo.i18n.Words.t(english, values);
    }

    private static Finding fix(String area, String title, String detail, String focus) {
        return new Finding(Finding.Severity.FIX, area, title, detail, focus, Finding.Fix.NONE);
    }

    private static Finding look(String area, String title, String detail, String focus) {
        return new Finding(Finding.Severity.LOOK, area, title, detail, focus, Finding.Fix.NONE);
    }

    private static Finding unseen(String area, String title, String detail, String focus) {
        return new Finding(Finding.Severity.UNSEEN, area, title, detail, focus, Finding.Fix.NONE);
    }

    private static Finding fine(String area, String title, String detail) {
        return new Finding(Finding.Severity.FINE, area, title, detail, "", Finding.Fix.NONE);
    }

    private static List<Gauge.Mark> dots(int bad, Gauge.Tone badTone, int warn, Gauge.Tone warnTone, int good,
                                         Gauge.Tone goodTone) {
        List<Gauge.Mark> marks = new java.util.ArrayList<>();
        for (int i = 0; i < bad; i++) {
            marks.add(new Gauge.Mark("failed-" + i, badTone));
        }
        for (int i = 0; i < warn; i++) {
            marks.add(new Gauge.Mark("lost-" + i, warnTone));
        }
        for (int i = 0; i < good; i++) {
            marks.add(new Gauge.Mark("unit-" + i, goodTone));
        }
        return marks;
    }

    private static void render(Path output, String name, Map<String, List<Finding>> answers,
                               Map<String, Gauge> measured, int width, int height) throws Exception {
        HealthView view = new HealthView(null, (area, focus) -> { });
        StackPane holder = new StackPane(view);
        holder.getStyleClass().add("scope-view");
        Scene scene = new Scene(holder, width, height, Color.web("#050508"));
        scene.getStylesheets().add(com.kubo.KuboApp.STYLESHEET);
        view.setRootOn(false, "alex");
        view.setRoot(() -> { });
        view.showForPreview(answers, measured);
        holder.applyCss();
        holder.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }
}
