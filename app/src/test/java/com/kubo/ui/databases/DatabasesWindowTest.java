package com.kubo.ui.databases;

import com.kubo.databases.Db;
import com.kubo.databases.DbCommands;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class DatabasesWindowTest {

    @Test
    void theJournalNamesEachRead() {
        assertEquals("postgres, mysql, and the containers that run them", DatabasesWindow.words(DbCommands.DETECT));
        assertEquals("the containers, as root", DatabasesWindow.words(DbCommands.dockerPs()));
        assertEquals("postgres, as its own administrator",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, ""), null)));
        assertEquals("mysql, over its socket",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.MYSQL, ""), null)));
        assertEquals("shop-db, inside its container",
                DatabasesWindow.words(DbCommands.client(new Db.Instance(Db.Engine.POSTGRES, "shop-db"), "orders")));
    }

    @Test
    void otherCommandsAreLeftOut() {
        assertNull(DatabasesWindow.words("uptime"));
        assertNull(DatabasesWindow.words(null));
    }
}
