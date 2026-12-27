package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.docker.ContainerFiles;
import com.kubo.docker.DockerService;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.services.JournalEntry;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.CureBar;
import com.kubo.ui.LogList;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Parts;
import com.kubo.ui.PathPeek;
import com.kubo.ui.Pulse;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * What is under the map: the log of one container, of a stack or of all of them, a day of it and its last lines; a shell in the
 * container, its files and its variables; what Compose prints while it works on a stack.
 */
final class YardLog extends VBox {

    enum Page { LOG, SHELL, FILES, VARIABLES, COMPOSE }

    /** What it asks of the screen it is in. */
    interface Hands {

        void busy(int by, String what);

        /** Another of its pages is shown. */
        void turned();

        void notice(String text, boolean wrong);

        void open(Box box);

        void emptyLog(Box box);

        void start(Box box);

        /** Opens a file of the server in the editor. */
        void edit(String path);

        /** The log over the whole screen. */
        void enlarge();

        /** All of the log, in a file of this computer. */
        void save();
    }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    /** What the look at a file shows of it, at most. */
    private static final int LARGEST = 65_536;
    /** Lines of a shell or of Compose that are kept. */
    private static final int KEPT = 400;
    /** Below this height, the errors that come back leave their place to the lines. */
    private static final double LOW = 300;
    private static final System.Logger LOG = System.getLogger(YardLog.class.getName());

    private final DockerService docker;
    private final Executor worker;
    private final LogSource source;
    private final Hands hands;

    private final HBox tabs = new HBox(14);
    private final Button log = tab(Words.context("container", "log"), Page.LOG);
    private final Button shell = tab(t("shell"), Page.SHELL);
    private final Button files = tab(t("files"), Page.FILES);
    private final Button variables = tab(t("variables"), Page.VARIABLES);
    private final Button compose = tab("compose", Page.COMPOSE);
    private final TextField find = new TextField();
    private final Button live = BoxFoot.word(com.kubo.i18n.Words.context("log", "live"), this::flipLive);
    private final Button empty = BoxFoot.word("", this::askEmpty);
    private final Button save;
    private final Button large;
    private final Button edit = BoxFoot.word(t("edit the file"), this::editFile);
    private final HBox tools;

    private final LogDay day = new LogDay();
    private final CureBar cure = new CureBar();
    private final LogList lines;
    private final Label none = Parts.muted("");
    private final Pulse pulse = new Pulse();
    private final StackPane shown = new StackPane();
    private final VBox shellOut = new VBox(2);
    private final ScrollPane shellScroll = Parts.scroll(shellOut);
    private final TextField command = new TextField();
    private final HBox commandRow;
    private final VBox variableRows = new VBox(5);
    private final ScrollPane variablesScroll = Parts.scroll(variableRows);
    private final VBox composeOut = new VBox(2);
    private final ScrollPane composeScroll = Parts.scroll(composeOut);
    private final VBox asleep = new VBox(10);
    private final PathPeek inside;
    private final PathPeek outside;

    private Page page = Page.LOG;
    private Yard yard = Yard.EMPTY;
    private Box box;
    private String stack = "";
    private Stack file;
    /** Whose shell and variables are shown. */
    private String of = "";
    private ContainerDetails details;
    private final Set<String> revealed = new HashSet<>();
    /** The stack whose work is told, and what the tabs were last drawn for. */
    private String composed = "";
    private String tabsFor = "";
    private DirectoryListing previewListing;

    YardLog(DockerService docker, Executor worker, LogSource source, Hands hands) {
        super(8);
        this.docker = docker;
        this.worker = worker;
        this.source = source;
        this.hands = hands;
        setMinHeight(0);
        save = BoxFoot.word(t("save"), hands::save);
        large = BoxFoot.word(t("enlarge"), hands::enlarge);
        lines = new LogList(count -> hands.notice(count == 1 ? t("1 line copied") : t("{0} lines copied", count), false));
        inside = new PathPeek(insideSource(), null);
        outside = new PathPeek(outsideSource(), hands::edit);

        find.getStyleClass().add("find-field");
        find.setPromptText(t("find in the log"));
        find.setPrefWidth(190);
        find.setMinWidth(80);
        find.textProperty().addListener((observable, before, now) -> lines.setFilter(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE && !find.getText().isEmpty()) {
                find.clear();
                event.consume();
            }
        });
        live.setGraphic(Parts.dot(MapSigns.GREEN));
        empty.getStyleClass().add("yard-warn");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tools = new HBox(16, tabs, gap, find, live, empty, edit, save, large);
        tools.setAlignment(Pos.CENTER_LEFT);
        tabs.setAlignment(Pos.CENTER_LEFT);
        tabs.setMinWidth(Region.USE_PREF_SIZE);
        day.setHands(source::moment, words -> find.setText(words.equals(find.getText()) ? "" : words));

