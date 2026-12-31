package com.kubo.ui.scope;

import com.kubo.KuboApp;
import com.kubo.command.CommandEntry;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.model.server.Server;
import com.kubo.model.server.ServerIdentity;
import com.kubo.model.server.ServerMetrics;
import com.kubo.monitor.parse.DisksParser;
import com.kubo.monitor.parse.IdentityParser;
import com.kubo.monitor.parse.MetricsParser;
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
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

/**
 * Renders the server scope with sample data to PNG files, without a server.
 * Run it with: gradlew previewScope
 */
public final class ScopePreview {

    private static final Instant NOW = Instant.parse("2026-09-15T10:00:00Z");

    private ScopePreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);

        CountDownLatch done = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Platform.startup(() -> {
            try {
                if (System.getProperty("kubo.only", "").equals("line")) {
                    renderLine(output);
                    return;
                }
                render(output, "scope-calm", 9, 0.4, 38, 0.3, 40_000, 12_000, false);
                render(output, "scope-busy", 88, 7.5, 91, 3.6, 2_400_000, 900_000, false);
                render(output, "scope-lost", 30, 1, 55, 0.8, 200_000, 50_000, true);
                renderLost(output);
                renderLine(output);
                ServerView calm = sample(9, 0.4, 38, 0.3, 40_000, 12_000);
                render(output, "scope-terminal", calm, false, true, 1280, 800);
                render(output, "scope-small", calm, false, false, 1100, 640);
                render(output, "scope-small-terminal", calm, false, true, 1100, 640);
                render(output, "scope-console-logs", calm, false, true, 1280, 800, true, 0);
                render(output, "scope-small-expanded-logs", calm, false, true, 1100, 640, true, 600);
                renderFirstReading(output);
                render(output, "scope-waiting", new ServerView(
                        new Server(calm.server().identity(), null, List.of(), List.of()), List.of(), List.of()),
                        false, false, 1100, 640);
                render(output, "scope-full", sample(100, 0, 100, 4, 0, 0), false, false, 1280, 800);
                ServerView startup = sample(3, 0, 16, 0.1, 12_000, 2_000);
                render(output, "scope-startup", new ServerView(startup.server(),
                        startup.history().subList(startup.history().size() - 5, startup.history().size()), startup.log()),
                        false, false, 1280, 800);
            } catch (Throwable e) {
                failure.set(e);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) throw new IllegalStateException("Scope preview failed", failure.get());
    }

    /** The window just after connecting, before the first answer. */
    private static void renderFirstReading(Path output) throws IOException {
        ScopeView view = new ScopeView();
        Scene scene = new Scene(Scenery.behind(view), KuboApp.WIDTH, KuboApp.HEIGHT, Color.web("#050508"));
        view.firstReadingForPreview();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve("scope-first-reading.png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static void render(Path output, String name, double cpu, double steal, double memory, double load,
                               long download, long upload, boolean lost) throws IOException {
        render(output, name, sample(cpu, steal, memory, load, download, upload), lost, false,
                KuboApp.WIDTH, KuboApp.HEIGHT);
    }

    /** The lost screen for each way a session can end, one of them after this computer slept. */
    private static void renderLost(Path output) throws IOException {
        java.time.Instant seen = java.time.Instant.parse("2026-12-01T14:35:10Z");
        java.time.Instant last = seen.minusSeconds(32 * 60);
        com.kubo.connection.ssh.LinkLoss.Span sleep = new com.kubo.connection.ssh.LinkLoss.Span(
                last.plusSeconds(40), seen.minusSeconds(25));
        record Case(String name, com.kubo.connection.ssh.LinkLoss loss) {
        }
        List<Case> cases = List.of(
                new Case("scope-lost-closed", new com.kubo.connection.ssh.LinkLoss(
                        com.kubo.connection.ssh.LinkLoss.Cause.CLOSED, "Timeout, client not responding",
                        seen.minusSeconds(4), seen, java.util.Optional.empty())),
                new Case("scope-lost-silent", new com.kubo.connection.ssh.LinkLoss(
                        com.kubo.connection.ssh.LinkLoss.Cause.SILENT,
                        "Did not receive any keep-alive response for 75 seconds", seen.minusSeconds(78), seen,
                        java.util.Optional.empty())),
                new Case("scope-lost-asleep", new com.kubo.connection.ssh.LinkLoss(
                        com.kubo.connection.ssh.LinkLoss.Cause.CUT, "Connection reset", last, seen,
                        java.util.Optional.of(sleep))));
        ServerView calm = sample(9, 0.4, 38, 0.3, 40_000, 12_000);
        for (Case one : cases) {
            ScopeView view = new ScopeView();
            Scene scene = new Scene(Scenery.behind(view), 1280, 800, Color.web("#0a0a0f"));
            view.showPreview(calm.server(), calm.history(), calm.log(), "alex@203.0.113.10:22", true, false);
            view.lostForPreview("alex@203.0.113.10:22", one.loss());
            view.getScene().getRoot().applyCss();
            view.getScene().getRoot().layout();
            WritableImage image = scene.snapshot(null);
            Path file = output.resolve(one.name() + ".png");
            ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
            view.shutdown();
            System.out.println("Wrote " + file.toAbsolutePath());
        }
    }

    /** The line to the server when something is wrong with it: in the bar of a window, and over the main one. */
    private static void renderLine(Path output) throws IOException {
        java.time.Instant now = java.time.Instant.now();
        var up = com.kubo.connection.ssh.LineState.Stage.UP;
        var quiet = com.kubo.connection.ssh.LineState.Stage.QUIET;
        var cut = com.kubo.connection.ssh.LineState.Stage.CUT;
        var lost = com.kubo.connection.ssh.LineState.Stage.LOST;
        var reset = com.kubo.connection.ssh.LinkLoss.Cause.CUT;
        record Case(String name, com.kubo.connection.ssh.LineState line) {
        }
        List<Case> cases = new java.util.ArrayList<>(List.of(
                new Case("line-quiet", new com.kubo.connection.ssh.LineState(quiet, null, "", now.minusSeconds(12), 0, null, null)),
                new Case("line-trying", new com.kubo.connection.ssh.LineState(cut, reset, "Connection reset", now.minusSeconds(14), 3,
                        null, null)),
                new Case("line-waiting", new com.kubo.connection.ssh.LineState(cut, reset, com.kubo.i18n.Words.t("connection refused"),
                now.minusSeconds(96), 9,
                        now.plusSeconds(7), null)),
                new Case("line-lost", new com.kubo.connection.ssh.LineState(lost, reset, com.kubo.i18n.Words.t("sign-in refused"),
                        now.minusSeconds(950), 100, null, null)),
                new Case("nav", new com.kubo.connection.ssh.LineState(up, null, "", now, 0, null, null)),
                new Case("nav-home", new com.kubo.connection.ssh.LineState(up, null, "", now, 0, null, null)),
                new Case("line-back", new com.kubo.connection.ssh.LineState(up, null, "", now, 0, null, java.time.Duration.ofMillis(44)))));
        for (String look : List.of("night", "cat", "snow", "shell", "ascii", "fuji", "planet", "city")) {
            cases.add(new Case("nav-home-" + look, new com.kubo.connection.ssh.LineState(up, null, "", now, 0, null, null)));
        }
        ServerView calm = sample(9, 0.4, 38, 0.3, 40_000, 12_000);
        for (Case one : cases) {
            if (one.name().startsWith("nav-home-")) {
                com.kubo.ui.look.Looks.shared().show(new com.kubo.ui.look.Look(one.name().substring(9), "", "", true, false, "", 0, 0));
            }
            com.kubo.session.Server server = com.kubo.session.Servers.forPreview("shop-web-01");
            ScopeView view = new ScopeView();
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setTitle("Kubo — shop-web-01");
            com.kubo.session.Servers.markMain(stage);
            com.kubo.session.Servers.bind(stage, server, null);
            Scene scene = new Scene(com.kubo.ui.KuboWindow.install(stage, Scenery.behind(view)), 1365, 735, Color.web("#0a0a0f"));
            com.kubo.ui.look.Looks.shared().follow(scene);
            view.showPreview(calm.server(), calm.history(), calm.log(), "alex@203.0.113.10:22", false, false);
            if (one.name().equals("line-back")) {
                com.kubo.session.Servers.lineForPreview(server, cases.get(1).line());
            }
            com.kubo.session.Servers.lineForPreview(server, one.line());
            if (one.name().equals("line-trying") || one.name().equals("line-waiting") || one.name().equals("line-lost")) {
                view.lostForPreview("alex@203.0.113.10:22", new com.kubo.connection.ssh.LinkLoss(reset, one.line().said(),
                        one.line().since(), one.line().since().plusSeconds(2), java.util.Optional.empty()), one.line());
            }
            // Twice: the glass of the dock is cut once the dock has its place.
            for (int i = 0; i < 2; i++) {
                if (one.name().startsWith("nav-home")) {
                    view.homeForPreview(java.util.Map.of("nav-home", "calm", "nav-home-night", "", "nav-home-cat", "news", "nav-home-snow", "calm", "nav-home-shell", "look",
                            "nav-home-ascii", "news", "nav-home-fuji", "fix", "nav-home-planet", "look", "nav-home-city", "calm").get(one.name()));
                }
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }
            WritableImage image = scene.snapshot(null);
            Path file = output.resolve(one.name() + ".png");
            ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
            view.shutdown();
            System.out.println("Wrote " + file.toAbsolutePath());
        }
        com.kubo.session.Servers.clear();
    }

    private static void render(Path output, String name, ServerView sample, boolean lost, boolean terminal,
                               int width, int height) throws IOException {
        render(output, name, sample, lost, terminal, width, height, false, 0);
    }

    private static void render(Path output, String name, ServerView sample, boolean lost, boolean terminal,
                               int width, int height, boolean logs, double consoleHeight) throws IOException {
        ScopeView view = new ScopeView();
        Scene scene = new Scene(Scenery.behind(view), width, height, Color.web("#0a0a0f"));
        view.showPreview(sample.server(), sample.history(), sample.log(), "alex@203.0.113.10:22", lost, terminal);
        if (logs) {
            com.kubo.ui.ServerConsole console = (com.kubo.ui.ServerConsole) view.lookup(".redis-console");
            console.lookupAll(".mode-toggle").stream()
                    .filter(node -> node instanceof javafx.scene.control.Button button && button.getText().equalsIgnoreCase("logs"))
                    .map(javafx.scene.control.Button.class::cast).findFirst().orElseThrow().fire();
            if (consoleHeight > 0) console.setPrefHeight(consoleHeight);
        }

        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private record ServerView(Server server, List<ServerMetrics> history, List<CommandEntry> log) {
    }

    private static ServerView sample(double cpu, double steal, double memory, double load, long download, long upload) {
        long totalMemory = 8L * 1024 * 1024 * 1024;
        ServerIdentity identity = new ServerIdentity("web-01", "Debian GNU/Linux 13 (trixie)",
                "6.12.38+deb13-amd64", "AMD EPYC 7282 16-Core Processor", 4, totalMemory,
                new ServerIdentity.UserIdentity("alex", false, true, true));

        List<ServerMetrics> history = new ArrayList<>();
        for (int i = 0; i < 90; i++) {
            double wave = Math.sin(i / 6.0) * 0.5 + Math.sin(i / 2.3) * 0.25;
            double cpuAt = clamp(cpu + wave * Math.max(4, cpu * 0.25));
            double memoryAt = clamp(memory + Math.sin(i / 17.0) * 3);
            long rate = (long) Math.max(0, download * (1 + wave * 0.6));
            history.add(metrics(NOW.plusSeconds(2L * i), cpuAt, steal, memoryAt, load, rate, (long) (upload * (1 + wave * 0.4)),
                    totalMemory));
        }
        ServerMetrics latest = metrics(NOW.plusSeconds(180), cpu, steal, memory, load, download, upload, totalMemory);
        history.add(latest);

        List<ListeningPort> ports = List.of(
                new ListeningPort(Protocol.TCP, "0.0.0.0", 22, "sshd"),
                new ListeningPort(Protocol.TCP, "[::]", 22, "sshd"),
                new ListeningPort(Protocol.TCP, "*", 80, "docker-proxy"),
                new ListeningPort(Protocol.TCP, "*", 443, "docker-proxy"),
                new ListeningPort(Protocol.TCP, "203.0.113.10", 8080, ""),
                new ListeningPort(Protocol.TCP, "172.17.0.1", 9000, ""),
                new ListeningPort(Protocol.TCP, "10.0.0.4", 9100, ""),
                new ListeningPort(Protocol.TCP, "127.0.0.1", 5432, ""),
                new ListeningPort(Protocol.TCP, "127.0.0.1", 6379, ""),
                new ListeningPort(Protocol.UDP, "127.0.0.53%lo", 53, ""),
                new ListeningPort(Protocol.TCP, "127.0.0.1", 3000, "node"));
        List<DiskPartition> disks = List.of(
                new DiskPartition("/", 193_000_000_000L, (long) (193_000_000_000L * memory / 110),
                        (long) (193_000_000_000L * (1 - memory / 110) * 0.95)),
                new DiskPartition("/boot/efi", 124_000_000L, 6_000_000L, 118_000_000L));

        List<CommandEntry> log = new ArrayList<>();
        log.add(entry(NOW, IdentityParser.COMMAND, 0, 61, ""));
        log.add(entry(NOW.plusMillis(80), DisksParser.COMMAND, 0, 44, ""));
        log.add(entry(NOW.plusMillis(130), DisksParser.COMMAND, 0, 39, ""));
        for (int i = 0; i < 12; i++) {
            log.add(entry(NOW.plusSeconds(2L * i + 1), MetricsParser.COMMAND, 0, 36 + (i * 7) % 11, ""));
        }
        log.add(entry(NOW.plusSeconds(26), "docker ps --format '{{json .}}'", 1, 52,
                "permission denied while trying to connect to the Docker daemon socket"));
        log.add(entry(NOW.plusSeconds(28), "systemctl status nginx --no-pager", CommandEntry.NOT_RUN, 5_000,
                "SSH request timed out before the command completed"));

        return new ServerView(new Server(identity, latest, ports, disks), history, log);
    }

    private static ServerMetrics metrics(Instant at, double cpu, double steal, double memory, double load,
                                         long download, long upload, long totalMemory) {
        long available = (long) (totalMemory * (1 - memory / 100));
        long swapTotal = 2L * 1024 * 1024 * 1024;
        return new ServerMetrics(at, clamp(cpu), Math.min(steal, 100 - clamp(cpu)),
                new ServerMetrics.LoadAverage(load, load * 0.9, load * 0.8),
                new ServerMetrics.MemoryMetrics(totalMemory, available, swapTotal, (long) (swapTotal * (1 - memory / 400))),
                new ServerMetrics.NetworkMetrics(download, upload), 1_054_800, 287);
    }

    private static CommandEntry entry(Instant at, String command, int exitCode, long millis, String error) {
        return new CommandEntry(at, command, false, exitCode, "", error, Duration.ofMillis(millis));
    }

    private static double clamp(double percent) {
        return Math.max(0, Math.min(100, percent));
    }
}
