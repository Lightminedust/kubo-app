package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.databases.Db;
import com.kubo.databases.DbService;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import com.kubo.databases.StoreReader;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.SqlAnswer;
import com.kubo.databases.sql.SqlHints;
import com.kubo.databases.sql.SqlPaper;
import com.kubo.databases.sql.SqlPour;
import com.kubo.databases.sql.SqlReady;
import com.kubo.databases.sql.SqlShape;
import com.kubo.databases.sql.SqlTalk;
import com.kubo.databases.sql.SqlText;
import com.kubo.connection.ssh.Pipe;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Databases on a real Debian server: PostgreSQL 17 and MariaDB installed on it, PostgreSQL 17, MySQL 8.4 and Redis
 * in containers. Found with and without root, read, a queue of locks made and seen, a connection ended, a query
 * stopped, a table cleaned, an index dropped, the measures turned on with a restart, a database saved and poured into
 * another one, rows written to files of each kind and brought back, a mistake cured. And the line, which many commands
 * let go as they end never cut.
 *
 * <p>Run with {@code gradlew dataTest}, which needs Docker. The lab is started by {@link DataLab}.
 */
public final class DataOnServer {

    private static StoreReader reader;
    private static DbService service;
    private static List<Store> stores;

    private DataOnServer() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        DataLab lab = new DataLab(Path.of(args[1]));
        try {
            lab.up();
            try (SshConnection connection = connect()) {
                CommandService commands = new CommandService();
                RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
                reader = new StoreReader(connection, commands, root);
                service = reader.sql();
                before(root);
                root.privilege().setPassword(DataLab.PASSWORD.toCharArray());
                found();
                Store host = store(Store.Kind.POSTGRES, "");
                Store maria = store(Store.Kind.MYSQL, "");
                Store shop = store(Store.Kind.POSTGRES, "shop-db");
                Store wordpress = store(Store.Kind.MYSQL, "wordpress-db");
                List<Store> all = List.of(host, maria, shop, wordpress);
                for (Store one : all) {
                    step(label(one), () -> reads(one));
                }
                step("postgres locks", () -> locks(shop, "shop", List.of("docker", "exec", "-i", "shop-db", "psql",
                        "-U", "shop", "-d", "shop", "-c"),
                        "begin; update carts set touched_at = now() where id = 1; select pg_sleep(40);",
                        "update carts set touched_at = now() where id = 1"));
                step("mysql locks", () -> locks(wordpress, "wordpress", List.of("docker", "exec", "-i", "-e",
                        "MYSQL_PWD=lab-only", "wordpress-db", "mysql", "-uroot", "wordpress", "-e"), "begin; update wp_users set email = 'x' "
                        + "where id = 1; select sleep(40);", "update wp_users set email = 'y' where "
                        + "id = 1"));
                step("postgres care", () -> care(shop, "shop", "carts"));
                step("mysql care", () -> care(wordpress, "wordpress", "wp_posts"));
                for (Store one : all) {
                    step(label(one) + " measured", () -> measured(one));
                    step(label(one) + " copied", () -> copied(one));
                    step(label(one) + " rows", () -> rows(one));
                    step(label(one) + " asked", () -> asked(one));
                }
                step("the line", () -> line(connection));
                step("redis", DataOnServer::redis);
                reader.close();
            }
        } catch (Throwable why) {
            broke(why);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                lab.down();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.exit(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    /** One part: what breaks in it is told, and the next one still runs. */
    private static void step(String name, Supplier<Object> part) {
        note("== " + name);
        try {
            part.get();
        } catch (RuntimeException why) {
            broke(why);
        }
    }

    private static SshConnection connect() throws Exception {
        return SshConnection.open(new SshTarget("deploy", "127.0.0.1", DataLab.PORT),
                new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), hostKey -> true);
    }

    private static String label(Store one) {
        return one.docker() ? one.name() : one.kind().word() + " on the server";
    }

    private static Store store(Store.Kind kind, String name) {
        return stores.stream().filter(one -> one.kind() == kind && (name.isEmpty() ? !one.docker() : one.name().equals(name))).findFirst()
                .orElseThrow();
    }

    /** Without root: what is on the server is seen, not read, and docker's silence is said. */
    private static void before(RootSession root) {
        note("== without root");
        stores = reader.look().found().stores();
        note(stores.toString());
        check("the server's own databases are seen without root", stores.stream().filter(one -> one.kind().sql() && !one.docker())
                .count() == 2);
        check("reading one needs root", service.needsRoot(new Db.Instance(Db.Engine.POSTGRES, "")));
        check("root is possible here", root.isPossible());
    }

    private static void found() {
        note("== with root");
        // The Docker of this computer may run others.
        stores = reader.look().found().stores().stream().filter(one -> !one.docker() || List.of("shop-db", "wordpress-db", "shop-cache")
                .contains(one.name())).toList();
        List<String> names = stores.stream().filter(one -> one.kind().sql()).map(DataOnServer::label).toList();
        check("every database is found once: " + names, names.size() == 4 && names.containsAll(List.of("shop-db", "wordpress-db")));
    }

    private static String base(Store one) {
        return one.kind() == Store.Kind.POSTGRES ? "shop" : "wordpress";
    }

    private static Object reads(Store one) {
        SqlTalk talk = reader.query(one);
        Db.Overview overview = talk.overview();
        note(overview.toString());
        check("version " + overview.version(), !overview.version().isEmpty());
        check("up since " + overview.uptimeSeconds() + " s", overview.uptimeSeconds() > 0);
        check("takes " + overview.maxConnections() + " connections", overview.maxConnections() > 10);
        // MySQL just started has read too little to say; PostgreSQL always knows.
        boolean postgres = talk.engine() == Db.Engine.POSTGRES;
        boolean early = !postgres && overview.cacheHit() == -1;
        check("answers from memory " + (early ? "not known yet" : overview.cacheHit()),
                early || overview.cacheHit() > 0 && overview.cacheHit() <= 1);
        String name = base(one);
        check(name + " is there and weighs", overview.databases().stream()
                .anyMatch(each -> each.name().equals(name) && each.bytes() > 100_000 && !each.system()));
        Db.Tables tables = talk.weights(name);
        note(tables.toString());
        check(tables.count() + " tables", tables.count() >= 3 && tables.tables().size() == tables.count());
        check("the largest first", tables.tables().get(0).bytes() >= tables.tables().get(1).bytes());
        check("indexes are weighed", tables.tables().stream().flatMap(table -> table.indexes().stream())
                .allMatch(index -> index.bytes() > 0));
        if (postgres) {
            check("dead rows seen", table(tables, "carts").dirty());
            check("a table read whole seen", table(tables, "order_lines").readWhole());
            check("an index never read seen", table(tables, "orders").indexes().stream()
                    .anyMatch(Db.Index::idle));
        }
        Scheme scheme = talk.scheme(name);
        check("the same tables with their columns", scheme.tables().stream().filter(table -> table.kind() == Scheme.Kind.TABLE)
                .count() == tables.count()
                && scheme.tables().stream().noneMatch(table -> table.columns().isEmpty()));
        for (Scheme.Table table : scheme.tables()) {
            SqlTalk.Page page = talk.page(name, table, new SqlTalk.Look("", "", false), 0);
            long counted = talk.count(name, table, page.where());
            // Beyond a limit, only the limit is told.
            long there = Math.abs(counted);
            check(table.name() + ": " + table.columns().size() + " columns, " + counted + " rows", page.rows().size() == Math.min(there, SqlTalk.PAGE)
                    && page.more() == there > SqlTalk.PAGE && page.rows().stream().allMatch(row -> row.size() == table.columns().size()));
        }
        return null;
    }

    private static Db.Table table(Db.Tables tables, String name) {
        return tables.tables().stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow();
    }

    /** One connection holds a row, another waits for it: both are seen, tied, then let go. */
    private static Object locks(Store one, String database, List<String> client, String holds, String waits) {
        SqlTalk talk = reader.query(one);
        Process holder = start(client, holds);
        pause(2_000);
        Process waiter = start(client, waits);
        pause(2_500);
        Db.Overview overview = talk.overview();
        note(overview.sessions().toString());
        Db.Session blocked = overview.sessions().stream().filter(Db.Session::blocked).findFirst().orElse(null);
        check("the one that waits is seen", blocked != null);
        if (blocked != null) {
            Db.Session blocker = overview.sessions().stream().filter(each -> blocked.blockedBy().contains(each.id()))
                    .findFirst().orElse(null);
            check("with the one that holds it up", blocker != null && blocker.open() >= 0);
            check("it waits in " + blocked.database(), blocked.database().equals(database));
            talk.cancel(blocked.id());
            pause(1_500);
            check("its query is stopped", !waiter.isAlive());
            if (blocker != null) {
                talk.end(blocker.id());
                pause(1_500);
                check("the holder is disconnected", talk.overview().sessions().stream()
                        .noneMatch(each -> each.id() == blocker.id()));
            }
        }
        holder.destroy();
        waiter.destroy();
        return null;
    }

    private static Process start(List<String> client, String sql) {
        List<String> command = new java.util.ArrayList<>(client);
        command.add(sql);
        return DataLab.start(command.toArray(String[]::new));
    }

    private static Object care(Store one, String database, String name) {
        SqlTalk talk = reader.query(one);
        Db.Tables before = talk.weights(database);
        Scheme scheme = talk.scheme(database);
        talk.clean(database, scheme.table(name));
        if (one.kind() == Store.Kind.POSTGRES) {
            pause(1_500);
            Db.Table after = table(talk.weights(database), name);
            check(name + " cleaned: " + after.dead() + " dead rows, " + after.cleaned(), after.dead() == 0
                    && after.cleaned() > 0);
        }
        Db.Index idle = before.tables().stream().flatMap(table -> table.indexes().stream())
                .filter(index -> !index.primary() && !index.unique()).findFirst().orElseThrow();
        talk.dropIndex(database, idle);
        check(idle.name() + " deleted", talk.weights(database).tables().stream()
                .flatMap(table -> table.indexes().stream()).noneMatch(index -> index.name().equals(idle.name())));
        String said = refused(() -> talk.dropIndex(database, idle));
        check("a second time is refused in its own words: " + said, said.contains(idle.name()));
        return null;
    }

    /** Why it was refused, empty when it was not. */
    private static String refused(Runnable what) {
        try {
            what.run();
            return "";
        } catch (RuntimeException why) {
            return Objects.toString(why.getMessage(), why.toString());
        }
    }

    private static Object measured(Store one) {
        SqlTalk talk = reader.query(one);
        Db.Overview before = talk.overview();
        note(before.statistics() + " " + before.preloaded());
        if (before.statistics() != Db.Statistics.ON) {
            service.measureQueries(one.instance(), before, step -> note("   " + step));
            talk.again();
        }
        boolean postgres = one.kind() == Store.Kind.POSTGRES;
        talk.weights(base(one));
        DataLab.query(postgres, one.docker() ? one.name() : "", "select count(*) from " + (postgres ? "orders" : "wp_posts"));
        Db.Overview after = talk.overview();
        check("queries are measured: " + after.slow().size(), after.statistics() == Db.Statistics.ON
                && !after.slow().isEmpty());
        if (postgres) {
            check("the application's is there", after.slow().toString().contains("select count(*) from orders"));
            check("Kubo's own are not", !after.slow().toString().contains("kubo"));
        }
        note(after.slow().toString());
        return null;
    }

    private static Path fresh(String name) {
        try {
            return Files.createDirectories(Path.of("build", "data-files")).toAbsolutePath().resolve(name);
        } catch (IOException why) {
            throw new UncheckedIOException(why);
        }
    }

    private static long count(SqlTalk talk, String base, String table) {
        return Long.parseLong(talk.act(base, "select count(*) from " + table, false).one());
    }

    /** A whole database saved into a file, read, and poured into an empty one. */
    private static Object copied(Store one) {
        SqlTalk talk = reader.query(one);
        String base = base(one);
        String table = talk.weights(base).tables().get(0).name();
        Path file = fresh(label(one).replace(' ', '-') + ".sql.gz");
        AtomicLong got = new AtomicLong();
        refused(() -> talk.about("kubo_copy", "drop database kubo_copy"));
        try {
            try (OutputStream out = Files.newOutputStream(file)) {
                talk.save(base, false, out, got::set, () -> false);
            }
            SqlPour.Copy copy = SqlPour.look(talk.engine(), file);
            check(Files.size(file) + " bytes saved, whole, with " + copy.tables(), copy.all() && !copy.other() && copy.tables().contains(table)
                    && got.get() == Files.size(file));
            check("what it would meet is known", SqlPour.there(copy, talk.scheme(base)).contains(table));
        } catch (IOException why) {
            throw new UncheckedIOException(why);
        }
        talk.act(null, "create database kubo_copy", false);
        talk.pour("kubo_copy", file, sent -> { }, () -> false);
        long there = count(talk, base, table);
        check(there + " rows of " + table + " poured into another database", there > 0 && count(talk, "kubo_copy", table) == there);
        String said = refused(() -> talk.save("not there", false, new ByteArrayOutputStream(), bytes -> { }, () -> false));
        check("a database that is not there is refused: " + said, !said.isEmpty());
        return null;
    }

    /** The rows of a table written to a file of each kind, and brought back into a table made for them. */
    private static Object rows(Store one) {
        SqlTalk talk = reader.query(one);
        String base = base(one);
        boolean postgres = one.kind() == Store.Kind.POSTGRES;
        Scheme.Table table = talk.scheme(base).table(postgres ? "orders" : "wp_users");
        long there = count(talk, base, table.name());
        for (SqlPaper.Kind kind : SqlPaper.Kind.values()) {
            Path file = fresh(label(one).replace(' ', '-') + "." + kind.name().toLowerCase(java.util.Locale.ROOT));
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(file))) {
                check("rows written as " + kind, SqlPaper.write(talk, base, table, "", kind, out, rows -> { }, () -> false) == there);
            } catch (IOException why) {
                throw new UncheckedIOException(why);
            }
            if (kind == SqlPaper.Kind.SQL) {
                continue;
            }
            try {
                SqlPaper.Rows found = SqlPaper.look(talk.engine(), file);
                List<SqlShape.Wish> wishes = SqlPaper.wishes(found);
                String name = "back_" + kind.name().toLowerCase(java.util.Locale.ROOT);
                Scheme.Table to = new Scheme.Table(postgres ? "public" : "", name, Scheme.Kind.TABLE, 0, 0, "", wishes.stream()
                        .map(wish -> new Scheme.Column(wish.name(), wish.type(), wish.required(), "", Scheme.Made.NO, "", List.of())).toList(),
                        List.of(), wishes.stream().filter(SqlShape.Wish::key).map(SqlShape.Wish::name).toList());
                SqlPaper.bring(talk, "kubo_copy", to, found, to.columns(), SqlPaper.Twice.STOP,
                        SqlShape.create(talk.engine(), to.schema(), name, wishes), rows -> { }, () -> false);
                check("brought back from " + kind, count(talk, "kubo_copy", name) == there);
            } catch (IOException why) {
                throw new UncheckedIOException(why);
            }
        }
        talk.about("kubo_copy", "drop database kubo_copy");
        check("the copy is gone", !talk.databases().contains("kubo_copy"));
        return null;
    }

    /** Questions: the ready ones answer, a mistake gets its cure, a long one is stopped and the next one runs. */
    private static Object asked(Store one) {
        SqlTalk talk = reader.query(one);
        String base = base(one);
        Scheme scheme = talk.scheme(base);
        for (SqlReady ready : SqlReady.of(talk.engine(), scheme, 12)) {
            SqlAnswer answer = talk.run(base, one(talk, ready.query()), 50).answer();
            check(ready.said() + " " + answer.wrong(), !answer.refused());
        }
        String table = one.kind() == Store.Kind.POSTGRES ? "orders" : "wp_users";
        SqlText.Statement typo = one(talk, "select id\nfrom " + table.replaceFirst("rs$", "sr"));
        SqlAnswer no = talk.run(base, typo, 5).answer();
        SqlHints.Wrong cure = SqlHints.refused(talk.engine(), scheme, typo, no.wrong(), no.line());
        check("a wrong name gets the right one: " + no.wrong(), no.refused() && cure.instead().equals(table));
        Thread stop = new Thread(() -> {
            pause(1_200);
            talk.stop();
        });
        stop.start();
        long from = System.nanoTime();
        talk.run(base, one(talk, one.kind() == Store.Kind.POSTGRES ? "select pg_sleep(20)" : "select sleep(20)"), 5);
        long took = (System.nanoTime() - from) / 1_000_000;
        check("a long question is stopped, " + took + " ms", took < 6_000);
        check("the next one runs", talk.run(base, one(talk, "select 1"), 5).answer().rows().size() == 1);
        return null;
    }

    private static SqlText.Statement one(SqlTalk talk, String text) {
        return SqlText.statements(talk.engine(), text).get(0);
    }

    /** Commands let go at the very moment they end: OpenSSH cuts the whole line at one request about a session it closed. */
    private static Object line(SshConnection connection) {
        int cut = 0;
        for (int i = 0; i < 120; i++) {
            try {
                Pipe pipe = connection.pipe("true", null, Duration.ofSeconds(8));
                pause(i % 12);
                pipe.close();
            } catch (Exception lost) {
                cut++;
            }
        }
        check("120 commands let go as they end, " + cut + " lost", cut == 0);
        try {
            check("the line is still the same one", connection.exec("true").exitCode() == 0);
        } catch (Exception lost) {
            broke(lost);
        }
        return null;
    }

    private static Object redis() {
        List<Store> found = stores.stream().filter(one -> one.kind() == Store.Kind.REDIS && one.name().equals("shop-cache")).toList();
        check("redis is found in its container", found.size() == 1 && reader.read(Held.of(found.get(0))).redis().known());
        return null;
    }

    private static void pause(long millis) {
        try {
            TimeUnit.MILLISECONDS.sleep(millis);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
