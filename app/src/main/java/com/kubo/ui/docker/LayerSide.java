package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Dockerfile;
import com.kubo.docker.Dockerfile.Stage;
import com.kubo.docker.Dockerfile.Step;
import com.kubo.docker.DockerfileCheck;
import com.kubo.docker.DockerfileCheck.Flaw;
import com.kubo.docker.DockerfileCheck.Kind;
import com.kubo.docker.DockerfileEdit;
import com.kubo.docker.DockerfileHints;
import com.kubo.docker.Installed;
import com.kubo.docker.Known;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.ui.Checks;
import com.kubo.ui.Checks.Check;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.docker.LayerHands.Part;
import com.kubo.ui.docker.LayerHands.View;
import com.kubo.ui.drawn.PartRows;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** All that a Dockerfile, or one of its lines, is set to. */
final class LayerSide extends PartRows<Part> {

    /** What the settings ask of the page they are on. */
    interface Work extends LayerHands {

        interface Act {
            void on(DockerfileEdit pen) throws Refused;
        }

        View view();

        /** A line as it is written. */
        String raw(Step step);

        /** @param key what is changed: the same one again takes the place of the change before */
        boolean change(String key, Act act);

        /** The first line of an empty file. */
        void start(String image);

        /** Whether the file of what is left out can be changed. */
        boolean leaves();

        /** @param line one of the lines of that file; @param out whether it is there from now on */
        void leave(String line, boolean out);

        void move(Step step, int way);

        void drop(Step step);

        void rest();

        void tags(String image, Consumer<List<String>> got, Consumer<String> missed);
    }

    /** A name and its value, and the line they are on. */
    private record Own(Step step, String name, String value) {
    }

    private static final String NAME = "[A-Za-z_][\\w.-]*";
    private static final String TAG = "[\\w][\\w.-]{0,127}";
    /** More names of a folder than that are not looked through one by one. */
    private static final int MOST = 60;

    private final Work work;
    /** The line, null for the whole file. */
    private Step step;
    /** Which stage gets one more line, the last one when it is -1. */
    private int stage = -1;
    private String tagsOf = "";
    private List<String> tags = List.of();
    private String tagsSaid = "";

    LayerSide(Work work) {
        this.work = work;
    }

    // What it is asked

    /** @param step null for the whole file; @param part the one that is opened, null to leave it as it is */
    void show(Step step, Part part) {
        boolean same = !empty() && (step == null ? this.step == null : this.step != null && step.index() == this.step.index()
                && step.word().equals(this.step.word()));
        this.step = step;
        boolean other = !same || stale();
        List<Part> all = parts();
        show(other ? all : null, part != null || !other ? part : usual());
    }

    /** What is wrong, else what the line is about. */
    @Override
    protected Part usual() {
        List<Part> all = parts();
        if (blank()) {
            return Part.IMAGE;
        }
        return told(Part.FLAWS).shown() ? Part.FLAWS : step == null ? Part.STARTS : told(all.get(1)).shown() ? all.get(1) : Part.LINE;
    }

    /** Whether the file was empty and is not any more, or the other way round. */
    boolean stale() {
        return step == null && !empty() && blank() == has(Part.STARTS);
    }

    /** The line that is looked at, null for the whole file. */
    Step of() {
        return step;
    }

    /** The same line, as the text tells it now. */
    void now(Step step) {
        this.step = step;
        refresh();
    }

    private List<Part> parts() {
        if (blank()) {
            return List.of(Part.IMAGE);
        }
        if (step == null) {
            return List.of(Part.FLAWS, Part.STARTS, Part.USER, Part.PORTS, Part.VARIABLES, Part.HEALTH, Part.LEFT, Part.IMAGES, Part.ADD);
        }
        return switch (step.word()) {
            case "FROM" -> List.of(Part.FLAWS, Part.IMAGE, Part.LINE);
            case "RUN" -> List.of(Part.FLAWS, Part.PACKAGES, Part.LINE);
            case "COPY", "ADD" -> List.of(Part.FLAWS, Part.COPIED, Part.LINE);
            case "ENV", "ARG", "LABEL" -> List.of(Part.FLAWS, Part.NAMES, Part.LINE);
            default -> List.of(Part.FLAWS, Part.LINE);
        };
    }

