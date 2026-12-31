package com.kubo.ui.shell;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.i18n.Words;
import com.kubo.model.shell.Pm2Process;
import com.kubo.ui.Missed;
import com.kubo.ui.WorkTrail;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * What pm2 is running, as a table rather than as a drawing of one.
 *
 * <p>{@code pm2 list} prints a grid of box characters padded with spaces. Reading that back means counting
 * spaces and trusting that the next version of pm2 pads them identically, and it still would not give a
 * process id you could put a button on. {@code pm2 jlist} gives the same information already separated, so
 * every row here knows which process it is and a button on it can say so.
 */
public final class ProcessView extends VBox {

    private static final Duration READ = Duration.ofSeconds(20);
    private static final Duration ACT = Duration.ofSeconds(40);

    private final ServerConnection connection;
    private final CommandService commands;
    private final ObservableList<Pm2Process> rows = FXCollections.observableArrayList();
    private final ListView<Pm2Process> table = new ListView<>(rows);
    private final Label tally = new Label();
    private final Label status = new Label();
    private final WorkTrail trail = new WorkTrail();
    private final Button reread = rail("↻ " + caps(t("re-read")));
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-pm2");
        thread.setDaemon(true);
        return thread;
    });
    /** True once pm2 has said what it runs. */
    private boolean known;
    /** True while what is shown was not read again: the server did not answer. */
    private boolean unread;

    /**
     * @param connection null to build the view without a server, for the previews
     */
    public ProcessView(ServerConnection connection, CommandService commands) {
        this.connection = connection;
        this.commands = commands;
        getStyleClass().add("files-view");
        setSpacing(12);
        setPadding(new Insets(16, 26, 16, 26));

        Label mark = new Label("PM2");
        mark.getStyleClass().add("sheet-title");
        tally.getStyleClass().add("lede");
        status.getStyleClass().add("card-note");
        status.setWrapText(true);
        status.setVisible(false);
        status.setManaged(false);
        trail.setVisible(false);
        trail.setManaged(false);

        reread.setOnAction(event -> read());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, reread, spacer);
        actions.setAlignment(Pos.CENTER_LEFT);

        table.getStyleClass().add("logs-list");
        // Said once. Left to guess, the list measures the first row and draws every other one on top of it.
        table.setFixedCellSize(52);
        table.setCellFactory(view -> new Row());
        VBox.setVgrow(table, Priority.ALWAYS);

        getChildren().addAll(mark, tally, actions, trail, header(), table, status);
    }

    /** The column names, above the rows rather than repeated in every one of them. */
    private HBox header() {
        HBox row = new HBox(12,
                fixed("ID", 44), fixed(caps(t("name")), 200), fixed(caps(Words.context("pm2", "mode")), 110),
                fixed(caps(t("state")), 90), fixed(caps(t("restarts")), 90), fixed("CPU", 70),
                fixed(caps(t("memory")), 100), fixed(caps(t("up for")), 110));
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(0, 0, 2, 12));
        return row;
    }

    public void read() {
        if (connection == null) {
            return;
        }
        working(true, t("reading…"));
        worker.execute(() -> {
            CommandEntry entry = com.kubo.command.OnlyReading.of(() -> run("pm2 jlist", READ));
            List<Pm2Process> found = Pm2Process.parse(entry.output());
            Platform.runLater(() -> {
                working(false, null);
                if (!entry.ran()) {
                    unread(entry);
                    return;
                }
                answered();
                rows.setAll(found);
                counted();
            });
        });
    }

    /** Says how many there are, or nothing as long as nothing was read. */
    private void counted() {
        int up = (int) rows.stream().filter(Pm2Process::online).count();
        tally.setText(!known ? "" : rows.isEmpty() ? t("nothing running")
                : (rows.size() == 1 ? t("1 process") : t("{0} processes", rows.size())) + ", " + t("{0} online", up));
    }

    /** The server did not answer: what was read before stays, and it is asked again once the line is back. */
    private void unread(CommandEntry entry) {
        counted();
        say(t("not read: {0}", entry.error().isBlank() ? t("the server did not answer") : firstLine(entry)), true);
        unread = true;
        Missed.in(this, this::read);
    }

    private void answered() {
        known = true;
        Missed.over(this);
        if (unread) {
            unread = false;
            status.setVisible(false);
            status.setManaged(false);
        }
    }

    private void act(String verb, Pm2Process process) {
        working(true, switch (verb) {
            case "restart" -> t("restarting {0}", process.name());
            case "stop" -> t("stopping {0}", process.name());
            default -> t("starting {0}", process.name());
        });
        worker.execute(() -> {
            // The number, never the name. pm2 gives it, so nothing typed by anybody goes into this command.
            CommandEntry entry = run("pm2 " + verb + " " + process.id(), ACT);
            Platform.runLater(() -> {
                working(false, null);
                unread = false;
                say(!entry.success() ? "pm2 " + verb + " " + process.name() + ": " + firstLine(entry) : switch (verb) {
                    case "restart" -> t("{0} restarted", process.name());
                    case "stop" -> t("{0} stopped", process.name());
                    default -> t("{0} started", process.name());
                }, !entry.success());
                read();
            });
        });
    }

    private CommandEntry run(String command, Duration timeout) {
        Platform.runLater(() -> trail.add(command));
        CommandEntry entry = connection.exec(command, null, timeout);
        if (commands != null) {
            commands.add(entry, CommandService.Origin.MONITOR, false);
        }
        return entry;
    }

    private static String firstLine(CommandEntry entry) {
        String said = entry.error().isBlank() ? entry.output() : entry.error();
        return said.lines().findFirst().orElse("exit " + entry.exitCode());
    }

    private void working(boolean yes, String said) {
        reread.setDisable(yes);
        trail.setVisible(yes);
        trail.setManaged(yes);
        if (yes) {
            tally.setText(said);
            trail.start();
        } else {
            trail.finish();
        }
    }

    private void say(String text, boolean wrong) {
        status.setText(text);
        status.getStyleClass().setAll("label", wrong ? "card-problem" : "card-note");
        status.setVisible(true);
        status.setManaged(true);
    }

    public void shutdown() {
        worker.shutdownNow();
    }

    /** Only for the previews: the table with processes in it and no server behind it. */
    public void showForPreview(List<Pm2Process> found) {
        known = true;
        rows.setAll(found);
        counted();
    }

    /** Only for the previews: the server does not answer any more. */
    public void unreadForPreview(CommandEntry entry) {
        unread(entry);
    }

    static String caps(String words) {
        return words.toUpperCase(Words.french() ? java.util.Locale.FRENCH : java.util.Locale.ENGLISH);
    }

    /** A state of pm2, in the words of the screen; one that is not known is shown as pm2 writes it. */
    private static String state(String status) {
        return caps(switch (status) {
            case "online" -> t("online");
            case "stopped" -> t("stopped");
            case "errored" -> t("errored");
            case "stopping" -> t("stopping");
            case "launching" -> t("starting");
            default -> status;
        });
    }

    private static Button rail(String text) {
        Button button = new Button(text);
        button.getStyleClass().addAll("rail-button", "compact-button");
        button.setFocusTraversable(false);
        return button;
    }

    private static Label fixed(String text, double width) {
        Label label = new Label(text);
        label.getStyleClass().add("metric-label");
        label.setMinWidth(width);
        label.setPrefWidth(width);
        return label;
    }

    private static Label cell(String text, double width, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setMinWidth(width);
        label.setPrefWidth(width);
        return label;
    }

    /** A tenth of a percent matters at the bottom of the scale and nothing at the top. */
    private static String cpu(double share) {
        return share > 0 && share < 10
                ? String.format(java.util.Locale.ROOT, "%.1f%%", share) : Math.round(share) + "%";
    }

    /** How long something has been up, in the largest unit that still says something. */
    private static String since(Pm2Process process, Instant now) {
        Duration up = process.uptime(now);
        if (!process.online() || up.isZero()) {
            return "—";
        }
        long days = up.toDays();
        if (days > 0) {
            return t("{0}d {1}h", days, up.toHoursPart());
        }
        return up.toHours() > 0 ? t("{0}h {1}m", up.toHours(), up.toMinutesPart())
                : t("{0}m {1}s", up.toMinutes(), up.toSecondsPart());
    }

    private final class Row extends ListCell<Pm2Process> {

        @Override
        protected void updateItem(Pm2Process process, boolean empty) {
            super.updateItem(process, empty);
            setText(null);
            if (empty || process == null) {
                setGraphic(null);
                return;
            }
            Label state = cell(state(process.status()), 90,
                    process.online() ? "pm2-online" : process.broken() ? "pm2-broken" : "pm2-stopped");

            Button restart = rail(caps(t("restart")));
            restart.setOnAction(event -> act("restart", process));
            Button toggle = rail(caps(process.online() ? t("stop") : t("start")));
            toggle.getStyleClass().add(process.online() ? "danger-quiet" : "rail-button");
            toggle.setOnAction(event -> act(process.online() ? "stop" : "start", process));

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox row = new HBox(12,
                    cell(String.valueOf(process.id()), 44, "metric-value"),
                    cell(process.name(), 200, "pm2-name"),
                    cell(process.mode(), 110, "card-note"),
                    state,
                    cell(process.restarts() == 0 ? "—" : String.valueOf(process.restarts()), 90,
                            process.restarts() > 0 ? "pm2-restarts" : "card-note"),
                    cell(cpu(process.cpu()), 70, "card-note"),
                    cell(process.memory() == 0 ? "—" : Format.bytes(process.memory()), 100, "card-note"),
                    cell(since(process, Instant.now()), 110, "card-note"),
                    spacer, restart, toggle);
            row.setAlignment(Pos.CENTER_LEFT);
            // No left padding: the cell already has twelve, and the header outside the list has twelve.
            row.setPadding(new Insets(4, 8, 4, 0));
            setGraphic(row);
        }
    }
}
