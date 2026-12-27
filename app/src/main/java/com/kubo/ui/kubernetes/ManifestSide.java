package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ImageName;
import com.kubo.docker.Known;
import com.kubo.docker.ReadyMade;
import com.kubo.i18n.Words;
import com.kubo.kubernetes.Manifest;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Mount;
import com.kubo.kubernetes.Manifest.Port;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Take;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Variable;
import com.kubo.kubernetes.Manifest.Way;
import com.kubo.kubernetes.ManifestCheck;
import com.kubo.kubernetes.ManifestCheck.Flaw;
import com.kubo.kubernetes.ManifestEdit;
import com.kubo.kubernetes.ManifestEdit.Probe;
import com.kubo.kubernetes.ManifestMade;
import com.kubo.kubernetes.ManifestRead;
import com.kubo.model.docker.Box;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.drawn.RibSlider;
import com.kubo.ui.kubernetes.ManifestHands.Part;
import com.kubo.ui.kubernetes.ManifestMap.View;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** All that a file of Kubernetes, or one of its objects, is set to. */
final class ManifestSide extends PartRows<Part> {

    /** What the settings ask of the page they are on. */
    interface Work extends ManifestHands {

        interface Act {
            void on(ManifestEdit pen) throws Refused;
        }

        View view();

        /** @param key what is changed: the same one again takes the place of the change before */
        boolean change(String key, Act act);

        /** Writes more after what is there, and looks at it. */
        void add(String text);

        void drop(Thing one);

        void rest();

        void tags(String image, Consumer<List<String>> got, Consumer<String> missed);
    }

    private static final long MEGA = 1L << 20;
    private static final long GIGA = 1L << 30;

    private final Work work;
    /** The object, null for the whole file. */
    private Thing thing;
    /** Which of its containers. */
    private int container;
    private Object which;
    private String tagsOf = "";
    private List<String> tags = List.of();
    private String tagsSaid = "";

    ManifestSide(Work work) {
        this.work = work;
    }

    // What it is asked

    @Override
    protected Told told(Part part) {
        View view = work.view();
        String words = ManifestTold.of(view, thing, its(), part);
        if (part != Part.FLAWS) {
            return new Told(ManifestTold.name(part), words);
        }
        List<Flaw> all = thing == null ? view.ofMine() : view.of(thing);
        return new Told(ManifestTold.name(part), words, all.stream().anyMatch(Flaw::grave) ? BAD : WARN, !all.isEmpty());
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected void forget() {
        which = null;
    }

    /** @param thing null for the whole file; @param part the one that is opened, null to leave it as it is; @param which one of its things */
    void show(Thing thing, Part part, Object which) {
        boolean other = empty() || !same(thing, this.thing);
        this.thing = thing;
        if (other) {
            container = 0;
        }
        if (part != null || other) {
            this.which = which;
        }
        show(other ? ManifestTold.parts(thing) : null, part == null && other ? usual() : part);
    }

    @Override
    protected Part usual() {
        return thing != null ? null : work.view().ofMine().isEmpty() ? Part.THINGS : Part.FLAWS;
    }

    /** The same object, as the text tells it now. */
    void now(Thing thing) {
        this.thing = thing;
        refresh();
    }

    private static boolean same(Thing one, Thing other) {
        return one == other || one != null && other != null && one.where().file() == other.where().file()
                && one.where().document() == other.where().document()
                && one.kind().equals(other.kind()) && one.name().equals(other.name());
    }

    private boolean mine() {
        return thing == null || work.view().mine(thing);
    }

    private Container its() {
        List<Container> all = thing == null || thing.work() == null ? List.of() : thing.work().containers();
        return all.isEmpty() ? null : all.get(Math.min(container, all.size() - 1));
    }

    private boolean change(String key, Work.Act act) {
        return work.change(thing.kind() + thing.name() + container + " " + key, act);
    }

    private void once(Work.Act act) {
        once(() -> work.change("", act));
    }

    /** One of several containers is looked at. */
    @Override
    protected Node first() {
        if (thing == null) {
            return null;
        }
        VBox first = new VBox(10);
        if (!mine()) {
            first.getChildren().add(quiet(t("told in {0}", work.view().file(thing))));
        }
        List<Container> all = thing.work() == null ? List.of() : thing.work().containers();
        if (all.size() > 1) {
            List<Cell<Integer>> cells = new ArrayList<>();
            for (int i = 0; i < all.size(); i++) {
                cells.add(new Cell<>(i, all.get(i).name().isEmpty() ? String.valueOf(i + 1) : all.get(i).name()));
            }
            first.getChildren().add(new Segments<>(cells, Math.min(container, all.size() - 1), Math.min(3, all.size()), value -> {
                container = value;
                refresh();
            }));
        }
        return first.getChildren().isEmpty() ? null : first;
    }

    @Override
    protected Node last() {
        VBox last = new VBox(12);
        last.getStyleClass().add("bench-last");
        if (thing == null) {
            return null;
        }
        Thing one = thing;
        if (mine()) {
            if (!ManifestTold.known(one)) {
                last.getChildren().add(Sheet.link(t("in the text"), work::text));
            }
            Button out = Sheet.link(t("take it out of the file"), () -> work.drop(one));
            out.getStyleClass().add("page-link-danger");
            last.getChildren().add(out);
        }
        return last;
    }

    @Override
    protected List<Node> inside(Part part) {
        if (thing != null && !mine()) {
            return List.of(quiet(t("told in {0}", work.view().file(thing))));
        }
        return switch (part) {
            case FLAWS -> flaws();
            case THINGS -> things();
            case SPACE -> space();
            case ADD -> adds();
            case IMAGE -> its() == null ? List.of() : image(its());
            case COPIES -> copies();
            case SCHEDULE -> schedule();
            case PORTS -> its() == null ? List.of() : ports(its());
            case VARIABLES -> its() == null ? List.of() : variables(its());
            case GIVEN -> its() == null ? List.of() : given(its());
            case MEMORY -> its() == null ? List.of() : memory(its());
            case CORES -> its() == null ? List.of() : cores(its());
            case CHECKS -> its() == null ? List.of() : checks(its());
            case LEADS -> leads();
            case WAYS -> ways();
            case OPEN -> open();
            case RULES -> rules();
            case CERTIFICATES -> certificates();
            case VALUES -> values();
            case ROOM -> room();
            case BETWEEN -> between();
        };
    }

    // The whole file

    private List<Node> flaws() {
        List<Node> nodes = new ArrayList<>();
        for (Flaw flaw : thing == null ? work.view().ofMine() : work.view().of(thing)) {
            String its = thing == null && flaw.thing() != null ? ManifestWords.name(flaw.thing()) + "  " : "";
            String cure = ManifestWords.cure(flaw);
            nodes.add(fault(its + ManifestWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw)));
        }
        return nodes;
    }

