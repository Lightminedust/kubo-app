package com.kubo.secrets;

import com.kubo.model.secrets.Secrets;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where keys, tokens and certificates live, read from what the scan prints and never from the secrets. */
class SecretsTest {

    private static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    private static final String SCANNED = String.join("\n",
            "ME\troot",
            "HOME\talex\t/home/alex\topen",
            "HOME\tsam\t/home/sam\tclosed",
            "SSHKEY\talex\t/home/alex/.ssh/deploy_key\t600:alex\tOPENSSH PRIVATE KEY\tyes\t256 SHA256:Dc (ED25519)",
            "SSHKEY\talex\t/home/alex/.ssh/id_ed25519\t644:alex\tOPENSSH PRIVATE KEY\tnone\t256 SHA256:gO (ED25519)",
            "AUTHORIZED\talex\t/home/alex/.ssh/authorized_keys\t600:alex\t3",
            "SSHROUTE\talex\t/home/alex/.ssh/config\tgithub.com\t~/.ssh/deploy_key\tgithub.com",
            "GITCONF\talex\t/home/alex/.gitconfig\tuser.name\tAlex",
            "GITCONF\talex\t/home/alex/.gitconfig\tuser.email\talex@example.com",
            "GITCONF\talex\t/home/alex/.gitconfig\tuser.signingkey\t~/.ssh/id_ed25519.pub",
            "GITCONF\talex\t/home/alex/.gitconfig\tgpg.format\tssh",
            "GITCONF\talex\t/home/alex/.gitconfig\tcommit.gpgsign\ttrue",
            "GITCONF\talex\t/home/alex/.gitconfig\tcredential.helper\tstore",
            "CREDENTIAL\talex\t/home/alex/.git-credentials\t600:alex\tgithub.com\talex\tghp",
            "GHLOGIN\talex\t/home/alex/.config/gh/hosts.yml\t600:alex\tgithub.com\talex\tkeyring\thttps",
            "SHELLVAR\talex\t/home/alex/.bashrc\t644:alex\t1\tGITHUB_TOKEN",
            "REMOTE\talex\t/srv/shop\t644:alex\tgithub.com\talex\tgithub_pat",
            "DOTENV\twww-data\t/srv/shop/.env\t644:www-data\t2",
            "DOTENV\twww-data\t/srv/blog/.env\t640:www-data\t0",
            "HOSTKEY\troot\t/etc/ssh/ssh_host_dsa_key\t600:root\t1024 SHA256:x root@host (DSA)",
            "TLS\troot\t/etc/letsencrypt/live/shop.example.com/\tshop.example.com\tDec 20 10:00:00 2026 GMT\t"
                    + "shop.example.com www.shop.example.com \t600:root",
            "CLOSED\troot\t/etc/letsencrypt/archive",
            "SOMETHING\tnew");

    @Test
    @DisplayName("Each kind is read, judged by how it is kept, and tied to what it opens")
    void readsWhatTheScanPrinted() {
        Secrets read = Secrets.parse(SCANNED, NOW);
        assertEquals("root", read.me());
        Secrets.Secret open = find(read, "id_ed25519");
        assertEquals(Secrets.Tone.BAD, open.tone());
        assertEquals(List.of("others can read it", "no passphrase"), open.flags());
        Secrets.Secret deploy = find(read, "deploy_key");
        assertEquals(Secrets.Tone.OK, deploy.tone());
        assertEquals("github.com", deploy.opens());
        assertTrue(deploy.github());

        Secrets.Secret remote = read.secrets().stream().filter(s -> s.kind() == Secrets.Kind.REMOTE).findFirst()
                .orElseThrow();
        assertEquals(Secrets.Tone.BAD, remote.tone());
        assertEquals("github fine-grained token", remote.facts().get("token"));

        Secrets.Secret login = find(read, "gh alex");
        assertEquals(Secrets.Tone.OK, login.tone());
        assertEquals(Secrets.Tone.WARN, find(read, ".git-credentials").tone());
        assertEquals(Secrets.Tone.BAD, find(read, "GITHUB_TOKEN").tone());
        assertEquals("github.com", find(read, "GITHUB_TOKEN").opens());
        assertEquals(List.of("everyone can read it"), find(read, "shop/.env").flags());
        assertTrue(read.secrets().stream().noneMatch(s -> s.path().equals("/srv/blog/.env")));
        assertEquals(List.of("dsa, refused by openssh"), find(read, "ssh_host_dsa_key").flags());

        Secrets.Secret certificate = read.secrets().stream().filter(s -> s.kind() == Secrets.Kind.CERTIFICATE)
                .findFirst().orElseThrow();
        assertEquals(Secrets.Tone.WARN, certificate.tone());
        assertEquals("12", certificate.facts().get("days left"));

        Secrets.Identity alex = read.identities().get(0);
        assertTrue(alex.signs());
        assertEquals("ssh", alex.format());
        assertEquals("~/.ssh/id_ed25519.pub", alex.signingKey());
        assertEquals("store", alex.helper());
        assertEquals(List.of("/home/sam", "/etc/letsencrypt/archive"), read.closed());
        assertEquals(Secrets.Tone.BAD, read.secrets().get(0).tone());
    }

