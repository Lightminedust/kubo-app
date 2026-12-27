package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Heard;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisBook;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.databases.redis.RedisLines.Piece;
import com.kubo.databases.redis.RedisLines;
import com.kubo.databases.redis.RedisPaper;
import com.kubo.databases.redis.RedisTalk.Client;
import com.kubo.databases.redis.RedisTalk.Undo;
import com.kubo.databases.redis.RedisTalk;
import com.kubo.databases.redis.RedisWish;
import com.kubo.databases.redis.Value;
import com.kubo.i18n.Words;
import com.kubo.ui.Missed;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataSigns;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.databases.OnePage;
import com.kubo.ui.databases.PageHands;
import com.kubo.ui.drawn.Pair;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.FileChooser;

/**
 * One Redis: its memory and what takes it, then a family of keys, then a key and what it holds, each in the place of the other. The same
 * frame shows the commands somebody writes, what the programs ask while one listens, and its settings.
 */
public final class RedisPage extends OnePage implements Work {

    private enum View { MEMORY, COMMANDS, LIVE, SETTINGS }

    /** How many keys are read before somebody asks for more. */
    private static final int KEYS = 5_000;
    private static final int BY = 4;
    private static final int CHUNK = 2_000;
    private static final javafx.util.Duration BEAT = javafx.util.Duration.seconds(3);

    private final RedisTalk talk;
    private final StickMap stick = new StickMap();
    private final StickNow now = new StickNow();
    private final FamilyMap familyMap = new FamilyMap();
    private final ValueMap valueMap = new ValueMap();
    private final TextPane text = new TextPane();
    private final KeySide side = new KeySide(this);
    private final CommandPane commands = new CommandPane(this::called, this::fields);
    private final LiveMap live = new LiveMap();
    private final LiveSide liveSide = new LiveSide();
    private final SetPage settings;

    // Above the screen
    private final TextField find = new TextField();
    private final Timeline beat = new Timeline(new KeyFrame(BEAT, event -> beat()));

    private Room room;
    private List<Key> keys = List.of();
    private List<Client> clients = List.of();
    private View view = View.MEMORY;
    private int base = -1;
    private String pattern = "*";
    private int most = KEYS;
    private Family family;
    private Key key;
    private Value value;
    private String kept = "";
    private int picked = -1;
    private LivePlan plan;
    private double heard = -1;
    private String deaf = "";
    private Undo last;
    private String told = "";
    private boolean asked;
    private boolean beating;
    /** The keys may not be those that were read: a command somebody wrote changed some. */
    private boolean stale;
    private AtomicBoolean ears;
    private Flaw toCure;
    private final Map<String, List<String>> known = new HashMap<>();
    /** The reading that counts: one asked before it says nothing any more. */
    private volatile int turn;

    public RedisPage(Held held, RedisTalk talk, PageHands hands) {
        super(held, hands, "kubo-redis", "tile-violet");
        this.talk = talk;
        settings = new SetPage(this::apply, () -> view(View.MEMORY), this::clip);
        wire();
        find.getStyleClass().addAll("kfield", "yard-find");
        find.setPromptText(t("find a key"));
        find.setPrefWidth(210);
        find.setOnAction(event -> find(find.getText()));
        beat.setCycleCount(Timeline.INDEFINITE);
        room = room(false);
        draw();
    }

    private void wire() {
        stick.setHands(new StickHands() {
            @Override
            public void family(Family family) {
                RedisPage.this.open(family);
            }

            @Override
            public void caller(Caller caller) {
                hands.caller(caller);
            }

            @Override
            public void port() {
                hands.port(held.store());
            }

            @Override
            public void base(int index) {
                RedisPage.this.base(index);
            }

            @Override
            public void limit() {
                settings(SetSide.Part.LIMIT);
            }

            @Override
            public void save() {
                RedisPage.this.save();
            }

            @Override
            public void folder() {
                hands.folder(held.store());
            }

            @Override
            public void more() {
                most = (int) Math.min(Integer.MAX_VALUE, (long) most * BY);
                read();
            }

            @Override
            public void all() {
                most = Integer.MAX_VALUE;
                read();
            }

            @Override
            public void create() {
                RedisPage.this.create();
            }
        });
        now.setHands(new StickNow.Hands() {
            @Override
            public void cure(Flaw flaw) {
                RedisPage.this.cure(flaw);
            }

            @Override
            public void listen() {
                view(View.LIVE);
                RedisPage.this.listen(10);
            }

            @Override
            public void end(List<Client> clients) {
                RedisPage.this.end(clients);
            }
        });
        familyMap.setOnKey(its -> open(its, family));
        familyMap.setOnCreate(this::create);
        valueMap.setHands(this::pick, this::more, () -> pick(FRESH));
        text.setHands(this::write, by -> change(t("{0} changed", key.name()), List.of(RedisTalk.about("INCRBY", key.raw(), by)), -1));
        commands.setHands(this::run, this::undo, this::clip);
        live.setHands(this::listen, this::hush, its -> {
            view(View.MEMORY);
            open(its);
        });
        liveSide.setOnCommand(command -> {
            view(View.COMMANDS);
            commands.put(command);
        });
    }

    // Around it

    @Override
    public List<Node> actions() {
        return List.of(find, com.kubo.ui.ScreenFrame.action(t("read again"), this::read), com.kubo.ui.ScreenFrame.separator(),
                com.kubo.ui.ScreenFrame.action(t("new key"), this::create), com.kubo.ui.ScreenFrame.action(t("import"), this::bring),
                com.kubo.ui.ScreenFrame.action(t("empty it"), this::empty));
    }

