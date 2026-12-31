package com.kubo.connection;

import com.kubo.connection.ConfigImport.State;
import com.kubo.connection.SavedSession.Auth;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ConfigImportTest {

    private static final ConfigImport.Opener PASSWORD = new ConfigImport.Opener(Auth.PASSWORD, "");

    private static SavedSession saved(String id, String user, String host, String jump, String name, String alias) {
        return new SavedSession(id, user, host, 22, Auth.PASSWORD, "", "sealed", 7, jump, name, "card", alias);
    }

    private static ConfigImport of(String text, SavedSession... saved) throws Exception {
        Path home = Path.of(System.getProperty("java.io.tmpdir"));
        return ConfigImport.of(new SshConfig.Reading(home, SshConfig.parseForTest(text, "nell", home.toString()), List.of(), List.of(),
                SshConfig.Problem.NONE), List.of(saved));
    }

    private static List<State> states(ConfigImport its) {
        return its.lines().stream().map(ConfigImport.Line::state).toList();
    }

    @Test
    void whatIsSavedIsToldFromWhatIsNew() throws Exception {
        SavedSession same = saved("1", "deploy", "10.0.0.1", "", "srv-83a1", "web");
        SavedSession named = saved("2", "deploy", "10.0.0.2", "", "srv-1f00", "");
        SavedSession moved = saved("3", "deploy", "10.0.0.33", "", "srv-77", "db");
        ConfigImport its = of("""
                Host web
                    HostName 10.0.0.1
                Host cache
                    HostName 10.0.0.2
                Host db
                    HostName 10.0.0.3
                Host new
                    HostName 10.0.0.4
                Host github.com
                    User git
                Host cloud
                    HostName i-0abc
                    ProxyCommand aws ssm start-session --target %h
                Host *
                    User deploy
                """, same, named, moved);
        assertEquals(List.of(State.THERE, State.OTHERWISE, State.MOVED, State.NEW, State.CODE, State.COMMAND), states(its));
        assertEquals(List.of(false, false, true, true, false, false), its.lines().stream().map(ConfigImport.Line::first).toList(),
                "a saved server keeps its name until it is asked");
        List<SavedSession> all = its.sessions(List.of(0, 1, 2, 3, 4, 5), PASSWORD);
        assertEquals(List.of("cache", "db", "new"), all.stream().map(SavedSession::title).toList());
        assertEquals("2", all.get(0).id());
        assertEquals("srv-1f00", all.get(0).name(), "what the server calls itself stays known");
        assertEquals("sealed", all.get(0).protectedSecret());
        assertEquals("3 10.0.0.3", all.get(1).id() + " " + all.get(1).host());
        assertEquals("", all.get(1).name() + all.get(1).card(), "that was of the machine it was");
        assertEquals(0, all.get(2).lastUsedMillis());
    }

    @Test
    void thoseInBetweenComeWithTheOnesBehindThem(@TempDir Path temp) throws Exception {
        Path key = Files.writeString(temp.resolve("gate.pem"), "a key");
        ConfigImport its = of("""
                Host inner
                    HostName 10.0.0.12
                    ProxyJump second
                Host second
                    HostName 10.0.0.2
                    ProxyJump gate
                Host gate
                    HostName 203.0.113.5
                Host old
                    HostName 10.0.0.13
                    ProxyCommand ssh -i "%s" -W %%h:%%p ubuntu@bastion.example.com
                """.formatted(key.toString().replace('\\', '/')));
        assertEquals(List.of(1, 2, -1, 4, -1), its.lines().stream().map(ConfigImport.Line::under).toList());
        assertEquals(Set.of(0, 1, 2), its.with(0));
        assertEquals(Set.of(0, 1, 2), its.without(2), "nothing leads to them any more");
        assertEquals(Set.of(0), its.without(0));
        ConfigImport.Line bastion = its.lines().get(4);
        assertEquals("ubuntu@bastion.example.com:22", bastion.host().target().toString());
        assertEquals(false, bastion.named());
        List<SavedSession> all = its.sessions(its.with(3), PASSWORD);
        assertEquals(List.of("old", "bastion.example.com"), all.stream().map(SavedSession::title).toList());
        assertEquals("ubuntu@bastion.example.com", all.get(0).jump());
        assertEquals(key, Path.of(all.get(1).keyFile()), "the key of that line is the bastion's");
        assertEquals(Auth.PASSWORD, all.get(0).auth());
        assertEquals("nell@203.0.113.5,nell@10.0.0.2", its.sessions(List.of(0), PASSWORD).get(0).jump());
    }

    @Test
    void theFileSaysWhatSignsInAndTheRestIsAsked() throws Exception {
        ConfigImport its = of("""
                Host one
                    HostName 10.0.0.1
                    IdentityFile ~/.ssh/not-here
                Host two
                    HostName 10.0.0.2
                """);
        assertEquals(List.of(false, true), its.lines().stream().map(ConfigImport.Line::open).toList());
        List<SavedSession> all = its.sessions(List.of(0, 1), new ConfigImport.Opener(Auth.AGENT, ""));
        assertEquals(Auth.KEY, all.get(0).auth(), "a missing key is said, not replaced");
        assertEquals(Auth.AGENT, all.get(1).auth());
    }

    @Test
    void aServerBehindAnotherThanBeforeIsSaid() throws Exception {
        String text = "Host db\n  HostName 10.0.0.3\n  User deploy\n  ProxyJump lea@gate.example.com\n";
        assertEquals(State.OTHERWISE, of(text, saved("1", "deploy", "10.0.0.3", "", "", "db")).lines().get(0).state());
        assertEquals(State.THERE, of(text, saved("1", "deploy", "10.0.0.3", "lea@gate.example.com:22", "", "db")).lines().get(0).state());
        SavedSession gate = saved("2", "lea", "gate.example.com", "", "gate", "");
        ConfigImport its = of(text, gate);
        assertSame(gate, its.lines().get(1).was());
        assertEquals(State.THERE, its.lines().get(1).state(), "the file gives it no name: nothing to change");
        assertEquals(Set.of(0), its.with(0));
        assertNull(its.lines().get(0).was());
    }
}
