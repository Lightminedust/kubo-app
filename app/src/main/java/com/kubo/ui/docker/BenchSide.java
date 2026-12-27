package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book;
import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposePen;
import com.kubo.docker.EnvText;
import com.kubo.docker.ImageName;
import com.kubo.docker.Known;
import com.kubo.docker.ReadyMade;
import com.kubo.docker.YamlPen;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Need;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Var;
import com.kubo.model.docker.ComposeFile.Where;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.docker.BenchHands.Part;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.drawn.RibSlider;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * All that a stack or one of its containers is set to, one line for each thing with what it is now. The line that is opened has what
 * changes it; the drawing beside follows as it is changed.
 */
final class BenchSide extends PartRows<Part> {

    private static final long MEGA = 1L << 20;
    private static final String HERE = "127.0.0.1";
    private static final String STARTED = "service_started";
    private static final String HEALTHY = "service_healthy";
    private static final String DONE = "service_completed_successfully";

    private final BenchWork work;
    /** Null for the whole stack. */
    private String service;
    private Object which;
    /** The other versions of an image, once they were asked for. */
    private String tagsOf = "";
    private List<String> tags = List.of();
    private String tagsSaid = "";

    BenchSide(BenchWork work) {
        this.work = work;
    }

    @Override
    protected Told told(Part part) {
        Board board = work.board();
        Service its = service == null ? null : board.file().service(service);
        String words = its == null ? BenchTold.of(board, part) : BenchTold.of(board, its, part);
        String tone = "";
        boolean shown = true;
        if (part == Part.FLAWS) {
            List<Flaw> all = its == null ? board.flaws() : board.flaws(service);
            shown = !all.isEmpty();
            tone = all.stream().anyMatch(Flaw::grave) ? BAD : WARN;
        } else if (part == Part.ENV && !board.draft().missing().isEmpty()) {
            tone = BAD;
        }
        return new Told(BenchTold.name(part), words, tone, shown);
    }

