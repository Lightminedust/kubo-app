package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.Pace;
import com.kubo.conf.LineDiff;
import com.kubo.connection.ServerConnection;
import com.kubo.files.FileBrowser;
import com.kubo.i18n.Words;
import com.kubo.model.files.FileText;
import com.kubo.model.packages.AptProgress;
import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.Changelog;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Habits;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageBook.Stale;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.ServiceRisk;
import com.kubo.model.packages.SourceDraft;
import com.kubo.model.packages.Support;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Trust.Trouble;
import com.kubo.model.packages.Update;
import com.kubo.model.packages.Uses;
import com.kubo.model.packages.Vendors;
import com.kubo.model.packages.Vendors.Vendor;
import com.kubo.packages.HomeKeeper;
import com.kubo.packages.PackageReading.Found;
import com.kubo.packages.PackageService;
import com.kubo.packages.PackageService.Ended;
import com.kubo.packages.PackageService.Refused;
import com.kubo.packages.PackageService.Watcher;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Attentive;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.CureBar;
import com.kubo.ui.Glyph;
import com.kubo.ui.Journal;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LogLines;
import com.kubo.ui.Missed;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import com.kubo.ui.RootButton;
import com.kubo.ui.RootWatch;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.Steady;
import com.kubo.ui.Tile;
import com.kubo.ui.docker.SudoPrompt;
import com.kubo.ui.gemmie.Gemmie;
import com.kubo.ui.packages.PackagePicture.Detail;
import com.kubo.ui.packages.PackagePicture.Working;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Subject;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The packages of a server: all of them on the left, what something is to be done about first, and on the right the one that is
 * picked, with where it comes from, what it touches and what happened to it. The same place shows what apt did day after day,
 * and whom everything comes from.
 *
 * <p>What apt does goes on without Kubo: it is followed while somebody looks, and found again later. Changing needs root. What
 * others feel is asked first, with what it would do; what cannot be undone asks for a word.
 */
public final class PackagesScope extends StackPane {

    private enum Mode {
        /** The one that is picked in the list. */
        ONE, HISTORY, SOURCES
    }

    private static final System.Logger LOG = System.getLogger(PackagesScope.class.getName());
    /** What the frame of a tile takes of its width. */
    private static final double FRAME = 42;
    /** How often it is asked whether somebody changed something, which costs the server next to nothing. */
    private static final Duration EVERY = Duration.seconds(60);
    /** What apt writes is drawn this often, however fast it writes. */
    private static final Duration DRAWN = Duration.millis(150);
    private static final Duration TYPED = Duration.millis(350);
    /** Somebody who goes down the list with a key asks for the last one only. */
    private static final Duration PASSING = Duration.millis(140);
    /** The end of the system is said in colour from this many days before it. */
    private static final int SOON = 120;

    /** Null in the previews. */
    private final PackageService service;
    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession root;
    private final FileBrowser browser;
    private final ServerConsole console;
    private final ExecutorService worker = alone("kubo-packages");
    private final ExecutorService looker = alone("kubo-packages-look");
    private final ExecutorService follower = alone("kubo-packages-work");
    private final Timeline poll = new Timeline(new KeyFrame(EVERY, event -> tick()));
    private final Timeline drawing = new Timeline(new KeyFrame(DRAWN, event -> drain()));
    private final PauseTransition typing = new PauseTransition(TYPED);
    private final PauseTransition passing = new PauseTransition(PASSING);
    private final Pace pace = Attentive.pace(this);

    private final PackagesList list = new PackagesList();
    private final PackagePicture picture = new PackagePicture();
    private final PackageHistory history = new PackageHistory();
    private final SourcesPicture places = new SourcesPicture();
    private final LogLines written = new LogLines(4000);
    /** The first reading, as the journal of what is being asked. */
    private final Journal journal = new Journal(PackagesScope::words);
    private Runnable stopJournal = () -> { };

    /** The programs of the computer Kubo runs on, null where the packages of a Linux are read. */
    private final HomePrograms home;
    private final TextField find = new TextField();
    private final Label tally = new Label();
    /** Until when the system is corrected: its own colour when that is over. */
    private final Label until = new Label();
    private final Button historyButton = action(t("history"), event -> turn(Mode.HISTORY));
    private final Button sourcesButton = action(t("sources"), event -> turn(Mode.SOURCES));
    private final Button logButton = action(t("commands"), event -> toggleConsole(false));
    private final Button shellButton = action(t("shell"), event -> toggleConsole(true));
    private final HBox line = new HBox(16);
    private final CureBar bar = new CureBar();
    private final StackPane view = new StackPane(picture, history, places);
    private final Tiles tiles = new Tiles();
    private final StackPane body = new StackPane();
    private Tile listTile;
    private Tile oneTile;
    private Tile writtenTile;
    private Tile consoleTile;

    private PackageBook book = PackageBook.EMPTY;
    private Mode mode = Mode.ONE;
    private Pick chosen;
    /** Somebody picked it: what a reading finds worse later does not take its place. */
    private boolean picked;
    /** What to pick once a reading has it. */
    private Pick wished;
    /** What another screen sent somebody here for, until a reading says whether it is there. */
    private String sent;
    private Detail detail = Detail.NONE;
    /** What was read of each since the last reading. */
    private final Map<Pick, Detail> details = new HashMap<>();
    private Trust trust;
    private String trustTrouble = "";
    private boolean trusting;
    private AptSource place;
    /** The address of a source that was just added, to pick it once it is read. */
    private String placed;

    /** What is at work, or what was last; null for nothing. */
    private Working working;
    /** What was picked before that. */
    private Pick before;
    /** What comes after what is at work, once it went well. */
    private Runnable afterwards;
    private final Queue<String> heard = new ConcurrentLinkedQueue<>();
    private volatile boolean away;

    /** What is being done, null when nothing is. */
    private String doing;
    private String told;
    private boolean toldWell;
    private boolean everRead;
    /** Why the last reading failed, what is on screen being older; null once one succeeds. */
    private String lost;
    private boolean reading;
    /** Something changed while it was being read: what comes back may not have it yet. */
    private boolean readingOld;
    /** How the files of dpkg and apt were when they were last read. */
    private String stamp = "";
    private boolean closed;
    private boolean forcedForPreview;
    private String who = "you@server";
    private StackPane overlay;
    private StackPane topOverlay;

    /** @param service null for the previews */
    public PackagesScope(PackageService service, ServerConnection connection, CommandService commands, RootSession root) {
        this.service = service;
        this.connection = connection;
        this.commands = commands;
        this.root = root;
        browser = connection == null ? null : new FileBrowser(connection, commands);
        if (browser != null) {
            browser.setRootSession(root);
            who = connection.target().username() + "@" + connection.target().host();
        }
        console = new ServerConsole(connection, commands, root, "PACKAGES", Origin.PACKAGES, Set.of());
        HomeKeeper keeper = connection != null && connection.here() ? HomeKeeper.ofThisComputer() : null;
        home = keeper == null ? null : new HomePrograms(keeper, connection, commands, worker, looker, pace, () -> {
            if (!everRead) {
                everRead = true;
                journal.finish(Words.context("journal", "read"), null);
            }
        }, card -> {
            hideOverlay();
            if (card != null) {
                showOverlay(card);
            }
        });
        getStyleClass().add("scope-view");
        stopJournal = journal.follow(commands, Origin.PACKAGES);
        list.setOnSelect(this::choose);
        typing.setOnFinished(event -> search());
        passing.setOnFinished(event -> look());
        for (Timeline each : List.of(poll, drawing)) {
            each.setCycleCount(Timeline.INDEFINITE);
        }

        BorderPane layout = new BorderPane(body);
        layout.setTop(buildRow());
        getChildren().add(layout);
        body.getChildren().setAll(buildBody(), journal);
        body.setMinHeight(0);
        tiles.setVisible(false);
        draw();
    }

    private static ExecutorService alone(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        journal.start(t("reading"), who);
        RootWatch.attach(this, this::readAgain);
        refresh();
        poll.play();
    }

    /** It is in front again: what changed since is read now rather than at the next tick. */
    public void resume() {
        tick();
    }

