package com.kubo.keys;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.kubo.connection.SavedSession;
import com.kubo.connection.SessionStore;
import com.kubo.connection.SshConfig;
import com.kubo.connection.ssh.SshTarget;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where agents are looked for, what their keys are called, and what is kept of the one that signs in. */
class KeyAgentsTest {

    private static final String PIPE = "\\\\.\\pipe\\";
    private static final KeyAgent AGENT = new KeyAgent("ssh-agent", "/run/agent");

    @TempDir
    Path temp;

    private static List<String> addresses(List<String> pipes, String given, List<String> named, boolean windows) {
        return KeyAgents.here(pipes, given, named, "Alex", windows).stream().map(one -> one.name() + " " + one.address()).toList();
    }

    @Test
    void onWindowsThePipesOfPageantAndOfOpenSsh() {
        List<String> pipes = List.of("lsass", "openssh-ssh-agent", "pageant.alex.5f0c", "pageant.sam.77aa", "pageant.alexandra.11");
        assertEquals(List.of("Pageant " + PIPE + "pageant.alex.5f0c", "ssh-agent " + PIPE + "openssh-ssh-agent"),
                addresses(pipes, null, List.of(), true), "the Pageant of somebody else is left alone");
        assertEquals(List.of("Pageant " + PIPE + "pageant.alex.5f0c"), addresses(List.of("pageant.alex.5f0c"), "/tmp/ssh-x/agent.1",
                List.of("//./pipe/pageant.alex.5f0c"), true), "a socket of Git cannot be opened, and the same pipe is one agent");
    }

    @Test
    void elsewhereTheSocketOfTheSessionAndThoseOfTheConfig() {
        assertEquals(List.of("ssh-agent /tmp/ssh-x/agent.1", "1Password /home/alex/.1password/agent.sock"),
                addresses(List.of(), "/tmp/ssh-x/agent.1", List.of("/home/alex/.1password/agent.sock", "/tmp/ssh-x/agent.1"), false));
        assertEquals(List.of(), addresses(List.of(), null, List.of(), false));
    }

    @Test
    void whereTheyAreWhenTheSessionDoesNotSay() {
        Path home = Path.of("home");
        List<Path> all = KeyAgents.places(home, "run");
        assertEquals(List.of(Path.of("run", "ssh-agent.socket"), Path.of("run", "openssh_agent"), Path.of("run", "gcr", "ssh"),
                Path.of("run", "keyring", "ssh")),
                all.subList(0, 4));
        assertTrue(all.contains(home.resolve(".1password").resolve("agent.sock")) && all.contains(home.resolve(".bitwarden-ssh-agent.sock")));
        assertEquals(all.subList(4, all.size()), KeyAgents.places(home, null), "the agent of the session is known: the others of it are left alone");
        assertEquals(List.of("GNOME Keyring", "GNOME Keyring", "ssh-agent", "1Password", "Bitwarden"),
                java.util.stream.Stream.of("/run/user/1000/gcr/ssh",
                "/run/user/1000/keyring/ssh", "/run/user/1000/openssh_agent", "/home/alex/.1password/agent.sock",
                "/home/alex/snap/bitwarden/current/.bitwarden-ssh-agent.sock").map(KeyAgents::nameOf).toList());
        assertTrue(AGENT.takesKeys());
        assertFalse(new KeyAgent("1Password", "/x").takesKeys());
    }

    @Test
    void theConfigNamesAgents() throws IOException {
        Path file = Files.writeString(temp.resolve("config"), String.join("\n", "Host shop", "  IdentityAgent \"" + PIPE + "pageant.alex.5f0c\"",
                "Host lab", "  IdentityAgent none", "Host *", "  IdentityAgent SSH_AUTH_SOCK", "  IdentityAgent ~/.agent.sock"));
        assertEquals(List.of(PIPE + "pageant.alex.5f0c", System.getProperty("user.home") + "/.agent.sock"), SshConfig.agents(file));
        List<SshConfig.Host> hosts = SshConfig.read(file);
        assertTrue(hosts.get(0).agent());
        assertFalse(hosts.get(1).agent());
    }

    /** The fingerprints and sizes ssh-keygen -l gives for these. */
    @Test
    void aKeyIsCalledAsSshKeygenCallsIt() {
        KeyAgent.Held key = new KeyAgent.Held(AGENT, Base64.getDecoder().decode(ED25519), "alex@workstation");
        assertEquals("ed25519", key.shortType());
        assertEquals(ED25519_PRINT, key.fingerprint());
        assertEquals("ssh-ed25519 " + ED25519 + " alex@workstation", key.publicLine());
        KeyAgent.Held certified = new KeyAgent.Held(AGENT, Base64.getDecoder().decode(CERTIFICATE), "");
        assertTrue(certified.certificate());
        assertEquals(ED25519_PRINT, certified.fingerprint(), "a certificate has the fingerprint of its key");
        assertTrue(certified.title().startsWith("SHA256:"));
        assertEquals("rsa 3072", new KeyAgent.Held(AGENT, Base64.getDecoder().decode(RSA), "").shortType());
        assertEquals("", new KeyAgent.Held(AGENT, new byte[]{0, 0, 0, 99, 1}, "").type());
    }

