package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.button;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.drawn;
import static com.kubo.ui.files.ScreenDriver.field;
import static com.kubo.ui.files.ScreenDriver.fieldOf;
import static com.kubo.ui.files.ScreenDriver.find;
import static com.kubo.ui.files.ScreenDriver.fx;
import static com.kubo.ui.files.ScreenDriver.note;
import static com.kubo.ui.files.ScreenDriver.press;
import static com.kubo.ui.files.ScreenDriver.pressDrawn;
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.KuboApp;
import com.kubo.connection.ssh.BadLine;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.i18n.Words;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.ClickMap;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.LogLines;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.ui.packages.PackageShelves.Pick;
import com.kubo.ui.packages.PackageShelves.Subject;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

/**
 * The packages screen in the window of a throwaway server, whose apt really works: read without root then with it,
 * looked for, installed, removed, put back, held, its sources changed, its settings put aside, something that fails and
 * is finished, the line cut while apt works, the server restarted, and a server without systemd. What the screen says
 * is compared with what the server has.
 *
 * <p>Run with {@code gradlew packagesTest}, which needs Docker, a screen, and the internet for the corrections of the
 * system. Pictures and result.txt in build/reports/packages-test.
 */
public final class PackagesOnServer {

    private static final String LIST = "PackagesList";
    private static final String PICTURE = "PackagePicture";
    private static final String SOURCES = "SourcesPicture";
    private static final String HISTORY = "PackageHistory";

    private static final String IMAGE = "kubo-packages-ubuntu";
    private static final int PORT = 2351;
    /** What apt has to download comes from the internet: a slow line is no fault of Kubo. */
    private static final int DOWNLOAD = 900_000;

    /** What is tried apart from the rest, on a server of its own, so that all of it is over sooner. */
    private enum Part {
        READS, CHANGES, BREAKS, BARE;

        String server() {
            return "kubo-packages-" + name().toLowerCase(Locale.ROOT);
        }

        int port() {
            return PORT + ordinal();
        }
    }

    private static Part part;
    private static BadLine between;

    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static Server server;
    private static Stage stage;

