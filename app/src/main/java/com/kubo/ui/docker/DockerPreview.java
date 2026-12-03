package com.kubo.ui.docker;

import com.kubo.KuboApp;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerInside;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.ContainerStats;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * Renders the Docker screen with sample containers, images and networks to PNG files, without a server.
 * Run it with: gradlew previewDocker
 */
public final class DockerPreview {

    private DockerPreview() {
    }

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);

        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Words.use(Words.Language.FRENCH);
                for (int[] size : new int[][]{{1365, 735, 0}, {1100, 640, 1}}) {
                    String small = size[2] == 1 ? "-small" : "";
                    render(output, "docker" + small, size, scope -> {
                        scope.selectForPreview(containers().get(0), apiDetails());
                        scope.showLogsForPreview(LOGS);
                    });
                    render(output, "docker-broken" + small, size, scope -> {
                        scope.selectForPreview(containers().get(3), workerDetails());
                        scope.showLogsForPreview(BROKEN);
                    });
                    render(output, "docker-images" + small, size, scope -> {
                        scope.selectForPreview(containers().get(1), dbDetails());
                        scope.showLogsForPreview(LOGS);
                        scope.showImagesForPreview(disk());
                    });
                    render(output, "docker-networks" + small, size, scope -> {
                        scope.selectForPreview(containers().get(0), apiDetails());
                        scope.showLogsForPreview(LOGS);
                        scope.showNetworksForPreview(networks());
                    });
                }
                int[] size = {1365, 735};
                render(output, "docker-images-volumes", size, scope -> {
                    scope.selectForPreview(containers().get(1), dbDetails());
                    scope.showImagesForPreview(disk());
                    scope.imagesMap().unfoldForPreview();
                });
                render(output, "docker-networks-empty", size, scope -> {
                    scope.selectForPreview(containers().get(7), portainerDetails());
                    scope.showNetworksForPreview(networks());
                    scope.networksMap().unfoldForPreview();
                });
                render(output, "docker-unhealthy", size, scope -> {
                    scope.selectForPreview(containers().get(4), webDetails());
                    scope.showVariablesForPreview();
                });
                render(output, "docker-stopped", size, scope -> {
                    scope.selectForPreview(containers().get(6), backupDetails());
                    scope.showLogsForPreview("");
                });
                for (int[] at : new int[][]{{1365, 735, 0}, {1100, 640, 1}}) {
                    render(output, "docker-mounts" + (at[2] == 1 ? "-small" : ""), at, scope -> {
                        scope.selectForPreview(containers().get(1), longMounts());
                        scope.showNetworksForPreview(networks());
                    });
                }
                for (String typed : new String[]{"", "redis:alpine", "ghcr.io/acme/private-thing:1.2"}) {
                    render(output, "docker-run-" + (typed.isEmpty() ? "empty" : typed.startsWith("redis") ? "redis"
                            : "unknown"), size, scope -> {
                        RunDialog asking = new RunDialog((request, done2) -> { }, () -> { });
                        scope.showCardForPreview(asking);
                        asking.typeForPreview(typed);
                    });
                }
                render(output, "docker-files", size, scope -> {
                    scope.selectForPreview(containers().get(0), apiDetails());
                    scope.showFilesForPreview("/etc/nginx", com.kubo.docker.ContainerFiles.parse("/etc/nginx", FILES));
                });
                render(output, "docker-log-large", size, scope -> {
                    scope.selectForPreview(containers().get(0), apiDetails());
                    scope.showLogsForPreview(LOGS);
                    scope.enlargeForPreview();
                });
                render(output, "docker-delete", size, scope -> {
                    scope.selectForPreview(containers().get(0), apiDetails());
                    scope.confirmDeleteForPreview();
                });
                render(output, "docker-image-delete", size, scope -> {
                    scope.showImagesForPreview(disk());
                    scope.confirmForPreview(disk().images().get(0));
                });
                render(output, "docker-unplug", size, scope -> {
                    scope.showNetworksForPreview(networks());
                    scope.confirmDisconnectForPreview(networks().get(1), "shop-api");
                });
                render(output, "docker-free", size, scope -> {
                    scope.showImagesForPreview(disk());
                    FreeCard card = new FreeCard((taken, done2) -> { }, () -> { });
                    card.show(disk(), containers());
                    card.pickForPreview(FreeCard.Part.UNUSED);
                    scope.showCardForPreview(card);
                });
                render(output, "docker-join", size, scope -> {
                    scope.showNetworksForPreview(networks());
                    JoinCard card = new JoinCard(networks().get(2), containers(), (one, done2) -> { }, () -> { });
                    card.pickForPreview(containers().get(1));
                    scope.showCardForPreview(card);
                });
                render(output, "docker-new-network", size, scope -> {
                    scope.showNetworksForPreview(networks());
                    NetworkCard card = new NetworkCard((name, internal, done2) -> { }, List.of(), () -> { });
                    card.fillForPreview("interne", true);
                    scope.showCardForPreview(card);
                });
                for (boolean onlyHere : new boolean[]{false, true}) {
                    render(output, onlyHere ? "docker-run-local" : "docker-run-open", size, scope -> {
                        RunDialog asking = new RunDialog((request, done2) -> { }, () -> { });
                        scope.showCardForPreview(asking);
                        asking.fillForPreview("ghost:5-alpine", "2368", "2368", onlyHere);
                    });
                }
                render(output, "docker-run", size, scope -> {
                    RunDialog dialog = new RunDialog((request, done2) -> { }, () -> { });
                    scope.showCardForPreview(dialog);
                    dialog.fillForPreview("nginx:alpine", "8080", "80", false);
                    dialog.previewBusy(2.3, "nginx:alpine");
                });
                renderActions(output);
                renderRefusals(output);
                render(output, "docker-recognised", size, scope -> {
                    scope.selectForPreview(containers().get(1), composed(dbDetails()));
                    scope.showLogsForPreview(LOGS);
                });
                render(output, "glance-repo", size, scope -> {
                    scope.selectForPreview(containers().get(0), composed(apiDetails()));
                    com.kubo.ui.github.RepoGlance card = new com.kubo.ui.github.RepoGlance(null, "/srv/shop",
                            () -> { }, null, () -> { });
                    card.show(repository(""));
                    scope.showCardForPreview(card);
                });
                render(output, "glance-repo-clean", size, scope -> {
                    com.kubo.ui.github.RepoGlance card = new com.kubo.ui.github.RepoGlance(null, "/srv/site",
                            () -> { }, null, () -> { });
                    card.show(clean());
                    scope.showCardForPreview(card);
                });
                render(output, "glance-not-repo", size, scope -> {
                    com.kubo.ui.github.RepoGlance card = new com.kubo.ui.github.RepoGlance(null, "/srv/uploads",
                            new com.kubo.ui.github.RepoGlance.Hands() {
                                @Override
                                public void openFull() {
                                }

                                @Override
                                public Runnable cloneHere() {
                                    return () -> { };
                                }
                            }, null, () -> { });
                    card.show(repository("not a git repository (or any of the parent directories): .git"));
                    scope.showCardForPreview(card);
                });
                render(output, "glance-compose", size, scope -> {
                    ComposeGlance card = new ComposeGlance(null, "/srv/shop", new ComposeGlance.Hands() {
                        @Override
                        public void openDocker() {
                        }

                        @Override
                        public Runnable code() {
                            return () -> { };
                        }
                    }, () -> { });
                    card.show(containers().subList(0, 4));
                    scope.showCardForPreview(card);
                });
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    private static void render(Path output, String name, int[] size, Consumer<DockerScope> set) throws IOException {
        DockerScope scope = scope();
        Scene scene = new Scene(scope, size[0], size[1], Color.web("#050508"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        scope.applyCss();
        scope.layout();
        set.accept(scope);
        scope.cluster().freeze(3.2);
        scope.hull().freeze(2.4);
        // What the lists put off to the next turn happens here, as it does in a window.
        for (int i = 0; i < 4; i++) {
            scope.applyCss();
            scope.layout();
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
        scope.cluster().freeze(3.2);
        scope.hull().freeze(2.4);
        write(scene, output, name);
        scope.shutdown();
    }

    /** Every kind of action preview, each stopped at a telling moment, on one sheet. */
    private static void renderActions(Path output) throws IOException {
        DockerScope scope = scope();
        scope.selectForPreview(containers().get(0), apiDetails());
        com.kubo.ui.ActionPreview.Verb[] verbs = com.kubo.ui.ActionPreview.Verb.values();
        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(18);
        grid.setVgap(18);
        grid.setPadding(new javafx.geometry.Insets(20));
        grid.setStyle("-fx-background-color: #0b0b11;");
        java.util.List<com.kubo.ui.ActionPreview> made = new java.util.ArrayList<>();
        int index = 0;
        for (com.kubo.ui.ActionPreview.Verb verb : verbs) {
            com.kubo.ui.ActionPreview.Scene shown = switch (verb) {
                case REMOVE, RESTART, START, STOP -> null;
                case ROLL, RESTART_EACH -> com.kubo.ui.ActionPreview.Scene.of(verb, "api",
                        com.kubo.ui.Glyph.Kind.TERMINAL).units(4).serving(true);
                case SCALE -> com.kubo.ui.ActionPreview.Scene.of(verb, "web", com.kubo.ui.Glyph.Kind.BOX).units(2)
                        .to(4).serving(true);
                default -> com.kubo.ui.ActionPreview.Scene.of(verb, "nginx", com.kubo.ui.Glyph.Kind.SERVER);
            };
            com.kubo.ui.ActionPreview picture = shown == null ? scope.previewForPreview(verb)
                    : com.kubo.ui.ActionPreview.picture(shown);
            picture.setPrefWidth(340);
            picture.setMinWidth(340);
            made.add(picture);
            javafx.scene.control.Label name = new javafx.scene.control.Label(verb.name().toLowerCase());
            name.setStyle("-fx-text-fill: #6b6b80; -fx-font-family: Consolas;");
            grid.add(new javafx.scene.layout.VBox(4, name, picture), index % 3, index / 3);
            index++;
        }
        Scene scene = new Scene(grid, Color.web("#0b0b11"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        grid.applyCss();
        grid.layout();
        for (int i = 0; i < made.size(); i++) {
            com.kubo.ui.ActionPreview.Verb verb = verbs[i];
            made.get(i).freezeAt(switch (verb) {
                case START, STOP, SHUT_DOWN, FORCE_OFF, BOOT_ON, BOOT_OFF, SCALE -> 1.0;
                case REMOVE -> 0.8;
                case RESTART_EACH, ROLL -> 0.55;
                default -> 0.5;
            });
        }
        write(scene, output, "actions");
        scope.shutdown();
    }

    private static DockerScope scope() {
        DockerScope scope = new DockerScope(new DockerStatus(Availability.USABLE, "24.0.7", true), containers());
        scope.cluster().setVersion("24.0.7");
        scope.setRootSession(new com.kubo.privilege.RootSession(com.kubo.privilege.RootAccess.SUDO_PASSWORD));
        return scope;
    }

    private static void write(Scene scene, Path output, String name) throws IOException {
        scene.getRoot().applyCss();
        ((Region) scene.getRoot()).layout();
        WritableImage image = scene.snapshot(null);
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(image, null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    private static final long MB = 1024L * 1024;

    private static List<DockerContainer> containers() {
        return List.of(
                new DockerContainer("abc123def456aaaa", "shop-api", "shop/api:1.4", ContainerState.RUNNING,
                        Health.HEALTHY, "Up 3 days (healthy)", "shop", "api",
                        List.of(PortMapping.published("0.0.0.0", 8080, 8080, "tcp"),
                                PortMapping.published("127.0.0.1", 9229, 9229, "tcp"),
                                PortMapping.exposedOnly(9100, "tcp")),
                        new ContainerStats(12.4, 1168 * MB, 1945 * MB, 60.1)),
                new DockerContainer("def789aaaabbbb11", "shop-db", "postgres:16", ContainerState.RUNNING,
                        Health.HEALTHY, "Up 3 days (healthy)", "shop", "db",
                        List.of(PortMapping.exposedOnly(5432, "tcp")),
                        new ContainerStats(2.1, 512 * MB, 1945 * MB, 26.3)),
                new DockerContainer("ghi012cccc2222dd", "shop-cache", "redis:7-alpine", ContainerState.RUNNING,
                        Health.NONE, "Up 3 days", "shop", "cache",
                        List.of(PortMapping.published("127.0.0.1", 6379, 6379, "tcp")),
                        new ContainerStats(0.4, 24 * MB, 1945 * MB, 1.2)),
                new DockerContainer("jkl345eeee3333ff", "shop-worker", "shop/worker:1.4", ContainerState.RESTARTING,
                        Health.NONE, "Restarting (1) 5 seconds ago", "shop", "worker", List.of(), null),
                new DockerContainer("mno678gggg4444hh", "blog-web", "nginx", ContainerState.RUNNING,
                        Health.UNHEALTHY, "Up 6 hours (unhealthy)", "blog", "web",
                        List.of(PortMapping.published("0.0.0.0", 443, 443, "tcp"),
                                PortMapping.published("0.0.0.0", 80, 80, "tcp")),
                        new ContainerStats(88.1, 1790 * MB, 1945 * MB, 92.0)),
                new DockerContainer("pqr901iiii5555jj", "sandbox", "alpine:3.19", ContainerState.EXITED,
                        Health.NONE, "Exited (0) 2 hours ago", "", "", List.of(), null),
                new DockerContainer("stu234kkkk6666ll", "old-backup", "busybox:1.36", ContainerState.EXITED,
                        Health.NONE, "Exited (137) 6 days ago", "", "", List.of(), null),
                new DockerContainer("vwx567mmmm7777nn", "portainer", "portainer/portainer-ce:2.19", ContainerState.RUNNING,
                        Health.NONE, "Up 2 weeks", "", "",
                        List.of(),
                        new ContainerStats(0.6, 61 * MB, 1945 * MB, 3.1)));
    }

    private static String ago(Duration since) {
        return Instant.now().minus(since).toString();
    }

    private static ContainerInside inside(int code, boolean oom, String error, String started, String finished,
                                          int restarts, int streak, String health, long limit, boolean privileged,
                                          String mode, String user, ContainerInside.Plug... plugs) {
        return new ContainerInside(code, oom, error, started, finished, restarts, streak, health, limit, privileged,
                mode, user, List.of(plugs));
    }

    private static ContainerDetails apiDetails() {
        return new ContainerDetails("abc123def456aaaa", "shop-api", "shop/api:1.4", ContainerState.RUNNING,
                "/usr/local/bin/node server.js --port 8080", "unless-stopped", "2026-09-12T08:00:00Z",
                containers().get(0).ports(),
                List.of(new Mount("bind", "/srv/shop/config", "/app/config", false),
                        new Mount("volume", "/var/lib/docker/volumes/shop-uploads/_data", "/app/uploads", true)),
                List.of(EnvVar.parse("NODE_ENV=production"), EnvVar.parse("PORT=8080"),
                        EnvVar.parse("DATABASE_URL=postgres://db:5432/shop"),
                        EnvVar.parse("JWT_SECRET=s3cr3t-signing-key-9f2a"),
                        EnvVar.parse("REDIS_URL=redis://cache:6379")),
                inside(0, false, "", ago(Duration.ofDays(3)), "", 1, 0, "", 0, false, "shop_default", "node",
                        new ContainerInside.Plug("shop_default", "172.18.0.4"),
                        new ContainerInside.Plug("proxy", "172.19.0.3")));
    }

    /** The same, started by Compose from a folder. */
    private static ContainerDetails composed(ContainerDetails details) {
        ContainerInside in = details.inside();
        return new ContainerDetails(details.id(), details.name(), details.image(), details.state(), details.command(),
                details.restartPolicy(), details.created(), details.ports(), details.mounts(), details.env(),
                new ContainerInside(in.exitCode(), in.oomKilled(), in.error(), in.startedAt(), in.finishedAt(),
                        in.restarts(), in.healthStreak(), in.healthOutput(), in.memoryLimit(), in.privileged(),
                        in.networkMode(), in.user(), in.plugs(), "/srv/shop"));
    }

    private static com.kubo.github.Git.Repository repository(String problem) {
        java.time.Instant now = java.time.Instant.now();
        List<com.kubo.github.Git.Commit> history = List.of(
                new com.kubo.github.Git.Commit("a41c9e2", "nell", now.minus(Duration.ofHours(26)),
                        "api: cache the project list for 30 s"),
                new com.kubo.github.Git.Commit("77b01d3", "nell", now.minus(Duration.ofDays(3)), "fix login redirect"));
        return new com.kubo.github.Git.Repository("/srv/shop", "nell", "main", "a41c9e2", "origin/main", 2, 3,
                false, List.of(new com.kubo.github.Git.Change("api/config/production.json",
                        com.kubo.github.Git.Kind.MODIFIED, false),
                new com.kubo.github.Git.Change("api/.env.local", com.kubo.github.Git.Kind.UNTRACKED, false)),
                history, List.of(), List.of(), List.of(), "git@github.com:nell/shop.git", "nell/shop", 0,
                now.minus(Duration.ofHours(3)), "", problem);
    }

    private static com.kubo.github.Git.Repository clean() {
        java.time.Instant now = java.time.Instant.now();
        return new com.kubo.github.Git.Repository("/srv/site", "www-data", "main", "c3d2e1f", "origin/main", 0, 4,
                false, List.of(), List.of(new com.kubo.github.Git.Commit("c3d2e1f", "nell", now.minus(Duration.ofDays(9)),
                        "new pricing page")), List.of(), List.of(), List.of(), "https://github.com/nell/site.git",
                "nell/site", 0, now.minus(Duration.ofMinutes(12)), "", "");
    }

    /** Docker out of reach for each reason, and the sudo card after each answer. */
    private static void renderRefusals(Path output) throws IOException {
        com.kubo.privilege.RootSession session = new com.kubo.privilege.RootSession(
                com.kubo.privilege.RootAccess.SUDO_PASSWORD);
        Object[][] states = {
                {"docker-no-access", new DockerStatus(Availability.NO_PERMISSION, "", false)},
                {"docker-stopped-daemon", new DockerStatus(Availability.STOPPED, "", false)},
                {"docker-no-answer", new DockerStatus(Availability.NO_ANSWER, "", false)}};
        for (Object[] state : states) {
            javafx.scene.layout.Region page = DockerWindow.stateForPreview((DockerStatus) state[1], session, "none");
            Scene scene = new Scene(page, 1365, 735, Color.web("#050508"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            write(scene, output, (String) state[0]);
        }
        String[][] answers = {
                {"sudo-wrong", "Sorry, try again.\nsudo: no password was provided\nsudo: 1 incorrect password attempt"},
                {"sudo-not-allowed", "none is not in the sudoers file."},
                {"sudo-no-answer", ""}};
        for (String[] answer : answers) {
            com.kubo.privilege.Privilege privilege = new com.kubo.privilege.Privilege(
                    com.kubo.privilege.RootAccess.SUDO_PASSWORD);
            SudoPrompt prompt = new SudoPrompt(privilege, (command, done) -> { }, () -> { }, () -> { });
            javafx.scene.layout.StackPane holder = new javafx.scene.layout.StackPane(prompt);
            holder.setStyle("-fx-background-color: #050508;");
            Scene scene = new Scene(holder, 700, 360, Color.web("#050508"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            holder.applyCss();
            holder.layout();
            prompt.answerForPreview(new com.kubo.command.CommandEntry(java.time.Instant.now(), "sudo", false,
                    answer[1].isEmpty() ? com.kubo.command.CommandEntry.NOT_RUN : 1, "", answer[1], Duration.ZERO));
            write(scene, output, answer[0]);
        }
        session.privilege().refuse();
        javafx.scene.layout.Region page = DockerWindow.stateForPreview(
                new DockerStatus(Availability.NO_PERMISSION, "", false), session, "none");
        Scene scene = new Scene(page, 1365, 735, Color.web("#050508"));
        scene.getStylesheets().add(KuboApp.STYLESHEET);
        write(scene, output, "docker-no-access-refused");
    }

    private static ContainerDetails dbDetails() {
        return new ContainerDetails("def789aaaabbbb11", "shop-db", "postgres:16", ContainerState.RUNNING,
                "docker-entrypoint.sh postgres", "no", "2026-09-12T08:00:00Z", containers().get(1).ports(),
                List.of(new Mount("volume", "/var/lib/docker/volumes/shop-data/_data", "/var/lib/postgresql/data", true)),
                List.of(EnvVar.parse("POSTGRES_PASSWORD=abc")),
                inside(0, false, "", ago(Duration.ofDays(3)), "", 0, 0, "", 1024 * MB, false, "shop_default", "",
                        new ContainerInside.Plug("shop_default", "172.18.0.2")));
    }

    private static ContainerDetails longMounts() {
        return new ContainerDetails("def789aaaabbbb11", "shop-db", "postgres:16", ContainerState.RUNNING,
                "docker-entrypoint.sh postgres", "unless-stopped", "2026-09-12T08:00:00Z", containers().get(1).ports(),
                List.of(new Mount("bind", "/srv/shop/core/db/init", "/docker-entrypoint-initdb.d", false),
                        new Mount("volume", "/var/lib/docker/volumes/shop_core_pgdata/_data",
                                "/var/lib/postgresql/data", true)), List.of(),
                inside(0, false, "", ago(Duration.ofDays(3)), "", 0, 0, "", 0, false, "shop_default", "",
                        new ContainerInside.Plug("shop_default", "172.18.0.2"),
                        new ContainerInside.Plug("backend", "172.20.0.2")));
    }

    private static ContainerDetails workerDetails() {
        return new ContainerDetails("jkl345eeee3333ff", "shop-worker", "shop/worker:1.4", ContainerState.RESTARTING,
                "node worker.js", "always", "2026-09-12T08:00:00Z", List.of(), List.of(), List.of(),
                inside(1, false, "", ago(Duration.ofSeconds(9)), ago(Duration.ofSeconds(5)), 214, 0, "", 0, false,
                        "shop_default", "node", new ContainerInside.Plug("shop_default", "")));
    }

    private static ContainerDetails webDetails() {
        return new ContainerDetails("mno678gggg4444hh", "blog-web", "nginx", ContainerState.RUNNING,
                "/docker-entrypoint.sh nginx -g daemon off;", "unless-stopped", "2026-09-12T08:00:00Z",
                containers().get(4).ports(),
                List.of(new Mount("bind", "/srv/blog/site", "/usr/share/nginx/html", false)),
                List.of(EnvVar.parse("NGINX_VERSION=1.25.3"), EnvVar.parse("API_TOKEN=7f2ad1b2c3"),
                        EnvVar.parse("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")),
                inside(0, false, "", ago(Duration.ofHours(6)), "", 0, 14,
                        "curl: (7) Failed to connect to localhost port 8081: Connection refused", 2048 * MB, false,
                        "bridge", "", new ContainerInside.Plug("bridge", "172.17.0.2")));
    }

    private static ContainerDetails backupDetails() {
        return new ContainerDetails("stu234kkkk6666ll", "old-backup", "busybox:1.36", ContainerState.EXITED,
                "sh /backup.sh", "no", "2026-09-12T08:00:00Z", List.of(),
                List.of(new Mount("bind", "/srv/backups", "/backups", true)), List.of(),
                inside(137, true, "", ago(Duration.ofDays(7)), ago(Duration.ofDays(6)), 0, 0, "", 64 * MB, false,
                        "bridge", "", new ContainerInside.Plug("bridge", "")));
    }

    private static ContainerDetails portainerDetails() {
        return new ContainerDetails("vwx567mmmm7777nn", "portainer", "portainer/portainer-ce:2.19",
                ContainerState.RUNNING, "/portainer", "always", "2026-09-12T08:00:00Z", containers().get(7).ports(),
                List.of(new Mount("bind", "/var/run/docker.sock", "/var/run/docker.sock", true),
                        new Mount("volume", "/var/lib/docker/volumes/portainer_data/_data", "/data", true)), List.of(),
                inside(0, false, "", ago(Duration.ofDays(15)), "", 0, 0, "", 0, true, "host", "",
                        new ContainerInside.Plug("host", "")));
    }

    private static DockerDisk disk() {
        return new DockerDisk(List.of(
                new DockerImage("sha256:eee5aaaaaaaaaaaa", "<none>", "<none>", 1_240 * MB, "5 days ago", true, 1_010 * MB),
                new DockerImage("sha256:aaa1bbbbbbbbbbbb", "shop/api", "1.4", 512 * MB, "2 days ago", false, 282 * MB),
                new DockerImage("sha256:bbb2cccccccccccc", "postgres", "16", 438 * MB, "3 weeks ago", false, 438 * MB),
                new DockerImage("sha256:abc3dddddddddddd", "shop/worker", "1.4", 402 * MB, "2 days ago", false, 172 * MB),
                new DockerImage("sha256:abc4dddddddddddd", "shop/api", "1.3", 498 * MB, "3 months ago", false, 268 * MB),
                new DockerImage("sha256:aaa9dddddddddddd", "portainer/portainer-ce", "2.19", 294 * MB, "11 months ago",
                        false, 294 * MB),
                new DockerImage("sha256:ccc3eeeeeeeeeeee", "nginx", "latest", 187 * MB, "13 months ago", false, 187 * MB),
                new DockerImage("sha256:ddd4ffffffffffff", "redis", "7-alpine", 41 * MB, "1 month ago", false, 41 * MB),
                new DockerImage("sha256:ddd5ffffffffffff", "alpine", "3.19", 7 * MB, "8 months ago", false, 7 * MB),
                new DockerImage("sha256:ddd6ffffffffffff", "busybox", "1.36", 4 * MB, "2 years ago", false, 4 * MB)),
                List.of(new DockerDisk.Volume("shop-data", 940 * MB, 1),
                        new DockerDisk.Volume("0f3a9c71b2d84e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7", 310 * MB, 0),
                        new DockerDisk.Volume("shop-uploads", 122 * MB, 1),
                        new DockerDisk.Volume("portainer_data", 2 * MB, 1)), 820 * MB, 610 * MB, true);
    }

    private static List<DockerNetwork> networks() {
        return List.of(
                new DockerNetwork("net1", "bridge", "bridge", "local", List.of("blog-web", "old-backup", "sandbox"),
                        "172.17.0.0/16", "172.17.0.1", false, Map.of("blog-web", "172.17.0.2")),
                new DockerNetwork("net2", "shop_default", "bridge", "local",
                        List.of("shop-api", "shop-cache", "shop-db", "shop-worker"), "172.18.0.0/16",
                        "172.18.0.1", false, Map.of("shop-api", "172.18.0.4", "shop-db", "172.18.0.2",
                        "shop-cache", "172.18.0.3")),
                new DockerNetwork("net3", "proxy", "bridge", "local", List.of("shop-api"), "172.19.0.0/16",
                        "172.19.0.1", false, Map.of("shop-api", "172.19.0.3")),
                new DockerNetwork("net7", "backend", "bridge", "local", List.of("shop-db"), "172.20.0.0/16",
                        "172.20.0.1", true, Map.of("shop-db", "172.20.0.2")),
                new DockerNetwork("net4", "host", "host", "local", List.of("portainer"), "", "", false, Map.of()),
                new DockerNetwork("net5", "none", "null", "local", List.of(), "", "", false, Map.of()),
                new DockerNetwork("net6", "old_default", "bridge", "local", List.of(), "172.22.0.0/16", "172.22.0.1",
                        false, Map.of()));
    }

    private static final String LOGS = """
            2026-11-12T10:41:02.113826557Z api listening on :8080
            2026-11-12T10:41:02.204711240Z connected to postgres://db:5432
            2026-11-12T10:42:10.552300118Z GET /health 200 3ms
            2026-11-12T10:42:41.019337001Z GET /api/projects 200 41ms
            2026-11-12T10:42:58.700102030Z warn: slow query on projects.find 812ms
            2026-11-12T10:43:02.884104455Z POST /api/login 200 88ms
            2026-11-12T10:43:12.884104455Z GET /health 200 2ms
            2026-11-12T10:43:40.114104455Z GET /api/projects/18/members?include=roles,avatars,last_seen 200 63ms""";

    private static final String BROKEN = """
            2026-11-12T10:41:02.113826557Z worker starting
            2026-11-12T10:41:03.204711240Z Error: connect ECONNREFUSED 172.18.0.3:6380
            2026-11-12T10:41:03.204811240Z     at TCPConnectWrap.afterConnect [as oncomplete] (node:net:1595:16)
            2026-11-12T10:41:09.113826557Z worker starting
            2026-11-12T10:41:10.204711240Z Error: connect ECONNREFUSED 172.18.0.3:6380""";

    private static final String FILES = """
            total 32
            drwxr-xr-x    1 root     root          4096 Sep 16 09:12 .
            drwxr-xr-x    1 root     root          4096 Sep 16 09:12 ..
            drwxr-xr-x    2 root     root          4096 Sep 16 09:12 conf.d
            drwxr-xr-x    2 root     root          4096 Sep 16 09:12 modules
            -rw-r--r--    1 root     root           648 Sep 16 09:12 nginx.conf
            -rw-r--r--    1 root     root          3957 Sep 16 09:12 mime.types
            -rw-r--r--    1 root     root          5290 Sep 16 09:12 fastcgi_params
            lrwxrwxrwx    1 root     root            11 Sep 16 09:12 access.log -> /dev/stdout
            -rw-r--r--    1 root     root       2097152 Sep 16 09:12 cache.bin
            """;
}
