package com.kubo.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.Pipe;
import com.kubo.databases.Elsewhere.Place;
import com.kubo.databases.Held.Part;
import com.kubo.databases.Held.State;
import com.kubo.databases.Store.Where;
import com.kubo.databases.StoreCommands.Found;
import com.kubo.databases.line.Names;
import com.kubo.databases.line.Road;
import com.kubo.databases.mongo.MongoFacts;
import com.kubo.databases.mongo.MongoTalk;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.RedisFacts;
import com.kubo.databases.redis.RedisTalk;
import com.kubo.databases.sql.SqlSeats;
import com.kubo.databases.sql.SqlTalk;
import com.kubo.files.ShellQuote;
import com.kubo.model.tools.PackageManager;
import com.kubo.network.TalkCommands;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Everything the screen of the databases asks: which there are, who calls them, and what each says of itself. Every call here waits
 * for its answer; none of them is made by the screen itself.
 */
public final class StoreReader implements AutoCloseable {

    /** What one look at the server gave. */
    public record Seen(Found found, Calls calls) {
    }

    /** How many keys are read to say what a Redis holds, before somebody opens it. */
    private static final int GLANCE = 600;
    private static final int PARTS = 4;
    private static final Duration LOOK = Duration.ofSeconds(25);
    private static final Duration WITHIN = Duration.ofSeconds(12);

    private final ServerConnection server;
    private final CommandService commands;
    private final RootSession root;
    private final RemoteRunner runner;
    private final DbService sql;
    private final Map<String, RedisTalk> talks = new ConcurrentHashMap<>();
    private final Map<String, SqlTalk> queries = new ConcurrentHashMap<>();
    private final Map<String, MongoTalk> sets = new ConcurrentHashMap<>();
    /** The servers a name stands for, once they were looked up. */
    private final Map<String, Names.Set> behind = new ConcurrentHashMap<>();
    private final SqlSeats seats = new SqlSeats();
    private final Map<String, Place> places = new ConcurrentHashMap<>();
    /** As who those of this server are asked, for the ones that did not let Kubo in by themselves. */
    private final Map<String, Place> signed = new ConcurrentHashMap<>();
    /** Whose client asks those that are elsewhere, by what they are: empty for the one of the server, else a container. */
    private final Map<Store.Kind, Optional<String>> clients = new ConcurrentHashMap<>();
    private volatile List<Store> there = List.of();
    /** Those a password was looked for already. */
    private final Set<String> tried = ConcurrentHashMap.newKeySet();

    public StoreReader(ServerConnection server, CommandService commands, RootSession root) {
        this.server = server;
        this.commands = commands;
        this.root = root;
        runner = new RemoteRunner(server, commands, root, CommandService.Origin.DATABASES);
        sql = new DbService(runner);
    }

    public DbService sql() {
        return sql;
    }

    public RemoteRunner runner() {
        return runner;
    }

    /** Which databases there are and who is connected to them. What it prints may hold a password: it goes in no journal. */
    public Seen look() {
        boolean rooted = runner.elevated();
        CommandEntry said = runner.unrecorded("sh -s", StoreCommands.READ, rooted, LOOK).answered();
        if (!said.output().contains("@@who")) {
            throw new IllegalStateException(said.error().isBlank() ? t("the server does not answer") : said.error().strip());
        }
        Found found = StoreCommands.parse(said.output());
        there = found.stores();
        Calls calls = Calls.NONE;
        CommandEntry talk = runner.unrecorded("sh -s", TalkCommands.READ, rooted, LOOK);
        if (!talk.output().isBlank()) {
            Set<Integer> listening = new HashSet<>();
            found.stores().forEach(store -> {
                listening.add(store.port());
                store.doors().forEach(door -> listening.add(door.port()));
            });
            calls = Calls.of(found, TalkCommands.parse(talk.output(), listening), own());
        }
        commands.add(new CommandEntry(said.executedAt(), t("the databases of the server"), rooted, said.exitCode(),
                t("{0} found", found.stores().size()), "",
                said.duration()), CommandService.Origin.DATABASES, false);
        return new Seen(found, calls);
    }