    @Override
    protected List<Node> inside(Part part) {
        return service == null ? whole(part) : one(part);
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected void forget() {
        which = null;
    }

    // What is shown

    /** @param service null for the whole stack; @param part the one that is opened, null to leave it as it is; @param which one of its things */
    void show(String service, Part part, Object which) {
        boolean other = !Objects.equals(service, this.service) || empty();
        this.service = service;
        if (part != null || other) {
            this.which = which;
        }
        show(other ? BenchTold.parts(work.board(), service != null) : null, part == null && other ? usual() : part);
    }

    /** The stack as a whole opens on what is wrong in it. */
    @Override
    protected Part usual() {
        return service == null && !work.board().flaws().isEmpty() ? Part.FLAWS : null;
    }

    // Its pieces

    private boolean change(String key, com.kubo.docker.Draft.Act act) {
        return work.change(service + " " + key, act);
    }

    /** One that is done at once, whatever is done next. */
    private void once(com.kubo.docker.Draft.Act act) {
        once(() -> work.change("", act));
    }

    /** What is under the last line: one more program, or this one taken out. */
    @Override
    protected Node last() {
        if (service != null && work.board().alone()) {
            return null;
        }
        VBox last = new VBox(12);
        last.getStyleClass().add("bench-last");
        if (service == null) {
            last.getChildren().add(more(t("add a program"), work::add));
        } else {
            Button out = Sheet.link(t("take it out of the stack"), () -> {
                String gone = service;
                work.rest();
                if (work.change("", pens -> pens.of(gone).dropService(gone))) {
                    work.stack(null, null);
                }
            });
            out.getStyleClass().add("page-link-danger");
            last.getChildren().add(out);
        }
        return last;
    }

    // One of them

    private Service its() {
        return work.board().file().service(service);
    }

    private List<Node> one(Part part) {
        Service its = its();
        if (its == null) {
            return List.of();
        }
        return switch (part) {
            case FLAWS -> flaws(work.board().flaws(service));
            case IMAGE -> image(its);
            case PORTS -> ports(its);
            case NETWORKS -> networks(its);
            case DATA -> data(its);
            case VARIABLES -> variables(its);
            case MEMORY -> memory(its);
            case CORES -> cores(its);
            case COMES -> comes(its);
            case LOG -> log(its);
            case CHECK -> check(its);
            case NEEDS -> needs(its);
            case RUNS -> runs(its);
            case OTHER -> others(its);
            default -> List.of();
        };
    }

    private List<Node> flaws(List<Flaw> all) {
        List<Node> nodes = new ArrayList<>();
        for (Flaw flaw : all) {
            String its = service == null && !flaw.services().isEmpty() ? flaw.services().get(0) + "  " : "";
            String cure = BenchWords.cure(flaw);
            nodes.add(fault(its + BenchWords.said(flaw), flaw.grave(), cure == null ? t("see") : cure, () -> work.cure(flaw)));
        }
        return nodes;
    }

    private List<Node> image(Service its) {
        List<Node> nodes = new ArrayList<>();
        if (its.image().isEmpty()) {
            nodes.add(line(title(t("built from")), field("image.build", its.build(), "./", 0, text -> {
                if (!text.isBlank()) {
                    change("build", pens -> {
                        ComposePen file = pens.of(service, "build");
                        if (file.yaml().map("services", service, "build")) {
                            file.put(service, ComposePen.literal(text.strip()), "build", "context");
                        } else {
                            file.set(service, "build", ComposePen.literal(text.strip()));
                        }
                    });
                }
            })));
            return nodes;
        }
        String program = Box.bare(its.image());
        String version = Box.tag(its.image());
        nodes.add(line(title(t("name")), field("image.name", program, "postgres", 0, text -> {
            if (ImageName.of(text.strip()) != null) {
                change("image", pens -> pens.set(service, "image", text.strip() + (version.isEmpty() ? "" : ":" + version)));
            }
        })));
        TextField tag = field("image.tag", version, "latest", 130, text -> {
            if (text.strip().matches("[\\w][\\w.-]{0,127}")) {
                change("image", pens -> pens.set(service, "image", program + ":" + text.strip()));
            }
        });
        HBox versions = line(title(t("version")), tag, gap());
        String newer = work.board().newer().get(service);
        if (newer != null && !newer.equals(version)) {
            versions.getChildren().add(chip("↑ " + newer, com.kubo.ui.FineSigns.VIOLET, 0, () -> tag(program, newer)));
        }
        nodes.add(versions);
        boolean known = tagsOf.equals(program);
        if (known && !tags.isEmpty()) {
            nodes.add(new Segments<>(tags.stream().limit(12).map(one -> new Cell<>(one, one)).toList(), version, 3, value -> tag(program, value)));
        } else if (known && !tagsSaid.isEmpty()) {
            nodes.add(quiet(tagsSaid));
        } else {
            nodes.add(Sheet.link(t("other versions"), () -> tags(program)));
        }
        return nodes;
    }

    private void tag(String program, String version) {
        once(pens -> pens.set(service, "image", program + ":" + version));
    }

    private void tags(String program) {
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

    // By where one comes in

    private List<Node> ports(Service its) {
        List<Node> nodes = new ArrayList<>();
        if (!its.opens()) {
            nodes.add(quiet(its.mode().equals("host") ? t("it opens its ports on the server itself") : its.mode()));
            return nodes;
        }
        for (int i = 0; i < its.ports().size(); i++) {
            nodes.add(port(its.ports().get(i), i));
        }
        nodes.add(more(t("open a port"), () -> {
            int inside = inside(its);
            int free = work.free(inside < 1024 ? 8000 + inside : inside);
            once(pens -> pens.port(service, null, new Port(HERE, free, inside, "tcp", "", Where.NOWHERE)));
        }));
        return nodes;
    }

    /** The port it most likely answers on: the usual one of its program, the one it is called on, or one that is open already. */
    private int answers(Service its) {
        Known known = Known.of(its.image());
        int usual = known != null && known.port() > 0 ? known.port() : UsualPorts.of(its.image());
        if (usual > 0) {
            return usual;
        }
        return IntStream.concat(work.board().to(service).stream().mapToInt(com.kubo.docker.FileLinks.Link::port),
                its.ports().stream().mapToInt(Port::inside))
                .filter(port -> port > 0).findFirst().orElse(80);
    }

    /** The port it most likely listens on and that is not open yet. */
    private int inside(Service its) {
        int port = answers(its);
        while (open(its, port)) {
            port++;
        }
        return port;
    }

    private static boolean open(Service its, int port) {
        return its.ports().stream().anyMatch(one -> one.inside() == port);
    }

    private Node port(Port port, int i) {
        Button drop = cross(() -> once(pens -> pens.port(service, port, null)));
        if (port.port() == 0 && port.inside() == 0 || ComposePen.range(port)) {
            return line(quiet(port.raw()), gap(), Sheet.link(t("in the text"), work::text), drop);
        }
        boolean here = port.here();
        Button who = chip(here ? t("this server") : t("everybody"), here ? MapSigns.GREEN : MapSigns.AMBER, 92, () ->
                once(pens -> pens.port(service, port,
                new Port(here ? "" : HERE, port.port(), port.inside(), port.protocol(), "", Where.NOWHERE))));
        TextField[] fields = new TextField[2];
        fields[0] = field("port.out." + i, port.port() == 0 ? "" : String.valueOf(port.port()), "8080", 62, text -> typed(port, fields, i));
        fields[1] = field("port.in." + i, String.valueOf(port.inside()), "80", 62, text -> typed(port, fields, i));
        boolean udp = port.protocol().equals("udp");
        Button protocol = chip(udp ? "udp" : "tcp", MapSigns.MUTED, 0, () ->
                once(pens -> pens.port(service, port, new Port(port.address(), port.port(),
                port.inside(), udp ? "tcp" : "udp", "", Where.NOWHERE))));
        Integer wanted = which instanceof Port one && one.equals(port) ? i : null;
        HBox row = line(who, fields[0], quiet("→"), fields[1], protocol, gap(), drop);
        mark(row, wanted != null);
        return row;
    }

    private void typed(Port port, TextField[] fields, int i) {
        int out = number(fields[0].getText(), 65_535);
        int in = number(fields[1].getText(), 65_535);
        wrong(fields[0], out < 1);
        wrong(fields[1], in < 1);
        if (out > 0 && in > 0) {
            change("port " + i, pens -> pens.port(service, port, new Port(port.address(), out, in, port.protocol(), "", Where.NOWHERE)));
        }
    }

    private List<Node> networks(Service its) {
        List<Node> nodes = new ArrayList<>();
        Board board = work.board();
        if (!its.mode().isEmpty()) {
            nodes.add(line(quiet(its.mode().equals("host") ? t("the server's own network") : its.mode()), gap(),
                    Sheet.link(t("give it its own"), () -> once(pens -> pens.of(service, "network_mode").drop(service, "network_mode")))));
            return nodes;
        }
        for (ComposeFile.Net net : board.networks()) {
            boolean on = its.networks().contains(net.name());
            List<String> others = board.file().on(net.name()).stream().map(Service::name).filter(one -> !one.equals(service)).toList();
            Sheet.Check check = new Sheet.Check(BenchWords.net(net.name()), others.isEmpty() ? "" : String.join(", ", others), on,
                    now -> once(pens -> pens.of(service, "networks").plug(service, net.name(), now)));
            nodes.add(check);
        }
        nodes.add(created(t("new network"), "net.new", name -> pens -> {
            pens.first().network(name, false, false);
            pens.of(service, "networks").plug(service, name, true);
        }));
        return nodes;
    }

    private interface Named {
        com.kubo.docker.Draft.Act of(String name);
    }

    /** A name to type and what is made with it. */
    private Node created(String prompt, String id, Named act) {
        return created(prompt, id, "[a-zA-Z0-9][a-zA-Z0-9._-]*", its -> once(act.of(its)));
    }

    // What it keeps

    private List<Node> data(Service its) {
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < its.gives().size(); i++) {
            nodes.add(give(its.gives().get(i), i));
        }
        HBox adds = line(more(t("a volume"), () -> once(pens -> {
            String name = free(service + "-data");
            pens.of(service, "volumes").give(service, null, new Give(name, place(its), false, "volume", Where.NOWHERE));
            pens.first().volume(name);
        })), more(t("a folder of the server"), () -> once(pens -> pens.of(service, "volumes").give(service, null,
                new Give("./" + service, place(its), false, "bind", Where.NOWHERE)))));
        adds.setSpacing(20);
        nodes.add(adds);
        return nodes;
    }

    private String free(String wanted) {
        String name = wanted;
        for (int i = 2; taken(name); i++) {
            name = wanted + "-" + i;
        }
        return name;
    }

    private boolean taken(String name) {
        return work.board().file().volumes().stream().anyMatch(one -> one.name().equals(name));
    }

    /** Where it keeps its data, when that is known and not given yet. */
    private static String place(Service its) {
        Known known = Known.of(its.image());
        String usual = known == null || known.at().isEmpty() ? "/data" : known.at();
        String place = usual;
        for (int i = 2; its.at(place) != null; i++) {
            place = usual + i;
        }
        return place;
    }

    private Node give(Give give, int i) {
        boolean tmpfs = give.kind().equals("tmpfs");
        boolean volume = give.kind().equals("volume");
        TextField[] fields = new TextField[2];
        fields[0] = field("give.from." + i, give.source(), tmpfs ? t("in memory") : volume ? t("no name") : "./", 0, text -> given(give, fields, i));
        fields[1] = field("give.at." + i, give.at(), "/data", 0, text -> given(give, fields, i));
        fields[0].setDisable(tmpfs);
        Button only = chip(give.readOnly() ? t("read") : t("write"), give.readOnly() ? MapSigns.MUTED : com.kubo.ui.FineSigns.VIOLET, 0,
                () -> once(pens -> pens.give(service, give, new Give(give.source(), give.at(), !give.readOnly(), give.kind(), Where.NOWHERE))));
        only.setDisable(tmpfs);
        HBox row = line(fields[0], quiet("→"), fields[1], only, cross(() -> once(pens -> {
            pens.give(service, give, null);
            if (give.named() && work.board().file().given(give.source()).size() == 1) {
                pens.having("volumes", give.source()).dropVolume(give.source());
            }
        })));
        mark(row, which instanceof Give one && one.at().equals(give.at()));
        return row;
    }

    private void given(Give give, TextField[] fields, int i) {
        String source = fields[0].getText().strip();
        String at = fields[1].getText().strip();
        boolean folder = source.startsWith("/") || source.startsWith(".") || source.startsWith("~") || source.startsWith("$");
        boolean good = folder || source.isEmpty() || source.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*");
        wrong(fields[0], !good);
        wrong(fields[1], !at.startsWith("/") || at.length() < 2);
        if (!good || !at.startsWith("/") || at.length() < 2) {
            return;
        }
        String kind = give.kind().equals("tmpfs") ? "tmpfs" : folder ? "bind" : "volume";
        change("give " + i, pens -> {
            pens.give(service, give, new Give(source, at, give.readOnly(), kind, Where.NOWHERE));
            if (kind.equals("volume") && !source.isEmpty() && !taken(source)) {
                pens.first().volume(source);
            }
        });
    }

    // What it is told

    private List<Node> variables(Service its) {
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < its.variables().size(); i++) {
            nodes.add(variable(its.variables().get(i), i));
        }
        for (String file : its.envFiles()) {
            nodes.add(line(quiet(t("and those of {0}", file))));
        }
        nodes.add(more(t("add a variable"), () -> {
            String name = "NAME";
            for (int i = 2; its.variable(name) != null; i++) {
                name = "NAME_" + i;
            }
            String fresh = name;
            which = fresh;
            once(pens -> pens.variable(service, null, fresh, ""));
        }));
        return nodes;
    }

