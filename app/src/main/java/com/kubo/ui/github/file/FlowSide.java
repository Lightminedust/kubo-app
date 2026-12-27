package com.kubo.ui.github.file;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book.Kind;
import com.kubo.docker.Book.Term;
import com.kubo.github.file.ActionsBook;
import com.kubo.github.file.Flaw;
import com.kubo.github.file.KnownAction;
import com.kubo.github.file.Workflow;
import com.kubo.github.file.Workflow.Job;
import com.kubo.github.file.Workflow.Start;
import com.kubo.github.file.Workflow.Step;
import com.kubo.github.file.WorkflowCheck;
import com.kubo.github.file.WorkflowEdit;
import com.kubo.i18n.Words;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.github.file.FlowHands.Part;
import com.kubo.ui.github.file.FlowHands.View;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** All that a workflow, one of its jobs or one of its steps is set to. */
final class FlowSide extends PartRows<Part> {

    /** What the settings ask of the page they are on. */
    interface Work extends FlowHands {

        View view();

        /** @param key what is changed: the same one again takes the place of the change before */
        boolean change(String key, Flaw.Cure act);

        void rest();

        /** The versions of an action, asked of GitHub. */
        void tags(String action, Consumer<List<String>> got, Consumer<String> missed);

        /** The page of GitHub where secrets are kept, empty when the repository is not there. */
        String secrets();

        void browse(String page);
    }

    private static final String KEY = "[A-Za-z_][\\w-]*";
    private static final String NAME = "[A-Za-z_][\\w.-]*";
    private static final List<Part> WHOLE = List.of(Part.FLAWS, Part.STARTS, Part.RIGHTS, Part.SECRETS, Part.VARIABLES, Part.SAME, Part.ADD);
    private static final List<Part> OF_JOB = List.of(Part.FLAWS, Part.RUNNER, Part.STEPS, Part.AFTER, Part.WHEN, Part.TIMES, Part.PLACE, Part.MINUTES,
            Part.VARIABLES, Part.RIGHTS, Part.KEY);
    private static final List<Part> OF_STEP = List.of(Part.FLAWS, Part.DOES, Part.WITH, Part.VARIABLES, Part.WHEN, Part.NAME, Part.MORE);

    private final Work work;
    private Job job;
    private Step step;
    private String tagsOf = "";
    private List<String> tags = List.of();
    private String tagsSaid = "";

    FlowSide(Work work) {
        this.work = work;
    }

    /** @param part the one that is opened, null to leave it as it is */
    void show(Job job, Step step, Part part) {
        List<Part> before = parts();
        boolean same = !empty() && (job == null ? this.job == null : this.job != null && job.key().equals(this.job.key()))
                && (step == null ? this.step == null : this.step != null && step.index() == this.step.index());
        this.job = job;
        this.step = step;
        List<Part> all = parts();
        boolean other = !same || !all.equals(before) || !has(all.get(0));
        show(other ? all : null, part != null || !other ? part : usual());
    }

    /** The same thing, as the text tells it now. */
    void now(Job job, Step step) {
        this.job = job;
        this.step = step;
        refresh();
    }

    Job job() {
        return job;
    }

    Step step() {
        return step;
    }

    private List<Part> parts() {
        return step != null ? OF_STEP : job != null ? OF_JOB : WHOLE;
    }

    @Override
    protected Part usual() {
        return told(Part.FLAWS).shown() ? Part.FLAWS : step != null ? Part.DOES : job != null ? Part.STEPS : Part.STARTS;
    }

    private Workflow flow() {
        return work.view().flow();
    }

    private Object[] at(Object... more) {
        List<Object> all = new ArrayList<>();
        if (job != null) {
            all.addAll(List.of("jobs", job.key()));
        }
        if (step != null) {
            all.addAll(List.of("steps", step.index()));
        }
        all.addAll(Arrays.asList(more));
        return all.toArray();
    }

    private List<Flaw> flaws() {
        return job == null ? work.view().flaws() : step == null ? work.view().of(job) : work.view().of(job, step);
    }

