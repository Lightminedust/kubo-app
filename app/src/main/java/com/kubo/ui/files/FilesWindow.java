package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ServerConnection;
import com.kubo.command.CommandService;
import com.kubo.files.FileBrowser;
import com.kubo.links.Access;
import com.kubo.links.Link;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.ServerChips;
import com.kubo.ui.Tips;
import com.kubo.ui.look.Scenery;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.collections.ListChangeListener;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The file manager, one window for the whole session. Every open server has its files in it, one shown at a time: the
 * chips of the window's bar switch between them, and each keeps its tree where it was left. The other servers are
 * buttons beside "this computer": one opens that server's card over the tree, to drag entries from one to the other.
 */
public final class FilesWindow {

    /** The session's files window, or null when none is open. */
    private static FilesWindow shared;

    /** One server's file manager in the window, kept while the window lives. */
    private static final class Instance {
        final ServerConnection connection;
        final Server server;
        final FilesView view;
        ChangeListener<Link> link;
        ChangeListener<Server.State> state;
        ChangeListener<RootSession> root;

        Instance(ServerConnection connection, Server server, FilesView view) {
            this.connection = connection;
            this.server = server;
            this.view = view;
        }

        String name() {
            return server == null ? connection.target().toString() : server.name();
        }
    }

    private final Stage stage = new Stage();
    private final StackPane content = new StackPane();
    private final Map<ServerConnection, Instance> instances = new LinkedHashMap<>();
    /** Servers this window was told it shows, so Servers finds it for each of them. */
    private final Set<Server> bound = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
    private Instance shown;
    private boolean closed;
    private final InvalidationListener redraw = observable -> drawServers();
    private final List<Server> watched = new ArrayList<>();
    private final ListChangeListener<Server> serversChanged = change -> {
        watchServers();
        drawServers();
    };

    /**
     * Shows this path of the server in the files window: the folder opened, the file picked in it. Opens the window
     * when none is open.
     *
     * @param folder true when the path is a folder, false for a file
     */
    public static void reveal(ServerConnection connection, CommandService commands, RootSession root, String path,
                              boolean folder) {
        FilesWindow window = open(connection, commands, null, root);
        window.shown.view.reveal(path, folder);
        window.show();
    }

    /**
     * Opens one file of the server in Kubo's editor, in its own window.
     *
     * @param onSaved told the path once it is saved, or null
     */
    public static void edit(ServerConnection connection, CommandService commands, RootSession root, String path,
                            Consumer<String> onSaved) {
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        new EditorWindow(browser, path, onSaved == null ? saved -> { } : onSaved)
                .git(new com.kubo.github.GitService(connection, commands, root)).show();
    }

    /** The same, at this line: 0 for its beginning. */
    public static void edit(ServerConnection connection, CommandService commands, RootSession root, String path, int line,
                            Consumer<String> onSaved) {
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        new EditorWindow(browser, path, onSaved == null ? saved -> { } : onSaved)
                .git(new com.kubo.github.GitService(connection, commands, root)).at(line).show();
    }

    /** Opens one file of the server to read it, shown for what it holds; "edit" in the window changes it. */
    public static void read(ServerConnection connection, CommandService commands, RootSession root, String path) {
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        new EditorWindow(browser, path, saved -> { }, true).git(new com.kubo.github.GitService(connection, commands, root)).show();
    }

    /**
     * The session's files window, showing this server's files: opened when none is, this server's files added to it
     * when they are not there yet.
     *
     * @param openLogs opens the session history; null to open the server's logs screen
     * @param root     the server's root state, so its files act as root when root mode is on
     */
    public static FilesWindow open(ServerConnection connection, CommandService commands, Runnable openLogs,
                                   RootSession root) {
        if (shared == null || shared.closed) {
            shared = new FilesWindow();
        }
        Instance instance = shared.instance(connection, commands, openLogs, root);
        shared.showInstance(instance);
        return shared;
    }

    /** This server is gone from the session: its files leave the window, and the window closes once empty. */
    public static void drop(ServerConnection connection) {
        if (shared != null && !shared.closed) {
            shared.remove(connection);
        }
    }

