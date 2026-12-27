package com.kubo.ui.connection;

import com.kubo.KuboApp;
import com.kubo.connection.Around;
import com.kubo.connection.Knock;
import com.kubo.connection.Road;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SessionStore;
import com.kubo.connection.SshConfig;
import com.kubo.connection.Visits;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.keys.KeyMaker;
import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;
import com.kubo.ui.gemmie.GemmieSheets;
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
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Renders the connection screen in each state to PNG files, without a server.
 * Run it with: gradlew previewConnection
 */
public final class ConnectionPreview {

    private static final String ONLY = System.getProperty("kubo.only", ".*");
    private static final String OLD_PRINT = "SHA256:lmx5PkDfT4TYioKjuma+U/YAdjDFK+4sLgXoYsPw83A";
    private static final String NEW_PRINT = "SHA256:q3Xw1nK8v2Lr0Tz6yHc9PbE4mJ7sA5dFgU1iOoZlRkY";

    private ConnectionPreview() {
    }

    private interface Scenery {
        void on(ConnectionView view) throws Exception;
    }

    private record Computer(SessionStore store, KeyRing ring, List<SshConfig.Host> config) {
    }

    private interface Built {
        Computer get() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                all(output);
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

    private static void all(Path output) throws Exception {
        Scenery nothing = view -> { };
        shot(output, "way-none", 1365, 732, () -> computer(0, false), nothing);
        shot(output, "way-found", 1365, 732, () -> computer(0, false), ConnectionView::searchForPreview);
        shot(output, "way-found-few", 1365, 732, () -> computer(4, false), ConnectionView::searchForPreview);
        shot(output, "way-first", 1365, 732, () -> computer(0, true), view -> view.pickForPreview("db"));
        shot(output, "way-one", 1365, 732, () -> computer(1, false), nothing);
        shot(output, "way-few", 1365, 732, () -> computer(4, false), nothing);
        shot(output, "way-picked", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("shop-front");
            view.setOnCheckUpdates(() -> { });
            view.update("1.9.0");
        });
        shot(output, "way-few-small", 1100, 640, () -> computer(4, false), nothing);
        shot(output, "way-many", 1365, 732, () -> computer(16, true), nothing);
        shot(output, "way-most", 1365, 732, () -> computer(60, false), nothing);
        shot(output, "way-most-found", 1365, 732, () -> computer(60, false), view -> view.findForPreview("shop-1"));
        shot(output, "way-wide", 1920, 1080, () -> computer(4, true), nothing);
        shot(output, "way-typed", 1365, 732, () -> computer(4, false), view -> view.typeForPreview("alex@198.51.100.77:2222", "", ""));
        shot(output, "way-connecting", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("shop-front");
            Passage passage = view.beginForPreview();
            passage.reach(Passage.REACH);
            passage.reach(Passage.SIGN_IN);
            passage.timesForPreview(6, 212, -1);
        });
        shot(output, "way-connecting-many", 1365, 732, () -> computer(16, false), view -> {
            view.pickForPreview("shop-front");
            Passage passage = view.beginForPreview();
            passage.reach(Passage.REACH);
            passage.timesForPreview(6, -1, -1);
        });
        shot(output, "way-refused", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("shop-db");
            Passage passage = view.beginForPreview();
            passage.reach(Passage.SIGN_IN);
            view.failForPreview(new SshConnectionException(Reason.AUTH_FAILED, "Methods accepted by the server: publickey"));
            passage.timesForPreview(-1, 205, -1);
        });
        shot(output, "way-asleep", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("nas");
            view.beginForPreview().reach(Passage.REACH);
            view.failForPreview(new SshConnectionException(Reason.UNREACHABLE, "Connect timed out", null));
            view.asleepForPreview();
        });
        shot(output, "way-unknown-key", 1365, 732, () -> computer(4, false), view -> {
            view.typeForPreview("alex@198.51.100.77", "", "");
            view.beginForPreview().reach(Passage.REACH);
            view.askForPreview(new HostKey("198.51.100.77", "ssh-ed25519", NEW_PRINT));
        });
        shot(output, "way-changed-key", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("shop-front");
            view.beginForPreview().reach(Passage.REACH);
            view.failForPreview(new SshConnectionException(Reason.HOST_KEY_CHANGED, "The server's host key changed.", null, "203.0.113.10",
                    new HostKey("203.0.113.10", "ssh-ed25519", NEW_PRINT)));
        });
        shot(output, "keys", 1365, 732, () -> computer(4, false), ConnectionView::keysForPreview);
        shot(output, "keys-small", 1100, 640, () -> computer(16, false), ConnectionView::keysForPreview);
        shot(output, "keys-none", 1365, 732, () -> computer(0, false), ConnectionView::keysForPreview);
        shot(output, "keys-new", 1365, 732, () -> computer(4, false), view -> view.keysForPreview().makerForPreview());
        gemmie(output, "gemmie-thanks", 1365, 735, sheets -> sheets.thanksForPreview(2.2));
        gemmie(output, "gemmie-thanks-small", 1100, 640, sheets -> sheets.thanksForPreview(5));
        gemmie(output, "gemmie-support", 1365, 735, GemmieSheets::support);
        gemmie(output, "gemmie-support-small", 1100, 640, GemmieSheets::support);
        gemmie(output, "gemmie-library", 1365, 735, sheets -> sheets.bookForPreview(false, 0, 0));
        gemmie(output, "gemmie-library-data", 1365, 735, sheets -> sheets.bookForPreview(false, 2, 0));
        gemmie(output, "gemmie-library-servers", 1365, 735, sheets -> sheets.bookForPreview(false, 8, 0.45));
        gemmie(output, "gemmie-library-small", 1100, 640, sheets -> sheets.bookForPreview(false, 1, 0));
        gemmie(output, "gemmie-find", 1365, 735, sheets -> sheets.findForPreview("root"));
        gemmie(output, "gemmie-news", 1365, 735, sheets -> sheets.bookForPreview(true, 0, 0));
        gemmie(output, "gemmie-news-small", 1100, 640, sheets -> sheets.bookForPreview(true, 1, 0));
    }

    private static void gemmie(Path output, String name, int width, int height, Consumer<GemmieSheets> show) throws Exception {
        shot(output, name, width, height, () -> computer(4, false), view -> show.accept(view.gemmieForPreview()));
    }

    private static void shot(Path output, String name, int width, int height, Built computer, Scenery scenery) throws Exception {
        if (!name.matches(ONLY)) {
            return;
        }
        Computer its = computer.get();
        ConnectionView view = new ConnectionView(its.store(), its.ring(), its::config, new Pretended());
        view.computerForPreview("workstation");
        Scene scene = new Scene(view, width, height, Color.web("#0a0a0f"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        view.applyCss();
        view.layout();
        scenery.on(view);
        view.applyCss();
        view.layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        view.shutdown();
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    // What there would be outside

    /** Answers at once, for the addresses kept for examples; nothing is asked of any network. */
    private static final class Pretended extends Outside {

        @Override
        protected void away(Runnable work) {
            work.run();
        }

        @Override
        protected void back(Runnable said) {
            said.run();
        }

        @Override
        protected Road house() {
            return new Road(Road.Kind.HOUSE, "192.168.1.0/24", "", "192.168.1.23", "");
        }

        @Override
        protected void round(Road house, IntConsumer tried, Consumer<Around.Seen> seen) {
            seen.accept(new Around.Seen("192.168.1.42", "raspberrypi", knock("192.168.1.42", 22)));
            seen.accept(new Around.Seen("192.168.1.61", "", knock("192.168.1.61", 22)));
        }

        @Override
        protected Road road(String host) {
            if (host.startsWith("192.168.1.")) {
                return new Road(Road.Kind.HOUSE, "192.168.1.0/24", "", "192.168.1.23", host);
            }
            if (host.startsWith("100.")) {
                return new Road(Road.Kind.MEMBERS, "100.64.0.0/10", "tailscale", "100.64.0.3", host);
            }
            if (host.startsWith("10.")) {
                return new Road(Road.Kind.ELSEWHERE, "", "", "", host);
            }
            return host.startsWith("old.") ? Road.UNKNOWN : new Road(Road.Kind.INTERNET, "", "", "192.168.1.23", host);
        }

        @Override
        protected Knock knock(String host, int port) {
            if (host.endsWith(".20") || host.endsWith(".31")) {
                return new Knock(Knock.Found.SILENT, -1, "");
            }
            if (host.endsWith(".26")) {
                return new Knock(Knock.Found.REFUSED, -1, "");
            }
            boolean near = host.startsWith("192.168.");
            int far = Math.floorMod(host.hashCode(), 90) + 14;
            return new Knock(Knock.Found.SSH, near ? 1 + far / 40 : far, host.endsWith(".10") ? "SSH-2.0-OpenSSH_9.6p1 Ubuntu-3ubuntu13"
                    : "SSH-2.0-OpenSSH_9.2p1 Debian-2+deb12u3");
        }

        @Override
        protected Visits.Visit visit(String place) {
            long gb = 1L << 30;
            long now = System.currentTimeMillis();
            if (place.startsWith("203.0.113.10:")) {
                return new Visits.Visit(now - 5_400_000, Map.of("/", 31 * gb, "/srv/data", 172 * gb), Map.of("/", 80 * gb, "/srv/data", 200 * gb),
                        2, "Ubuntu 24.04.1 LTS");
            }
            if (place.startsWith("192.168.1.20:")) {
                return new Visits.Visit(now - 3 * 86_400_000L, Map.of("/", 9 * gb, "/mnt/pool", 7400 * gb), Map.of("/", 28 * gb, "/mnt/pool",
                        8000 * gb), 0, "Debian GNU/Linux 12 (bookworm)");
            }
            return Math.floorMod(place.hashCode(), 3) == 0 ? new Visits.Visit(now - 9 * 86_400_000L, Map.of("/", 22 * gb), Map.of("/", 40 * gb),
                    Math.floorMod(place.hashCode(), 2), "Debian GNU/Linux 12 (bookworm)") : null;
        }

        @Override
        protected List<HostKey> keys(String host, int port) {
            return host.equals("198.51.100.77") ? List.of() : List.of(new HostKey(host, "ssh-ed25519", OLD_PRINT));
        }
    }

    // A computer to look from

    private static Computer computer(int servers, boolean config) throws Exception {
        Path folder = Files.createTempDirectory("kubo-preview");
        KeyRing ring = new KeyRing(folder.resolve("keys.json"), Clock.systemUTC());
        SessionStore store = store(folder.resolve("sessions.json"));
        KeyMaker.Made laptop = KeyMaker.generate(KeyMaker.Type.ED25519, "alex@workstation", new char[0], folder.resolve("kubo_ed25519"));
        KeyMaker.Made work = KeyMaker.generate(KeyMaker.Type.ED25519, "work", "preview".toCharArray(), folder.resolve("id_work"));
        if (servers > 0) {
            ring.add(laptop, "kubo_ed25519");
            ring.add(work, "id_work");
            ring.add(KeyReader.fromPublicLine(KeyMaker.generate(KeyMaker.Type.ED25519, "sam@desk", new char[0], folder.resolve("sam")).publicLine(),
                    "sam", ""));
            ring.placed(laptop.fingerprint(), "deploy", "ci.example.com", 22);
        }
        String key = laptop.privateFile().toString();
        for (int i = servers - 1; i >= 4; i--) {
            String net = switch (i % 5) {
                case 0 -> "192.168.1.";
                case 1 -> "100.64.0.";
                default -> "203.0.113.";
            };
            String host = net + (20 + i);
            boolean password = i % 3 == 0;
            store.remember(SshTarget.parse("deploy@" + host), password ? Auth.PASSWORD : Auth.KEY, password ? null : key, i % 2 == 0 && password,
                    password ? "sample".toCharArray() : null);
            store.called(host, 22, i % 4 == 3 ? "" : (i % 2 == 0 ? "shop-" : "acme-worker-") + i);
        }
        if (servers >= 4) {
            store.remember(SshTarget.parse("root@198.51.100.7"), Auth.KEY, folder.resolve("missing.ppk").toString(), false, null);
            store.called("198.51.100.7", 22, "old-blog");
            store.remember(SshTarget.parse("alex@192.168.1.20"), Auth.KEY, work.privateFile().toString(), false, null);
            store.called("192.168.1.20", 22, "nas");
            store.remember(SshTarget.parse("admin@10.0.0.12"), Auth.PASSWORD, null, false, null, "deploy@203.0.113.10:2222");
            store.called("10.0.0.12", 22, "shop-db");
        }
        if (servers >= 1) {
            store.remember(SshTarget.parse("deploy@203.0.113.10:2222"), Auth.KEY, key, false, null);
            store.called("203.0.113.10", 2222, "shop-front");
        }
        return new Computer(store, ring, config ? List.of(new SshConfig.Host("shop", "203.0.113.15", "deploy", 2222, "", "", ""),
                new SshConfig.Host("bastion", "bastion.example.com", "jump", 22, "", "", ""),
                new SshConfig.Host("db", "10.0.0.14", "alex", 22, "", "jump@bastion.example.com", ""),
                new SshConfig.Host("old", "old.example.com", "alex", 22, "", "", "it uses a ProxyCommand, which kubo does not run")) : List.of());
    }

    /** Sample saved sessions in a temporary file. */
    public static SessionStore sampleStore() throws IOException {
        Path file = Files.createTempDirectory("kubo-preview").resolve("sessions.json");
        SessionStore store = store(file);
        store.remember(SshTarget.parse("deploy@203.0.113.10:2222"), SavedSession.Auth.PASSWORD, null, true, "sample".toCharArray());
        store.remember(SshTarget.parse("root@198.51.100.7"), SavedSession.Auth.KEY, "C:\\old\\missing.ppk", false, null);
        Path exampleKey = file.resolveSibling("sshKey.ppk");
        Files.writeString(exampleKey, "Preview placeholder, not an SSH key.");
        store.remember(SshTarget.parse("alex@203.0.113.42"), SavedSession.Auth.KEY, exampleKey.toString(), true, "sample".toCharArray());
        return store;
    }

    /** Secrets are only pretended to be protected; each server was opened a while after the one before. */
    private static SessionStore store(Path file) {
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
        long[] now = {System.currentTimeMillis() - 5 * 7_200_000L};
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
        return new SessionStore(file, pretend, clock);
    }
}
