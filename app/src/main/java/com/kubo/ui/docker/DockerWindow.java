package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.KuboApp;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.DockerStatus;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.ui.KuboWindow;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The Docker screen in its own window. On open it finds out whether Docker is installed and reachable — directly,
 * or through root — and either shows the cluster or explains why it cannot.
 */
public final class DockerWindow {

    private final Stage stage = new Stage();
    private final StackPane root = new StackPane();
    /** What the window shows under the journal: the screen, or why there is none. */
    private final StackPane content = new StackPane();
    /** From the moment the window opens until the containers are on screen, what is being asked. */
    private final com.kubo.ui.Journal journal = new com.kubo.ui.Journal(DockerWindow::words);
    private Runnable stopJournal = () -> { };
    private final SshConnection connection;
    private final CommandService commands;
    private DockerScope scope;

    private final com.kubo.privilege.RootSession rootSession;
    /** Reads again once root is on, when root is what was missing. */
    private final javafx.beans.value.ChangeListener<Boolean> rootTurnedOn = (observable, before, now) -> {
        if (now && scope == null) {
            detect();
        }
    };
    private StackPane overlay;
    private String previewAccount = "";

    public DockerWindow(SshConnection connection, CommandService commands, Runnable openLogs,
                        com.kubo.privilege.RootSession rootSession) {
        this.connection = connection;
        this.commands = commands;
        this.rootSession = rootSession;
        root.getStyleClass().add("scope-view");
        root.getChildren().addAll(content, journal);
        journal.start(t("reading"), connection.target().username() + "@" + connection.target().host());
        stopJournal = journal.follow(commands, CommandService.Origin.DOCKER);

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, root),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        stage.setScene(scene);
        stage.setTitle("Kubo — Docker — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "docker");
        stage.setMinWidth(Math.min(1000, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(620, screen.getHeight() - 48));
        com.kubo.ui.KuboWindow.maximize(stage);
        if (rootSession != null) {
            rootSession.elevatedProperty().addListener(rootTurnedOn);
        }
        stage.setOnHidden(event -> {
            if (rootSession != null) {
                rootSession.elevatedProperty().removeListener(rootTurnedOn);
            }
            stopJournal.run();
            if (scope != null) {
                scope.shutdown();
            }
        });
        detect();
    }

    private void detect() {
        if (!content.getChildren().isEmpty()) {
            com.kubo.ui.Pulse pulse = new com.kubo.ui.Pulse();
            pulse.setText(t("reading"));
            pulse.setRunning(true);
            pulse.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            content.getChildren().setAll(pulse);
        }
        Thread thread = new Thread(() -> {
            com.kubo.privilege.RootSession session = rootSession != null ? rootSession
                    : new com.kubo.privilege.RootSession(
                            RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
            Privilege privilege = session.privilege();
            DockerService service = new DockerService(connection, commands, privilege);
            DockerStatus status = service.detect();
            Platform.runLater(() -> {
                show(service, status, privilege, session);
                if (scope != null) {
                    scope.setRootSession(session);
                }
            });
        }, "kubo-docker-detect");
        thread.setDaemon(true);
        thread.start();
    }

    private void show(DockerService service, DockerStatus status, Privilege privilege,
                      com.kubo.privilege.RootSession session) {
        try {
            showFound(service, status, privilege, session);
        } finally {
            if (status.availability() != DockerStatus.Availability.USABLE) {
                journal.finish(com.kubo.i18n.Words.context("journal", "read"), null);
            }
        }
    }

    /**
     * Docker, or why there is none, each reason in its own words: an account Docker refuses is not a daemon that
     * does not run, and neither is a server that did not answer.
     */
    private void showFound(DockerService service, DockerStatus status, Privilege privilege,
                           com.kubo.privilege.RootSession session) {
        String account = connection == null ? previewAccount : connection.target().username();
        javafx.scene.control.Button again = action(t("re-read"), this::detect);
        switch (status.availability()) {
            case USABLE -> {
                scope = new DockerScope(service, status, privilege);
                DockerScope opened = scope;
                com.kubo.github.GitService git = new com.kubo.github.GitService(connection, commands, session);
                scope.setRecognised(folder -> opened.showCard(new com.kubo.ui.github.RepoGlance(git, folder,
                        () -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, session, folder, null),
                        null, opened::hideCard)), (engine, container) -> {
                            if (engine.equals("redis")) {
                                com.kubo.ui.SoftwareCard.openScreen(connection, com.kubo.model.tools.Software.Screen.REDIS);
                            } else {
                                com.kubo.ui.databases.DatabasesWindow.open(connection, commands, session, container);
                            }
                        });
                content.getChildren().setAll(scope);
                scope.setOnFirstRead(() -> journal.finish(com.kubo.i18n.Words.context("journal", "read"), null));
                scope.start();
            }
            case ABSENT -> state(com.kubo.ui.Glyph.Kind.BOX, com.kubo.ui.KuboCard.GREY, t("no docker on this server"), "",
                    action(t("install"), () -> com.kubo.ui.SoftwareCard.open(connection, commands, session,
                            this::showOverlay, this::hideOverlay)));
            case NO_PERMISSION -> {
                // Docker runs and refuses this account: what it lacks, and the one way past it, or why there is none.
                String why = session.isPossible() ? t("not in the docker group") : t("not in the docker group")
                        + "  ·  " + session.unavailableReason();
                state(com.kubo.ui.Glyph.Kind.LOCK, com.kubo.ui.KuboCard.AMBER, t("{0} has no access to docker", account),
                        why, session.isPossible() ? new javafx.scene.Node[]{rootButton(session), again}
                                : new javafx.scene.Node[]{again});
            }
            case STOPPED -> {
                javafx.scene.control.Button start = action(t("start docker"), () -> startDocker(session));
                start.setDisable(!session.isElevated());
                state(com.kubo.ui.Glyph.Kind.POWER, com.kubo.ui.KuboCard.RED, t("docker does not run"),
                        t("its service is stopped"), session.isElevated() || !session.isPossible()
                                ? new javafx.scene.Node[]{start, again}
                                : new javafx.scene.Node[]{rootButton(session), start, again});
            }
            case NO_ANSWER -> state(com.kubo.ui.Glyph.Kind.PULSE, com.kubo.ui.KuboCard.RED,
                    t("the server does not answer"), "", again);
            case OTHER -> state(com.kubo.ui.Glyph.Kind.CROSS, com.kubo.ui.KuboCard.RED, t("docker refused"),
                    status.said(), again);
        }
    }

    private void state(com.kubo.ui.Glyph.Kind sign, Color colour, String title, String why,
                       javafx.scene.Node... actions) {
        VBox box = com.kubo.ui.Parts.empty(sign, colour, title, why, actions);
        box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        content.getChildren().setAll(box);
    }

    private com.kubo.ui.RootButton rootButton(com.kubo.privilege.RootSession session) {
        return new com.kubo.ui.RootButton(session, (command, done) -> {
            Thread thread = new Thread(() -> {
                com.kubo.command.CommandEntry entry = connection.exec(command.command(), command.input(),
                        java.time.Duration.ofSeconds(20));
                Platform.runLater(() -> done.accept(entry));
            }, "kubo-docker-root");
            thread.setDaemon(true);
            thread.start();
        }, this::showOverlay, this::hideOverlay);
    }

    /** systemctl start docker, as root, then reads again. */
    private void startDocker(com.kubo.privilege.RootSession session) {
        if (!session.isElevated()) {
            return;
        }
        content.setDisable(true);
        Thread thread = new Thread(() -> {
            Privilege.Command rooted = session.privilege().asRoot("systemctl start docker");
            com.kubo.command.CommandEntry raw = connection.exec(rooted.command(), rooted.input(),
                    java.time.Duration.ofSeconds(60));
            commands.add(new com.kubo.command.CommandEntry(raw.executedAt(), "systemctl start docker", true,
                    raw.exitCode(), raw.output(), raw.error(), raw.duration()), CommandService.Origin.DOCKER, false);
            Platform.runLater(() -> {
                content.setDisable(false);
                detect();
            });
        }, "kubo-docker-start");
        thread.setDaemon(true);
        thread.start();
    }

    private static javafx.scene.control.Button action(String text, Runnable act) {
        javafx.scene.control.Button button = com.kubo.ui.KuboCard.ghost(text);
        button.setOnAction(event -> act.run());
        return button;
    }

    private void showOverlay(Region card) {
        hideOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        StackPane.setMargin(card, new Insets(24));
        root.getChildren().add(overlay);
    }

    private void hideOverlay() {
        if (overlay != null) {
            root.getChildren().remove(overlay);
            overlay = null;
        }
    }

    /** Only for the previews: the page shown when Docker cannot be used. */
    static Region stateForPreview(DockerStatus status, com.kubo.privilege.RootSession session, String account) {
        DockerWindow window = new DockerWindow(account, session);
        window.showFound(null, status, session.privilege(), session);
        return window.root;
    }

    private DockerWindow(String account, com.kubo.privilege.RootSession session) {
        this.connection = null;
        this.commands = null;
        this.rootSession = session;
        this.previewAccount = account;
        root.getStyleClass().add("scope-view");
        root.getChildren().add(content);
    }

    /** What one of the Docker commands reads, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.docker.DockerCommands.STATUS)) {
            return "docker";
        }
        if (command.contains(com.kubo.docker.DockerCommands.LIST)) {
            return t("containers");
        }
        if (command.contains(com.kubo.docker.DockerCommands.STATS)) {
            return t("figures");
        }
        if (command.contains(com.kubo.docker.DockerCommands.IMAGES)) {
            return t("images");
        }
        if (command.contains(com.kubo.docker.DockerCommands.NETWORKS)) {
            return t("networks");
        }
        if (command.contains("docker system df")) {
            return t("disk");
        }
        if (command.contains("docker network")) {
            return t("networks");
        }
        if (command.contains("docker logs")) {
            return t("logs");
        }
        if (command.contains("docker inspect")) {
            return t("container details");
        }
        return null;
    }

    public void show() {
        com.kubo.ui.Attentive.bind(stage, DockerScope.ATTENTION, () -> {
            if (scope != null) {
                scope.resume();
            }
        });
        stage.show();
        stage.toFront();
    }

    public boolean isShowing() {
        return stage.isShowing();
    }

    public void close() {
        stage.close();
    }
}
