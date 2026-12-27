package com.kubo.ui.github;

import com.kubo.KuboApp;
import com.kubo.github.Git;
import com.kubo.github.GitHubService;
import com.kubo.privilege.Privilege;
import com.kubo.ui.PathPicker;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.Region;

import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Offline renders of the github screen and the download page, with made up repositories. */
public final class GitHubPreview {

    private static final Instant NOW = Instant.now();

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> {
            try {
                com.kubo.i18n.Words.use(com.kubo.i18n.Words.Language.FRENCH);
                com.kubo.github.ServerGitHub.State in = new com.kubo.github.ServerGitHub.State(true, "nadia-acme", false, true);
                com.kubo.github.ServerGitHub.State out = new com.kubo.github.ServerGitHub.State(true, "", false, false);
                render(output, "github-map", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), null, "CHANGES", null, null, null);
                    scope.previewSignedIn(out, false, null);
                });
                render(output, "github-crowd", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", crowd(46), null, "CHANGES", null, null, null);
                    scope.previewSignedIn(in, false, null);
                });
                render(output, "github-commit", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "CHANGES", null, null, null);
                    scope.previewSignedIn(in, false, null);
                    scope.previewMessage("Listen on this server only", "notes-from-server.txt");
                });
                render(output, "github-sign-in", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), null, "CHANGES", null, null, null);
                    scope.previewSignedIn(out, true, "8F2A-51CD");
                });
                render(output, "github-signed-in", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), null, "CHANGES", null, null, null);
                    scope.previewSignedIn(in, true, null);
                });
                render(output, "github-many", 1365, 735, scope -> scope.previewServer("2.43.0", found(), many(),
                        "CHANGES", null, null, null));
                render(output, "github-small", 1100, 640, scope -> scope.previewServer("2.43.0", found(), many(),
                        "CHANGES", null, null, null));
                render(output, "github", 1365, 735, scope -> scope.previewServer("2.43.0", found(), repository(),
                        "CHANGES", "src/server.js", DIFF, null));
                render(output, "github-history", 1365, 735, scope -> scope.previewServer("2.43.0", found(),
                        repository(), "HISTORY", null, null, null));
                render(output, "github-pulling", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "BRANCHES", null, null, null);
                    scope.previewActing("pulling 3 commits", List.of("From github.com:acme/shop-api",
                            "   4c1d2e9..9ab31f0  main       -> origin/main", "Updating 4c1d2e9..9ab31f0",
                            "Fast-forward"));
                });
                render(output, "github-stats", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "GITHUB", null, null, null);
                    java.util.LinkedHashMap<String, Long> languages = new java.util.LinkedHashMap<>();
                    languages.put("TypeScript", 812_400L);
                    languages.put("JavaScript", 120_800L);
                    languages.put("CSS", 64_300L);
                    languages.put("Shell", 6_100L);
                    languages.put("Dockerfile", 1_900L);
                    scope.previewStats(new GitHubService.Stats("acme/shop-api", 214, 31, 9, 6, 18_400, "MIT",
                            List.of("api", "ecommerce", "nodejs", "postgres", "self-hosted"), "public",
                            NOW.minusSeconds(86_400L * 420), NOW.minusSeconds(3600 * 3), "https://shop.example.com",
                            "", false, languages, 7,
                            new GitHubService.Traffic(482, 133, List.of(21, 30, 18, 44, 51, 12, 9, 35, 40, 62, 58, 31,
                                    40, 31)),
                            new GitHubService.Traffic(57, 22, List.of(2, 4, 3, 6, 1, 0, 0, 5, 9, 8, 6, 4, 5, 4)),
                            GitHubService.Source.THIS_COMPUTER));
                });
                render(output, "github-stats-small", 1100, 640, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "GITHUB", null, null, null);
                    java.util.LinkedHashMap<String, Long> languages = new java.util.LinkedHashMap<>();
                    languages.put("Go", 412_000L);
                    languages.put("Makefile", 2_000L);
                    scope.previewStats(new GitHubService.Stats("acme/shop-api", 0, 0, 1, 0, 900, "NOASSERTION",
                            List.of(), "private", NOW.minusSeconds(86_400L * 30), NOW.minusSeconds(3600), "", "",
                            false, languages, 1, null, null, GitHubService.Source.SERVER));
                });
                render(output, "github-keys", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "CHANGES", null, null, null);
                    scope.setKeys(null, keyHands(), () -> { });
                    scope.showKeysForPreview(com.kubo.ui.secrets.KeysPreview.sample(), "GITHUB_TOKEN");
                });
                render(output, "github-keys-small", 1100, 640, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "CHANGES", null, null, null);
                    scope.setKeys(null, keyHands(), () -> { });
                    scope.showKeysForPreview(com.kubo.ui.secrets.KeysPreview.sample(), "github_deploy");
                });
                render(output, "github-activity", 1365, 735, scope -> scope.previewServer("2.43.0", found(),
                        repository(), "GITHUB", null, null, new GitHubService.Listing(List.of(
                        new GitHubService.Item("48", "Pay with a saved card", "OPEN", "feature/saved-cards",
                                "https://github.com/acme/shop-api/pull/48", "nadia", NOW.minusSeconds(3600 * 5)),
                        new GitHubService.Item("47", "Rate limit the login route", "DRAFT", "fix/login-limit",
                                "https://github.com/acme/shop-api/pull/47", "tom", NOW.minusSeconds(86_400 * 2)),
                        new GitHubService.Item("44", "Move images to the cdn", "OPEN", "cdn",
                                "https://github.com/acme/shop-api/pull/44", "nadia", NOW.minusSeconds(86_400 * 6))),
                        GitHubService.Source.THIS_COMPUTER)));
                render(output, "github-graph", 1500, 900, scope -> scope.previewGraph("2.43.0", found(), repository(),
                        history(), hash(1), new Git.CommitDetail(hash(1), List.of(hash(2)), "Nadia",
                                NOW.minusSeconds(3600 * 3), "Pay with a saved card",
                                "Customers who saved a card pay in one click.\nThe card is never stored here: only "
                                        + "the token the payment provider gives back.",
                                List.of(new Git.FileStat("src/payments/cards.js", "src/payments/cards.js", 48, 3),
                                        new Git.FileStat("src/routes/checkout.js", "src/routes/checkout.js", 12, 7),
                                        new Git.FileStat("test/cards.test.js", "test/cards.test.js", 64, 0),
                                        new Git.FileStat("package.json", "package.json", 1, 1),
                                        new Git.FileStat("docs/cards.png", "docs/cards.png", -1, -1))),
                        "src/routes/checkout.js", CHECKOUT_DIFF));
                render(output, "github-empty", 1100, 720, scope -> scope.previewServer("", List.of(), null,
                        "CHANGES", null, null, null));
                render(output, "github-account", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), null, "CHANGES", null, null, null);
                    scope.previewAccount(page(), null, null);
                });
                render(output, "github-account-nogh", 1100, 720, scope -> scope.previewAccount(null,
                        "gh not installed", null));
                render(output, "github-clone", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "CHANGES", null, null, null);
                    scope.previewClone("acme/shop-web", "/var/www/", List.of("Cloning into '/var/www/shop-web'...",
                            "remote: Enumerating objects: 1824, done.", "Receiving objects:  64% (1168/1824)"),
                            null);
                });
                render(output, "github-clone-key", 1365, 735, scope -> {
                    scope.previewServer("2.43.0", found(), repository(), "CHANGES", null, null, null);
                    scope.previewClone("acme/billing", "/srv/", null,
                            "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHk3d9bQ2mF0Wq8rL1cZ7yVtP4sN6eXa2uJ0kR5oG3hD kubo acme/billing");
                });
            } catch (Throwable exception) {
                failure.set(exception);
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
        if (failure.get() != null) {
            throw new IllegalStateException("GitHub preview failed", failure.get());
        }
    }

    private static com.kubo.ui.secrets.KeysBoard.Hands keyHands() {
        return new com.kubo.ui.secrets.KeysBoard.Hands() {
            @Override
            public void reveal(String path, boolean folder) {
            }

            @Override
            public void read(String path) {
            }

            @Override
            public void repository(String path) {
            }
        };
    }

    private static void render(Path output, String name, int width, int height, Consumer<GitHubScope> fill)
            throws Exception {
        GitHubScope scope = new GitHubScope(null, null, hands(), "deploy@production");
        try {
            fill.accept(scope);
            snap(output, name, scope, width, height);
        } finally {
            scope.shutdown();
        }
    }

    private static void snap(Path output, String name, Parent root, int width, int height) throws Exception {
        Scene scene = new Scene(root, width, height);
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        root.applyCss();
        root.layout();
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png",
                output.resolve(name + ".png").toFile());
    }

    private static GitHubScope.Hands hands() {
        return new GitHubScope.Hands() {
            @Override
            public void openFiles(String path, boolean folder) {
            }

            @Override
            public void edit(String path, Runnable saved) {
            }

            @Override
            public void software(Consumer<Region> show, Runnable hide) {
            }

            @Override
            public PathPicker.Lister folders() {
                return (path, done) -> { };
            }

            @Override
            public void browse(String url) {
            }

            @Override
            public BiConsumer<Privilege.Command, Consumer<com.kubo.command.CommandEntry>> verify() {
                return com.kubo.ui.RootButton.noVerification();
            }
        };
    }

    private static List<Git.Summary> found() {
        return List.of(
                new Git.Summary("/srv/shop-api", "deploy", "main", "origin/main", 0, 3, 2, 0,
                        "git@github.com:acme/shop-api.git", "acme/shop-api", NOW.minusSeconds(86_400 * 2),
                        "Cache the product list", NOW.minusSeconds(600)),
                new Git.Summary("/var/www/shop-web", "www-data", "main", "origin/main", 0, 5, 0, 0,
                        "https://github.com/acme/shop-web.git", "acme/shop-web", NOW.minusSeconds(86_400 * 4),
                        "New checkout page", NOW.minusSeconds(86_400 * 9)),
                new Git.Summary("/opt/billing", "root", "release", "origin/release", 2, 0, 0, 0,
                        "git@github.com:acme/billing.git", "acme/billing", NOW.minusSeconds(3600 * 7),
                        "Hotfix the invoice totals", NOW.minusSeconds(3600)),
                new Git.Summary("/home/deploy/notes", "deploy", "master", "", 0, 0, 0, 0, "", "",
                        NOW.minusSeconds(86_400 * 40), "Notes", null),
                new Git.Summary("/srv/status", "deploy", "main", "origin/main", 0, 0, 0, 0,
                        "git@github.com:acme/status.git", "acme/status", NOW.minusSeconds(86_400 * 12),
                        "Bump the uptime checks", NOW.minusSeconds(3600 * 3)),
                new Git.Summary("/srv/legacy", "deploy", "main", "origin/main", 0, 0, 1, 1,
                        "git@github.com:acme/legacy.git", "acme/legacy", NOW.minusSeconds(86_400 * 90),
                        "Merge branch 'old'", NOW.minusSeconds(86_400 * 30)));
    }

    /** A server with many of them, most of which need nothing. */
    private static List<Git.Summary> crowd(int many) {
        List<Git.Summary> its = new java.util.ArrayList<>(found());
        String[] names = {"api", "website", "invoices", "warehouse", "mailer", "search", "payments-gateway", "images", "reports", "backoffice"};
        for (int i = its.size(); i < many; i++) {
            String name = names[i % names.length] + (i < 16 ? "" : "-" + i / 10);
            its.add(new Git.Summary("/srv/apps/" + name, "deploy", i % 7 == 0 ? "release/2026-12" : "main", "origin/main", i % 11 == 0 ? 9 : 0,
                    i % 9 == 0 ? 14 : 0, i % 13 == 0 ? 31 : 0, 0, "git@github.com:acme/" + name + ".git", "acme/" + name,
                    NOW.minusSeconds(7000L * i), "Bump the dependencies", NOW.minusSeconds(3600)));
        }
        return its;
    }

    /** The same, with a hundred changes in a few folders. */
    private static Git.Repository many() {
        Git.Repository base = repository();
        List<Git.Change> changes = new java.util.ArrayList<>();
        for (int i = 0; i < 40; i++) {
            changes.add(new Git.Change("backend/db/suggestions-" + i + ".db", Git.Kind.DELETED, true));
        }
        for (int i = 0; i < 26; i++) {
            changes.add(new Git.Change("backend/System/notifications/tracker-" + i + ".db-wal", Git.Kind.MODIFIED,
                    false));
        }
        for (int i = 0; i < 9; i++) {
            changes.add(new Git.Change("frontend/src/pages/page-" + i + ".tsx", Git.Kind.MODIFIED, false));
        }
        changes.add(new Git.Change(".env", Git.Kind.MODIFIED, false));
        changes.add(new Git.Change("uploads/avatar-3.png", Git.Kind.UNTRACKED, false));
        return new Git.Repository("/home/deploy/shop", "alex", "shopContainer", "8a82073",
                "origin/shopContainer", 0, 0, false, changes, base.history(), List.of(), List.of(), base.branches(),
                "git@github.com:acme/shop.git", "acme/shop", 2, NOW.minusSeconds(40),
                "", "");
    }

    private static Git.Repository repository() {
        return new Git.Repository("/srv/shop-api", "deploy", "main", "4c1d2e9", "origin/main", 0, 3, false,
                List.of(new Git.Change("src/server.js", Git.Kind.MODIFIED, false),
                        new Git.Change("config/limits.json", Git.Kind.MODIFIED, false),
                        new Git.Change("notes-from-server.txt", Git.Kind.UNTRACKED, false)),
                List.of(new Git.Commit("4c1d2e9", "Nadia", NOW.minusSeconds(86_400 * 2), "Cache the product list"),
                        new Git.Commit("b81f0aa", "Tom", NOW.minusSeconds(86_400 * 3), "Log slow queries"),
                        new Git.Commit("77e2c41", "Nadia", NOW.minusSeconds(86_400 * 5), "Health route for the "
                                + "load balancer"),
                        new Git.Commit("0d93b6e", "Tom", NOW.minusSeconds(86_400 * 8), "First version of the api")),
                List.of(new Git.Commit("9ab31f0", "Nadia", NOW.minusSeconds(3600 * 3), "Pay with a saved card"),
                        new Git.Commit("e4a77c2", "Tom", NOW.minusSeconds(3600 * 20), "Rate limit the login route"),
                        new Git.Commit("31bb0d8", "Nadia", NOW.minusSeconds(86_400), "Update dependencies")),
                List.of(),
                List.of(new Git.Branch("main", false, "origin/main", NOW.minusSeconds(86_400 * 2),
                                "Cache the product list"),
                        new Git.Branch("staging", false, "origin/staging", NOW.minusSeconds(86_400 * 6), "Try the cdn"),
                        new Git.Branch("origin/main", true, "", NOW.minusSeconds(3600 * 3), "Pay with a saved card"),
                        new Git.Branch("origin/feature/saved-cards", true, "", NOW.minusSeconds(3600 * 5),
                                "Saved cards")),
                "git@github.com:acme/shop-api.git", "acme/shop-api", 0, NOW.minusSeconds(600),
                "ssh -i /home/deploy/.ssh/kubo_acme_shop-api -o IdentitiesOnly=yes", "");
    }

    /** A history with a merged branch, a branch still open, tags, three commits to pull and one not pushed. */
    private static List<Git.GraphCommit> history() {
        return List.of(
                commit(1, List.of(2), "Nadia", 3, "Pay with a saved card", remote("origin/main")),
                commit(2, List.of(3), "Tom", 20, "Rate limit the login route"),
                commit(10, List.of(11), "Nadia", 26, "Saved cards: remember the last four digits",
                        local("feature/saved-cards", false), remote("origin/feature/saved-cards")),
                commit(20, List.of(4), "Deploy", 30, "Tune the cache size on the server", local("main", true)),
                commit(3, List.of(4), "Nadia", 34, "Update dependencies"),
                commit(11, List.of(5), "Nadia", 50, "Saved cards: first version"),
                commit(4, List.of(5, 30), "Tom", 60, "Merge branch 'staging'", tag("v1.4.0")),
                commit(30, List.of(31), "Tom", 70, "Try the cdn for images", local("staging", false),
                        remote("origin/staging")),
                commit(31, List.of(6), "Tom", 80, "Move images to the cdn"),
                commit(5, List.of(6), "Nadia", 90, "Cache the product list"),
                commit(6, List.of(7), "Tom", 120, "Log slow queries", tag("v1.3.0")),
                commit(7, List.of(8), "Nadia", 150, "Health route for the load balancer"),
                commit(8, List.of(), "Tom", 200, "First version of the api"));
    }

    private static Git.GraphCommit commit(int id, List<Integer> parents, String author, int hoursAgo, String subject,
                                          Git.Ref... refs) {
        return new Git.GraphCommit(hash(id), parents.stream().map(GitHubPreview::hash).toList(), author,
                NOW.minusSeconds(3600L * hoursAgo), List.of(refs), subject);
    }

    private static String hash(int id) {
        return String.format("%07x", id * 0x1f3a5c7 + 0x9ab31f0).substring(0, 7) + "0".repeat(33);
    }

    private static Git.Ref local(String name, boolean head) {
        return new Git.Ref(name, Git.RefKind.LOCAL, head);
    }

    private static Git.Ref remote(String name) {
        return new Git.Ref(name, Git.RefKind.REMOTE, false);
    }

    private static Git.Ref tag(String name) {
        return new Git.Ref(name, Git.RefKind.TAG, false);
    }

    private static final String CHECKOUT_DIFF = """
            diff --git a/src/routes/checkout.js b/src/routes/checkout.js
            --- a/src/routes/checkout.js
            +++ b/src/routes/checkout.js
            @@ -21,9 +21,14 @@ router.post('/checkout', async (req, res) => {
               const cart = await carts.find(req.user.id);
            -  const payment = await provider.charge(cart.total, req.body.card);
            +  const card = req.body.savedCard
            +    ? await cards.token(req.user.id, req.body.savedCard)
            +    : req.body.card;
            +  const payment = await provider.charge(cart.total, card);
               if (!payment.ok) {
            -    return res.status(402).send('payment refused');
            +    return res.status(402).json({ error: 'payment refused' });
               }
            """;

    private static GitHubService.Page page() {
        return new GitHubService.Page(new GitHubService.Account("nadia-acme", "Nadia"), List.of(
                new GitHubService.Repository("acme/shop-api", "The shop's api", true, false, "main", "JavaScript",
                        NOW.minusSeconds(3600 * 3)),
                new GitHubService.Repository("acme/shop-web", "The shop's website", false, false, "main",
                        "TypeScript", NOW.minusSeconds(86_400)),
                new GitHubService.Repository("acme/billing", "Invoices and payments", true, false, "release", "Go",
                        NOW.minusSeconds(86_400 * 2)),
                new GitHubService.Repository("nadia-acme/dotfiles", "", false, false, "main", "Shell",
                        NOW.minusSeconds(86_400 * 20)),
                new GitHubService.Repository("acme/old-site", "The site before 2024", false, true, "master", "PHP",
                        NOW.minusSeconds(86_400 * 400))), 1, false);
    }

    private static final String DIFF = """
            diff --git a/src/server.js b/src/server.js
            index 4c1d2e9..0000000 100644
            --- a/src/server.js
            +++ b/src/server.js
            @@ -12,7 +12,8 @@ const app = express();
             app.use(express.json());
            -app.listen(3000);
            +// changed on the server during the outage
            +app.listen(process.env.PORT || 3000, '127.0.0.1');

             app.get('/health', (req, res) => res.send('ok'));
            """;

    private GitHubPreview() {
    }
}
