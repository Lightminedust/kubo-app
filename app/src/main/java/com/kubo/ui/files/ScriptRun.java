package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.connection.ServerConnection;
import com.kubo.files.FileBrowser;
import com.kubo.files.ShellQuote;
import com.kubo.shell.ShellSecrets;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The script run from its folder with the arguments typed, its output as it comes, a question it asks answered
 * in place, and a stop. It runs with a terminal, as it would in one: what it prints is what it would print. A
 * bash script tells, as it goes, the line it is on: its steps light up, and the editor marks the line.
 */
final class ScriptRun extends VBox {

    private static final Duration LONGEST = Duration.ofHours(2);
    /** What the run says of the line it is on, on the terminal, between what the script prints. */
    private static final Pattern MARK = Pattern.compile("\u001B]K;(\\d+)\u0007");
    private static final String MARK_START = "\u001B]K;";
    /**
     * Read by bash before the script, from a file that removes itself: before each command of the script itself,
     * its line goes to the terminal. Lines of files it sources are not its own and are left out.
     */
    private static final String[] FOLLOW = {
            "rm -f -- \"$BASH_ENV\" 2>/dev/null; unset BASH_ENV; set -T",
            "trap '[ \"${BASH_SOURCE[0]}\" = \"$0\" ] && printf \"\\033]K;%s\\007\" \"$LINENO\" 2>/dev/null >/dev/tty; :' DEBUG"
    };

    /** What the panel is told as the run goes. */
    interface Trace {
        /** @param followed true when the run will tell its lines */
        void began(boolean followed);

        /** @param fresh lines reached for the first time; @param now the line it is on */
        void reached(List<Integer> fresh, int now);

        void ended(boolean worked, String said);
    }

    private final ScriptPanel.Host host;
    private final FileBrowser browser;
    private final String path;
    private final ScriptStepsView steps;
    private final ScrollPane stepsPane;
    private final Trace trace;
    private String interpreter = "bash";

    private final TextField arguments = new TextField();
    private final CheckBox sudo = new CheckBox();
    private final Button start;
    private final Button stop;
    private final TextArea output = new TextArea();
    private final HBox answerRow = new HBox(8);
    private final Label state = ScriptPanel.quiet("");
    private TextInputControl answer;
    private volatile ServerConnection.Live live;
    private boolean running;
    private boolean followed;
    private Instant began;
    private final Set<Integer> seen = new HashSet<>();
    private int now;
    private String pending = "";

    ScriptRun(ScriptPanel.Host host, FileBrowser browser, String path, ScriptStepsView steps, Trace trace) {
        this.host = host;
        this.browser = browser;
        this.path = path;
        this.steps = steps;
        this.trace = trace;
        stepsPane = new ScrollPane(steps);
        stepsPane.setFitToWidth(true);
        stepsPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        stepsPane.getStyleClass().add("script-scroll");
        stepsPane.setMaxHeight(210);
        stepsPane.prefViewportHeightProperty().bind(steps.prefHeightProperty().map(height ->
                Math.min(height.doubleValue(), 210)));
        stepsPane.visibleProperty().bind(steps.visibleProperty());
        stepsPane.managedProperty().bind(steps.managedProperty());
        setSpacing(10);
        setPadding(new Insets(4, 16, 16, 16));
        arguments.setPromptText(t("arguments"));
        arguments.getStyleClass().add("script-field");
        arguments.setOnAction(event -> run());
        sudo.setText(t("with sudo"));
        sudo.getStyleClass().add("script-check");
        start = KuboCard.small(t("run"), this::run);
        stop = KuboCard.smallDanger(t("stop"), this::stop);
        stop.setDisable(true);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox buttons = new HBox(8, sudo, gap, stop, start);
        buttons.setAlignment(Pos.CENTER_LEFT);
        output.setEditable(false);
        output.setWrapText(true);
        output.getStyleClass().add("script-output");
        VBox.setVgrow(output, Priority.ALWAYS);
        answerRow.setAlignment(Pos.CENTER_LEFT);
        answerRow.setVisible(false);
        answerRow.setManaged(false);
        Label command = ScriptPanel.lineLabel("");
        command.getStyleClass().add("script-command");
        command.setWrapText(true);
        arguments.textProperty().addListener((observable, before, now) -> command.setText("$ " + commandText()));
        sudo.selectedProperty().addListener((observable, before, now) -> command.setText("$ " + commandText()));
        command.setText("$ " + commandText());
        getChildren().addAll(arguments, buttons, command, state, stepsPane, output, answerRow);
        refresh();
    }

