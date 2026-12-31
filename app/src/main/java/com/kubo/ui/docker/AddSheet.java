package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Draft;
import com.kubo.docker.ImageName;
import com.kubo.docker.ReadyMade;
import com.kubo.docker.ReadyMade.Door;
import com.kubo.docker.ReadyMade.Use;
import com.kubo.docker.Registry.Inside;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.AddMap.Seen;
import com.kubo.ui.look.Worn;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** One more program in a stack: one of those most people run, that comes with all it needs, or any image. */
final class AddSheet extends Sheet {

    /** Who comes in by its ports. */
    private enum Who { NOBODY, HERE, EVERYBODY }

    private final Bench bench;
    private final Looking looking;
    private final Runnable close;
    private final TextField search = new TextField();
    private final VBox shelf = new VBox(4);
    private final VBox options = new VBox(10);
    private final AddMap map = new AddMap();
    private final List<Button> picks = new ArrayList<>();
    /** The one that is chosen: ready made, or an image that was looked at. */
    private ReadyMade made;
    private String image = "";
    private Inside inside;
    private String name = "";
    private String tag = "";
    private Who who = Who.NOBODY;
    private Map<Integer, Integer> doors = new LinkedHashMap<>();
    private final List<String> users = new ArrayList<>();
    /** The other versions of an image, once they were asked for. */
    private String tagsOf = "";
    private List<String> tags = List.of();
    private String tagsSaid = "";

    /** Asks a registry what an image opens and keeps. */
    interface Looking {
        void look(String image, Consumer<Inside> got, Consumer<String> missed);
    }

    AddSheet(Bench bench, Looking looking, Runnable close) {
        super(t("add a program to {0}", bench.stack()), close);
        this.bench = bench;
        this.looking = looking;
        this.close = close;
        getStyleClass().add("bench");
        setPrefWidth(930);
        search.setPromptText(t("a name, or any image"));
        search.getStyleClass().add("kfield");
        search.textProperty().addListener((observable, before, now) -> shelf());
        search.setOnAction(event -> first());
        ScrollPane scroll = new ScrollPane(shelf);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        scroll.setPrefHeight(376);
        VBox left = new VBox(12, search, scroll);
        left.setMinWidth(392);
        left.setPrefWidth(392);
        VBox right = new VBox(12, map, options);
        HBox.setHgrow(right, Priority.ALWAYS);
        right.setMinWidth(0);
        HBox both = new HBox(26, left, right);
        add(both);
        primary(t("add"), this::add);
        shelf();
        pick(ReadyMade.of("postgres"));
    }

    // What there is

    static String use(Use use) {
        return switch (use) {
            case DATA -> Words.context("shelf", "databases");
            case FILES -> t("files");
            case SEARCH -> t("search");
            case QUEUE -> t("messages");
            case WATCH -> Words.context("shelf", "watching");
            case WEB -> t("web");
            case APP -> t("apps");
            case TOOL -> t("tools");
        };
    }

    private void shelf() {
        String wanted = search.getText().strip();
        shelf.getChildren().clear();
        picks.clear();
        if (anything(wanted)) {
            Button any = pick(wanted, () -> look(wanted));
            HBox row = new HBox(8, side(t("any image")), any);
            row.setAlignment(Pos.CENTER_LEFT);
            shelf.getChildren().add(row);
        }
        for (Use use : Use.values()) {
            List<ReadyMade> its = ReadyMade.ALL.stream().filter(one -> one.use() == use && one.answers(wanted)).toList();
            if (its.isEmpty()) {
                continue;
            }
            FlowPane all = new FlowPane(6, 6);
            for (ReadyMade one : its) {
                all.getChildren().add(pick(one.name(), () -> pick(one)));
            }
            HBox.setHgrow(all, Priority.ALWAYS);
            all.setPrefWrapLength(280);
            HBox row = new HBox(8, side(use(use)), all);
            row.getStyleClass().add("bench-shelf");
            shelf.getChildren().add(row);
        }
        lit();
    }

