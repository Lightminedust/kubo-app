package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileBrowser;
import com.kubo.files.ShellQuote;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.TasksReport;
import com.kubo.tasks.Crontab;
import com.kubo.tasks.TaskService;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.tasks.NextRuns;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When the script runs, from cron: each line that runs it drawn as its days and hours, paused, run again or
 * removed in place; a new line made from a few choices, its log kept where it is read back. What is written is a
 * plain cron line, the same a terminal would write.
 */
final class ScriptSchedule extends VBox {

    private static final Pattern LOG = Pattern.compile(">>?\\s*(\"[^\"]+\"|'[^']+'|[^\\s;&|]+)");

    private final FileBrowser browser;
    private final ExecutorService worker;
    private final String path;
    private final String name;
    private String interpreter = "bash";

    private TasksReport report;
    private boolean loading;
    private boolean busy;
    private String problem = "";
    private final VBox lines = new VBox(10);
    private final VBox form = new VBox(10);
    private final Label state = ScriptPanel.quiet("");

    // The form
    private final ToggleGroup when = new ToggleGroup();
    private final TextField time = new TextField("03:00");
    private final ComboBox<DayOfWeek> day = new ComboBox<>();
    private final TextField dayOfMonth = new TextField("1");
    private final TextField minutes = new TextField("15");
    private final TextField expression = new TextField("0 3 * * *");
    private final TextField arguments = new TextField();
    private final CheckBox keepLog = new CheckBox();
    private final TextField logPath = new TextField();
    private final ToggleGroup whose = new ToggleGroup();
    private final Label preview = ScriptPanel.lineLabel("");
    private final Label formProblem = ScriptPanel.quiet("");
    private NextRuns strip;
    private final Button add;

    ScriptSchedule(FileBrowser browser, ExecutorService worker, String path) {
        this.browser = browser;
        this.worker = worker;
        this.path = path;
        this.name = path.substring(path.lastIndexOf('/') + 1);
        setSpacing(16);
        setPadding(new Insets(4, 16, 18, 16));
        add = KuboCard.small(t("add to cron"), this::addLine);
        buildForm();
        getChildren().setAll(state);
    }

    void setInterpreter(String interpreter) {
        this.interpreter = interpreter == null || interpreter.isBlank() ? "bash" : interpreter;
        refreshPreview();
    }

    /** Reads cron the first time the tab is shown. */
    void open() {
        if (report == null && !loading) {
            load();
        }
    }

    /** For previews: a reading already made. */
    void showReport(TasksReport sample) {
        report = sample;
        rebuild();
    }

    private void load() {
        load("");
    }

    /** Reads cron again; what a write just said stays shown unless the reading itself fails. */
    private void load(String kept) {
        if (browser == null || loading) {
            return;
        }
        loading = true;
        problem = kept;
        rebuild();
        worker.execute(() -> {
            TasksReport read;
            String failed = "";
            try {
                read = browser.tasks().read();
            } catch (RuntimeException e) {
                read = null;
                failed = e.getMessage() == null ? t("the server did not answer") : e.getMessage();
            }
            TasksReport done = read;
            String said = failed;
            Platform.runLater(() -> {
                loading = false;
                report = done;
                problem = said.isEmpty() ? kept : said;
                rebuild();
            });
        });
    }

    /** The cron lines that run this script: by its path, or by its name after a cd. */
    List<CronJob> jobs() {
        if (report == null) {
            return List.of();
        }
        Pattern byName = Pattern.compile("(^|[\\s/;&|'\"])" + Pattern.quote(name) + "($|[\\s;&|'\"])");
        return report.cron().stream()
                .filter(job -> job.command().contains(path) || byName.matcher(job.command()).find()).toList();
    }

