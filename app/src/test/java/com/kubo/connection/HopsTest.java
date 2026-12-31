package com.kubo.connection;

import com.kubo.connection.Hops.Between;
import com.kubo.connection.SavedSession.Auth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Who a connection goes through, and what signs in to each. */
class HopsTest {

    @TempDir
    Path temp;

    private static SavedSession saved(String user, String host, int port, String name, String jump) {
        return new SavedSession(name + user, user, host, port, Auth.PASSWORD, null, "", 1, jump, name);
    }

    private static List<String> places(List<Between> all) {
        return all.stream().map(one -> Hops.address(one.target())).toList();
    }

    private final SavedSession gate = saved("jump", "203.0.113.5", 2222, "gate-01", "");
    private final SavedSession inner = saved("deploy", "10.0.0.2", 22, "inner-01", "jump@203.0.113.5:2222");

    @Test
    void aServerIsNamedByItsAddressByItsNameOrByItsHost() {
        for (String said : List.of("jump@203.0.113.5:2222", "gate-01", "GATE-01", "203.0.113.5:2222")) {
            List<Between> all = Hops.read(said, "deploy", List.of(gate, inner), List.of());
            assertEquals(List.of("jump@203.0.113.5:2222"), places(all), said);
            assertSame(gate, all.get(0).by(), said + ": signed in to as when it is opened by itself");
            assertEquals("gate-01", all.get(0).title());
        }
    }

    @Test
    void oneThatIsNotSavedTakesWhatSignsInToTheServer() {
        Between one = Hops.read("bastion.example.com", "deploy", List.of(gate), List.of()).get(0);
        assertEquals("deploy@bastion.example.com", Hops.address(one.target()));
        assertNull(one.by());
        assertFalse(one.saved());
        assertEquals(Reach.Asks.NOTHING, one.asks());
        // The same machine with another account is another access.
        assertNull(Hops.read("root@203.0.113.5:2222", "deploy", List.of(gate), List.of()).get(0).by());
    }

    @Test
    void theFirstOneIsReachedTheWayItIsByItself() {
        assertEquals(List.of("jump@203.0.113.5:2222", "deploy@10.0.0.2"), places(Hops.read("inner-01", "deploy", List.of(gate, inner), List.of())));
        assertEquals(List.of("jump@203.0.113.5:2222", "deploy@10.0.0.2"),
                places(Hops.read("gate-01, inner-01", "deploy", List.of(gate, inner), List.of())), "already there: it is not gone through twice");
    }

    @Test
    void twoThatGoThroughEachOtherAreGoneThroughOnce() {
        SavedSession a = saved("a", "a", 22, "a", "b@b");
        SavedSession b = saved("b", "b", 22, "b", "a@a");
        assertEquals(List.of("b@b", "a@a"), places(Hops.read("a", "x", List.of(a, b), List.of())));
        SavedSession self = saved("s", "s", 22, "s", "s@s");
        assertEquals(List.of("s@s"), places(Hops.read("s", "x", List.of(self), List.of())));
    }

    @Test
    void whatTheConfigFileSaysOfOneSignsInToIt() throws Exception {
        Path key = Files.writeString(temp.resolve("gate_key"), "x");
        SshConfig.Host host = new SshConfig.Host("gate", "gate.example.com", "jump", 2200, key.toString(), "", "");
        SshConfig.Host bare = new SshConfig.Host("bare", "bare.example.com", "jump", 22, temp.resolve("gone").toString(), "", "");
        SshConfig.Host agent = new SshConfig.Host("held", "held.example.com", "jump", 22, "", "", "", true, "", "");
        List<SshConfig.Host> config = List.of(host, bare, agent);
        for (String said : List.of("gate", "jump@gate", "jump@gate.example.com:2200")) {
            Between one = Hops.read(said, "deploy", List.of(), config).get(0);
            assertEquals("jump@gate.example.com:2200", Hops.address(one.target()), said);
            assertEquals(Auth.KEY, one.by().auth(), said);
            assertEquals(key.toString(), one.by().keyFile());
            assertFalse(one.saved());
        }
        assertEquals("alex@gate.example.com:2200", Hops.address(Hops.read("alex@gate", "deploy", List.of(), config).get(0).target()));
        assertNull(Hops.read("bare", "deploy", List.of(), config).get(0).by(), "its key is not there: ssh would go on without it");
        assertEquals(Auth.AGENT, Hops.read("held", "deploy", List.of(), config).get(0).by().auth());
    }

    @Test
    void whatCannotBeReadIsSaidAndNotGuessed() {
        for (String said : List.of("a,", ",a", "a,,b", "not an address", "a@b:port")) {
            assertThrows(IllegalArgumentException.class, () -> Hops.read(said, "deploy", List.of(), List.of()), said);
        }
        assertEquals(List.of(), Hops.read("  ", "deploy", List.of(), List.of()));
    }

    @Test
    void theyAreKeptByAddressAndReadBack() {
        List<Between> all = Hops.read("gate-01,inner-01,root@[2001:db8::7]:2200", "deploy", List.of(gate, inner), List.of());
        String kept = Hops.text(all.stream().map(Between::target).toList());
        assertEquals("jump@203.0.113.5:2222,deploy@10.0.0.2,root@[2001:db8::7]:2200", kept);
        assertEquals(all.stream().map(Between::target).toList(), Hops.targets(kept, "x"));
        assertEquals("[2001:db8::7]:2200", Hops.address(Hops.targets(kept, "x").get(2)).substring(5));
        SavedSession session = saved("alex", "10.0.0.9", 22, "db-01", kept);
        assertEquals("203.0.113.5", session.hops().get(0).host(), "the one this computer connects to");
        assertEquals("2001:db8::7", session.through().host(), "the one it is reached from");
    }

    @Test
    void theSameKeyIsOpenedOnce() {
        SavedSession key = Hops.access(gate.target(), Auth.KEY, temp.resolve("k").toString());
        assertTrue(Hops.shares(key, Auth.KEY, temp.resolve("x/../k").toString()));
        assertFalse(Hops.shares(key, Auth.KEY, temp.resolve("other").toString()));
        assertFalse(Hops.shares(key, Auth.PASSWORD, ""));
        assertFalse(Hops.shares(gate, Auth.PASSWORD, ""), "two passwords are never taken for the same");
        assertFalse(Hops.shares(null, Auth.KEY, "k"));
    }
}
