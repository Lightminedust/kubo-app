package com.kubo.ui.logs;

import com.kubo.command.CommandService;
import com.kubo.i18n.Words;
import com.kubo.logs.Deeds;
import com.kubo.logs.LogBook;
import com.kubo.logs.LogBook.Digest;
import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Listed;
import com.kubo.logs.SessionHistory.Session;
import com.kubo.logs.Story;
import com.kubo.logs.Story.Did;
import com.kubo.logs.Story.Head;
import com.kubo.logs.Story.Reads;
import com.kubo.logs.Story.Row;
import com.kubo.platform.Host;
import com.kubo.session.Server;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Tile;
import com.kubo.ui.Waiting;
import com.kubo.vault.Vault;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static com.kubo.i18n.Words.t;

/**
 * Everything Kubo ever asked this server: the days on the left, what happened the open one in the middle, and beside it what failed,
 * what was touched, or everything about the action that is picked. A search, or a click on a thing, goes through every session.
 */
public final class LogsView extends ScreenFrame {

    /** What is asked of the sessions, read on its own thread. */
    private record Wanted(LocalDate day, Path session, String search, String thing, LogsStory.Only only, String origin, boolean once) {
        boolean everywhere() {
            return !search.isEmpty() || thing != null;
        }
    }

    /** What was found. */
    private record Told(Wanted wanted, List<Row> rows, List<Command> hours, List<Session> sessions, LogsStory.Figures figures, LogsSide.Whole whole,
            int times, int among) {
    }

    /** More lines than this are not drawn: the latest are. */
    private static final int MOST = 2000;
    private static final Duration SOON = Duration.millis(500);

    private final Supplier<Vault> vault;
    private final Supplier<String> unsealed;
    private final Supplier<Path> running;
    private final CommandService commands;
    private final ExecutorService worker = thread("kubo-logs");
    /** The long readings, and what is written on this computer. */
    private final ExecutorService behind = thread("kubo-logs-files");
    private final LogsDays days;
    private final LogsStory story;
    private final LogsSide side;
    private final Tile daysTile;
    private final Tile storyTile;
    private final Tile sideTile;
    private final Button storyBack = Tile.back(this::leaveFound);
    private final Button sideBack = Tile.back(this::unpick);
    private final Button onceWay = Tile.way("", this::flip);
    private final TextField search = new TextField();
    private final Waiting waiting = new Waiting();
    private final PauseTransition typing = new PauseTransition(Duration.millis(220));
    private final PauseTransition arriving = new PauseTransition(SOON);
    private final PauseTransition later = new PauseTransition(Duration.seconds(1));
    /** What the running session did since this window follows it. Guarded by itself. */
    private final List<Command> arrivals = new ArrayList<>();
    private final Map<Path, Session> opened = new LinkedHashMap<>();
    private Runnable stopListening = () -> { };
    private volatile LogBook book;
    private volatile Path current;
    private Server server;

    private LocalDate day = LocalDate.now();
    private Path session;
    private String thing;
    private LogsStory.Only only;
    private String origin;
    private boolean once;
    private Told told;
    private Did picked;
    /** What to pick once it is told. */
    private Command toPick;
    private final Map<String, Did> ticked = new LinkedHashMap<>();
    private long bytes;
    private int left;
    private int asked;
    private boolean closed;

