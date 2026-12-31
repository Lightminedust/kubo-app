package com.kubo.ui.connection;

import com.kubo.connection.Around;
import com.kubo.connection.Knock;
import com.kubo.connection.Road;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SessionStore;
import com.kubo.connection.SshConfig;
import com.kubo.connection.Visits;
import com.kubo.connection.ssh.KnownHosts;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnection.HostKey;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshConnectionException.Reason;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.keys.KeyAgent;
import com.kubo.keys.KeyAgents;
import com.kubo.keys.KeyMaker;
import com.kubo.keys.KeyReader;
import com.kubo.keys.KeyRing;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.gemmie.GemmieSheets;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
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
import java.util.ArrayList;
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

    private static final KeyAgents.Look NO_AGENT = new KeyAgents.Look(List.of(), List.of(), List.of(), null);
    private static KeyAgents.Look agents = NO_AGENT;

    /** Whether the page is drawn as one of a session. */
    private static boolean beside;

    private ConnectionPreview() {
    }

    private interface Setting {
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
        Setting nothing = view -> { };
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
        shot(output, "way-hints", 1365, 732, () -> computer(4, true), view -> view.hintsForPreview("deploy@20", false));
        shot(output, "way-hints-user", 1365, 732, () -> computer(16, true), view -> view.hintsForPreview("de", false));
        shot(output, "way-hints-other", 1365, 732, () -> computer(4, true), view -> view.hintsForPreview("lea@", false));
        shot(output, "way-hints-name", 1365, 732, () -> computer(4, true), view -> view.hintsForPreview("shop", false));
        shot(output, "way-hints-account", 1100, 640, () -> computer(4, true), view -> view.hintsForPreview("@192.168.1.42", true));
        shot(output, "way-hints-ended", 1365, 732, () -> computer(16, false), view -> view.hintsForPreview("deploy@203.0.113.2", false));
        session(output, "beside-few", 1365, 732, () -> computer(4, false), nothing);
        session(output, "beside-small", 1100, 640, () -> computer(4, false), nothing);
        session(output, "beside-many", 1365, 732, () -> computer(16, true), nothing);
        session(output, "beside-most", 1365, 732, () -> computer(60, false), nothing);
        session(output, "beside-none", 1365, 732, () -> computer(0, false), nothing);
        session(output, "beside-typed", 1365, 732, () -> computer(4, false), view -> view.typeForPreview("root@198.51.100.77", "", ""));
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
        shot(output, "way-through", 1365, 732, ConnectionPreview::behind, nothing);
        shot(output, "way-through-picked", 1365, 732, ConnectionPreview::behind, view -> view.pickForPreview("db-01"));
        shot(output, "way-through-small", 1100, 640, ConnectionPreview::behind, view -> view.pickForPreview("db-01"));
        shot(output, "way-through-same", 1365, 732, ConnectionPreview::behind, view -> view.pickForPreview("web-02"));
        shot(output, "way-through-typed", 1365, 732, () -> computer(16, false), view ->
                view.typeForPreview("alex@10.0.0.30", "ops@198.51.100.9,shop-front", ""));
        shot(output, "way-through-connecting", 1365, 732, ConnectionPreview::behind, view -> {
            view.pickForPreview("db-01");
            Passage passage = view.beginForPreview();
            passage.reach(Passage.REACH);
            view.crossedForPreview(1);
            passage.timesForPreview(6, 48, -1);
        });
        shot(output, "way-through-refused", 1365, 732, ConnectionPreview::behind, view -> {
            view.pickForPreview("db-01");
            view.beginForPreview().reach(Passage.REACH);
            view.failForPreview(new SshConnectionException(Reason.AUTH_FAILED, "Methods accepted by the server: publickey")
                    .at(SshTarget.parse("deploy@10.0.0.2")));
        });
        shot(output, "way-through-far", 1100, 640, ConnectionPreview::behind, view -> {
            view.pickForPreview("web-02");
            view.beginForPreview().reach(Passage.REACH);
            view.failForPreview(new SshConnectionException(Reason.UNREACHABLE, com.kubo.i18n.Words.t("{0} does not reach {1}", "203.0.113.5",
                    "10.0.0.21:22"), null));
        });
        shot(output, "way-through-asked", 1365, 732, ConnectionPreview::behind, view -> {
            view.pickForPreview("db-01");
            view.beginForPreview().reach(Passage.REACH);
            view.askForPreview(new HostKey("203.0.113.5", "ssh-ed25519", NEW_PRINT), List.of());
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
            view.askForPreview(new HostKey("198.51.100.77", "ssh-ed25519", NEW_PRINT), List.of());
        });
        shot(output, "way-unknown-key-named", 1365, 732, () -> computer(4, false), view -> {
            view.typeForPreview("alex@198.51.100.77", "", "");
            view.beginForPreview().reach(Passage.REACH);
            view.askForPreview(new HostKey("198.51.100.77", "ssh-ed25519", NEW_PRINT), List.of(ssh("web-1.example.com", 12, NEW_PRINT)))
                    .typeForPreview("256 " + NEW_PRINT + " root@web-1 (ED25519)");
        });
        shot(output, "way-changed-key", 1365, 732, () -> computer(4, false), view -> changed(view, List.of(ssh("203.0.113.10", 7, OLD_PRINT)),
                List.of(), true));
        shot(output, "way-changed-key-same", 1365, 732, () -> computer(4, false), view -> changed(view, List.of(own(OLD_PRINT)), List.of(), false)
                .talkForPreview().typeForPreview(NEW_PRINT));
        shot(output, "way-changed-key-other", 1365, 732, () -> computer(4, false), view -> {
            HostKeyPane pane = changed(view, List.of(own(OLD_PRINT)), List.of(ssh("shop-db.example.com", 31, NEW_PRINT)), true);
            pane.talkForPreview().typeForPreview(OLD_PRINT);
            pane.downForPreview();
        });
        shot(output, "way-changed-key-small", 1100, 640, () -> computer(4, false), view -> changed(view, List.of(own(OLD_PRINT)), List.of(), true));
        shot(output, "way-changed-key-refused", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("shop-front");
            view.beginForPreview().reach(Passage.REACH);
            view.failForPreview(new SshConnectionException(Reason.HOST_KEY_CHANGED, "", null, "203.0.113.10",
                    new HostKey("203.0.113.10", "ssh-ed25519", NEW_PRINT)));
        });
        shot(output, "way-revoked-key", 1365, 732, () -> computer(4, false), view -> {
            view.pickForPreview("shop-front");
            view.beginForPreview().reach(Passage.REACH);
            view.failForPreview(new SshConnectionException(Reason.HOST_KEY_REVOKED,
                    com.kubo.i18n.Words.t("host key revoked in {0}", "~/.ssh/known_hosts:9"), null,
                    "203.0.113.10", new HostKey("203.0.113.10", "ssh-ed25519", NEW_PRINT)));
        });
        shot(output, "way-import-few", 1365, 732, () -> computer(0, true), view -> view.importForPreview(written(FEW)));
        shot(output, "way-import", 1365, 732, () -> computer(0, false), view ->
                hover(view.importForPreview(written(COMPANY)).mapForPreview(), 420, 145));
        shot(output, "way-import-small", 1100, 640, () -> computer(4, false), view -> view.importForPreview(written(COMPANY)));
        shot(output, "way-import-again", 1365, 732, ConnectionPreview::imported, view ->
                view.importForPreview(written(COMPANY)).mapForPreview().flipForPreview("bastion"));
        shot(output, "way-import-most", 1365, 732, () -> computer(0, false), view -> view.importForPreview(written(most())));
        shot(output, "way-import-most-end", 1100, 640, () -> computer(0, false), view ->
                view.importForPreview(written(most())).mapForPreview().scrollForPreview(9000));
        shot(output, "way-import-none", 1365, 732, () -> computer(0, false), view -> view.importForPreview(
                new SshConfig.Reading(SshConfig.FILE, List.of(), List.of(), List.of(), SshConfig.Problem.ABSENT)));
        shot(output, "way-import-done", 1365, 732, () -> computer(0, false), view -> {
            view.importForPreview(written(COMPANY)).primaryButton().fire();
        });
        KeyAgent pageant = new KeyAgent("Pageant", "");
        List<KeyAgent.Held> some = List.of(held(pageant, KeyMaker.Type.ED25519, "alex@workstation"), held(pageant, KeyMaker.Type.RSA, "work 2024"),
                held(pageant, KeyMaker.Type.ED25519, "backup"));
        KeyAgents.Look three = new KeyAgents.Look(List.of(pageant), some, List.of(), null);
        agent(output, "way-agent", 1365, 732, three, view -> view.agentForPreview("alex@198.51.100.77", ""));
        agent(output, "way-agent-one", 1365, 732, three, view -> view.agentForPreview("alex@198.51.100.77", SavedSession.agentKey(some.get(1))));
        agent(output, "way-agent-small", 1100, 640, three, view -> view.agentForPreview("alex@198.51.100.77", SavedSession.agentKey(some.get(0))));
        agent(output, "way-agent-gone", 1365, 732, three, view -> view.agentForPreview("alex@198.51.100.77", OLD_PRINT + " old laptop"));
        agent(output, "way-agent-empty", 1365, 732, new KeyAgents.Look(List.of(pageant), List.of(), List.of(), null),
                view -> view.agentForPreview("alex@198.51.100.77", ""));
        agent(output, "way-agent-none", 1365, 732, new KeyAgents.Look(List.of(), List.of(), List.of(),
                new KeyAgents.Pageant(Path.of("pageant.exe"), false)),
                view -> view.agentForPreview("alex@198.51.100.77", ""));
        KeyAgent own = new KeyAgent("ssh-agent", "");
        agent(output, "way-agent-off", 1365, 732, new KeyAgents.Look(List.of(), List.of(), List.of(), null, true),
                view -> view.agentForPreview("alex@198.51.100.77", ""));
        agent(output, "way-agent-both", 1100, 640, new KeyAgents.Look(List.of(), List.of(), List.of(),
                new KeyAgents.Pageant(Path.of("pageant.exe"), false), true), view -> view.agentForPreview("alex@198.51.100.77", ""));
        Path sealed = Files.createTempDirectory("kubo-preview").resolve("id_work");
        KeyMaker.generate(KeyMaker.Type.ED25519, "work", "preview".toCharArray(), sealed);
        agent(output, "way-agent-hand", 1365, 732, new KeyAgents.Look(List.of(own), List.of(), List.of(), null), view -> {
            view.agentForPreview("alex@198.51.100.77", "");
            view.handForPreview(own, sealed);
        });
        agent(output, "way-agent-old", 1365, 732, new KeyAgents.Look(List.of(), List.of(), List.of(),
                new KeyAgents.Pageant(Path.of("pageant.exe"), true)),
                view -> view.agentForPreview("alex@198.51.100.77", ""));
        List<KeyAgent.Held> plenty = new ArrayList<>(some);
        for (int i = 1; i <= 14; i++) {
            plenty.add(held(pageant, KeyMaker.Type.ED25519, i == 5 ? "alexandra.longname@engineering-workstation-12.example.com" : "customer-" + i));
        }
        KeyAgents.Look many = new KeyAgents.Look(List.of(pageant, new KeyAgent("OpenSSH", "")), plenty, List.of(), null);
        agent(output, "way-agent-many", 1365, 732, many, view -> view.agentForPreview("alex@198.51.100.77", ""));
        agent(output, "way-agent-signing", 1365, 732, three, view -> {
            view.agentForPreview("alex@198.51.100.77", SavedSession.agentKey(some.get(1)));
            Passage passage = view.beginForPreview();
            passage.reach(Passage.SIGN_IN);
            passage.timesForPreview(12, 48, -1);
        });
        agent(output, "way-agent-refused", 1365, 732, three, view -> {
            view.agentForPreview("alex@198.51.100.77", SavedSession.agentKey(some.get(1)));
            Passage passage = view.beginForPreview();
            passage.reach(Passage.SIGN_IN);
            view.failForPreview(new SshConnectionException(Reason.AGENT_REFUSED,
                    com.kubo.i18n.Words.t("{0} did not sign with {1}", "Pageant", "work 2024")));
        });
        agent(output, "way-agent-stopped", 1365, 732, many, view -> {
            view.agentForPreview("alex@198.51.100.77", "");
            Passage passage = view.beginForPreview();
            passage.reach(Passage.SIGN_IN);
            view.failForPreview(new SshConnectionException(Reason.AUTH_FAILED, com.kubo.i18n.Words.t("it hung up after {0} keys", 6)));
            view.agentsForPreview();
        });
        agent(output, "way-agent-saved", 1365, 732, three, view -> view.pickForPreview("shop-ci"));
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

    private static KnownHosts.Kept own(String print) {
        return new KnownHosts.Kept(new HostKey("203.0.113.10", "ssh-ed25519", print), Path.of("known_hosts"), 3, true,
                java.time.LocalDate.of(2026, 9, 14));
    }

    private static KnownHosts.Kept ssh(String name, int line, String print) {
        return new KnownHosts.Kept(new HostKey(name, "ssh-ed25519", print), Path.of(System.getProperty("user.home"), ".ssh", "known_hosts"), line,
                false, null);
    }

    private static HostKeyPane changed(ConnectionView view, List<KnownHosts.Kept> known, List<KnownHosts.Kept> others, boolean inSsh) {
        view.pickForPreview("shop-front");
        view.beginForPreview().reach(Passage.REACH);
        return view.changedForPreview(new SshConnection.Change(new HostKey("203.0.113.10", "ssh-ed25519", NEW_PRINT), known, others, inSsh));
    }

    private static void gemmie(Path output, String name, int width, int height, Consumer<GemmieSheets> show) throws Exception {
        shot(output, name, width, height, () -> computer(4, false), view -> show.accept(view.gemmieForPreview()));
    }

    /** With these keys in the agents of the computer. */
    private static void agent(Path output, String name, int width, int height, KeyAgents.Look look, Setting setting) throws Exception {
        agents = look;
        shot(output, name, width, height, () -> {
            Computer its = computer(4, false);
            its.store().remember(SshTarget.parse("deploy@203.0.113.40"), Auth.AGENT,
                    look.keys().isEmpty() ? "" : SavedSession.agentKey(look.keys().get(0)),
                    false, null);
            its.store().called("203.0.113.40", 22, "shop-ci");
            return its;
        }, setting);
        agents = NO_AGENT;
    }

    private static KeyAgent.Held held(KeyAgent agent, KeyMaker.Type type, String comment) throws Exception {
        return new KeyAgent.Held(agent, KeyMaker.make(type, "preview").publicBlob(), comment);
    }

    /** The page opened from a session: one server that is saved, one that is not, what their links and bridges lead to. */
    private static void session(Path output, String name, int width, int height, Built computer, Setting setting) throws Exception {
        beside = true;
        shot(output, name, width, height, () -> {
            Computer its = computer.get();
            SavedSession saved = its.store().list().stream().filter(one -> one.title().equals("shop-front")).findFirst()
                    .orElse(new SavedSession("1", "deploy", "203.0.113.10", 2222, Auth.PASSWORD, "", "", 0, "", "shop-front", "", ""));
            Server front = Servers.forPreview(saved);
            com.kubo.links.Link media = link("shop-media", "10.0.0.31", com.kubo.links.Access.READ);
            com.kubo.links.Link backup = link("shop-backup", "10.0.0.40", com.kubo.links.Access.WRITE);
            Servers.known(front, media);
            Servers.known(front, backup);
            front.setLinks(new com.kubo.links.Links("deploy", "shop-front", true, List.of(media, backup), List.of(), List.of()));
            return its;
        }, view -> {
            Server front = Servers.shown();
            String now = "NOW\t1765190000\nME\tshop-front\nROOT\tyes\n";
            view.besideForPreview().bridgesForPreview(java.util.Map.of(front, com.kubo.bridge.BridgeRead.parse(now
                    + bridge("wg-kubo0", "shop-backup", "10.0.0.40", 1765189962) + bridge("wg-kubo1", "acme-mail", "198.51.100.90", 1765100000)
                    + "END")));
            setting.on(view);
        });
        beside = false;
        Servers.clear();
    }

    private static com.kubo.links.Link link(String name, String host, com.kubo.links.Access access) {
        return new com.kubo.links.Link(name, "/home/deploy/.kubo/links/" + name, "deploy", host, 22, "kubo-shop-front", access, List.of(),
                Instant.now(), "10.0.0.1", "600", "SHA256:preview", List.of(), true);
    }

    private static String bridge(String iface, String peer, String host, long handshake) {
        return String.join("\n", "BRIDGE\t" + iface, "META\t" + iface + "\tpeer\t" + peer, "ENDPOINT\t" + iface + "\t" + host + ":51820",
                "UP\t" + iface, "HANDSHAKE\t" + iface + "\tkey\t" + handshake, "");
    }

    private static void shot(Path output, String name, int width, int height, Built computer, Setting setting) throws Exception {
        if (!name.matches(ONLY)) {
            return;
        }
        Computer its = computer.get();
        ConnectionView view = new ConnectionView(its.store(), its.ring(), its::config, new Pretended(), beside ? () -> { } : null);
        view.computerForPreview("workstation");
        Scene scene = new Scene(Scenery.behind(view), width, height, Color.web("#0a0a0f"));
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        setting.on(view);
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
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
        protected KeyAgents.Look agents() {
            return agents;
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
        protected List<KnownHosts.Kept> keys(String host, int port) {
            return host.equals("198.51.100.77") ? List.of() : List.of(ssh(host, 7, OLD_PRINT));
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

    /** Servers that are only reached through others: a bastion, a second one behind it, and one that is not saved. */
    private static Computer behind() throws Exception {
        Path folder = Files.createTempDirectory("kubo-preview");
        KeyRing ring = new KeyRing(folder.resolve("keys.json"), Clock.systemUTC());
        SessionStore store = store(folder.resolve("sessions.json"));
        KeyMaker.Made laptop = KeyMaker.generate(KeyMaker.Type.ED25519, "alex@workstation", new char[0], folder.resolve("kubo_ed25519"));
        KeyMaker.Made gate = KeyMaker.generate(KeyMaker.Type.ED25519, "gate", new char[0], folder.resolve("gate_ed25519"));
        ring.add(laptop, "kubo_ed25519");
        ring.add(gate, "gate_ed25519");
        String key = laptop.privateFile().toString();
        store.remember(SshTarget.parse("alex@10.1.0.4"), Auth.KEY, key, false, null, "ops@198.51.100.9");
        store.called("10.1.0.4", 22, "backup-01");
        store.remember(SshTarget.parse("deploy@10.0.0.21"), Auth.KEY, key, false, null, "jump@203.0.113.5");
        store.called("10.0.0.21", 22, "web-02");
        store.remember(SshTarget.parse("deploy@10.0.0.2"), Auth.PASSWORD, null, false, null, "jump@203.0.113.5");
        store.called("10.0.0.2", 22, "inner-01");
        store.remember(SshTarget.parse("jump@203.0.113.5"), Auth.KEY, gate.privateFile().toString(), false, null);
        store.called("203.0.113.5", 22, "gate-01");
        store.remember(SshTarget.parse("admin@10.0.0.12"), Auth.KEY, key, false, null, "jump@203.0.113.5,deploy@10.0.0.2");
        store.called("10.0.0.12", 22, "db-01");
        return new Computer(store, ring, List.of());
    }

    private static final String FEW = """
            Host shop www.shop.example.com
                HostName 203.0.113.15
                User deploy
                Port 2222
                IdentityFile ~/.ssh/shop_ed25519
            Host bastion
                HostName bastion.example.com
                User jump
            Host db
                HostName 10.0.0.14
                User alex
                ProxyJump bastion
            Host github.com
                IdentityFile ~/.ssh/github
            """;

    private static final String COMPANY = """
            Host bastion
                HostName bastion.example.com
                User jump
                IdentityFile ~/.ssh/bastion_ed25519
            Host web-01 web-02 web-03 web-04
                HostName %h.internal.example.com
                User deploy
                ProxyJump bastion
                IdentityFile ~/.ssh/work_rsa
            Host db-master db
                HostName 10.0.0.14
                User postgres
                ProxyJump bastion
            Host db-replica
                HostName 10.0.0.15
                User postgres
                ProxyJump bastion
            Host vault
                HostName 10.8.0.3
                User ops
                ProxyJump bastion
            Host vault-01 vault-02
                HostName 10.8.1.%h
                User ops
                ProxyJump vault
            Host shop
                HostName 203.0.113.15
                User deploy
                Port 2222
                IdentityFile ~/.ssh/shop_ed25519
            Host staging
                HostName staging.example.com
                User deploy
                IdentityFile ~/.ssh/lost.pem
            Host nas
                HostName 192.168.1.20
                User alex
            Host backup
                HostName ec2-203-0-113-77.eu-west-1.compute.amazonaws.com
                User ubuntu
                IdentityFile ~/.ssh/aws-backup.pem
            Host customer-acme
                HostName 198.51.100.41
                User root
            Host old
                HostName 10.2.0.9
                User admin
                ProxyCommand ssh -i ~/.ssh/old.pem -W %h:%p ec2-user@198.51.100.200
            Match host 198.51.100.41 exec "ping -c1 10.9.0.1"
                HostName 10.9.0.41
            Host cloud
                HostName i-0abc123
                User ssm-user
                ProxyCommand aws ssm start-session --target %h
            Host github.com gitlab.com
                User git
            """;

    /** Fifty-eight servers: a team behind each of three bastions, and those reached straight. */
    private static String most() {
        StringBuilder all = new StringBuilder();
        for (String team : List.of("paris", "lyon", "tokyo")) {
            all.append("Host gate-").append(team).append("\n HostName gate.").append(team).append(".example.com\n User ops\n");
            for (int i = 1; i <= 13; i++) {
                all.append("Host ").append(team).append(i % 3 == 0 ? "-worker-" : "-api-").append(i).append("\n HostName 10.").append(team.length())
                        .append(".0.")
                        .append(i).append("\n User deploy\n ProxyJump gate-").append(team).append('\n');
            }
        }
        for (int i = 1; i <= 16; i++) {
            all.append("Host customer-").append(i).append("\n HostName 198.51.100.").append(i).append("\n User root\n");
        }
        return all.toString();
    }

    /** What is read of such a file, with the keys it names beside it but for the one it says is lost. */
    private static SshConfig.Reading written(String text) throws Exception {
        Path ssh = Files.createDirectories(Files.createTempDirectory("kubo-preview").resolve(".ssh"));
        for (String key : List.of("shop_ed25519", "bastion_ed25519", "work_rsa", "aws-backup.pem", "old.pem", "github", "id_rsa", "id_ed25519")) {
            Files.writeString(ssh.resolve(key), "Preview placeholder, not an SSH key.");
        }
        SshConfig.Reading its = SshConfig.look(Files.writeString(ssh.resolve("config"), text));
        return new SshConfig.Reading(SshConfig.FILE, its.hosts(), its.left(), its.usual(), its.problem());
    }

    /** Some of them saved before: as the file has them, elsewhere, and under the name the server gives itself. */
    private static Computer imported() throws Exception {
        Path folder = Files.createTempDirectory("kubo-preview");
        SessionStore store = store(folder.resolve("sessions.json"));
        SavedSession.Auth password = Auth.PASSWORD;
        store.bring(List.of(new SavedSession("1", "deploy", "203.0.113.15", 2222, password, "", "", 0, "", "srv-83a1", "", "shop"),
                new SavedSession("2", "root", "198.51.100.40", 22, password, "", "", 0, "", "", "", "customer-acme"),
                new SavedSession("3", "alex", "192.168.1.20", 22, password, "", "", 0, "", "synology", "", ""),
                new SavedSession("4", "postgres", "10.0.0.14", 22, password, "", "", 0, "", "", "", "db-master"),
                new SavedSession("5", "jump", "bastion.example.com", 22, password, "", "", 0, "", "gate", "", "bastion")));
        return new Computer(store, new KeyRing(folder.resolve("keys.json"), Clock.systemUTC()), List.of());
    }

    private static void hover(Node map, double x, double y) {
        javafx.event.Event.fireEvent(map, new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_MOVED, x, y, x, y,
                javafx.scene.input.MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, true, null));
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
