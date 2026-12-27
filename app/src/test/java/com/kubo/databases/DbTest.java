package com.kubo.databases;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DbTest {

    private static final String US = "\u001f";

    private static final Db.Instance HOST = new Db.Instance(Db.Engine.POSTGRES, "");

    private static String row(String... fields) {
        return String.join(US, fields);
    }

    @Test
    void clientsNeverCarryAPassword() {
        String host = DbCommands.client(HOST, null, false);
        assertTrue(host.contains("runuser -u postgres -- psql"));
        assertTrue(host.endsWith("-d 'postgres'"));
        assertTrue(DbCommands.client(HOST, "it's", false).endsWith("-d 'it'\\''s'"));
        assertTrue(DbCommands.client(HOST, null, true).contains("ON_ERROR_STOP"));
        String mysql = DbCommands.client(new Db.Instance(Db.Engine.MYSQL, ""), null, false);
        assertFalse(mysql.contains("-p"));
        assertTrue(mysql.contains("--force"));
        String container = DbCommands.client(new Db.Instance(Db.Engine.MYSQL, "wp"), null, true);
        assertFalse(container.contains("--force"));
        assertTrue(container.startsWith("docker exec -i 'wp' sh -c "));
        assertTrue(container.contains("$MYSQL_ROOT_PASSWORD") || container.contains("${MYSQL_ROOT_PASSWORD"),
                "the password stays inside the container");
        assertThrows(IllegalArgumentException.class, () -> DbCommands.client(new Db.Instance(Db.Engine.MYSQL,
                "a;b"), null, false));
    }

    @Test
    void namesAreQuotedAndTheOnesNoEngineWouldHaveAreRefused() {
        assertEquals("select /* kubo */ pg_terminate_backend(42);\n", DbCommands.end(Db.Engine.POSTGRES, 42));
        assertEquals("kill 42;\n", DbCommands.end(Db.Engine.MYSQL, 42));
        assertEquals("kill query 42;\n", DbCommands.cancel(Db.Engine.MYSQL, 42));
        assertThrows(IllegalArgumentException.class, () -> DbCommands.end(Db.Engine.MYSQL, 0));
        assertTrue(DbCommands.tables(Db.Engine.MYSQL, "a'b").contains("table_schema = 'a''b'"));
        assertEquals("set lock_timeout = '10s';\nvacuum /* kubo */ (analyze) \"public\".\"Price \"\"x\"\"\";\n", DbCommands.clean(Db.Engine.POSTGRES,
                "public", "Price \"x\""));
        assertEquals("set session lock_wait_timeout = 10;\noptimize table `shop`.`a``b`;\n", DbCommands.clean(Db.Engine.MYSQL, "shop", "a`b"));
        for (String bad : List.of("", "a\nb", "a\\", "x\u0000", "n".repeat(129))) {
            assertThrows(IllegalArgumentException.class, () -> DbCommands.tables(Db.Engine.MYSQL, bad), bad);
            assertThrows(IllegalArgumentException.class, () -> DbCommands.client(HOST, bad, false), bad);
        }
    }

    /** One quoted list would name a single library that does not exist, and the server would not start again. */
    @Test
    void preloadKeepsWhatIsLoadedAlreadyEachOneApart() {
        assertEquals("alter system set shared_preload_libraries = 'pg_stat_statements';\n", DbCommands.preload(""));
        assertEquals("alter system set shared_preload_libraries = 'timescaledb', 'pg_cron', 'pg_stat_statements';\n",
                DbCommands.preload("timescaledb, \"pg_cron\",pg_stat_statements"));
    }

    @Test
    void readsAPostgresOverview() {
        String output = String.join("\n",
                row("@@version", "16.4 (Debian 16.4-1.pgdg120+2)", "100", "1987200", "973", "f", "1"),
                row("@@db", "shop", "1932735283", "-1", "9"),
                row("@@db", "postgres", "7643971", "-1", "1"),
                row("@@conn", "48190", "shop", "shop", "local", "psql", "idle in transaction", "412", "415", "",
                        "UPDATE carts SET x = 1"),
                row("@@conn", "48211", "shop", "shop", "10.0.0.12", "shop-api", "active", "38", "38", "48190",
                        "UPDATE carts SET x = 2"),
                row("@@stats", "on", "pg_stat_statements"),
                row("@@slow", "12430", "3420000", "275.2", "48.0", "shop", "SELECT o.id FROM orders o"));
        Db.Overview overview = Db.parseOverview(Db.Engine.POSTGRES, output);
        assertEquals("16.4", overview.version());
        assertEquals(1987200, overview.uptimeSeconds());
        assertEquals(100, overview.maxConnections());
        assertEquals(0.973, overview.cacheHit());
        assertFalse(overview.standby());
        assertEquals(1, overview.replicas());
        assertEquals(2, overview.databases().size());
        assertTrue(overview.databases().get(1).system());
        assertEquals(9, overview.databases().get(0).connections());
        Db.Session holder = overview.sessions().get(0);
        Db.Session waiter = overview.sessions().get(1);
        assertTrue(holder.stuck());
        assertFalse(holder.blocked());
        assertEquals(415, holder.since());
        assertTrue(waiter.active());
        assertEquals(List.of(48190L), waiter.blockedBy());
        assertEquals(java.util.Set.of(48190L), overview.blockers());
        assertEquals(Db.Statistics.ON, overview.statistics());
        assertEquals(275.2, overview.slow().get(0).meanMs());
        assertEquals("shop", overview.slow().get(0).database());
        assertEquals(1932735283L + 7643971L, overview.bytes());
    }

    @Test
    void readsAMysqlOverviewAndTiesWhoWaitsToWhoHolds() {
        String output = String.join("\n",
                "@@version\t8.0.36-0ubuntu0.24.04.1\t151",
                "Uptime\t5400", "Innodb_buffer_pool_read_requests\t100000", "Innodb_buffer_pool_reads\t3000",
                "@@db\twordpress\t52428800\t12\t0",
                "@@db\tmysql\t2621440\t38\t0",
                "@@conn\t17\twp\twordpress\t10.0.0.5:51022\t\tQuery\t3\t-1\t\tSELECT * FROM p WHERE x = 'a\\tb'",
                "@@conn\t18\twp\twordpress\tlocalhost\t\tSleep\t60\t-1\t\t",
                "@@trx\t18\t75", "@@trx\t17\t3", "@@wait\t17\t18", "@@stats\trestart\t");
        Db.Overview overview = Db.parseOverview(Db.Engine.MYSQL, output);
        assertEquals("8.0.36-0ubuntu0.24.04.1", overview.version());
        assertEquals(5400, overview.uptimeSeconds());
        assertEquals(151, overview.maxConnections());
        assertEquals(0.97, overview.cacheHit(), 0.0001);
        assertEquals(12, overview.databases().get(0).tables());
        assertEquals(2, overview.databases().get(0).connections());
        assertTrue(overview.databases().get(1).system());
        assertEquals("10.0.0.5", overview.sessions().get(0).client());
        assertEquals(List.of(18L), overview.sessions().get(0).blockedBy());
        assertTrue(overview.sessions().get(1).stuck());
        assertEquals(Db.Statistics.RESTART, overview.statistics());
    }

    @Test
    void readsTablesWithTheirIndexes() {
        String output = String.join("\n",
                row("@@table", "public", "orders", "3000", "1000", "260000", "600", "90000", "70", "3", "0"),
                row("@@table", "public", "carts", "9000", "0", "10", "0", "0", "0", "0", "1797947887"),
                row("@@all", "7", "20000", "1797000000"),
                row("@@index", "public", "orders", "orders_pkey", "700", "3", "t", "t", "id"),
                row("@@index", "public", "orders", "orders_status_idx", "300", "0", "f", "f", "status, created_at"),
                "noise");
        Db.Tables tables = Db.parseTables(Db.Engine.POSTGRES, output);
        assertEquals(List.of("carts", "orders"), tables.tables().stream().map(Db.Table::name).toList());
        assertEquals(7, tables.count());
        assertEquals(1797000000, tables.since());
        assertFalse(tables.settled(1797000000 + 3600), "an hour of counting does not make an index useless");
        assertTrue(tables.settled(1797000000 + 86_400 * 8));
        Db.Table orders = tables.tables().get(1);
        assertEquals(4000, orders.bytes());
        assertTrue(orders.dirty());
        assertTrue(orders.readWhole());
        assertEquals(List.of("orders_status_idx"), orders.indexes().stream().filter(Db.Index::idle)
                .map(Db.Index::name).toList());
        assertFalse(tables.tables().get(0).dirty());
    }

    @Test
    void columnsThatHoldSecretsAreKnownByTheirName() {
        for (String name : List.of("password_hash", "user_pass", "api_token", "apiKey", "client_secret", "salt")) {
            assertTrue(Db.secret(name), name);
        }
        for (String name : List.of("email", "name", "created_at", "passenger")) {
            assertFalse(Db.secret(name), name);
        }
    }

    @Test
    void saysWhatWentWrong() {
        assertEquals("connection to server failed: FATAL: role \"x\" does not exist",
                Db.problem("psql: error: connection to server failed: FATAL: role \"x\" does not exist"));
    }
}