    private List<Node> things() {
        // What is called the same goes together: what runs, and its service.
        Map<String, List<Thing>> named = new LinkedHashMap<>();
        for (Thing one : work.view().all().things()) {
            if (work.view().mine(one)) {
                named.computeIfAbsent(ManifestWords.name(one), any -> new ArrayList<>()).add(one);
            }
        }
        List<Node> nodes = new ArrayList<>();
        named.forEach((said, its) -> {
            Label name = quiet(said);
            name.getStyleClass().add("bench-line");
            name.setMinWidth(0);
            HBox row = line(name, gap());
            if (its.size() == 1) {
                row.getChildren().add(quiet(ManifestWords.kind(its.get(0))));
            } else {
                its.sort(Comparator.comparingInt(one -> one.role() == Role.WORK ? 0 : 1));
                its.forEach(one -> row.getChildren().add(word(ManifestWords.kind(one), () -> work.open(one, null, null))));
            }
            row.getStyleClass().add("bench-answer");
            row.setOnMouseClicked(event -> work.open(its.get(0), null, null));
            nodes.add(row);
        });
        return nodes;
    }

    private List<Node> space() {
        List<String> all = work.view().spaces();
        return List.of(field("space", all.size() == 1 ? all.get(0) : "", all.size() > 1 ? String.join(", ", all) : "default", 0, text -> {
            String name = text.strip();
            if (name.isEmpty() || name.matches(ManifestMade.NAME)) {
                work.change("space", pen -> pen.space(name));
            }
        }));
    }

    private String spaceOf() {
        List<String> all = work.view().spaces();
        return all.size() == 1 ? all.get(0) : "";
    }

    private String free(Role role, String wanted) {
        Manifest all = work.view().all();
        String name = wanted;
        for (int i = 2; taken(all, role, name); i++) {
            name = wanted + "-" + i;
        }
        return name;
    }

    private static boolean taken(Manifest all, Role role, String name) {
        return all.of(role).stream().anyMatch(one -> one.name().equals(name));
    }

