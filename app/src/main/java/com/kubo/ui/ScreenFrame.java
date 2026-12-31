package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The frame every screen in the apps style shares: the bar with the wordmark, the screen's name and who is
 * connected; a row of tabs and actions with the pulse and a tally on the right; the tiles in the middle; the status
 * line at the bottom; and cards over all of it.
 *
 * <p>A screen fills it rather than rebuilding it, so every screen reads the same way and a fix here reaches all
 * of them.
 */
public class ScreenFrame extends StackPane {

    /** The screen's name, or everything its window holds when there is more than this screen. */
    private final HBox names = new HBox();
    private final Label who = new Label();
    private final HBox rootSlot = new HBox();
    private final HBox left = new HBox(18);
    private final Pulse working = new Pulse();
    private final Label tally = new Label();
    private final StackPane body = new StackPane();
    private final Label statusMode = new Label();
    private final Label statusMessage = new Label();
    private final HBox statusFacts = new HBox(14);
    private final Button software = new Button(t("tools"));
    private StackPane overlay;
    private StackPane topOverlay;
    private int busy;
    private Runnable dropRoot = () -> { };
    private Journal journal;
    private final String window;
    private boolean unread;

    /**
     * @param window what the bar calls the screen: "databases"
     */
    public ScreenFrame(String window) {
        this.window = window;
        getStyleClass().add("scope-view");
        Label name = new Label(window);
        name.getStyleClass().add("term-window");
        names.getChildren().setAll(name);
        names.setAlignment(Pos.CENTER_LEFT);
        names.setMinWidth(Region.USE_PREF_SIZE);
        who.getStyleClass().add("term-window-quiet");
        who.setMinWidth(0);
        software.setGraphic(Glyph.of(Glyph.Kind.DOWNLOAD, 13, KuboCard.CYAN));
        software.getStyleClass().add("head-button");
        software.setFocusTraversable(false);
        Tooltip.install(software, new Tooltip("software"));
        software.setVisible(false);
        software.setManaged(false);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HeadBar bar = new HeadBar(ScreenSigns.of(window), names, who, software, rootSlot);

        left.setAlignment(Pos.CENTER_LEFT);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        working.setRunning(false);
        working.getStyleClass().add("frame-working");
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox actions = new HBox(18, left, gap, working, tally);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.getStyleClass().addAll("home-nav", "redis-actions");

        body.setMinSize(0, 0);
        VBox.setVgrow(body, Priority.ALWAYS);

        statusMode.setText(window);
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        statusFacts.setAlignment(Pos.CENTER_RIGHT);
        FootBar status = new FootBar(statusMode, statusMessage, statusFacts);

        VBox page = new VBox(bar, actions, body, status);
        page.getStyleClass().add("scope-view");
        getChildren().add(page);
    }

    // The bar

    /** Puts what the window holds where the screen's name stands: see {@link Doors}. */
    public void setDoors(Node row) {
        names.getChildren().setAll(row);
    }

    /** What follows the screen's name in the bar: who is connected, what was found. */
    public void setWho(String text) {
        who.setText(text == null ? "" : text);
    }

    /** Shows the download icon in the bar, which opens the download page. */
    public void setSoftware(Runnable open) {
        software.setOnAction(event -> open.run());
        software.setVisible(open != null);
        software.setManaged(open != null);
    }

    /** A small button that asks for root the way the one in the bar does, for a state that needs it. */
    public Button askRoot() {
        return KuboCard.small("root", () -> rootSlot.getChildren().stream()
                .filter(RootButton.class::isInstance).map(RootButton.class::cast).findFirst()
                .ifPresent(RootButton::fire));
    }

    /** Puts the root button in the bar. */
    public void setRootSession(RootSession session, BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify,
                               Runnable onChange) {
        if (session == null) {
            return;
        }
        rootSlot.getChildren().setAll(new RootButton(session, verify, this::showOverlay, this::hideOverlay));
        if (onChange != null) {
            javafx.beans.value.ChangeListener<Boolean> listener = (observable, before, now) -> onChange.run();
            session.elevatedProperty().addListener(listener);
            dropRoot = () -> session.elevatedProperty().removeListener(listener);
        }
    }

    /** Lets go of what the frame listens to; call when the window closes. */
    public void dispose() {
        dropRoot.run();
        if (journal != null) {
            journal.close();
        }
    }

