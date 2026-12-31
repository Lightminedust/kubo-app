package com.kubo.session;

import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.LineState;
import com.kubo.links.Link;
import com.kubo.privilege.RootSession;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * One server of the session: one connected to from this computer, or one reached through another by a link. A
 * server found through a link is known before it is open and opens through the server it was found on; a saved one is
 * known too, and opens from this computer.
 */
public final class Server {

    /** Where the server stands in this session. */
    public enum State {
        /** Found through a link or saved on this computer, not opened yet. */
        KNOWN,
        /** Being reached. */
        OPENING,
        /** Open: its screens can be shown. */
        OPEN,
        /** Could not be reached, or was lost; {@link #problem()} says why. */
        FAILED
    }

    /** What an opening that failed met on its way. */
    public enum Met {
        /** It never left: what leads there is not open. */
        NOTHING,
        /** Nobody answered. */
        SILENCE,
        /** A machine that takes no connection there. */
        REFUSAL,
        /** A server that asks for something first: a password, a key, a look at its own key. */
        QUESTION
    }

    private final javafx.beans.property.ReadOnlyStringWrapper name;
    private final Server via;
    /** Whether it is the computer Kubo runs on. */
    private final boolean computer;
    /** Read again with the links of the server it goes out of: its rights can change while it is open. */
    private final ReadOnlyObjectWrapper<Link> link;
    private final ReadOnlyObjectWrapper<State> state;
    private final ReadOnlyObjectWrapper<RootSession> root = new ReadOnlyObjectWrapper<>();
    /** What this server knows of Kubo's links, once read while it is open. */
    private final ReadOnlyObjectWrapper<com.kubo.links.Links> links = new ReadOnlyObjectWrapper<>();
    /** How to reach it from this computer: one per account saved for it, the last used first. */
    private java.util.List<com.kubo.connection.SavedSession> saved = java.util.List.of();
    /** A connection already open to it that no screen holds yet, taken by the next opening. */
    private ServerConnection standby;
    /** Where the line to it stands, while it is open. */
    private final ReadOnlyObjectWrapper<LineState> line = new ReadOnlyObjectWrapper<>();
    private Runnable unfollow = () -> { };
    private volatile ServerConnection connection;
    private volatile CommandService commands;
    private volatile String problem = "";
    private volatile Met met = Met.NOTHING;
    private Consumer<String> screens = screen -> { };
    private Consumer<Consumer<String>> linkReader = done -> done.accept(null);

    Server(String name, Server via, Link link, State state) {
        this(name, via, link, state, false);
    }

    private Server(String name, Server via, Link link, State state, boolean computer) {
        this.computer = computer;
        this.name = new javafx.beans.property.ReadOnlyStringWrapper(Objects.requireNonNull(name, "name"));
        this.via = via;
        this.link = new ReadOnlyObjectWrapper<>(link);
        this.state = new ReadOnlyObjectWrapper<>(state);
    }

    /** The computer Kubo runs on: always known, and opened without signing in. */
    static Server computer(String name) {
        return new Server(name, null, null, State.KNOWN, true);
    }

    /** Whether it is the computer Kubo runs on. */
    public boolean computer() {
        return computer;
    }

    /** What to call it: its host name, or the link's name. */
    public String name() {
        return name.get();
    }

    public javafx.beans.property.ReadOnlyStringProperty nameProperty() {
        return name.getReadOnlyProperty();
    }

    /** Names the server by what it says it is, once read: only one connected to from this computer. */
    public void named(String hostname) {
        if (link.get() == null && !computer && hostname != null && !hostname.isBlank()) {
            name.set(hostname);
        }
    }

    /** The server it is reached through, or null for one connected to from this computer. */
    public Server via() {
        return via;
    }

    /** The way it was saved on this computer, the last account used; null when it is not saved. */
    public com.kubo.connection.SavedSession saved() {
        return saved.isEmpty() ? null : saved.get(0);
    }

    /** Every account saved for it, the one it opens with first. */
    public java.util.List<com.kubo.connection.SavedSession> accounts() {
        return saved;
    }

    void save(java.util.List<com.kubo.connection.SavedSession> accounts) {
        saved = java.util.List.copyOf(accounts);
        if (link.get() == null && connection == null && !saved.isEmpty()) {
            name.set(saved.get(0).title());
        }
    }

    /** Opens as this one of its accounts from now on. */
    public void use(com.kubo.connection.SavedSession account) {
        if (saved.contains(account) && !open()) {
            java.util.List<com.kubo.connection.SavedSession> order = new java.util.ArrayList<>(saved);
            order.remove(account);
            order.add(0, account);
            saved = java.util.List.copyOf(order);
        }
    }

    /** Lends a connection already open to it: the next opening takes it instead of making another. */
    public void lend(ServerConnection open) {
        standby = open;
    }

    /** The connection lent, still open or not; it stays lent. */
    public ServerConnection lent() {
        return standby;
    }

