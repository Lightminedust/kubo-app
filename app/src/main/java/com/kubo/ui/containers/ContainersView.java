package com.kubo.ui.containers;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ServerConnection;
import com.kubo.kubernetes.KubeService;
import com.kubo.machines.VmService;
import com.kubo.privilege.RootSession;
import com.kubo.ui.Doors;
import com.kubo.ui.Journal;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.docker.DockerRoom;
import com.kubo.ui.docker.DockerScope;
import com.kubo.ui.kubernetes.KubeScope;
import com.kubo.ui.machines.MachinesScope;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * The containers, the cluster and the virtual machines of a server in one window: each opens in the place of the
 * others, and a name stands in the bar only for what the server has.
 */
final class ContainersView extends StackPane {

    /** Which of the three are here: a name on a line for each. */
    static final String LOOK = "command -v docker >/dev/null 2>&1 && echo docker; "
            + "{ command -v kubectl || command -v k3s || command -v microk8s; } >/dev/null 2>&1 && echo kubernetes; "
            + "{ command -v pvesh || command -v virsh; } >/dev/null 2>&1 && echo machines; true";

    /** One of the three: what shows it, and how it lives in the window. */
    private record Room(Node view, java.util.function.Consumer<Boolean> shown, Runnable resume, Runnable shutdown) {
    }

    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession root;
    private final Doors doors = new Doors(this::open);
    private final StackPane place = new StackPane();
    private final Journal journal = new Journal(ContainersWindow::words);
    private final Runnable stopJournal;
    private final Map<String, Room> rooms = new LinkedHashMap<>();
    private List<String> here = List.of();
    private String wanted;
    private boolean closed;
    private boolean looking;
    /** Looks again by itself while the server has not said what it has: the question costs it nothing. */
    private final javafx.animation.PauseTransition later =
            new javafx.animation.PauseTransition(javafx.util.Duration.seconds(10));

    ContainersView(ServerConnection connection, CommandService commands, RootSession root, String wanted) {
        this.connection = connection;
        this.commands = commands;
        this.root = root;
        this.wanted = wanted;
        getStyleClass().add("scope-view");
        getChildren().addAll(place, journal);
        journal.start(t("reading"), connection.target().username() + "@" + connection.target().host());
        stopJournal = journal.follow(commands, CommandService.Origin.DOCKER, CommandService.Origin.KUBERNETES,
                CommandService.Origin.MACHINES);
        later.setOnFinished(event -> look());
        look();
    }

    /** Opens this door, once it is known that the server has what is behind it. */
    void want(String name) {
        if (name.isEmpty()) {
            return;
        }
        wanted = name;
        if (here.contains(name)) {
            open(name);
        } else if (!here.isEmpty()) {
            // Installed since, maybe: looked for again.
            look();
        }
    }

    void resume() {
        Room room = rooms.get(doors.open());
        if (room != null) {
            room.resume().run();
        }
    }

    void shutdown() {
        closed = true;
        later.stop();
        stopJournal.run();
        rooms.values().forEach(room -> room.shutdown().run());
    }

    /** Shows the stack of a folder, behind docker's door. */
    void wantStack(String folder) {
        if (dockerRoom == null) {
            stackFolder = folder;
        } else {
            dockerRoom.wantStack(folder);
        }
        want(ContainersWindow.DOCKER);
    }

    private DockerRoom dockerRoom;
    /** The folder whose stack to show, until docker's page is there to be told. */
    private String stackFolder = "";

    private void look() {
        if (looking || closed) {
            return;
        }
        looking = true;
        later.stop();
        RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.DOCKER);
        Thread thread = new Thread(() -> {
            String said;
            try {
                said = com.kubo.command.OnlyReading.of(() -> runner.run(LOOK, java.time.Duration.ofSeconds(20)))
                        .answered().output();
            } catch (RuntimeException failed) {
                Platform.runLater(() -> unread(failed.getMessage()));
                return;
            }
            List<String> found = said.lines().map(String::strip).filter(List.of(ContainersWindow.DOCKER,
                    ContainersWindow.KUBERNETES, ContainersWindow.MACHINES)::contains).toList();
            Platform.runLater(() -> found(found));
        }, "kubo-containers-look");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * The server did not say what it has. Docker's page stands meanwhile and tells for itself; the others are looked
     * for again, and the row of doors says that it is not whole.
     */
    private void unread(String why) {
        looking = false;
        if (closed) {
            return;
        }
        doors.unread(t("not read"), why, this::look);
        if (here.isEmpty()) {
            here = List.of(ContainersWindow.DOCKER);
            String asked = wanted;
            open(ContainersWindow.DOCKER);
            wanted = asked;
        }
        later.playFromStart();
        com.kubo.ui.Missed.in(this, this::look);
    }