    private static Label side(String words) {
        Label side = new Label(words);
        side.getStyleClass().add("bench-name");
        Worn.style(side, "-fx-min-width: 88px; -fx-pref-width: 88px; -fx-padding: 5 0 0 0;");
        return side;
    }

    private Button pick(String words, Runnable act) {
        Button pick = new Button(words);
        pick.getStyleClass().setAll("button", "bench-pick");
        pick.setMnemonicParsing(false);
        pick.setMinWidth(Region.USE_PREF_SIZE);
        pick.setOnAction(event -> act.run());
        picks.add(pick);
        return pick;
    }

    /** Something nobody has made ready, that reads as an image. */
    private static boolean anything(String wanted) {
        return wanted.length() > 2 && ImageName.of(wanted) != null && ReadyMade.ALL.stream()
                .noneMatch(one -> one.id().equals(wanted) || one.image().equals(wanted));
    }

    private void first() {
        String wanted = search.getText().strip();
        ReadyMade one = ReadyMade.ALL.stream().filter(its -> its.answers(wanted)).findFirst().orElse(null);
        if (one != null) {
            pick(one);
        } else if (anything(wanted)) {
            look(wanted);
        }
    }

    private void lit() {
        String on = made != null ? made.name() : image;
        for (Button pick : picks) {
            pick.getStyleClass().remove("bench-pick-on");
            if (pick.getText().equals(on)) {
                pick.getStyleClass().add("bench-pick-on");
            }
        }
    }

    // The one that is chosen

    private ComposeFile file() {
        return bench.board().file();
    }

    private void pick(ReadyMade one) {
        made = one;
        image = "";
        inside = null;
        name = one.free(file());
        tag = one.tag();
        users.clear();
        doors = new LinkedHashMap<>(one.free(bench.board().taken()));
        who = one.use() == Use.DATA || one.use() == Use.SEARCH ? Who.NOBODY : one.use() == Use.WEB ? Who.EVERYBODY : Who.HERE;
        lit();
        options();
        draw();
    }

    private void look(String wanted) {
        made = null;
        image = wanted;
        inside = null;
        tag = Box.tag(wanted);
        users.clear();
        doors = new LinkedHashMap<>();
        String program = Box.program(wanted).replaceAll("[^a-z0-9-]", "-");
        name = program;
        for (int i = 2; file().service(name) != null; i++) {
            name = program + "-" + i;
        }
        lit();
        options.getChildren().setAll(quiet(t("asking its registry")));
        primaryButton().setDisable(true);
        draw();
        looking.look(wanted, got -> {
            if (image.equals(wanted)) {
                inside = got;
                got.ports().forEach(port -> doors.put(port, bench.free(port < 1024 ? 8000 + port : port)));
                who = got.ports().isEmpty() ? Who.NOBODY : Who.HERE;
                options();
                draw();
            }
        }, why -> {
            if (image.equals(wanted)) {
                options.getChildren().setAll(tone(words(why), "bad"));
            }
        });
    }