    @Test
    void theServerRemembersWhichKeySignedIn() throws IOException {
        KeyAgent.Held key = new KeyAgent.Held(AGENT, Base64.getDecoder().decode(ED25519), "alex@workstation");
        Path file = temp.resolve("sessions.json");
        SessionStore store = new SessionStore(file, new com.kubo.connection.NoSecrets(), Clock.systemUTC());
        SshTarget target = SshTarget.parse("deploy@203.0.113.10");
        store.remember(target, SavedSession.Auth.AGENT, SavedSession.agentKey(key), false, null);
        store.remember(target, SavedSession.Auth.AGENT, key.fingerprint() + " renamed", false, null);

        List<SavedSession> all = new SessionStore(file, new com.kubo.connection.NoSecrets(), Clock.systemUTC()).list();
        assertEquals(1, all.size(), "one key is one way in, whatever it is called");
        assertEquals(SavedSession.Auth.AGENT, all.get(0).auth());
        assertEquals(ED25519_PRINT, all.get(0).agentKey());
        assertEquals("alex@workstation", all.get(0).agentKeyName());
    }

    /** A Kubo older than agents knows two ways to sign in: one more would make it put the whole list aside. */
    @Test
    void anOlderKuboStillReadsTheList() throws IOException {
        SavedSession one = new SavedSession("1", "deploy", "203.0.113.10", 22, SavedSession.Auth.KEY, "agent:SHA256:abc alex", "", 1);
        assertEquals(SavedSession.Auth.AGENT, one.auth());
        assertEquals("SHA256:abc", one.agentKey());
        assertEquals("alex", one.agentKeyName());
    }

    private static final String ED25519 = "AAAAC3NzaC1lZDI1NTE5AAAAIBRUkELXLPWI1ccd8KL09lby2t9zYziJJoxtnKKboGpk";
    private static final String ED25519_PRINT = "SHA256:wxBsCwnR5gd/WRUYEQhrwknSsSbEUXfJnXjZhkEIjQk";
    private static final String CERTIFICATE = "AAAAIHNzaC1lZDI1NTE5LWNlcnQtdjAxQG9wZW5zc2guY29tAAAAIKuzPHxAlKc62lAJX2kIWLRyGA0NdIYQirzV2JkYJptKAAAAIBRUkELXLP"
            + "WI1ccd8KL09lby2t9zYziJJoxtnKKboGpkAAAAAAAAAAAAAAABAAAABGFsZXgAAAAKAAAABmRlcGxveQAAAAAAAAAA//////////8AAAAAAAAA"
            + "ggAAABVwZXJtaXQtWDExLWZvcndhcmRpbmcAAAAAAAAAF3Blcm1pdC1hZ2VudC1mb3J3YXJkaW5nAAAAAAAAABZwZXJtaXQtcG9ydC1mb3J3YX"
            + "JkaW5nAAAAAAAAAApwZXJtaXQtcHR5AAAAAAAAAA5wZXJtaXQtdXNlci1yYwAAAAAAAAAAAAAAMwAAAAtzc2gtZWQyNTUxOQAAACDXF5ExD3a+"
            + "Lkm2FPg0LEBtiuA4g52KQwSWO5DqPfzfwwAAAFMAAAALc3NoLWVkMjU1MTkAAABAfhh2YCP+aAHpFb6PdtCcM1HAm+Z6wR05IfEsGjLw4YC7/v"
            + "C8ZcqPTLYkeJbK81FIeNM7bz6jSrlGjQvwTNl5DQ==";
    private static final String RSA = "AAAAB3NzaC1yc2EAAAADAQABAAABgQCjUBiqGN6MURWQ329J97WMmiNBihFB3arOAX1BNbk63ilvFntccwa2Fgk5ZfvyU3ima4NRh+Tm5IOQE0"
            + "tWvjKTuKHp8lEWriZs4juQSaP3kHv2HgWskg732PI1xAG/iruZJbeUIbkOSQt99UUQ1+pVMMr4+Gf0aU3hAWEwMuS3xO0ypKoGwpCDlV5Wvgda"
            + "QA42D6ykhNyomyAEMgYgUCmJk28X/wDRtcN1Y/y2TaYEWYD26KfYsjozEBa/i0UhJ/mZS+fRSxEOQxqShaSruRkzm71hhNc3FSUE+Hd8GAOwNR"
            + "99Z0R0Zdy9j1ZZQjogELjU+KYTilk6naFqPQqmh90aMJmHwAJxsxxXO4Bs6T4NhYPz/MVd1q/lZbMi+KojTcdGMnGxcW1T37apwslLfevVMVcq"
            + "EK/LbxV4SFWDOOKRYSygZoqWTVNbO1jskPve/FewD8FfactqH4Gz1TBFyRwXKClOJjLRqghrx8t5hdcoCO997TBfTa2oaNtuePVmKV0=";
}
