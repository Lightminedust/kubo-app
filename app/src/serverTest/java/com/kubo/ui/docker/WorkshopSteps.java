package com.kubo.ui.docker;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.docker.DockerOnServer.box;
import static com.kubo.ui.docker.DockerOnServer.calm;
import static com.kubo.ui.docker.DockerOnServer.choose;
import static com.kubo.ui.docker.DockerOnServer.closeSheet;
import static com.kubo.ui.docker.DockerOnServer.fx2;
import static com.kubo.ui.docker.DockerOnServer.has;
import static com.kubo.ui.docker.DockerOnServer.id;
import static com.kubo.ui.docker.DockerOnServer.lastButton;
import static com.kubo.ui.docker.DockerOnServer.letGo;
import static com.kubo.ui.docker.DockerOnServer.map;
import static com.kubo.ui.docker.DockerOnServer.on;
import static com.kubo.ui.docker.DockerOnServer.texts;
import static com.kubo.ui.docker.DockerOnServer.waitFor;
import static com.kubo.ui.docker.DockerOnServer.words;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;

import com.kubo.docker.ReadyMade;
import com.kubo.ui.files.ScreenDriver;
import java.util.List;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;

/** The workshop of a Docker project: what is changed on its drawing or in its text, applied, refused, added, and what Docker itself is told. */
final class WorkshopSteps {

    private WorkshopSteps() {
    }

    private static Stage window() {
        return DockerOnServer.window;
    }

    private static List<String> one() {
        return words("BoxMap");
    }

    private static List<String> all() {
        return words("BenchMap");
    }

    private static void settings(String name) throws Exception {
        waitFor("its own panel", () -> has(t("settings")), 15_000);
        press(root(window()), t("settings"));
        waitFor("its workshop", () -> one().contains(name), 30_000);
    }

    private static void apply() throws Exception {
        press(root(window()), t("apply"));
        waitFor("what will be done is shown", () -> !words("ShiftMap").isEmpty() && lastButton(t("apply")) != null, 10_000);
        Thread.sleep(500);
    }

    private static String port(String container) {
        return on("docker port " + container + " 2>&1").strip();
    }

    static void severalThingsOfOne() throws Exception {
        // The one that is added further on comes from the internet, which is slow some days: its download starts now.
        ReadyMade valkey = ReadyMade.of("valkey");
        on("nohup docker pull " + valkey.image() + ":" + valkey.tag() + " >/dev/null 2>&1 & echo on its way");
        String before = id("shop-api-1");
        String others = on("docker inspect -f '{{.Id}} {{.State.StartedAt}}' shop-db-1 shop-cache-1").strip();
        String file = on("cat /srv/shop/compose.yml");
        choose("api");
        settings("api");
        waitFor("with those it calls", () -> one().containsAll(List.of("db", "cache")), 10_000);
        Thread.sleep(700);
        shot(window(), "90-workshop");
        note("api: " + String.join(" | ", one()));
        check("a password is not shown", !(String.join(" ", one()) + texts()).contains("not-a-real-one"));

        Typed.part(window(), t("ports"));
        press(root(window()), "+  " + t("open a port"));
        Typed.into(window(), "port.out.0", "8123");
        String inside = Typed.value(window(), "port.in.0");
        note("the port it would open: " + inside);
        waitFor("the drawing follows", () -> one().contains("8123"), 3_000);

        Typed.part(window(), t("variables"));
        press(root(window()), "+  " + t("add a variable"));
        Typed.into(window(), "var.name.2", "LOG_LEVEL");
        Typed.into(window(), "var.value.2", "debug");
        press(root(window()), "→ .env");
        waitFor("the secret is in its .env", () -> texts().contains(".env"), 3_000);
        shot(window(), "91-variables");

        Typed.part(window(), t("memory"));
        slide("RibSlider", 0.32);
        Typed.part(window(), context("container", "log"));
        press(root(window()), BoxWords.whole(30L << 20));
        Typed.part(window(), t("starts again"));
        String many = Typed.said(window(), t("{0} changes"));
        press(root(window()), t("when it fails"));
        waitFor("one more change is counted", () -> !Typed.said(window(), t("{0} changes")).equals(many), 3_000);
        press(root(window()), t("undo"));
        waitFor("and taken back", () -> Typed.said(window(), t("{0} changes")).equals(many), 3_000);
        press(root(window()), t("when it fails"));
        check("nothing was sent yet", id("shop-api-1").equals(before) && on("cat /srv/shop/compose.yml").equals(file));

        apply();
        shot(window(), "92-to-apply");
        note("to apply: " + String.join(" | ", words("ShiftMap")));
        check("the secret is not told", !(String.join(" ", words("ShiftMap")) + texts()).contains("not-a-real-one"));
        act(() -> lastButton(t("apply")).fire());
        waitFor("it runs with all of it", () -> !id("shop-api-1").equals(before) && port("shop-api-1").contains(":8123"), 90_000);
        calm();
        String its = on("docker inspect -f '{{json .Config.Env}} {{.HostConfig.Memory}} {{.HostConfig.RestartPolicy.Name}} {{json .HostConfig.LogConfig.Config}}' shop-api-1").strip();
        note(its.replace("not-a-real-one", "…"));
        check("the variables, the password by its .env", its.contains("\"LOG_LEVEL=debug\"") && its.contains("\"API_PASSWORD=not-a-real-one\""));
        check("the memory, how it comes back, the log", !its.contains(" 0 ") && its.contains("on-failure") && its.contains("10m"));
        check("only this server comes in by the new port", port("shop-api-1").contains("127.0.0.1:8123"));
        check("the others never stopped", on("docker inspect -f '{{.Id}} {{.State.StartedAt}}' shop-db-1 shop-cache-1").strip().equals(others));
        String after = on("cat /srv/shop/compose.yml");
        note(after.replace("\n", " / "));
        check("its file kept what somebody wrote in it", after.startsWith("# the shop\n") && after.contains("# kept in step with the web page")
                && after.contains("API_PASSWORD: ${API_PASSWORD}") && !after.contains("not-a-real-one"));
        check("nobody else reads the .env", on("stat -c %a /srv/shop/.env").strip().equals("600"));
        waitFor("nothing is left to apply", () -> lastButton(t("apply")) == null, 10_000);
        shot(window(), "93-applied");
    }