    private void rebuild() {
        List<Node> shown = new ArrayList<>();
        HBox head = new HBox(8);
        head.setAlignment(Pos.CENTER_LEFT);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Button reload = KuboCard.smallQuiet(t("read again"), this::load);
        reload.setDisable(loading || busy || browser == null);
        if (loading) {
            state.setText(t("reading cron…"));
        } else if (!problem.isEmpty()) {
            state.setText(problem);
        } else if (report == null) {
            state.setText(t("not read yet"));
        } else {
            List<CronJob> jobs = jobs();
            state.setText(jobs.isEmpty() ? t("no cron line runs it") : jobs.size() == 1 ? t("1 cron line runs it")
                    : t("{0} cron lines run it", jobs.size()));
        }
        head.getChildren().addAll(state, gap, reload);
        shown.add(head);
        if (report != null && !loading) {
            lines.getChildren().clear();
            for (CronJob job : jobs()) {
                lines.getChildren().add(jobBlock(job));
            }
            if (!lines.getChildren().isEmpty()) {
                shown.add(lines);
            }
            refreshWhose();
            shown.add(section(t("run it on a schedule"), form));
            refreshPreview();
        }
        getChildren().setAll(shown);
    }

    private Node jobBlock(CronJob job) {
        CronSchedule schedule = job.parsedSchedule();
        String words = schedule == null ? job.schedule() : TaskWords.when(schedule, job.env(), report);
        Label title = ScriptPanel.lineLabel(words);
        title.getStyleClass().add("script-strong");
        Label where = ScriptPanel.quiet(job.user() + "  ·  " + (job.source().kind() == CronSource.Kind.USER
                ? t("crontab of {0}", job.source().name()) : job.source().name()));
        HBox top = new HBox(8, ScriptPanel.status(job.off() ? "OFF" : "ON", job.off() ? KuboCard.GREY : KuboCard.GREEN),
                title);
        top.setAlignment(Pos.CENTER_LEFT);
        NextRuns drawn = new NextRuns(report).unnamed();
        drawn.show(schedule, job.env());
        // Paused, or at a time nobody can tell, it has no next run.
        Parts.show(drawn, schedule != null && !job.off() && report.zone(job.env()) != null);
        Label command = ScriptPanel.lineLabel(job.schedule() + "  " + job.command());
        command.setWrapText(true);
        command.setMinHeight(Region.USE_PREF_SIZE);
        command.setMaxWidth(Double.MAX_VALUE);
        command.getStyleClass().add("script-command");

        Button pause = KuboCard.smallQuiet(job.off() ? t("resume") : t("pause"),
                () -> change(job, job.off() ? Crontab.Change.ON : Crontab.Change.OFF));
        Button remove = KuboCard.smallDanger(t("remove"), () -> change(job, Crontab.Change.DELETE));
        pause.setDisable(busy);
        remove.setDisable(busy);
        FlowPane actions = new FlowPane(8, 6, pause, remove);
        VBox block = new VBox(8, top, where, drawn, command);
        String log = logOf(job.command());
        if (log != null) {
            VBox tail = new VBox(4);
            Button read = KuboCard.smallQuiet(t("last lines of {0}", shortPath(log)), () -> { });
            read.setOnAction(event -> readLog(log, owner(job), tail, read));
            actions.getChildren().add(read);
            block.getChildren().addAll(actions, tail);
        } else {
            block.getChildren().add(actions);
        }
        block.getStyleClass().add("script-block");
        return block;
    }

    private static String shortPath(String log) {
        return log.length() > 34 ? "…" + log.substring(log.length() - 33) : log;
    }

    /** The file a cron line's output goes to, from its ">>" or ">". */
    static String logOf(String command) {
        Matcher matcher = LOG.matcher(command);
        String found = null;
        while (matcher.find()) {
            String target = matcher.group(1).replace("\"", "").replace("'", "");
            if (!target.startsWith("&") && !target.equals("/dev/null")) {
                found = target;
            }
        }
        return found;
    }

    /** Whose crontab a line is in: its $HOME is that account's. */
    private static String owner(CronJob job) {
        return job.source().kind() == CronSource.Kind.USER ? job.source().name() : job.user();
    }