    private Node variable(Var one, int i) {
        Board board = work.board();
        boolean missing = board.missing(one);
        boolean secret = !missing && Known.hidden(one.name(), one.value());
        TextField name = field("var.name." + i, one.name(), "NAME", 136, text -> {
            boolean good = text.strip().matches("[A-Za-z_][A-Za-z0-9_.-]*");
            if (good && !text.strip().equals(one.name())) {
                change("variable " + i, pens -> pens.variable(service, one, text.strip(), one.raw() == null ? "" : one.raw()));
            }
        });
        String now = one.value() == null ? "" : one.value();
        Node value = value("var.value." + i, one.name(), now, secret, missing ? t("no value") : "", text ->
                change("variable " + i, pens -> pens.variable(service, one, one.name(), text)));
        HBox row = line(name, value);
        if (!one.from().isEmpty()) {
            Button from = chip(".env", missing ? com.kubo.ui.FineSigns.FAULT : com.kubo.ui.FineSigns.VIOLET, 0, () ->
                    work.stack(Part.ENV, one.from().iterator().next()));
            row.getChildren().add(from);
        } else if (secret) {
            row.getChildren().add(Sheet.link("→ .env", () -> once(pens -> pens.hide(service, one, one.name().toUpperCase(java.util.Locale.ROOT)))));
        }
        row.getChildren().add(cross(() -> once(pens -> pens.variable(service, one, one.name(), null))));
        mark(row, which instanceof Var asked && asked.name().equals(one.name()) || one.name().equals(which));
        return row;
    }