    /** Kubo's own lines to them, which the server sees like those of any program: by the key of the store, or its port when it is elsewhere. */
    private Map<String, Integer> own() {
        Map<String, Integer> all = new HashMap<>();
        talks.forEach((key, talk) -> {
            Place place = places.get(key);
            if (place == null || !place.here()) {
                all.merge(place == null ? key : ":" + place.port(), talk.lines(), Integer::sum);
            }
        });
        sets.forEach((key, talk) -> {
            Place place = places.get(key);
            if (place == null || !place.here()) {
                all.merge(place == null ? key : ":" + place.port(), talk.lines(), Integer::sum);
            }
        });
        queries.forEach((key, talk) -> {
            Place place = places.get(key);
            if (place != null || signed.containsKey(key) && key.contains(":")) {
                all.merge(place == null ? key : ":" + place.port(), talk.lines(), Integer::sum);
            }
        });
        return all;
    }

    /** What the folder of each takes, by its key. Only root sees in most of them. */
    public Map<String, Long> weigh(List<Store> stores) {
        Map<String, Long> all = new LinkedHashMap<>();
        List<Store> its = stores.stream().filter(one -> !one.keeps().isEmpty()).toList();
        if (its.isEmpty()) {
            return all;
        }
        List<String> folders = its.stream().map(Store::keeps).distinct().toList();
        CommandEntry said = runner.unrecorded("sh -s", StoreCommands.weigh(folders), runner.elevated(), Duration.ofSeconds(8L + 6L * folders.size()));
        Map<String, Long> weighed = StoreCommands.weighed(said.output(), folders);
        its.forEach(one -> {
            Long bytes = weighed.get(one.keeps());
            if (bytes != null) {
                all.put(one.key(), bytes);
            }
        });
        return all;
    }

    // Each of them

    /** Asks the database itself what it is and what it holds. */
    public Held read(Held held) {
        Store store = held.store();
        if (!store.runs()) {
            return held.said(State.STOPPED, "");
        }
        return switch (store.kind()) {
            case REDIS -> redis(held);
            case POSTGRES, MYSQL -> sql(held);
            case MONGO -> mongo(held);
        };
    }

    private Held redis(Held held) {
        try {
            RedisTalk talk = talk(held.store());
            RedisFacts facts = facts(held.store(), talk);
            long rate = talk.rate(facts);
            facts = rate < 0 ? facts : facts.paced(rate);
            List<Part> parts = new ArrayList<>();
            int more = 0;
            RedisFacts.Base first = facts.bases().stream().max(Comparator.comparingLong(RedisFacts.Base::keys)).orElse(null);
            if (first != null) {
                RedisTalk.Sample sample = talk.sample(first.index(), "*", GLANCE, read -> { }, () -> false);
                List<Family> families = Family.of(sample.keys());
                // A part of the keys was read: what it says of them all is a measure of it.
                double times = sample.keys().isEmpty() ? 1 : Math.max(1, (double) sample.total() / sample.keys().size());
                families.stream().limit(PARTS).forEach(one -> parts.add(new Part(one.pattern(), Math.round(one.bytes() * times),
                        Math.round(one.keys().size() * times))));
                more = Math.max(0, families.size() - PARTS);
            }
            return held.redis(facts, parts, more);
        } catch (RedisTalk.Locked locked) {
            return held.said(State.LOCKED, locked.getMessage());
        } catch (RuntimeException failed) {
            return held.said(State.SILENT, failed.getMessage());
        }
    }

    /** What it says of itself. The first time it wants a password, the one it was started with is tried. */
    private RedisFacts facts(Store store, RedisTalk talk) {
        try {
            return talk.facts();
        } catch (RedisTalk.Locked locked) {
            char[] password = tried.add(store.key()) ? given(store) : null;
            if (password == null) {
                throw locked;
            }
            talk.sign("", password);
            return talk.facts();
        }
    }

