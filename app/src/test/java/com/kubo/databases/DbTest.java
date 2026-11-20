package com.kubo.databases;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DbTest {

    private static final String US = "\u001f";

    @Test
    void findsServersOnTheHostAndInContainers() {
        String output = String.join("\n", "@@bin", "psql", "mysql", "@@running", "postgres",
                "@@docker", "shop-db\tpostgres:16-alpine", "wp\tmariadb:11", "cache\tredis:7", "web\tnginx:1.27",
                "bad name\tpostgres:16");
        DbCommands.Found found = DbCommands.parseDetect(output);
        assertTrue(found.postgresHere());
        assertFalse(found.mysqlHere(), "a client alone is not a server");
        assertEquals(List.of(new Db.Instance(Db.Engine.POSTGRES, "shop-db"), new Db.Instance(Db.Engine.MYSQL, "wp")),
                found.containers());
        assertFalse(found.dockerRefused());
        assertTrue(DbCommands.parseDetect("@@bin\n@@running\n@@docker\npermission denied while trying to connect "
                + "to the docker API").dockerRefused());
    }

    @Test
    void clientsNeverCarryAPassword() {
        String host = DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, ""), null);
        assertTrue(host.contains("runuser -u postgres -- psql"));
        assertTrue(host.endsWith("-d 'postgres'"));
        assertTrue(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, ""), "it's").endsWith("-d 'it'\\''s'"));
        String mysql = DbCommands.client(new Db.Instance(Db.Engine.MYSQL, ""), null);
        assertFalse(mysql.contains("-p"));
        String container = DbCommands.client(new Db.Instance(Db.Engine.MYSQL, "wp"), null);
        assertTrue(container.startsWith("docker exec -i 'wp' sh -c "));
        assertTrue(container.contains("$MYSQL_ROOT_PASSWORD"), "the password stays inside the container");
        assertThrows(IllegalArgumentException.class, () -> DbCommands.client(new Db.Instance(Db.Engine.MYSQL,
                "a;b"), null));
    }

    @Test
    void onlyNumbersEndAConnectionAndOnlyPlainNamesReachMysql() {
        assertEquals("select pg_terminate_backend(42);\n", DbCommands.end(Db.Engine.POSTGRES, 42));
        assertEquals("kill 42;\n", DbCommands.end(Db.Engine.MYSQL, 42));
        assertThrows(IllegalArgumentException.class, () -> DbCommands.end(Db.Engine.MYSQL, 0));
        assertTrue(DbCommands.tables(Db.Engine.MYSQL, "shop").contains("table_schema = 'shop'"));
        for (String bad : List.of("a'b", "a b", "", "x;drop")) {
            assertThrows(IllegalArgumentException.class, () -> DbCommands.tables(Db.Engine.MYSQL, bad), bad);
        }
    }

    @Test
    void readsAPostgresOverview() {
        String output = String.join("\n",
                "@@version" + US + "16.4 (Debian 16.4-1.pgdg120+2)" + US + "1987200" + US + "100",
                "@@db" + US + "shop" + US + "1932735283" + US + "9",
                "@@db" + US + "postgres" + US + "7643971" + US + "1",
                "@@conn" + US + "48211" + US + "shop" + US + "shop" + US + "10.0.0.12" + US + "active" + US + "38" + US
                        + "SELECT 1",
                "@@conn" + US + "48190" + US + "shop" + US + "shop" + US + "local" + US + "idle in transaction" + US
                        + "412" + US + "UPDATE carts SET x = 1",
                "@@slow-on" + US + "120",
                "@@slow" + US + "12430" + US + "3420000" + US + "275.2" + US + "SELECT o.id FROM orders o");
        Db.Overview overview = Db.parseOverview(Db.Engine.POSTGRES, output);
        assertEquals("16.4", overview.version());
        assertEquals(1987200, overview.uptimeSeconds());
        assertEquals(100, overview.maxConnections());
        assertEquals(2, overview.databases().size());
        assertTrue(overview.databases().get(1).system());
        assertEquals(9, overview.databases().get(0).connections());
        assertTrue(overview.sessions().get(0).active());
        assertTrue(overview.sessions().get(1).stuck());
        assertTrue(overview.slowAvailable());
        assertEquals(275.2, overview.slow().get(0).meanMs());
        assertEquals(1932735283L + 7643971L, overview.bytes());
    }

    @Test
    void readsAMysqlOverviewAndCountsItsConnections() {
        String output = String.join("\n",
                "@@version\t8.0.36-0ubuntu0.24.04.1\t151",
                "Uptime\t5400",
                "@@db\twordpress\t52428800\t12",
                "@@db\tmysql\t2621440\t38",
                "@@conn\t17\twp\twordpress\t10.0.0.5:51022\tQuery\t3\tSELECT * FROM wp_posts WHERE x = \\'a\\\\tb\\'",
                "@@conn\t18\twp\twordpress\tlocalhost\tSleep\t60\t");
        Db.Overview overview = Db.parseOverview(Db.Engine.MYSQL, output);
        assertEquals("8.0.36-0ubuntu0.24.04.1", overview.version());
        assertEquals(5400, overview.uptimeSeconds());
        assertEquals(151, overview.maxConnections());
        assertEquals(12, overview.databases().get(0).tables());
        assertEquals(2, overview.databases().get(0).connections());
        assertTrue(overview.databases().get(1).system());
        assertEquals("10.0.0.5", overview.sessions().get(0).client());
        assertTrue(overview.sessions().get(0).active());
        assertFalse(overview.sessions().get(1).active());
        assertFalse(overview.slowAvailable());
    }

    @Test
    void readsTablesAndSaysWhatWentWrong() {
        List<Db.Table> tables = Db.parseTables(Db.Engine.POSTGRES, "@@table" + US + "public" + US + "orders" + US
                + "3221225472" + US + "8400000\nnoise");
        assertEquals(List.of(new Db.Table("public", "orders", 3221225472L, 8400000)), tables);
        assertEquals("connection to server failed: FATAL: role \"x\" does not exist",
                Db.problem("psql: error: connection to server failed: FATAL: role \"x\" does not exist"));
        assertEquals("", Db.problem("ERROR:  relation \"pg_stat_statements\" does not exist"),
                "a missing statistics view is not a failure");
    }
}