    @Override
    public void start() {
        if (!asked) {
            asked = true;
            read();
        }
        beat.play();
    }

    @Override
    public void rest() {
        beat.stop();
        hush();
    }

    @Override
    public void callers(Held read) {
        held = held.store(read.store()).callers(read.callers()).disk(read.disk());
        room = room(room.whole());
        if (view == View.MEMORY && key == null && family == null) {
            draw();
        }
    }

    // Asking

    @Override
    protected boolean locked(RuntimeException failure) {
        return failure instanceof RedisTalk.Locked;
    }

    private record Read(RedisFacts facts, long rate, RedisTalk.Sample sample, List<Client> clients) {
    }

    /** Reads it all again: what it says of itself, its keys, and what is open. */
    private void read() {
        int its = ++turn;
        int wanted = base;
        String looked = pattern;
        int many = most;
        ask(t("reading the keys"), () -> {
            RedisFacts facts = talk.facts();
            int from = wanted >= 0 ? wanted : facts.bases().stream().max(Comparator.comparingLong(RedisFacts.Base::keys)).map(RedisFacts.Base::index)
                    .orElse(0);
            return new Read(facts, talk.rate(facts), talk.sample(from, looked, many, read -> { }, () -> turn != its || closed), talk.clients());
        }, read -> {
            if (turn != its) {
                return;
            }
            stale = false;
            base = read.sample().base();
            clients = read.clients();
            keys = read.sample().keys();
            facts(read.facts());
            room = room(read.sample());
            now.rate(read.rate());
            hands.notice("", false);
            if (!pattern.equals("*") && keys.size() == 1 && key == null) {
                open(keys.get(0), null);
                return;
            }
            follow();
            draw();
            if (toCure != null) {
                Flaw flaw = toCure;
                toCure = null;
                cure(flaw);
            }
        }, why -> {
            hands.notice(why, true);
            Missed.in(largeTile, this::read);
        });
    }

    private void facts(RedisFacts facts) {
        held = held.redis(facts, held.parts(), held.more());
        hands.told(held);
    }

    /** What is open is still there after a reading, or it is not. */
    private void follow() {
        if (key != null) {
            Key its = keys.stream().filter(key::equals).findFirst().orElse(null);
            if (its != null) {
                key = its;
            }
            family = home(key);
            if (!text.dirty() && picked == -1) {
                value(key, 0, -1);
            }
        } else if (family != null) {
            Family its = room.family(family.pattern());
            family = its != null && !its.alone() ? its : null;
            if (family != null) {
                side.show("");
            }
        }
    }

    private Room room(RedisTalk.Sample sample) {
        List<Family> families = Family.of(keys);
        List<Flaw> flaws = new ArrayList<>(hands.flaws(held));
        flaws.addAll(Flaw.of(held.store(), families));
        flaws.sort(Comparator.comparing(Flaw::grave).reversed());
        return new Room(called(held, clients), Math.max(0, base), families, pattern, keys.size(), sample.total(), sample.whole(), flaws,
                Instant.now());
    }

    /** Who calls one the server knows nothing of: the addresses it says are connected to it. */
    static Held called(Held held, List<Client> clients) {
        if (!held.callers().isEmpty() || clients.isEmpty()) {
            return held;
        }
        Map<String, Integer> all = new java.util.LinkedHashMap<>();
        clients.forEach(one -> all.merge(one.address().replaceFirst(":\\d+$", ""), 1, Integer::sum));
        return held.callers(all.entrySet().stream().map(one -> new Caller(com.kubo.databases.Calls.Who.AWAY, one.getKey(), one.getKey(), "",
                one.getKey(),
                one.getValue())).toList());
    }

    private Room room(boolean whole) {
        return room(new RedisTalk.Sample(Math.max(0, base), pattern, List.of(), room == null ? held.redis().keys(Math.max(0, base)) : room.total(),
                whole));
    }

    /** What it says of itself, now and then, while somebody looks at its memory. */
    private void beat() {
        if (beating || closed || view != View.MEMORY || family != null || key != null || !hands.watched() || room.families().isEmpty()
                && room.total() > 0) {
            return;
        }
        beating = true;
        quietly(() -> {
            RedisFacts facts = talk.facts();
            return new Read(facts, talk.rate(facts), null, talk.clients());
        }, read -> {
            beating = false;
            clients = read.clients();
            facts(read.facts());
            room = room(room.whole());
            now.rate(read.rate());
            if (view == View.MEMORY && family == null && key == null) {
                stick.show(room);
                now.show(room, clients);
            }
        }, () -> beating = false); // The next thing somebody asks says why.
    }

    // What is shown

    private String path() {
        String its = held.store().full();
        if (held.redis().bases().size() > 1) {
            its += "  \u203a  " + t("database {0}", Math.max(0, base));
        }
        if (!pattern.equals("*") && family == null && key == null) {
            its += "  \u203a  " + pattern;
        }
        if (key != null) {
            its += "  \u203a  " + short0(key.name());
        } else if (family != null) {
            its += "  \u203a  " + family.pattern();
        }
        return its;
    }