    static void theWholeStack() throws Exception {
        pressDrawn(root(window()), "BoxMap", "shop");
        waitFor("the whole stack is drawn", () -> all().containsAll(List.of("web", "api", "worker", "db", "cache")), 10_000);
        Thread.sleep(500);
        shot(window(), "94-stack");
        note("stack: " + String.join(" | ", all()));
        List<String> cures = Typed.inside(window(), t("to fix"));
        note("cures: " + cures);
        String cure = cures.stream().filter(word -> !word.equals(t("see"))).findFirst().orElse(null);
        check("a fault has its cure", cure != null);
        press(root(window()), cure);
        waitFor("there is one less", () -> Typed.inside(window(), t("to fix")).size() < cures.size(), 5_000);
        press(root(window()), t("undo"));
        waitFor("and it is back", () -> Typed.inside(window(), t("to fix")).size() == cures.size(), 5_000);
    }

    /** One step back at a time: from a program to its stack, from a line that was opened, and out of the workshop. */
    static void theWayOut() throws Exception {
        check("the whole stack is seen at once", Typed.whole(window(), "BenchMap"));
        String usual = Typed.opened(window());
        pressDrawn(root(window()), "BenchMap", "db");
        waitFor("one of them, large", () -> one().contains("db"), 5_000);
        press(root(window()), Typed.back());
        waitFor("the whole stack again", () -> all().contains("worker") && one().isEmpty(), 5_000);
        check("with the line it opens with", Typed.opened(window()).equals(usual));
        Typed.part(window(), t("volumes"));
        check("another line is open", Typed.opened(window()).equals(t("volumes")));
        ScreenDriver.pressBack(root(window()), "BenchMap");
        waitFor("the mouse goes back to the first", () -> Typed.opened(window()).equals(usual), 5_000);
        press(root(window()), Typed.back());
        waitFor("then out of the workshop", () -> !map().isEmpty() && all().isEmpty(), 10_000);
        letGo();
        choose("api");
        settings("api");
        pressDrawn(root(window()), "BoxMap", "shop");
        waitFor("and in again", () -> all().contains("worker"), 10_000);
    }

    static void oneProgramMore() throws Exception {
        press(root(window()), "+  " + t("add a program"));
        waitFor("what can be added", () -> DockerOnServer.asks(t("a name, or any image")), 5_000);
        act(() -> ScreenDriver.field(root(window()), t("a name, or any image")).setText("valkey"));
        waitFor("the one that is looked for", () -> has("Valkey"), 3_000);
        press(root(window()), "Valkey");
        Thread.sleep(400);
        shot(window(), "95-add");
        act(() -> lastButton(t("add")).fire());
        waitFor("it is on the drawing", () -> one().contains("valkey"), 5_000);
        apply();
        shot(window(), "96-one-more");
        act(() -> lastButton(t("apply")).fire());
        waitFor("it runs", () -> on("docker ps --format '{{.Names}}'").contains("shop-valkey-1"), 180_000);
        calm();
        check("compose reads the file as Kubo wrote it", on("cd /srv/shop && docker compose config -q && echo fine").strip().endsWith("fine"));
        waitFor("the screen shows it running", () -> one().contains("valkey") && !one().contains(t("new")) && lastButton(t("apply")) == null, 20_000);
        shot(window(), "97-it-runs");
    }