    private void readLog(String log, String owner, VBox into, Button button) {
        button.setDisable(true);
        into.getChildren().setAll(ScriptPanel.quiet(t("reading {0}…", log)));
        boolean fromHome = log.startsWith("$HOME/") || log.startsWith("~/");
        String rest = log.replaceFirst("^(\\$HOME|~)/", "");
        worker.execute(() -> {
            // $HOME is the home of the crontab's owner, found by the server: read as root, it is not Kubo's.
            var entry = fromHome && owner != null && owner.matches("[a-z_][a-z0-9_.-]*\\$?")
                    ? browser.tailInHome(owner, rest, 20) : browser.tail(log, 20);
            Platform.runLater(() -> {
                button.setDisable(false);
                Label text = ScriptPanel.lineLabel(entry.success() ? (entry.output().isBlank() ? t("empty")
                        : entry.output().stripTrailing()) : com.kubo.files.FileCommands.problem(entry).strip());
                text.setWrapText(true);
                text.getStyleClass().add("script-output-lines");
                into.getChildren().setAll(text);
            });
        });
    }

    /** Turns a line off, on again, or removes it; cron is read again after. */
    private void change(CronJob job, Crontab.Change change) {
        if (busy) {
            return;
        }
        busy = true;
        state.setText(t("writing cron…"));
        rebuild();
        state.setText(t("writing cron…"));
        worker.execute(() -> {
            String failed = "";
            try {
                TaskService tasks = browser.tasks();
                String text = Crontab.with(job.source().text(), job.line(), change);
                var result = tasks.write(job.source(), text, report.login());
                if (!result.success()) {
                    failed = result.error().isBlank() ? t("refused") : result.error().strip();
                }
            } catch (RuntimeException e) {
                failed = e.getMessage() == null ? t("refused") : e.getMessage();
            }
            String said = failed;
            Platform.runLater(() -> {
                busy = false;
                report = null;
                load(said);
            });
        });
    }

    // The form

