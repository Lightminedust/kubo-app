package com.kubo.ui.databases;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.databases.DatabasesOnServer.on;
import static com.kubo.ui.databases.DatabasesOnServer.toTheMap;
import static com.kubo.ui.databases.DatabasesOnServer.waitFor;
import static com.kubo.ui.databases.DatabasesOnServer.window;
import static com.kubo.ui.databases.DatabasesOnServer.words;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;

import com.kubo.databases.make.Flavour;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.Part;
import com.kubo.ui.databases.make.MakeEyes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Databases made from nothing: of a project of their own or of one that is there, with a file that is done first, and one that does not hold. */
final class MakeSteps {

    private MakeSteps() {
    }

    /** What would be downloaded is given, so that the test is not about the line of this computer. */
    static void images() throws Exception {
        List<Process> given = ProcessBuilder.startPipeline(List.of(new ProcessBuilder("docker", "save", "mariadb:11", "mongo:8.0"),
                new ProcessBuilder("docker", "exec", "-i", DatabasesOnServer.server, "docker", "load").redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)));
        if (!given.get(1).waitFor(180, TimeUnit.SECONDS)) {
            throw new IllegalStateException("the images were not given");
        }
        on("docker tag mariadb:11 mariadb:" + first(Flavour.MARIADB) + "; docker tag redis:7-alpine redis:" + first(Flavour.REDIS)
                + "; docker tag mongo:8.0 mongo:"
                + first(Flavour.MONGO));
    }

    private static String first(Flavour flavour) {
        return flavour.versions(Extra.NONE).get(0);
    }

    private static void open() throws Exception {
        press(root(window), t("new database"));
        waitFor("what a new one is asked", () -> !words("MakeMap").isEmpty(), 20_000);
    }

    private static String state() {
        return DatabasesOnServer.at(() -> MakeEyes.state(window));
    }

    private static void made(String what) throws Exception {
        press(root(window), t("create"));
        waitFor(what, () -> !List.of("MAKING", "FILLING").contains(state()), 150_000);
    }

    /** One with tables in it from the start; the first text is refused, and nothing of it stays. */
    static void aPostgres() throws Exception {
        pressDrawn(root(window), "DataMap", t("a new database"));
        waitFor("what a new one is asked", () -> !words("MakeMap").isEmpty(), 20_000);
        shot(window, "70-new");
        MakeEyes.type(window, Part.NAME, 0, "orders");
        press(root(window), "17");
        waitFor("its name goes everywhere", () -> words("MakeMap").contains("orders") && words("MakeMap").contains("/srv/orders"), 5_000);
        MakeEyes.write(window, "start.sql", was -> "create table lines (id serial primary key, name text not null);\ninsert into lines (name) values ('one'), ('two');\ninsert into nowhere values (1);\n");
        shot(window, "71-start");
        made("the first text is refused");
        shot(window, "72-refused");
        check("it is there, and its text was refused", state().equals("UNFILLED"));
        check("nothing of that text stays", psql("select count(*) from pg_tables where schemaname = 'public'").equals("0"));
        press(root(window), t("its text"));
        MakeEyes.rewrite(window, was -> was.replace("insert into nowhere values (1);\n", ""));
        press(root(window), t("send it again"));
        waitFor("it is taken", () -> state().equals("DONE"), 30_000);
        shot(window, "73-done");
        check("both lines are there", psql("select count(*) from lines").equals("2"));
        check("they are those of its own account", psql("select tableowner from pg_tables where tablename = 'lines'").equals("orders"));
        check("nobody but the server gets to it", on("docker port orders-postgres-1").strip().equals("5432/tcp -> 127.0.0.1:5432"));
        check("its password is only in its .env",
                on("grep -c PASSWORD /srv/orders/.env; stat -c %a /srv/orders/.env; grep -c 'POSTGRES_PASSWORD: \\${' /srv/orders/compose.yaml")
                .strip()
                .replaceAll("\\s+", " ").equals("1 600 1"));
        press(root(window), context("make", "open it"));
        waitFor("it is open", () -> words("SchemeMap").contains("lines"), 30_000);
        toTheMap();
        waitFor("it is on the map", () -> words("DataMap").contains("orders"), 20_000);
        shot(window, "74-map");
    }

    private static String psql(String query) {
        return on("docker exec orders-postgres-1 psql -U orders -d orders -Atc \"" + query + "\"").strip();
    }

    /** In a project that is there, for one of its programs. */
    static void aMariaForTheShop() throws Exception {
        open();
        press(root(window), "MariaDB");
        MakeEyes.into(window, "shop");
        waitFor("the project is read", () -> words("MakeMap").contains("/srv/shop"), 20_000);
        press(root(window), t("this server"));
        MakeEyes.type(window, Part.REACH, 0, "6379");
        waitFor("a port that is somebody's is refused", () -> !DatabasesOnServer.at(() -> MakeEyes.wrong(window, Part.REACH)).isEmpty(), 5_000);
        note(MakeEyes.wrong(window, Part.REACH));
        shot(window, "75-taken");
        press(root(window), t("take {0}", "6381"));
        MakeEyes.check(window, "api");
        Thread.sleep(700);
        shot(window, "76-shop");
        String before = on("docker inspect -f '{{.State.StartedAt}}' shop-db-1").strip();
        made("it is made");
        shot(window, "77-shop-done");
        check("it is done", state().equals("DONE"));
        check("the program was given its address", on("docker exec shop-api-1 env").contains("@mariadb:3306/shop"));
        check("the address opens it", on("u=$(docker exec shop-mariadb-1 sh -c 'mariadb -N -u\"$MARIADB_USER\" -p\"$MARIADB_PASSWORD\" \"$MARIADB_DATABASE\" -e \"select database()\"'); echo $u")
                .strip().equals("shop"));
        check("the others were left alone", on("docker inspect -f '{{.State.StartedAt}}' shop-db-1").strip().equals(before));
        check("what was in the file is still there", on("grep -c 'cache-data:/data\\|RPOPLPUSH' /srv/shop/compose.yml").strip().equals("2"));
        press(root(window), t("back to the map"));
        waitFor("it is on the map", () -> words("DataMap").contains("mariadb"), 20_000);
    }

    static void aMongo() throws Exception {
        open();
        press(root(window), "MongoDB");
        MakeEyes.type(window, Part.NAME, 0, "catalog");
        press(root(window), context("make", "all"));
        MakeEyes.type(window, Part.KNOBS, 1, "256");
        waitFor("internet comes in", () -> words("MakeMap").contains(t("comes in")), 5_000);
        shot(window, "78-mongo");
        made("it is made");
        shot(window, "79-mongo-done");
        check("it is done", state().equals("DONE"));
        String all = on("cd /srv/catalog; p=$(sed -n 's/^MONGO_INITDB_ROOT_PASSWORD=//p' .env); sleep 1; docker exec catalog-mongo-1 mongosh --quiet \"mongodb://catalog:$p@127.0.0.1/catalog?authSource=admin\" --eval 'print(db.getName(), db.serverStatus().wiredTiger.cache[\"maximum bytes configured\"])'").strip();
        check("its account opens it, with the cache that was asked: " + all, all.startsWith("catalog 268"));
        press(root(window), t("back to the map"));
        waitFor("back on the map", () -> !words("DataMap").isEmpty(), 10_000);
    }

    static void aRedis() throws Exception {
        open();
        press(root(window), "Redis");
        MakeEyes.type(window, Part.NAME, 0, "sessions");
        MakeEyes.type(window, Part.KNOBS, 0, "64");
        press(root(window), t("a folder"));
        press(root(window), t("nobody"));
        waitFor("nobody else gets to it", () -> words("MakeMap").contains("/srv/sessions/data")
                || String.join("", words("MakeMap")).contains("sessions/data"), 5_000);
        shot(window, "80-redis");
        made("it is made");
        shot(window, "81-redis-done");
        check("it is done", state().equals("DONE"));
        check("it holds what was asked", on("cd /srv/sessions; p=$(sed -n 's/^REDIS_PASSWORD=//p' .env); docker exec -e REDISCLI_AUTH=$p sessions-redis-1 redis-cli config get maxmemory").contains("67108864"));
        check("its data are in the folder", on("ls /srv/sessions/data").contains("appendonlydir"));
        check("no port of the server leads to it", on("docker port sessions-redis-1").isBlank());
        press(root(window), context("make", "open it"));
        waitFor("it is open", () -> !words("StickMap").isEmpty(), 30_000);
        toTheMap();
    }

    /** What was typed by hand keeps it from starting: it leaves nothing, and is put right. */
    static void oneThatDoesNotHold() throws Exception {
        open();
        MakeEyes.type(window, Part.NAME, 0, "broken");
        press(root(window), "17");
        MakeEyes.write(window, "compose.yaml", was -> was.replace("    restart: unless-stopped\n",
                "    restart: unless-stopped\n    command: postgres -c shared_buffers=lots\n"));
        made("it did not hold");
        shot(window, "82-broken");
        check("it was refused", state().equals("REFUSED"));
        String left = on("docker ps -aq -f name=broken; docker volume ls -q | grep broken; ls -d /srv/broken 2>/dev/null").strip();
        check("nothing of it is left" + (left.isEmpty() ? "" : ": " + left), left.isEmpty());
        press(root(window), t("put it right"));
        MakeEyes.write(window, "compose.yaml", was -> was.replace("shared_buffers=lots", "shared_buffers=64MB"));
        check("what was typed is in the form", MakeEyes.value(window, Part.KNOBS, 1).equals("64"));
        made("it holds");
        shot(window, "83-put-right");
        check("it is done", state().equals("DONE"));
        check("with what was typed", on("docker exec broken-postgres-1 psql -U broken -d broken -Atc 'show shared_buffers'").strip().equals("64MB"));
        press(root(window), context("make", "open it"));
        waitFor("it is open", () -> DatabasesOnServer.at(() -> com.kubo.ui.files.ScreenDriver.find(root(window), "SqlPage")) != null, 20_000);
        press(root(window), t("settings"));
        waitFor("what it is started with is changed where that is written", () -> DatabasesOnServer.texts().contains(t("change it there")), 15_000);
        shot(window, "88-started");
        toTheMap();
    }

    /** What is written goes first, then the file: when that one is refused, neither stays. */
    static void aFileThatIsRefused() throws Exception {
        Path file = Files.createTempDirectory("kubo-make").resolve("bad.sql.gz");
        try (java.io.OutputStream out = new java.util.zip.GZIPOutputStream(Files.newOutputStream(file))) {
            out.write("create table second (id int);\ninsert into missing values (1);\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        waitFor("the map", () -> !words("DataMap").isEmpty(), 10_000);
        for (String engine : List.of("PostgreSQL", "MariaDB")) {
            boolean postgres = engine.equals("PostgreSQL");
            String name = postgres ? "refused-pg" : "refused-my";
            open();
            press(root(window), engine);
            MakeEyes.type(window, Part.NAME, 0, name);
            if (postgres) {
                press(root(window), "17");
            }
            MakeEyes.write(window, "start.sql", was -> "create table first (id int);\n");
            MakeEyes.begin(window, file.toFile());
            waitFor("the file is looked at", () -> DatabasesOnServer.texts().contains("bad.sql.gz"), 10_000);
            made("the file is refused");
            check("it says so", state().equals("UNFILLED"));
            String tables = postgres ? on("docker exec refused-pg-postgres-1 psql -U refused_pg -d refused_pg -Atc \"select count(*) from pg_tables where schemaname = 'public'\"")
                    : on("docker exec refused-my-mariadb-1 sh -c 'mariadb -N -urefused_my -p\"$MARIADB_PASSWORD\" refused_my -e \"show tables\" | wc -l'");
            check("neither stays, and its account still opens it: " + tables.strip(), tables.strip().equals("0"));
            shot(window, "87-" + name);
            press(root(window), t("leave it empty"));
            waitFor("it is left empty", () -> state().equals("DONE"), 5_000);
            if (postgres) {
                press(root(window), context("make", "open it"));
                waitFor("it is open", () -> DatabasesOnServer.at(() -> com.kubo.ui.files.ScreenDriver.find(root(window), "SqlPage")) != null, 20_000);
                toTheMap();
            } else {
                press(root(window), t("back to the map"));
            }
        }
    }

    /** A copy of another one is poured in it as it is made. */
    static void fromAFile() throws Exception {
        Path file = Files.createTempDirectory("kubo-make").resolve("orders.dump");
        byte[] dump = java.util.Base64.getMimeDecoder().decode(on("docker exec orders-postgres-1 pg_dump -U orders -Fc orders 2>/dev/null | base64"));
        Files.write(file, dump);
        waitFor("the map", () -> !words("DataMap").isEmpty(), 10_000);
        open();
        MakeEyes.type(window, Part.NAME, 0, "again");
        press(root(window), "17");
        MakeEyes.begin(window, file.toFile());
        waitFor("the file is looked at", () -> DatabasesOnServer.texts().contains("orders.dump"), 10_000);
        shot(window, "84-file");
        made("it is made with it");
        shot(window, "85-file-done");
        check("it is done", state().equals("DONE"));
        check("its lines are there", on("docker exec again-postgres-1 psql -U again -d again -Atc 'select count(*) from lines'").strip().equals("2"));
        press(root(window), t("back to the map"));
        waitFor("all of them on the map", () -> words("DataMap").contains("again") || String.join(" ", words("DataMap")).contains("again"), 20_000);
        shot(window, "86-map");
    }
}
