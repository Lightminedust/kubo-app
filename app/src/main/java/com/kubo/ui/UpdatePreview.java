package com.kubo.ui;

import com.kubo.KuboApp;
import com.kubo.update.BuildInfo;
import com.kubo.update.PackageKind;
import com.kubo.update.Release;
import com.kubo.update.ReleaseClient;
import com.kubo.update.Version;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import javax.imageio.ImageIO;

/** The window of the updates at each of its steps, without anything being asked of GitHub. */
public final class UpdatePreview {

    private UpdatePreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Throwable[] failure = new Throwable[1];
        Platform.startup(() -> {
            try {
                Version next = Version.parse("1.9.0").orElseThrow();
                Release release = new Release(next, "v1.9.0", List.of(new Release.Asset("Kubo-Setup.exe",
                        URI.create(Release.REPOSITORY + "/releases/download/v1.9.0/Kubo-Setup.exe"), 88_400_000, "ab".repeat(32))));
                for (UpdateWay.Step step : UpdateWay.Step.values()) {
                    shot(output, "update-" + step.name().toLowerCase(java.util.Locale.ROOT), PackageKind.EXE, step, release);
                }
                shot(output, "update-by-hand", PackageKind.UNKNOWN, UpdateWay.Step.FOUND, release);
            } catch (Throwable e) {
                failure[0] = e;
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure[0] != null) {
            throw new IllegalStateException(failure[0]);
        }
    }

    private static void shot(Path output, String name, PackageKind kind, UpdateWay.Step step, Release release) throws IOException {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        Stage stage = new Stage();
        Scene scene = new Scene(KuboWindow.install(stage, new StackPane()), 1000, 520, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        stage.setScene(scene);
        BuildInfo build = new BuildInfo(Version.parse("1.8.0").orElseThrow(), kind, "x86_64",
                kind == PackageKind.UNKNOWN ? null : Path.of("Kubo.exe"));
        try (UpdateController updates = new UpdateController(stage, build, new ReleaseClient(address -> {
            throw new IOException("preview");
        }), Files.createTempDirectory("kubo-updates"))) {
            updates.stepForPreview(step, step.ordinal() < UpdateWay.Step.FOUND.ordinal() ? null : release, 0.62);
            scene.getRoot().applyCss();
            scene.getRoot().layout();
            scene.getRoot().layout();
            ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", output.resolve(name + ".png").toFile());
        }
    }
}