    /** Nothing is written yet. */
    private boolean blank() {
        return step == null && file().stages().isEmpty();
    }

    private Dockerfile file() {
        return work.view().file();
    }

    private List<Flaw> flawed() {
        return step == null ? work.view().flaws() : work.view().of(step);
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case FLAWS -> {
                List<Flaw> all = flawed();
                yield new Told(t("to fix"), all.size() == 1 ? LayerWords.said(all.get(0)) : String.valueOf(all.size()),
                        all.stream().anyMatch(Flaw::grave) ? BAD : WARN,
                        !all.isEmpty());
            }
            case STARTS -> new Told(t("starts"), LayerWords.starts(file()));
            case USER -> new Told(t("account"), LayerWords.user(file()));
            case PORTS -> new Told(t("ports"), some(ports(), t("none")));
            case VARIABLES -> new Told(t("variables"), some(owned().stream().map(Own::name).toList(), Words.context("variables", "none")));
            case HEALTH -> new Told(Words.context("container", "health"),
                    LayerWords.health(file()).isEmpty() ? t("nothing") : LayerWords.health(file()));
            case LEFT -> new Told(t("left out"), some(work.view().left(), t("nothing")));
            case IMAGES -> new Told(t("images"), some(images().stream().map(one -> LayerWords.image(one) + " " + LayerWords.version(one)).toList(),
                    Words.context("variables", "none")));
            case ADD -> new Told(t("add"), "");
            case IMAGE -> new Told(step == null ? t("starts from") : t("image"), stage() == null ? "" : stage().from() >= 0 ? step.words().get(0)
                    : LayerWords.image(stage().image()) + " " + LayerWords.version(stage().image()));
            case PACKAGES -> {
                Installed its = Installed.of(step, work.raw(step));
                yield new Told(t("packages"), its == null ? "" : some(its.packages().stream().map(Installed.Package::name).toList(), t("none")), "",
                        its != null);
            }
            case COPIED -> new Told(t("takes in"), step.words().size() < 2 ? "" : some(step.words().subList(0, step.words().size() - 1), ""), "",
                    step.words().size() > 1 && !step.list() && step.body().isEmpty());
            case NAMES -> new Told(step.is("ARG") ? t("arguments") : step.is("LABEL") ? t("labels") : t("variables"),
                    some(List.copyOf(step.pairs().keySet()), t("none")), "",
                    !step.pairs().isEmpty());
            case LINE -> new Told(step.line() == step.end() ? t("line {0}", step.line()) : t("lines {0} to {1}", step.line(), step.end()),
                    step.word());
        };
    }

    private static String some(List<String> all, String none) {
        return all.isEmpty() ? none : String.join(", ", all);
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected Node last() {
        if (step == null) {
            return null;
        }
        VBox last = new VBox(12);
        last.getStyleClass().add("bench-last");
        if (step.is("RUN", "COPY", "ADD", "WORKDIR") && step.stage() >= 0) {
            last.getChildren().add(quiet(LayerWords.again(file(), work.view().again(), step)));
        }
        if (step.is("FROM")) {
            return last.getChildren().isEmpty() ? null : last;
        }
        Step its = step;
        HBox moves = line();
        moves.setSpacing(18);
        if (DockerfileEdit.moves(file(), its, -1)) {
            moves.getChildren().add(Sheet.link(t("one up"), () -> work.move(its, -1)));
        }
        if (DockerfileEdit.moves(file(), its, 1)) {
            moves.getChildren().add(Sheet.link(t("one down"), () -> work.move(its, 1)));
        }
        if (!moves.getChildren().isEmpty()) {
            last.getChildren().add(moves);
        }
        Button out = Sheet.link(t("take it out of the file"), () -> work.drop(its));
        out.getStyleClass().add("page-link-danger");
        last.getChildren().add(out);
        return last;
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case FLAWS -> faults(flawed());
            case STARTS -> starts();
            case USER -> user();
            case PORTS -> opened();
            case VARIABLES -> variables();
            case HEALTH -> health();
            case LEFT -> left();
            case IMAGES -> versions();
            case ADD -> adds();
            case IMAGE -> image();
            case PACKAGES -> packages();
            case COPIED -> copied();
            case NAMES -> names();
            case LINE -> written();
        };
    }

    private void once(Work.Act act) {
        once(() -> work.change("", act));
    }

    /** The same line in what is there now: each change makes them anew. */
    private Step its() {
        return file().steps().get(step.index());
    }

    // What is wrong

    private List<Node> faults(List<Flaw> all) {
        List<Node> nodes = new ArrayList<>();
        for (Flaw flaw : all) {
            String cure = LayerWords.cure(flaw);
            String where = step == null && file().steps().size() > 1 ? t("line {0}", flaw.step().line()) + "  " : "";
            nodes.add(fault(where + LayerWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw)));
        }
        return nodes;
    }

    /** Those of a kind, beside what they are about. */
    private List<Node> faults(Kind... kinds) {
        return faults(work.view().flaws().stream().filter(one -> List.of(kinds).contains(one.kind())).toList());
    }

    // What the image does

    private List<Node> starts() {
        List<Node> nodes = new ArrayList<>(faults(Kind.STOPS_LATE));
        if (file().fact("ENTRYPOINT") != null) {
            nodes.add(line(title("entrypoint"), command("ENTRYPOINT")));
        }
        nodes.add(line(title(t("command")), command("CMD")));
        Step signal = file().fact("STOPSIGNAL");
        String now = signal == null ? "" : signal.said().toUpperCase(java.util.Locale.ROOT);
        List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("", Words.context("choice", "usual")), new Cell<>("SIGTERM", "SIGTERM"),
                new Cell<>("SIGINT", "SIGINT"),
                new Cell<>("SIGQUIT", "SIGQUIT")));
        if (cells.stream().noneMatch(one -> one.value().equals(now))) {
            cells.add(new Cell<>(now, now));
        }
        nodes.add(quiet(t("stopped with")));
        nodes.add(new Segments<>(cells, now, 4, value -> once(pen -> pen.fact("STOPSIGNAL", value.isEmpty() ? null : value))));
        return nodes;
    }

    private Node command(String word) {
        Step now = file().fact(word);
        return field(word, now == null ? "" : LayerWords.typed(now), t("what its base starts"), 0,
                text -> work.change(word, pen -> pen.fact(word, text.isBlank() ? null : DockerfileEdit.command(text.strip()))));
    }

    private List<Node> user() {
        List<Node> nodes = new ArrayList<>(faults(Kind.ROOT));
        Step now = file().fact("USER");
        nodes.add(line(title(Words.context("image", "runs as")), field("user", now == null ? "" : now.said(), t("whoever its base says"), 0, text -> {
            if (text.isBlank() || text.strip().matches("[\\w.${}-]+(:[\\w.${}-]+)?")) {
                work.change("user", pen -> pen.fact("USER", text.isBlank() ? null : text.strip()));
            }
        })));
        return nodes;
    }

    private List<String> ports() {
        return file().facts("EXPOSE").stream().flatMap(one -> one.words().stream()).toList();
    }

    private List<Node> opened() {
        List<Node> nodes = new ArrayList<>();
        List<String> all = ports();
        for (int i = 0; i < all.size(); i++) {
            int at = i;
            TextField port = field("port." + i, all.get(i), "8080", 110, null);
            port.textProperty().addListener((observable, before, text) -> {
                boolean good = text.strip().matches("\\d{1,5}(-\\d{1,5})?(/(tcp|udp))?");
                wrong(port, !good);
                if (good && at < ports().size()) {
                    work.change("port" + at, pen -> pen.port(ports().get(at), text.strip()));
                }
            });
            nodes.add(line(port, gap(), cross(() -> once(pen -> pen.port(ports().get(at), null)))));
        }
        nodes.add(more(t("a port"), () -> {
            int free = 8080;
            while (ports().contains(String.valueOf(free))) {
                free++;
            }
            String next = String.valueOf(free);
            once(pen -> pen.port(null, next));
        }));
        return nodes;
    }

    /** The variables the image is made with. */
    private List<Own> owned() {
        return file().facts("ENV").stream().flatMap(one -> one.pairs().entrySet().stream().map(pair -> new Own(one, pair.getKey(), pair.getValue())))
                .toList();
    }

    private List<Own> pairs() {
        return its().pairs().entrySet().stream().map(pair -> new Own(its(), pair.getKey(), pair.getValue())).toList();
    }

    private List<Node> variables() {
        List<Node> nodes = new ArrayList<>(faults(Kind.SECRET));
        for (int i = 0; i < owned().size(); i++) {
            nodes.add(own(i, "variable", () -> owned()));
        }
        nodes.add(more(t("a variable"), () -> once(pen -> pen.variable(free(owned(), "NAME"), ""))));
        return nodes;
    }

    private List<Node> names() {
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < pairs().size(); i++) {
            nodes.add(own(i, "name", () -> pairs()));
        }
        return nodes;
    }

    private static String free(List<Own> all, String wanted) {
        String name = wanted;
        for (int i = 2; ; i++) {
            String its = name;
            if (all.stream().noneMatch(one -> one.name().equals(its))) {
                return name;
            }
            name = wanted + "_" + i;
        }
    }

    /** @param all all of them as they are now, whenever it is asked */
    private Node own(int at, String id, java.util.function.Supplier<List<Own>> all) {
        Own one = all.get().get(at);
        TextField name = field(id + "." + at, one.name(), t("name"), 118, null);
        name.textProperty().addListener((observable, before, text) -> {
            boolean good = text.strip().matches(NAME) && all.get().stream()
                    .noneMatch(other -> other.name().equals(text.strip()) && !other.name().equals(all.get().get(at).name()));
            wrong(name, !good);
            if (good && at < all.get().size()) {
                Own now = all.get().get(at);
                work.change(id + at, pen -> pen.variable(now.step(), now.name(), text.strip(), now.value()));
            }
        });
        Node value = value(id + ".value." + at, one.name(), one.value(), Known.hidden(one.name(), one.value()),
                one.step().is("ARG") ? t("given when it is built") : "", text -> {
            if (at < all.get().size()) {
                Own now = all.get().get(at);
                work.change(id + "value" + at, pen -> pen.variable(now.step(), now.name(), now.name(), text));
            }
        });
        HBox.setHgrow(value, Priority.ALWAYS);
        return line(name, value, cross(() -> {
            Own now = all.get().get(at);
            once(pen -> pen.variable(now.step(), now.name(), null, ""));
        }));
    }

    private List<Node> health() {
        Step now = file().fact("HEALTHCHECK");
        List<Node> nodes = new ArrayList<>();
        if (now == null || now.said().equalsIgnoreCase("NONE")) {
            String test = DockerfileHints.health(file(), DockerfileHints.port(file()), "/");
            nodes.add(created(t("command"), "health.new", ".+", t("add it"), typed ->
                    once(pen -> pen.fact("HEALTHCHECK", "--interval=30s CMD " + typed))));
            if (test != null) {
                nodes.add(Sheet.link(t("ask a page of it"), () -> once(pen -> pen.fact("HEALTHCHECK", "--interval=30s CMD " + test))));
            }
            return nodes;
        }
        String test = now.said().replaceFirst("(?i)^CMD\\s+", "");
        String page = LayerWords.health(file());
        String port = DockerfileHints.port(file());
        if (page.startsWith("/") && test.equals(DockerfileHints.health(file(), port, page))) {
            nodes.add(line(title(t("page")), field("health.page", page, "/", 0, text -> {
                if (text.strip().matches("/[^\\s'\"]*")) {
                    asked(null, DockerfileHints.health(file(), port, text.strip()), "health");
                }
            })));
        } else {
            nodes.add(line(title(t("command")), field("health.test", test, "", 0, text -> {
                if (!text.isBlank()) {
                    asked(null, text.strip(), "health");
                }
            })));
        }
        String every = now.flags().getOrDefault("interval", "30s");
        List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("10s", "10 s"), new Cell<>("30s", "30 s"), new Cell<>("1m", "1 min"),
                new Cell<>("5m", "5 min")));
        if (cells.stream().noneMatch(one -> one.value().equals(every))) {
            cells.add(0, new Cell<>(every, every));
        }
        nodes.add(quiet(t("asked every")));
        nodes.add(new Segments<>(cells, every, cells.size(), value -> {
            rest();
            asked(value, null, "");
        }));
        nodes.add(Sheet.link(t("no longer ask"), () -> once(pen -> pen.fact("HEALTHCHECK", null))));
        return nodes;
    }

    /** @param every null to keep it; @param test null to keep it */
    private void asked(String every, String test, String key) {
        Step now = file().fact("HEALTHCHECK");
        Map<String, String> flags = new java.util.LinkedHashMap<>(now.flags());
        flags.put("interval", every == null ? flags.getOrDefault("interval", "30s") : every);
        String said = test == null ? now.said() : "CMD " + test;
        work.change(key, pen -> pen.fact("HEALTHCHECK", flags.entrySet().stream().map(one -> "--" + one.getKey() + "=" + one.getValue() + " ")
                .collect(Collectors.joining()) + said));
    }

    // What of its folder it never sees

    private List<Node> left() {
        if (!work.leaves()) {
            return List.of(quiet(t("{0} is closed to this account", ".dockerignore")));
        }
        View view = work.view();
        List<Node> nodes = new ArrayList<>(faults(Kind.LEAKS, Kind.HEAVY));
        Collection<String> names = new TreeSet<>(view.there());
        names.removeIf(one -> one.equals(view.name()) || one.endsWith(".dockerignore"));
        if (!names.isEmpty() && names.size() <= MOST) {
            List<String> out = names.stream().filter(one -> DockerfileCheck.ignores(view.ignore(), one)).toList();
            Checks<String>[] all = new Checks[1];
            all[0] = new Checks<>(names.stream().map(one -> new Check<>(one, one, "", Color.WHITE)).toList(), out, () -> {
                List<String> now = all[0].on();
                names.stream().filter(one -> now.contains(one) != DockerfileCheck.ignores(work.view().ignore(), one)).findFirst()
                        .ifPresent(one -> once(() -> {
                            work.leave(one, now.contains(one));
                            return true;
                        }));
            });
            nodes.add(all[0]);
        }
        for (String line : view.left()) {
            if (!names.contains(line.replaceFirst("/$", ""))) {
                nodes.add(line(quiet(line), gap(), cross(() -> once(() -> {
                    work.leave(line, false);
                    return true;
                }))));
            }
        }
        nodes.add(created("*.log", "left.new", "\\S.*", t("add it"), line -> once(() -> {
            work.leave(line, true);
            return true;
        })));
        return nodes;
    }

    // What it is made from

    /** Each image it starts from or takes something of, once. */
    private List<String> images() {
        return file().stages().stream().filter(one -> one.from() < 0 && !one.image().equals("scratch")).map(Stage::image).distinct().toList();
    }

    private List<Node> versions() {
        List<Node> nodes = new ArrayList<>(faults(Kind.NO_VERSION));
        for (String one : images()) {
            nodes.addAll(version(one, LayerWords.image(one)));
        }
        return nodes;
    }

    /** All the stages that start from an image start from another one. */
    private static Work.Act other(String was, String next) {
        return pen -> {
            for (int i = 0; i < Dockerfile.of(pen.text()).stages().size(); i++) {
                Stage one = Dockerfile.of(pen.text()).stages().get(i);
                if (one.from() < 0 && one.image().equals(was)) {
                    pen.image(one, next);
                }
            }
        };
    }

    private List<Node> version(String image, String name) {
        List<Node> nodes = new ArrayList<>();
        String program = Box.bare(image);
        String version = Box.tag(image);
        // While it is typed the image is another one at each sign.
        String[] now = {image};
        TextField tag = field("tag." + program, version, "latest", 150, text -> {
            String next = program + ":" + text.strip();
            if (text.strip().matches(TAG) && work.change("tag" + program, other(now[0], next))) {
                now[0] = next;
            }
        });
        nodes.add(line(title(name), tag));
        boolean known = tagsOf.equals(program);
        if (known && !tags.isEmpty()) {
            nodes.add(new Segments<>(tags.stream().limit(12).map(one -> new Cell<>(one, one)).toList(), version, 3, value ->
                    once(other(now[0], program + ":" + value))));
        } else if (known && !tagsSaid.isEmpty()) {
            nodes.add(quiet(tagsSaid));
        } else {
            nodes.add(Sheet.link(t("other versions"), () -> ask(program)));
        }
        return nodes;
    }

    private void ask(String program) {
        tagsOf = program;
        tags = List.of();
        tagsSaid = t("reading");
        again();
        work.tags(program, got -> {
            if (tagsOf.equals(program)) {
                tags = got;
                tagsSaid = got.isEmpty() ? t("none found") : "";
                refresh();
            }
        }, why -> {
            if (tagsOf.equals(program)) {
                tagsSaid = why;
                refresh();
            }
        });
    }

    private Stage stage() {
        return step == null || step.stage() < 0 || step.stage() >= file().stages().size() ? null : file().stages().get(step.stage());
    }

    private List<Node> image() {
        Stage now = stage();
        List<Node> nodes = new ArrayList<>();
        if (step == null) {
            nodes.add(created("alpine:3.25", "base", "[\\w.-]+([/:][\\w.-]+)*(@sha256:\\w+)?", Words.context("dockerfile", "start"), image ->
                    work.start(image)));
        }
        if (now == null) {
            return nodes;
        }
        if (now.from() < 0) {
            nodes.add(line(title(t("name")), field("image", Box.bare(now.image()), "alpine", 0, text -> {
                if (com.kubo.docker.ImageName.of(text.strip()) != null) {
                    String version = Box.tag(stage().image());
                    work.change("image", pen -> pen.image(stage(), text.strip() + (version.isEmpty() || text.contains(":") ? "" : ":" + version)));
                }
            })));
            nodes.addAll(version(now.image(), t("version")));
        }
        nodes.add(line(title(t("its name")), field("stage", now.name(), now == file().last() ? t("none") : "build", 0, text -> {
            if (text.strip().matches("[a-zA-Z][\\w.-]*")) {
                work.change("stage", pen -> pen.name(stage(), text.strip()));
            }
        })));
        return nodes;
    }

    // One line

    private List<Node> packages() {
        List<Node> nodes = new ArrayList<>();
        Installed now = Installed.of(step, work.raw(step));
        if (now == null) {
            return nodes;
        }
        for (int i = 0; i < now.packages().size(); i++) {
            int at = i;
            HBox row = line(quiet(now.packages().get(i).name()), gap());
            if (now.packages().size() > 1) {
                row.getChildren().add(cross(() -> once(pen -> pen.take(its(), Installed.of(its(), pen.raw(its())).packages().get(at)))));
            }
            nodes.add(row);
        }
        nodes.add(created(t("package"), "package", "[a-z0-9][\\w.+:=~-]*", t("add it"), name -> once(pen -> pen.put(its(), name))));
        return nodes;
    }

    private List<Node> copied() {
        List<Node> nodes = new ArrayList<>();
        List<String> words = step.words();
        TextField what = field("copied.what", String.join(" ", words.subList(0, words.size() - 1)), ".", 0, null);
        TextField to = field("copied.to", step.to(), "/app/", 0, null);
        TextField owner = field("copied.owner", step.flags().getOrDefault("chown", ""), "root", 0, null);
        Function<String, Boolean> write = from -> work.change("copied", pen -> {
            if (what.getText().isBlank() || to.getText().isBlank()) {
                return;
            }
            Map<String, String> flags = new java.util.LinkedHashMap<>(its().flags());
            put(flags, "from", from == null ? flags.getOrDefault("from", "") : from);
            put(flags, "chown", owner.getText().strip());
            pen.write(its(), its().word() + flags.entrySet().stream().map(one ->
                    " --" + one.getKey() + (one.getValue().isEmpty() ? "" : "=" + one.getValue()))
                    .collect(Collectors.joining()) + " " + what.getText().strip() + " " + to.getText().strip());
        });
        for (TextField one : List.of(what, to, owner)) {
            one.textProperty().addListener((observable, before, now) -> write.apply(null));
        }
        List<Stage> before = file().stages().stream().filter(one -> one.index() < step.stage()).toList();
        if (step.is("COPY") && !before.isEmpty()) {
            String from = step.flags().getOrDefault("from", "");
            Stage its = from.isEmpty() ? null : file().stage(from);
            List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("", t("the folder"))));
            before.forEach(one -> cells.add(new Cell<>(called(one), LayerWords.name(file(), one))));
            if (!from.isEmpty() && its == null) {
                cells.add(new Cell<>(from, from));
            }
            nodes.add(quiet(t("comes from")));
            nodes.add(new Segments<>(cells, its == null ? from : called(its), Math.min(3, cells.size()), value -> once(() -> write.apply(value))));
        }
        nodes.add(line(title(t("takes in")), what));
        nodes.add(line(title(t("puts in")), to));
        nodes.add(line(title(t("belongs to")), owner));
        return nodes;
    }

    private static String called(Stage stage) {
        return stage.name().isEmpty() ? String.valueOf(stage.index()) : stage.name();
    }

    private static void put(Map<String, String> flags, String name, String value) {
        if (value.isEmpty()) {
            flags.remove(name);
        } else {
            flags.put(name, value);
        }
    }

    private List<Node> written() {
        String raw = work.raw(step);
        TextArea area = area("line", raw, (int) raw.lines().count() + 1, text -> {
            if (!text.isBlank()) {
                work.change("line", pen -> pen.write(its(), text));
            }
        });
        return List.of(area);
    }

    // One more

    private List<Node> adds() {
        List<Node> nodes = new ArrayList<>();
        Dockerfile file = file();
        if (file.stages().isEmpty()) {
            return nodes;
        }
        if (file.stages().size() > 1) {
            int now = stage < 0 || stage >= file.stages().size() ? file.stages().size() - 1 : stage;
            nodes.add(new Segments<>(file.stages().stream().map(one -> new Cell<>(one.index(), LayerWords.name(file, one))).toList(), now,
                    Math.min(3, file.stages().size()),
                    value -> {
                        stage = value;
                        again();
                    }));
        }
        TextField command = typed("add.command", "npm run build");
        add(nodes, line(title(t("a command")), command), () -> !command.getText().isBlank(), pen ->
                pen.add(into(), "RUN " + command.getText().strip()));
        String usual = DockerfileHints.installs(base(into()), "curl");
        if (usual != null) {
            TextField packages = typed("add.packages", "curl");
            add(nodes, line(title(t("packages")), packages), () -> packages.getText().strip()
                    .matches("[a-z0-9][\\w.+:=~-]*( +[a-z0-9][\\w.+:=~-]*)*"), pen -> {
                Stage its = into();
                Step there = its.steps().stream().filter(one -> Installed.of(one, pen.raw(one)) != null).findFirst().orElse(null);
                if (there == null) {
                    Step first = its.steps().isEmpty() || !its.steps().get(0).is("WORKDIR") ? its.base() : its.steps().get(0);
                    pen.after(first, DockerfileHints.installs(base(its), packages.getText().strip()));
                    return;
                }
                for (String one : packages.getText().strip().split(" +")) {
                    pen.put(Dockerfile.of(pen.text()).steps().get(there.index()), one);
                }
            });
        }
        TextField what = typed("add.what", "config/");
        TextField to = typed("add.to", "/app/config/");
        add(nodes, line(title(t("files")), what, quiet("→"), to), () -> !what.getText().isBlank() && !to.getText().isBlank(),
                pen -> pen.add(into(), "COPY " + what.getText().strip() + " " + to.getText().strip()));
        return nodes;
    }

    /** Under the fields, the word that adds what they say. */
    private void add(List<Node> nodes, HBox fields, java.util.function.BooleanSupplier good, Work.Act act) {
        Runnable make = () -> {
            fields.getChildren().stream().filter(TextField.class::isInstance).map(TextField.class::cast)
                    .forEach(one -> wrong(one, !good.getAsBoolean()));
            if (good.getAsBoolean()) {
                once(act);
            }
        };
        fields.getChildren().stream().filter(TextField.class::isInstance).map(TextField.class::cast)
                .forEach(one -> one.setOnAction(event -> make.run()));
        fields.getChildren().add(Sheet.link(t("add it"), make));
        nodes.add(fields);
    }

    private static TextField typed(String id, String prompt) {
        TextField field = new TextField();
        field.setId(id);
        field.setPromptText(prompt);
        field.getStyleClass().add("kfield");
        field.setMinWidth(30);
        HBox.setHgrow(field, Priority.ALWAYS);
        return field;
    }

    private Stage into() {
        List<Stage> all = file().stages();
        return all.get(stage < 0 || stage >= all.size() ? all.size() - 1 : stage);
    }

    /** The image a stage is made over in the end. */
    private String base(Stage one) {
        Stage its = one;
        while (its.from() >= 0) {
            its = file().stages().get(its.from());
        }
        return its.image();
    }
}
