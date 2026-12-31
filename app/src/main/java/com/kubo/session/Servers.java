package com.kubo.session;

import com.kubo.connection.ServerConnection;
import com.kubo.links.Link;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * The servers of this session: the ones connected to from this computer, each followed by the ones found through its
 * links, open or not. The other servers saved on this computer wait apart, in {@link #saved()}, and join the session
 * when they are opened. The main window shows one server at a time; every other window belongs to one. Used on the
 * JavaFX thread only.
 */
public final class Servers {

    /** What opens and closes a server's screens: the main window. */
    public interface Opener {

        /** Reaches a known server, through the one it was found on or from this computer, then shows its screen. */
        void open(Server server);

        /** Closes an open server's screens and its connection. */
        void close(Server server);

        /** Brings the screen of an open server to the front, over the page another one is asked for on. */
        default void front(Server server) {
        }

        /** Asks which server to open beside the others. */
        default void add() {
        }
    }

    private static final String SCREEN = "kubo.screen";
    private static final String MAIN = "kubo.main";
    /** How long a window asked for is waited for before the wait is dropped. */
    private static final long PLACING_MILLIS = 120_000;

    /** Something to do with a screen's window once it shows, asked before the window existed. */
    private record Pending(Consumer<Stage> then, long at) {
    }

    private static final Map<Server, Map<String, List<Pending>>> PLACING = new HashMap<>();

    private static final ObservableList<Server> ALL = FXCollections.observableArrayList();
    private static final ObservableList<Server> READ_ONLY = FXCollections.unmodifiableObservableList(ALL);
    private static final ObservableList<Server> SAVED = FXCollections.observableArrayList();
    private static final ObservableList<Server> SAVED_READ_ONLY = FXCollections.unmodifiableObservableList(SAVED);
    private static final ReadOnlyObjectWrapper<Server> SHOWN = new ReadOnlyObjectWrapper<>();
    private static final Map<Server, Map<String, Stage>> WINDOWS = new HashMap<>();
    private static final Map<Server, List<Consumer<Server>>> WAITING = new HashMap<>();
    private static Opener opener;
    /** The computer Kubo runs on, open or not. */
    private static Server computer;

    private Servers() {
    }

    public static void setOpener(Opener value) {
        opener = value;
    }

    /** The computer Kubo runs on: one more server, which nobody has to sign in to. */
    public static Server computer() {
        if (computer == null) {
            computer = Server.computer(com.kubo.here.HereConnection.name());
        }
        return computer;
    }

    /** Every server of the session, in the order they were found. */
    public static ObservableList<Server> all() {
        return READ_ONLY;
    }

    /** The same without the computer Kubo runs on: those that are reached from it. */
    public static List<Server> others() {
        return ALL.stream().filter(one -> !one.computer()).toList();
    }

    /** The servers saved on this computer that are not part of the session. */
    public static ObservableList<Server> saved() {
        return SAVED_READ_ONLY;
    }

    /** The server the main window shows. */
    public static ReadOnlyObjectProperty<Server> shownProperty() {
        return SHOWN.getReadOnlyProperty();
    }

    public static Server shown() {
        return SHOWN.get();
    }

    /** The first server connected to from this computer, an open one when there is one; or null. */
    public static Server first() {
        return ALL.stream().filter(one -> one.via() == null && one.open()).findFirst()
                .orElse(ALL.isEmpty() ? null : ALL.get(0));
    }

    public static List<Server> open() {
        return ALL.stream().filter(Server::open).toList();
    }

    public static Server of(ServerConnection connection) {
        if (connection == null) {
            return null;
        }
        for (Server server : ALL) {
            if (server.connection() == connection) {
                return server;
            }
        }
        return null;
    }

    /** The server a window belongs to, or null for a window of no server. */
    public static Server of(Window window) {
        return window == null ? null : (Server) window.getProperties().get(Server.class);
    }

    /** Marks the main window, the one that shows a server at a time. */
    public static void markMain(Stage stage) {
        stage.getProperties().put(MAIN, Boolean.TRUE);
    }

    public static boolean isMain(Window window) {
        return window != null && Boolean.TRUE.equals(window.getProperties().get(MAIN));
    }

    /**
     * Hands over the window showing this screen of this server once it shows: now when it is open, or the moment it
     * opens, as long as that is soon.
     */
    public static void whenWindow(Server server, String screen, Consumer<Stage> then) {
        Stage open = window(server, screen);
        if (open != null) {
            then.accept(open);
            return;
        }
        PLACING.computeIfAbsent(server, key -> new HashMap<>()).computeIfAbsent(screen, key -> new ArrayList<>())
                .add(new Pending(then, System.currentTimeMillis()));
    }

    /** The screen a window shows, such as "files", or null. */
    public static String screenOf(Window window) {
        return window == null ? null : (String) window.getProperties().get(SCREEN);
    }

    /** Starts a session on the server connected to from this computer; any other is forgotten. */
    public static Server direct(ServerConnection connection) {
        clear();
        Server server = connection.here() ? computer() : new Server(connection.target().host(), null, null, Server.State.OPEN);
        server.opened(connection);
        ALL.add(server);
        SHOWN.set(server);
        return server;
    }

    /**
     * Says which servers are saved on this computer. One line per server, whatever the accounts saved there; the
     * servers of the session take the accounts that are theirs, the others wait in {@link #saved()}.
     *
     * @param sessions the last used first
     */
    public static void saved(List<com.kubo.connection.SavedSession> sessions) {
        Map<String, List<com.kubo.connection.SavedSession>> byPlace = new LinkedHashMap<>();
        for (com.kubo.connection.SavedSession session : sessions) {
            byPlace.computeIfAbsent(place(session.host(), session.port()), key -> new ArrayList<>()).add(session);
        }
        for (Server server : ALL) {
            if (server.via() == null) {
                List<com.kubo.connection.SavedSession> mine = byPlace.remove(placeOf(server));
                server.save(mine == null ? List.of() : mine);
            }
        }
        List<Server> waiting = new ArrayList<>();
        byPlace.forEach((place, accounts) -> {
            Server known = SAVED.stream().filter(one -> placeOf(one).equals(place)).findFirst().orElse(null);
            Server server = known != null ? known : new Server(accounts.get(0).title(), null, null,
                    Server.State.KNOWN);
            server.save(accounts);
            waiting.add(server);
        });
        SAVED.stream().filter(one -> !waiting.contains(one)).forEach(Servers::dropLent);
        if (!SAVED.equals(waiting)) {
            SAVED.setAll(waiting);
        }
    }

    private static String place(String host, int port) {
        return host.toLowerCase(java.util.Locale.ROOT) + " " + port;
    }

    /** The server at an address, in the session or saved on this computer; or null. */
    public static Server at(String host) {
        return java.util.stream.Stream.concat(ALL.stream(), SAVED.stream()).filter(one -> host.equalsIgnoreCase(
                one.connection() != null ? one.connection().target().host() : one.link() != null ? one.link().host()
                : one.saved() != null ? one.saved().host() : "")).findFirst().orElse(null);
    }

    private static String placeOf(Server server) {
        if (server.computer()) {
            return "";
        }
        if (server.connection() != null) {
            return place(server.connection().target().host(), server.connection().target().port());
        }
        return server.saved() == null ? "" : place(server.saved().host(), server.saved().port());
    }

    /** Closes the connection lent to a server nobody will open with it. */
    private static void dropLent(Server server) {
        ServerConnection lent = server.lent();
        server.lend(null);
        if (lent != null) {
            Thread closing = new Thread(lent::close, "kubo-disconnect");
            closing.setDaemon(true);
            closing.start();
        }
    }

    /** Only for the previews: a session on a server of that name, as if connected to, with no connection. */
    public static Server forPreview(String name) {
        clear();
        Server server = new Server(name, null, null, Server.State.OPEN);
        ALL.add(server);
        SHOWN.set(server);
        return server;
    }

    /** Only for the previews: where the line to that server stands. */
    public static void lineForPreview(Server server, com.kubo.connection.ssh.LineState line) {
        server.lineForPreview(line);
    }

    /** Only for the previews: the same, saved on this computer. */
    public static Server forPreview(com.kubo.connection.SavedSession saved) {
        Server server = forPreview(saved.title());
        server.save(List.of(saved));
        return server;
    }

    /** A server found through a link of {@code via}: added, or kept as it is when already there. */
    public static Server known(Server via, Link link) {
        Objects.requireNonNull(via, "via");
        Objects.requireNonNull(link, "link");
        for (Server server : ALL) {
            if (server.via() == via && server.link() != null && server.link().name().equals(link.name())
                    && server.link().dir().equals(link.dir())) {
                server.relink(link);
                return server;
            }
        }
        Server server = new Server(link.name(), via, link, Server.State.KNOWN);
        int at = ALL.indexOf(via) + 1;
        while (at < ALL.size() && ALL.get(at).behind(via)) {
            at++;
        }
        ALL.add(at, server);
        return server;
    }

    /** Forgets the servers found through {@code via} whose link is gone, unless they are open. */
    public static void keepOnly(Server via, Collection<Link> links) {
        List<Server> gone = new ArrayList<>();
        for (Server server : ALL) {
            if (server.via() != via || server.open() || server.state() == Server.State.OPENING) {
                continue;
            }
            boolean still = links.stream().anyMatch(link -> link.name().equals(server.link().name())
                    && link.dir().equals(server.link().dir()));
            if (!still) {
                gone.add(server);
            }
        }
        gone.forEach(Servers::remove);
    }

    /**
     * Opens a server when it is not, then hands it over; a server that cannot be opened is never handed over.
     */
    public static void open(Server server, Consumer<Server> then) {
        if (server == null) {
            return;
        }
        if (server.open()) {
            then.accept(server);
            return;
        }
        WAITING.computeIfAbsent(server, key -> new ArrayList<>()).add(then);
        if (server.state() == Server.State.OPENING || opener == null
                || server.via() == null && server.saved() == null && !server.computer()) {
            return;
        }
        if (server.via() == null && !ALL.contains(server)) {
            SAVED.remove(server);
            ALL.add(server.computer() ? 0 : ALL.size(), server);
        }
        server.opening();
        opener.open(server);
    }

    /** Called by the opener when the opening was given up by the user: the server waits again, with no complaint. */
    public static void letGo(Server server) {
        WAITING.remove(server);
        server.closed();
        backToSaved(server);
    }

    /** A saved server leaves the session: it waits with the others, the last used first. */
    private static void backToSaved(Server server) {
        if (server.via() != null || !ALL.contains(server)) {
            return;
        }
        remove(server);
        if (server.saved() != null && !SAVED.contains(server)) {
            int at = 0;
            while (at < SAVED.size() && SAVED.get(at).saved().lastUsedMillis() > server.saved().lastUsedMillis()) {
                at++;
            }
            SAVED.add(at, server);
        }
    }

    /** Shows a server in the main window, opening it first when needed. */
    public static void show(Server server) {
        open(server, one -> {
            SHOWN.set(one);
            if (opener != null) {
                opener.front(one);
            }
        });
    }

    /** Asks which server to open beside the others: a saved one, a new one, or one an open server leads to. */
    public static void add() {
        if (opener != null) {
            opener.add();
        }
    }

    /**
     * Takes in a server that was just signed in to, beside the ones that are open, with nothing between them, and shows it. A saved one that
     * waited is that server; another account of one that is open is a server of its own.
     */
    public static Server join(ServerConnection connection, Consumer<Server> hold) {
        String place = place(connection.target().host(), connection.target().port());
        Server server = java.util.stream.Stream.concat(ALL.stream(), SAVED.stream()).filter(one -> one.via() == null && !one.computer()
                && !one.open() && placeOf(one).equals(place)).findFirst().orElse(null);
        if (server == null) {
            server = new Server(connection.target().host(), null, null, Server.State.OPENING);
        }
        dropLent(server);
        SAVED.remove(server);
        if (!ALL.contains(server)) {
            ALL.add(server);
        }
        server.accounts().stream().filter(one -> one.username().equals(connection.target().username())).findFirst().ifPresent(server::use);
        opened(server, connection, hold);
        show(server);
        return server;
    }

    /** Called by the opener once the server is reached. */
    public static void opened(Server server, ServerConnection connection) {
        opened(server, connection, null);
    }

    /**
     * Called by the opener once the server is reached: {@code hold} gives it its screen before anything that waited
     * for it is handed the server, so a screen asked for meanwhile opens.
     */
    public static void opened(Server server, ServerConnection connection, Consumer<Server> hold) {
        server.opened(connection);
        if (hold != null) {
            hold.accept(server);
        }
        List<Consumer<Server>> then = WAITING.remove(server);
        if (then != null) {
            then.forEach(one -> one.accept(server));
        }
    }

    /** Called by the opener when the server could not be reached. */
    public static void failed(Server server, String why, Server.Met met) {
        WAITING.remove(server);
        server.failed(why, met);
    }

    /**
     * Closes a server and every server reached through it, the furthest first. The last one connected to from this
     * computer ends the session.
     */
    public static void close(Server server) {
        if (server == null) {
            return;
        }
        List<Server> behind = ALL.stream().filter(one -> one.behind(server)).toList();
        for (int i = behind.size() - 1; i >= 0; i--) {
            Server one = behind.get(i);
            if (one.open() && opener != null) {
                opener.close(one);
            }
        }
        if (server.open() && opener != null) {
            opener.close(server);
        }
    }

    /** Called once a server's screens are closed: it goes back to known, or out of the list. */
    public static void closed(Server server) {
        WINDOWS.remove(server);
        PLACING.remove(server);
        WAITING.remove(server);
        server.closed();
        for (Server one : List.copyOf(ALL)) {
            if (one.behind(server) && !one.open()) {
                one.closed();
            }
        }
        if (server.via() == null) {
            if (!goesOn()) {
                clear();
                return;
            }
            // The others stay: what was reached through this one goes with it.
            List.copyOf(ALL).stream().filter(one -> one.behind(server)).forEach(Servers::remove);
            backToSaved(server);
        }
        if (SHOWN.get() == server || SHOWN.get() != null && !ALL.contains(SHOWN.get())) {
            SHOWN.set(server.via() != null && server.via().open() ? server.via() : first());
        }
    }

    /** True while a server connected to from this computer is open: the session goes on. */
    public static boolean goesOn() {
        return ALL.stream().anyMatch(one -> one.via() == null && one.open());
    }

    public static void clear() {
        ALL.forEach(Servers::dropLent);
        SAVED.forEach(Servers::dropLent);
        ALL.clear();
        SAVED.clear();
        WINDOWS.clear();
        PLACING.clear();
        WAITING.clear();
        computer = null;
        SHOWN.set(null);
    }

    private static void remove(Server server) {
        ALL.remove(server);
        WINDOWS.remove(server);
        PLACING.remove(server);
        WAITING.remove(server);
    }

    /** Ties a window to the server and screen it shows. */
    public static void bind(Stage stage, Server server, String screen) {
        if (stage == null || server == null) {
            return;
        }
        stage.getProperties().put(Server.class, server);
        com.kubo.privilege.RootSession.announce();
        if (screen != null) {
            stage.getProperties().put(SCREEN, screen);
            WINDOWS.computeIfAbsent(server, key -> new LinkedHashMap<>()).put(screen, stage);
            stage.showingProperty().addListener((observable, before, showing) -> {
                if (!showing) {
                    Map<String, Stage> windows = WINDOWS.get(server);
                    if (windows != null && windows.get(screen) == stage) {
                        windows.remove(screen);
                    }
                }
            });
            Map<String, List<Pending>> placing = PLACING.get(server);
            List<Pending> waiting = placing == null ? null : placing.remove(screen);
            if (waiting != null) {
                long now = System.currentTimeMillis();
                List<Consumer<Stage>> due = waiting.stream().filter(one -> now - one.at() < PLACING_MILLIS)
                        .map(Pending::then).toList();
                if (!due.isEmpty()) {
                    afterShown(stage, () -> due.forEach(one -> one.accept(stage)));
                }
            }
        }
    }

    /** Runs once the window is on screen, after what showing it does itself, such as filling the screen. */
    private static void afterShown(Stage stage, Runnable then) {
        if (stage.isShowing()) {
            javafx.application.Platform.runLater(then);
            return;
        }
        javafx.beans.value.ChangeListener<Boolean>[] once = new javafx.beans.value.ChangeListener[1];
        once[0] = (observable, before, showing) -> {
            if (showing) {
                stage.showingProperty().removeListener(once[0]);
                javafx.application.Platform.runLater(then);
            }
        };
        stage.showingProperty().addListener(once[0]);
    }

    /** The window showing this screen of this server, or null. */
    public static Stage window(Server server, String screen) {
        Map<String, Stage> windows = WINDOWS.get(server);
        Stage stage = windows == null ? null : windows.get(screen);
        return stage != null && stage.isShowing() ? stage : null;
    }
}
