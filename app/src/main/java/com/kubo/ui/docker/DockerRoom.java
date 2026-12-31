package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.DockerStatus;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Doors;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.util.function.Consumer;

/**
 * Docker in the containers window. It finds out whether Docker is installed and reachable, directly or through root,
 * and either shows its containers or says what is in the way, with the one thing to do about it.
 */
public final class DockerRoom extends StackPane {

    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession session;
    private final Doors doors;
    /** Reads again once root is on, when root is what was missing. */
    private final ChangeListener<Boolean> rootTurnedOn;
    /** Docker comes back by itself more often than not: a page that says it does not run looks again now and then. */
    private final PauseTransition later = new PauseTransition(javafx.util.Duration.seconds(8));
    private DockerScope scope;
    /** What the scope reads through. */
    private DockerService reached;
    /** Why there is no scope, as it was shown last. */
    private DockerStatus shownStatus;
    private boolean detecting;
    private boolean closed;
    private String wanted = "";
    private boolean on;
    private Consumer<String> onFirstRead = trouble -> { };

    public DockerRoom(ServerConnection connection, CommandService commands, RootSession session, Doors doors) {
        this.connection = connection;
        this.commands = commands;
        this.session = session;
        this.doors = doors;
        rootTurnedOn = (observable, before, now) -> {
            if (now && scope == null) {
                detect();
            }
        };
        if (session != null) {
            session.elevatedProperty().addListener(rootTurnedOn);
        }
        later.setOnFinished(event -> {
            if (on && scope == null) {
                look(false);
            }
        });
    }

    /** Told once something of it is on screen: the containers, or why there are none. */
    public void setOnFirstRead(Consumer<String> onFirstRead) {
        this.onFirstRead = onFirstRead;
    }

    /** Whether it is the one on screen. The first time, it looks for Docker. */
    public void shown(boolean now) {
        on = now;
        later.stop();
        if (scope != null) {
            scope.shown(now);
        } else if (now) {
            detect();
        }
    }

    /** Shows the stack of this folder, once Docker is there to say which it is. */
    public void wantStack(String folder) {
        if (scope != null) {
            scope.wantStack(folder);
        } else {
            wanted = folder;
        }
    }

    public void resume() {
        if (scope != null && on) {
            scope.resume();
        }
    }

    public void shutdown() {
        closed = true;
        later.stop();
        if (session != null) {
            session.elevatedProperty().removeListener(rootTurnedOn);
        }
        if (scope != null) {
            scope.shutdown();
        }
    }

    private void detect() {
        look(true);
    }

