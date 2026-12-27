package com.kubo.databases.make;

import com.kubo.databases.make.Asked.Reach;
import com.kubo.databases.make.Flavour.Extra;
import com.kubo.databases.make.NewStore.Home;
import com.kubo.docker.ComposeCheck;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.Jobs;
import com.kubo.model.docker.Stack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NewStoreTest {

    private static final long GIGA = 1L << 30;

    private static NewStore store(Flavour flavour) throws Refused {
        String root = flavour == Flavour.MYSQL || flavour == Flavour.MARIADB ? "root-only" : "";
        return new NewStore(Home.fresh("shop", "/srv/shop", Stack.Tool.PLUGIN),
                Asked.of(flavour, flavour.id(), "shop", "lab-only", root, flavour.port()));
    }

    @ParameterizedTest
    @EnumSource(Flavour.class)
    void whatIsAskedIsWrittenAndReadAgain(Flavour flavour) throws Refused {
        NewStore its = store(flavour);
        Asked wanted = its.asked().memory(GIGA).reach(Reach.EVERYBODY, 15000);
        for (Knob knob : Knob.of(flavour)) {
            wanted = wanted.knob(knob, switch (knob) {
                case CONNECTIONS -> "200";
                case CACHE, MOST -> "512";
                case FULL -> "allkeys-lru";
                case KEPT -> "no";
            });
        }
        its.ask(wanted);
        String text = its.draft().text(0);
        assertFalse(text.contains("lab-only"), text);
        assertTrue(its.draft().env().contains("lab-only"));
        assertNull(its.draft().file().broken(), text);
        assertTrue(ComposeCheck.of(its.draft(), java.util.Set.of()).stream().noneMatch(one -> one.kind() == ComposeCheck.Kind.NO_VALUE), text);
        // One letter typed has the files read: they say the same.
        its.type(0, text + "# mine\n");
        assertEquals(wanted, its.asked(), text);
        assertTrue(its.typed() && !its.lost());
    }

    @Test
    void whatWasTypedStaysWhateverIsAskedNext() throws Refused {
        NewStore its = store(Flavour.POSTGRES);
        its.type(0, its.draft().text(0).replace("    restart: unless-stopped\n", "    restart: unless-stopped\n    shm_size: 256m\n")
                .replace("5432:5432", "5433:5432"));
        assertEquals(5433, its.asked().port());
        its.ask(its.asked().base("orders").user("orders").version(Extra.NONE, "16-alpine"));
        String text = its.draft().text(0);
        assertTrue(text.contains("shm_size: 256m") && text.contains("POSTGRES_DB: orders") && text.contains("5433:5432"), text);
        assertTrue(text.contains("image: postgres:16-alpine") && text.contains(":/var/lib/postgresql/data"), text);
        its.type(-1, its.draft().env().replace("lab-only", "typed-one"));
        assertEquals("typed-one", its.asked().password());
        assertEquals("postgres://orders:typed-one@shop.example.net:5433/orders", its.address("shop.example.net", 5433));
    }

    @Test
    void aFileThatCannotBeReadWaitsForItToBePutRight() throws Refused {
        NewStore its = store(Flavour.MYSQL);
        String text = its.draft().text(0);
        its.type(0, text.replace("services:", "services"));
        assertTrue(its.lost());
        its.type(0, text);
        assertFalse(its.lost() || its.typed());
        its.type(0, text.replace("  mysql:\n", "  base:\n"));
        assertEquals("base", its.asked().service());
        its.type(0, "services:\n  web:\n    image: nginx:1.30-alpine\n");
        assertTrue(its.lost());
    }

    @Test
    void itGoesInAProjectThatIsThereWithThoseWhoNeedIt() throws Refused {
        Stack stack = new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN, List.of(), "",
                List.of());
        String text = "# the shop\nservices:\n  web:\n    image: nginx:1.30-alpine\n    ports:\n      - \"80:80\"\n";
        Home home = new Home(stack, List.of(new Jobs.Text("/srv/shop/compose.yml", text)), new Jobs.Text("/srv/shop/.env", "TOKEN=a\n"), false);
        NewStore its = new NewStore(home, Asked.of(Flavour.POSTGRES, "db", "shop", "lab-only", "", 5432).users(List.of("web"))
                .reach(Reach.PROJECT, 5432));
        String now = its.draft().text(0);
        assertTrue(now.startsWith("# the shop\n") && now.contains("DATABASE_URL: postgres://shop:${DB_POSTGRES_PASSWORD}@db:5432/shop"), now);
        assertTrue(now.contains("condition: service_healthy") && !now.contains("5432:5432"), now);
        assertEquals("TOKEN=a\nDB_POSTGRES_PASSWORD=lab-only\n", its.draft().env());
        its.ask(its.asked().base("orders"));
        assertTrue(its.draft().text(0).contains("@db:5432/orders"));
        assertEquals("shop_db-data", its.volume());
        its.ask(its.asked().folder("/srv/data/shop"));
        assertTrue(its.draft().text(0).contains("/srv/data/shop:/var/lib/postgresql") && !its.draft().text(0).contains("db-data"),
                its.draft().text(0));
        assertEquals("", its.volume());
        its.type(0, its.draft().text(0) + "# mine\n");
        assertEquals("/srv/data/shop", its.asked().folder());
    }

    @Test
    void anImageWithMoreInItIsStillAPostgres() throws Refused {
        NewStore its = store(Flavour.POSTGRES);
        its.ask(its.asked().version(Extra.VECTOR, "pg17"));
        assertTrue(its.draft().text(0).contains("pgvector/pgvector:pg17") && its.draft().text(0).contains(":/var/lib/postgresql/data"));
        its.type(0, its.draft().text(0).replace("pgvector/pgvector:pg17", "postgis/postgis:17-3.5"));
        assertEquals(Extra.PLACES, its.asked().extra());
    }
}
