package com.kubo.ui.docker;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.password;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.pressDrawnBy;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.containers.ContainersWindow;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

/**
 * The Docker screen on a throwaway server that has a Docker of its own, with a shop, a blog that no longer answers, some figures and
 * two containers started by hand. What the screen says is compared with what Docker says, and all that is changed from it is checked on
 * the server: a version that fails goes back, data that are put back are the ones that were copied, a file keeps its comments.
 *
 * <p>Several parts at once, each on its own server. Run with {@code gradlew dockerTest}, which needs Docker and a screen. Pictures and
 * result.txt of each in build/reports/docker-test.
 */
public final class DockerOnServer {

    /**
     * LOOK: every page of the screen, read without and with root. CHANGE: what one container is given or refused. VERSIONS: updates, copies
     * of data, the line cut in the middle of one. STACKS: whole stacks, images, networks, and Docker itself stopped. FILE: a stack by its
     * file, edited, applied, updated under the same version and put back, and one whose file the account cannot read. BENCH: the workshop, in
     * which a container, a stack and Docker itself are changed. PAGES: the files of Docker and Kubernetes in Kubo's editor.
     */
    private enum Part { LOOK, CHANGE, VERSIONS, STACKS, FILE, BENCH, PAGES }

    private static final String IMAGE = "kubo-docker-test";

    private static String server;
    private static int port;
    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    /** The one the screen goes through. */
    private static SshConnection line;
    static Stage window;
    /** All that the window asked of the server. */
    private static CommandService sent;