    /** Takes the connection lent, or null when there is none that still answers. */
    public ServerConnection takeLent() {
        ServerConnection taken = standby;
        standby = null;
        return taken != null && taken.isConnected() ? taken : null;
    }

    /** The link it is reached with, or null for the one connected to from this computer. */
    public Link link() {
        return link.get();
    }

    public ReadOnlyObjectProperty<Link> linkProperty() {
        return link.getReadOnlyProperty();
    }

    /** The same link as read again over there, its rights perhaps changed: on the JavaFX thread. */
    void relink(Link read) {
        if (link.get() != null && read != null && !read.equals(link.get())) {
            link.set(read);
        }
    }

    public ReadOnlyObjectProperty<State> stateProperty() {
        return state.getReadOnlyProperty();
    }

    public State state() {
        return state.get();
    }

    public boolean open() {
        return state.get() == State.OPEN && connection != null;
    }

    /** This server's root state, null until it is known. */
    public ReadOnlyObjectProperty<RootSession> rootProperty() {
        return root.getReadOnlyProperty();
    }

    public RootSession root() {
        return root.get();
    }

    public ServerConnection connection() {
        return connection;
    }

    /** Where the line to it stands, told on the JavaFX thread; null while it is not open. */
    public ReadOnlyObjectProperty<LineState> lineProperty() {
        return line.getReadOnlyProperty();
    }

    public LineState line() {
        return line.get();
    }

    private void followLine(ServerConnection open) {
        unfollow.run();
        unfollow = open == null ? () -> { } : open.onState(now -> javafx.application.Platform.runLater(() -> {
            if (connection == open) {
                line.set(now);
            }
        }));
        line.set(open == null ? null : open.state());
    }

    /** Only for the previews: a line that stands there. */
    void lineForPreview(LineState state) {
        line.set(state);
    }

    public CommandService commands() {
        return commands;
    }

    /** The links going out of this server and the accounts coming in, as last read; null until read. */
    public ReadOnlyObjectProperty<com.kubo.links.Links> linksProperty() {
        return links.getReadOnlyProperty();
    }

    public com.kubo.links.Links links() {
        return links.get();
    }

    /** Keeps what was read of this server's links: on the JavaFX thread. */
    public void setLinks(com.kubo.links.Links read) {
        links.set(read);
    }

    /** What the link it is reached with may do there, or null for the one connected to from this computer. */
    public com.kubo.links.Access access() {
        Link now = link.get();
        return now == null ? null : now.access();
    }

    /** Why it could not be reached; empty otherwise. */
    public String problem() {
        return problem;
    }

    /** What the opening that failed met. */
    public Met met() {
        return met;
    }

    /** Opens one of its screens by name: "files", "docker"… Nothing happens while it is not open. */
    public void openScreen(String screen) {
        if (open()) {
            screens.accept(screen);
        }
    }

    /** Reads this server's links again, once it is open: after one was made, changed or removed. */
    public void readLinks() {
        readLinks(null);
    }

    /**
     * Reads this server's links again.
     *
     * @param done told on the JavaFX thread once the reading is over: null when the links were read, else why not
     */
    public void readLinks(Consumer<String> done) {
        Consumer<String> told = done == null ? problem -> { } : done;
        if (!open()) {
            told.accept(com.kubo.i18n.Words.t("{0} is not open", name()));
            return;
        }
        linkReader.accept(told);
    }

    /**
     * Says how to read this server's links again: its screen does it, and tells the waiting callback once over.
     */
    public void setLinkReader(Consumer<Consumer<String>> reader) {
        linkReader = reader == null ? done -> done.accept(null) : reader;
    }

    /** True when this server goes through {@code other}, directly or further down the chain. */
    public boolean behind(Server other) {
        for (Server step = via; step != null; step = step.via) {
            if (step == other) {
                return true;
            }
        }
        return false;
    }

    // Set by the screen that holds the server, on the JavaFX thread.

    void opened(ServerConnection connection) {
        this.connection = connection;
        this.problem = "";
        followLine(connection);
        state.set(State.OPEN);
    }

    void opening() {
        problem = "";
        state.set(State.OPENING);
    }

    void failed(String why, Met met) {
        connection = null;
        followLine(null);
        commands = null;
        root.set(null);
        links.set(null);
        problem = why == null ? "" : why;
        this.met = met;
        state.set(State.FAILED);
    }

    void closed() {
        connection = null;
        followLine(null);
        commands = null;
        root.set(null);
        links.set(null);
        screens = screen -> { };
        linkReader = done -> done.accept(null);
        problem = "";
        state.set(link.get() == null && saved.isEmpty() && !computer ? State.FAILED : State.KNOWN);
    }

    /** Gives the server what its screen made for it: its journal, its root state, its screens. */
    public void hold(CommandService commands, RootSession root, Consumer<String> screens) {
        this.commands = commands;
        this.root.set(root);
        this.screens = screens == null ? screen -> { } : screens;
        RootSession.announce();
    }

    @Override
    public String toString() {
        return name() + (via == null ? "" : " via " + via.name());
    }
}
