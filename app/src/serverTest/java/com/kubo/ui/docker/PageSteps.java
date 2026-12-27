package com.kubo.ui.docker;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.docker.DockerOnServer.fx2;
import static com.kubo.ui.docker.DockerOnServer.on;
import static com.kubo.ui.docker.DockerOnServer.waitFor;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.docker.EngineFile;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.ui.files.FilesWindow;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.kubernetes.ManifestSample;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;

/** The files of Docker and of Kubernetes in Kubo's editor: read as drawings, changed there or in their text, and saved with nothing else touched. */
final class PageSteps {

    private PageSteps() {
    }

    private static SshConnection line;
    private static CommandService sent;
    private static RootSession rights;

    private static void as(String account) throws Exception {
        line = DockerOnServer.reach(account);
        sent = new CommandService();
        rights = new RootSession(RootAccess.parse(line.exec(RootAccess.DETECT).output()));
    }

    private static Stage edit(String path, String drawing) throws Exception {
        act(() -> FilesWindow.edit(line, sent, rights, path, null));
        Stage editor = Typed.editor(drawing);
        waitFor(path + " is drawn", () -> !Typed.drawn(editor, drawing).isEmpty(), 20_000);
        Thread.sleep(600);
        return editor;
    }

    private static void put(Map<String, String> files, String under) {
        files.forEach((path, text) -> {
            if (path.startsWith(under)) {
                on("mkdir -p '" + path.substring(0, path.lastIndexOf('/')) + "'; echo "
                        + Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8))
                        + " | base64 -d > '" + path + "'");
            }
        });
    }

    private static TextArea area(Stage editor) {
        return fx2(() -> ScreenDriver.all(root(editor)).stream().filter(node -> node instanceof TextArea && shown(node)).map(TextArea.class::cast)
                .findFirst()
                .orElse(null));
    }

    /** All the buttons that say this, those of the window that is over the page last. */
    private static List<Button> buttons(Stage editor, String word) {
        return fx2(() -> ScreenDriver.all(root(editor)).stream().filter(node ->
                node instanceof Button one && word.equals(one.getText()) && shown(one))
                .map(Button.class::cast).toList());
    }

    private static void mode(Stage editor, String word) throws Exception {
        act(() -> ScreenDriver.all(root(editor)).stream().filter(node ->
                node instanceof ToggleButton toggle && word.equals(toggle.getText()) && shown(node))
                .map(ToggleButton.class::cast).findFirst().orElseThrow(() -> new IllegalStateException("no " + word)).fire());
        Thread.sleep(300);
    }

    /** The lines that are not the same as before, as diff tells them. */
    private static List<String> differs(String path) {
        return on("diff /tmp/before '" + path + "'").lines().filter(one -> one.startsWith("<") || one.startsWith(">")).toList();
    }

    private static String texts(Stage editor) {
        return fx2(() -> ScreenDriver.texts(root(editor))).replace('\u00a0', ' ');
    }

    static void theFileOfAStack() throws Exception {
        as("root");
        String path = "/srv/blog/compose.yml";
        on("cp " + path + " /tmp/before");
        Stage editor = edit(path, "BenchMap");
        shot(editor, "110-compose");
        List<String> all = Typed.drawn(editor, "BenchMap");
        note("compose: " + String.join(" | ", all));
        String its = all.contains("web") ? "web" : "blog";
        check("all of it at once, and nowhere to go back to", Typed.whole(editor, "BenchMap") && buttons(editor, Typed.back()).isEmpty());
        pressDrawn(root(editor), "BenchMap", its);
        waitFor("one of them, large", () -> Typed.drawn(editor, "BoxMap").contains(its), 5_000);
        press(root(editor), Typed.back());
        waitFor("the whole file again", () -> Typed.drawn(editor, "BoxMap").isEmpty() && Typed.drawn(editor, "BenchMap").contains(its), 5_000);
        check("as it opened", buttons(editor, Typed.back()).isEmpty());
        pressDrawn(root(editor), "BenchMap", its);
        waitFor("one of them, large", () -> Typed.drawn(editor, "BoxMap").contains(its), 5_000);
        act(() -> ScreenDriver.find(root(editor), "BoxMap").requestFocus());
        Typed.key(editor, KeyCode.ESCAPE);
        waitFor("Escape goes back too", () -> Typed.drawn(editor, "BoxMap").isEmpty() && fx2(editor::isShowing), 5_000);
        pressDrawn(root(editor), "BenchMap", its);
        waitFor("one of them, large", () -> Typed.drawn(editor, "BoxMap").contains(its), 5_000);
        Typed.part(editor, t("ports"));
        Typed.into(editor, "port.out.0", "8090");
        waitFor("it is to be saved", () -> fx2(() -> ScreenDriver.button(root(editor), t("save"))) != null, 3_000);
        shot(editor, "111-compose-port");
        press(root(editor), t("save"));
        waitFor("it is written", () -> on("cat " + path).contains("8090:2368"), 20_000);
        check("one line only is another: " + differs(path), differs(path).size() == 2);
        check("and nothing ran by itself", !on("docker ps --format '{{.Ports}}'").contains("8090"));
        press(root(editor), t("in docker"));
        Stage docker = Typed.window("DockerScope");
        waitFor("its stack is there, with what is left to apply", () -> Typed.drawn(docker, "StackRoute").contains(t("1 to apply")), 90_000);
        shot(docker, "114-in-docker");
        act(docker::close);

        mode(editor, t("text"));
        waitFor("its text says it", () -> area(editor) != null && fx2(() -> area(editor).getText()).contains("8090:2368"), 5_000);
        Thread.sleep(300);
        shot(editor, "112-compose-text");
        act(() -> {
            area(editor).requestFocus();
            area(editor).positionCaret(area(editor).getText().indexOf("8090:2368") + 4);
        });
        Typed.key(editor, KeyCode.BACK_SPACE);
        Typed.keys(editor, "1");
        mode(editor, t("drawing"));
        waitFor("the drawing follows the text", () -> Typed.drawn(editor, "BoxMap").contains("8091")
                || Typed.drawn(editor, "BenchMap").contains("8091"), 5_000);
        act(() -> editor.fireEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSE_REQUEST)));
        waitFor("what is not saved is asked about", () -> texts(editor).contains(t("unsaved changes")), 5_000);
        shot(editor, "113-unsaved");
        press(root(editor), t("discard"));
        waitFor("it is closed", () -> !fx2(editor::isShowing), 5_000);
        check("and the file is as it was saved", on("cat " + path).contains("8090:2368"));
    }

    static void aClusterFile() throws Exception {
        put(ManifestSample.files(), "/srv/k8s/");
        String path = "/srv/k8s/shop.yaml";
        on("cp " + path + " /tmp/before");
        Stage editor = edit(path, "ManifestMap");
        shot(editor, "120-kubernetes");
        note("kubernetes: " + String.join(" | ", Typed.drawn(editor, "ManifestMap")));
        check("all of it at once, and nowhere to go back to", Typed.whole(editor, "ManifestMap") && buttons(editor, Typed.back()).isEmpty());
        pressDrawn(root(editor), "ManifestMap", "shop/api");
        waitFor("its settings", () -> Typed.has(editor, context("kube", "copies")), 5_000);
        press(root(editor), Typed.back());
        waitFor("those of the file again", () -> !Typed.has(editor, context("kube", "copies")) && buttons(editor, Typed.back()).isEmpty(), 5_000);
        pressDrawn(root(editor), "ManifestMap", "shop/api");
        waitFor("its settings", () -> Typed.has(editor, context("kube", "copies")), 5_000);
        ScreenDriver.pressBeside(root(editor), "ManifestMap");
        waitFor("a click where nothing is drawn leaves it too", () -> !Typed.has(editor, context("kube", "copies")), 5_000);
        pressDrawn(root(editor), "ManifestMap", "shop/api");
        Typed.part(editor, context("kube", "copies"));
        waitFor("what looks after its copies is told", () -> texts(editor).contains(t("{0} looks after them", "api")), 5_000);
        pressDrawn(root(editor), "ManifestMap", "nginx");
        waitFor("its settings", () -> Typed.has(editor, context("kube", "copies")), 5_000);
        Typed.part(editor, context("kube", "copies"));
        Typed.into(editor, "copies", "5");
        Typed.part(editor, t("memory"));
        shot(editor, "121-copies");
        press(root(editor), t("save"));
        waitFor("it is written", () -> on("cat " + path).contains("replicas: 5"), 20_000);
        check("one line only is another: " + differs(path), differs(path).size() == 2);

        mode(editor, t("text"));
        waitFor("its text", () -> area(editor) != null, 5_000);
        act(() -> {
            String text = area(editor).getText();
            int at = text.indexOf("      image: registry.example.com/shop/api");
            area(editor).requestFocus();
            area(editor).positionCaret(text.indexOf('\n', at));
        });
        Typed.key(editor, KeyCode.ENTER);
        Typed.keys(editor, "liv");
        waitFor("what Kubernetes knows is proposed", () -> Typed.proposed(editor).contains("livenessProbe"), 5_000);
        Thread.sleep(300);
        shot(editor, "122-proposed");
        Typed.key(editor, KeyCode.ESCAPE);
        waitFor("Escape takes only that away", () -> Typed.proposed(editor).isEmpty() && fx2(editor::isShowing), 3_000);
        press(root(editor), t("reload"));
        waitFor("what would be lost is asked about", () -> buttons(editor, t("reload")).size() == 2, 5_000);
        act(() -> buttons(editor, t("reload")).get(1).fire());
        waitFor("what is on the server is read again", () -> area(editor) != null && !fx2(() -> area(editor).getText()).contains("\n          liv\n"),
                10_000);
        act(editor::close);
    }

    static void anImageIsBuilt() throws Exception {
        put(LayerSample.files(), "/srv/figures/worker/");
        String path = "/srv/figures/worker/Dockerfile";
        on("cp " + path + " /tmp/before");
        Stage editor = edit(path, "LayerMap");
        shot(editor, "130-dockerfile");
        note("dockerfile: " + String.join(" | ", Typed.drawn(editor, "LayerMap")));
        Typed.part(editor, t("images"));
        check("a line that was opened can be left", !buttons(editor, Typed.back()).isEmpty());
        press(root(editor), Typed.back());
        waitFor("the one it opens with", () -> Typed.opened(editor).equals(t("to fix")) && buttons(editor, Typed.back()).isEmpty(), 5_000);
        Typed.part(editor, t("to fix"));
        int faults = Typed.inside(editor, t("to fix")).size();
        press(root(editor), t("leave it out"));
        waitFor("what does not belong in it is left out", () -> Typed.inside(editor, t("to fix")).size() < faults, 5_000);
        shot(editor, "131-left-out");
        Typed.part(editor, t("images"));
        Typed.into(editor, "tag.python", "3.14-slim");
        press(root(editor), t("save"));
        waitFor("it is written", () -> on("cat " + path).startsWith("FROM python:3.14-slim\n"), 20_000);
        waitFor("with the one beside", () -> !on("cat /srv/figures/worker/.dockerignore").contains("No such file"), 10_000);
        note(".dockerignore: " + on("cat /srv/figures/worker/.dockerignore").strip().replace("\n", ", "));
        check("one line only is another: " + differs(path), differs(path).size() == 2);
        act(editor::close);
    }

    /** An account that cannot write there reads it all the same, and is told so. */
    static void onlyRead() throws Exception {
        as("lea");
        Stage editor = edit(EngineFile.PATH, "EngineMap");
        shot(editor, "140-read-only");
        check("said that it is only read", texts(editor).contains(t("read only")));
        Typed.part(editor, context("engine", "logs"));
        press(root(editor), BoxWords.whole(30L << 20));
        Thread.sleep(400);
        check("nothing is to be applied", fx(() -> ScreenDriver.button(root(editor), t("apply"))) == null);
        Typed.part(editor, "dns");
        ScreenDriver.pressBack(root(editor), "EngineMap");
        waitFor("one step back", () -> !Typed.opened(editor).equals("dns") && buttons(editor, Typed.back()).isEmpty(), 5_000);
        act(editor::close);
    }

    /** What Docker would not start with is refused before anything is changed, and it goes on. */
    static void dockerRefusesIt() throws Exception {
        as("root");
        String before = on("cat " + EngineFile.PATH + " 2>&1; systemctl show docker -p ActiveEnterTimestamp");
        Stage editor = edit(EngineFile.PATH, "EngineMap");
        mode(editor, t("text"));
        waitFor("its text", () -> area(editor) != null, 5_000);
        act(() -> area(editor).setText("{\n  \"log-drver\": \"json-file\"\n}\n"));
        Thread.sleep(900);
        shot(editor, "141-unknown");
        mode(editor, t("drawing"));
        press(root(editor), t("apply"));
        waitFor("that all would stop is asked about", () -> texts(editor).contains(t("restart docker?")), 5_000);
        List<Button> all = buttons(editor, t("apply"));
        act(() -> all.get(all.size() - 1).fire());
        waitFor("it is refused, and why is said", () -> texts(editor).contains("log-drver"), 30_000);
        Thread.sleep(3_000);
        shot(editor, "142-refused");
        note("said: " + texts(editor).lines().filter(one -> one.contains("log-drver")).findFirst().orElse(""));
        check("nothing was changed, and Docker went on", on("cat " + EngineFile.PATH + " 2>&1; systemctl show docker -p ActiveEnterTimestamp")
                .equals(before));
        act(editor::close);
    }
}
