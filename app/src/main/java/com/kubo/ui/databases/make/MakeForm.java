package com.kubo.ui.databases.make;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Store.Kind;
import com.kubo.databases.make.Asked;
import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.Knob;
import com.kubo.databases.make.Making;
import com.kubo.databases.make.Part;
import com.kubo.docker.ReadyMade;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ComposeFile;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Check;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.databases.sql.Pick;
import com.kubo.ui.drawn.RibSlider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.LongStream;
import javafx.geometry.Bounds;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** All that a new database is asked, one row for each. What a row says is in the files and in the picture at once. */
final class MakeForm extends VBox {

    /** What the form asks of the page around it. */
    interface Host {
        /** Something else is asked: everything is drawn again. */
        void changed();

        /** In this project of the server, empty for one of its own. */
        void into(String project);

        /** Which versions there are of an image. */
        void versions(String image, Consumer<List<String>> got, Consumer<String> missed);

        /** What is done in it first, written by hand. */
        void write();

        /** The same from a file of this computer. */
        void choose();

        void drop();

        /** The file that was chosen, empty for none. */
        String chosen();
    }

    private static final double NAMES = 88;
    private static final long MEGA = 1L << 20;

    private final Making its;
    private final Host host;
    private final VBox rows = new VBox();
    private final ScrollPane scroll = new ScrollPane(rows);
    private final Map<Part, VBox> places = new EnumMap<>(Part.class);
    private final Map<Part, HBox> said = new EnumMap<>(Part.class);
    /** What puts back in each control what is asked now, when that was changed elsewhere. */
    private final List<Runnable> again = new ArrayList<>();
    private List<String> others = List.of();
    private String othersOf = "";
    private String othersSaid = "";
    private boolean shown;