    private Map<String, String> variables() {
        return step != null ? step.env() : job != null ? job.env() : flow().env();
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case FLAWS -> {
                List<Flaw> all = flaws();
                yield new Told(t("to fix"), String.valueOf(all.size()),
                        all.stream().anyMatch(Flaw::grave) ? BAD : WARN, !all.isEmpty());
            }
            case STARTS -> new Told(t("starts"), FlowWords.starts(flow()));
            case RIGHTS -> new Told(t("it may"), job == null ? FlowWords.rights(flow().rights()) : job.rights() == null ? t("as the whole file")
                    : FlowWords.rights(job.rights()));
            case SECRETS -> new Told(t("secrets"), flow().secrets().isEmpty() ? t("none") : String.join(", ", flow().secrets()));
            case VARIABLES -> new Told(t("variables"), FlowWords.pairs(variables()));
            case SAME -> new Told(t("at a time"), flow().group().isEmpty() ? t("as many as come") : flow().cancels().equals("true")
                    ? t("the newest only") : t("one after the other"));
            case ADD -> new Told(t("a job"), t("one more"));
            case RUNNER -> new Told(Words.context("job", "runs on"), FlowWords.runner(job));
            case STEPS -> new Told(t("steps"), job.steps().isEmpty() ? t("none") : String.valueOf(job.steps().size()), "", job.uses().isEmpty());
            case AFTER -> new Told(t("after"), job.needs().isEmpty() ? t("nobody") : String.join(", ", job.needs()), "", flow().jobs().size() > 1);
            case WHEN -> {
                String when = FlowWords.when(step != null ? step.when() : job.when());
                yield new Told(Words.context("workflow", "when"), when.isEmpty() ? step != null ? t("as long as all goes well") : t("always") : when);
            }
            case TIMES -> new Told(t("copies"), job.copies() == 1 ? t("once") : FlowWords.times(job) + "  "
                    + String.join(", ", job.matrix().keySet()));
            case PLACE -> new Told(t("goes to"), job.environment().isEmpty() ? t("nowhere") : job.environment());
            case MINUTES -> new Told(t("stopped after"), job.minutes().isEmpty() ? t("6 h, not said") : t("{0} min", job.minutes()));
            case KEY -> new Told(t("called"), job.name().isEmpty() ? job.key() : job.name());
            case DOES -> new Told(step.uses().isEmpty() ? Words.context("step", "runs") : t("action"),
                    step.uses().isEmpty() ? FlowWords.command(step.run()) : step.uses());
            case WITH -> new Told(t("given"), FlowWords.pairs(step.with()), "", !step.uses().isEmpty());
            case NAME -> new Told(t("called"), step.name().isEmpty() ? t("not said") : step.name());
            case MORE -> new Told(t("else"), step.goesOn() ? t("goes on after a failure") : t("stops the job when it fails"));
        };
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected Node last() {
        return null;
    }

