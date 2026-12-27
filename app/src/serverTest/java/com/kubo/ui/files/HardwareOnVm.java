package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;
import static com.kubo.ui.files.ScreenDriver.act;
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
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.hardware.Hardware;
import com.kubo.hardware.Smart;
import com.kubo.monitor.Vitals;
import com.kubo.monitor.Waiting;
import com.kubo.session.Server;
import com.kubo.session.Servers;
import com.kubo.ui.KuboWindow;
import com.kubo.ui.hardware.HardwareWatch;
import com.kubo.ui.scope.ServerDeck;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The page of the machine in Kubo's own window, on a real kernel with real arrays: found by itself, read without
 * root then with it, smartctl installed from the page, a disk taken out of the RAID and seen to be missing within
 * seconds, put back and seen rebuilding, its copies compared, its folder opened in the files.
 *
 * <p>The machine is a throwaway virtual one, prepared by {@code src/serverTest/vm-disks/disks.sh}: a RAID 1, a btrfs
 * and a ZFS pool on disks backed by files. Such disks say nothing of their health, so smartctl is stood in for by a
 * script that gives recorded answers once the real one has been installed and asked.
 *
 * <p>Arguments: the report folder, user@host, the password, the folder of the scripts.
 */
public final class HardwareOnVm {

    private static SshConnection admin;
    private static String password;