    @Test
    @DisplayName("The scan itself finds each kind and never prints a secret")
    void scanNeverPrintsASecret(@TempDir Path home) throws Exception {
        Assumptions.assumeFalse(System.getProperty("os.name").startsWith("Windows"), "needs a POSIX shell");
        Files.createDirectories(home.resolve(".config/gh"));
        Files.createDirectories(home.resolve("repo/.git"));
        Files.writeString(home.resolve(".git-credentials"), "https://alex:ghp_SECRETONE1234@github.com\n");
        Files.writeString(home.resolve(".config/gh/hosts.yml"),
                "github.com:\n    oauth_token: gho_SECRETTWO\n    git_protocol: https\n    user: alex\n");
        Files.writeString(home.resolve(".bashrc"), "export GITHUB_TOKEN=ghp_SECRETTHREE\n");
        Path list = home.resolve("homes");
        Files.writeString(list, "alex:" + home + "\n");
        String script = new String(SecretsService.class.getResourceAsStream("scan.sh").readAllBytes(),
                StandardCharsets.UTF_8);
        Process process = new ProcessBuilder("sh", "-c", script, "sh", list.toString()).redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(process.waitFor(60, TimeUnit.SECONDS));
        assertFalse(output.contains("SECRET"), output);
        Secrets read = Secrets.parse(output, NOW);
        assertEquals("github classic token", find(read, ".git-credentials").facts().get("token"));
        assertEquals("github oauth token", find(read, "gh alex").facts().get("token"));
        assertEquals("1", find(read, "GITHUB_TOKEN").facts().get("line"));
    }

    @Test
    @DisplayName("Who may read a file is told by who is really in its group, and a group with nobody else shares nothing")
    void readsWhoIsInTheGroup() {
        Secrets read = Secrets.parse(String.join("\n", "ME\troot", "GROUP\tweb\tnginx deploy", "GROUP\tdeploy\tdeploy",
                "DOTENV\twww-data\t/srv/shop/.env\t640:www-data:web:1764000000\t2",
                "DOTENV\tdeploy\t/srv/blog/.env\t640:deploy:deploy:1764000000\t2",
                "REMOTE\tdeploy\t/srv/api\t640:deploy:deploy:1764000000\tgithub.com\ttoken\tghp",
                "DOTENV\tdeploy\t/srv/open/.env\t644:deploy:deploy:1764000000\t2"), NOW);
        Secrets.Secret shop = find(read, "shop/.env");
        assertEquals(Secrets.Tone.WARN, shop.tone());
        assertEquals(Secrets.Reach.GROUP, shop.lying().reach());
        assertEquals(List.of("nginx", "deploy"), shop.lying().with());
        assertEquals(Instant.ofEpochSecond(1764000000L), shop.lying().written());
        assertEquals(Secrets.Tone.OK, find(read, "blog/.env").tone());
        assertEquals(Secrets.Reach.OWNER, find(read, "blog/.env").lying().reach());
        assertEquals(List.of(), find(read, "blog/.env").flags());
        assertEquals(Secrets.Tone.BAD, find(read, "open/.env").tone());
        assertEquals(Secrets.Tone.BAD, find(read, "api").tone());
        assertEquals("/srv/api/.git/config", find(read, "api").file());
    }

    @Test
    @DisplayName("A key that opens this same server says which account, beside where its ssh config sends it")
    void readsWhatOpensThisServer() {
        Secrets read = Secrets.parse(String.join("\n", "ME\troot", "HOME\tdeploy\t/home/deploy\topen",
                "SSHKEY\tdeploy\t/home/deploy/.ssh/backup\t600:deploy:deploy:1764000000\tOPENSSH PRIVATE KEY\tnone\t256 SHA256:Ab b@h (ED25519)",
                "SSHROUTE\tdeploy\t/home/deploy/.ssh/config\tstore\t~/.ssh/backup\tbackup.example.net",
                "SSHROUTE\tdeploy\t/home/deploy/.ssh/config\tcold\t~/.ssh/backup\tcold.example.net",
                "LETIN\tlea\tSHA256:Ab\tED25519\tbackup of lea", "LETIN\troot\tSHA256:Zz\tED25519\tno comment"), NOW);
        Secrets.Secret key = find(read, "backup");
        assertEquals(List.of("backup.example.net", "cold.example.net", "ssh as lea"), key.places());
        assertEquals("store, cold", key.facts().get("ssh name"));
        assertEquals(new Secrets.LetIn("lea", "SHA256:Ab", "ed25519", "backup of lea"), read.letIn().get(0));
        assertEquals("", read.letIn().get(1).name());
    }

    private static Secrets.Secret find(Secrets read, String name) {
        return read.secrets().stream().filter(secret -> secret.name().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no " + name + " in " + read.secrets()));
    }
}
