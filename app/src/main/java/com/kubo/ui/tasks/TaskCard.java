package com.kubo.ui.tasks;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Doing;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;
import com.kubo.tasks.Draft;
import com.kubo.tasks.TaskCommands;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A task while it is written: its moment picked on a drawing, then what it runs, looked for on the server as it is typed
 * and tried before it is kept. A timer only has its hours changed here: what it starts belongs to its service.
 */
final class TaskCard extends KuboCard {

    /** What the card asks the screen for. The answers come back on the UI thread. */
    interface Hands {

        /** Opens the server's folders to walk to a script. */
        void browse(String start, Consumer<String> chosen);

        /** Whether a task can be told to give up while the one before still runs. */
        boolean locks();

        /** What the server says of this line; null when it did not answer. */
        void check(Draft draft, Consumer<Task> found);

        /** Runs it now, the way cron would. */
        Trial attempt(Draft draft, Consumer<Trial.State> said);

        /** Writes it down, and calls back with null, or with what went wrong. */
        void save(Draft draft, Consumer<String> done);

        /** Gives a timer the hours it came with. */
        void ownHours(Consumer<String> done);
    }

    private enum Way { KEPT, SINGLE }

    private static final int USERS = 5;
    /** The tallest what a trial wrote is shown, and how many letters one line of it holds. */
    private static final double MOST = 104;
    private static final int ACROSS = 92;

    private final TasksReport report;
    private final Task editing;
    private final Hands hands;
    private final WhenMap map;
    private final Field command = Field.text(t("command"), "/opt/shop/backup.sh", "");
    private final Field name = Field.text(t("name"), "", "");
    private final Field written = Field.text(t("schedule"), "0 3 * * *", "");
    private final Label line = new Label();
    private final Button full = smallQuiet("", () -> { });
    private final Button attempt = TasksScope.action(t("try it now"), event -> attempt());
    private final HBox answer = new HBox(12);
    private final LogList output = new LogList(count -> { });
    private final PauseTransition typed = new PauseTransition(Duration.millis(450));
    private final List<Node> fields = new ArrayList<>();
    private Toggles<Way> ways;
    private String user;
    private boolean kept;
    private boolean single;
    private Trial trial;
    /** Only the answer about what is typed now counts. */
    private int asked;
    private boolean busy;
    private boolean filling;

    /**
     * @param tasks   every task of the server, to see at what hours it is busy
     * @param editing the one that is changed, null for a new one
     * @param users   the accounts it may run as, the first one unless another is picked
     */
    TaskCard(TasksReport report, List<Task> tasks, Task editing, List<String> users, Supplier<Instant> clock, Hands hands,
             Runnable onClose) {
        super(Glyph.Kind.CLOCK, CYAN, editing == null ? t("new task") : editing.title(), "", onClose);
        this.report = report;
        this.editing = editing;
        this.hands = hands;
        boolean timer = editing != null && editing.kind() == Task.Kind.TIMER;
        setMark(timer ? "timer" : "cron");
        setPrefWidth(740);
        map = new WhenMap(clock, report, tasks.stream().filter(task -> editing == null
                || !task.key().equals(editing.key())).toList());
        map.show(editing != null && editing.schedule() != null ? editing.schedule() : When.quiet(tasks));
        map.setOnPick(schedule -> {
            written.say("", true);
            update();
        });
        pin(map);
        fields.add(map);
        if (timer) {
            timer();
        } else {
            cron(users);
        }
        secondary(t("cancel"), onClose);
        primary(editing == null ? t("add") : t("save"), this::save);
        sceneProperty().addListener((observable, before, now) -> {
            if (now == null) {
                typed.stop();
                if (trial != null) {
                    trial.leave();
                }
            }
        });
        update();
        if (editing != null && !timer) {
            retyped();
        }
    }

    // What there is to fill

    private void timer() {
        add(new VBox(8, fact(t("starts"), editing.timer().unit())));
        String others = editing.timer().details().getOrDefault("DropInPaths", "");
        if (TaskCommands.hasHours(others)) {
            Button own = smallQuiet(t("its own hours again"), () -> {
                waiting(true);
                say(Tone.WORKING, t("sending"));
                hands.ownHours(this::answered);
            });
            add(own);
            fields.add(own);
        }
    }