    /** The name is whole beside it; on the frame it leaves its place to the words. */
    private static String short0(String name) {
        String its = name.replace('\n', ' ');
        return its.length() <= 46 ? its : its.substring(0, 24) + "\u2026" + its.substring(its.length() - 20);
    }

    private List<Object[]> words() {
        return List.of(new Object[] {t("memory"), view == View.MEMORY, (Runnable) () -> view(View.MEMORY)},
                new Object[] {t("editor"), view == View.COMMANDS, (Runnable) () -> view(View.COMMANDS)},
                new Object[] {com.kubo.i18n.Words.context("redis", "live"), view == View.LIVE, (Runnable) () -> view(View.LIVE)},
                new Object[] {t("settings"), view == View.SETTINGS, (Runnable) () -> settings(null)});
    }

    private void draw() {
        if (view == View.SETTINGS) {
            settings.name(held.store().full(), words());
            if (getChildren().get(0) != settings) {
                getChildren().setAll(settings);
            }
            return;
        }
        if (getChildren().get(0) != pair) {
            getChildren().setAll(pair);
        }
        largeTile.setTitle(view == View.MEMORY ? path() : held.store().full());
        tabs(words().stream().map(one -> new Tab((String) one[0], (Boolean) one[1], (Runnable) one[2])).toList());
        switch (view) {
            case COMMANDS -> stand(commands, null, "");
            case LIVE -> {
                live.show(room, plan, heard, deaf);
                stand(live, liveSide, t("right now"));
            }
            default -> memory();
        }
    }

    private void memory() {
        if (key != null) {
            Node its = value == null ? com.kubo.ui.Pulse.waiting(t("reading")) : value instanceof Value.Text || value instanceof Value.Json ? text
                    : valueMap;
            stand(its, side, t("this key"));
        } else if (family != null) {
            familyMap.show(family);
            stand(familyMap, side, t("these keys"));
        } else {
            stick.show(room);
            now.show(room, clients);
            stand(stick, now, t("right now"));
        }
    }

    private void view(View wanted) {
        unlessWriting(() -> {
            view = wanted;
            if (wanted == View.LIVE) {
                traffic();
            }
            if (wanted == View.MEMORY && stale) {
                read();
            }
            draw();
        });
    }

    /** One step back; from the memory, to the map of all the databases. */
    @Override
    protected void back() {
        unlessWriting(() -> {
            if (view != View.MEMORY) {
                view(View.MEMORY);
                return;
            }
            tell("", null);
            if (key != null) {
                Family its = family;
                shut();
                family = its != null && !its.alone() ? its : null;
                if (family != null) {
                    open(family);
                    return;
                }
                if (!pattern.equals("*") && room.families().size() <= 1) {
                    find("");
                    return;
                }
            } else if (family != null) {
                family = null;
            } else if (!pattern.equals("*")) {
                find("");
                return;
            } else {
                hands.leave();
                return;
            }
            if (stale) {
                read();
            }
            draw();
        });
    }

    /** What was typed and not saved is not lost without a word. */
    private void unlessWriting(Runnable go) {
        if (view != View.MEMORY || key == null || !text.dirty() || text.getScene() == null) {
            go.run();
            return;
        }
        hands.show(new SureSheet(t("not saved"), short0(key.name()), t("changed here"), t("as it was"), t("leave it"), "", hands::hide, sheet -> {
            hands.hide();
            shut();
            go.run();
        }));
    }

    private void shut() {
        key = null;
        value = null;
        kept = "";
        picked = -1;
        text.show(new Value.Text(new byte[0]), 0);
    }

    // Its keys

    private void base(int index) {
        base = index;
        family = null;
        shut();
        most = KEYS;
        known.clear();
        read();
    }

    /** Looks for keys by their name, or a part of it. */
    private void find(String typed) {
        String its = typed.strip();
        find.setText(its);
        view = View.MEMORY;
        String wanted = its.isEmpty() ? "*" : its.matches(".*[*?\\[].*") ? its : "*" + its + "*";
        family = null;
        shut();
        pattern = wanted;
        most = its.isEmpty() ? KEYS : Integer.MAX_VALUE / 2;
        if (its.isEmpty()) {
            read();
            return;
        }
        // One that is called just that is opened at once.
        int from = Math.max(0, base);
        ask(t("searching"), () -> talk.look(from, List.of(its.getBytes(StandardCharsets.UTF_8))), found -> {
            if (found.isEmpty()) {
                read();
            } else {
                pattern = "*";
                open(found.get(0), null);
            }
        });
    }

    private void open(Family its) {
        if (its.alone()) {
            open(its.keys().get(0), its);
            return;
        }
        view = View.MEMORY;
        family = its;
        key = null;
        picked = -1;
        kept = "";
        side.show("");
        draw();
    }

    private Family home(Key key) {
        return room.families().stream().filter(one -> one.keys().contains(key)).findFirst().orElseGet(() -> new Family(key.name(), List.of(key)));
    }

    private void open(Key its, Family from) {
        view = View.MEMORY;
        key = its;
        family = from == null ? home(its) : from;
        value = null;
        kept = "";
        picked = -1;
        side.show("");
        draw();
        value(its, 0, -1);
    }

    private record Looked(Key key, Value value, String kept) {
    }

    /** Reads the key again. @param least how many of its entries at least; @param pick the one to stay on */
    private void value(Key its, int least, int pick) {
        int from = Math.max(0, base);
        ask(t("reading"), () -> look(from, its, least), looked -> {
            if (its.equals(key)) {
                shown(looked, pick);
            }
        });
    }

