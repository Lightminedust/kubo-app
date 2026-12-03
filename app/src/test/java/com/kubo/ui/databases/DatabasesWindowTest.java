package com.kubo.ui.databases;

import com.kubo.databases.Db;
import com.kubo.databases.DbCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DatabasesWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("postgres and mysql", DatabasesWindow.words(DbCommands.DETECT));
        assertEquals("containers", DatabasesWindow.words(DbCommands.dockerPs()));
        assertEquals("postgres",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, ""), null)));
        assertEquals("mysql",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.MYSQL, ""), null)));
        assertEquals("shop-db",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, "shop-db"), "orders")));
    }

    @Test
    void otherCommandsAreLeftOut() {
        assertNull(DatabasesWindow.words("uptime"));
        assertNull(DatabasesWindow.words(null));
    }
}
