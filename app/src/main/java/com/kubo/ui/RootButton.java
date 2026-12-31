package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.WeakChangeListener;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The button that asks to become root. It is the only way root is ever switched on: Kubo never elevates on its own.
 *
 * <p>Once root is in force the button says so, and clicking it again offers to leave root mode, which forgets the
 * sudo password at once.
 */
public final class RootButton extends Button {

    private final RootSession session;
    private final BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify;
    private final Consumer<Region> showCard;
    private final Runnable hideCard;
    /** Held by the button and not by the session, which outlives the windows that show one. */
    private final ChangeListener<Object> turned = (observable, before, now) -> update();

    /**
     * @param verify   runs a command on the server and hands back its success on the UI thread
     * @param showCard puts a card over the screen; {@code hideCard} takes it away again
     */
    public RootButton(RootSession session, BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify,
                      Consumer<Region> showCard, Runnable hideCard) {
        this.session = session;
        this.verify = verify;
        this.showCard = showCard;
        this.hideCard = hideCard;
        getStyleClass().add("root-button");
        setFocusTraversable(false);
        setMinWidth(Region.USE_PREF_SIZE);
        setOnAction(event -> clicked());
        if (session != null) {
            WeakChangeListener<Object> weak = new WeakChangeListener<>(turned);
            session.elevatedProperty().addListener(weak);
            session.refusedProperty().addListener(weak);
            session.accessProperty().addListener(weak);
        }
        update();
    }

    private void update() {
        boolean elevated = session != null && session.isElevated();
        boolean possible = session != null && session.isPossible();
        boolean unread = session != null && session.access() == com.kubo.privilege.RootAccess.UNKNOWN;
        setText(elevated ? t("root on") : possible ? t("become root") : unread ? t("{0} not read", "root") : t("no root"));
        setGraphic(Glyph.of(elevated ? Glyph.Kind.SHIELD_CHECK : Glyph.Kind.SHIELD, 13, elevated ? javafx.scene.paint.Color.web("#08080d")
                : possible ? MapSigns.DIM : MapSigns.MUTED));
        setGraphicTextGap(7);
        getStyleClass().remove("root-button-active");
        if (elevated) {
            getStyleClass().add("root-button-active");
        }
        setDisable(session == null);
        setTooltip(new javafx.scene.control.Tooltip(session == null ? ""
                : elevated ? t("leave root")
                : session.isPossible() ? t("become root")
                : unread ? session.unavailableReason()
                : t("this account cannot become root")));
    }

    private void clicked() {
        if (session == null) {
            return;
        }
        if (!session.isPossible()) {
            // Why there is no root, rather than a button that does nothing.
            showCard.accept(note(session.access() == com.kubo.privilege.RootAccess.UNKNOWN ? t("not read")
                    : t("no root"), session.unavailableReason()));
            return;
        }
        if (session.isElevated()) {
            showCard.accept(new PromptCard("root", t("leave root"),
                    t("type {0} to go ahead", t("LEAVE")),
                    t("LEAVE"), t("leave root"), false, (typed, done) -> {
                if (!typed.strip().equalsIgnoreCase(t("LEAVE"))) {
                    done.accept(t("type {0} to go ahead", t("LEAVE")));
                    return;
                }
                session.drop();
                update();
                hideCard.run();
            }, hideCard));
            return;
        }
        // Already root, or sudo without a password: nothing to ask, just say so.
        if (!session.needsPassword()) {
            session.refresh();
            update();
            showCard.accept(note(t("already root"),
                    session.access() == com.kubo.privilege.RootAccess.ROOT
                            ? t("connected as root")
                            : t("sudo without a password")));
            return;
        }
        showCard.accept(new com.kubo.ui.docker.SudoPrompt(session.privilege(), verify,
                () -> {
                    session.refresh();
                    update();
                    hideCard.run();
                },
                hideCard));
    }

    private Region note(String title, String text) {
        Label heading = new Label(title);
        heading.getStyleClass().add("card-title");
        Label body = new Label(text);
        body.getStyleClass().add("card-note");
        body.setWrapText(true);
        body.setMaxWidth(420);
        body.setMinHeight(Region.USE_PREF_SIZE);
        Button close = new Button(t("close"));
        close.getStyleClass().add("ghost-button");
        close.setOnAction(event -> hideCard.run());
        javafx.scene.layout.VBox card = new javafx.scene.layout.VBox(12,
                label("root", "series"), heading, body, close);
        card.getStyleClass().addAll("float-card", "redis-prompt-card");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        card.setPadding(new javafx.geometry.Insets(24, 28, 24, 26));
        Platform.runLater(close::requestFocus);
        return card;
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    /**
     * Verification that runs nothing, for screens with no connection of their own (previews).
     */
    public static BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> noVerification() {
        return (command, done) -> done.accept(null);
    }

    /**
     * Turns a blocking check into the callback shape this button needs.
     */
    public static BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verifyWith(
            java.util.concurrent.Executor worker, java.util.function.Function<Privilege.Command, CommandEntry> run) {
        return (command, done) -> worker.execute(() -> {
            CommandEntry entry = run.apply(command);
            Platform.runLater(() -> done.accept(entry));
        });
    }
}