    private void cron(List<String> users) {
        Draft now = editing == null ? null : Draft.of(editing.cron());
        user = now == null ? users.get(0) : now.user();
        kept = report.host().keeps() && (now == null || now.kept());
        single = now != null && now.single();
        if (now != null) {
            command.input().setText(now.command());
            name.input().setText(titled(editing) ? now.title() : "");
        }
        Button browse = smallQuiet(t("browse"), () -> hands.browse(folder(), chosen -> command.input().setText(chosen)));
        browse.setDisable(hands == null);
        browse.setMinHeight(35);
        HBox commandRow = command.beside(browse);
        command.input().textProperty().addListener((observable, before, text) -> retyped());
        name.input().textProperty().addListener((observable, before, text) -> update());
        Parts.show(full, false);
        answer.setAlignment(Pos.CENTER_LEFT);
        attempt.setDisable(hands == null);
        Parts.show(output, false);
        HBox tries = new HBox(16, full, attempt, answer);
        tries.setAlignment(Pos.CENTER_LEFT);
        section(Words.context("task", "what it runs"), new VBox(10, commandRow, tries, output));
        fields.addAll(List.of(commandRow, name));

        HBox.setHgrow(name, Priority.ALWAYS);
        HBox named = new HBox(16, name);
        add(named);
        List<String> choices = users.size() > USERS ? users.subList(0, USERS) : users;
        boolean picks = choices.size() > 1 && (editing == null || editing.cron().source().kind() == CronSource.Kind.FILE);
        if (picks) {
            List<Option<String>> options = new ArrayList<>();
            choices.forEach(one -> options.add(new Option<>(one, Glyph.Kind.USER, one, null, one.equals("root") ? AMBER : CYAN)));
            Choice<String> who = new Choice<>(options, user, value -> {
                user = value;
                retyped();
            });
            Label as = new Label(t("runs as"));
            as.getStyleClass().add("kfield-label");
            VBox whose = new VBox(5, as, who);
            HBox.setHgrow(whose, Priority.ALWAYS);
            name.setMinWidth(230);
            name.setPrefWidth(230);
            HBox.setHgrow(name, Priority.NEVER);
            named.getChildren().add(whose);
            fields.add(who);
        }

        List<Option<Way>> options = new ArrayList<>();
        if (report.host().keeps()) {
            options.add(new Option<>(Way.KEPT, Glyph.Kind.LOG, t("keep its results"), null, GREEN));
        }
        if (hands == null || hands.locks()) {
            options.add(new Option<>(Way.SINGLE, Glyph.Kind.LOCK, t("never two at once"), null, CYAN));
        }
        List<Way> on = new ArrayList<>();
        if (kept) {
            on.add(Way.KEPT);
        }
        if (single) {
            on.add(Way.SINGLE);
        }
        ways = new Toggles<>(options, on, (way, lit) -> {
            if (way == Way.KEPT) {
                kept = lit;
            } else {
                single = lit;
            }
            update();
        });
        fields.add(ways);

        written.input().setText(map.schedule().expression());
        written.input().textProperty().addListener((observable, before, text) -> {
            if (filling) {
                return;
            }
            CronSchedule read = CronSchedule.read(text.strip());
            written.say(read == null ? t("not a time cron knows: {0}", text.strip()) : "", false);
            if (read != null) {
                map.show(read);
                filling = true;
                update();
                filling = false;
            }
        });
        line.getStyleClass().add("journal-command");
        line.setWrapText(true);
        line.setMinHeight(Region.USE_PREF_SIZE);
        line.setMnemonicParsing(false);
        VBox under = new VBox(10, written, line);
        Parts.show(under, false);
        Button show = TasksScope.action(t("show the line"), null);
        show.setOnAction(event -> {
            boolean shown = !under.isVisible();
            Parts.show(under, shown);
            show.setText(shown ? t("hide the line") : t("show the line"));
        });
        HBox.setHgrow(ways, Priority.ALWAYS);
        HBox last = new HBox(16, ways, show);
        last.setAlignment(Pos.CENTER_LEFT);
        add(new VBox(10, last, under));
        fields.add(under);
        if (editing != null && editing.schedule() == null) {
            show.fire();
            filling = true;
            written.input().setText(editing.written());
            filling = false;
            written.say(t("not a time cron knows: {0}", editing.written()), false);
        }
    }