    private Held sql(Held held) {
        Store store = held.store();
        Db.Instance instance = store.instance();
        boolean outside = store.where() == Where.OUTSIDE;
        if (outside && (!places.containsKey(store.key()) || client(store.kind()) == null)) {
            return held.said(State.READ, "");
        }
        if (!outside && !signed.containsKey(store.key()) && sql.needsRoot(instance)) {
            return held.said(State.CLOSED, "");
        }
        try {
            Db.Overview all = outside || signed.containsKey(store.key()) ? query(store).overview() : sql.overview(instance);
            List<Part> parts = all.databases().stream().filter(one -> !one.system()).sorted(Comparator.comparingLong(Db.Database::bytes).reversed())
                    .map(one -> new Part(one.name(), one.bytes(), one.tables())).toList();
            return held.sql(parts.subList(0, Math.min(PARTS, parts.size())), Math.max(0, parts.size() - PARTS), all.bytes());
        } catch (SqlTalk.Locked locked) {
            return held.said(State.LOCKED, locked.getMessage());
        } catch (RuntimeException failed) {
            return held.said(SqlTalk.locked(failed.getMessage()) ? State.LOCKED : State.SILENT, failed.getMessage());
        }
    }

    // The way to a PostgreSQL or a MySQL

    /** The line to one, the same one as long as the screen is open. */
    public SqlTalk query(Store store) {
        return queries.computeIfAbsent(store.key(), key -> new SqlTalk(store.instance().engine(), (base, tool) -> {
            Place place = places.getOrDefault(key, signed.get(key));
            if (place == null) {
                return pipe(SqlTalk.command(store.instance(), base, tool), new byte[0], sql.asRoot(store.instance()));
            }
            String client = store.where() == Where.OUTSIDE ? client(store.kind()) : store.docker() ? store.name() : "";
            if (client == null) {
                throw new IOException(t("this server has nothing to ask a {0} with", store.kind().word()));
            }
            return asked(place, client, base, tool);
        }, (store.docker() ? "docker exec " + store.name() + " " : "") + (store.kind() == Store.Kind.POSTGRES ? "psql" : "mysql")
                + (store.where() == Where.OUTSIDE ? " -h " + store.address() : ""), commands, seats));
    }

    private Pipe asked(Place place, String client, String base, SqlTalk.Tool tool) throws IOException {
        return pipe(SqlTalk.command(place, base, client, tool), (place.password() + "\n").getBytes(StandardCharsets.UTF_8), !client.isEmpty());
    }

    /** @param first what the command itself is given before anything else */
    private Pipe pipe(String command, byte[] first, boolean asRoot) throws IOException {
        if (!asRoot || !runner.elevated()) {
            return server.pipe(command, first, WITHIN);
        }
        Privilege.Command wrapped = root.privilege().asRootReadingInput(command);
        byte[] word = wrapped.input() == null ? new byte[0] : wrapped.input();
        byte[] all = Arrays.copyOf(word, word.length + first.length);
        System.arraycopy(first, 0, all, word.length, first.length);
        return server.pipe(wrapped.command(), all, WITHIN);
    }

    /** Whose client can ask one that is elsewhere: empty for the one of the server, else a container of the same kind; null when there is none. */
    public String client(Store.Kind kind) {
        Optional<String> known = clients.get(kind);
        if (known == null) {
            boolean own = !runner.unrecorded(kind == Store.Kind.POSTGRES ? "command -v psql" : "command -v mariadb || command -v mysql", null, false,
                    Duration.ofSeconds(8)).answered().output().isBlank();
            known = own ? Optional.of("") : there.stream().filter(one -> one.docker() && one.runs() && one.kind() == kind).map(Store::name)
                    .findFirst();
            clients.put(kind, known);
        }
        return known.orElse(null);
    }