    /** The text of the file: what is proposed while it is typed, a word Docker does not know, a line that cannot be read. */
    static void itsText() throws Exception {
        press(root(window()), "compose.yml");
        waitFor("its text", () -> area() != null, 5_000);
        String before = fx(() -> area().getText());
        act(() -> {
            int at = area().getText().indexOf("    image: redis:7.4") + "    image: redis:7.4".length();
            area().requestFocus();
            area().positionCaret(at);
        });
        Typed.key(window(), KeyCode.ENTER);
        Typed.keys(window(), "lo");
        waitFor("what Docker knows is proposed", () -> Typed.proposed(window()).contains("logging"), 5_000);
        Thread.sleep(300);
        shot(window(), "98-proposed");
        Typed.key(window(), KeyCode.TAB);
        waitFor("and written", () -> fx2(() -> area().getText()).contains("\n    logging:"), 3_000);
        note(fx(() -> area().getText()).replace("\n", " / "));
        act(() -> area().setText(before.replace("    image: redis:7.4\n", "    image: redis:7.4\n    restrat: always\n")));
        Typed.part(window(), t("to fix"));
        waitFor("a word Docker does not know is said, with the one it must be", () -> texts().contains(t("{0} is not a key of compose", "restrat"))
                && has(t("write {0}", "restart")), 5_000);
        shot(window(), "99-unknown");
        act(() -> area().setText(before.replace("  cache:\n", "  cache\n")));
        waitFor("a line that cannot be read is said, and nothing can be applied", () -> texts().contains(start(t("line {0} cannot be read")))
                && lastButton(t("apply")) == null, 5_000);
        shot(window(), "100-broken");
        act(() -> area().setText(before));
        waitFor("as it was, there is nothing to apply", () -> lastButton(t("apply")) == null
                && !texts().contains(start(t("line {0} cannot be read"))), 5_000);
        press(root(window()), t("drawing"));
        waitFor("back to the drawing", () -> all().contains("cache") || one().contains("cache"), 5_000);
    }

    static void whatFailsIsPutBack() throws Exception {
        String before = id("shop-cache-1");
        String file = on("cat /srv/shop/compose.yml");
        if (all().contains("cache")) {
            pressDrawn(root(window()), "BenchMap", "cache");
        }
        waitFor("one of them, large", () -> one().contains("cache"), 5_000);
        Typed.part(window(), t("image"));
        Typed.into(window(), "image.tag", "0.0.1-nobody");
        apply();
        act(() -> lastButton(t("apply")).fire());
        waitFor("it fails, and says so", () -> fx2(() -> ScreenDriver.saidProblem(root(window()))), 120_000);
        Thread.sleep(400);
        shot(window(), "101-refused");
        note(fx(() -> ScreenDriver.texts(root(window()))).lines().filter(line ->
                line.contains("0.0.1-nobody") || line.contains(end(t("{0}, everything is back as it was"))))
                .findFirst().orElse("no word of it"));
        check("the one before runs on", id("shop-cache-1").equals(before)
                && on("docker inspect -f '{{.State.Running}}' shop-cache-1").strip().equals("true"));
        check("and its file is as it was", on("cat /srv/shop/compose.yml").equals(file));
        closeSheet();
        press(root(window()), t("undo"));
        waitFor("nothing is left to apply", () -> lastButton(t("apply")) == null, 5_000);
    }