    /**
     * Lays the journal over the screen until its first reading is in: call before the first read starts.
     *
     * @param who    user@host
     * @param words  what each of the screen's commands asks, in a few words, or null for one not worth a line
     */
    public void openJournal(com.kubo.command.CommandService commands, com.kubo.command.CommandService.Origin origin,
                            String who, java.util.function.Function<String, String> words) {
        if (journal == null) {
            journal = new Journal(words);
            // Over the page, under any card.
            getChildren().add(1, journal);
        }
        journal.opening(commands, who, origin);
    }

    /** The first reading failed: the journal's last line says why. */
    public void troubled(String why) {
        if (journal != null) {
            journal.trouble(why);
        }
    }

    /** Only for the previews: the journal part way through the first reading. */
    public void journalForPreview(String who, java.util.function.Function<String, String> words,
                                  java.util.List<com.kubo.command.CommandEntry> answered) {
        if (journal == null) {
            journal = new Journal(words);
            getChildren().add(1, journal);
        }
        journal.showForPreview("reading", who, answered);
    }

    // The row of actions

    /** Adds tabs and buttons to the left of the row, in order. */
    public void addActions(Node... nodes) {
        left.getChildren().addAll(nodes);
    }

    /** Replaces everything on the left of the row. */
    public void setActions(Node... nodes) {
        left.getChildren().setAll(nodes);
    }

    /** A thin upright line between groups of actions. */
    public static Region separator() {
        Region rule = new Region();
        rule.getStyleClass().add("rail-separator");
        rule.setMinSize(1, 16);
        rule.setMaxSize(1, 16);
        return rule;
    }

    /** A quiet button for the row: a tab or an action. */
    public static Button action(String text, Runnable run) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        button.setOnAction(event -> run.run());
        return button;
    }

    /** Lights one tab of a group and puts the others out. */
    public static void light(Button on, Button... group) {
        for (Button tab : group) {
            tab.getStyleClass().remove("tab-on");
        }
        if (on != null) {
            on.getStyleClass().add("tab-on");
        }
    }

    public void setTally(String text) {
        tally.setText(text == null ? "" : text);
    }

    // The middle

    public void setBody(Node node) {
        body.getChildren().setAll(node);
    }

    // Working and saying

    /** Says a round trip has started: the pulse runs with these words until every one has ended. */
    public void begin(String doing) {
        busy++;
        working.setText(doing);
        working.setRunning(true);
    }

    public void end() {
        busy = Math.max(0, busy - 1);
        if (busy == 0) {
            working.setRunning(false);
            if (journal != null) {
                journal.idle(() -> busy == 0);
            }
        }
    }

    public boolean busy() {
        return busy > 0;
    }

    /**
     * The last reading got no answer, and why. What was read before stays on screen, and the tag of the bottom line
     * says so until a reading answers.
     */
    public void unread(String why) {
        unread = true;
        notice(why, true);
    }

    /** A reading answered: the tag is the screen's name again, and why the last one did not goes with it. */
    public void answered() {
        if (unread) {
            unread = false;
            notice("", false);
        }
    }

    /** The bottom line: what happened last, kept until the next thing does. */
    public void notice(String text, boolean error) {
        statusMessage.setText(text == null ? "" : text);
        statusMode.setText(unread ? com.kubo.i18n.Words.t("not read") : window);
        statusMode.getStyleClass().setAll("label", "status-mode",
                error || unread ? "status-mode-error" : "status-mode-ok");
        if (error) {
            troubled(text);
        }
    }

    /** The facts on the right of the bottom line. */
    public void setFacts(String... facts) {
        statusFacts.getChildren().clear();
        for (String fact : facts) {
            if (fact != null && !fact.isBlank()) {
                Label label = new Label(fact);
                label.getStyleClass().add("status-fact");
                statusFacts.getChildren().add(label);
            }
        }
    }

    // Cards over the screen

    /** Whether a card stands over the screen. */
    public boolean covered() {
        return overlay != null || topOverlay != null;
    }

    public void showOverlay(Region card) {
        hideOverlay();
        overlay = layer(card);
        getChildren().add(overlay);
    }

    public void hideOverlay() {
        hideTop();
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    /** A second card over the first, such as a folder picker over a form. */
    public void showOnTop(Region card) {
        hideTop();
        topOverlay = layer(card);
        getChildren().add(topOverlay);
    }

    public void hideTop() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    private static StackPane layer(Region card) {
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        StackPane layer = new StackPane(scrim, card);
        layer.setMinSize(0, 0);
        // The veil goes to the edges, the card stays away from them.
        StackPane.setMargin(card, new Insets(24));
        return layer;
    }
}