    private PackagesOnServer() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            image(Path.of(args[1]));
            Runtime.getRuntime().halt(ScreenDriver.together(PackagesOnServer.class, Part.values(), args[0], args[1]));
        }
        part = Part.valueOf(args[2]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            start();
            admin = reach(part.port());
            admin.keepOpen();
            open();
            if (part == Part.READS) {
                withoutRoot();
            }
            withRoot();
            switch (part) {
                case READS -> {
                    looksFor();
                    sources();
                    history();
                }
                case CHANGES -> {
                    corrects();
                    settingsAside();
                    goesBack();
                    tidies();
                    automates();
                }
                case BREAKS -> {
                    failsThenEnds();
                    lineCut();
                    restarts();
                }
                case BARE -> withoutSystemd();
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
            if (stage != null) {
                shot(stage, "99-where-it-stopped");
            }
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
            }
        }
        note(part + ": " + ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    // What is tried

    private static void open() throws Exception {
        between = new BadLine(part.port());
        SshConnection connection = reach(between.port());
        stage = fx(() -> {
            Stage made = new Stage();
            KuboWindow window = KuboWindow.install(made, new StackPane());
            Scene scene = new Scene(window, 1365, 767, Color.web("#0a0a0f"));
            scene.getStylesheets().add(KuboApp.STYLESHEET);
            made.setScene(scene);
            ServerDeck deck = new ServerDeck(made, () -> { });
            window.setContent(deck);
            made.show();
            deck.start(connection);
            return made;
        });
        server = Servers.first();
        waitFor("the main window", () -> server.root() != null, 30_000);
        act(() -> server.openScreen("packages"));
        waitFor("the packages are read", () -> scope() != null && !book().here().isEmpty() && quiet(), 60_000);
    }

    /** A simple account sees what is there and what waits; what runs on it is not said to be known. */
    private static void withoutRoot() throws Exception {
        check("what runs is not known, and said so", list().contains(t("the services: {0}", t("needs root"))));
        check("until when the system is corrected", texts(scope()).contains("Ubuntu 24.04"));
        check("corrections wait", !book().updates().isEmpty() && list().contains(t("all together")));
        check("those nobody updates are apart", list().contains(t("nobody updates them")) && list().contains("shop-loose"));
        shot(stage, "01-simple-account");
    }

    private static void withRoot() throws Exception {
        pressListed(t("read as root"));
        waitFor("the password is asked for", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        act(() -> ScreenDriver.password(root(stage)).setText(DataLab.PASSWORD));
        press(root(stage), t("go ahead as root"));
        waitFor("nothing needs root any more", () -> quiet() && !list().contains(t("the services: {0}", t("needs root"))), 60_000);
        check("read as root is not offered any more", !list().contains(t("read as root")));
        check("what runs is known", book().uses().read() || part == Part.BARE);
        shot(stage, "02-as-root");
    }

    /** One is found by its name, installed, known, then removed. */
    private static void looksFor() throws Exception {
        seek("htop");
        waitFor("found in the sources", () -> list().contains("htop") && list().contains(t("in the sources")), 20_000);
        pressListed("htop");
        waitFor("what it would do is known", () -> button(scope(), t("install")) != null
                && picture().stream().anyMatch(words -> words.contains("libnl")), 20_000);
        shot(stage, "03-found");
        press(scope(), t("install"));
        agree(t("install"));
        waitFor("installed", () -> has("htop") && quiet(), DOWNLOAD);
        waitFor("it is the one that is picked", () -> button(scope(), t("reinstall")) != null, 20_000);
        seek("");
        shot(stage, "04-installed");
        press(scope(), t("remove"));
        waitFor("it is asked first", () -> button(card("ChangeCard"), t("remove")) != null, 20_000);
        shot(stage, "05-remove");
        press(card("ChangeCard"), t("remove"));
        waitFor("removed", () -> !has("htop") && quiet(), 60_000);
        check("the server says so too", !sudo("dpkg-query -W -f '${Status}' htop 2>&1").contains("ok installed"));
    }

    private static void sources() throws Exception {
        press(scope(), t("sources"));
        waitFor("whom they come from", () -> onScreen(SOURCES).stream().anyMatch(words -> words.contains("archive.ubuntu.com")), 20_000);
        shot(stage, "06-sources");
        String all = "cat /etc/apt/sources.list.d/*; ls /etc/apt/sources.list.d /etc/apt/keyrings";
        String before = sudo(all);
        press(scope(), t("add a source"));
        waitFor("the card", () -> card("SourceCard") != null, 5_000);
        act(() -> field(card("SourceCard"), "https://download.example.com/linux/ubuntu").setText("http://127.0.0.1:9/shop"));
        act(() -> field(card("SourceCard"), "stable").setText("noble"));
        act(() -> field(card("SourceCard"), "main").setText("main"));
        act(() -> field(card("SourceCard"), "example").setText("nowhere"));
        press(card("SourceCard"), t("add and read it"));
        waitFor("one that does not answer is refused, and says why", () -> ScreenDriver.saidProblem(card("SourceCard")), 60_000);
        shot(stage, "07-refused");
        check("and nothing of it is left", sudo(all).equals(before));
        press(card("SourceCard"), t("cancel"));
        String shop = onScreen(SOURCES).stream().filter(words -> words.contains("/opt/shop")).findFirst().orElse("/opt/shop");
        pressDrawn(scope(), SOURCES, shop);
        waitFor("the one of the shop", () -> button(scope(), "shop.list") != null, 5_000);
        press(scope(), t("turn off"));
        waitFor("it says who gets nothing new any more", () -> card("ConfirmCard") != null
                && texts(card("ConfirmCard")).contains("shop-api"), 5_000);
        shot(stage, "08-turn-off");
        press(card("ConfirmCard"), t("turn off"));
        waitFor("off", () -> quiet() && button(scope(), t("turn on")) != null, 30_000);
        check("on the server too", sudo("cat /etc/apt/sources.list.d/shop.list").startsWith("#"));
        press(scope(), t("turn on"));
        waitFor("on again, and asked what it has", () -> quiet() && book().updates().stream().anyMatch(update -> update.has("shop-api")),
                90_000);
        check("as it was", sudo("cat /etc/apt/sources.list.d/shop.list").startsWith("deb "));
    }

    private static void history() throws Exception {
        press(scope(), t("history"));
        waitFor("what apt did", () -> onScreen(HISTORY).contains("htop"), 5_000);
        check("by whom", onScreen(HISTORY).stream().anyMatch(words -> words.contains("deploy")));
        shot(stage, "09-history");
        press(scope(), t("history"));
    }

    /** One correction, with what runs on it. */
    private static void corrects() throws Exception {
        check("openssl waits", waits("libssl3t64"));
        String former = version("libssl3t64");
        choose(new Pick(Subject.UPDATE, book().updates().stream().filter(update -> update.has("libssl3t64")).findFirst().orElseThrow().name()));
        shot(stage, "03-one-update");
        press(scope(), t("install it"));
        waitFor("what runs on it is said", () -> button(card("ChangeCard"), t("update")) != null, 30_000);
        shot(stage, "04-asked");
        press(card("ChangeCard"), t("update"));
        waitFor("apt is at work", PackagesOnServer::atWork, 10_000);
        Thread.sleep(1_500);
        shot(stage, "05-at-work");
        waitFor("it is in place", () -> !atWork(), DOWNLOAD);
        Thread.sleep(600);
        List<String> written = written();
        check("what apt wrote is shown to its end", inSight().contains(written.get(written.size() - 1)));
        shot(stage, "06-in-place");
        check("another version is there", !version("libssl3t64").equals(former));
        waitFor("it does not wait any more", () -> quiet() && !waits("libssl3t64"), 30_000);
        note("still on a former version: " + book().stale().stream().map(stale -> stale.unit()).toList());
        check("what still runs on the former one is said", book().stale().isEmpty() || list().contains(t("to restart")));
        shot(stage, "07-after");
    }

    /** The settings of the server were changed by hand: the new ones are put aside, compared and chosen. */
    private static void settingsAside() throws Exception {
        choose(new Pick(Subject.UPDATE, "shop-agent"));
        press(scope(), t("install it"));
        agree(t("update"));
        waitFor("updated", () -> quiet() && !waits("shop-agent") && !book().report().asides().isEmpty(), 60_000);
        check("at its new version", version("shop-agent").equals("1.1"));
        check("the settings of the server stay", sudo("cat /etc/shop-agent.conf").contains("workers = 8"));
        check("a line for them", list().contains(t("settings put aside")));
        String aside = book().report().asides().get(0).path();
        choose(new Pick(Subject.ASIDE, aside));
        waitFor("the two are compared", () -> picture().stream().anyMatch(words -> words.contains("workers = 8")), 15_000);
        shot(stage, "08-settings-aside");
        press(scope(), t("keep mine"));
        waitFor("chosen", () -> quiet() && book().report().asides().isEmpty(), 30_000);
        check("the other is gone", sudo("ls " + aside + " 2>&1").contains("No such file"));
    }

    private static void goesBack() throws Exception {
        choose(new Pick(Subject.PACK, "shop-agent"));
        waitFor("its other versions", () -> picture().contains(t("other versions")), 15_000);
        pressDrawn(scope(), PICTURE, "1.0");
        waitFor("asked", () -> button(card("ChangeCard"), t("put back")) != null, 20_000);
        shot(stage, "09-put-back");
        press(card("ChangeCard"), t("put back"));
        waitFor("back at its former version", () -> quiet() && book().pack("shop-agent").version().equals("1.0"), 60_000);
        check("on the server too", version("shop-agent").equals("1.0"));
        check("and it stays there", sudo("apt-mark showhold").contains("shop-agent"));
        choose(new Pick(Subject.PACK, "shop-agent"));
        waitFor("the screen says so", () -> picture().contains(t("is not taken")), 15_000);
        shot(stage, "10-held");
        pressDrawn(scope(), PICTURE, t("take them again"));
        waitFor("followed again", () -> quiet() && !book().pack("shop-agent").held(), 30_000);
        check("by apt", !sudo("apt-mark showhold").contains("shop-agent"));
    }

    /** What nothing needs any more, and what was left of what is gone. */
    private static void tidies() throws Exception {
        choose(new Pick(Subject.SPARE));
        waitFor("what it weighs", () -> picture().contains("cowsay"), 10_000);
        shot(stage, "11-spare");
        press(scope(), t("remove them"));
        agree(t("remove"));
        waitFor("gone", () -> quiet() && !has("cowsay") && book().spare().isEmpty(), 60_000);
        choose(new Pick(Subject.SETTINGS));
        press(scope(), t("delete them"));
        waitFor("asked too", () -> card("ChangeCard") != null && texts(card("ChangeCard")).contains("memcached"), 20_000);
        Thread.sleep(2_000);
        shot(stage, "12-leftovers");
        TextField typed = field(card("ChangeCard"), "");
        if (button(card("ChangeCard"), t("delete")) == null && typed != null) {
            act(() -> typed.setText("memcached"));
        }
        agree(t("delete"));
        waitFor("nothing is left of it", () -> quiet() && book().leftovers().isEmpty(), 60_000);
        check("the server says so too", !sudo("dpkg -l").contains("rc  memcached"));
    }

    /** What does it is not there: it comes first, then it is turned on. */
    private static void automates() throws Exception {
        pressListed(t("automate"));
        waitFor("what does it is asked for first", () -> button(card("ChangeCard"), t("install")) != null, 30_000);
        press(card("ChangeCard"), t("cancel"));
        check("somebody who closes the card asked for nothing", card("ChangeCard") == null && of("afterwards") == null);
        pressListed(t("automate"));
        waitFor("asked again", () -> button(card("ChangeCard"), t("install")) != null, 30_000);
        shot(stage, "13-automate");
        press(card("ChangeCard"), t("install"));
        waitFor("then it is on", () -> quiet() && book().report().habits().secured(), DOWNLOAD);
        check("on the server", sudo("cat /etc/apt/apt.conf.d/20auto-upgrades").contains("Unattended-Upgrade \"1\""));
        shot(stage, "14-automatic");
        pressListed(t("turn off"));
        waitFor("and off again", () -> quiet() && !book().report().habits().secured(), 30_000);
    }

    private static void failsThenEnds() throws Exception {
        install("shop-broken");
        waitFor("it did not go to its end", () -> quiet() && !book().half().isEmpty(), 60_000);
        check("and says so", texts(scope()).contains(Words.context("work", "failed")));
        check("with the words of what stopped it", String.join("\n", written()).contains("/srv/shop is missing"));
        shot(stage, "03-failed");
        sudo("mkdir -p /srv/shop");
        press(scope(), t("finish it"));
        waitFor("asked", () -> button(card("ChangeCard"), t("finish it")) != null, 20_000);
        shot(stage, "04-finish");
        press(card("ChangeCard"), t("finish it"));
        waitFor("finished", () -> quiet() && book().half().isEmpty() && has("shop-broken"), 60_000);
        check("the server says so too", sudo("dpkg --audit").isBlank());
    }

    /** What apt does goes on without Kubo, and is followed again from where it was. */
    private static void lineCut() throws Exception {
        install("shop-slow");
        waitFor("it is at work", () -> written().contains("step 2"), 40_000);
        between.refuse(true);
        between.cut();
        waitFor("the line is said to be cut, and that it goes on", () -> picture().contains(t("the line was cut, it goes on there")), 15_000);
        shot(stage, "05-line-cut");
        Thread.sleep(3_000);
        between.refuse(false);
        waitFor("it is followed again to its end", () -> has("shop-slow") && quiet(), 60_000);
        check("with nothing missing nor twice", written().stream().filter(line -> line.matches("step \\d+")).toList().equals(
                IntStream.range(0, 12).mapToObj(i -> "step " + i).toList()));
        check("it was installed once", sudo("grep -c 'status installed shop-slow' /var/log/dpkg.log").strip().equals("1"));
        shot(stage, "06-followed-again");
    }

    /** The server that asks to restart does, and comes back in the same window. */
    private static void restarts() throws Exception {
        sudo("echo '*** System restart required ***' > /run/reboot-required; echo linux-image-6.8.0-90-generic > /run/reboot-required.pkgs");
        press(scope(), t("re-read"));
        waitFor("the server is to restart", () -> quiet() && book().serverWaits() && list().contains(t("the server")), 30_000);
        choose(new Pick(Subject.SERVER));
        shot(stage, "07-server-waits");
        press(scope(), t("restart the server"));
        waitFor("asked first", () -> card("ConfirmCard") != null, 5_000);
        shot(stage, "08-restart");
        String before = born();
        press(card("ConfirmCard"), t("restart"));
        waitFor("the card goes", () -> card("ConfirmCard") == null, 20_000);
        waitFor("the server went and came back", () -> !born().isEmpty() && !born().equals(before), 90_000);
        waitFor("the line opens again by itself", () -> server.line().up() && scope() != null, 60_000);
        waitFor("and it does not ask for it any more", () -> quiet() && !book().serverWaits(), 60_000);
        shot(stage, "09-restarted");
    }

    /** Nothing starts services here, and nothing is said of them that is not so. */
    private static void withoutSystemd() throws Exception {
        check("no service is said to wait for a restart", book().stale().isEmpty());
        install("htop");
        waitFor("installed", () -> has("htop") && quiet(), DOWNLOAD);
        shot(stage, "03-installed");
        choose(new Pick(Subject.PACK, "nginx"));
        waitFor("what is known of one", () -> button(scope(), t("reinstall")) != null && picture().contains(t("commands")), 15_000);
        shot(stage, "04-nginx");
    }

    // The screen

    private static Parent scope() {
        return stage == null ? null : (Parent) find(root(stage), "PackagesScope");
    }

    private static Object of(String name) {
        Parent scope = scope();
        if (scope == null) {
            throw new IllegalStateException("the packages are not in front any more: was the window used meanwhile?");
        }
        try {
            return fieldOf(scope, name);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static PackageBook book() {
        return (PackageBook) of("book");
    }

    private static boolean has(String name) {
        Pack pack = book().pack(name);
        return pack != null && pack.here();
    }

    private static boolean waits(String name) {
        return book().updates().stream().anyMatch(update -> update.has(name));
    }

    /** A card over the screen, null when there is none of that name. */
    private static Parent card(String name) {
        return scope() == null ? null : (Parent) find(scope(), name);
    }

    /** Presses its line in the list: a long list does not have to be scrolled to it first. */
    private static void choose(Pick pick) throws Exception {
        act(() -> {
            PackagesList list = ((PackagesScope) scope()).list();
            if (!list.has(pick)) {
                throw new IllegalStateException("no " + pick + " in the list");
            }
            list.choose(pick);
        });
        double[] at = fx(() -> ((PackagesScope) scope()).list().at(pick));
        act(() -> {
            PackagesList list = ((PackagesScope) scope()).list();
            Event.fireEvent(list, ScreenDriver.clickOn(list, at[0], at[1]));
        });
        waitFor(pick + " is picked", () -> pick.equals(of("chosen")), 3_000);
    }

    private static void seek(String words) throws Exception {
        act(() -> ((TextField) of("find")).setText(words));
    }

    /** Looks for it in the sources and has it installed. */
    private static void install(String name) throws Exception {
        seek(name);
        waitFor(name + " is offered", () -> list().contains(name), 20_000);
        pressListed(name);
        waitFor("it can be installed", () -> button(scope(), t("install")) != null, 20_000);
        press(scope(), t("install"));
        agree(t("install"));
        seek("");
    }

    /** Goes through the card, unless there was nothing to ask. */
    private static void agree(String verb) throws Exception {
        waitFor(verb + ": asked, or at work", () -> button(card("ChangeCard"), verb) != null || atWork(), 30_000);
        if (card("ChangeCard") != null) {
            press(card("ChangeCard"), verb);
        }
        waitFor("begun", () -> card("ChangeCard") == null, 10_000);
    }

    /** Nothing asked for is still going on, and its answer was read. */
    private static boolean quiet() {
        return of("doing") == null && !(boolean) of("reading") && !(boolean) of("trusting") && !atWork();
    }

    private static boolean atWork() {
        Object working = of("working");
        try {
            return working != null && fieldOf(working, "ended") == null;
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    /** What the list says, from its top to its end. */
    private static List<String> list() {
        try {
            Set<String> all = new LinkedHashSet<>();
            for (double from = 0; from <= height(); from += 250) {
                all.addAll(at(from));
            }
            return List.copyOf(all);
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    private static double height() throws Exception {
        return fx(() -> ((PackagesScope) scope()).list().content(((PackagesScope) scope()).list().getWidth()));
    }

    /** What the list says once it is scrolled there. */
    private static List<String> at(double from) throws Exception {
        java.lang.reflect.Method scroll = ClickMap.class.getDeclaredMethod("scrollTo", double.class);
        scroll.setAccessible(true);
        act(() -> {
            try {
                scroll.invoke(((PackagesScope) scope()).list(), from);
            } catch (ReflectiveOperationException changed) {
                throw new IllegalStateException(changed);
            }
        });
        return onScreen(LIST);
    }

    /** Presses these words of the list, wherever they are in it. */
    private static void pressListed(String words) throws Exception {
        waitFor("\"" + words + "\" is in the list", () -> list().contains(words), 10_000);
        for (double from = 0; from <= height(); from += 250) {
            if (at(from).contains(words)) {
                pressDrawn(scope(), LIST, words);
                return;
            }
        }
    }

    private static List<String> picture() {
        return onScreen(PICTURE);
    }

    private static List<String> onScreen(String drawing) {
        try {
            return fx(() -> scope() == null ? List.of() : drawn(scope(), drawing));
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    /** All that apt wrote. */
    private static List<String> written() {
        return List.copyOf(((LogLines) of("written")).getItems()).stream().map(LogLines.Line::text).toList();
    }

    /** What is in sight of it. */
    private static String inSight() {
        try {
            return fx(() -> texts((LogLines) of("written")));
        } catch (Exception gone) {
            throw new IllegalStateException(gone);
        }
    }

    // What the server says

    private static String version(String pack) {
        return sudo("dpkg-query -W -f '${Version}' " + pack).strip();
    }

    /** When its first process started, empty while it is down. */
    private static String born() {
        try {
            return DataLab.run(20, "docker", "inspect", "-f", "{{if .State.Running}}{{.State.StartedAt}}{{end}}", part.server()).strip();
        } catch (Exception down) {
            return "";
        }
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, Duration.ofMinutes(1)).output();
    }

    private static void image(Path folder) throws Exception {
        if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
    }

    /** A container on this computer's Docker, which starts with systemd unless it is the one without. */
    private static void start() throws Exception {
        DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
        if (part == Part.BARE) {
            DataLab.must(60, "docker", "run", "-d", "--name", part.server(), "--hostname", "shop-3", "-p", "127.0.0.1:" + part.port()
                    + ":22", IMAGE, "sh", "-c", "mkdir -p /run/sshd; exec /usr/sbin/sshd -D");
            return;
        }
        // One that restarts stops its container: Docker starts it again.
        DataLab.must(60, "docker", "run", "-d", "--restart", "always", "--name", part.server(), "--hostname", "shop-1", "--privileged",
                "--cgroupns=private", "--tmpfs", "/run", "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + part.port() + ":22", IMAGE);
    }

    /** Signs in as soon as the server answers. */
    private static SshConnection reach(int port) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                return SshConnection.open(new SshTarget("deploy", "127.0.0.1", port),
                        new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
                Thread.sleep(500);
            }
        }
    }
}