    private void options() {
        primaryButton().setDisable(false);
        List<Node> all = new ArrayList<>();
        TextField called = typed(name, text -> {
            name = text;
            draw();
        });
        TextField version = typed(tag, text -> {
            tag = text;
            draw();
        });
        version.setPrefWidth(120);
        version.setMaxWidth(120);
        HBox.setHgrow(called, Priority.ALWAYS);
        HBox first = new HBox(10, title(t("name")), called, whole(quiet(t("version"))), version);
        first.setAlignment(Pos.CENTER_LEFT);
        all.add(first);
        String program = made == null ? Box.bare(image) : made.image();
        if (!tagsOf.equals(program)) {
            first.getChildren().add(link(t("other versions"), () -> tags(program)));
        } else if (tags.isEmpty()) {
            all.add(new HBox(10, title(""), quiet(tagsSaid)));
        } else {
            Segments<String> others = new Segments<>(tags.stream().limit(8).map(one -> new Cell<>(one, one)).toList(), tag, 4, value -> {
                tag = value;
                options();
                draw();
            });
            HBox.setHgrow(others, Priority.ALWAYS);
            all.add(new HBox(10, title(""), others));
        }
        List<Service> others = file().services();
        if (!others.isEmpty()) {
            FlowPane who = new FlowPane(16, 6);
            for (Service one : others) {
                who.getChildren().add(new Check(one.name(), "", users.contains(one.name()), on -> {
                    if (on) {
                        users.add(one.name());
                    } else {
                        users.remove(one.name());
                    }
                    draw();
                }));
            }
            HBox.setHgrow(who, Priority.ALWAYS);
            who.setPrefWrapLength(300);
            all.add(new HBox(10, title(t("used by")), who));
        }
        if (!doors.isEmpty()) {
            HBox ports = new HBox(10);
            ports.setAlignment(Pos.CENTER_LEFT);
            Segments<Who> pick = new Segments<>(List.of(new Cell<>(Who.NOBODY, t("nobody")), new Cell<>(Who.HERE, t("this server only")),
                    new Cell<>(Who.EVERYBODY, t("everybody"))), who, value -> {
                        who = value;
                        ports(ports);
                        draw();
                    });
            HBox.setHgrow(pick, Priority.ALWAYS);
            all.add(new HBox(10, title(t("open to")), pick));
            ports(ports);
            all.add(ports);
        }
        options.getChildren().setAll(all);
    }

    private void tags(String program) {
        tagsOf = program;
        tags = List.of();
        tagsSaid = t("reading");
        options();
        bench.tags(program, got -> tags(program, got, got.isEmpty() ? t("none found") : ""), why -> tags(program, List.of(), why));
    }

    private void tags(String program, List<String> got, String said) {
        if (tagsOf.equals(program)) {
            tags = got;
            tagsSaid = said;
            options();
        }
    }

    /** By which port of the server, for each one it answers on. */
    private void ports(HBox into) {
        into.getChildren().clear();
        show(into, who != Who.NOBODY);
        into.getChildren().add(title(""));
        for (Map.Entry<Integer, Integer> one : List.copyOf(doors.entrySet()).subList(0, Math.min(3, doors.size()))) {
            TextField port = typed(String.valueOf(one.getValue()), text -> {
                if (text.matches("[1-9]\\d{0,4}") && Integer.parseInt(text) < 65_536) {
                    doors.put(one.getKey(), Integer.parseInt(text));
                    draw();
                }
            });
            port.setPrefWidth(56);
            port.setMaxWidth(56);
            String what = made == null ? "" : what(made.doors().stream().filter(door -> door.inside() == one.getKey()).findFirst().orElse(null));
            into.getChildren().addAll(port, quiet("→ " + (what.isEmpty() ? String.valueOf(one.getKey()) : what)));
        }
    }

    private static String what(Door door) {
        return door == null ? "" : switch (door.what()) {
            case CONSOLE -> t("its console");
            case MAIL -> t("mail");
            case GIT -> "git";
            case TLS -> "https";
            case ITSELF -> "";
        };
    }