    private Looked look(int from, Key its, int least) {
        List<Key> now = talk.look(from, List.of(its.raw()));
        if (now.isEmpty()) {
            return new Looked(its, new Value.Gone(), "");
        }
        Key one = now.get(0);
        Value all = talk.value(from, one, null);
        while (size(all) < least && next(all) != null && !closed) {
            Value more = joined(all, talk.value(from, one, next(all)));
            if (size(more) == size(all)) {
                break;
            }
            all = more;
        }
        return new Looked(one, all, talk.kept(from, one));
    }

    private void shown(Looked looked, int pick) {
        if (looked.value() instanceof Value.Gone) {
            Family its = family;
            keys = keys.stream().filter(one -> !one.equals(looked.key())).toList();
            room = room(room.whole());
            shut();
            family = its == null ? null : room.family(its.pattern());
            if (family != null && family.alone()) {
                family = null;
            }
            tell(t("{0} is not there any more", short0(looked.key().name())), last);
            if (family != null) {
                side.show("");
            }
            draw();
            return;
        }
        boolean fresh = value == null;
        key = looked.key();
        value = looked.value();
        kept = looked.kept();
        replace(looked.key());
        picked = pick < size(value) ? pick : -1;
        if (value instanceof Value.Text || value instanceof Value.Json) {
            text.show(value, value instanceof Value.Text && key.bytes() > RedisTalk.TEXT ? key.bytes() : 0);
        } else {
            valueMap.show(value, DataSigns.colour(key.kind()), fresh);
            valueMap.pick(picked);
        }
        side.show(kept);
        draw();
    }

    /** One of the keys that were read is another one now, or one more. */
    private void replace(Key its) {
        List<Key> all = new ArrayList<>(keys);
        int at = all.indexOf(its);
        if (at >= 0) {
            all.set(at, its);
        } else {
            all.add(its);
        }
        keys = List.copyOf(all);
        room = room(room.whole());
        family = home(its);
    }

    private void pick(int at) {
        picked = at;
        valueMap.pick(at);
        side.entry();
    }

    private void more() {
        Key its = key;
        Value first = value;
        String place = next(first);
        if (place == null) {
            return;
        }
        int from = Math.max(0, base);
        ask(t("reading"), () -> talk.value(from, its, place), more -> {
            if (its.equals(key) && value == first) {
                value = joined(first, more);
                valueMap.show(value, DataSigns.colour(key.kind()), false);
            }
        });
    }

    static int size(Value value) {
        return switch (value) {
            case Value.Fields its -> its.all().size();
            case Value.Items its -> its.all().size();
            case Value.Members its -> its.all().size();
            case Value.Ranks its -> its.all().size();
            case Value.Entries its -> its.all().size();
            default -> 0;
        };
    }

    /** Where the reading goes on, null once all of it was read. */
    static String next(Value value) {
        return switch (value) {
            case Value.Fields its when !its.next().equals("0") -> its.next();
            case Value.Members its when !its.next().equals("0") -> its.next();
            case Value.Items its when its.from() + its.all().size() < its.total() -> String.valueOf(its.from() + its.all().size());
            case Value.Ranks its when its.from() + its.all().size() < its.total() -> String.valueOf(its.from() + its.all().size());
            case Value.Entries its when !its.all().isEmpty() && its.all().size() < its.total() -> its.all().get(its.all().size() - 1).id();
            default -> null;
        };
    }

    static Value joined(Value one, Value more) {
        if (one instanceof Value.Fields a && more instanceof Value.Fields b) {
            // Read in pieces while it changes, the same one may come twice.
            Map<String, Value.Pair> all = new java.util.LinkedHashMap<>();
            java.util.stream.Stream.concat(a.all().stream(), b.all().stream())
                    .forEach(its -> all.put(new String(its.name(), StandardCharsets.ISO_8859_1), its));
            return new Value.Fields(List.copyOf(all.values()), b.total(), b.next());
        }
        if (one instanceof Value.Members a && more instanceof Value.Members b) {
            Map<String, byte[]> all = new java.util.LinkedHashMap<>();
            java.util.stream.Stream.concat(a.all().stream(), b.all().stream())
                    .forEach(its -> all.put(new String(its, StandardCharsets.ISO_8859_1), its));
            return new Value.Members(List.copyOf(all.values()), b.total(), b.next());
        }
        if (one instanceof Value.Items a && more instanceof Value.Items b) {
            return new Value.Items(both(a.all(), b.all()), a.from(), b.total());
        }
        if (one instanceof Value.Ranks a && more instanceof Value.Ranks b) {
            return new Value.Ranks(both(a.all(), b.all()), a.from(), b.total());
        }
        if (one instanceof Value.Entries a && more instanceof Value.Entries b) {
            // It goes on from the last one that was read, which comes again.
            return new Value.Entries(both(a.all(), b.all().stream().filter(its -> a.all().stream().noneMatch(one0 -> one0.id().equals(its.id())))
                    .toList()),
                    b.total(), b.groups());
        }
        return more;
    }

    private static <T> List<T> both(List<T> one, List<T> other) {
        List<T> all = new ArrayList<>(one);
        all.addAll(other);
        return all;
    }

    // Changing

    private void tell(String words, Undo undo) {
        last = undo;
        told = words;
        say(words, undo != null && undo.possible() ? () -> undo(undo) : null);
    }

