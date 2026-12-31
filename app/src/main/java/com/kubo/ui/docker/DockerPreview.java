package com.kubo.ui.docker;

import com.kubo.command.CommandEntry;
import com.kubo.docker.ComposeCommands.Doing;
import com.kubo.docker.ComposeCommands.Order;
import com.kubo.docker.ContainerFiles;
import com.kubo.docker.Tags;
import com.kubo.docker.Versions;
import com.kubo.github.Git;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerInside;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.DockerStatus.Availability;
import com.kubo.model.docker.EnvVar;
import com.kubo.model.docker.LogDigest;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.services.JournalEntry;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.github.RepoGlance;
import com.kubo.ui.look.Scenery;
import com.kubo.ui.look.Worn;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javax.imageio.ImageIO;

/**
 * Renders the Docker screen over invented servers to PNG files, without a server.
 * Run it with: gradlew previewDocker [-Plang=en] [-Ponly=regex]
 */
public final class DockerPreview {

    private static final double WIDE = 1365;
    /** The window of a small laptop, without its own bar. */
    private static final double HIGH = 732;
    private static final Map<String, String> SAID = Map.of("shop-worker-1", "connect ECONNREFUSED cache:6379");

    private static Path output;

    private DockerPreview() {
    }

    public static void main(String[] args) throws Exception {
        output = Path.of(args.length > 0 ? args[0] : "build/previews");
        Files.createDirectories(output);
        CountDownLatch done = new CountDownLatch(1);
        Platform.startup(() -> {
            try {
                Words.use("fr".equals(System.getProperty("kubo.language", "fr")) ? Words.Language.FRENCH : Words.Language.ENGLISH);
                screens();
                windows();
                glances();
                refusals();
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                done.countDown();
            }
        });
        done.await();
        Platform.exit();
    }

    // The screen itself

