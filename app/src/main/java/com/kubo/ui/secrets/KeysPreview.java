package com.kubo.ui.secrets;

import com.kubo.KuboApp;
import com.kubo.model.secrets.Secrets;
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
            "HOME\tnadia\t/home/nadia\tclosed",
            "SSHKEY\tdeploy\t/home/deploy/.ssh/github_deploy\t600:deploy\tOPENSSH PRIVATE KEY\tyes"
                    + "\t256 SHA256:Dc4q9mE0aLx2 deploy@shop (ED25519)",
            "SSHKEY\tdeploy\t/home/deploy/.ssh/id_ed25519\t644:deploy\tOPENSSH PRIVATE KEY\tnone"
                    + "\t256 SHA256:gO81kPzQe3Rw deploy@shop (ED25519)",
            "SSHKEY\tdeploy\t/home/deploy/.ssh/backup_rsa\t600:deploy\tRSA PRIVATE KEY\tnone"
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
            "REMOTE\tdeploy\t/srv/shop-api\t644:deploy\tgithub.com\tacme\tgithub_pat",
            "DOCKER\tdeploy\t/home/deploy/.docker/config.json\t600:deploy\tghcr.io",
            "DOTENV\twww-data\t/srv/shop-api/.env\t644:www-data\t3",
            "DOTENV\twww-data\t/srv/blog/.env\t640:www-data\t1",
            "HOSTKEY\troot\t/etc/ssh/ssh_host_ed25519_key\t600:root\t256 SHA256:H0st root@shop (ED25519)",
            "TLS\troot\t/etc/letsencrypt/live/shop.example.com/\tshop.example.com\tDec 20 10:00:00 2026 GMT\t"
                    + "shop.example.com www.shop.example.com \t600:root",
            "CLOSED\tnadia\t/home/nadia",
            "CLOSED\troot\t/root");

    private KeysPreview() {
    }

    public static Secrets sample() {
        return Secrets.parse(SCANNED, Instant.parse("2026-12-07T12:00:00Z"));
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
                snap(output, "keys", scope("id_ed25519"), 1365, 735);
                snap(output, "keys-small", scope("github_deploy"), 1100, 640);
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

    private static KeysScope scope(String picked) {
        KeysScope scope = new KeysScope(null, "deploy@production", new KeysScope.Hands() {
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
        scope.showForPreview(sample(), picked);
        return scope;
    }

    private static void snap(Path output, String name, Parent root, int width, int height) throws Exception {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        root.applyCss();
        root.layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png",
                output.resolve(name + ".png").toFile());
    }
}