    private void undo(Undo its) {
        ask(t("putting it back"), () -> {
            talk.undo(its);
            return true;
        }, gone -> {
            commands.answers().undone(its);
            if (its == last) {
                tell(Words.context("redis", "put back"), null);
            }
            stale = true;
            if (view == View.MEMORY) {
                Key open = key;
                read();
                if (open != null) {
                    value = null;
                    picked = -1;
                    text.show(new Value.Text(new byte[0]), 0);
                }
            }
        }, why -> {
            if (its == last) {
                tell(told, its);
            }
            hands.notice(why, true);
        });
    }

    @Override
    public void change(String said, List<List<byte[]>> commands, int pick) {
        Key its = key;
        int from = Math.max(0, base);
        int least = value == null ? 0 : Math.max(size(value), pick + 1);
        side.setDisable(true);
        ask(t("sending"), () -> {
            Undo undo = talk.change(from, said, List.of(its.raw()), commands, RedisTalk.keeps(List.of(its)));
            return new Object[] {undo, look(from, its, least)};
        }, both -> {
            side.setDisable(false);
            tell(said, (Undo) both[0]);
            if (its.equals(key)) {
                shown((Looked) both[1], pick);
            }
        }, why -> {
            side.setDisable(false);
            text.busy(false);
            hands.notice(why, true);
        });
    }

    /** A text goes over the one there was, and ends when that one did. */
    private void write(String typed) {
        List<List<byte[]>> all = new ArrayList<>();
        if (value instanceof Value.Json) {
            all.add(RedisTalk.about("JSON.SET", key.raw(), "$", typed));
        } else {
            all.add(RedisTalk.about("SET", key.raw(), typed));
            if (!key.stays()) {
                all.add(RedisTalk.about("PEXPIREAT", key.raw(), System.currentTimeMillis() + key.left()));
            }
        }
        change(t("{0} written", short0(key.name())), all, -1);
    }

    @Override
    public void rename(String name) {
        moved(name, t("{0} is called {1} now", short0(key.name()), short0(name)), (its, raw) ->
                List.of(RedisTalk.about("RENAME", its.raw(), (Object) raw)));
    }

    @Override
    public void copy(String name) {
        int from = Math.max(0, base);
        moved(name, t("{0} copied", short0(key.name())), (its, raw) -> {
            RedisTalk.Whole whole = talk.wholes(from, List.of(its), () -> false).get(0);
            return List.of(RedisTalk.about("RESTORE", raw, Math.max(0, whole.left()), whole.dump()));
        });
    }

    private void moved(String name, String said, java.util.function.BiFunction<Key, byte[], List<List<byte[]>>> how) {
        Key its = key;
        byte[] raw = name.getBytes(StandardCharsets.UTF_8);
        int from = Math.max(0, base);
        side.setDisable(true);
        ask(t("sending"), () -> {
            if (!talk.look(from, List.of(raw)).isEmpty()) {
                throw new IllegalStateException(t("{0} is there already", short0(name)));
            }
            Undo undo = talk.change(from, said, List.of(its.raw(), raw), how.apply(its, raw), RedisTalk.keeps(List.of(its)));
            return new Object[] {undo, talk.look(from, List.of(its.raw(), raw))};
        }, both -> {
            side.setDisable(false);
            tell(said, (Undo) both[0]);
            @SuppressWarnings("unchecked") List<Key> now = (List<Key>) both[1];
            keys = java.util.stream.Stream.concat(keys.stream().filter(one -> !one.equals(its)), now.stream()).toList();
            room = room(room.whole());
            open(now.get(now.size() - 1), null);
        }, why -> {
            side.setDisable(false);
            hands.notice(why, true);
        });
    }

    /** Every key of the family, those that were not read included. */
    private List<Key> all(Family its, int from) {
        if (room.whole() && pattern.equals("*")) {
            return its.keys();
        }
        return talk.sample(from, its.sought(), Integer.MAX_VALUE, read -> { }, () -> closed).keys().stream().filter(one -> its.has(one.name()))
                .toList();
    }

    /** Does the same to all the keys of the family, once somebody saw how many they are. */
    private void each(String title, String then, String word, boolean end, String said, java.util.function.Function<Key, List<byte[]>> how) {
        Family its = family;
        int from = Math.max(0, base);
        ask(t("counting them"), () -> all(its, from), all -> {
            if (all.isEmpty()) {
                read();
                return;
            }
            boolean keeps = RedisTalk.keeps(all);
            String name = its.pattern();
            hands.show(new SureSheet(title, name, DataWords.keys(all.size()), then, word, end && !keeps ? name : "", hands::hide, sheet ->
                    ask(t("sending"), () -> {
                if (keeps) {
                    return talk.change(from, said, all.stream().map(Key::raw).toList(), all.stream().map(how).toList());
                }
                // Too many to be kept: a part after the other, so that nobody waits behind them.
                for (int at = 0; at < all.size() && !closed; at += CHUNK) {
                    List<Key> some = all.subList(at, Math.min(all.size(), at + CHUNK));
                    talk.change(from, said, some.stream().map(Key::raw).toList(), some.stream().map(how).toList(), false);
                }
                return null;
            }, undo -> {
                hands.hide();
                tell(said, undo);
                family = end ? null : family;
                read();
            }, sheet::failed)));
        });
    }