    /** One no file tells of: it is made again with what it has, and only its limits are changed without a stop. */
    static void oneStartedByHand() throws Exception {
        press(root(window()), t("all the containers"));
        waitFor("the map is back", () -> map().contains("kuma"), 10_000);
        letGo();
        String volume = on("docker inspect -f '{{range .Mounts}}{{.Name}}{{end}}' kuma").strip();
        on("docker exec kuma sh -c 'echo kept > /var/lib/data/mark'");
        choose("kuma");
        settings("kuma");
        Thread.sleep(400);
        shot(window(), "102-by-hand");
        note("kuma: " + String.join(" | ", one()));
        String before = id("kuma");
        Typed.part(window(), t("memory"));
        slide("RibSlider", 0.4);
        apply();
        act(() -> lastButton(t("apply")).fire());
        waitFor("it is held to it", () -> !on("docker inspect -f '{{.HostConfig.Memory}}' kuma").strip().equals("0"), 30_000);
        check("without a stop", id("kuma").equals(before));
        calm();
        waitFor("nothing is left to apply", () -> lastButton(t("apply")) == null, 20_000);
        String memory = on("docker inspect -f '{{.HostConfig.Memory}}' kuma").strip();
        waitFor("it is read again, and the workshop stays", () -> one().stream()
                .anyMatch(word -> word.endsWith(BoxWords.whole(Long.parseLong(memory)))),
                20_000);

        Typed.part(window(), t("ports"));
        Typed.into(window(), "port.out.0", "3002");
        Typed.part(window(), t("variables"));
        String at = Typed.where(window(), "var.name.", "TZ");
        Typed.into(window(), "var.value." + at, "Europe/London");
        apply();
        shot(window(), "103-made-again");
        act(() -> lastButton(t("apply")).fire());
        waitFor("it answers at the other port", () -> port("kuma").equals("3001/tcp -> 127.0.0.1:3002"), 90_000);
        calm();
        waitFor("the workshop shows it so", () -> one().contains("3002") && lastButton(t("apply")) == null, 20_000);
        String env = on("docker inspect -f '{{json .Config.Env}} {{.HostConfig.Memory}} {{range .Mounts}}{{.Name}}{{end}}' kuma").strip();
        check("with the variable, its token, its limit and its data", env.contains("TZ=Europe/London") && env.contains("KUMA_TOKEN=not-a-real-one")
                && env.contains(memory) && env.contains(volume) && on("docker exec kuma cat /var/lib/data/mark").strip().equals("kept"));
        check("nothing else is left behind", on("docker ps -a --format '{{.Names}}' | grep -c kuma").strip().equals("1"));
        shot(window(), "104-by-hand-changed");
    }

    /** The logs of every new container, told once to Docker itself: nothing stops for it. */
    static void everyNewContainer() throws Exception {
        String asked = "docker inspect -f '{{.Name}} {{.State.StartedAt}}' $(docker ps -q) | grep -v worker | sort";
        String before = on(asked);
        Typed.part(window(), context("container", "log"));
        press(root(window()), t("for every new container"));
        Stage editor = Typed.editor("EngineMap");
        waitFor("what Docker itself is told is drawn", () -> !Typed.drawn(editor, "EngineMap").isEmpty() && Typed.drawn(editor, "EngineMap").stream()
                .anyMatch(word -> word.contains("kuma")), 20_000);
        Thread.sleep(400);
        shot(editor, "105-docker-itself");
        note("docker: " + String.join(" | ", Typed.drawn(editor, "EngineMap")));
        Typed.part(editor, context("engine", "logs"));
        press(root(editor), BoxWords.whole(30L << 20));
        press(root(editor), t("apply"));
        waitFor("Docker is told", () -> on("cat /etc/docker/daemon.json 2>/dev/null").contains("10m"), 60_000);
        waitFor("and runs with it", () ->
                on("docker run --rm --name probe --entrypoint sh base:1 -c true >/dev/null 2>&1; docker create --name probe base:1 true >/dev/null; "
                + "docker inspect -f '{{json .HostConfig.LogConfig.Config}}' probe; docker rm probe >/dev/null").contains("10m"), 30_000);
        String after = on(asked);
        check("no container stopped", after.equals(before));
        waitFor("it says so", () -> fx2(() -> ScreenDriver.texts(root(editor))).contains(t("docker runs with it, no container was stopped")), 20_000);
        shot(editor, "106-told");
        act(editor::close);
        waitFor("the workshop knows it", () -> has(context("choice", "usual")), 20_000);
        shot(window(), "107-usual");
    }

    private static TextArea area() {
        return fx2(() -> ScreenDriver.all(root(window())).stream().filter(node -> node instanceof TextArea && ScreenDriver.shown(node))
                .map(TextArea.class::cast)
                .findFirst().orElse(null));
    }

    /** The pointer goes down on a slider, that far along it. */
    private static void slide(String name, double part) throws Exception {
        act(() -> {
            javafx.scene.layout.Region slider = (javafx.scene.layout.Region) ScreenDriver.find(root(window()), name);
            MouseEvent click = ScreenDriver.clickOn(slider, slider.getWidth() * part, 10);
            javafx.event.Event.fireEvent(slider, click.copyFor(slider, slider, MouseEvent.MOUSE_PRESSED));
        });
        Thread.sleep(200);
    }

    private static String start(String sentence) {
        return sentence.substring(0, Math.max(0, sentence.indexOf("{0}"))).strip();
    }

    private static String end(String sentence) {
        return sentence.substring(sentence.indexOf("{0}") + 3).strip();
    }
}
