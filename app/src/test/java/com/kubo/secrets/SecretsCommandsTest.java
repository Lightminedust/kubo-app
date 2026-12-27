package com.kubo.secrets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is sent about a key, and how what comes back is understood. */
class SecretsCommandsTest {

    @Test
    void readsWhereAKeyGoes() {
        assertEquals(new SecretsCommands.Place("git", "github.com", 0), SecretsCommands.Place.read("github.com"));
        assertEquals(new SecretsCommands.Place("deploy", "backup.example.net", 2222), SecretsCommands.Place.read(" deploy@backup.example.net:2222 "));
        assertEquals(new SecretsCommands.Place("", "backup", 0), SecretsCommands.Place.read("backup"));
        for (String wrong : List.of("", "-oProxyCommand=x", "a b", "deploy@", "@host", "host:0", "host:99999", "host:ssh", "a;b", "host\nHost x")) {
            assertNull(SecretsCommands.Place.read(wrong), wrong);
        }
    }

    @Test
    void refusesNamesThatAreNotOneFile() {
        assertTrue(SecretsCommands.named("github_ed25519"));
        for (String wrong : List.of("", "../id", "a/b", "-f", ".hidden", "config", "authorized_keys", "id.pub", "a b", "$(x)")) {
            assertFalse(SecretsCommands.named(wrong), wrong);
        }
        assertThrows(IllegalArgumentException.class, () -> SecretsCommands.make("../id", "", false, null));
        assertThrows(IllegalArgumentException.class, () -> SecretsCommands.attempt("/k", "-oProxyCommand=x"));
        assertThrows(IllegalArgumentException.class, () -> SecretsCommands.restore("/k", "644; id"));
    }

    @Test
    @DisplayName("Paths are quoted, and several files are shut in one go")
    void quotesPaths() {
        String sent = SecretsCommands.restrict(List.of("/srv/a b/.env", "/home/it's"));
        assertTrue(sent.startsWith("chmod go-rwx -- "), sent);
        assertTrue(sent.contains("'/srv/a b/.env'"), sent);
        assertFalse(sent.contains(" /home/it's"), sent);
    }

    @Test
    @DisplayName("A passphrase is never in the command, and the ssh config gets the place only when there is one")
    void makesAKey() {
        String plain = SecretsCommands.make("id_ed25519", "deploy@shop\nx", false, null);
        assertTrue(plain.contains("-N ''"), plain);
        assertFalse(plain.contains("IdentityFile"), plain);
        assertFalse(plain.contains("\nx"), plain);
        String locked = SecretsCommands.make("backup", "c", true, SecretsCommands.Place.read("deploy@backup.example.net:2222"));
        assertFalse(locked.contains("-N "), locked);
        assertTrue(locked.contains("SSH_ASKPASS_REQUIRE=force"), locked);
        assertTrue(locked.contains("Host backup.example.net\n    User deploy\n    Port 2222\n    IdentityFile ~/.ssh/backup"), locked);
        assertFalse(locked.contains("known_hosts"), "only the key of github is known beforehand");
        assertTrue(SecretsCommands.make("hub", "c", false, SecretsCommands.Place.read("github.com")).contains("known_hosts"));
    }

    @Test
    @DisplayName("What a place says is told apart: open, refused, unknown, not used, no answer")
    void understandsWhatWasSaid() {
        SecretsService.Tried hub = SecretsService.said(1,
                "Hi acme-deploy! You've successfully authenticated, but GitHub does not provide shell access.");
        assertEquals(SecretsService.Said.OPENS, hub.said());
        assertEquals("acme-deploy", hub.who());
        assertEquals("lea", SecretsService.said(0, "Welcome to GitLab, @lea!").who());
        assertEquals(SecretsService.Said.OPENS, SecretsService.said(0, "").said());
        assertEquals(SecretsService.Said.REFUSED, SecretsService.said(255, "git@github.com: Permission denied (publickey).").said());
        assertEquals(SecretsService.Said.UNKNOWN_HOST, SecretsService.said(255, "Host key verification failed.").said());
        assertEquals(SecretsService.Said.TOO_OPEN, SecretsService.said(255,
                "@ WARNING: UNPROTECTED PRIVATE KEY FILE! @\nLoad key: bad permissions\nlea@h: Permission denied (publickey).").said());
        SecretsService.Tried silent = SecretsService.said(255, "ssh: connect to host backup port 22: Connection timed out");
        assertEquals(SecretsService.Said.UNREACHED, silent.said());
        assertTrue(silent.words().contains("timed out"));
    }
}