    @Override
    public void ends(long seconds) {
        java.util.function.Function<Key, List<byte[]>> how = one -> seconds <= 0 ? RedisTalk.about("PERSIST", one.raw())
                : RedisTalk.about("EXPIRE", one.raw(), seconds);
        String then = seconds <= 0 ? t("they stay") : t("gone in {0}", DataWords.lasts(seconds));
        if (key != null) {
            change(seconds <= 0 ? Words.context("redis", "{0} stays", short0(key.name()))
                    : t("{0} ends in {1}", short0(key.name()), DataWords.lasts(seconds)), List.of(how.apply(key)), picked);
        } else {
            each(t("when they end"), then, t("set it"), false, seconds <= 0 ? Words.context("redis", "{0} stays", family.pattern())
                    : t("{0} ends in {1}", family.pattern(),
                    DataWords.lasts(seconds)), how);
        }
    }

    @Override
    public void delete() {
        if (key == null) {
            each(t("delete {0}", family.pattern()), DataWords.keys(0), t("delete them"), true, t("{0} deleted", family.pattern()), one ->
                    RedisTalk.about("DEL", one.raw()));
            return;
        }
        String said = t("{0} deleted", short0(key.name()));
        List<List<byte[]>> gone = List.of(RedisTalk.about("DEL", key.raw()));
        if (RedisTalk.keeps(List.of(key))) {
            change(said, gone, -1);
        } else {
            hands.show(new SureSheet(t("delete {0}", short0(key.name())), short0(key.name()), com.kubo.ui.Figures.bytes(key.bytes()), t("gone"),
                    t("delete it"),
                    short0(key.name()), hands::hide, sheet -> {
                        hands.hide();
                        change(said, gone, -1);
                    }));
        }
    }

    private void create() {
        KeySheet[] sheet = new KeySheet[1];
        boolean json = held.redis().info().keySet().stream().anyMatch(one -> one.toLowerCase(java.util.Locale.ROOT).contains("rejson"))
                || room.families().stream().anyMatch(one -> one.kind() == Key.Kind.JSON);
        int from = Math.max(0, base);
        sheet[0] = new KeySheet(family == null ? "" : family.pattern(), family == null ? Key.Kind.TEXT : family.kind(), json, hands::hide,
                (name, all) -> {
            byte[] raw = name.getBytes(StandardCharsets.UTF_8);
            ask(t("sending"), () -> {
                if (!talk.look(from, List.of(raw)).isEmpty()) {
                    throw new IllegalStateException(t("{0} is there already", short0(name)));
                }
                Undo undo = talk.change(from, t("{0} made", short0(name)), List.of(raw), all);
                return new Object[] {undo, talk.look(from, List.of(raw)).get(0)};
            }, both -> {
                hands.hide();
                tell(t("{0} made", short0(name)), (Undo) both[0]);
                Key made = (Key) both[1];
                keys = java.util.stream.Stream.concat(keys.stream(), java.util.stream.Stream.of(made)).toList();
                room = room(room.whole());
                view = View.MEMORY;
                open(made, null);
            }, sheet[0]::failed);
        });
        hands.show(sheet[0]);
    }

    private void empty() {
        EmptySheet[] sheet = new EmptySheet[1];
        int from = Math.max(0, base);
        sheet[0] = new EmptySheet(room, hands::hide, all -> ask(t("sending"), () -> {
            talk.empty(from, all);
            return true;
        }, gone -> {
            hands.hide();
            family = null;
            shut();
            tell(t("everything deleted"), null);
            read();
        }, why -> sheet[0].failed(why)));
        hands.show(sheet[0]);
    }

    // Files of this computer

