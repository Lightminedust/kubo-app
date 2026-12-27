package com.kubo.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.databases.mongo.Bson.figure;
import static com.kubo.databases.mongo.Bson.list;
import static com.kubo.databases.mongo.Bson.map;
import static com.kubo.databases.mongo.Bson.text;
import static com.kubo.databases.mongo.Bson.yes;
import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.databases.line.MongoLine;
import com.kubo.databases.line.Names.Seat;
import com.kubo.databases.line.Road;
import com.kubo.databases.mongo.Box.Index;
import com.kubo.databases.mongo.MongoFacts.Base;
import com.kubo.databases.mongo.MongoFacts.Member;
import com.kubo.databases.mongo.MongoFacts.Role;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * What Kubo asks one MongoDB, or one set of them, and what it does to it.
 *
 * <p>In a set only one takes what is written: whichever door it comes in by, Kubo asks who that is and goes there.
 *
 * <p>Methods block: they are called off the window's thread. One line is kept open, and opened again when it breaks.
 */
public final class MongoTalk implements AutoCloseable {

    /** It wants a name and a password, or refused those it was given. */
    public static final class Locked extends RuntimeException {
        private final boolean tried;

        Locked(boolean tried) {
            super(tried ? t("mongodb refuses this name or this password") : t("mongodb asks for a password"));
            this.tried = tried;
        }

        public boolean tried() {
            return tried;
        }
    }

    /** It understood, and says no. */
    public static final class Refused extends RuntimeException {
        private final int code;
        private final Map<String, Object> said;

        Refused(Map<String, Object> said) {
            super(text(said.get("errmsg")));
            this.code = (int) figure(said.get("code"));
            this.said = said;
        }

        public int code() {
            return code;
        }

        public Map<String, Object> said() {
            return said;
        }

        /** Whoever is signed in may not do this. */
        public boolean closed() {
            return code == 13 || code == 8000;
        }
    }

    /** How it is come to. */
    public interface Way {
        /** The servers its address stands for: it may have to be looked up. */
        List<Seat> seats() throws IOException;

        Road road(Seat seat) throws IOException;

        /** Where people sign in, empty when the address does not say. */
        String by();
    }

    /** What is looked for in a collection. */
    public record Look(Map<String, Object> filter, Map<String, Object> sort, Map<String, Object> fields) {
        public static final Look ALL = new Look(Map.of(), Map.of(), Map.of());

        public boolean plain() {
            return filter.isEmpty() && sort.isEmpty();
        }
    }

    /** @param next what the rest is asked with, 0 when nothing is left */
    public record Page(List<Map<String, Object>> documents, long next) {
    }

    /**
     * How it went about it.
     *
     * @param index what helped, empty when all of it was read
     * @param read  how many documents it had to open for those it gave
     */
    public record Effort(String index, long given, long read, long keys, long millis, boolean sorted) {
        /** All of it was read to give little. */
        public boolean heavy() {
            return read > 500 && read > given * 10 || sorted && read > 5_000;
        }
    }

    /** What is being done in it now. */
    public record Work(Object id, String who, String from, String what, String of, String said, long millis, boolean waits, boolean own) {
    }

    public record Person(String base, String name, List<Right> rights) {
    }

    public record Right(String role, String base) {
    }

    /** What a stage leaves: how many, and the first of them. */
    public record Step(long count, List<Map<String, Object>> first, String refused, long millis) {
    }

    private static final Duration WAIT = Duration.ofSeconds(15);
    private static final Duration LONG = Duration.ofSeconds(75);
    /** How long the servers of a set take at most to choose the one that takes what is written. */
    private static final Duration ELECTION = Duration.ofSeconds(13);
    private static final Duration QUIET = Duration.ofSeconds(20);
    private static final int PATIENT = 60_000;
    /** How many documents one trip brings at most, and what is put in one. */
    private static final int BATCH = 1_000;
    private static final long HEAVY = 12L << 20;

    private final Way way;
    /** How the same thing is written in a shell, for the journal. */
    private final String shell;
    private final CommandService journal;
    private String user = "";
    private char[] password;
    private String by = "";
    private volatile MongoLine line;
    private volatile MongoLine second;
    private volatile Map<String, Object> hello = Map.of();
    private volatile boolean closed;
    private long last;
    private volatile boolean stopped;
    /** The set answered, but not the one of its servers that takes what is written. */
    private volatile String away = "";

    public MongoTalk(Way way, String shell, CommandService journal) {
        this.way = way;
        this.shell = shell;
        this.journal = journal;
    }

    // The line

    /** Whom it signs in as from now on. @param by the database that knows them, empty for the usual one */
    public synchronized void sign(String user, char[] password, String by) {
        wipe();
        this.user = user == null ? "" : user;
        this.password = password == null || password.length == 0 ? null : password.clone();
        this.by = by == null ? "" : by;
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
        if (second != null) {
            second.close();
            second = null;
        }
    }

    @Override
    public void close() {
        closed = true;
        for (MongoLine its : new MongoLine[] {line, second}) {
            if (its != null) {
                its.close();
            }
        }
        synchronized (this) {
            drop();
            wipe();
        }
    }

    /** How many lines Kubo has to it now. */
    public int lines() {
        return (line == null ? 0 : 1) + (second == null ? 0 : 1);
    }

    private Map<String, Object> hello(MongoLine its) throws IOException {
        Map<String, Object> how = doc("hello", 1, "client", doc("application", doc("name", "kubo"), "driver",
                doc("name", "kubo", "version", "1"), "os",
                doc("type", "any")), "$db", "admin");
        if (password != null) {
            how.put("saslSupportedMechs", (base().isEmpty() ? "admin" : base()) + "." + user);
        }
        Map<String, Object> said = its.ask(WAIT, how);
        if (!yes(said.get("ok")) && figure(said.get("code")) == 59) {
            how = new LinkedHashMap<>(doc("isMaster", 1));
            how.put("$db", "admin");
            said = its.ask(WAIT, how);
        }
        return said;
    }