    /** Whether its name was given by somebody, above its line, and not made from its command. */
    private static boolean titled(Task task) {
        return !task.cron().title().isEmpty();
    }

    /** Where browsing opens: beside the script that is typed already, or at home. */
    private String folder() {
        for (String word : command.text().strip().split("\\s+")) {
            if (word.startsWith("/") && word.lastIndexOf('/') > 0) {
                return word.substring(0, word.lastIndexOf('/'));
            }
        }
        return report.host().homes().getOrDefault(user, "/");
    }

    private Draft draft() {
        return new Draft(name.text(), user, map.schedule(), command.text(), kept, single);
    }

    // As it is typed

    /** Something else would run: the server is asked about it once the typing stops. */
    private void retyped() {
        int mine = ++asked;
        typed.stop();
        command.say("", true);
        Parts.show(full, false);
        update();
        if (hands == null || command.text().isBlank()) {
            return;
        }
        typed.setOnFinished(event -> hands.check(draft(), task -> {
            if (mine == asked && !busy && task != null) {
                found(task);
            }
        }));
        typed.playFromStart();
    }

    /** What the server says of what is typed: what would keep it from running, or what it does. */
    void found(Task task) {
        Trouble trouble = task.troubles().stream().filter(one -> one.kind() == Trouble.Kind.CALLS || one.kind() != Trouble.Kind.CRON_STOPPED
                && (one.weight() == Trouble.Weight.NEVER || one.weight() == Trouble.Weight.BROKEN)).findFirst().orElse(null);
        if (trouble == null) {
            command.say(does(task.doing()), true);
            return;
        }
        command.say(TaskWords.trouble(trouble, task, report.now(), report.zone()), false);
        if (trouble.kind() == Trouble.Kind.NOT_FOUND && !trouble.where().isEmpty()) {
            // Cron finds by its whole path what it does not find by its name.
            String path = trouble.where() + "/" + trouble.what();
            full.setText(t("write {0}", path));
            full.setOnAction(event -> command.input().setText(command.text().replaceFirst("(?<![\\w./-])"
                    + java.util.regex.Pattern.quote(trouble.what()) + "(?![\\w./-])", java.util.regex.Matcher.quoteReplacement(path))));
            Parts.show(full, true);
        }
    }

    private static String does(Doing doing) {
        List<String> verbs = doing.steps().stream().filter(step -> step.verb() != Doing.Verb.RUNS || step.thing() != Doing.Thing.NOTHING)
                .map(step -> TaskWords.verb(step) + " " + TaskWords.thing(step)).distinct().limit(3).toList();
        String more = doing.steps().size() > 3 ? "  ·  …" : "";
        return verbs.isEmpty() ? t("found on the server") : String.join("  ·  ", verbs) + more;
    }

    private void update() {
        if (editing != null && editing.kind() == Task.Kind.TIMER) {
            return;
        }
        map.on(settings());
        Draft draft = draft();
        String called = draft.name(report, editing == null ? null : editing.cron());
        String problem = draft.problem(called);
        name.input().setPromptText(draft.command().isEmpty() ? "" : Doing.nameOf(draft.command()));
        line.setText(draft.command().isEmpty() ? "…" : draft.line(called, kind()));
        if (!filling && !written.text().equals(map.schedule().expression())) {
            filling = true;
            written.input().setText(map.schedule().expression());
            filling = false;
        }
        attempt.setDisable(hands == null || draft.command().isEmpty() || trial != null && trial.goesOn());
        if (busy || primaryButton() == null) {
            return;
        }
        String mails = report.host().mails() && kept && !settings().getOrDefault("MAILTO", "-").isEmpty()
                ? t("kept in the journal, no longer sent by mail") : "";
        say(Tone.NOTE, problem != null ? draft.command().isEmpty() ? "" : problem : mails);
        primaryButton().setDisable(problem != null);
    }

