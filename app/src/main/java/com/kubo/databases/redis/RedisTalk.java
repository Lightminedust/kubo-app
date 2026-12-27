package com.kubo.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.databases.line.RedisLine;
import com.kubo.databases.line.Reply;
import com.kubo.databases.line.Road;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * What Kubo asks one Redis, and what it does to it.
 *
 * <p>Before anything is changed the keys it is about are copied whole, as Redis itself writes them: any change can be taken back, which
 * Redis has no word for. The copy stays in the memory of this computer.
 *
 * <p>Methods block: they are called off the window's thread. One line is kept open, and opened again when it breaks.
 */
public final class RedisTalk implements AutoCloseable {

    /** It asks for a password, or refused the one it was given. */
    public static final class Locked extends RuntimeException {
        private final boolean tried;

        Locked(boolean tried) {
            super(tried ? t("redis refuses this password") : t("redis asks for a password"));
            this.tried = tried;
        }

        /** Whether one was given. */
        public boolean tried() {
            return tried;
        }
    }

    /** How many entries of a large value are read at once. */
    public static final int PAGE = 200;
    /** Of a text heavier than that only the start is read. */
    public static final int TEXT = 2 * 1024 * 1024;
    /** What is copied before it is changed, at most. */
    public static final long KEPT = 64L * 1024 * 1024;
    private static final int KEPT_KEYS = 20_000;
    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final Duration LONG = Duration.ofSeconds(60);
    private static final int ANSWER = 100_000;

    private final Road road;
    /** How the same thing is written in a shell, for the journal: "redis-cli", or the same in a container. */
    private final String shell;
    private final CommandService journal;
    private String user = "";
    private char[] password;
    private volatile RedisLine line;
    /** The one that only hears. */
    private volatile RedisLine listening;
    private int base = -1;
    private volatile boolean closed;
    /** How many commands Kubo sent itself, and how many there were in all, when it last asked. */
    private final java.util.concurrent.atomic.AtomicLong sent = new java.util.concurrent.atomic.AtomicLong();
    private long sentThen = -1;
    private long allThen;
    private long then;
    /** Beyond that, what Redis says of how long a key was left alone means nothing: small numbers are shared by every key that holds one. */
    private volatile long up = Long.MAX_VALUE;

    public RedisTalk(Road road, String shell, CommandService journal) {
        this.road = road;
        this.shell = shell;
        this.journal = journal;
    }

    /** Whom it signs in as from now on. The caller may wipe its own array. */
    public synchronized void sign(String user, char[] password) {
        wipe();
        this.user = user == null ? "" : user;
        this.password = password == null || password.length == 0 ? null : password.clone();
        drop();
    }

    public synchronized boolean signed() {
        return password != null;
    }

    private void wipe() {
        if (password != null) {
            Arrays.fill(password, '\0');
            password = null;
        }
    }

    private void drop() {
        if (line != null) {
            line.close();
            line = null;
        }
        base = -1;
    }

    @Override
    public void close() {
        closed = true;
        RedisLine its = line;
        if (its != null) {
            // Whoever is waiting for an answer is let go at once.
            its.close();
        }
        synchronized (this) {
            drop();
            wipe();
        }
    }

    // Asking

    private RedisLine opened() throws IOException {
        RedisLine fresh = new RedisLine(road.open());
        try {
            if (password != null) {
                byte[] secret = bytes(password);
                List<byte[]> words = new ArrayList<>(List.of(utf("AUTH")));
                if (!user.isEmpty()) {
                    words.add(utf(user));
                }
                words.add(secret);
                Reply said = fresh.ask(WAIT, List.of(words)).get(0);
                Arrays.fill(secret, (byte) 0);
                // One that has no password says so: it lets everybody in.
                if (said.refused() && !said.text().contains("without any password") && !said.text().contains("no password is set")) {
                    throw new Locked(true);
                }
            }
            Reply ping = fresh.ask(WAIT, "PING");
            if (ping.refused() && ping.text().startsWith("NOAUTH")) {
                throw new Locked(false);
            }
            if (ping.refused() && !ping.text().startsWith("LOADING") && !ping.text().startsWith("MASTERDOWN") && !ping.text().startsWith("NOPERM")) {
                throw new IOException(ping.text());
            }
            fresh.ask(WAIT, "CLIENT", "SETNAME", "kubo");
            return fresh;
        } catch (IOException | RuntimeException refused) {
            fresh.close();
            throw refused;
        }
    }

