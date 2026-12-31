package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.wiring.Call;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node.Seat;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.look.Worn;
import com.kubo.ui.wiring.WiringPick.OfCall;
import com.kubo.ui.wiring.WiringPick.OfNet;
import com.kubo.ui.wiring.WiringPick.OfNode;
import com.kubo.wiring.Draft.Tie;
import com.kubo.wiring.Draft;
import com.kubo.wiring.Fallout;
import com.kubo.wiring.Fallout.Weight;
import com.kubo.wiring.Paths;
import com.kubo.wiring.Paths.Path;
import com.kubo.wiring.Paths.Way;
import com.kubo.wiring.Ranges;
import com.kubo.wiring.Shift;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/** What is looked at on the drawing of the networks, one line for each thing that can be told of it, and what changes it. */
final class WiringSide extends PartRows<WiringSide.Part> {

    enum Part {
        /** Of the whole. */
        FALLOUT, CHANGES, NETS, ENTRIES,
        /** Of a network. */
        NAME, WAY, MEMBERS, LETS, RANGE,
        /** Of somebody. */
        ON, DOORS, LET, CALLS, CALLED,
        /** Of a tie. */
        HOW, WHERE
    }

    /** How many of them are proposed before one has to type a name. */
    private static final int MOST = 12;

    private final WiringDesk desk;
    private WiringPick pick;
    private String wanted = "";

    WiringSide(WiringDesk desk) {
        this.desk = desk;
    }

    private Wiring now() {
        return desk.draft().now();
    }

    private Net net() {
        return pick instanceof OfNet its ? now().net(its.net()) : null;
    }

    private Node node() {
        return pick instanceof OfNode its ? now().node(its.node()) : null;
    }

    private Call call() {
        return pick instanceof OfCall its ? now().calls().stream().filter(its::is).findFirst().orElse(null) : null;
    }

    // What there is to say

    /** @param part the one that is opened, null for the usual one */
    void show(WiringPick pick, Part part) {
        boolean other = !Objects.equals(pick, this.pick) || empty();
        this.pick = pick;
        if (other) {
            wanted = "";
        }
        List<Part> parts = parts();
        show(parts, part != null && parts.contains(part) ? part : usual());
    }

    private List<Part> parts() {
        if (net() != null) {
            List<Part> all = new ArrayList<>(net().fresh() ? List.of(Part.NAME) : List.of());
            all.addAll(List.of(Part.WAY, Part.MEMBERS));
            if (net().ours() && !programs().isEmpty()) {
                all.add(Part.LETS);
            }
            all.add(Part.RANGE);
            return all;
        }
        if (node() != null) {
            return node().container() ? List.of(Part.ON, Part.DOORS, Part.CALLS, Part.CALLED)
                    : List.of(Part.DOORS, Part.LET, Part.CALLS, Part.CALLED);
        }
        return pick instanceof OfCall ? List.of(Part.HOW, Part.WHERE) : List.of(Part.FALLOUT, Part.CHANGES, Part.NETS, Part.ENTRIES);
    }

    @Override
    protected Part usual() {
        if (net() != null) {
            return Part.MEMBERS;
        }
        if (pick instanceof OfNode its) {
            return its.port() > 0 || node() != null && !node().container() ? Part.DOORS : Part.ON;
        }
        return pick instanceof OfCall ? Part.HOW : fallout().isEmpty() ? Part.NETS : Part.FALLOUT;
    }

    private List<Fallout> fallout() {
        return Fallout.of(desk.draft().was(), now());
    }