    private static void screens() throws IOException {
        screen("docker", YardSample::shop, scope -> { });
        screen("docker-crowd", YardSample::crowd, scope -> { });
        screen("docker-few", YardSample::few, scope -> logs(scope, ""));
        screen("docker-proxy", YardSample::proxy, scope -> { });
        for (String name : List.of("shop-api-1", "shop-worker-1", "blog-web-1", "portainer", "sandbox")) {
            screen("docker-" + name, YardSample::shop, scope -> {
                scope.chooseForPreview(name);
                logs(scope, name);
            });
        }
        screen("docker-crowd-chosen", YardSample::crowd, scope -> scope.chooseForPreview("kuma"));
        screen("docker-log", YardSample::shop, scope -> {
            scope.flipForPreview("log");
            scope.chooseForPreview("shop-api-1");
            logs(scope, "shop-api-1");
        });
        screen("docker-log-lost", YardSample::shop, scope -> {
            scope.flipForPreview("log");
            scope.chooseForPreview("shop-api-1");
            scope.sourceForPreview().lose(Words.t("the line to the server is cut, it is being opened again"));
        });
        screen("docker-shell", YardSample::shop, scope -> {
            scope.chooseForPreview("shop-api-1");
            scope.deskForPreview().shell(box(scope, "shop-api-1"));
        });
        screen("docker-files", YardSample::shop, scope -> {
            scope.chooseForPreview("blog-web-1");
            scope.deskForPreview().files(box(scope, "blog-web-1"), null);
            scope.logForPreview().filesForPreview("/etc/nginx",
                    new DirectoryListing("/etc/nginx", ContainerFiles.parse("/etc/nginx", FILES).entries(), false, ""));
        });
        screen("docker-variables", YardSample::shop, scope -> {
            scope.chooseForPreview("shop-api-1");
            scope.deskForPreview().variables(box(scope, "shop-api-1"));
            scope.logForPreview().variablesForPreview(details());
        });
        screen("docker-stack", YardSample::shop, scope -> {
            scope.stacksForPreview().fill(stack(scope, 0), Map.of(), false);
            scope.stackForPreview("shop");
        });
        screen("docker-stack-changed", YardSample::shop, scope -> {
            scope.stacksForPreview().fill(stack(scope, 1), Map.of(), true);
            scope.stackForPreview("shop");
        });
        screen("docker-stack-working", YardSample::shop, scope -> {
            scope.stacksForPreview().fill(stack(scope, 0), Map.of("api", Doing.FETCHING, "db", Doing.DONE, "cache", Doing.STARTING), false);
            scope.stackForPreview("shop");
        });
        screen("docker-stack-asleep", YardSample::shop, scope -> {
            scope.stacksForPreview().fill(new Stack("wiki", "/srv/wiki", List.of("/srv/wiki/compose.yml"), List.of(), Stack.Access.HERE,
                    Stack.Tool.PLUGIN,
                    List.of(new Stack.Service("web", List.of(), "outlinewiki/outline:0.81", "", List.of("db"), List.of(), List.of(),
                    Stack.Fit.ABSENT),
                            new Stack.Service("db", List.of(), "postgres:16.4", "", List.of(), List.of(), List.of(), Stack.Fit.ABSENT)), "",
                            List.of()), Map.of(), false);
            scope.stackForPreview("wiki");
        });
        screen("docker-images", YardSample::shop, scope -> scope.flipForPreview("images"));
        screen("docker-images-crowd", YardSample::crowd, scope -> scope.flipForPreview("images"));
        screen("docker-networks", YardSample::shop, scope -> scope.flipForPreview("networks"));
        screen("docker-networks-crowd", YardSample::crowd, scope -> scope.flipForPreview("networks"));
        screen("docker-network", YardSample::shop, scope -> {
            scope.flipForPreview("networks");
            scope.deskForPreview().network("shop_default");
        });
        screen("docker-done", YardSample::shop, scope -> scope.sayForPreview(true, "api  ·  " + Words.t("{0}: done", Words.t("restart"))));
        if (wanted("docker-reading")) {
            DockerScope scope = scope();
            shot("docker-reading", scope, WIDE, HIGH);
            scope.shutdown();
        }
        if (wanted("docker-lost")) {
            DockerScope scope = scope();
            scope.readerForPreview().lose("Cannot connect to the Docker daemon at unix:///var/run/docker.sock");
            shot("docker-lost", scope, WIDE, HIGH);
            scope.shutdown();
        }
        if (wanted("docker-empty")) {
            DockerScope scope = scope();
            scope.fill(Yard.EMPTY, List.of(), News.NONE, Map.of(), List.of());
            shot("docker-empty", scope, WIDE, HIGH);
            scope.shutdown();
        }
    }