    /** Asks several things in one trip, of the database {@code db}, or of the whole when it is negative. */
    private synchronized List<Reply> ask(int db, Duration within, List<List<byte[]>> questions, boolean reading) {
        for (int time = 1; ; time++) {
            if (closed) {
                throw new IllegalStateException(t("cancelled"));
            }
            boolean old = line != null && line.open();
            try {
                if (!old) {
                    drop();
                    line = opened();
                }
                if (db >= 0 && base != db) {
                    Reply said = line.ask(WAIT, "SELECT", String.valueOf(db));
                    if (said.refused() && db != 0) {
                        throw new IllegalStateException(said.text());
                    }
                    base = db;
                }
                sent.addAndGet(questions.size());
                return line.ask(within, questions);
            } catch (IOException broken) {
                drop();
                // A line left alone for long is closed by the server: what only reads is asked again on another.
                if (reading && old && time == 1 && !closed) {
                    continue;
                }
                throw new IllegalStateException(broken.getMessage() == null ? t("redis did not answer") : broken.getMessage(), broken);
            }
        }
    }

    private Reply one(int db, boolean reading, String... words) {
        return ask(db, WAIT, List.of(words(words)), reading).get(0);
    }

    static List<byte[]> words(String... words) {
        return Arrays.stream(words).map(RedisTalk::utf).toList();
    }

    private static List<byte[]> words(String word, byte[] key, Object... more) {
        List<byte[]> all = new ArrayList<>(List.of(utf(word), key));
        for (Object one : more) {
            all.add(one instanceof byte[] raw ? raw : utf(String.valueOf(one)));
        }
        return all;
    }