    private List<Shift> shifts() {
        return Shift.between(desk.draft().was(), now());
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case FALLOUT -> {
                List<Fallout> all = fallout();
                long cut = all.stream().filter(Fallout::cuts).count();
                long look = all.stream().filter(one -> one.weight() != Weight.GOOD).count();
                boolean bad = all.stream().anyMatch(one -> one.weight() == Weight.BAD);
                yield new Told(t("consequences"), look == 0 ? t("nothing is cut") : cut == 0 ? t("{0} to look at", look) : cut == 1 ? t("1 cut")
                        : t("{0} cut", cut), bad ? BAD : look > 0 ? WARN : "", !shifts().isEmpty());
            }
            case CHANGES -> new Told(t("changes"), String.valueOf(shifts().size()), "", !shifts().isEmpty());
            case NETS -> {
                if (!now().site().docker()) {
                    yield new Told(t("networks"), now().site().engine() == Availability.NO_PERMISSION ? t("needs root") : t("none"));
                }
                long closed = now().nets().stream().filter(Net::closed).count();
                yield new Told(t("networks"), now().nets().size() + (closed == 0 ? "" : closed == 1 ? " · " + t("1 closed")
                        : " · " + Words.context("networks", "{0} closed", closed)));
            }
            case ENTRIES -> {
                List<Entry> all = entries();
                boolean unread = now().nodes().stream().flatMap(node -> node.doors().stream()).anyMatch(door -> door.who() == Who.UNKNOWN);
                yield new Told(t("open to the internet"), all.isEmpty() ? unread ? t("needs root") : t("none")
                        : String.join(", ", all.stream().map(one -> one.port()
                        + " " + one.node().name()).toList()), all.stream().anyMatch(one -> WiringWords.base(one.door())) ? BAD : "", true);
            }
            case NAME -> new Told(t("name"), net().name());
            case WAY -> new Told(t("internet"), net().closed() ? t("nobody in or out") : t("goes out"));
            case MEMBERS -> new Told(t("members"), names(now().on(net().name()).stream().map(Node::name).toList()));
            case LETS -> new Told(t("server's ports"), names(programs().stream().flatMap(node -> node.doors().stream()
                    .filter(door -> door.nets().contains(net().name())).map(door -> node.name())).distinct().toList()));
            case RANGE -> new Told(t("addresses"), net().range());
            case ON -> new Told(t("networks"), node().nets().isEmpty() ? t("none") : String.join(", ", node().nets()));
            case DOORS -> new Told(t("ports"), doors(node()));
            case LET -> new Told(t("networks let in"), names(node().doors().stream().flatMap(door -> door.nets().stream()).distinct().toList()));
            case CALLS -> new Told(t("calls"), names(now().calls().stream().filter(call -> call.from().equals(node().name())).map(Call::to)
                    .distinct().toList()));
            case CALLED -> new Told(t("called by"), names(now().calls().stream().filter(call -> call.to().equals(node().name())).map(Call::from)
                    .distinct().toList()));
            case HOW -> call() == null ? new Told(t("goes by"), t("cut"), BAD, true) : new Told(t("goes by"), WiringWords.by(now(), path()),
                    path().there() ? "" : BAD, true);
            case WHERE -> new Told(t("address"), path().where().isEmpty() ? t("none") : path().where(), path().there() ? "" : BAD, true);
        };
    }

    private static String names(List<String> all) {
        return all.isEmpty() ? t("none") : String.join(", ", all);
    }

    private static String doors(Node node) {
        if (node.doors().isEmpty()) {
            return t("none");
        }
        return String.join(", ", node.doors().stream().map(door -> door.published() && door.outside() != door.port()
                ? door.outside() + ":" + door.port() : String.valueOf(door.port())).distinct().toList());
    }

    private Path path() {
        Call call = call();
        return call == null ? Path.NONE : Fallout.path(now(), call);
    }

    private List<Node> programs() {
        return now().programs().stream().filter(node -> !node.doors().isEmpty()).toList();
    }

    @Override
    protected void rest() {
    }

    @Override
    protected void forget() {
        wanted = "";
    }

    // Over the lines, and under them

    @Override
    protected javafx.scene.Node first() {
        if (net() != null) {
            return head(net().name(), WiringWords.state(net()), WiringWords.colour(net()));
        }
        if (node() != null) {
            Node its = node();
            String kind = !its.container() ? t("server") : its.stack().isEmpty() ? its.what() : its.stack();
            return head(its.name(), its.runs() ? kind : t("stopped"), its.container() ? FineSigns.START : com.kubo.ui.MapSigns.CYAN);
        }
        if (pick instanceof OfCall its) {
            return head(its.from() + " → " + its.to(), its.port() == 0 ? "" : String.valueOf(its.port()), com.kubo.ui.MapSigns.GREEN);
        }
        return null;
    }

    private static HBox head(String name, String said, Color colour) {
        Label title = new Label(name);
        title.getStyleClass().add("wiring-title");
        title.setMnemonicParsing(false);
        title.setMinWidth(0);
        Worn.style(title, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        return line(title, quiet(said));
    }

    @Override
    protected javafx.scene.Node last() {
        VBox last = new VBox(12);
        last.getStyleClass().add("bench-last");
        if (net() != null) {
            if (net().usual() || !net().ours()) {
                return null;
            }
            String name = net().name();
            last.getChildren().add(danger(t("take this network away"), () -> {
                if (desk.change(draft -> draft.drop(name))) {
                    desk.pick(null);
                }
            }));
        } else if (node() != null) {
            Node its = node();
            if (!its.free()) {
                return null;
            }
            last.getChildren().add(more(t("on its own, on a closed network"), () -> desk.change(draft -> draft.seclude(its.name(),
                    Draft.free(now(), its.called() + "-alone"), true))));
        } else if (pick instanceof OfCall) {
            Call call = call();
            if (call == null) {
                return null;
            }
            last.getChildren().add(danger(t("cut this tie"), () -> {
                if (desk.change(draft -> draft.cut(call))) {
                    desk.pick(null);
                }
            }));
        } else {
            return null;
        }
        return last;
    }

    private void make(boolean closed) {
        String name = Draft.free(now(), closed ? "private" : "public");
        if (desk.change(draft -> draft.make(name, closed))) {
            desk.pick(new OfNet(name), Part.NAME);
        }
    }

    private static Button danger(String words, Runnable act) {
        Button out = Sheet.link(words, act);
        out.getStyleClass().add("page-link-danger");
        return out;
    }

    // What changes it

    @Override
    protected List<javafx.scene.Node> inside(Part part) {
        return switch (part) {
            case FALLOUT -> consequences();
            case CHANGES -> changes();
            case NETS -> nets();
            case ENTRIES -> openings();
            case NAME -> List.of(field("net.name", net().name(), "", 0, this::name));
            case WAY -> way();
            case MEMBERS -> members();
            case LETS -> lets();
            case RANGE -> range();
            case ON -> on();
            case DOORS -> node().container() ? doors() : programDoors();
            case LET -> let();
            case CALLS -> calls();
            case CALLED -> called();
            case HOW -> how();
            case WHERE -> where();
        };
    }

    private void once(WiringDesk.Act act) {
        once(() -> desk.change(act));
    }

    private List<javafx.scene.Node> consequences() {
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Fallout one : fallout()) {
            String said = WiringWords.said(one);
            Runnable see = () -> desk.pick(WiringWords.about(one));
            String word = t("see");
            if (one instanceof Fallout.Cut its) {
                word = t("tie again");
                see = () -> desk.change(draft -> draft.link(its.call().from(), its.call().to(), its.call().port(), "tcp", Tie.JOIN));
            } else if (one instanceof Fallout.Bared its) {
                word = t("close");
                see = () -> desk.change(draft -> draft.open(its.node().name(), its.door(), its.node().container() ? Who.SERVER : Who.SHUT,
                        List.of(), 0));
            } else if (one instanceof Fallout.Dead its) {
                word = t("new open network");
                see = () -> out(its.node());
            } else if (one instanceof Fallout.Reborn its) {
                word = Words.context("network", "keep it");
                see = () -> desk.change(draft -> draft.keep(its.net().name()));
            }
            javafx.scene.Node node = fault(said, one.weight() == Weight.BAD, word, see);
            if (one.weight() == Weight.GOOD) {
                node.lookupAll(".bench-warn").forEach(label -> {
                    label.getStyleClass().remove(WARN);
                    label.getStyleClass().add("bench-good");
                });
            }
            all.add(node);
        }
        return all;
    }

    private List<javafx.scene.Node> changes() {
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Shift one : shifts()) {
            Label said = Sheet.words(WiringWords.said(one));
            said.setMinWidth(0);
            HBox.setHgrow(said, Priority.ALWAYS);
            WiringPick its = WiringWords.about(one, now());
            HBox row = line(said, gap());
            all.add(its == null ? row : Sheet.pick(row, () -> desk.pick(its)));
        }
        return all;
    }

    private List<javafx.scene.Node> nets() {
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Net net : now().nets()) {
            Label name = Sheet.name(net.name());
            name.setMinWidth(0);
            all.add(Sheet.pick(line(name, quiet(net.range()), gap(), Sheet.tone(quiet(WiringWords.state(net)), net.closed() ? "good" : "note")),
                    () -> desk.pick(new OfNet(net.name()))));
        }
        if (!now().site().docker()) {
            return List.of(now().site().engine() == Availability.NO_PERMISSION ? Sheet.link(t("become root"), desk::root)
                    : quiet(WiringWords.docker(now().site())));
        }
        HBox more = line(more(t("closed network"), () -> make(true)), more(t("open network"), () -> make(false)));
        more.setSpacing(22);
        all.add(more);
        return all;
    }

    /** A port the internet comes in by. */
    private record Entry(Node node, Door door) {
        int port() {
            return node.container() ? door.outside() : door.port();
        }
    }

    /** Those that hold data first: nobody from outside has anything to do there. */
    private List<Entry> entries() {
        List<Entry> all = new ArrayList<>();
        for (Node node : now().nodes()) {
            node.doors().stream().filter(door -> Paths.who(now(), node, door) == Who.WORLD).forEach(door -> all.add(new Entry(node, door)));
        }
        all.sort(java.util.Comparator.comparing((Entry one) -> !WiringWords.base(one.door())).thenComparingInt(Entry::port));
        return all;
    }

    private List<javafx.scene.Node> openings() {
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Entry one : entries()) {
            Label port = Sheet.name(String.valueOf(one.port()));
            port.setMinWidth(46);
            boolean ssh = !one.node().container() && one.door().port() == now().site().ssh();
            HBox row = line(port, quiet(one.node().name()), gap());
            if (WiringWords.base(one.door())) {
                row.getChildren().add(1, Sheet.tone(quiet(WiringWords.answers(one.door())), "bad"));
            }
            Button act = ssh ? Sheet.link(t("choose who"), () -> desk.pick(OfNode.of(one.node().name(), one.door())))
                    : Sheet.link(t("close"), () -> desk.change(draft -> draft.open(one.node().name(), one.door(), one.node().container() ? Who.SERVER
                    : Who.SHUT, List.of(), 0)));
            row.getChildren().add(act);
            all.add(Sheet.pick(row, () -> desk.pick(OfNode.of(one.node().name(), one.door()))));
        }
        return all;
    }

    // A network

    private void name(String typed) {
        String name = typed.strip();
        String old = net().name();
        if (name.equals(old) || name.isEmpty()) {
            return;
        }
        if (desk.change(draft -> draft.name(old, name))) {
            pick = new OfNet(name);
            desk.pick(pick, Part.NAME);
        }
    }

    private List<javafx.scene.Node> way() {
        Net net = net();
        if (net.usual() || !net.ours()) {
            return List.of(quiet(net.usual() ? t("made by Docker, always open") : net.made().driver()));
        }
        return List.of(new Segments<>(List.of(new Cell<>(true, Words.context("network", "closed"), t("nobody in or out")),
                new Cell<>(false, Words.context("network", "open"), t("goes out, and its ports can be opened"))), net.closed(),
                closed -> once(draft -> draft.turn(net.name(), closed))));
    }

    private List<javafx.scene.Node> members() {
        Net net = net();
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Node node : now().on(net.name())) {
            Label name = Sheet.name(node.name());
            name.setMinWidth(0);
            Seat seat = node.bodies().isEmpty() ? null : node.bodies().get(0).on(net.name());
            HBox row = line(name, quiet(seat == null ? Words.context("network", "new") : seat.address()), gap());
            if (node.free() && net.ours()) {
                row.getChildren().add(cross(() -> once(draft -> draft.unplug(node.name(), net.name()))));
            }
            all.add(Sheet.pick(row, () -> desk.pick(OfNode.of(node.name()))));
        }
        if (net.ours()) {
            all.add(proposed(t("plug a container"), now().nodes().stream().filter(node -> node.free() && !node.on(net.name())).map(Node::name)
                    .toList(), name -> once(draft -> draft.plug(name, net.name()))));
        }
        return all;
    }

    /** Those that can be taken, a name to type when they are many. */
    private javafx.scene.Node proposed(String prompt, List<String> all, java.util.function.Consumer<String> take) {
        VBox both = new VBox(8);
        if (all.isEmpty()) {
            return both;
        }
        FlowPane names = new FlowPane(6, 6);
        Runnable fill = () -> {
            names.getChildren().clear();
            List<String> found = all.stream().filter(name -> name.toLowerCase(java.util.Locale.ROOT).contains(wanted.toLowerCase(
                    java.util.Locale.ROOT))).toList();
            found.stream().limit(MOST).forEach(name -> names.getChildren().add(chip("+ " + name, com.kubo.ui.MapSigns.DIM, 0, () -> {
                wanted = "";
                take.accept(name);
            })));
            if (found.size() > MOST) {
                names.getChildren().add(quiet(t("{0} more", found.size() - MOST)));
            }
        };
        if (all.size() > MOST) {
            TextField filter = new TextField(wanted);
            filter.setPromptText(prompt);
            filter.setId("wiring.filter");
            filter.getStyleClass().add("kfield");
            filter.textProperty().addListener((observable, before, typed) -> {
                wanted = typed.strip();
                fill.run();
            });
            both.getChildren().add(filter);
        } else {
            both.getChildren().add(quiet(prompt));
        }
        fill.run();
        both.getChildren().add(names);
        return both;
    }

    private List<javafx.scene.Node> lets() {
        Net net = net();
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Node node : programs()) {
            for (Door door : node.doors()) {
                boolean bare = door.who() == Who.WORLD && !now().site().apart();
                all.add(new Sheet.Check(node.name() + " " + door.port(), bare ? t("open to all") : "",
                        door.nets().contains(net.name()) || bare, on -> once(draft ->
                        draft.let(node.name(), door, net.name(), on))));
            }
        }
        return all;
    }

    private List<javafx.scene.Node> range() {
        Net net = net();
        if (!net.fresh()) {
            return List.of(line(title(t("gateway")), Sheet.words(net.gate())), line(title(t("interface")), Sheet.words(net.made().bridge())));
        }
        TextField[] field = new TextField[1];
        field[0] = field("net.range", net.range(), "10.201.0.0/24", 170, typed -> {
            boolean good = typed.strip().matches("[\\d.]+/\\d+") && Ranges.ok(typed.strip());
            wrong(field[0], !good);
            if (good) {
                desk.change(draft -> draft.range(net.name(), typed.strip()));
            }
        });
        return List.of(line(field[0], quiet(t("gateway") + " " + net.gate())));
    }

    // Somebody

    private List<javafx.scene.Node> on() {
        Node node = node();
        if (!node.free()) {
            return List.of(quiet(t("on the network of {0}", node.mode().substring(node.mode().indexOf(':') + 1))));
        }
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Net net : now().nets()) {
            if (net.usual() && !node.on(net.name()) || !net.ours() && !net.made().attachable()) {
                continue;
            }
            String others = String.join(", ", now().on(net.name()).stream().map(Node::name).filter(one -> !one.equals(node.name())).limit(4)
                    .toList());
            Sheet.Check check = new Sheet.Check(net.name(), others, node.on(net.name()), on -> once(draft -> {
                if (on) {
                    draft.plug(node.name(), net.name());
                } else {
                    draft.unplug(node.name(), net.name());
                }
            }));
            all.add(check);
        }
        all.add(created(t("new closed network"), "node.net", "[A-Za-z0-9][A-Za-z0-9_.-]{0,62}", name -> once(draft -> draft.gather(name, true,
                List.of(node.name())))));
        return all;
    }

    /** By which ports one comes into a container, and who may. */
    private List<javafx.scene.Node> doors() {
        Node node = node();
        List<javafx.scene.Node> all = new ArrayList<>();
        boolean borrowed = node.mode().startsWith("container:");
        for (int i = 0; i < node.doors().size(); i++) {
            Door door = node.doors().get(i);
            HBox row = line(name(door), quiet(WiringWords.answers(door)), gap());
            if (door.published() && !borrowed) {
                row.getChildren().addAll(quiet(t("port of the server")), outside(node, door, i));
            }
            VBox its = new VBox(7, row);
            if (!borrowed) {
                List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("NETS", t("its networks")), new Cell<>("SERVER", t("this server"))));
                now().site().addresses().stream().limit(1).map(one -> one.replaceFirst("/.*", "")).forEach(one -> cells.add(new Cell<>(one, one)));
                cells.add(new Cell<>("WORLD", t("internet")));
                String is = door.who() == Who.AT && !door.from().isEmpty() ? door.from().get(0) : door.who().name();
                its.getChildren().add(new Segments<>(cells, is, who -> once(draft -> {
                    boolean named = !who.matches("[A-Z]+");
                    draft.open(node.name(), door, named ? Who.AT : Who.valueOf(who), named ? List.of(who) : List.of(), 0);
                })).tight());
            }
            boolean dead = door.published() && com.kubo.wiring.Paths.who(now(), node, door) == Who.NETS && door.who() != Who.NETS;
            if (dead) {
                its.getChildren().add(fault(t("leads nowhere: all its networks are closed"), true, t("new open network"), () ->
                        once(() -> out(node))));
            }
            mark(its, pick instanceof OfNode one && one.is(door));
            all.add(its);
        }
        if (!borrowed) {
            TextField port = new TextField();
            port.setPromptText("8080");
            port.setId("door.new");
            port.getStyleClass().add("kfield");
            port.setPrefWidth(76);
            port.setMaxWidth(76);
            Runnable add = () -> {
                int number = number(port.getText(), 65_535);
                wrong(port, number < 1);
                if (number > 0) {
                    once(draft -> draft.add(node.name(), number, "tcp"));
                }
            };
            port.setOnAction(event -> add.run());
            all.add(line(quiet(t("another port")), port, Sheet.link(t("add"), add)));
        }
        return all;
    }

    /** Its ports are only reached by a network that is open. */
    private boolean out(Node node) {
        return desk.change(draft -> draft.gather(Draft.free(now(), node.called() + "-out"), false, List.of(node.name())));
    }

    private static void mark(VBox its, boolean on) {
        its.getStyleClass().add("bench-item");
        if (on) {
            its.getStyleClass().add("bench-asked");
        }
    }

    private static Label name(Door door) {
        Label name = Sheet.name(door.port() + (door.protocol().equals("tcp") ? "" : "/" + door.protocol()));
        name.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        return name;
    }

    private TextField outside(Node node, Door door, int i) {
        TextField[] field = new TextField[1];
        field[0] = field("door.out." + i, String.valueOf(door.outside()), "8080", 62, typed -> {
            int port = number(typed, 65_535);
            Door its = i < node().doors().size() ? node().doors().get(i) : door;
            boolean good = port > 0 && desk.change(draft -> draft.open(node.name(), its, its.who(), its.from(), port));
            wrong(field[0], !good);
        });
        return field[0];
    }

    /** Whom the firewall lets come to a program of the server. */
    private List<javafx.scene.Node> programDoors() {
        Node node = node();
        List<javafx.scene.Node> all = new ArrayList<>();
        for (int i = 0; i < node.doors().size(); i++) {
            Door door = node.doors().get(i);
            VBox its = new VBox(7, line(name(door), quiet(WiringWords.answers(door)), gap()));
            if (door.within()) {
                its.getChildren().add(quiet(t("this machine only")));
            } else if (!now().site().steers()) {
                its.getChildren().add(quiet(now().site().bare() ? t("no firewall keeps anybody out") : WiringWords.wall(now().site().wall())));
            } else {
                its.getChildren().add(new Segments<>(List.of(new Cell<>(Who.SHUT, t("nobody")), new Cell<>(Who.SOME, t("some addresses")),
                        new Cell<>(Who.WORLD, t("internet"))), door.who(), who -> {
                            if (who == Who.SOME) {
                                String mine = now().site().from();
                                once(draft -> draft.open(node.name(), door, who, mine.isEmpty() ? List.of("192.168.0.0/16") : List.of(mine), 0));
                            } else {
                                once(draft -> draft.open(node.name(), door, who, List.of(), 0));
                            }
                        }).tight());
                if (door.who() == Who.SOME) {
                    its.getChildren().add(line(some(node, i)));
                }
            }
            mark(its, pick instanceof OfNode one && one.is(door));
            all.add(its);
        }
        return all;
    }

    private TextField some(Node node, int i) {
        TextField[] field = new TextField[1];
        field[0] = field("door.from." + i, String.join(", ", node.doors().get(i).from()), "203.0.113.7, 10.0.0.0/8", 0, typed -> {
            List<String> from = java.util.Arrays.stream(typed.split("[,;\\s]+")).filter(one -> !one.isBlank()).toList();
            boolean good = !from.isEmpty() && from.stream().allMatch(one -> Ranges.ok(one) || one.contains(":")
                    || node().doors().get(i).from().contains(one));
            if (good) {
                Door door = node().doors().get(i);
                good = desk.change(draft -> draft.open(node.name(), door, Who.SOME, from, 0));
            }
            wrong(field[0], !good);
        });
        return field[0];
    }

    /** The networks of Docker that may come to a program of the server. */
    private List<javafx.scene.Node> let() {
        Node node = node();
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Door door : node.doors()) {
            all.add(line(name(door), quiet(WiringWords.answers(door))));
            if (door.who() == Who.WORLD && !now().site().apart()) {
                all.add(quiet(t("open to all")));
                continue;
            }
            for (Net net : now().nets()) {
                if (net.ours() && (!net.usual() || !now().on(net.name()).isEmpty())) {
                    all.add(new Sheet.Check(net.name(), names(now().on(net.name()).stream().map(Node::name).limit(3).toList()),
                            door.nets().contains(net.name()), on -> once(draft -> draft.let(node.name(), door, net.name(), on))));
                }
            }
        }
        return all;
    }

    private List<javafx.scene.Node> calls() {
        Node node = node();
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Call call : now().calls()) {
            if (call.from().equals(node.name())) {
                all.add(tied(call, call.to() + (call.port() == 0 ? "" : ":" + call.port())));
            }
        }
        List<String> others = new ArrayList<>();
        for (Node other : now().nodes()) {
            for (Door door : other.doors()) {
                if (!other.name().equals(node.name()) && (node.container() || other.container()) && now().calls().stream().noneMatch(call ->
                        call.from().equals(node.name()) && call.to().equals(other.name()) && call.port() == door.port())) {
                    others.add(other.name() + ":" + door.port());
                }
            }
        }
        all.add(proposed(t("tie to"), others.stream().distinct().toList(), its -> {
            String to = its.substring(0, its.lastIndexOf(':'));
            int port = Integer.parseInt(its.substring(its.lastIndexOf(':') + 1));
            tie(node.name(), to, port);
        }));
        return all;
    }

    private void tie(String from, String to, int port) {
        Node other = now().node(to);
        String protocol = other.doors().stream().filter(door -> door.port() == port).findFirst().map(Door::protocol).orElse("tcp");
        if (desk.change(draft -> draft.link(from, to, port, protocol, null))) {
            desk.pick(new OfCall(from, to, port));
        }
    }

    private List<javafx.scene.Node> called() {
        List<javafx.scene.Node> all = new ArrayList<>();
        for (Call call : now().calls()) {
            if (call.to().equals(node().name())) {
                all.add(tied(call, call.from()));
            }
        }
        return all;
    }

    private HBox tied(Call call, String words) {
        Path path = Fallout.path(now(), call);
        Label name = Sheet.name(words);
        name.setMinWidth(0);
        HBox row = line(name, path.there() ? quiet(WiringWords.by(now(), path)) : Sheet.tone(quiet(t("does not get there")), "bad"), gap(),
                cross(() -> once(draft -> draft.cut(call))));
        return Sheet.pick(row, () -> desk.pick(OfCall.of(call)));
    }

    // A tie

    private List<javafx.scene.Node> how() {
        Call call = call();
        if (call == null) {
            OfCall its = (OfCall) pick;
            return List.of(Sheet.link(t("tie again"), () -> tie(its.from(), its.to(), its.port())));
        }
        Node from = now().node(call.from());
        Node to = now().node(call.to());
        if (from == null || to == null || !from.container() && !to.container()) {
            return List.of(quiet(t("both are on the server")));
        }
        if (!from.container() || !to.container() || call.port() == 0) {
            return List.of(quiet(WiringWords.by(now(), path())));
        }
        Path path = path();
        Net net = now().net(path.net());
        Tie is = path.way() == Way.PORT ? Tie.PORT : path.way() == Way.NET && net != null && net.closed() && now().on(net.name()).size() == 2
                ? Tie.APART : path.way() == Way.NET ? Tie.JOIN : null;
        Door door = to.doors().stream().filter(one -> one.port() == call.port()).findFirst().orElse(null);
        String protocol = door == null ? "tcp" : door.protocol();
        return List.of(new Segments<>(List.of(new Cell<>(Tie.JOIN, t("a shared network"), is == Tie.JOIN ? t("both are on {0}", path.net())
                        : t("{0} joins one of {1}", call.from(), call.to())),
                new Cell<>(Tie.APART, t("one of their own"), t("closed, with nobody else on it")),
                new Cell<>(Tie.PORT, t("the server"), t("a port of the server leads to {0}", call.to()))), is,
                how -> once(draft -> draft.tie(call, protocol, how))).tight());
    }

    private List<javafx.scene.Node> where() {
        Path path = path();
        if (path.where().isEmpty()) {
            return List.of(quiet(t("{0} cannot reach it", ((OfCall) pick).from())));
        }
        Call call = call();
        Path before = Fallout.path(desk.draft().was(), call);
        List<javafx.scene.Node> all = new ArrayList<>();
        TextField shown = new TextField(path.where());
        shown.setEditable(false);
        shown.getStyleClass().add("kfield");
        HBox.setHgrow(shown, Priority.ALWAYS);
        all.add(line(shown, Sheet.link(t("copy"), () -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(path.where());
            Clipboard.getSystemClipboard().setContent(content);
        })));
        if (before.there() && !before.where().equals(path.where()) && !call.drawn()) {
            all.add(Sheet.tone(quiet(t("was {0}", before.where())), "warn"));
        } else {
            all.add(quiet(t("to write in the settings of {0}", call.from())));
        }
        return all;
    }
}