    private String base() {
        return by.isEmpty() ? way.by() : by;
    }

    /** The one that takes what is written, or another of the set when that one cannot be reached. */
    private MongoLine opened() throws IOException {
        IOException wrong = null;
        MongoLine follows = null;
        Map<String, Object> its = Map.of();
        List<Seat> left = new ArrayList<>(way.seats());
        List<String> seen = new ArrayList<>();
        List<String> heard = new ArrayList<>();
        while (!left.isEmpty()) {
            Seat seat = left.remove(0);
            String name = seat.host() + ":" + seat.port();
            if (seen.contains(name) || seen.size() > 12) {
                continue;
            }
            seen.add(name);
            MongoLine one = null;
            try {
                one = new MongoLine(way.road(seat).open());
                Map<String, Object> said = hello(one);
                heard.add(name);
                if (yes(said.get("isWritablePrimary")) || yes(said.get("ismaster"))) {
                    if (follows != null) {
                        follows.close();
                    }
                    away = "";
                    return signed(one, said);
                }
                String first = text(said.get("primary"));
                if (follows == null && yes(said.get("secondary"))) {
                    follows = one;
                    its = said;
                } else {
                    one.close();
                }
                int colon = first.lastIndexOf(':');
                if (colon > 0) {
                    left.add(0, new Seat(first.substring(0, colon), Integer.parseInt(first.substring(colon + 1))));
                }
                wrong = wrong == null ? new IOException(t("{0} of the set answers, and it is not ready", name)) : wrong;
            } catch (IOException silent) {
                // A hosted one shuts the door on addresses it was not told of, before a word is said.
                IOException why = String.valueOf(silent.getMessage()).contains("internal_error") ? new IOException(t("the cluster turns this address"
                        + " away: its access list has to let it in"), silent) : silent;
                wrong = wrong == null || follows == null ? why : wrong;
                if (one != null) {
                    one.close();
                }
            }
        }
        if (follows != null) {
            // One that answers and does not take what is written yet was only just chosen: it is there.
            away = heard.contains(text(its.get("primary"))) ? "" : text(its.get("primary"));
            return signed(follows, its);
        }
        throw wrong == null ? new IOException(t("mongodb did not answer")) : wrong;
    }

    private MongoLine signed(MongoLine its, Map<String, Object> said) throws IOException {
        try {
            if (password != null) {
                List<?> ways = list(said.get("saslSupportedMechs"));
                boolean strong = ways.contains("SCRAM-SHA-256") || !ways.contains("SCRAM-SHA-1") && figure(said.get("maxWireVersion")) >= 7;
                sign(its, strong, ways.isEmpty());
            }
            hello = said;
            return its;
        } catch (IOException | RuntimeException refused) {
            its.close();
            throw refused;
        }
    }

    private void sign(MongoLine its, boolean strong, boolean other) throws IOException {
        String base = base().isEmpty() ? "admin" : base();
        Scram proof = new Scram(strong, user, password);
        Map<String, Object> said = its.ask(WAIT, doc("saslStart", 1, "mechanism", proof.way(), "payload", new Bson.Bytes(0, proof.begins()),
                "options", doc("skipEmptyExchange", true), "$db", base));
        if (!yes(said.get("ok"))) {
            if (strong && other) {
                sign(its, false, false);
                return;
            }
            throw new Locked(true);
        }
        Object id = said.get("conversationId");
        said = its.ask(WAIT, doc("saslContinue", 1, "conversationId", id, "payload", new Bson.Bytes(0,
                proof.answers(((Bson.Bytes) said.get("payload")).raw())), "$db", base));
        if (!yes(said.get("ok"))) {
            throw new Locked(true);
        }
        if (!proof.proves(((Bson.Bytes) said.get("payload")).raw())) {
            throw new IOException(t("not a MongoDB on the other end"));
        }
        if (!yes(said.get("done"))) {
            its.ask(WAIT, doc("saslContinue", 1, "conversationId", id, "payload", new Bson.Bytes(0, new byte[0]), "$db", base));
        }
    }

