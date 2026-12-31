package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
import static com.kubo.ui.files.ScreenDriver.all;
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
import static com.kubo.ui.files.ScreenDriver.root;
import static com.kubo.ui.files.ScreenDriver.shot;
import static com.kubo.ui.files.ScreenDriver.shown;
import static com.kubo.ui.files.ScreenDriver.texts;
import static com.kubo.ui.files.ScreenDriver.waitFor;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.demo.Drawn;
import com.kubo.model.files.Place;
import com.kubo.model.files.RemoteEntry;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.BranchCamera;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * The files screen itself, on a throwaway server with sites, services, a program, a task and folders to walk: what each
 * folder is for, what a file holds seen beside the tree, weights, names narrowed as they are typed, going somewhere,
 * looking inside files, several entries at once, and the trash. What the screen says is compared with what the server
 * has.
 *
 * <p>Run with {@code gradlew filesTest}, which needs Docker and a screen. Pictures and result.txt in
 * build/reports/files-test.
 */
public final class FilesOnServer {

    private static final String IMAGE = "kubo-files-test";
    private static final int PORT = 2346;

    /** What is tried apart from the rest, on a server of its own, so that all of it is over sooner. */
    private enum Part {
        READS, CHANGES, TRASH;

        String server() {
            return "kubo-files-" + name().toLowerCase(Locale.ROOT);
        }

        int port() {
            return PORT + ordinal();
        }
    }

    private static Part part;

    /** What is asked beside the screen, to know what is true. */
    private static SshConnection admin;
    private static Stage stage;
    /** The other screens asked for, by their key. */
    private static final List<String> opened = new ArrayList<>();

