package com.kubo.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;

import com.kubo.command.CommandService;
import com.kubo.databases.line.Names.Seat;
import com.kubo.databases.line.Road;
import com.kubo.databases.mongo.MongoTalk.Effort;
import com.kubo.databases.mongo.MongoTalk.Look;
import com.kubo.databases.mongo.MongoTalk.Page;
import com.kubo.databases.mongo.MongoTalk.Put;
import com.kubo.databases.mongo.MongoTalk.Refused;
import com.kubo.databases.mongo.MongoTalk.Right;
import com.kubo.databases.mongo.MongoTalk.Step;
import com.kubo.databases.mongo.MongoTalk.Twice;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Kubo's own MongoDB client against real servers: one of today with people, one of before without any, and a set of three whose first
 * server cannot be reached. No window. What it says is compared with what mongosh says. Needs Docker.
 */
public final class MongoTalkOnServer {

    private static final int PORT = 2431;
    private static final String NAME = "kubo-mongo-talk";
    private static final String NET = "kubo-mongo-net";

    private MongoTalkOnServer() {
    }

    private static String shell(String server, String who, String base, String script) {
        List<String> all = new ArrayList<>(List.of("docker", "exec", NAME + server, "mongosh", "--quiet"));
        if (!who.isEmpty()) {
            all.addAll(List.of("-u", who, "-p", "pass", "--authenticationDatabase", "admin"));
        }
        all.addAll(List.of(base, "--eval", script));
        return DataLab.run(30, all.toArray(String[]::new)).strip();
    }

    private static MongoTalk talk(List<Seat> seats, int shift, CommandService journal) {
        return new MongoTalk(new MongoTalk.Way() {
            @Override
            public List<Seat> seats() {
                return seats;
            }

            @Override
            public Road road(Seat seat) {
                return Road.direct("127.0.0.1", seat.port() + shift);
            }

            @Override
            public String by() {
                return "";
            }
        }, "mongosh", journal);
    }

    private static MongoTalk talk(int port, CommandService journal) {
        return talk(List.of(new Seat("127.0.0.1", port)), 0, journal);
    }

    private static <T extends RuntimeException> T refused(Class<T> kind, Supplier<?> what) {
        try {
            what.get();
        } catch (RuntimeException said) {
            if (kind.isInstance(said)) {
                return kind.cast(said);
            }
            throw said;
        }
        throw new AssertionError("not refused");
    }

    private static void until(String what, java.util.function.BooleanSupplier so, long millis) throws InterruptedException {
        long end = System.currentTimeMillis() + millis;
        while (!so.getAsBoolean() && System.currentTimeMillis() < end) {
            Thread.sleep(200);
        }
        check(what, so.getAsBoolean());
    }

    private interface Part {
        void go() throws Exception;
    }