    // What it may take

    private List<Node> memory(Service its) {
        Board board = work.board();
        long all = board.yard().machine().memory();
        Box box = board.box(service);
        List<Double> steps = java.util.stream.LongStream.of(64, 128, 192, 256, 384, 512, 768, 1024, 1536, 2048, 3072, 4096, 6144, 8192, 12_288,
                16_384, 24_576,
                32_768, 65_536).map(size -> size * MEGA).filter(size -> all <= 0 ? size <= 16_384 * MEGA : size < all).mapToObj(size -> (double) size)
                .toList();
        RibSlider slider = new RibSlider(steps, its.memory(), box == null ? 0 : box.memory(), size -> size <= 0 ? t("no limit")
                : size == Math.rint(size / MEGA) * MEGA ? BoxWords.whole((long) size) : BoxWords.size((long) size),
                size -> change("memory", pens -> pens.of(service, "mem_limit", "deploy").limit(service, (long) size, its().cores())));
        return List.of(slider);
    }

    private List<Node> cores(Service its) {
        Board board = work.board();
        int all = board.yard().machine().cores();
        Box box = board.box(service);
        List<Double> steps = java.util.stream.DoubleStream.of(0.25, 0.5, 0.75, 1, 1.5, 2, 3, 4, 6, 8, 12, 16, 24, 32)
                .filter(one -> all <= 0 ? one <= 8 : one < all
                || one == 1 && all == 1).boxed().toList();
        RibSlider slider = new RibSlider(steps, its.cores(), box == null ? 0 : box.cores(), one -> one <= 0 ? t("no limit") : one == 1 ? t("1 core")
                : t("{0} cores", BoxWords.cores(one, 2)),
                one -> change("cores", pens -> pens.of(service, "cpus", "deploy").limit(service, its().memory(), one)));
        return List.of(slider);
    }

