package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.FileBrowser;
import com.kubo.files.ServerTools;
import com.kubo.model.files.FileTool;
import com.kubo.model.files.PermissionMode;
import com.kubo.shell.ScriptCheck;
import com.kubo.shell.ScriptReading;
import com.kubo.shell.ScriptReading.Finding;
import com.kubo.shell.ScriptSteps;
import com.kubo.shell.ShellFixes;
import com.kubo.shell.ShellSecrets;
import com.kubo.ui.Glyph;
import com.kubo.ui.InstallReadout;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Tips;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

/**
 * Beside a script being edited: what it does, read from its text as it is typed; what the server says of it,
 * checked on request; when it runs, from cron; blocks to put in; and a run with its output. Every finding has
 * the change that answers it one click away, made in the text like typing, so it can be undone.
 */
final class ScriptPanel extends VBox {

    static final double WIDTH = 372;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    /** What the panel asks of the editor. */
    interface Host {
        String text();

        int caret();

        /** Puts the caret at the start of a line, counted from 1, and shows it. */
        void goToLine(int line);

        /** Puts a text in place of a range, as typing would: it can be undone. */
        void replace(int from, int to, String text);

        boolean dirty();

        /** Saves, then runs this once saved. */
        void save(Runnable then);

        /** The server's answer came: what it found is marked in the text. */
        void checked();

        /** False while the file is only read: nothing offers to change it. */
        boolean editable();

        /** Shows the secrets written in the text, or puts them out of sight again. */
        void revealSecrets(boolean shown);

        /** The line a run has reached, counted from 1; 0 once it ended. */
        void runningLine(int line);
    }

    private final Host host;
    private final FileBrowser browser;
    private final ExecutorService worker;
    private final String path;
    private final String name;

    private final ToggleGroup tabs = new ToggleGroup();
    private final StackPane body = new StackPane();
    private final VBox reading = new VBox(16);
    private final ScriptMap map;
    private final ScriptSchedule schedule;
    private final ScriptBlocks blocks;
    private final ScriptRun run;
    private final ScriptStepsView stepsForRun;
    private final ScriptStepsView stepsForBlocks;
    private final HBox context = new HBox(8);
    private final HBox target = new HBox(5);
    private final Label targetName = lineLabel("");
    private final HBox runState = new HBox(6);
    private final Label checkState = new Label();
    private final Button checkButton;

    private ScriptReading last;
    private ScriptCheck.Result check;
    private boolean revealed;
    /** The account Kubo signs in as, read with the check: it may change the rights of its own files. */
    private String me = "";
    private String checkedText;
    private Instant checkedAt;
    private boolean checking;
    private ServerTools tools;
    private final List<String> installing = new ArrayList<>();
    private final java.util.Map<String, InstallReadout> readouts = new java.util.HashMap<>();
    /** Why a program asked for could not be installed at all, by its name. */
    private final java.util.Map<String, String> refusals = new java.util.HashMap<>();

    ScriptPanel(Host host, FileBrowser browser, ExecutorService worker, String path) {
        this.host = host;
        this.browser = browser;
        this.worker = worker;
        this.path = path;
        this.name = path.substring(path.lastIndexOf('/') + 1);
        getStyleClass().add("script-panel");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);