    private FilesOnServer() {
    }

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[1]);
        if (args.length < 3) {
            image(folder);
            Runtime.getRuntime().halt(ScreenDriver.together(FilesOnServer.class, Part.values(), args[0], args[1]));
        }
        part = Part.valueOf(args[2]);
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            start();
            admin = reach();
            admin.keepOpen();
            note(sudo(Files.readString(folder.resolve("files.sh"))).strip());
            open();
            switch (part) {
                case READS -> {
                    uses();
                    glimpses();
                    weights();
                    narrows();
                    goes();
                    looksInside();
                    asRoot();
                }
                case CHANGES -> {
                    several();
                    many();
                }
                case TRASH -> {
                    throwsAway();
                    theTrash();
                    otherDisk();
                    trashOfRoot();
                }
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
            }
        }
        note(part + ": " + ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void open() throws Exception {
        SshConnection connection = reach();
        CommandService commands = new CommandService();
        RootSession rights = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
        Server server = fx(() -> Servers.direct(connection));
        act(() -> FilesWindow.open(connection, commands, () -> { }, rights).show());
        waitFor("the window", () -> Servers.window(server, "files") != null, 10_000);
        stage = Servers.window(server, "files");
        act(() -> {
            stage.setMaximized(false);
            stage.setWidth(1365);
            stage.setHeight(767);
            view().setOnScreen(opened::add);
        });
        waitFor("the home folder is open", () -> canvas().currentDirectory() != null
                && canvas().currentDirectory().path().equals("/home/deploy"), 20_000);
        waitFor("what the folders are for is read", () -> !view().places().all().isEmpty(), 20_000);
    }

    // What is tried

    /** What each folder is for, beside its name, and where that leads. */
    private static void uses() throws Exception {
        go("/srv");
        List<String> all = fx(() -> view().places().all().stream().map(place -> place.kind() + " " + place.name() + " "
                + place.path()).toList());
        note(String.join(", ", all));
        use("/srv/shop-web", t("site {0}", "shop.example.com"));
        use("/srv/shop-api", t("site {0}", "api.shop.example.com"));
        use("/srv/mailer", t("service {0}", "shop-mailer") + " " + com.kubo.i18n.Words.context("service", "failed"));
        use("/srv/preview", t("{0} on port {1}", "perl", "4173"));
        use("/srv/metrics", t("compose {0}", "metrics"));
        use("/srv/postgres", t("container {0}", "shop-db") + " " + com.kubo.i18n.Words.context("service", "stopped"));
        use("/srv/scripts", t("scheduled task"));
        use("/srv/drop", "");
        waitFor("they are drawn beside the names", () -> drawn(root(stage), "BranchCanvas").contains(t("site {0}",
                "shop.example.com")), 5_000);
        waitFor("a folder closed to this account is there", () -> drawn(root(stage), "BranchCanvas").contains("keys"), 5_000);
        check("in red, without a word", !drawn(root(stage), "BranchCanvas").contains(t("no access")));
        shot(stage, "01-what-folders-are-for");

        click("/srv/shop-api", false, false);
        waitFor("its details name the site and the service", () -> details().contains("api.shop.example.com")
                && details().contains("shop-api") && details().contains(t("service")), 10_000);
        check("the service is running, as it is", details().contains(com.kubo.i18n.Words.context("service", "running"))
                && sudo("systemctl is-active shop-api").strip().equals("active"));
        act(() -> rowSaying(t("service")).getOnMouseClicked().handle(null));
        check("and leads to it", opened.equals(List.of("services:shop-api.service")));
        String weight = sudo("du -xsb /srv/shop-api | cut -f1").strip();
        waitFor("what it weighs", () -> details().contains(com.kubo.ui.scope.Format.bytes(Long.parseLong(weight))), 15_000);
        shot(stage, "02-a-service");
    }

    private static void use(String path, String words) throws Exception {
        String said = fx(() -> canvas().entriesOf("/srv").stream().filter(entry -> entry.path().equals(path)).findFirst()
                .map(entry -> view().useOf(entry).words()).orElse("not there"));
        check(path + " is " + (words.isEmpty() ? "nothing known" : words) + (said.equals(words) ? "" : ", not " + said),
                said.equals(words));
    }

    /** What a file holds, beside the tree, without opening it. */
    private static void glimpses() throws Exception {
        act(() -> hidden().setSelected(true));
        go("/srv/shop-api");
        click("/srv/shop-api/pay.js", false, false);
        waitFor("the first lines", () -> glimpse().contains("// payment is asked here"), 10_000);
        click("/srv/shop-api/server.log", false, false);
        waitFor("a log is shown by its end", () -> glimpse().contains("INFO the last line") && details().contains(t("last lines")),
                10_000);
        check("its errors in red", fx(() -> all(view().details().glimpse()).stream().anyMatch(node -> node instanceof Text text
                && text.getText().contains("payment refused") && text.getFill().equals(BranchStyle.DENIED_TEXT))));
        shot(stage, "03-end-of-a-log");
        click("/srv/shop-api/.env", false, false);
        waitFor("settings are shown", () -> glimpse().contains("PORT=3000"), 10_000);
        check("without the values that are secret", glimpse().contains("SESSION_SECRET=") && !glimpse().contains("real-one"));
        click("/srv/shop-api/dump.bin", false, false);
        waitFor("what is no text is said so", () -> details().contains(t("not text")), 10_000);
        go("/srv/shop-web/public/img");
        click("/srv/shop-web/public/img/logo.png", false, false);
        waitFor("a picture is shown", () -> all(view().details().glimpse()).stream().anyMatch(node -> node instanceof ImageView image
                && image.getImage() != null && image.getImage().getWidth() == 16), 10_000);
        go("/home/deploy/.ssh");
        click("/home/deploy/.ssh/id_ed25519", false, false);
        waitFor("a key is not", () -> details().contains(t("shown only when opened")), 5_000);
        act(() -> hidden().setSelected(false));
    }

    /** A folder ordered by what everything in it weighs, folders included. */
    private static void weights() throws Exception {
        go("/srv/shop-api");
        List<String> truth = sudo("cd /srv/shop-api; du -xb --max-depth=1 --all | sort -rn | sed 1d | cut -f2 | grep -v '/[.]env'")
                .lines().map(line -> line.replaceFirst("^\\./", "")).toList();
        chip(t("size"));
        waitFor("in the order of the server", () -> names().equals(truth), 15_000);
        note(String.join(", ", truth));
        waitFor("a folder weighs what is under it", () -> canvas().weightOf("/srv/shop-api/logs").orElse(0L) >= 300_000, 10_000);
        check("the order stays", fx(FilesOnServer::names).equals(truth));
        shot(stage, "04-heaviest-first");
        chip(t("heaviest first"));
        chip(t("name"));
    }

    private static void narrows() throws Exception {
        go("/srv/drop");
        check("the keyboard is on the tree", fx(() -> stage.getScene().getFocusOwner()) == fx(FilesOnServer::canvas));
        type("t");
        type("w");
        waitFor("the folder is narrowed to what is typed", () -> names().equals(List.of("two.txt")), 3_000);
        check("and the first is picked", canvas().selectedEntry().path().equals("/srv/drop/two.txt"));
        key(KeyCode.BACK_SPACE, false);
        check("one letter back", fx(() -> names().size()) > 1);
        key(KeyCode.ESCAPE, false);
        check("whole again", fx(() -> names().size()) == fx(() -> canvas().entriesOf("/srv/drop").size()));
        waitFor("a name written in two colours is read whole", () -> Drawn.whole(ScreenDriver.canvas(canvas())).stream()
                .anyMatch(word -> word.text().equals("two.txt")), 5_000);
        key(KeyCode.HOME, false);
        key(KeyCode.DOWN, false);
        check("the arrows walk", canvas().selectedEntry().path().equals("/srv/drop/" + fx(FilesOnServer::names).get(1)));
        key(KeyCode.LEFT, false);
        check("back to the folder above", canvas().selectedEntry().path().equals("/srv/drop"));
    }

    /** A path written with the help of what is there, or a site picked. */
    private static void goes() throws Exception {
        key(KeyCode.L, true);
        waitFor("the card", () -> card("GoToCard") != null && input() != null, 5_000);
        Thread.sleep(300);
        shot(stage, "05-go-to");
        act(() -> input().setText("api.sh"));
        Thread.sleep(400);
        inField(KeyCode.ENTER);
        waitFor("a site leads to its folder", () -> card("GoToCard") == null && "/srv/shop-api".equals(at()), 10_000);

        type("/");
        waitFor("a slash starts a path", () -> card("GoToCard") != null && input() != null && input().getText().equals("/"), 5_000);
        act(() -> input().setText("/srv/shop-w"));
        waitFor("what is there is offered", () -> texts(card("GoToCard")).contains(t("site {0}", "shop.example.com")), 10_000);
        inField(KeyCode.TAB);
        check("and written", input().getText().equals("/srv/shop-web/"));
        waitFor("then what is in it", () -> texts(card("GoToCard")).contains("public")
                || said(card("GoToCard")).contains("public"), 10_000);
        act(() -> input().setText("/srv/shop-web/package.json"));
        inField(KeyCode.ENTER);
        waitFor("down to a file", () -> "/srv/shop-web/package.json".equals(at()), 10_000);
        key(KeyCode.L, true);
        waitFor("the card again", () -> card("GoToCard") != null && input() != null, 5_000);
        act(() -> input().setText("/srv/nowhere/at-all"));
        inField(KeyCode.ENTER);
        Thread.sleep(1_500);
        shot(stage, "06-nowhere");
        check("a path that is not there is said so", texts(root(stage)).contains(t("nothing at {0}", "/srv/nowhere/at-all")));
        act(() -> view().hideCard());
    }

    private static void looksInside() throws Exception {
        go("/srv/shop-api");
        act(() -> view().cardFor("/srv/shop-api", card -> FindForm.show(card, view(), RemoteEntry.folder("/srv/shop-api"), null)));
        press(t("text inside"));
        act(() -> field(root(stage), t("a word or a part of a line")).setText("payment"));
        int lines = Integer.parseInt(sudo("grep -rIFi payment /srv/shop-api | wc -l").strip());
        waitFor("the lines of the files that say it", () -> texts(root(stage)).contains(t("{0} lines", lines) + "  ·  "
                + t("{0} files", 2)), 15_000);
        shot(stage, "07-text-inside");
        act(() -> ((javafx.scene.control.Button) rowSaying("last payment")).fire());
        waitFor("one of them opens its file", () -> editor() != null, 10_000);
        waitFor("at its line", () -> all(root(editor())).stream().anyMatch(node -> node instanceof TextInputControl text
                && text.getText().contains("last payment") && text.getText().substring(0, text.getCaretPosition()).lines().count() >= 2),
                10_000);
        shot(editor(), "08-at-its-line");
        act(() -> editor().close());

        act(() -> view().cardFor("/srv", card -> FindForm.show(card, view(), RemoteEntry.folder("/srv"), null)));
        press(t("largest"));
        waitFor("the largest files", () -> said(root(stage)).contains("one .bin") && said(root(stage)).contains("dump .bin")
                && said(root(stage)).indexOf("one .bin") < said(root(stage)).lastIndexOf("dump .bin"), 15_000);
        shot(stage, "09-largest");
        sudo("sleep 1; echo x > /srv/drop/just-now.txt; chown deploy: /srv/drop/just-now.txt");
        press(t("changed last"));
        waitFor("and the last changed", () -> said(root(stage)).contains("just-now .txt"), 15_000);
        act(() -> view().closeCard());
    }

    /** As root, what was closed opens, and the same reading tells more. */
    private static void asRoot() throws Exception {
        becomeRoot();
        go("/srv/keys");
        waitFor("a closed folder opens", () -> names().equals(List.of("one")), 15_000);
        waitFor("and nothing says it is closed any more", () -> !drawn(root(stage), "BranchCanvas").contains(t("no access"))
                && !details().contains(t("no access")), 10_000);
        shot(stage, "10-as-root");
        go("/srv");
        use("/srv/shop-web", t("site {0}", "shop.example.com"));
        use("/srv/preview", t("{0} on port {1}", "perl", "4173"));
        act(() -> ((javafx.scene.control.ButtonBase) find(root(stage), "RootButton")).fire());
        waitFor("leaving asks for a word", () -> field(root(stage), t("LEAVE")) != null, 5_000);
        act(() -> field(root(stage), t("LEAVE")).setText(t("LEAVE")));
        press(t("leave root"));
        waitFor("root is left", () -> !view().elevated(), 5_000);
        click("/srv/keys", false, false);
        waitFor("and the folder is closed again", () -> details().contains(t("no access")), 10_000);
    }

    /** Several entries picked together, copied, moved, brought to this computer. */
    private static void several() throws Exception {
        go("/srv/drop");
        click("/srv/drop/one.txt", false, false);
        click("/srv/drop/five.txt", true, false);
        click("/srv/drop/folder", true, false);
        waitFor("three are picked", () -> said(view().details()).contains(t("{0} picked", 3)), 5_000);
        shot(stage, "20-three-picked");
        press(t("copy to…"));
        to("/srv/drop/copies", t("copy here"));
        check("their copies are there", ls("/srv/drop/copies").equals(List.of("five.txt", "folder", "one.txt"))
                && sudo("cat /srv/drop/copies/folder/deep/inside.txt").strip().equals("inside"));
        check("with their rights", sudo("stat -c '%a %U' /srv/drop/copies/five.txt").strip().equals("640 deploy"));

        go("/srv/drop");
        click("/srv/drop/three.txt", false, false);
        click("/srv/drop/two.txt", false, true);
        waitFor("shift takes what is between", () -> canvas().together().size() == 2, 5_000);
        press(t("move to…"));
        to("/srv/drop/moved", t("move here"));
        check("moved, and gone from where they were", ls("/srv/drop/moved").equals(List.of("three.txt", "two.txt"))
                && !ls("/srv/drop").contains("two.txt"));

        Path here = Files.createTempDirectory("kubo-files");
        act(() -> view().downloadPaths(new String[] {"/srv/drop/one.txt", "/srv/drop/folder"}, here));
        waitFor("two at once on this computer", () -> Files.exists(here.resolve("one.txt"))
                && Files.exists(here.resolve("folder/deep/inside.txt")), 20_000);
        quiet();
        shot(stage, "21-downloaded");
    }

    /** Five hundred files of one folder on a small screen, all at once. */
    private static void many() throws Exception {
        go("/srv/many");
        waitFor("all of them", () -> canvas().entriesOf("/srv/many").size() == 500, 15_000);
        type("0499");
        waitFor("one among them by a part of its name", () -> names().equals(List.of("report-2026-0499.csv")), 3_000);
        Thread.sleep(900);
        shot(stage, "22-one-of-500");
        key(KeyCode.ESCAPE, false);
        key(KeyCode.A, true);
        waitFor("all picked", () -> canvas().together().size() == 500, 5_000);
        shot(stage, "23-all-of-500");
        key(KeyCode.DELETE, false);
        waitFor("the card", () -> button(root(stage), t("to the trash")) != null, 5_000);
        long before = System.currentTimeMillis();
        press(t("to the trash"));
        waitFor("said, with the way back", () -> button(root(stage), t("put back")) != null, 40_000);
        note("500 files to the trash in " + (System.currentTimeMillis() - before) + " ms");
        check("the folder is empty", ls("/srv/many").isEmpty());
        check("all in the trash of the account", Integer.parseInt(sudo("ls /home/deploy/.local/share/Trash/files | wc -l").strip()) == 500);
        press(t("put back"));
        waitFor("back", () -> texts(root(stage)).contains(t("{0} entries back", 500)), 90_000);
        note("and back, " + (System.currentTimeMillis() - before) + " ms in all");
        check("each where it was", ls("/srv/many").size() == 500
                && sudo("cat /srv/many/report-2026-0321.csv").strip().equals("321"));
        waitFor("and in the tree", () -> canvas().entriesOf("/srv/many").size() == 500, 10_000);
    }

    /** To the trash and back, with the names people give. */
    private static void throwsAway() throws Exception {
        go("/srv/drop");
        String odd = "/srv/drop/it's 100% \"été\".txt";
        for (String path : List.of("/srv/drop/five.txt", odd, "/srv/drop/a\nb.txt", "/srv/drop/link-out", "/srv/drop/folder")) {
            String before = sudo("stat -c '%F %a %U %Y %s' " + quoted(path)).strip();
            click(path, false, false);
            key(KeyCode.DELETE, false);
            waitFor("the card asks", () -> button(root(stage), t("to the trash")) != null, 5_000);
            if (path.endsWith("folder")) {
                shot(stage, "30-to-the-trash");
            }
            press(t("to the trash"));
            waitFor("gone from the tree", () -> canvas().entriesOf("/srv/drop").stream().noneMatch(entry -> entry.path().equals(path)),
                    10_000);
            check("and from its folder", sudo("ls -d " + quoted(path) + " 2>/dev/null").isBlank());
            waitFor("with the way back", () -> button(root(stage), t("put back")) != null, 5_000);
            press(t("put back"));
            waitFor("back in the tree", () -> canvas().entriesOf("/srv/drop").stream().anyMatch(entry -> entry.path().equals(path)),
                    10_000);
            check("exactly as it was: " + path.replace('\n', '~'), sudo("stat -c '%F %a %U %Y %s' " + quoted(path)).strip().equals(before));
            quiet();
        }
        check("nothing is left in the trash", sudo("ls -A /home/deploy/.local/share/Trash/files /home/deploy/.local/share/Trash/info")
                .lines().filter(line -> !line.isBlank() && !line.endsWith(":")).findAny().isEmpty());
        check("what is not a link's stays", sudo("cat /etc/hostname").strip().equals("shop-1"));
    }

    private static void theTrash() throws Exception {
        for (String name : List.of("one.txt", "two.txt", "three.txt", "folder")) {
            away("/srv/drop/" + name);
        }
        sudo("echo again > /srv/drop/one.txt; chown deploy: /srv/drop/one.txt");
        press(t("trash"));
        waitFor("what was thrown away", () -> card("TrashCard") != null && texts(card("TrashCard")).contains(t("{0} entries", 4)), 10_000);
        shot(stage, "31-the-trash");
        check("each with where it was", said(card("TrashCard")).contains("three .txt") && texts(card("TrashCard")).contains("/srv/drop"));
        pressBeside("one.txt", t("put back"));
        waitFor("where something else is now, it is not put back", () -> texts(card("TrashCard")).contains(
                com.kubo.ui.Parts.lower(t("Something with this name is already there"))), 10_000);
        check("and the newer file is untouched", sudo("cat /srv/drop/one.txt").strip().equals("again"));
        shot(stage, "32-name-taken");
        pressBeside("three.txt", t("put back"));
        waitFor("another is back", () -> texts(card("TrashCard")).contains(t("{0} entries", 3)), 10_000);
        check("on the server", sudo("cat /srv/drop/three.txt").strip().equals("three"));
        pressBeside("two.txt", t("delete…"));
        waitFor("for good asks first", () -> texts(card("TrashCard")).contains(t("cannot be undone")), 5_000);
        press(t("delete for good"));
        waitFor("one less", () -> texts(card("TrashCard")).contains(t("{0} entries", 2)), 10_000);
        check("gone from the disk", !ls("/home/deploy/.local/share/Trash/files").contains("two.txt"));
        press(t("empty it…"));
        shot(stage, "33-empty-it");
        press(t("delete for good"));
        waitFor("the trash is empty", () -> texts(card("TrashCard")).contains(t("empty")) && button(card("TrashCard"), t("empty it…")) == null,
                10_000);
        check("on the server too", ls("/home/deploy/.local/share/Trash/files").isEmpty()
                && ls("/home/deploy/.local/share/Trash/info").isEmpty());
        check("and nothing else went", sudo("cat /srv/drop/one.txt").strip().equals("again") && ls("/srv/old").equals(List.of("old.txt")));
        act(() -> view().hideCard());
    }

    /** What is on another disk stays on it. */
    private static void otherDisk() throws Exception {
        go("/mnt/data");
        waitFor("another disk is said beside its folder", () -> view().places().at("/mnt/data").stream()
                .anyMatch(place -> place.kind() == Place.Kind.DISK), 10_000);
        away("/mnt/data/far.txt");
        check("its trash is at its top", ls("/mnt/data/.Trash-1000/files").equals(List.of("far.txt")));
        press(t("put back"));
        waitFor("back", () -> canvas().entriesOf("/mnt/data").stream().anyMatch(entry -> entry.name().equals("far.txt")), 10_000);
        check("where it was", sudo("cat /mnt/data/far.txt").strip().equals("far"));
        quiet();
        go("/srv/locked");
        click("/srv/locked/kept.txt", false, false);
        key(KeyCode.DELETE, false);
        Thread.sleep(500);
        check("what this account may not remove is not offered", button(root(stage), t("to the trash")) == null);
        act(() -> view().closeCard());
    }

    private static void trashOfRoot() throws Exception {
        becomeRoot();
        go("/srv/locked");
        away("/srv/locked/kept.txt");
        check("in the trash of root", ls("/root/.local/share/Trash/files").equals(List.of("kept.txt")));
        press(t("put back"));
        waitFor("back", () -> canvas().entriesOf("/srv/locked").stream().anyMatch(entry -> entry.name().equals("kept.txt")), 10_000);
        check("still root's", sudo("stat -c '%U %a' /srv/locked/kept.txt").strip().equals("root 644"));
        quiet();
        go("/mnt/data");
        go("/mnt");
        click("/mnt/data", false, false);
        key(KeyCode.DELETE, false);
        waitFor("the card", () -> button(root(stage), t("to the trash")) != null, 5_000);
        press(t("to the trash"));
        waitFor("a disk is not thrown away", () -> texts(root(stage)).contains(t("a disk is mounted there")), 10_000);
        shot(stage, "34-a-disk");
        check("nothing of it moved", sudo("cat /mnt/data/far.txt").strip().equals("far"));
        act(() -> view().closeCard());

        go("/srv/old");
        click("/srv/old/old.txt", false, false);
        key(KeyCode.DELETE, false);
        press(t("for good…"));
        press(t("delete it"));
        waitFor("for good, past the trash", () -> texts(root(stage)).contains(t("deleted  {0}", "/srv/old/old.txt")), 10_000);
        check("it is gone", ls("/srv/old").isEmpty() && ls("/root/.local/share/Trash/files").isEmpty());
    }

    // The screen

    private static FilesView view() {
        return (FilesView) find(root(stage), "FilesView");
    }

    private static BranchCanvas canvas() {
        return view().canvas();
    }

    private static ToggleButton hidden() {
        return (ToggleButton) private_(view(), "hiddenToggle");
    }

    private static String at() {
        return canvas().selectedEntry() == null ? null : canvas().selectedEntry().path();
    }

    /** The names shown in the folder open last, in their order. */
    private static List<String> names() {
        BranchTree tree = (BranchTree) private_(canvas(), "tree");
        return tree.column(tree.size() - 1).visible.stream().map(RemoteEntry::name).toList();
    }

    private static String details() {
        return texts(view().details());
    }

    private static String glimpse() {
        return said(view().details().glimpse());
    }

    /** Every word of a panel, those of its drawn lines of text included. */
    private static String said(Parent within) {
        return within == null ? "" : all(within).stream().filter(ScreenDriver::shown).filter(Text.class::isInstance)
                .map(node -> ((Text) node).getText()).collect(Collectors.joining(" "));
    }

    private static Parent card(String simpleName) {
        return (Parent) find(root(stage), simpleName);
    }

    private static TextInputControl input() {
        return (TextInputControl) all(card("GoToCard")).stream().filter(TextInputControl.class::isInstance).findFirst().orElse(null);
    }

    private static void inField(KeyCode code) throws Exception {
        act(() -> Event.fireEvent(input(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false)));
    }

    /** The row, one that is clicked, that holds this word. */
    private static Node rowSaying(String word) {
        for (Node node : all(root(stage))) {
            boolean says = node instanceof javafx.scene.control.Labeled labeled && word.equals(labeled.getText())
                    || node instanceof Text text && text.getText().contains(word);
            if (says && shown(node)) {
                for (Node up = node; up != null; up = up.getParent()) {
                    if (up.getOnMouseClicked() != null && !(up instanceof BranchCanvas)
                            || up instanceof javafx.scene.control.Button) {
                        return up;
                    }
                }
            }
        }
        throw new IllegalStateException("no row saying " + word + " in " + said(root(stage)));
    }

    private static void press(String text) throws Exception {
        Node way = fx(() -> all(root(stage)).stream().filter(node -> node instanceof ToggleButton one && text.equals(one.getText())
                && shown(one)).findFirst().orElse(null));
        if (way != null) {
            act(() -> ((ToggleButton) way).fire());
        } else {
            ScreenDriver.press(root(stage), text);
        }
    }

    /** Presses the button of the row of the trash that names this file. */
    private static void pressBeside(String name, String text) throws Exception {
        act(() -> {
            for (Node node : all(card("TrashCard"))) {
                if (node instanceof Text words && words.getText().contains(name.split("\\.")[0]) && shown(words)) {
                    Node row = words;
                    while (row != null && button((Parent) (row instanceof Parent ? row : row.getParent()), text) == null) {
                        row = row.getParent();
                    }
                    button((Parent) row, text).fire();
                    return;
                }
            }
            throw new IllegalStateException("no " + name + " in " + said(card("TrashCard")));
        });
    }

    /** Opens the tree down to a folder and waits until it is read. */
    private static void go(String folder) throws Exception {
        act(() -> view().reveal(folder, true));
        long until = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < until && !fx(() -> {
            BranchTree tree = (BranchTree) private_(canvas(), "tree");
            BranchTree.Column last = tree.column(tree.size() - 1);
            return last.directory != null && last.directory.path().equals(folder) && !last.loading;
        })) {
            Thread.sleep(50);
        }
        // The tree glides there: what is clicked next has to be still.
        Thread.sleep(700);
    }

    /** A click on the name of an entry shown in the tree, brought into sight before. */
    private static void click(String path, boolean control, boolean shift) throws Exception {
        act(() -> {
            BranchTree tree = (BranchTree) private_(canvas(), "tree");
            tree.layout();
            for (int k = tree.size() - 1; k >= 0; k--) {
                BranchTree.Column column = tree.column(k);
                for (int i = 0; i < column.visible.size(); i++) {
                    if (column.visible.get(i).path().equals(path)) {
                        ((BranchCamera) private_(canvas(), "camera")).reveal(tree.columnX(k), tree.nodeY(column, i),
                                canvas().getWidth(), canvas().getHeight());
                        return;
                    }
                }
            }
            throw new IllegalStateException(path + " is not in the tree: " + names());
        });
        Thread.sleep(600);
        act(() -> {
            BranchTree tree = (BranchTree) private_(canvas(), "tree");
            BranchCamera camera = (BranchCamera) private_(canvas(), "camera");
            for (int k = tree.size() - 1; k >= 0; k--) {
                BranchTree.Column column = tree.column(k);
                for (int i = 0; i < column.visible.size(); i++) {
                    if (column.visible.get(i).path().equals(path)) {
                        double x = camera.sx(tree.columnX(k) + 24);
                        double y = camera.sy(tree.nodeY(column, i));
                        javafx.geometry.Point2D at = canvas().localToScene(x, y);
                        Event.fireEvent(canvas(), new MouseEvent(MouseEvent.MOUSE_CLICKED, at.getX(), at.getY(), at.getX(),
                                at.getY(), MouseButton.PRIMARY, 1, shift, control, false, false, true, false, false, false,
                                false, true, null));
                        return;
                    }
                }
            }
        });
    }

    /** One of the words a folder is ordered by. */
    private static void chip(String word) throws Exception {
        act(() -> {
            BranchTree tree = (BranchTree) private_(canvas(), "tree");
            BranchTree.SortKey key = word.equals(t("name")) ? BranchTree.SortKey.NAME : BranchTree.SortKey.SIZE;
            canvas().sort(tree.size() - 1, key);
        });
    }

    private static void type(String letters) throws Exception {
        for (char letter : letters.toCharArray()) {
            act(() -> {
                canvas().requestFocus();
                Event.fireEvent(canvas(), new KeyEvent(KeyEvent.KEY_TYPED, String.valueOf(letter), "", KeyCode.UNDEFINED, false,
                        false, false, false));
            });
        }
    }

    private static void key(KeyCode code, boolean control) throws Exception {
        act(() -> {
            canvas().requestFocus();
            Event.fireEvent(canvas(), new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, control, false, false));
        });
        Thread.sleep(150);
    }

    /** Picks the folder where things go in the tree of the picker, and confirms. */
    private static void to(String folder, String verb) throws Exception {
        waitFor("where to", () -> view().picker() != null, 5_000);
        act(() -> view().picker().tree().showPath("/home/deploy", folder));
        waitFor("the folder is picked", () -> {
            RemoteEntry picked = view().picker().tree().currentDirectory();
            return picked != null && picked.path().equals(folder) && button(root(stage), verb) != null;
        }, 15_000);
        Thread.sleep(900);
        shot(stage, "20-" + folder.substring(folder.lastIndexOf('/') + 1));
        press(verb);
        waitFor("done", () -> view().picker() == null, 20_000);
    }

    private static void away(String path) throws Exception {
        if (!fx(() -> canvas().entriesOf(RemoteEntry.parentOf(path).orElse("/")).stream().anyMatch(entry -> entry.path().equals(path)))) {
            go(RemoteEntry.parentOf(path).orElse("/"));
        }
        click(path, false, false);
        key(KeyCode.DELETE, false);
        waitFor("the card asks", () -> button(root(stage), t("to the trash")) != null, 5_000);
        press(t("to the trash"));
        waitFor(path + " is away", () -> texts(root(stage)).contains(t("in the trash  {0}", path)), 10_000);
    }

    private static void becomeRoot() throws Exception {
        act(() -> ((javafx.scene.control.ButtonBase) all(find(root(stage), "RootButton") instanceof Parent parent ? parent : root(stage))
                .stream().filter(javafx.scene.control.ButtonBase.class::isInstance).findFirst().orElseThrow()).fire());
        waitFor("the password is asked for", () -> ScreenDriver.password(root(stage)) != null, 5_000);
        act(() -> ScreenDriver.password(root(stage)).setText(DataLab.PASSWORD));
        ScreenDriver.press(root(stage), t("go ahead as root"));
        waitFor("root", () -> view().elevated(), 15_000);
        Thread.sleep(1_500);
    }

    private static Stage editor() {
        return Window.getWindows().stream().filter(window -> window instanceof Stage other && other != stage && other.isShowing())
                .map(Stage.class::cast).findFirst().orElse(null);
    }

    /** Lets the notice shown go away, so that the next one is not mistaken for it. */
    private static void quiet() throws Exception {
        act(() -> {
            ((javafx.animation.Animation) private_(view(), "noticeTimer")).stop();
            FloatingLayer.fade((Node) private_(view(), "noticeBox"), false);
        });
        Thread.sleep(500);
    }

    private static Object private_(Object owner, String name) {
        try {
            return fieldOf(owner, name);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // The server

    private static List<String> ls(String folder) {
        return sudo("ls -A " + quoted(folder) + " 2>/dev/null").lines().filter(line -> !line.isBlank()).toList();
    }

    private static String quoted(String path) {
        return "'" + path.replace("'", "'\\''") + "'";
    }

    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        String file = "/tmp/lab-" + System.nanoTime() + ".sh";
        return admin.exec("echo " + encoded + " | base64 -d > " + file + "; echo '" + DataLab.PASSWORD
                + "' | sudo -S -p '' bash " + file + " 2>&1", null, Duration.ofMinutes(1)).output();
    }

    private static void image(Path folder) throws Exception {
        if (DataLab.run(30, "docker", "version", "--format", "{{.Server.Version}}").isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
    }

    /** A container on this computer's Docker, which starts with systemd and has a second disk. */
    private static void start() throws Exception {
        DataLab.run(60, "docker", "rm", "-f", "-v", part.server());
        DataLab.must(60, "docker", "run", "-d", "--name", part.server(), "--hostname", "shop-1", "--privileged", "--cgroupns=private",
                "--tmpfs", "/run", "--tmpfs", "/run/lock", "-v", "/mnt/data", "-p", "127.0.0.1:" + part.port() + ":22", IMAGE);
    }

    /** Signs in as soon as the server answers. */
    private static SshConnection reach() throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                return SshConnection.open(new SshTarget("deploy", "127.0.0.1", part.port()),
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