    /** What brings such a client, by the name each distribution gives it. Null where Kubo does not know how. */
    public String brings(Store.Kind kind) {
        String its = runner.unrecorded("for one in apt-get dnf yum pacman zypper apk; do command -v $one >/dev/null && echo $one && break; done",
                null, false,
                Duration.ofSeconds(8)).answered().output().strip();
        boolean post = kind == Store.Kind.POSTGRES;
        String name = switch (PackageManager.of(its)) {
            case APT -> post ? "postgresql-client" : "default-mysql-client";
            case DNF, YUM -> post ? "postgresql" : "mariadb";
            case PACMAN -> post ? "postgresql-libs" : "mariadb-clients";
            case ZYPPER -> post ? "postgresql" : "mariadb-client";
            case APK -> post ? "postgresql-client" : "mariadb-client";
            case NONE -> null;
        };
        return name == null ? null : PackageManager.of(its).install(name);
    }

    /** @param command what {@link #brings} said */
    public void bring(String command) {
        CommandEntry entry = runner.asRoot(command, Duration.ofMinutes(5));
        clients.clear();
        if (entry.exitCode() != 0) {
            throw new IllegalStateException(entry.error().isBlank() ? t("no answer")
                    : entry.error().strip().lines().reduce((one, two) -> two).orElse(""));
        }
    }

    private Held mongo(Held held) {
        if (held.store().where() == Where.OUTSIDE && !places.containsKey(held.store().key())) {
            return held.said(State.READ, "");
        }
        try {
            List<MongoFacts.Base> bases = bases(held.store(), set(held.store()));
            List<Part> parts = bases.stream().filter(one -> !one.system()).map(one -> new Part(one.name(), one.bytes(), -1)).toList();
            return held.sql(parts.subList(0, Math.min(PARTS, parts.size())), Math.max(0, parts.size() - PARTS), bases.stream()
                    .mapToLong(one -> Math.max(0, one.bytes())).sum());
        } catch (MongoTalk.Locked locked) {
            return held.said(State.LOCKED, locked.getMessage());
        } catch (RuntimeException failed) {
            return held.said(State.SILENT, failed.getMessage());
        }
    }

    /** The first time it wants a name and a password, those it was started with are tried. */
    private List<MongoFacts.Base> bases(Store store, MongoTalk talk) {
        try {
            return talk.bases();
        } catch (MongoTalk.Locked locked) {
            if (!store.docker() || talk.signed() || !tried.add(store.key())) {
                throw locked;
            }
            String told = runner.unrecorded(StoreCommands.told(store.name()), null, runner.elevated(), Duration.ofSeconds(10)).output();
            char[] password = StoreCommands.password(store.kind(), told);
            Map<String, String> its = StoreCommands.variables(told);
            String user = its.getOrDefault("MONGO_INITDB_ROOT_USERNAME", its.getOrDefault("MONGODB_ROOT_USER", "root"));
            if (password == null) {
                throw locked;
            }
            talk.sign(user, password, "admin");
            try {
                return talk.bases();
            } catch (MongoTalk.Locked other) {
                talk.sign("", null, "");
                throw locked;
            }
        }
    }

    // The way to a MongoDB

    /** The line to one, or to the set it is one of, the same as long as the screen is open. */
    public MongoTalk set(Store store) {
        return sets.computeIfAbsent(store.key(), key -> {
            Place place = places.get(key);
            MongoTalk talk = new MongoTalk(place == null ? inside(store) : outside(place), store.docker() ? "docker exec -it " + store.name()
                    + " mongosh" : "mongosh " + (place == null ? "mongodb://" + host(store) + ":" + store.port()
                    : (place.more().named() ? "" : "mongodb://") + place.typed()), commands);
            if (place != null && !place.password().isEmpty()) {
                talk.sign(place.user(), place.password().toCharArray(), place.more().by());
            }
            return talk;
        });
    }

