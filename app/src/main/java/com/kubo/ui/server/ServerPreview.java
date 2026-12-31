package com.kubo.ui.server;

import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/** Renders the page of a server to PNG files, on servers nobody has. */
public final class ServerPreview {

    private ServerPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                render(output, "server", ServerSample.shop(), 1365, 662, page -> { });
                render(output, "server-company", ServerSample.company(), 1365, 662, page -> { });
                render(output, "server-services", ServerSample.shop(), 1365, 662, page -> page.pickForPreview("services", 1));
                render(output, "server-disk", ServerSample.shop(), 1365, 662, page -> page.pickForPreview("disk", 0));
                render(output, "server-packages", ServerSample.shop(), 1365, 662, page -> page.pickForPreview("packages", 0));
                render(output, "server-small", ServerSample.small(), 1365, 662, page -> { });
                render(output, "server-small-services", ServerSample.small(), 1100, 520, page -> page.pickForPreview("services", 0));
                render(output, "server-well", ServerSample.well(), 1365, 662, page -> { });
                render(output, "server-reading", ServerSample.reading(), 1365, 662, page -> { });
            } catch (Throwable e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void render(Path output, String name, ServerSample sample, int width, int height, Consumer<ServerPage> then)
            throws Exception {
        if (!name.matches(System.getProperty("kubo.only", ".*"))) {
            return;
        }
        ServerPage page = sample.page();
        then.accept(page);
        StackPane holder = new StackPane(page);
        holder.getStyleClass().add("scope-view");
        Scene scene = new Scene(Scenery.behind(holder), width, height, Color.web("#050508"));
        holder.getScene().getRoot().applyCss();
        holder.getScene().getRoot().layout();
        holder.getScene().getRoot().layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        page.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }
}
