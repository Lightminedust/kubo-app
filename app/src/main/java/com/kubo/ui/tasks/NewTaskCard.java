package com.kubo.ui.tasks;

import com.kubo.model.files.PathKind;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.tasks.TaskCommands;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Writing a new cron line, or changing one: what it runs, when, as whom, and the name written above it.
 *
 * <p>When is chosen the way people say it, every day at 03:00 or every monday, and the card shows the next
 * three runs on the server's clock so nobody has to read cron's five fields to know what they wrote. The exact
 * line that will be written is on the card.
 */
final class NewTaskCard extends VBox {

    /** Opens a picker on the server and hands back what was chosen. */
    interface Picker {
        void pick(PathKind kind, String start, Consumer<String> chosen);
    }

    /** What the card hands back: the line's parts and where it goes. */
    record Draft(String title, String schedule, String command, String user) {
    }

    private enum When { MINUTES, HOURLY, DAILY, WEEKLY, MONTHLY, BOOT, CUSTOM }

    private static final DateTimeFormatter RUN = DateTimeFormatter.ofPattern("EEE d HH:mm", Locale.ENGLISH);

    private final TextField title = new TextField();
    private final TextField command = new TextField();
    private final TextField time = new TextField("03:00");
    private final TextField monthDay = new TextField("1");
    private final TextField custom = new TextField();
    private final Label words = new Label();
    private final Label line = new Label();
    private final Label where = new Label();
    private final Label problem = new Label();
    private final Button save;
    private final List<Button> whenChips = new ArrayList<>();
    private final List<Button> dayChips = new ArrayList<>();
    private final List<Button> userChips = new ArrayList<>();
    private final HBox timeRow;
    private final FlowPane daysRow = new FlowPane(6, 6);
    private final HBox monthRow;
    private final Instant now;
    private final ScheduleStrip strip;
    private final ZoneOffset offset;
    private When when = When.DAILY;
    private DayOfWeek day = DayOfWeek.MONDAY;
    private String user;