    private FilesWindow() {
        content.setMinSize(0, 0);
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(content)),
                Math.min(1440, screen.getWidth() - 32), Math.min(880, screen.getHeight() - 48), Color.web("#050508"));
        // A chip of the window's bar shows that server's files here, instead of opening another window.
        stage.getProperties().put(ServerChips.INSIDE, (Consumer<Server>) server -> showServer(server, null, null));
        stage.setMinWidth(Math.min(1000, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(640, screen.getHeight() - 48));
        stage.setScene(scene);
        KuboWindow.maximize(stage);
        Servers.all().addListener(serversChanged);
        watchServers();
        stage.setOnCloseRequest(event -> {
            // Editors close with this window: unsaved work is shown first instead of being lost.
            for (Instance instance : instances.values()) {
                if (instance.view.hasUnsavedEditors()) {
                    event.consume();
                    showInstance(instance);
                    instance.view.notice(t("unsaved changes"), true);
                    return;
                }
                if (instance.view.hasActiveUploads()) {
                    event.consume();
                    showInstance(instance);
                    instance.view.notice(t("transfers running"), true);
                    return;
                }
            }
        });
        stage.setOnHidden(event -> {
            closed = true;
            if (shared == this) {
                shared = null;
            }
            Servers.all().removeListener(serversChanged);
            unwatchServers();
            for (Instance instance : List.copyOf(instances.values())) {
                release(instance);
            }
            instances.clear();
        });
    }

    public void show() {
        // While the operator is in this window, the screens behind it stop polling: one connection, one command
        // at a time.
        com.kubo.ui.Attentive.bind(stage, "FILES");
        stage.show();
        stage.toFront();
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void close() {
        stage.close();
    }

    // The servers in the window

    private Instance instance(ServerConnection connection, CommandService commands, Runnable openLogs,
                              RootSession root) {
        Instance found = instances.get(connection);
        if (found != null) {
            if (root != null && found.view.rootSession() == null) {
                found.view.setRootSession(root);
            }
            return found;
        }
        Server server = Servers.of(connection);
        Runnable logs = openLogs != null ? openLogs : server != null ? () -> server.openScreen("logs") : () -> { };
        FilesView view = build(connection, commands, root, logs);
        // What a folder is for is shown where it is run from: its service, its site, its containers.
        view.setOnScreen(key -> {
            Server owner = Servers.of(connection);
            if (owner != null) {
                owner.openScreen(key);
            }
        });
        Instance instance = new Instance(connection, server, view);
        view.setServerName(instance.name());
        instances.put(connection, instance);
        if (server != null) {
            // A link whose rights changed: what each folder allows is read again.
            instance.link = (observable, before, now) -> view.readAgain();
            server.linkProperty().addListener(instance.link);
            // Root found after the window opened: the button comes then.
            instance.root = (observable, before, now) -> {
                if (now != null && view.rootSession() == null) {
                    view.setRootSession(now);
                }
            };
            server.rootProperty().addListener(instance.root);
            instance.state = (observable, before, now) -> {
                if (now != Server.State.OPEN && now != Server.State.OPENING) {
                    remove(connection);
                }
            };
            server.stateProperty().addListener(instance.state);
            if (bound.add(server)) {
                Servers.bind(stage, server, "files");
            }
        }
        return instance;
    }

    private void showInstance(Instance instance) {
        if (instance == null) {
            return;
        }
        shown = instance;
        content.getChildren().setAll(instance.view);
        if (instance.server != null) {
            stage.getProperties().put(Server.class, instance.server);
        }
        stage.setTitle(t("Kubo — Files — ") + instance.name());
        drawServers();
    }

    /**
     * Shows this server's files, opening the server first when it is not open.
     *
     * @param folder the folder to open, or null to leave the tree where it was
     * @param then   run once its files are shown, or null
     */
    private void showServer(Server server, String folder, Runnable then) {
        if (server == null || closed) {
            return;
        }
        if (shown != null && shown.server == server) {
            if (folder != null) {
                shown.view.reveal(folder, true);
            }
            if (then != null) {
                then.run();
            }
            return;
        }
        if (!server.open() && shown != null) {
            shown.view.notice(t("opening {0}", server.name()), false);
            whenFailed(server, why -> {
                if (shown != null) {
                    shown.view.notice(server.name() + "  ·  " + why, true);
                }
            });
        }
        Servers.open(server, opened -> {
            if (closed || !opened.open()) {
                return;
            }
            Instance instance = instance(opened.connection(), opened.commands(), null, opened.root());
            showInstance(instance);
            if (folder != null) {
                instance.view.reveal(folder, true);
            }
            if (then != null) {
                then.run();
            }
        });
    }

    private void remove(ServerConnection connection) {
        Instance gone = instances.remove(connection);
        if (gone == null) {
            return;
        }
        release(gone);
        // Cards showing that server over another one's tree go with it.
        for (Instance other : instances.values()) {
            ServerCard card = other.view.serverCard();
            if (card != null && card.owner() == gone.server) {
                other.view.closeServerCard();
            }
        }
        if (instances.isEmpty()) {
            stage.close();
        } else if (shown == gone) {
            showInstance(instances.values().iterator().next());
        } else {
            drawServers();
        }
    }

    private void release(Instance instance) {
        if (instance.server != null) {
            if (instance.link != null) {
                instance.server.linkProperty().removeListener(instance.link);
            }
            if (instance.root != null) {
                instance.server.rootProperty().removeListener(instance.root);
            }
            if (instance.state != null) {
                instance.server.stateProperty().removeListener(instance.state);
            }
        }
        instance.view.shutdown();
    }

    // The other servers, beside "this computer"

    private void watchServers() {
        unwatchServers();
        for (Server server : Servers.all()) {
            server.stateProperty().addListener(redraw);
            server.nameProperty().addListener(redraw);
            server.linkProperty().addListener(redraw);
            watched.add(server);
        }
    }

    private void unwatchServers() {
        for (Server server : watched) {
            server.stateProperty().removeListener(redraw);
            server.nameProperty().removeListener(redraw);
            server.linkProperty().removeListener(redraw);
        }
        watched.clear();
    }

    /** One button per other server of the session, on the tree shown. */
    private void drawServers() {
        if (shown == null || closed) {
            return;
        }
        List<Button> buttons = new ArrayList<>();
        for (Server other : Servers.all()) {
            if (other == shown.server) {
                continue;
            }
            buttons.add(serverButton(other));
        }
        shown.view.setServerButtons(buttons);
        ServerCard card = shown.view.serverCard();
        if (card != null && card.owner() instanceof Server server) {
            card.setAccess(server.access());
        }
    }

    private Button serverButton(Server other) {
        Server.State state = other.state();
        Button button = new Button(other.name() + (state == Server.State.OPENING ? " …" : ""));
        button.getStyleClass().addAll("ghost-button", "files-server-button");
        button.getStyleClass().add(state == Server.State.FAILED ? "files-server-failed"
                : state == Server.State.OPEN ? "apps-lit" : "files-server-closed");
        button.setFocusTraversable(false);
        button.setMnemonicParsing(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        List<String> said = new ArrayList<>();
        if (other.via() != null) {
            said.add(t("via {0}", other.via().name()));
        }
        if (other.access() != null) {
            said.add(com.kubo.i18n.Words.context("access", other.access().word()));
        }
        said.add(switch (state) {
            case OPEN -> com.kubo.i18n.Words.context("state", "open");
            case OPENING -> t("opening");
            case KNOWN -> t("not open");
            case FAILED -> other.problem().isBlank() ? t("unreachable") : other.problem();
        });
        Tips.later(button, String.join("  ·  ", said));
        button.setOnAction(event -> toggleCard(other, null));
        return button;
    }

    /**
     * Opens that server's card over the tree shown, or closes it when it is already open.
     *
     * @param folder where the card starts, or null for that account's home
     */
    private void toggleCard(Server other, String folder) {
        if (shown == null) {
            return;
        }
        FilesView view = shown.view;
        ServerCard open = view.serverCard();
        if (open != null && open.owner() == other && folder == null) {
            view.closeServerCard();
            return;
        }
        Server here = shown.server;
        ServerCard card = new ServerCard(view, other.name(), other, other.access(), new ServerCard.Hands() {
            @Override
            public void close() {
                view.closeServerCard();
            }

            @Override
            public void swap(String there) {
                String back = view.currentPath();
                view.closeServerCard();
                showServer(other, there, () -> {
                    if (here != null && shown != null && shown.server == other) {
                        toggleCard(here, back);
                    }
                });
            }
        });
        view.showServerCard(card);
        if (other.open()) {
            card.attach(browserOf(other), marksOf(other), folder);
            return;
        }
        whenFailed(other, why -> {
            if (view.serverCard() == card) {
                card.unreachable(why);
            }
        });
        Servers.open(other, opened -> {
            if (view.serverCard() == card && opened.open()) {
                card.attach(browserOf(opened), marksOf(opened), folder);
            }
        });
    }

    /** The other server's files, acting as root there when its root mode is on. */
    private static FileBrowser browserOf(Server server) {
        FileBrowser browser = new FileBrowser(server.connection(), server.commands());
        browser.setRootSession(server.root());
        return browser;
    }

    /** The folders a link may write in, worth a click in its card. */
    private static List<String> marksOf(Server server) {
        Link link = server.link();
        return link != null && link.access() == Access.WRITE ? link.paths() : List.of();
    }

    /** Runs once with the reason if this server fails to open. */
    private static void whenFailed(Server server, Consumer<String> then) {
        @SuppressWarnings("unchecked")
        ChangeListener<Server.State>[] once = new ChangeListener[1];
        once[0] = (observable, before, now) -> {
            if (now == Server.State.FAILED) {
                then.accept(server.problem().isBlank() ? t("unreachable") : server.problem());
            }
            if (now != Server.State.OPENING) {
                server.stateProperty().removeListener(once[0]);
            }
        };
        server.stateProperty().addListener(once[0]);
    }

    private static final java.util.concurrent.ExecutorService LINKS = java.util.concurrent.Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-files-github");
        thread.setDaemon(true);
        return thread;
    });

    /** One server's file manager, with what it reaches from a folder: its repository, its compose project. */
    private static FilesView build(ServerConnection connection, CommandService commands, RootSession root,
                                   Runnable openLogs) {
        FileBrowser browser = new FileBrowser(connection, commands);
        browser.setRootSession(root);
        FilesView view = new FilesView(browser);
        view.setOnLogs(openLogs);
        if (root != null) {
            view.setRootSession(root);
        }
        // A repository or a compose folder is looked at where it was found; their own screens are a click further.
        com.kubo.github.GitService git = new com.kubo.github.GitService(connection, commands, root);
        view.setGitHub(path -> view.showCard(new com.kubo.ui.github.RepoGlance(git, path,
                        () -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, root, path, null), null,
                        view::hideCard)),
                folder -> com.kubo.ui.github.GitHubWindow.cloneInto(connection, commands, root, folder));
        com.kubo.ui.github.GitHubScope[] lent = new com.kubo.ui.github.GitHubScope[1];
        view.setClones(new CloneDesk(view, () -> {
            lent[0] = new com.kubo.ui.github.GitHubScope(git, new com.kubo.github.GitHubService(connection, commands),
                    com.kubo.ui.github.GitHubWindow.hands(connection, commands, root, LINKS, () -> lent[0].againWithAccount()),
                    connection.target().toString());
            lent[0].setRootSession(root);
            return lent[0];
        }, path -> com.kubo.ui.github.GitHubWindow.openGraph(connection, commands, root, path)), git);
        com.kubo.privilege.Privilege privilege = root != null ? root.privilege()
                : new com.kubo.privilege.Privilege(com.kubo.privilege.RootAccess.NONE);
        view.setCompose(folder -> view.showCard(new com.kubo.ui.docker.ComposeGlance(
                new com.kubo.docker.DockerService(connection, commands, privilege), folder,
                new com.kubo.ui.docker.ComposeGlance.Hands() {
                    @Override
                    public void openDocker() {
                        com.kubo.ui.containers.ContainersWindow.openStack(connection, commands, root, folder);
                    }

                    @Override
                    public Runnable code() {
                        return () -> view.showCard(new com.kubo.ui.github.RepoGlance(git, folder,
                                () -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, root, folder, null),
                                null, view::hideCard));
                    }
                }, view::hideCard)));
        return view;
    }

    // For tests

    /** The files shown in the window. */
    FilesView shownView() {
        return shown == null ? null : shown.view;
    }

    /** Opens that server's card over the tree shown; for tests, as its button does. */
    void openCard(Server other) {
        ServerCard open = shown == null ? null : shown.view.serverCard();
        if (open == null || open.owner() != other) {
            toggleCard(other, null);
        }
    }

    /** The session's files window, or null. */
    static FilesWindow current() {
        return shared;
    }
}