    private static byte[] utf(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] bytes(char[] text) {
        java.nio.ByteBuffer its = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(text));
        byte[] all = new byte[its.remaining()];
        its.get(all);
        Arrays.fill(its.array(), (byte) 0);
        return all;
    }

    /** What was asked, in the journal of the session: as somebody would type it, without what came back. */
    private void note(Instant at, int db, String said, boolean went, String why, boolean typed) {
        if (journal != null) {
            String command = shell + (db > 0 ? " -n " + db : "") + " " + said;
            journal.add(new CommandEntry(at, command, false, went ? 0 : 1, "", why, Duration.between(at, Instant.now())), CommandService.Origin.REDIS,
                    typed);
        }
    }

    private static String told(List<byte[]> words) {
        StringBuilder all = new StringBuilder();
        String first = Value.shown(words.get(0)).toUpperCase(java.util.Locale.ROOT);
        for (int i = 0; i < words.size(); i++) {
            String word = Value.shown(words.get(i));
            boolean secret = i > 0 && (first.equals("AUTH") || first.equals("HELLO") || first.equals("ACL") && word.startsWith(">")
                    || first.equals("CONFIG") && i == 3 && Value.shown(words.get(2)).contains("pass"));
            word = secret ? "***" : word.length() > 120 ? word.substring(0, 117) + "..." : word;
            all.append(i == 0 ? "" : " ").append(word.matches("[A-Za-z0-9_.:/@*+=,-]+") ? word : "\""
                    + word.replace("\"", "\\\"").replace("\n", "\\n") + "\"");
        }
        return all.toString();
    }

    // Itself

    /** What it says of itself. Throws {@link Locked} when it asks for a password. */
    public RedisFacts facts() {
        List<Reply> said = ask(-1, WAIT, List.of(words("INFO", "all"), words("CONFIG", "GET", "*")), true);
        Reply info = said.get(0);
        if (info.refused()) {
            if (info.text().startsWith("NOAUTH")) {
                throw new Locked(false);
            }
            // One that is rented may only know the shorter word.
            info = one(-1, true, "INFO");
            if (info.refused()) {
                throw new IllegalStateException(info.text());
            }
        }
        RedisFacts facts = RedisFacts.of(info.text(), said.get(1).list().stream().map(Reply::text).toList(), Instant.now());
        up = facts.policy().contains("lru") || facts.uptime() == 0 ? Long.MAX_VALUE : facts.uptime() + 60;
        return facts;
    }

    /** How many lines to it are open now: they count among those that are connected. */
    public int lines() {
        RedisLine its = line;
        RedisLine ear = listening;
        return (its != null && its.open() ? 1 : 0) + (ear != null && ear.open() ? 1 : 0);
    }

    /** How many commands a second the others asked since the last time this was asked, without Kubo's own; -1 the first time. */
    public long rate(RedisFacts facts) {
        long all = facts.figure("total_commands_processed");
        long now = System.nanoTime();
        long own = sent.get();
        long rate = -1;
        if (sentThen >= 0 && now > then && all >= allThen) {
            rate = Math.max(0, Math.round((all - allThen - (own - sentThen)) * 1e9 / (now - then)));
        }
        sentThen = own;
        allThen = all;
        then = now;
        return rate;
    }

    // Its keys

    /**
     * Some of the keys, or all of them.
     *
     * @param total how many the database has
     * @param whole whether none was left out
     */
    public record Sample(int base, String pattern, List<Key> keys, long total, boolean whole) {

        public static final Sample NOTHING = new Sample(0, "*", List.of(), 0, false);

        public Sample {
            keys = List.copyOf(keys);
        }
    }

    /**
     * Reads keys without ever stopping Redis, which {@code KEYS} does: a few at a time, with what each holds, weighs and how long it stays.
     *
     * @param most how many at most
     */
    public Sample sample(int db, String pattern, int most, IntConsumer read, BooleanSupplier enough) {
        Instant at = Instant.now();
        String match = pattern.isBlank() ? "*" : pattern;
        long total = one(db, true, "DBSIZE").figure();
        java.util.LinkedHashSet<Key> all = new java.util.LinkedHashSet<>();
        String cursor = "0";
        // A pattern few keys answer to is looked for through all of them: a page may bring nothing.
        int step = match.equals("*") ? 1_000 : 5_000;
        do {
            Reply page = one(db, true, "SCAN", cursor, "MATCH", match, "COUNT", String.valueOf(step));
            if (page.refused()) {
                throw new IllegalStateException(page.text());
            }
            cursor = page.list().get(0).text();
            all.addAll(look(db, page.list().get(1).list().stream().map(Reply::bytes).toList()));
            read.accept(all.size());
        } while (!cursor.equals("0") && all.size() < most && !enough.getAsBoolean());
        note(at, db, "SCAN 0 MATCH " + match + "  # " + all.size(), true, "", false);
        return new Sample(db, match, new ArrayList<>(all), total, cursor.equals("0"));
    }

    /** What these are now; those that are gone are left out. */
    public List<Key> look(int db, List<byte[]> names) {
        if (names.isEmpty()) {
            return List.of();
        }
        List<List<byte[]>> asked = new ArrayList<>(names.size() * 4);
        for (byte[] name : names) {
            asked.add(words("TYPE", name));
            asked.add(words("PTTL", name));
            asked.add(List.of(utf("MEMORY"), utf("USAGE"), name));
            asked.add(List.of(utf("OBJECT"), utf("IDLETIME"), name));
        }
        List<Reply> said = ask(db, LONG, asked, true);
        List<Key> all = new ArrayList<>(names.size());
        for (int i = 0; i < names.size(); i++) {
            String type = said.get(4 * i).text();
            Reply left = said.get(4 * i + 1);
            Reply idle = said.get(4 * i + 3);
            if (type.equals("none") || left instanceof Reply.Figure figure && figure.value() == -2) {
                continue;
            }
            all.add(new Key(Value.shown(names.get(i)), names.get(i), type, left.figure(), said.get(4 * i + 2).figure(),
                    idle instanceof Reply.Figure figure && figure.value() <= up ? figure.value() : -1));
        }
        return all;
    }

    /** What a key holds, from this place: the number of an item, or where the last part ended. */
    public Value value(int db, Key key, String from) {
        byte[] name = key.raw();
        String place = from == null || from.isEmpty() ? "0" : from;
        long first = place.matches("\\d{1,18}") ? Long.parseLong(place) : 0;
        String count = String.valueOf(PAGE);
        List<List<byte[]>> asked = switch (key.kind()) {
            case TEXT -> List.of(key.bytes() > TEXT ? words("GETRANGE", name, 0, 100_000) : words("GET", name));
            case JSON -> List.of(words("JSON.GET", name));
            case HASH -> List.of(words("HSCAN", name, place, "COUNT", count), words("HLEN", name));
            case SET -> List.of(words("SSCAN", name, place, "COUNT", count), words("SCARD", name));
            case LIST -> List.of(words("LRANGE", name, first, first + PAGE - 1), words("LLEN", name));
            case RANKED -> List.of(words("ZREVRANGE", name, first, first + PAGE - 1, "WITHSCORES"), words("ZCARD", name));
            case STREAM -> List.of(words("XREVRANGE", name, place.equals("0") ? "+" : place, "-", "COUNT", count), words("XLEN", name),
                    List.of(utf("XINFO"), utf("GROUPS"), name));
            case OTHER -> List.of(words("TYPE", name));
        };
        List<Reply> said = ask(db, LONG, asked, true);
        Reply its = said.get(0);
        if (its.refused()) {
            throw new IllegalStateException(its.text());
        }
        long total = said.size() > 1 ? said.get(1).figure() : 0;
        if (its.nothing() || said.size() > 1 && total == 0) {
            return new Value.Gone();
        }
        return switch (key.kind()) {
            case TEXT -> new Value.Text(its.bytes());
            case JSON -> new Value.Json(its.text());
            case HASH -> new Value.Fields(pairs(its.list().get(1).list()), total, its.list().get(0).text());
            case SET -> new Value.Members(its.list().get(1).list().stream().map(Reply::bytes).toList(), total, its.list().get(0).text());
            case LIST -> new Value.Items(its.list().stream().map(Reply::bytes).toList(), first, total);
            case RANKED -> {
                List<Value.Rank> all = new ArrayList<>();
                List<Reply> each = its.list();
                for (int i = 0; i + 1 < each.size(); i += 2) {
                    all.add(new Value.Rank(each.get(i).bytes(), score(each.get(i + 1).text())));
                }
                yield new Value.Ranks(all, first, total);
            }
            case STREAM -> new Value.Entries(its.list().stream().map(one ->
                    new Value.Entry(one.list().get(0).text(), pairs(one.list().get(1).list())))
                    .toList(), total, groups(said.get(2)));
            case OTHER -> its.text().equals("none") ? new Value.Gone() : new Value.Other(its.text());
        };
    }

    private static double score(String text) {
        return switch (text) {
            case "inf", "+inf" -> Double.POSITIVE_INFINITY;
            case "-inf" -> Double.NEGATIVE_INFINITY;
            default -> Double.parseDouble(text);
        };
    }

    private static List<Value.Pair> pairs(List<Reply> each) {
        List<Value.Pair> all = new ArrayList<>(each.size() / 2);
        for (int i = 0; i + 1 < each.size(); i += 2) {
            all.add(new Value.Pair(each.get(i).bytes(), each.get(i + 1).bytes()));
        }
        return all;
    }

    private static List<Value.Group> groups(Reply said) {
        List<Value.Group> all = new ArrayList<>();
        for (Reply group : said.list()) {
            java.util.Map<String, Reply> its = new java.util.HashMap<>();
            List<Reply> each = group.list();
            for (int i = 0; i + 1 < each.size(); i += 2) {
                its.put(each.get(i).text(), each.get(i + 1));
            }
            Reply behind = its.getOrDefault("lag", Reply.NOTHING);
            all.add(new Value.Group(its.getOrDefault("name", Reply.NOTHING).text(), (int) its.getOrDefault("consumers", Reply.NOTHING).figure(),
                    its.getOrDefault("pending", Reply.NOTHING).figure(), behind.nothing() ? -1 : behind.figure(),
                    its.getOrDefault("last-delivered-id", Reply.NOTHING).text()));
        }
        return all;
    }

    /** How Redis keeps it, such as "listpack" for a small hash. */
    public String kept(int db, Key key) {
        Reply said = ask(db, WAIT, List.of(List.of(utf("OBJECT"), utf("ENCODING"), key.raw())), true).get(0);
        return said.refused() ? "" : said.text();
    }

    // Changing

    /** One key as it was. @param whole as Redis writes it, null when it was not there; @param left how long it still had */
    private record Copy(byte[] key, byte[] whole, long left) {
    }

    /** What a change can be taken back with. */
    public static final class Undo {
        private final int base;
        private final String said;
        private final List<Copy> copies;

        private Undo(int base, String said, List<Copy> copies) {
            this.base = base;
            this.said = said;
            this.copies = copies;
        }

        /** What was done, in a few words. */
        public String said() {
            return said;
        }

        /** False when there was too much of it to keep a copy. */
        public boolean possible() {
            return copies != null;
        }
    }

    /** Whether as much can be taken back. */
    public static boolean keeps(Collection<Key> keys) {
        return keys.size() <= KEPT_KEYS && keys.stream().mapToLong(Key::bytes).sum() <= KEPT;
    }

    /**
     * Does something to these keys, all of it or nothing, and gives back what takes it back.
     *
     * @param said    what is done, in a few words
     * @param touched every key it may change, those it makes included
     */
    public Undo change(int db, String said, List<byte[]> touched, List<List<byte[]>> commands) {
        return change(db, said, touched, commands, true);
    }

    /** @param kept false when they are too many or too heavy for a copy of them to be kept */
    public Undo change(int db, String said, List<byte[]> touched, List<List<byte[]>> commands, boolean kept) {
        Instant at = Instant.now();
        boolean keep = kept && touched.size() <= KEPT_KEYS;
        List<Copy> copies = keep ? copies(db, touched) : null;
        List<List<byte[]>> all = new ArrayList<>(commands.size() + 2);
        boolean together = commands.size() > 1;
        if (together) {
            all.add(words("MULTI"));
        }
        all.addAll(commands);
        if (together) {
            all.add(words("EXEC"));
        }
        List<Reply> answers = ask(db, LONG, all, false);
        String why = refusal(answers);
        String first = told(commands.get(0)) + (commands.size() > 1 ? "  # × " + commands.size() : "");
        note(at, db, first, why.isEmpty(), why, false);
        if (!why.isEmpty()) {
            throw new IllegalStateException(why);
        }
        return new Undo(db, said, copies);
    }

    private static String refusal(List<Reply> answers) {
        // What broke the whole first, then the whole that says only that it broke.
        for (Reply one : answers) {
            if (one.refused()) {
                return plain(one.text());
            }
            for (Reply inside : one.list()) {
                if (inside.refused()) {
                    return plain(inside.text());
                }
            }
        }
        return "";
    }

    /** What Redis says of what it refuses, without its code. */
    public static String plain(String said) {
        return said.replaceFirst("^ERR ", "");
    }

    private List<Copy> copies(int db, List<byte[]> keys) {
        List<List<byte[]>> asked = new ArrayList<>(keys.size() * 2);
        for (byte[] key : keys) {
            asked.add(words("DUMP", key));
            asked.add(words("PTTL", key));
        }
        List<Reply> said = ask(db, LONG, asked, true);
        List<Copy> all = new ArrayList<>(keys.size());
        for (int i = 0; i < keys.size(); i++) {
            Reply whole = said.get(2 * i);
            if (whole.refused()) {
                return null;
            }
            all.add(new Copy(keys.get(i), whole.nothing() ? null : whole.bytes(), said.get(2 * i + 1).figure()));
        }
        return all;
    }

    /** Puts everything back as it was before the change. */
    public void undo(Undo undo) {
        if (!undo.possible()) {
            throw new IllegalStateException(t("no copy of it was kept"));
        }
        Instant at = Instant.now();
        List<List<byte[]>> all = new ArrayList<>();
        for (Copy copy : undo.copies) {
            all.add(words("UNLINK", copy.key()));
            if (copy.whole() != null) {
                all.add(words("RESTORE", copy.key(), Math.max(0, copy.left()), copy.whole()));
            }
        }
        String why = refusal(ask(undo.base, LONG, all, false));
        note(at, undo.base, "RESTORE  # × " + undo.copies.size(), why.isEmpty(), why, false);
        if (!why.isEmpty()) {
            throw new IllegalStateException(why);
        }
    }

    /** What somebody typed, word for word. What it touches is copied first when that is known. */
    public record Ran(Reply reply, Undo undo, Duration took) {
    }

    /** @param touched the keys it changes, empty when it only reads or when nobody knows */
    public Ran run(int db, List<byte[]> command, List<byte[]> touched, String said) {
        Instant at = Instant.now();
        List<Copy> copies = touched.isEmpty() ? null : copies(db, touched);
        Instant from = Instant.now();
        Reply reply = ask(db, LONG, List.of(command), false).get(0);
        Duration took = Duration.between(from, Instant.now());
        note(at, db, told(command), !reply.refused(), reply.refused() ? reply.text() : "", true);
        String first = Value.shown(command.get(0));
        if (first.equalsIgnoreCase("SELECT") || first.equalsIgnoreCase("AUTH") || first.equalsIgnoreCase("RESET")
                || first.equalsIgnoreCase("HELLO")) {
            // The line is not as Kubo left it: another one is opened.
            synchronized (this) {
                drop();
            }
        }
        return new Ran(reply, copies == null || reply.refused() ? null : new Undo(db, said, copies), took);
    }

    /** Empties a database, or all of them. No copy can be kept of that. */
    public void empty(int db, boolean all) {
        Instant at = Instant.now();
        String word = all ? "FLUSHALL" : "FLUSHDB";
        Reply said = one(all ? -1 : db, false, word, "ASYNC");
        if (said.refused()) {
            said = one(all ? -1 : db, false, word);
        }
        note(at, all ? 0 : db, word, !said.refused(), said.refused() ? said.text() : "", false);
        refuse(said);
    }

    private static void refuse(Reply said) {
        if (said.refused()) {
            throw new IllegalStateException(plain(said.text()));
        }
    }

    // Its settings

    /**
     * Changes its settings while it runs, all of them or none.
     *
     * @param settings name, value, name, value
     * @return whether they are also written in its file: without that they are gone once it starts again
     */
    public boolean set(List<String> settings) {
        Instant at = Instant.now();
        List<String> done = new ArrayList<>();
        List<String> before = new ArrayList<>();
        for (int i = 0; i + 1 < settings.size(); i += 2) {
            List<Reply> was = one(-1, true, "CONFIG", "GET", settings.get(i)).list();
            Reply said = one(-1, false, "CONFIG", "SET", settings.get(i), settings.get(i + 1));
            note(at, 0, told(words("CONFIG", "SET", settings.get(i), settings.get(i + 1))), !said.refused(), said.refused() ? said.text() : "",
                    false);
            if (said.refused()) {
                for (int k = 0; k + 1 < before.size(); k += 2) {
                    one(-1, false, "CONFIG", "SET", before.get(k), before.get(k + 1));
                }
                throw new IllegalStateException(plain(said.text()));
            }
            done.add(settings.get(i));
            if (was.size() == 2) {
                before.add(settings.get(i));
                before.add(was.get(1).text());
            }
        }
        Reply written = one(-1, false, "CONFIG", "REWRITE");
        note(at, 0, "CONFIG REWRITE", !written.refused(), written.refused() ? written.text() : "", false);
        return !written.refused();
    }

    /** Copies itself on the disk, now, while it goes on answering. */
    public void save() {
        Instant at = Instant.now();
        Reply said = one(-1, false, "BGSAVE");
        note(at, 0, "BGSAVE", !said.refused(), said.refused() ? said.text() : "", false);
        if (!said.text().contains("already in progress")) {
            refuse(said);
        }
    }

    /** Gives the memory it holds for nothing back to the server. */
    public void tidy() {
        Instant at = Instant.now();
        Reply said = one(-1, false, "MEMORY", "PURGE");
        note(at, 0, "MEMORY PURGE", !said.refused(), said.refused() ? said.text() : "", false);
        refuse(said);
    }

    // Who is there

    /**
     * One that is connected.
     *
     * @param name  what it calls itself, empty for most
     * @param last  the last thing it asked
     * @param quiet since when it asked nothing, in seconds
     * @param open  since when it is connected, in seconds
     */
    public record Client(long id, String address, String name, String last, long quiet, long open, int base, int follows) {
    }

    public List<Client> clients() {
        Reply said = one(-1, true, "CLIENT", "LIST");
        List<Client> all = new ArrayList<>();
        for (String text : said.refused() ? new String[0] : said.text().split("\n")) {
            java.util.Map<String, String> its = new java.util.HashMap<>();
            for (String word : text.strip().split(" ")) {
                int equals = word.indexOf('=');
                if (equals > 0) {
                    its.put(word.substring(0, equals), word.substring(equals + 1));
                }
            }
            if (its.containsKey("id") && !"kubo".equals(its.get("name")) && !its.getOrDefault("flags", "").contains("S")) {
                all.add(new Client(whole(its.get("id")), its.getOrDefault("addr", ""), its.getOrDefault("name", ""), its.getOrDefault("cmd", ""),
                        whole(its.get("idle")), whole(its.get("age")), (int) whole(its.get("db")),
                        (int) (whole(its.get("sub")) + whole(its.get("psub")))));
            }
        }
        return all;
    }

    private static long whole(String text) {
        return text != null && text.matches("\\d{1,18}") ? Long.parseLong(text) : 0;
    }

    /** Ends the connection of one of them. Most programs come back at once. */
    public void end(Client client) {
        Instant at = Instant.now();
        Reply said = one(-1, false, "CLIENT", "KILL", "ID", String.valueOf(client.id()));
        note(at, 0, "CLIENT KILL ID " + client.id(), !said.refused(), said.refused() ? said.text() : "", false);
        refuse(said);
    }

    /** What took long. @param micros how long */
    public record Slow(Instant at, long micros, List<String> words, String address) {
    }

    /** The commands that took longer than Redis was told to let pass, the last first. */
    public List<Slow> slow() {
        Reply said = one(-1, true, "SLOWLOG", "GET", "50");
        List<Slow> all = new ArrayList<>();
        for (Reply each : said.list()) {
            List<Reply> its = each.list();
            if (its.size() >= 4 && its.get(3).list().stream().noneMatch(one ->
                    one.text().equalsIgnoreCase("INFO") || one.text().equalsIgnoreCase("CONFIG"))) {
                all.add(new Slow(Instant.ofEpochSecond(its.get(1).figure()), its.get(2).figure(),
                        its.get(3).list().stream().map(Reply::text).toList(),
                        its.size() > 4 ? its.get(4).text() : ""));
            }
        }
        return all;
    }

    /** Where messages go that nobody keeps. */
    public record Channel(String name, long listeners) {
    }

    public List<Channel> channels() {
        List<String> names = one(-1, true, "PUBSUB", "CHANNELS").list().stream().map(Reply::text).limit(200).toList();
        if (names.isEmpty()) {
            return List.of();
        }
        List<String> asked = new ArrayList<>(List.of("PUBSUB", "NUMSUB"));
        asked.addAll(names);
        List<Reply> said = one(-1, true, asked.toArray(String[]::new)).list();
        List<Channel> all = new ArrayList<>();
        for (int i = 0; i + 1 < said.size(); i += 2) {
            all.add(new Channel(said.get(i).text(), said.get(i + 1).figure()));
        }
        return all;
    }

    /** @return how many got it */
    public long say(String channel, String message) {
        Instant at = Instant.now();
        Reply said = one(-1, false, "PUBLISH", channel, message);
        note(at, 0, told(words("PUBLISH", channel, message)), !said.refused(), said.refused() ? said.text() : "", false);
        refuse(said);
        return said.figure();
    }

    /**
     * Hears every command that is given, for a while and on a line of its own. It costs Redis some of its speed as long as it lasts.
     *
     * @param most how long
     */
    public void listen(Duration most, Consumer<Heard> each, BooleanSupplier enough) {
        Instant at = Instant.now();
        RedisLine its;
        try {
            synchronized (this) {
                its = opened();
            }
            listening = its;
            Reply said = its.ask(WAIT, "MONITOR");
            if (said.refused()) {
                its.close();
                throw new IllegalStateException(plain(said.text()));
            }
        } catch (IOException broken) {
            throw new IllegalStateException(broken.getMessage(), broken);
        }
        // Nobody may ask anything for a long while: the line is closed from here once it is time.
        long end = System.nanoTime() + most.toNanos();
        Thread clock = new Thread(() -> {
            while (System.nanoTime() < end && !enough.getAsBoolean() && !closed) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    break;
                }
            }
            its.close();
        }, "kubo-redis-listening");
        clock.setDaemon(true);
        clock.start();
        try {
            its.listen(said -> {
                Heard heard = Heard.of(said.text());
                if (heard != null) {
                    each.accept(heard);
                }
                return System.nanoTime() < end && !enough.getAsBoolean();
            });
        } catch (IOException over) {
            // Closed from here, or by Redis: what was heard stays.
        } finally {
            its.close();
        }
        note(at, 0, "MONITOR", true, "", false);
    }

    /** What a file can hold of keys: as Redis writes them, with how long they still have. */
    public record Whole(String name, byte[] raw, byte[] dump, long left) {
    }

    /** Keys whole, to be put in a file of this computer. */
    public List<Whole> wholes(int db, List<Key> keys, BooleanSupplier enough) {
        List<Whole> all = new ArrayList<>();
        for (int from = 0; from < keys.size() && !enough.getAsBoolean(); from += 500) {
            List<Key> some = keys.subList(from, Math.min(keys.size(), from + 500));
            List<Copy> copies = copies(db, some.stream().map(Key::raw).toList());
            if (copies == null) {
                throw new IllegalStateException(t("redis does not give its keys whole"));
            }
            for (int i = 0; i < some.size(); i++) {
                if (copies.get(i).whole() != null) {
                    all.add(new Whole(some.get(i).name(), some.get(i).raw(), copies.get(i).whole(), copies.get(i).left()));
                }
            }
        }
        return all;
    }

    /** The commands that make a value, whatever it holds. */
    public static List<List<byte[]>> making(byte[] key, Value value) {
        List<List<byte[]>> all = new ArrayList<>();
        switch (value) {
            case Value.Text text -> all.add(words("SET", key, (Object) text.bytes()));
            case Value.Json json -> all.add(words("JSON.SET", key, "$", json.text()));
            case Value.Fields fields -> {
                List<byte[]> one = words("HSET", key);
                fields.all().forEach(pair -> {
                    one.add(pair.name());
                    one.add(pair.value());
                });
                all.add(one);
            }
            case Value.Items items -> {
                List<byte[]> one = words("RPUSH", key);
                one.addAll(items.all());
                all.add(one);
            }
            case Value.Members members -> {
                List<byte[]> one = words("SADD", key);
                one.addAll(members.all());
                all.add(one);
            }
            case Value.Ranks ranks -> {
                List<byte[]> one = words("ZADD", key);
                ranks.all().forEach(rank -> {
                    one.add(utf(figure(rank.score())));
                    one.add(rank.member());
                });
                all.add(one);
            }
            case Value.Entries entries -> entries.all().forEach(entry -> {
                List<byte[]> one = words("XADD", key, entry.id());
                entry.fields().forEach(pair -> {
                    one.add(pair.name());
                    one.add(pair.value());
                });
                all.add(one);
            });
            case Value.Other other -> throw new IllegalArgumentException(other.type());
            case Value.Gone gone -> throw new IllegalArgumentException("gone");
        }
        return all;
    }

    /** One command about a key. */
    public static List<byte[]> about(String word, byte[] key, Object... more) {
        return words(word, key, more);
    }

    /** A score as somebody writes it: 12 rather than 12.0. */
    public static String figure(double score) {
        if (Double.isInfinite(score)) {
            return score > 0 ? "+inf" : "-inf";
        }
        return score == Math.rint(score) && Math.abs(score) < 1e15 ? String.valueOf((long) score) : String.valueOf(score);
    }
}
