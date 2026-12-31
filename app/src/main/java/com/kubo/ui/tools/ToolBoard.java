package com.kubo.ui.tools;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.model.packages.Forecast;
import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;
import com.kubo.model.tools.HelpersReport.Reason;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.tools.HelperService;
import com.kubo.ui.InstallReadout;
import com.kubo.ui.RootButton;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.Waiting;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.ui.drawn.Pair;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

import static com.kubo.i18n.Words.t;

/**
 * The programs Kubo works with, laid over the screen that asked for them: which are here, which would be of use and why, and what each
 * one takes before it is installed. Several go together in one install, on one click.
 */
public final class ToolBoard extends StackPane {

    /** What the board needs of the rest of Kubo. */
    public interface Ways {
        void open(String screen);

        void reveal(String path);

        /** Something was installed, and the board is closed: the screen under it may show more. */
        void changed();
    }

    private static final double WIDE = 1345;
    private static final double TALL = 716;

    private final HelperService service;
    private final Executor worker;
    private final Ways ways;
    private final String from;
    private final Runnable onClose;
    private final ToolMap map = new ToolMap(this::pick, this::tick);
    private final ToolSide side = new ToolSide(new SideHands());
    private final Button back = Tile.back(this::goBack);
    private final Tile beside = new Tile("", side).accent("tile-amber").before(back);
    private final VBox foot = new VBox(9);
    private final Tile under = new Tile("", foot);
    private final Pair pair;
    private final Waiting waiting = new Waiting();

    private HelpersReport report;
    private Helper picked;
    private final Set<Helper> ticked = new LinkedHashSet<>();
    private BoardState.Price price;
    private List<Helper> busy = List.of();
    private final List<Helper> added = new ArrayList<>();
    private Region layer;
    private boolean closed;