    private List<Node> comes(Service its) {
        String policy = its.policy();
        boolean always = policy.equals("always");
        return List.of(new Segments<>(List.of(new Cell<>(always ? "always" : "unless-stopped", t("always")),
                new Cell<>("on-failure", t("when it fails")),
                new Cell<>("no", t("never"))), policy.startsWith("on-failure") ? "on-failure" : policy,
                value -> once(pens -> pens.of(service, "restart").comes(service, value))));
    }

    private List<Node> log(Service its) {
        Log now = its.log();
        Log none = new Log("", "", "");
        Log some = new Log("json-file", "10m", "3");
        Log more = new Log("json-file", "20m", "5");
        Log off = new Log("none", "", "");
        List<Cell<Log>> cells = new ArrayList<>(List.of(new Cell<>(none,
                work.board().draft().usual() == null ? t("no limit") : Words.context("choice", "usual")),
                new Cell<>(some, BoxWords.whole(30 * MEGA)),
                new Cell<>(more, BoxWords.whole(100 * MEGA)), new Cell<>(off, t("not kept"))));
        Log chosen = now == null || now.driver().isEmpty() && now.most().isEmpty() ? none : now.off() ? off : cells.stream().map(Cell::value)
                .filter(one -> !one.most().isEmpty() && one.most().equals(now.most()) && one.files().equals(now.files())).findFirst().orElse(now);
        if (chosen == now) {
            cells.add(new Cell<>(now, BenchTold.log(now)));
        }
        List<Node> nodes = new ArrayList<>();
        nodes.add(new Segments<>(cells, chosen, Math.min(cells.size(), 4), value -> once(pens -> pens.of(service, "logging").log(service,
                value == none ? null : value))));
        List<String> ways = List.of("json-file", "local", "journald", "syslog");
        String driver = now == null || now.driver().isEmpty() ? "json-file" : now.driver();
        if (!driver.equals("none")) {
            List<Cell<String>> to = new ArrayList<>(List.of(new Cell<>("json-file", t("docker")), new Cell<>("journald", t("journal")),
                    new Cell<>("syslog", "syslog")));
            if (ways.indexOf(driver) == 1 || !ways.contains(driver)) {
                to.add(new Cell<>(driver, driver));
            }
            nodes.add(line(title(t("kept by")), new Segments<>(to, driver, to.size(), value -> once(pens -> pens.of(service, "logging").log(service,
                    value.equals("json-file") ? new Log("json-file", "10m", "3") : new Log(value, "", ""))))));
        }
        if (work.engine() != null) {
            nodes.add(Sheet.link(t("for every new container"), work.engine()));
        }
        return nodes;
    }