        Label sign = new Label("$");
        sign.getStyleClass().add("prompt-sign");
        command.getStyleClass().add("kfind");
        command.setPromptText(t("command"));
        command.setOnAction(event -> run());
        HBox.setHgrow(command, Priority.ALWAYS);
        commandRow = new HBox(10, sign, command);
        commandRow.setAlignment(Pos.CENTER_LEFT);

        for (ScrollPane one : List.of(shellScroll, variablesScroll, composeScroll)) {
            one.setMinHeight(0);
        }
        StackPane.setAlignment(none, Pos.TOP_LEFT);
        StackPane.setAlignment(asleep, Pos.TOP_LEFT);
        StackPane.setMargin(none, new Insets(4, 0, 0, 0));
        shown.getChildren().addAll(lines, none, shellScroll, inside, outside, variablesScroll, composeScroll, asleep);
        shown.setMinHeight(0);
        VBox.setVgrow(shown, Priority.ALWAYS);
        pulse.setRunning(false);
        getChildren().addAll(tools, day, cure, pulse, shown, commandRow);
        heightProperty().addListener((observable, before, now) -> drawDay());
        draw();
    }

    private Button tab(String words, Page its) {
        return BoxFoot.word(words, () -> page(its));
    }

    // What it is about

    /**
     * @param box   the container, or null for a stack or for all of them
     * @param stack the stack, empty for a container or for all of them
     * @param file  what is known of the stack, null while it is read
     */
    void about(Yard yard, Box box, String stack, Stack file) {
        boolean other = !java.util.Objects.equals(box == null ? stack : box.id(), this.box == null ? this.stack : this.box.id());
        boolean asleepBefore = this.box != null && this.box.container().state() != ContainerState.RUNNING;
        boolean known = this.file != null;
        this.yard = yard;
        this.box = box;
        this.stack = stack;
        this.file = file;
        if (other) {
            find.clear();
            details = null;
            revealed.clear();
            shellOut.getChildren().clear();
            variableRows.getChildren().clear();
            tabsFor = "";
            if (!possible(page)) {
                page = Page.LOG;
            }
        }
        boolean woke = !other && box != null && asleepBefore && box.container().state() == ContainerState.RUNNING;
        if (other || woke || !known && file != null) {
            page(page);
        } else {
            draw();
        }
    }

    private boolean possible(Page its) {
        return switch (its) {
            case LOG -> true;
            case SHELL, VARIABLES -> box != null;
            case FILES -> box != null || !stack.isEmpty();
            case COMPOSE -> !stack.isEmpty() && composed.equals(stack);
        };
    }

    Page page() {
        return page;
    }

    void page(Page wanted) {
        boolean opens = page != Page.LOG;
        page = possible(wanted) ? wanted : Page.LOG;
        if (opens && page == Page.LOG) {
            source.opened();
        }
        draw();
        hands.turned();
        switch (page) {
            case FILES -> {
                if (box != null && awake() && !box.id().equals(of)) {
                    files("/");
                } else if (box == null && file != null && !file.folder().isEmpty() && !outside.path().startsWith(file.folder())) {
                    outside.show(file.folder(), true);
                }
            }
            case VARIABLES -> readVariables();
            case SHELL -> command.requestFocus();
            default -> { }
        }
    }

    /** A place inside the container. */
    void files(String path) {
        page = Page.FILES;
        of = box == null ? "" : box.id();
        draw();
        hands.turned();
        if (awake()) {
            inside.show(path == null ? "/" : path, true);
        }
    }

    /** A place on the server: a folder, or a file told by its extension. */
    void onServer(String path) {
        page = Page.FILES;
        draw();
        hands.turned();
        outside.show(path, !path.substring(path.lastIndexOf('/') + 1).contains("."));
    }

    private boolean awake() {
        return box != null && box.container().state() == ContainerState.RUNNING;
    }

    // Drawing

    /** The log has something else to show. */
    void drawLog() {
        List<JournalEntry> read = source.lines();
        if (source.whose() != null && read != null) {
            lines.show(source.whose().alone() ? source.whose().name() : "", read);
        } else {
            lines.show("", List.of());
        }
        draw();
    }

    private void draw() {
        drawTabs();
        boolean logs = page == Page.LOG;
        boolean closed = box != null && !awake() && (page == Page.SHELL || page == Page.FILES);
        Parts.show(find, logs);
        Parts.show(live, logs);
        Parts.show(save, logs);
        Parts.show(large, logs);
        Parts.show(edit, page == Page.VARIABLES && !place().isEmpty());
        long size = box == null ? 0 : yard.around().logs().getOrDefault(box.id(), 0L);
        empty.setText(t("empty {0}", BoxWords.size(size)));
        Parts.show(empty, logs && size > 1_000_000);
        live.getGraphic().setVisible(source.live());
        live.getGraphic().setManaged(source.live());
        live.getStyleClass().removeAll("yard-live");
        if (source.live()) {
            live.getStyleClass().add("yard-live");
        }
        Parts.show(day, logs && source.counts());
        drawDay();
        Parts.show(lines, logs);
        Parts.show(shellScroll, page == Page.SHELL && !closed);
        Parts.show(commandRow, page == Page.SHELL && !closed);
        Parts.show(inside, page == Page.FILES && box != null && !closed);
        Parts.show(outside, page == Page.FILES && box == null);
        Parts.show(variablesScroll, page == Page.VARIABLES);
        Parts.show(composeScroll, page == Page.COMPOSE);
        Parts.show(asleep, closed);
        if (closed) {
            drawAsleep();
        }
        if (logs && source.lost() != null) {
            cure.unread(source.lost(), () -> source.read(false));
        } else {
            cure.clear();
        }
        boolean waits = logs && source.reading() && (source.lines() == null || source.moment() != null);
        pulse.setText(t("reading"));
        pulse.setRunning(waits);
        Parts.show(pulse, waits);
        String words = !logs || source.lines() == null || !source.lines().isEmpty() ? "" : source.refused().isEmpty()
                ? source.whose() != null && source.whose().names().isEmpty() ? t("no container") : t("nothing written") : source.refused();
        none.setText(words);
        Parts.show(none, !words.isEmpty() && !waits);
    }

    private void drawDay() {
        if (page == Page.LOG) {
            day.show(source, yard.at().equals(Instant.EPOCH) ? Instant.now() : yard.at(), getHeight() < LOW);
        }
    }

    /** Of all of them together, each has its own way in; one container or a stack has its pages. */
    private void drawTabs() {
        List<Box> each = box == null && stack.isEmpty() ? yard.boxes() : List.of();
        String now = page + "|" + (box == null ? stack : box.id()) + "|" + composed + "|" + String.join(",", each.stream().map(Box::name).toList());
        if (now.equals(tabsFor)) {
            return;
        }
        tabsFor = now;
        List<Button> its = new ArrayList<>();
        if (box == null && stack.isEmpty()) {
            Button all = BoxFoot.word(t("all"), () -> page(Page.LOG));
            Parts.lit(all, true);
            its.add(all);
            int letters = each.stream().mapToInt(one -> one.called().length() + 2).sum();
            if (letters < 48) {
                each.forEach(one -> its.add(BoxFoot.word(one.called(), () -> hands.open(one))));
            }
        } else {
            its.add(log);
            if (box != null) {
                its.add(shell);
            }
            its.add(files);
            if (box != null) {
                its.add(variables);
            }
            if (possible(Page.COMPOSE)) {
                its.add(compose);
            }
            Parts.lit(log, page == Page.LOG);
            Parts.lit(shell, page == Page.SHELL);
            Parts.lit(files, page == Page.FILES);
            Parts.lit(variables, page == Page.VARIABLES);
            Parts.lit(compose, page == Page.COMPOSE);
        }
        tabs.getChildren().setAll(its);
    }

    /** A shell and files need it to run: what it is doing instead, and what starts it. */
    private void drawAsleep() {
        asleep.getChildren().setAll(Parts.muted(DockerWords.state(box.container().state())));
        if (box.container().state().canStart()) {
            Box its = box;
            Button start = BoxFoot.word(t("start"), () -> hands.start(its));
            ActionPreview.on(start, () -> BoxFoot.scene(ActionPreview.Verb.START, its));
            asleep.getChildren().add(start);
        }
    }

    // The log

    private void flipLive() {
        source.live(!source.live());
    }

    private void askEmpty() {
        if (box != null) {
            hands.emptyLog(box);
        }
    }

    // Its variables

    /** The file its variables are written in, empty when none is known. */
    private String place() {
        return box == null || box.facts().place().files().isEmpty() ? "" : box.facts().place().files().get(0);
    }

    private void editFile() {
        hands.edit(place());
    }

    private void readVariables() {
        if (docker == null || box == null) {
            return;
        }
        String id = box.id();
        if (details == null) {
            Pulse waits = Pulse.waiting(t("reading"));
            variableRows.getChildren().setAll(waits);
        }
        worker.execute(() -> {
            ContainerDetails read = null;
            String why = "";
            try {
                read = docker.inspect(id);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading one container failed", e);
                why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
            ContainerDetails answer = read;
            String trouble = why;
            Platform.runLater(() -> {
                if (box != null && box.id().equals(id)) {
                    showVariables(answer, trouble);
                }
            });
        });
    }

    private void showVariables(ContainerDetails read, String trouble) {
        details = read;
        variableRows.getChildren().clear();
        if (read == null) {
            variableRows.getChildren().add(Parts.muted(t("{0}: {1}", t("not read"), trouble)));
            return;
        }
        if (!read.command().isBlank()) {
            variableRows.getChildren().add(fact(t("command"), read.command(), BoxWords.masked(read.command())));
        }
        String user = read.inside().user().isBlank() ? "root" : read.inside().user();
        variableRows.getChildren().add(fact(t("user"), user, user));
        if (read.env().isEmpty()) {
            variableRows.getChildren().add(Parts.muted(t("no variable")));
        }
        for (EnvVar one : read.env()) {
            variableRows.getChildren().add(variable(one));
        }
    }

    /** How it was started, with what should not be read over a shoulder behind the same word as in a variable. */
    private HBox fact(String name, String said, String masked) {
        Label key = new Label(name);
        key.getStyleClass().addAll("env-key", "env-fact");
        return row(key, name, said.equals(masked), () -> said, () -> masked);
    }

    private HBox variable(EnvVar var) {
        Label key = new Label(var.key());
        key.getStyleClass().add("env-key");
        return row(key, var.key(), !var.sensitive(), var::value, var::masked);
    }

    private HBox row(Label key, String name, boolean plain, Supplier<String> whole, Supplier<String> masked) {
        Supplier<String> said = () -> plain || revealed.contains(name) ? whole.get() : masked.get();
        key.setMinWidth(Region.USE_PREF_SIZE);
        Label value = new Label(said.get());
        value.getStyleClass().add("env-value");
        value.setWrapText(true);
        value.setMinHeight(Region.USE_PREF_SIZE);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        HBox row = new HBox(8, key, value);
        row.setAlignment(Pos.TOP_LEFT);
        if (!plain) {
            Button eye = BoxFoot.word(revealed.contains(name) ? t("hide") : t("show"), () -> { });
            eye.setOnAction(event -> {
                if (!revealed.add(name)) {
                    revealed.remove(name);
                }
                value.setText(said.get());
                eye.setText(revealed.contains(name) ? t("hide") : t("show"));
            });
            row.getChildren().add(eye);
        }
        return row;
    }

    // A command inside it

    private void run() {
        String asked = command.getText().strip();
        if (asked.isEmpty() || box == null || docker == null) {
            return;
        }
        Box its = box;
        command.clear();
        put(shellOut, shellScroll, CLOCK.format(Instant.now()) + "  " + its.name() + " $ " + asked, "prompt-command");
        command.setDisable(true);
        hands.busy(+1, its.name() + " $ " + asked);
        worker.execute(() -> {
            CommandEntry entry = docker.exec(its.id(), asked);
            Platform.runLater(() -> {
                hands.busy(-1, null);
                command.setDisable(false);
                if (box == null || !box.id().equals(its.id())) {
                    return;
                }
                if (!entry.output().isEmpty()) {
                    put(shellOut, shellScroll, entry.output().stripTrailing(), "prompt-output");
                }
                if (!entry.error().isBlank()) {
                    put(shellOut, shellScroll, entry.error().stripTrailing(), "prompt-error");
                }
                put(shellOut, shellScroll, t("code {0}", entry.exitCode()) + "  ·  " + entry.duration().toMillis() + " ms", "prompt-meta");
                command.requestFocus();
            });
        });
    }

    private static void put(VBox out, ScrollPane scroll, String line, String style) {
        Label block = new Label(line);
        block.getStyleClass().add(style);
        block.setWrapText(true);
        block.setMnemonicParsing(false);
        block.setMinHeight(Region.USE_PREF_SIZE);
        out.getChildren().add(block);
        while (out.getChildren().size() > KEPT) {
            out.getChildren().remove(0);
        }
        Platform.runLater(() -> {
            scroll.layout();
            scroll.setVvalue(1);
        });
    }

    // Compose

    /** Something begins to be done to a stack: what Compose prints is told from here on. */
    void composing(String its, String first) {
        composed = its;
        composeOut.getChildren().clear();
        put(composeOut, composeScroll, CLOCK.format(Instant.now()) + "  " + first, "prompt-command");
        if (its.equals(stack)) {
            page(Page.COMPOSE);
        }
    }

    void composeLine(String line, boolean wrong) {
        put(composeOut, composeScroll, line, wrong ? "prompt-error" : "prompt-output");
    }

    // Files

    private PathPeek.Source insideSource() {
        return new PathPeek.Source() {
            @Override
            public void list(String path, Consumer<DirectoryListing> done) {
                Box its = box;
                if (docker == null || its == null) {
                    if (previewListing != null) {
                        done.accept(previewListing);
                    }
                    return;
                }
                worker.execute(() -> {
                    ContainerFiles.Listing read = docker.browse(its.id(), path);
                    Platform.runLater(() -> {
                        if (read.failed() && !path.equals("/") && !read.problem().contains("no shell")) {
                            // What is mounted may be a file rather than a folder.
                            inside.show(path, false);
                        } else {
                            done.accept(read.failed() ? DirectoryListing.failed(path, why(read.problem()))
                                    : new DirectoryListing(path, read.entries(), read.truncated(), ""));
                        }
                    });
                });
            }

            @Override
            public void read(String path, Consumer<String> done) {
                Box its = box;
                if (docker == null || its == null) {
                    return;
                }
                worker.execute(() -> {
                    ContainerFiles.FileRead read = docker.readInContainer(its.id(), path);
                    Platform.runLater(() -> done.accept(read.failed() ? "!" + why(read.problem()) : read.text().indexOf('\0') >= 0 ? "@@binary"
                            : read.text().length() > LARGEST ? read.text().substring(0, LARGEST) : read.text()));
                });
            }
        };
    }

    /** What went wrong inside a container, as a state. */
    private static String why(String problem) {
        return problem.contains("no shell") ? t("no shell in this image") : problem.contains("cannot be opened") || problem.contains("cannot be read")
                ? t("closed") : Parts.lower(problem);
    }

    /** The files of the server itself, for the folder of a stack. */
    private PathPeek.Source outsideSource() {
        return new PathPeek.Source() {
            @Override
            public void list(String path, Consumer<DirectoryListing> done) {
                if (docker != null) {
                    worker.execute(() -> {
                        DirectoryListing read = docker.listOnServer(path);
                        Platform.runLater(() -> done.accept(read));
                    });
                }
            }

            @Override
            public void read(String path, Consumer<String> done) {
                if (docker != null) {
                    worker.execute(() -> {
                        String read;
                        try {
                            read = docker.peekOnServer(path);
                        } catch (IllegalArgumentException refused) {
                            read = "!" + refused.getMessage();
                        }
                        String text = read;
                        Platform.runLater(() -> done.accept(text));
                    });
                }
            }
        };
    }

    /** Whether a key was meant for a field of it. */
    boolean typing(Node target) {
        return target == command || target == find;
    }

    // Previews

    void variablesForPreview(ContainerDetails read) {
        page = Page.VARIABLES;
        draw();
        showVariables(read, "");
    }

    void filesForPreview(String path, DirectoryListing listing) {
        previewListing = listing;
        files(path);
    }
}