    /**
     * @param vault    the server's vault, which alone opens its sessions, or null while it is not open
     * @param unsealed why there is none
     * @param running  the file of the session that runs, or null
     * @param commands what the running session asks, or null
     */
    public LogsView(Supplier<Vault> vault, Supplier<String> unsealed, Supplier<Path> running, CommandService commands) {
        super("logs");
        this.vault = vault;
        this.unsealed = unsealed;
        this.running = running;
        this.commands = commands;
        days = new LogsDays(new LogsDays.Picks() {
            @Override
            public void day(LocalDate its) {
                open(its, null);
            }

            @Override
            public void session(Path path) {
                open(path == null ? day : dayOf(path), path);
            }

            @Override
            public void tidy() {
                LogsView.this.tidy();
            }
        });
        story = new LogsStory(new LogsStory.Picks() {
            @Override
            public void only(LogsStory.Only its) {
                only = its;
                story.toTop();
                tell();
            }

            @Override
            public void pick(Did did) {
                LogsView.this.pick(picked != null && LogsStory.key(picked).equals(LogsStory.key(did)) ? null : did);
            }

            @Override
            public void tick(Did did) {
                if (ticked.remove(LogsStory.key(did)) == null) {
                    ticked.put(LogsStory.key(did), did);
                }
                ticks();
            }

            @Override
            public void session(Path path) {
                open(dayOf(path), path);
            }
        });
        side = new LogsSide(new LogsSide.Picks() {
            @Override
            public void pick(Did did) {
                LogsView.this.pick(did);
            }

            @Override
            public void go(Path path, Command command) {
                toPick = command;
                LogsView.this.open(dayOf(path), path);
            }

            @Override
            public void screen(String its) {
                origin = its;
                story.toTop();
                tell();
            }

            @Override
            public void thing(String object) {
                find(object);
            }

            @Override
            public void day(LocalDate its) {
                LogsView.this.open(its, null);
            }

            @Override
            public void open(String its) {
                if (server != null) {
                    server.openScreen(LogsWords.screen(its));
                }
            }

            @Override
            public void copy(String text, String said) {
                LogsView.this.copy(text, said);
            }

            @Override
            public void export() {
                LogsView.this.export();
            }

            @Override
            public void untick() {
                ticked.clear();
                ticks();
            }
        });
        story.setOnBlank(this::unpick);
        story.setFocusTraversable(true);
        // The keys go to what was clicked, no longer to the search.
        story.addEventHandler(javafx.scene.input.MouseEvent.MOUSE_PRESSED, event -> story.requestFocus());
        daysTile = new Tile(t("the days"), days).accent("tile-cyan");
        storyTile = new Tile("", story).before(storyBack).corner(onceWay);
        sideTile = new Tile("", side).accent("tile-cyan").before(sideBack);
        for (Tile one : List.of(daysTile, storyTile, sideTile)) {
            one.getStyleClass().add("tile-drawn");
        }
        shown(storyBack, false);
        shown(onceWay, false);
        shown(sideBack, false);

        search.getStyleClass().add("find-field");
        search.setPromptText(t("find in every session"));
        search.setPrefColumnCount(26);
        search.setMinWidth(250);
        search.setPrefWidth(250);
        search.setMaxWidth(250);
        search.textProperty().addListener((observable, before, text) -> {
            if (!text.strip().equals(before.strip())) {
                typing.playFromStart();
            }
        });
        typing.setOnFinished(event -> {
            thing = null;
            story.toTop();
            tell();
        });
        arriving.setOnFinished(event -> arrived());
        addActions(action(t("today"), () -> open(LocalDate.now(), null)), action("\u2039 " + t("day before"), () -> step(false)),
                action(t("day after") + " \u203a", () -> step(true)), separator(), action(t("export"), this::export),
                action(t("read again"), this::read), action(t("open the folder"), this::reveal), separator(), search);
        StackPane over = new StackPane(new Three(), waiting);
        over.getStyleClass().add("home-body");
        over.setMinSize(0, 0);
        setBody(over);
        addEventFilter(KeyEvent.KEY_PRESSED, this::pressed);
        if (commands != null) {
            stopListening = commands.addLoggedListener(logged -> {
                synchronized (arrivals) {
                    arrivals.add(Command.of(logged.entry(), logged.origin(), logged.typed()));
                }
                Platform.runLater(this::soon);
            });
        }
        drawTiles();
    }

