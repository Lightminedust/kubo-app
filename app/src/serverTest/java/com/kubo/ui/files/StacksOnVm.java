package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.model.docker.Stack;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Way;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.containers.ContainersWindow;
import com.kubo.ui.docker.DockerEyes;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Compose stacks in Kubo's own window, on a throwaway virtual machine with a real Compose, Traefik and Caddy: a file
 * changed in the editor and applied, an image updated from a registry and put back, a stack stopped, taken down and
 * started again. What is said on screen is compared with what docker says on the machine.
 *
 * <p>Arguments: the report folder, user@host, the password, the script that prepares the machine.
 */
public final class StacksOnVm {

    private static final String FILE = "/srv/stacks/media/compose.yml";

    private static SshConnection admin;
    private static String password;
    private static Stage docker;

    private StacksOnVm() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        com.kubo.i18n.Words.use(System.getProperty("kubo.language", "fr").equals("en")
                ? com.kubo.i18n.Words.Language.ENGLISH : com.kubo.i18n.Words.Language.FRENCH);
        password = args[2];
        try {
            admin = open(args[1]);
            note(sudo(Files.readString(Path.of(args[3]))).strip().replace("\n", "\n  "));
            run(args[1]);
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (docker != null) {
                shot(docker, "99-broken");
            }
        }
        System.out.println(ScreenDriver.failures() == 0 ? "ALL GOOD: " + ScreenDriver.passed() + " checks"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run(String userAtHost) throws Exception {
        SshConnection session = open(userAtHost);
        Stage main = fx(() -> {
            Stage stage = new Stage();
            KuboWindow window = KuboWindow.install(stage, new StackPane());
            Scene scene = new Scene(window, 1365, 735, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            stage.setScene(scene);
            ServerDeck deck = new ServerDeck(stage, () -> { });
            window.setContent(deck);
            stage.show();
            deck.start(session);
            return stage;
        });
        Server server = fx(Servers::first);
        waitFor("signed in", () -> button(root(main), t("network")) != null && server.root() != null, 40_000);
        server.root().privilege().setPassword(password.toCharArray());
        act(server.root()::refresh);
        waitFor("root on", () -> server.root().isElevated(), 20_000);

        // A folder of the server leads to its stack.
        CommandService commands = new CommandService();
        act(() -> ContainersWindow.openStack(session, commands, server.root(), "/srv/stacks/media"));
        waitFor("docker's window", () -> Servers.window(server, "containers") != null, 10_000);
        docker = Servers.window(server, "containers");
        act(() -> {
            docker.setMaximized(false);
            docker.setWidth(1365);
            docker.setHeight(767);
        });
        waitFor("the stack of the folder is picked and read", () -> stack() != null
                && stack().name().equals("lab-media") && !stack().services().isEmpty(), 40_000);
        read();
        change();
        update();
        stopAndStart();
        takeDown();
        names(main);
        String said = fx(() -> texts(root(docker)) + DockerEyes.told(root(docker))) + ways();
        check("no secret came out of the server", !said.contains("LEAKME"));
    }

    private static void read() throws Exception {
        waitFor("the proxies were read", () -> !ways().isEmpty(), 30_000);
        Stack media = stack();
        note("stack " + media);
        check("each service above the one it needs", media.services().stream().map(Stack.Service::name).toList()
                .equals(List.of("web", "api", "cache")));
        check("every one is what the file says", media.services().stream()
                .allMatch(one -> one.fit() == Stack.Fit.SAME));
        check("a variable without a value is said", media.unset().equals(List.of("LAB_API_KEY"))
                && says(t("{0} has no value", "LAB_API_KEY")));
        check("three of three", stands(t("{0} of {1} up", 3, 3)));
        check("nothing to apply", button(root(docker), t("apply the file")) == null);
        ways().forEach(one -> note("name " + one));
        check("the name Traefik gives it", ways().stream().anyMatch(one -> one.host().equals("films.example.com")
                && one.container().equals("lab-media-web-1")));
        check("the names of the Caddyfile", hosts().containsAll(List.of("notes.example.com",
                "cache.home.example.com")));
        check("the name Nginx Proxy Manager gives", ways().stream().anyMatch(one ->
                one.host().equals("music.home.example.com") && one.target().equals("jellyfin:8096")));
        List<Stack> asleep = DockerEyes.asleep(root(docker));
        check("a stack never started is known", asleep.stream().anyMatch(one -> one.name().equals("lab-notes")));
        Thread.sleep(1200);
        shot(docker, "01-stack");
    }

    /** The file changed in Kubo's editor, then applied. */
    private static void change() throws Exception {
        press(root(docker), t("edit"));
        Stage[] editor = new Stage[1];
        waitFor("the file in Kubo's editor", () -> {
            editor[0] = holding("FileEditor");
            return editor[0] != null && area(editor[0]).getText().contains("lab/api:latest");
        }, 20_000);
        act(() -> area(editor[0]).setText(area(editor[0]).getText().replace("${LAB_API_KEY}", "written-here")));
        press(root(editor[0]), t("save"));
        waitFor("the file is written", () -> sudo("grep -c written-here " + FILE).strip().equals("1"), 15_000);
        waitFor("the stack says what no longer matches", () -> fit("api") == Stack.Fit.CHANGED
                && fit("web") == Stack.Fit.SAME, 20_000);
        act(editor[0]::close);
        check("nothing ran on its own", !env("api").contains("written-here"));
        Thread.sleep(600);
        shot(docker, "02-changed");
        String cache = id("cache");
        press(root(docker), t("apply the file"));
        Thread.sleep(1500);
        shot(docker, "03-applying");
        waitFor("applied", () -> idle() && fit("api") == Stack.Fit.SAME, 60_000);
        check("the server runs what the file says", env("api").contains("API_KEY=written-here"));
        check("what did not change was left alone", id("cache").equals(cache));
        check("no variable misses its value any more", stack().unset().isEmpty());
    }

    /** A newer image in the registry, taken, then the one before put back. */
    private static void update() throws Exception {
        String first = image("web");
        note(sudo("""
                set -e
                old=$(docker image inspect -f '{{.Id}}' localhost:5000/lab/web:latest)
                box=$(docker create localhost:5000/lab/web:latest)
                docker commit --change 'LABEL lab.version=2' $box localhost:5000/lab/web:latest >/dev/null
                docker rm $box >/dev/null
                docker push -q localhost:5000/lab/web:latest
                docker tag $old localhost:5000/lab/web:latest
                """).strip());
        press(root(docker), t("update"));
        waitFor("a new image runs", () -> idle() && !image("web").equals(first)
                && button(root(docker), t("back to the version before")) != null, 90_000);
        check("it is the one of the registry", sudo("docker inspect -f '{{index .Config.Labels \"lab.version\"}}' "
                + "lab-media-web-1").strip().equals("2"));
        check("only what has a newer image is said to be new", stands(t("new image: {0}", "web")));
        waitFor("every service drawn as it runs", () -> stack().services().stream().allMatch(one ->
                one.fit() == Stack.Fit.SAME) && stands(t("{0} of {1} up", 3, 3)), 10_000);
        shot(docker, "04-updated");
        press(root(docker), t("back to the version before"));
        waitFor("the image before runs again", () -> idle() && image("web").equals(first), 60_000);
        waitFor("nothing left to go back to", () -> button(root(docker), t("back to the version before")) == null,
                10_000);
        press(root(docker), t("update"));
        waitFor("updated again", () -> idle() && !image("web").equals(first), 90_000);
    }

    private static void stopAndStart() throws Exception {
        press(root(docker), t("stop"));
        waitFor("stopped", () -> idle() && stands(t("{0} of {1} up", 0, 3)), 60_000);
        check("docker says so too", running().equals("0"));
        Thread.sleep(600);
        shot(docker, "05-stopped");
        press(root(docker), t("start"));
        waitFor("started", () -> idle() && stands(t("{0} of {1} up", 3, 3)), 60_000);
        check("docker says so too", running().equals("3"));
    }

    /** Taken down, it stays in the list by its file, and starts again with its data. */
    private static void takeDown() throws Exception {
        press(root(docker), t("take down"));
        Thread.sleep(500);
        shot(docker, "06-take-down");
        check("asked first", running().equals("3"));
        check("what has no name is said not to be found again", stands(t("{0} has data in a volume with no name: "
                + "the next start will not find it", "api")));
        check("and it was there until now", scratch().equals("kept"));
        act(() -> last(t("take down")).fire());
        waitFor("not started", () -> idle() && stands(t("not started")) && running().equals("0"), 60_000);
        check("its containers are gone", sudo("docker ps -aq --filter label=com.docker.compose.project=lab-media")
                .isBlank());
        check("what it will be is still drawn: its order, its images, its ports", stack().services().stream()
                .map(Stack.Service::name).toList().equals(List.of("web", "api", "cache")) && stack().services()
                .stream().noneMatch(one -> one.image().isEmpty()) && stack().services().get(0).ports().get(0)
                .hostPort() == 8096);
        check("nothing to go back to while it is down", button(root(docker), t("back to the version before")) == null);
        Thread.sleep(800);
        shot(docker, "07-down");
        press(root(docker), t("start"));
        waitFor("up again from its file", () -> idle() && stands(t("{0} of {1} up", 3, 3)), 60_000);
        check("with its data", sudo("docker exec lab-media-cache-1 redis-cli get lab").strip().equals("kept"));
        check("without what had no name, as was said", scratch().equals("none"));
        check("no volume was deleted", Integer.parseInt(sudo("docker volume ls -q | grep -cE '^[0-9a-f]{64}$'").strip())
                >= 2);
        Thread.sleep(800);
        shot(docker, "08-up-again");
    }

    /** The same names on the network map, at the ports they come in by. */
    private static void names(Stage main) throws Exception {
        press(root(main), t("network"));
        waitFor("the names on the network map", () -> map() != null && map().ways().stream().map(Way::host).toList()
                .containsAll(List.of("films.example.com", "notes.example.com", "music.home.example.com")), 60_000);
        map().endpoints().forEach(one -> {
            List<String> to = map().waysTo(one).stream().map(Way::host).toList();
            List<String> through = map().waysThrough(one).stream().map(Way::host).toList();
            if (!to.isEmpty() || !through.isEmpty()) {
                note("port " + one.port() + " to " + to + " through " + through);
            }
        });
        check("films.example.com comes in by Traefik's port", map().endpoints().stream().filter(one ->
                one.port() == 8080).anyMatch(one -> map().waysThrough(one).stream().anyMatch(way ->
                way.host().equals("films.example.com"))));
        Thread.sleep(2500);
        shot(holding("NetworkScope"), "09-network");
    }

    // What the screen holds

    private static Stack stack() {
        return DockerEyes.stack(root(docker));
    }

    private static List<Way> ways() {
        return DockerEyes.ways(root(docker));
    }

    private static List<String> hosts() {
        return ways().stream().map(Way::host).toList();
    }

    private static Stack.Fit fit(String service) {
        return stack() == null ? null : stack().services().stream().filter(one -> one.name().equals(service))
                .map(Stack.Service::fit).findFirst().orElse(null);
    }

    /** Nothing is being done to a stack. */
    private static boolean idle() {
        return DockerEyes.idle(root(docker));
    }

    /** What the api wrote in its volume with no name. */
    private static String scratch() throws Exception {
        return sudo("docker exec lab-media-api-1 cat /var/scratch/note 2>/dev/null || echo none").strip();
    }

    /** All that is written on the screen and in the panel of the stack. */
    private static List<String> written() {
        try {
            return fx(() -> Stream.concat(Stream.of(texts(root(docker)).split(" \\| ")), DockerEyes.told(root(docker)).stream()).toList());
        } catch (Exception gone) {
            return List.of();
        }
    }

    private static boolean says(String words) {
        return written().contains(words);
    }

    /** The state beside a name, which carries its mark in front. */
    private static boolean stands(String words) {
        return written().stream().anyMatch(one -> one.endsWith(words));
    }

    /** The last button saying this: the one of the card, drawn over the page. */
    private static Button last(String words) {
        List<Button> found = all(root(docker)).stream().filter(node -> node instanceof Button button && shown(button)
                && words.equals(button.getText()) && !button.isDisabled()).map(Button.class::cast).toList();
        return found.get(found.size() - 1);
    }

    private static Stage holding(String node) {
        Predicate<Window> has = one -> one.getScene() != null && one.getScene().getRoot() != null
                && find(one.getScene().getRoot(), node) != null;
        return (Stage) Window.getWindows().stream().filter(Stage.class::isInstance).filter(has).findFirst()
                .orElse(null);
    }

    private static TextArea area(Stage editor) {
        return (TextArea) ((FileEditor) find(root(editor), "FileEditor")).area();
    }

    private static NetworkMap map() {
        try {
            Stage window = holding("NetworkScope");
            return window == null ? null : (NetworkMap) fieldOf(find((Parent) root(window), "NetworkScope"), "map");
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    // What the machine says

    private static String env(String service) {
        return sudo("docker inspect -f '{{.Config.Env}}' lab-media-" + service + "-1");
    }

    private static String id(String service) {
        return sudo("docker inspect -f '{{.Id}}' lab-media-" + service + "-1").strip();
    }

    private static String image(String service) {
        return sudo("docker inspect -f '{{.Image}}' lab-media-" + service + "-1").strip();
    }

    private static String running() {
        return sudo("docker ps -q --filter label=com.docker.compose.project=lab-media | wc -l").strip();
    }

    private static SshConnection open(String userAtHost) throws Exception {
        String[] parts = Objects.requireNonNull(userAtHost).split("[@:]", 3);
        return SshConnection.open(new SshTarget(parts[0], parts[1], parts.length > 2 ? Integer.parseInt(parts[2]) : 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + password
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, java.time.Duration.ofMinutes(3)).output();
    }
}