    /** One of this server. The others of its set are known by the names its containers have among themselves. */
    private MongoTalk.Way inside(Store store) {
        Names.Seat own = new Names.Seat(store.docker() ? store.name() : host(store), store.port());
        return new MongoTalk.Way() {
            @Override
            public List<Names.Seat> seats() {
                return List.of(own);
            }

            @Override
            public Road road(Names.Seat seat) {
                if (seat.equals(own)) {
                    return StoreReader.this.road(store);
                }
                Store other = there.stream().filter(one -> one.kind() == Store.Kind.MONGO && one.docker() && (one.name().equals(seat.host())
                        || one.called().equals(seat.host()) && one.project().equals(store.project()) || one.address().equals(seat.host())))
                        .findFirst().orElse(null);
                return other == null ? Road.from(server, seat.host(), seat.port()) : Road.inside(server, other.name(), other.address(), seat.port(),
                        () -> runner.elevated() ? root.privilege() : null);
            }

            @Override
            public String by() {
                return "";
            }
        };
    }

    private MongoTalk.Way outside(Place place) {
        return new MongoTalk.Way() {
            @Override
            public List<Names.Seat> seats() throws IOException {
                return StoreReader.this.seats(place);
            }

            @Override
            public Road road(Names.Seat seat) {
                Road road = place.here() ? Road.direct(seat.host(), seat.port()) : Road.from(server, seat.host(), seat.port());
                return place.encrypted() ? road.encrypted(seat.host(), place.trusting()) : road;
            }

            @Override
            public String by() {
                Names.Set its = behind.get(place.host());
                java.util.regex.Matcher told = java.util.regex.Pattern.compile("(?i)authSource=([^&]+)").matcher(its == null ? "" : its.words());
                return !place.more().by().isEmpty() ? place.more().by() : told.find() ? told.group(1) : place.base();
            }
        };
    }

    /** The servers behind an address: one, those it lists, or those the directory of names tells for it. */
    private List<Names.Seat> seats(Place place) throws IOException {
        List<Names.Seat> all = new ArrayList<>();
        if (place.more().named()) {
            Names.Set known = behind.get(place.host());
            if (known == null) {
                known = named(place);
                behind.put(place.host(), known);
            }
            return known.seats();
        }
        all.add(new Names.Seat(place.host(), place.port()));
        for (String one : place.more().others()) {
            int colon = one.lastIndexOf(':');
            all.add(new Names.Seat(one.substring(0, colon), Integer.parseInt(one.substring(colon + 1))));
        }
        return all;
    }

    private Names.Set named(Place place) throws IOException {
        if (place.here()) {
            return Names.here(place.host());
        }
        IOException wrong = null;
        String said = runner.unrecorded("sed -n 's/^[[:space:]]*nameserver[[:space:]]*//p' /etc/resolv.conf", null, false, Duration.ofSeconds(8))
                .answered().output();
        for (String one : said.lines().map(String::strip).filter(one -> !one.isEmpty()).limit(3).toList()) {
            try {
                return Names.of(Road.from(server, one, 53), place.host());
            } catch (IOException silent) {
                wrong = silent;
            }
        }
        // Some resolvers only answer the short way, which no line carries: this computer knows the same names.
        try {
            return Names.here(place.host());
        } catch (IOException unknown) {
            throw wrong == null ? unknown : wrong;
        }
    }

    // The way to a Redis

    /** The line to a Redis, the same one as long as the screen is open. */
    public RedisTalk talk(Store store) {
        return talks.computeIfAbsent(store.key(), key -> {
            RedisTalk talk = new RedisTalk(road(store), store.docker() ? "docker exec " + store.name() + " redis-cli" : "redis-cli -h " + host(store)
                    + " -p "
                    + store.port(), commands);
            Place place = places.get(key);
            if (place != null && !place.password().isEmpty()) {
                talk.sign(place.user(), place.password().toCharArray());
            }
            return talk;
        });
    }

    private Road road(Store store) {
        Place place = places.get(store.key());
        if (place != null) {
            Road road = place.here() ? Road.direct(place.host(), place.port()) : Road.from(server, place.host(), place.port());
            return place.encrypted() ? road.encrypted(place.host(), place.trusting()) : road;
        }
        return store.docker() ? Road.inside(server, store.name(), store.address(), store.port(), () -> runner.elevated() ? root.privilege() : null)
                : Road.from(server, host(store), store.port());
    }