        map = new ScriptMap(lines -> {
            if (!lines.isEmpty()) {
                host.goToLine(lines.get(0));
            }
        });
        checkButton = KuboCard.smallQuiet(t("check"), this::check);
        schedule = new ScriptSchedule(browser, worker, path);
        stepsForRun = new ScriptStepsView(host::goToLine);
        stepsForBlocks = new ScriptStepsView(host::goToLine);
        blocks = new ScriptBlocks(host, path, stepsForBlocks);
        run = new ScriptRun(host, browser, path, stepsForRun, new ScriptRun.Trace() {
            @Override
            public void began(boolean followed) {
                if (followed) {
                    stepsForRun.began();
                    stepsForBlocks.began();
                }
                runState(status("RUN", KuboCard.CYAN), "");
            }

            @Override
            public void reached(List<Integer> fresh, int now) {
                stepsForRun.reached(fresh, now);
                stepsForBlocks.reached(fresh, now);
                host.runningLine(now);
                runState(status("RUN", KuboCard.CYAN), t("line {0}", now));
            }

            @Override
            public void ended(boolean worked, String said) {
                stepsForRun.ended(worked);
                stepsForBlocks.ended(worked);
                host.runningLine(0);
                runState(status(worked ? "OK" : "FAIL", worked ? KuboCard.GREEN : KuboCard.RED), said);
            }
        });
        // Run and cron run the script the same way: from its folder, with the same arguments.
        schedule.argumentsField().textProperty().bindBidirectional(run.argumentsField().textProperty());