    private static ExecutorService thread(String name) {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    /** The server whose screens may be opened from here. */
    void setServer(Server server, String who) {
        this.server = server;
        setWho(who);
    }

    public void start() {
        read();
        Platform.runLater(story::requestFocus);
    }

    public void shutdown() {
        closed = true;
        stopListening.run();
        typing.stop();
        arriving.stop();
        later.stop();
        dispose();
        worker.shutdownNow();
        behind.shutdownNow();
    }

    // Reading

    /** Which sessions there are, then the open day, then all the others behind it. */
    private void read() {
        Vault its = vault.get();
        if (its == null) {
            // It opens a moment after the session does.
            boolean opening = unsealed.get().equals(t("opening"));
            notice(unsealed.get(), !opening);
            told = null;
            drawTiles();
            if (opening && !closed) {
                later.setOnFinished(event -> read());
                later.playFromStart();
            }
            return;
        }
        notice("", false);
        read(new LogBook(its));
    }

    private void read(LogBook its) {
        current = running.get();
        begin(t("reading"));
        Runnable over = told == null ? waiting.over(t("reading"), t("the sessions"), null) : () -> { };
        worker.execute(() -> {
            String trouble = null;
            try {
                its.list();
                if (book != null) {
                    // What is known already is not lost while the files are read again.
                    book.digests().stream().filter(one -> its.listed().stream().anyMatch(kept -> kept.path().equals(one.path()))).forEach(its::put);
                }
            } catch (IOException | RuntimeException unreadable) {
                trouble = String.valueOf(unreadable.getMessage());
            }
            String said = trouble;
            Platform.runLater(() -> {
                over.run();
                end();
                if (closed) {
                    return;
                }
                if (said != null) {
                    unread(Parts.lower(said));
                    return;
                }
                answered();
                boolean first = book == null;
                book = its;
                opened.keySet().removeIf(one -> !one.equals(current));
                List<Listed> listed = its.listed();
                if (first && !listed.isEmpty() && dayless(day)) {
                    Listed latest = listed.stream().filter(one -> one.path().equals(current)).findFirst().orElse(listed.getFirst());
                    day = LogBook.day(latest.startedAt());
                    session = null;
                }
                left = listed.size();
                tell();
                digest(its);
            });
        });
    }

    private boolean dayless(LocalDate its) {
        return book.listed().stream().noneMatch(one -> LogBook.day(one.startedAt()).equals(its));
    }

    private void digest(LogBook its) {
        int all = its.listed().size();
        List<Path> paths = its.listed().stream().map(Listed::path).toList();
        behind.execute(() -> {
            long size = its.bytes(paths);
            Platform.runLater(() -> {
                bytes = size;
                drawDays();
            });
            its.read(done -> Platform.runLater(() -> {
                if (closed || book != its) {
                    return;
                }
                left = all - done;
                drawDays();
                if (left == 0 && told != null && (told.wanted().everywhere() || picked != null)) {
                    tell();
                }
            }), () -> closed || book != its);
        });
    }

    private Session read(Path path) throws IOException {
        Session kept;
        synchronized (opened) {
            kept = opened.get(path);
        }
        boolean runs = path.equals(current);
        if (kept == null) {
            Session its = book.session(path);
            // They are written as they end: they are told as they began.
            kept = new Session(path, its.target(), its.startedAt(), its.commands().stream().sorted(Comparator.comparing(Command::at)).toList());
            synchronized (opened) {
                opened.put(path, kept);
            }
        }
        if (!runs) {
            return kept;
        }
        // What came since the file was read, without what the file already had.
        List<Command> since;
        synchronized (arrivals) {
            since = List.copyOf(arrivals);
        }
        List<Command> all = new ArrayList<>(kept.commands());
        if (!since.isEmpty()) {
            Map<String, Command> came = new LinkedHashMap<>();
            since.forEach(one -> came.put(one.at() + one.command(), one));
            // The file keeps no error text: what is known of it here is told.
            for (int i = all.size() - 1; i >= 0 && !all.get(i).at().isBefore(since.getFirst().at()); i--) {
                Command its = came.remove(all.get(i).at() + all.get(i).command());
                if (its != null) {
                    all.set(i, its);
                }
            }
            all.addAll(came.values());
            all.sort(Comparator.comparing(Command::at));
        }
        Session now = new Session(path, kept.target(), kept.startedAt(), all);
        book.put(Digest.of(now));
        return now;
    }

    private void soon() {
        if (closed || current == null || arriving.getStatus() == javafx.animation.Animation.Status.RUNNING) {
            return;
        }
        boolean seen = getScene() != null && getScene().getWindow() != null && getScene().getWindow().isFocused();
        arriving.setDuration(seen ? SOON : Duration.seconds(4));
        arriving.playFromStart();
    }

    /** The running session did something more. */
    private void arrived() {
        if (closed || book == null) {
            return;
        }
        boolean open = told == null || told.wanted().everywhere() || day.equals(day(current)) && (session == null || session.equals(current));
        if (open) {
            tell();
        } else {
            worker.execute(() -> {
                try {
                    read(current);
                    Platform.runLater(this::drawDays);
                } catch (IOException | RuntimeException gone) {
                    // The next command tells it again.
                }
            });
        }
    }

    // Telling

    private Wanted wanted() {
        return new Wanted(day, session, search.getText().strip(), thing, only, origin, once);
    }

    /** Makes what is asked, away from the window, and shows it unless something else was asked meanwhile. */
    private void tell() {
        if (book == null || closed) {
            return;
        }
        Wanted wanted = wanted();
        int its = ++asked;
        boolean other = told == null || !told.wanted().day().equals(day) || !java.util.Objects.equals(told.wanted().session(), session)
                || told.wanted().everywhere() != wanted.everywhere();
        Runnable over = other ? waiting.over(t("reading"), wanted.everywhere() ? t("every session") : LogsWords.day(day), null) : () -> { };
        worker.execute(() -> {
            Told found = null;
            String trouble = null;
            try {
                found = its == asked ? made(wanted) : null;
            } catch (IOException | RuntimeException unreadable) {
                trouble = unreadable.getMessage() == null ? unreadable.getClass().getSimpleName() : unreadable.getMessage();
            }
            Told now = found;
            String said = trouble;
            Platform.runLater(() -> {
                over.run();
                if (closed || its != asked) {
                    return;
                }
                if (said != null) {
                    notice(Parts.lower(said), true);
                } else if (now != null) {
                    told = now;
                    drawTiles();
                }
            });
        });
    }

    private Told made(Wanted wanted) throws IOException {
        List<Session> sessions = new ArrayList<>();
        for (Listed one : book.listed()) {
            if (wanted.session() != null ? one.path().equals(wanted.session()) : LogBook.day(one.startedAt()).equals(wanted.day())) {
                sessions.add(read(one.path()));
            }
        }
        List<Session> from = sessions;
        Predicate<Command> keeps = one -> true;
        if (wanted.everywhere()) {
            from = new ArrayList<>();
            Map<Path, Session> open = new LinkedHashMap<>();
            sessions.forEach(one -> open.put(one.path(), one));
            for (Digest one : book.digests()) {
                Session its = wanted.thing() == null ? open.get(one.path()) : null;
                from.add(its != null ? its : new Session(one.path(), one.target(), one.start(), one.acts()));
            }
            keeps = wanted.thing() != null ? touches(wanted.thing()) : says(wanted.search());
        }
        List<Command> every = new ArrayList<>();
        List<Session> kept = new ArrayList<>();
        for (Session one : from) {
            List<Command> its = one.commands().stream().filter(keeps).toList();
            if (!its.isEmpty() || !wanted.everywhere()) {
                kept.add(new Session(one.path(), one.target(), one.startedAt(), its));
                every.addAll(its);
            }
        }
        List<LogsSide.Asked> screens = screens(every);
        if (wanted.origin() != null) {
            kept = kept.stream().map(one -> new Session(one.path(), one.target(), one.startedAt(),
                    one.commands().stream().filter(command -> command.origin().equals(wanted.origin())).toList())).toList();
            every.removeIf(one -> !one.origin().equals(wanted.origin()));
        }
        LogsStory.Figures figures = figures(every);
        LogsSide.Whole whole = whole(kept, every, screens, wanted);
        Predicate<Command> part = part(wanted.only());
        List<Session> part2 = wanted.only() == null ? kept : kept.stream().map(one -> new Session(one.path(), one.target(), one.startedAt(),
                one.commands().stream().filter(part).toList())).filter(one -> !one.commands().isEmpty()).toList();
        List<Row> rows = new ArrayList<>();
        boolean once = wanted.once() || wanted.only() == LogsStory.Only.READ;
        if (once) {
            List<Command> all = new ArrayList<>();
            part2.reversed().forEach(one -> all.addAll(one.commands()));
            rows.addAll(Story.once(all));
        } else {
            for (Session one : part2) {
                List<Row> its = Story.of(one.commands());
                if (part2.size() > 1 || wanted.everywhere()) {
                    Digest digest = book.digest(one.path());
                    rows.add(new Head(one.path(), account(one.target()), one.startedAt(), digest == null ? one.startedAt() : digest.end(),
                            its.size(), 0));
                }
                rows.addAll(its.reversed());
                if (rows.size() > MOST) {
                    break;
                }
            }
        }
        List<Command> hours = new ArrayList<>();
        if (!wanted.everywhere()) {
            kept.forEach(one -> hours.addAll(one.commands()));
            hours.sort(Comparator.comparing(Command::at));
        }
        return new Told(wanted, rows.size() > MOST ? List.copyOf(rows.subList(0, MOST)) : rows, once ? List.of() : hours, sessions, figures, whole,
                every.size(), kept.size());
    }

    private static String account(String target) {
        return target.contains("@") ? target.substring(0, target.indexOf('@')) : target;
    }

    private static Predicate<Command> touches(String object) {
        return one -> Deeds.of(one.command()).acts() && Deeds.of(one.command()).object().equals(object);
    }

    /** Every word of it, in the command, in what it answered when it failed, or in how it is told here. */
    private static Predicate<Command> says(String search) {
        List<String> words = List.of(search.toLowerCase(Locale.ROOT).split("\\s+"));
        return one -> {
            String text = (one.command() + "\n" + one.error() + "\n" + LogsWords.line(one) + "\n" + LogsWords.name(one.origin()))
                    .toLowerCase(Locale.ROOT);
            return words.stream().allMatch(text::contains);
        };
    }

    private static Predicate<Command> part(LogsStory.Only only) {
        return only == null ? one -> true : switch (only) {
            case DONE -> one -> Story.tells(one) || !one.ran();
            case FAILED -> Story::failed;
            case TYPED -> Command::byHand;
            case ROOT -> Command::asRoot;
            case READ -> one -> !Story.tells(one);
        };
    }

    private static LogsStory.Figures figures(List<Command> every) {
        int done = 0;
        int failed = 0;
        int typed = 0;
        int root = 0;
        for (Command one : every) {
            done += Story.tells(one) ? 1 : 0;
            failed += Story.failed(one) ? 1 : 0;
            typed += one.byHand() ? 1 : 0;
            root += one.asRoot() ? 1 : 0;
        }
        return new LogsStory.Figures(done, failed, typed, root, every.size() - done);
    }

    private static List<LogsSide.Asked> screens(List<Command> every) {
        Map<String, int[]> by = new LinkedHashMap<>();
        for (Command one : every) {
            int[] its = by.computeIfAbsent(one.origin(), any -> new int[2]);
            its[0]++;
            its[1] += Story.tells(one) ? 1 : 0;
        }
        return by.entrySet().stream().map(one -> new LogsSide.Asked(one.getKey(), one.getValue()[0], one.getValue()[1]))
                .sorted(Comparator.comparingInt(LogsSide.Asked::count).reversed()).toList();
    }

    private static LogsSide.Whole whole(List<Session> sessions, List<Command> every, List<LogsSide.Asked> screens, Wanted wanted) {
        List<Did> dids = new ArrayList<>();
        for (Session one : sessions) {
            for (Row row : Story.of(one.commands().stream().filter(Story::tells).toList()).reversed()) {
                if (row instanceof Did did) {
                    dids.add(did);
                }
            }
        }
        List<Did> longest = dids.stream().filter(one -> one.last().ran() && one.last().durationMs() >= 1000)
                .sorted(Comparator.comparingLong((Did one) -> one.last().durationMs()).reversed()).limit(5).toList();
        List<Command> acts = every.stream().filter(Story::tells).toList();
        return new LogsSide.Whole(dids.stream().filter(one -> !one.last().success()).toList(),
                wanted.thing() == null ? Story.things(acts) : List.of(), screens, longest, wanted.everywhere() ? acts : List.of());
    }

    // Showing

    private void drawDays() {
        if (book != null) {
            days.show(book, current, day, session, bytes, left);
            int all = book.listed().size();
            setTally(all == 0 ? "" : all == 1 ? t("1 session") : t("{0} sessions", all));
        }
    }

    private void drawTiles() {
        drawDays();
        if (told == null) {
            storyTile.setTitle(Words.context("logs", "what happened"));
            sideTile.setTitle(t("in short"));
            if (vault.get() == null && book == null) {
                story.show(List.of(), List.of(), new LogsStory.Figures(0, 0, 0, 0, 0), null, false, null, unsealed.get());
            }
            return;
        }
        Wanted wanted = told.wanted();
        boolean everywhere = wanted.everywhere();
        shown(storyBack, everywhere);
        shown(onceWay, wanted.only() != LogsStory.Only.READ && !told.rows().isEmpty());
        onceWay.setText(wanted.once() ? t("in order") : t("each once"));
        boolean runs = told.sessions().size() == 1 && told.sessions().getFirst().path().equals(current);
        storyTile.setTitle(everywhere ? wanted.thing() != null ? LogsWords.thing(wanted.thing()) : wanted.search()
                : LogsWords.day(wanted.day()) + (told.sessions().size() == 1 ? ", " + hours(told.sessions().getFirst(), runs) : ""));
        String screen = wanted.origin() == null ? "" : wanted.origin().equals("USER") ? t("typed") : LogsWords.name(wanted.origin());
        storyTile.setTag(everywhere ? (told.times() == 1 ? t("once") : t("{0} times", told.times())) + ", "
                + (told.among() == 1 ? t("in 1 session") : t("in {0} sessions", told.among())) + (screen.isEmpty() ? "" : ", " + screen) : screen);
        story.show(told.rows(), told.hours(), told.figures(), wanted.only(), wanted.once() || wanted.only() == LogsStory.Only.READ, current,
                told.rows().isEmpty() ? everywhere ? t("found nowhere") : t("nothing here") : "");
        side.show(told.whole(), wanted.origin());
        if (toPick != null) {
            Command its = toPick;
            toPick = null;
            pick(find(its));
        } else if (picked != null) {
            Did now = find(picked.first());
            pick(now == null ? picked : now);
        } else {
            drawSide();
        }
        setFacts(current == null ? "" : t("this session goes on"), bytes == 0 ? "" : com.kubo.ui.scope.Format.bytes(bytes));
    }

    private static String hours(Session one, boolean runs) {
        Command last = one.commands().isEmpty() ? null : one.commands().getLast();
        return runs ? LogsWords.minutes(one.startedAt()) + " \u2192 " + t("now")
                : LogsWords.between(one.startedAt(), last == null ? one.startedAt() : last.at().plusMillis(last.durationMs()));
    }

    private Did find(Command command) {
        for (Did one : told == null ? List.<Did>of() : all()) {
            if (one.runs().stream().anyMatch(run -> run.at().equals(command.at()) && run.command().equals(command.command()))) {
                return one;
            }
        }
        return null;
    }

    /** What can be picked in what is told: the things done, and the kinds of readings. */
    private List<Did> all() {
        List<Did> every = new ArrayList<>();
        for (Row row : told.rows()) {
            if (row instanceof Did did) {
                every.add(did);
            } else if (row instanceof Reads reads) {
                every.addAll(reads.kinds());
            }
        }
        return every;
    }

    private void pick(Did did) {
        picked = did;
        story.choose(did, Set.copyOf(ticked.keySet()));
        side.choose(did, did == null ? List.of() : LogsSide.past(book, did), session);
        drawSide();
    }

    private void unpick() {
        if (!ticked.isEmpty()) {
            ticked.clear();
            ticks();
        } else if (picked != null) {
            pick(null);
        }
    }

    private void ticks() {
        story.choose(picked, Set.copyOf(ticked.keySet()));
        side.ticks(ticked.values().stream().sorted(Comparator.comparing(Did::at).reversed()).toList());
        drawSide();
    }

    private void drawSide() {
        boolean several = !ticked.isEmpty();
        shown(sideBack, several || picked != null);
        sideTile.setTitle(several ? Words.context("logs", "picked") : picked == null ? t("in short") : picked.deed().acts() || picked.typed()
                ? t("this action")
                : t("this reading"));
    }

    // Going somewhere

    /** From what happened in order to each command once, and back. */
    private void flip() {
        once = !once;
        story.toTop();
        tell();
    }

    private LocalDate dayOf(Path path) {
        LocalDate its = day(path);
        return its == null ? day : its;
    }

    private LocalDate day(Path path) {
        return book == null || path == null ? null : book.listed().stream().filter(one -> one.path().equals(path)).findFirst()
                .map(one -> LogBook.day(one.startedAt())).orElse(null);
    }

    private void open(LocalDate its, Path path) {
        typing.stop();
        if (!search.getText().isEmpty()) {
            search.clear();
            typing.stop();
        }
        thing = null;
        if (!its.equals(day)) {
            synchronized (opened) {
                opened.keySet().removeIf(one -> !one.equals(current));
            }
        }
        day = its;
        session = path;
        only = null;
        origin = null;
        picked = null;
        side.choose(null, List.of(), null);
        ticked.clear();
        side.ticks(List.of());
        story.choose(null, Set.of());
        story.toTop();
        tell();
    }

    private void step(boolean later) {
        LocalDate next = days.next(day, later);
        if (next != null) {
            open(next, null);
        }
    }

    /** Every time this was touched, in every session. */
    private void find(String object) {
        typing.stop();
        search.clear();
        typing.stop();
        thing = object;
        only = null;
        origin = null;
        pick(null);
        story.toTop();
        tell();
    }

    /** Back to the day that was open. */
    private void leaveFound() {
        typing.stop();
        search.clear();
        typing.stop();
        thing = null;
        only = null;
        origin = null;
        pick(null);
        story.toTop();
        tell();
    }

    private void pressed(KeyEvent event) {
        if (covered()) {
            return;
        }
        boolean writing = search.isFocused();
        if (event.isShortcutDown() && event.getCode() == KeyCode.F) {
            search.requestFocus();
            search.selectAll();
        } else if (event.isShortcutDown() && event.getCode() == KeyCode.C && !writing && (picked != null || !ticked.isEmpty())) {
            List<Did> its = ticked.isEmpty() ? List.of(picked) : ticked.values().stream().sorted(Comparator.comparing(Did::at)).toList();
            StringBuilder all = new StringBuilder();
            its.forEach(one -> all.append(one.last().command().strip()).append(its.size() == 1 ? "" : "\n"));
            copy(all.toString(), its.size() == 1 ? t("command copied") : t("{0} commands copied", its.size()));
        } else if (event.isShortcutDown() && event.getCode() == KeyCode.A && !writing) {
            story.dids().forEach(one -> ticked.put(LogsStory.key(one), one));
            ticks();
        } else if (event.getCode() == KeyCode.ESCAPE) {
            if (!ticked.isEmpty() || picked != null) {
                unpick();
            } else if (told != null && told.wanted().everywhere()) {
                leaveFound();
            } else if (only != null || origin != null) {
                only = null;
                origin = null;
                tell();
            } else {
                return;
            }
        } else if (!writing && (event.getCode() == KeyCode.UP || event.getCode() == KeyCode.DOWN) && told != null) {
            List<Did> all = story.dids();
            if (all.isEmpty()) {
                return;
            }
            int at = -1;
            for (int i = 0; i < all.size() && picked != null; i++) {
                at = LogsStory.key(all.get(i)).equals(LogsStory.key(picked)) ? i : at;
            }
            pick(all.get(Math.max(0, Math.min(all.size() - 1, at + (event.getCode() == KeyCode.UP ? -1 : 1)))));
        } else {
            return;
        }
        event.consume();
    }

    // Doing

    private void copy(String text, String said) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        notice(said, false);
    }

