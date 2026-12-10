package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.session.Server;
import com.kubo.session.Servers;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.collections.ListChangeListener;
import javafx.collections.MapChangeListener;
import javafx.collections.WeakListChangeListener;
import javafx.collections.WeakMapChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The servers of the session in a window's title bar, the way tmux lists its windows: the one this window shows
 * lit, the others beside it. In the main window a server is shown by clicking it. A window that holds every server,
 * such as Files, shows the clicked one inside itself. In another screen's window, the same screen of another server
 * takes this one's place. Nothing is ever split in two.
 */
public final class ServerChips extends HBox {

    /** A window that shows every server inside itself sets this on its stage: a chip hands it the server. */
    public static final String INSIDE = "kubo.inside";

    private final Stage stage;
    private final InvalidationListener redraw = observable -> draw();
    private final WeakInvalidationListener weakRedraw = new WeakInvalidationListener(redraw);
    private final ListChangeListener<Server> listChanged = change -> {
        watchServers();
        draw();
    };
    private final MapChangeListener<Object, Object> propertiesChanged = change -> {
        if (change.getKey() == Server.class || "kubo.screen".equals(change.getKey())
                || "kubo.main".equals(change.getKey())) {
            draw();
        }
    };
    private final List<Server> watched = new ArrayList<>();

    public ServerChips(Stage stage) {
        super(4);
        this.stage = stage;
        getStyleClass().add("server-chips");
        setAlignment(Pos.CENTER_LEFT);
        setMinWidth(Region.USE_PREF_SIZE);
        Servers.all().addListener(new WeakListChangeListener<>(listChanged));
        stage.getProperties().addListener(new WeakMapChangeListener<>(propertiesChanged));
        watchServers();
        draw();
    }

    /** Each server's name and state redraw the chips. */
    private void watchServers() {
        for (Server server : watched) {
            server.stateProperty().removeListener(weakRedraw);
            server.nameProperty().removeListener(weakRedraw);
        }
        watched.clear();
        for (Server server : Servers.all()) {
            server.stateProperty().addListener(weakRedraw);
            server.nameProperty().addListener(weakRedraw);
            watched.add(server);
        }
    }

    private void draw() {
        getChildren().clear();
        Server here = Servers.of(stage);
        boolean main = Servers.isMain(stage);
        String screen = Servers.screenOf(stage);
        List<Server> all = List.copyOf(Servers.all());
        boolean shown = here != null && all.contains(here) && (main ? !all.isEmpty() : screen != null && all.size() > 1);
        setVisible(shown);
        setManaged(shown);
        if (!shown) {
            return;
        }
        Label bar = new Label("│");
        bar.getStyleClass().add("server-chips-bar");
        getChildren().add(bar);
        for (Server server : all) {
            getChildren().add(chip(server, server == here, main, screen));
        }
        if (main) {
            Button add = new Button("+");
            add.getStyleClass().addAll("server-chip", "server-chip-add");
            add.setFocusTraversable(false);
            add.setOnAction(event -> {
                Server shownServer = Servers.shown();
                if (shownServer != null) {
                    shownServer.openScreen("link");
                }
            });
            Tips.later(add, t("link a server"));
            getChildren().add(add);
        }
    }

    private Button chip(Server server, boolean current, boolean main, String screen) {
        Server.State state = server.state();
        String text = server.name() + (state == Server.State.OPENING ? " …" : "");
        Button chip = new Button(text);
        chip.getStyleClass().add("server-chip");
        chip.setFocusTraversable(false);
        chip.setMnemonicParsing(false);
        if (current) {
            chip.getStyleClass().add("server-chip-current");
        } else if (state == Server.State.FAILED) {
            chip.getStyleClass().add("server-chip-failed");
        } else if (state != Server.State.OPEN) {
            chip.getStyleClass().add("server-chip-closed");
        }
        List<String> said = new ArrayList<>();
        if (server.via() != null) {
            said.add(t("via {0}", server.via().name()));
        }
        if (server.access() != null) {
            said.add(com.kubo.i18n.Words.context("access", server.access().word()));
        }
        said.add(switch (state) {
            case OPEN -> com.kubo.i18n.Words.context("state", "open");
            case OPENING -> t("opening");
            case KNOWN -> t("not open");
            case FAILED -> server.problem().isBlank() ? t("unreachable") : server.problem();
        });
        Tips.later(chip, String.join("  ·  ", said));
        chip.setOnAction(event -> {
            if (current) {
                return;
            }
            if (main) {
                Servers.show(server);
            } else if (stage.getProperties().get(INSIDE) instanceof Consumer<?> inside) {
                @SuppressWarnings("unchecked")
                Consumer<Server> show = (Consumer<Server>) inside;
                show.accept(server);
            } else {
                switchTo(server, screen);
            }
        });
        return chip;
    }

    /** Opens the same screen of another server where this window stands, and brings it forward. */
    private void switchTo(Server server, String screen) {
        Rectangle2D from = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        boolean wide = KuboWindow.isExpanded(stage);
        Servers.open(server, opened -> {
            Servers.whenWindow(opened, screen, target -> {
                if (target == stage) {
                    return;
                }
                if (wide) {
                    KuboWindow.maximize(target);
                } else {
                    KuboWindow.placeAt(target, from);
                }
                target.toFront();
                target.requestFocus();
            });
            opened.openScreen(screen);
        });
    }
}
