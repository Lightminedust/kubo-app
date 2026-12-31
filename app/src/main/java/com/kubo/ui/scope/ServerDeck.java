package com.kubo.ui.scope;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.SavedSession;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.links.Link;
import com.kubo.links.LinkService;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Palette;
import com.kubo.ui.connection.ConnectionView;
import com.kubo.ui.connection.Reaching;
import javafx.application.Platform;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The main window's servers: one screen per open server, the one the session shows in front. Some are connected to
 * from this computer, side by side; the others are reached through them by their links. All are kept open once
 * reached, so going back to one is instant. The session lasts as long as one connected to from here is open.
 */
public final class ServerDeck extends StackPane implements Servers.Opener {

    private final Stage stage;
    private final Runnable onEnded;
    private final Map<Server, ScopeView> views = new LinkedHashMap<>();
    /** Every screen shut down, so the app can wait for their disconnects as it exits. */
    private final List<ScopeView> left = new ArrayList<>();
    private final javafx.beans.value.ChangeListener<Server> follow = (observable, before, now) -> display(now);
    private final SessionStore store = SessionStore.standard();
    /** What a server being opened asks, shown over the screen in front. */
    private StackPane question;
    private boolean ended;
    /** Where another server is asked for, over the ones that are open; or null. */
    private ConnectionView page;

    /**
     * @param stage   the main window
     * @param onEnded called once the last server connected to from this computer is left: the session is over
     */
    public ServerDeck(Stage stage, Runnable onEnded) {
        this.stage = stage;
        this.onEnded = onEnded;
        getStyleClass().add("server-deck");
        setMinSize(0, 0);
    }

    /** Starts the session on the server connected to from this computer. */
    public void start(ServerConnection connection) {
        Server first = Servers.direct(connection);
        Servers.markMain(stage);
        Servers.setOpener(this);
        Servers.shownProperty().addListener(follow);
        Palette.offerFor(this::paletteEntries);
        hold(first);
        display(first);
        readSaved();
    }

    /** The other servers saved on this computer become known to the session, ready to be looked at or opened. */
    private void readSaved() {
        store.whenReady(() -> aside(() -> {
            List<SavedSession> sessions = store.list();
            Platform.runLater(() -> {
                if (!ended) {
                    Servers.saved(sessions);
                }
            });
        }));
    }