    private File chosen(String title, String name) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("Redis JSON", "*.json"),
                new FileChooser.ExtensionFilter(t("all files"), "*.*"));
        if (name != null) {
            chooser.setInitialFileName(name.replaceAll("[^A-Za-z0-9._-]+", "-").replaceAll("^-|-$", "") + ".json");
            return chooser.showSaveDialog(getScene().getWindow());
        }
        return chooser.showOpenDialog(getScene().getWindow());
    }

    @Override
    public void export() {
        String name = key != null ? key.name() : family.pattern();
        File file = chosen(t("save on this computer"), name);
        if (file == null) {
            return;
        }
        Key one = key;
        Family its = family;
        int from = Math.max(0, base);
        ask(t("reading"), () -> {
            List<Key> all = one != null ? List.of(one) : all(its, from);
            List<RedisPaper.Sheet> sheets = new ArrayList<>();
            Map<String, RedisTalk.Whole> wholes = new HashMap<>();
            talk.wholes(from, all, () -> closed).forEach(whole -> wholes.put(whole.name(), whole));
            for (Key each : all) {
                // As somebody reads them when they are few; whole, as Redis writes them, whatever they are.
                Value shown = all.size() > 200 || each.kind() == Key.Kind.OTHER ? null : look(from, each, Integer.MAX_VALUE).value();
                if (wholes.containsKey(each.name())) {
                    sheets.add(new RedisPaper.Sheet(each, shown instanceof Value.Gone ? null : shown, wholes.get(each.name())));
                }
            }
            try {
                Files.write(file.toPath(), RedisPaper.write(from, sheets));
            } catch (IOException broken) {
                throw new IllegalStateException(broken.getMessage(), broken);
            }
            return sheets.size();
        }, many -> tell(t("{0} in {1}", DataWords.keys(many), file.getName()), null));
    }

    /** Puts the keys of a file back. */
    private void bring() {
        File file = chosen(t("import"), null);
        if (file != null) {
            bring(file);
        }
    }

    void bring(File file) {
        int from = Math.max(0, base);
        ask(t("reading"), () -> {
            try {
                List<RedisPaper.Made> all = RedisPaper.read(Files.readAllBytes(file.toPath()));
                return new Object[] {all, talk.look(from, all.stream().map(RedisPaper.Made::name).toList())};
            } catch (IOException | IllegalArgumentException broken) {
                throw new IllegalStateException(broken.getMessage(), broken);
            }
        }, both -> {
            @SuppressWarnings("unchecked") List<RedisPaper.Made> all = (List<RedisPaper.Made>) both[0];
            @SuppressWarnings("unchecked") List<Key> there = (List<Key>) both[1];
            if (all.isEmpty()) {
                hands.notice(t("no key in this file"), true);
                return;
            }
            boolean keeps = RedisTalk.keeps(there) && all.size() <= 5_000;
            String said = t("{0} from {1}", DataWords.keys(all.size()), file.getName());
            hands.show(new SureSheet(t("import"), held.store().called(), there.isEmpty() ? t("none of them there")
                    : t("{0} of them there", DataWords.many(there.size())),
                    there.isEmpty() ? t("{0} more", DataWords.keys(all.size())) : t("{0} replaced", DataWords.many(there.size())), t("import"),
                    keeps || there.isEmpty() ? "" : held.store().called(), hands::hide, sheet -> ask(t("sending"), () -> {
                        if (keeps) {
                            return talk.change(from, said, all.stream().map(RedisPaper.Made::name).toList(),
                                    all.stream().flatMap(one -> one.commands().stream()).toList());
                        }
                        for (int at = 0; at < all.size() && !closed; at += CHUNK) {
                            List<RedisPaper.Made> some = all.subList(at, Math.min(all.size(), at + CHUNK));
                            talk.change(from, said, some.stream().map(RedisPaper.Made::name).toList(),
                                    some.stream().flatMap(one -> one.commands().stream()).toList(), false);
                        }
                        return null;
                    }, undo -> {
                        hands.hide();
                        tell(said, undo);
                        read();
                    }, sheet::failed)));
        });
    }

    // Commands

    private List<String> called(String typed) {
        return keys.stream().map(Key::name).filter(one -> one.startsWith(typed)).sorted().limit(40).toList();
    }

    /** The fields of a key, once they were read. */
    private List<String> fields(String of) {
        List<String> its = known.get(of);
        if (its == null) {
            known.put(of, List.of());
            Key one = keys.stream().filter(each -> each.name().equals(of) && each.kind() == Key.Kind.HASH).findFirst().orElse(null);
            if (one != null) {
                int from = Math.max(0, base);
                ask(t("reading"), () -> talk.value(from, one, null), read -> {
                    if (read instanceof Value.Fields fields) {
                        known.put(of, fields.all().stream().map(pair -> Value.shown(pair.name())).toList());
                        commands.editor().known();
                    }
                }, why -> { });
            }
            return List.of();
        }
        return its;
    }

    private void run(String line, List<Piece> pieces) {
        List<byte[]> words = pieces.stream().map(Piece::bytes).toList();
        String first = Value.shown(words.get(0)).toUpperCase(java.util.Locale.ROOT);
        String second = words.size() > 1 ? Value.shown(words.get(1)) : "";
        int from = Math.max(0, base);
        lightly(t("sending"), () -> talk.run(from, words, RedisLines.touched(pieces), line), ran -> {
            commands.answers().add(line, ran);
            if (ran.reply().refused()) {
                return;
            }
            if (first.equals("SELECT") && second.matches("\\d{1,4}")) {
                base = Integer.parseInt(second);
                family = null;
                shut();
                known.clear();
                stale = true;
            }
            RedisBook.Word word = RedisLines.word(pieces);
            if (word == null || word.act() != RedisBook.Act.READ && word.act() != RedisBook.Act.SELF) {
                stale = true;
                known.clear();
            }
        }, why -> commands.answers().failed(line, why));
    }

    // What the others ask

    @Override
    public void listen() {
        listen(10);
    }

    /** Hears every command for a while, on a line of its own. */
    private void listen(int seconds) {
        if (ears != null) {
            return;
        }
        AtomicBoolean enough = new AtomicBoolean();
        ears = enough;
        plan = null;
        deaf = "";
        heard = 0;
        LivePlan its = new LivePlan(room);
        Queue<Heard> waiting = new ConcurrentLinkedQueue<>();
        java.util.concurrent.atomic.AtomicInteger many = new java.util.concurrent.atomic.AtomicInteger();
        long from = System.nanoTime();
        hands.begin(t("listening"));
        Timeline drawn = new Timeline(new KeyFrame(javafx.util.Duration.millis(200), event -> {
            Heard one;
            int taken = 0;
            while (taken++ < 5_000 && (one = waiting.poll()) != null) {
                many.decrementAndGet();
                its.add(one);
            }
            plan = its;
            heard = Math.min(1, (System.nanoTime() - from) / 1e9 / seconds);
            if (view == View.LIVE) {
                live.show(room, plan, heard, "");
            }
        }));
        drawn.setCycleCount(Timeline.INDEFINITE);
        drawn.play();
        Thread thread = new Thread(() -> {
            String why = "";
            try {
                talk.listen(Duration.ofSeconds(seconds), one -> {
                    // More than can be drawn: what is left out is left out of the count too.
                    if (many.incrementAndGet() < 40_000) {
                        waiting.add(one);
                    } else {
                        many.decrementAndGet();
                    }
                }, () -> enough.get() || closed);
            } catch (RuntimeException failed) {
                why = failed.getMessage() == null ? t("no answer") : failed.getMessage();
            }
            String trouble = why;
            Platform.runLater(() -> {
                drawn.stop();
                hands.end();
                ears = null;
                waiting.forEach(its::add);
                plan = trouble.isEmpty() ? its : null;
                heard = -1;
                deaf = trouble;
                if (closed) {
                    return;
                }
                if (!trouble.isEmpty()) {
                    hands.notice(trouble, true);
                }
                if (view == View.LIVE) {
                    live.show(room, plan, -1, deaf);
                } else if (key != null || family != null) {
                    side.refresh();
                }
            });
        }, "kubo-redis-ears");
        thread.setDaemon(true);
        thread.start();
        if (view == View.LIVE) {
            live.show(room, its, 0, "");
        }
    }

    private void hush() {
        if (ears != null) {
            ears.set(true);
        }
    }

    /** What took long, and the channels. */
    private void traffic() {
        ask(t("reading"), () -> new Object[] {talk.slow(), talk.channels()}, both -> {
            @SuppressWarnings("unchecked") List<RedisTalk.Slow> slow = (List<RedisTalk.Slow>) both[0];
            @SuppressWarnings("unchecked") List<RedisTalk.Channel> channels = (List<RedisTalk.Channel>) both[1];
            liveSide.show(slow, channels, Instant.now());
        });
    }

    private void end(List<Client> its) {
        String who = its.get(0).name().isEmpty() ? its.get(0).address() : its.get(0).name();
        hands.show(new SureSheet(t("end a connection"), who, its.size() == 1 ? t("1 connected") : t("{0} connected", its.size()), t("cut"),
                Words.context("redis", "end it"), "", hands::hide,
                sheet -> ask(t("sending"), () -> {
                    its.forEach(talk::end);
                    return talk.clients();
                }, left -> {
                    hands.hide();
                    clients = left;
                    now.show(room, clients);
                    tell(t("{0} was cut", who), null);
                }, sheet::failed)));
    }

    // Itself

    private void save() {
        ask(t("copying"), () -> {
            talk.save();
            return talk.facts();
        }, facts -> {
            facts(facts);
            room = room(room.whole());
            tell(t("a copy goes to the disk"), null);
            draw();
        });
    }

    private void settings(SetSide.Part part) {
        if (!held.redis().known()) {
            return;
        }
        unlessWriting(() -> {
            view = View.SETTINGS;
            settings.show(room, false);
            draw();
            if (part != null) {
                settings.open(part);
            }
        });
    }

    private void apply(RedisWish wish) {
        ask(t("sending"), () -> {
            boolean written = talk.set(wish.asked());
            if (wish.changed("requirepass")) {
                String its = wish.get("requirepass");
                talk.sign("", its.isEmpty() ? null : its.toCharArray());
            }
            return new Object[] {written, talk.facts()};
        }, both -> {
            if (wish.changed("requirepass")) {
                String its = wish.get("requirepass");
                hands.password(held, its.isEmpty() ? null : its.toCharArray());
            }
            facts((RedisFacts) both[1]);
            room = room(room.whole());
            settings.show(room, true);
            settings.done(null, (Boolean) both[0]);
        }, why -> settings.done(why, false));
    }

    /** Goes to what puts it right. */
    public void cure(Flaw flaw) {
        if (!asked || room.families().isEmpty() && held.redis().keys() > 0) {
            // Once its keys are there.
            toCure = flaw;
            return;
        }
        switch (flaw.kind()) {
            case SAVE_FAILED -> save();
            case JOURNAL_FAILED -> settings(SetSide.Part.JOURNAL);
            case ASTRAY -> settings(SetSide.Part.OTHERS);
            case FULL, ENDLESS -> settings(SetSide.Part.LIMIT);
            case REFUSED -> settings(SetSide.Part.PEOPLE);
            case FORGETFUL -> settings(SetSide.Part.COPIES);
            case KEYS -> {
                view(View.LIVE);
                listen(10);
            }
            case BIG -> keys.stream().filter(one -> one.name().equals(flaw.about())).findFirst().ifPresent(one -> open(one, null));
            case ASLEEP -> room.families().stream().filter(one -> one.pattern().equals(flaw.about())).findFirst().ifPresent(this::open);
            case BEHIND -> keys.stream().filter(one -> flaw.about().startsWith(one.name() + " ")).findFirst().ifPresent(one -> open(one, null));
            case WASTED -> ask(t("tidying up"), () -> {
                talk.tidy();
                return talk.facts();
            }, facts -> {
                facts(facts);
                room = room(room.whole());
                tell(t("the memory it held for nothing is given back"), null);
                draw();
            });
            default -> hands.cure(flaw);
        }
    }

    // For the panel beside

    @Override
    public Room room() {
        return room;
    }

    @Override
    public Family family() {
        return family;
    }

    @Override
    public Key key() {
        return key;
    }

    @Override
    public Value value() {
        return value;
    }

    @Override
    public int picked() {
        return picked;
    }

    @Override
    public LivePlan heard() {
        return plan;
    }

    @Override
    public void clip(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        hands.notice(t("copied"), false);
    }
}
