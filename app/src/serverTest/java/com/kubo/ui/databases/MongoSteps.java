package com.kubo.ui.databases;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.databases.DatabasesOnServer.at;
import static com.kubo.ui.databases.DatabasesOnServer.choose;
import static com.kubo.ui.databases.DatabasesOnServer.is;
import static com.kubo.ui.databases.DatabasesOnServer.map;
import static com.kubo.ui.databases.DatabasesOnServer.on;
import static com.kubo.ui.databases.DatabasesOnServer.said;
import static com.kubo.ui.databases.DatabasesOnServer.server;
import static com.kubo.ui.databases.DatabasesOnServer.texts;
import static com.kubo.ui.databases.DatabasesOnServer.toTheMap;
import static com.kubo.ui.databases.DatabasesOnServer.typed;
import static com.kubo.ui.databases.DatabasesOnServer.waitFor;
import static com.kubo.ui.databases.DatabasesOnServer.window;
import static com.kubo.ui.databases.DatabasesOnServer.words;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;

import com.kubo.ui.Waiting;
import com.kubo.ui.databases.mongo.MongoEyes;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javafx.scene.control.Button;

/** A set of three servers that is elsewhere, found by the one name its programs were given, and one MongoDB of the server. */
final class MongoSteps {

    private static final String ADDRESS = "redis://user:password@cache.example.net:6379";
    private static final String HOUSE = ".db.example.net";

    private MongoSteps() {
    }

    private static String far(int which) {
        return server + "-far-" + which;
    }

    static void away() {
        DataLab.run(60, "docker", "rm", "-f", "-v", far(0), far(1), far(2));
    }

    /** What the set says. */
    private static String set(String script) {
        return DataLab.run(30, "docker", "exec", far(0), "mongosh", "--quiet", "-u", "nell", "-p", "far-pass", "--authenticationDatabase", "admin",
                "shop",
                "--eval", script).strip();
    }

    /** What the one of the server says. */
    private static String library(String script) {
        return on("docker exec library-books-1 mongosh --quiet -u root -p books-pass --authenticationDatabase admin library --eval '" + script + "'")
                .strip();
    }

    static void servers() throws Exception {
        if (!library("db.hello().ok").equals("1") || !set("db.hello().ok").equals("1")) {
            made();
        }
        filled();
    }