    private void reveal() {
        Vault its = vault.get();
        if (its == null) {
            notice(unsealed.get(), true);
            return;
        }
        try {
            Host.openFolder(its.directory());
        } catch (IOException cannot) {
            notice(Parts.lower(String.valueOf(cannot.getMessage())), true);
        }
    }

    private void export() {
        if (told == null) {
            return;
        }
        showOverlay(new ExportSheet(told.sessions(), told.wanted().everywhere() || told.wanted().only() != null || told.wanted().origin() != null
                ? shownSessions() : List.of(), storyTitle(), pickedSessions(), behind, this::showOverlay, this::hideOverlay));
    }

    private String storyTitle() {
        Wanted wanted = told.wanted();
        return wanted.thing() != null ? LogsWords.thing(wanted.thing()) : wanted.everywhere() ? wanted.search() : LogsWords.day(wanted.day());
    }

    /** What is on screen, by session. */
    private List<Session> shownSessions() {
        List<Command> all = new ArrayList<>();
        for (Row row : told.rows()) {
            switch (row) {
                case Did did -> all.addAll(did.runs());
                case Reads reads -> all.addAll(reads.runs());
                case Story.Silent silent -> all.addAll(silent.runs());
                case Head head -> { }
            }
        }
        return by(all);
    }