    private static String host(Store store) {
        return store.address().isEmpty() ? "127.0.0.1" : store.address();
    }

    /** One that is not on the server, reached as it is said here from now on. */
    public Store add(Place place) {
        Store store = place.store();
        leave(store.key());
        places.put(store.key(), place);
        return store;
    }

    public Place place(Store store) {
        return places.get(store.key());
    }

    public void drop(Store store) {
        places.remove(store.key());
        leave(store.key());
    }

    private void leave(String key) {
        RedisTalk before = talks.remove(key);
        if (before != null) {
            before.close();
        }
        MongoTalk set = sets.remove(key);
        if (set != null) {
            set.close();
        }
        SqlTalk asked = queries.remove(key);
        if (asked != null) {
            asked.close();
        }
    }

    /** Whether it answers, with what it said when it does not. Nothing of it is kept. */
    public String knock(Place place) {
        Road road = place.here() ? Road.direct(place.host(), place.port()) : Road.from(server, place.host(), place.port());
        road = place.encrypted() ? road.encrypted(place.host(), place.trusting()) : road;
        if (place.kind() == Store.Kind.REDIS) {
            try (RedisTalk talk = new RedisTalk(road, "redis-cli -h " + place.host() + " -p " + place.port(), commands)) {
                if (!place.password().isEmpty()) {
                    talk.sign(place.user(), place.password().toCharArray());
                }
                talk.facts();
                return "";
            } catch (RedisTalk.Locked locked) {
                return place.password().isEmpty() ? t("it wants a password") : t("not this password");
            } catch (RuntimeException failed) {
                return failed.getMessage();
            }
        }
        if (place.kind() == Store.Kind.MONGO) {
            behind.remove(place.host());
            try (MongoTalk talk = new MongoTalk(outside(place), "mongosh " + place.typed(), commands)) {
                if (!place.password().isEmpty()) {
                    talk.sign(place.user(), place.password().toCharArray(), place.more().by());
                }
                talk.bases();
                return "";
            } catch (MongoTalk.Locked locked) {
                return place.password().isEmpty() ? t("it wants a password") : t("not this name or not this password");
            } catch (RuntimeException failed) {
                return failed.getMessage();
            }
        }
        String client = place.kind().sql() ? client(place.kind()) : null;
        if (client != null) {
            try (SqlTalk talk = new SqlTalk(place.store().instance().engine(), (base, tool) -> asked(place, client, base, tool), "", null)) {
                talk.databases();
                return "";
            } catch (SqlTalk.Locked locked) {
                return place.password().isEmpty() ? t("it wants a password") : t("not this password");
            } catch (RuntimeException failed) {
                String said = failed.getMessage() == null ? "" : failed.getMessage();
                return said.matches("(?is).*(certificate verify failed|self.signed certificate|does not match host name|unable to get local issuer).*")
                        ? Road.unvouched(place.host()) : said;
            }
        }
        try {
            road.open().close();
            return "";
        } catch (IOException failed) {
            return failed.getMessage();
        }
    }

    /** The password it was started with, when what tells it may be read. */
    private char[] given(Store store) {
        try {
            if (store.docker()) {
                return StoreCommands.password(store.kind(), runner.unrecorded(StoreCommands.told(store.name()), null, runner.elevated(),
                        Duration.ofSeconds(10)).output());
            }
            if (store.where() == Where.HOST && !store.config().isEmpty() && runner.elevated()) {
                String said = runner.unrecorded("sed -n 's/^[[:space:]]*requirepass[[:space:]]*//p' " + ShellQuote.quote(store.config())
                        + " | tail -n 1",
                        null, true, Duration.ofSeconds(10)).output().strip().replaceAll("^\"|\"$", "");
                return said.isEmpty() ? null : said.toCharArray();
            }
        } catch (RuntimeException unread) {
            return null;
        }
        return null;
    }

