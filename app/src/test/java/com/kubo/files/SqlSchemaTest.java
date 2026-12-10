package com.kubo.files;

import com.kubo.model.files.SqlSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tables an SQL file describes, read the way each database writes its dumps. */
class SqlSchemaTest {

    @Test
    @DisplayName("A MySQL dump: backticks, inline and trailing keys, extended inserts")
    void mysqlDump() {
        String dump = """
                -- MySQL dump 10.13
                /*!40101 SET NAMES utf8mb4 */;
                DROP TABLE IF EXISTS `users`;
                CREATE TABLE `users` (
                  `id` int unsigned NOT NULL AUTO_INCREMENT,
                  `email` varchar(255) NOT NULL,
                  `note` text DEFAULT 'a; b',
                  PRIMARY KEY (`id`),
                  UNIQUE KEY `users_email_unique` (`email`)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
                CREATE TABLE `orders` (
                  `id` bigint NOT NULL,
                  `user_id` int unsigned NOT NULL,
                  `total` decimal(10,2) DEFAULT NULL,
                  PRIMARY KEY (`id`),
                  KEY `orders_user` (`user_id`),
                  CONSTRAINT `orders_user_fk` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`) ON DELETE CASCADE
                ) ENGINE=InnoDB;
                INSERT INTO `users` VALUES (1,'a@x.io','it''s (fine)'),(2,'b@x.io',NULL),(3,'c@x.io','x;y');
                INSERT INTO `orders` VALUES (10,1,9.50);
                CREATE INDEX orders_total ON orders (total);
                """;
        SqlSchema schema = SqlSchema.read(dump);
        assertEquals(List.of("users", "orders"), schema.tables().stream().map(SqlSchema.Table::name).toList());
        SqlSchema.Table users = schema.table("users").orElseThrow();
        assertEquals(3, users.rows());
        assertEquals("int unsigned", users.columns().get(0).type());
        assertTrue(users.columns().get(0).primary());
        assertTrue(users.columns().get(1).unique());
        SqlSchema.Table orders = schema.table("orders").orElseThrow();
        assertEquals(List.of("users"), orders.targets());
        assertEquals("decimal(10,2)", orders.columns().get(2).type());
        assertEquals(1, orders.rows());
        assertEquals(1, schema.indexes());
        assertEquals(1, schema.relations());
    }

    @Test
    @DisplayName("A pg_dump: schemas, keys added afterwards, rows given by COPY")
    void postgresDump() {
        String dump = """
                CREATE TABLE public.authors (
                    id integer NOT NULL,
                    name text
                );
                CREATE TABLE public."Books" (
                    id integer NOT NULL,
                    author_id integer,
                    published timestamp with time zone DEFAULT now()
                );
                COPY public.authors (id, name) FROM stdin;
                1\tAnn
                2\tBo; the second
                \\.
                ALTER TABLE ONLY public.authors
                    ADD CONSTRAINT authors_pkey PRIMARY KEY (id);
                ALTER TABLE ONLY public."Books"
                    ADD CONSTRAINT books_author_fkey FOREIGN KEY (author_id) REFERENCES public.authors(id);
                CREATE VIEW public.recent AS SELECT * FROM public."Books";
                """;
        SqlSchema schema = SqlSchema.read(dump);
        SqlSchema.Table authors = schema.table("authors").orElseThrow();
        assertEquals(2, authors.rows());
        assertTrue(authors.columns().get(0).primary());
        SqlSchema.Table books = schema.table("Books").orElseThrow();
        assertEquals("timestamp with time zone", books.columns().get(2).type());
        assertEquals(List.of("authors"), books.targets());
        assertEquals(-1, books.rows());
        assertEquals(1, schema.views());
    }

    @Test
    @DisplayName("SQLite's schema: inline references and keys")
    void sqliteSchema() {
        String schema = """
                CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL,
                  tag_id INTEGER REFERENCES tags(id));
                CREATE TABLE IF NOT EXISTS "tags" ("id" INTEGER PRIMARY KEY, "label" TEXT UNIQUE);
                CREATE TRIGGER t AFTER INSERT ON notes BEGIN SELECT 1; END;
                """;
        SqlSchema read = SqlSchema.read(schema);
        SqlSchema.Table notes = read.table("notes").orElseThrow();
        assertEquals("integer", notes.columns().get(0).type());
        assertEquals("tags", notes.columns().get(2).target().orElseThrow());
        assertTrue(read.table("tags").orElseThrow().columns().get(1).unique());
    }

    @Test
    @DisplayName("Plain queries describe no table")
    void queriesOnly() {
        SqlSchema read = SqlSchema.read("SELECT * FROM users WHERE id = 1;\nUPDATE users SET a = 'b;c';");
        assertFalse(read.describesTables());
        assertEquals(2, read.statements());
    }
}