    private static Bench bench(DockerScope scope, String service) {
        Stack its = new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN, List.of(), "",
                List.of());
        Board board = BenchSample.shop();
        return scope.workshopsForPreview().fill(its, List.of(new com.kubo.docker.Jobs.Text("/srv/shop/compose.yml", board.draft().text(0))),
                new com.kubo.docker.Jobs.Text("/srv/shop/.env", board.draft().env()), service);
    }

    /** A bit of everything: a port, memory, a variable, another version of a database, one more and one less. */
    private static void changed(Bench bench) {
        var web = bench.board().file().service("web").ports().get(1);
        bench.change("", pens -> pens.port("web", web, new com.kubo.model.docker.ComposeFile.Port("", 8080, 80, "tcp", "",
                com.kubo.model.docker.ComposeFile.Where.NOWHERE)));
        bench.change("", pens -> pens.of("api", "mem_limit").limit("api", 2L << 30, 1.5));
        bench.change("", pens -> pens.variable("api", null, "LOG_LEVEL", "info"));
        bench.change("", pens -> pens.variable("api", null, "API_TOKEN", "k-2049-aa"));
        bench.change("", pens -> pens.set("db", "image", "postgres:17.2"));
        bench.change("", pens -> pens.of("worker").dropService("worker"));
        var mail = com.kubo.docker.ReadyMade.of("mailpit");
        bench.change("", pens -> mail.add(pens, bench.board().file(),
                new com.kubo.docker.ReadyMade.Wish("mailpit", mail.tag(), Map.of(8025, 8025), false, List.of("api")),
                com.kubo.docker.ReadyMade::secret));
    }

    private static void apply(DockerScope scope, Bench bench) {
        bench.applyForPreview();
    }

    // Its windows

    private static void windows() throws IOException {
        window("docker-update", "shop-db-1", (scope, box) -> {
            scope.readerForPreview().knows(box.facts().image(), new Versions.Local(box.facts().imageId(), List.of(), "linux", "amd64", List.of(),
                    "https://github.com/docker-library/postgres", "16.3"));
            scope.deskForPreview().note(new Moment(YardSample.NOW.minusSeconds(1_400_000), Moment.What.UPDATED, "db", "shop", "16.2 → 16.3", 4));
            UpdateSheet sheet = new UpdateSheet(scope.deskForPreview(), box, scope.readerForPreview().news().of(box));
            scope.deskForPreview().show(sheet);
            sheet.weighForPreview(new Versions.Load(38L << 20, 2, YardSample.NOW.minusSeconds(9 * 86400L), "16.4"));
        });
        window("docker-update-api", "shop-api-1", (scope, box) -> scope.deskForPreview().update(box));
        window("docker-image-delete", "", (scope, box) -> {
            scope.flipForPreview("images");
            scope.storeForPreview().remove(scope.readerForPreview().yard().disk().images().stream().filter(one -> one.tag().equals("1.2")).findFirst()
                    .orElseThrow());
        });
        window("docker-volume-delete", "", (scope, box) -> {
            scope.flipForPreview("images");
            scope.storeForPreview().removeVolume(scope.readerForPreview().yard().disk().volumes().get(0));
        });
        window("docker-update-pinned", "portainer", (scope, box) -> scope.deskForPreview().show(YardAsk.refusal(Words.t("update {0}", box.called()),
                VersionsSheet.kept(Versions.State.PINNED), scope.deskForPreview()::hide)));
        window("docker-versions", "", (scope, box) -> scope.deskForPreview().versions());
        window("docker-limits", "shop-api-1", (scope, box) -> scope.deskForPreview().show(new LimitSheet(scope.deskForPreview(), box, false, false)));
        window("docker-bench", "", (scope, box) -> bench(scope, null));
        window("docker-bench-api", "", (scope, box) -> bench(scope, "api"));
        window("docker-bench-apply", "", (scope, box) -> {
            Bench bench = bench(scope, null);
            changed(bench);
            apply(scope, bench);
        });
        window("docker-bench-apply-few", "", (scope, box) -> {
            Bench bench = bench(scope, "web");
            bench.change("", pens -> pens.set("web", "restart", "always"));
            apply(scope, bench);
        });
        window("docker-limits-more", "blog-web-1", (scope, box) -> {
            LimitSheet sheet = new LimitSheet(scope.deskForPreview(), box, true, false);
            scope.deskForPreview().show(sheet);
            sheet.chooseForPreview(4L << 30, 2, false);
        });
        window("docker-limits-back", "kuma", (scope, box) -> scope.deskForPreview().show(new LimitSheet(scope.deskForPreview(), box, false, true)));
        window("docker-port", "portainer", (scope, box) -> scope.deskForPreview().door(box, box.doors().get(0)));
        window("docker-port-new", "shop-api-1", (scope, box) -> scope.deskForPreview().openPort(box));
        window("docker-plug", "shop-api-1", (scope, box) -> {
            PlugSheet sheet = new PlugSheet(scope.deskForPreview(), box);
            scope.deskForPreview().show(sheet);
            sheet.take(networks(scope));
        });
        window("docker-unplug", "shop-api-1", (scope, box) -> scope.deskForPreview().unplug(box, "shop_default"));
        window("docker-data", "shop-db-1", (scope, box) -> {
            DataSheet sheet = new DataSheet(scope.deskForPreview(), box, box.data().get(0));
            scope.deskForPreview().show(sheet);
            sheet.kept(List.of(new com.kubo.docker.Volumes.Kept("shop_pg-data-20261110-0302", "shop_pg-data", YardSample.NOW.minusSeconds(640_000),
                    "16.2",
                    "shop-db-1"), new com.kubo.docker.Volumes.Kept("shop_pg-data-20261028-0302", "shop_pg-data",
                    YardSample.NOW.minusSeconds(1_750_000), "",
                    "shop-db-1")));
        });
        window("docker-data-file", "shop-db-1", (scope, box) -> {
            DataSheet sheet = new DataSheet(scope.deskForPreview(), box, box.data().get(0));
            scope.deskForPreview().show(sheet);
            sheet.kept(List.of());
            sheet.chooseForPreview(1);
        });
        window("docker-name", "kuma", (scope, box) -> scope.deskForPreview().show(new NameSheet(scope.deskForPreview(), box, box.data().get(0))));
        window("docker-give", "sandbox", (scope, box) -> {
            GiveSheet sheet = new GiveSheet(scope.deskForPreview(), box);
            scope.deskForPreview().show(sheet);
            sheet.typeForPreview("/srv/sandbox/data", "/data");
        });
        window("docker-log-empty", "shop-api-1", (scope, box) -> scope.deskForPreview().emptyLog(box));
        window("docker-past", "", (scope, box) -> scope.deskForPreview().past((Box) null));
        window("docker-past-one", "shop-worker-1", (scope, box) -> scope.deskForPreview().past(box));
        window("docker-wall", "", (scope, box) -> scope.deskForPreview().wall());
        window("docker-hand-over", "", (scope, box) -> {
            HandOverSheet sheet = new HandOverSheet(scope.deskForPreview(), scope.readerForPreview().yard().of(""));
            scope.deskForPreview().show(sheet);
            sheet.showForPreview(COMPOSE, "");
        });
        window("docker-free", "", (scope, box) -> {
            FreeSheet sheet = new FreeSheet(scope.deskForPreview());
            scope.deskForPreview().show(sheet);
            Yard yard = scope.readerForPreview().yard();
            sheet.show(yard.disk(), yard.boxes());
        });
        window("docker-run", "", (scope, box) -> scope.deskForPreview().run());
        window("docker-run-filled", "", (scope, box) -> {
            RunSheet sheet = new RunSheet(scope.deskForPreview());
            scope.deskForPreview().show(sheet);
            sheet.fillForPreview("ghost:5-alpine", "journal", "2368", "2368", false);
        });
        window("docker-join", "", (scope, box) -> scope.deskForPreview().show(new JoinSheet(scope.deskForPreview(), networks(scope).get(1))));
        window("docker-new-network", "", (scope, box) -> scope.deskForPreview()
                .show(new NetSheet(scope.deskForPreview(), List.of("bridge", "shop_default"))));
        window("docker-network-held", "", (scope, box) -> scope.netsForPreview().remove(networks(scope).stream()
                .filter(one -> one.name().equals("old_default")).findFirst().orElseThrow()));
        window("docker-delete", "kuma", (scope, box) -> scope.deskForPreview().act(box, YardHands.Verb.DELETE));
        window("docker-take-down", "", (scope, box) -> {
            Stack stack = stack(scope, 0);
            scope.stacksForPreview().fill(stack, Map.of(), false);
            scope.stackForPreview("shop");
            scope.deskForPreview().order(stack, Order.TAKE_DOWN);
        });
        window("docker-log-large", "shop-api-1", (scope, box) -> {
            scope.chooseForPreview(box.name());
            logs(scope, box.name());
            scope.enlargeForPreview();
        });
    }

    private interface Opening {
        void on(DockerScope scope, Box box);
    }

    private static void window(String name, String box, Opening opening) throws IOException {
        screen(name, YardSample::shop, scope -> opening.on(scope, box.isEmpty() ? null : box(scope, box)));
    }

    // What a folder is, seen from other screens

    private static void glances() throws IOException {
        glance("glance-repo", () -> {
            RepoGlance card = new RepoGlance(null, "/srv/shop", () -> { }, null, () -> { });
            card.show(repository(""));
            return card;
        });
        glance("glance-repo-clean", () -> {
            RepoGlance card = new RepoGlance(null, "/srv/site", () -> { }, null, () -> { });
            card.show(clean());
            return card;
        });
        glance("glance-not-repo", () -> {
            RepoGlance card = new RepoGlance(null, "/srv/uploads", new RepoGlance.Hands() {
                @Override
                public void openFull() {
                }

                @Override
                public Runnable cloneHere() {
                    return () -> { };
                }
            }, null, () -> { });
            card.show(repository("not a git repository (or any of the parent directories): .git"));
            return card;
        });
        glance("glance-compose", () -> {
            ComposeGlance card = new ComposeGlance(null, "/srv/shop", new ComposeGlance.Hands() {
                @Override
                public void openDocker() {
                }

                @Override
                public Runnable code() {
                    return () -> { };
                }
            }, () -> { });
            card.show(YardSample.shop().yard(true).of("shop").stream().map(Box::container).toList());
            return card;
        });
    }

    private static void glance(String name, Supplier<Region> card) throws IOException {
        screen(name, YardSample::shop, scope -> scope.showCard(card.get()));
    }

    // Docker out of reach, for each reason, and the question for the password after each answer

    private static void refusals() throws IOException {
        RootSession session = new RootSession(RootAccess.SUDO_PASSWORD);
        room("docker-no-access", Availability.NO_PERMISSION, session);
        room("docker-stopped-daemon", Availability.STOPPED, session);
        room("docker-no-answer", Availability.NO_ANSWER, session);
        String[][] answers = {
                {"sudo-wrong", "Sorry, try again.\nsudo: no password was provided\nsudo: 1 incorrect password attempt"},
                {"sudo-not-allowed", "deploy is not in the sudoers file."},
                {"sudo-no-answer", ""}};
        for (String[] answer : answers) {
            if (!wanted(answer[0])) {
                continue;
            }
            SudoPrompt prompt = new SudoPrompt(new Privilege(RootAccess.SUDO_PASSWORD), (command, done) -> { }, () -> { }, () -> { });
            StackPane holder = new StackPane(prompt);
            Worn.style(holder, "-fx-background-color: #050508;");
            new Scene(holder);
            prompt.answerForPreview(new CommandEntry(Instant.now(), "sudo", false, answer[1].isEmpty() ? CommandEntry.NOT_RUN : 1, "", answer[1],
                    Duration.ZERO));
            holder.getScene().setRoot(new StackPane());
            shot(answer[0], holder, 700, 360);
        }
        if (wanted("sudo-windows")) {
            StackPane holder = new StackPane(new SudoPrompt(new Privilege(RootAccess.SYSTEM_ASKS), (command, done) -> { }, () -> { }, () -> { }));
            Worn.style(holder, "-fx-background-color: #050508;");
            shot("sudo-windows", holder, 700, 360);
        }
        session.privilege().refuse();
        room("docker-no-access-refused", Availability.NO_PERMISSION, session);
    }

    private static void room(String name, Availability availability, RootSession session) throws IOException {
        if (wanted(name)) {
            shot(name, DockerRoom.stateForPreview(new DockerStatus(availability, "", false), session, "lea"), WIDE, HIGH);
        }
    }

    // Making a picture

    private static boolean wanted(String name) {
        return name.matches(System.getProperty("kubo.only", ".*"));
    }

    private static DockerScope scope() {
        DockerScope scope = new DockerScope(null, new DockerStatus(Availability.USABLE, "26.1.5", true), null);
        scope.setRootSession(new RootSession(RootAccess.SUDO_PASSWORD));
        return scope;
    }

    private static void screen(String name, Supplier<YardSample> server, Consumer<DockerScope> set) throws IOException {
        if (!wanted(name)) {
            return;
        }
        DockerScope scope = scope();
        Scene scene = new Scene(Scenery.behind(scope), WIDE, HIGH, Color.web("#050508"));
        Yard yard = server.get().yard(true);
        List<Moment> noted = yard.named("shop-api-1") == null ? List.of() : YardSample.noted();
        scope.fill(yard, noted, news(), SAID, networks(yard));
        scene.getRoot().applyCss();
        scene.getRoot().layout();
        set.accept(scope);
        write(name, scene);
        scope.shutdown();
    }

    private static void shot(String name, Region root, double wide, double high) throws IOException {
        Scene scene = new Scene(Scenery.behind(root), wide, high, Color.web("#050508"));
        write(name, scene);
    }

    private static void write(String name, Scene scene) throws IOException {
        // What is put off to the next turn happens here, as it does in a window.
        for (int i = 0; i < 4; i++) {
            scene.getRoot().applyCss();
            ((Region) scene.getRoot()).layout();
            Object turn = new Object();
            Platform.runLater(() -> Platform.exitNestedEventLoop(turn, null));
            Platform.enterNestedEventLoop(turn);
        }
        Path file = output.resolve(name + ".png");
        ImageIO.write(SwingFXUtils.fromFXImage(scene.snapshot(null), null), "png", file.toFile());
        System.out.println("Wrote " + file.toAbsolutePath());
    }

    // What it would have read

    private static Box box(DockerScope scope, String name) {
        return scope.readerForPreview().yard().named(name);
    }

    private static News news() {
        Map<String, Versions.Found> found = new HashMap<>();
        found.put("postgres:16.3", found("postgres:16.3", "16.4", "17.2", 9));
        found.put("ghost:5.96", found("ghost:5.96", "5.104", "", 3));
        found.put("grafana/grafana:11.2", found("grafana/grafana:11.2", "11.4", "", 12));
        found.put("registry.example.com/shop/api:1.4", found("registry.example.com/shop/api:1.4", "1.5", "", 1));
        return new News(found, 12, YardSample.NOW, false);
    }

    private static Versions.Found found(String image, String next, String leap, int days) {
        return new Versions.Found(image, Versions.State.NEWER, next, leap, Tags.step(BoxWords.program(image)), false,
                YardSample.NOW.minusSeconds(days * 86400L), "", 0);
    }

    private static List<DockerNetwork> networks(DockerScope scope) {
        return networks(scope.readerForPreview().yard());
    }

    private static List<DockerNetwork> networks(Yard yard) {
        List<DockerNetwork> all = new ArrayList<>();
        Map<String, Map<String, String>> plugged = new java.util.TreeMap<>();
        for (Box box : yard.boxes()) {
            box.facts().plugs().forEach(plug -> plugged.computeIfAbsent(plug.network(), key -> new java.util.TreeMap<>())
                    .put(box.name(), plug.address()));
        }
        plugged.computeIfAbsent("bridge", key -> new java.util.TreeMap<>());
        int at = 17;
        for (Map.Entry<String, Map<String, String>> one : plugged.entrySet()) {
            boolean host = one.getKey().equals("host");
            all.add(new DockerNetwork("net-" + one.getKey(), one.getKey(), host ? "host" : "bridge", "local",
                    new ArrayList<>(one.getValue().keySet()),
                    host ? "" : "172." + at + ".0.0/16", host ? "" : "172." + at++ + ".0.1", one.getKey().equals("metrics_default"), one.getValue()));
        }
        all.add(new DockerNetwork("net-none", "none", "null", "local", List.of(), "", "", false, Map.of()));
        all.add(new DockerNetwork("net-old", "old_default", "bridge", "local", List.of(), "172.40.0.0/16", "172.40.0.1", false, Map.of()));
        return all;
    }

    /** @param how 0 as its file says, 1 as after that file was edited */
    private static Stack stack(DockerScope scope, int how) {
        List<Stack.Service> services = new ArrayList<>();
        for (Box box : scope.readerForPreview().yard().of("shop")) {
            String service = box.facts().place().service();
            Stack.Fit fit = how == 1 && service.equals("api") ? Stack.Fit.CHANGED : how == 1 && service.equals("db") ? Stack.Fit.NEWER_IMAGE
                    : Stack.Fit.SAME;
            services.add(new Stack.Service(service, List.of(box.id()), box.facts().image(), "", box.facts().place().needs(), box.facts().mounts(),
                    box.facts().ports(), fit));
        }
        if (how == 1) {
            services.add(new Stack.Service("mail", List.of(), "axllent/mailpit:v1.20", "", List.of(), List.of(), List.of(), Stack.Fit.ABSENT));
        }
        return new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN, services, "",
                how == 1 ? List.of("SMTP_PASSWORD") : List.of());
    }

    /** @param name of the container whose log it is, empty for the one of all of them */
    private static void logs(DockerScope scope, String name) {
        Yard yard = scope.readerForPreview().yard();
        if (name.isEmpty()) {
            LogSource.Whose all = LogSource.Whose.of("", Words.t("all of them"), yard.boxes());
            Map<String, LogDigest> days = new HashMap<>();
            yard.boxes().forEach(box -> days.put(box.id(), digest(false)));
            scope.sourceForPreview().fill(all, JournalEntry.lines(TEXT), days, YardSample.NOW.minusSeconds(900));
            return;
        }
        Box box = yard.named(name);
        boolean worker = name.contains("worker");
        scope.sourceForPreview().fill(LogSource.Whose.of(box), JournalEntry.lines(worker ? BROKEN : TEXT), Map.of(box.id(), digest(worker)),
                YardSample.NOW.minusSeconds(900));
    }

    private static LogDigest digest(boolean worker) {
        List<LogDigest.Slot> slots = new ArrayList<>();
        Random random = new Random(5);
        for (int i = 0; i < 144; i++) {
            int lines = (int) (40 + 200 * Math.abs(Math.sin(i / 144.0 * 3.1 + .5)) * (.4 + .6 * random.nextDouble()));
            slots.add(new LogDigest.Slot(YardSample.NOW.minusSeconds((144 - i) * 600L), worker ? (i > 130 ? 12 : 0) : lines,
                    worker ? (i > 130 ? 6 : 0) : i > 130 ? lines / 3 : random.nextDouble() > .93 ? lines / 6 : 0));
        }
        List<LogDigest.Echo> echoes = worker
                ? List.of(new LogDigest.Echo(84, YardSample.NOW.minusSeconds(900), YardSample.NOW, "connect ECONNREFUSED cache:6379"))
                : List.of(new LogDigest.Echo(218, YardSample.NOW.minusSeconds(5400), YardSample.NOW, "connect ECONNREFUSED cache:6379"),
                        new LogDigest.Echo(37, YardSample.NOW.minusSeconds(5400), YardSample.NOW, "session of user 18 not read"),
                        new LogDigest.Echo(9, YardSample.NOW.minusSeconds(80_000), YardSample.NOW, "slow query on projects.find 812ms"));
        return new LogDigest(YardSample.NOW.minusSeconds(86_400), YardSample.NOW, worker ? 168 : 24_000, worker ? 84 : 264, slots, echoes, "");
    }

    private static ContainerDetails details() {
        Box box = YardSample.shop().yard(true).named("shop-api-1");
        return new ContainerDetails(box.id(), box.name(), box.facts().image(), box.container().state(), "node server.js --port 3000",
                "unless-stopped",
                "2026-11-17T12:57:14Z", box.facts().ports(), box.facts().mounts(),
                List.of(EnvVar.parse("NODE_ENV=production"), EnvVar.parse("PORT=3000"), EnvVar.parse("DATABASE_URL=postgres://db:5432/shop"),
                        EnvVar.parse("SESSION_SECRET=not-a-real-one"), EnvVar.parse("CACHE_URL=redis://cache:6379"),
                        EnvVar.parse("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")),
                new ContainerInside(0, false, "", "2026-11-17T12:57:18Z", "", 0, 0, "", 1900L << 20, false, "shop_default", "node", List.of(),
                "/srv/shop"));
    }

    private static Git.Repository repository(String problem) {
        Instant now = Instant.now();
        List<Git.Commit> history = List.of(new Git.Commit("a41c9e2", "nell", now.minus(Duration.ofHours(26)), "api: cache the project list for 30 s"),
                new Git.Commit("77b01d3", "nell", now.minus(Duration.ofDays(3)), "fix login redirect"));
        return new Git.Repository("/srv/shop", "nell", "main", "a41c9e2", "origin/main", 2, 3, false,
                List.of(new Git.Change("api/config/production.json", Git.Kind.MODIFIED, false),
                new Git.Change("api/.env.local", Git.Kind.UNTRACKED, false)),
                history, List.of(), List.of(), List.of(), "git@github.com:nell/shop.git", "nell/shop", 0, now.minus(Duration.ofHours(3)), "",
                problem);
    }

    private static Git.Repository clean() {
        Instant now = Instant.now();
        return new Git.Repository("/srv/site", "www-data", "main", "c3d2e1f", "origin/main", 0, 4, false, List.of(),
                List.of(new Git.Commit("c3d2e1f", "nell", now.minus(Duration.ofDays(9)), "new pricing page")), List.of(), List.of(), List.of(),
                "https://github.com/nell/site.git", "nell/site", 0, now.minus(Duration.ofMinutes(12)), "", "");
    }

    private static final String TEXT = """
            2026-11-17T14:31:12.100000000Z GET /health 200 2ms
            2026-11-17T14:31:20.100000000Z GET /api/projects 200 38ms
            2026-11-17T14:31:33.100000000Z PUT /api/projects/18 200 57ms
            2026-11-17T14:31:42.100000000Z GET /health 200 2ms
            2026-11-17T14:31:58.100000000Z GET /api/projects 200 41ms
            2026-11-17T14:32:01.100000000Z WARN slow query on projects.find 812ms
            2026-11-17T14:32:04.100000000Z POST /api/login 200 88ms
            2026-11-17T14:32:07.100000000Z ERROR connect ECONNREFUSED cache:6379
            2026-11-17T14:32:08.100000000Z GET /health 200 2ms
            2026-11-17T14:32:09.100000000Z GET /api/projects/18/members?include=roles,avatars,last_seen 200 63ms
            """;

    private static final String BROKEN = """
            2026-11-17T14:31:02.100000000Z worker starting
            2026-11-17T14:31:03.200000000Z Error: connect ECONNREFUSED cache:6379
            2026-11-17T14:31:03.200000000Z     at TCPConnectWrap.afterConnect [as oncomplete] (node:net:1595:16)
            2026-11-17T14:32:02.100000000Z worker starting
            2026-11-17T14:32:03.200000000Z Error: connect ECONNREFUSED cache:6379
            """;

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

    private static final String COMPOSE = """
            services:
              portainer:
                image: portainer/portainer-ce:2.21
                container_name: portainer
                restart: unless-stopped
                ports:
                  - "9443:9443"
                volumes:
                  - portainer:/data
                  - /var/run/docker.sock:/var/run/docker.sock
              kuma:
                image: louislam/uptime-kuma:1.23
                container_name: kuma
                restart: "no"
                ports:
                  - "127.0.0.1:3001:3001"
                volumes:
                  - 9f2c41d07e3b8a65c4d1f0e29b7a83c65d2e1f4a7b8c9d0e1f2a3b4c5d6e7f80:/app/data
            volumes:
              portainer:
                external: true
            """;
}
