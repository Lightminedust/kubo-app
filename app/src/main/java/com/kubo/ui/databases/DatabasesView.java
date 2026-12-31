package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.command.Attention;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ServerConnection;
import com.kubo.databases.Calls;
import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Elsewhere;
import com.kubo.databases.Elsewhere.Place;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Held.State;
import com.kubo.databases.Store;
import com.kubo.databases.StoreCommands.Found;
import com.kubo.databases.StoreReader;
import com.kubo.databases.StoreReader.Seen;
import com.kubo.databases.make.Flavour;
import com.kubo.databases.make.MakeService;
import com.kubo.databases.make.Making;
import com.kubo.databases.sql.SqlTalk;
import com.kubo.docker.DockerService;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.Stack;
import com.kubo.model.network.Firewall;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.Missed;
import com.kubo.ui.RootButton;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.ServerConsole;
import com.kubo.ui.Sheet;
import com.kubo.ui.Tile;
import com.kubo.ui.Waiting;
import com.kubo.ui.containers.ContainersWindow;
import com.kubo.ui.databases.make.MakePage;
import com.kubo.ui.databases.mongo.MongoPage;
import com.kubo.ui.databases.redis.RedisPage;
import com.kubo.ui.databases.sql.SqlPage;
import com.kubo.ui.drawn.Pair;
import com.kubo.ui.files.FilesWindow;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Every database of a server on one map, with who calls each and where it keeps its data, and those that are elsewhere. One that is
 * opened takes the place of the map, on a screen made for what it is.
 */
final class DatabasesView extends StackPane {

    static final String ATTENTION = "DATABASES";

    private static final javafx.util.Duration TURN = javafx.util.Duration.seconds(5);
    /** The map is read again after that long, and never sooner than some times what it took. */
    private static final Duration AGAIN = Duration.ofSeconds(30);

    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession root;
    private final StoreReader reader;
    private final Elsewhere elsewhere = Elsewhere.standard();
    /** The addresses the names of those that are elsewhere stand for, as far as it was read. */
    private final Map<String, Set<String>> names = new HashMap<>();
    private final String at;
    private final ExecutorService looks = workers("kubo-databases", 1);
    private final ExecutorService asks = workers("kubo-databases-each", 3);
    /** What somebody clicked does not wait behind what is read for the map. */
    private final ExecutorService clicks = workers("kubo-databases-click", 2);

    private final ScreenFrame frame = new ScreenFrame("databases");
    private final DataMap map = new DataMap();
    private final DataNow now = new DataNow();
    private final Pair home = new Pair(new Tile(t("map"), map).accent("tile-amber"), new Tile(t("right now"), now).accent("tile-green"));
    private final StackPane place = new StackPane();
    /** Over what was clicked until what it brings is there. */
    private final Waiting waiting = new Waiting(frame::covered);
    private final ServerConsole console;
    private final Tile consoleTile;
    private final Button againButton = ScreenFrame.action(t("read again"), this::readAgain);
    private final Button commandsButton = ScreenFrame.action(t("commands"), () -> console(false));
    private final Button shellButton = ScreenFrame.action(t("shell"), () -> console(true));
    private final Timeline turn = new Timeline(new KeyFrame(TURN, event -> turn()));

    private final Map<String, OnePage> pages = new LinkedHashMap<>();
    private OnePage page;
    /** One that is being made, kept as long as something of it goes on. */
    private MakePage making;

    private final Map<String, Held> all = new LinkedHashMap<>();
    private Found found = Found.NOTHING;
    /** What the programs call that is not here, by the key of what is drawn of it. */
    private final Map<String, Calls.Far> far = new LinkedHashMap<>();
    /** The same as the server sees it: each machine by its number. */
    private List<Calls.Far> called = List.of();
    /** What the programs were told of those they call, by the number of each. */
    private final Map<String, Place> given = new HashMap<>();
    private final Set<String> asked = new HashSet<>();
    private final Set<String> kept = new java.util.HashSet<>();
    private Data data = Data.EMPTY;
    private String wanted;
    private boolean looking;
    private boolean again;
    private boolean read;
    private Instant readAt = Instant.EPOCH;
    private Duration took = Duration.ZERO;
    private boolean closed;