    MakeForm(Making its, Host host) {
        this.its = its;
        this.host = host;
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("bench-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        rows.setPadding(new javafx.geometry.Insets(0, 10, 8, 0));
        getChildren().setAll(scroll);
        getStyleClass().add("make-form");
        setMinHeight(0);
        build();
    }

    // The rows

    /** Which rows there are depends on what is made, and where. */
    void build() {
        rows.getChildren().clear();
        places.clear();
        said.clear();
        again.clear();
        Asked asked = its.asked();
        Flavour flavour = asked.flavour();
        row(Part.ENGINE, Words.context("make", "engine"), new Segments<>(Arrays.stream(Flavour.values()).map(one -> new Cell<>(one, one.called()))
                .toList(),
                flavour, 3, one -> {
                    its.flavour(one);
                    build();
                    host.changed();
                }));
        if (flavour == Flavour.POSTGRES) {
            row(Part.WITH, Words.context("make", "with"), segments(List.of(new Cell<>(Extra.NONE, Words.context("make", "nothing")),
                    new Cell<>(Extra.VECTOR, "pgvector"),
                    new Cell<>(Extra.PLACES, "PostGIS")), Asked::extra, one -> {
                        its.ask(its.asked().version(one, flavour.versions(one).get(0)));
                        build();
                        host.changed();
                    }));
        }
        version(asked);
        project();
        if (flavour.named()) {
            row(Part.BASE, Words.context("make", "database"), field(Asked::base, its::base));
            row(Part.USER, t("user"), field(Asked::user, its::user));
        }
        password();
        users();
        reach();
        memory();
        knobs(flavour);
        data();
        if (flavour.kind().sql()) {
            start();
        }
        refresh();
    }

    private VBox row(Part part, String name, Node... content) {
        javafx.scene.control.Label called = Sheet.quiet(name);
        called.setMinWidth(NAMES);
        called.setPrefWidth(NAMES);
        called.setMaxWidth(NAMES);
        called.setPadding(new javafx.geometry.Insets(5, 8, 0, 0));
        VBox side = new VBox(5, content);
        side.setMinWidth(0);
        side.setAlignment(Pos.CENTER_LEFT);
        side.setMinHeight(26);
        HBox.setHgrow(side, Priority.ALWAYS);
        HBox wrong = new HBox(10);
        wrong.setAlignment(Pos.CENTER_LEFT);
        Sheet.show(wrong, false);
        side.getChildren().add(wrong);
        VBox row = new VBox(new HBox(called, side));
        row.setPadding(new javafx.geometry.Insets(5, 0, 5, 0));
        row.getStyleClass().add("bench-row");
        rows.getChildren().add(row);
        places.put(part, row);
        said.put(part, wrong);
        return row;
    }

    private <T> Segments<T> segments(List<Cell<T>> cells, Function<Asked, T> now, Consumer<T> then) {
        return segments(cells, 3, now, then);
    }

    private <T> Segments<T> segments(List<Cell<T>> cells, int across, Function<Asked, T> now, Consumer<T> then) {
        Segments<T> all = new Segments<>(cells, now.apply(its.asked()), Math.min(across, cells.size()), then);
        again.add(() -> {
            if (!Objects.equals(all.chosen(), now.apply(its.asked()))) {
                all.choose(now.apply(its.asked()));
            }
        });
        return all;
    }

    private TextField field(Function<Asked, String> now, Consumer<String> then) {
        return typed(() -> now.apply(its.asked()), then);
    }

    /** @param now what it is, wherever it was changed */
    private TextField typed(java.util.function.Supplier<String> now, Consumer<String> then) {
        TextField field = new TextField(now.get());
        field.getStyleClass().add("kfield");
        field.setMinWidth(40);
        boolean[] given = {false};
        field.textProperty().addListener((observable, before, text) -> {
            if (!given[0]) {
                then.accept(text.strip());
                host.changed();
            }
        });
        again.add(() -> {
            if (!field.isFocused() && !field.getText().strip().equals(now.get())) {
                given[0] = true;
                field.setText(now.get());
                given[0] = false;
            }
        });
        return field;
    }

    private void version(Asked asked) {
        Flavour flavour = asked.flavour();
        String image = asked.extra() == Extra.NONE ? flavour.ready().image() : asked.extra().image();
        boolean known = othersOf.equals(image);
        List<String> all = new ArrayList<>(flavour.versions(asked.extra()));
        if (known) {
            others.stream().filter(one -> !all.contains(one)).limit(9).forEach(all::add);
        }
        if (!all.contains(asked.tag())) {
            all.add(0, asked.tag());
        }
        Segments<String> pick = segments(all.stream().map(one -> new Cell<>(one, MakeMap.version(one))).toList(), 5, Asked::tag, one -> {
            its.ask(its.asked().version(its.asked().extra(), one));
            host.changed();
        });
        VBox row = row(Part.VERSION, t("version"), pick);
        VBox side = (VBox) said.get(Part.VERSION).getParent();
        if (!known) {
            side.getChildren().add(Sheet.link(t("other versions"), () -> {
                othersOf = image;
                others = List.of();
                othersSaid = t("asking its registry");
                build();
                host.versions(image, got -> versions(image, got, got.isEmpty() ? t("none found") : ""), why -> versions(image, List.of(), why));
            }));
        } else if (!othersSaid.isEmpty()) {
            side.getChildren().add(Sheet.quiet(othersSaid));
        }
        row.setMinHeight(Region.USE_PREF_SIZE);
    }

    private void versions(String image, List<String> got, String words) {
        if (othersOf.equals(image)) {
            others = got;
            othersSaid = words;
            build();
        }
    }

    private void project() {
        List<String> all = new ArrayList<>(List.of(""));
        all.addAll(its.ground().projects());
        if (all.size() > 1) {
            row(Part.PROJECT, t("in"), new Pick(all, its.own() ? "" : its.store().home().stack().name(), t("a project of its own"), host::into));
        }
        if (its.own()) {
            row(Part.NAME, t("name"), typed(its::project, its::project));
            row(Part.FOLDER, t("folder"), typed(its::folder, its::folder));
        } else {
            row(Part.NAME, t("name"), field(Asked::service, name -> its.ask(its.asked().service(name))));
        }
    }

    private void password() {
        TextField open = field(Asked::password, text -> its.ask(its.asked().password(text)));
        javafx.scene.control.PasswordField hidden = new javafx.scene.control.PasswordField();
        hidden.getStyleClass().add("kfield");
        hidden.textProperty().bindBidirectional(open.textProperty());
        javafx.scene.layout.StackPane both = new javafx.scene.layout.StackPane(hidden, open);
        Button eye = Sheet.link("", () -> { });
        Runnable look = () -> {
            open.setVisible(shown);
            hidden.setVisible(!shown);
            eye.setText(shown ? t("hide") : t("show"));
        };
        eye.setOnAction(event -> {
            shown = !shown;
            look.run();
        });
        look.run();
        Button copy = Sheet.link(t("copy"), () -> copy(its.asked().password()));
        copy.setOnAction(event -> {
            copy(its.asked().password());
            copy.setText(t("copied"));
        });
        HBox under = new HBox(14, eye, copy, Sheet.link(t("another one"), () -> {
            open.setText(ReadyMade.secret());
            copy.setText(t("copy"));
        }));
        row(Part.PASSWORD, t("password"), both, under);
    }

    static void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    /** The programs of the project that need it: they are given its address. */
    private void users() {
        List<String> all = its.own() ? List.of() : its.store().draft().file().services().stream().map(ComposeFile.Service::name)
                .filter(one -> !one.equals(its.asked().service())).toList();
        if (all.isEmpty()) {
            return;
        }
        FlowPane who = new FlowPane(16, 6);
        who.setPrefWrapLength(240);
        for (String one : all) {
            who.getChildren().add(new Check(one, "", its.asked().users().contains(one), on -> {
                List<String> now = new ArrayList<>(its.asked().users());
                now.remove(one);
                if (on) {
                    now.add(one);
                }
                its.ask(its.asked().users(now));
                host.changed();
            }));
        }
        row(Part.USERS, t("used by"), who);
    }

    private void reach() {
        TextField port = typed(() -> String.valueOf(its.asked().port()), text -> its.ask(its.asked().reach(its.asked().reach(),
                text.matches("\\d{1,6}") ? Integer.parseInt(text) : 0)));
        port.setPrefWidth(76);
        port.setMaxWidth(76);
        HBox by = new HBox(10, Sheet.quiet(t("by the port")), port);
        by.setAlignment(Pos.CENTER_LEFT);
        Segments<Reach> who = segments(List.of(new Cell<>(Reach.PROJECT, t("nobody")), new Cell<>(Reach.SERVER, t("this server")),
                new Cell<>(Reach.EVERYBODY, Words.context("make", "all"))), Asked::reach, one -> {
                    its.ask(its.asked().reach(one, its.asked().port()));
                    host.changed();
                });
        again.add(() -> Sheet.show(by, its.asked().reach() != Reach.PROJECT));
        row(Part.REACH, t("open to"), who, by);
    }

    private void memory() {
        long all = its.ground().yard().machine().memory();
        List<Double> steps = LongStream.of(256, 512, 1024, 2048, 4096, 8192, 16_384, 32_768, 65_536).map(size -> size * MEGA)
                .filter(size -> all <= 0 ? size <= 16_384 * MEGA : size < all).mapToObj(size -> (double) size).toList();
        RibSlider slider = new RibSlider(steps, its.asked().memory(), 0, size -> size <= 0 ? t("no limit") : MakeMap.whole((long) size), size -> {
            its.ask(its.asked().memory((long) size));
            host.changed();
        });
        row(Part.MEMORY, t("memory"), slider);
    }

    private void knobs(Flavour flavour) {
        VBox all = new VBox(6);
        if (flavour.kind() == Kind.REDIS) {
            all.getChildren().add(figure(t("holds"), Knob.MOST, t("no limit"), Words.french() ? "Mo" : "MB"));
            List<String> ways = List.of("noeviction", "allkeys-lru", "allkeys-lfu", "volatile-lru", "volatile-ttl");
            Pick full = new Pick(ways.stream().map(MakeForm::full).toList(), full(its.asked().knobs().getOrDefault(Knob.FULL, "noeviction")), "",
                    words -> {
                String way = ways.stream().filter(one -> full(one).equals(words)).findFirst().orElse("noeviction");
                its.ask(its.asked().knob(Knob.FULL, way.equals("noeviction") ? null : way));
                host.changed();
            });
            again.add(() -> full.put(full(its.asked().knobs().getOrDefault(Knob.FULL, "noeviction"))));
            all.getChildren().add(line(Words.context("make", "once full"), 54, full));
            Check kept = new Check(t("each change is written on the disk"), "", !its.asked().knobs().getOrDefault(Knob.KEPT, "yes").equals("no"),
                    on -> {
                its.ask(its.asked().knob(Knob.KEPT, on ? null : "no"));
                host.changed();
            });
            again.add(() -> kept.put(!its.asked().knobs().getOrDefault(Knob.KEPT, "yes").equals("no")));
            all.getChildren().add(kept);
        } else {
            all.getChildren().add(figure(Words.context("make", "at once"), Knob.CONNECTIONS, Knob.CONNECTIONS.usual(flavour), t("connections")));
            all.getChildren().add(figure(t("at hand"), Knob.CACHE, Knob.CACHE.usual(flavour), Words.french() ? "Mo" : "MB"));
        }
        row(Part.KNOBS, t("settings"), all);
    }

    /** What it does with a new one when there is no more room. */
    private static String full(String way) {
        return switch (way) {
            case "allkeys-lru" -> t("drops the oldest");
            case "allkeys-lfu" -> t("drops the least read");
            case "volatile-lru" -> t("drops the oldest that end");
            case "volatile-ttl" -> t("drops those that end first");
            default -> t("refuses new ones");
        };
    }

    private HBox figure(String name, Knob knob, String usual, String unit) {
        TextField field = typed(() -> its.asked().knobs().getOrDefault(knob, ""), text -> its.ask(its.asked().knob(knob, text)));
        field.setPromptText(usual);
        field.setPrefWidth(knob == Knob.MOST ? 104 : 76);
        field.setMaxWidth(knob == Knob.MOST ? 104 : 76);
        javafx.scene.control.Label counts = Sheet.quiet(unit);
        counts.setMinWidth(Region.USE_PREF_SIZE);
        return line(name, knob == Knob.MOST ? 54 : 66, field, counts);
    }

    private static HBox line(String name, double wide, Node... content) {
        javafx.scene.control.Label called = Sheet.quiet(name);
        called.setMinWidth(wide);
        HBox line = new HBox(10, called);
        line.getChildren().addAll(content);
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    private void data() {
        TextField path = field(Asked::folder, text -> its.ask(its.asked().folder(text)));
        Segments<Boolean> where = segments(List.of(new Cell<>(false, t("a volume")), new Cell<>(true, t("a folder"))), asked ->
                !asked.folder().isEmpty(), folder -> {
            its.ask(its.asked().folder(folder ? (its.own() ? its.folder() : its.store().home().stack().folder()) + "/data" : ""));
            host.changed();
        });
        again.add(() -> Sheet.show(path, !its.asked().folder().isEmpty() || path.isFocused()));
        row(Part.DATA, t("data in"), where, path);
    }

    private void start() {
        javafx.scene.control.Label what = Sheet.quiet("");
        Button drop = Sheet.link(t("without it"), host::drop);
        HBox acts = new HBox(14, Sheet.link(Words.context("make", "write it"), host::write),
                Sheet.link(Words.context("make", "a file"), host::choose), drop);
        again.add(() -> {
            String file = host.chosen();
            what.setText(!file.isEmpty() ? file : its.start().isBlank() ? t("empty") : "start.sql");
            Sheet.show(drop, !file.isEmpty());
        });
        row(Part.START, t("begins with"), what, acts);
    }

    // As it is now

    /** What is asked was changed, here or elsewhere. */
    void refresh() {
        again.forEach(Runnable::run);
        Map<Part, String> wrong = its.wrong();
        said.forEach((part, line) -> {
            String words = wrong.getOrDefault(part, "");
            line.getChildren().setAll(Sheet.tone(Sheet.quiet(words), "bad"));
            if (part == Part.REACH && !words.isEmpty() && its.asked().port() > 0 && its.asked().port() < 65_536) {
                int other = its.another();
                line.getChildren().add(Sheet.link(t("take {0}", String.valueOf(other)), () -> {
                    its.ask(its.asked().reach(its.asked().reach(), other));
                    host.changed();
                }));
            }
            Sheet.show(line, !words.isEmpty());
        });
    }

    /** Goes to the row that is about this. */
    void go(Part part) {
        VBox row = places.get(part);
        if (row == null) {
            return;
        }
        applyCss();
        layout();
        double hidden = rows.getHeight() - scroll.getViewportBounds().getHeight();
        Bounds at = row.getBoundsInParent();
        if (hidden > 0) {
            scroll.setVvalue(Math.max(0, Math.min(1, (at.getMinY() - 40) / hidden)));
        }
        Node first = row.lookupAll(".kfield").stream().filter(Node::isVisible).findFirst().orElse(null);
        if (first != null) {
            first.requestFocus();
        }
    }

    // Only for the tests

    VBox row(Part part) {
        return places.get(part);
    }

    String wrong(Part part) {
        HBox line = said.get(part);
        return line == null || !line.isVisible() ? "" : ((javafx.scene.control.Label) line.getChildren().get(0)).getText();
    }

    void into(String project) {
        host.into(project);
    }
}