    /** One that is never cut nor folded. */
    private static Label whole(Label label) {
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    private static Label title(String words) {
        Label label = quiet(words);
        label.setMinWidth(82);
        label.setPrefWidth(82);
        label.setMinHeight(26);
        return label;
    }

    private static TextField typed(String value, Consumer<String> act) {
        TextField field = new TextField(value);
        field.getStyleClass().add("kfield");
        field.setMinWidth(30);
        field.textProperty().addListener((observable, before, now) -> act.accept(now.strip()));
        return field;
    }

    private void draw() {
        String program = made != null ? made.image() : Box.bare(image);
        List<String> keeps = made != null ? made.keeps() : inside == null ? List.of() : inside.places();
        List<Integer> open = who == Who.NOBODY ? List.of() : List.copyOf(doors.values());
        List<Integer> all = made != null ? made.doors().stream().map(Door::inside).toList() : inside == null ? List.of() : inside.ports();
        List<String> secrets = made == null ? List.of() : made.values().entrySet().stream().filter(one -> one.getValue().equals("*"))
                .map(Map.Entry::getKey).toList();
        map.show(new Seen(name, program, tag, all, open, who == Who.EVERYBODY, List.copyOf(users), keeps, secrets, made == null ? "" : made.with()));
        String wrong = refusal();
        say(Tone.PROBLEM, wrong);
        primaryButton().setDisable(!wrong.isEmpty() || made == null && inside == null);
    }

    private String refusal() {
        if (!name.matches("[a-zA-Z0-9][a-zA-Z0-9._-]*")) {
            return name.isEmpty() ? t("it needs a name") : t("letters, figures, - and _ only");
        }
        if (file().service(name) != null) {
            return t("{0} is there already", name);
        }
        if (who != Who.NOBODY) {
            List<Integer> taken = bench.board().taken();
            Integer twice = doors.values().stream().filter(taken::contains).findFirst().orElse(null);
            if (twice != null) {
                return t("port {0} is taken", String.valueOf(twice));
            }
        }
        return "";
    }

    private void add() {
        Map<Integer, Integer> open = who == Who.NOBODY ? Map.of() : doors;
        ComposeFile file = file();
        List<String> needs = List.copyOf(users);
        Draft.Act act = made != null ? pens -> made.add(pens, file, new ReadyMade.Wish(name, tag, open, who == Who.EVERYBODY, needs),
                ReadyMade::secret)
                : pens -> plain(pens, file, open, needs);
        bench.rest();
        if (bench.change("", act)) {
            close.run();
            bench.open(name, null, null);
        }
    }

    /** An image nobody made ready: its ports, its folders, a log that does not grow, and it comes back by itself. */
    private void plain(Draft.Pens pens, ComposeFile file, Map<Integer, Integer> open, List<String> needs) throws Refused {
        Map<String, Object> its = new LinkedHashMap<>();
        its.put("image", Box.bare(image) + (tag.isEmpty() ? "" : ":" + tag));
        its.put("restart", "unless-stopped");
        if (!open.isEmpty()) {
            its.put("ports", open.entrySet().stream().map(one -> (who == Who.EVERYBODY ? "" : "127.0.0.1:") + one.getValue() + ":" + one.getKey())
                    .toList());
        }
        List<String> volumes = new ArrayList<>();
        for (String at : inside.places()) {
            volumes.add(name + (inside.places().size() == 1 ? "-data" : "-" + at.substring(at.lastIndexOf('/') + 1)) + ":" + at);
        }
        if (!volumes.isEmpty()) {
            its.put("volumes", volumes);
        }
        Map<String, Object> sizes = new LinkedHashMap<>();
        sizes.put("max-size", "10m");
        sizes.put("max-file", "3");
        Map<String, Object> log = new LinkedHashMap<>();
        log.put("driver", "json-file");
        log.put("options", sizes);
        its.put("logging", log);
        List<String> nets = needs.stream().map(file::service).filter(one -> one != null && one.mode().isEmpty() && !one.networks().isEmpty())
                .map(one -> one.networks().get(0)).filter(one -> !one.equals("default")).distinct().toList();
        if (!nets.isEmpty()) {
            its.put("networks", nets);
        }
        pens.first().service(name, its);
        for (String volume : volumes) {
            pens.first().volume(volume.substring(0, volume.indexOf(':')));
        }
        for (String user : needs) {
            pens.of(user, "depends_on").needs(user, name, "service_started");
        }
    }

    /** Only for the previews. */
    void pickForPreview(String id, List<String> by) {
        pick(ReadyMade.of(id));
        users.addAll(by);
        options();
        draw();
    }
}
