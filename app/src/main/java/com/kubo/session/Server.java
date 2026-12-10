package com.kubo.session;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.links.Link;
import com.kubo.privilege.RootSession;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * One server of the session: the one connected to from this computer, or one reached through it by a link. A
 * server found through a link is known before it is open; it opens through the server it was found on.
 */
public final class Server {

    /** Where the server stands in this session. */
    public enum State {
        /** Found through a link, not opened yet. */
        KNOWN,
        /** Being reached. */
        OPENING,
        /** Open: its screens can be shown. */
        OPEN,
        /** Could not be reached, or was lost; {@link #problem()} says why. */
        FAILED
    }

    private final javafx.beans.property.ReadOnlyStringWrapper name;
    private final Server via;
    /** Read again with the links of the server it goes out of: its rights can change while it is open. */
    private final ReadOnlyObjectWrapper<Link> link;
    private final ReadOnlyObjectWrapper<State> state;
    private final ReadOnlyObjectWrapper<RootSession> root = new ReadOnlyObjectWrapper<>();
    /** What this server knows of Kubo's links, once read while it is open. */
    private final ReadOnlyObjectWrapper<com.kubo.links.Links> links = new ReadOnlyObjectWrapper<>();
    private volatile SshConnection connection;
    private volatile CommandService commands;
    private volatile String problem = "";
    private Consumer<String> screens = screen -> { };
    private Consumer<Consumer<String>> linkReader = done -> done.accept(null);

    Server(String name, Server via, Link link, State state) {
        this.name = new javafx.beans.property.ReadOnlyStringWrapper(Objects.requireNonNull(name, "name"));
        this.via = via;
        this.link = new ReadOnlyObjectWrapper<>(link);
        this.state = new ReadOnlyObjectWrapper<>(state);
    }

    /** What to call it: its host name, or the link's name. */
    public String name() {
        return name.get();
    }

    public javafx.beans.property.ReadOnlyStringProperty nameProperty() {
        return name.getReadOnlyProperty();
    }

    /** Names the server by what it says it is, once read: only the one connected to from this computer. */
    public void named(String hostname) {
        if (link.get() == null && hostname != null && !hostname.isBlank()) {
            name.set(hostname);
        }
    }

    /** The server it is reached through, or null for the one connected to from this computer. */
    public Server via() {
        return via;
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

    public SshConnection connection() {
        return connection;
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

    void opened(SshConnection connection) {
        this.connection = connection;
        this.problem = "";
        state.set(State.OPEN);
    }

    void opening() {
        problem = "";
        state.set(State.OPENING);
    }

    void failed(String why) {
        connection = null;
        commands = null;
        root.set(null);
        links.set(null);
        problem = why == null ? "" : why;
        state.set(State.FAILED);
    }

    void closed() {
        connection = null;
        commands = null;
        root.set(null);
        links.set(null);
        screens = screen -> { };
        linkReader = done -> done.accept(null);
        state.set(link.get() == null ? State.FAILED : State.KNOWN);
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