    private void found(List<String> found) {
        looking = false;
        if (closed) {
            return;
        }
        doors.unread("", "", () -> { });
        // None of the three: docker's page says so, and installs it.
        here = found.isEmpty() ? List.of(ContainersWindow.DOCKER) : found;
        String open = doors.open();
        open(here.contains(wanted) ? wanted : here.contains(open) ? open : here.get(0));
    }

    private void open(String key) {
        wanted = "";
        List<Doors.Door> all = new ArrayList<>();
        here.forEach(name -> all.add(new Doors.Door(name, t(name), "")));
        Room room = rooms.computeIfAbsent(key, this::make);
        rooms.forEach((name, one) -> {
            if (one != room) {
                one.shown().accept(false);
            }
        });
        doors.show(all, key);
        if (place.getChildren().size() != 1 || place.getChildren().get(0) != room.view()) {
            place.getChildren().setAll(room.view());
        }
        room.shown().accept(true);
    }

    private Room make(String key) {
        return switch (key) {
            case ContainersWindow.KUBERNETES -> kubernetes();
            case ContainersWindow.MACHINES -> machines();
            default -> {
                DockerRoom docker = new DockerRoom(connection, commands, root, doors);
                docker.setOnFirstRead(this::read);
                dockerRoom = docker;
                docker.wantStack(stackFolder);
                stackFolder = "";
                yield new Room(docker, docker::shown, docker::resume, docker::shutdown);
            }
        };
    }

    private Room kubernetes() {
        RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.KUBERNETES);
        KubeScope[] scope = new KubeScope[1];
        scope[0] = new KubeScope(new KubeService(runner), () -> software(scope[0]), DockerScope.ATTENTION,
                connection.target().toString());
        scope[0].setDoors(doors.row());
        scope[0].setOnFirstRead(this::read);
        scope[0].setRootSession(root, RootButton.verifyWith(checks("kubernetes"), runner::verify),
                scope[0]::rootChanged);
        return new Room(scope[0], scope[0]::shown, scope[0]::resume, scope[0]::shutdown);
    }

    private Room machines() {
        RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.MACHINES);
        MachinesScope scope = new MachinesScope(new VmService(runner), connection.target().toString());
        scope.setDoors(doors.row());
        scope.setSoftware(() -> software(scope));
        scope.setOnFirstRead(this::read);
        scope.setOnSession(this::session);
        scope.setRootSession(root, RootButton.verifyWith(checks("machines"), runner::verify), scope::rootChanged);
        return new Room(scope, scope::shown, scope::resume, scope::shutdown);
    }

    /** A session on a machine of this server: the one already known at its address, or a link from here to it. */
    private void session(String address) {
        com.kubo.session.Server there = com.kubo.session.Servers.at(address);
        com.kubo.session.Server here = com.kubo.session.Servers.of(connection);
        if (there != null) {
            com.kubo.session.Servers.show(there);
        } else if (here != null) {
            here.openScreen("link:" + address);
        }
    }

    private void software(ScreenFrame over) {
        com.kubo.ui.tools.ToolBoard.open(connection, commands, root, "docker", over::showOverlay, over::hideOverlay, () -> { });
    }

    private static Executor checks(String name) {
        return task -> {
            Thread thread = new Thread(task, "kubo-" + name + "-root");
            thread.setDaemon(true);
            thread.start();
        };
    }

    /** Something is on screen: the journal of the opening is over. */
    private void read(String trouble) {
        if (journal.active()) {
            journal.finish(com.kubo.i18n.Words.context("journal", "read"), trouble);
        }
    }
}