    private synchronized List<Map<String, Object>> send(Duration within, List<Map<String, Object>> commands, boolean reading) {
        stopped = false;
        long until = System.nanoTime() + ELECTION.toNanos();
        if (!reading) {
            awake();
        }
        for (int time = 1; ; time++) {
            if (closed) {
                throw new IllegalStateException(t("cancelled"));
            }
            boolean old = line != null && line.open();
            try {
                if (!old) {
                    if (line != null) {
                        line.close();
                    }
                    line = null;
                    line = opened();
                }
                List<Map<String, Object>> sent = commands;
                if (!away.isEmpty() || !yes(hello.get("isWritablePrimary")) && !yes(hello.get("ismaster"))) {
                    sent = commands.stream().map(one -> {
                        Map<String, Object> its = new LinkedHashMap<>(one);
                        its.put("$readPreference", doc("mode", "secondaryPreferred"));
                        return its;
                    }).toList();
                }
                List<Map<String, Object>> said = line.ask(within, sent);
                // Another one of the set took over since, or the others are choosing one: it is looked for. Nothing was written.
                if (away.isEmpty() && (time == 1 || System.nanoTime() < until && !closed && !stopped) && said.stream().allMatch(one ->
                        !yes(one.get("ok")) && List.of(10107L, 13435L, 11602L, 189L, 91L).contains(figure(one.get("code"))))) {
                    line.close();
                    if (time > 1) {
                        Thread.sleep(500);
                    }
                    continue;
                }
                last = System.nanoTime();
                return said;
            } catch (InterruptedException over) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(t("cancelled"), over);
            } catch (IOException broken) {
                if (line != null) {
                    line.close();
                    line = null;
                }
                if (stopped) {
                    throw new IllegalStateException(t("stopped"), broken);
                }
                if (reading && old && time == 1 && !closed) {
                    continue;
                }
                throw new IllegalStateException(broken.getMessage() == null ? t("mongodb did not answer") : broken.getMessage(), broken);
            }
        }
    }

    /** A line nobody used for a while may be gone without a word: that is found out before something is written, not while it is. */
    private void awake() {
        if (line == null || !line.open() || System.nanoTime() - last < QUIET.toNanos()) {
            return;
        }
        try {
            line.ask(WAIT, doc("ping", 1, "$db", "admin"));
        } catch (IOException gone) {
            line.close();
        }
    }

    private Map<String, Object> checked(Map<String, Object> said) {
        if (yes(said.get("ok"))) {
            return said;
        }
        String why = text(said.get("errmsg"));
        long code = figure(said.get("code"));
        if (password == null && (code == 13 && why.contains("requires authentication") || code == 18 || code == 8000)) {
            throw new Locked(false);
        }
        throw new Refused(said);
    }

    private Map<String, Object> one(String base, boolean reading, Object... command) {
        return checked(send(LONG, List.of(in(base, doc(command))), reading).get(0));
    }

    private static Map<String, Object> in(String base, Map<String, Object> command) {
        Map<String, Object> its = new LinkedHashMap<>(command);
        its.put("$db", base);
        return its;
    }

    /** Whoever waits for a long answer is let go: the server stops by itself once nobody is there to hear it. */
    public void stop() {
        stopped = true;
        MongoLine its = line;
        if (its != null) {
            its.close();
        }
    }

    /** In the journal of the session, as it is written in the shell of MongoDB. */
    private void note(Instant at, String base, String said, RuntimeException wrong, boolean typed) {
        if (journal != null) {
            String its = said.length() > 400 ? said.substring(0, 397) + "..." : said;
            journal.add(new CommandEntry(at, shell + (base.isEmpty() ? "" : " " + base) + "  " + its, false, wrong == null ? 0 : 1, "",
                    wrong == null || wrong.getMessage() == null ? "" : wrong.getMessage(), Duration.between(at, Instant.now())),
                    CommandService.Origin.DATABASES, typed);
        }
    }

    private <T> T noted(String base, String said, boolean typed, java.util.function.Supplier<T> act) {
        Instant at = Instant.now();
        try {
            T its = act.get();
            note(at, base, said, null, typed);
            return its;
        } catch (RuntimeException wrong) {
            note(at, base, said, wrong, typed);
            throw wrong;
        }
    }

    static String of(String box) {
        return box.matches("[A-Za-z_][A-Za-z0-9_]*") ? "db." + box : "db.getCollection(" + MongoText.quoted(box) + ")";
    }

    // Itself

    /** The one that takes what is written, when it is another one than Kubo came to; empty when it is this one. */
    public String away() {
        return away;
    }

    public MongoFacts facts() {
        return noted("", "db.serverStatus()", false, () -> {
            List<Map<String, Object>> said = send(WAIT, List.of(in("admin", doc("listDatabases", 1)), in("admin", doc("buildInfo", 1)),
                    in("admin", doc("serverStatus", 1, "metrics", 0, "locks", 0, "tcmalloc", 0)), in("admin", doc("connectionStatus", 1)),
                    in("admin", doc("replSetGetStatus", 1))), true);
            Map<String, Object> bases = checked(said.get(0));
            Map<String, Object> its = said.get(2);
            boolean told = yes(its.get("ok"));
            Map<String, Object> cache = map(Bson.at(its, "wiredTiger", "cache"));
            Map<String, Long> counts = null;
            if (told) {
                counts = new LinkedHashMap<>();
                for (Map.Entry<String, Object> one : map(its.get("opcounters")).entrySet()) {
                    if (one.getValue() instanceof Number many) {
                        counts.put(one.getKey(), many.longValue());
                    }
                }
            }
            Map<String, Object> lines = map(its.get("connections"));
            boolean nobody = password == null && yes(said.get(3).get("ok")) && list(Bson.at(said.get(3), "authInfo", "authenticatedUsers")).isEmpty();
            Map<String, Object> me = hello;
            return new MongoFacts(text(said.get(1).get("version")), text(me.get("setName")), text(me.get("me")), away.isEmpty(),
                    text(me.get("msg")).equals("isdbgrid"), nobody, members(said.get(4), me), list(bases.get("databases")).stream()
                    .map(Bson::map).map(one -> new Base(text(one.get("name")), one.containsKey("sizeOnDisk") ? figure(one.get("sizeOnDisk")) : -1,
                            yes(one.get("empty")))).sorted(Comparator.comparingLong(Base::bytes).reversed()).toList(), figure(its.get("uptime")),
                    (int) figure(lines.get("current")), (int) figure(lines.get("available")), Bson.at(its, "mem", "resident") == null ? -1
                            : figure(Bson.at(its, "mem", "resident")) << 20,
                    figure(cache.get("bytes currently in the cache")), figure(cache.get("maximum bytes configured")), counts,
                    figure(Bson.at(its, "network", "bytesOut")), figure(Bson.at(its, "network", "bytesIn")), told ? "" : text(its.get("errmsg")),
                    Instant.now());
        });
    }

    private static List<Member> members(Map<String, Object> said, Map<String, Object> me) {
        List<Member> all = new ArrayList<>();
        if (yes(said.get("ok"))) {
            Instant first = list(said.get("members")).stream().map(Bson::map).filter(one -> figure(one.get("state")) == 1)
                    .map(one -> one.get("optimeDate")).filter(Instant.class::isInstance).map(Instant.class::cast).findFirst().orElse(null);
            for (Object each : list(said.get("members"))) {
                Map<String, Object> one = map(each);
                Role role = switch ((int) figure(one.get("state"))) {
                    case 1 -> Role.FIRST;
                    case 2 -> Role.FOLLOWS;
                    case 7 -> Role.VOTES;
                    case 0, 3, 5, 9 -> Role.STARTS;
                    case 8, 10 -> Role.GONE;
                    default -> Role.UNKNOWN;
                };
                long late = role == Role.FOLLOWS && first != null && one.get("optimeDate") instanceof Instant its
                        ? Math.max(0, Duration.between(its, first).toSeconds()) : -1;
                all.add(new Member(text(one.get("name")), role, late, yes(one.get("self"))));
            }
        } else {
            // A hosted one does not say how the others are, only who they are.
            String first = text(me.get("primary"));
            for (Object one : list(me.get("hosts"))) {
                all.add(new Member(text(one), text(one).equals(first) ? Role.FIRST : Role.FOLLOWS, -1, text(one).equals(text(me.get("me")))));
            }
            list(me.get("arbiters")).forEach(one -> all.add(new Member(text(one), Role.VOTES, -1, false)));
        }
        return all;
    }

    /** The databases with what each takes, and nothing else. */
    public List<Base> bases() {
        return list(one("admin", true, "listDatabases", 1).get("databases")).stream().map(Bson::map).map(one -> new Base(text(one.get("name")),
                one.containsKey("sizeOnDisk") ? figure(one.get("sizeOnDisk")) : -1, yes(one.get("empty"))))
                .sorted(Comparator.comparingLong(Base::bytes).reversed()).toList();
    }

    // Its collections

    /** What is in a database, with what each takes and what helps to find things in it. */
    public List<Box> boxes(String base) {
        return noted(base, "db.getCollectionInfos()", false, () -> {
            List<Map<String, Object>> named = all(base, doc("listCollections", 1, "authorizedCollections", true, "nameOnly", false), "", 10_000);
            // What the server keeps for itself.
            named = named.stream().filter(one -> !text(one.get("name")).startsWith("system.")).toList();
            List<Map<String, Object>> questions = new ArrayList<>();
            for (Map<String, Object> one : named) {
                String name = text(one.get("name"));
                if (!text(one.get("type")).equals("view")) {
                    questions.add(in(base, doc("aggregate", name, "pipeline", List.of(doc("$collStats", doc("storageStats", doc())), doc("$project",
                            doc("storageStats.count", 1, "storageStats.size", 1, "storageStats.storageSize", 1, "storageStats.avgObjSize", 1,
                                    "storageStats.indexSizes", 1, "storageStats.timeseries.bucketCount", 1))), "cursor", doc())));
                    questions.add(in(base, doc("listIndexes", name, "cursor", doc())));
                    questions.add(in(base, doc("aggregate", name, "pipeline", List.of(doc("$indexStats", doc())), "cursor", doc())));
                }
            }
            List<Map<String, Object>> said = questions.isEmpty() ? List.of() : send(LONG, questions, true);
            List<Box> all = new ArrayList<>();
            int at = 0;
            for (Map<String, Object> one : named) {
                String type = text(one.get("type"));
                Map<String, Object> options = map(one.get("options"));
                if (type.equals("view")) {
                    all.add(new Box(base, text(one.get("name")), Box.Kind.VIEW, -1, -1, -1, -1, List.of(), options, ""));
                    continue;
                }
                all.add(box(base, text(one.get("name")), type.equals("timeseries") ? Box.Kind.SERIES : Box.Kind.BOX, options, said.get(at),
                        said.get(at + 1), said.get(at + 2)));
                at += 3;
            }
            all.sort(Comparator.comparingLong(Box::bytes).reversed().thenComparing(Box::name));
            return all;
        });
    }

    /** Its indexes in the words of the server, with all that makes them. */
    public List<Map<String, Object>> specs(String base, String box) {
        return all(base, doc("listIndexes", box), box, 1_000).stream().map(one -> {
            Map<String, Object> its = new LinkedHashMap<>(one);
            its.remove("ns");
            return its;
        }).toList();
    }

    private static List<?> first(Map<String, Object> said) {
        return list(Bson.at(said, "cursor", "firstBatch"));
    }

    private static Box box(String base, String name, Box.Kind kind, Map<String, Object> options, Map<String, Object> sizes, Map<String, Object> made,
            Map<String, Object> used) {
        Map<String, Object> its = first(sizes).isEmpty() ? Map.of() : map(map(first(sizes).get(0)).get("storageStats"));
        Map<String, Object> weights = map(its.get("indexSizes"));
        Map<String, Map<String, Object>> helped = new HashMap<>();
        first(used).forEach(one -> helped.put(text(map(one).get("name")), map(map(one).get("accesses"))));
        List<Index> indexes = new ArrayList<>();
        for (Object each : first(made)) {
            Map<String, Object> one = map(each);
            String called = text(one.get("name"));
            Map<String, Object> help = helped.get(called);
            indexes.add(new Index(called, map(one.get("key")), yes(one.get("unique")), yes(one.get("sparse")), yes(one.get("hidden")),
                    one.containsKey("expireAfterSeconds") ? figure(one.get("expireAfterSeconds")) : -1, map(one.get("partialFilterExpression")),
                    weights.containsKey(called) ? figure(weights.get(called)) : -1, help == null ? -1 : figure(help.get("ops")),
                    help == null || !(help.get("since") instanceof Instant since) ? null : since));
        }
        boolean told = yes(sizes.get("ok")) && !its.isEmpty();
        // What keeps measures counts its drawers, not what is in them.
        return new Box(base, name, kind, !told || kind == Box.Kind.SERIES ? -1 : figure(its.get("count")), told ? figure(its.get("size")) : -1,
                told ? figure(its.get("storageSize")) : -1, told ? figure(its.get("avgObjSize")) : -1, indexes, options, told ? ""
                : text(sizes.get("errmsg")));
    }

    /** Everything a question gives, one trip after the other. */
    private List<Map<String, Object>> all(String base, Map<String, Object> command, String box, int most) {
        Map<String, Object> its = new LinkedHashMap<>(command);
        if (!its.containsKey("find")) {
            its.putIfAbsent("cursor", doc());
        }
        Map<String, Object> said = checked(send(LONG, List.of(in(base, its)), true).get(0));
        List<Map<String, Object>> all = new ArrayList<>(first(said).stream().map(Bson::map).toList());
        long next = figure(Bson.at(said, "cursor", "id"));
        String of = text(Bson.at(said, "cursor", "ns"));
        String from = of.contains(".") ? of.substring(of.indexOf('.') + 1) : box;
        while (next != 0 && all.size() < most) {
            Page page = next(base, from, next, BATCH);
            all.addAll(page.documents());
            next = page.next();
        }
        if (next != 0) {
            leave(base, from, next);
        }
        return all;
    }

    // Its documents

    public Page find(String base, String box, Look look, int many) {
        return noted(base, told(box, look) + ".limit(" + many + ")", false, () -> {
            Map<String, Object> its = doc("find", box, "filter", look.filter(), "batchSize", many, "maxTimeMS", PATIENT);
            if (!look.sort().isEmpty()) {
                its.put("sort", look.sort());
                its.put("allowDiskUse", true);
            }
            if (!look.fields().isEmpty()) {
                its.put("projection", look.fields());
            }
            Map<String, Object> said;
            try {
                said = checked(send(LONG, List.of(in(base, its)), true).get(0));
            } catch (Refused older) {
                if (!its.containsKey("allowDiskUse") || !older.getMessage().contains("allowDiskUse")) {
                    throw older;
                }
                its.remove("allowDiskUse");
                said = checked(send(LONG, List.of(in(base, its)), true).get(0));
            }
            return new Page(first(said).stream().map(Bson::map).toList(), figure(Bson.at(said, "cursor", "id")));
        });
    }

    static String told(String box, Look look) {
        return of(box) + ".find(" + (look.filter().isEmpty() ? "" : MongoText.line(look.filter())) + (look.fields().isEmpty() ? "" : ", "
                + MongoText.line(look.fields())) + ")" + (look.sort().isEmpty() ? "" : ".sort(" + MongoText.line(look.sort()) + ")");
    }

    /** What comes after. Throws {@link Refused} with the code 43 once the server let go of it. */
    public Page next(String base, String box, long next, int many) {
        Map<String, Object> said = one(base, false, "getMore", next, "collection", box, "batchSize", many);
        return new Page(list(Bson.at(said, "cursor", "nextBatch")).stream().map(Bson::map).toList(), figure(Bson.at(said, "cursor", "id")));
    }

    /** Nobody will ask for the rest. */
    public void leave(String base, String box, long next) {
        if (next != 0 && !closed) {
            try {
                send(WAIT, List.of(in(base, doc("killCursors", box, "cursors", List.of(next)))), false);
            } catch (RuntimeException gone) {
                // The server lets go of it by itself after a while.
            }
        }
    }

    /** How many there are, -1 when it takes too long to know. */
    public long count(String base, String box, Map<String, Object> filter) {
        try {
            if (filter.isEmpty()) {
                return figure(one(base, true, "count", box, "maxTimeMS", 8_000).get("n"));
            }
            List<Map<String, Object>> its = all(base, doc("aggregate", box, "pipeline", List.of(doc("$match", filter), doc("$count", "n")),
                    "maxTimeMS", 8_000), box, 1);
            return its.isEmpty() ? 0 : figure(its.get(0).get("n"));
        } catch (Refused late) {
            if (late.code() == 50) {
                return -1;
            }
            throw late;
        }
    }

    /** What it cost the server to give the first ones. Null when it does not say. */
    public Effort effort(String base, String box, Look look, int many) {
        Map<String, Object> its = doc("find", box, "filter", look.filter(), "limit", many);
        if (!look.sort().isEmpty()) {
            its.put("sort", look.sort());
        }
        Map<String, Object> said = send(LONG, List.of(in(base, doc("explain", its, "verbosity", "executionStats", "maxTimeMS", 8_000))), true).get(0);
        Map<String, Object> stats = map(said.get("executionStats"));
        if (!yes(said.get("ok")) || stats.isEmpty()) {
            return null;
        }
        List<Map<String, Object>> steps = new ArrayList<>();
        steps(stats.get("executionStages"), steps);
        steps(Bson.at(said, "queryPlanner", "winningPlan"), steps);
        String index = steps.stream().map(one -> text(one.get("indexName"))).filter(one -> !one.isEmpty()).findFirst()
                .orElse(steps.stream().anyMatch(one -> text(one.get("stage")).matches(".*IDHACK|CLUSTERED.*")) ? "_id_" : "");
        if (index.equals("_id_") && !look.filter().isEmpty() && !asks(look.filter(), "_id")) {
            // It only gave the order: every document was still opened to look inside.
            index = "";
        }
        boolean sorted = steps.stream().anyMatch(one -> text(one.get("stage")).equals("SORT"));
        return new Effort(index, figure(stats.get("nReturned")), figure(stats.get("totalDocsExamined")), figure(stats.get("totalKeysExamined")),
                figure(stats.get("executionTimeMillis")), sorted);
    }

    private static boolean asks(Object its, String field) {
        return its instanceof Map<?, ?> map ? map.containsKey(field) || map.values().stream().anyMatch(one -> asks(one, field))
                : its instanceof List<?> list && list.stream().anyMatch(one -> asks(one, field));
    }

    private static void steps(Object its, List<Map<String, Object>> all) {
        if (its instanceof List<?> list) {
            list.forEach(one -> steps(one, all));
        } else if (its instanceof Map<?, ?>) {
            Map<String, Object> one = map(its);
            if (one.containsKey("stage")) {
                all.add(one);
            }
            one.values().forEach(each -> steps(each, all));
        }
    }

    /** Some of the documents, taken here and there. What is brought stays small whatever they weigh. */
    public List<List<Map<String, Object>>> samples(String base, List<Box> boxes, int many) {
        List<Map<String, Object>> questions = new ArrayList<>();
        for (Box box : boxes) {
            int its = box.average() > 0 ? (int) Math.clamp((2L << 20) / boxes.size() * 4 / box.average(), 3, many) : many;
            questions.add(in(base, doc("aggregate", box.name(), "pipeline", box.kind() == Box.Kind.VIEW ? List.of(doc("$limit", its)) : List.of(
                    doc("$sample", doc("size", its))), "cursor", doc("batchSize", its), "maxTimeMS", 10_000)));
        }
        List<List<Map<String, Object>>> all = new ArrayList<>();
        for (Map<String, Object> said : questions.isEmpty() ? List.<Map<String, Object>>of() : send(LONG, questions, true)) {
            all.add(first(said).stream().map(Bson::map).toList());
        }
        return all;
    }

    /** Of each question, how many of these names are those of documents that are there: that is how a way from one to another is known. */
    public List<Integer> known(String base, List<Map.Entry<String, List<Object>>> asked) {
        List<Map<String, Object>> questions = asked.stream().map(one -> in(base, doc("find", one.getKey(), "filter", doc("_id", doc("$in",
                one.getValue())), "projection", doc("_id", 1), "limit", one.getValue().size(), "singleBatch", true, "maxTimeMS", 3_000))).toList();
        return questions.isEmpty() ? List.of() : send(LONG, questions, true).stream().map(one -> first(one).size()).toList();
    }

    // What is changed

    /** What it is asked to change cannot be: it is no longer what was read. */
    public static final class Moved extends RuntimeException {
        private final transient Map<String, Object> now;

        Moved(Map<String, Object> now) {
            super(now == null ? t("it is not there any more") : t("somebody changed it meanwhile"));
            this.now = now;
        }

        /** As it is now, null when it is gone. */
        public Map<String, Object> now() {
            return now;
        }
    }

    /** Puts a document in the place of what it was, only if it still is what it was. */
    public void replace(String base, String box, Map<String, Object> was, Map<String, Object> now) {
        noted(base, of(box) + ".replaceOne({ _id: " + MongoText.line(was.get("_id")) + " }, " + MongoText.line(now) + ")", true, () -> {
            Map<String, Object> only = doc("_id", was.get("_id"), "$expr", doc("$eq", List.of("$$ROOT", doc("$literal", was))));
            Map<String, Object> said = written(one(base, false, "update", box, "updates", List.of(doc("q", only, "u", now))));
            if (figure(said.get("n")) == 0) {
                Page its = find(base, box, new Look(doc("_id", was.get("_id")), Map.of(), Map.of()), 1);
                throw new Moved(its.documents().isEmpty() ? null : its.documents().get(0));
            }
            return true;
        });
    }

    /** What a write says inside an answer that is "ok" all the same. */
    private static Map<String, Object> written(Map<String, Object> said) {
        List<?> wrong = list(said.get("writeErrors"));
        if (!wrong.isEmpty()) {
            Map<String, Object> first = new LinkedHashMap<>(map(wrong.get(0)));
            throw new Refused(first);
        }
        if (said.containsKey("writeConcernError")) {
            throw new Refused(map(said.get("writeConcernError")));
        }
        return said;
    }

    public void insert(String base, String box, Map<String, Object> document) {
        noted(base, of(box) + ".insertOne(" + MongoText.line(document) + ")", true, () -> written(one(base, false, "insert", box, "documents",
                List.of(document))));
    }

    /** What to do with one whose name is taken already. */
    public enum Twice { STOP, LEAVE, REPLACE }

    /** @param put how many went in; @param left how many were there already and stay as they are */
    public record Put(long put, long left, String refused) {
    }

    /** Puts many in, a few megabytes at a time. */
    public Put insert(String base, String box, java.util.Iterator<Map<String, Object>> from, Twice twice, java.util.function.LongConsumer told,
            BooleanSupplier enough) {
        return noted(base, of(box) + ".insertMany([ ... ])", true, () -> {
            long put = 0;
            long left = 0;
            List<Map<String, Object>> some = new ArrayList<>();
            long heavy = 0;
            while (from.hasNext() || !some.isEmpty()) {
                if (enough.getAsBoolean()) {
                    return new Put(put, left, t("cancelled"));
                }
                if (from.hasNext()) {
                    Map<String, Object> one = from.next();
                    some.add(one);
                    heavy += Bson.write(one).length;
                    if (some.size() < BATCH && heavy < HEAVY && from.hasNext()) {
                        continue;
                    }
                }
                Map<String, Object> said = checked(send(LONG, List.of(in(base,
                        twice == Twice.REPLACE ? doc("update", box, "ordered", false, "updates",
                        some.stream().map(one -> one.containsKey("_id") ? doc("q", doc("_id", one.get("_id")), "u", one, "upsert", true)
                                : doc("q", doc("_id", MongoText.fresh()), "u", one, "upsert", true)).toList())
                        : doc("insert", box, "ordered", twice == Twice.STOP, "documents", List.copyOf(some)))), false).get(0));
                put += figure(said.get("n"));
                for (Object each : list(said.get("writeErrors"))) {
                    Map<String, Object> wrong = map(each);
                    if (figure(wrong.get("code")) == 11_000 && twice == Twice.LEAVE) {
                        left++;
                    } else {
                        return new Put(put, left, text(wrong.get("errmsg")));
                    }
                }
                told.accept(put + left);
                some.clear();
                heavy = 0;
            }
            return new Put(put, left, "");
        });
    }

    /** Takes these away. @return what they were */
    public List<Map<String, Object>> remove(String base, String box, List<Object> ids) {
        Map<String, Object> those = doc("_id", ids.size() == 1 ? ids.get(0) : doc("$in", ids));
        return noted(base, of(box) + (ids.size() == 1 ? ".deleteOne(" : ".deleteMany(") + MongoText.line(those) + ")", true, () -> {
            List<Map<String, Object>> were = all(base, doc("find", box, "filter", those), box, ids.size());
            written(one(base, false, "delete", box, "deletes", List.of(doc("q", those, "limit", 0))));
            return were;
        });
    }

    // The collection itself

    public void create(String base, String box, Map<String, Object> options) {
        Map<String, Object> its = doc("create", box);
        its.putAll(options);
        noted(base, "db.createCollection(" + MongoText.quoted(box) + (options.isEmpty() ? "" : ", " + MongoText.line(options)) + ")", true, () ->
                checked(send(LONG, List.of(in(base, its)), false).get(0)));
    }

    public void drop(String base, String box) {
        noted(base, of(box) + ".drop()", true, () -> one(base, false, "drop", box));
    }

    public void dropBase(String base) {
        noted(base, "db.dropDatabase()", true, () -> one(base, false, "dropDatabase", 1));
    }

    public void rename(String base, String box, String to) {
        noted(base, of(box) + ".renameCollection(" + MongoText.quoted(to) + ")", true, () -> one("admin", false, "renameCollection", base + "." + box,
                "to", base + "." + to));
    }

    /** @param rule what a document has to be, empty for anything; @param strict whether one that is not is refused, or only noted */
    public void rule(String base, String box, Map<String, Object> rule, boolean strict) {
        noted(base, "db.runCommand({ collMod: " + MongoText.quoted(box) + ", validator: " + MongoText.line(rule) + " })", true, () -> one(base, false,
                "collMod", box, "validator", rule, "validationAction", strict ? "error" : "warn"));
    }

    /** @param more unique, expireAfterSeconds and the like */
    public String index(String base, String box, Map<String, Object> keys, Map<String, Object> more) {
        StringBuilder name = new StringBuilder();
        keys.forEach((field, way) -> name.append(name.isEmpty() ? "" : "_").append(field).append('_').append(way instanceof Number its
                ? String.valueOf(its.intValue()) : way));
        Map<String, Object> its = doc("key", keys, "name", name.toString());
        its.putAll(more);
        return noted(base, of(box) + ".createIndex(" + MongoText.line(keys) + (more.isEmpty() ? "" : ", " + MongoText.line(more)) + ")", true, () -> {
            one(base, false, "createIndexes", box, "indexes", List.of(its));
            return String.valueOf(its.get("name"));
        });
    }

    public void dropIndex(String base, String box, String name) {
        noted(base, of(box) + ".dropIndex(" + MongoText.quoted(name) + ")", true, () -> one(base, false, "dropIndexes", box, "index", name));
    }

    /** One that is hidden helps nobody and is kept up to date all the same: that is how one is tried before it is taken away. */
    public void hide(String base, String box, String name, boolean hidden) {
        noted(base, of(box) + (hidden ? ".hideIndex(" : ".unhideIndex(") + MongoText.quoted(name) + ")", true, () -> one(base, false, "collMod", box,
                "index", doc("name", name, "hidden", hidden)));
    }

    // What is written by hand

    /** The answer as the server gives it, for one that is asked in its own words. */
    public Map<String, Object> run(String base, Map<String, Object> command, String said) {
        return noted(base, said, true, () -> {
            Map<String, Object> its = checked(send(LONG, List.of(in(base, command)), false).get(0));
            return written(its);
        });
    }

    /** What each stage leaves for the next one, out of the first ones when there are many. @param among 0 for all of them */
    public List<Step> steps(String base, String box, List<Map<String, Object>> stages, int among, int shown) {
        List<Map<String, Object>> questions = new ArrayList<>();
        for (int i = 0; i <= stages.size(); i++) {
            List<Object> so = new ArrayList<>(stages.subList(0, i));
            boolean first = !stages.isEmpty() && text(stages.get(0).keySet().iterator().next()).matches("\\$(geoNear|search|searchMeta|collStats"
                    + "|indexStats|vectorSearch|currentOp|documents)");
            if (among > 0) {
                so.add(first ? Math.min(1, so.size()) : 0, doc("$limit", among));
            }
            List<Object> few = new ArrayList<>(so);
            few.add(doc("$limit", shown));
            so.add(doc("$count", "n"));
            questions.add(in(base, doc("aggregate", box, "pipeline", few, "cursor", doc(), "maxTimeMS", 20_000, "allowDiskUse", true)));
            questions.add(in(base, doc("aggregate", box, "pipeline", so, "cursor", doc(), "maxTimeMS", 20_000, "allowDiskUse", true)));
        }
        return noted(base, of(box) + ".aggregate(" + MongoText.line(stages) + ")", true, () -> {
            List<Step> all = new ArrayList<>();
            for (int i = 0; i < questions.size(); i += 2) {
                Instant at = Instant.now();
                List<Map<String, Object>> said = send(LONG, questions.subList(i, i + 2), true);
                Map<String, Object> few = said.get(0);
                if (!yes(few.get("ok"))) {
                    all.add(new Step(-1, List.of(), text(few.get("errmsg")), 0));
                    break;
                }
                List<?> many = first(said.get(1));
                all.add(new Step(!yes(said.get(1).get("ok")) ? -1 : many.isEmpty() ? 0 : figure(map(many.get(0)).get("n")), first(few).stream()
                        .map(Bson::map).toList(), "", Duration.between(at, Instant.now()).toMillis()));
            }
            return all;
        });
    }

    public Page aggregate(String base, String box, List<Map<String, Object>> stages, int many) {
        return noted(base, of(box) + ".aggregate(" + MongoText.line(stages) + ")", true, () -> {
            Map<String, Object> said = one(base, false, "aggregate", box, "pipeline", stages, "cursor", doc("batchSize", many), "maxTimeMS", PATIENT,
                    "allowDiskUse", true);
            return new Page(first(said).stream().map(Bson::map).toList(), figure(Bson.at(said, "cursor", "id")));
        });
    }

    /** Every document that fits, one after the other. @return how many */
    public long each(String base, String box, Look look, java.util.function.Consumer<Map<String, Object>> to, BooleanSupplier enough) {
        Page page = find(base, box, look, BATCH);
        long many = 0;
        while (true) {
            for (Map<String, Object> one : page.documents()) {
                to.accept(one);
                many++;
            }
            if (page.next() == 0) {
                return many;
            }
            if (enough.getAsBoolean()) {
                leave(base, box, page.next());
                throw new IllegalStateException(t("cancelled"));
            }
            page = next(base, box, page.next(), BATCH);
        }
    }

    // What it does now

    public List<Work> works() {
        Map<String, Object> said = send(WAIT, List.of(in("admin", doc("aggregate", 1, "pipeline", List.of(doc("$currentOp", doc("allUsers", true,
                "idleConnections", false))), "cursor", doc("batchSize", 500)))), true).get(0);
        if (!yes(said.get("ok"))) {
            // Whoever may not see the others sees their own.
            said = checked(send(WAIT, List.of(in("admin", doc("aggregate", 1, "pipeline", List.of(doc("$currentOp", doc())), "cursor", doc()))), true)
                    .get(0));
        }
        List<Work> all = new ArrayList<>();
        for (Object each : first(said)) {
            Map<String, Object> one = map(each);
            String of = text(one.get("ns"));
            Map<String, Object> command = map(one.get("command"));
            String app = text(one.get("appName"));
            if (!yes(one.get("active")) || text(one.get("client")).isEmpty() && text(one.get("client_s")).isEmpty() || command.containsKey("hello")
                    || command.containsKey("isMaster") || of.startsWith("local.") || map(one.get("clientMetadata")).isEmpty() && app.isEmpty()
                    || app.startsWith("OplogFetcher") || text(one.get("desc")).startsWith("rsSync")) {
                continue;
            }
            boolean own = app.equals("kubo") && command.containsKey("aggregate") && MongoText.line(command).contains("$currentOp");
            if (own) {
                continue;
            }
            String who = list(one.get("effectiveUsers")).stream().map(user -> text(map(user).get("user"))).findFirst().orElse("");
            all.add(new Work(one.get("opid"), who, app.isEmpty() ? text(one.get("client")).replaceFirst(":\\d+$", "") : app, text(one.get("op")), of,
                    of(one, command), figure(one.get("microsecs_running")) / 1000, yes(one.get("waitingForLock")), app.equals("kubo")));
        }
        all.sort(Comparator.comparingLong(Work::millis).reversed());
        return all;
    }

    private static String of(Map<String, Object> one, Map<String, Object> command) {
        // The next page of an answer only names a number: what was asked at first is kept beside it.
        Map<String, Object> first = map(map(one.get("cursor")).get("originatingCommand"));
        Map<String, Object> its = new LinkedHashMap<>(command.containsKey("getMore") && !first.isEmpty() ? first : command);
        its.keySet().removeIf(name -> name.startsWith("$") || List.of("lsid", "cursor", "maxTimeMS", "batchSize", "txnNumber", "readConcern")
                .contains(
                name));
        return its.isEmpty() ? text(one.get("desc")) : MongoText.line(its);
    }

    public void end(Object id) {
        noted("", "db.killOp(" + MongoText.line(id) + ")", true, () -> one("admin", false, "killOp", 1, "op", id));
    }

    /** The slow ones of a database, noted by the server when it was asked to. @return null when it notes nothing */
    public List<Map<String, Object>> slow(String base) {
        Map<String, Object> level = send(WAIT, List.of(in(base, doc("profile", -1))), true).get(0);
        if (!yes(level.get("ok")) || figure(level.get("was")) == 0) {
            return null;
        }
        return all(base, doc("find", "system.profile", "filter", doc("ns", doc("$ne", base + ".system.profile")), "sort", doc("ts", -1),
                "limit", 200),
                "system.profile", 200);
    }

    /** Notes what takes longer than this from now on. @param millis 0 to note nothing any more */
    public void watch(String base, int millis) {
        noted(base, "db.setProfilingLevel(" + (millis == 0 ? "0" : "1, " + millis) + ")", true, () -> one(base, false, "profile", millis == 0 ? 0 : 1,
                "slowms", millis == 0 ? 100 : millis));
    }

    // Who comes in

    public List<Person> people() {
        Map<String, Object> said = one("admin", true, "usersInfo", doc("forAllDBs", true));
        return list(said.get("users")).stream().map(Bson::map).map(one ->
                new Person(text(one.get("db")), text(one.get("user")), list(one.get("roles"))
                .stream().map(Bson::map).map(role -> new Right(text(role.get("role")), text(role.get("db")))).toList()))
                .sorted(Comparator.comparing(Person::name)).toList();
    }

    private static List<Object> rights(Collection<Right> rights) {
        return new ArrayList<>(rights.stream().map(one -> doc("role", one.role(), "db", one.base())).toList());
    }

    public void letIn(String base, String name, char[] password, List<Right> rights) {
        noted(base, "db.createUser({ user: " + MongoText.quoted(name) + ", pwd: \"***\", roles: " + MongoText.line(rights(rights)) + " })",
                true, () ->
                one(base, false, "createUser", name, "pwd", new String(password), "roles", rights(rights)));
    }

    /** @param password null to leave it as it is; @param rights null the same */
    public void change(String base, String name, char[] password, List<Right> rights) {
        Map<String, Object> its = doc("updateUser", name);
        if (password != null) {
            its.put("pwd", new String(password));
        }
        if (rights != null) {
            its.put("roles", rights(rights));
        }
        noted(base, "db.updateUser(" + MongoText.quoted(name) + ", { " + (password == null ? "" : "pwd: \"***\" ") + (rights == null ? "" : "roles: "
                + MongoText.line(rights(rights)) + " ") + "})", true, () -> checked(send(LONG, List.of(in(base, its)), false).get(0)));
    }

    public void putOut(String base, String name) {
        noted(base, "db.dropUser(" + MongoText.quoted(name) + ")", true, () -> one(base, false, "dropUser", name));
    }
}
