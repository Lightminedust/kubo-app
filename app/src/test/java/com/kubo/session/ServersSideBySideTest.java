package com.kubo.session;

import com.kubo.connection.SavedSession;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.SshTarget;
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

    /** A connection that only knows where it leads. */
    private static ServerConnection to(String account, String host) {
        return (ServerConnection) java.lang.reflect.Proxy.newProxyInstance(ServerConnection.class.getClassLoader(), new Class<?>[]{
                ServerConnection.class}, (its, method, args) -> switch (method.getName()) {
                    case "target" -> new SshTarget(account, host, 22);
                    case "onState" -> (Runnable) () -> { };
                    case "equals" -> its == args[0];
                    case "hashCode" -> System.identityHashCode(its);
                    default -> method.getReturnType() == boolean.class ? (Object) Boolean.FALSE : null;
                });
    }

    @Test
    void oneSignedInToMeanwhileStandsBesideTheOthersWithNothingBetweenThem() {
        Servers.setOpener(opener);
        Server first = Servers.direct(to("deploy", "203.0.113.5"));
        Servers.saved(List.of(session("1", "deploy", "203.0.113.5", 22, 9, "shop"), session("2", "root", "203.0.113.9", 22, 7, "mail"),
                session("3", "nell", "203.0.113.9", 22, 5, "mail")));
        Server waiting = Servers.saved().get(0);
        List<Server> held = new ArrayList<>();

        Server mail = Servers.join(to("nell", "203.0.113.9"), held::add);
        assertSame(waiting, mail, "the saved one that waited is that server");
        assertEquals("nell", mail.saved().username());
        assertTrue(Servers.saved().isEmpty());
        assertEquals(List.of(mail), held);
        assertSame(mail, Servers.shown());
        assertTrue(first.open() && mail.open() && mail.via() == null && mail.link() == null);

        Server fresh = Servers.join(to("alex", "198.51.100.4"), held::add);
        assertEquals(List.of(first, mail, fresh), List.copyOf(Servers.all()));
        Server root = Servers.join(to("root", "198.51.100.4"), held::add);
        assertTrue(root != fresh && root.open() && fresh.open(), "another account is a server of its own");
        assertTrue(asked.isEmpty(), "none of them is opened a second time");

        Servers.closed(root);
        assertTrue(!Servers.all().contains(root) && fresh.open());
    }
}