    /**
     * Shows something of it, at once or as soon as it is read.
     *
     * @param what "half", "updates", "restart", "sources", "history", or "package:" and its name
     */
    public void go(String what) {
        if (what.equals("sources") || what.equals("history")) {
            Mode to = what.equals("sources") ? Mode.SOURCES : Mode.HISTORY;
            if (mode != to) {
                turn(to);
            }
            return;
        }
        sent = what;
        Pick there = everRead ? named(what) : null;
        if (there != null) {
            sent = null;
            choose(there);
        }
    }

    /** What these words are about, null when there is nothing of it. */
    private Pick named(String what) {
        if (what.startsWith("package:")) {
            Pick pack = new Pick(Subject.PACK, what.substring(8));
            return there(pack) ? pack : null;
        }
        return switch (what) {
            case "half" -> book.half().isEmpty() ? there(new Pick(Subject.HALF)) ? new Pick(Subject.HALF) : null
                    : new Pick(Subject.HALF, book.half().get(0).name());
            case "updates" -> book.updates().isEmpty() ? null : book.updates().size() > 1 ? new Pick(Subject.ALL)
                    : new Pick(Subject.UPDATE, book.updates().get(0).name());
            case "restart" -> book.serverWaits() ? new Pick(Subject.SERVER) : book.stale().isEmpty() ? null
                    : new Pick(Subject.SERVICE, book.stale().get(0).unit());
            default -> null;
        };
    }

    /** What is at work goes on there: only this screen stops looking. */
    public void shutdown() {
        closed = true;
        poll.stop();
        drawing.stop();
        typing.stop();
        passing.stop();
        stopJournal.run();
        console.shutdown();
        worker.shutdownNow();
        looker.shutdownNow();
        follower.shutdownNow();
    }

    // Building

