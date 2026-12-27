package com.kubo.ui.databases;

import com.kubo.databases.Db;
import com.kubo.databases.DbCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DatabasesWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("postgres",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, ""), null, false)));
        assertEquals("mysql",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.MYSQL, ""), null, false)));
        assertEquals("shop-db",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, "shop-db"), "orders", false)));
    }

    @Test
    void otherCommandsAreLeftOut() {
        assertEquals("redis", DatabasesWindow.words("redis-cli ping"));
        assertNull(DatabasesWindow.words("uptime"));
        assertNull(DatabasesWindow.words(null));
    }
}
