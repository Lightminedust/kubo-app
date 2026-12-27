package com.kubo.demo;

import com.kubo.KuboApp;
import com.kubo.connection.SavedSession;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.demo.Machines.Machine;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.files.ScreenDriver;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Opens the real Kubo before a film, on its first screen or already signed in, and closes it after. */
final class Studio {

    private static final Path HOME = Path.of(System.getProperty("user.home"), ".kubo");

    private KuboApp app;
    private Stage stage;

    /**
     * What Kubo remembers before the film: these servers, with their passwords.
     *
     * @param running the ones among them that are up: their keys are trusted already
     */
    void remembers(List<Machine> machines, List<Machine> running) throws Exception {
        Files.createDirectories(HOME);
        // The thank-you message and the news were seen: a film starts on the screen itself.
        com.kubo.library.Greeting greeting = com.kubo.library.Greeting.here();
        String version = com.kubo.update.BuildInfo.current().version() == null ? null
                : com.kubo.update.BuildInfo.current().version().toString();
        greeting.thanked(version);
        SessionStore store = SessionStore.standard();
        CompletableFuture<Void> ready = new CompletableFuture<>();
        store.whenReady(() -> ready.complete(null));
        ready.get();
        for (SavedSession one : store.list()) {
            store.delete(one.id());
        }
        Files.deleteIfExists(SshConnection.KNOWN_HOSTS);
        for (int i = machines.size() - 1; i >= 0; i--) {
            Machine machine = machines.get(i);
            if (running.contains(machine)) {
                connect(machine).close();
            }
            store.remember(target(machine), SavedSession.Auth.PASSWORD, null, true, Machines.PASSWORD.toCharArray());
            store.called(machine.host, 22, machine.name);
        }
    }

    /** Has Kubo know what wakes this machine up, the way it learns it at every sign-in: from its network card. */
    void knowsItsCard(Machine machine) throws Exception {
        SessionStore store = SessionStore.standard();
        CompletableFuture<Void> ready = new CompletableFuture<>();
        store.whenReady(() -> ready.complete(null));
        ready.get();
        try (SshConnection connection = connect(machine)) {
            com.kubo.connection.Wake.learn(connection, target(machine), store);
            wait("the card of " + machine.name, () -> store.list().stream().anyMatch(one ->
                    one.host().equals(machine.host) && !one.card().isEmpty()));
        }
    }

    static SshTarget target(Machine machine) {
        return new SshTarget(Machines.ACCOUNT, machine.host, 22);
    }

    static SshConnection connect(Machine machine) throws Exception {
        return SshConnection.open(target(machine), new SshCredentials.Password(Machines.PASSWORD.toCharArray()),
                hostKey -> true);
    }

    /** Kubo as it starts. */
    void open() throws Exception {
        ScreenDriver.act(() -> {
            app = new KuboApp();
            stage = new Stage();
            app.start(stage);
        });
    }

    /** Kubo already on this server, root on, its health read. */
    Server signedIn(Machine machine) throws Exception {
        SshConnection connection = connect(machine);
        open();
        Method scope = KuboApp.class.getDeclaredMethod("showScope", SshConnection.class);
        scope.setAccessible(true);
        ScreenDriver.act(() -> {
            try {
                scope.invoke(app, connection);
            } catch (ReflectiveOperationException changed) {
                throw new IllegalStateException(changed);
            }
        });
        Server server = ScreenDriver.fx(Servers::first);
        rooted(server);
        return server;
    }

    static void rooted(Server server) throws Exception {
        wait("the server answers", () -> server.root() != null);
        server.root().privilege().setPassword(Machines.PASSWORD.toCharArray());
        ScreenDriver.act(server.root()::refresh);
        wait("root", () -> server.root().isElevated());
    }

    static void wait(String what, java.util.function.BooleanSupplier there) throws Exception {
        long until = System.currentTimeMillis() + 40_000;
        while (!ScreenDriver.fx(there::getAsBoolean)) {
            if (System.currentTimeMillis() > until) {
                throw new IllegalStateException("never came: " + what);
            }
            Thread.sleep(100);
        }
    }

    void close() throws Exception {
        if (app == null) {
            return;
        }
        ScreenDriver.act(() -> {
            for (Window window : new ArrayList<>(Window.getWindows())) {
                if (window != stage && window instanceof Stage other && !Cue.is(other)) {
                    other.close();
                }
            }
            app.stop();
            stage.close();
        });
        app = null;
    }
}