    private List<Session> pickedSessions() {
        List<Command> all = new ArrayList<>();
        (ticked.isEmpty() && picked != null ? List.of(picked) : ticked.values()).forEach(one -> all.addAll(one.runs()));
        return by(all);
    }

    /** These commands, put back in the sessions they ran in, the latest first. */
    private List<Session> by(List<Command> some) {
        Set<Command> wanted = new HashSet<>(some);
        List<Session> all = new ArrayList<>();
        Map<Path, List<Command>> from = new LinkedHashMap<>();
        Map<Path, Session> open = new LinkedHashMap<>();
        told.sessions().forEach(one -> open.put(one.path(), one));
        for (Digest one : book.digests()) {
            from.put(one.path(), open.containsKey(one.path()) ? open.get(one.path()).commands() : one.acts());
        }
        from.forEach((path, commands) -> {
            List<Command> its = commands.stream().filter(wanted::contains).toList();
            if (!its.isEmpty()) {
                Digest digest = book.digest(path);
                all.add(new Session(path, digest.target(), digest.start(), its));
            }
        });
        return all;
    }

    private void tidy() {
        LogBook its = book;
        if (its == null) {
            return;
        }
        Path open = session != null ? session : told != null && told.sessions().size() == 1 ? told.sessions().getFirst().path() : null;
        showOverlay(new TidySheet(its, current, open, behind, this::hideOverlay, gone -> {
            hideOverlay();
            notice(gone == 1 ? t("1 session deleted") : t("{0} sessions deleted", gone), false);
            if (session != null && dayOf(session).equals(day) && its.listed().stream().noneMatch(one -> one.path().equals(session))) {
                session = null;
            }
            synchronized (opened) {
                opened.keySet().removeIf(one -> !one.equals(current));
            }
            if (dayless(day) && !its.listed().isEmpty()) {
                day = LogBook.day(its.listed().getFirst().startedAt());
            }
            bytes = its.bytes(its.listed().stream().map(Listed::path).toList());
            open(day, null);
        }));
    }