    /**
     * @param editing   the line being changed, or null for a new one
     * @param users     who it can run as: the account first, root when root is possible; ignored when editing
     */
    NewTaskCard(Draft editing, List<String> users, Instant now, ZoneOffset offset, Picker picker,
                Runnable onClose, Consumer<Draft> onSave) {
        this.now = now;
        this.offset = offset;
        this.strip = new ScheduleStrip(now, offset);
        getStyleClass().addAll("float-card", "redis-help");
        setSpacing(16);
        setPadding(new Insets(22, 28, 20, 26));
        setPrefWidth(660);
        setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        Label heading = new Label(editing == null ? "new task" : "change " + editing.title());
        heading.getStyleClass().add("fetch-host");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button close = TasksScope.action("close", event -> onClose.run());
        HBox top = new HBox(14, heading, spacer, close);
        top.setAlignment(Pos.BASELINE_LEFT);

        for (TextField field : List.of(title, command, time, monthDay, custom)) {
            field.getStyleClass().add("card-field");
            field.textProperty().addListener((observable, before, after) -> update());
        }
        title.setPromptText("nightly backup");
        command.setPromptText("/opt/backup/run.sh");
        time.setPrefColumnCount(5);
        time.setMaxWidth(80);
        monthDay.setPrefColumnCount(3);
        monthDay.setMaxWidth(60);
        custom.setPromptText("30 3 * * 1-5");

        Button browse = TasksScope.action("browse", event -> {
            if (picker != null) {
                picker.pick(PathKind.PROGRAM, folderOf(command.getText()), chosen -> command.setText(chosen));
            }
        });
        browse.setDisable(picker == null);
        HBox.setHgrow(command, Priority.ALWAYS);
        HBox commandRow = new HBox(14, command, browse);
        commandRow.setAlignment(Pos.CENTER_LEFT);

        FlowPane whenRow = new FlowPane(8, 6);
        String[][] choices = {{"MINUTES", "every 5 minutes"}, {"HOURLY", "every hour"}, {"DAILY", "every day"},
            {"WEEKLY", "every week"}, {"MONTHLY", "every month"}, {"BOOT", "at boot"}, {"CUSTOM", "other"}};
        for (String[] choice : choices) {
            Button chip = chip(choice[1]);
            chip.setUserData(When.valueOf(choice[0]));
            chip.setOnAction(event -> {
                when = When.valueOf(choice[0]);
                update();
            });
            whenChips.add(chip);
            whenRow.getChildren().add(chip);
        }
        for (DayOfWeek each : DayOfWeek.values()) {
            Button chip = chip(each.name().substring(0, 3).toLowerCase(Locale.ROOT));
            chip.setUserData(each);
            chip.setOnAction(event -> {
                day = each;
                update();
            });
            dayChips.add(chip);
            daysRow.getChildren().add(chip);
        }
        timeRow = new HBox(10, small("at"), time, small("hh:mm, server time"));
        timeRow.setAlignment(Pos.CENTER_LEFT);
        monthRow = new HBox(10, small("on day"), monthDay, small("1 to 28"));
        monthRow.setAlignment(Pos.CENTER_LEFT);
        words.getStyleClass().add("journal-ok");
        words.setWrapText(true);
        words.setMinHeight(Region.USE_PREF_SIZE);
        VBox whenBox = new VBox(8, whenRow, daysRow, timeRow, monthRow, custom, words);

        FlowPane asRow = new FlowPane(8, 6);
        for (String each : users) {
            Button chip = chip(each);
            chip.setUserData(each);
            chip.setOnAction(event -> {
                user = each;
                update();
            });
            userChips.add(chip);
            asRow.getChildren().add(chip);
        }
        user = editing != null ? editing.user() : users.isEmpty() ? "" : users.get(0);

        GridPane form = new GridPane();
        form.setHgap(18);
        form.setVgap(12);
        form.addRow(0, key("name"), title);
        form.addRow(1, key("runs"), commandRow);
        form.addRow(2, key("when"), whenBox);
        if (editing == null) {
            form.addRow(3, key("as"), asRow);
        }
        form.getChildren().forEach(node -> {
            if (GridPane.getColumnIndex(node) == 0) {
                GridPane.setValignment(node, VPos.TOP);
            }
            GridPane.setHgrow(node, GridPane.getColumnIndex(node) == 1 ? Priority.ALWAYS : Priority.NEVER);
        });

        line.getStyleClass().add("fetch-value");
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        VBox written = new VBox(line);
        written.getStyleClass().add("apps-command");
        where.getStyleClass().add("fetch-key");

        problem.getStyleClass().add("card-problem");
        problem.setWrapText(true);
        problem.setMinHeight(Region.USE_PREF_SIZE);
        problem.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(problem, Priority.ALWAYS);
        save = new Button(editing == null ? "add it" : "save it");
        save.getStyleClass().addAll("primary-button", "compact-button");
        save.setMinWidth(Region.USE_PREF_SIZE);
        save.setOnAction(event -> {
            Draft draft = draft();
            if (draft != null && TaskCommands.problem(draft.schedule(), draft.command(), draft.title()) == null) {
                save.setDisable(true);
                save.setText("writing…");
                onSave.accept(draft);
            }
        });
        Button cancel = TasksScope.action("cancel", event -> onClose.run());
        HBox buttons = new HBox(16, problem, cancel, save);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            }
        });
        if (editing != null) {
            title.setText(editing.title());
            command.setText(editing.command());
            take(editing.schedule());
        }
        getChildren().addAll(top, strip, form, new VBox(7, where, written), buttons);
        update();
    }

    /** Back to a state where another try is possible, with what went wrong. */
    void failed(String trouble) {
        save.setDisable(false);
        save.setText("try again");
        problem.setText(trouble);
    }

    /** Puts an existing schedule in the chips when it has one of their shapes, in the field otherwise. */
    private void take(String schedule) {
        String text = schedule.strip();
        java.util.regex.Matcher daily = java.util.regex.Pattern.compile("^(\\d{1,2}) (\\d{1,2}) \\* \\* \\*$").matcher(text);
        java.util.regex.Matcher weekly = java.util.regex.Pattern.compile("^(\\d{1,2}) (\\d{1,2}) \\* \\* ([0-7])$").matcher(text);
        java.util.regex.Matcher monthly = java.util.regex.Pattern.compile("^(\\d{1,2}) (\\d{1,2}) (\\d{1,2}) \\* \\*$").matcher(text);
        if (text.equals("*/5 * * * *")) {
            when = When.MINUTES;
        } else if (text.equals("0 * * * *") || text.equals("@hourly")) {
            when = When.HOURLY;
        } else if (text.equals("@reboot")) {
            when = When.BOOT;
        } else if (daily.matches()) {
            when = When.DAILY;
            time.setText(String.format(Locale.ROOT, "%02d:%02d", Integer.parseInt(daily.group(2)),
                    Integer.parseInt(daily.group(1))));
        } else if (weekly.matches()) {
            when = When.WEEKLY;
            time.setText(String.format(Locale.ROOT, "%02d:%02d", Integer.parseInt(weekly.group(2)),
                    Integer.parseInt(weekly.group(1))));
            int value = Integer.parseInt(weekly.group(3)) % 7;
            day = value == 0 ? DayOfWeek.SUNDAY : DayOfWeek.of(value);
        } else if (monthly.matches()) {
            when = When.MONTHLY;
            time.setText(String.format(Locale.ROOT, "%02d:%02d", Integer.parseInt(monthly.group(2)),
                    Integer.parseInt(monthly.group(1))));
            monthDay.setText(monthly.group(3));
        } else {
            when = When.CUSTOM;
            custom.setText(text);
        }
    }

    /** The schedule the choices make, or null with the problem said. */
    private String schedule() {
        LocalTime at = null;
        if (when == When.DAILY || when == When.WEEKLY || when == When.MONTHLY) {
            try {
                at = LocalTime.parse(time.getText().strip().length() == 4 ? "0" + time.getText().strip()
                        : time.getText().strip());
            } catch (RuntimeException e) {
                problem.setText("hh:mm");
                return null;
            }
        }
        return switch (when) {
            case MINUTES -> "*/5 * * * *";
            case HOURLY -> "0 * * * *";
            case DAILY -> CronSchedule.daily(at);
            case WEEKLY -> CronSchedule.weekly(day, at);
            case MONTHLY -> {
                int value;
                try {
                    value = Integer.parseInt(monthDay.getText().strip());
                } catch (NumberFormatException e) {
                    value = -1;
                }
                if (value < 1 || value > 28) {
                    problem.setText("1 to 28");
                    yield null;
                }
                yield CronSchedule.monthly(value, at);
            }
            case BOOT -> "@reboot";
            case CUSTOM -> custom.getText().strip();
        };
    }

    private Draft draft() {
        String schedule = schedule();
        return schedule == null ? null : new Draft(title.getText().strip(), schedule, command.getText().strip(), user);
    }

    private void update() {
        for (Button chip : whenChips) {
            light(chip, chip.getUserData() == when);
        }
        for (Button chip : dayChips) {
            light(chip, chip.getUserData() == day);
        }
        for (Button chip : userChips) {
            light(chip, chip.getUserData().equals(user));
        }
        show(daysRow, when == When.WEEKLY);
        show(timeRow, when == When.DAILY || when == When.WEEKLY || when == When.MONTHLY);
        show(monthRow, when == When.MONTHLY);
        show(custom, when == When.CUSTOM);
        problem.setText("");
        String schedule = schedule();
        String trouble = schedule == null ? problem.getText()
                : TaskCommands.problem(schedule, command.getText(), title.getText());
        strip.show(schedule != null && CronSchedule.valid(schedule) ? CronSchedule.parse(schedule) : null);
        if (schedule != null && CronSchedule.valid(schedule)) {
            CronSchedule parsed = CronSchedule.parse(schedule);
            List<Instant> next = parsed.between(now, now.plus(java.time.Duration.ofDays(400)), offset, 3);
            List<String> said = new ArrayList<>();
            for (Instant at : next) {
                said.add(RUN.format(LocalDateTime.ofInstant(at, offset)).toLowerCase(Locale.ROOT));
            }
            words.setText(parsed.words() + (said.isEmpty() ? "" : "  ·  next: " + String.join(", ", said)));
        } else {
            words.setText("");
        }
        String title = this.title.getText().strip();
        line.setText((title.isEmpty() ? "" : "# " + title + "\n") + (schedule == null ? "…" : schedule) + " "
                + (command.getText().isBlank() ? "…" : command.getText().strip()));
        where.setText("crontab of " + (user == null || user.isEmpty() ? "…" : user));
        problem.setText(trouble == null ? "" : trouble);
        save.setDisable(trouble != null);
    }

    /** Only for the previews: the card as somebody filled it. */
    void fillForPreview(String name, String path) {
        title.setText(name);
        command.setText(path);
        update();
        strip.freeze(1.4);
    }

    /** Only for the previews: a schedule typed by hand. */
    void scheduleForPreview(String expression) {
        when = When.CUSTOM;
        custom.setText(expression);
        update();
    }

    private static String folderOf(String path) {
        String trimmed = path == null ? "" : path.strip();
        int slash = trimmed.lastIndexOf('/');
        return trimmed.startsWith("/") && slash > 0 ? trimmed.substring(0, slash) : null;
    }

    private static void show(javafx.scene.Node node, boolean on) {
        node.setVisible(on);
        node.setManaged(on);
    }

    private static void light(Button chip, boolean on) {
        chip.getStyleClass().remove("service-chip-active");
        if (on) {
            chip.getStyleClass().add("service-chip-active");
        }
    }

    private static Button chip(String text) {
        Button chip = new Button(text);
        chip.getStyleClass().add("service-chip");
        chip.setFocusTraversable(false);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        return chip;
    }

    private static Label small(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        return label;
    }

    private static Label key(String text) {
        Label key = new Label(text);
        key.getStyleClass().add("fetch-key");
        key.setMinWidth(54);
        key.setPadding(new Insets(5, 0, 0, 0));
        return key;
    }
}
