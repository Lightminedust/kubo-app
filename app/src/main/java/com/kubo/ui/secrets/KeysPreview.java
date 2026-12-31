package com.kubo.ui.secrets;

import com.kubo.model.secrets.Secrets;
import com.kubo.ui.look.Scenery;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/** Offline renders of the keys screen, with what a scan of a made up server printed. */
public final class KeysPreview {

    /** What the scan printed on a made up server: names, places and modes, never a secret. */
    public static final String SCANNED = String.join("\n",
            "ME\tdeploy",
            "HOME\tdeploy\t/home/deploy\topen",
            "GROUP\tweb\tnginx deploy",
            "GROUP\tdeploy\tdeploy lea",
            "LETIN\tdeploy\tSHA256:Lm2c7Hx0bQ\trsa\tdeploy@shop",
            "LETIN\tdeploy\tSHA256:k2Pw0aZx91\ted25519\tnell@workstation",
            "LETIN\tdeploy\tSHA256:Yt77qLm3sB\ted25519\tlea@laptop",
            "HOME\tnadia\t/home/nadia\tclosed",
            "SSHKEY\tdeploy\t/home/deploy/.ssh/github_deploy\t600:deploy:deploy:1752000000\tOPENSSH PRIVATE KEY\tyes"
                    + "\t256 SHA256:Dc4q9mE0aLx2 deploy@shop (ED25519)",
            "SSHKEY\tdeploy\t/home/deploy/.ssh/id_ed25519\t644:deploy:deploy:1719000000\tOPENSSH PRIVATE KEY\tnone"
                    + "\t256 SHA256:gO81kPzQe3Rw deploy@shop (ED25519)",
            "SSHKEY\tdeploy\t/home/deploy/.ssh/backup_rsa\t600:deploy:deploy:1610000000\tRSA PRIVATE KEY\tnone"
                    + "\t2048 SHA256:Lm2c7Hx0bQ deploy@shop (RSA)",
            "AUTHORIZED\tdeploy\t/home/deploy/.ssh/authorized_keys\t600:deploy\t3",
            "SSHROUTE\tdeploy\t/home/deploy/.ssh/config\tgithub.com\t~/.ssh/github_deploy\tgithub.com",
            "SSHROUTE\tdeploy\t/home/deploy/.ssh/config\tbackup\t~/.ssh/backup_rsa\tbackup.example.net",
            "GITCONF\tdeploy\t/home/deploy/.gitconfig\tuser.name\tDeploy Bot",
            "GITCONF\tdeploy\t/home/deploy/.gitconfig\tuser.email\tdeploy@example.com",
            "GITCONF\tdeploy\t/home/deploy/.gitconfig\tuser.signingkey\t~/.ssh/id_ed25519.pub",
            "GITCONF\tdeploy\t/home/deploy/.gitconfig\tgpg.format\tssh",
            "GITCONF\tdeploy\t/home/deploy/.gitconfig\tcommit.gpgsign\ttrue",
            "GITCONF\tdeploy\t/home/deploy/.gitconfig\tcredential.helper\tstore",
            "CREDENTIAL\tdeploy\t/home/deploy/.git-credentials\t600:deploy\tgithub.com\tdeploy\tghp",
            "GHLOGIN\tdeploy\t/home/deploy/.config/gh/hosts.yml\t600:deploy\tgithub.com\tacme-deploy\tkeyring"
                    + "\thttps",
            "SHELLVAR\tdeploy\t/home/deploy/.bashrc\t644:deploy\t1\tGITHUB_TOKEN",
            "REMOTE\tdeploy\t/srv/shop-api\t644:deploy:deploy:1760000000\tgithub.com\tacme\tgithub_pat",
            "DOCKER\tdeploy\t/home/deploy/.docker/config.json\t600:deploy\tghcr.io",
            "DOTENV\twww-data\t/srv/shop-api/.env\t644:www-data:www-data:1764000000\t3",
            "DOTENV\twww-data\t/srv/blog/.env\t640:www-data:web:1764000000\t1",
            "HOSTKEY\troot\t/etc/ssh/ssh_host_ed25519_key\t600:root\t256 SHA256:H0st root@shop (ED25519)",
            "TLS\troot\t/etc/letsencrypt/live/shop.example.com/\tshop.example.com\tDec 20 10:00:00 2026 GMT\t"
                    + "shop.example.com www.shop.example.com \t600:root",
            "CLOSED\tnadia\t/home/nadia",
            "CLOSED\troot\t/root");

    static final Instant NOW = Instant.parse("2026-12-07T12:00:00Z");

    private KeysPreview() {
    }