    private void buildForm() {
        String[][] choices = {{"minutes", t("every few minutes")}, {"hourly", t("every hour")},
                {"daily", t("every day")}, {"weekly", t("every week")}, {"monthly", t("every month")},
                {"reboot", t("at boot")}, {"custom", t("cron expression")}};
        FlowPane picks = new FlowPane(4, 4);
        for (String[] choice : choices) {
            ToggleButton pick = new ToggleButton(choice[1]);
            pick.getStyleClass().add("kfilter");
            pick.setUserData(choice[0]);
            pick.setToggleGroup(when);
            pick.setFocusTraversable(false);
            pick.setOnAction(event -> {
                pick.setSelected(true);
                refreshForm();
            });
            picks.getChildren().add(pick);
            if (choice[0].equals("daily")) {
                pick.setSelected(true);
            }
        }
        for (DayOfWeek each : DayOfWeek.values()) {
            day.getItems().add(each);
        }
        day.setValue(DayOfWeek.MONDAY);
        day.getStyleClass().add("script-choice");
        day.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(DayOfWeek value) {
                return value == null ? "" : value.getDisplayName(TextStyle.FULL,
                        com.kubo.i18n.Words.french() ? Locale.FRENCH : Locale.ENGLISH);
            }

            @Override
            public DayOfWeek fromString(String text) {
                return DayOfWeek.MONDAY;
            }
        });
        for (TextField field : new TextField[]{time, dayOfMonth, minutes, expression, arguments, logPath}) {
            field.getStyleClass().add("script-field");
            field.textProperty().addListener((observable, before, now) -> refreshPreview());
        }
        time.setPrefColumnCount(5);
        dayOfMonth.setPrefColumnCount(3);
        minutes.setPrefColumnCount(3);
        arguments.setPromptText(t("arguments"));
        day.valueProperty().addListener((observable, before, now) -> refreshPreview());
        keepLog.setText(t("keep the output in"));
        keepLog.setSelected(true);
        keepLog.getStyleClass().add("script-check");
        keepLog.selectedProperty().addListener((observable, before, now) -> refreshPreview());
        String base = name.replaceAll("\\.[A-Za-z0-9]+$", "");
        logPath.setText("$HOME/" + base + ".log");
        form.getChildren().setAll(picks, new HBox(), arguments, new VBox(6, keepLog, logPath), new HBox(6),
                preview, formProblem, add);
        preview.setWrapText(true);
        preview.setMinHeight(Region.USE_PREF_SIZE);
        preview.setMaxWidth(Double.MAX_VALUE);
        preview.getStyleClass().add("script-command");
        refreshForm();
    }

    /** The fields the chosen rhythm asks for. */
    private void refreshForm() {
        String chosen = chosen();
        HBox fields = new HBox(8);
        fields.setAlignment(Pos.CENTER_LEFT);
        switch (chosen) {
            case "minutes" -> fields.getChildren().addAll(ScriptPanel.quiet(t("every")), minutes,
                    ScriptPanel.quiet(t("minutes")));
            case "daily" -> fields.getChildren().addAll(ScriptPanel.quiet(t("at")), time);
            case "weekly" -> fields.getChildren().addAll(day, ScriptPanel.quiet(t("at")), time);
            case "monthly" -> fields.getChildren().addAll(ScriptPanel.quiet(t("day")), dayOfMonth,
                    ScriptPanel.quiet(t("at")), time);
            case "custom" -> {
                HBox.setHgrow(expression, Priority.ALWAYS);
                fields.getChildren().add(expression);
            }
            default -> {
            }
        }
        form.getChildren().set(1, fields);
        refreshPreview();
    }

    private String chosen() {
        return when.getSelectedToggle() == null ? "daily" : (String) when.getSelectedToggle().getUserData();
    }

    /** The schedule the choices make, or null with the reason in the form. */
    private String scheduleText() {
        LocalTime at;
        try {
            at = LocalTime.parse(time.getText().strip().length() == 4 ? "0" + time.getText().strip()
                    : time.getText().strip());
        } catch (RuntimeException e) {
            at = null;
        }
        return switch (chosen()) {
            case "minutes" -> minutes.getText().strip().matches("[1-9]|[1-5][0-9]")
                    ? "*/" + minutes.getText().strip() + " * * * *" : null;
            case "hourly" -> "0 * * * *";
            case "daily" -> at == null ? null : CronSchedule.daily(at);
            case "weekly" -> at == null ? null : CronSchedule.weekly(day.getValue(), at);
            case "monthly" -> at == null || !dayOfMonth.getText().strip().matches("[1-9]|[12][0-9]|3[01]") ? null
                    : CronSchedule.monthly(Integer.parseInt(dayOfMonth.getText().strip()), at);
            case "reboot" -> "@reboot";
            default -> expression.getText().strip();
        };
    }

    /**
     * The command cron runs: from the script's folder, as the run tab runs it, so a relative path means the same
     * thing both ways; the script through its shell, its arguments, its output kept.
     */
    String commandText() {
        StringBuilder command = new StringBuilder();
        String shell = interpreter.matches("bash|sh|dash|zsh|ksh") ? interpreter : "bash";
        int slash = path.lastIndexOf('/');
        String folder = slash <= 0 ? "/" : path.substring(0, slash);
        command.append("cd ").append(plain(folder)).append(" && ");
        command.append(shell).append(' ').append(plain(path));
        String args = arguments.getText().strip();
        if (!args.isEmpty()) {
            command.append(' ').append(args.replace("%", "\\%"));
        }
        if (keepLog.isSelected() && !logPath.getText().isBlank()) {
            String log = logPath.getText().strip();
            command.append(" >> ").append(log.matches("[A-Za-z0-9/._+$-]+") ? log : ShellQuote.quote(log))
                    .append(" 2>&1");
        }
        return command.toString();
    }

    /** A path as cron's shell reads it: bare when it has nothing to quote, quoted otherwise. */
    private static String plain(String path) {
        return (path.matches("[A-Za-z0-9/._+-]+") ? path : ShellQuote.quote(path)).replace("%", "\\%");
    }

    private void refreshPreview() {
        if (form.getChildren().isEmpty()) {
            return;
        }
        logPath.setDisable(!keepLog.isSelected());
        String schedule = scheduleText();
        String command = commandText();
        String wrong = schedule == null ? t("this time is not one cron takes")
                : Crontab.problem(schedule, command, name);
        preview.setText((schedule == null ? "?" : schedule) + "  " + command);
        formProblem.setText(wrong == null ? "" : t(wrong));
        formProblem.setVisible(wrong != null);
        formProblem.setManaged(wrong != null);
        add.setDisable(wrong != null || busy || report == null || browser == null);
        if (report != null) {
            if (strip == null) {
                strip = new NextRuns(report);
            }
            CronSchedule parsed = null;
            if (wrong == null) {
                try {
                    parsed = CronSchedule.parse(schedule);
                } catch (IllegalArgumentException e) {
                    parsed = null;
                }
            }
            CronSource source = report.source(CronSource.Kind.USER, intoWhose());
            strip.show(parsed, source == null ? Map.of() : Crontab.settings(source));
            if (!form.getChildren().contains(strip)) {
                form.getChildren().add(form.getChildren().indexOf(preview), strip);
            }
        }
    }

    /** Whose crontab gets the line: the account's own, or root's while root is on. */
    private void refreshWhose() {
        HBox row = new HBox(4);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getChildren().add(ScriptPanel.quiet(t("in the crontab of")));
        Object before = whose.getSelectedToggle() == null ? null : whose.getSelectedToggle().getUserData();
        whose.getToggles().clear();
        List<String> owners = new ArrayList<>();
        owners.add(report.login());
        if (browser != null && browser.elevated() && !report.login().equals("root")) {
            owners.add("root");
        }
        for (String owner : owners) {
            ToggleButton pick = new ToggleButton(owner);
            pick.getStyleClass().add("kfilter");
            pick.setUserData(owner);
            pick.setToggleGroup(whose);
            pick.setFocusTraversable(false);
            pick.setOnAction(event -> {
                pick.setSelected(true);
                refreshPreview();
            });
            row.getChildren().add(pick);
            if (owner.equals(before) || before == null && owner.equals(report.login())) {
                pick.setSelected(true);
            }
        }
        form.getChildren().set(Math.max(0, form.getChildren().indexOf(arguments) + 2), row);
    }

    private String intoWhose() {
        return whose.getSelectedToggle() == null ? report.login() : (String) whose.getSelectedToggle().getUserData();
    }

    private void addLine() {
        String schedule = scheduleText();
        String command = commandText();
        if (busy || report == null || schedule == null || Crontab.problem(schedule, command, name) != null) {
            return;
        }
        String owner = intoWhose();
        CronSource source = report.source(CronSource.Kind.USER, owner);
        CronSource target = source != null ? source : new CronSource(CronSource.Kind.USER, owner, "");
        busy = true;
        add.setDisable(true);
        add.setText(t("writing cron…"));
        worker.execute(() -> {
            String failed = "";
            try {
                String text = Crontab.added(target.text(), name, Crontab.line(schedule, null, command));
                var result = browser.tasks().write(target, text, report.login());
                if (!result.success()) {
                    failed = result.error().isBlank() ? t("refused") : result.error().strip();
                }
            } catch (RuntimeException e) {
                failed = e.getMessage() == null ? t("refused") : e.getMessage();
            }
            String said = failed;
            Platform.runLater(() -> {
                busy = false;
                add.setText(t("add to cron"));
                report = null;
                load(said);
            });
        });
    }

    private static VBox section(String title, Node content) {
        Label head = new Label(title.toUpperCase(Locale.ROOT));
        head.getStyleClass().add("script-section");
        return new VBox(8, head, content);
    }

    /** For tests and previews: the choices set by hand. */
    void choose(String rhythm, String at, String args) {
        for (var toggle : when.getToggles()) {
            if (rhythm.equals(toggle.getUserData())) {
                toggle.setSelected(true);
            }
        }
        time.setText(at);
        arguments.setText(args);
        refreshForm();
    }

    /** The arguments cron passes: the same field as the run's, so both run the script the same way. */
    TextField argumentsField() {
        return arguments;
    }

    Supplier<String> lineForTests() {
        return () -> scheduleText() + " " + commandText();
    }
}