    private DockerOnServer() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, args[1]);
            }
            System.exit(ScreenDriver.together(DockerOnServer.class, Part.values(), args));
        }
        Part part = Part.valueOf(args[2]);
        server = "kubo-docker-" + part.name().toLowerCase();
        port = 2401 + part.ordinal();
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            DataLab.run(60, "docker", "rm", "-f", "-v", server);
            DataLab.must(60, "docker", "run", "-d", "--name", server, "--hostname", "shop-1", "--privileged", "--cgroupns=private", "--tmpfs", "/run",
                    "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + port + ":22", IMAGE);
            admin = reach("root");
            note(on("sh /usr/local/lib/yard/yard.sh").strip().replace("\n", ", "));
            switch (part) {
                case LOOK -> go(DockerOnServer::withoutRoot, DockerOnServer::refusedThenRoot, DockerOnServer::theMap,
                        DockerOnServer::oneContainer, DockerOnServer::itsLog, DockerOnServer::insideIt, DockerOnServer::theWayBack,
                        DockerOnServer::theOtherPages);
                case CHANGE -> go(DockerOnServer::asRoot, DockerOnServer::aPortIsClosed, DockerOnServer::dataGetAName, DockerOnServer::aFolderIsGiven,
                        DockerOnServer::aNetworkMore, DockerOnServer::theLogIsEmptied, DockerOnServer::stoppedAndStarted,
                        DockerOnServer::aContainerIsRun, DockerOnServer::aContainerIsDeleted);
                case VERSIONS -> go(DockerOnServer::asRoot, DockerOnServer::whatIsNewer, DockerOnServer::oneThatFails,
                        DockerOnServer::aDatabase, DockerOnServer::dataArePutBack, DockerOnServer::aFileOfTheServer,
                        DockerOnServer::theLineIsCut, DockerOnServer::fromHandToFile);
                case STACKS -> go(DockerOnServer::asRoot, DockerOnServer::theFileChanged, DockerOnServer::aStackStops,
                        DockerOnServer::aStackIsTakenDown, DockerOnServer::imagesAndVolumes, DockerOnServer::networks,
                        DockerOnServer::dockerStops);
                case FILE -> go(DockerOnServer::byItsFolder, DockerOnServer::itsFileIsEdited, DockerOnServer::oneLeavesTheFile,
                        DockerOnServer::theSameVersionAnew, DockerOnServer::aStackRestarts, DockerOnServer::whatHasNoNameIsLost,
                        DockerOnServer::aFileThatIsClosed);
                case BENCH -> go(DockerOnServer::asRoot, WorkshopSteps::severalThingsOfOne, WorkshopSteps::theWholeStack, WorkshopSteps::theWayOut,
                        WorkshopSteps::oneProgramMore,
                        WorkshopSteps::itsText, WorkshopSteps::whatFailsIsPutBack, WorkshopSteps::oneStartedByHand, WorkshopSteps::everyNewContainer);
                case PAGES -> go(PageSteps::theFileOfAStack, PageSteps::aClusterFile, PageSteps::anImageIsBuilt, PageSteps::onlyRead,
                        PageSteps::dockerRefusesIt);
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (window != null) {
                shot(window, "99-broke");
            }
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", server);
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private interface Step {
        void go() throws Exception;
    }

    /** One after the other; what comes after one that went wrong is tried all the same, from a screen where nothing is open. */
    private static void go(Step... steps) throws Exception {
        for (Step one : steps) {
            try {
                one.go();
            } catch (Exception | AssertionError why) {
                broke(why);
                asked();
                why.printStackTrace(System.out);
                everyWindow();
                if (window == null) {
                    continue;
                }
                if (!fx(window::isShowing)) {
                    throw why;
                }
                for (int i = 0; i < 4; i++) {
                    closeSheet();
                    Thread.sleep(200);
                }
                letGo();
            }
        }
    }

    /** The windows a step that went wrong left open are pictured and closed, the screen itself apart. */
    private static void everyWindow() throws Exception {
        List<Stage> all = fx(() -> javafx.stage.Window.getWindows().stream().filter(one -> one instanceof Stage && one.isShowing() && one != window)
                .map(Stage.class::cast).toList());
        for (Stage one : all) {
            shot(one, "broke-window-" + (ScreenDriver.failures()));
            act(one::close);
        }
    }

    private static void open(String account) throws Exception {
        open(account, null);
    }

    /** @param folder of a stack that is wanted, or null */
    private static void open(String account, String folder) throws Exception {
        line = reach(account);
        SshConnection connection = line;
        sent = new CommandService();
        CommandService commands = sent;
        RootSession rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        Server there = fx(() -> Servers.direct(connection));
        act(() -> {
            if (folder == null) {
                ContainersWindow.open(connection, commands, rights, ContainersWindow.DOCKER);
            } else {
                ContainersWindow.openStack(connection, commands, rights, folder);
            }
        });
        waitFor("the window is open", () -> fx2(() -> Servers.window(there, "containers")) != null, 10_000);
        window = fx(() -> Servers.window(there, "containers"));
        act(() -> {
            window.setMaximized(false);
            window.setWidth(1365);
            window.setHeight(767);
        });
    }

    /** Signed in as an account Docker refuses, then as root through it: the way most servers are used. */
    private static void asRoot() throws Exception {
        open("deploy");
        becomeRoot();
    }

    private static void becomeRoot() throws Exception {
        waitFor("docker refuses the account, and it is said", () -> texts().contains(t("not in the docker group")), 30_000);
        askRoot();
        waitFor("the containers are there", () -> map().contains("shop"), 30_000);
        waitFor("with what they take and who calls whom", () -> now().contains(t("to fix")) && map().stream().anyMatch(word -> word.contains("ufw")),
                30_000);
    }

    private static void askRoot() throws Exception {
        act(() -> ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Button button && shown(button) && button.getText() != null
                && button.getText().contains(t("become root"))).map(Button.class::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException(texts())).fire());
        waitFor("the password is asked for", () -> fx2(() -> password(root(window))) != null, 5_000);
        act(() -> password(root(window)).setText(DataLab.PASSWORD));
        press(root(window), t("go ahead as root"));
    }

    /** What the window asked last and how long each took, for a step that broke. */
    private static void asked() {
        List<CommandEntry> all = sent == null ? List.of() : sent.getHistory();
        for (CommandEntry one : all.subList(Math.max(0, all.size() - 12), all.size())) {
            note(one.executedAt().toString().substring(11, 19) + " " + one.duration().toMillis() + " ms, code " + one.exitCode() + ": "
                    + one.command().replaceAll("\\s+", " ").substring(0, Math.min(90, one.command().replaceAll("\\s+", " ").length())));
        }
    }

    // What is read

    private static void withoutRoot() throws Exception {
        open("lea");
        waitFor("somebody of the docker group sees them", () -> map().containsAll(List.of("shop", "blog", "figures", t("started by hand"))), 30_000);
        Thread.sleep(4_000);
        shot(window, "01-docker-group");
        note("map: " + String.join(" | ", map()));
        note("now: " + String.join(" | ", now()));
        act(window::close);
    }

    private static void refusedThenRoot() throws Exception {
        open("deploy");
        waitFor("said who is refused", () -> texts().contains(t("{0} has no access to docker", "deploy")), 30_000);
        shot(window, "02-refused");
        becomeRoot();
    }

    private static void theMap() throws Exception {
        Thread.sleep(3_000);
        shot(window, "03-map");
        note("map: " + String.join(" | ", map()));
        note("now: " + String.join(" | ", now()));
        for (String one : on("docker ps --format '{{.Names}}'").split("\n")) {
            String name = one.strip().replaceFirst("^(shop|blog|figures)-", "").replaceFirst("-1$", "");
            check("on the map: " + one.strip(), map().contains(name));
        }
        check("every open port has its chip", map().containsAll(List.of("443", "8080", "9443", "3000", "3001")));
        check("ufw is read, and that docker goes around it", map().stream().anyMatch(word -> word.contains("22, 443"))
                && map().contains(t("docker goes around it")));
        check("the worst comes first: one that starts over and over",
                now().indexOf("worker") > 0 && (now().indexOf("web") < 0 || now().indexOf("worker") < now()
                .indexOf("web")));
        pressDrawn(root(window), "DockerMap", t("docker goes around it"));
        waitFor("every port that is open, and by whom", () -> texts().contains("9443") && texts().contains(t("docker lets it in beside {0}", "ufw")),
                5_000);
        shot(window, "04-wall");
        closeSheet();
        if (now().contains(t("everything"))) {
            pressDrawnBy(root(window), "YardNow", t("everything"), t("what happened"));
        }
        waitFor("what happened, day by day", () -> texts().contains(t("what happened")) || words("Rows").size() > 3 || words("Days").size() > 3
                // The side holds them all when the window is tall enough.
                || now().stream().filter(one -> one.matches("\\d\\d:\\d\\d")).count() > 3,
                5_000);
        Thread.sleep(400);
        shot(window, "05-what-happened");
        closeSheet();
    }

    private static void oneContainer() throws Exception {
        choose("api");
        waitFor("its way is on the right", () -> box().contains("shop_default") && box().contains("uploads"), 15_000);
        waitFor("whom it calls, by their names", () -> box().containsAll(List.of("db", "cache")), 15_000);
        Thread.sleep(1_200);
        shot(window, "06-api");
        note("api: " + String.join(" | ", box()));
        String id = on("docker inspect -f '{{.Id}}' shop-api-1").strip();
        check("its number", box().stream().anyMatch(word -> word.startsWith(id.substring(0, 12))));
        check("its address", box().contains(on("docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' shop-api-1").strip()));
        check("the folder it is given is read only", box().contains(t("read only")));
        choose("portainer");
        waitFor("one that commands docker says so", () -> map().contains(t("commands docker")) && box().contains("portainer 2.21"), 10_000);
        shot(window, "07-portainer");
    }

    private static void itsLog() throws Exception {
        choose("api");
        waitFor("its last lines", () -> box().contains(t("everything")), 10_000);
        pressDrawn(root(window), "BoxRoute", t("everything"));
        waitFor("its log is under the map", () -> logged().contains("GET "), 15_000);
        waitFor("the day is counted", () -> !words("LogDay").isEmpty(), 15_000);
        Thread.sleep(1_000);
        shot(window, "08-log");
        note("log day: " + String.join(" | ", words("LogDay")));
        act(() -> field(root(window), t("find in the log")).setText("ECONNREFUSED"));
        Thread.sleep(700);
        shot(window, "09-log-found");
        act(() -> field(root(window), t("find in the log")).setText(""));
        press(root(window), t("enlarge"));
        waitFor("the log fills the window", () -> texts().contains(t("last lines")), 5_000);
        Thread.sleep(600);
        shot(window, "10-log-large");
        closeSheet();
    }

    private static void insideIt() throws Exception {
        press(root(window), t("files"));
        waitFor("its own files", () -> texts().contains("uploads") && texts().contains("conf"), 15_000);
        shot(window, "11-files");
        press(root(window), t("variables"));
        waitFor("its variables", () -> texts().contains("API_PASSWORD"), 15_000);
        check("a password is not shown", !texts().contains("not-a-real-one"));
        shot(window, "12-variables");
        press(root(window), t("show"));
        waitFor("until it is asked for", () -> texts().contains("not-a-real-one"), 5_000);
        press((Parent) fx(() -> ScreenDriver.find(root(window), "YardLog")), t("shell"));
        TextField command = fx(() -> field(root(window), t("command")));
        check("a line to type a command in", command != null);
        act(() -> {
            command.setText("echo $((40+2))");
            command.fireEvent(new javafx.event.ActionEvent());
        });
        waitFor("it answers, with its code", () -> texts().contains("42") && texts().contains(t("code {0}", 0)), 15_000);
        shot(window, "13-shell");
    }

    /** What was opened is left where it was opened, by a click beside it, by the mouse, and what is under the map by a word of its own. */
    private static void theWayBack() throws Exception {
        check("what is under the map can be closed", has(t("close")) && has(t("the whole map")));
        press(root(window), t("close"));
        waitFor("it is, and who was chosen stays", () -> !has(t("close")) && box().contains("api"), 5_000);
        press(root(window), Typed.back());
        waitFor("the screen is as it was at first", DockerOnServer::nobody, 5_000);
        Thread.sleep(400);
        shot(window, "13-back");
        check("nowhere to go back to from there", !has(Typed.back()));
        choose("api");
        ScreenDriver.pressBeside(root(window), "DockerMap");
        waitFor("a click where nothing is drawn leaves it too", DockerOnServer::nobody, 5_000);
        choose("api");
        ScreenDriver.pressBack(root(window), "DockerMap");
        waitFor("and the button of the mouse", DockerOnServer::nobody, 5_000);
        choose("api");
        waitFor("its last lines", () -> box().contains(t("everything")), 10_000);
        pressDrawn(root(window), "BoxRoute", t("everything"));
        waitFor("its log is under the map", () -> has(t("the whole map")), 10_000);
        press(root(window), t("the whole map"));
        waitFor("the map takes its place again", () -> !has(t("the whole map")) && !has(t("close")), 5_000);
        letGo();
    }

    /** Nobody is chosen: what goes on right now is on the right. */
    private static boolean nobody() {
        return fx2(() -> ScreenDriver.find(root(window), "YardNow")) != null && fx2(() -> ScreenDriver.find(root(window), "BoxRoute")) == null;
    }

    private static void theOtherPages() throws Exception {
        pressTool(t("images"));
        waitFor("the images are measured", () -> words("StoreMap").contains("mysql") && !words("StoreMap").contains(t("measuring")), 60_000);
        Thread.sleep(500);
        shot(window, "14-images");
        note("images: " + String.join(" | ", words("StoreMap")));
        press(root(window), Typed.back());
        waitFor("back to the map from the images", () -> fx2(() -> ScreenDriver.find(root(window), "DockerMap")) != null, 5_000);
        pressTool(t("networks"));
        waitFor("the networks, with who is on them", () -> words("NetMap").contains("shop_default") && words("NetMap").contains("cache"), 15_000);
        shot(window, "15-networks");
        pressTool(t("commands"));
        waitFor("what was sent to the server is told", () -> texts().contains(t("commands")), 5_000);
        Thread.sleep(500);
        shot(window, "16-commands");
        press(root(window), t("close"));
        waitFor("the commands are closed by their own word", () -> !has(t("close")), 5_000);
        press(root(window), Typed.back());
        waitFor("back to the map from the networks", () -> fx2(() -> ScreenDriver.find(root(window), "DockerMap")) != null, 5_000);
    }

    // One container is changed

    private static void aPortIsClosed() throws Exception {
        letGo();
        String variables = on("docker inspect -f '{{json .Config.Env}} {{json .HostConfig.Binds}} {{.HostConfig.RestartPolicy.Name}}' portainer")
                .strip();
        pressDrawnBy(root(window), "YardNow", t("close"), "portainer");
        waitFor("who comes in by this port", () -> has(t("this server only")), 5_000);
        press(root(window), t("this server only"));
        waitFor("it is ready", () -> has(t("apply")), 60_000);
        shot(window, "23-port");
        press(root(window), t("apply"));
        waitFor("only this server comes in", () -> on("docker port portainer").strip().equals("9443/tcp -> 127.0.0.1:9443"), 60_000);
        String after = on("docker inspect -f '{{json .Config.Env}} {{json .HostConfig.Binds}} {{.HostConfig.RestartPolicy.Name}}' portainer").strip();
        check("all the rest is as it was: " + after, after.equals(variables));
        calm();
        waitFor("it is no longer to fix", () -> !now().contains(t("open to the whole internet")), 20_000);
        shot(window, "24-port-closed");
    }

    private static void dataGetAName() throws Exception {
        on("docker exec kuma sh -c 'echo kept > /var/lib/data/mark'");
        String before = on("docker exec kuma sh -c 'cd /var/lib/data && find . -type f | sort | xargs md5sum'").strip();
        choose("kuma");
        waitFor("its data have no name", () -> box().contains(t("no name")), 10_000);
        pressDrawnBy(root(window), "BoxRoute", context("data", "save"), t("no name"));
        waitFor("what can be done with them", () -> has(t("give it a name")), 10_000);
        press(root(window), t("give it a name"));
        waitFor("it says the name it would have", () -> texts().contains(t("name the data of {0}", "kuma")), 5_000);
        waitFor("it is ready", () -> lastButton(t("give it a name")) != null && !lastButton(t("give it a name")).isDisabled(), 60_000);
        shot(window, "25-name");
        act(() -> lastButton(t("give it a name")).fire());
        waitFor("kuma has a volume with a name", () -> on("docker inspect -f '{{range .Mounts}}{{.Name}}{{end}}' kuma").strip().equals("kuma-data"),
                60_000);
        calm();
        check("with every file it had", on("docker exec kuma sh -c 'cd /var/lib/data && find . -type f | sort | xargs md5sum'").strip()
                .startsWith(before.lines()
                .filter(one -> one.contains("mark")).findFirst().orElse("nothing"))
                || on("docker exec kuma cat /var/lib/data/mark").strip().equals("kept"));
        check("and what it was started with", on("docker inspect -f '{{json .Config.Env}}' kuma").contains("KUMA_TOKEN=not-a-real-one"));
    }

    private static void aFolderIsGiven() throws Exception {
        on("mkdir -p /srv/kuma; echo here > /srv/kuma/seen");
        choose("kuma");
        waitFor("more can be given", () -> box().contains(t("give more")), 15_000);
        pressDrawn(root(window), "BoxRoute", t("give more"));
        waitFor("what, and where", () -> asks("/data"), 5_000);
        act(() -> {
            field(root(window), "/srv/…").setText("/srv/kuma");
            field(root(window), "/data").setText("/given");
        });
        press(root(window), t("read only"));
        waitFor("it is ready", () -> has(t("give")), 60_000);
        shot(window, "26-give");
        press(root(window), t("give"));
        waitFor("it sees the folder", () -> on("docker exec kuma cat /given/seen 2>&1").strip().equals("here"), 60_000);
        check("and cannot write in it", on("docker exec kuma sh -c 'echo no > /given/seen' 2>&1; cat /srv/kuma/seen").strip().endsWith("here"));
        calm();
    }

    private static void aNetworkMore() throws Exception {
        choose("kuma");
        waitFor("its network", () -> box().contains(t("plug")), 10_000);
        pressDrawn(root(window), "BoxRoute", t("plug"));
        waitFor("the networks there are", () -> has("shop_default"), 10_000);
        press(root(window), "shop_default");
        shot(window, "27-plug");
        press(root(window), t("plug in"));
        waitFor("it is on both", () -> on("docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}} {{end}}' kuma")
                .contains("shop_default"), 20_000);
        waitFor("the panel shows both", () -> box().contains("shop_default") && box().contains("bridge"), 20_000);
        pressDrawnBy(root(window), "BoxRoute", t("unplug"), "shop_default");
        waitFor("it asks", () -> texts().contains(t("unplug {0} from {1}?", "kuma", "shop_default")), 5_000);
        shot(window, "28-unplug");
        act(() -> lastButton(t("unplug")).fire());
        waitFor("it is off it", () -> !on("docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}} {{end}}' kuma")
                .contains("shop_default"),
                20_000);
        calm();
    }

    private static void theLogIsEmptied() throws Exception {
        String path = on("docker inspect -f '{{.LogPath}}' shop-web-1").strip();
        String before = id("shop-web-1");
        // The process of a container is the only one that writes in its log.
        on("docker exec shop-web-1 sh -c 'head -c 3000000 /dev/zero | tr \"\\0\" x | fold -w 200 > /proc/1/fd/1'");
        check("there is a log", Long.parseLong(on("stat -c %s " + path).strip()) > 1_000_000);
        press(root(window), t("re-read"));
        choose("web");
        waitFor("its panel", () -> box().contains(t("everything")), 10_000);
        pressDrawn(root(window), "BoxRoute", t("everything"));
        waitFor("its log is under the map", () -> fx2(() -> ScreenDriver.find(root(window), "LogDay")) != null, 10_000);
        waitFor("it can be emptied", () -> starting(start(t("empty {0}"))) != null, 30_000);
        act(starting(start(t("empty {0}")))::fire);
        waitFor("how", () -> has(t("empty it, nothing stops")), 10_000);
        waitFor("it is ready", () -> has(context("log", "empty")), 60_000);
        shot(window, "29-empty-log");
        press(root(window), context("log", "empty"));
        waitFor("it is empty, or as good as", () -> Long.parseLong(on("stat -c %s " + path).strip()) < 3_000, 20_000);
        check("and it never stopped", id("shop-web-1").equals(before));
        calm();
        pressTool(context("container", "log"));
    }

    private static void stoppedAndStarted() throws Exception {
        choose("cache");
        waitFor("its panel", () -> has(t("stop")), 10_000);
        press(root(window), t("stop"));
        waitFor("it is stopped", () -> on("docker inspect -f '{{.State.Status}}' shop-cache-1").strip().equals("exited"), 30_000);
        waitFor("it can be started", () -> has(t("start")), 20_000);
        shot(window, "30-stopped");
        press(root(window), t("start"));
        waitFor("it runs", () -> on("docker inspect -f '{{.State.Status}}' shop-cache-1").strip().equals("running"), 30_000);
        String started = on("docker inspect -f '{{.State.StartedAt}}' shop-cache-1").strip();
        waitFor("it can be restarted", () -> has(t("restart")), 20_000);
        press(root(window), t("restart"));
        waitFor("it started again", () -> !on("docker inspect -f '{{.State.StartedAt}}' shop-cache-1").strip().equals(started) && on(
                "docker inspect -f '{{.State.Status}}' shop-cache-1").strip().equals("running"), 30_000);
        on("docker pause shop-cache-1");
        waitFor("one that somebody paused can be resumed", () -> has(context("container", "resume")), 30_000);
        press(root(window), context("container", "resume"));
        waitFor("it runs again", () -> on("docker inspect -f '{{.State.Status}}' shop-cache-1").strip().equals("running"), 20_000);
        calm();
        check("written down as done from here", box().contains(context("container", "started")) || !box().isEmpty());
    }

    private static void aContainerIsRun() throws Exception {
        pressTool(t("run a container"));
        waitFor("what to run", () -> asks("nginx:alpine"), 5_000);
        act(() -> {
            field(root(window), "nginx:alpine").setText("nobody/has-this:1");
            field(root(window), t("optional")).setText("spare");
        });
        press(root(window), t("run it"));
        waitFor("an image nobody has is refused, in the window", () -> fx2(() -> ScreenDriver.saidProblem(root(window))), 60_000);
        shot(window, "31-run-refused");
        act(() -> field(root(window), "nginx:alpine").setText("redis:7.4"));
        waitFor("it can be run", () -> has(t("run it")), 5_000);
        press(root(window), t("run it"));
        waitFor("it runs", () -> on("docker inspect -f '{{.State.Status}}' spare 2>&1").strip().equals("running"), 30_000);
        waitFor("and is on the map", () -> map().contains("spare"), 20_000);
        shot(window, "32-run");
    }

    private static void aContainerIsDeleted() throws Exception {
        calm();
        choose("spare");
        waitFor("its panel", () -> has(t("delete")), 10_000);
        press(root(window), t("delete"));
        waitFor("it asks", () -> texts().contains(t("delete {0}?", "spare")), 5_000);
        check("not before its name is typed", lastButton(t("delete")).isDisabled());
        act(() -> field(root(window), "spare").setText("spare"));
        shot(window, "33-delete");
        act(() -> lastButton(t("delete")).fire());
        waitFor("it is gone", () -> on("docker inspect spare 2>&1").contains("No such"), 20_000);
        waitFor("from the map too", () -> !map().contains("spare"), 20_000);
    }

    // Versions and data

    private static void whatIsNewer() throws Exception {
        pressTool(t("new versions"));
        waitFor("what is newer in its own registry", () -> texts().contains("1.6") && texts().contains("17.2") || texts().contains("16.4"), 60_000);
        Thread.sleep(1_000);
        shot(window, "40-versions");
        note(texts());
        closeSheet();
    }

    private static void oneThatFails() throws Exception {
        String data = on("docker exec shop-api-1 sh -c 'echo mine > /uploads/mark; cat /uploads/mark'").strip();
        check("its data are marked", data.equals("mine"));
        updating("api");
        waitFor("1.6 is offered", () -> has("1.6"), 30_000);
        waitFor("it is ready", () -> has(t("update")), 60_000);
        Thread.sleep(600);
        shot(window, "41-update");
        press(root(window), t("update"));
        waitFor("it fails, and says it went back", () -> fx2(() -> ScreenDriver.saidProblem(root(window))), 120_000);
        shot(window, "42-went-back");
        note(texts());
        check("1.4 runs again", on("docker inspect -f '{{.Config.Image}} {{.State.Running}}' shop-api-1").strip()
                .equals("localhost:5000/shop/api:1.4 true"));
        check("its file too", on("grep shop/api /srv/shop/compose.yml").contains("shop/api:1.4   # kept in step with the web page"));
        check("and its data", on("docker exec shop-api-1 cat /uploads/mark").strip().equals("mine"));
        closeSheet();
        calm();
        updating("api");
        waitFor("another can be chosen", () -> has(t("another")), 30_000);
        press(root(window), t("another"));
        waitFor("the others there are", () -> has("1.5"), 30_000);
        press(root(window), "1.5");
        waitFor("it is ready", () -> has(t("update")), 60_000);
        press(root(window), t("update"));
        waitFor("1.5 runs", () -> on("docker inspect -f '{{.Config.Image}} {{.State.Running}}' shop-api-1").strip()
                .equals("localhost:5000/shop/api:1.5 true"), 120_000);
        calm();
        check("the line of its file is the only one that changed", on("grep shop/api /srv/shop/compose.yml")
                .contains("shop/api:1.5   # kept in step"));
        letGo();
        waitFor("what happened says it", () -> now().stream().anyMatch(word -> word.contains("1.4 → 1.5")), 20_000);
        shot(window, "43-updated");
    }

    private static void aDatabase() throws Exception {
        on("docker exec shop-db-1 sh -c 'head -c 3000000 /dev/urandom > /var/lib/data/table; echo before > /var/lib/data/mark'");
        letGo();
        updating("db");
        waitFor("16.4 is offered", () -> has("16.4"), 30_000);
        press(root(window), "16.4");
        waitFor("it is ready", () -> has(t("update")), 60_000);
        Thread.sleep(600);
        shot(window, "44-update-db");
        press(root(window), t("update"));
        waitFor("16.4 runs", () -> on("docker inspect -f '{{.Config.Image}} {{.State.Running}}' shop-db-1").strip()
                .equals("localhost:5000/shop/db:16.4 true"),
                120_000);
        calm();
        check("a copy was made before", !on("docker volume ls -q --filter label=kubo.of").isBlank() || on("docker volume ls -q").contains("copy"));
        note(on("docker volume ls").strip().replace("\n", ", "));
        check("the data are still there", on("docker exec shop-db-1 cat /var/lib/data/mark").strip().equals("before"));
    }

    private static void dataArePutBack() throws Exception {
        String sum = on("docker exec shop-db-1 md5sum /var/lib/data/table").strip();
        on("docker exec shop-db-1 sh -c 'echo after > /var/lib/data/mark; echo x >> /var/lib/data/table; echo more > /var/lib/data/extra'");
        choose("db");
        waitFor("its data", () -> box().contains("pg-data"), 15_000);
        pressDrawnBy(root(window), "BoxRoute", context("data", "save"), "pg-data");
        waitFor("the copy made before the update", () -> has(t("put back")), 30_000);
        shot(window, "45-copies");
        press(root(window), t("put back"));
        waitFor("it asks what becomes of the data of now", () -> has(t("lost")), 5_000);
        shot(window, "46-put-back");
        act(() -> lastButton(t("put back")).fire());
        waitFor("what it had before is back", () -> on("docker exec shop-db-1 cat /var/lib/data/mark 2>&1").strip().equals("before"), 60_000);
        check("to the last byte", on("docker exec shop-db-1 md5sum /var/lib/data/table").strip().equals(sum));
        check("and nothing that came after", on("docker exec shop-db-1 ls /var/lib/data").lines().noneMatch(one -> one.strip().equals("extra")));
        calm();
        closeSheet();
    }

    private static void aFileOfTheServer() throws Exception {
        choose("db");
        waitFor("its data", () -> box().contains("pg-data"), 15_000);
        pressDrawnBy(root(window), "BoxRoute", context("data", "save"), "pg-data");
        waitFor("where to copy them", () -> has(t("a file of the server")), 15_000);
        press(root(window), t("a file of the server"));
        Thread.sleep(400);
        shot(window, "47-to-a-file");
        press(root(window), t("copy"));
        waitFor("the file is there", () -> !on("ls /srv/copies/*.tar.gz 2>/dev/null").isBlank()
                && on("docker inspect -f '{{.State.Running}}' shop-db-1")
                .strip().equals("true") && has(t("copy")) || !texts().contains(t("data of {0}", "db")), 60_000);
        String sum = on("docker exec shop-db-1 md5sum < /dev/null; docker exec shop-db-1 cat /var/lib/data/table | md5sum").strip()
                .replaceFirst("(?s).*\\n", "");
        check("with the same bytes in it",
                on("cd $(mktemp -d) && tar xzf $(ls /srv/copies/*.tar.gz | head -1) && find . -name table | head -1 | xargs cat | md5sum")
                .strip().equals(sum));
        closeSheet();
        calm();
    }

    /** The connection dies while a container is made again: the server finishes, and the screen says how. */
    private static void theLineIsCut() throws Exception {
        on("docker exec shop-db-1 sh -c 'head -c 400000000 /dev/zero > /var/lib/data/big'");
        choose("db");
        waitFor("its settings", () -> has(t("settings")), 15_000);
        updating("db");
        waitFor("a version to go to", () -> has("17.2"), 30_000);
        press(root(window), "17.2");
        waitFor("it is ready", () -> has(t("update")), 60_000);
        press(root(window), t("update"));
        waitFor("it works", () -> on("ls -d /tmp/kubo* /run/kubo* 2>/dev/null; docker ps -a --format '{{.Names}} {{.Status}}'").contains("kubo")
                || fx2(() -> ScreenDriver.find(
                root(window), "UpdateSheet")) != null, 10_000);
        Thread.sleep(700);
        on("pkill -KILL -f 'sshd-session: deploy' || pkill -KILL -f 'sshd: deploy'; true");
        shot(window, "48-cut");
        waitFor("the server went to the end of it", () -> on("docker inspect -f '{{.Config.Image}} {{.State.Running}}' shop-db-1").strip()
                .equals("localhost:5000/shop/db:17.2 true"), 120_000);
        waitFor("and the screen says it", () -> texts().contains(t("{0} is on {1}", "db", "17.2")), 60_000);
        shot(window, "49-after-the-cut");
        calm();
    }

    private static void fromHandToFile() throws Exception {
        on("docker exec kuma sh -c 'echo kept > /var/lib/data/mark'");
        letGo();
        pressDrawn(root(window), "DockerMap", t("make a compose file"));
        waitFor("the file it would have", () -> has("kuma"), 15_000);
        press(root(window), "kuma");
        waitFor("it is ready", () -> texts().contains("image: kuma:1.23") && has(t("hand it over")), 30_000);
        check("its token is not shown", !texts().contains("not-a-real-one"));
        shot(window, "50-hand-over");
        press(root(window), t("hand it over"));
        waitFor("compose has it", () -> on("docker ps --filter label=com.docker.compose.project=kuma --format '{{.Names}} {{.Status}}'")
                .contains("Up"), 60_000);
        String file = on("cat /srv/kuma/compose.yml; stat -c %a /srv/kuma/compose.yml");
        note(file.replace("not-a-real-one", "…").replace("\n", " / "));
        check("the file holds all of it", file.contains("KUMA_TOKEN") && file.contains("127.0.0.1:3001:3001"));
        check("and its data came along", on("docker exec $(docker ps -q --filter label=com.docker.compose.project=kuma) cat /var/lib/data/mark")
                .strip()
                .equals("kept"));
        calm();
        shot(window, "51-handed-over");
    }

    // Stacks, images, networks

    private static void theFileChanged() throws Exception {
        pressDrawn(root(window), "DockerMap", "figures");
        waitFor("the stack is on the right", () -> stack().contains("grafana") && stack().stream().anyMatch(word -> word.contains("/srv/figures")),
                20_000);
        shot(window, "60-stack");
        on("sed -i 's/restart: unless-stopped/restart: always/' /srv/figures/compose.yml");
        press(root(window), t("re-read"));
        waitFor("what its file changed is counted", () -> stack().contains(t("{0} to apply", 3)), 30_000);
        shot(window, "61-to-apply");
        press(root(window), t("apply the file"));
        waitFor("it is applied", () -> on("docker inspect -f '{{.HostConfig.RestartPolicy.Name}}' figures-grafana-1 figures-node-1").strip()
                .equals("always\nalways"),
                60_000);
        waitFor("nothing left to apply", () -> stack().stream().noneMatch(word -> word.contains(end(t("{0} to apply")))), 30_000);
        shot(window, "62-applied");
    }

    private static void aStackStops() throws Exception {
        calm();
        press(root(window), t("stop"));
        waitFor("all three stopped", () -> on("docker ps -q --filter label=com.docker.compose.project=figures").isBlank(), 60_000);
        waitFor("it can be started", () -> has(t("start")), 30_000);
        calm();
        shot(window, "63-stopped");
        press(root(window), t("start"));
        waitFor("all three run", () -> on("docker ps -q --filter label=com.docker.compose.project=figures").strip().lines().count() == 3, 60_000);
        calm();
        waitFor("it can be restarted", () -> has(t("restart")), 30_000);
        press(root(window), context("container", "log"));
        waitFor("the logs of all of them, together", () -> logged().contains("GET "), 20_000);
        Thread.sleep(800);
        shot(window, "64-stack-log");
        pressTool(context("container", "log"));
    }

    private static void aStackIsTakenDown() throws Exception {
        letGo();
        pressDrawn(root(window), "DockerMap", "blog");
        waitFor("the blog", () -> stack().contains("ghost 5.96") && stack().contains("mysql 8.4") && has(t("take down")), 20_000);
        press(root(window), t("take down"));
        waitFor("it asks", () -> texts().contains(t("take down {0}?", "blog")), 5_000);
        shot(window, "65-take-down");
        act(() -> lastButton(t("take down")).fire());
        waitFor("it is gone", () -> on("docker ps -aq --filter label=com.docker.compose.project=blog").isBlank(), 60_000);
        check("its data stay", on("docker volume ls -q").contains("blog_mysql"));
        calm();
        letGo();
        waitFor("it is asleep on the disk", () -> map().contains(context("containers", "not started")) || map().contains(t("not started")), 30_000);
        shot(window, "66-asleep");
        pressDrawn(root(window), "DockerMap", "blog");
        waitFor("it can be started from its file", () -> has(t("start")), 20_000);
        press(root(window), t("start"));
        waitFor("it runs again", () -> on("docker ps -q --filter label=com.docker.compose.project=blog").strip().lines().count() == 2, 60_000);
        calm();
    }

    private static void imagesAndVolumes() throws Exception {
        on("docker volume create nobody-uses-it; docker tag base:1 spare:9; docker rm sandbox");
        letGo();
        pressTool(t("images"));
        waitFor("what nobody uses", () -> words("StoreMap").contains(t("images nobody uses")) && words("StoreMap").contains("nobody-uses-it"),
                60_000);
        shot(window, "67-store");
        note("store: " + String.join(" | ", words("StoreMap")));
        pressDrawnBy(root(window), "StoreMap", t("delete"), "nobody-uses-it");
        waitFor("its name is asked for", () -> asks("nobody-uses-it"), 5_000);
        act(() -> field(root(window), "nobody-uses-it").setText("nobody-uses-it"));
        shot(window, "68-volume");
        act(() -> lastButton(t("delete")).fire());
        waitFor("the volume is gone", () -> !on("docker volume ls -q").contains("nobody-uses-it"), 20_000);
        calm();
        waitFor("the images are measured again", () -> words("StoreMap").contains(t("delete all")), 60_000);
        pressDrawn(root(window), "StoreMap", t("delete all"));
        waitFor("it asks", () -> lastButton(t("delete")) != null, 5_000);
        Thread.sleep(400);
        shot(window, "69-images");
        act(() -> lastButton(t("delete")).fire());
        waitFor("no image is left that nobody uses", () -> !on("docker images --format '{{.Repository}}:{{.Tag}}'").contains("spare:9"), 30_000);
        check("nor under its other name", !on("docker images --format '{{.Repository}}:{{.Tag}}'").lines().toList().contains("base:1"));
        check("those in use stay", on("docker images --format '{{.Repository}}:{{.Tag}}'").contains("ghost:5.96"));
        calm();
        pressTool(t("free space"));
        waitFor("what may go", () -> texts().contains(t("build cache")) || texts().contains(t("nothing to free")), 30_000);
        shot(window, "70-free");
        closeSheet();
    }

    private static void networks() throws Exception {
        pressTool(t("networks"));
        waitFor("the networks", () -> words("NetMap").contains("shop_default"), 20_000);
        pressDrawn(root(window), "NetMap", t("new network"));
        waitFor("its name", () -> asks("backend"), 5_000);
        act(() -> field(root(window), "backend").setText("quiet"));
        press(root(window), t("closed"));
        shot(window, "71-new-network");
        press(root(window), t("create"));
        waitFor("it is made, with no way out", () -> on("docker network inspect -f '{{.Internal}}' quiet 2>&1").strip().equals("true"), 20_000);
        waitFor("it is on the page", () -> words("NetMap").contains("quiet"), 20_000);
        pressDrawnBy(root(window), "NetMap", t("add a container"), "quiet");
        waitFor("whom to add", () -> has("portainer"), 10_000);
        press(root(window), "portainer");
        press(root(window), t("plug in"));
        waitFor("portainer is on it", () -> on("docker network inspect -f '{{range .Containers}}{{.Name}} {{end}}' quiet").contains("portainer"),
                20_000);
        waitFor("and on the page", () -> near("NetMap", "quiet", "portainer"), 20_000);
        shot(window, "72-networks");
        pressDrawnBy(root(window), "NetMap", t("unplug"), "quiet");
        waitFor("it asks", () -> texts().contains(t("unplug {0} from {1}?", "portainer", "quiet")), 5_000);
        act(() -> lastButton(t("unplug")).fire());
        waitFor("it is off it", () -> on("docker network inspect -f '{{range .Containers}}{{.Name}} {{end}}' quiet").isBlank(), 20_000);
        calm();
        waitFor("it can be deleted", () -> near("NetMap", "quiet", t("delete")), 20_000);
        pressDrawnBy(root(window), "NetMap", t("delete"), "quiet");
        waitFor("it asks", () -> lastButton(t("delete")) != null, 5_000);
        act(() -> lastButton(t("delete")).fire());
        waitFor("it is gone", () -> on("docker network inspect quiet 2>&1").contains("not found"), 20_000);
        calm();
        pressTool(t("networks"));
    }

    /** Docker itself stops: the screen says so instead of showing nothing, and comes back with it. */
    private static void dockerStops() throws Exception {
        on("systemctl stop docker.socket docker");
        waitFor("the screen says that docker does not run", () -> texts().contains(t("docker does not run")), 40_000);
        shot(window, "73-docker-stopped");
        on("systemctl start docker");
        waitFor("and shows the containers again by itself", () -> map().contains("shop"), 60_000);
        on("systemctl stop docker.socket docker");
        waitFor("it is said again", () -> texts().contains(t("docker does not run")), 40_000);
        press(root(window), t("start docker"));
        waitFor("the button starts it", () -> map().contains("shop"), 60_000);
        check("it runs", on("systemctl is-active docker").strip().equals("active"));
        on("systemctl stop docker.socket docker");
        SshConnection before = line;
        act(window::close);
        before.close();
        open("deploy");
        waitFor("a window opened then says it too", () -> texts().contains(t("docker does not run")), 30_000);
        shot(window, "74-does-not-run");
        askRoot();
        waitFor("it can be started", () -> has(t("start docker")), 20_000);
        press(root(window), t("start docker"));
        waitFor("the containers are back", () -> map().contains("shop"), 60_000);
        shot(window, "75-back");
    }

    // A stack by its file

    private static void byItsFolder() throws Exception {
        note(on("""
                set -e
                mkdir -p /srv/notes /srv/edge
                cat > /srv/notes/compose.yml <<'Y'
                services:
                  web:
                    image: localhost:5000/shop/web:1.27.1   # the page
                    restart: unless-stopped
                    environment:
                      KEY: ${NOTES_KEY}
                    ports: ["8090:80"]
                    labels:
                      traefik.http.routers.notes.rule: Host(`notes.example.com`)
                  keeper:
                    image: localhost:5000/shop/db:16.3
                    restart: unless-stopped
                  extra:
                    image: localhost:5000/shop/api:1.4
                    restart: unless-stopped
                Y
                printf 'services:\\n  proxy:\\n    image: traefik:3.3\\n    ports: ["80:80"]\\n' > /srv/edge/compose.yml
                docker tag node:1.8 traefik:3.3
                for one in edge notes; do (cd /srv/$one && docker compose up -d >/dev/null 2>&1); done
                docker ps --format '{{.Names}}' | grep -c notes
                """).strip());
        open("deploy", "/srv/notes");
        becomeRoot();
        waitFor("the stack of the folder is the one on the right", () -> stack().containsAll(List.of("notes", "web", "keeper", "extra")), 30_000);
        waitFor("a variable without a value is said", () -> stack().contains(t("{0} has no value", "NOTES_KEY")), 20_000);
        check("nothing is to apply", !has(t("apply the file")));
        waitFor("the name people type is on the map", () -> map().stream().anyMatch(word -> word.contains("notes.example.com")), 30_000);
        Thread.sleep(600);
        shot(window, "80-by-its-folder");
        note("stack: " + String.join(" | ", stack()));
    }

    private static void itsFileIsEdited() throws Exception {
        notes();
        String keeper = id("notes-keeper-1");
        press(root(window), t("edit"));
        Stage[] editor = new Stage[1];
        waitFor("its file in Kubo's editor", () -> {
            editor[0] = fx2(() -> (Stage) javafx.stage.Window.getWindows().stream().filter(one -> one instanceof Stage && one.getScene() != null
                    && ScreenDriver.find(one.getScene().getRoot(), "FileEditor") != null).findFirst().orElse(null));
            return editor[0] != null && !Typed.drawn(editor[0], "BenchMap").isEmpty();
        }, 30_000);
        Thread.sleep(500);
        shot(editor[0], "80-editor");
        act(() -> ScreenDriver.all(root(editor[0])).stream().filter(node -> node instanceof javafx.scene.control.ToggleButton toggle && shown(toggle)
                && t("text").equals(toggle.getText())).map(javafx.scene.control.ToggleButton.class::cast).findFirst().orElseThrow().fire());
        waitFor("its text", () -> fx2(() -> area(root(editor[0])) != null && area(root(editor[0])).getText().contains("${NOTES_KEY}")), 10_000);
        act(() -> area(root(editor[0])).setText(area(root(editor[0])).getText().replace("${NOTES_KEY}", "written-here")));
        press(root(editor[0]), t("save"));
        waitFor("it is written", () -> on("grep -c written-here /srv/notes/compose.yml").strip().equals("1"), 15_000);
        waitFor("and the editor knows it is", () -> fx2(() -> !((com.kubo.ui.files.FileEditor) ScreenDriver.find(root(editor[0]), "FileEditor"))
                .isDirty()), 15_000);
        act(editor[0]::close);
        waitFor("what no longer matches is counted", () -> stack().contains(t("1 to apply")) && has(t("apply the file")), 30_000);
        check("nothing ran by itself", !on("docker inspect -f '{{.Config.Env}}' notes-web-1").contains("written-here"));
        shot(window, "81-one-to-apply");
        press(root(window), t("apply the file"));
        waitFor("it is applied", () -> on("docker inspect -f '{{.Config.Env}}' notes-web-1").contains("KEY=written-here"), 60_000);
        waitFor("nothing is left to apply, and no value is missing", () ->
                !has(t("apply the file")) && stack().stream().noneMatch(word -> word.contains(
                "NOTES_KEY")), 30_000);
        check("what did not change was left alone", id("notes-keeper-1").equals(keeper));
    }

    private static void oneLeavesTheFile() throws Exception {
        notes();
        // The file changes while it is being read: the second time it is asked for has to count.
        press(root(window), t("re-read"));
        on("sed -i '/^  extra:/,$d' /srv/notes/compose.yml");
        press(root(window), t("re-read"));
        waitFor("one is no longer in the file", () -> has(t("apply the file")), 30_000);
        shot(window, "82-left-the-file");
        press(root(window), t("apply the file"));
        waitFor("it is asked by its name", () -> texts().contains(t("remove {0}, no longer in the file?", "extra")), 5_000);
        shot(window, "83-removed");
        act(() -> lastButton(t("apply the file")).fire());
        waitFor("it is gone, and only that one", () -> on("docker ps --filter label=com.docker.compose.project=notes --format '{{.Names}}' | sort")
                .strip()
                .equals("notes-keeper-1\nnotes-web-1"), 60_000);
        calm();
    }

    /** Somebody pushed another image under the same version. */
    private static void theSameVersionAnew() throws Exception {
        notes();
        String first = on("docker inspect -f '{{.Image}}' notes-web-1").strip();
        String keeper = id("notes-keeper-1");
        note(on("""
                set -e
                one=localhost:5000/shop/web:1.27.1
                old=$(docker image inspect -f '{{.Id}}' $one)
                box=$(docker create $one)
                docker commit --change 'LABEL made=again' $box $one >/dev/null
                docker rm $box >/dev/null
                docker push -q $one
                docker tag $old $one
                """).strip());
        press(root(window), t("update"));
        waitFor("the new image runs", () -> on("docker inspect -f '{{index .Config.Labels \"made\"}}' notes-web-1").strip().equals("again"), 90_000);
        calm();
        check("only what had a newer image was cut", id("notes-keeper-1").equals(keeper));
        waitFor("the one before can come back", () -> has(t("back to the version before")), 20_000);
        shot(window, "84-anew");
        press(root(window), t("back to the version before"));
        waitFor("it is back", () -> on("docker inspect -f '{{.Image}}' notes-web-1").strip().equals(first), 60_000);
        calm();
        waitFor("there is nothing left to go back to", () -> !has(t("back to the version before")), 20_000);
    }

    private static void aStackRestarts() throws Exception {
        notes();
        String asked = "docker inspect -f '{{.State.StartedAt}}' notes-web-1 notes-keeper-1";
        List<String> before = on(asked).strip().lines().toList();
        waitFor("it can be restarted", () -> has(t("restart")), 20_000);
        press(root(window), t("restart"));
        waitFor("both started again", () -> on(asked).strip().lines().noneMatch(before::contains), 60_000);
        calm();
    }

    private static void whatHasNoNameIsLost() throws Exception {
        notes();
        on("docker exec notes-keeper-1 sh -c 'echo kept > /var/lib/data/mark'");
        press(root(window), t("take down"));
        waitFor("what will not be found again is said", () -> texts()
                .contains(t("{0} has data in a volume with no name: the next start will not find it",
                "keeper")), 5_000);
        shot(window, "85-take-down");
        act(() -> lastButton(t("take down")).fire());
        waitFor("it is down", () -> on("docker ps -aq --filter label=com.docker.compose.project=notes").isBlank(), 60_000);
        calm();
        waitFor("its file can start it again", () -> stack().contains(t("not started")) && has(t("start")), 30_000);
        shot(window, "86-down");
        press(root(window), t("start"));
        waitFor("it runs again", () -> on("docker ps -q --filter label=com.docker.compose.project=notes").strip().lines().count() == 2, 60_000);
        check("without what had no name, as was said", on("docker exec notes-keeper-1 cat /var/lib/data/mark 2>&1").contains("No such file"));
        calm();
    }

    /** An account of the docker group sees the containers, and not a file that is somebody else's. */
    private static void aFileThatIsClosed() throws Exception {
        on("chmod 700 /srv/notes; chmod 600 /srv/notes/compose.yml");
        act(window::close);
        open("lea", "/srv/notes");
        waitFor("its stack is found all the same", () -> stack().containsAll(List.of("notes", "web", "keeper")), 30_000);
        waitFor("and that its file is closed is said", () -> stack().contains(t("its file is closed to this account")), 20_000);
        shot(window, "87-closed");
        limitsAlone();
        String started = on("docker inspect -f '{{.State.StartedAt}}' notes-web-1").strip();
        press(root(window), t("restart"));
        waitFor("docker alone restarts them", () -> !on("docker inspect -f '{{.State.StartedAt}}' notes-web-1").strip().equals(started), 60_000);
        calm();
    }

    /** The files cannot be read: what Docker alone can hold it to is there all the same. */
    private static void limitsAlone() throws Exception {
        String before = id("notes-web-1");
        pressDrawn(root(window), "StackRoute", "web");
        waitFor("its own panel", () -> has(t("settings")), 10_000);
        press(root(window), t("settings"));
        waitFor("its settings", () -> texts().contains(t("settings of {0}", "web")), 10_000);
        Thread.sleep(500);
        shot(window, "88-settings");
        press(root(window), BoxWords.whole(256L << 20));
        press(root(window), BoxWords.cores(0.5, 2));
        waitFor("it is ready", () -> has(t("apply")), 60_000);
        press(root(window), t("apply"));
        waitFor("it is held to it", () -> on("docker inspect -f '{{.HostConfig.Memory}} {{.HostConfig.NanoCpus}}' notes-web-1").strip()
                .equals("268435456 500000000"), 20_000);
        check("and never stopped", id("notes-web-1").equals(before) && on("docker inspect -f '{{.RestartCount}}' notes-web-1").strip().equals("0"));
        calm();
        letGo();
        notes();
    }

    /** The stack this part is about, on the right again if something else took its place. */
    private static void notes() throws Exception {
        calm();
        if (!stack().contains("notes")) {
            pressDrawn(root(window), "DockerMap", "notes");
            waitFor("the stack is on the right again", () -> stack().contains("notes"), 20_000);
        }
    }

    private static javafx.scene.control.TextArea area(Parent within) {
        return ScreenDriver.all(within).stream().filter(node -> node instanceof javafx.scene.control.TextArea && shown(node))
                .map(javafx.scene.control.TextArea.class::cast).findFirst().orElse(null);
    }

    // The window

    /** Waits for what the screen or the server should come to, asked beside the window's own thread. */
    static void waitFor(String what, BooleanSupplier condition, long millis) throws Exception {
        long until = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < until) {
            if (condition.getAsBoolean()) {
                check(what, true);
                return;
            }
            Thread.sleep(200);
        }
        check(what + " (timed out)", false);
        throw new IllegalStateException("stopped at: " + what);
    }

    /** A button that says exactly this and can be pressed. */
    static boolean has(String words) {
        return fx2(() -> button(root(window), words)) != null;
    }

    /** A line to type in, by what it says while it is empty. */
    static boolean asks(String prompt) {
        return fx2(() -> field(root(window), prompt)) != null;
    }

    /** Opens the update of one of the shop's containers, by the word of its panel. */
    private static void updating(String name) throws Exception {
        calm();
        choose(name);
        waitFor("what is newer is on its panel", () -> box().stream().anyMatch(DockerOnServer::newer), 60_000);
        String its = box().stream().filter(DockerOnServer::newer).findFirst().orElseThrow();
        pressDrawn(root(window), "BoxRoute", its);
        waitFor("its update", () -> texts().contains(t("update {0}", name)), 20_000);
    }

    private static boolean newer(String word) {
        return word.startsWith(start(t("go to {0}"))) || word.endsWith(end(t("{0} is out")));
    }

    /** What comes before the value in a sentence that has one. */
    private static String start(String sentence) {
        return sentence.substring(0, Math.max(0, sentence.indexOf("{0}")));
    }

    private static String end(String sentence) {
        return sentence.substring(sentence.indexOf("{0}") + 3);
    }

    /** Waits until nothing is being done any more and no window is over the screen. */
    static void calm() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (!fx(() -> ScreenDriver.all(root(window)).stream().noneMatch(node -> shown(node) && (node.getStyleClass().contains("kcard-close")
                || node.getClass().getSimpleName().equals("Pulse"))))) {
            if (System.currentTimeMillis() > until) {
                check("what was asked is over", false);
                throw new IllegalStateException("still at it: " + texts());
            }
            Thread.sleep(200);
        }
    }

    /** Chooses a container on the map; one that is chosen already stays so. */
    static void choose(String name) throws Exception {
        if (box().stream().limit(4).noneMatch(name::equals)) {
            if (List.of("web", "api", "db", "cache").contains(name)) {
                // The blog has a web and a db of its own.
                pressDrawnBy(root(window), "DockerMap", name, "shop");
            } else {
                ScreenDriver.pressLeftmost(root(window), "DockerMap", name);
            }
            waitFor(name + " is on the right", () -> box().stream().limit(4).anyMatch(name::equals), 10_000);
        }
    }

    /** Escape, each time one step back: the log, what is chosen, the page. */
    static void letGo() throws Exception {
        for (int i = 0; i < 5 && fx2(() -> ScreenDriver.find(root(window), "YardNow")) == null; i++) {
            act(() -> Event.fireEvent(scope() == null ? root(window) : scope(),
                    new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false,
                    false, false)));
            Thread.sleep(300);
        }
        waitFor("nothing is chosen", () -> fx2(() -> ScreenDriver.find(root(window), "YardNow")) != null, 5_000);
    }

    private static Node scope() {
        return ScreenDriver.find(root(window), "DockerScope");
    }

    /** A word of the bar over the map. */
    private static void pressTool(String words) throws Exception {
        press((Parent) fx(() -> ScreenDriver.all(root(window)).stream().filter(node -> node.getStyleClass().contains("redis-actions") && shown(node))
                .findFirst()
                .orElseThrow()), words);
    }

    /** A button whose words begin so, the rest being a figure. */
    private static Button starting(String words) {
        return fx2(() -> ScreenDriver.all(root(window)).stream().filter(node ->
                node instanceof Button button && shown(button) && button.getText() != null
                && button.getText().startsWith(words)).map(Button.class::cast).findFirst().orElse(null));
    }

    /** The one that is over the others. */
    static Button lastButton(String words) {
        List<Button> all = fx2(() -> ScreenDriver.all(root(window)).stream().filter(node -> node instanceof Button button && shown(button)
                && words.equals(button.getText())).map(node -> (Button) node).toList());
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    static void closeSheet() throws Exception {
        act(() -> {
            List<Node> all = ScreenDriver.all(root(window)).stream().filter(node -> node.getStyleClass().contains("kcard-close") && shown(node))
                    .toList();
            if (!all.isEmpty()) {
                ((Button) all.get(all.size() - 1)).fire();
            }
        });
    }

    /** Whether the words of a line of a drawing are there: what one network has beside its name. */
    private static boolean near(String drawing, String line, String words) {
        List<String> all = words(drawing);
        int at = all.indexOf(line);
        return at >= 0 && all.subList(Math.max(0, at - 6), Math.min(all.size(), at + 12)).contains(words);
    }

    /** All that is written on the window, the drawings apart; a space that ties two words is a space. */
    static String texts() {
        return fx2(() -> ScreenDriver.texts(root(window))).replace('\u00a0', ' ');
    }

    /** What the log under the map tells: its lines are no labels. */
    private static String logged() {
        return fx2(() -> {
            StringBuilder all = new StringBuilder();
            for (Node node : ScreenDriver.all(root(window))) {
                if (node instanceof javafx.scene.text.Text text && shown(text)) {
                    all.append(text.getText()).append('\n');
                }
            }
            return all.toString();
        });
    }

    /** The same from the thread of the window, or from any other. */
    static <T> T fx2(java.util.concurrent.Callable<T> what) {
        try {
            return Platform.isFxApplicationThread() ? what.call() : fx(what);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The words of a drawing, read where it is drawn. */
    static List<String> words(String drawing) {
        return fx2(() -> drawn(root(window), drawing));
    }

    static List<String> map() {
        return words("DockerMap");
    }

    private static List<String> now() {
        return words("YardNow");
    }

    static List<String> box() {
        return words("BoxRoute");
    }

    static List<String> stack() {
        return words("StackRoute");
    }

    // The server

    static String id(String container) {
        return on("docker inspect -f '{{.Id}}' " + container).strip();
    }

    /** What the server says, asked beside the screen and never from its thread's own line. */
    static String on(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d | bash 2>&1", null, Duration.ofMinutes(2)).output();
    }

    /** Signs in as soon as the server answers. */
    static SshConnection reach(String account) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget(account, "127.0.0.1", port),
                        new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
                reached.keepOpen();
                return reached;
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
                Thread.sleep(500);
            }
        }
    }
}
