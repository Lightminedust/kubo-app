package com.kubo.ui.connection;

import com.kubo.KuboApp;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshTarget;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;

/**
 * Renders the connection screen in each state to PNG files, without a server.
 * Run it with: gradlew previewConnection
 */
public final class ConnectionPreview {

    private ConnectionPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);

        CountDownLatch done = new CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Platform.startup(() -> {
            try {
                render(output, "connection-idle", ConnectionLink.Phase.IDLE, false);
                render(output, "connection-connecting", ConnectionLink.Phase.CONNECTING, false);
                render(output, "connection-host-key", ConnectionLink.Phase.HOST_KEY, true);
                render(output, "connection-connected", ConnectionLink.Phase.CONNECTED, true);
                render(output, "connection-failed", ConnectionLink.Phase.FAILED, false);
                render(output, "connection-small", ConnectionLink.Phase.IDLE, false, 1100, 640);
                render(output, "connection-small-key", ConnectionLink.Phase.IDLE, true, 1100, 640);
                SessionStore one = sampleStore();
                one.list().stream().skip(1).forEach(session -> {
                    try { one.delete(session.id()); } catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                });
                render(output, "connection-one-session", ConnectionLink.Phase.IDLE, false, 1280, 800, one, false);
                render(output, "connection-laptop", ConnectionLink.Phase.IDLE, false, 1366, 730, one, false);
                render(output, "connection-wide", ConnectionLink.Phase.IDLE, false, 1920, 1080, one, false);
                for (SavedSession session : one.list()) one.delete(session.id());
                render(output, "connection-empty", ConnectionLink.Phase.IDLE, false, 1100, 640, one, false);
                renderConfig(output);
                renderKeys(output, "connection-keys", false);
                renderKeys(output, "connection-keys-new", true);
                renderChangedKey(output);
                renderGemmie(output, "gemmie-thanks", 1365, 735, sheets -> sheets.thanksForPreview(2.2));
                renderGemmie(output, "gemmie-thanks-small", 1100, 640, sheets -> sheets.thanksForPreview(5));
                renderGemmie(output, "gemmie-support", 1365, 735, com.kubo.ui.gemmie.GemmieSheets::support);
                renderGemmie(output, "gemmie-support-small", 1100, 640, com.kubo.ui.gemmie.GemmieSheets::support);
                renderGemmie(output, "gemmie-studio", 1365, 735, com.kubo.ui.gemmie.GemmieSheets::studio);
                renderGemmie(output, "gemmie-studio-small", 1100, 640, com.kubo.ui.gemmie.GemmieSheets::studio);
                renderGemmie(output, "gemmie-library", 1365, 735, sheets -> sheets.bookForPreview(false, 0, 0));
                renderGemmie(output, "gemmie-library-data", 1365, 735, sheets -> sheets.bookForPreview(false, 2, 0));
                renderGemmie(output, "gemmie-library-servers", 1365, 735,
                        sheets -> sheets.bookForPreview(false, 8, 0.45));
                renderGemmie(output, "gemmie-library-small", 1100, 640, sheets -> sheets.bookForPreview(false, 1, 0));
                renderGemmie(output, "gemmie-news", 1365, 735, sheets -> sheets.bookForPreview(true, 0, 0));
                renderGemmie(output, "gemmie-news-small", 1100, 640, sheets -> sheets.bookForPreview(true, 1, 0));
            } catch (Throwable e) {
                failure.set(e);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) throw new IllegalStateException("Connection preview failed", failure.get());
    }

    /**
     * Sample saved sessions in a temporary file; secrets are only pretended to be protected.
     */
    public static SessionStore sampleStore() throws IOException {
        Path file = Files.createTempDirectory("kubo-preview").resolve("sessions.json");
        SessionStore.Protection pretend = new SessionStore.Protection() {
            @Override
            public boolean available() {
                return true;
            }

            @Override
            public String protect(char[] secret) {
                return "preview";
            }

            @Override
            public char[] unprotect(String protectedSecret) {
                return new char[0];
            }
        };
        long[] now = {Instant.parse("2026-09-13T08:00:00Z").toEpochMilli()};
        Clock clock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                now[0] += 7_200_000;
                return Instant.ofEpochMilli(now[0]);
            }
        };
        SessionStore store = new SessionStore(file, pretend, clock);
        store.remember(SshTarget.parse("deploy@203.0.113.10:2222"), SavedSession.Auth.PASSWORD, null, true,
                "sample".toCharArray());
        store.remember(SshTarget.parse("root@198.51.100.7"), SavedSession.Auth.KEY, "C:\\old\\missing.ppk", false, null);
        Path exampleKey = file.resolveSibling("sshKey.ppk");
        Files.writeString(exampleKey, "Preview placeholder, not an SSH key.");
        store.remember(SshTarget.parse("alex@203.0.113.42"), SavedSession.Auth.KEY,
                exampleKey.toString(), true, "sample".toCharArray());
        return store;
    }

    /** A first launch: nothing saved yet, the hosts of ~/.ssh/config waiting, one of them behind a jump. */
    private static void renderConfig(Path output) throws Exception {
        SessionStore store = sampleStore();
        for (SavedSession session : store.list()) {
            store.delete(session.id());
        }
        java.util.List<com.kubo.connection.SshConfig.Host> hosts = java.util.List.of(
                new com.kubo.connection.SshConfig.Host("shop", "203.0.113.10", "deploy", 2222, "", "", ""),
                new com.kubo.connection.SshConfig.Host("bastion", "bastion.example.com", "jump", 22, "", "", ""),
                new com.kubo.connection.SshConfig.Host("db", "10.0.0.12", "alex", 22, "", "jump@bastion.example.com",
                        ""),
                new com.kubo.connection.SshConfig.Host("old", "old.example.com", "alex", 22, "", "",
                        "it uses a ProxyCommand, which kubo does not run"));
        Path folder = Files.createTempDirectory("kubo-config-preview");
        ConnectionView view = new ConnectionView(store,
                new com.kubo.keys.KeyRing(folder.resolve("keys.json"), Clock.systemUTC()), () -> hosts);
        Scene scene = new Scene(view, KuboApp.WIDTH, KuboApp.HEIGHT, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        view.fillForPreview(hosts.get(2));
        view.applyCss();
        view.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve("connection-config.png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** The keys card over the screen: a ring in a temporary folder, with keys made for it. */
    private static void renderKeys(Path output, String name, boolean maker) throws Exception {
        Path folder = Files.createTempDirectory("kubo-keys-preview");
        com.kubo.keys.KeyRing ring = new com.kubo.keys.KeyRing(folder.resolve("keys.json"), Clock.systemUTC());
        com.kubo.keys.KeyMaker.Made laptop = com.kubo.keys.KeyMaker.generate(com.kubo.keys.KeyMaker.Type.ED25519,
                "alex@workstation", "preview".toCharArray(), folder.resolve("kubo_ed25519"));
        ring.add(laptop, "kubo_ed25519");
        ring.placed(laptop.fingerprint(), "deploy", "shop.example", 22);
        com.kubo.keys.KeyMaker.Made old = com.kubo.keys.KeyMaker.generate(com.kubo.keys.KeyMaker.Type.ED25519,
                "old laptop", new char[0], folder.resolve("id_backup"));
        ring.add(com.kubo.keys.KeyReader.read(old.privateFile()));
        // A colleague's key, known by its public half only.
        ring.add(com.kubo.keys.KeyReader.fromPublicLine(com.kubo.keys.KeyMaker.generate(
                com.kubo.keys.KeyMaker.Type.ED25519, "sam@desk", new char[0], folder.resolve("sam"))
                .publicLine(), "sam", ""));
        SessionStore store = sampleStore();
        SavedSession alex = store.list().stream().filter(session -> session.username().equals("alex")).findFirst()
                .orElseThrow();
        store.useKey(alex.id(), laptop.privateFile().toString());
        ConnectionView view = new ConnectionView(store, ring);
        Scene scene = new Scene(view, KuboApp.WIDTH, KuboApp.HEIGHT, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        view.showKeysForPreview(maker);
        view.applyCss();
        view.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** A card about Kubo or its studio over the screen, with sample sessions under it. */
    private static void renderGemmie(Path output, String name, int width, int height,
                                     java.util.function.Consumer<com.kubo.ui.gemmie.GemmieSheets> show)
            throws IOException {
        ConnectionView view = new ConnectionView(sampleStore(), new com.kubo.keys.KeyRing(
                Files.createTempDirectory("kubo-preview-ring").resolve("keys.json"), Clock.systemUTC()));
        Scene scene = new Scene(view, width, height, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        view.applyCss();
        view.layout();
        show.accept(view.gemmieForPreview());
        view.applyCss();
        view.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    /** A server whose key changed: refused, with the one way past it for a server reinstalled. */
    private static void renderChangedKey(Path output) throws IOException {
        ConnectionView view = new ConnectionView(sampleStore(), new com.kubo.keys.KeyRing(
                Files.createTempDirectory("kubo-preview-ring").resolve("keys.json"), Clock.systemUTC()));
        Scene scene = new Scene(view, KuboApp.WIDTH, KuboApp.HEIGHT, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        view.changedKeyForPreview("[203.0.113.42]:2222");
        view.applyCss();
        view.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve("connection-key-changed.png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static void render(Path output, String name, ConnectionLink.Phase state, boolean useKey) throws IOException {
        render(output, name, state, useKey, KuboApp.WIDTH, KuboApp.HEIGHT);
    }

    private static void render(Path output, String name, ConnectionLink.Phase state, boolean useKey,
                               int width, int height) throws IOException {
        render(output, name, state, useKey, width, height, sampleStore());
    }

    private static void render(Path output, String name, ConnectionLink.Phase state, boolean useKey,
                               int width, int height, SessionStore store) throws IOException {
        render(output, name, state, useKey, width, height, store, true);
    }

    private static void render(Path output, String name, ConnectionLink.Phase state, boolean useKey,
                               int width, int height, SessionStore store, boolean fillForm) throws IOException {
        // A key ring of its own, so a preview never opens the real one in the user's home folder.
        ConnectionView view = new ConnectionView(store, new com.kubo.keys.KeyRing(
                Files.createTempDirectory("kubo-preview-ring").resolve("keys.json"), Clock.systemUTC()));
        Scene scene = new Scene(view, width, height, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        if (fillForm) view.showPreview(state, useKey);

        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }
}