    /** @param from the screen under it; @param service null in the previews */
    ToolBoard(HelperService service, Executor worker, String from, Ways ways, Runnable onClose) {
        this.service = service;
        this.worker = worker;
        this.from = from;
        this.ways = ways;
        this.onClose = onClose;
        Button cross = Tile.way("\u00d7", this::close);
        cross.getStyleClass().add("tool-close");
        Tile large = new Tile(t("tools"), map).accent("tile-cyan");
        beside.corner(cross);
        pair = new Pair(large, beside, under);
        map.setOnBlank(this::goBack);
        side.setOnBlank(() -> { });
        getStyleClass().add("tool-board");
        setMinSize(0, 0);
        setPrefSize(WIDE, TALL);
        setMaxSize(WIDE, TALL);
        getChildren().addAll(pair, waiting);
        foot(null);
        draw();
        addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && layer == null) {
                event.consume();
                if (!goBack()) {
                    close();
                }
            }
        });
        setFocusTraversable(true);
        Platform.runLater(this::requestFocus);
    }

    /**
     * Opens the board over a screen.
     *
     * @param from    the key of that screen: its programs come first
     * @param show    puts a card over the screen, {@code hide} takes it away
     * @param changed something was installed: that screen reads again
     */
    public static ToolBoard open(ServerConnection connection, CommandService commands, RootSession root, String from, Consumer<Region> show,
                                 Runnable hide, Runnable changed) {
        Executor worker = task -> Thread.ofVirtual().name("kubo-tools").start(task);
        ToolBoard board = new ToolBoard(new HelperService(connection, commands, root), worker, from, new Ways() {
            @Override
            public void open(String screen) {
                Server server = Servers.of(connection);
                if (server != null) {
                    server.openScreen(screen);
                }
            }

            @Override
            public void reveal(String path) {
                com.kubo.ui.files.FilesWindow.reveal(connection, commands, root, path, false);
            }

            @Override
            public void changed() {
                changed.run();
            }
        }, hide);
        show.accept(board);
        board.read();
        return board;
    }

    /** The one that is looked at from the start: a screen that lacks it asked for it. */
    public ToolBoard on(Helper helper) {
        picked = helper;
        return this;
    }

    // Reading

    private void read() {
        Runnable done = waiting.over(t("reading"), t("tools"), null);
        worker.execute(() -> {
            try {
                HelpersReport read = service.read();
                Platform.runLater(() -> {
                    done.run();
                    show(read);
                });
            } catch (RuntimeException failed) {
                Platform.runLater(() -> {
                    done.run();
                    side.trouble(why(failed));
                });
            }
        });
    }

    private static String why(RuntimeException failed) {
        return failed.getMessage() == null ? failed.getClass().getSimpleName() : failed.getMessage();
    }

    void show(HelpersReport report) {
        this.report = report;
        ticked.removeIf(helper -> !report.offered(helper));
        price();
    }

    private BoardState state() {
        return new BoardState(report, from, picked, List.copyOf(ticked), price, busy, added);
    }

    private void draw() {
        back.setVisible(picked != null || !ticked.isEmpty());
        back.setManaged(back.isVisible());
        beside.setTitle(picked != null || !ticked.isEmpty() || report == null ? "" : t("on this server"));
        if (report == null) {
            return;
        }
        BoardState state = state();
        map.show(state);
        side.show(state);
    }

    // Choosing

    private void pick(Helper helper) {
        picked = picked == helper ? null : helper;
        price();
    }

    private void tick(Helper helper) {
        if (!busy.isEmpty()) {
            return;
        }
        if (!ticked.remove(helper)) {
            ticked.add(helper);
        }
        price();
    }

    /** Lets go of the one that is picked, then of those that are ticked. @return false when there is nothing to let go of */
    private boolean goBack() {
        if (picked != null) {
            picked = null;
        } else if (!ticked.isEmpty() && busy.isEmpty()) {
            ticked.clear();
        } else {
            return false;
        }
        price();
        return true;
    }

    /** Asks what the chosen ones take, unless it is known, and draws all of it. */
    private void price() {
        if (report == null) {
            return;
        }
        List<Helper> chosen = state().chosen();
        if (chosen.isEmpty()) {
            price = null;
        } else if (price == null || !price.of().equals(chosen)) {
            BoardState.Price asked = new BoardState.Price(chosen, null, "");
            price = asked;
            HelpersReport now = report;
            if (service != null) {
                worker.execute(() -> {
                    Optional<Forecast> told;
                    String problem = "";
                    try {
                        told = service.forecast(chosen, now);
                    } catch (RuntimeException failed) {
                        told = Optional.empty();
                        problem = why(failed);
                    }
                    BoardState.Price its = told.isEmpty() && problem.isEmpty() ? null : new BoardState.Price(chosen, told.orElse(null), problem);
                    Platform.runLater(() -> {
                        if (price == asked) {
                            price = its == null ? new BoardState.Price(chosen, null, t("only apt says it before")) : its;
                            told();
                        }
                    });
                });
            }
        }
        told();
    }

    private void told() {
        draw();
        if (busy.isEmpty()) {
            chosen(state().chosen());
        }
    }

    // Installing

    /** What the chosen ones take, and the button that installs them. */
    private void chosen(List<Helper> chosen) {
        if (chosen.isEmpty()) {
            foot(null);
            return;
        }
        Forecast forecast = price == null ? null : price.forecast();
        Label takes = Sheet.words("");
        if (forecast == null) {
            boolean asking = price != null && price.problem().isEmpty();
            takes.setText(asking ? t("asking what it takes") : price == null ? "" : price.problem());
            Sheet.tone(takes, "quiet");
        } else if (forecast.refused()) {
            // Lists that were never read know no package at all: they are read before it is installed.
            boolean unread = report.lists() == 0;
            boolean refused = !unread;
            takes.setText(unread ? t("apt reads its lists first") : forecast.problem());
            Sheet.tone(takes, unread ? "warn" : "bad");
            if (refused) {
                foot(t("apt refuses"), takes, Sheet.link(t("read its lists again"), () -> asRoot(this::refresh)));
                return;
            }
        } else {
            takes.setText(cost(forecast));
        }
        RootSession root = service == null ? null : service.root();
        boolean possible = service == null || root != null && root.isPossible();
        Button install = new Button(chosen.size() == 1 ? t("install {0}", chosen.getFirst().title()) : t("install all {0}", chosen.size()));
        install.getStyleClass().addAll("kprimary", "bench-apply");
        install.setMnemonicParsing(false);
        install.setMinWidth(Region.USE_PREF_SIZE);
        install.setDisable(!possible);
        install.setOnAction(event -> asRoot(() -> install(chosen)));
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label root0 = Sheet.quiet(!possible ? root == null || root.unavailableReason().isEmpty() ? t("no root here") : root.unavailableReason()
                : root != null && root.isElevated() || service == null ? "" : t("as root"));
        HBox line = new HBox(12, root0, gap, install);
        line.setAlignment(Pos.CENTER_LEFT);
        Sheet.show(takes, !takes.getText().isEmpty());
        // Beside another one that is looked at, the button says which ones it is about.
        Label whose = Sheet.words(chosen.stream().map(Helper::title).collect(java.util.stream.Collectors.joining(", ")));
        Sheet.show(whose, picked != null && !chosen.contains(picked));
        foot(t("before installing"), whose, takes, line);
    }

    private String cost(Forecast forecast) {
        List<String> said = new ArrayList<>();
        int many = forecast.coming().size() + forecast.newer().size();
        if (forecast.cost().fetch() > 0) {
            said.add(t("{0} to download", Format.bytes(forecast.cost().fetch())));
        }
        if (forecast.cost().disk() > 0) {
            said.add(t("{0} on the disk", Format.bytes(forecast.cost().disk())));
        }
        said.add(many == 1 ? t("1 package") : t("{0} packages", many));
        if (forecast.cost().disk() > 0 && report.free() >= 0 && forecast.cost().disk() + forecast.cost().fetch() > report.free()) {
            said.add(t("only {0} left", Format.bytes(report.free())));
        }
        // Each of them whole on its line.
        return String.join("  \u00b7  ", said.stream().map(one -> one.replace(' ', '\u00a0')).toList());
    }

    /** The sources are asked again what they have, then what the chosen ones take. */
    private void refresh() {
        Runnable done = waiting.over(t("reading"), "apt-get update", null);
        worker.execute(() -> {
            HelpersReport read = null;
            String trouble = "";
            try {
                CommandEntry entry = service.refresh();
                trouble = entry.success() ? "" : last(entry);
                read = service.read();
            } catch (RuntimeException failed) {
                trouble = why(failed);
            }
            HelpersReport its = read;
            String said = trouble;
            Platform.runLater(() -> {
                done.run();
                price = null;
                if (its != null) {
                    show(its);
                }
                if (!said.isEmpty()) {
                    Label why = Sheet.words(said);
                    Sheet.tone(why, "bad");
                    foot(t("not read"), why, Sheet.link(t("try again"), () -> asRoot(this::refresh)));
                }
            });
        });
    }

    private void foot(String title, Node... nodes) {
        boolean shown = title != null;
        under.setTitle(shown ? title : "");
        under.setVisible(shown);
        under.setManaged(shown);
        // The name of a frame is red unless told otherwise.
        under.getStyleClass().remove("tile-green");
        if (shown && !List.of(t("apt refuses"), t("not read"), t("not installed"), t("here, and it ended badly")).contains(title)) {
            under.accent("tile-green");
        }
        foot.getChildren().setAll(nodes);
        pair.requestLayout();
    }

    /** Goes on once root is there, asking for the password over the board when one is needed. */
    private void asRoot(Runnable then) {
        RootSession root = service == null ? null : service.root();
        if (root == null) {
            return;
        }
        if (!root.isElevated() && !root.needsPassword()) {
            root.refresh();
        }
        if (root.isElevated()) {
            then.run();
            return;
        }
        over(new SudoPrompt(root.privilege(), RootButton.verifyWith(worker, service::verify), () -> {
            root.refresh();
            over(null);
            then.run();
        }, () -> over(null)));
    }

    private void over(Region card) {
        getChildren().remove(layer);
        layer = null;
        if (card != null) {
            Region scrim = new Region();
            scrim.getStyleClass().add("picker-scrim");
            layer = new StackPane(scrim, card);
            getChildren().add(layer);
        } else {
            requestFocus();
        }
    }

    private void install(List<Helper> chosen) {
        if (!busy.isEmpty()) {
            return;
        }
        busy = List.copyOf(chosen);
        InstallReadout readout = readout(chosen);
        readout.start();
        draw();
        HelpersReport now = report;
        worker.execute(() -> {
            String trouble;
            HelpersReport after = null;
            try {
                CommandEntry entry = service.install(chosen, now, line -> Platform.runLater(() -> readout.accept(line)));
                trouble = entry.success() ? "" : entry.ran() ? last(entry) : t("no answer");
                after = service.read();
            } catch (RuntimeException failed) {
                trouble = why(failed);
            }
            String said = trouble;
            HelpersReport read = after;
            Platform.runLater(() -> over(chosen, readout, read, said));
        });
    }

    private InstallReadout readout(List<Helper> chosen) {
        InstallReadout readout = new InstallReadout(chosen.size() == 1 ? chosen.getFirst().title() : t("{0} tools", chosen.size()),
                report.manager().binary());
        foot(t("installing"), readout);
        return readout;
    }

    /** What the server has now is read again: that, and not that the command ended well, says whether they are here. */
    private void over(List<Helper> chosen, InstallReadout readout, HelpersReport read, String trouble) {
        busy = List.of();
        price = null;
        if (read != null) {
            report = read;
        }
        List<Helper> came = read == null ? List.of() : chosen.stream().filter(read::has).toList();
        came.stream().filter(helper -> !added.contains(helper)).forEach(added::add);
        came.forEach(ticked::remove);
        boolean whole = came.size() == chosen.size();
        readout.finish(whole && trouble.isEmpty());
        if (closed) {
            if (!came.isEmpty()) {
                ways.changed();
            }
            return;
        }
        if (whole && trouble.isEmpty()) {
            if (picked != null && chosen.size() > 1) {
                picked = null;
            }
            price();
            return;
        }
        draw();
        Label why = Sheet.words(trouble.isEmpty() ? t("it is still missing") : trouble);
        Sheet.tone(why, "bad");
        // What was printed just above says it already.
        Sheet.show(why, trouble.isEmpty() || !readout.printed(trouble));
        Button again = Sheet.link(t("try again"), this::price);
        foot(whole ? t("here, and it ended badly") : t("not installed"), readout, why, again);
    }

    /** What went wrong, in the words of the package manager. */
    private static String last(CommandEntry entry) {
        String all = entry.error().isBlank() ? entry.output() : entry.error();
        List<String> lines = all.lines().map(String::strip).filter(line -> !line.isEmpty()).toList();
        List<String> errors = lines.stream().filter(line -> line.startsWith("E: ") || line.toLowerCase(java.util.Locale.ROOT).startsWith("error"))
                .map(line -> line.replaceFirst("^E: ", "")).distinct().limit(3).toList();
        return !errors.isEmpty() ? String.join("\n", errors) : lines.isEmpty() ? t("exit {0}", entry.exitCode()) : lines.getLast();
    }

    private void close() {
        if (closed) {
            return;
        }
        closed = true;
        onClose.run();
        if (!added.isEmpty()) {
            ways.changed();
        }
    }

    private final class SideHands implements ToolSide.Hands {
        @Override
        public void pick(Helper helper) {
            ToolBoard.this.pick(helper);
        }

        @Override
        public void tick(Helper helper) {
            ToolBoard.this.tick(helper);
        }

        @Override
        public void tickAll() {
            if (busy.isEmpty()) {
                report.reasons().stream().map(Reason::helper).filter(report::offered).forEach(ticked::add);
                price();
            }
        }

        @Override
        public void open(String screen) {
            if (screen.equals(from)) {
                close();
            } else {
                ways.open(screen);
            }
        }

        @Override
        public void reveal(String path) {
            ways.reveal(path);
        }

        @Override
        public void copy(String command) {
            ClipboardContent content = new ClipboardContent();
            content.putString(command);
            Clipboard.getSystemClipboard().setContent(content);
        }

        @Override
        public void again() {
            read();
        }
    }

    // Only for the previews

    void forPreview(HelpersReport report, Helper picked, List<Helper> ticked, Forecast forecast) {
        this.picked = picked;
        this.ticked.clear();
        this.ticked.addAll(ticked);
        this.report = report;
        this.price = new BoardState.Price(state().chosen(), forecast, "");
        told();
    }

    void installingForPreview(List<String> printed) {
        busy = state().chosen();
        InstallReadout readout = readout(busy);
        readout.showForPreview(printed, false, false);
        draw();
    }

    void addedForPreview(List<Helper> helpers) {
        added.addAll(helpers);
        draw();
    }
}