    TextField argumentsField() {
        return arguments;
    }

    boolean running() {
        return running;
    }

    void setInterpreter(String interpreter) {
        this.interpreter = interpreter == null || interpreter.isBlank() ? "bash" : interpreter;
    }

    /** What is shown: the script through its shell, from its own folder, the arguments as typed. */
    String commandText() {
        String args = arguments.getText().strip();
        return "cd -- " + ShellQuote.quote(folder()) + " && " + (sudo.isSelected() ? "sudo -- " : "") + shell() + " "
                + ShellQuote.quote(file()) + (args.isEmpty() ? "" : " " + args);
    }

    /**
     * What is sent: the same, and for bash a file read before the script that has it tell its lines. The file
     * removes itself; when it cannot be made, the script runs all the same, untold.
     */
    String sentCommand() {
        if (!follows()) {
            return commandText();
        }
        StringBuilder made = new StringBuilder("{ kubo_t=$(mktemp 2>/dev/null) && printf '%s\\n'");
        for (String line : FOLLOW) {
            made.append(' ').append(ShellQuote.quote(line));
        }
        made.append(" > \"$kubo_t\" || kubo_t=; }");
        String args = arguments.getText().strip();
        String run = (sudo.isSelected() ? "sudo -- env BASH_ENV=\"$kubo_t\" " : "BASH_ENV=\"$kubo_t\" ") + shell() + " "
                + ShellQuote.quote(file()) + (args.isEmpty() ? "" : " " + args);
        return "cd -- " + ShellQuote.quote(folder()) + " && " + made + " && { " + run
                + "; kubo_s=$?; [ -z \"$kubo_t\" ] || rm -f -- \"$kubo_t\"; (exit $kubo_s); }";
    }

    private boolean follows() {
        return shell().equals("bash");
    }