    private void once(Flaw.Cure act) {
        once(() -> work.change("", act));
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case FLAWS -> flaws().stream().map(flaw -> {
                String cure = FlowWords.cure(flaw);
                return fault(FlowWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw));
            }).toList();
            case STARTS -> starts();
            case RIGHTS -> rights();
            case SECRETS -> secrets();
            case VARIABLES -> pairs("env", variables(), List.of());
            case SAME -> same();
            case ADD -> List.of(created(t("its name"), "job.new", KEY, t("add it"), its -> {
                if (flow().job(its) == null) {
                    rest();
                    if (work.change("", text -> WorkflowEdit.addJob(text, its))) {
                        work.open(flow().job(its), null, Part.STEPS);
                    }
                }
            }));
            case RUNNER -> runner();
            case STEPS -> steps();
            case AFTER -> after();
            case WHEN -> when();
            case TIMES -> times();
            case PLACE -> place();
            case MINUTES -> minutes();
            case KEY -> key();
            case DOES -> does();
            case WITH -> with();
            case NAME -> List.of(line(field("step.name", step.name(), FlowWords.step(step), 0, value ->
                    work.change("name", set(value, at("name"))))));
            case MORE -> more();
        };
    }

    private static Flaw.Cure set(Object value, Object... path) {
        return text -> WorkflowEdit.set(text, value instanceof String said ? said.strip() : value, path);
    }

    private static FlowPane chips(List<Node> all) {
        FlowPane pane = new FlowPane(7, 7);
        pane.getChildren().addAll(all);
        return pane;
    }

    private static List<String> list(String words) {
        return Arrays.stream(words.split("[,\\s]+")).filter(one -> !one.isBlank()).toList();
    }

    // What starts it

    private List<Node> starts() {
        List<Node> nodes = new ArrayList<>();
        for (Start one : flow().starts()) {
            HBox head = line(strong(FlowWords.start(one.event())), gap());
            if (flow().starts().size() > 1) {
                head.getChildren().add(cross(() -> once(text -> WorkflowEdit.start(text, one.event(), false))));
            }
            nodes.add(head);
            switch (one.event()) {
                case "push" -> {
                    nodes.add(only(one, "branches", t("branches"), "main"));
                    nodes.add(only(one, "tags", t("tags"), "v*"));
                    nodes.add(only(one, "paths", t("files"), "src/**"));
                }
                case "pull_request", "pull_request_target" -> {
                    nodes.add(only(one, "branches", t("towards"), "main"));
                    nodes.add(only(one, "paths", t("files"), "src/**"));
                }
                case "schedule" -> times(one, nodes);
                default -> one.only().keySet().forEach(key -> nodes.add(only(one, key, key, "")));
            }
        }
        List<Node> more = new ArrayList<>();
        for (String one : List.of("push", "pull_request", "workflow_dispatch", "schedule", "release")) {
            if (flow().start(one) == null) {
                more.add(more(FlowWords.start(one), () -> once(text -> WorkflowEdit.start(text, one, true))));
            }
        }
        if (!more.isEmpty()) {
            nodes.add(chips(more));
        }
        return nodes;
    }

    private static Label strong(String words) {
        Label label = quiet(words);
        label.getStyleClass().add("bench-strong");
        return label;
    }

    private Node only(Start start, String key, String name, String prompt) {
        String id = start.event() + "." + key;
        return line(title(name), field(id, String.join(", ", start.only(key)), prompt.isEmpty() ? "" : t("all, or {0}", prompt), 0,
                value -> work.change(id, text -> WorkflowEdit.only(text, start.event(), key, list(value)))));
    }

    private void times(Start start, List<Node> nodes) {
        for (int i = 0; i < start.times().size(); i++) {
            int at = i;
            Workflow.Time one = start.times().get(i);
            Label says = quiet(hour(one.cron(), one.zone()));
            TextField cron = field("cron" + i, one.cron(), "0 3 * * *", 120, null);
            TextField zone = field("zone" + i, one.zone(), "utc", 0, null);
            Runnable typed = () -> {
                boolean right = WorkflowCheck.cron(cron.getText()) != null;
                wrong(cron, !right);
                says.setText(hour(cron.getText(), zone.getText()));
                if (right) {
                    work.change("time" + at, text -> WorkflowEdit.time(WorkflowEdit.time(text, at, "cron", cron.getText().strip()), at, "timezone",
                            zone.getText().strip()));
                }
            };
            cron.textProperty().addListener((observable, before, now) -> typed.run());
            zone.textProperty().addListener((observable, before, now) -> typed.run());
            HBox line = line(cron, zone);
            if (start.times().size() > 1) {
                line.getChildren().add(cross(() -> once(set(null, "on", "schedule", at))));
            }
            nodes.add(line);
            nodes.add(says);
        }
        nodes.add(more(t("another hour"), () -> once(text -> WorkflowEdit.moreTime(text, "0 12 * * *"))));
    }

    private static String hour(String cron, String zone) {
        CronSchedule its = WorkflowCheck.cron(cron);
        return its == null ? t("minute, hour, day, month, day of the week") : TaskWords.when(its) + " "
                + (zone.isBlank() ? "utc" : FlowWords.town(zone));
    }

    // What it may do

    private List<Node> rights() {
        Workflow.Rights now = job == null ? flow().rights() : job.rights();
        Object[] path = at("permissions");
        List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("", job == null ? t("not said") : t("as the file")),
                new Cell<>("read", t("only reads")), new Cell<>("each", t("chosen"))));
        boolean reads = now != null && now.word().isEmpty() && now.each().equals(Map.of("contents", "read"));
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Segments<>(cells, now == null ? "" : reads ? "read" : "each", value -> once(value.isEmpty() ? set(null, path)
                : value.equals("read") || now == null || !now.word().isEmpty()
                ? text -> WorkflowEdit.set(text, value.equals("read") ? Map.of("contents",
                "read") : new LinkedHashMap<>(Map.of("contents", "read", "packages", "write")), path) : text -> text)));
        if (now == null) {
            return nodes;
        }
        now.each().forEach((scope, value) -> {
            HBox line = line(quiet(FlowWords.scope(scope)), gap(), chip(value.equals("write") ? Words.context("git", "changes") : value.equals("read")
                    ? t("reads")
                    : t("no"), value.equals("write") ? MapSigns.AMBER : value.equals("read") ? MapSigns.GREEN : MapSigns.MUTED, 74,
                    () -> once(set(value.equals("write") ? "read" : "write", at("permissions", scope)))));
            if (now.each().size() > 1) {
                line.getChildren().add(cross(() -> once(set(null, at("permissions", scope)))));
            }
            nodes.add(line);
        });
        if (now.word().isEmpty()) {
            nodes.add(chips(ActionsBook.SCOPES.subList(0, 7).stream().filter(one -> !now.each().containsKey(one)).<Node>map(one ->
                    more(FlowWords.scope(one), () -> once(set("write", at("permissions", one))))).toList()));
        }
        return nodes;
    }

    private List<Node> secrets() {
        List<Node> nodes = new ArrayList<>();
        for (String one : flow().secrets()) {
            String where = flow().jobs().stream().filter(its -> its.used().contains(one)).map(Job::title).collect(Collectors.joining(", "));
            nodes.add(line(strong(one), gap(), quiet(where)));
        }
        if (nodes.isEmpty()) {
            nodes.add(quiet(t("it asks for none")));
        }
        if (!work.secrets().isEmpty()) {
            nodes.add(Sheet.link(t("they are kept on github"), () -> work.browse(work.secrets())));
        }
        return nodes;
    }

    private List<Node> same() {
        String now = flow().group().isEmpty() ? "" : flow().cancels().equals("true") ? "new" : "one";
        String group = flow().group().isEmpty() ? "${{ github.workflow }}-${{ github.ref }}" : flow().group();
        return List.of(new Segments<>(List.of(new Cell<>("", t("all")), new Cell<>("one", t("each its turn")),
                new Cell<>("new", t("the newest"))), now,
                value -> once(value.isEmpty() ? set(null, "concurrency") : set(value.equals("one") ? group
                : pair("group", group, "cancel-in-progress", "true"),
                        "concurrency"))));
    }

    private static Map<String, Object> pair(String one, String its, String two, String other) {
        Map<String, Object> all = new LinkedHashMap<>();
        all.put(one, its);
        all.put(two, other);
        return all;
    }

    // One job

    private List<Node> runner() {
        if (!job.uses().isEmpty()) {
            return List.of(line(field("job.uses", job.uses(), "./.github/workflows/other.yml", 0, value ->
                    work.change("uses", set(value, at("uses"))))));
        }
        List<Cell<String>> cells = new ArrayList<>();
        for (String one : List.of("ubuntu-latest", "windows-latest", "macos-latest", "self-hosted")) {
            cells.add(new Cell<>(one, one.replace("-latest", "").replace("self-hosted", t("one of yours"))));
        }
        String now = job.runner();
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Segments<>(cells, now, 4, value -> once(set(value, at("runs-on")))));
        nodes.add(line(title(t("exactly")), field("job.on", now, "ubuntu-latest", 0, value -> {
            if (!value.isBlank()) {
                work.change("on", set(value.contains(",") ? list(value) : value, at("runs-on")));
            }
        })));
        if (!job.container().isEmpty()) {
            nodes.add(line(title(t("inside")), quiet(job.container())));
        }
        if (!job.services().isEmpty()) {
            nodes.add(line(title(t("beside it")), quiet(String.join(", ", job.services()))));
        }
        return nodes;
    }

    private List<Node> after() {
        return List.of(chips(flow().jobs().stream().filter(one -> !one.key().equals(job.key())
                && !flow().waits(one.key(), job.key())).<Node>map(one -> {
            boolean on = job.needs().contains(one.key());
            return chip(one.title(), on ? MapSigns.CYAN : MapSigns.MUTED, 0, () -> {
                List<String> next = new ArrayList<>(job.needs());
                if (!next.remove(one.key())) {
                    next.add(one.key());
                }
                once(text -> WorkflowEdit.needs(text, job.key(), next));
            });
        }).toList()));
    }

    private List<Node> when() {
        String now = step != null ? step.when() : job.when();
        List<Cell<String>> cells = new ArrayList<>();
        if (step != null) {
            cells.addAll(List.of(new Cell<>("", t("all is well")), new Cell<>("failure()", t("a failure")), new Cell<>("always()", t("always"))));
        } else {
            cells.addAll(List.of(new Cell<>("", t("always")), new Cell<>("github.ref == 'refs/heads/main'", t("on {0}", "main")),
                    new Cell<>("github.event_name == 'push'", t("a push only"))));
        }
        return List.of(new Segments<>(cells, now, value -> once(set(value, at("if")))),
                named(t("condition"), "if", now, "github.actor == 'alex'", value -> work.change("if", set(value, at("if")))));
    }

    private List<Node> times() {
        List<Node> nodes = new ArrayList<>();
        job.matrix().forEach((name, values) -> nodes.add(line(title(name), field("matrix." + name, String.join(", ", values), "20, 22", 0, value -> {
            List<String> all = Arrays.stream(value.split(",")).map(String::strip).filter(one -> !one.isEmpty()).toList();
            if (!all.isEmpty() && !value.contains("${{")) {
                work.change("matrix." + name, set(all, at("strategy", "matrix", name)));
            }
        }), cross(() -> once(set(null, at("strategy", "matrix", name)))))));
        nodes.add(created("version", "matrix.new", KEY, t("add a list"), its -> once(set(List.of("1", "2"), at("strategy", "matrix", its)))));
        if (!job.matrix().isEmpty()) {
            nodes.add(line(title(t("read as")), quiet("${{ matrix." + job.matrix().keySet().iterator().next() + " }}")));
        }
        return nodes;
    }

    private List<Node> place() {
        return List.of(new Segments<>(List.of(new Cell<>("", t("nowhere")), new Cell<>("staging", "staging"), new Cell<>("production", "production")),
                job.environment(), value -> once(set(value, at("environment")))),
                line(title(t("its name")), field("place", job.environment(), "production", 0, value ->
                work.change("place", set(value, at("environment"))))));
    }

    private List<Node> minutes() {
        TextField field = field("minutes", job.minutes(), "15", 60, null);
        field.textProperty().addListener((observable, before, now) -> {
            boolean right = now.isBlank() || number(now, 4320) > 0;
            wrong(field, !right);
            if (right) {
                work.change("minutes", set(now, at("timeout-minutes")));
            }
        });
        return List.of(line(field, quiet(t("minutes"))));
    }

    private List<Node> key() {
        List<Node> nodes = new ArrayList<>();
        nodes.add(line(title(t("its name")), field("job.name", job.name(), job.key(), 0, value -> work.change("name", set(value, at("name"))))));
        nodes.add(line(title(t("its key")), created(job.key(), "job.key", KEY, t("rename"), its -> {
            if (flow().job(its) == null) {
                rest();
                String was = job.key();
                if (work.change("", text -> WorkflowEdit.renameJob(text, was, its))) {
                    work.open(flow().job(its), null, Part.KEY);
                }
            }
        })));
        if (flow().jobs().size() > 1) {
            nodes.add(Sheet.link(t("take the job out"), () -> {
                rest();
                String its = job.key();
                if (work.change("", text -> WorkflowEdit.dropJob(text, its))) {
                    work.open(null, null, null);
                }
            }));
        }
        return nodes;
    }

    private List<Node> steps() {
        List<Node> nodes = new ArrayList<>();
        VBox all = new VBox(1);
        for (Step one : job.steps()) {
            HBox row = line(chip(String.valueOf(one.index() + 1), one.uses().isEmpty() ? MapSigns.GREEN : MapSigns.CYAN, 34, () ->
                    work.open(job, one, null)),
                    word(cut(FlowWords.step(one)), () -> work.open(job, one, null)), gap(), cross(() ->
                            once(text -> WorkflowEdit.dropStep(text, job.key(), one.index()))));
            if (job.steps().size() == 1) {
                row.getChildren().remove(3);
            }
            mark(row, false);
            all.getChildren().add(row);
        }
        nodes.add(all);
        List<Node> more = new ArrayList<>();
        more.add(more(t("a command"), () -> addStep(Map.of("run", "echo ok"), -1)));
        for (String one : likely()) {
            KnownAction its = KnownAction.find(one);
            more.add(more(its.said(), () -> addStep(whole(its), one.equals("actions/checkout") ? 0 : -1)));
        }
        nodes.add(chips(more));
        nodes.add(created("owner/action@v1", "step.new", "[\\w.-]+/[\\w./-]+@[\\w./-]+|\\./.+|docker://.+", t("add it"), its ->
                addStep(Map.of("uses", its), -1)));
        return nodes;
    }

    private static String cut(String words) {
        return words.length() > 36 ? words.substring(0, 35) + "…" : words;
    }

    private void addStep(Map<String, ?> step, int at) {
        rest();
        String key = job.key();
        if (work.change("", text -> WorkflowEdit.addStep(text, key, step, at))) {
            Job now = flow().job(key);
            work.open(now, now.steps().get(at < 0 ? now.steps().size() - 1 : at), null);
        }
    }

    /** What the files of the repository make somebody want next. */
    private List<String> likely() {
        List<String> all = new ArrayList<>();
        java.util.Collection<String> names = work.view().seen().names();
        Map<String, List<String>> signs = new LinkedHashMap<>();
        signs.put("actions/checkout", List.of());
        signs.put("actions/setup-node", List.of("package.json"));
        signs.put("actions/setup-python", List.of("requirements.txt", "pyproject.toml"));
        signs.put("actions/setup-java", List.of("pom.xml", "build.gradle", "build.gradle.kts"));
        signs.put("actions/setup-go", List.of("go.mod"));
        signs.put("shivammathur/setup-php", List.of("composer.json"));
        signs.put("docker/build-push-action", List.of("Dockerfile"));
        signs.put("actions/cache", List.of());
        signs.put("actions/upload-artifact", List.of());
        signs.put("appleboy/ssh-action", List.of());
        signs.forEach((action, its) -> {
            if ((its.isEmpty() || its.stream().anyMatch(names::contains)) && job.steps().stream().noneMatch(one -> one.action().equals(action))) {
                all.add(action);
            }
        });
        return all.subList(0, Math.min(6, all.size()));
    }

    /** An action with what it needs to do anything. */
    private static Map<String, Object> whole(KnownAction its) {
        Map<String, Object> all = new LinkedHashMap<>();
        all.put("uses", its.name() + "@" + its.version());
        Map<String, Object> with = new LinkedHashMap<>();
        List<String> needed = switch (its.name()) {
            case "actions/setup-node" -> List.of("node-version", "cache");
            case "actions/setup-python" -> List.of("python-version", "cache");
            case "actions/setup-java" -> List.of("distribution", "java-version");
            case "actions/setup-go" -> List.of("go-version-file");
            case "shivammathur/setup-php" -> List.of("php-version");
            case "docker/build-push-action" -> List.of("context", "tags");
            case "actions/cache" -> List.of("path", "key");
            case "actions/upload-artifact" -> List.of("name", "path");
            case "appleboy/ssh-action" -> List.of("host", "username", "key", "script");
            default -> List.of();
        };
        for (String one : needed) {
            Term term = its.term(one);
            with.put(one, term.values().isEmpty() ? one.equals("path") ? "dist" : one.equals("name") ? "site" : one.equals("script") ? "uptime" : "1"
                    : term.values().get(0));
        }
        if (!with.isEmpty()) {
            all.put("with", with);
        }
        return all;
    }

    // One step

    private List<Node> does() {
        List<Node> nodes = new ArrayList<>();
        if (step.uses().isEmpty()) {
            boolean ends = step.run().endsWith("\n");
            nodes.add(area("run", step.run().stripTrailing(), (int) step.run().lines().count() + 1, value ->
                    work.change("run", set0(value.stripTrailing() + (ends || value.strip().contains("\n") ? "\n" : ""), at("run")))));
            return nodes;
        }
        KnownAction known = KnownAction.find(step.action());
        if (known != null) {
            nodes.add(quiet(known.said()));
        }
        nodes.add(line(title(t("action")), field("uses", step.action(), "actions/checkout", 0, value -> {
            if (value.strip().matches("[\\w.-]+/[\\w./-]+|\\./.+|docker://.+")) {
                work.change("uses", set(value.strip() + (step.version().isEmpty() ? "" : "@" + step.version()), at("uses")));
            }
        })));
        if (step.own()) {
            return nodes;
        }
        HBox version = line(title(t("version")), field("version", step.version(), known == null ? "v1" : known.version(), 110, value -> {
            if (value.strip().matches("[\\w./-]+")) {
                work.change("version", set(step.action() + "@" + value.strip(), at("uses")));
            }
        }));
        if (known != null && !known.version().equals(step.version())) {
            version.getChildren().add(Sheet.link(known.version(), () -> once(set(step.action() + "@" + known.version(), at("uses")))));
        }
        nodes.add(version);
        if (tagsOf.equals(step.action())) {
            if (!tagsSaid.isEmpty()) {
                nodes.add(quiet(tagsSaid));
            } else if (!tags.isEmpty()) {
                nodes.add(chips(tags.stream().limit(14).<Node>map(one -> chip(one, one.equals(step.version()) ? MapSigns.CYAN : MapSigns.MUTED, 0,
                        () -> once(set(step.action() + "@" + one, at("uses"))))).toList()));
            }
        } else {
            nodes.add(Sheet.link(t("its versions on github"), () -> ask(step.action())));
        }
        return nodes;
    }

    private static Flaw.Cure set0(String value, Object... path) {
        return text -> WorkflowEdit.set(text, value.isBlank() ? null : value, path);
    }

    private void ask(String action) {
        tagsOf = action;
        tags = List.of();
        tagsSaid = t("asking github…");
        again();
        work.tags(action, got -> {
            if (tagsOf.equals(action)) {
                tags = got;
                tagsSaid = got.isEmpty() ? t("it has no version") : "";
                again();
            }
        }, missed -> {
            if (tagsOf.equals(action)) {
                tagsSaid = missed;
                again();
            }
        });
    }

    private List<Node> with() {
        KnownAction known = KnownAction.find(step.action());
        return pairs("with", step.with(), known == null ? List.of() : known.with());
    }

    /** Names with their values, and those it could be given too. */
    private List<Node> pairs(String under, Map<String, String> now, List<Term> known) {
        List<Node> nodes = new ArrayList<>();
        now.forEach((name, value) -> {
            Term term = known.stream().filter(one -> one.key().equals(name)).findFirst().orElse(null);
            if (term != null && !term.said().isEmpty()) {
                nodes.add(quiet(term.said()));
            }
            String id = under + "." + name;
            Object[] path = at(under, name);
            if (value.contains("\n")) {
                nodes.add(line(strong(name), gap(), cross(() -> once(set(null, path)))));
                nodes.add(area(id, value.stripTrailing(), (int) value.lines().count() + 1, next ->
                        work.change(id, set0(next.stripTrailing() + "\n", path))));
                return;
            }
            if (term != null && (term.kind() == Kind.TRUTH || term.kind() == Kind.CHOICE && term.values().contains(value)
                    && term.values().size() < 5)) {
                List<Cell<String>> cells = (term.kind() == Kind.TRUTH ? List.of("true", "false") : term.values()).stream().map(one -> new Cell<>(one,
                        one.equals("true") ? t("yes") : one.equals("false") ? t("no") : one)).toList();
                nodes.add(line(strong(name), gap(), cross(() -> once(set(null, path)))));
                nodes.add(new Segments<>(cells, value, next -> once(set(next, path))));
                return;
            }
            Label its = title(name);
            its.setPrefWidth(javafx.scene.layout.Region.USE_COMPUTED_SIZE);
            nodes.add(line(its, field(id, value, "", 0, next -> {
                if (!next.isBlank()) {
                    work.change(id, set(next, path));
                }
            }), cross(() -> once(set(null, path)))));
        });
        List<Node> more = known.stream().filter(one -> !now.containsKey(one.key()) && !one.said().isEmpty()).<Node>map(one -> more(one.key(), () ->
                once(set(one.values().isEmpty() ? one.kind() == Kind.TRUTH ? "true" : one.kind() == Kind.FIGURE ? "1" : "…" : one.values().get(0),
                        at(under, one.key()))))).toList();
        if (!more.isEmpty()) {
            nodes.add(chips(more));
        }
        TextField value = new TextField();
        value.setPromptText(t("value"));
        value.setId(under + ".value");
        value.getStyleClass().add("kfield");
        value.setPrefWidth(130);
        HBox last = (HBox) created(t("name"), under + ".new", NAME, t("add it"), its -> once(set(value.getText().isBlank() ? "1"
                : value.getText().strip(), at(under, its))));
        last.getChildren().add(1, value);
        nodes.add(last);
        return nodes;
    }

    private List<Node> more() {
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Segments<>(List.of(new Cell<>(false, t("a failure stops the job")), new Cell<>(true, t("the job goes on"))), step.goesOn(),
                value -> once(set(value ? "true" : null, at("continue-on-error")))));
        if (step.uses().isEmpty()) {
            nodes.add(line(title(t("in the folder")), field("folder", step.folder(), ".", 0, value -> work.change("folder", set(value,
                    at("working-directory"))))));
        }
        nodes.add(line(title(t("others call it")), field("id", step.id(), "build", 0, value -> {
            if (value.isBlank() || value.strip().matches(KEY)) {
                work.change("id", set(value, at("id")));
            }
        })));
        List<Node> acts = new ArrayList<>();
        int index = step.index();
        String key = job.key();
        if (index > 0) {
            acts.add(chip(t("earlier"), MapSigns.DIM, 0, () -> move(key, index, -1)));
        }
        if (index + 1 < job.steps().size()) {
            acts.add(chip(t("later"), MapSigns.DIM, 0, () -> move(key, index, 1)));
        }
        if (job.steps().size() > 1) {
            acts.add(chip(t("take it out"), Color.web("#ff5a78"), 0, () -> {
                rest();
                if (work.change("", text -> WorkflowEdit.dropStep(text, key, index))) {
                    work.open(flow().job(key), null, null);
                }
            }));
        }
        nodes.add(chips(acts));
        return nodes;
    }

    private void move(String key, int index, int way) {
        rest();
        if (work.change("", text -> WorkflowEdit.moveStep(text, key, index, way))) {
            Job now = flow().job(key);
            work.open(now, now.steps().get(index + way), Part.MORE);
        }
    }
}
