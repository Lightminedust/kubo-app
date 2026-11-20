package com.kubo.ui.docker;

import com.kubo.command.CommandEntry;
import com.kubo.docker.ContainerFiles;
import com.kubo.docker.DockerCommands;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.privilege.Privilege;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Pulse;
import com.kubo.ui.Tile;
import com.kubo.ui.scope.Format;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The Docker screen, laid out like the apps one: the containers grouped into stacks on the left, the container
 * picked on the right with what can be done to it, and under it its logs, a shell into it, or its files. Images
 * and networks take the left tile's place. Actions that need root go through {@link Privilege}, always after
 * asking.
 */
public final class DockerScope extends StackPane {

    /** The name this screen answers to in {@link com.kubo.command.Attention}. */
    public static final String ATTENTION = "DOCKER";

    private enum View { CONTAINERS, IMAGES, NETWORKS }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final Color RUNNING = Color.web("#35e0a1");
    private static final Color STOPPED = Color.web("#ff5a6e");
    private static final Color AMBER = Color.web("#ffb347");
    private static final Color PUBLIC = Color.web("#ff2d55");
    private static final Color INTERNAL = Color.web("#8a4dff");
    private static final Color LOCAL = Color.web("#8a8fb0");

    private final DockerService docker;
    private final DockerStatus status;
    private final Privilege privilege;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-docker");
        thread.setDaemon(true);
        return thread;
    });

    private final DockerCluster cluster = new DockerCluster();
    private final ImagesView imagesView = new ImagesView(this::removeImage, this::pruneImages);
    private final NetworksView networksView = new NetworksView();
    private final StackPane center = new StackPane();
    // The poll runs only while this window is the one in front. Every screen shares one connection and it
    // runs one command at a time, so a read from a window behind another one delays the click in front of it.
    // One quiet read at a time: docker stats alone takes a second or two, and on a slow server a read every three
    // seconds would queue faster than they come back.
    private final java.util.concurrent.atomic.AtomicBoolean quietOut = new java.util.concurrent.atomic.AtomicBoolean();
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(3), event -> {
        if (com.kubo.command.Attention.holds(ATTENTION) && quietOut.compareAndSet(false, true)) {
            refresh(false);
            // The worker runs one task after the other: this one runs once the read is over, however it ended.
            worker.execute(() -> quietOut.set(false));
        }
    }));

    private final Button containersTab = bar("containers");
    private final Button imagesTab = bar("images");
    private final Button networksTab = bar("networks");
    private final Pulse working = new Pulse();
    private final Label tally = new Label();
    private Tile leftTile;
    private Tile containerTile;
    private Tile consoleTile;

    // The line at the bottom
    private final Label statusMode = new Label("docker");
    private final Label statusMessage = new Label();
    private final Label readLabel = new Label();

    // The container picked
    private final Region square = new Region();
    private final Label nameLabel = new Label();
    private final Label stateWord = new Label();
    private final VBox facts = new VBox(7);
    private final Label imageValue = value();
    private final Label stateValue = value();
    private final Label restartValue = value();
    private final Label commandValue = value();
    private final Label idValue = value();
    private final VBox portsBox = new VBox(5);
    private final VBox mountsBox = new VBox(5);
    private final VBox envBox = new VBox(4);
    private final VBox pickedBox = new VBox(14);
    private final Label emptyPick = muted("pick a container on the left");

    // Actions
    private final Button startButton = bar("start");
    private final Button stopButton = bar("stop");
    private final Button restartButton = bar("restart");
    private final Button deleteButton = bar("delete");
    private final Button restartStackButton = bar("restart the stack");
    private final Label actionStatus = new Label();

    // Console
    private final VBox consoleOut = new VBox(2);
    private final ScrollPane consoleScroll = new ScrollPane(consoleOut);
    private final Label consoleSource = new Label();
    private final TextField execInput = new TextField();
    private final Button logsTab = bar("logs");
    private final Button shellTab = bar("shell");
    private final Button filesTab = bar("files");
    private HBox execRow;

    /** Holds the root button once the window hands over the session shared by every screen. */
    private final HBox rootSlot = new HBox();
    private View view = View.CONTAINERS;
    private DockerContainer selected;
    private final Set<String> revealed = new HashSet<>();

    /** What the tile under the container is showing. */
    private enum Console { LOGS, SHELL, FILES }

    private Console console = Console.LOGS;
    /** Where the container browser currently is, inside the container. */
    private String containerPath = "/";
    private boolean deleteArmed;
    private int busyCount;
    private StackPane overlay;
    /** Told once, when the first list of containers is on screen. */
    private Runnable onFirstRead = () -> { };

    /**
     * Builds the screen without a live service, for previews: pass the containers straight to the cluster.
     */
    DockerScope(DockerStatus status, List<DockerContainer> containers) {
        this(null, status, null);
        cluster.setContainers(containers);
        drawTally(containers);
    }

    public DockerScope(DockerService docker, DockerStatus status, Privilege privilege) {
        this.docker = docker;
        this.status = status;
        this.privilege = privilege;
        getStyleClass().add("scope-view");

        cluster.setVersion(status.version());
        cluster.setOnSelect(this::showContainer);
        cluster.setOnOpen(container -> {
            showContainer(container);
            setConsoleMode(Console.LOGS);
        });
        cluster.setOnRestartStack(this::restartStack);

        center.getChildren().addAll(cluster, imagesView, networksView);
        imagesView.setVisible(false);
        networksView.setVisible(false);

        VBox top = new VBox(buildBar(), buildActions());
        VBox layout = new VBox(top, buildBody(), buildStatus());
        VBox.setVgrow(layout.getChildren().get(1), Priority.ALWAYS);
        getChildren().add(layout);

        showContainer(null);
        poll.setCycleCount(Timeline.INDEFINITE);
    }

    /**
     * Gives this screen the session's root state, which puts the root button in its header.
     */
    public void setRootSession(com.kubo.privilege.RootSession session) {
        rootSlot.getChildren().setAll(new com.kubo.ui.RootButton(session,
                (command, done) -> worker.execute(() -> {
                    CommandEntry entry = docker.verify(command);
                    Platform.runLater(() -> done.accept(entry.success()));
                }),
                this::showOverlay, this::hideOverlay));
    }

    /**
     * Starts polling and reads the containers once now.
     */
    public void start() {
        refresh();
        poll.play();
    }

    /** Told once, when the first list of containers is on screen. */
    public void setOnFirstRead(Runnable onFirstRead) {
        this.onFirstRead = onFirstRead == null ? () -> { } : onFirstRead;
    }

    /**
     * Called when this window comes back to the front. Its poll was held back while it was behind, so it reads
     * once now rather than leaving the operator looking at a stale screen until the next tick.
     */
    public void resume() {
        refresh(false);
    }

    public void shutdown() {
        poll.stop();
        cluster.stop();
        if (privilege != null) {
            privilege.wipe();
        }
        worker.shutdownNow();
    }

    // Reading

    /** A refresh somebody asked for: the sweep, and the loader. */
    private void refresh() {
        refresh(true);
    }

    /**
     * @param manual true for a refresh somebody asked for, which shows it is reading; false for the quiet poll
     */
    private void refresh(boolean manual) {
        if (docker == null) {
            return;
        }
        if (manual) {
            busy(+1, "reading");
        }
        switch (view) {
            case CONTAINERS -> {
                if (manual) {
                    cluster.flash();
                    cluster.setLoading(true);
                }
                worker.execute(() -> {
                    List<DockerContainer> containers = docker.containers();
                    Platform.runLater(() -> {
                        if (manual) {
                            busy(-1, null);
                        }
                        cluster.setLoading(false);
                        cluster.setContainers(containers);
                        drawTally(containers);
                        onFirstRead.run();
                        onFirstRead = () -> { };
                        if (selected != null) {
                            containers.stream().filter(c -> c.id().equals(selected.id())).findFirst()
                                    .ifPresentOrElse(this::updateSelected, () -> showContainer(null));
                        }
                    });
                });
            }
            case IMAGES -> {
                if (manual) {
                    imagesView.showLoading();
                }
                worker.execute(() -> {
                    var images = docker.images();
                    Platform.runLater(() -> {
                        if (manual) {
                            busy(-1, null);
                        }
                        imagesView.setImages(images);
                    });
                });
            }
            case NETWORKS -> {
                if (manual) {
                    networksView.showLoading();
                }
                worker.execute(() -> {
                    var networks = docker.networks();
                    Platform.runLater(() -> {
                        if (manual) {
                            busy(-1, null);
                        }
                        networksView.setNetworks(networks);
                    });
                });
            }
        }
    }

    /** How many run and how many are down, in the bar, on the tile and in the line at the bottom. */
    private void drawTally(List<DockerContainer> containers) {
        long up = containers.stream().filter(c -> c.state().isRunning()).count();
        long unhealthy = containers.stream().filter(c -> c.health() == Health.UNHEALTHY).count();
        tally.setText(containers.size() + " containers  ·  " + up + " up"
                + (unhealthy > 0 ? "  ·  " + unhealthy + " unhealthy" : ""));
        if (view == View.CONTAINERS) {
            leftTile.setTag(up + " of " + containers.size() + " up");
        }
        long down = containers.size() - up;
        statusMode.getStyleClass().setAll("label", "status-mode", unhealthy > 0 || down > 0 ? "status-mode-error"
                : "status-mode-ok");
        statusMode.setText(unhealthy > 0 ? "unhealthy" : down > 0 ? "down" : "up");
        if (statusMessage.getUserData() == null) {
            statusMessage.setText(unhealthy > 0 ? unhealthy + (unhealthy == 1 ? " container fails" : " containers fail")
                    + " its health check" : down > 0 ? down + (down == 1 ? " container is" : " containers are")
                    + " not running" : "every container runs");
        }
        readLabel.setText("read " + CLOCK.format(Instant.now()));
    }

    private void updateSelected(DockerContainer container) {
        selected = container;
        Color colour = colour(container);
        stateValue.setText(container.state().name().toLowerCase(Locale.ROOT)
                + (container.health().isKnown() ? "  ·  " + container.health().name().toLowerCase(Locale.ROOT) : ""));
        stateValue.setStyle("-fx-text-fill: " + web(colour) + ";");
        square.setStyle("-fx-background-color: " + web(colour) + ";");
        stateWord.setText("●  " + (container.health().isKnown() ? container.health().name().toLowerCase(Locale.ROOT)
                : container.state().name().toLowerCase(Locale.ROOT)));
        stateWord.setStyle("-fx-text-fill: " + web(colour) + ";");
        show(restartStackButton, container.inStack());
        updateActions(container.state());
    }

    private void showContainer(DockerContainer container) {
        selected = container;
        deleteArmed = false;
        say(actionStatus, "", false);
        cluster.setBusy(Set.of());
        show(pickedBox, container != null);
        show(emptyPick, container == null);
        if (container == null) {
            containerTile.setTag("");
            portsBox.getChildren().clear();
            mountsBox.getChildren().clear();
            envBox.getChildren().clear();
            updateActions(null);
            consoleOut.getChildren().clear();
            consoleSource.setText("");
            return;
        }
        cluster.select(container.id());
        nameLabel.setText(container.name());
        containerTile.setTag(container.inStack() ? container.project() : "");
        imageValue.setText(container.image());
        idValue.setText(container.shortId() + (container.inStack() ? "  ·  " + container.project() + " / "
                + container.service() : ""));
        updateSelected(container);
        commandValue.setText("reading…");
        restartValue.setText("…");
        loadDetails(container);
        switch (console) {
            case LOGS -> loadLogs(container);
            case SHELL -> setConsoleMode(Console.SHELL);
            case FILES -> browse(container, "/");
        }
    }

    private void loadDetails(DockerContainer container) {
        if (docker == null) {
            return;
        }
        cluster.setBusy(Set.of(container.id()));
        worker.execute(() -> {
            ContainerDetails details = docker.inspect(container.id());
            Platform.runLater(() -> {
                if (selected == null || !selected.id().equals(container.id())) {
                    return;
                }
                cluster.setBusy(Set.of());
                if (details == null) {
                    commandValue.setText("–");
                    restartValue.setText("–");
                    return;
                }
                commandValue.setText(details.command().isEmpty() ? "–" : details.command());
                restartValue.setText(details.restartPolicy());
                fillPorts(details.ports());
                fillMounts(details.mounts());
                fillEnv(details.env());
            });
        });
    }

    private void fillPorts(List<PortMapping> ports) {
        portsBox.getChildren().clear();
        if (ports.isEmpty()) {
            portsBox.getChildren().add(muted("none"));
            return;
        }
        for (PortMapping port : ports) {
            Color colour = port.exposure() == Exposure.PUBLIC ? PUBLIC
                    : port.exposure() == Exposure.INTERNAL ? INTERNAL : LOCAL;
            Circle dot = new Circle(4, colour);
            String text = port.isPublished()
                    ? (port.hostIp().isEmpty() ? "0.0.0.0" : port.hostIp()) + ":" + port.hostPort()
                    + "  →  " + port.containerPort() + "/" + port.protocol()
                    : port.containerPort() + "/" + port.protocol();
            HBox row = new HBox(9, dot, valueOf(text));
            if (!port.isPublished()) {
                row.getChildren().add(KuboCard.pill("inside only", LOCAL));
            } else if (port.exposure() == Exposure.PUBLIC) {
                row.getChildren().add(KuboCard.pill("open to all", PUBLIC));
            }
            row.setAlignment(Pos.CENTER_LEFT);
            portsBox.getChildren().add(row);
        }
    }

    private void fillMounts(List<Mount> mounts) {
        mountsBox.getChildren().clear();
        if (mounts.isEmpty()) {
            mountsBox.getChildren().add(muted("none"));
            return;
        }
        for (Mount mount : mounts) {
            Label kind = KuboCard.pill(mount.isBind() ? "folder" : "volume", mount.isBind() ? AMBER : INTERNAL);
            Label text = valueOf(clip(mount.source()) + "  →  " + mount.destination());
            text.setWrapText(true);
            HBox row = new HBox(9, kind, text);
            if (!mount.readWrite()) {
                row.getChildren().add(KuboCard.pill("read only", LOCAL));
            }
            row.setAlignment(Pos.CENTER_LEFT);
            mountsBox.getChildren().add(row);
        }
    }

    private void fillEnv(List<EnvVar> env) {
        envBox.getChildren().clear();
        revealed.clear();
        if (env.isEmpty()) {
            envBox.getChildren().add(muted("none"));
            return;
        }
        for (EnvVar var : env) {
            envBox.getChildren().add(envRow(var));
        }
    }

    private HBox envRow(EnvVar var) {
        Label key = new Label(var.key());
        key.getStyleClass().add("env-key");
        key.setMinWidth(Region.USE_PREF_SIZE);
        Label value = new Label(displayEnv(var));
        value.getStyleClass().add("env-value");
        value.setWrapText(true);
        HBox.setHgrow(value, Priority.ALWAYS);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(8, key, value);
        row.setAlignment(Pos.TOP_LEFT);
        if (var.sensitive()) {
            Button eye = new Button();
            eye.setGraphic(com.kubo.ui.Glyph.of(com.kubo.ui.Glyph.Kind.EYE, 12, LOCAL));
            eye.getStyleClass().add("kicon-button");
            eye.setFocusTraversable(false);
            eye.setTooltip(new javafx.scene.control.Tooltip("show or hide the value"));
            eye.setOnAction(event -> {
                if (!revealed.add(var.key())) {
                    revealed.remove(var.key());
                }
                value.setText(displayEnv(var));
            });
            row.getChildren().add(eye);
        }
        return row;
    }

    private String displayEnv(EnvVar var) {
        return var.sensitive() && !revealed.contains(var.key()) ? var.masked() : var.value();
    }

    // Actions

    private void updateActions(ContainerState state) {
        boolean has = state != null;
        startButton.setDisable(!has || !state.canStart());
        stopButton.setDisable(!has || !state.canStop());
        restartButton.setDisable(!has || !state.isRunning());
        deleteButton.setDisable(!has);
        deleteButton.setText(deleteArmed ? "delete it, for good" : "delete");
    }

    private void act(String verb, java.util.function.Function<String, CommandEntry> action) {
        DockerContainer container = selected;
        if (container == null || docker == null) {
            return;
        }
        runWithRoot(() -> {
            setActionsBusy(true);
            cluster.setBusy(Set.of(container.id()));
            busy(+1, verb + " " + container.name());
            say(actionStatus, verb + " " + container.name() + "…", false);
            worker.execute(() -> {
                CommandEntry result = action.apply(container.id());
                Platform.runLater(() -> {
                    busy(-1, null);
                    setActionsBusy(false);
                    cluster.setBusy(Set.of());
                    if (result.success()) {
                        say(actionStatus, verb + ": done", false);
                        notice(container.name() + ": " + verb + " done", false);
                    } else {
                        say(actionStatus, problem(result), true);
                    }
                    refresh();
                });
            });
        });
    }

    private void delete() {
        if (!deleteArmed) {
            deleteArmed = true;
            updateActions(selected == null ? null : selected.state());
            say(actionStatus, "a container cannot be brought back: click again to delete it", true);
            return;
        }
        deleteArmed = false;
        act("delete", docker::remove);
        Platform.runLater(() -> showContainer(null));
    }

    private void restartStack(String project) {
        if (docker == null) {
            return;
        }
        // The stack's containers are read fresh from the daemon so a just-added one is included.
        runWithRoot(() -> {
            busy(+1, "restarting the stack " + project);
            worker.execute(() -> {
                List<String> stackIds = docker.containers().stream()
                        .filter(c -> project.equals(c.project())).map(DockerContainer::id).toList();
                if (stackIds.isEmpty()) {
                    Platform.runLater(() -> {
                        busy(-1, null);
                        notice("the stack " + project + " has no container", true);
                    });
                    return;
                }
                CommandEntry result = docker.restartStack(stackIds);
                Platform.runLater(() -> {
                    busy(-1, null);
                    notice(result.success() ? "the stack " + project + " restarted" : problem(result),
                            !result.success());
                    refresh();
                });
            });
        });
    }

    private void prune() {
        if (docker == null) {
            return;
        }
        runWithRoot(() -> {
            busy(+1, "freeing disk space");
            worker.execute(() -> {
                CommandEntry result = docker.prune();
                long freed = DockerCommands.parseReclaimed(result.output());
                Platform.runLater(() -> {
                    busy(-1, null);
                    notice(result.success() ? "freed " + Format.bytes(freed) : problem(result), !result.success());
                    refresh();
                });
            });
        });
    }

    private void showRun() {
        RunDialog dialog = new RunDialog((request, done) -> runWithRoot(() -> worker.execute(() -> {
            CommandEntry result = docker.run(request.image(), request.name(), request.ports());
            Platform.runLater(() -> {
                if (result.success()) {
                    done.accept(null);
                    hideOverlay();
                    notice("started " + request.image(), false);
                    refresh();
                } else {
                    done.accept(problem(result));
                }
            });
        })), this::hideOverlay);
        showOverlay(dialog);
    }

    private void removeImage(com.kubo.model.docker.DockerImage image) {
        runWithRoot(() -> {
            busy(+1, "removing " + image.reference());
            worker.execute(() -> {
                CommandEntry result = docker.removeImage(image.dangling() ? image.id() : image.reference());
                Platform.runLater(() -> {
                    busy(-1, null);
                    notice(result.success() ? "removed " + image.reference() : problem(result), !result.success());
                    refresh();
                });
            });
        });
    }

    private void pruneImages() {
        runWithRoot(() -> {
            busy(+1, "sweeping the dangling images");
            worker.execute(() -> {
                CommandEntry result = docker.pruneImages();
                long freed = DockerCommands.parseReclaimed(result.output());
                Platform.runLater(() -> {
                    busy(-1, null);
                    notice(result.success() ? "swept: freed " + Format.bytes(freed) : problem(result),
                            !result.success());
                    refresh();
                });
            });
        });
    }

    private void setActionsBusy(boolean busy) {
        for (Button button : new Button[]{startButton, stopButton, restartButton, deleteButton}) {
            button.setDisable(busy);
        }
        if (!busy && selected != null) {
            updateActions(selected.state());
        }
    }

    /** The pulse beside the actions: on while anything is out, with what was asked last. */
    private void busy(int by, String what) {
        busyCount = Math.max(0, busyCount + by);
        if (what != null) {
            working.setText(what);
        }
        working.setRunning(busyCount > 0);
    }

    // The tile under the container

    private void setConsoleMode(Console mode) {
        console = mode;
        for (Button tab : new Button[]{logsTab, shellTab, filesTab}) {
            tab.getStyleClass().remove("tab-on");
        }
        (mode == Console.SHELL ? shellTab : mode == Console.FILES ? filesTab : logsTab).getStyleClass().add("tab-on");
        consoleTile.setTitle(switch (mode) {
            case LOGS -> "logs";
            case SHELL -> "shell";
            case FILES -> "files";
        });
        consoleSource.setText(switch (mode) {
            case LOGS -> "the last 200 lines";
            case SHELL -> "docker exec: one command at a time";
            case FILES -> "read only";
        });
        show(execRow, mode == Console.SHELL);
        consoleOut.getChildren().clear();
        if (selected == null) {
            appendConsole("pick a container first", "prompt-meta");
            return;
        }
        switch (mode) {
            case LOGS -> loadLogs(selected);
            case SHELL -> appendConsole("runs one command inside " + selected.name() + ", without a terminal",
                    "prompt-meta");
            case FILES -> browse(selected, containerPath);
        }
    }

    /**
     * Lists one folder inside the selected container. Read only: Kubo shows what is in the image and what the
     * container has written since, and changes nothing; a container is meant to be rebuilt, not edited by hand.
     */
    private void browse(DockerContainer container, String path) {
        containerPath = path == null || path.isBlank() ? "/" : path;
        consoleOut.getChildren().clear();
        appendConsole("reading " + containerPath + "…", "prompt-meta");
        if (docker == null) {
            return;
        }
        String asked = containerPath;
        worker.execute(() -> {
            ContainerFiles.Listing listing = docker.browse(container.id(), asked);
            Platform.runLater(() -> {
                if (selected == null || !selected.id().equals(container.id()) || console != Console.FILES
                        || !asked.equals(containerPath)) {
                    return;
                }
                showListing(container, asked, listing);
            });
        });
    }

    private void showListing(DockerContainer container, String path, ContainerFiles.Listing listing) {
        consoleOut.getChildren().clear();
        consoleOut.getChildren().add(text(container.name() + "  ·  " + path, "prompt-command"));
        if (!path.equals("/")) {
            consoleOut.getChildren().add(row("↑  ..", "prompt-meta", () -> browse(container, parentOf(path))));
        }
        if (listing.failed()) {
            appendConsole(lower(listing.problem()), "card-problem");
            return;
        }
        for (RemoteEntry entry : listing.entries()) {
            String mark = entry.isDirectory() ? "▸ " : entry.type() == RemoteEntry.Type.LINK ? "→ " : "  ";
            String line = mark + entry.name() + (entry.isDirectory() ? "" : "   " + bytes(entry.sizeBytes()));
            if (entry.isDirectory()) {
                consoleOut.getChildren().add(row(line, "prompt-output", () -> browse(container, entry.path())));
            } else if (ContainerFiles.viewable(entry)) {
                consoleOut.getChildren().add(row(line, "prompt-output", () -> view(container, entry)));
            } else {
                consoleOut.getChildren().add(text(line, "prompt-meta"));
            }
        }
        if (listing.entries().isEmpty()) {
            appendConsole("this folder is empty", "prompt-meta");
        }
        if (listing.truncated()) {
            appendConsole("only the first " + ContainerFiles.MAX_ENTRIES + " are shown", "prompt-meta");
        }
    }

    private void view(DockerContainer container, RemoteEntry entry) {
        consoleOut.getChildren().clear();
        appendConsole("reading " + entry.path() + "…", "prompt-meta");
        worker.execute(() -> {
            ContainerFiles.FileRead read = docker.readInContainer(container.id(), entry.path());
            Platform.runLater(() -> {
                if (selected == null || !selected.id().equals(container.id()) || console != Console.FILES) {
                    return;
                }
                consoleOut.getChildren().clear();
                consoleOut.getChildren().add(row("↑  " + parentOf(entry.path()), "prompt-meta",
                        () -> browse(container, parentOf(entry.path()))));
                consoleOut.getChildren().add(text(entry.path(), "prompt-command"));
                if (read.failed()) {
                    appendConsole(lower(read.problem()), "card-problem");
                    return;
                }
                appendConsole(read.text().isBlank() ? "this file is empty" : read.text().stripTrailing(),
                        read.text().isBlank() ? "prompt-meta" : "prompt-output");
                if (entry.sizeBytes() >= ContainerFiles.MAX_VIEW_BYTES) {
                    appendConsole("only the first " + bytes(ContainerFiles.MAX_VIEW_BYTES) + " are shown",
                            "prompt-meta");
                }
            });
        });
    }

    /** A line of the tile you can click. */
    private Label row(String line, String styleClass, Runnable action) {
        Label label = text(line, styleClass);
        label.setCursor(javafx.scene.Cursor.HAND);
        label.setOnMouseClicked(event -> action.run());
        return label;
    }

    private static String bytes(long value) {
        if (value >= 1_048_576L) {
            return String.format(Locale.ROOT, "%.1f MB", value / 1_048_576.0);
        }
        if (value >= 1024) {
            return String.format(Locale.ROOT, "%.0f KB", value / 1024.0);
        }
        return value + " B";
    }

    private static String parentOf(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    private void loadLogs(DockerContainer container) {
        consoleOut.getChildren().clear();
        appendConsole("reading the last 200 lines…", "prompt-meta");
        if (docker == null) {
            return;
        }
        worker.execute(() -> {
            CommandEntry entry = docker.logs(container.id(), 200);
            Platform.runLater(() -> {
                if (selected == null || !selected.id().equals(container.id()) || console != Console.LOGS) {
                    return;
                }
                consoleOut.getChildren().clear();
                String out = entry.output().isBlank() ? entry.error() : entry.output();
                appendConsole(out.isBlank() ? "it has written nothing" : out.stripTrailing(),
                        out.isBlank() ? "prompt-meta" : "prompt-output");
            });
        });
    }

    private void runExec() {
        String command = execInput.getText().strip();
        if (command.isEmpty() || selected == null || docker == null) {
            return;
        }
        DockerContainer container = selected;
        execInput.clear();
        appendConsole(CLOCK.format(Instant.now()) + "  " + container.name() + " $ " + command, "prompt-command");
        execInput.setDisable(true);
        busy(+1, "running it in " + container.name());
        worker.execute(() -> {
            CommandEntry entry = docker.exec(container.id(), command);
            Platform.runLater(() -> {
                busy(-1, null);
                execInput.setDisable(false);
                if (!entry.output().isEmpty()) {
                    appendConsole(entry.output().stripTrailing(), "prompt-output");
                }
                if (!entry.error().isBlank()) {
                    appendConsole(entry.error().stripTrailing(), "prompt-error");
                }
                appendConsole("exit " + entry.exitCode() + "  ·  " + entry.duration().toMillis() + " ms", "prompt-meta");
                execInput.requestFocus();
            });
        });
    }

    private void appendConsole(String line, String styleClass) {
        Label block = new Label(line);
        block.getStyleClass().add(styleClass);
        block.setWrapText(true);
        block.setMinHeight(Region.USE_PREF_SIZE);
        consoleOut.getChildren().add(block);
        while (consoleOut.getChildren().size() > 400) {
            consoleOut.getChildren().remove(0);
        }
        Platform.runLater(() -> {
            consoleScroll.layout();
            consoleScroll.setVvalue(1);
        });
    }

    // Root

    private void runWithRoot(Runnable action) {
        if (docker != null && docker.needsRoot() && privilege.needsPassword()) {
            SudoPrompt prompt = new SudoPrompt(privilege,
                    (command, done) -> worker.execute(() -> {
                        CommandEntry entry = docker.verify(command);
                        Platform.runLater(() -> done.accept(entry.success()));
                    }),
                    () -> {
                        hideOverlay();
                        action.run();
                    },
                    this::hideOverlay);
            showOverlay(prompt);
        } else {
            action.run();
        }
    }

    private void showOverlay(Region card) {
        hideOverlay();
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        overlay = new StackPane(scrim, card);
        overlay.setMinSize(0, 0);
        overlay.setPadding(new Insets(24));
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        if (overlay != null) {
            overlay.getChildren().forEach(node -> {
                if (node instanceof RunDialog dialog) {
                    dialog.stopAnimation();
                }
            });
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    /** The line at the bottom: what happened last, kept until the next thing does. */
    private void notice(String text, boolean error) {
        statusMessage.setText(text);
        statusMessage.setUserData(Boolean.TRUE);
        statusMode.getStyleClass().setAll("label", "status-mode", error ? "status-mode-error" : "status-mode-ok");
        statusMode.setText(error ? "refused" : "done");
    }

    private void switchView(View next) {
        view = next;
        cluster.setVisible(next == View.CONTAINERS);
        imagesView.setVisible(next == View.IMAGES);
        networksView.setVisible(next == View.NETWORKS);
        for (Button tab : new Button[]{containersTab, imagesTab, networksTab}) {
            tab.getStyleClass().remove("tab-on");
        }
        (next == View.CONTAINERS ? containersTab : next == View.IMAGES ? imagesTab : networksTab)
                .getStyleClass().add("tab-on");
        leftTile.setTitle(switch (next) {
            case CONTAINERS -> "containers";
            case IMAGES -> "images";
            case NETWORKS -> "networks";
        });
        leftTile.setTag("");
        refresh();
    }

    // Building

    private HBox buildBar() {
        Label wordmark = com.kubo.ui.RootButton.wordmark();
        Label window = new Label("docker");
        window.getStyleClass().add("term-window");
        Label who = new Label(status.usable() ? "engine " + status.version()
                + (docker != null && docker.needsRoot() ? "  ·  through root" : "") : "docker is not usable here");
        who.getStyleClass().add("term-window-quiet");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        rootSlot.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(14, wordmark, window, who, spacer, rootSlot);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("term-bar");
        return bar;
    }

    private HBox buildActions() {
        containersTab.getStyleClass().add("tab-on");
        containersTab.setOnAction(event -> switchView(View.CONTAINERS));
        imagesTab.setOnAction(event -> switchView(View.IMAGES));
        networksTab.setOnAction(event -> switchView(View.NETWORKS));
        Button run = bar("run a container");
        run.getStyleClass().add("apps-lit");
        run.setOnAction(event -> showRun());
        Button free = bar("free space");
        free.setOnAction(event -> prune());
        Button reread = bar("re-read");
        reread.setOnAction(event -> refresh());
        Button help = bar("?");
        help.setOnAction(event -> showOverlay(new DockerHelp(this::hideOverlay)));
        Region rule = new Region();
        rule.getStyleClass().add("rail-separator");
        rule.setMinSize(1, 16);
        rule.setMaxSize(1, 16);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        working.setRunning(false);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, containersTab, imagesTab, networksTab, rule, reread, run, free, help, spacer,
                working, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    private HBox buildBody() {
        leftTile = new Tile("containers", center).accent("tile-cyan");
        leftTile.setMinWidth(520);
        HBox.setHgrow(leftTile, Priority.ALWAYS);

        // The container picked.
        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        nameLabel.getStyleClass().add("kpanel-name");
        nameLabel.setMinWidth(0);
        stateWord.getStyleClass().add("home-muted");
        stateWord.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox head = new HBox(10, square, nameLabel, gap, stateWord);
        head.setAlignment(Pos.CENTER_LEFT);
        commandValue.setWrapText(true);
        facts.getChildren().setAll(fact("image", imageValue), fact("state", stateValue), fact("restart", restartValue),
                fact("runs", commandValue), fact("id", idValue));

        startButton.setOnAction(event -> act("start", docker::start));
        stopButton.setOnAction(event -> act("stop", docker::stop));
        restartButton.setOnAction(event -> act("restart", docker::restart));
        deleteButton.getStyleClass().add("port-danger");
        deleteButton.setOnAction(event -> delete());
        restartStackButton.setOnAction(event -> {
            if (selected != null) {
                restartStack(selected.project());
            }
        });
        show(restartStackButton, false);
        HBox actions = new HBox(18, startButton, stopButton, restartButton, deleteButton, restartStackButton);
        actions.setAlignment(Pos.CENTER_LEFT);
        actionStatus.setWrapText(true);
        actionStatus.setMinHeight(Region.USE_PREF_SIZE);
        show(actionStatus, false);

        pickedBox.getChildren().setAll(new VBox(7, head, facts), rule(), new VBox(8, actions, actionStatus),
                part("ports", portsBox), part("volumes", mountsBox), part("environment", envBox));
        VBox column = new VBox(pickedBox, emptyPick);
        column.setMinWidth(0);
        ScrollPane pickedScroll = scroll(column);
        containerTile = new Tile("container", pickedScroll).accent("tile-violet");
        containerTile.setMinHeight(240);
        VBox.setVgrow(containerTile, Priority.ALWAYS);

        // Its logs, a shell into it, or its files.
        logsTab.getStyleClass().add("tab-on");
        logsTab.setOnAction(event -> setConsoleMode(Console.LOGS));
        shellTab.setOnAction(event -> setConsoleMode(Console.SHELL));
        filesTab.setOnAction(event -> setConsoleMode(Console.FILES));
        consoleSource.getStyleClass().add("home-muted");
        consoleSource.setMinWidth(0);
        Region tabGap = new Region();
        HBox.setHgrow(tabGap, Priority.ALWAYS);
        HBox tabs = new HBox(16, logsTab, shellTab, filesTab, tabGap, consoleSource);
        tabs.setAlignment(Pos.CENTER_LEFT);
        consoleScroll.setFitToWidth(true);
        consoleScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        consoleScroll.getStyleClass().add("track-scroll");
        VBox.setVgrow(consoleScroll, Priority.ALWAYS);
        Label sign = new Label("$");
        sign.getStyleClass().add("prompt-sign");
        execInput.getStyleClass().add("kfind");
        execInput.setPromptText("a command to run inside the container");
        execInput.setOnAction(event -> runExec());
        HBox.setHgrow(execInput, Priority.ALWAYS);
        execRow = new HBox(10, sign, execInput);
        execRow.setAlignment(Pos.CENTER_LEFT);
        show(execRow, false);
        VBox consoleBox = new VBox(8, tabs, consoleScroll, execRow);
        consoleTile = new Tile("logs", consoleBox).accent("tile-green");
        consoleTile.setMinHeight(200);
        consoleTile.setPrefHeight(300);
        VBox.setVgrow(consoleTile, Priority.ALWAYS);

        VBox right = new VBox(18, containerTile, consoleTile);
        right.setMinWidth(360);
        right.setPrefWidth(440);
        right.setMaxWidth(500);

        HBox body = new HBox(18, leftTile, right);
        body.getStyleClass().add("tiles");
        return body;
    }

    private HBox buildStatus() {
        statusMode.getStyleClass().addAll("status-mode", "status-mode-ok");
        statusMessage.getStyleClass().add("status-message");
        statusMessage.setMinWidth(0);
        readLabel.getStyleClass().add("status-fact");
        Label engine = new Label(status.usable() ? "engine " + status.version() : "no engine");
        engine.getStyleClass().add("status-fact");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox line = new HBox(14, statusMode, statusMessage, spacer, engine, readLabel);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("status-line");
        return line;
    }

    /** A part of the container tile: a small heading, then its rows. */
    private static VBox part(String name, Node rows) {
        Label title = new Label(name);
        title.getStyleClass().add("fetch-key");
        return new VBox(6, title, rows);
    }

    private static HBox fact(String key, Label value) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(62);
        value.setMinWidth(0);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        HBox row = new HBox(10, name, value);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static Region rule() {
        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        return rule;
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("track-scroll");
        return scroll;
    }

    private static Color colour(DockerContainer container) {
        if (container.health() == Health.UNHEALTHY) {
            return STOPPED;
        }
        if (container.health() == Health.STARTING) {
            return AMBER;
        }
        return container.state().isRunning() ? RUNNING : STOPPED;
    }

    private static Button bar(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        return button;
    }

    private static Label value() {
        Label label = new Label("–");
        label.getStyleClass().add("fetch-value");
        label.setMnemonicParsing(false);
        return label;
    }

    private static Label valueOf(String text) {
        Label label = value();
        label.setText(text);
        return label;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        return label;
    }

    private static Label text(String line, String styleClass) {
        Label label = new Label(line);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static void say(Label label, String line, boolean bad) {
        label.getStyleClass().setAll("label", bad ? "kstatus-problem" : "kstatus-note");
        label.setText(line);
        show(label, line != null && !line.isEmpty());
    }

    private static void show(Node node, boolean shown) {
        if (node != null) {
            node.setVisible(shown);
            node.setManaged(shown);
        }
    }

    private static String problem(CommandEntry entry) {
        String error = entry.error().strip();
        if (!error.isEmpty()) {
            return lower(error.lines().findFirst().orElse(""));
        }
        return entry.ran() ? "it ended with exit code " + entry.exitCode() : "it could not run";
    }

    private static String lower(String line) {
        if (line == null || line.isEmpty()) {
            return "";
        }
        if (line.length() > 1 && Character.isUpperCase(line.charAt(1))) {
            return line;
        }
        return Character.toLowerCase(line.charAt(0)) + line.substring(1);
    }

    private static String clip(String line) {
        return line.length() > 42 ? "…" + line.substring(line.length() - 41) : line;
    }

    private static String web(Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x",
                Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }

    // Previews reach in through these.

    DockerCluster cluster() {
        return cluster;
    }

    void selectForPreview(DockerContainer container, ContainerDetails details) {
        showContainer(container);
        commandValue.setText(details.command());
        restartValue.setText(details.restartPolicy());
        fillPorts(details.ports());
        fillMounts(details.mounts());
        fillEnv(details.env());
    }

    /**
     * Shows a container listing without a server, for previews.
     */
    void showFilesForPreview(String path, ContainerFiles.Listing listing) {
        setConsoleMode(Console.FILES);
        containerPath = path;
        showListing(selected, path, listing);
    }

    void showLogsForPreview(String line) {
        consoleOut.getChildren().clear();
        appendConsole(line, "prompt-output");
    }

    void showImagesForPreview(List<com.kubo.model.docker.DockerImage> images) {
        switchViewForPreview(View.IMAGES);
        imagesView.setImages(images);
    }

    void showNetworksForPreview(List<com.kubo.model.docker.DockerNetwork> networks) {
        switchViewForPreview(View.NETWORKS);
        networksView.setNetworks(networks);
    }

    private void switchViewForPreview(View next) {
        view = next;
        cluster.setVisible(next == View.CONTAINERS);
        imagesView.setVisible(next == View.IMAGES);
        networksView.setVisible(next == View.NETWORKS);
        leftTile.setTitle(next == View.IMAGES ? "images" : next == View.NETWORKS ? "networks" : "containers");
        leftTile.setTag("");
        for (Button tab : new Button[]{containersTab, imagesTab, networksTab}) {
            tab.getStyleClass().remove("tab-on");
        }
        (next == View.CONTAINERS ? containersTab : next == View.IMAGES ? imagesTab : networksTab)
                .getStyleClass().add("tab-on");
    }
}