    private HBox buildRow() {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        until.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, action(t("re-read"), event -> readAgain()), historyButton, sourcesButton, logButton, shellButton, gap,
                new HBox(tally, until));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    private Region buildBody() {
        find.getStyleClass().add("find-field");
        find.setPromptText(t("find or install a package"));
        find.textProperty().addListener((observable, was, now) -> sought(now));
        find.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                find.clear();
                list.requestFocus();
                event.consume();
            } else if (event.getCode() == KeyCode.DOWN || event.getCode() == KeyCode.ENTER) {
                if (!list.has(chosen) && list.first() != null) {
                    choose(list.first());
                }
                list.requestFocus();
            }
        });
        list.setMinSize(0, 0);
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox packages = new VBox(12, find, list);
        packages.setMinHeight(0);
        listTile = new Tile(t("packages"), packages).accent("tile-cyan");

        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(26);
        for (Region each : List.of(picture, history, places, view)) {
            each.setMinSize(0, 0);
        }
        VBox.setVgrow(view, Priority.ALWAYS);
        VBox.setMargin(view, new Insets(12, 0, 0, 0));
        VBox column = new VBox(4, line, bar, view);
        column.setMinSize(0, 0);
        oneTile = new Tile("", column).accent("tile-violet");

        writtenTile = new Tile(t("what apt writes"), written).accent("tile-green");
        writtenTile.setVisible(false);
        // The commands and the shell: there when asked for, under what is picked.
        console.setFramed();
        consoleTile = new Tile(t("commands"), console).accent("tile-green");
        consoleTile.setVisible(false);
        tiles.getStyleClass().add("tiles");
        return tiles;
    }

    /** The list has the whole height. What is picked is over what apt writes while it is at work, or over the shell. */
    private final class Tiles extends Region {

        private static final double GAP = 18;

        @Override
        protected void layoutChildren() {
            if (getChildren().isEmpty()) {
                getChildren().setAll(listTile, oneTile, writtenTile, consoleTile);
            }
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            double side = Math.round(Math.max(330, Math.min(420, w * 0.29)));
            double wide = w - side - GAP;
            listTile.resizeRelocate(x, y, side, h);
            boolean typed = consoleTile.isVisible();
            double top = h;
            if (typed || writtenTile.isVisible()) {
                double low = typed ? Math.max(230, (h - GAP) * 0.44) : Math.max(150, (h - GAP) * 0.3);
                view.setPrefHeight(mode == Mode.ONE ? picture.needed(wide - FRAME) : h);
                top = Math.round(Math.min(h - GAP - low, oneTile.prefHeight(wide)));
                (typed ? consoleTile : writtenTile).resizeRelocate(x + side + GAP, y + top + GAP, wide, h - top - GAP);
            }
            oneTile.resizeRelocate(x + side + GAP, y, wide, top);
        }
    }

    /** Shows the commands, or the shell; the same button again puts it away. */
    private void toggleConsole(boolean shell) {
        boolean gone = consoleTile.isVisible() && console.showingShell() == shell;
        if (!gone) {
            if (shell) {
                console.showShell();
            } else {
                console.showLogs();
            }
            consoleTile.setTitle(shell ? t("shell") : t("commands"));
        }
        consoleTile.setVisible(!gone);
        Parts.lit(logButton, !gone && !shell);
        Parts.lit(shellButton, !gone && shell);
        drawWritten();
    }

    // Reading

    private boolean front() {
        return getScene() != null && Attentive.inFront(this);
    }

    /** Something Kubo asked apt for goes on. */
    private boolean atWork() {
        return working != null && working.ended() == null;
    }

    /** Only whether something changed is asked; the rest is read when it did. */
    private void tick() {
        if (service == null || closed || !everRead || reading || atWork() || doing != null || !front() || !pace.rested()) {
            return;
        }
        List<String> units = units(book);
        worker.execute(() -> {
            String now;
            try {
                now = service.stamp(units);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.DEBUG, "Looking whether the packages changed failed", e);
                return;
            }
            Platform.runLater(() -> {
                if (!now.equals(stamp)) {
                    refresh();
                }
            });
        });
    }

    /** The services that are to start again: one that was restarted from elsewhere is not one of them any more. */
    private static List<String> units(PackageBook book) {
        return book.stale().stream().map(Stale::unit).toList();
    }

    /** Everything from the start: what this account sees, or what is there, is not the same any more. */
    private void readAgain() {
        if (home != null) {
            home.read();
            return;
        }
        trust = null;
        trustTrouble = "";
        refreshNow();
        if (mode == Mode.SOURCES) {
            readTrust();
        }
    }

    /** A reading that starts from now on, even when one is under way. */
    private void refreshNow() {
        readingOld = reading;
        refresh();
    }

    private void refresh() {
        if (home != null) {
            home.readWhenOld();
            return;
        }
        if (service == null || reading || closed || worker.isShutdown()) {
            return;
        }
        reading = true;
        pace.begins();
        boolean first = !everRead;
        worker.execute(() -> {
            PackageBook read;
            String now = "";
            boolean moved = false;
            try {
                String was = service.stamp(List.of());
                PackagesReport report = service.read();
                if (first) {
                    // What runs is looked at next: the packages are shown before that.
                    PackageBook early = new PackageBook(report, Uses.UNREAD);
                    Platform.runLater(() -> apply(early));
                }
                read = new PackageBook(report, uses(report));
                if (report.apt()) {
                    now = service.stamp(units(read));
                    moved = !now.startsWith(was.replaceFirst("(?s)@@end.*", ""));
                }
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the packages failed", e);
                Platform.runLater(() -> failed(reason(e)));
                return;
            }
            PackageBook answer = read;
            String after = now;
            boolean again = moved;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                if (closed) {
                    return;
                }
                stamp = after;
                apply(answer);
                if (readingOld || again) {
                    refreshNow();
                }
            });
        });
    }

    /** What runs and what of it was replaced: unknown when that cannot be read, and the rest is shown without it. */
    private Uses uses(PackagesReport report) {
        try {
            return service.uses(report);
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Looking at what runs on the packages failed", e);
            return Uses.UNREAD;
        }
    }

    /** What was read stays on screen, said to be old. */
    void failed(String why) {
        reading = false;
        pace.ends();
        readingOld = false;
        if (closed) {
            return;
        }
        if (!everRead && lost == null) {
            journal.finish(Words.context("journal", "read"), why);
        }
        lost = why;
        draw();
    }

    /** Shows a reading. Also the way the previews fill the screen without a server. */
    void apply(PackageBook read) {
        boolean first = !everRead;
        book = read;
        lost = null;
        everRead = true;
        details.clear();
        Pick asked = sent == null ? null : named(sent);
        if (asked != null) {
            wished = asked;
            picked = true;
            sent = null;
        }
        if (wished != null && there(wished)) {
            pick(wished);
            wished = null;
        }
        list.show(book, trust, atWork() ? working.name() : "", unseen());
        if (!there(chosen) || !picked && !list.first().equals(chosen)) {
            pick(first());
        }
        if (place != null) {
            place = book.report().sources().stream().filter(source -> source.file().equals(place.file()) && source.line() == place.line())
                    .findFirst().orElse(null);
        }
        if (placed != null) {
            place = book.report().sources().stream().filter(source -> source.uris().contains(placed)).findFirst().orElse(place);
            placed = null;
        }
        draw();
        if (first) {
            journal.finish(Words.context("journal", "read"), null);
        }
        look();
        if (trust == null && book.report().apt()) {
            readTrust();
        }
        if (service != null && book.report().machine().working() && !atWork()) {
            followThere();
        }
    }

    private Pick first() {
        return list.first();
    }

    /** Whether there is still something to say of it. */
    private boolean there(Pick pick) {
        if (pick == null) {
            return false;
        }
        String name = pick.name();
        return switch (pick.subject()) {
            case WORK -> name.isEmpty() ? working != null : book.report().busy().stream().anyMatch(busy -> busy.command().equals(name));
            case HALF -> !book.half().isEmpty() || !book.report().plan().problem().isEmpty();
            case ALL -> book.updates().size() > 1;
            case UPDATE -> update(name) != null;
            case SERVER -> book.serverWaits();
            case SERVICE -> book.stale().stream().anyMatch(stale -> stale.unit().equals(name));
            case ASIDE -> book.report().asides().stream().anyMatch(aside -> aside.path().equals(name));
            // Never what the picture is of: the sources have their own.
            case SOURCE -> false;
            case SPARE -> !book.spare().isEmpty();
            case SETTINGS -> !book.leftovers().isEmpty();
            case DOWNLOADS -> book.report().room().kept() > 0;
            case PACK -> book.pack(name) != null && book.pack(name).here();
            case VENDOR -> vendor(name) != null;
            case FOUND -> book.pack(name) == null || !book.pack(name).here();
        };
    }

    private Update update(String name) {
        return book.updates().stream().filter(update -> update.name().equals(name)).findFirst().orElse(null);
    }

    /** One whose source is not among those of the server yet. */
    private Vendor vendor(String name) {
        PackagesReport report = book.report();
        return Vendors.of(report.machine().id(), report.machine().code()).stream().filter(one -> one.name().equals(name)
                && !Vendors.known(one, report.sources())).findFirst().orElse(null);
    }

    // The one that is picked

    private void pick(Pick pick) {
        if (pick == null ? chosen == null : pick.equals(chosen)) {
            return;
        }
        chosen = pick;
        detail = details.getOrDefault(pick, Detail.NONE);
        told = null;
        list.choose(pick);
    }

    private void choose(Pick pick) {
        if (pick.subject() == Subject.SOURCE) {
            // It is shown among the others, and what was picked before is there again once the sources are left.
            place = book.report().sources().stream().filter(source -> PackageShelves.pick(source).equals(pick)).findFirst().orElse(place);
            mode = Mode.SOURCES;
            told = null;
            draw();
            return;
        }
        picked = true;
        mode = Mode.ONE;
        pick(pick);
        draw();
        passing.playFromStart();
    }

    /** Reads what the picture says of the one that is picked, unless that is known already. */
    private void look() {
        Pick pick = chosen;
        if (pick == null || details.containsKey(pick) || service == null || closed || looker.isShutdown()) {
            return;
        }
        switch (pick.subject()) {
            case PACK -> {
                Pack pack = book.pack(pick.name());
                List<String> others = pack == null ? List.of() : book.here().stream().filter(other -> other.source().equals(pack
                        .source()) && !other.equals(pack)).map(Pack::name).toList();
                read(pick, t("reading"), () -> new Detail(service.look(pick.name(), others), null, "", "", null, null), null);
            }
            case FOUND -> read(pick, t("reading"), () -> new Detail(service.look(pick.name(), List.of()), null, t("asking apt what it would do"),
                    "", null, null), known -> read(pick, known.reading(), () -> new Detail(known.look(), null, "", "", service.forecast(
                    new Job(Job.Kind.INSTALL, List.of(pick.name()))), null), null));
            case ASIDE -> read(pick, t("reading"), () -> new Detail(null, null, "", "", null, compared(pick.name())), null);
            default -> { }
        }
    }

    private List<LineDiff.Line> compared(String path) {
        FileText used = browser.read(path.substring(0, path.lastIndexOf('.')));
        FileText other = browser.read(path);
        for (FileText file : List.of(used, other)) {
            if (file.failed()) {
                throw new IllegalStateException(file.error());
            }
        }
        return LineDiff.of(used.text(), other.text());
    }

    /**
     * Reads one thing of the one that is picked.
     *
     * @param then what comes after it when that went well, null for nothing
     */
    private void read(Pick pick, String saying, Supplier<Detail> work, Consumer<Detail> then) {
        Detail was = detail;
        detail = new Detail(was.look(), was.changes(), saying, "", was.forecast(), was.compared());
        drawPicture();
        looker.execute(() -> {
            if (!pick.equals(chosen)) {
                return;
            }
            Detail read = null;
            String trouble = "";
            try {
                read = work.get();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Looking at " + pick + " failed", e);
                trouble = reason(e);
            }
            Detail answer = read != null ? read : new Detail(was.look(), was.changes(), "", Parts.lower(trouble), was.forecast(),
                    was.compared());
            boolean well = read != null;
            Platform.runLater(() -> {
                if (closed || !pick.equals(chosen)) {
                    return;
                }
                detail = answer;
                if (well) {
                    Missed.over(picture);
                    details.put(pick, answer);
                } else {
                    Missed.in(picture, this::look);
                }
                drawOne();
                if (well && then != null) {
                    then.accept(answer);
                }
            });
        });
    }

    // What is looked for

    private void sought(String now) {
        String words = now == null ? "" : now.strip();
        typing.stop();
        boolean asks = words.length() > 1 && service != null;
        list.find(words, asks ? null : List.of());
        if (asks) {
            typing.playFromStart();
        }
    }

    /** The sources are asked once nobody types any more. */
    private void search() {
        String words = find.getText() == null ? "" : find.getText().strip();
        if (words.length() < 2 || service == null || looker.isShutdown()) {
            return;
        }
        looker.execute(() -> {
            List<Found> found;
            try {
                found = service.search(words);
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Searching the sources failed", e);
                found = List.of();
            }
            List<Found> answer = found;
            Platform.runLater(() -> {
                if (!closed && words.equals(find.getText() == null ? "" : find.getText().strip())) {
                    list.find(words, answer);
                }
            });
        });
    }

    // The sources

    private void readTrust() {
        if (service == null || trusting || closed || looker.isShutdown()) {
            return;
        }
        trusting = true;
        trustTrouble = "";
        looker.execute(() -> {
            Trust read = null;
            String trouble = "";
            try {
                read = service.trust();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading the sources failed", e);
                trouble = reason(e);
            }
            Trust answer = read;
            String why = trouble;
            Platform.runLater(() -> {
                trusting = false;
                if (!closed) {
                    trusted(answer, Parts.lower(why));
                }
            });
        });
    }

    /** Whom the packages come from, as it was read. */
    void trusted(Trust read, String trouble) {
        trust = read == null ? trust : read;
        trustTrouble = trouble;
        if (read == null) {
            Missed.in(places, this::readTrust);
        } else {
            Missed.over(places);
            if (place == null) {
                place = SourcesPicture.first(book.report(), read);
            }
        }
        draw();
    }

    /** Shows what apt did, or whom it asks, in the place of the one that is picked; the same button again goes back to it. */
    private void turn(Mode to) {
        mode = mode == to ? Mode.ONE : to;
        told = null;
        if (mode == Mode.SOURCES && trust == null) {
            readTrust();
        }
        draw();
    }

    // Drawing

    private void draw() {
        drawEmpty();
        drawTally();
        list.setHands(service == null && !forcedForPreview ? null : listHands());
        list.show(book, trust, atWork() ? working.name() : "", unseen());
        Pick source = mode == Mode.SOURCES && place != null ? PackageShelves.pick(place) : null;
        list.choose(source != null && list.has(source) ? source : chosen);
        drawOne();
    }

    /** Why nothing is known of what runs, empty when it was looked at: only root sees what the others have in memory. */
    private String unseen() {
        if (!everRead || !book.report().apt() || book.uses().read()) {
            return "";
        }
        return reading ? t("reading") : service != null && service.available() && !service.needsPassword() || forcedForPreview
                ? t("not read") : t("needs root");
    }

    /** What there is instead of the tiles on a server whose programs come otherwise, or that did not answer. */
    private void drawEmpty() {
        if (home != null) {
            if (!body.getChildren().contains(home)) {
                tiles.setVisible(false);
                Parts.show(historyButton, false);
                Parts.show(sourcesButton, false);
                body.getChildren().add(1, home);
            }
            return;
        }
        boolean unread = !everRead && lost != null;
        boolean other = everRead && !book.report().apt();
        tiles.setVisible(everRead && !other);
        historyButton.setDisable(!everRead || other);
        sourcesButton.setDisable(!everRead || other);
        while (body.getChildren().size() > 2) {
            body.getChildren().remove(1);
        }
        if (!unread && !other) {
            return;
        }
        VBox why = unread ? Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, t("not read"), Parts.lower(lost), reading
                ? Pulse.waiting(t("reading")) : KuboCard.small(t("re-read"), () -> {
                    refreshNow();
                    drawEmpty();
                })) : Parts.empty(Glyph.Kind.PACKAGE, KuboCard.CYAN, book.report().manager().known() ? book.report().manager().binary()
                : t("no package manager"), t("only apt is read"));
        why.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        body.getChildren().add(1, why);
    }

    /** How many there are, on what, and until when somebody corrects it. */
    private void drawTally() {
        PackagesReport report = book.report();
        until.setText("");
        if (!everRead || !report.apt()) {
            tally.setText("");
            return;
        }
        List<String> said = new ArrayList<>(List.of(PackageWords.packages(book.here().size())));
        if (!report.machine().system().isEmpty()) {
            said.add(report.machine().system());
        }
        Support support = report.support();
        String style = "home-muted";
        if (support != null && support.until() != null) {
            LocalDate today = report.machine().clock() == null ? LocalDate.now() : report.machine().clock().toLocalDate();
            long left = ChronoUnit.DAYS.between(today, support.until());
            boolean longer = left < 0 && support.longer() != null && !support.longer().isBefore(today);
            until.setText("  ·  " + (left >= 0 ? t("corrected until {0}", PackageWords.month(support.until())) : longer ? t(
                    "corrected until {0}, for those who ask for it", PackageWords.month(support.longer())) : t("not corrected since {0}",
                    PackageWords.month(support.until()))));
            style = left < 0 && !longer ? "journal-error" : left < SOON ? "fetch-note" : style;
        }
        tally.setText(String.join("  ·  ", said));
        until.getStyleClass().setAll("label", style);
    }

    private void drawOne() {
        if (Steady.waits(this::drawOne, line, bar)) {
            return;
        }
        Parts.lit(historyButton, mode == Mode.HISTORY);
        Parts.lit(sourcesButton, mode == Mode.SOURCES);
        oneTile.setTitle(title());
        drawLine();
        drawBar();
        drawPicture();
        drawWritten();
    }

    private String title() {
        return switch (mode) {
            case HISTORY -> t("history");
            case SOURCES -> t("where they come from");
            case ONE -> chosen == null ? t("package") : switch (chosen.subject()) {
                case WORK -> atWork() || working == null ? t("at work") : Words.context("work", working.ended().isEmpty() ? "done" : "failed");
                case HALF -> t("stopped half way");
                case ALL, UPDATE -> t("to install");
                case SERVER, SERVICE -> t("to restart");
                case ASIDE -> t("settings put aside");
                case SOURCE -> t("where they come from");
                case SPARE, SETTINGS, DOWNLOADS -> t("may go");
                case PACK -> t("package");
                case VENDOR -> t("from their own authors");
                case FOUND -> t("in the sources");
            };
        };
    }

    /** What apt writes is under what is picked while that is what it does, and stays there when it went wrong. */
    private void drawWritten() {
        // Services that only start again write nothing.
        boolean silent = working != null && working.job() == null && !working.services().isEmpty() && written.total() == 0;
        boolean shown = mode == Mode.ONE && chosen != null && chosen.equals(new Pick(Subject.WORK)) && working != null && !silent
                && !consoleTile.isVisible();
        writtenTile.setVisible(shown);
        tiles.requestLayout();
    }

    private void drawPicture() {
        picture.setVisible(mode == Mode.ONE);
        history.setVisible(mode == Mode.HISTORY);
        places.setVisible(mode == Mode.SOURCES);
        switch (mode) {
            case ONE -> {
                picture.show(book, chosen, detail, working, unseen(), service == null && !forcedForPreview ? null : pictureHands());
                if (writtenTile.isVisible() || consoleTile.isVisible()) {
                    tiles.requestLayout();
                }
            }
            case HISTORY -> history.show(book, new PackageHistory.Hands() {
                @Override
                public void pick(Pick pick) {
                    choose(pick);
                }

                @Override
                public Consumer<Job> undo() {
                    return may() ? PackagesScope.this::ask : null;
                }
            });
            case SOURCES -> places.show(book.report(), trust, trustTrouble, place, new SourcesPicture.Hands() {
                @Override
                public void pick(AptSource source) {
                    place = source;
                    told = null;
                    draw();
                }

                @Override
                public void pack(String name) {
                    choose(new Pick(Subject.PACK, name));
                }

                @Override
                public void show(String path) {
                    PackagesScope.this.show(path, false);
                }
            });
        }
    }

    private PackagePicture.Hands pictureHands() {
        return new PackagePicture.Hands() {
            @Override
            public boolean may() {
                return PackagesScope.this.may() && !atWork();
            }

            @Override
            public void pick(Pick pick) {
                choose(pick);
            }

            @Override
            public void service(String unit) {
                Server server = connection == null ? null : Servers.of(connection);
                if (server != null) {
                    server.openScreen("services:" + unit);
                }
            }

            @Override
            public void show(String path, boolean folder) {
                PackagesScope.this.show(path, folder);
            }

            @Override
            public void open(String url) {
                browse(url);
            }

            @Override
            public void changes(Offer offer) {
                Pick pick = chosen;
                read(pick, t("fetching what was written of it"), () -> new Detail(detail.look(), service.changes(offer.name(), offer.from()), "", "",
                        null, null), null);
            }

            @Override
            public void allChanges() {
                showChanges();
            }

            @Override
            public void ask(Job job) {
                PackagesScope.this.ask(job);
            }

            @Override
            public void clean() {
                PackagesScope.this.clean();
            }

            @Override
            public void follow(String pack) {
                hold(List.of(pack), false);
            }
        };
    }

    private PackagesList.Hands listHands() {
        boolean can = may() && !atWork() && doing == null;
        return new PackagesList.Hands() {
            @Override
            public Runnable read() {
                return can ? () -> begin(new Job(Job.Kind.READ), null, List.of(), List.of(), false, null) : null;
            }

            @Override
            public Consumer<Boolean> habits() {
                return can ? PackagesScope.this::habits : null;
            }

            // Every screen reads again once this account is root: nothing else to do for it.
            @Override
            public Runnable root() {
                boolean closed = forcedForPreview || service != null && service.needsPassword();
                return can && closed && !unseen().isEmpty() ? () -> withRoot(() -> { }, null) : null;
            }
        };
    }

    // The line over the picture

    private void drawLine() {
        line.getChildren().clear();
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        if (told != null && doing == null) {
            Label answer = new Label(told);
            answer.getStyleClass().setAll("label", toldWell ? "card-success" : "card-problem");
            answer.setWrapText(true);
            answer.setMinHeight(Region.USE_PREF_SIZE);
            line.getChildren().add(answer);
        } else {
            line.getChildren().addAll(facts());
        }
        line.getChildren().add(gap);
        if (doing != null) {
            line.getChildren().add(Pulse.waiting(doing));
        } else {
            line.getChildren().addAll(verbs());
        }
        // What apt did has nothing to be done about it as a whole.
        Parts.show(line, mode != Mode.HISTORY || told != null || doing != null);
    }

    private List<Node> facts() {
        List<Node> facts = new ArrayList<>();
        if (mode == Mode.SOURCES && place != null) {
            facts.add(cut(place.uris().get(0), OverrunStyle.ELLIPSIS));
            facts.add(action(place.file().substring(place.file().lastIndexOf('/') + 1), event -> edit(place.file(), place.line())));
        }
        if (mode != Mode.ONE || chosen == null) {
            return facts;
        }
        switch (chosen.subject()) {
            case ALL -> {
                long security = book.updates().stream().filter(Update::security).count();
                if (security > 0) {
                    Label many = new Label(security == 1 ? t("1 corrects a flaw") : t("{0} correct a flaw", security));
                    many.getStyleClass().setAll("label", "card-problem");
                    many.setMinWidth(Region.USE_PREF_SIZE);
                    facts.add(many);
                }
            }
            case UPDATE -> {
                Pack pack = update(chosen.name()) == null ? null : book.pack(update(chosen.name()).first().name());
                if (pack != null && !pack.about().isEmpty()) {
                    facts.add(cut(pack.about(), OverrunStyle.ELLIPSIS));
                }
            }
            case SERVER, SERVICE -> {
                if (!book.uses().people().isEmpty()) {
                    facts.add(cut(t("so do the sessions of {0}", PackageWords.few(book.uses().people(), 3)), OverrunStyle.ELLIPSIS));
                }
            }
            case PACK, FOUND -> {
                String site = detail.look() == null ? "" : detail.look().sheet().homepage();
                if (site.matches("https?://\\S+")) {
                    facts.add(action(Gemmie.shown(site.replaceFirst("^http:", "https:")), event -> browse(site)));
                }
            }
            default -> { }
        }
        return facts;
    }

    private List<Node> verbs() {
        List<Node> verbs = new ArrayList<>();
        if (mode == Mode.HISTORY || mode == Mode.ONE && chosen == null) {
            return verbs;
        }
        boolean needs = mode == Mode.SOURCES || chosen.subject() != Subject.WORK || working != null && !atWork();
        if (!may()) {
            if (needs) {
                verbs.add(muted(t("needs root")));
            }
            return verbs;
        }
        if (atWork()) {
            return verbs;
        }
        if (mode == Mode.SOURCES) {
            ofTheSource(verbs);
            return verbs;
        }
        String name = chosen.name();
        switch (chosen.subject()) {
            case WORK -> {
                if (working != null && !working.ended().isEmpty()) {
                    boolean half = !book.half().isEmpty() || !book.report().plan().problem().isEmpty();
                    if (half) {
                        verbs.add(warn(action(t("finish it"), event -> ask(new Job(Job.Kind.REPAIR)))));
                    } else if (working.job() != null) {
                        Job job = working.job();
                        verbs.add(action(t("try again"), event -> ask(job)));
                    }
                }
            }
            case HALF -> verbs.add(warn(action(t("finish it"), event -> ask(new Job(Job.Kind.REPAIR)))));
            case ALL -> {
                List<Update> security = book.updates().stream().filter(Update::security).toList();
                if (!security.isEmpty() && security.size() < book.updates().size()) {
                    verbs.add(action(t("only those of security"), event -> ask(new Job(Job.Kind.ONE, security.stream().flatMap(update ->
                            update.names().stream()).toList()))));
                }
                verbs.add(action(t("install all"), event -> ask(new Job(Job.Kind.UPGRADE))));
            }
            case UPDATE -> {
                Update update = update(name);
                if (update != null) {
                    verbs.add(action(t("hold back"), event -> hold(update.names(), true)));
                    verbs.add(action(t("install it"), event -> ask(new Job(Job.Kind.ONE, update.names()))));
                }
            }
            case SERVER -> verbs.add(rebooting());
            case SERVICE -> {
                List<String> ordinary = ordinary();
                if (ordinary.size() > 1) {
                    Button all = action(t("restart the {0} ordinary ones", ordinary.size()), event -> startAgain(ordinary));
                    ActionPreview.on(all, () -> ActionPreview.Scene.of(ActionPreview.Verb.RESTART_EACH, t("{0} services", ordinary.size()),
                            Glyph.Kind.PULSE).units(ordinary.size(), PackageWords::services).named(ordinary.stream().map(
                            PackageWords::service).toList()));
                    verbs.add(all);
                }
                Button one = action(t("restart {0}", PackageWords.service(name)), event -> askAgain(name));
                ActionPreview.on(one, () -> restart(name));
                verbs.add(one);
            }
            case ASIDE -> {
                verbs.add(action(t("open"), event -> edit(name.substring(0, name.lastIndexOf('.')), 0)));
                verbs.add(action(t("keep mine"), event -> settle(name, false)));
                verbs.add(action(t("take the new one"), event -> settle(name, true)));
            }
            case SPARE -> verbs.add(action(t("remove them"), event -> ask(new Job(Job.Kind.SPARE))));
            case SETTINGS -> verbs.add(danger(action(t("delete them"), event -> ask(new Job(Job.Kind.SETTINGS, book.leftovers().stream()
                    .map(Pack::name).toList())))));
            case DOWNLOADS -> verbs.add(action(t("delete them"), event -> clean()));
            case PACK -> {
                Pack pack = book.pack(name);
                if (pack == null) {
                    break;
                }
                if (!pack.local()) {
                    verbs.add(action(t("reinstall"), event -> ask(new Job(Job.Kind.AGAIN, List.of(name)))));
                }
                // One that no source has gets no new version anyway.
                if (!pack.held() && !pack.local()) {
                    verbs.add(action(t("hold back"), event -> hold(List.of(name), true)));
                }
                verbs.add(danger(action(t("remove"), event -> ask(new Job(Job.Kind.REMOVE, List.of(name))))));
            }
            case VENDOR -> verbs.add(action(t("add its source"), event -> {
                Vendor vendor = vendor(name);
                if (vendor != null) {
                    addSource(vendor.source(), vendor);
                }
            }));
            case SOURCE -> { }
            case FOUND -> verbs.add(action(t("install"), event -> ask(new Job(Job.Kind.INSTALL, List.of(name)))));
        }
        return verbs;
    }

    /** What can be done to the source that is picked: first what cures it. */
    private void ofTheSource(List<Node> verbs) {
        if (place != null) {
            AptSource source = place;
            Trouble trouble = trust == null ? null : trust.trouble(source, book.report());
            String code = book.report().machine().code();
            if (trouble == Trouble.OTHER_SYSTEM) {
                verbs.add(warn(action(t("move it to {0}", code), event -> follows(source, code))));
            }
            if ((trouble == Trouble.KEY_STOLEN || trouble == Trouble.KEY_MISSING || trouble == Trouble.KEY_OVER
                    || trouble == Trouble.KEY_ENDS) && !trust.renewed(source).isEmpty()) {
                verbs.add(warn(action(t("renew its key"), event -> renewKey(source, trouble))));
            }
            if (trouble == Trouble.SILENT) {
                verbs.add(warn(action(t("ask again"), event -> begin(new Job(Job.Kind.READ), null, List.of(), List.of(), false, null))));
            }
            verbs.add(action(source.enabled() ? t("turn off") : t("turn on"), event -> switchSource(source)));
            boolean alone = source.file().startsWith("/etc/apt/sources.list.d/") && book.report().sources().stream().filter(other -> other
                    .file().equals(source.file())).count() == 1;
            if (alone && !source.fromTheDistribution()) {
                verbs.add(danger(action(t("delete"), event -> dropSource(source))));
            }
        }
        verbs.add(action(t("add a source"), event -> addSource(null, null)));
    }

    /** What is left to do about what was just done, or that what is on screen is old. */
    private void drawBar() {
        if (lost != null && everRead) {
            bar.unread(Parts.lower(lost), this::refreshNow);
            return;
        }
        List<String> ordinary = ordinary();
        boolean over = mode == Mode.ONE && chosen != null && chosen.equals(new Pick(Subject.WORK)) && working != null
                && working.ended() != null && working.ended().isEmpty();
        if (over && !reading && !book.stale().isEmpty()) {
            bar.say(t("still on a former version: {0}", PackageWords.few(book.stale().stream().map(stale -> PackageWords.service(stale
                    .unit())).toList(), 4)), may() && !ordinary.isEmpty() ? ordinary.size() == 1 ? t("restart {0}", PackageWords.service(
                    ordinary.get(0))) : t("restart the {0} ordinary ones", ordinary.size()) : null, () -> startAgain(ordinary));
        } else {
            bar.clear();
        }
    }

    // Asking

    private boolean may() {
        return forcedForPreview || service != null && service.available();
    }

    /** What waits, of what this is about. */
    private List<Update> its(Job job) {
        return switch (job.kind()) {
            case UPGRADE, ALL -> book.updates();
            case ONE -> book.updates().stream().filter(update -> job.names().stream().anyMatch(update::has)).toList();
            default -> List.of();
        };
    }

    /** Asked first, unless the picture says all of it and nothing that runs feels it. */
    private void ask(Job job) {
        boolean quiet = job.kind() == Job.Kind.READ || (job.kind() == Job.Kind.UPGRADE || job.kind() == Job.Kind.ONE)
                && book.tooSmall() == null && book.report().plan().problem().isEmpty() && !its(job).isEmpty() && its(job).stream()
                .noneMatch(update -> update.kernel() || !update.along().isEmpty() || !book.effects(update).isEmpty());
        if (quiet) {
            begin(job, null, List.of(), List.of(), false, null);
            return;
        }
        // What was read of it with the others of its program speaks of settings that stay with them: the card asks again.
        PackageLook known = job.kind() == Job.Kind.INSTALL && chosen != null && job.names().equals(List.of(chosen.name())) ? detail.look()
                : null;
        showOverlay(new ChangeCard(book, job, known, changeHands(), () -> {
            // What was to come after it does not come after something else.
            afterwards = null;
            hideOverlay();
        }));
    }

    private ChangeCard.Hands changeHands() {
        return new ChangeCard.Hands() {
            @Override
            public void forecast(Job job, Consumer<Forecast> then, Consumer<String> trouble) {
                off(() -> service.forecast(job), then, trouble);
            }

            @Override
            public void look(List<String> names, Consumer<PackageLook> then) {
                off(() -> service.look(names.get(0), names.subList(1, names.size())), then, why -> then.accept(null));
            }

            @Override
            public void go(Job job, Forecast forecast, List<String> stays, List<String> again, boolean server, Consumer<String> trouble) {
                begin(job, forecast, stays, again, server, trouble);
            }
        };
    }

    /** Asks the server something for a card, and tells it on the thread of the screen. */
    private <T> void off(Supplier<T> work, Consumer<T> then, Consumer<String> trouble) {
        if (service == null || looker.isShutdown()) {
            return;
        }
        looker.execute(() -> {
            T read = null;
            String why = null;
            try {
                read = work.get();
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Asking apt failed", e);
                why = reason(e);
            }
            T answer = read;
            String wrong = why;
            Platform.runLater(() -> {
                if (closed) {
                    return;
                }
                if (wrong != null) {
                    trouble.accept(wrong);
                } else {
                    then.accept(answer);
                }
            });
        });
    }

    // At work

    /**
     * Has apt do it, and follows it.
     *
     * @param forecast what it said it would do, null when nobody asked
     * @param stays    what no new version is installed of after it
     * @param trouble  told why it did not start, null when no card waits
     */
    private void begin(Job job, Forecast forecast, List<String> stays, List<String> again, boolean server, Consumer<String> trouble) {
        if (service == null) {
            return;
        }
        String cannot = cannot();
        if (cannot != null) {
            tell(trouble, cannot);
            return;
        }
        withRoot(() -> {
            hideOverlay();
            List<String> packs = new ArrayList<>(new LinkedHashSet<>(forecast == null ? its(job).stream().flatMap(update -> update.names()
                    .stream()).toList() : Stream.of(forecast.leaving(), forecast.coming(), forecast.older(), forecast.newer()).flatMap(
                    List::stream).toList()));
            if (packs.isEmpty() && job.kind() != Job.Kind.READ) {
                job.names().forEach(name -> packs.add(name.replaceFirst("=.*$", "")));
            }
            work(new Working(job, ChangeCard.verb(book, job) + (job.kind() == Job.Kind.READ ? "" : "  ·  " + ChangeCard.title(book, job)),
                    packs, its(job), again, new AptProgress(), false, null), watcher -> service.work(job, stays, again, server, watcher,
                    () -> closed));
        }, trouble);
    }

    /** The services are started again one after the other: each that falls is seen before the next one stops. */
    private void startAgain(List<String> units) {
        if (service == null || units.isEmpty()) {
            return;
        }
        String cannot = cannot();
        if (cannot != null) {
            say(false, cannot);
            return;
        }
        withRoot(() -> {
            hideOverlay();
            work(new Working(null, t("restart") + "  ·  " + PackageWords.few(units.stream().map(PackageWords::service).toList(), 2), List.of(),
                    List.of(), units, new AptProgress(), false, null), watcher -> service.startAgain(units, watcher, () -> closed));
        }, null);
    }

    /** Something Kubo asked for before this screen was open goes on: it is followed from its beginning. */
    private void followThere() {
        work(new Working(null, t("apt is at work"), List.of(), List.of(), List.of(), new AptProgress(), false, null), watcher ->
                service.follow(watcher, () -> closed));
    }

    private void work(Working its, Function<Watcher, Ended> run) {
        before = chosen != null && chosen.subject() == Subject.WORK ? before : chosen;
        working = its;
        told = null;
        heard.clear();
        away = false;
        written.clearLines();
        mode = Mode.ONE;
        pick(new Pick(Subject.WORK));
        drawing.play();
        draw();
        follower.execute(() -> {
            Ended how;
            try {
                how = run.apply(new Watcher() {
                    @Override
                    public void what(String line) {
                        Platform.runLater(() -> name(line));
                    }

                    @Override
                    public void line(String line) {
                        heard.add(line);
                    }

                    @Override
                    public void line(boolean gone) {
                        away = gone;
                    }
                });
            } catch (IllegalArgumentException | IllegalStateException e) {
                // What Kubo would not send: its own words.
                how = new Ended(-1, reason(e));
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.ERROR, "Following apt failed", e);
                how = new Ended(-1, reason(e));
            }
            Ended answer = how;
            Platform.runLater(() -> {
                if (!closed) {
                    ended(answer);
                }
            });
        });
    }

    /** What it is, for something that was already at work: as its first line says it. */
    private void name(String line) {
        if (working == null || working.job() != null || !working.services().isEmpty() || line.isBlank()) {
            return;
        }
        List<String> words = List.of(line.strip().split("\\s+"));
        List<String> names = words.subList(1, words.size());
        if (words.get(0).equals("SERVICES")) {
            working = new Working(null, t("restart") + "  ·  " + PackageWords.few(names.stream().map(PackageWords::service).toList(), 2),
                    List.of(), List.of(), names, working.progress(), working.away(), working.ended());
        } else {
            Job job;
            try {
                job = new Job(Job.Kind.valueOf(words.get(0)), names);
            } catch (IllegalArgumentException e) {
                return;
            }
            working = new Working(job, ChangeCard.verb(book, job) + (names.isEmpty() ? "" : "  ·  " + ChangeCard.title(book, job)), names
                    .stream().map(name -> name.replaceFirst("=.*$", "")).toList(), its(job), List.of(), working.progress(), working.away(),
                    working.ended());
        }
        draw();
    }

    /** What apt wrote since the last look. */
    private void drain() {
        if (working == null) {
            return;
        }
        boolean any = working.away() != away;
        for (String line = heard.poll(); line != null; line = heard.poll()) {
            working.progress().accept(line);
            if (!line.matches("^(dlstatus|pmstatus|pmerror|pmconffile):.*|^@.*|\\s*")) {
                written.append(line, line.matches("^(E:|Err:|dpkg: error|FATAL).*") ? "prompt-error" : "prompt-output");
            }
            any = true;
        }
        if (any) {
            working = new Working(working.job(), working.name(), working.packs(), working.offers(), working.services(), working.progress(),
                    away, working.ended());
            if (mode == Mode.ONE) {
                drawPicture();
            }
        }
    }

    private void ended(Ended how) {
        drain();
        drawing.stop();
        Job job = working.job();
        AptProgress progress = working.progress();
        boolean well = how.well();
        progress.finish(well);
        String wrong = well ? "" : !progress.problems().isEmpty() ? String.join("\n", progress.problems()) : !how.said().isEmpty() ? how
                .said() : t("it ended with {0}", how.code());
        boolean nothing = !well && job == null && working.services().isEmpty() && progress.lines().isEmpty();
        working = nothing ? null : new Working(job, working.name(), working.packs(), working.offers(), working.services(), progress, false,
                wrong);
        Runnable next = afterwards;
        afterwards = null;
        picked = true;
        if (nothing || well && job != null && job.kind() == Job.Kind.READ) {
            // Nothing to look at once it is done: what changed is in the list.
            working = null;
            wished = before;
            picked = before != null && before.subject() != Subject.WORK;
            pick(there(before) ? before : first());
        } else if (well && job != null && job.kind() == Job.Kind.INSTALL && !job.names().isEmpty()) {
            wished = new Pick(Subject.PACK, job.names().get(0));
        } else if (well && job == null) {
            wished = null;
            picked = false;
        }
        trust = null;
        draw();
        refreshNow();
        if (well && next != null) {
            next.run();
        }
    }

    // Small changes

    private String cannot() {
        return atWork() ? t("still busy: {0}", working.name()) : doing != null ? t("still busy: {0}", doing) : !may() ? t("needs root")
                : null;
    }

    private void tell(Consumer<String> card, String trouble) {
        if (card != null) {
            card.accept(trouble);
        } else {
            say(false, trouble);
        }
    }

    /**
     * Runs one thing on the server, asking for the sudo password first if it is not held yet, then reads again.
     *
     * @param good what is said once it worked, null for nothing
     * @param card what is told how it went: null once it worked. Null when no card waits
     */
    private void run(String what, Supplier<CommandEntry> work, String good, Consumer<String> card) {
        if (service == null || closed) {
            return;
        }
        String cannot = cannot();
        if (cannot != null) {
            tell(card, cannot);
            return;
        }
        withRoot(() -> {
            doing = what;
            told = null;
            draw();
            worker.execute(() -> {
                String wrong = null;
                try {
                    CommandEntry result = work.get();
                    wrong = result == null || result.success() ? null : first(result);
                } catch (IllegalArgumentException | IllegalStateException e) {
                    wrong = reason(e);
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.ERROR, "Changing the packages failed", e);
                    wrong = reason(e);
                }
                String trouble = wrong;
                Platform.runLater(() -> {
                    doing = null;
                    if (closed) {
                        return;
                    }
                    if (card != null) {
                        card.accept(trouble);
                    }
                    if (trouble == null && good != null) {
                        say(true, good);
                    } else if (trouble != null && card == null) {
                        say(false, trouble);
                    }
                    draw();
                    refreshNow();
                });
            });
        }, card);
    }

    /** What went well is only said for a moment. */
    private void say(boolean good, String text) {
        told = text;
        toldWell = good;
        drawOne();
        if (good) {
            PauseTransition soon = new PauseTransition(Duration.seconds(4));
            soon.setOnFinished(event -> {
                if (text.equals(told)) {
                    told = null;
                    drawOne();
                }
            });
            soon.play();
        }
    }

    private void hold(List<String> names, boolean stays) {
        String name = PackageWords.few(names, 2);
        run(stays ? t("holding back {0}", name) : t("following {0} again", name), () -> service.hold(names, stays), stays
                ? t("{0} stays at its version", name) : t("{0} follows its sources again", name), null);
    }

    private void clean() {
        run(t("deleting the downloads"), service == null ? null : service::clean, t("downloads deleted"), null);
    }

    private void settle(String path, boolean take) {
        String name = path.substring(path.lastIndexOf('/') + 1, path.lastIndexOf('.'));
        run(name, () -> service.settle(path, take), take ? t("{0}: the new one is used, yours is beside it in .dpkg-old", name)
                : t("{0}: yours is kept", name), null);
    }

    /** Has the server install the corrections on its own; the program that does it comes first when it is not there. */
    private void habits(boolean on) {
        Habits now = book.report().habits();
        if (on && !now.tool()) {
            afterwards = () -> automate(true);
            ask(new Job(Job.Kind.INSTALL, List.of("unattended-upgrades")));
            return;
        }
        automate(on);
    }

    private void automate(boolean on) {
        run(on ? t("turning on") : t("turning off"), () -> service.habits(on), on ? t("the corrections of security install themselves")
                : t("nothing installs itself any more"), null);
    }

    // The services and the server

    /** Those nothing else stands on. */
    private List<String> ordinary() {
        return units(book).stream().filter(ServiceRisk::safeToBatch).toList();
    }

    private ActionPreview.Scene restart(String unit) {
        int port = book.port(unit);
        return ActionPreview.Scene.of(ActionPreview.Verb.RESTART, PackageWords.service(unit), Glyph.Kind.PULSE).ports(port == 0 ? List.of()
                : List.of(port));
    }

    private void askAgain(String unit) {
        ServiceRisk risk = ServiceRisk.of(unit);
        if (!risk.asks()) {
            startAgain(List.of(unit));
            return;
        }
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, t("restart {0}?", PackageWords.service(unit)), risk.warning(), null, t("restart"),
                true, done -> startAgain(List.of(unit)), this::hideOverlay);
        card.picture(ActionPreview.picture(restart(unit)));
        showOverlay(card);
    }

    private Button rebooting() {
        Button button = action(t("restart the server"), event -> {
            ConfirmCard card = new ConfirmCard(Glyph.Kind.POWER, t("restart the server?"), t("everything on it stops, then starts again"), null,
                    t("restart"), true, done -> run(t("restarting the server"), () -> {
                        CommandEntry result = service.reboot();
                        // The line is cut before it answers: that is how it works.
                        return result.ran() ? result : null;
                    }, t("the machine restarts"), ConfirmCard.closing(done, this::hideOverlay)), this::hideOverlay);
            card.picture(ActionPreview.picture(reboot()));
            showOverlay(card);
        });
        ActionPreview.on(button, this::reboot);
        return button;
    }

    private ActionPreview.Scene reboot() {
        return ActionPreview.Scene.of(ActionPreview.Verb.REBOOT, who.substring(who.indexOf('@') + 1), Glyph.Kind.SERVER);
    }

    // The sources

    private void switchSource(AptSource source) {
        List<String> packs = trust == null || !source.enabled() ? List.of() : trust.packs(source);
        Consumer<Consumer<String>> go = done -> run(source.enabled() ? t("turning off") : t("turning on"), () -> service.switchSource(source
                .file(), source.line(), !source.enabled()), null, trouble -> {
                    if (done != null) {
                        done.accept(trouble);
                    } else if (trouble != null) {
                        say(false, trouble);
                    }
                    trust = null;
                    if (trouble == null && !source.enabled()) {
                        // What it has is not known until it is asked.
                        Platform.runLater(() -> begin(new Job(Job.Kind.READ), null, List.of(), List.of(), false, null));
                    } else {
                        readTrust();
                    }
                });
        if (packs.isEmpty()) {
            go.accept(null);
            return;
        }
        ConfirmCard card = new ConfirmCard(Glyph.Kind.DOWNLOAD, t("turn off {0}?", source.host()), t("no new version comes any more for {0}",
                packs.size() > 6 ? PackageWords.packages(packs.size()) : String.join(", ", packs)), null, t("turn off"), true, done -> go
                .accept(ConfirmCard.closing(done, this::hideOverlay)), this::hideOverlay);
        card.setMark(t("source"));
        showOverlay(card);
    }

    private void dropSource(AptSource source) {
        List<String> packs = trust == null ? List.of() : trust.packs(source);
        ConfirmCard card = new ConfirmCard(Glyph.Kind.TRASH, t("delete {0}?", source.host()), packs.isEmpty() ? source.file()
                : t("no new version comes any more for {0}", packs.size() > 6 ? PackageWords.packages(packs.size()) : String.join(", ", packs)),
                null, t("delete"), true, done -> run(t("deleting {0}", source.host()), () -> service.dropSource(source), t("{0} deleted",
                source.host()), trouble -> {
                    ConfirmCard.closing(done, this::hideOverlay).accept(trouble);
                    place = trouble == null ? null : place;
                    trust = trouble == null ? null : trust;
                    readTrust();
                }), this::hideOverlay);
        showOverlay(card);
    }

    /** Has it follow the version of the system that is there now. The server puts back what was written when it has nothing for it. */
    private void follows(AptSource source, String code) {
        String from = Trust.writtenFor(source, book.report().machine());
        run(t("asking {0} for {1}", source.host(), code), () -> {
            service.follows(source, from, code);
            return null;
        }, t("{0} follows {1} now", source.host(), code), trouble -> {
            if (trouble != null) {
                say(false, trouble);
            }
            trust = null;
            readTrust();
        });
    }

    private void renewKey(AptSource source, Trouble trouble) {
        String known = Vendors.of(book.report().machine().id(), book.report().machine().code()).stream().filter(vendor -> vendor.host()
                .equals(source.host())).map(vendor -> vendor.source().key()).findFirst().orElse("");
        String ring = trust.renewed(source);
        showOverlay(new KeyCard(source, ring, PackageWords.trouble(trouble, source, trust, book.report().machine()).words(), known, (url, done) ->
                run(t("fetching"), () -> {
                    service.renewKey(source, ring, url);
                    return null;
                }, t("its key is in place"), wrong -> {
                    if (wrong == null) {
                        hideOverlay();
                        trust = null;
                        readTrust();
                    } else {
                        done.accept(wrong);
                    }
                }), this::hideOverlay));
    }

    private void addSource(SourceDraft draft, Vendor vendor) {
        showOverlay(new SourceCard(book.report().machine(), book.report().sources(), draft, vendor, new SourceCard.Hands() {
            @Override
            public void add(SourceDraft asked, Vendor its, SourceCard.Answer answer) {
                String[] needs = {""};
                run(t("asking {0} what it has", its == null ? asked.uri() : its.host()), () -> {
                    try {
                        service.addSource(asked);
                    } catch (Refused refused) {
                        needs[0] = refused.needs();
                        throw refused;
                    }
                    return null;
                }, null, trouble -> {
                    if (trouble != null) {
                        answer.refused(trouble, needs[0]);
                    } else {
                        added(asked, its);
                    }
                });
            }

            @Override
            public void first(String pack, SourceDraft asked, Vendor its) {
                afterwards = () -> addSource(asked, its);
                ask(new Job(Job.Kind.INSTALL, List.of(pack)));
            }
        }, this::hideOverlay));
    }

    /** It answers: what somebody came for is asked for next, when that is known. */
    private void added(SourceDraft draft, Vendor vendor) {
        hideOverlay();
        trust = null;
        placed = draft.uri();
        List<String> packs = vendor == null ? List.of() : vendor.packs();
        if (!packs.isEmpty() && packs.stream().noneMatch(name -> book.pack(name) != null && book.pack(name).here())) {
            ask(new Job(Job.Kind.INSTALL, packs));
            return;
        }
        mode = Mode.SOURCES;
        readTrust();
    }

    // What a new version changes

    /** All that was written of it since the version that is here. */
    private void showChanges() {
        Changelog changes = detail.changes();
        if (changes == null || chosen == null) {
            return;
        }
        KuboCard card = new KuboCard(Glyph.Kind.LOG, KuboCard.CYAN, chosen.name(), "", this::hideOverlay);
        card.setMark(t("changes"));
        card.setPrefWidth(860);
        for (Changelog.Entry entry : changes.entries()) {
            VBox points = new VBox(5);
            entry.points().forEach(point -> points.getChildren().add(KuboCard.line("- " + point)));
            card.section(entry.version() + (entry.suite().isBlank() ? "" : "  ·  " + entry.suite()), points);
        }
        showOverlay(card);
    }

    // Small pieces

    private void show(String path, boolean folder) {
        if (connection != null) {
            com.kubo.ui.files.FilesWindow.reveal(connection, commands, root, path, folder);
        }
    }

    private void edit(String path, int line) {
        if (connection != null) {
            com.kubo.ui.files.FilesWindow.edit(connection, commands, root, path, line, saved -> refreshNow());
        }
    }

    private void browse(String url) {
        if (!Gemmie.open(url)) {
            say(true, t("address copied"));
        }
    }

    /**
     * Asks for the sudo password once, when it is not already held for this session.
     *
     * @param cancelled told when the password card is closed without one, so a waiting card does not wait on
     */
    private void withRoot(Runnable action, Consumer<String> cancelled) {
        if (service != null && service.needsPassword() && root != null) {
            showOverlayOnTop(new SudoPrompt(root.privilege(), verification(), () -> {
                root.refresh();
                hideTopOverlay();
                action.run();
            }, () -> {
                hideTopOverlay();
                if (cancelled != null) {
                    cancelled.accept(t("cancelled"));
                }
            }));
        } else {
            action.run();
        }
    }

    private BiConsumer<Privilege.Command, Consumer<CommandEntry>> verification() {
        if (service == null) {
            return RootButton.noVerification();
        }
        return (command, answer) -> {
            if (worker.isShutdown()) {
                answer.accept(null);
                return;
            }
            worker.execute(() -> {
                CommandEntry entry = service.verify(command);
                Platform.runLater(() -> answer.accept(entry));
            });
        };
    }

    private void showOverlay(Region card) {
        hideOverlay();
        overlay = over(card);
        getChildren().add(overlay);
    }

    private void hideOverlay() {
        hideTopOverlay();
        if (overlay != null) {
            getChildren().remove(overlay);
            overlay = null;
        }
    }

    /** A second card over the first, closed on its own without closing the one under it. */
    private void showOverlayOnTop(Region card) {
        hideTopOverlay();
        topOverlay = over(card);
        getChildren().add(topOverlay);
    }

    private void hideTopOverlay() {
        if (topOverlay != null) {
            getChildren().remove(topOverlay);
            topOverlay = null;
        }
    }

    private StackPane over(Region card) {
        Region scrim = new Region();
        scrim.getStyleClass().add("picker-scrim");
        StackPane over = new StackPane(scrim, card);
        over.setMinSize(0, 0);
        if (card instanceof KuboCard its) {
            // A picture that would leave no room for what is asked under it scrolls with it instead.
            over.heightProperty().addListener((observable, was, now) -> its.fitHeight(now.doubleValue() - 24));
        }
        return over;
    }

    static Button action(String text, EventHandler<ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setMnemonicParsing(false);
        button.setOnAction(action);
        return button;
    }

    private static Button warn(Button button) {
        button.getStyleClass().add("apps-warn");
        return button;
    }

    private static Button danger(Button button) {
        button.getStyleClass().add("port-danger");
        return button;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setMinWidth(Region.USE_PREF_SIZE);
        return label;
    }

    /** What may lose its end when there is no room for all of it. */
    private static Label cut(String text, OverrunStyle how) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setMinWidth(40);
        label.setTextOverrun(how);
        return label;
    }

    /** The first thing the server said was wrong. */
    private static String first(CommandEntry result) {
        String text = result.error().isBlank() ? result.output() : result.error();
        return text == null || text.isBlank() ? t("the server did not answer") : text.strip().lines().filter(line -> line.startsWith("E: "))
                .findFirst().orElseGet(() -> text.strip().lines().findFirst().orElse("")).replaceFirst("^E: ", "");
    }

    static String reason(RuntimeException problem) {
        return problem.getMessage() == null || problem.getMessage().isBlank() ? problem.getClass().getSimpleName() : problem.getMessage();
    }

    /** What one of the packages commands reads, in a few words. */
    static String words(String command) {
        return command == null ? null : command.contains("every package with") ? t("packages") : command.contains("in memory")
                ? t("what runs with them") : command.contains("gpg") ? t("sources") : null;
    }

    // Previews

    /** Only for the previews: drawn as for an account that may change things. */
    void allowForPreview() {
        forcedForPreview = true;
        draw();
    }

    void chooseForPreview(Pick pick, Detail known) {
        choose(pick);
        passing.stop();
        detail = known;
        drawOne();
    }

    void findForPreview(String words, List<Found> found) {
        find.setText(words);
        list.find(words, found);
    }

    void workForPreview(Working its, List<String> lines) {
        working = its;
        chosen = null;
        mode = Mode.ONE;
        pick(new Pick(Subject.WORK));
        written.clearLines();
        lines.forEach(line -> written.append(line, line.startsWith("E:") || line.startsWith("dpkg: error") ? "prompt-error" : "prompt-output"));
        draw();
    }

    void historyForPreview() {
        mode = Mode.HISTORY;
        draw();
    }

    void sourcesForPreview(Trust read, AptSource picked) {
        mode = Mode.SOURCES;
        place = picked;
        trusted(read, "");
        draw();
    }

    void cardForPreview(Region card) {
        showOverlay(card);
    }

    void consoleForPreview(boolean shell, List<CommandService.Logged> sent) {
        if (sent != null) {
            console.showForPreview(sent);
        }
        toggleConsole(shell);
    }

    void changesForPreview() {
        showChanges();
    }

    Journal journalForPreview() {
        return journal;
    }

    PackagesList list() {
        return list;
    }
}