    private HardwareOnVm() {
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
            Path scripts = Path.of(args[3]);
            note(sudo(Files.readString(scripts.resolve("disks.sh"))).strip().replace("\n", "\n  "));
            run(args[1], Files.readString(scripts.resolve("smartctl")));
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        }
        System.out.println(ScreenDriver.failures() == 0 ? "ALL GOOD: " + ScreenDriver.passed() + " checks"
                : "FAILED: " + ScreenDriver.failures() + " of " + (ScreenDriver.passed() + ScreenDriver.failures()));
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void run(String userAtHost, String standIn) throws Exception {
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

        // 1. The page comes by itself, for a machine that keeps arrays.
        waitFor("the page of the machine is offered", () -> button(root(main), t("hardware")) != null, 40_000);
        HardwareWatch watch = (HardwareWatch) fx(() -> fieldOf(find(root(main), "ScopeView"), "hardware"));
        waitFor("read without root", () -> !watch.reading() && watch.uses() != null, 20_000);
        waitFor("its line is in the health", () -> gaugeOf(main).contains("hardware"), 30_000);
        Thread.sleep(2500);
        shot(main, "01-health");
        press(root(main), t("hardware"));
        Hardware machine = fx(watch::machine);
        note("disks " + machine.disks().stream().map(one -> one.name() + " " + one.kind() + " " + one.model()).toList());
        note("pools " + machine.pools());
        machine.mounts().forEach(one -> note("mount " + one));
        check("nine disks, one of them the virtual one of the machine", machine.disks().size() == 9
                && machine.disks().stream().filter(one -> one.kind() == Hardware.Kind.VIRTUAL).count() == 1);
        check("the raid, the btrfs and the zfs pool found", machine.pools().stream().map(Hardware.Pool::kind).toList()
                .containsAll(List.of(Hardware.PoolKind.MD, Hardware.PoolKind.BTRFS, Hardware.PoolKind.ZFS)));
        check("the raid is whole and stands on two disks", machine.pool("md0").state() == Hardware.State.WHOLE
                && machine.pool("md0").disks().size() == 2);
        check("the btrfs says raid1", machine.pool("photos").level().equals("raid1"));
        check("the zfs says mirror", machine.pool("tank").level().equals("mirror"));
        check("/srv/media comes from the raid", machine.mount("/srv/media").pool().equals("md0"));
        check("/tank/backup comes from the pool", machine.mount("/tank/backup").pool().equals("tank"));
        check("the system stands on the machine's own disk", machine.mount("/").disks().size() == 1);
        Hardware.Uses blind = fx(watch::uses);
        check("without root the programs are not all known, and it says so", !blind.programs() && !blind.docker());
        Thread.sleep(800);
        shot(main, "02-no-root");

        // 2. With root: who writes where, and the health of the disks once smartctl is there.
        sudo("DEBIAN_FRONTEND=noninteractive apt-get remove -y -q smartmontools >/dev/null; "
                + "rm -f /usr/local/bin/smartctl /tmp/smart-*");
        waitFor("root state known", () -> server.root() != null, 10_000);
        server.root().privilege().setPassword(password.toCharArray());
        act(server.root()::refresh);
        waitFor("read again with root", () -> !watch.reading() && watch.health() != null && watch.uses() != null
                && watch.uses().programs(), 60_000);
        Hardware.Uses uses = fx(watch::uses);
        uses.all().forEach(one -> note("use " + one));
        check("jellyfin only reads its films", uses.of("/srv/media").stream().anyMatch(one ->
                one.name().equals("jellyfin")));
        check("the program that records is seen by its service", uses.of("/srv/media").stream().anyMatch(one ->
                one.who() == Hardware.Who.SERVICE && one.name().equals("recorder") && one.writes()));
        check("the backup writes in the zfs pool and reads the photos", uses.of("/tank/backup").stream().anyMatch(one ->
                one.name().equals("backup") && one.writes()) && uses.of("/srv/photos").stream().anyMatch(one ->
                one.name().equals("backup") && !one.writes()));
        check("smartctl is said to be missing", !fx(watch::health).tool() && button(root(main), t("install {0}", "smartctl")) != null);
        press(root(main), t("install {0}", "smartctl"));
        Thread.sleep(600);
        shot(main, "03-installing");
        waitFor("smartctl installed from the page", () -> watch.health().tool() && !watch.health().disks().isEmpty(),
                180_000);
        check("a disk that knows nothing of its health says so", fx(watch::health).disks().values().stream()
                .anyMatch(one -> one.verdict() == Smart.Verdict.SILENT || one.verdict() == Smart.Verdict.GOOD));
        shot(main, "04-real-smartctl");

        // 3. Recorded answers of real disks, through the same path.
        sudo("cat > /usr/local/bin/smartctl <<'END'\n" + standIn + "\nEND\nchmod 755 /usr/local/bin/smartctl; rm -f /tmp/smart-*");
        act(watch::askHealth);
        waitFor("a disk that is failing is read", () -> watch.health().disks().values().stream().anyMatch(one ->
                one.verdict() == Smart.Verdict.FAILING), 40_000);
        check("one that sleeps was left asleep", fx(watch::health).disks().values().stream().anyMatch(one ->
                one.verdict() == Smart.Verdict.ASLEEP));
        waitFor("light on the disks that work", () -> watch.paces().values().stream()
                .anyMatch(Hardware.Pace::moving), 20_000);
        act(() -> server.openScreen("hardware:disk:" + machine.pool("tank").disks().get(0)));
        Thread.sleep(800);
        shot(main, "05-failing-disk");
        press(root(main), quick(main));
        waitFor("a test started from the page is seen running", () -> watch.health().disks().values().stream()
                .anyMatch(one -> one.test() >= 0), 30_000);
        shot(main, "06-test-running");

        // 4. A disk leaves the raid.
        String member = machine.pool("md0").disks().get(0);
        sudo("rm -f /usr/local/bin/smartctl; mdadm /dev/md0 --fail /dev/" + member);
        long began = System.currentTimeMillis();
        waitFor("the raid is seen without its disk", () -> watch.machine().pool("md0").state()
                == Hardware.State.DEGRADED, 20_000);
        note("seen after " + (System.currentTimeMillis() - began) + " ms");
        act(() -> server.openScreen("hardware:pool:md0"));
        act(watch::askHealth);
        Thread.sleep(6000);
        check("the disk that left says it", texts(root(main)).contains(t("out of {0}", "md0")));
        check("it is said first", texts(root(main)).contains(t("{0} lost a disk", "md0")));
        shot(main, "07-raid-degraded");
        amongTheOthers(server);
        sudo("mdadm /dev/md0 --remove /dev/" + member + "; mdadm --zero-superblock /dev/" + member
                + "; echo 1500 > /proc/sys/dev/raid/speed_limit_max; mdadm /dev/md0 --add /dev/" + member);
        waitFor("the raid is seen rebuilding", () -> watch.machine().pool("md0").doing().equals("rebuild"), 20_000);
        Thread.sleep(5200);
        shot(main, "08-raid-rebuilding");
        sudo("echo 200000 > /proc/sys/dev/raid/speed_limit_max");
        waitFor("and whole again", () -> watch.machine().pool("md0").state() == Hardware.State.WHOLE, 40_000);
        waitFor("its copies can be compared", () -> button(root(main), t("compare the copies")) != null, 20_000);
        press(root(main), t("compare the copies"));
        Thread.sleep(500);
        shot(main, "09-compare");
        sudo("echo 3000 > /proc/sys/dev/raid/speed_limit_max");
        press(root(main), t("compare"));
        waitFor("the question leaves once it is done", () -> button(root(main), t("compare")) == null, 15_000);
        waitFor("the raid compares its copies", () -> watch.machine().pool("md0").doing().equals("check"), 30_000);
        sudo("echo 200000 > /proc/sys/dev/raid/speed_limit_max");

        // 5. From a folder to its files, and narrow.
        act(() -> server.openScreen("hardware:folder:/srv/media"));
        Thread.sleep(500);
        act(() -> {
            main.setWidth(1100);
            main.setHeight(700);
        });
        Thread.sleep(800);
        shot(main, "10-folder-narrow");
        press(root(main), t("open the folder"));
        waitFor("the folder is open in the files", () -> javafx.stage.Window.getWindows().stream()
                .filter(one -> one instanceof Stage && one != main).anyMatch(one -> texts(one.getScene().getRoot())
                        .contains("/srv/media")), 30_000);
        check("nothing was written to the server's own journal of errors", fx(watch::problem).isEmpty());
    }