    /** Signs in to it as this from now on. */
    public void sign(Store store, String user, char[] password) {
        Place place = places.get(store.key());
        if (store.kind().sql()) {
            if (place == null) {
                signed.put(store.key(), new Place(store.kind(), "127.0.0.1", store.port(), false, true, user,
                        password == null ? "" : new String(password), "",
                        false, store.name()));
            }
            query(store).again();
        } else if (store.kind() == Store.Kind.MONGO) {
            set(store).sign(user, password, place == null ? "" : place.more().by());
        } else {
            talk(store).sign(user, password);
        }
        if (place != null) {
            places.put(store.key(), new Place(place.kind(), place.host(), place.port(), place.encrypted(), place.trusting(), user,
                    password == null ? "" : new String(password), place.base(), place.here(), place.name(), place.more()));
        }
    }

    /** Which addresses these names stand for, as the server finds them. */
    public Map<String, Set<String>> resolve(List<String> hosts) {
        return resolve(hosts, places.values());
    }

    private Map<String, Set<String>> resolve(List<String> hosts, java.util.Collection<Place> places) {
        Map<String, Set<String>> all = new LinkedHashMap<>();
        if (hosts.isEmpty()) {
            return all;
        }
        StringBuilder script = new StringBuilder();
        // The name of a set stands for the addresses of all its servers.
        Map<String, String> whose = new HashMap<>();
        List<String> each = new ArrayList<>();
        for (String host : hosts) {
            Place set = places.stream().filter(one -> one.host().equals(host) && one.kind() == Store.Kind.MONGO).findFirst().orElse(null);
            each.add(host);
            for (Names.Seat seat : set == null ? List.<Names.Seat>of() : quietly(set)) {
                each.add(seat.host());
                whose.put(seat.host(), host);
            }
        }
        each.stream().distinct().forEach(host -> script.append("echo ").append(ShellQuote.quote("@@" + host)).append("; timeout 3 getent ahosts ")
                .append(ShellQuote.quote(host))
                .append(" | awk '{ print $1 }' | sort -u\n"));
        String now = "";
        for (String line : runner.unrecorded("sh -s", script.toString(), false, Duration.ofSeconds(6L + 3L * each.size())).output().lines()
                .toList()) {
            if (line.startsWith("@@")) {
                now = whose.getOrDefault(line.substring(2), line.substring(2));
                all.computeIfAbsent(now, host -> new HashSet<>(Set.of(host)));
            } else if (all.containsKey(now)) {
                all.get(now).add(line.strip());
            }
        }
        return all;
    }

    private List<Names.Seat> quietly(Place set) {
        try {
            return seats(set);
        } catch (IOException | RuntimeException unknown) {
            return List.of();
        }
    }

    /** The addresses those that call them were given, with their password when it is in it, and the numbers each stands for. */
    public Map<Place, Set<String>> told(List<Calls.Far> far) {
        Map<Place, Set<String>> told = new LinkedHashMap<>();
        for (String caller : far.stream().flatMap(one -> one.callers().stream()).filter(one -> one.who() == Calls.Who.CONTAINER)
                .map(Calls.Caller::name).distinct().toList()) {
            List<Place> all = variables(caller).values().stream().map(value -> Elsewhere.of(value, null)).filter(one -> one != null
                    && far.stream().anyMatch(its -> its.kind() == one.kind())).toList();
            Map<String, Set<String>> names = resolve(all.stream().map(Place::host).distinct().toList(), all);
            all.forEach(one -> told.putIfAbsent(one, names.getOrDefault(one.host(), Set.of(one.host()))));
        }
        return told;
    }

    /** What a container has for its variables: an address of a database may be among them. */
    public Map<String, String> variables(String container) {
        return StoreCommands.variables(runner.unrecorded(StoreCommands.told(container), null, runner.elevated(), Duration.ofSeconds(10)).output());
    }

    /** Root was turned on or off: what was refused may be read now. */
    public void again() {
        tried.clear();
        clients.clear();
    }

    @Override
    public void close() {
        talks.values().forEach(RedisTalk::close);
        talks.clear();
        queries.values().forEach(SqlTalk::close);
        queries.clear();
        sets.values().forEach(MongoTalk::close);
        sets.clear();
    }
}