    DatabasesView(ServerConnection connection, CommandService commands, RootSession root, String wanted) {
        this.connection = connection;
        this.commands = commands;
        this.root = root;
        this.wanted = wanted;
        reader = new StoreReader(connection, commands, root);
        at = connection.target().host() + ":" + connection.target().port();
        console = new ServerConsole(connection, commands, root, ATTENTION, CommandService.Origin.DATABASES,
                Set.of(CommandService.Origin.REDIS));
        console.setFramed();
        consoleTile = new Tile(t("commands"), console);
        Sheet.show(consoleTile, false);
        place.setMinSize(0, 0);
        StackPane stage = new StackPane(place, waiting);
        stage.setMinSize(0, 0);
        VBox.setVgrow(stage, Priority.ALWAYS);
        VBox body = new VBox(stage, consoleTile);
        body.setMinSize(0, 0);
        VBox.setMargin(consoleTile, new javafx.geometry.Insets(0, 26, 14, 26));
        frame.setBody(body);
        frame.setRootSession(root, RootButton.verifyWith(looks, reader.runner()::verify), this::rooted);
        frame.setSoftware(this::software);
        Hands hands = new Hands();
        map.setHands(hands);
        now.setHands(hands);
        getStyleClass().add("scope-view");
        getChildren().setAll(frame);
        frame.openJournal(commands, CommandService.Origin.DATABASES, connection.target().username() + "@" + connection.target().host(),
                DatabasesWindow::words);
        map();
        turn.setCycleCount(Timeline.INDEFINITE);
        turn.play();
        outside();
        look();
    }