    /** @param asked somebody waits for it: it shows that it looks */
    private void look(boolean asked) {
        if (detecting || closed || connection == null) {
            return;
        }
        detecting = true;
        later.stop();
        if (asked) {
            ScreenFrame waiting = frame();
            waiting.begin(t("reading"));
            getChildren().setAll(waiting);
        }
        Thread thread = new Thread(() -> {
            DockerService service = new DockerService(connection, commands, session.privilege());
            DockerStatus status = service.detect();
            Platform.runLater(() -> {
                detecting = false;
                if (closed) {
                    return;
                }
                if (scope != null) {
                    if (status.usable() && service.needsRoot() == reached.needsRoot()) {
                        // It only missed one reading; the next one is on its way.
                        return;
                    }
                    scope.shutdown();
                    scope = null;
                } else if (!asked && status.equals(shownStatus)) {
                    lookLater();
                    return;
                }
                showFound(service, status);
            });
        }, "kubo-docker-detect");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Docker, or why there is none, each reason in its own words: an account Docker refuses is not a daemon that
     * does not run, and neither is a server that did not answer.
     */
    private void showFound(DockerService service, DockerStatus status) {
        shownStatus = status;
        if (status.availability() == DockerStatus.Availability.USABLE) {
            open(service, status);
            return;
        }
        getChildren().setAll(refused(status, connection.target().username()));
        if (status.availability() == DockerStatus.Availability.NO_ANSWER) {
            com.kubo.ui.Missed.in(this, this::detect);
        }
        lookLater();
        onFirstRead.accept(null);
    }

    private void lookLater() {
        if (on && shownStatus.availability() == DockerStatus.Availability.STOPPED) {
            later.playFromStart();
        }
    }

    private void open(DockerService service, DockerStatus status) {
        reached = service;
        scope = new DockerScope(service, status, session.privilege());
        DockerScope opened = scope;
        com.kubo.github.GitService git = new com.kubo.github.GitService(connection, commands, session);
        scope.setDoors(doors.row());
        scope.setRecognised(folder -> opened.showCard(new com.kubo.ui.github.RepoGlance(git, folder,
                () -> com.kubo.ui.github.GitHubWindow.openPath(connection, commands, session, folder, null),
                null, opened::hideCard)), (engine, container) ->
                com.kubo.ui.databases.DatabasesWindow.open(connection, commands, session, container));
        scope.wantStack(wanted);
        scope.setEditor((path, saved) -> com.kubo.ui.files.FilesWindow.edit(connection, commands, session, path,
                now -> Platform.runLater(saved)));
        scope.setOnFirstRead(() -> onFirstRead.accept(null));
        scope.setOnRefused(() -> look(false));
        scope.setOnWiring(() -> {
            com.kubo.session.Server server = com.kubo.session.Servers.of(connection);
            if (server != null) {
                server.openScreen("network:editor");
            }
        });
        scope.setServer(connection.target().host() + ":" + connection.target().port(), connection.target().username());
        scope.setConsole(new com.kubo.ui.ServerConsole(connection, commands, session, DockerScope.ATTENTION, CommandService.Origin.DOCKER,
                java.util.Set.of()));
        scope.setRootSession(session);
        getChildren().setAll(scope);
        scope.start();
        scope.shown(on);
    }

    private ScreenFrame refused(DockerStatus status, String account) {
        ScreenFrame frame = frame();
        Button again = KuboCard.small(t("re-read"), this::detect);
        VBox said = switch (status.availability()) {
            case ABSENT -> state(Glyph.Kind.BOX, KuboCard.GREY, t("no docker on this server"), "",
                    KuboCard.small(t("install"), () -> com.kubo.ui.tools.ToolBoard.open(connection, commands, session, "docker",
                            frame::showOverlay, frame::hideOverlay, this::detect).on(com.kubo.model.tools.Helper.DOCKER)));
            case NO_PERMISSION -> {
                // Docker runs and refuses this account: what it lacks, and the one way past it, or why there is none.
                String why = session.isPossible() ? t("not in the docker group") : t("not in the docker group")
                        + "  ·  " + session.unavailableReason();
                yield state(Glyph.Kind.LOCK, KuboCard.AMBER, t("{0} has no access to docker", account), why,
                        session.isPossible() ? new Node[]{frame.askRoot(), again} : new Node[]{again});
            }
            case STOPPED -> {
                Button start = KuboCard.small(t("start docker"), () -> startDocker(frame));
                start.setDisable(!session.isElevated());
                yield state(Glyph.Kind.POWER, KuboCard.RED, t("docker does not run"), t("its service is stopped"),
                        session.isElevated() || !session.isPossible() ? new Node[]{start, again}
                                : new Node[]{frame.askRoot(), start, again});
            }
            case NO_ANSWER -> state(Glyph.Kind.PULSE, KuboCard.RED, t("the server does not answer"), "", again);
            default -> state(Glyph.Kind.CROSS, KuboCard.RED, t("docker refused"), status.said(), again);
        };
        frame.setBody(new StackPane(said));
        return frame;
    }

    private static VBox state(Glyph.Kind sign, Color colour, String title, String why, Node... actions) {
        VBox box = Parts.empty(sign, colour, title, why, actions);
        box.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return box;
    }

    /** A page of this room while there is no Docker to show. */
    private ScreenFrame frame() {
        ScreenFrame frame = new ScreenFrame("docker");
        frame.setDoors(doors.row());
        if (session != null) {
            frame.setRootSession(session, (command, done) -> {
                Thread thread = new Thread(() -> {
                    CommandEntry entry = connection.exec(command.command(), command.input(), Duration.ofSeconds(20));
                    Platform.runLater(() -> done.accept(entry));
                }, "kubo-docker-root");
                thread.setDaemon(true);
                thread.start();
            }, () -> { });
        }
        return frame;
    }

    /** systemctl start docker, as root, then reads again. */
    private void startDocker(ScreenFrame frame) {
        if (!session.isElevated()) {
            return;
        }
        later.stop();
        frame.begin(t("starting docker"));
        frame.setDisable(true);
        Thread thread = new Thread(() -> {
            Privilege.Command rooted = session.privilege().asRoot("systemctl start docker");
            CommandEntry raw = connection.exec(rooted.command(), rooted.input(), Duration.ofSeconds(60));
            commands.add(new CommandEntry(raw.executedAt(), "systemctl start docker", true, raw.exitCode(),
                    raw.output(), raw.error(), raw.duration()), CommandService.Origin.DOCKER, false);
            Platform.runLater(this::detect);
        }, "kubo-docker-start");
        thread.setDaemon(true);
        thread.start();
    }

    /** Only for the previews: the page shown when Docker cannot be used. */
    static Region stateForPreview(DockerStatus status, RootSession session, String account) {
        Doors doors = new Doors(key -> { });
        doors.show(java.util.List.of(new Doors.Door("docker", "docker", "")), "docker");
        return new DockerRoom(null, null, session, doors).refused(status, account);
    }

    /** What one of the Docker commands reads, in a few words, or null for one not worth a line. */
    public static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.equals(com.kubo.docker.DockerCommands.STATUS)) {
            return "docker";
        }
        if (command.contains("@@list") || command.contains(com.kubo.docker.DockerCommands.LIST)) {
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
}