    /** Called when the main window comes back to the front. */
    public void resume() {
        ScopeView view = page == null ? views.get(Servers.shown()) : null;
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
        dropPage();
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
        if (server.computer()) {
            aside(() -> {
                ServerConnection open = com.kubo.here.HereConnection.open();
                Platform.runLater(() -> {
                    if (ended || server.state() != Server.State.OPENING) {
                        aside(open::close);
                        return;
                    }
                    Servers.opened(server, open, this::hold);
                    display(Servers.shown());
                });
            });
            return;
        }
        if (server.via() == null) {
            openSaved(server);
            return;
        }
        Server via = server.via();
        Link link = server.link();
        ServerConnection through = via == null ? null : via.connection();
        CommandService viaCommands = via == null ? null : via.commands();
        RootSession viaRoot = via == null ? null : via.root();
        if (through == null || viaCommands == null || link == null) {
            Servers.failed(server, t("{0} is not open", via == null ? "?" : via.name()), Server.Met.NOTHING);
            return;
        }
        // Another account's link: its key is that account's, and only root reads it.
        boolean asRoot = !link.owner().equals(through.target().username());
        if (asRoot && (viaRoot == null || !viaRoot.isElevated())) {
            Servers.failed(server, t("the key belongs to {0}: root on {1} reads it", link.owner(), via.name()),
                    Server.Met.QUESTION);
            return;
        }
        Thread thread = new Thread(() -> {
            ServerConnection opened;
            try {
                LinkService links = new LinkService(new RemoteRunner(through, viaCommands, viaRoot,
                        CommandService.Origin.LINKS), through);
                char[] key = links.key(link, asRoot);
                opened = SshConnection.openThrough(through, new SshTarget(link.account(), link.host(), link.port()),
                        new SshCredentials.KeyText(key, new char[0]), Reaching.asking(questions, () -> ended), link.hostKeys());
            } catch (SshConnectionException | RuntimeException failed) {
                String why = failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage();
                Server.Met met = met(failed);
                Platform.runLater(() -> Servers.failed(server, why, met));
                return;
            }
            Platform.runLater(() -> {
                if (ended || !via.open() || server.state() != Server.State.OPENING) {
                    Thread closing = new Thread(opened::close, "kubo-disconnect");
                    closing.setDaemon(true);
                    closing.start();
                    if (server.state() == Server.State.OPENING) {
                        Servers.failed(server, t("{0} is not open", via.name()), Server.Met.NOTHING);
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

    /** What an opening through another server met, as far as that server says. */
    private static Server.Met met(Exception failed) {
        if (failed instanceof SshConnectionException told && told.reason() != SshConnectionException.Reason.UNREACHABLE) {
            return Server.Met.QUESTION;
        }
        return String.valueOf(failed.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("refused")
                ? Server.Met.REFUSAL : Server.Met.SILENCE;
    }

    /** Opens a saved server from this computer, beside the ones already open. */
    private void openSaved(Server server) {
        ServerConnection lent = server.takeLent();
        if (lent != null) {
            reached(server, lent);
            return;
        }
        Reaching.open(server.saved(), store, questions, open -> reached(server, open), failure -> {
            if (ended || server.state() != Server.State.OPENING) {
                return;
            }
            if (failure.why() == Reaching.Why.GIVEN_UP) {
                Servers.letGo(server);
            } else {
                Servers.failed(server, failure.words(), failure.met());
            }
        });
    }

    private void reached(Server server, ServerConnection open) {
        if (ended || server.state() != Server.State.OPENING) {
            aside(open::close);
            return;
        }
        Servers.opened(server, open, this::hold);
        display(Servers.shown());
        SavedSession used = server.saved();
        // Used now: it comes first in the list of saved servers, what is kept of it unchanged.
        aside(() -> {
            try {
                store.remember(used.target(), used.auth(), used.keyFile().isEmpty() ? null : used.keyFile(),
                        store.list().stream().anyMatch(one -> one.id().equals(used.id()) && one.remembersSecret()),
                        null, used.jump());
            } catch (java.io.IOException notKept) {
                return;
            }
            readSaved();
        });
    }

    private static void aside(Runnable work) {
        Thread thread = new Thread(work, "kubo-deck");
        thread.setDaemon(true);
        thread.start();
    }

    /** The page a server is opened from, over those that are open: each goes on behind it. */
    @Override
    public void add() {
        if (ended || page != null) {
            return;
        }
        page = ConnectionView.beside(store, this::leavePage);
        page.setOnConnected(this::join);
        for (ScopeView view : views.values()) {
            view.setVisible(false);
            view.setShown(false);
        }
        getChildren().add(page);
        // The bar shows no server while one is chosen: all of them stand beside it, to go back to.
        stage.getProperties().remove(Server.class);
        RootSession.announce();
    }

    private void join(ServerConnection open) {
        if (ended) {
            aside(open::close);
            return;
        }
        Servers.join(open, this::hold);
    }

    /** Back to the server it was opened from. */
    private void leavePage() {
        if (page != null && !ended) {
            dropPage();
            display(Servers.shown());
            // Some may have been added, or removed.
            readSaved();
        }
    }

    private void dropPage() {
        if (page != null) {
            ConnectionView left = page;
            page = null;
            left.shutdown();
            getChildren().remove(left);
        }
    }

    @Override
    public void front(Server server) {
        leavePage();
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
        if (server.via() == null && !ended && !Servers.goesOn()) {
            ended = true;
            Servers.shownProperty().removeListener(follow);
            Servers.setOpener(null);
            Palette.offer(null);
            dropPage();
            onEnded.run();
        }
    }

    /** Gives an open server its screen, kept behind the one shown. */
    private void hold(Server server) {
        // It has a screen now: a line that breaks is opened again by itself, until this server is left.
        server.connection().keepOpen();
        if (server.via() == null && !server.computer()) {
            SshTarget target = server.connection().target();
            // What it calls itself, for the lists where only its address was known.
            server.nameProperty().addListener((observable, before, name) -> aside(() -> {
                try {
                    store.called(target.host(), target.port(), name);
                } catch (java.io.IOException notKept) {
                    // Known for this session.
                }
            }));
        }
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
        if (shown == null || page != null) {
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
        boolean asking = page != null && window == stage;
        List<Palette.Entry> all = new ArrayList<>(asking ? page.paletteEntries() : view == null ? List.of() : view.paletteEntries());
        if (!Servers.computer().open()) {
            all.add(new Palette.Entry(Servers.computer().name(), "", t("this computer"), () -> {
                stage.toFront();
                Servers.show(Servers.computer());
            }));
        }
        for (Server server : Servers.all()) {
            if (server == Servers.shown() && !asking) {
                continue;
            }
            all.add(new Palette.Entry(server.name(), server.via() == null ? "" : t("via {0}", server.via().name()),
                    server.computer() ? t("this computer") : t("server"), () -> {
                        stage.toFront();
                        Servers.show(server);
                    }));
        }
        for (Server server : asking ? List.<Server>of() : Servers.saved()) {
            all.add(new Palette.Entry(server.name(), server.saved().target().toString(), t("saved server"), () -> {
                stage.toFront();
                Servers.show(server);
            }));
        }
        return all;
    }

    /** Where a linked server whose host keys were not recorded when its link was made is asked about, as at a first connection. */
    private final Reaching.Place questions = new Reaching.Place() {
        @Override
        public void show(Region card) {
            hide();
            if (ended) {
                return;
            }
            Region scrim = new Region();
            scrim.getStyleClass().add("picker-scrim");
            question = new StackPane(scrim, card);
            question.setMinSize(0, 0);
            getChildren().add(question);
        }

        @Override
        public void hide() {
            if (question != null) {
                getChildren().remove(question);
                question = null;
            }
        }
    };
}
