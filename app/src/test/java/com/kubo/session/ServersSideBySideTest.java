package com.kubo.session;

import com.kubo.connection.SavedSession;
import com.kubo.links.Access;
import com.kubo.links.Link;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Several servers connected to from this computer in one session, and the saved ones waiting beside it. */
class ServersSideBySideTest {

    private final List<Server> asked = new ArrayList<>();
    private final Servers.Opener opener = new Servers.Opener() {
        @Override
        public void open(Server server) {
            asked.add(server);
        }

        @Override
        public void close(Server server) {
            Servers.closed(server);
        }
    };

    @AfterEach
    void forget() {
        Servers.setOpener(null);
        Servers.clear();
    }

    private static SavedSession session(String id, String account, String host, int port, long used, String name) {
        return new SavedSession(id, account, host, port, SavedSession.Auth.PASSWORD, "", "", used, "", name);
    }

    @Test
    void aServerSavedUnderTwoAccountsIsOneServer() {
        Servers.forPreview("web-01");
        Servers.saved(List.of(session("1", "deploy", "203.0.113.5", 22, 9, "shop"),
                session("2", "root", "203.0.113.5", 22, 5, "shop"), session("3", "deploy", "203.0.113.5", 2222, 1, "")));

        assertEquals(2, Servers.saved().size());
        Server shop = Servers.saved().get(0);
        assertEquals("shop", shop.name());
        assertEquals("deploy", shop.saved().username());
        assertEquals(2, shop.accounts().size());
        // Never reached: only its address is known.
        assertEquals("203.0.113.5", Servers.saved().get(1).name());

        shop.use(shop.accounts().get(1));
        assertEquals("root", shop.saved().username());
    }

    @Test
    void theListReadAgainKeepsTheSameServers() {
        Servers.forPreview("web-01");
        Servers.saved(List.of(session("1", "deploy", "203.0.113.5", 22, 9, "")));
        Server before = Servers.saved().get(0);

        Servers.saved(List.of(session("1", "deploy", "203.0.113.5", 22, 9, "shop"),
                session("2", "deploy", "203.0.113.6", 22, 3, "")));

        assertSame(before, Servers.saved().get(0));
        assertEquals("shop", before.name());
        assertEquals(2, Servers.saved().size());
    }

    @Test
    void aSavedServerJoinsTheSessionWhenItIsOpened() {
        Servers.forPreview("web-01");
        Servers.setOpener(opener);
        Servers.saved(List.of(session("1", "deploy", "203.0.113.5", 22, 9, "shop")));
        Server shop = Servers.saved().get(0);

        Servers.show(shop);

        assertEquals(List.of(shop), asked);
        assertEquals(Server.State.OPENING, shop.state());
        assertTrue(Servers.all().contains(shop));
        assertTrue(Servers.saved().isEmpty());

        // The user gave up on the card that asked: back to waiting, with no complaint.
        Servers.letGo(shop);
        assertEquals(Server.State.KNOWN, shop.state());
        assertFalse(Servers.all().contains(shop));
        assertEquals(List.of(shop), List.copyOf(Servers.saved()));
    }

    @Test
    void oneThatCannotBeReachedStaysToldInTheSession() {
        Servers.forPreview("web-01");
        Servers.setOpener(opener);
        Servers.saved(List.of(session("1", "deploy", "203.0.113.5", 22, 9, "shop")));
        Server shop = Servers.saved().get(0);
        Servers.show(shop);

        Servers.failed(shop, "no answer", Server.Met.SILENCE);
        assertEquals("no answer", shop.problem());
        assertEquals(Server.Met.SILENCE, shop.met());
        assertTrue(Servers.all().contains(shop));

        // Asked again, it is tried again.
        Servers.show(shop);
        assertEquals(2, asked.size());
    }

    @Test
    void theLastServerConnectedToFromHereEndsTheSession() {
        Server web = Servers.forPreview("web-01");
        Servers.known(web, new Link("db-01", "/home/deploy/.kubo/links/db-01", "deploy", "db-01", 22, "kubo-web-01",
                Access.READ, List.of(), Instant.EPOCH, "", "600", "", List.of(), true));

        Servers.closed(web);

        assertTrue(Servers.all().isEmpty());
        assertFalse(Servers.goesOn());
    }
}