    private List<Node> check(Service its) {
        Check now = its.check();
        Known known = Known.of(its.image());
        String usual = known == null ? "" : known.check();
        List<Node> nodes = new ArrayList<>();
        boolean on = now != null && !now.off();
        if (on) {
            nodes.add(named(t("asks"), "check.test", now.test(), usual, text -> {
                if (!text.isBlank()) {
                    change("check", pens -> pens.of(service, "healthcheck").check(service,
                            new Check(text.strip(), now.every(), now.retries(), now.start())));
                }
            }));
            TextField every = field("check.every", now.every(), "30s", 58, text -> {
                if (text.strip().matches("(\\d+(\\.\\d+)?(ms|s|m|h))+")) {
                    change("check", pens -> pens.of(service, "healthcheck").check(service,
                            new Check(now.test(), text.strip(), now.retries(), now.start())));
                }
            });
            TextField times = field("check.times", now.retries() > 0 ? String.valueOf(now.retries()) : "", "3", 40, text -> {
                int many = number(text, 100);
                if (many > 0) {
                    change("check", pens -> pens.of(service, "healthcheck").check(service, new Check(now.test(), now.every(), many, now.start())));
                }
            });
            nodes.add(line(title(t("every {0}", "")), every, quiet(t("failed after")), times, quiet(t("tries"))));
            nodes.add(Sheet.link(t("no longer check it"), () -> once(pens -> pens.of(service, "healthcheck").check(service, null))));
        } else {
            String test = usual.isEmpty() ? "wget -qO- localhost:" + answers(its) : usual;
            nodes.add(line(quiet(usual.isEmpty() ? test : usual)));
            nodes.add(Sheet.link(t("check it"), () -> once(pens -> pens.of(service, "healthcheck").check(service, new Check(test, "10s", 5, "")))));
        }
        return nodes;
    }