    private CronSource.Kind kind() {
        return editing == null ? CronSource.Kind.USER : editing.cron().source().kind();
    }

    private java.util.Map<String, String> settings() {
        CronSource source = report.source(CronSource.Kind.USER, user);
        CronJob job = editing == null ? null : editing.cron();
        return job != null ? job.env() : source == null ? java.util.Map.of() : com.kubo.tasks.Crontab.settings(source);
    }

    // Trying it

    /** Runs it now, as cron would, and shows what it writes as it comes. */
    private void attempt() {
        if (busy || hands == null || trial != null && trial.goesOn()) {
            return;
        }
        shown(List.of());
        trial = hands.attempt(draft(), this::tried);
        tried(new Trial.State(List.of(), false, -1, null, ""));
    }

    void tried(Trial.State state) {
        answer.getChildren().clear();
        if (!state.lines().isEmpty()) {
            shown(state.lines());
        }
        if (!state.trouble().isEmpty()) {
            answer.getChildren().add(said(state.trouble(), "kstatus-problem"));
        } else if (state.ended()) {
            String took = state.took() == null ? "" : "  ·  " + TaskWords.took(state.took());
            answer.getChildren().add(said((state.code() == 0 ? t("ended well") : TaskWords.ended("", state.code())) + took,
                    state.code() == 0 ? "kstatus-done" : state.code() == Kept.STOPPED ? "kstatus-note" : "kstatus-problem"));
        } else if (trial != null && trial.stopping()) {
            answer.getChildren().add(Pulse.waiting(t("stopping")));
        } else {
            answer.getChildren().add(Pulse.waiting(Words.context("task", "running")));
            answer.getChildren().add(TasksScope.action(t("stop"), event -> {
                if (trial != null) {
                    trial.stop();
                    tried(state);
                }
            }));
        }
        attempt.setDisable(!state.ended() && state.trouble().isEmpty());
    }

    /** As tall as what it wrote, up to a few lines: the choices below stay in sight. It is now, the day goes unsaid. */
    private void shown(List<JournalEntry> lines) {
        int rows = lines.stream().mapToInt(line -> 1 + line.message().length() / ACROSS).sum();
        double tall = Math.min(MOST, 10 + 17.0 * rows);
        output.setMinHeight(tall);
        output.setPrefHeight(tall);
        output.setMaxHeight(tall);
        output.show(TaskWords.writer(lines), lines.stream().map(line -> new JournalEntry("", line.time(), line.process(), line.level(),
                line.message(), line.times())).toList());
        Parts.show(output, rows > 0);
    }

    private static Label said(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().setAll("label", style);
        label.setMinWidth(0);
        return label;
    }

    // Writing it down

    private void save() {
        if (busy) {
            return;
        }
        Draft draft = editing != null && editing.kind() == Task.Kind.TIMER
                ? new Draft(editing.title(), "root", map.schedule(), "", false, false) : draft();
        waiting(true);
        say(Tone.WORKING, t("writing"));
        hands.save(draft, this::answered);
    }

    private void answered(String trouble) {
        waiting(false);
        if (trouble != null) {
            say(Tone.PROBLEM, trouble);
            primaryButton().setDisable(false);
        }
    }

    private void waiting(boolean on) {
        busy = on;
        fields.forEach(field -> field.setDisable(on));
    }

    /** Only for the previews: the card as somebody filled it. */
    void fillForPreview(String command, String title, CronSchedule schedule, boolean kept, boolean single) {
        this.command.input().setText(command);
        name.input().setText(title);
        map.show(schedule);
        this.kept = kept;
        this.single = single;
        ways.set(Way.KEPT, kept);
        ways.set(Way.SINGLE, single);
        update();
        attempt.setDisable(false);
        primaryButton().setDisable(command.isEmpty());
    }

    WhenMap map() {
        return map;
    }

    void tryForPreview(Trial.State state) {
        tried(state);
    }
}