    private String folder() {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    private String file() {
        return "./" + path.substring(path.lastIndexOf('/') + 1);
    }

    private String shell() {
        return interpreter.matches("bash|sh|dash|zsh|ksh|python3|python|perl|node|php|ruby") ? interpreter : "bash";
    }

    private void refresh() {
        start.setDisable(running || browser == null);
        start.setText(host.dirty() ? t("save and run") : t("run"));
        stop.setDisable(!running);
        arguments.setDisable(running);
        sudo.setDisable(running);
    }

    /** Called when the text changes: "run" becomes "save and run". */
    void textChanged() {
        if (!running) {
            refresh();
        }
    }

    private void run() {
        if (running || browser == null) {
            return;
        }
        if (host.dirty()) {
            start.setDisable(true);
            host.save(this::begin);
            return;
        }
        begin();
    }

    private void begin() {
        if (running) {
            return;
        }
        running = true;
        began = Instant.now();
        output.clear();
        seen.clear();
        now = 0;
        pending = "";
        followed = follows();
        state.setText(t("running…"));
        Worn.style(state, "-fx-text-fill: " + KuboCard.hex(KuboCard.CYAN) + ";");
        refresh();
        trace.began(followed);
        String command = sentCommand();
        Thread thread = new Thread(() -> {
            CommandEntry entry = browser.connection().execInteractive(command, line -> Platform.runLater(() -> said(line)),
                    handle -> live = handle, LONGEST);
            Platform.runLater(() -> ended(entry));
        }, "kubo-script-run");
        thread.setDaemon(true);
        thread.start();
    }

    private void said(ServerConnection.Line line) {
        String raw = pending + line.text();
        pending = "";
        boolean marked = false;
        if (followed && raw.indexOf('\u001B') >= 0) {
            // A mark cut in two by a pause: its start waits for the rest.
            int open = raw.lastIndexOf(MARK_START);
            if (open >= 0 && raw.indexOf('\u0007', open) < 0) {
                pending = raw.substring(open);
                raw = raw.substring(0, open);
            }
            List<Integer> fresh = new ArrayList<>();
            int last = 0;
            Matcher mark = MARK.matcher(raw);
            while (mark.find()) {
                try {
                    int at = Integer.parseInt(mark.group(1));
                    if (seen.add(at)) {
                        fresh.add(at);
                    }
                    last = at;
                } catch (NumberFormatException tooLong) {
                    // Not a line.
                }
            }
            if (last > 0) {
                marked = true;
                raw = MARK.matcher(raw).replaceAll("");
                if (last != now || !fresh.isEmpty()) {
                    now = last;
                    trace.reached(fresh, last);
                    keepInSight();
                }
            }
        }
        String text = ShellSecrets.mask(clean(raw));
        if (text.isEmpty() && line.waiting() && (marked || !pending.isEmpty())) {
            // Only marks, and a pause after them: no question is being asked.
            return;
        }
        output.appendText(text + (line.waiting() ? "" : "\n"));
        if (line.waiting()) {
            ask(text);
        }
    }

    /** The step the run is in stays in sight. */
    void keepInSight() {
        double y = steps.currentY();
        double content = steps.getHeight();
        double view = stepsPane.getViewportBounds().getHeight();
        if (y < 0 || content <= view || view <= 0) {
            return;
        }
        stepsPane.setVvalue(Math.max(0, Math.min(1, (y - view / 3) / (content - view))));
    }

    /** The script waits for an answer: a field for it, hidden when the question is a password. */
    private void ask(String question) {
        boolean secret = question.toLowerCase(Locale.ROOT).matches(".*(password|passphrase|mot de passe).*");
        answer = secret ? new PasswordField() : new TextField();
        answer.getStyleClass().add("script-field");
        HBox.setHgrow(answer, Priority.ALWAYS);
        Button send = KuboCard.small(t("send"), this::answer);
        if (answer instanceof TextField field) {
            field.setOnAction(event -> answer());
        }
        answerRow.getChildren().setAll(ScriptPanel.status("ASKS", KuboCard.CYAN), answer, send);
        answerRow.setVisible(true);
        answerRow.setManaged(true);
        Platform.runLater(answer::requestFocus);
    }

    private void answer() {
        ServerConnection.Live handle = live;
        if (handle == null || answer == null) {
            return;
        }
        char[] text = answer.getText().toCharArray();
        boolean secret = answer instanceof PasswordField;
        answer.clear();
        answerRow.setVisible(false);
        answerRow.setManaged(false);
        if (!secret) {
            output.appendText(ShellSecrets.mask(new String(text)) + "\n");
        } else {
            output.appendText("\n");
        }
        Thread thread = new Thread(() -> handle.answer(text), "kubo-script-answer");
        thread.setDaemon(true);
        thread.start();
    }

    private void stop() {
        ServerConnection.Live handle = live;
        if (handle != null) {
            stop.setDisable(true);
            state.setText(t("stopping…"));
            Thread thread = new Thread(handle::stop, "kubo-script-stop");
            thread.setDaemon(true);
            thread.start();
        }
    }

    private void ended(CommandEntry entry) {
        running = false;
        live = null;
        answerRow.setVisible(false);
        answerRow.setManaged(false);
        double seconds = Duration.between(began, Instant.now()).toMillis() / 1000.0;
        boolean worked = entry.success();
        String said = entry.ran() ? t("exit {0}", entry.exitCode()) : entry.error().strip();
        state.setText((worked ? "[  OK  ] " : "[ FAIL ] ") + said + "  ·  "
                + String.format(Locale.ROOT, "%.1f s", seconds));
        Worn.style(state, "-fx-text-fill: " + KuboCard.hex(worked ? KuboCard.GREEN : KuboCard.RED) + ";");
        refresh();
        trace.ended(worked, said);
        keepInSight();
    }

    /** Terminal escapes taken out: colours and cursor moves have no place in a text box. */
    static String clean(String text) {
        return text.replaceAll("\u001B\\[[0-9;?]*[A-Za-z]", "").replaceAll("\u001B\\][^\u0007]*\u0007", "")
                .replace("\r", "");
    }

    /** For previews: a followed run that reached these lines, the last the one it is on, still going or ended. */
    void showTrace(List<Integer> lines, String printed, int exit, double seconds) {
        trace.began(true);
        trace.reached(lines, lines.get(lines.size() - 1));
        output.setText(ShellSecrets.mask(printed));
        if (exit < 0) {
            state.setText(t("running…"));
            Worn.style(state, "-fx-text-fill: " + KuboCard.hex(KuboCard.CYAN) + ";");
            stop.setDisable(false);
            start.setDisable(true);
        } else {
            showSample(printed, exit, seconds);
            trace.ended(exit == 0, t("exit {0}", exit));
        }
    }

    /** For previews: output as if a run had printed it. */
    void showSample(String printed, int exit, double seconds) {
        output.setText(ShellSecrets.mask(printed));
        state.setText((exit == 0 ? "[  OK  ] " : "[ FAIL ] ") + t("exit {0}", exit) + "  ·  "
                + String.format(Locale.ROOT, "%.1f s", seconds));
        Worn.style(state, "-fx-text-fill: " + KuboCard.hex(exit == 0 ? KuboCard.GREEN : KuboCard.RED) + ";");
    }
}