        HBox bar = new HBox(4);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(12, 14, 10, 16));
        String[] names = {t("reading"), com.kubo.i18n.Words.context("script", "schedule"), t("blocks"),
                com.kubo.i18n.Words.context("script", "run")};
        Node[] pages = {scroll(reading), scroll(schedule), scroll(blocks), run};
        for (int k = 0; k < names.length; k++) {
            ToggleButton tab = new ToggleButton(names[k]);
            tab.getStyleClass().add("kfilter");
            tab.setFocusTraversable(false);
            tab.setToggleGroup(tabs);
            Node page = pages[k];
            int index = k;
            tab.setOnAction(event -> {
                tab.setSelected(true);
                body.getChildren().setAll(page);
                if (index == 1) {
                    schedule.open();
                }
            });
            bar.getChildren().add(tab);
            if (k == 0) {
                tab.setSelected(true);
                body.getChildren().setAll(page);
            }
        }
        VBox.setVgrow(body, Priority.ALWAYS);
        reading.setPadding(new Insets(4, 16, 18, 16));
        checkState.getStyleClass().add("script-quiet");
        getChildren().addAll(bar, context(), body);
    }

    /**
     * What every tab works on, kept above them: the file, the folder it runs from, by hand or from cron, the
     * folder it goes to work in, and how its run is going.
     */
    private HBox context() {
        Label file = lineLabel(name);
        file.getStyleClass().add("script-strong");
        file.setMinWidth(Region.USE_PREF_SIZE);
        Label from = new Label(folder());
        from.getStyleClass().add("script-quiet");
        from.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        from.setMinWidth(30);
        Tips.later(from, path);
        Worn.style(targetName, "-fx-text-fill: " + KuboCard.hex(KuboCard.CYAN) + ";");
        targetName.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        target.getChildren().setAll(Glyph.of(Glyph.Kind.FOLDER, 11, KuboCard.CYAN), targetName);
        target.setAlignment(Pos.CENTER_LEFT);
        target.getStyleClass().add("script-link");
        target.setMinWidth(40);
        target.setVisible(false);
        target.setManaged(false);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        runState.setAlignment(Pos.CENTER_RIGHT);
        runState.getStyleClass().add("script-link");
        runState.setMinWidth(Region.USE_PREF_SIZE);
        runState.setOnMouseClicked(event -> showTab(3));
        context.getChildren().setAll(file, from, target, gap, runState);
        context.setAlignment(Pos.CENTER_LEFT);
        context.setPadding(new Insets(0, 16, 8, 16));
        return context;
    }

    /**
     * The folder it works in: the deepest one its cd lines take it to, each from where the one before left it,
     * the first from its own folder. One that rests on a value unknown before it runs is shown as written.
     */
    private void showTarget(ScriptReading r) {
        String where = folder();
        String deepest = null;
        int line = 0;
        String written = null;
        int writtenLine = 0;
        for (ScriptReading.Act act : r.acts()) {
            if (act.kind() != ScriptReading.Act.Kind.GOES || act.targets().isEmpty()) {
                continue;
            }
            String to = act.targets().get(0);
            if (to.equals("-") || to.isBlank()) {
                continue;
            }
            if (to.startsWith("/")) {
                where = ScriptReading.normal(to);
            } else if (to.startsWith("~") || to.contains("$") || !where.startsWith("/")) {
                where = to;
                if (written == null) {
                    written = to;
                    writtenLine = act.line();
                }
                continue;
            } else {
                where = ScriptReading.normal(where + "/" + to);
            }
            if (!where.equals(folder()) && !where.equals("/")
                    && (deepest == null || where.split("/").length > deepest.split("/").length)) {
                deepest = where;
                line = act.line();
            }
        }
        String shown = deepest != null ? deepest : written;
        target.setVisible(shown != null);
        target.setManaged(shown != null);
        if (shown == null) {
            return;
        }
        String masked = ShellSecrets.mask(shown);
        String last = masked.endsWith("/") && masked.length() > 1 ? masked.substring(0, masked.length() - 1) : masked;
        String name = last.substring(last.lastIndexOf('/') + 1);
        targetName.setText(name.isEmpty() ? last : name);
        Tips.later(target, masked);
        int at = deepest != null ? line : writtenLine;
        target.setOnMouseClicked(event -> host.goToLine(at));
    }

    private void runState(Label word, String words) {
        Label said = quiet(ShellSecrets.mask(words));
        said.setWrapText(false);
        runState.getChildren().setAll(word, said);
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.getStyleClass().add("script-scroll");
        return pane;
    }

    /** Shows the tab with this index: 0 reading, 1 schedule, 2 blocks, 3 run. */
    void showTab(int index) {
        ToggleButton tab = (ToggleButton) tabs.getToggles().get(index);
        tab.fire();
    }

    /** For previews: a check already made. */
    void showCheck(ScriptCheck.Result result) {
        check = result;
        checkedText = host.text();
        checkedAt = Instant.now();
        rebuild();
        host.checked();
    }

    ScriptSchedule schedule() {
        return schedule;
    }

    ScriptRun runner() {
        return run;
    }

    ScriptBlocks blocksForPreview() {
        return blocks;
    }

    /** For tests: the steps the run tab draws. */
    ScriptStepsView runSteps() {
        return stepsForRun;
    }

    /** For previews: the shown tab scrolled to its end. */
    void scrollForPreview() {
        if (!body.getChildren().isEmpty() && body.getChildren().get(0) instanceof ScrollPane pane) {
            pane.applyCss();
            pane.layout();
            pane.setVvalue(1);
        }
    }

    // Reading

    /** A new reading of the text, after typing stopped for a moment. */
    void update(ScriptReading now) {
        last = now;
        blocks.setInterpreter(now.interpreter());
        run.setInterpreter(now.interpreter());
        if (!run.running()) {
            // While it runs, the steps stay those of the text it runs.
            List<ScriptSteps.Step> steps = ScriptSteps.of(host.text(), now);
            stepsForRun.show(steps);
            stepsForBlocks.show(steps);
            blocks.stepsShown();
        }
        showTarget(now);
        rebuild();
    }

    ScriptReading reading() {
        return last;
    }

    ScriptCheck.Result lastCheck() {
        return check;
    }

    /** Asks the server about the script as it is in the editor. Once at a time. */
    void check() {
        if (browser == null || checking || last == null) {
            return;
        }
        checking = true;
        String text = host.text();
        ScriptReading reading = last;
        rebuild();
        worker.execute(() -> {
            List<String> paths = new ArrayList<>(reading.absolutePaths());
            reading.startPaths(folder()).values().stream().filter(one -> !paths.contains(one)).forEach(paths::add);
            ScriptCheck.Result result = browser.checkScript(path, reading.interpreter(), reading.programNames(),
                    paths, text);
            String account = browser.account().map(com.kubo.model.files.Account::name).orElse("");
            Platform.runLater(() -> {
                checking = false;
                me = account;
                check = result;
                checkedText = text;
                checkedAt = Instant.now();
                rebuild();
                host.checked();
            });
        });
    }

    private void rebuild() {
        reading.getChildren().clear();
        if (last == null) {
            return;
        }
        ScriptReading r = last;
        String text = host.text();
        int lineCount = (int) text.chars().filter(c -> c == '\n').count() + (text.endsWith("\n") ? 0 : 1);

        // What it does, in a row of words.
        FlowPane verdict = new FlowPane(6, 6);
        for (ScriptReading.Act.Kind kind : r.kinds()) {
            String word = ScriptLook.word(kind);
            if (!word.isEmpty()) {
                verdict.getChildren().add(KuboCard.pill(word.toUpperCase(java.util.Locale.ROOT),
                        ScriptLook.colour(kind)));
            }
        }
        if (verdict.getChildren().isEmpty()) {
            verdict.getChildren().add(KuboCard.pill(t("no action").toUpperCase(java.util.Locale.ROOT), KuboCard.GREY));
        }
        Label shape = quiet(t("{0} lines", lineCount) + "  ·  " + r.interpreter()
                + (r.functions().isEmpty() ? "" : "  ·  " + (r.functions().size() == 1 ? t("1 function")
                : t("{0} functions", r.functions().size()))));
        reading.getChildren().add(new VBox(8, verdict, shape));

        map.show(r, lineCount, check, r.startPaths(folder()));
        if (!map.isEmpty()) {
            reading.getChildren().add(section(t("what it touches"), map));
        }

        reading.getChildren().add(section(t("what it needs"), needs(r)));
        reading.getChildren().add(section(t("checks"), checks(r, text)));
        Node links = links();
        if (links != null) {
            reading.getChildren().add(section(t("what runs it"), links));
        }
    }

    private Node needs(ScriptReading r) {
        VBox box = new VBox(8);
        if (!r.arguments().isEmpty() || !r.options().isEmpty()) {
            FlowPane given = new FlowPane(6, 6);
            r.arguments().forEach(argument -> given.getChildren().add(tag(argument, KuboCard.CYAN)));
            r.options().forEach(option -> given.getChildren().add(tag(option, KuboCard.CYAN)));
            box.getChildren().add(row(t("arguments"), given));
        }
        List<ScriptReading.Variable> outside = r.needed();
        if (!outside.isEmpty()) {
            FlowPane variables = new FlowPane(6, 6);
            outside.forEach(variable -> variables.getChildren().add(tag("$" + variable.name(), KuboCard.AMBER)));
            box.getChildren().add(row(t("from outside"), variables));
        }
        if (!r.programs().isEmpty()) {
            FlowPane programs = new FlowPane(6, 6);
            VBox installs = new VBox(6);
            for (ScriptReading.Called called : r.programs()) {
                String program = called.name();
                Color colour = check == null || !check.syntaxRead() && check.have().isEmpty() ? KuboCard.GREY
                        : check.have().contains(program) ? KuboCard.GREEN : KuboCard.RED;
                Label pill = tag(program, colour);
                pill.setOnMouseClicked(event -> host.goToLine(called.lines().get(0)));
                pill.getStyleClass().add("script-link");
                programs.getChildren().add(pill);
                if (check != null && check.syntaxRead() && !check.have().contains(program)) {
                    installs.getChildren().add(missing(program));
                }
            }
            box.getChildren().add(row(t("programs"), programs));
            if (!installs.getChildren().isEmpty()) {
                box.getChildren().add(installs);
            }
        }
        if (box.getChildren().isEmpty()) {
            box.getChildren().add(quiet(t("nothing from outside")));
        }
        return box;
    }

    /** A program the server lacks: installed on a click when Kubo knows its package, said absent otherwise. */
    private Node missing(String program) {
        Optional<FileTool> tool = FileTool.of(program);
        HBox line = new HBox(8, status("ABSENT", KuboCard.RED), lineLabel(program));
        line.setAlignment(Pos.CENTER_LEFT);
        if (tool.isEmpty() || browser == null) {
            return line;
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        line.getChildren().add(gap);
        InstallReadout readout = readouts.get(program);
        if (installing.contains(program) && readout != null) {
            return new VBox(6, line, readout);
        }
        if (!browser.elevated()) {
            line.getChildren().add(quiet(t("needs root")));
            return line;
        }
        Button install = KuboCard.small(installing.contains(program) ? t("reading") : t("install"),
                () -> install(program, tool.get()));
        install.setDisable(installing.contains(program));
        line.getChildren().add(install);
        VBox said = new VBox(6, line);
        if (refusals.containsKey(program)) {
            said.getChildren().add(statusLine("FAIL", KuboCard.RED, refusals.get(program), 0));
        }
        // A failed install keeps its readout, so what the package manager said stays in view.
        if (readout != null) {
            said.getChildren().add(readout);
        }
        return said.getChildren().size() == 1 ? line : said;
    }

    private void install(String program, FileTool tool) {
        if (installing.contains(program)) {
            return;
        }
        installing.add(program);
        refusals.remove(program);
        rebuild();
        worker.execute(() -> {
            ServerTools known = tools != null ? tools : browser.tools();
            tools = known.isUnknown() ? null : known;
            String packageName = tool.packageFor(known.manager());
            if (packageName.isEmpty()) {
                String why = known.isUnknown() ? t("the server did not say which programs it has")
                        : known.manager().known() ? t("no package of {0} known for {1}", known.manager().binary(),
                                program) : t("no known package manager");
                Platform.runLater(() -> {
                    installing.remove(program);
                    refusals.put(program, why);
                    rebuild();
                });
                return;
            }
            InstallReadout readout = new InstallReadout(packageName, known.manager().binary());
            Platform.runLater(() -> {
                readouts.put(program, readout);
                readout.start();
                rebuild();
            });
            var result = browser.install(packageName, known.manager(),
                    said -> Platform.runLater(() -> readout.accept(said)));
            Platform.runLater(() -> {
                readout.finish(result.success());
                installing.remove(program);
                if (result.success()) {
                    readouts.remove(program);
                }
                tools = null;
                check();
            });
        });
    }

    private Node checks(ScriptReading r, String text) {
        VBox box = new VBox(7);
        HBox head = new HBox(8);
        head.setAlignment(Pos.CENTER_LEFT);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        if (checking) {
            checkState.setText(t("checking on the server…"));
            checkButton.setDisable(true);
        } else if (check == null) {
            checkState.setText(t("not checked on the server"));
            checkButton.setDisable(browser == null);
        } else {
            boolean stale = !text.equals(checkedText);
            checkState.setText(stale ? t("changed since the check") : t("checked {0}", CLOCK.format(checkedAt)));
            checkButton.setDisable(browser == null);
        }
        head.getChildren().addAll(checkState, gap, checkButton);
        box.getChildren().add(head);

        if (check != null) {
            if (!check.syntaxRead()) {
                box.getChildren().add(statusLine("--", KuboCard.GREY, t("no shell to read it"), 0));
            } else if (check.syntax().isEmpty()) {
                box.getChildren().add(statusLine("OK", KuboCard.GREEN, t("{0} reads it", r.interpreter()), 0));
            } else {
                for (ScriptCheck.Problem problem : check.syntax()) {
                    box.getChildren().add(statusLine("FAIL", KuboCard.RED, at(problem.line()) + problem.message(),
                            problem.line()));
                }
            }
            if (!check.shellcheck()) {
                HBox absent = statusLine("--", KuboCard.GREY, t("shellcheck absent"), 0);
                Optional<FileTool> tool = FileTool.of("shellcheck");
                if (browser != null && tool.isPresent() && browser.elevated() && !installing.contains("shellcheck")) {
                    Region push = new Region();
                    HBox.setHgrow(push, Priority.ALWAYS);
                    absent.getChildren().addAll(push, KuboCard.small(t("install"), () -> install("shellcheck",
                            tool.get())));
                }
                box.getChildren().add(absent);
                if (refusals.containsKey("shellcheck")) {
                    box.getChildren().add(statusLine("FAIL", KuboCard.RED, refusals.get("shellcheck"), 0));
                }
                InstallReadout readout = readouts.get("shellcheck");
                if (readout != null) {
                    box.getChildren().add(readout);
                }
            } else if (check.lint().isEmpty()) {
                box.getChildren().add(statusLine("OK", KuboCard.GREEN, t("shellcheck finds nothing"), 0));
            } else {
                // What Kubo says itself, with its fix, shellcheck does not say again.
                java.util.Set<String> told = new java.util.HashSet<>();
                for (Finding finding : r.findings()) {
                    if (finding.kind() == Finding.Kind.SHEBANG_LATE) {
                        told.add("SC1128");
                    } else if (finding.kind() == Finding.Kind.NO_SHEBANG) {
                        told.add("SC2148");
                    }
                }
                List<ScriptCheck.Problem> lint = check.lint().stream()
                        .filter(problem -> !told.contains(problem.code())).toList();
                int shown = 0;
                for (ScriptCheck.Problem problem : lint) {
                    if (shown++ >= 12) {
                        box.getChildren().add(quiet(t("+{0} more", lint.size() - 12)));
                        break;
                    }
                    Color colour = problem.level().equals("error") ? KuboCard.RED
                            : problem.level().equals("warning") ? KuboCard.AMBER : KuboCard.GREY;
                    box.getChildren().add(statusLine(problem.level().equals("error") ? "FAIL" : "NOTE", colour,
                            at(problem.line()) + problem.message() + "  " + problem.code(), problem.line()));
                }
            }
        }
        for (Finding finding : r.findings()) {
            box.getChildren().add(finding(finding, text));
        }
        Node open = openToOthers(r);
        if (open != null) {
            box.getChildren().add(open);
        }
        if (r.findings().isEmpty() && check == null) {
            box.getChildren().add(statusLine("OK", KuboCard.GREEN, t("nothing risky read"), 0));
        }
        return box;
    }

    /** A finding of Kubo's own, with the change that answers it. */
    private Node finding(Finding finding, String text) {
        String words;
        Color colour = KuboCard.AMBER;
        Runnable fix = null;
        String fixWord = t("fix");
        String line = finding.line() > 0 ? ShellFixes.line(text, finding.line()) : "";
        switch (finding.kind()) {
            case CRLF -> {
                words = t("Windows line endings");
                colour = KuboCard.RED;
                fix = () -> host.replace(0, host.text().length(), ShellFixes.toLf(host.text()));
                fixWord = t("to LF");
            }
            case NO_SHEBANG -> {
                words = t("no #! line");
                fix = () -> host.replace(0, 0, ShellFixes.shebang(last.interpreter()) + "\n");
                fixWord = t("add");
            }
            case SHEBANG_LATE -> {
                words = t("#! on line {0}, only line 1 counts", finding.line());
                fix = () -> host.replace(0, host.text().length(), ShellFixes.shebangFirst(host.text()));
                fixWord = t("move to line 1");
            }
            case SECRET -> {
                words = t("{0} in plain text", t(finding.subject()));
                colour = KuboCard.RED;
            }
            case RM_UNQUOTED -> {
                words = t("rm on {0} without quotes", finding.subject());
                colour = KuboCard.RED;
                Optional<String> quoted = ShellFixes.quoted(line, finding.subject());
                fix = quoted.map(changed -> (Runnable) () -> replaceLine(finding.line(), changed)).orElse(null);
                fixWord = t("quote");
            }
            case RM_EMPTY -> {
                words = t("rm on {0}, never set", finding.subject());
                colour = KuboCard.RED;
                Optional<String> guarded = ShellFixes.guarded(line, finding.subject());
                fix = guarded.map(changed -> (Runnable) () -> replaceLine(finding.line(), changed)).orElse(null);
                fixWord = t("stop if empty");
            }
            case CD_UNCHECKED -> {
                words = t("cd {0} unchecked", finding.subject());
                Optional<String> checked = ShellFixes.cdChecked(line);
                fix = checked.map(changed -> (Runnable) () -> replaceLine(finding.line(), changed)).orElse(null);
                fixWord = t("stop if it fails");
            }
            case SUDO -> {
                words = t("sudo inside, may ask a password");
                colour = KuboCard.GREY;
            }
            default -> words = finding.kind().name();
        }
        boolean placed = finding.line() > 0 && finding.kind() != Finding.Kind.CRLF
                && finding.kind() != Finding.Kind.NO_SHEBANG && finding.kind() != Finding.Kind.SHEBANG_LATE;
        HBox row = statusLine(colour == KuboCard.RED ? "RISK" : colour == KuboCard.GREY ? "NOTE" : "WARN", colour,
                (placed ? at(finding.line()) : "") + words, finding.kind() == Finding.Kind.CRLF ? 0 : finding.line());
        if (finding.kind() == Finding.Kind.SECRET) {
            // Out of sight by default, in the text and in every picture of it; shown on demand.
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            row.getChildren().addAll(gap, KuboCard.smallQuiet(revealed ? t("hide") : t("show"), () -> {
                revealed = !revealed;
                host.revealSecrets(revealed);
                rebuild();
            }));
            return row;
        }
        // A file only read offers no change: a fix there could not be saved.
        if (fix != null && host.editable()) {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Runnable change = fix;
            row.getChildren().addAll(gap, KuboCard.small(fixWord, change));
        }
        return row;
    }

    /**
     * A secret in a file everyone on the server may read: said from the rights the check read, with the change
     * that closes it to them, offered to whoever may make it.
     */
    private Node openToOthers(ScriptReading r) {
        if (r.secrets().isEmpty() || check == null || check.mode().isEmpty()) {
            return null;
        }
        String[] parts = check.mode().split(" ", 2);
        Optional<PermissionMode> mode = PermissionMode.parseOctal(parts[0]);
        // Readable by others and within their reach: every folder above it lets them through.
        if (mode.isEmpty() || (mode.get().bits() & 04) == 0 || check.reach().equals("no")) {
            return null;
        }
        HBox row = statusLine(check.reach().equals("yes") ? "RISK" : "WARN",
                check.reach().equals("yes") ? KuboCard.RED : KuboCard.AMBER,
                check.reach().equals("yes") ? t("every account of the server reads it")
                        : t("its rights let every account read it"), 0);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        String owner = parts.length > 1 ? parts[1].strip() : "";
        if (browser == null) {
            return row;
        }
        if (!browser.elevated() && (owner.isEmpty() || !owner.equals(me))) {
            row.getChildren().addAll(gap, quiet(t("needs root")));
            return row;
        }
        Button close = KuboCard.small(t("close it to others"), () -> { });
        close.setOnAction(event -> {
            close.setDisable(true);
            close.setText(t("changing…"));
            PermissionMode closed = new PermissionMode(mode.get().bits() & ~07);
            worker.execute(() -> {
                var result = browser.changeMode(path, closed);
                Platform.runLater(() -> {
                    if (!result.success()) {
                        close.setText(t("refused"));
                    }
                    check();
                });
            });
        });
        row.getChildren().addAll(gap, close);
        return row;
    }

    private String folder() {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    private void replaceLine(int line, String changed) {
        String text = host.text();
        int start = 0;
        for (int k = 1; k < line; k++) {
            start = text.indexOf('\n', start) + 1;
        }
        int end = text.indexOf('\n', start);
        end = end < 0 ? text.length() : end;
        if (end > start && text.charAt(end - 1) == '\r') {
            end--;
        }
        host.replace(start, end, changed);
    }

    /** Rights, cron lines and systemd units that run this script, from the last check. */
    private Node links() {
        if (check == null || browser == null) {
            return null;
        }
        VBox box = new VBox(7);
        if (!check.mode().isEmpty()) {
            String[] parts = check.mode().split(" ", 2);
            HBox rights = new HBox(8);
            rights.setAlignment(Pos.CENTER_LEFT);
            boolean executable = check.executable();
            rights.getChildren().addAll(status(executable ? "EXEC" : "TEXT", executable ? KuboCard.GREEN : KuboCard.AMBER),
                    lineLabel(PermissionMode.parseOctal(parts[0]).map(mode -> ScriptPanel.symbolic(mode.bits()))
                            .orElse(parts[0]) + (parts.length > 1 ? "  " + parts[1] : "")));
            if (!executable) {
                Region gap = new Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                Button make = KuboCard.small(t("make it executable"), () -> { });
                make.setOnAction(event -> {
                    make.setDisable(true);
                    make.setText(t("changing…"));
                    PermissionMode mode = PermissionMode.parseOctal(parts[0]).orElse(new PermissionMode(0644));
                    worker.execute(() -> {
                        var result = browser.changeMode(path, mode.runnable());
                        Platform.runLater(() -> {
                            if (!result.success()) {
                                make.setText(t("refused"));
                            }
                            check();
                        });
                    });
                });
                rights.getChildren().addAll(gap, make);
            }
            box.getChildren().add(rights);
        }
        for (String line : check.cron()) {
            HBox cron = new HBox(8, status("CRON", KuboCard.VIOLET), lineLabel(line));
            cron.setAlignment(Pos.CENTER_LEFT);
            cron.getStyleClass().add("script-link");
            cron.setOnMouseClicked(event -> showTab(1));
            box.getChildren().add(cron);
        }
        for (String unit : check.units()) {
            HBox line = new HBox(8, status("UNIT", KuboCard.CYAN), lineLabel(unit));
            line.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(line);
        }
        if (check.cron().isEmpty() && check.units().isEmpty()) {
            box.getChildren().add(quiet(t("no cron line and no unit name it")));
        }
        return box;
    }

    static String symbolic(int mode) {
        return AccessNest.symbolic(mode);
    }

    // Pieces

    private static String at(int line) {
        return line > 0 ? t("line {0}", line) + "  " : "";
    }

    private VBox section(String title, Node content) {
        Label head = new Label(title.toUpperCase(java.util.Locale.ROOT));
        head.getStyleClass().add("script-section");
        return new VBox(8, head, content);
    }

    private static HBox row(String key, Node value) {
        Label name = quiet(key);
        name.setMinWidth(92);
        name.setPrefWidth(92);
        HBox row = new HBox(8, name, value);
        HBox.setHgrow(value, Priority.ALWAYS);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private HBox statusLine(String word, Color colour, String text, int line) {
        Label words = lineLabel(text);
        words.setWrapText(true);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = new HBox(8, status(word, colour), words);
        row.setAlignment(Pos.TOP_LEFT);
        if (line > 0) {
            row.getStyleClass().add("script-link");
            row.setOnMouseClicked(event -> host.goToLine(line));
        }
        return row;
    }

    static Label status(String word, Color colour) {
        String padded = word.length() >= 4 ? word : " ".repeat((4 - word.length() + 1) / 2) + word
                + " ".repeat((4 - word.length()) / 2);
        Label status = new Label("[ " + padded + " ]");
        status.getStyleClass().add("script-status");
        Worn.style(status, "-fx-text-fill: " + KuboCard.hex(KuboCard.terminal(colour)) + ";");
        status.setMinWidth(Region.USE_PREF_SIZE);
        return status;
    }

    private static Label tag(String text, Color colour) {
        Label tag = new Label(text);
        tag.getStyleClass().add("script-tag");
        Worn.style(tag, "-fx-text-fill: " + KuboCard.hex(colour) + "; -fx-border-color: "
                + KuboCard.rgba(colour, 0.45) + ";");
        tag.setMnemonicParsing(false);
        return tag;
    }

    static Label lineLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("script-line");
        label.setMnemonicParsing(false);
        label.setMinWidth(0);
        return label;
    }

    static Label quiet(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("script-quiet");
        label.setMnemonicParsing(false);
        label.setWrapText(true);
        label.setMinHeight(Region.USE_PREF_SIZE);
        return label;
    }
}