    private static void made() throws Exception {
        Process given = ProcessBuilder.startPipeline(List.of(new ProcessBuilder("docker", "save", "mongo:8.0"),
                new ProcessBuilder("docker", "exec", "-i", server, "docker", "load").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD))).get(1);
        away();
        // Hosted ones are encrypted, and find one another by their names.
        String pem = DataLab.run(30, "docker", "exec", server, "sh", "-c", "openssl req -x509 -newkey rsa:2048 -nodes -days 30 -subj /CN=shop" + HOUSE
                + " -addext subjectAltName=DNS:*" + HOUSE + " -keyout /tmp/k -out /tmp/c 2>/dev/null; cat /tmp/k /tmp/c | base64 -w0").strip();
        String secret = Base64.getEncoder().encodeToString("a key only the three of them have".getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < 3; i++) {
            DataLab.must(60, "docker", "run", "-d", "--name", far(i), "--network", "kubo-databases-net", "--network-alias", "shop-" + i + HOUSE, "-e",
                    "PEM=" + pem, "-e", "KEY=" + secret, "--entrypoint", "sh", "mongo:8.0", "-c",
                    "echo \"$PEM\" | base64 -d > /tmp/pem; echo \"$KEY\" > /tmp/key; chmod 400 /tmp/key /tmp/pem; exec mongod --replSet shop --bind_ip_all"
                            + " --wiredTigerCacheSizeGB 0.25 --keyFile /tmp/key --tlsMode preferTLS --tlsCertificateKeyFile /tmp/pem --tlsCAFile /tmp/pem"
                            + " --tlsAllowInvalidCertificates --tlsAllowInvalidHostnames --tlsAllowConnectionsWithoutCertificates");
        }
        StringBuilder names = new StringBuilder();
        List<String> all = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String its = DataLab.run(20, "docker", "inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", far(i)).strip();
            all.add(its);
            names.append(its).append(" shop-").append(i).append(HOUSE).append('\n');
        }
        String begun = "";
        for (int i = 0; i < 40 && !begun.contains("ok"); i++) {
            begun = DataLab.run(20, "docker", "exec", far(0), "mongosh", "--quiet", "--eval",
                    "rs.initiate({ _id: 'shop', members: [0, 1, 2].map(i => ({"
                    + " _id: i, host: 'shop-' + i + '" + HOUSE + ":27017', priority: 3 - i })) })");
            Thread.sleep(300);
        }
        for (int i = 0; i < 60 && !set("db.hello().isWritablePrimary").equals("true"); i++) {
            DataLab.run(20, "docker", "exec", far(0), "mongosh", "--quiet", "admin", "--eval",
                    "db.createUser({ user: 'nell', pwd: 'far-pass', roles: ['root'] })");
            Thread.sleep(400);
        }
        DataLab.run(30, "docker", "exec", far(0), "mongosh", "--quiet", "-u", "nell", "-p", "far-pass", "--authenticationDatabase", "admin", "shop",
                "--eval",
                "db.getSiblingDB('admin').createUser({ user: 'catalog', pwd: 'cat@log', roles: [{ role: 'readWrite', db: 'shop' }] });"
                        + "db.products.insertMany([...Array(120).keys()].map(i => ({ name: 'Chair ' + i, price: NumberDecimal(String(i)), stock: i % 7 })))");
        on("cat >> /etc/hosts <<'E'\n" + names + "E\ncat > /usr/local/lib/names.py <<'P'\n" + directory() + "P\n"
                + "nohup python3 /usr/local/lib/names.py >/tmp/names.log 2>&1 &\nsleep 0.3; echo 'nameserver 127.0.0.1' > /etc/resolv.conf");
        if (!given.waitFor(180, TimeUnit.SECONDS)) {
            throw new IllegalStateException("the image was not given");
        }
        on("""
                mkdir -p /srv/library /srv/catalog
                cat > /srv/library/compose.yml <<'Y'
                services:
                  books:
                    image: mongo:8.0
                    command: ["--wiredTigerCacheSizeGB", "0.25"]
                    environment: { MONGO_INITDB_ROOT_USERNAME: root, MONGO_INITDB_ROOT_PASSWORD: books-pass }
                    volumes: ["books-data:/data/db"]
                volumes: { books-data: {} }
                Y
                cat > /srv/catalog/compose.yml <<'Y'
                services:
                  storefront-catalog-indexer:
                    image: shop/api:1.4
                    environment: { MONGODB_URI: "mongodb+srv://catalog:cat%40log@shop.db.example.net/shop?retryWrites=true&w=majority" }
                    command: ["sh", "-c", "for one in ALL; do (while :; do sleep 9999 | nc $$one 27017; sleep 1; done) & done; wait"]
                Y
                sed -i 's/ALL/THREE/' /srv/catalog/compose.yml
                (cd /srv/library && docker compose up -d) & (cd /srv/catalog && docker compose up -d) & wait
                """.replace("THREE", String.join(" ", all)));
        for (int i = 0; i < 60 && !library("db.hello().ok").equals("1"); i++) {
            Thread.sleep(500);
        }
    }

    private static void filled() {
        note(library("""
                db.adminCommand({ listDatabases: 1 }).databases.map(one => one.name).filter(one => !["admin", "config", "local"].includes(one))
                  .forEach(one => db.getSiblingDB(one).dropDatabase());
                db.authors.insertMany([...Array(12).keys()].map(i => ({ name: "Author " + i, born: 1900 + i })));
                const ids = db.authors.find().toArray().map(one => one._id);
                db.novels.insertMany([...Array(1500).keys()].map(i => ({ title: "Novel " + i, author_id: ids[i % 12], year: 1950 + i % 70,
                  price: NumberDecimal(String(5 + i % 30) + ".50"), state: ["new", "used"][i % 2], added: new Date(2026, i % 12, 1 + i % 28),
                  size: { pages: 100 + i % 400, weight: 0.2 }, tags: ["paper", "shelf " + i % 9] })));
                db.readers.insertOne({ name: "nell", password: "kept-from-sight", since: new Date() });
                db.createCollection("lately", { capped: true, size: 8192 });
                db.createView("cheap", "novels", [{ $match: { price: { $lt: 8 } } }]);
                db.novels.updateOne({ title: "Novel 3" }, { $set: { year: "1953" } });
                print(db.novels.countDocuments())""".replace("\n", " ")));
    }

    /** A directory of names that knows one set. */
    private static String directory() {
        return """
                import socketserver, struct
                def name(its): return b''.join(bytes([len(p)]) + p.encode() for p in its.split('.')) + b'\\0'
                class One(socketserver.StreamRequestHandler):
                    def handle(self):
                        size = struct.unpack('>H', self.rfile.read(2))[0]; said = self.rfile.read(size); at = 12; asked = []
                        while said[at]: asked.append(said[at + 1:at + 1 + said[at]].decode()); at += said[at] + 1
                        kind = struct.unpack('>H', said[at + 1:at + 3])[0]; asked = '.'.join(asked); all = []
                        if kind == 33 and asked == '_mongodb._tcp.shop.db.example.net':
                            all = [struct.pack('>HHH', 0, 0, 27017) + name('shop-%d.db.example.net' % i) for i in range(3)]
                        if kind == 16 and asked == 'shop.db.example.net':
                            word = b'authSource=admin&replicaSet=shop'; all = [bytes([len(word)]) + word]
                        out = said[:2] + struct.pack('>HHHHH', 0x8180, 1, len(all), 0, 0) + said[12:at + 5]
                        for one in all: out += struct.pack('>HHHIH', 0xc00c, kind, 1, 60, len(one)) + one
                        self.wfile.write(struct.pack('>H', len(out)) + out)
                socketserver.ThreadingTCPServer.allow_reuse_address = True
                socketserver.ThreadingTCPServer(('127.0.0.1', 53), One).serve_forever()
                """;
    }

    /** What the user could not see: something was clicked, and it is on its way. */
    static void aClickIsSeen() throws Exception {
        Button make = fx(() -> ScreenDriver.button(root(window), t("new database")));
        boolean[] at = new boolean[2];
        act(() -> {
            make.fire();
            Waiting over = (Waiting) ScreenDriver.find(root(window), "Waiting");
            at[0] = over != null && over.isVisible() && over.on();
            // Again, as somebody does who saw nothing.
            make.fire();
            make.fire();
        });
        check("what was clicked is covered in the same instant", at[0]);
        Thread.sleep(170);
        shot(window, "80-waiting");
        waitFor("what a new one is asked", () -> !words("MakeMap").isEmpty(), 20_000);
        long times = DatabasesOnServer.sent.getHistory().stream().filter(one -> one.command().contains("docker compose version")).count();
        check("asked once: " + times, times <= 1);
        check("nothing is over it any more", ScreenDriver.find(root(window), "Waiting") == null || !fx(() -> ScreenDriver.find(root(window),
                "Waiting").isVisible()));
        toTheMap();
    }

    /** Three machines are one database, by the name its program was given. */
    static void aSetElsewhere() throws Exception {
        waitFor("one of them, by its name", () -> map().contains("shop" + HOUSE)
                && map().stream().anyMatch(word -> word.contains(t("{0} servers", 3))),
                30_000);
        check("no machine of it by its number", map().stream().noneMatch(word -> word.matches("172\\.\\d+\\.\\d+\\.\\d+")));
        Thread.sleep(400);
        shot(window, "81-map");
        pressDrawn(root(window), "DataMap", "shop" + HOUSE);
        waitFor("where it is, as its program was told", () -> at(() -> field(root(window), ADDRESS)) != null, 5_000);
        is("its address", at(() -> field(root(window), ADDRESS).getText()), "mongodb+srv://shop" + HOUSE);
        Thread.sleep(300);
        shot(window, "82-address");
        press(root(window), context("redis", "open it"));
        String unknown = t("nobody known vouches for the certificate of {0}", "");
        waitFor("nobody known vouches for it", () -> texts().contains(unknown + "shop"), 20_000);
        shot(window, "83-certificate");
        AwaySteps.tick(t("take its certificate all the same"));
        press(root(window), context("redis", "open it"));
        waitFor("its collections", () -> words("BoxMap").contains("products"), 20_000);
        Thread.sleep(700);
        shot(window, "84-set");
        note("set: " + said("BoxMap"));
        note("now: " + said("MongoNow"));
        toTheMap();
        waitFor("it stays on the map, once", () -> map().stream().filter(("shop" + HOUSE)::equals).count() == 1, 20_000);
        shot(window, "85-kept");
        check("who calls it is there once", words("DataNow").stream().filter("storefront-catalog-indexer"::equals).count() == 1);
        // As it is pasted from the page of whoever hosts it.
        press(root(window), t("a database elsewhere"));
        waitFor("a card for it", () -> at(() -> field(root(window), ADDRESS)) != null, 5_000);
        typed(ADDRESS, "mongodb+srv://catalog:<db_password>@shop" + HOUSE + "/?retryWrites=true");
        Thread.sleep(300);
        is("what is to be replaced is not taken for a password", at(() -> ScreenDriver.password(root(window)).getText()), "");
        is("who signs in is in its place", at(() -> field(root(window), t("only when it has users")).getText()), "catalog");
        DatabasesOnServer.closeSheet();
    }

    static void itsCollections() throws Exception {
        choose("books", null);
        waitFor("its collections", () -> words("BoxMap").containsAll(List.of("novels", "authors")), 30_000);
        waitFor("what links them", () -> words("BoxMap").stream().anyMatch(word -> word.contains("author_id")), 20_000);
        Thread.sleep(900);
        shot(window, "86-collections");
        note("books: " + said("BoxMap"));
        pressDrawn(root(window), "BoxMap", t("{0} more", 3));
        waitFor("those of the server too", () -> words("BoxMap").contains("admin"), 5_000);
        shot(window, "86-every");
        pressDrawn(root(window), "BoxMap", t("less"));
        waitFor("only its own", () -> !words("BoxMap").contains("admin"), 5_000);
        note("now: " + said("MongoNow"));
    }

    /** In the library, wherever the step before stopped. */
    private static void inside() throws Exception {
        if (at(() -> ScreenDriver.find(root(window), "MongoPage")) == null) {
            choose("books", null);
            waitFor("its collections", () -> words("BoxMap").contains("novels"), 30_000);
            Thread.sleep(500);
        }
    }

    private static void inTheNovels() throws Exception {
        inside();
        if (at(() -> ScreenDriver.find(root(window), "Papers")) == null) {
            pressDrawn(root(window), "BoxMap", "novels");
            waitFor("its documents", () -> words("Papers").contains("title"), 15_000);
        }
    }

    static void itsDocuments() throws Exception {
        inside();
        pressDrawn(root(window), "BoxMap", "novels");
        waitFor("its documents", () -> words("Papers").contains("title"), 15_000);
        Thread.sleep(600);
        shot(window, "87-documents");
        MongoEyes.find(window, "year > 2000 and state = used");
        String many = library("db.novels.countDocuments({ year: { $gt: 2000 }, state: \"used\" })");
        waitFor("those that are looked for: " + many, () -> texts().contains(t("{0} documents", many)), 15_000);
        Thread.sleep(400);
        shot(window, "88-found");
        MongoEyes.pick(window, 1);
        waitFor("one of them beside", () -> words("Papers").size() > 0 && !read().isBlank(), 5_000);
        String was = read();
        String id = was.replaceAll("(?s).*?ObjectId\\(\"([0-9a-f]{24})\"\\).*", "$1");
        MongoEyes.type(window, was.replace("state: \"used\"", "state: \"lent\"") .replace("pages:", "pages: 1, sheets:"));
        shot(window, "89-typed");
        MongoEyes.save(window);
        waitFor("changed there", () -> library("const one = db.novels.findOne({ _id: ObjectId(\"" + id + "\") }); print(one.state, one.size.pages)")
                .equals("lent 1"),
                10_000);
        waitFor("a way back", () -> texts().contains(t("undo")), 5_000);
        shot(window, "90-changed");
        press(root(window), t("undo"));
        waitFor("it is what it was", () -> library("db.novels.countDocuments({ state: \"lent\" })").equals("0"), 10_000);
        MongoEyes.type(window, "{ title: ");
        MongoEyes.save(window);
        check("what is not whole does not go", library("db.novels.countDocuments()").equals("1500"));
        press(root(window), "+  " + t("a document"));
        Thread.sleep(300);
        shot(window, "91-blank");
        MongoEyes.type(window, "{ title: \"Novel new\", year: 2026, state: \"new\" }");
        MongoEyes.save(window);
        waitFor("it is there", () -> library("db.novels.countDocuments({ title: \"Novel new\" })").equals("1"), 10_000);
        MongoEyes.find(window, "title = Novel new");
        waitFor("found", () -> at(() -> MongoEyes.count(window)) == 1, 10_000);
        MongoEyes.pick(window, 0);
        Thread.sleep(400);
        pressLast(t("delete"));
        waitFor("gone", () -> library("db.novels.countDocuments({ title: \"Novel new\" })").equals("0"), 10_000);
        waitFor("a way back", () -> texts().contains(t("undo")), 5_000);
        press(root(window), t("undo"));
        waitFor("back again", () -> library("db.novels.countDocuments({ title: \"Novel new\" })").equals("1"), 10_000);
        MongoEyes.find(window, "colour = red");
        waitFor("a field nobody has is told", () -> texts().contains(t("no document has a field {0}", "colour")), 5_000);
        shot(window, "92-wrong");
        MongoEyes.find(window, "");
        MongoEyes.table(window, true);
        waitFor("in columns", () -> words("Grid").contains("title"), 10_000);
        Thread.sleep(400);
        shot(window, "93-table");
        MongoEyes.table(window, false);
    }

    private static String read() {
        return at(() -> MongoEyes.text(window));
    }

    static void whatHelps() throws Exception {
        inTheNovels();
        MongoEyes.find(window, "title = Novel 7");
        waitFor("what it cost is said", () -> texts().contains(t("index on {0}", "title")), 10_000);
        Thread.sleep(300);
        shot(window, "94-cost");
        press(root(window), t("index on {0}", "title"));
        waitFor("the index is there", () -> library("db.novels.getIndexes().length").equals("2"), 10_000);
        waitFor("and it helps", () -> texts().contains(t("by the index {0}", "title_1")), 10_000);
        back();
        MongoEyes.field(window, "year");
        Thread.sleep(300);
        shot(window, "95-fields");
        MongoEyes.part(window, "INDEXES");
        Thread.sleep(300);
        shot(window, "96-indexes");
        press(root(window), t("try without it"));
        waitFor("put aside", () -> library("db.novels.getIndexes().filter(i => i.hidden).length").equals("1"), 10_000);
        MongoEyes.part(window, "RULE");
        press(root(window), t("from what is there"));
        Thread.sleep(300);
        shot(window, "97-rule");
    }

    /** From a document back to its collection. */
    private static void back() throws Exception {
        String words = "\u2039 " + t("back");
        if (fx(() -> ScreenDriver.all(root(window)).stream().anyMatch(node -> node instanceof Button one && words.equals(one.getText())
                && ScreenDriver.shown(one) && one.getScene() != null)) && at(() -> ScreenDriver.find(root(window), "PaperSide")) != null) {
            press(root(window), words);
            Thread.sleep(300);
        }
    }

    static void itsFiles() throws Exception {
        inTheNovels();
        Path folder = Files.createTempDirectory("kubo-mongo-files");
        MongoEyes.find(window, "");
        Thread.sleep(400);
        Path sheet = folder.resolve("novels.csv");
        MongoEyes.write(window, "CSV", false, sheet.toFile());
        waitFor("all of them in a file", () -> Files.exists(sheet), 15_000);
        Thread.sleep(300);
        DatabasesOnServer.closeSheet();
        String many = library("db.novels.countDocuments()");
        is("as many lines", String.valueOf(Files.readAllLines(sheet).size() - 1), many);
        Path more = folder.resolve("more.csv");
        Files.writeString(more, "title,year,size.pages\nNovel a,1999,12\nNovel b,2001,\n");
        MongoEyes.bring(window, more.toFile(), "novels");
        waitFor("what is in it", () -> texts().contains(t("import in {0}", "novels")), 10_000);
        Thread.sleep(300);
        shot(window, "98-bring");
        pressLast(t("import"));
        waitFor("two more there, each value of its kind", () -> library("db.novels.countDocuments({ \"size.pages\": 12, year: 1999 })").equals("1"),
                10_000);
        Path copy = folder.resolve("library.zip");
        Thread.sleep(400);
        MongoEyes.copy(window, "library", copy.toFile());
        waitFor("a whole copy", () -> Files.exists(copy), 30_000);
        Thread.sleep(300);
        shot(window, "99-copy");
        DatabasesOnServer.closeSheet();
        MongoEyes.bringAny(window, copy.toFile());
        waitFor("where it goes", () -> texts().contains(t("import {0}", "library.zip")), 10_000);
        Thread.sleep(300);
        shot(window, "100-back");
        pressLast(t("import"));
        waitFor("another database with all of it", () -> on("docker exec library-books-1 mongosh --quiet -u root -p books-pass --eval"
                + " 'db.adminCommand({ listDatabases: 1 }).databases.map(d => d.name).join()'").contains("library"), 30_000);
        waitFor("and it is open", () -> words("BoxMap").contains("novels"), 20_000);
        Thread.sleep(700);
        shot(window, "101-restored");
        note("bases: " + library("db.adminCommand({ listDatabases: 1 }).databases.map(d => d.name).join()"));
    }

    static void itsCommands() throws Exception {
        inside();
        press(root(window), t("editor"));
        MongoEyes.shell(window, "db.novels.aggregate([\n  { $match: { state: \"used\" } },\n  { $group: { _id: \"$year\", many: { $sum: 1 } } },\n  { $sort: { many: -1 } }\n])");
        Thread.sleep(300);
        press(root(window), t("run"));
        waitFor("the answer", () -> words("Papers").contains("many"), 15_000);
        shot(window, "102-commands");
        press(root(window), t("stage by stage"));
        waitFor("what each stage leaves", () -> words("StepsMap").stream().anyMatch(word -> word.contains("$group")), 15_000);
        Thread.sleep(300);
        shot(window, "103-stages");
        MongoEyes.shell(window, "db.novels.find({ yaer: { $gtt: 3 } })");
        Thread.sleep(700);
        shot(window, "104-faults");
        MongoEyes.shell(window, "db.novels.updateMany({ year: { $lt: 1960 } }, { $set: { old: true } })");
        press(root(window), t("run it, it changes"));
        waitFor("changed there", () ->
                on("docker exec library-books-1 mongosh --quiet -u root -p books-pass --eval 'db.adminCommand({ listDatabases: 1"
                + " }).databases.map(d => db.getSiblingDB(d.name).novels.countDocuments({ old: true })).reduce((a, b) => a + b)'").strip()
                .matches("[1-9]\\d+"), 10_000);
        Thread.sleep(400);
        shot(window, "105-changed");
    }

    static void itsLive() throws Exception {
        inside();
        on("nohup docker exec library-books-1 mongosh --quiet -u root -p books-pass --authenticationDatabase admin library --eval"
                + " 'db.novels.find({ $where: \"sleep(20) || true\" }).toArray()' >/dev/null 2>&1 &");
        press(root(window), context("redis", "live"));
        waitFor("what takes its time", () -> words("MongoLive").stream().anyMatch(word -> word.contains("sleep(20)")), 15_000);
        Thread.sleep(600);
        shot(window, "106-live");
        note("live: " + said("MongoLive"));
    }

    static void itsPeople() throws Exception {
        inside();
        press(root(window), t("people"));
        waitFor("who may what", () -> words("PeopleMap").contains("root"), 15_000);
        shot(window, "107-people");
        toTheMap();
        waitFor("what it holds is on the map", () -> map().stream().anyMatch(word -> word.contains("library")), 20_000);
        shot(window, "108-map");
        String said = DatabasesOnServer.sent.getHistory().stream().map(one -> one.command() + one.output() + one.error()).reduce("", String::concat);
        check("no password in the journal", !said.contains("books-pass") && !said.contains("cat@log") && !said.contains("cat%40log"));
    }

    private static void pressLast(String words) throws Exception {
        act(() -> ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Button button && words.equals(button.getText())
                && ScreenDriver.shown(button)).reduce((one, two) -> two).map(Button.class::cast).orElseThrow().fire());
    }
}
