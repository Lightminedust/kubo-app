package com.kubo.ui.connection;

import com.kubo.connection.SavedSession;
import com.kubo.connection.SavedSession.Auth;
import com.kubo.connection.SessionStore;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshConnectionException;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.ui.StatusLine;
import com.kubo.ui.Tile;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.FileChooser;
import javafx.util.Duration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * First screen: choose a server, authenticate with a password or a private key, confirm the host key.
 *
 * <p>On the left the connection itself, drawn: this computer, the server, and the steps between them as the
 * attempt goes through them; under it the form. On the right the saved sessions, and what Kubo is.
 */
public final class ConnectionView extends StackPane {

    private enum Tone {
        NEUTRAL,
        PENDING,
        OK,
        ERROR
    }

    private static final Color DOT_IDLE = Color.web("#6e6e7d");
    private static final Color DOT_BUSY = Color.web("#e75879");
    private static final Color DOT_LIVE = Color.web("#35e0a1");
    private static final Color DOT_ALERT = Color.web("#ff2d55");
    private static String ready() {
        return t("type an address, or pick a saved session");
    }

    private final ConnectionLink link = new ConnectionLink();
    private final StudioPanel studio = new StudioPanel();
    private final StatusLine statusLine = new StatusLine();
    private Tile savedTile;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-ssh");
        thread.setDaemon(true);
        return thread;
    });

    private final Circle stateDot = new Circle(3.5, DOT_IDLE);
    private final Label portLabel = label("port —", "series");
    private final Label tally = label("", "home-muted");

    private final ToggleGroup modeGroup = new ToggleGroup();
    private final ToggleButton passwordMode = chipToggle(t("password"));
    private final ToggleButton keyMode = chipToggle(t("key file"));
    private final TextField targetField = new TextField();
    /** The server this one is reached through, as ssh -J takes it: empty to go straight. */
    private final TextField jumpField = new TextField();
    /** The hosts of ~/.ssh/config, read once when the screen opens. */
    private final java.util.function.Supplier<List<com.kubo.connection.SshConfig.Host>> configHosts;
    private List<com.kubo.connection.SshConfig.Host> configCache;
    private final PasswordField passwordField = new PasswordField();
    private final TextField keyFileField = new TextField();
    private final Button browseButton = action(t("browse"));
    private final PasswordField passphraseField = new PasswordField();
    private final VBox passwordGroup;
    private final VBox keyGroup;
    private final VBox form;
    private final Button connectButton = new Button(t("connect"));
    private final Button cancelButton = action(t("cancel"));
    private final Label statusLabel = label("", "card-problem");

    private final Label hostKeyHost = label("", "fetch-host");
    /** Shown when a server's key changed: the server, and the one way past it, for a server reinstalled. */
    private final Label changedHost = label("", "fetch-host");
    private VBox changedKeyCard;
    /** The server whose key changed, as the trusted keys name it. */
    private String changedKnownName = "";
    /** Set while the saved servers wait for Windows to open their key, so the wait is asked for once. */
    private boolean waitingForSeal;
    private final Label hostKeyAlgorithm = label("", "home-muted");
    private final TextField hostKeyFingerprint = new TextField();
    private final VBox hostKeyCard;

    private final SessionStore store;
    private final com.kubo.keys.KeyRing ring;
    private StackPane keysOverlay;
    private final Button mineButton = action(t("mine"));
    private final VBox sessionList = new VBox(2);
    private final ToggleButton saveToggle = chipToggle(t("save this session"));
    private final ToggleButton rememberToggle = chipToggle(t("remember the password"));
    private final Label rememberNote = label("", "home-muted");
    private final List<Button> sessionActions = new ArrayList<>();
    private Button connectingSessionButton;
    private SavedSession selectedSession;
    private boolean filling;

    private CompletableFuture<Boolean> hostKeyDecision;
    private volatile long promptNanos;
    private boolean busy;
    private SshConnection connection;
    private Consumer<SshConnection> onConnected;
    // Set when the view closes: a connection finishing afterwards is closed at once instead of being handed over.
    private volatile boolean closed;
    private long attempt;

    /**
     * Receives the open connection once the "connected" state has been shown; the receiver then owns it.
     */
    public void setOnConnected(Consumer<SshConnection> onConnected) {
        this.onConnected = onConnected;
    }

    /** Called once another language is picked, to build the connection screen again in it. */
    public void setOnLanguage(Runnable then) {
        studio.setOnLanguage(then);
    }

    public void setOnCheckUpdates(Runnable check) {
        studio.setOnCheckUpdates(check);
    }

    public ConnectionView() {
        this(SessionStore.standard());
    }

    public ConnectionView(SessionStore store) {
        this(store, com.kubo.keys.KeyRing.standard());
    }

    public ConnectionView(SessionStore store, com.kubo.keys.KeyRing ring) {
        this(store, ring, com.kubo.connection.SshConfig::standard);
    }

    ConnectionView(SessionStore store, com.kubo.keys.KeyRing ring,
                   java.util.function.Supplier<List<com.kubo.connection.SshConfig.Host>> configHosts) {
        this.store = store;
        this.ring = ring;
        this.configHosts = configHosts;
        getStyleClass().add("connection-view");
        heightProperty().addListener((observable, before, height) ->
                pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("compact"), height.doubleValue() < 720));

        targetField.setPromptText(t("user@host:port"));
        jumpField.setPromptText(t("a jump host, if this server is reached through one: user@bastion"));
        passwordField.setPromptText(t("password"));
        keyFileField.setPromptText("C:\\Users\\you\\.ssh\\key.ppk");
        passphraseField.setPromptText(t("empty if none"));
        hostKeyFingerprint.setEditable(false);
        hostKeyFingerprint.getStyleClass().add("fingerprint");

        passwordMode.setToggleGroup(modeGroup);
        keyMode.setToggleGroup(modeGroup);
        passwordMode.setSelected(true);
        HBox modes = new HBox(8, passwordMode, keyMode);
        modes.setAlignment(Pos.CENTER_LEFT);

        browseButton.setOnAction(event -> browseKeyFile());
        mineButton.setOnAction(event -> pickMine());
        mineButton.setTooltip(new javafx.scene.control.Tooltip(t("one of the keys on this computer that kubo knows")));
        HBox keyFileRow = new HBox(14, keyFileField, mineButton, browseButton);
        keyFileRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(keyFileField, Priority.ALWAYS);

        passwordGroup = new VBox(promptRow(t("password"), passwordField));
        keyGroup = new VBox(4, promptRow(t("key"), keyFileRow), promptRow(t("phrase"), passphraseField));

        connectButton.getStyleClass().addAll("primary-button", "compact-button");
        connectButton.setMinWidth(Region.USE_PREF_SIZE);
        connectButton.setDefaultButton(true);
        connectButton.setOnAction(event -> onConnectPressed());
        cancelButton.setOnAction(event -> cancelAttempt());
        showCancel(false);
        statusLabel.setWrapText(true);
        statusLabel.setMinHeight(Region.USE_PREF_SIZE);
        statusLabel.setMinWidth(0);
        statusLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(statusLabel, Priority.ALWAYS);

        saveToggle.setSelected(true);
        rememberNote.setText(store.protectionNote().toLowerCase(Locale.ROOT));
        rememberNote.setWrapText(true);
        rememberNote.setMinHeight(Region.USE_PREF_SIZE);
        saveToggle.selectedProperty().addListener((observable, previous, value) -> updateRemember());
        rememberToggle.selectedProperty().addListener((observable, previous, value) -> updateRemember());
        HBox keeping = new HBox(8, saveToggle, rememberToggle);
        keeping.setAlignment(Pos.CENTER_LEFT);

        HBox actions = new HBox(16, connectButton, cancelButton, statusLabel);
        actions.setAlignment(Pos.CENTER_LEFT);
        // What this form amounts to, as the command it stands in for.
        Label command = label("", "connection-command");
        command.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(() -> {
            SshTarget target = parseOrNull(targetField.getText());
            String jump = jumpField.getText().strip();
            return target == null ? "$ ssh user@host"
                    : "$ ssh " + (jump.isEmpty() ? "" : "-J " + jump + " ") + "-p " + target.port() + " "
                    + target.username() + "@" + target.host();
        }, targetField.textProperty(), jumpField.textProperty()));
        form = new VBox(10, command, line(t("auth"), modes), promptRow("ssh", targetField), promptRow("via", jumpField),
                passwordGroup, keyGroup,
                line(t("keep"), new VBox(6, keeping, rememberNote)), actions);
        VBox.setMargin(actions, new Insets(8, 0, 0, 0));
        form.setMaxWidth(Double.MAX_VALUE);
        form.getStyleClass().add("connection-form");

        hostKeyCard = buildHostKeyCard();
        changedKeyCard = buildChangedKeyCard();
        form.managedProperty().bind(form.visibleProperty());
        hostKeyCard.managedProperty().bind(hostKeyCard.visibleProperty());
        changedKeyCard.managedProperty().bind(changedKeyCard.visibleProperty());
        StackPane formArea = new StackPane(form, hostKeyCard, changedKeyCard);
        StackPane.setAlignment(form, Pos.TOP_LEFT);
        StackPane.setAlignment(hostKeyCard, Pos.TOP_LEFT);
        StackPane.setAlignment(changedKeyCard, Pos.TOP_LEFT);

        // The connection drawn on top, the form under it, the whole tile scrolling when the window is short.
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        VBox sshBody = new VBox(16, link, rule, formArea);
        ScrollPane formScroll = new ScrollPane(sshBody);
        formScroll.setFitToWidth(true);
        formScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        formScroll.getStyleClass().add("track-scroll");
        Tile ssh = new Tile("ssh", formScroll);
        ssh.getStyleClass().add("tile-active");

        ScrollPane sessionScroll = new ScrollPane(sessionList);
        sessionScroll.setFitToWidth(true);
        sessionScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sessionScroll.getStyleClass().add("track-scroll");
        savedTile = new Tile(t("saved"), sessionScroll).accent("tile-cyan");
        VBox.setVgrow(savedTile, Priority.ALWAYS);

        Tile about = new Tile(t("about"), studio).accent("tile-violet");
        about.setMinHeight(Region.USE_PREF_SIZE);

        VBox right = new VBox(18, savedTile, about);
        right.setMinWidth(0);
        HBox tiles = new HBox(18, ssh, right);
        tiles.getStyleClass().add("tiles");
        HBox.setHgrow(ssh, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        // Half each. Left to their content the form would take what it asked for and the list the rest,
        // and the split would move every time a session was saved.
        ssh.prefWidthProperty().bind(tiles.widthProperty().multiply(0.5));
        right.prefWidthProperty().bind(tiles.widthProperty().multiply(0.5));

        statusLine.fact("ssh");
        statusLine.fact(t("nothing is installed on the server"));

        BorderPane workspace = new BorderPane(tiles);
        workspace.setTop(buildHeader());
        workspace.setBottom(statusLine);
        workspace.getStyleClass().add("connection-workspace");
        getChildren().add(workspace);

        modeGroup.selectedToggleProperty().addListener((observable, previous, selected) -> {
            if (selected == null) {
                previous.setSelected(true);
                return;
            }
            updateMode();
        });
        targetField.textProperty().addListener((observable, previous, text) -> formEdited());
        passwordField.textProperty().addListener((observable, previous, text) -> updateSteps());
        keyFileField.textProperty().addListener((observable, previous, text) -> formEdited());

        updateMode();
        updateRemember();
        refreshSessions();
        showStatus(ready(), Tone.NEUTRAL);
        com.kubo.ui.Palette.offer(this::paletteEntries);
    }

    /**
     * Closes the session and stops background work. Call when the window closes.
     */
    public void shutdown() {
        closed = true;
        link.stop();
        if (connection != null) {
            connection.close();
            connection = null;
        }
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(false);
        }
        worker.shutdownNow();
    }

    /**
     * Shows a given state with sample data and no server, to render previews.
     */
    void showPreview(ConnectionLink.Phase phase, boolean useKey) {
        targetField.setText("deploy@203.0.113.10");
        (useKey ? keyMode : passwordMode).setSelected(true);
        if (useKey) {
            keyFileField.setText("C:\\Users\\you\\keys\\vps.ppk");
        } else {
            passwordField.setText("sample");
        }

        switch (phase) {
            case CONNECTING -> {
                showConnecting(SshTarget.parse(targetField.getText()));
                link.reach(ConnectionLink.SIGN_IN);
                link.timesForPreview(-1, 212, -1);
                // The connecting preview represents a click on the remembered session at the bottom of the list.
                sessionActions.stream()
                        .filter(button -> button.getStyleClass().contains("session-connect"))
                        .reduce((first, second) -> second)
                        .ifPresent(this::showSavedSessionProgress);
            }
            case HOST_KEY -> {
                showConnecting(SshTarget.parse(targetField.getText()));
                link.reach(ConnectionLink.REACH);
                showHostKey(new SshConnection.HostKey("203.0.113.10", "ssh-ed25519",
                        "SHA256:q3Xw1nK8v2Lr0Tz6yHc9PbE4mJ7sA5dFgU1iOoZlRkY"), new CompletableFuture<>());
                link.timesForPreview(6, 188, -1);
            }
            case CONNECTED -> {
                showConnecting(SshTarget.parse(targetField.getText()));
                showConnected(SshTarget.parse(targetField.getText()), 431);
                link.timesForPreview(6, 188, 237);
            }
            case FAILED -> {
                showConnecting(SshTarget.parse(targetField.getText()));
                link.reach(ConnectionLink.SIGN_IN);
                showFailure(new SshConnectionException(SshConnectionException.Reason.AUTH_FAILED,
                        "Methods accepted by the server: publickey"));
                link.timesForPreview(-1, 205, -1);
            }
            default -> {
            }
        }
        link.freezeForPreview(1.3, "workstation");
        applyCss();
        layout();
    }

    /**
     * The bar across the top, the way tmux keeps one: the session on the left, the window you are in, and
     * a few facts in blocks on the right. Under it the one action this screen has besides connecting.
     */
    private VBox buildHeader() {
        Label session = com.kubo.ui.RootButton.wordmark();
        Label window = label(t("connect"), "term-window");
        Label quiet = label(t("ssh, nothing installed on the server"), "term-window-quiet");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        portLabel.getStyleClass().setAll("label", "term-fact");
        HBox state = new HBox(8, stateDot, portLabel);
        state.setAlignment(Pos.CENTER_LEFT);
        state.getStyleClass().add("term-block");
        HBox bar = new HBox(14, session, window, quiet, spacer, state);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");

        Button fresh = action(t("new connection"));
        fresh.setOnAction(event -> clearForm());
        Button keys = action(t("my keys"));
        keys.setOnAction(event -> showKeys());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, fresh, keys, gap, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return new VBox(bar, row);
    }

    /** Empties the form for a server that is not saved yet. */
    private void clearForm() {
        if (busy || connection != null) {
            return;
        }
        filling = true;
        selectedSession = null;
        targetField.clear();
        jumpField.clear();
        passwordField.clear();
        keyFileField.clear();
        passphraseField.clear();
        passwordMode.setSelected(true);
        saveToggle.setSelected(true);
        rememberToggle.setSelected(false);
        filling = false;
        updatePrompts();
        refreshSessions();
        updateSteps();
        link.reset();
        stateDot.setFill(DOT_IDLE);
        showStatus(ready(), Tone.NEUTRAL);
        targetField.requestFocus();
    }

    private VBox buildHostKeyCard() {
        Label kicker = label(t("unknown server"), "fetch-note");
        Label explanation = label(t("kubo has never seen this server. compare this fingerprint with the one your "
                + "host or PuTTY shows before trusting it. once trusted, it is checked at every connection, and a "
                + "server that changes it is refused."), "home-muted");
        explanation.setWrapText(true);
        explanation.setMinHeight(Region.USE_PREF_SIZE);

        Button trust = new Button(t("trust it"));
        trust.getStyleClass().addAll("primary-button", "compact-button");
        trust.setOnAction(event -> resolveHostKey(true));
        Button reject = action(t("reject"));
        reject.setOnAction(event -> resolveHostKey(false));
        HBox actions = new HBox(18, trust, reject);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(12, kicker, hostKeyHost, new VBox(4, hostKeyAlgorithm, hostKeyFingerprint),
                explanation, actions);
        VBox.setMargin(actions, new Insets(6, 0, 0, 0));
        card.setMaxWidth(Double.MAX_VALUE);
        card.setVisible(false);
        return card;
    }

    /**
     * A server that answered with another key than the one trusted. Refused, as it must be; and since the trusted
     * keys are sealed and cannot be edited by hand, the one way past it is here: for a server that was reinstalled.
     */
    private VBox buildChangedKeyCard() {
        Label kicker = label(t("the server's key changed"), "fetch-note");
        Label explanation = label(t("this server answered with another key than the one you trusted, so kubo refused "
                + "it. if you reinstalled it, forget the old key: the next connection shows the new one, to compare "
                + "with what your host shows before trusting it. if you did not, someone may be between you and the "
                + "server: do not forget anything."), "home-muted");
        explanation.setWrapText(true);
        explanation.setMinHeight(Region.USE_PREF_SIZE);

        Button forget = action(t("forget the old key"));
        forget.setOnAction(event -> forgetChangedKey(forget));
        Button keep = new Button(t("keep refusing"));
        keep.getStyleClass().addAll("primary-button", "compact-button");
        keep.setOnAction(event -> hideChangedKey());
        HBox actions = new HBox(18, keep, forget);
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(12, kicker, changedHost, explanation, actions);
        VBox.setMargin(actions, new Insets(6, 0, 0, 0));
        card.setMaxWidth(Double.MAX_VALUE);
        card.setVisible(false);
        return card;
    }

    private void showChangedKey(String knownName) {
        changedKnownName = knownName;
        changedHost.setText(knownName);
        form.setVisible(false);
        hostKeyCard.setVisible(false);
        changedKeyCard.setVisible(true);
    }

    private void hideChangedKey() {
        changedKeyCard.setVisible(false);
        form.setVisible(true);
        updateSteps();
    }

    private void forgetChangedKey(Button forget) {
        String name = changedKnownName;
        forget.setDisable(true);
        showStatus(t("forgetting the old key of {0}", name), Tone.PENDING);
        worker.execute(() -> {
            String said;
            boolean done;
            try {
                int forgotten = com.kubo.connection.ssh.SshConnection.forgetHostKey(name);
                done = forgotten > 0;
                said = done ? t("the old key of {0} is forgotten: connect again, and check the new one before "
                        + "trusting it", name) : t("no key was kept for {0}", name);
            } catch (IOException e) {
                done = false;
                said = t("the old key could not be forgotten: {0}", lower(e.getMessage()));
            }
            boolean forgottenNow = done;
            String words = said;
            Platform.runLater(() -> {
                forget.setDisable(false);
                if (forgottenNow) {
                    hideChangedKey();
                    link.reset();
                    stateDot.setFill(DOT_IDLE);
                }
                showStatus(words, forgottenNow ? Tone.NEUTRAL : Tone.ERROR);
            });
        });
    }

    private void onConnectPressed() {
        // Disabling the button normally prevents a second click. Keep the state guard as well so pressing Enter,
        // or another control calling this method during the same attempt, can never open a parallel connection.
        if (busy) {
            return;
        }
        if (connection != null) {
            disconnect();
            return;
        }

        SshTarget target;
        try {
            target = SshTarget.parse(targetField.getText());
        } catch (IllegalArgumentException e) {
            showStatus(t("that address does not read as user@host or user@host:port: {0}", lower(e.getMessage())),
                    Tone.ERROR);
            return;
        }
        String jumpText = jumpField.getText().strip();
        SshTarget jump = null;
        if (!jumpText.isEmpty()) {
            try {
                jump = SshTarget.parse(jumpText.contains("@") ? jumpText : target.username() + "@" + jumpText);
            } catch (IllegalArgumentException e) {
                showStatus(t("the jump host does not read as user@host or user@host:port"), Tone.ERROR);
                return;
            }
        }
        SshTarget finalJump = jump;
        Auth auth = keyMode.isSelected() ? Auth.KEY : Auth.PASSWORD;
        String keyFile = auth == Auth.KEY ? unquote(keyFileField.getText().strip()) : null;
        String typed = auth == Auth.KEY ? passphraseField.getText() : passwordField.getText();
        // A remembered secret is used when nothing was typed for the session it belongs to.
        SavedSession picked = selectedSession != null && selectedSession.sameAs(target, auth, keyFile)
                && selectedSession.remembersSecret() && typed.isEmpty() ? selectedSession : null;
        // Typed by hand, or picked before the saved list was open: the session saved for exactly this server, account
        // and key is found all the same. Looked up here when the list is open; otherwise on the worker, which may wait.
        if (picked == null && typed.isEmpty() && store.ready()) {
            picked = remembered(target, auth, keyFile);
        }
        SavedSession stored = picked;
        boolean lookLater = stored == null && typed.isEmpty() && !store.ready();

        Path keyPath = null;
        if (auth == Auth.KEY) {
            if (keyFile.isEmpty()) {
                showStatus(t("choose the private key file"), Tone.ERROR);
                return;
            }
            try {
                keyPath = Path.of(keyFile);
            } catch (InvalidPathException e) {
                showStatus(t("that key file path is not a path: {0}", keyFile), Tone.ERROR);
                return;
            }
        } else if (typed.isEmpty() && stored == null && !lookLater) {
            showStatus(t("type the password"), Tone.ERROR);
            passwordField.requestFocus();
            return;
        }

        boolean save = saveToggle.isSelected();
        boolean remember = save && rememberToggle.isSelected() && store.canRememberSecrets();
        // The fields hold Strings we cannot wipe; at least drop them as soon as the secret is copied.
        char[] typedSecret = typed.toCharArray();
        char[] toRemember = remember && typedSecret.length > 0 ? typedSecret.clone() : null;
        passwordField.clear();
        passphraseField.clear();

        showConnecting(target);
        promptNanos = 0;
        long started = System.nanoTime();
        long thisAttempt = ++attempt;
        Path finalKeyPath = keyPath;
        worker.execute(() -> {
            char[] secret = typedSecret;
            try {
                SavedSession from = stored != null ? stored : lookLater ? remembered(target, auth, keyFile) : null;
                if (from != null) {
                    Arrays.fill(typedSecret, '\0');
                    secret = store.secret(from);
                }
            } catch (IOException e) {
                wipe(toRemember);
                Platform.runLater(() -> showStatusIfCurrent(thisAttempt,
                        t("the saved secret could not be read, type it again ({0})", e.getMessage())));
                return;
            }
            SshCredentials credentials = auth == Auth.KEY
                    ? new SshCredentials.KeyFile(finalKeyPath, secret)
                    : new SshCredentials.Password(secret);
            SshConnection opened;
            try {
                opened = SshConnection.open(target, credentials, this::askHostKey,
                        step -> Platform.runLater(() -> showStep(thisAttempt, step)), finalJump);
            } catch (SshConnectionException e) {
                wipe(toRemember);
                Platform.runLater(() -> {
                    if (!closed && thisAttempt == attempt) {
                        showFailure(e);
                    }
                });
                return;
            }
            if (closed) {
                // The window closed while connecting: nobody will use this connection.
                wipe(toRemember);
                opened.close();
                return;
            }
            long handshakeMs = (System.nanoTime() - started - promptNanos) / 1_000_000;
            String saveProblem = null;
            if (save) {
                try {
                    store.remember(target, auth, keyFile, remember, toRemember,
                            finalJump == null ? "" : finalJump.toString());
                } catch (IOException e) {
                    saveProblem = t("the session was not saved: {0}", e.getMessage());
                }
            }
            wipe(toRemember);
            String problem = saveProblem;
            Platform.runLater(() -> {
                if (closed || thisAttempt != attempt) {
                    worker.execute(opened::close);
                    return;
                }
                connection = opened;
                refreshSessions();
                showConnected(target, handshakeMs);
                List<String> warnings = new ArrayList<>();
                opened.hostKeyWarning().ifPresent(warning -> warnings.add(t(
                        "{0}. you will be asked to confirm it again next time", lower(warning))));
                if (problem != null) {
                    warnings.add(problem);
                }
                if (!warnings.isEmpty()) {
                    showStatus(t("connected to {0}", target) + "  ·  " + String.join("  ·  ", warnings), Tone.PENDING);
                }
                // Show the result before moving on; leave more time when there are warnings to read.
                PauseTransition pause = new PauseTransition(Duration.millis(warnings.isEmpty() ? 1400 : 6000));
                pause.setOnFinished(event -> handOver());
                pause.play();
            });
        });
    }

    private void showStatusIfCurrent(long thisAttempt, String message) {
        if (closed || thisAttempt != attempt) {
            return;
        }
        busy = false;
        setFormDisabled(false);
        showConnectionProgress(false);
        showCancel(false);
        connectButton.setText(t("connect"));
        setSessionActionsDisabled(false);
        connectButton.setDisable(false);
        link.failed(ConnectionLink.KEY, t("the saved secret could not be read"));
        stateDot.setFill(DOT_ALERT);
        showStatus(message, Tone.ERROR);
        updateSteps();
    }

    private static void wipe(char[] secret) {
        if (secret != null) {
            Arrays.fill(secret, '\0');
        }
    }

    // Saved sessions

    /** The saved session that remembers a secret for exactly this server, account and key, or null. */
    private SavedSession remembered(SshTarget target, Auth auth, String keyFile) {
        return store.list().stream()
                .filter(session -> session.sameAs(target, auth, keyFile) && session.remembersSecret())
                .findFirst().orElse(null);
    }

    private void refreshSessions() {
        if (!store.ready()) {
            // Windows opens the key that seals the saved servers once, at start: a moment, never on this thread.
            sessionList.getChildren().setAll(com.kubo.ui.Pulse.waiting(t("windows is opening your saved servers")));
            if (!waitingForSeal) {
                waitingForSeal = true;
                store.whenReady(() -> Platform.runLater(() -> {
                    waitingForSeal = false;
                    refreshSessions();
                }));
            }
            return;
        }
        List<SavedSession> sessions = store.list();
        long remembered = sessions.stream().filter(SavedSession::remembersSecret).count();
        tally.setText(sessions.isEmpty() ? "" : (sessions.size() == 1 ? t("1 saved") : t("{0} saved", sessions.size()))
                + (remembered == 0 ? "" : "  ·  " + (remembered == 1 ? t("1 remembered") : t("{0} remembered", remembered))));
        if (savedTile != null) {
            savedTile.setTag(sessions.isEmpty() ? "" : String.valueOf(sessions.size()));
        }
        sessionActions.clear();
        sessionList.getChildren().clear();
        if (sessions.isEmpty()) {
            Label none = label(!store.problem().isEmpty() ? store.problem()
                    : configHosts().isEmpty()
                    ? t("no saved session yet. connect once with save this session on, and it waits here.")
                    : t("no saved session yet. connect once with save this session on, and it waits here. your "
                    + "~/.ssh/config is read below."), "home-muted");
            none.setWrapText(true);
            none.setPadding(new Insets(4, 0, 0, 0));
            sessionList.getChildren().add(none);
            addConfigHosts(sessions);
            return;
        }
        for (SavedSession session : sessions) {
            sessionList.getChildren().add(sessionRow(session));
        }
        addConfigHosts(sessions);
    }

    private List<com.kubo.connection.SshConfig.Host> configHosts() {
        if (configCache == null) {
            configCache = configHosts.get();
        }
        return configCache;
    }

    /** The hosts of ~/.ssh/config that are not saved sessions yet, under their own heading. */
    private void addConfigHosts(List<SavedSession> sessions) {
        List<com.kubo.connection.SshConfig.Host> fresh = new ArrayList<>();
        for (com.kubo.connection.SshConfig.Host host : configHosts()) {
            boolean saved = sessions.stream().anyMatch(session -> session.target().equals(host.target()));
            if (!saved) {
                fresh.add(host);
            }
        }
        if (fresh.isEmpty()) {
            return;
        }
        Label heading = label(t("from ~/.ssh/config  ·  {0}", fresh.size()), "anatomy-heading");
        heading.setPadding(new Insets(14, 0, 4, 2));
        sessionList.getChildren().add(heading);
        for (com.kubo.connection.SshConfig.Host host : fresh) {
            sessionList.getChildren().add(configRow(host));
        }
    }

    private HBox configRow(com.kubo.connection.SshConfig.Host host) {
        boolean key = !host.identityFile().isEmpty() && keyFileExists(host.identityFile());
        Region mark = new Region();
        mark.setMinSize(8, 8);
        mark.setMaxSize(8, 8);
        mark.setStyle("-fx-background-color: transparent; -fx-border-color: " + (key ? "#b58cff" : "#35e8ff")
                + "; -fx-border-width: 1;");
        VBox markBox = new VBox(mark);
        markBox.setPadding(new Insets(5, 0, 0, 0));
        Label alias = label(host.alias(), "apps-mini-name");
        alias.setMnemonicParsing(false);
        Label where = label(host.target().toString(), "home-muted");
        HBox top = new HBox(10, alias, where);
        top.setAlignment(Pos.BASELINE_LEFT);
        String how = (key ? t("key · {0}", keyFileName(host.identityFile())) : t("password"))
                + (host.jump().isEmpty() ? "" : "  ·  via " + host.jump());
        VBox details = new VBox(4, top, label(how, "home-muted"));
        if (!host.note().isEmpty()) {
            details.getChildren().add(label(host.note(), "fetch-note"));
        }
        details.setMinWidth(0);
        HBox.setHgrow(details, Priority.ALWAYS);
        Button connect = action(t("connect"));
        connect.getStyleClass().add("apps-lit");
        sessionActions.add(connect);
        connect.setOnAction(event -> {
            event.consume();
            fillFromConfig(host);
            if (!keyMode.isSelected()) {
                passwordField.requestFocus();
                showStatus(t("type the password for {0}", host.target()), Tone.PENDING);
            } else if (connection == null && !busy) {
                onConnectPressed();
            }
        });
        HBox row = new HBox(12, markBox, details, connect);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(10, 10, 10, 10));
        row.getStyleClass().add("apps-mini-row");
        row.setOnMouseClicked(event -> {
            if (!busy && connection == null) {
                fillFromConfig(host);
            }
        });
        return row;
    }

    /** A host of ~/.ssh/config in the form: its address, its jump, its key when the file names one that exists. */
    private void fillFromConfig(com.kubo.connection.SshConfig.Host host) {
        if (busy || connection != null) {
            return;
        }
        filling = true;
        selectedSession = null;
        targetField.setText(host.target().toString());
        jumpField.setText(host.jump());
        boolean key = !host.identityFile().isEmpty() && keyFileExists(host.identityFile());
        (key ? keyMode : passwordMode).setSelected(true);
        keyFileField.setText(key ? host.identityFile() : "");
        passwordField.clear();
        passphraseField.clear();
        saveToggle.setSelected(true);
        rememberToggle.setSelected(false);
        filling = false;
        updatePrompts();
        updateSteps();
        link.reset();
        showStatus(t("{0} from ~/.ssh/config is in the form", host.alias()), Tone.NEUTRAL);
    }

    /**
     * One saved session, as a lane: a mark for how it signs in, the address, how, and what can be done with
     * it at the end. A key file that is not where it was has its own line, with the way to point at it again.
     */
    private HBox sessionRow(SavedSession session) {
        boolean key = session.auth() == Auth.KEY;
        boolean selected = selectedSession != null && selectedSession.id().equals(session.id());

        Region mark = new Region();
        mark.setMinSize(8, 8);
        mark.setMaxSize(8, 8);
        mark.setStyle("-fx-background-color: " + (key ? "#b58cff" : "#35e8ff") + ";");
        VBox markBox = new VBox(mark);
        markBox.setPadding(new Insets(5, 0, 0, 0));

        Label target = label(session.target().toString(), selected ? "apps-mini-name-on" : "apps-mini-name");
        target.setMinWidth(0);
        String how = key ? t("key · {0}", keyFileName(session.keyFile())) : t("password");
        if (session.remembersSecret()) {
            how = how + " · " + t("remembered");
        }
        VBox details = new VBox(4, target, label(how, "home-muted"));
        details.setMinWidth(0);
        details.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(details, Priority.ALWAYS);
        if (key && !keyFileExists(session.keyFile())) {
            Label warning = label(t("key file not found: {0}", session.keyFile()), "fetch-note");
            warning.setWrapText(true);
            warning.setMinWidth(0);
            warning.setTooltip(new Tooltip(session.keyFile()));
            Button find = action(t("find it"));
            find.getStyleClass().addAll("apps-warn", "apps-inline");
            sessionActions.add(find);
            find.setOnAction(event -> {
                event.consume();
                relocateKey(session);
            });
            HBox warningRow = new HBox(10, warning, find);
            warningRow.setAlignment(Pos.TOP_LEFT);
            details.getChildren().add(warningRow);
        }

        HBox row = new HBox(12, markBox, details);
        row.setAlignment(Pos.TOP_LEFT);
        row.setPadding(new Insets(10, 10, 10, 10));
        row.getStyleClass().add(selected ? "apps-mini-row-on" : "apps-mini-row");

        if (session.remembersSecret()) {
            Button forget = action(t("forget"));
            sessionActions.add(forget);
            forget.setTooltip(new Tooltip(key ? t("Erases the remembered passphrase and keeps the session")
                    : t("Erases the remembered password and keeps the session")));
            forget.setOnAction(event -> {
                event.consume();
                runStoreChange(() -> store.forgetSecret(session.id()));
                if (selectedSession != null && selectedSession.id().equals(session.id())) {
                    selectedSession = null;
                    rememberToggle.setSelected(false);
                    updatePrompts();
                }
            });
            row.getChildren().add(forget);
        }
        Button connect = action(t("connect"));
        connect.getStyleClass().addAll("session-connect", "apps-lit");
        sessionActions.add(connect);
        connect.setOnAction(event -> {
            event.consume();
            fill(session);
            boolean needsTyping = !key && !session.remembersSecret();
            if (needsTyping) {
                passwordField.requestFocus();
                showStatus(t("type the password for {0}", session.target()), Tone.PENDING);
            } else if (connection == null && !busy) {
                onConnectPressed();
                if (busy) {
                    showSavedSessionProgress(connect);
                }
            }
        });
        Button delete = action("×");
        delete.getStyleClass().add("port-danger");
        delete.setTooltip(new Tooltip(t("Removes this session from the list")));
        sessionActions.add(delete);
        delete.setOnAction(event -> {
            event.consume();
            runStoreChange(() -> store.delete(session.id()));
            if (selectedSession != null && selectedSession.id().equals(session.id())) {
                selectedSession = null;
            }
        });
        row.getChildren().addAll(connect, delete);
        row.setOnMouseClicked(event -> {
            if (!busy && connection == null) {
                fill(session);
            }
        });
        return row;
    }

    /** Points a session at its key file where it is now, keeping its remembered passphrase. */
    private void relocateKey(SavedSession session) {
        File file = chooseKeyFile(session.keyFile());
        if (file == null) {
            return;
        }
        runStoreChange(() -> store.relocateKey(session.id(), file.getAbsolutePath()));
        if (selectedSession != null && selectedSession.id().equals(session.id())) {
            filling = true;
            keyFileField.setText(file.getAbsolutePath());
            filling = false;
            selectedSession = store.list().stream().filter(saved -> saved.id().equals(session.id())).findFirst()
                    .orElse(null);
            refreshSessions();
        }
        showStatus(t("the key of {0} is now {1}", session.target(), file.getAbsolutePath()), Tone.NEUTRAL);
    }

    /**
     * Puts a saved session in the form. The secret stays encrypted until the connection needs it.
     */
    private void fill(SavedSession session) {
        if (busy || connection != null) {
            return;
        }
        filling = true;
        selectedSession = session;
        targetField.setText(session.target().toString());
        jumpField.setText(session.jump());
        (session.auth() == Auth.KEY ? keyMode : passwordMode).setSelected(true);
        keyFileField.setText(session.keyFile());
        passwordField.clear();
        passphraseField.clear();
        saveToggle.setSelected(true);
        rememberToggle.setSelected(session.remembersSecret());
        filling = false;
        updatePrompts();
        refreshSessions();
        updateSteps();
        link.reset();
        showStatus(t("{0} is in the form", session.target()), Tone.NEUTRAL);
    }

    /**
     * Editing the form away from the chosen session forgets that choice, so its secret is not used for another server.
     */
    private void formEdited() {
        if (!filling && selectedSession != null) {
            SshTarget target = parseOrNull(targetField.getText());
            Auth auth = keyMode.isSelected() ? Auth.KEY : Auth.PASSWORD;
            String keyFile = auth == Auth.KEY ? unquote(keyFileField.getText().strip()) : null;
            if (target == null || !selectedSession.sameAs(target, auth, keyFile)) {
                selectedSession = null;
                updatePrompts();
                refreshSessions();
            }
        }
        updateSteps();
    }

    private void updatePrompts() {
        boolean remembered = selectedSession != null && selectedSession.remembersSecret();
        passwordField.setPromptText(remembered && selectedSession.auth() == Auth.PASSWORD
                ? t("remembered · leave empty to use it") : t("password"));
        passphraseField.setPromptText(remembered && selectedSession.auth() == Auth.KEY
                ? t("remembered · leave empty to use it") : t("empty if none"));
    }

    private void updateRemember() {
        boolean canRemember = store.canRememberSecrets();
        rememberToggle.setText(keyMode.isSelected() ? t("remember the passphrase") : t("remember the password"));
        rememberToggle.setDisable(!saveToggle.isSelected() || !canRemember || busy || connection != null);
        if (!saveToggle.isSelected()) {
            rememberToggle.setSelected(false);
        }
        boolean showNote = rememberToggle.isSelected() || !canRemember;
        rememberNote.setText(canRemember ? store.protectionNote().toLowerCase(Locale.ROOT)
                : t("remembering a secret needs windows protection, which this account does not have"));
        rememberNote.setVisible(showNote);
        rememberNote.setManaged(showNote);
    }

    private interface StoreChange {
        void run() throws IOException;
    }

    private void runStoreChange(StoreChange change) {
        try {
            change.run();
        } catch (IOException e) {
            showStatus(t("the sessions file was not written: {0}", e.getMessage()), Tone.ERROR);
        }
        refreshSessions();
    }

    private static String keyFileName(String keyFile) {
        try {
            Path name = Path.of(keyFile).getFileName();
            return name == null ? keyFile : name.toString();
        } catch (InvalidPathException e) {
            return keyFile;
        }
    }

    private static boolean keyFileExists(String keyFile) {
        try {
            return Files.isRegularFile(Path.of(keyFile));
        } catch (InvalidPathException e) {
            return false;
        }
    }

    private void handOver() {
        // The user may have disconnected during the pause.
        if (onConnected == null || connection == null) {
            return;
        }
        SshConnection handed = connection;
        connection = null;
        onConnected.accept(handed);
    }

    /**
     * Called by the SSH layer on its own thread; blocks it until the user trusts or rejects the server.
     */
    private boolean askHostKey(SshConnection.HostKey hostKey) {
        if (closed) {
            return false;
        }
        CompletableFuture<Boolean> decision = new CompletableFuture<>();
        long shownAt = System.nanoTime();
        Platform.runLater(() -> showHostKey(hostKey, decision));
        try {
            return decision.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException e) {
            return false;
        } finally {
            promptNanos += System.nanoTime() - shownAt;
        }
    }

    private void showHostKey(SshConnection.HostKey hostKey, CompletableFuture<Boolean> decision) {
        hostKeyDecision = decision;
        hostKeyHost.setText(hostKey.host());
        hostKeyAlgorithm.setText(t("{0}  ·  fingerprint of its key", hostKey.algorithm().toLowerCase(Locale.ROOT)));
        hostKeyFingerprint.setText(hostKey.fingerprint());
        form.setVisible(false);
        hostKeyCard.setVisible(true);
        link.reach(ConnectionLink.HOST_KEY);
        stateDot.setFill(DOT_ALERT);
        showStatus(t("the server answered with a key kubo has never seen: check it, then trust or reject it"),
                Tone.PENDING);
        updateSteps();
    }

    private void resolveHostKey(boolean trusted) {
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(trusted);
            hostKeyDecision = null;
        }
        hideHostKey();
        if (trusted) {
            link.trusted();
            stateDot.setFill(DOT_BUSY);
        }
    }

    private void hideHostKey() {
        hostKeyCard.setVisible(false);
        form.setVisible(true);
        updateSteps();
    }

    private void showConnecting(SshTarget target) {
        busy = true;
        setFormDisabled(true);
        setSessionActionsDisabled(true);
        showConnectionProgress(true);
        connectButton.setDisable(true);
        showCancel(true);
        link.begin(keyMode.isSelected());
        stateDot.setFill(DOT_BUSY);
        showStatus(t("opening a connection to {0}", target), Tone.PENDING);
        updateSteps();
    }

    /**
     * Names the wait the attempt is actually in, on the drawing and in the status line. Each step is reported
     * by the connection itself as it begins, not on a timer, so a slow server never looks like a missed click.
     */
    private void showStep(long thisAttempt, SshConnection.Step step) {
        if (closed || thisAttempt != attempt || !busy) {
            return;
        }
        switch (step) {
            case READING_THE_KEY -> link.reach(ConnectionLink.KEY);
            case REACHING_THE_SERVER -> link.reach(ConnectionLink.REACH);
            case AUTHENTICATING -> link.reach(ConnectionLink.SIGN_IN);
        }
        connectButton.setText(switch (step) {
            case READING_THE_KEY -> t("unlocking the key");
            case REACHING_THE_SERVER -> t("reaching the server");
            case AUTHENTICATING -> t("signing in");
        });
        showStatus(explain(step), Tone.PENDING);
    }

    private static String explain(SshConnection.Step step) {
        return switch (step) {
            case READING_THE_KEY -> t("unlocking your key file. nothing has been sent anywhere yet");
            case REACHING_THE_SERVER -> t("waiting for the server to answer. a wrong address or a closed port spends "
                    + "its whole timeout here");
            case AUTHENTICATING -> t("the server answered. proving who you are");
        };
    }

    /**
     * Gives up on the attempt in flight. The server may still answer, but that answer now belongs to nobody:
     * the attempt number has moved on, so the connection is closed when it arrives rather than used.
     */
    private void cancelAttempt() {
        attempt++;
        busy = false;
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(false);
            hostKeyDecision = null;
        }
        hideHostKey();
        setFormDisabled(false);
        setSessionActionsDisabled(false);
        showConnectionProgress(false);
        showCancel(false);
        connectButton.setDisable(false);
        connectButton.setText(t("connect"));
        link.reset();
        stateDot.setFill(DOT_IDLE);
        showStatus(t("attempt abandoned. if the server answers now, kubo closes it rather than use it"), Tone.PENDING);
        updateSteps();
    }

    private void showCancel(boolean show) {
        cancelButton.setVisible(show);
        cancelButton.setManaged(show);
    }

    private void showConnected(SshTarget target, long handshakeMs) {
        busy = false;
        hideHostKey();
        setFormDisabled(true);
        showConnectionProgress(false);
        showCancel(false);
        setSessionActionsDisabled(true);
        connectButton.setDisable(false);
        connectButton.setText(t("disconnect"));
        link.connected(handshakeMs);
        stateDot.setFill(DOT_LIVE);
        showStatus(t("connected to {0}", target), Tone.OK);
    }

    private void showFailure(SshConnectionException failure) {
        busy = false;
        if (hostKeyDecision != null) {
            hostKeyDecision.complete(false);
            hostKeyDecision = null;
        }
        hideHostKey();
        setFormDisabled(false);
        showConnectionProgress(false);
        setSessionActionsDisabled(false);
        showCancel(false);
        connectButton.setDisable(false);
        connectButton.setText(t("connect"));
        stateDot.setFill(DOT_ALERT);

        String words = switch (failure.reason()) {
            case KEY_UNREADABLE -> t("the key file could not be read");
            case UNREACHABLE -> t("the server did not answer");
            case HOST_KEY_REJECTED -> t("the server was not trusted");
            case HOST_KEY_CHANGED -> t("the server's key changed since last time");
            case AUTH_FAILED -> t("the server refused the sign in");
        };
        link.failed(switch (failure.reason()) {
            case KEY_UNREADABLE -> ConnectionLink.KEY;
            case UNREACHABLE -> ConnectionLink.REACH;
            case HOST_KEY_REJECTED, HOST_KEY_CHANGED -> ConnectionLink.HOST_KEY;
            case AUTH_FAILED -> ConnectionLink.SIGN_IN;
        }, words);
        String detail = failure.getMessage() == null || failure.getMessage().isBlank() ? ""
                : "  ·  " + lower(failure.getMessage());
        showStatus(words + detail, Tone.ERROR);
        if (failure.reason() == SshConnectionException.Reason.HOST_KEY_CHANGED && !failure.host().isBlank()) {
            showChangedKey(failure.host());
        }
        updateSteps();
    }

    private void disconnect() {
        SshConnection closing = connection;
        connection = null;
        worker.execute(closing::close);
        setFormDisabled(false);
        showConnectionProgress(false);
        setSessionActionsDisabled(false);
        connectButton.setText(t("connect"));
        link.reset();
        stateDot.setFill(DOT_IDLE);
        showStatus(t("disconnected"), Tone.NEUTRAL);
        updateSteps();
    }

    /** Ctrl+K before a session: a new connection, the keys, and every saved session to connect to. */
    private java.util.List<com.kubo.ui.Palette.Entry> paletteEntries() {
        java.util.List<com.kubo.ui.Palette.Entry> all = new java.util.ArrayList<>();
        all.add(new com.kubo.ui.Palette.Entry(t("new connection"), t("an empty form"), t("action"), this::clearForm));
        all.add(new com.kubo.ui.Palette.Entry(t("my keys"), t("make, import, give to a session"), t("screen"), this::showKeys));
        for (com.kubo.connection.SshConfig.Host host : configHosts()) {
            all.add(new com.kubo.ui.Palette.Entry(host.alias(), host.target() + "  ·  ~/.ssh/config", t("server"),
                    () -> fillFromConfig(host)));
        }
        // While the saved servers are still being opened, the palette offers what needs no key; never a wait.
        for (SavedSession session : store.ready() ? store.list() : List.<SavedSession>of()) {
            String name = session.username() + "@" + session.host() + (session.port() == 22 ? "" : ":" + session.port());
            all.add(new com.kubo.ui.Palette.Entry(name, session.auth() == SavedSession.Auth.KEY ? t("with a key")
                    : t("with a password"), t("server"), () -> {
                fill(session);
                onConnectPressed();
            }));
        }
        return all;
    }

    /** The keys of this computer, made, imported, given to sessions: a card over the screen. */
    void showKeys() {
        if (keysOverlay != null) {
            return;
        }
        if (!store.ready()) {
            // Asked for in the moment Windows is still opening the key: the card opens as soon as it has.
            showStatus(t("windows is opening your keys"), Tone.PENDING);
            store.whenReady(() -> Platform.runLater(() -> {
                showStatus(ready(), Tone.NEUTRAL);
                showKeys();
            }));
            return;
        }
        KeysCard card = new KeysCard(ring, store, path -> {
            keyMode.setSelected(true);
            keyFileField.setText(path);
        }, this::refreshSessions, this::hideKeys);
        keysOverlay = new StackPane(card);
        keysOverlay.getStyleClass().add("picker-scrim");
        getChildren().add(keysOverlay);
    }

    /** Only for the previews: a host of ~/.ssh/config in the form. */
    /** For the previews: a server whose key changed, as the screen shows it after refusing it. */
    void changedKeyForPreview(String host) {
        showFailure(new SshConnectionException(SshConnectionException.Reason.HOST_KEY_CHANGED,
                "The server's host key changed since the last connection. If the server was reinstalled, Kubo can "
                        + "forget the old key and show you the new one to check; otherwise someone may be "
                        + "intercepting the connection.", null, host));
    }

    void fillForPreview(com.kubo.connection.SshConfig.Host host) {
        fillFromConfig(host);
    }

    /** Only for the previews: the keys card, on its list or on a new key. */
    void showKeysForPreview(boolean maker) {
        showKeys();
        if (maker) {
            ((KeysCard) keysOverlay.getChildren().get(0)).makerForPreview();
        }
    }

    private void hideKeys() {
        if (keysOverlay != null) {
            getChildren().remove(keysOverlay);
            keysOverlay = null;
        }
    }

    /** A list of the keys kubo knows, under the field: picking one puts its file there. */
    private void pickMine() {
        java.util.List<javafx.scene.control.MenuItem> items = new java.util.ArrayList<>();
        for (com.kubo.keys.KeyRing.Entry key : ring.list()) {
            if (key.publicOnly()) {
                continue;
            }
            javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(key.name() + "   "
                    + key.shortType() + (key.protection().equals("passphrase") ? "   " + t("locked") : ""));
            item.setMnemonicParsing(false);
            item.setOnAction(event -> keyFileField.setText(key.privateFile()));
            items.add(item);
        }
        if (items.isEmpty()) {
            javafx.scene.control.MenuItem none = new javafx.scene.control.MenuItem(t("no key yet: my keys makes one"));
            none.setOnAction(event -> showKeys());
            items.add(none);
        }
        items.add(new javafx.scene.control.SeparatorMenuItem());
        javafx.scene.control.MenuItem manage = new javafx.scene.control.MenuItem(t("my keys…"));
        manage.setOnAction(event -> showKeys());
        items.add(manage);
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(
                items.toArray(new javafx.scene.control.MenuItem[0]));
        menu.getStyleClass().add("redis-context-menu");
        menu.setAutoHide(true);
        menu.show(mineButton, javafx.geometry.Side.BOTTOM, 0, 4);
    }

    private void browseKeyFile() {
        File file = chooseKeyFile(keyFileField.getText().strip());
        if (file != null) {
            keyFileField.setText(file.getAbsolutePath());
        }
    }

    /** This computer's file chooser, opened where the key was, or in ~/.ssh. */
    private File chooseKeyFile(String near) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(t("Choose a private key"));
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter(t("Private keys"), "*.ppk", "*.pem", "*.key", "id_*"),
                new FileChooser.ExtensionFilter(t("All files"), "*.*"));
        File start = null;
        try {
            if (near != null && !near.isBlank()) {
                Path parent = Path.of(unquote(near)).getParent();
                if (parent != null && Files.isDirectory(parent)) {
                    start = parent.toFile();
                }
            }
        } catch (InvalidPathException e) {
            start = null;
        }
        if (start == null) {
            File sshDirectory = Path.of(System.getProperty("user.home"), ".ssh").toFile();
            start = sshDirectory.isDirectory() ? sshDirectory : null;
        }
        if (start != null) {
            chooser.setInitialDirectory(start);
        }
        return chooser.showOpenDialog(getScene().getWindow());
    }

    private void updateMode() {
        boolean useKey = keyMode.isSelected();
        passwordGroup.setVisible(!useKey);
        passwordGroup.setManaged(!useKey);
        keyGroup.setVisible(useKey);
        keyGroup.setManaged(useKey);
        if (!busy && connection == null) {
            link.setKey(useKey);
        }
        updateRemember();
        formEdited();
    }

    /** The port in the bar, and the server on the drawing, follow what is typed. */
    private void updateSteps() {
        SshTarget target = parseOrNull(targetField.getText());
        portLabel.setText(target == null ? "port —" : "port " + target.port());
        if (target == null) {
            link.setTarget("", "", 22);
        } else {
            link.setTarget(target.username(), target.host(), target.port());
        }
    }

    private void setFormDisabled(boolean disabled) {
        saveToggle.setDisable(disabled);
        rememberToggle.setDisable(disabled || !saveToggle.isSelected() || !store.canRememberSecrets());
        passwordMode.setDisable(disabled);
        keyMode.setDisable(disabled);
        targetField.setDisable(disabled);
        passwordField.setDisable(disabled);
        keyFileField.setDisable(disabled);
        browseButton.setDisable(disabled);
        passphraseField.setDisable(disabled);
    }

    private void showConnectionProgress(boolean visible) {
        connectButton.getStyleClass().remove("connection-busy");
        if (visible) {
            connectButton.getStyleClass().add("connection-busy");
            connectButton.setText(t("connecting"));
        } else if (connection == null) {
            connectButton.setText(t("connect"));
        }
        if (!visible) {
            hideSavedSessionProgress();
        }
    }

    private void showSavedSessionProgress(Button button) {
        hideSavedSessionProgress();
        com.kubo.ui.Spinner progress = new com.kubo.ui.Spinner();
        progress.getStyleClass().add("connection-progress");
        connectingSessionButton = button;
        button.getStyleClass().add("session-connecting");
        button.setGraphic(progress);
        button.setGraphicTextGap(7);
        button.setText(t("connecting"));
    }

    private void hideSavedSessionProgress() {
        if (connectingSessionButton == null) {
            return;
        }
        connectingSessionButton.getStyleClass().remove("session-connecting");
        connectingSessionButton.setGraphic(null);
        connectingSessionButton.setText(t("connect"));
        connectingSessionButton = null;
    }

    private void setSessionActionsDisabled(boolean disabled) {
        sessionActions.forEach(button -> button.setDisable(disabled));
    }

    private void showStatus(String message, Tone tone) {
        // Beside the button only when something went wrong and the whole sentence has to be read; the
        // line along the bottom says everything else.
        statusLabel.setText(message);
        statusLabel.setVisible(tone == Tone.ERROR);
        statusLabel.setManaged(tone == Tone.ERROR);
        statusLine.show(switch (tone) {
            case PENDING -> StatusLine.Mode.BUSY;
            case OK -> StatusLine.Mode.OK;
            case ERROR -> StatusLine.Mode.ERROR;
            default -> StatusLine.Mode.IDLE;
        }, switch (tone) {
            case PENDING -> t("working");
            case OK -> t("connected");
            case ERROR -> t("failed");
            default -> t("ready");
        }, message);
    }

    private static SshTarget parseOrNull(String text) {
        try {
            return SshTarget.parse(text);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Removes the quotes Windows adds with "Copy as path".
     */
    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /** A sentence from another layer, started in lower case like every other line of the screen. */
    private static String lower(String sentence) {
        return sentence == null || sentence.isEmpty() ? ""
                : Character.toLowerCase(sentence.charAt(0)) + sentence.substring(1);
    }

    /** A line of the form: its word on the left, what it asks for on the right, with a rule under it. */
    private static HBox promptRow(String caption, Region input) {
        input.setMinWidth(0);
        input.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox row = line(caption, input);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("connection-prompt-row");
        return row;
    }

    /** A line of the form without a rule: its word on the left and what it holds. */
    private static HBox line(String caption, Node content) {
        Label key = label(caption, "fetch-key");
        // Room for the longest word of every language spoken: "mot de passe".
        key.setMinWidth(96);
        key.setPrefWidth(96);
        HBox row = new HBox(14, key, content);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static Button action(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    /** A choice drawn as the chips every other screen uses, lit when it is on. */
    private static ToggleButton chipToggle(String text) {
        ToggleButton toggle = new ToggleButton(text);
        toggle.getStyleClass().add("service-chip");
        toggle.setFocusTraversable(false);
        toggle.setMinWidth(Region.USE_PREF_SIZE);
        return toggle;
    }
}