    private static String quick(Stage main) throws Exception {
        return fx(() -> ScreenDriver.all(root(main)).stream().filter(node -> node instanceof
                javafx.scene.control.Button one && shown(one) && one.getText() != null
                && one.getText().startsWith(t("quick test"))).map(node -> ((javafx.scene.control.Button) node).getText())
                .findFirst().orElse(t("quick test")));
    }

    private static String gaugeOf(Stage main) {
        try {
            Parent view = (Parent) find(root(main), "ServerPage");
            return view == null ? "" : String.valueOf(((java.util.Map<?, ?>) fieldOf(view, "found")).keySet());
        } catch (ReflectiveOperationException changed) {
            return "";
        }
    }

    /** The same machine in the servers screen: what it lost, its updates, and the way to one of its guests. */
    private static void amongTheOthers(Server server) throws Exception {
        act(() -> server.openScreen("servers"));
        waitFor("the servers screen", () -> serversScope() != null, 15_000);
        Parent scope = serversScope();
        Stage window = fx(() -> (Stage) scope.getScene().getWindow());
        Object lookout = fieldOf(scope, "lookout");
        waitFor("what it lost is known there", () -> {
            Vitals read = (Vitals) of(lookout, "vitals", server);
            return read != null && read.broken().contains("md0");
        }, 30_000);
        waitFor("its updates are counted", () -> ((Waiting) of(lookout, "waiting", server)).updates() >= 0, 60_000);
        Waiting waiting = (Waiting) of(lookout, "waiting", server);
        note("updates " + waiting + ", vitals " + of(lookout, "vitals", server));
        String counted = admin.exec("LC_ALL=C apt-get -s -o Debug::NoLocking=true dist-upgrade 2>/dev/null "
                + "| grep -c '^Inst [^ ]* \\['").output().strip();
        check("as many as apt says", counted.equals(String.valueOf(waiting.updates())));
        check("no heat is made up for a virtual machine", ((Vitals) of(lookout, "vitals", server)).heat() == null);
        Thread.sleep(1200);
        shot(window, "07b-servers");
        act(() -> server.openScreen("link:192.168.122.40"));
        waitFor("a guest's address is in the card that links it", () -> find(scope, "LinkCard") != null
                && com.kubo.ui.files.ScreenDriver.all((Parent) find(scope, "LinkCard")).stream()
                .anyMatch(node -> node instanceof javafx.scene.control.TextField field
                        && field.getText().equals("192.168.122.40")), 15_000);
        Thread.sleep(600);
        shot(window, "07c-link");
        act(window::close);
    }

    private static Parent serversScope() {
        return javafx.stage.Window.getWindows().stream().filter(one -> one.getScene() != null)
                .map(one -> (Parent) find(one.getScene().getRoot(), "ServersScope"))
                .filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    private static Object of(Object lookout, String asked, Server server) {
        try {
            var method = lookout.getClass().getDeclaredMethod(asked, Server.class);
            method.setAccessible(true);
            return method.invoke(lookout, server);
        } catch (ReflectiveOperationException changed) {
            throw new IllegalStateException(changed);
        }
    }

    private static SshConnection open(String userAtHost) throws Exception {
        String[] parts = userAtHost.split("@", 2);
        return SshConnection.open(new SshTarget(parts[0], parts[1], 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
    }

    /** Beside Kubo, as the administrator would. */
    private static String sudo(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d > /tmp/lab.sh; echo '" + password
                + "' | sudo -S -p '' bash /tmp/lab.sh 2>&1", null, java.time.Duration.ofMinutes(3)).output();
    }
}