    private static void go(String name, Part part) {
        try {
            part.go();
        } catch (Throwable why) {
            note("in " + name);
            broke(why);
            why.printStackTrace(System.out);
        }
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        String[] all = {NAME, NAME + "-old", NAME + "-0", NAME + "-1", NAME + "-2"};
        List<String> gone = new ArrayList<>(List.of("docker", "rm", "-f", "-v"));
        gone.addAll(List.of(all));
        DataLab.run(60, gone.toArray(String[]::new));
        try {
            DataLab.run(20, "docker", "network", "create", NET);
            DataLab.must(60, "docker", "run", "-d", "--name", NAME, "-p", "127.0.0.1:" + PORT + ":27017", "-e", "MONGO_INITDB_ROOT_USERNAME=nell",
                    "-e", "MONGO_INITDB_ROOT_PASSWORD=pass", "mongo:8.0", "--wiredTigerCacheSizeGB", "0.25");
            DataLab.must(60, "docker", "run", "-d", "--name", NAME + "-old", "-p", "127.0.0.1:" + (PORT + 1) + ":27017", "mongo:7",
                    "--wiredTigerCacheSizeGB", "0.25");
            for (int i = 0; i < 3; i++) {
                DataLab.must(60, "docker", "run", "-d", "--name", NAME + "-" + i, "--network", NET, "-p", "127.0.0.1:" + (PORT + 10 + i) + ":"
                        + (27017 + i), "mongo:8.0", "--replSet", "rs0", "--bind_ip_all", "--port", String.valueOf(27017 + i),
                        "--wiredTigerCacheSizeGB", "0.25");
            }
            until("they are up", () -> shell("", "nell", "admin", "db.hello().ok").equals("1")
                    && shell("-old", "", "admin", "db.hello().ok").equals("1"), 60_000);
            CommandService journal = new CommandService();
            try (MongoTalk talk = talk(PORT, journal)) {
                go("who comes in", () -> whoComesIn(talk));
                go("documents", () -> documents(talk));
                go("what is looked for", () -> lookedFor(talk));
                go("indexes", () -> indexes(talk));
                go("commands", () -> commands(talk));
                go("files", () -> files(talk));
                go("people", () -> people(talk));
                go("what is done", () -> done(talk));
            }
            String said = journal.getHistory().stream().map(one -> one.command() + one.output() + one.error()).reduce("", (a, b) -> a + "\n" + b);
            check("no password in the journal", !said.contains("pass") || !said.contains("\"pass\"") && !said.contains("'pass'"));
            note("journal: " + journal.getHistory().size() + " lines, such as " + journal.getHistory().stream().map(one -> one.command()).distinct()
                    .skip(3).limit(6).toList());
            go("one of before", () -> old(talk(PORT + 1, new CommandService())));
            go("a set", MongoTalkOnServer::set);
        } finally {
            DataLab.run(60, gone.toArray(String[]::new));
            DataLab.run(20, "docker", "network", "rm", NET);
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static String nell(String script) {
        return shell("", "nell", "shop", script);
    }

    private static void whoComesIn(MongoTalk talk) {
        refused(MongoTalk.Locked.class, talk::bases);
        check("without a password the door stays shut", true);
        talk.sign("nell", "wrong".toCharArray(), "");
        refused(MongoTalk.Locked.class, talk::bases);
        check("a wrong one is told", true);
        talk.sign("nell", "pass".toCharArray(), "");
        check("the right one comes in", talk.bases().stream().anyMatch(one -> one.name().equals("admin")));
        MongoFacts facts = talk.facts();
        check("it says what it is: " + facts.version(), facts.version().startsWith("8.") && facts.writes() && !facts.open());
        check("and what it takes: " + facts.memory() + " " + facts.used() + " of " + facts.most(), facts.used() > 0 && facts.most() > 0
                && facts.uptime() > 0 && facts.lines() > 0);
    }

    private static void documents(MongoTalk talk) throws Exception {
        nell("db.customers.insertMany([...Array(40).keys()].map(i => ({ _id: new ObjectId(String(i).padStart(24, '0')), name: 'Customer ' + i,"
                + " city: ['Lyon', 'Lille'][i % 2], since: new Date(2026, 0, 1 + i) })));"
                + "db.orders.insertMany([...Array(3000).keys()].map(i => ({ customer_id: new ObjectId(String(i % 40).padStart(24, '0')),"
                + " total: NumberDecimal(String(i / 10)), state: ['paid', 'sent', 'new'][i % 3], placed: new Date(2026, 5, 1 + i % 28),"
                + " lines: [{ sku: 'a' + i % 9, count: i % 4 }], note: 'x'.repeat(i % 50) })));"
                + "db.createView('paid', 'orders', [{ $match: { state: 'paid' } }]);"
                + "db.createCollection('journal', { capped: true, size: 4096 });"
                + "db.createCollection('heat', { timeseries: { timeField: 'at', metaField: 'room' } });"
                + "db.heat.insertOne({ at: new Date(), room: 'a', c: 21 }); db.events.createIndex({ at: 1 }, { expireAfterSeconds: 3600 });"
                + "db.events.createIndex({ title: 'text', body: 'text' }, { weights: { title: 5 }, name: 'words' })");
        List<Box> boxes = talk.boxes("shop");
        note(boxes.stream().map(one -> one.name() + " " + one.kind() + " " + one.count() + " " + one.bytes()).toList().toString());
        Box orders = boxes.stream().filter(one -> one.name().equals("orders")).findFirst().orElseThrow();
        check("its collections, each for what it is", boxes.size() == 6 && orders.count() == 3000 && orders.bytes() > 0
                && boxes.stream().map(Box::kind).distinct().count() == 3);
        check("nothing of the server's own", boxes.stream().noneMatch(one -> one.name().startsWith("system.")));
        Page page = talk.find("shop", "orders", Look.ALL, 50);
        check("the first ones, and there are more", page.documents().size() == 50 && page.next() != 0);
        Page next = talk.next("shop", "orders", page.next(), 50);
        check("the next ones are others", next.documents().size() == 50 && !next.documents().get(0).get("_id").equals(page.documents().get(0)
                .get("_id")));
        talk.leave("shop", "orders", next.next());
        Map<String, Object> one = page.documents().get(7);
        String id = ((Bson.Id) one.get("_id")).hex();
        check("as mongosh says it", MongoText.document(MongoText.write(one)).equals(one) && nell("EJSON.stringify(db.orders.findOne({_id:"
                + " ObjectId('" + id + "')}))").contains(MongoPaper.said(one.get("total"))));
        Map<String, Object> changed = new java.util.LinkedHashMap<>(one);
        changed.put("state", "late");
        changed.put("total", Bson.Exact.of("12.34"));
        talk.replace("shop", "orders", one, changed);
        check("changed there", nell("db.orders.findOne({_id: ObjectId('" + id + "')}).total.toString()").equals("12.34"));
        refused(MongoTalk.Moved.class, () -> {
            talk.replace("shop", "orders", one, changed);
            return 0;
        });
        check("what somebody else changed is not written over", true);
        List<Map<String, Object>> away = talk.remove("shop", "orders", List.of(one.get("_id")));
        check("taken away, and given back for the way back", away.size() == 1 && away.get(0).get("state").equals("late")
                && nell("db.orders.countDocuments()").equals("2999"));
        talk.insert("shop", "orders", away.get(0));
        check("there again", nell("db.orders.countDocuments({state: 'late'})").equals("1"));
        Refused twice = refused(Refused.class, () -> {
            talk.insert("shop", "orders", away.get(0));
            return 0;
        });
        note("twice: " + twice.getMessage());
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 2500; i++) {
            many.add(doc("_id", i % 2400, "word", "w" + i, "at", Instant.now()));
        }
        long[] told = new long[1];
        Put stops = talk.insert("shop", "words", many.iterator(), Twice.LEAVE, count -> told[0] = count, () -> false);
        check("many at once, those that are there left alone: " + stops, stops.put() == 2400 && stops.left() == 100 && told[0] > 0);
    }

    private static void lookedFor(MongoTalk talk) {
        Map<String, Shape> shapes = shapes(talk);
        Shape orders = shapes.get("orders");
        check("its fields", orders.at("total") != null && orders.at("state").few() && orders.at("lines.sku") != null);
        for (String[] one : new String[][] {{"state = sent and total > 200", "{state: 'sent', total: {$gt: 200}}"},
                {"total <= 5", "{total: {$lte: 5}}"},
                {"{ 'lines.sku': 'a3' }", "{'lines.sku': 'a3'}"}, {"late", "{state: 'late'}"}, {"placed > 2026-06-20", "{placed: {$gt:"
                        + " ISODate('2026-06-20T00:00:00Z')}}"}}) {
            Map<String, Object> filter = MongoAsk.read(one[0], orders);
            String there = nell("db.orders.countDocuments(" + one[1] + ")");
            check(one[0] + " finds " + there + " as " + MongoText.line(filter), String.valueOf(talk.count("shop", "orders", filter)).equals(there));
        }
        Look look = new Look(MongoAsk.read("total > 298", orders), doc("total", -1), Map.of());
        List<Map<String, Object>> found = talk.find("shop", "orders", look, 100).documents();
        check("the largest first", MongoPaper.said(found.get(0).get("total")).equals("299.9") && found.size() == 19);
        Effort effort = talk.effort("shop", "orders", look, 100);
        check("what it had to read: " + effort, effort.index().isEmpty() && effort.read() == 3000 && effort.given() == 19);
        List<Shape.Question> asked = Shape.questions(shapes);
        List<Integer> known = talk.known("shop", asked.stream().map(one -> Map.entry(one.to(), one.names())).toList());
        List<Shape.Link> links = Shape.links(asked, known);
        check("what links them: " + links, links.stream().anyMatch(one -> one.box().equals("orders") && one.path().equals("customer_id")
                && one.to().equals("customers")));
        List<BoxFlaw> flaws = BoxFlaw.of(talk.facts(), talk.boxes("shop"), shapes, Instant.now());
        note("flaws: " + flaws.stream().map(one -> one.kind() + " " + (one.box() == null ? "" : one.box().name()) + " " + one.about()).toList());
        note("ready: " + MongoReady.of(talk.boxes("shop"), shapes, links, 6).stream().map(MongoReady::command).toList());
        for (MongoReady one : MongoReady.of(talk.boxes("shop"), shapes, links, 6)) {
            MongoShell.Told said = MongoShell.run(talk, "shop", MongoShell.read(one.command()).get(0), 20);
            check("a ready question answers: " + one.said(), !said.documents().isEmpty());
        }
    }

    private static Map<String, Shape> shapes(MongoTalk talk) {
        List<Box> boxes = talk.boxes("shop");
        List<List<Map<String, Object>>> samples = talk.samples("shop", boxes, 60);
        Map<String, Shape> all = new java.util.LinkedHashMap<>();
        for (int i = 0; i < boxes.size(); i++) {
            all.put(boxes.get(i).name(), Shape.of(samples.get(i)));
        }
        return all;
    }

    private static void indexes(MongoTalk talk) {
        String name = talk.index("shop", "orders", doc("customer_id", 1), Map.of());
        check("made there: " + name, nell("db.orders.getIndexes().map(i => i.name).join()").contains(name));
        Look look = new Look(doc("customer_id", new Bson.Id("000000000000000000000007")), Map.of(), Map.of());
        Effort effort = talk.effort("shop", "orders", look, 100);
        check("it helps: " + effort, effort.index().equals(name) && effort.read() == effort.given());
        talk.hide("shop", "orders", name, true);
        check("put aside", talk.effort("shop", "orders", look, 100).index().isEmpty());
        talk.hide("shop", "orders", name, false);
        talk.dropIndex("shop", "orders", name);
        check("gone", !nell("db.orders.getIndexes().map(i => i.name).join()").contains(name));
        Refused why = refused(Refused.class, () -> talk.index("shop", "orders", doc("state", 1), doc("unique", true)));
        note("not unique: " + why.getMessage());
        Map<String, Object> rule = MongoRule.of(shapes(talk).get("customers"));
        talk.rule("shop", "customers", rule, true);
        refused(Refused.class, () -> {
            talk.insert("shop", "customers", doc("name", 12));
            return 0;
        });
        check("a rule made of what is there refuses the rest: " + MongoText.line(rule), true);
        talk.insert("shop", "customers", doc("name", "nell", "city", "Lyon", "since", Instant.now()));
        check("and takes what looks like it", nell("db.customers.countDocuments()").equals("41"));
        talk.rule("shop", "customers", Map.of(), true);
        talk.create("shop", "drafts", Map.of());
        talk.rename("shop", "drafts", "sketches");
        check("another name", nell("db.getCollectionNames().includes('sketches')").equals("true"));
        talk.drop("shop", "sketches");
        check("dropped", nell("db.getCollectionNames().includes('sketches')").equals("false"));
    }

    private static void commands(MongoTalk talk) {
        for (String[] one : new String[][] {{"db.orders.find({ state: 'sent' }, { total: 1 }).sort({ total: -1 }).limit(3)", "3"},
                {"db.orders.aggregate([{ $group: { _id: '$state', many: { $sum: 1 } } }, { $sort: { many: -1 } }])", "4"},
                {"db.orders.distinct('state')", "4"}, {"db.orders.countDocuments({ state: 'sent' })", "1"}, {"db.stats()", "1"},
                {"show collections", "7"}, {"db.orders.getIndexes()", "1"}, {"db.customers.findOne({ city: 'Lyon' })", "1"},
                {"show dbs", String.valueOf(talk.bases().size())}}) {
            MongoShell.Told told = MongoShell.run(talk, "shop", MongoShell.read(one[0]).get(0), 50);
            check(one[0] + " gives " + told.documents().size() + " " + told.words(), String.valueOf(told.documents().size()).equals(one[1])
                    || !told.words().isBlank() && one[1].equals("1"));
        }
        MongoShell.Told told = MongoShell.run(talk, "shop", MongoShell.read("db.customers.updateMany({ city: 'Lille' }, { $set: { far: true } })")
                .get(0), 50);
        check("changed: " + told.words(), nell("db.customers.countDocuments({far: true})").equals("20"));
        Refused why = refused(Refused.class, () -> MongoShell.run(talk, "shop", MongoShell.read("db.orders.aggregate([{ $grup: {} }])").get(0), 5));
        note("wrong: " + why.getMessage());
        List<Step> steps = talk.steps("shop", "orders", List.of(doc("$match", doc("state", "sent")), doc("$group", doc("_id", "$customer_id", "all",
                doc("$sum", "$total"))), doc("$grup", doc())), 0, 3);
        check("stage by stage: " + steps.stream().map(one -> one.count() + one.refused()).toList(), steps.size() >= 3
                && steps.stream().anyMatch(one -> one.count() == 40) && !steps.get(steps.size() - 1).refused().isEmpty());
    }

    private static void files(MongoTalk talk) throws Exception {
        Path folder = Files.createTempDirectory("kubo-mongo-test");
        List<Box> boxes = talk.boxes("shop");
        Path csv = folder.resolve("orders.csv");
        try (OutputStream out = Files.newOutputStream(csv)) {
            long many = MongoPaper.write(talk, boxes.stream().filter(one -> one.name().equals("orders")).findFirst().orElseThrow(), Look.ALL,
                    MongoPaper.Kind.CSV, out, count -> { }, () -> false);
            check("a sheet of " + many, many == 3000 && Files.readAllLines(csv).size() == 3001);
        }
        note(Files.readAllLines(csv).get(0));
        Path zip = folder.resolve("shop.zip");
        try (OutputStream out = Files.newOutputStream(zip)) {
            long many = MongoPaper.save(talk, "shop", boxes, out, (box, count) -> { }, () -> false);
            check("a copy of all of it: " + many + ", " + Files.size(zip) + " bytes", many > 5000);
        }
        List<MongoPaper.Saved> saved = MongoPaper.saved(zip);
        note("in it: " + saved.stream().map(one -> one.box() + " " + one.bytes() + " " + one.indexes().size()).toList());
        long back = MongoPaper.restore(talk, "again", zip, saved, Twice.STOP, Set.of(), (box, count) -> { }, () -> false);
        String compare = "['orders','customers','words','journal'].map(n => db.getSiblingDB('shop')[n].countDocuments() + '=' + "
                + "db.getSiblingDB('again')[n].countDocuments()).join(' ')";
        note("restored " + back + ": " + nell(compare));
        check("the same in another database", java.util.Arrays.stream(nell(compare).split(" ")).allMatch(one -> one.split("=")[0]
                .equals(one.split("=")[1])));
        check("made as they were", nell("JSON.stringify(db.getSiblingDB('again').getCollectionInfos().map(i => i.type + (i.options.capped ? ' capped'"
                + " : '')).sort())").contains("collection capped") && nell("db.getSiblingDB('again').paid.countDocuments() > 900").equals("true"));
        check("with their indexes", nell("db.getSiblingDB('again').events.getIndexes().find(i => i.name == 'words').weights.title").equals("5"));
        check("measures are measures again", nell("db.getSiblingDB('again').heat.findOne().c").equals("21"));
        // The tool of MongoDB reads the copy as one of its own.
        DataLab.run(20, "docker", "exec", NAME, "mkdir", "-p", "/tmp/dump/shop");
        try (var its = new java.util.zip.ZipInputStream(Files.newInputStream(zip))) {
            for (var entry = its.getNextEntry(); entry != null; entry = its.getNextEntry()) {
                Path one = Files.write(folder.resolve(Path.of(entry.getName()).getFileName().toString()), its.readAllBytes());
                DataLab.run(20, "docker", "cp", one.toString(), NAME + ":/tmp/dump/shop/" + one.getFileName());
            }
        }
        String said = DataLab.run(60, "docker", "exec", NAME, "mongorestore", "-u", "nell", "-p", "pass", "--authenticationDatabase", "admin",
                "--nsFrom", "shop.*", "--nsTo", "theirs.*", "/tmp/dump");
        check("mongorestore takes it: " + said.lines().reduce("", (a, b) -> b).replaceAll("^\\S+\\s+", ""), nell("db.getSiblingDB('theirs').orders"
                + ".countDocuments()").equals("3000") && said.contains(" 0 document(s) failed"));
        talk.dropBase("theirs");
        talk.dropBase("again");
        check("both dropped", talk.bases().stream().noneMatch(one -> one.name().equals("again") || one.name().equals("theirs")));
    }

    private static void people(MongoTalk talk) {
        talk.letIn("shop", "reader", "word".toCharArray(), List.of(new Right("read", "shop")));
        check("who may come in: " + talk.people(), talk.people().stream().anyMatch(one -> one.name().equals("reader")
                && one.rights().equals(List.of(new Right("read", "shop")))));
        try (MongoTalk theirs = talk(PORT, new CommandService())) {
            theirs.sign("reader", "word".toCharArray(), "shop");
            check("they read", theirs.find("shop", "orders", Look.ALL, 5).documents().size() == 5);
            Refused why = refused(Refused.class, () -> {
                theirs.insert("shop", "orders", doc("a", 1));
                return 0;
            });
            check("and write nothing: " + why.getMessage(), why.closed());
            check("what they are not told is said to be so", !theirs.facts().refused().isEmpty() || theirs.facts().memory() < 0);
        }
        talk.change("shop", "reader", null, List.of(new Right("readWrite", "shop")));
        check("they may more", talk.people().stream().anyMatch(one -> one.name().equals("reader") && one.rights().get(0).role().equals("readWrite")));
        talk.putOut("shop", "reader");
        check("put out", talk.people().stream().noneMatch(one -> one.name().equals("reader")));
    }

    private static void done(MongoTalk talk) throws Exception {
        DataLab.start("docker", "exec", NAME, "mongosh", "--quiet", "-u", "nell", "-p", "pass", "--authenticationDatabase", "admin", "shop", "--eval",
                "db.orders.find({ $where: 'sleep(50) || true' }).toArray()");
        List<MongoTalk.Work> works = new ArrayList<>();
        until("what takes its time is seen", () -> {
            works.clear();
            works.addAll(talk.works().stream().filter(one -> !one.own() && one.of().contains("orders")).toList());
            return !works.isEmpty();
        }, 15_000);
        note(works.toString());
        talk.end(works.get(0).id());
        until("and ended", () -> talk.works().stream().noneMatch(one -> !one.own() && one.of().contains("orders")), 10_000);
        check("nothing is noted before it is asked for", talk.slow("shop") == null);
        talk.watch("shop", 1);
        talk.find("shop", "orders", new Look(doc("$where", "sleep(1) || true"), Map.of(), Map.of()), 20);
        check("what it notes: " + talk.slow("shop").size(), !talk.slow("shop").isEmpty());
        talk.watch("shop", 0);
        check("and no more", talk.slow("shop") == null);
    }

    private static void old(MongoTalk talk) {
        try (talk) {
            MongoFacts facts = talk.facts();
            check("one without people is open to all: " + facts.version(), facts.version().startsWith("7.") && facts.open());
            talk.insert("shop", "a", doc("b", 1));
            check("it answers", talk.boxes("shop").get(0).count() == 1);
            check("people of it: " + talk.people(), talk.people().isEmpty());
        }
    }

    /** The first one falls: the one that takes its place is found, and what is asked goes on. */
    private static void set() throws Exception {
        shell("-0", "", "admin", "x");
        DataLab.run(30, "docker", "exec", NAME + "-0", "mongosh", "--quiet", "--eval",
                "rs.initiate({ _id: 'rs0', members: [0, 1, 2].map(i => ({ _id: i,"
                + " host: '" + NAME + "-' + i + ':' + (27017 + i), priority: 3 - i })) })");
        CommandService journal = new CommandService();
        List<Seat> seats = List.of(new Seat(NAME + "-2", 27019), new Seat(NAME + "-1", 27018), new Seat(NAME + "-0", 27017));
        try (MongoTalk talk = talk(seats, PORT + 10 - 27017, journal)) {
            until("the one that takes what is written is found", () -> {
                try {
                    return talk.facts().writes() && talk.facts().members().stream().filter(one -> one.role() == MongoFacts.Role.FOLLOWS).count() == 2;
                } catch (RuntimeException soon) {
                    return false;
                }
            }, 40_000);
            MongoFacts facts = talk.facts();
            note(facts.set() + " " + facts.members());
            talk.insert("shop", "a", doc("b", 1));
            DataLab.run(30, "docker", "stop", "-t", "2", NAME + "-0");
            until("another one takes its place, and it is written to", () -> {
                try {
                    talk.insert("shop", "a", doc("b", 2));
                    return true;
                } catch (RuntimeException soon) {
                    return false;
                }
            }, 40_000);
            until("the one that fell is said to be gone", () -> talk.facts().members().stream().anyMatch(one ->
                    one.role() == MongoFacts.Role.GONE), 20_000);
        }
    }
}