    private static void shown(Region node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    /** The days, what happened, and what there is to know of it. */
    private final class Three extends Region {
        private static final double GAP = 18;

        Three() {
            getStyleClass().addAll("tiles", "people-tiles");
            getChildren().setAll(daysTile, storyTile, sideTile);
            setMinSize(0, 0);
        }

        @Override
        protected void layoutChildren() {
            Insets around = getInsets();
            double x = around.getLeft();
            double y = around.getTop();
            double w = getWidth() - x - around.getRight();
            double h = getHeight() - y - around.getBottom();
            if (w <= 0 || h <= 0) {
                return;
            }
            double first = 268;
            double last = Math.round(Math.max(292, Math.min(400, w * 0.255)));
            daysTile.resizeRelocate(x, y, first, h);
            storyTile.resizeRelocate(x + first + GAP, y, Math.max(0, w - first - last - 2 * GAP), h);
            sideTile.resizeRelocate(x + w - last, y, last, h);
        }
    }

    // For the previews and the tests

    LogsView(LogBook given, Path current, String who) {
        this(() -> null, () -> "", () -> current, null);
        setWho(who);
        this.current = current;
        try {
            given.list();
        } catch (IOException never) {
            throw new IllegalStateException(never);
        }
        given.read(done -> { }, () -> false);
        book = given;
        bytes = given.listed().size() * 74_000L;
        List<Listed> listed = given.listed();
        day = listed.isEmpty() ? day : LogBook.day(listed.getFirst().startedAt());
        tellNow();
    }

    /** Everything at once, on this thread. */
    void tellNow() {
        asked++;
        try {
            told = made(wanted());
        } catch (IOException never) {
            throw new IllegalStateException(never);
        }
        drawTiles();
    }

    void showForPreview(LocalDate day, Path session, String search, String thing, LogsStory.Only only, String origin, boolean once) {
        this.day = day;
        this.session = session;
        this.search.setText(search);
        typing.stop();
        this.thing = thing;
        this.only = only;
        this.origin = origin;
        this.once = once;
        tellNow();
    }

    void pickForPreview(int index) {
        pick(index < 0 ? null : story.dids().get(index));
    }

    void tickForPreview(int from, int to) {
        story.dids().subList(from, to).forEach(one -> ticked.put(LogsStory.key(one), one));
        ticks();
    }

    LogsStory story() {
        return story;
    }

    LogsDays days() {
        return days;
    }

    LogsSide side() {
        return side;
    }

    void exportForPreview() {
        export();
    }

    void tidyForPreview() {
        tidy();
    }
}