    private List<Node> adds() {
        List<Node> nodes = new ArrayList<>();
        TextField name = new TextField();
        name.setPromptText(t("name"));
        TextField image = new TextField();
        image.setPromptText("nginx:1.30-alpine");
        TextField port = new TextField();
        port.setPromptText("80");
        int width = 0;
        for (TextField one : List.of(name, image, port)) {
            one.getStyleClass().add("kfield");
            one.setId("add." + width++);
            one.setMinWidth(30);
        }
        port.setPrefWidth(58);
        port.setMaxWidth(58);
        name.setPrefWidth(112);
        name.setMaxWidth(112);
        HBox.setHgrow(image, Priority.ALWAYS);
        // The port most people know the image by.
        image.textProperty().addListener((observable, before, now) -> {
            Known known = Known.of(now.strip());
            int usual = known != null && known.port() > 0 ? known.port()
                    : ReadyMade.ALL.stream().filter(one -> Box.program(one.image()).equals(Box.program(now.strip())))
                    .mapToInt(one -> one.doors().get(0).inside()).findFirst()
                    .orElse(0);
            if (usual > 0) {
                port.setText(String.valueOf(usual));
            }
        });
        Runnable make = () -> {
            String its = image.getText().strip();
            boolean good = ImageName.of(its) != null;
            String called = name.getText().isBlank() && good ? Box.program(its).toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9-]", "-")
                    : name.getText().strip();
            int number = port.getText().isBlank() ? 80 : number(port.getText(), 65_535);
            wrong(image, !good);
            wrong(name, good && !called.matches(ManifestMade.NAME));
            wrong(port, number < 1);
            if (good && called.matches(ManifestMade.NAME) && number > 0) {
                work.add(ManifestMade.program(spaceOf(), free(Role.WORK, called), its, number));
            }
        };
        port.setOnAction(event -> make.run());
        image.setOnAction(event -> make.run());
        nodes.add(line(title(t("a program")), name));
        nodes.add(line(title(t("image")), image, port));
        nodes.add(line(gap(), Sheet.link(t("add it"), make)));
        List<Thing> services = work.view().all().of(Role.SERVICE);
        HBox others = line();
        others.setSpacing(18);
        if (!services.isEmpty()) {
            others.getChildren().add(more(t("an address"), () -> {
                Thing to = services.stream().filter(one -> work.view().all().of(Role.DOOR).stream().noneMatch(door -> door.door().rules().stream()
                        .anyMatch(rule -> rule.service().equals(one.name())))).findFirst().orElse(services.get(0));
                String way = to.service().ways().isEmpty() ? "80" : String.valueOf(to.service().ways().get(0).port());
                work.add(ManifestMade.door(spaceOf(), free(Role.DOOR, to.name()), to.name() + ".example.com", to.name(), way));
            }));
        }
        others.getChildren().addAll(more(t("a config"), () -> work.add(ManifestMade.config(spaceOf(), free(Role.CONFIG, "config")))),
                more(t("a secret"), () -> work.add(ManifestMade.secret(spaceOf(), free(Role.SECRET, "secrets"),
                List.of("PASSWORD", ReadyMade.secret())))));
        nodes.add(others);
        nodes.add(line(more(t("room on a disk"), () -> work.add(ManifestMade.claim(spaceOf(), free(Role.CLAIM, "data"), "10Gi")))));
        return nodes;
    }

    // What runs

    private List<Node> image(Container its) {
        List<Node> nodes = new ArrayList<>();
        String program = Box.bare(its.image());
        String version = Box.tag(its.image());
        nodes.add(line(title(t("name")), field("image.name", program, "nginx", 0, text -> {
            if (ImageName.of(text.strip()) != null) {
                change("image", pen -> pen.image(thing, its(), text.strip() + (version.isEmpty() ? "" : ":" + version)));
            }
        })));
        TextField tag = field("image.tag", version, "latest", 150, text -> {
            if (text.strip().matches("[\\w][\\w.-]{0,127}")) {
                change("image", pen -> pen.image(thing, its(), program + ":" + text.strip()));
            }
        });
        nodes.add(line(title(t("version")), tag));
        boolean known = tagsOf.equals(program);
        if (known && !tags.isEmpty()) {
            nodes.add(new Segments<>(tags.stream().limit(12).map(one -> new Cell<>(one, one)).toList(), version, 3,
                    value -> once(pen -> pen.image(thing, its(), program + ":" + value))));
        } else if (known && !tagsSaid.isEmpty()) {
            nodes.add(quiet(tagsSaid));
        } else if (!program.isEmpty()) {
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

    private List<Node> copies() {
        Thing scaler = ManifestWords.scaler(thing, work.view().all());
        if (scaler != null) {
            return List.of(line(quiet(t("{0} looks after them", scaler.name())), gap(),
                    Sheet.link(t("see"), () -> work.open(scaler, Part.BETWEEN, null))));
        }
        int now = thing.work().copies();
        TextField many = field("copies", String.valueOf(now), "1", 52, text -> {
            int figure = number(text, 500);
            if (figure >= 0) {
                change("copies", pen -> pen.copies(thing, figure));
            }
        });
        Button less = chip("−", MapSigns.MUTED, 34, () -> once(pen -> pen.copies(thing, Math.max(0, thing.work().copies() - 1))));
        Button more = chip("+", MapSigns.MUTED, 34, () -> once(pen -> pen.copies(thing, thing.work().copies() + 1)));
        less.setDisable(now <= 0);
        boolean alone = thing.work().takes().stream().anyMatch(take -> take.role() == Role.CLAIM) && thing.kind().equals("Deployment");
        List<Node> nodes = new ArrayList<>(List.of(line(less, many, more, gap(),
                now > 0 ? Sheet.link(t("stop it"), () -> once(pen -> pen.copies(thing, 0)))
                : Sheet.link(t("start it"), () -> once(pen -> pen.copies(thing, 1))))));
        if (thing.kind().equals("Deployment") && !alone) {
            nodes.add(Sheet.link(t("more when they are busy"), () -> work.add(ManifestMade.scaler(thing.space(), thing.name(), thing.kind(),
                    Math.max(1, thing.work().copies()),
                    Math.max(1, thing.work().copies()) * 3))));
        }
        return nodes;
    }

    private List<Node> schedule() {
        String now = thing.work().schedule();
        List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("0 * * * *", KubeWords.timer("0 * * * *")),
                new Cell<>("0 3 * * *", KubeWords.timer("0 3 * * *")),
                new Cell<>("0 3 * * 0", KubeWords.timer("0 3 * * 0"))));
        return List.of(line(title("cron"), field("schedule", now, "0 3 * * *", 0, text -> {
            if (text.strip().matches("(@[a-z]+|\\S+ +\\S+ +\\S+ +\\S+ +\\S+)")) {
                change("schedule", pen -> pen.schedule(thing, text.strip()));
            }
        })), new Segments<>(cells, now, 1, value -> once(pen -> pen.schedule(thing, value))));
    }

    private List<Node> ports(Container its) {
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < its.ports().size(); i++) {
            Port port = its.ports().get(i);
            int at = i;
            TextField[] fields = new TextField[2];
            fields[0] = field("port.number." + i, String.valueOf(port.number()), "80", 66, text -> port(at, fields));
            fields[1] = field("port.name." + i, port.name(), t("no name"), 0, text -> port(at, fields));
            HBox row = line(fields[0], fields[1], cross(() -> once(pen -> pen.port(thing, its(), its().ports().get(at), null))));
            mark(row, port.equals(which));
            nodes.add(row);
        }
        nodes.add(more(t("a port"), () -> once(pen -> pen.port(thing, its(), null, new Port("", its().ports().isEmpty() ? 80 : 8080, "")))));
        return nodes;
    }

    private void port(int at, TextField[] fields) {
        int number = number(fields[0].getText(), 65_535);
        String name = fields[1].getText().strip();
        boolean good = name.isEmpty() || name.matches("[a-z0-9]([a-z0-9-]{0,13}[a-z0-9])?");
        wrong(fields[0], number < 1);
        wrong(fields[1], !good);
        if (number > 0 && good) {
            change("port " + at, pen -> pen.port(thing, its(), its().ports().get(at), new Port(name, number, its().ports().get(at).protocol())));
        }
    }

    private List<Node> variables(Container its) {
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < its.variables().size(); i++) {
            nodes.add(variable(its.variables().get(i), i));
        }
        for (String from : thing.work().takes().stream().filter(take -> take.at().isEmpty() && take.key().isEmpty() && take.role() != Role.CLAIM)
                .map(Take::name).distinct()
                .toList()) {
            nodes.add(quiet(t("and those of {0}", from)));
        }
        nodes.add(more(t("add a variable"), () -> {
            String name = "NAME";
            for (int i = 2; named(its(), name); i++) {
                name = "NAME_" + i;
            }
            String fresh = name;
            which = fresh;
            once(pen -> pen.variable(thing, its(), -1, fresh, ""));
        }));
        return nodes;
    }

    private static boolean named(Container its, String name) {
        return its.variables().stream().anyMatch(one -> one.name().equals(name));
    }

    private Node variable(Variable one, int i) {
        TextField name = field("var.name." + i, one.name(), "NAME", 136, text -> {
            if (text.strip().matches("[-._a-zA-Z][-._a-zA-Z0-9]*")) {
                change("variable " + i, pen -> {
                    Variable now = its().variables().get(i);
                    if (now.value() != null) {
                        pen.variable(thing, its(), i, text.strip(), now.value());
                    }
                });
            }
        });
        name.setDisable(one.value() == null);
        HBox row = line(name);
        if (one.value() == null) {
            Label from = quiet(one.from());
            from.setMinWidth(0);
            from.getStyleClass().add("bench-line");
            row.getChildren().addAll(from, gap());
        } else {
            boolean secret = Known.hidden(one.name(), one.value());
            row.getChildren().add(value("var.value." + i, one.name(), one.value(), secret, "",
                    text -> change("variable " + i, pen -> pen.variable(thing, its(), i, its().variables().get(i).name(), text))));
            if (secret) {
                row.getChildren().add(Sheet.link("→ secret", () -> hide(i)));
            }
        }
        row.getChildren().add(cross(() -> once(pen -> pen.drop(thing, its(), i))));
        mark(row, one.name().equals(which));
        return row;
    }

    /** Into the secret it takes others from already, or one that is made for it. */
    private void hide(int i) {
        View view = work.view();
        Thing into = thing.work().takes().stream().filter(take -> take.role() == Role.SECRET)
                .map(take -> view.all().named(Role.SECRET, take.name(), thing))
                .filter(one -> view.mine(one) && one.kind().equals("Secret")).findFirst().orElse(null);
        Variable now = its().variables().get(i);
        once(pen -> pen.hide(thing, its(), i, into));
        if (into == null) {
            work.add(ManifestMade.secret(thing.space(), thing.name() + "-secrets", List.of(now.name(), now.value())));
        }
    }

    /** The configs, the secrets and the room on disks it is given, and those it could be. */
    private List<Node> given(Container its) {
        List<Node> nodes = new ArrayList<>();
        Manifest all = work.view().all();
        for (int i = 0; i < its.mounts().size(); i++) {
            Mount mount = its.mounts().get(i);
            int at = i;
            Label name = title(mount.volume());
            name.setPrefWidth(120);
            name.getStyleClass().add("bench-line");
            TextField folder = field("mount." + i, mount.at(), "/data", 0, text -> {
                if (text.strip().matches("/.+")) {
                    change("mount " + at, pen -> pen.mountAt(thing, its(), its().mounts().get(at), text.strip()));
                }
            });
            HBox row = line(name, quiet("→"), folder, cross(() -> once(pen -> pen.unmount(thing, its(), its().mounts().get(at)))));
            mark(row, mount.at().equals(which));
            nodes.add(row);
        }
        for (Thing one : all.things()) {
            boolean values = one.role() == Role.CONFIG || one.role() == Role.SECRET;
            if (!values && one.role() != Role.CLAIM || !one.near(thing) || one.name().isEmpty()) {
                continue;
            }
            boolean folder = thing.work().takes().stream().anyMatch(take ->
                    take.role() == one.role() && take.name().equals(one.name()) && !take.at().isEmpty());
            boolean whole = values && thing.work().takes().stream().anyMatch(take ->
                    take.role() == one.role() && take.name().equals(one.name()) && take.at().isEmpty()
                    && take.key().isEmpty());
            if (!values && folder) {
                continue;
            }
            Label name = quiet(one.name());
            name.getStyleClass().add("bench-line");
            name.setMinWidth(0);
            HBox row = line(name, gap());
            if (values) {
                row.getChildren().add(chip(t("as variables"), whole ? FineSigns.VIOLET : MapSigns.MUTED, 0, () ->
                        once(pen -> pen.whole(thing, its(), one, !whole))));
            }
            if (!folder) {
                row.getChildren().add(chip(t("as a folder"), MapSigns.MUTED, 0, () -> once(pen -> pen.mount(thing, its(), one,
                        one.role() == Role.CLAIM ? place(its()) : "/etc/" + one.name()))));
            }
            mark(row, one.name().equals(which));
            nodes.add(row);
        }
        if (nodes.isEmpty()) {
            nodes.add(quiet(t("no config, secret or room on a disk in these files")));
        }
        return nodes;
    }

    /** Where it keeps its data, when that is known. */
    private static String place(Container its) {
        Known known = Known.of(its.image());
        String usual = known == null || known.at().isEmpty() ? "/data" : known.at();
        return its.mounts().stream().anyMatch(one -> one.at().equals(usual)) ? usual + "-2" : usual;
    }

    private List<Node> memory(Container its) {
        List<Double> steps = LongStream.of(64, 128, 192, 256, 384, 512, 768, 1024, 1536, 2048, 3072, 4096, 6144, 8192, 12_288, 16_384)
                .mapToObj(size -> (double) size * MEGA)
                .toList();
        RibSlider slider = new RibSlider(steps, its.memory(), its.asked(), size -> size <= 0 ? t("no limit") : ManifestWords.size((long) size),
                size -> change("memory", pen -> pen.memory(thing, its(), (long) size)));
        TextField kept = field("memory.kept", its.asked() == 0 ? "" : ManifestEdit.size(its.asked()), "128Mi", 90, text -> {
            String said = text.strip();
            if (said.isEmpty() || said.matches("\\d+(\\.\\d+)?(Ki|Mi|Gi|k|M|G)?")) {
                change("memory kept", pen -> pen.kept(thing, its(), said));
            }
        });
        wrong(kept, its.memory() > 0 && its.asked() > its.memory());
        return List.of(slider, line(title(t("kept for it")), kept));
    }

    private List<Node> cores(Container its) {
        List<Double> steps = List.of(0.1, 0.25, 0.5, 0.75, 1.0, 1.5, 2.0, 3.0, 4.0, 6.0, 8.0);
        return List.of(new RibSlider(steps, its.cores(), its.askedCores(), one ->
                one <= 0 ? t("no limit") : one == 1 ? t("1 core") : t("{0} cores", ManifestTold.figure(one)),
                one -> change("cores", pen -> pen.cores(thing, its(), one))));
    }

    private List<Node> checks(Container its) {
        List<Node> nodes = new ArrayList<>();
        probe(nodes, its, Probe.READY, its.ready(), t("is it ready"));
        probe(nodes, its, Probe.ALIVE, its.alive(), t("is it alive"));
        return nodes;
    }

    private void probe(List<Node> nodes, Container its, Probe which, String now, String name) {
        String usual = its.ports().isEmpty() ? "80" : its.ports().get(0).name().isEmpty() ? String.valueOf(its.ports().get(0).number())
                : its.ports().get(0).name();
        if (now.isEmpty()) {
            nodes.add(line(quiet(name), gap(), Sheet.link(t("ask its port"), () -> once(pen -> pen.probe(thing, its(), which, "", usual)))));
            return;
        }
        boolean page = now.startsWith("/") && now.contains(" ");
        boolean command = !page && now.contains(" ");
        nodes.add(line(quiet(name), gap(), Sheet.link(t("no longer ask"), () -> once(pen -> pen.probe(thing, its(), which, "", "")))));
        if (command) {
            Label said = quiet(now);
            said.setMinWidth(0);
            nodes.add(line(said, gap(), Sheet.link(t("in the text"), work::text)));
            return;
        }
        String port = page ? now.substring(now.lastIndexOf(' ') + 1) : now;
        TextField[] fields = new TextField[2];
        Runnable typed = () -> {
            String at = fields[0].getText().strip();
            String to = fields[1].getText().strip();
            wrong(fields[0], !at.isEmpty() && !at.startsWith("/"));
            wrong(fields[1], !to.matches("[a-z0-9-]+"));
            if ((at.isEmpty() || at.startsWith("/")) && to.matches("[a-z0-9-]+")) {
                change("probe " + which, pen -> pen.probe(thing, its(), which, at, to));
            }
        };
        fields[0] = field("probe.path." + which, page ? now.substring(0, now.lastIndexOf(' ')) : "", t("it only has to answer"), 0, text ->
                typed.run());
        fields[1] = field("probe.port." + which, port, usual, 76, text -> typed.run());
        nodes.add(line(fields[0], quiet(t("port")), fields[1]));
    }

    // Who leads to it

    private List<Node> leads() {
        List<Thing> works = work.view().all().of(Role.WORK).stream().filter(one ->
                one.near(thing) && !one.kind().endsWith("Job") && !one.work().labels().isEmpty()).toList();
        List<Thing> behind = work.view().all().behind(thing);
        if (works.isEmpty()) {
            return List.of(quiet(t("nothing runs in these files")));
        }
        return List.of(new Segments<>(works.stream().map(one -> new Cell<>(one, one.name())).toList(), behind.isEmpty() ? null : behind.get(0),
                Math.min(3, works.size()),
                value -> once(pen -> pen.lead(thing, value))));
    }

    private List<Node> ways() {
        List<Node> nodes = new ArrayList<>();
        boolean machines = thing.service().open();
        for (Way way : thing.service().ways()) {
            int at = way.index();
            TextField[] fields = new TextField[3];
            fields[0] = field("way.port." + at, String.valueOf(way.port()), "80", 62, text -> way(at, fields));
            fields[1] = field("way.target." + at, way.target(), "http", 0, text -> way(at, fields));
            fields[2] = field("way.node." + at, way.node() == 0 ? "" : String.valueOf(way.node()), t("any"), 66, text -> way(at, fields));
            HBox row = line(fields[0], quiet("→"), fields[1]);
            if (machines) {
                row.getChildren().addAll(quiet(t("on the machines")), fields[2]);
            }
            row.getChildren().add(cross(() -> once(pen -> pen.way(thing, thing.service().ways().get(at), null))));
            mark(row, way.equals(which));
            nodes.add(row);
        }
        nodes.add(more(t("a port"), () -> once(pen -> {
            Port to = work.view().all().behind(thing).stream().flatMap(one -> one.work().containers().stream()).flatMap(one -> one.ports().stream())
                    .filter(port -> thing.service().ways().stream().noneMatch(way ->
                    way.target().equals(port.name()) || way.target().equals(String.valueOf(port.number()))))
                    .findFirst().orElse(new Port("", 8080, ""));
            pen.way(thing, null, new Way(0, "", to.number(), to.name().isEmpty() ? String.valueOf(to.number()) : to.name(), 0));
        })));
        return nodes;
    }

    private void way(int at, TextField[] fields) {
        int port = number(fields[0].getText(), 65_535);
        String target = fields[1].getText().strip();
        String node = fields[2].getText().strip();
        int on = node.isEmpty() ? 0 : number(node, 65_535);
        wrong(fields[0], port < 1);
        wrong(fields[1], !target.matches("[a-z0-9-]+"));
        wrong(fields[2], on < 0 || on > 0 && (on < 30_000 || on > 32_767));
        if (port > 0 && target.matches("[a-z0-9-]+") && on >= 0) {
            Way now = thing.service().ways().get(at);
            change("way " + at, pen -> pen.way(thing, thing.service().ways().get(at), new Way(at, now.name(), port, target, on)));
        }
    }

    private List<Node> open() {
        String now = thing.service().type();
        List<Cell<String>> cells = new ArrayList<>(List.of("ClusterIP", "NodePort", "LoadBalancer").stream()
                .map(one -> new Cell<>(one, ManifestWords.type(one))).toList());
        if (cells.stream().noneMatch(one -> one.value().equals(now))) {
            cells.add(new Cell<>(now, ManifestWords.type(now)));
        }
        return List.of(new Segments<>(cells, now, 1, value -> once(pen -> pen.type(thing, value))));
    }

    // By where people come in

    private List<Node> rules() {
        List<Node> nodes = new ArrayList<>();
        List<Thing> services = work.view().all().of(Role.SERVICE).stream().filter(one -> one.near(thing)).toList();
        for (int i = 0; i < thing.door().rules().size(); i++) {
            Rule rule = thing.door().rules().get(i);
            int at = i;
            if (!ManifestEdit.easy(thing, rule) || rule.at()[0] < 0) {
                HBox row = line(quiet((rule.host().isEmpty() ? t("any address") : rule.host()) + rule.path() + " → " + rule.service()), gap(),
                        Sheet.link(t("in the text"), work::text));
                nodes.add(row);
                continue;
            }
            TextField host = field("rule.host." + i, rule.host(), t("any address"), 0, text -> {
                String said = text.strip();
                if (said.isEmpty() || said.matches("(\\*\\.)?([a-z0-9]([a-z0-9-]*[a-z0-9])?)(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*")) {
                    change("host " + at, pen -> pen.rule(thing, now(at), new Rule(said, now(at).path(), now(at).service(), now(at).port(),
                            now(at).at())));
                }
            });
            TextField path = field("rule.path." + i, rule.path(), "/", 78, text -> {
                if (text.strip().startsWith("/")) {
                    change("path " + at, pen -> pen.rule(thing, now(at), new Rule(now(at).host(), text.strip(), now(at).service(), now(at).port(),
                            now(at).at())));
                }
            });
            HBox row = line(host, path, cross(() -> once(pen -> pen.rule(thing, now(at), null))));
            VBox both = new VBox(6, row);
            if (!services.isEmpty()) {
                both.getChildren().add(new Segments<>(services.stream().map(one -> new Cell<>(one.name(), one.name())).toList(), rule.service(),
                        Math.min(3, services.size()),
                        value -> once(pen -> pen.rule(thing, now(at), new Rule(now(at).host(), now(at).path(), value, port(services, value),
                        now(at).at())))));
            }
            Thing to = work.view().all().named(Role.SERVICE, rule.service(), thing);
            if (to != null && to.service().ways().size() > 1) {
                both.getChildren().add(line(title(t("port")), new Segments<>(to.service().ways().stream()
                        .map(way -> new Cell<>(String.valueOf(way.port()), String.valueOf(way.port())))
                        .toList(), rule.port(), value -> once(pen -> pen.rule(thing, now(at),
                        new Rule(now(at).host(), now(at).path(), now(at).service(), value, now(at).at()))))));
            }
            row.getStyleClass().add("bench-item");
            if (rule.host().equals(which)) {
                row.getStyleClass().add("bench-asked");
            }
            nodes.add(both);
        }
        if (!services.isEmpty() && thing.kind().equals("Ingress") && thing.api().equals("networking.k8s.io/v1")) {
            nodes.add(more(t("an address"), () -> once(pen -> {
                Thing to = services.get(0);
                pen.rule(thing, null, new Rule(to.name() + ".example.com", "/", to.name(), port(services, to.name()), new int[0]));
            })));
        }
        return nodes;
    }

    private Rule now(int at) {
        return thing.door().rules().get(at);
    }

    private static String port(List<Thing> services, String name) {
        return services.stream().filter(one -> one.name().equals(name)).flatMap(one -> one.service().ways().stream())
                .map(way -> String.valueOf(way.port())).findFirst()
                .orElse("80");
    }

    private List<Node> certificates() {
        List<String> now = thing.door().secrets();
        if (!thing.kind().equals("Ingress")) {
            return List.of(line(quiet(now.isEmpty() ? t("none") : String.join(", ", now)), gap(), Sheet.link(t("in the text"), work::text)));
        }
        if (now.size() > 1) {
            return List.of(line(quiet(String.join(", ", now)), gap(), Sheet.link(t("in the text"), work::text)));
        }
        List<Node> nodes = new ArrayList<>();
        if (now.isEmpty()) {
            nodes.add(Sheet.link(t("show one"), () -> once(pen -> pen.certificate(thing, thing.name() + "-tls"))));
        } else {
            nodes.add(line(title("secret"), field("tls", now.get(0), "shop-tls", 0, text -> {
                if (text.strip().matches(ManifestMade.NAME)) {
                    change("tls", pen -> pen.certificate(thing, text.strip()));
                }
            }), cross(() -> once(pen -> pen.certificate(thing, "")))));
        }
        return nodes;
    }

    // What is written apart

    private List<Node> values() {
        List<Node> nodes = new ArrayList<>();
        boolean secret = thing.role() == Role.SECRET;
        if (!thing.kind().equals("Secret") && !thing.kind().equals("ConfigMap")) {
            return List.of(Sheet.link(t("in the text"), work::text));
        }
        int i = 0;
        for (String key : ManifestCheck.keys(thing)) {
            String now = ManifestTold.value(thing, key);
            String whole = ManifestEdit.said(thing, key);
            TextField name = field("value.name." + i, key, "NAME", 136, text -> {
                if (text.strip().matches("[-._a-zA-Z0-9]+") && ManifestCheck.keys(thing).contains(key)) {
                    change("name " + key, pen -> pen.rename(thing, key, text.strip()));
                }
            });
            HBox row = line(name);
            if (now != null) {
                row.getChildren().add(value("value." + key, key, now, secret, "", text ->
                        change("value " + key, pen -> pen.value(thing, key, text))));
            } else {
                row.getChildren().addAll(quiet(whole == null ? t("not text") : t("{0} lines", whole.lines().count())), gap(),
                        Sheet.link(t("in the text"), work::text));
            }
            row.getChildren().add(cross(() -> once(pen -> pen.drop(thing, key))));
            mark(row, key.equals(which));
            nodes.add(row);
            i++;
        }
        nodes.add(more(t("a value"), () -> {
            String name = "NAME";
            for (int n = 2; ManifestCheck.keys(thing).contains(name); n++) {
                name = "NAME_" + n;
            }
            String fresh = name;
            which = fresh;
            once(pen -> pen.value(thing, fresh, secret ? ReadyMade.secret() : ""));
        }));
        return nodes;
    }

    private List<Node> room() {
        List<Double> steps = LongStream.of(1, 2, 5, 10, 15, 20, 30, 50, 75, 100, 150, 200, 300, 500, 1000).mapToObj(size -> (double) size * GIGA)
                .toList();
        return List.of(new RibSlider(steps, ManifestRead.room(thing), 0, size -> ManifestWords.size((long) size), size -> {
            if (size > 0) {
                change("room", pen -> pen.room(thing, (long) size));
            }
        }));
    }

    private List<Node> between() {
        TextField[] fields = new TextField[2];
        Runnable typed = () -> {
            int least = number(fields[0].getText(), 500);
            int most = number(fields[1].getText(), 500);
            wrong(fields[0], least < 1);
            wrong(fields[1], most < Math.max(1, least));
            if (least > 0 && most >= least) {
                change("between", pen -> pen.between(thing, least, most));
            }
        };
        fields[0] = field("between.least", String.valueOf(ManifestWords.figure(thing, "minReplicas", 1)), "1", 56, text -> typed.run());
        fields[1] = field("between.most", String.valueOf(ManifestWords.figure(thing, "maxReplicas", 1)), "4", 56, text -> typed.run());
        Label of = quiet(Words.context("kube", "of {0}", ManifestWords.target(thing)));
        of.setMinWidth(Region.USE_PREF_SIZE);
        return List.of(line(quiet(Words.context("range", "from")), fields[0], quiet(Words.context("range", "to")), fields[1], of));
    }
}
