package com.kubo.ui.scope;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.links.Link;
import com.kubo.links.LinkService;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Palette;
import javafx.application.Platform;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * The main window's servers: one screen per open server, the one the session shows in front. The first is the server
 * connected to from this computer; the others are reached through it by their links and kept open once reached, so
 * going back to one is instant.
 */
public final class ServerDeck extends StackPane implements Servers.Opener {

    private final Stage stage;
    private final Runnable onEnded;
    private final Map<Server, ScopeView> views = new LinkedHashMap<>();
    /** Every screen shut down, so the app can wait for their disconnects as it exits. */
    private final List<ScopeView> left = new ArrayList<>();
    private final javafx.beans.value.ChangeListener<Server> follow = (observable, before, now) -> display(now);
    private boolean ended;

    /**
     * @param stage   the main window
     * @param onEnded called once the server connected to from this computer is left: the session is over
     */
    public ServerDeck(Stage stage, Runnable onEnded) {
        this.stage = stage;
        this.onEnded = onEnded;
        getStyleClass().add("server-deck");
        setMinSize(0, 0);
    }

    /** Starts the session on the server connected to from this computer. */
    public void start(SshConnection connection) {
        Server first = Servers.direct(connection);
        Servers.markMain(stage);
        Servers.setOpener(this);
        Servers.shownProperty().addListener(follow);
        Palette.offerFor(this::paletteEntries);
        hold(first);
        display(first);
    }

    /** Called when the main window comes back to the front. */
    public void resume() {
        ScopeView view = views.get(Servers.shown());
        if (view != null) {
            view.resume();
        }
    }

    /** Leaves every server, the session's own last. Safe to call more than once. */
    public void shutdown() {
        if (ended) {
            return;
        }
        ended = true;
        Servers.shownProperty().removeListener(follow);
        Servers.setOpener(null);
        Palette.offer(null);
        List<ScopeView> all = new ArrayList<>(views.values());
        views.clear();
        // The furthest first: a server reached through another goes before the one it goes through.
        for (int i = all.size() - 1; i >= 0; i--) {
            all.get(i).shutdown();
            left.add(all.get(i));
        }
        getChildren().clear();
        Servers.clear();
    }

    /** Waits, up to {@code millis} in all, for the disconnects of the servers left to go out. */
    public void awaitDisconnect(long millis) {
        long until = System.currentTimeMillis() + millis;
        for (ScopeView view : left) {
            view.awaitDisconnect(Math.max(0, until - System.currentTimeMillis()));
        }
    }

    // Servers.Opener

    @Override
    public void open(Server server) {
        Server via = server.via();
        Link link = server.link();
        SshConnection through = via == null ? null : via.connection();
        CommandService viaCommands = via == null ? null : via.commands();
        RootSession viaRoot = via == null ? null : via.root();
        if (through == null || viaCommands == null || link == null) {
            Servers.failed(server, t("{0} is not open", via == null ? "?" : via.name()));
            return;
        }
        // Another account's link: its key is that account's, and only root reads it.
        boolean asRoot = !link.owner().equals(through.target().username());
        if (asRoot && (viaRoot == null || !viaRoot.isElevated())) {
            Servers.failed(server, t("the key belongs to {0}: root on {1} reads it", link.owner(), via.name()));
            return;
        }
        Thread thread = new Thread(() -> {
            SshConnection opened;
            try {
                LinkService links = new LinkService(new RemoteRunner(through, viaCommands, viaRoot,
                        CommandService.Origin.LINKS), through);
                char[] key = links.key(link, asRoot);
                opened = SshConnection.openThrough(through, new SshTarget(link.account(), link.host(), link.port()),
                        new SshCredentials.KeyText(key, new char[0]), this::askHostKey, link.hostKeys());
            } catch (SshConnectionException | RuntimeException failed) {
                String why = failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage();
                Platform.runLater(() -> Servers.failed(server, why));
                return;
            }
            Platform.runLater(() -> {
                if (ended || !via.open() || server.state() != Server.State.OPENING) {
                    Thread closing = new Thread(opened::close, "kubo-disconnect");
                    closing.setDaemon(true);
                    closing.start();
                    if (server.state() == Server.State.OPENING) {
                        Servers.failed(server, t("{0} is not open", via.name()));
                    }
                    return;
                }
                Servers.opened(server, opened, this::hold);
                display(Servers.shown());
            });
        }, "kubo-link-open");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void close(Server server) {
        ScopeView view = views.remove(server);
        if (view != null) {
            view.shutdown();
            left.add(view);
            getChildren().remove(view);
        }
        Servers.closed(server);
        if (server.via() == null && !ended) {
            ended = true;
            Servers.shownProperty().removeListener(follow);
            Servers.setOpener(null);
            Palette.offer(null);
            onEnded.run();
        }
    }

    /** Gives an open server its screen, kept behind the one shown. */
    private void hold(Server server) {
        ScopeView view = new ScopeView();
        views.put(server, view);
        view.setShown(false);
        view.setVisible(false);
        getChildren().add(view);
        // Leaving a server, by its button or after losing it, closes it and every server reached through it.
        view.attach(server, () -> Servers.close(server));
    }

    /** Brings a server's screen to the front; the others stop reading until they are shown again. */
    private void display(Server server) {
        ScopeView shown = views.get(server);
        if (shown == null) {
            return;
        }
        for (Map.Entry<Server, ScopeView> entry : views.entrySet()) {
            boolean front = entry.getValue() == shown;
            entry.getValue().setVisible(front);
            entry.getValue().setShown(front);
        }
        Servers.bind(stage, server, null);
    }

    /** Ctrl+K: the screens of the window's server, then the other servers to go to. */
    private List<Palette.Entry> paletteEntries(Window window) {
        Server of = Servers.of(window);
        ScopeView view = views.get(of != null && views.containsKey(of) ? of : Servers.shown());
        List<Palette.Entry> all = new ArrayList<>(view == null ? List.of() : view.paletteEntries());
        for (Server server : Servers.all()) {
            if (server == Servers.shown()) {
                continue;
            }
            all.add(new Palette.Entry(server.name(), server.via() == null ? "" : t("via {0}", server.via().name()),
                    t("server"), () -> {
                        stage.toFront();
                        Servers.show(server);
                    }));
        }
        return all;
    }

    /**
     * A linked server whose host keys were not recorded when its link was made: asked here, the way the first
     * connection asks. Called from the opening thread; blocks until answered.
     */
    private boolean askHostKey(SshConnection.HostKey hostKey) {
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        Platform.runLater(() -> {
            if (ended) {
                decision.complete(false);
                return;
            }
            KuboCard card = new KuboCard(Glyph.Kind.KEY, KuboCard.AMBER, t("trust this server?"), "",
                    () -> decision.complete(false));
            card.section(t("server"), KuboCard.mono(hostKey.host()));
            card.section(hostKey.algorithm(), KuboCard.mono(hostKey.fingerprint()));
            card.secondary(t("refuse"), () -> decision.complete(false));
            card.primary(t("trust"), () -> decision.complete(true));
            Region scrim = new Region();
            scrim.getStyleClass().add("picker-scrim");
            StackPane overlay = new StackPane(scrim, card);
            overlay.setMinSize(0, 0);
            getChildren().add(overlay);
            decision.whenComplete((answer, problem) -> Platform.runLater(() -> getChildren().remove(overlay)));
        });
        try {
            return decision.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return false;
        }
    }
}