    private static ExecutorService workers(String name, int many) {
        return Executors.newFixedThreadPool(many, task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    /** Shows this container, or the one of this engine, once it is found. */
    void want(String name) {
        wanted = name == null ? "" : name;
        if (read && !wanted.isEmpty() && !goToWanted()) {
            look();
        }
    }

    void resume() {
        if (page == null && !making() && read && Duration.between(readAt, Instant.now()).toSeconds() > 5) {
            look();
        }
    }

    void shutdown() {
        closed = true;
        turn.stop();
        console.shutdown();
        frame.dispose();
        pages.values().forEach(OnePage::shutdown);
        if (making != null) {
            making.shutdown();
        }
        looks.shutdownNow();
        asks.shutdownNow();
        clicks.shutdownNow();
        Thread end = new Thread(reader::close, "kubo-databases-end");
        end.setDaemon(true);
        end.start();
    }

    // Reading

    private <T> void ask(ExecutorService worker, String words, Supplier<T> act, Consumer<T> then, Consumer<String> failed) {
        if (closed) {
            return;
        }
        frame.begin(words);
        try {
            worker.execute(() -> {
                T its = null;
                String wrong = null;
                try {
                    its = act.get();
                } catch (RuntimeException failure) {
                    wrong = failure.getMessage() == null ? t("no answer") : failure.getMessage();
                }
                T answer = its;
                String why = wrong;
                Platform.runLater(() -> {
                    frame.end();
                    if (closed) {
                        return;
                    }
                    if (why == null) {
                        then.accept(answer);
                    } else {
                        failed.accept(why);
                    }
                });
            });
        } catch (RejectedExecutionException over) {
            frame.end();
        }
    }

    /** The same for what was just clicked: it is waited for in its place, and nothing else is clicked meanwhile. */
    private <T> void bring(String word, String what, Supplier<T> act, Consumer<T> then) {
        bring(word, what, act, then, why -> frame.notice(why, true));
    }

    private <T> void bring(String word, String what, Supplier<T> act, Consumer<T> then, Consumer<String> failed) {
        if (waiting.on()) {
            return;
        }
        boolean[] left = new boolean[1];
        Runnable over = waiting.over(word, what, () -> left[0] = true);
        ask(clicks, word, act, its -> {
            over.run();
            if (!left[0]) {
                then.accept(its);
            }
        }, why -> {
            over.run();
            if (!left[0]) {
                failed.accept(why);
            }
        });
    }

    private boolean watched() {
        return Attention.holds(ATTENTION) && getScene() != null && getScene().getWindow() != null && getScene().getWindow().isShowing();
    }

    private void turn() {
        if (page == null && !making() && read && !looking && watched()) {
            Duration since = Duration.between(readAt, Instant.now());
            if (since.compareTo(AGAIN) > 0 && since.compareTo(took.multipliedBy(4)) > 0) {
                look();
            }
        }
    }

    /** Those of elsewhere this computer remembers. */
    private void outside() {
        ask(looks, t("reading"), () -> {
            try {
                return elsewhere.of(at);
            } catch (IOException sealed) {
                throw new IllegalStateException(sealed.getMessage(), sealed);
            }
        }, places -> places.forEach(this::put), why -> frame.notice(why, true));
    }

    private Store put(Place place) {
        Store store = reader.add(place);
        kept.add(store.key());
        all.put(store.key(), Held.of(store));
        return store;
    }

    /** Which there are and who calls them, then what each says of itself. */
    private void look() {
        if (looking) {
            again = true;
            return;
        }
        looking = true;
        long from = System.nanoTime();
        List<String> hosts = kept.stream().map(all::get).filter(Objects::nonNull).map(one -> one.store().address()).distinct().toList();
        ask(looks, read ? t("reading") : t("searching"), () -> {
            Seen seen = reader.look();
            // One that is remembered by its name and called by its number is the same.
            return Map.entry(seen, seen.calls().far().isEmpty() ? Map.<String, Set<String>>of() : reader.resolve(hosts));
        }, both -> {
            looked();
            took = Duration.ofNanos(System.nanoTime() - from);
            readAt = Instant.now();
            frame.answered();
            names.putAll(both.getValue());
            seen(both.getKey());
            if (again) {
                again = false;
                look();
            }
        }, why -> {
            looked();
            again = false;
            frame.unread(why);
            Missed.in(home, this::look);
        });
    }

    private void readAgain() {
        againButton.setText(t("reading"));
        againButton.setDisable(true);
        look();
    }

    private void seen(Seen seen) {
        found = seen.found();
        read = true;
        Map<String, Held> before = new LinkedHashMap<>(all);
        all.clear();
        for (Store store : found.stores()) {
            Held was = before.get(store.key());
            all.put(store.key(), (was == null ? Held.of(store) : was.store(store)).callers(seen.calls().of(store)));
        }
        kept.forEach(key -> {
            Held was = before.get(key);
            if (was != null) {
                List<Caller> callers = seen.calls().far().stream().filter(one -> same(one, was.store())).flatMap(one -> one.callers().stream())
                        .toList();
                // Several machines of one set are one database for whoever calls it.
                all.put(key, was.callers(together(callers, List.of())));
            }
        });
        called = seen.calls().far();
        gather();
        draw();
        whose();
        pages.forEach((key, its) -> {
            if (all.containsKey(key)) {
                its.callers(all.get(key));
            }
        });
        for (Held held : List.copyOf(all.values())) {
            // One that wants a password is not knocked at again and again.
            if (!far.containsKey(held.store().key()) && held.state() != State.LOCKED
                    && (page == null || !page.held().store().key().equals(held.store().key()))) {
                read(held);
            }
        }
        weigh();
        goToWanted();
    }

    /** The machines of one set are one database, under the name the programs call it by. */
    private void gather() {
        far.keySet().forEach(all::remove);
        far.clear();
        Map<String, Integer> machines = new HashMap<>();
        for (Calls.Far one : called) {
            if (kept.stream().map(all::get).anyMatch(held -> held != null && same(one, held.store()))) {
                continue;
            }
            Place place = given.get(one.address() + ":" + one.port());
            Calls.Far its = place == null ? one : new Calls.Far(one.kind(), place.host(), one.port(), one.callers());
            Store store = new Place(its.kind(), its.address(), its.port(), false, false, "", "", "", false, "").store();
            Calls.Far both = far.merge(store.key(), its, (was, now) -> new Calls.Far(was.kind(), was.address(), was.port(),
                    together(was.callers(), now.callers())));
            int many = machines.merge(store.key(), 1, Integer::sum);
            all.put(store.key(), Held.of(store).said(State.READ, many > 1 ? t("{0} servers", many) : "").callers(both.callers()));
        }
    }

    private static List<Caller> together(List<Caller> some, List<Caller> others) {
        Map<String, Caller> all = new LinkedHashMap<>();
        java.util.stream.Stream.concat(some.stream(), others.stream()).forEach(one -> all.merge(one.who() + " " + one.name(), one, (was, now) ->
                new Caller(was.who(), was.name(), was.called(), was.project(), was.address(), was.count() + now.count())));
        return List.copyOf(all.values());
    }

    /** Asks those that call what is elsewhere under which name they do, once for each. */
    private void whose() {
        List<Calls.Far> unknown = called.stream().filter(one -> !given.containsKey(one.address() + ":" + one.port())
                && one.callers().stream().anyMatch(caller -> caller.who() == Calls.Who.CONTAINER)
                && kept.stream().map(all::get).noneMatch(held -> held != null && same(one, held.store()))
                && asked.add(one.address() + ":" + one.port() + one.callers().stream().map(Caller::name).toList())).toList();
        if (unknown.isEmpty()) {
            return;
        }
        ask(asks, t("reading"), () -> reader.told(unknown), told -> {
            told.forEach((place, numbers) -> {
                names.computeIfAbsent(place.host(), host -> new HashSet<>()).addAll(numbers);
                called.stream().filter(one -> one.kind() == place.kind() && numbers.contains(one.address())
                        && (one.port() == place.port() || place.more().named() || !place.more().others().isEmpty()))
                        .forEach(one -> given.putIfAbsent(one.address() + ":" + one.port(), place));
            });
            gather();
            draw();
        }, why -> { });
    }

    private void looked() {
        looking = false;
        againButton.setText(t("read again"));
        againButton.setDisable(false);
    }

    private boolean same(Calls.Far far, Store store) {
        return store.kind() == far.kind() && store.port() == far.port()
                && names.getOrDefault(store.address(), Set.of(store.address())).contains(far.address());
    }

    private void read(Held held) {
        ask(asks, t("reading"), () -> reader.read(held), its -> {
            told(its);
            goToWanted();
        }, why -> told(held.said(State.SILENT, why)));
    }

    /** What one of them says of itself takes the place of what it said before. */
    private void told(Held its) {
        Held now = all.get(its.store().key());
        if (now != null) {
            all.put(its.store().key(), its.store(now.store()).callers(now.callers()).disk(now.disk()));
            draw();
        }
    }

    private void weigh() {
        List<Store> its = found.stores();
        if (its.stream().noneMatch(one -> !one.keeps().isEmpty() && (!all.containsKey(one.key()) || all.get(one.key()).disk() < 0))) {
            return;
        }
        ask(asks, t("weighing"), () -> reader.weigh(its), sizes -> {
            sizes.forEach((key, bytes) -> all.computeIfPresent(key, (same, held) -> held.disk(bytes)));
            draw();
        }, why -> { });
    }

    private Firewall wall() {
        return found.wall();
    }

    private List<Flaw> flaws(Held held) {
        return Flaw.of(held, port -> Flaw.blocked(held.store(), port, wall()));
    }

    private void draw() {
        List<Held> here = all.values().stream().filter(one -> one.store().where() != Store.Where.OUTSIDE).toList();
        List<Held> away = all.values().stream().filter(one -> one.store().where() == Store.Where.OUTSIDE).toList();
        List<Flaw> flaws = all.values().stream().flatMap(one -> flaws(one).stream()).toList();
        map.setMaking(making != null && making.busy());
        data = new Data(connection.target().host(), here, away, flaws, found.memory(), Instant.now(), root != null && root.isElevated(),
                found.refused(), read);
        map.show(data);
        now.show(data);
        if (page == null) {
            frame.setTally(!read ? "" : DataWords.count(here.size()));
        }
    }

    private void rooted() {
        reader.again();
        asked.clear();
        // What was refused may be told now, and the other way round.
        all.replaceAll((key, held) -> held.state() == State.CLOSED || held.state() == State.SILENT
                || held.state() == State.LOCKED ? held.said(State.READING, "") : held);
        draw();
        look();
    }

    // What is shown

    private void map() {
        if (page != null) {
            page.rest();
            page = null;
            look();
        } else if (making()) {
            if (!making.busy()) {
                making.shutdown();
                making = null;
            }
            look();
        }
        place.getChildren().setAll(home);
        frame.setActions(ScreenFrame.action(t("new database"), this::make), ScreenFrame.action(t("a database elsewhere"), () -> elsewhere(null)),
                againButton,
                ScreenFrame.separator(),
                commandsButton, shellButton);
        frame.setTally(!read ? "" : DataWords.count((int) all.values().stream().filter(one -> one.store().where() != Store.Where.OUTSIDE).count()));
        map.requestFocus();
    }

    private void console(boolean shell) {
        boolean away = consoleTile.isVisible() && console.showingShell() == shell;
        if (!away) {
            if (shell) {
                console.showShell();
            } else {
                console.showLogs();
            }
            consoleTile.setTitle(shell ? t("shell") : t("commands"));
        }
        Sheet.show(consoleTile, !away);
        ScreenFrame.light(away ? null : shell ? shellButton : commandsButton, commandsButton, shellButton);
    }

    private boolean goToWanted() {
        if (wanted.isEmpty()) {
            return true;
        }
        Held named = all.values().stream().filter(one -> one.store().name().equals(wanted)).findFirst().orElse(null);
        List<Held> alike = all.values().stream().filter(one -> one.store().where() != Store.Where.OUTSIDE
                && (one.store().kind().name().equalsIgnoreCase(wanted)
                || one.store().kind().word().equalsIgnoreCase(wanted))).toList();
        // Several of them: the map says which is which.
        Held its = named != null ? named : alike.size() == 1 ? alike.get(0) : null;
        if (its == null || its.state() == State.READING) {
            return its != null || !alike.isEmpty();
        }
        wanted = "";
        open(its);
        return true;
    }

    private void open(Held held) {
        Store store = held.store();
        boolean outside = store.where() == Store.Where.OUTSIDE;
        switch (held.state()) {
            case STOPPED -> home(store);
            case CLOSED -> frame.askRoot().fire();
            case LOCKED -> password(held, () -> open(all.get(store.key())));
            default -> {
                if (outside && !kept.contains(store.key())) {
                    elsewhere(held);
                } else if (store.kind() == Store.Kind.REDIS) {
                    redis(held);
                } else if (store.kind().sql()) {
                    sql(held);
                } else {
                    stand(pages.computeIfAbsent(store.key(), key -> new MongoPage(held, reader.set(store), new Around())));
                }
            }
        }
    }

    private void redis(Held held) {
        stand(pages.computeIfAbsent(held.store().key(), key -> new RedisPage(held, reader.talk(held.store()), new Around())));
    }

    private void stand(OnePage its) {
        page = its;
        place.getChildren().setAll(its);
        List<javafx.scene.Node> actions = new ArrayList<>(its.actions());
        actions.add(ScreenFrame.separator());
        actions.add(commandsButton);
        actions.add(shellButton);
        frame.setActions(actions.toArray(javafx.scene.Node[]::new));
        frame.setTally("");
        its.start();
    }

    private void sql(Held held) {
        Store store = held.store();
        boolean outside = store.where() == Store.Where.OUTSIDE;
        if (!outside || pages.containsKey(store.key())) {
            stand(pages.computeIfAbsent(store.key(), key -> new SqlPage(held, reader.query(store), outside ? null : reader.sql(), new Around())));
            return;
        }
        // One that is elsewhere is asked with the client of the server, or with the one of a container.
        bring(t("opening"), store.called(), () -> reader.client(store.kind()) != null ? "" : Objects.requireNonNullElse(reader.brings(store.kind()),
                "?"), missing -> {
            if (missing.isEmpty()) {
                stand(pages.computeIfAbsent(store.key(), key -> new SqlPage(held, reader.query(store), null, new Around())));
            } else {
                client(held, missing.equals("?") ? "" : missing);
            }
        });
    }

    /** @param command what brings what is missing, empty when it is not known */
    private void client(Held held, String command) {
        ClientSheet[] sheet = new ClientSheet[1];
        sheet[0] = new ClientSheet(connection.target().host(), held.store(), command, root != null && root.isElevated(), frame::hideOverlay, () -> {
            if (root == null || !root.isElevated()) {
                frame.hideOverlay();
                frame.askRoot().fire();
                return;
            }
            sheet[0].working();
            ask(clicks, t("installing"), () -> {
                reader.bring(command);
                return true;
            }, done -> {
                frame.hideOverlay();
                open(all.get(held.store().key()));
            }, sheet[0]::failed);
        });
        frame.showOverlay(sheet[0]);
    }

    // One that is not there yet

    /** Whether the one that is being made is what is shown. */
    private boolean making() {
        return making != null && place.getChildren().contains(making);
    }

    private void make() {
        if (making != null) {
            beside(making);
            return;
        }
        MakeService service = new MakeService(new DockerService(connection, commands, root.privilege()), reader.runner());
        bring(t("opening"), t("new database"), service::look, ground -> {
            switch (ground.docker().availability()) {
                case USABLE -> {
                    if (ground.tool() == Stack.Tool.NONE) {
                        frame.notice(t("docker compose is not on this server"), true);
                        software();
                        return;
                    }
                    making = new MakePage(new Making(ground, Flavour.POSTGRES), service, connection.target().host(), new Maker());
                    beside(making);
                }
                case NO_PERMISSION -> frame.askRoot().fire();
                case STOPPED -> frame.notice(t("docker is stopped"), true);
                case ABSENT -> {
                    frame.notice(t("docker is not on this server"), true);
                    software();
                }
                default -> frame.notice(ground.docker().said().isEmpty() ? t("no answer") : ground.docker().said(), true);
            }
        });
    }

    private void beside(MakePage its) {
        if (page != null) {
            page.rest();
            page = null;
        }
        place.getChildren().setAll(its);
        frame.setActions(commandsButton, shellButton);
        frame.setTally("");
    }

    private final class Maker implements MakePage.Hands {
        @Override
        public void leave() {
            map();
        }

        @Override
        public void begin(String words) {
            frame.begin(words);
        }

        @Override
        public void end() {
            frame.end();
        }

        @Override
        public void find(String project, String service, Consumer<Store> then) {
            ask(looks, t("searching"), reader::look, seen -> {
                seen(seen);
                then.accept(found.stores().stream().filter(one -> one.project().equals(project) && one.called().equals(service)).findFirst()
                        .orElse(null));
            }, why -> then.accept(null));
        }

        @Override
        public SqlTalk talk(Store store) {
            return reader.query(store);
        }

        @Override
        public void open(Store store) {
            if (making != null) {
                making.shutdown();
                making = null;
            }
            Held held = all.get(store.key());
            if (held == null || held.state() == State.READING) {
                wanted = store.name();
                map();
            } else {
                DatabasesView.this.open(held);
            }
            if (page == null && place.getChildren().get(0) != home) {
                map();
            }
        }

        @Override
        public void files(String folder) {
            FilesWindow.reveal(connection, commands, root, folder, true);
        }
    }

    // Elsewhere, and passwords

    /** @param held one that a program calls, or one that is remembered; null for a new one */
    private void elsewhere(Held held) {
        if (held == null) {
            elsewhere(null, null, null);
            return;
        }
        Calls.Far its = far.get(held.store().key());
        if (its == null) {
            elsewhere(reader.place(held.store()), held.store(), null);
            return;
        }
        // The program that calls it was told its address: nobody has to look for it.
        Place told = given.values().stream().filter(one -> one.kind() == its.kind() && one.host().equals(its.address())).findFirst().orElse(null);
        elsewhere(told != null ? told : new Place(its.kind(), its.address(), its.port(), false, false, "", "", "", false, ""), null, its);
    }

    /** @param from what the programs of the server call, when it is opened from there */
    private void elsewhere(Place known, Store its, Calls.Far from) {
        Held before = its == null ? null : all.get(its.key());
        List<Caller> callers = from != null ? from.callers() : before != null ? before.callers() : List.of();
        AwaySheet[] sheet = new AwaySheet[1];
        sheet[0] = new AwaySheet(connection.target().host(), known, frame::hideOverlay, (place, sealed) -> ask(clicks, t("asking"), () -> {
            String why = reader.knock(place);
            if (!why.isEmpty()) {
                throw new IllegalStateException(why);
            }
            try {
                elsewhere.keep(at, sealed ? place : place.with(""));
            } catch (IOException unwritten) {
                throw new IllegalStateException(unwritten.getMessage(), unwritten);
            }
            return place;
        }, good -> {
            frame.hideOverlay();
            Store store = put(good);
            if (from != null) {
                // What they call by its number is what was just opened by its name.
                names.computeIfAbsent(store.address(), host -> new HashSet<>(Set.of(host))).addAll(names.getOrDefault(from.address(),
                        Set.of(from.address())));
                far.entrySet().removeIf(one -> {
                    boolean same = same(one.getValue(), store);
                    if (same && !one.getKey().equals(store.key())) {
                        all.remove(one.getKey());
                    }
                    return same;
                });
            }
            all.computeIfPresent(store.key(), (key, held) -> held.callers(callers));
            OnePage was = pages.remove(store.key());
            if (was != null) {
                was.shutdown();
            }
            open(all.get(store.key()));
        }, sheet[0]::refused));
        if (its != null) {
            sheet[0].secondary(t("take it off the map"), () -> {
                frame.hideOverlay();
                forget(its);
            });
        }
        frame.showOverlay(sheet[0]);
    }

    private void forget(Store store) {
        Place place = reader.place(store);
        OnePage its = pages.remove(store.key());
        if (its != null) {
            its.shutdown();
        }
        kept.remove(store.key());
        all.remove(store.key());
        if (its != null && its == page) {
            map();
        }
        draw();
        ask(looks, t("sending"), () -> {
            reader.drop(store);
            try {
                elsewhere.forget(at, place);
            } catch (IOException unwritten) {
                throw new IllegalStateException(unwritten.getMessage(), unwritten);
            }
            return true;
        }, gone -> look(), why -> frame.notice(why, true));
    }

    /** @param then once it lets Kubo in */
    private void password(Held held, Runnable then) {
        PasswordSheet[] sheet = new PasswordSheet[1];
        sheet[0] = new PasswordSheet(held.store(), frame::hideOverlay, (user, typed) -> ask(clicks, t("asking"), () -> {
            reader.sign(held.store(), user, typed);
            java.util.Arrays.fill(typed, '\0');
            return reader.read(held);
        }, its -> {
            if (its.state() == State.LOCKED) {
                sheet[0].refused(t("not this password"));
                return;
            }
            frame.hideOverlay();
            told(its);
            then.run();
        }, sheet[0]::refused));
        frame.showOverlay(sheet[0]);
    }

    // Everything around

    private void screen(String key) {
        Server server = Servers.of(connection);
        if (server != null) {
            server.openScreen(key);
        }
    }

    private void home(Store store) {
        if (store.docker()) {
            ContainersWindow.openBox(connection, commands, root, store.name());
        } else if (store.where() == Store.Where.HOST) {
            service("-p " + store.pid());
        }
    }

    /** The service a process is of, when there is one. @param which how ps finds it */
    private void service(String which) {
        if (which.isEmpty()) {
            screen("services");
            return;
        }
        bring(t("opening"), t("services"), () -> reader.runner().unrecorded("ps -o unit= " + which + " | grep -m1 '\\.service$'", null, false,
                Duration.ofSeconds(8)).output().strip(),
                unit -> screen(unit.isEmpty() || unit.startsWith("user@") ? "services" : "services:" + unit));
    }

    private void caller(Caller caller) {
        switch (caller.who()) {
            case CONTAINER -> ContainersWindow.openBox(connection, commands, root, caller.name());
            case PROGRAM -> service(caller.name().isEmpty() ? "" : "-C " + ShellQuote.quote(caller.name()));
            case AWAY -> screen("network");
        }
    }

    private void folder(Store store) {
        if (!store.keeps().isEmpty()) {
            FilesWindow.reveal(connection, commands, root, store.keeps(), true);
        } else if (!store.config().isEmpty()) {
            FilesWindow.reveal(connection, commands, root, store.config(), false);
        } else {
            home(store);
        }
    }

    private void software() {
        com.kubo.ui.tools.ToolBoard.open(connection, commands, root, "databases", frame::showOverlay, frame::hideOverlay, this::readAgain);
    }

    /** What is for the server to put right rather than for the database itself. */
    private void around(Flaw flaw) {
        switch (flaw.kind()) {
            case OPEN, KNOCKED -> {
                if (flaw.store().docker()) {
                    home(flaw.store());
                } else {
                    screen("network");
                }
            }
            default -> home(flaw.store());
        }
    }

    private final class Hands implements DataHands {
        @Override
        public void open(Held held) {
            DatabasesView.this.open(held);
        }

        @Override
        public void cure(Flaw flaw) {
            Held held = all.get(flaw.store().key());
            if (held == null) {
                return;
            }
            switch (flaw.kind()) {
                case OPEN, KNOCKED, LOOSE -> around(flaw);
                default -> {
                    redis(held);
                    if (page instanceof RedisPage its) {
                        its.cure(flaw);
                    }
                }
            }
        }

        @Override
        public void caller(Caller caller) {
            DatabasesView.this.caller(caller);
        }

        @Override
        public void port(Store store) {
            screen("network");
        }

        @Override
        public void home(Store store) {
            DatabasesView.this.home(store);
        }

        @Override
        public void folder(Store store) {
            DatabasesView.this.folder(store);
        }

        @Override
        public void password(Held held) {
            DatabasesView.this.password(held, () -> { });
        }

        @Override
        public void start(Store store) {
            bring(t("starting"), store.called(), () -> {
                CommandEntry said = reader.runner().run("docker start " + ShellQuote.quote(store.name()), Duration.ofSeconds(60));
                if (said.exitCode() != 0) {
                    throw new IllegalStateException(said.error().strip());
                }
                return true;
            }, done -> look());
        }

        @Override
        public void root() {
            frame.askRoot().fire();
        }

        @Override
        public void add(Held known) {
            elsewhere(known);
        }

        @Override
        public void make() {
            DatabasesView.this.make();
        }

        @Override
        public void software() {
            DatabasesView.this.software();
        }
    }

    /** What an open one asks of the screen around it. */
    private final class Around implements PageHands {
        @Override
        public void leave() {
            map();
        }

        @Override
        public void caller(Caller caller) {
            DatabasesView.this.caller(caller);
        }

        @Override
        public void port(Store store) {
            if (store.where() == Store.Where.OUTSIDE) {
                elsewhere(all.get(store.key()));
            } else {
                screen("network");
            }
        }

        @Override
        public void folder(Store store) {
            DatabasesView.this.folder(store);
        }

        @Override
        public void home(Store store) {
            DatabasesView.this.home(store);
        }

        @Override
        public void cure(Flaw flaw) {
            around(flaw);
        }

        @Override
        public List<Flaw> flaws(Held held) {
            return DatabasesView.this.flaws(held);
        }

        @Override
        public void told(Held held) {
            DatabasesView.this.told(held);
        }

        @Override
        public void locked(Held held, Runnable again) {
            DatabasesView.this.password(held, again);
        }

        @Override
        public void password(Held held, char[] password) {
            Place place = reader.place(held.store());
            if (place != null && !place.password().isEmpty()) {
                // The one that is remembered is the one that opens it.
                Place its = place.with(password == null ? "" : new String(password));
                ask(looks, t("reading"), () -> {
                    try {
                        if (elsewhere.of(at).stream().anyMatch(one -> one.address().equals(its.address()) && !one.password().isEmpty())) {
                            elsewhere.keep(at, its);
                        }
                        return true;
                    } catch (IOException unwritten) {
                        throw new IllegalStateException(unwritten.getMessage(), unwritten);
                    }
                }, kept -> { }, why -> frame.notice(why, true));
            }
        }

        @Override
        public boolean covered() {
            return frame.covered();
        }

        @Override
        public void begin(String words) {
            frame.begin(words);
        }

        @Override
        public void end() {
            frame.end();
        }

        @Override
        public void notice(String words, boolean bad) {
            frame.notice(words, bad);
        }

        @Override
        public void show(Region card) {
            frame.showOverlay(card);
        }

        @Override
        public void hide() {
            frame.hideOverlay();
        }

        @Override
        public boolean watched() {
            return DatabasesView.this.watched();
        }
    }
}
