package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ServerConnection;
import com.kubo.command.CommandService;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.tasks.TaskService;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Screen;
import javafx.stage.Stage;

/**
 * The scheduled tasks in their own window, with the journal saying what is asked until the first reading lands.
 */
public final class TasksWindow {

    /** One window per server, so every screen that opens it for that server opens the same one. */
    private static final java.util.Map<ServerConnection, TasksWindow> SHARED = new java.util.IdentityHashMap<>();

    private final Stage stage = new Stage();
    /** Closed while the server was still being asked: its screen is not made any more, nothing would ever stop it. */
    private boolean closed;
    private final ServerConnection connection;
    private String wanted;
    private boolean read;
    private final java.util.List<java.util.function.Consumer<TasksScope>> waiting = new java.util.ArrayList<>();
    private final StackPane root = new StackPane();
    private final StackPane content = new StackPane();
    private final com.kubo.ui.Journal journal = new com.kubo.ui.Journal(TasksWindow::words);
    private final Runnable stopJournal;
    private TasksScope scope;

    /**
     * Shows the tasks window of this server, opening it when it is not there yet.
     *
     * @param task the task to pick in it, by key or by title, or null to leave the choice alone
     */
    public static void open(ServerConnection connection, CommandService commands, RootSession rootSession,
                            String task) {
        TasksWindow shared = SHARED.get(connection);
        if (shared == null || !shared.isShowing()) {
            if (shared != null) {
                shared.close();
            }
            shared = new TasksWindow(connection, commands, rootSession);
            SHARED.put(connection, shared);
        }
        shared.prefer(task);
        shared.show();
    }

    /** Shows the tasks window with the card for a new task open on it. */
    public static void openNewTask(ServerConnection connection, CommandService commands, RootSession rootSession) {
        open(connection, commands, rootSession, null);
        SHARED.get(connection).whenRead(TasksScope::newTask);
    }

    /** Runs once the screen has read the server: now when it has. */
    private void whenRead(java.util.function.Consumer<TasksScope> action) {
        if (scope != null && read) {
            action.accept(scope);
        } else {
            waiting.add(action);
        }
    }

    /** Closes this server's tasks window, when the server is left. */
    public static void closeShared(ServerConnection connection) {
        TasksWindow shared = SHARED.remove(connection);
        if (shared != null) {
            shared.close();
        }
    }

    private void prefer(String task) {
        if (task == null) {
            return;
        }
        wanted = task;
        if (scope != null) {
            scope.prefer(task);
        }
    }

    public TasksWindow(ServerConnection connection, CommandService commands, RootSession rootSession) {
        this.connection = connection;
        root.getStyleClass().add("scope-view");
        root.getChildren().addAll(content, journal);
        String who = connection.target().username() + "@" + connection.target().host();
        journal.start(t("reading"), who);
        stopJournal = journal.follow(commands, CommandService.Origin.TASKS);

        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Scene scene = new Scene(KuboWindow.install(stage, Scenery.behind(root)),
                Math.min(1400, screen.getWidth() - 32), Math.min(860, screen.getHeight() - 48), Color.web("#050508"));
        stage.setScene(scene);
        stage.setTitle("Kubo — " + com.kubo.i18n.Words.t("tasks") + " — " + connection.target());
        com.kubo.session.Servers.bind(stage, com.kubo.session.Servers.of(connection), "tasks");
        stage.setMinWidth(Math.min(1040, screen.getWidth() - 32));
        stage.setMinHeight(Math.min(620, screen.getHeight() - 48));
        KuboWindow.maximize(stage);
        stage.setOnHidden(event -> {
            closed = true;
            SHARED.remove(connection, this);
            stopJournal.run();
            if (scope != null) {
                scope.shutdown();
            }
        });

        Thread thread = new Thread(() -> {
            RootSession session = rootSession != null ? rootSession
                    : new RootSession(RootAccess.parse(connection.read(RootAccess.DETECT).output()));
            TaskService service = new TaskService(connection, commands, session.privilege());
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                scope = new TasksScope(service);
                scope.setRootSession(session);
                TasksScope created = scope;
                scope.setOnFirstRead(() -> {
                    journal.finish(com.kubo.i18n.Words.context("journal", "read"), null);
                    read = true;
                    waiting.forEach(action -> action.accept(created));
                    waiting.clear();
                });
                // A file a task is made of opens in Kubo's editor, on this connection; a look at it stays here.
                TasksScope opened = scope;
                scope.setEditor(path -> com.kubo.ui.files.FilesWindow.edit(connection, commands, session, path,
                        saved -> opened.resume()));
                if (wanted != null) {
                    scope.prefer(wanted);
                }
                content.getChildren().setAll(scope);
                scope.start();
            });
        }, "kubo-tasks-open");
        thread.setDaemon(true);
        thread.start();
    }

    /** What one of the tasks commands reads, in a few words, or null for one not worth a line. */
    static String words(String command) {
        if (command == null) {
            return null;
        }
        if (command.contains("read the scheduled tasks")) {
            return t("crontabs and timers");
        }
        if (command.contains("look at how the tasks went")) {
            return t("how they went");
        }
        return command.contains("look at what the tasks use and write") ? t("what they use and write") : null;
    }

    public void show() {
        com.kubo.ui.Attentive.bind(stage, TasksScope.ATTENTION, () -> {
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