    private List<Node> needs(Service its) {
        List<Node> nodes = new ArrayList<>();
        for (Service other : work.board().file().services()) {
            if (other.name().equals(service)) {
                continue;
            }
            Need need = its.need(other.name());
            String how = need == null ? "" : need.how().isEmpty() ? STARTED : need.how();
            boolean checked = other.check() != null && !other.check().off();
            List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("", t("no")), new Cell<>(STARTED, t("started")),
                    new Cell<>(HEALTHY, t("ready"), "", checked || how.equals(HEALTHY) ? null : t("nobody checks {0}", other.name()))));
            if (how.equals(DONE)) {
                cells.add(new Cell<>(DONE, t("ended")));
            }
            Segments<String> pick = new Segments<>(cells, how, cells.size(), value ->
                    once(pens -> pens.of(service, "depends_on").needs(service, other.name(),
                    value.isEmpty() ? null : value)));
            HBox.setHgrow(pick, Priority.ALWAYS);
            Label name = title(other.name());
            name.getStyleClass().add("bench-line");
            nodes.add(line(name, pick));
        }
        if (nodes.isEmpty()) {
            nodes.add(quiet(t("it is alone in its stack")));
        }
        return nodes;
    }

    private List<Node> runs(Service its) {
        return List.of(word(t("command"), "command", its.command(), t("what its image runs")),
                word(t("account"), "user", its.user(), t("the one of its image")),
                word(t("folder"), "working_dir", raw("working_dir"), t("the one of its image")),
                word(t("through"), "entrypoint", raw("entrypoint"), t("the one of its image")));
    }

    private Node word(String name, String key, String now, String prompt) {
        return named(name, "key." + key, now, prompt, text -> change(key, pens -> {
            if (text.isBlank()) {
                pens.of(service, key).drop(service, key);
            } else {
                pens.set(service, key, text.strip());
            }
        }));
    }

    /** A key of its own that is one value or a list, as it is written; empty when it is not there. */
    private String raw(String key) {
        for (int i = work.board().draft().paths().size() - 1; i >= 0; i--) {
            try {
                YamlPen pen = YamlPen.of(work.board().draft().text(i));
                if (pen.list("services", service, key)) {
                    List<String> all = new ArrayList<>();
                    for (int n = 0; n < pen.size("services", service, key); n++) {
                        all.add(Objects.requireNonNullElse(pen.value("services", service, key, n), ""));
                    }
                    return String.join(", ", all);
                }
                String value = pen.value("services", service, key);
                if (value != null) {
                    return value;
                }
            } catch (Refused e) {
                return "";
            }
        }
        return "";
    }

    // The rest of what compose knows

    private List<Node> others(Service its) {
        List<Node> nodes = new ArrayList<>();
        Book book = Book.compose();
        for (String key : BenchTold.others(work.board(), service)) {
            Book.Term term = book.term(List.of("services", "*", key));
            nodes.add(other(key, term));
        }
        nodes.add(search(book));
        return nodes;
    }

    private Node other(String key, Book.Term term) {
        Label name = title(key);
        name.setMinWidth(120);
        name.setPrefWidth(120);
        Button drop = cross(() -> once(pens -> pens.of(service, key).drop(service, key)));
        Book.Kind kind = term == null ? Book.Kind.PARTS : term.kind();
        String now = raw(key);
        Node control = switch (kind) {
            case TRUTH -> new Segments<>(List.of(new Cell<>("true", t("yes")), new Cell<>("false", t("no"))), now, 2,
                    value -> once(pens -> pens.of(service, key).set(service, key, value.equals("true"))));
            case CHOICE -> {
                List<Cell<String>> cells = new ArrayList<>(term.values().stream().map(one -> new Cell<>(one, one)).toList());
                if (cells.stream().noneMatch(one -> one.value().equals(now)) && !now.isEmpty()) {
                    cells.add(new Cell<>(now, now));
                }
                yield new Segments<>(cells, now, Math.min(2, cells.size()), value -> once(pens -> pens.set(service, key, value)));
            }
            case WORD, FIGURE, CORES, SIZE, TIME -> field("key." + key, now, term.values().isEmpty() ? "" : term.values().get(0), 0, text -> {
                if (!text.isBlank()) {
                    change(key, pens -> pens.set(service, key, text.strip()));
                }
            });
            case LIST -> field("key." + key, now, term.values().isEmpty() ? "" : term.values().get(0), 0, text -> change(key, pens -> {
                List<Object> all = new ArrayList<>();
                for (String one : text.split(",")) {
                    if (!one.isBlank()) {
                        all.add(ComposePen.literal(one.strip()));
                    }
                }
                if (!all.isEmpty()) {
                    pens.of(service, key).set(service, key, all);
                }
            }));
            default -> line(gap(), Sheet.link(t("in the text"), work::text));
        };
        HBox.setHgrow(control, Priority.ALWAYS);
        HBox row = line(name, control, drop);
        row.getStyleClass().add("bench-item");
        return row;
    }

    /** One more, looked for by a word: what compose calls it, or what it does. */
    private Node search(Book book) {
        VBox found = new VBox();
        TextField search = new TextField();
        search.setPromptText(t("another setting"));
        search.setId("other.search");
        search.getStyleClass().add("kfield");
        search.textProperty().addListener((observable, before, now) -> found.getChildren().setAll(answers(book, now)));
        return new VBox(4, search, found);
    }

    private List<Node> answers(Book book, String wanted) {
        String word = plain(wanted);
        if (word.length() < 2) {
            return List.of();
        }
        List<String> there = BenchTold.others(work.board(), service);
        List<Node> nodes = new ArrayList<>();
        for (Book.Term term : book.under(List.of("services", "*"))) {
            boolean told = plain(term.key()).contains(word) || plain(t(term.said())).contains(word);
            boolean easy = term.kind() != Book.Kind.PARTS && term.kind() != Book.Kind.NAMED && term.kind() != Book.Kind.PAIRS;
            if (!told || !easy || there.contains(term.key()) || BenchTold.OWN.contains(term.key()) || nodes.size() == 6) {
                continue;
            }
            Label name = new Label(term.key());
            name.getStyleClass().add("bench-line");
            name.setMinWidth(Region.USE_PREF_SIZE);
            Label said = quiet(t(term.said()));
            said.setMinWidth(0);
            HBox row = line(name, said);
            row.getStyleClass().add("bench-answer");
            row.setOnMouseClicked(event -> once(pens -> pens.of(service, term.key()).set(service, term.key(), first(term))));
            nodes.add(row);
        }
        return nodes;
    }

    private static Object first(Book.Term term) {
        String value = term.values().isEmpty() ? "" : term.values().get(0);
        return switch (term.kind()) {
            case TRUTH -> true;
            case LIST -> List.of(value.isEmpty() ? "-" : value);
            case FIGURE -> value.matches("-?\\d+") ? Integer.parseInt(value) : 1;
            case CORES -> 1;
            case SIZE -> value.isEmpty() ? "256m" : value;
            case TIME -> value.isEmpty() ? "30s" : value;
            default -> value.isEmpty() ? term.key() : value;
        };
    }

    private static String plain(String words) {
        return java.text.Normalizer.normalize(words, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "").replace('_', ' ')
                .toLowerCase(java.util.Locale.ROOT)
                .strip();
    }

    // The whole stack

    private List<Node> whole(Part part) {
        return switch (part) {
            case FLAWS -> flaws(work.board().flaws());
            case ENV -> env();
            case NETS -> nets();
            case STORES -> stores();
            default -> List.of();
        };
    }

    private List<Node> env() {
        Board board = work.board();
        List<Node> nodes = new ArrayList<>();
        if (board.draft().shut()) {
            Label shut = title(t("closed to this account"));
            shut.getStyleClass().add("bench-quiet");
            return List.of(shut);
        }
        for (ComposeFile.Use use : board.draft().missing()) {
            Label name = title(use.name());
            name.setPrefWidth(150);
            name.getStyleClass().add("bench-bad");
            TextField value = field("env.missing." + use.name(), "", t("no value"), 0,
                    text -> change("env " + use.name(), pens -> pens.env().set(use.name(), text)));
            HBox row = line(name, value);
            if (Known.secret(use.name())) {
                row.getChildren().add(Sheet.link(t("make one"), () -> once(pens -> pens.env().set(use.name(), ReadyMade.secret()))));
            }
            mark(row, use.name().equals(which));
            nodes.add(row);
        }
        List<EnvText.Entry> all = board.draft().env() == null ? List.of() : EnvText.of(board.draft().env()).entries();
        for (int i = 0; i < all.size(); i++) {
            EnvText.Entry one = all.get(i);
            Label name = title(one.name());
            name.setPrefWidth(150);
            name.getStyleClass().add("bench-line");
            boolean secret = Known.hidden(one.name(), one.value());
            Node value = value("env.value." + one.name(), one.name(), one.value(), secret, "", text ->
                    change("env " + one.name(), pens -> pens.env().set(one.name(), text)));
            HBox row = line(name, value, cross(() -> once(pens -> pens.env().drop(one.name()))));
            mark(row, one.name().equals(which));
            nodes.add(row);
        }
        nodes.add(created(t("new variable"), "env.new", name -> pens -> pens.env().set(name, "")));
        return nodes;
    }

    private List<Node> nets() {
        Board board = work.board();
        List<Node> nodes = new ArrayList<>();
        for (ComposeFile.Net net : board.networks()) {
            Label name = title(BenchWords.net(net.name()));
            name.getStyleClass().add("bench-line");
            name.setPrefWidth(110);
            HBox row = line(name);
            if (net.name().equals("default")) {
                row.getChildren().add(quiet(t("{0} on it", board.file().on(net.name()).size())));
            } else if (net.outside()) {
                row.getChildren().addAll(quiet(t("made elsewhere")), gap(), cross(() -> dropNet(net.name())));
            } else {
                row.getChildren().addAll(chip(net.closed() ? t("closed") : t("sees the internet"), net.closed() ? MapSigns.GREEN : MapSigns.MUTED, 0,
                        () -> once(pens -> pens.having("networks", net.name()).network(net.name(), !net.closed(), false))),
                        quiet(t("{0} on it", board.file().on(net.name()).size())), gap(), cross(() -> dropNet(net.name())));
            }
            mark(row, net.name().equals(which));
            nodes.add(row);
        }
        nodes.add(created(t("new network"), "net.new", name -> pens -> pens.first().network(name, false, false)));
        return nodes;
    }

    /** Those that are on it are unplugged first. */
    private void dropNet(String name) {
        List<String> on = work.board().file().on(name).stream().map(Service::name).toList();
        once(pens -> {
            for (String one : on) {
                pens.of(one, "networks").plug(one, name, false);
            }
            pens.having("networks", name).dropNetwork(name);
        });
    }

    private List<Node> stores() {
        Board board = work.board();
        List<Node> nodes = new ArrayList<>();
        for (ComposeFile.Store store : board.file().volumes()) {
            List<Service> its = board.file().given(store.name());
            Label name = title(store.name());
            name.getStyleClass().add("bench-line");
            name.setPrefWidth(130);
            HBox row = line(name, quiet(its.isEmpty() ? t("nobody uses it") : String.join(", ", its.stream().map(Service::name).toList())), gap());
            if (its.isEmpty()) {
                row.getChildren().add(cross(() -> once(pens -> pens.having("volumes", store.name()).dropVolume(store.name()))));
            }
            mark(row, store.name().equals(which));
            nodes.add(row);
        }
        nodes.add(created(t("new volume"), "store.new", name -> pens -> pens.first().volume(name)));
        return nodes;
    }
}