    public static Secrets sample() {
        return Secrets.parse(SCANNED, NOW);
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                if (!"en".equals(System.getenv("KUBO_PREVIEW_LANG"))) {
                    com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
                }
                snap(output, "keys", scope(sample(), ""), 1365, 732);
                snap(output, "keys-key", scope(sample(), "id_ed25519"), 1365, 732);
                snap(output, "keys-backup", scope(sample(), "backup_rsa"), 1365, 732);
                snap(output, "keys-token", scope(sample(), "shop-api"), 1365, 732);
                snap(output, "keys-certificate", scope(sample(), "shop.example.com"), 1365, 732);
                snap(output, "keys-small", scope(sample(), "github_deploy"), 1100, 640);
                snap(output, "keys-none", scope(Secrets.parse("ME\tdeploy\nHOME\tdeploy\t/home/deploy\topen", NOW), ""), 1365, 732);
                snap(output, "keys-many", scope(many(), ""), 1365, 732);
                KeysScope at = scope(sample(), "");
                at.board().find("github.com");
                snap(output, "keys-place", at, 1365, 732);
                KeysScope making = scope(sample(), "");
                making.board().make();
                snap(output, "keys-new", making, 1365, 732);
                KeysScope made = scope(sample(), "");
                NewKeySheet card = new NewKeySheet(java.util.List.of("deploy", "root"), "deploy", "production", sample(), () -> { });
                made.showOverlay(card);
                card.made(new com.kubo.secrets.SecretsService.Made("/home/deploy/.ssh/github_ed25519",
                        "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIExampleExampleExampleExampleExampleExample0 deploy@production", true),
                        new NewKeySheet.Asked("deploy", "github_ed25519", "", null, com.kubo.secrets.SecretsCommands.Place.read("github.com")));
                snap(output, "keys-made", made, 1365, 732);
                KeysScope lock = scope(sample(), "backup_rsa");
                lock.showOverlay(new LockSheet("backup_rsa", () -> { }));
                snap(output, "keys-lock", lock, 1365, 732);
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) {
            throw new IllegalStateException("Keys preview failed", failure.get());
        }
    }

    /** A server with many of them, as those that host for others have. */
    private static Secrets many() {
        StringBuilder all = new StringBuilder("ME\troot\n");
        for (int i = 1; i <= 9; i++) {
            String who = "site" + i;
            all.append("HOME\t").append(who).append("\t/home/").append(who).append("\topen\n");
            for (int j = 0; j < 4; j++) {
                String place = j == 0 ? "github" : "deploy" + j;
                all.append("SSHKEY\t").append(who).append("\t/home/").append(who).append("/.ssh/").append(place).append("_ed25519\t")
                        .append(i == 3 && j == 1 ? "644" : "600")
                        .append(":").append(who).append(":").append(who).append(":17500").append(i).append("0000\tOPENSSH PRIVATE KEY\t")
                        .append(j == 2 ? "none" : "yes")
                        .append("\t256 SHA256:").append(who).append(j).append(" ").append(who).append("@host (ED25519)\n");
            }
            all.append("DOTENV\t").append(who).append("\t/srv/").append(who).append("/app/.env\t640:").append(who).append(":www-data:1764000000\t")
                    .append(i + 2).append("\n");
        }
        for (String type : new String[]{"ed25519", "ecdsa", "rsa"}) {
            all.append("HOSTKEY\troot\t/etc/ssh/ssh_host_").append(type).append("_key\t600:root:root:1700000000\t")
                    .append(type.equals("rsa") ? 3072 : 256)
                    .append(" SHA256:H").append(type).append(" root@host (").append(type.toUpperCase(java.util.Locale.ROOT)).append(")\n");
        }
        return Secrets.parse(all.toString(), NOW);
    }

    private static KeysScope scope(Secrets found, String picked) {
        KeysScope scope = new KeysScope(null, "deploy@production", new KeysBoard.Hands() {
            @Override
            public void reveal(String path, boolean folder) {
            }

            @Override
            public void read(String path) {
            }

            @Override
            public void repository(String path) {
            }
        });
        scope.board().preview(NOW, java.util.Map.of("/home/deploy/.ssh/backup_rsa backup", new com.kubo.secrets.SecretsService.Tried(
                com.kubo.secrets.SecretsService.Said.OPENS, "", ""), "/home/deploy/.ssh/id_ed25519 git@github.com",
                new com.kubo.secrets.SecretsService.Tried(
                com.kubo.secrets.SecretsService.Said.REFUSED, "", "")));
        scope.showForPreview(found, picked);
        return scope;
    }

    private static void snap(Path output, String name, Parent root, int width, int height) throws Exception {
        Scene scene = new Scene(Scenery.behind(root), width, height);
        root.getScene().getRoot().applyCss();
        root.getScene().getRoot().layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png",
                output.resolve(name + ".png").toFile());
    }
}
